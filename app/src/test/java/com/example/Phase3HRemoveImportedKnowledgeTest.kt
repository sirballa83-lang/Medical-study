package com.example

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentSummaryEntity
import com.example.data.local.KnowledgeJsonImporter
import com.example.data.local.KnowledgeJsonParseOutcome
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.RemoveImportedKnowledgeCoordinator
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.TestBlockEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.ExamTrack
import com.example.data.model.StudyPlannerState
import com.example.data.remote.ImportedKnowledgeCloudCleaner
import com.example.ui.AiTaskState
import com.example.ui.CloudSyncState
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.screens.CommandHubScreen
import com.example.ui.screens.KnowledgeHubScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3HRemoveImportedKnowledgeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeCloudCleaner : ImportedKnowledgeCloudCleaner {
        val remoteNotes = linkedSetOf<String>()
        val remoteCards = linkedSetOf<String>()
        var callCount = 0
        var lastPassedNoteIds: List<String> = emptyList()
        var lastPassedCardIds: List<String> = emptyList()

        override suspend fun deleteImportedKnowledge(
            noteIds: List<String>,
            cardIds: List<String>
        ): Result<Int> {
            callCount++
            lastPassedNoteIds = noteIds
            lastPassedCardIds = cardIds
            var deleted = 0
            val noteIt = remoteNotes.iterator()
            while (noteIt.hasNext()) {
                val id = noteIt.next()
                if (id.startsWith("import_") || id in noteIds) {
                    noteIt.remove()
                    deleted++
                }
            }
            val cardIt = remoteCards.iterator()
            while (cardIt.hasNext()) {
                val id = cardIt.next()
                if (id.startsWith("import_") || id in cardIds) {
                    cardIt.remove()
                    deleted++
                }
            }
            return Result.success(deleted)
        }
    }

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun sampleImportedJson(): String = """
        {
          "cleaned_subject_markdown_blocks": [
            {
              "block_id": "renal_01",
              "subject": "Nephrology",
              "source_url": "https://guidelines.example.org/renal",
              "markdown_content": "**Title:** Nephrotic vs Nephritic\n**Exam focus:** ERMP 2027\n**Topics:** Glomerular disease\n**Audit flag:** VERIFIED\n\n- **Minimal change disease:** Foot process effacement on EM; steroid responsive.\n- **PSGN:** Subepithelial humps and low C3."
            }
          ],
          "anki_export": {
            "cloze_cards_tsv": "{{c1::Subepithelial humps}}\tEM finding in post-streptococcal GN\trenal"
          }
        }
    """.trimIndent()

    @Test
    fun `guest removal removes only import_ notes and anki_cards while preserving user, library, and quiz data`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            repo.ensureSeeded()
            val prefsStore = StudyPreferencesStore(context)

            val parsed = (KnowledgeJsonImporter.parseJson(sampleImportedJson(), "renal.json") as KnowledgeJsonParseOutcome.Success).draft
            assertTrue(
                repo.saveImportedKnowledge(
                    notes = KnowledgeJsonImporter.toNoteEntities(parsed),
                    ankiCards = KnowledgeJsonImporter.toAnkiCardEntities(parsed)
                )
            )

            // User-created & edge-case non-"import_" rows that MUST stay
            val manualUserNote = NotebookNoteEntity(
                id = "user_manual_note_1",
                notebookId = "01_IM_Cardio_Pulm_CritCare_Neuro",
                subjectTrackId = "internal_medicine",
                title = "My Manual Note",
                speakerFaculty = "User",
                examFocus = "ERMP",
                primaryTopics = "HF",
                auditFlag = "USER",
                confidenceTag = "HIGH",
                cleanedMarkdown = "Furosemide relieves congestion.",
                auditCorrectionNote = "",
                isUserIngested = true
            )
            val trickyNonImportNote = manualUserNote.copy(
                id = "imported_note_not_json",
                title = "Tricky underscore prefix guard"
            )
            val libraryDoc = DocumentEntity(
                id = "lib_doc_1",
                title = "STG Guide",
                originalFileName = "stg.pdf",
                storedFileName = "lib_doc_1.pdf",
                mimeType = "application/pdf",
                subjectTrackId = "internal_medicine",
                pageCount = 2,
                characterCount = 500,
                fileSizeBytes = 1024L,
                hasExtractableText = true
            )
            val librarySummary = DocumentSummaryEntity(
                id = "lib_sum_1",
                documentId = "lib_doc_1",
                startPage = 1,
                endPage = 2,
                text = "Summary text"
            )
            val libraryNote = manualUserNote.copy(
                id = "lib_note_1",
                notebookId = "library_notes",
                sourceDocumentId = "lib_doc_1",
                sourcePage = 1
            )
            val manualUserCard = AnkiCardEntity(
                id = "user_manual_card_1",
                track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
                subjectTrackId = "internal_medicine",
                front = "User Front",
                back = "User Back",
                extra = "Extra",
                confidenceTag = "HIGH"
            )
            val trickyNonImportCard = manualUserCard.copy(id = "importX_card_keep")

            db.notebookNoteDao().insertAll(listOf(manualUserNote, trickyNonImportNote, libraryNote))
            db.ankiCardDao().insertAll(listOf(manualUserCard, trickyNonImportCard))
            db.documentDao().insertDocument(libraryDoc)
            db.documentSummaryDao().insert(librarySummary)
            db.vignetteAttemptDao().upsertAttempt(
                VignetteAttemptEntity(
                    vignetteId = "st3_cardio_001",
                    subjectTrackId = "internal_medicine",
                    selectedOption = "A",
                    isCorrect = true
                )
            )
            db.wrongAnswerLogDao().upsert(
                WrongAnswerLogEntity(
                    vignetteId = "st3_cardio_002",
                    loggedAt = 1000L,
                    subjectTrackId = "internal_medicine",
                    sourceTag = "STEP_3",
                    userAnswer = "B",
                    correctAnswer = "A",
                    errorType = "KNOWLEDGE_GAP"
                )
            )
            db.testBlockDao().upsert(
                TestBlockEntity(
                    id = "block_1",
                    subjectFilterId = "",
                    sourceFilterKey = "ALL",
                    mode = "TEST",
                    timerSecondsPerQuestion = 60,
                    questionIdsJson = "[\"st3_cardio_001\"]",
                    shuffledOrdersJson = "{}",
                    selectedOptionsJson = "{}",
                    timeSpentJson = "{}",
                    flaggedIdsJson = "[]"
                )
            )

            val spyCleaner = FakeCloudCleaner()
            val coordinator = RemoveImportedKnowledgeCoordinator(
                repository = repo,
                studyPrefsStore = prefsStore,
                isSignedIn = { false },
                cloudCleaner = spyCleaner
            )

            // Opening and dismissing does nothing (3 imported notes: source + 2 bullets; 1 imported card)
            coordinator.openConfirmDialog()
            assertTrue(coordinator.dialogState.value is RemoveImportedKnowledgeDialogState.Confirm)
            coordinator.dismiss()
            assertTrue(coordinator.dialogState.value is RemoveImportedKnowledgeDialogState.Closed)
            assertEquals(3, db.notebookNoteDao().getImportedNoteIds().size)
            assertEquals(1, db.ankiCardDao().getImportedCardIds().size)

            // Confirm removal in guest mode
            coordinator.openConfirmDialog()
            val firstRecord = coordinator.confirmAndRemove(nowMillis = 5000L)
            assertEquals(4, firstRecord.totalRemoved)
            assertEquals(3, firstRecord.notesRemoved)
            assertEquals(1, firstRecord.cardsRemoved)
            assertFalse(firstRecord.cloudDeleted)
            assertEquals("Guest mode must delete only locally", 0, spyCleaner.callCount)

            // No import_ rows remain in Room
            val remainingNotes = db.notebookNoteDao().getAllOnce()
            val remainingCards = db.ankiCardDao().getAllOnce()
            assertFalse(remainingNotes.any { it.id.startsWith("import_") })
            assertFalse(remainingCards.any { it.id.startsWith("import_") })

            // User's notes, cards, library docs/summaries, QBank attempts, wrong logs, and test blocks stay
            assertNotNull(db.notebookNoteDao().getById("user_manual_note_1"))
            assertNotNull(db.notebookNoteDao().getById("imported_note_not_json"))
            assertNotNull(db.notebookNoteDao().getById("lib_note_1"))
            assertNotNull(db.ankiCardDao().getById("user_manual_card_1"))
            assertNotNull(db.ankiCardDao().getById("importX_card_keep"))
            assertNotNull(db.documentDao().getDocumentById("lib_doc_1"))
            assertEquals(1, db.documentSummaryDao().getAllOnce().size)
            assertEquals(1, db.vignetteAttemptDao().getAllOnce().size)
            assertEquals(1, db.wrongAnswerLogDao().getAllOnce().size)
            assertNotNull(db.testBlockDao().getById("block_1"))

            // Re-opening option shows previous removal count (even across new StudyPreferencesStore instance)
            val reloadedPrefs = StudyPreferencesStore(context)
            assertEquals(4, reloadedPrefs.lastImportedRemoval.value?.totalRemoved)
            coordinator.openConfirmDialog()
            val confirmAgain = coordinator.dialogState.value as RemoveImportedKnowledgeDialogState.Confirm
            assertEquals(4, confirmAgain.previousRemoval?.totalRemoved)

            // Second tap removes zero rows
            val secondRecord = coordinator.confirmAndRemove(nowMillis = 6000L)
            assertEquals(0, secondRecord.totalRemoved)
            assertEquals(0, secondRecord.notesRemoved)
            assertEquals(0, secondRecord.cardsRemoved)
        } finally {
            db.close()
        }
    }

    @Test
    fun `signed-in removal deletes import_ rows from both Room and Firestore without touching user Firestore rows`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            repo.ensureSeeded()
            val prefsStore = StudyPreferencesStore(context)

            val parsed = (KnowledgeJsonImporter.parseJson(sampleImportedJson(), "renal.json") as KnowledgeJsonParseOutcome.Success).draft
            assertTrue(
                repo.saveImportedKnowledge(
                    notes = KnowledgeJsonImporter.toNoteEntities(parsed),
                    ankiCards = KnowledgeJsonImporter.toAnkiCardEntities(parsed)
                )
            )
            db.notebookNoteDao().insert(
                NotebookNoteEntity(
                    id = "user_synced_note",
                    notebookId = "01_IM_Cardio_Pulm_CritCare_Neuro",
                    subjectTrackId = "internal_medicine",
                    title = "User Synced Note",
                    speakerFaculty = "User",
                    examFocus = "ERMP",
                    primaryTopics = "HF",
                    auditFlag = "USER",
                    confidenceTag = "HIGH",
                    cleanedMarkdown = "Keep me.",
                    auditCorrectionNote = ""
                )
            )
            db.ankiCardDao().insert(
                AnkiCardEntity(
                    id = "user_synced_card",
                    track = AnkiCardTrack.CLOZE_TSV.name,
                    subjectTrackId = "internal_medicine",
                    front = "Keep card",
                    back = "Back",
                    extra = "",
                    confidenceTag = "HIGH"
                )
            )

            val fakeFirestore = FakeCloudCleaner().apply {
                remoteNotes.addAll(
                    listOf(
                        "import_renal_01_source",
                        "import_renal_01_1",
                        "import_renal_01_2",
                        "import_stale_cloud_note",
                        "user_synced_note"
                    )
                )
                remoteCards.addAll(listOf("import_renal_01_cloze_1", "user_synced_card"))
            }

            val coordinator = RemoveImportedKnowledgeCoordinator(
                repository = repo,
                studyPrefsStore = prefsStore,
                isSignedIn = { true },
                cloudCleaner = fakeFirestore
            )

            val record = coordinator.confirmAndRemove(nowMillis = 7000L)
            assertEquals(4, record.totalRemoved)
            assertTrue(record.cloudDeleted)
            assertNull(record.cloudErrorMessage)
            assertEquals(1, fakeFirestore.callCount)
            assertEquals(
                listOf("import_renal_01_1", "import_renal_01_2", "import_renal_01_source"),
                fakeFirestore.lastPassedNoteIds.sorted()
            )
            assertEquals(listOf("import_renal_01_cloze_1"), fakeFirestore.lastPassedCardIds)

            // Firestore import_ rows deleted; user synced rows remain
            assertEquals(setOf("user_synced_note"), fakeFirestore.remoteNotes)
            assertEquals(setOf("user_synced_card"), fakeFirestore.remoteCards)

            // Local Room import_ rows deleted; user rows remain
            assertFalse(db.notebookNoteDao().getAllOnce().any { it.id.startsWith("import_") })
            assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_") })
            assertNotNull(db.notebookNoteDao().getById("user_synced_note"))
            assertNotNull(db.ankiCardDao().getById("user_synced_card"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `notebooks screen shows clean bullet cards, Source card, and Delete imported items deletes local and Firestore rows then shows 0 imported items`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val prefsStore = StudyPreferencesStore(context)
            runBlocking {
                repo.ensureSeeded()
                val parsed = (KnowledgeJsonImporter.parseJson(sampleImportedJson(), "renal.json") as KnowledgeJsonParseOutcome.Success).draft
                repo.saveImportedKnowledge(
                    notes = KnowledgeJsonImporter.toNoteEntities(parsed),
                    ankiCards = KnowledgeJsonImporter.toAnkiCardEntities(parsed)
                )
                db.notebookNoteDao().insert(
                    NotebookNoteEntity(
                        id = "user_manual_note_keep",
                        notebookId = "03_IM_Nephro_Endo_Rheum",
                        subjectTrackId = "internal_medicine",
                        title = "Manual Renal Note",
                        speakerFaculty = "User",
                        examFocus = "ERMP",
                        primaryTopics = "Renal",
                        auditFlag = "USER",
                        confidenceTag = "HIGH",
                        cleanedMarkdown = "Manual user note stays intact.",
                        auditCorrectionNote = ""
                    )
                )
            }

            val fakeFirestore = FakeCloudCleaner().apply {
                remoteNotes.addAll(
                    listOf("import_renal_01_source", "import_renal_01_1", "import_renal_01_2", "user_manual_note_keep")
                )
                remoteCards.addAll(listOf("import_renal_01_cloze_1", "user_manual_card_keep"))
            }
            val coordinator = RemoveImportedKnowledgeCoordinator(
                repository = repo,
                studyPrefsStore = prefsStore,
                isSignedIn = { true },
                cloudCleaner = fakeFirestore
            )

            composeRule.setContent {
                val notes by repo.allNotes.collectAsState(initial = emptyList())
                val cards by repo.allAnkiCards.collectAsState(initial = emptyList())
                val dialogState by coordinator.dialogState.collectAsStateWithLifecycle()

                MedMasteryTheme {
                    KnowledgeHubScreen(
                        notes = notes,
                        verifiedKeys = emptySet(),
                        transcriptState = AiTaskState.Idle,
                        onToggleBookmark = {},
                        onToggleVerified = { _, _ -> },
                        onCleanAndSaveTranscript = { _, _, _ -> },
                        onClearTranscriptBanner = {},
                        importedNotesCount = notes.count { it.id.startsWith("import_") },
                        importedCardsCount = cards.count { it.id.startsWith("import_") },
                        deleteImportedState = dialogState,
                        onOpenDeleteImportedItems = { coordinator.openConfirmDialog() },
                        onConfirmDeleteImportedItems = {
                            runBlocking { coordinator.confirmAndRemove(nowMillis = 9000L) }
                        },
                        onDismissDeleteImportedItems = { coordinator.dismiss() }
                    )
                }
            }

            composeRule.waitForIdle()

            // Verify inside Nephrology notebook: Source card has title/link/flag; bullet card shows only its own text
            composeRule.onNodeWithTag("notebooks_list")
                .performScrollToNode(hasTestTag("notebook_card_03_IM_Nephro_Endo_Rheum"))
            composeRule.onNodeWithTag("notebook_card_03_IM_Nephro_Endo_Rheum").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("notebook_detail_list")
                .performScrollToNode(hasTestTag("notebook_note_card_import_renal_01_source"))
            composeRule.onNodeWithText(
                "Source: Nephrotic vs Nephritic. Link: https://guidelines.example.org/renal. VERIFIED"
            ).assertIsDisplayed()

            composeRule.onNodeWithTag("notebook_detail_list")
                .performScrollToNode(hasTestTag("notebook_note_card_import_renal_01_1"))
            composeRule.onNodeWithText(
                "- **Minimal change disease:** Foot process effacement on EM; steroid responsive."
            ).assertIsDisplayed()
            composeRule.onNode(
                hasTestTag("notebook_note_card_import_renal_01_1") and
                    hasAnyDescendant(hasText("Topics:", substring = true))
            ).assertDoesNotExist()
            composeRule.onNode(
                hasTestTag("notebook_note_card_import_renal_01_1") and
                    hasAnyDescendant(hasText("ERMP 2027", substring = true))
            ).assertDoesNotExist()

            composeRule.onNodeWithTag("notebook_detail_list")
                .performScrollToNode(hasTestTag("notebook_note_card_user_manual_note_keep"))
            composeRule.onNodeWithText("Manual Renal Note").assertIsDisplayed()

            // Back to Notebooks list and tap "Delete imported items" at the bottom
            composeRule.onNodeWithTag("notebook_detail_list").performScrollToIndex(0)
            composeRule.onNodeWithTag("notebook_detail_back").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("notebooks_list")
                .performScrollToNode(hasTestTag("notebooks_delete_imported_button"))
            composeRule.onNodeWithTag("notebooks_delete_imported_button").performScrollTo().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText(
                "This deletes all cards and notes imported from JSON files. Your own notes and cards are not affected. Continue?"
            ).assertIsDisplayed()
            composeRule.onNodeWithText("4 imported items (3 notes, 1 cards)").assertIsDisplayed()

            // Cancel leaves imported items untouched
            composeRule.onNodeWithTag("delete_imported_cancel_button").performClick()
            composeRule.waitForIdle()
            runBlocking {
                assertEquals(3, db.notebookNoteDao().getImportedNoteIds().size)
                assertEquals(1, db.ankiCardDao().getImportedCardIds().size)
            }

            // Open again and tap Continue
            composeRule.onNodeWithTag("notebooks_list")
                .performScrollToNode(hasTestTag("notebooks_delete_imported_button"))
            composeRule.onNodeWithTag("notebooks_delete_imported_button").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("delete_imported_continue_button").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("4 rows removed (3 notes, 1 Anki cards).").assertIsDisplayed()
            composeRule.onNodeWithTag("delete_imported_done_button").performClick()
            composeRule.waitForIdle()

            // Opening dialog again must show "0 imported items"
            composeRule.onNodeWithTag("notebooks_list")
                .performScrollToNode(hasTestTag("notebooks_delete_imported_button"))
            composeRule.onNodeWithTag("notebooks_delete_imported_button").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("0 imported items").assertIsDisplayed()

            // Verify Room and Firestore deleted import_ rows while keeping manual items
            runBlocking {
                assertFalse(db.notebookNoteDao().getAllOnce().any { it.id.startsWith("import_") })
                assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_") })
                assertNotNull(db.notebookNoteDao().getById("user_manual_note_keep"))
            }
            assertEquals(setOf("user_manual_note_keep"), fakeFirestore.remoteNotes)
            assertEquals(setOf("user_manual_card_keep"), fakeFirestore.remoteCards)
        } finally {
            db.close()
        }
    }

    @Test
    fun `anki screen Delete imported items removes import_ cards while preserving user cards and shows 0 imported items on reopen`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val prefsStore = StudyPreferencesStore(context)
            runBlocking {
                repo.ensureSeeded()
                val parsed = (KnowledgeJsonImporter.parseJson(sampleImportedJson(), "renal.json") as KnowledgeJsonParseOutcome.Success).draft
                repo.saveImportedKnowledge(
                    notes = KnowledgeJsonImporter.toNoteEntities(parsed),
                    ankiCards = KnowledgeJsonImporter.toAnkiCardEntities(parsed)
                )
                db.ankiCardDao().insert(
                    AnkiCardEntity(
                        id = "user_manual_card_keep",
                        track = AnkiCardTrack.CLOZE_TSV.name,
                        subjectTrackId = "internal_medicine",
                        front = "User custom {{c1::card}}",
                        back = "Keep this card",
                        extra = "",
                        confidenceTag = "HIGH"
                    )
                )
            }

            val coordinator = RemoveImportedKnowledgeCoordinator(
                repository = repo,
                studyPrefsStore = prefsStore,
                isSignedIn = { false },
                cloudCleaner = null
            )

            composeRule.setContent {
                val notes by repo.allNotes.collectAsState(initial = emptyList())
                val cards by repo.allAnkiCards.collectAsState(initial = emptyList())
                val dialogState by coordinator.dialogState.collectAsStateWithLifecycle()

                MedMasteryTheme {
                    AnkiStudioScreen(
                        cards = cards,
                        verifiedKeys = emptySet(),
                        ankiGenState = AiTaskState.Idle,
                        onToggleMastered = {},
                        onToggleVerified = { _, _ -> },
                        onDeleteCard = {},
                        onGenerateFastAnkiPair = { _, _ -> },
                        importedNotesCount = notes.count { it.id.startsWith("import_") },
                        importedCardsCount = cards.count { it.id.startsWith("import_") },
                        deleteImportedState = dialogState,
                        onOpenDeleteImportedItems = { coordinator.openConfirmDialog() },
                        onConfirmDeleteImportedItems = {
                            runBlocking { coordinator.confirmAndRemove(nowMillis = 9500L) }
                        },
                        onDismissDeleteImportedItems = { coordinator.dismiss() }
                    )
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("anki_list")
                .performScrollToNode(hasTestTag("anki_delete_imported_button"))
            composeRule.onNodeWithTag("anki_delete_imported_button").performScrollTo().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText(
                "This deletes all cards and notes imported from JSON files. Your own notes and cards are not affected. Continue?"
            ).assertIsDisplayed()
            composeRule.onNodeWithTag("delete_imported_continue_button").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("4 rows removed (3 notes, 1 Anki cards).").assertIsDisplayed()
            composeRule.onNodeWithTag("delete_imported_done_button").performClick()
            composeRule.waitForIdle()

            // Open again -> shows "0 imported items"
            composeRule.onNodeWithTag("anki_list")
                .performScrollToNode(hasTestTag("anki_delete_imported_button"))
            composeRule.onNodeWithTag("anki_delete_imported_button").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("0 imported items").assertIsDisplayed()

            runBlocking {
                assertFalse(db.notebookNoteDao().getAllOnce().any { it.id.startsWith("import_") })
                assertFalse(db.ankiCardDao().getAllOnce().any { it.id.startsWith("import_") })
                assertNotNull(db.ankiCardDao().getById("user_manual_card_keep"))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `command hub link shows confirmation dialog, cancels cleanly, reports removed count, and second tap shows zero`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE).edit().clear().commit()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            val prefsStore = StudyPreferencesStore(context)
            runBlocking {
                repo.ensureSeeded()
                val parsed = (KnowledgeJsonImporter.parseJson(sampleImportedJson(), "renal.json") as KnowledgeJsonParseOutcome.Success).draft
                repo.saveImportedKnowledge(
                    notes = KnowledgeJsonImporter.toNoteEntities(parsed),
                    ankiCards = KnowledgeJsonImporter.toAnkiCardEntities(parsed)
                )
            }
            val coordinator = RemoveImportedKnowledgeCoordinator(
                repository = repo,
                studyPrefsStore = prefsStore,
                isSignedIn = { false },
                cloudCleaner = null
            )

            composeRule.setContent {
                val dialogState by coordinator.dialogState.collectAsStateWithLifecycle()
                val lastRemoval by coordinator.lastRemoval.collectAsStateWithLifecycle()
                MedMasteryTheme {
                    CommandHubScreen(
                        selectedExamTrack = ExamTrack.USMLE_STEP_3,
                        plannerState = StudyPlannerState(),
                        readResourceCount = 0,
                        notes = emptyList(),
                        vignettes = emptyList(),
                        attempts = emptyList(),
                        wrongAnswerCount = 0,
                        ankiCards = emptyList(),
                        userDisplayName = "Guest",
                        userEmail = "",
                        cloudSyncState = CloudSyncState.Guest,
                        onSignIn = {},
                        onSignOut = {},
                        onSelectExamTrack = {},
                        onOpenSubjectQBank = {},
                        onNavigateNotebooks = {},
                        onNavigateTutor = {},
                        onNavigateAnki = {},
                        onNavigatePlanner = {},
                        onNavigateResources = {},
                        onNavigateWrongAnswers = {},
                        onNavigateProgress = {},
                        libraryDocumentCount = 0,
                        libraryTotalBytes = 0L,
                        onNavigateLibrary = {},
                        removeImportedKnowledgeState = dialogState,
                        lastImportedRemoval = lastRemoval,
                        onOpenRemoveImportedKnowledge = { coordinator.openConfirmDialog() },
                        onConfirmRemoveImportedKnowledge = {
                            runBlocking { coordinator.confirmAndRemove(nowMillis = 8000L) }
                        },
                        onDismissRemoveImportedKnowledge = { coordinator.dismiss() }
                    )
                }
            }

            // Scroll to footer link and open confirmation dialog
            composeRule.onNodeWithTag("command_hub_list")
                .performScrollToNode(hasTestTag("remove_imported_knowledge_link"))
            composeRule.onNodeWithTag("remove_imported_knowledge_link").performScrollTo().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText(
                "This removes all notes and cards that were imported from JSON files. Your own notes, cards and quiz history stay. Continue?"
            ).assertIsDisplayed()

            // Cancel leaves imported items intact
            composeRule.onNodeWithTag("remove_imported_cancel_button").performClick()
            composeRule.waitForIdle()
            runBlocking {
                assertEquals(3, db.notebookNoteDao().getImportedNoteIds().size)
                assertEquals(1, db.ankiCardDao().getImportedCardIds().size)
            }

            // Open again and tap Continue -> removes 4 rows
            composeRule.onNodeWithTag("command_hub_list")
                .performScrollToNode(hasTestTag("remove_imported_knowledge_link"))
            composeRule.onNodeWithTag("remove_imported_knowledge_link").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("remove_imported_continue_button").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("4 rows removed (3 notes, 1 Anki cards).").assertIsDisplayed()
            composeRule.onNodeWithTag("remove_imported_done_button").performClick()
            composeRule.waitForIdle()

            // Opening option again shows the 4 rows removed count before continuing
            composeRule.onNodeWithTag("command_hub_list")
                .performScrollToNode(hasTestTag("remove_imported_knowledge_link"))
            composeRule.onNodeWithTag("remove_imported_knowledge_link").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Last removal: 4 rows removed (3 notes, 1 Anki cards).").assertIsDisplayed()

            // Second confirmation shows 0 rows removed
            composeRule.onNodeWithTag("remove_imported_continue_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("0 rows removed (0 notes, 0 Anki cards).").assertIsDisplayed()
        } finally {
            db.close()
        }
    }
}
