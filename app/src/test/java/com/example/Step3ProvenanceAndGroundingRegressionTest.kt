package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.AiEvidenceProvenance
import com.example.data.ai.BatchGeneratedItemResult
import com.example.data.ai.ClinicalValidationPipeline
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.ai.GroundedReply
import com.example.data.ai.MedAiService
import com.example.data.ai.StreamAttemptPayload
import com.example.data.local.AskQuotaStore
import com.example.data.local.BatchGeneratorCoordinator
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.RetrievalSourceChoice
import com.example.data.local.SourceChunkEntity
import com.example.data.local.SourceDocumentEntity
import com.example.data.local.SourceLibraryRetriever
import com.example.data.local.TutorCaseCodec
import com.example.data.local.TutorCaseEntity
import com.example.data.local.TutorCaseMode
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditEntity
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.local.VignetteEntity
import com.example.data.local.VignetteLeafEntity
import com.example.data.local.VignetteLeafSource
import com.example.data.model.AmbiguityStatus
import com.example.data.model.BatchGenerationState
import com.example.data.model.BatchRunSummary
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.ClinicalCertainty
import com.example.data.model.ExamTrack
import com.example.data.model.QuestionIntent
import com.example.data.model.ReasoningLevel
import com.example.data.model.SocraticDistractorDetail
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.data.model.TopicLeaf
import com.example.data.model.formatTutorSourceLabel
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator
import com.example.ui.components.BatchGeneratorCard
import com.example.ui.components.CaseAnalysisPanel
import com.example.ui.components.SocraticDrillPanel
import com.example.ui.components.VignetteGovernanceBanner
import com.example.ui.screens.parseTutorGroundingSources
import com.example.ui.screens.resolveTutorMessageGroundingDisplay
import com.example.ui.theme.MedMasteryTheme
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step3ProvenanceAndGroundingRegressionTest {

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

    private fun createInMemoryDb(): MedMasteryDatabase {
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    private fun buildTimeoutException(message: String): RequestTimeoutException {
        val ctor = RequestTimeoutException::class.java.declaredConstructors
            .filter { c -> c.parameterTypes.none { it.name.endsWith("DefaultConstructorMarker") } }
            .maxBy { it.parameterCount }
        ctor.isAccessible = true
        val args = arrayOfNulls<Any?>(ctor.parameterCount)
        ctor.parameterTypes.forEachIndexed { idx, pType ->
            args[idx] = when (pType) {
                String::class.java -> message
                List::class.java -> emptyList<Any>()
                else -> null
            }
        }
        return ctor.newInstance(*args) as RequestTimeoutException
    }

    private fun buildServerException(message: String): ServerException {
        val ctor = ServerException::class.java.declaredConstructors
            .filter { c -> c.parameterTypes.none { it.name.endsWith("DefaultConstructorMarker") } }
            .firstOrNull { it.parameterCount == 2 }
            ?: ServerException::class.java.declaredConstructors.first()
        ctor.isAccessible = true
        return if (ctor.parameterCount == 2) {
            ctor.newInstance(message, null) as ServerException
        } else {
            ctor.newInstance(message) as ServerException
        }
    }

    private fun validBatchItemJson(
        id: String,
        title: String,
        stem: String = "A 56-year-old woman with type 2 diabetes presents with 3 hours of crushing substernal chest pain. BP is 98/64 mmHg, HR is 108 bpm, and troponin I is 4.2 ng/mL [CHECK]. ECG reveals 3 mm ST elevation in V2-V4. What is the next best step?"
    ): String = """
        {
          "id": "$id",
          "title": "$title",
          "subject": "internal_medicine",
          "exam_tracks": "ERMP_2027,USMLE_3",
          "confidence_tag": "CHECK",
          "stem": "$stem",
          "options": [
            {"label": "A", "text": "Immediate reperfusion activation and chewed aspirin 300 mg [CHECK]", "correct": true},
            {"label": "B", "text": "Outpatient stress ECG in 1 week", "correct": false},
            {"label": "C", "text": "Oral PPI therapy and discharge", "correct": false},
            {"label": "D", "text": "Wait 12 hours for repeat troponin before acting", "correct": false},
            {"label": "E", "text": "Routine chest physiotherapy", "correct": false}
          ],
          "probe": "What immediate intervention restores coronary perfusion in anterior STEMI?",
          "deductive_chain": [
            "3 hours of substernal chest pain with ST elevations in V2-V4 indicates anterior STEMI.",
            "Time-sensitive reperfusion is mandatory to salvage myocardium.",
            "Give antiplatelet loading and activate immediate reperfusion."
          ],
          "option_analysis": [
            {"option_letter": "A", "verdict": "CORRECT", "reason": "Restores perfusion promptly.", "scenario_where_correct": "Current acute STEMI."},
            {"option_letter": "B", "verdict": "DISTRACTOR", "reason": "Unsafe delay in acute STEMI.", "scenario_where_correct": "Low-risk resolved exertional angina."},
            {"option_letter": "C", "verdict": "DISTRACTOR", "reason": "Treats GERD while missing STEMI.", "scenario_where_correct": "Confirmed uncomplicated dyspepsia."},
            {"option_letter": "D", "verdict": "DISTRACTOR", "reason": "Delay increases infarct size.", "scenario_where_correct": "Indeterminate NSTE-ACS serial rule-out without ST elevation."},
            {"option_letter": "E", "verdict": "DISTRACTOR", "reason": "No role in acute coronary occlusion.", "scenario_where_correct": "Mucus plugging in post-op atelectasis."}
          ],
          "three_way": {
            "initial_step": "ECG within 10 min [CHECK], dual antiplatelet therapy",
            "next_best_step": "Immediate primary PCI or fibrinolysis within guideline window [CHECK]",
            "confirmatory_test": "Serial ECG and coronary angiography"
          },
          "guideline_matrix": [
            {
              "issue": "STEMI reperfusion",
              "ethiopian_stg_2021": "not verified",
              "international": "Immediate reperfusion + dual antiplatelet therapy",
              "year": "not verified",
              "tag": "CHECK"
            }
          ],
          "dose_monitoring": {
            "agent": "Aspirin",
            "dose": "300 mg chewed [CHECK]",
            "route": "PO",
            "duration": "Loading then maintenance [CHECK]",
            "monitoring": "Bleeding and continuous telemetry",
            "contraindication": "Active major hemorrhage",
            "tag": "CHECK"
          },
          "transfer_question": "What if PCI is >120 minutes away and no bleeding contraindication exists?",
          "pearl": "Reperfusion delay in STEMI directly increases myocardial necrosis."
        }
    """.trimIndent()

    // TEST 1 — Chat fallback provenance
    @Test
    fun test1_chatFallbackProvenance_clearsPrimarySources_andNeverClaimsSearchGrounded() = runTest {
        val service = MedAiService()
        val reply = service.executeChatStreamWithFallbackOutcome(
            primaryModelName = "gemini-helium",
            searchToolAttached = true,
            primaryTimeoutMs = 5_000L,
            primaryCall = {
                throw buildServerException("503 Service Unavailable")
            },
            fallbackCall = {
                StreamAttemptPayload(
                    text = "Consider prompt blood cultures and empiric broad-spectrum therapy [CHECK].",
                    groundingSources = listOf("Stale Source — https://example.com/stale"),
                    groundingMetadataReturned = true
                )
            }
        )

        assertTrue(reply.usedFallbackModel)
        assertEquals("gemini-4-hydrogen", reply.activeModelName)
        assertTrue(reply.groundingSources.isEmpty())
        assertFalse(reply.groundingMetadataReturned)
        assertNotNull(reply.provenance)
        assertEquals(
            EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED,
            reply.provenance!!.provenanceStatus
        )
        assertFalse(reply.modeLabel.contains("Search Grounded", ignoreCase = true))
        assertFalse(reply.modeLabel.contains("Grounded:", ignoreCase = true))
        assertTrue(reply.modeLabel.contains("Fallback Model – Verification Required"))

        val display = resolveTutorMessageGroundingDisplay(
            modeLabel = reply.modeLabel,
            sources = parseTutorGroundingSources("Leaked — https://example.com/leak")
        )
        assertFalse(display.isGrounded)
        assertEquals("Fallback Model – Verification Required", display.provenanceLabel)
        assertEquals("Fallback Model – Verification Required", display.statusLabel)
    }

    // TEST 2 — Search attached but empty grounding metadata
    @Test
    fun test2_searchAttachedWithEmptyGroundingMetadata_labelsModelOnlyNotExternallyVerified() = runTest {
        val service = MedAiService()
        val reply = service.executeChatStreamWithFallbackOutcome(
            primaryModelName = "gemini-4-hydrogen",
            searchToolAttached = true,
            primaryTimeoutMs = 5_000L,
            primaryCall = {
                StreamAttemptPayload(
                    text = "Monitor serum potassium and renal function closely [CHECK].",
                    groundingSources = emptyList(),
                    groundingMetadataReturned = false
                )
            },
            fallbackCall = {
                error("Fallback must not run")
            }
        )

        assertFalse(reply.usedFallbackModel)
        assertFalse(reply.groundingMetadataReturned)
        assertTrue(reply.groundingSources.isEmpty())
        assertNotNull(reply.provenance)
        assertEquals(
            EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED,
            reply.provenance!!.provenanceStatus
        )
        assertFalse(reply.provenance.googleSearchGrounded)
        assertTrue(reply.modeLabel.contains("Model Only – Not Externally Verified"))
        assertFalse(reply.modeLabel.contains("Search Grounded", ignoreCase = true))
    }

    // TEST 3 — Source library retrieval fallback & offline handling
    @Test
    fun test3_sourceLibraryRetrieval_handlesFallbackAndOfflineHonestly() = runTest {
        val service = MedAiService()
        val fallbackReply = service.executeIndexedLibraryAnswerWithFallbackOutcome(
            useWebSearch = true,
            hasLibraryChunks = false,
            primaryTimeoutMs = 5_000L,
            primaryCall = { throw buildTimeoutException("Timed out") },
            fallbackCall = {
                StreamAttemptPayload(
                    text = "Not in library.\nVerify guideline thresholds before acting [CHECK].",
                    groundingSources = listOf("Should Be Discarded — https://example.com/discard"),
                    groundingMetadataReturned = true
                )
            }
        )
        assertTrue(fallbackReply.usedFallbackModel)
        assertTrue(fallbackReply.groundingSources.isEmpty())
        assertEquals(
            EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED,
            fallbackReply.provenance?.provenanceStatus
        )

        val emptyMetadataWebReply = service.executeIndexedLibraryAnswerWithFallbackOutcome(
            useWebSearch = true,
            hasLibraryChunks = false,
            primaryTimeoutMs = 5_000L,
            primaryCall = {
                StreamAttemptPayload(
                    text = "Not in library.\nCheck standard management.",
                    groundingSources = emptyList(),
                    groundingMetadataReturned = false
                )
            },
            fallbackCall = { error("Fallback must not run") }
        )
        assertEquals(
            EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED,
            emptyMetadataWebReply.provenance?.provenanceStatus
        )

        val db = createInMemoryDb()
        try {
            db.sourceDocumentDao().insert(
                SourceDocumentEntity(
                    id = "src_stg",
                    name = "Ethiopian_STG_2021.pdf",
                    mimeType = "application/pdf",
                    sizeBytes = 1024L,
                    storedPath = "/tmp/stg.pdf",
                    importedAt = 1000L
                )
            )
            db.sourceChunkDao().insertAll(
                listOf(
                    SourceChunkEntity(
                        sourceId = "src_stg",
                        pageNumber = 12,
                        chunkIndex = 0,
                        text = "Community acquired pneumonia amoxicillin dosing."
                    )
                )
            )
            val retriever = SourceLibraryRetriever.fromDatabase(db)

            val offlineAnswer = retriever.answerQuestion(
                question = "Rare metabolic storage disease enzyme assay",
                allowWebSearch = false
            ) { _, _, _ ->
                error("Model should not be called when no chunks match and web search is off")
            }
            assertNotNull(offlineAnswer)
            offlineAnswer!!
            assertEquals(RetrievalSourceChoice.LIBRARY_NO_WEB_SEARCH, offlineAnswer.sourceChoice)
            assertTrue(offlineAnswer.answerText.startsWith("Not in library."))
            assertEquals(
                EvidenceProvenanceStatus.EVIDENCE_RETRIEVAL_UNAVAILABLE,
                offlineAnswer.provenance?.provenanceStatus
            )
            assertEquals("Evidence Retrieval Unavailable", offlineAnswer.modeLabel)

            val matchedFallbackAnswer = retriever.answerQuestion(
                question = "Community acquired pneumonia amoxicillin",
                allowWebSearch = false
            ) { _, _, _ ->
                fallbackReply
            }
            assertNotNull(matchedFallbackAnswer)
            matchedFallbackAnswer!!
            assertTrue(matchedFallbackAnswer.usedFallbackModel)
            assertEquals(
                EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED,
                matchedFallbackAnswer.provenance?.provenanceStatus
            )
            assertTrue(matchedFallbackAnswer.modeLabel.contains("Fallback Model – Verification Required"))
        } finally {
            db.close()
        }
    }

    // TEST 4 — Batch generation grounding & fallback retention through Room persistence
    @Test
    fun test4_batchGeneration_retainsGroundingAndFallbackProvenanceInRoomAndSummary() = runTest {
        val service = MedAiService()
        val groundedResult = service.executeBatchItemWithFallbackOutcome(
            primaryTimeoutMs = 5_000L,
            primaryCall = {
                StreamAttemptPayload(
                    text = validBatchItemJson(id = "leaf-1-draft", title = "Anterior STEMI Reperfusion"),
                    groundingSources = listOf(
                        "ESC STEMI Guidelines — https://www.escardio.org/stemi",
                        "WHO Essential Medicines — https://www.who.int/eml"
                    ),
                    groundingMetadataReturned = true
                )
            },
            fallbackCall = { error("Fallback must not run on grounded item") }
        )
        assertEquals(
            EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED,
            groundedResult.provenance.provenanceStatus
        )
        assertEquals(2, groundedResult.groundingSources.size)

        val fallbackResult = service.executeBatchItemWithFallbackOutcome(
            primaryTimeoutMs = 5_000L,
            primaryCall = { throw buildTimeoutException("Timed out") },
            fallbackCall = {
                StreamAttemptPayload(
                    text = validBatchItemJson(
                        id = "leaf-2-draft",
                        title = "Acute Asthma Exacerbation Stabilization",
                        stem = "A 29-year-old woman with asthma presents with severe wheezing for 4 hours. RR is 32/min, SpO2 is 87% on room air, and peak flow is 38% predicted [CHECK]. What is the next best step?"
                    ),
                    groundingSources = listOf("Suppressed Fallback URL — https://example.com/suppressed"),
                    groundingMetadataReturned = true
                )
            }
        )
        assertTrue(fallbackResult.usedFallbackModel)
        assertTrue(fallbackResult.groundingSources.isEmpty())
        assertEquals(
            EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED,
            fallbackResult.provenance.provenanceStatus
        )

        val db = createInMemoryDb()
        try {
            val repository = MedRepository(db, context)
            val leaves = listOf(
                TopicLeaf("im-cardio-stemi", "STEMI", "internal_medicine", listOf("ERMP_2027"), 1),
                TopicLeaf("im-pulm-asthma", "Asthma", "internal_medicine", listOf("ERMP_2027"), 1)
            )
            var callIdx = 0
            val coordinator = BatchGeneratorCoordinator(
                quotaStore = quotaStore,
                getAllLeafRows = { repository.getAllVignetteLeavesOnce() },
                getSummariesForLeaf = { leafId -> repository.getVignetteSummariesForLeaf(leafId) },
                saveBatchVignette = { v, leaf -> repository.saveBatchVignette(v, leaf) },
                onCloudSave = {},
                generateItemJson = { _, _ -> "" },
                generateItemWithProvenance = { _, _ ->
                    if (callIdx++ == 0) groundedResult else fallbackResult
                },
                saveBatchVignetteWithMetadata = { v, leaf, detail, audit ->
                    repository.saveBatchVignetteWithMetadata(v, leaf, detail, audit)
                }
            )

            val state = coordinator.runBatch(leaves, "internal_medicine", 2)
            assertTrue(state is BatchGenerationState.Done)
            val summary = (state as BatchGenerationState.Done).summary
            // Under the acuity rule, im-cardio-stemi (emergent) cannot fill a routine or urgent slot in a 2-slot batch.
            // groundedResult has a null clinicalValidationReport from executeBatchItemWithFallbackOutcome, which is not saved.
            assertEquals(0, summary.savedCount)
            assertEquals(0, summary.groundedItemCount)
            assertEquals(0, summary.fallbackCount)
            assertEquals(1, summary.rejectedCount)
            assertTrue(
                summary.rejectedItems.any {
                    it.leafId == "im-pulm-asthma" && it.reason.contains("correctness check failed: null result")
                }
            )
            assertEquals(1, summary.unfilledSlots.size)
            assertEquals(2, summary.unfilledSlots[0].slotNumberInBatch)
            assertEquals("urgent", summary.unfilledSlots[0].acuity)
            val expectedUnfilledLine =
                "Unfilled slots: 1 (emergent: 0, routine or urgent: 1). Emergent slots need an emergency leaf in this track. Routine and urgent slots need a non-emergency leaf with remaining capacity."
            assertEquals(expectedUnfilledLine, summary.stoppedReason)
            assertTrue(summary.validationWarnings.contains(expectedUnfilledLine))
            // Fallback items are saved as drafts, not held back.
            assertTrue(summary.provenanceSummary.none { it.contains("fallback held", ignoreCase = true) })
            assertTrue(summary.stoppedReason?.contains("fallback held", ignoreCase = true) != true)

            val savedLeafRows = db.vignetteLeafDao().getAllOnce()
            assertEquals(0, savedLeafRows.size)
            assertTrue(db.vignetteDao().getAllOnce().isEmpty())
        } finally {
            db.close()
        }
    }

    // TEST 5 — 3rd- & 4th-order vignette fallback bypass fixed
    @Test
    fun test5_thirdAndFourthOrderVignetteFallbackBypassFixed_andPersistsDraftWithAudit() = runTest {
        val service = MedAiService()
        val cleanStructurallyValidVignetteJson = """
            {
              "title": "DKA Potassium Threshold Prior to Insulin",
              "clinicalVignette": "A 24-year-old man with type 1 diabetes presents with vomiting and Kussmaul respirations. Glucose is 520 mg/dL, venous pH is 7.08, bicarbonate is 8 mEq/L, and serum potassium is 2.9 mEq/L [CHECK]. What is the next best step before starting insulin?",
              "optionA": "Start IV insulin bolus immediately",
              "optionB": "Administer isotonic saline and IV potassium chloride before starting insulin [CHECK]",
              "optionC": "Give IV sodium bicarbonate 100 mEq",
              "optionD": "Discharge with subcutaneous glargine",
              "optionE": "Restrict fluids to prevent cerebral edema",
              "correctOption": "B",
              "phase1ProbeHint": "Check potassium before driving K+ intracellularly with insulin.",
              "phase2DeductiveChain": "Severe DKA with K+ 2.9 mEq/L risks fatal hypokalemia if insulin starts before K+ repletion.",
              "auditA": "Contraindicated while K+ < 3.3 mEq/L [CHECK].",
              "auditB": "Correct initial stabilization prior to insulin.",
              "auditC": "Reserved only for pH < 6.9 per many protocols [CHECK].",
              "auditD": "Unsafe in acute ketoacidosis.",
              "auditE": "Volume resuscitation is essential in DKA.",
              "revisionRow1": "K+ < 3.3 mEq/L||Hold insulin and replete K+||Hold insulin and replete K+ [CHECK]",
              "revisionRow2": "Initial fluid||Isotonic saline||Isotonic saline [CHECK]",
              "ethiopianVsInternational": "Ethiopian STG 2021 vs ADA DKA Consensus [CHECK]",
              "phase5SynapseLink": "Insulin shifts K+ intracellularly via Na+/K+-ATPase.",
              "similarConceptFollowup": "What if serum potassium is 4.2 mEq/L?"
            }
        """.trimIndent()

        val result = service.executeThirdOrderVignetteWithOutcome(
            topicPrompt = "DKA management",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            useHighThinking = true,
            primaryCall = { throw buildTimeoutException("High thinking timed out") },
            fallbackCall = { cleanStructurallyValidVignetteJson },
            repairCall = { _, _ -> cleanStructurallyValidVignetteJson }
        )

        assertTrue(result.usedFallbackModel)
        assertEquals(
            EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED,
            result.provenance.provenanceStatus
        )
        assertEquals("gemini-3.5-flash-lite", result.provenance.activeModelName)
        assertFalse(result.validationReport.isVerified)
        assertEquals(AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION, result.validationReport.ambiguityStatus)
        assertTrue(
            result.vignette.ethiopianVsInternational.contains(
                "[CLINICAL REVIEW REQUIRED (Fallback Model – Verification Required)"
            )
        )

        val db = createInMemoryDb()
        try {
            val repository = MedRepository(db, context)
            repository.saveAiGeneratedVignette(
                vignette = result.vignette,
                provenance = result.provenance,
                validationWarnings = result.validationReport.warnings + result.validationReport.defects,
                nowMillis = 55_000L
            )
            val savedDetail = db.vignetteCaseDetailDao().getById(result.vignette.id)!!
            val savedAudit = db.vignetteCitationAuditDao().getById(result.vignette.id)!!
            assertEquals(VignetteCaseDetailStatus.DRAFT, savedDetail.status)
            assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, savedAudit.citationStatus)
            assertTrue(savedAudit.flaggedCitationsJson.contains("Fallback Model – Verification Required"))
        } finally {
            db.close()
        }
    }

    // TEST 6 — Drill & Case Analysis repair preserves library context, topic, intent, and defects
    @Test
    fun test6_drillAndCaseRepairPrompts_preserveLibraryContextTopicIntentAndDefects() = runTest {
        val libraryBlock = """
            [Chunk ID: 42 | Source ID: src_stg | Source: Ethiopian_STG_2021.pdf | Page: 40 | Tier 1 — National/Ethiopian Guideline | Match: TOP_5]
            STEMI aspirin 300 mg chewed loading dose immediately [CHECK].
        """.trimIndent()

        var capturedDrillRepairPrompt = ""
        val defectiveDrillJson = """
            {
              "stem": "A 58-year-old man has classic crushing chest pain.",
              "questionLeadIn": "",
              "questionIntent": "INITIAL_MANAGEMENT",
              "reasoningLevel": "THIRD_ORDER",
              "clinicalCertainty": "WORKING_DIAGNOSIS",
              "ambiguityStatus": "VALID_SINGLE_BEST_ANSWER",
              "ambiguityReason": "",
              "parallelInterventionsNote": "",
              "optionA": "Aspirin 300 mg chewed [CHECK]",
              "optionB": "Discharge home",
              "optionC": "Oral PPI",
              "optionD": "Outpatient MRI",
              "optionE": "Wait 24 hours",
              "correctOption": "A",
              "diagnosisAndMechanism": "Acute STEMI.",
              "distractorA": "Current case",
              "distractorB": "Never",
              "distractorC": "Reflux",
              "distractorD": "Stable joint pain",
              "distractorE": "Non-urgent",
              "whyWrongA": "",
              "whyWrongB": "Missed MI",
              "whyWrongC": "Wrong diagnosis",
              "whyWrongD": "Not indicated",
              "whyWrongE": "Harmful delay",
              "whyTemptingA": "Direct therapy",
              "whyTemptingB": "Mild presentation",
              "whyTemptingC": "Epigastric pain",
              "whyTemptingD": "Imaging check",
              "whyTemptingE": "Observation",
              "threeWayDiscrimination": "Initial: ECG/aspirin",
              "doseAndMonitoring": "Aspirin 300 mg [CHECK]",
              "pearl": "Act early.",
              "guidelineSource": "Ethiopian STG 2021"
            }
        """.trimIndent()

        fun drillFromJson(raw: String, sources: List<String>, fallback: Boolean): SocraticDrillCase {
            val isRepaired = !raw.contains("classic crushing")
            return SocraticDrillCase(
                id = "drill_repair_1",
                topic = "Acute STEMI initial antiplatelet",
                subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                examTrack = ExamTrack.ERMP_2027,
                stem = if (isRepaired) {
                    "A 58-year-old man with hypertension presents with 2 hours of substernal chest pressure. ECG shows ST elevation in V2-V4. What is the immediate initial management?"
                } else {
                    "A 58-year-old man has classic crushing chest pain."
                },
                options = listOf(
                    SocraticDrillOption("A", "Chewed aspirin 300 mg and reperfusion [CHECK]"),
                    SocraticDrillOption("B", "Discharge home"),
                    SocraticDrillOption("C", "Oral PPI"),
                    SocraticDrillOption("D", "Outpatient MRI"),
                    SocraticDrillOption("E", "Wait 24 hours")
                ),
                correctOption = "A",
                diagnosisAndMechanism = "Anterior STEMI requiring immediate antiplatelet loading (Ethiopian_STG_2021.pdf, p. 40).",
                distractorEliminations = listOf("A", "B", "C", "D", "E").map {
                    SocraticDistractorNote(it, "Scenario for $it")
                },
                threeWayDiscrimination = "Initial: aspirin 300 mg. Next: reperfusion. Confirmatory: angiography.",
                doseAndMonitoring = "Aspirin 300 mg PO chewed [CHECK]; monitor bleeding.",
                pearl = "Chewed aspirin reduces mortality in acute STEMI.",
                guidelineSource = "Ethiopian_STG_2021.pdf p. 40",
                librarySourceCount = 1,
                libraryContextBlock = libraryBlock,
                groundingSources = sources,
                questionLeadIn = if (isRepaired) "What is the immediate initial management?" else "",
                questionIntent = QuestionIntent.INITIAL_MANAGEMENT,
                isGroundingFallback = fallback
            )
        }

        val repairedDrill = ClinicalValidationPipeline.executeDrillWithValidationAndRepair(
            initialRawJson = defectiveDrillJson,
            initialGroundingSources = emptyList(),
            usedFallback = false,
            parseJsonToCase = ::drillFromJson,
            repairCall = { prompt ->
                capturedDrillRepairPrompt = prompt
                """{"repaired":true}""" to emptyList()
            },
            originalTopic = "Acute STEMI initial antiplatelet",
            libraryContext = libraryBlock,
            originalIntent = QuestionIntent.INITIAL_MANAGEMENT,
            guidelineContext = "Tier 1: Ethiopian_STG_2021.pdf"
        )

        assertTrue(capturedDrillRepairPrompt.contains("Ethiopian_STG_2021.pdf"))
        assertTrue(capturedDrillRepairPrompt.contains("Page: 40"))
        assertTrue(capturedDrillRepairPrompt.contains("Chunk ID: 42"))
        assertTrue(capturedDrillRepairPrompt.contains("Acute STEMI initial antiplatelet"))
        assertTrue(capturedDrillRepairPrompt.contains("INITIAL_MANAGEMENT"))
        assertTrue(capturedDrillRepairPrompt.contains("classic"))
        assertEquals(1, repairedDrill.librarySourceCount)
        assertNotNull(repairedDrill.evidenceProvenance)
        assertEquals(
            EvidenceProvenanceStatus.LIBRARY_SOURCES_RETRIEVED,
            repairedDrill.evidenceProvenance!!.provenanceStatus
        )
        assertTrue(repairedDrill.evidenceProvenance.librarySources.contains("Ethiopian_STG_2021.pdf · p. 40"))

        var capturedCaseRepairPrompt = ""
        val repairedCase = ClinicalValidationPipeline.executeCaseAnalysisWithValidationAndRepair(
            caseText = "58M crushing chest pain, ST elevation V2-V4, BP 110/70, HR 96.",
            initialRawJson = """{"triageAndRedFlags":""}""",
            initialGroundingSources = emptyList(),
            usedFallback = false,
            parseJsonToReport = { raw, sources, fallback ->
                val isRepaired = raw.contains("repaired")
                CaseAnalysisReport(
                    triageAndRedFlags = if (isRepaired) "Immediate STEMI triage [HIGH]" else "",
                    history = if (isRepaired) "2h chest pressure" else "",
                    examinationWithVitals = if (isRepaired) "BP 110/70, HR 96" else "",
                    differential = if (isRepaired) "STEMI vs aortic dissection" else "",
                    investigationsInTiers = if (isRepaired) "ECG, troponin" else "",
                    severityClassification = if (isRepaired) "Killip I [CHECK]" else "",
                    managementPhasesWithTimeTargets = if (isRepaired) "Aspirin 300 mg [CHECK] (Ethiopian_STG_2021.pdf, p. 40)" else "",
                    documentationSummary = if (isRepaired) "58M STEMI" else "",
                    guidelineNotes = "Ethiopian_STG_2021.pdf p. 40",
                    librarySourceCount = 1,
                    libraryContextBlock = libraryBlock,
                    groundingSources = sources,
                    isGroundingFallback = fallback
                )
            },
            repairCall = { prompt ->
                capturedCaseRepairPrompt = prompt
                """{"repaired":true}""" to emptyList()
            },
            libraryContext = libraryBlock,
            guidelineContext = "Tier 1: Ethiopian_STG_2021.pdf"
        )

        assertTrue(capturedCaseRepairPrompt.contains("Ethiopian_STG_2021.pdf"))
        assertTrue(capturedCaseRepairPrompt.contains("Page: 40"))
        assertTrue(capturedCaseRepairPrompt.contains("Chunk ID: 42"))
        assertTrue(capturedCaseRepairPrompt.contains("58M crushing chest pain"))
        assertNotNull(repairedCase.evidenceProvenance)
        assertEquals(
            EvidenceProvenanceStatus.LIBRARY_SOURCES_RETRIEVED,
            repairedCase.evidenceProvenance!!.provenanceStatus
        )
        assertTrue(repairedCase.evidenceProvenance.librarySources.contains("Ethiopian_STG_2021.pdf · p. 40"))
    }

    // TEST 7 — False VERIFIED citation status fixed
    @Test
    fun test7_auditCitations_neverAutoVerifiesMissingNotVerifiedOrUnretrievedNames() {
        val emptyAudit = VignetteValidator.auditCitations("v_empty", emptyList(), nowMillis = 1000L)
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, emptyAudit.citationStatus)
        assertTrue(emptyAudit.flaggedCitationsJson.contains("missing_citation"))

        val notVerifiedAudit = VignetteValidator.auditCitations(
            "v_not_ver",
            listOf("year: not verified"),
            nowMillis = 1000L
        )
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, notVerifiedAudit.citationStatus)
        assertTrue(notVerifiedAudit.flaggedCitationsJson.contains("not verified"))

        val fictionalAudit = VignetteValidator.auditCitations(
            "v_fictional",
            listOf("references: Atlas of Fictional Medicine"),
            nowMillis = 1000L
        )
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, fictionalAudit.citationStatus)
        assertTrue(fictionalAudit.flaggedCitationsJson.contains("Atlas of Fictional Medicine"))

        val recognizedNamesWithoutBackupAudit = VignetteValidator.auditCitations(
            "v_stg_who",
            listOf("guideline: Ethiopian STG", "international: WHO Guidelines"),
            nowMillis = 1000L
        )
        assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, recognizedNamesWithoutBackupAudit.citationStatus)
        assertTrue(recognizedNamesWithoutBackupAudit.flaggedCitationsJson.contains("Ethiopian STG"))
        assertTrue(recognizedNamesWithoutBackupAudit.flaggedCitationsJson.contains("WHO Guidelines"))
    }

    // TEST 8 — Clinician sign-off preserved while citation audit remains honest
    @Test
    fun test8_clinicianSignOffSetsClinicianVerified_whileCitationAuditStaysUnverified() = runTest {
        val db = createInMemoryDb()
        try {
            val repository = MedRepository(db, context)
            val batchJson = "[${validBatchItemJson(id = "q_signoff_1", title = "STEMI Signoff Case")}]"
            val adapted = VignetteImportAdapter.adaptBatch(batchJson)
            val validated = VignetteValidator.validateBatch("batch.json", adapted, nowMillis = 2000L)
            val accepted = validated.accepted.first()

            repository.saveBatchVignetteWithMetadata(
                vignette = accepted.vignette,
                leafRow = VignetteLeafEntity(
                    vignetteId = accepted.vignette.id,
                    leafId = "im-cardio-stemi",
                    difficultyTier = "L3",
                    trapClass = "premature_closure",
                    acuity = "emergent",
                    examFamilies = "ERMP_2027",
                    source = VignetteLeafSource.BATCH,
                    createdAt = 2000L
                ),
                detail = accepted.detail,
                citationAudit = accepted.citationAudit
            )

            assertTrue(repository.markVignetteClinicianVerified("q_signoff_1", "Dr. Abebe", nowMillis = 3000L))
            val detailAfter = db.vignetteCaseDetailDao().getById("q_signoff_1")!!
            val auditAfter = db.vignetteCitationAuditDao().getById("q_signoff_1")!!

            assertEquals(VignetteCaseDetailStatus.CLINICIAN_VERIFIED, detailAfter.status)
            assertEquals("Dr. Abebe", detailAfter.verifiedBy)
            assertEquals(VignetteCitationAuditStatus.UNVERIFIED_CITATION, auditAfter.citationStatus)
        } finally {
            db.close()
        }
    }

    // TEST 9 — Backward compatibility with legacy Drill, Case, TutorCaseCodec, and Batch JSON
    @Test
    fun test9_backwardCompatibility_legacyDrillCaseCodecAndBatchJsonParseCleanly() {
        val legacyDrillJson = """
            {
              "mode": "DRILL",
              "subjectTrackId": "internal_medicine",
              "examTrackLabel": "USMLE Step 3, ERMP 2027",
              "diagnosisAndMechanism": "Acute coronary syndrome.",
              "distractorEliminations": [{"letter": "B", "whenCorrect": "Low-risk reflux"}],
              "threeWayDiscrimination": "Initial: ECG",
              "doseAndMonitoring": "Aspirin 300 mg [CHECK]",
              "pearl": "Obtain ECG in 10 minutes.",
              "guidelineSource": "Ethiopian STG 2021"
            }
        """.trimIndent()
        val parsedDetails = TutorCaseCodec.parseDrillDetails(legacyDrillJson)
        assertNotNull(parsedDetails)
        assertTrue(parsedDetails!!.groundingSources.isEmpty())
        assertEquals(null, parsedDetails.evidenceProvenance)

        val legacyCaseJson = """
            {
              "triageAndRedFlags": "Assess airway and vitals [HIGH].",
              "history": "Chest pain 2h",
              "examinationWithVitals": "BP 120/80",
              "differential": "ACS vs PE",
              "investigationsInTiers": "ECG, troponin",
              "severityClassification": "Moderate",
              "managementPhasesWithTimeTargets": "Aspirin [CHECK]",
              "documentationSummary": "Working ACS.",
              "guidelineNotes": "Ethiopian STG 2021"
            }
        """.trimIndent()
        val parsedReport = TutorCaseCodec.parseCaseAnalysisReport(legacyCaseJson)
        assertNotNull(parsedReport)
        assertEquals(
            EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED,
            parsedReport!!.resolvedProvenance().provenanceStatus
        )

        val legacyDrill = SocraticDrillCase(
            id = "legacy_d1",
            topic = "ACS",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3,
            stem = "A 55-year-old man has chest pain. What is the next step?",
            options = listOf("A", "B", "C", "D", "E").map { SocraticDrillOption(it, "Opt $it") },
            correctOption = "A",
            diagnosisAndMechanism = "ACS",
            distractorEliminations = emptyList(),
            threeWayDiscrimination = "Initial",
            doseAndMonitoring = "Aspirin [CHECK]",
            pearl = "ECG first."
        )
        assertEquals(
            EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED,
            legacyDrill.resolvedProvenance().provenanceStatus
        )

        val legacyEntity = TutorCaseEntity(
            id = "legacy_case_1",
            mode = TutorCaseMode.DRILL,
            topic = "ACS",
            stemOrCase = "A 55-year-old man with 2 hours of chest pressure, BP 110/70 mmHg, HR 96 bpm, troponin 1.2 ng/mL. What is the next step?",
            optionsJson = """[{"letter":"A","text":"Opt A"},{"letter":"B","text":"Opt B"},{"letter":"C","text":"Opt C"},{"letter":"D","text":"Opt D"},{"letter":"E","text":"Opt E"}]""",
            answerLetter = "A",
            fullResponseJson = legacyDrillJson,
            createdAt = 1000L
        )
        val batchJson = TutorCaseCodec.toAdapterBatchJson(legacyEntity)
        val adapted = VignetteImportAdapter.adaptBatch(batchJson)
        assertTrue(adapted.items.size == 1)
    }

    // TEST 10 — Provenance UI rendering & anti-spoiler lock
    @Test
    fun test10_provenanceUiRendering_showsHonestBadgesAndEnforcesAntiSpoilerLock() {
        val fallbackProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = true,
            searchToolAttached = true,
            searchInvoked = false,
            groundingMetadataReturned = false,
            externalSources = listOf("Should Stay Hidden — https://example.com/hidden")
        )
        val groundedProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("WHO Guidance — https://www.who.int/sepsis")
        )

        var drillState by mutableStateOf(
            SocraticDrillUiState.Presenting(
                drillCase = SocraticDrillCase(
                    id = "ui_d1",
                    topic = "Sepsis",
                    subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                    examTrack = ExamTrack.ERMP_2027,
                    stem = "A 60-year-old man has fever 39 C and BP 80/50 mmHg. What is the initial step?",
                    options = listOf("A", "B", "C", "D", "E").map { SocraticDrillOption(it, "Option $it") },
                    correctOption = "A",
                    diagnosisAndMechanism = "Septic shock.",
                    distractorEliminations = listOf("A", "B", "C", "D", "E").map { SocraticDistractorNote(it, "Note $it") },
                    threeWayDiscrimination = "Initial fluids and antibiotics.",
                    doseAndMonitoring = "30 mL/kg crystalloid [CHECK]",
                    pearl = "Treat shock immediately.",
                    guidelineSource = "Surviving Sepsis 2021",
                    groundingSources = listOf("Suppressed In Fallback — https://example.com/suppressed"),
                    isGroundingFallback = true,
                    evidenceProvenance = fallbackProv
                ),
                selectedOption = "A"
            )
        )
        var caseTestBlockActive by mutableStateOf(true)
        val groundedReport = CaseAnalysisReport(
            triageAndRedFlags = "Immediate sepsis care [HIGH].",
            history = "Fever 2 days.",
            examinationWithVitals = "BP 80/50, HR 120.",
            differential = "Urosepsis vs pneumonia.",
            investigationsInTiers = "Lactate, cultures.",
            severityClassification = "Septic shock.",
            managementPhasesWithTimeTargets = "IV antibiotics within 1 hour [CHECK].",
            documentationSummary = "60M septic shock.",
            guidelineNotes = "Surviving Sepsis 2021",
            groundingSources = listOf("WHO Guidance — https://www.who.int/sepsis"),
            isGroundingFallback = false,
            evidenceProvenance = groundedProv
        )
        val bannerDetail = VignetteCaseDetailEntity(
            vignetteId = "vig_ui_1",
            status = VignetteCaseDetailStatus.DRAFT,
            sourceFile = "batch_ai:im-sepsis | Fallback Model – Verification Required | model=gemini-3.5-flash-lite",
            sourceItemNo = 1,
            probe = "Probe",
            deductiveChainJson = "[]",
            optionAnalysisJson = "[]",
            threeWayJson = "{}",
            guidelineMatrixJson = "[]",
            doseMonitoringJson = "{}",
            transferQuestion = "Transfer",
            pearl = "Pearl"
        )
        val bannerAudit = VignetteCitationAuditEntity(
            vignetteId = "vig_ui_1",
            citationStatus = VignetteCitationAuditStatus.UNVERIFIED_CITATION,
            flaggedCitationsJson = CaseDetailJsonCodec.encodeStringList(
                listOf(
                    "provenance:Fallback Model – Verification Required",
                    "model:gemini-3.5-flash-lite"
                )
            ),
            summary = "Fallback model generated draft without live Google Search grounding.",
            auditedAt = 1000L
        )
        val batchState = BatchGenerationState.Done(
            BatchRunSummary(
                savedCount = 2,
                rejectedCount = 0,
                leavesCovered = 2,
                rejectedItems = emptyList(),
                fallbackCount = 1,
                groundedItemCount = 1,
                provenanceSummary = listOf(
                    "Google Search Grounded: 1",
                    "Fallback Model – Verification Required: 1"
                )
            )
        )

        var activeUiView by mutableStateOf(0)

        composeRule.setContent {
            MedMasteryTheme {
                when (activeUiView) {
                    0 -> SocraticDrillPanel(
                        drillState = drillState,
                        remainingToday = 9,
                        activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                        isTestBlockActive = false,
                        onStartOrNext = {},
                        onSelectOption = {}
                    )
                    1 -> CaseAnalysisPanel(
                        analysisState = CaseAnalysisUiState.Result(groundedReport),
                        remainingToday = 4,
                        activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                        isTestBlockActive = caseTestBlockActive,
                        onAnalyzeCase = {}
                    )
                    2 -> BatchGeneratorCard(
                        topicLeaves = listOf(TopicLeaf("im-sepsis", "Sepsis", "internal_medicine", listOf("ERMP_2027"), 2)),
                        vignetteLeaves = emptyList(),
                        batchState = batchState,
                        remainingToday = 2,
                        onStartBatch = { _, _ -> },
                        onCancelBatch = {},
                        onDismissSummary = {}
                    )
                    else -> VignetteGovernanceBanner(
                        vignetteId = "vig_ui_1",
                        detail = bannerDetail,
                        citationAudit = bannerAudit,
                        onMarkVerifiedClick = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutor_drill_list").performScrollToNode(hasTestTag("tutor_drill_explanation_card"))
        composeRule.onNodeWithTag("tutor_drill_provenance_badge", useUnmergedTree = true)
            .assertExists()
            .onChild()
            .assertTextEquals("Fallback Model – Verification Required")
        composeRule.onNodeWithTag("tutor_drill_source_label", useUnmergedTree = true)
            .assertTextEquals("Fallback Model – Verification Required")
        composeRule.onAllNodesWithTag("tutor_drill_grounding_sources").assertCountEquals(0)

        activeUiView = 1
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_result_card"))
        composeRule.onNodeWithTag("tutor_case_provenance_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag("tutor_case_grounding_sources").assertCountEquals(0)
        composeRule.onAllNodesWithTag("tutor_case_guideline_notes").assertCountEquals(0)

        caseTestBlockActive = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_copy_doc_button"))
        composeRule.onNodeWithTag("tutor_case_grounding_sources", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tutor_case_guideline_notes", useUnmergedTree = true).assertExists()

        activeUiView = 2
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("batch_provenance_summary", useUnmergedTree = true).assertExists()

        activeUiView = 3
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vignette_provenance_badge_vig_ui_1", useUnmergedTree = true)
            .assertExists()
            .onChild()
            .assertTextEquals("Fallback Model – Verification Required")
    }

    @Test
    fun test11_heliumTimeout_recordsTimeoutReasonInOutcomeProvenanceAndModeLabel() = runTest {
        val service = MedAiService()
        val outcome = service.runDrillOrCaseWithGroundingOutcome(
            primaryCall = {
                delay(30_000L)
                "never"
            },
            fallbackCall = { "fallback-ok" },
            primaryTimeoutMs = 25_000L
        )
        assertTrue(outcome.usedFallbackModel)
        assertEquals("timeout after 25000ms", outcome.primaryFailureReason)

        val reply = service.executeChatStreamWithFallbackOutcome(
            primaryModelName = "gemini-helium",
            fallbackModelName = "gemini-4-hydrogen",
            searchToolAttached = true,
            primaryTimeoutMs = 25_000L,
            primaryCall = {
                delay(30_000L)
                StreamAttemptPayload("never", emptyList(), false)
            },
            fallbackCall = {
                StreamAttemptPayload("Fallback reply", emptyList(), false)
            }
        )
        assertEquals("timeout after 25000ms", reply.provenance?.primaryFailureReason)
        assertEquals(
            "Fallback Model – Verification Required (Gemini Hydrogen) · Helium: timeout after 25000ms",
            reply.modeLabel
        )
        val roundTripped = AiEvidenceProvenance.fromJsonString(reply.provenance!!.toJsonString())
        assertEquals("timeout after 25000ms", roundTripped?.primaryFailureReason)
    }

    @Test
    fun test12_serverException429_recordsClassAndMessageReasonInOutcomeAndModeLabel() = runTest {
        val service = MedAiService()
        val rawMessage = "429 RESOURCE_EXHAUSTED: rate limit exceeded for model gemini-helium"
        val reply = service.executeChatStreamWithFallbackOutcome(
            primaryModelName = "gemini-helium",
            fallbackModelName = "gemini-4-hydrogen",
            searchToolAttached = true,
            primaryTimeoutMs = 25_000L,
            primaryCall = { throw buildServerException(rawMessage) },
            fallbackCall = { StreamAttemptPayload("Fallback reply", emptyList(), false) }
        )
        assertTrue(reply.usedFallbackModel)
        val reason = reply.provenance?.primaryFailureReason
        assertNotNull(reason)
        assertTrue(reason!!.contains("ServerException"))
        assertTrue(reason.contains("429"))
        assertEquals(
            "Fallback Model – Verification Required (Gemini Hydrogen) · Helium: $reason",
            reply.modeLabel
        )
    }

    @Test
    fun test13_nonTransientError_stillRethrowsUnchanged() = runTest {
        val service = MedAiService()
        val original = IllegalStateException("non-transient failure")
        var caught: Throwable? = null
        var fallbackRan = false
        try {
            service.runDrillOrCaseWithGroundingOutcome(
                primaryCall = { throw original },
                fallbackCall = {
                    fallbackRan = true
                    "should-not-run"
                },
                primaryTimeoutMs = 25_000L
            )
        } catch (e: Throwable) {
            caught = e
        }
        assertFalse(fallbackRan)
        assertNotNull(caught)
        assertEquals(IllegalStateException::class.java, caught!!::class.java)
        assertEquals("non-transient failure", caught.message)
    }

    @Test
    fun test14_fallbackModeLabel_unchangedWhenReasonIsNull() {
        val service = MedAiService()
        assertEquals(
            "Fallback Model – Verification Required (Gemini Hydrogen)",
            service.formatFallbackModeLabel(
                fallbackModelName = "gemini-4-hydrogen",
                primaryFailureReason = null,
                primaryModelName = "gemini-helium"
            )
        )
        val legacyProv = AiEvidenceProvenance.fromJsonString(
            """{"primaryModelName":"gemini-helium","activeModelName":"gemini-4-hydrogen","usedFallbackModel":true,"provenanceStatus":"FALLBACK_MODEL_VERIFICATION_REQUIRED"}"""
        )
        assertNotNull(legacyProv)
        assertNull(legacyProv!!.primaryFailureReason)
    }
}
