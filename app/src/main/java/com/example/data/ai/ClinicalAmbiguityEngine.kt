package com.example.data.ai

import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.ClinicalCertainty
import com.example.data.model.QuestionIntent
import com.example.data.model.SocraticDrillCase
import java.util.Locale

data class DrillValidationResult(
    val validatedCase: SocraticDrillCase,
    val structuralErrors: List<String>,
    val clinicalWarnings: List<String>,
    val requiresRepair: Boolean
)

data class CaseValidationResult(
    val validatedReport: CaseAnalysisReport,
    val structuralErrors: List<String>,
    val clinicalWarnings: List<String>,
    val requiresRepair: Boolean
)

object ClinicalAmbiguityEngine {

    private val LEAD_IN_STARTER_REGEX = Regex(
        """(?is)(which of the following[^?]*\?|what is the [^?]*\?|what should [^?]*\?|how should [^?]*\?|what would [^?]*\?|which test[^?]*\?|which treatment[^?]*\?|which medication[^?]*\?|which step[^?]*\?|which diagnosis[^?]*\?)"""
    )

    private val WEIGHT_BASED_DOSE_REGEX = Regex(
        """\b\d+(?:\.\d+)?\s*(?:mg/kg|mcg/kg|ug/kg|units?/kg|iu/kg|ml/kg)\b""",
        RegexOption.IGNORE_CASE
    )

    private val WEIGHT_SUPPLIED_REGEX = Regex(
        """\b\d+(?:\.\d+)?\s*kg\b""",
        RegexOption.IGNORE_CASE
    )

    private val RENAL_SUPPLIED_REGEX = Regex(
        """\b(?:creatinine|cr|egfr|gfr|bun|renal)\b""",
        RegexOption.IGNORE_CASE
    )

    private val RENAL_ADJUSTED_HINT_REGEX = Regex(
        """\b(?:vancomycin|aminoglycoside|gentamicin|amikacin|enoxaparin|lmwh|metformin|dabigatran|tenofovir|tdf|ethambutol|streptomycin|acyclovir|fluconazole)\b""",
        RegexOption.IGNORE_CASE
    )

    private val SEVERITY_SCORE_REGEX = Regex(
        """\b(?:ctas|esi|news2?|curb-?65|qsofa|sofa|wells|cha2ds2|apache|meld|child-pugh|bishop|apgar|grace|timi)\s*(?:score|level|class)?\s*(?:is|=|:|\bof\b)?\s*[0-9ivx]+""",
        RegexOption.IGNORE_CASE
    )

    private val VITALS_REGEX = Regex(
        """\b(?:bp|blood pressure|hr|heart rate|pulse|rr|respiratory rate|temp|temperature|spo2|sao2|o2\s*sat|gcs)\b""",
        RegexOption.IGNORE_CASE
    )

    const val INSUFFICIENT_SEVERITY_STATEMENT =
        "Formal severity classification cannot be reliably assigned from the available information."

    fun extractQuestionLeadIn(stem: String, explicitLeadIn: String = ""): String {
        val cleanExplicit = explicitLeadIn.trim()
        if (cleanExplicit.isNotBlank() && cleanExplicit.contains("?")) {
            return cleanExplicit
        }
        val cleanStem = stem.trim()
        if (cleanStem.isBlank()) return ""
        val starterMatch = LEAD_IN_STARTER_REGEX.findAll(cleanStem).lastOrNull()
        if (starterMatch != null) {
            return starterMatch.value.trim()
        }
        if (!cleanStem.contains("?")) return ""
        val lastBreak = maxOf(
            cleanStem.lastIndexOf(". "),
            cleanStem.lastIndexOf(".\n"),
            cleanStem.lastIndexOf("\n")
        )
        val candidate = if (lastBreak >= 0) cleanStem.substring(lastBreak + 1).trim() else cleanStem
        return if (candidate.endsWith("?")) candidate else ""
    }

