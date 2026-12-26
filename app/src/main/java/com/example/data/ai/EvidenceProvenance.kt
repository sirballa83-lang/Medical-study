package com.example.data.ai

import org.json.JSONArray
import org.json.JSONObject

enum class EvidenceProvenanceStatus(val label: String) {
    LIBRARY_AND_GOOGLE_SEARCH("Library + Google Search"),
    LIBRARY_SOURCES_RETRIEVED("Library Sources Retrieved"),
    GOOGLE_SEARCH_GROUNDED("Google Search Grounded"),
    MODEL_ONLY_NOT_EXTERNALLY_VERIFIED("Model Only – Not Externally Verified"),
    FALLBACK_MODEL_VERIFICATION_REQUIRED("Fallback Model – Verification Required"),
    EVIDENCE_RETRIEVAL_UNAVAILABLE("Evidence Retrieval Unavailable")
}

data class AiEvidenceProvenance(
    val primaryModelName: String,
    val activeModelName: String,
    val fallbackModelName: String? = null,
    val usedFallbackModel: Boolean = false,
    val searchToolAttached: Boolean = false,
    val searchInvoked: Boolean = false,
    val groundingMetadataReturned: Boolean = false,
    val externalSources: List<String> = emptyList(),
    val librarySources: List<String> = emptyList(),
    val libraryChunksCount: Int = 0,
    val structurallyValid: Boolean = true,
    val clinicallyReviewed: Boolean = false,
    val librarySupported: Boolean = false,
    val googleSearchGrounded: Boolean = false,
    val fallbackGenerated: Boolean = false,
    val notIndependentlyVerified: Boolean = true,
    val provenanceStatus: EvidenceProvenanceStatus = EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED,
    val externalReferences: List<RetrievedEvidenceReference> = emptyList(),
    val claimVerificationSummary: ClaimVerificationSummary? = null,
    val guidelineConflicts: List<GuidelineConflict> = emptyList(),
    val externalRetrievalUnavailable: Boolean = false,
    val snippetOnlyWarning: Boolean = false,
    val fullTextRetrievedCount: Int = 0,
    val abstractOnlyCount: Int = 0,
    val verifiedOfficialCount: Int = 0,
    val rejectedUnverifiedCount: Int = 0,
    val retrievalFromCache: Boolean = false,
    val clinicalValidationReport: ClinicalCorrectnessReport? = null,
    val primaryFailureReason: String? = null
) {
    val provenanceLabel: String
        get() = provenanceStatus.label

    fun toJsonString(): String = JSONObject().apply {
        put("primaryModelName", primaryModelName)
        put("activeModelName", activeModelName)
        fallbackModelName?.let { put("fallbackModelName", it) }
        put("usedFallbackModel", usedFallbackModel)
        put("searchToolAttached", searchToolAttached)
        put("searchInvoked", searchInvoked)
        put("groundingMetadataReturned", groundingMetadataReturned)
        put("externalSources", JSONArray().apply { externalSources.forEach { put(it) } })
        put("librarySources", JSONArray().apply { librarySources.forEach { put(it) } })
        put("libraryChunksCount", libraryChunksCount)
        put("structurallyValid", structurallyValid)
        put("clinicallyReviewed", clinicallyReviewed)
        put("librarySupported", librarySupported)
        put("googleSearchGrounded", googleSearchGrounded)
        put("fallbackGenerated", fallbackGenerated)
        put("notIndependentlyVerified", notIndependentlyVerified)
        put("provenanceStatus", provenanceStatus.name)
        put("provenanceLabel", provenanceLabel)
        if (externalReferences.isNotEmpty()) {
            put("externalReferences", RetrievedEvidenceReference.encodeList(externalReferences))
        }
        claimVerificationSummary?.let { put("claimVerificationSummary", it.toJsonObject()) }
        if (guidelineConflicts.isNotEmpty()) {
            put("guidelineConflicts", JSONArray().apply { guidelineConflicts.forEach { put(it.toJsonObject()) } })
        }
        put("externalRetrievalUnavailable", externalRetrievalUnavailable)
        put("snippetOnlyWarning", snippetOnlyWarning)
        put("fullTextRetrievedCount", fullTextRetrievedCount)
        put("abstractOnlyCount", abstractOnlyCount)
        put("verifiedOfficialCount", verifiedOfficialCount)
        put("rejectedUnverifiedCount", rejectedUnverifiedCount)
        put("retrievalFromCache", retrievalFromCache)
        clinicalValidationReport?.let { put("clinicalValidationReport", it.toJsonObject()) }
        primaryFailureReason?.takeIf { it.isNotBlank() }?.let { put("primaryFailureReason", it) }
    }.toString()

    companion object {
        fun fromJsonString(raw: String): AiEvidenceProvenance? {
            if (raw.isBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                val statusName = obj.optString("provenanceStatus")
                val status = EvidenceProvenanceStatus.entries.firstOrNull { it.name == statusName }
                    ?: EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED
                val claimObj = obj.optJSONObject("claimVerificationSummary")
                val conflictArr = obj.optJSONArray("guidelineConflicts")
                AiEvidenceProvenance(
                    primaryModelName = obj.optString("primaryModelName", "unknown"),
                    activeModelName = obj.optString("activeModelName", "unknown"),
                    fallbackModelName = obj.optString("fallbackModelName").takeIf { it.isNotBlank() },
                    usedFallbackModel = obj.optBoolean("usedFallbackModel", false),
                    searchToolAttached = obj.optBoolean("searchToolAttached", false),
                    searchInvoked = obj.optBoolean("searchInvoked", false),
                    groundingMetadataReturned = obj.optBoolean("groundingMetadataReturned", false),
                    externalSources = parseArray(obj.optJSONArray("externalSources")),
                    librarySources = parseArray(obj.optJSONArray("librarySources")),
                    libraryChunksCount = obj.optInt("libraryChunksCount", 0),
                    structurallyValid = obj.optBoolean("structurallyValid", true),
                    clinicallyReviewed = obj.optBoolean("clinicallyReviewed", false),
                    librarySupported = obj.optBoolean("librarySupported", false),
                    googleSearchGrounded = obj.optBoolean("googleSearchGrounded", false),
                    fallbackGenerated = obj.optBoolean("fallbackGenerated", false),
                    notIndependentlyVerified = obj.optBoolean("notIndependentlyVerified", true),
                    provenanceStatus = status,
                    externalReferences = RetrievedEvidenceReference.decodeList(obj.optJSONArray("externalReferences")),
                    claimVerificationSummary = claimObj?.let { ClaimVerificationSummary.fromJsonObject(it) },
                    guidelineConflicts = buildList {
                        if (conflictArr != null) {
                            for (i in 0 until conflictArr.length()) {
                                conflictArr.optJSONObject(i)?.let { add(GuidelineConflict.fromJsonObject(it)) }
                            }
                        }
                    },
                    externalRetrievalUnavailable = obj.optBoolean("externalRetrievalUnavailable", false),
                    snippetOnlyWarning = obj.optBoolean("snippetOnlyWarning", false),
                    fullTextRetrievedCount = obj.optInt("fullTextRetrievedCount", 0),
                    abstractOnlyCount = obj.optInt("abstractOnlyCount", 0),
                    verifiedOfficialCount = obj.optInt("verifiedOfficialCount", 0),
                    rejectedUnverifiedCount = obj.optInt("rejectedUnverifiedCount", 0),
                    retrievalFromCache = obj.optBoolean("retrievalFromCache", false),
                    clinicalValidationReport = obj.optJSONObject("clinicalValidationReport")?.let {
                        ClinicalCorrectnessReport.fromJsonObject(it)
                    },
                    primaryFailureReason = obj.optString("primaryFailureReason").takeIf { it.isNotBlank() }
                )
            }.getOrNull()
        }

        private fun parseArray(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }
    }
}

