package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ClinicalAmbiguityEngine
import com.example.data.ai.ClinicalCorrectnessValidator
import com.example.data.ai.ClinicalValidationPipeline
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.OptionAuditVerdictInput
import com.example.data.ai.QuestionQualityEngine
import com.example.data.ai.ValidationCategory
import com.example.data.ai.ValidationSeverity
import com.example.data.local.AskQuotaStore
import com.example.data.local.TutorCaseCodec
import com.example.data.local.TutorStudioCoordinator
import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseAnalysisReport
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
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Step 7 regression tests for question quality, cognitive depth differentiation,
 * distractor/explanation checks, vignette plausibility, progressive Socratic hints,
 * and provenance/validation preservation across save, repair, and coordinator paths.
 *
 * NOTE: All clinical vignettes and options in this file are SYNTHETIC test fixtures
 * designed strictly to exercise automated validation logic, NOT verified exam keys.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step7QuestionQualityAndSocraticTeachingTest {

    private fun syntheticDrill(
        id: String = "step7_syn_1",
        topic: String = "Synthetic Heart Failure Scenario",
        subjectTrack: SubjectTrack = SubjectTrack.INTERNAL_MEDICINE,
        stem: String = "Synthetic fixture: A 64-year-old man with history of ischemic cardiomyopathy and CKD stage 3 (eGFR 38 mL/min) presents with 3 days of worsening orthopnea, BP 132/78 mmHg, HR 96 bpm, RR 24, SpO2 91%, Temp 36.8 C, crackles bilaterally. What is the most appropriate initial stabilization step?",
        leadIn: String = "What is the most appropriate initial stabilization step?",
        intent: QuestionIntent = QuestionIntent.INITIAL_STABILIZATION,
        reasoningLevel: ReasoningLevel = ReasoningLevel.THIRD_ORDER,
        options: List<Pair<String, String>> = listOf(
            "A" to "Provide supplemental oxygen and upright positioning",
            "B" to "Obtain outpatient echocardiography in 4 weeks",
            "C" to "Start oral metformin and discharge home",
            "D" to "Administer routine pneumococcal vaccination now",
            "E" to "Schedule elective coronary angiography next month"
        ),
        correctOption: String = "A",
        explanation: String = "Acute hypoxemic pulmonary congestion requires immediate oxygenation and upright positioning to reduce preload while assessing hemodynamics.",
        hints: List<String> = emptyList()
    ): SocraticDrillCase = SocraticDrillCase(
        id = id,
        topic = topic,
        subjectTrack = subjectTrack,
        examTrack = ExamTrack.USMLE_STEP_3,
        stem = stem,
        options = options.map { SocraticDrillOption(it.first, it.second) },
        correctOption = correctOption,
        diagnosisAndMechanism = explanation,
        distractorEliminations = options.map {
            SocraticDistractorNote(it.first, "Synthetic rationale: evaluate clinical context before choosing option ${it.first}.")
        },
        distractorDetails = options.map {
            SocraticDistractorDetail(
                letter = it.first,
                whyWrongHere = if (it.first == correctOption) "Best choice for immediate stabilization in this synthetic fixture." else "Does not address acute hypoxemia immediately in this synthetic fixture.",
                whyTempting = "Commonly encountered in cardiology care in other settings.",
                whenCorrect = "Appropriate when the patient is stable and outpatient."
            )
        },
        threeWayDiscrimination = "Stabilize airway/oxygenation first, then confirm etiology, then initiate definitive therapy.",
        doseAndMonitoring = "Monitor SpO2, BP, urine output, and renal function [CHECK].",
        pearl = "Address immediate physiologic instability before deferred outpatient testing.",
        questionLeadIn = leadIn,
        questionIntent = intent,
        reasoningLevel = reasoningLevel,
        clinicalCertainty = ClinicalCertainty.WORKING_DIAGNOSIS,
        socraticHints = hints
    )

    @Test
    fun test01_intentIdentification_distinguishesExpandedStep7Intents() {
        assertEquals(
            QuestionIntent.DIAGNOSIS,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the most likely diagnosis?")
        )
        assertEquals(
            QuestionIntent.CONFIRMATORY_INVESTIGATION,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the gold standard confirmatory test?")
        )
        assertEquals(
            QuestionIntent.INVESTIGATION,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the most appropriate next diagnostic test to confirm tuberculosis?")
        )
        assertEquals(
            QuestionIntent.INITIAL_STABILIZATION,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the most appropriate initial stabilization step?")
        )
        assertEquals(
            QuestionIntent.INITIAL_MANAGEMENT,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the most appropriate initial management?")
        )
        assertEquals(
            QuestionIntent.MEDICATION_SELECTION,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("Which medication should be selected next?")
        )
        assertEquals(
            QuestionIntent.DEFINITIVE_TREATMENT,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the definitive treatment?")
        )
        assertEquals(
            QuestionIntent.LONG_TERM_MANAGEMENT,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the best long-term maintenance regimen?")
        )
        assertEquals(
            QuestionIntent.TREATMENT_RESPONSE,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("Which finding best indicates treatment response?")
        )
        assertEquals(
            QuestionIntent.INTERPRETATION,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("How should you interpret this arterial blood gas?")
        )
        assertEquals(
            QuestionIntent.MECHANISM,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("What is the underlying mechanism of this adverse effect?")
        )
        assertEquals(
            QuestionIntent.PATHOPHYSIOLOGY,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("Which pathophysiologic process explains this edema?")
        )
        assertEquals(
            QuestionIntent.COMPLICATION,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("Which complication is this patient most at risk for?")
        )
        assertEquals(
            QuestionIntent.MONITORING,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("Which parameter requires closest monitoring?")
        )
        assertEquals(
            QuestionIntent.PROGNOSIS,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("Which factor most strongly predicts mortality?")
        )
        assertEquals(
            QuestionIntent.PREVENTION,
            ClinicalAmbiguityEngine.inferIntentFromLeadIn("Which infection control or prevention step is indicated?")
        )
    }

    @Test
    fun test02_compatibleIntentPairs_doNotTriggerFalseAmbiguity() {
        assertTrue(ClinicalAmbiguityEngine.areIntentsCompatible(QuestionIntent.INVESTIGATION, QuestionIntent.CONFIRMATORY_INVESTIGATION))
        assertTrue(ClinicalAmbiguityEngine.areIntentsCompatible(QuestionIntent.INITIAL_MANAGEMENT, QuestionIntent.INITIAL_STABILIZATION))
        assertTrue(ClinicalAmbiguityEngine.areIntentsCompatible(QuestionIntent.DEFINITIVE_TREATMENT, QuestionIntent.MEDICATION_SELECTION))
        assertTrue(ClinicalAmbiguityEngine.areIntentsCompatible(QuestionIntent.MECHANISM, QuestionIntent.PATHOPHYSIOLOGY))
        assertFalse(ClinicalAmbiguityEngine.areIntentsCompatible(QuestionIntent.DIAGNOSIS, QuestionIntent.DEFINITIVE_TREATMENT))
    }

    @Test
    fun test03_ambiguousNextBestStep_multipleDefensibleParallelActionsDetected() {
        // Synthetic respiratory/TB fixture with generic "next step"
        val drill = syntheticDrill(
            id = "step7_syn_ambig",
            topic = "Synthetic Respiratory Case",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            stem = "Synthetic fixture: A 35-year-old man has 5 weeks of cough, fever, night sweats, weight loss, BP 118/74 mmHg, HR 94 bpm. What is the next step?",
            leadIn = "What is the next step?",
            intent = QuestionIntent.NEXT_BEST_STEP,
            options = listOf(
                "A" to "Obtain sputum Xpert MTB/RIF molecular assay",
                "B" to "Initiate airborne isolation precautions immediately",
                "C" to "Start empiric broad-spectrum outpatient macrolide",
                "D" to "Delay all workup for 4 weeks and reassess",
                "E" to "Discharge home with reassurance only"
            ),
            correctOption = "A"
        )
        val result = ClinicalAmbiguityEngine.analyzeDrillCase(drill)
        assertEquals(AmbiguityStatus.MULTIPLE_DEFENSIBLE_OPTIONS, result.validatedCase.ambiguityStatus)
        assertTrue(result.validatedCase.defensibleOptions.containsAll(listOf("A", "B")))
        assertTrue(result.requiresRepair)
    }

    @Test
    fun test04_emergencyNoDefensibleAnswer_flaggedCritical() {
        // Synthetic emergency medicine fixture where all options are unsafe delay/discharge
        val options = listOf(
            "A" to "Discharge home with oral analgesics",
            "B" to "Reassure and discharge without labs",
            "C" to "Observe without intervention in clinic",
            "D" to "Wait 6 weeks before any evaluation",
            "E" to "Do nothing and ignore findings"
        )
        val findings = QuestionQualityEngine.detectNoDefensibleAnswer(
            stem = "Synthetic fixture: A 58-year-old woman in septic shock with BP 72/44 mmHg and altered mental status.",
            options = options,
            correctOption = "A"
        )
        assertTrue(findings.any { it.code == "NO_DEFENSIBLE_ANSWER_EMERGENCY" && it.severity == ValidationSeverity.CRITICAL })
    }

    @Test
    fun test05_duplicateOptionsAndOptionLengthBias_detected() {
        // Synthetic nephrology fixture with duplicate wording & overly long keyed answer
        val opts = listOf(
            "A" to "Administer intravenous isotonic crystalloid bolus with frequent serial electrolyte checks, telemetry monitoring, repeat venous blood gas measurements, and urgent nephrology consultation for renal replacement readiness",
            "B" to "Check urine sodium",
            "C" to "Check urine sodium",
            "D" to "Repeat BMP tomorrow",
            "E" to "Always give potassium"
        )
        val report = ClinicalCorrectnessValidator.validateMcq(
            stem = "Synthetic fixture: A 70-year-old man with CKD has BP 96/60 mmHg, K 6.1 mEq/L, Na 136 mEq/L. What is the most appropriate initial stabilization?",
            questionLeadIn = "What is the most appropriate initial stabilization?",
            declaredIntent = QuestionIntent.INITIAL_STABILIZATION,
            options = opts,
            correctOption = "A",
            explanationText = "Isotonic volume and hyperkalemia evaluation are prioritized in this synthetic test."
        )
        assertTrue(report.findings.any { it.code == "NEAR_DUPLICATE_OPTIONS" })
        assertTrue(report.findings.any { it.code == "OPTION_LENGTH_CLUE" })
        assertTrue(report.findings.any { it.code == "ABSOLUTE_WORDING_DISTRACTOR" })
    }

    @Test
    fun test06_answerLeakageInStemLeadInAndHints_detectedAndEscalated() {
        // Synthetic neurology fixture with explicit option-letter leak + diagnosis leak + hint verbatim leak
        val options = listOf(
            "A" to "Myasthenia gravis",
            "B" to "Lambert-Eaton syndrome",
            "C" to "Botulism toxicity",
            "D" to "Guillain-Barre syndrome",
            "E" to "Polymyositis flare"
        )
        val leakage = QuestionQualityEngine.detectAnswerLeakage(
            stem = "Synthetic fixture: A 32-year-old woman with Myasthenia gravis has fatigable ptosis. The correct answer is A.",
            questionLeadIn = "What is the most likely diagnosis?",
            declaredIntent = QuestionIntent.DIAGNOSIS,
            options = options,
            correctOption = "A",
            hints = listOf("Consider Myasthenia gravis directly.")
        )
        assertTrue(leakage.any { it.code == "ANSWER_LETTER_LEAKED" && it.severity == ValidationSeverity.CRITICAL })
        assertTrue(leakage.any { it.code == "DIAGNOSIS_REVEALED_IN_STEM" })
        assertTrue(leakage.any { it.code == "HINT_REVEALS_KEYED_OPTION" })

        val drill = syntheticDrill(
            id = "step7_syn_leak",
            topic = "Synthetic Neurology Case",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            stem = "Synthetic fixture: A 32-year-old woman presents with diplopia. Correct answer is A. What is the most likely diagnosis?",
            leadIn = "What is the most likely diagnosis?",
            intent = QuestionIntent.DIAGNOSIS,
            options = options,
            correctOption = "A"
        )
        val validation = ClinicalAmbiguityEngine.analyzeDrillCase(drill)
        assertTrue(validation.requiresRepair)
        assertTrue(validation.structuralErrors.any { it.contains("Answer leakage", ignoreCase = true) })
    }

    @Test
    fun test07_complexityDifferentiation_catchesLongStemMislabeledFourthOrder() {
        // Long synthetic endocrinology stem with NO 4th-order multistage signals
        val filler = "She lives with her family, eats a varied diet, works indoors, and previously visited a local clinic for routine paperwork. ".repeat(6)
        val assessMislabeled = QuestionQualityEngine.assessComplexityLevel(
            stem = "Synthetic fixture: A 28-year-old woman presents with polyuria and polydipsia. $filler What is the most likely diagnosis?",
            questionLeadIn = "What is the most likely diagnosis?",
            declaredLevel = ReasoningLevel.FOURTH_ORDER
        )
        assertEquals(ReasoningLevel.THIRD_ORDER, assessMislabeled.inferredLevel)
        assertTrue(assessMislabeled.mismatchWarning.isNotBlank())

        // True synthetic 4th-order item: treatment failure + contraindication/renal impairment + escalation
        val assessFourth = QuestionQualityEngine.assessComplexityLevel(
            stem = "Synthetic fixture: A 62-year-old man with diabetes and CKD (eGFR 28 mL/min) remains persistently febrile despite 72 hours of empiric therapy and has severe anaphylaxis history to penicillin.",
            questionLeadIn = "Which medication adjustment is most appropriate next?",
            declaredLevel = ReasoningLevel.FOURTH_ORDER
        )
        assertEquals(ReasoningLevel.FOURTH_ORDER, assessFourth.inferredLevel)
        assertTrue(assessFourth.mismatchWarning.isBlank())
    }

    @Test
    fun test08_implausibleVitalsAndTimelineConflict_detected() {
        // Synthetic OB/GYN fixture with impossible SpO2, BP, pH, Temp, and conflicting acute/chronic phrasing
        val badStem = "Synthetic fixture: A 29-year-old pregnant patient at 32 weeks has sudden onset over 2 hours and worsening over 8 months of headache with SpO2 118%, BP 70/120 mmHg, Temp 47.0 C, K 12.5 mEq/L, arterial pH 8.4."
        val implausible = QuestionQualityEngine.detectImplausibleFindings(badStem)
        assertTrue(implausible.any { it.code == "IMPLAUSIBLE_CLINICAL_FINDING" && it.severity == ValidationSeverity.CRITICAL })
        assertTrue(implausible.first().detail.contains("SpO2 118%"))
        assertTrue(implausible.first().detail.contains("BP 70/120"))

        val timeline = QuestionQualityEngine.detectTimelineInconsistency(badStem)
        assertTrue(timeline.any { it.code == "TIMELINE_ACUTE_VS_CHRONIC_CONFLICT" })

        // Acute-on-chronic explicitly acknowledged -> no timeline conflict warning
        val validAcuteOnChronic = "Synthetic fixture: A 55-year-old man with history of chronic heart failure worsening over 8 months presents with sudden onset over 2 hours of dyspnea."
        assertTrue(QuestionQualityEngine.detectTimelineInconsistency(validAcuteOnChronic).isEmpty())
    }

    @Test
    fun test09_missingCriticalVariables_detectedInCaseAnalysis() {
        // Synthetic surgery case missing vitals and weight
        val caseText = "Synthetic fixture: A 48-year-old man presents with right upper quadrant pain after meals. Plan IV antibiotics."
        val report = CaseAnalysisReport(
            triageAndRedFlags = "Assess immediately for biliary sepsis.",
            history = "Clarify fever, jaundice, duration.",
            examinationWithVitals = "No vitals provided in input.",
            differential = "Acute cholecystitis, cholangitis, pancreatitis.",
            investigationsInTiers = "CBC, LFTs, RUQ ultrasound.",
            severityClassification = "CTAS 2 severe.",
            managementPhasesWithTimeTargets = "Give gentamicin 5 mg/kg IV [CHECK].",
            documentationSummary = "Working impression pending vitals and labs."
        )
        val result = ClinicalAmbiguityEngine.analyzeCaseReport(caseText, report)
        assertTrue(result.validatedReport.severityClassification.contains(ClinicalAmbiguityEngine.INSUFFICIENT_SEVERITY_STATEMENT))
        assertTrue(result.validatedReport.missingVariablesNote.contains("vital signs", ignoreCase = true))
        assertTrue(result.validatedReport.missingVariablesNote.contains("weight", ignoreCase = true))
        assertTrue(result.validatedReport.missingVariablesNote.contains("renal", ignoreCase = true))
    }

    @Test
    fun test10_explanationAdequacyAndKeyConsistency_checkedAcrossPediatricsAndPsychiatry() {
        val report = ClinicalCorrectnessValidator.validateMcq(
            stem = "Synthetic fixture (pediatrics): A 4-year-old child has barky cough and stridor at rest, HR 132 bpm, SpO2 94%. What is the most appropriate initial management?",
            questionLeadIn = "What is the most appropriate initial management?",
            declaredIntent = QuestionIntent.INITIAL_MANAGEMENT,
            options = listOf(
                "A" to "Administer nebulized epinephrine and dexamethasone",
                "B" to "Order neck CT angiography",
                "C" to "Give oral azithromycin alone",
                "D" to "Perform routine throat swab aggressively",
                "E" to "Discharge without observation"
            ),
            correctOption = "A",
            explanationText = "Too short.",
            optionAudits = listOf(
                OptionAuditVerdictInput("A", "CORRECT", "Addresses airway edema rapidly."),
                OptionAuditVerdictInput("B", "DISTRACTOR", ""),
                OptionAuditVerdictInput("C", "DISTRACTOR", ""),
                OptionAuditVerdictInput("D", "DISTRACTOR", "Could worsen agitation."),
                OptionAuditVerdictInput("E", "DISTRACTOR", "Unsafe with stridor at rest.")
            )
        )
        assertTrue(report.findings.any { it.code == "EXPLANATION_TOO_BRIEF" })
        assertTrue(report.findings.any { it.code == "DISTRACTOR_RATIONALE_INCOMPLETE" })

        // Psychiatry fixture with answer-key vs explanation contradiction (answer key NOT auto-changed)
        val psychReport = ClinicalCorrectnessValidator.validateMcq(
            stem = "Synthetic fixture (psychiatry): A 24-year-old man has 2 weeks of decreased sleep, grandiosity, and pressured speech. Which medication is most appropriate?",
            questionLeadIn = "Which medication is most appropriate?",
            declaredIntent = QuestionIntent.MEDICATION_SELECTION,
            options = listOf(
                "A" to "Start fluoxetine monotherapy",
                "B" to "Start mood stabilizer such as lithium [CHECK]",
                "C" to "Start oral caffeine supplement",
                "D" to "Start systemic corticosteroid burst",
                "E" to "Start stimulant methylphenidate"
            ),
            correctOption = "A",
            explanationText = "The best choice is B because mood stabilization is needed.",
            optionAudits = listOf(
                OptionAuditVerdictInput("A", "DISTRACTOR", "Can precipitate mania."),
                OptionAuditVerdictInput("B", "CORRECT", "Standard antimanic option [CHECK]."),
                OptionAuditVerdictInput("C", "DISTRACTOR", "Worsens insomnia."),
                OptionAuditVerdictInput("D", "DISTRACTOR", "Can worsen mania."),
                OptionAuditVerdictInput("E", "DISTRACTOR", "Contraindicated in acute mania.")
            )
        )
        assertTrue(psychReport.answerKeyMismatchDetected)
        assertTrue(psychReport.findings.any { it.category == ValidationCategory.ANSWER_KEY })
    }

    @Test
    fun test11_progressiveSocraticHints_fourStepsSanitizedNoSpoilers() {
        val leakyHints = listOf(
            "Focus on the blood pressure and Option A is best.",
            "The correct answer is A — think about Acute Pericarditis.",
            "Consider the syndrome and give Provide supplemental oxygen and upright positioning.",
            "Compare stabilization options carefully."
        )
        val drill = syntheticDrill(
            id = "step7_syn_hints",
            topic = "Acute Pericarditis",
            intent = QuestionIntent.DIAGNOSIS,
            correctOption = "A",
            options = listOf(
                "A" to "Provide supplemental oxygen and upright positioning",
                "B" to "Administer oral azithromycin daily",
                "C" to "Obtain outpatient echocardiography",
                "D" to "Schedule routine vaccination",
                "E" to "Order elective stress testing"
            ),
            hints = leakyHints
        )
        val hints = drill.resolvedProgressiveHints()
        assertEquals(4, hints.size)
        hints.forEach { hint ->
            assertFalse("Hint leaked option letter: $hint", hint.contains("Option A", ignoreCase = true))
            assertFalse("Hint leaked answer phrase: $hint", hint.contains("correct answer is A", ignoreCase = true))
            assertFalse("Hint leaked keyed text: $hint", hint.contains("Provide supplemental oxygen and upright positioning", ignoreCase = true))
            assertFalse("Hint leaked diagnosis topic: $hint", hint.contains("Acute Pericarditis", ignoreCase = true))
        }

        // Empty supplied hints -> automatically synthesizes 4 progressive non-spoiler hints without any AI call
        val autoHints = syntheticDrill(hints = emptyList()).resolvedProgressiveHints()
        assertEquals(4, autoHints.size)
        assertTrue(autoHints[0].contains("Key finding", ignoreCase = true))
        assertTrue(autoHints[1].contains("Syndrome", ignoreCase = true) || autoHints[1].contains("mechanism", ignoreCase = true))
        assertTrue(autoHints[2].contains("differential", ignoreCase = true) || autoHints[2].contains("decision", ignoreCase = true))
        assertTrue(autoHints[3].contains("Final reasoning cue", ignoreCase = true))
    }

    @Test
    fun test12_tutorCaseCodec_preservesHintsValidationReportAndCacheFlag() {
        val prov = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("WHO (https://www.who.int)"),
            librarySources = listOf("Local PDF · p. 12"),
            libraryChunksCount = 2,
            structurallyValid = true,
            clinicallyReviewed = false,
            retrievalFromCache = true
        )
        val drill = syntheticDrill(
            id = "step7_codec",
            intent = QuestionIntent.INITIAL_STABILIZATION,
            reasoningLevel = ReasoningLevel.FOURTH_ORDER,
            hints = listOf("Hint alpha", "Hint beta", "Hint gamma", "Hint delta")
        ).copy(
            evidenceProvenance = prov.copy(
                clinicalValidationReport = ClinicalCorrectnessValidator.validateDrillCase(
                    syntheticDrill(id = "step7_codec", intent = QuestionIntent.INITIAL_STABILIZATION),
                    pathway = "socratic_drill"
                )
            )
        )
        val entity = TutorCaseCodec.fromDrillCase(drill, createdAt = 123456L)
        val parsed = TutorCaseCodec.parseDrillDetails(entity.fullResponseJson)
        assertNotNull(parsed)
        assertEquals(QuestionIntent.INITIAL_STABILIZATION, parsed!!.questionIntent)
        assertEquals(ReasoningLevel.FOURTH_ORDER, parsed.reasoningLevel)
        assertEquals(listOf("Hint alpha", "Hint beta", "Hint gamma", "Hint delta"), parsed.socraticHints)
        assertTrue(parsed.evidenceProvenance?.retrievalFromCache == true)
        assertNotNull(parsed.evidenceProvenance?.clinicalValidationReport)
    }

    @Test
    fun test13_coordinatorAndRepairPipeline_doNotDropValidationReportOrCacheFlag() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val quotaStore = AskQuotaStore(context)

        val baseProv = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = false,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("NIH (https://www.nih.gov)"),
            librarySources = emptyList(),
            libraryChunksCount = 0,
            structurallyValid = true,
            clinicallyReviewed = false,
            retrievalFromCache = true
        )

        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { _, _, _ ->
                syntheticDrill(id = "step7_coord_drill").copy(
                    evidenceProvenance = baseProv,
                    groundingSources = baseProv.externalSources
                )
            },
            analyzeCaseCall = { _, _, _ ->
                CaseAnalysisReport(
                    triageAndRedFlags = "Stabilize airway and circulation.",
                    history = "Clarify onset and allergies.",
                    examinationWithVitals = "BP 110/70 mmHg, HR 88 bpm, RR 18, SpO2 97%, Temp 37.0 C.",
                    differential = "Synthetic differential list.",
                    investigationsInTiers = "Immediate bedside labs.",
                    severityClassification = "Hemodynamically stable in synthetic input.",
                    managementPhasesWithTimeTargets = "Supportive monitoring [CHECK].",
                    documentationSummary = "Working impression documented.",
                    groundingSources = baseProv.externalSources,
                    evidenceProvenance = baseProv
                )
            }
        )

        coordinator.startOrNextDrill("Synthetic cardiology", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3)
        val drillState = coordinator.drillState.value as SocraticDrillUiState.Presenting
        assertTrue(drillState.drillCase.evidenceProvenance?.retrievalFromCache == true)
        assertNotNull(drillState.drillCase.evidenceProvenance?.clinicalValidationReport)

        coordinator.analyzeCase(
            caseText = "Synthetic fixture: 50-year-old adult with chest discomfort, BP 110/70 mmHg, HR 88 bpm, RR 18, SpO2 97%, Temp 37.0 C.",
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            examTrack = ExamTrack.USMLE_STEP_3
        )
        val caseState = coordinator.caseAnalysisState.value as com.example.data.model.CaseAnalysisUiState.Result
        assertTrue(caseState.report.evidenceProvenance?.retrievalFromCache == true)
        assertNotNull(caseState.report.evidenceProvenance?.clinicalValidationReport)

        // Verify repair prompt preserves Step 7 fields
        val repairPrompt = ClinicalValidationPipeline.buildDrillRepairPrompt(
            originalJson = """{"stem":"Synthetic"}""",
            defects = listOf("Answer leakage detected"),
            originalTopic = "Cardiology",
            originalQuestion = "What is the initial stabilization?",
            originalIntent = QuestionIntent.INITIAL_STABILIZATION
        )
        assertTrue(repairPrompt.contains("hint1"))
        assertTrue(repairPrompt.contains("reasoningLevel"))
        assertTrue(repairPrompt.contains("timeline conflicts"))
    }

    @Test
    fun test14_batchValidation_acceptsValidSyntheticItemAndSurfacesCriticalDefects() {
        val validBatchJson = """
            [
              {
                "id": "step7_batch_1",
                "title": "Synthetic Pulmonary Fixture",
                "subject": "internal_medicine",
                "exam_tracks": "USMLE_3",
                "confidence_tag": "CHECK",
                "stem": "Synthetic fixture: A 42-year-old woman presents with 2 weeks of dyspnea, BP 120/76 mmHg, HR 98 bpm, and SpO2 93%. What is the most appropriate next diagnostic test?",
                "options": {
                  "A": "Obtain chest radiograph first",
                  "B": "Start lifelong anticoagulation empirically",
                  "C": "Discharge home without evaluation",
                  "D": "Administer systemic corticosteroid burst",
                  "E": "Schedule routine annual physical"
                },
                "correct": "A",
                "probe": "Consider initial bedside imaging before empiric lifelong therapy.",
                "deductive_chain": [
                  "Patient has subacute dyspnea with mild hypoxemia.",
                  "Initial imaging narrows cardiopulmonary differential safely.",
                  "Definitive therapy awaits objective confirmation."
                ],
                "option_analysis": [
                  {"option_letter": "A", "verdict": "CORRECT", "reason": "Appropriate initial diagnostic step.", "scenario_where_correct": "Current case"},
                  {"option_letter": "B", "verdict": "DISTRACTOR", "reason": "Premature without confirmation.", "scenario_where_correct": "Confirmed thromboembolism"},
                  {"option_letter": "C", "verdict": "DISTRACTOR", "reason": "Unsafe given hypoxemia.", "scenario_where_correct": "Normal exam and vitals"},
                  {"option_letter": "D", "verdict": "DISTRACTOR", "reason": "No indication confirmed.", "scenario_where_correct": "Confirmed severe bronchospasm"},
                  {"option_letter": "E", "verdict": "DISTRACTOR", "reason": "Delays acute workup.", "scenario_where_correct": "Asymptomatic preventive visit"}
                ],
                "three_way": {
                  "initial_step": "Assess airway and oxygenation",
                  "next_best_step": "Obtain chest imaging",
                  "confirmatory_test": "Targeted confirmatory testing based on imaging"
                },
                "guideline_matrix": [
                  {"issue": "Dyspnea workup", "ethiopian_stg_2021": "Not verified", "international": "Not verified", "year": "not verified", "tag": "CHECK"}
                ],
                "dose_monitoring": {
                  "agent": "Supplemental oxygen if indicated",
                  "dose": "Titrate to target saturation [CHECK]",
                  "route": "Nasal cannula",
                  "duration": "Until stabilized",
                  "monitoring": "Pulse oximetry",
                  "contraindication": "Monitor hypercapnic risk",
                  "tag": "CHECK"
                },
                "transfer_question": "How would hemodynamic instability alter the first step?",
                "pearl": "Stabilize and image before committing to high-risk empiric lifelong treatment."
              }
            ]
        """.trimIndent()
        val adapted = VignetteImportAdapter.adaptBatch(validBatchJson)
        val result = VignetteValidator.validateBatch("synthetic_step7.json", adapted, requireExplicitQuestionLeadIn = true)
        assertEquals(1, result.accepted.size)
        assertEquals(0, result.rejected.size)
    }
}
