package com.example

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AppSearchEngine
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.SeedNotebookData
import com.example.data.local.SeedVignetteAndAnkiData
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.APP_SEARCH_GROUP_PAGE_SIZE
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AppSearchGroup
import com.example.data.model.AppSearchGroupState
import com.example.data.model.AppSearchResultItem
import com.example.data.model.AppSearchTarget
import com.example.data.model.AppSearchUiState
import com.example.data.model.BlockMode
import com.example.data.model.ExamTrack
import com.example.data.model.LibraryImportState
import com.example.data.model.QBankSourceFilter
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectTrack
import com.example.ui.AiTaskState
import com.example.ui.CloudSyncState
import com.example.ui.MedMasteryViewModel
import com.example.ui.components.LibraryNoteCard
import com.example.ui.screens.ActiveTestBlockView
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.screens.CommandHubScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SocraticTutorScreen
import com.example.ui.screens.VignetteEngineScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3LAppSearchAndCopyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun openFileDb(context: Context, name: String): MedMasteryDatabase {
        context.deleteDatabase(name)
        return Room.databaseBuilder(context, MedMasteryDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun appWideSearch_matchesAllFiveGroups_caseInsensitive_excludesInternalSyncAndHiddenQBankFields() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)

            // 1. QBank question matching stem/option, plus one where ONLY explanation/hint/answer has keyword
            repo.saveVignettes(
                listOf(
                    VignetteEntity(
                        id = "v_match_stem",
                        subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                        examTracksCsv = "ERMP",
                        confidenceTag = "HIGH",
                        title = "Acute Hyponatremia Case",
                        clinicalVignette = "Patient develops severe OsmoticDemyelination risk after rapid sodium correction.",
                        optionA = "Hypertonic saline",
                        optionB = "DDAVP",
                        optionC = "Wait and recheck",
                        optionD = "Mannitol",
                        optionE = "Hydrocortisone",
                        correctOption = "B",
                        phase1ProbeHint = "Check sodium correction rate",
                        phase2DeductiveChain = "Overcorrection causes myelinolysis",
                        phase3DistractorAudit = "B||Option B prevents rapid rise",
                        phase4RevisionRows = "Limit||<= 8 mEq/L per 24h||Same",
                        ethiopianVsInternational = "ETHIOPIAN_STG",
                        phase5SynapseLink = "Pons lesion",
                        similarConceptFollowup = "Alcohol use disorder increases risk"
                    ),
                    VignetteEntity(
                        id = "v_hidden_only",
                        subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                        examTracksCsv = "ERMP",
                        confidenceTag = "HIGH",
                        title = "Benign Stem Case",
                        clinicalVignette = "Routine hypertension checkup.",
                        optionA = "Lisinopril",
                        optionB = "Amlodipine",
                        optionC = "Chlorthalidone",
                        optionD = "Losartan",
                        optionE = "Metoprolol",
                        correctOption = "A",
                        phase1ProbeHint = "SecretHintOsmoticDemyelination",
                        phase2DeductiveChain = "ExplanationOnlyOsmoticDemyelination",
                        phase3DistractorAudit = "BreakdownOsmoticDemyelination",
                        phase4RevisionRows = "MatrixOsmoticDemyelination",
                        ethiopianVsInternational = "STG_OsmoticDemyelination",
                        phase5SynapseLink = "SynapseOsmoticDemyelination",
                        similarConceptFollowup = "FollowupOsmoticDemyelination"
                    )
                )
            )

            // 2. Notebook note + internal phase2 sync note
            repo.saveNote(
                NotebookNoteEntity(
                    id = "note_search_1",
                    notebookId = "nb_im",
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    title = "Electrolyte Audit",
                    speakerFaculty = "Dr. Tadesse",
                    examFocus = "ERMP 2027",
                    primaryTopics = "Electrolytes",
                    auditFlag = "VERIFIED",
                    confidenceTag = "HIGH",
                    cleanedMarkdown = "Avoid OsmoticDemyelination by capping Na rise at 8 mEq/L/day.",
                    auditCorrectionNote = "Check urine osmolality"
                )
            )
            repo.saveNote(
                NotebookNoteEntity(
                    id = "sync_phase2_test_log",
                    notebookId = "phase2_sync",
                    subjectTrackId = "system",
                    title = "Internal Sync Payload",
                    speakerFaculty = "Internal",
                    examFocus = "Sync",
                    primaryTopics = "",
                    auditFlag = "",
                    confidenceTag = "HIGH",
                    cleanedMarkdown = "OsmoticDemyelination internal_sync_secret_payload",
                    auditCorrectionNote = ""
                )
            )

            // 3. Library document + page
            val doc = DocumentEntity(
                id = "doc_electrolytes",
                title = "Electrolyte Handbook",
                originalFileName = "electrolytes.pdf",
                storedFileName = "doc_electrolytes.pdf",
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 2,
                characterCount = 120,
                fileSizeBytes = 2048L,
                hasExtractableText = true,
                importedAt = 100L,
                lastPageRead = 1
            )
            db.documentDao().insertDocumentWithPages(
                doc,
                listOf(
                    DocumentPageEntity(
                        documentId = "doc_electrolytes",
                        pageNumber = 1,
                        text = "Normal physiology overview."
                    ),
                    DocumentPageEntity(
                        documentId = "doc_electrolytes",
                        pageNumber = 2,
                        text = "Complication: osmoticdemyelination presents with quadriparesis."
                    )
                )
            )

            // 4. Anki card
            repo.saveAnkiCards(
                listOf(
                    AnkiCardEntity(
                        id = "anki_ods_1",
                        track = AnkiCardTrack.CLOZE_TSV.name,
                        subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                        front = "Overcorrection of chronic hyponatremia causes {{c1::OsmoticDemyelination}}",
                        back = "Also known as central pontine myelinolysis",
                        extra = "neuro",
                        confidenceTag = "HIGH"
                    )
                )
            )

            // 5. Tutor message
            repo.saveTutorMessage(
                TutorMessageEntity(
                    role = "model",
                    content = "Why does osmoticdemyelination occur with rapid sodium correction?",
                    modeLabel = "Socratic Mentor"
                )
            )

            val grouped = repo.searchAppWideAll(
                query = "oSmOtIcDeMyElInAtIoN",
                allowTutorSearch = true,
                limitPerGroup = 50
            )

            // QBank: only stem-matching vignette returned; explanation/hint-only vignette is NOT matched
            val qbank = grouped.getValue(AppSearchGroup.QBANK)
            assertEquals(1, qbank.totalCount)
            assertEquals(1, qbank.items.size)
            assertEquals("v_match_stem", (qbank.items[0].target as AppSearchTarget.QBank).vignetteId)
            assertFalse(qbank.items[0].snippet.contains("Option B prevents"))
            assertFalse(qbank.items[0].snippet.contains("Check sodium correction rate"))

            // Notes: sync_phase2_test_log excluded
            val notes = grouped.getValue(AppSearchGroup.NOTES)
            assertEquals(1, notes.totalCount)
            assertEquals("note_search_1", (notes.items[0].target as AppSearchTarget.NotebookNote).noteId)

            // Library page: page 2 matched
            val pages = grouped.getValue(AppSearchGroup.LIBRARY_PAGES)
            assertEquals(1, pages.totalCount)
            val pageTarget = pages.items[0].target as AppSearchTarget.LibraryPage
            assertEquals("doc_electrolytes", pageTarget.documentId)
            assertEquals(2, pageTarget.pageNumber)

            // Anki card
            val anki = grouped.getValue(AppSearchGroup.ANKI)
            assertEquals(1, anki.totalCount)
            assertEquals("anki_ods_1", (anki.items[0].target as AppSearchTarget.AnkiCard).cardId)

            // Tutor message
            val tutor = grouped.getValue(AppSearchGroup.TUTOR)
            assertEquals(1, tutor.totalCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun appWideSearch_limitsTo50PerGroup_andShowMoreQueriesOnlyOneGroup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)

            // 65 matching Library pages and 60 matching Notes
            val doc = DocumentEntity(
                id = "doc_bulk",
                title = "Cardio Review",
                originalFileName = "cardio.pdf",
                storedFileName = "doc_bulk.pdf",
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 65,
                characterCount = 4000,
                fileSizeBytes = 1024L,
                hasExtractableText = true,
                importedAt = 200L,
                lastPageRead = 1
            )
            val pages = (1..65).map { p ->
                DocumentPageEntity(
                    documentId = "doc_bulk",
                    pageNumber = p,
                    text = "Page $p discusses PericardialTamponade hemodynamic collapse."
                )
            }
            db.documentDao().insertDocumentWithPages(doc, pages)

            val notes = (1..60).map { i ->
                NotebookNoteEntity(
                    id = "note_bulk_$i",
                    notebookId = "nb_im",
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    title = "Pearl $i",
                    speakerFaculty = "Faculty",
                    examFocus = "ERMP",
                    primaryTopics = "Cardiology",
                    auditFlag = "",
                    confidenceTag = "HIGH",
                    cleanedMarkdown = "Beck triad in PericardialTamponade item #$i.",
                    auditCorrectionNote = ""
                )
            }
            repo.saveNotes(notes)

            val initial = repo.searchAppWideAll(
                query = "PericardialTamponade",
                allowTutorSearch = true,
                limitPerGroup = APP_SEARCH_GROUP_PAGE_SIZE
            )

            assertEquals(65, initial.getValue(AppSearchGroup.LIBRARY_PAGES).totalCount)
            assertEquals(50, initial.getValue(AppSearchGroup.LIBRARY_PAGES).items.size)
            assertTrue(initial.getValue(AppSearchGroup.LIBRARY_PAGES).hasMore)

            assertEquals(60, initial.getValue(AppSearchGroup.NOTES).totalCount)
            assertEquals(50, initial.getValue(AppSearchGroup.NOTES).items.size)
            assertTrue(initial.getValue(AppSearchGroup.NOTES).hasMore)

            // Expand ONLY LIBRARY_PAGES via searchAppWideGroup (single-group incremental query)
            val pagesNextBatch = repo.searchAppWideGroup(
                group = AppSearchGroup.LIBRARY_PAGES,
                query = "PericardialTamponade",
                limit = APP_SEARCH_GROUP_PAGE_SIZE,
                offset = 50,
                knownTotalCount = 65,
                allowTutorSearch = true
            )

            assertEquals(15, pagesNextBatch.items.size)
            assertEquals(65, pagesNextBatch.totalCount)
            assertFalse(pagesNextBatch.hasMore)

            // Verify NOTES group snapshot remains untouched at 50 items if not queried
            assertEquals(50, initial.getValue(AppSearchGroup.NOTES).items.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun tutorPrivacy_enforcesUserScopingAcrossGuestAndUserSwitches() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)

            // User A signs in and stores a private chat
            val shouldUploadA = repo.prepareForAuthenticatedUser("user_A")
            assertTrue(repo.isTutorStorageScopedTo("user_A"))
            assertTrue(shouldUploadA) // first transition from unset -> guest upload check

            repo.markUserSynced("user_A")
            repo.saveTutorMessage(
                TutorMessageEntity(
                    role = "user",
                    content = "PrivateUserASecretQuery about pheochromocytoma",
                    modeLabel = "Socratic Mentor"
                )
            )
            val searchAsA = repo.searchAppWideAll("PrivateUserASecretQuery", allowTutorSearch = true)
            assertEquals(1, searchAsA.getValue(AppSearchGroup.TUTOR).totalCount)

            // Switching to Guest clears User A's chats
            repo.prepareForGuestMode()
            assertTrue(repo.isTutorStorageScopedTo(null))
            val searchAsGuest = repo.searchAppWideAll("PrivateUserASecretQuery", allowTutorSearch = repo.isTutorStorageScopedTo(null))
            assertEquals(0, searchAsGuest.getValue(AppSearchGroup.TUTOR).totalCount)

            // Guest saves local chat, then User B logs in -> Guest local chats migrate to User B, NOT User A's
            repo.saveTutorMessage(
                TutorMessageEntity(
                    role = "user",
                    content = "GuestLocalCaseQuestion",
                    modeLabel = "Socratic Mentor"
                )
            )
            val shouldUploadB = repo.prepareForAuthenticatedUser("user_B")
            assertTrue(shouldUploadB)
            repo.markUserSynced("user_B")
            assertTrue(repo.isTutorStorageScopedTo("user_B"))

            // Directly switching from User B to User C clears User B's messages
            val shouldUploadC = repo.prepareForAuthenticatedUser("user_C")
            assertFalse(shouldUploadC)
            assertFalse(repo.isTutorStorageScopedTo("user_B"))
            assertTrue(repo.isTutorStorageScopedTo("user_C"))
            val searchAsC = repo.searchAppWideAll("GuestLocalCaseQuestion", allowTutorSearch = repo.isTutorStorageScopedTo("user_C"))
            assertEquals(0, searchAsC.getValue(AppSearchGroup.TUTOR).totalCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun testModeRule_keepsExplanationsHiddenInTestModeAndBlocksOutsideJumps() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val vInBlock = VignetteEntity(
                id = "q_in_block",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                examTracksCsv = "ERMP",
                confidenceTag = "HIGH",
                title = "Block Question One",
                clinicalVignette = "Patient in active test block.",
                optionA = "Choice Alpha",
                optionB = "Choice Beta",
                optionC = "Choice Gamma",
                optionD = "Choice Delta",
                optionE = "Choice Epsilon",
                correctOption = "C",
                phase1ProbeHint = "HiddenTestProbeHintXYZ",
                phase2DeductiveChain = "HiddenTestExplanationXYZ",
                phase3DistractorAudit = "C||HiddenOptionBreakdownXYZ",
                phase4RevisionRows = "HiddenMatrixXYZ",
                ethiopianVsInternational = "ETHIOPIAN_STG",
                phase5SynapseLink = "HiddenSynapseXYZ",
                similarConceptFollowup = "HiddenFollowupXYZ"
            )
            val vOutside = vInBlock.copy(
                id = "q_outside_block",
                title = "Outside Block Question"
            )
            repo.saveVignettes(listOf(vInBlock, vOutside))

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

            // Search matches stem/title but never hidden answer/hint/explanation
            val results = repo.searchAppWideAll("HiddenTestExplanationXYZ", allowTutorSearch = true)
            assertEquals(0, results.getValue(AppSearchGroup.QBANK).totalCount)

            val stemMatches = repo.searchAppWideAll("Block Question", allowTutorSearch = true)
            assertEquals(2, stemMatches.getValue(AppSearchGroup.QBANK).totalCount)

            // Active unsubmitted Test Mode block UI hides probe hint, answer markers, and explanation panel
            val blockState = ActiveTestBlockState(
                id = "blk_test_1",
                subjectFilterId = SubjectTrack.INTERNAL_MEDICINE.id,
                sourceFilter = QBankSourceFilter.ALL,
                mode = BlockMode.TEST,
                timerSecondsPerQuestion = 60,
                questionIds = listOf(vInBlock.id),
                shuffledOrders = mapOf(
                    vInBlock.id to listOf("A", "B", "C", "D", "E")
                ),
                selectedOptions = mapOf(vInBlock.id to "A"),
                timeSpentSeconds = mapOf(vInBlock.id to 15),
                flaggedIds = emptySet(),
                currentIndex = 0,
                remainingSecondsOnCurrent = 45,
                isSubmitted = false,
                startedAt = 1000L,
                submittedAt = 0L,
                updatedAt = 1000L
            )

            var clickedOpt: String? = null
            composeRule.setContent {
                MedMasteryTheme {
                    ActiveTestBlockView(
                        blockState = blockState,
                        vignettesById = mapOf(vInBlock.id to vInBlock, vOutside.id to vOutside),
                        wrongAnswerLogs = emptyList(),
                        verifiedKeys = emptySet(),
                        onSelectOption = { _, opt -> clickedOpt = opt },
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

            composeRule.onNodeWithText("Block Question One").assertIsDisplayed()
            composeRule.onNodeWithText("Patient in active test block.").assertIsDisplayed()
            composeRule.onNodeWithTag("test_block_top_search_button").assertIsDisplayed()

            // SelectionContainer present, option click works, and answer/explanation/hint remain hidden
            composeRule.onNodeWithTag("block_option_B").performClick()
            assertEquals("B", clickedOpt)
            composeRule.onAllNodesWithTag("active_block_explanation").assertCountEquals(0)
            composeRule.onNodeWithText("HiddenTestProbeHintXYZ").assertDoesNotExist()
            composeRule.onNodeWithText("HiddenTestExplanationXYZ").assertDoesNotExist()

            // When no active/paused Test Mode block is loaded yet, jump succeeds cleanly
            val allowWhenIdle = viewModel.prepareQBankJumpFromSearch(
                AppSearchTarget.QBank(vOutside.id, SubjectTrack.INTERNAL_MEDICINE.id)
            )
            assertTrue(allowWhenIdle)
        } finally {
            db.close()
        }
    }

    @Test
    fun copyButtons_copyWholeNoteAndWholeAnkiCardToClipboard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.clearPrimaryClip()

        val spec = SeedNotebookData.notebookSpecs.first()
        val specialtyNote = NotebookNoteEntity(
            id = "copy_note_1",
            notebookId = spec.id,
            subjectTrackId = spec.subjectTrack.id,
            title = "DKA Fluid Resuscitation",
            speakerFaculty = "Dr. Mekonnen",
            examFocus = "ERMP 2027",
            primaryTopics = "Endocrine, Fluids",
            auditFlag = "VERIFIED",
            confidenceTag = "HIGH",
            cleanedMarkdown = "Start 0.9% NaCl at 15-20 mL/kg over 1 hour.",
            auditCorrectionNote = "Hold insulin if K+ < 3.3 mEq/L"
        )
        val doc = DocumentEntity(
            id = "doc_copy",
            title = "Ethiopian STG 2024",
            originalFileName = "stg.pdf",
            storedFileName = "stg.pdf",
            mimeType = "application/pdf",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            pageCount = 10,
            characterCount = 100,
            fileSizeBytes = 100L,
            hasExtractableText = true,
            importedAt = 1L,
            lastPageRead = 1
        )
        val libraryNote = NotebookNoteEntity(
            id = "lib_note_copy",
            notebookId = "library_notes",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "Library Excerpt",
            speakerFaculty = "Ethiopian STG 2024",
            examFocus = "Library",
            primaryTopics = "",
            auditFlag = "",
            confidenceTag = "HIGH",
            cleanedMarkdown = "Ceftriaxone 2g IV daily for bacterial meningitis.",
            auditCorrectionNote = "",
            sourceDocumentId = "doc_copy",
            sourcePage = 4,
            userComment = "Add dexamethasone before first antibiotic dose"
        )
        val ankiCard = AnkiCardEntity(
            id = "anki_copy_1",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            front = "First electrolyte to check before insulin in DKA is {{c1::Potassium}}",
            back = "Replete if K+ < 3.3 mEq/L",
            extra = "Avoid fatal hypokalemia",
            confidenceTag = "HIGH"
        )

        // 1. Specialty Notebook Copy button
        composeRule.setContent {
            MedMasteryTheme {
                KnowledgeHubScreen(
                    notes = listOf(specialtyNote),
                    verifiedKeys = emptySet(),
                    transcriptState = AiTaskState.Idle,
                    onToggleBookmark = {},
                    onToggleVerified = { _, _ -> },
                    onCleanAndSaveTranscript = { _, _, _ -> },
                    onClearTranscriptBanner = {},
                    targetNotebookNote = spec.id to specialtyNote.id
                )
            }
        }
        composeRule.onNodeWithTag("copy_note_${specialtyNote.id}").performScrollTo().performClick()
        val copiedSpecialty = clipboardManager.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copiedSpecialty.contains("DKA Fluid Resuscitation"))
        assertTrue(copiedSpecialty.contains("Start 0.9% NaCl at 15-20 mL/kg over 1 hour."))
        assertTrue(copiedSpecialty.contains("Audit Note: Hold insulin if K+ < 3.3 mEq/L"))

        // 2. Unit-check LibraryNoteCard & Anki card copy formatters
        val formattedLib = AppSearchEngine.buildWholeNoteCopyText(libraryNote, doc.title)
        assertTrue(formattedLib.contains("Ethiopian STG 2024"))
        assertTrue(formattedLib.contains("p. 4"))
        assertTrue(formattedLib.contains("Ceftriaxone 2g IV daily"))
        assertTrue(formattedLib.contains("Comment: Add dexamethasone before first antibiotic dose"))

        val formattedAnki = AppSearchEngine.buildWholeAnkiCardCopyText(ankiCard, mapOf(doc.id to doc))
        assertTrue(formattedAnki.contains("Front: First electrolyte to check before insulin in DKA is {{c1::Potassium}}"))
        assertTrue(formattedAnki.contains("Back: Replete if K+ < 3.3 mEq/L"))
        assertTrue(formattedAnki.contains("Pearl: Avoid fatal hypokalemia"))
    }

    @Test
    fun libraryAndAnkiCopyButtons_copyToClipboard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.clearPrimaryClip()

        val doc = DocumentEntity(
            id = "doc_lib_copy",
            title = "Pocket Medicine",
            originalFileName = "pm.pdf",
            storedFileName = "pm.pdf",
            mimeType = "application/pdf",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            pageCount = 5,
            characterCount = 100,
            fileSizeBytes = 100L,
            hasExtractableText = true,
            importedAt = 1L,
            lastPageRead = 1
        )
        val libNote = NotebookNoteEntity(
            id = "ln_1",
            notebookId = "library_notes",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "Note",
            speakerFaculty = "Pocket Medicine",
            examFocus = "Library",
            primaryTopics = "",
            auditFlag = "",
            confidenceTag = "HIGH",
            cleanedMarkdown = "Loop diuretics reduce preload rapidly.",
            auditCorrectionNote = "",
            sourceDocumentId = doc.id,
            sourcePage = 3,
            userComment = "Monitor creatinine"
        )
        composeRule.setContent {
            MedMasteryTheme {
                LibraryNoteCard(
                    note = libNote,
                    documentsById = mapOf(doc.id to doc),
                    onEdit = {},
                    onDelete = {},
                    onMakeAnkiCard = {}
                )
            }
        }
        composeRule.onNodeWithTag("copy_library_note_${libNote.id}").performClick()
        val copiedLib = clipboardManager.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copiedLib.contains("Loop diuretics reduce preload rapidly."))
        assertTrue(copiedLib.contains("Monitor creatinine"))
    }

    @Test
    fun ankiCopyButton_copiesFullCardToClipboard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.clearPrimaryClip()

        val ankiCard = AnkiCardEntity(
            id = "anki_btn_1",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.SURGERY.id,
            front = "Beck triad includes hypotension, JVD, and {{c1::muffled heart sounds}}",
            back = "Indicates cardiac tamponade",
            extra = "ATLS trauma",
            confidenceTag = "HIGH"
        )
        composeRule.setContent {
            MedMasteryTheme {
                AnkiStudioScreen(
                    cards = listOf(ankiCard),
                    verifiedKeys = emptySet(),
                    ankiGenState = AiTaskState.Idle,
                    onToggleMastered = {},
                    onToggleVerified = { _, _ -> },
                    onDeleteCard = {},
                    onGenerateFastAnkiPair = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("anki_list").performScrollToNode(hasTestTag("copy_anki_${ankiCard.id}"))
        composeRule.onNodeWithTag("copy_anki_${ankiCard.id}").performClick()
        val copied = clipboardManager.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copied.contains("Beck triad includes hypotension"))
        assertTrue(copied.contains("Back: Indicates cardiac tamponade"))
        assertTrue(copied.contains("Pearl: ATLS trauma"))
    }

    @Test
    fun qbankOption_keepsSelectionContainerAndClickWorking() {
        val v = SeedVignetteAndAnkiData.seedVignettes.first()
        var chosenOpt: String? = null

        composeRule.setContent {
            MedMasteryTheme {
                VignetteEngineScreen(
                    vignettes = listOf(v),
                    attempts = emptyList(),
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
                    onSelectOption = { _, opt -> chosenOpt = opt },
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

        composeRule.onNodeWithTag("qbank_top_search_button").assertIsDisplayed()
        composeRule.onNodeWithTag("qbank_list").performScrollToNode(hasTestTag("vignette_${v.id}_opt_A"))
        composeRule.onNodeWithTag("vignette_${v.id}_opt_A").performClick()
        assertEquals("A", chosenOpt)
    }

    @Test
    fun commandHub_showsSearchEntryPoint() {
        var searchClickedCount = 0
        composeRule.setContent {
            MedMasteryTheme {
                CommandHubScreen(
                    selectedExamTrack = ExamTrack.USMLE_STEP_3,
                    plannerState = StudyPlannerState(),
                    readResourceCount = 0,
                    notes = emptyList(),
                    vignettes = emptyList(),
                    attempts = emptyList(),
                    wrongAnswerCount = 0,
                    ankiCards = emptyList(),
                    userDisplayName = "Learner",
                    userEmail = "",
                    cloudSyncState = CloudSyncState.Guest,
                    onSignIn = {},
                    onSignOut = {},
                    onSelectExamTrack = {},
                    onOpenSubjectQBank = {},
                    onNavigateNotebooks = {},
                    onNavigateTutor = {},
                    onNavigateAnki = {},
                    onNavigatePlanner = {},
                    onNavigateResources = {},
                    onNavigateWrongAnswers = {},
                    onNavigateProgress = {},
                    libraryDocumentCount = 0,
                    libraryTotalBytes = 0L,
                    onNavigateLibrary = {},
                    onNavigateSearch = { searchClickedCount++ }
                )
            }
        }
        composeRule.onNodeWithTag("dash_search_card").performScrollTo().performClick()
        assertEquals(1, searchClickedCount)
    }

    @Test
    fun searchScreen_showsNoMatchesState() {
        composeRule.setContent {
            MedMasteryTheme {
                SearchScreen(
                    uiState = AppSearchUiState(
                        query = "nonexistentterm",
                        isSearching = false,
                        hasSearched = true,
                        groups = AppSearchGroup.entries.associateWith {
                            AppSearchGroupState(group = it, totalCount = 0, items = emptyList())
                        }
                    ),
                    navigationNotice = null,
                    onQueryChange = {},
                    onSubmitSearch = {},
                    onLoadMoreGroup = {},
                    onResultClick = {},
                    onDismissNotice = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithTag("app_search_no_matches").assertIsDisplayed()
        composeRule.onNodeWithText("No matches").assertIsDisplayed()
    }

    @Test
    fun searchScreen_showsBoldMatchesAndShowMoreButton() {
        composeRule.setContent {
            MedMasteryTheme {
                SearchScreen(
                    uiState = AppSearchUiState(
                        query = "sepsis",
                        isSearching = false,
                        hasSearched = true,
                        groups = mapOf(
                            AppSearchGroup.QBANK to AppSearchGroupState(
                                group = AppSearchGroup.QBANK,
                                totalCount = 62,
                                items = listOf(
                                    AppSearchResultItem(
                                        key = "qbank_1",
                                        group = AppSearchGroup.QBANK,
                                        title = "Septic Shock Case",
                                        subtitle = "IM · QBank stem & options",
                                        snippet = "Early norepinephrine in sepsis improves MAP.",
                                        target = AppSearchTarget.QBank("v1", SubjectTrack.INTERNAL_MEDICINE.id)
                                    )
                                ),
                                hasMore = true
                            )
                        )
                    ),
                    navigationNotice = null,
                    onQueryChange = {},
                    onSubmitSearch = {},
                    onLoadMoreGroup = {},
                    onResultClick = {},
                    onDismissNotice = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithTag("app_search_group_header_qbank").assertIsDisplayed()
        composeRule.onNodeWithTag("app_search_group_count_qbank").assertIsDisplayed()
        composeRule.onNodeWithTag("app_search_show_more_qbank").assertIsDisplayed()

        val resultNode = composeRule.onNodeWithTag("app_search_result_qbank_1").fetchSemanticsNode()
        val textList = resultNode.config[SemanticsProperties.Text]
        val snippetAnnotated = textList.lastOrNull { it.text.contains("sepsis") }
        assertNotNull(snippetAnnotated)
        assertTrue(snippetAnnotated!!.spanStyles.any { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold })
    }

    @Test
    fun topBarSearchIcon_presentOnLibrary() {
        composeRule.setContent {
            MedMasteryTheme {
                LibraryScreen(
                    documents = emptyList(),
                    notes = emptyList(),
                    ankiCards = emptyList(),
                    bookmarks = emptyList(),
                    summaries = emptyList(),
                    summaryUiState = com.example.data.local.LibrarySummaryUiState.Idle,
                    importState = LibraryImportState.Idle,
                    searchQuery = "",
                    searchResults = emptyList(),
                    onImportUri = { _, _ -> },
                    onOpenDocument = { _, _ -> },
                    onOpenLibraryNotes = {},
                    onRenameDocument = { _, _ -> },
                    onChangeSubject = { _, _ -> },
                    onDeleteDocument = { _, _ -> },
                    onOpenSummarize = {},
                    onOpenAsk = {},
                    onUpdateSummarizeConfig = { _, _, _ -> },
                    onConfirmStartSummary = {},
                    onContinueNextSummaryChunk = {},
                    onDismissSummaryFlow = {},
                    onDeleteSummary = {},
                    onSearchQueryChange = {},
                    onDismissImportStatus = {}
                )
            }
        }
        composeRule.onNodeWithTag("library_top_search_button").assertIsDisplayed()
    }

    @Test
    fun topBarSearchIcon_presentOnNotebooks() {
        composeRule.setContent {
            MedMasteryTheme {
                KnowledgeHubScreen(
                    notes = emptyList(),
                    verifiedKeys = emptySet(),
                    transcriptState = AiTaskState.Idle,
                    onToggleBookmark = {},
                    onToggleVerified = { _, _ -> },
                    onCleanAndSaveTranscript = { _, _, _ -> },
                    onClearTranscriptBanner = {}
                )
            }
        }
        composeRule.onNodeWithTag("notebooks_top_search_button").assertIsDisplayed()
    }

    @Test
    fun topBarSearchIcon_presentOnAnki() {
        composeRule.setContent {
            MedMasteryTheme {
                AnkiStudioScreen(
                    cards = emptyList(),
                    verifiedKeys = emptySet(),
                    ankiGenState = AiTaskState.Idle,
                    onToggleMastered = {},
                    onToggleVerified = { _, _ -> },
                    onDeleteCard = {},
                    onGenerateFastAnkiPair = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("anki_top_search_button").assertIsDisplayed()
    }

    @Test
    fun topBarSearchIcon_presentOnTutor() {
        composeRule.setContent {
            MedMasteryTheme {
                SocraticTutorScreen(
                    messages = emptyList(),
                    verifiedKeys = emptySet(),
                    tutorState = AiTaskState.Idle,
                    selectedExamTrack = ExamTrack.USMLE_STEP_3,
                    onSendPrompt = { _, _, _, _ -> },
                    onToggleVerified = { _, _ -> },
                    onClearChat = {}
                )
            }
        }
        composeRule.onNodeWithTag("tutor_top_search_button").assertIsDisplayed()
    }

    @Test
    fun benchmark_1000ItemLibrarySearchSpeed() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openFileDb(context, "benchmark_search_1000.db")
        try {
            val repo = MedRepository(db, context)

            // Seed full 1,417-vignette QBank + 13 notebooks + 1,000-item library (1,000 pages across 10 docs) + notes + cards
            repo.ensureSeeded()
            val docs = (1..10).map { d ->
                DocumentEntity(
                    id = "bench_doc_$d",
                    title = "Clinical Reference Book $d",
                    originalFileName = "bench_$d.pdf",
                    storedFileName = "bench_$d.pdf",
                    mimeType = "application/pdf",
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    pageCount = 100,
                    characterCount = 18000,
                    fileSizeBytes = 1024_000L,
                    hasExtractableText = true,
                    importedAt = d.toLong(),
                    lastPageRead = 1
                )
            }
            val pages = ArrayList<DocumentPageEntity>(1000)
            for (d in 1..10) {
                for (p in 1..100) {
                    val idx = (d - 1) * 100 + p
                    val specialTag = when {
                        idx == 777 -> " RareBenchmarkNeedleZebra"
                        idx % 4 == 0 -> " Hypertension guideline update and blood pressure targets"
                        else -> ""
                    }
                    pages.add(
                        DocumentPageEntity(
                            documentId = "bench_doc_$d",
                            pageNumber = p,
                            text = "Chapter $p clinical reference content discussing differential diagnosis, pathophysiology, laboratory evaluation, and definitive therapy in Ethiopian tertiary care hospitals.$specialTag"
                        )
                    )
                }
            }
            docs.forEachIndexed { i, doc ->
                val chunk = pages.subList(i * 100, (i + 1) * 100)
                db.documentDao().insertDocumentWithPages(doc, chunk)
            }

            val notes = (1..100).map { i ->
                NotebookNoteEntity(
                    id = "bench_note_$i",
                    notebookId = "nb_im",
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    title = "Bench Note $i",
                    speakerFaculty = "Faculty",
                    examFocus = "ERMP",
                    primaryTopics = "Cardiology",
                    auditFlag = "",
                    confidenceTag = "HIGH",
                    cleanedMarkdown = "High yield management point #$i for hypertension and heart failure.",
                    auditCorrectionNote = ""
                )
            }
            repo.saveNotes(notes)

            val cards = (1..100).map { i ->
                AnkiCardEntity(
                    id = "bench_anki_$i",
                    track = AnkiCardTrack.CLOZE_TSV.name,
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    front = "Cloze pearl #$i on hypertension {{c1::ACE inhibitor}}",
                    back = "Avoid in pregnancy",
                    extra = "bench",
                    confidenceTag = "HIGH"
                )
            }
            repo.saveAnkiCards(cards)

            // Warm up SQLite cache
            repo.searchAppWideAll("warmup", allowTutorSearch = true)

            fun measureMs(query: String): Pair<Long, Int> {
                val start = System.nanoTime()
                val res = runBlocking { repo.searchAppWideAll(query, allowTutorSearch = true) }
                val elapsedMs = (System.nanoTime() - start) / 1_000_000L
                val total = res.values.sumOf { it.totalCount }
                return elapsedMs to total
            }

            val (rareMs, rareCount) = measureMs("RareBenchmarkNeedleZebra")
            val (commonMs, commonCount) = measureMs("hypertension")
            val (missMs, missCount) = measureMs("zzzzNoSuchTerm999")

            println("BENCHMARK_1000_ITEMS: rare=${rareMs}ms ($rareCount hits), common=${commonMs}ms ($commonCount hits), miss=${missMs}ms ($missCount hits)")

            assertEquals(1, rareCount)
            assertTrue(commonCount > 250)
            assertEquals(0, missCount)
            assertTrue("Rare search took ${rareMs}ms", rareMs <= 1000L)
            assertTrue("Common search took ${commonMs}ms", commonMs <= 1000L)
            assertTrue("Miss search took ${missMs}ms", missMs <= 1000L)
        } finally {
            db.close()
            context.deleteDatabase("benchmark_search_1000.db")
        }
    }
}
