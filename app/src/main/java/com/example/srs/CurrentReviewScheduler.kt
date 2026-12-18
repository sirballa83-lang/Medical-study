package com.example.srs

class CurrentReviewScheduler : ReviewScheduler {

    override val mode: ReviewSchedulerMode = ReviewSchedulerMode.CURRENT

    override fun schedule(
        currentState: SrsMemoryState?,
        grade: ReviewGrade,
        nowMillis: Long,
        targetRetention: Double
    ): ReviewScheduleResult {
        val mastered = grade == ReviewGrade.GOOD || grade == ReviewGrade.EASY
        return ReviewScheduleResult(
            mode = mode,
            nextState = null,
            intervalDays = 0,
            nextDueAtMillis = 0L,
            retrievabilityAtReview = 1.0,
            markMasteredHint = mastered
        )
    }

    override fun previewIntervalsDays(
        currentState: SrsMemoryState?,
        nowMillis: Long,
        targetRetention: Double
    ): Map<ReviewGrade, Int> = emptyMap()

    override fun currentRetrievability(
        state: SrsMemoryState,
        nowMillis: Long
    ): Double = 1.0
}
