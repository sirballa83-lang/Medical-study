package com.example.data.local

import android.content.Context
import com.example.library.MAX_PDF_SPLIT_PAGES
import com.example.library.PdfPageRangeParser
import com.example.library.PdfPageRangeResult
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class PdfSplitStage {
    COPYING_PAGES,
    INDEXING_PAGES
}

sealed interface PdfSplitOutcome {
    data class Success(
        val document: DocumentEntity,
        val message: String
    ) : PdfSplitOutcome

    data class Error(
        val message: String
    ) : PdfSplitOutcome
}

sealed interface PdfSplitUiState {
    data object Idle : PdfSplitUiState

    data class Splitting(
        val sourceTitle: String,
        val stage: PdfSplitStage,
        val currentPage: Int,
        val totalPages: Int
    ) : PdfSplitUiState

    data class Success(
        val document: DocumentEntity,
        val message: String
    ) : PdfSplitUiState

    data class Error(
        val message: String
    ) : PdfSplitUiState
}

object PdfPageSplitter {

    private const val PDFBOX_IN_MEMORY_CACHE_BYTES = 4L * 1024L * 1024L
    private const val PDFBOX_TEMP_DIR_NAME = "pdfbox_temp"
    private const val PDF_MIME = "application/pdf"

    fun resolveSourcePdfFile(context: Context, document: DocumentEntity): File? {
        if (document.mimeType != PDF_MIME) return null
        val file = LibraryStorageAndExtractor.resolveStoredFile(context, document.storedFileName)
        return if (file.exists() && file.isFile && file.length() > 0L) file else null
    }

    fun resolveSourcePdfBytes(context: Context, document: DocumentEntity): Long? {
        return resolveSourcePdfFile(context, document)?.length()
    }

    suspend fun splitPdf(
        context: Context,
        db: MedMasteryDatabase,
        sourceDocument: DocumentEntity,
        rangeInput: String,
        outputTitle: String,
        maxPages: Int = MAX_PDF_SPLIT_PAGES,
        onProgress: (stage: PdfSplitStage, currentPage: Int, totalPages: Int) -> Unit = { _, _, _ -> }
    ): PdfSplitOutcome = withContext(Dispatchers.IO) {
        if (sourceDocument.mimeType != PDF_MIME) {
            return@withContext PdfSplitOutcome.Error("Only PDF documents can be split.")
        }

        val sourceFile = resolveSourcePdfFile(context, sourceDocument)
            ?: return@withContext PdfSplitOutcome.Error(
                "Original PDF file is not available on disk for \"${sourceDocument.title}\"."
            )

        LibraryStorageAndExtractor.ensurePdfBoxInitialized(context)

        val pdfTempDir = File(context.cacheDir, PDFBOX_TEMP_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

        val newDocId = "doc_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val newStoredFileName = "$newDocId.pdf"
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val targetFile = File(libraryDir, newStoredFileName)

        val cleanTitle = outputTitle.trim()
            .ifBlank { "${sourceDocument.title} (Split)" }
            .take(120)
        val safeBaseFileName = cleanTitle
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_')
            .ifBlank { "split_document" }
        val newOriginalFileName = "$safeBaseFileName.pdf"

        try {
            var selectedPagesCount = 0

            val sourceMemory = MemoryUsageSetting
                .setupMixed(PDFBOX_IN_MEMORY_CACHE_BYTES)
                .setTempDir(pdfTempDir)
            var sourcePdf: PDDocument? = null
            var outputPdf: PDDocument? = null

            try {
                sourcePdf = PDDocument.load(sourceFile, sourceMemory)
                val actualPageCount = sourcePdf.numberOfPages
                val parsed = PdfPageRangeParser.parse(
                    input = rangeInput,
                    totalPages = actualPageCount,
                    maxPages = maxPages
                )
                if (parsed is PdfPageRangeResult.Invalid) {
                    return@withContext PdfSplitOutcome.Error(parsed.message)
                }

                val pagesToCopy = (parsed as PdfPageRangeResult.Valid).pages
                selectedPagesCount = pagesToCopy.size

                outputPdf = PDDocument()
                pagesToCopy.forEachIndexed { idx, oneBasedPage ->
                    coroutineContext.ensureActive()
                    onProgress(PdfSplitStage.COPYING_PAGES, idx + 1, pagesToCopy.size)
                    val importedSourcePage = sourcePdf.getPage(oneBasedPage - 1)
                    outputPdf.importPage(importedSourcePage)
                }

                coroutineContext.ensureActive()
                // Save while sourcePdf is still open so imported page streams stay valid.
                outputPdf.save(targetFile)
            } finally {
                runCatching { outputPdf?.close() }
                runCatching { sourcePdf?.close() }
            }

            if (!targetFile.exists() || targetFile.length() <= 0L) {
                targetFile.delete()
                return@withContext PdfSplitOutcome.Error("Failed to create the split PDF file.")
            }

            val extractMemory = MemoryUsageSetting
                .setupMixed(PDFBOX_IN_MEMORY_CACHE_BYTES)
                .setTempDir(pdfTempDir)
            val extractedPages = mutableListOf<DocumentPageEntity>()
            var splitDocPdf: PDDocument? = null
            val finalPageCount: Int
            try {
                splitDocPdf = PDDocument.load(targetFile, extractMemory)
                finalPageCount = splitDocPdf.numberOfPages.coerceAtLeast(selectedPagesCount)
                val stripper = PDFTextStripper()
                for (pageNumber in 1..finalPageCount) {
                    coroutineContext.ensureActive()
                    onProgress(PdfSplitStage.INDEXING_PAGES, pageNumber, finalPageCount)
                    stripper.startPage = pageNumber
                    stripper.endPage = pageNumber
                    val rawText = stripper.getText(splitDocPdf).orEmpty().trim()
                    extractedPages.add(
                        DocumentPageEntity(
                            documentId = newDocId,
                            pageNumber = pageNumber,
                            text = rawText
                        )
                    )
                }
            } finally {
                runCatching { splitDocPdf?.close() }
            }

            val totalChars = extractedPages.sumOf { it.text.length }
            val hasText = extractedPages.any { it.text.isNotBlank() }
            val pagesToPersist = if (hasText) extractedPages else emptyList()
            val newDocEntity = DocumentEntity(
                id = newDocId,
                title = cleanTitle,
                originalFileName = newOriginalFileName,
                storedFileName = newStoredFileName,
                mimeType = PDF_MIME,
                subjectTrackId = sourceDocument.subjectTrackId,
                pageCount = finalPageCount,
                characterCount = if (hasText) totalChars else 0,
                fileSizeBytes = targetFile.length(),
                hasExtractableText = hasText,
                importedAt = System.currentTimeMillis()
            )
            db.documentDao().insertDocumentWithPages(newDocEntity, pagesToPersist)

            PdfSplitOutcome.Success(
                document = newDocEntity,
                message = "Saved \"$cleanTitle\" ($finalPageCount ${if (finalPageCount == 1) "page" else "pages"})."
            )
        } catch (ce: CancellationException) {
            if (targetFile.exists()) {
                targetFile.delete()
            }
            throw ce
        } catch (t: Throwable) {
            if (targetFile.exists()) {
                targetFile.delete()
            }
            PdfSplitOutcome.Error(
                "Could not split PDF (${t.localizedMessage ?: "unexpected PDF error"})."
            )
        }
    }
}
