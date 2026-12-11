package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ANKI_DECK_MEDIA_SKIPPED_MESSAGE
import com.example.data.local.ANKI_DECK_READ_ERROR_MESSAGE
import com.example.data.local.ANKI_DECK_TOO_LARGE_MESSAGE
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.AnkiDeckImporter
import com.example.data.local.AnkiDeckParseOutcome
import com.example.data.local.MAX_ANKI_DECK_BYTES
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.RemoveImportedKnowledgeCoordinator
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.ZstdStreamDecompressor
import com.example.data.model.AnkiCardTrack
import com.example.ui.AiTaskState
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.theme.MedMasteryTheme
import com.github.luben.zstd.Zstd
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3KAnkiDeckImportTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun createTempDir(name: String): File {
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "test_$name")
        dir.mkdirs()
        return dir
    }

    private fun buildLegacyCollectionSqlite(file: File) {
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                "CREATE TABLE col (id INTEGER PRIMARY KEY, decks TEXT NOT NULL, models TEXT NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)"
            )
            val decksJson = """{"1":{"name":"Default"},"42":{"name":"Cardiology High Yield"}}"""
            val modelsJson = """{"100":{"name":"Basic","type":0},"200":{"name":"Cloze","type":1}}"""
            db.execSQL("INSERT INTO col (id, decks, models) VALUES (1, ?, ?)", arrayOf(decksJson, modelsJson))

            // Basic note
            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(10L, 100L, " cardio hf ", "First-line for HFrEF mortality benefit?\u001FACEi / ARNI + Beta-blocker + MRA + SGLT2i")
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (1001, 10, 42)")

            // Cloze note -> Front kept, Back must stay empty
            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(11L, 200L, " cardio ", "{{c1::Furosemide}} is used for acute volume overload in HF\u001FExtra loop diuretic pearl")
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (1002, 11, 42)")

            // Invalid note (empty front) -> skipped
            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(12L, 100L, "", "\u001FOrphan back")
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (1003, 12, 42)")
        } finally {
            db.close()
        }
    }

    private fun buildModernCollectionSqlite(file: File) {
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL("CREATE TABLE notetypes (id INTEGER PRIMARY KEY, name TEXT NOT NULL, config BLOB NOT NULL)")
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
            db.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)")

            db.execSQL("INSERT INTO decks (id, name) VALUES (1, 'Default')")
            db.execSQL("INSERT INTO decks (id, name) VALUES (77, 'Renal Mastery')")
            // Protobuf varint field 1 = 0 (KIND_NORMAL) -> bytes [0x08, 0x00]; field 1 = 1 (KIND_CLOZE) -> [0x08, 0x01]
            db.execSQL("INSERT INTO notetypes (id, name, config) VALUES (?, ?, ?)", arrayOf<Any>(300L, "Standard Note", byteArrayOf(0x08, 0x00)))
            db.execSQL("INSERT INTO notetypes (id, name, config) VALUES (?, ?, ?)", arrayOf<Any>(301L, "Medical Prompt", byteArrayOf(0x08, 0x01)))

            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(1L, 300L, " renal ", "Most common cause of nephrotic syndrome in children?\u001FMinimal change disease")
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (501, 1, 77)")

            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(2L, 301L, " renal_cloze ", "{{c1::PSGN}} presents with subepithelial humps on EM\u001FAvoid extra back on cloze")
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (502, 2, 77)")
        } finally {
            db.close()
        }
    }

    private fun buildZipFile(outFile: File, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    @Test
    fun `tsv parser skips blank and short rows, extracts tags and deck name from file name`() {
        val tsv = listOf(
            "",
            "SingleColumnOnlyLine",
            "Front Question 1\tBack Answer 1\tcardio_tag",
            "   \t   ",
            "What treats {{c1::hyperkalemia}}?\tCalcium gluconate stabilizes myocardium\telectrolytes",
            "Front Question 3\tBack Answer 3"
        ).joinToString("\n")

        val outcome = AnkiDeckImporter.parseDelimitedText(
            rawText = tsv,
            fileName = "ERMP_Emergency_Pearls.tsv"
        )
        assertTrue(outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft
        assertEquals("ERMP_Emergency_Pearls", draft.deckName)
        assertEquals(3, draft.cards.size)
        assertEquals(3, draft.skippedCount)
        assertFalse(draft.hasSkippedMedia)

        assertEquals("Front Question 1", draft.cards[0].front)
        assertEquals("Back Answer 1", draft.cards[0].back)
        assertEquals("cardio_tag", draft.cards[0].tags)
        assertFalse(draft.cards[0].isCloze)

        assertTrue(draft.cards[1].isCloze)
        assertEquals("import_deck_ermp_emergency_pearls_1", draft.cards[0].id)
        assertEquals("import_deck_ermp_emergency_pearls_2", draft.cards[1].id)
        assertEquals("import_deck_ermp_emergency_pearls_3", draft.cards[2].id)
    }

    @Test
    fun `csv parser supports quoted commas, escaped quotes, embedded newlines, and wrong extension detection`() {
        val csv = """
            "Front, with comma","Line 1
            Line 2 with ""quoted"" pearl","tag1,tag2"
            OnlyOneFieldRow
            "Second front","Second back"
        """.trimIndent()

        // Wrong extension (.txt) should inspect the first logical line and pick comma delimiter
        val outcome = AnkiDeckImporter.parseDelimitedText(
            rawText = csv,
            fileName = "Nephrology_Export.txt"
        )
        assertTrue(outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft
        assertEquals("Nephrology_Export", draft.deckName)
        assertEquals(2, draft.cards.size)
        assertEquals(1, draft.skippedCount)

        assertEquals("Front, with comma", draft.cards[0].front)
        assertEquals("Line 1\nLine 2 with \"quoted\" pearl", draft.cards[0].back)
        assertEquals("tag1,tag2", draft.cards[0].tags)
        assertEquals("Second front", draft.cards[1].front)
        assertEquals("Second back", draft.cards[1].back)
    }

    @Test
    fun `apkg legacy collection reads deck name, basic and cloze cards, skips media, and cleans temp files`() {
        val cacheDir = createTempDir("apkg_legacy")
        val sqliteFile = File(cacheDir, "src_legacy.sqlite")
        val apkgFile = File(cacheDir, "fallback_name.apkg")
        buildLegacyCollectionSqlite(sqliteFile)
        val sqliteBytes = sqliteFile.readBytes()
        sqliteFile.delete()

        buildZipFile(
            apkgFile,
            listOf(
                "collection.anki2" to sqliteBytes,
                "media" to """{"0":"ecg.png"}""".toByteArray(),
                "0" to byteArrayOf(1, 2, 3, 4)
            )
        )

        val outcome = AnkiDeckImporter.parseFile(
            sourceFile = apkgFile,
            fileName = "fallback_name.apkg",
            cacheDir = cacheDir
        )
        assertTrue(outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft

        assertEquals("Cardiology High Yield", draft.deckName)
        assertEquals(2, draft.cards.size)
        assertEquals(1, draft.skippedCount)
        assertTrue(draft.hasSkippedMedia)

        val basic = draft.cards[0]
        assertEquals("First-line for HFrEF mortality benefit?", basic.front)
        assertEquals("ACEi / ARNI + Beta-blocker + MRA + SGLT2i", basic.back)
        assertEquals("cardio hf", basic.tags)
        assertFalse(basic.isCloze)

        val cloze = draft.cards[1]
        assertEquals("{{c1::Furosemide}} is used for acute volume overload in HF", cloze.front)
        assertEquals("", cloze.back)
        assertTrue(cloze.isCloze)

        val leftoverTemp = cacheDir.listFiles()?.filter { it.name.startsWith("anki_col_") }.orEmpty()
        assertTrue("Temporary SQLite files must be cleaned up", leftoverTemp.isEmpty())
    }

    @Test
    fun `apkg modern collection anki21b decompresses with zstd ahead of stub anki2 and parses notetypes`() {
        val cacheDir = createTempDir("apkg_zstd")
        val modernSqlite = File(cacheDir, "modern.sqlite")
        val stubSqlite = File(cacheDir, "stub.sqlite")
        val apkgFile = File(cacheDir, "modern_deck.apkg")

        buildModernCollectionSqlite(modernSqlite)
        val modernRawBytes = modernSqlite.readBytes()
        modernSqlite.delete()

        // Stub anki2 with empty notes table to verify collection.anki21b is prioritized
        val stubDb = SQLiteDatabase.openOrCreateDatabase(stubSqlite, null)
        stubDb.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
        stubDb.close()
        val stubBytes = stubSqlite.readBytes()
        stubSqlite.delete()

        val compressedBytes = Zstd.compress(modernRawBytes)
        buildZipFile(
            apkgFile,
            listOf(
                "collection.anki2" to stubBytes,
                "collection.anki21b" to compressedBytes,
                "media" to "{}".toByteArray()
            )
        )

        // Verify DefaultZstdStreamDecompressor directly using zstd-jni
        val outcome = AnkiDeckImporter.parseFile(
            sourceFile = apkgFile,
            fileName = "modern_deck.apkg",
            cacheDir = cacheDir
        )
        assertTrue("Expected zstd anki21b parse success but got $outcome", outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft
        assertEquals("Renal Mastery", draft.deckName)
        assertEquals(2, draft.cards.size)
        assertFalse(draft.hasSkippedMedia)

        assertEquals("Most common cause of nephrotic syndrome in children?", draft.cards[0].front)
        assertEquals("Minimal change disease", draft.cards[0].back)
        assertFalse(draft.cards[0].isCloze)

        assertEquals("{{c1::PSGN}} presents with subepithelial humps on EM", draft.cards[1].front)
        assertEquals("", draft.cards[1].back)
        assertTrue(draft.cards[1].isCloze)
    }

    @Test
    fun `damaged, unsupported, and oversized files return clear errors without crashing`() {
        val cacheDir = createTempDir("apkg_errors")

        // 1. Damaged zip bytes disguised as .apkg
        val corruptApkg = File(cacheDir, "broken.apkg").apply {
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x7F, 0x11))
        }
        val corruptOutcome = AnkiDeckImporter.parseFile(corruptApkg, "broken.apkg", cacheDir)
        assertEquals(AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE), corruptOutcome)

        // 2. Unsupported .pdf extension
        val pdfFile = File(cacheDir, "notes.pdf").apply {
            writeText("%PDF-1.4")
        }
        val pdfOutcome = AnkiDeckImporter.parseFile(pdfFile, "notes.pdf", cacheDir)
        assertEquals(AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE), pdfOutcome)

        // 3. Zip without any collection database
        val emptyZip = File(cacheDir, "no_collection.apkg")
        buildZipFile(emptyZip, listOf("readme.txt" to "not an anki deck".toByteArray()))
        val noColOutcome = AnkiDeckImporter.parseFile(emptyZip, "no_collection.apkg", cacheDir)
        assertEquals(AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE), noColOutcome)

        // 4. Binary garbage with unknown extension
        val binaryFile = File(cacheDir, "random.dat").apply {
            writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x2C, 0x04, 0x05))
        }
        val binaryOutcome = AnkiDeckImporter.parseFile(binaryFile, "random.dat", cacheDir)
        assertEquals(AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE), binaryOutcome)

        // 5. > 50 MB text payload rejected clearly
        val bigBuilder = StringBuilder((MAX_ANKI_DECK_BYTES + 1024L).toInt())
        bigBuilder.append("Front\tBack\n")
        val line = "Question text\tAnswer text\n"
        while (bigBuilder.length <= MAX_ANKI_DECK_BYTES) {
            bigBuilder.append(line)
        }
        val tooBigOutcome = AnkiDeckImporter.parseDelimitedText(bigBuilder.toString(), "huge.tsv")
        assertEquals(AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE), tooBigOutcome)
    }

    @Test
    fun `re-importing same deck replaces old cards and delete imported items keeps user cards`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            repo.ensureSeeded()

            // Pre-existing manual card must stay untouched
            db.ankiCardDao().insert(
                AnkiCardEntity(
                    id = "user_manual_keep_1",
                    track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
                    subjectTrackId = "internal_medicine",
                    front = "User manual front",
                    back = "User manual back",
                    extra = "User pearl",
                    confidenceTag = "HIGH"
                )
            )

            // First import: 3 cards
            val firstTsv = """
                Q1	A1
                Q2	A2
                Q3	A3
            """.trimIndent()
            val firstDraft = (AnkiDeckImporter.parseDelimitedText(firstTsv, "Pulm_Deck.tsv") as AnkiDeckParseOutcome.Success).draft
            assertTrue(repo.saveImportedAnkiDeck(firstDraft.deckSlug, AnkiDeckImporter.toAnkiCardEntities(firstDraft)))
            assertEquals(3, db.ankiCardDao().getAllOnce().count { it.id.startsWith("import_deck_pulm_deck_") })

            // Re-import with only 2 updated cards -> old 3rd card removed, total stays 2 (no duplicates)
            val secondTsv = """
                Q1 Updated	A1 Updated
                Q2 Updated	A2 Updated
            """.trimIndent()
            val secondDraft = (AnkiDeckImporter.parseDelimitedText(secondTsv, "Pulm_Deck.tsv") as AnkiDeckParseOutcome.Success).draft
            assertTrue(repo.saveImportedAnkiDeck(secondDraft.deckSlug, AnkiDeckImporter.toAnkiCardEntities(secondDraft)))

            val deckCards = db.ankiCardDao().getAllOnce().filter { it.id.startsWith("import_deck_pulm_deck_") }
            assertEquals(2, deckCards.size)
            assertEquals("Q1 Updated", deckCards.first { it.id == "import_deck_pulm_deck_1" }.front)

            // Delete imported items removes import_deck_ cards while preserving manual user card
            repo.removeImportedKnowledge()
            assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_") })
            assertNotNull(db.ankiCardDao().getById("user_manual_keep_1"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `anki screen preview dialog cancels without saving, saves on confirm, groups under deck, and supports review and delete`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val prefsStore = StudyPreferencesStore(context)
            runBlocking {
                repo.ensureSeeded()
                db.ankiCardDao().insert(
                    AnkiCardEntity(
                        id = "user_custom_keep",
                        track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
                        subjectTrackId = "internal_medicine",
                        front = "Manual User Card Front",
                        back = "Manual User Card Back",
                        extra = "Pearl",
                        confidenceTag = "HIGH"
                    )
                )
            }

            // Prepare an APKG with 6 cards + media so preview tests first-5 limit + media notice + skipped count
            val cacheDir = createTempDir("ui_flow")
            val sqliteFile = File(cacheDir, "ui_apkg.sqlite")
            val apkgFile = File(cacheDir, "Endo_Deck.apkg")
            val sqliteDb = SQLiteDatabase.openOrCreateDatabase(sqliteFile, null)
            sqliteDb.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE notetypes (id INTEGER PRIMARY KEY, name TEXT NOT NULL, config BLOB NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)")
            sqliteDb.execSQL("INSERT INTO decks (id, name) VALUES (1, 'Default')")
            sqliteDb.execSQL("INSERT INTO decks (id, name) VALUES (88, 'Endocrinology Deck')")
            sqliteDb.execSQL("INSERT INTO notetypes (id, name, config) VALUES (10, 'Basic', ?)", arrayOf<Any>(byteArrayOf(0x08, 0x00)))
            for (i in 1..6) {
                sqliteDb.execSQL(
                    "INSERT INTO notes (id, mid, tags, flds) VALUES (?, 10, 'endo', ?)",
                    arrayOf<Any>(i.toLong(), "Endo Question $i\u001FEndo Answer $i")
                )
                sqliteDb.execSQL("INSERT INTO cards (id, nid, did) VALUES (?, ?, 88)", arrayOf<Any>(100L + i, i.toLong()))
            }
            // Add 1 invalid row -> skippedCount == 1
            sqliteDb.execSQL("INSERT INTO notes (id, mid, tags, flds) VALUES (99, 10, '', 'MissingBackOnly')")
            sqliteDb.execSQL("INSERT INTO cards (id, nid, did) VALUES (199, 99, 88)")
            sqliteDb.close()
            buildZipFile(
                apkgFile,
                listOf(
                    "collection.anki21" to sqliteFile.readBytes(),
                    "0" to byteArrayOf(9, 8, 7),
                    "media" to """{"0":"thyroid.png"}""".toByteArray()
                )
            )
            sqliteFile.delete()

            val coordinator = RemoveImportedKnowledgeCoordinator(
                repository = repo,
                studyPrefsStore = prefsStore,
                isSignedIn = { false },
                cloudCleaner = null
            )

            var stateHolder by mutableStateOf<AnkiDeckImportUiState>(AnkiDeckImportUiState.Idle)

            composeRule.setContent {
                val notes by repo.allNotes.collectAsState(initial = emptyList())
                val cards by repo.allAnkiCards.collectAsState(initial = emptyList())
                val deleteDialogState by coordinator.dialogState.collectAsStateWithLifecycle()

                MedMasteryTheme {
                    AnkiStudioScreen(
                        cards = cards,
                        verifiedKeys = emptySet(),
                        ankiGenState = AiTaskState.Idle,
                        onToggleMastered = { card ->
                            runBlocking { repo.toggleAnkiMastered(card.id, !card.isMastered) }
                        },
                        onToggleVerified = { _, _ -> },
                        onDeleteCard = { id -> runBlocking { repo.deleteAnkiCard(id) } },
                        onGenerateFastAnkiPair = { _, _ -> },
                        importedNotesCount = notes.count { it.id.startsWith("import_") },
                        importedCardsCount = cards.count { it.id.startsWith("import_") },
                        deleteImportedState = deleteDialogState,
                        onOpenDeleteImportedItems = { coordinator.openConfirmDialog() },
                        onConfirmDeleteImportedItems = {
                            runBlocking { coordinator.confirmAndRemove(nowMillis = 12345L) }
                        },
                        onDismissDeleteImportedItems = { coordinator.dismiss() },
                        deckImportState = stateHolder,
                        onConfirmSaveDeckImport = {
                            val preview = stateHolder as? AnkiDeckImportUiState.Preview
                            if (preview != null) {
                                val entities = AnkiDeckImporter.toAnkiCardEntities(preview.draft)
                                runBlocking {
                                    repo.saveImportedAnkiDeck(preview.draft.deckSlug, entities)
                                }
                                stateHolder = AnkiDeckImportUiState.Saved(
                                    com.example.data.local.AnkiDeckImportSummary(
                                        deckName = preview.draft.deckName,
                                        totalSaved = entities.size,
                                        skippedCount = preview.draft.skippedCount,
                                        hasSkippedMedia = preview.draft.hasSkippedMedia
                                    )
                                )
                            }
                        },
                        onDismissDeckImport = { stateHolder = AnkiDeckImportUiState.Idle }
                    )
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("anki_import_deck_button").assertIsDisplayed()

            // Parse APKG into Preview state
            val parsed = (AnkiDeckImporter.parseFile(apkgFile, "Endo_Deck.apkg", cacheDir) as AnkiDeckParseOutcome.Success).draft
            stateHolder = AnkiDeckImportUiState.Preview(parsed)
            composeRule.waitForIdle()

            // Preview shows deck name, 6 cards / 1 skipped, media notice, and only first 5 cards
            composeRule.onNodeWithTag("anki_deck_preview_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("Endocrinology Deck").assertIsDisplayed()
            composeRule.onNodeWithText("6 cards · 1 skipped").assertIsDisplayed()
            composeRule.onNodeWithText(ANKI_DECK_MEDIA_SKIPPED_MESSAGE).assertIsDisplayed()
            composeRule.onNodeWithText("Endo Question 1").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_preview_list")
                .performScrollToNode(hasTestTag("anki_deck_preview_card_5"))
            composeRule.onNodeWithTag("anki_deck_preview_card_5").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("anki_deck_preview_card_6").fetchSemanticsNodes().size)

            // Cancel saves NOTHING
            composeRule.onNodeWithTag("anki_deck_preview_cancel").performClick()
            composeRule.waitForIdle()
            runBlocking {
                assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_deck_") })
            }

            // Re-open Preview and tap Save
            stateHolder = AnkiDeckImportUiState.Preview(parsed)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("anki_deck_preview_save").performClick()
            composeRule.waitForIdle()

            // Saved banner shows media notice and grouped deck section appears with cards
            composeRule.onNodeWithTag("anki_deck_import_saved").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_group_endocrinology_deck").assertIsDisplayed()
            composeRule.onNodeWithText("6 cards · 0 mastered").assertIsDisplayed()

            // Reveal answer and mark first card mastered using existing Anki review UI
            composeRule.onNodeWithTag("anki_list")
                .performScrollToNode(hasTestTag("anki_card_import_deck_endocrinology_deck_1"))
            composeRule.onNodeWithTag("anki_card_import_deck_endocrinology_deck_1").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Endo Answer 1").assertIsDisplayed()
            composeRule.onNode(
                androidx.compose.ui.test.hasContentDescription("Mark mastered") and
                    androidx.compose.ui.test.hasAnyAncestor(hasTestTag("anki_card_import_deck_endocrinology_deck_1"))
            ).performScrollTo().performClick()
            composeRule.onNodeWithTag("anki_list")
                .performScrollToNode(hasTestTag("anki_deck_group_endocrinology_deck"))
            composeRule.waitUntil(timeoutMillis = 3000L) {
                composeRule.onAllNodes(androidx.compose.ui.test.hasText("6 cards · 1 mastered"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("6 cards · 1 mastered").performScrollTo().assertIsDisplayed()

            // Delete imported items removes all imported deck cards and leaves manual card intact
            composeRule.onNodeWithTag("anki_list")
                .performScrollToNode(hasTestTag("anki_delete_imported_button"))
            composeRule.onNodeWithTag("anki_delete_imported_button").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("delete_imported_continue_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("delete_imported_done_button").performClick()
            composeRule.waitForIdle()

            runBlocking {
                assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_") })
                assertNotNull(db.ankiCardDao().getById("user_custom_keep"))
            }
        } finally {
            db.close()
        }
    }
}
