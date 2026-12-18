package com.example.srs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FsrsV6SchedulerTest {

    private val scheduler = FsrsV6Scheduler()

    @Test
    fun `parameter constant contains 21 FSRS v6 weights and default target retention is 0_90`() {
        assertEquals(21, FsrsV6Scheduler.FSRS_V6_DEFAULT_PARAMETERS.size)
        assertEquals(0.90, FsrsV6Scheduler.DEFAULT_TARGET_RETENTION, 1e-9)
    }

    @Test
    fun `retrievability equals 0_90 when elapsed days equals stability`() {
        val stability = 12.5
        val r = scheduler.retrievability(elapsedDays = stability, stability = stability)
        assertEquals(0.90, r, 1e-6)
    }

    @Test
    fun `again lowers stability and increases difficulty while easy raises stability more than good`() {
        val now = 1_700_000_000_000L
        val initialS = 10.0
        val initialD = 5.0
        val elapsedDays = 10.0

        val againResult = scheduler.reviewExisting(
            stability = initialS,
            difficulty = initialD,
            elapsedDays = elapsedDays,
            grade = ReviewGrade.AGAIN,
            nowMillis = now,
            reps = 2,
            lapses = 0
        )
        val hardResult = scheduler.reviewExisting(
            stability = initialS,
            difficulty = initialD,
            elapsedDays = elapsedDays,
            grade = ReviewGrade.HARD,
            nowMillis = now,
            reps = 2,
            lapses = 0
        )
        val goodResult = scheduler.reviewExisting(
            stability = initialS,
            difficulty = initialD,
            elapsedDays = elapsedDays,
            grade = ReviewGrade.GOOD,
            nowMillis = now,
            reps = 2,
            lapses = 0
        )
        val easyResult = scheduler.reviewExisting(
            stability = initialS,
            difficulty = initialD,
            elapsedDays = elapsedDays,
            grade = ReviewGrade.EASY,
            nowMillis = now,
            reps = 2,
            lapses = 0
        )

        val againState = againResult.nextState!!
        val hardState = hardResult.nextState!!
        val goodState = goodResult.nextState!!
        val easyState = easyResult.nextState!!

        assertTrue(againState.stability < initialS)
        assertTrue(againState.difficulty > initialD)
        assertEquals(1, againState.lapses)

        assertTrue(goodState.stability > initialS)
        assertTrue(easyState.stability > goodState.stability)
        assertTrue(hardState.stability < goodState.stability)
        assertTrue(easyState.difficulty < initialD)

        assertTrue(againResult.intervalDays <= hardResult.intervalDays)
        assertTrue(hardResult.intervalDays <= goodResult.intervalDays)
        assertTrue(goodResult.intervalDays <= easyResult.intervalDays)
        assertEquals(
            now + goodResult.intervalDays.toLong() * FsrsV6Scheduler.MILLIS_PER_DAY,
            goodResult.nextDueAtMillis
        )
    }

    @Test
    fun `first review initializes stability and difficulty and sets future due date`() {
        val now = 1_700_000_000_000L
        val previews = scheduler.previewIntervalsDays(currentState = null, nowMillis = now)
        assertEquals(4, previews.size)
        assertTrue(previews[ReviewGrade.AGAIN]!! <= previews[ReviewGrade.HARD]!!)
        assertTrue(previews[ReviewGrade.HARD]!! <= previews[ReviewGrade.GOOD]!!)
        assertTrue(previews[ReviewGrade.GOOD]!! <= previews[ReviewGrade.EASY]!!)

        val firstGood = scheduler.schedule(
            currentState = null,
            grade = ReviewGrade.GOOD,
            nowMillis = now
        )
        val next = firstGood.nextState!!
        assertEquals(1, next.reps)
        assertEquals(0, next.lapses)
        assertEquals(FsrsV6Scheduler.FSRS_V6_DEFAULT_PARAMETERS[2], next.stability, 1e-6)
        assertEquals(
            now + firstGood.intervalDays.toLong() * FsrsV6Scheduler.MILLIS_PER_DAY,
            firstGood.nextDueAtMillis
        )
    }

    @Test
    fun `current scheduler preserves legacy behavior without FSRS state`() {
        val current = CurrentReviewScheduler()
        assertEquals(ReviewSchedulerMode.CURRENT, current.mode)
        assertTrue(current.previewIntervalsDays(null, 0L).isEmpty())

        val good = current.schedule(null, ReviewGrade.GOOD, 1_000L)
        assertNull(good.nextState)
        assertEquals(true, good.markMasteredHint)

        val again = current.schedule(null, ReviewGrade.AGAIN, 1_000L)
        assertNull(again.nextState)
        assertEquals(false, again.markMasteredHint)
    }
}
