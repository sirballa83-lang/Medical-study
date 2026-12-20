package com.example.data.local

import com.example.data.model.BATCH_GENERATION_DAILY_LIMIT
import com.example.data.model.BATCH_GENERATION_QUOTA_BUCKET
import com.example.data.model.BatchGenerationPlanner
import com.example.data.model.BatchGenerationState
import com.example.data.model.BatchRejectedItem
import com.example.data.model.BatchRunSummary
import com.example.data.model.BatchSlot
import com.example.data.model.TopicLeaf
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class BatchGeneratorCoordinator(
    private val quotaStore: AskQuotaStore,
    private val getAllLeafRows: suspend () -> List<VignetteLeafEntity>,
    private val getSummariesForLeaf: suspend (String) -> List<LeafVignetteSummary>,
    private val saveBatchVignette: suspend (VignetteEntity, VignetteLeafEntity) -> Unit,
    private val onCloudSave: suspend (VignetteEntity) -> Unit,
    private val generateItemJson: suspend (slot: BatchSlot, existingTitles: List<String>) -> String,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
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

    suspend fun runBatch(
        leaves: List<TopicLeaf>,
        specialtyTrack: String,
        requestedCount: Int,
        onProgress: (BatchGenerationState.Running) -> Unit = {}
    ): BatchGenerationState {
        val startMillis = nowProvider()
        val remainingToday = getRemainingBatchesToday(startMillis)
        if (remainingToday <= 0) {
            return BatchGenerationState.Error(
                message = "Daily batch limit reached ($BATCH_GENERATION_DAILY_LIMIT batches per day). Try again tomorrow."
            )
        }

        val allLeafRows = getAllLeafRows()
        val slots = BatchGenerationPlanner.selectBatchSlots(
            leaves = leaves,
            existingLeafRows = allLeafRows,
            specialtyTrack = specialtyTrack,
            requestedCount = requestedCount
        )
        if (slots.isEmpty()) {
            return BatchGenerationState.Error(
                message = "No remaining targets in this specialty"
            )
        }

        quotaStore.recordRequestUsed(
            bucketKey = BATCH_GENERATION_QUOTA_BUCKET,
            dailyLimit = BATCH_GENERATION_DAILY_LIMIT,
            nowMillis = startMillis
        )

        val existingIdsByLeaf = mutableMapOf<String, MutableSet<String>>()
        val existingTitlesByLeaf = mutableMapOf<String, MutableList<String>>()
        val normalizedTitlesByLeaf = mutableMapOf<String, MutableSet<String>>()
        val normalizedStemsByLeaf = mutableMapOf<String, MutableSet<String>>()

        val uniqueLeafIds = slots.map { it.leaf.leafId }.distinct()
        for (leafId in uniqueLeafIds) {
            val summaries = getSummariesForLeaf(leafId)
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
        val rejectedItems = mutableListOf<BatchRejectedItem>()
        val leavesCovered = mutableSetOf<String>()

        for ((index, slot) in slots.withIndex()) {
            val leafId = slot.leaf.leafId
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
                val rawResponse = generateItemJson(slot, existingTitles)

                currentCoroutineContext().ensureActive()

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
                    nowMillis = nowProvider()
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

                val normTitle = BatchGenerationPlanner.normalizeForDuplicateCheck(accepted.vignette.title)
                val normStem = BatchGenerationPlanner.normalizeForDuplicateCheck(accepted.vignette.clinicalVignette)
                val titleSet = normalizedTitlesByLeaf.getOrPut(leafId) { mutableSetOf() }
                val stemSet = normalizedStemsByLeaf.getOrPut(leafId) { mutableSetOf() }
                if (normTitle in titleSet || normStem in stemSet) {
                    rejectedItems.add(
                        BatchRejectedItem(
                            leafId = leafId,
                            itemIndex = slot.slotNumberInBatch,
                            reason = "duplicate scenario"
                        )
                    )
                    continue
                }

                val idSet = existingIdsByLeaf.getOrPut(leafId) { mutableSetOf() }
                val assignedId = BatchGenerationPlanner.nextLeafVignetteId(leafId, idSet)
                val timestamp = nowProvider()
                val vignetteToSave = accepted.vignette.copy(
                    id = assignedId,
                    subjectTrackId = slot.leaf.specialtyTrack,
                    confidenceTag = "CHECK",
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

                currentCoroutineContext().ensureActive()
                saveBatchVignette(vignetteToSave, leafRow)
                onCloudSave(vignetteToSave)

                idSet.add(assignedId)
                titleSet.add(normTitle)
                stemSet.add(normStem)
                existingTitlesByLeaf.getOrPut(leafId) { mutableListOf() }.add(vignetteToSave.title)
                leavesCovered.add(leafId)
                savedCount++
            } catch (_: CancellationException) {
                return BatchGenerationState.Done(
                    BatchRunSummary(
                        savedCount = savedCount,
                        rejectedCount = rejectedItems.size,
                        leavesCovered = leavesCovered.size,
                        rejectedItems = rejectedItems.toList(),
                        stoppedReason = "Cancelled"
                    )
                )
            } catch (e: Exception) {
                val reason = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Network or quota error"
                return BatchGenerationState.Error(
                    message = "Batch stopped after $savedCount saved: $reason",
                    summary = BatchRunSummary(
                        savedCount = savedCount,
                        rejectedCount = rejectedItems.size,
                        leavesCovered = leavesCovered.size,
                        rejectedItems = rejectedItems.toList(),
                        stoppedReason = reason
                    )
                )
            }
        }

        return BatchGenerationState.Done(
            BatchRunSummary(
                savedCount = savedCount,
                rejectedCount = rejectedItems.size,
                leavesCovered = leavesCovered.size,
                rejectedItems = rejectedItems.toList(),
                stoppedReason = null
            )
        )
    }
}
