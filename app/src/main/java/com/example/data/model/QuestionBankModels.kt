package com.example.data.model

import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val MAX_QUESTION_IMPORT_ITEMS = 100
const val QBANK_PROGRESS_TARGET = 3705

data class OptionAnalysisItem(
    val optionLetter: String,
    val verdict: String,
    val reason: String,
    val scenarioWhereCorrect: String
)

data class ThreeWayBranch(
    val initialStep: String,
    val nextBestStep: String,
    val confirmatoryTest: String
)

data class GuidelineMatrixRow(
    val issue: String,
    val ethiopianStg2021: String,
    val international: String,
    val year: String,
    val tag: String
)

data class DoseMonitoringSpec(
    val agent: String,
    val dose: String,
    val route: String,
    val duration: String,
    val monitoring: String,
    val contraindication: String,
    val tag: String
)

data class ParsedCaseDetail(
    val vignetteId: String,
    val status: String,
    val sourceFile: String,
    val sourceItemNo: Int,
    val probe: String,
    val deductiveChain: List<String>,
    val optionAnalysis: List<OptionAnalysisItem>,
    val threeWay: ThreeWayBranch?,
    val guidelineMatrix: List<GuidelineMatrixRow>,
    val doseMonitoring: DoseMonitoringSpec?,
    val transferQuestion: String,
    val pearl: String,
    val verifiedBy: String,
    val verifiedOn: Long
)

data class RejectedQuestionItem(
    val itemIndex: Int,
    val questionId: String,
    val title: String,
    val reasons: List<String>
)

data class QuestionBatchImportReport(
    val fileName: String,
    val totalItemsInFile: Int,
    val importedCount: Int,
    val replacedCount: Int,
    val skippedCount: Int,
    val rejected: List<RejectedQuestionItem>,
    val fatalError: String? = null
)

data class SubjectVerificationStat(
    val subject: SubjectTrack,
    val verifiedCount: Int,
    val draftCount: Int,
    val retiredCount: Int
) {
    val activeCount: Int get() = verifiedCount + draftCount
}

data class QBankVerificationProgress(
    val targetTotal: Int = QBANK_PROGRESS_TARGET,
    val verifiedTotal: Int,
    val draftTotal: Int,
    val retiredTotal: Int,
    val bySubject: List<SubjectVerificationStat>
) {
    val activeTotal: Int get() = verifiedTotal + draftTotal
    val remainingToTarget: Int get() = (targetTotal - activeTotal).coerceAtLeast(0)
    val verifiedFraction: Float get() = if (targetTotal <= 0) 0f else (verifiedTotal.toFloat() / targetTotal).coerceIn(0f, 1f)
    val activeFraction: Float get() = if (targetTotal <= 0) 0f else (activeTotal.toFloat() / targetTotal).coerceIn(0f, 1f)
}

fun effectiveVerificationStatus(detail: VignetteCaseDetailEntity?): String {
    return when (detail?.status) {
        VignetteCaseDetailStatus.CLINICIAN_VERIFIED -> VignetteCaseDetailStatus.CLINICIAN_VERIFIED
        VignetteCaseDetailStatus.RETIRED -> VignetteCaseDetailStatus.RETIRED
        else -> VignetteCaseDetailStatus.DRAFT
    }
}

fun computeQBankVerificationProgress(
    vignettes: List<VignetteEntity>,
    detailsById: Map<String, VignetteCaseDetailEntity>
): QBankVerificationProgress {
    val grouped = vignettes.groupBy { it.subjectTrackId }
    val stats = SubjectTrack.entries.map { subject ->
        var verified = 0
        var draft = 0
        var retired = 0
        grouped[subject.id].orEmpty().forEach { vignette ->
            when (effectiveVerificationStatus(detailsById[vignette.id])) {
                VignetteCaseDetailStatus.CLINICIAN_VERIFIED -> verified++
                VignetteCaseDetailStatus.RETIRED -> retired++
                else -> draft++
            }
        }
        SubjectVerificationStat(
            subject = subject,
            verifiedCount = verified,
            draftCount = draft,
            retiredCount = retired
        )
    }
    return QBankVerificationProgress(
        targetTotal = QBANK_PROGRESS_TARGET,
        verifiedTotal = stats.sumOf { it.verifiedCount },
        draftTotal = stats.sumOf { it.draftCount },
        retiredTotal = stats.sumOf { it.retiredCount },
        bySubject = stats
    )
}

