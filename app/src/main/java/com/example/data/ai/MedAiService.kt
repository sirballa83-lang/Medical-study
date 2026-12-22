package com.example.data.ai

import android.util.Log
import com.example.data.local.AnkiCardEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.AmbiguityStatus
import com.example.data.model.AnkiCardTrack
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.ClinicalCertainty
import com.example.data.model.ExamTrack
import com.example.data.model.QuestionIntent
import com.example.data.model.ReasoningLevel
import com.example.data.model.SocraticDistractorDetail
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SubjectTrack
import com.example.data.model.sanitizeUpToDateReferences
import com.example.importer.VignetteValidator
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID

private const val TAG = "MedAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val HIGH_THINKING_TIMEOUT_MS = 45_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
internal const val SEARCH_HIGH_THINKING_REJECTED_MESSAGE =
    "Search couldn't run with high thinking on this model. Turn off High thinking to use search."

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class GroundedReply(
    val text: String,
    val modeLabel: String,
    val groundingSources: List<String>,
    val usedFallbackModel: Boolean = false,
    val activeModelName: String = "",
    val searchInvoked: Boolean = false,
    val groundingMetadataReturned: Boolean = false,
    val provenance: AiEvidenceProvenance? = null
)

data class BatchGeneratedItemResult(
    val rawJson: String,
    val groundingSources: List<String> = emptyList(),
    val usedFallbackModel: Boolean = false,
    val primaryModelName: String = "gemini-4-hydrogen",
    val activeModelName: String = if (usedFallbackModel) "gemini-3.5-flash-lite" else "gemini-4-hydrogen",
    val fallbackModelName: String = "gemini-3.5-flash-lite",
    val searchToolAttached: Boolean = true,
    val groundingMetadataReturned: Boolean = groundingSources.isNotEmpty(),
    val provenance: AiEvidenceProvenance = EvidenceProvenanceResolver.resolve(
        primaryModelName = primaryModelName,
        fallbackModelName = fallbackModelName,
        usedFallbackModel = usedFallbackModel,
        searchToolAttached = searchToolAttached,
        searchInvoked = !usedFallbackModel && searchToolAttached,
        groundingMetadataReturned = groundingMetadataReturned,
        externalSources = groundingSources,
        librarySources = emptyList()
    )
)

data class VignetteGenerationResult(
    val vignette: VignetteEntity,
    val validationReport: VignetteValidator.McqValidationReport,
    val usedFallbackModel: Boolean,
    val provenance: AiEvidenceProvenance
)

internal data class StreamAttemptPayload(
    val text: String,
    val groundingSources: List<String>,
    val groundingMetadataReturned: Boolean
)

data class CleanedTranscriptResult(
    val note: NotebookNoteEntity,
    val generatedAnkiCards: List<AnkiCardEntity>
)

