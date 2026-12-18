package com.example.data.local

import com.example.data.model.CitationWarningItem
import com.example.data.model.RejectedQuestionItem
import com.example.data.model.SubjectTrack
import com.example.importer.VignetteImportAdapter
import com.example.importer.VignetteValidator

data class AcceptedImportedQuestion(
    val vignette: VignetteEntity,
    val detail: VignetteCaseDetailEntity,
    val citationAudit: VignetteCitationAuditEntity? = null
)

data class QuestionJsonParseResult(
    val totalItemsInFile: Int,
    val accepted: List<AcceptedImportedQuestion>,
    val rejected: List<RejectedQuestionItem>,
    val fatalError: String? = null,
    val citationWarnings: List<CitationWarningItem> = emptyList()
)

object QuestionJsonImporter {

    fun parseAndValidateBatch(
        fileName: String,
        rawJson: String,
        nowMillis: Long = System.currentTimeMillis()
    ): QuestionJsonParseResult {
        val adapted = VignetteImportAdapter.adaptBatch(rawJson)
        return VignetteValidator.validateBatch(
            fileName = fileName,
            adaptedBatch = adapted,
            nowMillis = nowMillis
        )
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
