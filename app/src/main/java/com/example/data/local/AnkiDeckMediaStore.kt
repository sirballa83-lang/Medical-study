package com.example.data.local

import android.content.Context
import com.github.luben.zstd.ZstdInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

const val ANKI_MEDIA_ROOT_DIR = "anki_media"
const val MAX_ANKI_MEDIA_FILE_BYTES: Long = 10L * 1024L * 1024L // 10 MB
const val MAX_ANKI_MEDIA_FILES_PER_DECK = 2000

private val AUDIO_VIDEO_EXTENSIONS = setOf(
    "mp3", "wav", "ogg", "oga", "m4a", "aac", "flac", "opus", "wma", "mid", "midi", "aiff",
    "mp4", "m4v", "mov", "avi", "mkv", "webm", "3gp", "wmv", "flv", "ogv"
)

private val ZSTD_MAGIC_HEADER = byteArrayOf(
    0x28.toByte(),
    0xB5.toByte(),
    0x2F.toByte(),
    0xFD.toByte()
)

class TooLargeMediaFileException : RuntimeException("Media file exceeds 10 MB limit.")

object AnkiDeckMediaStore {

    fun getMediaRootDir(context: Context): File =
        File(context.filesDir, ANKI_MEDIA_ROOT_DIR)

    fun getDeckMediaDir(context: Context, deckSlug: String): File {
        val safeSlug = deckSlug.ifBlank { "deck" }.replace(Regex("[^a-z0-9_-]"), "_")
        return File(getMediaRootDir(context), safeSlug)
    }

    fun sanitizeMediaFileName(rawName: String): String? {
        val cleanedRaw = rawName.replace("\u0000", "").trim()
        if (cleanedRaw.isEmpty()) return null
        val segments = cleanedRaw.replace('\\', '/').split('/')
        if (segments.any { it == ".." }) return null
        val base = segments.lastOrNull()?.trim().orEmpty()
        if (base.isEmpty() || base == "." || base == "..") return null
        return base
    }

