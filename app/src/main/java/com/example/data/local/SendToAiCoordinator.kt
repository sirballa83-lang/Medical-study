package com.example.data.local

import com.example.data.model.SEND_TO_AI_MAX_CHARS
import com.example.data.model.SendToAiPayloadBuilder
import com.example.data.model.SendToAiPendingAction
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.SendToAiTemplate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SendToAiUiState {
    data object Idle : SendToAiUiState

    data class Active(
        val sourceRequest: SendToAiSourceRequest,
        val selectedTemplate: SendToAiTemplate = SendToAiTemplate.EXPLAIN_THIS,
        val customQuestion: String = "",
        val previewText: String,
        val pendingPrivacyAction: SendToAiPendingAction? = null
    ) : SendToAiUiState {
        val characterCount: Int
            get() = previewText.length

        val isOverLimit: Boolean
            get() = previewText.length > SEND_TO_AI_MAX_CHARS

        val canExecuteAction: Boolean
            get() = previewText.trim().isNotEmpty() && !isOverLimit
    }
}

sealed interface SendToAiDispatchResult {
    data class BlockedOverLimit(val count: Int) : SendToAiDispatchResult
    data object NeedsPrivacyConfirmation : SendToAiDispatchResult
    data class ReadyToCopy(val plainText: String) : SendToAiDispatchResult
    data class ReadyToShare(val plainText: String) : SendToAiDispatchResult
}

class SendToAiCoordinator {
    private val _uiState = MutableStateFlow<SendToAiUiState>(SendToAiUiState.Idle)
    val uiState: StateFlow<SendToAiUiState> = _uiState.asStateFlow()

    // Session-scoped in-memory confirmation flag: resets automatically whenever the app restarts
    private val _hasConfirmedPrivacyThisSession = MutableStateFlow(false)
    val hasConfirmedPrivacyThisSession: StateFlow<Boolean> = _hasConfirmedPrivacyThisSession.asStateFlow()

    fun openSheet(request: SendToAiSourceRequest) {
        val defaultTemplate = SendToAiTemplate.EXPLAIN_THIS
        val initialPreview = SendToAiPayloadBuilder.buildPreviewText(
            template = defaultTemplate,
            customQuestion = "",
            bodyText = request.bodyText,
            sourceLabel = request.sourceLabel
        )
        _uiState.value = SendToAiUiState.Active(
            sourceRequest = request,
            selectedTemplate = defaultTemplate,
            customQuestion = "",
            previewText = initialPreview,
            pendingPrivacyAction = null
        )
    }

    fun selectTemplate(template: SendToAiTemplate) {
        val active = _uiState.value as? SendToAiUiState.Active ?: return
        val rebuilt = SendToAiPayloadBuilder.buildPreviewText(
            template = template,
            customQuestion = active.customQuestion,
            bodyText = active.sourceRequest.bodyText,
            sourceLabel = active.sourceRequest.sourceLabel
        )
        _uiState.value = active.copy(
            selectedTemplate = template,
            previewText = rebuilt
        )
    }

    fun updateCustomQuestion(question: String) {
        val active = _uiState.value as? SendToAiUiState.Active ?: return
        val rebuilt = SendToAiPayloadBuilder.buildPreviewText(
            template = active.selectedTemplate,
            customQuestion = question,
            bodyText = active.sourceRequest.bodyText,
            sourceLabel = active.sourceRequest.sourceLabel
        )
        _uiState.value = active.copy(
            customQuestion = question,
            previewText = rebuilt
        )
    }

    fun updatePreviewText(text: String) {
        val active = _uiState.value as? SendToAiUiState.Active ?: return
        _uiState.value = active.copy(previewText = text)
    }

    fun requestCopy(): SendToAiDispatchResult {
        return requestAction(SendToAiPendingAction.COPY)
    }

    fun requestShare(): SendToAiDispatchResult {
        return requestAction(SendToAiPendingAction.SHARE)
    }

    private fun requestAction(action: SendToAiPendingAction): SendToAiDispatchResult {
        val active = _uiState.value as? SendToAiUiState.Active ?: return SendToAiDispatchResult.BlockedOverLimit(0)
        if (active.isOverLimit || active.previewText.trim().isEmpty()) {
            return SendToAiDispatchResult.BlockedOverLimit(active.characterCount)
        }
        if (!_hasConfirmedPrivacyThisSession.value) {
            _uiState.value = active.copy(pendingPrivacyAction = action)
            return SendToAiDispatchResult.NeedsPrivacyConfirmation
        }
        return when (action) {
            SendToAiPendingAction.COPY -> SendToAiDispatchResult.ReadyToCopy(active.previewText)
            SendToAiPendingAction.SHARE -> SendToAiDispatchResult.ReadyToShare(active.previewText)
        }
    }

    fun confirmPrivacyAndContinue(): SendToAiDispatchResult? {
        val active = _uiState.value as? SendToAiUiState.Active ?: return null
        val pending = active.pendingPrivacyAction ?: return null
        _hasConfirmedPrivacyThisSession.value = true
        _uiState.value = active.copy(pendingPrivacyAction = null)
        if (active.isOverLimit || active.previewText.trim().isEmpty()) {
            return SendToAiDispatchResult.BlockedOverLimit(active.characterCount)
        }
        return when (pending) {
            SendToAiPendingAction.COPY -> SendToAiDispatchResult.ReadyToCopy(active.previewText)
            SendToAiPendingAction.SHARE -> SendToAiDispatchResult.ReadyToShare(active.previewText)
        }
    }

    fun cancelPrivacyConfirmation() {
        val active = _uiState.value as? SendToAiUiState.Active ?: return
        _uiState.value = active.copy(pendingPrivacyAction = null)
    }

    fun dismiss() {
        _uiState.value = SendToAiUiState.Idle
    }
}
