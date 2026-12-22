package com.example.data.local

import androidx.room.withTransaction
import com.example.data.ai.AiEvidenceProvenance
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.ai.GroundedReply
import com.example.data.ai.MedAiService
import com.example.data.model.ASK_ANSWER_PROVENANCE_NOTICE
import com.example.data.model.AppSearchGroup
import com.example.data.model.ExamTrack
import com.example.data.model.LIBRARY_NOTES_NOTEBOOK_ID
import com.example.data.model.MAX_LIBRARY_NOTE_CHARS
import com.example.data.model.SubjectTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

const val TOP_RETRIEVAL_CHUNKS_LIMIT = 5
private const val MAX_SAME_SOURCE_CONTEXT_CHARS = 120_000
private const val MAX_SAME_SOURCE_CHUNKS_SAFETY_CAP = 80

private val QUERY_TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")
private val QUESTION_STOPWORDS = setOf(
    "what", "which", "who", "whom", "whose", "when", "where", "why", "how",
    "is", "are", "was", "were", "be", "been", "being", "am",
    "do", "does", "did", "can", "could", "will", "would", "shall", "should",
    "may", "might", "must", "have", "has", "had",
    "the", "a", "an", "of", "in", "on", "at", "to", "for", "from", "by",
    "with", "about", "as", "into", "like", "through", "after", "over",
    "between", "out", "against", "during", "without", "before", "under",
    "around", "among", "and", "or", "not", "near", "this", "that", "these",
    "those", "it", "its", "me", "my", "you", "your", "we", "our", "they",
    "their", "please", "tell", "explain", "give", "list", "describe", "name"
)
private val GENERIC_CLINICAL_WORDS = setOf(
    "dose", "dosing", "dosage", "treatment", "treat", "management", "manage",
    "therapy", "diagnosis", "diagnose", "initial", "next", "best", "step",
    "patient", "patients", "cause", "causes", "symptom", "symptoms",
    "sign", "signs", "finding", "findings", "test", "tests", "first", "line",
    "drug", "drugs", "medication", "guideline", "guidelines", "criterion",
    "criteria", "mechanism", "level", "threshold", "cutoff", "time", "window"
)

enum class RetrievalSourceChoice {
    LIBRARY_ONLY,
    LIBRARY_THEN_WEB_SEARCH,
    LIBRARY_NO_WEB_SEARCH
}

data class RetrievedSourceChunk(
    val chunkId: Long,
    val sourceId: String,
    val sourceName: String,
    val pageNumber: Int,
    val chunkIndex: Int,
    val text: String,
    val isTopMatch: Boolean
)

data class RetrievalQueryResult(
    val libraryHasIndexedChunks: Boolean,
    val topMatchCount: Int,
    val chunks: List<RetrievedSourceChunk>
)

data class IndexedLibraryAnswer(
    val answerText: String,
    val modeLabel: String,
    val groundingSources: List<String>,
    val sourceChoice: RetrievalSourceChoice,
    val sourceUsedSummary: String,
    val citedLibrarySources: List<String>,
    val passedChunks: List<RetrievedSourceChunk>,
    val usedFallbackModel: Boolean = false,
    val provenance: AiEvidenceProvenance? = null
)

data class LibraryRetrievalTurn(
    val id: String,
    val question: String,
    val answer: String,
    val modeLabel: String,
    val sourceUsedSummary: String,
    val groundingSources: List<String>,
    val allowWebSearch: Boolean,
    val createdAt: Long = System.currentTimeMillis(),
    val isSavedAsNote: Boolean = false,
    val usedFallbackModel: Boolean = false,
    val provenance: AiEvidenceProvenance? = null
)

