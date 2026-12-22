package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ClinicalAmbiguityEngine
import com.example.data.ai.ClinicalCorrectnessValidator
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.OptionAuditVerdictInput
import com.example.data.ai.QBankQualityEngine
import com.example.data.local.AskQuotaStore
import com.example.data.local.BatchGeneratorCoordinator
import com.example.data.local.LeafVignetteSummary
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditEntity
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.local.VignetteEntity
import com.example.data.local.VignetteLeafEntity
import com.example.data.local.VignetteLeafSource
import com.example.data.model.AmbiguityStatus
import com.example.data.model.BatchGenerationState
import com.example.data.model.BatchSlot
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.QuestionIntent
import com.example.data.model.ReasoningLevel
import com.example.data.model.TopicLeaf
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Step 9 deterministic regression tests for QBank and Batch Generation quality,
 * reliability, validation, duplicate prevention, and persistence.
 *
 * NOTE: All clinical vignettes and mocked data in this file are SYNTHETIC test
 * fixtures created solely to verify automated software behavior — NOT live API calls
 * and NOT verified medical advice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step9QBankAndBatchGenerationQualityTest {

    private lateinit var context: Context
    private lateinit var db: MedMasteryDatabase
    private lateinit var repository: MedRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MedRepository(db, context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun testLeaves(): List<TopicLeaf> = listOf(
        TopicLeaf(
            leafId = "im-renal-hyperkalemia",
            name = "Hyperkalemia",
            specialtyTrack = "internal_medicine",
            examFamilies = listOf("ERMP_2027", "USMLE_3"),
            newItemsTarget = 3
        ),
        TopicLeaf(
            leafId = "im-cardio-afib",
            name = "Atrial Fibrillation",
            specialtyTrack = "internal_medicine",
            examFamilies = listOf("ERMP_2027", "USMLE_3"),
            newItemsTarget = 3
        )
    )

    private fun validItemJson(
        id: String = "leaf-draft",
        title: String = "Acute Hyperkalemia with Peaked T Waves",
        subject: String = "internal_medicine",
        stem: String = "A 58-year-old man with chronic kidney disease presents with weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and serum potassium is 6.9 mmol/L. ECG shows peaked T waves and widened QRS complexes. What is the next best step in management?",
        optionA: String = "IV calcium gluconate",
        optionB: String = "Oral sodium polystyrene sulfonate alone",
        optionC: String = "Repeat serum potassium tomorrow",
        optionD: String = "IV normal saline bolus only",
        optionE: String = "Oral furosemide alone",
        correctOption: String = "A"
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
                {"label": "A", "text": "$optionA", "correct": ${correctOption == "A"}},
                {"label": "B", "text": "$optionB", "correct": ${correctOption == "B"}},
                {"label": "C", "text": "$optionC", "correct": ${correctOption == "C"}},
                {"label": "D", "text": "$optionD", "correct": ${correctOption == "D"}},
                {"label": "E", "text": "$optionE", "correct": ${correctOption == "E"}}
              ],
              "probe": "Which intervention immediately stabilizes cardiac membrane excitability?",
              "deductive_chain": [
                "Serum potassium of 6.9 mmol/L with widened QRS indicates severe hyperkalemia with cardiotoxicity.",
                "Immediate myocardial membrane stabilization is required before shifting or eliminating potassium.",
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
                "next_best_step": "IV regular insulin with 50% dextrose",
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
                "dose": "10 mL IV over 2 to 3 minutes [CHECK]",
                "route": "IV",
                "duration": "Single slow infusion, repeat once if ECG persists",
                "monitoring": "Continuous cardiac telemetry",
                "contraindication": "Concurrent digoxin toxicity",
                "tag": "CHECK"
              },
              "transfer_question": "What changes if the patient has no ECG changes and K is 5.6 mmol/L?",
              "pearl": "Stabilize cardiac membrane first whenever hyperkalemia alters the ECG."
            }
        """.trimIndent()
    }

    private fun syntheticVignette(
        id: String = "test-q1",
        title: String = "Acute STEMI in 62-year-old",
        stem: String = "A 62-year-old man presents with severe retrosternal chest pain for 90 minutes. BP is 135/85 mmHg, pulse is 88 beats/min, and oxygen saturation is 98% on room air. ECG reveals 3 mm ST elevation in leads II, III, and aVF. What is the next best step in management?",
        correctOption: String = "B",
        optionA: String = "Oral diltiazem alone",
        optionB: String = "Immediate coronary angiography and reperfusion",
        optionC: String = "Discharge home with outpatient follow-up",
        optionD: String = "Exercise treadmill testing",
        optionE: String = "Oral ibuprofen 800 mg",
        distractorAudit: String = "A||DISTRACTOR: Ineffective for acute occlusion | Correct if: Rate control in stable AF;;B||CORRECT: Guideline reperfusion standard | Correct if: Acute STEMI within window;;C||DISTRACTOR: Life-threatening condition | Correct if: Non-cardiac chest pain ruled out;;D||DISTRACTOR: Contraindicated in acute MI | Correct if: Stable angina risk stratification;;E||DISTRACTOR: NSAID worsens outcomes in MI | Correct if: Mild musculoskeletal chest wall strain"
    ): VignetteEntity {
        return VignetteEntity(
            id = id,
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP_2027,USMLE_3",
            confidenceTag = "CHECK",
            title = title,
            clinicalVignette = stem,
            optionA = optionA,
            optionB = optionB,
            optionC = optionC,
            optionD = optionD,
            optionE = optionE,
            correctOption = correctOption,
            phase1ProbeHint = "Which management pathway restores myocardial perfusion?",
            phase2DeductiveChain = "1. ST elevations in inferior leads indicate acute transmural infarction.\n2. Reperfusion within guidelines limits infarct size and mortality.\n3. Emergent coronary angiography is indicated.",
            phase3DistractorAudit = distractorAudit,
            phase4RevisionRows = "Reperfusion||Primary PCI <= 90 min||Fibrinolysis if PCI delay > 120 min [HIGH]",
            ethiopianVsInternational = "Primary PCI preferred internationally [CHECK]",
            phase5SynapseLink = "Time is muscle in acute ST-elevation MI.",
            similarConceptFollowup = "What if presentation is at 18 hours with ongoing pain?",
            isAiGenerated = true,
            createdAt = System.currentTimeMillis()
        )
    }

    // =========================================================================
    // GROUP A: Individual QBank Question Generation Quality & Validation
    // =========================================================================

    @Test
    fun groupA_individualQuestion_validatesIntentAndLeadIn_cleanPass() {
        val v = syntheticVignette()
        val report = VignetteValidator.validateGeneratedVignette(
            vignette = v,
            declaredIntent = QuestionIntent.NEXT_BEST_STEP
        )
        assertTrue("Expected valid report for cleanly constructed question", report.isVerified)
        assertEquals(AmbiguityStatus.VALID_SINGLE_BEST_ANSWER, report.ambiguityStatus)
        assertTrue("Defects must be empty", report.defects.isEmpty())
    }

    @Test
    fun groupA_individualQuestion_detectsForbiddenBuzzwords() {
        val v = syntheticVignette(
            stem = "A 62-year-old man presents with a pathognomonic finding of crushing chest pain for 90 minutes. BP is 135/85 mmHg, pulse is 88 beats/min, and O2 saturation is 98% on room air. What is the next best step?"
        )
        val report = VignetteValidator.validateGeneratedVignette(vignette = v)
        assertFalse("Question with buzzword must fail verification", report.isVerified)
        assertTrue(
            "Report must mention forbidden buzzword",
            report.defects.any { it.contains("buzzword", ignoreCase = true) || it.contains("pathognomonic", ignoreCase = true) }
        )
    }

    @Test
    fun groupA_individualQuestion_calibratesThirdVsFourthOrderFeatures() {
        // Stem with 4th-order multi-stage decision features (treatment failure + creatinine/CKD)
        val fourthOrderStem = "A 65-year-old woman with chronic kidney disease and baseline creatinine of 2.1 mg/dL is treated for severe community-acquired pneumonia. BP is 90/60 mmHg, heart rate is 104 beats/min, and temperature is 38.6 °C. Her fever and hypoxemia worsen despite 48 hours of IV ceftriaxone. What is the next best step?"
        val depthReport = QBankQualityEngine.evaluateCognitiveDepth(fourthOrderStem, declaredOrder = "4th-order")
        assertTrue("Must detect multi-stage clinical features", depthReport.hasMultiStageFeatures)
        assertEquals(ReasoningLevel.FOURTH_ORDER, depthReport.calibratedDepth)
        assertTrue("Must identify refractory/failure and renal features", depthReport.featuresFound.isNotEmpty())

        // Pure single-stage 3rd order presentation
        val thirdOrderStem = "A 24-year-old woman presents with burning dysuria and urinary frequency for 3 days. Temperature is 36.8 °C, pulse is 72 beats/min, and BP is 118/74 mmHg. Suprapubic tenderness is present. What is the most likely diagnosis?"
        val depthReport3 = QBankQualityEngine.evaluateCognitiveDepth(thirdOrderStem, declaredOrder = "3rd-order")
        assertFalse("Single-stage presentation lacks 4th-order multi-stage escalation", depthReport3.hasMultiStageFeatures)
        assertEquals(ReasoningLevel.THIRD_ORDER, depthReport3.calibratedDepth)
    }

    @Test
    fun groupA_individualQuestion_verifiesDistractorAuditCompleteness() {
        // Missing option E in distractor audit
        val badAuditVignette = syntheticVignette(
            distractorAudit = "A||DISTRACTOR: wrong | Correct if: other;;B||CORRECT: right | Correct if: this;;C||DISTRACTOR: wrong | Correct if: other;;D||DISTRACTOR: wrong | Correct if: other"
        )
        val report = VignetteValidator.validateGeneratedVignette(badAuditVignette)
        assertFalse("Incomplete distractor audit must fail", report.isVerified)
        assertTrue(
            "Defect must flag incomplete distractor audit",
            report.defects.any { it.contains("Distractor audit must cover every option A-E", ignoreCase = true) }
        )
    }

    // =========================================================================
    // GROUP B: Answer-Key Integrity and Option Distractor Diversity
    // =========================================================================

    @Test
    fun groupB_answerKey_flagsMismatchWhenCorrectKeyMarkedAsDistractorInAudit() {
        val audits = listOf(
            OptionAuditVerdictInput(letter = "A", verdict = "CORRECT", reason = "Membrane stabilizer"),
            OptionAuditVerdictInput(letter = "B", verdict = "DISTRACTOR", reason = "Wrong"),
            OptionAuditVerdictInput(letter = "C", verdict = "DISTRACTOR", reason = "Wrong"),
            OptionAuditVerdictInput(letter = "D", verdict = "DISTRACTOR", reason = "Wrong"),
            OptionAuditVerdictInput(letter = "E", verdict = "DISTRACTOR", reason = "Wrong")
        )
        // Declared key is "B", but option analysis marked "B" as DISTRACTOR and "A" as CORRECT
        val auditReport = QBankQualityEngine.validateAnswerKeyIntegrity(
            correctOption = "B",
            optionAudits = audits
        )
        assertFalse("Mismatch must be detected", auditReport.isConsistent)
        assertEquals("KEY_MARKED_AS_DISTRACTOR", auditReport.detectedConflict)
        assertEquals("B", auditReport.declaredCorrect)
        assertTrue(
            "Report must state that author key was NOT modified",
            auditReport.reason.contains("safety alert", ignoreCase = true)
        )
    }

    @Test
    fun groupB_answerKey_flagsMultipleCorrectOptionsInDistractorAudit() {
        val audits = listOf(
            OptionAuditVerdictInput(letter = "A", verdict = "CORRECT", reason = "Primary treatment"),
            OptionAuditVerdictInput(letter = "B", verdict = "CORRECT", reason = "Also valid treatment"),
            OptionAuditVerdictInput(letter = "C", verdict = "DISTRACTOR", reason = "Wrong"),
            OptionAuditVerdictInput(letter = "D", verdict = "DISTRACTOR", reason = "Wrong"),
            OptionAuditVerdictInput(letter = "E", verdict = "DISTRACTOR", reason = "Wrong")
        )
        val auditReport = QBankQualityEngine.validateAnswerKeyIntegrity(
            correctOption = "A",
            optionAudits = audits
        )
        assertFalse("Must flag multiple correct options", auditReport.isConsistent)
        assertEquals("MULTIPLE_CORRECT_OPTIONS", auditReport.detectedConflict)
    }

    @Test
    fun groupB_optionDiversity_detectsDuplicateOptions() {
        val options = listOf(
            "A" to "IV calcium gluconate",
            "B" to "Oral furosemide",
            "C" to "IV calcium gluconate", // Duplicate of A
            "D" to "Hemodialysis",
            "E" to "Insulin with dextrose"
        )
        val report = QBankQualityEngine.evaluateOptionDiversity(options)
        assertFalse("Duplicate options must fail", report.isValid)
        assertTrue(
            "Issue must specify duplicate options",
            report.issues.any { it.contains("Duplicate options detected", ignoreCase = true) }
        )
    }

    @Test
    fun groupB_optionDiversity_detectsNonStandardFormulas() {
        val options = listOf(
            "A" to "IV regular insulin",
            "B" to "IV dextrose",
            "C" to "All of the above", // Forbidden USMLE/ERMP anti-pattern
            "D" to "Hemodialysis",
            "E" to "Nebulized albuterol"
        )
        val report = QBankQualityEngine.evaluateOptionDiversity(options)
        assertFalse("Non-standard distractor formula must fail", report.isValid)
        assertTrue(
            "Issue must flag non-standard formula",
            report.issues.any { it.contains("non-standard distractor formula", ignoreCase = true) }
        )
    }

    // =========================================================================
    // GROUP C: Duplicate & Near-Duplicate Question Detection
    // =========================================================================

    @Test
    fun groupC_duplicateEngine_detectsExactDuplicateStemAndTitle() {
        val stemA = "A 58-year-old man presents with serum potassium 6.9 mmol/L and peaked T waves."
        val stemB = "a 58-year-old man presents with serum potassium 6.9 mmol/L and peaked T waves.   "
        assertTrue("Exact duplicates with whitespace/case difference must match", QBankQualityEngine.isExactDuplicate(stemA, stemB))
        assertTrue("isNearDuplicate must also return true for exact match", QBankQualityEngine.isNearDuplicate(stemA, stemB))
    }

    @Test
    fun groupC_duplicateEngine_detectsNearDuplicateWithHighTokenOverlap() {
        val stemA = "A 58-year-old man with chronic kidney disease presents with severe weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and potassium is 6.9 mmol/L. ECG shows peaked T waves. What is the next best step?"
        val stemB = "A 58-year-old male with chronic kidney disease comes in with weakness for 2 days. Heart rate is 48 beats/min, BP 110/70 mmHg, potassium 6.9 mmol/L. Electrocardiogram reveals peaked T waves. What is the next best step in management?"
        assertTrue(
            "Near duplicate rephrasing of the same clinical scenario must be detected",
            QBankQualityEngine.isNearDuplicate(stemA, stemB, similarityThreshold = 0.65)
        )
    }

    @Test
    fun groupC_duplicateEngine_permitsDistinctClinicalScenariosOnSameTopic() {
        // Both cases are about Hyperkalemia, but one is emergency ECG toxicity and the other is outpatient ACE-inhibitor lab finding
        val acuteStem = "A 58-year-old man with chronic kidney disease presents with severe weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and potassium is 6.9 mmol/L. ECG shows peaked T waves. What is the next best step?"
        val chronicStem = "A 64-year-old asymptomatic woman on lisinopril is found to have a serum potassium of 5.3 mmol/L on routine surveillance labs. ECG is completely normal. What is the most appropriate next step?"
        assertFalse(
            "Distinct clinical scenarios on the same condition must NOT be flagged as duplicates",
            QBankQualityEngine.isNearDuplicate(acuteStem, chronicStem, similarityThreshold = 0.70)
        )
    }

    @Test
    fun groupC_duplicateEngine_detectsWithinBatchDuplicates() {
        val candidates = listOf(
            QBankQualityEngine.BatchItemCandidate(
                itemIndex = 1,
                leafId = "im-renal-hyperkalemia",
                title = "Severe Hyperkalemia with ECG Changes",
                stem = "A 58-year-old man with CKD has potassium 6.9 mmol/L and peaked T waves with widened QRS. Next best step?"
            ),
            QBankQualityEngine.BatchItemCandidate(
                itemIndex = 2,
                leafId = "im-cardio-afib",
                title = "Atrial Fibrillation with RVR",
                stem = "A 71-year-old man has irregular pulse of 145 beats/min and palpitations for 4 hours. Next step?"
            ),
            QBankQualityEngine.BatchItemCandidate(
                itemIndex = 3,
                leafId = "im-renal-hyperkalemia",
                title = "Severe Hyperkalemia Peaked T Waves",
                stem = "A 58-year-old male with CKD has potassium of 6.9 mmol/L and peaked T waves with wide QRS. What is the next best step?"
            )
        )
        val findings = QBankQualityEngine.detectBatchDuplicates(candidates, similarityThreshold = 0.65)
        assertEquals("Must detect exactly 1 pairwise duplicate within the batch", 1, findings.size)
        val match = findings.first()
        assertEquals(1, match.firstIndex)
        assertEquals(3, match.secondIndex)
        assertTrue("Reason must note overlap between slots 1 and 3", match.reason.contains("slot 1 and 3"))
    }

    @Test
    fun groupC_duplicateEngine_detectsDuplicateAgainstExistingQBankSummaries() {
        val existing = listOf(
            LeafVignetteSummary(
                vignetteId = "im-renal-hyperkalemia-0001",
                title = "Acute Hyperkalemia with Peaked T Waves",
                clinicalVignette = "A 58-year-old man with chronic kidney disease presents with severe weakness. Potassium is 6.9 mmol/L with peaked T waves. What is the next best step?"
            )
        )
        val candidateStem = "A 58-year-old man with chronic kidney disease comes in with weakness. Potassium level is 6.9 mmol/L with peaked T waves on ECG. What is the next best step?"
        val match = QBankQualityEngine.checkDuplicateAgainstExisting(
            candidateTitle = "Hyperkalemia with Peaked T Waves",
            candidateStem = candidateStem,
            existingSummaries = existing,
            similarityThreshold = 0.65
        )
        assertNotNull("Must flag near-duplicate against existing QBank summary", match)
        assertEquals("im-renal-hyperkalemia-0001", match?.matchedId)
        assertTrue("Reason must specify overlap percentage or match ID", match?.reason?.contains("im-renal-hyperkalemia-0001") == true)
    }

    // =========================================================================
    // GROUP D: Batch Generation Reliability, Partial Failure & Resume
    // =========================================================================

    @Test
    fun groupD_batchCoordinator_handlesIndividualItemFailureGracefully() = runBlocking {
        val quotaStore = AskQuotaStore(context)
        var generatedItemCount = 0

        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = { emptyList() },
            getSummariesForLeaf = { emptyList() },
            saveBatchVignette = { _, _ -> },
            onCloudSave = {},
            generateItemJson = { slot, _ ->
                generatedItemCount++
                if (slot.slotNumberInBatch == 2) {
                    // Item 2 produces broken / invalid JSON
                    "{ invalid json content }"
                } else if (slot.slotNumberInBatch == 1) {
                    validItemJson(
                        id = "${slot.leaf.leafId}-slot1",
                        title = "Acute Hyperkalemia Weakness",
                        stem = "A 58-year-old man with chronic kidney disease presents with severe weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and potassium is 6.9 mmol/L. What is the next best step?"
                    )
                } else {
                    validItemJson(
                        id = "${slot.leaf.leafId}-slot3",
                        title = "Atrial Fibrillation with Rapid Ventricular Response",
                        stem = "A 71-year-old woman presents with palpitations, lightheadedness, and shortness of breath for 6 hours. Heart rate is 144 beats/min and irregularly irregular, BP is 126/82 mmHg, and respiratory rate is 18 breaths/min. What is the next best step?"
                    )
                }
            }
        )

        val result = coordinator.runBatch(
            leaves = testLeaves(),
            specialtyTrack = "internal_medicine",
            requestedCount = 3
        )

        assertTrue("Batch must finish with Done state despite individual item failure", result is BatchGenerationState.Done)
        val summary = (result as BatchGenerationState.Done).summary
        assertEquals("2 valid items must be saved", 2, summary.savedCount)
        assertEquals("1 invalid item must be rejected", 1, summary.rejectedCount)
        assertEquals(1, summary.rejectedItems.size)
        assertEquals(2, summary.rejectedItems[0].itemIndex)
        assertEquals("parse error", summary.rejectedItems[0].reason)
        assertNull("Stopped reason must be null for completed batch", summary.stoppedReason)
    }

    @Test
    fun groupD_batchCoordinator_rejectsDuplicateScenarioWithinBatch() = runBlocking {
        val quotaStore = AskQuotaStore(context)
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = { emptyList() },
            getSummariesForLeaf = { emptyList() },
            saveBatchVignette = { _, _ -> },
            onCloudSave = {},
            generateItemJson = { slot, _ ->
                // Both slots generate the identical scenario
                validItemJson(
                    id = "${slot.leaf.leafId}-draft",
                    title = "Identical Hyperkalemia Scenario",
                    stem = "A 58-year-old man with chronic kidney disease presents with weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and serum potassium is 6.9 mmol/L. ECG shows peaked T waves. What is the next best step?"
                )
            }
        )

        val result = coordinator.runBatch(
            leaves = testLeaves(),
            specialtyTrack = "internal_medicine",
            requestedCount = 2
        )

        assertTrue(result is BatchGenerationState.Done)
        val summary = (result as BatchGenerationState.Done).summary
        assertEquals("First item is saved", 1, summary.savedCount)
        assertEquals("Second duplicate item is rejected", 1, summary.rejectedCount)
        assertTrue("Duplicate count must be at least 1", summary.duplicateCount >= 1)
        val rejection = summary.rejectedItems.first()
        assertTrue("Rejection reason must mention duplicate", rejection.reason.contains("duplicate", ignoreCase = true))
    }

    @Test
    fun groupD_batchCoordinator_tracksDetailedRejectionReasonsAndMetrics() = runBlocking {
        val quotaStore = AskQuotaStore(context)
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = { emptyList() },
            getSummariesForLeaf = { emptyList() },
            saveBatchVignette = { _, _ -> },
            onCloudSave = {},
            generateItemJson = { slot, _ ->
                if (slot.slotNumberInBatch == 1) {
                    // Item with missing unit numbers
                    validItemJson(
                        title = "Short stem without numbers",
                        stem = "A man presents with weakness. What is the next best step?"
                    )
                } else {
                    validItemJson(
                        title = "Valid Scenario 2",
                        stem = "A 58-year-old man with chronic kidney disease presents with weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and serum potassium is 6.9 mmol/L. What is the next best step?"
                    )
                }
            }
        )

        val result = coordinator.runBatch(
            leaves = testLeaves(),
            specialtyTrack = "internal_medicine",
            requestedCount = 2
        )

        assertTrue(result is BatchGenerationState.Done)
        val summary = (result as BatchGenerationState.Done).summary
        assertEquals(1, summary.savedCount)
        assertEquals(1, summary.rejectedCount)
        assertTrue(
            "Rejected reason must state numbers with units",
            summary.rejectedItems.first().reason.contains("numbers with clinical/time/age units", ignoreCase = true)
        )
    }

    @Test
    fun groupD_batchCoordinator_resumeBatchFulfillsRemainingWithoutExtraQuota() = runBlocking {
        val quotaStore = AskQuotaStore(context)
        val existingLeafRows = listOf(
            VignetteLeafEntity(
                vignetteId = "im-renal-hyperkalemia-0001",
                leafId = "im-renal-hyperkalemia",
                difficultyTier = "L2",
                trapClass = "premature_closure",
                acuity = "urgent",
                examFamilies = "ERMP_2027",
                source = VignetteLeafSource.BATCH,
                createdAt = 1000L
            )
        )

        val savedItems = mutableListOf<String>()
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = { existingLeafRows },
            getSummariesForLeaf = { emptyList() },
            saveBatchVignette = { v, _ -> savedItems.add(v.id) },
            onCloudSave = {},
            generateItemJson = { slot, _ ->
                if (slot.slotNumberInBatch == 1) {
                    validItemJson(
                        id = "${slot.leaf.leafId}-item1",
                        title = "Acute Hyperkalemia Presentation",
                        stem = "A 58-year-old man with chronic kidney disease presents with severe weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and potassium is 6.9 mmol/L. What is the next best step?"
                    )
                } else {
                    validItemJson(
                        id = "${slot.leaf.leafId}-item2",
                        title = "Atrial Fibrillation with Tachycardia",
                        stem = "A 68-year-old woman presents with sudden palpitations, dizziness, and dyspnea for 4 hours. Pulse is 142 beats/min and irregular, BP is 128/80 mmHg, and oxygen saturation is 97% on ambient air. What is the next best step?"
                    )
                }
            }
        )

        // Resume batch without consuming additional quota
        val remainingBefore = coordinator.getRemainingBatchesToday()
        val result = coordinator.resumeBatch(
            leaves = testLeaves(),
            specialtyTrack = "internal_medicine",
            requestedCount = 2
        )

        assertTrue("Resume batch must succeed", result is BatchGenerationState.Done)
        val summary = (result as BatchGenerationState.Done).summary
        assertEquals("Should save remaining target items", 2, summary.savedCount)
        val remainingAfter = coordinator.getRemainingBatchesToday()
        assertEquals("ResumeBatch must NOT consume extra quota tickets", remainingBefore, remainingAfter)
    }

    // =========================================================================
    // GROUP E: Persistence, Retrieval, and Attempt Integrity
    // =========================================================================

    @Test
    fun groupE_persistence_preservesVignetteDetailAndCitationAuditWithFlags() = runBlocking {
        val v = syntheticVignette(id = "persisted-vignette-1")
        val prov = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-2.5-flash",
            fallbackModelName = "gemini-2.0-flash",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("https://www.acc.org/guidelines"),
            librarySources = emptyList()
        )
        val warnings = listOf("dose_check:verify renal adjustment [CHECK]")

        repository.saveAiGeneratedVignette(
            vignette = v,
            provenance = prov,
            validationWarnings = warnings
        )

        // Verify VignetteEntity persistence
        val retrievedVignette = db.vignetteDao().getById("persisted-vignette-1")
        assertNotNull("VignetteEntity must be persisted", retrievedVignette)
        assertEquals("persisted-vignette-1", retrievedVignette?.id)
        assertEquals("Acute STEMI in 62-year-old", retrievedVignette?.title)
        assertEquals("B", retrievedVignette?.correctOption)

        // Verify VignetteCaseDetailEntity persistence
        val retrievedDetail = db.vignetteCaseDetailDao().getById("persisted-vignette-1")
        assertNotNull("VignetteCaseDetailEntity must be persisted", retrievedDetail)
        assertEquals(VignetteCaseDetailStatus.DRAFT, retrievedDetail?.status)
        assertTrue(
            "Detail source_file must preserve model and provenance label",
            retrievedDetail?.sourceFile?.contains("gemini-2.5-flash") == true
        )

        // Verify VignetteCitationAuditEntity persistence
        val retrievedAudit = db.vignetteCitationAuditDao().getById("persisted-vignette-1")
        assertNotNull("VignetteCitationAuditEntity must be persisted", retrievedAudit)
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, retrievedAudit?.citationStatus)
        val flaggedList = CaseDetailJsonCodec.parseStringList(retrievedAudit?.flaggedCitationsJson ?: "[]")
        assertTrue("Flagged citations must contain warning entry", flaggedList.any { it.contains("dose_check") })
        assertTrue("Flagged citations must contain model info", flaggedList.any { it.contains("model:gemini-2.5-flash") })
    }

    @Test
    fun groupE_persistence_retrievalReopensWithoutDataLoss() = runBlocking {
        val v = syntheticVignette(id = "persisted-vignette-reopen")
        val prov = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-2.5-flash",
            fallbackModelName = "gemini-2.0-flash",
            usedFallbackModel = false,
            searchToolAttached = false,
            searchInvoked = false,
            groundingMetadataReturned = false,
            externalSources = emptyList(),
            librarySources = emptyList()
        )
        repository.saveAiGeneratedVignette(vignette = v, provenance = prov)

        val retrieved = db.vignetteDao().getById("persisted-vignette-reopen")
        assertNotNull(retrieved)
        assertEquals(v.clinicalVignette, retrieved?.clinicalVignette)
        assertEquals(v.optionA, retrieved?.optionA)
        assertEquals(v.optionB, retrieved?.optionB)
        assertEquals(v.optionC, retrieved?.optionC)
        assertEquals(v.optionD, retrieved?.optionD)
        assertEquals(v.optionE, retrieved?.optionE)
        assertEquals(v.phase2DeductiveChain, retrieved?.phase2DeductiveChain)
        assertEquals(v.phase3DistractorAudit, retrieved?.phase3DistractorAudit)
        assertEquals(v.phase5SynapseLink, retrieved?.phase5SynapseLink)
    }

    @Test
    fun groupE_attemptIntegrity_recordingUserAttemptDoesNotMutateQuestionData() = runBlocking {
        val v = syntheticVignette(id = "attempt-test-vignette")
        val prov = EvidenceProvenanceResolver.resolve(
            primaryModelName = "test-model",
            fallbackModelName = "test-model",
            usedFallbackModel = false,
            searchToolAttached = false,
            searchInvoked = false,
            groundingMetadataReturned = false,
            externalSources = emptyList(),
            librarySources = emptyList()
        )
        repository.saveAiGeneratedVignette(vignette = v, provenance = prov)

        // Record a user attempt
        repository.recordAttempt(
            vignetteId = "attempt-test-vignette",
            subjectTrackId = "internal_medicine",
            selectedOption = "B",
            isCorrect = true,
            timeSpentSeconds = 42
        )

        // Check attempt was recorded in vignette_attempts table
        val attempts = db.vignetteAttemptDao().observeAllAttempts().first()
        val userAttempt = attempts.firstOrNull { it.vignetteId == "attempt-test-vignette" }
        assertNotNull("User attempt must be logged", userAttempt)
        assertEquals("B", userAttempt?.selectedOption)
        assertTrue(userAttempt?.isCorrect == true)
        assertEquals(42, userAttempt?.timeSpentSeconds)

        // Verify underlying VignetteEntity and CaseDetail were NOT mutated or overwritten
        val pristineVignette = db.vignetteDao().getById("attempt-test-vignette")
        assertNotNull(pristineVignette)
        assertEquals("Acute STEMI in 62-year-old", pristineVignette?.title)
        assertEquals("B", pristineVignette?.correctOption)
        assertEquals(v.clinicalVignette, pristineVignette?.clinicalVignette)
    }
}
