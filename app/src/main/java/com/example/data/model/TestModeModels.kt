package com.example.data.model

import androidx.compose.runtime.Immutable
import com.example.data.local.TestBlockEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

enum class QBankSourceFilter(val label: String, val tagKey: String) {
    ALL("All", "all"),
    STEP_3("Step 3 Core", "step3"),
    ERMP_2022("ERMP 2022", "ermp2022"),
    ERMP_2021("ERMP 2021", "ermp2021"),
    ERMP_2020("ERMP 2020", "ermp2020"),
    ERMP_2019("ERMP 2019", "ermp2019"),
    EMLE_2021("EMLE 2021", "emle2021");

    fun matches(vignetteId: String): Boolean = when (this) {
        ALL -> true
        STEP_3 -> !vignetteId.startsWith("ermp_") && !vignetteId.startsWith("emle_2021_")
        ERMP_2022 -> vignetteId.startsWith("ermp_2022_")
        ERMP_2021 -> vignetteId.startsWith("ermp_2021_")
        ERMP_2020 -> vignetteId.startsWith("ermp_2020_")
        ERMP_2019 -> vignetteId.startsWith("ermp_2019_")
        EMLE_2021 -> vignetteId.startsWith("emle_2021_")
    }

    companion object {
        fun fromVignetteId(vignetteId: String): QBankSourceFilter = when {
            vignetteId.startsWith("ermp_2022_") -> ERMP_2022
            vignetteId.startsWith("ermp_2021_") -> ERMP_2021
            vignetteId.startsWith("ermp_2020_") -> ERMP_2020
            vignetteId.startsWith("ermp_2019_") -> ERMP_2019
            vignetteId.startsWith("emle_2021_") -> EMLE_2021
            else -> STEP_3
        }

        fun fromNameOrAll(raw: String): QBankSourceFilter =
            entries.firstOrNull { it.name == raw } ?: ALL
    }
}

enum class BlockMode(val label: String) {
    PRACTICE("Practice"),
    TEST("Test"),
    PROBE("Probe");

    companion object {
        fun fromNameOrTest(raw: String): BlockMode =
            entries.firstOrNull { it.name == raw } ?: TEST
    }
}

typealias StudyMode = BlockMode

enum class TimerOption(val secondsPerQuestion: Int, val label: String) {
    SEC_45(45, "45s"),
    SEC_60(60, "60s"),
    SEC_90(90, "90s"),
    OFF(0, "Off");

    companion object {
        fun fromSeconds(seconds: Int): TimerOption =
            entries.firstOrNull { it.secondsPerQuestion == seconds } ?: SEC_60
    }
}

enum class ErrorType(val tag: String, val description: String) {
    KNOWLEDGE_GAP("KNOWLEDGE_GAP", "Missing foundational fact or guideline rule"),
    MISREAD_STEM("MISREAD_STEM", "Missed key age, timing, lab, or negative cue"),
    PREMATURE_CLOSURE("PREMATURE_CLOSURE", "Locked onto an early diagnosis too quickly"),
    DISTRACTOR_PULL("DISTRACTOR_PULL", "Picked plausible distractor over best step"),
    SEQUENCING_ERROR("SEQUENCING_ERROR", "Right management concept, wrong order/step"),
    DOSE_DETAIL("DOSE_DETAIL", "Wrong drug dose, threshold, or cutoff detail"),
    GUIDELINE_OUTDATED("GUIDELINE_OUTDATED", "Relied on superseded protocol or practice"),
    OTHER("Other", "Other cognitive or exam-technique factor");

    companion object {
        fun fromStored(raw: String): ErrorType? =
            entries.firstOrNull { it.name == raw || it.tag.equals(raw, ignoreCase = true) }
    }
}

@Immutable
data class ShuffledOption(
    val displayLetter: String,
    val originalLetter: String,
    val text: String
)

@Immutable
data class TestBlockTimerState(
    val remainingSeconds: Int = 0,
    val elapsedSecondsOnCurrent: Int = 0,
    val isTimerEnabled: Boolean = false,
    val isSubmitted: Boolean = false
) {
    companion object {
        fun fromBlockState(blockState: ActiveTestBlockState): TestBlockTimerState {
            val qId = blockState.currentQuestionId()
            return TestBlockTimerState(
                remainingSeconds = blockState.remainingSecondsOnCurrent,
                elapsedSecondsOnCurrent = if (qId != null) blockState.timeSpentSeconds[qId] ?: 0 else 0,
                isTimerEnabled = blockState.isTimerEnabled(),
                isSubmitted = blockState.isSubmitted
            )
        }
    }
}