class SourceLibraryRetriever(
    private val sourceDocumentDao: SourceDocumentDao,
    private val sourceChunkDao: SourceChunkDao
) {
    suspend fun hasIndexedChunks(): Boolean = withContext(Dispatchers.IO) {
        sourceChunkDao.countAll() > 0
    }

    suspend fun retrieveForQuestion(
        question: String,
        topLimit: Int = TOP_RETRIEVAL_CHUNKS_LIMIT
    ): RetrievalQueryResult = withContext(Dispatchers.IO) {
        val totalChunks = sourceChunkDao.countAll()
        if (totalChunks <= 0) {
            return@withContext RetrievalQueryResult(
                libraryHasIndexedChunks = false,
                topMatchCount = 0,
                chunks = emptyList()
            )
        }

        val queryTokens = extractSearchTokens(question)
        if (queryTokens.isEmpty()) {
            return@withContext RetrievalQueryResult(
                libraryHasIndexedChunks = true,
                topMatchCount = 0,
                chunks = emptyList()
            )
        }

        val candidateHits = LinkedHashMap<Long, SourceChunkSearchHit>()
        val andMatchQuery = queryTokens.joinToString(" ") { "$it*" }
        sourceChunkDao.search(matchQuery = andMatchQuery, limit = 50).forEach { hit ->
            candidateHits.putIfAbsent(hit.chunkId, hit)
        }

        if (candidateHits.size < topLimit && queryTokens.size > 1) {
            val orMatchQuery = queryTokens.joinToString(" OR ") { "$it*" }
            sourceChunkDao.search(matchQuery = orMatchQuery, limit = 80).forEach { hit ->
                candidateHits.putIfAbsent(hit.chunkId, hit)
            }
        }

        val docsById = sourceDocumentDao.getAllOnce().associateBy { it.id }
        val sourceTiersById = docsById.mapValues { (_, doc) ->
            com.example.data.ai.GuidelineReferenceRegistry.classifySourceTier(doc.name).rank
        }
        val rankedTop = rankHitsByRelevance(
            hits = candidateHits.values.toList(),
            queryTokens = queryTokens,
            sourceTiersById = sourceTiersById
        ).take(topLimit.coerceAtLeast(1))

        if (rankedTop.isEmpty()) {
            return@withContext RetrievalQueryResult(
                libraryHasIndexedChunks = true,
                topMatchCount = 0,
                chunks = emptyList()
            )
        }

        val resultChunks = mutableListOf<RetrievedSourceChunk>()
        val seenChunkIds = HashSet<Long>()
        var promptChars = 0

        rankedTop.forEach { hit ->
            if (seenChunkIds.add(hit.chunkId)) {
                val resolvedName = docsById[hit.sourceId]?.name ?: hit.sourceName
                resultChunks.add(
                    RetrievedSourceChunk(
                        chunkId = hit.chunkId,
                        sourceId = hit.sourceId,
                        sourceName = resolvedName,
                        pageNumber = hit.pageNumber,
                        chunkIndex = hit.chunkIndex,
                        text = hit.text,
                        isTopMatch = true
                    )
                )
                promptChars += hit.text.length
            }
        }

        val topPagesBySource = rankedTop.groupBy { it.sourceId }
            .mapValues { (_, hits) -> hits.map { it.pageNumber } }
        val distinctSourceIds = rankedTop.map { it.sourceId }.distinct()

        for (sourceId in distinctSourceIds) {
            val sourceName = docsById[sourceId]?.name
                ?: rankedTop.firstOrNull { it.sourceId == sourceId }?.sourceName
                ?: sourceId
            val allFromSource = sourceChunkDao.getBySourceId(sourceId)
            val remaining = allFromSource.filter { it.id !in seenChunkIds }
            val orderedRemaining = if (remaining.size > MAX_SAME_SOURCE_CHUNKS_SAFETY_CAP) {
                val anchorPages = topPagesBySource[sourceId].orEmpty()
                remaining.sortedWith(
                    compareBy<SourceChunkEntity>(
                        { chunk ->
                            anchorPages.minOfOrNull { p -> abs(chunk.pageNumber - p) } ?: Int.MAX_VALUE
                        },
                        { it.pageNumber },
                        { it.chunkIndex }
                    )
                ).take(MAX_SAME_SOURCE_CHUNKS_SAFETY_CAP)
            } else {
                remaining
            }

            for (chunk in orderedRemaining) {
                if (promptChars >= MAX_SAME_SOURCE_CONTEXT_CHARS) break
                if (seenChunkIds.add(chunk.id)) {
                    resultChunks.add(
                        RetrievedSourceChunk(
                            chunkId = chunk.id,
                            sourceId = chunk.sourceId,
                            sourceName = sourceName,
                            pageNumber = chunk.pageNumber,
                            chunkIndex = chunk.chunkIndex,
                            text = chunk.text,
                            isTopMatch = false
                        )
                    )
                    promptChars += chunk.text.length
                }
            }
        }

        RetrievalQueryResult(
            libraryHasIndexedChunks = true,
            topMatchCount = rankedTop.size,
            chunks = resultChunks
        )
    }

    suspend fun answerQuestion(
        question: String,
        allowWebSearch: Boolean,
        askModel: suspend (
            question: String,
            chunksPromptText: String,
            useWebSearch: Boolean
        ) -> GroundedReply
    ): IndexedLibraryAnswer? {
        val retrieval = retrieveForQuestion(question)
        if (!retrieval.libraryHasIndexedChunks) {
            return null
        }

        if (retrieval.chunks.isEmpty()) {
            return handleNotInLibrary(
                question = question,
                allowWebSearch = allowWebSearch,
                checkedChunkCount = 0,
                passedChunks = emptyList(),
                askModel = askModel
            )
        }

        val chunksPrompt = formatChunksForPrompt(retrieval.chunks)
        val libraryReply = askModel(question, chunksPrompt, false)
        val trimmedReply = libraryReply.text.trim()

        if (isFullyNotInLibraryResponse(trimmedReply)) {
            return handleNotInLibrary(
                question = question,
                allowWebSearch = allowWebSearch,
                checkedChunkCount = retrieval.chunks.size,
                passedChunks = retrieval.chunks,
                askModel = askModel
            )
        }

        val citedSources = resolveCitedLibrarySources(trimmedReply, retrieval.chunks)
        val usedFallback = libraryReply.usedFallbackModel ||
            libraryReply.provenance?.usedFallbackModel == true
        val provenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = libraryReply.activeModelName
                .takeIf { it.isNotBlank() && !usedFallback }
                ?: "gemini-4-hydrogen",
            usedFallbackModel = usedFallback,
            searchToolAttached = false,
            searchInvoked = false,
            groundingMetadataReturned = false,
            externalSources = emptyList(),
            librarySources = citedSources,
            libraryChunksCount = retrieval.chunks.size,
            structurallyValid = trimmedReply.isNotBlank(),
            clinicallyReviewed = false
        )
        val baseSummary = "Source used: Indexed Library (${retrieval.chunks.size} chunks from ${citedSources.size.coerceAtLeast(1)} cited reference${if (citedSources.size == 1) "" else "s"})"
        val sourceSummary = if (usedFallback) {
            "$baseSummary · ${provenance.provenanceLabel}"
        } else {
            baseSummary
        }
        val modeLabel = if (usedFallback) {
            "Source Used: Indexed Library · ${provenance.provenanceLabel}"
        } else {
            "Source Used: Indexed Library (${provenance.provenanceLabel})"
        }
        val formattedText = formatLibrarySupportedAnswer(
            rawAnswer = trimmedReply,
            sourceUsedSummary = sourceSummary,
            citedSources = citedSources
        )

        return IndexedLibraryAnswer(
            answerText = formattedText,
            modeLabel = modeLabel,
            groundingSources = citedSources,
            sourceChoice = RetrievalSourceChoice.LIBRARY_ONLY,
            sourceUsedSummary = sourceSummary,
            citedLibrarySources = citedSources,
            passedChunks = retrieval.chunks,
            usedFallbackModel = usedFallback,
            provenance = provenance
        )
    }

    private suspend fun handleNotInLibrary(
        question: String,
        allowWebSearch: Boolean,
        checkedChunkCount: Int,
        passedChunks: List<RetrievedSourceChunk>,
        askModel: suspend (
            question: String,
            chunksPromptText: String,
            useWebSearch: Boolean
        ) -> GroundedReply
    ): IndexedLibraryAnswer {
        val checkedLabel = if (checkedChunkCount == 0) {
            "no matching chunks"
        } else {
            "checked $checkedChunkCount chunks; no supporting chunk"
        }

        if (allowWebSearch) {
            val webReply = askModel(question, "", true)
            val usedFallback = webReply.usedFallbackModel ||
                webReply.provenance?.usedFallbackModel == true
            val cleanWebSources = if (usedFallback) {
                emptyList()
            } else {
                webReply.groundingSources.distinct()
            }
            val provenance = EvidenceProvenanceResolver.resolve(
                primaryModelName = webReply.activeModelName
                    .takeIf { it.isNotBlank() && !usedFallback }
                    ?: "gemini-4-hydrogen",
                usedFallbackModel = usedFallback,
                searchToolAttached = true,
                searchInvoked = !usedFallback && (webReply.searchInvoked || cleanWebSources.isNotEmpty() || webReply.provenance?.searchInvoked != false),
                groundingMetadataReturned = !usedFallback && (webReply.groundingMetadataReturned || cleanWebSources.isNotEmpty()),
                externalSources = cleanWebSources,
                librarySources = emptyList(),
                libraryChunksCount = 0,
                structurallyValid = webReply.text.isNotBlank(),
                clinicallyReviewed = false,
                retrievalUnavailable = webReply.provenance?.externalRetrievalUnavailable ?: false,
                externalReferences = webReply.provenance?.externalReferences.orEmpty(),
                claimVerificationSummary = webReply.provenance?.claimVerificationSummary,
                guidelineConflicts = webReply.provenance?.guidelineConflicts.orEmpty()
            )
            val sourceSummary = when {
                usedFallback -> "Source used: Indexed Library ($checkedLabel) -> ${provenance.provenanceLabel}"
                cleanWebSources.isNotEmpty() -> "Source used: Indexed Library ($checkedLabel) -> Web search"
                else -> "Source used: Indexed Library ($checkedLabel) -> Web search (${provenance.provenanceLabel})"
            }
            val modeLabel = when {
                usedFallback -> provenance.provenanceLabel
                cleanWebSources.isNotEmpty() -> "Source Used: Library -> ${EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED.label}"
                else -> "Source Used: ${provenance.provenanceLabel}"
            }
            val webText = ensureNotInLibraryPrefix(
                body = webReply.text.trim(),
                sourceUsedSummary = sourceSummary
            )
            return IndexedLibraryAnswer(
                answerText = webText,
                modeLabel = modeLabel,
                groundingSources = cleanWebSources,
                sourceChoice = RetrievalSourceChoice.LIBRARY_THEN_WEB_SEARCH,
                sourceUsedSummary = sourceSummary,
                citedLibrarySources = emptyList(),
                passedChunks = passedChunks,
                usedFallbackModel = usedFallback,
                provenance = provenance
            )
        }

        val provenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = "local-library-fts",
            usedFallbackModel = false,
            searchToolAttached = false,
            searchInvoked = false,
            groundingMetadataReturned = false,
            externalSources = emptyList(),
            librarySources = emptyList(),
            libraryChunksCount = 0,
            structurallyValid = true,
            clinicallyReviewed = false,
            retrievalUnavailable = true
        )
        val sourceSummary = "Source used: Indexed Library ($checkedLabel; web search off)"
        val offlineText = buildString {
            append("Not in library.")
            append("\n")
            append(sourceSummary)
            append("\n\nNo indexed source chunk supports this question. Enable web search or index a matching reference source, and verify before relying.")
        }
        return IndexedLibraryAnswer(
            answerText = offlineText,
            modeLabel = provenance.provenanceLabel,
            groundingSources = emptyList(),
            sourceChoice = RetrievalSourceChoice.LIBRARY_NO_WEB_SEARCH,
            sourceUsedSummary = sourceSummary,
            citedLibrarySources = emptyList(),
            passedChunks = passedChunks,
            usedFallbackModel = false,
            provenance = provenance
        )
    }

    companion object {
        fun fromDatabase(database: MedMasteryDatabase): SourceLibraryRetriever =
            SourceLibraryRetriever(
                sourceDocumentDao = database.sourceDocumentDao(),
                sourceChunkDao = database.sourceChunkDao()
            )
    }
}

