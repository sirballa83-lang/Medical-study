package com.example

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.LibrarySummaryUiState
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.SOURCE_COPY_CHUNK_BYTES
import com.example.data.local.SOURCE_MAX_BYTES
import com.example.data.local.SOURCE_MULTIPART_RAR_MESSAGE
import com.example.data.local.SOURCE_WARN_BYTES
import com.example.data.local.SourceFileCandidate
import com.example.data.local.SourceImportProgress
import com.example.data.local.SourceImportResult
import com.example.data.local.SourceLibraryRepository
import com.example.data.local.formatSourceSize
import com.example.data.local.needsLargeFileWarning
import com.example.data.model.LibraryImportState
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.SourceLibraryScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SourceLibraryAndMigrationV12Test {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var storageDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storageDir = File(context.cacheDir, "test_source_library_${System.nanoTime()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        storageDir.deleteRecursively()
    }

    @Test
    fun migration_11_to_12_createsSourceDocumentOnly_andKeepsEveryExistingRow(): Unit = runBlocking {
        val dbName = "test_migration_v11_to_v12.db"
        context.deleteDatabase(dbName)

        val v11Callback = object : SupportSQLiteOpenHelper.Callback(11) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notebook_notes` (
                        `id` TEXT NOT NULL, `notebookId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL, `speakerFaculty` TEXT NOT NULL, `examFocus` TEXT NOT NULL,
                        `primaryTopics` TEXT NOT NULL, `auditFlag` TEXT NOT NULL, `confidenceTag` TEXT NOT NULL,
                        `cleanedMarkdown` TEXT NOT NULL, `auditCorrectionNote` TEXT NOT NULL,
                        `isBookmarked` INTEGER NOT NULL, `isUserIngested` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        `sourceDocumentId` TEXT NOT NULL DEFAULT '', `sourcePage` INTEGER NOT NULL DEFAULT 0,
                        `userComment` TEXT NOT NULL DEFAULT '',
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
                        `vignetteId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL, `selectedOption` TEXT NOT NULL,
                        `isCorrect` INTEGER NOT NULL, `timeSpentSeconds` INTEGER NOT NULL,
                        `isUnanswered` INTEGER NOT NULL, `attemptedAt` INTEGER NOT NULL,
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
                        `createdAt` INTEGER NOT NULL, `sourceDocumentId` TEXT NOT NULL DEFAULT '',
                        `sourcePage` INTEGER NOT NULL DEFAULT 0,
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
                        `hasExtractableText` INTEGER NOT NULL, `importedAt` INTEGER NOT NULL,
                        `lastPageRead` INTEGER NOT NULL DEFAULT 1,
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
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `search_index` USING FTS4(`sourceGroup` TEXT NOT NULL, `itemId` TEXT NOT NULL, `titleText` TEXT NOT NULL, `bodyText` TEXT NOT NULL, tokenize=unicode61, notindexed=`sourceGroup`, notindexed=`itemId`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_case_detail` (
                        `vignette_id` TEXT NOT NULL, `status` TEXT NOT NULL, `source_file` TEXT NOT NULL,
                        `source_item_no` INTEGER NOT NULL, `probe` TEXT NOT NULL, `deductive_chain` TEXT NOT NULL,
                        `option_analysis` TEXT NOT NULL, `three_way` TEXT NOT NULL, `guideline_matrix` TEXT NOT NULL,
                        `dose_monitoring` TEXT NOT NULL, `transfer_question` TEXT NOT NULL, `pearl` TEXT NOT NULL,
                        `verified_by` TEXT NOT NULL, `verified_on` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_citation_audit` (
                        `vignette_id` TEXT NOT NULL, `citation_status` TEXT NOT NULL,
                        `flagged_citations` TEXT NOT NULL, `summary` TEXT NOT NULL, `audited_at` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `srs_state_v6` (
                        `item_type` TEXT NOT NULL, `item_id` TEXT NOT NULL, `stability` REAL NOT NULL,
                        `difficulty` REAL NOT NULL, `retrievability` REAL NOT NULL,
                        `last_review_at` INTEGER NOT NULL, `next_due_at` INTEGER NOT NULL,
                        `interval_days` INTEGER NOT NULL, `reps` INTEGER NOT NULL,
                        `lapses` INTEGER NOT NULL, `last_grade` INTEGER NOT NULL,
                        PRIMARY KEY(`item_type`, `item_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_leaf` (
                        `vignette_id` TEXT NOT NULL, `leaf_id` TEXT NOT NULL, `difficulty_tier` TEXT NOT NULL,
                        `trap_class` TEXT NOT NULL, `acuity` TEXT NOT NULL, `exam_families` TEXT NOT NULL,
                        `source` TEXT NOT NULL, `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tutor_case` (
                        `id` TEXT NOT NULL, `mode` TEXT NOT NULL, `topic` TEXT NOT NULL,
                        `stem_or_case` TEXT NOT NULL, `options_json` TEXT NOT NULL,
                        `answer_letter` TEXT NOT NULL, `full_response_json` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL, `saved_to_qbank` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    "INSERT INTO vignettes VALUES ('vig_v11','internal_medicine','ERMP 2027','HIGH','V11 Vignette','Existing stem','A','B','C','D','E','B','Probe','Chain','A||no','Issue||I||L','Eth','Pearl','Followup',0,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignette_attempts VALUES ('vig_v11','internal_medicine','B',1,45,0,2000)"
                )
                db.execSQL(
                    "INSERT INTO notebook_notes VALUES ('note_v11','nb1','internal_medicine','V11 Note','Faculty','ERMP','Topic','Flag','HIGH','Body','Audit',1,0,3000,'',0,'')"
                )
                db.execSQL(
                    "INSERT INTO anki_cards VALUES ('card_v11','CLOZE_TSV','internal_medicine','Front','Back','Extra','HIGH',0,0,3000,'',0)"
                )
                db.execSQL(
                    "INSERT INTO documents VALUES ('doc_v11','Harrison Extract','harrison.pdf','harrison.pdf','application/pdf','internal_medicine',12,5000,123456,1,3500,4)"
                )
                db.execSQL(
                    "INSERT INTO tutor_messages VALUES (1,'assistant','Existing tutor message','Search Grounding','',4000)"
                )
                db.execSQL(
                    "INSERT INTO tutor_case VALUES ('tc_v11','DRILL','Sepsis','Stem','[]','A','{}',4500,0)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v11Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
            .addMigrations(
                MedMasteryDatabase.MIGRATION_11_12,
                MedMasteryDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        try {
            // Every existing row must be preserved intact
            assertEquals("V11 Vignette", migratedDb.vignetteDao().getById("vig_v11")?.title)
            assertEquals(1, migratedDb.vignetteAttemptDao().getAllOnce().size)
            assertEquals(1, migratedDb.notebookNoteDao().getAllOnce().size)
            assertEquals(1, migratedDb.ankiCardDao().getAllOnce().size)
            assertEquals(1, migratedDb.documentDao().getAllDocumentsOnce().size)
            assertEquals(1, migratedDb.tutorMessageDao().getAllOnce().size)
            assertEquals(1, migratedDb.tutorCaseDao().getAllOnce().size)
            assertTrue(migratedDb.sourceDocumentDao().getAllOnce().isEmpty())

            // Verify exact source_document columns
            val cols = mutableListOf<String>()
            migratedDb.openHelper.readableDatabase.query("PRAGMA table_info(`source_document`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    cols.add(cursor.getString(nameIdx))
                }
            }
            assertEquals(
                listOf("id", "name", "mime_type", "size_bytes", "stored_path", "imported_at"),
                cols
            )
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun importFile_copiesIn1MbChunks_reportsProgress_andDisplaysInListWithSize(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freeSpace = 10L * 1024L * 1024L * 1024L
            val repo = SourceLibraryRepository(
                dao = db.sourceDocumentDao(),
                storageDir = storageDir,
                contentResolver = context.contentResolver,
                freeSpaceProvider = { freeSpace }
            )

            // 2.5 MB file forces multiple 1 MB chunk reads and progress updates
            val payload = ByteArray(2 * SOURCE_COPY_CHUNK_BYTES + 512 * 1024) { (it % 127).toByte() }
            val candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/oxford_handbook.pdf"),
                name = "Oxford Handbook.pdf",
                mimeType = "application/pdf",
                sizeBytes = payload.size.toLong()
            )
            val progressEvents = mutableListOf<SourceImportProgress>()

            val result = repo.importCandidate(
                candidate = candidate,
                streamOpener = { ByteArrayInputStream(payload) },
                onProgress = { progressEvents.add(it) }
            )

            assertTrue(result is SourceImportResult.Imported)
            val entity = (result as SourceImportResult.Imported).entity
            assertFalse(result.largeFileWarning)
            assertEquals(payload.size.toLong(), entity.sizeBytes)
            assertTrue(File(entity.storedPath).exists())
            assertEquals(payload.size.toLong(), File(entity.storedPath).length())
            assertTrue(progressEvents.size >= 3)
            assertEquals(payload.size.toLong(), progressEvents.last().copiedBytes)

            // Verify SourceLibraryScreen shows imported file, size, total size, and free space
            composeRule.setContent {
                MedMasteryTheme {
                    SourceLibraryScreen(
                        onBack = {},
                        repositoryOverride = repo
                    )
                }
            }
            composeRule.waitForIdle()

            val expectedSizeText = formatSourceSize(payload.size.toLong())
            composeRule.onNodeWithTag("source_library_import_file_button").assertIsDisplayed()
            composeRule.onNodeWithTag("source_library_import_folder_button").assertIsDisplayed()
            composeRule.onNodeWithTag("source_library_item_${entity.id}").assertIsDisplayed()
            composeRule.onNodeWithText("Oxford Handbook.pdf").assertIsDisplayed()
            composeRule.onNodeWithTag("source_library_item_size_${entity.id}")
                .assertTextContains(expectedSizeText, substring = true)
            composeRule.onNodeWithTag("source_library_total_size")
                .assertTextContains("Total size: $expectedSizeText", substring = true)
            composeRule.onNodeWithTag("source_library_free_space")
                .assertTextContains(formatSourceSize(freeSpace), substring = true)
        } finally {
            db.close()
        }
    }

    @Test
    fun importChecksFreeSpace_warnsAbove1Gb_refusesAbove3Gb_andRejectsRar(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repoLowSpace = SourceLibraryRepository(
                dao = db.sourceDocumentDao(),
                storageDir = storageDir,
                contentResolver = context.contentResolver,
                freeSpaceProvider = { 512L * 1024L } // 512 KB free
            )

            // 1. Insufficient free space stops before copying
            val twoMb = ByteArray(2 * 1024 * 1024)
            var streamOpened = false
            val spaceResult = repoLowSpace.importCandidate(
                candidate = SourceFileCandidate(
                    uri = Uri.parse("content://test/big.pdf"),
                    name = "big.pdf",
                    mimeType = "application/pdf",
                    sizeBytes = twoMb.size.toLong()
                ),
                streamOpener = {
                    streamOpened = true
                    ByteArrayInputStream(twoMb)
                }
            )
            assertTrue(spaceResult is SourceImportResult.InsufficientSpace)
            assertFalse(streamOpened)
            assertTrue(db.sourceDocumentDao().getAllOnce().isEmpty())
            assertEquals(0, storageDir.listFiles()?.size ?: 0)

            // 2. Above 1 GB triggers warning flag
            assertTrue(needsLargeFileWarning(SOURCE_WARN_BYTES + 1L))
            assertFalse(needsLargeFileWarning(SOURCE_WARN_BYTES))

            // 3. Above 3 GB is refused before opening stream
            val repoHugeSpace = SourceLibraryRepository(
                dao = db.sourceDocumentDao(),
                storageDir = storageDir,
                contentResolver = context.contentResolver,
                freeSpaceProvider = { 20L * 1024L * 1024L * 1024L }
            )
            val tooLargeResult = repoHugeSpace.importCandidate(
                candidate = SourceFileCandidate(
                    uri = Uri.parse("content://test/huge.zip"),
                    name = "huge.zip",
                    mimeType = "application/zip",
                    sizeBytes = SOURCE_MAX_BYTES + 1024L
                ),
                streamOpener = { error("Stream must not be opened for > 3 GB files") }
            )
            assertTrue(tooLargeResult is SourceImportResult.RefusedTooLarge)

            // 4. Multi-part RAR is refused with the multi-part prompt message
            val rarResult = repoHugeSpace.importCandidate(
                candidate = SourceFileCandidate(
                    uri = Uri.parse("content://test/archive.part1.rar"),
                    name = "archive.part1.rar",
                    mimeType = "application/x-rar-compressed",
                    sizeBytes = 1024L
                ),
                streamOpener = { error("Stream must not be opened for multi-part RAR files") }
            )
            assertTrue(rarResult is SourceImportResult.RefusedUnsupported)
            val rarRefused = rarResult as SourceImportResult.RefusedUnsupported
            assertTrue(rarRefused.isRar)
            assertEquals(SOURCE_MULTIPART_RAR_MESSAGE, rarRefused.message)
        } finally {
            db.close()
        }
    }

    @Test
    fun deletingOneSource_leavesOtherSources_ankiCards_andLibraryItemsUntouched(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            // Seed existing Anki card and Library document
            db.ankiCardDao().insert(
                AnkiCardEntity(
                    id = "keep_card_1",
                    track = "CLOZE_TSV",
                    subjectTrackId = "internal_medicine",
                    front = "Keep front",
                    back = "Keep back",
                    extra = "",
                    confidenceTag = "HIGH",
                    isMastered = false,
                    isAiGenerated = false,
                    createdAt = 1000L
                )
            )
            db.documentDao().insertDocument(
                DocumentEntity(
                    id = "keep_doc_1",
                    title = "Existing Library Doc",
                    originalFileName = "existing.pdf",
                    storedFileName = "existing.pdf",
                    mimeType = "application/pdf",
                    subjectTrackId = "internal_medicine",
                    pageCount = 5,
                    characterCount = 1200,
                    fileSizeBytes = 50000L,
                    hasExtractableText = true,
                    importedAt = 1000L
                )
            )

            val repo = SourceLibraryRepository(
                dao = db.sourceDocumentDao(),
                storageDir = storageDir,
                contentResolver = context.contentResolver,
                freeSpaceProvider = { 5L * 1024L * 1024L * 1024L }
            )

            val src1 = (repo.importCandidate(
                candidate = SourceFileCandidate(
                    uri = Uri.parse("content://test/one.pdf"),
                    name = "First Source.pdf",
                    mimeType = "application/pdf",
                    sizeBytes = 2048L
                ),
                streamOpener = { ByteArrayInputStream(ByteArray(2048) { 1 }) }
            ) as SourceImportResult.Imported).entity

            val src2 = (repo.importCandidate(
                candidate = SourceFileCandidate(
                    uri = Uri.parse("content://test/two.apkg"),
                    name = "Second Deck.apkg",
                    mimeType = "application/octet-stream",
                    sizeBytes = 4096L
                ),
                streamOpener = { ByteArrayInputStream(ByteArray(4096) { 2 }) }
            ) as SourceImportResult.Imported).entity

            assertTrue(File(src1.storedPath).exists())
            assertTrue(File(src2.storedPath).exists())

            composeRule.setContent {
                MedMasteryTheme {
                    SourceLibraryScreen(
                        onBack = {},
                        repositoryOverride = repo
                    )
                }
            }
            composeRule.waitForIdle()

            // Delete only src1 via UI dialog
            composeRule.onNodeWithTag("source_library_delete_${src1.id}").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("source_library_delete_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("source_library_delete_confirm").performClick()
            composeRule.waitForIdle()

            // src1 file & row removed
            assertFalse(File(src1.storedPath).exists())
            assertTrue(db.sourceDocumentDao().getById(src1.id) == null)
            composeRule.onNodeWithTag("source_library_item_${src1.id}").assertDoesNotExist()

            // src2, Anki card, and existing library document are untouched
            assertTrue(File(src2.storedPath).exists())
            assertEquals(src2.id, db.sourceDocumentDao().getById(src2.id)?.id)
            composeRule.onNodeWithTag("source_library_item_${src2.id}").assertIsDisplayed()
            assertEquals(1, db.ankiCardDao().getAllOnce().size)
            assertEquals("keep_card_1", db.ankiCardDao().getAllOnce().single().id)
            assertEquals(1, db.documentDao().getAllDocumentsOnce().size)
            assertEquals("keep_doc_1", db.documentDao().getAllDocumentsOnce().single().id)
        } finally {
            db.close()
        }
    }

    @Test
    fun libraryScreen_showsSourceLibraryEntryPoint() {
        composeRule.setContent {
            MedMasteryTheme {
                LibraryScreen(
                    documents = emptyList(),
                    notes = emptyList(),
                    ankiCards = emptyList(),
                    bookmarks = emptyList(),
                    summaries = emptyList(),
                    summaryUiState = LibrarySummaryUiState.Idle,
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
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_open_source_library_card").assertIsDisplayed()
        composeRule.onNodeWithText("Source Library").assertIsDisplayed()
    }
}