@Immutable
data class ActiveTestBlockState(
    val id: String,
    val subjectFilterId: String,
    val sourceFilter: QBankSourceFilter,
    val mode: BlockMode,
    val timerSecondsPerQuestion: Int,
    val questionIds: List<String>,
    val shuffledOrders: Map<String, List<String>>,
    val selectedOptions: Map<String, String>,
    val timeSpentSeconds: Map<String, Int>,
    val flaggedIds: Set<String>,
    val currentIndex: Int,
    val remainingSecondsOnCurrent: Int,
    val isSubmitted: Boolean,
    val startedAt: Long,
    val submittedAt: Long,
    val updatedAt: Long
) {
    fun currentQuestionId(): String? = questionIds.getOrNull(currentIndex)

    fun isTimerEnabled(): Boolean = timerSecondsPerQuestion > 0

    fun toEntity(): TestBlockEntity {
        val qArr = JSONArray().apply { questionIds.forEach { put(it) } }
        val orderObj = JSONObject().apply {
            shuffledOrders.forEach { (qId, list) ->
                put(qId, JSONArray().apply { list.forEach { put(it) } })
            }
        }
        val selObj = JSONObject().apply {
            selectedOptions.forEach { (qId, opt) -> put(qId, opt) }
        }
        val timeObj = JSONObject().apply {
            timeSpentSeconds.forEach { (qId, sec) -> put(qId, sec) }
        }
        val flagArr = JSONArray().apply { flaggedIds.forEach { put(it) } }

        return TestBlockEntity(
            id = id,
            subjectFilterId = subjectFilterId,
            sourceFilterKey = sourceFilter.name,
            mode = mode.name,
            timerSecondsPerQuestion = timerSecondsPerQuestion,
            questionIdsJson = qArr.toString(),
            shuffledOrdersJson = orderObj.toString(),
            selectedOptionsJson = selObj.toString(),
            timeSpentJson = timeObj.toString(),
            flaggedIdsJson = flagArr.toString(),
            currentIndex = currentIndex,
            remainingSecondsOnCurrent = remainingSecondsOnCurrent,
            isSubmitted = isSubmitted,
            startedAt = startedAt,
            submittedAt = submittedAt,
            updatedAt = updatedAt
        )
    }

    companion object {
        fun fromEntity(entity: TestBlockEntity): ActiveTestBlockState {
            val qIds = mutableListOf<String>()
            runCatching {
                val arr = JSONArray(entity.questionIdsJson)
                for (i in 0 until arr.length()) qIds.add(arr.getString(i))
            }

            val orders = mutableMapOf<String, List<String>>()
            runCatching {
                val obj = JSONObject(entity.shuffledOrdersJson)
                obj.keys().forEach { key ->
                    val arr = obj.getJSONArray(key)
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) list.add(arr.getString(i))
                    orders[key] = list
                }
            }

            val selected = mutableMapOf<String, String>()
            runCatching {
                val obj = JSONObject(entity.selectedOptionsJson)
                obj.keys().forEach { key -> selected[key] = obj.getString(key) }
            }

            val times = mutableMapOf<String, Int>()
            runCatching {
                val obj = JSONObject(entity.timeSpentJson)
                obj.keys().forEach { key -> times[key] = obj.optInt(key, 0) }
            }

            val flags = mutableSetOf<String>()
            runCatching {
                val arr = JSONArray(entity.flaggedIdsJson)
                for (i in 0 until arr.length()) flags.add(arr.getString(i))
            }

            return ActiveTestBlockState(
                id = entity.id,
                subjectFilterId = entity.subjectFilterId,
                sourceFilter = QBankSourceFilter.fromNameOrAll(entity.sourceFilterKey),
                mode = BlockMode.fromNameOrTest(entity.mode),
                timerSecondsPerQuestion = entity.timerSecondsPerQuestion,
                questionIds = qIds,
                shuffledOrders = orders,
                selectedOptions = selected,
                timeSpentSeconds = times,
                flaggedIds = flags,
                currentIndex = entity.currentIndex,
                remainingSecondsOnCurrent = entity.remainingSecondsOnCurrent,
                isSubmitted = entity.isSubmitted,
                startedAt = entity.startedAt,
                submittedAt = entity.submittedAt,
                updatedAt = entity.updatedAt
            )
        }
    }
}

