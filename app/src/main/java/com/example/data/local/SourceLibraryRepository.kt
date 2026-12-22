package com.example.data.local

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.github.junrar.Archive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.UUID

const val SOURCE_COPY_CHUNK_BYTES = 1024 * 1024
const val SOURCE_WARN_BYTES = 1L * 1024L * 1024L * 1024L
const val SOURCE_MAX_BYTES = 3L * 1024L * 1024L * 1024L
const val SOURCE_STORAGE_DIR_NAME = "source_library"

enum class SourceFileType(val badge: String, val extension: String, val defaultMime: String) {
    PDF("PDF", "pdf", "application/pdf"),
    APKG("APKG", "apkg", "application/octet-stream"),
    TXT("TXT", "txt", "text/plain"),
    MD("MD", "md", "text/markdown"),
    JSON("JSON", "json", "application/json"),
    CSV("CSV", "csv", "text/csv"),
    DOCX("DOCX", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    ZIP("ZIP", "zip", "application/zip"),
    RAR("RAR", "rar", "application/vnd.rar"),
    PNG("PNG", "png", "image/png"),
    JPG("JPG", "jpg", "image/jpeg");

    val isImage: Boolean
        get() = this == PNG || this == JPG
}

data class SourceFileCandidate(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long
)

data class SourceFolderScanResult(
    val supported: List<SourceFileCandidate>,
    val skippedUnsupportedCount: Int,
    val skippedRarCount: Int
)

data class SourceImportProgress(
    val fileName: String,
    val copiedBytes: Long,
    val totalBytes: Long,
    val fileIndex: Int,
    val totalFiles: Int
)

sealed interface SourceImportResult {
    data class Imported(
        val entity: SourceDocumentEntity,
        val largeFileWarning: Boolean
    ) : SourceImportResult

    data class RefusedTooLarge(
        val name: String,
        val sizeBytes: Long
    ) : SourceImportResult

    data class RefusedUnsupported(
        val name: String,
        val isRar: Boolean,
        val message: String? = null
    ) : SourceImportResult

    data class InsufficientSpace(
        val name: String,
        val requiredBytes: Long,
        val availableBytes: Long
    ) : SourceImportResult

