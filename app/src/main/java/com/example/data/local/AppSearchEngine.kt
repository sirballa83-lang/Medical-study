package com.example.data.local

import com.example.data.model.AnkiCardTrack
import com.example.data.model.AppSearchGroup
import com.example.data.model.AppSearchResultItem
import com.example.data.model.AppSearchTarget
import com.example.data.model.SubjectTrack
import com.example.data.model.formatLibrarySourceLabel
import java.util.Locale

object AppSearchEngine {

    private val whitespaceRegex = Regex("\\s+")
    private val ftsTokenRegex = Regex("[\\p{L}\\p{N}]+")

    fun normalizeQuery(rawQuery: String): String =
        rawQuery.trim().replace(whitespaceRegex, " ")

    /**
     * Converts an arbitrary user query into a safe SQLite FTS4 MATCH expression.
     * Lowercases all tokens so FTS4 keywords (AND/OR/NOT/NEAR) are treated as plain words,
     * and appends '*' for prefix matching. Returns "" when no alphanumeric tokens exist.
     */
    fun buildFtsMatchQuery(rawQuery: String): String {
        val tokens = ftsTokenRegex.findAll(normalizeQuery(rawQuery))
            .map { it.value.lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
            .toList()
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" ") { "$it*" }
    }

    fun toSearchIndexEntity(vignette: VignetteEntity): SearchIndexEntity = SearchIndexEntity(
        sourceGroup = AppSearchGroup.QBANK.name,
        itemId = vignette.id,
        titleText = vignette.title,
        // Test Mode rule: index strictly stem + options; never correctOption, probe hint, or phases 2-5.
        bodyText = listOf(
            vignette.clinicalVignette,
            vignette.optionA,
            vignette.optionB,
            vignette.optionC,
            vignette.optionD,
            vignette.optionE
        ).joinToString(" ")
    )

    fun toSearchIndexEntity(note: NotebookNoteEntity): SearchIndexEntity? {
        if (note.id == PHASE2_SYNC_NOTE_ID || note.notebookId == "phase2_sync") return null
        return SearchIndexEntity(
            sourceGroup = AppSearchGroup.NOTES.name,
            itemId = note.id,
            titleText = note.title,
            bodyText = listOf(
                note.speakerFaculty,
                note.examFocus,
                note.primaryTopics,
                note.cleanedMarkdown,
                note.auditCorrectionNote,
                note.userComment
            ).joinToString(" ")
        )
    }

    fun toSearchIndexEntity(page: DocumentPageEntity, resolvedPageId: Long = page.id): SearchIndexEntity =
        SearchIndexEntity(
            sourceGroup = AppSearchGroup.LIBRARY_PAGES.name,
            itemId = resolvedPageId.toString(),
            titleText = "",
            bodyText = page.text
        )

    fun toSearchIndexEntity(card: AnkiCardEntity): SearchIndexEntity = SearchIndexEntity(
        sourceGroup = AppSearchGroup.ANKI.name,
        itemId = card.id,
        titleText = "",
        bodyText = listOf(card.front, card.back, card.extra).joinToString(" ")
    )

    fun toSearchIndexEntity(message: TutorMessageEntity, resolvedMessageId: Long = message.id): SearchIndexEntity =
        SearchIndexEntity(
            sourceGroup = AppSearchGroup.TUTOR.name,
            itemId = resolvedMessageId.toString(),
            titleText = message.modeLabel,
            bodyText = listOf(message.content, message.groundingSources).joinToString(" ")
        )

    fun extractMatchSnippet(
        candidates: List<String>,
        query: String,
        radius: Int = 55
    ): String {
        val cleanQuery = normalizeQuery(query)
        if (cleanQuery.isEmpty()) return ""

        for (candidate in candidates) {
            val normalized = candidate.replace(whitespaceRegex, " ").trim()
            if (normalized.isEmpty()) continue
            val idx = normalized.indexOf(cleanQuery, ignoreCase = true)
            if (idx >= 0) {
                val start = (idx - radius).coerceAtLeast(0)
                val end = (idx + cleanQuery.length + radius).coerceAtMost(normalized.length)
                val window = normalized.substring(start, end).trim()
                val prefix = if (start > 0) "…" else ""
                val suffix = if (end < normalized.length) "…" else ""
                return "$prefix$window$suffix"
            }
        }

        val fallback = candidates.firstOrNull { it.isNotBlank() }
            ?.replace(whitespaceRegex, " ")
            ?.trim()
            .orEmpty()
        return if (fallback.length > radius * 2) {
            "${fallback.take(radius * 2).trim()}…"
        } else {
            fallback
        }
    }

