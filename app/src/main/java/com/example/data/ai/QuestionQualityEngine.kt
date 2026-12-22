package com.example.data.ai

import com.example.data.model.QuestionIntent
import com.example.data.model.ReasoningLevel
import com.example.data.model.SocraticDrillCase
import java.util.Locale

data class ComplexityAssessment(
    val declaredLevel: ReasoningLevel,
    val inferredLevel: ReasoningLevel,
    val depthSignals: List<String>,
    val mismatchWarning: String = ""
)

/**
 * Step 7 question-quality, cognitive-complexity, answer-leakage, plausibility,
 * timeline-consistency, option-bias, and progressive Socratic-hint engine.
 *
 * Strictly additive to [ClinicalAmbiguityEngine] and [ClinicalCorrectnessValidator];
 * reuses [ClinicalValidationFinding], [ValidationCategory], and [ValidationSeverity].
 * Never auto-changes an answer key and never guarantees clinical correctness.
 */
object QuestionQualityEngine {

    private val FOURTH_ORDER_SIGNALS: List<Pair<String, Regex>> = listOf(
        "treatment response / failure" to Regex("""(?i)\b(?:despite\s+\d+|fails?\s+to\s+respond|no\s+improvement|persistent(?:ly)?\s+(?:febrile|positive|hypotensive|elevated)|refractory|treatment\s+failure|after\s+\d+\s*(?:hours?|days?|weeks?|months?)\s+of)\b"""),
        "contraindication / safety modifier" to Regex("""(?i)\b(?:allergic\s+to|anaphylax(?:is|tic)\s+history|contraindicat|qt\s+interval|qtc|egfr\s*[<:=]?\s*[1-5]?\d|child[- ]?pugh|pregnant|trimester|peptic\s+ulcer|baseline\s+ast|severe\s+hepatic|renal\s+impairment|bleeding\s+history)\b"""),
        "competing comorbidities" to Regex("""(?i)\b(?:comorbid|history\s+of\s+.*and\s+|cirrhosis.*renal|heart\s+failure.*ckd|atrial\s+fibrillation.*bleed|copd.*heart\s+failure|diabetes.*ckd|hiv.*cd4)\b"""),
        "severity / escalation threshold" to Regex("""(?i)\b(?:unstable|hemodynamically|vasopressor|refractory\s+shock|intubat|icu|escalat|switch\s+(?:to|regimen)|resistant|resistance|acquired\s+resistance)\b"""),
        "conflicting clinical findings" to Regex("""(?i)\b(?:however|despite\s+normal|paradoxical|discordant|negative\s+.*\s+yet|false[- ]negative|conflicting)\b""")
    )

    private val THIRD_ORDER_SIGNALS: List<Pair<String, Regex>> = listOf(
        "symptom + exam/lab integration" to Regex("""(?i)\b(?:presents?\s+with|physical\s+exam|laboratory|chest\s+radiograph|ecg|ct\s+|ultrasound|mri|echo)\b"""),
        "differential discrimination" to Regex("""(?i)\b(?:most\s+likely\s+diagnosis|distinguish|differentiate|next\s+best|most\s+appropriate|confirm|confirmatory|complication|mechanism|pathophysiology)\b"""),
        "temporal/risk context" to Regex("""(?i)\b(?:week|day|month|year|hour|history\s+of|risk\s+factor|exposure|travel|smoking|occupation)\b""")
    )

    private val SIMPLE_RECALL_LEAD_IN_REGEX = Regex(
        """(?i)\b(?:what\s+is\s+the\s+normal\s+range|define\b|which\s+gene|what\s+is\s+the\s+half[- ]?life|what\s+is\s+the\s+name\s+of\s+the\s+sign|which\s+chromosome)\b"""
    )

    private val EXPLICIT_ANSWER_LETTER_LEAK_REGEX = Regex(
        """(?i)\b(?:correct\s+(?:answer|option|choice)\s+is\s*(?:option\s*)?[A-E]|answer\s*:\s*[A-E]|select\s+(?:option\s*)?[A-E]|choose\s+(?:option\s*)?[A-E]|option\s+[A-E]\s+is\s+(?:correct|best))\b"""
    )

