package com.example.data.model

import com.example.data.ai.AiEvidenceProvenance
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.local.VignetteEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val DAILY_SOCRATIC_DRILL_LIMIT = 10
const val DAILY_CASE_ANALYSIS_LIMIT = 5
const val QUOTA_KEY_SOCRATIC_DRILL = "tutor_socratic_drill"
const val QUOTA_KEY_CASE_ANALYSIS = "tutor_case_analysis"

const val CASE_ANALYSIS_PRIVACY_WARNING =
    "Remove names, dates and record numbers before you type."
const val UPTODATE_REPLACEMENT_PHRASE =
    "consistent with standard tertiary-reference teaching"
const val AI_GENERATED_NOTICE =
    "AI-generated: verify before relying."

const val TEST_BLOCK_SPOILER_BLOCK_MESSAGE =
    "Anti-spoiler lock: The tutor cannot reveal answers or explanations while a Test block is active. Pause or submit the Test block first."
const val TEST_BLOCK_DRILL_OVERLAP_MESSAGE =
    "Anti-spoiler lock: This topic matches a question in your active Test block. Choose another topic or submit the Test block first."
const val TEST_BLOCK_CASE_OVERLAP_MESSAGE =
    "Anti-spoiler lock: This case matches a question in your active Test block. Submit the Test block before analyzing it."

private val UPTODATE_REGEX = Regex("\\bup\\s*to\\s*date\\b", RegexOption.IGNORE_CASE)
private val NON_ALPHA_NUM_REGEX = Regex("[^a-z0-9\\s]+")
private val STOP_WORDS = setOf(
    "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
    "have", "has", "had", "not", "but", "you", "your", "what", "when", "where",
    "which", "who", "how", "why", "into", "over", "after", "before", "about",
    "patient", "presents", "years", "year", "old", "male", "female", "man", "woman",
    "history", "case", "next", "best", "step", "management", "diagnosis", "most",
    "likely", "acute", "chronic", "severe", "mild", "normal", "high", "low", "give"
)

enum class TutorPanelMode(val label: String) {
    CHAT("Chat"),
    DRILL("Socratic drill"),
    CASE_ANALYSIS("Case analysis"),
    CASES("Tutor cases")
}

enum class QuestionIntent(val label: String) {
    DIAGNOSIS("Diagnosis"),
    INVESTIGATION("Next investigation"),
    CONFIRMATORY_INVESTIGATION("Confirmatory investigation"),
    INITIAL_STABILIZATION("Initial stabilization"),
    INITIAL_MANAGEMENT("Immediate management"),
    NEXT_BEST_STEP("Next best step"),
    MEDICATION_SELECTION("Medication / treatment"),
    DEFINITIVE_TREATMENT("Definitive management"),
    LONG_TERM_MANAGEMENT("Long-term management"),
    TREATMENT_RESPONSE("Treatment response"),
    INTERPRETATION("Interpretation"),
    MECHANISM("Mechanism of disease"),
    PATHOPHYSIOLOGY("Pathophysiology"),
    COMPLICATION("Complication"),
    MONITORING("Monitoring"),
    PROGNOSIS("Prognosis"),
    PREVENTION("Prevention & screening"),
    UNSPECIFIED("Unspecified");

