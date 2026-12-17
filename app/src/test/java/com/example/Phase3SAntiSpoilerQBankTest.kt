package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.local.SeedVignetteAndAnkiData
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BlockMode
import com.example.data.model.ExamTrack
import com.example.data.model.QBankSourceFilter
import com.example.data.model.TestSessionEngine
import com.example.ui.AiTaskState
import com.example.ui.screens.ActiveTestBlockView
import com.example.ui.screens.VignetteEngineScreen
import com.example.ui.theme.MedMasteryTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3SAntiSpoilerQBankTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleVignette(id: String, title: String): VignetteEntity = VignetteEntity(
        id = id,
        subjectTrackId = "internal_medicine",
        examTracksCsv = "ERMP 2027,USMLE Step 3",
        confidenceTag = "HIGH",
        title = title,
        clinicalVignette = "Clinical stem for $title.",
        optionA = "Option A for $id",
        optionB = "Option B for $id",
        optionC = "Option C for $id",
        optionD = "Option D for $id",
        optionE = "Option E for $id",
        correctOption = "B",
        phase1ProbeHint = "Probe hint for $id",
        phase2DeductiveChain = "Deductive chain for $id",
        phase3DistractorAudit = "A||Wrong;;B||CORRECT: Right;;C||Wrong;;D||Wrong;;E||Wrong",
        phase4RevisionRows = "Param||Intl||Local",
        ethiopianVsInternational = "Concordant STG note",
        phase5SynapseLink = "Synapse for $id",
        similarConceptFollowup = "Follow-up -> Answer"
    )

    @Test
    fun vignetteCard_hidesOptionsBehindInitializeLogicMatrix_andLocksOptionsAfterAttempt() {
        val v = SeedVignetteAndAnkiData.seedVignettes.first { it.subjectTrackId == "internal_medicine" }
        var selectCalls = 0

        composeRule.setContent {
            var attempts by remember { mutableStateOf<List<VignetteAttemptEntity>>(emptyList()) }
            MedMasteryTheme {
                VignetteEngineScreen(
                    vignettes = listOf(v),
                    attempts = attempts,
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    selectedSubject = null,
                    selectedExamTrack = ExamTrack.USMLE_STEP_3,
                    generatorState = AiTaskState.Idle,
                    activeBlockState = null,
                    resumableTestBlock = null,
                    lastSubmittedResults = null,
                    blockLaunchMessage = null,
                    onSelectSubject = {},
                    onSelectOption = { vig, opt ->
                        selectCalls++
                        attempts = listOf(
                            VignetteAttemptEntity(
                                vignetteId = vig.id,
                                subjectTrackId = vig.subjectTrackId,
                                selectedOption = opt,
                                isCorrect = opt == vig.correctOption
                            )
                        )
                    },
                    onToggleVerified = { _, _ -> },
                    onGenerateVignette = { _, _, _ -> },
                    onClearGeneratorBanner = {},
                    onStartTestBlock = { _, _, _, _, _ -> },
                    onResumeSavedBlock = {},
                    onDiscardSavedBlock = {},
                    onSelectOptionInBlock = { _, _ -> },
                    onToggleFlagInBlock = {},
                    onGoToBlockQuestion = {},
                    onTickBlockTimer = {},
                    onPersistBlockNow = {},
                    onPauseActiveBlock = {},
                    onSubmitActiveBlock = {},
                    onDismissBlockResults = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onNavigateWrongAnswers = {},
                    onNavigateProgress = {}
                )
            }
        }

        // Options hidden initially behind Initialize Logic Matrix button
        composeRule.onNodeWithTag("qbank_list").performScrollToNode(hasTestTag("init_logic_matrix_${v.id}"))
        composeRule.onNodeWithTag("init_logic_matrix_${v.id}").assertIsDisplayed()
        composeRule.onAllNodesWithTag("vignette_${v.id}_opt_A").assertCountEquals(0)

        // Tap Initialize Logic Matrix -> options appear and are enabled
        composeRule.onNodeWithTag("init_logic_matrix_${v.id}").performClick()
        composeRule.onNodeWithTag("qbank_list").performScrollToNode(hasTestTag("vignette_${v.id}_opt_A"))
        composeRule.onNodeWithTag("vignette_${v.id}_opt_A").assertIsEnabled()

        // Selecting option A records attempt, reveals Phases 2-5, and locks all choices
        composeRule.onNodeWithTag("vignette_${v.id}_opt_A").performClick()
        assertEquals(1, selectCalls)
        composeRule.onNodeWithTag("vignette_${v.id}_opt_A").assertIsNotEnabled()
        composeRule.onNodeWithTag("vignette_${v.id}_opt_C").assertIsNotEnabled()
        composeRule.onNodeWithTag("vignette_${v.id}_opt_C").performClick()
        assertEquals(1, selectCalls)
    }

    @Test
    fun practiceBlock_locksOptionOnSelect_revealsRationale_andResetsGateOnNext() {
        val v1 = sampleVignette("im_q1", "Acute Decompensated HF")
        val v2 = sampleVignette("im_q2", "DKA Potassium Threshold")
        val initialState = ActiveTestBlockState(
            id = "practice_block_1",
            subjectFilterId = "internal_medicine",
            sourceFilter = QBankSourceFilter.ALL,
            mode = BlockMode.PRACTICE,
            timerSecondsPerQuestion = 0,
            questionIds = listOf(v1.id, v2.id),
            shuffledOrders = mapOf(
                v1.id to listOf("A", "B", "C", "D", "E"),
                v2.id to listOf("A", "B", "C", "D", "E")
            ),
            selectedOptions = emptyMap(),
            timeSpentSeconds = emptyMap(),
            flaggedIds = emptySet(),
            currentIndex = 0,
            remainingSecondsOnCurrent = 0,
            isSubmitted = false,
            startedAt = 1000L,
            submittedAt = 0L,
            updatedAt = 1000L
        )
        var selectionCount = 0

        composeRule.setContent {
            var blockState by remember { mutableStateOf(initialState) }
            MedMasteryTheme {
                ActiveTestBlockView(
                    blockState = blockState,
                    vignettesById = mapOf(v1.id to v1, v2.id to v2),
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    onSelectOption = { vig, origOpt ->
                        val next = TestSessionEngine.selectOption(blockState, vig.id, origOpt)
                        if (next != blockState) {
                            selectionCount++
                            blockState = next
                        }
                    },
                    onToggleFlag = {},
                    onGoToQuestion = { targetIdx ->
                        blockState = TestSessionEngine.moveToQuestion(blockState, targetIdx)
                    },
                    onTickTimer = {},
                    onPersistBlockNow = {},
                    onSubmitBlock = {},
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> }
                )
            }
        }

        // Q1: options hidden initially until Initialize Logic Matrix is tapped
        composeRule.onNodeWithText("Acute Decompensated HF").assertIsDisplayed()
        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("block_option_A").assertCountEquals(0)

        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().performClick()
        composeRule.onNodeWithTag("block_option_A").performScrollTo().assertIsEnabled()

        // Selecting option A in Practice mode locks options and reveals rationale
        composeRule.onNodeWithTag("block_option_A").performScrollTo().performClick()
        assertEquals(1, selectionCount)
        composeRule.onNodeWithTag("active_block_explanation").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("block_option_A").assertIsNotEnabled()
        composeRule.onNodeWithTag("block_option_B").assertIsNotEnabled()
        composeRule.onNodeWithTag("block_option_B").performClick()
        assertEquals(1, selectionCount)

        // Navigating Next resets optionsRevealed to false for Q2
        composeRule.onNodeWithTag("block_next_button").performClick()
        composeRule.onNodeWithText("DKA Potassium Threshold").assertIsDisplayed()
        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("block_option_A").assertCountEquals(0)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)
    }

    @Test
    fun testBlock_allowsChangingChoiceBeforeSubmit_whileHidingRationale() {
        val v1 = sampleVignette("im_t1", "Unstable AFib Cardioversion")
        val initialState = ActiveTestBlockState(
            id = "test_block_1",
            subjectFilterId = "internal_medicine",
            sourceFilter = QBankSourceFilter.ALL,
            mode = BlockMode.TEST,
            timerSecondsPerQuestion = 60,
            questionIds = listOf(v1.id),
            shuffledOrders = mapOf(v1.id to listOf("A", "B", "C", "D", "E")),
            selectedOptions = emptyMap(),
            timeSpentSeconds = emptyMap(),
            flaggedIds = emptySet(),
            currentIndex = 0,
            remainingSecondsOnCurrent = 60,
            isSubmitted = false,
            startedAt = 1000L,
            submittedAt = 0L,
            updatedAt = 1000L
        )
        var lastChosen: String? = null

        composeRule.setContent {
            var blockState by remember { mutableStateOf(initialState) }
            MedMasteryTheme {
                ActiveTestBlockView(
                    blockState = blockState,
                    vignettesById = mapOf(v1.id to v1),
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    onSelectOption = { vig, origOpt ->
                        lastChosen = origOpt
                        blockState = TestSessionEngine.selectOption(blockState, vig.id, origOpt)
                    },
                    onToggleFlag = {},
                    onGoToQuestion = {},
                    onTickTimer = {},
                    onPersistBlockNow = {},
                    onSubmitBlock = {},
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().performClick()
        composeRule.onNodeWithTag("block_option_A").performScrollTo().performClick()
        assertEquals("A", lastChosen)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)

        // In Test mode (unsubmitted), options stay enabled so answer can still be changed
        composeRule.onNodeWithTag("block_option_B").assertIsEnabled()
        composeRule.onNodeWithTag("block_option_B").performScrollTo().performClick()
        assertEquals("B", lastChosen)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)
    }
}
