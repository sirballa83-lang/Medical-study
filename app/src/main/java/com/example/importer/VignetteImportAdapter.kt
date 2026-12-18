package com.example.importer

import com.example.data.model.MAX_QUESTION_IMPORT_ITEMS
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

data class AdaptedOptionAnalysisRaw(
    val optionLetter: String,
    val verdict: String,
    val reason: String,
    val scenarioWhereCorrect: String
)

data class AdaptedThreeWayRaw(
    val initialStep: String,
    val nextBestStep: String,
    val confirmatoryTest: String
)

data class AdaptedGuidelineRowRaw(
    val issue: String,
    val ethiopianStg: String,
    val international: String,
    val year: String,
    val tag: String
)

data class AdaptedDoseMonitoringRaw(
    val agent: String,
    val dose: String,
    val route: String,
    val duration: String,
    val monitoring: String,
    val contraindication: String,
    val tag: String
)

data class AdaptedQuestionItem(
    val itemIndex: Int,
    val sourceItemNo: Int,
    val id: String,
    val title: String,
    val rawSubject: String,
    val stem: String,
    val optionsMap: Map<String, String>,
    val correctOption: String,
    val adapterErrors: List<String>,
    val probe: String,
    val hasDeductiveChainArray: Boolean,
    val deductiveChainRawCount: Int,
    val deductiveChainSteps: List<String>,
    val deductiveChainEmptyIndices: List<Int>,
    val hasOptionAnalysisArray: Boolean,
    val optionAnalysisRawCount: Int,
    val optionAnalysisItems: List<AdaptedOptionAnalysisRaw>,
    val optionAnalysisInvalidIndices: List<Int>,
    val threeWay: AdaptedThreeWayRaw?,
    val threeWayPresent: Boolean,
    val guidelineMatrix: List<AdaptedGuidelineRowRaw>,
    val hasGuidelineMatrixArray: Boolean,
    val guidelineMatrixInvalidIndices: List<Int>,
    val doseMonitoring: AdaptedDoseMonitoringRaw?,
    val doseMonitoringPresent: Boolean,
    val transferQuestion: String,
    val pearl: String,
    val examTracksCsv: String,
    val explicitConfidenceTag: String,
    val rawCitationTexts: List<String>,
    val rawItemText: String
)

data class AdaptedBatchResult(
    val totalItemsInFile: Int,
    val items: List<AdaptedQuestionItem>,
    val fatalError: String? = null
)

object VignetteImportAdapter {

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val EXPECTED_LETTERS = listOf("A", "B", "C", "D", "E")

