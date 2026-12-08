package com.example.data.local

import android.util.Log
import com.example.data.model.ASK_ANSWER_PROVENANCE_NOTICE
import com.example.data.model.DAILY_ASK_REQUEST_LIMIT_PER_DOC
import com.example.data.model.DocumentAskTurn
import com.example.data.model.MAX_ASK_CHAT_TURNS
import com.example.data.model.MAX_PAGES_PER_ASK_REQUEST
import com.example.data.model.askInstructionFor
import com.example.data.model.defaultAskPageRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

private const val TAG = "LibraryAskCoord"

sealed interface LibraryAskUiState {
    data object Idle : LibraryAskUiState

    data class Active(
        val document: DocumentEntity,
        val startPage: Int,
        val endPage: Int,
        val totalDocumentPages: Int,
        val questionDraft: String = "",
        val allowGeneralKnowledge: Boolean = false,
        val turns: List<DocumentAskTurn> = emptyList(),
        val awaitingConfirmation: Boolean = false,
        val confirmedRange: Pair<Int, Int>? = null,
        val isSending: Boolean = false,
        val remainingToday: Int = DAILY_ASK_REQUEST_LIMIT_PER_DOC,
        val errorMessage: String? = null
    ) : LibraryAskUiState {
        val selectedPageCount: Int
            get() = (endPage - startPage + 1).coerceAtLeast(1)

        val isRangeWithinLimit: Boolean
            get() = selectedPageCount <= MAX_PAGES_PER_ASK_REQUEST

        val needsRangeConfirmation: Boolean
            get() = confirmedRange != (startPage to endPage)

        val rangeValidationMessage: String?
            get() = if (selectedPageCount > MAX_PAGES_PER_ASK_REQUEST) {
                "You selected $selectedPageCount pages. Maximum is $MAX_PAGES_PER_ASK_REQUEST pages per request — please narrow your page range."
            } else {
                null
            }

        fun confirmationPromptText(): String =
            "This sends the text of pages $startPage to $endPage and your question to Google Gemini. Your file is not uploaded. Follow-up questions in this chat send the same pages again. Continue?"
    }
}

