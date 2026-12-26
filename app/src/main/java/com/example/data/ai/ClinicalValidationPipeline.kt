package com.example.data.ai

import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.QuestionIntent
import com.example.data.model.SocraticDrillCase

data class GroundingExecutionOutcome<T>(
    val value: T,
    val usedFallbackModel: Boolean,
    val primaryFailureReason: String? = null
)

object ClinicalValidationPipeline {

    suspend fun executeDrillWithValidationAndRepair(
        initialRawJson: String,
        initialGroundingSources: List<String>,
        usedFallback: Boolean,
        parseJsonToCase: (jsonStr: String, groundingSources: List<String>, isFallback: Boolean) -> SocraticDrillCase,
        repairCall: (suspend (repairPrompt: String) -> Pair<String, List<String>>)? = null,
        originalTopic: String = "",
        libraryContext: String? = null,
        originalIntent: QuestionIntent? = null,
        guidelineContext: String? = null,
        externalEvidenceContext: String? = null
    ): SocraticDrillCase {
        val cleanInitialSources = if (usedFallback) emptyList() else initialGroundingSources
        val firstParsed = parseJsonToCase(initialRawJson, cleanInitialSources, usedFallback)
        val firstCheck = ClinicalAmbiguityEngine.analyzeDrillCase(
            drillCase = firstParsed,
            groundingFallbackUsed = usedFallback
        )

        val effectiveTopic = originalTopic.ifBlank { firstParsed.topic }
        val effectiveQuestion = firstCheck.validatedCase.effectiveLeadIn().ifBlank { firstParsed.stem }
        val effectiveIntent = originalIntent?.takeIf { it != QuestionIntent.UNSPECIFIED }
            ?: firstCheck.validatedCase.questionIntent

        if (!firstCheck.requiresRepair || repairCall == null) {
            return attachProvenance(
                drillCase = annotateFallbackIfNeeded(firstCheck.validatedCase),
                usedFallback = usedFallback,
                libraryContext = libraryContext
            )
        }

        val defects = buildList {
            addAll(firstCheck.structuralErrors)
            addAll(firstCheck.clinicalWarnings)
            if (firstCheck.validatedCase.ambiguityReason.isNotBlank()) {
                add(firstCheck.validatedCase.ambiguityReason)
            }
        }.distinct()

        val repairPrompt = buildDrillRepairPrompt(
            originalJson = initialRawJson,
            defects = defects,
            originalTopic = effectiveTopic,
            originalQuestion = effectiveQuestion,
            libraryContext = libraryContext,
            originalIntent = effectiveIntent,
            guidelineContext = guidelineContext,
            externalEvidenceContext = externalEvidenceContext
        )

        val repairedCase = runCatching {
            val (repairedRaw, repairedSources) = repairCall(repairPrompt)
            val combinedSources = if (usedFallback) {
                emptyList()
            } else {
                (cleanInitialSources + repairedSources).distinct()
            }
            val parsedRepair = parseJsonToCase(
                repairedRaw,
                combinedSources,
                usedFallback
            )
            val rechecked = ClinicalAmbiguityEngine.analyzeDrillCase(
                drillCase = parsedRepair,
                groundingFallbackUsed = usedFallback
            )
            if (rechecked.structuralErrors.isNotEmpty()) {
                rechecked.validatedCase.copy(
                    isClinicallyVerified = false,
                    ambiguityStatus = if (rechecked.validatedCase.ambiguityStatus == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                        AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION
                    } else {
                        rechecked.validatedCase.ambiguityStatus
                    },
                    clinicalValidationWarnings = (rechecked.validatedCase.clinicalValidationWarnings +
                        rechecked.structuralErrors.map { "Unresolved after repair: $it" }).distinct()
                )
            } else {
                rechecked.validatedCase
            }
        }.getOrElse {
            firstCheck.validatedCase.copy(
                isClinicallyVerified = false,
                clinicalValidationWarnings = (firstCheck.validatedCase.clinicalValidationWarnings +
                    "Clinical verification repair pass did not complete; review carefully.").distinct()
            )
        }

        return attachProvenance(
            drillCase = annotateFallbackIfNeeded(repairedCase),
            usedFallback = usedFallback,
            libraryContext = libraryContext
        )
    }

