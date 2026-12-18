package com.example.srs

enum class ReviewSchedulerMode(val label: String) {
    CURRENT("Current"),
    FSRS_V6("FSRS v6");

    companion object {
        fun fromStored(raw: String?): ReviewSchedulerMode {
            return entries.firstOrNull { it.name == raw } ?: CURRENT
        }
    }
}

enum class ReviewGrade(val value: Int, val label: String) {
    AGAIN(1, "Again"),
    HARD(2, "Hard"),
    GOOD(3, "Good"),
    EASY(4, "Easy")
}

data class SrsMemoryState(
    val stability: Double,
    val difficulty: Double,
    val retrievability: Double,
    val lastReviewAtMillis: Long,
    val nextDueAtMillis: Long,
    val intervalDays: Int,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastGrade: Int = ReviewGrade.GOOD.value
)

data class ReviewScheduleResult(
    val mode: ReviewSchedulerMode,
    val nextState: SrsMemoryState?,
    val intervalDays: Int,
    val nextDueAtMillis: Long,
    val retrievabilityAtReview: Double,
    val markMasteredHint: Boolean? = null
)

interface ReviewScheduler {
    val mode: ReviewSchedulerMode

    fun schedule(
        currentState: SrsMemoryState?,
        grade: ReviewGrade,
        nowMillis: Long,
        targetRetention: Double = 0.90
    ): ReviewScheduleResult

    fun previewIntervalsDays(
        currentState: SrsMemoryState?,
        nowMillis: Long,
        targetRetention: Double = 0.90
    ): Map<ReviewGrade, Int>

    fun currentRetrievability(
        state: SrsMemoryState,
        nowMillis: Long
    ): Double
}
