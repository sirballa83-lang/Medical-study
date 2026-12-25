package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.MedAiService
import com.example.data.local.ANKI_DECK_READ_ERROR_MESSAGE
import com.example.data.local.ANKI_DECK_TOO_LARGE_MESSAGE
import com.example.data.local.ANKI_IMPORT_CANCELLED_MESSAGE
import com.example.data.local.ANKI_IMPORT_INCOMPLETE_MESSAGE
import com.example.data.local.AndroidPdfDocumentSession
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImportStage
import com.example.data.local.AnkiDeckImportSummary
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.AnkiDeckImporter
import com.example.data.local.AnkiDeckMediaStore
import com.example.data.local.AnkiDeckParseOutcome
import com.example.data.local.AnkiImportedDeckRecord
import com.example.data.local.IncompleteAnkiImportCheckpoint
import com.example.data.local.formatSavingAnkiCardsMessage
import com.example.data.local.AppSearchEngine
import com.example.data.local.AskQuotaStore
import com.example.data.local.BatchGeneratorCoordinator
import com.example.data.local.DocumentBookmarkEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.DocumentSummaryEntity
import com.example.data.local.ImportedKnowledgeRemovalRecord
import com.example.data.local.KnowledgeImportResultSummary
import com.example.data.local.KnowledgeImportUiState
import com.example.data.local.KnowledgeJsonImporter
import com.example.data.local.KnowledgeJsonParseOutcome
import com.example.data.local.LibraryAskCoordinator
import com.example.data.local.LibraryAskUiState
import com.example.data.local.LibraryImportOutcome
import com.example.data.local.LibrarySummaryCoordinator
import com.example.data.local.LibrarySummaryUiState
import com.example.data.local.LibraryUriInspection
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.PdfDocumentSession
import com.example.data.local.PdfPageImageStore
import com.example.data.local.PdfPageSplitter
import com.example.data.local.PdfSplitOutcome
import com.example.data.local.PdfSplitStage
import com.example.data.local.PdfSplitUiState
import com.example.data.local.RemoveImportedKnowledgeCoordinator
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SaveTutorCaseToQBankResult
import com.example.data.local.SeedNotebookData
import com.example.data.local.SendToAiCoordinator
import com.example.data.local.SendToAiDispatchResult
import com.example.data.local.SendToAiUiState
import com.example.data.local.SourceLibraryRetriever
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.SummaryQuotaStore
import com.example.data.local.TopicTreeLoader
import android.provider.OpenableColumns
import com.example.data.local.TutorCaseEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.local.TutorStudioCoordinator
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCitationAuditEntity
import com.example.data.local.VignetteEntity
import com.example.data.local.VignetteLeafEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.TestBlockTimerState
import com.example.data.model.BatchGenerationState
import com.example.data.model.TopicLeaf
import com.example.data.model.APP_SEARCH_GROUP_PAGE_SIZE
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AppSearchGroup
import com.example.data.model.AppSearchTarget
import com.example.data.model.AppSearchUiState
import com.example.data.model.BlockMode
import com.example.data.model.ExamTrack
import com.example.data.model.LabUnitSystem
import com.example.data.model.IncompleteLibraryImportCheckpoint
import com.example.data.model.LibraryImportState
import com.example.data.model.LibrarySearchResult
import com.example.data.model.PdfConversionQuality
import com.example.data.model.PdfImportStorageMode
import com.example.data.model.PendingLargeLibraryImport
import com.example.data.model.PendingPdfImportOptions
import com.example.data.model.PlannerExamTarget
import com.example.data.model.QBankSourceFilter
import com.example.data.model.QuestionBatchImportReport
import com.example.data.model.SUBJECT_OTHER_ID
import com.example.data.model.SearchIndexRebuildState
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.SendToAiTemplate
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectDailyGoal
import com.example.data.model.SubjectTrack
import com.example.data.model.SummaryLength
import com.example.data.model.TestBlockResults
import com.example.data.model.TestSessionEngine
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.ErrorType
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.TEST_BLOCK_SPOILER_BLOCK_MESSAGE
import com.example.data.model.TimerOption
import com.example.data.model.TutorAntiSpoilerGuard
import com.example.data.local.SrsItemType
import com.example.data.local.SrsStateV6Entity
import com.example.data.local.toSrsMemoryState
import com.example.data.local.toSrsStateV6Entity
import com.example.data.remote.FirestoreRepository
import com.example.data.remote.ImportedKnowledgeCloudCleaner
import com.example.notifications.StudyReminderScheduler
import com.example.srs.CurrentReviewScheduler
import com.example.srs.FsrsV6Scheduler
import com.example.srs.ReviewGrade
import com.example.srs.ReviewScheduler
import com.example.srs.ReviewSchedulerMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.ui.state.AnkiStudioUiData
import com.example.ui.state.QBankSummaryStats
import com.example.ui.state.buildAnkiStudioUiData
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private val studyPrefsStore: StudyPreferencesStore,
    private val appContext: Context,
    private val firestoreRepository: FirestoreRepository?,
    private val currentUserId: String?,
    private val currentUserDisplayName: String,
    private val currentUserEmail: String,
    private val importedKnowledgeCloudCleaner: ImportedKnowledgeCloudCleaner? = firestoreRepository,
    private val autoResumeIncompleteImportOnLaunch: Boolean = true,
    private val pdfConversionSessionFactory: (Context, String) -> Result<PdfDocumentSession> =
        AndroidPdfDocumentSession::openFromLibrary
) : ViewModel() {

    private val isGuestMode: Boolean
        get() = currentUserId.isNullOrBlank() || firestoreRepository == null

    private val aiService by lazy { MedAiService() }

    val plannerState: StateFlow<StudyPlannerState> = studyPrefsStore.plannerState
    val readResourceIds: StateFlow<Set<String>> = studyPrefsStore.readResourceIds
    val notebookLmLinks: StateFlow<Map<String, String>> = studyPrefsStore.notebookLmLinks
    val verifiedItemKeys: StateFlow<Set<String>> = studyPrefsStore.verifiedItemKeys
    val importedDeckRecords: StateFlow<Map<String, AnkiImportedDeckRecord>> = studyPrefsStore.importedDeckRecords

    val notes: StateFlow<List<NotebookNoteEntity>> = repository.allNotes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vignettes: StateFlow<List<VignetteEntity>> = repository.allVignettes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val attempts: StateFlow<List<VignetteAttemptEntity>> = repository.allAttempts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val attemptsByVignetteId: StateFlow<Map<String, VignetteAttemptEntity>> = attempts
        .map { list -> list.associateBy { it.vignetteId } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val ankiCards: StateFlow<List<AnkiCardEntity>> = repository.allAnkiCards
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val ankiUiData: StateFlow<AnkiStudioUiData> = combine(ankiCards, importedDeckRecords) { cards, records ->
        buildAnkiStudioUiData(cards, records)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AnkiStudioUiData())

    val tutorMessages: StateFlow<List<TutorMessageEntity>> = repository.tutorMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val wrongAnswerLogs: StateFlow<List<WrongAnswerLogEntity>> = repository.wrongAnswerLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val wrongLogsByVignetteId: StateFlow<Map<String, WrongAnswerLogEntity>> = wrongAnswerLogs
        .map { list -> list.associateBy { it.vignetteId } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val resumableTestBlock: StateFlow<ActiveTestBlockState?> = repository.unfinishedTestBlock
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val libraryDocuments: StateFlow<List<DocumentEntity>> = repository.allDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documentBookmarks: StateFlow<List<DocumentBookmarkEntity>> = repository.allDocumentBookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val documentSummaries: StateFlow<List<DocumentSummaryEntity>> = repository.allDocumentSummaries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val caseDetails: StateFlow<List<VignetteCaseDetailEntity>> = repository.allCaseDetails
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val caseDetailsById: StateFlow<Map<String, VignetteCaseDetailEntity>> = caseDetails
        .map { list -> list.associateBy { it.vignetteId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val citationAudits: StateFlow<List<VignetteCitationAuditEntity>> = repository.allCitationAudits
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val citationAuditsById: StateFlow<Map<String, VignetteCitationAuditEntity>> = citationAudits
        .map { list -> list.associateBy { it.vignetteId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val qbankMcqSkippedCount: StateFlow<Int> = studyPrefsStore.qbankMcqSkippedCount

    val vignetteLeaves: StateFlow<List<VignetteLeafEntity>> = repository.allVignetteLeaves
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _topicLeaves = MutableStateFlow<List<TopicLeaf>>(emptyList())
    val topicLeaves: StateFlow<List<TopicLeaf>> = _topicLeaves.asStateFlow()

    private val currentReviewScheduler: ReviewScheduler = CurrentReviewScheduler()
    private val fsrsV6ReviewScheduler: ReviewScheduler = FsrsV6Scheduler()

    val reviewSchedulerMode: StateFlow<ReviewSchedulerMode> = studyPrefsStore.reviewSchedulerMode

    val labUnitSystem: StateFlow<LabUnitSystem> = studyPrefsStore.labUnitSystem

    val openInBrowserOnFailure: StateFlow<Boolean> = studyPrefsStore.openInBrowserOnFailure

    val activeReviewScheduler: StateFlow<ReviewScheduler> = reviewSchedulerMode
        .map { mode ->
            if (mode == ReviewSchedulerMode.FSRS_V6) fsrsV6ReviewScheduler else currentReviewScheduler
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, currentReviewScheduler)

    val srsStatesV6: StateFlow<List<SrsStateV6Entity>> = repository.allSrsStatesV6
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val ankiSrsStatesByCardId: StateFlow<Map<String, SrsStateV6Entity>> = srsStatesV6
        .map { list ->
            list.filter { it.itemType == SrsItemType.ANKI_CARD }.associateBy { it.itemId }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val wrongAnswerSrsStatesByVignetteId: StateFlow<Map<String, SrsStateV6Entity>> = srsStatesV6
        .map { list ->
            list.filter { it.itemType == SrsItemType.WRONG_ANSWER }.associateBy { it.itemId }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val summaryQuotaStore by lazy { SummaryQuotaStore(appContext) }

    private val summaryCoordinator by lazy {
        LibrarySummaryCoordinator(
            repository = repository,
            quotaStore = summaryQuotaStore,
            serviceHandlesTransientFallback = true
        ) { pagesText, chunk, length, instructionPrompt ->
            aiService.summarizeLibraryPages(
                pagesText = pagesText,
                startPage = chunk.startPage,
                endPage = chunk.endPage,
                lengthOutputHint = length.outputHint,
                instructionPrompt = instructionPrompt
            )
        }
    }

    val librarySummaryState: StateFlow<LibrarySummaryUiState>
        get() = summaryCoordinator.uiState

    private val askQuotaStore by lazy { AskQuotaStore(appContext) }

    private val askCoordinator by lazy {
        LibraryAskCoordinator(
            repository = repository,
            quotaStore = askQuotaStore,
            serviceHandlesTransientFallback = true
        ) { pagesText, startPage, endPage, question, history, instructionPrompt ->
            aiService.askAboutLibraryPages(
                pagesText = pagesText,
                startPage = startPage,
                endPage = endPage,
                question = question,
                conversationHistory = history,
                instructionPrompt = instructionPrompt
            )
        }
    }

    val libraryAskState: StateFlow<LibraryAskUiState>
        get() = askCoordinator.uiState

    private val tutorStudioCoordinator by lazy {
        TutorStudioCoordinator(
            quotaStore = askQuotaStore,
            generateDrillCaseCall = { topic, subject, exam ->
                aiService.generateSocraticDrillCase(topic, subject, exam)
            },
            analyzeCaseCall = { caseText, subject, exam ->
                aiService.analyzeClinicalCase(caseText, subject, exam)
            },
            onLogWrongAnswer = { log ->
                repository.upsertWrongAnswerLog(log)
                if (firestoreRepository != null) {
                    syncPhase2PayloadIfSignedIn()
                }
            },
            onSaveTutorCase = { tutorCase ->
                repository.saveTutorCase(tutorCase)
            },
            activeBlockProvider = { _activeBlockState.value },
            vignettesByIdProvider = { vignettes.value.associateBy { it.id } },
            sourceLibraryRetriever = SourceLibraryRetriever.fromDatabase(
                MedMasteryDatabase.getInstance(appContext)
            ),
            generateDrillCaseWithLibraryCall = { topic, subject, exam, libraryContext ->
                aiService.generateSocraticDrillCase(
                    topic = topic,
                    subjectTrack = subject,
                    examTrack = exam,
                    libraryContext = libraryContext
                )
            },
            analyzeCaseWithLibraryCall = { caseText, subject, exam, libraryContext ->
                aiService.analyzeClinicalCase(
                    caseText = caseText,
                    subjectTrack = subject,
                    examTrack = exam,
                    libraryContext = libraryContext
                )
            }
        )
    }

    val tutorDrillState: StateFlow<SocraticDrillUiState>
        get() = tutorStudioCoordinator.drillState

    val tutorCaseAnalysisState: StateFlow<CaseAnalysisUiState>
        get() = tutorStudioCoordinator.caseAnalysisState

    val tutorDrillRemainingToday: StateFlow<Int>
        get() = tutorStudioCoordinator.drillRemainingToday

    val tutorCaseRemainingToday: StateFlow<Int>
        get() = tutorStudioCoordinator.caseRemainingToday

    val tutorCases: StateFlow<List<TutorCaseEntity>> = repository.allTutorCases
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _tutorCasesSearchQuery = MutableStateFlow("")
    val tutorCasesSearchQuery: StateFlow<String> = _tutorCasesSearchQuery.asStateFlow()

    val filteredTutorCases: StateFlow<List<TutorCaseEntity>> = combine(
        tutorCases,
        _tutorCasesSearchQuery
    ) { cases, query ->
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) {
            cases
        } else {
            cases.filter { item ->
                item.topic.lowercase().contains(clean) ||
                    item.stemOrCase.lowercase().contains(clean) ||
                    item.mode.lowercase().contains(clean) ||
                    item.fullResponseJson.lowercase().contains(clean)
            }
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _tutorCaseSaveErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val tutorCaseSaveErrors: StateFlow<Map<String, String>> = _tutorCaseSaveErrors.asStateFlow()

    private val _savingTutorCaseIds = MutableStateFlow<Set<String>>(emptySet())
    val savingTutorCaseIds: StateFlow<Set<String>> = _savingTutorCaseIds.asStateFlow()

    private val sendToAiCoordinator = SendToAiCoordinator()
    val sendToAiState: StateFlow<SendToAiUiState>
        get() = sendToAiCoordinator.uiState

    private val _libraryImportState = MutableStateFlow<LibraryImportState>(LibraryImportState.Idle)
    val libraryImportState: StateFlow<LibraryImportState> = _libraryImportState.asStateFlow()

    private val _pendingPdfImportOptions = MutableStateFlow<PendingPdfImportOptions?>(null)
    val pendingPdfImportOptions: StateFlow<PendingPdfImportOptions?> =
        _pendingPdfImportOptions.asStateFlow()

    private val _pendingLargeLibraryImport = MutableStateFlow<PendingLargeLibraryImport?>(null)
    val pendingLargeLibraryImport: StateFlow<PendingLargeLibraryImport?> =
        _pendingLargeLibraryImport.asStateFlow()

    private val _libraryDiskRevision = MutableStateFlow(0)
    val libraryDiskRevision: StateFlow<Int> = _libraryDiskRevision.asStateFlow()

    private var libraryImportJob: Job? = null

    private val _pdfSplitState = MutableStateFlow<PdfSplitUiState>(PdfSplitUiState.Idle)
    val pdfSplitState: StateFlow<PdfSplitUiState> = _pdfSplitState.asStateFlow()

    private var pdfSplitJob: Job? = null

    private val _knowledgeImportState = MutableStateFlow<KnowledgeImportUiState>(KnowledgeImportUiState.Idle)
    val knowledgeImportState: StateFlow<KnowledgeImportUiState> = _knowledgeImportState.asStateFlow()

    private val _ankiDeckImportState = MutableStateFlow<AnkiDeckImportUiState>(AnkiDeckImportUiState.Idle)
    val ankiDeckImportState: StateFlow<AnkiDeckImportUiState> = _ankiDeckImportState.asStateFlow()

    private var ankiImportJob: Job? = null

    private val removeImportedKnowledgeCoordinator by lazy {
        RemoveImportedKnowledgeCoordinator(
            repository = repository,
            studyPrefsStore = studyPrefsStore,
            isSignedIn = { !currentUserId.isNullOrBlank() && importedKnowledgeCloudCleaner != null },
            cloudCleaner = importedKnowledgeCloudCleaner
        )
    }

    val removeImportedKnowledgeState: StateFlow<RemoveImportedKnowledgeDialogState>
        get() = removeImportedKnowledgeCoordinator.dialogState

    val lastImportedKnowledgeRemoval: StateFlow<ImportedKnowledgeRemovalRecord?>
        get() = removeImportedKnowledgeCoordinator.lastRemoval

    private val _librarySearchQuery = MutableStateFlow("")
    val librarySearchQuery: StateFlow<String> = _librarySearchQuery.asStateFlow()

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val librarySearchResults: StateFlow<List<LibrarySearchResult>> = combine(
        _librarySearchQuery
            .map { it.trim() }
            .debounce(300L)
            .distinctUntilChanged(),
        libraryDocuments
    ) { query, _ -> query }
        .mapLatest { query ->
            if (query.isEmpty()) emptyList() else repository.searchLibraryDocuments(query)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var latestActiveBlockState: ActiveTestBlockState? = null
    private val _activeBlockState = MutableStateFlow<ActiveTestBlockState?>(null)
    val activeBlockState: StateFlow<ActiveTestBlockState?> = _activeBlockState.asStateFlow()

    private val _activeBlockTimerState = MutableStateFlow(TestBlockTimerState())
    val activeBlockTimerState: StateFlow<TestBlockTimerState> = _activeBlockTimerState.asStateFlow()

    private fun syncActiveBlockTimerState(block: ActiveTestBlockState?) {
        _activeBlockTimerState.value = if (block == null) {
            TestBlockTimerState()
        } else {
            TestBlockTimerState.fromBlockState(block)
        }
    }

    private val _lastSubmittedResults = MutableStateFlow<TestBlockResults?>(null)
    val lastSubmittedResults: StateFlow<TestBlockResults?> = _lastSubmittedResults.asStateFlow()

    private val _blockLaunchMessage = MutableStateFlow<String?>(null)
    val blockLaunchMessage: StateFlow<String?> = _blockLaunchMessage.asStateFlow()

    private val _questionImportReport = MutableStateFlow<QuestionBatchImportReport?>(null)
    val questionImportReport: StateFlow<QuestionBatchImportReport?> = _questionImportReport.asStateFlow()

    private val _questionImportBusy = MutableStateFlow(false)
    val questionImportBusy: StateFlow<Boolean> = _questionImportBusy.asStateFlow()

    private var timerTickCounter = 0

    private val _cloudSyncState = MutableStateFlow<CloudSyncState>(
        if (isGuestMode) CloudSyncState.Guest else CloudSyncState.Syncing
    )
    val cloudSyncState: StateFlow<CloudSyncState> = _cloudSyncState.asStateFlow()

    private val _selectedExamTrack = MutableStateFlow(ExamTrack.USMLE_STEP_3)
    val selectedExamTrack: StateFlow<ExamTrack> = _selectedExamTrack.asStateFlow()

    private val _selectedSubjectFilter = MutableStateFlow<SubjectTrack?>(null)
    val selectedSubjectFilter: StateFlow<SubjectTrack?> = _selectedSubjectFilter.asStateFlow()

    private val _qbankSourceFilter = MutableStateFlow(QBankSourceFilter.ALL)
    val qbankSourceFilter: StateFlow<QBankSourceFilter> = _qbankSourceFilter.asStateFlow()

    private val _qbankSearchQuery = MutableStateFlow("")
    val qbankSearchQuery: StateFlow<String> = _qbankSearchQuery.asStateFlow()

    private val qbankFilterCriteria = combine(
        _selectedSubjectFilter,
        _qbankSourceFilter,
        _qbankSearchQuery
    ) { subject, source, query ->
        Triple(subject?.id, source, query.trim())
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val qbankPagedVignettes: Flow<PagingData<VignetteEntity>> = qbankFilterCriteria
        .flatMapLatest { (subjectId, source, query) ->
            repository.pagedVignettes(
                subjectId = subjectId,
                sourceFilter = source,
                searchQuery = query
            )
        }
        .cachedIn(viewModelScope)

    @OptIn(ExperimentalCoroutinesApi::class)
    val qbankSummaryStats: StateFlow<QBankSummaryStats> = combine(
        repository.observeTotalVignetteCount(),
        repository.observeSubjectVignetteCounts(),
        repository.observeSourceVignetteCounts(),
        qbankFilterCriteria.flatMapLatest { (subjectId, source, query) ->
            repository.observeFilteredVignetteCount(subjectId, source, query)
        },
        qbankFilterCriteria.flatMapLatest { (subjectId, source, query) ->
            repository.observeFilteredAttemptedCount(subjectId, source, query)
        }
    ) { totalCount, subjectCounts, sourceCounts, filteredCount, filteredAttemptedCount ->
        QBankSummaryStats(
            totalCount = totalCount,
            subjectCounts = subjectCounts,
            sourceCounts = sourceCounts,
            filteredCount = filteredCount,
            filteredAttemptedCount = filteredAttemptedCount
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QBankSummaryStats())

    private val _tutorState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val tutorState: StateFlow<AiTaskState> = _tutorState.asStateFlow()

    private val _generatorState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val generatorState: StateFlow<AiTaskState> = _generatorState.asStateFlow()

    private val _batchGenerationState = MutableStateFlow<BatchGenerationState>(BatchGenerationState.Idle)
    val batchGenerationState: StateFlow<BatchGenerationState> = _batchGenerationState.asStateFlow()

    private val _batchRemainingToday = MutableStateFlow(0)
    val batchRemainingToday: StateFlow<Int> = _batchRemainingToday.asStateFlow()

    private var batchGenerationJob: Job? = null

    private val batchGeneratorCoordinator by lazy {
        BatchGeneratorCoordinator(
            quotaStore = askQuotaStore,
            getAllLeafRows = repository::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repository::getVignetteSummariesForLeaf,
            saveBatchVignette = repository::saveBatchVignette,
            onCloudSave = { vignette ->
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.saveCustomVignette(vignette))
                }
            },
            generateItemJson = { slot, existingTitles ->
                aiService.generateBatchItem(
                    leafId = slot.leaf.leafId,
                    leafName = slot.leaf.name,
                    specialtyTrackId = slot.leaf.specialtyTrack,
                    examFamilies = slot.leaf.examFamilies,
                    difficultyTier = slot.difficultyTier,
                    trapClass = slot.trapClass,
                    acuity = slot.acuity,
                    existingTitles = existingTitles,
                    angle = slot.angle
                )
            },
            generateItemWithProvenance = { slot, existingTitles ->
                aiService.generateBatchItemWithProvenance(
                    leafId = slot.leaf.leafId,
                    leafName = slot.leaf.name,
                    specialtyTrackId = slot.leaf.specialtyTrack,
                    examFamilies = slot.leaf.examFamilies,
                    difficultyTier = slot.difficultyTier,
                    trapClass = slot.trapClass,
                    acuity = slot.acuity,
                    existingTitles = existingTitles,
                    angle = slot.angle
                )
            },
            saveBatchVignetteWithMetadata = repository::saveBatchVignetteWithMetadata
        )
    }

    private val _transcriptState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val transcriptState: StateFlow<AiTaskState> = _transcriptState.asStateFlow()

    private val _ankiGenState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val ankiGenState: StateFlow<AiTaskState> = _ankiGenState.asStateFlow()

    private val sessionPrepared = CompletableDeferred<Unit>()

    private val _appSearchState = MutableStateFlow(AppSearchUiState())
    val appSearchState: StateFlow<AppSearchUiState> = _appSearchState.asStateFlow()
    private var appSearchJob: Job? = null

    private val _searchIndexRebuildState =
        MutableStateFlow<SearchIndexRebuildState>(SearchIndexRebuildState.Idle)
    val searchIndexRebuildState: StateFlow<SearchIndexRebuildState> =
        _searchIndexRebuildState.asStateFlow()

    private val _pendingQBankTargetId = MutableStateFlow<String?>(null)
    val pendingQBankTargetId: StateFlow<String?> = _pendingQBankTargetId.asStateFlow()

    private val _pendingNotebookTarget = MutableStateFlow<Pair<String, String>?>(null)
    val pendingNotebookTarget: StateFlow<Pair<String, String>?> = _pendingNotebookTarget.asStateFlow()

    private val _pendingLibraryNoteTargetId = MutableStateFlow<String?>(null)
    val pendingLibraryNoteTargetId: StateFlow<String?> = _pendingLibraryNoteTargetId.asStateFlow()

    private val _pendingAnkiTarget = MutableStateFlow<AppSearchTarget.AnkiCard?>(null)
    val pendingAnkiTarget: StateFlow<AppSearchTarget.AnkiCard?> = _pendingAnkiTarget.asStateFlow()

    private val _pendingTutorTargetMessageId = MutableStateFlow<Long?>(null)
    val pendingTutorTargetMessageId: StateFlow<Long?> = _pendingTutorTargetMessageId.asStateFlow()

    private val _searchNavigationNotice = MutableStateFlow<String?>(null)
    val searchNavigationNotice: StateFlow<String?> = _searchNavigationNotice.asStateFlow()

    init {
        val currentPlanner = studyPrefsStore.plannerState.value
        if (currentPlanner.reminderEnabled) {
            val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            if (canPost) {
                StudyReminderScheduler.scheduleDailyReminder(
                    appContext,
                    currentPlanner.reminderHour,
                    currentPlanner.reminderMinute
                )
            }
        }
        if (isGuestMode) {
            initializeGuestMode()
        } else {
            initializeAuthenticatedUserAndSync(
                uid = currentUserId!!,
                cloudRepo = firestoreRepository!!
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            _topicLeaves.value = TopicTreeLoader.loadOnce(appContext)
            _batchRemainingToday.value = batchGeneratorCoordinator.getRemainingBatchesToday()
        }
        viewModelScope.launch {
            if (autoResumeIncompleteImportOnLaunch) {
                sessionPrepared.await()
            }
            checkIncompleteLibraryImportOnLaunch()
        }
        viewModelScope.launch {
            sessionPrepared.await()
            checkIncompleteAnkiImportOnLaunch()
        }
    }

    private fun initializeGuestMode() {
        _cloudSyncState.value = CloudSyncState.Guest
        viewModelScope.launch {
            try {
                repository.prepareForGuestMode()
                studyPrefsStore.reloadQBankMcqLoadMeta()
                repository.getSavedGuestExamTrackOrNull()?.let { savedTrack ->
                    _selectedExamTrack.value = savedTrack
                }
            } finally {
                sessionPrepared.complete(Unit)
            }
        }
    }

    private fun initializeAuthenticatedUserAndSync(
        uid: String,
        cloudRepo: FirestoreRepository
    ) {
        viewModelScope.launch {
            val isTransitionFromGuest = try {
                repository.prepareForAuthenticatedUser(uid)
            } finally {
                studyPrefsStore.reloadQBankMcqLoadMeta()
                sessionPrepared.complete(Unit)
            }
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
                    if (!attempt.isUnanswered && attempt.selectedOption in listOf("A", "B", "C", "D", "E")) {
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
                }
                repository.buildPhase2SyncNote()?.let { phase2Note ->
                    val res = cloudRepo.saveNote(phase2Note)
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

    fun setQBankSourceFilter(source: QBankSourceFilter) {
        _qbankSourceFilter.value = source
    }

    fun setQBankSearchQuery(query: String) {
        _qbankSearchQuery.value = query
    }

    fun resetQBankFilters() {
        _selectedSubjectFilter.value = null
        _qbankSourceFilter.value = QBankSourceFilter.ALL
        _qbankSearchQuery.value = ""
    }

    fun selectPlannerExamTarget(target: PlannerExamTarget) {
        studyPrefsStore.setExamTarget(target)
    }

    fun updatePlannerExamDate(millis: Long) {
        studyPrefsStore.setExamDateMillis(millis)
    }

    fun updateSubjectDailyGoal(calendarDay: Int, subjectTrackId: String, goal: SubjectDailyGoal) {
        studyPrefsStore.updateSubjectDailyGoal(calendarDay, subjectTrackId, goal)
    }

    fun updateReminderSettings(enabled: Boolean, hour: Int, minute: Int) {
        studyPrefsStore.setReminderSettings(enabled, hour, minute)
        if (enabled) {
            StudyReminderScheduler.scheduleDailyReminder(appContext, hour, minute)
        } else {
            StudyReminderScheduler.cancelDailyReminder(appContext)
        }
    }

    fun toggleResourceRead(resourceId: String, isRead: Boolean) {
        studyPrefsStore.setResourceRead(resourceId, isRead)
    }

    fun updateNotebookLmLink(notebookId: String, url: String) {
        studyPrefsStore.setNotebookLmLink(notebookId, url)
    }

    fun toggleAiItemVerified(itemKey: String, verified: Boolean) {
        studyPrefsStore.setAiItemVerified(itemKey, verified)
    }

    fun toggleBookmark(note: NotebookNoteEntity) {
        val nextBookmarked = !note.isBookmarked
        viewModelScope.launch {
            repository.toggleBookmark(note.id, nextBookmarked)
            if (note.sourceDocumentId.isBlank()) {
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.saveNote(note.copy(isBookmarked = nextBookmarked)))
                }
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
            if (!isCorrect) {
                val existingLog = wrongAnswerLogs.value.firstOrNull { it.vignetteId == vignette.id }
                repository.upsertWrongAnswerLog(
                    WrongAnswerLogEntity(
                        vignetteId = vignette.id,
                        loggedAt = System.currentTimeMillis(),
                        subjectTrackId = vignette.subjectTrackId,
                        sourceTag = QBankSourceFilter.fromVignetteId(vignette.id).name,
                        userAnswer = selectedOption,
                        correctAnswer = vignette.correctOption,
                        errorType = existingLog?.errorType.orEmpty(),
                        note = existingLog?.note.orEmpty(),
                        timeSpentSeconds = existingLog?.timeSpentSeconds ?: 0
                    )
                )
            }
            firestoreRepository?.let { cloudRepo ->
                handleWriteResult(
                    cloudRepo.saveAttempt(
                        vignetteId = vignette.id,
                        subjectTrackId = vignette.subjectTrackId,
                        selectedOption = selectedOption,
                        isCorrect = isCorrect
                    )
                )
                if (!isCorrect) {
                    syncPhase2PayloadIfSignedIn()
                }
            }
        }
    }

    fun clearBlockLaunchMessage() {
        _blockLaunchMessage.value = null
    }

    fun startTestBlock(
        subjectFilter: SubjectTrack?,
        sourceFilter: QBankSourceFilter,
        questionCount: Int,
        mode: BlockMode,
        timerOption: TimerOption,
        specificQuestionIds: List<String>? = null
    ): Boolean {
        val created = TestSessionEngine.createBlock(
            allVignettes = vignettes.value,
            subjectFilter = subjectFilter,
            sourceFilter = sourceFilter,
            questionCount = questionCount,
            mode = mode,
            timerOption = timerOption,
            specificQuestionIds = specificQuestionIds,
            caseDetailsById = caseDetailsById.value,
            filterByVerificationStatus = false
        )
        if (created == null) {
            _blockLaunchMessage.value = "No matching questions found for this block configuration."
            return false
        }
        _blockLaunchMessage.value = null
        _lastSubmittedResults.value = null
        latestActiveBlockState = created
        _activeBlockState.value = created
        syncActiveBlockTimerState(created)
        timerTickCounter = 0
        viewModelScope.launch {
            repository.saveActiveTestBlock(created)
        }
        return true
    }

    fun resumeSavedBlock(saved: ActiveTestBlockState) {
        _lastSubmittedResults.value = null
        latestActiveBlockState = saved
        _activeBlockState.value = saved
        syncActiveBlockTimerState(saved)
        timerTickCounter = 0
    }

    fun pauseActiveBlockToSetup() {
        val current = latestActiveBlockState ?: _activeBlockState.value ?: return
        latestActiveBlockState = null
        _activeBlockState.value = null
        syncActiveBlockTimerState(null)
        if (!current.isSubmitted) {
            viewModelScope.launch {
                repository.saveActiveTestBlock(current)
            }
        }
    }

    fun discardSavedBlock(blockId: String) {
        if ((latestActiveBlockState ?: _activeBlockState.value)?.id == blockId) {
            latestActiveBlockState = null
            _activeBlockState.value = null
            syncActiveBlockTimerState(null)
        }
        viewModelScope.launch {
            repository.deleteTestBlock(blockId)
        }
    }

    fun selectOptionInBlock(vignette: VignetteEntity, originalOptionLetter: String) {
        val current = latestActiveBlockState ?: _activeBlockState.value ?: return
        val updated = TestSessionEngine.selectOption(current, vignette.id, originalOptionLetter)
        if (updated == current) return
        latestActiveBlockState = updated
        _activeBlockState.value = updated
        syncActiveBlockTimerState(updated)
        viewModelScope.launch {
            repository.saveActiveTestBlock(updated)
            if (updated.mode == BlockMode.PRACTICE || updated.mode == BlockMode.PROBE) {
                val timeSpent = updated.timeSpentSeconds[vignette.id] ?: 0
                val isCorrect = originalOptionLetter.equals(vignette.correctOption, ignoreCase = true)
                repository.recordAttempt(
                    vignetteId = vignette.id,
                    subjectTrackId = vignette.subjectTrackId,
                    selectedOption = originalOptionLetter,
                    isCorrect = isCorrect,
                    timeSpentSeconds = timeSpent,
                    isUnanswered = false
                )
                if (!isCorrect) {
                    val existing = wrongAnswerLogs.value.firstOrNull { it.vignetteId == vignette.id }
                    repository.upsertWrongAnswerLog(
                        WrongAnswerLogEntity(
                            vignetteId = vignette.id,
                            loggedAt = System.currentTimeMillis(),
                            subjectTrackId = vignette.subjectTrackId,
                            sourceTag = QBankSourceFilter.fromVignetteId(vignette.id).name,
                            userAnswer = originalOptionLetter,
                            correctAnswer = vignette.correctOption,
                            errorType = existing?.errorType.orEmpty(),
                            note = existing?.note.orEmpty(),
                            timeSpentSeconds = timeSpent
                        )
                    )
                }
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(
                        cloudRepo.saveAttempt(
                            vignetteId = vignette.id,
                            subjectTrackId = vignette.subjectTrackId,
                            selectedOption = originalOptionLetter,
                            isCorrect = isCorrect
                        )
                    )
                    syncPhase2PayloadIfSignedIn()
                }
            }
        }
    }

    fun toggleFlagInBlock(questionId: String) {
        val current = latestActiveBlockState ?: _activeBlockState.value ?: return
        val updated = TestSessionEngine.toggleFlag(current, questionId)
        latestActiveBlockState = updated
        _activeBlockState.value = updated
        viewModelScope.launch {
            repository.saveActiveTestBlock(updated)
        }
    }

    fun goToBlockQuestion(targetIndex: Int) {
        val current = latestActiveBlockState ?: _activeBlockState.value ?: return
        val updated = TestSessionEngine.moveToQuestion(current, targetIndex)
        latestActiveBlockState = updated
        _activeBlockState.value = updated
        syncActiveBlockTimerState(updated)
        timerTickCounter = 0
        viewModelScope.launch {
            repository.saveActiveTestBlock(updated)
        }
    }

    fun tickBlockTimer() {
        val current = latestActiveBlockState ?: _activeBlockState.value ?: return
        if (current.isSubmitted) return
        val afterSecond = TestSessionEngine.recordOneSecondElapsed(current)
        if (afterSecond.isTimerEnabled() && afterSecond.remainingSecondsOnCurrent <= 0) {
            val (expiredState, shouldAutoSubmit) = TestSessionEngine.onTimerExpired(afterSecond)
            if (shouldAutoSubmit) {
                submitActiveBlock(expiredState)
            } else {
                latestActiveBlockState = expiredState
                _activeBlockState.value = expiredState
                syncActiveBlockTimerState(expiredState)
                timerTickCounter = 0
                viewModelScope.launch {
                    repository.saveActiveTestBlock(expiredState)
                }
            }
        } else {
            // Only emit to the isolated timer StateFlow so the question area does not recompose.
            latestActiveBlockState = afterSecond
            syncActiveBlockTimerState(afterSecond)
            timerTickCounter++
            if (timerTickCounter % 5 == 0) {
                viewModelScope.launch {
                    repository.saveActiveTestBlock(afterSecond)
                }
            }
        }
    }

    fun persistActiveBlockNow() {
        val current = latestActiveBlockState ?: _activeBlockState.value ?: return
        if (current.isSubmitted) return
        viewModelScope.launch {
            repository.saveActiveTestBlock(current)
        }
    }

    fun submitActiveBlock(overrideState: ActiveTestBlockState? = null) {
        val base = overrideState ?: latestActiveBlockState ?: _activeBlockState.value ?: return
        val submitted = TestSessionEngine.markSubmitted(base)
        val vignettesById = vignettes.value.associateBy { it.id }
        val results = TestSessionEngine.computeResults(submitted, vignettesById)

        latestActiveBlockState = null
        _activeBlockState.value = null
        syncActiveBlockTimerState(null)
        _lastSubmittedResults.value = results

        val existingLogs = wrongAnswerLogs.value.associateBy { it.vignetteId }
        val now = System.currentTimeMillis()
        val attemptEntities = results.items.map { item ->
            VignetteAttemptEntity(
                vignetteId = item.vignette.id,
                subjectTrackId = item.vignette.subjectTrackId,
                selectedOption = item.selectedOriginalOption ?: TestSessionEngine.UNANSWERED_OPTION,
                isCorrect = item.isCorrect,
                timeSpentSeconds = item.timeSpentSeconds,
                isUnanswered = item.isUnanswered,
                attemptedAt = now
            )
        }
        val wrongLogsToSave = results.items
            .filter { !it.isCorrect }
            .map { item ->
                val prev = existingLogs[item.vignette.id]
                WrongAnswerLogEntity(
                    vignetteId = item.vignette.id,
                    loggedAt = now,
                    subjectTrackId = item.vignette.subjectTrackId,
                    sourceTag = QBankSourceFilter.fromVignetteId(item.vignette.id).name,
                    userAnswer = item.selectedOriginalOption ?: TestSessionEngine.UNANSWERED_OPTION,
                    correctAnswer = item.vignette.correctOption,
                    errorType = prev?.errorType.orEmpty(),
                    note = prev?.note.orEmpty(),
                    timeSpentSeconds = item.timeSpentSeconds
                )
            }

        viewModelScope.launch {
            repository.saveActiveTestBlock(submitted)
            repository.recordAttemptsBatch(attemptEntities)
            if (wrongLogsToSave.isNotEmpty()) {
                repository.upsertWrongAnswerLogs(wrongLogsToSave)
            }
            firestoreRepository?.let { cloudRepo ->
                attemptEntities.forEach { att ->
                    if (!att.isUnanswered && att.selectedOption in listOf("A", "B", "C", "D", "E")) {
                        handleWriteResult(
                            cloudRepo.saveAttempt(
                                vignetteId = att.vignetteId,
                                subjectTrackId = att.subjectTrackId,
                                selectedOption = att.selectedOption,
                                isCorrect = att.isCorrect
                            )
                        )
                    }
                }
                syncPhase2PayloadIfSignedIn()
            }
        }
    }

    fun dismissBlockResults() {
        _lastSubmittedResults.value = null
    }

    fun tagWrongAnswer(vignetteId: String, errorType: String, note: String) {
        val cleanNote = note.trim().take(200)
        viewModelScope.launch {
            val existing = wrongAnswerLogs.value.firstOrNull { it.vignetteId == vignetteId }
            if (existing != null) {
                repository.updateWrongAnswerTagAndNote(vignetteId, errorType, cleanNote)
            } else {
                val vignette = vignettes.value.firstOrNull { it.id == vignetteId }
                if (vignette != null) {
                    val attempt = attempts.value.firstOrNull { it.vignetteId == vignetteId }
                    repository.upsertWrongAnswerLog(
                        WrongAnswerLogEntity(
                            vignetteId = vignetteId,
                            loggedAt = System.currentTimeMillis(),
                            subjectTrackId = vignette.subjectTrackId,
                            sourceTag = QBankSourceFilter.fromVignetteId(vignetteId).name,
                            userAnswer = attempt?.selectedOption ?: TestSessionEngine.UNANSWERED_OPTION,
                            correctAnswer = vignette.correctOption,
                            errorType = errorType,
                            note = cleanNote,
                            timeSpentSeconds = attempt?.timeSpentSeconds ?: 0
                        )
                    )
                }
            }
            syncPhase2PayloadIfSignedIn()
        }
    }

    fun deleteWrongAnswerLog(vignetteId: String) {
        viewModelScope.launch {
            repository.deleteWrongAnswerLog(vignetteId)
            syncPhase2PayloadIfSignedIn()
        }
    }

    private suspend fun syncPhase2PayloadIfSignedIn() {
        val cloudRepo = firestoreRepository ?: return
        val syncNote = repository.buildPhase2SyncNote() ?: return
        handleWriteResult(cloudRepo.saveNote(syncNote))
    }

    fun toggleAnkiMastered(card: AnkiCardEntity) {
        val nextMastered = !card.isMastered
        viewModelScope.launch {
            repository.toggleAnkiMastered(card.id, nextMastered)
            if (card.sourceDocumentId.isBlank()) {
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.saveAnkiCard(card.copy(isMastered = nextMastered)))
                }
            }
        }
    }

    fun setReviewSchedulerMode(mode: ReviewSchedulerMode) {
        studyPrefsStore.setReviewSchedulerMode(mode)
    }

    fun setLabUnitSystem(unitSystem: LabUnitSystem) {
        studyPrefsStore.setLabUnitSystem(unitSystem)
    }

    fun setOpenInBrowserOnFailure(enabled: Boolean) {
        studyPrefsStore.setOpenInBrowserOnFailure(enabled)
    }

    fun reviewAnkiCardWithScheduler(
        cardId: String,
        grade: ReviewGrade,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        reviewItemWithScheduler(
            itemType = SrsItemType.ANKI_CARD,
            itemId = cardId,
            grade = grade,
            nowMillis = nowMillis
        )
    }

    fun reviewWrongAnswerWithScheduler(
        vignetteId: String,
        grade: ReviewGrade,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        reviewItemWithScheduler(
            itemType = SrsItemType.WRONG_ANSWER,
            itemId = vignetteId,
            grade = grade,
            nowMillis = nowMillis
        )
    }

    fun reviewItemWithScheduler(
        itemType: String,
        itemId: String,
        grade: ReviewGrade,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val scheduler = activeReviewScheduler.value
        viewModelScope.launch {
            val existing = repository.getSrsStateV6(itemType, itemId)
            val result = scheduler.schedule(
                currentState = existing?.toSrsMemoryState(),
                grade = grade,
                nowMillis = nowMillis
            )
            val nextState = result.nextState
            if (nextState != null) {
                repository.upsertSrsStateV6(nextState.toSrsStateV6Entity(itemType, itemId))
            } else if (itemType == SrsItemType.ANKI_CARD && result.markMasteredHint != null) {
                repository.toggleAnkiMastered(itemId, result.markMasteredHint)
            }
        }
    }

    fun deleteAnkiCard(cardId: String) {
        viewModelScope.launch {
            val existing = repository.getAnkiCardById(cardId)
            repository.deleteAnkiCard(cardId)
            if (existing != null && existing.sourceDocumentId.isBlank()) {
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

        if (TutorAntiSpoilerGuard.isTestBlockActive(_activeBlockState.value)) {
            _tutorState.value = AiTaskState.Error(TEST_BLOCK_SPOILER_BLOCK_MESSAGE)
            return
        }

        viewModelScope.launch {
            val requestLabel = when {
                useHighThinking -> "Socratic Mentor · High Thinking Requested"
                useSearchGrounding -> "Socratic Mentor · Search Requested"
                else -> "Socratic Mentor"
            }
            _tutorState.value = AiTaskState.Loading(requestLabel)
            val currentHistory = tutorMessages.value
            val userMsg = TutorMessageEntity(
                role = "user",
                content = trimmed,
                modeLabel = requestLabel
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
                        _tutorState.value = AiTaskState.Streaming(partial, requestLabel)
                    }
                )
                val savedSources = buildList {
                    addAll(reply.groundingSources)
                    reply.provenance?.externalReferences
                        ?.filter {
                            it.retrievalMethod == com.example.data.ai.EvidenceRetrievalMethod.PUBMED_EUTILS_API ||
                                it.retrievalMethod == com.example.data.ai.EvidenceRetrievalMethod.EUROPE_PMC_API
                        }
                        ?.take(4)
                        ?.forEach { add(it.toDisplayCitation()) }
                }.distinct()
                val modelMsg = TutorMessageEntity(
                    role = "model",
                    content = reply.text,
                    modeLabel = reply.modeLabel,
                    groundingSources = savedSources.joinToString("\n")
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

    fun startOrNextSocraticDrill(topic: String, subjectTrack: SubjectTrack) {
        viewModelScope.launch {
            tutorStudioCoordinator.startOrNextDrill(
                topic = topic,
                subjectTrack = subjectTrack,
                examTrack = _selectedExamTrack.value
            )
        }
    }

    fun selectSocraticDrillOption(letter: String, errorType: ErrorType = ErrorType.KNOWLEDGE_GAP) {
        viewModelScope.launch {
            tutorStudioCoordinator.selectDrillOption(letter = letter, errorType = errorType)
        }
    }

    fun analyzeTutorCase(caseText: String, subjectTrack: SubjectTrack) {
        viewModelScope.launch {
            tutorStudioCoordinator.analyzeCase(
                caseText = caseText,
                subjectTrack = subjectTrack,
                examTrack = _selectedExamTrack.value
            )
        }
    }

    fun updateTutorCasesSearchQuery(query: String) {
        _tutorCasesSearchQuery.value = query
    }

    fun deleteTutorCase(id: String) {
        viewModelScope.launch {
            repository.deleteTutorCase(id)
            _tutorCaseSaveErrors.value = _tutorCaseSaveErrors.value - id
        }
    }

    fun saveTutorCaseToQBank(tutorCaseId: String) {
        if (tutorCaseId in _savingTutorCaseIds.value) return
        viewModelScope.launch {
            _savingTutorCaseIds.value = _savingTutorCaseIds.value + tutorCaseId
            _tutorCaseSaveErrors.value = _tutorCaseSaveErrors.value - tutorCaseId
            try {
                when (val result = repository.saveTutorCaseToQBank(tutorCaseId)) {
                    is SaveTutorCaseToQBankResult.Saved -> {
                        firestoreRepository?.let { cloudRepo ->
                            handleWriteResult(cloudRepo.saveCustomVignette(result.vignette))
                        }
                    }
                    is SaveTutorCaseToQBankResult.AlreadySaved -> Unit
                    is SaveTutorCaseToQBankResult.Rejected -> {
                        _tutorCaseSaveErrors.value = _tutorCaseSaveErrors.value + (tutorCaseId to result.reason)
                    }
                    is SaveTutorCaseToQBankResult.NotFound -> {
                        _tutorCaseSaveErrors.value = _tutorCaseSaveErrors.value + (tutorCaseId to "Saved case no longer exists.")
                    }
                }
            } finally {
                _savingTutorCaseIds.value = _savingTutorCaseIds.value - tutorCaseId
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
                val result = aiService.generateThirdOrderVignetteWithProvenance(
                    topicPrompt = trimmed,
                    subjectTrack = subjectTrack,
                    examTrack = _selectedExamTrack.value,
                    useHighThinking = useHighThinking
                )
                repository.saveAiGeneratedVignette(
                    vignette = result.vignette,
                    provenance = result.provenance,
                    validationWarnings = (result.validationReport.defects + result.validationReport.warnings).distinct()
                )
                firestoreRepository?.let { cloudRepo ->
                    handleWriteResult(cloudRepo.saveCustomVignette(result.vignette))
                }
                _generatorState.value = AiTaskState.Success(
                    "Generated ${result.vignette.title} (${result.provenance.provenanceLabel})"
                )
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

    fun startBatchGeneration(specialtyTrackId: String, requestedCount: Int) {
        if (batchGenerationJob?.isActive == true) return
        batchGenerationJob = viewModelScope.launch {
            val leaves = _topicLeaves.value.ifEmpty {
                withContext(Dispatchers.IO) {
                    TopicTreeLoader.loadOnce(appContext).also { _topicLeaves.value = it }
                }
            }
            val result = batchGeneratorCoordinator.runBatch(
                leaves = leaves,
                specialtyTrack = specialtyTrackId,
                requestedCount = requestedCount,
                onProgress = { running ->
                    _batchGenerationState.value = running
                }
            )
            _batchGenerationState.value = result
            _batchRemainingToday.value = batchGeneratorCoordinator.getRemainingBatchesToday()
        }
    }

    fun cancelBatchGeneration() {
        batchGenerationJob?.cancel()
    }

    fun clearBatchGenerationState() {
        if (_batchGenerationState.value !is BatchGenerationState.Running) {
            _batchGenerationState.value = BatchGenerationState.Idle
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

    // --- Phase 3A: My Library (device-local only, no Firestore or AI calls) ---

    fun updateLibrarySearchQuery(query: String) {
        _librarySearchQuery.value = query
    }

    fun dismissLibraryImportStatus() {
        val current = _libraryImportState.value
        if (current is LibraryImportState.Incomplete) return
        _libraryImportState.value = LibraryImportState.Idle
    }

    private suspend fun checkIncompleteLibraryImportOnLaunch() {
        val cleanedInterruptedConversion = repository.cleanupInterruptedPdfConversions()
        if (cleanedInterruptedConversion) {
            _libraryDiskRevision.value++
            _libraryImportState.value = LibraryImportState.Error(
                PdfPageImageStore.CONVERSION_INCOMPLETE_MESSAGE
            )
            return
        }
        val checkpoint = studyPrefsStore.getIncompleteLibraryImport() ?: return
        val storedFile = com.example.data.local.LibraryStorageAndExtractor
            .resolveStoredFile(appContext, checkpoint.storedFileName)
        if (!storedFile.exists() || !storedFile.isFile) {
            studyPrefsStore.clearIncompleteLibraryImport()
            return
        }
        if (autoResumeIncompleteImportOnLaunch) {
            resumeIncompleteLibraryImportInternal(checkpoint)
        } else {
            _libraryImportState.value = LibraryImportState.Incomplete(checkpoint)
        }
    }

    fun importLibraryUri(uri: Uri, subjectTrackId: String = SUBJECT_OTHER_ID) {
        if (libraryImportJob?.isActive == true) return
        viewModelScope.launch {
            when (val inspection = repository.inspectLibraryUri(uri, subjectTrackId)) {
                is LibraryUriInspection.Rejected -> {
                    _libraryImportState.value = LibraryImportState.Error(inspection.message)
                }
                is LibraryUriInspection.RequiresPdfImportChoice -> {
                    _pendingPdfImportOptions.value = inspection.pending
                }
                is LibraryUriInspection.RequiresLargeFileConfirmation -> {
                    _pendingLargeLibraryImport.value = inspection.pending
                }
                is LibraryUriInspection.Ready -> {
                    startLibraryImportJob(
                        uri = uri,
                        subjectTrackId = subjectTrackId,
                        initialFileName = inspection.fileName,
                        knownTotalBytes = inspection.knownSizeBytes ?: 0L
                    )
                }
            }
        }
    }

    fun selectPdfImportStorageMode(mode: PdfImportStorageMode) {
        val current = _pendingPdfImportOptions.value ?: return
        _pendingPdfImportOptions.value = current.copy(storageMode = mode)
    }

    fun selectPdfImportQuality(quality: PdfConversionQuality) {
        val current = _pendingPdfImportOptions.value ?: return
        _pendingPdfImportOptions.value = current.copy(quality = quality)
    }

    fun confirmPdfImportOptions() {
        val pending = _pendingPdfImportOptions.value ?: return
        _pendingPdfImportOptions.value = null
        if (libraryImportJob?.isActive == true) return
        startLibraryImportJob(
            uri = pending.uri,
            subjectTrackId = pending.subjectTrackId,
            initialFileName = pending.fileName,
            knownTotalBytes = pending.fileSizeBytes ?: 0L,
            storageMode = pending.storageMode,
            quality = pending.quality
        )
    }

    fun cancelPdfImportOptions() {
        _pendingPdfImportOptions.value = null
    }

    fun selectLargeImportStorageMode(mode: PdfImportStorageMode) {
        val current = _pendingLargeLibraryImport.value ?: return
        _pendingLargeLibraryImport.value = current.copy(storageMode = mode)
    }

    fun selectLargeImportQuality(quality: PdfConversionQuality) {
        val current = _pendingLargeLibraryImport.value ?: return
        _pendingLargeLibraryImport.value = current.copy(quality = quality)
    }

    fun confirmLargeLibraryImport() {
        val pending = _pendingLargeLibraryImport.value ?: return
        _pendingLargeLibraryImport.value = null
        if (libraryImportJob?.isActive == true) return
        startLibraryImportJob(
            uri = pending.uri,
            subjectTrackId = pending.subjectTrackId,
            initialFileName = pending.fileName,
            knownTotalBytes = pending.fileSizeBytes,
            storageMode = pending.storageMode,
            quality = pending.quality
        )
    }

    fun cancelLargeLibraryImport() {
        _pendingLargeLibraryImport.value = null
    }

    fun resumeIncompleteLibraryImport() {
        if (libraryImportJob?.isActive == true) return
        val checkpoint = (_libraryImportState.value as? LibraryImportState.Incomplete)?.checkpoint
            ?: studyPrefsStore.getIncompleteLibraryImport()
            ?: return
        resumeIncompleteLibraryImportInternal(checkpoint)
    }

    fun discardIncompleteLibraryImport() {
        val checkpoint = (_libraryImportState.value as? LibraryImportState.Incomplete)?.checkpoint
            ?: studyPrefsStore.getIncompleteLibraryImport()
        libraryImportJob?.cancel()
        libraryImportJob = null
        _libraryImportState.value = LibraryImportState.Idle
        if (checkpoint != null) {
            viewModelScope.launch {
                repository.discardIncompleteLibraryImport(checkpoint)
                _libraryDiskRevision.value++
            }
        } else {
            studyPrefsStore.clearIncompleteLibraryImport()
        }
    }

    private fun startLibraryImportJob(
        uri: Uri,
        subjectTrackId: String,
        initialFileName: String,
        knownTotalBytes: Long,
        storageMode: PdfImportStorageMode = PdfImportStorageMode.KEEP_ORIGINAL,
        quality: PdfConversionQuality = PdfConversionQuality.STANDARD
    ) {
        libraryImportJob?.cancel()
        libraryImportJob = viewModelScope.launch {
            var activeFileName = initialFileName.ifBlank { "document" }
            _libraryImportState.value = LibraryImportState.Copying(
                fileName = activeFileName,
                copiedBytes = 0L,
                totalBytes = knownTotalBytes
            )
            try {
                val outcome = repository.importLibraryDocument(
                    uri = uri,
                    subjectTrackId = subjectTrackId,
                    storageMode = storageMode,
                    quality = quality,
                    onCopying = { resolvedName ->
                        activeFileName = resolvedName
                        _libraryImportState.value = LibraryImportState.Copying(
                            fileName = resolvedName,
                            copiedBytes = 0L,
                            totalBytes = knownTotalBytes
                        )
                    },
                    onCopyProgress = { copiedBytes, totalBytes ->
                        val resolvedTotal = if (totalBytes > 0L) totalBytes else knownTotalBytes
                        _libraryImportState.value = LibraryImportState.Copying(
                            fileName = activeFileName,
                            copiedBytes = copiedBytes,
                            totalBytes = resolvedTotal
                        )
                    },
                    onExtractingProgress = { currentPage, totalPages ->
                        _libraryImportState.value = LibraryImportState.Extracting(
                            fileName = activeFileName,
                            currentPage = currentPage,
                            totalPages = totalPages
                        )
                    },
                    onConvertingProgress = { currentPage, totalPages ->
                        _libraryImportState.value = LibraryImportState.Converting(
                            fileName = activeFileName,
                            currentPage = currentPage,
                            totalPages = totalPages
                        )
                    },
                    pdfSessionFactory = pdfConversionSessionFactory
                )
                applyLibraryImportOutcome(outcome)
            } catch (ce: CancellationException) {
                if (_libraryImportState.value is LibraryImportState.Converting) {
                    withContext(NonCancellable) {
                        repository.cleanupInterruptedPdfConversions()
                    }
                    _libraryDiskRevision.value++
                    _libraryImportState.value = LibraryImportState.Error(
                        PdfPageImageStore.CONVERSION_INCOMPLETE_MESSAGE
                    )
                } else {
                    val checkpoint = studyPrefsStore.getIncompleteLibraryImport()
                    _libraryImportState.value = if (checkpoint != null) {
                        LibraryImportState.Incomplete(checkpoint)
                    } else {
                        LibraryImportState.Idle
                    }
                }
                throw ce
            }
        }
    }

    private fun resumeIncompleteLibraryImportInternal(checkpoint: IncompleteLibraryImportCheckpoint) {
        libraryImportJob?.cancel()
        libraryImportJob = viewModelScope.launch {
            val activeFileName = checkpoint.originalFileName.ifBlank { checkpoint.title }
            val nextPage = (checkpoint.lastSavedPage + 1).coerceIn(1, checkpoint.totalPages.coerceAtLeast(1))
            _libraryImportState.value = LibraryImportState.Extracting(
                fileName = activeFileName,
                currentPage = nextPage,
                totalPages = checkpoint.totalPages.coerceAtLeast(1)
            )
            try {
                val outcome = repository.resumeIncompleteLibraryImport(
                    checkpoint = checkpoint,
                    onExtractingProgress = { currentPage, totalPages ->
                        _libraryImportState.value = LibraryImportState.Extracting(
                            fileName = activeFileName,
                            currentPage = currentPage,
                            totalPages = totalPages
                        )
                    }
                )
                applyLibraryImportOutcome(outcome)
            } catch (ce: CancellationException) {
                val latest = studyPrefsStore.getIncompleteLibraryImport()
                _libraryImportState.value = if (latest != null) {
                    LibraryImportState.Incomplete(latest)
                } else {
                    LibraryImportState.Idle
                }
                throw ce
            }
        }
    }

    private fun applyLibraryImportOutcome(outcome: LibraryImportOutcome) {
        when (outcome) {
            is LibraryImportOutcome.Success -> {
                if (outcome.conversionSummary != null) {
                    _libraryDiskRevision.value++
                }
                _libraryImportState.value = LibraryImportState.Success(
                    message = outcome.message,
                    conversionSummary = outcome.conversionSummary
                )
            }
            is LibraryImportOutcome.ScannedPdf -> {
                if (outcome.conversionSummary != null) {
                    _libraryDiskRevision.value++
                }
                _libraryImportState.value = LibraryImportState.Warning(
                    message = outcome.message,
                    conversionSummary = outcome.conversionSummary
                )
            }
            is LibraryImportOutcome.Incomplete -> {
                _libraryImportState.value = LibraryImportState.Incomplete(outcome.checkpoint)
            }
            is LibraryImportOutcome.Error -> {
                _libraryDiskRevision.value++
                _libraryImportState.value = LibraryImportState.Error(outcome.message)
            }
        }
    }

    fun deleteOriginalPdfToSaveSpace(document: DocumentEntity) {
        viewModelScope.launch {
            val updatedStatus = repository.deleteOriginalPdfForDocument(document)
            if (updatedStatus != null) {
                _libraryDiskRevision.value++
                when (val current = _libraryImportState.value) {
                    is LibraryImportState.Success -> {
                        val summary = current.conversionSummary
                        if (summary != null && summary.documentId == document.id) {
                            _libraryImportState.value = current.copy(
                                conversionSummary = summary.copy(
                                    storedPagesBytes = updatedStatus.storedPagesBytes,
                                    originalPdfBytes = 0L,
                                    originalPdfExists = false
                                )
                            )
                        }
                    }
                    is LibraryImportState.Warning -> {
                        val summary = current.conversionSummary
                        if (summary != null && summary.documentId == document.id) {
                            _libraryImportState.value = current.copy(
                                conversionSummary = summary.copy(
                                    storedPagesBytes = updatedStatus.storedPagesBytes,
                                    originalPdfBytes = 0L,
                                    originalPdfExists = false
                                )
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    fun renameLibraryDocument(documentId: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameLibraryDocument(documentId, newTitle)
        }
    }

    fun changeLibraryDocumentSubject(documentId: String, subjectTrackId: String) {
        viewModelScope.launch {
            repository.updateLibraryDocumentSubject(documentId, subjectTrackId)
        }
    }

    fun deleteLibraryDocument(document: DocumentEntity, deleteNotesAndCards: Boolean = false) {
        viewModelScope.launch {
            val activeCheckpoint = studyPrefsStore.getIncompleteLibraryImport()
            if (activeCheckpoint?.documentId == document.id) {
                libraryImportJob?.cancel()
                libraryImportJob = null
                _libraryImportState.value = LibraryImportState.Idle
            }
            repository.deleteLibraryDocument(document, deleteNotesAndCards)
            _libraryDiskRevision.value++
        }
    }

    fun splitLibraryPdf(
        sourceDocument: DocumentEntity,
        rangeInput: String,
        outputTitle: String
    ) {
        if (pdfSplitJob?.isActive == true) return
        pdfSplitJob = viewModelScope.launch {
            _pdfSplitState.value = PdfSplitUiState.Splitting(
                sourceTitle = sourceDocument.title,
                stage = PdfSplitStage.COPYING_PAGES,
                currentPage = 0,
                totalPages = 1
            )
            try {
                val outcome = repository.splitLibraryPdfDocument(
                    sourceDocument = sourceDocument,
                    rangeInput = rangeInput,
                    outputTitle = outputTitle,
                    onProgress = { stage, currentPage, totalPages ->
                        _pdfSplitState.value = PdfSplitUiState.Splitting(
                            sourceTitle = sourceDocument.title,
                            stage = stage,
                            currentPage = currentPage,
                            totalPages = totalPages.coerceAtLeast(1)
                        )
                    }
                )
                when (outcome) {
                    is PdfSplitOutcome.Success -> {
                        _libraryDiskRevision.value++
                        _pdfSplitState.value = PdfSplitUiState.Success(
                            document = outcome.document,
                            message = outcome.message
                        )
                    }
                    is PdfSplitOutcome.Error -> {
                        _pdfSplitState.value = PdfSplitUiState.Error(outcome.message)
                    }
                }
            } catch (ce: CancellationException) {
                _pdfSplitState.value = PdfSplitUiState.Idle
                throw ce
            }
        }
    }

    fun dismissPdfSplitState() {
        if (pdfSplitJob?.isActive == true) return
        _pdfSplitState.value = PdfSplitUiState.Idle
    }

    // --- Phase 3B: Reader, Bookmarks, Library Notes, and Manual Anki Cards (strictly device-local) ---

    fun observeDocumentPages(documentId: String): Flow<List<DocumentPageEntity>> =
        repository.observeDocumentPages(documentId)

    fun updateDocumentLastPageRead(documentId: String, page: Int) {
        viewModelScope.launch {
            repository.updateDocumentLastPageRead(documentId, page)
        }
    }

    fun toggleDocumentBookmark(documentId: String, page: Int) {
        viewModelScope.launch {
            repository.toggleDocumentBookmark(documentId, page)
        }
    }

    fun saveLibraryNote(
        document: DocumentEntity,
        page: Int,
        selectedText: String,
        comment: String
    ) {
        viewModelScope.launch {
            repository.saveLibraryNote(document, page, selectedText, comment)
        }
    }

    fun updateLibraryNote(noteId: String, excerpt: String, comment: String) {
        viewModelScope.launch {
            repository.updateLibraryNote(noteId, excerpt, comment)
        }
    }

    fun deleteLibraryNote(noteId: String) {
        viewModelScope.launch {
            repository.deleteLibraryNote(noteId)
        }
    }

    fun createAnkiCardFromLibraryNote(
        note: NotebookNoteEntity,
        documentTitleSnapshot: String,
        front: String,
        back: String,
        track: AnkiCardTrack = AnkiCardTrack.VIGNETTE_BASIC_HTML
    ) {
        viewModelScope.launch {
            repository.createAnkiCardFromLibraryNote(
                note = note,
                documentTitleSnapshot = documentTitleSnapshot,
                front = front,
                back = back,
                track = track
            )
        }
    }

    // --- Phase 3C: Library Document Summaries (user-initiated, chunked <= 20 pages, max 10/doc/day, local-only) ---

    fun openSummarizeSetup(document: DocumentEntity) {
        summaryCoordinator.openSetup(document)
    }

    fun updateSummarizeConfig(startPage: Int, endPage: Int, length: SummaryLength) {
        summaryCoordinator.updateRangeAndLength(startPage, endPage, length)
    }

    fun confirmAndStartSummary() {
        viewModelScope.launch {
            summaryCoordinator.confirmAndStart()
        }
    }

    fun continueNextSummaryChunk() {
        viewModelScope.launch {
            summaryCoordinator.continueWithNextChunk()
        }
    }

    fun dismissSummaryFlow() {
        summaryCoordinator.dismiss()
    }

    fun deleteDocumentSummary(summaryId: String) {
        viewModelScope.launch {
            repository.deleteDocumentSummary(summaryId)
        }
    }

    // --- Phase 3F: Ask About This Document (user-initiated, <= 20 pages, max 20/doc/day, in-memory 6-turn chat) ---

    fun openAskSheet(document: DocumentEntity, currentPage: Int? = null) {
        askCoordinator.openSheet(document, currentPage)
    }

    fun updateAskRange(startPage: Int, endPage: Int) {
        askCoordinator.updateRange(startPage, endPage)
    }

    fun updateAskQuestionDraft(question: String) {
        askCoordinator.updateQuestionDraft(question)
    }

    fun setAskAllowGeneralKnowledge(allowed: Boolean) {
        askCoordinator.setAllowGeneralKnowledge(allowed)
    }

    fun requestOrSendAskQuestion() {
        viewModelScope.launch {
            askCoordinator.requestOrSendQuestion()
        }
    }

    fun confirmAndSendAskQuestion() {
        viewModelScope.launch {
            askCoordinator.confirmAndSend()
        }
    }

    fun cancelAskConfirmation() {
        askCoordinator.cancelConfirmation()
    }

    fun saveAskTurnAsNote(turnId: String) {
        viewModelScope.launch {
            askCoordinator.saveTurnAsNote(turnId)
        }
    }

    fun dismissAskSheet() {
        askCoordinator.dismiss()
    }

    // --- Phase 3G: Send to AI (local-only clipboard / plain-text chooser, zero Gemini or network calls) ---

    fun openSendToAi(request: SendToAiSourceRequest) {
        sendToAiCoordinator.openSheet(request)
    }

    fun selectSendToAiTemplate(template: SendToAiTemplate) {
        sendToAiCoordinator.selectTemplate(template)
    }

    fun updateSendToAiCustomQuestion(question: String) {
        sendToAiCoordinator.updateCustomQuestion(question)
    }

    fun updateSendToAiPreviewText(text: String) {
        sendToAiCoordinator.updatePreviewText(text)
    }

    fun requestSendToAiCopy(): SendToAiDispatchResult {
        return sendToAiCoordinator.requestCopy()
    }

    fun requestSendToAiShare(): SendToAiDispatchResult {
        return sendToAiCoordinator.requestShare()
    }

    fun confirmSendToAiPrivacyAndContinue(): SendToAiDispatchResult? {
        return sendToAiCoordinator.confirmPrivacyAndContinue()
    }

    fun cancelSendToAiPrivacyConfirmation() {
        sendToAiCoordinator.cancelPrivacyConfirmation()
    }

    fun dismissSendToAiSheet() {
        sendToAiCoordinator.dismiss()
    }

    // --- Phase 3E: Knowledge JSON Import (no Gemini, no network, no Room schema changes) ---

    fun importKnowledgeJsonUri(uri: Uri) {
        viewModelScope.launch {
            _knowledgeImportState.value = KnowledgeImportUiState.Loading("Reading JSON file...")
            val outcome = withContext(Dispatchers.IO) {
                KnowledgeJsonImporter.parseFromUri(appContext, uri)
            }
            _knowledgeImportState.value = when (outcome) {
                is KnowledgeJsonParseOutcome.Success -> KnowledgeImportUiState.Review(outcome.draft)
                is KnowledgeJsonParseOutcome.Error -> KnowledgeImportUiState.Error(outcome.message)
            }
        }
    }

    fun parseKnowledgeJsonText(rawJson: String, fileName: String) {
        _knowledgeImportState.value = when (val outcome = KnowledgeJsonImporter.parseJson(rawJson, fileName)) {
            is KnowledgeJsonParseOutcome.Success -> KnowledgeImportUiState.Review(outcome.draft)
            is KnowledgeJsonParseOutcome.Error -> KnowledgeImportUiState.Error(outcome.message)
        }
    }

    fun updateImportedNoteNotebook(noteId: String, targetNotebookId: String) {
        val current = _knowledgeImportState.value as? KnowledgeImportUiState.Review ?: return
        val updatedNotes = current.draft.notes.map { note ->
            if (note.id == noteId) note.copy(selectedNotebookId = targetNotebookId) else note
        }
        _knowledgeImportState.value = KnowledgeImportUiState.Review(
            current.draft.copy(notes = updatedNotes)
        )
    }

    fun updateImportedAnkiNotebook(cardId: String, targetNotebookId: String) {
        val current = _knowledgeImportState.value as? KnowledgeImportUiState.Review ?: return
        val updatedCards = current.draft.ankiCards.map { card ->
            if (card.id == cardId) card.copy(selectedNotebookId = targetNotebookId) else card
        }
        _knowledgeImportState.value = KnowledgeImportUiState.Review(
            current.draft.copy(ankiCards = updatedCards)
        )
    }

    fun confirmSaveKnowledgeImport() {
        val current = _knowledgeImportState.value as? KnowledgeImportUiState.Review ?: return
        val draft = current.draft
        viewModelScope.launch {
            val noteEntities = KnowledgeJsonImporter.toNoteEntities(draft)
            val cardEntities = KnowledgeJsonImporter.toAnkiCardEntities(draft)
            val ok = repository.saveImportedKnowledge(noteEntities, cardEntities)
            if (ok) {
                _knowledgeImportState.value = KnowledgeImportUiState.Saved(
                    KnowledgeImportResultSummary(
                        fileName = draft.fileName,
                        totalNotesSaved = noteEntities.size,
                        totalAnkiCardsSaved = cardEntities.size,
                        countsPerNotebook = draft.countsPerNotebook(),
                        unsortedBlockLabels = draft.unsortedBlockLabels,
                        skippedMalformedAnkiRows = draft.skippedMalformedAnkiRows
                    )
                )
            } else {
                _knowledgeImportState.value = KnowledgeImportUiState.Error(
                    "Failed to save imported knowledge into local database."
                )
            }
        }
    }

    fun dismissKnowledgeImport() {
        _knowledgeImportState.value = KnowledgeImportUiState.Idle
    }

    fun moveNoteToNotebook(noteId: String, targetNotebookId: String) {
        viewModelScope.launch {
            repository.moveImportedNoteToNotebook(noteId, targetNotebookId)
        }
    }

    fun openRemoveImportedKnowledgeDialog() {
        removeImportedKnowledgeCoordinator.openConfirmDialog()
    }

    fun dismissRemoveImportedKnowledgeDialog() {
        removeImportedKnowledgeCoordinator.dismiss()
    }

    fun confirmRemoveImportedKnowledge() {
        viewModelScope.launch {
            removeImportedKnowledgeCoordinator.confirmAndRemove(
                onCloudError = { error -> handleWriteResult(Result.failure(error)) },
                onCloudSuccess = { handleWriteResult(Result.success(Unit)) }
            )
            studyPrefsStore.reloadImportedDeckRecords()
        }
    }

    // --- Phase 3K + 1 GB Safe Streaming: Anki Deck Import (.tsv, .csv, .apkg) ---

    private suspend fun checkIncompleteAnkiImportOnLaunch() {
        val checkpoint = studyPrefsStore.getIncompleteAnkiImport()
        if (checkpoint != null) {
            repository.cleanupInterruptedAnkiImport(
                deckSlug = checkpoint.deckSlug.takeIf { checkpoint.savingStarted },
                deleteSavedDeckMedia = checkpoint.savingStarted
            )
            studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
            _ankiDeckImportState.value = AnkiDeckImportUiState.Error(ANKI_IMPORT_INCOMPLETE_MESSAGE)
        } else {
            withContext(Dispatchers.IO) {
                AnkiDeckImporter.cleanupLeftoverTempFiles(appContext.cacheDir)
            }
        }
    }

    fun prepareAnkiDeckImport(
        uri: Uri,
        availableCacheBytesProvider: (java.io.File) -> Long = AnkiDeckImporter::getAvailableCacheBytes
    ) {
        if (ankiImportJob?.isActive == true) return
        val previousPreview = _ankiDeckImportState.value as? AnkiDeckImportUiState.Preview
        AnkiDeckImporter.cleanupDraftTempFiles(previousPreview?.draft, deleteStagedMedia = true)
        studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)

        ankiImportJob = viewModelScope.launch {
            _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                label = "Inspecting selected file...",
                stage = AnkiDeckImportStage.PICKING_FILE
            )
            val inspectionResult = withContext(Dispatchers.IO) {
                AnkiDeckImporter.inspectUriForImport(appContext, uri)
            }
            val inspection = inspectionResult.getOrElse { err ->
                val exact = "${err::class.java.simpleName}: ${err.message ?: "Unable to read selected file"}"
                Log.e("AnkiDeckImporter", "[${AnkiDeckImportStage.PICKING_FILE.name}] (${AnkiDeckImportStage.PICKING_FILE.stageName}) $exact", err)
                val userMsg = if (err::class.java.simpleName == "TooLargeDeckException") {
                    ANKI_DECK_TOO_LARGE_MESSAGE
                } else {
                    ANKI_DECK_READ_ERROR_MESSAGE
                }
                _ankiDeckImportState.value = AnkiDeckImportUiState.Error(
                    message = userMsg,
                    stage = AnkiDeckImportStage.PICKING_FILE,
                    exactError = exact
                )
                return@launch
            }
            if (inspection.isLikelyApkg) {
                _ankiDeckImportState.value = AnkiDeckImportUiState.ReadyToConfigure(
                    inspection = inspection,
                    skipMedia = inspection.skipMediaDefault
                )
            } else {
                ankiImportJob = null
                importAnkiDeckUri(
                    uri = uri,
                    skipMedia = false,
                    availableCacheBytesProvider = availableCacheBytesProvider
                )
            }
        }
    }

    fun confirmAnkiDeckImportOptions(
        skipMedia: Boolean,
        availableCacheBytesProvider: (java.io.File) -> Long = AnkiDeckImporter::getAvailableCacheBytes
    ) {
        val pending = _ankiDeckImportState.value as? AnkiDeckImportUiState.ReadyToConfigure ?: return
        importAnkiDeckUri(
            uri = pending.inspection.uri,
            skipMedia = skipMedia,
            availableCacheBytesProvider = availableCacheBytesProvider
        )
    }

    fun reportAnkiDeckImportError(
        stage: AnkiDeckImportStage,
        exactError: String,
        userMessage: String = ANKI_DECK_READ_ERROR_MESSAGE
    ) {
        Log.e("AnkiDeckImporter", "[${stage.name}] (${stage.stageName}) $exactError")
        _ankiDeckImportState.value = AnkiDeckImportUiState.Error(
            message = userMessage,
            stage = stage,
            exactError = exactError
        )
    }

    fun importAnkiDeckUri(
        uri: Uri,
        skipMedia: Boolean? = null,
        availableCacheBytesProvider: (java.io.File) -> Long = AnkiDeckImporter::getAvailableCacheBytes
    ) {
        if (ankiImportJob?.isActive == true) return
        val previousPreview = _ankiDeckImportState.value as? AnkiDeckImportUiState.Preview
        AnkiDeckImporter.cleanupDraftTempFiles(previousPreview?.draft, deleteStagedMedia = true)
        studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)

        ankiImportJob = viewModelScope.launch {
            _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                label = "Checking deck file...",
                stage = AnkiDeckImportStage.PICKING_FILE
            )
            try {
                val outcome = withContext(Dispatchers.IO) {
                    AnkiDeckImporter.parseFromUri(
                        context = appContext,
                        uri = uri,
                        skipMedia = skipMedia,
                        availableCacheBytesProvider = availableCacheBytesProvider,
                        onStageChanged = { stage, label, name, pct ->
                            _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                                label = label,
                                fileName = name,
                                stage = stage,
                                progressPercent = pct
                            )
                        },
                        onCopyStarting = { name ->
                            studyPrefsStore.saveIncompleteAnkiImport(
                                IncompleteAnkiImportCheckpoint(
                                    fileName = name,
                                    deckSlug = null,
                                    savingStarted = false
                                ),
                                synchronous = true
                            )
                            _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                                label = "Copying $name...",
                                fileName = name,
                                stage = AnkiDeckImportStage.COPYING,
                                progressPercent = 0
                            )
                        },
                        onCopyProgress = { name, _, _, percent ->
                            val pctText = if (percent != null) " $percent%" else ""
                            _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                                label = "Copying $name...$pctText",
                                fileName = name,
                                stage = AnkiDeckImportStage.COPYING,
                                progressPercent = percent
                            )
                        },
                        onReadingStage = { name ->
                            _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                                label = "Reading $name...",
                                fileName = name,
                                stage = AnkiDeckImportStage.READING_COLLECTION,
                                progressPercent = null
                            )
                        }
                    )
                }
                when (outcome) {
                    is AnkiDeckParseOutcome.Success -> {
                        _ankiDeckImportState.value = AnkiDeckImportUiState.Preview(outcome.draft)
                    }
                    is AnkiDeckParseOutcome.Error -> {
                        studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
                        _ankiDeckImportState.value = AnkiDeckImportUiState.Error(
                            message = outcome.message,
                            stage = outcome.stage,
                            exactError = outcome.exactError
                        )
                    }
                }
            } catch (ce: CancellationException) {
                withContext(NonCancellable) {
                    AnkiDeckImporter.cleanupLeftoverTempFiles(appContext.cacheDir)
                    studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
                }
                _ankiDeckImportState.value = AnkiDeckImportUiState.Cancelled(ANKI_IMPORT_CANCELLED_MESSAGE)
                throw ce
            } catch (e: Exception) {
                withContext(NonCancellable) {
                    AnkiDeckImporter.cleanupLeftoverTempFiles(appContext.cacheDir)
                    studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
                }
                val exact = "${e::class.java.simpleName}: ${e.message ?: "Unexpected error during deck import"}"
                Log.e("AnkiDeckImporter", "[${AnkiDeckImportStage.PICKING_FILE.name}] (${AnkiDeckImportStage.PICKING_FILE.stageName}) $exact", e)
                _ankiDeckImportState.value = AnkiDeckImportUiState.Error(
                    message = ANKI_DECK_READ_ERROR_MESSAGE,
                    stage = AnkiDeckImportStage.PICKING_FILE,
                    exactError = exact
                )
            }
        }
    }

    fun confirmSaveAnkiDeckImport() {
        if (ankiImportJob?.isActive == true) return
        val preview = _ankiDeckImportState.value as? AnkiDeckImportUiState.Preview ?: return
        val draft = preview.draft

        ankiImportJob = viewModelScope.launch {
            studyPrefsStore.saveIncompleteAnkiImport(
                IncompleteAnkiImportCheckpoint(
                    fileName = draft.fileName,
                    deckSlug = draft.deckSlug,
                    savingStarted = true
                ),
                synchronous = true
            )
            _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                label = formatSavingAnkiCardsMessage(0, draft.totalCardCount),
                fileName = draft.fileName,
                stage = AnkiDeckImportStage.SAVING_CARDS,
                progressPercent = 0,
                processedCount = 0,
                totalCount = draft.totalCardCount
            )
            try {
                val savedCount = repository.saveImportedAnkiDeckStreamed(
                    deckSlug = draft.deckSlug,
                    draft = draft,
                    onSavingProgress = { savedSoFar, totalCount ->
                        val pct = if (totalCount > 0) {
                            ((savedSoFar * 100L) / totalCount).toInt().coerceIn(0, 100)
                        } else {
                            100
                        }
                        _ankiDeckImportState.value = AnkiDeckImportUiState.Loading(
                            label = formatSavingAnkiCardsMessage(savedSoFar, totalCount),
                            fileName = draft.fileName,
                            stage = AnkiDeckImportStage.SAVING_CARDS,
                            progressPercent = pct,
                            processedCount = savedSoFar,
                            totalCount = totalCount
                        )
                    }
                )
                studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
                _ankiDeckImportState.value = if (savedCount >= 0) {
                    studyPrefsStore.reloadImportedDeckRecords()
                    AnkiDeckImportUiState.Saved(
                        AnkiDeckImportSummary(
                            deckName = draft.deckName,
                            totalSaved = savedCount,
                            skippedCount = draft.skippedCount,
                            savedMediaCount = draft.savedMediaCount,
                            skippedTooLargeCount = draft.skippedTooLargeCount,
                            skippedAudioVideoCount = draft.skippedAudioVideoCount,
                            skippedOverLimitMediaCount = draft.skippedOverLimitMediaCount,
                            skippedOtherMediaCount = draft.skippedOtherMediaCount,
                            totalMediaCount = draft.totalMediaCount,
                            mediaLimitExceeded = draft.mediaLimitExceeded,
                            mediaSkippedByOption = draft.mediaSkippedByOption,
                            skippedMediaDetails = draft.skippedMediaDetails,
                            sourceFormat = draft.sourceFormat
                        )
                    )
                } else {
                    val exact = "Database transaction failed while saving '${draft.deckName}'."
                    Log.e("AnkiDeckImporter", "[${AnkiDeckImportStage.SAVING_CARDS.name}] (${AnkiDeckImportStage.SAVING_CARDS.stageName}) $exact")
                    AnkiDeckImportUiState.Error(
                        message = "Failed to save imported deck into local database.",
                        stage = AnkiDeckImportStage.SAVING_CARDS,
                        exactError = exact
                    )
                }
            } catch (ce: CancellationException) {
                withContext(NonCancellable) {
                    AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
                    repository.cleanupInterruptedAnkiImport(
                        deckSlug = draft.deckSlug,
                        deleteSavedDeckMedia = true
                    )
                    studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
                }
                _ankiDeckImportState.value = AnkiDeckImportUiState.Cancelled(ANKI_IMPORT_CANCELLED_MESSAGE)
                throw ce
            } catch (e: Exception) {
                withContext(NonCancellable) {
                    AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
                    repository.cleanupInterruptedAnkiImport(
                        deckSlug = draft.deckSlug,
                        deleteSavedDeckMedia = true
                    )
                    studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
                }
                val exact = "${e::class.java.simpleName}: ${e.message ?: "Failed to save cards"}"
                Log.e("AnkiDeckImporter", "[${AnkiDeckImportStage.SAVING_CARDS.name}] (${AnkiDeckImportStage.SAVING_CARDS.stageName}) $exact", e)
                _ankiDeckImportState.value = AnkiDeckImportUiState.Error(
                    message = "Failed to save imported deck into local database.",
                    stage = AnkiDeckImportStage.SAVING_CARDS,
                    exactError = exact
                )
            }
        }
    }

    fun deleteImportedAnkiDeck(deckSlug: String) {
        viewModelScope.launch {
            repository.deleteImportedAnkiDeck(deckSlug)
            studyPrefsStore.reloadImportedDeckRecords()
        }
    }

    fun cancelAnkiDeckImport() {
        val current = _ankiDeckImportState.value
        val activeJob = ankiImportJob
        if (activeJob?.isActive == true) {
            activeJob.cancel()
            return
        }
        if (current is AnkiDeckImportUiState.Preview) {
            AnkiDeckImporter.cleanupDraftTempFiles(current.draft, deleteStagedMedia = true)
            studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
            _ankiDeckImportState.value = AnkiDeckImportUiState.Cancelled(ANKI_IMPORT_CANCELLED_MESSAGE)
        } else {
            dismissAnkiDeckImport()
        }
    }

    fun dismissAnkiDeckImport() {
        val activeJob = ankiImportJob
        if (activeJob?.isActive == true) {
            activeJob.cancel()
            return
        }
        val previousPreview = _ankiDeckImportState.value as? AnkiDeckImportUiState.Preview
        if (previousPreview != null) {
            AnkiDeckImporter.cleanupDraftTempFiles(previousPreview.draft, deleteStagedMedia = true)
            studyPrefsStore.clearIncompleteAnkiImport(synchronous = true)
        }
        _ankiDeckImportState.value = AnkiDeckImportUiState.Idle
    }

    // --- Phase 3L: App-Wide Search & Jump Targets (no Gemini, no network, no Room schema changes) ---

    fun updateAppSearchQuery(query: String) {
        appSearchJob?.cancel()
        val normalized = AppSearchEngine.normalizeQuery(query)
        if (normalized.isEmpty()) {
            _appSearchState.value = AppSearchUiState(query = query)
            return
        }
        _appSearchState.value = _appSearchState.value.copy(
            query = query,
            isSearching = true
        )
        appSearchJob = viewModelScope.launch {
            delay(180L)
            executeAppWideSearch(query)
        }
    }

    fun submitAppWideSearch() {
        val currentQuery = _appSearchState.value.query
        appSearchJob?.cancel()
        if (AppSearchEngine.normalizeQuery(currentQuery).isEmpty()) {
            _appSearchState.value = AppSearchUiState(query = currentQuery)
            return
        }
        appSearchJob = viewModelScope.launch {
            executeAppWideSearch(currentQuery)
        }
    }

    private suspend fun executeAppWideSearch(rawQuery: String) {
        sessionPrepared.await()
        val allowTutor = repository.isTutorStorageScopedTo(currentUserId)
        val startNs = System.nanoTime()
        val groups = repository.searchAppWideAll(
            query = rawQuery,
            allowTutorSearch = allowTutor,
            limitPerGroup = APP_SEARCH_GROUP_PAGE_SIZE
        )
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        if (_appSearchState.value.query == rawQuery) {
            _appSearchState.value = AppSearchUiState(
                query = rawQuery,
                isSearching = false,
                hasSearched = true,
                groups = groups,
                lastElapsedMs = elapsedMs
            )
        }
    }

    fun loadMoreAppSearchGroup(group: AppSearchGroup) {
        val snapshot = _appSearchState.value
        val cleanQuery = AppSearchEngine.normalizeQuery(snapshot.query)
        val existingGroup = snapshot.groups[group] ?: return
        if (cleanQuery.isEmpty() || !existingGroup.hasMore || existingGroup.isLoadingMore) return

        val updatedGroupsLoading = snapshot.groups.toMutableMap()
        updatedGroupsLoading[group] = existingGroup.copy(isLoadingMore = true)
        _appSearchState.value = snapshot.copy(groups = updatedGroupsLoading)

        viewModelScope.launch {
            sessionPrepared.await()
            val allowTutor = repository.isTutorStorageScopedTo(currentUserId)
            val nextBatch = repository.searchAppWideGroup(
                group = group,
                query = cleanQuery,
                limit = APP_SEARCH_GROUP_PAGE_SIZE,
                offset = existingGroup.items.size,
                knownTotalCount = existingGroup.totalCount,
                allowTutorSearch = allowTutor
            )
            val latest = _appSearchState.value
            if (AppSearchEngine.normalizeQuery(latest.query) != cleanQuery) return@launch
            val currentItems = latest.groups[group]?.items.orEmpty()
            val mergedItems = (currentItems + nextBatch.items).distinctBy { it.key }
            val nextGroups = latest.groups.toMutableMap()
            nextGroups[group] = nextBatch.copy(
                items = mergedItems,
                totalCount = maxOf(nextBatch.totalCount, mergedItems.size),
                isLoadingMore = false
            )
            _appSearchState.value = latest.copy(groups = nextGroups)
        }
    }

    fun prepareQBankJumpFromSearch(target: AppSearchTarget.QBank): Boolean {
        val active = _activeBlockState.value
        if (active != null && active.mode == BlockMode.TEST && !active.isSubmitted) {
            val idxInActive = active.questionIds.indexOf(target.vignetteId)
            return if (idxInActive >= 0) {
                goToBlockQuestion(idxInActive)
                true
            } else {
                _searchNavigationNotice.value =
                    "Active Test Mode block in progress. Submit or pause it before opening other QBank items."
                false
            }
        }
        val paused = resumableTestBlock.value
        if (paused != null && paused.mode == BlockMode.TEST && !paused.isSubmitted) {
            val idxInPaused = paused.questionIds.indexOf(target.vignetteId)
            if (idxInPaused >= 0) {
                resumeSavedBlock(TestSessionEngine.moveToQuestion(paused, idxInPaused))
                return true
            }
        }
        _selectedSubjectFilter.value = SubjectTrack.entries.find { it.id == target.subjectTrackId }
        _pendingQBankTargetId.value = target.vignetteId
        return true
    }

    fun clearPendingQBankTarget() {
        _pendingQBankTargetId.value = null
    }

    fun requestNotebookNoteJump(target: AppSearchTarget.NotebookNote) {
        if (target.sourceDocumentId.isNotBlank()) {
            _pendingLibraryNoteTargetId.value = target.noteId
        } else {
            _pendingNotebookTarget.value = target.notebookId to target.noteId
        }
    }

    fun clearPendingNotebookTarget() {
        _pendingNotebookTarget.value = null
    }

    fun clearPendingLibraryNoteTarget() {
        _pendingLibraryNoteTargetId.value = null
    }

    fun requestAnkiCardJump(target: AppSearchTarget.AnkiCard) {
        _pendingAnkiTarget.value = target
    }

    fun clearPendingAnkiTarget() {
        _pendingAnkiTarget.value = null
    }

    fun requestTutorMessageJump(messageId: Long) {
        _pendingTutorTargetMessageId.value = messageId
    }

    fun clearPendingTutorTarget() {
        _pendingTutorTargetMessageId.value = null
    }

    fun clearSearchNavigationNotice() {
        _searchNavigationNotice.value = null
    }

    fun rebuildSearchIndex() {
        if (_searchIndexRebuildState.value is SearchIndexRebuildState.Rebuilding) return
        viewModelScope.launch {
            _searchIndexRebuildState.value = SearchIndexRebuildState.Rebuilding
            try {
                sessionPrepared.await()
                val indexedCount = repository.rebuildSearchIndex()
                _searchIndexRebuildState.value = SearchIndexRebuildState.Completed(indexedCount)
                val activeQuery = _appSearchState.value.query
                if (AppSearchEngine.normalizeQuery(activeQuery).isNotEmpty()) {
                    executeAppWideSearch(activeQuery)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Search index rebuild failed", e)
                _searchIndexRebuildState.value = SearchIndexRebuildState.Error(
                    e.localizedMessage ?: "Failed to rebuild search index."
                )
            }
        }
    }

    // --- Phase 4: Local JSON Question Bank Import & Clinician Verification ---

    fun clearQuestionImportReport() {
        _questionImportReport.value = null
    }

    fun markVignetteClinicianVerified(vignetteId: String, verifiedBy: String) {
        val cleanName = verifiedBy.trim()
        if (cleanName.isEmpty()) return
        viewModelScope.launch {
            repository.markVignetteClinicianVerified(vignetteId = vignetteId, verifiedBy = cleanName)
        }
    }

    fun importQuestionJsonRaw(fileName: String, rawJson: String) {
        if (_questionImportBusy.value) return
        viewModelScope.launch {
            _questionImportBusy.value = true
            try {
                sessionPrepared.await()
                val report = repository.importQuestionJsonBatch(fileName = fileName, rawJson = rawJson)
                _questionImportReport.value = report
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed importing question JSON batch", e)
                _questionImportReport.value = QuestionBatchImportReport(
                    fileName = fileName,
                    totalItemsInFile = 0,
                    importedCount = 0,
                    replacedCount = 0,
                    skippedCount = 0,
                    rejected = emptyList(),
                    fatalError = e.localizedMessage ?: "Failed to import JSON question file."
                )
            } finally {
                _questionImportBusy.value = false
            }
        }
    }

    fun importQuestionJsonFromUri(uri: Uri) {
        if (_questionImportBusy.value) return
        viewModelScope.launch {
            _questionImportBusy.value = true
            var resolvedName = "questions.json"
            try {
                sessionPrepared.await()
                val (fileName, rawJson, readError) = withContext(Dispatchers.IO) {
                    var displayName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "questions.json"
                    var declaredSize = -1L
                    appContext.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIdx >= 0) {
                                cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                                    displayName = it
                                }
                            }
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                declaredSize = cursor.getLong(sizeIdx)
                            }
                        }
                    }

                    val maxBytes = 20L * 1024L * 1024L
                    if (declaredSize > maxBytes) {
                        return@withContext Triple(
                            displayName,
                            "",
                            "JSON file is too large (${declaredSize / (1024 * 1024)} MB). Split into batches of 100 items or fewer."
                        )
                    }

                    val inputStream = appContext.contentResolver.openInputStream(uri)
                        ?: return@withContext Triple(displayName, "", "Could not open the selected file.")
                    val text = inputStream.use { stream ->
                        val bytes = stream.readNBytes(maxBytes.toInt() + 1)
                        if (bytes.size > maxBytes.toInt()) {
                            return@withContext Triple(
                                displayName,
                                "",
                                "JSON file exceeds the 20 MB safety limit. Split into batches of 100 items or fewer."
                            )
                        }
                        bytes.toString(Charsets.UTF_8)
                    }
                    Triple(displayName, text, null)
                }
                resolvedName = fileName

                if (readError != null) {
                    _questionImportReport.value = QuestionBatchImportReport(
                        fileName = resolvedName,
                        totalItemsInFile = 0,
                        importedCount = 0,
                        replacedCount = 0,
                        skippedCount = 0,
                        rejected = emptyList(),
                        fatalError = readError
                    )
                } else {
                    val report = repository.importQuestionJsonBatch(fileName = resolvedName, rawJson = rawJson)
                    _questionImportReport.value = report
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed importing question JSON from URI", e)
                _questionImportReport.value = QuestionBatchImportReport(
                    fileName = resolvedName,
                    totalItemsInFile = 0,
                    importedCount = 0,
                    replacedCount = 0,
                    skippedCount = 0,
                    rejected = emptyList(),
                    fatalError = e.localizedMessage ?: "Failed to read selected JSON file."
                )
            } finally {
                _questionImportBusy.value = false
            }
        }
    }
}