fun extractSearchTokens(question: String): List<String> {
    val nonStopTokens = QUERY_TOKEN_REGEX.findAll(question.trim())
        .map { it.value.lowercase(Locale.ROOT) }
        .filter { token ->
            token.isNotEmpty() &&
                token !in QUESTION_STOPWORDS &&
                (token.length >= 2 || token.all { it.isDigit() })
        }
        .distinct()
        .toList()
    if (nonStopTokens.isEmpty()) return emptyList()

    val specificTokens = nonStopTokens.filter { it !in GENERIC_CLINICAL_WORDS }
    return (if (specificTokens.isNotEmpty()) specificTokens else nonStopTokens).take(10)
}

internal fun rankHitsByRelevance(
    hits: List<SourceChunkSearchHit>,
    queryTokens: List<String>,
    sourceTiersById: Map<String, Int> = emptyMap()
): List<SourceChunkSearchHit> {
    if (hits.size <= 1 || queryTokens.isEmpty()) return hits
    val wordRegexByToken = queryTokens.associateWith { token ->
        Regex("""\b${Regex.escape(token)}\w*""", RegexOption.IGNORE_CASE)
    }
    return hits.sortedWith(
        compareByDescending<SourceChunkSearchHit> { hit ->
            wordRegexByToken.values.count { regex -> regex.containsMatchIn(hit.text) }
        }.thenByDescending { hit ->
            wordRegexByToken.values.sumOf { regex -> regex.findAll(hit.text).count() }
        }.thenBy { hit ->
            sourceTiersById[hit.sourceId]
                ?: com.example.data.ai.GuidelineReferenceRegistry.classifySourceTier(hit.sourceName).rank
        }.thenBy { it.pageNumber }
            .thenBy { it.chunkIndex }
            .thenBy { it.chunkId }
    )
}

