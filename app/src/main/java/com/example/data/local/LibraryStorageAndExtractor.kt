package com.example.data.local

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.IncompleteLibraryImportCheckpoint
import com.example.data.model.LARGE_LIBRARY_FILE_THRESHOLD_BYTES
import com.example.data.model.LibraryDocFormat
import com.example.data.model.LibrarySearchResult
import com.example.data.model.MAX_LIBRARY_FILE_BYTES
import com.example.data.model.PdfConversionQuality
import com.example.data.model.PdfConversionResultSummary
import com.example.data.model.PdfImportStorageMode
import com.example.data.model.PendingLargeLibraryImport
import com.example.data.model.PendingPdfImportOptions
import com.example.data.model.SCANNED_PDF_WARNING_MESSAGE
import com.example.data.model.SUBJECT_OTHER_ID
import com.example.data.model.estimateLibraryImportTimeText
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

sealed interface LibraryImportOutcome {
    data class Success(
        val document: DocumentEntity,
        val message: String,
        val conversionSummary: PdfConversionResultSummary? = null
    ) : LibraryImportOutcome

    data class ScannedPdf(
        val document: DocumentEntity,
        val message: String,
        val conversionSummary: PdfConversionResultSummary? = null
    ) : LibraryImportOutcome

    data class Incomplete(
        val checkpoint: IncompleteLibraryImportCheckpoint,
        val message: String
    ) : LibraryImportOutcome

    data class Error(val message: String) : LibraryImportOutcome
}

sealed interface LibraryUriInspection {
    data class Ready(
        val fileName: String,
        val format: LibraryDocFormat,
        val knownSizeBytes: Long?
    ) : LibraryUriInspection

    data class RequiresPdfImportChoice(
        val pending: PendingPdfImportOptions
    ) : LibraryUriInspection

    data class RequiresLargeFileConfirmation(
        val pending: PendingLargeLibraryImport,
        val format: LibraryDocFormat
    ) : LibraryUriInspection

    data class Rejected(val message: String) : LibraryUriInspection
}

object LibraryStorageAndExtractor {
    private const val LIBRARY_DIR_NAME = "library"
    private const val PDFBOX_TEMP_DIR_NAME = "pdfbox_temp"
    private const val TEXT_PAGE_TARGET_CHARS = 3000
    private const val COPY_BUFFER_BYTES = 64 * 1024 // 64 KB chunks
    private const val COPY_PROGRESS_NOTIFY_INTERVAL_BYTES = 256L * 1024L
    private const val PDFBOX_IN_MEMORY_CACHE_BYTES = 4L * 1024L * 1024L // 4 MB RAM, spill rest to disk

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

    suspend fun inspectUriForImport(
        context: Context,
        uri: Uri,
        subjectTrackId: String = SUBJECT_OTHER_ID
    ): LibraryUriInspection = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val meta = queryUriMetadata(resolver, uri)
        val rawName = meta.displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "document"
        val mimeType = resolver.getType(uri)

        val format = detectSupportedFormat(rawName, mimeType)
            ?: return@withContext LibraryUriInspection.Rejected(
                "Unsupported file type. Only PDF, TXT, and MD files are supported."
            )

        val cleanDisplayName = sanitizeFileName(rawName, format.ext)
        val knownSize = meta.sizeBytes
        if (knownSize != null && knownSize > MAX_LIBRARY_FILE_BYTES) {
            return@withContext LibraryUriInspection.Rejected(
                "File exceeds the 250 MB limit and was not imported."
            )
        }

        if (knownSize != null && knownSize > LARGE_LIBRARY_FILE_THRESHOLD_BYTES) {
            return@withContext LibraryUriInspection.RequiresLargeFileConfirmation(
                pending = PendingLargeLibraryImport(
                    uri = uri,
                    fileName = cleanDisplayName,
                    fileSizeBytes = knownSize,
                    estimatedImportTime = estimateLibraryImportTimeText(knownSize),
                    subjectTrackId = subjectTrackId
                ),
                format = format
            )
        }