    private val htmlBreakTagPattern = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val htmlBlockEndTagPattern = Regex("</(?:div|p|tr|li|h[1-6]|blockquote)>", RegexOption.IGNORE_CASE)
    private val htmlCellEndTagPattern = Regex("</(?:td|th)>", RegexOption.IGNORE_CASE)
    private val htmlAnyTagPattern = Regex("</?[a-zA-Z!][^>]*>")

    fun cleanAnkiMarkup(raw: String, preserveNewlines: Boolean = false): String {
        val separator = if (preserveNewlines) "\n" else " "
        val cellSep = if (preserveNewlines) " | " else " "
        val decoded = raw
            .replace(htmlBreakTagPattern, separator)
            .replace(htmlBlockEndTagPattern, separator)
            .replace(htmlCellEndTagPattern, cellSep)
            .replace(htmlAnyTagPattern, "")
            .replace("**", "")
            .replace("&nbsp;", " ")
            .replace("&#160;", " ")
            .replace("&gt;", ">")
            .replace("&lt;", "<")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")

        return if (preserveNewlines) {
            decoded.lines()
                .map { it.replace(Regex("[ \\t]+"), " ").trim() }
                .dropWhile { it.isEmpty() }
                .dropLastWhile { it.isEmpty() }
                .joinToString("\n")
        } else {
            decoded.replace(whitespaceRegex, " ").trim()
        }
    }

    fun fromVignetteRow(row: VignetteSearchRow, query: String): AppSearchResultItem {
        val subjectLabel = SubjectTrack.entries.find { it.id == row.subjectTrackId }?.shortName
            ?: row.subjectTrackId
        val optionCandidates = listOf(
            row.optionA.takeIf { it.isNotBlank() }?.let { "A: $it" },
            row.optionB.takeIf { it.isNotBlank() }?.let { "B: $it" },
            row.optionC.takeIf { it.isNotBlank() }?.let { "C: $it" },
            row.optionD.takeIf { it.isNotBlank() }?.let { "D: $it" },
            row.optionE.takeIf { it.isNotBlank() }?.let { "E: $it" }
        ).filterNotNull()

        // Search strictly stem + options + title; never expose correctOption, probe hint, or phases 2-5.
        val snippet = extractMatchSnippet(
            candidates = listOf(row.clinicalVignette, row.title) + optionCandidates,
            query = query
        )
        return AppSearchResultItem(
            key = "qbank_${row.id}",
            group = AppSearchGroup.QBANK,
            title = row.title.ifBlank { "Clinical Vignette" },
            subtitle = "$subjectLabel · QBank stem & options",
            snippet = snippet,
            target = AppSearchTarget.QBank(
                vignetteId = row.id,
                subjectTrackId = row.subjectTrackId
            )
        )
    }

    fun fromNotebookNoteRow(row: NotebookNoteSearchRow, query: String): AppSearchResultItem {
        val isLibraryNote = row.sourceDocumentId.isNotBlank()
        val notebookTitle = SeedNotebookData.notebookSpecs
            .find { it.id == row.notebookId }
            ?.title
            ?: if (isLibraryNote) "Library Notes" else row.notebookId
        val subtitle = if (isLibraryNote && row.sourcePage > 0) {
            "Library Notes · ${row.speakerFaculty.ifBlank { "Document" }} (p. ${row.sourcePage})"
        } else {
            notebookTitle
        }
        val snippet = extractMatchSnippet(
            candidates = listOf(
                row.cleanedMarkdown,
                row.userComment,
                row.title,
                row.auditCorrectionNote,
                row.speakerFaculty
            ),
            query = query
        )
        return AppSearchResultItem(
            key = "note_${row.id}",
            group = AppSearchGroup.NOTES,
            title = row.title.ifBlank {
                row.cleanedMarkdown.lineSequence().firstOrNull()?.take(70).orEmpty().ifBlank { "Study Note" }
            },
            subtitle = subtitle,
            snippet = snippet,
            target = AppSearchTarget.NotebookNote(
                noteId = row.id,
                notebookId = row.notebookId,
                sourceDocumentId = row.sourceDocumentId,
                sourcePage = row.sourcePage
            )
        )
    }

    fun fromDocumentPageRow(row: DocumentSearchRow, query: String): AppSearchResultItem {
        val snippet = extractMatchSnippet(
            candidates = listOf(row.pageText),
            query = query
        )
        return AppSearchResultItem(
            key = "page_${row.documentId}_${row.pageNumber}",
            group = AppSearchGroup.LIBRARY_PAGES,
            title = row.documentTitle.ifBlank { "Library Document" },
            subtitle = "Page ${row.pageNumber}",
            snippet = snippet,
            target = AppSearchTarget.LibraryPage(
                documentId = row.documentId,
                pageNumber = row.pageNumber
            )
        )
    }

