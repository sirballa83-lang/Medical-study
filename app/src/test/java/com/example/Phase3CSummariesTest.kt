package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.LibrarySummaryCoordinator
import com.example.data.local.LibrarySummaryUiState
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.SummaryQuotaStore
import com.example.data.model.DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC
import com.example.data.model.SUMMARY_PROVENANCE_NOTICE
import com.example.data.model.SUMMARY_TUTOR_INSTRUCTION
import com.example.data.model.SubjectTrack
import com.example.data.model.SummaryLength
import com.example.data.model.formatSummarySourceLabel
import com.example.data.model.splitPageRangeIntoChunks
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3CSummariesTest {

    private fun sampleDoc(
        id: String = "doc_sum_1",
        title: String = "Harrison Cardiology Ch 1",
        pageCount: Int = 25
    ) = DocumentEntity(
        id = id,
        title = title,
        originalFileName = "$title.pdf",
        storedFileName = "$id.pdf",
        mimeType = "application/pdf",
        subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
        pageCount = pageCount,
        characterCount = pageCount * 200,
        fileSizeBytes = 64_000L,
        hasExtractableText = true,
        importedAt = 1000L,
        lastPageRead = 1
    )

    private fun seedPages(docId: String, pageCount: Int): List<DocumentPageEntity> =
        (1..pageCount).map { pageNo ->
            DocumentPageEntity(
                documentId = docId,
                pageNumber = pageNo,
                text = "Unique text on page $pageNo for clinical board revision."
            )
        }

    @Test
    fun `setup and range selection trigger zero gemini calls until confirm and 25 pages chunk into 20 plus 5`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val quotaPrefsName = "med_mastery_summary_quota"
        context.getSharedPreferences(quotaPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val quotaStore = SummaryQuotaStore(context)
            val doc = sampleDoc(id = "doc_25p", title = "Surgery ATLS 11th", pageCount = 25)
            db.documentDao().insertDocumentWithPages(doc, seedPages(doc.id, 25))

            val capturedCalls = mutableListOf<Triple<Int, Int, String>>()
            val coordinator = LibrarySummaryCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { pagesText, chunk, length, instruction ->
                assertEquals(SUMMARY_TUTOR_INSTRUCTION, instruction)
                assertEquals(SummaryLength.STANDARD, length)
                capturedCalls.add(Triple(chunk.startPage, chunk.endPage, pagesText))
                "## Board Summary\n- Pearl for pp. ${chunk.startPage}-${chunk.endPage} [CHECK]"
            }

            // 1. Open setup & edit range/length: MUST make 0 Gemini calls
            coordinator.openSetup(doc, nowMillis = 1_700_000_000_000L)
            coordinator.updateRangeAndLength(1, 25, SummaryLength.STANDARD, nowMillis = 1_700_000_000_000L)
            assertEquals(0, capturedCalls.size)

            val cfg = coordinator.uiState.value as LibrarySummaryUiState.Configuring
            assertEquals(2, cfg.chunks.size)
            assertEquals(1..20, cfg.chunks[0].startPage..cfg.chunks[0].endPage)
            assertEquals(21..25, cfg.chunks[1].startPage..cfg.chunks[1].endPage)
            assertEquals(DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC, cfg.remainingToday)

            // 2. Confirm sends ONLY chunk 1 (pp. 1-20), saves immediately, and pauses before chunk 2
            coordinator.confirmAndStart(nowMillis = 1_700_000_000_000L)
            assertEquals(1, capturedCalls.size)
            assertEquals(1, capturedCalls[0].first)
            assertEquals(20, capturedCalls[0].second)
            assertTrue(capturedCalls[0].third.contains("[Page 1]"))
            assertTrue(capturedCalls[0].third.contains("[Page 20]"))
            assertFalse(capturedCalls[0].third.contains("[Page 21]"))

            val savedAfterChunk1 = db.documentSummaryDao().getSummariesForDocumentOnce(doc.id)
            assertEquals(1, savedAfterChunk1.size)
            assertEquals(1, savedAfterChunk1[0].startPage)
            assertEquals(20, savedAfterChunk1[0].endPage)

            val awaiting = coordinator.uiState.value as LibrarySummaryUiState.AwaitingNextChunk
            assertEquals(1, awaiting.completedChunk.chunkIndex)
            assertEquals(2, awaiting.nextChunk.chunkIndex)
            assertEquals(21, awaiting.nextChunk.startPage)
            assertEquals(25, awaiting.nextChunk.endPage)
            assertEquals(9, awaiting.remainingToday)

            // 3. Continue with chunk 2 (pp. 21-25)
            coordinator.continueWithNextChunk(nowMillis = 1_700_000_000_000L)
            assertEquals(2, capturedCalls.size)
            assertEquals(21, capturedCalls[1].first)
            assertEquals(25, capturedCalls[1].second)
            assertTrue(capturedCalls[1].third.contains("[Page 21]"))
            assertTrue(capturedCalls[1].third.contains("[Page 25]"))
            assertFalse(capturedCalls[1].third.contains("[Page 20]"))

            val completed = coordinator.uiState.value as LibrarySummaryUiState.Completed
            assertEquals(2, completed.savedChunksCount)
            assertEquals(8, completed.remainingToday)

            val savedAll = db.documentSummaryDao().getSummariesForDocumentOnce(doc.id)
            assertEquals(2, savedAll.size)
            assertEquals("From: Surgery ATLS 11th, pp. 1-20", formatSummarySourceLabel(doc.title, 1, 20))
            assertEquals("AI summary from your document. Verify before relying.", SUMMARY_PROVENANCE_NOTICE)

            // Deleting one summary removes only that summary and leaves the other + document intact
            val chunk1Id = savedAll.first { it.startPage == 1 }.id
            repo.deleteDocumentSummary(chunk1Id)
            val afterDelete = db.documentSummaryDao().getSummariesForDocumentOnce(doc.id)
            assertEquals(1, afterDelete.size)
            assertEquals(21, afterDelete.first().startPage)
            assertEquals(1, db.documentDao().getAllDocumentsOnce().size)
        } finally {
            context.getSharedPreferences(quotaPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `daily quota of 10 requests per document persists and blocks 11th request while resetting next day`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val quotaPrefsName = "med_mastery_summary_quota"
        context.getSharedPreferences(quotaPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val doc = sampleDoc(id = "doc_limit", title = "Ethics 2025", pageCount = 5)
            db.documentDao().insertDocumentWithPages(doc, seedPages(doc.id, 5))

            val day1Millis = 1_700_000_000_000L
            val day2Millis = day1Millis + 24L * 60L * 60L * 1000L
            var totalGeminiCalls = 0

            val store1 = SummaryQuotaStore(context)
            val coordinator1 = LibrarySummaryCoordinator(
                repository = repo,
                quotaStore = store1,
                serviceHandlesTransientFallback = false
            ) { _, chunk, _, _ ->
                totalGeminiCalls++
                "Summary #$totalGeminiCalls pp.${chunk.startPage}-${chunk.endPage}"
            }

            // Execute 10 successful summary requests on Day 1
            repeat(DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC) {
                coordinator1.openSetup(doc, nowMillis = day1Millis)
                coordinator1.confirmAndStart(nowMillis = day1Millis)
                assertTrue(coordinator1.uiState.value is LibrarySummaryUiState.Completed)
            }
            assertEquals(10, totalGeminiCalls)

            // Recreate store + coordinator (simulating app restart): 11th request MUST be blocked with 0 Gemini calls
            val store2 = SummaryQuotaStore(context)
            assertEquals(0, store2.getRemainingToday(doc.id, day1Millis))

            val coordinator2 = LibrarySummaryCoordinator(
                repository = repo,
                quotaStore = store2,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _ ->
                totalGeminiCalls++
                "Should never run"
            }

            coordinator2.openSetup(doc, nowMillis = day1Millis)
            val cfg = coordinator2.uiState.value as LibrarySummaryUiState.Configuring
            assertEquals(0, cfg.remainingToday)

            coordinator2.confirmAndStart(nowMillis = day1Millis)
            val blockedState = coordinator2.uiState.value as LibrarySummaryUiState.Error
            assertTrue(blockedState.message.contains("Daily limit", ignoreCase = true))
            assertEquals("11th request must make zero Gemini calls", 10, totalGeminiCalls)

            // Next calendar day resets remaining quota to 10
            assertEquals(DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC, store2.getRemainingToday(doc.id, day2Millis))
        } finally {
            context.getSharedPreferences(quotaPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `failures retry at most once for transient errors zero times for app check and preserve earlier summaries`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val quotaPrefsName = "med_mastery_summary_quota"
        context.getSharedPreferences(quotaPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val quotaStore = SummaryQuotaStore(context)
            val doc = sampleDoc(id = "doc_err", title = "Pediatrics STG", pageCount = 25)
            db.documentDao().insertDocumentWithPages(doc, seedPages(doc.id, 25))
            val now = 1_700_000_000_000L

            // Chunk 1 succeeds; Chunk 2 fails with no internet (UnknownHostException) -> max 1 retry (2 calls on chunk 2)
            var chunk1Calls = 0
            var chunk2Calls = 0
            val networkCoord = LibrarySummaryCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, chunk, _, _ ->
                if (chunk.chunkIndex == 1) {
                    chunk1Calls++
                    "Chunk 1 saved ok"
                } else {
                    chunk2Calls++
                    throw UnknownHostException("Unable to resolve host generativelanguage.googleapis.com")
                }
            }
            networkCoord.openSetup(doc, now)
            networkCoord.confirmAndStart(now)
            assertTrue(networkCoord.uiState.value is LibrarySummaryUiState.AwaitingNextChunk)
            networkCoord.continueWithNextChunk(now)

            val netErr = networkCoord.uiState.value as LibrarySummaryUiState.Error
            assertTrue(netErr.message.contains("internet", ignoreCase = true))
            assertEquals(1, chunk1Calls)
            assertEquals("No-internet must retry at most once (1 initial + 1 retry)", 2, chunk2Calls)
            assertEquals(1, netErr.savedChunksCount)
            assertEquals("Earlier chunk summary must stay saved", 1, db.documentSummaryDao().getSummariesForDocumentOnce(doc.id).size)
            assertEquals("Failed request must not consume daily quota", 9, quotaStore.getRemainingToday(doc.id, now))

            // App Check 403 error -> 0 retries (exact 1 call)
            var appCheckCalls = 0
            val appCheckCoord = LibrarySummaryCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _ ->
                appCheckCalls++
                throw IllegalStateException("HTTP 403 PERMISSION_DENIED: Firebase App Check token is invalid.")
            }
            appCheckCoord.openSetup(doc, now)
            appCheckCoord.updateRangeAndLength(1, 5, SummaryLength.SHORT, now)
            appCheckCoord.confirmAndStart(now)

            val acErr = appCheckCoord.uiState.value as LibrarySummaryUiState.Error
            assertTrue(acErr.message.contains("App Check", ignoreCase = true))
            assertEquals("App Check rejection must NOT auto-retry", 1, appCheckCalls)

            // Quota 429 error -> max 1 retry (exact 2 calls)
            var quotaCalls = 0
            val quotaCoord = LibrarySummaryCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _ ->
                quotaCalls++
                throw IllegalStateException("HTTP 429 RESOURCE_EXHAUSTED: Quota exceeded for requests per minute")
            }
            quotaCoord.openSetup(doc, now)
            quotaCoord.updateRangeAndLength(1, 5, SummaryLength.SHORT, now)
            quotaCoord.confirmAndStart(now)

            val qErr = quotaCoord.uiState.value as LibrarySummaryUiState.Error
            assertTrue(qErr.message.contains("quota", ignoreCase = true))
            assertEquals("Quota exceeded must retry at most once", 2, quotaCalls)
            // Original document & earlier saved chunk remain untouched
            assertEquals(1, db.documentDao().getAllDocumentsOnce().size)
            assertEquals(1, db.documentSummaryDao().getSummariesForDocumentOnce(doc.id).size)
        } finally {
            context.getSharedPreferences(quotaPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `migration 4 to 5 preserves all v4 rows creates document_summaries and cascades document delete`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v4_v5_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v4Callback = object : SupportSQLiteOpenHelper.Callback(4) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notebook_notes` (
                        `id` TEXT NOT NULL, `notebookId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL, `speakerFaculty` TEXT NOT NULL, `examFocus` TEXT NOT NULL,
                        `primaryTopics` TEXT NOT NULL, `auditFlag` TEXT NOT NULL, `confidenceTag` TEXT NOT NULL,
                        `cleanedMarkdown` TEXT NOT NULL, `auditCorrectionNote` TEXT NOT NULL,
                        `isBookmarked` INTEGER NOT NULL, `isUserIngested` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        `sourceDocumentId` TEXT NOT NULL DEFAULT '', `sourcePage` INTEGER NOT NULL DEFAULT 0, `userComment` TEXT NOT NULL DEFAULT '',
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
                        `createdAt` INTEGER NOT NULL,
                        `sourceDocumentId` TEXT NOT NULL DEFAULT '', `sourcePage` INTEGER NOT NULL DEFAULT 0,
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

                // Seed v4 rows across all tables
                db.execSQL("INSERT INTO documents VALUES ('d4','Ethiopia STG','STG.pdf','d4.pdf','application/pdf','internal_medicine',12,1800,50000,1,9000,4)")
                db.execSQL("INSERT INTO document_pages (documentId, pageNumber, text) VALUES ('d4',1,'Severe malaria IV artesunate.')")
                db.execSQL("INSERT INTO document_bookmarks VALUES ('d4',4,9500)")
                db.execSQL("INSERT INTO notebook_notes VALUES ('n4','library_notes','internal_medicine','From: Ethiopia STG, p. 4','Ethiopia STG','Local Library Note','Ethiopia STG','Local Document Excerpt','HIGH','Artesunate dosing','',0,0,1000,'d4',4,'Check weight cutoff')")
                db.execSQL("INSERT INTO vignettes VALUES ('v4','surgery','Step3','HIGH','Shock','Stem','A','B','C','D','','B','P1','P2','A||x','P4','Eth','P5','Sim',0,1000)")
                db.execSQL("INSERT INTO vignette_attempts VALUES ('v4','surgery','B',1,20,0,2000)")
                db.execSQL("INSERT INTO anki_cards VALUES ('c4','VIGNETTE_BASIC_HTML','internal_medicine','Malaria DOC?','IV Artesunate','Ethiopia STG','LOCAL',0,0,3000,'d4',4)")
                db.execSQL("INSERT INTO tutor_messages (role, content, modeLabel, groundingSources, createdAt) VALUES ('user','Next step?','Socratic','',4000)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v4Callback)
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
                MedMasteryDatabase.MIGRATION_5_6,
                MedMasteryDatabase.MIGRATION_6_7,
                MedMasteryDatabase.MIGRATION_7_8,
                MedMasteryDatabase.MIGRATION_8_9,
                MedMasteryDatabase.MIGRATION_9_10,
                MedMasteryDatabase.MIGRATION_10_11,
                MedMasteryDatabase.MIGRATION_11_12,
                MedMasteryDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        try {
            val docs = migratedDb.documentDao().getAllDocumentsOnce()
            assertEquals(1, docs.size)
            assertEquals(4, docs.first().lastPageRead)
            assertEquals(1, migratedDb.documentBookmarkDao().getBookmarksForDocumentOnce("d4").size)
            assertEquals(1, migratedDb.notebookNoteDao().getAllOnce().size)
            assertEquals(1, migratedDb.ankiCardDao().getAllOnce().size)
            assertEquals(1, migratedDb.vignetteAttemptDao().getAllOnce().size)
            assertEquals(1, migratedDb.tutorMessageDao().getAllOnce().size)

            // Save summary in v5 table & verify privacy + account switch survival + cascade delete
            val repo = MedRepository(migratedDb, context)
            val savedSummary = repo.saveDocumentSummary(
                documentId = "d4",
                startPage = 1,
                endPage = 12,
                summaryText = "## High-Yield Summary\n- Artesunate 2.4 mg/kg [CHECK]"
            )!!
            assertEquals(1, migratedDb.documentSummaryDao().getSummariesForDocumentOnce("d4").size)
            assertEquals(savedSummary.id, migratedDb.documentSummaryDao().getAllOnce().first().id)

            // Account switch must NEVER delete summaries
            val syncPrefs = context.getSharedPreferences("med_mastery_sync_meta", Context.MODE_PRIVATE)
            syncPrefs.edit().clear().commit()
            repo.prepareForAuthenticatedUser("uid_user_1")
            repo.markUserSynced("uid_user_1")
            repo.prepareForAuthenticatedUser("uid_user_2")
            assertEquals("Summaries must survive account switch", 1, migratedDb.documentSummaryDao().getAllOnce().size)
            syncPrefs.edit().clear().commit()

            // Deleting parent document cascades to document_summaries
            migratedDb.documentDao().deleteDocumentById("d4")
            assertTrue(
                "Deleting document must cascade-delete document_summaries",
                migratedDb.documentSummaryDao().getSummariesForDocumentOnce("d4").isEmpty()
            )
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `chunk splitter respects 20 page ceiling across boundary inputs`() {
        val single = splitPageRangeIntoChunks(5, 5)
        assertEquals(1, single.size)
        assertEquals(5..5, single[0].startPage..single[0].endPage)

        val exact20 = splitPageRangeIntoChunks(1, 20)
        assertEquals(1, exact20.size)

        val fortyFive = splitPageRangeIntoChunks(1, 45)
        assertEquals(3, fortyFive.size)
        assertEquals(1..20, fortyFive[0].startPage..fortyFive[0].endPage)
        assertEquals(21..40, fortyFive[1].startPage..fortyFive[1].endPage)
        assertEquals(41..45, fortyFive[2].startPage..fortyFive[2].endPage)
    }
}
