package com.example

import android.content.Context
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ClinicalAmbiguityEngine
import com.example.data.ai.ClinicalReasoningPolicy
import com.example.data.ai.ClinicalValidationPipeline
import com.example.data.ai.GuidelineReferenceRegistry
import com.example.data.ai.GuidelineSourceTier
import com.example.data.ai.MedAiService
import com.example.data.local.AskQuotaStore
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.SourceChunkEntity
import com.example.data.local.SourceDocumentEntity
import com.example.data.local.SourceLibraryRetriever
import com.example.data.local.TutorCaseCodec
import com.example.data.local.TutorCaseEntity
import com.example.data.local.TutorCaseMode
import com.example.data.local.TutorStudioCoordinator
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.ClinicalCertainty
import com.example.data.model.DrillVerdictStatus
import com.example.data.model.ErrorType
import com.example.data.model.ExamTrack
import com.example.data.model.QuestionIntent
import com.example.data.model.ReasoningLevel
import com.example.data.model.SocraticDistractorDetail
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.importer.VignetteValidator
import com.example.ui.components.CaseAnalysisPanel
import com.example.ui.components.SocraticDrillPanel
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClinicalAiEngineRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var quotaStore: AskQuotaStore
    private val fixedNowMillis = 1_766_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        quotaStore = AskQuotaStore(context)
    }

    private fun tbBaseOptions(): List<SocraticDrillOption> = listOf(
        SocraticDrillOption("A", "Initiate airborne isolation and start standard RHZE anti-TB regimen [CHECK]"),
        SocraticDrillOption("B", "Prescribe oral azithromycin and discharge"),
        SocraticDrillOption("C", "Treat as latent TB with isoniazid monotherapy alone"),
        SocraticDrillOption("D", "Obtain sputum Xpert MTB/RIF molecular testing to confirm TB and screen for rifampin resistance"),
        SocraticDrillOption("E", "Wait 6 weeks for routine fungal culture before acting")
    )

    private fun baseTbDrill(
        id: String,
        stem: String,
        leadIn: String = "",
        intent: QuestionIntent = QuestionIntent.UNSPECIFIED,
        correctOption: String = "A",
        reasoningLevel: ReasoningLevel = ReasoningLevel.THIRD_ORDER,
        certainty: ClinicalCertainty = ClinicalCertainty.PROBABLE_DIAGNOSIS,
        options: List<SocraticDrillOption> = tbBaseOptions()
    ): SocraticDrillCase = SocraticDrillCase(
        id = id,
        topic = "Pulmonary Tuberculosis",
        subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
        examTrack = ExamTrack.ERMP_2027,
        stem = stem,
        options = options,
        correctOption = correctOption,
        diagnosisAndMechanism = "Presumptive pulmonary tuberculosis based on chronic productive cough, hemoptysis, weight loss, and upper-lobe cavitation.",
        distractorEliminations = listOf(
            SocraticDistractorNote("A", "Correct when the question specifically asks for immediate infection control and empiric initial anti-TB regimen."),
            SocraticDistractorNote("B", "Incorrect; macrolide monotherapy risks delaying TB care and masking bacterial superinfection."),
            SocraticDistractorNote("C", "Correct only after active pulmonary TB is excluded in latent TB infection."),
            SocraticDistractorNote("D", "Correct when asking for the next diagnostic test to confirm MTB and detect rifampin resistance."),
            SocraticDistractorNote("E", "Incorrect delay; airborne transmission and clinical deterioration require rapid molecular testing.")
        ),
        threeWayDiscrimination = "Immediate control: airborne isolation. Diagnostic confirmation: sputum Xpert MTB/RIF. Initial regimen: RHZE [CHECK].",
        doseAndMonitoring = "RHZE weight-banded dosing per Ethiopian STG 2021 / WHO [CHECK]; verify patient weight before dosing; monitor LFTs and visual acuity.",
        pearl = "Negative sputum AFB smear never excludes pulmonary TB; Xpert MTB/RIF and airborne isolation proceed in parallel.",
        guidelineSource = "Ethiopian National TB Guidelines & WHO Consolidated TB Guidelines [CHECK]",
        questionLeadIn = leadIn,
        questionIntent = intent,
        reasoningLevel = reasoningLevel,
        clinicalCertainty = certainty,
        distractorDetails = listOf(
            SocraticDistractorDetail(
                letter = "B",
                whyWrongHere = "Azithromycin does not treat Mycobacterium tuberculosis.",
                whyTempting = "Tempts clinicians treating typical CAP.",
                whenCorrect = "Uncomplicated atypical community-acquired pneumonia."
            ),
            SocraticDistractorDetail(
                letter = "C",
                whyWrongHere = "Single-drug isoniazid in active TB drives resistance.",
                whyTempting = "Prior latent TB exposure history.",
                whenCorrect = "Confirmed latent TB infection after active disease is ruled out."
            )
        )
    )

    // --- 8 PULMONARY TB REGRESSION SCENARIOS ---

    @Test
    fun tbScenario1_incompleteVignetteWithoutQuestion_doesNotMarkChoiceDWrongOrLogError() {
        runBlocking {
            // Stem has NO question mark / lead-in, key arbitrarily set to A, user picks D (Xpert MTB/RIF)
            val rawCase = baseTbDrill(
                id = "tb_1",
                stem = "A 34-year-old man presents with 5 weeks of productive cough, night sweats, 6 kg weight loss, and right upper-lobe cavitary infiltrate on chest radiograph. SpO2 96% on room air, weight 58 kg.",
                leadIn = "",
                intent = QuestionIntent.UNSPECIFIED,
                correctOption = "A",
                certainty = ClinicalCertainty.CONFIRMED_DIAGNOSIS // intentionally wrong over-certainty to verify downgrade
            )
            val loggedErrors = mutableListOf<WrongAnswerLogEntity>()
            val coordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { _, _, _ -> rawCase },
                analyzeCaseCall = { _, _, _ -> error("unused") },
                onLogWrongAnswer = { loggedErrors.add(it) }
            )

            coordinator.startOrNextDrill("Pulmonary TB", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.ERMP_2027, fixedNowMillis)
            val presenting = coordinator.drillState.value as SocraticDrillUiState.Presenting
            assertEquals(AmbiguityStatus.INSUFFICIENT_INFORMATION, presenting.drillCase.ambiguityStatus)
            assertEquals(ClinicalCertainty.PROBABLE_DIAGNOSIS, presenting.drillCase.clinicalCertainty)
            assertTrue(presenting.drillCase.defensibleOptions.containsAll(listOf("A", "D")))

            coordinator.selectDrillOption("D", ErrorType.KNOWLEDGE_GAP, fixedNowMillis)
            val answered = coordinator.drillState.value as SocraticDrillUiState.Presenting
            val evaluation = answered.evaluation!!
            assertEquals(DrillVerdictStatus.DEFENSIBLE_REASONING, evaluation.verdictStatus)
            assertFalse(evaluation.isWrongForLog)
            assertFalse(answered.wrongAnswerLogged)
            assertEquals(0, loggedErrors.size)
            assertFalse(evaluation.verdictHeader.equals("VERDICT: Incorrect", ignoreCase = true))

            // Verify UI renders non-punitive verdict & ambiguity banner cleanly
            composeRule.setContent {
                MedMasteryTheme {
                    SocraticDrillPanel(
                        drillState = answered,
                        remainingToday = 9,
                        activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                        isTestBlockActive = false,
                        onStartOrNext = {},
                        onSelectOption = {}
                    )
                }
            }
            composeRule.onNodeWithTag("tutor_drill_list").performScrollToNode(hasTestTag("tutor_drill_ambiguity_banner"))
            composeRule.onNodeWithTag("tutor_drill_verdict", useUnmergedTree = true).assertExists()
            composeRule.onNodeWithText(evaluation.verdictHeader, useUnmergedTree = true).assertExists()
            composeRule.onNodeWithTag("tutor_drill_ambiguity_banner", useUnmergedTree = true).assertExists()
        }
    }

    @Test
    fun tbScenario2_explicitInitialTreatmentLeadIn_validatesSingleBestAnswerA() {
        val rawCase = baseTbDrill(
            id = "tb_2",
            stem = "A 34-year-old man (weight 58 kg) has 5 weeks of cough, hemoptysis, and right upper-lobe cavitation. Sputum Xpert MTB/RIF confirms rifampin-susceptible M. tuberculosis. Which initial pharmacologic regimen and control step should be started?",
            leadIn = "Which initial pharmacologic regimen and control step should be started?",
            intent = QuestionIntent.INITIAL_MANAGEMENT,
            correctOption = "A",
            certainty = ClinicalCertainty.CONFIRMED_DIAGNOSIS
        )
        val result = ClinicalAmbiguityEngine.analyzeDrillCase(rawCase)
        assertEquals(AmbiguityStatus.VALID_SINGLE_BEST_ANSWER, result.validatedCase.ambiguityStatus)
        assertEquals(QuestionIntent.INITIAL_MANAGEMENT, result.validatedCase.questionIntent)
        val evalA = result.validatedCase.evaluateChoice("A")
        assertEquals(DrillVerdictStatus.CORRECT, evalA.verdictStatus)
        assertEquals("VERDICT: Correct", evalA.verdictHeader)
    }

    @Test
    fun tbScenario3_explicitDiagnosticMolecularLeadIn_validatesSingleBestAnswerD() {
        val rawCase = baseTbDrill(
            id = "tb_3",
            stem = "A 34-year-old man (weight 58 kg) has 5 weeks of cough, hemoptysis, night sweats, and upper-lobe cavitation. What is the most appropriate next diagnostic test to confirm tuberculosis and screen for drug resistance?",
            leadIn = "What is the most appropriate next diagnostic test to confirm tuberculosis and screen for drug resistance?",
            intent = QuestionIntent.INVESTIGATION,
            correctOption = "D",
            certainty = ClinicalCertainty.PROBABLE_DIAGNOSIS
        )
        val result = ClinicalAmbiguityEngine.analyzeDrillCase(rawCase)
        assertEquals(AmbiguityStatus.VALID_SINGLE_BEST_ANSWER, result.validatedCase.ambiguityStatus)
        assertEquals(QuestionIntent.INVESTIGATION, result.validatedCase.questionIntent)
        assertEquals(DrillVerdictStatus.CORRECT, result.validatedCase.evaluateChoice("D").verdictStatus)
        assertEquals(DrillVerdictStatus.INCORRECT, result.validatedCase.evaluateChoice("B").verdictStatus)
    }

    @Test
    fun tbScenario4_genericNextStep_recognizesParallelControlDiagnosticAndTreatment() {
        val rawCase = baseTbDrill(
            id = "tb_4",
            stem = "A 34-year-old man (weight 58 kg) presents with 5 weeks of cough, hemoptysis, and upper-lobe cavitation. What is the next best step?",
            leadIn = "What is the next best step?",
            intent = QuestionIntent.NEXT_BEST_STEP,
            correctOption = "D"
        )
        val result = ClinicalAmbiguityEngine.analyzeDrillCase(rawCase)
        assertEquals(AmbiguityStatus.MULTIPLE_DEFENSIBLE_OPTIONS, result.validatedCase.ambiguityStatus)
        assertTrue(result.validatedCase.defensibleOptions.containsAll(listOf("A", "D")))
        assertTrue(result.validatedCase.parallelInterventionsNote.contains("parallel", ignoreCase = true))
        assertFalse(result.validatedCase.evaluateChoice("A").isWrongForLog)
        assertFalse(result.validatedCase.evaluateChoice("D").isWrongForLog)
    }

    @Test
    fun tbScenario5_previousLatentVsActiveTbRetreatment_differentiatesResistanceRisk() {
        val rawCase = baseTbDrill(
            id = "tb_5",
            stem = "A 42-year-old man (weight 62 kg) previously completed 4 months of active TB therapy 1 year ago before defaulting, and now returns with recurrent productive cough and cavitary infiltrate. What is the most appropriate next diagnostic step before choosing a retreatment regimen?",
            leadIn = "What is the most appropriate next diagnostic step before choosing a retreatment regimen?",
            intent = QuestionIntent.INVESTIGATION,
            correctOption = "D",
            reasoningLevel = ReasoningLevel.FOURTH_ORDER
        )
        val result = ClinicalAmbiguityEngine.analyzeDrillCase(rawCase)
        assertEquals(AmbiguityStatus.VALID_SINGLE_BEST_ANSWER, result.validatedCase.ambiguityStatus)
        assertEquals(ReasoningLevel.FOURTH_ORDER, result.validatedCase.reasoningLevel)
        assertEquals(QuestionIntent.INVESTIGATION, result.validatedCase.questionIntent)
    }

    @Test
    fun tbScenario6_negativeSputumAfbSmear_doesNotRuleOutTbInPolicyAndCaseAnalysis() {
        assertTrue(
            ClinicalReasoningPolicy.UNIFIED_CLINICAL_REASONING_BLOCK.contains(
                "negative sputum AFB smear never rules out pulmonary TB",
                ignoreCase = true
            )
        )
        val caseText = "36M with HIV, CD4 90, 4 weeks cough, fever 38.5 C, HR 104, BP 106/68, negative sputum AFB smear x2."
        val report = CaseAnalysisReport(
            triageAndRedFlags = "Assess respiratory distress and airborne isolation [HIGH].",
            history = "Prior ART adherence, TB contacts, opportunistic infection screen.",
            examinationWithVitals = "Temp 38.5 C, HR 104, BP 106/68 [CHECK].",
            differential = "Pulmonary TB (supported; negative AFB smear does not exclude TB, especially in HIV) vs PCP vs bacterial pneumonia.",
            investigationsInTiers = "Tier 1: Sputum Xpert MTB/RIF Ultra, urinary LAM [CHECK]. Tier 2: mycobacterial culture.",
            severityClassification = "High risk due to advanced HIV; verify oxygenation and lactate.",
            managementPhasesWithTimeTargets = "Immediate airborne isolation; collect Xpert MTB/RIF before empiric anti-TB therapy.",
            documentationSummary = "36M PLHIV with negative AFB smear; presumptive TB pending Xpert MTB/RIF."
        )
        val validation = ClinicalAmbiguityEngine.analyzeCaseReport(caseText, report)
        assertTrue(validation.structuralErrors.isEmpty())
        assertTrue(validation.validatedReport.clinicalCertaintySummary.isNotBlank())
    }

    @Test
    fun tbScenario7_persistentSmearPositivityAtTwoMonths_passes4thOrderValidation() {
        val rawCase = baseTbDrill(
            id = "tb_7",
            stem = "A 29-year-old woman (weight 52 kg) receiving supervised RHZE for confirmed pulmonary TB remains sputum AFB smear-positive at the end of month 2. Which diagnostic test is most appropriate next to evaluate treatment failure vs acquired rifampin resistance?",
            leadIn = "Which diagnostic test is most appropriate next to evaluate treatment failure vs acquired rifampin resistance?",
            intent = QuestionIntent.INVESTIGATION,
            correctOption = "D",
            reasoningLevel = ReasoningLevel.FOURTH_ORDER
        )
        val result = ClinicalAmbiguityEngine.analyzeDrillCase(rawCase)
        assertEquals(AmbiguityStatus.VALID_SINGLE_BEST_ANSWER, result.validatedCase.ambiguityStatus)
        assertEquals(ReasoningLevel.FOURTH_ORDER, result.validatedCase.reasoningLevel)
    }

    @Test
    fun tbScenario8_fourthOrderTbTreatmentFailureVignette_passesValidator() {
        val entity = VignetteEntity(
            id = "tb_4th_order_1",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            examTracksCsv = "ERMP 2027,USMLE Step 3",
            confidenceTag = "CHECK",
            title = "Rifampin-Resistant Pulmonary TB Failure",
            clinicalVignette = "A 38-year-old man weighing 60 kg remains febrile with persistent cavitation after 5 months of directly observed RHZE therapy and has sputum Xpert MTB/RIF positive for rifampin resistance. His baseline QT interval is 430 ms and serum potassium is 4.1 mEq/L. What is the most appropriate next management step?",
            optionA = "Extend RHZE for 3 additional months",
            optionB = "Add streptomycin alone to RHZE",
            optionC = "Refer to MDR/RR-TB center for BPaLM/all-oral DR-TB regimen after baseline ECG, LFTs, and comprehensive DST [CHECK]",
            optionD = "Stop all anti-TB therapy and repeat smear in 4 weeks",
            optionE = "Treat with isoniazid monotherapy",
            correctOption = "C",
            phase1ProbeHint = "Identify treatment failure with rifampin-resistance detection.",
            phase2DeductiveChain = "Positive Xpert RR at month 5 -> treatment failure/DR-TB -> never add single drug -> baseline QT/electrolytes checked -> all-oral DR-TB regimen.",
            phase3DistractorAudit = "A||Wrong;;B||Wrong;;C||CORRECT: Right;;D||Wrong;;E||Wrong",
            phase4RevisionRows = "RR-TB||WHO||Ethiopian STG",
            ethiopianVsInternational = "Concordant with Ethiopian National DR-TB & WHO guidelines [CHECK].",
            phase5SynapseLink = "Never add a single drug to a failing TB regimen.",
            similarConceptFollowup = "Monitor QTc when using bedaquiline/fluoroquinolones."
        )
        val report = VignetteValidator.validateGeneratedVignette(
            vignette = entity,
            declaredIntent = QuestionIntent.INITIAL_MANAGEMENT
        )
        assertTrue("Expected valid 4th-order vignette, defects=${report.defects}", report.isVerified)
        assertEquals(AmbiguityStatus.VALID_SINGLE_BEST_ANSWER, report.ambiguityStatus)
    }

    // --- ALL 11 SPECIALTIES COVERAGE + CASE ANALYSIS MISSING-VITALS GUARD ---

    @Test
    fun allElevenSpecialties_selectDynamicGuidelinesAndRespectTierPriority() = runBlocking {
        val cases = listOf(
            SubjectTrack.INTERNAL_MEDICINE to "Cardiology acute STEMI chest pain",
            SubjectTrack.INTERNAL_MEDICINE to "Respiratory massive PE and COPD",
            SubjectTrack.INTERNAL_MEDICINE to "Gastroenterology variceal bleed in cirrhosis",
            SubjectTrack.INTERNAL_MEDICINE to "Nephrology AKI with severe hyperkalemia",
            SubjectTrack.INTERNAL_MEDICINE to "Infectious diseases septic shock and TB",
            SubjectTrack.INTERNAL_MEDICINE to "Endocrinology DKA insulin protocol",
            SubjectTrack.INTERNAL_MEDICINE to "Hematology TTP and sickle cell crisis",
            SubjectTrack.SURGERY to "Surgery ATLS trauma tension pneumothorax",
            SubjectTrack.PEDIATRICS to "Pediatrics neonatal dehydration and pediatric DKA",
            SubjectTrack.GYNOBS to "OB/GYN postpartum hemorrhage E-MOTIVE and eclampsia",
            SubjectTrack.INTERNAL_MEDICINE to "Emergency medicine anaphylactic shock"
        )
        cases.forEach { (subject, topic) ->
            val selection = GuidelineReferenceRegistry.selectFor(subject, topic)
            assertTrue("Missing international authority/society for $topic", selection.prioritizedReferences.any { "Tier 1" in it || "Tier 2" in it })
            assertTrue("Missing local adaptation secondary tier for $topic", selection.prioritizedReferences.any { "Tier 6" in it || "Ethiopian" in it })
            assertTrue("Missing international-first reconciliation rule for $topic", selection.reconciliationGuidance.contains("International-First", ignoreCase = true))
            val prompt = GuidelineReferenceRegistry.formatForPrompt(subject, topic)
            assertTrue(prompt.contains("PRIORITIZED GUIDELINE LIBRARY"))
        }

        // Verify international-first source tier ranking and retrieval priority
        assertEquals(GuidelineSourceTier.INTERNATIONAL_AUTHORITY, GuidelineReferenceRegistry.classifySourceTier("WHO_TB_Handbook_2024.pdf"))
        assertEquals(GuidelineSourceTier.SPECIALTY_SOCIETY, GuidelineReferenceRegistry.classifySourceTier("ATLS_11th_Edition.pdf"))
        assertEquals(GuidelineSourceTier.MAJOR_TEXTBOOK, GuidelineReferenceRegistry.classifySourceTier("Harrisons_21st_Ed.pdf"))
        assertEquals(GuidelineSourceTier.LOCAL_NATIONAL, GuidelineReferenceRegistry.classifySourceTier("Ethiopian_STG_2021.pdf"))

        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.sourceDocumentDao().insert(SourceDocumentEntity("s_text", "Harrisons_21st_Ed.pdf", "application/pdf", 100, "/tmp/h.pdf", 1000L))
            db.sourceDocumentDao().insert(SourceDocumentEntity("s_stg", "Ethiopian_STG_2021.pdf", "application/pdf", 100, "/tmp/e.pdf", 1000L))
            db.sourceChunkDao().insertAll(
                listOf(
                    SourceChunkEntity(sourceId = "s_text", pageNumber = 10, chunkIndex = 0, text = "DKA initial fluid resuscitation and potassium monitoring."),
                    SourceChunkEntity(sourceId = "s_stg", pageNumber = 55, chunkIndex = 0, text = "DKA initial fluid resuscitation and potassium monitoring.")
                )
            )
            val retrieved = SourceLibraryRetriever.fromDatabase(db).retrieveForQuestion("DKA fluid resuscitation", topLimit = 2)
            assertEquals(2, retrieved.chunks.size)
            assertEquals("Harrisons_21st_Ed.pdf", retrieved.chunks.first().sourceName)
        } finally {
            db.close()
        }
    }

    @Test
    fun caseAnalysis_missingVitalsAndWeight_blocksFabricatedCtasScoreAndWarnsCleanly() {
        val sparseCase = "A 45-year-old woman presents with abdominal pain and fever for 2 days."
        val badReport = CaseAnalysisReport(
            triageAndRedFlags = "Urgent evaluation for abdominal sepsis.",
            history = "Pain onset 2 days ago, fever.",
            examinationWithVitals = "Vital signs not provided in submitted case.",
            differential = "Acute appendicitis vs cholecystitis vs PID.",
            investigationsInTiers = "Tier 1: CBC, lactate, pelvic/abdominal ultrasound.",
            severityClassification = "CTAS 2 — urgent care required.",
            managementPhasesWithTimeTargets = "Give gentamicin 5 mg/kg IV once daily [CHECK].",
            documentationSummary = "45F fever and abdominal pain; vitals and weight missing."
        )
        val result = ClinicalAmbiguityEngine.analyzeCaseReport(sparseCase, badReport)
        assertTrue(result.validatedReport.severityClassification.contains(ClinicalAmbiguityEngine.INSUFFICIENT_SEVERITY_STATEMENT))
        assertTrue(result.validatedReport.missingVariablesNote.contains("vital signs", ignoreCase = true))
        assertTrue(result.validatedReport.missingVariablesNote.contains("patient weight", ignoreCase = true))
        assertEquals(AmbiguityStatus.INSUFFICIENT_INFORMATION, result.validatedReport.ambiguityStatus)

        composeRule.setContent {
            MedMasteryTheme {
                CaseAnalysisPanel(
                    analysisState = com.example.data.model.CaseAnalysisUiState.Result(result.validatedReport),
                    remainingToday = 4,
                    activeSubject = SubjectTrack.SURGERY,
                    isTestBlockActive = false,
                    onAnalyzeCase = {}
                )
            }
        }
        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_clinical_status_banner"))
        composeRule.onNodeWithTag("tutor_case_clinical_status_banner", useUnmergedTree = true).assertExists()
    }

    // --- BACKWARD-COMPATIBLE CODEC & VALIDATION/FALLBACK PIPELINE ---

    @Test
    fun tutorCaseCodec_parsesLegacyRowsCleanly_andRoundTripsNewMetadata() {
        val legacyJson = """
            {
              "mode": "DRILL",
              "subjectTrackId": "internal_medicine",
              "examTrackLabel": "ERMP 2027",
              "diagnosisAndMechanism": "Acute asthma exacerbation.",
              "distractorEliminations": [{"letter": "A", "whenCorrect": "Stable COPD"}],
              "threeWayDiscrimination": "Initial SABA + O2; next systemic steroids.",
              "doseAndMonitoring": "Salbutamol 2.5-5 mg nebulized [CHECK].",
              "pearl": "Silent chest is an ominous red flag.",
              "guidelineSource": "GINA 2024"
            }
        """.trimIndent()
        val legacyDetails = TutorCaseCodec.parseDrillDetails(legacyJson)
        assertNotNull(legacyDetails)
        legacyDetails!!
        assertEquals(QuestionIntent.UNSPECIFIED, legacyDetails.questionIntent)
        assertEquals(ReasoningLevel.THIRD_ORDER, legacyDetails.reasoningLevel)
        assertEquals(AmbiguityStatus.VALID_SINGLE_BEST_ANSWER, legacyDetails.ambiguityStatus)
        assertTrue(legacyDetails.isClinicallyVerified)
        assertFalse(legacyDetails.isGroundingFallback)

        val modernDrill = baseTbDrill(
            id = "tb_roundtrip",
            stem = "A 31-year-old woman (weight 54 kg) has cough and upper-lobe cavitation. Which diagnostic test confirms TB?",
            leadIn = "Which diagnostic test confirms TB?",
            intent = QuestionIntent.INVESTIGATION,
            correctOption = "D",
            reasoningLevel = ReasoningLevel.FOURTH_ORDER
        ).copy(
            ambiguityStatus = AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION,
            isGroundingFallback = true,
            isClinicallyVerified = false,
            clinicalValidationWarnings = listOf("Live search unavailable.")
        )
        val encoded = TutorCaseCodec.fromDrillCase(modernDrill, createdAt = fixedNowMillis)
        val decoded = TutorCaseCodec.parseDrillDetails(encoded.fullResponseJson)!!
        assertEquals(QuestionIntent.INVESTIGATION, decoded.questionIntent)
        assertEquals(ReasoningLevel.FOURTH_ORDER, decoded.reasoningLevel)
        assertEquals(AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION, decoded.ambiguityStatus)
        assertTrue(decoded.isGroundingFallback)
        assertFalse(decoded.isClinicallyVerified)
        assertEquals(2, decoded.distractorDetails.size)
        assertEquals("Live search unavailable.", decoded.clinicalValidationWarnings.single())

        // Legacy entity export to QBank remains compatible
        val legacyEntity = TutorCaseEntity(
            id = "legacy_1",
            mode = TutorCaseMode.DRILL,
            topic = "Asthma",
            stemOrCase = "A 24-year-old woman presents with acute wheezing and RR 28.",
            optionsJson = """[{"letter":"A","text":"Wait"},{"letter":"B","text":"Inhaled SABA"},{"letter":"C","text":"Oral beta-blocker"},{"letter":"D","text":"Discharge"},{"letter":"E","text":"Sedation"}]""",
            answerLetter = "B",
            fullResponseJson = legacyJson,
            createdAt = fixedNowMillis,
            savedToQbank = false
        )
        val batchJson = TutorCaseCodec.toAdapterBatchJson(legacyEntity)
        assertTrue(batchJson.contains("\"correct\":\"B\""))
    }

    @Test
    fun clinicalValidationPipeline_performsSingleRepairPass_andAnnotatesFallback() = runBlocking {
        var repairInvocations = 0
        val broken = baseTbDrill(
            id = "tb_broken",
            stem = "A 40-year-old man has productive cough, fever, and upper-lobe cavitation.",
            leadIn = "",
            correctOption = "A"
        )
        val repaired = baseTbDrill(
            id = "tb_repaired",
            stem = "A 40-year-old man (weight 65 kg) has productive cough, fever, and upper-lobe cavitation. What is the most appropriate next diagnostic test?",
            leadIn = "What is the most appropriate next diagnostic test?",
            intent = QuestionIntent.INVESTIGATION,
            correctOption = "D"
        )

        val outcome = ClinicalValidationPipeline.executeDrillWithValidationAndRepair(
            initialRawJson = "initial",
            initialGroundingSources = emptyList(),
            usedFallback = true,
            parseJsonToCase = { json, sources, isFallback ->
                val base = if (json == "initial") broken else repaired
                base.copy(groundingSources = sources, isGroundingFallback = isFallback)
            },
            repairCall = {
                repairInvocations++
                "repaired" to emptyList()
            }
        )

        assertEquals(1, repairInvocations)
        assertEquals("What is the most appropriate next diagnostic test?", outcome.questionLeadIn)
        assertEquals(AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION, outcome.ambiguityStatus)
        assertTrue(outcome.isGroundingFallback)
        assertFalse(outcome.isClinicallyVerified)
        assertTrue(outcome.ambiguityReason.contains("Search grounding unavailable", ignoreCase = true))
    }

    @Test
    fun interactiveSocraticDirective_enforcesEightStagesAndOneQuestionRule() {
        val systemPrompt = ClinicalReasoningPolicy.buildSocraticMentorSystemInstruction()
        assertTrue(systemPrompt.contains("8 stages"))
        assertTrue(systemPrompt.contains("Ask ONE meaningful clinical question at a time"))
        val directive = ClinicalReasoningPolicy.buildSocraticInteractiveTurnDirective(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.ERMP_2027,
            userMessage = "Walk me through a septic shock case"
        )
        assertTrue(directive.contains("Surviving Sepsis Campaign"))
        assertTrue(directive.contains("ONE focused Socratic question at a time"))
        assertTrue(systemPrompt.contains("UNIFIED CLINICAL REASONING POLICY"))
        assertTrue(MedAiService().buildSocraticDrillPrompt("TB", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.ERMP_2027).contains("PRIORITIZED GUIDELINE LIBRARY"))
    }
}