    companion object {
        fun fromWire(raw: String): QuestionIntent {
            val norm = raw.trim().uppercase(Locale.US).replace("-", "_").replace(" ", "_")
            return when {
                norm.isEmpty() -> UNSPECIFIED
                entries.any { it.name == norm } -> entries.first { it.name == norm }
                "CONFIRMAT" in norm || "GOLD_STANDARD" in norm -> CONFIRMATORY_INVESTIGATION
                "STABILIZ" in norm -> INITIAL_STABILIZATION
                "TREATMENT_RESPONSE" in norm || "RESPONSE_TO" in norm -> TREATMENT_RESPONSE
                "PATHOPHYS" in norm -> PATHOPHYSIOLOGY
                "MECHANISM" in norm -> MECHANISM
                "MEDICATION" in norm || "DRUG_SELECTION" in norm || "PHARMACOL" in norm -> MEDICATION_SELECTION
                "DIAGNOS" in norm -> DIAGNOSIS
                "INTERPRET" in norm -> INTERPRETATION
                "INVESTIGAT" in norm || "TEST" in norm -> INVESTIGATION
                "INITIAL" in norm || "IMMEDIATE" in norm -> INITIAL_MANAGEMENT
                "LONG_TERM" in norm || "MAINTENANCE" in norm || "CHRONIC" in norm -> LONG_TERM_MANAGEMENT
                "NEXT" in norm -> NEXT_BEST_STEP
                "DEFINITIVE" in norm || "TREATMENT" in norm || "THERAPY" in norm || "REGIMEN" in norm -> DEFINITIVE_TREATMENT
                "COMPLICAT" in norm -> COMPLICATION
                "MONITOR" in norm || "FOLLOW" in norm -> MONITORING
                "PROGNOS" in norm -> PROGNOSIS
                "PREVENT" in norm || "PROPHYLAX" in norm || "SCREEN" in norm || "INFECTION_CONTROL" in norm -> PREVENTION
                else -> UNSPECIFIED
            }
        }
    }
}

enum class ReasoningLevel(val label: String) {
    THIRD_ORDER("3rd-order"),
    FOURTH_ORDER("4th-order"),
    MULTISTEP_LINKED("Multistep linked");

    companion object {
        fun fromWire(raw: String): ReasoningLevel {
            val norm = raw.trim().uppercase(Locale.US).replace("-", "_").replace(" ", "_")
            return when {
                "4" in norm || "FOURTH" in norm -> FOURTH_ORDER
                "MULTI" in norm || "LINKED" in norm -> MULTISTEP_LINKED
                else -> THIRD_ORDER
            }
        }
    }
}

enum class ClinicalCertainty(val label: String) {
    CONFIRMED_DIAGNOSIS("Confirmed diagnosis"),
    PROBABLE_DIAGNOSIS("Probable diagnosis"),
    WORKING_DIAGNOSIS("Working diagnosis"),
    DIFFERENTIAL_DIAGNOSIS("Differential diagnosis"),
    UNCONFIRMED_FINDINGS("Unconfirmed findings"),
    PENDING_INVESTIGATIONS("Pending investigations");

    companion object {
        fun fromWire(raw: String): ClinicalCertainty {
            val norm = raw.trim().uppercase(Locale.US).replace("-", "_").replace(" ", "_")
            return when {
                entries.any { it.name == norm } -> entries.first { it.name == norm }
                "CONFIRM" in norm && "UNCONFIRM" !in norm -> CONFIRMED_DIAGNOSIS
                "PROBABLE" in norm || "PRESUMPT" in norm || "SUSPECT" in norm -> PROBABLE_DIAGNOSIS
                "DIFFERENTIAL" in norm -> DIFFERENTIAL_DIAGNOSIS
                "PENDING" in norm -> PENDING_INVESTIGATIONS
                "UNCONFIRM" in norm -> UNCONFIRMED_FINDINGS
                else -> WORKING_DIAGNOSIS
            }
        }
    }
}

enum class AmbiguityStatus(val label: String) {
    VALID_SINGLE_BEST_ANSWER("Validated single best answer"),
    AMBIGUOUS("Ambiguous question"),
    INSUFFICIENT_INFORMATION("Insufficient clinical information"),
    MULTIPLE_DEFENSIBLE_OPTIONS("Multiple defensible options"),
    REQUIRES_GUIDELINE_VERIFICATION("Requires guideline verification");

    companion object {
        fun fromWire(raw: String): AmbiguityStatus {
            val norm = raw.trim().uppercase(Locale.US).replace("-", "_").replace(" ", "_")
            return entries.firstOrNull { it.name == norm } ?: VALID_SINGLE_BEST_ANSWER
        }
    }
}

enum class DrillVerdictStatus {
    CORRECT,
    INCORRECT,
    DEFENSIBLE_REASONING,
    AMBIGUOUS_REVIEW
}

data class LearnerChoiceEvaluation(
    val verdictStatus: DrillVerdictStatus,
    val verdictHeader: String,
    val isWrongForLog: Boolean,
    val explanationBanner: String = ""
)

