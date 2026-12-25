package com.example

import com.example.data.model.BATCH_ACUITY_CYCLE
import com.example.data.model.BATCH_ANGLE_CYCLE
import com.example.data.model.BatchGenerationPlanner
import com.example.data.model.EMERGENT_LEAF_IDS
import com.example.data.model.TopicLeaf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchAcuitySkewTest {

    private fun leaf(id: String, track: String = "internal_medicine", target: Int = 6) = TopicLeaf(
        leafId = id,
        name = id,
        specialtyTrack = track,
        examFamilies = listOf("ERMP_2027", "USMLE_3"),
        newItemsTarget = target
    )

    @Test
    fun `over 100 slots emergent is at most 15 percent and urgent at most 25 percent with no adjacent emergent`() {
        val slots100 = List(100) { idx -> BATCH_ACUITY_CYCLE[idx % BATCH_ACUITY_CYCLE.size] }
        val emergentCount = slots100.count { it == "emergent" }
        val urgentCount = slots100.count { it == "urgent" }
        val routineCount = slots100.count { it == "routine" }

        assertEquals(20, BATCH_ACUITY_CYCLE.size)
        assertEquals(15, emergentCount)
        assertEquals(25, urgentCount)
        assertEquals(60, routineCount)
        assertTrue(emergentCount <= 15)
        assertTrue(urgentCount <= 25)
        for (i in 0 until slots100.lastIndex) {
            assertFalse(
                "Adjacent emergent slots at ${i + 1} and ${i + 2}",
                slots100[i] == "emergent" && slots100[i + 1] == "emergent"
            )
        }
    }

    @Test
    fun `routine and urgent slots never receive emergent leaves and emergent slots never receive non-emergent leaves`() {
        val leaves = listOf(
            leaf("im-cardio-stemi", target = 4),
            leaf("im-id-septic-shock", target = 4),
            leaf("im-cardio-afib", target = 4),
            leaf("im-pulm-copd", target = 4),
            leaf("im-endo-thyroid", target = 4),
            leaf("im-gi-gerd", target = 4),
            leaf("im-rheum-sle", target = 4),
            leaf("im-neph-ckd-dialysis", target = 4)
        )

        val plan = BatchGenerationPlanner.planBatchSlots(
            leaves = leaves,
            existingLeafRows = emptyList(),
            specialtyTrack = "internal_medicine",
            requestedCount = 14
        )

        assertEquals(14, plan.slots.size)
        assertTrue(plan.unfilledSlots.isEmpty())
        for (slot in plan.slots) {
            if (slot.acuity == "emergent") {
                assertTrue(
                    "Emergent slot ${slot.slotNumberInBatch} got non-emergent leaf ${slot.leaf.leafId}",
                    slot.leaf.leafId in EMERGENT_LEAF_IDS
                )
            } else {
                assertFalse(
                    "Non-emergent slot ${slot.slotNumberInBatch} (${slot.acuity}) got emergent leaf ${slot.leaf.leafId}",
                    slot.leaf.leafId in EMERGENT_LEAF_IDS
                )
            }
        }
    }

    @Test
    fun `when no eligible leaf exists slots remain empty and are reported`() {
        val emergentOnlyLeaves = listOf(
            leaf("im-cardio-stemi", target = 4),
            leaf("im-id-septic-shock", target = 4)
        )

        val plan = BatchGenerationPlanner.planBatchSlots(
            leaves = emergentOnlyLeaves,
            existingLeafRows = emptyList(),
            specialtyTrack = "internal_medicine",
            requestedCount = 14
        )

        assertEquals(2, plan.slots.size)
        assertTrue(plan.slots.all { it.acuity == "emergent" && it.leaf.leafId in EMERGENT_LEAF_IDS })
        assertEquals(12, plan.unfilledSlots.size)
        assertTrue(plan.unfilledSlots.all { it.acuity != "emergent" && it.reason.contains("No eligible non-emergent leaf") })

        val nonEmergentOnlyLeaves = listOf(
            leaf("im-cardio-afib", target = 4),
            leaf("im-pulm-copd", target = 4),
            leaf("im-endo-thyroid", target = 4)
        )

        val plan2 = BatchGenerationPlanner.planBatchSlots(
            leaves = nonEmergentOnlyLeaves,
            existingLeafRows = emptyList(),
            specialtyTrack = "internal_medicine",
            requestedCount = 6
        )
        assertEquals(5, plan2.slots.size)
        assertEquals(1, plan2.unfilledSlots.size)
        assertEquals(5, plan2.unfilledSlots.single().slotNumberInBatch)
        assertEquals("emergent", plan2.unfilledSlots.single().acuity)
        assertTrue(plan2.unfilledSlots.single().reason.contains("No eligible emergent leaf"))

        val selected = BatchGenerationPlanner.selectBatchSlots(
            leaves = nonEmergentOnlyLeaves,
            existingLeafRows = emptyList(),
            specialtyTrack = "internal_medicine",
            requestedCount = 6
        )
        assertEquals(5, selected.size)
        assertEquals(1, BatchGenerationPlanner.lastUnfilledSlots.size)
    }

    @Test
    fun `angle rotates across slots in declared order`() {
        val leaves = listOf(
            leaf("im-cardio-stemi", target = 4),
            leaf("im-id-septic-shock", target = 4),
            leaf("im-cardio-afib", target = 4),
            leaf("im-pulm-copd", target = 4),
            leaf("im-endo-thyroid", target = 4),
            leaf("im-gi-gerd", target = 4),
            leaf("im-rheum-sle", target = 4),
            leaf("im-neph-ckd-dialysis", target = 4)
        )

        val plan = BatchGenerationPlanner.planBatchSlots(
            leaves = leaves,
            existingLeafRows = emptyList(),
            specialtyTrack = "internal_medicine",
            requestedCount = 14
        )

        assertEquals(14, plan.slots.size)
        for (slot in plan.slots) {
            val expectedAngle = BATCH_ANGLE_CYCLE[(slot.slotNumberInBatch - 1) % BATCH_ANGLE_CYCLE.size]
            assertEquals(expectedAngle, slot.angle)
        }
        assertEquals(BATCH_ANGLE_CYCLE.toSet(), plan.slots.map { it.angle }.toSet())
    }
}
