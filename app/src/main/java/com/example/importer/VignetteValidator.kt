package com.example.importer

import com.example.data.local.AcceptedImportedQuestion
import com.example.data.local.QuestionJsonImporter
import com.example.data.local.QuestionJsonParseResult
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditEntity
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.local.VignetteEntity
import com.example.data.ai.ClinicalAmbiguityEngine
import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.CitationWarningItem
import com.example.data.model.ConfidenceTag
import com.example.data.model.DoseMonitoringSpec
import com.example.data.model.GuidelineMatrixRow
import com.example.data.model.OptionAnalysisItem
import com.example.data.model.QuestionIntent
import com.example.data.model.RejectedQuestionItem
import com.example.data.model.ThreeWayBranch

object VignetteValidator {

    private val FORBIDDEN_BUZZWORD_REGEX = Regex(
        "\\b(classic|classically|textbook|pathognomonic)\\b",
        RegexOption.IGNORE_CASE
    )

    private val UPTODATE_REGEX = Regex(
        "\\buptodate\\b|uptodate\\.com",
        RegexOption.IGNORE_CASE
    )

    private val NUMBER_WITH_UNIT_REGEX = Regex(
        """\b\d+(?:[.,]\d+)?(?:/\d+(?:[.,]\d+)?)?\s*(?:-\s*)?(?:years?-?\s*old|yrs?-?\s*old|months?-?\s*old|weeks?-?\s*old|days?-?\s*old|years?|yrs?|yo|months?|mos?|weeks?|wks?|days?|hours?|hrs?|minutes?|mins?|seconds?|secs?|mm\s*hg|mmhg|bpm|beats/min|breaths/min|/min|°\s*[cf]|%|g/dl|mg/dl|ug/dl|mcg/dl|ng/ml|pg/ml|u/l|iu/l|meq/l|mmol/l|mosm/kg|cells/mm3|/mm3|/ul|kpa|ml/min|ml/kg|mg/kg|kg/m2|l/min|ml|dl|mg|ug|mcg|ng|kg|gm|g|cm|mm|m|l|iu|units?)\b|\b\d+(?:[.,]\d+)?%""",
        RegexOption.IGNORE_CASE
    )

    private val EXPECTED_OPTION_LETTERS = listOf("A", "B", "C", "D", "E")

    private val PAGE_REF_REGEX = Regex(
        """\b(?:p\.?|pp\.?|page|pages)\s*\d+(?:\s*[-–—]\s*\d+)?\b""",
        RegexOption.IGNORE_CASE
    )