    fun inferIntentFromLeadIn(leadIn: String): QuestionIntent {
        val lower = leadIn.trim().lowercase(Locale.US)
        if (lower.isBlank()) return QuestionIntent.UNSPECIFIED
        return when {
            listOf("most likely diagnosis", "underlying diagnosis", "cause of", "most likely pathogen", "most likely etiology").any { it in lower } ->
                QuestionIntent.DIAGNOSIS
            listOf("pathophysiology", "pathophysiologic").any { it in lower } ->
                QuestionIntent.PATHOPHYSIOLOGY
            listOf("mechanism of", "molecular mechanism", "underlying mechanism", "pharmacologic mechanism", "how does this").any { it in lower } ->
                QuestionIntent.MECHANISM
            listOf("treatment response", "response to therapy", "response to treatment", "assess response", "indicator of response", "evidence of response").any { it in lower } ->
                QuestionIntent.TREATMENT_RESPONSE
            listOf("interpret", "what does this finding", "what do these results", "explain the finding").any { it in lower } ->
                QuestionIntent.INTERPRETATION
            listOf("confirmatory test", "gold standard", "most accurate confirmatory", "best test to confirm", "definitive test", "definitive diagnostic test").any { it in lower } ->
                QuestionIntent.CONFIRMATORY_INVESTIGATION
            listOf("diagnostic", "confirm", "confirmatory", "most accurate test", "which test", "which investigation", "imaging", "culture", "biopsy", "workup").any { it in lower } ->
                QuestionIntent.INVESTIGATION
            listOf("long-term", "long term", "maintenance therapy", "maintenance regimen", "chronic management", "outpatient follow-up regimen").any { it in lower } ->
                QuestionIntent.LONG_TERM_MANAGEMENT
            listOf("initial stabilization", "immediate stabilization", "first stabilization", "resuscit", "stabilize the patient").any { it in lower } ->
                QuestionIntent.INITIAL_STABILIZATION
            listOf("initial management", "most appropriate initial", "immediate step", "first step", "stabiliz", "initial empiric", "initial treatment", "initial therapy", "initial regimen", "which treatment should be started").any { it in lower } ->
                QuestionIntent.INITIAL_MANAGEMENT
            listOf("which medication", "which drug", "most appropriate antibiotic", "most appropriate pharmacotherapy", "most appropriate agent", "best medication", "best drug").any { it in lower } ->
                QuestionIntent.MEDICATION_SELECTION
            listOf("definitive", "curative").any { it in lower } ->
                QuestionIntent.DEFINITIVE_TREATMENT
            listOf("complication", "adverse effect", "toxicity", "treatment failure", "resistant", "resistance").any { it in lower } ->
                QuestionIntent.COMPLICATION
            listOf("monitor", "follow-up", "follow up", "surveillance", "repeat").any { it in lower } ->
                QuestionIntent.MONITORING
            listOf("prognos", "mortality", "survival", "outcome").any { it in lower } ->
                QuestionIntent.PROGNOSIS
            listOf("prevent", "prophylax", "infection control", "isolation", "vaccin", "screen").any { it in lower } ->
                QuestionIntent.PREVENTION
            listOf("next best step", "most appropriate next step", "next step in management", "next step").any { it in lower } ->
                QuestionIntent.NEXT_BEST_STEP
            else -> QuestionIntent.UNSPECIFIED
        }
    }

    internal fun areIntentsCompatible(inferred: QuestionIntent, declared: QuestionIntent): Boolean {
        if (inferred == QuestionIntent.UNSPECIFIED || declared == QuestionIntent.UNSPECIFIED) return true
        if (inferred == declared) return true
        if (inferred == QuestionIntent.NEXT_BEST_STEP &&
            declared in setOf(
                QuestionIntent.INITIAL_MANAGEMENT,
                QuestionIntent.INITIAL_STABILIZATION,
                QuestionIntent.INVESTIGATION,
                QuestionIntent.CONFIRMATORY_INVESTIGATION,
                QuestionIntent.MEDICATION_SELECTION
            )
        ) return true
        val pair = setOf(inferred, declared)
        return pair == setOf(QuestionIntent.INVESTIGATION, QuestionIntent.CONFIRMATORY_INVESTIGATION) ||
            pair == setOf(QuestionIntent.INITIAL_MANAGEMENT, QuestionIntent.INITIAL_STABILIZATION) ||
            pair == setOf(QuestionIntent.DEFINITIVE_TREATMENT, QuestionIntent.MEDICATION_SELECTION) ||
            pair == setOf(QuestionIntent.INITIAL_MANAGEMENT, QuestionIntent.MEDICATION_SELECTION) ||
            pair == setOf(QuestionIntent.MECHANISM, QuestionIntent.PATHOPHYSIOLOGY)
    }

