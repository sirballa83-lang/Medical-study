package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AskQuotaStore
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.SaveTutorCaseToQBankResult
import com.example.data.local.TutorCaseCodec
import com.example.data.local.TutorCaseMode
import com.example.data.local.TutorStudioCoordinator
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.ConfidenceTag
import com.example.data.model.ExamTrack
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SubjectTrack
import com.example.ui.AiTaskState
import com.example.ui.screens.SocraticTutorScreen
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class TutorCasesPersistenceAndMigrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var quotaStore: AskQuotaStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        quotaStore = AskQuotaStore(context)
    }

    private fun openFileDb(dbName: String): MedMasteryDatabase {
        return Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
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
                MedMasteryDatabase.MIGRATION_11_12
            )
            .allowMainThreadQueries()
            .build()
    }

    private fun validDrillCase(
        id: String = "drill_pe_01",
        topic: String = "Acute Pulmonary Embolism",
        stem: String = "A 56-year-old woman develops sudden dyspnea 5 days after hip surgery. HR 118 bpm, BP 82/50 mmHg, SpO2 88% on room air. What is the next best step?"
    ): SocraticDrillCase {
        return SocraticDrillCase(
            id = id,
            topic = topic,
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            stem = stem,
            options = listOf(
                SocraticDrillOption("A", "Order outpatient D-dimer testing"),
                SocraticDrillOption("B", "Give IV unfractionated heparin and obtain bedside echocardiography [CHECK]"),
                SocraticDrillOption("C", "Discharge on oral rivaroxaban"),
                SocraticDrillOption("D", "Wait for V/Q scan before therapy"),
                SocraticDrillOption("E", "Wait for lower-extremity compression ultrasound")
            ),
            correctOption = "B",
            diagnosisAndMechanism = "Massive pulmonary embolism causes acute RV pressure overload and obstructive shock. Empiric anticoagulation with bedside RV strain assessment precedes CTPA transport in unstable patients.",
            distractorEliminations = listOf(
                SocraticDistractorNote("A", "Appropriate in low pretest probability outpatients."),
                SocraticDistractorNote("B", "Correct for unstable massive PE requiring immediate action."),
                SocraticDistractorNote("C", "Appropriate in hemodynamically stable low-risk PE."),
                SocraticDistractorNote("D", "Appropriate in stable patients with contrast contraindication."),
                SocraticDistractorNote("E", "Appropriate for isolated stable DVT evaluation.")
            ),
            threeWayDiscrimination = "(1) Initial step: stabilize airway, breathing, circulation with oxygen. (2) Next best step: IV unfractionated heparin and bedside echocardiography. (3) Confirmatory test: CTPA once stabilized.",
            doseAndMonitoring = "Unfractionated heparin 80 units/kg IV bolus then 18 units/kg/h [CHECK]; route IV; duration until transition; monitor aPTT every 6 hours [CHECK]; avoid thrombolysis if active intracranial bleeding [HIGH].",
            pearl = "In unstable massive PE, stabilize and initiate empiric anticoagulation before CTPA transport.",
            guidelineSource = "ESC PE Guideline (year not verified)"
        )
    }

    private fun sampleCaseReport(): CaseAnalysisReport {
        return CaseAnalysisReport(
            triageAndRedFlags = "Immediate ABCDE triage; hypotension SBP 82 mmHg [CHECK].",
            history = "Sudden dyspnea 5 days post hip arthroplasty.",
            examinationWithVitals = "HR 118 bpm, BP 82/50 mmHg, SpO2 88% [CHECK].",
            differential = "Massive PE vs tension pneumothorax vs tamponade.",
            investigationsInTiers = "Tier 1: ECG, bedside echo. Tier 2: CTPA when stable.",
            severityClassification = "High-risk PE (SBP < 90 mmHg [HIGH]).",
            managementPhasesWithTimeTargets = "0-15 min [CHECK]: oxygen, IV access, UFH.",
            documentationSummary = "56F post-op shock and hypoxia, suspected high-risk PE.",
            guidelineNotes = "Ethiopian STG 2021"
        )
    }

    @Test
    fun migration_10_to_11_keepsEveryExistingRow_andCreatesTutorCaseTable(): Unit = runBlocking {
        val dbName = "test_migration_v10_to_v11.db"
        context.deleteDatabase(dbName)

        val v10Callback = object : SupportSQLiteOpenHelper.Callback(10) {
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
                        `vignetteId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL, `selectedOption` TEXT NOT NULL,
                        `isCorrect` INTEGER NOT NULL, `timeSpentSeconds` INTEGER NOT NULL,
                        `isUnanswered` INTEGER NOT NULL, `attemptedAt` INTEGER NOT NULL,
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
                        `hasExtractableText` INTEGER NOT NULL, `importedAt` INTEGER NOT NULL,
                        `lastPageRead` INTEGER NOT NULL DEFAULT 1,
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
                    """
                    CREATE TABLE IF NOT EXISTS `srs_state_v6` (
                        `item_type` TEXT NOT NULL, `item_id` TEXT NOT NULL, `stability` REAL NOT NULL,
                        `difficulty` REAL NOT NULL, `retrievability` REAL NOT NULL,
                        `last_review_at` INTEGER NOT NULL, `next_due_at` INTEGER NOT NULL,
                        `interval_days` INTEGER NOT NULL, `reps` INTEGER NOT NULL,
                        `lapses` INTEGER NOT NULL, `last_grade` INTEGER NOT NULL,
                        PRIMARY KEY(`item_type`, `item_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_leaf` (
                        `vignette_id` TEXT NOT NULL, `leaf_id` TEXT NOT NULL, `difficulty_tier` TEXT NOT NULL,
                        `trap_class` TEXT NOT NULL, `acuity` TEXT NOT NULL, `exam_families` TEXT NOT NULL,
                        `source` TEXT NOT NULL, `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    "INSERT INTO vignettes VALUES ('vig_v10','internal_medicine','ERMP 2027','HIGH','V10 Vignette','Existing clinical stem','A','B','C','D','E','B','Probe','Chain','A||no','Issue||I||L','Eth','Pearl','Followup',0,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignette_attempts VALUES ('vig_v10','internal_medicine','B',1,45,0,2000)"
                )
                db.execSQL(
                    "INSERT INTO notebook_notes VALUES ('note_v10','nb1','internal_medicine','V10 Note','Faculty','ERMP','Topic','Flag','HIGH','Body','Audit',1,0,3000,'',0,'')"
                )
                db.execSQL(
                    "INSERT INTO anki_cards VALUES ('card_v10','CLOZE_TSV','internal_medicine','Front','Back','Extra','HIGH',0,0,3000,'',0)"
                )
                db.execSQL(
                    "INSERT INTO tutor_messages VALUES (1,'assistant','Existing tutor message','Search Grounding','',4000)"
                )
                db.execSQL(
                    "INSERT INTO wrong_answer_logs VALUES ('vig_v10',5000,'internal_medicine','QBANK','A','B','KNOWLEDGE_GAP','Check threshold',45)"
                )
                db.execSQL(
                    "INSERT INTO vignette_leaf VALUES ('vig_v10','im-cardio-svt','L2','premature_closure','emergent','ERMP_2027','bundled',6000)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v10Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
            .addMigrations(
                MedMasteryDatabase.MIGRATION_10_11,
                MedMasteryDatabase.MIGRATION_11_12,
                MedMasteryDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        try {
            assertEquals("V10 Vignette", migratedDb.vignetteDao().getById("vig_v10")?.title)
            assertEquals(1, migratedDb.vignetteAttemptDao().getAllOnce().size)
            assertEquals(1, migratedDb.notebookNoteDao().getAllOnce().size)
            assertEquals(1, migratedDb.ankiCardDao().getAllOnce().size)
            assertEquals(1, migratedDb.tutorMessageDao().getAllOnce().size)
            assertEquals(1, migratedDb.wrongAnswerLogDao().getAllOnce().size)
            assertEquals(1, migratedDb.vignetteLeafDao().getAllOnce().size)
            assertTrue(migratedDb.tutorCaseDao().getAllOnce().isEmpty())

            val entity = TutorCaseCodec.fromDrillCase(validDrillCase(id = "mig_check"), createdAt = 9000L)
            migratedDb.tutorCaseDao().upsert(entity)
            val saved = migratedDb.tutorCaseDao().getById(entity.id)
            assertNotNull(saved)
            assertEquals(TutorCaseMode.DRILL, saved?.mode)
            assertEquals(false, saved?.savedToQbank)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun completedDrillAndCaseAnalysis_persistAcrossReopen_newestFirst_searchAndDelete(): Unit = runBlocking {
        val dbName = "test_tutor_case_persist.db"
        context.deleteDatabase(dbName)

        var db = openFileDb(dbName)
        var repo = MedRepository(db, context)

        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { topic, _, _ -> validDrillCase(id = "d_persist", topic = topic) },
            analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
            onSaveTutorCase = { repo.saveTutorCase(it) }
        )

        coordinator.startOrNextDrill(
            topic = "Acute Pulmonary Embolism",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            nowMillis = 1_766_000_001_000L
        )
        coordinator.analyzeCase(
            caseText = "A 68-year-old man presents with crushing chest pain and hypotension.",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            nowMillis = 1_766_000_005_000L
        )

        db.close()

        // Reopen database & repository (simulating leaving the screen and restarting the app)
        db = openFileDb(dbName)
        repo = MedRepository(db, context)

        try {
            val loaded = db.tutorCaseDao().getAllOnce()
            assertEquals(2, loaded.size)
            assertEquals(TutorCaseMode.CASE, loaded[0].mode)
            assertEquals(TutorCaseMode.DRILL, loaded[1].mode)

            // Verify UI renders newest first, filters by search, and supports delete
            var currentCases by mutableStateOf(loaded)
            var query by mutableStateOf("")

            composeRule.setContent {
                MedMasteryTheme {
                    val visibleCases = if (query.isBlank()) {
                        currentCases
                    } else {
                        currentCases.filter {
                            it.topic.contains(query, ignoreCase = true) ||
                                it.stemOrCase.contains(query, ignoreCase = true)
                        }
                    }
                    SocraticTutorScreen(
                        messages = emptyList(),
                        verifiedKeys = emptySet(),
                        tutorState = AiTaskState.Idle,
                        selectedExamTrack = ExamTrack.USMLE_STEP_3,
                        onSendPrompt = { _, _, _, _ -> },
                        onToggleVerified = { _, _ -> },
                        onClearChat = {},
                        tutorCases = visibleCases,
                        tutorCasesSearchQuery = query,
                        onTutorCasesSearchQueryChange = { query = it },
                        onDeleteTutorCase = { deleteId ->
                            runBlocking { repo.deleteTutorCase(deleteId) }
                            currentCases = currentCases.filterNot { it.id == deleteId }
                        }
                    )
                }
            }

            composeRule.onNodeWithTag("tutor_mode_tab_cases").performClick()
            composeRule.waitForIdle()

            val headerBottom = composeRule.onNodeWithTag("tutor_cases_header_card")
                .fetchSemanticsNode().boundsInRoot.bottom
            val newestTag = "tutor_case_card_${loaded[0].id}"
            val olderTag = "tutor_case_card_${loaded[1].id}"
            val newestBounds = composeRule.onNodeWithTag(newestTag).fetchSemanticsNode().boundsInRoot
            assertTrue("Expected newest case below header", newestBounds.top >= headerBottom - 1f)

            // Older item sits below newest item
            composeRule.onNodeWithTag("tutor_cases_list").performScrollToNode(hasTestTag(olderTag))
            composeRule.onNodeWithTag(olderTag).assertIsDisplayed()

            // Search filters down to the PE drill
            composeRule.onNodeWithTag("tutor_cases_list").performScrollToNode(hasTestTag("tutor_cases_header_card"))
            composeRule.onNodeWithTag("tutor_cases_search_input").performTextInput("Pulmonary")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("tutor_cases_list").performScrollToNode(hasTestTag(olderTag))
            composeRule.onNodeWithTag(olderTag).assertIsDisplayed()
            composeRule.onAllNodesWithTag(newestTag).assertCountEquals(0)

            // Delete removes it from UI and database
            composeRule.onNodeWithTag("tutor_cases_list")
                .performScrollToNode(hasTestTag("tutor_case_delete_${loaded[1].id}"))
            composeRule.onNodeWithTag("tutor_case_delete_${loaded[1].id}").performClick()
            composeRule.waitForIdle()
            assertEquals(1, db.tutorCaseDao().getAllOnce().size)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun saveToQBank_addsExactlyOneVignetteWithCheckAndTutorSource_andSavingTwiceAddsNothing(): Unit = runBlocking {
        val dbName = "test_tutor_case_save_once.db"
        context.deleteDatabase(dbName)
        val db = openFileDb(dbName)
        val repo = MedRepository(db, context)

        try {
            val coordinator = TutorStudioCoordinator(
                quotaStore = quotaStore,
                generateDrillCaseCall = { topic, _, _ -> validDrillCase(id = "d_save_once", topic = topic) },
                analyzeCaseCall = { _, _, _ -> sampleCaseReport() },
                onSaveTutorCase = { repo.saveTutorCase(it) }
            )

            coordinator.startOrNextDrill(
                topic = "Acute Pulmonary Embolism",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                nowMillis = 1_766_000_010_000L
            )

            val savedEntity = db.tutorCaseDao().getAllOnce().single()
            assertEquals(0, db.vignetteDao().count())

            // First Save to QBank succeeds and adds exactly 1 item
            val firstResult = repo.saveTutorCaseToQBank(savedEntity.id, nowMillis = 1_766_000_020_000L)
            assertTrue(firstResult is SaveTutorCaseToQBankResult.Saved)
            assertEquals(1, db.vignetteDao().count())

            val qbankItem = db.vignetteDao().getById(savedEntity.id)
            assertNotNull(qbankItem)
            assertEquals(ConfidenceTag.CHECK.name, qbankItem?.confidenceTag)
            assertTrue(qbankItem?.isAiGenerated == true)

            val detail = db.vignetteCaseDetailDao().getById(savedEntity.id)
            assertNotNull(detail)
            assertEquals("tutor", detail?.sourceFile)

            val refreshedCase = db.tutorCaseDao().getById(savedEntity.id)!!
            assertTrue(refreshedCase.savedToQbank)

            // Second Save to QBank adds nothing
            val secondResult = repo.saveTutorCaseToQBank(savedEntity.id, nowMillis = 1_766_000_030_000L)
            assertTrue(secondResult is SaveTutorCaseToQBankResult.AlreadySaved)
            assertEquals(1, db.vignetteDao().count())

            // UI reflects "Saved to QBank" and disables the button
            composeRule.setContent {
                MedMasteryTheme {
                    SocraticTutorScreen(
                        messages = emptyList(),
                        verifiedKeys = emptySet(),
                        tutorState = AiTaskState.Idle,
                        selectedExamTrack = ExamTrack.USMLE_STEP_3,
                        onSendPrompt = { _, _, _, _ -> },
                        onToggleVerified = { _, _ -> },
                        onClearChat = {},
                        tutorCases = listOf(refreshedCase),
                        onSaveTutorCaseToQBank = {}
                    )
                }
            }

            composeRule.onNodeWithTag("tutor_mode_tab_cases").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("tutor_cases_list")
                .performScrollToNode(hasTestTag("tutor_case_save_qbank_${refreshedCase.id}"))
            composeRule.onNodeWithTag("tutor_case_save_qbank_${refreshedCase.id}").assertIsNotEnabled()
            composeRule.onNodeWithText("Saved to QBank").assertIsDisplayed()
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun rejectedCase_showsReasonAndRemainsInTutorCasesList(): Unit = runBlocking {
        val dbName = "test_tutor_case_rejected.db"
        context.deleteDatabase(dbName)
        val db = openFileDb(dbName)
        val repo = MedRepository(db, context)

        try {
            // 1. A CASE analysis has no 5 MCQ options -> adapter rejects and keeps it in list
            val caseEntity = TutorCaseCodec.fromCaseAnalysis(
                caseText = "De-identified adult case with acute respiratory distress and fever.",
                report = sampleCaseReport(),
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.USMLE_STEP_3,
                createdAt = 1_766_000_040_000L
            )
            // 2. A DRILL containing forbidden buzzword ("classic") and <3 numbers -> validator rejects
            val invalidDrill = TutorCaseCodec.fromDrillCase(
                drillCase = validDrillCase(
                    id = "bad_drill",
                    stem = "A patient presents with classic chest pain. What is the diagnosis?"
                ),
                createdAt = 1_766_000_035_000L
            )
            repo.saveTutorCase(caseEntity)
            repo.saveTutorCase(invalidDrill)

            val caseSaveResult = repo.saveTutorCaseToQBank(caseEntity.id)
            assertTrue(caseSaveResult is SaveTutorCaseToQBankResult.Rejected)
            val caseReason = (caseSaveResult as SaveTutorCaseToQBankResult.Rejected).reason
            assertTrue(caseReason.isNotBlank())

            val drillSaveResult = repo.saveTutorCaseToQBank(invalidDrill.id)
            assertTrue(drillSaveResult is SaveTutorCaseToQBankResult.Rejected)
            val drillReason = (drillSaveResult as SaveTutorCaseToQBankResult.Rejected).reason
            assertTrue(drillReason.contains("classic", ignoreCase = true) || drillReason.contains("3 numbers"))

            assertEquals(0, db.vignetteDao().count())
            assertEquals(2, db.tutorCaseDao().getAllOnce().size)
            assertFalse(db.tutorCaseDao().getById(caseEntity.id)!!.savedToQbank)
            assertFalse(db.tutorCaseDao().getById(invalidDrill.id)!!.savedToQbank)

            var errorsById by mutableStateOf<Map<String, String>>(emptyMap())
            val allCases = db.tutorCaseDao().getAllOnce()

            composeRule.setContent {
                MedMasteryTheme {
                    SocraticTutorScreen(
                        messages = emptyList(),
                        verifiedKeys = emptySet(),
                        tutorState = AiTaskState.Idle,
                        selectedExamTrack = ExamTrack.USMLE_STEP_3,
                        onSendPrompt = { _, _, _, _ -> },
                        onToggleVerified = { _, _ -> },
                        onClearChat = {},
                        tutorCases = allCases,
                        tutorCaseSaveErrors = errorsById,
                        onSaveTutorCaseToQBank = { id ->
                            val res = runBlocking { repo.saveTutorCaseToQBank(id) }
                            if (res is SaveTutorCaseToQBankResult.Rejected) {
                                errorsById = errorsById + (id to res.reason)
                            }
                        }
                    )
                }
            }

            composeRule.onNodeWithTag("tutor_mode_tab_cases").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("tutor_cases_list")
                .performScrollToNode(hasTestTag("tutor_case_save_qbank_${caseEntity.id}"))
            composeRule.onNodeWithTag("tutor_case_save_qbank_${caseEntity.id}").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("tutor_cases_list")
                .performScrollToNode(hasTestTag("tutor_case_save_error_${caseEntity.id}"))
            composeRule.onNodeWithTag("tutor_case_save_error_${caseEntity.id}").assertIsDisplayed()
            composeRule.onNodeWithTag("tutor_cases_list")
                .performScrollToNode(hasTestTag("tutor_case_card_${caseEntity.id}"))
            composeRule.onNodeWithTag("tutor_case_card_${caseEntity.id}").assertIsDisplayed()
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }
}
