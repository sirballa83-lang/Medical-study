package com.example

import android.os.Bundle
import android.os.StrictMode
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.RuleFolder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.net.Uri
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.local.LibraryAskUiState
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.SendToAiUiState
import com.example.data.local.StudyPreferencesStore
import com.example.data.remote.FirestoreRepository
import com.example.data.remote.authStateFlow
import com.example.data.model.AppSearchTarget
import com.example.data.model.BlockMode
import com.example.data.model.QBankSourceFilter
import com.example.data.model.ResourceCategory
import com.example.data.model.TimerOption
import com.example.ui.MedMasteryViewModel
import com.example.ui.components.LibraryAskBottomSheet
import com.example.ui.components.SendToAiBottomSheet
import com.example.ui.components.isImeVisible
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ClinicalCalculatorsScreen
import com.example.ui.screens.CommandHubScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.screens.LibraryNotesScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PlannerScreen
import com.example.ui.screens.ProgressScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.ResourcesScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SocraticTutorScreen
import com.example.ui.screens.VignetteEngineScreen
import com.example.ui.screens.WrongAnswersScreen
import com.example.ui.screens.signOutWithCleanup
import android.content.Intent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.example.ui.screens.InAppBrowserScreen
import com.example.ui.theme.MedMasteryTheme
import com.example.ui.util.ExternalLinkOpener
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

sealed class AppDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
    val testTag: String
) {
    data object Command : AppDestination("dashboard", R.string.nav_dashboard, Icons.Default.Dashboard, "nav_dashboard")
    data object Notebooks : AppDestination("notebooks", R.string.nav_notebooks, Icons.Default.LibraryBooks, "nav_notebooks")
    data object QBank : AppDestination("oncourse_qbank", R.string.nav_qbank, Icons.Default.Quiz, "nav_qbank")
    data object Tutor : AppDestination("socratic_tutor", R.string.nav_tutor, Icons.Default.Psychology, "nav_tutor")
    data object Anki : AppDestination("anki_studio", R.string.nav_anki, Icons.Default.Style, "nav_anki")
    data object Planner : AppDestination("planner", R.string.nav_planner, Icons.Default.CalendarMonth, "nav_planner")
    data object Resources : AppDestination("resources", R.string.nav_resources, Icons.Default.Bookmarks, "nav_resources")
    data object WrongAnswers : AppDestination("wrong_answers", R.string.nav_wrong_answers, Icons.Default.RuleFolder, "nav_wrong_answers")
    data object Progress : AppDestination("progress", R.string.nav_progress, Icons.Default.BarChart, "nav_progress")
    data object Library : AppDestination("library", R.string.nav_library, Icons.Default.FolderOpen, "nav_library")
    data object Search : AppDestination("search", R.string.search_title, Icons.Default.Search, "nav_search")
    data object Calculators : AppDestination("calculators", R.string.nav_calculators, Icons.Default.Calculate, "nav_calculators")
    data object Settings : AppDestination("settings", R.string.nav_settings, Icons.Default.Settings, "nav_settings")
}

private val bottomNavItems = listOf(
    AppDestination.Command,
    AppDestination.Notebooks,
    AppDestination.QBank,
    AppDestination.Tutor,
    AppDestination.Anki
)

private val topUtilityItems = listOf(
    AppDestination.Library,
    AppDestination.WrongAnswers,
    AppDestination.Progress
)

private val railNavItems = listOf(
    AppDestination.Command,
    AppDestination.Search,
    AppDestination.Notebooks,
    AppDestination.QBank,
    AppDestination.Library,
    AppDestination.WrongAnswers,
    AppDestination.Progress,
    AppDestination.Planner,
    AppDestination.Resources,
    AppDestination.Calculators,
    AppDestination.Tutor,
    AppDestination.Anki,
    AppDestination.Settings
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectActivityLeaks()
                    .detectLeakedClosableObjects()
                    .penaltyLog()
                    .build()
            )
        }

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            MedMasteryTheme {
                MedMasteryRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}

@Composable
fun MedMasteryRoot() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    var isGuestMode by rememberSaveable { mutableStateOf(false) }
    var allowAutoSignIn by rememberSaveable { mutableStateOf(true) }

    when {
        user != null -> {
            key(user.uid) {
                MedMasteryAuthenticatedApp(
                    user = user,
                    onSignedOut = {
                        isGuestMode = false
                        allowAutoSignIn = false
                    }
                )
            }
        }
        isGuestMode -> {
            key("guest") {
                MedMasteryGuestApp(
                    onRequestSignIn = {
                        allowAutoSignIn = false
                        isGuestMode = false
                    }
                )
            }
        }
        else -> {
            AuthScreen(
                onAuthSuccess = {
                    isGuestMode = false
                },
                onContinueAsGuest = {
                    allowAutoSignIn = false
                    isGuestMode = true
                },
                allowAutoSignIn = allowAutoSignIn
            )
        }
    }
}

@Composable
fun MedMasteryGuestApp(onRequestSignIn: () -> Unit) {
    val viewModel: MedMasteryViewModel = viewModel(
        key = "guest",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val localRepo = MedRepository(MedMasteryDatabase.getInstance(app), app.applicationContext)
                val prefsStore = StudyPreferencesStore(app.applicationContext)
                MedMasteryViewModel(
                    repository = localRepo,
                    studyPrefsStore = prefsStore,
                    appContext = app.applicationContext,
                    firestoreRepository = null,
                    currentUserId = null,
                    currentUserDisplayName = "Guest",
                    currentUserEmail = ""
                )
            }
        }
    )

    MedMasteryAppShell(
        viewModel = viewModel,
        displayName = "Guest",
        email = "",
        onSignIn = onRequestSignIn,
        onSignOut = {}
    )
}