data class SocraticDrillOption(
    val letter: String,
    val text: String
)

data class SocraticDistractorNote(
    val letter: String,
    val whenCorrect: String
)

data class SocraticDistractorDetail(
    val letter: String,
    val whyWrongHere: String = "",
    val whyTempting: String = "",
    val whenCorrect: String = ""
)

data class SocraticDrillCase(
    val id: String,
    val topic: String,
    val subjectTrack: SubjectTrack,
    val examTrack: ExamTrack,
    val stem: String,
    val options: List<SocraticDrillOption>,
    val correctOption: String,
    val diagnosisAndMechanism: String,
    val distractorEliminations: List<SocraticDistractorNote>,
    val threeWayDiscrimination: String,
    val doseAndMonitoring: String,
    val pearl: String,
    val guidelineSource: String = "",
    val librarySourceCount: Int = 0,
    val libraryContextBlock: String = "",
    val groundingSources: List<String> = emptyList(),
    val questionLeadIn: String = "",
    val questionIntent: QuestionIntent = QuestionIntent.UNSPECIFIED,
    val reasoningLevel: ReasoningLevel = ReasoningLevel.THIRD_ORDER,
    val clinicalCertainty: ClinicalCertainty = ClinicalCertainty.WORKING_DIAGNOSIS,
    val ambiguityStatus: AmbiguityStatus = AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
    val ambiguityReason: String = "",
    val defensibleOptions: List<String> = emptyList(),
    val parallelInterventionsNote: String = "",
    val distractorDetails: List<SocraticDistractorDetail> = emptyList(),
    val clinicalValidationWarnings: List<String> = emptyList(),
    val isGroundingFallback: Boolean = false,
    val isClinicallyVerified: Boolean = true,
    val evidenceProvenance: AiEvidenceProvenance? = null,
    val socraticHints: List<String> = emptyList()
) {
    fun resolvedProgressiveHints(): List<String> =
        com.example.data.ai.QuestionQualityEngine.buildProgressiveHints(this)

    fun resolvedProvenance(): AiEvidenceProvenance = evidenceProvenance ?: EvidenceProvenanceResolver.resolve(
        primaryModelName = "gemini-4-hydrogen",
        usedFallbackModel = isGroundingFallback,
        searchToolAttached = !isGroundingFallback,
        searchInvoked = !isGroundingFallback,
        groundingMetadataReturned = !isGroundingFallback && groundingSources.isNotEmpty(),
        externalSources = groundingSources,
        librarySources = emptyList(),
        libraryChunksCount = librarySourceCount,
        structurallyValid = ambiguityStatus == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
        clinicallyReviewed = false
    )
    fun effectiveLeadIn(): String {
        val explicit = questionLeadIn.trim()
        if (explicit.isNotBlank()) return explicit
        val cleanStem = stem.trim()
        if (!cleanStem.contains("?")) return ""
        val lastSentence = cleanStem.substringAfterLast(". ", cleanStem).trim()
        return if (lastSentence.endsWith("?")) lastSentence else ""
    }

    fun evaluateChoice(selectedLetter: String): LearnerChoiceEvaluation {
        val normalized = selectedLetter.trim().uppercase(Locale.US)
        val normalizedCorrect = correctOption.trim().uppercase(Locale.US)
        val normalizedDefensible = defensibleOptions.map { it.trim().uppercase(Locale.US) }.toSet()

        if (ambiguityStatus == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
            return if (normalized == normalizedCorrect) {
                LearnerChoiceEvaluation(
                    verdictStatus = DrillVerdictStatus.CORRECT,
                    verdictHeader = "VERDICT: Correct",
                    isWrongForLog = false
                )
            } else {
                LearnerChoiceEvaluation(
                    verdictStatus = DrillVerdictStatus.INCORRECT,
                    verdictHeader = "VERDICT: Incorrect",
                    isWrongForLog = true
                )
            }
        }

        if (ambiguityStatus == AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION) {
            val isDefensibleMulti = normalizedDefensible.size > 1 && normalized in normalizedDefensible
            val banner = buildString {
                if (ambiguityReason.isNotBlank()) append(ambiguityReason.trim())
                if (parallelInterventionsNote.isNotBlank()) {
                    if (isNotEmpty()) append("\n")
                    append(parallelInterventionsNote.trim())
                }
            }
            return when {
                isDefensibleMulti -> LearnerChoiceEvaluation(
                    verdictStatus = DrillVerdictStatus.DEFENSIBLE_REASONING,
                    verdictHeader = "VERDICT: Clinically Defensible (Verify Guideline)",
                    isWrongForLog = false,
                    explanationBanner = banner
                )
                normalized == normalizedCorrect -> LearnerChoiceEvaluation(
                    verdictStatus = DrillVerdictStatus.CORRECT,
                    verdictHeader = "VERDICT: Correct (Verify Guideline)",
                    isWrongForLog = false,
                    explanationBanner = banner
                )
                else -> LearnerChoiceEvaluation(
                    verdictStatus = DrillVerdictStatus.INCORRECT,
                    verdictHeader = "VERDICT: Incorrect (Verify Guideline)",
                    isWrongForLog = true,
                    explanationBanner = banner
                )
            }
        }

        val banner = buildString {
            if (ambiguityReason.isNotBlank()) {
                append(ambiguityReason.trim())
            } else {
                append("This case cannot be graded as a strict single-best-answer question without clarifying intent or missing clinical parameters.")
            }
            if (parallelInterventionsNote.isNotBlank()) {
                append("\nParallel clinical actions: ").append(parallelInterventionsNote.trim())
            }
        }
        val isDefensible = normalized in normalizedDefensible || normalized == normalizedCorrect
        return if (isDefensible) {
            LearnerChoiceEvaluation(
                verdictStatus = DrillVerdictStatus.DEFENSIBLE_REASONING,
                verdictHeader = "VERDICT: Defensible Clinical Reasoning (Ambiguous Case)",
                isWrongForLog = false,
                explanationBanner = banner
            )
        } else {
            LearnerChoiceEvaluation(
                verdictStatus = DrillVerdictStatus.AMBIGUOUS_REVIEW,
                verdictHeader = "VERDICT: Ambiguous Case — Review Reasoning",
                isWrongForLog = false,
                explanationBanner = banner
            )
        }
    }

    fun orderedExplanationAfterChoice(selectedLetter: String): String {
        val evaluation = evaluateChoice(selectedLetter)
        val detailsByLetter = distractorDetails.associateBy { it.letter.trim().uppercase(Locale.US) }
        val distractors = distractorEliminations
            .filterNot { it.letter.equals(correctOption, ignoreCase = true) }
            .joinToString("\n") { note ->
                val detail = detailsByLetter[note.letter.trim().uppercase(Locale.US)]
                buildString {
                    append("- ").append(note.letter).append(": ")
                    if (detail != null && detail.whyWrongHere.isNotBlank()) {
                        append(sanitizeUpToDateReferences(detail.whyWrongHere)).append(" ")
                    }
                    if (detail != null && detail.whyTempting.isNotBlank()) {
                        append("Why tempting: ").append(sanitizeUpToDateReferences(detail.whyTempting)).append(" ")
                    }
                    append("Correct if: ").append(sanitizeUpToDateReferences(note.whenCorrect))
                }
            }
            .ifBlank { "- See scenario comparison for each distractor." }
        return buildString {
            append(evaluation.verdictHeader).append("\n\n")
            if (evaluation.explanationBanner.isNotBlank()) {
                append("CLINICAL AMBIGUITY / VERIFICATION NOTE:\n")
                append(sanitizeUpToDateReferences(evaluation.explanationBanner)).append("\n\n")
            }
            append("DIAGNOSIS AND MECHANISM:\n")
            append(sanitizeUpToDateReferences(diagnosisAndMechanism)).append("\n\n")
            append("DISTRACTOR ELIMINATION:\n")
            append(distractors).append("\n\n")
            append("THREE-WAY DISCRIMINATION:\n")
            append(sanitizeUpToDateReferences(threeWayDiscrimination)).append("\n\n")
            append("DOSE AND MONITORING:\n")
            append(sanitizeUpToDateReferences(doseAndMonitoring)).append("\n\n")
            append("PEARL:\n")
            append(sanitizeUpToDateReferences(pearl))
            if (guidelineSource.isNotBlank()) {
                append("\n\nSource: ").append(sanitizeUpToDateReferences(guidelineSource))
            }
        }
    }
}

