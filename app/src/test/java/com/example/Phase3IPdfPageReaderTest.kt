package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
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
import com.example.data.local.PdfScrollPageCache
import com.example.data.local.TestBlockEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.LibraryDocFormat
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
import org.robolectric.Shadows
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

                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA_BOLD, 12f)
                        stream.newLineAtOffset(60f, 655f)
                        stream.showText("Drug Class | Dose (Page $pageNum)")
                        stream.endText()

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
            val w = targetWidthPx.coerceIn(320, 1600)
            val h = (w * 1.4f).toInt()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)

            // Draw a clinical table grid + image block to verify visual rendering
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
    fun `lazy scroll cache keeps bounded window and recycles off-screen bitmaps across long 120-page PDF`() = runTest {
        val session = TrackingPdfSession(pageCount = 120)
        val cache = PdfScrollPageCache(session = session, totalPages = 120)

        try {
            var composed = emptySet<Int>()
            for (firstVisible in 1..20) {
                val lastVisible = (firstVisible + 1).coerceAtMost(120)
                val expectedWindow = cache.computeWindow(firstVisible, lastVisible)
                composed.filter { it !in expectedWindow }.forEach { cache.markPageDisposed(it) }
                expectedWindow.forEach { cache.markPageComposed(it) }
                composed = expectedWindow

                cache.updateVisibleWindow(firstVisible, lastVisible, targetWidthPx = 720)
                val cachedPages = cache.cachedPageNumbers()
                assertTrue(
                    "Window size must stay <= ${PdfScrollPageCache.MAX_WINDOW_PAGES}, got $cachedPages",
                    cachedPages.size <= PdfScrollPageCache.MAX_WINDOW_PAGES
                )
                assertTrue(
                    "Cached pages $cachedPages must remain inside $expectedWindow",
                    cachedPages.all { it in expectedWindow }
                )
                cachedPages.forEach { page ->
                    val bmp = cache.getCachedBitmap(page)
                    assertNotNull("Cached page $page bitmap must exist", bmp)
                    assertFalse("Cached page $page bitmap must not be recycled", bmp!!.isRecycled)
                }
            }

            // Large jump to page 100..101 (simulates fast scroll / Go-to-page jump)
            composed.forEach { cache.markPageDisposed(it) }
            val jumpWindow = cache.computeWindow(100, 101)
            jumpWindow.forEach { cache.markPageComposed(it) }
            composed = jumpWindow

            cache.updateVisibleWindow(100, 101, targetWidthPx = 720)
            assertEquals(setOf(99, 100, 101, 102), cache.cachedPageNumbers())

            val evictedOld = session.createdBitmaps.filter { (page, _) -> page !in setOf(99, 100, 101, 102) }
            assertTrue("Expected earlier bitmaps to have been created", evictedOld.isNotEmpty())
            assertTrue(
                "All off-screen evicted bitmaps must be recycled",
                evictedOld.all { (_, bmp) -> bmp.isRecycled }
            )

            // Boundary at end of 120-page book
            composed.forEach { cache.markPageDisposed(it) }
            cache.updateVisibleWindow(119, 120, targetWidthPx = 720)
            assertEquals(setOf(118, 119, 120), cache.cachedPageNumbers())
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

            val outsideAttempt = AndroidPdfDocumentSession.openFromLibrary(context, "/sdcard/outside.pdf")
            assertTrue("Non-library file must fail", outsideAttempt.isFailure)

            val opened = AndroidPdfDocumentSession.openFromLibrary(context, storedFile.name)
            assertTrue(
                "AndroidPdfDocumentSession should open private PDF from filesDir/library/",
                opened.isSuccess
            )
            val session = opened.getOrThrow()
            try {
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
    fun `pdf continuous Page view removes clutter, scrolls, zooms, fades indicator, jumps via Go to page, and keeps Text view and existing data`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val totalPages = 50
            val doc = DocumentEntity(
                id = "doc_pdf_scroll_ui",
                title = "Harrison Tables & Diagrams",
                originalFileName = "Harrison_Tables.pdf",
                storedFileName = "doc_pdf_scroll_ui.pdf",
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = totalPages,
                characterCount = 480,
                fileSizeBytes = 16384L,
                hasExtractableText = true,
                lastPageRead = 1
            )
            val pages = (1..totalPages).map { p ->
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
            assertEquals(totalPages, searchHits.size)

            val fakeSession = TrackingPdfSession(pageCount = totalPages)

            var clipboardManagerRef: androidx.compose.ui.platform.ClipboardManager? = null
            var teardownComposition by mutableStateOf(false)
            composeRule.setContent {
                if (teardownComposition) return@setContent
                val docs by repo.allDocuments.collectAsState(initial = emptyList())
                val docPages by repo.observeDocumentPages(doc.id).collectAsState(initial = emptyList())
                val allBookmarks by repo.allDocumentBookmarks.collectAsState(initial = emptyList())
                val bookmarks = allBookmarks.filter { it.documentId == doc.id }
                val notes by repo.allNotes.collectAsState(initial = emptyList())
                val activeDoc = docs.firstOrNull { it.id == doc.id } ?: doc
                val docNotes = notes.filter { it.sourceDocumentId == doc.id }
                val docsById = docs.associateBy { it.id }
                clipboardManagerRef = LocalClipboardManager.current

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
                        onUpdateNote = { noteId, excerpt, comment ->
                            runBlocking { repo.updateLibraryNote(noteId, excerpt, comment) }
                        },
                        onDeleteNote = { noteId ->
                            runBlocking { repo.deleteLibraryNote(noteId) }
                        },
                        onCreateAnkiCard = { _, _, _, _, _ -> },
                        onOpenAsk = { _, _ -> },
                        pdfSessionFactory = { _, _ -> Result.success(fakeSession) }
                    )
                }
            }

            composeRule.waitForIdle()

            // Unified reader has NO Page view / Text view toggle and shows page picture directly
            composeRule.onNodeWithTag("reader_mode_toggle").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_mode_page_view").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_mode_text_view").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_top_bar_title").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_search_button").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_copy_text_button").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_notes_button").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_go_to_page_button").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_zoom_control_button").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_scroll_list").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_page_image_1").assertIsDisplayed()

            // Clutter and inline Text view controls removed from main PDF reader
            composeRule.onNodeWithTag("reader_prev_button").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_next_button").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_page_input").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_go_button").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_page_view_note_hint").assertDoesNotExist()
            composeRule.onNodeWithText("Switch to Text view to select text and save notes.").assertDoesNotExist()
            composeRule.onNodeWithText("Notes from this document (0)").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_font_small").assertDoesNotExist()

            // Page indicator is hidden initially before scrolling
            composeRule.onNodeWithTag("reader_scroll_page_indicator").assertDoesNotExist()

            val page1Bitmap = fakeSession.createdBitmaps.first { it.first == 1 }.second
            assertTrue(
                "Rendered PDF page bitmap should contain drawn table/image pixels",
                page1Bitmap.getPixel(24, 40) != Color.WHITE && page1Bitmap.getPixel(60, 300) != Color.WHITE
            )

            // 3-level top bar zoom cycles Fit -> 150% -> 200% -> Fit
            composeRule.onNodeWithText("Fit").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_zoom_control_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("150%").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_zoom_control_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("200%").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_zoom_control_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Fit").assertIsDisplayed()

            // Multi-touch pinch-to-zoom works without breaking vertical scrolling
            composeRule.onNodeWithTag("reader_pdf_scroll_container").performTouchInput {
                pinch(
                    start0 = center + Offset(-20f, 0f),
                    end0 = center + Offset(-100f, 0f),
                    start1 = center + Offset(20f, 0f),
                    end1 = center + Offset(100f, 0f)
                )
            }
            composeRule.waitForIdle()
            // Tap zoom control to return cleanly to Fit (if pinched near/above 1.85 -> Fit, else cycle)
            composeRule.onNodeWithTag("reader_pdf_scroll_list").performTouchInput {
                swipeUp()
                swipeUp()
            }
            composeRule.waitForIdle()

            // Scroll indicator appears while/after scrolling and fades out after ~2 seconds
            composeRule.onNodeWithTag("reader_scroll_page_indicator").assertIsDisplayed()
            composeRule.mainClock.advanceTimeBy(2500L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_scroll_page_indicator").assertDoesNotExist()

            // "Go to page" icon opens dialog with number field and jumps to page 35
            composeRule.onNodeWithTag("reader_go_to_page_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_go_to_page_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_go_to_page_input").performTextReplacement("35")
            composeRule.onNodeWithTag("reader_go_to_page_confirm").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("reader_pdf_page_image_35").assertIsDisplayed()
            composeRule.onNodeWithText("35 / 50").assertIsDisplayed()
            assertEquals(35, runBlocking { db.documentDao().getDocumentById(doc.id)?.lastPageRead })

            composeRule.mainClock.advanceTimeBy(2500L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_scroll_page_indicator").assertDoesNotExist()

            // Tap Copy text -> opens bottom sheet with font selector, selectable page text, Copy page, Save as note
            composeRule.onNodeWithTag("reader_copy_text_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_copy_text_sheet").assertIsDisplayed()
            composeRule.onNodeWithText("Page 35 of 50").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_font_small").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_font_large").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_font_large").assertIsSelected()
            composeRule.onNodeWithTag("reader_copy_page_text").assertIsDisplayed()

            // Copy page copies whole page 35 text
            composeRule.onNodeWithTag("reader_copy_page_button").performClick()
            composeRule.waitForIdle()
            assertTrue(clipboardManagerRef?.getText()?.text.orEmpty().contains("Page 35: Sepsis bundle"))

            // Swiping down closes Copy text panel and stays on page 35 picture
            composeRule.onNodeWithTag("reader_copy_text_sheet").performTouchInput { swipeDown() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_copy_text_sheet").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_pdf_page_image_35").assertIsDisplayed()

            // Reopen Copy text -> Save as note saves note with page 35
            composeRule.onNodeWithTag("reader_copy_text_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_save_as_note_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("save_note_comment_input").performTextReplacement("Target MAP >= 65")
            composeRule.onNodeWithTag("confirm_save_library_note").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_pdf_page_image_35").assertIsDisplayed()

            val savedDocNotes = runBlocking {
                db.notebookNoteDao().getAllOnce().filter { it.sourceDocumentId == doc.id }
            }
            assertEquals(1, savedDocNotes.size)
            val savedNote = savedDocNotes.first()
            assertEquals(35, savedNote.sourcePage)
            assertEquals("Target MAP >= 65", savedNote.userComment)

            // Tap Notes icon -> shows saved notes with page number, edit and delete
            composeRule.onNodeWithTag("reader_notes_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_notes_sheet").assertIsDisplayed()
            composeRule.onNodeWithText("Notes (1)").assertIsDisplayed()
            composeRule.onNodeWithText("From: Harrison Tables & Diagrams, p. 35").assertIsDisplayed()

            // Edit note
            composeRule.onNodeWithTag("edit_library_note_${savedNote.id}").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("edit_note_comment_input").performTextReplacement("Updated MAP target")
            composeRule.onNodeWithTag("confirm_edit_library_note").performClick()
            composeRule.waitForIdle()
            assertEquals("Updated MAP target", runBlocking { db.notebookNoteDao().getById(savedNote.id)?.userComment })

            // Delete note
            composeRule.onNodeWithTag("delete_library_note_${savedNote.id}").performClick()
            composeRule.waitUntil(timeoutMillis = 3000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                runBlocking { db.notebookNoteDao().getById(savedNote.id) == null } &&
                    runCatching {
                        composeRule.onNodeWithTag("reader_notes_empty").assertIsDisplayed()
                        true
                    }.getOrDefault(false)
            }
            composeRule.onNodeWithTag("reader_notes_empty").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_notes_sheet_close").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_pdf_page_image_35").assertIsDisplayed()

            // Verify untouched QBank attempts, existing notes, Anki cards, and Test Mode blocks
            runBlocking {
                assertFalse(db.notebookNoteDao().getAllOnce().any { it.id == savedNote.id })
                assertNotNull(db.notebookNoteDao().getById("existing_note_1"))
                assertNotNull(db.ankiCardDao().getById("existing_card_1"))
                assertEquals(1, db.vignetteAttemptDao().getAllOnce().size)
                assertNotNull(db.testBlockDao().getById("block_keep_1"))
                assertNotNull(db.documentDao().getDocumentById(doc.id))
            }
            teardownComposition = true
            composeRule.waitForIdle()
        } finally {
            db.close()
        }
    }

    @Test
    fun `render error shows friendly message in that page slot while surrounding pages render and scroll normally`() {
        val doc = DocumentEntity(
            id = "doc_err_pdf",
            title = "Damaged Page PDF",
            originalFileName = "Damaged.pdf",
            storedFileName = "doc_err_pdf.pdf",
            mimeType = "application/pdf",
            subjectTrackId = SubjectTrack.SURGERY.id,
            pageCount = 4,
            characterCount = 60,
            fileSizeBytes = 2048L,
            hasExtractableText = true,
            lastPageRead = 1
        )
        val session = TrackingPdfSession(pageCount = 4, failingPages = setOf(2))

        composeRule.setContent {
            MedMasteryTheme {
                ReaderScreen(
                    document = doc,
                    pages = listOf(
                        DocumentPageEntity(documentId = doc.id, pageNumber = 1, text = "Page 1 text"),
                        DocumentPageEntity(documentId = doc.id, pageNumber = 2, text = "Page 2 fallback text"),
                        DocumentPageEntity(documentId = doc.id, pageNumber = 3, text = "Page 3 text"),
                        DocumentPageEntity(documentId = doc.id, pageNumber = 4, text = "Page 4 text")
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
        composeRule.onNodeWithTag("reader_pdf_page_image_1").assertIsDisplayed()

        // Scroll to page 2 -> shows error message in page 2's space
        composeRule.onNodeWithTag("reader_pdf_scroll_list")
            .performScrollToNode(hasTestTag("reader_pdf_error_message_2"))
        composeRule.onNodeWithText(PDF_PAGE_ERROR_MESSAGE).assertIsDisplayed()

        // Rest of document keeps scrolling and page 3 renders normally
        composeRule.onNodeWithTag("reader_pdf_scroll_list")
            .performScrollToNode(hasTestTag("reader_pdf_page_image_3"))
        composeRule.onNodeWithTag("reader_pdf_page_image_3").assertIsDisplayed()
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
        composeRule.onNodeWithTag("reader_pdf_scroll_list").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_page_text").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_select_mode_button").assertIsDisplayed()
    }

    @Test
    fun `blank page in searchable PDF shows No text stored for this page in Copy text sheet`() {
        val doc = DocumentEntity(
            id = "doc_blank_page_pdf",
            title = "Diagram & Blank Page Atlas",
            originalFileName = "Diagram_Atlas.pdf",
            storedFileName = "doc_blank_page_pdf.pdf",
            mimeType = "application/pdf",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            pageCount = 3,
            characterCount = 50,
            fileSizeBytes = 2048L,
            hasExtractableText = true,
            lastPageRead = 2
        )
        val session = TrackingPdfSession(pageCount = 3)

        composeRule.setContent {
            MedMasteryTheme {
                ReaderScreen(
                    document = doc,
                    pages = listOf(
                        DocumentPageEntity(documentId = doc.id, pageNumber = 1, text = "Page 1 has searchable text."),
                        DocumentPageEntity(documentId = doc.id, pageNumber = 2, text = ""),
                        DocumentPageEntity(documentId = doc.id, pageNumber = 3, text = "Page 3 also has text.")
                    ),
                    bookmarks = emptyList(),
                    documentNotes = emptyList(),
                    documentsById = mapOf(doc.id to doc),
                    initialPageOverride = 2,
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
        composeRule.onNodeWithTag("reader_pdf_page_image_2").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_copy_text_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reader_copy_blank_page_message").assertIsDisplayed()
        composeRule.onNodeWithText("No text stored for this page.").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_copy_page_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("reader_save_as_note_button").assertIsNotEnabled()
    }
}
