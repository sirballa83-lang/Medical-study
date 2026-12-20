package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DocumentBookmarkEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.HybridPdfPageSession
import com.example.data.local.IncompletePdfConversionPrefs
import com.example.data.local.LibraryImportCheckpointPrefs
import com.example.data.local.LibraryImportOutcome
import com.example.data.local.LibraryStorageAndExtractor
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.PdfDocumentSession
import com.example.data.local.PdfPageImageStore
import com.example.data.local.PdfPagesConversionOutcome
import com.example.data.local.StudyPreferencesStore
import com.example.data.model.LibraryDocFormat
import com.example.data.model.LibraryImportState
import com.example.data.model.PdfConversionQuality
import com.example.data.model.PdfConversionResultSummary
import com.example.data.model.PdfImportStorageMode
import com.example.data.model.SCANNED_PDF_WARNING_MESSAGE
import com.example.data.model.SubjectTrack
import com.example.data.model.estimateConvertedPagesSizeText
import com.example.data.model.formatLibrarySize
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.MedMasteryTheme
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3OPdfCompressedPagesTest {

    private companion object {
        const val CURRENT_DB_VERSION = 11
    }

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun cleanupStorage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LibraryImportCheckpointPrefs.clear(context)
        IncompletePdfConversionPrefs.clear(context)
        LibraryStorageAndExtractor.getLibraryDir(context).deleteRecursively()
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

    private class TrackingPdfSession(
        override val pageCount: Int,
        private val failOnPage: Int? = null,
        private val renderRichPattern: Boolean = false
    ) : PdfDocumentSession {
        val createdBitmaps = mutableListOf<Bitmap>()
        val renderedPages = mutableListOf<Int>()
        val requestedWidths = mutableListOf<Int>()
        var maxSimultaneousLiveBitmaps = 0
            private set

        override suspend fun renderPage(pageNumber1Based: Int, targetWidthPx: Int): Bitmap {
            if (failOnPage != null && pageNumber1Based == failOnPage) {
                throw IOException("Simulated conversion failure on page $pageNumber1Based")
            }
            // Before creating the new page bitmap, record live unrecycled count from prior pages
            val livePrior = createdBitmaps.count { !it.isRecycled }
            maxSimultaneousLiveBitmaps = maxOf(maxSimultaneousLiveBitmaps, livePrior + 1)

            renderedPages.add(pageNumber1Based)
            requestedWidths.add(targetWidthPx)
            val width = targetWidthPx.coerceIn(320, 2000)
            val height = (width * 1.4f).toInt()
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            val paint = Paint().apply {
                color = Color.BLACK
                strokeWidth = 3f
                textSize = 28f
            }
            if (renderRichPattern) {
                // High-entropy lines/grid so WebP image can exceed a tiny synthetic PDF
                for (y in 20 until height step 16) {
                    canvas.drawLine(12f, y.toFloat(), (width - 12).toFloat(), (y + 5).toFloat(), paint)
                }
                for (x in 20 until width step 24) {
                    canvas.drawLine(x.toFloat(), 12f, (x + 4).toFloat(), (height - 12).toFloat(), paint)
                }
            }
            canvas.drawText("Page $pageNumber1Based", 40f, 80f, paint)
            createdBitmaps.add(bmp)
            return bmp
        }

        override fun close() {}
    }

    @Test
    fun `importing PDF displays Keep original PDF default, Store compressed pages, quality options, original size and estimated size`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val prefs = StudyPreferencesStore(context)
        try {
            val pdfSize = 12L * 1024L * 1024L
            val authority = "com.example.test.pdf_choice"
            val pdfUri = Uri.parse("content://$authority/Ethiopian_STG_2021.pdf")
            registerMetadataProvider(authority, "Ethiopian_STG_2021.pdf", pdfSize)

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
                val pendingPdf by viewModel.pendingPdfImportOptions.collectAsState()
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
                        pendingPdfImport = pendingPdf,
                        onSelectPdfStorageMode = viewModel::selectPdfImportStorageMode,
                        onSelectPdfQuality = viewModel::selectPdfImportQuality,
                        onConfirmPdfImport = viewModel::confirmPdfImportOptions,
                        onCancelPdfImport = viewModel::cancelPdfImportOptions
                    )
                }
            }

            viewModel.importLibraryUri(pdfUri, SubjectTrack.INTERNAL_MEDICINE.id)
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                viewModel.pendingPdfImportOptions.value != null
            }
            composeRule.waitForIdle()

            // Default is Keep original PDF; original size is displayed
            assertEquals(PdfImportStorageMode.KEEP_ORIGINAL, viewModel.pendingPdfImportOptions.value?.storageMode)
            composeRule.onNodeWithTag("library_pdf_import_options_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("Keep original PDF").assertIsDisplayed()
            composeRule.onNodeWithText("Store compressed pages").assertIsDisplayed()
            composeRule.onNodeWithText("Original file size: ${formatLibrarySize(pdfSize)}").assertIsDisplayed()

            // Selecting Store compressed pages reveals Standard/High dpi options and estimated converted size
            composeRule.onNodeWithTag("library_pdf_mode_store_compressed").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Standard (about 130 dpi)").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("High (about 180 dpi)").performScrollTo().assertIsDisplayed()
            val expectedStdEst = "Estimated size after conversion: ${estimateConvertedPagesSizeText(pdfSize, PdfConversionQuality.STANDARD)}"
            composeRule.onNodeWithText(expectedStdEst).performScrollTo().assertIsDisplayed()

            // Switch to High dpi updates estimated size
            composeRule.onNodeWithTag("library_pdf_quality_high").performScrollTo().performClick()
            composeRule.waitForIdle()
            assertEquals(PdfConversionQuality.HIGH, viewModel.pendingPdfImportOptions.value?.quality)
            val expectedHighEst = "Estimated size after conversion: ${estimateConvertedPagesSizeText(pdfSize, PdfConversionQuality.HIGH)}"
            composeRule.onNodeWithText(expectedHighEst).performScrollTo().assertIsDisplayed()

            composeRule.onNodeWithTag("library_pdf_import_cancel").performClick()
            composeRule.waitForIdle()
            assertNull(viewModel.pendingPdfImportOptions.value)
        } finally {
            db.close()
        }
    }

    @Test
    @Config(sdk = [34])
    fun `API 30+ selects WEBP_LOSSY and conversion saves WebP pages one bitmap at a time while preserving text and Room v6`() = runBlocking {
        assertTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        assertEquals(Bitmap.CompressFormat.WEBP_LOSSY, PdfPageImageStore.webpCompressFormat())

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val storedFile = File(libraryDir, "doc_convert_3pages.pdf")
        try {
            // Seed existing data to verify nothing is modified or removed
            val existingDoc = DocumentEntity(
                id = "doc_keep_existing",
                title = "Existing Pocket Guide",
                originalFileName = "Existing.md",
                storedFileName = "doc_keep_existing.md",
                mimeType = "text/markdown",
                subjectTrackId = SubjectTrack.SURGERY.id,
                pageCount = 1,
                characterCount = 20,
                fileSizeBytes = 20L,
                hasExtractableText = true
            )
            db.documentDao().insertDocumentWithPages(
                existingDoc,
                listOf(DocumentPageEntity(documentId = existingDoc.id, pageNumber = 1, text = "Existing note"))
            )
            db.documentBookmarkDao().insert(DocumentBookmarkEntity(documentId = existingDoc.id, page = 1))
            db.notebookNoteDao().insert(
                NotebookNoteEntity(
                    id = "note_stay_safe",
                    notebookId = "01_IM",
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    title = "Existing Clinical Note",
                    speakerFaculty = "Resident",
                    examFocus = "Step 3",
                    primaryTopics = "Renal",
                    auditFlag = "USER",
                    confidenceTag = "HIGH",
                    cleanedMarkdown = "Preserve user notes",
                    auditCorrectionNote = ""
                )
            )

            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf(
                    "Page one hyperkalemia calcium gluconate.",
                    "Page two septic shock norepinephrine.",
                    "Page three hypertensive emergency nicardipine."
                )
            )
            val trackingSession = TrackingPdfSession(pageCount = 3)
            val conversionSteps = mutableListOf<Pair<Int, Int>>()

            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_convert_3pages",
                title = "ICU_Protocol",
                originalFileName = "ICU_Protocol.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF,
                storageMode = PdfImportStorageMode.STORE_COMPRESSED_PAGES,
                quality = PdfConversionQuality.STANDARD,
                onConvertingProgress = { page, total -> conversionSteps.add(page to total) },
                pdfSessionFactory = { _, _ -> Result.success(trackingSession) }
            )

            assertTrue(outcome is LibraryImportOutcome.Success)
            val success = outcome as LibraryImportOutcome.Success
            assertNotNull(success.conversionSummary)
            assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), conversionSteps)

            // Verify single-bitmap lifecycle: at most 1 live bitmap at any time and all recycled after saving
            assertEquals(1, trackingSession.maxSimultaneousLiveBitmaps)
            assertTrue(trackingSession.createdBitmaps.all { it.isRecycled })

            // Verify WebP files stored under filesDir/library/<documentId>/pages/page_001.webp..003.webp
            val pagesDir = PdfPageImageStore.getPagesDir(context, "doc_convert_3pages")
            assertTrue(pagesDir.exists())
            assertFalse(PdfPageImageStore.getConvertingMarkerFile(context, "doc_convert_3pages").exists())
            for (p in 1..3) {
                val f = PdfPageImageStore.getPageImageFile(context, "doc_convert_3pages", p)
                assertTrue("Expected $f to exist", f.exists() && f.length() > 0L)
            }

            // Original PDF is kept by default
            assertTrue(storedFile.exists())
            assertTrue(success.conversionSummary!!.originalPdfExists)

            // Text extraction & FTS4 search still work
            val searchHits = db.documentDao().searchPages("norepinephrine")
            assertEquals(1, searchHits.size)
            assertEquals(2, searchHits.first().pageNumber)

            // Room stays at current version and existing data stays intact
            assertEquals(CURRENT_DB_VERSION, db.openHelper.readableDatabase.version)
            assertNotNull(db.documentDao().getDocumentById(existingDoc.id))
            assertEquals(1, db.documentBookmarkDao().getBookmarksForDocumentOnce(existingDoc.id).size)
            assertNotNull(db.notebookNoteDao().getById("note_stay_safe"))
        } finally {
            PdfPageImageStore.deleteDocumentFolder(context, "doc_convert_3pages")
            LibraryStorageAndExtractor.deleteStoredFile(context, storedFile.name)
            db.close()
        }
    }

    @Test
    @Config(sdk = [29])
    @Suppress("DEPRECATION")
    fun `Android 10 (API 29) uses legacy Bitmap CompressFormat WEBP`() {
        assertEquals(Bitmap.CompressFormat.WEBP, PdfPageImageStore.webpCompressFormat())
    }

    @Test
    fun `HybridPdfPageSession reads stored WebP pages, falls back to PDF when missing, and still renders after original PDF is deleted`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val docId = "doc_hybrid_reader"
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "$docId.pdf")
        try {
            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf("Page 1 sepsis bundle", "Page 2 lactate clearance")
            )
            val doc = DocumentEntity(
                id = docId,
                title = "Sepsis_Handbook",
                originalFileName = "Sepsis_Handbook.pdf",
                storedFileName = storedFile.name,
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 2,
                characterCount = 43,
                fileSizeBytes = storedFile.length(),
                hasExtractableText = true
            )
            runBlocking {
                db.documentDao().insertDocumentWithPages(
                    doc,
                    listOf(
                        DocumentPageEntity(documentId = docId, pageNumber = 1, text = "Page 1 sepsis bundle"),
                        DocumentPageEntity(documentId = docId, pageNumber = 2, text = "Page 2 lactate clearance")
                    )
                )
            }

            // Convert 2 pages to WebP
            val pdfFallback = TrackingPdfSession(pageCount = 2)
            val conv = runBlocking {
                PdfPageImageStore.convertPdfToWebpPages(
                    context = context,
                    documentId = docId,
                    storedFileName = storedFile.name,
                    expectedPageCount = 2,
                    quality = PdfConversionQuality.STANDARD,
                    sessionFactory = { _, _ -> Result.success(pdfFallback) }
                )
            }
            assertTrue(conv is PdfPagesConversionOutcome.Success)

            // Delete page_002.webp to verify per-page fallback to original PDF
            assertTrue(PdfPageImageStore.getPageImageFile(context, docId, 2).delete())

            val fallbackProbe = TrackingPdfSession(pageCount = 2)
            val hybridWithFallback = HybridPdfPageSession.open(
                context = context,
                document = doc,
                pdfSessionFactory = { _, _ -> Result.success(fallbackProbe) }
            ).getOrThrow()

            val p1Bmp = runBlocking { hybridWithFallback.renderPage(1, 720) }
            val p2Bmp = runBlocking { hybridWithFallback.renderPage(2, 720) }
            assertFalse(p1Bmp.isRecycled)
            assertFalse(p2Bmp.isRecycled)
            // Page 1 served from WebP (not fallback PDF), Page 2 fell back to fallback PDF
            assertEquals(listOf(2), fallbackProbe.renderedPages)
            p1Bmp.recycle()
            p2Bmp.recycle()
            hybridWithFallback.close()

            // Now regenerate full WebP pages and delete original PDF
            runBlocking {
                PdfPageImageStore.convertPdfToWebpPages(
                    context = context,
                    documentId = docId,
                    storedFileName = storedFile.name,
                    expectedPageCount = 2,
                    quality = PdfConversionQuality.STANDARD,
                    sessionFactory = { _, _ -> Result.success(TrackingPdfSession(pageCount = 2)) }
                )
                val statusAfterDelete = repo.deleteOriginalPdfForDocument(doc)
                assertNotNull(statusAfterDelete)
                assertFalse(statusAfterDelete!!.hasOriginalPdf)
                assertTrue(statusAfterDelete.hasStoredPages)
            }
            assertFalse("Original PDF must be deleted", storedFile.exists())

            // Search and Copy text source still exist in document_pages
            assertEquals(1, runBlocking { db.documentDao().searchPages("lactate") }.size)

            // ReaderScreen opens stored WebP pages smoothly with missing original PDF
            val updatedDoc = runBlocking { db.documentDao().getDocumentById(docId) }!!
            val pages = runBlocking { db.documentDao().getPagesForDocument(docId) }
            composeRule.setContent {
                MedMasteryTheme {
                    ReaderScreen(
                        document = updatedDoc,
                        pages = pages,
                        bookmarks = emptyList(),
                        documentNotes = emptyList(),
                        documentsById = mapOf(updatedDoc.id to updatedDoc),
                        initialPageOverride = 1,
                        onBack = {},
                        onUpdateLastPageRead = { _, _ -> },
                        onToggleBookmark = { _, _ -> },
                        onSaveNote = { _, _, _, _ -> },
                        onUpdateNote = { _, _, _ -> },
                        onDeleteNote = {},
                        onCreateAnkiCard = { _, _, _, _, _ -> },
                        onOpenAsk = { _, _ -> }
                    )
                }
            }

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                runCatching {
                    composeRule.onNodeWithTag("reader_pdf_page_image_1").assertExists()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithTag("reader_pdf_page_image_1").assertIsDisplayed()
            // Wait for coroutine cleanup before closing db
            composeRule.waitForIdle()
        } finally {
            PdfPageImageStore.deleteDocumentFolder(context, docId)
            storedFile.delete()
            db.close()
        }
    }

    @Test
    fun `larger-than-original warning and Delete original PDF confirmation flow behave safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val prefs = StudyPreferencesStore(context)
        val docId = "doc_large_webp_warn"
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "$docId.pdf")
        try {
            // Create a tiny PDF (~1 KB) so rich rendered WebP pages will be larger than original PDF
            createTextPdf(context, storedFile, listOf("Tiny vector page"))
            val doc = DocumentEntity(
                id = docId,
                title = "Tiny_Vector_Guide",
                originalFileName = "Tiny_Vector_Guide.pdf",
                storedFileName = storedFile.name,
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 1,
                characterCount = 16,
                fileSizeBytes = storedFile.length(),
                hasExtractableText = true
            )
            runBlocking {
                db.documentDao().insertDocumentWithPages(
                    doc,
                    listOf(DocumentPageEntity(documentId = docId, pageNumber = 1, text = "Tiny vector page"))
                )
            }
            val conv = runBlocking {
                PdfPageImageStore.convertPdfToWebpPages(
                    context = context,
                    documentId = docId,
                    storedFileName = storedFile.name,
                    expectedPageCount = 1,
                    quality = PdfConversionQuality.HIGH,
                    sessionFactory = { _, _ -> Result.success(TrackingPdfSession(pageCount = 1, renderRichPattern = true)) }
                )
            } as PdfPagesConversionOutcome.Success
            assertTrue(
                "Expected rich pattern WebP (${conv.storedPagesBytes}) > tiny PDF (${conv.originalPdfBytes})",
                conv.storedPagesBytes > conv.originalPdfBytes
            )

            val summary = PdfConversionResultSummary(
                documentId = docId,
                documentTitle = doc.title,
                storedPagesBytes = conv.storedPagesBytes,
                originalPdfBytes = conv.originalPdfBytes,
                originalPdfExists = true
            )
            var deletedOriginalTriggered = false
            var currentImportState: LibraryImportState = LibraryImportState.Success(
                message = "Imported \"${doc.title}\" (1 pages).",
                conversionSummary = summary
            )

            composeRule.setContent {
                MedMasteryTheme {
                    LibraryScreen(
                        documents = listOf(doc),
                        notes = emptyList(),
                        ankiCards = emptyList(),
                        bookmarks = emptyList(),
                        summaries = emptyList(),
                        summaryUiState = com.example.data.local.LibrarySummaryUiState.Idle,
                        importState = currentImportState,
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
                        onDismissImportStatus = {},
                        onDeleteOriginalPdf = { target ->
                            deletedOriginalTriggered = true
                            runBlocking { repo.deleteOriginalPdfForDocument(target) }
                        }
                    )
                }
            }

            composeRule.onNodeWithTag("library_conversion_larger_warning").assertIsDisplayed()
            composeRule.onNodeWithText("Stored pages are larger than the original PDF. Keeping the original is recommended.").assertIsDisplayed()
            composeRule.onNodeWithTag("library_conversion_sizes_label").assertIsDisplayed()

            // Tap Delete original PDF to save space -> confirmation dialog appears, original NOT deleted yet
            composeRule.onNodeWithTag("library_banner_delete_original_pdf_button").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("library_delete_original_pdf_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("Page view will then use the stored images only. Copy text and search still work.").assertIsDisplayed()
            assertTrue(storedFile.exists())
            assertFalse(deletedOriginalTriggered)

            // Cancel first -> original still exists
            composeRule.onNodeWithTag("library_cancel_delete_original_pdf_button").performClick()
            composeRule.waitForIdle()
            assertTrue(storedFile.exists())

            // Re-open and Confirm -> original PDF deleted, WebP pages retained, fileSizeBytes updated
            composeRule.onNodeWithTag("library_banner_delete_original_pdf_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("library_confirm_delete_original_pdf_button").performClick()
            composeRule.waitForIdle()

            assertTrue(deletedOriginalTriggered)
            assertFalse(storedFile.exists())
            assertTrue(PdfPageImageStore.hasCompletedStoredPages(context, docId))
            val dbDoc = runBlocking { db.documentDao().getDocumentById(docId) }
            assertEquals(conv.storedPagesBytes, dbDoc?.fileSizeBytes)
        } finally {
            PdfPageImageStore.deleteDocumentFolder(context, docId)
            storedFile.delete()
            db.close()
        }
    }

    @Test
    fun `deleting document deletes pages folder, original PDF, extracted text and search index`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val docId = "doc_delete_all_artifacts"
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "$docId.pdf")
        try {
            createTextPdf(context, storedFile, listOf("Page 1 deletion test text"))
            val doc = DocumentEntity(
                id = docId,
                title = "Delete_Target",
                originalFileName = "Delete_Target.pdf",
                storedFileName = storedFile.name,
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 1,
                characterCount = 25,
                fileSizeBytes = storedFile.length(),
                hasExtractableText = true
            )
            db.documentDao().insertDocumentWithPages(
                doc,
                listOf(DocumentPageEntity(documentId = docId, pageNumber = 1, text = "Page 1 deletion test text"))
            )
            PdfPageImageStore.convertPdfToWebpPages(
                context = context,
                documentId = docId,
                storedFileName = storedFile.name,
                expectedPageCount = 1,
                quality = PdfConversionQuality.STANDARD,
                sessionFactory = { _, _ -> Result.success(TrackingPdfSession(pageCount = 1)) }
            )
            assertTrue(PdfPageImageStore.getDocumentDir(context, docId).exists())
            assertTrue(storedFile.exists())

            repo.deleteLibraryDocument(doc, deleteNotesAndCards = false)

            assertFalse(PdfPageImageStore.getDocumentDir(context, docId).exists())
            assertFalse(storedFile.exists())
            assertNull(db.documentDao().getDocumentById(docId))
            assertTrue(db.documentDao().getPagesForDocument(docId).isEmpty())
            assertTrue(db.documentDao().searchPages("deletion").isEmpty())
        } finally {
            PdfPageImageStore.deleteDocumentFolder(context, docId)
            storedFile.delete()
            db.close()
        }
    }

    @Test
    fun `interrupted conversion cleans up partial pages folder and half-converted document and reports error`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val repo = MedRepository(db, context)
        val prefs = StudyPreferencesStore(context)
        val docId = "doc_interrupted_conv"
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "$docId.pdf")
        try {
            createTextPdf(
                context = context,
                outFile = storedFile,
                pageTexts = listOf("Page 1 ok", "Page 2 fails", "Page 3 unreached")
            )

            // 1) In-session mid-conversion failure on page 2
            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = docId,
                title = "Broken_Conversion",
                originalFileName = "Broken_Conversion.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF,
                storageMode = PdfImportStorageMode.STORE_COMPRESSED_PAGES,
                quality = PdfConversionQuality.STANDARD,
                pdfSessionFactory = { _, _ -> Result.success(TrackingPdfSession(pageCount = 3, failOnPage = 2)) }
            )

            assertTrue(outcome is LibraryImportOutcome.Error)
            assertEquals(
                "Conversion did not finish. Import the file again.",
                (outcome as LibraryImportOutcome.Error).message
            )
            assertFalse(PdfPageImageStore.getPagesDir(context, docId).exists())
            assertFalse(storedFile.exists())
            assertNull(db.documentDao().getDocumentById(docId))
            assertTrue(db.documentDao().getPagesForDocument(docId).isEmpty())
            assertNull(IncompletePdfConversionPrefs.load(context))

            // 2) Process-kill simulation: leave marker + partial pages/ + half-converted doc on launch
            val killDocId = "doc_killed_mid_conv"
            val killStoredFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "$killDocId.pdf")
            createTextPdf(context, killStoredFile, listOf("Half converted"))
            val killPagesDir = PdfPageImageStore.getPagesDir(context, killDocId).apply { mkdirs() }
            File(killPagesDir, PdfPageImageStore.CONVERTING_MARKER_NAME).writeText("converting")
            File(killPagesDir, "page_001.webp").writeBytes(byteArrayOf(1, 2, 3, 4))
            db.documentDao().insertDocumentWithPages(
                DocumentEntity(
                    id = killDocId,
                    title = "Killed_Conv",
                    originalFileName = "Killed_Conv.pdf",
                    storedFileName = killStoredFile.name,
                    mimeType = "application/pdf",
                    subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                    pageCount = 2,
                    characterCount = 14,
                    fileSizeBytes = killStoredFile.length(),
                    hasExtractableText = true
                ),
                listOf(DocumentPageEntity(documentId = killDocId, pageNumber = 1, text = "Half converted"))
            )
            IncompletePdfConversionPrefs.save(context, killDocId, killStoredFile.name, synchronous = true)

            val launchVm = MedMasteryViewModel(
                repository = repo,
                studyPrefsStore = prefs,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "Guest",
                currentUserEmail = "",
                autoResumeIncompleteImportOnLaunch = false
            )

            composeRule.setContent {}
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                launchVm.libraryImportState.value is LibraryImportState.Error
            }

            val errState = launchVm.libraryImportState.value as LibraryImportState.Error
            assertEquals("Conversion did not finish. Import the file again.", errState.message)
            assertFalse(PdfPageImageStore.getDocumentDir(context, killDocId).exists())
            assertFalse(killStoredFile.exists())
            assertNull(db.documentDao().getDocumentById(killDocId))
            assertNull(IncompletePdfConversionPrefs.load(context))
        } finally {
            PdfPageImageStore.deleteDocumentFolder(context, docId)
            storedFile.delete()
            db.close()
        }
    }

    @Test
    fun `scanned PDF with Store compressed pages preserves scanned warning and allows reading stored WebP pages`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val docId = "doc_scanned_webp"
        val storedFile = File(LibraryStorageAndExtractor.getLibraryDir(context), "$docId.pdf")
        try {
            createTextPdf(context, storedFile, listOf("", ""))
            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = docId,
                title = "Scanned_Atlas_WebP",
                originalFileName = "Scanned_Atlas_WebP.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF,
                storageMode = PdfImportStorageMode.STORE_COMPRESSED_PAGES,
                quality = PdfConversionQuality.STANDARD,
                pdfSessionFactory = { _, _ -> Result.success(TrackingPdfSession(pageCount = 2)) }
            )

            assertTrue(outcome is LibraryImportOutcome.ScannedPdf)
            val scanned = outcome as LibraryImportOutcome.ScannedPdf
            assertEquals(SCANNED_PDF_WARNING_MESSAGE, scanned.message)
            assertFalse(scanned.document.hasExtractableText)
            assertNotNull(scanned.conversionSummary)
            assertTrue(PdfPageImageStore.hasCompletedStoredPages(context, docId))
        } finally {
            PdfPageImageStore.deleteDocumentFolder(context, docId)
            storedFile.delete()
            db.close()
        }
    }
}
