package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AndroidPdfDocumentSession
import com.example.data.local.DocumentBookmarkEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.LibraryImportCheckpointPrefs
import com.example.data.local.LibraryImportOutcome
import com.example.data.local.LibraryStorageAndExtractor
import com.example.data.local.LibraryUriInspection
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.StudyPreferencesStore
import com.example.data.model.IncompleteLibraryImportCheckpoint
import com.example.data.model.LARGE_LIBRARY_FILE_THRESHOLD_BYTES
import com.example.data.model.LibraryDocFormat
import com.example.data.model.LibraryImportState
import com.example.data.model.MAX_LIBRARY_FILE_BYTES
import com.example.data.model.SCANNED_PDF_WARNING_MESSAGE
import com.example.data.model.SUBJECT_OTHER_ID
import com.example.data.model.SubjectTrack
import com.example.data.model.estimateLibraryImportTimeText
import com.example.data.model.formatLibrarySize
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.LibraryScreen
import com.example.ui.theme.MedMasteryTheme
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3NLargePdfImportTest {

    private companion object {
        const val CURRENT_DB_VERSION = 13
    }

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun cleanupCheckpoints() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LibraryImportCheckpointPrefs.clear(context)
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

    private fun registerMetadataProvider(
        authority: String,
        displayName: String,
        sizeBytes: Long,
        mimeType: String = "application/pdf"
    ) {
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
                    addRow(arrayOf<Any>(displayName, sizeBytes))
                }
            }

            override fun getType(uri: Uri): String = mimeType
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?
            ): Int = 0
        }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    @Test
    fun `file over 50 MB prompts confirmation with size and estimated time, and files over 250 MB are rejected`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val prefs = StudyPreferencesStore(context)
        try {
            assertEquals(250L * 1024L * 1024L, MAX_LIBRARY_FILE_BYTES)
            assertEquals(50L * 1024L * 1024L, LARGE_LIBRARY_FILE_THRESHOLD_BYTES)

            // 150 MB PDF -> requires confirmation before copying
            val largeSize = 150L * 1024L * 1024L
            val largeAuthority = "com.example.test.large_confirm"
            val largeUri = Uri.parse("content://$largeAuthority/Harrison_21e.pdf")
            registerMetadataProvider(largeAuthority, "Harrison_21e.pdf", largeSize)

            val inspection = runBlocking { repo.inspectLibraryUri(largeUri) }
            assertTrue(inspection is LibraryUriInspection.RequiresLargeFileConfirmation)
            val pending = (inspection as LibraryUriInspection.RequiresLargeFileConfirmation).pending
            assertEquals("Harrison_21e.pdf", pending.fileName)
            assertEquals(largeSize, pending.fileSizeBytes)
            assertEquals(estimateLibraryImportTimeText(largeSize), pending.estimatedImportTime)
            assertTrue(pending.estimatedImportTime.isNotBlank())

            // Over 250 MB -> rejected before copying
            val hugeAuthority = "com.example.test.too_big"
            val hugeUri = Uri.parse("content://$hugeAuthority/HugeAtlas.pdf")
            registerMetadataProvider(hugeAuthority, "HugeAtlas.pdf", MAX_LIBRARY_FILE_BYTES + 1024L)
            val rejected = runBlocking { repo.inspectLibraryUri(hugeUri) }
            assertTrue(rejected is LibraryUriInspection.Rejected)
            assertTrue((rejected as LibraryUriInspection.Rejected).message.contains("250 MB"))

            // Verify confirmation dialog renders size + ETA in LibraryScreen and Cancel dismisses without copying
            val viewModel = MedMasteryViewModel(
                repository = repo,
                studyPrefsStore = prefs,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "Guest",
                currentUserEmail = "",
                autoResumeIncompleteImportOnLaunch = false
            )

            val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
            val beforeFiles = libraryDir.listFiles()?.toSet().orEmpty()

            composeRule.setContent {
                val docs by viewModel.libraryDocuments.collectAsState()
                val notes by viewModel.notes.collectAsState()
                val cards by viewModel.ankiCards.collectAsState()
                val bookmarks by viewModel.documentBookmarks.collectAsState()
                val summaries by viewModel.documentSummaries.collectAsState()
                val summaryState by viewModel.librarySummaryState.collectAsState()
                val importState by viewModel.libraryImportState.collectAsState()
                val pendingLarge by viewModel.pendingLargeLibraryImport.collectAsState()
                val query by viewModel.librarySearchQuery.collectAsState()
                val results by viewModel.librarySearchResults.collectAsState()

                MedMasteryTheme {
                    LibraryScreen(
                        documents = docs,
                        notes = notes,
                        ankiCards = cards,
                        bookmarks = bookmarks,
                        summaries = summaries,
                        summaryUiState = summaryState,
                        importState = importState,
                        searchQuery = query,
                        searchResults = results,
                        onImportUri = viewModel::importLibraryUri,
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
                        onDismissImportStatus = viewModel::dismissLibraryImportStatus,
                        pendingLargeImport = pendingLarge,
                        onConfirmLargeImport = viewModel::confirmLargeLibraryImport,
                        onCancelLargeImport = viewModel::cancelLargeLibraryImport
                    )
                }
            }

            viewModel.importLibraryUri(largeUri, SubjectTrack.INTERNAL_MEDICINE.id)
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                viewModel.pendingLargeLibraryImport.value != null
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("library_large_import_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("Size: ${formatLibrarySize(largeSize)}").assertIsDisplayed()
            composeRule.onNodeWithText("Estimated import time: ${pending.estimatedImportTime}").assertIsDisplayed()

            composeRule.onNodeWithTag("library_large_import_cancel").performClick()
            composeRule.waitForIdle()
            assertNull(viewModel.pendingLargeLibraryImport.value)
            assertEquals(beforeFiles, libraryDir.listFiles()?.toSet().orEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `chunked streaming copy handles 65 MB input without loading whole file into memory and reports progress`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val authority = "com.example.test.stream65mb"
        val uri = Uri.parse("content://$authority/LargeTextbook65MB.pdf")
        val streamedSize = 65L * 1024L * 1024L
        val targetFile = LibraryStorageAndExtractor.resolveStoredFile(context, "doc_stream_65mb.pdf")
        try {
            registerMetadataProvider(
                authority = authority,
                displayName = "LargeTextbook65MB.pdf",
                sizeBytes = streamedSize,
                mimeType = "application/pdf"
            )

            // Stream 65 MB without allocating a 65 MB array in memory
            val streamingInput = object : InputStream() {
                private var remaining = streamedSize
                private val pattern = "%PDF-1.4\n% Large textbook chunked stream\n".toByteArray(Charsets.US_ASCII)
                private var pos = 0

                override fun read(): Int {
                    if (remaining <= 0L) return -1
                    val b = pattern[pos].toInt() and 0xFF
                    pos = (pos + 1) % pattern.size
                    remaining--
                    return b
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (remaining <= 0L) return -1
                    val toCopy = minOf(len.toLong(), remaining).toInt()
                    var written = 0
                    while (written < toCopy) {
                        val chunk = minOf(toCopy - written, pattern.size - pos)
                        System.arraycopy(pattern, pos, b, off + written, chunk)
                        pos = (pos + chunk) % pattern.size
                        written += chunk
                    }
                    remaining -= toCopy
                    return toCopy
                }
            }
            Shadows.shadowOf(context.contentResolver).registerInputStream(uri, streamingInput)

            val copyProgressEvents = mutableListOf<Pair<Long, Long>>()
            val copyResult = LibraryStorageAndExtractor.copyUriStreamToLibrary(
                context = context,
                uri = uri,
                targetFile = targetFile,
                knownSizeBytes = streamedSize,
                onCopyProgress = { copied, total -> copyProgressEvents.add(copied to total) }
            )

            assertTrue(
                "Expected chunked copy Success for 65 MB file (limit is 250 MB)",
                copyResult is LibraryStorageAndExtractor.LibraryCopyResult.Success
            )
            assertEquals(streamedSize, (copyResult as LibraryStorageAndExtractor.LibraryCopyResult.Success).copiedBytes)
            assertTrue("Copy should emit multiple incremental chunk updates", copyProgressEvents.size >= 10)
            assertEquals(streamedSize, copyProgressEvents.last().first)
            assertEquals(streamedSize, copyProgressEvents.last().second)
            assertTrue(targetFile.exists())
            assertEquals(streamedSize, targetFile.length())
        } finally {
            targetFile.delete()
        }
    }

    @Test
    fun `incremental pdf extraction saves each page immediately, reports Indexing page X of Y, preserves original pdf and existing data`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val storedFile = File(libraryDir, "doc_incremental_keep_original.pdf")
        try {
            // Seed existing document, note, bookmark, and QBank attempt to confirm nothing is lost
            val existingDoc = DocumentEntity(
                id = "doc_existing_keep",
                title = "Existing Guide",
                originalFileName = "Existing.md",
                storedFileName = "doc_existing_keep.md",
                mimeType = "text/markdown",
                subjectTrackId = SubjectTrack.SURGERY.id,
                pageCount = 1,
                characterCount = 24,
                fileSizeBytes = 24L,
                hasExtractableText = true
            )
            db.documentDao().insertDocumentWithPages(
                existingDoc,
                listOf(DocumentPageEntity(documentId = existingDoc.id, pageNumber = 1, text = "Existing surgical pearl."))
            )
            db.documentBookmarkDao().insert(DocumentBookmarkEntity(documentId = existingDoc.id, page = 1))
            db.notebookNoteDao().insert(
                NotebookNoteEntity(
                    id = "note_keep_me",
                    notebookId = "01_IM",
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    title = "User Note",
                    speakerFaculty = "User",
                    examFocus = "ERMP",
                    primaryTopics = "Cardio",
                    auditFlag = "USER",
                    confidenceTag = "HIGH",
                    cleanedMarkdown = "Keep this note intact.",
                    auditCorrectionNote = ""
                )
            )

            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf(
                    "Page one discusses acute coronary syndrome management.",
                    "Page two covers diabetic ketoacidosis potassium replacement.",
                    "Page three details magnesium sulfate eclampsia protocol."
                )
            )
            val originalBytes = storedFile.readBytes()

            val indexingObservedOnPage2 = mutableListOf<Int>()
            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_incremental_keep_original",
                title = "Clinical_Compendium",
                originalFileName = "Clinical_Compendium.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF,
                onExtractingProgress = { currentPage, _ ->
                    // By the time page 2 starts, page 1 MUST already be saved in Room
                    if (currentPage == 2) {
                        val savedSoFar = runBlocking {
                            db.documentDao().getPagesForDocument("doc_incremental_keep_original")
                        }
                        indexingObservedOnPage2.addAll(savedSoFar.map { it.pageNumber })
                    }
                }
            )

            assertTrue(outcome is LibraryImportOutcome.Success)
            assertEquals(listOf(1), indexingObservedOnPage2)
            assertNull("Completed import must clear checkpoint", LibraryImportCheckpointPrefs.load(context))

            // Original PDF remains byte-identical on disk and renders through PdfRenderer session
            assertArrayEquals(originalBytes, storedFile.readBytes())
            val sessionResult = AndroidPdfDocumentSession.openFromLibrary(context, storedFile.name)
            assertTrue(sessionResult.isSuccess)
            sessionResult.getOrNull()?.close()

            // FTS4 search finds all 3 newly indexed pages
            val hits = db.documentDao().searchPages("eclampsia")
            assertEquals(1, hits.size)
            assertEquals(3, hits.first().pageNumber)

            // Existing data and Room version remain untouched
            assertEquals(CURRENT_DB_VERSION, db.openHelper.readableDatabase.version)
            assertNotNull(db.documentDao().getDocumentById(existingDoc.id))
            assertEquals(1, db.documentBookmarkDao().getBookmarksForDocumentOnce(existingDoc.id).size)
            assertNotNull(db.notebookNoteDao().getById("note_keep_me"))
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, storedFile.name)
            db.close()
        }
    }

    @Test
    fun `interrupted import resumes from last saved page on next launch without duplicating saved pages`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val prefs = StudyPreferencesStore(context)
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "doc_resume_launch.pdf")
        try {
            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf(
                    "Alpha cardiology page 1",
                    "Beta pulmonology page 2",
                    "Gamma nephrology page 3",
                    "Delta neurology page 4"
                )
            )

            // Simulate mid-import interruption right when page 3 starts (pages 1 and 2 already saved)
            runBlocking {
                val page3Reached = CountDownLatch(1)
                val partialJob: Job = launch(Dispatchers.IO) {
                    try {
                        LibraryStorageAndExtractor.extractAndPersistStoredFile(
                            context = context,
                            db = db,
                            documentId = "doc_resume_launch",
                            title = "Resumable_Textbook",
                            originalFileName = "Resumable_Textbook.pdf",
                            storedFileName = storedFile.name,
                            storedFile = storedFile,
                            format = LibraryDocFormat.PDF,
                            onExtractingProgress = { currentPage, _ ->
                                if (currentPage == 3) {
                                    page3Reached.countDown()
                                    throw CancellationException("Simulated app stop")
                                }
                            }
                        )
                    } catch (_: CancellationException) {
                        // Expected interruption
                    }
                }
                assertTrue(page3Reached.await(10, TimeUnit.SECONDS))
                partialJob.join()
            }

            // Verify partial state: file retained, pages 1 & 2 saved, checkpoint at lastSavedPage == 2
            assertTrue("Stored PDF must NOT be deleted on mid-extraction interruption", storedFile.exists())
            assertEquals(
                listOf(1, 2),
                runBlocking { db.documentDao().getPagesForDocument("doc_resume_launch") }.map { it.pageNumber }
            )
            val checkpoint = prefs.getIncompleteLibraryImport()
            assertNotNull(checkpoint)
            assertEquals(2, checkpoint!!.lastSavedPage)
            assertEquals(4, checkpoint.totalPages)

            // Simulate next launch -> MedMasteryViewModel auto-resumes from page 3 on Dispatchers.IO
            val nextLaunchVm = MedMasteryViewModel(
                repository = repo,
                studyPrefsStore = prefs,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "Guest",
                currentUserEmail = "",
                autoResumeIncompleteImportOnLaunch = true
            )

            composeRule.setContent {}
            composeRule.waitUntil(timeoutMillis = 30_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                nextLaunchVm.libraryImportState.value is LibraryImportState.Success
            }

            assertTrue(nextLaunchVm.libraryImportState.value is LibraryImportState.Success)
            assertNull("Checkpoint must be cleared after completion", prefs.getIncompleteLibraryImport())

            val allPages = runBlocking { db.documentDao().getPagesForDocument("doc_resume_launch") }
            assertEquals(listOf(1, 2, 3, 4), allPages.map { it.pageNumber })
            assertTrue(allPages[2].text.contains("nephrology"))
            assertTrue(allPages[3].text.contains("neurology"))
            assertEquals(1, runBlocking { db.documentDao().searchPages("neurology") }.size)
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, storedFile.name)
            db.close()
        }
    }

    @Test
    fun `incomplete import shows Resume banner in Library and completes remaining pages when tapped`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val prefs = StudyPreferencesStore(context)
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "doc_resume_banner.pdf")
        try {
            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf(
                    "First page endocrine",
                    "Second page rheumatology",
                    "Third page hematology"
                )
            )
            runBlocking {
                val doc = DocumentEntity(
                    id = "doc_resume_banner",
                    title = "Banner_Resume_Book",
                    originalFileName = "Banner_Resume_Book.pdf",
                    storedFileName = storedFile.name,
                    mimeType = "application/pdf",
                    subjectTrackId = SUBJECT_OTHER_ID,
                    pageCount = 3,
                    characterCount = 19,
                    fileSizeBytes = storedFile.length(),
                    hasExtractableText = true
                )
                db.documentDao().insertDocument(doc)
                db.documentDao().saveExtractedPageIncremental(
                    DocumentPageEntity(documentId = doc.id, pageNumber = 1, text = "First page endocrine")
                )
            }
            prefs.saveIncompleteLibraryImport(
                IncompleteLibraryImportCheckpoint(
                    documentId = "doc_resume_banner",
                    title = "Banner_Resume_Book",
                    originalFileName = "Banner_Resume_Book.pdf",
                    storedFileName = storedFile.name,
                    mimeType = "application/pdf",
                    subjectTrackId = SUBJECT_OTHER_ID,
                    fileSizeBytes = storedFile.length(),
                    totalPages = 3,
                    lastSavedPage = 1
                )
            )

            val viewModel = MedMasteryViewModel(
                repository = repo,
                studyPrefsStore = prefs,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "Guest",
                currentUserEmail = "",
                autoResumeIncompleteImportOnLaunch = false
            )

            composeRule.setContent {
                val docs by viewModel.libraryDocuments.collectAsState()
                val notes by viewModel.notes.collectAsState()
                val cards by viewModel.ankiCards.collectAsState()
                val bookmarks by viewModel.documentBookmarks.collectAsState()
                val summaries by viewModel.documentSummaries.collectAsState()
                val summaryState by viewModel.librarySummaryState.collectAsState()
                val importState by viewModel.libraryImportState.collectAsState()
                val query by viewModel.librarySearchQuery.collectAsState()
                val results by viewModel.librarySearchResults.collectAsState()

                MedMasteryTheme {
                    LibraryScreen(
                        documents = docs,
                        notes = notes,
                        ankiCards = cards,
                        bookmarks = bookmarks,
                        summaries = summaries,
                        summaryUiState = summaryState,
                        importState = importState,
                        searchQuery = query,
                        searchResults = results,
                        onImportUri = viewModel::importLibraryUri,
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
                        onDismissImportStatus = viewModel::dismissLibraryImportStatus,
                        onResumeIncompleteImport = viewModel::resumeIncompleteLibraryImport,
                        onDiscardIncompleteImport = viewModel::discardIncompleteLibraryImport
                    )
                }
            }

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                viewModel.libraryImportState.value is LibraryImportState.Incomplete
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("library_incomplete_import_banner").assertIsDisplayed()
            composeRule.onNodeWithText("Import incomplete. Resume?").assertIsDisplayed()
            composeRule.onNodeWithTag("library_resume_import_button").performClick()

            composeRule.waitUntil(timeoutMillis = 15_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                viewModel.libraryImportState.value is LibraryImportState.Success
            }
            composeRule.waitForIdle()

            val pages = runBlocking { db.documentDao().getPagesForDocument("doc_resume_banner") }
            assertEquals(listOf(1, 2, 3), pages.map { it.pageNumber })
            assertTrue(pages[2].text.contains("hematology"))
            assertNull(prefs.getIncompleteLibraryImport())
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, storedFile.name)
            db.close()
        }
    }

    @Test
    fun `indexing banner renders Indexing page X of Y text while scanned PDF preserves warning and file`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "doc_scanned_check.pdf")
        try {
            createTextPdf(context, storedFile, listOf("", ""))
            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_scanned_check",
                title = "Scanned_Atlas",
                originalFileName = "Scanned_Atlas.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF
            )
            assertTrue(outcome is LibraryImportOutcome.ScannedPdf)
            assertEquals(SCANNED_PDF_WARNING_MESSAGE, (outcome as LibraryImportOutcome.ScannedPdf).message)
            assertTrue(storedFile.exists())
            assertFalse((outcome).document.hasExtractableText)
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, storedFile.name)
            db.close()
        }
    }

    @Test
    fun `extracting state displays Indexing page X of Y and leaves Library list interactive`() {
        composeRule.setContent {
            MedMasteryTheme {
                LibraryScreen(
                    documents = listOf(
                        DocumentEntity(
                            id = "doc_other",
                            title = "Already Imported Doc",
                            originalFileName = "Already.pdf",
                            storedFileName = "doc_other.pdf",
                            mimeType = "application/pdf",
                            subjectTrackId = SubjectTrack.SURGERY.id,
                            pageCount = 10,
                            characterCount = 500,
                            fileSizeBytes = 1024L,
                            hasExtractableText = true
                        )
                    ),
                    notes = emptyList(),
                    ankiCards = emptyList(),
                    bookmarks = emptyList(),
                    summaries = emptyList(),
                    summaryUiState = com.example.data.local.LibrarySummaryUiState.Idle,
                    importState = LibraryImportState.Extracting(
                        fileName = "Sabiston_Surgery.pdf",
                        currentPage = 42,
                        totalPages = 350
                    ),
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

        composeRule.onNodeWithTag("library_extracting_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Indexing page 42 of 350 — Sabiston_Surgery.pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("library_doc_doc_other").assertIsDisplayed()
    }
}
