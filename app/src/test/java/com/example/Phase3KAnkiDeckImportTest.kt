package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ANKI_DECK_READ_ERROR_MESSAGE
import com.example.data.local.ANKI_DECK_TOO_LARGE_MESSAGE
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImportSummary
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.AnkiDeckImporter
import com.example.data.local.AnkiDeckMediaStore
import com.example.data.local.AnkiDeckParseOutcome
import com.example.data.local.AppSearchEngine
import com.example.data.local.MAX_ANKI_DECK_BYTES
import com.example.data.local.MAX_ANKI_MEDIA_FILES_PER_DECK
import com.example.data.local.MAX_ANKI_MEDIA_FILE_BYTES
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.RemoveImportedKnowledgeCoordinator
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.TooLargeMediaFileException
import com.example.data.local.ZstdStreamDecompressor
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AnkiDeckSourceFormat
import com.example.ui.AiTaskState
import com.example.ui.components.ANKI_CARD_DISPLAY_ERROR_MESSAGE
import com.example.ui.components.AnkiCardHtmlBuilder
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.theme.MedMasteryTheme
import com.github.luben.zstd.Zstd
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        dir.deleteRecursively()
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

            // Basic note with raw HTML image + table + entity -> kept unmodified at import
            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(
                    10L,
                    100L,
                    " cardio hf ",
                    "<div>First-line for HFrEF &gt; 40%?<br><img src=\"ecg.png\"></div>\u001F<table><tr><th>Drug</th></tr><tr><td>ARNI</td></tr></table>"
                )
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (1001, 10, 42)")

            // Cloze note with HTML kept intact
            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(
                    11L,
                    200L,
                    " cardio ",
                    "<div>{{c1::Furosemide::loop}} is used for acute overload &amp; dyspnea</div>\u001FExtra loop diuretic pearl"
                )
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
            db.execSQL("INSERT INTO notetypes (id, name, config) VALUES (?, ?, ?)", arrayOf<Any>(300L, "Standard Note", byteArrayOf(0x08, 0x00)))
            db.execSQL("INSERT INTO notetypes (id, name, config) VALUES (?, ?, ?)", arrayOf<Any>(301L, "Medical Prompt", byteArrayOf(0x08, 0x01)))

            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(
                    1L,
                    300L,
                    " renal ",
                    "Most common cause of nephrotic syndrome in children? <img src=\"podocyte.jpg\">\u001FMinimal change disease"
                )
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (501, 1, 77)")

            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(
                    2L,
                    301L,
                    " renal_cloze ",
                    "{{c1::PSGN}} shows \\(\\text{Fe}_{\\text{Na}} = {{c2::\\frac{1}{2}}}\\)%"
                )
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (502, 2, 77)")
        } finally {
            db.close()
        }
    }

    private fun buildProtobufMediaEntries(names: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeVarint(dest: ByteArrayOutputStream, value: Int) {
            var v = value
            while ((v and 0x7F.inv()) != 0) {
                dest.write((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            dest.write(v and 0x7F)
        }
        names.forEach { name ->
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            val entryBytes = ByteArrayOutputStream().apply {
                write(0x0A) // field 1 (name), wire type 2
                writeVarint(this, nameBytes.size)
                write(nameBytes)
            }.toByteArray()
            out.write(0x0A) // field 1 (entries), wire type 2
            writeVarint(out, entryBytes.size)
            out.write(entryBytes)
        }
        return out.toByteArray()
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
    fun `tsv parser skips blank and short rows, keeps raw HTML, and extracts deck name`() {
        val tsv = listOf(
            "",
            "SingleColumnOnlyLine",
            "<b>Front</b> Question 1\tBack Answer 1 &gt; 0\tcardio_tag",
            "   \t   ",
            "What treats {{c1::hyperkalemia}}?\tCalcium gluconate\telectrolytes",
            "Front Question 3\tBack Answer 3"
        ).joinToString("\n")

        val outcome = AnkiDeckImporter.parseDelimitedText(
            rawText = tsv,
            fileName = "ERMP_Emergency_Pearls.tsv"
        )
        assertTrue(outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft
        assertEquals("ERMP_Emergency_Pearls", draft.deckName)
        assertEquals(AnkiDeckSourceFormat.TSV, draft.sourceFormat)
        assertEquals(3, draft.totalCardCount)
        assertEquals(3, draft.previewCards.size)
        assertEquals(3, draft.skippedCount)
        assertEquals(0, draft.savedMediaCount)
        assertFalse(draft.hasMediaWarning)

        // Raw HTML is preserved without stripping or entity decoding
        assertEquals("<b>Front</b> Question 1", draft.previewCards[0].front)
        assertEquals("Back Answer 1 &gt; 0", draft.previewCards[0].back)
        assertEquals("cardio_tag", draft.previewCards[0].tags)
        assertEquals(AnkiCardTrack.TSV_BASIC, draft.previewCards[0].track)

        assertTrue(draft.previewCards[1].isCloze)
        assertEquals(AnkiCardTrack.TSV_CLOZE, draft.previewCards[1].track)
        assertEquals("What treats [...]?", draft.previewCards[1].front)
        assertEquals("What treats <b>hyperkalemia</b>?", draft.previewCards[1].back)
    }

    @Test
    fun `csv parser supports quoted commas, escaped quotes, embedded newlines, and wrong extension detection`() {
        val csv = """
            "Front, with comma","Line 1
            Line 2 with ""quoted"" pearl","tag1,tag2"
            OnlyOneFieldRow
            "Second front","Second back"
        """.trimIndent()

        val outcome = AnkiDeckImporter.parseDelimitedText(
            rawText = csv,
            fileName = "Nephrology_Export.txt"
        )
        assertTrue(outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft
        assertEquals("Nephrology_Export", draft.deckName)
        assertEquals(AnkiDeckSourceFormat.CSV, draft.sourceFormat)
        assertEquals(2, draft.totalCardCount)
        assertEquals(1, draft.skippedCount)
        assertFalse(draft.hasMediaWarning)

        assertEquals("Front, with comma", draft.previewCards[0].front)
        assertEquals("Line 1\nLine 2 with \"quoted\" pearl", draft.previewCards[0].back)
        assertEquals("tag1,tag2", draft.previewCards[0].tags)
        assertEquals(AnkiCardTrack.CSV_BASIC, draft.previewCards[0].track)
    }

    @Test
    fun `apkg legacy collection preserves raw HTML, copies media into staging, promotes on save, and cleans temp files`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheDir = createTempDir("apkg_legacy_media")
        val sqliteFile = File(cacheDir, "src_legacy.sqlite")
        val apkgFile = File(cacheDir, "fallback_name.apkg")
        buildLegacyCollectionSqlite(sqliteFile)
        val sqliteBytes = sqliteFile.readBytes()
        sqliteFile.delete()

        val fakePngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
        buildZipFile(
            apkgFile,
            listOf(
                "collection.anki2" to sqliteBytes,
                "media" to """{"0":"ecg.png"}""".toByteArray(),
                "0" to fakePngBytes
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
        assertEquals(AnkiDeckSourceFormat.APKG, draft.sourceFormat)
        assertEquals(2, draft.totalCardCount)
        assertEquals(1, draft.skippedCount)
        assertEquals(1, draft.savedMediaCount)
        assertFalse(draft.hasMediaWarning)

        // Stored HTML keeps raw tags, entities, and unrewritten <img src="ecg.png">
        val basic = draft.previewCards[0]
        assertEquals("<div>First-line for HFrEF &gt; 40%?<br><img src=\"ecg.png\"></div>", basic.front)
        assertEquals("<table><tr><th>Drug</th></tr><tr><td>ARNI</td></tr></table>", basic.back)
        assertEquals(AnkiCardTrack.APKG_BASIC, basic.track)

        val cloze = draft.previewCards[1]
        assertEquals("<div>[loop] is used for acute overload &amp; dyspnea</div>", cloze.front)
        assertEquals("<div><b>Furosemide</b> is used for acute overload &amp; dyspnea</div>", cloze.back)
        assertEquals(AnkiCardTrack.APKG_CLOZE, cloze.track)

        // Staged file exists with real filename
        val stagedFile = File(draft.stagedMediaDir, "ecg.png")
        assertTrue(stagedFile.exists())
        assertArrayEquals(fakePngBytes, stagedFile.readBytes())

        // Promote on save -> moves to filesDir/anki_media/<deck-slug>/ecg.png and removes staged dir
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            assertTrue(
                repo.saveImportedAnkiDeck(
                    deckSlug = draft.deckSlug,
                    cards = AnkiDeckImporter.toAnkiCardEntities(draft),
                    stagedMediaDir = draft.stagedMediaDir
                )
            )
            val finalDir = AnkiDeckMediaStore.getDeckMediaDir(context, draft.deckSlug)
            val promoted = File(finalDir, "ecg.png")
            assertTrue(promoted.exists())
            assertArrayEquals(fakePngBytes, promoted.readBytes())
            assertFalse(draft.stagedMediaDir!!.exists())
        } finally {
            db.close()
            AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        }

        val leftoverTemp = cacheDir.listFiles()?.filter { it.name.startsWith("anki_col_") }.orEmpty()
        assertTrue("Temporary SQLite files must be cleaned up", leftoverTemp.isEmpty())
    }

    @Test
    fun `apkg modern collection decompresses zstd protobuf media manifest and zstd media payload`() {
        val cacheDir = createTempDir("apkg_zstd_media")
        val modernSqlite = File(cacheDir, "modern.sqlite")
        val stubSqlite = File(cacheDir, "stub.sqlite")
        val apkgFile = File(cacheDir, "modern_deck.apkg")

        buildModernCollectionSqlite(modernSqlite)
        val modernRawBytes = modernSqlite.readBytes()
        modernSqlite.delete()

        val stubDb = SQLiteDatabase.openOrCreateDatabase(stubSqlite, null)
        stubDb.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
        stubDb.close()
        val stubBytes = stubSqlite.readBytes()
        stubSqlite.delete()

        val imagePayload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 42, 43)
        val protobufMedia = buildProtobufMediaEntries(listOf("podocyte.jpg"))

        buildZipFile(
            apkgFile,
            listOf(
                "collection.anki2" to stubBytes,
                "collection.anki21b" to Zstd.compress(modernRawBytes),
                "media" to Zstd.compress(protobufMedia),
                "0" to Zstd.compress(imagePayload)
            )
        )

        val outcome = AnkiDeckImporter.parseFile(
            sourceFile = apkgFile,
            fileName = "modern_deck.apkg",
            cacheDir = cacheDir
        )
        assertTrue("Expected zstd parse success but got $outcome", outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft
        assertEquals("Renal Mastery", draft.deckName)
        assertEquals(2, draft.totalCardCount)
        assertEquals(1, draft.savedMediaCount)
        assertFalse(draft.hasMediaWarning)

        val extractedImage = File(draft.stagedMediaDir, "podocyte.jpg")
        assertTrue(extractedImage.exists())
        assertArrayEquals(imagePayload, extractedImage.readBytes())

        // Brace-aware cloze inside LaTeX preserves \frac{1}{2} cleanly
        assertEquals("[...] shows \\(\\text{Fe}_{\\text{Na}} = [...]\\)%", draft.previewCards[1].front)
        assertEquals("<b>PSGN</b> shows \\(\\text{Fe}_{\\text{Na}} = \\boldsymbol{\\frac{1}{2}}\\)%", draft.previewCards[1].back)

        AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
    }

    @Test
    fun `media validation skips over 10 MB files and audio video with exact messages, caps at 2000 files, and blocks traversal`() {
        val cacheDir = createTempDir("apkg_media_limits")
        val sqliteFile = File(cacheDir, "limits.sqlite")
        val apkgFile = File(cacheDir, "limits.apkg")

        val db = SQLiteDatabase.openOrCreateDatabase(sqliteFile, null)
        db.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE notetypes (id INTEGER PRIMARY KEY, name TEXT NOT NULL, config BLOB NOT NULL)")
        db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
        db.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)")
        db.execSQL("INSERT INTO decks (id, name) VALUES (9, 'Media Limits')")
        db.execSQL("INSERT INTO notetypes (id, name, config) VALUES (1, 'Basic', ?)", arrayOf<Any>(byteArrayOf(0x08, 0x00)))
        db.execSQL("INSERT INTO notes (id, mid, tags, flds) VALUES (1, 1, '', 'Card 1 <img src=\"ok.png\">\u001FBack 1')")
        db.execSQL("INSERT INTO cards (id, nid, did) VALUES (1, 1, 9)")
        db.close()

        val sqliteBytes = sqliteFile.readBytes()
        sqliteFile.delete()

        // zstd-compressed media JSON + entries:
        // "0" -> ok.png (kept)
        // "1" -> sound.mp3 (audio skipped)
        // "2" -> clip.mp4 (video skipped)
        // "3" -> huge.png (exceeds 10 MB via zstd decompressed size)
        // "4" -> ../../evil.png (sanitized to evil.png inside stage dir, never escaping)
        val mediaJson = """{"0":"ok.png","1":"sound.mp3","2":"clip.mp4","3":"huge.png","4":"../../evil.png"}"""
        val hugePayload = ByteArray(100) { 0x55 }
        val zipEntries = listOf(
            "collection.anki21" to sqliteBytes,
            "media" to Zstd.compress(mediaJson.toByteArray()),
            "0" to byteArrayOf(1, 2, 3),
            "1" to byteArrayOf(4, 5),
            "2" to byteArrayOf(6, 7),
            "3" to byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte()) + hugePayload,
            "4" to byteArrayOf(8, 9)
        )
        buildZipFile(apkgFile, zipEntries)

        val customDecompressor = ZstdStreamDecompressor { input, output, maxBytes ->
            val bytes = input.readBytes()
            if (AnkiDeckMediaStore.isZstdHeader(bytes)) {
                if (maxBytes == MAX_ANKI_MEDIA_FILE_BYTES && bytes.size > 50) {
                    throw TooLargeMediaFileException()
                }
                output.write(Zstd.decompress(bytes, maxBytes.toInt()))
            } else {
                output.write(bytes)
            }
        }

        val outcome = AnkiDeckImporter.parseFile(
            sourceFile = apkgFile,
            fileName = "limits.apkg",
            cacheDir = cacheDir,
            zstdDecompressor = customDecompressor
        )
        assertTrue(outcome is AnkiDeckParseOutcome.Success)
        val draft = (outcome as AnkiDeckParseOutcome.Success).draft

        assertEquals(1, draft.savedMediaCount) // ok.png only; ../../evil.png rejected
        assertEquals(1, draft.skippedTooLargeCount)
        assertEquals(2, draft.skippedAudioVideoCount)
        assertTrue(draft.hasMediaWarning)
        assertTrue("1 media files skipped because they are too large." in draft.mediaNotices)
        assertTrue("2 audio or video files are not supported in this version." in draft.mediaNotices)

        assertTrue(File(draft.stagedMediaDir, "ok.png").exists())
        assertFalse(File(draft.stagedMediaDir, "evil.png").exists())
        assertFalse(File(cacheDir, "evil.png").exists())
        assertNull(AnkiDeckMediaStore.resolveSafeChildFile(draft.stagedMediaDir, "../ok.png"))
        AnkiDeckMediaStore.deleteStagedDir(draft.stagedMediaDir)

        // > 2,000 media files still imports all cards and caps media at 2,000 with warning
        val over2kApkg = File(cacheDir, "over2k.apkg")
        val bigMap = buildString {
            append("{")
            for (idx in 0 until (MAX_ANKI_MEDIA_FILES_PER_DECK + 5)) {
                if (idx > 0) append(",")
                append("\"$idx\":\"img_$idx.png\"")
            }
            append("}")
        }
        val over2kEntries = mutableListOf(
            "collection.anki21" to sqliteBytes,
            "media" to bigMap.toByteArray()
        )
        for (idx in 0 until (MAX_ANKI_MEDIA_FILES_PER_DECK + 5)) {
            over2kEntries.add("$idx" to byteArrayOf(1))
        }
        buildZipFile(over2kApkg, over2kEntries)

        val over2kOutcome = AnkiDeckImporter.parseFile(
            sourceFile = over2kApkg,
            fileName = "over2k.apkg",
            cacheDir = cacheDir
        )
        assertTrue(over2kOutcome is AnkiDeckParseOutcome.Success)
        val over2kDraft = (over2kOutcome as AnkiDeckParseOutcome.Success).draft
        assertEquals(1, over2kDraft.totalCardCount)
        assertEquals(MAX_ANKI_MEDIA_FILES_PER_DECK, over2kDraft.savedMediaCount)
        assertTrue(over2kDraft.mediaLimitExceeded)
        assertTrue(over2kDraft.mediaNotices.any { it.contains("more than $MAX_ANKI_MEDIA_FILES_PER_DECK") })
        AnkiDeckImporter.cleanupDraftTempFiles(over2kDraft, deleteStagedMedia = true)
    }

    @Test
    fun `damaged, unsupported, and oversized files return clear errors without crashing`() {
        val cacheDir = createTempDir("apkg_errors")

        val corruptApkg = File(cacheDir, "broken.apkg").apply {
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x7F, 0x11))
        }
        assertEquals(
            AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE),
            AnkiDeckImporter.parseFile(corruptApkg, "broken.apkg", cacheDir)
        )

        val pdfFile = File(cacheDir, "notes.pdf").apply { writeText("%PDF-1.4") }
        assertEquals(
            AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE),
            AnkiDeckImporter.parseFile(pdfFile, "notes.pdf", cacheDir)
        )

        val emptyZip = File(cacheDir, "no_collection.apkg")
        buildZipFile(emptyZip, listOf("readme.txt" to "not an anki deck".toByteArray()))
        assertEquals(
            AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE),
            AnkiDeckImporter.parseFile(emptyZip, "no_collection.apkg", cacheDir)
        )

        val binaryFile = File(cacheDir, "random.dat").apply {
            writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x2C, 0x04, 0x05))
        }
        assertEquals(
            AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE),
            AnkiDeckImporter.parseFile(binaryFile, "random.dat", cacheDir)
        )

        val oversizedFile = File(cacheDir, "huge.tsv")
        java.io.RandomAccessFile(oversizedFile, "rw").use { raf ->
            raf.setLength(MAX_ANKI_DECK_BYTES + 1024L)
        }
        assertEquals(
            AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE),
            AnkiDeckImporter.parseFile(oversizedFile, "huge.tsv", cacheDir)
        )
        oversizedFile.delete()
    }

    @Test
    fun `cloze formatter preserves tables, images, hints, and braces inside LaTeX formulas`() {
        val raw = "<div>{{c1::IV Heparin::anticoagulant}} when \\(\\frac{1}{2} = {{c2::\\frac{1}{2}}}\\) &amp; " +
            "<table><tr><td>{{c3::Na+}}</td></tr></table> <img src=\"x.png\"></div>"
        val (front, back) = AnkiDeckImporter.formatClozeFrontAndBack(raw)

        assertTrue(front.contains("[anticoagulant]"))
        assertTrue(front.contains("\\(\\frac{1}{2} = [...]\\)"))
        assertTrue(front.contains("<table><tr><td>[...]</td></tr></table>"))
        assertTrue(front.contains("<img src=\"x.png\">"))
        assertFalse(front.contains("{{c1::"))
        assertFalse(front.contains("{{c2::"))
        assertFalse(front.contains("{{c3::"))

        assertTrue(back.contains("<b>IV Heparin</b>"))
        assertTrue(back.contains("\\(\\frac{1}{2} = \\boldsymbol{\\frac{1}{2}}\\)"))
        assertTrue(back.contains("<td><b>Na+</b></td>"))
        assertTrue(back.contains("<img src=\"x.png\">"))
    }

    @Test
    fun `html builder rewrites img src at display time, wraps tables, includes offline MathJax with fallback, and blocks network`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mediaDir = createTempDir("render_media")
        val otherDir = createTempDir("other_media")
        val imgFile = File(mediaDir, "cxr.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        File(otherDir, "secret.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }

        // Bundled MathJax files exist in assets/mathjax/
        val mathJaxAssets = context.assets.list("mathjax")?.toSet().orEmpty()
        assertTrue("tex-svg-full.js must be bundled in assets/mathjax/", "tex-svg-full.js" in mathJaxAssets)
        assertTrue("LICENSE must be bundled in assets/mathjax/", "LICENSE" in mathJaxAssets)

        val cardHtml = """
            <div>Finding: <img src="cxr.png"></div>
            <table><tr><th>Lab</th><th>Value</th></tr><tr><td>K+</td><td>3.2</td></tr></table>
            <div>Inline \(\frac{a}{b}\) and display \[\sum_{i=1}^n x_i\]</div>
        """.trimIndent()

        // Display-time rewrite updates img src without altering stored raw HTML
        val rewritten = AnkiCardHtmlBuilder.rewriteImgSourcesForDeckMedia(cardHtml, mediaDir)
        assertTrue(rewritten.contains(imgFile.toURI().toASCIIString()))
        assertFalse(cardHtml.contains("file:/"))

        // Tables wrapped for horizontal scroll
        val wrappedTables = AnkiCardHtmlBuilder.wrapTablesForHorizontalScroll(cardHtml)
        assertTrue(wrappedTables.contains("<div class=\"table-scroll\"><table>"))
        assertTrue(wrappedTables.contains("</table></div>"))

        // Full HTML doc contains CSP, MathJax offline bundle, error fallback, transparent bg, scaled font, table borders
        val doc = AnkiCardHtmlBuilder.buildFullHtmlDocument(
            rawCardHtml = cardHtml,
            mediaDir = mediaDir,
            textColorArgb = 0xFF112233.toInt(),
            borderColorArgb = 0xFF445566.toInt(),
            headerBgArgb = 0xFFEEEEEE.toInt(),
            fontSizePx = 18f
        )
        assertTrue(doc.contains("file:///android_asset/mathjax/tex-svg-full.js"))
        assertTrue(doc.contains("loader: { load: [] }"))
        assertTrue(doc.contains("formatError:"))
        assertTrue(doc.contains("latex-fallback"))
        assertTrue(doc.contains("background: transparent !important"))
        assertTrue(doc.contains("font-size: 18.0px"))
        assertTrue(doc.contains("connect-src 'none'"))
        assertTrue(doc.contains("border: 1px solid"))

        // Security allowlist checks
        assertTrue(AnkiCardHtmlBuilder.isAllowedWebViewRequest(Uri.parse("file:///android_asset/mathjax/tex-svg-full.js"), mediaDir))
        assertTrue(AnkiCardHtmlBuilder.isAllowedWebViewRequest(Uri.parse(imgFile.toURI().toASCIIString()), mediaDir))
        assertTrue(AnkiCardHtmlBuilder.isAllowedWebViewRequest(Uri.parse("data:image/png;base64,AAAA"), mediaDir))
        assertFalse(AnkiCardHtmlBuilder.isAllowedWebViewRequest(Uri.parse("https://example.com/tracker.png"), mediaDir))
        assertFalse(AnkiCardHtmlBuilder.isAllowedWebViewRequest(Uri.parse("http://localhost:8080/leak"), mediaDir))
        assertFalse(AnkiCardHtmlBuilder.isAllowedWebViewRequest(Uri.parse("file:///android_asset/mathjax/../secret.txt"), mediaDir))
        assertFalse(AnkiCardHtmlBuilder.isAllowedWebViewRequest(Uri.parse(File(otherDir, "secret.png").toURI().toASCIIString()), mediaDir))

        // AppSearchEngine strips HTML cleanly for search & clipboard copy
        val cleanedText = AppSearchEngine.cleanAnkiMarkup(cardHtml, preserveNewlines = true)
        assertFalse(cleanedText.contains("<table>"))
        assertFalse(cleanedText.contains("<img"))
        assertTrue(cleanedText.contains("Finding:"))
        assertTrue(cleanedText.contains("K+ | 3.2"))
    }

    @Test
    fun `re-importing same deck replaces old cards and delete imported items removes deck media folder while keeping user cards`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            repo.ensureSeeded()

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

            // Import deck with media
            val stage1 = createTempDir("stage1").apply {
                File(this, "old.png").writeBytes(byteArrayOf(1, 2, 3))
            }
            val firstTsv = "Q1\tA1\nQ2\tA2"
            val firstDraft = (AnkiDeckImporter.parseDelimitedText(firstTsv, "Pulm_Deck.tsv") as AnkiDeckParseOutcome.Success).draft
            assertTrue(repo.saveImportedAnkiDeck(firstDraft.deckSlug, AnkiDeckImporter.toAnkiCardEntities(firstDraft), stage1))
            val deckMediaDir = AnkiDeckMediaStore.getDeckMediaDir(context, firstDraft.deckSlug)
            assertTrue(File(deckMediaDir, "old.png").exists())

            // Re-import without media -> old media removed, no duplicate cards
            val secondTsv = "Q1 Updated\tA1 Updated"
            val secondDraft = (AnkiDeckImporter.parseDelimitedText(secondTsv, "Pulm_Deck.tsv") as AnkiDeckParseOutcome.Success).draft
            assertTrue(repo.saveImportedAnkiDeck(secondDraft.deckSlug, AnkiDeckImporter.toAnkiCardEntities(secondDraft), null))
            assertFalse(File(deckMediaDir, "old.png").exists())
            assertEquals(1, db.ankiCardDao().getAllOnce().count { it.id.startsWith("import_deck_pulm_deck_") })

            // Save second deck with media, then delete imported items -> wipes media root and preserves user card
            val stage2 = createTempDir("stage2").apply {
                File(this, "keep_test.png").writeBytes(byteArrayOf(7, 8))
            }
            val cardioDraft = (AnkiDeckImporter.parseDelimitedText("Q\tA", "Cardio_Deck.tsv") as AnkiDeckParseOutcome.Success).draft
            assertTrue(repo.saveImportedAnkiDeck(cardioDraft.deckSlug, AnkiDeckImporter.toAnkiCardEntities(cardioDraft), stage2))
            assertTrue(File(AnkiDeckMediaStore.getDeckMediaDir(context, cardioDraft.deckSlug), "keep_test.png").exists())

            repo.removeImportedKnowledge()
            assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_") })
            assertNotNull(db.ankiCardDao().getById("user_manual_keep_1"))
            assertFalse(AnkiDeckMediaStore.getMediaRootDir(context).exists())
        } finally {
            db.close()
            AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        }
    }

    @Test
    fun `anki screen preview cancels without keeping staged media, saves with media and WebViews, and deletes media on removal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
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

            val cacheDir = createTempDir("ui_flow_media")
            val sqliteFile = File(cacheDir, "ui_apkg.sqlite")
            val apkgFile = File(cacheDir, "Endo_Deck.apkg")
            val sqliteDb = SQLiteDatabase.openOrCreateDatabase(sqliteFile, null)
            sqliteDb.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE notetypes (id INTEGER PRIMARY KEY, name TEXT NOT NULL, config BLOB NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
            sqliteDb.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)")
            sqliteDb.execSQL("INSERT INTO decks (id, name) VALUES (88, 'Endocrinology Deck')")
            sqliteDb.execSQL("INSERT INTO notetypes (id, name, config) VALUES (10, 'Cloze', ?)", arrayOf<Any>(byteArrayOf(0x08, 0x01)))
            for (i in 1..6) {
                sqliteDb.execSQL(
                    "INSERT INTO notes (id, mid, tags, flds) VALUES (?, 10, 'endo', ?)",
                    arrayOf<Any>(i.toLong(), "<div>Endo {{c1::Answer $i}} <img src=\"thyroid.png\"></div>\u001FExtra")
                )
                sqliteDb.execSQL("INSERT INTO cards (id, nid, did) VALUES (?, ?, 88)", arrayOf<Any>(100L + i, i.toLong()))
            }
            sqliteDb.execSQL("INSERT INTO notes (id, mid, tags, flds) VALUES (99, 10, '', '\u001FEmptyFrontSkipped')")
            sqliteDb.execSQL("INSERT INTO cards (id, nid, did) VALUES (199, 99, 88)")
            sqliteDb.close()
            buildZipFile(
                apkgFile,
                listOf(
                    "collection.anki21" to sqliteFile.readBytes(),
                    "0" to byteArrayOf(9, 8, 7),
                    "1" to byteArrayOf(4, 5, 6),
                    "media" to """{"0":"thyroid.png","1":"murmur.mp3"}""".toByteArray()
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
                                runBlocking {
                                    val entities = AnkiDeckImporter.toAnkiCardEntities(preview.draft)
                                    repo.saveImportedAnkiDeck(
                                        preview.draft.deckSlug,
                                        entities,
                                        preview.draft.stagedMediaDir
                                    )
                                    stateHolder = AnkiDeckImportUiState.Saved(
                                        AnkiDeckImportSummary(
                                            deckName = preview.draft.deckName,
                                            totalSaved = entities.size,
                                            skippedCount = preview.draft.skippedCount,
                                            savedMediaCount = preview.draft.savedMediaCount,
                                            skippedTooLargeCount = preview.draft.skippedTooLargeCount,
                                            skippedAudioVideoCount = preview.draft.skippedAudioVideoCount,
                                            skippedOverLimitMediaCount = preview.draft.skippedOverLimitMediaCount,
                                            skippedOtherMediaCount = preview.draft.skippedOtherMediaCount,
                                            totalMediaCount = preview.draft.totalMediaCount,
                                            mediaLimitExceeded = preview.draft.mediaLimitExceeded
                                        )
                                    )
                                }
                            }
                        },
                        onDismissDeckImport = {
                            val preview = stateHolder as? AnkiDeckImportUiState.Preview
                            AnkiDeckImporter.cleanupDraftTempFiles(preview?.draft, deleteStagedMedia = true)
                            stateHolder = AnkiDeckImportUiState.Idle
                        }
                    )
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("anki_import_deck_button").assertIsDisplayed()

            // Parse into Preview -> verify notice, badge, WebView preview, and Cancel cleans up staged dir
            val firstParsed = (AnkiDeckImporter.parseFile(apkgFile, "Endo_Deck.apkg", cacheDir) as AnkiDeckParseOutcome.Success).draft
            val firstStageDir = firstParsed.stagedMediaDir!!
            assertTrue(firstStageDir.exists())
            stateHolder = AnkiDeckImportUiState.Preview(firstParsed)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("anki_deck_preview_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("Endocrinology Deck").assertIsDisplayed()
            composeRule.onNodeWithText("6 cards · 1 skipped").assertIsDisplayed()
            composeRule.onNodeWithText("1 audio or video files are not supported in this version.").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_preview_list")
                .performScrollToNode(hasTestTag("anki_deck_preview_card_1"))
            composeRule.onNodeWithTag("anki_deck_preview_front_1").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_preview_back_1").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_preview_list")
                .performScrollToNode(hasTestTag("anki_deck_preview_card_5"))
            assertEquals(0, composeRule.onAllNodesWithTag("anki_deck_preview_card_6").fetchSemanticsNodes().size)

            composeRule.onNodeWithTag("anki_deck_preview_cancel").performClick()
            composeRule.waitForIdle()
            assertFalse("Cancel must clean up staged media", firstStageDir.exists())
            runBlocking {
                assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_deck_") })
            }

            // Re-parse & Save -> promotes media, shows Saved notice, and renders card front/back in WebViews
            val secondParsed = (AnkiDeckImporter.parseFile(apkgFile, "Endo_Deck.apkg", cacheDir) as AnkiDeckParseOutcome.Success).draft
            stateHolder = AnkiDeckImportUiState.Preview(secondParsed)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("anki_deck_preview_save").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("anki_deck_import_saved").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_group_endocrinology_deck").assertIsDisplayed()
            val promotedMediaDir = AnkiDeckMediaStore.getDeckMediaDir(context, secondParsed.deckSlug)
            assertTrue(File(promotedMediaDir, "thyroid.png").exists())

            // Expand/scroll to card: list row must NOT contain WebViews; tapping opens full-screen WebView dialog
            composeRule.onNodeWithTag("anki_list")
                .performScrollToNode(hasTestTag("anki_card_import_deck_endocrinology_deck_1"))
            composeRule.onNodeWithTag("anki_card_import_deck_endocrinology_deck_1")
                .performScrollTo()
                .assertIsDisplayed()
            assertEquals(
                "Anki list row must not embed a WebView",
                0,
                composeRule.onAllNodesWithTag(
                    "anki_card_front_webview_import_deck_endocrinology_deck_1",
                    useUnmergedTree = true
                ).fetchSemanticsNodes().size
            )
            assertEquals(
                "Anki list row must not embed a back WebView",
                0,
                composeRule.onAllNodesWithTag(
                    "anki_card_back_webview_import_deck_endocrinology_deck_1",
                    useUnmergedTree = true
                ).fetchSemanticsNodes().size
            )
            composeRule.onNodeWithTag("anki_card_import_deck_endocrinology_deck_1").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(
                "anki_card_front_webview_import_deck_endocrinology_deck_1",
                useUnmergedTree = true
            ).assertIsDisplayed()
            composeRule.onNodeWithTag("anki_fullscreen_reveal_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(
                "anki_card_back_webview_import_deck_endocrinology_deck_1",
                useUnmergedTree = true
            ).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("anki_fullscreen_close_button").performClick()
            composeRule.waitForIdle()

            // Delete imported items removes cards AND filesDir/anki_media/<deck-slug> folder while preserving user card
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
            assertFalse("Media folder must be deleted", promotedMediaDir.exists())
            assertEquals("This card could not be displayed", ANKI_CARD_DISPLAY_ERROR_MESSAGE)
        } finally {
            db.close()
            AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        }
    }
}
