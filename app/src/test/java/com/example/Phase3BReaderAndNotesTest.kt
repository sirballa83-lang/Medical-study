package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.LIBRARY_NOTES_NOTEBOOK_ID
import com.example.data.model.MAX_LIBRARY_NOTE_CHARS
import com.example.data.model.SubjectTrack
import com.example.data.model.formatLibrarySourceLabel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3BReaderAndNotesTest {

    private fun openFileDb(context: Context, dbName: String): MedMasteryDatabase {
        return Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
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
    }

    private fun sampleDoc(
        id: String = "doc_stgs",
        title: String = "Ethiopian STG 2021",
        subject: String = SubjectTrack.INTERNAL_MEDICINE.id,
        pageCount: Int = 20
    ) = DocumentEntity(
        id = id,
        title = title,
        originalFileName = "$title.pdf",
        storedFileName = "$id.pdf",
        mimeType = "application/pdf",
        subjectTrackId = subject,
        pageCount = pageCount,
        characterCount = 4500,
        fileSizeBytes = 102400L,
        hasExtractableText = true,
        importedAt = 1000L,
        lastPageRead = 1
    )

    @Test
    fun `reading position persists after closing and reopening database`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "reader_pos_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        try {
            val db1 = openFileDb(context, dbName)
            val repo1 = MedRepository(db1, context)
            val doc = sampleDoc(id = "doc_pos_1", pageCount = 15)
            db1.documentDao().insertDocumentWithPages(
                doc,
                listOf(
                    DocumentPageEntity(documentId = "doc_pos_1", pageNumber = 1, text = "Page 1 content"),
                    DocumentPageEntity(documentId = "doc_pos_1", pageNumber = 9, text = "Page 9 shock protocol")
                )
            )
            repo1.updateDocumentLastPageRead("doc_pos_1", 9)
            db1.close()

            // Re-open database as if app restarted
            val db2 = openFileDb(context, dbName)
            val docs = db2.documentDao().getAllDocumentsOnce()
            assertEquals(1, docs.size)
            assertEquals(9, docs.first().lastPageRead)
            db2.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `note saved from page 12 stores page 12 selected text up to 1000 chars and local-only flags`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MedRepository(db, context)
            val doc = sampleDoc(id = "doc_note_p12", title = "Harrison Trauma", subject = SubjectTrack.SURGERY.id)
            db.documentDao().insertDocumentWithPages(
                doc,
                listOf(DocumentPageEntity(documentId = doc.id, pageNumber = 12, text = "ATLS 11th tension PTX"))
            )

            val selectedText = "Needle decompression in adults should target 4th/5th intercostal space anterior to midaxillary line."
            val saved = repo.saveLibraryNote(
                document = doc,
                page = 12,
                selectedText = selectedText,
                comment = "Verify 2nd vs 4th/5th ICS on ATLS 11th"
            )
            assertNotNull(saved)
            saved!!
            assertEquals(LIBRARY_NOTES_NOTEBOOK_ID, saved.notebookId)
            assertEquals(doc.id, saved.sourceDocumentId)
            assertEquals(12, saved.sourcePage)
            assertEquals(selectedText, saved.cleanedMarkdown)
            assertEquals("Verify 2nd vs 4th/5th ICS on ATLS 11th", saved.userComment)
            assertFalse("Library note must have isBookmarked = false", saved.isBookmarked)
            assertFalse("Library note must have isUserIngested = false", saved.isUserIngested)
            assertEquals("From: Harrison Trauma, p. 12", formatLibrarySourceLabel(doc.title, saved.speakerFaculty, saved.sourcePage))

            // Excerpt longer than 1000 chars is capped cleanly
            val longSaved = repo.saveLibraryNote(
                document = doc,
                page = 12,
                selectedText = "A".repeat(1250),
                comment = ""
            )!!
            assertEquals(MAX_LIBRARY_NOTE_CHARS, longSaved.cleanedMarkdown.length)
        } finally {
            db.close()
        }
    }

    @Test
    fun `library notes and cards are never uploaded on guest snapshot or wiped on cloud sync and account switch`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("med_mastery_sync_meta", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MedRepository(db, context)
            val doc = sampleDoc(id = "doc_priv_1", title = "Private Residency Notes")
            db.documentDao().insertDocumentWithPages(
                doc,
                listOf(DocumentPageEntity(documentId = doc.id, pageNumber = 4, text = "Hyperkalemia calcium gluconate"))
            )

            val libraryNote = repo.saveLibraryNote(doc, 4, "Calcium gluconate stabilizes myocardium.", "First line in ECG changes")!!
            val libraryCard = repo.createAnkiCardFromLibraryNote(
                note = libraryNote,
                documentTitleSnapshot = doc.title,
                front = "First step in hyperkalemia with peaked T waves?",
                back = "IV Calcium gluconate",
                track = AnkiCardTrack.VIGNETTE_BASIC_HTML
            )!!
            repo.toggleDocumentBookmark(doc.id, 4)

            // Also insert regular syncable note & card to verify filtering distinction
            val regularSyncNote = NotebookNoteEntity(
                id = "regular_sync_note",
                notebookId = "nb_im",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                title = "Regular Transcript Note",
                speakerFaculty = "Faculty",
                examFocus = "Step 3",
                primaryTopics = "Cardiology",
                auditFlag = "OK",
                confidenceTag = "HIGH",
                cleanedMarkdown = "ACEi in HFrEF",
                auditCorrectionNote = "",
                isBookmarked = true,
                isUserIngested = true
            )
            val regularSyncCard = AnkiCardEntity(
                id = "regular_sync_card",
                track = AnkiCardTrack.CLOZE_TSV.name,
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                front = "{{c1::Sacubitril/valsartan}} reduces HFrEF mortality",
                back = "ARNI",
                extra = "Harrison 21",
                confidenceTag = "HIGH",
                isMastered = true,
                isAiGenerated = true
            )
            repo.saveNote(regularSyncNote)
            repo.saveAnkiCard(regularSyncCard)

            // 1. Guest upload snapshot strictly excludes library note & library Anki card
            val snapshot = repo.loadGuestDataSnapshot()
            assertTrue(snapshot.notesToSync.any { it.id == regularSyncNote.id })
            assertFalse(snapshot.notesToSync.any { it.sourceDocumentId.isNotBlank() || it.id == libraryNote.id })
            assertTrue(snapshot.ankiCardsToSync.any { it.id == regularSyncCard.id })
            assertFalse(snapshot.ankiCardsToSync.any { it.sourceDocumentId.isNotBlank() || it.id == libraryCard.id })

            // 2. Cloud sync applyCloudNotes / applyCloudAnkiCards ignores incoming library items & cannot overwrite local ones
            repo.applyCloudNotes(
                listOf(
                    libraryNote.copy(cleanedMarkdown = "OVERWRITTEN"),
                    regularSyncNote.copy(id = "cloud_note_2", sourceDocumentId = "malicious_doc_id")
                )
            )
            repo.applyCloudAnkiCards(
                listOf(
                    libraryCard.copy(front = "OVERWRITTEN"),
                    regularSyncCard.copy(id = "cloud_card_2", sourceDocumentId = "malicious_doc_id")
                )
            )
            val notesAfterCloud = db.notebookNoteDao().getAllOnce()
            assertEquals("Calcium gluconate stabilizes myocardium.", notesAfterCloud.first { it.id == libraryNote.id }.cleanedMarkdown)
            assertFalse(notesAfterCloud.any { it.id == "cloud_note_2" })
            val cardsAfterCloud = db.ankiCardDao().getAllOnce()
            assertEquals("First step in hyperkalemia with peaked T waves?", cardsAfterCloud.first { it.id == libraryCard.id }.front)
            assertFalse(cardsAfterCloud.any { it.id == "cloud_card_2" })

            // 3. Account switch (user A -> user B) clears user-scoped tables but NEVER deletes library docs, bookmarks, notes, or cards
            repo.prepareForAuthenticatedUser("uid_user_a")
            repo.markUserSynced("uid_user_a")
            repo.prepareForAuthenticatedUser("uid_user_b")

            val notesAfterSwitch = db.notebookNoteDao().getAllOnce()
            val cardsAfterSwitch = db.ankiCardDao().getAllOnce()
            assertFalse("User-ingested cloud note should be cleared on switch", notesAfterSwitch.any { it.id == regularSyncNote.id })
            assertFalse("AI-generated cloud card should be cleared on switch", cardsAfterSwitch.any { it.id == regularSyncCard.id })
            assertTrue("Local library note must survive account switch", notesAfterSwitch.any { it.id == libraryNote.id })
            assertTrue("Local library Anki card must survive account switch", cardsAfterSwitch.any { it.id == libraryCard.id })
            assertEquals(1, db.documentDao().getAllDocumentsOnce().size)
            assertEquals(1, db.documentBookmarkDao().getBookmarksForDocumentOnce(doc.id).size)
        } finally {
            prefs.edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `deleting document keeps notes and cards by default with deleted label and optional delete removes them`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MedRepository(db, context)
            val docKept = sampleDoc(id = "doc_kept", title = "Pediatrics Notes")
            db.documentDao().insertDocumentWithPages(
                docKept,
                listOf(DocumentPageEntity(documentId = docKept.id, pageNumber = 7, text = "Croup dexamethasone"))
            )
            val noteKept = repo.saveLibraryNote(docKept, 7, "Dexamethasone 0.6 mg/kg single dose", "")!!
            val cardKept = repo.createAnkiCardFromLibraryNote(noteKept, docKept.title, "Croup steroid dose?", "0.6 mg/kg")!!
            repo.toggleDocumentBookmark(docKept.id, 7)

            // Default delete (deleteNotesAndCards = false): keeps notes & cards, cascades bookmark, label shows (deleted)
            repo.deleteLibraryDocument(docKept, deleteNotesAndCards = false)
            assertTrue(db.documentDao().getAllDocumentsOnce().isEmpty())
            assertTrue(db.documentBookmarkDao().getBookmarksForDocumentOnce(docKept.id).isEmpty())
            assertTrue(db.notebookNoteDao().getAllOnce().any { it.id == noteKept.id })
            assertTrue(db.ankiCardDao().getAllOnce().any { it.id == cardKept.id })
            assertEquals(
                "From: Pediatrics Notes (deleted), p. 7",
                formatLibrarySourceLabel(activeDocumentTitle = null, fallbackDocumentTitle = noteKept.speakerFaculty, page = noteKept.sourcePage)
            )
            assertEquals(
                "From: Pediatrics Notes (deleted), p. 7",
                formatLibrarySourceLabel(activeDocumentTitle = null, fallbackDocumentTitle = cardKept.extra, page = cardKept.sourcePage)
            )

            // Optional delete (deleteNotesAndCards = true): removes notes and cards made from the document
            val docPurge = sampleDoc(id = "doc_purge", title = "OBGYN Protocol")
            db.documentDao().insertDocumentWithPages(
                docPurge,
                listOf(DocumentPageEntity(documentId = docPurge.id, pageNumber = 3, text = "MgSO4 loading"))
            )
            val notePurge = repo.saveLibraryNote(docPurge, 3, "MgSO4 4g IV loading", "")!!
            val cardPurge = repo.createAnkiCardFromLibraryNote(notePurge, docPurge.title, "MgSO4 load?", "4g IV")!!

            repo.deleteLibraryDocument(docPurge, deleteNotesAndCards = true)
            assertFalse(db.notebookNoteDao().getAllOnce().any { it.id == notePurge.id })
            assertFalse(db.ankiCardDao().getAllOnce().any { it.id == cardPurge.id })
            assertTrue("Kept note from earlier doc remains intact", db.notebookNoteDao().getAllOnce().any { it.id == noteKept.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 3 to 4 preserves existing rows sets defaults and adds functional document_bookmarks`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v3_v4_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v3Callback = object : SupportSQLiteOpenHelper.Callback(3) {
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
                    """
                    CREATE TABLE IF NOT EXISTS `documents` (
                        `id` TEXT NOT NULL, `title` TEXT NOT NULL, `originalFileName` TEXT NOT NULL,
                        `storedFileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `pageCount` INTEGER NOT NULL, `characterCount` INTEGER NOT NULL, `fileSizeBytes` INTEGER NOT NULL,
                        `hasExtractableText` INTEGER NOT NULL, `importedAt` INTEGER NOT NULL,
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
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_document_pages_documentId` ON `document_pages` (`documentId`)"
                )

                // Seed all v3 tables
                db.execSQL("INSERT INTO documents VALUES ('d3','STG 2021','STG_2021.pdf','d3.pdf','application/pdf','internal_medicine',10,1200,50000,1,9000)")
                db.execSQL("INSERT INTO document_pages (documentId, pageNumber, text) VALUES ('d3',1,'Malaria artesunate')")
                db.execSQL("INSERT INTO notebook_notes VALUES ('n3','nb1','surgery','Trauma','Fac','Step3','ATLS','OK','HIGH','Body','',1,1,1000)")
                db.execSQL("INSERT INTO vignettes VALUES ('v3','surgery','Step3','HIGH','Shock','Stem','A','B','C','D','','B','P1','P2','A||x','P4','Eth','P5','Sim',0,1000)")
                db.execSQL("INSERT INTO vignette_attempts VALUES ('v3','surgery','B',1,25,0,2000)")
                db.execSQL("INSERT INTO anki_cards VALUES ('c3','CLOZE_TSV','surgery','Existing {{c1::Anki}} Front','Existing Back','Pearl Note','HIGH',1,0,3000)")
                db.execSQL("INSERT INTO tutor_messages (role, content, modeLabel, groundingSources, createdAt) VALUES ('user','Next step?','Socratic','',4000)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v3Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = openFileDb(context, dbName)
        try {
            val docs = migratedDb.documentDao().getAllDocumentsOnce()
            assertEquals(1, docs.size)
            assertEquals("STG 2021", docs.first().title)
            assertEquals(1, docs.first().lastPageRead)

            val notes = migratedDb.notebookNoteDao().getAllOnce()
            assertEquals(1, notes.size)
            assertEquals("", notes.first().sourceDocumentId)
            assertEquals(0, notes.first().sourcePage)
            assertEquals("", notes.first().userComment)

            val cards = migratedDb.ankiCardDao().getAllOnce()
            assertEquals(1, cards.size)
            assertEquals("Existing {{c1::Anki}} Front", cards.first().front)
            assertEquals("", cards.first().sourceDocumentId)
            assertEquals(0, cards.first().sourcePage)

            assertEquals(1, migratedDb.vignetteAttemptDao().getAllOnce().size)
            assertEquals(1, migratedDb.tutorMessageDao().getAllOnce().size)

            // Verify document_bookmarks works & cascades when document is deleted
            val repo = MedRepository(migratedDb, context)
            assertTrue(repo.toggleDocumentBookmark("d3", 5))
            assertEquals(1, migratedDb.documentBookmarkDao().getBookmarksForDocumentOnce("d3").size)

            migratedDb.documentDao().deleteDocumentById("d3")
            assertTrue(
                "Deleting document must cascade-delete document_bookmarks",
                migratedDb.documentBookmarkDao().getBookmarksForDocumentOnce("d3").isEmpty()
            )
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }
}