    suspend fun executeCaseAnalysisWithValidationAndRepair(
        caseText: String,
        initialRawJson: String,
        initialGroundingSources: List<String>,
        usedFallback: Boolean,
        parseJsonToReport: (jsonStr: String, groundingSources: List<String>, isFallback: Boolean) -> CaseAnalysisReport,
        repairCall: (suspend (repairPrompt: String) -> Pair<String, List<String>>)? = null,
        libraryContext: String? = null,
        guidelineContext: String? = null,
        externalEvidenceContext: String? = null
    ): CaseAnalysisReport {
        val cleanInitialSources = if (usedFallback) emptyList() else initialGroundingSources
        val firstParsed = parseJsonToReport(initialRawJson, cleanInitialSources, usedFallback)
        val firstCheck = ClinicalAmbiguityEngine.analyzeCaseReport(
            caseText = caseText,
            report = firstParsed,
            groundingFallbackUsed = usedFallback
        )

        if (!firstCheck.requiresRepair || repairCall == null) {
            return attachCaseProvenance(
                report = annotateCaseFallbackIfNeeded(firstCheck.validatedReport),
                usedFallback = usedFallback,
                libraryContext = libraryContext,
                caseText = caseText
            )
        }

        val defects = (firstCheck.structuralErrors + firstCheck.clinicalWarnings).distinct()
        val repairPrompt = buildCaseRepairPrompt(
            caseText = caseText,
            originalJson = initialRawJson,
            defects = defects,
            libraryContext = libraryContext,
            guidelineContext = guidelineContext,
            externalEvidenceContext = externalEvidenceContext
        )

        val repairedReport = runCatching {
            val (repairedRaw, repairedSources) = repairCall(repairPrompt)
            val combinedSources = if (usedFallback) {
                emptyList()
            } else {
                (cleanInitialSources + repairedSources).distinct()
            }
            val parsedRepair = parseJsonToReport(
                repairedRaw,
                combinedSources,
                usedFallback
            )
            val rechecked = ClinicalAmbiguityEngine.analyzeCaseReport(
                caseText = caseText,
                report = parsedRepair,
                groundingFallbackUsed = usedFallback
            )
            if (rechecked.structuralErrors.isNotEmpty()) {
                rechecked.validatedReport.copy(
                    validationWarnings = (rechecked.validatedReport.validationWarnings +
                        rechecked.structuralErrors.map { "Unresolved after repair: $it" }).distinct()
                )
            } else {
                val preservedPriorWarnings = firstCheck.validatedReport.validationWarnings.filter { prior ->
                    prior.startsWith("Stability overclaim") ||
                        prior.startsWith("Immediate stabilization missing") ||
                        prior.startsWith("Overstated negative-test exclusion") ||
                        prior.startsWith("Severity score")
                }
                val stillRelevant = preservedPriorWarnings.filter { prior ->
                    rechecked.validatedReport.validationWarnings.any { it == prior }
                }
                if (stillRelevant.isNotEmpty()) {
                    rechecked.validatedReport.copy(
                        validationWarnings = (rechecked.validatedReport.validationWarnings +
                            stillRelevant.map { "Unresolved after repair: $it" }).distinct()
                    )
                } else {
                    rechecked.validatedReport
                }
            }
        }.getOrElse {
            firstCheck.validatedReport.copy(
                validationWarnings = (firstCheck.validatedReport.validationWarnings +
                    "Structured repair pass failed; verify missing sections manually.").distinct()
            )
        }

        return attachCaseProvenance(
            report = annotateCaseFallbackIfNeeded(repairedReport),
            usedFallback = usedFallback,
            libraryContext = libraryContext,
            caseText = caseText
        )
    }

    fun buildDrillRepairPrompt(originalJson: String, defects: List<String>): String =
        buildDrillRepairPrompt(
            originalJson = originalJson,
            defects = defects,
            originalTopic = "",
            originalQuestion = "",
            libraryContext = null,
            originalIntent = null,
            guidelineContext = null
        )

