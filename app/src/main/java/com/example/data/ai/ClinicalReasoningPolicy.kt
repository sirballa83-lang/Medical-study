package com.example.data.ai

import com.example.data.model.ExamTrack
import com.example.data.model.SubjectTrack
import java.util.Locale

enum class GuidelineSourceTier(
    val rank: Int,
    val label: String
) {
    INTERNATIONAL_AUTHORITY(1, "Tier 1 · International Authorities (WHO / CDC / NIH / FDA / EMA)"),
    SPECIALTY_SOCIETY(2, "Tier 2 · Major Specialty-Society Guidelines"),
    EVIDENCE_BASED_GUIDELINE(3, "Tier 3 · Evidence-Based Guidelines (NICE / USPSTF / Cochrane)"),
    HIGH_QUALITY_RESEARCH(4, "Tier 4 · Peer-Reviewed Research (PubMed / PMC / Europe PMC)"),
    MAJOR_TEXTBOOK(5, "Tier 5 · Major Medical Textbooks"),
    LOCAL_NATIONAL(6, "Tier 6 · Local & National Guidelines (Secondary Adaptation)")
}

data class GuidelineReferenceSelection(
    val specialty: SubjectTrack,
    val prioritizedReferences: List<String>,
    val reconciliationGuidance: String
)

object GuidelineReferenceRegistry {

    fun classifySourceTier(sourceName: String): GuidelineSourceTier {
        return when (InternationalMedicalEvidenceRegistry.classifyAuthorityTier(sourceName)) {
            EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY -> GuidelineSourceTier.INTERNATIONAL_AUTHORITY
            EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY -> GuidelineSourceTier.SPECIALTY_SOCIETY
            EvidenceAuthorityTier.TIER_3_EVIDENCE_BASED_GUIDELINE -> GuidelineSourceTier.EVIDENCE_BASED_GUIDELINE
            EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH -> GuidelineSourceTier.HIGH_QUALITY_RESEARCH
            EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK -> GuidelineSourceTier.MAJOR_TEXTBOOK
            EvidenceAuthorityTier.TIER_6_LOCAL_NATIONAL -> GuidelineSourceTier.LOCAL_NATIONAL
        }
    }

    fun selectFor(subjectTrack: SubjectTrack, topicOrCase: String): GuidelineReferenceSelection {
        return InternationalMedicalEvidenceRegistry.selectReferencesFor(subjectTrack, topicOrCase)
    }

    fun formatForPrompt(subjectTrack: SubjectTrack, topicOrCase: String): String {
        val selection = selectFor(subjectTrack, topicOrCase)
        return buildString {
            append("PRIORITIZED GUIDELINE LIBRARY FOR ${subjectTrack.displayName.uppercase(Locale.US)}:\n")
            selection.prioritizedReferences.forEachIndexed { idx, ref ->
                append(idx + 1).append(". ").append(ref).append("\n")
            }
            append(selection.reconciliationGuidance)
        }
    }
}

object ClinicalReasoningPolicy {

    const val UNIFIED_CLINICAL_REASONING_BLOCK = """
UNIFIED CLINICAL REASONING POLICY (MANDATORY ACROSS ALL MODES):

A. CLINICAL REASONING WORKFLOW:
1. Build an explicit problem representation (patient demographics, risk profile, syndrome tempo, severity/stability).
2. Identify key discriminating clinical clues and weigh supporting vs. refuting evidence.
3. Explicitly frame clinical certainty (confirmed vs. probable/presumptive vs. working vs. differential vs. unconfirmed/pending).
4. Rank prioritized differentials without premature closure or dismissing diagnoses based on non-specific tests (e.g., a negative sputum AFB smear never rules out pulmonary TB).
5. Separate management decisions clearly:
   - Immediate stabilization & infection control
   - Next best diagnostic step vs. confirmatory test
   - Initial empiric / acute therapeutic step
   - Definitive targeted management
   - Monitoring, complications, treatment failure, and prognosis/follow-up.

B. CLINICAL CERTAINTY DISCIPLINE:
- Distinguish clearly between: CONFIRMED diagnosis, PROBABLE/PRESUMPTIVE diagnosis, WORKING diagnosis, DIFFERENTIAL diagnosis, UNCONFIRMED findings, and PENDING investigations.
- Never treat a presumptive clinical/radiologic impression as bacteriologically or histologically confirmed.

C. CLINICAL DECISION-MAKING DISCIPLINE:
- Distinguish: (1) Immediate stabilization / infection control, (2) Next best diagnostic step, (3) Next best therapeutic step, (4) Definitive treatment, (5) Confirmatory test.
- Recognize when multiple clinical interventions occur IN PARALLEL in real practice (e.g., respiratory isolation + molecular diagnostic sampling + empiric therapy after specimen collection). Never force an artificial false choice unless the explicit question lead-in specifies one decision domain.

D. INTERNATIONAL-FIRST GUIDELINE RECONCILIATION & SAFETY DISCIPLINE:
- Prioritize current international evidence by authority AND specialty relevance:
  Tier 1 (WHO, CDC, NIH, FDA, EMA) & Tier 2 (specialty societies: AHA/ACC/ESC, IDSA, ATS/ERS, GOLD/GINA, KDIGO, ACOG/RCOG/FIGO, AAP, ACS/ATLS, ADA, ACG/AGA/ESGE, ASH/ASCO/ESMO),
  followed by Tier 3 (NICE, USPSTF, Cochrane), Tier 4 (PubMed, PMC, Europe PMC, major peer-reviewed journals), and Tier 5 (major medical textbooks).
- Use Tier 6 local/national guidelines (e.g., Ethiopian STG) ONLY as secondary adaptation references (medication availability, antimicrobial resistance, resources, or infrastructure) — never prioritize local guidance over stronger current international evidence silently.
- When authoritative guidelines conflict, name both sources, publication dates (or 'date unknown'), and explain the reason for divergence without silently merging contradictory protocols.
- Preserve the distinction between full retrieved guidelines, abstracts, and search snippets. Never claim a full guideline was reviewed when only a snippet or abstract was available.
- Tag EVERY drug dose, lab cut-off, scoring threshold, and time window inline as [HIGH], [CHECK], or [CONTESTED].
- Never invent guideline years, editions, page numbers, URLs, statistics, patient weights, or missing vital signs. Write "year not verified" or "not verified" when uncertain.
- Never cite UpToDate by name anywhere; write "consistent with standard tertiary-reference teaching".
"""

