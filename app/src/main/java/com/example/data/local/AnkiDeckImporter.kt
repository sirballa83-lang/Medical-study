package com.example.data.local

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.util.Log
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AnkiDeckSourceFormat
import com.github.luben.zstd.ZstdInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.Reader
import java.io.StringReader
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

private const val ANKI_IMPORTER_LOG_TAG = "AnkiDeckImporter"

const val MAX_ANKI_DECK_BYTES: Long = 1_073_741_824L // 1 GB
const val ANKI_SKIP_MEDIA_DEFAULT_THRESHOLD_BYTES: Long = 200L * 1024L * 1024L // 200 MB
const val ANKI_COPY_CHUNK_BYTES: Int = 1024 * 1024 // 1 MB
const val ANKI_NOTE_PAGE_SIZE: Int = 500
const val ANKI_DB_BATCH_SIZE: Int = 500
const val ANKI_PREVIEW_CARD_LIMIT: Int = 5

private const val MAX_DECOMPRESSED_SQLITE_BYTES: Long = 2L * 1024L * 1024L * 1024L // 2 GB
private const val MAX_DECOMPRESSED_MEDIA_MANIFEST_BYTES: Long = 50L * 1024L * 1024L
private const val MAX_SINGLE_DELIMITED_FIELD_CHARS: Int = 8 * 1024 * 1024

const val ANKI_DECK_READ_ERROR_MESSAGE =
    "This file could not be read. Check that it is an Anki deck or a plain text file."
const val ANKI_DECK_TOO_LARGE_MESSAGE =
    "This file is larger than 1 GB. Please choose a smaller deck file."
const val ANKI_DECK_MEDIA_SKIPPED_MESSAGE =
    "Media in this deck is not imported in this version."
const val ANKI_IMPORT_CANCELLED_MESSAGE = "Import cancelled."
const val ANKI_IMPORT_INCOMPLETE_MESSAGE = "Import did not finish. Import the deck again."

fun formatAnkiDeckMediaSkippedMessage(skippedMediaCount: Int): String {
    if (skippedMediaCount <= 0) return ""
    val noun = if (skippedMediaCount == 1) "media file" else "media files"
    return "$ANKI_DECK_MEDIA_SKIPPED_MESSAGE ($skippedMediaCount $noun skipped)"
}

fun formatAnkiStorageGb(bytes: Long): String {
    val gb = bytes.coerceAtLeast(0L).toDouble() / MAX_ANKI_DECK_BYTES.toDouble()
    return String.format(Locale.US, "%.2f", gb)
}

fun formatNotEnoughAnkiStorageMessage(neededBytes: Long, availableBytes: Long): String {
    return "Not enough free storage. This deck needs about ${formatAnkiStorageGb(neededBytes)} GB free; " +
        "you have ${formatAnkiStorageGb(availableBytes)} GB."
}

fun formatSavingAnkiCardsMessage(savedCount: Int, totalCount: Int): String {
    return "Saving cards: $savedCount of $totalCount."
}

data class ParsedDeckCard(
    val id: String,
    val front: String,
    val back: String,
    val tags: String,
    val isCloze: Boolean,
    val sourceFormat: AnkiDeckSourceFormat
) {
    val track: AnkiCardTrack
        get() = AnkiCardTrack.forDeckImport(source = sourceFormat, isCloze = isCloze)
}

data class AnkiDeckImportDraft(
    val fileName: String,
    val deckName: String,
    val deckSlug: String,
    val sourceFormat: AnkiDeckSourceFormat,
    val previewCards: List<ParsedDeckCard>,
    val totalCardCount: Int = previewCards.size,
    val skippedCount: Int,
    val stagedMediaDir: File? = null,
    val savedMediaCount: Int = 0,
    val skippedTooLargeCount: Int = 0,
    val skippedAudioVideoCount: Int = 0,
    val skippedOverLimitMediaCount: Int = 0,
    val skippedOtherMediaCount: Int = 0,
    val totalMediaCount: Int = 0,
    val mediaLimitExceeded: Boolean = false,
    val stagedSqliteFile: File? = null,
    val stagedSourceFile: File? = null,
    val deleteStagedSourceOnCleanup: Boolean = false,
    val mediaSkippedByOption: Boolean = false,
    val skippedMediaDetails: List<SkippedMediaDetail> = emptyList(),
    val hasClozeCards: Boolean = previewCards.any { it.isCloze },
    val hasBasicCards: Boolean = previewCards.any { !it.isCloze },
    internal val apkgClozeModelIds: Set<Long> = emptySet(),
    internal val delimitedDelimiter: Char = '\t',
    internal val delimitedRawText: String? = null
) {
    val skippedMediaCount: Int
        get() = skippedTooLargeCount +
            skippedAudioVideoCount +
            skippedOverLimitMediaCount +
            skippedOtherMediaCount +
            if (mediaSkippedByOption && skippedTooLargeCount + skippedAudioVideoCount + skippedOverLimitMediaCount + skippedOtherMediaCount == 0 && totalMediaCount > 0) {
                totalMediaCount
            } else {
                0
            }

    val mediaNotices: List<String>
        get() = buildAnkiDeckMediaNotices(
            skippedTooLargeCount = skippedTooLargeCount,
            skippedAudioVideoCount = skippedAudioVideoCount,
            totalMediaCount = totalMediaCount,
            mediaLimitExceeded = mediaLimitExceeded,
            skippedOverLimitCount = skippedOverLimitMediaCount,
            skippedByUserOption = mediaSkippedByOption,
            skippedOtherCount = skippedOtherMediaCount
        )

    val hasMediaWarning: Boolean
        get() = mediaNotices.isNotEmpty() || skippedMediaCount > 0 || skippedMediaDetails.isNotEmpty()
}

data class AnkiDeckImportSummary(
    val deckName: String,
    val totalSaved: Int,
    val skippedCount: Int,
    val savedMediaCount: Int = 0,
    val skippedTooLargeCount: Int = 0,
    val skippedAudioVideoCount: Int = 0,
    val skippedOverLimitMediaCount: Int = 0,
    val skippedOtherMediaCount: Int = 0,
    val totalMediaCount: Int = 0,
    val mediaLimitExceeded: Boolean = false,
    val mediaSkippedByOption: Boolean = false,
    val skippedMediaDetails: List<SkippedMediaDetail> = emptyList(),
    val sourceFormat: AnkiDeckSourceFormat = AnkiDeckSourceFormat.APKG
) {
    val skippedMediaCount: Int
        get() = skippedTooLargeCount +
            skippedAudioVideoCount +
            skippedOverLimitMediaCount +
            skippedOtherMediaCount +
            if (mediaSkippedByOption && skippedTooLargeCount + skippedAudioVideoCount + skippedOverLimitMediaCount + skippedOtherMediaCount == 0 && totalMediaCount > 0) {
                totalMediaCount
            } else {
                0
            }

    val mediaNotices: List<String>
        get() = buildAnkiDeckMediaNotices(
            skippedTooLargeCount = skippedTooLargeCount,
            skippedAudioVideoCount = skippedAudioVideoCount,
            totalMediaCount = totalMediaCount,
            mediaLimitExceeded = mediaLimitExceeded,
            skippedOverLimitCount = skippedOverLimitMediaCount,
            skippedByUserOption = mediaSkippedByOption,
            skippedOtherCount = skippedOtherMediaCount
        )

    val hasMediaWarning: Boolean
        get() = mediaNotices.isNotEmpty() || skippedMediaCount > 0 || skippedMediaDetails.isNotEmpty()
}

enum class AnkiDeckImportStage(val stageName: String) {
    PICKING_FILE("Picking the file"),
    COPYING("Copying"),
    READING_COLLECTION("Reading the collection"),
    READING_NOTES("Reading notes"),
    READING_MEDIA("Reading media"),
    SAVING_CARDS("Saving cards"),
    READING("Reading the collection"),
    SAVING("Saving cards")
}

data class AnkiUriInspection(
    val uri: Uri,
    val fileName: String,
    val sizeBytes: Long?,
    val isLikelyApkg: Boolean,
    val skipMediaDefault: Boolean
)

sealed interface AnkiDeckParseOutcome {
    data class Success(val draft: AnkiDeckImportDraft) : AnkiDeckParseOutcome
    data class Error(val message: String) : AnkiDeckParseOutcome {
        var stage: AnkiDeckImportStage = AnkiDeckImportStage.READING_COLLECTION
            private set
        var exactError: String = message
            private set

        constructor(
            message: String,
            stage: AnkiDeckImportStage,
            exactError: String = message
        ) : this(message) {
            this.stage = stage
            this.exactError = exactError
        }
    }
}

sealed interface AnkiDeckImportUiState {
    data object Idle : AnkiDeckImportUiState
    data class ReadyToConfigure(
        val inspection: AnkiUriInspection,
        val skipMedia: Boolean = inspection.skipMediaDefault
    ) : AnkiDeckImportUiState
    data class Loading(
        val label: String,
        val fileName: String = "",
        val stage: AnkiDeckImportStage = AnkiDeckImportStage.READING_COLLECTION,
        val progressPercent: Int? = null,
        val processedCount: Int = 0,
        val totalCount: Int = 0
    ) : AnkiDeckImportUiState
    data class Preview(val draft: AnkiDeckImportDraft) : AnkiDeckImportUiState
    data class Saved(val summary: AnkiDeckImportSummary) : AnkiDeckImportUiState
    data class Cancelled(val message: String = ANKI_IMPORT_CANCELLED_MESSAGE) : AnkiDeckImportUiState
    data class Error(
        val message: String,
        val stage: AnkiDeckImportStage? = null,
        val exactError: String? = null
    ) : AnkiDeckImportUiState
}

fun interface ZstdStreamDecompressor {
    fun decompress(input: InputStream, output: OutputStream, maxOutputBytes: Long)
}

object DefaultZstdStreamDecompressor : ZstdStreamDecompressor {
    override fun decompress(input: InputStream, output: OutputStream, maxOutputBytes: Long) {
        ZstdInputStream(input).use { zstdIn ->
            copyBounded(zstdIn, output, maxOutputBytes)
        }
    }
}

private fun copyBounded(
    input: InputStream,
    output: OutputStream,
    maxBytes: Long,
    cancellationCheck: () -> Unit = {},
    onProgress: (copiedBytes: Long) -> Unit = {},
    onExceed: () -> Throwable = { IllegalStateException("File exceeds maximum allowed size ($maxBytes bytes).") }
): Long {
    val buffer = ByteArray(ANKI_COPY_CHUNK_BYTES)
    var total = 0L
    while (true) {
        cancellationCheck()
        val read = input.read(buffer)
        if (read < 0) break
        if (read == 0) continue
        total += read
        if (total > maxBytes) {
            throw onExceed()
        }
        output.write(buffer, 0, read)
        onProgress(total)
    }
    output.flush()
    return total
}

object AnkiDeckImporter {

    private val clozePattern = Regex("\\{\\{[cC]\\d+::")
    private val mediaExtPattern = Regex(
        ".*\\.(png|jpg|jpeg|gif|webp|svg|bmp|ico|tif|tiff|mp3|wav|ogg|oga|m4a|aac|flac|opus|wma|mid|midi|aiff|mp4|m4v|mov|avi|mkv|webm|3gp|wmv|flv|ogv)$",
        RegexOption.IGNORE_CASE
    )
    private val unsupportedExtensions = setOf(
        "pdf", "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg",
        "mp3", "wav", "ogg", "m4a", "mp4", "mov", "avi",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "exe", "apk"
    )

    fun getAvailableCacheBytes(cacheDir: File): Long {
        return try {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val stat = StatFs(cacheDir.absolutePath)
            val avail = stat.availableBytes
            if (avail > 0L) avail else cacheDir.usableSpace
        } catch (_: Throwable) {
            cacheDir.usableSpace
        }
    }

    fun checkCacheFreeSpaceForImport(fileSizeBytes: Long, availableBytes: Long): String? {
        if (fileSizeBytes <= 0L) return null
        val neededBytes = if (fileSizeBytes > Long.MAX_VALUE / 2L) Long.MAX_VALUE else fileSizeBytes * 2L
        return if (availableBytes < neededBytes) {
            formatNotEnoughAnkiStorageMessage(neededBytes = neededBytes, availableBytes = availableBytes)
        } else {
            null
        }
    }

    fun checkCacheFreeSpaceForCollection(collectionSizeBytes: Long, availableBytes: Long): String? {
        if (collectionSizeBytes <= 0L) return null
        return if (availableBytes < collectionSizeBytes) {
            formatNotEnoughAnkiStorageMessage(neededBytes = collectionSizeBytes, availableBytes = availableBytes)
        } else {
            null
        }
    }

