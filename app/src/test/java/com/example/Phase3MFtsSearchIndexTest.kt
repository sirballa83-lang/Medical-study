package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AppSearchEngine
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AppSearchGroup
import com.example.data.model.AppSearchTarget
import com.example.data.model.BlockMode
import com.example.data.model.ExamTrack
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SearchIndexRebuildState
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectTrack
import com.example.ui.CloudSyncState
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.CommandHubScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3MFtsSearchIndexTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun migration5To6_preservesAllExistingData_andBackfillsSearchIndexSafely() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v5_v6_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v5Callback = object : SupportSQLiteOpenHelper.Callback(5) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notebook_notes` (
                        `id` TEXT NOT NULL, `notebookId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL, `speakerFaculty` TEXT NOT NULL, `examFocus` TEXT NOT NULL,
                        `primaryTopics` TEXT NOT NULL, `auditFlag` TEXT NOT NULL, `confidenceTag` TEXT NOT NULL,
                        `cleanedMarkdown` TEXT NOT NULL, `auditCorrectionNote` TEXT NOT NULL,
                        `isBookmarked` INTEGER NOT NULL, `isUserIngested` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        `sourceDocumentId` TEXT NOT NULL, `sourcePage` INTEGER NOT NULL, `userComment` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignettes` (
                        `id` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL, `examTracksCsv` TEXT NOT NULL,
                        `confidenceTag` TEXT NOT NULL, `title` TEXT NOT NULL, `clinicalVignette` TEXT NOT NULL,
                        `optionA` TEXT NOT NULL, `optionB` TEXT NOT NULL, `optionC` TEXT NOT NULL,
                        `optionD` TEXT NOT NULL, `optionE` TEXT NOT NULL, `correctOption` TEXT NOT NULL,
                        `phase1ProbeHint` TEXT NOT NULL, `phase2DeductiveChain` TEXT NOT NULL,
                        `phase3DistractorAudit` TEXT NOT NULL, `phase4RevisionRows` TEXT NOT NULL,
                        `ethiopianVsInternational` TEXT NOT NULL, `phase5SynapseLink` TEXT NOT NULL,
                        `similarConceptFollowup` TEXT NOT NULL, `isAiGenerated` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_attempts` (
                        `vignetteId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `selectedOption` TEXT NOT NULL, `isCorrect` INTEGER NOT NULL,
                        `timeSpentSeconds` INTEGER NOT NULL, `isUnanswered` INTEGER NOT NULL, `attemptedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`vignetteId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `test_blocks` (
                        `id` TEXT NOT NULL, `subjectFilterId` TEXT NOT NULL, `sourceFilterKey` TEXT NOT NULL,
                        `mode` TEXT NOT NULL, `timerSecondsPerQuestion` INTEGER NOT NULL,
                        `questionIdsJson` TEXT NOT NULL, `shuffledOrdersJson` TEXT NOT NULL,
                        `selectedOptionsJson` TEXT NOT NULL, `timeSpentJson` TEXT NOT NULL,
                        `flaggedIdsJson` TEXT NOT NULL, `currentIndex` INTEGER NOT NULL,
                        `remainingSecondsOnCurrent` INTEGER NOT NULL, `isSubmitted` INTEGER NOT NULL,
                        `startedAt` INTEGER NOT NULL, `submittedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wrong_answer_logs` (
                        `vignetteId` TEXT NOT NULL, `loggedAt` INTEGER NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `sourceTag` TEXT NOT NULL, `userAnswer` TEXT NOT NULL, `correctAnswer` TEXT NOT NULL,
                        `errorType` TEXT NOT NULL, `note` TEXT NOT NULL, `timeSpentSeconds` INTEGER NOT NULL,
                        PRIMARY KEY(`vignetteId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `anki_cards` (
                        `id` TEXT NOT NULL, `track` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `front` TEXT NOT NULL, `back` TEXT NOT NULL, `extra` TEXT NOT NULL,
                        `confidenceTag` TEXT NOT NULL, `isMastered` INTEGER NOT NULL, `isAiGenerated` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL, `sourceDocumentId` TEXT NOT NULL, `sourcePage` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tutor_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL, `modeLabel` TEXT NOT NULL, `groundingSources` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `documents` (
                        `id` TEXT NOT NULL, `title` TEXT NOT NULL, `originalFileName` TEXT NOT NULL,
                        `storedFileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `pageCount` INTEGER NOT NULL, `characterCount` INTEGER NOT NULL, `fileSizeBytes` INTEGER NOT NULL,
                        `hasExtractableText` INTEGER NOT NULL, `importedAt` INTEGER NOT NULL, `lastPageRead` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_pages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT NOT NULL,
                        `pageNumber` INTEGER NOT NULL, `text` TEXT NOT NULL,
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_pages_documentId` ON `document_pages` (`documentId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_bookmarks` (
                        `documentId` TEXT NOT NULL, `page` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`documentId`, `page`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_summaries` (
                        `id` TEXT NOT NULL, `documentId` TEXT NOT NULL, `startPage` INTEGER NOT NULL,
                        `endPage` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `text` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_summaries_documentId` ON `document_summaries` (`documentId`)")

                // Seed v5 rows across all tables
                db.execSQL("INSERT INTO documents VALUES ('d5','Harrison Cardio','Harrison.pdf','d5.pdf','application/pdf','internal_medicine',10,1200,40000,1,9000,3)")
                db.execSQL("INSERT INTO document_pages (documentId, pageNumber, text) VALUES ('d5',3,'PericardialTamponade causes pulsus paradoxus.')")
                db.execSQL("INSERT INTO document_bookmarks VALUES ('d5',3,9500)")
                db.execSQL("INSERT INTO document_summaries VALUES ('sum5','d5',1,10,9600,'Tamponade summary.')")

                db.execSQL("INSERT INTO notebook_notes VALUES ('n5','nb_im','internal_medicine','Beck Triad','Faculty','Step3','Cardio','OK','HIGH','PericardialTamponade triad note.','',1,1,1000,'',0,'')")
                db.execSQL("INSERT INTO notebook_notes VALUES ('sync_phase2_test_log','phase2_sync','system','Sync','Internal','Sync','','','HIGH','PericardialTamponade hidden sync payload','',0,0,1500,'',0,'')")

                db.execSQL("INSERT INTO vignettes VALUES ('v5_stem','surgery','Step3','HIGH','Tamponade Case','Beck triad with PericardialTamponade physiology.','Pericardiocentesis','Aspirin','Beta blocker','Observation','','A','HiddenMigrationHintXYZ','HiddenMigrationExplainXYZ','A||HiddenAuditXYZ','P4','Eth','P5','Sim',0,1000)")
                db.execSQL("INSERT INTO vignettes VALUES ('v5_hidden','surgery','Step3','HIGH','Other Case','Routine hernia repair.','Watchful waiting','Herniorrhaphy','Antibiotics','Biopsy','','B','PericardialTamponade','PericardialTamponade','B||PericardialTamponade','PericardialTamponade','PericardialTamponade','PericardialTamponade','PericardialTamponade',0,1000)")

                db.execSQL("INSERT INTO vignette_attempts VALUES ('v5_stem','surgery','A',1,31,0,2000)")
                db.execSQL("INSERT INTO test_blocks VALUES ('tb5','surgery','ALL','TEST',60,'[\"v5_stem\"]','{}','{\"v5_stem\":\"A\"}','{\"v5_stem\":31}','[]',0,29,0,2000,0,2050)")
                db.execSQL("INSERT INTO wrong_answer_logs VALUES ('v5_hidden',2100,'surgery','STEP_3','A','B','KNOWLEDGE_GAP','Review surgical indications',40)")
                db.execSQL("INSERT INTO anki_cards VALUES ('c5','CLOZE_TSV','surgery','{{c1::PericardialTamponade}} treatment','Urgent pericardiocentesis','ATLS','HIGH',0,0,3000,'',0)")
                db.execSQL("INSERT INTO tutor_messages (role, content, modeLabel, groundingSources, createdAt) VALUES ('user','How do we differentiate PericardialTamponade from tension PTX?','Socratic','',4000)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v5Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
            .addMigrations(
                MedMasteryDatabase.MIGRATION_1_2,
                MedMasteryDatabase.MIGRATION_2_3,
                MedMasteryDatabase.MIGRATION_3_4,
                MedMasteryDatabase.MIGRATION_4_5,
                MedMasteryDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()

        try {
            // All existing tables & rows must remain untouched
            assertEquals(1, migratedDb.vignetteAttemptDao().getAllOnce().size)
            assertEquals("tb5", migratedDb.testBlockDao().getUnfinishedBlockOnce()?.id)
            assertEquals(1, migratedDb.wrongAnswerLogDao().getAllOnce().size)
            assertEquals(2, migratedDb.notebookNoteDao().getAllOnce().size)
            assertEquals(1, migratedDb.ankiCardDao().getAllOnce().size)
            assertEquals(1, migratedDb.documentDao().getAllDocumentsOnce().size)
            assertEquals(1, migratedDb.documentPageDaoPagesCountCompat(migratedDb, "d5"))
            assertEquals(1, migratedDb.documentBookmarkDao().getBookmarksForDocumentOnce("d5").size)
            assertEquals(1, migratedDb.documentSummaryDao().getSummariesForDocumentOnce("d5").size)
            assertEquals(1, migratedDb.tutorMessageDao().getAllOnce().size)

            val repo = MedRepository(migratedDb, context)
            val grouped = repo.searchAppWideAll("PericardialTamponade", allowTutorSearch = true)

            assertEquals(1, grouped.getValue(AppSearchGroup.QBANK).totalCount)
            assertEquals("v5_stem", (grouped.getValue(AppSearchGroup.QBANK).items[0].target as AppSearchTarget.QBank).vignetteId)
            assertEquals(1, grouped.getValue(AppSearchGroup.NOTES).totalCount)
            assertEquals("n5", (grouped.getValue(AppSearchGroup.NOTES).items[0].target as AppSearchTarget.NotebookNote).noteId)
            assertEquals(1, grouped.getValue(AppSearchGroup.LIBRARY_PAGES).totalCount)
            assertEquals(1, grouped.getValue(AppSearchGroup.ANKI).totalCount)
            assertEquals(1, grouped.getValue(AppSearchGroup.TUTOR).totalCount)

            // Hidden QBank explanation/probe fields must NOT be indexed or matched
            assertEquals(0, repo.searchAppWideAll("HiddenMigrationExplainXYZ", allowTutorSearch = true).getValue(AppSearchGroup.QBANK).totalCount)
            assertEquals(0, repo.searchAppWideAll("HiddenMigrationHintXYZ", allowTutorSearch = true).getValue(AppSearchGroup.QBANK).totalCount)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private suspend fun MedMasteryDatabase.documentPageDaoPagesCountCompat(db: MedMasteryDatabase, docId: String): Int =
        db.documentDao().getPagesForDocument(docId).size

    @Test
    fun noteAddEditAndDelete_updatesFtsIndexImmediately() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val doc = DocumentEntity(
                id = "doc_sync_note",
                title = "Internal Medicine Handbook",
                originalFileName = "im.pdf",
                storedFileName = "im.pdf",
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 1,
                characterCount = 100,
                fileSizeBytes = 100L,
                hasExtractableText = true,
                importedAt = 1L,
                lastPageRead = 1
            )
            db.documentDao().insertDocumentWithPages(
                doc,
                listOf(DocumentPageEntity(documentId = doc.id, pageNumber = 1, text = "Baseline text"))
            )

            // 1. Add note -> immediately searchable
            val created = repo.saveLibraryNote(
                document = doc,
                page = 1,
                selectedText = "InitialPheochromocytomaTerm alpha blockade first.",
                comment = "Avoid beta blocker first"
            )!!
            assertEquals(1, repo.searchAppWideAll("InitialPheochromocytomaTerm", true).getValue(AppSearchGroup.NOTES).totalCount)

            // 2. Edit note -> old term disappears, new term matches
            repo.updateLibraryNote(
                noteId = created.id,
                excerpt = "UpdatedAldosteronomaTerm adrenal vein sampling.",
                comment = "Check aldosterone/renin ratio"
            )
            assertEquals(0, repo.searchAppWideAll("InitialPheochromocytomaTerm", true).getValue(AppSearchGroup.NOTES).totalCount)
            assertEquals(1, repo.searchAppWideAll("UpdatedAldosteronomaTerm", true).getValue(AppSearchGroup.NOTES).totalCount)

            // 3. Delete note -> new term disappears
            repo.deleteLibraryNote(created.id)
            assertEquals(0, repo.searchAppWideAll("UpdatedAldosteronomaTerm", true).getValue(AppSearchGroup.NOTES).totalCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun rebuildSearchIndexButton_inSettings_restoresIndexAfterClearingWithoutModifyingRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val expectedTotal: Int
            val beforeVignetteCount: Int
            val beforeNoteCount: Int

            runBlocking {
                repo.ensureSeeded()
                repo.saveVignette(
                    VignetteEntity(
                        id = "v_rebuild_1",
                        subjectTrackId = SubjectTrack.PEDIATRICS.id,
                        examTracksCsv = "ERMP",
                        confidenceTag = "HIGH",
                        title = "Kawasaki Fever",
                        clinicalVignette = "Child with CoronaryAneurysmRisk persistent fever and mucositis.",
                        optionA = "IVIG + Aspirin",
                        optionB = "Amoxicillin",
                        optionC = "Prednisone alone",
                        optionD = "Observation",
                        optionE = "Acyclovir",
                        correctOption = "A",
                        phase1ProbeHint = "HiddenHintRebuildTest",
                        phase2DeductiveChain = "HiddenChainRebuildTest",
                        phase3DistractorAudit = "A||Correct",
                        phase4RevisionRows = "Row||A||B",
                        ethiopianVsInternational = "ETHIOPIAN_STG",
                        phase5SynapseLink = "Link",
                        similarConceptFollowup = "Followup"
                    )
                )
                repo.saveNote(
                    NotebookNoteEntity(
                        id = "note_rebuild_1",
                        notebookId = "nb_peds",
                        subjectTrackId = SubjectTrack.PEDIATRICS.id,
                        title = "Kawasaki Note",
                        speakerFaculty = "Dr. Hana",
                        examFocus = "ERMP",
                        primaryTopics = "Vasculitis",
                        auditFlag = "",
                        confidenceTag = "HIGH",
                        cleanedMarkdown = "CoronaryAneurysmRisk requires echo at baseline and 6 weeks.",
                        auditCorrectionNote = ""
                    )
                )
                assertEquals(1, repo.searchAppWideAll("CoronaryAneurysmRisk", true).getValue(AppSearchGroup.QBANK).totalCount)
                assertEquals(1, repo.searchAppWideAll("CoronaryAneurysmRisk", true).getValue(AppSearchGroup.NOTES).totalCount)

                expectedTotal = db.vignetteDao().count() +
                    db.notebookNoteDao().getAllOnce().count {
                        it.id != "sync_phase2_test_log" && it.notebookId != "phase2_sync"
                    } +
                    db.ankiCardDao().count() +
                    db.tutorMessageDao().getAllOnce().size
                beforeVignetteCount = db.vignetteDao().count()
                beforeNoteCount = db.notebookNoteDao().count()
            }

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

            composeRule.setContent {
                val rebuildUiState = viewModel.searchIndexRebuildState.collectAsState().value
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
                        userDisplayName = "Guest",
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
                        searchIndexRebuildState = rebuildUiState,
                        onRebuildSearchIndex = viewModel::rebuildSearchIndex
                    )
                }
            }

            // Wait for init{} guest preparation + initial rebuild to settle before clearing search_index
            viewModel.rebuildSearchIndex()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                viewModel.searchIndexRebuildState.value is SearchIndexRebuildState.Completed
            }

            // Simulate empty/corrupt search_index while entity rows remain intact
            runBlocking {
                db.searchIndexDao().clearAll()
                assertEquals(0, db.searchIndexDao().count())
                assertEquals(0, repo.searchAppWideAll("CoronaryAneurysmRisk", true).getValue(AppSearchGroup.QBANK).totalCount)
                assertEquals(0, repo.searchAppWideAll("CoronaryAneurysmRisk", true).getValue(AppSearchGroup.NOTES).totalCount)
            }

            composeRule.onNodeWithTag("command_hub_list")
                .performScrollToNode(hasTestTag("rebuild_search_index_button"))
            composeRule.onNodeWithTag("rebuild_search_index_button").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                val state = viewModel.searchIndexRebuildState.value
                state is SearchIndexRebuildState.Completed &&
                    runBlocking { db.searchIndexDao().count() } == expectedTotal
            }
            composeRule.onNodeWithTag("command_hub_list")
                .performScrollToNode(hasTestTag("rebuild_search_index_status"))
            composeRule.onNodeWithTag("rebuild_search_index_status").assertIsDisplayed()

            // Verify search results are restored and underlying tables remain unchanged
            assertEquals(
                expectedTotal,
                (viewModel.searchIndexRebuildState.value as SearchIndexRebuildState.Completed).indexedCount
            )
            runBlocking {
                assertEquals(1, repo.searchAppWideAll("CoronaryAneurysmRisk", true).getValue(AppSearchGroup.QBANK).totalCount)
                assertEquals(1, repo.searchAppWideAll("CoronaryAneurysmRisk", true).getValue(AppSearchGroup.NOTES).totalCount)
                assertEquals(0, repo.searchAppWideAll("HiddenChainRebuildTest", true).getValue(AppSearchGroup.QBANK).totalCount)
                assertEquals(beforeVignetteCount, db.vignetteDao().count())
                assertEquals(beforeNoteCount, db.notebookNoteDao().count())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun activeTestModeBlock_excludesExplanationsAndCorrectAnswersFromFtsSearch() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val vActive = VignetteEntity(
                id = "v_active_test_fts",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                examTracksCsv = "ERMP",
                confidenceTag = "HIGH",
                title = "Active Block Chest Pain",
                clinicalVignette = "Sudden tearing chest pain radiating to the back.",
                optionA = "Thrombolytics",
                optionB = "IV Labetalol",
                optionC = "Aspirin + Clopidogrel",
                optionD = "Pericardiocentesis",
                optionE = "Discharge",
                correctOption = "B",
                phase1ProbeHint = "UniqueActiveProbeHintToken99",
                phase2DeductiveChain = "UniqueActiveExplanationToken99 aortic dissection.",
                phase3DistractorAudit = "B||UniqueActiveAnswerToken99 lowers shear stress",
                phase4RevisionRows = "Drug||Esmolol or Labetalol||Same",
                ethiopianVsInternational = "ETHIOPIAN_STG",
                phase5SynapseLink = "Marfan syndrome",
                similarConceptFollowup = "Check CXR widened mediastinum"
            )
            repo.saveVignette(vActive)
            repo.saveActiveTestBlock(
                ActiveTestBlockState(
                    id = "active_block_1",
                    subjectFilterId = SubjectTrack.INTERNAL_MEDICINE.id,
                    sourceFilter = QBankSourceFilter.ALL,
                    mode = BlockMode.TEST,
                    timerSecondsPerQuestion = 60,
                    questionIds = listOf(vActive.id),
                    shuffledOrders = mapOf(vActive.id to listOf("A", "B", "C", "D", "E")),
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
            )

            // Stem matches cleanly, while probe hint, explanation, and answer audit are absent
            val stemRes = repo.searchAppWideAll("tearing chest pain", allowTutorSearch = true)
            assertEquals(1, stemRes.getValue(AppSearchGroup.QBANK).totalCount)
            val snippet = stemRes.getValue(AppSearchGroup.QBANK).items.first().snippet
            assertFalse(snippet.contains("UniqueActiveExplanationToken99"))
            assertFalse(snippet.contains("UniqueActiveAnswerToken99"))

            assertEquals(0, repo.searchAppWideAll("UniqueActiveProbeHintToken99", true).getValue(AppSearchGroup.QBANK).totalCount)
            assertEquals(0, repo.searchAppWideAll("UniqueActiveExplanationToken99", true).getValue(AppSearchGroup.QBANK).totalCount)
            assertEquals(0, repo.searchAppWideAll("UniqueActiveAnswerToken99", true).getValue(AppSearchGroup.QBANK).totalCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun ftsQuerySanitizer_handlesOperatorsAndMultiWordQueriesSafely() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            repo.saveAnkiCard(
                AnkiCardEntity(
                    id = "card_op_test",
                    track = AnkiCardTrack.CLOZE_TSV.name,
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    front = "Hyperkalemia AND peaked T waves NOT hypocalcemia",
                    back = "Give IV Calcium gluconate first.",
                    extra = "ECG emergency",
                    confidenceTag = "HIGH"
                )
            )

            // Lowercased query tokens must never crash SQLite FTS4 MATCH
            val ftsQuery = AppSearchEngine.buildFtsMatchQuery("peaked AND NOT waves*")
            assertTrue(ftsQuery.contains("peaked*"))
            assertTrue(ftsQuery.contains("and*"))

            val exactSub = repo.searchAppWideAll("peaked T waves", allowTutorSearch = true)
            assertEquals(1, exactSub.getValue(AppSearchGroup.ANKI).totalCount)

            val operatorChars = repo.searchAppWideAll("AND OR NOT \" ( ) : ^", allowTutorSearch = true)
            assertEquals(0, operatorChars.getValue(AppSearchGroup.ANKI).totalCount)
        } finally {
            db.close()
        }
    }
}
