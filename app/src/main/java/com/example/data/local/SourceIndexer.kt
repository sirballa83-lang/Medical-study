package com.example.data.local

import android.content.Context
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

private const val SOURCE_PDFBOX_TEMP_DIR_NAME = "source_pdfbox_temp"
private const val SOURCE_PDFBOX_MEMORY_CACHE_BYTES = 4L * 1024L * 1024L
private val FTS_UPPERCASE_OPERATOR_REGEX = Regex("""\b(AND|OR|NOT|NEAR)\b""")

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
        val chunkCount: Int
    ) : SourceIndexOutcome

    data class NeedsOcr(
        val sourceId: String,
        val pageCount: Int
    ) : SourceIndexOutcome

    data class Skipped(
        val sourceId: String,
        val reason: String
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
                SourceFileType.ZIP -> {
                    val reason = "ZIP archives are skipped in this indexing run."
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

    companion object {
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