    fun buildDrillRepairPrompt(
        originalJson: String,
        defects: List<String>,
        originalTopic: String = "",
        originalQuestion: String = "",
        libraryContext: String? = null,
        originalIntent: QuestionIntent? = null,
        guidelineContext: String? = null,
        externalEvidenceContext: String? = null
    ): String {
        val cleanTopic = originalTopic.trim()
        val cleanQuestion = originalQuestion.trim()
        val cleanLibrary = libraryContext?.trim().orEmpty()
        val cleanGuidelines = guidelineContext?.trim().orEmpty()
        val cleanExternal = externalEvidenceContext?.trim().orEmpty()

        return buildString {
            append("Repair ONLY the clinical/structural defects in this Socratic Drill JSON object. Return valid JSON matching the exact schema.\n")
            if (cleanTopic.isNotEmpty()) {
                append("\nORIGINAL TOPIC:\n").append(cleanTopic).append('\n')
            }
            if (cleanQuestion.isNotEmpty()) {
                append("\nORIGINAL CLINICAL QUESTION / LEAD-IN:\n").append(cleanQuestion).append('\n')
            }
            if (originalIntent != null && originalIntent != QuestionIntent.UNSPECIFIED) {
                append("\nORIGINAL QUESTION INTENT:\n")
                append(originalIntent.name).append(" (").append(originalIntent.label).append(")\n")
            }
            if (cleanGuidelines.isNotEmpty()) {
                append('\n').append(cleanGuidelines).append('\n')
            }
            if (cleanExternal.isNotEmpty()) {
                append("\nRETRIEVED EXTERNAL EVIDENCE (PRESERVE OFFICIAL TITLES, DATES, ACCESS LEVELS & CONFLICTS):\n")
                append(cleanExternal).append('\n')
            }
            if (cleanLibrary.isNotEmpty()) {
                append("\nRETRIEVED LOCAL LIBRARY CONTEXT (PRESERVE SOURCE TITLES, PAGE NUMBERS, CHUNK IDs, AND GUIDELINE TIERS):\n")
                append(cleanLibrary).append('\n')
            }
            append("\nDefects detected during clinical validation:\n")
            append(defects.joinToString("\n") { "- $it" })
            append("\n\nRepair rules:\n")
            append("1. Preserve original clinical topic, question intent, reasoningLevel, progressive hints (`hint1`..`hint4`), external evidence metadata, and all retrieved local library citations (source name, page number, chunk ID, guideline tier).\n")
            append("2. Keep local retrieved library sources strictly distinct from live external Google Search grounding. Do NOT fabricate citations, guideline years, page numbers, chapter numbers, or drug doses (write \"year not verified\" or \"not verified [CHECK]\" if uncertain).\n")
            append("3. Ensure `questionLeadIn` is an explicit board-style question matching `questionIntent`, and ensure `stem` ends with that explicit question without revealing the diagnosis or answer letter.\n")
            append("4. Ensure ONLY ONE option (A-E) is best under that exact question wording, OR set `ambiguityStatus` to MULTIPLE_DEFENSIBLE_OPTIONS / AMBIGUOUS and explain parallel clinical actions honestly. Keep options comparable in length/structure without absolute-word clues.\n")
            append("5. Ensure every distractor explains why it is wrong here, why it is tempting, and when it would be correct. Resolve any implausible vital/lab values, acute-vs-chronic timeline conflicts, or 3rd-vs-4th-order complexity mismatches.\n")
            append("6. Ensure progressive hints (`hint1`..`hint4`) escalate gently from key finding -> syndrome/mechanism -> differential/decision principle -> reasoning cue WITHOUT giving away the answer letter, keyed option verbatim text, or diagnosis.\n")
            append("7. Tag every dose, cut-off, and time window as [HIGH], [CHECK], or [CONTESTED]. Never cite UpToDate.\n\n")
            append("ORIGINAL JSON:\n")
            append(originalJson)
        }
    }

    fun buildCaseRepairPrompt(caseText: String, originalJson: String, defects: List<String>): String =
        buildCaseRepairPrompt(
            caseText = caseText,
            originalJson = originalJson,
            defects = defects,
            libraryContext = null,
            guidelineContext = null
        )

