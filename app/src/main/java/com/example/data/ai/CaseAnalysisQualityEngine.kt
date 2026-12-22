package com.example.data.ai

import com.example.data.model.CaseAnalysisReport
import java.util.Locale

/**
 * Step 8 Case Analysis clinical-reasoning quality, safety, and internal-consistency validator.
 *
 * Strictly additive to [ClinicalAmbiguityEngine] and [ClinicalCorrectnessValidator].
 * Reuses [ClinicalValidationFinding], [ValidationCategory], and [ValidationSeverity].
 * Does NOT fabricate missing patient data and does NOT guarantee clinical correctness.
 */
object CaseAnalysisQualityEngine {

    private val VITALS_PRESENT_REGEX = Regex(
        """(?i)\b(?:bp|blood\s+pressure)\s*(?:is|=|:)?\s*\d{2,3}\s*/\s*\d{2,3}|\b(?:hr|heart\s+rate|pulse)\s*(?:is|=|:)?\s*\d{2,3}|\b(?:rr|respiratory\s+rate)\s*(?:is|=|:)?\s*\d{1,3}|\b(?:spo2|sao2|o2\s*sat)\s*(?:is|=|:)?\s*\d{1,3}\s*%|\btemp(?:erature)?\s*(?:is|=|:)?\s*\d{2}(?:\.\d+)?\s*°?\s*[cf]\b"""
    )

    private val CONFIRMED_STABLE_OVERCLAIM_REGEX = Regex(
        """(?i)\b(?:patient\s+is\s+(?:confirmed\s+)?(?:hemodynamically\s+)?stable|confirmed\s+stable|clinically\s+stable\s+with\s+no\s+instability|definitely\s+stable)\b"""
    )

    private val NO_EVIDENCE_INSTABILITY_QUALIFIER_REGEX = Regex(
        """(?i)\b(?:no\s+evidence\s+of\s+instability\s+provided|cannot\s+confirm\s+stability|stability\s+cannot\s+be\s+confirmed|vitals?\s+(?:not\s+provided|missing|unavailable|needed)|assuming\s+vitals)\b"""
    )

    private val EMERGENCY_TRIGGER_REGEX = Regex(
        """(?i)\b(?:septic\s+shock|cardiogenic\s+shock|anaphylactic\s+shock|tension\s+pneumothorax|status\s+epilepticus|active\s+massive\s+hemorrhage|cardiac\s+arrest|stridor\s+and\s+hypotension|bp\s*[5-8]\d\s*/\s*\d{2,3}|spo2\s*[5-8]\d\s*%|unresponsive|glasgow\s+coma\s+scale\s*[3-8]|gcs\s*(?:of\s*|=|:)?\s*[3-8])\b"""
    )

    private val STABILIZATION_ACTION_REGEX = Regex(
        """(?i)\b(?:stabiliz|airway|intubat|oxygen|supplemental\s+o2|iv\s+access|resuscitat|crystalloid|fluid\s+bolus|vasopressor|norepinephrine|epinephrine|needle\s+decompression|transfus|hemostas|emergency\s+intervention|immediate\s+abc|abcde)\b"""
    )

    private val ABSENT_TO_CONFIRMED_NEGATIVE_REGEX = Regex(
        """(?i)\b(?:patient\s+denies\s+|confirmed\s+(?:no|absent|negative)\s+|ruled\s+out\s+by\s+history\s+alone)\b"""
    )

    private val SCREENING_EXCLUSION_OVERCLAIM_REGEX = Regex(
        """(?i)\b(?:negative\s+(?:afb\s+smear|sputum\s+smear|chest\s+x-?ray|cxr|single\s+troponin|initial\s+troponin|rapid\s+antigen|urine\s+dipstick)|normal\s+(?:chest\s+x-?ray|cxr|initial\s+ecg|white\s+blood\s+cell|wbc))\s+(?:definitively\s+|completely\s+|reliably\s+)?(?:rules?\s+out|excludes?|eliminates?)\b"""
    )

    private val DEFINITIVE_SINGLE_FINDING_CERTAINTY_REGEX = Regex(
        """(?i)\b(?:confirms?\s+the\s+diagnosis\s+of|definitive(?:ly)?\s+diagnosed\s+solely|certainly\s+confirmed\s+by\s+(?:fever|cough|leukocytosis|afb\s+smear|negative\s+test|elevated\s+crp|elevated\s+esr))\b"""
    )

    private val RANKING_OR_PRIORITY_MARKER_REGEX = Regex(
        """(?i)(?:^\s*\d+[\).]|most\s+likely|must[- ]not[- ]miss|dangerous|critical|alternative|mimic|supporting|against|refut|probable|possible|unlikely|cannot\s+(?:currently\s+)?be\s+excluded|discriminat)"""
    )