    data class Failed(
        val name: String,
        val reason: String
    ) : SourceImportResult
}

private val MULTIPART_RAR_NAME_REGEX =
    Regex("""\.(?:part\d+(?:of\d+)?\.rar|r\d{2,}|s\d{2,})$""", RegexOption.IGNORE_CASE)

private val RAR4_MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
private val RAR5_MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

fun isMultiPartRarFileName(name: String): Boolean =
    MULTIPART_RAR_NAME_REGEX.containsMatchIn(name.trim())

fun isRarFile(name: String, mimeType: String): Boolean {
    val lowerName = name.trim().lowercase(Locale.US)
    val lowerMime = mimeType.substringBefore(';').trim().lowercase(Locale.US)
    return lowerName.endsWith(".rar") ||
        isMultiPartRarFileName(lowerName) ||
        lowerMime == "application/x-rar-compressed" ||
        lowerMime == "application/vnd.rar" ||
        lowerMime == "application/rar"
}

internal fun isMultiPartRarFile(file: File): Boolean {
    if (isMultiPartRarFileName(file.name)) return true
    val header = ByteArray(64)
    val bytesRead = runCatching {
        file.inputStream().use { input ->
            var offset = 0
            while (offset < header.size) {
                val r = input.read(header, offset, header.size - offset)
                if (r <= 0) break
                offset += r
            }
            offset
        }
    }.getOrDefault(0)

    if (bytesRead >= 13 && RAR4_MAGIC.indices.all { header[it] == RAR4_MAGIC[it] }) {
        val mainHeadType = header[9].toInt() and 0xFF
        val mainFlags = (header[10].toInt() and 0xFF) or ((header[11].toInt() and 0xFF) shl 8)
        if (mainHeadType == 0x73 && (mainFlags and 0x0001) != 0) {
            return true
        }
        val viaJunrar = runCatching {
            Archive(file).use { archive ->
                archive.mainHeader?.isMultiVolume == true ||
                    archive.fileHeaders.any { it.isSplitBefore || it.isSplitAfter }
            }
        }.getOrDefault(false)
        if (viaJunrar) return true
    } else if (bytesRead >= 16 && RAR5_MAGIC.indices.all { header[it] == RAR5_MAGIC[it] }) {
        var pos = 12 // skip 8-byte RAR5 magic + 4-byte CRC32
        fun readVint(): Long? {
            var result = 0L
            var shift = 0
            while (pos < bytesRead && shift < 64) {
                val b = header[pos++].toInt() and 0xFF
                result = result or ((b.toLong() and 0x7FL) shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return null
        }
        val headerSize = readVint()
        val headerType = readVint()
        val headerFlags = readVint()
        if (headerSize != null && headerType == 1L && headerFlags != null) {
            if ((headerFlags and 0x01L) != 0L) {
                readVint() // extra area size
            }
            val archiveFlags = readVint()
            if (archiveFlags != null && (archiveFlags and 0x01L) != 0L) {
                return true
            }
        }
    }
    return false
}

fun classifySourceFile(name: String, mimeType: String): SourceFileType? {
    val lowerName = name.trim().lowercase(Locale.US)
    if (isMultiPartRarFileName(lowerName)) return null
    val ext = lowerName.substringAfterLast('.', missingDelimiterValue = "")
    if (ext.isNotEmpty()) {
        return when (ext) {
            "pdf" -> SourceFileType.PDF
            "apkg" -> SourceFileType.APKG
            "txt" -> SourceFileType.TXT
            "md", "markdown" -> SourceFileType.MD
            "json" -> SourceFileType.JSON
            "csv" -> SourceFileType.CSV
            "docx" -> SourceFileType.DOCX
            "zip" -> SourceFileType.ZIP
            "rar" -> SourceFileType.RAR
            "png" -> SourceFileType.PNG
            "jpg", "jpeg" -> SourceFileType.JPG
            else -> null
        }
    }
    val lowerMime = mimeType.substringBefore(';').trim().lowercase(Locale.US)
    return when (lowerMime) {
        "application/pdf" -> SourceFileType.PDF
        "text/plain" -> SourceFileType.TXT
        "text/markdown", "text/x-markdown" -> SourceFileType.MD
        "application/json", "text/json" -> SourceFileType.JSON
        "text/csv", "text/comma-separated-values", "application/csv" -> SourceFileType.CSV
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> SourceFileType.DOCX
        "application/zip", "application/x-zip-compressed" -> SourceFileType.ZIP
        "application/x-rar-compressed", "application/vnd.rar", "application/rar" -> SourceFileType.RAR
        "image/png" -> SourceFileType.PNG
        "image/jpeg", "image/jpg" -> SourceFileType.JPG
        else -> null
    }
}

fun formatSourceSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun needsLargeFileWarning(sizeBytes: Long): Boolean =
    sizeBytes > SOURCE_WARN_BYTES && sizeBytes <= SOURCE_MAX_BYTES

fun exceedsMaxFileSize(sizeBytes: Long): Boolean =
    sizeBytes > SOURCE_MAX_BYTES

class SourceLibraryRepository(
    private val dao: SourceDocumentDao,
    val storageDir: File,
    private val contentResolver: ContentResolver,
    private val freeSpaceProvider: () -> Long = { queryAvailableBytes(storageDir) },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    fun observeSources(): Flow<List<SourceDocumentEntity>> = dao.observeAll()

    suspend fun getAllSources(): List<SourceDocumentEntity> = dao.getAllOnce()

    fun getAvailableFreeBytes(): Long = freeSpaceProvider().coerceAtLeast(0L)

    suspend fun inspectDocumentUri(uri: Uri): SourceFileCandidate? = withContext(Dispatchers.IO) {
        var displayName: String? = null
        var sizeBytes = -1L
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: return@withContext null
        val mimeType = runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty()
        SourceFileCandidate(
            uri = uri,
            name = resolvedName,
            mimeType = mimeType,
            sizeBytes = sizeBytes
        )
    }

    suspend fun scanFolderTree(treeUri: Uri): SourceFolderScanResult = withContext(Dispatchers.IO) {
        val supported = mutableListOf<SourceFileCandidate>()
        var skippedUnsupported = 0
        var skippedRar = 0
        val visited = mutableSetOf<String>()

        fun walk(parentDocumentId: String, depth: Int) {
            if (depth > MAX_FOLDER_DEPTH || !visited.add(parentDocumentId)) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            runCatching {
                contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        if (idIdx < 0) continue
                        val docId = cursor.getString(idIdx) ?: continue
                        val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else ""
                        val mime = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) cursor.getString(mimeIdx) else ""
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(docId, depth + 1)
                        } else if (classifySourceFile(name, mime) != null) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            supported.add(
                                SourceFileCandidate(
                                    uri = docUri,
                                    name = name.ifBlank { docId },
                                    mimeType = mime,
                                    sizeBytes = size
                                )
                            )
                        } else if (isMultiPartRarFileName(name)) {
                            skippedRar++
                        } else {
                            skippedUnsupported++
                        }
                    }
                }
            }
        }

        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        if (!rootDocId.isNullOrBlank()) {
            walk(rootDocId, 0)
        }
        SourceFolderScanResult(
            supported = supported,
            skippedUnsupportedCount = skippedUnsupported,
            skippedRarCount = skippedRar
        )
    }

    suspend fun importCandidate(
        candidate: SourceFileCandidate,
        fileIndex: Int = 1,
        totalFiles: Int = 1,
        streamOpener: (Uri) -> InputStream? = { contentResolver.openInputStream(it) },
        onProgress: (SourceImportProgress) -> Unit = {}
    ): SourceImportResult = withContext(Dispatchers.IO) {
        if (isMultiPartRarFileName(candidate.name)) {
            return@withContext SourceImportResult.RefusedUnsupported(
                name = candidate.name,
                isRar = true,
                message = SOURCE_MULTIPART_RAR_MESSAGE
            )
        }
        val fileType = classifySourceFile(candidate.name, candidate.mimeType)
            ?: return@withContext SourceImportResult.RefusedUnsupported(
                name = candidate.name,
                isRar = isRarFile(candidate.name, candidate.mimeType),
                message = if (isRarFile(candidate.name, candidate.mimeType)) SOURCE_MULTIPART_RAR_MESSAGE else null
            )

        if (exceedsMaxFileSize(candidate.sizeBytes)) {
            return@withContext SourceImportResult.RefusedTooLarge(
                name = candidate.name,
                sizeBytes = candidate.sizeBytes
            )
        }

        val availableBefore = getAvailableFreeBytes()
        if (candidate.sizeBytes > 0L && candidate.sizeBytes > availableBefore) {
            return@withContext SourceImportResult.InsufficientSpace(
                name = candidate.name,
                requiredBytes = candidate.sizeBytes,
                availableBytes = availableBefore
            )
        }

        if (!storageDir.exists()) {
            storageDir.mkdirs()
        }

        val id = idGenerator()
        val finalFile = File(storageDir, "$id.${fileType.extension}")
        val tempFile = File(storageDir, "$id.${fileType.extension}.part")
        var copiedBytes = 0L

        try {
            val input = streamOpener(candidate.uri)
                ?: return@withContext SourceImportResult.Failed(
                    name = candidate.name,
                    reason = "Could not open this file."
                )

            input.use { src ->
                tempFile.outputStream().use { dst ->
                    val buffer = ByteArray(SOURCE_COPY_CHUNK_BYTES)
                    while (true) {
                        val read = src.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue

                        val nextTotal = copiedBytes + read
                        if (exceedsMaxFileSize(nextTotal)) {
                            throw TooLargeDuringCopyException(nextTotal)
                        }
                        if (nextTotal > availableBefore) {
                            throw InsufficientSpaceDuringCopyException(nextTotal, availableBefore)
                        }

                        dst.write(buffer, 0, read)
                        copiedBytes = nextTotal
                        onProgress(
                            SourceImportProgress(
                                fileName = candidate.name,
                                copiedBytes = copiedBytes,
                                totalBytes = if (candidate.sizeBytes > 0L) candidate.sizeBytes else -1L,
                                fileIndex = fileIndex,
                                totalFiles = totalFiles
                            )
                        )
                    }
                    dst.flush()
                }
            }

            if (fileType == SourceFileType.RAR && isMultiPartRarFile(tempFile)) {
                tempFile.delete()
                finalFile.delete()
                return@withContext SourceImportResult.RefusedUnsupported(
                    name = candidate.name,
                    isRar = true,
                    message = SOURCE_MULTIPART_RAR_MESSAGE
                )
            }

            if (tempFile.exists()) {
                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
            }

            val resolvedMime = candidate.mimeType.takeIf { it.isNotBlank() } ?: fileType.defaultMime
            val entity = SourceDocumentEntity(
                id = id,
                name = candidate.name,
                mimeType = resolvedMime,
                sizeBytes = copiedBytes,
                storedPath = finalFile.absolutePath,
                importedAt = clock()
            )
            dao.insert(entity)
            SourceImportResult.Imported(
                entity = entity,
                largeFileWarning = needsLargeFileWarning(copiedBytes)
            )
        } catch (e: TooLargeDuringCopyException) {
            tempFile.delete()
            finalFile.delete()
            SourceImportResult.RefusedTooLarge(candidate.name, e.observedBytes)
        } catch (e: InsufficientSpaceDuringCopyException) {
            tempFile.delete()
            finalFile.delete()
            SourceImportResult.InsufficientSpace(
                name = candidate.name,
                requiredBytes = e.requiredBytes,
                availableBytes = e.availableBytes
            )
        } catch (e: IOException) {
            tempFile.delete()
            finalFile.delete()
            SourceImportResult.Failed(
                name = candidate.name,
                reason = e.message?.takeIf { it.isNotBlank() } ?: "Could not copy file to app storage."
            )
        } catch (e: Exception) {
            tempFile.delete()
            finalFile.delete()
            SourceImportResult.Failed(
                name = candidate.name,
                reason = e.message?.takeIf { it.isNotBlank() } ?: "Import failed."
            )
        }
    }

    suspend fun deleteSource(entity: SourceDocumentEntity) = withContext(Dispatchers.IO) {
        runCatching {
            val storageCanonical = storageDir.canonicalFile
            val targetCanonical = File(entity.storedPath).canonicalFile
            if (targetCanonical.parentFile == storageCanonical && targetCanonical.exists()) {
                targetCanonical.delete()
            }
        }
        dao.deleteById(entity.id)
    }

    private class TooLargeDuringCopyException(val observedBytes: Long) : RuntimeException()
    private class InsufficientSpaceDuringCopyException(
        val requiredBytes: Long,
        val availableBytes: Long
    ) : RuntimeException()

    companion object {
        private const val MAX_FOLDER_DEPTH = 6

        fun queryAvailableBytes(dir: File): Long {
            if (!dir.exists()) {
                dir.mkdirs()
            }
            return try {
                val stat = StatFs(dir.absolutePath)
                val avail = stat.availableBytes
                if (avail > 0L) avail else dir.usableSpace
            } catch (_: Exception) {
                dir.usableSpace
            }
        }

        fun create(context: Context, database: MedMasteryDatabase): SourceLibraryRepository {
            val appCtx = context.applicationContext
            val dir = File(appCtx.filesDir, SOURCE_STORAGE_DIR_NAME)
            return SourceLibraryRepository(
                dao = database.sourceDocumentDao(),
                storageDir = dir,
                contentResolver = appCtx.contentResolver
            )
        }
    }
}
