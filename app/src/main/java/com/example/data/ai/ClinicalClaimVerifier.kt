package com.example.data.ai

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class ClaimVerificationStatus(val label: String) {
    SUPPORTED_BY_RETRIEVED_SOURCE("Supported by retrieved source"),
    PARTIALLY_SUPPORTED("Partially supported"),
    CONFLICTING_EVIDENCE("Conflicting evidence"),
    NO_SUPPORTING_EVIDENCE_FOUND("No supporting evidence found"),
    SOURCE_NOT_ACCESSIBLE("Source not accessible"),
    NOT_EXTERNALLY_VERIFIED("Not externally verified")
}

enum class ClaimCategory(val label: String) {
    DOSE_OR_REGIMEN("Dose / Regimen"),
    DIAGNOSTIC_TEST("Diagnostic Test"),
    THRESHOLD_OR_CUTOFF("Threshold / Cutoff"),
    TIME_WINDOW("Time Window"),
    MANAGEMENT_RECOMMENDATION("Management Recommendation"),
    CONTRAINDICATION("Contraindication / Exception")
}

data class ClinicalClaim(
    val text: String,
    val category: ClaimCategory,
    val keyTerms: List<String>,
    val numericTokens: List<String> = emptyList(),
    val populationCues: List<String> = emptyList()
)

data class ClaimVerificationAssessment(
    val claim: ClinicalClaim,
    val status: ClaimVerificationStatus,
    val sourceExists: Boolean,
    val sourceRetrieved: Boolean,
    val sourceRelevant: Boolean,
    val passageSupportsClaim: Boolean,
    val scenarioAppropriate: Boolean,
    val supportingReferences: List<String> = emptyList(),
    val contradictingReferences: List<String> = emptyList(),
    val populationMatchNote: String = "",
    val isConditional: Boolean = false,
    val exceptionsOrContraindicationsNote: String = "",
    val isOutdatedReference: Boolean = false,
    val isSupersededReference: Boolean = false,
    val authenticityVerified: Boolean = false,
    val accessSufficient: Boolean = false,
    val requiresClinicianReview: Boolean = true,
    val explanation: String = ""
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("claimText", claim.text.take(280))
        put("category", claim.category.name)
        put("status", status.name)
        put("sourceExists", sourceExists)
        put("sourceRetrieved", sourceRetrieved)
        put("sourceRelevant", sourceRelevant)
        put("passageSupportsClaim", passageSupportsClaim)
        put("scenarioAppropriate", scenarioAppropriate)
        put("supportingReferences", JSONArray().apply { supportingReferences.forEach { put(it) } })
        put("contradictingReferences", JSONArray().apply { contradictingReferences.forEach { put(it) } })
        put("populationMatchNote", populationMatchNote)
        put("isConditional", isConditional)
        put("exceptionsOrContraindicationsNote", exceptionsOrContraindicationsNote)
        put("isOutdatedReference", isOutdatedReference)
        put("isSupersededReference", isSupersededReference)
        put("authenticityVerified", authenticityVerified)
        put("accessSufficient", accessSufficient)
        put("requiresClinicianReview", requiresClinicianReview)
        put("explanation", explanation)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): ClaimVerificationAssessment = ClaimVerificationAssessment(
            claim = ClinicalClaim(
                text = obj.optString("claimText"),
                category = ClaimCategory.entries.firstOrNull { it.name == obj.optString("category") }
                    ?: ClaimCategory.MANAGEMENT_RECOMMENDATION,
                keyTerms = emptyList()
            ),
            status = ClaimVerificationStatus.entries.firstOrNull { it.name == obj.optString("status") }
                ?: ClaimVerificationStatus.NOT_EXTERNALLY_VERIFIED,
            sourceExists = obj.optBoolean("sourceExists", false),
            sourceRetrieved = obj.optBoolean("sourceRetrieved", false),
            sourceRelevant = obj.optBoolean("sourceRelevant", false),
            passageSupportsClaim = obj.optBoolean("passageSupportsClaim", false),
            scenarioAppropriate = obj.optBoolean("scenarioAppropriate", false),
            supportingReferences = parseStringList(obj.optJSONArray("supportingReferences")),
            contradictingReferences = parseStringList(obj.optJSONArray("contradictingReferences")),
            populationMatchNote = obj.optString("populationMatchNote"),
            isConditional = obj.optBoolean("isConditional", false),
            exceptionsOrContraindicationsNote = obj.optString("exceptionsOrContraindicationsNote"),
            isOutdatedReference = obj.optBoolean("isOutdatedReference", false),
            isSupersededReference = obj.optBoolean("isSupersededReference", false),
            authenticityVerified = obj.optBoolean("authenticityVerified", false),
            accessSufficient = obj.optBoolean("accessSufficient", false),
            requiresClinicianReview = obj.optBoolean("requiresClinicianReview", true),
            explanation = obj.optString("explanation")
        )
    }
}

