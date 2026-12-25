package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CaseDetailTypeConverters
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.model.DoseMonitoringSpec
import com.example.data.model.GuidelineMatrixRow
import com.example.data.model.OptionAnalysisItem
import com.example.data.model.ThreeWayBranch
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4ChangeControlImportAndMigrationTest {

    private fun createInMemoryV8Db(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun validOptionArrayJson(correctLabel: String = "B"): String {
        val entries = listOf(
            "A" to "Start oral amoxicillin outpatient",
            "B" to "Administer IV ceftriaxone plus azithromycin and oxygen",
            "C" to "Discharge with cough suppressant only",
            "D" to "Order elective outpatient spirometry next month",
            "E" to "Start oral prednisolone monotherapy"
        ).joinToString(",") { (label, text) ->
            """{"label":"$label","text":"$text","correct":${label == correctLabel}}"""
        }
        return "[$entries]"
    }

    private fun validOptionAnalysisJson(): String {
        return listOf("A", "B", "C", "D", "E").joinToString(",") { letter ->
            val verdict = if (letter == "B") "CORRECT" else "DISTRACTOR"
            """{"option_letter":"$letter","verdict":"$verdict","reason":"Reason for $letter","scenario_where_correct":"Scenario for $letter"}"""
        }.let { "[$it]" }
    }

    private fun buildValidQuestionJson(
        id: String = "q_pna_01",
        title: String = "Severe Community-Acquired Pneumonia",
        subject: String = "internal_medicine",
        stem: String = "A 64-year-old man presents with 4 days of fever to 39.2 C, respiratory rate 32 breaths/min, BP 88/56 mmHg, and right lower lobe consolidation.",
        optionsJson: String = validOptionArrayJson("B"),
        explicitCorrect: String? = null,
        probe: String = "Which severity markers and guideline triggers dictate immediate inpatient parenteral therapy?",
        deductiveChain: List<String> = listOf(
            "Hypotension and tachypnea fulfill severe CAP criteria.",
            "Immediate parenteral beta-lactam plus macrolide covers typical and atypical pathogens.",
            "Supplemental oxygen targets normoxemia."
        ),
        guidelineYear: String = "not verified",
        internationalText: String = "IDSA/ATS CAP Guideline",
        ethiopianStgText: String = "Ethiopian STG Severe Pneumonia",
        extraCitationsJson: String = ""
    ): String {
        val correctField = if (explicitCorrect != null) """"correct":"$explicitCorrect",""" else ""
        val chainJson = deductiveChain.joinToString(",") { "\"$it\"" }
        return """
            {
              "id": "$id",
              "title": "$title",
              "subject": "$subject",
              "stem": "$stem",
              "options": $optionsJson,
              $correctField
              "probe": "$probe",
              "deductive_chain": [$chainJson],
              "option_analysis": ${validOptionAnalysisJson()},
              "three_way": {
                "initial_step": "Airway, oxygen, and IV access",
                "next_best_step": "Blood cultures and empiric IV antibiotics",
                "confirmatory_test": "Chest radiograph and procalcitonin"
              },
              "guideline_matrix": [
                {
                  "issue": "Empiric severe CAP therapy",
                  "ethiopian_stg_2021": "$ethiopianStgText",
                  "international": "$internationalText",
                  "year": "$guidelineYear",
                  "tag": "HIGH"
                }
              ],
              "dose_monitoring": {
                "agent": "Ceftriaxone",
                "dose": "2 g IV",
                "route": "Intravenous",
                "duration": "5-7 days",
                "monitoring": "Vitals, oxygenation, renal function",
                "contraindication": "Severe cephalosporin anaphylaxis",
                "tag": "HIGH"
              },
              "transfer_question": "What changes if septic shock persists despite fluids?",
              "pearl": "CURB-65 >= 3 mandates urgent inpatient parenteral therapy."
              $extraCitationsJson
            }
        """.trimIndent()
    }

    @Test
    fun `migration 6 to 7 to 8 preserves existing tables and rows and adds citation audit table`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v6_v7_v8_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v6Callback = object : SupportSQLiteOpenHelper.Callback(6) {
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
                    "INSERT INTO vignettes VALUES ('vig_v6','internal_medicine','ERMP 2027','HIGH','Sepsis Legacy','A 55-year-old man with fever 39 C, HR 118/min, BP 84/50 mmHg','A','B','C','D','E','B','Probe','Step1\nStep2','A||no','Issue||Intl||Local','Eth','Pearl','Followup',0,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignette_attempts VALUES ('vig_v6','internal_medicine','B',1,45,0,2000)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v6Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
            .addMigrations(
                MedMasteryDatabase.MIGRATION_6_7,
                MedMasteryDatabase.MIGRATION_7_8,
                MedMasteryDatabase.MIGRATION_8_9,
                MedMasteryDatabase.MIGRATION_9_10,
                MedMasteryDatabase.MIGRATION_10_11,
                MedMasteryDatabase.MIGRATION_11_12,
                MedMasteryDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        try {
            val survivedVignette = migratedDb.vignetteDao().getById("vig_v6")
            assertNotNull(survivedVignette)
            assertEquals("Sepsis Legacy", survivedVignette?.title)

            val survivedAttempt = migratedDb.vignetteAttemptDao().getAllOnce()
            assertEquals(1, survivedAttempt.size)
            assertEquals("vig_v6", survivedAttempt.first().vignetteId)
            assertTrue(survivedAttempt.first().isCorrect)

            assertTrue(migratedDb.vignetteCaseDetailDao().getAllOnce().isEmpty())
            assertTrue(migratedDb.vignetteCitationAuditDao().getAllOnce().isEmpty())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 7 to 8 preserves vignette_case_detail rows and adds vignette_citation_audit`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v7_v8_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v7Callback = object : SupportSQLiteOpenHelper.Callback(7) {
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
                MedMasteryDatabase.MIGRATION_6_7.migrate(db)

                db.execSQL(
                    """
                    INSERT INTO vignette_case_detail VALUES (
                        'vig_v7', 'CLINICIAN_VERIFIED', 'batch_v7.json', 1, 'What is the initial probe?',
                        '["S1","S2","S3"]', '[]', '{"initial_step":"O2","next_best_step":"CT","confirmatory_test":"Biopsy"}',
                        '[]', '{}', 'Transfer?', 'Key pearl', 'Dr. Abebe', 123456789
                    )
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v7Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
            .addMigrations(
                MedMasteryDatabase.MIGRATION_7_8,
                MedMasteryDatabase.MIGRATION_8_9,
                MedMasteryDatabase.MIGRATION_9_10,
                MedMasteryDatabase.MIGRATION_10_11,
                MedMasteryDatabase.MIGRATION_11_12,
                MedMasteryDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()

        try {
            val detail = migratedDb.vignetteCaseDetailDao().getById("vig_v7")
            assertNotNull(detail)
            assertEquals(VignetteCaseDetailStatus.CLINICIAN_VERIFIED, detail?.status)
            assertEquals("Dr. Abebe", detail?.verifiedBy)
            assertEquals(123456789L, detail?.verifiedOn)
            assertTrue(migratedDb.vignetteCitationAuditDao().getAllOnce().isEmpty())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `adapter normalizes options array and rejects zero or multiple correct or non-5 options`() {
        val validArrJson = "[${buildValidQuestionJson(id = "q_arr")}]"
        val adapted = VignetteImportAdapter.adaptBatch(validArrJson)
        assertNull(adapted.fatalError)
        assertEquals(1, adapted.items.size)
        val item = adapted.items.first()
        assertTrue(item.adapterErrors.isEmpty())
        assertEquals("B", item.correctOption)
        assertEquals("Start oral amoxicillin outpatient", item.optionsMap["A"])
        assertEquals("Administer IV ceftriaxone plus azithromycin and oxygen", item.optionsMap["B"])

        // 0 correct options
        val zeroCorrectOpts = """
            [
              {"label":"A","text":"Opt A","correct":false},
              {"label":"B","text":"Opt B","correct":false},
              {"label":"C","text":"Opt C","correct":false},
              {"label":"D","text":"Opt D","correct":false},
              {"label":"E","text":"Opt E","correct":false}
            ]
        """.trimIndent()
        val zeroCorrectAdapted = VignetteImportAdapter.adaptBatch(
            "[${buildValidQuestionJson(id = "q_zero", optionsJson = zeroCorrectOpts)}]"
        )
        assertTrue(zeroCorrectAdapted.items.first().adapterErrors.any { it.contains("found 0") })

        // >1 correct options
        val twoCorrectOpts = """
            [
              {"label":"A","text":"Opt A","correct":true},
              {"label":"B","text":"Opt B","correct":true},
              {"label":"C","text":"Opt C","correct":false},
              {"label":"D","text":"Opt D","correct":false},
              {"label":"E","text":"Opt E","correct":false}
            ]
        """.trimIndent()
        val twoCorrectAdapted = VignetteImportAdapter.adaptBatch(
            "[${buildValidQuestionJson(id = "q_two", optionsJson = twoCorrectOpts)}]"
        )
        assertTrue(twoCorrectAdapted.items.first().adapterErrors.any { it.contains("found 2") })

        // != 5 options
        val fourOpts = """
            [
              {"label":"A","text":"Opt A","correct":true},
              {"label":"B","text":"Opt B","correct":false},
              {"label":"C","text":"Opt C","correct":false},
              {"label":"D","text":"Opt D","correct":false}
            ]
        """.trimIndent()
        val fourOptsAdapted = VignetteImportAdapter.adaptBatch(
            "[${buildValidQuestionJson(id = "q_four", optionsJson = fourOpts)}]"
        )
        assertTrue(fourOptsAdapted.items.first().adapterErrors.any { it.contains("exactly 5") })

        // Legacy map + aliases
        val legacyMapJson = """
            {
              "questions": [
                {
                  "id": "q_map",
                  "title": "Legacy Map Item",
                  "subject_track_id": "internal_medicine",
                  "clinical_vignette": "A 45-year-old woman with BP 180/110 mmHg and heart rate 112 bpm presents with headache.",
                  "options": {"A":"One","B":"Two","C":"Three","D":"Four","E":"Five"},
                  "correct_option": "C",
                  "probe": "Probe text",
                  "deductive_chain": ["Step 1", "Step 2", "Step 3"],
                  "option_analysis": ${validOptionAnalysisJson()},
                  "three_way": {"initial_step":"Init","next_best_step":"Next","confirmatory_test":"Confirm"},
                  "guideline_matrix": [{"issue":"BP","ethiopian_stg":"STG","international":"AHA","year":"not verified","tag":"HIGH"}],
                  "dose_monitoring": {"agent":"Labetalol","dose":"20 mg","route":"IV","duration":"PRN","monitoring":"BP","contraindication":"Asthma","tag":"HIGH"},
                  "transfer_question": "Transfer?",
                  "pearl": "Pearl"
                }
              ]
            }
        """.trimIndent()
        val mapAdapted = VignetteImportAdapter.adaptBatch(legacyMapJson)
        assertTrue(mapAdapted.items.first().adapterErrors.isEmpty())
        assertEquals("C", mapAdapted.items.first().correctOption)
        assertEquals("Three", mapAdapted.items.first().optionsMap["C"])
    }

    @Test
    fun `validator rejects buzzwords, insufficient clinical numbers, invalid chain size, UpToDate, and duplicate ids`() {
        val batch = """
            [
              ${buildValidQuestionJson(id = "q_good")},
              ${buildValidQuestionJson(id = "q_good")},
              ${buildValidQuestionJson(
                id = "q_buzz",
                stem = "A 50-year-old man has classic pathognomonic signs with BP 120/80 mmHg and temperature 38.5 C."
              )},
              ${buildValidQuestionJson(
                id = "q_nums",
                stem = "A 40-year-old man presents with acute dyspnea and cough without fever."
              )},
              ${buildValidQuestionJson(
                id = "q_chain2",
                deductiveChain = listOf("Only one", "Only two")
              )},
              ${buildValidQuestionJson(
                id = "q_uptodate",
                extraCitationsJson = ""","citations": ["Reviewed in UpToDate topic 2024"]"""
              )}
            ]
        """.trimIndent()

        val result = VignetteValidator.validateBatch(
            fileName = "mixed_batch.json",
            adaptedBatch = VignetteImportAdapter.adaptBatch(batch),
            nowMillis = 9999L
        )

        assertEquals(6, result.totalItemsInFile)
        assertEquals(1, result.accepted.size)
        assertEquals("q_good", result.accepted.first().vignette.id)
        assertEquals(5, result.rejected.size)

        val byId = result.rejected.groupBy { it.questionId }
        assertTrue(byId["q_good"]!!.first().reasons.any { it.contains("Duplicate 'id'") })
        assertTrue(byId["q_buzz"]!!.first().reasons.any { it.contains("forbidden buzzword") })
        assertTrue(byId["q_nums"]!!.first().reasons.any { it.contains("at least 3 numbers") })
        assertTrue(byId["q_chain2"]!!.first().reasons.any { it.contains("3 to 5 steps") })
        assertTrue(byId["q_uptodate"]!!.first().reasons.any { it.contains("UpToDate") })
    }

    @Test
    fun `citation audit flags unverified page chapter year and not verified citations honestly`() {
        val batch = """
            [
              ${buildValidQuestionJson(
                id = "q_clean_cite",
                guidelineYear = "not verified",
                extraCitationsJson = ""","references": ["not verified"]"""
              )},
              ${buildValidQuestionJson(
                id = "q_flagged_cite",
                guidelineYear = "2023",
                extraCitationsJson = ""","citations": ["Harrison Ch. 19 p. 412"]"""
              )}
            ]
        """.trimIndent()

        val result = VignetteValidator.validateBatch(
            fileName = "citations.json",
            adaptedBatch = VignetteImportAdapter.adaptBatch(batch),
            nowMillis = 5000L
        )

        assertEquals(2, result.accepted.size)
        assertTrue(result.rejected.isEmpty())

        val cleanAudit = result.accepted.first { it.vignette.id == "q_clean_cite" }.citationAudit!!
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, cleanAudit.citationStatus)

        val flaggedAudit = result.accepted.first { it.vignette.id == "q_flagged_cite" }.citationAudit!!
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, flaggedAudit.citationStatus)
        assertTrue(flaggedAudit.flaggedCitationsJson.contains("2023"))
        assertTrue(flaggedAudit.flaggedCitationsJson.contains("Ch. 19"))
        assertTrue(flaggedAudit.flaggedCitationsJson.contains("p. 412"))

        assertEquals(2, result.citationWarnings.size)
        assertTrue(result.citationWarnings.any { it.questionId == "q_clean_cite" })
        assertTrue(result.citationWarnings.any { it.questionId == "q_flagged_cite" })
    }

    @Test
    fun `repository import starts DRAFT, replaces DRAFT, blocks overwriting CLINICIAN_VERIFIED, and enforces clinician name`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryV8Db(context)
        val repository = MedRepository(db, context)

        try {
            val initialBatch = "[${buildValidQuestionJson(id = "q_flow_1", title = "Initial Title", guidelineYear = "2022")}]"
            val report1 = repository.importQuestionJsonBatch("batch1.json", initialBatch, nowMillis = 10_000L)

            assertNull(report1.fatalError)
            assertEquals(1, report1.importedCount)
            assertEquals(0, report1.replacedCount)
            assertEquals(0, report1.skippedCount)
            assertEquals(1, report1.citationWarnings.size)

            val savedVignette = db.vignetteDao().getById("q_flow_1")
            assertNotNull(savedVignette)
            assertEquals("Initial Title", savedVignette?.title)

            val savedDetail = db.vignetteCaseDetailDao().getById("q_flow_1")
            assertNotNull(savedDetail)
            assertEquals(VignetteCaseDetailStatus.DRAFT, savedDetail?.status)

            val savedAudit = db.vignetteCitationAuditDao().getById("q_flow_1")
            assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, savedAudit?.citationStatus)

            // Re-importing while still DRAFT replaces it cleanly
            val draftUpdateBatch = "[${buildValidQuestionJson(id = "q_flow_1", title = "Updated Draft Title", guidelineYear = "not verified")}]"
            val report2 = repository.importQuestionJsonBatch("batch2.json", draftUpdateBatch, nowMillis = 20_000L)
            assertEquals(0, report2.importedCount)
            assertEquals(1, report2.replacedCount)
            assertEquals("Updated Draft Title", db.vignetteDao().getById("q_flow_1")?.title)
            assertEquals(
                VignetteCitationAuditStatus.UNVERIFIED_CITATION,
                db.vignetteCitationAuditDao().getById("q_flow_1")?.citationStatus
            )

            // Blank clinician name must be rejected
            assertFalse(repository.markVignetteClinicianVerified("q_flow_1", "   ", nowMillis = 30_000L))
            assertEquals(VignetteCaseDetailStatus.DRAFT, db.vignetteCaseDetailDao().getById("q_flow_1")?.status)

            // Non-blank clinician name sets CLINICIAN_VERIFIED
            assertTrue(repository.markVignetteClinicianVerified("q_flow_1", "Dr. Selamawit", nowMillis = 40_000L))
            val verifiedDetail = db.vignetteCaseDetailDao().getById("q_flow_1")!!
            assertEquals(VignetteCaseDetailStatus.CLINICIAN_VERIFIED, verifiedDetail.status)
            assertEquals("Dr. Selamawit", verifiedDetail.verifiedBy)
            assertEquals(40_000L, verifiedDetail.verifiedOn)

            // Re-importing a CLINICIAN_VERIFIED item is rejected and existing record stays untouched
            val overwriteAttempt = "[${buildValidQuestionJson(id = "q_flow_1", title = "Attempted Overwrite")}]"
            val report3 = repository.importQuestionJsonBatch("batch3.json", overwriteAttempt, nowMillis = 50_000L)
            assertEquals(0, report3.importedCount)
            assertEquals(0, report3.replacedCount)
            assertEquals(1, report3.skippedCount)
            assertTrue(report3.rejected.first().reasons.any { it.contains("CLINICIAN_VERIFIED") })
            assertEquals("Updated Draft Title", db.vignetteDao().getById("q_flow_1")?.title)
            assertEquals("Dr. Selamawit", db.vignetteCaseDetailDao().getById("q_flow_1")?.verifiedBy)
        } finally {
            db.close()
        }
    }

    @Test
    fun `CaseDetailTypeConverters round-trips structured fields losslessly`() {
        val converters = CaseDetailTypeConverters()

        val steps = listOf("Step one", "Step two", "Step three")
        assertEquals(steps, converters.toStringList(converters.fromStringList(steps)))

        val optAnalysis = listOf(
            OptionAnalysisItem("A", "CORRECT", "Matches shock", "Current case"),
            OptionAnalysisItem("B", "DISTRACTOR", "Too slow", "Mild outpatient case")
        )
        assertEquals(optAnalysis, converters.toOptionAnalysisList(converters.fromOptionAnalysisList(optAnalysis)))

        val threeWay = ThreeWayBranch("Airway/O2", "IV cefepime", "Sputum culture")
        assertEquals(threeWay, converters.toThreeWayBranch(converters.fromThreeWayBranch(threeWay)))

        val matrix = listOf(
            GuidelineMatrixRow("First-line", "STG 2021", "IDSA", "not verified", "HIGH")
        )
        assertEquals(matrix, converters.toGuidelineMatrixList(converters.fromGuidelineMatrixList(matrix)))

        val dose = DoseMonitoringSpec("Ceftriaxone", "2 g", "IV", "7 days", "Cr/LFT", "Anaphylaxis", "HIGH")
        assertEquals(dose, converters.toDoseMonitoringSpec(converters.fromDoseMonitoringSpec(dose)))
    }
}
