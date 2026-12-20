package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.VignetteEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BlockMode
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SubjectTrack
import com.example.data.model.TestBlockTimerState
import com.example.data.model.TestSessionEngine
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.ActiveTestBlockView
import com.example.ui.screens.formatTimerMmSs
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class TestBlockFlickerAndScrollTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun longStemVignette(id: String, title: String): VignetteEntity {
        val repeatedParagraph = buildString {
            repeat(60) { index ->
                append(
                    "Paragraph ${index + 1}: A 58-year-old man presents with progressive dyspnea, " +
                        "orthopnea, bilateral basal crackles, elevated jugular venous pressure, " +
                        "and pitting lower-extremity edema over the past 4 days. Serial vitals " +
                        "remain borderline hypertensive with oxygen saturation 91% on room air.\n\n"
                )
            }
        }
        return VignetteEntity(
            id = id,
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            examTracksCsv = "ERMP_2027,USMLE_2CK",
            confidenceTag = "HIGH",
            title = title,
            clinicalVignette = repeatedParagraph,
            optionA = "Option alpha action",
            optionB = "Option beta action",
            optionC = "Option gamma action",
            optionD = "Option delta action",
            optionE = "Option epsilon action",
            correctOption = "C",
            phase1ProbeHint = "Probe hint for $id",
            phase2DeductiveChain = "Deductive chain for $id",
            phase3DistractorAudit = "A||Why A is wrong\nB||Why B is wrong\nC||Why C is right\nD||Why D is wrong\nE||Why E is wrong",
            phase4RevisionRows = "Feature||Detail",
            ethiopianVsInternational = "ETHIOPIAN_STG",
            phase5SynapseLink = "Synapse link for $id",
            similarConceptFollowup = "Follow-up question for $id"
        )
    }

    private fun makeBlockState(
        mode: BlockMode,
        vignettes: List<VignetteEntity>,
        timerSecondsPerQuestion: Int = 60
    ): ActiveTestBlockState {
        return ActiveTestBlockState(
            id = "flicker_test_${mode.name}",
            subjectFilterId = SubjectTrack.INTERNAL_MEDICINE.id,
            sourceFilter = QBankSourceFilter.ALL,
            mode = mode,
            timerSecondsPerQuestion = timerSecondsPerQuestion,
            questionIds = vignettes.map { it.id },
            shuffledOrders = vignettes.associate { it.id to listOf("A", "B", "C", "D", "E") },
            selectedOptions = emptyMap(),
            timeSpentSeconds = vignettes.associate { it.id to 0 },
            flaggedIds = emptySet(),
            currentIndex = 0,
            remainingSecondsOnCurrent = timerSecondsPerQuestion,
            isSubmitted = false,
            startedAt = 1000L,
            submittedAt = 0L,
            updatedAt = 1000L
        )
    }

    @Test
    fun timerTicks_doNotRecomposeQuestionArea_andKeepFixedTimerWidth() {
        val v1 = longStemVignette("im_timer_1", "Acute HF Timer Isolation")
        val initialState = makeBlockState(BlockMode.TEST, listOf(v1), timerSecondsPerQuestion = 60)
        val timerFlow = MutableStateFlow(TestBlockTimerState.fromBlockState(initialState))
        val questionAreaRecompositions = AtomicInteger(0)

        composeRule.setContent {
            MedMasteryTheme {
                ActiveTestBlockView(
                    blockState = initialState,
                    vignettesById = mapOf(v1.id to v1),
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    onSelectOption = { _, _ -> },
                    onToggleFlag = {},
                    onGoToQuestion = {},
                    onTickTimer = {},
                    onPersistBlockNow = {},
                    onSubmitBlock = {},
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> },
                    timerStateFlow = timerFlow,
                    onQuestionAreaRecomposed = { questionAreaRecompositions.incrementAndGet() }
                )
            }
        }
        composeRule.waitForIdle()

        val initialWidth = composeRule.onNodeWithTag("active_block_timer").getUnclippedBoundsInRoot().run {
            right - left
        }
        val baselineRecompositions = questionAreaRecompositions.get()
        assertTrue("Expected initial composition of question area", baselineRecompositions >= 1)

        // Emit several timer ticks including crossing into the single-digit/urgent range
        val ticks = listOf(
            TestBlockTimerState(remainingSeconds = 59, elapsedSecondsOnCurrent = 1, isTimerEnabled = true, isSubmitted = false),
            TestBlockTimerState(remainingSeconds = 45, elapsedSecondsOnCurrent = 15, isTimerEnabled = true, isSubmitted = false),
            TestBlockTimerState(remainingSeconds = 9, elapsedSecondsOnCurrent = 51, isTimerEnabled = true, isSubmitted = false),
            TestBlockTimerState(remainingSeconds = 8, elapsedSecondsOnCurrent = 52, isTimerEnabled = true, isSubmitted = false)
        )
        ticks.forEach { next ->
            timerFlow.value = next
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithText("00:08 / 00:52", useUnmergedTree = true).assertIsDisplayed()
        val finalWidth = composeRule.onNodeWithTag("active_block_timer").getUnclippedBoundsInRoot().run {
            right - left
        }

        assertEquals("Timer box width must stay fixed as digits change", initialWidth.value, finalWidth.value, 0.5f)
        assertEquals(
            "Question area must not recompose when only the timer StateFlow ticks",
            baselineRecompositions,
            questionAreaRecompositions.get()
        )
    }

    @Test
    fun timerTicks_doNotChangeQuestionScrollPosition() {
        val v1 = longStemVignette("im_scroll_1", "Long Stem Scroll Stability")
        val initialState = makeBlockState(BlockMode.TEST, listOf(v1), timerSecondsPerQuestion = 60)
        val timerFlow = MutableStateFlow(TestBlockTimerState.fromBlockState(initialState))

        composeRule.setContent {
            MedMasteryTheme {
                ActiveTestBlockView(
                    blockState = initialState,
                    vignettesById = mapOf(v1.id to v1),
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    onSelectOption = { _, _ -> },
                    onToggleFlag = {},
                    onGoToQuestion = {},
                    onTickTimer = {},
                    onPersistBlockNow = {},
                    onSubmitBlock = {},
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> },
                    timerStateFlow = timerFlow
                )
            }
        }
        composeRule.waitForIdle()

        val rangeBefore = composeRule.onNodeWithTag("block_question_scroll_area")
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("Expected scrollable long stem (maxValue > 0), got ${rangeBefore.maxValue()}", rangeBefore.maxValue() > 0f)

        composeRule.onNodeWithTag("block_question_scroll_area")
            .performSemanticsAction(SemanticsActions.ScrollBy) { it.invoke(0f, 800f) }
        composeRule.waitForIdle()

        val scrollBefore = composeRule.onNodeWithTag("block_question_scroll_area")
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
        assertTrue("Expected stem scroll position > 0 after scrolling to bottom, got $scrollBefore (max=${rangeBefore.maxValue()})", scrollBefore > 0f)

        // Emit multiple timer ticks
        repeat(5) { step ->
            timerFlow.value = TestBlockTimerState(
                remainingSeconds = 59 - step,
                elapsedSecondsOnCurrent = step + 1,
                isTimerEnabled = true,
                isSubmitted = false
            )
            composeRule.waitForIdle()
        }

        val scrollAfter = composeRule.onNodeWithTag("block_question_scroll_area")
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
        assertEquals("Timer ticks must not move the question scroll position", scrollBefore, scrollAfter, 0.01f)
    }

    @Test
    fun nextButton_resetsQuestionScrollPositionToTop() {
        val v1 = longStemVignette("im_next_1", "Question One Long Stem")
        val v2 = longStemVignette("im_next_2", "Question Two Long Stem")
        val initialState = makeBlockState(BlockMode.TEST, listOf(v1, v2), timerSecondsPerQuestion = 60)
        val timerFlow = MutableStateFlow(TestBlockTimerState.fromBlockState(initialState))

        composeRule.setContent {
            var blockState by remember { mutableStateOf(initialState) }
            MedMasteryTheme {
                ActiveTestBlockView(
                    blockState = blockState,
                    vignettesById = mapOf(v1.id to v1, v2.id to v2),
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    onSelectOption = { _, _ -> },
                    onToggleFlag = {},
                    onGoToQuestion = { targetIdx ->
                        blockState = TestSessionEngine.moveToQuestion(blockState, targetIdx)
                        timerFlow.value = TestBlockTimerState.fromBlockState(blockState)
                    },
                    onTickTimer = {},
                    onPersistBlockNow = {},
                    onSubmitBlock = {},
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> },
                    timerStateFlow = timerFlow
                )
            }
        }
        composeRule.waitForIdle()

        val rangeQ1 = composeRule.onNodeWithTag("block_question_scroll_area")
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("Expected scrollable Q1 stem (maxValue > 0), got ${rangeQ1.maxValue()}", rangeQ1.maxValue() > 0f)

        composeRule.onNodeWithTag("block_question_scroll_area")
            .performSemanticsAction(SemanticsActions.ScrollBy) { it.invoke(0f, 800f) }
        composeRule.waitForIdle()

        val scrolledOnQ1 = composeRule.onNodeWithTag("block_question_scroll_area")
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
        assertTrue("Expected Q1 scroll position > 0 before Next, got $scrolledOnQ1 (max=${rangeQ1.maxValue()})", scrolledOnQ1 > 0f)

        composeRule.onNodeWithTag("block_next_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Question Two Long Stem").assertIsDisplayed()
        val scrollOnQ2 = composeRule.onNodeWithTag("block_question_scroll_area")
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
        assertEquals("Next must reset question scroll position to 0", 0f, scrollOnQ2, 0.01f)
    }

    @Test
    fun optionsAndRationale_preserveLogicMatrixGateLockingAndAntiSpoiler() {
        val v1 = longStemVignette("im_beh_1", "Practice Mode Behavior Q1")
        val v2 = longStemVignette("im_beh_2", "Practice Mode Behavior Q2")
        val initialState = makeBlockState(BlockMode.PRACTICE, listOf(v1, v2), timerSecondsPerQuestion = 0)
        val timerFlow = MutableStateFlow(TestBlockTimerState.fromBlockState(initialState))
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
                        selectionCalls++
                        blockState = TestSessionEngine.selectOption(blockState, vig.id, origOpt)
                        timerFlow.value = TestBlockTimerState.fromBlockState(blockState)
                    },
                    onToggleFlag = {},
                    onGoToQuestion = { targetIdx ->
                        blockState = TestSessionEngine.moveToQuestion(blockState, targetIdx)
                        timerFlow.value = TestBlockTimerState.fromBlockState(blockState)
                    },
                    onTickTimer = {},
                    onPersistBlockNow = {},
                    onSubmitBlock = {},
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> },
                    timerStateFlow = timerFlow
                )
            }
        }
        composeRule.waitForIdle()

        // Initialize Logic Matrix gates options
        composeRule.onNodeWithTag("block_init_logic_matrix").assertIsDisplayed()
        composeRule.onAllNodesWithTag("block_option_A").assertCountEquals(0)

        composeRule.onNodeWithTag("block_init_logic_matrix").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("block_option_A").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertEquals(1, selectionCalls)
        composeRule.onNodeWithTag("block_option_A").assertIsNotEnabled()
        composeRule.onNodeWithTag("block_option_B").assertIsNotEnabled()
        composeRule.onNodeWithTag("active_block_explanation").performScrollTo().assertIsDisplayed()

        // Next resets options gate and hides rationale
        composeRule.onNodeWithTag("block_next_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("block_init_logic_matrix").assertIsDisplayed()
        composeRule.onAllNodesWithTag("block_option_A").assertCountEquals(0)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)
    }

    @Test
    fun formatTimerMmSs_andTimerState_workAsExpected() {
        assertEquals("00:00", formatTimerMmSs(-5))
        assertEquals("00:09", formatTimerMmSs(9))
        assertEquals("01:05", formatTimerMmSs(65))
        assertEquals("12:34", formatTimerMmSs(754))

        val v1 = longStemVignette("im_fmt_1", "Timer State Helper")
        val block = makeBlockState(BlockMode.TEST, listOf(v1), timerSecondsPerQuestion = 90)
        val timerState = TestBlockTimerState.fromBlockState(block)
        assertEquals(90, timerState.remainingSeconds)
        assertEquals(0, timerState.elapsedSecondsOnCurrent)
        assertTrue(timerState.isTimerEnabled)
    }

    @Test
    fun viewModel_tickBlockTimer_updatesTimerFlowWithoutReEmittingActiveBlockState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MedRepository(db, context)
            val prefs = StudyPreferencesStore(context)
            val viewModel = MedMasteryViewModel(
                repository = repo,
                studyPrefsStore = prefs,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "Guest",
                currentUserEmail = ""
            )

            val v1 = longStemVignette("im_vm_1", "VM Timer Tick Check")
            val initialBlock = makeBlockState(BlockMode.TEST, listOf(v1), timerSecondsPerQuestion = 60)
            viewModel.resumeSavedBlock(initialBlock)

            val blockRefBefore = viewModel.activeBlockState.value
            val timerRefBefore = viewModel.activeBlockTimerState.value

            viewModel.tickBlockTimer()
            viewModel.tickBlockTimer()
            viewModel.tickBlockTimer()

            assertSame(
                "Non-expiring ticks must not emit a new ActiveTestBlockState reference",
                blockRefBefore,
                viewModel.activeBlockState.value
            )
            assertNotSame(timerRefBefore, viewModel.activeBlockTimerState.value)
            assertEquals(57, viewModel.activeBlockTimerState.value.remainingSeconds)
            assertEquals(3, viewModel.activeBlockTimerState.value.elapsedSecondsOnCurrent)
        } finally {
            db.close()
        }
    }
}