    fun fromAnkiRow(row: AnkiSearchRow, query: String): AppSearchResultItem {
        val cleanFront = cleanAnkiMarkup(row.front)
        val cleanBack = cleanAnkiMarkup(row.back)
        val cleanExtra = cleanAnkiMarkup(row.extra)
        val isImportedDeck = row.id.startsWith("import_deck_")
        val deckSlug = if (isImportedDeck) AnkiDeckImporter.toDeckSlug(row.subjectTrackId) else ""
        val parsedTrack = AnkiCardTrack.fromName(row.track)
        val subtitle = if (isImportedDeck) {
            val trackLabel = parsedTrack?.shortBadge ?: "Imported Deck"
            "$trackLabel · ${row.subjectTrackId.ifBlank { "Deck" }}"
        } else {
            val subjectLabel = SubjectTrack.entries.find { it.id == row.subjectTrackId }?.shortName
                ?: row.subjectTrackId
            "$subjectLabel · ${if (row.track == "CLOZE_TSV") "Cloze TSV" else "Basic HTML"}"
        }
        val snippet = extractMatchSnippet(
            candidates = listOf(cleanFront, cleanBack, cleanExtra),
            query = query
        )
        return AppSearchResultItem(
            key = "anki_${row.id}",
            group = AppSearchGroup.ANKI,
            title = cleanFront.take(80).ifBlank { "Anki Card" },
            subtitle = subtitle,
            snippet = snippet,
            target = AppSearchTarget.AnkiCard(
                cardId = row.id,
                trackName = row.track,
                isImportedDeck = isImportedDeck,
                deckSlug = deckSlug
            )
        )
    }

    fun fromTutorRow(row: TutorSearchRow, query: String): AppSearchResultItem {
        val senderLabel = if (row.role == "user") "You" else row.modeLabel.ifBlank { "Socratic Tutor" }
        val snippet = extractMatchSnippet(
            candidates = listOf(row.content, row.groundingSources, row.modeLabel),
            query = query
        )
        return AppSearchResultItem(
            key = "tutor_${row.id}",
            group = AppSearchGroup.TUTOR,
            title = senderLabel,
            subtitle = if (row.role == "user") "Your question" else "Tutor response",
            snippet = snippet,
            target = AppSearchTarget.TutorMessage(messageId = row.id)
        )
    }

    fun buildWholeNoteCopyText(
        note: NotebookNoteEntity,
        activeDocumentTitle: String? = null
    ): String = buildString {
        if (note.sourceDocumentId.isNotBlank()) {
            val sourceLabel = formatLibrarySourceLabel(
                activeDocumentTitle = activeDocumentTitle,
                fallbackDocumentTitle = note.speakerFaculty,
                page = note.sourcePage
            )
            append(sourceLabel)
            append("\n\n")
            append(note.cleanedMarkdown.trim())
            if (note.userComment.isNotBlank()) {
                append("\n\nComment: ")
                append(note.userComment.trim())
            }
        } else {
            if (note.title.isNotBlank()) {
                append(note.title.trim())
                append("\n")
            }
            val meta = listOf(note.speakerFaculty.trim(), note.examFocus.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
            if (meta.isNotBlank()) {
                append(meta)
                append("\n")
            }
            if (note.auditFlag.isNotBlank()) {
                append(note.auditFlag.trim())
                append("\n")
            }
            if (note.primaryTopics.isNotBlank()) {
                append("Topics: ")
                append(note.primaryTopics.trim())
                append("\n")
            }
            if (isNotEmpty()) append("\n")
            append(note.cleanedMarkdown.trim())
            if (note.auditCorrectionNote.isNotBlank()) {
                append("\n\nAudit Note: ")
                append(note.auditCorrectionNote.trim())
            }
        }
    }.trim()

    fun buildWholeAnkiCardCopyText(
        card: AnkiCardEntity,
        documentsById: Map<String, DocumentEntity> = emptyMap()
    ): String {
        val cleanFront = cleanAnkiMarkup(card.front, preserveNewlines = true)
        val cleanBack = cleanAnkiMarkup(card.back, preserveNewlines = true)
        return buildString {
            append("Front: ")
            append(cleanFront)
            if (cleanBack.isNotBlank()) {
                append("\n\nBack: ")
                append(cleanBack)
            }
            if (card.sourceDocumentId.isNotBlank()) {
                val sourceLabel = formatLibrarySourceLabel(
                    activeDocumentTitle = documentsById[card.sourceDocumentId]?.title,
                    fallbackDocumentTitle = card.extra,
                    page = card.sourcePage
                )
                append("\n\nSource: ")
                append(sourceLabel)
            } else if (card.extra.isNotBlank()) {
                val prefix = if (card.id.startsWith("import_deck_")) "Tags" else "Pearl"
                append("\n\n")
                append(prefix)
                append(": ")
                append(cleanAnkiMarkup(card.extra, preserveNewlines = true))
            }
        }.trim()
    }
}