    fun isAudioOrVideoFileName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in AUDIO_VIDEO_EXTENSIONS
    }

    fun isZstdHeader(bytes: ByteArray, length: Int = bytes.size): Boolean {
        if (length < ZSTD_MAGIC_HEADER.size) return false
        return bytes[0] == ZSTD_MAGIC_HEADER[0] &&
            bytes[1] == ZSTD_MAGIC_HEADER[1] &&
            bytes[2] == ZSTD_MAGIC_HEADER[2] &&
            bytes[3] == ZSTD_MAGIC_HEADER[3]
    }

    fun readBytesWithOptionalZstd(
        input: InputStream,
        maxBytes: Long,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor
    ): ByteArray {
        val rawBuffer = ByteArrayOutputStream()
        copyStreamBounded(input, rawBuffer, maxBytes)
        val raw = rawBuffer.toByteArray()
        if (!isZstdHeader(raw)) return raw
        val decompressed = ByteArrayOutputStream()
        zstdDecompressor.decompress(raw.inputStream(), decompressed, maxBytes)
        return decompressed.toByteArray()
    }

    fun copyMediaStreamBoundedWithOptionalZstd(
        input: InputStream,
        destFile: File,
        maxOutputBytes: Long = MAX_ANKI_MEDIA_FILE_BYTES,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor
    ) {
        val prefix = ByteArray(4)
        var prefixRead = 0
        while (prefixRead < prefix.size) {
            val r = input.read(prefix, prefixRead, prefix.size - prefixRead)
            if (r < 0) break
            prefixRead += r
        }
        val combined = java.io.SequenceInputStream(
            java.io.ByteArrayInputStream(prefix, 0, prefixRead),
            input
        )
        try {
            if (isZstdHeader(prefix, prefixRead)) {
                FileOutputStream(destFile).use { out ->
                    if (zstdDecompressor === DefaultZstdStreamDecompressor) {
                        ZstdInputStream(combined).use { zstdIn ->
                            copyStreamBounded(zstdIn, out, maxOutputBytes)
                        }
                    } else {
                        zstdDecompressor.decompress(combined, out, maxOutputBytes)
                    }
                }
            } else {
                FileOutputStream(destFile).use { out ->
                    copyStreamBounded(combined, out, maxOutputBytes)
                }
            }
        } catch (t: Throwable) {
            destFile.delete()
            throw t
        }
    }

    private fun copyStreamBounded(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long
    ): Long {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw TooLargeMediaFileException()
            }
            output.write(buffer, 0, read)
        }
        return total
    }

    fun resolveSafeChildFile(dir: File?, rawFileName: String): File? {
        if (dir == null || !dir.exists() || !dir.isDirectory) return null
        val safeName = sanitizeMediaFileName(rawFileName) ?: return null
        return try {
            val dirCanonical = dir.canonicalFile
            val candidate = File(dirCanonical, safeName).canonicalFile
            val prefix = dirCanonical.path + File.separator
            if (!candidate.path.startsWith(prefix)) return null
            if (candidate.exists() && candidate.isFile) return candidate

            // Case-insensitive filename fallback within the same deck media directory only
            val matched = dirCanonical.listFiles()?.firstOrNull { child ->
                child.isFile && child.name.equals(safeName, ignoreCase = true)
            }?.canonicalFile ?: return null
            if (matched.path.startsWith(prefix)) matched else null
        } catch (_: Exception) {
            null
        }
    }

    fun promoteStagedMediaToDeck(
        context: Context,
        stagedDir: File?,
        deckSlug: String
    ) {
        val targetDir = getDeckMediaDir(context, deckSlug)
        deleteRecursively(targetDir)

        if (stagedDir == null || !stagedDir.exists() || !stagedDir.isDirectory) {
            pruneEmptyMediaRoot(context)
            return
        }

        try {
            val stagedFiles = stagedDir.listFiles()?.filter { it.isFile }.orEmpty()
            if (stagedFiles.isEmpty()) {
                pruneEmptyMediaRoot(context)
                return
            }
            targetDir.mkdirs()
            val targetCanonical = targetDir.canonicalFile
            val targetPrefix = targetCanonical.path + File.separator
            for (src in stagedFiles) {
                val safeName = sanitizeMediaFileName(src.name) ?: continue
                val dest = File(targetCanonical, safeName).canonicalFile
                if (!dest.path.startsWith(targetPrefix)) continue
                if (!src.renameTo(dest)) {
                    src.inputStream().use { input ->
                        FileOutputStream(dest).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        } finally {
            deleteRecursively(stagedDir)
        }
    }

    fun deleteDeckMediaDir(context: Context, deckSlug: String): Boolean {
        val targetDir = getDeckMediaDir(context, deckSlug)
        val deleted = deleteRecursively(targetDir)
        pruneEmptyMediaRoot(context)
        return deleted
    }

    fun deleteAllImportedDeckMedia(context: Context, deckSlugs: Iterable<String> = emptyList()) {
        deckSlugs.forEach { slug ->
            if (slug.isNotBlank()) {
                deleteRecursively(getDeckMediaDir(context, slug))
            }
        }
        val root = getMediaRootDir(context)
        deleteRecursively(root)
    }

    fun deleteStagedDir(stagedDir: File?) {
        if (stagedDir != null) {
            deleteRecursively(stagedDir)
        }
    }

    private fun pruneEmptyMediaRoot(context: Context) {
        val root = getMediaRootDir(context)
        if (root.exists() && root.isDirectory && root.listFiles().isNullOrEmpty()) {
            root.delete()
        }
    }

    private fun deleteRecursively(file: File): Boolean {
        if (!file.exists()) return true
        return file.deleteRecursively()
    }
}

class NonClosingInputStream(delegate: InputStream) : FilterInputStream(delegate) {
    override fun close() {
        // Intentionally do not close underlying ZipInputStream
    }
}

data class SkippedMediaDetail(
    val fileName: String,
    val sizeBytes: Long,
    val reason: String,
    val isImage: Boolean = !AnkiDeckMediaStore.isAudioOrVideoFileName(fileName)
) {
    val formattedSize: String
        get() = formatAnkiMediaSize(sizeBytes)
}

fun formatAnkiMediaSize(sizeBytes: Long): String = when {
    sizeBytes < 0L -> "Unknown size"
    sizeBytes < 1024L -> "$sizeBytes B"
    sizeBytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", sizeBytes / 1024.0)
    else -> String.format(Locale.US, "%.2f MB", sizeBytes / (1024.0 * 1024.0))
}

fun buildAnkiDeckMediaNotices(
    skippedTooLargeCount: Int,
    skippedAudioVideoCount: Int,
    totalMediaCount: Int,
    mediaLimitExceeded: Boolean,
    skippedOverLimitCount: Int = 0,
    skippedByUserOption: Boolean = false,
    skippedOtherCount: Int = 0
): List<String> = buildList {
    if (skippedByUserOption) {
        if (totalMediaCount > 0) {
            add("$totalMediaCount media files skipped because \"Skip media\" is enabled.")
        } else {
            add("Media skipped because \"Skip media\" is enabled.")
        }
    }
    if (skippedTooLargeCount > 0) {
        add("$skippedTooLargeCount media files skipped because they are too large.")
    }
    if (skippedAudioVideoCount > 0) {
        add("$skippedAudioVideoCount audio or video files are not supported in this version.")
    }
    if (mediaLimitExceeded) {
        val extraSuffix = if (skippedOverLimitCount > 0) {
            " ($skippedOverLimitCount extra media files skipped)"
        } else {
            ""
        }
        add(
            "This deck has $totalMediaCount media files (more than $MAX_ANKI_MEDIA_FILES_PER_DECK). " +
                "Cards were imported and extra media files beyond $MAX_ANKI_MEDIA_FILES_PER_DECK were skipped$extraSuffix."
        )
    }
    if (skippedOtherCount > 0) {
        add("$skippedOtherCount media files could not be read or had invalid paths.")
    }
}
