package com.example.data.local

import com.example.data.ai.AiEvidenceProvenance
import com.example.data.model.AmbiguityStatus
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.ClinicalCertainty
import com.example.data.model.ConfidenceTag
import com.example.data.model.QuestionIntent
import com.example.data.model.ReasoningLevel
import com.example.data.model.SocraticDistractorDetail
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SubjectTrack
import com.example.data.model.sanitizeUpToDateReferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StoredDrillDetails(
    val subjectTrackId: String,
    val examTrackLabel: String,
    val diagnosisAndMechanism: String,
    val distractorEliminations: List<SocraticDistractorNote>,
    val threeWayDiscrimination: String,
    val doseAndMonitoring: String,
    val pearl: String,
    val guidelineSource: String,
    val questionLeadIn: String = "",
    val questionIntent: QuestionIntent = QuestionIntent.UNSPECIFIED,
    val reasoningLevel: ReasoningLevel = ReasoningLevel.THIRD_ORDER,
    val clinicalCertainty: ClinicalCertainty = ClinicalCertainty.WORKING_DIAGNOSIS,
    val ambiguityStatus: AmbiguityStatus = AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
    val ambiguityReason: String = "",
    val defensibleOptions: List<String> = emptyList(),
    val parallelInterventionsNote: String = "",
    val distractorDetails: List<SocraticDistractorDetail> = emptyList(),
    val clinicalValidationWarnings: List<String> = emptyList(),
    val isGroundingFallback: Boolean = false,
    val isClinicallyVerified: Boolean = true,
    val groundingSources: List<String> = emptyList(),
    val evidenceProvenance: AiEvidenceProvenance? = null,
    val socraticHints: List<String> = emptyList()
)

object TutorCaseCodec {

    private val OPTION_LETTERS = listOf("A", "B", "C", "D", "E")
    private val YEAR_REGEX = Regex("""\b(?:19|20)\d{2}\b""")

    fun fromDrillCase(
        drillCase: SocraticDrillCase,
        createdAt: Long = System.currentTimeMillis()
    ): TutorCaseEntity {
        val rawId = drillCase.id.trim().ifBlank {
            UUID.randomUUID().toString().replace("-", "").take(12)
        }
        val persistedId = if (rawId.startsWith("tutor_drill_")) rawId else "tutor_drill_$rawId"

        val optionsArray = JSONArray().apply {
            drillCase.options.forEach { option ->
                put(
                    JSONObject().apply {
                        put("letter", option.letter.trim().uppercase())
                        put("text", sanitizeUpToDateReferences(option.text.trim()))
                    }
                )
            }
        }

        val distractorsArray = JSONArray().apply {
            drillCase.distractorEliminations.forEach { note ->
                put(
                    JSONObject().apply {
                        put("letter", note.letter.trim().uppercase())
                        put("whenCorrect", sanitizeUpToDateReferences(note.whenCorrect.trim()))
                    }
                )
            }
        }

        val distractorDetailsArray = JSONArray().apply {
            drillCase.distractorDetails.forEach { detail ->
                put(
                    JSONObject().apply {
                        put("letter", detail.letter.trim().uppercase())
                        put("whyWrongHere", sanitizeUpToDateReferences(detail.whyWrongHere.trim()))
                        put("whyTempting", sanitizeUpToDateReferences(detail.whyTempting.trim()))
                        put("whenCorrect", sanitizeUpToDateReferences(detail.whenCorrect.trim()))
                    }
                )
            }
        }

        val fullJson = JSONObject().apply {
            put("mode", TutorCaseMode.DRILL)
            put("subjectTrackId", drillCase.subjectTrack.id)
            put("examTrackLabel", drillCase.examTrack.label)
            put("diagnosisAndMechanism", sanitizeUpToDateReferences(drillCase.diagnosisAndMechanism.trim()))
            put("distractorEliminations", distractorsArray)
            put("threeWayDiscrimination", sanitizeUpToDateReferences(drillCase.threeWayDiscrimination.trim()))
            put("doseAndMonitoring", sanitizeUpToDateReferences(drillCase.doseAndMonitoring.trim()))
            put("pearl", sanitizeUpToDateReferences(drillCase.pearl.trim()))
            put("guidelineSource", sanitizeUpToDateReferences(drillCase.guidelineSource.trim()))
            put("questionLeadIn", sanitizeUpToDateReferences(drillCase.questionLeadIn.trim()))
            put("questionIntent", drillCase.questionIntent.name)
            put("reasoningLevel", drillCase.reasoningLevel.name)
            put("clinicalCertainty", drillCase.clinicalCertainty.name)
            put("ambiguityStatus", drillCase.ambiguityStatus.name)
            put("ambiguityReason", sanitizeUpToDateReferences(drillCase.ambiguityReason.trim()))
            put("defensibleOptions", JSONArray().apply { drillCase.defensibleOptions.forEach { put(it) } })
            put("parallelInterventionsNote", sanitizeUpToDateReferences(drillCase.parallelInterventionsNote.trim()))
            put("distractorDetails", distractorDetailsArray)
            put("clinicalValidationWarnings", JSONArray().apply {
                drillCase.clinicalValidationWarnings.forEach { put(sanitizeUpToDateReferences(it)) }
            })
            put("isGroundingFallback", drillCase.isGroundingFallback)
            put("isClinicallyVerified", drillCase.isClinicallyVerified)
            put("groundingSources", JSONArray().apply {
                drillCase.groundingSources.forEach { put(it) }
            })
            if (drillCase.socraticHints.isNotEmpty()) {
                put("socraticHints", JSONArray().apply {
                    drillCase.socraticHints.forEach { put(sanitizeUpToDateReferences(it.trim())) }
                })
            }
            drillCase.resolvedProvenance().let { prov ->
                put("evidenceProvenance", prov.toJsonString())
            }
        }

        return TutorCaseEntity(
            id = persistedId,
            mode = TutorCaseMode.DRILL,
            topic = drillCase.topic.trim(),
            stemOrCase = sanitizeUpToDateReferences(drillCase.stem.trim()),
            optionsJson = optionsArray.toString(),
            answerLetter = drillCase.correctOption.trim().uppercase(),
            fullResponseJson = fullJson.toString(),
            createdAt = createdAt,
            savedToQbank = false
        )
    }

