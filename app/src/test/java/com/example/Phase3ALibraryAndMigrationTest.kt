package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.LibraryImportOutcome
import com.example.data.local.LibraryStorageAndExtractor
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.model.LibraryDocFormat
import com.example.data.model.MAX_LIBRARY_FILE_BYTES
import com.example.data.model.SCANNED_PDF_WARNING_MESSAGE
import com.example.data.model.SUBJECT_OTHER_ID
import com.example.data.model.SubjectTrack
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3ALibraryAndMigrationTest {

    private fun createInMemoryV3Db(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun createTextPdf(context: Context, outFile: File, pageTexts: List<String>) {
        LibraryStorageAndExtractor.ensurePdfBoxInitialized(context)
        PDDocument().use { doc ->
            pageTexts.forEach { text ->
                val page = PDPage()
                doc.addPage(page)
                if (text.isNotEmpty()) {
                    PDPageContentStream(doc, page).use { stream ->
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 12f)
                        stream.newLineAtOffset(50f, 700f)
                        stream.showText(text)
                        stream.endText()
                    }
                }
            }
            doc.save(outFile)
        }
    }

    @Test
    fun `imported pdf with text stores page count extracts text and is searchable case-insensitively`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryV3Db(context)
        try {
            val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
            val storedFile = File(libraryDir, "doc_test_text.pdf")
            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf(
                    "Tension pneumothorax requires immediate needle decompression.",
                    "Ethiopian STG recommends Oxytocin for postpartum hemorrhage."
                )
            )

            val progressEvents = mutableListOf<Pair<Int, Int>>()
            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_test_text",
                title = "ATLS_and_STG_Notes",
                originalFileName = "ATLS_and_STG_Notes.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF,
                subjectTrackId = SubjectTrack.SURGERY.id,
                onExtractingProgress = { current, total -> progressEvents.add(current to total) }
            )

            assertTrue(outcome is LibraryImportOutcome.Success)
            val savedDoc = (outcome as LibraryImportOutcome.Success).document
            assertEquals(2, savedDoc.pageCount)
            assertTrue(savedDoc.hasExtractableText)
            assertTrue(savedDoc.characterCount > 20)
            assertEquals(listOf(1 to 2, 2 to 2), progressEvents)

            val pages = db.documentDao().getPagesForDocument("doc_test_text")
            assertEquals(2, pages.size)
            assertTrue(pages[0].text.contains("pneumothorax"))
            assertTrue(pages[1].text.contains("Oxytocin"))

            // Case-insensitive search returns document title, page number, and snippet
            val rows = db.documentDao().searchPages("oxytocin")
            val results = LibraryStorageAndExtractor.toSearchResults(rows, "OXYTOCIN")
            assertEquals(1, results.size)
            assertEquals("ATLS_and_STG_Notes", results.first().documentTitle)
            assertEquals(2, results.first().pageNumber)
            assertTrue(results.first().snippet.contains("Oxytocin", ignoreCase = true))
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, "doc_test_text.pdf")
            db.close()
        }
    }

    @Test
    fun `scanned pdf with no extractable text saves document shows scanned message and does not crash`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryV3Db(context)
        try {
            val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
            val storedFile = File(libraryDir, "doc_scanned.pdf")
            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf("", "   ")
            )

            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_scanned",
                title = "Scanned_Atlas",
                originalFileName = "Scanned_Atlas.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF,
                subjectTrackId = SUBJECT_OTHER_ID
            )

            assertTrue(outcome is LibraryImportOutcome.ScannedPdf)
            val scanned = outcome as LibraryImportOutcome.ScannedPdf
            assertEquals(SCANNED_PDF_WARNING_MESSAGE, scanned.message)
            assertEquals(2, scanned.document.pageCount)
            assertEquals(0, scanned.document.characterCount)
            assertFalse(scanned.document.hasExtractableText)
            assertTrue(storedFile.exists())

            val docs = db.documentDao().getAllDocumentsOnce()
            assertEquals(1, docs.size)
            assertEquals("Scanned_Atlas", docs.first().title)
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, "doc_scanned.pdf")
            db.close()
        }
    }

    @Test
    fun `corrupt pdf cleans up partial file copy and inserts no orphaned rows`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryV3Db(context)
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "doc_corrupt.pdf")
        try {
            storedFile.writeText("THIS IS NOT A VALID PDF FILE")
            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_corrupt",
                title = "Broken",
                originalFileName = "Broken.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF
            )

            assertTrue(outcome is LibraryImportOutcome.Error)
            assertFalse("Corrupt copy must be deleted", storedFile.exists())
            assertTrue(db.documentDao().getAllDocumentsOnce().isEmpty())
        } finally {
            storedFile.delete()
            db.close()
        }
    }

    @Test
    fun `deleting a document removes both its private file and its document_pages rows`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryV3Db(context)
        val repository = MedRepository(db, context)
        try {
            val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
            val storedFile = File(libraryDir, "doc_delete_me.txt")
            storedFile.writeText("Sample clinical note about eclampsia magnesium sulfate protocol.")

            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_delete_me",
                title = "Eclampsia_Note",
                originalFileName = "Eclampsia_Note.txt",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.TXT,
                subjectTrackId = SubjectTrack.GYNOBS.id
            )
            assertTrue(outcome is LibraryImportOutcome.Success)
            val doc = (outcome as LibraryImportOutcome.Success).document
            assertTrue(storedFile.exists())
            assertEquals(1, db.documentDao().getPagesForDocument(doc.id).size)

            repository.deleteLibraryDocument(doc)

            assertFalse("Private file in filesDir/library/ must be deleted", storedFile.exists())
            assertTrue(db.documentDao().getPagesForDocument(doc.id).isEmpty())
            assertTrue(db.documentDao().getAllDocumentsOnce().isEmpty())
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, "doc_delete_me.txt")
            db.close()
        }
    }

    @Test
    fun `txt splitting paginates near 3000 characters and oversized file is rejected before copying`() = runTest {
        val longText = buildString {
            repeat(150) { i ->
                append("Clinical paragraph #$i detailing antimicrobial stewardship and renal dosing adjustments.\n")
            }
        }
        val chunks = LibraryStorageAndExtractor.splitTextIntoPages(longText, targetChars = 3000)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 3000 })

        assertEquals(LibraryDocFormat.PDF, LibraryStorageAndExtractor.detectSupportedFormat("notes.pdf", null))
        assertEquals(LibraryDocFormat.TXT, LibraryStorageAndExtractor.detectSupportedFormat("notes.txt", null))
        assertEquals(LibraryDocFormat.MD, LibraryStorageAndExtractor.detectSupportedFormat("readme.md", "application/octet-stream"))
        assertEquals(null, LibraryStorageAndExtractor.detectSupportedFormat("slides.pptx", "application/octet-stream"))

        // Reject > 250 MB before copying into filesDir/library/
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryV3Db(context)
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val beforeFiles = libraryDir.listFiles()?.toSet().orEmpty()
        try {
            val oversizedUri = Uri.parse("content://com.example.test.library/huge_textbook.pdf")
            val provider = object : ContentProvider() {
                override fun onCreate(): Boolean = true
                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?
                ): Cursor {
                    return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                        addRow(arrayOf<Any>("huge_textbook.pdf", MAX_LIBRARY_FILE_BYTES + 1024L))
                    }
                }
                override fun getType(uri: Uri): String = "application/pdf"
                override fun insert(uri: Uri, values: ContentValues?): Uri? = null
                override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
                override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
            }
            org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("com.example.test.library", provider)

            val outcome = LibraryStorageAndExtractor.importDocumentFromUri(
                context = context,
                db = db,
                uri = oversizedUri
            )
            assertTrue(outcome is LibraryImportOutcome.Error)
            assertTrue((outcome as LibraryImportOutcome.Error).message.contains("250 MB"))
            val afterFiles = libraryDir.listFiles()?.toSet().orEmpty()
            assertEquals("No file should be copied for > 250 MB input", beforeFiles, afterFiles)
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 2 to 3 preserves all existing v2 rows and adds functional library tables`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v2_v3_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v2Callback = object : SupportSQLiteOpenHelper.Callback(2) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notebook_notes` (
                        `id` TEXT NOT NULL, `notebookId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL, `speakerFaculty` TEXT NOT NULL, `examFocus` TEXT NOT NULL,
                        `primaryTopics` TEXT NOT NULL, `auditFlag` TEXT NOT NULL, `confidenceTag` TEXT NOT NULL,
                        `cleanedMarkdown` TEXT NOT NULL, `auditCorrectionNote` TEXT NOT NULL,
                        `isBookmarked` INTEGER NOT NULL, `isUserIngested` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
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
                    "INSERT INTO notebook_notes VALUES ('n1','nb1','surgery','Trauma','Fac','Step3','ATLS','OK','HIGH','Body','',1,1,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignettes VALUES ('v1','surgery','Step3','HIGH','Shock','Stem','A','B','C','D','','B','P1','P2','A||x','P4','Eth','P5','Sim',0,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignette_attempts VALUES ('v1','surgery','A',0,37,0,2000)"
                )
                db.execSQL(
                    "INSERT INTO test_blocks VALUES ('tb1','surgery','ALL','TEST',60,'[\"v1\"]','{}','{\"v1\":\"A\"}','{\"v1\":37}','[]',0,23,0,2000,0,2050)"
                )
                db.execSQL(
                    "INSERT INTO wrong_answer_logs VALUES ('v1',2100,'surgery','STEP_3','A','B','KNOWLEDGE_GAP','Check ATLS',37)"
                )
                db.execSQL(
                    "INSERT INTO anki_cards VALUES ('c1','CLOZE_TSV','surgery','Front','Back','Extra','HIGH',1,0,3000)"
                )
                db.execSQL(
                    "INSERT INTO tutor_messages (role, content, modeLabel, groundingSources, createdAt) VALUES ('user','Next step?','Socratic','',4000)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v2Callback)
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
            // Confirm all v2 rows survived intact
            val attempts = migratedDb.vignetteAttemptDao().getAllOnce()
            assertEquals(1, attempts.size)
            assertEquals("v1", attempts.first().vignetteId)
            assertEquals(37, attempts.first().timeSpentSeconds)

            val unfinishedBlock = migratedDb.testBlockDao().getUnfinishedBlockOnce()
            assertEquals("tb1", unfinishedBlock?.id)

            val wrongLogs = migratedDb.wrongAnswerLogDao().getAllOnce()
            assertEquals(1, wrongLogs.size)
            assertEquals("Check ATLS", wrongLogs.first().note)

            assertEquals(1, migratedDb.notebookNoteDao().getAllOnce().size)
            assertEquals(1, migratedDb.ankiCardDao().getAllOnce().size)
            assertEquals(1, migratedDb.tutorMessageDao().getAllOnce().size)

            // Confirm v3 tables work cleanly after migration
            val doc = com.example.data.local.DocumentEntity(
                id = "doc_migrated",
                title = "Migrated Guide",
                originalFileName = "Migrated_Guide.md",
                storedFileName = "doc_migrated.md",
                mimeType = "text/markdown",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 1,
                characterCount = 42,
                fileSizeBytes = 42L,
                hasExtractableText = true,
                importedAt = 5000L
            )
            migratedDb.documentDao().insertDocumentWithPages(
                doc,
                listOf(
                    com.example.data.local.DocumentPageEntity(
                        documentId = "doc_migrated",
                        pageNumber = 1,
                        text = "Harrison's heart failure guideline update."
                    )
                )
            )
            val hits = migratedDb.documentDao().searchPages("harrison")
            assertEquals(1, hits.size)
            assertEquals("Migrated Guide", hits.first().documentTitle)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }
}
