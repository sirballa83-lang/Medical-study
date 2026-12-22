package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.MedAiService
import com.example.data.local.AskQuotaStore
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.SourceChunkEntity
import com.example.data.local.SourceDocumentEntity
import com.example.data.local.SourceLibraryRetriever
import com.example.data.local.TutorStudioCoordinator
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.ExamTrack
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.data.model.formatTutorSourceLabel
import com.example.ui.components.CaseAnalysisPanel
import com.example.ui.components.SocraticDrillPanel
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SocraticDrillAndCaseLibraryTest {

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

    private fun createInMemoryDb(): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun sampleDrillCase(
        id: String = "drill_lib_1",
        topic: String = "STEMI aspirin loading",
        librarySourceCount: Int = 0,
        libraryContextBlock: String = ""
    ): SocraticDrillCase = SocraticDrillCase(
        id = id,
        topic = topic,
        subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
        examTrack = ExamTrack.USMLE_STEP_3,
        stem = "A 58-year-old man presents with crushing substernal chest pain for 45 minutes. ECG shows ST elevations in V2-V5. What is the immediate antiplatelet step?",
        options = listOf(
            SocraticDrillOption("A", "Wait for serial troponins"),
            SocraticDrillOption("B", "Give chewed aspirin 300 mg immediately [CHECK]"),
            SocraticDrillOption("C", "Start oral warfarin"),
            SocraticDrillOption("D", "Order outpatient stress test"),
            SocraticDrillOption("E", "Discharge with NSAIDs")
        ),
        correctOption = "B",
        diagnosisAndMechanism = "Acute anterior STEMI requiring immediate COX-1 inhibition.",
        distractorEliminations = listOf(
            SocraticDistractorNote("A", "Correct in stable low-risk chest pain with normal ECG."),
            SocraticDistractorNote("C", "Correct for chronic LV thrombus anticoagulation, not acute antiplatelet load."),
            SocraticDistractorNote("D", "Correct for stable angina workup."),
            SocraticDistractorNote("E", "Correct in uncomplicated musculoskeletal chest pain.")
        ),
        threeWayDiscrimination = "Initial step: chewed aspirin + ECG. Next best step: reperfusion (PCI/fibrinolysis). Confirmatory test: 12-lead ECG.",
        doseAndMonitoring = "Aspirin 300 mg chewed loading dose [CHECK]; monitor bleeding.",
        pearl = "Chewed non-enteric aspirin acts rapidly in acute STEMI.",
        guidelineSource = "Ethiopian STG 2021",
        librarySourceCount = librarySourceCount,
        libraryContextBlock = libraryContextBlock
    )

    private fun sampleCaseReport(
        librarySourceCount: Int = 0,
        libraryContextBlock: String = ""
    ): CaseAnalysisReport = CaseAnalysisReport(
        triageAndRedFlags = "Immediate resuscitation triage; chest pain with ST elevation [HIGH].",
        history = "Onset 45 min ago, radiation to left arm, bleeding contraindications.",
        examinationWithVitals = "BP 108/70, HR 96, SpO2 95% [CHECK].",
        differential = "Anterior STEMI vs aortic dissection vs pericarditis.",
        investigationsInTiers = "Tier 1: 12-lead ECG. Tier 2: troponin, CBC, BMP. Tier 3: echo.",
        severityClassification = "High-risk acute coronary syndrome (Ethiopian STG 2021).",
        managementPhasesWithTimeTargets = "0-10 min [CHECK]: chewed aspirin 300 mg, dual antiplatelet & reperfusion pathway.",
        documentationSummary = "58M acute anterior STEMI; chewed aspirin given; reperfusion activated.",
        guidelineNotes = "Ethiopian STG 2021",
        librarySourceCount = librarySourceCount,
        libraryContextBlock = libraryContextBlock
    )

    @Test
    fun drill_withMatchingChunks_passesLabelledBlockAndNoDiagnosisRule_andUsesTop5SameSourceLimit() = runBlocking {
        val db = createInMemoryDb()
        try {
            val stgDoc = SourceDocumentEntity(
                id = "src_stg",
                name = "Ethiopian_STG_2021.pdf",
                mimeType = "application/pdf",
                sizeBytes = 2048L,
                storedPath = "/tmp/stg.pdf",
                importedAt = 1000L
            )
            val otherDoc = SourceDocumentEntity(
                id = "src_other",
                name = "Dermatology_Notes.pdf",
                mimeType = "application/pdf",
                sizeBytes = 1024L,
                storedPath = "/tmp/derm.pdf",
                importedAt = 1000L
            )
            db.sourceDocumentDao().insert(stgDoc)
            db.sourceDocumentDao().insert(otherDoc)

            // 6 matching chunks + 1 same-source context chunk + 1 unrelated doc chunk
            db.sourceChunkDao().insertAll(
                listOf(
                    SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 40, chunkIndex = 0, text = "STEMI aspirin 300 mg chewed loading dose [CHECK]."),
                    SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 41, chunkIndex = 0, text = "STEMI aspirin plus clopidogrel dual antiplatelet regimen."),
                    SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 42, chunkIndex = 0, text = "STEMI reperfusion fibrinolysis window with aspirin."),
                    SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 43, chunkIndex = 0, text = "STEMI discharge maintenance aspirin 75-100 mg."),
                    SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 44, chunkIndex = 0, text = "STEMI aspirin contraindication bleeding check."),
                    SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 45, chunkIndex = 0, text = "STEMI long-term aspirin secondary prevention."),
                    SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 46, chunkIndex = 0, text = "Post-MI ward recovery ACE inhibitor monitoring."),
                    SourceChunkEntity(sourceId = otherDoc.id, pageNumber = 8, chunkIndex = 0, text = "Psoriasis topical corticosteroid regimen.")
                )
            )

            val capturedContexts = mutableListOf<String?>()
            val coordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { _, _, _ -> sampleDrillCase() },
                analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
                sourceLibraryRetriever = SourceLibraryRetriever.fromDatabase(db),
                generateDrillCaseWithLibraryCall = { topic, _, _, libraryContext ->
                    capturedContexts.add(libraryContext)
                    sampleDrillCase(topic = topic)
                }
            )

            coordinator.startOrNextDrill(
                topic = "STEMI aspirin",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )

            assertEquals(1, capturedContexts.size)
            val libCtx = capturedContexts.single()
            assertNotNull(libCtx)
            libCtx!!
            assertTrue(libCtx.contains("Ethiopian_STG_2021.pdf"))
            assertTrue(libCtx.contains("Page: 40"))
            assertTrue(libCtx.contains("Page: 46"))
            assertEquals(5, Regex("Match: TOP_5").findAll(libCtx).count())
            assertFalse(libCtx.contains("Dermatology_Notes.pdf"))

            val builtPrompt = MedAiService().buildSocraticDrillPrompt(
                topic = "STEMI aspirin",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                libraryContext = libCtx
            )
            assertTrue(builtPrompt.contains("LIBRARY CONTEXT:"))
            assertTrue(builtPrompt.contains("Ethiopian_STG_2021.pdf"))
            assertTrue(builtPrompt.contains("Page: 40"))
            assertTrue(builtPrompt.contains("Cite the source name and page for each claim that comes from this block."))
            assertTrue(builtPrompt.contains("Do not name the diagnosis or the answer in the stem."))

            val presenting = coordinator.drillState.value as SocraticDrillUiState.Presenting
            assertEquals(1, presenting.drillCase.librarySourceCount)
            assertTrue(presenting.drillCase.libraryContextBlock.contains("Ethiopian_STG_2021.pdf · p. 40"))
        } finally {
            db.close()
        }
    }

    @Test
    fun drill_withNoMatchingChunksOrEmptyLibrary_sendsUnchangedPrompt() = runBlocking {
        val aiService = MedAiService()
        val baselinePrompt = aiService.buildSocraticDrillPrompt(
            topic = "Quantum zebrafish fever",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            libraryContext = null
        )
        assertFalse(baselinePrompt.contains("LIBRARY CONTEXT:"))
        assertFalse(baselinePrompt.contains("Cite the source name and page for each claim that comes from this block."))

        // 1) Empty library
        val emptyDb = createInMemoryDb()
        try {
            val capturedEmpty = mutableListOf<String?>()
            val emptyCoordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { _, _, _ -> sampleDrillCase() },
                analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
                sourceLibraryRetriever = SourceLibraryRetriever.fromDatabase(emptyDb),
                generateDrillCaseWithLibraryCall = { topic, subject, exam, libraryContext ->
                    capturedEmpty.add(libraryContext)
                    assertEquals(
                        baselinePrompt,
                        aiService.buildSocraticDrillPrompt(topic, subject, exam, libraryContext)
                    )
                    sampleDrillCase(topic = topic)
                }
            )
            emptyCoordinator.startOrNextDrill(
                topic = "Quantum zebrafish fever",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )
            assertEquals(1, capturedEmpty.size)
            assertNull(capturedEmpty.single())
            val emptyPresenting = emptyCoordinator.drillState.value as SocraticDrillUiState.Presenting
            assertEquals(0, emptyPresenting.drillCase.librarySourceCount)
            assertEquals("", emptyPresenting.drillCase.libraryContextBlock)
        } finally {
            emptyDb.close()
        }

        // 2) Populated library with no matching chunks
        val populatedDb = createInMemoryDb()
        try {
            val doc = SourceDocumentEntity(
                id = "src_pna",
                name = "Pneumonia_Guide.pdf",
                mimeType = "application/pdf",
                sizeBytes = 512L,
                storedPath = "/tmp/pna.pdf",
                importedAt = 1000L
            )
            populatedDb.sourceDocumentDao().insert(doc)
            populatedDb.sourceChunkDao().insertAll(
                listOf(
                    SourceChunkEntity(
                        sourceId = doc.id,
                        pageNumber = 12,
                        chunkIndex = 0,
                        text = "Community acquired pneumonia empiric amoxicillin therapy."
                    )
                )
            )
            val capturedNoMatch = mutableListOf<String?>()
            val noMatchCoordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { _, _, _ -> sampleDrillCase() },
                analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
                sourceLibraryRetriever = SourceLibraryRetriever.fromDatabase(populatedDb),
                generateDrillCaseWithLibraryCall = { topic, subject, exam, libraryContext ->
                    capturedNoMatch.add(libraryContext)
                    assertEquals(
                        baselinePrompt,
                        aiService.buildSocraticDrillPrompt(topic, subject, exam, libraryContext)
                    )
                    sampleDrillCase(topic = topic)
                }
            )
            noMatchCoordinator.startOrNextDrill(
                topic = "Quantum zebrafish fever",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )
            assertEquals(1, capturedNoMatch.size)
            assertNull(capturedNoMatch.single())
            val noMatchPresenting = noMatchCoordinator.drillState.value as SocraticDrillUiState.Presenting
            assertEquals(0, noMatchPresenting.drillCase.librarySourceCount)
            assertEquals("", noMatchPresenting.drillCase.libraryContextBlock)
        } finally {
            populatedDb.close()
        }
    }

    @Test
    fun caseAnalysis_withMatchingChunksVsEmptyOrNoMatch_matchesSameRules() = runBlocking {
        val aiService = MedAiService()
        val caseText = "A 62-year-old man presents with acute STEMI and hypotension after 1 hour of chest pain."
        val unmatchedCase = "A 29-year-old astronaut presents with quantum zebrafish fever on Mars."
        val baselineUnmatchedPrompt = aiService.buildCaseAnalysisPrompt(
            caseText = unmatchedCase,
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            libraryContext = null
        )
        assertFalse(baselineUnmatchedPrompt.contains("LIBRARY CONTEXT:"))

        val db = createInMemoryDb()
        try {
            val emptyCoordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { _, _, _ -> sampleDrillCase() },
                analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
                sourceLibraryRetriever = SourceLibraryRetriever.fromDatabase(db),
                analyzeCaseWithLibraryCall = { text, subject, exam, libraryContext ->
                    assertNull(libraryContext)
                    assertEquals(
                        baselineUnmatchedPrompt,
                        aiService.buildCaseAnalysisPrompt(text, subject, exam, libraryContext)
                    )
                    sampleCaseReport()
                }
            )
            emptyCoordinator.analyzeCase(
                caseText = unmatchedCase,
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )
            val emptyResult = emptyCoordinator.caseAnalysisState.value as CaseAnalysisUiState.Result
            assertEquals(0, emptyResult.report.librarySourceCount)
            assertEquals("", emptyResult.report.libraryContextBlock)

            val doc1 = SourceDocumentEntity("src_1", "Ethiopian_STG_2021.pdf", "application/pdf", 1024L, "/tmp/1.pdf", 1000L)
            val doc2 = SourceDocumentEntity("src_2", "Cardiology_Handbook.pdf", "application/pdf", 1024L, "/tmp/2.pdf", 1000L)
            db.sourceDocumentDao().insert(doc1)
            db.sourceDocumentDao().insert(doc2)
            db.sourceChunkDao().insertAll(
                listOf(
                    SourceChunkEntity(sourceId = doc1.id, pageNumber = 40, chunkIndex = 0, text = "STEMI hypotension requires immediate resuscitation and chewed aspirin."),
                    SourceChunkEntity(sourceId = doc2.id, pageNumber = 15, chunkIndex = 0, text = "Acute STEMI chest pain with hypotension suggests cardiogenic shock.")
                )
            )

            val capturedCaseContexts = mutableListOf<String?>()
            val populatedCoordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { _, _, _ -> sampleDrillCase() },
                analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
                sourceLibraryRetriever = SourceLibraryRetriever.fromDatabase(db),
                analyzeCaseWithLibraryCall = { _, _, _, libraryContext ->
                    capturedCaseContexts.add(libraryContext)
                    sampleCaseReport()
                }
            )

            populatedCoordinator.analyzeCase(
                caseText = caseText,
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )
            val libCtx = capturedCaseContexts.single()
            assertNotNull(libCtx)
            libCtx!!
            assertTrue(libCtx.contains("Ethiopian_STG_2021.pdf"))
            assertTrue(libCtx.contains("Cardiology_Handbook.pdf"))

            val casePrompt = aiService.buildCaseAnalysisPrompt(
                caseText = caseText,
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                libraryContext = libCtx
            )
            assertTrue(casePrompt.contains("LIBRARY CONTEXT:"))
            assertTrue(casePrompt.contains("Cite the source name and page for each claim that comes from this block."))

            val matchedResult = populatedCoordinator.caseAnalysisState.value as CaseAnalysisUiState.Result
            assertEquals(2, matchedResult.report.librarySourceCount)
            assertTrue(matchedResult.report.libraryContextBlock.contains("Ethiopian_STG_2021.pdf · p. 40"))

            // No-match case with populated library
            val noMatchCaptured = mutableListOf<String?>()
            val noMatchCoordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { _, _, _ -> sampleDrillCase() },
                analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
                sourceLibraryRetriever = SourceLibraryRetriever.fromDatabase(db),
                analyzeCaseWithLibraryCall = { text, subject, exam, libraryContext ->
                    noMatchCaptured.add(libraryContext)
                    assertEquals(
                        baselineUnmatchedPrompt,
                        aiService.buildCaseAnalysisPrompt(text, subject, exam, libraryContext)
                    )
                    sampleCaseReport()
                }
            )
            noMatchCoordinator.analyzeCase(
                caseText = unmatchedCase,
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = fixedNowMillis
            )
            assertNull(noMatchCaptured.single())
            val noMatchResult = noMatchCoordinator.caseAnalysisState.value as CaseAnalysisUiState.Result
            assertEquals(0, noMatchResult.report.librarySourceCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun sourceLabels_showLibraryCountOrModelOnly_neverWebOnly() {
        assertEquals("Model only", formatTutorSourceLabel(0))
        assertEquals("Library: 1 sources", formatTutorSourceLabel(1))
        assertEquals("Library: 2 sources", formatTutorSourceLabel(2))
        assertFalse(formatTutorSourceLabel(0).contains("Web only", ignoreCase = true))
        assertFalse(formatTutorSourceLabel(2).contains("Web only", ignoreCase = true))
    }

    @Test
    fun drillPanel_hidesGuidelineNotesAndLibraryBlockDuringActiveTestBlock_andShowsAfterSubmission() {
        var isTestBlockActive by mutableStateOf(true)
        var drillCase by mutableStateOf(
            sampleDrillCase(
                librarySourceCount = 2,
                libraryContextBlock = "Ethiopian_STG_2021.pdf · p. 40\nAspirin 300 mg chewed."
            )
        )

        composeRule.setContent {
            MedMasteryTheme {
                SocraticDrillPanel(
                    drillState = SocraticDrillUiState.Presenting(
                        drillCase = drillCase,
                        selectedOption = "B",
                        wrongAnswerLogged = false
                    ),
                    remainingToday = 9,
                    activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                    isTestBlockActive = isTestBlockActive,
                    onStartOrNext = {},
                    onSelectOption = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Active Test block: guideline notes and library block must be hidden
        composeRule.onAllNodesWithTag("tutor_drill_guideline_notes").assertCountEquals(0)
        composeRule.onAllNodesWithTag("tutor_drill_library_block").assertCountEquals(0)
        composeRule.onAllNodesWithTag("tutor_drill_source_label").assertCountEquals(0)

        // After submission: label, guideline notes, and library block are shown
        isTestBlockActive = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutor_drill_list").performScrollToNode(hasTestTag("tutor_drill_explanation_card"))
        composeRule.onNodeWithTag("tutor_drill_source_label", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Library: 2 sources", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tutor_drill_guideline_notes", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tutor_drill_library_block", useUnmergedTree = true).assertExists()

        // Model only label when 0 sources
        drillCase = sampleDrillCase(librarySourceCount = 0, libraryContextBlock = "")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Model only", useUnmergedTree = true).assertExists()
        composeRule.onAllNodesWithTag("tutor_drill_library_block").assertCountEquals(0)
    }

    @Test
    fun caseAnalysisPanel_hidesGuidelineNotesAndLibraryBlockDuringActiveTestBlock_andShowsAfterSubmission() {
        var isTestBlockActive by mutableStateOf(true)
        var report by mutableStateOf(
            sampleCaseReport(
                librarySourceCount = 2,
                libraryContextBlock = "Ethiopian_STG_2021.pdf · p. 40\nImmediate reperfusion."
            )
        )

        composeRule.setContent {
            MedMasteryTheme {
                CaseAnalysisPanel(
                    analysisState = CaseAnalysisUiState.Result(report),
                    remainingToday = 4,
                    activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                    isTestBlockActive = isTestBlockActive,
                    onAnalyzeCase = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Active Test block: source label shown, guidelineNotes and library block hidden
        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_result_card"))
        composeRule.onNodeWithTag("tutor_case_source_label", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Library: 2 sources", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag("tutor_case_guideline_notes").assertCountEquals(0)
        composeRule.onAllNodesWithTag("tutor_case_library_block").assertCountEquals(0)

        // After submission: guidelineNotes and library block appear
        isTestBlockActive = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_copy_doc_button"))
        composeRule.onNodeWithTag("tutor_case_guideline_notes", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tutor_case_library_block", useUnmergedTree = true).assertExists()

        // Model only label when 0 sources
        report = sampleCaseReport(librarySourceCount = 0, libraryContextBlock = "")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Model only", useUnmergedTree = true).assertExists()
        composeRule.onAllNodesWithTag("tutor_case_library_block").assertCountEquals(0)
    }
}
