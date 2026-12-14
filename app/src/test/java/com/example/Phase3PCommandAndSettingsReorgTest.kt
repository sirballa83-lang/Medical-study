package com.example

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SeedNotebookData
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.VignetteEntity
import com.example.data.model.ExamTrack
import com.example.data.model.PlannerExamTarget
import com.example.data.model.SearchIndexRebuildState
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectDailyGoal
import com.example.data.model.SubjectTrack
import com.example.data.model.WeekdaySlot
import com.example.ui.AiTaskState
import com.example.ui.CloudSyncState
import com.example.ui.screens.CommandHubScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.screens.ResourcesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MedMasteryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3PCommandAndSettingsReorgTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `home screen shows strictly sections a through f in order and excludes moved items`() {
        var plannerClicks = 0
        var searchClicks = 0
        var tutorClicks = 0
        val sampleVignettes = listOf(
            VignetteEntity(
                id = "v_im_1",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                examTracksCsv = ExamTrack.ERMP_2027.label,
                confidenceTag = "High-Yield",
                title = "Sample IM",
                clinicalVignette = "Patient with chest pain",
                optionA = "ECG",
                optionB = "CT",
                optionC = "MRI",
                optionD = "Echo",
                optionE = "Discharge",
                correctOption = "A",
                phase1ProbeHint = "",
                phase2DeductiveChain = "",
                phase3DistractorAudit = "",
                phase4RevisionRows = "",
                phase5SynapseLink = "",
                ethiopianVsInternational = "",
                similarConceptFollowup = ""
            )
        )

        composeRule.setContent {
            MedMasteryTheme {
                CommandHubScreen(
                    selectedExamTrack = ExamTrack.ERMP_2027,
                    plannerState = StudyPlannerState(isExamDateSet = false),
                    vignettes = sampleVignettes,
                    attempts = emptyList(),
                    ankiCards = emptyList(),
                    onSelectExamTrack = {},
                    onOpenSubjectQBank = {},
                    onNavigateTutor = { tutorClicks++ },
                    onNavigatePlanner = { plannerClicks++ },
                    onNavigateSearch = { searchClicks++ }
                )
            }
        }

        // a. Header + exam track selector
        composeRule.onNodeWithTag("home_header_card").assertIsDisplayed()
        composeRule.onNodeWithText("Med Mastery Pro").assertIsDisplayed()
        composeRule.onNodeWithTag("exam_chip_ermp_2027").assertIsDisplayed()

        // b. Search bar
        composeRule.onNodeWithTag("dash_search_card").performScrollTo().assertIsDisplayed()

        // c. Today's plan (no exam date set -> "Set an exam date")
        composeRule.onNodeWithTag("dash_todays_plan_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Set an exam date").assertIsDisplayed()
        composeRule.onNodeWithTag("dash_open_planner_button").performClick()
        assertEquals(1, plannerClicks)

        // d. 10 Subject Mastery grid with live Room counts
        composeRule.onNodeWithTag("command_hub_list")
            .performScrollToNode(hasTestTag("subject_tile_internal_medicine"))
        composeRule.onNodeWithTag("subject_tile_internal_medicine").assertIsDisplayed()
        composeRule.onNodeWithText("0/1 mastered").assertIsDisplayed()

        // e. Socratic AI Tutor shortcut
        composeRule.onNodeWithTag("command_hub_list")
            .performScrollToNode(hasTestTag("dash_socratic_tutor_card"))
        composeRule.onNodeWithTag("dash_socratic_tutor_card").performClick()
        assertEquals(1, tutorClicks)

        // f. External Research & Guideline Portals section
        composeRule.onNodeWithTag("command_hub_list")
            .performScrollToNode(hasTestTag("external_link_g_who"))
        composeRule.onNodeWithTag("external_link_g_who").assertIsDisplayed()

        // Removed sections must NOT exist anywhere on Home
        composeRule.onNodeWithText("Internal Guidelines & ERMP Archive").assertDoesNotExist()
        composeRule.onNodeWithTag("dash_notebooks_card").assertDoesNotExist()
        composeRule.onNodeWithTag("dash_qbank_card").assertDoesNotExist()
        composeRule.onNodeWithTag("dash_anki_card").assertDoesNotExist()
        composeRule.onNodeWithTag("dash_library_card").assertDoesNotExist()
        composeRule.onNodeWithTag("dash_wrong_answers_card").assertDoesNotExist()
        composeRule.onNodeWithTag("dash_progress_card").assertDoesNotExist()
        composeRule.onNodeWithTag("dash_resources_card").assertDoesNotExist()
        composeRule.onNodeWithTag("rebuild_search_index_button").assertDoesNotExist()
        composeRule.onNodeWithTag("remove_imported_knowledge_link").assertDoesNotExist()
        composeRule.onNodeWithTag("guest_mode_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("account_cloud_sync_card").assertDoesNotExist()
        composeRule.onNodeWithTag("app_check_debug_card").assertDoesNotExist()
    }

    @Test
    fun `todays plan card shows next scheduled task when exam date is set`() {
        val today = WeekdaySlot.today()
        val futureMillis = StudyPlannerState.utcTodayStartMillis() + 30L * 24L * 60L * 60L * 1000L
        val schedule = WeekdaySlot.entries.associate { slot ->
            slot.calendarDay to SubjectTrack.entries.associate { subject ->
                val enabled = (slot == today && subject == SubjectTrack.SURGERY)
                subject.id to SubjectDailyGoal(
                    enabled = enabled,
                    questionsGoal = 20,
                    ankiCardsGoal = 30
                )
            }
        }
        val state = StudyPlannerState(
            examTarget = PlannerExamTarget.USMLE_STEP_2_CK,
            examDateMillis = futureMillis,
            isExamDateSet = true,
            weeklySchedule = schedule
        )

        val task = state.computeNextTask(todaySlot = today)
        assertNotNull(task)
        assertEquals(SubjectTrack.SURGERY, task!!.subject)
        assertEquals(20, task.questionsGoal)
        assertEquals(30, task.ankiCardsGoal)

        composeRule.setContent {
            MedMasteryTheme {
                CommandHubScreen(
                    selectedExamTrack = ExamTrack.USMLE_STEP_3,
                    plannerState = state,
                    vignettes = emptyList(),
                    attempts = emptyList(),
                    ankiCards = emptyList(),
                    onSelectExamTrack = {},
                    onOpenSubjectQBank = {},
                    onNavigateTutor = {},
                    onNavigatePlanner = {},
                    onNavigateSearch = {}
                )
            }
        }

        composeRule.onNodeWithTag("dash_todays_plan_task_text").assertIsDisplayed()
        composeRule.onNodeWithText("Next today: Surgery · 20 Qs · 30 Anki cards").assertIsDisplayed()
        composeRule.onNodeWithText("Set an exam date").assertDoesNotExist()
    }

    @Test
    fun `study preferences store keeps isExamDateSet false until exam date is explicitly saved`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE)
            .edit().clear().commit()

        val store = StudyPreferencesStore(context)
        assertFalse(store.plannerState.value.isExamDateSet)
        assertNull(store.plannerState.value.computeNextTask())

        val chosenDate = Calendar.getInstance().timeInMillis + 45L * 24L * 60L * 60L * 1000L
        store.setExamDateMillis(chosenDate)
        assertTrue(store.plannerState.value.isExamDateSet)
        assertNotNull(store.plannerState.value.computeNextTask())

        val reloaded = StudyPreferencesStore(context)
        assertTrue(reloaded.plannerState.value.isExamDateSet)
        assertEquals(chosenDate, reloaded.plannerState.value.examDateMillis)
    }

    @Test
    fun `notebooks tab shows top controls, live DB counts without typed batches, and NotebookLM link on each card`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val prefsStore = StudyPreferencesStore(context)
        val firstSpec = SeedNotebookData.notebookSpecs.first()
        val sampleNotes = listOf(
            NotebookNoteEntity(
                id = "note_1",
                notebookId = firstSpec.id,
                subjectTrackId = firstSpec.subjectTrack.id,
                title = "Cardio Note",
                speakerFaculty = "Faculty",
                examFocus = "Step 3",
                primaryTopics = "HF",
                auditFlag = "",
                confidenceTag = "HIGH",
                cleanedMarkdown = "GDMT",
                auditCorrectionNote = "",
                isBookmarked = true
            ),
            NotebookNoteEntity(
                id = "note_2",
                notebookId = firstSpec.id,
                subjectTrackId = firstSpec.subjectTrack.id,
                title = "Neuro Note",
                speakerFaculty = "Faculty",
                examFocus = "Step 3",
                primaryTopics = "Stroke",
                auditFlag = "",
                confidenceTag = "HIGH",
                cleanedMarkdown = "Alteplase",
                auditCorrectionNote = "",
                isBookmarked = false
            )
        )

        composeRule.setContent {
            val links by prefsStore.notebookLmLinks.collectAsState()
            MedMasteryTheme {
                KnowledgeHubScreen(
                    notes = sampleNotes,
                    verifiedKeys = emptySet(),
                    transcriptState = AiTaskState.Idle,
                    onToggleBookmark = {},
                    onToggleVerified = { _, _ -> },
                    onCleanAndSaveTranscript = { _, _, _ -> },
                    onClearTranscriptBanner = {},
                    notebookLmLinks = links,
                    onUpdateNotebookLmLink = prefsStore::setNotebookLmLink
                )
            }
        }

        // Top controls visible at top of Notebooks tab
        composeRule.onNodeWithTag("notebook_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("import_knowledge_json_button").assertIsDisplayed()
        composeRule.onNodeWithTag("notebooks_delete_imported_button").assertIsDisplayed()
        composeRule.onNodeWithText("13 Specialty Knowledge Notebooks").assertDoesNotExist()
        composeRule.onNodeWithText("Specialty Knowledge Notebooks").assertIsDisplayed()

        // First notebook shows live DB note count & NO typed batch count
        composeRule.onNodeWithTag("notebooks_list")
            .performScrollToNode(hasTestTag("notebook_card_${firstSpec.id}"))
        composeRule.onNodeWithTag("notebook_count_badge_${firstSpec.id}", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("2 notes · 1 saved", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNode(hasText("B1:", substring = true), useUnmergedTree = true).assertDoesNotExist()

        // NotebookLM input and Open button exist on the card and persist URL
        composeRule.onNodeWithTag("notebooklm_open_${firstSpec.id}")
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag("notebooklm_input_${firstSpec.id}")
            .performScrollTo()
            .performTextReplacement("https://notebooklm.google.com/notebook/abc-123")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notebooklm_open_${firstSpec.id}").assertIsEnabled()

        val persisted = StudyPreferencesStore(context).notebookLmLinks.value[firstSpec.id]
        assertEquals("https://notebooklm.google.com/notebook/abc-123", persisted)

        // Last notebook (13th) is also present in Notebooks tab with its NotebookLM field
        val lastSpec = SeedNotebookData.notebookSpecs.last()
        composeRule.onNodeWithTag("notebooks_list")
            .performScrollToNode(hasTestTag("notebook_card_${lastSpec.id}"))
        composeRule.onNodeWithTag("notebooklm_input_${lastSpec.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("notebooklm_open_${lastSpec.id}").assertIsDisplayed()
    }

    @Test
    fun `resources screen no longer duplicates the 13 NotebookLM notebook cards`() {
        composeRule.setContent {
            MedMasteryTheme {
                ResourcesScreen()
            }
        }
        composeRule.onNodeWithText("My NotebookLM notebooks").assertDoesNotExist()
        composeRule.onNodeWithTag("notebooklm_card_01_IM_Cardio_Pulm_CritCare_Neuro").assertDoesNotExist()
    }

    @Test
    fun `settings screen shows all 4 sections when debug and hides Developer section when non-debug`() {
        composeRule.setContent {
            MedMasteryTheme {
                SettingsScreen(
                    userDisplayName = "Dr. A",
                    userEmail = "dra@example.com",
                    cloudSyncState = CloudSyncState.Synced("Dr. A", "dra@example.com"),
                    onSignIn = {},
                    onSignOut = {},
                    vignetteCount = 42,
                    notebookNoteCount = 15,
                    ankiCardCount = 19,
                    libraryDocumentCount = 3,
                    importedNotesCount = 0,
                    importedCardsCount = 0,
                    deleteImportedState = RemoveImportedKnowledgeDialogState.Closed,
                    lastImportedRemoval = null,
                    onOpenDeleteImportedItems = {},
                    onConfirmDeleteImportedItems = {},
                    onDismissDeleteImportedItems = {},
                    searchIndexRebuildState = SearchIndexRebuildState.Idle,
                    onRebuildSearchIndex = {},
                    isDebugBuild = true
                )
            }
        }

        composeRule.onNodeWithTag("settings_section_account").assertIsDisplayed()
        composeRule.onNodeWithTag("sign_out_button").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_section_about_content"))
        composeRule.onNodeWithTag("settings_about_db_counts").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Database totals: 42 QBank cases · 15 notebook notes · 19 Anki cards · 3 library files"
        ).assertIsDisplayed()
        // Typed counts from SeedNotebookData must not appear
        composeRule.onNode(hasText("1,407", substring = true)).assertDoesNotExist()
        composeRule.onNode(hasText("1,417", substring = true)).assertDoesNotExist()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_section_maintenance"))
        composeRule.onNodeWithTag("rebuild_search_index_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_delete_imported_button").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_section_developer"))
        composeRule.onNodeWithTag("app_check_debug_card").assertIsDisplayed()
    }

    @Test
    fun `settings screen hides Developer section when not a debug build`() {
        composeRule.setContent {
            MedMasteryTheme {
                SettingsScreen(
                    userDisplayName = "Guest",
                    userEmail = "",
                    cloudSyncState = CloudSyncState.Guest,
                    onSignIn = {},
                    onSignOut = {},
                    vignetteCount = 0,
                    notebookNoteCount = 0,
                    ankiCardCount = 0,
                    libraryDocumentCount = 0,
                    importedNotesCount = 0,
                    importedCardsCount = 0,
                    deleteImportedState = RemoveImportedKnowledgeDialogState.Closed,
                    lastImportedRemoval = null,
                    onOpenDeleteImportedItems = {},
                    onConfirmDeleteImportedItems = {},
                    onDismissDeleteImportedItems = {},
                    searchIndexRebuildState = SearchIndexRebuildState.Idle,
                    onRebuildSearchIndex = {},
                    isDebugBuild = false
                )
            }
        }

        composeRule.onNodeWithTag("settings_section_account").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_section_developer").assertDoesNotExist()
        composeRule.onNodeWithTag("app_check_debug_card").assertDoesNotExist()
    }

    @Test
    fun `top bar shows Library, Wrong answers, Progress, Settings and bottom bar keeps 5 tabs in order`() {
        val navigatedRoutes = mutableListOf<String>()
        composeRule.setContent {
            MedMasteryTheme {
                androidx.compose.foundation.layout.Column {
                    MedMasteryPhoneTopBar(
                        currentRoute = AppDestination.Command.route,
                        onNavigate = { navigatedRoutes.add(it) }
                    )
                    MedMasteryPhoneBottomBar(
                        currentRoute = AppDestination.Command.route,
                        onNavigate = { navigatedRoutes.add(it) }
                    )
                }
            }
        }

        // Top bar has Library, Wrong answers, Progress + Settings
        composeRule.onNodeWithTag("top_nav_library").assertIsDisplayed()
        composeRule.onNodeWithText("Library").assertIsDisplayed()
        composeRule.onNodeWithTag("top_nav_wrong_answers").assertIsDisplayed()
        composeRule.onNodeWithText("Wrong answers").assertIsDisplayed()
        composeRule.onNodeWithTag("top_nav_progress").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Progress", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("top_nav_settings").assertIsDisplayed()

        // Tapping top bar items triggers their routes
        composeRule.onNodeWithTag("top_nav_library").performClick()
        composeRule.onNodeWithTag("top_nav_wrong_answers").performClick()
        composeRule.onNodeWithTag("top_nav_progress").performScrollTo().performClick()
        composeRule.onNodeWithTag("top_nav_settings").performClick()

        // Bottom bar keeps Command, Notebooks, OnCourse, Tutor, Anki in order
        val bottomTags = listOf("nav_dashboard", "nav_notebooks", "nav_qbank", "nav_tutor", "nav_anki")
        val xs = bottomTags.map { tag ->
            composeRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().positionInRoot.x
        }
        assertEquals(xs.sorted(), xs)
        composeRule.onNodeWithText("Command").assertIsDisplayed()
        composeRule.onNodeWithText("Notebooks").assertIsDisplayed()
        composeRule.onNodeWithText("OnCourse").assertIsDisplayed()
        composeRule.onNodeWithText("Tutor").assertIsDisplayed()
        composeRule.onNodeWithText("Anki").assertIsDisplayed()

        assertEquals(
            listOf(
                AppDestination.Library.route,
                AppDestination.WrongAnswers.route,
                AppDestination.Progress.route,
                AppDestination.Settings.route
            ),
            navigatedRoutes
        )
    }
}
