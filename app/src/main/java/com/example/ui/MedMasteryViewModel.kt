package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.MedAiService
import com.example.data.local.AnkiCardEntity
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.SeedNotebookData
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.ExamTrack
import com.example.data.model.SubjectTrack
import com.example.data.remote.FirestoreRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "MedMasteryViewModel"

sealed interface AiTaskState {
    data object Idle : AiTaskState
    data class Loading(val label: String) : AiTaskState
    data class Streaming(val partialText: String, val label: String) : AiTaskState
    data class Success(val message: String) : AiTaskState
    data class Error(val message: String) : AiTaskState
}

sealed interface CloudSyncState {
    data object Guest : CloudSyncState
    data object Syncing : CloudSyncState
    data class Synced(val displayName: String, val email: String) : CloudSyncState
    data class Error(val message: String) : CloudSyncState
}

class MedMasteryViewModel(
    private val repository: MedRepository,
    private val firestoreRepository: FirestoreRepository?,
    private val currentUserId: String?,
    private val currentUserDisplayName: String,
    private val currentUserEmail: String
) : ViewModel() {

    private val isGuestMode: Boolean
        get() = currentUserId.isNullOrBlank() || firestoreRepository == null

    private val aiService by lazy { MedAiService() }

    val notes: StateFlow<List<NotebookNoteEntity>> = repository.allNotes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vignettes: StateFlow<List<VignetteEntity>> = repository.allVignettes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val attempts: StateFlow<List<VignetteAttemptEntity>> = repository.allAttempts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val ankiCards: StateFlow<List<AnkiCardEntity>> = repository.allAnkiCards
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tutorMessages: StateFlow<List<TutorMessageEntity>> = repository.tutorMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _cloudSyncState = MutableStateFlow<CloudSyncState>(
        if (isGuestMode) CloudSyncState.Guest else CloudSyncState.Syncing
    )
    val cloudSyncState: StateFlow<CloudSyncState> = _cloudSyncState.asStateFlow()

    private val _selectedExamTrack = MutableStateFlow(ExamTrack.USMLE_STEP_3)
    val selectedExamTrack: StateFlow<ExamTrack> = _selectedExamTrack.asStateFlow()

    private val _selectedSubjectFilter = MutableStateFlow<SubjectTrack?>(null)
    val selectedSubjectFilter: StateFlow<SubjectTrack?> = _selectedSubjectFilter.asStateFlow()

    private val _tutorState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val tutorState: StateFlow<AiTaskState> = _tutorState.asStateFlow()

    private val _generatorState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val generatorState: StateFlow<AiTaskState> = _generatorState.asStateFlow()

    private val _transcriptState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val transcriptState: StateFlow<AiTaskState> = _transcriptState.asStateFlow()

    private val _ankiGenState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val ankiGenState: StateFlow<AiTaskState> = _ankiGenState.asStateFlow()

    init {
        if (isGuestMode) {
            initializeGuestMode()
        } else {
            initializeAuthenticatedUserAndSync(
                uid = currentUserId!!,
                cloudRepo = firestoreRepository!!
            )
        }
    }

    private fun initializeGuestMode() {
        _cloudSyncState.value = CloudSyncState.Guest
        viewModelScope.launch {
            repository.prepareForGuestMode()
            repository.getSavedGuestExamTrackOrNull()?.let { savedTrack ->
                _selectedExamTrack.value = savedTrack
            }
        }
    }

    private fun initializeAuthenticatedUserAndSync(
        uid: String,
        cloudRepo: FirestoreRepository
    ) {
        viewModelScope.launch {
            val isTransitionFromGuest = repository.prepareForAuthenticatedUser(uid)
            val guestSnapshot = if (isTransitionFromGuest) {
                repository.loadGuestDataSnapshot()
            } else null

            val initialTrack = guestSnapshot?.selectedExamTrack ?: _selectedExamTrack.value
            _selectedExamTrack.value = initialTrack

            val profileResult = cloudRepo.ensureUserProfile(
                displayName = currentUserDisplayName,
                email = currentUserEmail,
                defaultTrack = initialTrack
            )
            var syncError: Throwable? = profileResult.exceptionOrNull()

            if (guestSnapshot != null) {
                var allUploadsSucceeded = profileResult.isSuccess
                guestSnapshot.selectedExamTrack?.let { guestTrack ->
                    val trackRes = cloudRepo.updateSelectedExamTrack(guestTrack)
                    if (trackRes.isFailure) {
                        allUploadsSucceeded = false
                        syncError = syncError ?: trackRes.exceptionOrNull()
                    }
                }
                for (attempt in guestSnapshot.attempts) {
                    val res = cloudRepo.saveAttempt(
                        vignetteId = attempt.vignetteId,
                        subjectTrackId = attempt.subjectTrackId,
                        selectedOption = attempt.selectedOption,
                        isCorrect = attempt.isCorrect
                    )
                    if (res.isFailure) {
                        allUploadsSucceeded = false
                        syncError = syncError ?: res.exceptionOrNull()
                    }
                }
                for (note in guestSnapshot.notesToSync) {
                    val res = cloudRepo.saveNote(note)
                    if (res.isFailure) {
                        allUploadsSucceeded = false
                        syncError = syncError ?: res.exceptionOrNull()
                    }
                }
                for (vignette in guestSnapshot.customVignettes) {
                    val res = cloudRepo.saveCustomVignette(vignette)
                    if (res.isFailure) {
                        allUploadsSucceeded = false
                        syncError = syncError ?: res.exceptionOrNull()
                    }
                }
                for (card in guestSnapshot.ankiCardsToSync) {
                    val res = cloudRepo.saveAnkiCard(card)
                    if (res.isFailure) {
                        allUploadsSucceeded = false
                        syncError = syncError ?: res.exceptionOrNull()
                    }
                }
                for (msg in guestSnapshot.tutorMessages) {
                    val res = cloudRepo.saveTutorMessage(msg)
                    if (res.isFailure) {
                        allUploadsSucceeded = false
                        syncError = syncError ?: res.exceptionOrNull()
                    }
                }
                if (allUploadsSucceeded) {
                    repository.markUserSynced(uid)
                }
            }

            _cloudSyncState.value = if (syncError == null) {
                CloudSyncState.Synced(
                    displayName = currentUserDisplayName.ifBlank { "Med Mastery Learner" },
                    email = currentUserEmail
                )
            } else {
                CloudSyncState.Error(
                    syncError.localizedMessage ?: "Failed to sync profile with Firestore."
                )
            }

            startCloudObservers(uid, cloudRepo)
        }
    }

    private fun startCloudObservers(uid: String, cloudRepo: FirestoreRepository) {
        collectSafely(
            flow = cloudRepo.observeUserProfile(uid),
            label = "profile"
        ) { profile ->
            if (profile != null) {
                ExamTrack.entries.firstOrNull { it.name == profile.selectedExamTrack }?.let {
                    _selectedExamTrack.value = it
                }
                _cloudSyncState.value = CloudSyncState.Synced(
                    displayName = profile.displayName.ifBlank { currentUserDisplayName.ifBlank { "Med Mastery Learner" } },
                    email = profile.email.ifBlank { currentUserEmail }
                )
            }
        }

        collectSafely(
            flow = cloudRepo.observeAttempts(uid),
            label = "attempts"
        ) { remoteAttempts ->
            repository.applyCloudAttempts(remoteAttempts.map { it.toEntity() })
        }

        collectSafely(
            flow = cloudRepo.observeNotes(uid),
            label = "notes"
        ) { remoteNotes ->
            repository.applyCloudNotes(remoteNotes.map { it.toEntity() })
        }

        collectSafely(
            flow = cloudRepo.observeCustomVignettes(uid),
            label = "vignettes"
        ) { remoteVignettes ->
            repository.applyCloudVignettes(remoteVignettes.map { it.toEntity() })
        }

        collectSafely(
            flow = cloudRepo.observeAnkiCards(uid),
            label = "anki_cards"
        ) { remoteCards ->
            repository.applyCloudAnkiCards(remoteCards.map { it.toEntity() })
        }

        collectSafely(
            flow = cloudRepo.observeTutorMessages(uid),
            label = "tutor_messages"
        ) { remoteMessages ->
            if (remoteMessages.isNotEmpty()) {
                repository.replaceTutorMessagesFromCloud(remoteMessages.map { it.toEntity() })
            }
        }
    }

    private fun <T> collectSafely(
        flow: Flow<T>,
        label: String,
        onEach: suspend (T) -> Unit
    ) {
        viewModelScope.launch {
            flow
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing $label stream", rootError)
                    _cloudSyncState.value = CloudSyncState.Error(
                        rootError.localizedMessage ?: "Cloud sync error ($label)"
                    )
                }
                .collect { item ->
                    onEach(item)
                }
        }
    }

    private fun handleWriteResult(result: Result<Unit>) {
        if (isGuestMode) return
        result.onFailure { error ->
            _cloudSyncState.value = CloudSyncState.Error(
                error.localizedMessage ?: "Cloud save failed; kept locally."
            )
        }.onSuccess {
            if (_cloudSyncState.value is CloudSyncState.Error) {
                _cloudSyncState.value = CloudSyncState.Synced(
                    displayName = currentUserDisplayName.ifBlank { "Med Mastery Learner" },
                    email = currentUserEmail
                )
            }
        }
    }

    fun selectExamTrack(track: ExamTrack) {
        _selectedExamTrack.value = track
        if (isGuestMode) {
            repository.saveGuestExamTrack(track)
            return
        }
        val cloudRepo = firestoreRepository ?: return
        viewModelScope.launch {
            handleWriteResult(cloudRepo.updateSelectedExamTrack(track))
        }
    }

    fun selectSubjectFilter(subject: SubjectTrack?) {
        _selectedSubjectFilter.value = subject
    }

    fun toggleBookmark(note: NotebookNoteEntity) {
        val nextBookmarked = !note.isBookmarked
        viewModelScope.launch {
            repository.toggleBookmark(note.id, nextBookmarked)
            firestoreRepository?.let { cloudRepo ->
                handleWriteResult(cloudRepo.saveNote(note.copy(isBookmarked = nextBookmarked)))
            }
        }
    }

    fun recordVignetteAttempt(vignette: VignetteEntity, selectedOption: String) {
        val isCorrect = selectedOption.equals(vignette.correctOption, ignoreCase = true)
        viewModelScope.launch {
            repository.recordAttempt(
                vignetteId = vignette.id,
                subjectTrackId = vignette.subjectTrackId,
                selectedOption = selectedOption,
                isCorrect = isCorrect
            )
            firestoreRepository?.let { cloudRepo ->
                handleWriteResult(
                    cloudRepo.saveAttempt(
                        vignetteId = vignette.id,
                        subjectTrackId = vignette.subjectTrackId,
                        selectedOption = selectedOption,
                        isCorrect = isCorrect
                    )
                )
            }
        }
    }

    fun toggleAnkiMastered(card: AnkiCardEntity) {
        val nextMastered = !card.isMastered
        viewModelScope.launch {
            repository.toggleAnkiMastered(card.id, nextMastered)
            firestoreRepository?.let { cloudRepo ->
                handleWriteResult(cloudRepo.saveAnkiCard(card.copy(isMastered = nextMastered)))
            }
        }
    }

    fun deleteAnkiCard(cardId: String) {
        viewModelScope.launch {
            val existing = repository.getAnkiCardById(cardId)
            repository.deleteAnkiCard(cardId)
            if (existing != null) {
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.deleteAnkiCard(cardId))
                }
            }
        }
    }

    fun clearGeneratorBanner() {
        _generatorState.value = AiTaskState.Idle
    }

    fun clearTranscriptBanner() {
        _transcriptState.value = AiTaskState.Idle
    }

    fun clearAnkiBanner() {
        _ankiGenState.value = AiTaskState.Idle
    }

    fun sendTutorPrompt(
        prompt: String,
        subjectTrack: SubjectTrack,
        useSearchGrounding: Boolean,
        useHighThinking: Boolean
    ) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return

        viewModelScope.launch {
            val modeLabel = when {
                useHighThinking -> "High Thinking (Gemini 4 Carbon)"
                useSearchGrounding -> "Search Grounded (Gemini 4 Hydrogen)"
                else -> "Socratic Mentor (Gemini 4 Hydrogen)"
            }
            _tutorState.value = AiTaskState.Loading(modeLabel)
            val currentHistory = tutorMessages.value
            val userMsg = TutorMessageEntity(
                role = "user",
                content = trimmed,
                modeLabel = modeLabel
            )
            repository.saveTutorMessage(userMsg)
            firestoreRepository?.let { cloudRepo ->
                handleWriteResult(cloudRepo.saveTutorMessage(userMsg))
            }

            try {
                val reply = aiService.sendSocraticTutorMessage(
                    historyMessages = currentHistory,
                    userMessage = trimmed,
                    subjectTrack = subjectTrack,
                    examTrack = _selectedExamTrack.value,
                    useSearchGrounding = useSearchGrounding,
                    useHighThinking = useHighThinking,
                    onStreamingUpdate = { partial ->
                        _tutorState.value = AiTaskState.Streaming(partial, modeLabel)
                    }
                )
                val modelMsg = TutorMessageEntity(
                    role = "model",
                    content = reply.text,
                    modeLabel = reply.modeLabel,
                    groundingSources = reply.groundingSources.joinToString("\n")
                )
                repository.saveTutorMessage(modelMsg)
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.saveTutorMessage(modelMsg))
                }
                _tutorState.value = AiTaskState.Idle
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Tutor request timed out", e)
                _tutorState.value = AiTaskState.Error("Tutor timed out after fallback. Check connectivity and try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tutor generation failed", e)
                _tutorState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to reach Gemini AI Tutor.")
            }
        }
    }

    fun clearTutorChat() {
        viewModelScope.launch {
            repository.clearTutorHistory()
            firestoreRepository?.let { cloudRepo ->
                handleWriteResult(cloudRepo.clearTutorHistory())
            }
            _tutorState.value = AiTaskState.Idle
        }
    }

    fun cleanAndSaveTranscript(
        rawTranscript: String,
        notebookId: String,
        examFocus: String
    ) {
        val trimmed = rawTranscript.trim()
        if (trimmed.length < 20) {
            _transcriptState.value = AiTaskState.Error("Paste at least a short lecture transcript snippet to clean and structure.")
            return
        }
        val spec = SeedNotebookData.notebookSpecs.find { it.id == notebookId }
        val subjectTrack = spec?.subjectTrack ?: SubjectTrack.INTERNAL_MEDICINE

        viewModelScope.launch {
            _transcriptState.value = AiTaskState.Loading("Cleaning ASR errors & auditing guidelines...")
            try {
                val result = aiService.cleanAndAuditTranscript(
                    rawTranscript = trimmed,
                    notebookId = notebookId,
                    subjectTrack = subjectTrack,
                    examFocus = examFocus.ifBlank { _selectedExamTrack.value.label }
                )
                repository.saveNote(result.note)
                repository.saveAnkiCards(result.generatedAnkiCards)
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.saveNote(result.note))
                    result.generatedAnkiCards.forEach { card ->
                        handleWriteResult(cloudRepo.saveAnkiCard(card))
                    }
                }
                _transcriptState.value = AiTaskState.Success(
                    "Cleaned note saved to ${spec?.title ?: notebookId} + 2 Cloze Anki cards added."
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Transcript cleaning timed out", e)
                _transcriptState.value = AiTaskState.Error("Transcript cleaning timed out. Try a smaller chunk.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Transcript cleaning failed", e)
                _transcriptState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to clean transcript.")
            }
        }
    }

    fun generateVignette(
        topicPrompt: String,
        subjectTrack: SubjectTrack,
        useHighThinking: Boolean
    ) {
        val trimmed = topicPrompt.trim().ifBlank { subjectTrack.primaryGuideline }
        viewModelScope.launch {
            val label = if (useHighThinking) {
                "Deep Reasoning (Gemini 4 Carbon HIGH)..."
            } else {
                "Synthesizing 5-Phase OnCourse Vignette..."
            }
            _generatorState.value = AiTaskState.Loading(label)
            try {
                val vignette = aiService.generateThirdOrderVignette(
                    topicPrompt = trimmed,
                    subjectTrack = subjectTrack,
                    examTrack = _selectedExamTrack.value,
                    useHighThinking = useHighThinking
                )
                repository.saveVignette(vignette)
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.saveCustomVignette(vignette))
                }
                _generatorState.value = AiTaskState.Success("Generated 3rd-order vignette: ${vignette.title}")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Vignette generation timed out", e)
                _generatorState.value = AiTaskState.Error("Vignette generation timed out. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Vignette generation failed", e)
                _generatorState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to generate vignette.")
            }
        }
    }

    fun generateFastAnkiPair(topic: String, subjectTrack: SubjectTrack) {
        val trimmed = topic.trim()
        if (trimmed.isEmpty()) {
            _ankiGenState.value = AiTaskState.Error("Enter a clinical topic or pearl to generate Two-Track cards.")
            return
        }
        viewModelScope.launch {
            _ankiGenState.value = AiTaskState.Loading("Fast generation (Gemini 3.1 Flash-Lite)...")
            try {
                val cards = aiService.generateLowLatencyAnkiPair(trimmed, subjectTrack)
                repository.saveAnkiCards(cards)
                firestoreRepository?.let { cloudRepo ->
                    cards.forEach { card ->
                        handleWriteResult(cloudRepo.saveAnkiCard(card))
                    }
                }
                _ankiGenState.value = AiTaskState.Success("Added 1 Cloze TSV + 1 Basic HTML Vignette card.")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Anki generation timed out", e)
                _ankiGenState.value = AiTaskState.Error("Anki generation timed out. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Anki generation failed", e)
                _ankiGenState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to generate Anki cards.")
            }
        }
    }
}
