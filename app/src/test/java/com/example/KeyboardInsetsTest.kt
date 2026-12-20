package com.example

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.model.AppSearchUiState
import com.example.data.model.ExamTrack
import com.example.data.model.SubjectTrack
import com.example.ui.AiTaskState
import com.example.ui.components.EditLibraryNoteDialog
import com.example.ui.components.isImeVisible
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.screens.LibraryNotesScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SocraticTutorScreen
import com.example.ui.theme.MedMasteryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class KeyboardInsetsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun dispatchImeInset(view: View, imeBottomPx: Int) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.ime(),
                Insets.of(0, 0, 0, imeBottomPx)
            )
            .build()
        composeRule.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        composeRule.waitForIdle()
    }

    @Test
    fun tutorChat_inputAndSendStayVisibleAndBottomBarHidesWithKeyboardOpen() {
        var hostView: View? = null
        var imePx = 0
        val messages = (1..12).map { i ->
            TutorMessageEntity(
                id = i.toLong(),
                role = if (i % 2 == 1) "user" else "model",
                content = "Clinical reasoning turn #$i discussing ATLS airway management and next best step.",
                modeLabel = "Socratic Grounded",
                createdAt = 1_700_000_000_000L + i * 1_000L
            )
        }

        composeRule.setContent {
            hostView = LocalView.current
            imePx = with(LocalDensity.current) { 320.dp.roundToPx() }
            MedMasteryTheme {
                val imeVisible = isImeVisible()
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("test_scaffold_root"),
                    contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
                    bottomBar = {
                        if (!imeVisible) {
                            MedMasteryPhoneBottomBar(
                                currentRoute = AppDestination.Tutor.route,
                                onNavigate = {}
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        SocraticTutorScreen(
                            messages = messages,
                            verifiedKeys = emptySet(),
                            tutorState = AiTaskState.Idle,
                            selectedExamTrack = ExamTrack.ERMP_2027,
                            onSendPrompt = { _, _, _, _ -> },
                            onToggleVerified = { _, _ -> },
                            onClearChat = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Before keyboard opens, bottom navigation bar is visible
        composeRule.onNodeWithTag("phone_bottom_bar").assertIsDisplayed()
        val inputBottomBefore = composeRule.onNodeWithTag("tutor_message_input").getBoundsInRoot().bottom

        // Open keyboard (320dp IME inset) and focus input
        dispatchImeInset(hostView!!, imePx)
        composeRule.onNodeWithTag("tutor_message_input").performClick()
        composeRule.waitForIdle()

        // Bottom bar hides while typing; input and send button stay visible above keyboard
        assertEquals(0, composeRule.onAllNodesWithTag("phone_bottom_bar").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("tutor_message_input").assertIsDisplayed()
        composeRule.onNodeWithTag("tutor_send_button").assertIsDisplayed()

        val inputBottomAfter = composeRule.onNodeWithTag("tutor_message_input").getBoundsInRoot().bottom
        val sendBottomAfter = composeRule.onNodeWithTag("tutor_send_button").getBoundsInRoot().bottom
        assertTrue(
            "Tutor input should move above IME (before=$inputBottomBefore, after=$inputBottomAfter)",
            inputBottomAfter < inputBottomBefore
        )
        assertTrue(
            "Tutor send button should move above IME (before=$inputBottomBefore, sendAfter=$sendBottomAfter)",
            sendBottomAfter < inputBottomBefore
        )
    }

    @Test
    fun searchField_staysVisibleWithKeyboardOpen() {
        var hostView: View? = null
        var imePx = 0

        composeRule.setContent {
            hostView = LocalView.current
            imePx = with(LocalDensity.current) { 320.dp.roundToPx() }
            MedMasteryTheme {
                val imeVisible = isImeVisible()
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
                    bottomBar = {
                        if (!imeVisible) {
                            MedMasteryPhoneBottomBar(
                                currentRoute = AppDestination.Search.route,
                                onNavigate = {}
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        SearchScreen(
                            uiState = AppSearchUiState(query = "malaria"),
                            navigationNotice = null,
                            onQueryChange = {},
                            onSubmitSearch = {},
                            onLoadMoreGroup = {},
                            onResultClick = {},
                            onDismissNotice = {},
                            onBack = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        dispatchImeInset(hostView!!, imePx)
        composeRule.onNodeWithTag("app_search_input").performClick()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("phone_bottom_bar").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("app_search_input").assertIsDisplayed()
        val searchBottom = composeRule.onNodeWithTag("app_search_input").getBoundsInRoot().bottom
        assertTrue("Search field should stay above keyboard (bottom=$searchBottom)", searchBottom <= 595.dp)
    }

    @Config(sdk = [36], qualifiers = "w320dp-h470dp-mdpi")
    @Test
    fun notesEditor_inputsAndSaveButtonStayVisibleWithKeyboardOpen() {
        var hostView: View? = null
        var imePx = 0
        val sampleNote = NotebookNoteEntity(
            id = "note_ime_1",
            notebookId = "library_notes",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "Sepsis Bundle",
            speakerFaculty = "Ethiopian STG",
            examFocus = "ERMP 2027",
            primaryTopics = "Sepsis",
            auditFlag = "VERIFIED",
            confidenceTag = "HIGH",
            cleanedMarkdown = "Start empiric antibiotics promptly after blood cultures.",
            auditCorrectionNote = "",
            sourceDocumentId = "doc_1",
            sourcePage = 12,
            userComment = "Recheck lactate"
        )

        composeRule.setContent {
            hostView = LocalView.current
            imePx = with(LocalDensity.current) { 320.dp.roundToPx() }
            MedMasteryTheme {
                val imeVisible = isImeVisible()
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
                    bottomBar = {
                        if (!imeVisible) {
                            MedMasteryPhoneBottomBar(
                                currentRoute = AppDestination.Notebooks.route,
                                onNavigate = {}
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        LibraryNotesScreen(
                            notes = listOf(sampleNote),
                            documentsById = emptyMap(),
                            onBack = {},
                            onOpenDocumentPage = { _, _ -> },
                            onUpdateNote = { _, _, _ -> },
                            onDeleteNote = {},
                            onCreateAnkiCard = { _, _, _, _, _ -> }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("edit_library_note_note_ime_1").performClick()
        composeRule.waitForIdle()

        dispatchImeInset(hostView!!, imePx)
        composeRule.onNodeWithTag("edit_note_excerpt_input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("edit_note_excerpt_input").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_note_comment_input").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("edit_note_comment_input").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_edit_library_note").assertIsDisplayed()
    }

    @Test
    fun ankiCardCreator_inputAndGenerateButtonStayVisibleWithKeyboardOpen() {
        var hostView: View? = null
        var imePx = 0

        composeRule.setContent {
            hostView = LocalView.current
            imePx = with(LocalDensity.current) { 320.dp.roundToPx() }
            MedMasteryTheme {
                val imeVisible = isImeVisible()
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
                    bottomBar = {
                        if (!imeVisible) {
                            MedMasteryPhoneBottomBar(
                                currentRoute = AppDestination.Anki.route,
                                onNavigate = {}
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        AnkiStudioScreen(
                            cards = emptyList(),
                            verifiedKeys = emptySet(),
                            ankiGenState = AiTaskState.Idle,
                            onToggleMastered = {},
                            onToggleVerified = { _, _ -> },
                            onDeleteCard = {},
                            onGenerateFastAnkiPair = { _, _ -> }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        dispatchImeInset(hostView!!, imePx)
        composeRule.onNodeWithTag("anki_list")
            .performScrollToNode(hasTestTag("anki_topic_input"))
        composeRule.onNodeWithTag("anki_topic_input").performClick()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("phone_bottom_bar").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("anki_topic_input").assertIsDisplayed()
        composeRule.onNodeWithTag("generate_anki_button").assertIsDisplayed()

        val buttonBottom = composeRule.onNodeWithTag("generate_anki_button").getBoundsInRoot().bottom
        assertTrue(
            "Anki generate button should sit above keyboard (bottom=$buttonBottom)",
            buttonBottom <= 595.dp
        )
    }
}