data class CaseAnalysisReport(
    val triageAndRedFlags: String,
    val history: String,
    val examinationWithVitals: String,
    val differential: String,
    val investigationsInTiers: String,
    val severityClassification: String,
    val managementPhasesWithTimeTargets: String,
    val documentationSummary: String,
    val guidelineNotes: String = "",
    val librarySourceCount: Int = 0,
    val libraryContextBlock: String = "",
    val groundingSources: List<String> = emptyList(),
    val clinicalCertaintySummary: String = "",
    val missingVariablesNote: String = "",
    val ambiguityStatus: AmbiguityStatus = AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
    val validationWarnings: List<String> = emptyList(),
    val isGroundingFallback: Boolean = false,
    val evidenceProvenance: AiEvidenceProvenance? = null,
    val problemRepresentation: String = "",
    val dominantSyndrome: String = "",
    val mostLikelyDiagnosisAndCertainty: String = "",
    val findingsInterpretation: String = "",
    val decisionPoints: String = "",
    val monitoringAndEscalation: String = "",
    val followUpAndPrevention: String = "",
    val learningPoints: String = ""
) {
    fun resolvedProvenance(): AiEvidenceProvenance = evidenceProvenance ?: EvidenceProvenanceResolver.resolve(
        primaryModelName = "gemini-4-hydrogen",
        usedFallbackModel = isGroundingFallback,
        searchToolAttached = !isGroundingFallback,
        searchInvoked = !isGroundingFallback,
        groundingMetadataReturned = !isGroundingFallback && groundingSources.isNotEmpty(),
        externalSources = groundingSources,
        librarySources = emptyList(),
        libraryChunksCount = librarySourceCount,
        structurallyValid = true,
        clinicallyReviewed = false
    )

    fun sanitized(): CaseAnalysisReport = copy(
        triageAndRedFlags = sanitizeUpToDateReferences(triageAndRedFlags),
        history = sanitizeUpToDateReferences(history),
        examinationWithVitals = sanitizeUpToDateReferences(examinationWithVitals),
        differential = sanitizeUpToDateReferences(differential),
        investigationsInTiers = sanitizeUpToDateReferences(investigationsInTiers),
        severityClassification = sanitizeUpToDateReferences(severityClassification),
        managementPhasesWithTimeTargets = sanitizeUpToDateReferences(managementPhasesWithTimeTargets),
        documentationSummary = sanitizeUpToDateReferences(documentationSummary),
        guidelineNotes = sanitizeUpToDateReferences(guidelineNotes),
        librarySourceCount = librarySourceCount,
        libraryContextBlock = libraryContextBlock,
        groundingSources = groundingSources,
        clinicalCertaintySummary = sanitizeUpToDateReferences(clinicalCertaintySummary),
        missingVariablesNote = sanitizeUpToDateReferences(missingVariablesNote),
        validationWarnings = validationWarnings.map { sanitizeUpToDateReferences(it) },
        evidenceProvenance = evidenceProvenance,
        problemRepresentation = sanitizeUpToDateReferences(problemRepresentation),
        dominantSyndrome = sanitizeUpToDateReferences(dominantSyndrome),
        mostLikelyDiagnosisAndCertainty = sanitizeUpToDateReferences(mostLikelyDiagnosisAndCertainty),
        findingsInterpretation = sanitizeUpToDateReferences(findingsInterpretation),
        decisionPoints = sanitizeUpToDateReferences(decisionPoints),
        monitoringAndEscalation = sanitizeUpToDateReferences(monitoringAndEscalation),
        followUpAndPrevention = sanitizeUpToDateReferences(followUpAndPrevention),
        learningPoints = sanitizeUpToDateReferences(learningPoints)
    )

    fun toCopyableText(): String = buildString {
        append(AI_GENERATED_NOTICE).append("\n\n")
        if (problemRepresentation.isNotBlank()) {
            append("CASE SUMMARY & PROBLEM REPRESENTATION\n").append(problemRepresentation).append("\n\n")
        }
        if (clinicalCertaintySummary.isNotBlank()) {
            append("CLINICAL CERTAINTY: ").append(clinicalCertaintySummary).append("\n")
        }
        if (missingVariablesNote.isNotBlank()) {
            append("MISSING INFORMATION: ").append(missingVariablesNote).append("\n")
        }
        if (clinicalCertaintySummary.isNotBlank() || missingVariablesNote.isNotBlank()) {
            append("\n")
        }
        append("TRIAGE AND RED FLAGS\n").append(triageAndRedFlags).append("\n\n")
        if (dominantSyndrome.isNotBlank()) {
            append("DOMINANT CLINICAL SYNDROME\n").append(dominantSyndrome).append("\n\n")
        }
        if (mostLikelyDiagnosisAndCertainty.isNotBlank()) {
            append("MOST LIKELY DIAGNOSIS & CERTAINTY\n").append(mostLikelyDiagnosisAndCertainty).append("\n\n")
        }
        append("HISTORY\n").append(history).append("\n\n")
        append("EXAMINATION WITH VITAL SIGNS\n").append(examinationWithVitals).append("\n\n")
        append("DIFFERENTIAL (SUPPORTING & REFUTING FEATURES)\n").append(differential).append("\n\n")
        if (findingsInterpretation.isNotBlank()) {
            append("INTERPRETATION OF KEY FINDINGS\n").append(findingsInterpretation).append("\n\n")
        }
        append("INVESTIGATIONS IN TIERS\n").append(investigationsInTiers).append("\n\n")
        append("SEVERITY CLASSIFICATION\n").append(severityClassification).append("\n\n")
        append("MANAGEMENT PHASES WITH TIME TARGETS\n").append(managementPhasesWithTimeTargets).append("\n\n")
        if (decisionPoints.isNotBlank()) {
            append("CLINICAL DECISION POINTS & ALTERNATIVES\n").append(decisionPoints).append("\n\n")
        }
        if (monitoringAndEscalation.isNotBlank()) {
            append("MONITORING, ESCALATION & DISPOSITION\n").append(monitoringAndEscalation).append("\n\n")
        }
        if (followUpAndPrevention.isNotBlank()) {
            append("FOLLOW-UP & PREVENTION\n").append(followUpAndPrevention).append("\n\n")
        }
        append("DOCUMENTATION SUMMARY\n").append(documentationSummary)
        if (learningPoints.isNotBlank()) {
            append("\n\nLEARNING POINTS & PITFALLS\n").append(learningPoints)
        }
        if (guidelineNotes.isNotBlank()) {
            append("\n\nGUIDELINES & REFERENCES\n").append(guidelineNotes)
        }
    }
}