    private val DIFFERENTIAL_LIST_ITEM_REGEX = Regex(
        """(?m)^\s*(?:[-*•]|\d+[\).])\s+\S+"""
    )

    private val EMPIRIC_MENTION_REGEX = Regex(
        """(?i)\b(?:empiric|initial\s+(?:therapy|treatment|regimen)|first[- ]line|while\s+awaiting|pending\s+(?:culture|results|confirmation))\b"""
    )

    private val DEFINITIVE_MENTION_REGEX = Regex(
        """(?i)\b(?:definitive|targeted|tailored|directed|culture[- ]guided|susceptibility[- ]guided|once\s+confirmed)\b"""
    )

    private val MONITORING_ESCALATION_REGEX = Regex(
        """(?i)\b(?:monitor|reassess|repeat|serial|escalat|icu|critical\s+care|specialist|consult|transfer|deteriorat|admission)\b"""
    )

    private val UNCERTAINTY_OR_UNVERIFIED_CAVEAT_REGEX = Regex(
        """(?i)\b(?:\[check\]|\[contested\]|verify|not\s+verified|weight[- ]based|renal[- ]adjust|egfr|creatinine|pregnancy|allergy|contraindicat)\b"""
    )

    private val PREGNANCY_POSITIVE_REGEX = Regex("""(?i)\b(?:pregnant|gravida|g\d+p\d+|weeks?\s+gestation|trimester|intrauterine\s+pregnancy)\b""")
    private val MALE_PATIENT_REGEX = Regex("""(?i)\b(?:male\b|\bman\b|\bboy\b|\bgentleman\b)""")
    private val AFEBRILE_REGEX = Regex("""(?i)\bafebrile\b""")
    private val TEMP_C_REGEX = Regex("""(?i)\btemp(?:erature)?\s*(?:is|=|:)?\s*(\d{2}(?:\.\d+)?)\s*°?\s*c\b""")
    private val NORMOTENSIVE_REGEX = Regex("""(?i)\bnormotensive\b""")
    private val BP_REGEX = Regex("""(?i)\b(?:bp|blood\s+pressure)\s*(?:is|=|:)?\s*(\d{2,3})\s*/\s*(\d{2,3})""")

    private val HIGH_RISK_MEDICATION_DOSE_REGEX = Regex(
        """(?i)\b(?:vancomycin|gentamicin|amikacin|enoxaparin|heparin|warfarin|insulin|digoxin|lithium|amiodarone|morphine|fentanyl|norepinephrine|epinephrine|cisplatin|methotrexate|phenytoin)\s+\d+(?:\.\d+)?\s*(?:mg|mcg|ug|units?|iu|ml)\b"""
    )

    fun detectStabilityOverclaim(caseInput: String, reportText: String): List<ClinicalValidationFinding> {
        val hasVitalsInInput = VITALS_PRESENT_REGEX.containsMatchIn(caseInput)
        if (hasVitalsInInput) return emptyList()
        val claimsStable = CONFIRMED_STABLE_OVERCLAIM_REGEX.containsMatchIn(reportText)
        val hasExplicitConfirmedStable = Regex("""(?i)\b(?:confirmed\s+stable|definitely\s+stable|clinically\s+stable\s+with\s+no\s+instability)\b""")
            .containsMatchIn(reportText)
        val properlyQualified = NO_EVIDENCE_INSTABILITY_QUALIFIER_REGEX.containsMatchIn(reportText)
        return if (claimsStable && (hasExplicitConfirmedStable || !properlyQualified)) {
            listOf(
                ClinicalValidationFinding(
                    category = ValidationCategory.SEVERITY,
                    severity = ValidationSeverity.CRITICAL,
                    code = "STABILITY_OVERCLAIMED_WITHOUT_VITALS",
                    summaryLabel = "Stability overclaim",
                    detail = "Analysis labels the patient as stable even though vital signs were not provided. Distinguish 'no evidence of instability provided' from 'confirmed stable'."
                )
            )
        } else {
            emptyList()
        }
    }

    fun detectEmergencyStabilizationGap(caseInput: String, triageAndMgmtText: String): List<ClinicalValidationFinding> {
        if (!EMERGENCY_TRIGGER_REGEX.containsMatchIn(caseInput)) return emptyList()
        return if (!STABILIZATION_ACTION_REGEX.containsMatchIn(triageAndMgmtText)) {
            listOf(
                ClinicalValidationFinding(
                    category = ValidationCategory.MEDICATION,
                    severity = ValidationSeverity.CRITICAL,
                    code = "EMERGENCY_STABILIZATION_MISSING",
                    summaryLabel = "Immediate stabilization missing",
                    detail = "Case input contains emergency/instability features, yet triage/management text does not explicitly address immediate stabilization (ABCDE, airway/oxygen, circulation, resuscitation, or emergency intervention)."
                )
            )
        } else {
            emptyList()
        }
    }