fun formatChunksForPrompt(chunks: List<RetrievedSourceChunk>): String {
    if (chunks.isEmpty()) return ""
    return chunks.joinToString("\n\n") { chunk ->
        val matchKind = if (chunk.isTopMatch) "TOP_5" else "SAME_SOURCE"
        val tier = com.example.data.ai.GuidelineReferenceRegistry.classifySourceTier(chunk.sourceName)
        "[Chunk ID: ${chunk.chunkId} | Source ID: ${chunk.sourceId} | Source: ${chunk.sourceName} | Page: ${chunk.pageNumber} | ${tier.label} | Match: $matchKind]\n${chunk.text}"
    }
}

internal fun isFullyNotInLibraryResponse(answerText: String): Boolean {
    val clean = answerText.trim()
    if (clean.isEmpty()) return true
    val lower = clean.lowercase(Locale.ROOT)
    if (!lower.contains("not in library")) return false

    val stripped = lower
        .replace("not in library", "")
        .replace(Regex("""[\s.,:;!\-—*()\[\]"]+"""), " ")
        .trim()
    if (stripped.isEmpty()) return true

    val refusalOnlyMarkers = listOf(
        "the provided chunks do not",
        "the provided library chunks do not",
        "no chunk in the library",
        "none of the provided chunks",
        "not found in the provided",
        "insufficient evidence in the provided chunks"
    )
    return refusalOnlyMarkers.any { lower.contains(it) } && clean.length < 220
}