class MedAiService(
    private val evidenceRetriever: ExternalEvidenceRetriever = ExternalEvidenceRetriever()
) {

    private val socraticSystemInstruction: Content by lazy {
        content {
            text(ClinicalReasoningPolicy.buildSocraticMentorSystemInstruction())
        }
    }

    // Grounded general model: gemini-4-hydrogen + Google Search Grounding + ThinkingLevel.LOW
    private val groundedTutorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            tools = listOf(Tool.googleSearch()),
            systemInstruction = socraticSystemInstruction
        )
    }

    // Standard ungrounded tutor model: gemini-4-hydrogen + ThinkingLevel.LOW
    private val standardTutorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = socraticSystemInstruction
        )
    }

    // High-thinking deep clinical reasoning model: gemini-4-carbon + ThinkingLevel.HIGH (NO maxOutputTokens)
    private val highThinkingTutorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-carbon",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.HIGH
                }
            },
            systemInstruction = socraticSystemInstruction
        )
    }

    // Fallback tutor model: gemini-3.5-flash-lite + ThinkingLevel.MINIMAL
    private val fallbackTutorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = socraticSystemInstruction
        )
    }

    // Structured JSON Schema for 5-Phase OnCourse 3rd-Order Vignette
    private val vignetteSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string("Short descriptive clinical title"),
                "clinicalVignette" to Schema.string("Realistic 3rd-order clinical vignette with vitals and labs"),
                "optionA" to Schema.string("Option A text without prefix"),
                "optionB" to Schema.string("Option B text without prefix"),
                "optionC" to Schema.string("Option C text without prefix"),
                "optionD" to Schema.string("Option D text without prefix"),
                "optionE" to Schema.string("Option E text without prefix"),
                "correctOption" to Schema.enumeration(listOf("A", "B", "C", "D", "E"), "Single correct option letter"),
                "phase1ProbeHint" to Schema.string("Phase 1 Socratic hint before revealing options"),
                "phase2DeductiveChain" to Schema.string("Phase 2 step-by-step Deductive Reasoning Chain"),
                "auditA" to Schema.string("Confusion Clarification for Option A"),
                "auditB" to Schema.string("Confusion Clarification for Option B"),
                "auditC" to Schema.string("Confusion Clarification for Option C"),
                "auditD" to Schema.string("Confusion Clarification for Option D"),
                "auditE" to Schema.string("Confusion Clarification for Option E"),
                "revisionRow1" to Schema.string("Format: Parameter||International Standard||Ethiopian STG or Exam Pearl"),
                "revisionRow2" to Schema.string("Format: Parameter||International Standard||Ethiopian STG or Exam Pearl"),
                "ethiopianVsInternational" to Schema.string("Comparison between Ethiopian STG 2021 / 2025 Ethics Proclamation and ATLS 11th / Harrison's 21st"),
                "phase5SynapseLink" to Schema.string("Phase 5 gamified concept link"),
                "similarConceptFollowup" to Schema.string("Similar Concept follow-up mini-case and answer")
            )
        )
    }

    private fun vignetteGenConfig(level: ThinkingLevel, includeMaxTokens: Boolean) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = vignetteSchema
        if (includeMaxTokens) {
            maxOutputTokens = 8192
        }
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryVignetteModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = vignetteGenConfig(ThinkingLevel.LOW, includeMaxTokens = true)
        )
    }

    private val highThinkingVignetteModel by lazy {
        // High-thinking mode on gemini-4-carbon with ThinkingLevel.HIGH and NO maxOutputTokens set
        Firebase.ai.generativeModel(
            modelName = "gemini-4-carbon",
            generationConfig = vignetteGenConfig(ThinkingLevel.HIGH, includeMaxTokens = false)
        )
    }

    private val fallbackVignetteModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = vignetteGenConfig(ThinkingLevel.MINIMAL, includeMaxTokens = true)
        )
    }

    // Structured JSON Schema for Transcript Cleaning + Two-Track Anki
    private val transcriptCleanSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string("Concise medical lecture topic title"),
                "speakerFaculty" to Schema.string("Speaker or faculty inferred or Unknown"),
                "primaryTopics" to Schema.string("Comma-separated primary medical topics covered"),
                "cleanedMarkdown" to Schema.string("Full cleaned, punctuated markdown notes organized with headings, preserving every medical detail without summarizing away facts"),
                "auditCorrectionNote" to Schema.string("Any ASR garbles, ambiguous doses, or guideline discrepancies flagged for verification"),
                "clozeCard1Front" to Schema.string("Cloze card using {{c1::...}} syntax"),
                "clozeCard1Extra" to Schema.string("Short verification or context pearl"),
                "clozeCard2Front" to Schema.string("Second Cloze card using {{c1::...}} syntax"),
                "clozeCard2Extra" to Schema.string("Short verification or context pearl")
            )
        )
    }

    private val primaryTranscriptModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = transcriptCleanSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackTranscriptModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = transcriptCleanSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    // Low-Latency Anki Generator: gemini-3.1-flash-lite with ThinkingLevel.MINIMAL
    private val ankiSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "clozeFront" to Schema.string("High-yield rapid fact using {{c1::...}} cloze deletion"),
                "clozeBack" to Schema.string("Brief mechanism explanation"),
                "clozeExtra" to Schema.string("Guideline verification note"),
                "basicVignetteFront" to Schema.string("HTML-formatted 3rd-order vignette stem with <br>, <b>, <i> and options A-E without pipe characters"),
                "basicVignetteBack" to Schema.string("HTML-formatted answer + deductive chain + distractor breakdown using / instead of pipe characters"),
                "basicVignetteExtra" to Schema.string("Ethiopian STG vs International protocol comparison")
            )
        )
    }

    private val lowLatencyAnkiModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.1-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = ankiSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private val fallbackAnkiModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = ankiSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallbackOutcome(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): GroundingExecutionOutcome<T> {
        try {
            return GroundingExecutionOutcome(
                value = withTimeout(primaryTimeoutMs) { block(primary) },
                usedFallbackModel = false
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return GroundingExecutionOutcome(
            value = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) },
            usedFallbackModel = true
        )
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T = runWithFallbackOutcome(primary, fallback, primaryTimeoutMs, block).value

    internal suspend fun executeChatStreamWithFallbackOutcome(
        primaryModelName: String,
        fallbackModelName: String = "gemini-3.5-flash-lite",
        searchToolAttached: Boolean,
        primaryTimeoutMs: Long,
        primaryCall: suspend () -> StreamAttemptPayload,
        fallbackCall: suspend () -> StreamAttemptPayload
    ): GroundedReply {
        val outcome = runDrillOrCaseWithGroundingOutcome(
            primaryCall = primaryCall,
            fallbackCall = fallbackCall,
            primaryTimeoutMs = primaryTimeoutMs
        )
        val payload = outcome.value
        val replyText = payload.text
        if (replyText.isBlank()) {
            throw IllegalStateException("AI tutor returned an empty response.")
        }

        val cleanSources = if (outcome.usedFallbackModel) emptyList() else payload.groundingSources.distinct()
        val metadataReturned = !outcome.usedFallbackModel &&
            (payload.groundingMetadataReturned || cleanSources.isNotEmpty())
        val provenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = primaryModelName,
            fallbackModelName = fallbackModelName,
            usedFallbackModel = outcome.usedFallbackModel,
            searchToolAttached = searchToolAttached,
            searchInvoked = !outcome.usedFallbackModel && searchToolAttached,
            groundingMetadataReturned = metadataReturned,
            externalSources = cleanSources,
            librarySources = emptyList()
        )
        val resolvedModeLabel = when {
            outcome.usedFallbackModel ->
                "${EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED.label} (Gemini 3.5 Flash-Lite)"
            primaryModelName == "gemini-4-carbon" ->
                "High Thinking · ${provenance.provenanceLabel} (Gemini 4 Carbon)"
            provenance.googleSearchGrounded ->
                "${EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED.label} (Gemini 4 Hydrogen)"
            else ->
                "${EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED.label} (Gemini 4 Hydrogen)"
        }

        return GroundedReply(
            text = replyText,
            modeLabel = resolvedModeLabel,
            groundingSources = cleanSources,
            usedFallbackModel = outcome.usedFallbackModel,
            activeModelName = provenance.activeModelName,
            searchInvoked = provenance.searchInvoked,
            groundingMetadataReturned = provenance.groundingMetadataReturned,
            provenance = provenance
        )
    }

    suspend fun sendSocraticTutorMessage(
        historyMessages: List<TutorMessageEntity>,
        userMessage: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        useSearchGrounding: Boolean,
        useHighThinking: Boolean,
        onStreamingUpdate: (String) -> Unit
    ): GroundedReply {
        val chatHistory = historyMessages.takeLast(12).map { msg ->
            content(role = if (msg.role == "user") "user" else "model") {
                text(msg.content)
            }
        }
        val externalBundle = if (useSearchGrounding) {
            evidenceRetriever.retrieveInternationalEvidence(
                subjectTrack = subjectTrack,
                topicOrCase = userMessage,
                maxPerSource = 2
            )
        } else {
            ExternalEvidenceBundle()
        }
        val contextualizedPrompt = ClinicalReasoningPolicy.buildSocraticInteractiveTurnDirective(
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            userMessage = userMessage,
            externalEvidenceBlock = externalBundle.formatForPrompt().takeIf { it.isNotBlank() }
        )

        val primary: GenerativeModel
        val primaryModelName: String
        val timeoutMs: Long
        val searchToolAttached: Boolean
        when {
            useHighThinking -> {
                primary = highThinkingTutorModel
                primaryModelName = "gemini-4-carbon"
                timeoutMs = HIGH_THINKING_TIMEOUT_MS
                searchToolAttached = false
            }
            useSearchGrounding -> {
                primary = groundedTutorModel
                primaryModelName = "gemini-4-hydrogen"
                timeoutMs = PRIMARY_TIMEOUT_MS
                searchToolAttached = true
            }
            else -> {
                primary = standardTutorModel
                primaryModelName = "gemini-4-hydrogen"
                timeoutMs = PRIMARY_TIMEOUT_MS
                searchToolAttached = false
            }
        }

        suspend fun streamChat(model: GenerativeModel): StreamAttemptPayload {
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            val attemptSources = linkedSetOf<String>()
            var sawMetadata = false
            chat.sendMessageStream(contextualizedPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamingUpdate(buffer.toString())
                }
                val metadata = chunk.candidates.firstOrNull()?.groundingMetadata
                if (metadata != null && !metadata.groundingChunks.isNullOrEmpty()) {
                    sawMetadata = true
                }
                extractGroundingSourcesFromChunk(chunk, attemptSources)
            }
            return StreamAttemptPayload(
                text = buffer.toString(),
                groundingSources = attemptSources.toList(),
                groundingMetadataReturned = sawMetadata
            )
        }

        val reply = executeChatStreamWithFallbackOutcome(
            primaryModelName = primaryModelName,
            searchToolAttached = searchToolAttached,
            primaryTimeoutMs = timeoutMs,
            primaryCall = { streamChat(primary) },
            fallbackCall = { streamChat(fallbackTutorModel) }
        )
        return enrichGroundedReplyWithEvidence(
            reply = reply,
            preRetrievedBundle = externalBundle,
            subjectTrack = subjectTrack,
            topicOrCase = userMessage
        )
    }

    private fun enrichGroundedReplyWithEvidence(
        reply: GroundedReply,
        preRetrievedBundle: ExternalEvidenceBundle,
        subjectTrack: SubjectTrack,
        topicOrCase: String
    ): GroundedReply {
        val groundingRefs = if (reply.usedFallbackModel) {
            emptyList()
        } else {
            evidenceRetriever.enrichSearchGroundingSources(
                rawSources = reply.groundingSources,
                subjectTrack = subjectTrack,
                topicOrCase = topicOrCase
            )
        }
        val combinedRefs = InternationalMedicalEvidenceRegistry.rankRetrievedReferences(
            references = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(
                (preRetrievedBundle.references + groundingRefs).distinctBy {
                    it.doiOrPmid.ifBlank { it.sourceUrl.ifBlank { it.officialTitle.lowercase() } }
                }
            ),
            subjectTrack = subjectTrack,
            topicOrCase = topicOrCase
        )
        val conflicts = ClinicalClaimVerifier.detectGuidelineConflicts(combinedRefs)
        val claimSummary = ClinicalClaimVerifier.assessOutput(
            generatedText = reply.text,
            references = combinedRefs,
            scenarioContext = topicOrCase
        )
        val baseProv = reply.provenance
        val enrichedProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = baseProv?.primaryModelName ?: reply.activeModelName.ifBlank { "gemini-4-hydrogen" },
            fallbackModelName = baseProv?.fallbackModelName ?: "gemini-3.5-flash-lite",
            usedFallbackModel = reply.usedFallbackModel,
            searchToolAttached = baseProv?.searchToolAttached ?: reply.searchInvoked,
            searchInvoked = reply.searchInvoked,
            groundingMetadataReturned = reply.groundingMetadataReturned,
            externalSources = reply.groundingSources,
            librarySources = baseProv?.librarySources.orEmpty(),
            libraryChunksCount = baseProv?.libraryChunksCount ?: 0,
            structurallyValid = reply.text.isNotBlank(),
            clinicallyReviewed = false,
            retrievalUnavailable = preRetrievedBundle.isExternallyUnavailable && reply.groundingSources.isEmpty(),
            externalReferences = combinedRefs,
            claimVerificationSummary = claimSummary,
            guidelineConflicts = conflicts,
            retrievalFromCache = preRetrievedBundle.isFromCache
        )
        return reply.copy(provenance = enrichedProv)
    }

    suspend fun cleanAndAuditTranscript(
        rawTranscript: String,
        notebookId: String,
        subjectTrack: SubjectTrack,
        examFocus: String
    ): CleanedTranscriptResult {
        val prompt = """
            Clean and structure this raw auto-generated medical lecture transcript without omitting any clinical facts, drug names, cutoffs, or mechanisms.
            1. Fix medical spelling errors (ASR garbles), remove filler words ('um', 'uh', 'like'), fix punctuation, and organize into logical markdown headings.
            2. Do NOT summarize away details—keep every explanation intact.
            3. Flag any suspicious numbers, doses, or guideline discrepancies in auditCorrectionNote.
            4. Create 2 high-yield Anki Cloze cards using {{c1::...}} syntax.
            Target Notebook: $notebookId (${subjectTrack.displayName})
            Exam Focus: $examFocus

            RAW TRANSCRIPT:
            $rawTranscript
        """.trimIndent()

        val jsonStr = runWithFallback(
            primary = primaryTranscriptModel,
            fallback = fallbackTranscriptModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonStr)
        val idSuffix = UUID.randomUUID().toString().take(8)
        val note = NotebookNoteEntity(
            id = "user_note_$idSuffix",
            notebookId = notebookId,
            subjectTrackId = subjectTrack.id,
            title = json.getString("title"),
            speakerFaculty = json.optString("speakerFaculty", "User Playlist Transcript"),
            examFocus = examFocus,
            primaryTopics = json.getString("primaryTopics"),
            auditFlag = "[UNVERIFIED TRANSCRIPT — CHECK NUMBERS AGAINST GUIDELINE]",
            confidenceTag = "CHECK",
            cleanedMarkdown = json.getString("cleanedMarkdown"),
            auditCorrectionNote = json.optString("auditCorrectionNote", "Verify numbers against primary guidelines."),
            isBookmarked = true,
            isUserIngested = true
        )

        val cards = listOf(
            AnkiCardEntity(
                id = "anki_tr_${idSuffix}_1",
                track = AnkiCardTrack.CLOZE_TSV.name,
                subjectTrackId = subjectTrack.id,
                front = json.getString("clozeCard1Front"),
                back = "From transcript: ${note.title}",
                extra = json.optString("clozeCard1Extra", "Verify cutoff vs primary guideline"),
                confidenceTag = "CHECK",
                isAiGenerated = true
            ),
            AnkiCardEntity(
                id = "anki_tr_${idSuffix}_2",
                track = AnkiCardTrack.CLOZE_TSV.name,
                subjectTrackId = subjectTrack.id,
                front = json.getString("clozeCard2Front"),
                back = "From transcript: ${note.title}",
                extra = json.optString("clozeCard2Extra", "Verify cutoff vs primary guideline"),
                confidenceTag = "CHECK",
                isAiGenerated = true
            )
        )
        return CleanedTranscriptResult(note = note, generatedAnkiCards = cards)
    }

    internal suspend fun executeThirdOrderVignetteWithOutcome(
        topicPrompt: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        useHighThinking: Boolean,
        primaryModelName: String = if (useHighThinking) "gemini-4-carbon" else "gemini-4-hydrogen",
        primaryCall: suspend () -> String,
        fallbackCall: suspend () -> String,
        repairCall: suspend (repairPrompt: String, usedFallback: Boolean) -> String,
        externalEvidenceContext: String? = null
    ): VignetteGenerationResult {
        val outcome = runDrillOrCaseWithGroundingOutcome(
            primaryCall = primaryCall,
            fallbackCall = fallbackCall,
            primaryTimeoutMs = if (useHighThinking) HIGH_THINKING_TIMEOUT_MS else PRIMARY_TIMEOUT_MS
        )

        val initialEntity = parseVignetteEntityFromJson(
            jsonStr = outcome.value,
            subjectTrack = subjectTrack,
            examTrack = examTrack
        )
        val initialValidation = VignetteValidator.validateGeneratedVignette(
            vignette = initialEntity,
            isGroundingFallback = outcome.usedFallbackModel
        )

        val (finalEntity, finalValidation) = if (initialValidation.defects.isEmpty()) {
            initialEntity to initialValidation
        } else {
            val guidelineBlock = GuidelineReferenceRegistry.formatForPrompt(subjectTrack, topicPrompt)
            val externalSection = externalEvidenceContext?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { "\n\nRETRIEVED EXTERNAL EVIDENCE (PRESERVE OFFICIAL TITLES, DATES, ACCESS LEVELS & CONFLICTS):\n$it" }
                .orEmpty()
            val repairPrompt = """
                Repair ONLY the defects in this clinical MCQ JSON while keeping valid JSON matching the exact schema.
                Preserve the original topic focus ($topicPrompt), exam track (${examTrack.label}), and subject (${subjectTrack.displayName}).
                NEVER invent citations, guideline years, page numbers, chapter numbers, or drug doses (write "year not verified" or "not verified [CHECK]" if uncertain).
                Never cite UpToDate.

                $guidelineBlock$externalSection

                Defects:
                ${initialValidation.defects.joinToString("\n") { "- $it" }}

                ORIGINAL JSON:
                ${outcome.value}
            """.trimIndent()

            val repairedEntity = runCatching {
                val repairedRaw = repairCall(repairPrompt, outcome.usedFallbackModel)
                parseVignetteEntityFromJson(
                    jsonStr = repairedRaw,
                    subjectTrack = subjectTrack,
                    examTrack = examTrack
                )
            }.getOrElse { initialEntity }

            val revalidation = VignetteValidator.validateGeneratedVignette(
                vignette = repairedEntity,
                isGroundingFallback = outcome.usedFallbackModel
            )
            repairedEntity to revalidation
        }

        val provenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = primaryModelName,
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = outcome.usedFallbackModel,
            searchToolAttached = false,
            searchInvoked = false,
            groundingMetadataReturned = false,
            externalSources = emptyList(),
            librarySources = emptyList(),
            structurallyValid = finalValidation.defects.isEmpty(),
            clinicallyReviewed = false
        )

        val warningMessages = (finalValidation.defects + finalValidation.warnings).distinct()
        val annotatedEntity = when {
            outcome.usedFallbackModel -> {
                val fallbackSummary = if (warningMessages.isNotEmpty()) {
                    warningMessages.joinToString("; ")
                } else {
                    "Live search grounding unavailable; verify guideline dates and doses [CHECK]."
                }
                finalEntity.copy(
                    confidenceTag = "CHECK",
                    ethiopianVsInternational = appendReviewNoteOnce(
                        finalEntity.ethiopianVsInternational,
                        "[CLINICAL REVIEW REQUIRED (${provenance.provenanceLabel}): $fallbackSummary]"
                    )
                )
            }
            !finalValidation.isVerified -> {
                val unverifiedSummary = warningMessages.ifEmpty {
                    listOf("Model-only draft requires guideline verification before clinical reliance [CHECK].")
                }.joinToString("; ")
                finalEntity.copy(
                    confidenceTag = "CHECK",
                    ethiopianVsInternational = appendReviewNoteOnce(
                        finalEntity.ethiopianVsInternational,
                        "[CLINICAL REVIEW REQUIRED (${provenance.provenanceLabel}): $unverifiedSummary]"
                    )
                )
            }
            else -> {
                // Structurally valid 3rd/4th-order educational vignette without external search grounding.
                finalEntity.copy(
                    confidenceTag = "CHECK",
                    ethiopianVsInternational = appendReviewNoteOnce(
                        finalEntity.ethiopianVsInternational,
                        "[Provenance: ${provenance.provenanceLabel} — structurally valid; verify guideline dates and doses before clinical reliance]"
                    )
                )
            }
        }

        return VignetteGenerationResult(
            vignette = annotatedEntity,
            validationReport = finalValidation,
            usedFallbackModel = outcome.usedFallbackModel,
            provenance = provenance
        )
    }

    private fun appendReviewNoteOnce(base: String, note: String): String {
        val cleanBase = base.trim()
        if (cleanBase.contains(note, ignoreCase = true)) return cleanBase
        return listOf(cleanBase, note).filter { it.isNotBlank() }.joinToString(" | ")
    }

    suspend fun generateThirdOrderVignetteWithProvenance(
        topicPrompt: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        useHighThinking: Boolean
    ): VignetteGenerationResult {
        val guidelineBlock = GuidelineReferenceRegistry.formatForPrompt(subjectTrack, topicPrompt)
        val externalBundle = evidenceRetriever.retrieveInternationalEvidence(
            subjectTrack = subjectTrack,
            topicOrCase = topicPrompt,
            maxPerSource = 2
        )
        val externalBlock = externalBundle.formatForPrompt().takeIf { it.isNotBlank() }
        val prompt = buildString {
            append("""
                Author ONE high-yield, 3rd-order or 4th-order multistep board-style clinical vignette calibrated to ${examTrack.label} for Subject: ${subjectTrack.displayName}.
                Topic focus: $topicPrompt

                $guidelineBlock

                Mandatory clinical reasoning & MCQ construction rules:
                1. ClinicalVignette MUST end with an explicit, unambiguous board-style question lead-in (specifying Diagnosis, Investigation, Initial Management, Next Best Step, Definitive Treatment, Complication, or Monitoring) without naming the diagnosis or cueing the answer, and without buzzwords ("classic", "classically", "textbook", "pathognomonic").
                2. Ensure ONLY ONE option (A-E) is clinically defensible under the exact lead-in wording. Do not treat presumptive diagnoses as bacteriologically confirmed.
                3. Follow the 5-Phase OnCourse Engine strictly:
                   - Phase 1 (Probe): Socratic hint before showing options.
                   - Phase 2 (Solve): Multistep Deductive Reasoning Chain (Problem Representation -> Discriminating Clues -> Certainty Calibration -> Next Action / Linked 4th-order step).
                   - Phase 3 (Audit): For EVERY option A-E explain why it is right/wrong here, why tempting, and the scenario where it would be correct.
                   - Phase 4 (Revision): 2 high-yield comparison rows formatted as Parameter||International Standard||Local Adaptation or Exam Pearl, prioritizing international evidence (Tier 1-5) and noting local adaptation only where relevant. Write "year not verified" where uncertain; never invent citations or mention UpToDate.
                   - Phase 5 (Synapses): Gamified concept link + Similar Concept follow-up mini-case.
            """.trimIndent())
            if (externalBlock != null) {
                append("\n\n").append(externalBlock)
            }
        }

        val primary = if (useHighThinking) highThinkingVignetteModel else primaryVignetteModel
        val timeout = if (useHighThinking) HIGH_THINKING_TIMEOUT_MS else PRIMARY_TIMEOUT_MS

        suspend fun streamText(model: GenerativeModel, requestPrompt: String): String {
            val buffer = StringBuilder()
            model.generateContentStream(requestPrompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            return buffer.toString()
        }

        val result = executeThirdOrderVignetteWithOutcome(
            topicPrompt = topicPrompt,
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            useHighThinking = useHighThinking,
            primaryCall = { streamText(primary, prompt) },
            fallbackCall = { streamText(fallbackVignetteModel, prompt) },
            repairCall = { repairPrompt, usedFallback ->
                val activeModel = if (usedFallback) fallbackVignetteModel else primary
                val activeTimeout = if (usedFallback) FALLBACK_TIMEOUT_MS else timeout
                withTimeout(activeTimeout) {
                    streamText(activeModel, repairPrompt)
                }
            },
            externalEvidenceContext = externalBlock
        )
        val generatedText = "${result.vignette.phase2DeductiveChain}. ${result.vignette.ethiopianVsInternational}"
        val claimSummary = ClinicalClaimVerifier.assessOutput(
            generatedText = generatedText,
            references = externalBundle.references,
            scenarioContext = "${result.vignette.clinicalVignette} $topicPrompt"
        )
        val enrichedProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = result.provenance.primaryModelName,
            fallbackModelName = result.provenance.fallbackModelName,
            usedFallbackModel = result.usedFallbackModel,
            searchToolAttached = result.provenance.searchToolAttached,
            searchInvoked = result.provenance.searchInvoked,
            groundingMetadataReturned = result.provenance.groundingMetadataReturned,
            externalSources = result.provenance.externalSources,
            librarySources = result.provenance.librarySources,
            libraryChunksCount = result.provenance.libraryChunksCount,
            structurallyValid = result.provenance.structurallyValid,
            clinicallyReviewed = false,
            retrievalUnavailable = externalBundle.isExternallyUnavailable,
            externalReferences = externalBundle.references,
            claimVerificationSummary = claimSummary,
            guidelineConflicts = externalBundle.conflicts,
            retrievalFromCache = externalBundle.isFromCache
        )
        return result.copy(provenance = enrichedProv)
    }

    suspend fun generateThirdOrderVignette(
        topicPrompt: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        useHighThinking: Boolean
    ): VignetteEntity = generateThirdOrderVignetteWithProvenance(
        topicPrompt = topicPrompt,
        subjectTrack = subjectTrack,
        examTrack = examTrack,
        useHighThinking = useHighThinking
    ).vignette

    private fun parseVignetteEntityFromJson(
        jsonStr: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack
    ): VignetteEntity {
        val json = JSONObject(jsonStr)
        val cleanPipe: (String) -> String = { sanitizeUpToDateReferences(it).replace("|", "/") }
        val auditSerialized = listOf(
            "A||${cleanPipe(json.getString("auditA"))}",
            "B||${cleanPipe(json.getString("auditB"))}",
            "C||${cleanPipe(json.getString("auditC"))}",
            "D||${cleanPipe(json.getString("auditD"))}",
            "E||${cleanPipe(json.getString("auditE"))}"
        ).joinToString(";;")

        val revSerialized = listOf(
            sanitizeUpToDateReferences(json.getString("revisionRow1")),
            sanitizeUpToDateReferences(json.getString("revisionRow2"))
        ).joinToString(";;")

        return VignetteEntity(
            id = "vig_ai_${UUID.randomUUID().toString().take(8)}",
            subjectTrackId = subjectTrack.id,
            examTracksCsv = examTrack.label,
            confidenceTag = "CHECK",
            title = sanitizeUpToDateReferences(json.getString("title")),
            clinicalVignette = sanitizeUpToDateReferences(json.getString("clinicalVignette")),
            optionA = sanitizeUpToDateReferences(json.getString("optionA")),
            optionB = sanitizeUpToDateReferences(json.getString("optionB")),
            optionC = sanitizeUpToDateReferences(json.getString("optionC")),
            optionD = sanitizeUpToDateReferences(json.getString("optionD")),
            optionE = sanitizeUpToDateReferences(json.getString("optionE")),
            correctOption = json.getString("correctOption").trim().uppercase().take(1),
            phase1ProbeHint = sanitizeUpToDateReferences(json.getString("phase1ProbeHint")),
            phase2DeductiveChain = sanitizeUpToDateReferences(json.getString("phase2DeductiveChain")),
            phase3DistractorAudit = auditSerialized,
            phase4RevisionRows = revSerialized,
            ethiopianVsInternational = sanitizeUpToDateReferences(json.getString("ethiopianVsInternational")),
            phase5SynapseLink = sanitizeUpToDateReferences(json.getString("phase5SynapseLink")),
            similarConceptFollowup = sanitizeUpToDateReferences(json.getString("similarConceptFollowup")),
            isAiGenerated = true
        )
    }

    internal suspend fun executeBatchItemWithFallbackOutcome(
        primaryModelName: String = "gemini-4-hydrogen",
        fallbackModelName: String = "gemini-3.5-flash-lite",
        primaryTimeoutMs: Long = HIGH_THINKING_TIMEOUT_MS,
        primaryCall: suspend () -> StreamAttemptPayload,
        fallbackCall: suspend () -> StreamAttemptPayload
    ): BatchGeneratedItemResult {
        val outcome = runDrillOrCaseWithGroundingOutcome(
            primaryCall = primaryCall,
            fallbackCall = fallbackCall,
            primaryTimeoutMs = primaryTimeoutMs
        )
        val payload = outcome.value
        val cleanSources = if (outcome.usedFallbackModel) emptyList() else payload.groundingSources.distinct()
        val metadataReturned = !outcome.usedFallbackModel &&
            (payload.groundingMetadataReturned || cleanSources.isNotEmpty())
        val provenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = primaryModelName,
            fallbackModelName = fallbackModelName,
            usedFallbackModel = outcome.usedFallbackModel,
            searchToolAttached = true,
            searchInvoked = !outcome.usedFallbackModel,
            groundingMetadataReturned = metadataReturned,
            externalSources = cleanSources,
            librarySources = emptyList()
        )
        return BatchGeneratedItemResult(
            rawJson = extractJsonObject(payload.text),
            groundingSources = cleanSources,
            usedFallbackModel = outcome.usedFallbackModel,
            primaryModelName = primaryModelName,
            activeModelName = provenance.activeModelName,
            fallbackModelName = fallbackModelName,
            searchToolAttached = true,
            groundingMetadataReturned = provenance.groundingMetadataReturned,
            provenance = provenance
        )
    }

    suspend fun generateBatchItemWithProvenance(
        leafId: String,
        leafName: String,
        specialtyTrackId: String,
        examFamilies: List<String>,
        difficultyTier: String,
        trapClass: String,
        acuity: String,
        existingTitles: List<String>
    ): BatchGeneratedItemResult {
        val avoidBlock = if (existingTitles.isEmpty()) {
            "None yet."
        } else {
            existingTitles.takeLast(20).joinToString(separator = "\n") { "- $it" }
        }
        val examCsv = examFamilies.joinToString(",").ifBlank { "ERMP_2027,USMLE_3" }
        val resolvedTrack = SubjectTrack.entries.firstOrNull {
            it.id.equals(specialtyTrackId.trim(), ignoreCase = true) ||
                it.name.equals(specialtyTrackId.trim(), ignoreCase = true)
        } ?: SubjectTrack.INTERNAL_MEDICINE
        val guidelineBlock = GuidelineReferenceRegistry.formatForPrompt(resolvedTrack, leafName)
        val externalBundle = evidenceRetriever.retrieveInternationalEvidence(
            subjectTrack = resolvedTrack,
            topicOrCase = leafName,
            maxPerSource = 2
        )
        val externalEvidenceSection = externalBundle.formatForPrompt().takeIf { it.isNotBlank() }
            ?.let { "\n\n$it" }
            .orEmpty()

        val prompt = """
            Generate EXACTLY ONE original 3rd-order or 4th-order multistep board-style clinical MCQ as a single raw JSON object (no markdown fences, no commentary before or after).
            Do NOT use the Socratic chat format for this response; output ONLY the JSON object below.

            Target leaf: $leafName (leaf_id: $leafId)
            Specialty track: $specialtyTrackId
            Exam families: $examCsv
            Difficulty tier: $difficultyTier
            Cognitive trap class: $trapClass
            Acuity: $acuity

            $guidelineBlock$externalEvidenceSection

            Existing titles already saved for this leaf (DO NOT reuse or closely mimic these scenarios):
            $avoidBlock

            Diversity & clinical accuracy rules:
            - Vary patient age, sex, pregnancy status (when clinically appropriate), setting (rural primary center vs urban tertiary hospital), and resource level.
            - Distinguish presumptive/working diagnoses from confirmed diagnoses.
            - Ensure ONLY ONE option is clinically defensible under the exact lead-in question; do not create false choices among parallel interventions.
            - Include multistep linked reasoning when appropriate (e.g., initial diagnosis -> drug resistance/complication -> regimen change; or treatment failure -> adherence/resistance/alternative diagnosis).

            Schema rules (strict — must pass automated validator):
            - Return ONE JSON object with these EXACT keys:
              {
                "id": "$leafId-draft",
                "title": "Short specific scenario title",
                "subject": "$specialtyTrackId",
                "exam_tracks": "$examCsv",
                "confidence_tag": "CHECK",
                "stem": "Third- or fourth-order clinical vignette WITHOUT naming the diagnosis. Include age, sex, presentation, vitals, and labs with units (at least 3 numbers with clinical/time/age units). NO buzzwords: never write 'classic', 'classically', 'textbook', or 'pathognomonic'. MUST end with an explicit unambiguous question lead-in ending with '?'.",
                "options": [
                  {"label": "A", "text": "Option A text", "correct": false},
                  {"label": "B", "text": "Option B text", "correct": true},
                  {"label": "C", "text": "Option C text", "correct": false},
                  {"label": "D", "text": "Option D text", "correct": false},
                  {"label": "E", "text": "Option E text", "correct": false}
                ],
                "probe": "Phase 1 Socratic hint before revealing options.",
                "deductive_chain": [
                  "Step 1 problem representation & discriminating clues",
                  "Step 2 certainty calibration & differential exclusion",
                  "Step 3 linked next-step/4th-order decision"
                ],
                "option_analysis": [
                  {"option_letter": "A", "verdict": "DISTRACTOR", "reason": "Why wrong here AND why tempting", "scenario_where_correct": "Scenario where A would be correct"},
                  {"option_letter": "B", "verdict": "CORRECT", "reason": "Why B is best", "scenario_where_correct": "Current case"},
                  {"option_letter": "C", "verdict": "DISTRACTOR", "reason": "Why wrong here AND why tempting", "scenario_where_correct": "Scenario where C would be correct"},
                  {"option_letter": "D", "verdict": "DISTRACTOR", "reason": "Why wrong here AND why tempting", "scenario_where_correct": "Scenario where D would be correct"},
                  {"option_letter": "E", "verdict": "DISTRACTOR", "reason": "Why wrong here AND why tempting", "scenario_where_correct": "Scenario where E would be correct"}
                ],
                "three_way": {
                  "initial_step": "Immediate stabilization / infection control / initial step",
                  "next_best_step": "Next best management step",
                  "confirmatory_test": "Definitive confirmatory test"
                },
                "guideline_matrix": [
                  {
                    "issue": "Key clinical management or threshold",
                    "ethiopian_stg_2021": "Local/national adaptation position (secondary reference) or 'not verified'",
                    "international": "Primary Tier 1/2 international guideline position or 'not verified'",
                    "year": "not verified",
                    "tag": "CHECK"
                  }
                ],
                "dose_monitoring": {
                  "agent": "Drug or intervention name",
                  "dose": "Dose tagged [CHECK] or 'not verified'",
                  "route": "Route",
                  "duration": "Duration or 'not verified'",
                  "monitoring": "Monitoring parameter",
                  "contraindication": "Key contraindication",
                  "tag": "CHECK"
                },
                "transfer_question": "Similar-concept follow-up mini-case and concise answer.",
                "pearl": "High-yield synapse link / takeaway."
              }
            - Exactly 5 non-empty options (A through E) with exactly ONE "correct": true.
            - deductive_chain must have 3 to 5 non-empty string steps.
            - option_analysis must contain all 5 letters A, B, C, D, E with non-empty verdict, reason, and scenario_where_correct.
            - Tagging rule: use [HIGH], [CHECK], or [CONTESTED] appropriately. Write "not verified" where any year, dose, or local guideline detail is uncertain. NEVER invent citations, page numbers, chapter numbers, or dates.
            - Content rule: write completely from scratch. Do not copy from any book or website. Never mention UpToDate.
        """.trimIndent()

        suspend fun runBatchModel(model: GenerativeModel): StreamAttemptPayload {
            val response = model.generateContent(prompt)
            val attemptSources = linkedSetOf<String>()
            val metadata = response.candidates.firstOrNull()?.groundingMetadata
            val sawMetadata = metadata != null && !metadata.groundingChunks.isNullOrEmpty()
            extractGroundingSourcesFromChunk(response, attemptSources)
            return StreamAttemptPayload(
                text = response.text.orEmpty(),
                groundingSources = attemptSources.toList(),
                groundingMetadataReturned = sawMetadata
            )
        }

        val batchResult = executeBatchItemWithFallbackOutcome(
            primaryCall = { runBatchModel(groundedTutorModel) },
            fallbackCall = { runBatchModel(fallbackTutorModel) }
        )
        val groundingRefs = if (batchResult.usedFallbackModel) {
            emptyList()
        } else {
            evidenceRetriever.enrichSearchGroundingSources(
                rawSources = batchResult.groundingSources,
                subjectTrack = resolvedTrack,
                topicOrCase = leafName
            )
        }
        val combinedRefs = InternationalMedicalEvidenceRegistry.rankRetrievedReferences(
            references = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(
                (externalBundle.references + groundingRefs).distinctBy {
                    it.doiOrPmid.ifBlank { it.sourceUrl.ifBlank { it.officialTitle.lowercase() } }
                }
            ),
            subjectTrack = resolvedTrack,
            topicOrCase = leafName
        )
        val conflicts = ClinicalClaimVerifier.detectGuidelineConflicts(combinedRefs)
        val claimSummary = ClinicalClaimVerifier.assessOutput(
            generatedText = batchResult.rawJson,
            references = combinedRefs,
            scenarioContext = leafName
        )
        val enrichedProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = batchResult.primaryModelName,
            fallbackModelName = batchResult.fallbackModelName,
            usedFallbackModel = batchResult.usedFallbackModel,
            searchToolAttached = batchResult.searchToolAttached,
            searchInvoked = !batchResult.usedFallbackModel && batchResult.searchToolAttached,
            groundingMetadataReturned = batchResult.groundingMetadataReturned,
            externalSources = batchResult.groundingSources,
            librarySources = emptyList(),
            retrievalUnavailable = externalBundle.isExternallyUnavailable && batchResult.groundingSources.isEmpty(),
            externalReferences = combinedRefs,
            claimVerificationSummary = claimSummary,
            guidelineConflicts = conflicts,
            retrievalFromCache = externalBundle.isFromCache
        )
        return batchResult.copy(provenance = enrichedProv)
    }

    suspend fun generateBatchItem(
        leafId: String,
        leafName: String,
        specialtyTrackId: String,
        examFamilies: List<String>,
        difficultyTier: String,
        trapClass: String,
        acuity: String,
        existingTitles: List<String>
    ): String = generateBatchItemWithProvenance(
        leafId = leafId,
        leafName = leafName,
        specialtyTrackId = specialtyTrackId,
        examFamilies = examFamilies,
        difficultyTier = difficultyTier,
        trapClass = trapClass,
        acuity = acuity,
        existingTitles = existingTitles
    ).rawJson

    private fun extractJsonObject(rawText: String): String {
        val stripped = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstBrace = stripped.indexOf('{')
        val lastBrace = stripped.lastIndexOf('}')
        return if (firstBrace >= 0 && lastBrace > firstBrace) {
            stripped.substring(firstBrace, lastBrace + 1)
        } else {
            stripped
        }
    }

    suspend fun generateLowLatencyAnkiPair(
        topic: String,
        subjectTrack: SubjectTrack
    ): List<AnkiCardEntity> {
        val prompt = """
            Generate a Two-Track Anki card pair for Subject: ${subjectTrack.displayName} on topic: $topic.
            Track 1 (Cloze): Rapid factual recall using {{c1::...}} deletion.
            Track 2 (Basic HTML Vignette): 3rd-order vignette with <br>, <b>, <i> tags and options A-E. Replace any internal '|' pipe characters with '/'.
        """.trimIndent()

        val jsonStr = runWithFallback(
            primary = lowLatencyAnkiModel,
            fallback = fallbackAnkiModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonStr)
        val uid = UUID.randomUUID().toString().take(8)
        val sanitizeHtml = { s: String -> s.replace("|", "/") }

        return listOf(
            AnkiCardEntity(
                id = "anki_ai_c_$uid",
                track = AnkiCardTrack.CLOZE_TSV.name,
                subjectTrackId = subjectTrack.id,
                front = json.getString("clozeFront").replace("\t", " "),
                back = json.getString("clozeBack").replace("\t", " "),
                extra = json.optString("clozeExtra", "Fast Recall (Gemini 3.1 Flash-Lite)"),
                confidenceTag = "CHECK",
                isAiGenerated = true
            ),
            AnkiCardEntity(
                id = "anki_ai_v_$uid",
                track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
                subjectTrackId = subjectTrack.id,
                front = sanitizeHtml(json.getString("basicVignetteFront")),
                back = sanitizeHtml(json.getString("basicVignetteBack")),
                extra = sanitizeHtml(json.optString("basicVignetteExtra", "Verify vs primary guideline")),
                confidenceTag = "CHECK",
                isAiGenerated = true
            )
        )
    }

    suspend fun summarizeLibraryPages(
        pagesText: String,
        startPage: Int,
        endPage: Int,
        lengthOutputHint: String,
        instructionPrompt: String
    ): String {
        val prompt = buildString {
            append(instructionPrompt)
            append("\nOutput length: ")
            append(lengthOutputHint)
            append("\nPages included: ")
            append(startPage)
            append(" to ")
            append(endPage)
            append("\n\nSOURCE TEXT:\n")
            append(pagesText)
        }

        return runWithFallback(
            primary = standardTutorModel,
            fallback = fallbackTutorModel,
            primaryTimeoutMs = PRIMARY_TIMEOUT_MS
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            val result = buffer.toString().trim()
            if (result.isBlank()) {
                throw IllegalStateException("Gemini returned an empty summary.")
            }
            result
        }
    }

    suspend fun askAboutLibraryPages(
        pagesText: String,
        startPage: Int,
        endPage: Int,
        question: String,
        conversationHistory: List<Pair<String, String>>,
        instructionPrompt: String
    ): String {
        val prompt = buildString {
            append(instructionPrompt)
            append("\nPages supplied: ")
            append(startPage)
            append(" to ")
            append(endPage)
            if (conversationHistory.isNotEmpty()) {
                append("\n\nPRIOR CONVERSATION IN THIS SHEET (most recent last):")
                conversationHistory.forEachIndexed { idx, (prevQ, prevA) ->
                    append("\nTurn ").append(idx + 1).append(" Question: ").append(prevQ)
                    append("\nTurn ").append(idx + 1).append(" Answer: ").append(prevA)
                }
            }
            append("\n\nSUPPLIED PAGES TEXT:\n")
            append(pagesText)
            append("\n\nUSER QUESTION:\n")
            append(question)
        }

        return runWithFallback(
            primary = standardTutorModel,
            fallback = fallbackTutorModel,
            primaryTimeoutMs = PRIMARY_TIMEOUT_MS
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            val result = buffer.toString().trim()
            if (result.isBlank()) {
                throw IllegalStateException("Gemini returned an empty answer.")
            }
            result
        }
    }

    // --- Additive Socratic Drill & Case-Analysis Modes (existing socraticSystemInstruction preserved above) ---

    private val socraticDrillAndCaseSystemInstruction: Content by lazy {
        content {
            text(ClinicalReasoningPolicy.buildDrillAndCaseSystemInstruction())
        }
    }

    private val socraticDrillSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "stem" to Schema.string("Third- or fourth-order clinical vignette stem with age, vitals, and key labs/findings ending cleanly with the explicit questionLeadIn. MUST contain NO hint, NO answer clue, and NO diagnosis label."),
                "questionLeadIn" to Schema.string("Explicit, unambiguous question sentence asked at the end of the stem (must end with '?')."),
                "questionIntent" to Schema.enumeration(
                    listOf(
                        "DIAGNOSIS",
                        "INVESTIGATION",
                        "INITIAL_MANAGEMENT",
                        "NEXT_BEST_STEP",
                        "DEFINITIVE_TREATMENT",
                        "COMPLICATION",
                        "MONITORING",
                        "PROGNOSIS",
                        "PREVENTION"
                    ),
                    "Primary exam question intent"
                ),
                "reasoningLevel" to Schema.enumeration(
                    listOf("THIRD_ORDER", "FOURTH_ORDER", "MULTISTEP_LINKED"),
                    "Cognitive reasoning order"
                ),
                "clinicalCertainty" to Schema.enumeration(
                    listOf(
                        "CONFIRMED_DIAGNOSIS",
                        "PROBABLE_DIAGNOSIS",
                        "WORKING_DIAGNOSIS",
                        "DIFFERENTIAL_DIAGNOSIS",
                        "UNCONFIRMED_FINDINGS",
                        "PENDING_INVESTIGATIONS"
                    ),
                    "Diagnostic certainty status of the vignette"
                ),
                "ambiguityStatus" to Schema.enumeration(
                    listOf(
                        "VALID_SINGLE_BEST_ANSWER",
                        "AMBIGUOUS",
                        "INSUFFICIENT_INFORMATION",
                        "MULTIPLE_DEFENSIBLE_OPTIONS",
                        "REQUIRES_GUIDELINE_VERIFICATION"
                    ),
                    "Self-audit status: only mark VALID_SINGLE_BEST_ANSWER if exactly one option is defensible under questionLeadIn"
                ),
                "ambiguityReason" to Schema.string("Empty if VALID_SINGLE_BEST_ANSWER; otherwise explain why multiple options or missing info create ambiguity."),
                "parallelInterventionsNote" to Schema.string("Note any real-world parallel clinical actions (e.g. infection control + specimen/molecular testing + initial therapy) so learners understand sequence vs simultaneity."),
                "optionA" to Schema.string("Option A text without letter prefix"),
                "optionB" to Schema.string("Option B text without letter prefix"),
                "optionC" to Schema.string("Option C text without letter prefix"),
                "optionD" to Schema.string("Option D text without letter prefix"),
                "optionE" to Schema.string("Option E text without letter prefix"),
                "correctOption" to Schema.enumeration(listOf("A", "B", "C", "D", "E"), "Single best option letter"),
                "diagnosisAndMechanism" to Schema.string("Problem representation, clinical certainty framing, definitive/working diagnosis, and reasoning chain making the correct action right."),
                "distractorA" to Schema.string("Specific clinical scenario in which Option A would have been correct."),
                "distractorB" to Schema.string("Specific clinical scenario in which Option B would have been correct."),
                "distractorC" to Schema.string("Specific clinical scenario in which Option C would have been correct."),
                "distractorD" to Schema.string("Specific clinical scenario in which Option D would have been correct."),
                "distractorE" to Schema.string("Specific clinical scenario in which Option E would have been correct."),
                "whyWrongA" to Schema.string("Why Option A is incorrect under this exact lead-in (or why it is correct if A is the key)."),
                "whyWrongB" to Schema.string("Why Option B is incorrect under this exact lead-in (or why it is correct if B is the key)."),
                "whyWrongC" to Schema.string("Why Option C is incorrect under this exact lead-in (or why it is correct if C is the key)."),
                "whyWrongD" to Schema.string("Why Option D is incorrect under this exact lead-in (or why it is correct if D is the key)."),
                "whyWrongE" to Schema.string("Why Option E is incorrect under this exact lead-in (or why it is correct if E is the key)."),
                "whyTemptingA" to Schema.string("Why a resident might be tempted by Option A."),
                "whyTemptingB" to Schema.string("Why a resident might be tempted by Option B."),
                "whyTemptingC" to Schema.string("Why a resident might be tempted by Option C."),
                "whyTemptingD" to Schema.string("Why a resident might be tempted by Option D."),
                "whyTemptingE" to Schema.string("Why a resident might be tempted by Option E."),
                "threeWayDiscrimination" to Schema.string("Explicitly distinguish: (1) Immediate stabilization / infection control, (2) Next best diagnostic step vs. confirmatory test, (3) Next best therapeutic step vs. definitive management, plus parallel actions."),
                "doseAndMonitoring" to Schema.string("Patient-specific agent, dose, route, duration, monitoring, and contraindication that changes choice (state 'patient weight/renal function needed' if absent; never invent weight). Tag every dose/cut-off/window [HIGH], [CHECK], or [CONTESTED]."),
                "pearl" to Schema.string("One single concise board-exam takeaway sentence."),
                "guidelineSource" to Schema.string("Reconciled Ethiopian national / WHO / specialty guideline names and years (or 'year not verified'). Never cite UpToDate.")
            )
        )
    }

    private val primaryDrillModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = socraticDrillSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            tools = listOf(Tool.googleSearch()),
            systemInstruction = socraticDrillAndCaseSystemInstruction
        )
    }

    private val fallbackDrillModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = socraticDrillSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = socraticDrillAndCaseSystemInstruction
        )
    }

    private val caseAnalysisSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "clinicalCertaintySummary" to Schema.string("Explicitly distinguish confirmed, probable/presumptive, working, differential, unconfirmed, and pending items."),
                "missingVariablesNote" to Schema.string("List missing vital signs, patient weight, renal/hepatic function, or key history needed before scoring or weight-based dosing; empty if complete."),
                "triageAndRedFlags" to Schema.string("Distinguish immediate life threats, physiologic instability, infection control/isolation, emergency stabilization, and admission criteria. Do NOT assign CTAS/ESI/NEWS2 or invent time targets without protocol basis. Tag windows [HIGH]/[CHECK]/[CONTESTED]."),
                "history" to Schema.string("Focused history questions that shift diagnostic probability or change immediate management."),
                "examinationWithVitals" to Schema.string("Separate actually reported exam findings/vitals from needed bedside examinations. NEVER invent missing vital signs."),
                "differential" to Schema.string("Ranked differential diagnosis with supporting and refuting features; never dismiss a diagnosis based on a non-specific or low-sensitivity screening test."),
                "investigationsInTiers" to Schema.string("Group into Immediate bedside, Confirmatory, Treatment-guiding, Baseline safety, and Follow-up tests; explain how each changes management and avoid low-value testing."),
                "severityClassification" to Schema.string("Validated severity classification when criteria are supplied; if data is insufficient, state verbatim: 'Formal severity classification cannot be reliably assigned from the available information.' Distinguish radiologic extent from physiologic severity."),
                "managementPhasesWithTimeTargets" to Schema.string("Immediate stabilization, Infection control, Initial empiric, Definitive, Supportive care, Monitoring, Complications & treatment failure. Never invent weight; mark unverified doses [CHECK]."),
                "documentationSummary" to Schema.string("Clean copyable de-identified clinical note separating completed, ordered, pending, working, confirmed, proposed, and administered items without inventing documentation."),
                "guidelineNotes" to Schema.string("Prioritized Ethiopian national -> WHO -> specialty society guidelines with year (or 'year not verified'). Compare differences explicitly. Never cite UpToDate.")
            )
        )
    }

    private val primaryCaseAnalysisModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = caseAnalysisSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            tools = listOf(Tool.googleSearch()),
            systemInstruction = socraticDrillAndCaseSystemInstruction
        )
    }

    private val fallbackCaseAnalysisModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = caseAnalysisSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = socraticDrillAndCaseSystemInstruction
        )
    }

    internal fun buildSocraticDrillPrompt(
        topic: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String? = null
    ): String {
        val guidelineBlock = GuidelineReferenceRegistry.formatForPrompt(subjectTrack, topic)
        val basePrompt = """
            Generate ONE 3rd-order or 4th-order multistep board-style clinical drill case calibrated to ${examTrack.label} (${subjectTrack.displayName}).
            Topic: $topic

            $guidelineBlock

            Strict requirements:
            - stem: Present the patient vignette with no hint, no diagnosis reveal, and no buzzwords ("classic", "textbook", "pathognomonic"), ending cleanly with the explicit questionLeadIn.
            - questionLeadIn & questionIntent: State an explicit, unambiguous question ending with '?' matched to ONE questionIntent (DIAGNOSIS, INVESTIGATION, INITIAL_MANAGEMENT, NEXT_BEST_STEP, DEFINITIVE_TREATMENT, COMPLICATION, MONITORING, PROGNOSIS, or PREVENTION).
            - reasoningLevel & clinicalCertainty: Explicitly classify 3rd/4th-order level and distinguish confirmed vs. probable/working/unconfirmed clinical findings.
            - Provide 5 mutually exclusive options (A to E) without letter prefixes. Ensure ONLY ONE option is best under the exact lead-in wording; never pit parallel real-world actions (like isolation vs. molecular test vs. empiric Rx) against each other unless the lead-in narrows the exact decision domain.
            - correctOption: Exactly one letter from A, B, C, D, or E.
            - diagnosisAndMechanism: Frame problem representation, certainty, and pathophysiology/reasoning chain.
            - distractorA..distractorE + whyWrongA..E + whyTemptingA..E: Explain why every wrong option is incorrect here, why it is tempting, and the specific scenario where it would be correct.
            - threeWayDiscrimination: Clearly separate immediate stabilization/infection control, next best diagnostic vs confirmatory test, and initial vs definitive treatment, plus parallel clinical steps.
            - doseAndMonitoring: Patient-specific regimen, dose, route, duration, monitoring, and contraindication. Never invent patient weight or renal function; note if missing.
            - pearl: Exactly one concise sentence.
            - Mark EVERY drug dose, lab cut-off, scoring threshold, and time window as [HIGH], [CHECK], or [CONTESTED].
            - Name guidelines with their year where known, or write "year not verified". Never cite UpToDate; use "consistent with standard tertiary-reference teaching".
        """.trimIndent()
        val cleanLibraryContext = libraryContext?.trim().orEmpty()
        if (cleanLibraryContext.isEmpty()) return basePrompt
        return buildString {
            append(basePrompt)
            append("\n\nLIBRARY CONTEXT:\n")
            append(cleanLibraryContext)
            append("\n\nLibrary context instructions:\n")
            append("- Cite the source name and page for each claim that comes from this block.\n")
            append("- Do not name the diagnosis or the answer in the stem.")
        }
    }

    internal fun getPrimaryDrillModelForTest(): GenerativeModel = primaryDrillModel

    internal fun getPrimaryCaseAnalysisModelForTest(): GenerativeModel = primaryCaseAnalysisModel

    internal fun extractGroundingSourcesFromChunk(
        chunk: GenerateContentResponse,
        sourcesFound: MutableSet<String>
    ) {
        val metadata = chunk.candidates.firstOrNull()?.groundingMetadata ?: return
        val snippetsByChunkIndex = mutableMapOf<Int, String>()
        metadata.groundingSupports.forEach { support ->
            val snippetText = support.segment.text.trim()
            if (snippetText.isNotEmpty()) {
                support.groundingChunkIndices.forEach { idx ->
                    val existing = snippetsByChunkIndex[idx]
                    if (existing == null) {
                        snippetsByChunkIndex[idx] = snippetText.take(260)
                    } else if (!existing.contains(snippetText) && existing.length < 260) {
                        snippetsByChunkIndex[idx] = "$existing ${snippetText}".take(260)
                    }
                }
            }
        }
        metadata.groundingChunks.forEachIndexed { idx, gChunk ->
            val web = gChunk.web
            val title = web?.title
            val uri = web?.uri
            if (!uri.isNullOrBlank()) {
                val base = if (!title.isNullOrBlank()) "$title — $uri" else uri
                val snippet = snippetsByChunkIndex[idx]
                sourcesFound.add(if (!snippet.isNullOrBlank()) "$base | Snippet: $snippet" else base)
            }
        }
    }

    internal fun isCombinedSearchThinkingRejection(e: Throwable): Boolean {
        val message = generateSequence(e) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()
        if ("app check" in message) return false
        if (e is TimeoutCancellationException || e is RequestTimeoutException || e is QuotaExceededException) {
            return false
        }
        if (e is ServerException && (
                TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                    TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
                )
        ) {
            return false
        }
        val mentionsCombinedRejection = listOf(
            "thinking",
            "google_search",
            "google search",
            "search",
            "grounding",
            "tool",
            "tools",
            "response_mime_type",
            "response_schema",
            "unsupported",
            "not supported",
            "cannot be used",
            "combination",
            "invalid argument",
            "invalid_argument",
            "400"
        ).any { it in message }
        return mentionsCombinedRejection ||
            (e is ServerException && NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message))
    }

    internal suspend fun <T> runDrillOrCaseWithGroundingOutcome(
        primaryCall: suspend () -> T,
        fallbackCall: suspend () -> T,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS
    ): GroundingExecutionOutcome<T> {
        try {
            return GroundingExecutionOutcome(
                value = withTimeout(primaryTimeoutMs) { primaryCall() },
                usedFallbackModel = false
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary drill/case model timed out after ${primaryTimeoutMs}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCombinedSearchThinkingRejection(e)) {
                Log.e(TAG, "Combined search/thinking request rejected by API: ${e.message}", e)
                throw IllegalStateException(SEARCH_HIGH_THINKING_REJECTED_MESSAGE, e)
            }
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary drill/case model hit transient error; failing over", e)
        }
        return GroundingExecutionOutcome(
            value = withTimeout(FALLBACK_TIMEOUT_MS) { fallbackCall() },
            usedFallbackModel = true
        )
    }

    internal suspend fun <T> runDrillOrCaseWithGrounding(
        primaryCall: suspend () -> T,
        fallbackCall: suspend () -> T,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS
    ): T = runDrillOrCaseWithGroundingOutcome(primaryCall, fallbackCall, primaryTimeoutMs).value

    suspend fun generateSocraticDrillCase(
        topic: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String? = null
    ): SocraticDrillCase {
        val externalBundle = evidenceRetriever.retrieveInternationalEvidence(
            subjectTrack = subjectTrack,
            topicOrCase = topic,
            maxPerSource = 2
        )
        val basePrompt = buildSocraticDrillPrompt(
            topic = topic,
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            libraryContext = libraryContext
        )
        val externalBlock = externalBundle.formatForPrompt().takeIf { it.isNotBlank() }
        val prompt = if (externalBlock != null) "$basePrompt\n\n$externalBlock" else basePrompt

        val outcome = runDrillOrCaseWithGroundingOutcome(
            primaryCall = { streamModelWithGrounding(primaryDrillModel, prompt) },
            fallbackCall = { streamModelWithGrounding(fallbackDrillModel, prompt) },
            primaryTimeoutMs = PRIMARY_TIMEOUT_MS
        )

        val (initialJsonStr, groundingSources) = outcome.value
        val activeModel = if (outcome.usedFallbackModel) fallbackDrillModel else primaryDrillModel
        val activeTimeout = if (outcome.usedFallbackModel) FALLBACK_TIMEOUT_MS else PRIMARY_TIMEOUT_MS
        val guidelineContext = GuidelineReferenceRegistry.formatForPrompt(subjectTrack, topic)

        val drillCase = ClinicalValidationPipeline.executeDrillWithValidationAndRepair(
            initialRawJson = initialJsonStr,
            initialGroundingSources = groundingSources,
            usedFallback = outcome.usedFallbackModel,
            parseJsonToCase = { raw, sources, isFallback ->
                parseDrillCaseFromJson(
                    jsonStr = raw,
                    topic = topic,
                    subjectTrack = subjectTrack,
                    examTrack = examTrack,
                    groundingSources = sources,
                    isGroundingFallback = isFallback
                )
            },
            repairCall = { repairPrompt ->
                withTimeout(activeTimeout) {
                    streamModelWithGrounding(activeModel, repairPrompt)
                }
            },
            originalTopic = topic,
            libraryContext = libraryContext,
            guidelineContext = guidelineContext,
            externalEvidenceContext = externalBlock
        )

        val groundingRefs = if (outcome.usedFallbackModel) {
            emptyList()
        } else {
            evidenceRetriever.enrichSearchGroundingSources(
                rawSources = drillCase.groundingSources,
                subjectTrack = subjectTrack,
                topicOrCase = topic
            )
        }
        val combinedRefs = InternationalMedicalEvidenceRegistry.rankRetrievedReferences(
            references = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(
                (externalBundle.references + groundingRefs).distinctBy {
                    it.doiOrPmid.ifBlank { it.sourceUrl.ifBlank { it.officialTitle.lowercase() } }
                }
            ),
            subjectTrack = subjectTrack,
            topicOrCase = topic
        )
        val conflicts = ClinicalClaimVerifier.detectGuidelineConflicts(combinedRefs)
        val claimSummary = ClinicalClaimVerifier.assessOutput(
            generatedText = "${drillCase.diagnosisAndMechanism}. ${drillCase.doseAndMonitoring}. ${drillCase.threeWayDiscrimination}",
            references = combinedRefs,
            scenarioContext = "${drillCase.stem} $topic"
        )
        val baseProv = drillCase.evidenceProvenance
        val enrichedProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = baseProv?.primaryModelName ?: "gemini-4-hydrogen",
            fallbackModelName = baseProv?.fallbackModelName ?: "gemini-3.5-flash-lite",
            usedFallbackModel = outcome.usedFallbackModel,
            searchToolAttached = !outcome.usedFallbackModel,
            searchInvoked = !outcome.usedFallbackModel,
            groundingMetadataReturned = !outcome.usedFallbackModel && drillCase.groundingSources.isNotEmpty(),
            externalSources = if (outcome.usedFallbackModel) emptyList() else drillCase.groundingSources,
            librarySources = baseProv?.librarySources.orEmpty(),
            libraryChunksCount = baseProv?.libraryChunksCount ?: drillCase.librarySourceCount,
            structurallyValid = drillCase.ambiguityStatus == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
            clinicallyReviewed = false,
            retrievalUnavailable = externalBundle.isExternallyUnavailable && drillCase.groundingSources.isEmpty(),
            externalReferences = combinedRefs,
            claimVerificationSummary = claimSummary,
            guidelineConflicts = conflicts,
            retrievalFromCache = externalBundle.isFromCache
        )
        return drillCase.copy(evidenceProvenance = enrichedProv)
    }

    private suspend fun streamModelWithGrounding(
        model: GenerativeModel,
        prompt: String
    ): Pair<String, List<String>> {
        val buffer = StringBuilder()
        val sourcesFound = linkedSetOf<String>()
        model.generateContentStream(prompt).collect { chunk ->
            buffer.append(chunk.text.orEmpty())
            extractGroundingSourcesFromChunk(chunk, sourcesFound)
        }
        return buffer.toString() to sourcesFound.toList()
    }

    private fun parseDrillCaseFromJson(
        jsonStr: String,
        topic: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        groundingSources: List<String>,
        isGroundingFallback: Boolean
    ): SocraticDrillCase {
        val json = JSONObject(jsonStr)
        val correct = json.optString("correctOption", "A").trim().uppercase().take(1)
            .takeIf { it in setOf("A", "B", "C", "D", "E") } ?: "A"

        val options = listOf(
            SocraticDrillOption("A", sanitizeUpToDateReferences(json.getString("optionA").trim())),
            SocraticDrillOption("B", sanitizeUpToDateReferences(json.getString("optionB").trim())),
            SocraticDrillOption("C", sanitizeUpToDateReferences(json.getString("optionC").trim())),
            SocraticDrillOption("D", sanitizeUpToDateReferences(json.getString("optionD").trim())),
            SocraticDrillOption("E", sanitizeUpToDateReferences(json.getString("optionE").trim()))
        )

        val distractors = listOf("A", "B", "C", "D", "E").map { letter ->
            SocraticDistractorNote(
                letter = letter,
                whenCorrect = sanitizeUpToDateReferences(
                    json.optString("distractor$letter", "Review when option $letter is indicated.").trim()
                )
            )
        }

        val distractorDetails = listOf("A", "B", "C", "D", "E").map { letter ->
            SocraticDistractorDetail(
                letter = letter,
                whyWrongHere = sanitizeUpToDateReferences(json.optString("whyWrong$letter", "").trim()),
                whyTempting = sanitizeUpToDateReferences(json.optString("whyTempting$letter", "").trim()),
                whenCorrect = sanitizeUpToDateReferences(
                    json.optString("distractor$letter", "Review when option $letter is indicated.").trim()
                )
            )
        }

        return SocraticDrillCase(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            topic = topic.trim(),
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            stem = sanitizeUpToDateReferences(json.getString("stem").trim()),
            options = options,
            correctOption = correct,
            diagnosisAndMechanism = sanitizeUpToDateReferences(json.getString("diagnosisAndMechanism").trim()),
            distractorEliminations = distractors,
            threeWayDiscrimination = sanitizeUpToDateReferences(json.getString("threeWayDiscrimination").trim()),
            doseAndMonitoring = sanitizeUpToDateReferences(json.getString("doseAndMonitoring").trim()),
            pearl = sanitizeUpToDateReferences(json.getString("pearl").trim()),
            guidelineSource = sanitizeUpToDateReferences(json.optString("guidelineSource", "").trim()),
            groundingSources = groundingSources,
            questionLeadIn = sanitizeUpToDateReferences(json.optString("questionLeadIn", "").trim()),
            questionIntent = QuestionIntent.fromWire(json.optString("questionIntent")),
            reasoningLevel = ReasoningLevel.fromWire(json.optString("reasoningLevel")),
            clinicalCertainty = ClinicalCertainty.fromWire(json.optString("clinicalCertainty")),
            ambiguityStatus = AmbiguityStatus.fromWire(json.optString("ambiguityStatus")),
            ambiguityReason = sanitizeUpToDateReferences(json.optString("ambiguityReason", "").trim()),
            parallelInterventionsNote = sanitizeUpToDateReferences(json.optString("parallelInterventionsNote", "").trim()),
            distractorDetails = distractorDetails,
            isGroundingFallback = isGroundingFallback
        )
    }

    internal fun buildCaseAnalysisPrompt(
        caseText: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String? = null
    ): String {
        val guidelineBlock = GuidelineReferenceRegistry.formatForPrompt(subjectTrack, caseText)
        val basePrompt = """
            Analyze the following de-identified clinical case for a medical resident (${examTrack.label} · ${subjectTrack.displayName}).

            $guidelineBlock

            Return all required structured sections with strict clinical accuracy:
            1. triageAndRedFlags: Distinguish immediate life threats, physiologic instability, infection control/isolation, emergency intervention, and admission criteria. Do NOT assign CTAS/ESI/NEWS2 without sufficient vitals/clinical parameters. Do NOT invent time targets without guideline/protocol basis.
            2. history: Focused history items that meaningfully change diagnostic probability or immediate management.
            3. examinationWithVitals: Clearly separate reported exam/vital findings from needed bedside exams. NEVER invent missing vital signs.
            4. differential: Ranked differential with supporting and refuting features. Never dismiss a diagnosis based on a non-specific or low-sensitivity screening test (e.g., negative AFB smear does not exclude TB).
            5. investigationsInTiers: Group into Immediate bedside, Confirmatory, Treatment-guiding, Baseline safety, and Follow-up tests; explain how each alters management and avoid unnecessary/low-value tests.
            6. severityClassification: Provide validated severity scores ONLY when sufficient information exists; otherwise state verbatim: "${ClinicalAmbiguityEngine.INSUFFICIENT_SEVERITY_STATEMENT}". Distinguish radiologic extent from physiologic severity.
            7. managementPhasesWithTimeTargets: Immediate stabilization, Infection control, Initial empiric, Definitive, Supportive care, Monitoring, Complications & treatment failure. Use patient-specific dosing & verified guideline basis; NEVER invent patient weight or renal status.
            8. documentationSummary: Clean copyable de-identified summary separating completed, ordered, pending, working, confirmed, proposed, and administered actions without fabricating fictional documentation.

            Mandatory rules:
            - Mark EVERY dose, lab cut-off, scoring threshold, and time window as [HIGH], [CHECK], or [CONTESTED].
            - Name guidelines and year where known, or write "year not verified". Compare Ethiopian vs WHO/international guidance where they differ.
            - Never cite UpToDate; use "consistent with standard tertiary-reference teaching".

            DE-IDENTIFIED CASE:
            $caseText
        """.trimIndent()
        val cleanLibraryContext = libraryContext?.trim().orEmpty()
        if (cleanLibraryContext.isEmpty()) return basePrompt
        return buildString {
            append(basePrompt)
            append("\n\nLIBRARY CONTEXT:\n")
            append(cleanLibraryContext)
            append("\n\nLibrary context instructions:\n")
            append("- Cite the source name and page for each claim that comes from this block.")
        }
    }

    suspend fun analyzeClinicalCase(
        caseText: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String? = null
    ): CaseAnalysisReport {
        val externalBundle = evidenceRetriever.retrieveInternationalEvidence(
            subjectTrack = subjectTrack,
            topicOrCase = caseText,
            maxPerSource = 2
        )
        val basePrompt = buildCaseAnalysisPrompt(
            caseText = caseText,
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            libraryContext = libraryContext
        )
        val externalBlock = externalBundle.formatForPrompt().takeIf { it.isNotBlank() }
        val prompt = if (externalBlock != null) "$basePrompt\n\n$externalBlock" else basePrompt

        val outcome = runDrillOrCaseWithGroundingOutcome(
            primaryCall = { streamModelWithGrounding(primaryCaseAnalysisModel, prompt) },
            fallbackCall = { streamModelWithGrounding(fallbackCaseAnalysisModel, prompt) },
            primaryTimeoutMs = PRIMARY_TIMEOUT_MS
        )

        val (initialJsonStr, groundingSources) = outcome.value
        val activeModel = if (outcome.usedFallbackModel) fallbackCaseAnalysisModel else primaryCaseAnalysisModel
        val activeTimeout = if (outcome.usedFallbackModel) FALLBACK_TIMEOUT_MS else PRIMARY_TIMEOUT_MS
        val guidelineContext = GuidelineReferenceRegistry.formatForPrompt(subjectTrack, caseText)

        val report = ClinicalValidationPipeline.executeCaseAnalysisWithValidationAndRepair(
            caseText = caseText,
            initialRawJson = initialJsonStr,
            initialGroundingSources = groundingSources,
            usedFallback = outcome.usedFallbackModel,
            parseJsonToReport = { raw, sources, isFallback ->
                parseCaseReportFromJson(raw, sources, isFallback)
            },
            repairCall = { repairPrompt ->
                withTimeout(activeTimeout) {
                    streamModelWithGrounding(activeModel, repairPrompt)
                }
            },
            libraryContext = libraryContext,
            guidelineContext = guidelineContext,
            externalEvidenceContext = externalBlock
        )

        val groundingRefs = if (outcome.usedFallbackModel) {
            emptyList()
        } else {
            evidenceRetriever.enrichSearchGroundingSources(
                rawSources = report.groundingSources,
                subjectTrack = subjectTrack,
                topicOrCase = caseText
            )
        }
        val combinedRefs = InternationalMedicalEvidenceRegistry.rankRetrievedReferences(
            references = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(
                (externalBundle.references + groundingRefs).distinctBy {
                    it.doiOrPmid.ifBlank { it.sourceUrl.ifBlank { it.officialTitle.lowercase() } }
                }
            ),
            subjectTrack = subjectTrack,
            topicOrCase = caseText
        )
        val conflicts = ClinicalClaimVerifier.detectGuidelineConflicts(combinedRefs)
        val claimSummary = ClinicalClaimVerifier.assessOutput(
            generatedText = "${report.triageAndRedFlags}. ${report.investigationsInTiers}. ${report.managementPhasesWithTimeTargets}",
            references = combinedRefs,
            scenarioContext = caseText
        )
        val baseProv = report.evidenceProvenance
        val enrichedProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = baseProv?.primaryModelName ?: "gemini-4-hydrogen",
            fallbackModelName = baseProv?.fallbackModelName ?: "gemini-3.5-flash-lite",
            usedFallbackModel = outcome.usedFallbackModel,
            searchToolAttached = !outcome.usedFallbackModel,
            searchInvoked = !outcome.usedFallbackModel,
            groundingMetadataReturned = !outcome.usedFallbackModel && report.groundingSources.isNotEmpty(),
            externalSources = if (outcome.usedFallbackModel) emptyList() else report.groundingSources,
            librarySources = baseProv?.librarySources.orEmpty(),
            libraryChunksCount = baseProv?.libraryChunksCount ?: report.librarySourceCount,
            structurallyValid = report.validationWarnings.none { it.startsWith("Missing ") },
            clinicallyReviewed = false,
            retrievalUnavailable = externalBundle.isExternallyUnavailable && report.groundingSources.isEmpty(),
            externalReferences = combinedRefs,
            claimVerificationSummary = claimSummary,
            guidelineConflicts = conflicts,
            retrievalFromCache = externalBundle.isFromCache
        )
        return report.copy(evidenceProvenance = enrichedProv)
    }

    private fun parseCaseReportFromJson(
        jsonStr: String,
        groundingSources: List<String>,
        isGroundingFallback: Boolean
    ): CaseAnalysisReport {
        val json = JSONObject(jsonStr)
        return CaseAnalysisReport(
            triageAndRedFlags = json.getString("triageAndRedFlags").trim(),
            history = json.getString("history").trim(),
            examinationWithVitals = json.getString("examinationWithVitals").trim(),
            differential = json.getString("differential").trim(),
            investigationsInTiers = json.getString("investigationsInTiers").trim(),
            severityClassification = json.getString("severityClassification").trim(),
            managementPhasesWithTimeTargets = json.getString("managementPhasesWithTimeTargets").trim(),
            documentationSummary = json.getString("documentationSummary").trim(),
            guidelineNotes = json.optString("guidelineNotes", "").trim(),
            groundingSources = groundingSources,
            clinicalCertaintySummary = json.optString("clinicalCertaintySummary", "").trim(),
            missingVariablesNote = json.optString("missingVariablesNote", "").trim(),
            isGroundingFallback = isGroundingFallback
        ).sanitized()
    }

    internal suspend fun executeIndexedLibraryAnswerWithFallbackOutcome(
        useWebSearch: Boolean,
        hasLibraryChunks: Boolean = !useWebSearch,
        primaryModelName: String = "gemini-4-hydrogen",
        fallbackModelName: String = "gemini-3.5-flash-lite",
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        primaryCall: suspend () -> StreamAttemptPayload,
        fallbackCall: suspend () -> StreamAttemptPayload
    ): GroundedReply {
        val outcome = runDrillOrCaseWithGroundingOutcome(
            primaryCall = primaryCall,
            fallbackCall = fallbackCall,
            primaryTimeoutMs = primaryTimeoutMs
        )
        val payload = outcome.value
        val replyText = payload.text.trim()
        if (replyText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }

        val cleanSources = if (outcome.usedFallbackModel || !useWebSearch) {
            emptyList()
        } else {
            payload.groundingSources.distinct()
        }
        val metadataReturned = !outcome.usedFallbackModel &&
            useWebSearch &&
            (payload.groundingMetadataReturned || cleanSources.isNotEmpty())
        val provenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = primaryModelName,
            fallbackModelName = fallbackModelName,
            usedFallbackModel = outcome.usedFallbackModel,
            searchToolAttached = useWebSearch,
            searchInvoked = !outcome.usedFallbackModel && useWebSearch,
            groundingMetadataReturned = metadataReturned,
            externalSources = cleanSources,
            librarySources = emptyList(),
            libraryChunksCount = if (!useWebSearch && hasLibraryChunks) 1 else 0
        )
        val resolvedModeLabel = when {
            outcome.usedFallbackModel ->
                "${EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED.label} (Gemini 3.5 Flash-Lite)"
            useWebSearch && provenance.googleSearchGrounded ->
                "${EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED.label} (Gemini 4 Hydrogen)"
            useWebSearch ->
                "${EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED.label} (Gemini 4 Hydrogen)"
            else ->
                "${EvidenceProvenanceStatus.LIBRARY_SOURCES_RETRIEVED.label} (Gemini 4 Hydrogen)"
        }

        return GroundedReply(
            text = replyText,
            modeLabel = resolvedModeLabel,
            groundingSources = cleanSources,
            usedFallbackModel = outcome.usedFallbackModel,
            activeModelName = provenance.activeModelName,
            searchInvoked = provenance.searchInvoked,
            groundingMetadataReturned = provenance.groundingMetadataReturned,
            provenance = provenance
        )
    }

    suspend fun answerWithIndexedSourceChunks(
        question: String,
        chunksPromptText: String,
        useWebSearch: Boolean,
        subjectTrack: SubjectTrack? = null,
        examTrack: ExamTrack? = null,
        onStreamingUpdate: (String) -> Unit = {}
    ): GroundedReply {
        val contextHeader = buildString {
            if (subjectTrack != null || examTrack != null) {
                append("[Context:")
                if (subjectTrack != null) append(" Subject=${subjectTrack.displayName}")
                if (examTrack != null) append(" | Exam=${examTrack.label}")
                append("]\n")
            }
        }

        val externalBundle = if (useWebSearch) {
            evidenceRetriever.retrieveInternationalEvidence(
                subjectTrack = subjectTrack ?: SubjectTrack.INTERNAL_MEDICINE,
                topicOrCase = question,
                maxPerSource = 2
            )
        } else {
            ExternalEvidenceBundle()
        }
        val prompt = if (useWebSearch) {
            buildString {
                append(contextHeader)
                append("The user's personal indexed source library was checked first and had no supporting chunk for this question.\n")
                append("MANDATORY RULES:\n")
                append("1. Begin your answer with \"Not in library.\" so the user knows this does not come from their personal source library.\n")
                append("2. Prioritize current international authorities (WHO, CDC, NIH, FDA, EMA) and specialty societies; use local/national guidelines only for adaptation.\n")
                append("3. Name guideline title and year where known (or \"year not verified\"). Do not claim full guideline review from snippets alone.\n")
                append("4. Mark every drug dose, lab cutoff, and time window as [CHECK].\n\n")
                externalBundle.formatForPrompt().takeIf { it.isNotBlank() }?.let {
                    append(it).append("\n\n")
                }
                append("QUESTION:\n")
                append(question.trim())
            }
        } else {
            buildString {
                append(contextHeader)
                append("Answer using ONLY the indexed library chunks provided below.\n")
                append("MANDATORY CITATION RULES:\n")
                append("1. Every claim taken from the chunks MUST name its exact Source and Page (e.g., \"SourceName, p. 12\").\n")
                append("2. If the provided chunks do NOT support a claim or cannot answer the question, explicitly write \"not in library\" for that claim (or reply solely \"not in library\" if nothing in the chunks supports the question).\n")
                append("3. Do NOT add outside facts when answering from library chunks. Mark drug doses, cutoffs, and time windows [CHECK].\n\n")
                append("INDEXED LIBRARY CHUNKS:\n")
                append(chunksPromptText)
                append("\n\nQUESTION:\n")
                append(question.trim())
            }
        }

        val primary = if (useWebSearch) groundedTutorModel else standardTutorModel

        suspend fun streamAttempt(model: GenerativeModel): StreamAttemptPayload {
            val buffer = StringBuilder()
            val attemptSources = linkedSetOf<String>()
            var sawMetadata = false
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamingUpdate(buffer.toString())
                }
                if (useWebSearch) {
                    val metadata = chunk.candidates.firstOrNull()?.groundingMetadata
                    if (metadata != null && !metadata.groundingChunks.isNullOrEmpty()) {
                        sawMetadata = true
                    }
                    extractGroundingSourcesFromChunk(chunk, attemptSources)
                }
            }
            return StreamAttemptPayload(
                text = buffer.toString().trim(),
                groundingSources = attemptSources.toList(),
                groundingMetadataReturned = sawMetadata
            )
        }

        val reply = executeIndexedLibraryAnswerWithFallbackOutcome(
            useWebSearch = useWebSearch,
            hasLibraryChunks = chunksPromptText.isNotBlank(),
            primaryCall = { streamAttempt(primary) },
            fallbackCall = { streamAttempt(fallbackTutorModel) }
        )
        return if (useWebSearch) {
            enrichGroundedReplyWithEvidence(
                reply = reply,
                preRetrievedBundle = externalBundle,
                subjectTrack = subjectTrack ?: SubjectTrack.INTERNAL_MEDICINE,
                topicOrCase = question
            )
        } else {
            reply
        }
    }
}
