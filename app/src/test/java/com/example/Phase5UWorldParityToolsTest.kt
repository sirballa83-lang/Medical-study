package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.VignetteEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BlockMode
import com.example.data.model.LabPanelCategory
import com.example.data.model.LabReferenceCatalog
import com.example.data.model.LabUnitSystem
import com.example.data.model.QBankSourceFilter
import com.example.data.model.StemClauseSplitter
import com.example.data.model.TestSessionEngine
import com.example.ui.components.LabReferenceSheet
import com.example.ui.screens.ActiveTestBlockView
import com.example.ui.theme.MedMasteryTheme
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
class Phase5UWorldParityToolsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun sampleVignette(): VignetteEntity = VignetteEntity(
        id = "uw_parity_1",
        subjectTrackId = "internal_medicine",
        examTracksCsv = "USMLE Step 3,ERMP 2027",
        confidenceTag = "HIGH",
        title = "Acute Dyspnea Case",
        clinicalVignette = "A 62-year-old man arrives with sudden dyspnea. BP is 86/54 mmHg and HR is 122 bpm. SpO2 is 87% on room air.",
        optionA = "Order D-dimer",
        optionB = "Give empiric anticoagulation",
        optionC = "Discharge home",
        optionD = "Obtain outpatient echo",
        optionE = "Check HbA1c",
        correctOption = "B",
        phase1ProbeHint = "Think hemodynamic stability first.",
        phase2DeductiveChain = "Hypotension + hypoxia -> unstable cardiopulmonary emergency.",
        phase3DistractorAudit = "A||Low-risk;;B||CORRECT;;C||Unsafe;;D||Delay;;E||Irrelevant",
        phase4RevisionRows = "PE||ESC||STG",
        ethiopianVsInternational = "Concordant stabilization.",
        phase5SynapseLink = "Unstable PE -> stabilize + empiric therapy",
        similarConceptFollowup = "Stable -> CTPA"
    )

    private fun activeTestBlock(mode: BlockMode = BlockMode.TEST): ActiveTestBlockState =
        ActiveTestBlockState(
            id = "parity_block_1",
            subjectFilterId = "internal_medicine",
            sourceFilter = QBankSourceFilter.ALL,
            mode = mode,
            timerSecondsPerQuestion = 0,
            questionIds = listOf("uw_parity_1"),
            shuffledOrders = mapOf("uw_parity_1" to listOf("A", "B", "C", "D", "E")),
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

    @Test
    fun labUnitSystem_persistsInStudyPreferencesStore_andCatalogHasNoUpToDate() {
        val store1 = StudyPreferencesStore(context)
        assertEquals(LabUnitSystem.CONVENTIONAL, store1.labUnitSystem.value)

        store1.setLabUnitSystem(LabUnitSystem.SI)
        assertEquals(LabUnitSystem.SI, store1.labUnitSystem.value)

        val store2 = StudyPreferencesStore(context)
        assertEquals(LabUnitSystem.SI, store2.labUnitSystem.value)

        assertTrue(LabReferenceCatalog.entries.isNotEmpty())
        assertTrue(LabReferenceCatalog.entries.any { it.tag == "CHECK" })
        LabReferenceCatalog.entries.forEach { entry ->
            assertFalse(entry.name.contains("UpToDate", ignoreCase = true))
            assertFalse(entry.note.contains("UpToDate", ignoreCase = true))
            assertFalse(entry.conventionalRange.isBlank())
            assertFalse(entry.siRange.isBlank())
        }

        val csfOnly = LabReferenceCatalog.filter(LabPanelCategory.CSF, "")
        assertTrue(csfOnly.all { it.category == LabPanelCategory.CSF })
        assertTrue(csfOnly.isNotEmpty())

        val searchGlu = LabReferenceCatalog.filter(LabPanelCategory.ALL, "glucose")
        assertTrue(searchGlu.any { it.id == "glu" })
        assertTrue(searchGlu.any { it.id == "csf_glu" })
    }

    @Test
    fun stemClauseSplitter_splitsClinicalVignetteIntoSentences() {
        val clauses = StemClauseSplitter.splitIntoSegments(sampleVignette().clinicalVignette)
        assertEquals(3, clauses.size)
        assertTrue(clauses[0].contains("62-year-old"))
        assertTrue(clauses[1].contains("86/54"))
        assertTrue(clauses[2].contains("87%"))
    }

    @Test
    fun labReferenceSheet_togglesConventionalAndSiRangesLive() {
        var latestUnit = LabUnitSystem.CONVENTIONAL
        composeRule.setContent {
            var unit by remember { mutableStateOf(LabUnitSystem.CONVENTIONAL) }
            MedMasteryTheme {
                LabReferenceSheet(
                    unitSystem = unit,
                    onSelectUnitSystem = {
                        unit = it
                        latestUnit = it
                    },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("lab_reference_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("lab_row_glu"))
        composeRule.onNodeWithTag("lab_val_glu", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("lab_val_glu", useUnmergedTree = true)
            .assert(androidx.compose.ui.test.hasText("70–99 mg/dL"))

        composeRule.onNodeWithTag("lab_unit_toggle_si").performClick()
        assertEquals(LabUnitSystem.SI, latestUnit)
        composeRule.onNodeWithTag("lab_val_glu", useUnmergedTree = true)
            .assert(androidx.compose.ui.test.hasText("3.9–5.5 mmol/L"))

        composeRule.onNodeWithTag("lab_unit_toggle_conventional").performClick()
        assertEquals(LabUnitSystem.CONVENTIONAL, latestUnit)
        composeRule.onNodeWithTag("lab_val_glu", useUnmergedTree = true)
            .assert(androidx.compose.ui.test.hasText("70–99 mg/dL"))
    }

    @Test
    fun activeTestBlock_supportsStrikeThroughHighlightAndLabsWithoutBreakingTestAntiSpoiler() {
        val v = sampleVignette()
        var selectedOptionCalls = 0
        var lastChosen: String? = null
        var labUnitChangedTo: LabUnitSystem? = null

        composeRule.setContent {
            var blockState by remember { mutableStateOf(activeTestBlock(BlockMode.TEST)) }
            var unit by remember { mutableStateOf(LabUnitSystem.CONVENTIONAL) }
            MedMasteryTheme {
                ActiveTestBlockView(
                    blockState = blockState,
                    vignettesById = mapOf(v.id to v),
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    labUnitSystem = unit,
                    onSelectLabUnitSystem = {
                        unit = it
                        labUnitChangedTo = it
                    },
                    onSelectOption = { vig, origOpt ->
                        selectedOptionCalls++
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

        // Toggle Highlight mode -> tap clause 1 -> Clear highlights chip appears & clears
        composeRule.onNodeWithTag("block_highlight_toggle").performClick()
        composeRule.onNodeWithTag("block_stem_clause_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("block_highlight_clear").assertIsDisplayed().performClick()
        composeRule.onAllNodesWithTag("block_highlight_clear").assertCountEquals(0)

        // Reveal options -> strike through A without selecting A
        composeRule.onNodeWithTag("block_init_logic_matrix").performScrollTo().performClick()
        composeRule.onNodeWithTag("block_strike_A").performScrollTo().performClick()
        assertEquals(0, selectedOptionCalls)
        composeRule.onNodeWithTag("block_strike_clear").assertIsDisplayed()

        // Selecting A directly records choice and clears strike-through chip
        composeRule.onNodeWithTag("block_option_A").performScrollTo().performClick()
        assertEquals(1, selectedOptionCalls)
        assertEquals("A", lastChosen)
        composeRule.onAllNodesWithTag("block_strike_clear").assertCountEquals(0)

        // Anti-spoiler intact in Test mode before submit
        composeRule.onAllNodesWithTag("block_probe_card").assertCountEquals(0)
        composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)

        // Labs button opens sheet and switches Conv -> SI
        composeRule.onNodeWithTag("block_labs_button").performClick()
        composeRule.onNodeWithTag("lab_unit_toggle_si").performClick()
        assertEquals(LabUnitSystem.SI, labUnitChangedTo)
        composeRule.onNodeWithTag("lab_sheet_close_button").performClick()
        composeRule.onNodeWithText("Labs · SI").assertExists()
    }
}