        if (format == LibraryDocFormat.PDF) {
            return@withContext LibraryUriInspection.RequiresPdfImportChoice(
                pending = PendingPdfImportOptions(
                    uri = uri,
                    fileName = cleanDisplayName,
                    fileSizeBytes = knownSize,
                    estimatedImportTime = knownSize?.let { estimateLibraryImportTimeText(it) },
                    isLargeFile = false,
                    subjectTrackId = subjectTrackId
                )
            )
        }

        LibraryUriInspection.Ready(
            fileName = cleanDisplayName,
            format = format,
            knownSizeBytes = knownSize
        )
    }

    suspend fun importDocumentFromUri(
        context: Context,
        db: MedMasteryDatabase,
        uri: Uri,
        subjectTrackId: String = SUBJECT_OTHER_ID,
        storageMode: PdfImportStorageMode = PdfImportStorageMode.KEEP_ORIGINAL,
        quality: PdfConversionQuality = PdfConversionQuality.STANDARD,
        onCopying: (String) -> Unit = {},
        onCopyProgress: (copiedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        onExtractingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        onConvertingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        pdfSessionFactory: (Context, String) -> Result<PdfDocumentSession> = AndroidPdfDocumentSession::openFromLibrary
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
                "File exceeds the 250 MB limit and was not imported."
            )
        }

        val cleanDisplayName = sanitizeFileName(rawName, format.ext)
        val title = cleanDisplayName.substringBeforeLast('.').ifBlank { "Untitled Document" }
        val documentId = "doc_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val storedFileName = "${documentId}.${format.ext}"
        val targetFile = resolveStoredFile(context, storedFileName)

        onCopying(cleanDisplayName)

        // Stream copy into private storage in chunks while enforcing 250 MB cap
        val copiedBytes = when (
            val copyResult = copyUriStreamToLibrary(
                context = context,
                uri = uri,
                targetFile = targetFile,
                knownSizeBytes = knownSize,
                onCopyProgress = onCopyProgress
            )
        ) {
            is LibraryCopyResult.Success -> copyResult.copiedBytes
            is LibraryCopyResult.Error -> return@withContext LibraryImportOutcome.Error(copyResult.message)
        }

        // Extract text incrementally & store DocumentEntity + DocumentPageEntity rows (+ optional WebP pages)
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
            storageMode = storageMode,
            quality = quality,
            onExtractingProgress = onExtractingProgress,
            onConvertingProgress = onConvertingProgress,
            pdfSessionFactory = pdfSessionFactory
        )
    }

    internal sealed interface LibraryCopyResult {
        data class Success(val copiedBytes: Long) : LibraryCopyResult
        data class Error(val message: String) : LibraryCopyResult
    }

    internal suspend fun copyUriStreamToLibrary(
        context: Context,
        uri: Uri,
        targetFile: File,
        knownSizeBytes: Long? = null,
        onCopyProgress: (copiedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): LibraryCopyResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        if (knownSizeBytes != null && knownSizeBytes > MAX_LIBRARY_FILE_BYTES) {
            return@withContext LibraryCopyResult.Error("File exceeds the 250 MB limit and was not imported.")
        }
        try {
            val copied = copyUriWithLimit(
                resolver = resolver,
                uri = uri,
                destFile = targetFile,
                maxBytes = MAX_LIBRARY_FILE_BYTES,
                knownTotalBytes = knownSizeBytes ?: 0L,
                onProgress = onCopyProgress
            )
            LibraryCopyResult.Success(copied)
        } catch (ce: CancellationException) {
            targetFile.delete()
            throw ce
        } catch (tooLarge: FileTooLargeException) {
            targetFile.delete()
            LibraryCopyResult.Error(
                tooLarge.message ?: "File exceeds the 250 MB limit and was not imported."
            )
        } catch (e: Exception) {
            targetFile.delete()
            LibraryCopyResult.Error(
                "Could not copy selected file: ${e.localizedMessage ?: "I/O error"}"
            )
        }
    }

    suspend fun resumeIncompletePdfImport(
        context: Context,
        db: MedMasteryDatabase,
        checkpoint: IncompleteLibraryImportCheckpoint,
        onExtractingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): LibraryImportOutcome = withContext(Dispatchers.IO) {
        val storedFile = resolveStoredFile(context, checkpoint.storedFileName)
        if (!storedFile.exists() || !storedFile.isFile) {
            LibraryImportCheckpointPrefs.clear(context)
            return@withContext LibraryImportOutcome.Error(
                "The interrupted PDF copy for \"${checkpoint.title}\" is no longer available."
            )
        }
        extractAndPersistStoredFile(
            context = context,
            db = db,
            documentId = checkpoint.documentId,
            title = checkpoint.title,
            originalFileName = checkpoint.originalFileName,
            storedFileName = checkpoint.storedFileName,
            storedFile = storedFile,
            format = LibraryDocFormat.PDF,
            subjectTrackId = checkpoint.subjectTrackId,
            fileSizeBytes = checkpoint.fileSizeBytes.takeIf { it > 0L } ?: storedFile.length(),
            startFromPage = (checkpoint.lastSavedPage + 1).coerceAtLeast(1),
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
        startFromPage: Int = 1,
        storageMode: PdfImportStorageMode = PdfImportStorageMode.KEEP_ORIGINAL,
        quality: PdfConversionQuality = PdfConversionQuality.STANDARD,
        onExtractingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        onConvertingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        pdfSessionFactory: (Context, String) -> Result<PdfDocumentSession> = AndroidPdfDocumentSession::openFromLibrary
    ): LibraryImportOutcome = withContext(Dispatchers.IO) {
        var extractionStarted = false
        var conversionStarted = false
        var activeCheckpoint: IncompleteLibraryImportCheckpoint? = null
        var insertedDocumentCreatedNow = false

        try {
            when (format) {
                LibraryDocFormat.PDF -> {
                    ensurePdfBoxInitialized(context)
                    var pdDocument: PDDocument? = null
                    val totalPages: Int
                    val pdfTempDir = File(context.cacheDir, PDFBOX_TEMP_DIR_NAME).apply {
                        if (!exists()) mkdirs()
                    }
                    try {
                        val memoryUsageSetting = MemoryUsageSetting
                            .setupMixed(PDFBOX_IN_MEMORY_CACHE_BYTES)
                            .setTempDir(pdfTempDir)
                        pdDocument = PDDocument.load(storedFile, memoryUsageSetting)
                        totalPages = pdDocument.numberOfPages
                        if (totalPages <= 0) {
                            storedFile.delete()
                            LibraryImportCheckpointPrefs.clear(context)
                            return@withContext LibraryImportOutcome.Error(
                                "This PDF has no pages. The copy was removed."
                            )
                        }

                        val existingDoc = db.documentDao().getDocumentById(documentId)
                        if (existingDoc == null) {
                            val initialDoc = DocumentEntity(
                                id = documentId,
                                title = title,
                                originalFileName = originalFileName,
                                storedFileName = storedFileName,
                                mimeType = format.canonicalMime,
                                subjectTrackId = subjectTrackId,
                                pageCount = totalPages,
                                characterCount = 0,
                                fileSizeBytes = fileSizeBytes,
                                hasExtractableText = false,
                                importedAt = System.currentTimeMillis()
                            )
                            db.documentDao().insertDocument(initialDoc)
                            insertedDocumentCreatedNow = true
                        }

                        val dbMaxPage = db.documentDao().getMaxPageNumberForDocument(documentId)
                        val effectiveStartPage = maxOf(startFromPage, dbMaxPage + 1).coerceAtLeast(1)

                        var checkpoint = IncompleteLibraryImportCheckpoint(
                            documentId = documentId,
                            title = title,
                            originalFileName = originalFileName,
                            storedFileName = storedFileName,
                            mimeType = format.canonicalMime,
                            subjectTrackId = subjectTrackId,
                            fileSizeBytes = fileSizeBytes,
                            totalPages = totalPages,
                            lastSavedPage = (effectiveStartPage - 1).coerceIn(0, totalPages)
                        )
                        activeCheckpoint = checkpoint
                        LibraryImportCheckpointPrefs.save(context, checkpoint, synchronous = true)
                        extractionStarted = true

                        if (effectiveStartPage <= totalPages) {
                            val stripper = PDFTextStripper()
                            for (pageNum in effectiveStartPage..totalPages) {
                                coroutineContext.ensureActive()
                                onExtractingProgress(pageNum, totalPages)
                                stripper.startPage = pageNum
                                stripper.endPage = pageNum
                                val rawText = stripper.getText(pdDocument).orEmpty().trim()
                                db.documentDao().saveExtractedPageIncremental(
                                    DocumentPageEntity(
                                        documentId = documentId,
                                        pageNumber = pageNum,
                                        text = rawText
                                    )
                                )
                                checkpoint = checkpoint.copy(lastSavedPage = pageNum)
                                activeCheckpoint = checkpoint
                                LibraryImportCheckpointPrefs.save(context, checkpoint)

                                if (pageNum % 25 == 0) {
                                    val partialChars = db.documentDao().getTotalCharacterCountForDocument(documentId)
                                    val partialHasText = db.documentDao().hasExtractableTextForDocument(documentId)
                                    db.documentDao().updateDocumentExtractionStats(
                                        id = documentId,
                                        pageCount = totalPages,
                                        characterCount = partialChars,
                                        hasExtractableText = partialHasText
                                    )
                                }
                            }
                        }
                    } finally {
                        runCatching { pdDocument?.close() }
                    }

                    val totalChars = db.documentDao().getTotalCharacterCountForDocument(documentId)
                    val hasText = db.documentDao().hasExtractableTextForDocument(documentId)
                    if (!hasText) {
                        db.documentDao().deletePagesForDocument(documentId)
                        db.documentDao().updateDocumentExtractionStats(
                            id = documentId,
                            pageCount = totalPages,
                            characterCount = 0,
                            hasExtractableText = false
                        )
                    } else {
                        db.documentDao().updateDocumentExtractionStats(
                            id = documentId,
                            pageCount = totalPages,
                            characterCount = totalChars,
                            hasExtractableText = true
                        )
                    }

                    LibraryImportCheckpointPrefs.clear(context)
                    var finalDoc = db.documentDao().getDocumentById(documentId)
                        ?: DocumentEntity(
                            id = documentId,
                            title = title,
                            originalFileName = originalFileName,
                            storedFileName = storedFileName,
                            mimeType = format.canonicalMime,
                            subjectTrackId = subjectTrackId,
                            pageCount = totalPages,
                            characterCount = if (hasText) totalChars else 0,
                            fileSizeBytes = fileSizeBytes,
                            hasExtractableText = hasText,
                            importedAt = System.currentTimeMillis()
                        )

                    var conversionSummary: PdfConversionResultSummary? = null
                    if (storageMode == PdfImportStorageMode.STORE_COMPRESSED_PAGES) {
                        conversionStarted = true
                        IncompletePdfConversionPrefs.save(
                            context = context,
                            documentId = documentId,
                            storedFileName = storedFileName,
                            synchronous = true
                        )
                        val conversionOutcome = PdfPageImageStore.convertPdfToWebpPages(
                            context = context,
                            documentId = documentId,
                            storedFileName = storedFileName,
                            expectedPageCount = totalPages,
                            quality = quality,
                            onConvertingProgress = onConvertingProgress,
                            sessionFactory = pdfSessionFactory
                        )
                        when (conversionOutcome) {
                            is PdfPagesConversionOutcome.Failed -> {
                                cleanupAbortedPdfConversion(
                                    context = context,
                                    db = db,
                                    documentId = documentId,
                                    storedFile = storedFile
                                )
                                return@withContext LibraryImportOutcome.Error(conversionOutcome.message)
                            }
                            is PdfPagesConversionOutcome.Success -> {
                                IncompletePdfConversionPrefs.clear(context)
                                val originalBytesOnDisk = if (storedFile.exists()) storedFile.length() else fileSizeBytes
                                val totalTrackedBytes = originalBytesOnDisk + conversionOutcome.storedPagesBytes
                                db.documentDao().updateFileSizeBytes(documentId, totalTrackedBytes)
                                finalDoc = finalDoc.copy(fileSizeBytes = totalTrackedBytes)
                                conversionSummary = PdfConversionResultSummary(
                                    documentId = documentId,
                                    documentTitle = title,
                                    storedPagesBytes = conversionOutcome.storedPagesBytes,
                                    originalPdfBytes = originalBytesOnDisk,
                                    originalPdfExists = storedFile.exists()
                                )
                            }
                        }
                    }

                    if (!hasText) {
                        LibraryImportOutcome.ScannedPdf(
                            document = finalDoc,
                            message = SCANNED_PDF_WARNING_MESSAGE,
                            conversionSummary = conversionSummary
                        )
                    } else {
                        LibraryImportOutcome.Success(
                            document = finalDoc,
                            message = "Imported \"$title\" ($totalPages pages).",
                            conversionSummary = conversionSummary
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
            withContext(NonCancellable) {
                if (conversionStarted) {
                    cleanupAbortedPdfConversion(
                        context = context,
                        db = db,
                        documentId = documentId,
                        storedFile = storedFile
                    )
                } else if (!extractionStarted) {
                    storedFile.delete()
                    if (insertedDocumentCreatedNow) {
                        runCatching { db.documentDao().deleteDocumentById(documentId) }
                    }
                } else {
                    activeCheckpoint?.let { LibraryImportCheckpointPrefs.save(context, it, synchronous = true) }
                }
            }
            throw ce
        } catch (e: Throwable) {
            if (conversionStarted) {
                cleanupAbortedPdfConversion(
                    context = context,
                    db = db,
                    documentId = documentId,
                    storedFile = storedFile
                )
                return@withContext LibraryImportOutcome.Error(PdfPageImageStore.CONVERSION_INCOMPLETE_MESSAGE)
            }
            val savedCheckpoint = activeCheckpoint
            if (extractionStarted && savedCheckpoint != null && savedCheckpoint.lastSavedPage > 0) {
                LibraryImportCheckpointPrefs.save(context, savedCheckpoint, synchronous = true)
                LibraryImportOutcome.Incomplete(
                    checkpoint = savedCheckpoint,
                    message = "Import paused at page ${savedCheckpoint.lastSavedPage} of ${savedCheckpoint.totalPages}: ${e.localizedMessage ?: "interrupted"}"
                )
            } else {
                LibraryImportCheckpointPrefs.clear(context)
                if (insertedDocumentCreatedNow) {
                    runCatching { db.documentDao().deletePagesForDocument(documentId) }
                    runCatching { db.documentDao().deleteDocumentById(documentId) }
                }
                storedFile.delete()
                LibraryImportOutcome.Error(
                    "Text extraction failed (${e.localizedMessage ?: "unreadable or protected file"}). Partial copy removed."
                )
            }
        }
    }

    private suspend fun cleanupAbortedPdfConversion(
        context: Context,
        db: MedMasteryDatabase,
        documentId: String,
        storedFile: File
    ) {
        PdfPageImageStore.deleteDocumentFolder(context, documentId)
        if (storedFile.exists()) {
            storedFile.delete()
        }
        runCatching {
            db.searchIndexDao().deleteLibraryPagesForDocument(documentId)
            db.documentDao().deletePagesForDocument(documentId)
            db.documentDao().deleteDocumentById(documentId)
        }
        LibraryImportCheckpointPrefs.clear(context)
        IncompletePdfConversionPrefs.clear(context)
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

    private suspend fun copyUriWithLimit(
        resolver: ContentResolver,
        uri: Uri,
        destFile: File,
        maxBytes: Long,
        knownTotalBytes: Long,
        onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit
    ): Long {
        val input = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot open selected file stream.")
        var total = 0L
        var lastNotifiedAt = -1L
        input.use { inStream ->
            FileOutputStream(destFile).use { outStream ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = inStream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw FileTooLargeException("File exceeds the 250 MB limit and was not imported.")
                    }
                    outStream.write(buffer, 0, read)
                    if (lastNotifiedAt < 0L || total - lastNotifiedAt >= COPY_PROGRESS_NOTIFY_INTERVAL_BYTES) {
                        onProgress(total, knownTotalBytes)
                        lastNotifiedAt = total
                    }
                }
                outStream.flush()
            }
        }
        if (total != lastNotifiedAt) {
            onProgress(total, if (knownTotalBytes > 0L) knownTotalBytes else total)
        }
        return total
    }

    private fun sanitizeFileName(rawName: String, fallbackExt: String): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        return if (base.isBlank()) "document.$fallbackExt" else base
    }
}
