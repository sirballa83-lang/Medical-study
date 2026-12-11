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
    fun `parses video-notes shape creating one Source card and clean bullet-only cards`() {
        val videoNotesJson = """
            {
              "source_video": "https://example.org/watch?v=abc",
              "cleaned_subject_markdown_blocks": [
                {
                  "block_id": "vid_ortho_01",
                  "subject": "Orthopedics & Ophthalmology",
                  "video_title": "Pediatric Elbow & Eye Emergencies",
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

        // 1 Source card + 2 bullet cards (lines starting with "- **")
        assertEquals(3, draft.notes.size)
        assertEquals(2, draft.ankiCards.size)
        assertEquals(1, draft.skippedMalformedAnkiRows)
        assertTrue(draft.unsortedBlockLabels.isEmpty())

        val sourceCard = draft.notes[0]
        val bullet1 = draft.notes[1]
        val bullet2 = draft.notes[2]

        assertEquals("import_vid_ortho_01_source", sourceCard.id)
        assertEquals("import_vid_ortho_01_1", bullet1.id)
        assertEquals("import_vid_ortho_01_2", bullet2.id)

        assertEquals(
            "Source: Pediatric Elbow & Eye Emergencies. Link: https://guidelines.example.org/supracondylar. [VERIFIED_AAOS]",
            sourceCard.cleanedMarkdown
        )
        assertEquals("11_Ortho_ENT_Ophthalmology", sourceCard.selectedNotebookId)
        assertEquals("11_Ortho_ENT_Ophthalmology", bullet1.selectedNotebookId)
        assertEquals("11_Ortho_ENT_Ophthalmology", bullet2.selectedNotebookId)

        // Bullet cards contain ONLY their bullet text and NO block-level fields
        assertEquals(
            "- **Pink pulseless supracondylar elbow fracture:** Perform immediate closed reduction and percutaneous pinning; do not delay for arteriography.",
            bullet1.cleanedMarkdown
        )
        assertEquals(
            "- **Acute angle-closure eye emergency:** Lower IOP rapidly with IV acetazolamide plus topical timolol and pilocarpine.",
            bullet2.cleanedMarkdown
        )
        listOf(bullet1, bullet2).forEach { bullet ->
            assertEquals("", bullet.title)
            assertEquals("", bullet.examFocus)
            assertEquals("", bullet.primaryTopics)
            assertEquals("", bullet.auditFlag)
            assertEquals("", bullet.blockId)
            assertEquals("", bullet.subjectRaw)
            assertEquals("", bullet.sourceUrl)
            assertFalse(bullet.cleanedMarkdown.contains("Pediatric Elbow & Eye Emergencies"))
            assertFalse(bullet.cleanedMarkdown.contains("ERMP 2027"))
            assertFalse(bullet.cleanedMarkdown.contains("VERIFIED_AAOS"))
            assertFalse(bullet.cleanedMarkdown.contains("guidelines.example.org"))
        }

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
    fun `parses repaired batch1 shape preferring anki_export creating only Source card when no bullets exist`() {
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

        // Block 1 (no bullets) -> 1 Source card only; Block 2 (1 bullet) -> 1 Source card + 1 bullet card
        assertEquals(3, draft.notes.size)

        val b1Source = draft.notes[0]
        assertEquals("import_b1_no_bullet_source", b1Source.id)
        assertEquals("05_Surgery", b1Source.selectedNotebookId)
        assertTrue(b1Source.wasAutoSorted)
        assertEquals("Source: Damage Control Resuscitation. VERIFIED", b1Source.cleanedMarkdown)

        val b2Source = draft.notes[1]
        val b2Bullet = draft.notes[2]
        assertEquals("import_b1_unsorted_source", b2Source.id)
        assertEquals("Source: Unclassified Pearl. DRAFT", b2Source.cleanedMarkdown)
        assertFalse(b2Source.wasAutoSorted)
        assertEquals("import_b1_unsorted_1", b2Bullet.id)
        assertEquals("- **Generic pearl:** Always verify baseline vital signs before imaging.", b2Bullet.cleanedMarkdown)
        assertFalse(b2Bullet.wasAutoSorted)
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
    fun `review save flow writes deterministically without duplicates and leaves bullet entities clean`() = runTest {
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
                      "source_url": "https://guidelines.example.org/acs",
                      "markdown_content": "Title: ACS Audit\nExam focus: Step 3\nTopics: NSTEMI, RVMI\nAudit flag: VERIFIED\n\n- **RVMI preload:** Give normal saline; avoid nitrates.\n- **High-risk NSTEMI:** Early invasive angiography within 24 hours."
                    }
                  ],
                  "anki_export": {
                    "cloze_cards_tsv": "{{c1::V4R}}\tLead to obtain in inferior STEMI\tcardio"
                  }
                }
            """.trimIndent()

            val parsed1 = (KnowledgeJsonImporter.parseJson(json, "acs.json") as KnowledgeJsonParseOutcome.Success).draft
            // 1 source card + 2 bullet cards = 3 notes
            assertEquals(3, parsed1.notes.size)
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
            assertEquals(initialSeedNotesCount + 3, db.notebookNoteDao().count())
            assertEquals(initialSeedAnkiCount + 1, db.ankiCardDao().count())
            assertEquals(initialVignettesCount, db.vignetteDao().count())

            val savedSource = db.notebookNoteDao().getById("import_cardio_01_source")!!
            assertEquals(
                "Source: ACS Audit. Link: https://guidelines.example.org/acs. VERIFIED",
                savedSource.cleanedMarkdown
            )

            val savedNote2 = db.notebookNoteDao().getById("import_cardio_01_2")!!
            assertEquals("08_Pharmacology", savedNote2.notebookId)
            assertEquals(SubjectTrack.INTERNAL_MEDICINE.id, savedNote2.subjectTrackId)
            assertEquals("", savedNote2.title)
            assertEquals("", savedNote2.speakerFaculty)
            assertEquals("", savedNote2.examFocus)
            assertEquals("", savedNote2.primaryTopics)
            assertEquals("", savedNote2.auditFlag)
            assertEquals(
                "- **High-risk NSTEMI:** Early invasive angiography within 24 hours.",
                savedNote2.cleanedMarkdown
            )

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
            assertEquals(initialSeedNotesCount + 3, db.notebookNoteDao().count())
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