internal fun resolveCitedLibrarySources(
    answerText: String,
    chunks: List<RetrievedSourceChunk>
): List<String> {
    if (chunks.isEmpty()) return emptyList()
    val lower = answerText.lowercase(Locale.ROOT)
    val distinctSourceCount = chunks.map { it.sourceId }.distinct().size

    val exactChunkOrSourceAndPage = chunks.filter { chunk ->
        val baseName = chunk.sourceName.substringBeforeLast('.').lowercase(Locale.ROOT)
        val fullName = chunk.sourceName.lowercase(Locale.ROOT)
        val hasName = lower.contains(fullName) || (baseName.length >= 4 && lower.contains(baseName))
        val pageRegex = Regex("""\b(?:p\.?|page)\s*${chunk.pageNumber}\b""", RegexOption.IGNORE_CASE)
        val hasPage = pageRegex.containsMatchIn(answerText)
        val hasChunkId = Regex("""\bchunk\s*#?\s*${chunk.chunkId}\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(answerText)
        hasChunkId || (hasName && hasPage)
    }

    val namedSourceMatches = if (exactChunkOrSourceAndPage.isNotEmpty()) {
        exactChunkOrSourceAndPage
    } else {
        chunks.filter { chunk ->
            val baseName = chunk.sourceName.substringBeforeLast('.').lowercase(Locale.ROOT)
            val fullName = chunk.sourceName.lowercase(Locale.ROOT)
            lower.contains(fullName) || (baseName.length >= 4 && lower.contains(baseName))
        }
    }

    val singleSourcePageMatches = if (namedSourceMatches.isEmpty() && distinctSourceCount == 1) {
        chunks.filter { chunk ->
            Regex("""\b(?:p\.?|page)\s*${chunk.pageNumber}\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(answerText)
        }
    } else {
        emptyList()
    }

    val chosen = when {
        namedSourceMatches.isNotEmpty() -> namedSourceMatches
        singleSourcePageMatches.isNotEmpty() -> singleSourcePageMatches
        else -> chunks.filter { it.isTopMatch }.ifEmpty { chunks.take(1) }
    }

    return chosen
        .distinctBy { it.sourceName to it.pageNumber }
        .map { "${it.sourceName} · p. ${it.pageNumber}" }
}