data class GuidelineConflict(
    val topicCue: String,
    val sourceATitle: String,
    val sourceADate: String,
    val sourceATier: String,
    val sourceAUrl: String = "",
    val sourceAExcerpt: String = "",
    val sourceBTitle: String,
    val sourceBDate: String,
    val sourceBTier: String,
    val sourceBUrl: String = "",
    val sourceBExcerpt: String = "",
    val divergenceReason: String,
    val preservedUncertaintyNote: String
) {
    fun toDisplayText(): String = buildString {
        append("CONFLICT DETECTED (").append(topicCue).append("): ")
        append(sourceATitle).append(" (").append(sourceADate.ifBlank { "date unknown" })
        append(", ").append(sourceATier).append(") vs ")
        append(sourceBTitle).append(" (").append(sourceBDate.ifBlank { "date unknown" })
        append(", ").append(sourceBTier).append("). ")
        append("Reason: ").append(divergenceReason).append(' ')
        append(preservedUncertaintyNote)
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("topicCue", topicCue)
        put("sourceATitle", sourceATitle)
        put("sourceADate", sourceADate)
        put("sourceATier", sourceATier)
        put("sourceAUrl", sourceAUrl)
        put("sourceAExcerpt", sourceAExcerpt.take(300))
        put("sourceBTitle", sourceBTitle)
        put("sourceBDate", sourceBDate)
        put("sourceBTier", sourceBTier)
        put("sourceBUrl", sourceBUrl)
        put("sourceBExcerpt", sourceBExcerpt.take(300))
        put("divergenceReason", divergenceReason)
        put("preservedUncertaintyNote", preservedUncertaintyNote)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): GuidelineConflict = GuidelineConflict(
            topicCue = obj.optString("topicCue"),
            sourceATitle = obj.optString("sourceATitle"),
            sourceADate = obj.optString("sourceADate"),
            sourceATier = obj.optString("sourceATier"),
            sourceAUrl = obj.optString("sourceAUrl"),
            sourceAExcerpt = obj.optString("sourceAExcerpt"),
            sourceBTitle = obj.optString("sourceBTitle"),
            sourceBDate = obj.optString("sourceBDate"),
            sourceBTier = obj.optString("sourceBTier"),
            sourceBUrl = obj.optString("sourceBUrl"),
            sourceBExcerpt = obj.optString("sourceBExcerpt"),
            divergenceReason = obj.optString("divergenceReason"),
            preservedUncertaintyNote = obj.optString("preservedUncertaintyNote")
        )
    }
}

