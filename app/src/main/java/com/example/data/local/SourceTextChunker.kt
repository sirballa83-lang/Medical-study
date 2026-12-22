package com.example.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

const val SOURCE_CHUNK_TARGET_CHARS = 1000
const val SOURCE_PAGE_TARGET_CHARS = 3000
const val SOURCE_NEEDS_OCR_LABEL = "needs OCR"
const val SOURCE_IMAGE_NOT_SEARCHABLE_LABEL = "not searchable, OCR not added yet"
const val SOURCE_MULTIPART_RAR_MESSAGE = "Select all parts together, for example part1 and part2."

enum class SourceIndexingStatus(val label: String) {
    PENDING("Pending"),
    INDEXING("Indexing"),
    INDEXED("Indexed"),
    NEEDS_OCR(SOURCE_NEEDS_OCR_LABEL),
    NOT_SEARCHABLE(SOURCE_IMAGE_NOT_SEARCHABLE_LABEL),
    SKIPPED("Skipped"),
    CANCELLED("Cancelled"),
    FAILED("Failed")
}

data class SourceIndexRecord(
    val sourceId: String,
    val status: SourceIndexingStatus,
    val statusLabel: String = status.label,
    val pageCount: Int = 0,
    val chunkCount: Int = 0,
    val updatedAt: Long = 0L,
    val message: String = "",
    val skippedEntries: List<String> = emptyList()
)

object SourceTextChunker {
    private val lineBreaksRegex = Regex("\\r\\n?")

    /**
     * Splits extracted text from a single page/card batch into chunks of roughly [targetChars]
     * characters, preserving [sourceId], 1-based [pageNumber], and sequential [chunkIndex].
     * Prefers paragraph, line, sentence, then word boundaries inside the target window.
     */
    fun splitPageTextIntoChunks(
        sourceId: String,
        pageNumber: Int,
        rawText: String,
        targetChars: Int = SOURCE_CHUNK_TARGET_CHARS,
        startChunkIndex: Int = 0
    ): List<SourceChunkEntity> {
        val safeTarget = targetChars.coerceAtLeast(100)
        val normalized = rawText.replace(lineBreaksRegex, "\n").trim()
        if (normalized.isEmpty()) return emptyList()

        if (normalized.length <= safeTarget) {
            return listOf(
                SourceChunkEntity(
                    sourceId = sourceId,
                    pageNumber = pageNumber,
                    chunkIndex = startChunkIndex,
                    text = normalized
                )
            )
        }

        val chunks = mutableListOf<SourceChunkEntity>()
        var start = 0
        var chunkIdx = startChunkIndex
        val len = normalized.length
        val minSplitOffset = (safeTarget * 2) / 3

        while (start < len) {
            val remaining = len - start
            if (remaining <= safeTarget) {
                val tail = normalized.substring(start).trim()
                if (tail.isNotEmpty()) {
                    chunks.add(
                        SourceChunkEntity(
                            sourceId = sourceId,
                            pageNumber = pageNumber,
                            chunkIndex = chunkIdx++,
                            text = tail
                        )
                    )
                }
                break
            }

            val hardEnd = start + safeTarget
            val minSplit = start + minSplitOffset
            var splitPos = normalized.lastIndexOf("\n\n", hardEnd)
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf('\n', hardEnd)
            }
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf(". ", hardEnd)
                if (splitPos >= minSplit) {
                    splitPos += 1
                }
            }
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf(' ', hardEnd)
            }
            if (splitPos <= start) {
                splitPos = hardEnd
            }

            val piece = normalized.substring(start, splitPos).trim()
            if (piece.isNotEmpty()) {
                chunks.add(
                    SourceChunkEntity(
                        sourceId = sourceId,
                        pageNumber = pageNumber,
                        chunkIndex = chunkIdx++,
                        text = piece
                    )
                )
            }

            start = splitPos
            while (start < len && normalized[start].isWhitespace()) {
                start++
            }
        }
        return chunks
    }

    /**
     * Splits a large block of plain text into logical pages of roughly [pageTargetChars]
     * characters so non-paginated formats (TXT, MD, JSON, CSV, DOCX, archive text entries)
     * can be indexed into page-numbered chunks consistently with PDFs.
     */
    fun splitTextIntoLogicalPages(
        rawText: String,
        pageTargetChars: Int = SOURCE_PAGE_TARGET_CHARS
    ): List<String> {
        val safeTarget = pageTargetChars.coerceAtLeast(200)
        val normalized = rawText.replace(lineBreaksRegex, "\n").trim()
        if (normalized.isEmpty()) return emptyList()
        if (normalized.length <= safeTarget) return listOf(normalized)

        val pages = mutableListOf<String>()
        var start = 0
        val len = normalized.length
        val minSplitOffset = (safeTarget * 2) / 3

        while (start < len) {
            val remaining = len - start
            if (remaining <= safeTarget) {
                val tail = normalized.substring(start).trim()
                if (tail.isNotEmpty()) pages.add(tail)
                break
            }

            val hardEnd = start + safeTarget
            val minSplit = start + minSplitOffset
            var splitPos = normalized.lastIndexOf("\n\n", hardEnd)
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf('\n', hardEnd)
            }
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf(". ", hardEnd)
                if (splitPos >= minSplit) splitPos += 1
            }
            if (splitPos < minSplit) {
                splitPos = normalized.lastIndexOf(' ', hardEnd)
            }
            if (splitPos <= start) {
                splitPos = hardEnd
            }

            val piece = normalized.substring(start, splitPos).trim()
            if (piece.isNotEmpty()) pages.add(piece)

            start = splitPos
            while (start < len && normalized[start].isWhitespace()) {
                start++
            }
        }
        return pages
    }
}

class SourceIndexingStatusStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getRecord(sourceId: String): SourceIndexRecord? {
        val raw = prefs.getString(keyFor(sourceId), null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val status = SourceIndexingStatus.entries.firstOrNull {
                it.name == obj.optString("status")
            } ?: SourceIndexingStatus.PENDING
            val skippedArr = obj.optJSONArray("skippedEntries")
            val skipped = buildList {
                if (skippedArr != null) {
                    for (i in 0 until skippedArr.length()) {
                        val name = skippedArr.optString(i).trim()
                        if (name.isNotEmpty()) add(name)
                    }
                }
            }
            SourceIndexRecord(
                sourceId = sourceId,
                status = status,
                statusLabel = obj.optString("statusLabel", status.label),
                pageCount = obj.optInt("pageCount", 0),
                chunkCount = obj.optInt("chunkCount", 0),
                updatedAt = obj.optLong("updatedAt", 0L),
                message = obj.optString("message", ""),
                skippedEntries = skipped
            )
        }.getOrNull()
    }

    fun getAllRecords(): Map<String, SourceIndexRecord> {
        val out = LinkedHashMap<String, SourceIndexRecord>()
        for (key in prefs.all.keys) {
            if (!key.startsWith(KEY_PREFIX)) continue
            val sourceId = key.removePrefix(KEY_PREFIX)
            getRecord(sourceId)?.let { out[sourceId] = it }
        }
        return out
    }

    fun setRecord(record: SourceIndexRecord) {
        val skippedJson = JSONArray().apply {
            record.skippedEntries.forEach { put(it) }
        }
        val json = JSONObject().apply {
            put("status", record.status.name)
            put("statusLabel", record.statusLabel)
            put("pageCount", record.pageCount)
            put("chunkCount", record.chunkCount)
            put("updatedAt", record.updatedAt)
            put("message", record.message)
            put("skippedEntries", skippedJson)
        }.toString()
        prefs.edit().putString(keyFor(record.sourceId), json).apply()
    }

    fun removeRecord(sourceId: String) {
        prefs.edit().remove(keyFor(sourceId)).apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun keyFor(sourceId: String): String = "$KEY_PREFIX$sourceId"

    companion object {
        private const val PREFS_NAME = "source_indexing_status_prefs"
        private const val KEY_PREFIX = "src_"
    }
}
