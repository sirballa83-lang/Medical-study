package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.CURRENT_SEED_CONTENT_VERSION
import com.example.data.local.KEY_SEED_CONTENT_VERSION
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.SeedNotebookData
import com.example.data.local.SeedVignetteAndAnkiData
import com.example.data.local.TutorCaseEntity
import com.example.data.local.TutorCaseMode
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.local.VignetteEntity
import com.example.data.model.BlockMode
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.ConfidenceTag
import com.example.data.model.QBankSourceFilter
import com.example.data.model.TestSessionEngine
import com.example.data.model.TimerOption
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeedContentAndLegalClaimFixTest {

    private lateinit var context: Context
    private lateinit var db: MedMasteryDatabase
    private lateinit var repo: MedRepository

    private val neutralLegalText =
        "Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care."

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("med_mastery_sync_meta", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MedRepository(db, context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun seededGuidelinesNotesVignettesAndCards_containNoProclamationOrOverclaims() {
        val forbiddenPhrases = listOf(
            "2025 Ethiopian Health Ethics Proclamation",
            "Full Ethiopian STG",
            "Full ACC/AHA",
            "Full ACOG",
            "Full ATLS",
            "Full WHO",
            "Mandatory local"
        )

        val allSeededText = buildList {
            SeedNotebookData.internalGuidelines.forEach { doc ->
                add(doc.title)
                add(doc.summary)
                addAll(doc.keyHighlights)
            }
            SeedNotebookData.notebookSpecs.forEach { spec ->
                add(spec.title)
                add(spec.subtitle)
                addAll(spec.guidelines)
                add(spec.systemPrompt)
            }
            SeedNotebookData.seedNotes.forEach { note ->
                add(note.title)
                add(note.speakerFaculty)
                add(note.primaryTopics)
                add(note.auditFlag)
                add(note.cleanedMarkdown)
                add(note.auditCorrectionNote)
            }
            SeedVignetteAndAnkiData.seedVignettes.forEach { v ->
                add(v.title)
                add(v.clinicalVignette)
                add(v.phase1ProbeHint)
                add(v.phase2DeductiveChain)
                add(v.phase3DistractorAudit)
                add(v.phase4RevisionRows)
                add(v.ethiopianVsInternational)
                add(v.similarConceptFollowup)
            }
            SeedVignetteAndAnkiData.seedAnkiCards.forEach { c ->
                add(c.front)
                add(c.back)
                add(c.extra)
            }
        }

        for (phrase in forbiddenPhrases) {
            val matches = allSeededText.filter { it.contains(phrase, ignoreCase = true) }
            assertTrue("Forbidden phrase '$phrase' found in seeded data: $matches", matches.isEmpty())
        }

        // Confirm neutral text and reference-list/local-protocol replacements exist.
        assertTrue(SeedNotebookData.internalGuidelines.any {
            it.keyHighlights.any { h -> h.contains("Reference list (not full text)") }
        })
        assertTrue(SeedNotebookData.internalGuidelines.any {
            it.summary.contains("Local protocol (secondary reference)")
        })
        assertTrue(SeedNotebookData.internalGuidelines.any {
            it.keyHighlights.any { h -> h.contains(neutralLegalText) }
        })
        assertTrue(SeedNotebookData.seedNotes.first { it.id == "note_12_derm_psych_ethics" }
            .cleanedMarkdown.contains(neutralLegalText))
        assertTrue(SeedVignetteAndAnkiData.seedVignettes.first { it.id == "vig_eth_01" }
            .ethiopianVsInternational.contains(neutralLegalText))
        assertTrue(SeedVignetteAndAnkiData.seedAnkiCards.first { it.id == "anki_c_03" }
            .front.contains(neutralLegalText))
        assertTrue(SeedVignetteAndAnkiData.seedAnkiCards.first { it.id == "anki_v_02" }
            .front.contains(neutralLegalText))
    }

    @Test
    fun ermpAsset_preservesAllItems_andMarksProclamationItemsAsCheck() {
        val raw = context.assets.open("ermp_vignettes.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(raw)
        val expectedCheckIds = setOf(
            "ermp_2021_p2_q021",
            "ermp_2020_p2_q020",
            "ermp_2020_p1_q020",
            "ermp_2019_p1_q090"
        )
        val foundIds = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val id = obj.getString("id")
            val serialized = obj.toString().lowercase()
            if (serialized.contains("proclamation")) {
                assertEquals(
                    "Proclamation item $id must have confidenceTag CHECK",
                    "CHECK",
                    obj.getString("confidenceTag")
                )
                foundIds.add(id)
            }
        }
        assertEquals(expectedCheckIds, foundIds)
    }

    @Test
    fun flaggedProclamationQuestions_areHiddenFromTestMode_butKeptInPractice_andGenericCheckRemains() {
        val ethSeed = SeedVignetteAndAnkiData.seedVignettes.first { it.id == "vig_eth_01" }
        val ermpProclamation = VignetteEntity(
            id = "ermp_2021_p2_q021",
            subjectTrackId = "ethics",
            examTracksCsv = "ERMP 2021",
            confidenceTag = "CHECK",
            title = "Advance refusal",
            clinicalVignette = "Patient refused treatment.",
            optionA = "Honor family",
            optionB = "Second opinion",
            optionC = "Honor patient",
            optionD = "Legal advice",
            optionE = "",
            correctOption = "C",
            phase1ProbeHint = "Probe",
            phase2DeductiveChain = "Chain",
            phase3DistractorAudit = "Audit",
            phase4RevisionRows = "Rows",
            ethiopianVsInternational = "2025 Ethiopian Health Ethics Proclamation & AMA Ethics: respect autonomy.",
            phase5SynapseLink = "Link",
            similarConceptFollowup = "Followup"
        )
        val genericCheck = VignetteEntity(
            id = "v_generic_check",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP 2027",
            confidenceTag = "CHECK",
            title = "Normal check item",
            clinicalVignette = "Patient with pneumonia.",
            optionA = "A",
            optionB = "B",
            optionC = "C",
            optionD = "D",
            optionE = "",
            correctOption = "A",
            phase1ProbeHint = "Probe",
            phase2DeductiveChain = "Chain",
            phase3DistractorAudit = "Audit",
            phase4RevisionRows = "Rows",
            ethiopianVsInternational = "STG vs IDSA",
            phase5SynapseLink = "Link",
            similarConceptFollowup = "Followup"
        )

        val pool = listOf(ethSeed, ermpProclamation, genericCheck)
        assertTrue(TestSessionEngine.isFlaggedProclamationVignette(ethSeed))
        assertTrue(TestSessionEngine.isFlaggedProclamationVignette(ermpProclamation))
        assertFalse(TestSessionEngine.isFlaggedProclamationVignette(genericCheck))

        // Hidden from TEST mode
        val testBlock = TestSessionEngine.createBlock(
            allVignettes = pool,
            subjectFilter = null,
            sourceFilter = QBankSourceFilter.ALL,
            questionCount = 10,
            mode = BlockMode.TEST,
            timerOption = TimerOption.OFF
        )
        assertNotNull(testBlock)
        assertEquals(listOf("v_generic_check"), testBlock!!.questionIds)
        assertEquals(
            1,
            TestSessionEngine.countEligibleVignettes(
                allVignettes = pool,
                subjectFilter = null,
                sourceFilter = QBankSourceFilter.ALL,
                mode = BlockMode.TEST,
                caseDetailsById = emptyMap()
            )
        )

        // Still available in PRACTICE mode (flagged, not removed)
        val practiceBlock = TestSessionEngine.createBlock(
            allVignettes = pool,
            subjectFilter = null,
            sourceFilter = QBankSourceFilter.ALL,
            questionCount = 10,
            mode = BlockMode.PRACTICE,
            timerOption = TimerOption.OFF
        )
        assertNotNull(practiceBlock)
        assertEquals(
            setOf("vig_eth_01", "ermp_2021_p2_q021", "v_generic_check"),
            practiceBlock!!.questionIds.toSet()
        )
    }

    @Test
    fun seedVersionUpdate_updatesUntouchedSeedRows_andPreservesUserDataAndEditedRows() = runBlocking {
        // Seed old-style proclamation note, vignette, and card
        val oldSeedNote = SeedNotebookData.seedNotes.first { it.id == "note_12_derm_psych_ethics" }.copy(
            title = "2025 Ethiopian Ethics Proclamation",
            cleanedMarkdown = "Old 2025 Ethiopian Health Ethics Proclamation 3-professional claim",
            confidenceTag = "HIGH",
            isBookmarked = true,
            isUserIngested = false,
            createdAt = 1111L
        )
        // User-edited/commented row using a seed ID must NOT be overwritten
        val userCommentedSeedNote = SeedNotebookData.seedNotes.first { it.id == "note_01_cardio_neuro" }.copy(
            title = "My custom cardio edit",
            userComment = "Keep my personal annotation",
            createdAt = 2222L
        )
        val userCreatedNote = NotebookNoteEntity(
            id = "user_note_99",
            notebookId = "01_IM_Cardio_Pulm_CritCare_Neuro",
            subjectTrackId = "internal_medicine",
            title = "My resident note",
            speakerFaculty = "Me",
            examFocus = "ERMP",
            primaryTopics = "Sepsis",
            auditFlag = "USER",
            confidenceTag = "HIGH",
            cleanedMarkdown = "My saved markdown",
            auditCorrectionNote = "",
            isUserIngested = true,
            createdAt = 3333L
        )
        val oldEthVignette = SeedVignetteAndAnkiData.seedVignettes.first { it.id == "vig_eth_01" }.copy(
            confidenceTag = "HIGH",
            title = "2025 Ethiopian Health Ethics Proclamation — Old",
            createdAt = 4444L
        )
        val clinicianVerifiedSeedVignette = SeedVignetteAndAnkiData.seedVignettes.first { it.id == "vig_surg_01" }.copy(
            title = "Clinician verified override",
            createdAt = 5555L
        )
        val oldErmpProclamation = VignetteEntity(
            id = "ermp_2021_p2_q021",
            subjectTrackId = "ethics",
            examTracksCsv = "ERMP 2021",
            confidenceTag = "HIGH",
            title = "ERMP Advance refusal",
            clinicalVignette = "Adult refused chemotherapy.",
            optionA = "A", optionB = "B", optionC = "C", optionD = "D", optionE = "",
            correctOption = "C",
            phase1ProbeHint = "Probe",
            phase2DeductiveChain = "Chain",
            phase3DistractorAudit = "Audit",
            phase4RevisionRows = "Rows",
            ethiopianVsInternational = "2025 Ethiopian Health Ethics Proclamation & AMA Ethics",
            phase5SynapseLink = "Link",
            similarConceptFollowup = "Followup",
            isAiGenerated = false,
            createdAt = 6666L
        )
        val oldAnkiCard = SeedVignetteAndAnkiData.seedAnkiCards.first { it.id == "anki_c_03" }.copy(
            front = "Old 2025 Ethiopian Health Ethics Proclamation card",
            confidenceTag = "HIGH",
            isMastered = true,
            createdAt = 7777L
        )
        val userAnkiCard = AnkiCardEntity(
            id = "user_anki_1",
            track = "CLOZE_TSV",
            subjectTrackId = "internal_medicine",
            front = "User front",
            back = "User back",
            extra = "User extra",
            confidenceTag = "HIGH",
            isMastered = true,
            isAiGenerated = true,
            createdAt = 8888L
        )
        val savedAttempt = VignetteAttemptEntity(
            vignetteId = "vig_eth_01",
            subjectTrackId = "ethics",
            selectedOption = "B",
            isCorrect = true,
            timeSpentSeconds = 35,
            attemptedAt = 9999L
        )
        val savedTutorCase = TutorCaseEntity(
            id = "tc_1",
            mode = TutorCaseMode.CASE,
            topic = "Sepsis",
            stemOrCase = "Saved case",
            optionsJson = "[]",
            answerLetter = "",
            fullResponseJson = "{}",
            createdAt = 10000L
        )

        db.notebookNoteDao().insertAll(listOf(oldSeedNote, userCommentedSeedNote, userCreatedNote))
        db.vignetteDao().insertAll(listOf(oldEthVignette, clinicianVerifiedSeedVignette, oldErmpProclamation))
        db.vignetteCaseDetailDao().upsert(
            VignetteCaseDetailEntity(
                vignetteId = "vig_surg_01",
                status = VignetteCaseDetailStatus.CLINICIAN_VERIFIED,
                verifiedBy = "Dr. Owner"
            )
        )
        db.ankiCardDao().insertAll(listOf(oldAnkiCard, userAnkiCard))
        db.vignetteAttemptDao().upsertAttempt(savedAttempt)
        db.tutorCaseDao().upsert(savedTutorCase)

        // Ensure stored seed version starts below CURRENT_SEED_CONTENT_VERSION
        val prefs = context.getSharedPreferences("med_mastery_sync_meta", Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SEED_CONTENT_VERSION, 1).commit()

        val updatedCount = repo.applySeedContentUpdatesIfNeeded(nowMillis = 12345L)
        assertTrue("Expected at least 4 rows updated, got $updatedCount", updatedCount >= 4)
        assertEquals(CURRENT_SEED_CONTENT_VERSION, prefs.getInt(KEY_SEED_CONTENT_VERSION, 0))

        // Untouched seed rows updated, user flags/timestamps preserved
        val updatedNote = db.notebookNoteDao().getById("note_12_derm_psych_ethics")!!
        assertTrue(updatedNote.cleanedMarkdown.contains(neutralLegalText))
        assertEquals("CHECK", updatedNote.confidenceTag)
        assertTrue(updatedNote.isBookmarked)
        assertEquals(1111L, updatedNote.createdAt)

        val updatedEthVig = db.vignetteDao().getById("vig_eth_01")!!
        assertTrue(updatedEthVig.ethiopianVsInternational.contains(neutralLegalText))
        assertEquals("CHECK", updatedEthVig.confidenceTag)
        assertEquals(4444L, updatedEthVig.createdAt)

        val updatedErmp = db.vignetteDao().getById("ermp_2021_p2_q021")!!
        assertEquals(ConfidenceTag.CHECK.name, updatedErmp.confidenceTag)
        assertEquals(oldErmpProclamation.clinicalVignette, updatedErmp.clinicalVignette)
        val ermpAudit = db.vignetteCitationAuditDao().getById("ermp_2021_p2_q021")!!
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, ermpAudit.citationStatus)
        assertTrue(
            CaseDetailJsonCodec.parseStringList(ermpAudit.flaggedCitationsJson)
                .contains(TestSessionEngine.DISPUTED_LEGAL_CLAIM_AUDIT_FLAG)
        )

        val updatedCard = db.ankiCardDao().getById("anki_c_03")!!
        assertTrue(updatedCard.front.contains(neutralLegalText))
        assertEquals("CHECK", updatedCard.confidenceTag)
        assertTrue(updatedCard.isMastered)
        assertEquals(7777L, updatedCard.createdAt)

        // User-created, user-commented, and clinician-verified rows untouched
        assertEquals("My custom cardio edit", db.notebookNoteDao().getById("note_01_cardio_neuro")!!.title)
        assertEquals("My saved markdown", db.notebookNoteDao().getById("user_note_99")!!.cleanedMarkdown)
        assertEquals("Clinician verified override", db.vignetteDao().getById("vig_surg_01")!!.title)
        assertEquals("User front", db.ankiCardDao().getById("user_anki_1")!!.front)
        assertEquals(savedAttempt, db.vignetteAttemptDao().getAllOnce().single())
        assertEquals(savedTutorCase, db.tutorCaseDao().getById("tc_1"))

        // Second run is a no-op once seed version matches
        assertEquals(0, repo.applySeedContentUpdatesIfNeeded(nowMillis = 99999L))
    }
}
