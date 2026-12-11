package com.example.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.AnkiCardTrack
import com.example.data.model.NotebookSpec
import org.json.JSONArray
import org.json.JSONObject

private const val MAX_KNOWLEDGE_JSON_BYTES = 10 * 1024 * 1024 // 10 MB safety cap

data class ParsedKnowledgeNote(
    val id: String,
    val blockId: String,
    val bulletIndex: Int,
    val title: String,
    val bulletLabel: String,
    val subjectRaw: String,
    val examFocus: String,
    val primaryTopics: String,
    val auditFlag: String,
    val cleanedMarkdown: String,
    val sourceUrl: String,
    val autoMatchedNotebookId: String,
    val selectedNotebookId: String,
    val wasAutoSorted: Boolean
)

data class ParsedKnowledgeAnkiCard(
    val id: String,
    val blockId: String,
    val cardIndex: Int,
    val frontText: String,
    val extraText: String,
    val tags: String,
    val autoMatchedNotebookId: String,
    val selectedNotebookId: String,
    val wasAutoSorted: Boolean
)

data class NotebookImportCount(
    val notebookId: String,
    val notebookTitle: String,
    val noteCount: Int,
    val ankiCardCount: Int
)

data class KnowledgeImportDraft(
    val fileName: String,
    val notes: List<ParsedKnowledgeNote>,
    val ankiCards: List<ParsedKnowledgeAnkiCard>,
    val unsortedBlockLabels: List<String>,
    val skippedMalformedAnkiRows: Int
) {
    fun countsPerNotebook(): List<NotebookImportCount> {
        val noteCounts = notes.groupingBy { it.selectedNotebookId }.eachCount()
        val cardCounts = ankiCards.groupingBy { it.selectedNotebookId }.eachCount()
        return SeedNotebookData.notebookSpecs.mapNotNull { spec ->
            val nCount = noteCounts[spec.id] ?: 0
            val cCount = cardCounts[spec.id] ?: 0
            if (nCount > 0 || cCount > 0) {
                NotebookImportCount(
                    notebookId = spec.id,
                    notebookTitle = spec.title,
                    noteCount = nCount,
                    ankiCardCount = cCount
                )
            } else {
                null
            }
        }
    }
}

data class KnowledgeImportResultSummary(
    val fileName: String,
    val totalNotesSaved: Int,
    val totalAnkiCardsSaved: Int,
    val countsPerNotebook: List<NotebookImportCount>,
    val unsortedBlockLabels: List<String>,
    val skippedMalformedAnkiRows: Int
)

sealed interface KnowledgeImportUiState {
    data object Idle : KnowledgeImportUiState
    data class Loading(val fileName: String) : KnowledgeImportUiState
    data class Review(val draft: KnowledgeImportDraft) : KnowledgeImportUiState
    data class Saved(val summary: KnowledgeImportResultSummary) : KnowledgeImportUiState
    data class Error(val message: String) : KnowledgeImportUiState
}

sealed interface KnowledgeJsonParseOutcome {
    data class Success(val draft: KnowledgeImportDraft) : KnowledgeJsonParseOutcome
    data class Error(val message: String) : KnowledgeJsonParseOutcome
}

data class NotebookSortMatch(
    val notebookId: String,
    val wasAutoSorted: Boolean
)

data class MarkdownSplitResult(
    val headerLines: List<String>,
    val blockTitle: String,
    val examFocus: String,
    val primaryTopics: String,
    val auditFlag: String,
    val chunks: List<MarkdownBulletChunk>
)

data class MarkdownBulletChunk(
    val bulletLabel: String,
    val bodyText: String
)

data class ParsedClozeTsvRow(
    val text: String,
    val extra: String,
    val tags: String
)

object KnowledgeJsonImporter {

    private data class KeywordRule(
        val notebookId: String,
        val patterns: List<Regex>
    )

