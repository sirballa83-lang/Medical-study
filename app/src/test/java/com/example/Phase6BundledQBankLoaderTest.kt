package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.BundledQBankLoader
import com.example.data.local.CURRENT_QBANK_MCQ_BUNDLE_VERSION
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.QBANK_MCQ_ASSET_DIR
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BlockMode
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SearchIndexRebuildState
import com.example.data.model.TestSessionEngine
import com.example.data.model.TimerOption
import com.example.ui.CloudSyncState
import com.example.ui.screens.ActiveTestBlockView
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase6BundledQBankLoaderTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: MedMasteryDatabase
    private lateinit var prefsStore: StudyPreferencesStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        prefsStore = StudyPreferencesStore(context)
        db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun validItemJson(
        id: String = "mcq_bundle_1",
        confidenceTag: String = "HIGH",
        optionE: String = "Discharge home",
        correctOption: String = "B",
        phase1: String = "Check stability first.",
        phase2: String = "Acute instability demands immediate stabilization.",
        phase3: String = "A||Not initial;;B||CORRECT;;C||Delayed;;D||Contraindicated",
        phase4: String = "Topic||Guideline A||Guideline B",
        phase5: String = "Syndrome -> immediate step"
    ): JSONObject {
        return JSONObject()
            .put("id", id)
            .put("subjectTrackId", "internal_medicine")
            .put("examTracksCsv", "ERMP 2027,USMLE Step 2 CK")
            .put("confidenceTag", confidenceTag)
            .put("title", "Sample Case $id")
            .put("clinicalVignette", "Synthetic test vignette stem for loader verification.")
            .put("optionA", "Observe only")
            .put("optionB", "Stabilize immediately")
            .put("optionC", "Repeat outpatient labs")
            .put("optionD", "Refer next month")
            .put("optionE", optionE)
            .put("correctOption", correctOption)
            .put("phase1ProbeHint", phase1)
            .put("phase2DeductiveChain", phase2)
            .put("phase3DistractorAudit", phase3)
            .put("phase4RevisionRows", phase4)
            .put("ethiopianVsInternational", "Test fixture comparison.")
            .put("phase5SynapseLink", phase5)
            .put("similarConceptFollowup", "Follow-up test concept.")
            .put("createdAt", 1700000000000L)
    }

    @Test
    fun actualBundledAssetDirectory_allJsonItemsValidAndNoDuplicateIds() {
        val candidateDirs = listOf(
            File("src/main/assets/$QBANK_MCQ_ASSET_DIR"),
            File("app/src/main/assets/$QBANK_MCQ_ASSET_DIR")
        )
        val assetDir = candidateDirs.firstOrNull { it.exists() && it.isDirectory }
        if (assetDir == null) {
            return
        }
        val files = BundledQBankLoader.readDirectoryJsonFiles(assetDir)
        val result = BundledQBankLoader.parseJsonFiles(files)
        assertEquals(
            "Expected zero invalid items in $QBANK_MCQ_ASSET_DIR: ${result.skippedReasons}",
            0,
            result.skippedCount
        )
        assertEquals(
            "Expected zero duplicate ids across $QBANK_MCQ_ASSET_DIR: ${result.duplicateIds}",
            emptyList<String>(),
            result.duplicateIds
        )
        assertTrue(
            "Expected bundled items from ch01_b001.json to be parsed",
            result.accepted.size >= 15
        )
        assertTrue(result.accepted.all { it.confidenceTag == "CHECK" })
    }

    @Test
    fun validatorRejectsInvalidOptionCountsCorrectOptionAndEmptyPhases() {
        // Fewer than 4 non-empty options
        val tooFewOptions = validItemJson(id = "bad_opts_3")
            .put("optionD", "")
            .put("optionE", "")
        assertTrue(BundledQBankLoader.validateAndParseItem(tooFewOptions, "test.json", 0).vignette == null)

        // More than 5 options (extra optionF)
        val tooManyOptions = validItemJson(id = "bad_opts_6")
            .put("optionF", "Extra sixth option")
        assertTrue(BundledQBankLoader.validateAndParseItem(tooManyOptions, "test.json", 1).vignette == null)

        // correctOption points to empty optionE
        val invalidCorrect = validItemJson(id = "bad_correct", optionE = "", correctOption = "E")
        assertTrue(BundledQBankLoader.validateAndParseItem(invalidCorrect, "test.json", 2).vignette == null)

        // Empty phase fields
        assertNull(BundledQBankLoader.validateAndParseItem(validItemJson(id = "bad_p1", phase1 = "  "), "test.json", 3).vignette)
        assertNull(BundledQBankLoader.validateAndParseItem(validItemJson(id = "bad_p2", phase2 = ""), "test.json", 4).vignette)
        assertNull(BundledQBankLoader.validateAndParseItem(validItemJson(id = "bad_p3", phase3 = ""), "test.json", 5).vignette)
        assertNull(BundledQBankLoader.validateAndParseItem(validItemJson(id = "bad_p4", phase4 = ""), "test.json", 6).vignette)
        assertNull(BundledQBankLoader.validateAndParseItem(validItemJson(id = "bad_p5", phase5 = ""), "test.json", 7).vignette)

        // Valid 4-option item passes
        val validFourOption = validItemJson(id = "ok_4", optionE = "", correctOption = "D")
        assertNotNull(BundledQBankLoader.validateAndParseItem(validFourOption, "test.json", 8).vignette)
    }

    @Test
    fun loaderDetectsDuplicatesSkipsInvalidRunsOncePerVersionAndPreservesExistingData() = runBlocking {
        // Seed existing vignette, attempt, note, and Anki card
        val existingVignette = VignetteEntity(
            id = "existing_keep_1",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP 2027",
            confidenceTag = "HIGH",
            title = "ORIGINAL TITLE MUST STAY",
            clinicalVignette = "Original clinical stem.",
            optionA = "Opt A",
            optionB = "Opt B",
            optionC = "Opt C",
            optionD = "Opt D",
            optionE = "",
            correctOption = "A",
            phase1ProbeHint = "P1",
            phase2DeductiveChain = "P2",
            phase3DistractorAudit = "P3",
            phase4RevisionRows = "P4",
            ethiopianVsInternational = "Orig",
            phase5SynapseLink = "P5",
            similarConceptFollowup = "Orig follow"
        )
        val existingAttempt = VignetteAttemptEntity(
            vignetteId = "existing_keep_1",
            subjectTrackId = "internal_medicine",
            selectedOption = "A",
            isCorrect = true,
            attemptedAt = 1000L
        )
        val existingNote = NotebookNoteEntity(
            id = "note_keep_1",
            notebookId = "nb_internal_med",
            subjectTrackId = "internal_medicine",
            title = "Saved Note",
            speakerFaculty = "Faculty",
            examFocus = "ERMP 2027",
            primaryTopics = "Cardiology",
            auditFlag = "NONE",
            confidenceTag = "HIGH",
            cleanedMarkdown = "Keep intact",
            auditCorrectionNote = ""
        )
        val existingCard = AnkiCardEntity(
            id = "card_keep_1",
            track = "VIGNETTE_BASIC_HTML",
            subjectTrackId = "internal_medicine",
            front = "Front",
            back = "Back",
            extra = "Deck",
            confidenceTag = "HIGH"
        )

        db.vignetteDao().insert(existingVignette)
        db.vignetteAttemptDao().upsertAttempt(existingAttempt)
        db.notebookNoteDao().insert(existingNote)
        db.ankiCardDao().insert(existingCard)

        val fileA = JSONArray()
            .put(validItemJson(id = "existing_keep_1").put("title", "OVERWRITE ATTEMPT"))
            .put(validItemJson(id = "bundle_new_1", confidenceTag = "CHECK"))
            .put(validItemJson(id = "bundle_invalid_1", phase2 = ""))
            .toString()

        val fileB = JSONArray()
            .put(validItemJson(id = "bundle_new_1")) // duplicate across files
            .put(validItemJson(id = "bundle_new_2", confidenceTag = "HIGH"))
            .toString()

        val firstReport = BundledQBankLoader.loadBundledQBankIfNeeded(
            context = context,
            db = db,
            prefsStore = prefsStore,
            bundleVersion = CURRENT_QBANK_MCQ_BUNDLE_VERSION,
            jsonFilesOverride = listOf("a_part.json" to fileA, "b_part.json" to fileB)
        )

        assertTrue(firstReport.ranLoad)
        assertEquals(2, firstReport.filesScanned)
        assertEquals(2, firstReport.insertedCount) // bundle_new_1 + bundle_new_2
        assertEquals(2, firstReport.skippedCount) // bundle_invalid_1 + duplicate bundle_new_1
        assertEquals(listOf("bundle_new_1"), firstReport.duplicateIds)
        assertEquals(2, prefsStore.qbankMcqSkippedCount.value)

        // Existing row must NOT be modified
        val afterExisting = db.vignetteDao().getById("existing_keep_1")
        assertEquals("ORIGINAL TITLE MUST STAY", afterExisting?.title)
        assertEquals("A", afterExisting?.correctOption)

        // Existing attempt, note, and Anki card untouched
        assertEquals(1, db.vignetteAttemptDao().getAllOnce().size)
        assertEquals(1, db.notebookNoteDao().count())
        assertEquals(1, db.ankiCardDao().count())

        // Second load for the same bundle version must not re-run or add duplicates
        val secondReport = BundledQBankLoader.loadBundledQBankIfNeeded(
            context = context,
            db = db,
            prefsStore = prefsStore,
            bundleVersion = CURRENT_QBANK_MCQ_BUNDLE_VERSION,
            jsonFilesOverride = listOf(
                "c_extra.json" to JSONArray().put(validItemJson(id = "bundle_new_3")).toString()
            )
        )
        assertFalse(secondReport.ranLoad)
        assertEquals(0, secondReport.insertedCount)
        assertEquals(3, db.vignetteDao().count()) // existing_keep_1, bundle_new_1, bundle_new_2
    }

    @Test
    fun allBundledAndImportedItemsIncludedInTestModeRegardlessOfConfidenceTag() {
        val verifiedVignette = VignetteEntity(
            id = "v_verified",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP 2027",
            confidenceTag = "HIGH",
            title = "Verified Item",
            clinicalVignette = "Verified stem.",
            optionA = "A",
            optionB = "B",
            optionC = "C",
            optionD = "D",
            optionE = "",
            correctOption = "A",
            phase1ProbeHint = "P1",
            phase2DeductiveChain = "P2",
            phase3DistractorAudit = "P3",
            phase4RevisionRows = "P4",
            ethiopianVsInternational = "",
            phase5SynapseLink = "P5",
            similarConceptFollowup = ""
        )
        val draftCheckVignette = verifiedVignette.copy(
            id = "v_check_draft",
            confidenceTag = "CHECK",
            title = "Draft CHECK Item"
        )
        val importedItem = verifiedVignette.copy(
            id = "v_imported_draft",
            confidenceTag = "IMPORTED",
            title = "Imported Draft Item"
        )
        val retiredItem = verifiedVignette.copy(
            id = "v_retired",
            confidenceTag = "HIGH",
            title = "Retired Item"
        )
        val details = mapOf(
            "v_verified" to VignetteCaseDetailEntity(
                vignetteId = "v_verified",
                status = VignetteCaseDetailStatus.CLINICIAN_VERIFIED
            ),
            "v_check_draft" to VignetteCaseDetailEntity(
                vignetteId = "v_check_draft",
                status = VignetteCaseDetailStatus.DRAFT
            ),
            "v_imported_draft" to VignetteCaseDetailEntity(
                vignetteId = "v_imported_draft",
                status = VignetteCaseDetailStatus.DRAFT
            ),
            "v_retired" to VignetteCaseDetailEntity(
                vignetteId = "v_retired",
                status = VignetteCaseDetailStatus.RETIRED
            )
        )
        val pool = listOf(verifiedVignette, draftCheckVignette, importedItem, retiredItem)

        // Test mode includes every non-retired item regardless of confidenceTag or DRAFT status
        assertEquals(
            3,
            TestSessionEngine.countEligibleVignettes(
                allVignettes = pool,
                subjectFilter = null,
                sourceFilter = QBankSourceFilter.ALL,
                mode = BlockMode.TEST,
                caseDetailsById = details
            )
        )
        val testBlock = TestSessionEngine.createBlock(
            allVignettes = pool,
            subjectFilter = null,
            sourceFilter = QBankSourceFilter.ALL,
            questionCount = 10,
            mode = BlockMode.TEST,
            timerOption = TimerOption.OFF,
            caseDetailsById = details,
            filterByVerificationStatus = true
        )
        assertEquals(
            setOf("v_verified", "v_check_draft", "v_imported_draft"),
            testBlock?.questionIds?.toSet()
        )
    }

    @Test
    fun practiceAndTestModesDoNotShowDraftBanner() {
        val draftVignette = VignetteEntity(
            id = "v_draft_no_banner",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP 2027",
            confidenceTag = "CHECK",
            title = "CHECK Item Without Banner",
            clinicalVignette = "Patient presents with acute fever.",
            optionA = "Opt A",
            optionB = "Opt B",
            optionC = "Opt C",
            optionD = "Opt D",
            optionE = "",
            correctOption = "A",
            phase1ProbeHint = "P1",
            phase2DeductiveChain = "P2",
            phase3DistractorAudit = "P3",
            phase4RevisionRows = "P4",
            ethiopianVsInternational = "",
            phase5SynapseLink = "P5",
            similarConceptFollowup = ""
        )
        val practiceState = ActiveTestBlockState(
            id = "b_practice_no_banner",
            subjectFilterId = "internal_medicine",
            sourceFilter = QBankSourceFilter.ALL,
            mode = BlockMode.PRACTICE,
            timerSecondsPerQuestion = 0,
            questionIds = listOf("v_draft_no_banner"),
            shuffledOrders = mapOf("v_draft_no_banner" to listOf("A", "B", "C", "D")),
            selectedOptions = emptyMap(),
            timeSpentSeconds = emptyMap(),
            flaggedIds = emptySet(),
            currentIndex = 0,
            remainingSecondsOnCurrent = 0,
            isSubmitted = false,
            startedAt = 100L,
            submittedAt = 0L,
            updatedAt = 100L
        )
        composeRule.setContent {
            MedMasteryTheme {
                ActiveTestBlockView(
                    blockState = practiceState,
                    vignettesById = mapOf("v_draft_no_banner" to draftVignette),
                    wrongAnswerLogs = emptyList(),
                    verifiedKeys = emptySet(),
                    onSelectOption = { _, _ -> },
                    onToggleFlag = {},
                    onGoToQuestion = {},
                    onTickTimer = {},
                    onPersistBlockNow = {},
                    onSubmitBlock = {},
                    onPauseAndExitBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onToggleVerified = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("block_draft_banner").assertDoesNotExist()
        composeRule.onNodeWithText("Draft answer key: not yet verified").assertDoesNotExist()
    }

    @Test
    fun settingsMaintenanceDisplaysSkippedCountAndOmitsDraftToggle() {
        composeRule.setContent {
            MedMasteryTheme {
                SettingsScreen(
                    userDisplayName = "Resident",
                    userEmail = "",
                    cloudSyncState = CloudSyncState.Guest,
                    onSignIn = {},
                    onSignOut = {},
                    vignetteCount = 1432,
                    notebookNoteCount = 10,
                    ankiCardCount = 20,
                    libraryDocumentCount = 2,
                    importedNotesCount = 0,
                    importedCardsCount = 0,
                    deleteImportedState = RemoveImportedKnowledgeDialogState.Closed,
                    lastImportedRemoval = null,
                    onOpenDeleteImportedItems = {},
                    onConfirmDeleteImportedItems = {},
                    onDismissDeleteImportedItems = {},
                    searchIndexRebuildState = SearchIndexRebuildState.Idle,
                    onRebuildSearchIndex = {},
                    qbankMcqSkippedCount = 3,
                    isDebugBuild = false
                )
            }
        }
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_qbank_mcq_skipped_count"))
        composeRule.onNodeWithText("Bundled QBank skipped items: 3").assertIsDisplayed()
        composeRule.onNodeWithText("Include drafts in Test mode").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_include_drafts_test_mode_switch").assertDoesNotExist()
    }
}