    private val CHAPTER_REF_REGEX = Regex(
        """\b(?:ch\.?|chap\.?|chapter)\s*\d+\b""",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_YEAR_REGEX = Regex("""\b(?:19|20)\d{2}\b""")

    private val NOT_VERIFIED_LITERALS = setOf(
        "not verified",
        "not_verified",
        "unverified"
    )

    data class McqValidationReport(
        val isVerified: Boolean,
        val ambiguityStatus: AmbiguityStatus,
        val defects: List<String>,
        val warnings: List<String>,
        val correctnessReport: com.example.data.ai.ClinicalCorrectnessReport? = null
    )

    fun validateBatch(
        fileName: String,
        adaptedBatch: AdaptedBatchResult,
        nowMillis: Long = System.currentTimeMillis(),
        requireExplicitQuestionLeadIn: Boolean = false
    ): QuestionJsonParseResult {
        if (adaptedBatch.fatalError != null) {
            return QuestionJsonParseResult(
                totalItemsInFile = adaptedBatch.totalItemsInFile,
                accepted = emptyList(),
                rejected = emptyList(),
                fatalError = adaptedBatch.fatalError,
                citationWarnings = emptyList()
            )
        }

        val accepted = mutableListOf<AcceptedImportedQuestion>()
        val rejected = mutableListOf<RejectedQuestionItem>()
        val citationWarnings = mutableListOf<CitationWarningItem>()
        val seenIdsInBatch = mutableSetOf<String>()

        for (item in adaptedBatch.items) {
            val reasons = mutableListOf<String>()
            reasons.addAll(item.adapterErrors)

            val subjectTrack = QuestionJsonImporter.resolveSubjectTrack(item.rawSubject)

            if (item.id.isEmpty()) {
                reasons.add("Missing non-empty 'id'.")
            } else if (!seenIdsInBatch.add(item.id)) {
                reasons.add("Duplicate 'id' (${item.id}) within the same JSON batch.")
            }

            if (item.title.isEmpty()) {
                reasons.add("Missing non-empty 'title'.")
            }
            if (subjectTrack == null) {
                reasons.add("Missing or unrecognized 'subject' ('${item.rawSubject}').")
            }

            if (item.stem.isEmpty()) {
                reasons.add("Missing non-empty 'stem'.")
            } else {
                val buzzwords = FORBIDDEN_BUZZWORD_REGEX.findAll(item.stem)
                    .map { it.value.lowercase() }
                    .distinct()
                    .toList()
                if (buzzwords.isNotEmpty()) {
                    reasons.add("Stem contains forbidden buzzword(s): ${buzzwords.joinToString(", ")}.")
                }
                val numberUnitCount = NUMBER_WITH_UNIT_REGEX.findAll(item.stem).count()
                if (numberUnitCount < 3) {
                    reasons.add("Stem must contain at least 3 numbers with clinical/time/age units (found $numberUnitCount).")
                }
                if (requireExplicitQuestionLeadIn) {
                    val leadIn = com.example.data.ai.ClinicalAmbiguityEngine.extractQuestionLeadIn(item.stem)
                    if (leadIn.isBlank()) {
                        reasons.add("Stem must end with an explicit board-style question lead-in.")
                    }
                }
            }

            if (item.correctOption !in EXPECTED_OPTION_LETTERS) {
                reasons.add("'correct' must be one of A, B, C, D, E (found '${item.correctOption}').")
            }

            val optionsList = EXPECTED_OPTION_LETTERS.map { it to item.optionsMap[it].orEmpty().trim() }
            if (optionsList.any { it.second.isEmpty() }) {
                reasons.add("All 5 options A-E must have non-empty text.")
            }
            val normalizedOptions = optionsList.map { it.second.lowercase() }
            if (normalizedOptions.toSet().size < 5 && optionsList.none { it.second.isEmpty() }) {
                reasons.add("Options A-E must be distinct and non-overlapping.")
            }

            if (item.probe.isEmpty()) {
                reasons.add("Missing non-empty 'probe'.")
            }

            if (!item.hasDeductiveChainArray) {
                reasons.add("'deductive_chain' must be a JSON array of 3 to 5 steps.")
            } else {
                item.deductiveChainEmptyIndices.forEach { stepIdx ->
                    reasons.add("'deductive_chain' step $stepIdx is empty.")
                }
                if (item.deductiveChainRawCount !in 3..5) {
                    reasons.add("'deductive_chain' must have 3 to 5 steps (found ${item.deductiveChainRawCount}).")
                }
            }

            val validatedOptionAnalysis = mutableListOf<OptionAnalysisItem>()
            if (!item.hasOptionAnalysisArray) {
                reasons.add("'option_analysis' must be a JSON array of exactly 5 objects.")
            } else {
                if (item.optionAnalysisRawCount != 5) {
                    reasons.add("'option_analysis' must have exactly 5 objects (found ${item.optionAnalysisRawCount}).")
                }
                item.optionAnalysisInvalidIndices.forEach { badIdx ->
                    reasons.add("'option_analysis[$badIdx]' is not a JSON object.")
                }
                val lettersSeen = mutableListOf<String>()
                item.optionAnalysisItems.forEachIndexed { idx, entry ->
                    if (entry.optionLetter !in EXPECTED_OPTION_LETTERS) {
                        reasons.add("'option_analysis[$idx].option_letter' must be A-E (found '${entry.optionLetter}').")
                    } else {
                        lettersSeen.add(entry.optionLetter)
                    }
                    if (entry.verdict.isEmpty()) reasons.add("'option_analysis[$idx].verdict' is missing/empty.")
                    if (entry.reason.isEmpty()) reasons.add("'option_analysis[$idx].reason' is missing/empty.")
                    if (entry.scenarioWhereCorrect.isEmpty()) {
                        reasons.add("'option_analysis[$idx].scenario_where_correct' is missing/empty.")
                    }
                    validatedOptionAnalysis.add(
                        OptionAnalysisItem(
                            optionLetter = entry.optionLetter,
                            verdict = entry.verdict,
                            reason = entry.reason,
                            scenarioWhereCorrect = entry.scenarioWhereCorrect
                        )
                    )
                }
                if (lettersSeen.toSet() != EXPECTED_OPTION_LETTERS.toSet() || lettersSeen.size != 5) {
                    reasons.add("'option_analysis' must cover each option letter A, B, C, D, E exactly once.")
                }
            }

            val threeWay = if (!item.threeWayPresent || item.threeWay == null) {
                reasons.add("Missing 'three_way' object.")
                null
            } else {
                val tw = item.threeWay
                if (tw.initialStep.isEmpty()) reasons.add("'three_way.initial_step' is missing/empty.")
                if (tw.nextBestStep.isEmpty()) reasons.add("'three_way.next_best_step' is missing/empty.")
                if (tw.confirmatoryTest.isEmpty()) reasons.add("'three_way.confirmatory_test' is missing/empty.")
                if (tw.initialStep.isNotEmpty() && tw.nextBestStep.isNotEmpty() && tw.confirmatoryTest.isNotEmpty()) {
                    ThreeWayBranch(
                        initialStep = tw.initialStep,
                        nextBestStep = tw.nextBestStep,
                        confirmatoryTest = tw.confirmatoryTest
                    )
                } else {
                    null
                }
            }

            val guidelineMatrix = mutableListOf<GuidelineMatrixRow>()
            if (!item.hasGuidelineMatrixArray || item.guidelineMatrix.isEmpty()) {
                reasons.add("'guideline_matrix' must be a non-empty JSON array.")
            } else {
                item.guidelineMatrixInvalidIndices.forEach { badIdx ->
                    reasons.add("'guideline_matrix[$badIdx]' is not a JSON object.")
                }
                item.guidelineMatrix.forEachIndexed { idx, row ->
                    if (row.issue.isEmpty()) reasons.add("'guideline_matrix[$idx].issue' is missing/empty.")
                    if (row.ethiopianStg.isEmpty()) reasons.add("'guideline_matrix[$idx].ethiopian_stg_2021' is missing/empty.")
                    if (row.international.isEmpty()) reasons.add("'guideline_matrix[$idx].international' is missing/empty.")
                    if (row.year.isEmpty()) reasons.add("'guideline_matrix[$idx].year' is missing/empty.")
                    if (row.tag.isEmpty()) reasons.add("'guideline_matrix[$idx].tag' is missing/empty.")
                    guidelineMatrix.add(
                        GuidelineMatrixRow(
                            issue = row.issue,
                            ethiopianStg2021 = row.ethiopianStg,
                            international = row.international,
                            year = row.year,
                            tag = row.tag
                        )
                    )
                }
            }

            val doseMonitoring = if (!item.doseMonitoringPresent || item.doseMonitoring == null) {
                reasons.add("Missing 'dose_monitoring' object.")
                null
            } else {
                val dm = item.doseMonitoring
                if (dm.agent.isEmpty()) reasons.add("'dose_monitoring.agent' is missing/empty.")
                if (dm.dose.isEmpty()) reasons.add("'dose_monitoring.dose' is missing/empty.")
                if (dm.route.isEmpty()) reasons.add("'dose_monitoring.route' is missing/empty.")
                if (dm.duration.isEmpty()) reasons.add("'dose_monitoring.duration' is missing/empty.")
                if (dm.monitoring.isEmpty()) reasons.add("'dose_monitoring.monitoring' is missing/empty.")
                if (dm.contraindication.isEmpty()) reasons.add("'dose_monitoring.contraindication' is missing/empty.")
                if (dm.tag.isEmpty()) reasons.add("'dose_monitoring.tag' is missing/empty.")
                if (dm.agent.isNotEmpty() && dm.dose.isNotEmpty() && dm.route.isNotEmpty() &&
                    dm.duration.isNotEmpty() && dm.monitoring.isNotEmpty() &&
                    dm.contraindication.isNotEmpty() && dm.tag.isNotEmpty()
                ) {
                    DoseMonitoringSpec(
                        agent = dm.agent,
                        dose = dm.dose,
                        route = dm.route,
                        duration = dm.duration,
                        monitoring = dm.monitoring,
                        contraindication = dm.contraindication,
                        tag = dm.tag
                    )
                } else {
                    null
                }
            }

            if (item.transferQuestion.isEmpty()) {
                reasons.add("Missing non-empty 'transfer_question'.")
            }
            if (item.pearl.isEmpty()) {
                reasons.add("Missing non-empty 'pearl'.")
            }

            if (UPTODATE_REGEX.containsMatchIn(item.rawItemText)) {
                reasons.add("Item contains forbidden 'UpToDate' reference.")
            }

            if (reasons.isNotEmpty() || subjectTrack == null || threeWay == null || doseMonitoring == null) {
                rejected.add(
                    RejectedQuestionItem(
                        itemIndex = item.itemIndex,
                        questionId = item.id,
                        title = item.title,
                        reasons = reasons.distinct()
                    )
                )
                continue
            }

            val confidenceTag = resolveConfidenceTag(
                explicit = item.explicitConfidenceTag,
                guidelineMatrix = guidelineMatrix,
                doseMonitoring = doseMonitoring
            )
            val ethiopianSummary = guidelineMatrix.joinToString(" | ") {
                "${it.issue}: Ethiopian STG 2021 (${it.ethiopianStg2021}) vs ${it.international} (${it.year}) [${it.tag}]"
            }

            val vignette = VignetteEntity(
                id = item.id,
                subjectTrackId = subjectTrack.id,
                examTracksCsv = item.examTracksCsv,
                confidenceTag = confidenceTag,
                title = item.title,
                clinicalVignette = item.stem,
                optionA = item.optionsMap["A"].orEmpty(),
                optionB = item.optionsMap["B"].orEmpty(),
                optionC = item.optionsMap["C"].orEmpty(),
                optionD = item.optionsMap["D"].orEmpty(),
                optionE = item.optionsMap["E"].orEmpty(),
                correctOption = item.correctOption,
                phase1ProbeHint = item.probe,
                phase2DeductiveChain = item.deductiveChainSteps
                    .mapIndexed { idx, step -> "${idx + 1}. $step" }
                    .joinToString("\n"),
                phase3DistractorAudit = validatedOptionAnalysis.joinToString(";;") { opt ->
                    "${opt.optionLetter}||${opt.verdict}: ${opt.reason} | Correct if: ${opt.scenarioWhereCorrect}"
                },
                phase4RevisionRows = guidelineMatrix.joinToString(";;") { row ->
                    "${row.issue}||${row.international} (${row.year})||${row.ethiopianStg2021} [${row.tag}]"
                },
                ethiopianVsInternational = ethiopianSummary,
                phase5SynapseLink = item.pearl,
                similarConceptFollowup = item.transferQuestion,
                isAiGenerated = false,
                createdAt = nowMillis
            )

            val detail = VignetteCaseDetailEntity(
                vignetteId = item.id,
                status = VignetteCaseDetailStatus.DRAFT,
                sourceFile = fileName,
                sourceItemNo = item.sourceItemNo,
                probe = item.probe,
                deductiveChainJson = CaseDetailJsonCodec.encodeDeductiveChain(item.deductiveChainSteps),
                optionAnalysisJson = CaseDetailJsonCodec.encodeOptionAnalysis(validatedOptionAnalysis),
                threeWayJson = CaseDetailJsonCodec.encodeThreeWay(threeWay),
                guidelineMatrixJson = CaseDetailJsonCodec.encodeGuidelineMatrix(guidelineMatrix),
                doseMonitoringJson = CaseDetailJsonCodec.encodeDoseMonitoring(doseMonitoring),
                transferQuestion = item.transferQuestion,
                pearl = item.pearl,
                verifiedBy = "",
                verifiedOn = 0L
            )

            val baseAudit = auditCitations(
                vignetteId = item.id,
                citationTexts = item.rawCitationTexts,
                nowMillis = nowMillis
            )
            val batchCorrectness = com.example.data.ai.ClinicalCorrectnessValidator.validateMcq(
                stem = item.stem,
                questionLeadIn = ClinicalAmbiguityEngine.extractQuestionLeadIn(item.stem),
                declaredIntent = QuestionIntent.UNSPECIFIED,
                options = EXPECTED_OPTION_LETTERS.map { it to item.optionsMap[it].orEmpty() },
                correctOption = item.correctOption,
                explanationText = item.deductiveChainSteps.joinToString(". ") + ". " + item.pearl,
                doseText = "${doseMonitoring.agent} ${doseMonitoring.dose} ${doseMonitoring.route} ${doseMonitoring.duration} ${doseMonitoring.monitoring}",
                optionAudits = validatedOptionAnalysis.map {
                    com.example.data.ai.OptionAuditVerdictInput(
                        letter = it.optionLetter,
                        verdict = it.verdict,
                        reason = it.reason
                    )
                },
                pathway = "batch_generation"
            )
            val mergedAuditFlags = (CaseDetailJsonCodec.parseStringList(baseAudit.flaggedCitationsJson) +
                batchCorrectness.toAuditEntries()).distinct()
            val audit = baseAudit.copy(
                flaggedCitationsJson = CaseDetailJsonCodec.encodeStringList(mergedAuditFlags)
            )
            if (audit.citationStatus == VignetteCitationAuditStatus.UNVERIFIED_CITATION || batchCorrectness.hasCriticalFindings) {
                citationWarnings.add(
                    CitationWarningItem(
                        questionId = item.id,
                        title = item.title,
                        flaggedCitations = mergedAuditFlags,
                        summary = if (batchCorrectness.answerKeyMismatchDetected) {
                            "Potential answer-key mismatch detected (answer key was NOT auto-changed). ${audit.summary}"
                        } else {
                            audit.summary
                        }
                    )
                )
            }

            accepted.add(
                AcceptedImportedQuestion(
                    vignette = vignette,
                    detail = detail,
                    citationAudit = audit
                )
            )
        }

        return QuestionJsonParseResult(
            totalItemsInFile = adaptedBatch.totalItemsInFile,
            accepted = accepted,
            rejected = rejected,
            citationWarnings = citationWarnings
        )
    }

    fun auditCitations(
        vignetteId: String,
        citationTexts: List<String>,
        nowMillis: Long = System.currentTimeMillis(),
        retrievedSources: List<String> = emptyList()
    ): VignetteCitationAuditEntity {
        val flagged = mutableListOf<String>()
        val nonBlankEntries = citationTexts.map { it.trim() }.filter { it.isNotEmpty() }

        if (nonBlankEntries.isEmpty()) {
            flagged.add("missing_citation (no reference supplied)")
        }

        val normalizedRetrieved = retrievedSources
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        for (entry in nonBlankEntries) {
            val fieldLabel = entry.substringBefore(":", "citation").trim()
            val valuePart = entry.substringAfter(":", entry).trim()
            if (valuePart.isEmpty()) {
                flagged.add("$fieldLabel (empty reference)")
                continue
            }
            if (valuePart.lowercase() in NOT_VERIFIED_LITERALS) {
                flagged.add("$fieldLabel (marked '$valuePart' — primary guideline verification required)")
                continue
            }
            val matches = buildList {
                PAGE_REF_REGEX.findAll(valuePart).forEach { add(it.value.trim()) }
                CHAPTER_REF_REGEX.findAll(valuePart).forEach { add(it.value.trim()) }
                EXPLICIT_YEAR_REGEX.findAll(valuePart).forEach { add(it.value.trim()) }
            }.distinct()

            if (matches.isNotEmpty()) {
                flagged.add("$fieldLabel (${matches.joinToString(", ")})")
            } else {
                val matchedRetrieved = normalizedRetrieved.any { retrieved ->
                    val token = valuePart.lowercase()
                    retrieved.contains(token) || token.contains(retrieved)
                }
                if (!matchedRetrieved) {
                    flagged.add(
                        "$fieldLabel (unverified citation '${valuePart.take(80)}' — existence, metadata, and claim support unchecked)"
                    )
                }
            }
        }

        val distinctFlagged = flagged.distinct()
        val hasVerifiedRetrievedBacking = normalizedRetrieved.isNotEmpty() && distinctFlagged.isEmpty()
        val status = if (hasVerifiedRetrievedBacking) {
            VignetteCitationAuditStatus.VERIFIED
        } else {
            VignetteCitationAuditStatus.UNVERIFIED_CITATION
        }
        val summary = if (status == VignetteCitationAuditStatus.UNVERIFIED_CITATION) {
            "Unverified citation reference(s) — automated import checks formatting only, not guideline existence or claim support: ${distinctFlagged.joinToString("; ")}"
        } else {
            "Citation entries matched retrieved reference metadata; clinician verification recommended before clinical use."
        }

        return VignetteCitationAuditEntity(
            vignetteId = vignetteId,
            citationStatus = status,
            flaggedCitationsJson = CaseDetailJsonCodec.encodeStringList(distinctFlagged),
            summary = summary,
            auditedAt = nowMillis
        )
    }

    fun auditClaimSupport(
        generatedText: String,
        retrievedReferences: List<com.example.data.ai.RetrievedEvidenceReference>,
        scenarioContext: String = ""
    ): com.example.data.ai.ClaimVerificationSummary = com.example.data.ai.ClinicalClaimVerifier.assessOutput(
        generatedText = generatedText,
        references = retrievedReferences,
        scenarioContext = scenarioContext
    )

    fun validateGeneratedVignette(
        vignette: VignetteEntity,
        explicitLeadIn: String = "",
        declaredIntent: QuestionIntent = QuestionIntent.UNSPECIFIED,
        isGroundingFallback: Boolean = false
    ): McqValidationReport {
        val defects = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (vignette.title.isBlank()) defects.add("Missing title.")
        if (vignette.clinicalVignette.isBlank()) defects.add("Missing clinical vignette.")
        val options = listOf(
            "A" to vignette.optionA,
            "B" to vignette.optionB,
            "C" to vignette.optionC,
            "D" to vignette.optionD,
            "E" to vignette.optionE
        )
        if (options.any { it.second.isBlank() }) {
            defects.add("All 5 options A-E must be non-empty.")
        }
        val normalizedOpts = options.map { it.second.trim().lowercase() }
        if (normalizedOpts.toSet().size < 5) {
            defects.add("Options A-E must be distinct and non-overlapping.")
        }
        if (vignette.correctOption !in EXPECTED_OPTION_LETTERS) {
            defects.add("Invalid correctOption '${vignette.correctOption}'.")
        }
        val resolvedLeadIn = ClinicalAmbiguityEngine.extractQuestionLeadIn(vignette.clinicalVignette, explicitLeadIn)
        if (resolvedLeadIn.isBlank()) {
            defects.add("Missing explicit question lead-in in vignette.")
        }
        val buzzwords = FORBIDDEN_BUZZWORD_REGEX.findAll(vignette.clinicalVignette)
            .map { it.value.lowercase() }
            .distinct()
            .toList()
        if (buzzwords.isNotEmpty()) {
            defects.add("Stem contains forbidden buzzword(s): ${buzzwords.joinToString(", ")}.")
        }
        if (vignette.phase2DeductiveChain.isBlank()) {
            defects.add("Missing deductive reasoning chain.")
        }
        val auditEntries = vignette.phase3DistractorAudit
            .split(";;")
            .map { it.trim() }
            .filter { it.contains("||") }
        val auditedLetters = auditEntries.map { it.substringBefore("||").trim().uppercase() }.toSet()
        if (!auditedLetters.containsAll(EXPECTED_OPTION_LETTERS.toSet())) {
            defects.add("Distractor audit must cover every option A-E.")
        }
        if (vignette.ethiopianVsInternational.isBlank()) {
            warnings.add("Missing guideline comparison note.")
        }
        if (UPTODATE_REGEX.containsMatchIn(vignette.ethiopianVsInternational) ||
            UPTODATE_REGEX.containsMatchIn(vignette.phase2DeductiveChain) ||
            UPTODATE_REGEX.containsMatchIn(vignette.phase3DistractorAudit)
        ) {
            defects.add("Contains forbidden UpToDate reference.")
        }

        val inferredIntent = ClinicalAmbiguityEngine.inferIntentFromLeadIn(resolvedLeadIn)
        var status = AmbiguityStatus.VALID_SINGLE_BEST_ANSWER
        if (resolvedLeadIn.isBlank()) {
            status = AmbiguityStatus.INSUFFICIENT_INFORMATION
        } else if (!ClinicalAmbiguityEngine.areIntentsCompatible(inferredIntent, declaredIntent)) {
            warnings.add("Lead-in intent '${inferredIntent.label}' diverges from declared intent '${declaredIntent.label}'.")
            status = AmbiguityStatus.AMBIGUOUS
        }
        if (isGroundingFallback) {
            warnings.add("Generated without live search grounding; verify guideline dates and doses.")
            if (status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER) {
                status = AmbiguityStatus.REQUIRES_GUIDELINE_VERIFICATION
            }
        }

        val parsedAudits = auditEntries.mapNotNull { entry ->
            val letter = entry.substringBefore("||").trim().uppercase()
            val body = entry.substringAfter("||", "").trim()
            if (letter !in EXPECTED_OPTION_LETTERS) return@mapNotNull null
            val verdict = body.substringBefore(":").trim()
            val reason = body.substringAfter(":", "").trim()
            com.example.data.ai.OptionAuditVerdictInput(letter = letter, verdict = verdict, reason = reason)
        }
        val correctness = com.example.data.ai.ClinicalCorrectnessValidator.validateMcq(
            stem = vignette.clinicalVignette,
            questionLeadIn = resolvedLeadIn,
            declaredIntent = declaredIntent,
            options = options,
            correctOption = vignette.correctOption,
            explanationText = "${vignette.phase2DeductiveChain}\n${vignette.phase5SynapseLink}",
            doseText = vignette.ethiopianVsInternational,
            optionAudits = parsedAudits,
            pathway = "vignette_generation"
        )
        val keyAudit = com.example.data.ai.QBankQualityEngine.validateAnswerKeyIntegrity(
            correctOption = vignette.correctOption,
            optionAudits = parsedAudits,
            explanationText = "${vignette.phase2DeductiveChain}\n${vignette.phase5SynapseLink}"
        )
        if (!keyAudit.isConsistent) {
            defects.add("Answer-key integrity conflict: ${keyAudit.reason}")
        }

        correctness.findings.forEach { finding ->
            if (finding.severity == com.example.data.ai.ValidationSeverity.CRITICAL) {
                defects.add("${finding.summaryLabel}: ${finding.detail}")
            } else if (finding.severity == com.example.data.ai.ValidationSeverity.WARNING) {
                warnings.add("${finding.summaryLabel}: ${finding.detail}")
            }
        }

        return McqValidationReport(
            isVerified = defects.isEmpty() && status == AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
            ambiguityStatus = status,
            defects = defects.distinct(),
            warnings = warnings.distinct(),
            correctnessReport = correctness
        )
    }

    private fun resolveConfidenceTag(
        explicit: String,
        guidelineMatrix: List<GuidelineMatrixRow>,
        doseMonitoring: DoseMonitoringSpec
    ): String {
        val normalizedExplicit = explicit.trim().uppercase()
        if (normalizedExplicit.isNotEmpty()) {
            ConfidenceTag.entries.firstOrNull { it.name == normalizedExplicit }?.let { return it.name }
        }
        val tags = guidelineMatrix.map { it.tag.uppercase() } + doseMonitoring.tag.uppercase()
        return when {
            tags.any { it.contains("CONTEST") } -> ConfidenceTag.CONTESTED.name
            tags.any { it.contains("CHECK") } -> ConfidenceTag.CHECK.name
            else -> ConfidenceTag.HIGH.name
        }
    }
}