    fun buildCaseRepairPrompt(
        caseText: String,
        originalJson: String,
        defects: List<String>,
        libraryContext: String? = null,
        guidelineContext: String? = null,
        externalEvidenceContext: String? = null
    ): String {
        val cleanLibrary = libraryContext?.trim().orEmpty()
        val cleanGuidelines = guidelineContext?.trim().orEmpty()
        val cleanExternal = externalEvidenceContext?.trim().orEmpty()

        return buildString {
            append("Repair ONLY the clinical/structural defects in this Case Analysis JSON object. Return valid JSON matching the exact schema.\n")
            if (cleanGuidelines.isNotEmpty()) {
                append('\n').append(cleanGuidelines).append('\n')
            }
            if (cleanExternal.isNotEmpty()) {
                append("\nRETRIEVED EXTERNAL EVIDENCE (PRESERVE OFFICIAL TITLES, DATES, ACCESS LEVELS & CONFLICTS):\n")
                append(cleanExternal).append('\n')
            }
            if (cleanLibrary.isNotEmpty()) {
                append("\nRETRIEVED LOCAL LIBRARY CONTEXT (PRESERVE SOURCE TITLES, PAGE NUMBERS, CHUNK IDs, AND GUIDELINE TIERS):\n")
                append(cleanLibrary).append('\n')
            }
            append("\nDefects detected during clinical validation:\n")
            append(defects.joinToString("\n") { "- $it" })
            append("\n\nRepair rules:\n")
            append("1. Preserve all relevant clinical details from the submitted case, all optional Step 8 reasoning fields (problemRepresentation, dominantSyndrome, mostLikelyDiagnosisAndCertainty, findingsInterpretation, decisionPoints, monitoringAndEscalation, followUpAndPrevention, learningPoints), external evidence metadata, and retrieved local library citations (source name, page number, chunk ID, guideline tier).\n")
            append("2. Keep local retrieved library sources strictly distinct from live external Google Search grounding. NEVER invent citations, guideline years, vitals, weight, pregnancy status, or lab results absent from the submitted case.\n")
            append("3. Fill all 8 core sections completely without fabricating missing inputs. Do NOT label a patient 'confirmed stable' when vitals are missing — state 'no evidence of instability provided' instead.\n")
            append("4. If input lacks sufficient variables for CTAS/ESI/NEWS2/CURB-65/qSOFA/SOFA, state verbatim: \"${ClinicalAmbiguityEngine.INSUFFICIENT_SEVERITY_STATEMENT}\"\n")
            append("5. Prioritize differential diagnoses (most likely, alternatives, dangerous must-not-miss) with supporting/refuting clues and certainty tier. Never claim a negative screening/low-sensitivity test definitively excludes disease.\n")
            append("6. In emergencies, address immediate stabilization (ABCDE) before routine workup. Tag unverified drug doses/durations [CHECK] and do not cite UpToDate.\n\n")
            append("SUBMITTED CASE:\n")
            append(caseText)
            append("\n\nORIGINAL JSON:\n")
            append(originalJson)
        }
    }

