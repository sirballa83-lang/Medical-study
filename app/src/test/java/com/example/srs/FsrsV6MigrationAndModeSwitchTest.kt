package com.example.srs

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SrsItemType
import com.example.data.local.SrsStateV6Entity
import com.example.data.local.StudyPreferencesStore
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.SearchIndexRebuildState
import com.example.ui.AiTaskState
import com.example.ui.CloudSyncState
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WrongAnswersScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FsrsV6MigrationAndModeSwitchTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `migration 8 to 9 creates srs_state_v6 empty and preserves all existing reviews`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v8_v9_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v8Callback = object : SupportSQLiteOpenHelper.Callback(8) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notebook_notes` (
                        `id` TEXT NOT NULL, `notebookId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL, `speakerFaculty` TEXT NOT NULL, `examFocus` TEXT NOT NULL,
                        `primaryTopics` TEXT NOT NULL, `auditFlag` TEXT NOT NULL, `confidenceTag` TEXT NOT NULL,
                        `cleanedMarkdown` TEXT NOT NULL, `auditCorrectionNote` TEXT NOT NULL,
                        `isBookmarked` INTEGER NOT NULL, `isUserIngested` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        `sourceDocumentId` TEXT NOT NULL DEFAULT '', `sourcePage` INTEGER NOT NULL DEFAULT 0,
                        `userComment` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignettes` (
                        `id` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL, `examTracksCsv` TEXT NOT NULL,
                        `confidenceTag` TEXT NOT NULL, `title` TEXT NOT NULL, `clinicalVignette` TEXT NOT NULL,
                        `optionA` TEXT NOT NULL, `optionB` TEXT NOT NULL, `optionC` TEXT NOT NULL,
                        `optionD` TEXT NOT NULL, `optionE` TEXT NOT NULL, `correctOption` TEXT NOT NULL,
                        `phase1ProbeHint` TEXT NOT NULL, `phase2DeductiveChain` TEXT NOT NULL,
                        `phase3DistractorAudit` TEXT NOT NULL, `phase4RevisionRows` TEXT NOT NULL,
                        `ethiopianVsInternational` TEXT NOT NULL, `phase5SynapseLink` TEXT NOT NULL,
                        `similarConceptFollowup` TEXT NOT NULL, `isAiGenerated` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_attempts` (
                        `vignetteId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `selectedOption` TEXT NOT NULL, `isCorrect` INTEGER NOT NULL,
                        `timeSpentSeconds` INTEGER NOT NULL, `isUnanswered` INTEGER NOT NULL, `attemptedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`vignetteId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `test_blocks` (
                        `id` TEXT NOT NULL, `subjectFilterId` TEXT NOT NULL, `sourceFilterKey` TEXT NOT NULL,
                        `mode` TEXT NOT NULL, `timerSecondsPerQuestion` INTEGER NOT NULL,
                        `questionIdsJson` TEXT NOT NULL, `shuffledOrdersJson` TEXT NOT NULL,
                        `selectedOptionsJson` TEXT NOT NULL, `timeSpentJson` TEXT NOT NULL,
                        `flaggedIdsJson` TEXT NOT NULL, `currentIndex` INTEGER NOT NULL,
                        `remainingSecondsOnCurrent` INTEGER NOT NULL, `isSubmitted` INTEGER NOT NULL,
                        `startedAt` INTEGER NOT NULL, `submittedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wrong_answer_logs` (
                        `vignetteId` TEXT NOT NULL, `loggedAt` INTEGER NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `sourceTag` TEXT NOT NULL, `userAnswer` TEXT NOT NULL, `correctAnswer` TEXT NOT NULL,
                        `errorType` TEXT NOT NULL, `note` TEXT NOT NULL, `timeSpentSeconds` INTEGER NOT NULL,
                        PRIMARY KEY(`vignetteId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `anki_cards` (
                        `id` TEXT NOT NULL, `track` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `front` TEXT NOT NULL, `back` TEXT NOT NULL, `extra` TEXT NOT NULL,
                        `confidenceTag` TEXT NOT NULL, `isMastered` INTEGER NOT NULL, `isAiGenerated` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL, `sourceDocumentId` TEXT NOT NULL DEFAULT '',
                        `sourcePage` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tutor_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL, `modeLabel` TEXT NOT NULL, `groundingSources` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `documents` (
                        `id` TEXT NOT NULL, `title` TEXT NOT NULL, `originalFileName` TEXT NOT NULL,
                        `storedFileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `pageCount` INTEGER NOT NULL, `characterCount` INTEGER NOT NULL, `fileSizeBytes` INTEGER NOT NULL,
                        `hasExtractableText` INTEGER NOT NULL, `importedAt` INTEGER NOT NULL, `lastPageRead` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_pages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` TEXT NOT NULL,
                        `pageNumber` INTEGER NOT NULL, `text` TEXT NOT NULL,
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_pages_documentId` ON `document_pages` (`documentId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_bookmarks` (
                        `documentId` TEXT NOT NULL, `page` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`documentId`, `page`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_summaries` (
                        `id` TEXT NOT NULL, `documentId` TEXT NOT NULL, `startPage` INTEGER NOT NULL,
                        `endPage` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `text` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_summaries_documentId` ON `document_summaries` (`documentId`)")
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `search_index` USING FTS4(`sourceGroup` TEXT NOT NULL, `itemId` TEXT NOT NULL, `titleText` TEXT NOT NULL, `bodyText` TEXT NOT NULL, tokenize=unicode61, notindexed=`sourceGroup`, notindexed=`itemId`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_case_detail` (
                        `vignette_id` TEXT NOT NULL, `status` TEXT NOT NULL, `source_file` TEXT NOT NULL,
                        `source_item_no` INTEGER NOT NULL, `probe` TEXT NOT NULL, `deductive_chain` TEXT NOT NULL,
                        `option_analysis` TEXT NOT NULL, `three_way` TEXT NOT NULL, `guideline_matrix` TEXT NOT NULL,
                        `dose_monitoring` TEXT NOT NULL, `transfer_question` TEXT NOT NULL, `pearl` TEXT NOT NULL,
                        `verified_by` TEXT NOT NULL, `verified_on` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_citation_audit` (
                        `vignette_id` TEXT NOT NULL, `citation_status` TEXT NOT NULL,
                        `flagged_citations` TEXT NOT NULL, `summary` TEXT NOT NULL, `audited_at` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    "INSERT INTO anki_cards VALUES ('card_legacy_1','CLOZE_TSV','internal_medicine','{{c1::Ceftriaxone}} for SBP','2 g IV daily','Extra','HIGH',1,0,1000,'',0)"
                )
                db.execSQL(
                    "INSERT INTO anki_cards VALUES ('card_legacy_2','VIGNETTE_BASIC_HTML','peds','Neonatal sepsis empiric?','Ampicillin + Gentamicin','STG','HIGH',0,0,2000,'',0)"
                )
                db.execSQL(
                    "INSERT INTO wrong_answer_logs VALUES ('vig_legacy_1',3000,'internal_medicine','ALL','A','B','KNOWLEDGE_GAP','Check CURB-65',52)"
                )
                db.execSQL(
                    "INSERT INTO vignette_attempts VALUES ('vig_legacy_1','internal_medicine','A',0,52,0,3000)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v8Callback)
                .build()
        )
        helper.writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(
                MedMasteryDatabase.MIGRATION_1_2,
                MedMasteryDatabase.MIGRATION_2_3,
                MedMasteryDatabase.MIGRATION_3_4,
                MedMasteryDatabase.MIGRATION_4_5,
                MedMasteryDatabase.MIGRATION_5_6,
                MedMasteryDatabase.MIGRATION_6_7,
                MedMasteryDatabase.MIGRATION_7_8,
                MedMasteryDatabase.MIGRATION_8_9,
                MedMasteryDatabase.MIGRATION_9_10,
                MedMasteryDatabase.MIGRATION_10_11,
                MedMasteryDatabase.MIGRATION_11_12,
                MedMasteryDatabase.MIGRATION_12_13
            )
            .build()

        try {
            val cards = migratedDb.ankiCardDao().getAllOnce()
            assertEquals(2, cards.size)
            assertEquals(true, cards.first { it.id == "card_legacy_1" }.isMastered)
            assertEquals(false, cards.first { it.id == "card_legacy_2" }.isMastered)

            val wrongLogs = migratedDb.wrongAnswerLogDao().getAllOnce()
            assertEquals(1, wrongLogs.size)
            assertEquals("KNOWLEDGE_GAP", wrongLogs.first().errorType)
            assertEquals("Check CURB-65", wrongLogs.first().note)

            val attempts = migratedDb.vignetteAttemptDao().getAllOnce()
            assertEquals(1, attempts.size)
            assertEquals("A", attempts.first().selectedOption)

            val srsStates = migratedDb.srsStateV6Dao().getAllOnce()
            assertTrue(srsStates.isEmpty())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `switching review scheduler mode preserves all stored reviews and FSRS v6 builds state from next review onward`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        context.getSharedPreferences("med_mastery_study_features", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val store = StudyPreferencesStore(context)
        val repository = MedRepository(db, context)

        try {
            val card = AnkiCardEntity(
                id = "anki_keep_1",
                track = AnkiCardTrack.CLOZE_TSV.name,
                subjectTrackId = "internal_medicine",
                front = "{{c1::Amoxicillin}} for CAP",
                back = "Outpatient low-risk CAP",
                extra = "STG",
                confidenceTag = "HIGH",
                isMastered = true,
                createdAt = 5000L
            )
            val wrongLog = WrongAnswerLogEntity(
                vignetteId = "vig_keep_1",
                loggedAt = 6000L,
                subjectTrackId = "internal_medicine",
                sourceTag = "ALL",
                userAnswer = "C",
                correctAnswer = "B",
                errorType = "MISREAD_STEM",
                note = "Watch vitals",
                timeSpentSeconds = 40
            )
            val attempt = VignetteAttemptEntity(
                vignetteId = "vig_keep_1",
                subjectTrackId = "internal_medicine",
                selectedOption = "C",
                isCorrect = false,
                timeSpentSeconds = 40,
                attemptedAt = 6000L
            )

            runBlocking {
                db.ankiCardDao().insert(card)
                db.wrongAnswerLogDao().upsert(wrongLog)
                db.vignetteAttemptDao().upsertAttempt(attempt)
            }

            val viewModel = MedMasteryViewModel(
                repository = repository,
                studyPrefsStore = store,
                appContext = context,
                firestoreRepository = null,
                currentUserId = null,
                currentUserDisplayName = "Guest",
                currentUserEmail = "",
                autoResumeIncompleteImportOnLaunch = false
            )
            ShadowLooper.idleMainLooper()

            assertEquals(ReviewSchedulerMode.CURRENT, viewModel.reviewSchedulerMode.value)
            assertTrue(runBlocking { db.srsStateV6Dao().getAllOnce() }.isEmpty())

            // Switch Current -> FSRS v6 -> Current -> FSRS v6
            viewModel.setReviewSchedulerMode(ReviewSchedulerMode.FSRS_V6)
            ShadowLooper.idleMainLooper()
            assertEquals(ReviewSchedulerMode.FSRS_V6, viewModel.reviewSchedulerMode.value)
            assertEquals(ReviewSchedulerMode.FSRS_V6, viewModel.activeReviewScheduler.value.mode)

            viewModel.setReviewSchedulerMode(ReviewSchedulerMode.CURRENT)
            ShadowLooper.idleMainLooper()
            assertEquals(ReviewSchedulerMode.CURRENT, viewModel.reviewSchedulerMode.value)
            assertEquals(ReviewSchedulerMode.CURRENT, viewModel.activeReviewScheduler.value.mode)

            viewModel.setReviewSchedulerMode(ReviewSchedulerMode.FSRS_V6)
            ShadowLooper.idleMainLooper()

            // No stored review or FSRS state was deleted or modified by switching modes
            runBlocking {
                assertEquals(listOf(card), db.ankiCardDao().getAllOnce())
                assertEquals(listOf(wrongLog), db.wrongAnswerLogDao().getAllOnce())
                assertEquals(listOf(attempt), db.vignetteAttemptDao().getAllOnce())
                assertTrue(db.srsStateV6Dao().getAllOnce().isEmpty())
            }

            // Now review in FSRS v6 mode; srs_state_v6 is created from the next review onward
            val reviewNow = 1_700_000_000_000L
            viewModel.reviewAnkiCardWithScheduler("anki_keep_1", ReviewGrade.GOOD, nowMillis = reviewNow)
            viewModel.reviewWrongAnswerWithScheduler("vig_keep_1", ReviewGrade.HARD, nowMillis = reviewNow)

            var attemptsWait = 0
            while (runBlocking { db.srsStateV6Dao().getAllOnce().size } < 2 && attemptsWait < 40) {
                ShadowLooper.idleMainLooper()
                Thread.sleep(25)
                attemptsWait++
            }

            runBlocking {
                val ankiSrs = db.srsStateV6Dao().getByKey(SrsItemType.ANKI_CARD, "anki_keep_1")
                val wrongSrs = db.srsStateV6Dao().getByKey(SrsItemType.WRONG_ANSWER, "vig_keep_1")
                assertNotNull(ankiSrs)
                assertNotNull(wrongSrs)
                assertTrue(ankiSrs!!.intervalDays >= 1)
                assertTrue(ankiSrs.nextDueAtMillis > reviewNow)
                assertEquals(1, ankiSrs.reps)
                assertTrue(wrongSrs!!.intervalDays >= 1)
                assertTrue(wrongSrs.nextDueAtMillis > reviewNow)

                // Existing reviews still untouched
                assertEquals(listOf(card), db.ankiCardDao().getAllOnce())
                assertEquals(listOf(wrongLog), db.wrongAnswerLogDao().getAllOnce())
                assertEquals(listOf(attempt), db.vignetteAttemptDao().getAllOnce())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `settings screen shows Review scheduler with Current and FSRS v6 and non-destructive notice`() {
        var selectedMode = ReviewSchedulerMode.CURRENT

        composeRule.setContent {
            MedMasteryTheme {
                SettingsScreen(
                    userDisplayName = "Guest",
                    userEmail = "",
                    cloudSyncState = CloudSyncState.Guest,
                    onSignIn = {},
                    onSignOut = {},
                    vignetteCount = 10,
                    notebookNoteCount = 5,
                    ankiCardCount = 3,
                    libraryDocumentCount = 1,
                    importedNotesCount = 0,
                    importedCardsCount = 0,
                    deleteImportedState = RemoveImportedKnowledgeDialogState.Closed,
                    lastImportedRemoval = null,
                    onOpenDeleteImportedItems = {},
                    onConfirmDeleteImportedItems = {},
                    onDismissDeleteImportedItems = {},
                    searchIndexRebuildState = SearchIndexRebuildState.Idle,
                    onRebuildSearchIndex = {},
                    reviewSchedulerMode = selectedMode,
                    onSelectReviewSchedulerMode = { selectedMode = it }
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_section_review_scheduler"))
        composeRule.onNodeWithText("Review scheduler").assertIsDisplayed()
        composeRule.onNodeWithTag("scheduler_option_current").assertIsDisplayed()
        composeRule.onNodeWithTag("scheduler_option_fsrs_v6").assertIsDisplayed()
        composeRule.onNodeWithTag("scheduler_mode_notice").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Switching modes does not delete or change any stored review. FSRS v6 state starts empty for each card and is built from the next review onward."
        ).assertIsDisplayed()

        composeRule.onNodeWithTag("scheduler_option_fsrs_v6").performClick()
        assertEquals(ReviewSchedulerMode.FSRS_V6, selectedMode)
    }

    @Test
    fun `wrong answers screen keeps current mode unchanged without FSRS controls`() {
        val wrongLog = WrongAnswerLogEntity(
            vignetteId = "vig_ui_1",
            loggedAt = 1_700_000_000_000L,
            subjectTrackId = "internal_medicine",
            sourceTag = "ALL",
            userAnswer = "A",
            correctAnswer = "B",
            errorType = "",
            note = "",
            timeSpentSeconds = 30
        )
        val vignette = VignetteEntity(
            id = "vig_ui_1",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP 2027",
            confidenceTag = "HIGH",
            title = "Acute Asthma Exacerbation",
            clinicalVignette = "A 24-year-old woman has wheezing.",
            optionA = "Oral amoxicillin",
            optionB = "Inhaled SABA plus systemic corticosteroid",
            optionC = "Wait and observe",
            optionD = "Beta-blocker",
            optionE = "Diuretic",
            correctOption = "B",
            phase1ProbeHint = "Probe",
            phase2DeductiveChain = "Step 1",
            phase3DistractorAudit = "A||No",
            phase4RevisionRows = "Issue||Intl||Local",
            ethiopianVsInternational = "STG",
            phase5SynapseLink = "Pearl",
            similarConceptFollowup = "Followup"
        )

        composeRule.setContent {
            MedMasteryTheme {
                WrongAnswersScreen(
                    wrongAnswerLogs = listOf(wrongLog),
                    vignettes = listOf(vignette),
                    onRedoMissedBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onDeleteLog = {},
                    reviewScheduler = CurrentReviewScheduler()
                )
            }
        }
        composeRule.onNodeWithTag("wrong_fsrs_section_vig_ui_1").assertDoesNotExist()
    }

    @Test
    fun `wrong answers screen shows intervals and next due date in FSRS v6 mode`() {
        val wrongLog = WrongAnswerLogEntity(
            vignetteId = "vig_ui_1",
            loggedAt = 1_700_000_000_000L,
            subjectTrackId = "internal_medicine",
            sourceTag = "ALL",
            userAnswer = "A",
            correctAnswer = "B",
            errorType = "",
            note = "",
            timeSpentSeconds = 30
        )
        val vignette = VignetteEntity(
            id = "vig_ui_1",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP 2027",
            confidenceTag = "HIGH",
            title = "Acute Asthma Exacerbation",
            clinicalVignette = "A 24-year-old woman has wheezing.",
            optionA = "Oral amoxicillin",
            optionB = "Inhaled SABA plus systemic corticosteroid",
            optionC = "Wait and observe",
            optionD = "Beta-blocker",
            optionE = "Diuretic",
            correctOption = "B",
            phase1ProbeHint = "Probe",
            phase2DeductiveChain = "Step 1",
            phase3DistractorAudit = "A||No",
            phase4RevisionRows = "Issue||Intl||Local",
            ethiopianVsInternational = "STG",
            phase5SynapseLink = "Pearl",
            similarConceptFollowup = "Followup"
        )
        val dueMillis = 1_700_432_000_000L
        val formattedDue = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(dueMillis))
        val fsrsScheduler = FsrsV6Scheduler()
        val ratedWrong = mutableListOf<ReviewGrade>()

        composeRule.setContent {
            MedMasteryTheme {
                WrongAnswersScreen(
                    wrongAnswerLogs = listOf(wrongLog),
                    vignettes = listOf(vignette),
                    onRedoMissedBlock = {},
                    onTagWrongAnswer = { _, _, _ -> },
                    onDeleteLog = {},
                    reviewScheduler = fsrsScheduler,
                    srsStatesByVignetteId = mapOf(
                        "vig_ui_1" to SrsStateV6Entity(
                            itemType = SrsItemType.WRONG_ANSWER,
                            itemId = "vig_ui_1",
                            stability = 5.0,
                            difficulty = 5.0,
                            retrievability = 0.9,
                            lastReviewAtMillis = 1_700_000_000_000L,
                            nextDueAtMillis = dueMillis,
                            intervalDays = 5,
                            reps = 1,
                            lapses = 0,
                            lastGrade = ReviewGrade.GOOD.value
                        )
                    ),
                    onReviewWrongAnswerWithScheduler = { _, grade -> ratedWrong.add(grade) }
                )
            }
        }
        composeRule.onNodeWithTag("wrong_answers_list")
            .performScrollToNode(hasTestTag("wrong_log_card_vig_ui_1"))
        composeRule.onNodeWithTag("wrong_fsrs_section_vig_ui_1").assertIsDisplayed()
        composeRule.onNodeWithText("FSRS v6: Next due $formattedDue (5 d)").assertIsDisplayed()
        composeRule.onNodeWithTag("wrong_fsrs_grade_vig_ui_1_good").performClick()
        assertEquals(listOf(ReviewGrade.GOOD), ratedWrong)
    }

    @Test
    fun `anki screen keeps current mode unchanged and shows intervals and due status in FSRS v6 mode`() {
        val card = AnkiCardEntity(
            id = "card_ui_1",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = "internal_medicine",
            front = "{{c1::Ceftriaxone}} 2g IV",
            back = "Severe CAP",
            extra = "STG",
            confidenceTag = "HIGH"
        )
        val fsrsScheduler = FsrsV6Scheduler()
        val expectedPreviews = fsrsScheduler.previewIntervalsDays(null, System.currentTimeMillis())
        val ratedAnki = mutableListOf<ReviewGrade>()

        composeRule.setContent {
            MedMasteryTheme {
                AnkiStudioScreen(
                    cards = listOf(card),
                    verifiedKeys = emptySet(),
                    ankiGenState = AiTaskState.Idle,
                    onToggleMastered = {},
                    onToggleVerified = { _, _ -> },
                    onDeleteCard = {},
                    onGenerateFastAnkiPair = { _, _ -> },
                    reviewScheduler = fsrsScheduler,
                    srsStatesByCardId = emptyMap(),
                    onReviewCardWithScheduler = { _, grade -> ratedAnki.add(grade) }
                )
            }
        }
        composeRule.onNodeWithTag("anki_list")
            .performScrollToNode(hasTestTag("anki_card_card_ui_1"))
        composeRule.onNodeWithTag("anki_fsrs_section_card_ui_1", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("anki_fsrs_due_card_ui_1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("FSRS v6: Not reviewed yet", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Easy (${expectedPreviews[ReviewGrade.EASY]}d)")).assertIsDisplayed()
        composeRule.onNodeWithTag("anki_fsrs_grade_card_ui_1_easy").performClick()
        assertEquals(listOf(ReviewGrade.EASY), ratedAnki)
    }

    @Test
    fun `anki screen hides FSRS controls in current mode`() {
        val card = AnkiCardEntity(
            id = "card_ui_curr",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = "internal_medicine",
            front = "{{c1::Ceftriaxone}} 2g IV",
            back = "Severe CAP",
            extra = "STG",
            confidenceTag = "HIGH"
        )

        composeRule.setContent {
            MedMasteryTheme {
                AnkiStudioScreen(
                    cards = listOf(card),
                    verifiedKeys = emptySet(),
                    ankiGenState = AiTaskState.Idle,
                    onToggleMastered = {},
                    onToggleVerified = { _, _ -> },
                    onDeleteCard = {},
                    onGenerateFastAnkiPair = { _, _ -> },
                    reviewScheduler = CurrentReviewScheduler()
                )
            }
        }
        composeRule.onNodeWithTag("anki_list")
            .performScrollToNode(hasTestTag("anki_card_card_ui_curr"))
        composeRule.onNodeWithTag("anki_fsrs_section_card_ui_curr").assertDoesNotExist()
    }
}