@Immutable
data class TestResultItem(
    val index: Int,
    val vignette: VignetteEntity,
    val selectedOriginalOption: String?, // null if unanswered
    val isUnanswered: Boolean,
    val isCorrect: Boolean,
    val timeSpentSeconds: Int,
    val shuffledOrder: List<String>
)

@Immutable
data class TestBlockResults(
    val blockId: String,
    val mode: BlockMode,
    val totalQuestions: Int,
    val correctCount: Int,
    val wrongCount: Int,
    val unansweredCount: Int,
    val scorePercent: Float,
    val totalTimeSeconds: Int,
    val averageTimeSeconds: Float,
    val items: List<TestResultItem>
)

@Immutable
data class SubjectProgressStat(
    val subject: SubjectTrack,
    val totalBankCount: Int,
    val attemptedCount: Int,
    val correctCount: Int,
    val wrongLogCount: Int,
    val accuracyPercent: Float,
    val averageTimeSeconds: Float
)

@Immutable
data class ErrorTypeStat(
    val errorType: ErrorType,
    val count: Int,
    val sharePercent: Float
)

// Items removed from all study modes because the keyed answer is unverified. Reversible: delete the ID to restore the item.
val RETIRED_SEED_ITEM_IDS = setOf("ermp_2019_p2_q033")

object TestSessionEngine {
    const val UNANSWERED_OPTION = "UNANSWERED"

    fun availableOptions(vignette: VignetteEntity): List<Pair<String, String>> = listOf(
        "A" to vignette.optionA,
        "B" to vignette.optionB,
        "C" to vignette.optionC,
        "D" to vignette.optionD,
        "E" to vignette.optionE
    ).filter { it.second.isNotBlank() }

    fun displayOptionsFor(
        vignette: VignetteEntity,
        shuffledOrder: List<String>?
    ): List<ShuffledOption> {
        val rawMap = availableOptions(vignette).toMap()
        val order = if (!shuffledOrder.isNullOrEmpty()) {
            shuffledOrder.filter { rawMap.containsKey(it) }
        } else {
            rawMap.keys.toList()
        }
        val missing = rawMap.keys.filter { it !in order }
        val finalOrder = order + missing
        val displayLetters = listOf("A", "B", "C", "D", "E")
        return finalOrder.mapIndexed { idx, origLetter ->
            ShuffledOption(
                displayLetter = displayLetters.getOrElse(idx) { origLetter },
                originalLetter = origLetter,
                text = rawMap[origLetter].orEmpty()
            )
        }
    }

    fun shouldShowExplanationAndAnswer(
        mode: BlockMode,
        isSubmitted: Boolean,
        hasSelectionForQuestion: Boolean
    ): Boolean {
        return when (mode) {
            BlockMode.TEST -> isSubmitted
            BlockMode.PRACTICE,
            BlockMode.PROBE -> isSubmitted || hasSelectionForQuestion
        }
    }

    const val DISPUTED_LEGAL_CLAIM_AUDIT_FLAG = "disputed_legal_claim:ethiopian_proclamation"

    private val PROCLAMATION_FLAG_PATTERNS = listOf(
        "2025 ethiopian health ethics proclamation",
        "ethiopian health ethics proclamation",
        "2025 ethiopian ethics proclamation",
        "ethiopian 2025 ethics proclamation",
        "ethiopian 2025 proclamation",
        "2025 proclamation",
        "do not apply a general 3-professional rule to withdrawal of care"
    )

    fun isFlaggedProclamationText(text: String): Boolean {
        if (text.isBlank()) return false
        val normalized = text.lowercase().replace(Regex("""\s+"""), " ")
        return PROCLAMATION_FLAG_PATTERNS.any { normalized.contains(it) }
    }

    fun isFlaggedProclamationVignette(vignette: VignetteEntity): Boolean {
        val fields = listOf(
            vignette.title,
            vignette.clinicalVignette,
            vignette.optionA,
            vignette.optionB,
            vignette.optionC,
            vignette.optionD,
            vignette.optionE,
            vignette.phase1ProbeHint,
            vignette.phase2DeductiveChain,
            vignette.phase3DistractorAudit,
            vignette.phase4RevisionRows,
            vignette.ethiopianVsInternational,
            vignette.phase5SynapseLink,
            vignette.similarConceptFollowup
        )
        return fields.any { isFlaggedProclamationText(it) }
    }

    fun isConfidenceTagDraft(confidenceTag: String): Boolean =
        confidenceTag.trim().equals("CHECK", ignoreCase = true)

