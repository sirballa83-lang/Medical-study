package com.example

import android.content.Context
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import android.provider.OpenableColumns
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
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ANKI_DB_BATCH_SIZE
import com.example.data.local.ANKI_DECK_TOO_LARGE_MESSAGE
import com.example.data.local.ANKI_IMPORT_CANCELLED_MESSAGE
import com.example.data.local.ANKI_IMPORT_INCOMPLETE_MESSAGE
import com.example.data.local.ANKI_PREVIEW_CARD_LIMIT
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImportStage
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.AnkiDeckImporter
import com.example.data.local.AnkiDeckMediaStore
import com.example.data.local.AnkiDeckParseOutcome
import com.example.data.local.AppSearchEngine
import com.example.data.local.DocumentEntity
import com.example.data.local.IncompleteAnkiImportCheckpoint
import com.example.data.local.MAX_ANKI_DECK_BYTES
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.SearchIndexEntity
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.formatNotEnoughAnkiStorageMessage
import com.example.data.local.formatSavingAnkiCardsMessage
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AppSearchGroup
import com.example.ui.AiTaskState
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3RLargeAnkiImportTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun waitUntilWithMainLooper(timeoutMs: Long = 5000L, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return true
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return predicate()
    }

    private fun buildLargeApkg(
        apkgFile: File,
        tempDir: File,
        validNotesCount: Int,
        skippedNotesCount: Int = 0
    ) {
        val sqliteFile = File(tempDir, "gen_col_${System.nanoTime()}.sqlite")
        val db = SQLiteDatabase.openOrCreateDatabase(sqliteFile, null)
        try {
            db.execSQL("CREATE TABLE decks (id INTEGER PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL("CREATE TABLE notetypes (id INTEGER PRIMARY KEY, name TEXT NOT NULL, config BLOB NOT NULL)")
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
            db.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)")

            db.execSQL("INSERT INTO decks (id, name) VALUES (42, 'Massive Cardiology Deck')")
            db.execSQL(
                "INSERT INTO notetypes (id, name, config) VALUES (?, ?, ?)",
                arrayOf<Any>(100L, "Basic", byteArrayOf(0x08, 0x00))
            )

            db.beginTransaction()
            try {
                for (i in 1..validNotesCount) {
                    val noteId = i.toLong()
                    db.execSQL(
                        "INSERT INTO notes (id, mid, tags, flds) VALUES (?, 100, ?, ?)",
                        arrayOf<Any>(noteId, "high_yield", "Question $i\u001FAnswer $i")
                    )
                    db.execSQL(
                        "INSERT INTO cards (id, nid, did) VALUES (?, ?, 42)",
                        arrayOf<Any>(10000L + i, noteId)
                    )
                }
                for (j in 1..skippedNotesCount) {
                    val noteId = (validNotesCount + j).toLong()
                    db.execSQL(
                        "INSERT INTO notes (id, mid, tags, flds) VALUES (?, 100, '', '\u001FMissingFront')",
                        arrayOf<Any>(noteId)
                    )
                    db.execSQL(
                        "INSERT INTO cards (id, nid, did) VALUES (?, ?, 42)",
                        arrayOf<Any>(50000L + j, noteId)
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }

        val sqliteBytes = sqliteFile.readBytes()
        sqliteFile.delete()

        ZipOutputStream(FileOutputStream(apkgFile)).use { zos ->
            zos.putNextEntry(ZipEntry("collection.anki21"))
            zos.write(sqliteBytes)
            zos.closeEntry()

            val mediaManifest = """{"0":"ecg.png","1":"murmur.mp3"}"""
            zos.putNextEntry(ZipEntry("media"))
            zos.write(mediaManifest.toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("0"))
            zos.write(byteArrayOf(1, 2, 3, 4))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("1"))
            zos.write(byteArrayOf(5, 6, 7))
            zos.closeEntry()
        }
    }

    @Test
    fun `1 GB limit constant applies across apkg, tsv, and csv while rejecting larger files`() {
        assertEquals(1_073_741_824L, MAX_ANKI_DECK_BYTES)
        assertTrue(ANKI_DECK_TOO_LARGE_MESSAGE.contains("1 GB"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheDir = File(context.cacheDir, "test_1gb_limits").apply {
            deleteRecursively()
            mkdirs()
        }

        try {
            listOf("huge_deck.apkg", "huge_deck.tsv", "huge_deck.csv").forEach { fileName ->
                val oversized = File(cacheDir, fileName)
                RandomAccessFile(oversized, "rw").use { raf ->
                    raf.setLength(MAX_ANKI_DECK_BYTES + 1L)
                }
                val outcome = AnkiDeckImporter.parseFile(oversized, fileName, cacheDir)
                assertEquals(
                    "Expected 1 GB limit rejection for $fileName",
                    AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE),
                    outcome
                )
                oversized.delete()
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `free space check fails BEFORE starting copy and leaves cacheDir clean`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)

        val uri = Uri.parse("content://com.example.test/large_deck.apkg")
        val reportedSize = 600L * 1024L * 1024L // 600 MB -> needs ~1.12 GB (1,200 MiB)
        val availableBytes = 800L * 1024L * 1024L // 800 MiB < 1,200 MiB

        var streamOpened = false
        val shadowResolver = Shadows.shadowOf(context.contentResolver)
        shadowResolver.registerInputStream(
            uri,
            object : InputStream() {
                override fun read(): Int {
                    streamOpened = true
                    return -1
                }
            }
        )
        // Register fake OpenableColumns cursor via ContentProvider
        val authority = "com.example.test.spacecheck"
        val providerUri = Uri.parse("content://$authority/big_deck.apkg")
        org.robolectric.Robolectric.buildContentProvider(FakeMetadataProvider::class.java).create(authority)
        FakeMetadataProvider.entries[providerUri] = FakeMetadataEntry(
            displayName = "BigBoardDeck.apkg",
            sizeBytes = reportedSize,
            openStream = {
                streamOpened = true
                ByteArrayInputStream(byteArrayOf(1, 2, 3))
            }
        )

        val outcome = AnkiDeckImporter.parseFromUri(
            context = context,
            uri = providerUri,
            availableCacheBytesProvider = { availableBytes }
        )

        assertFalse("Input stream must NOT be opened when free space check fails", streamOpened)
        assertTrue(outcome is AnkiDeckParseOutcome.Error)
        val message = (outcome as AnkiDeckParseOutcome.Error).message
        assertEquals(
            formatNotEnoughAnkiStorageMessage(reportedSize * 2L, availableBytes),
            message
        )
        assertTrue(message.startsWith("Not enough free storage. This deck needs about "))
        assertTrue(message.contains(" GB free; you have "))
        val leftover = context.cacheDir.listFiles()?.filter { it.name.startsWith("anki_") }.orEmpty()
        assertTrue("No temp files should be created on failed free-space check", leftover.isEmpty())
    }

    @Test
    fun `streaming copy uses 1 MB chunks, reports percentage, and cancel deletes partial files with exact message`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)

        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val prefsStore = StudyPreferencesStore(context)
            val vm = MedMasteryViewModel(
                repository = repo,
                studyPrefsStore = prefsStore,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "",
                currentUserEmail = "",
                autoResumeIncompleteImportOnLaunch = false
            )

            val totalBytes = 3L * 1024L * 1024L // 3 MB -> 3 chunks of 1 MB
            val authority = "com.example.test.cancelcopy"
            val providerUri = Uri.parse("content://$authority/SlowDeck.apkg")
            org.robolectric.Robolectric.buildContentProvider(FakeMetadataProvider::class.java).create(authority)

            val firstChunkWritten = CountDownLatch(1)
            val allowContinue = CountDownLatch(1)
            val chunkSizesObserved = java.util.Collections.synchronizedList(mutableListOf<Int>())
            val streamingInput = object : InputStream() {
                private var bytesServed = 0L
                override fun read(): Int {
                    val b = ByteArray(1)
                    val n = read(b, 0, 1)
                    return if (n <= 0) -1 else (b[0].toInt() and 0xFF)
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    chunkSizesObserved.add(len)
                    if (bytesServed >= totalBytes) return -1
                    if (bytesServed >= 1024L * 1024L) {
                        firstChunkWritten.countDown()
                        // Wait until test triggers cancel (or safety timeout)
                        allowContinue.await(5, TimeUnit.SECONDS)
                    }
                    val toRead = minOf(len.toLong(), totalBytes - bytesServed).toInt()
                    java.util.Arrays.fill(b, off, off + toRead, 0x41.toByte())
                    bytesServed += toRead
                    return toRead
                }
            }
            FakeMetadataProvider.entries[providerUri] = FakeMetadataEntry(
                displayName = "SlowDeck.apkg",
                sizeBytes = totalBytes,
                openStream = { streamingInput }
            )
            Shadows.shadowOf(context.contentResolver).registerInputStream(providerUri, streamingInput)

            vm.importAnkiDeckUri(
                uri = providerUri,
                availableCacheBytesProvider = { 10L * 1024L * 1024L * 1024L }
            )

            assertTrue(
                "First 1 MB chunk should be copied before cancel",
                waitUntilWithMainLooper(5000L) { firstChunkWritten.count == 0L }
            )
            assertTrue(
                "Copy should request 1 MB chunks (1048576 bytes), observed=$chunkSizesObserved",
                chunkSizesObserved.contains(1024 * 1024)
            )
            val sawCopyProgress = waitUntilWithMainLooper(3000L) {
                val state = vm.ankiDeckImportState.value
                state is AnkiDeckImportUiState.Loading &&
                    state.stage == AnkiDeckImportStage.COPYING &&
                    (state.progressPercent ?: 0) >= 33
            }
            assertTrue("Expected copying progress >= 33%, actual=${vm.ankiDeckImportState.value}", sawCopyProgress)

            vm.cancelAnkiDeckImport()
            allowContinue.countDown()

            val sawCancelled = waitUntilWithMainLooper(5000L) {
                vm.ankiDeckImportState.value is AnkiDeckImportUiState.Cancelled
            }
            assertTrue("Expected Cancelled state, actual=${vm.ankiDeckImportState.value}", sawCancelled)
            assertEquals(
                ANKI_IMPORT_CANCELLED_MESSAGE,
                (vm.ankiDeckImportState.value as AnkiDeckImportUiState.Cancelled).message
            )
            val leftover = context.cacheDir.listFiles()?.filter { it.name.startsWith("anki_") }.orEmpty()
            assertTrue("Partial copy and temp files must be deleted on cancel: $leftover", leftover.isEmpty())
            assertEquals(null, prefsStore.getIncompleteAnkiImport())
        } finally {
            db.close()
            AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)
        }
    }

    @Test
    fun `1250-card apkg preview caps at 5 cards, streams 500-row batches with progress, indexes FTS, and cleans temp files`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheDir = File(context.cacheDir, "test_1250_apkg").apply {
            deleteRecursively()
            mkdirs()
        }
        AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        val db = openInMemoryDb(context)

        try {
            val repo = MedRepository(db, context)
            val apkgFile = File(cacheDir, "massive_cardio.apkg")
            buildLargeApkg(apkgFile, cacheDir, validNotesCount = 1250, skippedNotesCount = 5)

            val outcome = AnkiDeckImporter.parseFile(apkgFile, "massive_cardio.apkg", cacheDir)
            assertTrue("Expected parse success but got $outcome", outcome is AnkiDeckParseOutcome.Success)
            val draft = (outcome as AnkiDeckParseOutcome.Success).draft

            assertEquals("Massive Cardiology Deck", draft.deckName)
            assertEquals(1250, draft.totalCardCount)
            assertEquals(ANKI_PREVIEW_CARD_LIMIT, draft.previewCards.size)
            assertEquals(5, draft.skippedCount)
            assertEquals(1, draft.savedMediaCount)
            assertEquals(1, draft.skippedAudioVideoCount)
            assertEquals(1, draft.skippedMediaCount)

            // Verify streamAnkiCardBatches emits exact 500-row batches (500, 500, 250) without loading full list up front
            val batchSizes = mutableListOf<Int>()
            val progressReports = mutableListOf<String>()
            val totalSaved = repo.saveImportedAnkiDeckStreamed(
                deckSlug = draft.deckSlug,
                draft = draft,
                batchSize = ANKI_DB_BATCH_SIZE,
                onSavingProgress = { saved, total ->
                    batchSizes.add(saved)
                    progressReports.add(formatSavingAnkiCardsMessage(saved, total))
                }
            )

            assertEquals(1250, totalSaved)
            assertEquals(listOf(500, 1000, 1250), batchSizes)
            assertEquals(
                listOf(
                    "Saving cards: 500 of 1250.",
                    "Saving cards: 1000 of 1250.",
                    "Saving cards: 1250 of 1250."
                ),
                progressReports
            )

            val savedCards = db.ankiCardDao().getAllOnce().filter { it.id.startsWith("import_deck_massive_cardiology_deck_") }
            assertEquals(1250, savedCards.size)

            // Verify FTS search works on card #1250
            val searchResult = repo.searchAppWideGroup(AppSearchGroup.ANKI, "Question 1250")
            assertEquals(1, searchResult.items.size)

            // Verify temporary SQLite and staged media folder are cleaned up
            val leftoverTemp = cacheDir.listFiles()?.filter {
                it.name.startsWith("anki_col_") || it.name.startsWith("anki_media_stage_")
            }.orEmpty()
            assertTrue("Temporary SQLite and staging dirs must be deleted after save: $leftoverTemp", leftoverTemp.isEmpty())
            assertTrue(File(AnkiDeckMediaStore.getDeckMediaDir(context, draft.deckSlug), "ecg.png").exists())
        } finally {
            db.close()
            AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `1100-row TSV streams without readText, keeps 5 preview cards, and saves in 500-row batches`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheDir = File(context.cacheDir, "test_1100_tsv").apply {
            deleteRecursively()
            mkdirs()
        }
        val db = openInMemoryDb(context)

        try {
            val repo = MedRepository(db, context)
            val tsvFile = File(cacheDir, "Large_Renal_Pearls.tsv")
            tsvFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                for (i in 1..1100) {
                    writer.write("Renal Front $i\tRenal Back $i\tnephro\n")
                }
            }

            val outcome = AnkiDeckImporter.parseFile(tsvFile, "Large_Renal_Pearls.tsv", cacheDir)
            assertTrue(outcome is AnkiDeckParseOutcome.Success)
            val draft = (outcome as AnkiDeckParseOutcome.Success).draft
            assertEquals(1100, draft.totalCardCount)
            assertEquals(5, draft.previewCards.size)

            val progressCounts = mutableListOf<Int>()
            val saved = repo.saveImportedAnkiDeckStreamed(
                deckSlug = draft.deckSlug,
                draft = draft,
                batchSize = ANKI_DB_BATCH_SIZE,
                onSavingProgress = { savedSoFar, _ -> progressCounts.add(savedSoFar) }
            )
            assertEquals(1100, saved)
            assertEquals(listOf(500, 1000, 1100), progressCounts)
            assertEquals(1100, db.ankiCardDao().getAllOnce().count { it.id.startsWith("import_deck_large_renal_pearls_") })
        } finally {
            db.close()
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `interrupted import recovery on launch deletes temp files and half-written deck while preserving all other user data`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)
        AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)

        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            lateinit var leftoverSrc: File
            lateinit var leftoverCol: File
            lateinit var leftoverColWal: File
            lateinit var leftoverStageDir: File

            runBlocking {
                repo.ensureSeeded()

                // Seed existing data that MUST remain untouched
                val userCard = AnkiCardEntity(
                    id = "user_manual_keep_crash",
                    track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
                    subjectTrackId = "internal_medicine",
                    front = "Keep User Front",
                    back = "Keep User Back",
                    extra = "Pearl",
                    confidenceTag = "HIGH"
                )
                val otherDeckCard = AnkiCardEntity(
                    id = "import_deck_keep_other_deck_1",
                    track = AnkiCardTrack.APKG_BASIC.name,
                    subjectTrackId = "Keep Other Deck",
                    front = "Keep Other Front",
                    back = "Keep Other Back",
                    extra = "",
                    confidenceTag = "IMPORTED"
                )
                db.ankiCardDao().insertAll(listOf(userCard, otherDeckCard))
                db.searchIndexDao().insertAll(
                    listOf(
                        AppSearchEngine.toSearchIndexEntity(userCard),
                        AppSearchEngine.toSearchIndexEntity(otherDeckCard)
                    )
                )
                val userNote = NotebookNoteEntity(
                    id = "note_keep_crash_1",
                    notebookId = "nb_cardio",
                    subjectTrackId = "internal_medicine",
                    title = "Keep Note",
                    speakerFaculty = "",
                    examFocus = "",
                    primaryTopics = "",
                    auditFlag = "VERIFIED",
                    cleanedMarkdown = "Important resident note",
                    auditCorrectionNote = "",
                    userComment = "Keep comment",
                    confidenceTag = "HIGH"
                )
                db.notebookNoteDao().insert(userNote)
                val doc = DocumentEntity(
                    id = "doc_keep_crash_1",
                    title = "Keep Guideline",
                    originalFileName = "keep.pdf",
                    storedFileName = "doc_keep_crash_1.pdf",
                    mimeType = "application/pdf",
                    subjectTrackId = "internal_medicine",
                    pageCount = 1,
                    characterCount = 10,
                    fileSizeBytes = 100L,
                    hasExtractableText = true
                )
                db.documentDao().insertDocument(doc)
                db.vignetteAttemptDao().upsertAttempt(
                    VignetteAttemptEntity(
                        vignetteId = "ermp_2019_im_001",
                        subjectTrackId = "internal_medicine",
                        selectedOption = "A",
                        isCorrect = true,
                        timeSpentSeconds = 30
                    )
                )

                // Seed half-written crashed deck + leftover cacheDir temp files + checkpoint
                val halfWrittenCards = (1..3).map { idx ->
                    AnkiCardEntity(
                        id = "import_deck_crashed_deck_$idx",
                        track = AnkiCardTrack.APKG_BASIC.name,
                        subjectTrackId = "Crashed Deck",
                        front = "Half Front $idx",
                        back = "Half Back $idx",
                        extra = "",
                        confidenceTag = "IMPORTED"
                    )
                }
                db.ankiCardDao().insertAll(halfWrittenCards)
                db.searchIndexDao().insertAll(halfWrittenCards.map { AppSearchEngine.toSearchIndexEntity(it) })
            }

            leftoverSrc = File(context.cacheDir, "anki_src_crash123.tmp").apply { writeText("partial") }
            leftoverCol = File(context.cacheDir, "anki_col_crash123.sqlite").apply { writeText("sqlite") }
            leftoverColWal = File(context.cacheDir, "anki_col_crash123.sqlite-wal").apply { writeText("wal") }
            leftoverStageDir = File(context.cacheDir, "anki_media_stage_crashed_deck_abc").apply {
                mkdirs()
                File(this, "orphan.png").writeBytes(byteArrayOf(1, 2, 3))
            }

            val prefsStore = StudyPreferencesStore(context)
            prefsStore.saveIncompleteAnkiImport(
                IncompleteAnkiImportCheckpoint(
                    fileName = "Crashed_Deck.apkg",
                    deckSlug = "crashed_deck",
                    savingStarted = true
                ),
                synchronous = true
            )

            // Relaunch ViewModel
            val relaunchedVm = MedMasteryViewModel(
                repository = repo,
                studyPrefsStore = prefsStore,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "",
                currentUserEmail = "",
                autoResumeIncompleteImportOnLaunch = false
            )

            val sawIncompleteError = waitUntilWithMainLooper(10_000L) {
                val state = relaunchedVm.ankiDeckImportState.value
                state is AnkiDeckImportUiState.Error && state.message == ANKI_IMPORT_INCOMPLETE_MESSAGE
            }
            assertTrue(
                "Expected incomplete import recovery error on launch, actual=${relaunchedVm.ankiDeckImportState.value}",
                sawIncompleteError
            )

            assertFalse(leftoverSrc.exists())
            assertFalse(leftoverCol.exists())
            assertFalse(leftoverColWal.exists())
            assertFalse(leftoverStageDir.exists())
            assertEquals(null, prefsStore.getIncompleteAnkiImport())

            runBlocking {
                // Half-written deck is gone, existing data is 100% intact
                assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_deck_crashed_deck_") })
                assertNotNull(db.ankiCardDao().getById("user_manual_keep_crash"))
                assertNotNull(db.ankiCardDao().getById("import_deck_keep_other_deck_1"))
                assertNotNull(db.notebookNoteDao().getById("note_keep_crash_1"))
                assertNotNull(db.documentDao().getDocumentById("doc_keep_crash_1"))
                assertTrue(db.vignetteAttemptDao().getAllOnce().any { it.vignetteId == "ermp_2019_im_001" })
            }
        } finally {
            db.close()
            AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)
            AnkiDeckMediaStore.deleteAllImportedDeckMedia(context)
        }
    }

    @Test
    fun `ui shows percentage progress with Cancel, Cancelled message, and 5-card Preview with skipped media count`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheDir = File(context.cacheDir, "test_ui_large").apply {
            deleteRecursively()
            mkdirs()
        }
        val apkgFile = File(cacheDir, "massive_ui.apkg")
        buildLargeApkg(apkgFile, cacheDir, validNotesCount = 12, skippedNotesCount = 2)
        val draft = (AnkiDeckImporter.parseFile(apkgFile, "massive_ui.apkg", cacheDir) as AnkiDeckParseOutcome.Success).draft

        var cancelInvoked = false
        var stateHolder by mutableStateOf<AnkiDeckImportUiState>(
            AnkiDeckImportUiState.Loading(
                label = "Copying massive_ui.apkg... 42%",
                fileName = "massive_ui.apkg",
                stage = AnkiDeckImportStage.COPYING,
                progressPercent = 42
            )
        )

        try {
            composeRule.setContent {
                MedMasteryTheme {
                    AnkiStudioScreen(
                        cards = emptyList(),
                        verifiedKeys = emptySet(),
                        ankiGenState = AiTaskState.Idle,
                        onToggleMastered = {},
                        onToggleVerified = { _, _ -> },
                        onDeleteCard = {},
                        onGenerateFastAnkiPair = { _, _ -> },
                        deckImportState = stateHolder,
                        onCancelDeckImport = {
                            cancelInvoked = true
                            stateHolder = AnkiDeckImportUiState.Cancelled(ANKI_IMPORT_CANCELLED_MESSAGE)
                        },
                        onDismissDeckImport = { stateHolder = AnkiDeckImportUiState.Idle }
                    )
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("anki_deck_import_loading").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_import_percent").assertIsDisplayed()
            composeRule.onNodeWithText("42%").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_import_progress").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_import_cancel").performClick()
            composeRule.waitForIdle()

            assertTrue(cancelInvoked)
            composeRule.onNodeWithTag("anki_deck_import_cancelled").assertIsDisplayed()
            composeRule.onNodeWithText(ANKI_IMPORT_CANCELLED_MESSAGE).assertIsDisplayed()

            stateHolder = AnkiDeckImportUiState.Preview(draft)
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("anki_deck_preview_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("12 cards · 2 skipped").assertIsDisplayed()
            composeRule.onNodeWithText("First 5 of 12 cards").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_preview_skipped_media_count").assertIsDisplayed()
            composeRule.onNodeWithText("Skipped media: 1").assertIsDisplayed()
            composeRule.onNodeWithTag("anki_deck_preview_list")
                .performScrollToNode(hasTestTag("anki_deck_preview_card_5"))
            assertEquals(0, composeRule.onAllNodesWithTag("anki_deck_preview_card_6").fetchSemanticsNodes().size)
        } finally {
            AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
            cacheDir.deleteRecursively()
        }
    }
}

data class FakeMetadataEntry(
    val displayName: String,
    val sizeBytes: Long,
    val openStream: () -> InputStream
)

class FakeMetadataProvider : android.content.ContentProvider() {
    companion object {
        val entries = mutableMapOf<Uri, FakeMetadataEntry>()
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
        val cols = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(cols).apply {
            addRow(arrayOf<Any>(entry.displayName, entry.sizeBytes))
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): android.content.res.AssetFileDescriptor? {
        val entry = entries[uri] ?: return null
        val pipe = android.os.ParcelFileDescriptor.createPipe()
        val writeSide = android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        Thread {
            writeSide.use { out ->
                entry.openStream().use { input ->
                    input.copyTo(out)
                }
            }
        }.start()
        return android.content.res.AssetFileDescriptor(pipe[0], 0, entry.sizeBytes)
    }

    override fun getType(uri: Uri): String = "application/octet-stream"
    override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