    private val ACUTE_EMERGENCY_STEM_REGEX = Regex(
        """(?i)\b(?:septic\s+shock|cardiogenic\s+shock|anaphylactic\s+shock|tension\s+pneumothorax|status\s+epilepticus|active\s+massive\s+hemorrhage|cardiac\s+arrest|bp\s*[6-8]\d\s*/|hypotensive.*unresponsive|stridor\s+and\s+hypotension)\b"""
    )

    private val UNSAFE_KEY_REGEX = Regex(
        """(?i)\b(?:discharge\s+home|reassure\s+and\s+discharge|do\s+nothing|no\s+further\s+testing\s+or\s+treatment|wait\s+[4-9]\s+(?:weeks?|months?)|observe\s+without\s+intervention|ignore\s+findings?)\b"""
    )

    private val SPO2_VAL_REGEX = Regex("""(?i)\b(?:spo2|sao2|o2\s*sat(?:uration)?)\s*(?:is|=|:)?\s*(\d{1,3})\s*%""")
    private val HR_VAL_REGEX = Regex("""(?i)\b(?:hr|heart\s+rate|pulse)\s*(?:is|=|:)?\s*(\d{1,3})\b""")
    private val RR_VAL_REGEX = Regex("""(?i)\b(?:rr|respiratory\s+rate)\s*(?:is|=|:)?\s*(\d{1,3})\b""")
    private val BP_VAL_REGEX = Regex("""(?i)\b(?:bp|blood\s+pressure)\s*(?:is|=|:)?\s*(\d{2,3})\s*/\s*(\d{2,3})""")
    private val TEMP_C_VAL_REGEX = Regex("""(?i)\b(?:temp(?:erature)?)\s*(?:is|=|:)?\s*(\d{2}(?:\.\d+)?)\s*°?\s*c\b""")
    private val PH_VAL_REGEX = Regex("""(?i)\b(?:arterial\s+|blood\s+)?ph\s*(?:is|=|:)?\s*(\d\.\d{1,2})\b""")
    private val K_VAL_REGEX = Regex("""(?i)\b(?:potassium|k\+?)\s*(?:is|=|:)?\s*(\d+(?:\.\d+)?)\s*(?:meq/l|mmol/l)\b""")
    private val NA_VAL_REGEX = Regex("""(?i)\b(?:sodium|na\+?)\s*(?:is|=|:)?\s*(\d{2,3})\s*(?:meq/l|mmol/l)\b""")
    private val GCS_VAL_REGEX = Regex("""(?i)\bgcs\s*(?:is|=|:)?\s*(\d{1,2})\b""")

    private val ABSOLUTE_WORDS_REGEX = Regex("""(?i)\b(?:always|never\s+in\s+any|exclusively\s+only|100%\s+certain|guarantees?\s+cure)\b""")

    private val ACUTE_HOURS_REGEX = Regex("""(?i)\b(?:sudden|acute)\s+(?:onset\s+)?(?:for\s+|over\s+|lasting\s+)?(\d+)\s*(?:min(?:ute)?s?|hours?|hrs?)\b""")
    private val CHRONIC_MONTHS_REGEX = Regex("""(?i)\b(?:progressive\s+for|worsening\s+over|symptoms?\s+for)\s+(\d+)\s*(?:months?|years?)\b""")
    private val ACUTE_ON_CHRONIC_ACK_REGEX = Regex("""(?i)\b(?:acute[- ]on[- ]chronic|exacerbation|baseline|background|previously|worsened\s+acutely|superimposed|history\s+of)\b""")

