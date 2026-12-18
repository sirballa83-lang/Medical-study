package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ANKI_SKIP_MEDIA_DEFAULT_THRESHOLD_BYTES
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImportStage
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.AnkiDeckImporter
import com.example.data.local.AnkiDeckMediaStore
import com.example.data.local.AnkiDeckParseOutcome
import com.example.data.local.AnkiImportedDeckRecord
import com.example.data.local.AnkiImportedDeckRecordPrefs
import com.example.data.local.MAX_ANKI_MEDIA_FILE_BYTES
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.TooLargeMediaFileException
import com.example.data.local.ZstdStreamDecompressor
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AnkiDeckSourceFormat
import com.example.data.model.AppSearchGroup
import com.example.ui.AiTaskState
import com.example.ui.components.ANKI_CARD_MAX_HEIGHT_DP
import com.example.ui.components.ANKI_CARD_MIN_HEIGHT_DP
import com.example.ui.components.AnkiCardHtmlBuilder
import com.example.ui.components.AnkiDeckImportErrorDialog
import com.example.ui.components.AnkiDeckImportOptionsDialog
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.theme.MedMasteryTheme
import com.github.luben.zstd.Zstd
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3SAnkiStreamingAndDisplayTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun buildSampleApkgBytes(
        tempDir: File,
        deckName: String = "Board Medicine Deck",
        includeClozeAndBasic: Boolean = true,
        mediaEntries: Map<String, ByteArray> = mapOf("0" to byteArrayOf(1, 2, 3, 4)),
        mediaManifestJson: String = """{"0":"diagram.png"}"""
    ): ByteArray {
        val sqliteFile = File(tempDir, "col_${System.nanoTime()}.sqlite")
        val db = SQLiteDatabase.openOrCreateDatabase(sqliteFile, null)
        try {
            db.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL("CREATE TABLE notetypes (id INTEGER PRIMARY KEY, name TEXT NOT NULL, config BLOB NOT NULL)")
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
            db.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)")

            db.execSQL("INSERT INTO decks (id, name) VALUES (10, ?)", arrayOf<Any>(deckName))
            db.execSQL("INSERT INTO notetypes (id, name, config) VALUES (100, 'Basic', ?)", arrayOf<Any>(byteArrayOf(0x08, 0x00)))
            db.execSQL("INSERT INTO notetypes (id, name, config) VALUES (200, 'Cloze', ?)", arrayOf<Any>(byteArrayOf(0x08, 0x01)))

            db.execSQL(
                "INSERT INTO notes (id, mid, tags, flds) VALUES (1, 200, 'cardio', ?)",
                arrayOf<Any>("Treat {{c1::hyperkalemia::electrolyte}} with <img src=\"diagram.png\">")
            )
            db.execSQL("INSERT INTO cards (id, nid, did) VALUES (101, 1, 10)")

            if (includeClozeAndBasic) {
                db.execSQL(
                    "INSERT INTO notes (id, mid, tags, flds) VALUES (2, 100, 'renal', ?)",
                    arrayOf<Any>("First line for nephrotic edema?\u001FLoop diuretic")
                )
                db.execSQL("INSERT INTO cards (id, nid, did) VALUES (102, 2, 10)")
            }
        } finally {
            db.close()
        }

        val sqliteBytes = sqliteFile.readBytes()
        sqliteFile.delete()

        val zipFile = File(tempDir, "tmp_${System.nanoTime()}.apkg")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("collection.anki21"))
            zos.write(sqliteBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("media"))
            zos.write(mediaManifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            mediaEntries.forEach { (key, bytes) ->
                zos.putNextEntry(ZipEntry(key))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return zipFile.readBytes().also { zipFile.delete() }
    }

    @Test
    fun `apkg streams directly from URI without copying full file and checks free space against collection size`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_stream_apkg").apply {
            deleteRecursively()
            mkdirs()
        }
        AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)

        try {
            val apkgBytes = buildSampleApkgBytes(tempDir)
            val reportedLargeApkgSize = 550L * 1024L * 1024L // 550 MB reported file size
            val smallAvailableCache = 25L * 1024L * 1024L // 25 MB free (< 550 MB, >> sqlite collection size)

            val backingFile = File(tempDir, "LargeMediaDeck.apkg").apply { writeBytes(apkgBytes) }
            val authority = "com.example.test.streamapkg"
            val uri = Uri.parse("content://$authority/LargeMediaDeck.apkg")
            org.robolectric.Robolectric.buildContentProvider(SyncApkgContentProvider::class.java).create(authority)
            SyncApkgContentProvider.entries[uri] = SyncApkgEntry(
                displayName = "LargeMediaDeck.apkg",
                reportedSizeBytes = reportedLargeApkgSize,
                backingFile = backingFile
            )

            // 1. Succeeds despite 550 MB reported size > 25 MB free cache because only collection is extracted!
            val successOutcome = AnkiDeckImporter.parseFromUri(
                context = context,
                uri = uri,
                skipMedia = false,
                availableCacheBytesProvider = { smallAvailableCache }
            )
            val errDetail = (successOutcome as? AnkiDeckParseOutcome.Error)?.let { "${it.stage}: ${it.exactError}" }
            assertTrue("Expected streaming APKG parse success, got $successOutcome ($errDetail)", successOutcome is AnkiDeckParseOutcome.Success)
            val draft = (successOutcome as AnkiDeckParseOutcome.Success).draft
            assertEquals("Board Medicine Deck", draft.deckName)
            assertEquals(AnkiDeckSourceFormat.APKG, draft.sourceFormat)
            assertTrue(draft.hasClozeCards)
            assertTrue(draft.hasBasicCards)
            assertEquals(1, draft.savedMediaCount)

            val copiedWholeArchiveFiles = context.cacheDir.listFiles()?.filter { it.name.startsWith("anki_src_") }.orEmpty()
            assertTrue("APKG must never be copied into cacheDir: $copiedWholeArchiveFiles", copiedWholeArchiveFiles.isEmpty())
            AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)

            // 2. Fails at READING_COLLECTION when available cache is smaller than the extracted collection itself
            val tinyCache = 1024L
            val failOutcome = AnkiDeckImporter.parseFromUri(
                context = context,
                uri = uri,
                skipMedia = true,
                availableCacheBytesProvider = { tinyCache }
            )
            assertTrue(failOutcome is AnkiDeckParseOutcome.Error)
            val error = failOutcome as AnkiDeckParseOutcome.Error
            assertEquals(AnkiDeckImportStage.READING_COLLECTION, error.stage)
            assertTrue(error.exactError.isNotBlank())
        } finally {
            AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `inspectUriForImport defaults skipMedia ON above 200 MB and skips media cleanly when enabled`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_skip_media").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val apkgBytes = buildSampleApkgBytes(tempDir)
            val largeBacking = File(tempDir, "Over200MB.apkg").apply { writeBytes(apkgBytes) }
            val smallBacking = File(tempDir, "Under200MB.apkg").apply { writeBytes(apkgBytes) }
            val authority = "com.example.test.skipmedia"
            val largeUri = Uri.parse("content://$authority/Over200MB.apkg")
            val smallUri = Uri.parse("content://$authority/Under200MB.apkg")
            org.robolectric.Robolectric.buildContentProvider(SyncApkgContentProvider::class.java).create(authority)

            SyncApkgContentProvider.entries[largeUri] = SyncApkgEntry(
                displayName = "Over200MB.apkg",
                reportedSizeBytes = ANKI_SKIP_MEDIA_DEFAULT_THRESHOLD_BYTES + 1024L,
                backingFile = largeBacking
            )
            SyncApkgContentProvider.entries[smallUri] = SyncApkgEntry(
                displayName = "Under200MB.apkg",
                reportedSizeBytes = 50L * 1024L * 1024L,
                backingFile = smallBacking
            )

            val largeInspection = AnkiDeckImporter.inspectUriForImport(context, largeUri).getOrThrow()
            assertTrue(largeInspection.isLikelyApkg)
            assertTrue("Files over 200 MB must default Skip media ON", largeInspection.skipMediaDefault)

            val smallInspection = AnkiDeckImporter.inspectUriForImport(context, smallUri).getOrThrow()
            assertTrue(smallInspection.isLikelyApkg)
            assertFalse("Files under 200 MB should default Skip media OFF", smallInspection.skipMediaDefault)

            val outcome = AnkiDeckImporter.parseFromUri(
                context = context,
                uri = largeUri,
                skipMedia = true
            )
            assertTrue(outcome is AnkiDeckParseOutcome.Success)
            val draft = (outcome as AnkiDeckParseOutcome.Success).draft
            assertTrue(draft.mediaSkippedByOption)
            assertEquals(0, draft.savedMediaCount)
            assertEquals(1, draft.skippedMediaCount)
            assertEquals(1, draft.skippedMediaDetails.size)
            assertEquals("diagram.png", draft.skippedMediaDetails[0].fileName)
            assertTrue(draft.skippedMediaDetails[0].reason.contains("Skip media"))
            assertNull(draft.stagedMediaDir)
            AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `skipped oversized image reports exact file name, size, and reason`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_skipped_image_details").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val zstdHeaderPlusPayload = byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte(), 1, 2, 3)
            val apkgBytes = buildSampleApkgBytes(
                tempDir = tempDir,
                mediaEntries = mapOf(
                    "0" to byteArrayOf(1, 2, 3),
                    "1" to zstdHeaderPlusPayload
                ),
                mediaManifestJson = """{"0":"ok.png","1":"huge_ecg.png"}"""
            )
            val detailsBacking = File(tempDir, "MediaDetails.apkg").apply { writeBytes(apkgBytes) }
            val authority = "com.example.test.mediadetails"
            val uri = Uri.parse("content://$authority/MediaDetails.apkg")
            org.robolectric.Robolectric.buildContentProvider(SyncApkgContentProvider::class.java).create(authority)
            SyncApkgContentProvider.entries[uri] = SyncApkgEntry(
                displayName = "MediaDetails.apkg",
                reportedSizeBytes = apkgBytes.size.toLong(),
                backingFile = detailsBacking
            )

            val customDecompressor = ZstdStreamDecompressor { input, output, maxBytes ->
                val raw = input.readBytes()
                if (AnkiDeckMediaStore.isZstdHeader(raw) && maxBytes == MAX_ANKI_MEDIA_FILE_BYTES) {
                    throw TooLargeMediaFileException()
                }
                output.write(Zstd.decompress(raw, maxBytes.toInt()))
            }

            val outcome = AnkiDeckImporter.parseFromUri(
                context = context,
                uri = uri,
                skipMedia = false,
                zstdDecompressor = customDecompressor
            )
            assertTrue(outcome is AnkiDeckParseOutcome.Success)
            val draft = (outcome as AnkiDeckParseOutcome.Success).draft
            assertEquals(
                "Expected 1 saved media, skipped=${draft.skippedMediaDetails}",
                1,
                draft.savedMediaCount
            )
            assertEquals(1, draft.skippedTooLargeCount)
            val skippedImg = draft.skippedMediaDetails.firstOrNull { it.fileName == "huge_ecg.png" }
            assertNotNull("Expected skipped image detail for huge_ecg.png", skippedImg)
            assertTrue(skippedImg!!.isImage)
            assertTrue(skippedImg.reason.contains("10 MB"))
            AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `cloze formatting preserves img, table, math, hints, and bold answers for TSV and APKG`() {
        val raw = "<div><img src=\"ecg.png\"> {{c1::Hyperkalemia::electrolyte}} shows \\(\\Delta = {{c2::\\frac{1}{2}}}\\)</div><table><tr><td>K+</td></tr></table>"
        val (front, back) = AnkiDeckImporter.formatClozeFrontAndBack(raw)

        assertTrue(front.contains("<img src=\"ecg.png\">"))
        assertTrue(front.contains("[electrolyte]"))
        assertTrue(front.contains("[...]"))
        assertTrue(front.contains("<table><tr><td>K+</td></tr></table>"))

        assertTrue(back.contains("<b>Hyperkalemia</b>"))
        assertTrue(back.contains("\\boldsymbol{\\frac{1}{2}}"))
        assertTrue(back.contains("<img src=\"ecg.png\">"))
        assertTrue(back.contains("<table><tr><td>K+</td></tr></table>"))
    }

    @Test
    fun `card HTML wraps body in #card-root and reports height without blank viewport feedback`() {
        val htmlDoc = AnkiCardHtmlBuilder.buildFullHtmlDocument(
            rawCardHtml = "<p>First-line management of torsades de pointes?</p>",
            mediaDir = null,
            textColorArgb = 0xFF111111.toInt(),
            borderColorArgb = 0xFFCCCCCC.toInt(),
            headerBgArgb = 0xFFEEEEEE.toInt(),
            fontSizePx = 15f
        )
        assertTrue(htmlDoc.contains("<div id=\"card-root\">"))
        assertTrue(htmlDoc.contains("height: auto !important"))
        assertTrue(htmlDoc.contains("min-height: 0 !important"))
        assertTrue(htmlDoc.contains("getBoundingClientRect()"))
        assertTrue(htmlDoc.contains("ResizeObserver"))
        assertTrue(ANKI_CARD_MIN_HEIGHT_DP in 20..48)
        assertTrue(ANKI_CARD_MAX_HEIGHT_DP >= 240)
    }

    @Test
    fun `per-deck delete removes only chosen deck and its media while preserving other decks search entries`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        val db = openInMemoryDb(context)

        try {
            val repo = MedRepository(db, context)
            val cardA = AnkiCardEntity(
                id = "import_deck_alpha_deck_1",
                track = AnkiCardTrack.APKG_CLOZE.name,
                subjectTrackId = "Alpha Deck",
                front = "Alpha pericarditis question",
                back = "Alpha pericarditis answer",
                extra = "cardio",
                confidenceTag = "IMPORTED"
            )
            val cardB = AnkiCardEntity(
                id = "import_deck_beta_deck_1",
                track = AnkiCardTrack.APKG_BASIC.name,
                subjectTrackId = "Beta Deck",
                front = "Beta endocarditis question",
                back = "Beta endocarditis answer",
                extra = "id",
                confidenceTag = "IMPORTED"
            )
            val userCard = AnkiCardEntity(
                id = "user_card_keep_1",
                track = AnkiCardTrack.CLOZE_TSV.name,
                subjectTrackId = "internal_medicine",
                front = "User own pericarditis card",
                back = "User own answer",
                extra = "",
                confidenceTag = "HIGH"
            )

            val mediaDirA = File(context.cacheDir, "stage_alpha").apply {
                mkdirs()
                File(this, "alpha.png").writeBytes(byteArrayOf(1, 2))
            }
            val mediaDirB = File(context.cacheDir, "stage_beta").apply {
                mkdirs()
                File(this, "beta.png").writeBytes(byteArrayOf(3, 4))
            }

            assertTrue(repo.saveImportedAnkiDeck("alpha_deck", listOf(cardA), stagedMediaDir = mediaDirA, deckName = "Alpha Deck", sourceFormat = AnkiDeckSourceFormat.APKG))
            assertTrue(repo.saveImportedAnkiDeck("beta_deck", listOf(cardB), stagedMediaDir = mediaDirB, deckName = "Beta Deck", sourceFormat = AnkiDeckSourceFormat.APKG))
            repo.saveAnkiCards(listOf(userCard))

            val removed = repo.deleteImportedAnkiDeck("alpha_deck")
            assertEquals(1, removed)

            val remainingCards = db.ankiCardDao().getAllOnce()
            assertFalse(remainingCards.any { it.id == "import_deck_alpha_deck_1" })
            assertTrue(remainingCards.any { it.id == "import_deck_beta_deck_1" })
            assertTrue(remainingCards.any { it.id == "user_card_keep_1" })

            assertFalse(File(AnkiDeckMediaStore.getDeckMediaDir(context, "alpha_deck"), "alpha.png").exists())
            assertTrue(File(AnkiDeckMediaStore.getDeckMediaDir(context, "beta_deck"), "beta.png").exists())
            val records = AnkiImportedDeckRecordPrefs.load(context)
            assertFalse("alpha_deck" in records)
            assertTrue("beta_deck" in records)

            // Remaining deck and user card remain searchable via FTS
            val alphaSearch = repo.searchAppWideGroup(AppSearchGroup.ANKI, "pericarditis")
            assertEquals(1, alphaSearch.items.size)
            assertEquals("user_card_keep_1", alphaSearch.items[0].target.let {
                (it as com.example.data.model.AppSearchTarget.AnkiCard).cardId
            })
            val betaSearch = repo.searchAppWideGroup(AppSearchGroup.ANKI, "endocarditis")
            assertEquals(1, betaSearch.items.size)
        } finally {
            db.close()
            AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        }
    }

    @Test
    fun `ui shows source badges without CLOZE TSV for APKG, error stage dialog, and per-deck delete confirmation`() {
        val apkgCard = AnkiCardEntity(
            id = "import_deck_cardio_apkg_1",
            track = AnkiCardTrack.APKG_CLOZE.name,
            subjectTrackId = "Cardio APKG",
            front = "Treatment for [acute MI]?",
            back = "Treatment for <b>aspirin</b>?",
            extra = "",
            confidenceTag = "IMPORTED"
        )
        val deckRecords = mapOf(
            "cardio_apkg" to AnkiImportedDeckRecord(
                deckSlug = "cardio_apkg",
                deckName = "Cardio APKG",
                sourceFormat = AnkiDeckSourceFormat.APKG,
                hasClozeCards = true,
                hasBasicCards = false,
                cardCount = 1
            )
        )
        var deletedSlug: String? = null
        var importState by mutableStateOf<AnkiDeckImportUiState>(
            AnkiDeckImportUiState.Error(
                message = "Could not read deck",
                stage = AnkiDeckImportStage.READING_NOTES,
                exactError = "SQLiteException: missing notes table"
            )
        )

        composeRule.setContent {
            MedMasteryTheme {
                AnkiStudioScreen(
                    cards = listOf(apkgCard),
                    verifiedKeys = emptySet(),
                    ankiGenState = AiTaskState.Idle,
                    onToggleMastered = {},
                    onToggleVerified = { _, _ -> },
                    onDeleteCard = {},
                    onGenerateFastAnkiPair = { _, _ -> },
                    deckImportState = importState,
                    importedDeckRecords = deckRecords,
                    onDismissDeckImport = { importState = AnkiDeckImportUiState.Idle },
                    onDeleteDeck = { slug -> deletedSlug = slug }
                )
            }
        }

        composeRule.waitForIdle()
        // Diagnostics error dialog shows stage name & exact error
        composeRule.onNodeWithTag("anki_import_error_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("anki_import_error_stage").assertIsDisplayed()
        composeRule.onNodeWithTag("anki_import_error_exact").assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("SQLiteException: missing notes table").fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithTag("anki_import_error_dismiss").performClick()
        composeRule.waitForIdle()

        // Deck header & card show APKG · CLOZE and never CLOZE TSV
        composeRule.onNodeWithTag("anki_list").performScrollToIndex(2)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("anki_deck_source_badge_cardio_apkg", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("APKG · CLOZE").fetchSemanticsNodes().isNotEmpty()
        )
        assertEquals(0, composeRule.onAllNodesWithText("Cardio APKG · CLOZE TSV").fetchSemanticsNodes().size)

        // Per-deck delete opens confirmation dialog with deck name & card count
        composeRule.onNodeWithTag("anki_deck_delete_button_cardio_apkg").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("anki_delete_deck_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Delete \"Cardio APKG\" (1 cards)? Only this deck and its media files will be removed. Other decks and your own cards stay."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("anki_delete_deck_confirm_button").performClick()
        composeRule.waitForIdle()

        assertEquals("cardio_apkg", deletedSlug)
    }

    @Test
    fun `options dialog defaults Skip media ON for files over 200 MB and forwards user toggle`() {
        var confirmedSkipMedia: Boolean? = null
        val inspection = com.example.data.local.AnkiUriInspection(
            uri = Uri.parse("content://example/HugeBoardDeck.apkg"),
            fileName = "HugeBoardDeck.apkg",
            sizeBytes = 300L * 1024L * 1024L,
            isLikelyApkg = true,
            skipMediaDefault = true
        )
        composeRule.setContent {
            MedMasteryTheme {
                AnkiDeckImportOptionsDialog(
                    state = AnkiDeckImportUiState.ReadyToConfigure(inspection),
                    onStartImport = { skip -> confirmedSkipMedia = skip },
                    onCancel = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("anki_import_options_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("HugeBoardDeck.apkg").assertIsDisplayed()
        composeRule.onNodeWithTag("anki_import_options_start").performClick()
        composeRule.waitForIdle()
        assertEquals(true, confirmedSkipMedia)
    }
}

data class SyncApkgEntry(
    val displayName: String,
    val reportedSizeBytes: Long,
    val backingFile: File
)

class SyncApkgContentProvider : android.content.ContentProvider() {
    companion object {
        val entries = mutableMapOf<Uri, SyncApkgEntry>()
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): android.database.Cursor? {
        val entry = entries[uri] ?: return null
        val cols = arrayOf(
            android.provider.OpenableColumns.DISPLAY_NAME,
            android.provider.OpenableColumns.SIZE
        )
        return android.database.MatrixCursor(cols).apply {
            addRow(arrayOf<Any>(entry.displayName, entry.reportedSizeBytes))
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): android.content.res.AssetFileDescriptor? {
        val entry = entries[uri] ?: return null
        val pfd = android.os.ParcelFileDescriptor.open(
            entry.backingFile,
            android.os.ParcelFileDescriptor.MODE_READ_ONLY
        )
        return android.content.res.AssetFileDescriptor(
            pfd,
            0,
            android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH
        )
    }

    override fun getType(uri: Uri): String = "application/octet-stream"
    override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: android.content.ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
