package com.example.data.local

import android.content.Context
import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import com.github.junrar.exception.UnsupportedRarV5Exception
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

private const val SOURCE_PDFBOX_TEMP_DIR_NAME = "source_pdfbox_temp"
private const val SOURCE_PDFBOX_MEMORY_CACHE_BYTES = 4L * 1024L * 1024L
private const val MAX_ARCHIVE_TEXT_ENTRY_BYTES = 32L * 1024L * 1024L
private val FTS_UPPERCASE_OPERATOR_REGEX = Regex("""\b(AND|OR|NOT|NEAR)\b""")
private val TEXT_ARCHIVE_EXTENSIONS = setOf("txt", "md", "markdown", "json", "csv", "html", "htm")
private val HTML_SCRIPT_STYLE_REGEX = Regex("""<(script|style)\b[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE)

data class SourceIndexingProgress(
    val sourceId: String,
    val sourceName: String,
    val currentPage: Int,
    val totalPages: Int,
    val sourceIndex: Int,
    val totalSources: Int
)

sealed interface SourceIndexOutcome {
    data class Indexed(
        val sourceId: String,
        val pageCount: Int,
        val chunkCount: Int,
        val skippedEntries: List<String> = emptyList()
    ) : SourceIndexOutcome

    data class NeedsOcr(
        val sourceId: String,
        val pageCount: Int
    ) : SourceIndexOutcome

    data class Skipped(
        val sourceId: String,
        val reason: String,
        val skippedEntries: List<String> = emptyList()
    ) : SourceIndexOutcome

    data class Failed(
        val sourceId: String,
        val reason: String
    ) : SourceIndexOutcome
}

class SourceIndexer(
    private val context: Context,
    private val sourceDocumentDao: SourceDocumentDao,
    private val sourceChunkDao: SourceChunkDao,
    private val statusStore: SourceIndexingStatusStore = SourceIndexingStatusStore(context),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun search(query: String, limit: Int = 50): List<SourceChunkSearchHit> =
        withContext(Dispatchers.IO) {
            val matchQuery = buildSafeQuery(query)
            if (matchQuery.isBlank()) return@withContext emptyList()
            sourceChunkDao.search(matchQuery = matchQuery, limit = limit.coerceIn(1, 200))
        }

    suspend fun searchInSource(
        sourceId: String,
        query: String,
        limit: Int = 50
    ): List<SourceChunkSearchHit> = withContext(Dispatchers.IO) {
        val matchQuery = buildSafeQuery(query)
        if (matchQuery.isBlank()) return@withContext emptyList()
        sourceChunkDao.searchInSource(
            sourceId = sourceId,
            matchQuery = matchQuery,
            limit = limit.coerceIn(1, 200)
        )
    }

    private fun buildSafeQuery(rawQuery: String): String {
        val stripped = rawQuery.replace(FTS_UPPERCASE_OPERATOR_REGEX, " ")
        return AppSearchEngine.buildFtsMatchQuery(stripped)
    }

    suspend fun indexAllSources(
        onlyPending: Boolean = true,
        isCancelled: () -> Boolean = { false },
        onProgress: (SourceIndexingProgress) -> Unit = {}
    ): List<SourceIndexOutcome> = withContext(Dispatchers.IO) {
        val allSources = sourceDocumentDao.getAllOnce()
        val targets = if (onlyPending) {
            allSources.filter { source ->
                val rec = statusStore.getRecord(source.id)
                rec == null ||
                    rec.status == SourceIndexingStatus.PENDING ||
                    rec.status == SourceIndexingStatus.CANCELLED ||
                    rec.status == SourceIndexingStatus.FAILED
            }
        } else {
            allSources
        }

        val outcomes = mutableListOf<SourceIndexOutcome>()
        targets.forEachIndexed { idx, source ->
            coroutineContext.ensureActive()
            if (isCancelled()) throw CancellationException("Indexing cancelled")
            outcomes.add(
                indexSource(
                    source = source,
                    sourceIndex = idx + 1,
                    totalSources = targets.size,
                    isCancelled = isCancelled,
                    onProgress = onProgress
                )
            )
        }
        outcomes
    }

    suspend fun indexSourceById(
        sourceId: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (SourceIndexingProgress) -> Unit = {}
    ): SourceIndexOutcome = withContext(Dispatchers.IO) {
        val source = sourceDocumentDao.getById(sourceId)
            ?: return@withContext SourceIndexOutcome.Failed(
                sourceId = sourceId,
                reason = "Source document not found."
            )
        indexSource(
            source = source,
            sourceIndex = 1,
            totalSources = 1,
            isCancelled = isCancelled,
            onProgress = onProgress
        )
    }

    suspend fun indexSource(
        source: SourceDocumentEntity,
        sourceIndex: Int = 1,
        totalSources: Int = 1,
        isCancelled: () -> Boolean = { false },
        onProgress: (SourceIndexingProgress) -> Unit = {}
    ): SourceIndexOutcome = withContext(Dispatchers.IO) {
        val file = File(source.storedPath)
        if (!file.exists() || !file.isFile) {
            val outcome = SourceIndexOutcome.Failed(source.id, "Stored file is missing.")
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.FAILED,
                    updatedAt = clock(),
                    message = outcome.reason
                )
            )
            return@withContext outcome
        }

        if (isMultiPartRarFileName(source.name)) {
            sourceChunkDao.deleteBySourceId(source.id)
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.FAILED,
                    updatedAt = clock(),
                    message = SOURCE_MULTIPART_RAR_MESSAGE
                )
            )
            return@withContext SourceIndexOutcome.Failed(source.id, SOURCE_MULTIPART_RAR_MESSAGE)
        }

        val fileType = classifySourceFile(source.name, source.mimeType)
        statusStore.setRecord(
            SourceIndexRecord(
                sourceId = source.id,
                status = SourceIndexingStatus.INDEXING,
                updatedAt = clock()
            )
        )

        try {
            when (fileType) {
                SourceFileType.PDF -> indexPdf(source, file, sourceIndex, totalSources, isCancelled, onProgress)
                SourceFileType.APKG -> indexApkg(source, file, sourceIndex, totalSources, isCancelled, onProgress)
                SourceFileType.TXT,
                SourceFileType.MD,
                SourceFileType.JSON,
                SourceFileType.CSV -> indexPlainText(source, file, sourceIndex, totalSources, isCancelled, onProgress)
                SourceFileType.DOCX -> indexDocx(source, file, sourceIndex, totalSources, isCancelled, onProgress)
                SourceFileType.ZIP -> indexZip(source, file, sourceIndex, totalSources, isCancelled, onProgress)
                SourceFileType.RAR -> indexRar(source, file, sourceIndex, totalSources, isCancelled, onProgress)
                SourceFileType.PNG,
                SourceFileType.JPG -> markImageNotSearchable(source)
                null -> {
                    val reason = "Unsupported source format."
                    statusStore.setRecord(
                        SourceIndexRecord(
                            sourceId = source.id,
                            status = SourceIndexingStatus.SKIPPED,
                            updatedAt = clock(),
                            message = reason
                        )
                    )
                    SourceIndexOutcome.Skipped(source.id, reason)
                }
            }
        } catch (ce: CancellationException) {
            sourceChunkDao.deleteBySourceId(source.id)
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.CANCELLED,
                    updatedAt = clock(),
                    message = "Indexing cancelled."
                )
            )
            throw ce
        } catch (e: Exception) {
            sourceChunkDao.deleteBySourceId(source.id)
            val msg = e.message?.takeIf { it.isNotBlank() } ?: "Indexing failed."
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.FAILED,
                    updatedAt = clock(),
                    message = msg
                )
            )
            SourceIndexOutcome.Failed(source.id, msg)
        }
    }

    private suspend fun indexPdf(
        source: SourceDocumentEntity,
        file: File,
        sourceIndex: Int,
        totalSources: Int,
        isCancelled: () -> Boolean,
        onProgress: (SourceIndexingProgress) -> Unit
    ): SourceIndexOutcome {
        LibraryStorageAndExtractor.ensurePdfBoxInitialized(context)
        val tempDir = File(context.cacheDir, SOURCE_PDFBOX_TEMP_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
        var pdDocument: PDDocument? = null
        try {
            val memorySetting = MemoryUsageSetting
                .setupMixed(SOURCE_PDFBOX_MEMORY_CACHE_BYTES)
                .setTempDir(tempDir)
            pdDocument = PDDocument.load(file, memorySetting)
            val totalPages = pdDocument.numberOfPages
            if (totalPages <= 0) {
                sourceChunkDao.deleteBySourceId(source.id)
                statusStore.setRecord(
                    SourceIndexRecord(
                        sourceId = source.id,
                        status = SourceIndexingStatus.NEEDS_OCR,
                        statusLabel = SOURCE_NEEDS_OCR_LABEL,
                        pageCount = 0,
                        chunkCount = 0,
                        updatedAt = clock(),
                        message = "No readable text layer found ($SOURCE_NEEDS_OCR_LABEL)."
                    )
                )
                return SourceIndexOutcome.NeedsOcr(source.id, 0)
            }

            sourceChunkDao.deleteBySourceId(source.id)

            val stripper = PDFTextStripper()
            var totalChunks = 0
            var foundAnyText = false

            for (pageNum in 1..totalPages) {
                coroutineContext.ensureActive()
                if (isCancelled()) throw CancellationException("Indexing cancelled")

                onProgress(
                    SourceIndexingProgress(
                        sourceId = source.id,
                        sourceName = source.name,
                        currentPage = pageNum,
                        totalPages = totalPages,
                        sourceIndex = sourceIndex,
                        totalSources = totalSources
                    )
                )

                stripper.startPage = pageNum
                stripper.endPage = pageNum
                val pageText = stripper.getText(pdDocument).orEmpty()
                val chunks = SourceTextChunker.splitPageTextIntoChunks(
                    sourceId = source.id,
                    pageNumber = pageNum,
                    rawText = pageText,
                    targetChars = SOURCE_CHUNK_TARGET_CHARS
                )
                if (chunks.isNotEmpty()) {
                    foundAnyText = true
                    sourceChunkDao.insertAll(chunks)
                    totalChunks += chunks.size
                }
            }

            if (!foundAnyText) {
                sourceChunkDao.deleteBySourceId(source.id)
                statusStore.setRecord(
                    SourceIndexRecord(
                        sourceId = source.id,
                        status = SourceIndexingStatus.NEEDS_OCR,
                        statusLabel = SOURCE_NEEDS_OCR_LABEL,
                        pageCount = totalPages,
                        chunkCount = 0,
                        updatedAt = clock(),
                        message = "No text layer found; marked $SOURCE_NEEDS_OCR_LABEL and skipped."
                    )
                )
                return SourceIndexOutcome.NeedsOcr(source.id, totalPages)
            }

            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.INDEXED,
                    pageCount = totalPages,
                    chunkCount = totalChunks,
                    updatedAt = clock(),
                    message = "Indexed $totalPages ${if (totalPages == 1) "page" else "pages"} ($totalChunks chunks)."
                )
            )
            return SourceIndexOutcome.Indexed(
                sourceId = source.id,
                pageCount = totalPages,
                chunkCount = totalChunks
            )
        } finally {
            runCatching { pdDocument?.close() }
        }
    }

    private suspend fun indexApkg(
        source: SourceDocumentEntity,
        file: File,
        sourceIndex: Int,
        totalSources: Int,
        isCancelled: () -> Boolean,
        onProgress: (SourceIndexingProgress) -> Unit
    ): SourceIndexOutcome {
        val checkCancel = {
            if (isCancelled()) throw CancellationException("Indexing cancelled")
        }
        checkCancel()

        val cacheDir = File(context.cacheDir, "source_apkg_index").apply {
            if (!exists()) mkdirs()
        }

        val outcome = AnkiDeckImporter.parseApkgFile(
            apkgFile = file,
            fileName = source.name,
            cacheDir = cacheDir,
            skipMedia = true,
            cancellationCheck = checkCancel
        )
        if (outcome is AnkiDeckParseOutcome.Error) {
            sourceChunkDao.deleteBySourceId(source.id)
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.FAILED,
                    updatedAt = clock(),
                    message = outcome.exactError.ifBlank { outcome.message }
                )
            )
            return SourceIndexOutcome.Failed(source.id, outcome.message)
        }

        val draft = (outcome as AnkiDeckParseOutcome.Success).draft
        val totalCards = draft.totalCardCount.coerceAtLeast(1)
        sourceChunkDao.deleteBySourceId(source.id)

        var processedCards = 0
        var pageNumber = 1
        var totalChunks = 0
        val chunkBuffer = StringBuilder()
        var chunkPageStart = 1
        var chunkIndex = 0
        val pendingInsert = mutableListOf<SourceChunkEntity>()

        suspend fun flushBuffer() {
            val text = chunkBuffer.toString().trim()
            if (text.isEmpty()) return
            val pieces = SourceTextChunker.splitPageTextIntoChunks(
                sourceId = source.id,
                pageNumber = chunkPageStart,
                rawText = text,
                targetChars = SOURCE_CHUNK_TARGET_CHARS,
                startChunkIndex = chunkIndex
            )
            pendingInsert.addAll(pieces)
            totalChunks += pieces.size
            chunkIndex += pieces.size
            chunkBuffer.setLength(0)
            if (pendingInsert.size >= 100) {
                sourceChunkDao.insertAll(pendingInsert.toList())
                pendingInsert.clear()
            }
        }

        try {
            AnkiDeckImporter.streamAnkiCardBatches(
                draft = draft,
                batchSize = 250
            ) { batch ->
                for (card in batch) {
                    coroutineContext.ensureActive()
                    checkCancel()

                    processedCards++
                    val cleanFront = AppSearchEngine.cleanAnkiMarkup(card.front, preserveNewlines = false)
                    val cleanBack = AppSearchEngine.cleanAnkiMarkup(card.back, preserveNewlines = false)
                    val cleanTags = AppSearchEngine.cleanAnkiMarkup(card.extra, preserveNewlines = false)
                    val formatted = buildString {
                        if (cleanFront.isNotEmpty()) append(cleanFront)
                        if (cleanBack.isNotEmpty()) {
                            if (isNotEmpty()) append(" — ")
                            append(cleanBack)
                        }
                        if (cleanTags.isNotEmpty()) {
                            if (isNotEmpty()) {
                                append(" [").append(cleanTags).append(']')
                            } else {
                                append(cleanTags)
                            }
                        }
                    }.trim()

                    if (formatted.isNotEmpty()) {
                        if (chunkBuffer.isNotEmpty() &&
                            chunkBuffer.length + formatted.length + 1 > SOURCE_CHUNK_TARGET_CHARS
                        ) {
                            flushBuffer()
                            pageNumber++
                            chunkPageStart = pageNumber
                        } else if (chunkBuffer.isEmpty()) {
                            chunkPageStart = pageNumber
                        }
                        if (chunkBuffer.isNotEmpty()) chunkBuffer.append('\n')
                        chunkBuffer.append(formatted)
                    }

                    if (processedCards == 1 || processedCards == totalCards || processedCards % 25 == 0) {
                        onProgress(
                            SourceIndexingProgress(
                                sourceId = source.id,
                                sourceName = source.name,
                                currentPage = processedCards,
                                totalPages = totalCards,
                                sourceIndex = sourceIndex,
                                totalSources = totalSources
                            )
                        )
                    }
                }
            }
            flushBuffer()
            if (pendingInsert.isNotEmpty()) {
                sourceChunkDao.insertAll(pendingInsert.toList())
                pendingInsert.clear()
            }
        } finally {
            AnkiDeckMediaStore.deleteStagedDir(draft.stagedMediaDir)
        }

        if (totalChunks == 0) {
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.SKIPPED,
                    pageCount = processedCards,
                    chunkCount = 0,
                    updatedAt = clock(),
                    message = "No readable card text found in APKG."
                )
            )
            return SourceIndexOutcome.Skipped(source.id, "No readable card text found in APKG.")
        }

        statusStore.setRecord(
            SourceIndexRecord(
                sourceId = source.id,
                status = SourceIndexingStatus.INDEXED,
                pageCount = processedCards,
                chunkCount = totalChunks,
                updatedAt = clock(),
                message = "Indexed $processedCards cards ($totalChunks chunks, media skipped)."
            )
        )
        return SourceIndexOutcome.Indexed(
            sourceId = source.id,
            pageCount = processedCards,
            chunkCount = totalChunks
        )
    }

    private suspend fun indexPlainText(
        source: SourceDocumentEntity,
        file: File,
        sourceIndex: Int,
        totalSources: Int,
        isCancelled: () -> Boolean,
        onProgress: (SourceIndexingProgress) -> Unit
    ): SourceIndexOutcome {
        sourceChunkDao.deleteBySourceId(source.id)

        var totalPages = 0
        var totalChunks = 0
        val blockBuilder = StringBuilder()
        val flushThresholdChars = SOURCE_PAGE_TARGET_CHARS * 4
        var firstRead = true

        suspend fun flushBlock(text: String) {
            val pages = SourceTextChunker.splitTextIntoLogicalPages(
                rawText = text,
                pageTargetChars = SOURCE_PAGE_TARGET_CHARS
            )
            if (pages.isEmpty()) return
            val batchChunks = mutableListOf<SourceChunkEntity>()
            for (pageText in pages) {
                coroutineContext.ensureActive()
                if (isCancelled()) throw CancellationException("Indexing cancelled")
                totalPages++
                onProgress(
                    SourceIndexingProgress(
                        sourceId = source.id,
                        sourceName = source.name,
                        currentPage = totalPages,
                        totalPages = totalPages,
                        sourceIndex = sourceIndex,
                        totalSources = totalSources
                    )
                )
                val pieces = SourceTextChunker.splitPageTextIntoChunks(
                    sourceId = source.id,
                    pageNumber = totalPages,
                    rawText = pageText,
                    targetChars = SOURCE_CHUNK_TARGET_CHARS
                )
                batchChunks.addAll(pieces)
                totalChunks += pieces.size
                if (batchChunks.size >= 100) {
                    sourceChunkDao.insertAll(batchChunks.toList())
                    batchChunks.clear()
                }
            }
            if (batchChunks.isNotEmpty()) {
                sourceChunkDao.insertAll(batchChunks)
            }
        }

        file.bufferedReader(StandardCharsets.UTF_8).use { reader ->
            val buf = CharArray(8192)
            while (true) {
                coroutineContext.ensureActive()
                if (isCancelled()) throw CancellationException("Indexing cancelled")
                val read = reader.read(buf)
                if (read < 0) break
                if (read == 0) continue

                var offset = 0
                if (firstRead) {
                    firstRead = false
                    if (buf[0] == '\uFEFF') {
                        offset = 1
                    }
                }
                if (offset < read) {
                    blockBuilder.append(buf, offset, read - offset)
                }

                if (blockBuilder.length >= flushThresholdChars) {
                    val splitAt = findCleanBlockBoundary(blockBuilder)
                    val chunkText = blockBuilder.substring(0, splitAt)
                    blockBuilder.delete(0, splitAt)
                    flushBlock(chunkText)
                }
            }
        }

        if (blockBuilder.isNotEmpty()) {
            flushBlock(blockBuilder.toString())
        }

        if (totalChunks == 0) {
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.SKIPPED,
                    pageCount = 0,
                    chunkCount = 0,
                    updatedAt = clock(),
                    message = "No readable text found."
                )
            )
            return SourceIndexOutcome.Skipped(source.id, "No readable text found.")
        }

        statusStore.setRecord(
            SourceIndexRecord(
                sourceId = source.id,
                status = SourceIndexingStatus.INDEXED,
                pageCount = totalPages,
                chunkCount = totalChunks,
                updatedAt = clock(),
                message = "Indexed $totalPages ${if (totalPages == 1) "page" else "pages"} ($totalChunks chunks)."
            )
        )
        return SourceIndexOutcome.Indexed(
            sourceId = source.id,
            pageCount = totalPages,
            chunkCount = totalChunks
        )
    }

    private suspend fun indexDocx(
        source: SourceDocumentEntity,
        file: File,
        sourceIndex: Int,
        totalSources: Int,
        isCancelled: () -> Boolean,
        onProgress: (SourceIndexingProgress) -> Unit
    ): SourceIndexOutcome {
        sourceChunkDao.deleteBySourceId(source.id)

        val bodyText = ZipFile(file).use { zip ->
            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IllegalStateException("Missing word/document.xml in DOCX archive.")
            zip.getInputStream(docEntry).use { input ->
                extractDocxBodyText(input, isCancelled)
            }
        }

        val pages = SourceTextChunker.splitTextIntoLogicalPages(
            rawText = bodyText,
            pageTargetChars = SOURCE_PAGE_TARGET_CHARS
        )
        if (pages.isEmpty()) {
            val reason = "No readable body text found in DOCX."
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.SKIPPED,
                    pageCount = 0,
                    chunkCount = 0,
                    updatedAt = clock(),
                    message = reason
                )
            )
            return SourceIndexOutcome.Skipped(source.id, reason)
        }

        var totalChunks = 0
        val pendingInsert = mutableListOf<SourceChunkEntity>()
        pages.forEachIndexed { idx, pageText ->
            coroutineContext.ensureActive()
            if (isCancelled()) throw CancellationException("Indexing cancelled")
            val pageNum = idx + 1
            onProgress(
                SourceIndexingProgress(
                    sourceId = source.id,
                    sourceName = source.name,
                    currentPage = pageNum,
                    totalPages = pages.size,
                    sourceIndex = sourceIndex,
                    totalSources = totalSources
                )
            )
            val pieces = SourceTextChunker.splitPageTextIntoChunks(
                sourceId = source.id,
                pageNumber = pageNum,
                rawText = pageText,
                targetChars = SOURCE_CHUNK_TARGET_CHARS
            )
            pendingInsert.addAll(pieces)
            totalChunks += pieces.size
            if (pendingInsert.size >= 100) {
                sourceChunkDao.insertAll(pendingInsert.toList())
                pendingInsert.clear()
            }
        }
        if (pendingInsert.isNotEmpty()) {
            sourceChunkDao.insertAll(pendingInsert)
        }

        statusStore.setRecord(
            SourceIndexRecord(
                sourceId = source.id,
                status = SourceIndexingStatus.INDEXED,
                pageCount = pages.size,
                chunkCount = totalChunks,
                updatedAt = clock(),
                message = "Indexed ${pages.size} ${if (pages.size == 1) "page" else "pages"} ($totalChunks chunks)."
            )
        )
        return SourceIndexOutcome.Indexed(
            sourceId = source.id,
            pageCount = pages.size,
            chunkCount = totalChunks
        )
    }

    private fun extractDocxBodyText(
        input: InputStream,
        isCancelled: () -> Boolean
    ): String {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val parser = factory.newPullParser()
        parser.setInput(input, StandardCharsets.UTF_8.name())

        val out = StringBuilder()
        var inBody = false
        var bodyDepth = 0
        var inText = false
        var ignoredSubtreeDepth = 0

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (isCancelled()) throw CancellationException("Indexing cancelled")
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val localName = parser.name.substringAfter(':')
                    if (!inBody) {
                        if (localName == "body") {
                            inBody = true
                            bodyDepth = 1
                        }
                    } else {
                        bodyDepth++
                        if (ignoredSubtreeDepth > 0) {
                            ignoredSubtreeDepth++
                        } else {
                            when (localName) {
                                "delText", "instrText" -> ignoredSubtreeDepth = 1
                                "t" -> inText = true
                                "br", "cr" -> out.append('\n')
                                "tab" -> out.append('\t')
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inBody && ignoredSubtreeDepth == 0 && inText) {
                        out.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (inBody) {
                        val localName = parser.name.substringAfter(':')
                        if (ignoredSubtreeDepth > 0) {
                            ignoredSubtreeDepth--
                        } else {
                            when (localName) {
                                "t" -> inText = false
                                "tc" -> out.append('\t')
                                "p", "tr" -> out.append('\n')
                            }
                        }
                        bodyDepth--
                        if (bodyDepth <= 0) {
                            inBody = false
                            bodyDepth = 0
                            inText = false
                            ignoredSubtreeDepth = 0
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return out.toString()
    }

    private suspend fun indexZip(
        source: SourceDocumentEntity,
        file: File,
        sourceIndex: Int,
        totalSources: Int,
        isCancelled: () -> Boolean,
        onProgress: (SourceIndexingProgress) -> Unit
    ): SourceIndexOutcome {
        sourceChunkDao.deleteBySourceId(source.id)

        val skippedNames = mutableListOf<String>()
        var indexedEntryCount = 0
        var totalPages = 0
        var totalChunks = 0
        val pendingInsert = mutableListOf<SourceChunkEntity>()

        ZipFile(file).use { zip ->
            val fileEntries = zip.entries().asSequence()
                .filter { !it.isDirectory }
                .toList()

            if (fileEntries.isEmpty()) {
                val reason = "ZIP archive contains no files."
                statusStore.setRecord(
                    SourceIndexRecord(
                        sourceId = source.id,
                        status = SourceIndexingStatus.SKIPPED,
                        updatedAt = clock(),
                        message = reason
                    )
                )
                return SourceIndexOutcome.Skipped(source.id, reason)
            }

            fileEntries.forEachIndexed { entryIdx, entry ->
                coroutineContext.ensureActive()
                if (isCancelled()) throw CancellationException("Indexing cancelled")

                onProgress(
                    SourceIndexingProgress(
                        sourceId = source.id,
                        sourceName = source.name,
                        currentPage = entryIdx + 1,
                        totalPages = fileEntries.size,
                        sourceIndex = sourceIndex,
                        totalSources = totalSources
                    )
                )

                val entryName = entry.name.replace('\\', '/').trimStart('/')
                val ext = entryName.substringAfterLast('/', entryName)
                    .substringAfterLast('.', missingDelimiterValue = "")
                    .lowercase(Locale.US)

                if (ext !in TEXT_ARCHIVE_EXTENSIONS || isMacOsResourceFork(entryName)) {
                    skippedNames.add(entryName)
                    return@forEachIndexed
                }

                val rawText = zip.getInputStream(entry).use { input ->
                    readUtf8Bounded(input, MAX_ARCHIVE_TEXT_ENTRY_BYTES, isCancelled)
                }
                val cleanText = if (ext == "html" || ext == "htm") {
                    cleanHtmlToText(rawText)
                } else {
                    rawText
                }

                val pages = SourceTextChunker.splitTextIntoLogicalPages(
                    rawText = cleanText,
                    pageTargetChars = SOURCE_PAGE_TARGET_CHARS
                )
                if (pages.isEmpty()) {
                    skippedNames.add(entryName)
                    return@forEachIndexed
                }

                indexedEntryCount++
                pages.forEachIndexed { pIdx, pageText ->
                    totalPages++
                    val taggedPageText = if (pIdx == 0) {
                        "[$entryName]\n$pageText"
                    } else {
                        pageText
                    }
                    val pieces = SourceTextChunker.splitPageTextIntoChunks(
                        sourceId = source.id,
                        pageNumber = totalPages,
                        rawText = taggedPageText,
                        targetChars = SOURCE_CHUNK_TARGET_CHARS
                    )
                    pendingInsert.addAll(pieces)
                    totalChunks += pieces.size
                    if (pendingInsert.size >= 100) {
                        sourceChunkDao.insertAll(pendingInsert.toList())
                        pendingInsert.clear()
                    }
                }
            }
        }

        if (pendingInsert.isNotEmpty()) {
            sourceChunkDao.insertAll(pendingInsert)
        }

        val skippedSummary = formatSkippedEntriesSummary(skippedNames)
        if (totalChunks == 0) {
            val reason = if (skippedNames.isNotEmpty()) {
                "No text-like files indexed. $skippedSummary"
            } else {
                "No text-like files (txt, md, json, csv, html) found in ZIP."
            }
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.SKIPPED,
                    pageCount = 0,
                    chunkCount = 0,
                    updatedAt = clock(),
                    message = reason,
                    skippedEntries = skippedNames
                )
            )
            return SourceIndexOutcome.Skipped(source.id, reason, skippedNames)
        }

        val message = buildString {
            append("Indexed $indexedEntryCount ${if (indexedEntryCount == 1) "file" else "files"} ($totalChunks chunks).")
            if (skippedSummary.isNotBlank()) {
                append(' ').append(skippedSummary)
            }
        }
        statusStore.setRecord(
            SourceIndexRecord(
                sourceId = source.id,
                status = SourceIndexingStatus.INDEXED,
                pageCount = totalPages,
                chunkCount = totalChunks,
                updatedAt = clock(),
                message = message,
                skippedEntries = skippedNames
            )
        )
        return SourceIndexOutcome.Indexed(
            sourceId = source.id,
            pageCount = totalPages,
            chunkCount = totalChunks,
            skippedEntries = skippedNames
        )
    }

    private suspend fun indexRar(
        source: SourceDocumentEntity,
        file: File,
        sourceIndex: Int,
        totalSources: Int,
        isCancelled: () -> Boolean,
        onProgress: (SourceIndexingProgress) -> Unit
    ): SourceIndexOutcome {
        sourceChunkDao.deleteBySourceId(source.id)

        if (isMultiPartRarFile(file)) {
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.FAILED,
                    updatedAt = clock(),
                    message = SOURCE_MULTIPART_RAR_MESSAGE
                )
            )
            return SourceIndexOutcome.Failed(source.id, SOURCE_MULTIPART_RAR_MESSAGE)
        }

        val skippedNames = mutableListOf<String>()
        var indexedEntryCount = 0
        var totalPages = 0
        var totalChunks = 0
        val pendingInsert = mutableListOf<SourceChunkEntity>()

        try {
            Archive(file).use { archive ->
                if (archive.mainHeader?.isMultiVolume == true) {
                    statusStore.setRecord(
                        SourceIndexRecord(
                            sourceId = source.id,
                            status = SourceIndexingStatus.FAILED,
                            updatedAt = clock(),
                            message = SOURCE_MULTIPART_RAR_MESSAGE
                        )
                    )
                    return SourceIndexOutcome.Failed(source.id, SOURCE_MULTIPART_RAR_MESSAGE)
                }
                if (archive.mainHeader?.isEncrypted == true) {
                    val reason = "Encrypted RAR archives are not supported."
                    statusStore.setRecord(
                        SourceIndexRecord(
                            sourceId = source.id,
                            status = SourceIndexingStatus.FAILED,
                            updatedAt = clock(),
                            message = reason
                        )
                    )
                    return SourceIndexOutcome.Failed(source.id, reason)
                }

                val fileHeaders = archive.fileHeaders.filter { !it.isDirectory }
                if (fileHeaders.any { it.isSplitBefore || it.isSplitAfter }) {
                    statusStore.setRecord(
                        SourceIndexRecord(
                            sourceId = source.id,
                            status = SourceIndexingStatus.FAILED,
                            updatedAt = clock(),
                            message = SOURCE_MULTIPART_RAR_MESSAGE
                        )
                    )
                    return SourceIndexOutcome.Failed(source.id, SOURCE_MULTIPART_RAR_MESSAGE)
                }
                if (fileHeaders.isEmpty()) {
                    val reason = "RAR archive contains no files."
                    statusStore.setRecord(
                        SourceIndexRecord(
                            sourceId = source.id,
                            status = SourceIndexingStatus.SKIPPED,
                            updatedAt = clock(),
                            message = reason
                        )
                    )
                    return SourceIndexOutcome.Skipped(source.id, reason)
                }

                fileHeaders.forEachIndexed { entryIdx, header ->
                    coroutineContext.ensureActive()
                    if (isCancelled()) throw CancellationException("Indexing cancelled")

                    onProgress(
                        SourceIndexingProgress(
                            sourceId = source.id,
                            sourceName = source.name,
                            currentPage = entryIdx + 1,
                            totalPages = fileHeaders.size,
                            sourceIndex = sourceIndex,
                            totalSources = totalSources
                        )
                    )

                    val entryName = header.fileName.replace('\\', '/').trimStart('/')
                    val ext = entryName.substringAfterLast('/', entryName)
                        .substringAfterLast('.', missingDelimiterValue = "")
                        .lowercase(Locale.US)

                    if (ext !in TEXT_ARCHIVE_EXTENSIONS ||
                        isMacOsResourceFork(entryName) ||
                        header.isEncrypted ||
                        header.fullUnpackSize > MAX_ARCHIVE_TEXT_ENTRY_BYTES
                    ) {
                        skippedNames.add(entryName)
                        return@forEachIndexed
                    }

                    val outStream = ByteArrayOutputStream()
                    archive.extractFile(header, outStream)
                    val rawText = String(outStream.toByteArray(), StandardCharsets.UTF_8)
                        .removePrefix("\uFEFF")
                    val cleanText = if (ext == "html" || ext == "htm") {
                        cleanHtmlToText(rawText)
                    } else {
                        rawText
                    }

                    val pages = SourceTextChunker.splitTextIntoLogicalPages(
                        rawText = cleanText,
                        pageTargetChars = SOURCE_PAGE_TARGET_CHARS
                    )
                    if (pages.isEmpty()) {
                        skippedNames.add(entryName)
                        return@forEachIndexed
                    }

                    indexedEntryCount++
                    pages.forEachIndexed { pIdx, pageText ->
                        totalPages++
                        val taggedPageText = if (pIdx == 0) {
                            "[$entryName]\n$pageText"
                        } else {
                            pageText
                        }
                        val pieces = SourceTextChunker.splitPageTextIntoChunks(
                            sourceId = source.id,
                            pageNumber = totalPages,
                            rawText = taggedPageText,
                            targetChars = SOURCE_CHUNK_TARGET_CHARS
                        )
                        pendingInsert.addAll(pieces)
                        totalChunks += pieces.size
                        if (pendingInsert.size >= 100) {
                            sourceChunkDao.insertAll(pendingInsert.toList())
                            pendingInsert.clear()
                        }
                    }
                }
            }
        } catch (_: UnsupportedRarV5Exception) {
            sourceChunkDao.deleteBySourceId(source.id)
            val reason = if (isMultiPartRarFile(file)) {
                SOURCE_MULTIPART_RAR_MESSAGE
            } else {
                "RAR5 format is not supported by the pure-Java RAR reader. Save as RAR4 or ZIP."
            }
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.FAILED,
                    updatedAt = clock(),
                    message = reason
                )
            )
            return SourceIndexOutcome.Failed(source.id, reason)
        } catch (rarEx: RarException) {
            sourceChunkDao.deleteBySourceId(source.id)
            val reason = rarEx.message?.takeIf { it.isNotBlank() } ?: "Could not read RAR archive."
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.FAILED,
                    updatedAt = clock(),
                    message = reason
                )
            )
            return SourceIndexOutcome.Failed(source.id, reason)
        }

        if (pendingInsert.isNotEmpty()) {
            sourceChunkDao.insertAll(pendingInsert)
        }

        val skippedSummary = formatSkippedEntriesSummary(skippedNames)
        if (totalChunks == 0) {
            val reason = if (skippedNames.isNotEmpty()) {
                "No text-like files indexed. $skippedSummary"
            } else {
                "No text-like files (txt, md, json, csv, html) found in RAR."
            }
            statusStore.setRecord(
                SourceIndexRecord(
                    sourceId = source.id,
                    status = SourceIndexingStatus.SKIPPED,
                    pageCount = 0,
                    chunkCount = 0,
                    updatedAt = clock(),
                    message = reason,
                    skippedEntries = skippedNames
                )
            )
            return SourceIndexOutcome.Skipped(source.id, reason, skippedNames)
        }

        val message = buildString {
            append("Indexed $indexedEntryCount ${if (indexedEntryCount == 1) "file" else "files"} ($totalChunks chunks).")
            if (skippedSummary.isNotBlank()) {
                append(' ').append(skippedSummary)
            }
        }
        statusStore.setRecord(
            SourceIndexRecord(
                sourceId = source.id,
                status = SourceIndexingStatus.INDEXED,
                pageCount = totalPages,
                chunkCount = totalChunks,
                updatedAt = clock(),
                message = message,
                skippedEntries = skippedNames
            )
        )
        return SourceIndexOutcome.Indexed(
            sourceId = source.id,
            pageCount = totalPages,
            chunkCount = totalChunks,
            skippedEntries = skippedNames
        )
    }

    private suspend fun markImageNotSearchable(source: SourceDocumentEntity): SourceIndexOutcome {
        sourceChunkDao.deleteBySourceId(source.id)
        statusStore.setRecord(
            SourceIndexRecord(
                sourceId = source.id,
                status = SourceIndexingStatus.NOT_SEARCHABLE,
                statusLabel = SOURCE_IMAGE_NOT_SEARCHABLE_LABEL,
                pageCount = 0,
                chunkCount = 0,
                updatedAt = clock(),
                message = SOURCE_IMAGE_NOT_SEARCHABLE_LABEL
            )
        )
        return SourceIndexOutcome.Skipped(source.id, SOURCE_IMAGE_NOT_SEARCHABLE_LABEL)
    }

    private fun findCleanBlockBoundary(sb: StringBuilder): Int {
        val len = sb.length
        val searchFloor = (len * 2) / 3
        for (i in len - 1 downTo searchFloor) {
            if (sb[i] == '\n') return i + 1
        }
        for (i in len - 1 downTo searchFloor) {
            if (sb[i].isWhitespace()) return i + 1
        }
        return len
    }

    private fun isMacOsResourceFork(entryName: String): Boolean {
        val fileName = entryName.substringAfterLast('/')
        return entryName.startsWith("__MACOSX/") || fileName.startsWith("._")
    }

    private fun readUtf8Bounded(
        input: InputStream,
        maxBytes: Long,
        isCancelled: () -> Boolean
    ): String {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0L
        while (total < maxBytes) {
            if (isCancelled()) throw CancellationException("Indexing cancelled")
            val toRead = minOf(buffer.size.toLong(), maxBytes - total).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8).removePrefix("\uFEFF")
    }

    private fun cleanHtmlToText(rawHtml: String): String {
        val withoutScripts = rawHtml.replace(HTML_SCRIPT_STYLE_REGEX, " ")
        return AppSearchEngine.cleanAnkiMarkup(withoutScripts, preserveNewlines = true)
    }

    private fun formatSkippedEntriesSummary(skippedNames: List<String>): String {
        if (skippedNames.isEmpty()) return ""
        val shown = skippedNames.take(20).joinToString(", ")
        val remaining = skippedNames.size - 20
        return if (remaining > 0) {
            "Skipped: $shown (+$remaining more)."
        } else {
            "Skipped: $shown."
        }
    }

    companion object {
        fun classifyGuidelineTier(sourceName: String): com.example.data.ai.GuidelineSourceTier =
            com.example.data.ai.GuidelineReferenceRegistry.classifySourceTier(sourceName)

        fun create(context: Context, database: MedMasteryDatabase): SourceIndexer {
            val appCtx = context.applicationContext
            return SourceIndexer(
                context = appCtx,
                sourceDocumentDao = database.sourceDocumentDao(),
                sourceChunkDao = database.sourceChunkDao(),
                statusStore = SourceIndexingStatusStore(appCtx)
            )
        }
    }
}