    fun isVignetteEligibleForMode(
        vignetteId: String,
        mode: BlockMode,
        caseDetailsById: Map<String, VignetteCaseDetailEntity>,
        includeDraftsInTestMode: Boolean = true,
        confidenceTag: String = "",
        isDisputedLegalClaimFlagged: Boolean = false
    ): Boolean {
        if (vignetteId in RETIRED_SEED_ITEM_IDS) return false
        val detail = caseDetailsById[vignetteId]
        val status = effectiveVerificationStatus(detail)
        if (status == VignetteCaseDetailStatus.RETIRED) return false
        if (mode == BlockMode.TEST && detail?.status == VignetteCaseDetailStatus.DRAFT) return false
        if (mode == BlockMode.TEST && isDisputedLegalClaimFlagged) return false
        return true
    }

    fun countEligibleVignettes(
        allVignettes: List<VignetteEntity>,
        subjectFilter: SubjectTrack?,
        sourceFilter: QBankSourceFilter,
        mode: BlockMode,
        caseDetailsById: Map<String, VignetteCaseDetailEntity>,
        includeDraftsInTestMode: Boolean = true
    ): Int {
        return allVignettes.count { v ->
            val matchesSubject = subjectFilter == null || v.subjectTrackId == subjectFilter.id
            val matchesSource = sourceFilter.matches(v.id)
            matchesSubject && matchesSource && isVignetteEligibleForMode(
                vignetteId = v.id,
                mode = mode,
                caseDetailsById = caseDetailsById,
                includeDraftsInTestMode = includeDraftsInTestMode,
                confidenceTag = v.confidenceTag,
                isDisputedLegalClaimFlagged = isFlaggedProclamationVignette(v)
            )
        }
    }

    fun createBlock(
        allVignettes: List<VignetteEntity>,
        subjectFilter: SubjectTrack?,
        sourceFilter: QBankSourceFilter,
        questionCount: Int,
        mode: BlockMode,
        timerOption: TimerOption,
        specificQuestionIds: List<String>? = null,
        caseDetailsById: Map<String, VignetteCaseDetailEntity> = emptyMap(),
        filterByVerificationStatus: Boolean = false,
        includeDraftsInTestMode: Boolean = true,
        random: Random = Random.Default,
        nowMillis: Long = System.currentTimeMillis()
    ): ActiveTestBlockState? {
        val pool = if (!specificQuestionIds.isNullOrEmpty()) {
            val byId = allVignettes.associateBy { it.id }
            specificQuestionIds.distinct().mapNotNull { byId[it] }.filter { v ->
                isVignetteEligibleForMode(
                    vignetteId = v.id,
                    mode = mode,
                    caseDetailsById = caseDetailsById,
                    includeDraftsInTestMode = includeDraftsInTestMode,
                    confidenceTag = v.confidenceTag,
                    isDisputedLegalClaimFlagged = isFlaggedProclamationVignette(v)
                )
            }
        } else {
            allVignettes.filter { v ->
                val matchesSubject = subjectFilter == null || v.subjectTrackId == subjectFilter.id
                val matchesSource = sourceFilter.matches(v.id)
                matchesSubject && matchesSource && isVignetteEligibleForMode(
                    vignetteId = v.id,
                    mode = mode,
                    caseDetailsById = caseDetailsById,
                    includeDraftsInTestMode = includeDraftsInTestMode,
                    confidenceTag = v.confidenceTag,
                    isDisputedLegalClaimFlagged = isFlaggedProclamationVignette(v)
                )
            }
        }
        if (pool.isEmpty()) return null

        val sampled = if (!specificQuestionIds.isNullOrEmpty()) {
            pool.shuffled(random)
        } else {
            pool.shuffled(random).take(questionCount.coerceAtLeast(1))
        }

        val orders = sampled.associate { v ->
            val letters = availableOptions(v).map { it.first }.shuffled(random)
            v.id to letters
        }

        return ActiveTestBlockState(
            id = "block_${nowMillis}_${UUID.randomUUID().toString().take(6)}",
            subjectFilterId = subjectFilter?.id.orEmpty(),
            sourceFilter = sourceFilter,
            mode = mode,
            timerSecondsPerQuestion = timerOption.secondsPerQuestion,
            questionIds = sampled.map { it.id },
            shuffledOrders = orders,
            selectedOptions = emptyMap(),
            timeSpentSeconds = emptyMap(),
            flaggedIds = emptySet(),
            currentIndex = 0,
            remainingSecondsOnCurrent = timerOption.secondsPerQuestion,
            isSubmitted = false,
            startedAt = nowMillis,
            submittedAt = 0L,
            updatedAt = nowMillis
        )
    }

