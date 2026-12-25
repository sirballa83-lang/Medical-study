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
val BATCH_ACUITY_CYCLE = listOf(
    "routine",
    "urgent",
    "routine",
    "routine",
    "emergent",
    "routine",
    "urgent",
    "routine",
    "routine",
    "urgent",
    "routine",
    "routine",
    "emergent",
    "routine",
    "urgent",
    "routine",
    "routine",
    "emergent",
    "urgent",
    "routine"
)
val BATCH_ANGLE_CYCLE = listOf(
    "diagnostic reasoning",
    "pharmacology or adverse effect",
    "ambulatory follow-up",
    "screening or prevention",
    "ethics or systems",
    "complication"
)
val EMERGENT_LEAF_IDS = setOf(
    // internal_medicine
    "im-cardio-aortic-dissection",
    "im-cardio-hf-acute-pulm-edema",
    "im-cardio-nstemi",
    "im-cardio-stemi",
    "im-cardio-tamponade",
    "im-cardio-svt",
    "im-cardio-vt-torsades",
    "im-cardio-av-blocks",
    "im-cardio-unstable-angina",
    "im-gen-anaphylaxis-allergy",
    "im-gen-non-ed-tox-general",
    "im-id-septic-shock",
    "im-id-sepsis",
    "im-pulm-pe",
    "im-endo-dka",
    "im-endo-hhs",
    "im-gi-ugib",
    "im-neuro-coma",
    "im-neuro-altered-loc",
    "im-neuro-bacterial-meningitis",
    "im-neuro-ich",
    "im-neuro-ischemic-stroke",
    "im-neuro-sah",
    "im-neuro-status-epilepticus",
    "im-neuro-raised-icp-hydroceph",
    "im-neuro-spinal-cord-syndrome",
    // surgery
    "sx-anes-rsi",
    "sx-em-burns",
    "sx-em-drowning",
    "sx-em-electrical-decompression",
    "sx-em-epidural-subdural",
    "sx-em-tbi-sci",
    "sx-em-thoracic-trauma",
    "sx-em-hemorrhagic-shock",
    "sx-em-acls",
    "sx-em-bls",
    "sx-em-triage",
    "sx-em-acute-poisoning",
    "sx-em-envenomation-bites",
    "sx-em-abdominal-trauma",
    "sx-em-pelvic-trauma",
    "sx-em-primary-survey",
    "sx-gi-mesenteric-ischemia",
    "sx-gi-perforated-viscus",
    "sx-gi-volvulus",
    "sx-gi-cholangitis",
    "sx-soft-necrotising-fasciitis",
    "sx-uro-testicular-torsion",
    "sx-vascular-arterial",
    "sx-ortho-compartment-open-fx",
    // gynobs
    "obg-obs-eclampsia-mgso4",
    "obg-obs-pph",
    "obg-obs-placental-abruption",
    "obg-obs-placenta-previa",
    "obg-obs-ectopic",
    "obg-obs-shoulder-dystocia",
    "obg-obs-puerperal-sepsis",
    "obg-obs-preeclampsia-hellp",
    // pediatrics
    "ped-neo-nrp-asphyxia",
    "ped-neo-seizures",
    "ped-neuro-meningitis",
    "ped-tox-poisoning",
    "ped-endo-dka",
    "ped-resp-croup-fb-asthma",
    // ophthalmology
    "oph-chemical-burn",
    "oph-ocular-trauma",
    "oph-acute-glaucoma",
    // ent
    "ent-deep-neck-abscess",
    // dermatology
    "derm-sjs",
    "derm-ten",
    "derm-angioedema",
    // psychiatry
    "psy-delirium-tremens",
    "psy-drug-withdrawal-seizure",
    "psy-suicide-risk",
    // ethics
    "eth-informed-consent-emergency"
)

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
    val slotNumberInBatch: Int,
    val angle: String = ""
)

data class BatchUnfilledSlot(
    val slotNumberInBatch: Int,
    val acuity: String,
    val reason: String
)

data class BatchSlotPlan(
    val slots: List<BatchSlot>,
    val unfilledSlots: List<BatchUnfilledSlot>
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
    val validationWarnings: List<String> = emptyList(),
    val unfilledSlots: List<BatchUnfilledSlot> = emptyList()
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

    @Volatile
    var lastUnfilledSlots: List<BatchUnfilledSlot> = emptyList()
        private set

    fun selectBatchSlots(
        leaves: List<TopicLeaf>,
        existingLeafRows: List<VignetteLeafEntity>,
        specialtyTrack: String,
        requestedCount: Int
    ): List<BatchSlot> {
        val plan = planBatchSlots(
            leaves = leaves,
            existingLeafRows = existingLeafRows,
            specialtyTrack = specialtyTrack,
            requestedCount = requestedCount
        )
        lastUnfilledSlots = plan.unfilledSlots
        return plan.slots
    }

    fun planBatchSlots(
        leaves: List<TopicLeaf>,
        existingLeafRows: List<VignetteLeafEntity>,
        specialtyTrack: String,
        requestedCount: Int
    ): BatchSlotPlan {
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

        val assignedCountByLeaf = mutableMapOf<String, Int>()
        val slots = mutableListOf<BatchSlot>()
        val unfilledSlots = mutableListOf<BatchUnfilledSlot>()

        for (slotIndex in 0 until targetCount) {
            val slotNumber = slotIndex + 1
            val acuity = BATCH_ACUITY_CYCLE[slotIndex % BATCH_ACUITY_CYCLE.size]
            val requiresEmergent = acuity == "emergent"
            val eligibleCandidate = candidates.firstOrNull { candidate ->
                val leafId = candidate.leaf.leafId
                val assignedSoFar = assignedCountByLeaf[leafId] ?: 0
                val capacity = minOf(BATCH_MAX_ITEMS_PER_LEAF, candidate.remaining)
                val hasCapacity = assignedSoFar < capacity
                val isEmergentLeaf = leafId in EMERGENT_LEAF_IDS
                val matchesAcuity = if (requiresEmergent) isEmergentLeaf else !isEmergentLeaf
                hasCapacity && matchesAcuity
            }
            if (eligibleCandidate == null) {
                val reason = if (requiresEmergent) {
                    "No eligible emergent leaf remaining for slot $slotNumber ($acuity)"
                } else {
                    "No eligible non-emergent leaf remaining for slot $slotNumber ($acuity)"
                }
                unfilledSlots.add(
                    BatchUnfilledSlot(
                        slotNumberInBatch = slotNumber,
                        acuity = acuity,
                        reason = reason
                    )
                )
                continue
            }
            val leaf = eligibleCandidate.leaf
            assignedCountByLeaf[leaf.leafId] = (assignedCountByLeaf[leaf.leafId] ?: 0) + 1
            slots.add(
                BatchSlot(
                    leaf = leaf,
                    difficultyTier = BATCH_DIFFICULTY_CYCLE[slotIndex % BATCH_DIFFICULTY_CYCLE.size],
                    trapClass = BATCH_TRAP_CYCLE[slotIndex % BATCH_TRAP_CYCLE.size],
                    acuity = acuity,
                    examFamiliesCsv = leaf.examFamilies.joinToString(","),
                    slotNumberInBatch = slotNumber,
                    angle = BATCH_ANGLE_CYCLE[slotIndex % BATCH_ANGLE_CYCLE.size]
                )
            )
        }
        return BatchSlotPlan(slots = slots, unfilledSlots = unfilledSlots)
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
