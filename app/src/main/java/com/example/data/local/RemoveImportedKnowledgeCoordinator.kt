package com.example.data.local

import com.example.data.remote.ImportedKnowledgeCloudCleaner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface RemoveImportedKnowledgeDialogState {
    data object Closed : RemoveImportedKnowledgeDialogState
    data class Confirm(
        val previousRemoval: ImportedKnowledgeRemovalRecord?
    ) : RemoveImportedKnowledgeDialogState
    data object Removing : RemoveImportedKnowledgeDialogState
    data class Result(
        val record: ImportedKnowledgeRemovalRecord
    ) : RemoveImportedKnowledgeDialogState
}

class RemoveImportedKnowledgeCoordinator(
    private val repository: MedRepository,
    private val studyPrefsStore: StudyPreferencesStore,
    private val isSignedIn: () -> Boolean,
    private val cloudCleaner: ImportedKnowledgeCloudCleaner?
) {
    private val _dialogState = MutableStateFlow<RemoveImportedKnowledgeDialogState>(
        RemoveImportedKnowledgeDialogState.Closed
    )
    val dialogState: StateFlow<RemoveImportedKnowledgeDialogState> = _dialogState.asStateFlow()

    val lastRemoval: StateFlow<ImportedKnowledgeRemovalRecord?> = studyPrefsStore.lastImportedRemoval

    fun openConfirmDialog() {
        _dialogState.value = RemoveImportedKnowledgeDialogState.Confirm(
            previousRemoval = lastRemoval.value
        )
    }

    fun dismiss() {
        if (_dialogState.value !is RemoveImportedKnowledgeDialogState.Removing) {
            _dialogState.value = RemoveImportedKnowledgeDialogState.Closed
        }
    }

    suspend fun confirmAndRemove(
        nowMillis: Long = System.currentTimeMillis(),
        onCloudError: (Throwable) -> Unit = {},
        onCloudSuccess: () -> Unit = {}
    ): ImportedKnowledgeRemovalRecord {
        _dialogState.value = RemoveImportedKnowledgeDialogState.Removing
        val ids = repository.getImportedKnowledgeIds()
        var cloudDeleted = false
        var cloudErrorMessage: String? = null

        val cleaner = cloudCleaner
        if (isSignedIn() && cleaner != null) {
            val cloudResult = try {
                cleaner.deleteImportedKnowledge(
                    noteIds = ids.noteIds,
                    cardIds = ids.cardIds
                )
            } catch (e: CancellationException) {
                _dialogState.value = RemoveImportedKnowledgeDialogState.Closed
                throw e
            } catch (e: Exception) {
                kotlin.Result.failure(e)
            }
            if (cloudResult.isSuccess) {
                cloudDeleted = true
                onCloudSuccess()
            } else {
                val err = cloudResult.exceptionOrNull()
                cloudErrorMessage = err?.localizedMessage ?: "Cloud delete failed; removed locally."
                if (err != null) {
                    onCloudError(err)
                }
            }
        }

        val localResult = repository.removeImportedKnowledge()
        val record = ImportedKnowledgeRemovalRecord(
            totalRemoved = localResult.totalRemoved,
            notesRemoved = localResult.notesRemoved,
            cardsRemoved = localResult.cardsRemoved,
            removedAtMillis = nowMillis,
            cloudDeleted = cloudDeleted,
            cloudErrorMessage = cloudErrorMessage
        )
        studyPrefsStore.setLastImportedRemoval(record)
        _dialogState.value = RemoveImportedKnowledgeDialogState.Result(record)
        return record
    }
}