    fun inspectUriForImport(context: Context, uri: Uri): Result<AnkiUriInspection> {
        return try {
            val resolver = context.contentResolver
            val metadata = queryUriMetadata(resolver, uri)
            val knownSize = metadata.sizeBytes
            val fileName = metadata.displayName?.takeIf { it.isNotBlank() } ?: "imported_deck"
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            if (knownSize != null && knownSize > MAX_ANKI_DECK_BYTES) {
                return Result.failure(TooLargeDeckException())
            }
            if (ext in unsupportedExtensions) {
                return Result.failure(IllegalArgumentException("Unsupported file extension: .$ext"))
            }
            val isLikelyApkg = ext == "apkg" || (ext != "tsv" && ext != "csv" && runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    val header = ByteArray(4)
                    val read = stream.read(header)
                    read == 4 &&
                        header[0] == 0x50.toByte() &&
                        header[1] == 0x4B.toByte() &&
                        (header[2] == 0x03.toByte() || header[2] == 0x05.toByte() || header[2] == 0x07.toByte())
                } == true
            }.getOrDefault(false))
            val skipMediaDefault = isLikelyApkg && (knownSize ?: 0L) > ANKI_SKIP_MEDIA_DEFAULT_THRESHOLD_BYTES
            Result.success(
                AnkiUriInspection(
                    uri = uri,
                    fileName = fileName,
                    sizeBytes = knownSize,
                    isLikelyApkg = isLikelyApkg,
                    skipMediaDefault = skipMediaDefault
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun deleteSqliteWithSidecars(sqliteFile: File?) {
        if (sqliteFile == null) return
        sqliteFile.delete()
        File("${sqliteFile.absolutePath}-wal").delete()
        File("${sqliteFile.absolutePath}-shm").delete()
        File("${sqliteFile.absolutePath}-journal").delete()
    }

    fun cleanupDraftTempFiles(draft: AnkiDeckImportDraft?, deleteStagedMedia: Boolean = true) {
        if (draft == null) return
        deleteSqliteWithSidecars(draft.stagedSqliteFile)
        if (draft.deleteStagedSourceOnCleanup) {
            draft.stagedSourceFile?.delete()
        }
        if (deleteStagedMedia) {
            AnkiDeckMediaStore.deleteStagedDir(draft.stagedMediaDir)
        }
    }

    fun cleanupLeftoverTempFiles(cacheDir: File?) {
        if (cacheDir == null || !cacheDir.exists() || !cacheDir.isDirectory) return
        cacheDir.listFiles()?.forEach { entry ->
            val name = entry.name
            if (name.startsWith("anki_src_") ||
                name.startsWith("anki_col_") ||
                name.startsWith("anki_media_stage_")
            ) {
                if (entry.isDirectory) {
                    entry.deleteRecursively()
                } else {
                    entry.delete()
                }
            }
        }
    }

    fun formatClozeFrontAndBack(rawHtml: String): Pair<String, String> {
        if (rawHtml.isEmpty()) return "" to ""
        val frontOut = StringBuilder(rawHtml.length)
        val backOut = StringBuilder(rawHtml.length + 32)
        var i = 0
        var inInlineMath = false
        var inDisplayMath = false

        while (i < rawHtml.length) {
            if (!inInlineMath && !inDisplayMath && rawHtml.startsWith("\\(", i)) {
                inInlineMath = true
                frontOut.append("\\(")
                backOut.append("\\(")
                i += 2
                continue
            }
            if (inInlineMath && rawHtml.startsWith("\\)", i)) {
                inInlineMath = false
                frontOut.append("\\)")
                backOut.append("\\)")
                i += 2
                continue
            }
            if (!inInlineMath && !inDisplayMath && rawHtml.startsWith("\\[", i)) {
                inDisplayMath = true
                frontOut.append("\\[")
                backOut.append("\\[")
                i += 2
                continue
            }
            if (inDisplayMath && rawHtml.startsWith("\\]", i)) {
                inDisplayMath = false
                frontOut.append("\\]")
                backOut.append("\\]")
                i += 2
                continue
            }

            val clozeStart = if (rawHtml[i] == '{') clozePattern.matchAt(rawHtml, i) else null
            if (clozeStart != null) {
                val contentStart = clozeStart.range.last + 1
                var j = contentStart
                var braceDepth = 0
                var hintSplitIndex = -1
                var closeStartIndex = -1
                while (j < rawHtml.length) {
                    val c = rawHtml[j]
                    when {
                        c == '{' -> {
                            braceDepth++
                            j++
                        }
                        c == '}' -> {
                            if (braceDepth > 0) {
                                braceDepth--
                                j++
                            } else if (j + 1 < rawHtml.length && rawHtml[j + 1] == '}') {
                                closeStartIndex = j
                                break
                            } else {
                                j++
                            }
                        }
                        braceDepth == 0 && hintSplitIndex < 0 && rawHtml.startsWith("::", j) -> {
                            hintSplitIndex = j
                            j += 2
                        }
                        else -> j++
                    }
                }

                if (closeStartIndex >= 0) {
                    val answer = if (hintSplitIndex >= 0) {
                        rawHtml.substring(contentStart, hintSplitIndex)
                    } else {
                        rawHtml.substring(contentStart, closeStartIndex)
                    }
                    val hint = if (hintSplitIndex >= 0) {
                        rawHtml.substring(hintSplitIndex + 2, closeStartIndex).trim()
                    } else {
                        ""
                    }

                    frontOut.append(if (hint.isNotEmpty()) "[$hint]" else "[...]")
                    if (answer.isNotEmpty()) {
                        if (inInlineMath || inDisplayMath) {
                            backOut.append("\\boldsymbol{").append(answer).append("}")
                        } else {
                            backOut.append("<b>").append(answer).append("</b>")
                        }
                    }
                    i = closeStartIndex + 2
                    continue
                }
            }

            val ch = rawHtml[i]
            frontOut.append(ch)
            backOut.append(ch)
            i++
        }

        val frontResult = frontOut.toString()
        val backResult = backOut.toString().ifBlank { rawHtml }
        return frontResult to backResult
    }

    private fun logAndBuildError(
        stage: AnkiDeckImportStage,
        userMessage: String,
        exactError: String,
        throwable: Throwable? = null
    ): AnkiDeckParseOutcome.Error {
        if (throwable != null) {
            Log.e(ANKI_IMPORTER_LOG_TAG, "[${stage.name}] (${stage.stageName}) $exactError", throwable)
        } else {
            Log.e(ANKI_IMPORTER_LOG_TAG, "[${stage.name}] (${stage.stageName}) $exactError")
        }
        return AnkiDeckParseOutcome.Error(
            message = userMessage,
            stage = stage,
            exactError = exactError
        )
    }

    suspend fun parseFromUri(
        context: Context,
        uri: Uri,
        skipMedia: Boolean? = null,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor,
        availableCacheBytesProvider: (File) -> Long = ::getAvailableCacheBytes,
        onStageChanged: (stage: AnkiDeckImportStage, label: String, fileName: String, progressPercent: Int?) -> Unit = { _, _, _, _ -> },
        onCopyStarting: (fileName: String) -> Unit = {},
        onCopyProgress: (fileName: String, copiedBytes: Long, totalBytes: Long, percent: Int?) -> Unit = { _, _, _, _ -> },
        onReadingStage: (fileName: String) -> Unit = {}
    ): AnkiDeckParseOutcome {
        var currentStage = AnkiDeckImportStage.PICKING_FILE
        Log.i(ANKI_IMPORTER_LOG_TAG, "[${currentStage.name}] (${currentStage.stageName}) Inspecting URI $uri")

        val resolver = context.contentResolver
        val metadata = try {
            queryUriMetadata(resolver, uri)
        } catch (e: Exception) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "${e::class.java.simpleName}: ${e.message ?: "Unable to query selected file"}",
                throwable = e
            )
        }
        val knownSize = metadata.sizeBytes
        val fileName = metadata.displayName?.takeIf { it.isNotBlank() } ?: "imported_deck"
        if (knownSize != null && knownSize > MAX_ANKI_DECK_BYTES) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = "File '$fileName' size (${formatAnkiMediaSize(knownSize)}) exceeds 1 GB limit."
            )
        }
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in unsupportedExtensions) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "Unsupported file type '.$ext' for '$fileName'."
            )
        }

        val resolvedSkipMedia = skipMedia ?: ((knownSize ?: 0L) > ANKI_SKIP_MEDIA_DEFAULT_THRESHOLD_BYTES)
        val coroutineCtx = currentCoroutineContext()

        val initialBufferedStream = try {
            resolver.openInputStream(uri)?.let { BufferedInputStream(it, 64 * 1024) }
                ?: return logAndBuildError(
                    stage = AnkiDeckImportStage.PICKING_FILE,
                    userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                    exactError = "ContentResolver returned null input stream for '$fileName'."
                )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "${e::class.java.simpleName}: ${e.message ?: "Unable to open selected file"}",
                throwable = e
            )
        }

        val isZipStream = try {
            if (ext == "apkg") {
                true
            } else if (ext == "tsv" || ext == "csv") {
                false
            } else {
                initialBufferedStream.mark(8)
                val header = ByteArray(4)
                val read = initialBufferedStream.read(header)
                initialBufferedStream.reset()
                read == 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    (header[2] == 0x03.toByte() || header[2] == 0x05.toByte() || header[2] == 0x07.toByte())
            }
        } catch (ce: CancellationException) {
            runCatching { initialBufferedStream.close() }
            throw ce
        } catch (e: Exception) {
            runCatching { initialBufferedStream.close() }
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "${e::class.java.simpleName}: ${e.message ?: "Failed while sniffing file header"}",
                throwable = e
            )
        }

        if (isZipStream) {
            return parseApkgFromUriStream(
                resolver = resolver,
                uri = uri,
                initialBufferedStream = initialBufferedStream,
                fileName = fileName,
                cacheDir = context.cacheDir,
                skipMedia = resolvedSkipMedia,
                zstdDecompressor = zstdDecompressor,
                availableCacheBytesProvider = availableCacheBytesProvider,
                cancellationCheck = { coroutineCtx.ensureActive() },
                onStageChanged = onStageChanged,
                onReadingStage = onReadingStage
            )
        }

        // Plain-text delimited deck (.tsv / .csv / .txt)
        if (knownSize != null) {
            val availableBytes = availableCacheBytesProvider(context.cacheDir)
            val spaceError = checkCacheFreeSpaceForImport(knownSize, availableBytes)
            if (spaceError != null) {
                runCatching { initialBufferedStream.close() }
                return logAndBuildError(
                    stage = AnkiDeckImportStage.COPYING,
                    userMessage = spaceError,
                    exactError = spaceError
                )
            }
        }

        currentStage = AnkiDeckImportStage.COPYING
        Log.i(ANKI_IMPORTER_LOG_TAG, "[${currentStage.name}] (${currentStage.stageName}) Copying delimited text '$fileName'")
        onCopyStarting(fileName)
        onStageChanged(AnkiDeckImportStage.COPYING, "Copying $fileName...", fileName, 0)
        val tempSourceFile = File.createTempFile("anki_src_", ".tmp", context.cacheDir)
        var keepTempSourceForDraft = false

        return try {
            val copiedBytes = initialBufferedStream.use { input ->
                FileOutputStream(tempSourceFile).use { out ->
                    copyBounded(
                        input = input,
                        output = out,
                        maxBytes = MAX_ANKI_DECK_BYTES,
                        cancellationCheck = { coroutineCtx.ensureActive() },
                        onProgress = { copied ->
                            val pct = if (knownSize != null && knownSize > 0L) {
                                ((copied * 100L) / knownSize).toInt().coerceIn(0, 100)
                            } else {
                                null
                            }
                            onCopyProgress(fileName, copied, knownSize ?: 0L, pct)
                        },
                        onExceed = { TooLargeDeckException() }
                    )
                }
            }

            if (copiedBytes == 0L) {
                return logAndBuildError(
                    stage = AnkiDeckImportStage.COPYING,
                    userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                    exactError = "Selected file '$fileName' is empty (0 bytes)."
                )
            }

            if (knownSize == null) {
                val availableAfterCopy = availableCacheBytesProvider(context.cacheDir)
                if (availableAfterCopy < copiedBytes) {
                    val neededTotal = if (copiedBytes > Long.MAX_VALUE / 2L) Long.MAX_VALUE else copiedBytes * 2L
                    val msg = formatNotEnoughAnkiStorageMessage(neededTotal, availableAfterCopy + copiedBytes)
                    return logAndBuildError(
                        stage = AnkiDeckImportStage.COPYING,
                        userMessage = msg,
                        exactError = msg
                    )
                }
            }

            coroutineCtx.ensureActive()
            currentStage = AnkiDeckImportStage.READING_NOTES
            Log.i(ANKI_IMPORTER_LOG_TAG, "[${currentStage.name}] (${currentStage.stageName}) Reading notes from '$fileName'")
            onReadingStage(fileName)
            onStageChanged(AnkiDeckImportStage.READING_NOTES, "Reading notes from $fileName...", fileName, null)

            val outcome = parseDelimitedFile(
                sourceFile = tempSourceFile,
                fileName = fileName,
                deleteSourceOnCleanup = true,
                cancellationCheck = { coroutineCtx.ensureActive() }
            )

            if (outcome is AnkiDeckParseOutcome.Success) {
                keepTempSourceForDraft = true
            }
            outcome
        } catch (ce: CancellationException) {
            tempSourceFile.delete()
            throw ce
        } catch (e: TooLargeDeckException) {
            logAndBuildError(
                stage = currentStage,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = e.message ?: ANKI_DECK_TOO_LARGE_MESSAGE,
                throwable = e
            )
        } catch (oom: OutOfMemoryError) {
            logAndBuildError(
                stage = currentStage,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = "OutOfMemoryError: ${oom.message ?: "Insufficient memory"}",
                throwable = oom
            )
        } catch (e: Exception) {
            logAndBuildError(
                stage = currentStage,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "${e::class.java.simpleName}: ${e.message ?: "Failed to read deck"}",
                throwable = e
            )
        } finally {
            if (!keepTempSourceForDraft) {
                tempSourceFile.delete()
            }
        }
    }

    private fun parseApkgFromUriStream(
        resolver: ContentResolver,
        uri: Uri,
        initialBufferedStream: BufferedInputStream,
        fileName: String,
        cacheDir: File,
        skipMedia: Boolean,
        zstdDecompressor: ZstdStreamDecompressor,
        availableCacheBytesProvider: (File) -> Long,
        cancellationCheck: () -> Unit,
        onStageChanged: (stage: AnkiDeckImportStage, label: String, fileName: String, progressPercent: Int?) -> Unit,
        onReadingStage: (fileName: String) -> Unit
    ): AnkiDeckParseOutcome {
        var currentStage = AnkiDeckImportStage.READING_COLLECTION
        var tempSqliteFile: File? = null
        var sqliteDb: SQLiteDatabase? = null
        var stagedMediaDir: File? = null
        var succeeded = false

        Log.i(ANKI_IMPORTER_LOG_TAG, "[${currentStage.name}] (${currentStage.stageName}) Streaming APKG collection from '$fileName'")
        onReadingStage(fileName)
        onStageChanged(AnkiDeckImportStage.READING_COLLECTION, "Reading collection from $fileName...", fileName, null)

        return try {
            var selectedPriority = 0
            var cachedManifestMappings: List<MediaEntryMapping>? = null
            var sawMediaManifest = false
            var sawMediaEntriesBeforeManifest = false

            ZipInputStream(initialBufferedStream).use { zis ->
                while (true) {
                    cancellationCheck()
                    val entry = zis.nextEntry ?: break
                    try {
                        if (entry.isDirectory) continue
                        val entryName = entry.name
                        val baseName = entryName.substringAfterLast('/')
                        val priority = when (baseName) {
                            "collection.anki21b" -> 3
                            "collection.anki21" -> 2
                            "collection.anki2" -> 1
                            else -> 0
                        }
                        if (priority > selectedPriority) {
                            val entrySize = entry.size
                            val availableBytes = availableCacheBytesProvider(cacheDir)
                            if (entrySize > 0L) {
                                val spaceErr = checkCacheFreeSpaceForCollection(entrySize, availableBytes)
                                if (spaceErr != null) {
                                    return logAndBuildError(
                                        stage = AnkiDeckImportStage.READING_COLLECTION,
                                        userMessage = spaceErr,
                                        exactError = "Collection '$baseName' size ${formatAnkiMediaSize(entrySize)} exceeds free cache ${formatAnkiMediaSize(availableBytes)}"
                                    )
                                }
                            }
                            val candidateSqlite = File.createTempFile("anki_col_", ".sqlite", cacheDir)
                            try {
                                val isZstd = priority == 3
                                val nonClosingEntry = NonClosingInputStream(zis)
                                val maxAllowedBytes = if (availableBytes > 0L) {
                                    minOf(MAX_DECOMPRESSED_SQLITE_BYTES, availableBytes)
                                } else {
                                    MAX_DECOMPRESSED_SQLITE_BYTES
                                }
                                FileOutputStream(candidateSqlite).use { out ->
                                    if (isZstd) {
                                        if (zstdDecompressor === DefaultZstdStreamDecompressor) {
                                            ZstdInputStream(nonClosingEntry).use { zstdIn ->
                                                copyBounded(
                                                    input = zstdIn,
                                                    output = out,
                                                    maxBytes = maxAllowedBytes,
                                                    cancellationCheck = cancellationCheck,
                                                    onExceed = { InsufficientCollectionSpaceException(maxAllowedBytes) }
                                                )
                                            }
                                        } else {
                                            zstdDecompressor.decompress(nonClosingEntry, out, maxAllowedBytes)
                                        }
                                    } else {
                                        copyBounded(
                                            input = nonClosingEntry,
                                            output = out,
                                            maxBytes = maxAllowedBytes,
                                            cancellationCheck = cancellationCheck,
                                            onExceed = { InsufficientCollectionSpaceException(maxAllowedBytes) }
                                        )
                                    }
                                }
                            } catch (ise: InsufficientCollectionSpaceException) {
                                deleteSqliteWithSidecars(candidateSqlite)
                                val msg = formatNotEnoughAnkiStorageMessage(ise.requiredOrLimitBytes, availableBytes)
                                return logAndBuildError(
                                    stage = AnkiDeckImportStage.READING_COLLECTION,
                                    userMessage = msg,
                                    exactError = msg,
                                    throwable = ise
                                )
                            } catch (t: Throwable) {
                                deleteSqliteWithSidecars(candidateSqlite)
                                throw t
                            }

                            deleteSqliteWithSidecars(tempSqliteFile)
                            tempSqliteFile = candidateSqlite
                            selectedPriority = priority
                            if (selectedPriority == 3 && (skipMedia || sawMediaManifest)) {
                                break
                            }
                        } else if (baseName == "media" && !sawMediaManifest) {
                            sawMediaManifest = true
                            cachedManifestMappings = readMediaManifestMappingsFromStream(
                                input = NonClosingInputStream(zis),
                                entrySize = entry.size,
                                zstdDecompressor = zstdDecompressor
                            )
                            if (selectedPriority == 3 && skipMedia) {
                                break
                            }
                        } else if (baseName != "media" && !baseName.startsWith("collection.") && !sawMediaManifest) {
                            sawMediaEntriesBeforeManifest = true
                        }
                    } finally {
                        runCatching { zis.closeEntry() }
                    }
                }
            }

            val sqliteFile = tempSqliteFile
                ?: return logAndBuildError(
                    stage = AnkiDeckImportStage.READING_COLLECTION,
                    userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                    exactError = "No collection.anki21b, collection.anki21, or collection.anki2 entry found in '$fileName'."
                )

            cancellationCheck()
            currentStage = AnkiDeckImportStage.READING_NOTES
            Log.i(ANKI_IMPORTER_LOG_TAG, "[${currentStage.name}] (${currentStage.stageName}) Reading notes from '$fileName'")
            onStageChanged(AnkiDeckImportStage.READING_NOTES, "Reading notes from $fileName...", fileName, null)

            sqliteDb = SQLiteDatabase.openDatabase(
                sqliteFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
            val parsedNotes = readApkgNotesFromSqlite(
                db = sqliteDb!!,
                fileName = fileName,
                cancellationCheck = cancellationCheck
            ) ?: return logAndBuildError(
                stage = AnkiDeckImportStage.READING_NOTES,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "Collection SQLite database has no valid 'notes' table or 0 readable cards."
            )
            runCatching { sqliteDb?.close() }
            sqliteDb = null

            currentStage = AnkiDeckImportStage.READING_MEDIA
            Log.i(ANKI_IMPORTER_LOG_TAG, "[${currentStage.name}] (${currentStage.stageName}) Processing media for '$fileName' (skipMedia=$skipMedia)")
            onStageChanged(AnkiDeckImportStage.READING_MEDIA, "Reading media from $fileName...", fileName, null)

            val mediaStats = if (skipMedia) {
                buildSkippedByOptionMediaResult(cachedManifestMappings)
            } else {
                extractApkgMediaFromUriStream(
                    resolver = resolver,
                    uri = uri,
                    cacheDir = cacheDir,
                    deckSlug = parsedNotes.deckSlug,
                    cachedManifestMappings = cachedManifestMappings,
                    needsSecondPassForManifest = sawMediaEntriesBeforeManifest && !sawMediaManifest,
                    zstdDecompressor = zstdDecompressor,
                    cancellationCheck = cancellationCheck
                )
            }
            stagedMediaDir = mediaStats.stagedDir
            succeeded = true

            AnkiDeckParseOutcome.Success(
                AnkiDeckImportDraft(
                    fileName = fileName,
                    deckName = parsedNotes.deckName,
                    deckSlug = parsedNotes.deckSlug,
                    sourceFormat = AnkiDeckSourceFormat.APKG,
                    previewCards = parsedNotes.previewCards,
                    totalCardCount = parsedNotes.totalCardCount,
                    skippedCount = parsedNotes.skippedCount,
                    stagedMediaDir = mediaStats.stagedDir,
                    savedMediaCount = mediaStats.savedMediaCount,
                    skippedTooLargeCount = mediaStats.skippedTooLargeCount,
                    skippedAudioVideoCount = mediaStats.skippedAudioVideoCount,
                    skippedOverLimitMediaCount = mediaStats.skippedOverLimitMediaCount,
                    skippedOtherMediaCount = mediaStats.skippedOtherMediaCount,
                    totalMediaCount = mediaStats.totalMediaCount,
                    mediaLimitExceeded = mediaStats.mediaLimitExceeded,
                    stagedSqliteFile = sqliteFile,
                    stagedSourceFile = null,
                    deleteStagedSourceOnCleanup = false,
                    mediaSkippedByOption = skipMedia,
                    skippedMediaDetails = mediaStats.skippedMediaDetails,
                    hasClozeCards = parsedNotes.hasClozeCards,
                    hasBasicCards = parsedNotes.hasBasicCards,
                    apkgClozeModelIds = parsedNotes.clozeModelIds
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: TooLargeDeckException) {
            logAndBuildError(
                stage = currentStage,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = e.message ?: ANKI_DECK_TOO_LARGE_MESSAGE,
                throwable = e
            )
        } catch (oom: OutOfMemoryError) {
            logAndBuildError(
                stage = currentStage,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = "OutOfMemoryError: ${oom.message ?: "Insufficient memory"}",
                throwable = oom
            )
        } catch (e: Exception) {
            logAndBuildError(
                stage = currentStage,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "${e::class.java.simpleName}: ${e.message ?: "Failed to read APKG archive"}",
                throwable = e
            )
        } finally {
            runCatching { sqliteDb?.close() }
            if (!succeeded) {
                AnkiDeckMediaStore.deleteStagedDir(stagedMediaDir)
                deleteSqliteWithSidecars(tempSqliteFile)
            }
        }
    }

    private data class ParsedApkgNotesSummary(
        val deckName: String,
        val deckSlug: String,
        val clozeModelIds: Set<Long>,
        val previewCards: List<ParsedDeckCard>,
        val totalCardCount: Int,
        val skippedCount: Int,
        val hasClozeCards: Boolean,
        val hasBasicCards: Boolean
    )

    private fun readApkgNotesFromSqlite(
        db: SQLiteDatabase,
        fileName: String,
        cancellationCheck: () -> Unit
    ): ParsedApkgNotesSummary? {
        val tables = queryTableNames(db)
        if ("notes" !in tables) return null

        val decksById = readDecksMap(db, tables)
        val clozeModelIds = readClozeModelIds(db, tables)
        val deckNoteCounts = readDeckNoteCounts(db, tables)

        val primaryDeckName = resolvePrimaryDeckName(
            decksById = decksById,
            countsByDeckId = deckNoteCounts,
            fallbackFileName = fileName
        )
        val deckSlug = toDeckSlug(primaryDeckName)

        var totalCardCount = 0
        var skippedCount = 0
        var hasClozeCards = false
        var hasBasicCards = false
        val previewCards = mutableListOf<ParsedDeckCard>()
        var lastNoteId: Long? = null

        while (true) {
            cancellationCheck()
            val sql = if (lastNoteId == null) {
                "SELECT id, mid, tags, flds FROM notes ORDER BY id ASC LIMIT $ANKI_NOTE_PAGE_SIZE"
            } else {
                "SELECT id, mid, tags, flds FROM notes WHERE id > ? ORDER BY id ASC LIMIT $ANKI_NOTE_PAGE_SIZE"
            }
            val args = if (lastNoteId == null) null else arrayOf(lastNoteId.toString())
            var rowsInPage = 0

            db.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    rowsInPage++
                    val noteId = cursor.getLong(0)
                    lastNoteId = noteId
                    val mid = cursor.getLong(1)
                    val tags = cursor.getString(2).orEmpty()
                    val flds = cursor.getString(3).orEmpty()

                    val fields = flds.split('\u001F')
                    val rawFront = fields.getOrNull(0).orEmpty()
                    val rawSecond = fields.getOrNull(1).orEmpty()
                    val isCloze = (mid in clozeModelIds) || clozePattern.containsMatchIn(rawFront)

                    if (rawFront.isBlank() || (!isCloze && (fields.size < 2 || rawSecond.isBlank()))) {
                        skippedCount++
                        continue
                    }

                    totalCardCount++
                    if (isCloze) hasClozeCards = true else hasBasicCards = true
                    if (previewCards.size < ANKI_PREVIEW_CARD_LIMIT) {
                        val cleanTags = tags.trim().replace(Regex("\\s+"), " ")
                        val (front, back) = if (isCloze) {
                            formatClozeFrontAndBack(rawFront)
                        } else {
                            rawFront to rawSecond
                        }
                        previewCards.add(
                            ParsedDeckCard(
                                id = "import_deck_${deckSlug}_$totalCardCount",
                                front = front,
                                back = back,
                                tags = cleanTags,
                                isCloze = isCloze,
                                sourceFormat = AnkiDeckSourceFormat.APKG
                            )
                        )
                    }
                }
            }

            if (rowsInPage < ANKI_NOTE_PAGE_SIZE) break
        }

        if (totalCardCount == 0) return null

        return ParsedApkgNotesSummary(
            deckName = primaryDeckName,
            deckSlug = deckSlug,
            clozeModelIds = clozeModelIds,
            previewCards = previewCards,
            totalCardCount = totalCardCount,
            skippedCount = skippedCount,
            hasClozeCards = hasClozeCards,
            hasBasicCards = hasBasicCards
        )
    }

    fun parseFile(
        sourceFile: File,
        fileName: String,
        cacheDir: File,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor,
        skipMedia: Boolean = false
    ): AnkiDeckParseOutcome {
        return parseFileInternal(
            sourceFile = sourceFile,
            fileName = fileName,
            cacheDir = cacheDir,
            zstdDecompressor = zstdDecompressor,
            deleteSourceOnCleanup = false,
            skipMedia = skipMedia,
            cancellationCheck = {}
        )
    }

    private fun parseFileInternal(
        sourceFile: File,
        fileName: String,
        cacheDir: File,
        zstdDecompressor: ZstdStreamDecompressor,
        deleteSourceOnCleanup: Boolean,
        skipMedia: Boolean = false,
        cancellationCheck: () -> Unit
    ): AnkiDeckParseOutcome {
        if (!sourceFile.exists() || !sourceFile.canRead()) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "Source file '${sourceFile.name}' does not exist or cannot be read."
            )
        }
        if (sourceFile.length() > MAX_ANKI_DECK_BYTES) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = "File '${sourceFile.name}' size (${sourceFile.length()} bytes) exceeds 1 GB limit."
            )
        }
        if (sourceFile.length() == 0L) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "File '$fileName' is empty (0 bytes)."
            )
        }

        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in unsupportedExtensions) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "Unsupported file extension '.$ext'."
            )
        }

        val isZipMagic = startsWithZipMagic(sourceFile)
        return when {
            ext == "apkg" || isZipMagic -> parseApkgFile(
                apkgFile = sourceFile,
                fileName = fileName,
                cacheDir = cacheDir,
                zstdDecompressor = zstdDecompressor,
                skipMedia = skipMedia,
                cancellationCheck = cancellationCheck
            )
            ext == "tsv" || ext == "csv" || ext == "txt" || !fileName.contains('.') || ext.isNotEmpty() -> {
                parseDelimitedFile(
                    sourceFile = sourceFile,
                    fileName = fileName,
                    deleteSourceOnCleanup = deleteSourceOnCleanup,
                    cancellationCheck = cancellationCheck
                )
            }
            else -> logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "Unrecognized deck file format for '$fileName'."
            )
        }
    }

    fun parseDelimitedText(
        rawText: String,
        fileName: String
    ): AnkiDeckParseOutcome {
        if (rawText.isBlank()) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.READING_NOTES,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "Delimited deck text for '$fileName' is blank."
            )
        }
        if (rawText.toByteArray(Charsets.UTF_8).size > MAX_ANKI_DECK_BYTES) {
            return logAndBuildError(
                stage = AnkiDeckImportStage.PICKING_FILE,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = "Text payload for '$fileName' exceeds 1 GB limit."
            )
        }

        val delimiter = detectDelimiterFromFirstLine(
            fileName = fileName,
            openReader = { BufferedReader(StringReader(rawText)) }
        )
        return scanDelimitedStream(
            openReader = { BufferedReader(StringReader(rawText)) },
            fileName = fileName,
            delimiter = delimiter,
            stagedSourceFile = null,
            deleteSourceOnCleanup = false,
            delimitedRawText = rawText,
            cancellationCheck = {}
        )
    }

    private fun parseDelimitedFile(
        sourceFile: File,
        fileName: String,
        deleteSourceOnCleanup: Boolean,
        cancellationCheck: () -> Unit
    ): AnkiDeckParseOutcome {
        return try {
            val openReader: () -> BufferedReader = {
                BufferedReader(
                    InputStreamReader(FileInputStream(sourceFile), Charsets.UTF_8),
                    64 * 1024
                )
            }
            val delimiter = detectDelimiterFromFirstLine(fileName = fileName, openReader = openReader)
            scanDelimitedStream(
                openReader = openReader,
                fileName = fileName,
                delimiter = delimiter,
                stagedSourceFile = sourceFile,
                deleteSourceOnCleanup = deleteSourceOnCleanup,
                delimitedRawText = null,
                cancellationCheck = cancellationCheck
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            logAndBuildError(
                stage = AnkiDeckImportStage.READING_NOTES,
                userMessage = ANKI_DECK_TOO_LARGE_MESSAGE,
                exactError = "OutOfMemoryError: ${oom.message ?: "Insufficient memory"}",
                throwable = oom
            )
        } catch (e: Exception) {
            logAndBuildError(
                stage = AnkiDeckImportStage.READING_NOTES,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "${e::class.java.simpleName}: ${e.message ?: "Failed reading delimited file"}",
                throwable = e
            )
        }
    }

    private fun scanDelimitedStream(
        openReader: () -> BufferedReader,
        fileName: String,
        delimiter: Char,
        stagedSourceFile: File?,
        deleteSourceOnCleanup: Boolean,
        delimitedRawText: String?,
        cancellationCheck: () -> Unit
    ): AnkiDeckParseOutcome {
        val sourceFormat = detectDelimitedSourceFormat(fileName = fileName, delimiter = delimiter)
        val deckName = deckNameFromFileName(fileName)
        val deckSlug = toDeckSlug(deckName)

        var totalCardCount = 0
        var skippedCount = 0
        var hasClozeCards = false
        var hasBasicCards = false
        val previewCards = mutableListOf<ParsedDeckCard>()

        val completedCleanly = openReader().use { reader ->
            streamDelimitedRows(
                reader = reader,
                delimiter = delimiter,
                cancellationCheck = cancellationCheck
            ) { row ->
                if (row.all { it.isBlank() } || row.size < 2) {
                    skippedCount++
                    return@streamDelimitedRows
                }
                val rawFront = row[0]
                val rawBack = row[1]
                val cleanTags = row.getOrNull(2)?.trim().orEmpty()
                val isCloze = clozePattern.containsMatchIn(rawFront)

                if (rawFront.isBlank() || (!isCloze && rawBack.isBlank())) {
                    skippedCount++
                    return@streamDelimitedRows
                }

                totalCardCount++
                if (isCloze) hasClozeCards = true else hasBasicCards = true
                if (previewCards.size < ANKI_PREVIEW_CARD_LIMIT) {
                    val (front, back) = if (isCloze) {
                        formatClozeFrontAndBack(rawFront)
                    } else {
                        rawFront to rawBack
                    }
                    previewCards.add(
                        ParsedDeckCard(
                            id = "import_deck_${deckSlug}_$totalCardCount",
                            front = front,
                            back = back,
                            tags = cleanTags,
                            isCloze = isCloze,
                            sourceFormat = sourceFormat
                        )
                    )
                }
            }
        }

        if (!completedCleanly || totalCardCount == 0) {
            val detail = if (!completedCleanly) {
                "Malformed delimited text (unterminated quote or invalid control character) in '$fileName'."
            } else {
                "No valid cards found in '$fileName' ($skippedCount rows skipped)."
            }
            return logAndBuildError(
                stage = AnkiDeckImportStage.READING_NOTES,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = detail
            )
        }

        return AnkiDeckParseOutcome.Success(
            AnkiDeckImportDraft(
                fileName = fileName,
                deckName = deckName,
                deckSlug = deckSlug,
                sourceFormat = sourceFormat,
                previewCards = previewCards,
                totalCardCount = totalCardCount,
                skippedCount = skippedCount,
                stagedSourceFile = stagedSourceFile,
                deleteStagedSourceOnCleanup = deleteSourceOnCleanup,
                hasClozeCards = hasClozeCards,
                hasBasicCards = hasBasicCards,
                delimitedDelimiter = delimiter,
                delimitedRawText = delimitedRawText
            )
        )
    }

    fun parseApkgFile(
        apkgFile: File,
        fileName: String,
        cacheDir: File,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor,
        skipMedia: Boolean = false,
        cancellationCheck: () -> Unit = {}
    ): AnkiDeckParseOutcome {
        var currentStage = AnkiDeckImportStage.READING_COLLECTION
        var tempSqliteFile: File? = null
        var sqliteDb: SQLiteDatabase? = null
        var stagedMediaDir: File? = null
        var succeeded = false
        return try {
            ZipFile(apkgFile).use { zip ->
                cancellationCheck()
                val entriesList = zip.entries().asSequence().toList()
                val anki21bEntry = entriesList.firstOrNull {
                    it.name == "collection.anki21b" || it.name.endsWith("/collection.anki21b")
                }
                val anki21Entry = entriesList.firstOrNull {
                    it.name == "collection.anki21" || it.name.endsWith("/collection.anki21")
                }
                val anki2Entry = entriesList.firstOrNull {
                    it.name == "collection.anki2" || it.name.endsWith("/collection.anki2")
                }

                val selectedEntry = anki21bEntry ?: anki21Entry ?: anki2Entry
                    ?: return logAndBuildError(
                        stage = AnkiDeckImportStage.READING_COLLECTION,
                        userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                        exactError = "Archive '$fileName' does not contain a collection file."
                    )
                val isZstdCompressed = selectedEntry == anki21bEntry

                tempSqliteFile = File.createTempFile("anki_col_", ".sqlite", cacheDir)
                zip.getInputStream(selectedEntry).use { entryStream ->
                    FileOutputStream(tempSqliteFile).use { out ->
                        if (isZstdCompressed) {
                            if (zstdDecompressor === DefaultZstdStreamDecompressor) {
                                ZstdInputStream(entryStream).use { zstdIn ->
                                    copyBounded(
                                        input = zstdIn,
                                        output = out,
                                        maxBytes = MAX_DECOMPRESSED_SQLITE_BYTES,
                                        cancellationCheck = cancellationCheck
                                    )
                                }
                            } else {
                                zstdDecompressor.decompress(entryStream, out, MAX_DECOMPRESSED_SQLITE_BYTES)
                            }
                        } else {
                            copyBounded(
                                input = entryStream,
                                output = out,
                                maxBytes = MAX_DECOMPRESSED_SQLITE_BYTES,
                                cancellationCheck = cancellationCheck
                            )
                        }
                    }
                }

                cancellationCheck()
                currentStage = AnkiDeckImportStage.READING_NOTES
                sqliteDb = SQLiteDatabase.openDatabase(
                    tempSqliteFile!!.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                )

                val parsedNotes = readApkgNotesFromSqlite(
                    db = sqliteDb!!,
                    fileName = fileName,
                    cancellationCheck = cancellationCheck
                ) ?: return logAndBuildError(
                    stage = AnkiDeckImportStage.READING_NOTES,
                    userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                    exactError = "Collection SQLite database has no valid 'notes' table or 0 readable cards."
                )

                runCatching { sqliteDb?.close() }
                sqliteDb = null

                currentStage = AnkiDeckImportStage.READING_MEDIA
                val mediaStats = if (skipMedia) {
                    val manifestEntry = entriesList.firstOrNull {
                        it.name == "media" || it.name.endsWith("/media")
                    }
                    val mappings = if (manifestEntry != null) {
                        readMediaManifestMappings(zip, manifestEntry, zstdDecompressor)
                    } else {
                        null
                    }
                    buildSkippedByOptionMediaResult(mappings)
                } else {
                    extractApkgMediaToStagingDir(
                        zip = zip,
                        entriesList = entriesList,
                        cacheDir = cacheDir,
                        deckSlug = parsedNotes.deckSlug,
                        zstdDecompressor = zstdDecompressor,
                        cancellationCheck = cancellationCheck
                    )
                }
                stagedMediaDir = mediaStats.stagedDir
                succeeded = true

                AnkiDeckParseOutcome.Success(
                    AnkiDeckImportDraft(
                        fileName = fileName,
                        deckName = parsedNotes.deckName,
                        deckSlug = parsedNotes.deckSlug,
                        sourceFormat = AnkiDeckSourceFormat.APKG,
                        previewCards = parsedNotes.previewCards,
                        totalCardCount = parsedNotes.totalCardCount,
                        skippedCount = parsedNotes.skippedCount,
                        stagedMediaDir = mediaStats.stagedDir,
                        savedMediaCount = mediaStats.savedMediaCount,
                        skippedTooLargeCount = mediaStats.skippedTooLargeCount,
                        skippedAudioVideoCount = mediaStats.skippedAudioVideoCount,
                        skippedOverLimitMediaCount = mediaStats.skippedOverLimitMediaCount,
                        skippedOtherMediaCount = mediaStats.skippedOtherMediaCount,
                        totalMediaCount = mediaStats.totalMediaCount,
                        mediaLimitExceeded = mediaStats.mediaLimitExceeded,
                        stagedSqliteFile = tempSqliteFile,
                        stagedSourceFile = null,
                        deleteStagedSourceOnCleanup = false,
                        mediaSkippedByOption = skipMedia,
                        skippedMediaDetails = mediaStats.skippedMediaDetails,
                        hasClozeCards = parsedNotes.hasClozeCards,
                        hasBasicCards = parsedNotes.hasBasicCards,
                        apkgClozeModelIds = parsedNotes.clozeModelIds
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            logAndBuildError(
                stage = currentStage,
                userMessage = ANKI_DECK_READ_ERROR_MESSAGE,
                exactError = "${e::class.java.simpleName}: ${e.message ?: "Failed reading APKG file"}",
                throwable = e
            )
        } finally {
            runCatching { sqliteDb?.close() }
            if (!succeeded) {
                AnkiDeckMediaStore.deleteStagedDir(stagedMediaDir)
                deleteSqliteWithSidecars(tempSqliteFile)
            }
        }
    }

    suspend fun streamAnkiCardBatches(
        draft: AnkiDeckImportDraft,
        batchSize: Int = ANKI_DB_BATCH_SIZE,
        nowMillis: Long = System.currentTimeMillis(),
        onBatch: suspend (List<AnkiCardEntity>) -> Unit
    ) {
        val safeBatchSize = batchSize.coerceAtLeast(1)
        val coroutineCtx = currentCoroutineContext()

        try {
            when (draft.sourceFormat) {
                AnkiDeckSourceFormat.APKG -> {
                    val sqliteFile = draft.stagedSqliteFile
                    if (sqliteFile != null && sqliteFile.exists()) {
                        streamApkgCardBatchesFromSqlite(
                            sqliteFile = sqliteFile,
                            deckName = draft.deckName,
                            deckSlug = draft.deckSlug,
                            clozeModelIds = draft.apkgClozeModelIds,
                            batchSize = safeBatchSize,
                            nowMillis = nowMillis,
                            cancellationCheck = { coroutineCtx.ensureActive() },
                            onBatch = onBatch
                        )
                    } else if (draft.previewCards.isNotEmpty()) {
                        emitCardsInBatches(
                            cards = draft.previewCards,
                            deckName = draft.deckName,
                            batchSize = safeBatchSize,
                            nowMillis = nowMillis,
                            onBatch = onBatch
                        )
                    }
                }
                AnkiDeckSourceFormat.TSV, AnkiDeckSourceFormat.CSV -> {
                    val stagedFile = draft.stagedSourceFile
                    val rawText = draft.delimitedRawText
                    when {
                        stagedFile != null && stagedFile.exists() -> {
                            streamDelimitedCardBatches(
                                openReader = {
                                    BufferedReader(
                                        InputStreamReader(FileInputStream(stagedFile), Charsets.UTF_8),
                                        64 * 1024
                                    )
                                },
                                delimiter = draft.delimitedDelimiter,
                                deckName = draft.deckName,
                                deckSlug = draft.deckSlug,
                                sourceFormat = draft.sourceFormat,
                                batchSize = safeBatchSize,
                                nowMillis = nowMillis,
                                cancellationCheck = { coroutineCtx.ensureActive() },
                                onBatch = onBatch
                            )
                        }
                        rawText != null -> {
                            streamDelimitedCardBatches(
                                openReader = { BufferedReader(StringReader(rawText)) },
                                delimiter = draft.delimitedDelimiter,
                                deckName = draft.deckName,
                                deckSlug = draft.deckSlug,
                                sourceFormat = draft.sourceFormat,
                                batchSize = safeBatchSize,
                                nowMillis = nowMillis,
                                cancellationCheck = { coroutineCtx.ensureActive() },
                                onBatch = onBatch
                            )
                        }
                        draft.previewCards.isNotEmpty() -> {
                            emitCardsInBatches(
                                cards = draft.previewCards,
                                deckName = draft.deckName,
                                batchSize = safeBatchSize,
                                nowMillis = nowMillis,
                                onBatch = onBatch
                            )
                        }
                    }
                }
            }
        } finally {
            deleteSqliteWithSidecars(draft.stagedSqliteFile)
            if (draft.deleteStagedSourceOnCleanup) {
                draft.stagedSourceFile?.delete()
            }
        }
    }

    private suspend fun streamApkgCardBatchesFromSqlite(
        sqliteFile: File,
        deckName: String,
        deckSlug: String,
        clozeModelIds: Set<Long>,
        batchSize: Int,
        nowMillis: Long,
        cancellationCheck: () -> Unit,
        onBatch: suspend (List<AnkiCardEntity>) -> Unit
    ) {
        val db = SQLiteDatabase.openDatabase(
            sqliteFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        try {
            var lastNoteId: Long? = null
            var cardIndex = 0
            val pendingBatch = ArrayList<AnkiCardEntity>(batchSize)

            while (true) {
                cancellationCheck()
                val sql = if (lastNoteId == null) {
                    "SELECT id, mid, tags, flds FROM notes ORDER BY id ASC LIMIT $ANKI_NOTE_PAGE_SIZE"
                } else {
                    "SELECT id, mid, tags, flds FROM notes WHERE id > ? ORDER BY id ASC LIMIT $ANKI_NOTE_PAGE_SIZE"
                }
                val args = if (lastNoteId == null) null else arrayOf(lastNoteId.toString())
                var rowsInPage = 0

                db.rawQuery(sql, args).use { cursor ->
                    while (cursor.moveToNext()) {
                        rowsInPage++
                        val noteId = cursor.getLong(0)
                        lastNoteId = noteId
                        val mid = cursor.getLong(1)
                        val tags = cursor.getString(2).orEmpty()
                        val flds = cursor.getString(3).orEmpty()

                        val fields = flds.split('\u001F')
                        val rawFront = fields.getOrNull(0).orEmpty()
                        val rawSecond = fields.getOrNull(1).orEmpty()
                        val isCloze = (mid in clozeModelIds) || clozePattern.containsMatchIn(rawFront)

                        if (rawFront.isBlank() || (!isCloze && (fields.size < 2 || rawSecond.isBlank()))) {
                            continue
                        }

                        val cleanTags = tags.trim().replace(Regex("\\s+"), " ")
                        val (front, back) = if (isCloze) {
                            formatClozeFrontAndBack(rawFront)
                        } else {
                            rawFront to rawSecond
                        }
                        cardIndex++
                        val track = AnkiCardTrack.forDeckImport(
                            source = AnkiDeckSourceFormat.APKG,
                            isCloze = isCloze
                        )
                        pendingBatch.add(
                            AnkiCardEntity(
                                id = "import_deck_${deckSlug}_$cardIndex",
                                track = track.name,
                                subjectTrackId = deckName,
                                front = front,
                                back = back,
                                extra = cleanTags,
                                confidenceTag = "IMPORTED",
                                isMastered = false,
                                isAiGenerated = false,
                                createdAt = nowMillis - (cardIndex - 1),
                                sourceDocumentId = "",
                                sourcePage = 0
                            )
                        )
                        if (pendingBatch.size >= batchSize) {
                            val toEmit = pendingBatch.toList()
                            pendingBatch.clear()
                            onBatch(toEmit)
                        }
                    }
                }

                if (rowsInPage < ANKI_NOTE_PAGE_SIZE) break
            }

            if (pendingBatch.isNotEmpty()) {
                val toEmit = pendingBatch.toList()
                pendingBatch.clear()
                onBatch(toEmit)
            }
        } finally {
            runCatching { db.close() }
        }
    }

    private suspend fun streamDelimitedCardBatches(
        openReader: () -> BufferedReader,
        delimiter: Char,
        deckName: String,
        deckSlug: String,
        sourceFormat: AnkiDeckSourceFormat,
        batchSize: Int,
        nowMillis: Long,
        cancellationCheck: () -> Unit,
        onBatch: suspend (List<AnkiCardEntity>) -> Unit
    ) {
        val pendingBatch = ArrayList<AnkiCardEntity>(batchSize)
        var cardIndex = 0
        val rowsBuffer = ArrayList<List<String>>(batchSize)

        openReader().use { reader ->
            streamDelimitedRows(
                reader = reader,
                delimiter = delimiter,
                cancellationCheck = cancellationCheck
            ) { row ->
                if (row.all { it.isBlank() } || row.size < 2) {
                    return@streamDelimitedRows
                }
                val rawFront = row[0]
                val rawBack = row[1]
                val isCloze = clozePattern.containsMatchIn(rawFront)
                if (rawFront.isBlank() || (!isCloze && rawBack.isBlank())) {
                    return@streamDelimitedRows
                }
                rowsBuffer.add(row)
                if (rowsBuffer.size >= batchSize) {
                    for (r in rowsBuffer) {
                        cancellationCheck()
                        cardIndex++
                        pendingBatch.add(
                            buildDelimitedCardEntity(
                                row = r,
                                deckName = deckName,
                                deckSlug = deckSlug,
                                cardIndex = cardIndex,
                                sourceFormat = sourceFormat,
                                createdAt = nowMillis - (cardIndex - 1)
                            )
                        )
                    }
                    rowsBuffer.clear()
                    onBatch(pendingBatch.toList())
                    pendingBatch.clear()
                }
            }
        }

        if (rowsBuffer.isNotEmpty()) {
            for (r in rowsBuffer) {
                cancellationCheck()
                cardIndex++
                pendingBatch.add(
                    buildDelimitedCardEntity(
                        row = r,
                        deckName = deckName,
                        deckSlug = deckSlug,
                        cardIndex = cardIndex,
                        sourceFormat = sourceFormat,
                        createdAt = nowMillis - (cardIndex - 1)
                    )
                )
            }
            rowsBuffer.clear()
            onBatch(pendingBatch.toList())
            pendingBatch.clear()
        }
    }

    private fun buildDelimitedCardEntity(
        row: List<String>,
        deckName: String,
        deckSlug: String,
        cardIndex: Int,
        sourceFormat: AnkiDeckSourceFormat,
        createdAt: Long
    ): AnkiCardEntity {
        val rawFront = row[0]
        val rawBack = row[1]
        val cleanTags = row.getOrNull(2)?.trim().orEmpty()
        val isCloze = clozePattern.containsMatchIn(rawFront)
        val (front, back) = if (isCloze) {
            formatClozeFrontAndBack(rawFront)
        } else {
            rawFront to rawBack
        }
        val track = AnkiCardTrack.forDeckImport(source = sourceFormat, isCloze = isCloze)
        return AnkiCardEntity(
            id = "import_deck_${deckSlug}_$cardIndex",
            track = track.name,
            subjectTrackId = deckName,
            front = front,
            back = back,
            extra = cleanTags,
            confidenceTag = "IMPORTED",
            isMastered = false,
            isAiGenerated = false,
            createdAt = createdAt,
            sourceDocumentId = "",
            sourcePage = 0
        )
    }

    private suspend fun emitCardsInBatches(
        cards: List<ParsedDeckCard>,
        deckName: String,
        batchSize: Int,
        nowMillis: Long,
        onBatch: suspend (List<AnkiCardEntity>) -> Unit
    ) {
        var idxOffset = 0
        cards.chunked(batchSize).forEach { chunk ->
            val entities = chunk.mapIndexed { localIdx, card ->
                val globalIdx = idxOffset + localIdx
                AnkiCardEntity(
                    id = card.id,
                    track = card.track.name,
                    subjectTrackId = deckName,
                    front = card.front,
                    back = card.back,
                    extra = card.tags,
                    confidenceTag = "IMPORTED",
                    isMastered = false,
                    isAiGenerated = false,
                    createdAt = nowMillis - globalIdx,
                    sourceDocumentId = "",
                    sourcePage = 0
                )
            }
            idxOffset += chunk.size
            onBatch(entities)
        }
    }

    suspend fun toAnkiCardEntities(
        draft: AnkiDeckImportDraft,
        nowMillis: Long = System.currentTimeMillis()
    ): List<AnkiCardEntity> {
        val out = mutableListOf<AnkiCardEntity>()
        streamAnkiCardBatches(
            draft = draft,
            batchSize = ANKI_DB_BATCH_SIZE,
            nowMillis = nowMillis
        ) { batch ->
            out.addAll(batch)
        }
        return out
    }

    private data class StagedMediaExtractionResult(
        val stagedDir: File?,
        val savedMediaCount: Int,
        val skippedTooLargeCount: Int,
        val skippedAudioVideoCount: Int,
        val skippedOverLimitMediaCount: Int,
        val skippedOtherMediaCount: Int,
        val totalMediaCount: Int,
        val mediaLimitExceeded: Boolean,
        val skippedMediaDetails: List<SkippedMediaDetail> = emptyList()
    )

    private data class MediaEntryMapping(
        val zipKey: String,
        val realFileName: String
    )

    private fun buildSkippedByOptionMediaResult(
        mappings: List<MediaEntryMapping>?
    ): StagedMediaExtractionResult {
        val list = mappings.orEmpty()
        val details = list.map { mapping ->
            val displayName = AnkiDeckMediaStore.sanitizeMediaFileName(mapping.realFileName) ?: mapping.realFileName
            SkippedMediaDetail(
                fileName = displayName,
                sizeBytes = -1L,
                reason = "Skipped because \"Skip media\" is enabled"
            )
        }
        return StagedMediaExtractionResult(
            stagedDir = null,
            savedMediaCount = 0,
            skippedTooLargeCount = 0,
            skippedAudioVideoCount = 0,
            skippedOverLimitMediaCount = 0,
            skippedOtherMediaCount = 0,
            totalMediaCount = list.size,
            mediaLimitExceeded = list.size > MAX_ANKI_MEDIA_FILES_PER_DECK,
            skippedMediaDetails = details
        )
    }

    private fun extractApkgMediaFromUriStream(
        resolver: ContentResolver,
        uri: Uri,
        cacheDir: File,
        deckSlug: String,
        cachedManifestMappings: List<MediaEntryMapping>?,
        needsSecondPassForManifest: Boolean,
        zstdDecompressor: ZstdStreamDecompressor,
        cancellationCheck: () -> Unit
    ): StagedMediaExtractionResult {
        val manifestMappings = if (cachedManifestMappings != null) {
            cachedManifestMappings
        } else if (needsSecondPassForManifest) {
            var foundManifest: List<MediaEntryMapping> = emptyList()
            resolver.openInputStream(uri)?.let { raw ->
                ZipInputStream(BufferedInputStream(raw, 64 * 1024)).use { zis ->
                    while (true) {
                        cancellationCheck()
                        val entry = zis.nextEntry ?: break
                        try {
                            if (!entry.isDirectory && (entry.name == "media" || entry.name.endsWith("/media"))) {
                                foundManifest = readMediaManifestMappingsFromStream(
                                    input = NonClosingInputStream(zis),
                                    entrySize = entry.size,
                                    zstdDecompressor = zstdDecompressor
                                )
                                break
                            }
                        } finally {
                            runCatching { zis.closeEntry() }
                        }
                    }
                }
            }
            foundManifest
        } else {
            emptyList()
        }

        val mappingsByFullKey = manifestMappings.groupBy { it.zipKey }
        val mappingsByBaseKey = manifestMappings.groupBy { it.zipKey.substringAfterLast('/') }
        val mappedFullKeys = manifestMappings.map { it.zipKey }.toHashSet()
        val mappedBaseKeys = manifestMappings.map { it.zipKey.substringAfterLast('/') }.toHashSet()
        val seenKeys = HashSet<String>()

        val stageDir = File(cacheDir, "anki_media_stage_${deckSlug}_${UUID.randomUUID().toString().take(8)}")
        stageDir.mkdirs()

        var savedMediaCount = 0
        var skippedTooLargeCount = 0
        var skippedAudioVideoCount = 0
        var skippedOverLimitMediaCount = 0
        var skippedOtherMediaCount = 0
        var totalMediaCount = 0
        val skippedDetails = mutableListOf<SkippedMediaDetail>()

        try {
            resolver.openInputStream(uri)?.let { raw ->
                ZipInputStream(BufferedInputStream(raw, 64 * 1024)).use { zis ->
                    while (true) {
                        cancellationCheck()
                        val entry = zis.nextEntry ?: break
                        try {
                            if (entry.isDirectory) continue
                            val entryName = entry.name
                            val baseName = entryName.substringAfterLast('/')
                            if (baseName == "media" || baseName.startsWith("collection.")) continue

                            val matchedMappings = when {
                                entryName in mappedFullKeys -> mappingsByFullKey[entryName].orEmpty()
                                baseName in mappedBaseKeys -> mappingsByBaseKey[baseName].orEmpty()
                                mediaExtPattern.matches(baseName) -> listOf(
                                    MediaEntryMapping(zipKey = entryName, realFileName = baseName)
                                )
                                else -> emptyList()
                            }
                            if (matchedMappings.isEmpty()) continue

                            seenKeys.add(entryName)
                            seenKeys.add(baseName)
                            val reportedSize = entry.size

                            var extractedPrimaryFile: File? = null
                            var extractedPrimaryFailed = false
                            for ((idx, mapping) in matchedMappings.withIndex()) {
                                cancellationCheck()
                                totalMediaCount++
                                val safeFileName = AnkiDeckMediaStore.sanitizeMediaFileName(mapping.realFileName)
                                if (safeFileName == null) {
                                    skippedOtherMediaCount++
                                    skippedDetails.add(
                                        SkippedMediaDetail(
                                            fileName = mapping.realFileName,
                                            sizeBytes = reportedSize,
                                            reason = "Invalid media file name"
                                        )
                                    )
                                    continue
                                }
                                if (AnkiDeckMediaStore.isAudioOrVideoFileName(safeFileName)) {
                                    skippedAudioVideoCount++
                                    skippedDetails.add(
                                        SkippedMediaDetail(
                                            fileName = safeFileName,
                                            sizeBytes = reportedSize,
                                            reason = "Audio/video media is not supported",
                                            isImage = false
                                        )
                                    )
                                    continue
                                }
                                if (savedMediaCount >= MAX_ANKI_MEDIA_FILES_PER_DECK) {
                                    skippedOverLimitMediaCount++
                                    skippedDetails.add(
                                        SkippedMediaDetail(
                                            fileName = safeFileName,
                                            sizeBytes = reportedSize,
                                            reason = "Exceeded limit of $MAX_ANKI_MEDIA_FILES_PER_DECK media files"
                                        )
                                    )
                                    continue
                                }
                                if (reportedSize > MAX_ANKI_MEDIA_FILE_BYTES) {
                                    skippedTooLargeCount++
                                    skippedDetails.add(
                                        SkippedMediaDetail(
                                            fileName = safeFileName,
                                            sizeBytes = reportedSize,
                                            reason = "Exceeds 10 MB per-file limit"
                                        )
                                    )
                                    continue
                                }

                                val destFile = try {
                                    val stageCanonical = stageDir.canonicalFile
                                    val candidate = File(stageCanonical, safeFileName).canonicalFile
                                    if (!candidate.path.startsWith(stageCanonical.path + File.separator)) {
                                        skippedOtherMediaCount++
                                        skippedDetails.add(
                                            SkippedMediaDetail(
                                                fileName = safeFileName,
                                                sizeBytes = reportedSize,
                                                reason = "Unsafe media path"
                                            )
                                        )
                                        continue
                                    }
                                    candidate
                                } catch (e: Exception) {
                                    skippedOtherMediaCount++
                                    skippedDetails.add(
                                        SkippedMediaDetail(
                                            fileName = safeFileName,
                                            sizeBytes = reportedSize,
                                            reason = "${e::class.java.simpleName}: ${e.message ?: "Invalid destination path"}"
                                        )
                                    )
                                    continue
                                }

                                val copied = if (idx > 0 && extractedPrimaryFile != null) {
                                    runCatching {
                                        extractedPrimaryFile!!.copyTo(destFile, overwrite = true)
                                        true
                                    }.getOrElse { e ->
                                        destFile.delete()
                                        skippedOtherMediaCount++
                                        skippedDetails.add(
                                            SkippedMediaDetail(
                                                fileName = safeFileName,
                                                sizeBytes = reportedSize,
                                                reason = "${e::class.java.simpleName}: ${e.message ?: "Copy failed"}"
                                            )
                                        )
                                        false
                                    }
                                } else if (extractedPrimaryFailed) {
                                    skippedOtherMediaCount++
                                    skippedDetails.add(
                                        SkippedMediaDetail(
                                            fileName = safeFileName,
                                            sizeBytes = reportedSize,
                                            reason = "Archive entry could not be read"
                                        )
                                    )
                                    false
                                } else {
                                    try {
                                        AnkiDeckMediaStore.copyMediaStreamBoundedWithOptionalZstd(
                                            input = NonClosingInputStream(zis),
                                            destFile = destFile,
                                            maxOutputBytes = MAX_ANKI_MEDIA_FILE_BYTES,
                                            zstdDecompressor = zstdDecompressor
                                        )
                                        extractedPrimaryFile = destFile
                                        true
                                    } catch (_: TooLargeMediaFileException) {
                                        extractedPrimaryFailed = true
                                        skippedTooLargeCount++
                                        val sizeForDetail = if (reportedSize >= 0L) {
                                            reportedSize
                                        } else {
                                            MAX_ANKI_MEDIA_FILE_BYTES + 1L
                                        }
                                        skippedDetails.add(
                                            SkippedMediaDetail(
                                                fileName = safeFileName,
                                                sizeBytes = sizeForDetail,
                                                reason = "Exceeds 10 MB per-file limit"
                                            )
                                        )
                                        false
                                    } catch (e: Exception) {
                                        extractedPrimaryFailed = true
                                        destFile.delete()
                                        skippedOtherMediaCount++
                                        skippedDetails.add(
                                            SkippedMediaDetail(
                                                fileName = safeFileName,
                                                sizeBytes = reportedSize,
                                                reason = "${e::class.java.simpleName}: ${e.message ?: "Could not extract media"}"
                                            )
                                        )
                                        false
                                    }
                                }

                                if (copied) {
                                    savedMediaCount++
                                }
                            }
                        } finally {
                            runCatching { zis.closeEntry() }
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            AnkiDeckMediaStore.deleteStagedDir(stageDir)
            throw ce
        } catch (t: Throwable) {
            AnkiDeckMediaStore.deleteStagedDir(stageDir)
            throw t
        }

        for (mapping in manifestMappings) {
            val base = mapping.zipKey.substringAfterLast('/')
            if (mapping.zipKey !in seenKeys && base !in seenKeys) {
                totalMediaCount++
                skippedOtherMediaCount++
                val displayName = AnkiDeckMediaStore.sanitizeMediaFileName(mapping.realFileName) ?: mapping.realFileName
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = displayName,
                        sizeBytes = -1L,
                        reason = "Missing entry '${mapping.zipKey}' in archive"
                    )
                )
            }
        }

        val mediaLimitExceeded = totalMediaCount > MAX_ANKI_MEDIA_FILES_PER_DECK
        if (savedMediaCount == 0) {
            AnkiDeckMediaStore.deleteStagedDir(stageDir)
            return StagedMediaExtractionResult(
                stagedDir = null,
                savedMediaCount = 0,
                skippedTooLargeCount = skippedTooLargeCount,
                skippedAudioVideoCount = skippedAudioVideoCount,
                skippedOverLimitMediaCount = skippedOverLimitMediaCount,
                skippedOtherMediaCount = skippedOtherMediaCount,
                totalMediaCount = totalMediaCount,
                mediaLimitExceeded = mediaLimitExceeded,
                skippedMediaDetails = skippedDetails
            )
        }

        return StagedMediaExtractionResult(
            stagedDir = stageDir,
            savedMediaCount = savedMediaCount,
            skippedTooLargeCount = skippedTooLargeCount,
            skippedAudioVideoCount = skippedAudioVideoCount,
            skippedOverLimitMediaCount = skippedOverLimitMediaCount,
            skippedOtherMediaCount = skippedOtherMediaCount,
            totalMediaCount = totalMediaCount,
            mediaLimitExceeded = mediaLimitExceeded,
            skippedMediaDetails = skippedDetails
        )
    }

    private fun extractApkgMediaToStagingDir(
        zip: ZipFile,
        entriesList: List<ZipEntry>,
        cacheDir: File,
        deckSlug: String,
        zstdDecompressor: ZstdStreamDecompressor,
        cancellationCheck: () -> Unit
    ): StagedMediaExtractionResult {
        val mediaManifestEntry = entriesList.firstOrNull {
            it.name == "media" || it.name.endsWith("/media")
        }
        val manifestMappings = if (mediaManifestEntry != null) {
            readMediaManifestMappings(zip, mediaManifestEntry, zstdDecompressor)
        } else {
            emptyList()
        }

        val mappedZipKeys = manifestMappings.map { it.zipKey }.toHashSet()
        val extraDirectMedia = entriesList.mapNotNull { entry ->
            if (entry.isDirectory) return@mapNotNull null
            val base = entry.name.substringAfterLast('/')
            if (base == "media" || base.startsWith("collection.")) return@mapNotNull null
            if (entry.name in mappedZipKeys || base in mappedZipKeys) return@mapNotNull null
            if (mediaExtPattern.matches(base)) {
                MediaEntryMapping(zipKey = entry.name, realFileName = base)
            } else {
                null
            }
        }

        val allMappings = manifestMappings + extraDirectMedia
        val totalMediaCount = allMappings.size
        if (totalMediaCount == 0) {
            return StagedMediaExtractionResult(
                stagedDir = null,
                savedMediaCount = 0,
                skippedTooLargeCount = 0,
                skippedAudioVideoCount = 0,
                skippedOverLimitMediaCount = 0,
                skippedOtherMediaCount = 0,
                totalMediaCount = 0,
                mediaLimitExceeded = false,
                skippedMediaDetails = emptyList()
            )
        }

        val entriesByFullName = entriesList.filterNot { it.isDirectory }.associateBy { it.name }
        val entriesByBaseName = entriesList.filterNot { it.isDirectory }.associateBy { it.name.substringAfterLast('/') }

        val stageDir = File(cacheDir, "anki_media_stage_${deckSlug}_${UUID.randomUUID().toString().take(8)}")
        stageDir.mkdirs()

        var savedMediaCount = 0
        var skippedTooLargeCount = 0
        var skippedAudioVideoCount = 0
        var skippedOverLimitMediaCount = 0
        var skippedOtherMediaCount = 0
        val skippedDetails = mutableListOf<SkippedMediaDetail>()
        val mediaLimitExceeded = totalMediaCount > MAX_ANKI_MEDIA_FILES_PER_DECK

        for (mapping in allMappings) {
            cancellationCheck()
            val safeFileName = AnkiDeckMediaStore.sanitizeMediaFileName(mapping.realFileName)
            val zipEntry = entriesByFullName[mapping.zipKey]
                ?: entriesByBaseName[mapping.zipKey.substringAfterLast('/')]
                ?: safeFileName?.let { entriesByBaseName[it] }
            val entrySize = zipEntry?.size ?: -1L

            if (safeFileName == null) {
                skippedOtherMediaCount++
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = mapping.realFileName,
                        sizeBytes = entrySize,
                        reason = "Invalid media file name"
                    )
                )
                continue
            }
            if (AnkiDeckMediaStore.isAudioOrVideoFileName(safeFileName)) {
                skippedAudioVideoCount++
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = safeFileName,
                        sizeBytes = entrySize,
                        reason = "Audio/video media is not supported",
                        isImage = false
                    )
                )
                continue
            }
            if (savedMediaCount >= MAX_ANKI_MEDIA_FILES_PER_DECK) {
                skippedOverLimitMediaCount++
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = safeFileName,
                        sizeBytes = entrySize,
                        reason = "Exceeded limit of $MAX_ANKI_MEDIA_FILES_PER_DECK media files"
                    )
                )
                continue
            }

            if (zipEntry == null) {
                skippedOtherMediaCount++
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = safeFileName,
                        sizeBytes = -1L,
                        reason = "Missing entry '${mapping.zipKey}' in archive"
                    )
                )
                continue
            }

            if (zipEntry.size > MAX_ANKI_MEDIA_FILE_BYTES) {
                skippedTooLargeCount++
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = safeFileName,
                        sizeBytes = zipEntry.size,
                        reason = "Exceeds 10 MB per-file limit"
                    )
                )
                continue
            }

            val destFile = try {
                val stageCanonical = stageDir.canonicalFile
                val candidate = File(stageCanonical, safeFileName).canonicalFile
                if (!candidate.path.startsWith(stageCanonical.path + File.separator)) {
                    skippedOtherMediaCount++
                    skippedDetails.add(
                        SkippedMediaDetail(
                            fileName = safeFileName,
                            sizeBytes = zipEntry.size,
                            reason = "Unsafe media path"
                        )
                    )
                    continue
                }
                candidate
            } catch (e: Exception) {
                skippedOtherMediaCount++
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = safeFileName,
                        sizeBytes = zipEntry.size,
                        reason = "${e::class.java.simpleName}: ${e.message ?: "Invalid destination path"}"
                    )
                )
                continue
            }

            val copied = try {
                zip.getInputStream(zipEntry).use { entryStream ->
                    AnkiDeckMediaStore.copyMediaStreamBoundedWithOptionalZstd(
                        input = entryStream,
                        destFile = destFile,
                        maxOutputBytes = MAX_ANKI_MEDIA_FILE_BYTES,
                        zstdDecompressor = zstdDecompressor
                    )
                }
                true
            } catch (_: TooLargeMediaFileException) {
                skippedTooLargeCount++
                val detailSize = if (zipEntry.size >= 0L) zipEntry.size else MAX_ANKI_MEDIA_FILE_BYTES + 1L
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = safeFileName,
                        sizeBytes = detailSize,
                        reason = "Exceeds 10 MB per-file limit"
                    )
                )
                false
            } catch (e: Exception) {
                destFile.delete()
                skippedOtherMediaCount++
                skippedDetails.add(
                    SkippedMediaDetail(
                        fileName = safeFileName,
                        sizeBytes = zipEntry.size,
                        reason = "${e::class.java.simpleName}: ${e.message ?: "Could not extract media"}"
                    )
                )
                false
            }

            if (copied) {
                savedMediaCount++
            }
        }

        if (savedMediaCount == 0) {
            AnkiDeckMediaStore.deleteStagedDir(stageDir)
            return StagedMediaExtractionResult(
                stagedDir = null,
                savedMediaCount = 0,
                skippedTooLargeCount = skippedTooLargeCount,
                skippedAudioVideoCount = skippedAudioVideoCount,
                skippedOverLimitMediaCount = skippedOverLimitMediaCount,
                skippedOtherMediaCount = skippedOtherMediaCount,
                totalMediaCount = totalMediaCount,
                mediaLimitExceeded = mediaLimitExceeded,
                skippedMediaDetails = skippedDetails
            )
        }

        return StagedMediaExtractionResult(
            stagedDir = stageDir,
            savedMediaCount = savedMediaCount,
            skippedTooLargeCount = skippedTooLargeCount,
            skippedAudioVideoCount = skippedAudioVideoCount,
            skippedOverLimitMediaCount = skippedOverLimitMediaCount,
            skippedOtherMediaCount = skippedOtherMediaCount,
            totalMediaCount = totalMediaCount,
            mediaLimitExceeded = mediaLimitExceeded,
            skippedMediaDetails = skippedDetails
        )
    }

    private fun readMediaManifestMappings(
        zip: ZipFile,
        mediaEntry: ZipEntry,
        zstdDecompressor: ZstdStreamDecompressor
    ): List<MediaEntryMapping> {
        if (mediaEntry.size == 0L || mediaEntry.size > MAX_DECOMPRESSED_MEDIA_MANIFEST_BYTES) {
            return emptyList()
        }
        val bytes = try {
            zip.getInputStream(mediaEntry).use { stream ->
                AnkiDeckMediaStore.readBytesWithOptionalZstd(
                    input = stream,
                    maxBytes = MAX_DECOMPRESSED_MEDIA_MANIFEST_BYTES,
                    zstdDecompressor = zstdDecompressor
                )
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return parseMediaManifestBytes(bytes)
    }

    private fun readMediaManifestMappingsFromStream(
        input: InputStream,
        entrySize: Long,
        zstdDecompressor: ZstdStreamDecompressor
    ): List<MediaEntryMapping> {
        if (entrySize == 0L || entrySize > MAX_DECOMPRESSED_MEDIA_MANIFEST_BYTES) {
            return emptyList()
        }
        val bytes = try {
            AnkiDeckMediaStore.readBytesWithOptionalZstd(
                input = input,
                maxBytes = MAX_DECOMPRESSED_MEDIA_MANIFEST_BYTES,
                zstdDecompressor = zstdDecompressor
            )
        } catch (_: Exception) {
            return emptyList()
        }
        return parseMediaManifestBytes(bytes)
    }

    private fun parseMediaManifestBytes(bytes: ByteArray): List<MediaEntryMapping> {
        if (bytes.isEmpty()) return emptyList()

        val textTrimmed = bytes.toString(Charsets.UTF_8).trim()
        if (textTrimmed.startsWith("{")) {
            return runCatching {
                val obj = JSONObject(textTrimmed)
                val out = mutableListOf<MediaEntryMapping>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val zipKey = keys.next().trim()
                    val realName = obj.optString(zipKey, "").trim()
                    if (zipKey.isNotEmpty() && realName.isNotEmpty()) {
                        out.add(MediaEntryMapping(zipKey = zipKey, realFileName = realName))
                    }
                }
                out
            }.getOrDefault(emptyList())
        }

        return parseProtobufMediaEntries(bytes)
    }

    /**
     * Parses Anki 23.10+ `MediaEntries` protobuf:
     * message MediaEntries { repeated MediaEntry entries = 1; }
     * message MediaEntry { string name = 1; uint32 size = 2; bytes sha1 = 3; optional string legacy_zip_filename = 4; }
     */
    private fun parseProtobufMediaEntries(bytes: ByteArray): List<MediaEntryMapping> {
        val result = mutableListOf<MediaEntryMapping>()
        var idx = 0
        var entryIndex = 0
        while (idx < bytes.size) {
            val (tag, nextAfterTag) = readVarint(bytes, idx) ?: break
            idx = nextAfterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (wireType) {
                0 -> {
                    val (_, nextAfterVal) = readVarint(bytes, idx) ?: break
                    idx = nextAfterVal
                }
                1 -> idx += 8
                2 -> {
                    val (len, nextAfterLen) = readVarint(bytes, idx) ?: break
                    val msgLen = len.toInt().coerceAtLeast(0)
                    val end = (nextAfterLen + msgLen).coerceAtMost(bytes.size)
                    if (fieldNumber == 1) {
                        val parsed = parseSingleProtobufMediaEntry(bytes, nextAfterLen, end, entryIndex)
                        if (parsed != null) {
                            result.add(parsed)
                        }
                        entryIndex++
                    }
                    idx = end
                }
                5 -> idx += 4
                else -> break
            }
        }
        return result
    }

    private fun parseSingleProtobufMediaEntry(
        bytes: ByteArray,
        start: Int,
        end: Int,
        entryIndex: Int
    ): MediaEntryMapping? {
        var idx = start
        var name = ""
        var legacyZipFilename: String? = null
        while (idx < end) {
            val (tag, nextAfterTag) = readVarint(bytes, idx) ?: break
            idx = nextAfterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (wireType) {
                0 -> {
                    val (_, nextAfterVal) = readVarint(bytes, idx) ?: break
                    idx = nextAfterVal
                }
                1 -> idx += 8
                2 -> {
                    val (len, nextAfterLen) = readVarint(bytes, idx) ?: break
                    val strLen = len.toInt().coerceAtLeast(0)
                    val strEnd = (nextAfterLen + strLen).coerceAtMost(end)
                    if (fieldNumber == 1) {
                        name = String(bytes, nextAfterLen, strEnd - nextAfterLen, Charsets.UTF_8).trim()
                    } else if (fieldNumber == 4) {
                        legacyZipFilename = String(bytes, nextAfterLen, strEnd - nextAfterLen, Charsets.UTF_8).trim()
                    }
                    idx = strEnd
                }
                5 -> idx += 4
                else -> break
            }
        }
        if (name.isEmpty()) return null
        val zipKey = legacyZipFilename?.takeIf { it.isNotEmpty() } ?: entryIndex.toString()
        return MediaEntryMapping(zipKey = zipKey, realFileName = name)
    }

    fun toDeckSlug(deckName: String): String {
        val cleaned = deckName
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return cleaned.ifBlank { "deck" }
    }

    private fun deckNameFromFileName(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val withoutExt = if (base.contains('.')) base.substringBeforeLast('.') else base
        return withoutExt.trim().ifBlank { "Imported Deck" }
    }

    private fun detectDelimiterFromFirstLine(
        fileName: String,
        openReader: () -> Reader
    ): Char {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext == "tsv") return '\t'
        if (ext == "csv") return ','

        val firstLine = openReader().use { reader ->
            val sb = StringBuilder()
            var inQuotes = false
            var isFirstChar = true
            var skipNextLf = false
            var count = 0
            while (count < 65536) {
                val code = reader.read()
                if (code < 0) break
                val ch = code.toChar()
                if (isFirstChar) {
                    isFirstChar = false
                    if (ch == '\uFEFF') continue
                }
                if (skipNextLf) {
                    skipNextLf = false
                    if (ch == '\n') continue
                }
                count++
                if (ch == '"') {
                    inQuotes = !inQuotes
                    sb.append(ch)
                } else if ((ch == '\n' || ch == '\r') && !inQuotes) {
                    if (ch == '\r') skipNextLf = true
                    val candidate = sb.toString()
                    if (candidate.isNotBlank()) return@use candidate
                    sb.clear()
                } else {
                    sb.append(ch)
                }
            }
            sb.toString()
        }

        return when {
            '\t' in firstLine -> '\t'
            ',' in firstLine -> ','
            else -> '\t'
        }
    }

    private fun detectDelimitedSourceFormat(fileName: String, delimiter: Char): AnkiDeckSourceFormat {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "tsv" -> AnkiDeckSourceFormat.TSV
            "csv" -> AnkiDeckSourceFormat.CSV
            else -> if (delimiter == ',') AnkiDeckSourceFormat.CSV else AnkiDeckSourceFormat.TSV
        }
    }

    private inline fun streamDelimitedRows(
        reader: Reader,
        delimiter: Char,
        cancellationCheck: () -> Unit,
        onRow: (List<String>) -> Unit
    ): Boolean {
        var currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var isFirstChar = true
        var pushedCode = -1
        var rowCounter = 0

        while (true) {
            val code = if (pushedCode >= 0) {
                val c = pushedCode
                pushedCode = -1
                c
            } else {
                reader.read()
            }
            if (code < 0) break
            var ch = code.toChar()

            if (isFirstChar) {
                isFirstChar = false
                if (ch == '\uFEFF') continue
            }

            // Normalize CRLF and CR -> LF cleanly
            if (ch == '\r') {
                val nextCode = if (pushedCode >= 0) {
                    val c = pushedCode
                    pushedCode = -1
                    c
                } else {
                    reader.read()
                }
                if (nextCode >= 0 && nextCode.toChar() != '\n') {
                    pushedCode = nextCode
                }
                ch = '\n'
            }

            if (ch == '\u0000' || (ch < ' ' && ch != '\t' && ch != '\n')) {
                return false
            }

            if (inQuotes) {
                if (ch == '"') {
                    val nextCode = if (pushedCode >= 0) {
                        val c = pushedCode
                        pushedCode = -1
                        c
                    } else {
                        reader.read()
                    }
                    if (nextCode >= 0 && nextCode.toChar() == '"') {
                        if (currentField.length >= MAX_SINGLE_DELIMITED_FIELD_CHARS) return false
                        currentField.append('"')
                    } else {
                        if (nextCode >= 0) pushedCode = nextCode
                        inQuotes = false
                    }
                } else {
                    if (currentField.length >= MAX_SINGLE_DELIMITED_FIELD_CHARS) return false
                    currentField.append(ch)
                }
            } else {
                when (ch) {
                    delimiter -> {
                        currentRow.add(currentField.toString())
                        currentField.clear()
                    }
                    '\n' -> {
                        currentRow.add(currentField.toString())
                        currentField.clear()
                        onRow(currentRow)
                        currentRow = mutableListOf()
                        rowCounter++
                        if (rowCounter % ANKI_NOTE_PAGE_SIZE == 0) {
                            cancellationCheck()
                        }
                    }
                    '"' -> {
                        if (currentField.isEmpty()) {
                            inQuotes = true
                        } else {
                            if (currentField.length >= MAX_SINGLE_DELIMITED_FIELD_CHARS) return false
                            currentField.append(ch)
                        }
                    }
                    else -> {
                        if (currentField.length >= MAX_SINGLE_DELIMITED_FIELD_CHARS) return false
                        currentField.append(ch)
                    }
                }
            }
        }

        if (inQuotes) {
            // Unclosed quote indicates truncated/damaged plain-text input
            return false
        }

        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            onRow(currentRow)
        }
        return true
    }

    private fun startsWithZipMagic(file: File): Boolean {
        if (file.length() < 4) return false
        return try {
            file.inputStream().use { stream ->
                val header = ByteArray(4)
                val read = stream.read(header)
                read == 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    (header[2] == 0x03.toByte() || header[2] == 0x05.toByte() || header[2] == 0x07.toByte())
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun queryTableNames(db: SQLiteDatabase): Set<String> {
        val result = mutableSetOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0)?.lowercase(Locale.US)
                if (!name.isNullOrBlank()) result.add(name)
            }
        }
        return result
    }

    private fun queryTableColumns(db: SQLiteDatabase, tableName: String): Set<String> {
        val cols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            while (cursor.moveToNext()) {
                val colName = cursor.getString(1)?.lowercase(Locale.US)
                if (!colName.isNullOrBlank()) cols.add(colName)
            }
        }
        return cols
    }

    private fun readDecksMap(db: SQLiteDatabase, tables: Set<String>): Map<Long, String> {
        val map = linkedMapOf<Long, String>()
        if ("decks" in tables) {
            runCatching {
                db.rawQuery("SELECT id, name FROM decks ORDER BY id ASC", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val name = cursor.getString(1).orEmpty().replace("\u001F", "::").trim()
                        if (name.isNotBlank()) {
                            map[id] = name
                        }
                    }
                }
            }
        }
        if (map.isEmpty() && "col" in tables) {
            runCatching {
                db.rawQuery("SELECT decks FROM col LIMIT 1", null).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val rawJson = cursor.getString(0).orEmpty()
                        if (rawJson.isNotBlank()) {
                            val obj = JSONObject(rawJson)
                            val keys = obj.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                val deckId = key.toLongOrNull() ?: continue
                                val name = obj.optJSONObject(key)?.optString("name")?.trim().orEmpty()
                                if (name.isNotBlank()) {
                                    map[deckId] = name
                                }
                            }
                        }
                    }
                }
            }
        }
        return map
    }

    private fun readClozeModelIds(db: SQLiteDatabase, tables: Set<String>): Set<Long> {
        val clozeIds = mutableSetOf<Long>()
        if ("notetypes" in tables) {
            val cols = queryTableColumns(db, "notetypes")
            val hasConfig = "config" in cols
            val sql = if (hasConfig) {
                "SELECT id, name, config FROM notetypes"
            } else {
                "SELECT id, name FROM notetypes"
            }
            runCatching {
                db.rawQuery(sql, null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val name = cursor.getString(1).orEmpty()
                        val isClozeName = name.contains("cloze", ignoreCase = true)
                        val isClozeConfig = if (hasConfig) {
                            val cfg = cursor.getBlob(2)
                            cfg != null && parseProtobufNotetypeKindIsCloze(cfg)
                        } else {
                            false
                        }
                        if (isClozeName || isClozeConfig) {
                            clozeIds.add(id)
                        }
                    }
                }
            }
        }
        if ("col" in tables) {
            runCatching {
                db.rawQuery("SELECT models FROM col LIMIT 1", null).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val rawJson = cursor.getString(0).orEmpty()
                        if (rawJson.isNotBlank()) {
                            val obj = JSONObject(rawJson)
                            val keys = obj.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                val mid = key.toLongOrNull() ?: continue
                                val model = obj.optJSONObject(key) ?: continue
                                val type = model.optInt("type", 0)
                                val name = model.optString("name", "")
                                if (type == 1 || name.contains("cloze", ignoreCase = true)) {
                                    clozeIds.add(mid)
                                }
                            }
                        }
                    }
                }
            }
        }
        return clozeIds
    }

    /**
     * Parses top-level field #1 (varint `kind`) from Anki notetype protobuf `Config`.
     * `kind == 1` indicates `KIND_CLOZE`.
     */
    private fun parseProtobufNotetypeKindIsCloze(bytes: ByteArray): Boolean {
        var idx = 0
        while (idx < bytes.size) {
            val (tag, nextAfterTag) = readVarint(bytes, idx) ?: return false
            idx = nextAfterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (wireType) {
                0 -> {
                    val (value, nextAfterVal) = readVarint(bytes, idx) ?: return false
                    idx = nextAfterVal
                    if (fieldNumber == 1) {
                        return value == 1L
                    }
                }
                1 -> idx += 8
                2 -> {
                    val (len, nextAfterLen) = readVarint(bytes, idx) ?: return false
                    idx = nextAfterLen + len.toInt().coerceAtLeast(0)
                }
                5 -> idx += 4
                else -> return false
            }
        }
        return false
    }

    private fun readVarint(bytes: ByteArray, startIdx: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var idx = startIdx
        while (idx < bytes.size && shift < 64) {
            val b = bytes[idx].toInt() and 0xFF
            idx++
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) {
                return result to idx
            }
            shift += 7
        }
        return null
    }

    private fun readDeckNoteCounts(db: SQLiteDatabase, tables: Set<String>): Map<Long, Int> {
        val counts = linkedMapOf<Long, Int>()
        if ("cards" !in tables) return counts
        runCatching {
            db.rawQuery(
                "SELECT c.did, COUNT(DISTINCT n.id) FROM cards c INNER JOIN notes n ON n.id = c.nid GROUP BY c.did ORDER BY MIN(c.id) ASC",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val did = cursor.getLong(0)
                    val cnt = cursor.getInt(1)
                    counts[did] = cnt
                }
            }
        }
        return counts
    }

    private fun resolvePrimaryDeckName(
        decksById: Map<Long, String>,
        countsByDeckId: Map<Long, Int>,
        fallbackFileName: String
    ): String {
        val bestNonDefaultId = countsByDeckId.entries
            .filter { (did, _) ->
                val name = decksById[did]
                did != 1L && !name.isNullOrBlank() && !name.equals("Default", ignoreCase = true)
            }
            .maxByOrNull { it.value }
            ?.key
        if (bestNonDefaultId != null) {
            return decksById[bestNonDefaultId]!!
        }

        val anyNonDefaultName = decksById.entries
            .firstOrNull { (did, name) ->
                did != 1L && !name.equals("Default", ignoreCase = true) && name.isNotBlank()
            }
            ?.value
        if (!anyNonDefaultName.isNullOrBlank()) {
            return anyNonDefaultName
        }

        val anyReferencedId = countsByDeckId.keys.firstOrNull()
        val anyName = (anyReferencedId?.let { decksById[it] }) ?: decksById.values.firstOrNull()
        return anyName?.takeIf { it.isNotBlank() } ?: deckNameFromFileName(fallbackFileName)
    }

    private class TooLargeDeckException : RuntimeException()
    private class InsufficientCollectionSpaceException(val requiredOrLimitBytes: Long) : RuntimeException()

    private data class UriMetadata(
        val displayName: String?,
        val sizeBytes: Long?
    )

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
                        val s = cursor.getLong(sizeIdx)
                        if (s >= 0L) size = s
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
}