    private fun attachProvenance(
        drillCase: SocraticDrillCase,
        usedFallback: Boolean,
        libraryContext: String?
    ): SocraticDrillCase {
        val librarySources = extractLibraryCitationLabels(libraryContext)
        val effectiveLibraryCount = maxOf(drillCase.librarySourceCount, librarySources.size)
        val existingProv = drillCase.evidenceProvenance
        val baseProvenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = existingProv?.primaryModelName ?: "gemini-4-hydrogen",
            fallbackModelName = existingProv?.fallbackModelName ?: "gemini-3.5-flash-lite",
            usedFallbackModel = usedFallback,
            searchToolAttached = !usedFallback,
            searchInvoked = !usedFallback,
            groundingMetadataReturned = !usedFallback && drillCase.groundingSources.isNotEmpty(),
            externalSources = if (usedFallback) emptyList() else drillCase.groundingSources,
            librarySources = librarySources,
            libraryChunksCount = effectiveLibraryCount,
            structurallyValid = drillCase.ambiguityStatus == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
            clinicallyReviewed = false,
            retrievalUnavailable = existingProv?.externalRetrievalUnavailable ?: false,
            externalReferences = existingProv?.externalReferences.orEmpty(),
            claimVerificationSummary = existingProv?.claimVerificationSummary,
            guidelineConflicts = existingProv?.guidelineConflicts.orEmpty(),
            retrievalFromCache = existingProv?.retrievalFromCache ?: false
        )
        val correctness = ClinicalCorrectnessValidator.validateDrillCase(
            drillCase = drillCase.copy(evidenceProvenance = baseProvenance),
            pathway = "socratic_drill"
        )
        val provenance = baseProvenance.copy(clinicalValidationReport = correctness)
        return drillCase.copy(
            groundingSources = provenance.externalSources,
            evidenceProvenance = provenance
        )
    }

    private fun attachCaseProvenance(
        report: CaseAnalysisReport,
        usedFallback: Boolean,
        libraryContext: String?,
        caseText: String = ""
    ): CaseAnalysisReport {
        val librarySources = extractLibraryCitationLabels(libraryContext)
        val effectiveLibraryCount = maxOf(report.librarySourceCount, librarySources.size)
        val existingProv = report.evidenceProvenance
        val baseProvenance = EvidenceProvenanceResolver.resolve(
            primaryModelName = existingProv?.primaryModelName ?: "gemini-4-hydrogen",
            fallbackModelName = existingProv?.fallbackModelName ?: "gemini-3.5-flash-lite",
            usedFallbackModel = usedFallback,
            searchToolAttached = !usedFallback,
            searchInvoked = !usedFallback,
            groundingMetadataReturned = !usedFallback && report.groundingSources.isNotEmpty(),
            externalSources = if (usedFallback) emptyList() else report.groundingSources,
            librarySources = librarySources,
            libraryChunksCount = effectiveLibraryCount,
            structurallyValid = report.validationWarnings.none { it.startsWith("Missing ") },
            clinicallyReviewed = false,
            retrievalUnavailable = existingProv?.externalRetrievalUnavailable ?: false,
            externalReferences = existingProv?.externalReferences.orEmpty(),
            claimVerificationSummary = existingProv?.claimVerificationSummary,
            guidelineConflicts = existingProv?.guidelineConflicts.orEmpty(),
            retrievalFromCache = existingProv?.retrievalFromCache ?: false
        )
        val correctness = ClinicalCorrectnessValidator.validateCaseAnalysis(
            caseInput = caseText.ifBlank { report.history },
            severityText = report.severityClassification,
            managementText = report.managementPhasesWithTimeTargets,
            fullOutputText = report.toCopyableText(),
            provenance = baseProvenance,
            pathway = "case_analysis",
            differentialText = report.differential
        )
        val provenance = baseProvenance.copy(clinicalValidationReport = correctness)
        return report.copy(
            groundingSources = provenance.externalSources,
            evidenceProvenance = provenance
        )
    }

    private fun extractLibraryCitationLabels(libraryContext: String?): List<String> {
        if (libraryContext.isNullOrBlank()) return emptyList()
        val headerRegex = Regex("""\[Chunk ID:\s*\d+\s*\|\s*Source ID:\s*[^|]+\|\s*Source:\s*([^|]+)\|\s*Page:\s*(\d+)""")
        return headerRegex.findAll(libraryContext)
            .map { match ->
                val src = match.groupValues[1].trim()
                val page = match.groupValues[2].trim()
                "$src · p. $page"
            }
            .distinct()
            .toList()
    }

    private fun annotateFallbackIfNeeded(drillCase: SocraticDrillCase): SocraticDrillCase {
        if (!drillCase.isGroundingFallback) return drillCase
        val fallbackNotice = "Search grounding unavailable — verify recent guideline updates, drug doses, and thresholds [CHECK]. Live guidelines were NOT checked."
        val updatedSource = if (drillCase.guidelineSource.contains("verify", ignoreCase = true)) {
            drillCase.guidelineSource
        } else {
            listOf(drillCase.guidelineSource, "Live search unavailable — verify guideline & year")
                .filter { it.isNotBlank() }
                .joinToString(" | ")
        }
        return drillCase.copy(
            guidelineSource = updatedSource,
            ambiguityReason = listOf(drillCase.ambiguityReason, fallbackNotice)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" "),
            ambiguityStatus = if (drillCase.ambiguityStatus == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION
            } else {
                drillCase.ambiguityStatus
            },
            isClinicallyVerified = false
        )
    }

    private fun annotateCaseFallbackIfNeeded(report: CaseAnalysisReport): CaseAnalysisReport {
        if (!report.isGroundingFallback) return report
        val updatedNotes = listOf(
            report.guidelineNotes,
            "Live search grounding was unavailable; recommendations reflect established baseline clinical knowledge and must be verified against current WHO / international specialty-society guidelines (and local adaptation guidance where applicable) [CHECK]."
        ).filter { it.isNotBlank() }.distinct().joinToString(" ")
        return report.copy(guidelineNotes = updatedNotes)
    }
}
