package com.example.srs

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure Kotlin implementation of the FSRS v6 (Free Spaced Repetition Scheduler v6) memory model.
 *
 * Holds stability (S), difficulty (D), and retrievability (R), and schedules reviews for
 * Again, Hard, Good, and Easy with a default target retention of 0.90.
 *
 * Parameter source: FSRS v6 reference implementation (open-spaced-repetition/awesome-fsrs,
 * checked in this session), parameters as published; verify before relying.
 */
class FsrsV6Scheduler(
    weights: DoubleArray = FSRS_V6_DEFAULT_PARAMETERS
) : ReviewScheduler {

    init {
        require(weights.size == PARAMETER_COUNT) {
            "FSRS v6 requires exactly $PARAMETER_COUNT parameters, got ${weights.size}."
        }
    }

    private val w: DoubleArray = weights.copyOf()
    private val decay: Double = -w[20]
    private val factor: Double = 0.9.pow(-1.0 / w[20]) - 1.0

    override val mode: ReviewSchedulerMode = ReviewSchedulerMode.FSRS_V6

    fun retrievability(elapsedDays: Double, stability: Double): Double {
        if (stability <= 0.0) return 0.0
        if (elapsedDays <= 0.0) return 1.0
        return (1.0 + factor * (elapsedDays / stability)).pow(decay).coerceIn(0.0, 1.0)
    }

    override fun currentRetrievability(state: SrsMemoryState, nowMillis: Long): Double {
        val elapsedDays = ((nowMillis - state.lastReviewAtMillis).coerceAtLeast(0L)).toDouble() /
            MILLIS_PER_DAY.toDouble()
        return retrievability(elapsedDays = elapsedDays, stability = state.stability)
    }

    fun initialStability(grade: ReviewGrade): Double {
        return w[grade.value - 1].coerceAtLeast(STABILITY_MIN)
    }

    fun initialDifficulty(grade: ReviewGrade): Double {
        return (w[4] - exp(w[5] * (grade.value - 1)) + 1.0)
            .coerceIn(DIFFICULTY_MIN, DIFFICULTY_MAX)
    }

    fun nextDifficulty(currentDifficulty: Double, grade: ReviewGrade): Double {
        val clampedD = currentDifficulty.coerceIn(DIFFICULTY_MIN, DIFFICULTY_MAX)
        val deltaD = -w[6] * (grade.value - 3)
        val dPrime = clampedD + deltaD * ((10.0 - clampedD) / 9.0)
        val easyBaseline = initialDifficulty(ReviewGrade.EASY)
        val meanReverted = w[7] * easyBaseline + (1.0 - w[7]) * dPrime
        return meanReverted.coerceIn(DIFFICULTY_MIN, DIFFICULTY_MAX)
    }

    fun shortTermStability(currentStability: Double, grade: ReviewGrade): Double {
        val safeS = currentStability.coerceAtLeast(STABILITY_MIN)
        var sInc = exp(w[17] * (grade.value - 3.0 + w[18])) * safeS.pow(-w[19])
        if (grade.value >= ReviewGrade.GOOD.value) {
            sInc = maxOf(1.0, sInc)
        }
        return (safeS * sInc).coerceAtLeast(STABILITY_MIN)
    }

    fun nextRecallStability(
        currentDifficulty: Double,
        currentStability: Double,
        retrievability: Double,
        grade: ReviewGrade
    ): Double {
        val safeD = currentDifficulty.coerceIn(DIFFICULTY_MIN, DIFFICULTY_MAX)
        val safeS = currentStability.coerceAtLeast(STABILITY_MIN)
        val safeR = retrievability.coerceIn(0.0, 1.0)
        val hardPenalty = if (grade == ReviewGrade.HARD) w[15] else 1.0
        val easyBonus = if (grade == ReviewGrade.EASY) w[16] else 1.0
        val growth = 1.0 + exp(w[8]) *
            (11.0 - safeD) *
            safeS.pow(-w[9]) *
            (exp(w[10] * (1.0 - safeR)) - 1.0) *
            hardPenalty *
            easyBonus
        return (safeS * growth).coerceAtLeast(STABILITY_MIN)
    }

    fun nextForgetStability(
        currentDifficulty: Double,
        currentStability: Double,
        retrievability: Double
    ): Double {
        val safeD = currentDifficulty.coerceIn(DIFFICULTY_MIN, DIFFICULTY_MAX)
        val safeS = currentStability.coerceAtLeast(STABILITY_MIN)
        val safeR = retrievability.coerceIn(0.0, 1.0)
        val postLapse = w[11] *
            safeD.pow(-w[12]) *
            ((safeS + 1.0).pow(w[13]) - 1.0) *
            exp(w[14] * (1.0 - safeR))
        return minOf(postLapse, safeS).coerceAtLeast(STABILITY_MIN)
    }

    fun nextIntervalDays(
        stability: Double,
        targetRetention: Double = DEFAULT_TARGET_RETENTION
    ): Int {
        val safeS = stability.coerceAtLeast(STABILITY_MIN)
        val safeRetention = targetRetention.coerceIn(MIN_TARGET_RETENTION, MAX_TARGET_RETENTION)
        val rawDays = (safeS / factor) * (safeRetention.pow(-1.0 / w[20]) - 1.0)
        return rawDays.roundToInt().coerceIn(1, MAX_INTERVAL_DAYS)
    }

    fun reviewExisting(
        stability: Double,
        difficulty: Double,
        elapsedDays: Double,
        grade: ReviewGrade,
        targetRetention: Double = DEFAULT_TARGET_RETENTION,
        nowMillis: Long = 0L,
        reps: Int = 1,
        lapses: Int = 0
    ): ReviewScheduleResult {
        val safeElapsed = elapsedDays.coerceAtLeast(0.0)
        val rAtReview = retrievability(elapsedDays = safeElapsed, stability = stability)
        val nextD = nextDifficulty(currentDifficulty = difficulty, grade = grade)
        val nextS = if (safeElapsed < 1.0) {
            shortTermStability(currentStability = stability, grade = grade)
        } else if (grade == ReviewGrade.AGAIN) {
            nextForgetStability(
                currentDifficulty = difficulty,
                currentStability = stability,
                retrievability = rAtReview
            )
        } else {
            nextRecallStability(
                currentDifficulty = difficulty,
                currentStability = stability,
                retrievability = rAtReview,
                grade = grade
            )
        }

        val intervalDays = nextIntervalDays(stability = nextS, targetRetention = targetRetention)
        val nextDueMillis = nowMillis + intervalDays.toLong() * MILLIS_PER_DAY
        val nextLapses = if (grade == ReviewGrade.AGAIN) lapses + 1 else lapses

        val nextState = SrsMemoryState(
            stability = nextS,
            difficulty = nextD,
            retrievability = rAtReview,
            lastReviewAtMillis = nowMillis,
            nextDueAtMillis = nextDueMillis,
            intervalDays = intervalDays,
            reps = reps + 1,
            lapses = nextLapses,
            lastGrade = grade.value
        )

        return ReviewScheduleResult(
            mode = mode,
            nextState = nextState,
            intervalDays = intervalDays,
            nextDueAtMillis = nextDueMillis,
            retrievabilityAtReview = rAtReview
        )
    }

    override fun schedule(
        currentState: SrsMemoryState?,
        grade: ReviewGrade,
        nowMillis: Long,
        targetRetention: Double
    ): ReviewScheduleResult {
        if (currentState == null || currentState.reps <= 0 || currentState.stability <= 0.0) {
            val s0 = initialStability(grade)
            val d0 = initialDifficulty(grade)
            val intervalDays = nextIntervalDays(stability = s0, targetRetention = targetRetention)
            val nextDueMillis = nowMillis + intervalDays.toLong() * MILLIS_PER_DAY
            val nextState = SrsMemoryState(
                stability = s0,
                difficulty = d0,
                retrievability = 1.0,
                lastReviewAtMillis = nowMillis,
                nextDueAtMillis = nextDueMillis,
                intervalDays = intervalDays,
                reps = 1,
                lapses = if (grade == ReviewGrade.AGAIN) 1 else 0,
                lastGrade = grade.value
            )
            return ReviewScheduleResult(
                mode = mode,
                nextState = nextState,
                intervalDays = intervalDays,
                nextDueAtMillis = nextDueMillis,
                retrievabilityAtReview = 1.0
            )
        }

        val elapsedDays = ((nowMillis - currentState.lastReviewAtMillis).coerceAtLeast(0L)).toDouble() /
            MILLIS_PER_DAY.toDouble()
        return reviewExisting(
            stability = currentState.stability,
            difficulty = currentState.difficulty,
            elapsedDays = elapsedDays,
            grade = grade,
            targetRetention = targetRetention,
            nowMillis = nowMillis,
            reps = currentState.reps,
            lapses = currentState.lapses
        )
    }

    override fun previewIntervalsDays(
        currentState: SrsMemoryState?,
        nowMillis: Long,
        targetRetention: Double
    ): Map<ReviewGrade, Int> {
        return ReviewGrade.entries.associateWith { grade ->
            schedule(
                currentState = currentState,
                grade = grade,
                nowMillis = nowMillis,
                targetRetention = targetRetention
            ).intervalDays
        }
    }

    companion object {
        const val PARAMETER_COUNT = 21
        const val DEFAULT_TARGET_RETENTION = 0.90
        const val MIN_TARGET_RETENTION = 0.70
        const val MAX_TARGET_RETENTION = 0.99
        const val STABILITY_MIN = 0.01
        const val DIFFICULTY_MIN = 1.0
        const val DIFFICULTY_MAX = 10.0
        const val MAX_INTERVAL_DAYS = 36_500
        const val MILLIS_PER_DAY = 86_400_000L

        /**
         * FSRS v6 parameter source: FSRS v6 reference implementation
         * (open-spaced-repetition/awesome-fsrs, checked in this session),
         * parameters as published; verify before relying.
         */
        val FSRS_V6_DEFAULT_PARAMETERS: DoubleArray = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956,
            6.4133, 0.8334, 3.0194, 0.001,
            1.8722, 0.1666, 0.796, 1.4835,
            0.0614, 0.2629, 1.6483, 0.6014,
            1.8729, 0.5425, 0.0912, 0.0658,
            0.1542
        )
    }
}
