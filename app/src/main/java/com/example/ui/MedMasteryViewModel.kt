package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.MedAiService
import com.example.data.local.AnkiCardEntity
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.SeedNotebookData
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.ExamTrack
import com.example.data.model.SubjectTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

class MedMasteryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: MedRepository by lazy {
        MedRepository(MedMasteryDatabase.getInstance(application), application.applicationContext)
    }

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
        viewModelScope.launch {
            repository.ensureSeeded()
        }
    }

    fun selectExamTrack(track: ExamTrack) {
        _selectedExamTrack.value = track
    }

    fun selectSubjectFilter(subject: SubjectTrack?) {
        _selectedSubjectFilter.value = subject
    }

    fun toggleBookmark(note: NotebookNoteEntity) {
        viewModelScope.launch {
            repository.toggleBookmark(note.id, !note.isBookmarked)
        }
    }

    fun recordVignetteAttempt(vignette: VignetteEntity, selectedOption: String) {
        viewModelScope.launch {
            repository.recordAttempt(
                vignetteId = vignette.id,
                subjectTrackId = vignette.subjectTrackId,
                selectedOption = selectedOption,
                isCorrect = selectedOption.equals(vignette.correctOption, ignoreCase = true)
            )
        }
    }

    fun toggleAnkiMastered(card: AnkiCardEntity) {
        viewModelScope.launch {
            repository.toggleAnkiMastered(card.id, !card.isMastered)
        }
    }

    fun deleteAnkiCard(cardId: String) {
        viewModelScope.launch {
            repository.deleteAnkiCard(cardId)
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
            repository.saveTutorMessage(
                TutorMessageEntity(
                    role = "user",
                    content = trimmed,
                    modeLabel = modeLabel
                )
            )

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
                repository.saveTutorMessage(
                    TutorMessageEntity(
                        role = "model",
                        content = reply.text,
                        modeLabel = reply.modeLabel,
                        groundingSources = reply.groundingSources.joinToString("\n")
                    )
                )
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