sealed interface SocraticDrillUiState {
    data object Idle : SocraticDrillUiState
    data class Loading(val topic: String) : SocraticDrillUiState
    data class Presenting(
        val drillCase: SocraticDrillCase,
        val selectedOption: String? = null,
        val wrongAnswerLogged: Boolean = false
    ) : SocraticDrillUiState {
        val hasAnswered: Boolean get() = selectedOption != null
        val evaluation: LearnerChoiceEvaluation?
            get() = selectedOption?.let { drillCase.evaluateChoice(it) }
        val isCorrect: Boolean
            get() = selectedOption != null &&
                selectedOption.equals(drillCase.correctOption, ignoreCase = true)
    }
    data class Error(val message: String) : SocraticDrillUiState
}

sealed interface CaseAnalysisUiState {
    data object Idle : CaseAnalysisUiState
    data object Loading : CaseAnalysisUiState
    data class Result(val report: CaseAnalysisReport) : CaseAnalysisUiState
    data class Error(val message: String) : CaseAnalysisUiState
}

fun sanitizeUpToDateReferences(text: String): String {
    if (text.isBlank()) return text
    return UPTODATE_REGEX.replace(text, UPTODATE_REPLACEMENT_PHRASE)
}

fun formatTutorSourceLabel(librarySourceCount: Int): String =
    if (librarySourceCount > 0) "Library: $librarySourceCount sources" else "Model only"