private fun formatLibrarySupportedAnswer(
    rawAnswer: String,
    sourceUsedSummary: String,
    citedSources: List<String>
): String = buildString {
    append(sourceUsedSummary)
    append("\n\n")
    append(rawAnswer)
    val lower = rawAnswer.lowercase(Locale.ROOT)
    val missingSourceOrPage = citedSources.any { citation ->
        val parts = citation.split(" · p. ")
        val sourceTitle = parts.getOrNull(0).orEmpty().lowercase(Locale.ROOT)
        val pageStr = parts.getOrNull(1).orEmpty()
        !lower.contains(sourceTitle.substringBeforeLast('.')) || !lower.contains(pageStr)
    }
    if (citedSources.isNotEmpty() && missingSourceOrPage) {
        append("\n\nCitations: ")
        append(citedSources.joinToString("; "))
    }
}

private fun ensureNotInLibraryPrefix(
    body: String,
    sourceUsedSummary: String
): String = buildString {
    if (!body.contains("not in library", ignoreCase = true)) {
        append("Not in library.\n")
    }
    append(sourceUsedSummary)
    if (body.isNotBlank()) {
        append("\n\n")
        append(body)
    }
}

suspend fun answerQuestionWithIndexedLibrary(
    database: MedMasteryDatabase,
    aiService: MedAiService,
    question: String,
    allowWebSearch: Boolean,
    subjectTrack: SubjectTrack? = null,
    examTrack: ExamTrack? = null,
    onStreamingUpdate: (String) -> Unit = {}
): IndexedLibraryAnswer? {
    val retriever = SourceLibraryRetriever.fromDatabase(database)
    return retriever.answerQuestion(
        question = question,
        allowWebSearch = allowWebSearch
    ) { q, chunksPrompt, useWebSearch ->
        aiService.answerWithIndexedSourceChunks(
            question = q,
            chunksPromptText = chunksPrompt,
            useWebSearch = useWebSearch,
            subjectTrack = subjectTrack,
            examTrack = examTrack,
            onStreamingUpdate = onStreamingUpdate
        )
    }
}

suspend fun saveTutorMessagesToRoom(
    database: MedMasteryDatabase,
    messages: List<TutorMessageEntity>
) = withContext(Dispatchers.IO) {
    database.withTransaction {
        for (message in messages) {
            val insertedId = database.tutorMessageDao().insert(message)
            val resolvedId = if (message.id > 0L) message.id else insertedId
            database.searchIndexDao().deleteByGroupAndItemId(
                AppSearchGroup.TUTOR.name,
                resolvedId.toString()
            )
            database.searchIndexDao().insert(AppSearchEngine.toSearchIndexEntity(message, resolvedId))
        }
    }
}

suspend fun saveLibraryRetrievalNoteToRoom(
    database: MedMasteryDatabase,
    document: DocumentEntity,
    turn: LibraryRetrievalTurn
): NotebookNoteEntity? = withContext(Dispatchers.IO) {
    val noteBody = "$ASK_ANSWER_PROVENANCE_NOTICE\n${turn.sourceUsedSummary}\n\n${turn.answer}"
        .trim()
        .take(MAX_LIBRARY_NOTE_CHARS)
    if (noteBody.isEmpty()) return@withContext null

    val safePage = document.lastPageRead.coerceAtLeast(1)
    val note = NotebookNoteEntity(
        id = "lib_note_${UUID.randomUUID().toString().replace("-", "").take(16)}",
        notebookId = LIBRARY_NOTES_NOTEBOOK_ID,
        subjectTrackId = document.subjectTrackId,
        title = "${document.title} (Source Library)",
        speakerFaculty = document.title,
        examFocus = "Library Reader",
        primaryTopics = noteBody.lineSequence().firstOrNull()?.take(80).orEmpty(),
        auditFlag = "LOCAL_LIBRARY_NOTE",
        confidenceTag = "LOCAL",
        cleanedMarkdown = noteBody,
        auditCorrectionNote = "",
        isBookmarked = false,
        isUserIngested = false,
        createdAt = System.currentTimeMillis(),
        sourceDocumentId = document.id,
        sourcePage = safePage,
        userComment = "Q: ${turn.question.take(280)} · ${turn.sourceUsedSummary} · $ASK_ANSWER_PROVENANCE_NOTICE"
            .take(1000)
    )
    database.withTransaction {
        database.notebookNoteDao().insert(note)
        database.searchIndexDao().deleteByGroupAndItemId(AppSearchGroup.NOTES.name, note.id)
        AppSearchEngine.toSearchIndexEntity(note)?.let { indexEntity ->
            database.searchIndexDao().insert(indexEntity)
        }
    }
    note
}