object CaseDetailJsonCodec {
    fun parse(entity: VignetteCaseDetailEntity): ParsedCaseDetail {
        return ParsedCaseDetail(
            vignetteId = entity.vignetteId,
            status = effectiveVerificationStatus(entity),
            sourceFile = entity.sourceFile,
            sourceItemNo = entity.sourceItemNo,
            probe = entity.probe,
            deductiveChain = parseDeductiveChain(entity.deductiveChainJson),
            optionAnalysis = parseOptionAnalysis(entity.optionAnalysisJson),
            threeWay = parseThreeWay(entity.threeWayJson),
            guidelineMatrix = parseGuidelineMatrix(entity.guidelineMatrixJson),
            doseMonitoring = parseDoseMonitoring(entity.doseMonitoringJson),
            transferQuestion = entity.transferQuestion,
            pearl = entity.pearl,
            verifiedBy = entity.verifiedBy,
            verifiedOn = entity.verifiedOn
        )
    }

    fun encodeDeductiveChain(steps: List<String>): String {
        val arr = JSONArray()
        steps.forEach { arr.put(it) }
        return arr.toString()
    }

    fun encodeOptionAnalysis(items: List<OptionAnalysisItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("option_letter", item.optionLetter)
                    .put("verdict", item.verdict)
                    .put("reason", item.reason)
                    .put("scenario_where_correct", item.scenarioWhereCorrect)
            )
        }
        return arr.toString()
    }

    fun encodeThreeWay(threeWay: ThreeWayBranch): String {
        return JSONObject()
            .put("initial_step", threeWay.initialStep)
            .put("next_best_step", threeWay.nextBestStep)
            .put("confirmatory_test", threeWay.confirmatoryTest)
            .toString()
    }

    fun encodeGuidelineMatrix(rows: List<GuidelineMatrixRow>): String {
        val arr = JSONArray()
        rows.forEach { row ->
            arr.put(
                JSONObject()
                    .put("issue", row.issue)
                    .put("ethiopian_stg_2021", row.ethiopianStg2021)
                    .put("international", row.international)
                    .put("year", row.year)
                    .put("tag", row.tag)
            )
        }
        return arr.toString()
    }

    fun encodeDoseMonitoring(spec: DoseMonitoringSpec): String {
        return JSONObject()
            .put("agent", spec.agent)
            .put("dose", spec.dose)
            .put("route", spec.route)
            .put("duration", spec.duration)
            .put("monitoring", spec.monitoring)
            .put("contraindication", spec.contraindication)
            .put("tag", spec.tag)
            .toString()
    }

    fun buildFromLegacyVignette(
        vignette: VignetteEntity,
        status: String = VignetteCaseDetailStatus.DRAFT,
        verifiedBy: String = "",
        verifiedOn: Long = 0L
    ): VignetteCaseDetailEntity {
        val chainSteps = vignette.phase2DeductiveChain
            .split("\n", "->")
            .map { it.trim().removePrefix("Step ").trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(vignette.phase2DeductiveChain.trim()).filter { it.isNotBlank() } }

        val auditByLetter = vignette.phase3DistractorAudit
            .split(";;")
            .mapNotNull { entry ->
                val parts = entry.split("||")
                val letter = parts.getOrNull(0)?.trim()?.uppercase() ?: return@mapNotNull null
                val note = parts.getOrNull(1)?.trim().orEmpty()
                letter to note
            }
            .toMap()

        val optionItems = listOf("A", "B", "C", "D", "E").mapNotNull { letter ->
            val optText = when (letter) {
                "A" -> vignette.optionA
                "B" -> vignette.optionB
                "C" -> vignette.optionC
                "D" -> vignette.optionD
                else -> vignette.optionE
            }.trim()
            if (optText.isBlank() && !auditByLetter.containsKey(letter)) {
                null
            } else {
                val isCorrect = letter.equals(vignette.correctOption.trim(), ignoreCase = true)
                OptionAnalysisItem(
                    optionLetter = letter,
                    verdict = if (isCorrect) "CORRECT" else "DISTRACTOR",
                    reason = auditByLetter[letter]?.ifBlank { "No audit note recorded." }
                        ?: "No audit note recorded.",
                    scenarioWhereCorrect = if (isCorrect) {
                        "Current clinical stem."
                    } else {
                        "Not specified in legacy record."
                    }
                )
            }
        }

        val matrixRows = vignette.phase4RevisionRows
            .split(";;")
            .mapNotNull { row ->
                val parts = row.split("||")
                if (parts.size < 3) return@mapNotNull null
                val issue = parts[0].trim()
                val intl = parts[1].trim()
                val local = parts[2].trim()
                if (issue.isBlank()) return@mapNotNull null
                GuidelineMatrixRow(
                    issue = issue,
                    ethiopianStg2021 = local.ifBlank { vignette.ethiopianVsInternational.ifBlank { "Not specified" } },
                    international = intl.ifBlank { "Not specified" },
                    year = "",
                    tag = vignette.confidenceTag.ifBlank { "CHECK" }
                )
            }

        return VignetteCaseDetailEntity(
            vignetteId = vignette.id,
            status = status,
            sourceFile = "seeded_legacy",
            sourceItemNo = 0,
            probe = vignette.phase1ProbeHint,
            deductiveChainJson = encodeDeductiveChain(chainSteps),
            optionAnalysisJson = encodeOptionAnalysis(optionItems),
            threeWayJson = "{}",
            guidelineMatrixJson = encodeGuidelineMatrix(matrixRows),
            doseMonitoringJson = "{}",
            transferQuestion = vignette.similarConceptFollowup,
            pearl = vignette.phase5SynapseLink,
            verifiedBy = verifiedBy,
            verifiedOn = verifiedOn
        )
    }

    fun formatVerifiedDate(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
    }

    private fun parseDeductiveChain(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i, "").trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseOptionAnalysis(raw: String): List<OptionAnalysisItem> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val letter = obj.optString("option_letter", "").trim().uppercase()
                    val verdict = obj.optString("verdict", "").trim()
                    val reason = obj.optString("reason", "").trim()
                    val scenario = obj.optString("scenario_where_correct", "").trim()
                    if (letter.isNotEmpty()) {
                        add(
                            OptionAnalysisItem(
                                optionLetter = letter,
                                verdict = verdict,
                                reason = reason,
                                scenarioWhereCorrect = scenario
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseThreeWay(raw: String): ThreeWayBranch? {
        if (raw.isBlank() || raw.trim() == "{}") return null
        return try {
            val obj = JSONObject(raw)
            val initial = obj.optString("initial_step", "").trim()
            val nextBest = obj.optString("next_best_step", "").trim()
            val confirmatory = obj.optString("confirmatory_test", "").trim()
            if (initial.isEmpty() && nextBest.isEmpty() && confirmatory.isEmpty()) {
                null
            } else {
                ThreeWayBranch(
                    initialStep = initial,
                    nextBestStep = nextBest,
                    confirmatoryTest = confirmatory
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseGuidelineMatrix(raw: String): List<GuidelineMatrixRow> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val issue = obj.optString("issue", "").trim()
                    val ethiopian = obj.optString("ethiopian_stg_2021", "").trim()
                    val international = obj.optString("international", "").trim()
                    val year = obj.optString("year", "").trim()
                    val tag = obj.optString("tag", "").trim()
                    if (issue.isNotEmpty() || ethiopian.isNotEmpty() || international.isNotEmpty()) {
                        add(
                            GuidelineMatrixRow(
                                issue = issue,
                                ethiopianStg2021 = ethiopian,
                                international = international,
                                year = year,
                                tag = tag
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseDoseMonitoring(raw: String): DoseMonitoringSpec? {
        if (raw.isBlank() || raw.trim() == "{}") return null
        return try {
            val obj = JSONObject(raw)
            val agent = obj.optString("agent", "").trim()
            val dose = obj.optString("dose", "").trim()
            val route = obj.optString("route", "").trim()
            val duration = obj.optString("duration", "").trim()
            val monitoring = obj.optString("monitoring", "").trim()
            val contraindication = obj.optString("contraindication", "").trim()
            val tag = obj.optString("tag", "").trim()
            if (agent.isEmpty() && dose.isEmpty() && route.isEmpty() &&
                duration.isEmpty() && monitoring.isEmpty() && contraindication.isEmpty()
            ) {
                null
            } else {
                DoseMonitoringSpec(
                    agent = agent,
                    dose = dose,
                    route = route,
                    duration = duration,
                    monitoring = monitoring,
                    contraindication = contraindication,
                    tag = tag
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
