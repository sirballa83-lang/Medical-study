package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.KnowledgeJsonImporter
import com.example.data.local.KnowledgeJsonParseOutcome
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.SeedNotebookData
import com.example.data.model.AnkiCardTrack
import com.example.data.model.SubjectTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3EKnowledgeJsonImportTest {

    private fun openInMemoryDb(context: Context): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun `seed notebooks stay at 13 with exact required ids for 11 12 and 13`() {
        val ids = SeedNotebookData.notebookSpecs.map { it.id }
        assertEquals(13, ids.size)
        assertTrue(ids.contains("11_Ortho_ENT_Ophthalmology"))
        assertTrue(ids.contains("12_Dermatology_and_Psychiatry"))
        assertTrue(ids.contains("13_PSM_Forensic_and_Basic_Sciences"))
    }

    @Test
    fun `parses video-notes shape with two_track_anki_export source_url and splits header plus bullets`() {
        val videoNotesJson = """
            {
              "source_video": "https://example.org/watch?v=abc",
              "cleaned_subject_markdown_blocks": [
                {
                  "block_id": "vid_ortho_01",
                  "subject": "Orthopedics & Ophthalmology",
                  "source_url": "https://guidelines.example.org/supracondylar",
                  "markdown_content": "**Title:** Pediatric Elbow & Eye Emergencies\n**Exam focus:** ERMP 2027, USMLE Step 3\n**Topics:** Supracondylar fracture, Acute angle closure\n**Audit flag:** [VERIFIED_AAOS]\n\n- **Pink pulseless supracondylar elbow fracture:** Perform immediate closed reduction and percutaneous pinning; do not delay for arteriography.\n  - Monitor capillary refill and anterior interosseous nerve.\n- **Acute angle-closure eye emergency:** Lower IOP rapidly with IV acetazolamide plus topical timolol and pilocarpine.",
                  "extra_ignored_field": 123
                }
              ],
              "two_track_anki_export": {
                "cloze_cards_tsv": "{{c1::Closed reduction + CRPP}}\tPink pulseless supracondylar fracture management\tortho elbow\n\nonly_one_column_should_be_skipped\n{{c1::IV acetazolamide}}\tInitial medical step in acute angle-closure glaucoma\tophth eye",
                "vignette_basic_html": [
                  { "question": "Ignored vignette" }
                ]
              },
              "vignettes": [
                { "id": "ignored_v1", "title": "Should not import vignettes" }
              ]
            }
        """.trimIndent()

        val outcome = KnowledgeJsonImporter.parseJson(videoNotesJson, "video_notes.Json")
        assertTrue(outcome is KnowledgeJsonParseOutcome.Success)
        val draft = (outcome as KnowledgeJsonParseOutcome.Success).draft

        assertEquals(2, draft.notes.size)
        assertEquals(2, draft.ankiCards.size)
        assertEquals(1, draft.skippedMalformedAnkiRows)
        assertTrue(draft.unsortedBlockLabels.isEmpty())

        val note1 = draft.notes[0]
        val note2 = draft.notes[1]
        assertEquals("import_vid_ortho_01_1", note1.id)
        assertEquals("import_vid_ortho_01_2", note2.id)
        assertEquals("11_Ortho_ENT_Ophthalmology", note1.selectedNotebookId)
        assertEquals("11_Ortho_ENT_Ophthalmology", note2.selectedNotebookId)

        // Both notes preserve the 4-line header AND end with Source: <source_url>
        listOf(note1, note2).forEach { note ->
            assertTrue(note.cleanedMarkdown.contains("**Title:** Pediatric Elbow & Eye Emergencies"))
            assertTrue(note.cleanedMarkdown.contains("**Exam focus:** ERMP 2027, USMLE Step 3"))
            assertTrue(note.cleanedMarkdown.contains("**Audit flag:** [VERIFIED_AAOS]"))
            assertTrue(note.cleanedMarkdown.endsWith("Source: https://guidelines.example.org/supracondylar"))
        }
        assertTrue(note1.cleanedMarkdown.contains("Pink pulseless supracondylar elbow fracture"))
        assertTrue(note1.cleanedMarkdown.contains("Monitor capillary refill"))
        assertFalse(note1.cleanedMarkdown.contains("Acute angle-closure eye emergency"))
        assertTrue(note2.cleanedMarkdown.contains("Acute angle-closure eye emergency"))

        val card1 = draft.ankiCards[0]
        val card2 = draft.ankiCards[1]
        assertEquals("import_vid_ortho_01_cloze_1", card1.id)
        assertEquals("import_vid_ortho_01_cloze_2", card2.id)
        assertEquals("{{c1::Closed reduction + CRPP}}", card1.frontText)
        assertEquals("Pink pulseless supracondylar fracture management", card1.extraText)
        assertEquals("ortho elbow", card1.tags)
        assertEquals("11_Ortho_ENT_Ophthalmology", card1.selectedNotebookId)
    }

    @Test
    fun `parses repaired batch1 shape preferring anki_export handling no-bullet blocks target_notebook and unsorted blocks`() {
        val batchJson = """
            {
              "batch_id": "batch1_repaired",
              "cleaned_subject_markdown_blocks": [
                {
                  "block_id": "b1_no_bullet",
                  "subject": "General Principles",
                  "target_notebook": "05_Surgery",
                  "markdown_content": "Title: Damage Control Resuscitation\nExam focus: ATLS 11th\nTopics: 1:1:1 transfusion, TXA\nAudit flag: VERIFIED\n\nAdminister balanced 1:1:1 PRBC:FFP:platelets and TXA within 3 hours of injury without crystalloid overload."
                },
                {
                  "block_id": "b1_unsorted",
                  "subject": "Miscellaneous Clinical",
                  "target_notebook": null,
                  "source_url": null,
                  "markdown_content": "Title: Unclassified Pearl\nExam focus: Step 3\nTopics: General\nAudit flag: DRAFT\n\n- **Generic pearl:** Always verify baseline vital signs before imaging."
                }
              ],
              "anki_export": {
                "cloze_cards_tsv": [
                  "{{c1::Fomepizole}}\tInhibits alcohol dehydrogenase in methanol poisoning\ttoxicology antidote",
                  "{{c1::2-tab-only}}\tSecond field present with no tags"
                ]
              },
              "two_track_anki_export": {
                "cloze_cards_tsv": "{{c1::ShouldNotBeUsed}}\tIgnored because anki_export is present"
              }
            }
        """.trimIndent()

        val outcome = KnowledgeJsonImporter.parseJson(batchJson, "repaired_batch_1.json")
        assertTrue(outcome is KnowledgeJsonParseOutcome.Success)
        val draft = (outcome as KnowledgeJsonParseOutcome.Success).draft

        assertEquals(2, draft.notes.size)
        // First block had no "- **" bullets -> single note with header + whole body, sorted by target_notebook
        val firstNote = draft.notes[0]
        assertEquals("import_b1_no_bullet_1", firstNote.id)
        assertEquals("05_Surgery", firstNote.selectedNotebookId)
        assertTrue(firstNote.wasAutoSorted)
        assertTrue(firstNote.cleanedMarkdown.contains("Title: Damage Control Resuscitation"))
        assertTrue(firstNote.cleanedMarkdown.contains("Administer balanced 1:1:1"))
        assertFalse("Null source_url must not append literal null", firstNote.cleanedMarkdown.contains("Source:"))

        // Second block had neither target_notebook nor matching keyword -> reported in unsortedBlockLabels
        val secondNote = draft.notes[1]
        assertEquals("import_b1_unsorted_1", secondNote.id)
        assertFalse(secondNote.wasAutoSorted)
        assertTrue(draft.unsortedBlockLabels.any { it.contains("b1_unsorted") })

        // anki_export took precedence over two_track_anki_export
        assertEquals(2, draft.ankiCards.size)
        assertTrue(draft.ankiCards.none { it.frontText.contains("ShouldNotBeUsed") })
        assertEquals("import_batch1_repaired_cloze_1", draft.ankiCards[0].id)
        assertEquals("08_Pharmacology", draft.ankiCards[0].selectedNotebookId)
        assertEquals("import_batch1_repaired_cloze_2", draft.ankiCards[1].id)
        assertEquals("", draft.ankiCards[1].tags)
    }

    @Test
    fun `keyword matcher assigns all 13 notebook categories accurately`() {
        val cases = listOf(
            Triple("Internal Medicine", "Cardiology & Critical Care Shock", "01_IM_Cardio_Pulm_CritCare_Neuro"),
            Triple("ID", "Malaria and TB Meningitis", "02_IM_Infectious_Diseases"),
            Triple("Nephro / Endo", "Lupus nephritis KDIGO", "03_IM_Nephro_Endo_Rheum"),
            Triple("GI & Liver", "Heme/Onc tumor lysis", "04_IM_GI_Heme_Onc"),
            Triple("Surgery", "ATLS Trauma", "05_Surgery"),
            Triple("Paediatric ICU", "Neonatal hypoglycemia", "06_Pediatrics"),
            Triple("OBG", "Postpartum hemorrhage obstetrics", "07_Obstetrics_and_Gynecology"),
            Triple("Pharmacology", "Antidote toxicology", "08_Pharmacology"),
            Triple("Pathology", "Microbiology stains", "09_Pathology_and_Microbiology"),
            Triple("Radiology", "Anaesthesia volatile agents", "10_Radiology_and_Anesthesia"),
            Triple("ENT", "Ophthalmology & Ortho elbow", "11_Ortho_ENT_Ophthalmology"),
            Triple("Dermatology", "Psychiatry capacity", "12_Dermatology_and_Psychiatry"),
            Triple("PSM & Forensic", "Biochemistry & Embryology", "13_PSM_Forensic_and_Basic_Sciences")
        )

        cases.forEach { (subject, label, expectedNotebookId) ->
            val match = KnowledgeJsonImporter.matchNotebook("", subject, label)
            assertTrue("Expected auto-sort for $subject / $label", match.wasAutoSorted)
            assertEquals("Mismatch for $subject / $label", expectedNotebookId, match.notebookId)
        }
    }

    @Test
    fun `review save flow writes deterministically without duplicates and leaves existing items untouched`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openInMemoryDb(context)
        try {
            val repo = MedRepository(db, context)
            repo.ensureSeeded()
            val initialSeedNotesCount = db.notebookNoteDao().count()
            val initialSeedAnkiCount = db.ankiCardDao().count()
            val initialVignettesCount = db.vignetteDao().count()
            assertTrue(initialSeedNotesCount > 0)
            assertTrue(initialSeedAnkiCount > 0)

            val json = """
                {
                  "cleaned_subject_markdown_blocks": [
                    {
                      "block_id": "cardio_01",
                      "subject": "Cardiology",
                      "markdown_content": "Title: ACS Audit\nExam focus: Step 3\nTopics: NSTEMI, RVMI\nAudit flag: VERIFIED\n\n- **RVMI preload:** Give normal saline; avoid nitrates.\n- **High-risk NSTEMI:** Early invasive angiography within 24 hours."
                    }
                  ],
                  "anki_export": {
                    "cloze_cards_tsv": "{{c1::V4R}}\tLead to obtain in inferior STEMI\tcardio"
                  }
                }
            """.trimIndent()

            val parsed1 = (KnowledgeJsonImporter.parseJson(json, "acs.json") as KnowledgeJsonParseOutcome.Success).draft
            // Before Save: Room count must not change
            assertEquals(initialSeedNotesCount, db.notebookNoteDao().count())
            assertEquals(initialSeedAnkiCount, db.ankiCardDao().count())

            // User adjusts dropdown in Review (e.g., moves bullet 2 to Pharmacology) before saving
            val editedDraft = parsed1.copy(
                notes = parsed1.notes.map { note ->
                    if (note.id == "import_cardio_01_2") note.copy(selectedNotebookId = "08_Pharmacology") else note
                }
            )
            val counts = editedDraft.countsPerNotebook()
            assertEquals(2, counts.size)

            val savedOk = repo.saveImportedKnowledge(
                notes = KnowledgeJsonImporter.toNoteEntities(editedDraft),
                ankiCards = KnowledgeJsonImporter.toAnkiCardEntities(editedDraft)
            )
            assertTrue(savedOk)
            assertEquals(initialSeedNotesCount + 2, db.notebookNoteDao().count())
            assertEquals(initialSeedAnkiCount + 1, db.ankiCardDao().count())
            assertEquals(initialVignettesCount, db.vignetteDao().count())

            val savedNote2 = db.notebookNoteDao().getById("import_cardio_01_2")!!
            assertEquals("08_Pharmacology", savedNote2.notebookId)
            assertEquals(SubjectTrack.INTERNAL_MEDICINE.id, savedNote2.subjectTrackId)

            val savedCard = db.ankiCardDao().getById("import_cardio_01_cloze_1")!!
            assertEquals(AnkiCardTrack.CLOZE_TSV.name, savedCard.track)

            // Move to notebook updates both notebookId and subjectTrackId
            assertTrue(repo.moveImportedNoteToNotebook("import_cardio_01_2", "11_Ortho_ENT_Ophthalmology"))
            val movedNote2 = db.notebookNoteDao().getById("import_cardio_01_2")!!
            assertEquals("11_Ortho_ENT_Ophthalmology", movedNote2.notebookId)
            assertEquals(SubjectTrack.OPHTHALMOLOGY.id, movedNote2.subjectTrackId)

            // Re-importing the exact same file replaces deterministic IDs with zero duplicates
            val parsed2 = (KnowledgeJsonImporter.parseJson(json, "acs.json") as KnowledgeJsonParseOutcome.Success).draft
            assertTrue(
                repo.saveImportedKnowledge(
                    notes = KnowledgeJsonImporter.toNoteEntities(parsed2),
                    ankiCards = KnowledgeJsonImporter.toAnkiCardEntities(parsed2)
                )
            )
            assertEquals(initialSeedNotesCount + 2, db.notebookNoteDao().count())
            assertEquals(initialSeedAnkiCount + 1, db.ankiCardDao().count())
            assertEquals(initialVignettesCount, db.vignetteDao().count())
        } finally {
            db.close()
        }
    }

    @Test
    fun `malformed json wrong extension and empty json return clear errors without crashing`() {
        val badExtension = KnowledgeJsonImporter.parseJson("{}", "lecture.txt")
        assertTrue(badExtension is KnowledgeJsonParseOutcome.Error)
        assertTrue((badExtension as KnowledgeJsonParseOutcome.Error).message.contains(".json"))

        val malformed = KnowledgeJsonImporter.parseJson("{ not valid json", "broken.json")
        assertTrue(malformed is KnowledgeJsonParseOutcome.Error)
        assertTrue((malformed as KnowledgeJsonParseOutcome.Error).message.contains("Malformed JSON"))

        val emptyContent = KnowledgeJsonImporter.parseJson("   ", "empty.json")
        assertTrue(emptyContent is KnowledgeJsonParseOutcome.Error)

        val unrelatedObject = KnowledgeJsonImporter.parseJson("""{"vignettes":[{"id":"v1"}]}""", "only_vignettes.json")
        assertTrue(unrelatedObject is KnowledgeJsonParseOutcome.Error)
    }
}