    fun analyzeDrillCase(
        drillCase: SocraticDrillCase,
        groundingFallbackUsed: Boolean = drillCase.isGroundingFallback
    ): DrillValidationResult {
        val structuralErrors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val defensible = linkedSetOf<String>()

        val cleanStem = drillCase.stem.trim()
        if (cleanStem.isBlank()) {
            structuralErrors.add("Missing clinical vignette stem.")
        }
        val optionLetters = drillCase.options.map { it.letter.trim().uppercase(Locale.US) }
        if (drillCase.options.size != 5 || optionLetters.toSet() != setOf("A", "B", "C", "D", "E")) {
            structuralErrors.add("Drill must have 5 distinct options labeled A through E.")
        }
        if (drillCase.options.any { it.text.isBlank() }) {
            structuralErrors.add("All 5 options must have non-empty text.")
        }
        val normalizedCorrect = drillCase.correctOption.trim().uppercase(Locale.US)
        if (normalizedCorrect !in setOf("A", "B", "C", "D", "E")) {
            structuralErrors.add("correctOption must be A, B, C, D, or E.")
        } else {
            defensible.add(normalizedCorrect)
        }
        if (drillCase.diagnosisAndMechanism.isBlank()) {
            structuralErrors.add("Missing diagnosisAndMechanism.")
        }
        if (drillCase.threeWayDiscrimination.isBlank()) {
            structuralErrors.add("Missing threeWayDiscrimination.")
        }
        if (drillCase.doseAndMonitoring.isBlank()) {
            structuralErrors.add("Missing doseAndMonitoring.")
        }
        if (drillCase.pearl.isBlank()) {
            structuralErrors.add("Missing pearl.")
        }

        val resolvedLeadIn = extractQuestionLeadIn(cleanStem, drillCase.questionLeadIn)
        val inferredIntent = inferIntentFromLeadIn(resolvedLeadIn)
        val declaredIntent = if (drillCase.questionIntent != QuestionIntent.UNSPECIFIED) {
            drillCase.questionIntent
        } else {
            inferredIntent
        }

        var status = drillCase.ambiguityStatus
        val ambiguityReasons = mutableListOf<String>()
        if (drillCase.ambiguityReason.isNotBlank()) {
            ambiguityReasons.add(drillCase.ambiguityReason.trim())
        }
        var parallelNote = drillCase.parallelInterventionsNote.trim()

        // Rule 1: Missing explicit question lead-in -> NOT a complete single-best-answer question
        if (resolvedLeadIn.isBlank()) {
            status = AmbiguityStatus.INSUFFICIENT_INFORMATION
            ambiguityReasons.add(
                "No explicit question lead-in was provided (e.g., whether the question asks for initial treatment, diagnostic confirmation, or infection control). Learner choices are evaluated as clinical reasoning rather than auto-marked wrong."
            )
            warnings.add("Incomplete question: missing explicit question lead-in.")
            defensible.addAll(detectParallelClinicalOptions(drillCase))
        }

        // Rule 2: Intent vs lead-in conflict
        if (!areIntentsCompatible(inferredIntent, drillCase.questionIntent)) {
            warnings.add(
                "Lead-in suggests '${inferredIntent.label}' while declared intent is '${drillCase.questionIntent.label}'."
            )
            if (status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                status = AmbiguityStatus.AMBIGUOUS
                ambiguityReasons.add("Lead-in wording and declared question intent diverge (${inferredIntent.label} vs ${drillCase.questionIntent.label}).")
            }
        }

        // Rule 3: Parallel interventions on generic "next step" / unspecified treatment-vs-diagnostic options
        val parallelMatch = detectParallelInterventionsConflict(drillCase, resolvedLeadIn, declaredIntent)
        if (parallelMatch != null) {
            defensible.addAll(parallelMatch.defensibleLetters)
            if (parallelNote.isBlank()) {
                parallelNote = parallelMatch.parallelNote
            }
            if (parallelMatch.isAmbiguous) {
                if (status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                    status = AmbiguityStatus.MULTIPLE_DEFENSIBLE_OPTIONS
                }
                ambiguityReasons.add(parallelMatch.reason)
                warnings.add("Multiple clinically defensible parallel actions detected.")
            }
        }

        // Rule 4: Presumptive diagnosis vs confirmed diagnosis confusion check.
        // AFB smear positivity alone does NOT definitively confirm M. tuberculosis (NTM possible; no rifampin DST).
        val lowerStem = cleanStem.lowercase(Locale.US)
        val hasTbSuspectNoMicroConfirm =
            (listOf("tuberculosis", "tb ", "cough", "hemoptysis", "night sweats", "upper lobe", "cavitary", "afb positive", "smear positive").count { it in lowerStem } >= 2) &&
                !ClinicalCorrectnessValidator.hasMtbSpecificConfirmation(cleanStem)
        val resolvedCertainty = if (hasTbSuspectNoMicroConfirm &&
            drillCase.clinicalCertainty == ClinicalCertainty.CONFIRMED_DIAGNOSIS
        ) {
            warnings.add("Presumptive TB presentation (including AFB smear alone without MTB-specific molecular/culture confirmation) downgraded from CONFIRMED to PROBABLE_DIAGNOSIS.")
            ClinicalCertainty.PROBABLE_DIAGNOSIS
        } else {
            drillCase.clinicalCertainty
        }

        // Rule 5: Weight-based dosing or renal-adjusted drug without patient parameters
        val fullClinicalText = "${drillCase.doseAndMonitoring} ${drillCase.options.joinToString(" ") { it.text }}"
        if (WEIGHT_BASED_DOSE_REGEX.containsMatchIn(fullClinicalText) && !WEIGHT_SUPPLIED_REGEX.containsMatchIn(cleanStem)) {
            warnings.add("Weight-based dosing discussed without patient weight in stem — verify actual patient weight before dosing.")
        }
        if (RENAL_ADJUSTED_HINT_REGEX.containsMatchIn(fullClinicalText) && !RENAL_SUPPLIED_REGEX.containsMatchIn(cleanStem)) {
            warnings.add("Renally cleared/adjusted agent discussed without baseline Cr/eGFR — verify renal function.")
        }

        // Rule 6: Option text answer-key alignment check (detect diagnostic-option selected when lead-in asks initial treatment, or vice-versa)
        val selectedCorrectText = drillCase.options
            .firstOrNull { it.letter.equals(normalizedCorrect, ignoreCase = true) }
            ?.text
            ?.lowercase(Locale.US)
            .orEmpty()
        if (resolvedLeadIn.isNotBlank() && declaredIntent == QuestionIntent.INITIAL_MANAGEMENT) {
            val looksPurelyDiagnostic = listOf("order ", "obtain ", "send sputum", "perform biopsy", "ct scan").any { it in selectedCorrectText } &&
                !listOf("start", "initiate", "administer", "give", "isolate", "oxygen", "fluid", "aspirin", "antibiotic", "ripe", "rhze").any { it in selectedCorrectText }
            if (looksPurelyDiagnostic) {
                warnings.add("Question asks for initial treatment/management, yet keyed option ($normalizedCorrect) appears diagnostic.")
                if (status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                    status = AmbiguityStatus.AMBIGUOUS
                    ambiguityReasons.add("Mismatch between initial-treatment lead-in and diagnostic keyed option ($normalizedCorrect).")
                }
            }
        }

        // Rule 7: Duplicate or near-identical options
        val normalizedTexts = drillCase.options.map { it.text.trim().lowercase(Locale.US) }
        if (normalizedTexts.toSet().size < normalizedTexts.size) {
            structuralErrors.add("Duplicate option wording detected among A-E.")
        }

        // Rule 8: Search grounding fallback annotation
        val finalFallback = groundingFallbackUsed || drillCase.isGroundingFallback
        if (finalFallback) {
            warnings.add("Live search grounding was unavailable; verify local/recent guideline doses and thresholds before relying.")
            if (status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                status = AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION
                ambiguityReasons.add("Generated via fallback without live search grounding. Guideline doses and protocol updates must be verified.")
            }
        }

        // Merge caller-supplied defensible options
        drillCase.defensibleOptions.forEach {
            val up = it.trim().uppercase(Locale.US)
            if (up in setOf("A", "B", "C", "D", "E")) defensible.add(up)
        }

        // Delegate shared answer-key consistency, medication safety, and TB proportionality checks
        val correctness = ClinicalCorrectnessValidator.validateDrillCase(
            drillCase = drillCase.copy(
                questionLeadIn = resolvedLeadIn,
                questionIntent = declaredIntent,
                clinicalCertainty = resolvedCertainty,
                isGroundingFallback = finalFallback
            )
        )
        correctness.findings.forEach { finding ->
            if (finding.severity == ValidationSeverity.CRITICAL) {
                if (finding.code in setOf(
                        "AUDIT_VERDICT_KEY_MISMATCH",
                        "MULTIPLE_OPTIONS_MARKED_CORRECT",
                        "EXPLANATION_KEY_CONTRADICTION",
                        "CONTRAINDICATION_RECOMMENDED",
                        "MUTUALLY_INCOMPATIBLE_DISPOSITION",
                        "TB_AFB_SMEAR_NOT_DEFINITIVE",
                        "IMPLAUSIBLE_CLINICAL_FINDING",
                        "ANSWER_LETTER_LEAKED",
                        "NO_DEFENSIBLE_ANSWER_EMERGENCY",
                        "UNSAFE_KEY_IN_EMERGENCY"
                    )
                ) {
                    structuralErrors.add("${finding.summaryLabel}: ${finding.detail}")
                }
            }
            if (finding.severity != ValidationSeverity.INFO &&
                finding.code !in setOf("MISSING_WEIGHT", "MISSING_RENAL_FUNCTION", "DOSE_UNVERIFIED_BY_EVIDENCE")
            ) {
                warnings.add("${finding.summaryLabel}: ${finding.detail}")
            }
        }

        val isVerified = structuralErrors.isEmpty() &&
            status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER &&
            !finalFallback

        val updatedCase = drillCase.copy(
            questionLeadIn = resolvedLeadIn,
            questionIntent = declaredIntent,
            clinicalCertainty = resolvedCertainty,
            ambiguityStatus = status,
            ambiguityReason = ambiguityReasons.distinct().joinToString(" "),
            defensibleOptions = defensible.toList(),
            parallelInterventionsNote = parallelNote,
            clinicalValidationWarnings = (drillCase.clinicalValidationWarnings + warnings).distinct(),
            isGroundingFallback = finalFallback,
            isClinicallyVerified = isVerified
        )

        val needsRepair = structuralErrors.isNotEmpty() ||
            (resolvedLeadIn.isBlank() && structuralErrors.isEmpty()) ||
            status in setOf(AmbiguityStatus.AMBIGUOUS, AmbiguityStatus.MULTIPLE_DEFENSIBLE_OPTIONS)

        return DrillValidationResult(
            validatedCase = updatedCase,
            structuralErrors = structuralErrors.distinct(),
            clinicalWarnings = updatedCase.clinicalValidationWarnings,
            requiresRepair = needsRepair
        )
    }