fun formatTutorSourceLabel(
    librarySourceCount: Int,
    groundingSourceCount: Int
): String = formatTutorSourceLabel(
    librarySourceCount = librarySourceCount,
    groundingSourceCount = groundingSourceCount,
    isGroundingFallback = false
)

fun formatTutorSourceLabel(
    librarySourceCount: Int,
    groundingSourceCount: Int,
    isGroundingFallback: Boolean
): String {
    if (isGroundingFallback) {
        return if (librarySourceCount > 0) {
            "Library: $librarySourceCount sources · Fallback Model – Verification Required"
        } else {
            "Fallback Model – Verification Required"
        }
    }
    val groundedPart = when {
        groundingSourceCount == 1 -> "Grounded: 1 source"
        groundingSourceCount > 1 -> "Grounded: $groundingSourceCount sources"
        else -> null
    }
    return when {
        librarySourceCount > 0 && groundedPart != null ->
            "Library: $librarySourceCount sources · $groundedPart"
        librarySourceCount > 0 ->
            "Library: $librarySourceCount sources"
        groundedPart != null ->
            groundedPart
        else ->
            "Model only"
    }
}

fun formatWrongAnswerPipeEntry(
    nowMillis: Long,
    systemName: String,
    topic: String,
    myAnswer: String,
    correctAnswer: String,
    errorType: ErrorType,
    oneLineFix: String
): String {
    val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
    val clean: (String) -> String = { raw ->
        raw.replace("|", "/")
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }
    val safeSystem = clean(systemName).ifBlank { "General" }
    val safeTopic = clean(topic).ifBlank { "Clinical drill" }
    val safeMy = clean(myAnswer).ifBlank { "UNANSWERED" }
    val safeCorrect = clean(correctAnswer).ifBlank { "?" }
    val safeFix = clean(oneLineFix).ifBlank { "Review the mechanism and guideline." }
    return "$dateStr | $safeSystem | $safeTopic | $safeMy | $safeCorrect | ${errorType.tag} | $safeFix"
}

