package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiTsvExporter
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.BlockMode
import com.example.data.model.ErrorType
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SubjectTrack
import com.example.data.model.TestSessionEngine
import com.example.data.model.TimerOption
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase2TestModeAndMigrationTest {

    private fun sampleVignette(
        id: String,
        subject: String = "surgery",
        correctOption: String = "B"
    ): VignetteEntity = VignetteEntity(
        id = id,
        subjectTrackId = subject,
        examTracksCsv = "USMLE Step 3",
        confidenceTag = "HIGH",
        title = "Case $id: <Acute> & Urgent",
        clinicalVignette = "Patient presents with trauma.\nBP 80/50 | HR 120\tstat.",
        optionA = "Observe 24h",
        optionB = "Immediate needle decompression",
        optionC = "Oral analgesia",
        optionD = "Discharge home",
        optionE = "",
        correctOption = correctOption,
        phase1ProbeHint = "Think obstructive shock.",
        phase2DeductiveChain = "Step 1 -> Step 2.",
        phase3DistractorAudit = "A||Wrong;;B||Correct;;C||Wrong;;D||Wrong",
        phase4RevisionRows = "Airway||ATLS 11th||Primary survey",
        ethiopianVsInternational = "Concordant.",
        phase5SynapseLink = "Beck triad vs tension PTX",
        similarConceptFollowup = "Next step after needle?"
    )

    @Test
    fun `migration 1 to 2 preserves existing attempts notes vignettes anki cards and tutor messages`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        // Create a real v1 database using SupportSQLiteOpenHelper
        val v1Callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notebook_notes` (
                        `id` TEXT NOT NULL, `notebookId` TEXT NOT NULL, `subjectTrackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL, `speakerFaculty` TEXT NOT NULL, `examFocus` TEXT NOT NULL,
                        `primaryTopics` TEXT NOT NULL, `auditFlag` TEXT NOT NULL, `confidenceTag` TEXT NOT NULL,
                        `cleanedMarkdown` TEXT NOT NULL, `auditCorrectionNote` TEXT NOT NULL,
                        `isBookmarked` INTEGER NOT NULL, `isUserIngested` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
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
                        `selectedOption` TEXT NOT NULL, `isCorrect` INTEGER NOT NULL, `attemptedAt` INTEGER NOT NULL,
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
                        `createdAt` INTEGER NOT NULL,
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

                // Seed pre-existing user data into v1 tables
                db.execSQL(
                    "INSERT INTO notebook_notes VALUES ('n1','nb1','surgery','Trauma Pearl','Fac','Step3','ATLS','OK','HIGH','Body','',1,1,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignettes VALUES ('v1','surgery','Step3','HIGH','Shock','Stem','A','B','C','D','','B','P1','P2','A||x','P4','Eth','P5','Sim',0,1000)"
                )
                db.execSQL(
                    "INSERT INTO vignette_attempts VALUES ('v1','surgery','B',1,2000)"
                )
                db.execSQL(
                    "INSERT INTO anki_cards VALUES ('c1','CLOZE_TSV','surgery','Front','Back','Extra','HIGH',1,0,3000)"
                )
                db.execSQL(
                    "INSERT INTO tutor_messages (role, content, modeLabel, groundingSources, createdAt) VALUES ('user','Next step?','Socratic','',4000)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v1Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        // Re-open with Room v7 via MIGRATION_1_2 .. MIGRATION_6_7
        val migratedDb = Room.databaseBuilder(context, MedMasteryDatabase::class.java, dbName)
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
            .allowMainThreadQueries()
            .build()

        try {
            val attempts = migratedDb.vignetteAttemptDao().getAllOnce()
            val notes = migratedDb.notebookNoteDao().getAllOnce()
            val cards = migratedDb.ankiCardDao().getAllOnce()
            val msgs = migratedDb.tutorMessageDao().getAllOnce()

            assertEquals(1, attempts.size)
            assertEquals("v1", attempts.first().vignetteId)
            assertEquals("B", attempts.first().selectedOption)
            assertTrue(attempts.first().isCorrect)
            assertEquals(0, attempts.first().timeSpentSeconds)
            assertFalse(attempts.first().isUnanswered)

            assertEquals(1, notes.size)
            assertTrue(notes.first().isBookmarked)
            assertEquals(1, cards.size)
            assertTrue(cards.first().isMastered)
            assertEquals(1, msgs.size)
            assertEquals("Next step?", msgs.first().content)

            // Verify new v2 tables are operational
            migratedDb.wrongAnswerLogDao().upsert(
                WrongAnswerLogEntity(
                    vignetteId = "v1",
                    loggedAt = 5000L,
                    subjectTrackId = "surgery",
                    sourceTag = QBankSourceFilter.STEP_3.name,
                    userAnswer = "A",
                    correctAnswer = "B",
                    errorType = ErrorType.SEQUENCING_ERROR.name,
                    note = "Review ATLS sequence",
                    timeSpentSeconds = 42
                )
            )
            assertEquals(1, migratedDb.wrongAnswerLogDao().getAllOnce().size)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `test mode hides answers and explanations until submit while practice mode reveals immediately`() {
        val v1 = sampleVignette("v_1", correctOption = "B")
        val v2 = sampleVignette("ermp_2021_1", correctOption = "C")

        val testBlock = TestSessionEngine.createBlock(
            allVignettes = listOf(v1, v2),
            subjectFilter = null,
            sourceFilter = QBankSourceFilter.ALL,
            questionCount = 10,
            mode = BlockMode.TEST,
            timerOption = TimerOption.SEC_60,
            random = Random(42)
        )
        assertNotNull(testBlock)
        val afterPick = TestSessionEngine.selectOption(testBlock!!, v1.id, "A")

        // Before submit: Test mode strictly hides answers & explanations
        assertFalse(
            TestSessionEngine.shouldShowExplanationAndAnswer(
                mode = afterPick.mode,
                isSubmitted = afterPick.isSubmitted,
                hasSelectionForQuestion = true
            )
        )

        // Practice mode reveals immediately once an option is selected
        assertTrue(
            TestSessionEngine.shouldShowExplanationAndAnswer(
                mode = BlockMode.PRACTICE,
                isSubmitted = false,
                hasSelectionForQuestion = true
            )
        )

        // After submit: Test mode reveals results & explanations
        val submitted = TestSessionEngine.markSubmitted(afterPick)
        assertTrue(
            TestSessionEngine.shouldShowExplanationAndAnswer(
                mode = submitted.mode,
                isSubmitted = submitted.isSubmitted,
                hasSelectionForQuestion = true
            )
        )
    }

    @Test
    fun `timer expiration records unanswered question separately from wrong answers and advances`() {
        val v1 = sampleVignette("v_1", correctOption = "B")
        val v2 = sampleVignette("v_2", correctOption = "C")

        var block = TestSessionEngine.createBlock(
            allVignettes = listOf(v1, v2),
            subjectFilter = null,
            sourceFilter = QBankSourceFilter.ALL,
            questionCount = 10,
            mode = BlockMode.TEST,
            timerOption = TimerOption.SEC_45,
            random = Random(123)
        )!!

        val firstQId = block.questionIds[0]
        val secondQId = block.questionIds[1]

        // Tick 45s on first question without answering
        repeat(45) {
            block = TestSessionEngine.recordOneSecondElapsed(block)
        }
        assertEquals(0, block.remainingSecondsOnCurrent)

        val (afterFirstExpiry, autoSubmit1) = TestSessionEngine.onTimerExpired(block)
        assertFalse(autoSubmit1)
        assertEquals(TestSessionEngine.UNANSWERED_OPTION, afterFirstExpiry.selectedOptions[firstQId])
        assertEquals(1, afterFirstExpiry.currentIndex)
        assertEquals(45, afterFirstExpiry.remainingSecondsOnCurrent)

        // Answer second question incorrectly and let timer expire
        val secondVignette = if (secondQId == v1.id) v1 else v2
        val wrongOption = if (secondVignette.correctOption == "A") "D" else "A"
        var block2 = TestSessionEngine.selectOption(afterFirstExpiry, secondQId, wrongOption)
        repeat(10) { block2 = TestSessionEngine.recordOneSecondElapsed(block2) }
        val (afterSecondExpiry, autoSubmit2) = TestSessionEngine.onTimerExpired(block2)
        assertTrue(autoSubmit2)

        val submitted = TestSessionEngine.markSubmitted(afterSecondExpiry)
        val results = TestSessionEngine.computeResults(submitted, mapOf(v1.id to v1, v2.id to v2))
        assertEquals(2, results.totalQuestions)
        assertEquals(0, results.correctCount)
        assertEquals(1, results.wrongCount)
        assertEquals(1, results.unansweredCount)
        assertEquals(55, results.totalTimeSeconds)
    }

    @Test
    fun `anki tsv export escapes html produces strictly 2 columns and contains no pipe delimiters`() {
        val v1 = sampleVignette("ermp_2020_7", subject = "surgery", correctOption = "B")
        val log = WrongAnswerLogEntity(
            vignetteId = v1.id,
            loggedAt = 1000L,
            subjectTrackId = "surgery",
            sourceTag = QBankSourceFilter.ERMP_2020.name,
            userAnswer = "A",
            correctAnswer = "B",
            errorType = ErrorType.DOSE_DETAIL.name,
            note = "Check needle gauge & <depth>\nsecond line",
            timeSpentSeconds = 30
        )

        val tsv = AnkiTsvExporter.buildTsv(listOf(log), mapOf(v1.id to v1))
        val lines = tsv.split("\n")
        assertEquals(1, lines.size)

        val columns = lines.first().split("\t")
        assertEquals(2, columns.size)

        val front = columns[0]
        val back = columns[1]

        assertFalse("Front should not contain raw pipe separator", front.contains("|"))
        assertFalse("Back should not contain raw pipe separator", back.contains("|"))
        assertTrue(front.contains("&lt;Acute&gt; &amp; Urgent"))
        assertTrue(front.contains("<br>"))
        assertTrue(back.contains("B) Immediate needle decompression"))
        assertTrue(back.contains(ErrorType.DOSE_DETAIL.tag))
        assertTrue(back.contains("&lt;depth&gt;<br>second line"))
    }

    @Test
    fun `source filters accurately distinguish ERMP 2022 EMLE 2021 ERMP legacy and Step 3 vignettes`() {
        assertTrue(QBankSourceFilter.ERMP_2022.matches("ermp_2022_q001"))
        assertTrue(QBankSourceFilter.ERMP_2022.matches("ermp_2022_u01"))
        assertFalse(QBankSourceFilter.ERMP_2022.matches("ermp_2021_p2_q001"))
        assertTrue(QBankSourceFilter.EMLE_2021.matches("emle_2021_q001"))
        assertTrue(QBankSourceFilter.EMLE_2021.matches("emle_2021_q668"))
        assertFalse(QBankSourceFilter.EMLE_2021.matches("ermp_2022_q001"))
        assertFalse(QBankSourceFilter.STEP_3.matches("ermp_2022_q001"))
        assertFalse(QBankSourceFilter.STEP_3.matches("ermp_2020_7"))
        assertFalse(QBankSourceFilter.STEP_3.matches("emle_2021_q001"))
        assertTrue(QBankSourceFilter.STEP_3.matches("st3_cardio_001"))

        assertEquals(QBankSourceFilter.ERMP_2022, QBankSourceFilter.fromVignetteId("ermp_2022_u12"))
        assertEquals(QBankSourceFilter.EMLE_2021, QBankSourceFilter.fromVignetteId("emle_2021_q668"))
        assertEquals(QBankSourceFilter.ERMP_2021, QBankSourceFilter.fromVignetteId("ermp_2021_p2_q001"))
        assertEquals(QBankSourceFilter.STEP_3, QBankSourceFilter.fromVignetteId("st3_cardio_001"))
    }

    @Test
    fun `repository seeds all 1417 vignettes including bespoke ERMP 2022 and EMLE 2021 and purges stale rows on v4 upgrade`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MedRepository(db, context)
            repo.ensureSeeded()

            val all = db.vignetteDao().getAllOnce()
            val baseItems = all.filterNot { it.id.startsWith("mcq-") }
            val bundledMcqItems = all.filter { it.id.startsWith("mcq-") }
            assertEquals(1417, baseItems.size)
            assertTrue("Expected bundled qbank_mcq items to load", bundledMcqItems.size >= 15)

            val ermp2022 = all.filter { QBankSourceFilter.ERMP_2022.matches(it.id) }
            val emle2021 = all.filter { QBankSourceFilter.EMLE_2021.matches(it.id) }
            assertEquals(140, ermp2022.size)
            assertEquals(668, emle2021.size)

            val validSubjects = SubjectTrack.entries.map { it.id }.toSet()
            val idRegex = Regex("^[a-zA-Z0-9_-]{1,128}$")
            val bannedBoilerplate = listOf(
                "Identify the discriminating clinical trigger in",
                "Less appropriate:",
                "Differential Traps",
                "How does management shift if"
            )

            fun assertBespokeBankValid(vignettes: List<VignetteEntity>, fourOptionIds: Set<String>) {
                vignettes.forEach { v ->
                    assertTrue("Invalid ID ${v.id}", idRegex.matches(v.id))
                    assertTrue("Invalid subject ${v.subjectTrackId} on ${v.id}", v.subjectTrackId in validSubjects)
                    val opts = TestSessionEngine.availableOptions(v).toMap()
                    val expectedOpts = if (v.id in fourOptionIds) 4 else 5
                    assertEquals("Expected $expectedOpts options on ${v.id}", expectedOpts, opts.size)
                    assertTrue("Missing correctOption ${v.correctOption} on ${v.id}", opts.containsKey(v.correctOption))
                    assertTrue("Empty Phase 1 on ${v.id}", v.phase1ProbeHint.isNotBlank())
                    assertTrue("Empty Phase 2 on ${v.id}", v.phase2DeductiveChain.isNotBlank())
                    val auditRows = v.phase3DistractorAudit.split(";;").filter { it.contains("||") }
                    assertEquals("Audit row count mismatch on ${v.id}", expectedOpts, auditRows.size)
                    val correctAuditRow = auditRows.firstOrNull { it.startsWith("${v.correctOption}||") }
                    assertNotNull("Missing audit row for correct option ${v.correctOption} on ${v.id}", correctAuditRow)
                    val correctBody = correctAuditRow!!.split("||", limit = 2)[1].trim()
                    assertTrue("Correct audit row should start with CORRECT: on ${v.id}", correctBody.startsWith("CORRECT:"))
                    assertTrue("Malformed Phase 4 on ${v.id}", v.phase4RevisionRows.contains("||"))
                    v.phase4RevisionRows.split(";;").forEach { row ->
                        val cols = row.split("||")
                        assertEquals("Expected 3 columns in Phase 4 row on ${v.id}: $row", 3, cols.size)
                        assertTrue("Empty Phase 4 column on ${v.id}: $row", cols.all { it.trim().isNotEmpty() })
                    }
                    assertTrue("Empty Phase 5 on ${v.id}", v.phase5SynapseLink.isNotBlank())
                    assertTrue("Followup missing answer arrow on ${v.id}", v.similarConceptFollowup.contains("->"))
                    val fullText = listOf(
                        v.phase1ProbeHint,
                        v.phase2DeductiveChain,
                        v.phase3DistractorAudit,
                        v.phase4RevisionRows,
                        v.phase5SynapseLink,
                        v.similarConceptFollowup
                    ).joinToString(" ")
                    bannedBoilerplate.forEach { bad ->
                        assertFalse("Unexpected boilerplate '$bad' on ${v.id}", fullText.contains(bad))
                    }
                }
            }

            assertBespokeBankValid(ermp2022, emptySet())
            assertBespokeBankValid(emle2021, setOf("emle_2021_q189"))

            // Simulate v3 database containing stale ERMP 2022 + stale EMLE 2021 rows + user attempts and verify v4 upgrade cleanup
            context.getSharedPreferences("med_mastery_sync_meta", Context.MODE_PRIVATE)
                .edit().putInt("qbank_content_version", 3).apply()
            db.vignetteDao().insert(sampleVignette("ermp_2022_q999_stale"))
            db.vignetteDao().insert(sampleVignette("emle_2021_q999_stale"))
            repo.recordAttempt("ermp_2022_q001", "internal_medicine", "A", isCorrect = true)
            repo.recordAttempt("emle_2021_q001", "internal_medicine", "B", isCorrect = false)
            repo.ensureSeeded()
            val upgradedAll = db.vignetteDao().getAllOnce()
            assertEquals(1417, upgradedAll.count { !it.id.startsWith("mcq-") })
            assertEquals(bundledMcqItems.size, upgradedAll.count { it.id.startsWith("mcq-") })
            assertFalse(upgradedAll.any { it.id == "ermp_2022_q999_stale" || it.id == "emle_2021_q999_stale" })
            assertEquals(2, db.vignetteAttemptDao().getAllOnce().size)

            // Verify timed Test Block creation from ERMP 2022 and EMLE 2021 banks
            val ermpBlock = TestSessionEngine.createBlock(
                allVignettes = upgradedAll,
                subjectFilter = null,
                sourceFilter = QBankSourceFilter.ERMP_2022,
                questionCount = 20,
                mode = BlockMode.TEST,
                timerOption = TimerOption.SEC_60,
                random = Random(7)
            )
            assertNotNull(ermpBlock)
            assertEquals(20, ermpBlock!!.questionIds.size)
            assertTrue(ermpBlock.questionIds.all { it.startsWith("ermp_2022_") })

            val emleBlock = TestSessionEngine.createBlock(
                allVignettes = upgradedAll,
                subjectFilter = null,
                sourceFilter = QBankSourceFilter.EMLE_2021,
                questionCount = 25,
                mode = BlockMode.TEST,
                timerOption = TimerOption.SEC_60,
                random = Random(11)
            )
            assertNotNull(emleBlock)
            assertEquals(25, emleBlock!!.questionIds.size)
            assertTrue(emleBlock.questionIds.all { it.startsWith("emle_2021_") })
        } finally {
            db.close()
        }
    }
}