    fun analyzeCaseReport(
        caseText: String,
        report: CaseAnalysisReport,
        groundingFallbackUsed: Boolean = report.isGroundingFallback
    ): CaseValidationResult {
        val structuralErrors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val cleanInput = caseText.trim()
        val lowerInput = cleanInput.lowercase(Locale.US)

        if (report.triageAndRedFlags.isBlank()) structuralErrors.add("Missing triageAndRedFlags.")
        if (report.history.isBlank()) structuralErrors.add("Missing history.")
        if (report.examinationWithVitals.isBlank()) structuralErrors.add("Missing examinationWithVitals.")
        if (report.differential.isBlank()) structuralErrors.add("Missing differential.")
        if (report.investigationsInTiers.isBlank()) structuralErrors.add("Missing investigationsInTiers.")
        if (report.severityClassification.isBlank()) structuralErrors.add("Missing severityClassification.")
        if (report.managementPhasesWithTimeTargets.isBlank()) structuralErrors.add("Missing managementPhasesWithTimeTargets.")
        if (report.documentationSummary.isBlank()) structuralErrors.add("Missing documentationSummary.")

        val missingAssessment = ClinicalCorrectnessValidator.validateMissingVariablesAndSeverity(
            inputText = cleanInput,
            outputText = "${report.severityClassification}\n${report.managementPhasesWithTimeTargets}"
        )
        val missingVars = mutableListOf<String>()
        if (!VITALS_REGEX.containsMatchIn(cleanInput)) {
            missingVars.add("vital signs (BP, HR, RR, Temp, SpO2)")
        } else {
            missingAssessment.missingVariables.filter {
                it in setOf("blood pressure (BP)", "heart rate (HR)", "respiratory rate (RR)", "oxygen saturation (SpO2)", "temperature", "mental status / GCS")
            }.forEach { missingVars.add(it) }
        }
        if (!WEIGHT_SUPPLIED_REGEX.containsMatchIn(cleanInput) &&
            WEIGHT_BASED_DOSE_REGEX.containsMatchIn(report.managementPhasesWithTimeTargets)
        ) {
            missingVars.add("patient weight (needed for weight-based dosing)")
            warnings.add("Weight-based dosing cited without supplied patient weight.")
        }
        if (!RENAL_SUPPLIED_REGEX.containsMatchIn(cleanInput) &&
            RENAL_ADJUSTED_HINT_REGEX.containsMatchIn(report.managementPhasesWithTimeTargets)
        ) {
            missingVars.add("baseline renal function / Cr / eGFR")
        }
        missingAssessment.missingVariables.filter { it == "pregnancy status" }.forEach {
            missingVars.add(it)
        }

        // Guard against fabricated CTAS/ESI/NEWS2/CURB-65/qSOFA/SOFA score when required vitals/labs are missing
        var adjustedSeverity = report.severityClassification
        val hasBlockedScore = missingAssessment.blockedFormalScores.isNotEmpty() ||
            (!VITALS_REGEX.containsMatchIn(cleanInput) && SEVERITY_SCORE_REGEX.containsMatchIn(report.severityClassification))
        if (hasBlockedScore &&
            !report.severityClassification.contains(INSUFFICIENT_SEVERITY_STATEMENT, ignoreCase = true)
        ) {
            val blockedLabel = missingAssessment.blockedFormalScores.joinToString(", ").ifBlank { "formal score" }
            warnings.add("Severity score ($blockedLabel) claimed despite missing required vitals/inputs in submitted case.")
            adjustedSeverity = "$INSUFFICIENT_SEVERITY_STATEMENT\n\nNeeded variables before formal scoring: ${missingVars.distinct().joinToString(", ").ifBlank { "complete vital signs and organ-dysfunction labs" }}.\n\n[Review note]: ${report.severityClassification}"
        }

        val caseCorrectness = ClinicalCorrectnessValidator.validateCaseAnalysis(
            caseInput = cleanInput,
            severityText = adjustedSeverity,
            managementText = report.managementPhasesWithTimeTargets,
            fullOutputText = report.copy(severityClassification = adjustedSeverity).toCopyableText(),
            provenance = report.evidenceProvenance,
            differentialText = report.differential
        )
        caseCorrectness.findings
            .filter { it.severity != ValidationSeverity.INFO && it.code != "MISSING_ESSENTIAL_VARIABLES" }
            .forEach { finding ->
                warnings.add("${finding.summaryLabel}: ${finding.detail}")
                if (finding.severity == ValidationSeverity.CRITICAL &&
                    finding.code in setOf(
                        "STABILITY_OVERCLAIMED_WITHOUT_VITALS",
                        "EMERGENCY_STABILIZATION_MISSING",
                        "NEGATIVE_TEST_EXCLUSION_OVERCLAIM",
                        "IMPLAUSIBLE_CLINICAL_FINDING"
                    )
                ) {
                    structuralErrors.add("${finding.summaryLabel}: ${finding.detail}")
                }
            }

        var status = report.ambiguityStatus
        val finalFallback = groundingFallbackUsed || report.isGroundingFallback
        if (finalFallback) {
            warnings.add("Search grounding was unavailable; guideline doses and recent protocol updates require verification.")
            if (status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                status = AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION
            }
        } else if (missingVars.isNotEmpty() && status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
            status = AmbiguityStatus.INSUFFICIENT_INFORMATION
        }

        val missingNote = report.missingVariablesNote.ifBlank {
            if (missingVars.isEmpty()) "" else "Missing from input: ${missingVars.distinct().joinToString(", ")}. Do not assume or fabricate these values."
        }

        val certaintySummary = report.clinicalCertaintySummary.ifBlank {
            when {
                "pending" in lowerInput || "rule out" in lowerInput ->
                    "Working diagnosis with pending confirmatory tests; avoid treating presumptive impressions as confirmed."
                else ->
                    "Separate confirmed findings from working and differential diagnoses."
            }
        }

        val validated = report.copy(
            severityClassification = adjustedSeverity,
            clinicalCertaintySummary = certaintySummary,
            missingVariablesNote = missingNote,
            ambiguityStatus = status,
            validationWarnings = (report.validationWarnings + warnings).distinct(),
            isGroundingFallback = finalFallback
        ).sanitized()

        return CaseValidationResult(
            validatedReport = validated,
            structuralErrors = structuralErrors,
            clinicalWarnings = validated.validationWarnings,
            requiresRepair = structuralErrors.isNotEmpty()
        )
    }