data class ClaimVerificationSummary(
    val totalClaimsAssessed: Int = 0,
    val supportedCount: Int = 0,
    val partiallySupportedCount: Int = 0,
    val conflictingCount: Int = 0,
    val unsupportedCount: Int = 0,
    val notAccessibleCount: Int = 0,
    val notExternallyVerifiedCount: Int = 0,
    val requiresClinicianReview: Boolean = true,
    val assessments: List<ClaimVerificationAssessment> = emptyList(),
    val conflicts: List<GuidelineConflict> = emptyList(),
    val summaryNote: String = ""
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("totalClaimsAssessed", totalClaimsAssessed)
        put("supportedCount", supportedCount)
        put("partiallySupportedCount", partiallySupportedCount)
        put("conflictingCount", conflictingCount)
        put("unsupportedCount", unsupportedCount)
        put("notAccessibleCount", notAccessibleCount)
        put("notExternallyVerifiedCount", notExternallyVerifiedCount)
        put("requiresClinicianReview", requiresClinicianReview)
        put("summaryNote", summaryNote)
        put("assessments", JSONArray().apply { assessments.take(8).forEach { put(it.toJsonObject()) } })
        put("conflicts", JSONArray().apply { conflicts.take(5).forEach { put(it.toJsonObject()) } })
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): ClaimVerificationSummary {
            val assessmentsArr = obj.optJSONArray("assessments")
            val conflictsArr = obj.optJSONArray("conflicts")
            return ClaimVerificationSummary(
                totalClaimsAssessed = obj.optInt("totalClaimsAssessed", 0),
                supportedCount = obj.optInt("supportedCount", 0),
                partiallySupportedCount = obj.optInt("partiallySupportedCount", 0),
                conflictingCount = obj.optInt("conflictingCount", 0),
                unsupportedCount = obj.optInt("unsupportedCount", 0),
                notAccessibleCount = obj.optInt("notAccessibleCount", 0),
                notExternallyVerifiedCount = obj.optInt("notExternallyVerifiedCount", 0),
                requiresClinicianReview = obj.optBoolean("requiresClinicianReview", true),
                assessments = buildList {
                    if (assessmentsArr != null) {
                        for (i in 0 until assessmentsArr.length()) {
                            assessmentsArr.optJSONObject(i)?.let { add(ClaimVerificationAssessment.fromJsonObject(it)) }
                        }
                    }
                },
                conflicts = buildList {
                    if (conflictsArr != null) {
                        for (i in 0 until conflictsArr.length()) {
                            conflictsArr.optJSONObject(i)?.let { add(GuidelineConflict.fromJsonObject(it)) }
                        }
                    }
                },
                summaryNote = obj.optString("summaryNote")
            )
        }
    }
}

private fun parseStringList(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim()
            if (v.isNotEmpty()) add(v)
        }
    }
}