    fun selectOption(
        state: ActiveTestBlockState,
        questionId: String,
        originalOptionLetter: String,
        nowMillis: Long = System.currentTimeMillis()
    ): ActiveTestBlockState {
        if (state.isSubmitted) return state
        // In Practice and Probe modes, lock answer once chosen so user doesn't silently flip after seeing answer
        if ((state.mode == BlockMode.PRACTICE || state.mode == BlockMode.PROBE) &&
            state.selectedOptions.containsKey(questionId)
        ) {
            return state
        }
        val updatedSelections = state.selectedOptions.toMutableMap().apply {
            put(questionId, originalOptionLetter)
        }
        return state.copy(
            selectedOptions = updatedSelections,
            updatedAt = nowMillis
        )
    }

    fun toggleFlag(
        state: ActiveTestBlockState,
        questionId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): ActiveTestBlockState {
        val nextFlags = state.flaggedIds.toMutableSet().apply {
            if (!add(questionId)) remove(questionId)
        }
        return state.copy(flaggedIds = nextFlags, updatedAt = nowMillis)
    }

    fun moveToQuestion(
        state: ActiveTestBlockState,
        targetIndex: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): ActiveTestBlockState {
        if (targetIndex !in state.questionIds.indices) return state
        val resetTimer = if (state.timerSecondsPerQuestion > 0) state.timerSecondsPerQuestion else 0
        return state.copy(
            currentIndex = targetIndex,
            remainingSecondsOnCurrent = resetTimer,
            updatedAt = nowMillis
        )
    }

    fun recordOneSecondElapsed(
        state: ActiveTestBlockState,
        nowMillis: Long = System.currentTimeMillis()
    ): ActiveTestBlockState {
        if (state.isSubmitted) return state
        val qId = state.currentQuestionId() ?: return state
        val prevSec = state.timeSpentSeconds[qId] ?: 0
        val nextTimes = state.timeSpentSeconds.toMutableMap().apply {
            put(qId, prevSec + 1)
        }
        val nextRemaining = if (state.isTimerEnabled()) {
            (state.remainingSecondsOnCurrent - 1).coerceAtLeast(0)
        } else {
            state.remainingSecondsOnCurrent
        }
        return state.copy(
            timeSpentSeconds = nextTimes,
            remainingSecondsOnCurrent = nextRemaining,
            updatedAt = nowMillis
        )
    }