    fun fromCaseAnalysis(
        caseText: String,
        report: CaseAnalysisReport,
        subjectTrack: SubjectTrack,
        examTrack: com.example.data.model.ExamTrack,
        createdAt: Long = System.currentTimeMillis()
    ): TutorCaseEntity {
        val cleanReport = report.sanitized()
        val cleanCase = sanitizeUpToDateReferences(caseText.trim())
        val topicSnippet = cleanCase
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .trim()
            .replace(Regex("\\s+"), " ")
            .take(64)
        val topicLabel = if (topicSnippet.isNotBlank()) {
            "${subjectTrack.shortName} · $topicSnippet"
        } else {
            "${subjectTrack.shortName} Case Analysis"
        }

        val fullJson = JSONObject().apply {
            put("mode", TutorCaseMode.CASE)
            put("subjectTrackId", subjectTrack.id)
            put("examTrackLabel", examTrack.label)
            put("triageAndRedFlags", cleanReport.triageAndRedFlags)
            put("history", cleanReport.history)
            put("examinationWithVitals", cleanReport.examinationWithVitals)
            put("differential", cleanReport.differential)
            put("investigationsInTiers", cleanReport.investigationsInTiers)
            put("severityClassification", cleanReport.severityClassification)
            put("managementPhasesWithTimeTargets", cleanReport.managementPhasesWithTimeTargets)
            put("documentationSummary", cleanReport.documentationSummary)
            put("guidelineNotes", cleanReport.guidelineNotes)
            put("clinicalCertaintySummary", cleanReport.clinicalCertaintySummary)
            put("missingVariablesNote", cleanReport.missingVariablesNote)
            put("ambiguityStatus", cleanReport.ambiguityStatus.name)
            put("validationWarnings", JSONArray().apply { cleanReport.validationWarnings.forEach { put(it) } })
            put("isGroundingFallback", cleanReport.isGroundingFallback)
            put("groundingSources", JSONArray().apply {
                cleanReport.groundingSources.forEach { put(it) }
            })
            if (cleanReport.problemRepresentation.isNotBlank()) put("problemRepresentation", cleanReport.problemRepresentation)
            if (cleanReport.dominantSyndrome.isNotBlank()) put("dominantSyndrome", cleanReport.dominantSyndrome)
            if (cleanReport.mostLikelyDiagnosisAndCertainty.isNotBlank()) put("mostLikelyDiagnosisAndCertainty", cleanReport.mostLikelyDiagnosisAndCertainty)
            if (cleanReport.findingsInterpretation.isNotBlank()) put("findingsInterpretation", cleanReport.findingsInterpretation)
            if (cleanReport.decisionPoints.isNotBlank()) put("decisionPoints", cleanReport.decisionPoints)
            if (cleanReport.monitoringAndEscalation.isNotBlank()) put("monitoringAndEscalation", cleanReport.monitoringAndEscalation)
            if (cleanReport.followUpAndPrevention.isNotBlank()) put("followUpAndPrevention", cleanReport.followUpAndPrevention)
            if (cleanReport.learningPoints.isNotBlank()) put("learningPoints", cleanReport.learningPoints)
            cleanReport.resolvedProvenance().let { prov ->
                put("evidenceProvenance", prov.toJsonString())
            }
        }

        return TutorCaseEntity(
            id = "tutor_case_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            mode = TutorCaseMode.CASE,
            topic = topicLabel,
            stemOrCase = cleanCase,
            optionsJson = "[]",
            answerLetter = "",
            fullResponseJson = fullJson.toString(),
            createdAt = createdAt,
            savedToQbank = false
        )
    }

