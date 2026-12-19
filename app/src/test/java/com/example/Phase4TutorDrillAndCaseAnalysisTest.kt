package com.example

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AskQuotaStore
import com.example.data.local.TutorStudioCoordinator
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BlockMode
import com.example.data.model.CASE_ANALYSIS_PRIVACY_WARNING
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.DAILY_CASE_ANALYSIS_LIMIT
import com.example.data.model.DAILY_SOCRATIC_DRILL_LIMIT
import com.example.data.model.ErrorType
import com.example.data.model.ExamTrack
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.data.model.TEST_BLOCK_CASE_OVERLAP_MESSAGE
import com.example.data.model.TEST_BLOCK_DRILL_OVERLAP_MESSAGE
import com.example.data.model.TEST_BLOCK_SPOILER_BLOCK_MESSAGE
import com.example.data.model.TutorAntiSpoilerGuard
import com.example.data.model.UPTODATE_REPLACEMENT_PHRASE
import com.example.data.model.sanitizeUpToDateReferences
import com.example.ui.AiTaskState
import com.example.ui.components.CaseAnalysisPanel
import com.example.ui.components.SocraticDrillPanel
import com.example.ui.screens.SocraticTutorScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase4TutorDrillAndCaseAnalysisTest {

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

    private fun sampleDrillCase(
        id: String = "case_1",
        topic: String = "Acute Pulmonary Embolism",
        correctOption: String = "B",
        includeUpToDate: Boolean = false
    ): SocraticDrillCase {
        val ref = if (includeUpToDate) "Per UpToDate guidelines" else "ESC PE 2019"
        return SocraticDrillCase(
            id = id,
            topic = topic,
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            stem = "A 56-year-old woman develops sudden dyspnea and pleuritic chest pain 5 days after hip arthroplasty. HR 118, BP 82/50, SpO2 88% on room air. What is the next best step?",
            options = listOf(
                SocraticDrillOption("A", "Order D-dimer assay"),
                SocraticDrillOption("B", "Give IV unfractionated heparin and arrange bedside echocardiography [CHECK]"),
                SocraticDrillOption("C", "Discharge on oral rivaroxaban"),
                SocraticDrillOption("D", "Perform V/Q scan before treatment"),
                SocraticDrillOption("E", "Wait for lower-extremity Doppler ultrasound")
            ),
            correctOption = correctOption,
            diagnosisAndMechanism = "High-risk massive pulmonary embolism causing acute RV pressure overload ($ref) [HIGH].",
            distractorEliminations = listOf(
                SocraticDistractorNote("A", "Correct in low pretest probability outpatient screening."),
                SocraticDistractorNote("C", "Correct in hemodynamically stable low-risk PE."),
                SocraticDistractorNote("D", "Correct when CTPA is contraindicated in a stable patient."),
                SocraticDistractorNote("E", "Correct when evaluating stable DVT suspicion without shock.")
            ),
            threeWayDiscrimination = "Initial step: stabilize ABCs & oxygen. Next best step: empiric anticoagulation/reperfusion assessment. Confirmatory test: CTPA when stable (bedside echo if unstable). Asked for next best step because patient is hypotensive.",
            doseAndMonitoring = "UFH 80 units/kg IV bolus then 18 units/kg/h [CHECK]; monitor aPTT/anti-Xa and bleeding; avoid systemic thrombolysis if active intracranial hemorrhage [HIGH].",
            pearl = "In unstable high-risk PE, stabilize and initiate empiric therapy before transport for CTPA.",
            guidelineSource = "$ref [CHECK]"
        )
    }

    private fun sampleCaseReport(includeUpToDate: Boolean = false): CaseAnalysisReport {
        val ref = if (includeUpToDate) "UpToDate and WHO 2025" else "Ethiopian STG 2021"
        return CaseAnalysisReport(
            triageAndRedFlags = "Immediate ABCDE triage; hypotension and SpO2 < 90% [HIGH] require resuscitation room.",
            history = "Onset, duration, provoking immobility, hemoptysis, bleeding contraindications.",
            examinationWithVitals = "HR 118, BP 82/50, RR 28, SpO2 88% [CHECK]; assess JVP, lung sounds, unilateral leg swelling.",
            differential = "PE (supported by post-op tachycardia/hypoxia); tension pneumothorax (refuted if bilateral breath sounds).",
            investigationsInTiers = "Tier 1: ECG, bedside echo, ABG. Tier 2: troponin, BNP, renal panel. Tier 3: CTPA once stable.",
            severityClassification = "High-risk PE (SBP < 90 mmHg [HIGH], source: $ref).",
            managementPhasesWithTimeTargets = "0-15 min [CHECK]: oxygen, IV access, UFH/thrombolysis eval; 15-60 min: reperfusion & ICU transfer.",
            documentationSummary = "56F post-op day 5 hip arthroplasty with shock and hypoxia; working dx high-risk PE; resuscitation started.",
            guidelineNotes = "Source: $ref (year not verified where omitted)."
        )
    }

    private fun sampleVignette(
        id: String = "vig_pe_1",
        title: String = "Acute Pulmonary Embolism",
        stem: String = "A 56-year-old woman develops sudden dyspnea and pleuritic chest pain 5 days after hip arthroplasty with hypotension."
    ): VignetteEntity = VignetteEntity(
        id = id,
        subjectTrackId = "internal_medicine",
        examTracksCsv = "ERMP 2027,USMLE Step 3",
        confidenceTag = "HIGH",
        title = title,
        clinicalVignette = stem,
        optionA = "D-dimer",
        optionB = "IV UFH and bedside echo",
        optionC = "Oral rivaroxaban",
        optionD = "V/Q scan",
        optionE = "Discharge",
        correctOption = "B",
        phase1ProbeHint = "Think shock stability.",
        phase2DeductiveChain = "Post-op hypotension -> high-risk PE.",
        phase3DistractorAudit = "A||Wrong;;B||CORRECT: Right;;C||Wrong;;D||Wrong;;E||Wrong",
        phase4RevisionRows = "PE||ESC||STG",
        ethiopianVsInternational = "Concordant",
        phase5SynapseLink = "RV overload",
        similarConceptFollowup = "Stable -> CTPA"
    )

    private fun testBlockState(
        mode: BlockMode = BlockMode.TEST,
        isSubmitted: Boolean = false,
        questionIds: List<String> = listOf("vig_pe_1")
    ): ActiveTestBlockState = ActiveTestBlockState(
        id = "block_1",
        subjectFilterId = "internal_medicine",
        sourceFilter = QBankSourceFilter.ALL,
        mode = mode,
        timerSecondsPerQuestion = 60,
        questionIds = questionIds,
        shuffledOrders = questionIds.associateWith { listOf("A", "B", "C", "D", "E") },
        selectedOptions = emptyMap(),
        timeSpentSeconds = emptyMap(),
        flaggedIds = emptySet(),
        currentIndex = 0,
        remainingSecondsOnCurrent = 60,
        isSubmitted = isSubmitted,
        startedAt = fixedNowMillis,
        submittedAt = if (isSubmitted) fixedNowMillis + 1000L else 0L,
        updatedAt = fixedNowMillis
    )

    @Test
    fun quota_stopsEleventhSocraticDrill_andSixthCaseAnalysis() = runBlocking {
        var drillCalls = 0
        var caseCalls = 0
        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { topic, _, _ ->
                drillCalls++
                sampleDrillCase(id = "d_$drillCalls", topic = topic)
            },
            analyzeCaseCall = { _, _, _ ->
                caseCalls++
                sampleCaseReport()
            }
        )

        // 10 drill cases allowed
        repeat(DAILY_SOCRATIC_DRILL_LIMIT) { idx ->
            coordinator.startOrNextDrill(
                topic = "Topic ${idx + 1}",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )
            assertTrue(coordinator.drillState.value is SocraticDrillUiState.Presenting)
        }
        assertEquals(10, drillCalls)
        assertEquals(0, coordinator.drillRemainingToday.value)

        // 11th drill case blocked with no Gemini call
        coordinator.startOrNextDrill(
            topic = "Topic 11",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            nowMillis = fixedNowMillis
        )
        assertEquals(10, drillCalls)
        val drillError = coordinator.drillState.value as SocraticDrillUiState.Error
        assertTrue(drillError.message.contains("Daily limit of 10"))
        assertTrue(drillError.message.contains("No request was sent"))

        // 5 case analyses allowed
        repeat(DAILY_CASE_ANALYSIS_LIMIT) { idx ->
            coordinator.analyzeCase(
                caseText = "De-identified adult case number ${idx + 1} with acute dyspnea and tachycardia.",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )
            assertTrue(coordinator.caseAnalysisState.value is CaseAnalysisUiState.Result)
        }
        assertEquals(5, caseCalls)
        assertEquals(0, coordinator.caseRemainingToday.value)

        // 6th case analysis blocked with no Gemini call
        coordinator.analyzeCase(
            caseText = "De-identified adult case number 6 with acute dyspnea and tachycardia.",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            nowMillis = fixedNowMillis
        )
        assertEquals(5, caseCalls)
        val caseError = coordinator.caseAnalysisState.value as CaseAnalysisUiState.Error
        assertTrue(caseError.message.contains("Daily limit of 5"))
        assertTrue(caseError.message.contains("No request was sent"))
    }

    @Test
    fun noGeminiCall_withoutExplicitUserTap_andInvalidEmptyInputsDoNotCallAi() = runBlocking {
        var sendCalls = 0
        var drillCalls = 0
        var caseCalls = 0

        composeRule.setContent {
            MedMasteryTheme {
                SocraticTutorScreen(
                    messages = emptyList(),
                    verifiedKeys = emptySet(),
                    tutorState = AiTaskState.Idle,
                    selectedExamTrack = ExamTrack.USMLE_STEP_3,
                    onSendPrompt = { _, _, _, _ -> sendCalls++ },
                    onToggleVerified = { _, _ -> },
                    onClearChat = {},
                    onStartOrNextDrill = { _, _ -> drillCalls++ },
                    onSelectDrillOption = {},
                    onAnalyzeCase = { _, _ -> caseCalls++ }
                )
            }
        }

        // Switching across all tabs triggers zero Gemini calls
        composeRule.onNodeWithTag("tutor_mode_tab_drill").performClick()
        composeRule.onNodeWithTag("tutor_mode_tab_case_analysis").performClick()
        composeRule.onNodeWithTag("tutor_mode_tab_chat").performClick()
        assertEquals(0, sendCalls)
        assertEquals(0, drillCalls)
        assertEquals(0, caseCalls)

        // Coordinator guards blank topic / short case text with zero calls
        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { _, _, _ ->
                drillCalls++
                sampleDrillCase()
            },
            analyzeCaseCall = { _, _, _ ->
                caseCalls++
                sampleCaseReport()
            }
        )
        coordinator.startOrNextDrill("   ", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        coordinator.analyzeCase("short text", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        assertEquals(0, drillCalls)
        assertEquals(0, caseCalls)
        assertTrue(coordinator.drillState.value is SocraticDrillUiState.Error)
        assertTrue(coordinator.caseAnalysisState.value is CaseAnalysisUiState.Error)
    }

    @Test
    fun testBlockAntiSpoiler_blocksOverlappingAndActiveTestQueries_andAllowsPracticeOrSubmitted() = runBlocking {
        val peVig = sampleVignette()
        val vigMap = mapOf(peVig.id to peVig)
        var currentBlock: ActiveTestBlockState? = testBlockState(mode = BlockMode.TEST, isSubmitted = false)
        var drillCalls = 0
        var caseCalls = 0

        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { topic, _, _ ->
                drillCalls++
                sampleDrillCase(topic = topic)
            },
            analyzeCaseCall = { _, _, _ ->
                caseCalls++
                sampleCaseReport()
            },
            activeBlockProvider = { currentBlock },
            vignettesByIdProvider = { vigMap }
        )

        // Guard unit checks
        assertTrue(TutorAntiSpoilerGuard.isTestBlockActive(currentBlock))
        assertTrue(TutorAntiSpoilerGuard.matchesActiveTestBlockQuestion("acute pulmonary embolism", currentBlock, vigMap))
        assertTrue(TutorAntiSpoilerGuard.matchesActiveTestBlockQuestion(peVig.clinicalVignette, currentBlock, vigMap))
        assertTrue(TutorAntiSpoilerGuard.matchesActiveTestBlockQuestion("vig_pe_1", currentBlock, vigMap))

        // Overlapping drill blocked with overlap message & 0 calls
        coordinator.startOrNextDrill("Acute Pulmonary Embolism", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        assertEquals(0, drillCalls)
        assertEquals(TEST_BLOCK_DRILL_OVERLAP_MESSAGE, (coordinator.drillState.value as SocraticDrillUiState.Error).message)

        // Non-overlapping drill also blocked while Test block is active
        coordinator.startOrNextDrill("Celiac disease", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        assertEquals(0, drillCalls)
        assertEquals(TEST_BLOCK_SPOILER_BLOCK_MESSAGE, (coordinator.drillState.value as SocraticDrillUiState.Error).message)

        // Overlapping case analysis blocked with overlap message & 0 calls
        coordinator.analyzeCase(peVig.clinicalVignette, SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        assertEquals(0, caseCalls)
        assertEquals(TEST_BLOCK_CASE_OVERLAP_MESSAGE, (coordinator.caseAnalysisState.value as CaseAnalysisUiState.Error).message)

        // Practice mode unlocks calls
        currentBlock = testBlockState(mode = BlockMode.PRACTICE, isSubmitted = false)
        assertFalse(TutorAntiSpoilerGuard.isTestBlockActive(currentBlock))
        coordinator.startOrNextDrill("Celiac disease", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        assertEquals(1, drillCalls)
        assertTrue(coordinator.drillState.value is SocraticDrillUiState.Presenting)

        // If a Test block activates mid-case, selecting an option refuses to reveal answer/verdict
        currentBlock = testBlockState(mode = BlockMode.TEST, isSubmitted = false)
        coordinator.selectDrillOption("A", ErrorType.KNOWLEDGE_GAP, fixedNowMillis)
        assertEquals(TEST_BLOCK_SPOILER_BLOCK_MESSAGE, (coordinator.drillState.value as SocraticDrillUiState.Error).message)

        // Submitted Test block unlocks calls
        currentBlock = testBlockState(mode = BlockMode.TEST, isSubmitted = true)
        assertFalse(TutorAntiSpoilerGuard.isTestBlockActive(currentBlock))
        coordinator.analyzeCase(peVig.clinicalVignette, SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        assertEquals(1, caseCalls)
        assertTrue(coordinator.caseAnalysisState.value is CaseAnalysisUiState.Result)
    }

    @Test
    fun tutorScreen_whenTestBlockActive_showsBannerAndDisablesSend() {
        composeRule.setContent {
            MedMasteryTheme {
                SocraticTutorScreen(
                    messages = emptyList(),
                    verifiedKeys = emptySet(),
                    tutorState = AiTaskState.Idle,
                    selectedExamTrack = ExamTrack.USMLE_STEP_3,
                    isTestBlockActive = true,
                    onSendPrompt = { _, _, _, _ -> },
                    onToggleVerified = { _, _ -> },
                    onClearChat = {}
                )
            }
        }

        composeRule.onNodeWithTag("tutor_test_block_anti_spoiler_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("tutor_send_button").assertIsNotEnabled()
    }

    @Test
    fun drillPanel_hidesExplanationBeforeAnswer_thenShowsOrderedSectionsAndNext_andLogsPipeFormat() = runBlocking {
        val loggedErrors = mutableListOf<WrongAnswerLogEntity>()
        val drillCase = sampleDrillCase(includeUpToDate = true)
        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { _, _, _ -> drillCase },
            analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
            onLogWrongAnswer = { loggedErrors.add(it) }
        )

        coordinator.startOrNextDrill(drillCase.topic, SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        val unansweredState = coordinator.drillState.value as SocraticDrillUiState.Presenting

        // Before selecting an option: stem and A-E shown, verdict & explanation hidden
        composeRule.setContent {
            MedMasteryTheme {
                SocraticDrillPanel(
                    drillState = unansweredState,
                    remainingToday = 9,
                    activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                    isTestBlockActive = false,
                    onStartOrNext = {},
                    onSelectOption = {}
                )
            }
        }

        composeRule.onNodeWithTag("tutor_drill_list").performScrollToNode(hasTestTag("tutor_drill_stem"))
        composeRule.onNodeWithTag("tutor_drill_stem").assertIsDisplayed()
        listOf("A", "B", "C", "D", "E").forEach { letter ->
            composeRule.onNodeWithTag("tutor_drill_list").performScrollToNode(hasTestTag("tutor_drill_option_$letter"))
            composeRule.onNodeWithTag("tutor_drill_option_$letter").assertIsDisplayed()
        }
        composeRule.onAllNodesWithTag("tutor_drill_verdict").assertCountEquals(0)
        composeRule.onAllNodesWithTag("tutor_drill_explanation_card").assertCountEquals(0)

        // Select wrong answer A -> logged in pipe format, UpToDate sanitized
        coordinator.selectDrillOption("A", ErrorType.PREMATURE_CLOSURE, fixedNowMillis)
        assertEquals(1, loggedErrors.size)
        val logged = loggedErrors.first()
        assertEquals("SOCRATIC_DRILL", logged.sourceTag)
        assertEquals("A", logged.userAnswer)
        assertEquals("B", logged.correctAnswer)
        val parts = logged.note.split(" | ")
        assertEquals(7, parts.size)
        assertTrue(parts[0].matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertEquals(SubjectTrack.INTERNAL_MEDICINE.displayName, parts[1])
        assertEquals(drillCase.topic, parts[2])
        assertEquals("A", parts[3])
        assertEquals("B", parts[4])
        assertEquals(ErrorType.PREMATURE_CLOSURE.tag, parts[5])
        assertTrue(parts[6].isNotBlank())

        // Verify exact section order in ordered explanation text
        val formattedCorrect = drillCase.orderedExplanationAfterChoice("B")
        assertTrue(formattedCorrect.startsWith("VERDICT: Correct"))
        val formattedWrong = drillCase.orderedExplanationAfterChoice("A")
        assertTrue(formattedWrong.startsWith("VERDICT: Incorrect"))
        val iVerdict = formattedWrong.indexOf("VERDICT:")
        val iDiag = formattedWrong.indexOf("DIAGNOSIS AND MECHANISM:")
        val iDist = formattedWrong.indexOf("DISTRACTOR ELIMINATION:")
        val iThree = formattedWrong.indexOf("THREE-WAY DISCRIMINATION:")
        val iDose = formattedWrong.indexOf("DOSE AND MONITORING:")
        val iPearl = formattedWrong.indexOf("PEARL:")
        assertTrue(iVerdict < iDiag && iDiag < iDist && iDist < iThree && iThree < iDose && iDose < iPearl)
        assertFalse(formattedWrong.contains("UpToDate", ignoreCase = true))
        assertTrue(formattedWrong.contains(UPTODATE_REPLACEMENT_PHRASE))
    }

    @Test
    fun drillPanel_afterAnswer_rendersVerdictAllSectionsAndNextButton() {
        val answered = SocraticDrillUiState.Presenting(
            drillCase = sampleDrillCase(includeUpToDate = true),
            selectedOption = "A",
            wrongAnswerLogged = true
        )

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

        composeRule.onNodeWithTag("tutor_drill_list").performScrollToNode(hasTestTag("tutor_drill_explanation_card"))
        composeRule.onNodeWithText("VERDICT: Incorrect").assertExists()
        val drillTags = listOf(
            "tutor_drill_verdict",
            "tutor_drill_section_diagnosis",
            "tutor_drill_section_distractors",
            "tutor_drill_section_three_way",
            "tutor_drill_section_dose",
            "tutor_drill_section_pearl",
            "tutor_drill_next_button"
        )
        val drillTops = drillTags.map { tag ->
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).assertExists()
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        }
        for (i in 0 until drillTops.lastIndex) {
            assertTrue("Expected ${drillTags[i]} (${drillTops[i]}) above ${drillTags[i + 1]} (${drillTops[i + 1]})", drillTops[i] < drillTops[i + 1])
        }
        composeRule.onNodeWithText("Next?", useUnmergedTree = true).assertExists()
    }

    @Test
    fun caseAnalysisPanel_showsPrivacyWarningAboveInput_allEightSections_andSanitizesUpToDate() {
        val sanitized = sanitizeUpToDateReferences("Per UpToDate guidelines")
        assertEquals("Per $UPTODATE_REPLACEMENT_PHRASE guidelines", sanitized)

        val report = sampleCaseReport(includeUpToDate = true).sanitized()
        assertFalse(report.toCopyableText().contains("UpToDate", ignoreCase = true))
        assertTrue(report.severityClassification.contains(UPTODATE_REPLACEMENT_PHRASE))

        composeRule.setContent {
            MedMasteryTheme {
                CaseAnalysisPanel(
                    analysisState = CaseAnalysisUiState.Result(report),
                    remainingToday = 4,
                    activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                    isTestBlockActive = false,
                    onAnalyzeCase = {}
                )
            }
        }

        // Exact privacy warning sits above the input field
        composeRule.onNodeWithTag("tutor_case_privacy_warning").assertIsDisplayed()
        composeRule.onNodeWithText(CASE_ANALYSIS_PRIVACY_WARNING, useUnmergedTree = true).assertIsDisplayed()
        val warningBounds = composeRule.onNodeWithTag("tutor_case_privacy_warning").fetchSemanticsNode().boundsInRoot
        val inputBounds = composeRule.onNodeWithTag("tutor_case_input").fetchSemanticsNode().boundsInRoot
        assertTrue(warningBounds.bottom <= inputBounds.top + 1f)

        // All 8 structured sections and copy button are rendered in order
        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_result_card"))
        val caseTags = listOf(
            "case_sec_triage",
            "case_sec_history",
            "case_sec_exam",
            "case_sec_diff",
            "case_sec_inv",
            "case_sec_severity",
            "case_sec_mgmt",
            "case_sec_doc",
            "tutor_case_copy_doc_button"
        )
        val caseTops = caseTags.map { tag ->
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).assertExists()
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        }
        for (i in 0 until caseTops.lastIndex) {
            assertTrue("Expected ${caseTags[i]} (${caseTops[i]}) above ${caseTags[i + 1]} (${caseTops[i + 1]})", caseTops[i] < caseTops[i + 1])
        }
    }
}
