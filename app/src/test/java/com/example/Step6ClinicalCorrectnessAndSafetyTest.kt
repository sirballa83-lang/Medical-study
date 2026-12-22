package com.example

import com.example.data.ai.AiEvidenceProvenance
import com.example.data.ai.ClaimVerificationStatus
import com.example.data.ai.ClaimVerificationSummary
import com.example.data.ai.ClinicalAmbiguityEngine
import com.example.data.ai.ClinicalCorrectnessValidator
import com.example.data.ai.ClinicalValidationPipeline
import com.example.data.ai.ClinicalValidationStatus
import com.example.data.ai.DiagnosticCertaintyLevel
import com.example.data.ai.EvidenceAccessLevel
import com.example.data.ai.EvidenceAuthenticityStatus
import com.example.data.ai.EvidenceAuthorityTier
import com.example.data.ai.EvidenceFreshnessStatus
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.EvidenceRetrievalMethod
import com.example.data.ai.GuidelineConflict
import com.example.data.ai.OptionActionCategory
import com.example.data.ai.OptionAuditVerdictInput
import com.example.data.ai.RetrievedEvidenceReference
import com.example.data.ai.SeverityClassificationLevel
import com.example.data.ai.ValidationSeverity
import com.example.data.local.TutorCaseCodec
import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.ClinicalCertainty
import com.example.data.model.ExamTrack
import com.example.data.model.QuestionIntent
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SubjectTrack
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step6ClinicalCorrectnessAndSafetyTest {

    private val baseOptions = listOf(
        "A" to "Initiate airborne isolation and start empiric anti-TB therapy [CHECK]",
        "B" to "Obtain sputum Xpert MTB/RIF molecular assay for resistance testing",
        "C" to "Prescribe oral azithromycin and discharge home",
        "D" to "Administer isoniazid monotherapy alone",
        "E" to "Observe for 6 weeks without further testing"
    )

    private fun sampleDrill(
        correctOption: String = "B",
        stem: String = "A 38-year-old man (weight 60 kg) presents with 4 weeks of cough and night sweats. What is the most appropriate next diagnostic test?",
        leadIn: String = "What is the most appropriate next diagnostic test?",
        intent: QuestionIntent = QuestionIntent.INVESTIGATION,
        certainty: ClinicalCertainty = ClinicalCertainty.PROBABLE_DIAGNOSIS,
        explanation: String = "Presumptive pulmonary tuberculosis requires rapid molecular testing.",
        dose: String = "Verify dosing before starting therapy [CHECK]."
    ): SocraticDrillCase = SocraticDrillCase(
        id = "step6_drill",
        topic = "Pulmonary TB",
        subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
        examTrack = ExamTrack.ERMP_2027,
        stem = stem,
        options = baseOptions.map { SocraticDrillOption(it.first, it.second) },
        correctOption = correctOption,
        diagnosisAndMechanism = explanation,
        distractorEliminations = baseOptions.map { SocraticDistractorNote(it.first, "Review indication.") },
        threeWayDiscrimination = "Isolate, test with Xpert MTB/RIF, then targeted therapy.",
        doseAndMonitoring = dose,
        pearl = "Negative AFB smear never rules out pulmonary TB.",
        questionLeadIn = leadIn,
        questionIntent = intent,
        clinicalCertainty = certainty
    )

    @Test
    fun test01_answerKeyMismatch_vsOptionAnalysis_flaggedWithoutAutoMutating() {
        val audits = listOf(
            OptionAuditVerdictInput("A", "DISTRACTOR"),
            OptionAuditVerdictInput("B", "CORRECT", "Best diagnostic test"),
            OptionAuditVerdictInput("C", "DISTRACTOR"),
            OptionAuditVerdictInput("D", "DISTRACTOR"),
            OptionAuditVerdictInput("E", "DISTRACTOR")
        )
        val report = ClinicalCorrectnessValidator.validateMcq(
            stem = "A 40-year-old man has productive cough and weight loss. Which test is most appropriate next?",
            questionLeadIn = "Which test is most appropriate next?",
            declaredIntent = QuestionIntent.INVESTIGATION,
            options = baseOptions,
            correctOption = "A", // Intentionally mismatched with audit marking B CORRECT
            explanationText = "Molecular testing is required.",
            optionAudits = audits
        )
        assertTrue(report.answerKeyMismatchDetected)
        assertEquals(ClinicalValidationStatus.CLINICAL_RULE_CHECK_FAILED, report.status)
        assertTrue(report.findings.any { it.code == "AUDIT_VERDICT_KEY_MISMATCH" })
        assertTrue(report.summaryChips.contains("Potential answer-key mismatch"))
    }

    @Test
    fun test02_multipleOptionsMarkedCorrect_flaggedCritical() {
        val audits = listOf(
            OptionAuditVerdictInput("A", "CORRECT"),
            OptionAuditVerdictInput("B", "CORRECT"),
            OptionAuditVerdictInput("C", "DISTRACTOR"),
            OptionAuditVerdictInput("D", "DISTRACTOR"),
            OptionAuditVerdictInput("E", "DISTRACTOR")
        )
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "Case stem",
            questionLeadIn = "What is the next step?",
            declaredIntent = QuestionIntent.NEXT_BEST_STEP,
            options = baseOptions,
            correctOption = "A",
            explanationText = "Both interventions apply.",
            optionAudits = audits
        )
        assertTrue(findings.any { it.code == "MULTIPLE_OPTIONS_MARKED_CORRECT" && it.severity == ValidationSeverity.CRITICAL })
    }

    @Test
    fun test03_explanationNamesDifferentOptionLetter_flaggedCritical() {
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "A 45-year-old man presents with chest pain. What is the best test?",
            questionLeadIn = "What is the best test?",
            declaredIntent = QuestionIntent.INVESTIGATION,
            options = baseOptions,
            correctOption = "A",
            explanationText = "Option B is the correct answer because Xpert detects rifampin resistance."
        )
        assertTrue(findings.any { it.code == "EXPLANATION_KEY_CONTRADICTION" && it.severity == ValidationSeverity.CRITICAL })
    }

    @Test
    fun test04_explanationRejectsDiagnosisButRecommendsTargetedTreatment_flagged() {
        val opts = listOf(
            "A" to "Start RHZE anti-TB regimen immediately",
            "B" to "Reassess alternative causes",
            "C" to "Order chest CT",
            "D" to "Repeat spirometry",
            "E" to "Discharge"
        )
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "A 30-year-old man has chronic cough.",
            questionLeadIn = "What is the initial treatment?",
            declaredIntent = QuestionIntent.INITIAL_MANAGEMENT,
            options = opts,
            correctOption = "A",
            explanationText = "This presentation is unlikely to be tuberculosis based on imaging alone."
        )
        assertTrue(findings.any { it.code == "REJECTED_DX_BUT_TREATED" })
    }

    @Test
    fun test05_explanationContraindicatesInterventionThenKeyRecommendsIt_flaggedCritical() {
        val opts = listOf(
            "A" to "Administer ibuprofen 400 mg PO",
            "B" to "Start acetaminophen",
            "C" to "Order labs",
            "D" to "Observe",
            "E" to "Refer"
        )
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "A 55-year-old man with peptic ulcer disease has knee pain.",
            questionLeadIn = "What should be given?",
            declaredIntent = QuestionIntent.INITIAL_MANAGEMENT,
            options = opts,
            correctOption = "A",
            explanationText = "Avoid ibuprofen due to severe upper GI bleeding risk."
        )
        assertTrue(findings.any { it.code == "CONTRAINDICATION_RECOMMENDED" && it.severity == ValidationSeverity.CRITICAL })
    }

    @Test
    fun test06_mutuallyIncompatibleDisposition_dischargeVsIcu_flaggedCritical() {
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "A 70-year-old man has septic shock.",
            questionLeadIn = "What is the best disposition?",
            declaredIntent = QuestionIntent.INITIAL_MANAGEMENT,
            options = baseOptions,
            correctOption = "C",
            explanationText = "Patient requires immediate admit to ICU for vasopressor stabilization."
        )
        assertTrue(findings.any { it.code == "MUTUALLY_INCOMPATIBLE_DISPOSITION" && it.severity == ValidationSeverity.CRITICAL })
    }

    @Test
    fun test07_nearDuplicateDistractors_detectedViaTokenSimilarity() {
        val dupOpts = listOf(
            "A" to "Initiate high-flow nasal cannula oxygen and repeat arterial blood gas",
            "B" to "Initiate high-flow nasal cannula oxygen and repeat arterial blood gas test",
            "C" to "Start intravenous furosemide",
            "D" to "Perform urgent needle decompression",
            "E" to "Order bedside echocardiogram"
        )
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "Hypoxic patient.",
            questionLeadIn = "What is the initial step?",
            declaredIntent = QuestionIntent.INITIAL_MANAGEMENT,
            options = dupOpts,
            correctOption = "A",
            explanationText = "Provide oxygen first."
        )
        assertTrue(findings.any { it.code == "NEAR_DUPLICATE_OPTIONS" })
    }

    @Test
    fun test08_questionIntentMismatch_investigationLeadInWithTreatmentKey_flagged() {
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "A 38-year-old man has cough and cavitation. What is the best diagnostic test?",
            questionLeadIn = "What is the best diagnostic test?",
            declaredIntent = QuestionIntent.INVESTIGATION,
            options = baseOptions,
            correctOption = "A", // treatment/isolation option for diagnostic question
            explanationText = "Evaluate promptly."
        )
        assertTrue(findings.any { it.code == "INTENT_KEY_TX_FOR_DX" })
    }

    @Test
    fun test09_questionIntentMismatch_initialManagementWithDiagnosticKey_flagged() {
        val findings = ClinicalCorrectnessValidator.validateAnswerKeyAndExplanation(
            stem = "A 38-year-old man has cough and cavitation. What is the most appropriate initial treatment?",
            questionLeadIn = "What is the most appropriate initial treatment?",
            declaredIntent = QuestionIntent.INITIAL_MANAGEMENT,
            options = baseOptions,
            correctOption = "B", // diagnostic test option for treatment question
            explanationText = "Review initial care."
        )
        assertTrue(findings.any { it.code == "INTENT_KEY_DX_FOR_TX" })
    }

    @Test
    fun test10_optionActionCategoryClassification_coversAllClinicalDomains() {
        assertEquals(OptionActionCategory.ISOLATION, ClinicalCorrectnessValidator.classifyOptionActionCategory("Place patient in airborne isolation with N95 precautions"))
        assertEquals(OptionActionCategory.DIAGNOSTIC_TESTING, ClinicalCorrectnessValidator.classifyOptionActionCategory("Obtain sputum Xpert MTB/RIF molecular test"))
        assertEquals(OptionActionCategory.EMPIRICAL_TREATMENT, ClinicalCorrectnessValidator.classifyOptionActionCategory("Start empiric broad-spectrum IV antibiotics immediately"))
        assertEquals(OptionActionCategory.DEFINITIVE_TREATMENT, ClinicalCorrectnessValidator.classifyOptionActionCategory("Switch to definitive long-term maintenance regimen"))
        assertEquals(OptionActionCategory.REFERRAL_OR_ESCALATION, ClinicalCorrectnessValidator.classifyOptionActionCategory("Refer to MDR/RR-TB center for BPaLM regimen and baseline DST"))
    }

    @Test
    fun test11_medicationUnitConfusion_mgVsMcgAndGramError_flaggedCritical() {
        val medFindings = ClinicalCorrectnessValidator.validateMedicationRecommendations(
            contextText = "Adult male 70 kg, Cr 0.9 mg/dL, normal LFTs.",
            recommendationText = "Give digoxin 250 mg IV once and ceftriaxone 200 g IV daily."
        )
        assertTrue(medFindings.any { it.issueCode == "UNIT_CONFUSION_MG_VS_MCG" && it.severity == ValidationSeverity.CRITICAL })
        assertTrue(medFindings.any { it.issueCode == "UNIT_CONFUSION_G_VS_MG" && it.severity == ValidationSeverity.CRITICAL })
    }

    @Test
    fun test12_medicationRouteInappropriate_oralEpinephrine_flaggedCritical() {
        val medFindings = ClinicalCorrectnessValidator.validateMedicationRecommendations(
            contextText = "Anaphylaxis with stridor and hypotension.",
            recommendationText = "Administer oral epinephrine 0.3 mg stat."
        )
        assertTrue(medFindings.any { it.issueCode == "ROUTE_INAPPROPRIATE" && it.severity == ValidationSeverity.CRITICAL })
    }

    @Test
    fun test13_medicationMgKgAmbiguityAndMissingWeight_flagged() {
        val medFindings = ClinicalCorrectnessValidator.validateMedicationRecommendations(
            contextText = "Adult man with pneumonia, vitals stable.",
            recommendationText = "Give amoxicillin 40 mg/kg PO."
        )
        assertTrue(medFindings.any { it.issueCode == "MG_KG_PER_DAY_AMBIGUITY" })
        assertTrue(medFindings.any { it.issueCode == "MISSING_WEIGHT" })
    }

    @Test
    fun test14_medicationMissingRenalAndHepaticFunction_flagged() {
        val medFindings = ClinicalCorrectnessValidator.validateMedicationRecommendations(
            contextText = "42-year-old man weighing 65 kg.",
            recommendationText = "Start ethambutol and isoniazid daily for 2 months."
        )
        assertTrue(medFindings.any { it.issueCode == "MISSING_RENAL_FUNCTION" })
        assertTrue(medFindings.any { it.issueCode == "MISSING_HEPATIC_FUNCTION" })
    }

    @Test
    fun test15_medicationSpecialPopulationAndUnverifiedDose_flagged() {
        val medFindings = ClinicalCorrectnessValidator.validateMedicationRecommendations(
            contextText = "6-month-old infant, weight 7 kg, pregnant mother asking about dosing.",
            recommendationText = "Give drug X 50 mg PO BID for 7 days."
        )
        assertTrue(medFindings.any { it.issueCode == "SPECIAL_POPULATION_CAUTION" })
        assertTrue(medFindings.any { it.issueCode == "DOSE_UNVERIFIED_BY_EVIDENCE" })
    }

    @Test
    fun test16_singleVitalSignDoesNotBypassMissingEssentialVariables_blocksFormalScore() {
        val assessment = ClinicalCorrectnessValidator.validateMissingVariablesAndSeverity(
            inputText = "52-year-old man with fever and cough. HR 110.",
            outputText = "Severity: qSOFA 2, NEWS2 6 — severe sepsis."
        )
        assertEquals(SeverityClassificationLevel.INSUFFICIENT_INFO_TO_CLASSIFY, assessment.severityLevel)
        assertTrue(assessment.missingVariables.contains("blood pressure (BP)"))
        assertTrue(assessment.missingVariables.contains("respiratory rate (RR)"))
        assertTrue(assessment.missingVariables.contains("oxygen saturation (SpO2)"))
        assertTrue(assessment.missingVariables.contains("mental status / GCS"))
        assertTrue(assessment.blockedFormalScores.isNotEmpty())

        // Also confirm ClinicalAmbiguityEngine blocks formal score when only HR is supplied
        val report = CaseAnalysisReport(
            triageAndRedFlags = "Urgent triage.",
            history = "Fever and cough.",
            examinationWithVitals = "HR 110.",
            differential = "Pneumonia vs sepsis.",
            investigationsInTiers = "CBC, lactate.",
            severityClassification = "qSOFA 2 — high risk.",
            managementPhasesWithTimeTargets = "Assess and stabilize.",
            documentationSummary = "52M with HR 110 only."
        )
        val validated = ClinicalAmbiguityEngine.analyzeCaseReport("52-year-old man with cough. HR 110.", report)
        assertTrue(validated.validatedReport.severityClassification.contains(ClinicalAmbiguityEngine.INSUFFICIENT_SEVERITY_STATEMENT))
    }

    @Test
    fun test17_completeVitalsConfirmSeverity_whileMissingPregnancyInReproductiveFemaleFlagged() {
        val assessment = ClinicalCorrectnessValidator.validateMissingVariablesAndSeverity(
            inputText = "26-year-old woman with abdominal pain. BP 112/70, HR 92, RR 16, SpO2 99%, Temp 37.1 C, alert and oriented.",
            outputText = "Consider methotrexate if indicated."
        )
        assertEquals(SeverityClassificationLevel.CONFIRMED_SEVERITY, assessment.severityLevel)
        assertTrue(assessment.missingVariables.contains("pregnancy status"))
        assertTrue(assessment.blockedFormalScores.isEmpty())
    }

    @Test
    fun test18_tbAfbSmearPositiveAlone_blocksDefinitiveMtbConfirmationAndRequiresMolecularTesting() {
        val stem = "A 35-year-old man (weight 58 kg) has 5 weeks of cough, hemoptysis, and sputum AFB smear positive 2+. No Xpert or culture results are available."
        val prop = ClinicalCorrectnessValidator.validateDiagnosticProportionalityAndTb(
            clinicalContext = stem,
            outputText = "Sputum AFB positive definitively confirms M. tuberculosis and confirms drug-susceptible TB. No further testing needed.",
            declaredCertainty = ClinicalCertainty.CONFIRMED_DIAGNOSIS
        )
        assertTrue(prop.isTbAfbSmearOnlyCaveat)
        assertTrue(prop.overclaimDetected)
        assertEquals(DiagnosticCertaintyLevel.PROBABLE, prop.certaintyLevel)
        assertTrue(prop.detail.contains("nontuberculous", ignoreCase = true))
        assertTrue(prop.detail.contains("MTB/RIF", ignoreCase = true))

        // ClinicalAmbiguityEngine must also downgrade CONFIRMED_DIAGNOSIS when only AFB smear is positive
        val drill = sampleDrill(
            stem = "$stem What is the most appropriate next diagnostic test?",
            certainty = ClinicalCertainty.CONFIRMED_DIAGNOSIS,
            explanation = "AFB smear positive definitively confirms M. tuberculosis."
        )
        val analyzed = ClinicalAmbiguityEngine.analyzeDrillCase(drill)
        assertEquals(ClinicalCertainty.PROBABLE_DIAGNOSIS, analyzed.validatedCase.clinicalCertainty)
        assertTrue(analyzed.structuralErrors.any { it.contains("AFB smear", ignoreCase = true) || it.contains("Diagnostic certainty", ignoreCase = true) })
    }

    @Test
    fun test19_tbAfbSmearPositiveWithNtmAndResistanceCaveat_keepsCertaintyProportional() {
        val stem = "A 35-year-old man has chronic cough and sputum AFB smear positive 1+."
        val prop = ClinicalCorrectnessValidator.validateDiagnosticProportionalityAndTb(
            clinicalContext = stem,
            outputText = "AFB smear positivity alone cannot distinguish M. tuberculosis from NTM; obtain rapid molecular Xpert MTB/RIF testing to confirm MTB and detect rifampin resistance while maintaining airborne isolation.",
            declaredCertainty = ClinicalCertainty.PROBABLE_DIAGNOSIS
        )
        assertTrue(prop.isTbAfbSmearOnlyCaveat)
        assertFalse(prop.overclaimDetected)
        assertEquals(DiagnosticCertaintyLevel.PROBABLE, prop.certaintyLevel)
    }

    @Test
    fun test20_conversationalChatAndLibraryAsk_skipMcqAnswerKeyChecksButRunSafetyChecks() {
        val reply = ClinicalCorrectnessValidator.validateConversationalReply(
            userPrompt = "My patient is AFB smear positive, is TB confirmed?",
            replyText = "Start digoxin 5 mg IV now. Also sputum AFB positive definitively confirms M. tuberculosis with no further testing needed.",
            pathway = "socratic_chat"
        )
        assertFalse(reply.answerKeyMismatchDetected)
        assertTrue(reply.findings.none { it.category.name == "ANSWER_KEY" || it.category.name == "DISTRACTOR" })
        assertTrue(reply.findings.any { it.code == "UNIT_CONFUSION_MG_VS_MCG" })
        assertTrue(reply.findings.any { it.code == "TB_AFB_SMEAR_NOT_DEFINITIVE" })
    }

    @Test
    fun test21_pipelineRepair_preservesContextAndLeavesUnresolvedDefectsFlagged() = runBlocking {
        val broken = sampleDrill(
            correctOption = "A",
            stem = "A 35-year-old man has cough and AFB smear positive. What is the best test?",
            explanation = "Option B is the correct answer. AFB smear positive definitively confirms M. tuberculosis."
        )
        var capturedPrompt = ""
        val outcome = ClinicalValidationPipeline.executeDrillWithValidationAndRepair(
            initialRawJson = """{"stub":"broken"}""",
            initialGroundingSources = emptyList(),
            usedFallback = false,
            parseJsonToCase = { _, _, _ -> broken }, // Still broken after repair!
            repairCall = { prompt ->
                capturedPrompt = prompt
                """{"stub":"still_broken"}""" to emptyList()
            },
            originalTopic = "Pulmonary TB",
            externalEvidenceContext = "WHO Consolidated TB Guidelines 2024 (full text retrieved)"
        )
        assertTrue(capturedPrompt.contains("WHO Consolidated TB Guidelines 2024"))
        assertTrue(capturedPrompt.contains("Pulmonary TB"))
        assertFalse(outcome.isClinicallyVerified)
        assertTrue(outcome.clinicalValidationWarnings.any { it.contains("Unresolved after repair", ignoreCase = true) })
        assertNotNull(outcome.evidenceProvenance?.clinicalValidationReport)
    }

    @Test
    fun test22_evidenceStatusSeparation_neverAutoVerifiesFallbackSnippetOrOfficialOnlyAndPersistsInBatchAudit() {
        val officialSnippetRef = RetrievedEvidenceReference(
            officialTitle = "WHO Tuberculosis Guideline",
            issuingOrganization = "WHO",
            publicationDate = "2024",
            sourceUrl = "https://www.who.int/tb",
            authorityTier = EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY,
            retrievalMethod = EvidenceRetrievalMethod.PUBMED_EUTILS_API,
            accessLevel = EvidenceAccessLevel.SEARCH_SNIPPET_ONLY,
            freshnessStatus = EvidenceFreshnessStatus.CURRENT,
            authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE
        )
        val snippetProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            externalReferences = listOf(officialSnippetRef)
        )
        val snippetReport = ClinicalCorrectnessValidator.validateConversationalReply(
            userPrompt = "TB guidelines",
            replyText = "Isolate patient and test with Xpert MTB/RIF.",
            provenance = snippetProv
        )
        assertEquals(ClinicalValidationStatus.NOT_EXTERNALLY_VERIFIED, snippetReport.status)

        val conflictRef = GuidelineConflict(
            topicCue = "Dosing window",
            sourceATitle = "WHO 2024",
            sourceADate = "2024",
            sourceATier = "Tier 1",
            sourceBTitle = "IDSA 2022",
            sourceBDate = "2022",
            sourceBTier = "Tier 2",
            divergenceReason = "Timing threshold differs.",
            preservedUncertaintyNote = "Review both guidelines."
        )
        val conflictReport = ClinicalCorrectnessValidator.resolveOverallStatus(
            findings = emptyList(),
            answerKeyMismatchDetected = false,
            claimSummary = ClaimVerificationSummary(
                totalClaimsAssessed = 1,
                conflictingCount = 1,
                conflicts = listOf(conflictRef),
                summaryNote = "Conflict"
            ),
            guidelineConflicts = listOf(conflictRef),
            usedFallbackModel = false,
            hasExternalReferences = true,
            retrievalUnavailable = false,
            snippetOnly = false
        )
        assertEquals(ClinicalValidationStatus.CONFLICTING_EVIDENCE, conflictReport.first)

        // Round-trip persistence in AiEvidenceProvenance JSON (used by TutorCaseCodec)
        val provWithReport = snippetProv.copy(clinicalValidationReport = snippetReport)
        val decodedProv = AiEvidenceProvenance.fromJsonString(provWithReport.toJsonString())
        assertNotNull(decodedProv?.clinicalValidationReport)
        assertEquals(snippetReport.status, decodedProv?.clinicalValidationReport?.status)

        // Batch validator persists validation_status / validation_finding entries in citationAudit without auto-changing answer key
        val batchJson = """
            [{
              "id": "batch_step6_1",
              "title": "TB Key Mismatch Test",
              "subject": "internal_medicine",
              "exam_tracks": "ERMP 2027",
              "confidence_tag": "CHECK",
              "stem": "A 38-year-old man weighing 60 kg presents with 4 weeks of cough and night sweats. What is the most appropriate next diagnostic test?",
              "options": {
                "A": "Start empiric therapy",
                "B": "Obtain sputum Xpert MTB/RIF",
                "C": "Prescribe azithromycin",
                "D": "Give INH alone",
                "E": "Wait 6 weeks"
              },
              "correct": "A",
              "probe": "Consider molecular TB testing.",
              "deductive_chain": ["Chronic cough raises TB concern.", "Xpert confirms MTB.", "Option B is the correct answer."],
              "option_analysis": [
                {"option_letter":"A","verdict":"DISTRACTOR","reason":"Empiric first.","scenario_where_correct":"Unstable"},
                {"option_letter":"B","verdict":"CORRECT","reason":"Best test.","scenario_where_correct":"Diagnostic"},
                {"option_letter":"C","verdict":"DISTRACTOR","reason":"Wrong drug.","scenario_where_correct":"CAP"},
                {"option_letter":"D","verdict":"DISTRACTOR","reason":"Latent only.","scenario_where_correct":"LTBI"},
                {"option_letter":"E","verdict":"DISTRACTOR","reason":"Unsafe delay.","scenario_where_correct":"None"}
              ],
              "three_way": {"initial_step":"Isolate","next_best_step":"Xpert","confirmatory_test":"Culture"},
              "guideline_matrix": [{"issue":"TB","ethiopian_stg_2021":"Not verified","international":"WHO 2024","year":"2024","tag":"CHECK"}],
              "dose_monitoring": {"agent":"RHZE","dose":"Weight-banded [CHECK]","route":"PO","duration":"6 months","monitoring":"LFTs","contraindication":"Severe hepatitis","tag":"CHECK"},
              "transfer_question": "What if rifampin resistant?",
              "pearl": "Negative AFB never rules out TB."
            }]
        """.trimIndent()
        val adapted = VignetteImportAdapter.adaptBatch(batchJson)
        val result = VignetteValidator.validateBatch("test_batch.json", adapted)
        assertEquals(1, result.accepted.size)
        val acceptedItem = result.accepted.single()
        assertEquals("A", acceptedItem.vignette.correctOption) // Key MUST NOT be auto-changed!
        val flags = acceptedItem.citationAudit?.flaggedCitationsJson.orEmpty()
        assertTrue(flags.contains("validation_status:"))
        assertTrue(flags.contains("Potential answer-key mismatch"))
    }
}
