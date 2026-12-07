package com.example.data.local

import android.util.Log
import com.example.data.model.DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC
import com.example.data.model.PageChunkRange
import com.example.data.model.SUMMARY_TUTOR_INSTRUCTION
import com.example.data.model.SummaryLength
import com.example.data.model.splitPageRangeIntoChunks
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private const val TAG = "LibrarySummaryCoord"

sealed interface LibrarySummaryUiState {
    data object Idle : LibrarySummaryUiState

    data class Configuring(
        val document: DocumentEntity,
        val startPage: Int,
        val endPage: Int,
        val length: SummaryLength,
        val totalDocumentPages: Int,
        val chunks: List<PageChunkRange>,
        val remainingToday: Int
    ) : LibrarySummaryUiState

    data class RunningChunk(
        val document: DocumentEntity,
        val currentChunk: PageChunkRange,
        val totalChunks: Int,
        val length: SummaryLength,
        val remainingToday: Int
    ) : LibrarySummaryUiState

    data class AwaitingNextChunk(
        val document: DocumentEntity,
        val completedChunk: PageChunkRange,
        val nextChunk: PageChunkRange,
        val totalChunks: Int,
        val length: SummaryLength,
        val savedChunksCount: Int,
        val remainingToday: Int
    ) : LibrarySummaryUiState

    data class Completed(
        val document: DocumentEntity,
        val savedChunksCount: Int,
        val remainingToday: Int
    ) : LibrarySummaryUiState

    data class Error(
        val document: DocumentEntity,
        val failedChunk: PageChunkRange?,
        val message: String,
        val savedChunksCount: Int,
        val remainingToday: Int
    ) : LibrarySummaryUiState
}

internal enum class SummaryErrorKind(val canAutoRetryOnce: Boolean) {
    APP_CHECK_REJECTED(false),
    QUOTA_EXCEEDED(true),
    NO_INTERNET(true),
    TIMEOUT(true),
    OTHER(false)
}

internal data class ClassifiedSummaryError(
    val kind: SummaryErrorKind,
    val userMessage: String
)

internal fun classifySummaryError(error: Throwable): ClassifiedSummaryError {
    val chain = generateSequence(error) { it.cause }.toList()
    val combinedMsg = chain.joinToString(" ") { it.message.orEmpty() }.lowercase()

    if ("app check" in combinedMsg || "attestation" in combinedMsg || "403" in combinedMsg || "permission_denied" in combinedMsg) {
        return ClassifiedSummaryError(
            kind = SummaryErrorKind.APP_CHECK_REJECTED,
            userMessage = "App Check rejected this request. Register your debug token in Firebase App Check or verify app integrity and try again."
        )
    }

    if (chain.any { it is QuotaExceededException } ||
        "quota" in combinedMsg ||
        "resource_exhausted" in combinedMsg ||
        "resource exhausted" in combinedMsg ||
        "rate limit" in combinedMsg ||
        "too many requests" in combinedMsg ||
        "429" in combinedMsg
    ) {
        return ClassifiedSummaryError(
            kind = SummaryErrorKind.QUOTA_EXCEEDED,
            userMessage = "Gemini quota exceeded right now. Wait a moment and try again."
        )
    }

    if (chain.any { it is UnknownHostException || it is ConnectException || it is IOException } ||
        "unable to resolve host" in combinedMsg ||
        "failed to connect" in combinedMsg ||
        "network" in combinedMsg ||
        "no internet" in combinedMsg ||
        "offline" in combinedMsg
    ) {
        return ClassifiedSummaryError(
            kind = SummaryErrorKind.NO_INTERNET,
            userMessage = "No internet connection. Check your connection and try again."
        )
    }

    if (chain.any { it is TimeoutCancellationException || it is RequestTimeoutException || it is SocketTimeoutException } ||
        "timed out" in combinedMsg ||
        "timeout" in combinedMsg ||
        "deadline exceeded" in combinedMsg
    ) {
        return ClassifiedSummaryError(
            kind = SummaryErrorKind.TIMEOUT,
            userMessage = "Summary request timed out. Try a smaller page range."
        )
    }

    if (chain.any { it is ServerException } && ("503" in combinedMsg || "504" in combinedMsg || "unavailable" in combinedMsg || "overloaded" in combinedMsg)) {
        return ClassifiedSummaryError(
            kind = SummaryErrorKind.TIMEOUT,
            userMessage = "Gemini service is temporarily busy. Please try again shortly."
        )
    }

    return ClassifiedSummaryError(
        kind = SummaryErrorKind.OTHER,
        userMessage = error.localizedMessage?.takeIf { it.isNotBlank() }
            ?: "Failed to summarize selected pages."
    )
}

