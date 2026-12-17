package com.example.ui.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.local.VignetteEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BlockMode
import com.example.data.model.QBankSourceFilter
import com.example.data.model.StudyMode
import com.example.data.model.TestSessionEngine
import com.example.ui.screens.ActiveTestBlockView
import com.example.ui.theme.MedMasteryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VignetteUiStateTest {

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
    fun defaultsAndStudyModeValues_matchSpecification() {
        val state = VignetteUiState()
        assertFalse(state.optionsRevealed)
        assertFalse(state.socraticProbeVisible)
        assertNull(state.selectedOptionIndex)
        assertFalse(state.isOptionLocked)
        assertFalse(state.showRationale)

        val modes = StudyMode.entries
        assertTrue(modes.contains(StudyMode.PRACTICE))
        assertTrue(modes.contains(StudyMode.TEST))
        assertTrue(modes.contains(StudyMode.PROBE))
        assertTrue(modes.contains(BlockMode.PRACTICE))
        assertTrue(modes.contains(BlockMode.TEST))
        assertTrue(modes.contains(BlockMode.PROBE))
    }

    @Test
    fun practiceMode_gatesOptionsThenLocksAndShowsRationaleOnSelection() {
        val initial = VignetteUiState.resetForQuestion(StudyMode.PRACTICE)
        assertFalse(initial.socraticProbeVisible)
        assertFalse(initial.optionsRevealed)

        val revealed = initial.revealOptions()
        assertTrue(revealed.optionsRevealed)
        assertFalse(revealed.isOptionLocked)
        assertFalse(revealed.showRationale)

        val selected = revealed.selectOption(optionIndex = 1, mode = StudyMode.PRACTICE)
        assertEquals(1, selected.selectedOptionIndex)
        assertTrue(selected.isOptionLocked)
        assertTrue(selected.showRationale)
        assertTrue(selected.optionsRevealed)

        val secondAttempt = selected.selectOption(optionIndex = 2, mode = StudyMode.PRACTICE)
        assertEquals(1, secondAttempt.selectedOptionIndex)
        assertTrue(secondAttempt.isOptionLocked)
    }

    @Test
    fun testMode_hidesProbeAndRationaleUntilSubmitted_andAllowsChangingChoice() {
        val initial = VignetteUiState.resetForQuestion(StudyMode.TEST)
        assertFalse(initial.socraticProbeVisible)

        val probeAttemptBeforeSubmit = initial.toggleSocraticProbe(StudyMode.TEST, isSubmitted = false)
        assertFalse(probeAttemptBeforeSubmit.socraticProbeVisible)

        val firstChoice = initial.revealOptions().selectOption(optionIndex = 0, mode = StudyMode.TEST)
        assertEquals(0, firstChoice.selectedOptionIndex)
        assertFalse(firstChoice.isOptionLocked)
        assertFalse(firstChoice.showRationale)

        val changedChoice = firstChoice.selectOption(optionIndex = 3, mode = StudyMode.TEST)
        assertEquals(3, changedChoice.selectedOptionIndex)
        assertFalse(changedChoice.isOptionLocked)
        assertFalse(changedChoice.showRationale)

        val submitted = changedChoice.withBlockSubmitted(StudyMode.TEST)
        assertTrue(submitted.optionsRevealed)
        assertTrue(submitted.isOptionLocked)
        assertTrue(submitted.showRationale)

        val probeAfterSubmit = submitted.toggleSocraticProbe(StudyMode.TEST, isSubmitted = true)
        assertTrue(probeAfterSubmit.socraticProbeVisible)
    }

    @Test
    fun probeMode_andResetForQuestion_showProbeOnlyInProbeMode() {
        val probeReset = VignetteUiState.resetForQuestion(StudyMode.PROBE)
        assertTrue(probeReset.socraticProbeVisible)
        assertFalse(probeReset.optionsRevealed)
        assertNull(probeReset.selectedOptionIndex)
        assertFalse(probeReset.isOptionLocked)
        assertFalse(probeReset.showRationale)

        val practiceReset = VignetteUiState.resetForQuestion(StudyMode.PRACTICE)
        assertFalse(practiceReset.socraticProbeVisible)
        assertFalse(practiceReset.optionsRevealed)
        assertNull(practiceReset.selectedOptionIndex)
        assertFalse(practiceReset.isOptionLocked)
        assertFalse(practiceReset.showRationale)

        val testReset = VignetteUiState.resetForQuestion(StudyMode.TEST)
        assertFalse(testReset.socraticProbeVisible)
        assertFalse(testReset.optionsRevealed)
        assertNull(testReset.selectedOptionIndex)
        assertFalse(testReset.isOptionLocked)
        assertFalse(testReset.showRationale)
    }

    @Test
    fun probeModeActiveBlock_showsProbeBeforeOptions_locksAndResetsOnNext_andSupportsPrev() {
        val v1 = sampleVignette("im_p1", "Acute HF Probe Case")
        val v2 = sampleVignette("im_p2", "DKA Probe Case")
        val initialState = ActiveTestBlockState(
            id = "probe_block_1",
            subjectFilterId = "internal_medicine",
            sourceFilter = QBankSourceFilter.ALL,
            mode = BlockMode.PROBE,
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
        var selectionCalls = 0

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
                            selectionCalls++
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
        composeRule.waitForIdle()

        // Q1 Probe Mode: probe hint visible before options; options gated behind Initialize Logic Matrix
        composeRule.onNodeWithTag("block_probe_hint_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Probe hint for im_p1").assertIsDisplayed()
        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("block_option_A").assertCountEquals(0)

        // Reveal options and select A -> locks all options and reveals 5-phase rationale
        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("block_option_A").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, selectionCalls)
        composeRule.onNodeWithTag("active_block_explanation").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("block_option_A").assertIsNotEnabled()
        composeRule.onNodeWithTag("block_option_B").assertIsNotEnabled()

        // Next question resets options/selection/rationale and keeps probe visible in Probe mode
        composeRule.onNodeWithTag("block_next_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("DKA Probe Case").assertIsDisplayed()
        composeRule.onNodeWithTag("block_probe_hint_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Probe hint for im_p2").assertIsDisplayed()
        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("block_option_A").assertCountEquals(0)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)

        // Previous returns to Q1 cleanly
        composeRule.onNodeWithTag("block_prev_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Acute HF Probe Case").assertIsDisplayed()
        composeRule.onNodeWithTag("active_block_explanation").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testModeActiveBlock_hidesProbeAndRationaleBeforeSubmit_andRevealsAfterSubmit() {
        val v1 = sampleVignette("im_t1", "Unstable AFib Test Case")
        val initialState = ActiveTestBlockState(
            id = "test_block_submit_1",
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
                    onSubmitBlock = {
                        blockState = TestSessionEngine.markSubmitted(blockState)
                    },
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        // Before submit: probe card and rationale are hidden
        composeRule.onAllNodesWithTag("block_probe_card").assertCountEquals(0)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)

        // Reveal options and change selection freely
        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("block_option_A").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("A", lastChosen)

        composeRule.onNodeWithTag("block_option_B").assertIsEnabled().performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("B", lastChosen)
        composeRule.onAllNodesWithTag("block_probe_card").assertCountEquals(0)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)

        // Submit block -> probe card and rationale appear and options lock
        composeRule.onNodeWithTag("submit_block_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("block_probe_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("active_block_explanation").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("block_option_A").assertIsNotEnabled()
        composeRule.onNodeWithTag("block_option_B").assertIsNotEnabled()
    }
}