    fun parseOptions(optionsJson: String): List<SocraticDrillOption> {
        if (optionsJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(optionsJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val letter = obj.optString("letter").trim().uppercase()
                    val text = obj.optString("text").trim()
                    if (letter.isNotEmpty() || text.isNotEmpty()) {
                        add(SocraticDrillOption(letter = letter, text = text))
                    }
                }
            }
        }.getOrElse { emptyList() }
    }

    fun parseDrillDetails(fullResponseJson: String): StoredDrillDetails? {
        if (fullResponseJson.isBlank()) return null
        return runCatching {
            val obj = JSONObject(fullResponseJson)
            val distractorsArr = obj.optJSONArray("distractorEliminations")
            val distractors = buildList {
                if (distractorsArr != null) {
                    for (i in 0 until distractorsArr.length()) {
                        val entry = distractorsArr.optJSONObject(i) ?: continue
                        add(
                            SocraticDistractorNote(
                                letter = entry.optString("letter").trim().uppercase(),
                                whenCorrect = entry.optString("whenCorrect").trim()
                            )
                        )
                    }
                }
            }
            val detailsArr = obj.optJSONArray("distractorDetails")
            val distractorDetails = buildList {
                if (detailsArr != null) {
                    for (i in 0 until detailsArr.length()) {
                        val entry = detailsArr.optJSONObject(i) ?: continue
                        add(
                            SocraticDistractorDetail(
                                letter = entry.optString("letter").trim().uppercase(),
                                whyWrongHere = entry.optString("whyWrongHere").trim(),
                                whyTempting = entry.optString("whyTempting").trim(),
                                whenCorrect = entry.optString("whenCorrect").trim()
                            )
                        )
                    }
                }
            }
            val defensibleOpts = parseStringArray(obj.optJSONArray("defensibleOptions"))
            val warnings = parseStringArray(obj.optJSONArray("clinicalValidationWarnings"))
            StoredDrillDetails(
                subjectTrackId = obj.optString("subjectTrackId", SubjectTrack.INTERNAL_MEDICINE.id),
                examTrackLabel = obj.optString("examTrackLabel", "USMLE Step 3, ERMP 2027"),
                diagnosisAndMechanism = obj.optString("diagnosisAndMechanism").trim(),
                distractorEliminations = distractors,
                threeWayDiscrimination = obj.optString("threeWayDiscrimination").trim(),
                doseAndMonitoring = obj.optString("doseAndMonitoring").trim(),
                pearl = obj.optString("pearl").trim(),
                guidelineSource = obj.optString("guidelineSource").trim(),
                questionLeadIn = obj.optString("questionLeadIn").trim(),
                questionIntent = QuestionIntent.fromWire(obj.optString("questionIntent")),
                reasoningLevel = ReasoningLevel.fromWire(obj.optString("reasoningLevel")),
                clinicalCertainty = ClinicalCertainty.fromWire(obj.optString("clinicalCertainty")),
                ambiguityStatus = AmbiguityStatus.fromWire(obj.optString("ambiguityStatus")),
                ambiguityReason = obj.optString("ambiguityReason").trim(),
                defensibleOptions = defensibleOpts,
                parallelInterventionsNote = obj.optString("parallelInterventionsNote").trim(),
                distractorDetails = distractorDetails,
                clinicalValidationWarnings = warnings,
                isGroundingFallback = obj.optBoolean("isGroundingFallback", false),
                isClinicallyVerified = obj.optBoolean("isClinicallyVerified", true),
                groundingSources = parseStringArray(obj.optJSONArray("groundingSources")),
                evidenceProvenance = AiEvidenceProvenance.fromJsonString(obj.optString("evidenceProvenance")),
                socraticHints = parseStringArray(obj.optJSONArray("socraticHints"))
            )
        }.getOrNull()
    }

    fun parseCaseAnalysisReport(fullResponseJson: String): CaseAnalysisReport? {
        if (fullResponseJson.isBlank()) return null
        return runCatching {
            val obj = JSONObject(fullResponseJson)
            val triage = obj.optString("triageAndRedFlags").trim()
            val doc = obj.optString("documentationSummary").trim()
            if (triage.isEmpty() && doc.isEmpty()) return@runCatching null
            CaseAnalysisReport(
                triageAndRedFlags = triage,
                history = obj.optString("history").trim(),
                examinationWithVitals = obj.optString("examinationWithVitals").trim(),
                differential = obj.optString("differential").trim(),
                investigationsInTiers = obj.optString("investigationsInTiers").trim(),
                severityClassification = obj.optString("severityClassification").trim(),
                managementPhasesWithTimeTargets = obj.optString("managementPhasesWithTimeTargets").trim(),
                documentationSummary = doc,
                guidelineNotes = obj.optString("guidelineNotes").trim(),
                clinicalCertaintySummary = obj.optString("clinicalCertaintySummary").trim(),
                missingVariablesNote = obj.optString("missingVariablesNote").trim(),
                ambiguityStatus = AmbiguityStatus.fromWire(obj.optString("ambiguityStatus")),
                validationWarnings = parseStringArray(obj.optJSONArray("validationWarnings")),
                isGroundingFallback = obj.optBoolean("isGroundingFallback", false),
                groundingSources = parseStringArray(obj.optJSONArray("groundingSources")),
                evidenceProvenance = AiEvidenceProvenance.fromJsonString(obj.optString("evidenceProvenance")),
                problemRepresentation = obj.optString("problemRepresentation").trim(),
                dominantSyndrome = obj.optString("dominantSyndrome").trim(),
                mostLikelyDiagnosisAndCertainty = obj.optString("mostLikelyDiagnosisAndCertainty").trim(),
                findingsInterpretation = obj.optString("findingsInterpretation").trim(),
                decisionPoints = obj.optString("decisionPoints").trim(),
                monitoringAndEscalation = obj.optString("monitoringAndEscalation").trim(),
                followUpAndPrevention = obj.optString("followUpAndPrevention").trim(),
                learningPoints = obj.optString("learningPoints").trim()
            ).sanitized()
        }.getOrNull()
    }

    fun parseSubjectTrack(fullResponseJson: String): SubjectTrack? {
        if (fullResponseJson.isBlank()) return null
        return runCatching {
            val rawId = JSONObject(fullResponseJson).optString("subjectTrackId").trim()
            QuestionJsonImporter.resolveSubjectTrack(rawId)
        }.getOrNull()
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    /**
     * Converts a stored [TutorCaseEntity] into a JSON batch payload for [QuestionJsonImporter.parseAndValidateBatch]
     * (`VignetteImportAdapter.adaptBatch` + `VignetteValidator.validateBatch`), tagging `confidence_tag = "CHECK"`
     * and `source = "tutor"`. Incomplete drills or non-MCQ case analyses remain untouched so the validator rejects
     * them with exact field-level reasons.
     */
    fun toAdapterBatchJson(entity: TutorCaseEntity): String {
        val fullObj = runCatching { JSONObject(entity.fullResponseJson) }.getOrElse { JSONObject() }
        val subjectRaw = fullObj.optString("subjectTrackId", SubjectTrack.INTERNAL_MEDICINE.id)
        val examLabel = fullObj.optString("examTrackLabel", "Step 3, ERMP 2027")

        val itemObj = JSONObject().apply {
            put("id", entity.id.trim())
            put("title", entity.topic.trim())
            put("subject", subjectRaw)
            put("exam_tracks", examLabel)
            put("confidence_tag", ConfidenceTag.CHECK.name)
            put("source", "tutor")
            put("stem", entity.stemOrCase.trim())
        }

        if (entity.mode != TutorCaseMode.DRILL) {
            itemObj.put("options", JSONArray())
            itemObj.put("correct", entity.answerLetter.trim().uppercase())
            return JSONArray().put(itemObj).toString()
        }

        val options = parseOptions(entity.optionsJson)
        val details = parseDrillDetails(entity.fullResponseJson)
        val correctLetter = entity.answerLetter.trim().uppercase()

        val optionsObj = JSONObject()
        options.forEach { opt ->
            val letter = opt.letter.trim().uppercase()
            if (letter.isNotEmpty() && opt.text.isNotBlank()) {
                optionsObj.put(letter, opt.text.trim())
            }
        }
        itemObj.put("options", optionsObj)
        itemObj.put("correct", correctLetter)

        if (details == null) {
            return JSONArray().put(itemObj).toString()
        }

        val diag = details.diagnosisAndMechanism
        val threeWayText = details.threeWayDiscrimination
        val doseText = details.doseAndMonitoring
        val pearlText = details.pearl
        val guidelineText = details.guidelineSource

        if (diag.isNotBlank()) {
            itemObj.put(
                "probe",
                "Identify the diagnosis and next best step for ${entity.topic.ifBlank { "this clinical case" }}."
            )
        }

        val deductiveSteps = buildDeductiveChainSteps(
            diagnosisAndMechanism = diag,
            threeWayDiscrimination = threeWayText,
            doseAndMonitoring = doseText,
            pearl = pearlText
        )
        if (deductiveSteps.isNotEmpty()) {
            itemObj.put("deductive_chain", JSONArray().apply { deductiveSteps.forEach { put(it) } })
        }

        val distractorMap = details.distractorEliminations
            .associate { it.letter.trim().uppercase() to it.whenCorrect.trim() }
        val optionAnalysisArr = JSONArray()
        for (letter in OPTION_LETTERS) {
            if (letter == correctLetter) {
                if (diag.isNotBlank()) {
                    optionAnalysisArr.put(
                        JSONObject().apply {
                            put("option_letter", letter)
                            put("verdict", "CORRECT")
                            put("reason", diag)
                            put("scenario_where_correct", diag)
                        }
                    )
                }
            } else {
                val whenCorrect = distractorMap[letter].orEmpty()
                if (whenCorrect.isNotBlank()) {
                    optionAnalysisArr.put(
                        JSONObject().apply {
                            put("option_letter", letter)
                            put("verdict", "DISTRACTOR")
                            put("reason", "Not the best choice here; $whenCorrect")
                            put("scenario_where_correct", whenCorrect)
                        }
                    )
                }
            }
        }
        if (optionAnalysisArr.length() > 0) {
            itemObj.put("option_analysis", optionAnalysisArr)
        }

        if (threeWayText.isNotBlank()) {
            val (initialStep, nextBestStep, confirmatoryTest) = parseThreeWayFields(threeWayText)
            itemObj.put(
                "three_way",
                JSONObject().apply {
                    put("initial_step", initialStep)
                    put("next_best_step", nextBestStep)
                    put("confirmatory_test", confirmatoryTest)
                }
            )
        }

        if (diag.isNotBlank() && entity.topic.isNotBlank()) {
            val yearMatch = YEAR_REGEX.find(guidelineText)?.value ?: "Not verified"
            val ethiopianCell = if (guidelineText.contains("ethiopian", ignoreCase = true) ||
                guidelineText.contains("stg", ignoreCase = true)
            ) {
                guidelineText
            } else {
                "Not verified (check Ethiopian STG 2021)"
            }
            val intlCell = guidelineText.ifBlank { "Not verified" }
            itemObj.put(
                "guideline_matrix",
                JSONArray().put(
                    JSONObject().apply {
                        put("issue", entity.topic.trim())
                        put("ethiopian_stg_2021", ethiopianCell)
                        put("international", intlCell)
                        put("year", yearMatch)
                        put("tag", ConfidenceTag.CHECK.name)
                    }
                )
            )
        }

        if (doseText.isNotBlank()) {
            val parsedDose = parseDoseMonitoringFields(doseText)
            itemObj.put(
                "dose_monitoring",
                JSONObject().apply {
                    put("agent", parsedDose.agent)
                    put("dose", parsedDose.dose)
                    put("route", parsedDose.route)
                    put("duration", parsedDose.duration)
                    put("monitoring", parsedDose.monitoring)
                    put("contraindication", parsedDose.contraindication)
                    put("tag", ConfidenceTag.CHECK.name)
                }
            )
        }

        if (pearlText.isNotBlank() && threeWayText.isNotBlank()) {
            itemObj.put(
                "transfer_question",
                "Compare the initial stabilization step and confirmatory test in ${entity.topic.ifBlank { "this condition" }}."
            )
        }

        if (pearlText.isNotBlank()) {
            itemObj.put("pearl", pearlText)
        }

        if (details.groundingSources.isNotEmpty() && !details.isGroundingFallback) {
            itemObj.put("retrieved_grounding_sources", JSONArray().apply {
                details.groundingSources.forEach { put(it) }
            })
        }
        details.evidenceProvenance?.let { prov ->
            itemObj.put("ai_provenance_json", prov.toJsonString())
        }

        return JSONArray().put(itemObj).toString()
    }

    private fun buildDeductiveChainSteps(
        diagnosisAndMechanism: String,
        threeWayDiscrimination: String,
        doseAndMonitoring: String,
        pearl: String
    ): List<String> {
        val raw = mutableListOf<String>()
        if (diagnosisAndMechanism.isNotBlank()) {
            diagnosisAndMechanism.split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { raw.add(it) }
        }
        if (threeWayDiscrimination.isNotBlank()) raw.add(threeWayDiscrimination.trim())
        if (doseAndMonitoring.isNotBlank()) raw.add(doseAndMonitoring.trim())
        if (pearl.isNotBlank()) raw.add(pearl.trim())
        return raw.distinct().take(5)
    }

    private fun parseThreeWayFields(text: String): Triple<String, String, String> {
        val initialMatch = Regex(
            """(?i)(?:\(1\)|initial step|most appropriate initial step)\s*:?\s*([^.\n]+(?:\.[^.\n]+)?)"""
        ).find(text)?.groupValues?.getOrNull(1)?.trim()
        val nextMatch = Regex(
            """(?i)(?:\(2\)|next best step(?:\s+in\s+management)?)\s*:?\s*([^.\n]+(?:\.[^.\n]+)?)"""
        ).find(text)?.groupValues?.getOrNull(1)?.trim()
        val confirmMatch = Regex(
            """(?i)(?:\(3\)|(?:most accurate )?confirmatory test)\s*:?\s*([^.\n]+(?:\.[^.\n]+)?)"""
        ).find(text)?.groupValues?.getOrNull(1)?.trim()

        val sentences = text.split(Regex("(?<=[.!?])\\s+|;"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val initial = initialMatch?.ifBlank { null } ?: sentences.getOrNull(0) ?: text
        val next = nextMatch?.ifBlank { null } ?: sentences.getOrNull(1) ?: text
        val confirm = confirmMatch?.ifBlank { null } ?: sentences.getOrNull(2) ?: text
        return Triple(initial, next, confirm)
    }

    private data class ParsedDoseFields(
        val agent: String,
        val dose: String,
        val route: String,
        val duration: String,
        val monitoring: String,
        val contraindication: String
    )

    private fun parseDoseMonitoringFields(text: String): ParsedDoseFields {
        val clauses = text.split(Regex(";|\n|\\.\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val fallbackNote = "Not verified — see drill note: $text"
        val primaryClause = clauses.firstOrNull() ?: text
        val monitorClause = clauses.firstOrNull {
            it.contains("monitor", ignoreCase = true) || it.contains("check ", ignoreCase = true)
        } ?: fallbackNote
        val contraClause = clauses.firstOrNull {
            it.contains("avoid", ignoreCase = true) ||
                it.contains("contraindicat", ignoreCase = true) ||
                it.contains("caution", ignoreCase = true)
        } ?: fallbackNote
        val routeClause = clauses.firstOrNull {
            Regex("""\b(IV|IM|PO|SC|subcutaneous|oral|intravenous|topical|inhaled)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(it)
        } ?: fallbackNote
        val durationClause = clauses.firstOrNull {
            Regex("""\b(duration|for\s+\d+|days?|weeks?|hours?|months?)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(it)
        } ?: fallbackNote

        return ParsedDoseFields(
            agent = primaryClause,
            dose = primaryClause,
            route = routeClause,
            duration = durationClause,
            monitoring = monitorClause,
            contraindication = contraClause
        )
    }
}
