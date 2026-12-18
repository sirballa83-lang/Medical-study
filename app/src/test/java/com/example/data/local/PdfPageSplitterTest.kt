package com.example.data.local

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.LibraryImportState
import com.example.data.model.SUBJECT_OTHER_ID
import com.example.ui.screens.LibraryScreen
import com.example.ui.theme.MedMasteryTheme
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfPageSplitterTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var activeDb: MedMasteryDatabase? = null

    @After
    fun tearDown() {
        activeDb?.close()
        activeDb = null
        val context = ApplicationProvider.getApplicationContext<Context>()
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        libraryDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { activeDb = it }
    }

    private fun createSamplePdf(context: Context, outFile: File, totalPages: Int) {
        LibraryStorageAndExtractor.ensurePdfBoxInitialized(context)
        PDDocument().use { doc ->
            for (pageNum in 1..totalPages) {
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { stream ->
                    // Draw a vector rectangle plus searchable text to confirm non-rasterized split
                    stream.addRect(40f, 680f, 220f, 40f)
                    stream.stroke()
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 12f)
                    stream.newLineAtOffset(50f, 700f)
                    stream.showText("Clinical Note Page $pageNum")
                    stream.endText()
                }
            }
            doc.save(outFile)
        }
    }

    private suspend fun seedPdfDocumentInDb(
        context: Context,
        db: MedMasteryDatabase,
        docId: String,
        title: String,
        storedFileName: String,
        totalPages: Int
    ): DocumentEntity {
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val file = File(libraryDir, storedFileName)
        createSamplePdf(context, file, totalPages)

        val pages = (1..totalPages).map { pageNum ->
            DocumentPageEntity(
                documentId = docId,
                pageNumber = pageNum,
                text = "Clinical Note Page $pageNum"
            )
        }
        val docEntity = DocumentEntity(
            id = docId,
            title = title,
            originalFileName = "$title.pdf",
            storedFileName = storedFileName,
            mimeType = "application/pdf",
            subjectTrackId = SUBJECT_OTHER_ID,
            pageCount = totalPages,
            characterCount = pages.sumOf { it.text.length },
            fileSizeBytes = file.length(),
            hasExtractableText = true,
            importedAt = 1_700_000_000_000L
        )
        db.documentDao().insertDocumentWithPages(docEntity, pages)
        return docEntity
    }

    @Test
    fun splitPdf_pages12To28_produces17PagePdf_preservesText_andKeepsOriginalUnchanged() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val sourceDoc = seedPdfDocumentInDb(
            context = context,
            db = db,
            docId = "doc_orig_30",
            title = "Harrison Excerpt",
            storedFileName = "doc_orig_30.pdf",
            totalPages = 30
        )

        val origFile = LibraryStorageAndExtractor.resolveStoredFile(context, sourceDoc.storedFileName)
        val originalBytesBefore = origFile.readBytes()

        val outcome = PdfPageSplitter.splitPdf(
            context = context,
            db = db,
            sourceDocument = sourceDoc,
            rangeInput = "12-28",
            outputTitle = "Harrison Pages 12-28"
        )

        assertTrue(outcome is PdfSplitOutcome.Success)
        val success = outcome as PdfSplitOutcome.Success
        assertEquals(17, success.document.pageCount)
        assertEquals("Harrison Pages 12-28", success.document.title)
        assertTrue(success.document.hasExtractableText)

        // Verify the split PDF on disk has 17 pages and preserves selectable text without rasterizing
        val splitFile = LibraryStorageAndExtractor.resolveStoredFile(context, success.document.storedFileName)
        assertTrue(splitFile.exists())
        PDDocument.load(splitFile).use { splitPdf ->
            assertEquals(17, splitPdf.numberOfPages)
            val stripper = PDFTextStripper()
            stripper.startPage = 1
            stripper.endPage = 1
            assertTrue(stripper.getText(splitPdf).contains("Clinical Note Page 12"))

            stripper.startPage = 17
            stripper.endPage = 17
            assertTrue(stripper.getText(splitPdf).contains("Clinical Note Page 28"))
        }

        // Verify the original file and existing library document rows are completely unchanged
        assertArrayEquals(originalBytesBefore, origFile.readBytes())
        val storedOriginalDoc = db.documentDao().getDocumentById(sourceDoc.id)
        assertNotNull(storedOriginalDoc)
        assertEquals(30, storedOriginalDoc!!.pageCount)
        val storedOriginalPages = db.documentDao().observePagesForDocument(sourceDoc.id).first()
        assertEquals(30, storedOriginalPages.size)
        assertEquals("Clinical Note Page 1", storedOriginalPages.first().text)

        // Verify the split document's pages are readable from DB and indexed in search
        val splitDbPages = db.documentDao().observePagesForDocument(success.document.id).first()
        assertEquals(17, splitDbPages.size)
        assertTrue(splitDbPages.first().text.contains("Clinical Note Page 12"))
        val searchHits = db.documentDao().searchPages("Clinical Note Page 28")
        assertTrue(searchHits.any { it.documentId == success.document.id && it.pageNumber == 17 })
    }

    @Test
    fun splitPdf_invalidRanges_returnErrorWithoutModifyingOriginal() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        val sourceDoc = seedPdfDocumentInDb(
            context = context,
            db = db,
            docId = "doc_orig_20",
            title = "Short Guide",
            storedFileName = "doc_orig_20.pdf",
            totalPages = 20
        )

        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val fileCountBefore = libraryDir.listFiles()?.size ?: 0

        listOf("", "28-12", "0-5", "15-25").forEach { invalidRange ->
            val outcome = PdfPageSplitter.splitPdf(
                context = context,
                db = db,
                sourceDocument = sourceDoc,
                rangeInput = invalidRange,
                outputTitle = "Invalid Split"
            )
            assertTrue("Expected Error for '$invalidRange'", outcome is PdfSplitOutcome.Error)
            assertTrue((outcome as PdfSplitOutcome.Error).message.isNotBlank())
        }

        val fileCountAfter = libraryDir.listFiles()?.size ?: 0
        assertEquals(fileCountBefore, fileCountAfter)
        assertEquals(1, db.documentDao().getAllDocumentsOnce().size)
    }

    @Test
    fun libraryScreen_splitPdfDialog_showsInvalidRangeMessageAndValidEstimate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val storedName = "ui_test_doc.pdf"
        createSamplePdf(context, File(libraryDir, storedName), totalPages = 30)
        val pdfFile = File(libraryDir, storedName)

        val doc = DocumentEntity(
            id = "ui_doc_1",
            title = "ERMP Pocket Guide",
            originalFileName = "ERMP_Pocket_Guide.pdf",
            storedFileName = storedName,
            mimeType = "application/pdf",
            subjectTrackId = SUBJECT_OTHER_ID,
            pageCount = 30,
            characterCount = 600,
            fileSizeBytes = pdfFile.length(),
            hasExtractableText = true,
            importedAt = 1_700_000_000_000L
        )

        composeRule.setContent {
            MedMasteryTheme {
                LibraryScreen(
                    documents = listOf(doc),
                    notes = emptyList(),
                    ankiCards = emptyList(),
                    bookmarks = emptyList(),
                    summaries = emptyList(),
                    summaryUiState = LibrarySummaryUiState.Idle,
                    importState = LibraryImportState.Idle,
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

        composeRule.onNodeWithTag("library_split_pdf_button").performClick()
        composeRule.onNodeWithTag("pdf_split_range_input").assertIsDisplayed()

        // Invalid reversed range shows clear error message and does not crash
        composeRule.onNodeWithTag("pdf_split_range_input").performTextReplacement("28-12")
        composeRule.onNodeWithTag("pdf_split_error_text").assertIsDisplayed()

        // Valid range 12-28 shows 17 pages and estimated output size before confirming
        composeRule.onNodeWithTag("pdf_split_range_input").performTextReplacement("12-28")
        composeRule.onNodeWithTag("pdf_split_preview_summary").assertIsDisplayed()
        composeRule.onNodeWithText("17 pages selected", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Est. size:", substring = true).assertIsDisplayed()
    }
}