    private val NON_ALPHA_REGEX = Regex("""[^a-z0-9\s]+""")
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
        "have", "has", "had", "not", "but", "into", "over", "after", "before", "about",
        "patient", "presents", "years", "year", "old", "male", "female", "man", "woman",
        "most", "likely", "appropriate", "next", "best", "step", "which", "what", "following",
        "start", "give", "order", "obtain", "perform", "initiate", "administer", "therapy",
        "treatment", "management", "test", "study", "option", "choice", "normal", "high", "low"
    )

    fun assessComplexityLevel(
        stem: String,
        questionLeadIn: String,
        declaredLevel: ReasoningLevel,
        explanation: String = ""
    ): ComplexityAssessment {
        val combined = "$stem\n$questionLeadIn"
        val fourthSignals = FOURTH_ORDER_SIGNALS.filter { it.second.containsMatchIn(combined) }.map { it.first }
        val thirdSignals = THIRD_ORDER_SIGNALS.filter { it.second.containsMatchIn(combined) }.map { it.first }

        val isSimpleRecall = SIMPLE_RECALL_LEAD_IN_REGEX.containsMatchIn(questionLeadIn) &&
            fourthSignals.isEmpty() && thirdSignals.size < 2

        val inferredLevel = when {
            isSimpleRecall -> ReasoningLevel.THIRD_ORDER
            fourthSignals.size >= 2 || (fourthSignals.size == 1 && explanation.contains("step 2", ignoreCase = true)) ->
                ReasoningLevel.FOURTH_ORDER
            else -> ReasoningLevel.THIRD_ORDER
        }

        val mismatch = when {
            declaredLevel == ReasoningLevel.FOURTH_ORDER && fourthSignals.isEmpty() ->
                "Question is tagged ${declaredLevel.label}, but stem lacks clear multistage depth signals (treatment response, contraindication/safety modifier, competing comorbidities, severity escalation, or discordant findings). Length alone does not make a question 4th-order."
            declaredLevel == ReasoningLevel.MULTISTEP_LINKED && fourthSignals.isEmpty() && thirdSignals.size < 2 ->
                "Question is tagged ${declaredLevel.label}, but stem does not demonstrate linked multistage reasoning."
            isSimpleRecall ->
                "Lead-in resembles single-step factual recall rather than 3rd- or 4th-order clinical integration."
            else -> ""
        }

        return ComplexityAssessment(
            declaredLevel = declaredLevel,
            inferredLevel = inferredLevel,
            depthSignals = (fourthSignals + thirdSignals).distinct(),
            mismatchWarning = mismatch
        )
    }

    fun detectAnswerLeakage(
        stem: String,
        questionLeadIn: String,
        declaredIntent: QuestionIntent,
        options: List<Pair<String, String>>,
        correctOption: String,
        hints: List<String> = emptyList()
    ): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val normKey = correctOption.trim().uppercase(Locale.US)
        val keyedText = options.firstOrNull { it.first.equals(normKey, ignoreCase = true) }?.second.orEmpty()
        val distractorTexts = options.filterNot { it.first.equals(normKey, ignoreCase = true) }.map { it.second }

        // 1. Direct option-letter leak inside stem, lead-in, or hints
        val checkSurface = "$stem\n$questionLeadIn\n${hints.joinToString("\n")}"
        if (EXPLICIT_ANSWER_LETTER_LEAK_REGEX.containsMatchIn(checkSurface)) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.ANSWER_LEAKAGE,
                    severity = ValidationSeverity.CRITICAL,
                    code = "ANSWER_LETTER_LEAKED",
                    summaryLabel = "Answer leakage detected",
                    detail = "Stem, lead-in, or hint explicitly names the correct option letter."
                )
            )
        }

        // 2. Diagnosis name directly revealed in stem/lead-in when question asks for DIAGNOSIS
        if (declaredIntent == QuestionIntent.DIAGNOSIS && keyedText.length >= 6) {
            val cleanKeyLower = keyedText.trim().lowercase(Locale.US)
            val keyTokens = significantTokens(cleanKeyLower)
            val stemLower = "$stem $questionLeadIn".lowercase(Locale.US)
            val exactPhraseLeaked = cleanKeyLower.length >= 8 &&
                !cleanKeyLower.startsWith("acute ") &&
                stemLower.contains(cleanKeyLower)
            val allTokensInStem = keyTokens.size >= 2 && keyTokens.all { it in stemLower } &&
                distractorTexts.none { dist ->
                    val dTokens = significantTokens(dist)
                    dTokens.size >= 2 && dTokens.all { it in stemLower }
                }
            if (exactPhraseLeaked || allTokensInStem) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.ANSWER_LEAKAGE,
                        severity = ValidationSeverity.WARNING,
                        code = "DIAGNOSIS_REVEALED_IN_STEM",
                        summaryLabel = "Answer leakage detected",
                        detail = "Diagnosis question stem appears to name the keyed diagnosis ('$keyedText') directly."
                    )
                )
            }
        }

        // 3. Distinctive cue phrase from keyed option repeated verbatim in hints
        if (hints.isNotEmpty() && keyedText.isNotBlank()) {
            val keyedLower = keyedText.trim().lowercase(Locale.US)
            if (keyedLower.length >= 12) {
                hints.forEachIndexed { idx, hint ->
                    if (hint.lowercase(Locale.US).contains(keyedLower)) {
                        findings.add(
                            ClinicalValidationFinding(
                                category = ValidationCategory.ANSWER_LEAKAGE,
                                severity = ValidationSeverity.WARNING,
                                code = "HINT_REVEALS_KEYED_OPTION",
                                summaryLabel = "Answer leakage detected",
                                detail = "Progressive Hint ${idx + 1} repeats the keyed option wording verbatim."
                            )
                        )
                    }
                }
            }
        }

        return findings.distinctBy { "${it.code}:${it.detail}" }
    }

    fun detectNoDefensibleAnswer(
        stem: String,
        options: List<Pair<String, String>>,
        correctOption: String
    ): List<ClinicalValidationFinding> {
        val normKey = correctOption.trim().uppercase(Locale.US)
        val keyedText = options.firstOrNull { it.first.equals(normKey, ignoreCase = true) }?.second.orEmpty()
        if (keyedText.isBlank()) {
            return listOf(
                ClinicalValidationFinding(
                    category = ValidationCategory.ANSWER_KEY,
                    severity = ValidationSeverity.CRITICAL,
                    code = "NO_DEFENSIBLE_KEYED_TEXT",
                    summaryLabel = "Potential answer-key mismatch",
                    detail = "Keyed option '$correctOption' has no corresponding non-empty option text."
                )
            )
        }
        val allUnsafe = options.size >= 3 && options.all { UNSAFE_KEY_REGEX.containsMatchIn(it.second) }
        if (allUnsafe && ACUTE_EMERGENCY_STEM_REGEX.containsMatchIn(stem)) {
            return listOf(
                ClinicalValidationFinding(
                    category = ValidationCategory.ANSWER_KEY,
                    severity = ValidationSeverity.CRITICAL,
                    code = "NO_DEFENSIBLE_ANSWER_EMERGENCY",
                    summaryLabel = "Clinician review required",
                    detail = "Acute emergency stem lists only discharge/delay/no-intervention options — no defensible answer present."
                )
            )
        }
        if (ACUTE_EMERGENCY_STEM_REGEX.containsMatchIn(stem) && UNSAFE_KEY_REGEX.containsMatchIn(keyedText)) {
            return listOf(
                ClinicalValidationFinding(
                    category = ValidationCategory.ANSWER_KEY,
                    severity = ValidationSeverity.CRITICAL,
                    code = "UNSAFE_KEY_IN_EMERGENCY",
                    summaryLabel = "Clinician review required",
                    detail = "Keyed option $normKey recommends discharge/delay/observation in an acute emergency scenario."
                )
            )
        }
        return emptyList()
    }

    fun detectImplausibleFindings(text: String): List<ClinicalValidationFinding> {
        val issues = mutableListOf<String>()
        SPO2_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toIntOrNull() ?: return@forEach
            if (v > 100 || v < 20) issues.add("SpO2 $v% (outside physiological range)")
        }
        HR_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toIntOrNull() ?: return@forEach
            if (v > 300 || v < 15) issues.add("HR $v (outside physiological range)")
        }
        RR_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toIntOrNull() ?: return@forEach
            if (v > 80 || v < 2) issues.add("RR $v (outside physiological range)")
        }
        BP_VAL_REGEX.findAll(text).forEach { m ->
            val sys = m.groupValues[1].toIntOrNull() ?: return@forEach
            val dia = m.groupValues[2].toIntOrNull() ?: return@forEach
            if (sys > 300 || dia > 200 || sys <= dia) issues.add("BP $sys/$dia (implausible systolic/diastolic values)")
        }
        TEMP_C_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            if (v > 44.0 || v < 25.0) issues.add("Temp $v °C (outside physiological range)")
        }
        PH_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            if (v < 6.5 || v > 8.0) issues.add("pH $v (outside survivable physiological range)")
        }
        K_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            if (v < 1.0 || v > 12.0) issues.add("Potassium $v (outside physiological range)")
        }
        NA_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toDoubleOrNull() ?: return@forEach
            if (v < 90.0 || v > 200.0) issues.add("Sodium $v (outside physiological range)")
        }
        GCS_VAL_REGEX.findAll(text).forEach { m ->
            val v = m.groupValues[1].toIntOrNull() ?: return@forEach
            if (v < 3 || v > 15) issues.add("GCS $v (valid range is 3–15)")
        }
        if (issues.isEmpty()) return emptyList()
        return listOf(
            ClinicalValidationFinding(
                category = ValidationCategory.PLAUSIBILITY,
                severity = ValidationSeverity.CRITICAL,
                code = "IMPLAUSIBLE_CLINICAL_FINDING",
                summaryLabel = "Implausible finding",
                detail = "Check vital/lab plausibility: ${issues.distinct().joinToString("; ")}."
            )
        )
    }

    fun detectTimelineInconsistency(text: String): List<ClinicalValidationFinding> {
        val hasAcuteHours = ACUTE_HOURS_REGEX.containsMatchIn(text)
        val hasChronicMonths = CHRONIC_MONTHS_REGEX.containsMatchIn(text)
        if (hasAcuteHours && hasChronicMonths && !ACUTE_ON_CHRONIC_ACK_REGEX.containsMatchIn(text)) {
            return listOf(
                ClinicalValidationFinding(
                    category = ValidationCategory.TIMELINE,
                    severity = ValidationSeverity.WARNING,
                    code = "TIMELINE_ACUTE_VS_CHRONIC_CONFLICT",
                    summaryLabel = "Clinical timeline review",
                    detail = "Stem describes both acute hour-scale onset and chronic month/year-scale progression without clarifying acute-on-chronic context."
                )
            )
        }
        return emptyList()
    }

    fun detectOptionBiasAndClues(
        options: List<Pair<String, String>>,
        correctOption: String
    ): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val normKey = correctOption.trim().uppercase(Locale.US)
        val keyedText = options.firstOrNull { it.first.equals(normKey, ignoreCase = true) }?.second.orEmpty()
        val distractors = options.filterNot { it.first.equals(normKey, ignoreCase = true) }

        val keyWords = wordCount(keyedText)
        val avgDistWords = if (distractors.isNotEmpty()) {
            distractors.map { wordCount(it.second) }.average()
        } else 0.0
        if (keyWords >= 16 && avgDistWords > 0.0 && keyWords > avgDistWords * 2.4) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.DISTRACTOR,
                    severity = ValidationSeverity.WARNING,
                    code = "OPTION_LENGTH_CLUE",
                    summaryLabel = "Option balance review",
                    detail = "Keyed option $normKey ($keyWords words) is substantially longer than average distractors (${avgDistWords.toInt()} words), which may create a test-taking clue."
                )
            )
        }
        distractors.forEach { (letter, text) ->
            if (ABSOLUTE_WORDS_REGEX.containsMatchIn(text)) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.DISTRACTOR,
                        severity = ValidationSeverity.INFO,
                        code = "ABSOLUTE_WORDING_DISTRACTOR",
                        summaryLabel = "Option wording note",
                        detail = "Distractor $letter uses absolute phrasing ('always'/'never'/'100%') that can make it easily eliminable."
                    )
                )
            }
        }
        return findings
    }

    fun detectExplanationAdequacy(
        explanationText: String,
        options: List<Pair<String, String>>,
        correctOption: String,
        optionAudits: List<OptionAuditVerdictInput>
    ): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val cleanExp = explanationText.trim()
        val wordLen = wordCount(cleanExp)
        val normKey = correctOption.trim().uppercase(Locale.US)
        val keyedText = options.firstOrNull { it.first.equals(normKey, ignoreCase = true) }?.second.orEmpty().trim()
        val merelyRepeatsKey = cleanExp.equals(keyedText, ignoreCase = true) ||
            cleanExp.equals("Option $normKey", ignoreCase = true) ||
            cleanExp.equals(normKey, ignoreCase = true)

        if (cleanExp.isBlank() || wordLen < 8 || merelyRepeatsKey) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.EXPLANATION,
                    severity = ValidationSeverity.WARNING,
                    code = "EXPLANATION_TOO_BRIEF",
                    summaryLabel = "Explanation needs depth",
                    detail = "Explanation is too terse to justify why option $normKey is preferred over alternatives."
                )
            )
        }
        if (optionAudits.isNotEmpty()) {
            val missingReasons = optionAudits
                .filterNot { it.letter.equals(normKey, true) }
                .filter { it.reason.trim().length < 8 }
                .map { it.letter.uppercase(Locale.US) }
            if (missingReasons.isNotEmpty()) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.DISTRACTOR,
                        severity = ValidationSeverity.WARNING,
                        code = "DISTRACTOR_RATIONALE_INCOMPLETE",
                        summaryLabel = "Distractor rationale incomplete",
                        detail = "Distractor(s) ${missingReasons.joinToString(", ")} lack substantive explanation of why they are less appropriate here."
                    )
                )
            }
        }
        return findings
    }

    fun auditQuestionQuality(
        stem: String,
        questionLeadIn: String,
        declaredIntent: QuestionIntent,
        declaredLevel: ReasoningLevel,
        options: List<Pair<String, String>>,
        correctOption: String,
        explanationText: String,
        optionAudits: List<OptionAuditVerdictInput> = emptyList(),
        hints: List<String> = emptyList()
    ): List<ClinicalValidationFinding> = buildList {
        addAll(detectNoDefensibleAnswer(stem, options, correctOption))
        addAll(detectAnswerLeakage(stem, questionLeadIn, declaredIntent, options, correctOption, hints))
        addAll(detectImplausibleFindings(stem))
        addAll(detectTimelineInconsistency(stem))
        addAll(detectOptionBiasAndClues(options, correctOption))
        addAll(detectExplanationAdequacy(explanationText, options, correctOption, optionAudits))

        val complexity = assessComplexityLevel(stem, questionLeadIn, declaredLevel, explanationText)
        if (complexity.mismatchWarning.isNotBlank()) {
            add(
                ClinicalValidationFinding(
                    category = ValidationCategory.COMPLEXITY,
                    severity = ValidationSeverity.WARNING,
                    code = "COMPLEXITY_DEPTH_MISMATCH",
                    summaryLabel = "Complexity review",
                    detail = complexity.mismatchWarning
                )
            )
        }
    }.distinctBy { "${it.code}:${it.detail}" }

    /**
     * Produces 4 progressive, non-spoiler Socratic hints (Hint 1 -> Hint 4) without any extra AI call.
     * Sanitizes any model-supplied hints to strip answer-letter leakage and verbatim keyed option text.
     */
    fun buildProgressiveHints(drillCase: SocraticDrillCase): List<String> {
        val normKey = drillCase.correctOption.trim().uppercase(Locale.US)
        val keyedText = drillCase.options.firstOrNull { it.letter.equals(normKey, true) }?.text.orEmpty()
        val cleanSupplied = drillCase.socraticHints
            .map { sanitizeHintText(it, normKey, keyedText, drillCase.topic, drillCase.questionIntent) }
            .filter { it.isNotBlank() }

        if (cleanSupplied.size >= 4) {
            return cleanSupplied.take(4)
        }

        val stemBody = drillCase.stem
            .replace(drillCase.questionLeadIn, "")
            .trim()
            .trimEnd('?')
        val firstSentences = stemBody
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 12 }

        val hint1Fallback = firstSentences.firstOrNull()
            ?.let { "Key finding to anchor your problem representation: focus on \"$it\"" }
            ?: "Identify the patient's age, symptom tempo, and most abnormal objective finding first."

        val mechClause = drillCase.diagnosisAndMechanism
            .split(Regex("(?<=[.!?])\\s+"))
            .firstOrNull { it.length >= 15 }
            ?.let { sanitizeHintText(it, normKey, keyedText, drillCase.topic, drillCase.questionIntent) }
            .orEmpty()
        val hint2Fallback = if (mechClause.length >= 18) {
            "Syndrome & mechanism check: think about what underlying process connects these findings ($mechClause)."
        } else {
            "Consider the overarching syndrome and primary physiologic mechanism tying the history and exam together."
        }

        val intentCue = when (drillCase.questionIntent) {
            QuestionIntent.DIAGNOSIS -> "differentiate the leading syndrome from the closest mimic using discriminating clues"
            QuestionIntent.INVESTIGATION -> "pick the highest-yield next test given pretest probability before jumping to treatment"
            QuestionIntent.CONFIRMATORY_INVESTIGATION -> "separate an initial screening/bedside step from the test that confirms etiology or resistance"
            QuestionIntent.INITIAL_STABILIZATION -> "address immediate airway, breathing, circulation, or infection-control threats first"
            QuestionIntent.INITIAL_MANAGEMENT -> "separate immediate initial action from downstream definitive management"
            QuestionIntent.MEDICATION_SELECTION -> "check contraindications, comorbidities, pregnancy, renal, and hepatic safety before selecting a drug"
            QuestionIntent.DEFINITIVE_TREATMENT -> "identify the targeted long-term/curative therapy after stabilization and confirmation"
            QuestionIntent.TREATMENT_RESPONSE -> "evaluate whether inadequate response points to adherence, resistance, complication, or wrong diagnosis"
            QuestionIntent.MECHANISM, QuestionIntent.PATHOPHYSIOLOGY -> "trace the upstream cellular or hemodynamic defect rather than just the symptom"
            QuestionIntent.COMPLICATION -> "anticipate the highest-risk downstream morbidity or treatment toxicity"
            QuestionIntent.PREVENTION -> "focus on risk reduction, prophylaxis, screening, or transmission control"
            QuestionIntent.LONG_TERM_MANAGEMENT, QuestionIntent.MONITORING -> "prioritize ongoing disease control, safety monitoring, and relapse detection"
            QuestionIntent.INTERPRETATION -> "interpret the abnormal result strictly in the context of pretest probability and limitations"
            else -> "clarify whether the lead-in asks for diagnosis, testing, stabilization, or definitive therapy"
        }
        val hint3Fallback = "Narrow the differential / decision domain: $intentCue."

        val hint4Fallback = buildString {
            append("Final reasoning cue (compare options side-by-side): ask which option directly answers \"")
            append(drillCase.effectiveLeadIn().ifBlank { "this exact clinical question" })
            append("\" without overlooking safety limits, missing data, or clinical certainty (")
            append(drillCase.clinicalCertainty.label.lowercase(Locale.US))
            append(").")
        }

        val merged = listOf(
            cleanSupplied.getOrNull(0) ?: hint1Fallback,
            cleanSupplied.getOrNull(1) ?: hint2Fallback,
            cleanSupplied.getOrNull(2) ?: hint3Fallback,
            cleanSupplied.getOrNull(3) ?: hint4Fallback
        )
        return merged.map {
            sanitizeHintText(it, normKey, keyedText, drillCase.topic, drillCase.questionIntent)
        }
    }

    fun sanitizeHintText(
        rawHint: String,
        correctOptionLetter: String,
        keyedOptionText: String,
        topic: String,
        intent: QuestionIntent
    ): String {
        var cleaned = rawHint.trim()
        if (cleaned.isEmpty()) return ""
        // Strip explicit option-letter giveaways
        cleaned = EXPLICIT_ANSWER_LETTER_LEAK_REGEX.replace(cleaned, "[option redacted]")
        cleaned = Regex("""(?i)\boption\s+${Regex.escape(correctOptionLetter)}\b""").replace(cleaned, "one of the options")
        // Avoid quoting the keyed option verbatim
        val keyClean = keyedOptionText.trim()
        if (keyClean.length >= 10 && cleaned.contains(keyClean, ignoreCase = true)) {
            cleaned = cleaned.replace(keyClean, "[target action]", ignoreCase = true)
        }
        // Avoid naming the diagnosis verbatim when the question asks for DIAGNOSIS
        if (intent == QuestionIntent.DIAGNOSIS && topic.trim().length >= 5) {
            cleaned = cleaned.replace(topic.trim(), "the primary condition", ignoreCase = true)
        }
        return cleaned.replace(Regex("""\s+"""), " ").trim()
    }

    private fun wordCount(text: String): Int =
        text.trim().split(Regex("""\s+""")).count { it.isNotBlank() }

    private fun significantTokens(raw: String): Set<String> =
        NON_ALPHA_REGEX.replace(raw.lowercase(Locale.US), " ")
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
}