    /**
     * Handles timer expiry on the current question.
     * Records the question as UNANSWERED if no option was selected yet, and either
     * advances to the next question or indicates via Pair.second that the block has reached the end
     * and should be submitted immediately.
     */
    fun onTimerExpired(
        state: ActiveTestBlockState,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<ActiveTestBlockState, Boolean> {
        val qId = state.currentQuestionId() ?: return state to true
        val updatedSelections = state.selectedOptions.toMutableMap()
        if (!updatedSelections.containsKey(qId)) {
            updatedSelections[qId] = UNANSWERED_OPTION
        }
        val updatedTimes = state.timeSpentSeconds.toMutableMap()
        if ((updatedTimes[qId] ?: 0) == 0 && state.timerSecondsPerQuestion > 0) {
            updatedTimes[qId] = state.timerSecondsPerQuestion
        }
        val hasNext = state.currentIndex + 1 < state.questionIds.size
        return if (hasNext) {
            state.copy(
                selectedOptions = updatedSelections,
                timeSpentSeconds = updatedTimes,
                currentIndex = state.currentIndex + 1,
                remainingSecondsOnCurrent = state.timerSecondsPerQuestion,
                updatedAt = nowMillis
            ) to false
        } else {
            state.copy(
                selectedOptions = updatedSelections,
                timeSpentSeconds = updatedTimes,
                remainingSecondsOnCurrent = 0,
                updatedAt = nowMillis
            ) to true
        }
    }

    fun markSubmitted(
        state: ActiveTestBlockState,
        nowMillis: Long = System.currentTimeMillis()
    ): ActiveTestBlockState {
        val finalizedSelections = state.selectedOptions.toMutableMap()
        state.questionIds.forEach { qId ->
            if (!finalizedSelections.containsKey(qId)) {
                finalizedSelections[qId] = UNANSWERED_OPTION
            }
        }
        return state.copy(
            selectedOptions = finalizedSelections,
            isSubmitted = true,
            submittedAt = nowMillis,
            updatedAt = nowMillis
        )
    }

    fun computeResults(
        state: ActiveTestBlockState,
        vignettesById: Map<String, VignetteEntity>
    ): TestBlockResults {
        val items = state.questionIds.mapIndexedNotNull { idx, qId ->
            val v = vignettesById[qId] ?: return@mapIndexedNotNull null
            val rawSel = state.selectedOptions[qId]
            val isUnanswered = rawSel.isNullOrBlank() || rawSel == UNANSWERED_OPTION
            val selectedOpt = if (isUnanswered) null else rawSel
            val isCorrect = !isUnanswered && selectedOpt.equals(v.correctOption, ignoreCase = true)
            val timeSec = state.timeSpentSeconds[qId] ?: 0
            TestResultItem(
                index = idx,
                vignette = v,
                selectedOriginalOption = selectedOpt,
                isUnanswered = isUnanswered,
                isCorrect = isCorrect,
                timeSpentSeconds = timeSec,
                shuffledOrder = state.shuffledOrders[qId].orEmpty()
            )
        }
        val total = items.size
        val correct = items.count { it.isCorrect }
        val unanswered = items.count { it.isUnanswered }
        val wrong = items.count { !it.isUnanswered && !it.isCorrect }
        val totalTime = items.sumOf { it.timeSpentSeconds }
        val avgTime = if (total > 0) totalTime.toFloat() / total else 0f
        val scorePct = if (total > 0) (correct * 100f) / total else 0f

        return TestBlockResults(
            blockId = state.id,
            mode = state.mode,
            totalQuestions = total,
            correctCount = correct,
            wrongCount = wrong,
            unansweredCount = unanswered,
            scorePercent = scorePct,
            totalTimeSeconds = totalTime,
            averageTimeSeconds = avgTime,
            items = items
        )
    }

    fun computeSubjectProgress(
        vignettes: List<VignetteEntity>,
        attempts: List<VignetteAttemptEntity>,
        wrongLogs: List<WrongAnswerLogEntity>
    ): List<SubjectProgressStat> {
        val vignettesBySubject = vignettes.groupBy { it.subjectTrackId }
        val attemptsBySubject = attempts.groupBy { it.subjectTrackId }
        val wrongBySubject = wrongLogs.groupBy { it.subjectTrackId }

        return SubjectTrack.entries.map { subject ->
            val total = vignettesBySubject[subject.id]?.size ?: 0
            val subjAttempts = attemptsBySubject[subject.id].orEmpty()
            val attempted = subjAttempts.size
            val correct = subjAttempts.count { it.isCorrect }
            val wrongCount = wrongBySubject[subject.id]?.size ?: 0
            val accuracy = if (attempted > 0) (correct * 100f) / attempted else 0f
            val timed = subjAttempts.filter { it.timeSpentSeconds > 0 }
            val avgSec = if (timed.isNotEmpty()) {
                timed.sumOf { it.timeSpentSeconds }.toFloat() / timed.size
            } else {
                0f
            }
            SubjectProgressStat(
                subject = subject,
                totalBankCount = total,
                attemptedCount = attempted,
                correctCount = correct,
                wrongLogCount = wrongCount,
                accuracyPercent = accuracy,
                averageTimeSeconds = avgSec
            )
        }
    }

    fun computeWeakSubjectsSorted(stats: List<SubjectProgressStat>): List<SubjectProgressStat> {
        // Attempted subjects sorted lowest accuracy first, followed by unattempted subjects
        val attempted = stats.filter { it.attemptedCount > 0 }.sortedBy { it.accuracyPercent }
        val unattempted = stats.filter { it.attemptedCount == 0 }
        return attempted + unattempted
    }

    fun computeErrorTypeBreakdown(wrongLogs: List<WrongAnswerLogEntity>): List<ErrorTypeStat> {
        val taggedLogs = wrongLogs.mapNotNull { ErrorType.fromStored(it.errorType) }
        val totalTagged = taggedLogs.size
        val counts = taggedLogs.groupingBy { it }.eachCount()
        return ErrorType.entries.map { type ->
            val count = counts[type] ?: 0
            val share = if (totalTagged > 0) (count * 100f) / totalTagged else 0f
            ErrorTypeStat(errorType = type, count = count, sharePercent = share)
        }.sortedByDescending { it.count }
    }
}
