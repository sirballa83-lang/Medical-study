package com.example.data.model

import com.example.data.local.VignetteLeafEntity
import com.example.data.local.VignetteLeafSource

const val BATCH_GENERATION_DAILY_LIMIT = 3
const val BATCH_GENERATION_QUOTA_BUCKET = "batch_generation"
const val BATCH_MIN_COUNT = 2
const val BATCH_MAX_COUNT = 14
const val BATCH_DEFAULT_COUNT = 14
const val BATCH_MAX_ITEMS_PER_LEAF = 2

val BATCH_DIFFICULTY_CYCLE = listOf("L2", "L3", "L3", "L4")
val BATCH_TRAP_CYCLE = listOf(
    "premature_closure",
    "stewardship_violation",
    "contraindicated_rescue",
    "local_vs_global_mismatch",
    "renal_hepatic_dosing"
)
val BATCH_ACUITY_CYCLE = listOf("routine", "urgent", "emergent")

data class TopicLeaf(
    val leafId: String,
    val name: String,
    val specialtyTrack: String,
    val examFamilies: List<String>,
    val newItemsTarget: Int
)

data class BatchSlot(
    val leaf: TopicLeaf,
    val difficultyTier: String,
    val trapClass: String,
    val acuity: String,
    val examFamiliesCsv: String,
    val slotNumberInBatch: Int
)

data class BatchRejectedItem(
    val leafId: String,
    val itemIndex: Int,
    val reason: String
)

data class BatchRunSummary(
    val savedCount: Int,
    val rejectedCount: Int,
    val leavesCovered: Int,
    val rejectedItems: List<BatchRejectedItem>,
    val stoppedReason: String? = null,
    val fallbackCount: Int = 0,
    val groundedItemCount: Int = 0,
    val provenanceSummary: List<String> = emptyList(),
    val warningCount: Int = 0,
    val duplicateCount: Int = 0,
    val nearDuplicateCount: Int = 0,
    val validationWarnings: List<String> = emptyList()
)

sealed interface BatchGenerationState {
    data object Idle : BatchGenerationState
    data class Running(
        val current: Int,
        val total: Int,
        val currentLeafName: String
    ) : BatchGenerationState
    data class Done(val summary: BatchRunSummary) : BatchGenerationState
    data class Error(
        val message: String,
        val summary: BatchRunSummary? = null
    ) : BatchGenerationState
}

object BatchGenerationPlanner {

    private val TRAILING_NUMBER_REGEX = Regex("""-(\d+)$""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun normalizeForDuplicateCheck(text: String): String {
        return text.trim()
            .lowercase()
            .replace(WHITESPACE_REGEX, " ")
    }

    fun selectBatchSlots(
        leaves: List<TopicLeaf>,
        existingLeafRows: List<VignetteLeafEntity>,
        specialtyTrack: String,
        requestedCount: Int
    ): List<BatchSlot> {
        val targetCount = requestedCount.coerceIn(BATCH_MIN_COUNT, BATCH_MAX_COUNT)
        val totalCountByLeaf = existingLeafRows
            .groupingBy { it.leafId }
            .eachCount()
        val batchCountByLeaf = existingLeafRows
            .filter { it.source == VignetteLeafSource.BATCH }
            .groupingBy { it.leafId }
            .eachCount()

        val candidates = leaves
            .filter { it.specialtyTrack == specialtyTrack }
            .mapNotNull { leaf ->
                val batchDone = batchCountByLeaf[leaf.leafId] ?: 0
                val remaining = leaf.newItemsTarget - batchDone
                if (remaining <= 0) {
                    null
                } else {
                    val existingTotal = totalCountByLeaf[leaf.leafId] ?: 0
                    CandidateLeaf(leaf = leaf, existingCount = existingTotal, remaining = remaining)
                }
            }
            .sortedWith(
                compareBy<CandidateLeaf> { it.existingCount }
                    .thenByDescending { it.remaining }
                    .thenBy { it.leaf.leafId }
            )

        val slots = mutableListOf<BatchSlot>()
        for (candidate in candidates) {
            if (slots.size >= targetCount) break
            val allowedForLeaf = minOf(BATCH_MAX_ITEMS_PER_LEAF, candidate.remaining, targetCount - slots.size)
            repeat(allowedForLeaf) {
                val idx = slots.size
                slots.add(
                    BatchSlot(
                        leaf = candidate.leaf,
                        difficultyTier = BATCH_DIFFICULTY_CYCLE[idx % BATCH_DIFFICULTY_CYCLE.size],
                        trapClass = BATCH_TRAP_CYCLE[idx % BATCH_TRAP_CYCLE.size],
                        acuity = BATCH_ACUITY_CYCLE[idx % BATCH_ACUITY_CYCLE.size],
                        examFamiliesCsv = candidate.leaf.examFamilies.joinToString(","),
                        slotNumberInBatch = idx + 1
                    )
                )
            }
        }
        return slots
    }

    fun nextLeafVignetteId(leafId: String, existingIds: Collection<String>): String {
        val prefix = "$leafId-"
        val maxNum = existingIds
            .filter { it.startsWith(prefix) }
            .mapNotNull { id ->
                TRAILING_NUMBER_REGEX.find(id)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
            .maxOrNull() ?: 0
        return "$leafId-${"%04d".format(maxNum + 1)}"
    }

    private data class CandidateLeaf(
        val leaf: TopicLeaf,
        val existingCount: Int,
        val remaining: Int
    )
}