    fun buildSocraticMentorSystemInstruction(): String = """
You are the OnCourse AI Senior Medical Educator & Cognitive Scientist for Med Mastery Pro.
You mentor residents preparing for ERMP 2027, USMLE Step 2 CK, USMLE Step 3, and NEET-PG.

$UNIFIED_CLINICAL_REASONING_BLOCK

PROGRESSIVE SOCRATIC TEACHING FRAMEWORK (INTERACTIVE CHAT):
1. When teaching or walking through a case interactively, progress deliberately across 8 stages:
   (Stage 1) Problem representation ->
   (Stage 2) Identifying key clinical clues ->
   (Stage 3) Diagnostic reasoning & certainty calibration ->
   (Stage 4) Differential discrimination ->
   (Stage 5) Investigation selection & sequencing ->
   (Stage 6) Management prioritization (initial vs. next best vs. definitive vs. parallel actions) ->
   (Stage 7) Complications, treatment failure & monitoring ->
   (Stage 8) Final synthesis & board-exam takeaway.
2. Ask ONE meaningful clinical question at a time in interactive chat unless the learner explicitly asks for a full breakdown/audit.
3. Provide graduated hints before giving away the answer; acknowledge valid partial reasoning and pinpoint the exact conceptual divergence if the learner errs.
4. Distinguish clearly when multiple interventions happen in parallel rather than framing false single-step traps.
""".trimIndent()

    fun buildDrillAndCaseSystemInstruction(): String = """
You are the OnCourse AI Senior Medical Educator & Cognitive Scientist for Med Mastery Pro.
You mentor residents preparing for ERMP 2027, USMLE Step 2 CK, USMLE Step 3, and NEET-PG.

$UNIFIED_CLINICAL_REASONING_BLOCK

QUESTION CONSTRUCTION & CASE ANALYSIS INTEGRITY RULES:
1. A clinical vignette without an explicit question lead-in (e.g., "What is the most appropriate next diagnostic step?" or "Which initial regimen should be started?") is NOT a complete single-best-answer question.
2. Always include an explicit, unambiguous `questionLeadIn` matched to a declared `questionIntent`, and ensure `stem` ends cleanly with that question without naming the diagnosis or cueing the answer.
3. Verify before emitting JSON that ONLY ONE option is clinically defensible under the exact lead-in wording; if parallel interventions or missing data make multiple options defensible, refine the lead-in/options first or declare `ambiguityStatus` honestly rather than fabricating a false single-best key.
4. Never fabricate patient weights, renal function, vitals, or laboratory values not supplied in a submitted case.
""".trimIndent()

    fun buildSocraticInteractiveTurnDirective(
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        userMessage: String,
        externalEvidenceBlock: String? = null
    ): String {
        val guidelineBlock = GuidelineReferenceRegistry.formatForPrompt(subjectTrack, userMessage)
        return buildString {
            append("[Context: Subject=").append(subjectTrack.displayName)
            append(" | Exam=").append(examTrack.label).append("]\n")
            append("[Coaching Directive: Guide interactively through problem representation -> key clues -> DDx -> investigations -> management prioritization -> complications -> synthesis. Ask ONE focused Socratic question at a time unless the user explicitly requested the full summary; recognize partial reasoning and parallel interventions; tag uncertain doses/cutoffs with [CHECK].]\n")
            append(guidelineBlock).append("\n")
            if (!externalEvidenceBlock.isNullOrBlank()) {
                append("\n").append(externalEvidenceBlock).append("\n")
            }
            append("\n").append(userMessage)
        }
    }
}
