package com.example.data.model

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

data class SocraticDrillOption(
    val letter: String,
    val text: String
)

data class SocraticDistractorNote(
    val letter: String,
    val whenCorrect: String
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
    val groundingSources: List<String> = emptyList()
) {
    fun orderedExplanationAfterChoice(selectedLetter: String): String {
        val isCorrect = selectedLetter.equals(correctOption, ignoreCase = true)
        val verdict = if (isCorrect) "Correct" else "Incorrect"
        val distractors = distractorEliminations
            .filterNot { it.letter.equals(correctOption, ignoreCase = true) }
            .joinToString("\n") { "- ${it.letter}: ${sanitizeUpToDateReferences(it.whenCorrect)}" }
            .ifBlank { "- See scenario comparison for each distractor." }
        return buildString {
            append("VERDICT: ").append(verdict).append("\n\n")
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
    val groundingSources: List<String> = emptyList()
) {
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
        groundingSources = groundingSources
    )

    fun toCopyableText(): String = buildString {
        append(AI_GENERATED_NOTICE).append("\n\n")
        append("TRIAGE AND RED FLAGS\n").append(triageAndRedFlags).append("\n\n")
        append("HISTORY\n").append(history).append("\n\n")
        append("EXAMINATION WITH VITAL SIGNS\n").append(examinationWithVitals).append("\n\n")
        append("DIFFERENTIAL (SUPPORTING & REFUTING FEATURES)\n").append(differential).append("\n\n")
        append("INVESTIGATIONS IN TIERS\n").append(investigationsInTiers).append("\n\n")
        append("SEVERITY CLASSIFICATION\n").append(severityClassification).append("\n\n")
        append("MANAGEMENT PHASES WITH TIME TARGETS\n").append(managementPhasesWithTimeTargets).append("\n\n")
        append("DOCUMENTATION SUMMARY\n").append(documentationSummary)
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
        val isCorrect: Boolean get() = selectedOption != null &&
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
): String {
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