@Composable
fun MedMasteryAuthenticatedApp(
    user: FirebaseUser,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val uid = user.uid
    val displayName = user.displayName.orEmpty().ifBlank { "Med Mastery Learner" }
    val email = user.email.orEmpty()

    val viewModel: MedMasteryViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val firestoreDb = FirebaseFirestore.getInstance(databaseId)
                val localRepo = MedRepository(MedMasteryDatabase.getInstance(app), app.applicationContext)
                val prefsStore = StudyPreferencesStore(app.applicationContext)
                val firestoreRepo = FirestoreRepository(firestoreDb)
                MedMasteryViewModel(
                    repository = localRepo,
                    studyPrefsStore = prefsStore,
                    appContext = app.applicationContext,
                    firestoreRepository = firestoreRepo,
                    currentUserId = uid,
                    currentUserDisplayName = displayName,
                    currentUserEmail = email
                )
            }
        }
    )

    MedMasteryAppShell(
        viewModel = viewModel,
        displayName = displayName,
        email = email,
        onSignIn = {},
        onSignOut = {
            signOutWithCleanup(
                credentialManager = credentialManager,
                scope = scope,
                onSignOutComplete = onSignedOut
            )
        }
    )
}

@Composable
private fun MedMasteryAppShell(
    viewModel: MedMasteryViewModel,
    displayName: String,
    email: String,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.Command.route

    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val vignettes by viewModel.vignettes.collectAsStateWithLifecycle()
    val attempts by viewModel.attempts.collectAsStateWithLifecycle()
    val wrongAnswerLogs by viewModel.wrongAnswerLogs.collectAsStateWithLifecycle()
    val activeBlockState by viewModel.activeBlockState.collectAsStateWithLifecycle()
    val resumableTestBlock by viewModel.resumableTestBlock.collectAsStateWithLifecycle()
    val lastSubmittedResults by viewModel.lastSubmittedResults.collectAsStateWithLifecycle()
    val blockLaunchMessage by viewModel.blockLaunchMessage.collectAsStateWithLifecycle()
    val ankiCards by viewModel.ankiCards.collectAsStateWithLifecycle()
    val tutorMessages by viewModel.tutorMessages.collectAsStateWithLifecycle()
    val cloudSyncState by viewModel.cloudSyncState.collectAsStateWithLifecycle()

    val plannerState by viewModel.plannerState.collectAsStateWithLifecycle()
    val notebookLmLinks by viewModel.notebookLmLinks.collectAsStateWithLifecycle()
    val verifiedItemKeys by viewModel.verifiedItemKeys.collectAsStateWithLifecycle()

    val selectedExamTrack by viewModel.selectedExamTrack.collectAsStateWithLifecycle()
    val selectedSubjectFilter by viewModel.selectedSubjectFilter.collectAsStateWithLifecycle()
    val tutorState by viewModel.tutorState.collectAsStateWithLifecycle()
    val tutorDrillState by viewModel.tutorDrillState.collectAsStateWithLifecycle()
    val tutorCaseAnalysisState by viewModel.tutorCaseAnalysisState.collectAsStateWithLifecycle()
    val tutorDrillRemainingToday by viewModel.tutorDrillRemainingToday.collectAsStateWithLifecycle()
    val tutorCaseRemainingToday by viewModel.tutorCaseRemainingToday.collectAsStateWithLifecycle()
    val generatorState by viewModel.generatorState.collectAsStateWithLifecycle()
    val transcriptState by viewModel.transcriptState.collectAsStateWithLifecycle()
    val ankiGenState by viewModel.ankiGenState.collectAsStateWithLifecycle()
    val libraryDocuments by viewModel.libraryDocuments.collectAsStateWithLifecycle()
    val documentBookmarks by viewModel.documentBookmarks.collectAsStateWithLifecycle()
    val documentSummaries by viewModel.documentSummaries.collectAsStateWithLifecycle()
    val librarySummaryState by viewModel.librarySummaryState.collectAsStateWithLifecycle()
    val libraryAskState by viewModel.libraryAskState.collectAsStateWithLifecycle()
    val sendToAiState by viewModel.sendToAiState.collectAsStateWithLifecycle()
    val documentsById = remember(libraryDocuments) { libraryDocuments.associateBy { it.id } }
    val libraryImportState by viewModel.libraryImportState.collectAsStateWithLifecycle()
    val pendingPdfImportOptions by viewModel.pendingPdfImportOptions.collectAsStateWithLifecycle()
    val libraryDiskRevision by viewModel.libraryDiskRevision.collectAsStateWithLifecycle()
    val pdfSplitState by viewModel.pdfSplitState.collectAsStateWithLifecycle()
    val knowledgeImportState by viewModel.knowledgeImportState.collectAsStateWithLifecycle()
    val ankiDeckImportState by viewModel.ankiDeckImportState.collectAsStateWithLifecycle()
    val importedDeckRecords by viewModel.importedDeckRecords.collectAsStateWithLifecycle()
    val removeImportedKnowledgeState by viewModel.removeImportedKnowledgeState.collectAsStateWithLifecycle()
    val lastImportedRemoval by viewModel.lastImportedKnowledgeRemoval.collectAsStateWithLifecycle()
    val importedNotesCount = remember(notes) { notes.count { it.id.startsWith("import_") } }
    val importedCardsCount = remember(ankiCards) { ankiCards.count { it.id.startsWith("import_") } }
    val librarySearchQuery by viewModel.librarySearchQuery.collectAsStateWithLifecycle()
    val librarySearchResults by viewModel.librarySearchResults.collectAsStateWithLifecycle()
    val appSearchState by viewModel.appSearchState.collectAsStateWithLifecycle()
    val searchIndexRebuildState by viewModel.searchIndexRebuildState.collectAsStateWithLifecycle()
    val pendingQBankTargetId by viewModel.pendingQBankTargetId.collectAsStateWithLifecycle()
    val pendingNotebookTarget by viewModel.pendingNotebookTarget.collectAsStateWithLifecycle()
    val pendingLibraryNoteTargetId by viewModel.pendingLibraryNoteTargetId.collectAsStateWithLifecycle()
    val pendingAnkiTarget by viewModel.pendingAnkiTarget.collectAsStateWithLifecycle()
    val pendingTutorTargetMessageId by viewModel.pendingTutorTargetMessageId.collectAsStateWithLifecycle()
    val searchNavigationNotice by viewModel.searchNavigationNotice.collectAsStateWithLifecycle()
    val caseDetailsById by viewModel.caseDetailsById.collectAsStateWithLifecycle()
    val citationAuditsById by viewModel.citationAuditsById.collectAsStateWithLifecycle()
    val questionImportBusy by viewModel.questionImportBusy.collectAsStateWithLifecycle()
    val questionImportReport by viewModel.questionImportReport.collectAsStateWithLifecycle()
    val reviewSchedulerMode by viewModel.reviewSchedulerMode.collectAsStateWithLifecycle()
    val qbankMcqSkippedCount by viewModel.qbankMcqSkippedCount.collectAsStateWithLifecycle()
    val labUnitSystem by viewModel.labUnitSystem.collectAsStateWithLifecycle()
    val openInBrowserOnFailure by viewModel.openInBrowserOnFailure.collectAsStateWithLifecycle()
    val activeReviewScheduler by viewModel.activeReviewScheduler.collectAsStateWithLifecycle()
    val ankiSrsStatesByCardId by viewModel.ankiSrsStatesByCardId.collectAsStateWithLifecycle()
    val wrongAnswerSrsStatesByVignetteId by viewModel.wrongAnswerSrsStatesByVignetteId.collectAsStateWithLifecycle()
    val topicLeaves by viewModel.topicLeaves.collectAsStateWithLifecycle()
    val vignetteLeaves by viewModel.vignetteLeaves.collectAsStateWithLifecycle()
    val batchGenerationState by viewModel.batchGenerationState.collectAsStateWithLifecycle()
    val batchRemainingToday by viewModel.batchRemainingToday.collectAsStateWithLifecycle()
    val qbankSummaryStats by viewModel.qbankSummaryStats.collectAsStateWithLifecycle()
    val attemptsByVignetteId by viewModel.attemptsByVignetteId.collectAsStateWithLifecycle()
    val wrongLogsByVignetteId by viewModel.wrongLogsByVignetteId.collectAsStateWithLifecycle()
    val qbankSearchQuery by viewModel.qbankSearchQuery.collectAsStateWithLifecycle()
    val qbankSourceFilter by viewModel.qbankSourceFilter.collectAsStateWithLifecycle()
    val ankiUiData by viewModel.ankiUiData.collectAsStateWithLifecycle()
    val tutorCases by viewModel.filteredTutorCases.collectAsStateWithLifecycle()
    val tutorCasesSearchQuery by viewModel.tutorCasesSearchQuery.collectAsStateWithLifecycle()
    val tutorCaseSaveErrors by viewModel.tutorCaseSaveErrors.collectAsStateWithLifecycle()
    val savingTutorCaseIds by viewModel.savingTutorCaseIds.collectAsStateWithLifecycle()

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(AppDestination.Command.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val openReader: (String, Int?) -> Unit = { docId, page ->
        val encodedId = Uri.encode(docId)
        val route = if (page != null && page > 0) {
            "library_reader/$encodedId?page=$page"
        } else {
            "library_reader/$encodedId"
        }
        navController.navigate(route) {
            launchSingleTop = true
        }
    }
    val openLibraryNotes: () -> Unit = {
        navController.navigate("library_notes") {
            launchSingleTop = true
        }
    }
    val openInAppBrowser: (String) -> Unit = { url ->
        val encodedUrl = Uri.encode(url)
        navController.navigate("inAppBrowser/$encodedUrl") {
            launchSingleTop = true
        }
    }

    DisposableEffect(navController) {
        ExternalLinkOpener.setNavigator(openInAppBrowser)
        onDispose {
            ExternalLinkOpener.setNavigator(null)
        }
    }

    val activity = LocalContext.current as? ComponentActivity
    val currentIntent = activity?.intent
    LaunchedEffect(currentIntent) {
        val pendingUrl = currentIntent?.getStringExtra(ExternalLinkOpener.EXTRA_IN_APP_BROWSER_URL)
        if (!pendingUrl.isNullOrBlank()) {
            currentIntent.removeExtra(ExternalLinkOpener.EXTRA_IN_APP_BROWSER_URL)
            openInAppBrowser(pendingUrl)
        }
    }

    val isBrowserRoute = currentRoute.startsWith("inAppBrowser")

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val imeVisible = isImeVisible()

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
            topBar = {
                if (!useRail && !isBrowserRoute) {
                    MedMasteryPhoneTopBar(
                        currentRoute = currentRoute,
                        onNavigate = navigateTo
                    )
                }
            },
            bottomBar = {
                if (!useRail && !imeVisible && !isBrowserRoute) {
                    MedMasteryPhoneBottomBar(
                        currentRoute = currentRoute,
                        onNavigate = navigateTo
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !isBrowserRoute) {
                    NavigationRail {
                        railNavItems.forEach { dest ->
                            NavigationRailItem(
                                selected = currentRoute == dest.route,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = dest.icon,
                                        contentDescription = stringResource(id = dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(id = dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppDestination.Command.route,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(AppDestination.Command.route) {
                        CommandHubScreen(
                            selectedExamTrack = selectedExamTrack,
                            plannerState = plannerState,
                            vignettes = vignettes,
                            attempts = attempts,
                            ankiCards = ankiCards,
                            onSelectExamTrack = viewModel::selectExamTrack,
                            onOpenSubjectQBank = { subject ->
                                viewModel.selectSubjectFilter(subject)
                                navigateTo(AppDestination.QBank.route)
                            },
                            onNavigateTutor = { navigateTo(AppDestination.Tutor.route) },
                            onNavigatePlanner = { navigateTo(AppDestination.Planner.route) },
                            onNavigateSearch = { navigateTo(AppDestination.Search.route) },
                            onSeeAllResources = { category ->
                                navController.navigate("${AppDestination.Resources.route}?category=${category.name}") {
                                    launchSingleTop = true
                                }
                            },
                            onNavigateCalculators = { navigateTo(AppDestination.Calculators.route) }
                        )
                    }
                    composable(AppDestination.Calculators.route) {
                        ClinicalCalculatorsScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(AppDestination.Search.route) {
                        SearchScreen(
                            uiState = appSearchState,
                            navigationNotice = searchNavigationNotice,
                            onQueryChange = viewModel::updateAppSearchQuery,
                            onSubmitSearch = viewModel::submitAppWideSearch,
                            onLoadMoreGroup = viewModel::loadMoreAppSearchGroup,
                            onDismissNotice = viewModel::clearSearchNavigationNotice,
                            onBack = { navController.popBackStack() },
                            onResultClick = { item ->
                                when (val target = item.target) {
                                    is AppSearchTarget.QBank -> {
                                        if (viewModel.prepareQBankJumpFromSearch(target)) {
                                            navigateTo(AppDestination.QBank.route)
                                        }
                                    }
                                    is AppSearchTarget.NotebookNote -> {
                                        viewModel.requestNotebookNoteJump(target)
                                        if (target.sourceDocumentId.isNotBlank()) {
                                            openLibraryNotes()
                                        } else {
                                            navigateTo(AppDestination.Notebooks.route)
                                        }
                                    }
                                    is AppSearchTarget.LibraryPage -> {
                                        openReader(target.documentId, target.pageNumber)
                                    }
                                    is AppSearchTarget.AnkiCard -> {
                                        viewModel.requestAnkiCardJump(target)
                                        navigateTo(AppDestination.Anki.route)
                                    }
                                    is AppSearchTarget.TutorMessage -> {
                                        viewModel.requestTutorMessageJump(target.messageId)
                                        navigateTo(AppDestination.Tutor.route)
                                    }
                                }
                            }
                        )
                    }
                    composable(AppDestination.Library.route) {
                        val pendingLargeLibraryImport by viewModel.pendingLargeLibraryImport.collectAsStateWithLifecycle()
                        LibraryScreen(
                            documents = libraryDocuments,
                            notes = notes,
                            ankiCards = ankiCards,
                            bookmarks = documentBookmarks,
                            summaries = documentSummaries,
                            summaryUiState = librarySummaryState,
                            importState = libraryImportState,
                            searchQuery = librarySearchQuery,
                            searchResults = librarySearchResults,
                            onImportUri = viewModel::importLibraryUri,
                            onOpenDocument = openReader,
                            onOpenLibraryNotes = openLibraryNotes,
                            onRenameDocument = viewModel::renameLibraryDocument,
                            onChangeSubject = viewModel::changeLibraryDocumentSubject,
                            onDeleteDocument = viewModel::deleteLibraryDocument,
                            onOpenSummarize = viewModel::openSummarizeSetup,
                            onOpenAsk = { doc -> viewModel.openAskSheet(doc, null) },
                            onUpdateSummarizeConfig = viewModel::updateSummarizeConfig,
                            onConfirmStartSummary = viewModel::confirmAndStartSummary,
                            onContinueNextSummaryChunk = viewModel::continueNextSummaryChunk,
                            onDismissSummaryFlow = viewModel::dismissSummaryFlow,
                            onDeleteSummary = viewModel::deleteDocumentSummary,
                            onSearchQueryChange = viewModel::updateLibrarySearchQuery,
                            onDismissImportStatus = viewModel::dismissLibraryImportStatus,
                            onNavigateSearch = { navigateTo(AppDestination.Search.route) },
                            pendingLargeImport = pendingLargeLibraryImport,
                            onConfirmLargeImport = viewModel::confirmLargeLibraryImport,
                            onCancelLargeImport = viewModel::cancelLargeLibraryImport,
                            onResumeIncompleteImport = viewModel::resumeIncompleteLibraryImport,
                            onDiscardIncompleteImport = viewModel::discardIncompleteLibraryImport,
                            pendingPdfImport = pendingPdfImportOptions,
                            onSelectPdfStorageMode = viewModel::selectPdfImportStorageMode,
                            onSelectPdfQuality = viewModel::selectPdfImportQuality,
                            onConfirmPdfImport = viewModel::confirmPdfImportOptions,
                            onCancelPdfImport = viewModel::cancelPdfImportOptions,
                            onSelectLargeImportStorageMode = viewModel::selectLargeImportStorageMode,
                            onSelectLargeImportQuality = viewModel::selectLargeImportQuality,
                            libraryDiskRevision = libraryDiskRevision,
                            onDeleteOriginalPdf = viewModel::deleteOriginalPdfToSaveSpace,
                            pdfSplitState = pdfSplitState,
                            onSplitPdf = viewModel::splitLibraryPdf,
                            onDismissPdfSplit = viewModel::dismissPdfSplitState
                        )
                    }
                    composable("library_notes") {
                        LibraryNotesScreen(
                            notes = notes,
                            documentsById = documentsById,
                            onBack = { navController.popBackStack() },
                            onOpenDocumentPage = { docId, page -> openReader(docId, page) },
                            onUpdateNote = viewModel::updateLibraryNote,
                            onDeleteNote = viewModel::deleteLibraryNote,
                            onCreateAnkiCard = viewModel::createAnkiCardFromLibraryNote,
                            onSendToAi = viewModel::openSendToAi,
                            targetNoteId = pendingLibraryNoteTargetId,
                            onTargetNoteHandled = viewModel::clearPendingLibraryNoteTarget
                        )
                    }
                    composable(
                        route = "library_reader/{documentId}?page={page}",
                        arguments = listOf(
                            navArgument("documentId") { type = NavType.StringType },
                            navArgument("page") {
                                type = NavType.IntType
                                defaultValue = -1
                            }
                        )
                    ) { entry ->
                        val rawId = entry.arguments?.getString("documentId").orEmpty()
                        val docId = Uri.decode(rawId)
                        val pageArg = entry.arguments?.getInt("page")?.takeIf { it > 0 }
                        val doc = documentsById[docId]
                        val pages by remember(docId) {
                            viewModel.observeDocumentPages(docId)
                        }.collectAsStateWithLifecycle(initialValue = emptyList())
                        val docBookmarks = remember(documentBookmarks, docId) {
                            documentBookmarks.filter { it.documentId == docId }
                        }
                        val docNotes = remember(notes, docId) {
                            notes.filter { it.sourceDocumentId == docId }
                        }
                        ReaderScreen(
                            document = doc,
                            pages = pages,
                            bookmarks = docBookmarks,
                            documentNotes = docNotes,
                            documentsById = documentsById,
                            initialPageOverride = pageArg,
                            onBack = { navController.popBackStack() },
                            onUpdateLastPageRead = viewModel::updateDocumentLastPageRead,
                            onToggleBookmark = viewModel::toggleDocumentBookmark,
                            onSaveNote = viewModel::saveLibraryNote,
                            onUpdateNote = viewModel::updateLibraryNote,
                            onDeleteNote = viewModel::deleteLibraryNote,
                            onCreateAnkiCard = viewModel::createAnkiCardFromLibraryNote,
                            onOpenAsk = { doc, page -> viewModel.openAskSheet(doc, page) },
                            onSendToAi = viewModel::openSendToAi
                        )
                    }
                    composable(AppDestination.Notebooks.route) {
                        KnowledgeHubScreen(
                            notes = notes,
                            verifiedKeys = verifiedItemKeys,
                            transcriptState = transcriptState,
                            onToggleBookmark = viewModel::toggleBookmark,
                            onToggleVerified = viewModel::toggleAiItemVerified,
                            onCleanAndSaveTranscript = viewModel::cleanAndSaveTranscript,
                            onClearTranscriptBanner = viewModel::clearTranscriptBanner,
                            onOpenLibraryNotes = openLibraryNotes,
                            onSendToAi = viewModel::openSendToAi,
                            knowledgeImportState = knowledgeImportState,
                            onImportKnowledgeJsonUri = viewModel::importKnowledgeJsonUri,
                            onUpdateImportedNoteNotebook = viewModel::updateImportedNoteNotebook,
                            onUpdateImportedAnkiNotebook = viewModel::updateImportedAnkiNotebook,
                            onConfirmSaveKnowledgeImport = viewModel::confirmSaveKnowledgeImport,
                            onDismissKnowledgeImport = viewModel::dismissKnowledgeImport,
                            onMoveNoteToNotebook = viewModel::moveNoteToNotebook,
                            notebookLmLinks = notebookLmLinks,
                            onUpdateNotebookLmLink = viewModel::updateNotebookLmLink,
                            importedNotesCount = importedNotesCount,
                            importedCardsCount = importedCardsCount,
                            deleteImportedState = removeImportedKnowledgeState,
                            onOpenDeleteImportedItems = viewModel::openRemoveImportedKnowledgeDialog,
                            onConfirmDeleteImportedItems = viewModel::confirmRemoveImportedKnowledge,
                            onDismissDeleteImportedItems = viewModel::dismissRemoveImportedKnowledgeDialog,
                            onNavigateSearch = { navigateTo(AppDestination.Search.route) },
                            targetNotebookNote = pendingNotebookTarget,
                            onTargetNotebookNoteHandled = viewModel::clearPendingNotebookTarget
                        )
                    }
                    composable(AppDestination.QBank.route) {
                        VignetteEngineScreen(
                            vignettes = vignettes,
                            attempts = attempts,
                            wrongAnswerLogs = wrongAnswerLogs,
                            verifiedKeys = verifiedItemKeys,
                            selectedSubject = selectedSubjectFilter,
                            selectedExamTrack = selectedExamTrack,
                            generatorState = generatorState,
                            activeBlockState = activeBlockState,
                            activeBlockTimerState = viewModel.activeBlockTimerState,
                            resumableTestBlock = resumableTestBlock,
                            lastSubmittedResults = lastSubmittedResults,
                            blockLaunchMessage = blockLaunchMessage,
                            onSelectSubject = viewModel::selectSubjectFilter,
                            onSelectOption = viewModel::recordVignetteAttempt,
                            onToggleVerified = viewModel::toggleAiItemVerified,
                            onGenerateVignette = viewModel::generateVignette,
                            onClearGeneratorBanner = viewModel::clearGeneratorBanner,
                            onStartTestBlock = { subj, src, count, mode, timer ->
                                viewModel.startTestBlock(subj, src, count, mode, timer)
                            },
                            onResumeSavedBlock = viewModel::resumeSavedBlock,
                            onDiscardSavedBlock = viewModel::discardSavedBlock,
                            onSelectOptionInBlock = viewModel::selectOptionInBlock,
                            onToggleFlagInBlock = viewModel::toggleFlagInBlock,
                            onGoToBlockQuestion = viewModel::goToBlockQuestion,
                            onTickBlockTimer = viewModel::tickBlockTimer,
                            onPersistBlockNow = viewModel::persistActiveBlockNow,
                            onPauseActiveBlock = viewModel::pauseActiveBlockToSetup,
                            onSubmitActiveBlock = { viewModel.submitActiveBlock() },
                            onDismissBlockResults = viewModel::dismissBlockResults,
                            onTagWrongAnswer = viewModel::tagWrongAnswer,
                            onNavigateWrongAnswers = { navigateTo(AppDestination.WrongAnswers.route) },
                            onNavigateProgress = { navigateTo(AppDestination.Progress.route) },
                            onSendToAi = viewModel::openSendToAi,
                            onNavigateSearch = { navigateTo(AppDestination.Search.route) },
                            targetVignetteId = pendingQBankTargetId,
                            onTargetVignetteHandled = viewModel::clearPendingQBankTarget,
                            caseDetailsById = caseDetailsById,
                            citationAuditsById = citationAuditsById,
                            questionImportBusy = questionImportBusy,
                            questionImportReport = questionImportReport,
                            onImportQuestionJsonUri = viewModel::importQuestionJsonFromUri,
                            onDismissQuestionImportReport = viewModel::clearQuestionImportReport,
                            onMarkVignetteClinicianVerified = viewModel::markVignetteClinicianVerified,
                            labUnitSystem = labUnitSystem,
                            onSelectLabUnitSystem = viewModel::setLabUnitSystem,
                            topicLeaves = topicLeaves,
                            vignetteLeaves = vignetteLeaves,
                            batchGenerationState = batchGenerationState,
                            batchRemainingToday = batchRemainingToday,
                            onStartBatchGeneration = viewModel::startBatchGeneration,
                            onCancelBatchGeneration = viewModel::cancelBatchGeneration,
                            onDismissBatchGenerationState = viewModel::clearBatchGenerationState,
                            pagedVignettes = viewModel.qbankPagedVignettes,
                            qbankSummaryStats = qbankSummaryStats,
                            attemptsByVignetteId = attemptsByVignetteId,
                            wrongLogsByVignetteId = wrongLogsByVignetteId,
                            qbankSearchQuery = qbankSearchQuery,
                            qbankSourceFilter = qbankSourceFilter,
                            onQBankSearchQueryChange = viewModel::setQBankSearchQuery,
                            onQBankSourceFilterChange = viewModel::setQBankSourceFilter,
                            onResetQBankFilters = viewModel::resetQBankFilters
                        )
                    }
                    composable(AppDestination.WrongAnswers.route) {
                        WrongAnswersScreen(
                            wrongAnswerLogs = wrongAnswerLogs,
                            vignettes = vignettes,
                            onRedoMissedBlock = { missedIds ->
                                val started = viewModel.startTestBlock(
                                    subjectFilter = null,
                                    sourceFilter = QBankSourceFilter.ALL,
                                    questionCount = missedIds.size,
                                    mode = BlockMode.TEST,
                                    timerOption = TimerOption.SEC_60,
                                    specificQuestionIds = missedIds
                                )
                                if (started) {
                                    navigateTo(AppDestination.QBank.route)
                                }
                            },
                            onTagWrongAnswer = viewModel::tagWrongAnswer,
                            onDeleteLog = viewModel::deleteWrongAnswerLog,
                            onSendToAi = viewModel::openSendToAi,
                            reviewScheduler = activeReviewScheduler,
                            srsStatesByVignetteId = wrongAnswerSrsStatesByVignetteId,
                            onReviewWrongAnswerWithScheduler = viewModel::reviewWrongAnswerWithScheduler
                        )
                    }
                    composable(AppDestination.Progress.route) {
                        ProgressScreen(
                            vignettes = vignettes,
                            attempts = attempts,
                            wrongAnswerLogs = wrongAnswerLogs,
                            onDrillSubject = { subject ->
                                viewModel.selectSubjectFilter(subject)
                                navigateTo(AppDestination.QBank.route)
                            }
                        )
                    }
                    composable(AppDestination.Planner.route) {
                        PlannerScreen(
                            plannerState = plannerState,
                            vignettes = vignettes,
                            attempts = attempts,
                            ankiCards = ankiCards,
                            onSelectExamTarget = viewModel::selectPlannerExamTarget,
                            onUpdateExamDate = viewModel::updatePlannerExamDate,
                            onUpdateSubjectDailyGoal = viewModel::updateSubjectDailyGoal,
                            onUpdateReminderSettings = viewModel::updateReminderSettings,
                            onOpenSubjectQBank = { subject ->
                                viewModel.selectSubjectFilter(subject)
                                navigateTo(AppDestination.QBank.route)
                            }
                        )
                    }
                    composable(
                        route = "${AppDestination.Resources.route}?category={category}",
                        arguments = listOf(
                            navArgument("category") {
                                type = NavType.StringType
                                defaultValue = ""
                            }
                        )
                    ) { entry ->
                        val rawCategory = entry.arguments?.getString("category").orEmpty()
                        val initialCategory = ResourceCategory.entries.find { it.name == rawCategory }
                        ResourcesScreen(
                            initialCategory = initialCategory,
                            onBack = if (navController.previousBackStackEntry != null) {
                                { navController.popBackStack() }
                            } else {
                                null
                            }
                        )
                    }
                    composable(AppDestination.Tutor.route) {
                        SocraticTutorScreen(
                            messages = tutorMessages,
                            verifiedKeys = verifiedItemKeys,
                            tutorState = tutorState,
                            selectedExamTrack = selectedExamTrack,
                            onSendPrompt = viewModel::sendTutorPrompt,
                            onToggleVerified = viewModel::toggleAiItemVerified,
                            onClearChat = viewModel::clearTutorChat,
                            onNavigateSearch = { navigateTo(AppDestination.Search.route) },
                            targetMessageId = pendingTutorTargetMessageId,
                            onTargetMessageHandled = viewModel::clearPendingTutorTarget,
                            drillState = tutorDrillState,
                            caseAnalysisState = tutorCaseAnalysisState,
                            drillRemainingToday = tutorDrillRemainingToday,
                            caseRemainingToday = tutorCaseRemainingToday,
                            isTestBlockActive = com.example.data.model.TutorAntiSpoilerGuard.isTestBlockActive(activeBlockState),
                            onStartOrNextDrill = viewModel::startOrNextSocraticDrill,
                            onSelectDrillOption = { letter -> viewModel.selectSocraticDrillOption(letter) },
                            onAnalyzeCase = viewModel::analyzeTutorCase,
                            tutorCases = tutorCases,
                            tutorCasesSearchQuery = tutorCasesSearchQuery,
                            tutorCaseSaveErrors = tutorCaseSaveErrors,
                            savingTutorCaseIds = savingTutorCaseIds,
                            onTutorCasesSearchQueryChange = viewModel::updateTutorCasesSearchQuery,
                            onSaveTutorCaseToQBank = viewModel::saveTutorCaseToQBank,
                            onDeleteTutorCase = viewModel::deleteTutorCase
                        )
                    }
                    composable(AppDestination.Anki.route) {
                        AnkiStudioScreen(
                            cards = ankiCards,
                            documentsById = documentsById,
                            verifiedKeys = verifiedItemKeys,
                            ankiGenState = ankiGenState,
                            onToggleMastered = viewModel::toggleAnkiMastered,
                            onToggleVerified = viewModel::toggleAiItemVerified,
                            onDeleteCard = viewModel::deleteAnkiCard,
                            onGenerateFastAnkiPair = viewModel::generateFastAnkiPair,
                            onSendToAi = viewModel::openSendToAi,
                            importedNotesCount = importedNotesCount,
                            importedCardsCount = importedCardsCount,
                            deleteImportedState = removeImportedKnowledgeState,
                            onOpenDeleteImportedItems = viewModel::openRemoveImportedKnowledgeDialog,
                            onConfirmDeleteImportedItems = viewModel::confirmRemoveImportedKnowledge,
                            onDismissDeleteImportedItems = viewModel::dismissRemoveImportedKnowledgeDialog,
                            deckImportState = ankiDeckImportState,
                            importedDeckRecords = importedDeckRecords,
                            onImportDeckUri = viewModel::prepareAnkiDeckImport,
                            onConfirmDeckImportOptions = viewModel::confirmAnkiDeckImportOptions,
                            onReportDeckImportError = { stage, exact ->
                                viewModel.reportAnkiDeckImportError(stage, exact)
                            },
                            onConfirmSaveDeckImport = viewModel::confirmSaveAnkiDeckImport,
                            onCancelDeckImport = viewModel::cancelAnkiDeckImport,
                            onDismissDeckImport = viewModel::dismissAnkiDeckImport,
                            onDeleteDeck = viewModel::deleteImportedAnkiDeck,
                            onNavigateSearch = { navigateTo(AppDestination.Search.route) },
                            targetCard = pendingAnkiTarget,
                            onTargetCardHandled = viewModel::clearPendingAnkiTarget,
                            reviewScheduler = activeReviewScheduler,
                            srsStatesByCardId = ankiSrsStatesByCardId,
                            onReviewCardWithScheduler = viewModel::reviewAnkiCardWithScheduler,
                            uiData = ankiUiData
                        )
                    }
                    composable(AppDestination.Settings.route) {
                        SettingsScreen(
                            userDisplayName = displayName,
                            userEmail = email,
                            cloudSyncState = cloudSyncState,
                            onSignIn = onSignIn,
                            onSignOut = onSignOut,
                            vignetteCount = vignettes.size,
                            notebookNoteCount = notes.count { it.sourceDocumentId.isBlank() },
                            ankiCardCount = ankiCards.size,
                            libraryDocumentCount = libraryDocuments.size,
                            importedNotesCount = importedNotesCount,
                            importedCardsCount = importedCardsCount,
                            deleteImportedState = removeImportedKnowledgeState,
                            lastImportedRemoval = lastImportedRemoval,
                            onOpenDeleteImportedItems = viewModel::openRemoveImportedKnowledgeDialog,
                            onConfirmDeleteImportedItems = viewModel::confirmRemoveImportedKnowledge,
                            onDismissDeleteImportedItems = viewModel::dismissRemoveImportedKnowledgeDialog,
                            searchIndexRebuildState = searchIndexRebuildState,
                            onRebuildSearchIndex = viewModel::rebuildSearchIndex,
                            reviewSchedulerMode = reviewSchedulerMode,
                            onSelectReviewSchedulerMode = viewModel::setReviewSchedulerMode,
                            qbankMcqSkippedCount = qbankMcqSkippedCount,
                            openInBrowserOnFailure = openInBrowserOnFailure,
                            onToggleOpenInBrowserOnFailure = viewModel::setOpenInBrowserOnFailure
                        )
                    }
                    composable(
                        route = "inAppBrowser/{url}",
                        arguments = listOf(
                            navArgument("url") { type = NavType.StringType }
                        )
                    ) { entry ->
                        val rawUrl = entry.arguments?.getString("url").orEmpty()
                        val decodedUrl = Uri.decode(rawUrl)
                        InAppBrowserScreen(
                            initialUrl = decodedUrl,
                            onClose = { navController.popBackStack() },
                            openInBrowserOnFailure = openInBrowserOnFailure
                        )
                    }
                    composable(
                        route = "inAppBrowser?url={url}",
                        arguments = listOf(
                            navArgument("url") {
                                type = NavType.StringType
                                defaultValue = ""
                            }
                        )
                    ) { entry ->
                        val rawUrl = entry.arguments?.getString("url").orEmpty()
                        val decodedUrl = Uri.decode(rawUrl)
                        InAppBrowserScreen(
                            initialUrl = decodedUrl,
                            onClose = { navController.popBackStack() },
                            openInBrowserOnFailure = openInBrowserOnFailure
                        )
                    }
                }
            }
        }

        if (libraryAskState is LibraryAskUiState.Active) {
            LibraryAskBottomSheet(
                state = libraryAskState,
                onUpdateRange = viewModel::updateAskRange,
                onUpdateQuestion = viewModel::updateAskQuestionDraft,
                onToggleAllowGeneralKnowledge = viewModel::setAskAllowGeneralKnowledge,
                onRequestOrSend = viewModel::requestOrSendAskQuestion,
                onConfirmAndSend = viewModel::confirmAndSendAskQuestion,
                onCancelConfirmation = viewModel::cancelAskConfirmation,
                onSaveAnswerAsNote = viewModel::saveAskTurnAsNote,
                onDismiss = viewModel::dismissAskSheet
            )
        }

        if (sendToAiState is SendToAiUiState.Active) {
            SendToAiBottomSheet(
                state = sendToAiState,
                onSelectTemplate = viewModel::selectSendToAiTemplate,
                onUpdateCustomQuestion = viewModel::updateSendToAiCustomQuestion,
                onUpdatePreviewText = viewModel::updateSendToAiPreviewText,
                onRequestCopy = viewModel::requestSendToAiCopy,
                onRequestShare = viewModel::requestSendToAiShare,
                onConfirmPrivacyAndContinue = viewModel::confirmSendToAiPrivacyAndContinue,
                onCancelPrivacyConfirmation = viewModel::cancelSendToAiPrivacyConfirmation,
                onDismiss = viewModel::dismissSendToAiSheet
            )
        }
    }
}

@Composable
fun MedMasteryPhoneTopBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .testTag("top_utility_bar"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                topUtilityItems.forEach { utilDest ->
                    FilterChip(
                        selected = currentRoute == utilDest.route,
                        onClick = { onNavigate(utilDest.route) },
                        label = {
                            Text(
                                text = stringResource(id = utilDest.labelRes),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = utilDest.icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("top_${utilDest.testTag}")
                    )
                }
            }
            IconButton(
                onClick = { onNavigate(AppDestination.Settings.route) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("top_nav_settings")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(id = R.string.cd_settings),
                    tint = if (currentRoute == AppDestination.Settings.route) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
fun MedMasteryPhoneBottomBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationBar(
        modifier = modifier
            .imePadding()
            .testTag("phone_bottom_bar")
    ) {
        bottomNavItems.forEach { dest ->
            NavigationBarItem(
                selected = currentRoute == dest.route,
                onClick = { onNavigate(dest.route) },
                icon = {
                    Icon(
                        imageVector = dest.icon,
                        contentDescription = stringResource(id = dest.labelRes)
                    )
                },
                label = { Text(stringResource(id = dest.labelRes)) },
                modifier = Modifier.testTag(dest.testTag)
            )
        }
    }
}