class LibraryAskCoordinator(
    private val repository: MedRepository,
    private val quotaStore: AskQuotaStore,
    private val serviceHandlesTransientFallback: Boolean = false,
    private val askCall: suspend (
        pagesText: String,
        startPage: Int,
        endPage: Int,
        question: String,
        history: List<Pair<String, String>>,
        instructionPrompt: String
    ) -> String
) {
    private val _uiState = MutableStateFlow<LibraryAskUiState>(LibraryAskUiState.Idle)
    val uiState: StateFlow<LibraryAskUiState> = _uiState.asStateFlow()

    fun openSheet(
        document: DocumentEntity,
        currentPage: Int? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val totalPages = maxOf(document.pageCount, 1)
        val anchorPage = currentPage ?: document.lastPageRead
        val (defaultStart, defaultEnd) = defaultAskPageRange(anchorPage, totalPages)
        val remaining = quotaStore.getRemainingToday(document.id, nowMillis)
        _uiState.value = LibraryAskUiState.Active(
            document = document,
            startPage = defaultStart,
            endPage = defaultEnd,
            totalDocumentPages = totalPages,
            questionDraft = "",
            allowGeneralKnowledge = false,
            turns = emptyList(),
            awaitingConfirmation = false,
            confirmedRange = null,
            isSending = false,
            remainingToday = remaining,
            errorMessage = null
        )
    }

    fun updateRange(
        startPage: Int,
        endPage: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val current = _uiState.value as? LibraryAskUiState.Active ?: return
        if (current.isSending) return
        val total = current.totalDocumentPages.coerceAtLeast(1)
        val safeStart = startPage.coerceIn(1, total)
        val safeEnd = endPage.coerceIn(safeStart, total)
        val newPair = safeStart to safeEnd
        val rangeChanged = newPair != current.confirmedRange
        _uiState.value = current.copy(
            startPage = safeStart,
            endPage = safeEnd,
            confirmedRange = if (rangeChanged) null else current.confirmedRange,
            awaitingConfirmation = if (rangeChanged) false else current.awaitingConfirmation,
            remainingToday = quotaStore.getRemainingToday(current.document.id, nowMillis),
            errorMessage = null
        )
    }

    fun updateQuestionDraft(question: String) {
        val current = _uiState.value as? LibraryAskUiState.Active ?: return
        if (current.isSending) return
        _uiState.value = current.copy(
            questionDraft = question,
            errorMessage = null
        )
    }

    fun setAllowGeneralKnowledge(allowed: Boolean) {
        val current = _uiState.value as? LibraryAskUiState.Active ?: return
        if (current.isSending) return
        _uiState.value = current.copy(
            allowGeneralKnowledge = allowed,
            errorMessage = null
        )
    }

    fun cancelConfirmation() {
        val current = _uiState.value as? LibraryAskUiState.Active ?: return
        if (current.isSending) return
        _uiState.value = current.copy(awaitingConfirmation = false)
    }

    suspend fun requestOrSendQuestion(nowMillis: Long = System.currentTimeMillis()) {
        val current = _uiState.value as? LibraryAskUiState.Active ?: return
        if (current.isSending) return

        val remaining = quotaStore.getRemainingToday(current.document.id, nowMillis)
        if (remaining <= 0) {
            _uiState.value = current.copy(
                remainingToday = 0,
                awaitingConfirmation = false,
                errorMessage = "Daily limit of $DAILY_ASK_REQUEST_LIMIT_PER_DOC questions reached for \"${current.document.title}\". Nothing was sent. Try again tomorrow."
            )
            return
        }

        if (!current.isRangeWithinLimit) {
            _uiState.value = current.copy(
                awaitingConfirmation = false,
                errorMessage = current.rangeValidationMessage
            )
            return
        }

        if (current.questionDraft.trim().isEmpty()) {
            _uiState.value = current.copy(
                awaitingConfirmation = false,
                errorMessage = "Enter a question first."
            )
            return
        }

        if (current.needsRangeConfirmation) {
            _uiState.value = current.copy(
                awaitingConfirmation = true,
                remainingToday = remaining,
                errorMessage = null
            )
            return
        }

        executeSend(nowMillis)
    }

    suspend fun confirmAndSend(nowMillis: Long = System.currentTimeMillis()) {
        val current = _uiState.value as? LibraryAskUiState.Active ?: return
        if (current.isSending) return

        val remaining = quotaStore.getRemainingToday(current.document.id, nowMillis)
        if (remaining <= 0) {
            _uiState.value = current.copy(
                remainingToday = 0,
                awaitingConfirmation = false,
                errorMessage = "Daily limit of $DAILY_ASK_REQUEST_LIMIT_PER_DOC questions reached for \"${current.document.title}\". Nothing was sent. Try again tomorrow."
            )
            return
        }

        if (!current.isRangeWithinLimit) {
            _uiState.value = current.copy(
                awaitingConfirmation = false,
                errorMessage = current.rangeValidationMessage
            )
            return
        }

        if (current.questionDraft.trim().isEmpty()) {
            _uiState.value = current.copy(
                awaitingConfirmation = false,
                errorMessage = "Enter a question first."
            )
            return
        }

        executeSend(nowMillis)
    }

    private suspend fun executeSend(nowMillis: Long) {
        val active = _uiState.value as? LibraryAskUiState.Active ?: return
        val doc = active.document
        val cleanQuestion = active.questionDraft.trim()
        val remainingBefore = quotaStore.getRemainingToday(doc.id, nowMillis)

        if (remainingBefore <= 0 || !active.isRangeWithinLimit || cleanQuestion.isEmpty()) {
            return
        }

        val allPages = repository.getDocumentPagesOnce(doc.id).associate { it.pageNumber to it.text }
        val selectedPagesText = buildString {
            for (p in active.startPage..active.endPage) {
                val pageText = allPages[p]?.trim().orEmpty()
                if (pageText.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append("[Page ").append(p).append("]\n")
                    append(pageText)
                }
            }
        }

        if (selectedPagesText.isBlank()) {
            _uiState.value = active.copy(
                awaitingConfirmation = false,
                isSending = false,
                errorMessage = "No extracted text found in pages ${active.startPage} to ${active.endPage}. Nothing was sent to Gemini."
            )
            return
        }

        _uiState.value = active.copy(
            awaitingConfirmation = false,
            isSending = true,
            remainingToday = remainingBefore,
            errorMessage = null
        )

        val instruction = askInstructionFor(active.allowGeneralKnowledge)
        val historyPairs = active.turns.takeLast(MAX_ASK_CHAT_TURNS).map { it.question to it.answer }

        val answerText = try {
            invokeWithAtMostOneRetry(
                pagesText = selectedPagesText,
                startPage = active.startPage,
                endPage = active.endPage,
                question = cleanQuestion,
                history = historyPairs,
                instructionPrompt = instruction
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Privacy rule: log ONLY page range and exception class name — NEVER document text, question, or answer
            Log.e(TAG, "Document Ask request failed for pp. ${active.startPage}-${active.endPage}: ${e::class.simpleName}")
            val classified = classifySummaryError(e)
            val displayMessage = if (classified.kind == SummaryErrorKind.OTHER && e.localizedMessage.isNullOrBlank()) {
                "Failed to answer question."
            } else {
                classified.userMessage
            }
            _uiState.value = active.copy(
                awaitingConfirmation = false,
                isSending = false,
                remainingToday = quotaStore.getRemainingToday(doc.id, nowMillis),
                errorMessage = displayMessage
            )
            return
        }

        val remainingAfter = quotaStore.recordRequestUsed(doc.id, nowMillis)
        val newTurn = DocumentAskTurn(
            id = "ask_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            question = cleanQuestion,
            answer = answerText,
            startPage = active.startPage,
            endPage = active.endPage,
            allowGeneralKnowledge = active.allowGeneralKnowledge,
            createdAt = nowMillis,
            isSavedAsNote = false
        )
        val updatedTurns = (active.turns + newTurn).takeLast(MAX_ASK_CHAT_TURNS)

        _uiState.value = active.copy(
            questionDraft = "",
            turns = updatedTurns,
            awaitingConfirmation = false,
            confirmedRange = active.startPage to active.endPage,
            isSending = false,
            remainingToday = remainingAfter,
            errorMessage = null
        )
    }

    private suspend fun invokeWithAtMostOneRetry(
        pagesText: String,
        startPage: Int,
        endPage: Int,
        question: String,
        history: List<Pair<String, String>>,
        instructionPrompt: String
    ): String {
        return try {
            askCall(pagesText, startPage, endPage, question, history, instructionPrompt)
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
            Log.w(TAG, "Retrying document Ask once for pp. $startPage-$endPage after ${classified.kind}")
            askCall(pagesText, startPage, endPage, question, history, instructionPrompt)
        }
    }

    suspend fun saveTurnAsNote(turnId: String): Boolean {
        val active = _uiState.value as? LibraryAskUiState.Active ?: return false
        val target = active.turns.firstOrNull { it.id == turnId } ?: return false
        if (target.isSavedAsNote) return true

        val doc = active.document
        val pageRangeHeader = "${doc.title}, pp. ${target.startPage}-${target.endPage}"
        val noteExcerpt = "$ASK_ANSWER_PROVENANCE_NOTICE\n$pageRangeHeader\n\n${target.answer}"
        val noteComment = "Q: ${target.question.take(280)} · $pageRangeHeader · $ASK_ANSWER_PROVENANCE_NOTICE"

        val saved = repository.saveLibraryNote(
            document = doc,
            page = target.startPage,
            selectedText = noteExcerpt,
            comment = noteComment
        ) ?: return false

        val latest = _uiState.value as? LibraryAskUiState.Active ?: return true
        _uiState.value = latest.copy(
            turns = latest.turns.map { turn ->
                if (turn.id == turnId) turn.copy(isSavedAsNote = true) else turn
            }
        )
        return true
    }

    fun dismiss() {
        _uiState.value = LibraryAskUiState.Idle
    }
}
