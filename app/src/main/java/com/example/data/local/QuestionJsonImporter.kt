package com.example.data.local

import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.ConfidenceTag
import com.example.data.model.DoseMonitoringSpec
import com.example.data.model.GuidelineMatrixRow
import com.example.data.model.MAX_QUESTION_IMPORT_ITEMS
import com.example.data.model.OptionAnalysisItem
import com.example.data.model.RejectedQuestionItem
import com.example.data.model.SubjectTrack
import com.example.data.model.ThreeWayBranch
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

data class AcceptedImportedQuestion(
    val vignette: VignetteEntity,
    val detail: VignetteCaseDetailEntity
)

data class QuestionJsonParseResult(
    val totalItemsInFile: Int,
    val accepted: List<AcceptedImportedQuestion>,
    val rejected: List<RejectedQuestionItem>,
    val fatalError: String? = null
)

object QuestionJsonImporter {

    private val FORBIDDEN_BUZZWORD_REGEX = Regex(
        "\\b(classic|classically|textbook|pathognomonic)\\b",
        RegexOption.IGNORE_CASE
    )

    private val UPTODATE_REGEX = Regex(
        "\\buptodate\\b|uptodate\\.com",
        RegexOption.IGNORE_CASE
    )

    // Matches quantitative measurements/demographics with units, e.g.:
    // 65-year-old, 140/90 mmHg, 38.5 °C, 7.2 g/dL, 2 hours, 92%, 110 bpm, 12000/mm3, 3.5 mEq/L
    private val NUMBER_WITH_UNIT_REGEX = Regex(
        """\b\d+(?:[.,]\d+)?(?:/\d+(?:[.,]\d+)?)?\s*(?:-\s*)?(?:years?-?\s*old|yrs?-?\s*old|months?-?\s*old|weeks?-?\s*old|days?-?\s*old|years?|yrs?|yo|months?|mos?|weeks?|wks?|days?|hours?|hrs?|minutes?|mins?|seconds?|secs?|mm\s*hg|mmhg|bpm|beats/min|breaths/min|/min|°\s*[cf]|%|g/dl|mg/dl|ug/dl|mcg/dl|ng/ml|pg/ml|u/l|iu/l|meq/l|mmol/l|mosm/kg|cells/mm3|/mm3|/ul|kpa|ml/min|ml/kg|mg/kg|kg/m2|l/min|ml|dl|mg|ug|mcg|ng|kg|gm|g|cm|mm|m|l|iu|units?)\b|\b\d+(?:[.,]\d+)?%""",
        RegexOption.IGNORE_CASE
    )

    private val EXPECTED_OPTION_LETTERS = listOf("A", "B", "C", "D", "E")

