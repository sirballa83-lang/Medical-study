package com.example.data.model

import java.util.Locale

const val SUBJECT_OTHER_ID = "other"
const val LIBRARY_NOTES_NOTEBOOK_ID = "library_notes"
const val MAX_LIBRARY_FILE_BYTES = 50L * 1024L * 1024L // 50 MB
const val MAX_LIBRARY_NOTE_CHARS = 1000
const val SCANNED_PDF_WARNING_MESSAGE =
    "No text found. This looks like a scanned PDF. Text extraction is not supported yet."

enum class ReaderFontSize(val label: String, val sp: Int) {
    SMALL("Small", 14),
    MEDIUM("Medium", 17),
    LARGE("Large", 21)
}

enum class ReaderViewMode(val label: String) {
    PAGE_VIEW("Page view"),
    TEXT_VIEW("Text view")
}

const val PAGE_VIEW_NOTE_HINT = "Switch to Text view to select text and save notes."

fun formatLibrarySourceLabel(
    activeDocumentTitle: String?,
    fallbackDocumentTitle: String,
    page: Int
): String {
    val cleanActive = activeDocumentTitle?.trim().orEmpty()
    val cleanFallback = fallbackDocumentTitle.trim().ifBlank { "Document" }
    val titlePart = if (cleanActive.isNotEmpty()) cleanActive else "$cleanFallback (deleted)"
    return "From: $titlePart, p. $page"
}

enum class LibraryDocFormat(val ext: String, val canonicalMime: String, val label: String) {
    PDF("pdf", "application/pdf", "PDF"),
    TXT("txt", "text/plain", "TXT"),
    MD("md", "text/markdown", "MD")
}

data class LibrarySubjectOption(
    val id: String,
    val label: String
)

object LibrarySubjects {
    val allOptions: List<LibrarySubjectOption> =
        SubjectTrack.entries.map { LibrarySubjectOption(it.id, it.displayName) } +
            LibrarySubjectOption(SUBJECT_OTHER_ID, "Other")

    fun displayNameFor(subjectTrackId: String): String {
        return SubjectTrack.entries.firstOrNull { it.id == subjectTrackId }?.displayName ?: "Other"
    }
}

data class LibrarySearchResult(
    val documentId: String,
    val documentTitle: String,
    val subjectTrackId: String,
    val pageNumber: Int,
    val snippet: String
)

sealed interface LibraryImportState {
    data object Idle : LibraryImportState
    data class Copying(val fileName: String) : LibraryImportState
    data class Extracting(
        val fileName: String,
        val currentPage: Int,
        val totalPages: Int
    ) : LibraryImportState
    data class Success(val message: String) : LibraryImportState
    data class Warning(val message: String) : LibraryImportState
    data class Error(val message: String) : LibraryImportState
}

fun formatLibrarySize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}

const val MAX_PAGES_PER_SUMMARY_REQUEST = 20
const val DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC = 10
const val SUMMARY_PROVENANCE_NOTICE = "AI summary from your document. Verify before relying."
const val SUMMARY_TUTOR_INSTRUCTION =
    "You are a board-exam tutor. Summarize this text for USMLE Step 3 and ERMP revision. " +
        "Use headings, a high-yield bullet list, and a short 'Board pearls' section. " +
        "Do not add facts that are not in the text. " +
        "Mark every drug dose and cutoff as [CHECK] so the user verifies it against the source."

enum class SummaryLength(val label: String, val outputHint: String) {
    SHORT(
        label = "Short (~1 page)",
        outputHint = "Short: about 1 page (~350-500 words) of concise, high-yield summary."
    ),
    STANDARD(
        label = "Standard (~3 pages)",
        outputHint = "Standard: about 3 pages (~1,000-1,400 words) of thorough, high-yield summary."
    )
}

data class PageChunkRange(
    val chunkIndex: Int,
    val totalChunks: Int,
    val startPage: Int,
    val endPage: Int
) {
    val pageCount: Int get() = (endPage - startPage + 1).coerceAtLeast(1)
}

fun splitPageRangeIntoChunks(
    startPage: Int,
    endPage: Int,
    maxPagesPerChunk: Int = MAX_PAGES_PER_SUMMARY_REQUEST
): List<PageChunkRange> {
    val safeStart = startPage.coerceAtLeast(1)
    val safeEnd = endPage.coerceAtLeast(safeStart)
    val step = maxPagesPerChunk.coerceAtLeast(1)
    val pairs = mutableListOf<Pair<Int, Int>>()
    var cursor = safeStart
    while (cursor <= safeEnd) {
        val chunkEnd = minOf(cursor + step - 1, safeEnd)
        pairs.add(cursor to chunkEnd)
        cursor = chunkEnd + 1
    }
    return pairs.mapIndexed { idx, (s, e) ->
        PageChunkRange(
            chunkIndex = idx + 1,
            totalChunks = pairs.size,
            startPage = s,
            endPage = e
        )
    }
}

fun formatSummarySourceLabel(
    documentTitle: String,
    startPage: Int,
    endPage: Int
): String {
    val cleanTitle = documentTitle.trim().ifBlank { "Document" }
    return "From: $cleanTitle, pp. $startPage-$endPage"
}

const val MAX_PAGES_PER_ASK_REQUEST = 20
const val DAILY_ASK_REQUEST_LIMIT_PER_DOC = 20
const val MAX_ASK_CHAT_TURNS = 6
const val ASK_ANSWER_PROVENANCE_NOTICE = "AI answer from your document. Verify before relying."
const val ASK_STRICT_INSTRUCTION =
    "Answer only from the supplied pages. Cite page numbers like [p. 12]. " +
        "If the answer is not in the pages, reply: Not found in the pages you selected. " +
        "Do not add outside facts. Mark every drug dose and cutoff as [CHECK]."
const val ASK_GENERAL_KNOWLEDGE_INSTRUCTION =
    "Answer primarily from the supplied pages and cite page numbers like [p. 12]. " +
        "Label any statement that does not come from the pages with \"From general knowledge, verify\". " +
        "Mark every drug dose and cutoff as [CHECK]."

data class DocumentAskTurn(
    val id: String,
    val question: String,
    val answer: String,
    val startPage: Int,
    val endPage: Int,
    val allowGeneralKnowledge: Boolean,
    val createdAt: Long = System.currentTimeMillis(),
    val isSavedAsNote: Boolean = false
)

fun askInstructionFor(allowGeneralKnowledge: Boolean): String =
    if (allowGeneralKnowledge) ASK_GENERAL_KNOWLEDGE_INSTRUCTION else ASK_STRICT_INSTRUCTION

fun defaultAskPageRange(
    currentOrLastPage: Int,
    totalDocumentPages: Int
): Pair<Int, Int> {
    val safeTotal = totalDocumentPages.coerceAtLeast(1)
    val start = currentOrLastPage.coerceIn(1, safeTotal)
    val end = (start + 2).coerceAtMost(safeTotal)
    return start to end
}
