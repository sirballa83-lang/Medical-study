package com.example.data.local

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.AnkiCardTrack
import com.github.luben.zstd.ZstdInputStream
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipFile

const val MAX_ANKI_DECK_BYTES: Long = 50L * 1024L * 1024L // 50 MB
private const val MAX_DECOMPRESSED_SQLITE_BYTES: Long = 150L * 1024L * 1024L
const val ANKI_DECK_READ_ERROR_MESSAGE =
    "This file could not be read. Check that it is an Anki deck or a plain text file."
const val ANKI_DECK_TOO_LARGE_MESSAGE =
    "This file is larger than 50 MB. Please choose a smaller deck file."
const val ANKI_DECK_MEDIA_SKIPPED_MESSAGE =
    "Media in this deck is not imported in this version."

data class ParsedDeckCard(
    val id: String,
    val front: String,
    val back: String,
    val tags: String,
    val isCloze: Boolean
)

data class AnkiDeckImportDraft(
    val fileName: String,
    val deckName: String,
    val deckSlug: String,
    val cards: List<ParsedDeckCard>,
    val skippedCount: Int,
    val hasSkippedMedia: Boolean
)

data class AnkiDeckImportSummary(
    val deckName: String,
    val totalSaved: Int,
    val skippedCount: Int,
    val hasSkippedMedia: Boolean
)

sealed interface AnkiDeckParseOutcome {
    data class Success(val draft: AnkiDeckImportDraft) : AnkiDeckParseOutcome
    data class Error(val message: String) : AnkiDeckParseOutcome
}

sealed interface AnkiDeckImportUiState {
    data object Idle : AnkiDeckImportUiState
    data class Loading(val fileName: String) : AnkiDeckImportUiState
    data class Preview(val draft: AnkiDeckImportDraft) : AnkiDeckImportUiState
    data class Saved(val summary: AnkiDeckImportSummary) : AnkiDeckImportUiState
    data class Error(val message: String) : AnkiDeckImportUiState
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
    onExceed: () -> Throwable = { IllegalStateException("File exceeds maximum allowed size ($maxBytes bytes).") }
): Long {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) {
            throw onExceed()
        }
        output.write(buffer, 0, read)
    }
    return total
}

object AnkiDeckImporter {

    private val clozePattern = Regex("\\{\\{c\\d+::")
    private val mediaDigitEntryPattern = Regex("^\\d+$")
    private val mediaExtPattern = Regex(
        ".*\\.(png|jpg|jpeg|gif|webp|svg|bmp|mp3|wav|ogg|m4a|aac|flac)$",
        RegexOption.IGNORE_CASE
    )
    private val mediaHtmlOrAudioRefPattern = Regex(
        "(\\[sound:[^\\]]+]|<img\\b[^>]*>)",
        RegexOption.IGNORE_CASE
    )
    private val unsupportedExtensions = setOf(
        "pdf", "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg",
        "mp3", "wav", "ogg", "m4a", "mp4", "mov", "avi",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "exe", "apk"
    )