    fun parseAndValidateBatch(
        fileName: String,
        rawJson: String,
        nowMillis: Long = System.currentTimeMillis()
    ): QuestionJsonParseResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return QuestionJsonParseResult(
                totalItemsInFile = 0,
                accepted = emptyList(),
                rejected = emptyList(),
                fatalError = "Selected JSON file is empty."
            )
        }

        val itemsArray = try {
            when (val root = JSONTokener(trimmed).nextValue()) {
                is JSONArray -> root
                is JSONObject -> {
                    when {
                        root.has("questions") && root.optJSONArray("questions") != null ->
                            root.getJSONArray("questions")
                        root.has("items") && root.optJSONArray("items") != null ->
                            root.getJSONArray("items")
                        else -> {
                            return QuestionJsonParseResult(
                                totalItemsInFile = 0,
                                accepted = emptyList(),
                                rejected = emptyList(),
                                fatalError = "JSON must be an array of questions or an object containing a 'questions' array."
                            )
                        }
                    }
                }
                else -> {
                    return QuestionJsonParseResult(
                        totalItemsInFile = 0,
                        accepted = emptyList(),
                        rejected = emptyList(),
                        fatalError = "Invalid JSON root structure."
                    )
                }
            }
        } catch (e: Exception) {
            return QuestionJsonParseResult(
                totalItemsInFile = 0,
                accepted = emptyList(),
                rejected = emptyList(),
                fatalError = "Invalid JSON syntax: ${e.message ?: "parse error"}"
            )
        }

        val total = itemsArray.length()
        if (total == 0) {
            return QuestionJsonParseResult(
                totalItemsInFile = 0,
                accepted = emptyList(),
                rejected = emptyList(),
                fatalError = "JSON batch contains 0 questions."
            )
        }
        if (total > MAX_QUESTION_IMPORT_ITEMS) {
            return QuestionJsonParseResult(
                totalItemsInFile = total,
                accepted = emptyList(),
                rejected = emptyList(),
                fatalError = "Batch exceeds maximum of $MAX_QUESTION_IMPORT_ITEMS items per import (found $total). Split the file into batches of 100 or fewer."
            )
        }

        val accepted = mutableListOf<AcceptedImportedQuestion>()
        val rejected = mutableListOf<RejectedQuestionItem>()
        val seenIdsInBatch = mutableSetOf<String>()

        for (i in 0 until total) {
            val itemObj = itemsArray.optJSONObject(i)
            val fallbackIndex = i + 1
            if (itemObj == null) {
                rejected.add(
                    RejectedQuestionItem(
                        itemIndex = fallbackIndex,
                        questionId = "",
                        title = "",
                        reasons = listOf("Item #$fallbackIndex is not a JSON object.")
                    )
                )
                continue
            }

            val reasons = mutableListOf<String>()
            val id = itemObj.optString("id", "").trim()
            val title = itemObj.optString("title", "").trim()
            val rawSubject = listOf(
                itemObj.optString("subject", ""),
                itemObj.optString("subject_track_id", ""),
                itemObj.optString("subjectTrackId", "")
            ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            val subjectTrack = resolveSubjectTrack(rawSubject)
            val sourceItemNo = itemObj.optInt("source_item_no", fallbackIndex).takeIf { it > 0 } ?: fallbackIndex

            if (id.isEmpty()) {
                reasons.add("Missing non-empty 'id'.")
            } else if (!seenIdsInBatch.add(id)) {
                reasons.add("Duplicate 'id' ($id) within the same JSON batch.")
            }
            if (title.isEmpty()) {
                reasons.add("Missing non-empty 'title'.")
            }
            if (subjectTrack == null) {
                reasons.add("Missing or unrecognized 'subject' ('$rawSubject').")
            }

            // Stem validation: non-empty, no buzzwords, >= 3 numbers with units
            val stem = listOf(
                itemObj.optString("stem", ""),
                itemObj.optString("clinical_vignette", ""),
                itemObj.optString("clinicalVignette", "")
            ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

            if (stem.isEmpty()) {
                reasons.add("Missing non-empty 'stem'.")
            } else {
                val buzzwords = FORBIDDEN_BUZZWORD_REGEX.findAll(stem).map { it.value.lowercase() }.distinct().toList()
                if (buzzwords.isNotEmpty()) {
                    reasons.add("Stem contains forbidden buzzword(s): ${buzzwords.joinToString(", ")}.")
                }
                val numberUnitCount = NUMBER_WITH_UNIT_REGEX.findAll(stem).count()
                if (numberUnitCount < 3) {
                    reasons.add("Stem must contain at least 3 numbers with clinical/time/age units (found $numberUnitCount).")
                }
            }

            // Options A..E validation
            val parsedOptions = extractOptions(itemObj, reasons)

            // Correct option validation
            val correctOption = listOf(
                itemObj.optString("correct", ""),
                itemObj.optString("correct_option", ""),
                itemObj.optString("correctOption", "")
            ).firstOrNull { it.isNotBlank() }?.trim()?.uppercase().orEmpty()
            if (correctOption !in EXPECTED_OPTION_LETTERS) {
                reasons.add("'correct' must be one of A, B, C, D, E (found '$correctOption').")
            }

            // Probe validation
            val probe = itemObj.optString("probe", "").trim()
            if (probe.isEmpty()) {
                reasons.add("Missing non-empty 'probe'.")
            }

            // Deductive chain: 3 to 5 steps
            val deductiveChain = extractDeductiveChain(itemObj, reasons)

            // Option analysis: exactly 5 objects covering A..E with required fields
            val optionAnalysis = extractOptionAnalysis(itemObj, reasons)

            // Three way branch validation
            val threeWay = extractThreeWay(itemObj, reasons)

            // Guideline matrix validation
            val guidelineMatrix = extractGuidelineMatrix(itemObj, reasons)

            // Dose monitoring validation
            val doseMonitoring = extractDoseMonitoring(itemObj, reasons)

            // Transfer question & pearl
            val transferQuestion = itemObj.optString("transfer_question", "").trim()
            if (transferQuestion.isEmpty()) {
                reasons.add("Missing non-empty 'transfer_question'.")
            }
            val pearl = itemObj.optString("pearl", "").trim()
            if (pearl.isEmpty()) {
                reasons.add("Missing non-empty 'pearl'.")
            }

            // Zero UpToDate references anywhere in the item
            if (UPTODATE_REGEX.containsMatchIn(itemObj.toString())) {
                reasons.add("Item contains forbidden 'UpToDate' reference.")
            }

            if (reasons.isNotEmpty() || subjectTrack == null || threeWay == null || doseMonitoring == null) {
                rejected.add(
                    RejectedQuestionItem(
                        itemIndex = fallbackIndex,
                        questionId = id,
                        title = title,
                        reasons = reasons
                    )
                )
                continue
            }

            val examTracksCsv = extractExamTracksCsv(itemObj)
            val confidenceTag = resolveConfidenceTag(itemObj, guidelineMatrix, doseMonitoring)
            val ethiopianSummary = guidelineMatrix.joinToString(" | ") {
                "${it.issue}: Ethiopian STG 2021 (${it.ethiopianStg2021}) vs ${it.international} (${it.year}) [${it.tag}]"
            }

            val vignette = VignetteEntity(
                id = id,
                subjectTrackId = subjectTrack.id,
                examTracksCsv = examTracksCsv,
                confidenceTag = confidenceTag,
                title = title,
                clinicalVignette = stem,
                optionA = parsedOptions["A"].orEmpty(),
                optionB = parsedOptions["B"].orEmpty(),
                optionC = parsedOptions["C"].orEmpty(),
                optionD = parsedOptions["D"].orEmpty(),
                optionE = parsedOptions["E"].orEmpty(),
                correctOption = correctOption,
                phase1ProbeHint = probe,
                phase2DeductiveChain = deductiveChain.mapIndexed { idx, step -> "${idx + 1}. $step" }.joinToString("\n"),
                phase3DistractorAudit = optionAnalysis.joinToString(";;") { item ->
                    "${item.optionLetter}||${item.verdict}: ${item.reason} | Correct if: ${item.scenarioWhereCorrect}"
                },
                phase4RevisionRows = guidelineMatrix.joinToString(";;") { row ->
                    "${row.issue}||${row.international} (${row.year})||${row.ethiopianStg2021} [${row.tag}]"
                },
                ethiopianVsInternational = ethiopianSummary,
                phase5SynapseLink = pearl,
                similarConceptFollowup = transferQuestion,
                isAiGenerated = false,
                createdAt = nowMillis
            )

            val detail = VignetteCaseDetailEntity(
                vignetteId = id,
                status = VignetteCaseDetailStatus.DRAFT,
                sourceFile = fileName,
                sourceItemNo = sourceItemNo,
                probe = probe,
                deductiveChainJson = CaseDetailJsonCodec.encodeDeductiveChain(deductiveChain),
                optionAnalysisJson = CaseDetailJsonCodec.encodeOptionAnalysis(optionAnalysis),
                threeWayJson = CaseDetailJsonCodec.encodeThreeWay(threeWay),
                guidelineMatrixJson = CaseDetailJsonCodec.encodeGuidelineMatrix(guidelineMatrix),
                doseMonitoringJson = CaseDetailJsonCodec.encodeDoseMonitoring(doseMonitoring),
                transferQuestion = transferQuestion,
                pearl = pearl,
                verifiedBy = "",
                verifiedOn = 0L
            )

            accepted.add(AcceptedImportedQuestion(vignette = vignette, detail = detail))
        }

        return QuestionJsonParseResult(
            totalItemsInFile = total,
            accepted = accepted,
            rejected = rejected
        )
    }

    private fun extractOptions(
        itemObj: JSONObject,
        reasons: MutableList<String>
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val optionsObj = itemObj.optJSONObject("options")
        if (optionsObj != null) {
            val keys = optionsObj.keys()
            val unexpected = mutableListOf<String>()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val upper = rawKey.trim().uppercase()
                if (upper !in EXPECTED_OPTION_LETTERS) {
                    unexpected.add(rawKey)
                } else {
                    result[upper] = optionsObj.optString(rawKey, "").trim()
                }
            }
            if (unexpected.isNotEmpty()) {
                reasons.add("Unexpected option key(s): ${unexpected.joinToString(", ")}. Exactly A-E required.")
            }
        } else {
            EXPECTED_OPTION_LETTERS.forEach { letter ->
                val value = listOf(
                    itemObj.optString("option$letter", ""),
                    itemObj.optString("option_${letter.lowercase()}", "")
                ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                if (value.isNotEmpty()) {
                    result[letter] = value
                }
            }
        }

        val missingOrBlank = EXPECTED_OPTION_LETTERS.filter { result[it].isNullOrBlank() }
        if (missingOrBlank.isNotEmpty()) {
            reasons.add("Options must contain exactly 5 non-empty choices A-E (missing/blank: ${missingOrBlank.joinToString(", ")}).")
        }
        return result
    }

    private fun extractDeductiveChain(
        itemObj: JSONObject,
        reasons: MutableList<String>
    ): List<String> {
        val arr = itemObj.optJSONArray("deductive_chain")
        if (arr == null) {
            reasons.add("'deductive_chain' must be a JSON array of 3 to 5 steps.")
            return emptyList()
        }
        val steps = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val raw = arr.opt(i)
            val text = when (raw) {
                is String -> raw.trim()
                is JSONObject -> listOf(
                    raw.optString("text", ""),
                    raw.optString("step", ""),
                    raw.optString("reasoning", "")
                ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                else -> ""
            }
            if (text.isEmpty()) {
                reasons.add("'deductive_chain' step ${i + 1} is empty.")
            } else {
                steps.add(text)
            }
        }
        if (arr.length() !in 3..5) {
            reasons.add("'deductive_chain' must have 3 to 5 steps (found ${arr.length()}).")
        }
        return steps
    }

    private fun extractOptionAnalysis(
        itemObj: JSONObject,
        reasons: MutableList<String>
    ): List<OptionAnalysisItem> {
        val arr = itemObj.optJSONArray("option_analysis")
        if (arr == null) {
            reasons.add("'option_analysis' must be a JSON array of exactly 5 objects.")
            return emptyList()
        }
        if (arr.length() != 5) {
            reasons.add("'option_analysis' must have exactly 5 objects (found ${arr.length()}).")
        }
        val items = mutableListOf<OptionAnalysisItem>()
        val lettersSeen = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i)
            if (obj == null) {
                reasons.add("'option_analysis[${i}]' is not a JSON object.")
                continue
            }
            val letter = obj.optString("option_letter", "").trim().uppercase()
            val verdict = obj.optString("verdict", "").trim()
            val reason = obj.optString("reason", "").trim()
            val scenario = obj.optString("scenario_where_correct", "").trim()

            if (letter !in EXPECTED_OPTION_LETTERS) {
                reasons.add("'option_analysis[$i].option_letter' must be A-E (found '$letter').")
            } else {
                lettersSeen.add(letter)
            }
            if (verdict.isEmpty()) reasons.add("'option_analysis[$i].verdict' is missing/empty.")
            if (reason.isEmpty()) reasons.add("'option_analysis[$i].reason' is missing/empty.")
            if (scenario.isEmpty()) reasons.add("'option_analysis[$i].scenario_where_correct' is missing/empty.")

            items.add(
                OptionAnalysisItem(
                    optionLetter = letter,
                    verdict = verdict,
                    reason = reason,
                    scenarioWhereCorrect = scenario
                )
            )
        }
        if (lettersSeen.toSet() != EXPECTED_OPTION_LETTERS.toSet() || lettersSeen.size != 5) {
            reasons.add("'option_analysis' must cover each option letter A, B, C, D, E exactly once.")
        }
        return items
    }

    private fun extractThreeWay(
        itemObj: JSONObject,
        reasons: MutableList<String>
    ): ThreeWayBranch? {
        val obj = itemObj.optJSONObject("three_way")
        if (obj == null) {
            reasons.add("Missing 'three_way' object.")
            return null
        }
        val initialStep = obj.optString("initial_step", "").trim()
        val nextBestStep = obj.optString("next_best_step", "").trim()
        val confirmatoryTest = obj.optString("confirmatory_test", "").trim()
        if (initialStep.isEmpty()) reasons.add("'three_way.initial_step' is missing/empty.")
        if (nextBestStep.isEmpty()) reasons.add("'three_way.next_best_step' is missing/empty.")
        if (confirmatoryTest.isEmpty()) reasons.add("'three_way.confirmatory_test' is missing/empty.")
        return if (initialStep.isNotEmpty() && nextBestStep.isNotEmpty() && confirmatoryTest.isNotEmpty()) {
            ThreeWayBranch(
                initialStep = initialStep,
                nextBestStep = nextBestStep,
                confirmatoryTest = confirmatoryTest
            )
        } else {
            null
        }
    }

    private fun extractGuidelineMatrix(
        itemObj: JSONObject,
        reasons: MutableList<String>
    ): List<GuidelineMatrixRow> {
        val arr = itemObj.optJSONArray("guideline_matrix")
        if (arr == null || arr.length() == 0) {
            reasons.add("'guideline_matrix' must be a non-empty JSON array.")
            return emptyList()
        }
        val rows = mutableListOf<GuidelineMatrixRow>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i)
            if (obj == null) {
                reasons.add("'guideline_matrix[$i]' is not a JSON object.")
                continue
            }
            val issue = obj.optString("issue", "").trim()
            val ethiopian = obj.optString("ethiopian_stg_2021", "").trim()
            val international = obj.optString("international", "").trim()
            val year = obj.optString("year", "").trim()
            val tag = obj.optString("tag", "").trim()

            if (issue.isEmpty()) reasons.add("'guideline_matrix[$i].issue' is missing/empty.")
            if (ethiopian.isEmpty()) reasons.add("'guideline_matrix[$i].ethiopian_stg_2021' is missing/empty.")
            if (international.isEmpty()) reasons.add("'guideline_matrix[$i].international' is missing/empty.")
            if (year.isEmpty()) reasons.add("'guideline_matrix[$i].year' is missing/empty.")
            if (tag.isEmpty()) reasons.add("'guideline_matrix[$i].tag' is missing/empty.")

            rows.add(
                GuidelineMatrixRow(
                    issue = issue,
                    ethiopianStg2021 = ethiopian,
                    international = international,
                    year = year,
                    tag = tag
                )
            )
        }
        return rows
    }

    private fun extractDoseMonitoring(
        itemObj: JSONObject,
        reasons: MutableList<String>
    ): DoseMonitoringSpec? {
        val obj = itemObj.optJSONObject("dose_monitoring")
        if (obj == null) {
            reasons.add("Missing 'dose_monitoring' object.")
            return null
        }
        val agent = obj.optString("agent", "").trim()
        val dose = obj.optString("dose", "").trim()
        val route = obj.optString("route", "").trim()
        val duration = obj.optString("duration", "").trim()
        val monitoring = obj.optString("monitoring", "").trim()
        val contraindication = obj.optString("contraindication", "").trim()
        val tag = obj.optString("tag", "").trim()

        if (agent.isEmpty()) reasons.add("'dose_monitoring.agent' is missing/empty.")
        if (dose.isEmpty()) reasons.add("'dose_monitoring.dose' is missing/empty.")
        if (route.isEmpty()) reasons.add("'dose_monitoring.route' is missing/empty.")
        if (duration.isEmpty()) reasons.add("'dose_monitoring.duration' is missing/empty.")
        if (monitoring.isEmpty()) reasons.add("'dose_monitoring.monitoring' is missing/empty.")
        if (contraindication.isEmpty()) reasons.add("'dose_monitoring.contraindication' is missing/empty.")
        if (tag.isEmpty()) reasons.add("'dose_monitoring.tag' is missing/empty.")

        return if (agent.isNotEmpty() && dose.isNotEmpty() && route.isNotEmpty() &&
            duration.isNotEmpty() && monitoring.isNotEmpty() && contraindication.isNotEmpty() &&
            tag.isNotEmpty()
        ) {
            DoseMonitoringSpec(
                agent = agent,
                dose = dose,
                route = route,
                duration = duration,
                monitoring = monitoring,
                contraindication = contraindication,
                tag = tag
            )
        } else {
            null
        }
    }

    private fun extractExamTracksCsv(itemObj: JSONObject): String {
        val arr = itemObj.optJSONArray("exam_tracks") ?: itemObj.optJSONArray("examTracks")
        if (arr != null && arr.length() > 0) {
            val parts = (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx, "").trim().takeIf { it.isNotEmpty() }
            }
            if (parts.isNotEmpty()) return parts.joinToString(", ")
        }
        val str = listOf(
            itemObj.optString("exam_tracks", ""),
            itemObj.optString("examTracks", ""),
            itemObj.optString("examTracksCsv", "")
        ).firstOrNull { it.isNotBlank() }?.trim()
        return str?.takeIf { it.isNotEmpty() } ?: "Step 3, ERMP 2027"
    }

    private fun resolveConfidenceTag(
        itemObj: JSONObject,
        guidelineMatrix: List<GuidelineMatrixRow>,
        doseMonitoring: DoseMonitoringSpec
    ): String {
        val explicit = listOf(
            itemObj.optString("confidence_tag", ""),
            itemObj.optString("confidenceTag", "")
        ).firstOrNull { it.isNotBlank() }?.trim()?.uppercase()
        if (explicit != null) {
            ConfidenceTag.entries.firstOrNull { it.name == explicit }?.let { return it.name }
        }
        val tags = guidelineMatrix.map { it.tag.uppercase() } + doseMonitoring.tag.uppercase()
        return when {
            tags.any { it.contains("CONTEST") } -> ConfidenceTag.CONTESTED.name
            tags.any { it.contains("CHECK") } -> ConfidenceTag.CHECK.name
            else -> ConfidenceTag.HIGH.name
        }
    }

    fun resolveSubjectTrack(raw: String): SubjectTrack? {
        val normalized = raw.trim().lowercase()
        if (normalized.isEmpty()) return null
        SubjectTrack.entries.firstOrNull {
            it.id.equals(normalized, ignoreCase = true) ||
                it.name.equals(normalized, ignoreCase = true) ||
                it.displayName.equals(normalized, ignoreCase = true) ||
                it.shortName.equals(normalized, ignoreCase = true)
        }?.let { return it }

        return when (normalized) {
            "im", "medicine", "internal_med", "internal medicine" -> SubjectTrack.INTERNAL_MEDICINE
            "obgyn", "ob/gyn", "obs/gyn", "ob-gyn", "obstetrics", "gynecology", "obstetrics and gynecology" ->
                SubjectTrack.GYNOBS
            "peds", "paeds", "paediatrics", "pediatric" -> SubjectTrack.PEDIATRICS
            "gen_surg", "general surgery", "surgical" -> SubjectTrack.SURGERY
            "derm" -> SubjectTrack.DERMATOLOGY
            "psych" -> SubjectTrack.PSYCHIATRY
            "ophtho", "opthal", "ophthalmology" -> SubjectTrack.OPHTHALMOLOGY
            "misc", "miscellaneous", "radiology", "fmt", "biostats", "forensics", "biostatistics" ->
                SubjectTrack.MISCELLANEOUS
            "medical ethics", "bioethics" -> SubjectTrack.ETHICS
            "orl", "otorhinolaryngology" -> SubjectTrack.ENT
            else -> null
        }
    }
}