object ClinicalClaimVerifier {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
        "have", "has", "had", "not", "but", "should", "must", "may", "can", "could",
        "will", "would", "into", "over", "after", "before", "about", "patient",
        "patients", "clinical", "management", "treatment", "therapy", "consider",
        "recommended", "recommend", "used", "using", "based", "when", "then", "also",
        "more", "than", "only", "first", "next", "best", "step", "initial", "case",
        "give", "start", "initiate", "administer", "perform", "obtain", "check"
    )

    private val DOSE_REGEX = Regex(
        """\b\d+(?:[.,]\d+)?\s*(?:mg/kg|mcg/kg|ml/kg|mg|mcg|ug|g|gm|ml|l|iu|units?|meq|mmol|%)(?:/(?:day|d|hr|h|min|dose))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val WINDOW_REGEX = Regex(
        """\b\d+(?:\s*[-–]\s*\d+)?\s*(?:minutes?|mins?|hours?|hrs?|days?|weeks?|wks?|months?|mos?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val THRESHOLD_REGEX = Regex(
        """(?:[<>]=?|≤|≥)\s*\d+(?:[.,]\d+)?\s*(?:mm\s*hg|mg/dl|mmol/l|meq/l|%|g/dl|bpm|/min)?""",
        RegexOption.IGNORE_CASE
    )

    private val CONTRAINDICATION_WORDS = listOf(
        "contraindicat", "avoid", "do not", "never ", "not recommended", "caution",
        "hypersensitiv", "pregnancy", "renal impairment", "hepatic failure"
    )
    private val CONDITIONAL_WORDS = listOf(
        "if ", "unless ", "only when", "conditional", "weak recommendation", "consider ",
        "may be used", "reasonable to", "depending on", "selected patients"
    )
    private val NEGATION_WORDS = listOf(
        "not recommended", "should not", "do not", "avoid", "contraindicated",
        "no benefit", "inferior", "against routine", "harmful", "discourage", "insufficient evidence"
    )
    private val AFFIRMATIVE_WORDS = listOf(
        "recommended", "first-line", "first line", "preferred", "indicated",
        "give ", "start ", "initiate ", "should receive", "effective", "improves survival", "strongly recommend"
    )

    private val POPULATION_GROUPS = mapOf(
        "pediatric" to listOf("pediatric", "child", "children", "infant", "neonate", "neonatal", "adolescent"),
        "pregnant" to listOf("pregnant", "pregnancy", "obstetric", "postpartum", "maternal", "lactation"),
        "adult" to listOf("adult", "adults"),
        "renal" to listOf("ckd", "aki", "dialysis", "egfr", "renal impairment", "creatinine"),
        "immunocompromised" to listOf("hiv", "immunocompromised", "immunosuppressed", "transplant", "neutropenic")
    )

    fun extractClaims(generatedText: String, maxClaims: Int = 8): List<ClinicalClaim> {
        if (generatedText.isBlank()) return emptyList()
        val sentences = generatedText
            .replace(Regex("[\\r\\n]+"), ". ")
            .split(Regex("""(?<=[.!?;])\s+"""))
            .map { it.trim() }
            .filter { it.length >= 20 }

        val claims = mutableListOf<ClinicalClaim>()
        for (sentence in sentences) {
            val lower = sentence.lowercase(Locale.US)
            val doses = DOSE_REGEX.findAll(sentence).map { it.value.trim() }.distinct().toList()
            val windows = WINDOW_REGEX.findAll(sentence).map { it.value.trim() }.distinct().toList()
            val thresholds = THRESHOLD_REGEX.findAll(sentence).map { it.value.trim() }.distinct().toList()

            val category = when {
                CONTRAINDICATION_WORDS.any { it in lower } -> ClaimCategory.CONTRAINDICATION
                doses.isNotEmpty() -> ClaimCategory.DOSE_OR_REGIMEN
                thresholds.isNotEmpty() -> ClaimCategory.THRESHOLD_OR_CUTOFF
                windows.isNotEmpty() && listOf("within", "before", "target", "door", "delay", "duration").any { it in lower } ->
                    ClaimCategory.TIME_WINDOW
                listOf("diagnos", "test", "xpert", "ct ", "mri", "ultrasound", "ecg", "biopsy", "culture", "pcr", "troponin", "assay", "screen").any { it in lower } ->
                    ClaimCategory.DIAGNOSTIC_TEST
                AFFIRMATIVE_WORDS.any { it in lower } || listOf("manage", "treat", "regimen", "antibiotic", "insulin", "oxygen", "isolation", "surgery", "pci").any { it in lower } ->
                    ClaimCategory.MANAGEMENT_RECOMMENDATION
                else -> continue
            }

            val terms = extractKeyTerms(sentence)
            if (terms.size < 2 && doses.isEmpty() && thresholds.isEmpty()) continue
            val populations = detectPopulations(lower)
            claims.add(
                ClinicalClaim(
                    text = sentence.take(300),
                    category = category,
                    keyTerms = terms,
                    numericTokens = (doses + thresholds + windows).distinct(),
                    populationCues = populations
                )
            )
            if (claims.size >= maxClaims) break
        }
        return claims
    }

    fun detectGuidelineConflicts(references: List<RetrievedEvidenceReference>): List<GuidelineConflict> {
        val withContent = references.filter { it.hasRetrievedContent }
        if (withContent.size < 2) return emptyList()

        val conflicts = mutableListOf<GuidelineConflict>()
        for (i in withContent.indices) {
            for (j in i + 1 until withContent.size) {
                val a = withContent[i]
                val b = withContent[j]
                if (a.officialTitle == b.officialTitle) continue
                val textA = "${a.officialTitle} ${a.retrievedPassage}".lowercase(Locale.US)
                val textB = "${b.officialTitle} ${b.retrievedPassage}".lowercase(Locale.US)

                val sharedTerms = extractKeyTerms(textA).intersect(extractKeyTerms(textB).toSet())
                if (sharedTerms.size < 2) continue

                val aNeg = NEGATION_WORDS.any { it in textA }
                val aAff = AFFIRMATIVE_WORDS.any { it in textA } && !aNeg
                val bNeg = NEGATION_WORDS.any { it in textB }
                val bAff = AFFIRMATIVE_WORDS.any { it in textB } && !bNeg

                val stanceConflict = (aNeg && bAff) || (bNeg && aAff)
                val dosesA = DOSE_REGEX.findAll(a.retrievedPassage).map { it.value.lowercase(Locale.US).replace(" ", "") }.toSet()
                val dosesB = DOSE_REGEX.findAll(b.retrievedPassage).map { it.value.lowercase(Locale.US).replace(" ", "") }.toSet()
                val thresholdsA = THRESHOLD_REGEX.findAll(a.retrievedPassage).map { it.value.lowercase(Locale.US).replace(" ", "") }.toSet()
                val thresholdsB = THRESHOLD_REGEX.findAll(b.retrievedPassage).map { it.value.lowercase(Locale.US).replace(" ", "") }.toSet()
                val numericConflict = (dosesA.isNotEmpty() && dosesB.isNotEmpty() && dosesA.intersect(dosesB).isEmpty()) ||
                    (thresholdsA.isNotEmpty() && thresholdsB.isNotEmpty() && thresholdsA.intersect(thresholdsB).isEmpty())

                if (!stanceConflict && !numericConflict) continue

                val reason = inferDivergenceReason(a, b, textA, textB)
                val dateA = a.lastUpdatedDate.ifBlank { a.publicationDate }.ifBlank { "date unknown" }
                val dateB = b.lastUpdatedDate.ifBlank { b.publicationDate }.ifBlank { "date unknown" }
                conflicts.add(
                    GuidelineConflict(
                        topicCue = sharedTerms.take(3).joinToString(", "),
                        sourceATitle = a.officialTitle,
                        sourceADate = dateA,
                        sourceATier = a.authorityTier.shortLabel,
                        sourceAUrl = a.sourceUrl,
                        sourceAExcerpt = a.retrievedPassage.take(220),
                        sourceBTitle = b.officialTitle,
                        sourceBDate = dateB,
                        sourceBTier = b.authorityTier.shortLabel,
                        sourceBUrl = b.sourceUrl,
                        sourceBExcerpt = b.retrievedPassage.take(220),
                        divergenceReason = reason,
                        preservedUncertaintyNote = "Do not merge conflicting guidance into one invented protocol; verify which applies to the patient's setting, severity, and comorbidities."
                    )
                )
                if (conflicts.size >= 5) return conflicts
            }
        }
        return conflicts
    }

    fun assessOutput(
        generatedText: String,
        references: List<RetrievedEvidenceReference>,
        scenarioContext: String = ""
    ): ClaimVerificationSummary {
        val fabricatedHits = InternationalMedicalEvidenceRegistry.detectFabricatedCitationsInText(generatedText)
        val conflicts = detectGuidelineConflicts(references)
        val claims = extractClaims(generatedText)
        if (claims.isEmpty()) {
            val hasAnyContent = references.any { it.hasRetrievedContent }
            return ClaimVerificationSummary(
                totalClaimsAssessed = 0,
                requiresClinicianReview = true,
                conflicts = conflicts,
                summaryNote = buildString {
                    if (fabricatedHits.isNotEmpty()) {
                        append("Fabricated/unverified citation detected (")
                        append(fabricatedHits.joinToString(", "))
                        append(") — rejected. ")
                    }
                    append(
                        if (hasAnyContent) {
                            "No structured clinical claims extracted for automated passage matching; clinician review required."
                        } else {
                            "Not externally verified: no accessible source passages available for claim matching."
                        }
                    )
                }
            )
        }

        val scenarioPopulations = detectPopulations(scenarioContext.lowercase(Locale.US))
        val assessments = claims.map { claim ->
            assessSingleClaim(
                claim = claim,
                references = references,
                scenarioPopulations = scenarioPopulations
            )
        }

        val supported = assessments.count { it.status == ClaimVerificationStatus.SUPPORTED_BY_RETRIEVED_SOURCE }
        val partial = assessments.count { it.status == ClaimVerificationStatus.PARTIALLY_SUPPORTED }
        val conflicting = assessments.count { it.status == ClaimVerificationStatus.CONFLICTING_EVIDENCE }
        val unsupported = assessments.count { it.status == ClaimVerificationStatus.NO_SUPPORTING_EVIDENCE_FOUND }
        val notAccessible = assessments.count { it.status == ClaimVerificationStatus.SOURCE_NOT_ACCESSIBLE }
        val notVerified = assessments.count { it.status == ClaimVerificationStatus.NOT_EXTERNALLY_VERIFIED }

        val summaryNote = buildString {
            if (fabricatedHits.isNotEmpty()) {
                append("WARNING: Rejected unverified/fabricated citation(s): ")
                append(fabricatedHits.joinToString(", "))
                append(". ")
            }
            append("Claim check (").append(assessments.size).append(" claim(s)): ")
            val parts = buildList {
                if (supported > 0) add("$supported supported by retrieved text")
                if (partial > 0) add("$partial partially supported")
                if (conflicting > 0) add("$conflicting conflicting")
                if (unsupported > 0) add("$unsupported without supporting passage")
                if (notAccessible > 0) add("$notAccessible source not accessible")
                if (notVerified > 0) add("$notVerified not externally verified")
            }
            append(parts.joinToString(", "))
            if (conflicts.isNotEmpty()) {
                append(". ").append(conflicts.size).append(" guideline conflict(s) flagged")
            }
            append(". Automated matching does not guarantee clinical accuracy; clinician review required.")
        }

        return ClaimVerificationSummary(
            totalClaimsAssessed = assessments.size,
            supportedCount = supported,
            partiallySupportedCount = partial,
            conflictingCount = conflicting,
            unsupportedCount = unsupported,
            notAccessibleCount = notAccessible,
            notExternallyVerifiedCount = notVerified,
            requiresClinicianReview = true, // Always retain clinician review requirement
            assessments = assessments,
            conflicts = conflicts,
            summaryNote = summaryNote
        )
    }

    private fun assessSingleClaim(
        claim: ClinicalClaim,
        references: List<RetrievedEvidenceReference>,
        scenarioPopulations: List<String>
    ): ClaimVerificationAssessment {
        if (InternationalMedicalEvidenceRegistry.isKnownFabricatedCitation(claim.text)) {
            return ClaimVerificationAssessment(
                claim = claim,
                status = ClaimVerificationStatus.NO_SUPPORTING_EVIDENCE_FOUND,
                sourceExists = false,
                sourceRetrieved = false,
                sourceRelevant = false,
                passageSupportsClaim = false,
                scenarioAppropriate = false,
                authenticityVerified = false,
                accessSufficient = false,
                requiresClinicianReview = true,
                explanation = "Claim cites a known nonexistent/unverified source; rejected and must NOT be relied on."
            )
        }

        if (references.isEmpty()) {
            return ClaimVerificationAssessment(
                claim = claim,
                status = ClaimVerificationStatus.NOT_EXTERNALLY_VERIFIED,
                sourceExists = false,
                sourceRetrieved = false,
                sourceRelevant = false,
                passageSupportsClaim = false,
                scenarioAppropriate = false,
                authenticityVerified = false,
                accessSufficient = false,
                requiresClinicianReview = true,
                explanation = "No external or local sources were retrieved for this claim."
            )
        }

        val nonFabricatedRefs = references.filter {
            it.authenticityStatus != EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION
        }
        val accessible = nonFabricatedRefs.filter { it.hasRetrievedContent }
        if (accessible.isEmpty()) {
            return ClaimVerificationAssessment(
                claim = claim,
                status = ClaimVerificationStatus.SOURCE_NOT_ACCESSIBLE,
                sourceExists = nonFabricatedRefs.isNotEmpty(),
                sourceRetrieved = false,
                sourceRelevant = false,
                passageSupportsClaim = false,
                scenarioAppropriate = false,
                authenticityVerified = false,
                accessSufficient = false,
                requiresClinicianReview = true,
                explanation = "Source metadata/URL exists, but full text, abstract, or passage could not be accessed for verification."
            )
        }

        val claimTerms = claim.keyTerms.toSet()
        val claimLower = claim.text.lowercase(Locale.US)
        val claimIsNegated = NEGATION_WORDS.any { it in claimLower }
        val isConditional = CONDITIONAL_WORDS.any { it in claimLower }
        val hasException = CONTRAINDICATION_WORDS.any { it in claimLower }

        val supporting = mutableListOf<String>()
        val contradicting = mutableListOf<String>()
        val partialRefs = mutableListOf<String>()
        var anyRelevant = false
        var anyOutdated = false
        var anySuperseded = false
        var anySnippetOnly = false
        var anyAuthVerified = false
        var anyAccessSufficient = false
        var anyUnverifiedSource = false
        var popMismatchNote = ""

        for (ref in accessible) {
            val passageLower = ref.retrievedPassage.lowercase(Locale.US)
            val combinedLower = "${ref.officialTitle} $passageLower".lowercase(Locale.US)
            val refTerms = extractKeyTerms(combinedLower)
            val overlap = claimTerms.intersect(refTerms.toSet())
            val overlapRatio = if (claimTerms.isEmpty()) 0.0 else overlap.size.toDouble() / claimTerms.size.toDouble()

            if (overlap.size < 2 && overlapRatio < 0.35) continue
            anyRelevant = true

            val isOutdatedRef = ref.freshnessStatus.isOutdatedLike
            val isSupersededRef = ref.isSuperseded
            if (isOutdatedRef) anyOutdated = true
            if (isSupersededRef) anySuperseded = true
            if (ref.accessLevel == EvidenceAccessLevel.SEARCH_SNIPPET_ONLY) anySnippetOnly = true

            val authOk = ref.authenticityStatus == EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE ||
                ref.authenticityStatus == EvidenceAuthenticityStatus.VERIFIED_REPOSITORY_RECORD ||
                // Treat pre-Step-5/unit-test official-domain refs with authentic domains as verified only when NOT rejected
                (ref.authenticityStatus == EvidenceAuthenticityStatus.UNVERIFIED && ref.isOfficialDomain)
            val accessOk = ref.accessLevel.isFullText ||
                ref.accessLevel == EvidenceAccessLevel.ABSTRACT_ONLY ||
                ref.accessLevel == EvidenceAccessLevel.LOCAL_CHUNK
            if (authOk) anyAuthVerified = true else anyUnverifiedSource = true
            if (accessOk) anyAccessSufficient = true

            // Population alignment check
            val refPops = detectPopulations(combinedLower)
            val expectedPops = (claim.populationCues + scenarioPopulations).distinct()
            if (expectedPops.contains("pediatric") && refPops.contains("adult") && !refPops.contains("pediatric")) {
                popMismatchNote = "Claim targets pediatric patient, but retrieved source appears adult-focused."
            } else if (expectedPops.contains("pregnant") && refPops.isNotEmpty() && !refPops.contains("pregnant")) {
                popMismatchNote = "Claim involves pregnancy; confirm retrieved recommendation applies in pregnancy."
            }

            // Require actual passage (not just title!) overlap for support
            val passageTerms = extractKeyTerms(passageLower)
            val passageOverlap = claimTerms.intersect(passageTerms.toSet())
            val passageOverlapRatio = if (claimTerms.isEmpty()) 0.0 else passageOverlap.size.toDouble() / claimTerms.size.toDouble()

            val numericMatched = claim.numericTokens.isEmpty() || claim.numericTokens.any { token ->
                val compact = token.lowercase(Locale.US).replace(" ", "")
                passageLower.replace(" ", "").contains(compact)
            }
            val refNegated = NEGATION_WORDS.any { it in passageLower }
            val refAffirmed = AFFIRMATIVE_WORDS.any { it in passageLower } && !refNegated

            val label = buildString {
                append(ref.officialTitle)
                val date = ref.lastUpdatedDate.ifBlank { ref.publicationDate }.ifBlank { "date unknown" }
                append(" ($date, ${ref.accessLevel.label})")
            }

            when {
                (claimIsNegated && refAffirmed) || (!claimIsNegated && refNegated && overlapRatio >= 0.45) -> {
                    contradicting.add(label)
                }
                passageOverlapRatio >= 0.50 &&
                    numericMatched &&
                    authOk &&
                    accessOk &&
                    !isSupersededRef &&
                    popMismatchNote.isEmpty() -> {
                    supporting.add(label)
                }
                overlapRatio >= 0.35 || numericMatched -> {
                    partialRefs.add(label)
                }
            }
        }

        val status = when {
            contradicting.isNotEmpty() ->
                ClaimVerificationStatus.CONFLICTING_EVIDENCE
            supporting.isNotEmpty() ->
                ClaimVerificationStatus.SUPPORTED_BY_RETRIEVED_SOURCE
            partialRefs.isNotEmpty() ->
                ClaimVerificationStatus.PARTIALLY_SUPPORTED
            anyRelevant ->
                ClaimVerificationStatus.NO_SUPPORTING_EVIDENCE_FOUND
            else ->
                ClaimVerificationStatus.NO_SUPPORTING_EVIDENCE_FOUND
        }

        val scenarioAppropriate = status == ClaimVerificationStatus.SUPPORTED_BY_RETRIEVED_SOURCE &&
            popMismatchNote.isEmpty() && !anyOutdated && !anySuperseded

        val explanation = buildString {
            when (status) {
                ClaimVerificationStatus.SUPPORTED_BY_RETRIEVED_SOURCE ->
                    append("Retrieved passage(s) from verified accessible source(s) contain matching clinical concepts and values.")
                ClaimVerificationStatus.PARTIALLY_SUPPORTED ->
                    when {
                        anySnippetOnly -> append("Only a search snippet matched — full guideline text was NOT reviewed.")
                        anySuperseded -> append("Matched source appears superseded by a newer edition; verify against the latest release.")
                        anyUnverifiedSource && !anyAuthVerified -> append("Source authenticity is unverified; confirm against official guideline.")
                        else -> append("Partial overlap found; confirm exact dose, threshold, or condition against full source.")
                    }
                ClaimVerificationStatus.CONFLICTING_EVIDENCE ->
                    append("Retrieved passage appears to contradict or negate part of this claim.")
                ClaimVerificationStatus.NO_SUPPORTING_EVIDENCE_FOUND ->
                    append("Retrieved passages do not contain adequate text to support this specific claim.")
                ClaimVerificationStatus.SOURCE_NOT_ACCESSIBLE ->
                    append("Source content was not accessible.")
                ClaimVerificationStatus.NOT_EXTERNALLY_VERIFIED ->
                    append("No external evidence retrieved.")
            }
            if (popMismatchNote.isNotEmpty()) append(" ").append(popMismatchNote)
            if (anySuperseded) append(" Note: newer edition identified.")
            if (anyOutdated) append(" Note: one or more matched references may be outdated.")
            if (isConditional) append(" Conditional recommendation — check clinical prerequisites.")
            if (hasException) append(" Verify contraindications/exceptions.")
        }

        return ClaimVerificationAssessment(
            claim = claim,
            status = status,
            sourceExists = true,
            sourceRetrieved = true,
            sourceRelevant = anyRelevant,
            passageSupportsClaim = status == ClaimVerificationStatus.SUPPORTED_BY_RETRIEVED_SOURCE,
            scenarioAppropriate = scenarioAppropriate,
            supportingReferences = (supporting + partialRefs).distinct(),
            contradictingReferences = contradicting.distinct(),
            populationMatchNote = popMismatchNote,
            isConditional = isConditional,
            exceptionsOrContraindicationsNote = if (hasException) "Contraindication or exception mentioned; verify patient safety." else "",
            isOutdatedReference = anyOutdated,
            isSupersededReference = anySuperseded,
            authenticityVerified = anyAuthVerified,
            accessSufficient = anyAccessSufficient,
            requiresClinicianReview = true,
            explanation = explanation
        )
    }

    private fun inferDivergenceReason(
        a: RetrievedEvidenceReference,
        b: RetrievedEvidenceReference,
        textA: String,
        textB: String
    ): String {
        val reasons = mutableListOf<String>()
        if (a.authorityTier == EvidenceAuthorityTier.TIER_6_LOCAL_NATIONAL ||
            b.authorityTier == EvidenceAuthorityTier.TIER_6_LOCAL_NATIONAL
        ) {
            reasons += "international vs local/national setting (drug availability, antimicrobial resistance, or resource constraints)"
        }
        val yearA = a.publicationYear
        val yearB = b.publicationYear
        if (yearA != null && yearB != null && kotlin.math.abs(yearA - yearB) >= 2) {
            reasons += "publication-date difference ($yearA vs $yearB; newer evidence may have updated guidance)"
        }
        val popsA = detectPopulations(textA).toSet()
        val popsB = detectPopulations(textB).toSet()
        if (popsA.isNotEmpty() && popsB.isNotEmpty() && popsA != popsB) {
            reasons += "different patient populations (${popsA.joinToString("/")} vs ${popsB.joinToString("/")})"
        }
        if (listOf("severe", "high-risk", "unstable").any { it in textA } !=
            listOf("severe", "high-risk", "unstable").any { it in textB }
        ) {
            reasons += "different disease severity strata"
        }
        if (reasons.isEmpty()) {
            reasons += "possible differences in society methodology, evidence grading, or recommendation scope"
        }
        return reasons.joinToString("; ")
    }

    private fun extractKeyTerms(text: String): List<String> =
        Regex("""[\p{L}\p{N}]{3,}""")
            .findAll(text.lowercase(Locale.US))
            .map { it.value }
            .filter { it !in STOP_WORDS }
            .distinct()
            .take(24)
            .toList()

    private fun detectPopulations(lowerText: String): List<String> =
        POPULATION_GROUPS.entries
            .filter { (_, cues) -> cues.any { it in lowerText } }
            .map { it.key }
}
