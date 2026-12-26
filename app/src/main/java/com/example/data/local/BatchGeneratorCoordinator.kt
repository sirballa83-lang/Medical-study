package com.example.data.local

import com.example.data.ai.BatchGeneratedItemResult
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.ai.OptionAuditVerdictInput
import com.example.data.ai.QBankQualityEngine
import com.example.data.model.BATCH_GENERATION_DAILY_LIMIT
import com.example.data.model.BATCH_GENERATION_QUOTA_BUCKET
import com.example.data.model.BatchGenerationPlanner
import com.example.data.model.BatchGenerationState
import com.example.data.model.BatchRejectedItem
import com.example.data.model.BatchRunSummary
import com.example.data.model.BatchSlot
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.TopicLeaf
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator
import com.google.firebase.ai.type.QuotaExceededException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private val HTTP_429_REGEX = Regex("""\b429\b""")
private val QUOTA_MODEL_KEY_REGEX = Regex("""["']?model["']?\s*[:=]\s*["']?([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)
private val QUOTA_GEMINI_MODEL_REGEX = Regex("""\b(gemini-[A-Za-z0-9._-]+)\b""", RegexOption.IGNORE_CASE)
private val QUOTA_RETRY_IN_REGEX = Regex(
    """retry\s+(?:in|after)\s+([0-9]+(?:\.[0-9]+)?\s*(?:ms|s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours))""",
    RegexOption.IGNORE_CASE
)
private val QUOTA_RETRY_DELAY_FIELD_REGEX = Regex(
    """retry[_-]?delay["']?\s*[:={]\s*["']?(?:seconds\s*:\s*)?([0-9]+(?:\.[0-9]+)?\s*(?:ms|s|sec|seconds|m|min|minutes|h|hr|hours)?)""",
    RegexOption.IGNORE_CASE
)
private val QUOTA_RETRY_AFTER_HEADER_REGEX = Regex(
    """retry-after\s*[:=]\s*([0-9]+(?:\.[0-9]+)?(?:\s*(?:s|sec|seconds|m|min|minutes|h|hr|hours))?)""",
    RegexOption.IGNORE_CASE
)
private const val FALLBACK_DRAFT_WARNING = "Fallback model draft: verify before use."

private fun isQuotaError(error: Throwable): Boolean {
    val chain = generateSequence(error) { it.cause }.toList()
    if (chain.any { it is QuotaExceededException }) return true
    val combined = chain.joinToString(" ") { it.message.orEmpty() }
    return combined.contains("exceeded your current quota", ignoreCase = true) ||
        combined.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
        HTTP_429_REGEX.containsMatchIn(combined)
}

private fun extractQuotaModel(error: Throwable): String? {
    val chain = generateSequence(error) { it.cause }.toList()
    for (item in chain) {
        val msg = item.message.orEmpty()
        if (msg.isBlank()) continue
        QUOTA_MODEL_KEY_REGEX.find(msg)?.groupValues?.getOrNull(1)
            ?.trimEnd('.', ',', ';', ':', ')', ']')
            ?.takeIf { it.isNotBlank() }?.let { return it }
        QUOTA_GEMINI_MODEL_REGEX.find(msg)?.groupValues?.getOrNull(1)
            ?.trimEnd('.', ',', ';', ':', ')', ']')
            ?.takeIf { it.isNotBlank() }?.let { return it }
    }
    return null
}

private fun extractQuotaRetryDelay(error: Throwable): String? {
    val chain = generateSequence(error) { it.cause }.toList()
    for (item in chain) {
        val msg = item.message.orEmpty()
        if (msg.isBlank()) continue
        val raw = QUOTA_RETRY_IN_REGEX.find(msg)?.groupValues?.getOrNull(1)
            ?: QUOTA_RETRY_DELAY_FIELD_REGEX.find(msg)?.groupValues?.getOrNull(1)
            ?: QUOTA_RETRY_AFTER_HEADER_REGEX.find(msg)?.groupValues?.getOrNull(1)
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: continue
        return if (trimmed.last().isDigit()) "${trimmed}s" else trimmed
    }
    return null
}

class BatchGeneratorCoordinator(
    private val quotaStore: AskQuotaStore,
    private val getAllLeafRows: suspend () -> List<VignetteLeafEntity>,
    private val getSummariesForLeaf: suspend (String) -> List<LeafVignetteSummary>,
    private val saveBatchVignette: suspend (VignetteEntity, VignetteLeafEntity) -> Unit,
    private val onCloudSave: suspend (VignetteEntity) -> Unit,
    private val generateItemJson: suspend (slot: BatchSlot, existingTitles: List<String>) -> String,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val generateItemWithProvenance: (suspend (slot: BatchSlot, existingTitles: List<String>) -> BatchGeneratedItemResult)? = null,
    private val saveBatchVignetteWithMetadata: (suspend (
        VignetteEntity,
        VignetteLeafEntity,
        VignetteCaseDetailEntity?,
        VignetteCitationAuditEntity?
    ) -> Unit)? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun getRemainingBatchesToday(nowMillis: Long = nowProvider()): Int {
        return quotaStore.getRemainingToday(
            bucketKey = BATCH_GENERATION_QUOTA_BUCKET,
            dailyLimit = BATCH_GENERATION_DAILY_LIMIT,
            nowMillis = nowMillis
        )
    }

    suspend fun resumeBatch(
        leaves: List<TopicLeaf>,
        specialtyTrack: String,
        requestedCount: Int,
        onProgress: (BatchGenerationState.Running) -> Unit = {}
    ): BatchGenerationState {
        return runBatch(
            leaves = leaves,
            specialtyTrack = specialtyTrack,
            requestedCount = requestedCount,
            consumeQuota = false,
            onProgress = onProgress
        )
    }

    suspend fun runBatch(
        leaves: List<TopicLeaf>,
        specialtyTrack: String,
        requestedCount: Int,
        consumeQuota: Boolean = true,
        onProgress: (BatchGenerationState.Running) -> Unit = {}
    ): BatchGenerationState {
        val startMillis = nowProvider()
        if (consumeQuota) {
            val remainingToday = getRemainingBatchesToday(startMillis)
            if (remainingToday <= 0) {
                return BatchGenerationState.Error(
                    message = "Daily batch limit reached ($BATCH_GENERATION_DAILY_LIMIT batches per day). Try again tomorrow."
                )
            }
        }

        val allLeafRows = getAllLeafRows()
        val slots = BatchGenerationPlanner.selectBatchSlots(
            leaves = leaves,
            existingLeafRows = allLeafRows,
            specialtyTrack = specialtyTrack,
            requestedCount = requestedCount
        )
        val unfilledSlots = BatchGenerationPlanner.lastUnfilledSlots.toList()
        val unfilledSummaryText = if (unfilledSlots.isNotEmpty()) {
            val emergentUnfilled = unfilledSlots.count { it.acuity == "emergent" }
            val nonEmergentUnfilled = unfilledSlots.count { it.acuity != "emergent" }
            "Unfilled slots: ${unfilledSlots.size} (emergent: $emergentUnfilled, routine or urgent: $nonEmergentUnfilled). Emergent slots need an emergency leaf in this track. Routine and urgent slots need a non-emergency leaf with remaining capacity."
        } else {
            null
        }
        if (slots.isEmpty()) {
            return if (consumeQuota) {
                BatchGenerationState.Error(
                    message = "No remaining targets in this specialty"
                )
            } else {
                val baseStoppedReason = "All targets in this specialty are already fulfilled"
                BatchGenerationState.Done(
                    BatchRunSummary(
                        savedCount = 0,
                        rejectedCount = 0,
                        leavesCovered = 0,
                        rejectedItems = emptyList(),
                        stoppedReason = if (unfilledSummaryText != null) "$baseStoppedReason; $unfilledSummaryText" else baseStoppedReason,
                        validationWarnings = if (unfilledSummaryText != null) listOf(unfilledSummaryText) else emptyList(),
                        unfilledSlots = unfilledSlots
                    )
                )
            }
        }

        if (consumeQuota) {
            quotaStore.recordRequestUsed(
                bucketKey = BATCH_GENERATION_QUOTA_BUCKET,
                dailyLimit = BATCH_GENERATION_DAILY_LIMIT,
                nowMillis = startMillis
            )
        }

        val existingIdsByLeaf = mutableMapOf<String, MutableSet<String>>()
        val existingTitlesByLeaf = mutableMapOf<String, MutableList<String>>()
        val normalizedTitlesByLeaf = mutableMapOf<String, MutableSet<String>>()
        val normalizedStemsByLeaf = mutableMapOf<String, MutableSet<String>>()
        val summariesByLeaf = mutableMapOf<String, List<LeafVignetteSummary>>()
        val currentBatchCandidates = mutableListOf<QBankQualityEngine.BatchItemCandidate>()

        val uniqueLeafIds = (slots.map { it.leaf.leafId } + leaves.filter { it.specialtyTrack == specialtyTrack }.map { it.leafId }).distinct()
        for (leafId in uniqueLeafIds) {
            val summaries = getSummariesForLeaf(leafId)
            summariesByLeaf[leafId] = summaries
            existingIdsByLeaf[leafId] = summaries.mapTo(mutableSetOf()) { it.vignetteId }
            existingTitlesByLeaf[leafId] = summaries.mapTo(mutableListOf()) { it.title }
            normalizedTitlesByLeaf[leafId] = summaries.mapTo(mutableSetOf()) {
                BatchGenerationPlanner.normalizeForDuplicateCheck(it.title)
            }
            normalizedStemsByLeaf[leafId] = summaries.mapTo(mutableSetOf()) {
                BatchGenerationPlanner.normalizeForDuplicateCheck(it.clinicalVignette)
            }
        }

        var savedCount = 0
        var fallbackCount = 0
        var groundedItemCount = 0
        var warningCount = 0
        var duplicateCount = 0
        var nearDuplicateCount = 0
        val collectedValidationWarnings = mutableListOf<String>()
        val fallbackDraftTitles = mutableListOf<String>()
        val timedOutTitles = mutableListOf<String>()
        var lastSeenModelName: String? = null
        val provenanceCounts = linkedMapOf<String, Int>()
        val rejectedItems = mutableListOf<BatchRejectedItem>()
        val leavesCovered = mutableSetOf<String>()

        for ((index, slot) in slots.withIndex()) {
            val leafId = slot.leaf.leafId
            // Outer try catches CancellationException including TimeoutCancellationException rethrown when the batch job is cancelled.
            try {
            try {
                currentCoroutineContext().ensureActive()
                onProgress(
                    BatchGenerationState.Running(
                        current = index + 1,
                        total = slots.size,
                        currentLeafName = slot.leaf.name
                    )
                )

                val existingTitles = existingTitlesByLeaf[leafId].orEmpty()
                val generatedItem = generateItemWithProvenance?.invoke(slot, existingTitles)
                    ?: BatchGeneratedItemResult(
                        rawJson = generateItemJson(slot, existingTitles),
                        groundingSources = emptyList(),
                        usedFallbackModel = false,
                        primaryModelName = "batch-generator",
                        activeModelName = "batch-generator",
                        searchToolAttached = false,
                        groundingMetadataReturned = false
                    )
                val rawResponse = generatedItem.rawJson
                val itemProvenance = generatedItem.provenance
                if (itemProvenance.activeModelName.isNotBlank() && itemProvenance.activeModelName != "batch-generator") {
                    lastSeenModelName = itemProvenance.activeModelName
                }

                currentCoroutineContext().ensureActive()

                if (generateItemWithProvenance != null) {
                    val correctnessReport = itemProvenance.clinicalValidationReport
                    if (correctnessReport == null) {
                        // Fallback items are saved as drafts, not rejected when a synthetic provenance lacks a validation report.
                        if (!itemProvenance.usedFallbackModel) {
                            warningCount++
                            val reason = "correctness check failed: null result"
                            collectedValidationWarnings.add(reason)
                            rejectedItems.add(
                                BatchRejectedItem(
                                    leafId = leafId,
                                    itemIndex = slot.slotNumberInBatch,
                                    reason = reason
                                )
                            )
                            continue
                        }
                    } else {
                        val failedFinding = correctnessReport.findings.firstOrNull {
                            it.code == "CORRECTNESS_CHECK_FAILED"
                        }
                        val failedByChip = correctnessReport.summaryChips.any {
                            it.equals("correctness check failed", ignoreCase = true)
                        }
                        if (failedFinding != null || failedByChip) {
                            warningCount++
                            val reason = failedFinding?.detail?.takeIf { it.isNotBlank() } ?: "correctness check failed"
                            collectedValidationWarnings.add(reason)
                            rejectedItems.add(
                                BatchRejectedItem(
                                    leafId = leafId,
                                    itemIndex = slot.slotNumberInBatch,
                                    reason = reason
                                )
                            )
                            continue
                        }
                    }
                }

                val jsonObj = try {
                    json.parseToJsonElement(rawResponse.trim()) as? JsonObject
                } catch (_: Exception) {
                    null
                }
                if (jsonObj == null) {
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = "parse error"
                        )
                    )
                    continue
                }

                val adapted = VignetteImportAdapter.adaptBatch("[$jsonObj]")
                val validated = VignetteValidator.validateBatch(
                    fileName = "batch_$leafId.json",
                    adaptedBatch = adapted,
                    nowMillis = nowProvider(),
                    requireExplicitQuestionLeadIn = true
                )
                if (validated.fatalError != null) {
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = validated.fatalError
                        )
                    )
                    continue
                }
                val accepted = validated.accepted.firstOrNull()
                if (accepted == null) {
                    val reason = validated.rejected.firstOrNull()?.reasons
                        ?.joinToString("; ")
                        ?.ifBlank { "validation failed" }
                        ?: "validation failed"
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = reason
                        )
                    )
                    continue
                }

                validated.citationWarnings.forEach { cw ->
                    warningCount++
                    collectedValidationWarnings.add("${cw.questionId}: ${cw.summary}")
                }

                val normTitle = BatchGenerationPlanner.normalizeForDuplicateCheck(accepted.vignette.title)
                val normStem = BatchGenerationPlanner.normalizeForDuplicateCheck(accepted.vignette.clinicalVignette)
                val titleSet = normalizedTitlesByLeaf.getOrPut(leafId) { mutableSetOf() }
                val stemSet = normalizedStemsByLeaf.getOrPut(leafId) { mutableSetOf() }
                if (normTitle in titleSet || normStem in stemSet) {
                    duplicateCount++
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = "duplicate scenario"
                        )
                    )
                    continue
                }

                val summariesForLeaf = summariesByLeaf[leafId].orEmpty()
                val duplicateMatch = QBankQualityEngine.checkDuplicateAgainstExisting(
                    candidateTitle = accepted.vignette.title,
                    candidateStem = accepted.vignette.clinicalVignette,
                    existingSummaries = summariesForLeaf,
                    similarityThreshold = 0.70
                )
                if (duplicateMatch != null) {
                    if (duplicateMatch.isExact) duplicateCount++ else nearDuplicateCount++
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = duplicateMatch.reason
                        )
                    )
                    continue
                }

                // Cross-leaf duplicate check across all other leaves loaded in this batch run
                val otherLeafSummaries = summariesByLeaf.filterKeys { it != leafId }.values.flatten()
                val crossLeafMatch = QBankQualityEngine.checkCrossLeafDuplicate(
                    candidateTitle = accepted.vignette.title,
                    candidateStem = accepted.vignette.clinicalVignette,
                    otherLeafSummaries = otherLeafSummaries,
                    crossLeafThreshold = 0.75
                )
                if (crossLeafMatch != null) {
                    if (crossLeafMatch.isExact) duplicateCount++ else nearDuplicateCount++
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = "Cross-leaf duplicate: ${crossLeafMatch.reason}"
                        )
                    )
                    continue
                }

                val withinBatchMatch = currentBatchCandidates.firstOrNull { prior ->
                    QBankQualityEngine.isNearDuplicate(prior.stem, accepted.vignette.clinicalVignette, 0.70) ||
                        QBankQualityEngine.isExactDuplicate(prior.title, accepted.vignette.title)
                }
                if (withinBatchMatch != null) {
                    duplicateCount++
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = "duplicate scenario within current batch (matches slot ${withinBatchMatch.itemIndex})"
                        )
                    )
                    continue
                }

                val optionsList = listOf(
                    "A" to accepted.vignette.optionA,
                    "B" to accepted.vignette.optionB,
                    "C" to accepted.vignette.optionC,
                    "D" to accepted.vignette.optionD,
                    "E" to accepted.vignette.optionE
                )
                val diversity = QBankQualityEngine.evaluateOptionDiversity(optionsList)
                if (!diversity.isValid) {
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = diversity.issues.joinToString("; ")
                        )
                    )
                    continue
                }

                // Answer-key integrity verification in production save path
                val parsedOptionAudits = try {
                    CaseDetailJsonCodec.parseOptionAnalysis(accepted.detail.optionAnalysisJson)
                        .map { OptionAuditVerdictInput(it.optionLetter, it.verdict, it.reason) }
                } catch (_: Exception) {
                    emptyList()
                }
                val keyAudit = QBankQualityEngine.validateAnswerKeyIntegrity(
                    correctOption = accepted.vignette.correctOption,
                    optionAudits = parsedOptionAudits,
                    explanationText = "${accepted.vignette.phase2DeductiveChain} ${accepted.vignette.phase5SynapseLink}"
                )
                if (!keyAudit.isConsistent) {
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = keyAudit.reason
                        )
                    )
                    continue
                }

                val idSet = existingIdsByLeaf.getOrPut(leafId) { mutableSetOf() }
                val assignedId = BatchGenerationPlanner.nextLeafVignetteId(leafId, idSet)
                val timestamp = nowProvider()
                val provenance = generatedItem.provenance
                val externalSources = if (provenance.usedFallbackModel) emptyList() else provenance.externalSources
                val provenanceTagText = buildString {
                    append("[Provenance: ")
                    append(provenance.provenanceLabel)
                    if (provenance.usedFallbackModel) {
                        append(" — Search grounding unavailable")
                    }
                    append("]")
                }
                val annotatedComparison = listOf(accepted.vignette.ethiopianVsInternational.trim(), provenanceTagText)
                    .filter { it.isNotBlank() }
                    .joinToString(" | ")
                val vignetteToSave = accepted.vignette.copy(
                    id = assignedId,
                    subjectTrackId = slot.leaf.specialtyTrack,
                    confidenceTag = "CHECK",
                    ethiopianVsInternational = annotatedComparison,
                    isAiGenerated = true,
                    createdAt = timestamp
                )
                val leafRow = VignetteLeafEntity(
                    vignetteId = assignedId,
                    leafId = leafId,
                    difficultyTier = slot.difficultyTier,
                    trapClass = slot.trapClass,
                    acuity = slot.acuity,
                    examFamilies = slot.examFamiliesCsv,
                    source = VignetteLeafSource.BATCH,
                    createdAt = timestamp
                )
                val detailToSave = accepted.detail.copy(
                    vignetteId = assignedId,
                    status = VignetteCaseDetailStatus.DRAFT,
                    sourceFile = "batch_ai:$leafId | ${provenance.provenanceLabel} | model=${provenance.activeModelName}",
                    verifiedBy = "",
                    verifiedOn = 0L
                )
                val existingFlagged = accepted.citationAudit
                    ?.let { CaseDetailJsonCodec.parseStringList(it.flaggedCitationsJson) }
                    .orEmpty()
                val auditEntries = buildList {
                    addAll(existingFlagged)
                    add("provenance:${provenance.provenanceLabel}")
                    add("model:${provenance.activeModelName}")
                    if (provenance.usedFallbackModel) {
                        add(FALLBACK_DRAFT_WARNING)
                    }
                    externalSources.forEach { src -> add("source:$src") }
                    provenance.externalReferences.take(5).forEach { ref ->
                        add("ref:${ref.toDisplayCitation()}")
                    }
                    provenance.guidelineConflicts.forEach { conflict ->
                        add("conflict:${conflict.topicCue} (${conflict.sourceATitle} vs ${conflict.sourceBTitle})")
                    }
                    provenance.claimVerificationSummary?.let { summary ->
                        if (summary.summaryNote.isNotBlank()) {
                            add("claim_check:${summary.summaryNote}")
                        }
                    }
                    if (provenance.snippetOnlyWarning) {
                        add("access_warning:Snippet or metadata only — full guideline NOT reviewed")
                    }
                    provenance.clinicalValidationReport?.toAuditEntries()?.forEach { add(it) }
                }.distinct()
                val conflictSuffix = if (provenance.guidelineConflicts.isNotEmpty()) {
                    " ${provenance.guidelineConflicts.size} guideline conflict(s) flagged."
                } else {
                    ""
                }
                val auditSummary = when {
                    provenance.usedFallbackModel ->
                        "Fallback model (${provenance.activeModelName}) generated draft without live Google Search grounding; guideline dates, citations, and doses require primary verification.$conflictSuffix"
                    externalSources.isNotEmpty() || provenance.externalReferences.isNotEmpty() ->
                        "Retrieved ${provenance.externalReferences.size.coerceAtLeast(externalSources.size)} reference(s); clinical accuracy and citations remain unverified until clinician review.$conflictSuffix"
                    else ->
                        "Model-only draft without external grounding; clinical accuracy and citations remain unverified until clinician review.$conflictSuffix"
                }
                val auditToSave = VignetteCitationAuditEntity(
                    vignetteId = assignedId,
                    citationStatus = VignetteCitationAuditStatus.UNVERIFIED_CITATION,
                    flaggedCitationsJson = CaseDetailJsonCodec.encodeStringList(auditEntries),
                    summary = auditSummary,
                    auditedAt = timestamp
                )

                currentCoroutineContext().ensureActive()
                if (saveBatchVignetteWithMetadata != null) {
                    saveBatchVignetteWithMetadata.invoke(vignetteToSave, leafRow, detailToSave, auditToSave)
                } else {
                    saveBatchVignette(vignetteToSave, leafRow)
                }

                idSet.add(assignedId)
                titleSet.add(normTitle)
                stemSet.add(normStem)
                existingTitlesByLeaf.getOrPut(leafId) { mutableListOf() }.add(vignetteToSave.title)
                leavesCovered.add(leafId)
                savedCount++
                currentBatchCandidates.add(
                    QBankQualityEngine.BatchItemCandidate(
                        itemIndex = slot.slotNumberInBatch,
                        leafId = leafId,
                        title = vignetteToSave.title,
                        stem = vignetteToSave.clinicalVignette
                    )
                )

                try {
                    onCloudSave(vignetteToSave)
                } catch (cloudEx: Exception) {
                    warningCount++
                    collectedValidationWarnings.add("Cloud save warning for $assignedId: ${cloudEx.localizedMessage ?: "Cloud sync failed"}")
                }

                if (provenance.usedFallbackModel) {
                    fallbackCount++
                    fallbackDraftTitles.add(vignetteToSave.title)
                    warningCount++
                    collectedValidationWarnings.add(FALLBACK_DRAFT_WARNING)
                } else if (provenance.provenanceStatus == EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED ||
                    provenance.provenanceStatus == EvidenceProvenanceStatus.LIBRARY_AND_GOOGLE_SEARCH
                ) {
                    groundedItemCount++
                }
                provenanceCounts[provenance.provenanceLabel] =
                    (provenanceCounts[provenance.provenanceLabel] ?: 0) + 1
            } catch (timeout: TimeoutCancellationException) {
                if (!currentCoroutineContext().isActive) {
                    throw timeout
                }
                val timedOutTitle = "${slot.leaf.name} #${slot.slotNumberInBatch}"
                timedOutTitles.add(timedOutTitle)
                rejectedItems.add(
                    BatchRejectedItem(
                        leafId = leafId,
                        itemIndex = slot.slotNumberInBatch,
                        reason = "timed out: $timedOutTitle"
                    )
                )
                continue
            }
            } catch (_: CancellationException) {
                if (savedCount == 0 && consumeQuota) {
                    quotaStore.refundRequest(
                        bucketKey = BATCH_GENERATION_QUOTA_BUCKET,
                        dailyLimit = BATCH_GENERATION_DAILY_LIMIT,
                        nowMillis = startMillis
                    )
                }
                val fallbackDraftSummaryText = if (fallbackDraftTitles.isNotEmpty()) {
                    "fallback drafts ($fallbackCount): ${fallbackDraftTitles.joinToString(", ")}"
                } else {
                    null
                }
                val timedOutSummaryText = if (timedOutTitles.isNotEmpty()) {
                    "Timed out (${timedOutTitles.size}): ${timedOutTitles.joinToString(", ")}"
                } else {
                    null
                }
                val summaryNotes = listOfNotNull(fallbackDraftSummaryText, timedOutSummaryText, unfilledSummaryText)
                val warningsWithNotes = if (summaryNotes.isNotEmpty()) {
                    (collectedValidationWarnings + summaryNotes).distinct()
                } else {
                    collectedValidationWarnings.distinct()
                }
                return BatchGenerationState.Done(
                    BatchRunSummary(
                        savedCount = savedCount,
                        rejectedCount = rejectedItems.size,
                        leavesCovered = leavesCovered.size,
                        rejectedItems = rejectedItems.toList(),
                        stoppedReason = if (summaryNotes.isNotEmpty()) "Cancelled; ${summaryNotes.joinToString("; ")}" else "Cancelled",
                        fallbackCount = fallbackCount,
                        groundedItemCount = groundedItemCount,
                        provenanceSummary = provenanceCounts.entries.map { "${it.key}: ${it.value}" },
                        warningCount = warningCount,
                        duplicateCount = duplicateCount,
                        nearDuplicateCount = nearDuplicateCount,
                        validationWarnings = warningsWithNotes,
                        unfilledSlots = unfilledSlots
                    )
                )
            } catch (e: Exception) {
                if (savedCount == 0 && consumeQuota) {
                    quotaStore.refundRequest(
                        bucketKey = BATCH_GENERATION_QUOTA_BUCKET,
                        dailyLimit = BATCH_GENERATION_DAILY_LIMIT,
                        nowMillis = startMillis
                    )
                }
                val fallbackDraftSummaryText = if (fallbackDraftTitles.isNotEmpty()) {
                    "fallback drafts ($fallbackCount): ${fallbackDraftTitles.joinToString(", ")}"
                } else {
                    null
                }
                val timedOutSummaryText = if (timedOutTitles.isNotEmpty()) {
                    "Timed out (${timedOutTitles.size}): ${timedOutTitles.joinToString(", ")}"
                } else {
                    null
                }
                val summaryNotes = listOfNotNull(fallbackDraftSummaryText, timedOutSummaryText, unfilledSummaryText)
                if (isQuotaError(e)) {
                    val modelLabel = extractQuotaModel(e) ?: lastSeenModelName ?: "the active model"
                    val retryDelay = extractQuotaRetryDelay(e) ?: "the daily reset"
                    val quotaHeadline = "Stopped: Gemini quota reached for $modelLabel. Retry after $retryDelay."
                    val quotaDetail = "$quotaHeadline Saved: $savedCount, rejected: ${rejectedItems.size}."
                    val quotaStoppedReason = if (summaryNotes.isNotEmpty()) {
                        "$quotaDetail ${summaryNotes.joinToString("; ")}"
                    } else {
                        quotaDetail
                    }
                    return BatchGenerationState.Error(
                        message = quotaHeadline,
                        summary = BatchRunSummary(
                            savedCount = savedCount,
                            rejectedCount = rejectedItems.size,
                            leavesCovered = leavesCovered.size,
                            rejectedItems = rejectedItems.toList(),
                            stoppedReason = quotaStoppedReason,
                            fallbackCount = fallbackCount,
                            groundedItemCount = groundedItemCount,
                            provenanceSummary = provenanceCounts.entries.map { "${it.key}: ${it.value}" },
                            warningCount = warningCount,
                            duplicateCount = duplicateCount,
                            nearDuplicateCount = nearDuplicateCount,
                            validationWarnings = (collectedValidationWarnings + summaryNotes + quotaHeadline).distinct(),
                            unfilledSlots = unfilledSlots
                        )
                    )
                }
                val reason = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Network or quota error"
                val warningsWithNotes = if (summaryNotes.isNotEmpty()) {
                    (collectedValidationWarnings + summaryNotes).distinct()
                } else {
                    collectedValidationWarnings.distinct()
                }
                return BatchGenerationState.Error(
                    message = "Batch stopped after $savedCount saved: $reason",
                    summary = BatchRunSummary(
                        savedCount = savedCount,
                        rejectedCount = rejectedItems.size,
                        leavesCovered = leavesCovered.size,
                        rejectedItems = rejectedItems.toList(),
                        stoppedReason = if (summaryNotes.isNotEmpty()) "$reason; ${summaryNotes.joinToString("; ")}" else reason,
                        fallbackCount = fallbackCount,
                        groundedItemCount = groundedItemCount,
                        provenanceSummary = provenanceCounts.entries.map { "${it.key}: ${it.value}" },
                        warningCount = warningCount,
                        duplicateCount = duplicateCount,
                        nearDuplicateCount = nearDuplicateCount,
                        validationWarnings = warningsWithNotes,
                        unfilledSlots = unfilledSlots
                    )
                )
            }
        }

        val fallbackDraftSummaryText = if (fallbackDraftTitles.isNotEmpty()) {
            "fallback drafts ($fallbackCount): ${fallbackDraftTitles.joinToString(", ")}"
        } else {
            null
        }
        val timedOutSummaryText = if (timedOutTitles.isNotEmpty()) {
            "Timed out (${timedOutTitles.size}): ${timedOutTitles.joinToString(", ")}"
        } else {
            null
        }
        val summaryNotes = listOfNotNull(fallbackDraftSummaryText, timedOutSummaryText, unfilledSummaryText)
        val warningsWithNotes = if (summaryNotes.isNotEmpty()) {
            (collectedValidationWarnings + summaryNotes).distinct()
        } else {
            collectedValidationWarnings.distinct()
        }
        return BatchGenerationState.Done(
            BatchRunSummary(
                savedCount = savedCount,
                rejectedCount = rejectedItems.size,
                leavesCovered = leavesCovered.size,
                rejectedItems = rejectedItems.toList(),
                stoppedReason = summaryNotes.takeIf { it.isNotEmpty() }?.joinToString("; "),
                fallbackCount = fallbackCount,
                groundedItemCount = groundedItemCount,
                provenanceSummary = provenanceCounts.entries.map { "${it.key}: ${it.value}" },
                warningCount = warningCount,
                duplicateCount = duplicateCount,
                nearDuplicateCount = nearDuplicateCount,
                validationWarnings = warningsWithNotes,
                unfilledSlots = unfilledSlots
            )
        )
    }
}