object EvidenceProvenanceResolver {

    fun resolve(
        primaryModelName: String,
        fallbackModelName: String? = "gemini-4-hydrogen",
        usedFallbackModel: Boolean = false,
        searchToolAttached: Boolean = false,
        searchInvoked: Boolean = false,
        groundingMetadataReturned: Boolean = false,
        externalSources: List<String> = emptyList(),
        librarySources: List<String> = emptyList(),
        libraryChunksCount: Int = librarySources.size,
        structurallyValid: Boolean = true,
        clinicallyReviewed: Boolean = false,
        retrievalUnavailable: Boolean = false,
        externalReferences: List<RetrievedEvidenceReference> = emptyList(),
        claimVerificationSummary: ClaimVerificationSummary? = null,
        guidelineConflicts: List<GuidelineConflict> = emptyList(),
        retrievalFromCache: Boolean = false,
        clinicalValidationReport: ClinicalCorrectnessReport? = null,
        primaryFailureReason: String? = null
    ): AiEvidenceProvenance {
        val cleanExternal = if (usedFallbackModel) {
            emptyList()
        } else {
            externalSources.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        }
        val cleanExternalRefs = if (usedFallbackModel) {
            externalReferences.filter {
                it.retrievalMethod == EvidenceRetrievalMethod.PUBMED_EUTILS_API ||
                    it.retrievalMethod == EvidenceRetrievalMethod.EUROPE_PMC_API ||
                    it.retrievalMethod == EvidenceRetrievalMethod.LOCAL_INDEXED_LIBRARY
            }
        } else {
            externalReferences
        }
        val cleanLibrary = librarySources.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val activeModel = if (usedFallbackModel) {
            fallbackModelName?.takeIf { it.isNotBlank() } ?: "fallback"
        } else {
            primaryModelName
        }

        val hasSearchGrounding = !usedFallbackModel &&
            searchToolAttached &&
            searchInvoked &&
            groundingMetadataReturned &&
            cleanExternal.isNotEmpty()

        val hasDirectApiEvidence = cleanExternalRefs.any {
            it.retrievalMethod == EvidenceRetrievalMethod.PUBMED_EUTILS_API ||
                it.retrievalMethod == EvidenceRetrievalMethod.EUROPE_PMC_API
        }

        val hasLibrarySupport = cleanLibrary.isNotEmpty() || libraryChunksCount > 0
        val snippetOnly = cleanExternalRefs.isNotEmpty() &&
            cleanExternalRefs.all {
                it.accessLevel == EvidenceAccessLevel.SEARCH_SNIPPET_ONLY ||
                    it.accessLevel == EvidenceAccessLevel.METADATA_ONLY ||
                    it.accessLevel.isInaccessible
            }
        val fullTextCount = cleanExternalRefs.count { it.accessLevel.isFullText }
        val abstractCount = cleanExternalRefs.count { it.accessLevel == EvidenceAccessLevel.ABSTRACT_ONLY }
        val officialCount = cleanExternalRefs.count {
            it.authenticityStatus == EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE
        }
        val rejectedCount = cleanExternalRefs.count {
            it.authenticityStatus == EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION
        }

        val status = when {
            usedFallbackModel -> EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED
            retrievalUnavailable && !hasSearchGrounding && !hasLibrarySupport && !hasDirectApiEvidence ->
                EvidenceProvenanceStatus.EVIDENCE_RETRIEVAL_UNAVAILABLE
            hasLibrarySupport && hasSearchGrounding ->
                EvidenceProvenanceStatus.LIBRARY_AND_GOOGLE_SEARCH
            hasLibrarySupport ->
                EvidenceProvenanceStatus.LIBRARY_SOURCES_RETRIEVED
            hasSearchGrounding ->
                EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED
            else ->
                EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED
        }

        return AiEvidenceProvenance(
            primaryModelName = primaryModelName,
            activeModelName = activeModel,
            fallbackModelName = fallbackModelName,
            usedFallbackModel = usedFallbackModel,
            searchToolAttached = searchToolAttached,
            searchInvoked = !usedFallbackModel && searchInvoked,
            groundingMetadataReturned = !usedFallbackModel && groundingMetadataReturned && cleanExternal.isNotEmpty(),
            externalSources = cleanExternal,
            librarySources = cleanLibrary,
            libraryChunksCount = libraryChunksCount,
            structurallyValid = structurallyValid,
            clinicallyReviewed = clinicallyReviewed,
            librarySupported = hasLibrarySupport,
            googleSearchGrounded = hasSearchGrounding,
            fallbackGenerated = usedFallbackModel,
            notIndependentlyVerified = !clinicallyReviewed,
            provenanceStatus = status,
            externalReferences = cleanExternalRefs,
            claimVerificationSummary = claimVerificationSummary,
            guidelineConflicts = guidelineConflicts,
            externalRetrievalUnavailable = retrievalUnavailable && !hasDirectApiEvidence && !hasSearchGrounding,
            snippetOnlyWarning = snippetOnly,
            fullTextRetrievedCount = fullTextCount,
            abstractOnlyCount = abstractCount,
            verifiedOfficialCount = officialCount,
            rejectedUnverifiedCount = rejectedCount,
            retrievalFromCache = retrievalFromCache,
            clinicalValidationReport = clinicalValidationReport,
            primaryFailureReason = primaryFailureReason?.takeIf { it.isNotBlank() }
        )
    }
}
