package com.example.data.model

import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteEntity
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val MAX_QUESTION_IMPORT_ITEMS = 100
// Progress bar goal. Matches the 5,000-item target in topic_tree.json.
const val QBANK_PROGRESS_TARGET = 5000

@Serializable
data class OptionAnalysisItem(
    @SerialName("option_letter")
    val optionLetter: String,
    val verdict: String,
    val reason: String,
    @SerialName("scenario_where_correct")
    val scenarioWhereCorrect: String
)

@Serializable
data class ThreeWayBranch(
    @SerialName("initial_step")
    val initialStep: String,
    @SerialName("next_best_step")
    val nextBestStep: String,
    @SerialName("confirmatory_test")
    val confirmatoryTest: String
)

@Serializable
data class GuidelineMatrixRow(
    val issue: String,
    @SerialName("ethiopian_stg_2021")
    val ethiopianStg2021: String,
    val international: String,
    val year: String,
    val tag: String
)

@Serializable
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

@Serializable
data class CitationWarningItem(
    val questionId: String,
    val title: String,
    val flaggedCitations: List<String>,
    val summary: String
)

data class QuestionBatchImportReport(
    val fileName: String,
    val totalItemsInFile: Int,
    val importedCount: Int,
    val replacedCount: Int,
    val skippedCount: Int,
    val rejected: List<RejectedQuestionItem>,
    val fatalError: String? = null,
    val citationWarnings: List<CitationWarningItem> = emptyList()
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

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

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

    fun encodeDeductiveChain(steps: List<String>): String = json.encodeToString(steps)

    fun encodeOptionAnalysis(items: List<OptionAnalysisItem>): String = json.encodeToString(items)

    fun encodeThreeWay(threeWay: ThreeWayBranch): String = json.encodeToString(threeWay)

    fun encodeGuidelineMatrix(rows: List<GuidelineMatrixRow>): String = json.encodeToString(rows)

    fun encodeDoseMonitoring(spec: DoseMonitoringSpec): String = json.encodeToString(spec)

    fun encodeStringList(items: List<String>): String = json.encodeToString(items)

    fun parseStringList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return try {
            json.decodeFromString<List<String>>(raw)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseDeductiveChain(raw: String): List<String> = parseStringList(raw)

    fun parseOptionAnalysis(raw: String): List<OptionAnalysisItem> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = json.parseToJsonElement(raw).jsonArray
            arr.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val letter = firstString(obj, "option_letter", "letter", "optionLetter").uppercase()
                val verdict = firstString(obj, "verdict")
                val reason = firstString(obj, "reason")
                val scenario = firstString(obj, "scenario_where_correct", "scenarioWhereCorrect")
                if (letter.isEmpty()) {
                    null
                } else {
                    OptionAnalysisItem(
                        optionLetter = letter,
                        verdict = verdict,
                        reason = reason,
                        scenarioWhereCorrect = scenario
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseThreeWay(raw: String): ThreeWayBranch? {
        if (raw.isBlank() || raw.trim() == "{}") return null
        return try {
            val parsed = json.decodeFromString<ThreeWayBranch>(raw)
            val initial = parsed.initialStep.trim()
            val nextBest = parsed.nextBestStep.trim()
            val confirmatory = parsed.confirmatoryTest.trim()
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

    fun parseGuidelineMatrix(raw: String): List<GuidelineMatrixRow> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = json.parseToJsonElement(raw).jsonArray
            arr.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val issue = firstString(obj, "issue")
                val ethiopian = firstString(obj, "ethiopian_stg_2021", "ethiopian_stg", "ethiopianStg2021")
                val international = firstString(obj, "international")
                val year = firstString(obj, "year")
                val tag = firstString(obj, "tag")
                if (issue.isEmpty() && ethiopian.isEmpty() && international.isEmpty()) {
                    null
                } else {
                    GuidelineMatrixRow(
                        issue = issue,
                        ethiopianStg2021 = ethiopian,
                        international = international,
                        year = year,
                        tag = tag
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseDoseMonitoring(raw: String): DoseMonitoringSpec? {
        if (raw.isBlank() || raw.trim() == "{}") return null
        return try {
            val parsed = json.decodeFromString<DoseMonitoringSpec>(raw)
            if (parsed.agent.isBlank() && parsed.dose.isBlank() && parsed.route.isBlank() &&
                parsed.duration.isBlank() && parsed.monitoring.isBlank() &&
                parsed.contraindication.isBlank()
            ) {
                null
            } else {
                DoseMonitoringSpec(
                    agent = parsed.agent.trim(),
                    dose = parsed.dose.trim(),
                    route = parsed.route.trim(),
                    duration = parsed.duration.trim(),
                    monitoring = parsed.monitoring.trim(),
                    contraindication = parsed.contraindication.trim(),
                    tag = parsed.tag.trim()
                )
            }
        } catch (_: Exception) {
            null
        }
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

    private fun firstString(obj: JsonObject, vararg keys: String): String {
        for (key in keys) {
            val value = obj[key]?.jsonPrimitive?.contentOrNull?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return ""
    }
}
