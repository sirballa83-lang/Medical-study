package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.remote.FirestoreRepository
import com.example.data.remote.authStateFlow
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CommandHubScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.screens.SocraticTutorScreen
import com.example.ui.screens.VignetteEngineScreen
import com.example.ui.screens.signOutWithCleanup
import com.example.ui.theme.MedMasteryTheme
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
}

private val navItems = listOf(
    AppDestination.Command,
    AppDestination.Notebooks,
    AppDestination.QBank,
    AppDestination.Tutor,
    AppDestination.Anki
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            MedMasteryTheme {
                MedMasteryRoot()
            }
        }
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
                MedMasteryViewModel(
                    repository = localRepo,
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
                val firestoreRepo = FirestoreRepository(firestoreDb)
                MedMasteryViewModel(
                    repository = localRepo,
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
    val ankiCards by viewModel.ankiCards.collectAsStateWithLifecycle()
    val tutorMessages by viewModel.tutorMessages.collectAsStateWithLifecycle()
    val cloudSyncState by viewModel.cloudSyncState.collectAsStateWithLifecycle()

    val selectedExamTrack by viewModel.selectedExamTrack.collectAsStateWithLifecycle()
    val selectedSubjectFilter by viewModel.selectedSubjectFilter.collectAsStateWithLifecycle()
    val tutorState by viewModel.tutorState.collectAsStateWithLifecycle()
    val generatorState by viewModel.generatorState.collectAsStateWithLifecycle()
    val transcriptState by viewModel.transcriptState.collectAsStateWithLifecycle()
    val ankiGenState by viewModel.ankiGenState.collectAsStateWithLifecycle()

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(AppDestination.Command.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        navItems.forEach { dest ->
                            NavigationBarItem(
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
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        navItems.forEach { dest ->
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
                            notes = notes,
                            vignettes = vignettes,
                            attempts = attempts,
                            ankiCards = ankiCards,
                            userDisplayName = displayName,
                            userEmail = email,
                            cloudSyncState = cloudSyncState,
                            onSignIn = onSignIn,
                            onSignOut = onSignOut,
                            onSelectExamTrack = viewModel::selectExamTrack,
                            onOpenSubjectQBank = { subject ->
                                viewModel.selectSubjectFilter(subject)
                                navigateTo(AppDestination.QBank.route)
                            },
                            onNavigateNotebooks = { navigateTo(AppDestination.Notebooks.route) },
                            onNavigateTutor = { navigateTo(AppDestination.Tutor.route) },
                            onNavigateAnki = { navigateTo(AppDestination.Anki.route) }
                        )
                    }
                    composable(AppDestination.Notebooks.route) {
                        KnowledgeHubScreen(
                            notes = notes,
                            transcriptState = transcriptState,
                            onToggleBookmark = viewModel::toggleBookmark,
                            onCleanAndSaveTranscript = viewModel::cleanAndSaveTranscript,
                            onClearTranscriptBanner = viewModel::clearTranscriptBanner
                        )
                    }
                    composable(AppDestination.QBank.route) {
                        VignetteEngineScreen(
                            vignettes = vignettes,
                            attempts = attempts,
                            selectedSubject = selectedSubjectFilter,
                            selectedExamTrack = selectedExamTrack,
                            generatorState = generatorState,
                            onSelectSubject = viewModel::selectSubjectFilter,
                            onSelectOption = viewModel::recordVignetteAttempt,
                            onGenerateVignette = viewModel::generateVignette,
                            onClearGeneratorBanner = viewModel::clearGeneratorBanner
                        )
                    }
                    composable(AppDestination.Tutor.route) {
                        SocraticTutorScreen(
                            messages = tutorMessages,
                            tutorState = tutorState,
                            selectedExamTrack = selectedExamTrack,
                            onSendPrompt = viewModel::sendTutorPrompt,
                            onClearChat = viewModel::clearTutorChat
                        )
                    }
                    composable(AppDestination.Anki.route) {
                        AnkiStudioScreen(
                            cards = ankiCards,
                            ankiGenState = ankiGenState,
                            onToggleMastered = viewModel::toggleAnkiMastered,
                            onDeleteCard = viewModel::deleteAnkiCard,
                            onGenerateFastAnkiPair = viewModel::generateFastAnkiPair
                        )
                    }
                }
            }
        }
    }
}
