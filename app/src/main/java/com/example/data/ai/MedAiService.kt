package com.example.data.ai

import android.util.Log
import com.example.data.local.AnkiCardEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.ExamTrack
import com.example.data.model.SubjectTrack
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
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
    val groundingSources: List<String>
)

data class CleanedTranscriptResult(
    val note: NotebookNoteEntity,
    val generatedAnkiCards: List<AnkiCardEntity>
)

class MedAiService {

    private val socraticSystemInstruction: Content by lazy {
        content {
            text(
                """
                You are the OnCourse AI Senior Medical Educator & Cognitive Scientist for Med Mastery Pro.
                You mentor residents preparing for USMLE Step 3, ERMP 2027, NEET-PG, INI-CET, and FMGE.
                
                SOCRATIC TUTOR RULES (MANDATORY):
                1. Act as a Socratic mentor: ask "What is the next best step?" or probe the learner's deductive reasoning chain before revealing the full answer when a clinical scenario is presented, unless the user explicitly asks for the complete audit breakdown.
                2. Calibrate clinical reasoning to 3rd-order decisions (Vignette -> Diagnosis -> Next Best Step vs. Initial Step vs. Confirmatory Test).
                3. Cross-check protocols: default to ATLS 11th Edition for trauma and Harrison's 21st Edition / ACC-AHA / IDSA / WHO 2025 for medicine/OBG, while explicitly contrasting Ethiopian STG 2021 (4th Ed.) and the 2025 Ethiopian Health Ethics Proclamation (passive euthanasia requires documented agreement of 3 qualified medical professionals).
                4. Tag key drug doses and cutoffs with [HIGH], [CHECK], or [CONTESTED].
                """.trimIndent()
            )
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

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primary) }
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
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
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
        val contextualizedPrompt = buildString {
            append("[Context: Subject=${subjectTrack.displayName} | Exam=${examTrack.label}]\n")
            append(userMessage)
        }

        val (primary, modeLabel, timeoutMs) = when {
            useHighThinking -> Triple(
                highThinkingTutorModel,
                "High Thinking (Gemini 4 Carbon)",
                HIGH_THINKING_TIMEOUT_MS
            )
            useSearchGrounding -> Triple(
                groundedTutorModel,
                "Search Grounded (Gemini 4 Hydrogen)",
                PRIMARY_TIMEOUT_MS
            )
            else -> Triple(
                standardTutorModel,
                "Socratic Mentor (Gemini 4 Hydrogen)",
                PRIMARY_TIMEOUT_MS
            )
        }

        val sourcesFound = linkedSetOf<String>()
        val replyText = runWithFallback(
            primary = primary,
            fallback = fallbackTutorModel,
            primaryTimeoutMs = timeoutMs
        ) { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(contextualizedPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamingUpdate(buffer.toString())
                }
                chunk.candidates.firstOrNull()?.groundingMetadata?.groundingChunks?.forEach { gChunk ->
                    val web = gChunk.web
                    val title = web?.title
                    val uri = web?.uri
                    if (!uri.isNullOrBlank()) {
                        sourcesFound.add(if (!title.isNullOrBlank()) "$title — $uri" else uri)
                    }
                }
            }
            buffer.toString()
        }

        if (replyText.isBlank()) {
            throw IllegalStateException("AI tutor returned an empty response.")
        }

        return GroundedReply(
            text = replyText,
            modeLabel = modeLabel,
            groundingSources = sourcesFound.toList()
        )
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

    suspend fun generateThirdOrderVignette(
        topicPrompt: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        useHighThinking: Boolean
    ): VignetteEntity {
        val prompt = """
            Author ONE high-yield, 3rd-order clinical vignette calibrated to ${examTrack.label} for Subject: ${subjectTrack.displayName}.
            Topic focus: $topicPrompt
            Follow the 5-Phase OnCourse Engine strictly:
            - Phase 1 (Probe): Socratic hint before showing options.
            - Phase 2 (Solve): Deductive Reasoning Chain (Vignette -> Diagnosis -> Next Best Step).
            - Phase 3 (Audit): Confusion Clarification for EVERY option A, B, C, D, E.
            - Phase 4 (Revision): 2 high-yield comparison rows formatted as Parameter||International Standard||Ethiopian STG or Exam Pearl, plus explicit comparison of Ethiopian STG 2021 / 2025 Ethics Proclamation (3-professional agreement for passive euthanasia if ethics) vs ATLS 11th Ed. / Harrison's 21st Ed.
            - Phase 5 (Synapses): Gamified concept link + Similar Concept follow-up.
        """.trimIndent()

        val primary = if (useHighThinking) highThinkingVignetteModel else primaryVignetteModel
        val timeout = if (useHighThinking) HIGH_THINKING_TIMEOUT_MS else PRIMARY_TIMEOUT_MS

        val jsonStr = runWithFallback(
            primary = primary,
            fallback = fallbackVignetteModel,
            primaryTimeoutMs = timeout
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonStr)
        val cleanPipe: (String) -> String = { it.replace("|", "/") }
        val auditSerialized = listOf(
            "A||${cleanPipe(json.getString("auditA"))}",
            "B||${cleanPipe(json.getString("auditB"))}",
            "C||${cleanPipe(json.getString("auditC"))}",
            "D||${cleanPipe(json.getString("auditD"))}",
            "E||${cleanPipe(json.getString("auditE"))}"
        ).joinToString(";;")

        val revSerialized = listOf(
            json.getString("revisionRow1"),
            json.getString("revisionRow2")
        ).joinToString(";;")

        return VignetteEntity(
            id = "vig_ai_${UUID.randomUUID().toString().take(8)}",
            subjectTrackId = subjectTrack.id,
            examTracksCsv = examTrack.label,
            confidenceTag = "CHECK",
            title = json.getString("title"),
            clinicalVignette = json.getString("clinicalVignette"),
            optionA = json.getString("optionA"),
            optionB = json.getString("optionB"),
            optionC = json.getString("optionC"),
            optionD = json.getString("optionD"),
            optionE = json.getString("optionE"),
            correctOption = json.getString("correctOption"),
            phase1ProbeHint = json.getString("phase1ProbeHint"),
            phase2DeductiveChain = json.getString("phase2DeductiveChain"),
            phase3DistractorAudit = auditSerialized,
            phase4RevisionRows = revSerialized,
            ethiopianVsInternational = json.getString("ethiopianVsInternational"),
            phase5SynapseLink = json.getString("phase5SynapseLink"),
            similarConceptFollowup = json.getString("similarConceptFollowup"),
            isAiGenerated = true
        )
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
}