object TutorAntiSpoilerGuard {
    fun isTestBlockActive(activeBlock: ActiveTestBlockState?): Boolean {
        return activeBlock != null && activeBlock.mode == BlockMode.TEST && !activeBlock.isSubmitted
    }

    fun matchesActiveTestBlockQuestion(
        queryText: String,
        activeBlock: ActiveTestBlockState?,
        vignettesById: Map<String, VignetteEntity>
    ): Boolean {
        if (!isTestBlockActive(activeBlock) || activeBlock == null) return false
        val normalizedQuery = queryText.trim().lowercase(Locale.US)
        if (normalizedQuery.isEmpty()) return false

        val queryTokens = significantTokens(normalizedQuery)
        for (qId in activeBlock.questionIds) {
            if (normalizedQuery.contains(qId.lowercase(Locale.US))) {
                return true
            }
            val vignette = vignettesById[qId] ?: continue
            val normalizedTitle = vignette.title.trim().lowercase(Locale.US)
            if (normalizedTitle.length >= 4 &&
                (normalizedQuery.contains(normalizedTitle) || normalizedTitle.contains(normalizedQuery))
            ) {
                return true
            }
            val titleTokens = significantTokens(normalizedTitle)
            if (titleTokens.size >= 2 && queryTokens.intersect(titleTokens).size >= 2) {
                return true
            }
            if (titleTokens.size == 1 && queryTokens.contains(titleTokens.first())) {
                return true
            }
            val stemTokens = significantTokens(vignette.clinicalVignette)
            if (queryTokens.size >= 4 && stemTokens.isNotEmpty()) {
                val overlap = queryTokens.intersect(stemTokens).size
                if (overlap >= 4 && overlap.toDouble() / queryTokens.size.toDouble() >= 0.4) {
                    return true
                }
            }
        }
        return false
    }

    private fun significantTokens(raw: String): Set<String> {
        return NON_ALPHA_NUM_REGEX.replace(raw, " ")
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
    }
}
