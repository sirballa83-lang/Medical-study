package com.example.data.ai

import android.util.Log
import com.example.data.local.AnkiCardEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.ExamTrack
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SubjectTrack
import com.example.data.model.sanitizeUpToDateReferences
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

    suspend fun generateBatchItem(
        leafId: String,
        leafName: String,
        specialtyTrackId: String,
        examFamilies: List<String>,
        difficultyTier: String,
        trapClass: String,
        acuity: String,
        existingTitles: List<String>
    ): String {
        val avoidBlock = if (existingTitles.isEmpty()) {
            "None yet."
        } else {
            existingTitles.takeLast(20).joinToString(separator = "\n") { "- $it" }
        }
        val examCsv = examFamilies.joinToString(",").ifBlank { "ERMP_2027,USMLE_3" }

        val prompt = """
            Generate EXACTLY ONE original third-order board-style clinical MCQ as a single raw JSON object (no markdown fences, no commentary before or after).
            Do NOT use the Socratic chat format for this response; output ONLY the JSON object below.

            Target leaf: $leafName (leaf_id: $leafId)
            Specialty track: $specialtyTrackId
            Exam families: $examCsv
            Difficulty tier: $difficultyTier
            Cognitive trap class: $trapClass
            Acuity: $acuity

            Existing titles already saved for this leaf (DO NOT reuse or closely mimic these scenarios):
            $avoidBlock

            Diversity rule:
            - Vary patient age, sex, pregnancy status (when clinically appropriate), setting (rural primary center vs urban tertiary hospital), and resource level.

            Schema rules (strict — must pass automated validator):
            - Return ONE JSON object with these EXACT keys:
              {
                "id": "$leafId-draft",
                "title": "Short specific scenario title",
                "subject": "$specialtyTrackId",
                "exam_tracks": "$examCsv",
                "confidence_tag": "CHECK",
                "stem": "Third-order clinical vignette WITHOUT naming the diagnosis. Include age, sex, presentation, vitals, and labs with units (at least 3 numbers with clinical/time/age units). NO buzzwords: never write 'classic', 'classically', 'textbook', or 'pathognomonic'. End with a lead-in question.",
                "options": [
                  {"label": "A", "text": "Option A text", "correct": false},
                  {"label": "B", "text": "Option B text", "correct": true},
                  {"label": "C", "text": "Option C text", "correct": false},
                  {"label": "D", "text": "Option D text", "correct": false},
                  {"label": "E", "text": "Option E text", "correct": false}
                ],
                "probe": "Phase 1 Socratic hint before revealing options.",
                "deductive_chain": [
                  "Step 1 reasoning",
                  "Step 2 reasoning",
                  "Step 3 reasoning"
                ],
                "option_analysis": [
                  {"option_letter": "A", "verdict": "DISTRACTOR", "reason": "Why wrong here", "scenario_where_correct": "Scenario where A would be correct"},
                  {"option_letter": "B", "verdict": "CORRECT", "reason": "Why B is best", "scenario_where_correct": "Current case"},
                  {"option_letter": "C", "verdict": "DISTRACTOR", "reason": "Why wrong here", "scenario_where_correct": "Scenario where C would be correct"},
                  {"option_letter": "D", "verdict": "DISTRACTOR", "reason": "Why wrong here", "scenario_where_correct": "Scenario where D would be correct"},
                  {"option_letter": "E", "verdict": "DISTRACTOR", "reason": "Why wrong here", "scenario_where_correct": "Scenario where E would be correct"}
                ],
                "three_way": {
                  "initial_step": "Immediate stabilization / initial step",
                  "next_best_step": "Next best management step",
                  "confirmatory_test": "Definitive confirmatory test"
                },
                "guideline_matrix": [
                  {
                    "issue": "Key clinical management or threshold",
                    "ethiopian_stg_2021": "Ethiopian STG position or 'not verified'",
                    "international": "Harrison's / WHO / specialty society position or 'not verified'",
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

        val rawReply = runWithFallback(
            primary = groundedTutorModel,
            fallback = fallbackTutorModel,
            primaryTimeoutMs = HIGH_THINKING_TIMEOUT_MS
        ) { model ->
            val response = model.generateContent(prompt)
            response.text.orEmpty()
        }

        return extractJsonObject(rawReply)
    }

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
            text(
                """
                You are the OnCourse AI Senior Medical Educator & Cognitive Scientist for Med Mastery Pro.
                You mentor residents preparing for ERMP 2027, USMLE Step 2 CK, USMLE Step 3, and NEET-PG.

                MANDATORY CITATION & TAGGING RULES:
                1. Mark EVERY drug dose, lab cut-off, scoring threshold, and time window inline as [HIGH], [CHECK], or [CONTESTED].
                2. Name the guideline and its publication year where known (e.g., Ethiopian STG 2021, ATLS 11th Ed., Harrison's 21st Ed.). Where the year is uncertain, write "year not verified".
                3. NEVER cite UpToDate by name anywhere in your response. Instead write: "consistent with standard tertiary-reference teaching".
                4. Do not invent page numbers, chapter numbers, exact years, or statistics. Write "year not verified" or "not verified" when unsure.
                """.trimIndent()
            )
        }
    }

    private val socraticDrillSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "stem" to Schema.string("Third-order clinical vignette stem with age, vitals, and key labs/findings. MUST contain NO hint, NO answer clue, and NO diagnosis label."),
                "optionA" to Schema.string("Option A text without letter prefix"),
                "optionB" to Schema.string("Option B text without letter prefix"),
                "optionC" to Schema.string("Option C text without letter prefix"),
                "optionD" to Schema.string("Option D text without letter prefix"),
                "optionE" to Schema.string("Option E text without letter prefix"),
                "correctOption" to Schema.enumeration(listOf("A", "B", "C", "D", "E"), "Single best option letter"),
                "diagnosisAndMechanism" to Schema.string("Definitive diagnosis and the pathophysiology/mechanism that makes the correct action right."),
                "distractorA" to Schema.string("Specific clinical scenario in which Option A would have been correct (or note why it is the right choice if A is correct)."),
                "distractorB" to Schema.string("Specific clinical scenario in which Option B would have been correct (or note why it is the right choice if B is correct)."),
                "distractorC" to Schema.string("Specific clinical scenario in which Option C would have been correct (or note why it is the right choice if C is correct)."),
                "distractorD" to Schema.string("Specific clinical scenario in which Option D would have been correct (or note why it is the right choice if D is correct)."),
                "distractorE" to Schema.string("Specific clinical scenario in which Option E would have been correct (or note why it is the right choice if E is correct)."),
                "threeWayDiscrimination" to Schema.string("Explicitly distinguish: (1) Most appropriate initial step, (2) Next best step in management, (3) Most accurate confirmatory test, plus why this question asked for the chosen one."),
                "doseAndMonitoring" to Schema.string("Agent, dose, route, duration, what to monitor, and contraindication that would change the choice. Tag every dose, lab cut-off, threshold, and time window as [HIGH], [CHECK], or [CONTESTED]."),
                "pearl" to Schema.string("One single concise board-exam takeaway sentence."),
                "guidelineSource" to Schema.string("Guideline name and year (or 'year not verified'). Never cite UpToDate; use 'consistent with standard tertiary-reference teaching'.")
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
                "triageAndRedFlags" to Schema.string("Immediate triage level, ABCDE stabilization priorities, and red flags with tagged time windows [HIGH]/[CHECK]/[CONTESTED]."),
                "history" to Schema.string("Targeted history questions to confirm/exclude differentials and elicit risk factors/exposures."),
                "examinationWithVitals" to Schema.string("Focused physical exam and vital sign thresholds with [HIGH]/[CHECK]/[CONTESTED] tags."),
                "differential" to Schema.string("Ranked differential diagnosis listing supporting and refuting features for each candidate."),
                "investigationsInTiers" to Schema.string("Investigations organized into Tier 1 (bedside/immediate), Tier 2 (confirmatory/targeted), Tier 3 (specialized/follow-up) with cut-offs tagged."),
                "severityClassification" to Schema.string("Severity score/classification with explicit cut-offs tagged [HIGH]/[CHECK]/[CONTESTED] and guideline source with year or 'year not verified'."),
                "managementPhasesWithTimeTargets" to Schema.string("Phased management (Immediate, Acute, Definitive/Disposition) with agent, dose, route, monitoring, and time targets tagged [HIGH]/[CHECK]/[CONTESTED]."),
                "documentationSummary" to Schema.string("Concise copyable clinical note summary (de-identified) covering assessment, severity, and plan."),
                "guidelineNotes" to Schema.string("Guidelines referenced with year or 'year not verified'. Never cite UpToDate; use 'consistent with standard tertiary-reference teaching'.")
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
        val basePrompt = """
            Generate ONE third-order board-style clinical drill case calibrated to ${examTrack.label} (${subjectTrack.displayName}).
            Topic: $topic

            Strict requirements:
            - stem: Present the patient vignette with no hint, no diagnosis reveal, and no leading cue.
            - Provide 5 mutually exclusive options (A to E) without letter prefixes.
            - correctOption: Exactly one letter from A, B, C, D, or E.
            - diagnosisAndMechanism: State the definitive diagnosis and why the right action works.
            - distractorA..distractorE: For every wrong option, give the specific scenario in which that option would have been correct.
            - threeWayDiscrimination: Clearly separate (1) most appropriate initial step, (2) next best step in management, (3) most accurate confirmatory test, and note why this question asked for the one it did.
            - doseAndMonitoring: Agent, dose, route, duration, monitoring, and contraindication that changes the choice.
            - pearl: Exactly one sentence.
            - Mark EVERY drug dose, lab cut-off, scoring threshold, and time window as [HIGH], [CHECK], or [CONTESTED].
            - Name guidelines with their year where known, or write "year not verified".
            - Never cite UpToDate; use "consistent with standard tertiary-reference teaching".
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
        chunk.candidates.firstOrNull()?.groundingMetadata?.groundingChunks?.forEach { gChunk ->
            val web = gChunk.web
            val title = web?.title
            val uri = web?.uri
            if (!uri.isNullOrBlank()) {
                sourcesFound.add(if (!title.isNullOrBlank()) "$title — $uri" else uri)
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

    internal suspend fun <T> runDrillOrCaseWithGrounding(
        primaryCall: suspend () -> T,
        fallbackCall: suspend () -> T,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { primaryCall() }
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
        return withTimeout(FALLBACK_TIMEOUT_MS) { fallbackCall() }
    }

    suspend fun generateSocraticDrillCase(
        topic: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String? = null
    ): SocraticDrillCase {
        val prompt = buildSocraticDrillPrompt(
            topic = topic,
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            libraryContext = libraryContext
        )

        val (jsonStr, groundingSources) = runDrillOrCaseWithGrounding(
            primaryCall = {
                val buffer = StringBuilder()
                val sourcesFound = linkedSetOf<String>()
                primaryDrillModel.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                    extractGroundingSourcesFromChunk(chunk, sourcesFound)
                }
                buffer.toString() to sourcesFound.toList()
            },
            fallbackCall = {
                val buffer = StringBuilder()
                val sourcesFound = linkedSetOf<String>()
                fallbackDrillModel.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                    extractGroundingSourcesFromChunk(chunk, sourcesFound)
                }
                buffer.toString() to sourcesFound.toList()
            },
            primaryTimeoutMs = PRIMARY_TIMEOUT_MS
        )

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
            val key = "distractor$letter"
            SocraticDistractorNote(
                letter = letter,
                whenCorrect = sanitizeUpToDateReferences(
                    json.optString(key, "Review when option $letter is indicated.").trim()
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
            groundingSources = groundingSources
        )
    }

    internal fun buildCaseAnalysisPrompt(
        caseText: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String? = null
    ): String {
        val basePrompt = """
            Analyze the following de-identified clinical case for a medical resident (${examTrack.label} · ${subjectTrack.displayName}).
            Return all 8 required sections with complete clinical rigor:
            1. triageAndRedFlags: Triage priority and red flags.
            2. history: Focused history items to obtain next.
            3. examinationWithVitals: Exam maneuvers and vital signs to assess.
            4. differential: Ranked differential with supporting and refuting features.
            5. investigationsInTiers: Tier 1 (immediate/bedside), Tier 2 (confirmatory), Tier 3 (specialized/follow-up).
            6. severityClassification: Severity scoring/classification with exact cut-offs and guideline source.
            7. managementPhasesWithTimeTargets: Management in timed phases with drugs, doses, routes, duration, monitoring, and contraindications.
            8. documentationSummary: Clean, copyable de-identified clinical note summary.

            Mandatory rules:
            - Mark EVERY dose, lab cut-off, scoring threshold, and time window as [HIGH], [CHECK], or [CONTESTED].
            - Name guidelines and year where known, or write "year not verified".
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
        val prompt = buildCaseAnalysisPrompt(
            caseText = caseText,
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            libraryContext = libraryContext
        )

        val (jsonStr, groundingSources) = runDrillOrCaseWithGrounding(
            primaryCall = {
                val buffer = StringBuilder()
                val sourcesFound = linkedSetOf<String>()
                primaryCaseAnalysisModel.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                    extractGroundingSourcesFromChunk(chunk, sourcesFound)
                }
                buffer.toString() to sourcesFound.toList()
            },
            fallbackCall = {
                val buffer = StringBuilder()
                val sourcesFound = linkedSetOf<String>()
                fallbackCaseAnalysisModel.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                    extractGroundingSourcesFromChunk(chunk, sourcesFound)
                }
                buffer.toString() to sourcesFound.toList()
            },
            primaryTimeoutMs = PRIMARY_TIMEOUT_MS
        )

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
            groundingSources = groundingSources
        ).sanitized()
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

        val prompt = if (useWebSearch) {
            buildString {
                append(contextHeader)
                append("The user's personal indexed source library was checked first and had no supporting chunk for this question.\n")
                append("MANDATORY RULES:\n")
                append("1. Begin your answer with \"Not in library.\" so the user knows this does not come from their personal source library.\n")
                append("2. Answer using Google Search grounding, naming guideline title and year where known (or \"year not verified\").\n")
                append("3. Mark every drug dose, lab cutoff, and time window as [CHECK].\n\n")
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
        val modeLabel = if (useWebSearch) {
            "Web Search Fallback (Gemini 4 Hydrogen)"
        } else {
            "Indexed Library (Gemini 4 Hydrogen)"
        }

        val sourcesFound = linkedSetOf<String>()
        val replyText = runWithFallback(
            primary = primary,
            fallback = fallbackTutorModel,
            primaryTimeoutMs = PRIMARY_TIMEOUT_MS
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamingUpdate(buffer.toString())
                }
                if (useWebSearch) {
                    chunk.candidates.firstOrNull()?.groundingMetadata?.groundingChunks?.forEach { gChunk ->
                        val web = gChunk.web
                        val title = web?.title
                        val uri = web?.uri
                        if (!uri.isNullOrBlank()) {
                            sourcesFound.add(if (!title.isNullOrBlank()) "$title — $uri" else uri)
                        }
                    }
                }
            }
            buffer.toString().trim()
        }

        if (replyText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }

        return GroundedReply(
            text = replyText,
            modeLabel = modeLabel,
            groundingSources = sourcesFound.toList()
        )
    }
}