    private fun detectParallelClinicalOptions(drillCase: SocraticDrillCase): Set<String> {
        val result = linkedSetOf<String>()
        drillCase.options.forEach { opt ->
            val lower = opt.text.lowercase(Locale.US)
            val isDiagnostic = listOf("xpert", "genexpert", "mtb", "sputum", "culture", "ecg", "ct ", "ctpa", "ultrasound", "abg", "lactate", "chest x-ray").any { it in lower }
            val isInitialMgmt = listOf("start", "initiate", "empiric", "isolat", "oxygen", "crystalloid", "aspirin", "antibiotic", "rhze", "anti-tb", "heparin", "insulin", "oxytocin", "magnesium").any { it in lower }
            val isUnsafe = listOf("discharge", "reassure", "ignore", "no further", "wait 6 months", "outpatient routine").any { it in lower }
            if ((isDiagnostic || isInitialMgmt) && !isUnsafe) {
                result.add(opt.letter.trim().uppercase(Locale.US))
            }
        }
        return result
    }

    private data class ParallelConflict(
        val defensibleLetters: Set<String>,
        val parallelNote: String,
        val reason: String,
        val isAmbiguous: Boolean
    )

    private fun detectParallelInterventionsConflict(
        drillCase: SocraticDrillCase,
        leadIn: String,
        intent: QuestionIntent
    ): ParallelConflict? {
        val lowerLead = leadIn.lowercase(Locale.US)
        val isGenericNextStep = intent == QuestionIntent.NEXT_BEST_STEP &&
            !("diagnostic" in lowerLead || "test" in lowerLead || "confirm" in lowerLead ||
                "treatment" in lowerLead || "regimen" in lowerLead || "medication" in lowerLead ||
                "antibiotic" in lowerLead || "drug" in lowerLead)

        if (leadIn.isNotBlank() && !isGenericNextStep) {
            return null
        }

        val diagnosticOpts = mutableListOf<String>()
        val therapeuticOrControlOpts = mutableListOf<String>()

        drillCase.options.forEach { opt ->
            val lower = opt.text.lowercase(Locale.US)
            val letter = opt.letter.trim().uppercase(Locale.US)
            val isUnsafe = listOf(
                "discharge", "reassure", "observe without", "delay",
                "wait 4 weeks", "wait for", "before treatment", "outpatient"
            ).any { it in lower } || lower.startsWith("wait ")
            if (isUnsafe) return@forEach

            val isDx = listOf("xpert", "genexpert", "mtb", "molecular", "sputum", "afb", "culture", "ctpa", "ecg", "troponin", "lactate", "ultrasound", "biopsy").any { it in lower }
            val isTxOrCtrl = listOf("isolat", "airborne", "mask", "start", "initiate", "empiric", "rhze", "ripe", "anti-tb", "antibiotic", "heparin", "aspirin", "crystalloid", "fluid", "insulin", "oxytocin", "magnesium").any { it in lower }

            if (isDx && !isTxOrCtrl) diagnosticOpts.add(letter)
            if (isTxOrCtrl && !isDx) therapeuticOrControlOpts.add(letter)
        }

        if (diagnosticOpts.isNotEmpty() && therapeuticOrControlOpts.isNotEmpty()) {
            val allDefensible = (diagnosticOpts + therapeuticOrControlOpts).toSet()
            val parallelSummary = buildString {
                append("In clinical practice, infection control / stabilization, specimen collection & molecular/diagnostic confirmation (")
                append(diagnosticOpts.joinToString(", "))
                append("), and appropriate initial therapy (")
                append(therapeuticOrControlOpts.joinToString(", "))
                append(") proceed in parallel rather than as mutually exclusive alternatives.")
            }
            return ParallelConflict(
                defensibleLetters = allDefensible,
                parallelNote = parallelSummary,
                reason = if (leadIn.isBlank()) {
                    "Question lacks an explicit lead-in specifying diagnostic vs. therapeutic intent; both diagnostic confirmation (${diagnosticOpts.joinToString()}) and initial management/isolation (${therapeuticOrControlOpts.joinToString()}) are clinically valid."
                } else {
                    "Generic 'next step' wording allows multiple defensible parallel actions (${allDefensible.joinToString(", ")}) unless narrowed to a specific decision domain (diagnostic vs. immediate control vs. empiric regimen)."
                },
                isAmbiguous = true
            )
        }
        return null
    }
}