    fun parseFromUri(
        context: Context,
        uri: Uri,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor
    ): AnkiDeckParseOutcome {
        val resolver = context.contentResolver
        val metadata = queryUriMetadata(resolver, uri)
        if (metadata.sizeBytes != null && metadata.sizeBytes > MAX_ANKI_DECK_BYTES) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE)
        }
        val fileName = metadata.displayName?.takeIf { it.isNotBlank() } ?: "imported_deck"
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in unsupportedExtensions) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }

        val tempSourceFile = File.createTempFile("anki_src_", ".tmp", context.cacheDir)
        return try {
            val copiedBytes = resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempSourceFile).use { out ->
                    copyBounded(input, out, MAX_ANKI_DECK_BYTES) { TooLargeDeckException() }
                }
            } ?: return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)

            if (copiedBytes == 0L) {
                return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
            }

            parseFile(
                sourceFile = tempSourceFile,
                fileName = fileName,
                cacheDir = context.cacheDir,
                zstdDecompressor = zstdDecompressor
            )
        } catch (e: TooLargeDeckException) {
            AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE)
        } catch (_: OutOfMemoryError) {
            AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE)
        } catch (_: Exception) {
            AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        } finally {
            tempSourceFile.delete()
        }
    }

    fun parseFile(
        sourceFile: File,
        fileName: String,
        cacheDir: File,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor
    ): AnkiDeckParseOutcome {
        if (!sourceFile.exists() || !sourceFile.canRead()) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }
        if (sourceFile.length() > MAX_ANKI_DECK_BYTES) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE)
        }
        if (sourceFile.length() == 0L) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }

        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in unsupportedExtensions) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }

        val isZipMagic = startsWithZipMagic(sourceFile)
        return when {
            ext == "apkg" || isZipMagic -> parseApkgFile(
                apkgFile = sourceFile,
                fileName = fileName,
                cacheDir = cacheDir,
                zstdDecompressor = zstdDecompressor
            )
            ext == "tsv" || ext == "csv" || ext == "txt" || !fileName.contains('.') || ext.isNotEmpty() -> {
                val rawText = try {
                    sourceFile.readText(Charsets.UTF_8)
                } catch (_: Exception) {
                    return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
                }
                parseDelimitedText(rawText = rawText, fileName = fileName)
            }
            else -> AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }
    }

    fun parseDelimitedText(
        rawText: String,
        fileName: String
    ): AnkiDeckParseOutcome {
        val cleanedRaw = rawText.removePrefix("\uFEFF")
        val hasBinaryControlChar = cleanedRaw.any { ch ->
            ch == '\u0000' || (ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r')
        }
        if (cleanedRaw.isBlank() || hasBinaryControlChar) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }
        if (cleanedRaw.toByteArray(Charsets.UTF_8).size > MAX_ANKI_DECK_BYTES) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_TOO_LARGE_MESSAGE)
        }

        val normalized = cleanedRaw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trimEnd('\n')

        if (normalized.isBlank()) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }

        val delimiter = detectDelimiter(fileName = fileName, text = normalized)
        val rows = parseDelimitedRows(text = normalized, delimiter = delimiter)
            ?: return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)

        val deckName = deckNameFromFileName(fileName)
        val deckSlug = toDeckSlug(deckName)

        var skippedCount = 0
        val parsedCards = mutableListOf<ParsedDeckCard>()

        for (row in rows) {
            if (row.all { it.isBlank() }) {
                skippedCount++
                continue
            }
            if (row.size < 2) {
                skippedCount++
                continue
            }
            val front = row[0].trim()
            val rawBack = row[1].trim()
            val tags = row.getOrNull(2)?.trim().orEmpty()
            val isCloze = clozePattern.containsMatchIn(front)

            if (front.isBlank() || (!isCloze && rawBack.isBlank())) {
                skippedCount++
                continue
            }

            val cardIndex = parsedCards.size + 1
            parsedCards.add(
                ParsedDeckCard(
                    id = "import_deck_${deckSlug}_$cardIndex",
                    front = front,
                    back = rawBack,
                    tags = tags,
                    isCloze = isCloze
                )
            )
        }

        if (parsedCards.isEmpty()) {
            return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        }

        return AnkiDeckParseOutcome.Success(
            AnkiDeckImportDraft(
                fileName = fileName,
                deckName = deckName,
                deckSlug = deckSlug,
                cards = parsedCards,
                skippedCount = skippedCount,
                hasSkippedMedia = false
            )
        )
    }

    fun parseApkgFile(
        apkgFile: File,
        fileName: String,
        cacheDir: File,
        zstdDecompressor: ZstdStreamDecompressor = DefaultZstdStreamDecompressor
    ): AnkiDeckParseOutcome {
        var tempSqliteFile: File? = null
        var sqliteDb: SQLiteDatabase? = null
        return try {
            ZipFile(apkgFile).use { zip ->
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
                    ?: return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
                val isZstdCompressed = selectedEntry == anki21bEntry

                var hasSkippedMedia = entriesList.any { entry ->
                    val base = entry.name.substringAfterLast('/')
                    mediaDigitEntryPattern.matches(base) || mediaExtPattern.matches(base)
                }

                if (!hasSkippedMedia) {
                    val mediaEntry = entriesList.firstOrNull {
                        it.name == "media" || it.name.endsWith("/media")
                    }
                    if (mediaEntry != null && mediaEntry.size in 3L..5_000_000L) {
                        val mediaText = zip.getInputStream(mediaEntry).use {
                            it.readBytes().toString(Charsets.UTF_8).trim()
                        }
                        if (mediaText.isNotEmpty() && mediaText != "{}") {
                            hasSkippedMedia = true
                        }
                    }
                }

                tempSqliteFile = File.createTempFile("anki_col_", ".sqlite", cacheDir)
                zip.getInputStream(selectedEntry).use { entryStream ->
                    FileOutputStream(tempSqliteFile).use { out ->
                        if (isZstdCompressed) {
                            zstdDecompressor.decompress(entryStream, out, MAX_DECOMPRESSED_SQLITE_BYTES)
                        } else {
                            copyBounded(entryStream, out, MAX_DECOMPRESSED_SQLITE_BYTES)
                        }
                    }
                }

                sqliteDb = SQLiteDatabase.openDatabase(
                    tempSqliteFile!!.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                )

                val db = sqliteDb!!
                val tables = queryTableNames(db)
                if ("notes" !in tables) {
                    return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
                }

                val decksById = readDecksMap(db, tables)
                val clozeModelIds = readClozeModelIds(db, tables)
                val noteToDeckId = readNoteDeckIdMap(db, tables)

                val rawNotes = mutableListOf<RawApkgNote>()
                db.rawQuery("SELECT id, mid, tags, flds FROM notes ORDER BY id ASC", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val noteId = cursor.getLong(0)
                        val mid = cursor.getLong(1)
                        val tags = cursor.getString(2).orEmpty()
                        val flds = cursor.getString(3).orEmpty()
                        rawNotes.add(RawApkgNote(id = noteId, mid = mid, tags = tags, flds = flds))
                    }
                }

                val primaryDeckName = resolvePrimaryDeckName(
                    decksById = decksById,
                    noteToDeckId = noteToDeckId,
                    rawNotes = rawNotes,
                    fallbackFileName = fileName
                )
                val deckSlug = toDeckSlug(primaryDeckName)

                var skippedCount = 0
                val parsedCards = mutableListOf<ParsedDeckCard>()

                for (note in rawNotes) {
                    val fields = note.flds.split('\u001F')
                    val front = fields.getOrNull(0)?.trim().orEmpty()
                    val second = fields.getOrNull(1)?.trim().orEmpty()
                    val cleanTags = note.tags.trim().replace(Regex("\\s+"), " ")
                    val isCloze = (note.mid in clozeModelIds) || clozePattern.containsMatchIn(front)

                    if (mediaHtmlOrAudioRefPattern.containsMatchIn(note.flds)) {
                        hasSkippedMedia = true
                    }

                    if (front.isBlank() || (!isCloze && (fields.size < 2 || second.isBlank()))) {
                        skippedCount++
                        continue
                    }

                    val back = if (isCloze) "" else second
                    val cardIndex = parsedCards.size + 1
                    parsedCards.add(
                        ParsedDeckCard(
                            id = "import_deck_${deckSlug}_$cardIndex",
                            front = front,
                            back = back,
                            tags = cleanTags,
                            isCloze = isCloze
                        )
                    )
                }

                if (parsedCards.isEmpty()) {
                    return AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
                }

                AnkiDeckParseOutcome.Success(
                    AnkiDeckImportDraft(
                        fileName = fileName,
                        deckName = primaryDeckName,
                        deckSlug = deckSlug,
                        cards = parsedCards,
                        skippedCount = skippedCount,
                        hasSkippedMedia = hasSkippedMedia
                    )
                )
            }
        } catch (_: Exception) {
            AnkiDeckParseOutcome.Error(ANKI_DECK_READ_ERROR_MESSAGE)
        } finally {
            runCatching { sqliteDb?.close() }
            tempSqliteFile?.let { file ->
                file.delete()
                File("${file.absolutePath}-wal").delete()
                File("${file.absolutePath}-shm").delete()
                File("${file.absolutePath}-journal").delete()
            }
        }
    }

    fun toAnkiCardEntities(
        draft: AnkiDeckImportDraft,
        nowMillis: Long = System.currentTimeMillis()
    ): List<AnkiCardEntity> {
        return draft.cards.mapIndexed { idx, card ->
            AnkiCardEntity(
                id = card.id,
                track = if (card.isCloze) AnkiCardTrack.CLOZE_TSV.name else AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
                subjectTrackId = draft.deckName,
                front = card.front,
                back = card.back,
                extra = card.tags,
                confidenceTag = "IMPORTED",
                isMastered = false,
                isAiGenerated = false,
                createdAt = nowMillis - idx,
                sourceDocumentId = "",
                sourcePage = 0
            )
        }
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

    private fun detectDelimiter(fileName: String, text: String): Char {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext == "tsv") return '\t'
        if (ext == "csv") return ','

        val firstLine = extractFirstLogicalLine(text)
        return when {
            '\t' in firstLine -> '\t'
            ',' in firstLine -> ','
            else -> '\t'
        }
    }

    private fun extractFirstLogicalLine(text: String): String {
        val sb = StringBuilder()
        var inQuotes = false
        for (i in text.indices) {
            val ch = text[i]
            if (ch == '"') {
                inQuotes = !inQuotes
            } else if (ch == '\n' && !inQuotes) {
                val candidate = sb.toString()
                if (candidate.isNotBlank()) return candidate
                sb.clear()
                continue
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    private fun parseDelimitedRows(text: String, delimiter: Char): List<List<String>>? {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        currentField.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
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
                        rows.add(currentRow)
                        currentRow = mutableListOf()
                    }
                    '"' -> {
                        if (currentField.isEmpty()) {
                            inQuotes = true
                        } else {
                            currentField.append(ch)
                        }
                    }
                    else -> currentField.append(ch)
                }
            }
            i++
        }

        if (inQuotes) {
            // Unclosed quote indicates truncated/damaged plain-text input
            return null
        }

        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            rows.add(currentRow)
        }
        return rows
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

    private data class RawApkgNote(
        val id: Long,
        val mid: Long,
        val tags: String,
        val flds: String
    )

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

    private fun readNoteDeckIdMap(db: SQLiteDatabase, tables: Set<String>): Map<Long, Long> {
        val map = mutableMapOf<Long, Long>()
        if ("cards" !in tables) return map
        runCatching {
            db.rawQuery("SELECT nid, did FROM cards ORDER BY id ASC", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val nid = cursor.getLong(0)
                    val did = cursor.getLong(1)
                    val existing = map[nid]
                    if (existing == null || (existing == 1L && did != 1L)) {
                        map[nid] = did
                    }
                }
            }
        }
        return map
    }

    private fun resolvePrimaryDeckName(
        decksById: Map<Long, String>,
        noteToDeckId: Map<Long, Long>,
        rawNotes: List<RawApkgNote>,
        fallbackFileName: String
    ): String {
        val countsByDeckId = linkedMapOf<Long, Int>()
        for (note in rawNotes) {
            val did = noteToDeckId[note.id] ?: continue
            countsByDeckId[did] = (countsByDeckId[did] ?: 0) + 1
        }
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
