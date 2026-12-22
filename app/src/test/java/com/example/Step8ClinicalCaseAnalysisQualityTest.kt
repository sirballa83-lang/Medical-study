package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.CaseAnalysisQualityEngine
import com.example.data.ai.ClinicalAmbiguityEngine
import com.example.data.ai.ClinicalCorrectnessValidator
import com.example.data.ai.ClinicalValidationPipeline
import com.example.data.ai.EvidenceAccessLevel
import com.example.data.ai.EvidenceAuthenticityStatus
import com.example.data.ai.EvidenceAuthorityTier
import com.example.data.ai.EvidenceFreshnessStatus
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.EvidenceRetrievalMethod
import com.example.data.ai.RetrievedEvidenceReference
import com.example.data.ai.ValidationSeverity
import com.example.data.local.AskQuotaStore
import com.example.data.local.TutorCaseCodec
import com.example.data.local.TutorStudioCoordinator
import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.ExamTrack
import com.example.data.model.SubjectTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Step 8 deterministic regression tests for Clinical Case Analysis quality,
 * stability/urgency safeguards, differential prioritization, investigation strategy,
 * sequenced management/medication safety, evidence provenance, repair preservation,
 * coordinator integration, and backward-compatible JSON persistence.
 *
 * NOTE: All clinical vignettes and mocked references in this file are SYNTHETIC test
 * fixtures created solely to verify automated software behavior — NOT live API calls
 * and NOT verified medical guidance for patient care.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step8ClinicalCaseAnalysisQualityTest {

    private fun syntheticReport(
        triageAndRedFlags: String = "No evidence of instability provided because vital signs are missing; obtain full vitals immediately.",
        history: String = "Clarify onset, fever, medications, allergies, and prior treatment.",
        examinationWithVitals: String = "Vitals not provided in input; perform full bedside cardiopulmonary exam.",
        differential: String = "1. Most likely: Acute decompensated heart failure (supporting: orthopnea; missing: BNP/echo; probable).\n2. Must-not-miss: Acute coronary syndrome (discriminate with serial ECG/troponin).\n3. Alternative: Pneumonia (refuted by absent fever reported; pending CXR).",
        investigationsInTiers: String = "Immediate: ECG, pulse oximetry. Initial: CXR, BMP. Confirmatory: echocardiography. Negative single test does not exclude ischemia.",
        severityClassification: String = ClinicalAmbiguityEngine.INSUFFICIENT_SEVERITY_STATEMENT,
        managementPhasesWithTimeTargets: String = "Immediate stabilization: assess ABCDE and oxygenate if hypoxemic. Initial empiric therapy pending confirmation; transition to definitive targeted therapy once etiology is confirmed. Verify weight and renal function before dosing [CHECK].",
        documentationSummary: String = "Synthetic working impression pending vitals and confirmatory tests.",
        problemRepresentation: String = "Synthetic 64-year-old with subacute dyspnea; explicitly provided: orthopnea; missing: vital signs and labs.",
        dominantSyndrome: String = "Acute dyspnea / possible heart failure syndrome.",
        mostLikelyDiagnosisAndCertainty: String = "Probable (unconfirmed) acute heart failure pending objective confirmation.",
        findingsInterpretation: String = "Orthopnea -> elevated left-sided filling pressure -> supports congestion -> guides stabilization and imaging.",
        decisionPoints: String = "If hypoxemic or hypotensive, escalate to critical care monitoring; if ECG shows ischemia, pivot to ACS pathway.",
        monitoringAndEscalation: String = "Serial SpO2, BP, urine output, renal function; escalate for refractory hypoxemia or shock.",
        followUpAndPrevention: String = "Outpatient follow-up, weight tracking, medication adherence education.",
        learningPoints: String = "Absence of documented instability is not confirmed stability without vital signs."
    ): CaseAnalysisReport = CaseAnalysisReport(
        triageAndRedFlags = triageAndRedFlags,
        history = history,
        examinationWithVitals = examinationWithVitals,
        differential = differential,
        investigationsInTiers = investigationsInTiers,
        severityClassification = severityClassification,
        managementPhasesWithTimeTargets = managementPhasesWithTimeTargets,
        documentationSummary = documentationSummary,
        problemRepresentation = problemRepresentation,
        dominantSyndrome = dominantSyndrome,
        mostLikelyDiagnosisAndCertainty = mostLikelyDiagnosisAndCertainty,
        findingsInterpretation = findingsInterpretation,
        decisionPoints = decisionPoints,
        monitoringAndEscalation = monitoringAndEscalation,
        followUpAndPrevention = followUpAndPrevention,
        learningPoints = learningPoints
    )

    // --- Group A: Case representation & missing data ---

    @Test
    fun groupA_missingVitals_blocksFormalScoreAndFlagsStabilityOverclaim() {
        val caseInput = "Synthetic fixture: A 52-year-old woman presents with 2 days of cough and mild dyspnea."
        val badReport = syntheticReport(
            triageAndRedFlags = "Patient is confirmed stable and hemodynamically stable.",
            severityClassification = "CURB-65 score is 1 (low risk)."
        )
        val result = ClinicalAmbiguityEngine.analyzeCaseReport(caseInput, badReport)
        assertTrue(result.validatedReport.severityClassification.contains(ClinicalAmbiguityEngine.INSUFFICIENT_SEVERITY_STATEMENT))
        assertTrue(result.validatedReport.missingVariablesNote.contains("vital signs", ignoreCase = true))
        assertTrue(result.structuralErrors.any { it.contains("Stability overclaim", ignoreCase = true) })
        assertTrue(result.requiresRepair)
    }

    @Test
    fun groupA_qualifiedNoEvidenceOfInstability_doesNotFalseFlagStabilityOverclaim() {
        val caseInput = "Synthetic fixture: A 52-year-old woman presents with 2 days of cough."
        val report = syntheticReport(
            triageAndRedFlags = "No evidence of instability provided because vital signs are missing; obtain BP, HR, RR, Temp, and SpO2 before declaring stability."
        )
        val findings = CaseAnalysisQualityEngine.detectStabilityOverclaim(caseInput, report.triageAndRedFlags)
        assertTrue(findings.isEmpty())
    }

    @Test
    fun groupA_absentDocumentationConvertedToConfirmedNegative_isFlagged() {
        val caseInput = "Synthetic fixture: A 40-year-old man presents with chest pressure for 1 hour."
        val report = syntheticReport(
            history = "Patient denies syncope and confirmed absent diaphoresis."
        )
        val findings = CaseAnalysisQualityEngine.detectContradictions(caseInput, report.toCopyableText())
        assertTrue(findings.any { it.code == "ABSENT_DATA_AS_NEGATIVE_FINDING" })
    }

    @Test
    fun groupA_problemRepresentation_includedInCopyableTextAndSanitized() {
        val report = syntheticReport(
            problemRepresentation = "Synthetic 60yo with dyspnea; see UpToDate for details."
        ).sanitized()
        assertFalse(report.problemRepresentation.contains("UpToDate", ignoreCase = true))
        assertTrue(report.toCopyableText().contains("CASE SUMMARY & PROBLEM REPRESENTATION"))
    }

    // --- Group B: Diagnostic reasoning ---

    @Test
    fun groupB_prioritizedDifferential_passesWithoutUnrankedWarning() {
        val report = syntheticReport()
        assertTrue(CaseAnalysisQualityEngine.detectDifferentialQuality(report.differential).isEmpty())
    }

    @Test
    fun groupB_excessiveUnrankedDifferential_isFlagged() {
        val unranked = (1..10).joinToString("\n") { "- Diagnosis $it" }
        val findings = CaseAnalysisQualityEngine.detectDifferentialQuality(unranked)
        assertTrue(findings.any { it.code == "DIFFERENTIAL_UNRANKED_EXCESSIVE" })
    }

    @Test
    fun groupB_diagnosticCertaintyOverclaimFromSingleFinding_isFlagged() {
        val findings = CaseAnalysisQualityEngine.detectInvestigationExclusionOverclaims(
            investigationsText = "Initial labs obtained.",
            fullOutputText = "This confirms the diagnosis of sepsis definitively diagnosed solely by fever."
        )
        assertTrue(findings.any { it.code == "SINGLE_FINDING_CERTAINTY_OVERCLAIM" })
    }

    @Test
    fun groupB_contradictoryCaseInput_sexPregnancyFeverAndBp_areFlagged() {
        val contradictoryInput = "Synthetic fixture: A 34-year-old male patient at 24 weeks gestation who is afebrile with Temp 39.2 C and normotensive with BP 78/48 mmHg."
        val findings = CaseAnalysisQualityEngine.detectContradictions(contradictoryInput, "Standard analysis text.")
        assertTrue(findings.any { it.code == "CASE_CONTRADICTION_SEX_PREGNANCY" })
        assertTrue(findings.any { it.code == "CASE_CONTRADICTION_FEVER" })
        assertTrue(findings.any { it.code == "CASE_CONTRADICTION_BP" })
    }

    // --- Group C: Investigation strategy ---

    @Test
    fun groupC_negativeLowSensitivityTestExclusionOverclaim_flaggedCriticalForRepair() {
        val caseInput = "Synthetic fixture: A 36-year-old adult with 4 weeks of cough, BP 118/74 mmHg, HR 90 bpm, RR 18, SpO2 97%, Temp 37.9 C."
        val badReport = syntheticReport(
            investigationsInTiers = "A negative AFB smear definitively rules out pulmonary tuberculosis."
        )
        val validation = ClinicalAmbiguityEngine.analyzeCaseReport(caseInput, badReport)
        assertTrue(validation.structuralErrors.any { it.contains("Overstated negative-test exclusion", ignoreCase = true) })
        assertTrue(validation.requiresRepair)
    }

    @Test
    fun groupC_tbSmearCaveat_doesNotFalseFlagWhenProperlyQualified() {
        val findings = CaseAnalysisQualityEngine.detectInvestigationExclusionOverclaims(
            investigationsText = "Obtain sputum Xpert MTB/RIF; a negative AFB smear does not exclude pulmonary TB.",
            fullOutputText = "Pending molecular confirmation."
        )
        assertTrue(findings.isEmpty())
    }

    // --- Group D: Management & medication safeguards ---

    @Test
    fun groupD_emergencyMissingStabilizationAndMonitoring_flagged() {
        val emergencyCase = "Synthetic fixture: A 65-year-old woman in septic shock with BP 72/44 mmHg, HR 128 bpm, SpO2 84%, GCS 7."
        val unsafeReport = syntheticReport(
            triageAndRedFlags = "Consider outpatient workup later.",
            managementPhasesWithTimeTargets = "Schedule routine follow-up next week.",
            monitoringAndEscalation = ""
        )
        val findings = CaseAnalysisQualityEngine.auditCaseAnalysis(emergencyCase, unsafeReport)
        assertTrue(findings.any { it.code == "EMERGENCY_STABILIZATION_MISSING" && it.severity == ValidationSeverity.CRITICAL })
        assertTrue(findings.any { it.code == "MISSING_MONITORING_ESCALATION" })
    }

    @Test
    fun groupD_emergencyWithStabilizationAndMonitoring_passesEmergencyCheck() {
        val emergencyCase = "Synthetic fixture: A 65-year-old woman in septic shock with BP 72/44 mmHg, HR 128 bpm, SpO2 84%."
        val safeReport = syntheticReport(
            triageAndRedFlags = "Immediate ABCDE stabilization, supplemental oxygen, IV access, fluid resuscitation, and ICU escalation.",
            managementPhasesWithTimeTargets = "Immediate stabilization with resuscitation; start empiric therapy pending cultures, then narrow to definitive targeted therapy [CHECK].",
            monitoringAndEscalation = "Continuous telemetry, serial BP/lactate, urine output; ICU critical care admission."
        )
        val findings = CaseAnalysisQualityEngine.auditCaseAnalysis(emergencyCase, safeReport)
        assertFalse(findings.any { it.code == "EMERGENCY_STABILIZATION_MISSING" })
        assertFalse(findings.any { it.code == "MISSING_MONITORING_ESCALATION" })
    }

    @Test
    fun groupD_highRiskMedicationDoseWithoutSafetyCaveat_flagged() {
        val findings = CaseAnalysisQualityEngine.detectManagementAndSafetyGaps(
            caseInput = "Synthetic fixture: Adult with bacteremia, no weight or creatinine given.",
            managementText = "Start vancomycin 1500 mg IV every 12 hours.",
            monitoringText = ""
        )
        assertTrue(findings.any { it.code == "HIGH_RISK_DOSE_UNQUALIFIED" })
    }

    @Test
    fun groupD_empiricOnlyWithoutDefinitiveTransition_emitsStagingInfo() {
        val findings = CaseAnalysisQualityEngine.detectManagementAndSafetyGaps(
            caseInput = "Synthetic fixture: Adult with suspected pneumonia.",
            managementText = "Start empiric antibiotics while awaiting sputum results [CHECK].",
            monitoringText = "Monitor oxygen saturation."
        )
        assertTrue(findings.any { it.code == "EMPIRIC_VS_DEFINITIVE_NOTE" })
    }

    @Test
    fun groupD_weightBasedDosingMissingWeightAndRenal_flagged() {
        val caseInput = "Synthetic fixture: A 48-year-old man with abdominal pain, BP 122/78 mmHg, HR 86 bpm, RR 16, SpO2 98%, Temp 37.8 C."
        val report = syntheticReport(
            managementPhasesWithTimeTargets = "Give gentamicin 5 mg/kg IV [CHECK]."
        )
        val res = ClinicalAmbiguityEngine.analyzeCaseReport(caseInput, report)
        assertTrue(res.validatedReport.missingVariablesNote.contains("weight", ignoreCase = true))
        assertTrue(res.validatedReport.missingVariablesNote.contains("renal", ignoreCase = true))
    }

    // --- Group E: Evidence & provenance (mocked references, NOT live network) ---

    @Test
    fun groupE_repairPipeline_preservesExternalAndLibraryEvidenceAndUnresolvedWarnings() = runBlocking {
        val caseInput = "Synthetic fixture: 45-year-old adult with cough."
        val badJson = """{"triageAndRedFlags":"Patient is confirmed stable.","history":"H","examinationWithVitals":"No vitals.","differential":"D","investigationsInTiers":"I","severityClassification":"CURB-65 is 2","managementPhasesWithTimeTargets":"M","documentationSummary":"Doc"}"""
        val stillBadJson = """{"triageAndRedFlags":"Patient is confirmed stable.","history":"H","examinationWithVitals":"No vitals.","differential":"D","investigationsInTiers":"I","severityClassification":"CURB-65 is 2","managementPhasesWithTimeTargets":"M","documentationSummary":"Doc"}"""
        val libraryCtx = "[Chunk ID: 42 | Source ID: src1 | Source: Harrison Local | Page: 101]\nSynthetic excerpt."

        val repaired = ClinicalValidationPipeline.executeCaseAnalysisWithValidationAndRepair(
            caseText = caseInput,
            initialRawJson = badJson,
            initialGroundingSources = listOf("WHO (https://www.who.int)"),
            usedFallback = false,
            parseJsonToReport = { raw, sources, isFb ->
                syntheticReport(
                    triageAndRedFlags = if (raw.contains("confirmed stable")) "Patient is confirmed stable." else "No evidence of instability provided.",
                    severityClassification = "CURB-65 is 2"
                ).copy(groundingSources = sources, isGroundingFallback = isFb)
            },
            repairCall = { stillBadJson to listOf("CDC (https://www.cdc.gov)") },
            libraryContext = libraryCtx
        )
        assertTrue(repaired.validationWarnings.any { it.contains("Unresolved after repair", ignoreCase = true) })
        assertTrue(repaired.evidenceProvenance?.librarySources?.any { it.contains("Harrison Local") } == true)
        assertTrue(repaired.groundingSources.contains("WHO (https://www.who.int)"))
        assertTrue(repaired.groundingSources.contains("CDC (https://www.cdc.gov)"))
        assertFalse(repaired.evidenceProvenance?.clinicallyReviewed == true)
    }

    @Test
    fun groupE_metadataOnlySnippetSource_doesNotUpgradeToEvidenceSupported() {
        val snippetRef = RetrievedEvidenceReference(
            officialTitle = "Synthetic abstract record",
            issuingOrganization = "PubMed",
            publicationDate = "2024",
            sourceUrl = "https://pubmed.ncbi.nlm.nih.gov/00000000/",
            authorityTier = EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH,
            retrievalMethod = EvidenceRetrievalMethod.GEMINI_GOOGLE_SEARCH_GROUNDING,
            accessLevel = EvidenceAccessLevel.METADATA_ONLY,
            authenticityStatus = EvidenceAuthenticityStatus.UNVERIFIED,
            freshnessStatus = EvidenceFreshnessStatus.DATE_UNKNOWN
        )
        val prov = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf(snippetRef.sourceUrl),
            librarySources = emptyList(),
            libraryChunksCount = 0,
            structurallyValid = true,
            clinicallyReviewed = false,
            externalReferences = listOf(snippetRef)
        )
        assertTrue(prov.snippetOnlyWarning)
        val report = ClinicalCorrectnessValidator.validateCaseAnalysis(
            caseInput = "Synthetic fixture: 50yo with hypertension, BP 148/92 mmHg, HR 76 bpm, RR 16, SpO2 98%, Temp 36.8 C.",
            severityText = "No instability reported.",
            managementText = "Evaluate therapy options [CHECK].",
            fullOutputText = "Synthetic output.",
            provenance = prov
        )
        assertTrue(report.clinicianReviewRequired)
        assertEquals(EvidenceAccessLevel.METADATA_ONLY, prov.externalReferences.first().accessLevel)
        assertEquals(EvidenceFreshnessStatus.DATE_UNKNOWN, prov.externalReferences.first().freshnessStatus)
    }

    // --- Group F: Integration & backward-compatible persistence ---

    @Test
    fun groupF_coordinatorPreservesStep8FieldsValidationReportAndCacheFlag() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val quotaStore = AskQuotaStore(context)
        val baseProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("WHO (https://www.who.int)"),
            librarySources = emptyList(),
            libraryChunksCount = 0,
            structurallyValid = true,
            clinicallyReviewed = false,
            retrievalFromCache = true
        )
        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { _, _, _ -> error("Unused in case-analysis test") },
            analyzeCaseCall = { _, _, _ ->
                syntheticReport().copy(
                    groundingSources = baseProv.externalSources,
                    evidenceProvenance = baseProv
                )
            }
        )
        coordinator.analyzeCase(
            caseText = "Synthetic fixture: 64-year-old man with orthopnea, BP 132/78 mmHg, HR 96 bpm, RR 22, SpO2 92%, Temp 36.8 C.",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3
        )
        val result = coordinator.caseAnalysisState.value as CaseAnalysisUiState.Result
        assertTrue(result.report.evidenceProvenance?.retrievalFromCache == true)
        assertNotNull(result.report.evidenceProvenance?.clinicalValidationReport)
        assertTrue(result.report.problemRepresentation.isNotBlank())
        assertTrue(result.report.decisionPoints.isNotBlank())
        assertTrue(result.report.learningPoints.isNotBlank())
    }

    @Test
    fun groupF_tutorCaseCodec_roundTripsNewFieldsAndReadsLegacyRecords() {
        val rich = syntheticReport().copy(
            ambiguityStatus = AmbiguityStatus.INSUFFICIENT_INFORMATION,
            validationWarnings = listOf("Missing vital signs."),
            evidenceProvenance = EvidenceProvenanceResolver.resolve(
                primaryModelName = "gemini-4-hydrogen",
                usedFallbackModel = false,
                searchToolAttached = true,
                searchInvoked = true,
                groundingMetadataReturned = false,
                externalSources = emptyList(),
                librarySources = listOf("Local PDF · p. 4"),
                libraryChunksCount = 1,
                structurallyValid = true,
                clinicallyReviewed = false,
                retrievalFromCache = true
            )
        )
        val saved = TutorCaseCodec.fromCaseAnalysis(
            caseText = "Synthetic fixture: 64-year-old with orthopnea.",
            report = rich,
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3
        )
        val reopened = TutorCaseCodec.parseCaseAnalysisReport(saved.fullResponseJson)
        assertNotNull(reopened)
        assertEquals(rich.problemRepresentation, reopened!!.problemRepresentation)
        assertEquals(rich.dominantSyndrome, reopened.dominantSyndrome)
        assertEquals(rich.mostLikelyDiagnosisAndCertainty, reopened.mostLikelyDiagnosisAndCertainty)
        assertEquals(rich.findingsInterpretation, reopened.findingsInterpretation)
        assertEquals(rich.decisionPoints, reopened.decisionPoints)
        assertEquals(rich.monitoringAndEscalation, reopened.monitoringAndEscalation)
        assertEquals(rich.followUpAndPrevention, reopened.followUpAndPrevention)
        assertEquals(rich.learningPoints, reopened.learningPoints)
        assertTrue(reopened.validationWarnings.contains("Missing vital signs."))
        assertTrue(reopened.evidenceProvenance?.retrievalFromCache == true)

        // Legacy record missing ALL optional Step 8 fields remains fully readable
        val legacyJson = """{"mode":"CASE","subjectTrackId":"internal_medicine","triageAndRedFlags":"Legacy triage","history":"Legacy hx","examinationWithVitals":"Legacy exam","differential":"Legacy diff","investigationsInTiers":"Legacy inv","severityClassification":"Legacy sev","managementPhasesWithTimeTargets":"Legacy mgmt","documentationSummary":"Legacy doc"}"""
        val legacyParsed = TutorCaseCodec.parseCaseAnalysisReport(legacyJson)
        assertNotNull(legacyParsed)
        assertEquals("Legacy triage", legacyParsed!!.triageAndRedFlags)
        assertEquals("", legacyParsed.problemRepresentation)
        assertEquals("", legacyParsed.decisionPoints)
    }

    @Test
    fun groupF_validateCaseAnalysis_triggersStep8ChecksAcrossSpecialties() {
        val pedCase = "Synthetic fixture (pediatrics): 2-year-old with fever, Temp 39.0 C, HR 140 bpm, RR 42, SpO2 90%."
        val report = ClinicalCorrectnessValidator.validateCaseAnalysis(
            caseInput = pedCase,
            severityText = "Moderate distress.",
            managementText = "Start empiric therapy while awaiting results [CHECK].",
            fullOutputText = "Normal CXR definitively rules out pneumonia.",
            differentialText = "1. Pneumonia (most likely, probable). 2. Bronchiolitis (alternative)."
        )
        assertTrue(report.findings.any { it.code == "NEGATIVE_TEST_EXCLUSION_OVERCLAIM" })
        assertTrue(report.findings.any { it.code == "EMPIRIC_VS_DEFINITIVE_NOTE" })
    }
}