    fun adaptBatch(rawJson: String): AdaptedBatchResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return AdaptedBatchResult(
                totalItemsInFile = 0,
                items = emptyList(),
                fatalError = "Selected JSON file is empty."
            )
        }

        val root = try {
            json.parseToJsonElement(trimmed)
        } catch (e: Exception) {
            return AdaptedBatchResult(
                totalItemsInFile = 0,
                items = emptyList(),
                fatalError = "Invalid JSON syntax: ${e.message ?: "parse error"}"
            )
        }

        val itemsArray: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                val questionsEl = root["questions"]
                val itemsEl = root["items"]
                when {
                    questionsEl is JsonArray -> questionsEl
                    itemsEl is JsonArray -> itemsEl
                    else -> {
                        return AdaptedBatchResult(
                            totalItemsInFile = 0,
                            items = emptyList(),
                            fatalError = "JSON must be an array of questions or an object containing a 'questions' array."
                        )
                    }
                }
            }
            else -> {
                return AdaptedBatchResult(
                    totalItemsInFile = 0,
                    items = emptyList(),
                    fatalError = "Invalid JSON root structure."
                )
            }
        }

        val total = itemsArray.size
        if (total == 0) {
            return AdaptedBatchResult(
                totalItemsInFile = 0,
                items = emptyList(),
                fatalError = "JSON batch contains 0 questions."
            )
        }
        if (total > MAX_QUESTION_IMPORT_ITEMS) {
            return AdaptedBatchResult(
                totalItemsInFile = total,
                items = emptyList(),
                fatalError = "Batch exceeds maximum of $MAX_QUESTION_IMPORT_ITEMS items per import (found $total). Split the file into batches of 100 or fewer."
            )
        }

        val adapted = itemsArray.mapIndexed { idx, element ->
            adaptSingleItem(itemIndex = idx + 1, element = element)
        }
        return AdaptedBatchResult(
            totalItemsInFile = total,
            items = adapted,
            fatalError = null
        )
    }

    private fun adaptSingleItem(itemIndex: Int, element: JsonElement): AdaptedQuestionItem {
        val obj = element as? JsonObject
        if (obj == null) {
            return AdaptedQuestionItem(
                itemIndex = itemIndex,
                sourceItemNo = itemIndex,
                id = "",
                title = "",
                rawSubject = "",
                stem = "",
                optionsMap = emptyMap(),
                correctOption = "",
                adapterErrors = listOf("Item #$itemIndex is not a JSON object."),
                probe = "",
                hasDeductiveChainArray = false,
                deductiveChainRawCount = 0,
                deductiveChainSteps = emptyList(),
                deductiveChainEmptyIndices = emptyList(),
                hasOptionAnalysisArray = false,
                optionAnalysisRawCount = 0,
                optionAnalysisItems = emptyList(),
                optionAnalysisInvalidIndices = emptyList(),
                threeWay = null,
                threeWayPresent = false,
                guidelineMatrix = emptyList(),
                hasGuidelineMatrixArray = false,
                guidelineMatrixInvalidIndices = emptyList(),
                doseMonitoring = null,
                doseMonitoringPresent = false,
                transferQuestion = "",
                pearl = "",
                examTracksCsv = "Step 3, ERMP 2027",
                explicitConfidenceTag = "",
                rawCitationTexts = emptyList(),
                rawItemText = element.toString()
            )
        }

        val adapterErrors = mutableListOf<String>()

        val id = firstString(obj, "id")
        val title = firstString(obj, "title")
        val rawSubject = firstString(obj, "subject", "subject_track_id", "subjectTrackId")
        val sourceItemNo = intOrNull(obj["source_item_no"])?.takeIf { it > 0 } ?: itemIndex
        val stem = firstString(obj, "stem", "clinical_vignette", "clinicalVignette")
        val probe = firstString(obj, "probe")
        val transferQuestion = firstString(obj, "transfer_question", "transferQuestion")
        val pearl = firstString(obj, "pearl")
        val explicitConfidenceTag = firstString(obj, "confidence_tag", "confidenceTag")

        val (optionsMap, correctOption) = extractOptionsAndCorrect(obj, adapterErrors)

        val deductiveEl = obj["deductive_chain"]
        val deductiveArr = deductiveEl as? JsonArray
        val deductiveSteps = mutableListOf<String>()
        val deductiveEmptyIndices = mutableListOf<Int>()
        if (deductiveArr != null) {
            deductiveArr.forEachIndexed { idx, stepEl ->
                val text = when (stepEl) {
                    is JsonPrimitive -> stepEl.contentOrNull?.trim().orEmpty()
                    is JsonObject -> firstString(stepEl, "text", "step", "reasoning")
                    else -> ""
                }
                if (text.isEmpty()) {
                    deductiveEmptyIndices.add(idx + 1)
                } else {
                    deductiveSteps.add(text)
                }
            }
        }

        val optAnalysisEl = obj["option_analysis"]
        val optAnalysisArr = optAnalysisEl as? JsonArray
        val optAnalysisItems = mutableListOf<AdaptedOptionAnalysisRaw>()
        val optAnalysisInvalidIndices = mutableListOf<Int>()
        if (optAnalysisArr != null) {
            optAnalysisArr.forEachIndexed { idx, itemEl ->
                val itemObj = itemEl as? JsonObject
                if (itemObj == null) {
                    optAnalysisInvalidIndices.add(idx)
                } else {
                    optAnalysisItems.add(
                        AdaptedOptionAnalysisRaw(
                            optionLetter = firstString(itemObj, "option_letter", "letter", "optionLetter").uppercase(),
                            verdict = firstString(itemObj, "verdict"),
                            reason = firstString(itemObj, "reason"),
                            scenarioWhereCorrect = firstString(itemObj, "scenario_where_correct", "scenarioWhereCorrect")
                        )
                    )
                }
            }
        }

        val threeWayObj = obj["three_way"] as? JsonObject
        val threeWayRaw = threeWayObj?.let {
            AdaptedThreeWayRaw(
                initialStep = firstString(it, "initial_step", "initialStep"),
                nextBestStep = firstString(it, "next_best_step", "nextBestStep"),
                confirmatoryTest = firstString(it, "confirmatory_test", "confirmatoryTest")
            )
        }

        val matrixEl = obj["guideline_matrix"]
        val matrixArr = matrixEl as? JsonArray
        val matrixRows = mutableListOf<AdaptedGuidelineRowRaw>()
        val matrixInvalidIndices = mutableListOf<Int>()
        if (matrixArr != null) {
            matrixArr.forEachIndexed { idx, rowEl ->
                val rowObj = rowEl as? JsonObject
                if (rowObj == null) {
                    matrixInvalidIndices.add(idx)
                } else {
                    matrixRows.add(
                        AdaptedGuidelineRowRaw(
                            issue = firstString(rowObj, "issue"),
                            ethiopianStg = firstString(rowObj, "ethiopian_stg_2021", "ethiopian_stg", "ethiopianStg2021", "ethiopianStg"),
                            international = firstString(rowObj, "international"),
                            year = firstString(rowObj, "year"),
                            tag = firstString(rowObj, "tag")
                        )
                    )
                }
            }
        }

        val doseObj = obj["dose_monitoring"] as? JsonObject
        val doseRaw = doseObj?.let {
            AdaptedDoseMonitoringRaw(
                agent = firstString(it, "agent"),
                dose = firstString(it, "dose"),
                route = firstString(it, "route"),
                duration = firstString(it, "duration"),
                monitoring = firstString(it, "monitoring"),
                contraindication = firstString(it, "contraindication"),
                tag = firstString(it, "tag")
            )
        }

        val examTracksCsv = extractExamTracksCsv(obj)
        val rawCitationTexts = collectCitationTexts(obj, matrixRows)

        return AdaptedQuestionItem(
            itemIndex = itemIndex,
            sourceItemNo = sourceItemNo,
            id = id,
            title = title,
            rawSubject = rawSubject,
            stem = stem,
            optionsMap = optionsMap,
            correctOption = correctOption,
            adapterErrors = adapterErrors,
            probe = probe,
            hasDeductiveChainArray = deductiveArr != null,
            deductiveChainRawCount = deductiveArr?.size ?: 0,
            deductiveChainSteps = deductiveSteps,
            deductiveChainEmptyIndices = deductiveEmptyIndices,
            hasOptionAnalysisArray = optAnalysisArr != null,
            optionAnalysisRawCount = optAnalysisArr?.size ?: 0,
            optionAnalysisItems = optAnalysisItems,
            optionAnalysisInvalidIndices = optAnalysisInvalidIndices,
            threeWay = threeWayRaw,
            threeWayPresent = threeWayObj != null,
            guidelineMatrix = matrixRows,
            hasGuidelineMatrixArray = matrixArr != null,
            guidelineMatrixInvalidIndices = matrixInvalidIndices,
            doseMonitoring = doseRaw,
            doseMonitoringPresent = doseObj != null,
            transferQuestion = transferQuestion,
            pearl = pearl,
            examTracksCsv = examTracksCsv,
            explicitConfidenceTag = explicitConfidenceTag,
            rawCitationTexts = rawCitationTexts,
            rawItemText = obj.toString()
        )
    }

    private fun extractOptionsAndCorrect(
        obj: JsonObject,
        errors: MutableList<String>
    ): Pair<Map<String, String>, String> {
        val optionsEl = obj["options"]
        val result = linkedMapOf<String, String>()
        var derivedCorrectFromList: String? = null

        val explicitCorrect = firstString(obj, "correct", "correct_option", "correctOption").uppercase()

        when (optionsEl) {
            is JsonArray -> {
                if (optionsEl.size != 5) {
                    errors.add("Options list must have exactly 5 entries (found ${optionsEl.size}).")
                }
                val correctLetters = mutableListOf<String>()
                val duplicateLabels = mutableListOf<String>()
                val unexpectedLabels = mutableListOf<String>()

                optionsEl.forEachIndexed { idx, el ->
                    val optObj = el as? JsonObject
                    if (optObj == null) {
                        errors.add("Option entry #${idx + 1} is not a JSON object.")
                    } else {
                        val rawLabel = firstString(optObj, "label", "option_letter", "letter")
                        val label = rawLabel.uppercase()
                        val text = firstString(optObj, "text", "value")
                        val isCorrect = (optObj["correct"] as? JsonPrimitive)?.booleanOrNull == true

                        if (label !in EXPECTED_LETTERS) {
                            unexpectedLabels.add(rawLabel.ifEmpty { "#${idx + 1}" })
                        } else {
                            if (result.containsKey(label)) {
                                duplicateLabels.add(label)
                            }
                            result[label] = text
                            if (isCorrect) {
                                correctLetters.add(label)
                            }
                        }
                    }
                }

                if (unexpectedLabels.isNotEmpty()) {
                    errors.add("Unexpected option label(s): ${unexpectedLabels.joinToString(", ")}. Exactly A-E required.")
                }
                if (duplicateLabels.isNotEmpty()) {
                    errors.add("Duplicate option label(s): ${duplicateLabels.distinct().joinToString(", ")}.")
                }

                if (optionsEl.size == 5 && unexpectedLabels.isEmpty() && duplicateLabels.isEmpty()) {
                    when {
                        correctLetters.isEmpty() ->
                            errors.add("Options list must mark exactly 1 option as 'correct: true' (found 0).")
                        correctLetters.size > 1 ->
                            errors.add("Options list must mark exactly 1 option as 'correct: true' (found ${correctLetters.size}: ${correctLetters.joinToString(", ")}).")
                        else -> derivedCorrectFromList = correctLetters.first()
                    }
                }

                if (derivedCorrectFromList != null && explicitCorrect.isNotEmpty() && explicitCorrect != derivedCorrectFromList) {
                    errors.add("Explicit 'correct' ('$explicitCorrect') does not match option marked 'correct: true' ('$derivedCorrectFromList').")
                }
            }

            is JsonObject -> {
                val unexpected = mutableListOf<String>()
                for ((rawKey, valueEl) in optionsEl) {
                    val upper = rawKey.trim().uppercase()
                    if (upper !in EXPECTED_LETTERS) {
                        unexpected.add(rawKey)
                    } else {
                        val text = (valueEl as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        result[upper] = text
                    }
                }
                if (unexpected.isNotEmpty()) {
                    errors.add("Unexpected option key(s): ${unexpected.joinToString(", ")}. Exactly A-E required.")
                }
            }

            else -> {
                for (letter in EXPECTED_LETTERS) {
                    val value = firstString(obj, "option$letter", "option_${letter.lowercase()}")
                    if (value.isNotEmpty()) {
                        result[letter] = value
                    }
                }
            }
        }

        val missingOrBlank = EXPECTED_LETTERS.filter { result[it].isNullOrBlank() }
        if (missingOrBlank.isNotEmpty()) {
            errors.add("Options must contain exactly 5 non-empty choices A-E (missing/blank: ${missingOrBlank.joinToString(", ")}).")
        }

        val finalCorrect = derivedCorrectFromList ?: explicitCorrect
        return result to finalCorrect
    }

    private fun extractExamTracksCsv(obj: JsonObject): String {
        val arr = (obj["exam_tracks"] as? JsonArray) ?: (obj["examTracks"] as? JsonArray)
        if (arr != null && arr.isNotEmpty()) {
            val parts = arr.mapNotNull { el ->
                (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (parts.isNotEmpty()) return parts.joinToString(", ")
        }
        val str = firstString(obj, "exam_tracks", "examTracks", "examTracksCsv")
        return str.takeIf { it.isNotEmpty() } ?: "Step 3, ERMP 2027"
    }

    private fun collectCitationTexts(
        obj: JsonObject,
        matrixRows: List<AdaptedGuidelineRowRaw>
    ): List<String> {
        val collected = mutableListOf<String>()
        matrixRows.forEachIndexed { idx, row ->
            if (row.ethiopianStg.isNotBlank()) {
                collected.add("guideline_matrix[${idx + 1}].ethiopian_stg: ${row.ethiopianStg}")
            }
            if (row.international.isNotBlank()) {
                collected.add("guideline_matrix[${idx + 1}].international: ${row.international}")
            }
            if (row.year.isNotBlank()) {
                collected.add("guideline_matrix[${idx + 1}].year: ${row.year}")
            }
        }

        listOf("citations", "references", "guideline_source", "source_citation", "source", "reference").forEach { key ->
            when (val el = obj[key]) {
                is JsonPrimitive -> {
                    val s = el.contentOrNull?.trim().orEmpty()
                    if (s.isNotEmpty()) collected.add("$key: $s")
                }
                is JsonArray -> {
                    el.forEachIndexed { idx, item ->
                        val s = when (item) {
                            is JsonPrimitive -> item.contentOrNull?.trim().orEmpty()
                            is JsonObject -> item.values.joinToString(" ") { v ->
                                (v as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                            }.trim()
                            else -> ""
                        }
                        if (s.isNotEmpty()) collected.add("$key[${idx + 1}]: $s")
                    }
                }
                else -> Unit
            }
        }
        return collected
    }

    private fun firstString(obj: JsonObject, vararg keys: String): String {
        for (key in keys) {
            val el = obj[key] as? JsonPrimitive ?: continue
            val value = el.contentOrNull?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return ""
    }

    private fun intOrNull(el: JsonElement?): Int? {
        return (el as? JsonPrimitive)?.intOrNull
    }
}