class LibrarySummaryCoordinator(
    private val repository: MedRepository,
    private val quotaStore: SummaryQuotaStore,
    private val serviceHandlesTransientFallback: Boolean = false,
    private val summarizeCall: suspend (
        pagesText: String,
        chunk: PageChunkRange,
        length: SummaryLength,
        instructionPrompt: String
    ) -> String
) {
    private val _uiState = MutableStateFlow<LibrarySummaryUiState>(LibrarySummaryUiState.Idle)
    val uiState: StateFlow<LibrarySummaryUiState> = _uiState.asStateFlow()

    private var activeDocument: DocumentEntity? = null
    private var activeLength: SummaryLength = SummaryLength.SHORT
    private var activeChunks: List<PageChunkRange> = emptyList()
    private var nextChunkListIndex: Int = 0
    private var savedCountInSession: Int = 0
    private var cachedPagesByNumber: Map<Int, String> = emptyMap()

    fun openSetup(
        document: DocumentEntity,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val totalPages = maxOf(document.pageCount, 1)
        val remaining = quotaStore.getRemainingToday(document.id, nowMillis)
        val chunks = splitPageRangeIntoChunks(1, totalPages)
        activeDocument = document
        activeLength = SummaryLength.SHORT
        activeChunks = chunks
        nextChunkListIndex = 0
        savedCountInSession = 0
        cachedPagesByNumber = emptyMap()
        _uiState.value = LibrarySummaryUiState.Configuring(
            document = document,
            startPage = 1,
            endPage = totalPages,
            length = SummaryLength.SHORT,
            totalDocumentPages = totalPages,
            chunks = chunks,
            remainingToday = remaining
        )
    }

    fun updateRangeAndLength(
        startPage: Int,
        endPage: Int,
        length: SummaryLength,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val current = _uiState.value as? LibrarySummaryUiState.Configuring ?: return
        val total = current.totalDocumentPages.coerceAtLeast(1)
        val safeStart = startPage.coerceIn(1, total)
        val safeEnd = endPage.coerceIn(safeStart, total)
        val chunks = splitPageRangeIntoChunks(safeStart, safeEnd)
        activeLength = length
        activeChunks = chunks
        _uiState.value = current.copy(
            startPage = safeStart,
            endPage = safeEnd,
            length = length,
            chunks = chunks,
            remainingToday = quotaStore.getRemainingToday(current.document.id, nowMillis)
        )
    }

    fun dismiss() {
        activeDocument = null
        activeChunks = emptyList()
        nextChunkListIndex = 0
        savedCountInSession = 0
        cachedPagesByNumber = emptyMap()
        _uiState.value = LibrarySummaryUiState.Idle
    }

    suspend fun confirmAndStart(nowMillis: Long = System.currentTimeMillis()) {
        val cfg = _uiState.value as? LibrarySummaryUiState.Configuring ?: return
        val doc = cfg.document

        val remaining = quotaStore.getRemainingToday(doc.id, nowMillis)
        if (remaining <= 0) {
            _uiState.value = LibrarySummaryUiState.Error(
                document = doc,
                failedChunk = null,
                message = "Daily limit of $DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC summary requests reached for \"${doc.title}\". Try again tomorrow.",
                savedChunksCount = 0,
                remainingToday = 0
            )
            return
        }

        val pages = repository.getDocumentPagesOnce(doc.id)
        cachedPagesByNumber = pages.associate { it.pageNumber to it.text }
        val hasAnyTextInRange = (cfg.startPage..cfg.endPage).any { pageNo ->
            !cachedPagesByNumber[pageNo].isNullOrBlank()
        }
        if (!hasAnyTextInRange) {
            _uiState.value = LibrarySummaryUiState.Error(
                document = doc,
                failedChunk = null,
                message = "No extracted text found in pages ${cfg.startPage} to ${cfg.endPage}. Nothing was sent to Gemini.",
                savedChunksCount = 0,
                remainingToday = remaining
            )
            return
        }

        activeDocument = doc
        activeLength = cfg.length
        activeChunks = cfg.chunks
        nextChunkListIndex = 0
        savedCountInSession = 0
        executeCurrentChunk(nowMillis)
    }

    suspend fun continueWithNextChunk(nowMillis: Long = System.currentTimeMillis()) {
        if (_uiState.value !is LibrarySummaryUiState.AwaitingNextChunk) return
        executeCurrentChunk(nowMillis)
    }

    private suspend fun executeCurrentChunk(nowMillis: Long) {
        val doc = activeDocument ?: return
        val chunk = activeChunks.getOrNull(nextChunkListIndex) ?: return
        val remainingBefore = quotaStore.getRemainingToday(doc.id, nowMillis)

        if (remainingBefore <= 0) {
            _uiState.value = LibrarySummaryUiState.Error(
                document = doc,
                failedChunk = chunk,
                message = "Daily limit of $DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC summary requests reached for \"${doc.title}\". Earlier summaries were kept.",
                savedChunksCount = savedCountInSession,
                remainingToday = 0
            )
            return
        }

        val chunkPagesText = buildString {
            for (p in chunk.startPage..chunk.endPage) {
                val pageText = cachedPagesByNumber[p]?.trim().orEmpty()
                if (pageText.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append("[Page ").append(p).append("]\n")
                    append(pageText)
                }
            }
        }
        if (chunkPagesText.isBlank()) {
            // Skip blank chunk without spending a Gemini call
            nextChunkListIndex++
            if (nextChunkListIndex >= activeChunks.size) {
                _uiState.value = LibrarySummaryUiState.Completed(
                    document = doc,
                    savedChunksCount = savedCountInSession,
                    remainingToday = quotaStore.getRemainingToday(doc.id, nowMillis)
                )
            } else {
                val nextChunk = activeChunks[nextChunkListIndex]
                _uiState.value = LibrarySummaryUiState.AwaitingNextChunk(
                    document = doc,
                    completedChunk = chunk,
                    nextChunk = nextChunk,
                    totalChunks = activeChunks.size,
                    length = activeLength,
                    savedChunksCount = savedCountInSession,
                    remainingToday = quotaStore.getRemainingToday(doc.id, nowMillis)
                )
            }
            return
        }

        _uiState.value = LibrarySummaryUiState.RunningChunk(
            document = doc,
            currentChunk = chunk,
            totalChunks = activeChunks.size,
            length = activeLength,
            remainingToday = remainingBefore
        )

        val summaryResult = try {
            invokeChunkWithAtMostOneRetry(chunkPagesText, chunk, activeLength)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Privacy rule: log ONLY chunk page range & exception class, never document or summary text
            Log.e(TAG, "Summary request failed for pp. ${chunk.startPage}-${chunk.endPage}: ${e::class.simpleName}")
            val classified = classifySummaryError(e)
            _uiState.value = LibrarySummaryUiState.Error(
                document = doc,
                failedChunk = chunk,
                message = classified.userMessage,
                savedChunksCount = savedCountInSession,
                remainingToday = quotaStore.getRemainingToday(doc.id, nowMillis)
            )
            return
        }

        repository.saveDocumentSummary(
            documentId = doc.id,
            startPage = chunk.startPage,
            endPage = chunk.endPage,
            summaryText = summaryResult
        )
        savedCountInSession++
        val remainingAfter = quotaStore.recordRequestUsed(doc.id, nowMillis)
        nextChunkListIndex++

        if (nextChunkListIndex >= activeChunks.size) {
            _uiState.value = LibrarySummaryUiState.Completed(
                document = doc,
                savedChunksCount = savedCountInSession,
                remainingToday = remainingAfter
            )
        } else {
            _uiState.value = LibrarySummaryUiState.AwaitingNextChunk(
                document = doc,
                completedChunk = chunk,
                nextChunk = activeChunks[nextChunkListIndex],
                totalChunks = activeChunks.size,
                length = activeLength,
                savedChunksCount = savedCountInSession,
                remainingToday = remainingAfter
            )
        }
    }

    private suspend fun invokeChunkWithAtMostOneRetry(
        pagesText: String,
        chunk: PageChunkRange,
        length: SummaryLength
    ): String {
        return try {
            summarizeCall(pagesText, chunk, length, SUMMARY_TUTOR_INSTRUCTION)
        } catch (e: CancellationException) {
            throw e
        } catch (firstError: Exception) {
            val classified = classifySummaryError(firstError)
            val shouldRetry = when (classified.kind) {
                SummaryErrorKind.NO_INTERNET -> true
                SummaryErrorKind.QUOTA_EXCEEDED, SummaryErrorKind.TIMEOUT -> !serviceHandlesTransientFallback
                SummaryErrorKind.APP_CHECK_REJECTED, SummaryErrorKind.OTHER -> false
            }
            if (!shouldRetry) {
                throw firstError
            }
            Log.w(TAG, "Retrying summary chunk pp. ${chunk.startPage}-${chunk.endPage} once after ${classified.kind}")
            summarizeCall(pagesText, chunk, length, SUMMARY_TUTOR_INSTRUCTION)
        }
    }
}
