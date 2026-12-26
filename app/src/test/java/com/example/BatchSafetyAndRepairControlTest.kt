package com.example

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.BatchGeneratedItemResult
import com.example.data.ai.ClinicalCorrectnessReport
import com.example.data.ai.ClinicalValidationStatus
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.MedAiService
import com.example.data.local.AskQuotaStore
import com.example.data.local.BatchGeneratorCoordinator
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditEntity
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.local.VignetteEntity
import com.example.data.local.VignetteLeafEntity
import com.example.data.local.VignetteLeafSource
import com.example.data.model.BatchGenerationState
import com.example.data.model.ExamTrack
import com.example.data.model.SubjectTrack
import com.example.data.model.TopicLeaf
import kotlinx.coroutines.test.runTest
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
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BatchSafetyAndRepairControlTest {

    private lateinit var context: Context
    private lateinit var db: MedMasteryDatabase
    private lateinit var repository: MedRepository
    private lateinit var quotaStore: AskQuotaStore

    @Before
    fun setUp() {
        ShadowLog.clear()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("ask_quota_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MedRepository(db, context)
        quotaStore = AskQuotaStore(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun testLeaves(): List<TopicLeaf> = listOf(
        TopicLeaf("im-cardio-afib", "Atrial Fibrillation", "internal_medicine", listOf("ERMP_2027"), 2),
        TopicLeaf("im-renal-hyperkalemia", "Hyperkalemia", "internal_medicine", listOf("ERMP_2027"), 2)
    )

    private fun validBatchItemJson(
        id: String = "draft-1",
        title: String = "Valid Hyperkalemia Case",
        stem: String = "A 58-year-old man with chronic kidney disease presents with weakness for 2 days. Heart rate is 48 beats/min, BP is 110/70 mmHg, and serum potassium is 6.9 mmol/L. ECG shows peaked T waves. What is the next best step?"
    ): String = """
        {
          "id": "$id",
          "title": "$title",
          "subject": "internal_medicine",
          "exam_tracks": "ERMP_2027",
          "confidence_tag": "CHECK",
          "stem": "$stem",
          "options": [
            {"label": "A", "text": "IV calcium gluconate", "correct": true},
            {"label": "B", "text": "Oral sodium polystyrene sulfonate alone", "correct": false},
            {"label": "C", "text": "Repeat serum potassium tomorrow", "correct": false},
            {"label": "D", "text": "IV normal saline bolus only", "correct": false},
            {"label": "E", "text": "Oral furosemide alone", "correct": false}
          ],
          "probe": "Which intervention immediately stabilizes cardiac membranes?",
          "deductive_chain": [
            "Serum potassium is 6.9 mmol/L with peaked T waves.",
            "Immediate membrane stabilization precedes potassium shifting.",
            "IV calcium gluconate antagonizes cardiotoxicity within minutes."
          ],
          "option_analysis": [
            {"option_letter": "A", "verdict": "CORRECT", "reason": "Stabilizes myocardial membrane.", "scenario_where_correct": "Current case."},
            {"option_letter": "B", "verdict": "DISTRACTOR", "reason": "Too slow acutely.", "scenario_where_correct": "Mild chronic hyperkalemia."},
            {"option_letter": "C", "verdict": "DISTRACTOR", "reason": "Unsafe with ECG changes.", "scenario_where_correct": "Pseudohyperkalemia."},
            {"option_letter": "D", "verdict": "DISTRACTOR", "reason": "Does not stabilize myocardium.", "scenario_where_correct": "Hypovolemia without hyperkalemia."},
            {"option_letter": "E", "verdict": "DISTRACTOR", "reason": "Too slow in CKD.", "scenario_where_correct": "Volume overload."}
          ],
          "three_way": {
            "initial_step": "IV calcium gluconate",
            "next_best_step": "IV regular insulin with dextrose",
            "confirmatory_test": "Repeat ECG and potassium"
          },
          "guideline_matrix": [
            {"issue": "Hyperkalemia with ECG changes", "ethiopian_stg_2021": "not verified", "international": "IV calcium first-line", "year": "not verified", "tag": "CHECK"}
          ],
          "dose_monitoring": {
            "agent": "Calcium gluconate", "dose": "not verified [CHECK]", "route": "IV", "duration": "Slow infusion", "monitoring": "Telemetry", "contraindication": "Digoxin toxicity", "tag": "CHECK"
          },
          "transfer_question": "What if ECG is normal?",
          "pearl": "Stabilize myocardium before shifting potassium."
        }
    """.trimIndent()

    private fun passedCorrectnessReport(): ClinicalCorrectnessReport = ClinicalCorrectnessReport(
        status = ClinicalValidationStatus.CLINICAL_RULE_CHECK_PASSED,
        summaryChips = listOf("Passed"),
        findings = emptyList(),
        clinicianReviewRequired = true,
        pathway = "batch_generation"
    )

    @Test
    fun correctnessCheckThrowing_logsError_marksFailed_andItemIsNotSaved() = runTest {
        val service = MedAiService()
        val baseProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true
        )
        val boom = RuntimeException("simulated correctness failure")
        val failedReport = service.evaluateBatchCorrectness(
            rawJson = validBatchItemJson(title = "Throwing Check Case"),
            provenance = baseProv,
            validator = { _, _, _, _, _, _, _, _, _, _ -> throw boom }
        )

        val logs = ShadowLog.getLogsForTag("MedAiService")
        assertTrue(
            "Expected Log.e with 'correctness check failed' and exception",
            logs.any {
                it.type == Log.ERROR &&
                    it.msg.contains("correctness check failed", ignoreCase = true) &&
                    it.throwable === boom
            }
        )
        assertEquals(ClinicalValidationStatus.CLINICAL_RULE_CHECK_FAILED, failedReport.status)
        assertTrue(failedReport.hasCriticalFindings)
        assertTrue(failedReport.summaryChips.contains("correctness check failed"))
        assertTrue(failedReport.findings.any { it.code == "CORRECTNESS_CHECK_FAILED" })

        val failedItem = BatchGeneratedItemResult(
            rawJson = validBatchItemJson(title = "Throwing Check Case"),
            usedFallbackModel = false,
            provenance = baseProv.copy(clinicalValidationReport = failedReport)
        )
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repository::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repository::getVignetteSummariesForLeaf,
            saveBatchVignette = repository::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> "" },
            generateItemWithProvenance = { _, _ -> failedItem },
            saveBatchVignetteWithMetadata = repository::saveBatchVignetteWithMetadata
        )

        val state = coordinator.runBatch(testLeaves().take(1), "internal_medicine", 2)
        assertTrue(state is BatchGenerationState.Done)
        val summary = (state as BatchGenerationState.Done).summary
        assertEquals(0, summary.savedCount)
        assertEquals(2, summary.rejectedCount)
        assertTrue(summary.rejectedItems.all { it.reason.contains("correctness check failed", ignoreCase = true) })
        assertTrue(db.vignetteDao().getAllOnce().isEmpty())
    }

    @Test
    fun nullCorrectnessResult_isNotSaved() = runTest {
        val baseProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true
        )
        assertEquals(null, baseProv.clinicalValidationReport)

        val nullReportItem = BatchGeneratedItemResult(
            rawJson = validBatchItemJson(title = "Null Correctness Case"),
            usedFallbackModel = false,
            provenance = baseProv
        )
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repository::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repository::getVignetteSummariesForLeaf,
            saveBatchVignette = repository::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> "" },
            generateItemWithProvenance = { _, _ -> nullReportItem },
            saveBatchVignetteWithMetadata = repository::saveBatchVignetteWithMetadata
        )

        val state = coordinator.runBatch(testLeaves().take(1), "internal_medicine", 2)
        assertTrue(state is BatchGenerationState.Done)
        val summary = (state as BatchGenerationState.Done).summary
        assertEquals(0, summary.savedCount)
        assertEquals(2, summary.rejectedCount)
        assertTrue(summary.rejectedItems.all { it.reason.contains("null result", ignoreCase = true) })
        assertTrue(db.vignetteDao().getAllOnce().isEmpty())
    }

    @Test
    fun fallbackGeneratedItem_isNotSaved_andCountedAsFallbackHeldWithTitle() = runTest {
        val fallbackProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = true,
            searchToolAttached = true,
            searchInvoked = false
        )
        val primaryProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("WHO — https://www.who.int"),
            clinicalValidationReport = passedCorrectnessReport()
        )
        var callIdx = 0
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repository::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repository::getVignetteSummariesForLeaf,
            saveBatchVignette = repository::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> "" },
            generateItemWithProvenance = { _, _ ->
                if (callIdx++ == 0) {
                    BatchGeneratedItemResult(
                        rawJson = validBatchItemJson(title = "Held Fallback Case Alpha"),
                        usedFallbackModel = true,
                        provenance = fallbackProv
                    )
                } else {
                    BatchGeneratedItemResult(
                        rawJson = validBatchItemJson(
                            id = "draft-2",
                            title = "Primary Grounded AFib Case",
                            stem = "A 71-year-old woman presents with palpitations for 6 hours. Heart rate is 144 beats/min irregularly irregular, BP is 126/82 mmHg, and respiratory rate is 18 breaths/min. What is the next best step?"
                        ),
                        usedFallbackModel = false,
                        groundingSources = listOf("WHO — https://www.who.int"),
                        provenance = primaryProv
                    )
                }
            },
            saveBatchVignetteWithMetadata = repository::saveBatchVignetteWithMetadata
        )

        val state = coordinator.runBatch(testLeaves(), "internal_medicine", 2)
        assertTrue(state is BatchGenerationState.Done)
        val summary = (state as BatchGenerationState.Done).summary
        // Fallback items are saved as drafts, not held back.
        assertEquals(2, summary.savedCount)
        assertEquals(1, summary.fallbackCount)
        assertEquals(1, summary.groundedItemCount)
        assertEquals(0, summary.rejectedCount)
        assertTrue(summary.provenanceSummary.none { it.contains("fallback held", ignoreCase = true) })
        assertTrue(summary.provenanceSummary.any { it == "Fallback Model – Verification Required: 1" })
        assertNotNull(summary.stoppedReason)
        assertTrue(summary.stoppedReason!!.contains("fallback drafts (1): Held Fallback Case Alpha"))
        assertFalse(summary.stoppedReason.contains("fallback held", ignoreCase = true))
        assertTrue(summary.validationWarnings.contains("Fallback model draft: verify before use."))

        val saved = db.vignetteDao().getAllOnce()
        assertEquals(2, saved.size)
        val savedFallback = saved.first { it.title == "Held Fallback Case Alpha" }
        assertEquals("CHECK", savedFallback.confidenceTag)
        assertTrue(savedFallback.isAiGenerated)
        val savedFallbackDetail = db.vignetteCaseDetailDao().getById(savedFallback.id)!!
        assertEquals(VignetteCaseDetailStatus.DRAFT, savedFallbackDetail.status)
        assertEquals("", savedFallbackDetail.verifiedBy)
        assertEquals(0L, savedFallbackDetail.verifiedOn)
        val savedFallbackAudit = db.vignetteCitationAuditDao().getById(savedFallback.id)!!
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, savedFallbackAudit.citationStatus)
        assertTrue(saved.any { it.title == "Primary Grounded AFib Case" })
    }

    @Test
    fun thirdOrderRepairFailure_logsException_keepsOriginalItem_andAddsReviewWarning() = runTest {
        val service = MedAiService()
        val originalWithBuzzwordDefect = """
            {
              "title": "Original Buzzword Draft",
              "clinicalVignette": "A 52-year-old woman has classic chest pain for 2 hours with BP 100/60 mmHg and troponin 1.2 ng/mL. What is the next best step?",
              "optionA": "Aspirin and urgent ECG",
              "optionB": "Reassure and discharge",
              "optionC": "Oral antacid only",
              "optionD": "Repeat troponin next week",
              "optionE": "Schedule elective stress test in 6 months",
              "correctOption": "A",
              "phase1ProbeHint": "Consider acute coronary syndrome.",
              "phase2DeductiveChain": "Elevated troponin with chest pain requires urgent ACS evaluation.",
              "auditA": "Appropriate initial step.",
              "auditB": "Unsafe.",
              "auditC": "Misses ACS.",
              "auditD": "Unsafe delay.",
              "auditE": "Contraindicated in acute MI.",
              "revisionRow1": "ACS||Urgent ECG and aspirin||Verify dose [CHECK]",
              "revisionRow2": "Risk||Serial troponin||Verify cutoff [CHECK]",
              "ethiopianVsInternational": "Compare local and international ACS protocol [CHECK]",
              "phase5SynapseLink": "Time is myocardium.",
              "similarConceptFollowup": "What if ST elevation is present?"
            }
        """.trimIndent()
        val repairBoom = IllegalStateException("repair service unavailable")

        val result = service.executeThirdOrderVignetteWithOutcome(
            topicPrompt = "Acute coronary syndrome",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            useHighThinking = false,
            primaryCall = { originalWithBuzzwordDefect },
            fallbackCall = { originalWithBuzzwordDefect },
            repairCall = { _, _ -> throw repairBoom }
        )

        val logs = ShadowLog.getLogsForTag("MedAiService")
        assertTrue(
            "Expected Log.e with repair failure exception",
            logs.any {
                it.type == Log.ERROR &&
                    it.msg.contains("repair failed", ignoreCase = true) &&
                    it.throwable === repairBoom
            }
        )
        assertEquals("Original Buzzword Draft", result.vignette.title)
        assertEquals("CHECK", result.vignette.confidenceTag)
        assertFalse(result.validationReport.isVerified)
        assertTrue(
            "Expected review-required warning in validationReport.warnings",
            result.validationReport.warnings.any {
                it.contains("Review required: automated repair failed", ignoreCase = true)
            }
        )
        assertTrue(
            "Expected review-required note on vignette entity",
            result.vignette.ethiopianVsInternational.contains("Review required: automated repair failed", ignoreCase = true)
        )
    }

    @Test
    fun existingSavedItems_remainUnchanged_whenFallbackAndFailedChecksAreHeld() = runTest {
        val existingVignette = VignetteEntity(
            id = "im-cardio-afib-0001",
            subjectTrackId = "internal_medicine",
            examTracksCsv = "ERMP_2027",
            confidenceTag = "HIGH",
            title = "Pre-existing Saved Question",
            clinicalVignette = "Existing stem preserved verbatim.",
            optionA = "Opt A",
            optionB = "Opt B",
            optionC = "Opt C",
            optionD = "Opt D",
            optionE = "Opt E",
            correctOption = "A",
            phase1ProbeHint = "Hint",
            phase2DeductiveChain = "Chain",
            phase3DistractorAudit = "Audit",
            phase4RevisionRows = "Rows",
            ethiopianVsInternational = "Existing comparison",
            phase5SynapseLink = "Pearl",
            similarConceptFollowup = "Followup",
            isAiGenerated = true,
            createdAt = 1_600_000_000_000L
        )
        val existingLeaf = VignetteLeafEntity(
            vignetteId = existingVignette.id,
            leafId = "im-cardio-afib",
            difficultyTier = "L2",
            trapClass = "premature_closure",
            acuity = "urgent",
            examFamilies = "ERMP_2027",
            source = VignetteLeafSource.BATCH,
            createdAt = 1_600_000_000_000L
        )
        val existingDetail = VignetteCaseDetailEntity(
            vignetteId = existingVignette.id,
            status = VignetteCaseDetailStatus.CLINICIAN_VERIFIED,
            sourceFile = "original_source",
            sourceItemNo = 1,
            probe = "Hint",
            deductiveChainJson = "[]",
            optionAnalysisJson = "[]",
            threeWayJson = "{}",
            guidelineMatrixJson = "[]",
            doseMonitoringJson = "{}",
            transferQuestion = "Followup",
            pearl = "Pearl",
            verifiedBy = "Dr. Existing",
            verifiedOn = 1_600_000_000_000L
        )
        val existingAudit = VignetteCitationAuditEntity(
            vignetteId = existingVignette.id,
            citationStatus = VignetteCitationAuditStatus.VERIFIED,
            flaggedCitationsJson = "[]",
            summary = "Existing audit",
            auditedAt = 1_600_000_000_000L
        )
        repository.saveBatchVignetteWithMetadata(existingVignette, existingLeaf, existingDetail, existingAudit)

        val fallbackProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = true,
            searchToolAttached = true,
            searchInvoked = false
        )
        val nullCheckProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            fallbackModelName = "gemini-3.5-flash-lite",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true
        )
        var callIdx = 0
        val coordinator = BatchGeneratorCoordinator(
            quotaStore = quotaStore,
            getAllLeafRows = repository::getAllVignetteLeavesOnce,
            getSummariesForLeaf = repository::getVignetteSummariesForLeaf,
            saveBatchVignette = repository::saveBatchVignette,
            onCloudSave = {},
            generateItemJson = { _, _ -> "" },
            generateItemWithProvenance = { _, _ ->
                if (callIdx++ == 0) {
                    BatchGeneratedItemResult(
                        rawJson = validBatchItemJson(title = "Fallback Held Existing Test"),
                        usedFallbackModel = true,
                        provenance = fallbackProv
                    )
                } else {
                    BatchGeneratedItemResult(
                        rawJson = validBatchItemJson(title = "Null Check Existing Test"),
                        usedFallbackModel = false,
                        provenance = nullCheckProv
                    )
                }
            },
            saveBatchVignetteWithMetadata = repository::saveBatchVignetteWithMetadata
        )

        val state = coordinator.runBatch(testLeaves(), "internal_medicine", 2)
        assertTrue(state is BatchGenerationState.Done)
        val summary = (state as BatchGenerationState.Done).summary
        // Fallback items are saved as drafts, not held back.
        assertEquals(1, summary.savedCount)
        assertEquals(1, summary.fallbackCount)
        assertEquals(1, summary.rejectedCount)
        assertTrue(summary.rejectedItems.single().reason.contains("null result", ignoreCase = true))

        assertEquals(existingVignette, db.vignetteDao().getById(existingVignette.id))
        assertEquals(existingLeaf, db.vignetteLeafDao().getAllOnce().first { it.vignetteId == existingVignette.id })
        assertEquals(existingDetail, db.vignetteCaseDetailDao().getById(existingVignette.id))
        assertEquals(existingAudit, db.vignetteCitationAuditDao().getById(existingVignette.id))
        val newDraft = db.vignetteDao().getAllOnce().first { it.id != existingVignette.id }
        assertEquals("CHECK", newDraft.confidenceTag)
        assertEquals(VignetteCaseDetailStatus.DRAFT, db.vignetteCaseDetailDao().getById(newDraft.id)?.status)
    }
}