    private val keywordRules: List<KeywordRule> = listOf(
        KeywordRule(
            notebookId = "01_IM_Cardio_Pulm_CritCare_Neuro",
            patterns = listOf(
                Regex("\\bcardio\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bneuro\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bpulm\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bcritical\\s+care\\b", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "02_IM_Infectious_Diseases",
            patterns = listOf(
                Regex("\\binfect\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bID\\b"),
                Regex("^id$", RegexOption.IGNORE_CASE),
                Regex("\\bhiv\\b", RegexOption.IGNORE_CASE),
                Regex("\\btb\\b", RegexOption.IGNORE_CASE),
                Regex("\\bmalaria\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "03_IM_Nephro_Endo_Rheum",
            patterns = listOf(
                Regex("\\brenal\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bendo\\w*", RegexOption.IGNORE_CASE),
                Regex("\\brheum\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bnephro\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "04_IM_GI_Heme_Onc",
            patterns = listOf(
                Regex("\\bgi\\b", RegexOption.IGNORE_CASE),
                Regex("\\bliver\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bheme\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bhemato\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bonc\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "05_Surgery",
            patterns = listOf(
                Regex("\\bsurger\\w*|\\bsurgic\\w*", RegexOption.IGNORE_CASE),
                Regex("\\btrauma\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "06_Pediatrics",
            patterns = listOf(
                Regex("\\bpeds\\b|\\bpediat\\w*|\\bpaediat\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bneonat\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "07_Obstetrics_and_Gynecology",
            patterns = listOf(
                Regex("\\bobg\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bobstet\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bgyn\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "08_Pharmacology",
            patterns = listOf(
                Regex("\\bpharma\\w*", RegexOption.IGNORE_CASE),
                Regex("\\btoxicolog\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bantidote\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "09_Pathology_and_Microbiology",
            patterns = listOf(
                Regex("\\bpatho\\w*|\\bpath\\b", RegexOption.IGNORE_CASE),
                Regex("\\bmicro\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "10_Radiology_and_Anesthesia",
            patterns = listOf(
                Regex("\\bradio\\w*", RegexOption.IGNORE_CASE),
                Regex("\\banesth\\w*", RegexOption.IGNORE_CASE),
                Regex("\\banaesth\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "11_Ortho_ENT_Ophthalmology",
            patterns = listOf(
                Regex("\\bortho\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bent\\b", RegexOption.IGNORE_CASE),
                Regex("\\bophth\\w*", RegexOption.IGNORE_CASE),
                Regex("\\beye\\w*", RegexOption.IGNORE_CASE),
                Regex("\\belbow\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "12_Dermatology_and_Psychiatry",
            patterns = listOf(
                Regex("\\bderm\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bpsych\\w*", RegexOption.IGNORE_CASE)
            )
        ),
        KeywordRule(
            notebookId = "13_PSM_Forensic_and_Basic_Sciences",
            patterns = listOf(
                Regex("\\bpsm\\b", RegexOption.IGNORE_CASE),
                Regex("\\bforensic\\w*", RegexOption.IGNORE_CASE),
                Regex("\\banatom\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bphysiolog\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bbiochem\\w*", RegexOption.IGNORE_CASE),
                Regex("\\bembryolog\\w*", RegexOption.IGNORE_CASE)
            )
        )
    )

    private val defaultFallbackNotebookId: String
        get() = SeedNotebookData.notebookSpecs.first().id

    fun isSupportedJsonFileName(fileName: String?): Boolean {
        val trimmed = fileName?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        return trimmed.endsWith(".json") || trimmed.endsWith(".Json")
    }

    fun parseFromUri(context: Context, uri: Uri): KnowledgeJsonParseOutcome {
        val resolver = context.contentResolver
        val displayName = resolveDisplayName(context, uri)
        if (!displayName.isNullOrBlank() && !isSupportedJsonFileName(displayName)) {
            return KnowledgeJsonParseOutcome.Error(
                "Unsupported file \"$displayName\". Choose a .json or .Json knowledge export file."
            )
        }
        val effectiveName = displayName?.takeIf { it.isNotBlank() } ?: "knowledge_import.json"
        return try {
            val bytes = resolver.openInputStream(uri)?.use { input ->
                val raw = input.readBytes()
                if (raw.size > MAX_KNOWLEDGE_JSON_BYTES) {
                    return KnowledgeJsonParseOutcome.Error(
                        "JSON file is larger than 10 MB. Split it into smaller batches before importing."
                    )
                }
                raw
            } ?: return KnowledgeJsonParseOutcome.Error("Could not open selected file.")

            val text = bytes.toString(Charsets.UTF_8)
            parseJson(rawJson = text, fileName = effectiveName)
        } catch (oom: OutOfMemoryError) {
            KnowledgeJsonParseOutcome.Error("File is too large to read into memory.")
        } catch (e: Exception) {
            KnowledgeJsonParseOutcome.Error(
                e.localizedMessage ?: "Failed to read the selected JSON file."
            )
        }
    }

    fun parseJson(rawJson: String, fileName: String? = "knowledge_import.json"): KnowledgeJsonParseOutcome {
        val resolvedName = fileName?.trim().takeUnless { it.isNullOrEmpty() } ?: "knowledge_import.json"
        if (!isSupportedJsonFileName(resolvedName)) {
            return KnowledgeJsonParseOutcome.Error(
                "Unsupported file \"$resolvedName\". Choose a .json or .Json file."
            )
        }
        val trimmed = rawJson.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) {
            return KnowledgeJsonParseOutcome.Error("The selected JSON file is empty.")
        }

        val root = try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            return KnowledgeJsonParseOutcome.Error(
                "Malformed JSON file: ${e.localizedMessage ?: "unable to parse object"}."
            )
        }

        val blocksArray = if (root.has("cleaned_subject_markdown_blocks") && !root.isNull("cleaned_subject_markdown_blocks")) {
            root.optJSONArray("cleaned_subject_markdown_blocks")
                ?: return KnowledgeJsonParseOutcome.Error(
                    "Invalid JSON structure: \"cleaned_subject_markdown_blocks\" must be an array."
                )
        } else {
            null
        }

        val parsedNotes = ArrayList<ParsedKnowledgeNote>()
        val parsedAnkiCards = ArrayList<ParsedKnowledgeAnkiCard>()
        val unsortedLabels = LinkedHashSet<String>()

        var singleBlockId = ""
        var singleBlockSubject = ""
        var singleBlockTargetNotebook = ""

        if (blocksArray != null) {
            for (i in 0 until blocksArray.length()) {
                val blockObj = blocksArray.optJSONObject(i)
                    ?: return KnowledgeJsonParseOutcome.Error(
                        "Invalid block at index $i in \"cleaned_subject_markdown_blocks\"."
                    )
                val rawBlockId = blockObj.optCleanString("block_id")
                val safeBlockId = sanitizeIdPart(rawBlockId.ifBlank { "block_${i + 1}" })
                val subject = blockObj.optCleanString("subject")
                val markdownContent = blockObj.optCleanString("markdown_content")
                val targetNotebook = blockObj.optCleanString("target_notebook")
                val sourceUrl = blockObj.optCleanString("source_url")
                    .ifBlank { root.optCleanString("source_url") }
                    .ifBlank { root.optCleanString("source_video") }
                val jsonVideoTitle = blockObj.optCleanString("video_title")
                    .ifBlank { blockObj.optCleanString("title") }
                    .ifBlank { root.optCleanString("video_title") }
                val jsonAuditFlag = blockObj.optCleanString("audit_flag")
                    .ifBlank { blockObj.optCleanString("auditFlag") }

                if (blocksArray.length() == 1) {
                    singleBlockId = safeBlockId
                    singleBlockSubject = subject
                    singleBlockTargetNotebook = targetNotebook
                }

                val split = splitMarkdownHeaderAndBullets(
                    markdownContent = markdownContent,
                    fallbackTitle = ""
                )
                val videoTitle = jsonVideoTitle
                    .ifBlank { split.blockTitle }
                    .ifBlank { subject.ifBlank { rawBlockId.ifBlank { safeBlockId } } }
                val auditFlagText = jsonAuditFlag.ifBlank { split.auditFlag }

                val sourceSortMatch = matchNotebook(
                    targetNotebook = targetNotebook,
                    subject = subject,
                    label = "$videoTitle ${split.primaryTopics}".trim()
                )
                if (!sourceSortMatch.wasAutoSorted) {
                    val labelDesc = buildString {
                        append(rawBlockId.ifBlank { "block_${i + 1}" })
                        if (subject.isNotBlank()) append(" ($subject)")
                    }
                    unsortedLabels.add(labelDesc)
                }

                val sourceCardText = buildString {
                    append("Source: ")
                    append(videoTitle)
                    append(".")
                    if (sourceUrl.isNotBlank()) {
                        append(" Link: ")
                        append(sourceUrl)
                        append(".")
                    }
                    if (auditFlagText.isNotBlank()) {
                        append(" ")
                        append(auditFlagText)
                    }
                }.trim()

                parsedNotes.add(
                    ParsedKnowledgeNote(
                        id = "import_${safeBlockId}_source",
                        blockId = safeBlockId,
                        bulletIndex = 0,
                        title = "Source",
                        bulletLabel = "",
                        subjectRaw = subject,
                        examFocus = split.examFocus,
                        primaryTopics = split.primaryTopics,
                        auditFlag = auditFlagText,
                        cleanedMarkdown = sourceCardText,
                        sourceUrl = sourceUrl,
                        autoMatchedNotebookId = sourceSortMatch.notebookId,
                        selectedNotebookId = sourceSortMatch.notebookId,
                        wasAutoSorted = sourceSortMatch.wasAutoSorted
                    )
                )

                val bulletLines = markdownContent
                    .replace("\r\n", "\n")
                    .replace("\r", "\n")
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("- **") }
                    .toList()

                bulletLines.forEachIndexed { idx, bulletLine ->
                    val noteNumber = idx + 1
                    val bulletSortMatch = matchNotebook(
                        targetNotebook = targetNotebook,
                        subject = subject,
                        label = bulletLine
                    )
                    if (!bulletSortMatch.wasAutoSorted) {
                        val labelDesc = buildString {
                            append(rawBlockId.ifBlank { "block_${i + 1}" })
                            if (subject.isNotBlank()) append(" ($subject)")
                            append(" #$noteNumber")
                        }
                        unsortedLabels.add(labelDesc)
                    }

                    parsedNotes.add(
                        ParsedKnowledgeNote(
                            id = "import_${safeBlockId}_$noteNumber",
                            blockId = "",
                            bulletIndex = noteNumber,
                            title = "",
                            bulletLabel = "",
                            subjectRaw = "",
                            examFocus = "",
                            primaryTopics = "",
                            auditFlag = "",
                            cleanedMarkdown = bulletLine,
                            sourceUrl = "",
                            autoMatchedNotebookId = bulletSortMatch.notebookId,
                            selectedNotebookId = bulletSortMatch.notebookId,
                            wasAutoSorted = bulletSortMatch.wasAutoSorted
                        )
                    )
                }
            }
        }

        // Top-level Cloze cards from anki_export.cloze_cards_tsv or two_track_anki_export.cloze_cards_tsv
        val topLevelClozeRaw = extractTopLevelClozeTsv(root)
        var skippedAnkiRows = 0

        if (topLevelClozeRaw != null) {
            val fallbackBlockId = sanitizeIdPart(
                root.optCleanString("block_id")
                    .ifBlank { singleBlockId }
                    .ifBlank { root.optCleanString("batch_id") }
                    .ifBlank { resolvedName.substringBeforeLast('.') }
                    .ifBlank { "json" }
            )
            val parsedRows = parseClozeTsvRows(topLevelClozeRaw)
            skippedAnkiRows += parsedRows.skippedCount
            parsedRows.rows.forEachIndexed { idx, row ->
                val cardNumber = idx + 1
                val cardContextSubject = singleBlockSubject.ifBlank { row.tags }
                val sortMatch = matchNotebook(
                    targetNotebook = singleBlockTargetNotebook,
                    subject = cardContextSubject,
                    label = "${row.tags} ${row.text}".trim()
                )
                if (!sortMatch.wasAutoSorted) {
                    unsortedLabels.add("Anki card #$cardNumber (${row.text.take(48)})")
                }
                parsedAnkiCards.add(
                    ParsedKnowledgeAnkiCard(
                        id = "import_${fallbackBlockId}_cloze_$cardNumber",
                        blockId = fallbackBlockId,
                        cardIndex = cardNumber,
                        frontText = row.text,
                        extraText = row.extra,
                        tags = row.tags,
                        autoMatchedNotebookId = sortMatch.notebookId,
                        selectedNotebookId = sortMatch.notebookId,
                        wasAutoSorted = sortMatch.wasAutoSorted
                    )
                )
            }
        } else if (blocksArray != null) {
            // Optional fallback if anki_export / two_track_anki_export is nested inside block objects
            for (i in 0 until blocksArray.length()) {
                val blockObj = blocksArray.optJSONObject(i) ?: continue
                val blockClozeRaw = extractTopLevelClozeTsv(blockObj) ?: continue
                val rawBlockId = blockObj.optCleanString("block_id")
                val safeBlockId = sanitizeIdPart(rawBlockId.ifBlank { "block_${i + 1}" })
                val subject = blockObj.optCleanString("subject")
                val targetNotebook = blockObj.optCleanString("target_notebook")
                val parsedRows = parseClozeTsvRows(blockClozeRaw)
                skippedAnkiRows += parsedRows.skippedCount
                parsedRows.rows.forEachIndexed { idx, row ->
                    val cardNumber = idx + 1
                    val sortMatch = matchNotebook(
                        targetNotebook = targetNotebook,
                        subject = subject.ifBlank { row.tags },
                        label = "${row.tags} ${row.text}".trim()
                    )
                    if (!sortMatch.wasAutoSorted) {
                        unsortedLabels.add("Anki ${rawBlockId.ifBlank { "block_${i + 1}" }} #$cardNumber")
                    }
                    parsedAnkiCards.add(
                        ParsedKnowledgeAnkiCard(
                            id = "import_${safeBlockId}_cloze_$cardNumber",
                            blockId = safeBlockId,
                            cardIndex = cardNumber,
                            frontText = row.text,
                            extraText = row.extra,
                            tags = row.tags,
                            autoMatchedNotebookId = sortMatch.notebookId,
                            selectedNotebookId = sortMatch.notebookId,
                            wasAutoSorted = sortMatch.wasAutoSorted
                        )
                    )
                }
            }
        }

        if (parsedNotes.isEmpty() && parsedAnkiCards.isEmpty()) {
            return KnowledgeJsonParseOutcome.Error(
                "No notes or Cloze Anki cards found. Expected \"cleaned_subject_markdown_blocks\" or \"anki_export.cloze_cards_tsv\"."
            )
        }

        return KnowledgeJsonParseOutcome.Success(
            KnowledgeImportDraft(
                fileName = resolvedName,
                notes = parsedNotes,
                ankiCards = parsedAnkiCards,
                unsortedBlockLabels = unsortedLabels.toList(),
                skippedMalformedAnkiRows = skippedAnkiRows
            )
        )
    }

    fun matchNotebook(
        targetNotebook: String,
        subject: String,
        label: String
    ): NotebookSortMatch {
        val explicit = resolveTargetNotebookId(targetNotebook)
        if (explicit != null) {
            return NotebookSortMatch(notebookId = explicit, wasAutoSorted = true)
        }

        val cleanSubject = subject.trim()
        val cleanLabel = label.trim()
        if (cleanSubject.isBlank() && cleanLabel.isBlank()) {
            return NotebookSortMatch(notebookId = defaultFallbackNotebookId, wasAutoSorted = false)
        }

        var bestId: String? = null
        var bestScore = 0
        var bestSubjectHits = 0

        for (rule in keywordRules) {
            val subjectHits = rule.patterns.count { it.containsMatchIn(cleanSubject) }
            val labelHits = rule.patterns.count { it.containsMatchIn(cleanLabel) }
            val totalScore = (subjectHits * 2) + (labelHits * 2)
            if (totalScore > bestScore || (totalScore > 0 && totalScore == bestScore && subjectHits > bestSubjectHits)) {
                bestScore = totalScore
                bestSubjectHits = subjectHits
                bestId = rule.notebookId
            }
        }

        return if (bestId != null) {
            NotebookSortMatch(notebookId = bestId, wasAutoSorted = true)
        } else {
            NotebookSortMatch(notebookId = defaultFallbackNotebookId, wasAutoSorted = false)
        }
    }

    fun resolveTargetNotebookId(rawTarget: String): String? {
        val trimmed = rawTarget.trim()
        if (trimmed.isEmpty()) return null
        val specs = SeedNotebookData.notebookSpecs
        specs.firstOrNull { it.id.equals(trimmed, ignoreCase = true) }?.let { return it.id }
        // Support short prefix like "11" or "11_"
        val normalizedNum = trimmed.takeWhile { it.isDigit() }
        if (normalizedNum.isNotEmpty() && trimmed.length <= 3) {
            val padded = normalizedNum.padStart(2, '0') + "_"
            specs.firstOrNull { it.id.startsWith(padded) }?.let { return it.id }
        }
        return null
    }

    fun splitMarkdownHeaderAndBullets(
        markdownContent: String,
        fallbackTitle: String
    ): MarkdownSplitResult {
        val normalized = markdownContent
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        val allLines = normalized.lines()
        val firstNonBlankIndex = allLines.indexOfFirst { it.isNotBlank() }
        if (firstNonBlankIndex == -1) {
            return MarkdownSplitResult(
                headerLines = emptyList(),
                blockTitle = fallbackTitle,
                examFocus = "",
                primaryTopics = "",
                auditFlag = "",
                chunks = emptyList()
            )
        }

        val trimmedStartLines = allLines.drop(firstNonBlankIndex)
        val startsDirectlyWithBullet = trimmedStartLines.first().trimStart().startsWith("- **")

        val headerLines = mutableListOf<String>()
        val bodyLines = mutableListOf<String>()

        if (startsDirectlyWithBullet) {
            bodyLines.addAll(trimmedStartLines)
        } else {
            var idx = 0
            while (idx < trimmedStartLines.size) {
                val line = trimmedStartLines[idx]
                if (line.isBlank()) {
                    idx++
                    break
                }
                if (line.trimStart().startsWith("- **")) {
                    break
                }
                headerLines.add(line.trimEnd())
                idx++
            }
            while (idx < trimmedStartLines.size && trimmedStartLines[idx].isBlank()) {
                idx++
            }
            while (idx < trimmedStartLines.size) {
                bodyLines.add(trimmedStartLines[idx])
                idx++
            }
        }

        var blockTitle = ""
        var examFocus = ""
        var primaryTopics = ""
        var auditFlag = ""
        for (line in headerLines) {
            val cleaned = line
                .trim()
                .removePrefix("#")
                .trim()
                .replace("**", "")
                .trim()
            val colonIdx = cleaned.indexOf(':')
            if (colonIdx > 0) {
                val key = cleaned.substring(0, colonIdx).trim().lowercase()
                val value = cleaned.substring(colonIdx + 1).trim()
                when {
                    key == "title" -> blockTitle = value
                    key.startsWith("exam focus") -> examFocus = value
                    key.startsWith("topic") -> primaryTopics = value
                    key.startsWith("audit") -> auditFlag = value
                }
            }
        }

        val effectiveTitle = blockTitle.ifBlank { fallbackTitle }
        val hasAnyBulletSplit = bodyLines.any { it.trimStart().startsWith("- **") }
        val chunks = if (!hasAnyBulletSplit) {
            val wholeBody = bodyLines.joinToString("\n").trim()
            if (wholeBody.isNotBlank()) {
                listOf(MarkdownBulletChunk(bulletLabel = "", bodyText = wholeBody))
            } else {
                emptyList()
            }
        } else {
            val result = mutableListOf<MarkdownBulletChunk>()
            val preamble = mutableListOf<String>()
            var currentLines: MutableList<String>? = null

            for (line in bodyLines) {
                if (line.trimStart().startsWith("- **")) {
                    currentLines?.let { finished ->
                        val body = finished.joinToString("\n").trimEnd()
                        result.add(
                            MarkdownBulletChunk(
                                bulletLabel = extractBulletLabel(finished.first()),
                                bodyText = body
                            )
                        )
                    }
                    currentLines = mutableListOf(line.trimEnd())
                } else if (currentLines == null) {
                    if (line.isNotBlank()) {
                        preamble.add(line.trimEnd())
                    }
                } else {
                    currentLines.add(line.trimEnd())
                }
            }

            currentLines?.let { finished ->
                val body = finished.joinToString("\n").trimEnd()
                result.add(
                    MarkdownBulletChunk(
                        bulletLabel = extractBulletLabel(finished.first()),
                        bodyText = body
                    )
                )
            }

            if (preamble.isNotEmpty() && result.isNotEmpty()) {
                val first = result.first()
                result[0] = first.copy(
                    bodyText = (preamble + "" + first.bodyText).joinToString("\n").trim()
                )
            }
            result
        }

        return MarkdownSplitResult(
            headerLines = headerLines,
            blockTitle = effectiveTitle,
            examFocus = examFocus,
            primaryTopics = primaryTopics,
            auditFlag = auditFlag,
            chunks = chunks
        )
    }

    private fun extractBulletLabel(line: String): String {
        val trimmed = line.trimStart()
        val afterPrefix = trimmed.removePrefix("- **")
        val endIdx = afterPrefix.indexOf("**")
        if (endIdx <= 0) return ""
        return afterPrefix.substring(0, endIdx).trim().trimEnd(':').trim()
    }

    data class ClozeTsvParseOutput(
        val rows: List<ParsedClozeTsvRow>,
        val skippedCount: Int
    )

    fun parseClozeTsvRows(tsvText: String): ClozeTsvParseOutput {
        val normalized = tsvText.replace("\r\n", "\n").replace("\r", "\n")
        val rows = mutableListOf<ParsedClozeTsvRow>()
        var skipped = 0
        for (rawLine in normalized.lineSequence()) {
            if (rawLine.isBlank()) continue
            val parts = rawLine.split('\t')
            if (parts.size < 2) {
                skipped++
                continue
            }
            val text = parts[0].trim()
            val extra = parts[1].trim()
            if (text.isEmpty() || extra.isEmpty()) {
                skipped++
                continue
            }
            val tags = if (parts.size >= 3) {
                parts.drop(2).joinToString("\t").trim()
            } else {
                ""
            }
            rows.add(ParsedClozeTsvRow(text = text, extra = extra, tags = tags))
        }
        return ClozeTsvParseOutput(rows = rows, skippedCount = skipped)
    }

    fun toNoteEntities(
        draft: KnowledgeImportDraft,
        nowMillis: Long = System.currentTimeMillis()
    ): List<NotebookNoteEntity> {
        val specsById = SeedNotebookData.notebookSpecs.associateBy { it.id }
        return draft.notes.map { note ->
            val spec: NotebookSpec? = specsById[note.selectedNotebookId]
            val trackId = (spec ?: SeedNotebookData.notebookSpecs.first()).subjectTrack.id
            val isSourceCard = note.id.endsWith("_source")
            NotebookNoteEntity(
                id = note.id,
                notebookId = note.selectedNotebookId,
                subjectTrackId = trackId,
                title = if (isSourceCard) note.title else "",
                speakerFaculty = if (isSourceCard) "Imported JSON (${draft.fileName})" else "",
                examFocus = if (isSourceCard) note.examFocus else "",
                primaryTopics = if (isSourceCard) note.primaryTopics else "",
                auditFlag = if (isSourceCard) note.auditFlag else "",
                confidenceTag = "IMPORTED",
                cleanedMarkdown = note.cleanedMarkdown,
                auditCorrectionNote = "",
                isBookmarked = false,
                isUserIngested = false,
                createdAt = nowMillis,
                sourceDocumentId = "",
                sourcePage = 0,
                userComment = ""
            )
        }
    }

    fun toAnkiCardEntities(
        draft: KnowledgeImportDraft,
        nowMillis: Long = System.currentTimeMillis()
    ): List<AnkiCardEntity> {
        val specsById = SeedNotebookData.notebookSpecs.associateBy { it.id }
        return draft.ankiCards.map { card ->
            val spec: NotebookSpec? = specsById[card.selectedNotebookId]
            val trackId = (spec ?: SeedNotebookData.notebookSpecs.first()).subjectTrack.id
            AnkiCardEntity(
                id = card.id,
                track = AnkiCardTrack.CLOZE_TSV.name,
                subjectTrackId = trackId,
                front = card.frontText,
                back = card.extraText,
                extra = card.tags,
                confidenceTag = "IMPORTED",
                isMastered = false,
                isAiGenerated = false,
                createdAt = nowMillis,
                sourceDocumentId = "",
                sourcePage = 0
            )
        }
    }

    private fun extractTopLevelClozeTsv(obj: JSONObject): String? {
        val primary = extractClozeFromContainer(obj, "anki_export")
        if (primary != null) return primary
        return extractClozeFromContainer(obj, "two_track_anki_export")
    }

    private fun extractClozeFromContainer(parent: JSONObject, containerKey: String): String? {
        if (!parent.has(containerKey) || parent.isNull(containerKey)) return null
        val container = parent.optJSONObject(containerKey) ?: return null
        if (!container.has("cloze_cards_tsv") || container.isNull("cloze_cards_tsv")) return null
        val value = container.opt("cloze_cards_tsv") ?: return null
        return when (value) {
            is String -> value.takeIf { it.isNotBlank() }
            is JSONArray -> {
                val lines = (0 until value.length()).mapNotNull { idx ->
                    if (value.isNull(idx)) null else value.optString(idx).takeIf { it.isNotBlank() }
                }
                if (lines.isEmpty()) null else lines.joinToString("\n")
            }
            else -> null
        }
    }

    private fun JSONObject.optCleanString(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val value = opt(key) ?: return ""
        return if (value === JSONObject.NULL) "" else value.toString().trim()
    }

    private fun sanitizeIdPart(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
        return cleaned.ifBlank { "block" }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return uri.lastPathSegment
        }
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            } ?: uri.lastPathSegment
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }
}