    fun detectDifferentialQuality(differentialText: String): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val clean = differentialText.trim()
        if (clean.isBlank()) return findings

        val listItems = DIFFERENTIAL_LIST_ITEM_REGEX.findAll(clean).toList()
        val commaParts = if (listItems.isEmpty()) {
            clean.split(Regex("[,;\n]")).map { it.trim() }.filter { it.length >= 3 }
        } else {
            emptyList()
        }
        val itemCount = maxOf(listItems.size, commaParts.size)
        val hasRankingSignals = RANKING_OR_PRIORITY_MARKER_REGEX.findAll(clean).count() >= 2

        if (itemCount >= 8 && !hasRankingSignals) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.DIAGNOSIS_PROPORTIONALITY,
                    severity = ValidationSeverity.WARNING,
                    code = "DIFFERENTIAL_UNRANKED_EXCESSIVE",
                    summaryLabel = "Differential needs prioritization",
                    detail = "Differential lists ~$itemCount items without clear prioritization (most likely, important alternatives, dangerous must-not-miss diagnoses, supporting/refuting clues)."
                )
            )
        } else if (itemCount >= 3 && !hasRankingSignals) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.DIAGNOSIS_PROPORTIONALITY,
                    severity = ValidationSeverity.WARNING,
                    code = "DIFFERENTIAL_MISSING_RATIONALE",
                    summaryLabel = "Differential rationale incomplete",
                    detail = "Differential entries should explain supporting vs. refuting clues, certainty level, and discriminating features."
                )
            )
        }
        return findings
    }

    fun detectInvestigationExclusionOverclaims(investigationsText: String, fullOutputText: String): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val combined = "$investigationsText\n$fullOutputText"
        SCREENING_EXCLUSION_OVERCLAIM_REGEX.find(combined)?.let { match ->
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.DIAGNOSIS_PROPORTIONALITY,
                    severity = ValidationSeverity.CRITICAL,
                    code = "NEGATIVE_TEST_EXCLUSION_OVERCLAIM",
                    summaryLabel = "Overstated negative-test exclusion",
                    detail = "Output states \"${match.value.trim()}\"; a low-sensitivity or single initial test cannot definitively exclude disease without matching pretest probability and confirmatory testing."
                )
            )
        }
        DEFINITIVE_SINGLE_FINDING_CERTAINTY_REGEX.find(combined)?.let { match ->
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.DIAGNOSIS_PROPORTIONALITY,
                    severity = ValidationSeverity.WARNING,
                    code = "SINGLE_FINDING_CERTAINTY_OVERCLAIM",
                    summaryLabel = "Diagnostic certainty review",
                    detail = "Output implies definitive diagnosis from a nonspecific or isolated finding (\"${match.value.trim()}\")."
                )
            )
        }
        return findings
    }

    fun detectContradictions(caseInput: String, reportText: String): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val combinedInput = caseInput.trim()

        if (MALE_PATIENT_REGEX.containsMatchIn(combinedInput) && PREGNANCY_POSITIVE_REGEX.containsMatchIn(combinedInput)) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.PLAUSIBILITY,
                    severity = ValidationSeverity.WARNING,
                    code = "CASE_CONTRADICTION_SEX_PREGNANCY",
                    summaryLabel = "Contradictory case input",
                    detail = "Input references both male sex and pregnancy; clarify patient sex/pregnancy status before applying sex- or pregnancy-specific guidance."
                )
            )
        }
        if (AFEBRILE_REGEX.containsMatchIn(combinedInput)) {
            val highTemp = TEMP_C_REGEX.findAll(combinedInput).mapNotNull { it.groupValues[1].toDoubleOrNull() }.firstOrNull { it >= 38.0 }
            if (highTemp != null) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.PLAUSIBILITY,
                        severity = ValidationSeverity.WARNING,
                        code = "CASE_CONTRADICTION_FEVER",
                        summaryLabel = "Contradictory case input",
                        detail = "Input states 'afebrile' alongside Temp $highTemp °C; verify current temperature and source timing."
                    )
                )
            }
        }
        if (NORMOTENSIVE_REGEX.containsMatchIn(combinedInput)) {
            val lowSys = BP_REGEX.findAll(combinedInput).mapNotNull { it.groupValues[1].toIntOrNull() }.firstOrNull { it < 90 }
            if (lowSys != null) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.PLAUSIBILITY,
                        severity = ValidationSeverity.WARNING,
                        code = "CASE_CONTRADICTION_BP",
                        summaryLabel = "Contradictory case input",
                        detail = "Input states 'normotensive' alongside systolic BP $lowSys mmHg; clarify hemodynamic trend immediately."
                    )
                )
            }
        }
        // Absent documentation converted into confirmed negative statement
        if (ABSENT_TO_CONFIRMED_NEGATIVE_REGEX.containsMatchIn(reportText) &&
            !Regex("""(?i)\b(?:denies|no\s+history\s+of|negative\s+for|absent)\b""").containsMatchIn(combinedInput)
        ) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.MISSING_VARIABLES,
                    severity = ValidationSeverity.WARNING,
                    code = "ABSENT_DATA_AS_NEGATIVE_FINDING",
                    summaryLabel = "Absent data caveat",
                    detail = "Output describes a finding as denied or confirmed absent although no explicit negative history was supplied in the case input. Confirm directly with the patient."
                )
            )
        }
        return findings
    }

    fun detectManagementAndSafetyGaps(
        caseInput: String,
        managementText: String,
        monitoringText: String
    ): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val combinedMgmt = "$managementText\n$monitoringText"
        val hasHighRiskDose = HIGH_RISK_MEDICATION_DOSE_REGEX.containsMatchIn(combinedMgmt)
        val hasSafetyCaveat = UNCERTAINTY_OR_UNVERIFIED_CAVEAT_REGEX.containsMatchIn(combinedMgmt)
        if (hasHighRiskDose && !hasSafetyCaveat) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.MEDICATION,
                    severity = ValidationSeverity.WARNING,
                    code = "HIGH_RISK_DOSE_UNQUALIFIED",
                    summaryLabel = "Medication safety verification",
                    detail = "High-risk medication dose appears without explicit [CHECK]/verification or patient-factor qualifiers (weight, renal/hepatic function, allergy, pregnancy, contraindications)."
                )
            )
        }
        if (EMPIRIC_MENTION_REGEX.containsMatchIn(managementText) &&
            !DEFINITIVE_MENTION_REGEX.containsMatchIn(managementText)
        ) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.MEDICATION,
                    severity = ValidationSeverity.INFO,
                    code = "EMPIRIC_VS_DEFINITIVE_NOTE",
                    summaryLabel = "Management staging",
                    detail = "Management discusses empiric/initial therapy; specify how therapy transitions to definitive/targeted treatment once confirmatory results return."
                )
            )
        }
        if (EMERGENCY_TRIGGER_REGEX.containsMatchIn(caseInput) &&
            !MONITORING_ESCALATION_REGEX.containsMatchIn(combinedMgmt)
        ) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.SEVERITY,
                    severity = ValidationSeverity.WARNING,
                    code = "MISSING_MONITORING_ESCALATION",
                    summaryLabel = "Monitoring & escalation",
                    detail = "High-acuity case should specify serial monitoring targets and escalation/referral/critical-care criteria."
                )
            )
        }
        return findings
    }

    fun auditCaseAnalysis(
        caseInput: String,
        report: CaseAnalysisReport
    ): List<ClinicalValidationFinding> = buildList {
        val fullText = report.toCopyableText()
        addAll(detectStabilityOverclaim(caseInput, "${report.triageAndRedFlags}\n${report.severityClassification}\n${report.examinationWithVitals}"))
        addAll(detectEmergencyStabilizationGap(caseInput, "${report.triageAndRedFlags}\n${report.managementPhasesWithTimeTargets}"))
        addAll(detectDifferentialQuality(report.differential))
        addAll(detectInvestigationExclusionOverclaims(report.investigationsInTiers, fullText))
        addAll(detectContradictions(caseInput, fullText))
        addAll(
            detectManagementAndSafetyGaps(
                caseInput = caseInput,
                managementText = report.managementPhasesWithTimeTargets,
                monitoringText = report.monitoringAndEscalation
            )
        )
        addAll(QuestionQualityEngine.detectImplausibleFindings(caseInput))
    }.distinctBy { "${it.code}:${it.detail}" }

    fun auditCaseAnalysisText(
        caseInput: String,
        severityText: String,
        managementText: String,
        fullOutputText: String
    ): List<ClinicalValidationFinding> = buildList {
        addAll(detectStabilityOverclaim(caseInput, "$severityText\n$fullOutputText"))
        addAll(detectEmergencyStabilizationGap(caseInput, "$managementText\n$fullOutputText"))
        addAll(detectInvestigationExclusionOverclaims(fullOutputText, fullOutputText))
        addAll(detectContradictions(caseInput, fullOutputText))
        addAll(detectManagementAndSafetyGaps(caseInput, managementText, fullOutputText))
        addAll(QuestionQualityEngine.detectImplausibleFindings(caseInput))
    }.distinctBy { "${it.code}:${it.detail}" }
}
