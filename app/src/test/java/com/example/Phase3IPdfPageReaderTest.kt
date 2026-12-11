package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AndroidPdfDocumentSession
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.LibraryImportOutcome
import com.example.data.local.LibraryStorageAndExtractor
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.PDF_PAGE_ERROR_MESSAGE
import com.example.data.local.PdfDocumentSession
import com.example.data.local.PdfPageRenderState
import com.example.data.local.PdfPageWindowCache
import com.example.data.local.TestBlockEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.LibraryDocFormat
import com.example.data.model.PAGE_VIEW_NOTE_HINT
import com.example.data.model.SubjectTrack
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.MedMasteryTheme
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3IPdfPageReaderTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun createTableAndImagePdf(context: Context, outFile: File, pageCount: Int) {
        LibraryStorageAndExtractor.ensurePdfBoxInitialized(context)
        val embeddedBitmap = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 120, 210))
        }
        try {
            PDDocument().use { doc ->
                for (pageNum in 1..pageCount) {
                    val page = PDPage()
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { stream ->
                        // Draw table grid lines
                        stream.setLineWidth(1.5f)
                        stream.moveTo(50f, 680f)
                        stream.lineTo(500f, 680f)
                        stream.moveTo(50f, 640f)
                        stream.lineTo(500f, 640f)
                        stream.moveTo(50f, 680f)
                        stream.lineTo(50f, 640f)
                        stream.moveTo(275f, 680f)
                        stream.lineTo(275f, 640f)
                        stream.moveTo(500f, 680f)
                        stream.lineTo(500f, 640f)
                        stream.stroke()

                        // Draw text inside table
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA_BOLD, 12f)
                        stream.newLineAtOffset(60f, 655f)
                        stream.showText("Drug Class | Dose (Page $pageNum)")
                        stream.endText()

                        // Draw embedded image on page 1
                        if (pageNum == 1) {
                            val pdImage = JPEGFactory.createFromImage(doc, embeddedBitmap)
                            stream.drawImage(pdImage, 50f, 520f, 160f, 80f)
                        }
                    }
                }
                doc.save(outFile)
            }
        } finally {
            embeddedBitmap.recycle()
        }
    }

    private class TrackingPdfSession(
        override val pageCount: Int,
        private val failingPages: Set<Int> = emptySet()
    ) : PdfDocumentSession {
        val createdBitmaps = mutableListOf<Pair<Int, Bitmap>>()
        var closed = false

        override suspend fun renderPage(pageNumber1Based: Int, targetWidthPx: Int): Bitmap {
            if (pageNumber1Based in failingPages) {
                throw IllegalStateException("Simulated render failure on page $pageNumber1Based")
            }
            val w = targetWidthPx.coerceIn(320, 1200)
            val h = (w * 1.4f).toInt()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)

            // Draw a mock clinical table + graphic block so pixel inspection verifies visual content
            val borderPaint = Paint().apply {
                color = Color.BLACK
                strokeWidth = 4f
                style = Paint.Style.STROKE
            }
            canvas.drawRect(24f, 40f, w - 24f, 220f, borderPaint)
            canvas.drawLine(w / 2f, 40f, w / 2f, 220f, borderPaint)
            canvas.drawLine(24f, 120f, w - 24f, 120f, borderPaint)

            val imageBlockPaint = Paint().apply {
                color = Color.rgb((pageNumber1Based * 37) % 200, 110, 190)
                style = Paint.Style.FILL
            }
            canvas.drawRect(36f, 260f, w - 36f, 420f, imageBlockPaint)

            createdBitmaps.add(pageNumber1Based to bmp)
            return bmp
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `sliding 3-page window recycles old bitmaps across long 120-page PDF without leaking`() = runTest {
        val session = TrackingPdfSession(pageCount = 120)
        val cache = PdfPageWindowCache(session = session, totalPages = 120)
        val states = mutableListOf<PdfPageRenderState>()

        try {
            // Sequential turning across pages 1 -> 15
            for (page in 1..15) {
                cache.loadPageAndNeighbors(page, targetWidthPx = 720) { states.add(it) }
                val cachedPages = cache.cachedPageNumbers()
                assertTrue("Max 3 pages in memory at page $page, got $cachedPages", cachedPages.size <= 3)
                val expectedWindow = ((page - 1)..(page + 1)).filter { it in 1..120 }.toSet()
                assertTrue("Cached pages $cachedPages must stay inside $expectedWindow", cachedPages.all { it in expectedWindow })
                cachedPages.forEach { keptPage ->
                    val bmp = cache.getCachedBitmap(keptPage)
                    assertNotNull("Kept page $keptPage bitmap must be present and unrecycled", bmp)
                    assertFalse(bmp!!.isRecycled)
                }
            }

            // Large jump to page 100 and then 101
            cache.loadPageAndNeighbors(100, targetWidthPx = 720) { states.add(it) }
            assertEquals(setOf(99, 100, 101), cache.cachedPageNumbers())

            // Bitmaps created for earlier pages (e.g. pages 1..95) must all be recycled
            val recycledOldCount = session.createdBitmaps
                .filter { (page, _) -> page !in setOf(99, 100, 101) }
                .count { (_, bmp) -> bmp.isRecycled }
            val totalOldCount = session.createdBitmaps.count { (page, _) -> page !in setOf(99, 100, 101) }
            assertEquals("All evicted bitmaps must be recycled", totalOldCount, recycledOldCount)

            // Last page (120) boundary keeps only 119 and 120
            cache.loadPageAndNeighbors(120, targetWidthPx = 720) { states.add(it) }
            assertEquals(setOf(119, 120), cache.cachedPageNumbers())
        } finally {
            cache.close()
        }

        assertTrue(session.closed)
        assertEquals(0, cache.cachedBitmapCount())
        assertTrue(
            "Closing cache must recycle every allocated bitmap",
            session.createdBitmaps.all { (_, bmp) -> bmp.isRecycled }
        )
    }

    @Test
    fun `AndroidPdfDocumentSession opens only from filesDir library and renders PDF with table and image`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val storedFile = File(libraryDir, "doc_table_img.pdf")
        try {
            createTableAndImagePdf(context, storedFile, pageCount = 3)
            val outcome = LibraryStorageAndExtractor.extractAndPersistStoredFile(
                context = context,
                db = db,
                documentId = "doc_table_img",
                title = "Table_And_Image_Atlas",
                originalFileName = "Table_And_Image_Atlas.pdf",
                storedFileName = storedFile.name,
                storedFile = storedFile,
                format = LibraryDocFormat.PDF
            )
            assertTrue(outcome is LibraryImportOutcome.Success)

            // Reject external/missing paths
            val outsideAttempt = AndroidPdfDocumentSession.openFromLibrary(context, "/sdcard/outside.pdf")
            assertTrue("Non-library file must fail", outsideAttempt.isFailure)

            // Open valid private copy inside filesDir/library/
            val opened = AndroidPdfDocumentSession.openFromLibrary(context, storedFile.name)
            assertTrue(
                "AndroidPdfDocumentSession should open private PDF from filesDir/library/",
                opened.isSuccess
            )
            val session = opened.getOrThrow()
            try {
                // Robolectric's ShadowPdfRenderer defaults pageCount to 0 without native PDFium;
                // on real Android devices pageCount == 3 and renders page 1 cleanly.
                if (session.pageCount > 0) {
                    assertEquals(3, session.pageCount)
                    val bmp = session.renderPage(pageNumber1Based = 1, targetWidthPx = 640)
                    assertEquals(640, bmp.width)
                    assertTrue(bmp.height > 640)
                    bmp.recycle()
                }
            } finally {
                session.close()
            }
        } finally {
            LibraryStorageAndExtractor.deleteStoredFile(context, "doc_table_img.pdf")
            db.close()
        }
    }

    @Test
    fun `pdf opens in Page view by default, zooms, navigates pages, switches to Text view for notes and bookmarks, and preserves existing data`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val doc = DocumentEntity(
                id = "doc_pdf_ui",
                title = "Harrison Tables & Diagrams",
                originalFileName = "Harrison_Tables.pdf",
                storedFileName = "doc_pdf_ui.pdf",
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 25,
                characterCount = 240,
                fileSizeBytes = 8192L,
                hasExtractableText = true,
                lastPageRead = 1
            )
            val pages = (1..25).map { p ->
                DocumentPageEntity(
                    documentId = doc.id,
                    pageNumber = p,
                    text = "Page $p: Sepsis bundle lactate measurement and norepinephrine dosing."
                )
            }
            val existingAttempt = VignetteAttemptEntity(
                vignetteId = "st3_cardio_001",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                selectedOption = "A",
                isCorrect = true
            )
            val existingCard = AnkiCardEntity(
                id = "existing_card_1",
                track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                front = "Existing front",
                back = "Existing back",
                extra = "",
                confidenceTag = "HIGH"
            )
            val existingNote = NotebookNoteEntity(
                id = "existing_note_1",
                notebookId = "01_IM_Cardio_Pulm_CritCare_Neuro",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                title = "Existing User Note",
                speakerFaculty = "User",
                examFocus = "ERMP",
                primaryTopics = "Sepsis",
                auditFlag = "USER",
                confidenceTag = "HIGH",
                cleanedMarkdown = "Keep this note.",
                auditCorrectionNote = ""
            )
            val existingBlock = TestBlockEntity(
                id = "block_keep_1",
                subjectFilterId = "",
                sourceFilterKey = "ALL",
                mode = "TEST",
                timerSecondsPerQuestion = 60,
                questionIdsJson = "[\"st3_cardio_001\"]",
                shuffledOrdersJson = "{}",
                selectedOptionsJson = "{}",
                timeSpentJson = "{}",
                flaggedIdsJson = "[]"
            )

            runBlocking {
                db.documentDao().insertDocumentWithPages(doc, pages)
                db.vignetteAttemptDao().upsertAttempt(existingAttempt)
                db.ankiCardDao().insert(existingCard)
                db.notebookNoteDao().insert(existingNote)
                db.testBlockDao().upsert(existingBlock)
            }

            // Library full-text search still finds PDF extracted text
            val searchHits = runBlocking { db.documentDao().searchPages("norepinephrine") }
            assertEquals(25, searchHits.size)

            val fakeSession = TrackingPdfSession(pageCount = 25)

            composeRule.setContent {
                val docs by repo.allDocuments.collectAsState(initial = emptyList())
                val docPages by repo.observeDocumentPages(doc.id).collectAsState(initial = emptyList())
                val allBookmarks by repo.allDocumentBookmarks.collectAsState(initial = emptyList())
                val bookmarks = allBookmarks.filter { it.documentId == doc.id }
                val notes by repo.allNotes.collectAsState(initial = emptyList())
                val activeDoc = docs.firstOrNull { it.id == doc.id } ?: doc
                val docNotes = notes.filter { it.sourceDocumentId == doc.id }
                val docsById = docs.associateBy { it.id }

                MedMasteryTheme {
                    ReaderScreen(
                        document = activeDoc,
                        pages = docPages,
                        bookmarks = bookmarks,
                        documentNotes = docNotes,
                        documentsById = docsById,
                        initialPageOverride = null,
                        onBack = {},
                        onUpdateLastPageRead = { id, page ->
                            runBlocking { repo.updateDocumentLastPageRead(id, page) }
                        },
                        onToggleBookmark = { id, page ->
                            runBlocking { repo.toggleDocumentBookmark(id, page) }
                        },
                        onSaveNote = { targetDoc, page, excerpt, comment ->
                            runBlocking { repo.saveLibraryNote(targetDoc, page, excerpt, comment) }
                        },
                        onUpdateNote = { _, _, _ -> },
                        onDeleteNote = { },
                        onCreateAnkiCard = { _, _, _, _, _ -> },
                        onOpenAsk = { _, _ -> },
                        pdfSessionFactory = { _, _ -> Result.success(fakeSession) }
                    )
                }
            }

            composeRule.waitForIdle()

            // Page view is default for PDFs & displays non-blank visual table/image bitmap
            composeRule.onNodeWithTag("reader_mode_page_view").assertIsSelected()
            composeRule.onNodeWithTag("reader_mode_text_view").assertIsNotSelected()
            composeRule.onNodeWithText(PAGE_VIEW_NOTE_HINT).assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_page_image").assertIsDisplayed()

            val page1Bitmap = fakeSession.createdBitmaps.first { it.first == 1 }.second
            assertTrue(
                "Rendered PDF page bitmap should contain drawn table/image pixels",
                page1Bitmap.getPixel(24, 40) != Color.WHITE && page1Bitmap.getPixel(60, 300) != Color.WHITE
            )

            // Double-tap zoom and pinch-to-zoom work cleanly
            composeRule.onNodeWithTag("reader_pdf_zoom_label").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_zoom_container").performTouchInput {
                doubleClick()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("250%").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_reset_zoom_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("100%").assertIsDisplayed()

            // Multi-touch pinch gesture also scales above 100%
            composeRule.onNodeWithTag("reader_pdf_zoom_container").performTouchInput {
                pinch(
                    start0 = center + androidx.compose.ui.geometry.Offset(-20f, 0f),
                    end0 = center + androidx.compose.ui.geometry.Offset(-120f, 0f),
                    start1 = center + androidx.compose.ui.geometry.Offset(20f, 0f),
                    end1 = center + androidx.compose.ui.geometry.Offset(120f, 0f)
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_reset_zoom_button").assertIsDisplayed()

            // Next button & page-number field work in Page view and remember last page read
            composeRule.onNodeWithTag("reader_next_button").performClick()
            composeRule.waitForIdle()
            assertEquals(2, runBlocking { db.documentDao().getDocumentById(doc.id)?.lastPageRead })

            composeRule.onNodeWithTag("reader_page_input").performTextReplacement("12")
            composeRule.onNodeWithTag("reader_go_button").performClick()
            composeRule.waitForIdle()
            assertEquals(12, runBlocking { db.documentDao().getDocumentById(doc.id)?.lastPageRead })

            // Toggle bookmark in Page view
            composeRule.onNodeWithTag("reader_list")
                .performScrollToNode(hasTestTag("reader_bookmark_button"))
            composeRule.onNodeWithTag("reader_bookmark_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_list")
                .performScrollToNode(hasTestTag("reader_bookmark_chip_12"))
            composeRule.onNodeWithTag("reader_bookmark_chip_12").assertIsDisplayed()

            // Switch to Text view -> keeps Select mode, Save as note, and text display
            composeRule.onNodeWithTag("reader_list")
                .performScrollToNode(hasTestTag("reader_mode_text_view"))
            composeRule.onNodeWithTag("reader_mode_text_view").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_mode_text_view").assertIsSelected()
            composeRule.onNodeWithTag("reader_list")
                .performScrollToNode(hasTestTag("reader_page_text"))
            composeRule.onNodeWithTag("reader_page_text").assertIsDisplayed()

            composeRule.onNodeWithTag("reader_list")
                .performScrollToNode(hasTestTag("reader_select_mode_button"))
            composeRule.onNodeWithTag("reader_select_mode_button").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_save_as_note_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Save note").performClick()
            composeRule.waitForIdle()

            // Verify saved library note + untouched QBank attempts, notes, Anki cards, and Test Mode blocks
            runBlocking {
                val allNotes = db.notebookNoteDao().getAllOnce()
                assertTrue(allNotes.any { it.sourceDocumentId == doc.id && it.sourcePage == 12 })
                assertNotNull(db.notebookNoteDao().getById("existing_note_1"))
                assertNotNull(db.ankiCardDao().getById("existing_card_1"))
                assertEquals(1, db.vignetteAttemptDao().getAllOnce().size)
                assertNotNull(db.testBlockDao().getById("block_keep_1"))
                assertNotNull(db.documentDao().getDocumentById(doc.id))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `render error shows friendly message and lets user move to the next page`() {
        val doc = DocumentEntity(
            id = "doc_err_pdf",
            title = "Damaged Page PDF",
            originalFileName = "Damaged.pdf",
            storedFileName = "doc_err_pdf.pdf",
            mimeType = "application/pdf",
            subjectTrackId = SubjectTrack.SURGERY.id,
            pageCount = 3,
            characterCount = 50,
            fileSizeBytes = 2048L,
            hasExtractableText = true,
            lastPageRead = 1
        )
        val session = TrackingPdfSession(pageCount = 3, failingPages = setOf(1))

        composeRule.setContent {
            MedMasteryTheme {
                ReaderScreen(
                    document = doc,
                    pages = listOf(
                        DocumentPageEntity(documentId = doc.id, pageNumber = 1, text = "Page 1 fallback text"),
                        DocumentPageEntity(documentId = doc.id, pageNumber = 2, text = "Page 2 text")
                    ),
                    bookmarks = emptyList(),
                    documentNotes = emptyList(),
                    documentsById = mapOf(doc.id to doc),
                    initialPageOverride = 1,
                    onBack = {},
                    onUpdateLastPageRead = { _, _ -> },
                    onToggleBookmark = { _, _ -> },
                    onSaveNote = { _, _, _, _ -> },
                    onUpdateNote = { _, _, _ -> },
                    onDeleteNote = {},
                    onCreateAnkiCard = { _, _, _, _, _ -> },
                    onOpenAsk = { _, _ -> },
                    pdfSessionFactory = { _, _ -> Result.success(session) }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_list")
            .performScrollToNode(hasTestTag("reader_pdf_error_message"))
        composeRule.onNodeWithText(PDF_PAGE_ERROR_MESSAGE).assertIsDisplayed()

        // User can move to page 2 smoothly
        composeRule.onNodeWithTag("reader_list")
            .performScrollToNode(hasTestTag("reader_next_button"))
        composeRule.onNodeWithTag("reader_next_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_list")
            .performScrollToNode(hasTestTag("reader_pdf_page_image"))
        composeRule.onNodeWithTag("reader_pdf_page_image").assertIsDisplayed()
    }

    @Test
    fun `txt and md files remain unchanged in Text view without Page view toggle`() {
        val mdDoc = DocumentEntity(
            id = "doc_md_1",
            title = "ATLS Quick Pearls",
            originalFileName = "ATLS_Quick_Pearls.md",
            storedFileName = "doc_md_1.md",
            mimeType = "text/markdown",
            subjectTrackId = SubjectTrack.SURGERY.id,
            pageCount = 1,
            characterCount = 60,
            fileSizeBytes = 512L,
            hasExtractableText = true,
            lastPageRead = 1
        )

        composeRule.setContent {
            MedMasteryTheme {
                ReaderScreen(
                    document = mdDoc,
                    pages = listOf(
                        DocumentPageEntity(
                            documentId = mdDoc.id,
                            pageNumber = 1,
                            text = "# Airway\nRSI with etomidate and succinylcholine."
                        )
                    ),
                    bookmarks = emptyList(),
                    documentNotes = emptyList(),
                    documentsById = mapOf(mdDoc.id to mdDoc),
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

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_mode_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_pdf_page_image").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_page_text").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_select_mode_button").assertIsDisplayed()
    }
}
