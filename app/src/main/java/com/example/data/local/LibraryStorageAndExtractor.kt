package com.example.data.local

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.LibraryDocFormat
import com.example.data.model.LibrarySearchResult
import com.example.data.model.MAX_LIBRARY_FILE_BYTES
import com.example.data.model.SCANNED_PDF_WARNING_MESSAGE
import com.example.data.model.SUBJECT_OTHER_ID
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

sealed interface LibraryImportOutcome {
    data class Success(val document: DocumentEntity, val message: String) : LibraryImportOutcome
    data class ScannedPdf(val document: DocumentEntity, val message: String) : LibraryImportOutcome
    data class Error(val message: String) : LibraryImportOutcome
}

object LibraryStorageAndExtractor {
    private const val LIBRARY_DIR_NAME = "library"
    private const val TEXT_PAGE_TARGET_CHARS = 3000

    @Volatile
    private var pdfBoxInitialized = false

    fun getLibraryDir(context: Context): File {
        val dir = File(context.filesDir, LIBRARY_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun resolveStoredFile(context: Context, storedFileName: String): File {
        val safeName = File(storedFileName).name
        return File(getLibraryDir(context), safeName)
    }

    fun deleteStoredFile(context: Context, storedFileName: String): Boolean {
        val file = resolveStoredFile(context, storedFileName)
        return if (file.exists()) file.delete() else true
    }

    fun ensurePdfBoxInitialized(context: Context) {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    pdfBoxInitialized = true
                }
            }
        }
    }

    fun detectSupportedFormat(displayName: String?, mimeType: String?): LibraryDocFormat? {
        val ext = displayName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        when (ext) {
            "pdf" -> return LibraryDocFormat.PDF
            "txt" -> return LibraryDocFormat.TXT
            "md", "markdown" -> return LibraryDocFormat.MD
            else -> if (ext.isNotEmpty() && ext !in setOf("pdf", "txt", "md", "markdown")) {
                // Explicit unsupported extension (e.g., .docx, .jpg, .zip) must be rejected
                // unless MIME clearly overrides, which doesn't happen for binary office docs.
                return null
            }
        }
        return when (mimeType?.substringBefore(';')?.trim()?.lowercase()) {
            "application/pdf" -> LibraryDocFormat.PDF
            "text/plain" -> LibraryDocFormat.TXT
            "text/markdown", "text/x-markdown" -> LibraryDocFormat.MD
            else -> null
        }
    }

    suspend fun importDocumentFromUri(
        context: Context,
        db: MedMasteryDatabase,
        uri: Uri,
        subjectTrackId: String = SUBJECT_OTHER_ID,
        onCopying: (String) -> Unit = {},
        onExtractingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): LibraryImportOutcome = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val meta = queryUriMetadata(resolver, uri)
        val rawName = meta.displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "document"
        val mimeType = resolver.getType(uri)

        val format = detectSupportedFormat(rawName, mimeType)
            ?: return@withContext LibraryImportOutcome.Error(
                "Unsupported file type. Only PDF, TXT, and MD files are supported."
            )

        // Check file size BEFORE copying into filesDir/library/
        val knownSize = meta.sizeBytes
        if (knownSize != null && knownSize > MAX_LIBRARY_FILE_BYTES) {
            return@withContext LibraryImportOutcome.Error(
                "File exceeds the 50 MB limit and was not imported."
            )
        }

        val cleanDisplayName = sanitizeFileName(rawName, format.ext)
        val title = cleanDisplayName.substringBeforeLast('.').ifBlank { "Untitled Document" }
        val documentId = "doc_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val storedFileName = "${documentId}.${format.ext}"
        val targetFile = resolveStoredFile(context, storedFileName)

        onCopying(cleanDisplayName)

        // Stream copy into private storage while enforcing 50 MB cap
        val copiedBytes: Long
        try {
            copiedBytes = copyUriWithLimit(resolver, uri, targetFile, MAX_LIBRARY_FILE_BYTES)
        } catch (ce: CancellationException) {
            targetFile.delete()
            throw ce
        } catch (tooLarge: FileTooLargeException) {
            targetFile.delete()
            return@withContext LibraryImportOutcome.Error(
                tooLarge.message ?: "File exceeds the 50 MB limit and was not imported."
            )
        } catch (e: Exception) {
            targetFile.delete()
            return@withContext LibraryImportOutcome.Error(
                "Could not copy selected file: ${e.localizedMessage ?: "I/O error"}"
            )
        }

        // Extract text & store DocumentEntity + DocumentPageEntity rows
        extractAndPersistStoredFile(
            context = context,
            db = db,
            documentId = documentId,
            title = title,
            originalFileName = cleanDisplayName,
            storedFileName = storedFileName,
            storedFile = targetFile,
            format = format,
            subjectTrackId = subjectTrackId,
            fileSizeBytes = copiedBytes,
            onExtractingProgress = onExtractingProgress
        )
    }

    suspend fun extractAndPersistStoredFile(
        context: Context,
        db: MedMasteryDatabase,
        documentId: String,
        title: String,
        originalFileName: String,
        storedFileName: String,
        storedFile: File,
        format: LibraryDocFormat,
        subjectTrackId: String = SUBJECT_OTHER_ID,
        fileSizeBytes: Long = storedFile.length(),
        onExtractingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): LibraryImportOutcome = withContext(Dispatchers.IO) {
        try {
            when (format) {
                LibraryDocFormat.PDF -> {
                    ensurePdfBoxInitialized(context)
                    var pdDocument: PDDocument? = null
                    val extractedPages = mutableListOf<DocumentPageEntity>()
                    val totalPages: Int
                    try {
                        pdDocument = PDDocument.load(storedFile)
                        totalPages = pdDocument.numberOfPages
                        if (totalPages <= 0) {
                            storedFile.delete()
                            return@withContext LibraryImportOutcome.Error(
                                "This PDF has no pages. The copy was removed."
                            )
                        }
                        val stripper = PDFTextStripper()
                        for (pageNum in 1..totalPages) {
                            coroutineContext.ensureActive()
                            onExtractingProgress(pageNum, totalPages)
                            stripper.startPage = pageNum
                            stripper.endPage = pageNum
                            val rawText = stripper.getText(pdDocument).orEmpty().trim()
                            extractedPages.add(
                                DocumentPageEntity(
                                    documentId = documentId,
                                    pageNumber = pageNum,
                                    text = rawText
                                )
                            )
                        }
                    } finally {
                        runCatching { pdDocument?.close() }
                    }

                    val hasText = extractedPages.any { it.text.isNotBlank() }
                    val totalChars = extractedPages.sumOf { it.text.length }
                    val docEntity = DocumentEntity(
                        id = documentId,
                        title = title,
                        originalFileName = originalFileName,
                        storedFileName = storedFileName,
                        mimeType = format.canonicalMime,
                        subjectTrackId = subjectTrackId,
                        pageCount = totalPages,
                        characterCount = totalChars,
                        fileSizeBytes = fileSizeBytes,
                        hasExtractableText = hasText,
                        importedAt = System.currentTimeMillis()
                    )

                    if (!hasText) {
                        // Scanned PDF: save the document record without text pages & notify user
                        db.documentDao().insertDocumentWithPages(docEntity, emptyList())
                        LibraryImportOutcome.ScannedPdf(
                            document = docEntity,
                            message = SCANNED_PDF_WARNING_MESSAGE
                        )
                    } else {
                        db.documentDao().insertDocumentWithPages(docEntity, extractedPages)
                        LibraryImportOutcome.Success(
                            document = docEntity,
                            message = "Imported \"$title\" ($totalPages pages)."
                        )
                    }
                }

                LibraryDocFormat.TXT, LibraryDocFormat.MD -> {
                    val content = storedFile.readText(Charsets.UTF_8)
                    val chunks = splitTextIntoPages(content, TEXT_PAGE_TARGET_CHARS)
                    val totalPages = chunks.size.coerceAtLeast(1)
                    val pageEntities = if (content.isBlank()) {
                        onExtractingProgress(1, 1)
                        emptyList()
                    } else {
                        chunks.mapIndexed { index, chunk ->
                            coroutineContext.ensureActive()
                            onExtractingProgress(index + 1, totalPages)
                            DocumentPageEntity(
                                documentId = documentId,
                                pageNumber = index + 1,
                                text = chunk
                            )
                        }
                    }
                    val totalChars = pageEntities.sumOf { it.text.length }
                    val hasText = totalChars > 0
                    val docEntity = DocumentEntity(
                        id = documentId,
                        title = title,
                        originalFileName = originalFileName,
                        storedFileName = storedFileName,
                        mimeType = format.canonicalMime,
                        subjectTrackId = subjectTrackId,
                        pageCount = totalPages,
                        characterCount = totalChars,
                        fileSizeBytes = fileSizeBytes,
                        hasExtractableText = hasText,
                        importedAt = System.currentTimeMillis()
                    )
                    db.documentDao().insertDocumentWithPages(docEntity, pageEntities)
                    LibraryImportOutcome.Success(
                        document = docEntity,
                        message = "Imported \"$title\" ($totalPages ${if (totalPages == 1) "page" else "pages"})."
                    )
                }
            }
        } catch (ce: CancellationException) {
            storedFile.delete()
            throw ce
        } catch (e: Throwable) {
            storedFile.delete()
            LibraryImportOutcome.Error(
                "Text extraction failed (${e.localizedMessage ?: "unreadable or protected file"}). Partial copy removed."
            )
        }
    }

    fun splitTextIntoPages(text: String, targetChars: Int = TEXT_PAGE_TARGET_CHARS): List<String> {
        val normalized = text.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return emptyList()
        if (normalized.length <= targetChars) return listOf(normalized)

        val pages = mutableListOf<String>()
        var start = 0
        val len = normalized.length
        while (start < len) {
            val remaining = len - start
            if (remaining <= targetChars) {
                val tail = normalized.substring(start).trim()
                if (tail.isNotEmpty()) pages.add(tail)
                break
            }
            val hardEnd = start + targetChars
            val minSplit = start + (targetChars * 2) / 3
            var splitPos = normalized.lastIndexOf("\n\n", hardEnd)
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf('\n', hardEnd)
            }
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf(' ', hardEnd)
            }
            if (splitPos <= start) {
                splitPos = hardEnd
            }
            val chunk = normalized.substring(start, splitPos).trim()
            if (chunk.isNotEmpty()) {
                pages.add(chunk)
            }
            start = splitPos
            while (start < len && normalized[start].isWhitespace()) {
                start++
            }
        }
        return pages
    }

    fun buildMatchSnippet(pageText: String, query: String, radius: Int = 60): String {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() || pageText.isBlank()) return ""
        val idx = pageText.indexOf(trimmedQuery, ignoreCase = true)
        if (idx < 0) {
            return pageText.replace(Regex("\\s+"), " ").trim().take(120)
        }
        val start = (idx - radius).coerceAtLeast(0)
        val end = (idx + trimmedQuery.length + radius).coerceAtMost(pageText.length)
        val rawWindow = pageText.substring(start, end)
            .replace(Regex("\\s+"), " ")
            .trim()
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < pageText.length) "…" else ""
        return "$prefix$rawWindow$suffix"
    }

    fun toSearchResults(rows: List<DocumentSearchRow>, query: String): List<LibrarySearchResult> {
        return rows.map { row ->
            LibrarySearchResult(
                documentId = row.documentId,
                documentTitle = row.documentTitle,
                subjectTrackId = row.subjectTrackId,
                pageNumber = row.pageNumber,
                snippet = buildMatchSnippet(row.pageText, query)
            )
        }
    }

    private data class UriMetadata(
        val displayName: String?,
        val sizeBytes: Long?
    )

    private class FileTooLargeException(message: String) : Exception(message)

    private fun queryUriMetadata(resolver: ContentResolver, uri: Uri): UriMetadata {
        var name: String? = null
        var size: Long? = null
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        val valSize = cursor.getLong(sizeIdx)
                        if (valSize >= 0L) size = valSize
                    }
                }
            }
        }
        if (size == null) {
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length >= 0L) {
                        size = afd.length
                    }
                }
            }
        }
        return UriMetadata(displayName = name, sizeBytes = size)
    }

    private fun copyUriWithLimit(
        resolver: ContentResolver,
        uri: Uri,
        destFile: File,
        maxBytes: Long
    ): Long {
        val input = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open selected file stream.")
        var total = 0L
        input.use { inStream ->
            FileOutputStream(destFile).use { outStream ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = inStream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw FileTooLargeException("File exceeds the 50 MB limit and was not imported.")
                    }
                    outStream.write(buffer, 0, read)
                }
                outStream.flush()
            }
        }
        return total
    }

    private fun sanitizeFileName(rawName: String, fallbackExt: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        return if (base.isBlank()) "document.$fallbackExt" else base
    }
}
