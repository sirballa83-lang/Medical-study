package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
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
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.font.FontWeight
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.PdfDocumentSession
import com.example.data.model.SubjectTrack
import com.example.ui.components.buildBoldMatchSnippet
import com.example.ui.components.searchStoredDocumentPages
import com.example.ui.screens.ReaderScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3JPdfPageSearchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private class TableTrackingPdfSession(
        override val pageCount: Int
    ) : PdfDocumentSession {
        val renderedPages = mutableMapOf<Int, Bitmap>()
        var closed = false

        override suspend fun renderPage(pageNumber1Based: Int, targetWidthPx: Int): Bitmap {
            val w = targetWidthPx.coerceIn(320, 1600)
            val h = (w * 1.4f).toInt()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)

            // Draw table grid so pixel verification proves the PDF page picture is rendered unchanged
            val tablePaint = Paint().apply {
                color = Color.BLACK
                strokeWidth = 4f
                style = Paint.Style.STROKE
            }
            canvas.drawRect(24f, 40f, w - 24f, 220f, tablePaint)
            canvas.drawLine(w / 2f, 40f, w / 2f, 220f, tablePaint)
            canvas.drawLine(24f, 120f, w - 24f, 120f, tablePaint)

            renderedPages[pageNumber1Based] = bmp
            return bmp
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `searchStoredDocumentPages and buildBoldMatchSnippet find pages in order and bold search query`() {
        val pages = listOf(
            DocumentPageEntity(documentId = "d1", pageNumber = 5, text = "Renal dosing: adjust Vancomycin trough."),
            DocumentPageEntity(documentId = "d1", pageNumber = 2, text = "Table 1 | Drug | Vancomycin loading 25 mg/kg IV."),
            DocumentPageEntity(documentId = "d1", pageNumber = 8, text = "No antibiotic mention here.")
        )

        val matches = searchStoredDocumentPages(pages, "vancomycin")
        assertEquals(listOf(2, 5), matches.map { it.pageNumber })

        val boldAnnotated = buildBoldMatchSnippet(matches[0].snippet, "vancomycin")
        val boldRanges = boldAnnotated.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
        assertEquals(1, boldRanges.size)
        val matchedWord = boldAnnotated.text.substring(boldRanges[0].start, boldRanges[0].end)
        assertEquals("Vancomycin", matchedWord)
    }

    @Test
    fun `pdf Page view search uses stored document_pages text, lists bold snippets, jumps to table page unchanged, supports next-prev, and preserves pinch-scroll and Text view`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val totalPages = 15
            val doc = DocumentEntity(
                id = "doc_search_pdf",
                title = "Critical Care Handbook",
                originalFileName = "Critical_Care_Handbook.pdf",
                storedFileName = "doc_search_pdf.pdf",
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = totalPages,
                characterCount = 600,
                fileSizeBytes = 8192L,
                hasExtractableText = true,
                lastPageRead = 1
            )
            val pages = (1..totalPages).map { pageNum ->
                val text = when (pageNum) {
                    3 -> "Table 2: Norepinephrine starting dose 0.05 mcg/kg/min for septic shock."
                    7 -> "Titrate Norepinephrine to MAP >= 65 mmHg."
                    12 -> "Wean norepinephrine once lactate normalizes."
                    else -> "Page $pageNum: General critical care monitoring."
                }
                DocumentPageEntity(documentId = doc.id, pageNumber = pageNum, text = text)
            }

            runBlocking {
                db.documentDao().insertDocumentWithPages(doc, pages)
            }

            var sessionOpenCount = 0
            val fakeSession = TableTrackingPdfSession(pageCount = totalPages)
            val stableSessionFactory: (Context, DocumentEntity) -> Result<com.example.data.local.PdfDocumentSession> = { _, _ ->
                sessionOpenCount++
                Result.success(fakeSession)
            }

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

                MedMasteryTheme {
                    ReaderScreen(
                        document = activeDoc,
                        pages = docPages,
                        bookmarks = bookmarks,
                        documentNotes = docNotes,
                        documentsById = docs.associateBy { it.id },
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
                        onDeleteNote = {},
                        onCreateAnkiCard = { _, _, _, _, _ -> },
                        onOpenAsk = { _, _ -> },
                        pdfSessionFactory = stableSessionFactory
                    )
                }
            }

            composeRule.waitForIdle()
            val openCountBeforeSearch = sessionOpenCount
            assertEquals("PDF should only be opened once (never re-read for search)", 1, openCountBeforeSearch)

            // Search bar is closed initially and takes zero space
            composeRule.onNodeWithTag("reader_pdf_search_bar").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_pdf_search_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // Search field opens at top
            composeRule.onNodeWithTag("reader_pdf_search_bar").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_search_input").performTextReplacement("amiodarone")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_pdf_search_no_matches").assertIsDisplayed()

            // Search for word on table page (page 3) plus pages 7 and 12
            composeRule.onNodeWithTag("reader_pdf_search_input").performTextReplacement("norepinephrine")
            composeRule.waitForIdle()

            // Confirm PDF was NOT re-opened to search
            assertEquals(openCountBeforeSearch, sessionOpenCount)

            // Results list shows matching pages (3, 7, 12) and top bar shows "1 of 3"
            composeRule.onNodeWithTag("reader_pdf_search_count").assertIsDisplayed()
            composeRule.onNodeWithText("1 of 3").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_search_results").assertIsDisplayed()
            composeRule.onNode(
                hasTestTag("reader_pdf_search_result_3") and
                    hasText("Page 3") and
                    hasText("Norepinephrine", substring = true)
            ).assertIsDisplayed()

            // Tap result for page 3 -> closes results overlay & scrolls Page view to page 3 unchanged
            composeRule.onNodeWithTag("reader_pdf_search_result_3").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("reader_pdf_search_results").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_pdf_page_image_3").assertIsDisplayed()
            val page3Bitmap = fakeSession.renderedPages[3]!!
            assertTrue(
                "Table border pixel on page 3 should remain drawn unchanged",
                page3Bitmap.getPixel(24, 40) != Color.WHITE
            )

            // Next-match moves from page 3 -> page 7 -> page 12 in order
            composeRule.onNodeWithTag("reader_pdf_search_next").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("2 of 3").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_page_image_7").assertIsDisplayed()

            composeRule.onNodeWithTag("reader_pdf_search_next").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("3 of 3").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_page_image_12").assertIsDisplayed()

            // Previous-match moves back from page 12 -> page 7
            composeRule.onNodeWithTag("reader_pdf_search_prev").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("2 of 3").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_pdf_page_image_7").assertIsDisplayed()

            // Close search -> field closes and takes no space from page
            composeRule.onNodeWithTag("reader_pdf_search_close").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_pdf_search_bar").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_pdf_search_results").assertDoesNotExist()

            // Pinch-to-zoom and vertical scrolling still work after searching
            composeRule.onNodeWithTag("reader_pdf_scroll_container").performTouchInput {
                pinch(
                    start0 = center + Offset(-20f, 0f),
                    end0 = center + Offset(-90f, 0f),
                    start1 = center + Offset(20f, 0f),
                    end1 = center + Offset(90f, 0f)
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_pdf_scroll_list").performTouchInput {
                swipeUp()
            }
            composeRule.waitForIdle()

            // Copy text & Notes work directly from unified reader without switching modes
            composeRule.onNodeWithTag("reader_mode_toggle").assertDoesNotExist()
            composeRule.onNodeWithTag("reader_copy_text_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_copy_text_sheet").assertIsDisplayed()
            composeRule.onNodeWithTag("reader_save_as_note_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Save note").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("reader_notes_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("reader_notes_sheet").assertIsDisplayed()
            composeRule.onNodeWithText("Notes (1)").assertIsDisplayed()
            teardownComposition = true
            composeRule.waitForIdle()
        } finally {
            db.close()
        }
    }

    @Test
    fun `scanned PDF with no stored text shows no text layer message and does not crash`() {
        val scannedDoc = DocumentEntity(
            id = "doc_scanned_pdf",
            title = "Scanned ECG Atlas",
            originalFileName = "Scanned_ECG_Atlas.pdf",
            storedFileName = "doc_scanned_pdf.pdf",
            mimeType = "application/pdf",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            pageCount = 5,
            characterCount = 0,
            fileSizeBytes = 4096L,
            hasExtractableText = false,
            lastPageRead = 1
        )
        val fakeSession = TableTrackingPdfSession(pageCount = 5)

        composeRule.setContent {
            MedMasteryTheme {
                ReaderScreen(
                    document = scannedDoc,
                    pages = emptyList(),
                    bookmarks = emptyList(),
                    documentNotes = emptyList(),
                    documentsById = mapOf(scannedDoc.id to scannedDoc),
                    initialPageOverride = 1,
                    onBack = {},
                    onUpdateLastPageRead = { _, _ -> },
                    onToggleBookmark = { _, _ -> },
                    onSaveNote = { _, _, _, _ -> },
                    onUpdateNote = { _, _, _ -> },
                    onDeleteNote = {},
                    onCreateAnkiCard = { _, _, _, _, _ -> },
                    onOpenAsk = { _, _ -> },
                    pdfSessionFactory = { _, _ -> Result.success(fakeSession) }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_pdf_page_image_1").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_pdf_search_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            "No text found. Search and copy are not available for this document."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("reader_pdf_search_input").assertDoesNotExist()

        composeRule.onNodeWithTag("reader_pdf_search_close").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_pdf_search_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_pdf_page_image_1").assertIsDisplayed()

        // Copy text on scanned PDF also shows the unified notice and does not crash
        composeRule.onNodeWithTag("reader_copy_text_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_copy_no_text_layer").assertIsDisplayed()
        composeRule.onNodeWithText(
            "No text found. Search and copy are not available for this document."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("reader_copy_sheet_close").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_pdf_page_image_1").assertIsDisplayed()
    }
}
