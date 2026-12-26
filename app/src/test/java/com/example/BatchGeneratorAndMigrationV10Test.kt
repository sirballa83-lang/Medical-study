package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.BatchGeneratedItemResult
import com.example.data.ai.ClinicalCorrectnessReport
import com.example.data.ai.ClinicalValidationStatus
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AskQuotaStore
import com.example.data.local.BatchGeneratorCoordinator
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.TopicTreeLoader
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.local.VignetteEntity
import com.example.data.local.VignetteLeafEntity
import com.example.data.local.VignetteLeafSource
import com.example.data.model.BATCH_GENERATION_DAILY_LIMIT
import com.example.data.model.BatchGenerationPlanner
import com.example.data.model.BatchGenerationState
import com.example.data.model.BlockMode
import com.example.data.model.QBANK_PROGRESS_TARGET
import com.example.data.model.TestSessionEngine
import com.example.data.model.TopicLeaf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BatchGeneratorAndMigrationV10Test {

    private fun validItemJson(
        id: String = "leaf-draft",
        title: String = "Acute Hyperkalemia with Peaked T Waves",
        subject: String = "internal_medicine",
        stem: String = "A 58-year-old man with chronic kidney disease presents with weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and serum potassium is 6.9 mmol/L. ECG shows peaked T waves and widened QRS. What is the next best step?"
    ): String {
        return """
            {
              "id": "$id",
              "title": "$title",
              "subject": "$subject",
              "exam_tracks": "ERMP_2027,USMLE_3",
              "confidence_tag": "CHECK",
              "stem": "$stem",
              "options": [
                {"label": "A", "text": "IV calcium gluconate", "correct": true},
                {"label": "B", "text": "Oral sodium polystyrene sulfonate alone", "correct": false},
                {"label": "C", "text": "Repeat potassium tomorrow", "correct": false},
                {"label": "D", "text": "IV normal saline bolus only", "correct": false},
                {"label": "E", "text": "Oral furosemide alone", "correct": false}
              ],
              "probe": "Which intervention immediately stabilizes cardiac membrane excitability?",
              "deductive_chain": [
                "Serum potassium of 6.9 mmol/L with widened QRS indicates severe hyperkalemia with cardiotoxicity.",
                "Immediate myocardial membrane stabilization is required before shifting or removing potassium.",
                "IV calcium gluconate antagonizes potassium-induced depolarization within minutes."
              ],
              "option_analysis": [
                {"option_letter": "A", "verdict": "CORRECT", "reason": "Stabilizes myocardial membrane immediately.", "scenario_where_correct": "Current case with ECG changes."},
                {"option_letter": "B", "verdict": "DISTRACTOR", "reason": "Too slow for acute ECG toxicity.", "scenario_where_correct": "Chronic mild hyperkalemia without ECG changes."},
                {"option_letter": "C", "verdict": "DISTRACTOR", "reason": "Unsafe given widened QRS.", "scenario_where_correct": "Suspected pseudohyperkalemia without ECG changes."},
                {"option_letter": "D", "verdict": "DISTRACTOR", "reason": "Does not stabilize membrane excitability.", "scenario_where_correct": "Volume depletion without severe hyperkalemia."},
                {"option_letter": "E", "verdict": "DISTRACTOR", "reason": "Too slow and ineffective acutely in CKD.", "scenario_where_correct": "Non-urgent volume overload with preserved renal response."}
              ],
              "three_way": {
                "initial_step": "Continuous telemetry and IV calcium gluconate",
                "next_best_step": "IV insulin with dextrose to shift potassium intracellularly",
                "confirmatory_test": "Repeat ECG and serial serum potassium"
              },
              "guideline_matrix": [
                {
                  "issue": "Emergency hyperkalemia with ECG changes",
                  "ethiopian_stg_2021": "not verified",
                  "international": "IV calcium gluconate first-line membrane stabilization",
                  "year": "not verified",
                  "tag": "CHECK"
                }
              ],
              "dose_monitoring": {
                "agent": "Calcium gluconate 10%",
                "dose": "not verified [CHECK]",
                "route": "IV",
                "duration": "Single slow infusion, repeat if ECG persists",
                "monitoring": "Continuous ECG monitoring",
                "contraindication": "Severe hypercalcemia",
                "tag": "CHECK"
              },
              "transfer_question": "What changes if the patient has no ECG changes and K is 5.6 mmol/L?",
              "pearl": "Stabilize the heart first whenever hyperkalemia alters the ECG."
            }
        """.trimIndent()
    }

    private fun testLeaves(): List<TopicLeaf> = listOf(
        TopicLeaf(
            leafId = "im-renal-hyperkalemia",
            name = "Hyperkalemia",
            specialtyTrack = "internal_medicine",
            examFamilies = listOf("ERMP_2027", "USMLE_3"),
            newItemsTarget = 4
        ),
        TopicLeaf(
            leafId = "im-cardio-afib",
            name = "Atrial Fibrillation",
            specialtyTrack = "internal_medicine",
            examFamilies = listOf("ERMP_2027", "USMLE_3"),
            newItemsTarget = 4
        ),
        TopicLeaf(
            leafId = "im-pulm-asthma",
            name = "Asthma",
            specialtyTrack = "internal_medicine",
            examFamilies = listOf("ERMP_2027"),
            newItemsTarget = 4
        )
    )

    private fun createInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun clearBatchPrefs(context: Context) {
        context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `batch saves only valid items and reports rejected reasons`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        val cloudSaved = mutableListOf<String>()

        var callIdx = 0
        val responses = listOf(
            validItemJson(title = "Valid Case One"),
            "not valid json at all",
            validItemJson(
                title = "Buzzword Invalid Case",
                stem = "A 58-year-old man has classic symptoms with BP 110/70 mmHg and potassium 6.9 mmol/L."
            )
        )

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = { cloudSaved.add(it.id) },
            generateItemJson = { _, _ -> responses[callIdx++] },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val result = coordinator.runBatch(
                leaves = testLeaves(),
                specialtyTrack = "internal_medicine",
                requestedCount = 3
            )
            assertTrue(result is BatchGenerationState.Done)
            val summary = (result as BatchGenerationState.Done).summary
            assertEquals(1, summary.savedCount)
            assertEquals(2, summary.rejectedCount)
            assertEquals(1, summary.leavesCovered)
            assertEquals("parse error", summary.rejectedItems[0].reason)
            assertTrue(summary.rejectedItems[1].reason.contains("forbidden buzzword"))

            val savedVignettes = db.vignetteDao().getAllOnce()
            assertEquals(1, savedVignettes.size)
            assertEquals("CHECK", savedVignettes.first().confidenceTag)
            assertEquals("im-cardio-afib-0001", savedVignettes.first().id)
            assertEquals(listOf("im-cardio-afib-0001"), cloudSaved)

            val savedLeaves = db.vignetteLeafDao().getAllOnce()
            assertEquals(1, savedLeaves.size)
            assertEquals(VignetteLeafSource.BATCH, savedLeaves.first().source)
            assertEquals("im-cardio-afib", savedLeaves.first().leafId)
        } finally {
            db.close()
        }
    }

    @Test
    fun `duplicate title or stem is rejected as duplicate scenario`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)

        val existingStem = "A 58-year-old man with chronic kidney disease presents with weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and serum potassium is 6.9 mmol/L. What is the next best step?"
        var callIdx = 0
        val responses = listOf(
            validItemJson(title = "Scenario Alpha", stem = existingStem),
            validItemJson(
                title = "  scenario alpha  ",
                stem = "A 40-year-old woman presents with chest pain for 3 hours, heart rate 115 beats/min, BP 92/60 mmHg, and potassium 6.1 mmol/L. What is next?"
            ),
            validItemJson(
                title = "Scenario Beta",
                stem = "A 58-year-old man with chronic kidney disease presents with weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and serum potassium is 6.9 mmol/L. What is the next best step?"
            ),
            validItemJson(
                title = "Scenario Gamma Unique",
                stem = "A 66-year-old woman with diabetes presents for 5 hours with heart rate 52 beats/min, BP 100/64 mmHg, and potassium 6.5 mmol/L. What is the next best step?"
            )
        )

        val singleLeaf = listOf(
            TopicLeaf(
                leafId = "im-renal-hyperkalemia",
                name = "Hyperkalemia",
                specialtyTrack = "internal_medicine",
                examFamilies = listOf("ERMP_2027"),
                newItemsTarget = 4
            )
        )

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> responses[callIdx++] },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val result1 = coordinator.runBatch(
                leaves = singleLeaf,
                specialtyTrack = "internal_medicine",
                requestedCount = 2
            )
            val summary1 = (result1 as BatchGenerationState.Done).summary
            assertEquals(1, summary1.savedCount)
            assertEquals(1, summary1.rejectedCount)
            assertEquals("duplicate scenario", summary1.rejectedItems.first().reason)

            // Next run targets the same leaf (1 duplicate stem rejected, 1 unique saved)
            val result2 = coordinator.runBatch(
                leaves = singleLeaf,
                specialtyTrack = "internal_medicine",
                requestedCount = 2
            )
            val summary2 = (result2 as BatchGenerationState.Done).summary
            assertEquals(1, summary2.savedCount)
            assertEquals(1, summary2.rejectedCount)
            assertEquals("duplicate scenario", summary2.rejectedItems.first().reason)
        } finally {
            db.close()
        }
    }

    @Test
    fun `daily limit of 3 batches stops the fourth batch`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        var calls = 0

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { slot, _ ->
                calls++
                validItemJson(
                    title = "Unique Case $calls for ${slot.leaf.leafId}",
                    stem = "A ${30 + calls}-year-old patient presents for ${calls} hours with BP 120/80 mmHg and potassium 6.4 mmol/L. What is the next best step?"
                )
            },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            repeat(3) {
                val res = coordinator.runBatch(testLeaves(), "internal_medicine", requestedCount = 2)
                assertTrue(res is BatchGenerationState.Done)
            }
            assertEquals(0, coordinator.getRemainingBatchesToday(1_700_000_000_000L))
            val callsBeforeFourth = calls
            val fourth = coordinator.runBatch(testLeaves(), "internal_medicine", requestedCount = 2)
            assertTrue(fourth is BatchGenerationState.Error)
            assertTrue((fourth as BatchGenerationState.Error).message.contains("Daily batch limit"))
            assertEquals(callsBeforeFourth, calls)
        } finally {
            db.close()
        }
    }

    @Test
    fun `leaves with zero items are picked first with max two per leaf`() {
        val leaves = testLeaves()
        val existingRows = listOf(
            VignetteLeafEntity(
                vignetteId = "im-cardio-afib-0001",
                leafId = "im-cardio-afib",
                difficultyTier = "L2",
                trapClass = "premature_closure",
                acuity = "routine",
                examFamilies = "ERMP_2027",
                source = VignetteLeafSource.BUNDLED,
                createdAt = 1L
            ),
            VignetteLeafEntity(
                vignetteId = "im-pulm-asthma-0001",
                leafId = "im-pulm-asthma",
                difficultyTier = "L3",
                trapClass = "stewardship_violation",
                acuity = "urgent",
                examFamilies = "ERMP_2027",
                source = VignetteLeafSource.BATCH,
                createdAt = 2L
            )
        )

        val slots = BatchGenerationPlanner.selectBatchSlots(
            leaves = leaves,
            existingLeafRows = existingRows,
            specialtyTrack = "internal_medicine",
            requestedCount = 6
        )

        // Slot 5 is emergent. None of these leaves is on EMERGENT_LEAF_IDS, so the slot is unfilled.
        assertEquals(5, slots.size)
        // Zero-item leaf (hyperkalemia) must come first, capped at 2 items
        assertEquals("im-renal-hyperkalemia", slots[0].leaf.leafId)
        assertEquals("im-renal-hyperkalemia", slots[1].leaf.leafId)
        // Next: afib has 1 total / 4 remaining; asthma has 1 total / 3 remaining
        assertEquals("im-cardio-afib", slots[2].leaf.leafId)
        assertEquals("im-cardio-afib", slots[3].leaf.leafId)
        assertEquals("im-pulm-asthma", slots[4].leaf.leafId)
        val unfilledSlots = BatchGenerationPlanner.lastUnfilledSlots
        assertEquals(1, unfilledSlots.size)
        assertEquals(5, unfilledSlots[0].slotNumberInBatch)
        assertEquals("emergent", unfilledSlots[0].acuity)
        // Attribute rotation
        assertEquals("L2", slots[0].difficultyTier)
        assertEquals("L3", slots[1].difficultyTier)
        assertEquals("L3", slots[2].difficultyTier)
        assertEquals("L4", slots[3].difficultyTier)
    }

    @Test
    fun `migration 9 to 10 preserves existing vignettes attempts notes and anki cards`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v9_v10_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v9Callback = object : SupportSQLiteOpenHelper.Callback(9) {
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
                    "INSERT INTO vignettes VALUES ('vig_keep','internal_medicine','ERMP 2027','HIGH','Keep Me','Existing stem','A','B','C','D','E','B','Probe','Chain','A||no','Issue||I||L','Eth','Pearl','Followup',0,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignette_attempts VALUES ('vig_keep','internal_medicine','B',1,30,0,2000)"
                )
                db.execSQL(
                    "INSERT INTO notebook_notes VALUES ('note_keep','nb1','internal_medicine','Keep Note','Faculty','ERMP','Topic','Flag','HIGH','Body','Audit',1,0,3000,'',0,'')"
                )
                db.execSQL(
                    "INSERT INTO anki_cards VALUES ('card_keep','CLOZE_TSV','internal_medicine','Front','Back','Extra','HIGH',0,0,3000,'',0)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v9Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
            .addMigrations(
                MedMasteryDatabase.MIGRATION_9_10,
                MedMasteryDatabase.MIGRATION_10_11,
                MedMasteryDatabase.MIGRATION_11_12,
                MedMasteryDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        try {
            assertEquals("Keep Me", migratedDb.vignetteDao().getById("vig_keep")?.title)
            assertEquals(1, migratedDb.vignetteAttemptDao().getAllOnce().size)
            assertEquals(1, migratedDb.notebookNoteDao().getAllOnce().size)
            assertEquals(1, migratedDb.ankiCardDao().getAllOnce().size)
            assertTrue(migratedDb.vignetteLeafDao().getAllOnce().isEmpty())

            migratedDb.vignetteLeafDao().insert(
                VignetteLeafEntity(
                    vignetteId = "leaf-0001",
                    leafId = "leaf",
                    difficultyTier = "L2",
                    trapClass = "premature_closure",
                    acuity = "routine",
                    examFamilies = "ERMP_2027",
                    source = VignetteLeafSource.BATCH,
                    createdAt = 5000L
                )
            )
            assertNotNull(migratedDb.vignetteLeafDao().getAllOnce().firstOrNull())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `running a batch leaves existing vignettes attempts notes and anki cards unchanged`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)

        val originalVignette = VignetteEntity(
            id = "orig_01",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP 2027",
            confidenceTag = "HIGH",
            title = "Original Case",
            clinicalVignette = "Original clinical stem",
            optionA = "A", optionB = "B", optionC = "C", optionD = "D", optionE = "E",
            correctOption = "A",
            phase1ProbeHint = "Probe",
            phase2DeductiveChain = "Chain",
            phase3DistractorAudit = "Audit",
            phase4RevisionRows = "Rows",
            ethiopianVsInternational = "Eth",
            phase5SynapseLink = "Link",
            similarConceptFollowup = "Followup",
            createdAt = 10L
        )
        val originalAttempt = VignetteAttemptEntity(
            vignetteId = "orig_01",
            subjectTrackId = "internal_medicine",
            selectedOption = "A",
            isCorrect = true,
            timeSpentSeconds = 42,
            isUnanswered = false,
            attemptedAt = 20L
        )
        val originalNote = NotebookNoteEntity(
            id = "orig_note",
            notebookId = "nb_1",
            subjectTrackId = "internal_medicine",
            title = "Original Note",
            speakerFaculty = "Faculty",
            examFocus = "ERMP",
            primaryTopics = "Cardiology",
            auditFlag = "",
            confidenceTag = "HIGH",
            cleanedMarkdown = "Kept intact",
            auditCorrectionNote = "",
            isBookmarked = true,
            isUserIngested = false,
            createdAt = 30L
        )
        val originalCard = AnkiCardEntity(
            id = "orig_card",
            track = "CLOZE_TSV",
            subjectTrackId = "internal_medicine",
            front = "Original front",
            back = "Original back",
            extra = "Original extra",
            confidenceTag = "HIGH",
            isAiGenerated = false,
            createdAt = 40L
        )

        db.vignetteDao().insert(originalVignette)
        db.vignetteAttemptDao().upsertAttempt(originalAttempt)
        db.notebookNoteDao().insert(originalNote)
        db.ankiCardDao().insert(originalCard)

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> validItemJson(title = "New Generated Item") },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val res = coordinator.runBatch(testLeaves(), "internal_medicine", requestedCount = 2)
            assertTrue(res is BatchGenerationState.Done)
            val summary = (res as BatchGenerationState.Done).summary
            assertTrue(summary.unfilledSlots.isEmpty())
            assertTrue(summary.stoppedReason?.contains("Unfilled slots:") != true)
            assertTrue(summary.validationWarnings.none { it.contains("Unfilled slots:") })

            assertEquals(originalVignette, db.vignetteDao().getById("orig_01"))
            assertEquals(listOf(originalAttempt), db.vignetteAttemptDao().getAllOnce())
            assertEquals(listOf(originalNote), db.notebookNoteDao().getAllOnce())
            assertEquals(listOf(originalCard), db.ankiCardDao().getAllOnce())
        } finally {
            db.close()
        }
    }

    @Test
    fun `topic_tree asset parses cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val leaves = TopicTreeLoader.loadOnce(context)
        assertTrue(leaves.isNotEmpty())
        assertTrue(leaves.all { it.leafId.isNotBlank() && it.name.isNotBlank() && it.specialtyTrack.isNotBlank() })
    }

    @Test
    fun `timeout on one item continues to next slot and lists timed out item in summary`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        var callCount = 0

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { slot, _ ->
                callCount++
                if (callCount == 1) {
                    withTimeout(10L) {
                        delay(1_000L)
                    }
                    ""
                } else {
                    validItemJson(
                        title = "Second Slot After Timeout",
                        stem = "A 64-year-old woman with CKD presents for 3 hours with heart rate 50 beats/min, BP 104/66 mmHg, and serum potassium 6.7 mmol/L. ECG shows peaked T waves for ${slot.leaf.leafId}. What is the next best step?"
                    )
                }
            },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val result = coordinator.runBatch(
                leaves = testLeaves(),
                specialtyTrack = "internal_medicine",
                requestedCount = 2
            )
            assertEquals(2, callCount)
            assertTrue(result is BatchGenerationState.Done)
            val summary = (result as BatchGenerationState.Done).summary
            assertEquals(1, summary.savedCount)
            assertEquals(1, summary.rejectedCount)
            assertEquals(1, summary.leavesCovered)
            assertEquals("timed out: Atrial Fibrillation #1", summary.rejectedItems.single().reason)
            assertNotNull(summary.stoppedReason)
            assertTrue(summary.stoppedReason!!.contains("Timed out (1): Atrial Fibrillation #1"))
            assertTrue(summary.validationWarnings.contains("Timed out (1): Atrial Fibrillation #1"))
            assertEquals(
                BATCH_GENERATION_DAILY_LIMIT - 1,
                coordinator.getRemainingBatchesToday(1_700_000_000_000L)
            )
            assertEquals(1, db.vignetteDao().getAllOnce().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `cancelling batch job returns cancelled summary and refunds quota when nothing saved`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        val started = CompletableDeferred<Unit>()
        var batchResult: BatchGenerationState? = null

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ ->
                started.complete(Unit)
                awaitCancellation()
            },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val job = launch {
                batchResult = coordinator.runBatch(
                    leaves = testLeaves(),
                    specialtyTrack = "internal_medicine",
                    requestedCount = 2
                )
            }
            started.await()
            job.cancelAndJoin()

            assertTrue(batchResult is BatchGenerationState.Done)
            val summary = (batchResult as BatchGenerationState.Done).summary
            assertEquals(0, summary.savedCount)
            assertEquals("Cancelled", summary.stoppedReason)
            assertEquals(
                BATCH_GENERATION_DAILY_LIMIT,
                coordinator.getRemainingBatchesToday(1_700_000_000_000L)
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `qbank progress target equals 5000`() {
        assertEquals(5000, QBANK_PROGRESS_TARGET)
    }

    @Test
    fun `fallback item is saved as draft with CHECK confidence and is not verified`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        val fallbackProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = true,
            searchToolAttached = true,
            searchInvoked = false
        )

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> "" },
            generateItemWithProvenance = { _, _ ->
                BatchGeneratedItemResult(
                    rawJson = validItemJson(title = "Fallback Draft Case"),
                    usedFallbackModel = true,
                    provenance = fallbackProv
                )
            },
            saveBatchVignetteWithMetadata = repo::saveBatchVignetteWithMetadata,
            nowProvider = { 1_700_000_000_000L }
        )

        val singleSlotLeaf = listOf(testLeaves().first().copy(newItemsTarget = 1))
        try {
            val result = coordinator.runBatch(singleSlotLeaf, "internal_medicine", requestedCount = 2)
            assertTrue(result is BatchGenerationState.Done)
            val summary = (result as BatchGenerationState.Done).summary
            assertEquals(1, summary.savedCount)
            assertEquals(1, summary.fallbackCount)
            assertEquals(0, summary.groundedItemCount)
            assertEquals(0, summary.rejectedCount)
            assertTrue(summary.validationWarnings.contains("Fallback model draft: verify before use."))
            assertTrue(summary.stoppedReason!!.contains("fallback drafts (1): Fallback Draft Case"))
            assertTrue(!summary.stoppedReason.contains("held", ignoreCase = true))

            val saved = db.vignetteDao().getAllOnce().single()
            assertEquals("CHECK", saved.confidenceTag)
            assertTrue(saved.isAiGenerated)
            val detail = db.vignetteCaseDetailDao().getById(saved.id)!!
            assertEquals(VignetteCaseDetailStatus.DRAFT, detail.status)
            assertEquals("", detail.verifiedBy)
            assertEquals(0L, detail.verifiedOn)
            val audit = db.vignetteCitationAuditDao().getById(saved.id)!!
            assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, audit.citationStatus)
        } finally {
            db.close()
        }
    }

    @Test
    fun `draft item is excluded from Test mode and eligible in Practice mode while generic CHECK stays eligible`() {
        val draftDetails = mapOf(
            "v_draft" to VignetteCaseDetailEntity(
                vignetteId = "v_draft",
                status = VignetteCaseDetailStatus.DRAFT
            ),
            "v_verified" to VignetteCaseDetailEntity(
                vignetteId = "v_verified",
                status = VignetteCaseDetailStatus.CLINICIAN_VERIFIED
            )
        )

        assertTrue(
            !TestSessionEngine.isVignetteEligibleForMode(
                vignetteId = "v_draft",
                mode = BlockMode.TEST,
                caseDetailsById = draftDetails,
                confidenceTag = "CHECK"
            )
        )
        assertTrue(
            TestSessionEngine.isVignetteEligibleForMode(
                vignetteId = "v_draft",
                mode = BlockMode.PRACTICE,
                caseDetailsById = draftDetails,
                confidenceTag = "CHECK"
            )
        )
        assertTrue(
            TestSessionEngine.isVignetteEligibleForMode(
                vignetteId = "v_verified",
                mode = BlockMode.TEST,
                caseDetailsById = draftDetails,
                confidenceTag = "HIGH"
            )
        )
        // Generic CHECK item without a DRAFT detail row remains eligible in Test mode
        assertTrue(
            TestSessionEngine.isVignetteEligibleForMode(
                vignetteId = "v_generic_check",
                mode = BlockMode.TEST,
                caseDetailsById = draftDetails,
                confidenceTag = "CHECK"
            )
        )
    }

    @Test
    fun `primary item keeps grounded behavior and null correctness report is still rejected`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        val passedReport = ClinicalCorrectnessReport(
            status = ClinicalValidationStatus.CLINICAL_RULE_CHECK_PASSED,
            summaryChips = listOf("Passed"),
            findings = emptyList(),
            clinicianReviewRequired = true,
            pathway = "batch_generation"
        )
        val primaryProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("WHO — https://www.who.int"),
            clinicalValidationReport = passedReport
        )
        val nullReportProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true
        )
        var idx = 0
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> "" },
            generateItemWithProvenance = { _, _ ->
                if (idx++ == 0) {
                    BatchGeneratedItemResult(
                        rawJson = validItemJson(title = "Primary Grounded Item"),
                        groundingSources = listOf("WHO — https://www.who.int"),
                        usedFallbackModel = false,
                        provenance = primaryProv
                    )
                } else {
                    BatchGeneratedItemResult(
                        rawJson = validItemJson(title = "Primary Null Report Item"),
                        usedFallbackModel = false,
                        provenance = nullReportProv
                    )
                }
            },
            saveBatchVignetteWithMetadata = repo::saveBatchVignetteWithMetadata,
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val result = coordinator.runBatch(testLeaves(), "internal_medicine", requestedCount = 2)
            assertTrue(result is BatchGenerationState.Done)
            val summary = (result as BatchGenerationState.Done).summary
            assertEquals(1, summary.savedCount)
            assertEquals(1, summary.groundedItemCount)
            assertEquals(0, summary.fallbackCount)
            assertEquals(1, summary.rejectedCount)
            assertTrue(summary.validationWarnings.none { it == "Fallback model draft: verify before use." })
            assertEquals("correctness check failed: null result", summary.rejectedItems.single().reason)
        } finally {
            db.close()
        }
    }

    @Test
    fun `quota error stops immediately without trying remaining slots refunds batch and names model`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        var calls = 0

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ ->
                calls++
                throw RuntimeException(
                    "HTTP 429 RESOURCE_EXHAUSTED: You exceeded your current quota for model: gemini-2.5-flash. Please retry in 45s."
                )
            },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val result = coordinator.runBatch(testLeaves(), "internal_medicine", requestedCount = 3)
            assertEquals(1, calls)
            assertTrue(result is BatchGenerationState.Error)
            val error = result as BatchGenerationState.Error
            val summary = error.summary!!
            assertEquals(0, summary.savedCount)
            assertEquals(0, summary.rejectedCount)
            assertEquals(
                "Stopped: Gemini quota reached for gemini-2.5-flash. Retry after 45s.",
                error.message
            )
            assertEquals(
                "Stopped: Gemini quota reached for gemini-2.5-flash. Retry after 45s. Saved: 0, rejected: 0.",
                summary.stoppedReason
            )
            assertTrue(!summary.stoppedReason!!.contains("Cancelled", ignoreCase = true))
            assertEquals(
                BATCH_GENERATION_DAILY_LIMIT,
                coordinator.getRemainingBatchesToday(1_700_000_000_000L)
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `quota error without retry delay defaults to the daily reset`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        clearBatchPrefs(context)
        val db = createInMemoryDb(context)
        val repo = MedRepository(db, context)
        val quotaStore = AskQuotaStore(context)
        var calls = 0

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repo::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repo::getVignetteSummariesForLeaf,
            saveBatchVignette = repo::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ ->
                calls++
                throw RuntimeException("RESOURCE_EXHAUSTED for gemini-3.5-flash-lite")
            },
            nowProvider = { 1_700_000_000_000L }
        )

        try {
            val result = coordinator.runBatch(testLeaves(), "internal_medicine", requestedCount = 2)
            assertEquals(1, calls)
            assertTrue(result is BatchGenerationState.Error)
            val error = result as BatchGenerationState.Error
            assertEquals(
                "Stopped: Gemini quota reached for gemini-3.5-flash-lite. Retry after the daily reset.",
                error.message
            )
            assertTrue(!error.summary!!.stoppedReason!!.contains("Cancelled", ignoreCase = true))
            assertEquals(
                BATCH_GENERATION_DAILY_LIMIT,
                coordinator.getRemainingBatchesToday(1_700_000_000_000L)
            )
        } finally {
            db.close()
        }
    }
}
