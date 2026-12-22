package com.example.data.ai

import com.example.data.model.SubjectTrack
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class EvidenceAuthorityTier(
    val rank: Int,
    val shortLabel: String,
    val displayLabel: String
) {
    TIER_1_INTERNATIONAL_AUTHORITY(
        rank = 1,
        shortLabel = "Tier 1 · Intl Authority",
        displayLabel = "Tier 1 · International Regulatory & Public Health Authorities (WHO/CDC/NIH/FDA/EMA)"
    ),
    TIER_2_SPECIALTY_SOCIETY(
        rank = 2,
        shortLabel = "Tier 2 · Specialty Society",
        displayLabel = "Tier 2 · Major Specialty-Society Guidelines"
    ),
    TIER_3_EVIDENCE_BASED_GUIDELINE(
        rank = 3,
        shortLabel = "Tier 3 · Evidence-Based",
        displayLabel = "Tier 3 · Evidence-Based Clinical Recommendations (NICE/USPSTF/Cochrane)"
    ),
    TIER_4_HIGH_QUALITY_RESEARCH(
        rank = 4,
        shortLabel = "Tier 4 · Peer-Reviewed",
        displayLabel = "Tier 4 · High-Quality Research (PubMed/PMC/Europe PMC/Peer-Reviewed)"
    ),
    TIER_5_MAJOR_TEXTBOOK(
        rank = 5,
        shortLabel = "Tier 5 · Textbook",
        displayLabel = "Tier 5 · Major Medical Textbooks"
    ),
    TIER_6_LOCAL_NATIONAL(
        rank = 6,
        shortLabel = "Tier 6 · Local Adaptation",
        displayLabel = "Tier 6 · Local & National Guidelines (Secondary Adaptation)"
    )
}

enum class EvidenceDocumentType(val label: String) {
    PRIMARY_GUIDELINE("Primary Guideline"),
    OPERATIONAL_HANDBOOK("Operational Handbook"),
    SYSTEMATIC_REVIEW("Systematic Review / Meta-Analysis"),
    ORIGINAL_RESEARCH("Original Research"),
    REGULATORY_LABEL("Regulatory Guidance / Label"),
    TEXTBOOK_REFERENCE("Textbook Reference"),
    EDUCATIONAL_SUMMARY("Educational Summary"),
    LOCAL_ADAPTATION("Local / National Adaptation"),
    SEARCH_SNIPPET("Search Result Snippet"),
    UNKNOWN("Unclassified Document")
}

enum class EvidenceRetrievalMethod(val label: String) {
    PUBMED_EUTILS_API("PubMed E-utilities API"),
    EUROPE_PMC_API("Europe PMC REST API"),
    GEMINI_GOOGLE_SEARCH_GROUNDING("Gemini Google Search Grounding"),
    LOCAL_INDEXED_LIBRARY("Local Indexed Library"),
    MODEL_ONLY("Model Knowledge Only"),
    UNAVAILABLE("Retrieval Unavailable")
}

enum class EvidenceAccessLevel(val label: String) {
    FULL_GUIDELINE_RETRIEVED("Full guideline retrieved"),
    FULL_ARTICLE_RETRIEVED("Full article retrieved"),
    FULL_TEXT_OPEN_ACCESS("Open-access full text"), // Legacy Step 4 alias
    ABSTRACT_ONLY("Abstract only (full guideline/article NOT retrieved)"),
    SEARCH_SNIPPET_ONLY("Search snippet only (full guideline NOT reviewed)"),
    LOCAL_CHUNK("Indexed local chunk"),
    METADATA_ONLY("Citation metadata only (content not accessible)"),
    SOURCE_NOT_ACCESSIBLE("Source not accessible"),
    NOT_ACCESSIBLE("Source not accessible"); // Legacy Step 4 alias

    val isFullText: Boolean
        get() = this == FULL_GUIDELINE_RETRIEVED ||
            this == FULL_ARTICLE_RETRIEVED ||
            this == FULL_TEXT_OPEN_ACCESS

    val isInaccessible: Boolean
        get() = this == SOURCE_NOT_ACCESSIBLE || this == NOT_ACCESSIBLE

    companion object {
        fun fromStoredName(raw: String): EvidenceAccessLevel = when (raw.trim()) {
            "FULL_TEXT_OPEN_ACCESS" -> FULL_TEXT_OPEN_ACCESS
            "NOT_ACCESSIBLE" -> SOURCE_NOT_ACCESSIBLE
            else -> entries.firstOrNull { it.name == raw.trim() } ?: METADATA_ONLY
        }
    }
}

enum class EvidenceAuthenticityStatus(val label: String) {
    VERIFIED_OFFICIAL_SOURCE("Verified official source"),
    VERIFIED_REPOSITORY_RECORD("Indexed repository record"),
    SECONDARY_WEBSITE("Secondary website (not official org)"),
    UNVERIFIED("Unverified source"),
    REJECTED_SUSPECTED_FABRICATION("Rejected – unverified/fabricated citation")
}

enum class EvidenceFreshnessStatus(val label: String) {
    CURRENT("Current"),
    RECENT_BUT_REVIEW_REQUIRED("Recent – review required"),
    POTENTIALLY_OUTDATED("Potentially outdated"),
    SUPERSEDED("Superseded by newer edition"),
    FRESHNESS_UNKNOWN("Freshness unknown"),
    UPDATE_AVAILABLE("Newer version available"), // Legacy Step 4 alias
    OUTDATED("Potentially outdated"), // Legacy Step 4 alias
    DATE_UNKNOWN("Publication date not established"); // Legacy Step 4 alias

    val needsCurrencyWarning: Boolean
        get() = this == POTENTIALLY_OUTDATED ||
            this == SUPERSEDED ||
            this == RECENT_BUT_REVIEW_REQUIRED ||
            this == OUTDATED ||
            this == UPDATE_AVAILABLE

    val isUnknown: Boolean
        get() = this == FRESHNESS_UNKNOWN || this == DATE_UNKNOWN

    val isSupersededLike: Boolean
        get() = this == SUPERSEDED || this == UPDATE_AVAILABLE

    val isOutdatedLike: Boolean
        get() = this == POTENTIALLY_OUTDATED || this == OUTDATED

    companion object {
        fun fromStoredName(raw: String): EvidenceFreshnessStatus = when (raw.trim()) {
            "UPDATE_AVAILABLE" -> UPDATE_AVAILABLE
            "OUTDATED" -> OUTDATED
            "DATE_UNKNOWN" -> DATE_UNKNOWN
            else -> entries.firstOrNull { it.name == raw.trim() } ?: FRESHNESS_UNKNOWN
        }
    }
}

data class RetrievedEvidenceReference(
    val officialTitle: String,
    val issuingOrganization: String = "",
    val specialty: String = "",
    val publicationDate: String = "",
    val lastUpdatedDate: String = "",
    val guidelineVersionOrEdition: String = "",
    val sourceUrl: String = "",
    val retrievalDate: String = "",
    val documentType: EvidenceDocumentType = EvidenceDocumentType.UNKNOWN,
    val retrievedPassage: String = "",
    val pageOrSectionNumber: String = "",
    val authorityTier: EvidenceAuthorityTier = EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH,
    val retrievalMethod: EvidenceRetrievalMethod = EvidenceRetrievalMethod.UNAVAILABLE,
    val accessLevel: EvidenceAccessLevel = EvidenceAccessLevel.METADATA_ONLY,
    val freshnessStatus: EvidenceFreshnessStatus = EvidenceFreshnessStatus.DATE_UNKNOWN,
    val freshnessNote: String = "",
    val doiOrPmid: String = "",
    val supersededByTitle: String = "",
    val authenticityStatus: EvidenceAuthenticityStatus = EvidenceAuthenticityStatus.UNVERIFIED,
    val authenticityNote: String = "",
    val pmcOaAvailable: Boolean = false,
    val fullTextEndpointUsed: Boolean = false,
    val isOfficialDomain: Boolean = false,
    val relevanceScore: Int = 0
) {
    val publicationYear: Int?
        get() = extractYear(lastUpdatedDate) ?: extractYear(publicationDate) ?: extractYear(officialTitle)

    val hasRetrievedContent: Boolean
        get() = retrievedPassage.isNotBlank() &&
            accessLevel != EvidenceAccessLevel.METADATA_ONLY &&
            !accessLevel.isInaccessible &&
            authenticityStatus != EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION

    val isSuperseded: Boolean
        get() = freshnessStatus.isSupersededLike || supersededByTitle.isNotBlank()

    fun toDisplayCitation(): String = buildString {
        append(officialTitle.ifBlank { "Untitled source" })
        if (issuingOrganization.isNotBlank() && !officialTitle.contains(issuingOrganization, ignoreCase = true)) {
            append(" (").append(issuingOrganization).append(')')
        }
        val dateLabel = lastUpdatedDate.ifBlank { publicationDate }
        if (dateLabel.isNotBlank()) {
            append(", ").append(dateLabel)
        } else {
            append(", date unknown")
        }
        append(" [").append(authorityTier.shortLabel)
        append(" · ").append(accessLevel.label).append(']')
        if (sourceUrl.isNotBlank()) {
            append(" — ").append(sourceUrl)
        }
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("officialTitle", officialTitle)
        put("issuingOrganization", issuingOrganization)
        put("specialty", specialty)
        put("publicationDate", publicationDate)
        put("lastUpdatedDate", lastUpdatedDate)
        put("guidelineVersionOrEdition", guidelineVersionOrEdition)
        put("sourceUrl", sourceUrl)
        put("retrievalDate", retrievalDate)
        put("documentType", documentType.name)
        put("retrievedPassage", retrievedPassage.take(1500))
        put("pageOrSectionNumber", pageOrSectionNumber)
        put("authorityTier", authorityTier.name)
        put("retrievalMethod", retrievalMethod.name)
        put("accessLevel", accessLevel.name)
        put("freshnessStatus", freshnessStatus.name)
        put("freshnessNote", freshnessNote)
        put("doiOrPmid", doiOrPmid)
        put("supersededByTitle", supersededByTitle)
        put("authenticityStatus", authenticityStatus.name)
        put("authenticityNote", authenticityNote)
        put("pmcOaAvailable", pmcOaAvailable)
        put("fullTextEndpointUsed", fullTextEndpointUsed)
        put("isOfficialDomain", isOfficialDomain)
        put("relevanceScore", relevanceScore)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): RetrievedEvidenceReference = RetrievedEvidenceReference(
            officialTitle = obj.optString("officialTitle"),
            issuingOrganization = obj.optString("issuingOrganization"),
            specialty = obj.optString("specialty"),
            publicationDate = obj.optString("publicationDate"),
            lastUpdatedDate = obj.optString("lastUpdatedDate"),
            guidelineVersionOrEdition = obj.optString("guidelineVersionOrEdition"),
            sourceUrl = obj.optString("sourceUrl"),
            retrievalDate = obj.optString("retrievalDate"),
            documentType = EvidenceDocumentType.entries.firstOrNull { it.name == obj.optString("documentType") }
                ?: EvidenceDocumentType.UNKNOWN,
            retrievedPassage = obj.optString("retrievedPassage"),
            pageOrSectionNumber = obj.optString("pageOrSectionNumber"),
            authorityTier = EvidenceAuthorityTier.entries.firstOrNull { it.name == obj.optString("authorityTier") }
                ?: EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH,
            retrievalMethod = EvidenceRetrievalMethod.entries.firstOrNull { it.name == obj.optString("retrievalMethod") }
                ?: EvidenceRetrievalMethod.UNAVAILABLE,
            accessLevel = EvidenceAccessLevel.fromStoredName(obj.optString("accessLevel")),
            freshnessStatus = EvidenceFreshnessStatus.fromStoredName(obj.optString("freshnessStatus")),
            freshnessNote = obj.optString("freshnessNote"),
            doiOrPmid = obj.optString("doiOrPmid"),
            supersededByTitle = obj.optString("supersededByTitle"),
            authenticityStatus = EvidenceAuthenticityStatus.entries.firstOrNull { it.name == obj.optString("authenticityStatus") }
                ?: EvidenceAuthenticityStatus.UNVERIFIED,
            authenticityNote = obj.optString("authenticityNote"),
            pmcOaAvailable = obj.optBoolean("pmcOaAvailable", false),
            fullTextEndpointUsed = obj.optBoolean("fullTextEndpointUsed", false),
            isOfficialDomain = obj.optBoolean("isOfficialDomain", false),
            relevanceScore = obj.optInt("relevanceScore", 0)
        )

        fun encodeList(items: List<RetrievedEvidenceReference>): JSONArray = JSONArray().apply {
            items.forEach { put(it.toJsonObject()) }
        }

        fun decodeList(arr: JSONArray?): List<RetrievedEvidenceReference> {
            if (arr == null) return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(fromJsonObject(it)) }
                }
            }
        }

        internal fun extractYear(raw: String): Int? {
            if (raw.isBlank()) return null
            val match = Regex("""\b(19|20)\d{2}\b""").find(raw) ?: return null
            return match.value.toIntOrNull()?.takeIf { it in 1950..2035 }
        }
    }
}

data class EvidenceDomainProfile(
    val organization: String,
    val tier: EvidenceAuthorityTier,
    val specialtyHint: String,
    val domains: List<String> = emptyList(),
    val keywords: List<String> = emptyList()
)

object InternationalMedicalEvidenceRegistry {

    private val PROFILES: List<EvidenceDomainProfile> = listOf(
        // TIER 1: International regulatory & public health authorities
        EvidenceDomainProfile("WHO", EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY, "Global Health", listOf("who.int"), listOf("world health organization", "who guideline", "who consolidated", "who")),
        EvidenceDomainProfile("CDC", EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY, "Public Health & ID", listOf("cdc.gov"), listOf("centers for disease control", "cdc")),
        EvidenceDomainProfile("NIH", EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY, "Biomedical Research", listOf("nih.gov"), listOf("national institutes of health", "nih")),
        EvidenceDomainProfile("FDA", EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY, "Drug Safety & Regulatory", listOf("fda.gov"), listOf("food and drug administration", "fda")),
        EvidenceDomainProfile("EMA", EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY, "Drug Safety & Regulatory", listOf("ema.europa.eu"), listOf("european medicines agency", "ema")),

        // TIER 2: Major specialty-society guidelines
        EvidenceDomainProfile("AHA", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Cardiology", listOf("heart.org", "ahajournals.org"), listOf("american heart association", "aha/acc", "aha")),
        EvidenceDomainProfile("ACC", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Cardiology", listOf("acc.org", "jacc.org"), listOf("american college of cardiology", "acc/aha", "acc")),
        EvidenceDomainProfile("ESC", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Cardiology", listOf("escardio.org"), listOf("european society of cardiology", "esc")),
        EvidenceDomainProfile("IDSA", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Infectious Diseases", listOf("idsociety.org"), listOf("infectious diseases society of america", "idsa")),
        EvidenceDomainProfile("Surviving Sepsis Campaign", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Critical Care & ID", listOf("sccm.org", "esicm.org"), listOf("surviving sepsis")),
        EvidenceDomainProfile("GOLD", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Respiratory", listOf("goldcopd.org"), listOf("global initiative for chronic obstructive lung disease", "gold")),
        EvidenceDomainProfile("GINA", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Respiratory", listOf("ginasthma.org"), listOf("global initiative for asthma", "gina")),
        EvidenceDomainProfile("ATS", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Respiratory & Critical Care", listOf("thoracic.org"), listOf("american thoracic society", "ats")),
        EvidenceDomainProfile("ERS", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Respiratory", listOf("ersnet.org", "ersjournals.com"), listOf("european respiratory society", "ers")),
        EvidenceDomainProfile("KDIGO", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Nephrology", listOf("kdigo.org"), listOf("kdigo")),
        EvidenceDomainProfile("ACOG", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Obstetrics & Gynecology", listOf("acog.org"), listOf("acog")),
        EvidenceDomainProfile("RCOG", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Obstetrics & Gynecology", listOf("rcog.org.uk"), listOf("rcog")),
        EvidenceDomainProfile("FIGO", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Obstetrics & Gynecology", listOf("figo.org"), listOf("figo")),
        EvidenceDomainProfile("AAP", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Pediatrics", listOf("aap.org", "publications.aap.org"), listOf("american academy of pediatrics", "aap")),
        EvidenceDomainProfile("ACS / ATLS", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Surgery & Trauma", listOf("facs.org"), listOf("american college of surgeons", "atls", "wses", "sages")),
        EvidenceDomainProfile("ADA", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Endocrinology", listOf("diabetesjournals.org", "diabetes.org"), listOf("american diabetes association", "standards of care in diabetes", "ada")),
        EvidenceDomainProfile("Endocrine Society", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Endocrinology", listOf("endocrine.org"), listOf("endocrine society")),
        EvidenceDomainProfile("ACG", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Gastroenterology", listOf("gi.org"), listOf("american college of gastroenterology", "acg")),
        EvidenceDomainProfile("AGA", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Gastroenterology", listOf("gastro.org"), listOf("american gastroenterological association", "aga")),
        EvidenceDomainProfile("ESGE", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Gastroenterology", listOf("esge.com"), listOf("esge")),
        EvidenceDomainProfile("AASLD", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Hepatology", listOf("aasld.org"), listOf("aasld")),
        EvidenceDomainProfile("EASL", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Hepatology", listOf("easl.eu"), listOf("easl")),
        EvidenceDomainProfile("ASH", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Hematology", listOf("hematology.org"), listOf("american society of hematology", "ash")),
        EvidenceDomainProfile("ASCO", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Oncology", listOf("asco.org"), listOf("asco")),
        EvidenceDomainProfile("ESMO", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Oncology", listOf("esmo.org"), listOf("esmo")),
        EvidenceDomainProfile("NCCN", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Oncology", listOf("nccn.org"), listOf("nccn")),
        EvidenceDomainProfile("APA", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Psychiatry", listOf("psychiatry.org"), listOf("american psychiatric association", "apa")),
        EvidenceDomainProfile("AAO-HNS", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "ENT", listOf("entnet.org"), listOf("aao-hns")),
        EvidenceDomainProfile("AAO", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Ophthalmology", listOf("aao.org"), listOf("american academy of ophthalmology")),
        EvidenceDomainProfile("AAD", EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY, "Dermatology", listOf("aad.org"), listOf("american academy of dermatology", "aad")),

        // TIER 3: Evidence-based clinical recommendation bodies
        EvidenceDomainProfile("NICE", EvidenceAuthorityTier.TIER_3_EVIDENCE_BASED_GUIDELINE, "Evidence-Based Medicine", listOf("nice.org.uk"), listOf("nice guideline", "nice")),
        EvidenceDomainProfile("USPSTF", EvidenceAuthorityTier.TIER_3_EVIDENCE_BASED_GUIDELINE, "Preventive Medicine", listOf("uspreventiveservicestaskforce.org"), listOf("uspstf")),
        EvidenceDomainProfile("Cochrane", EvidenceAuthorityTier.TIER_3_EVIDENCE_BASED_GUIDELINE, "Systematic Reviews", listOf("cochranelibrary.com", "cochrane.org"), listOf("cochrane")),
        EvidenceDomainProfile("SIGN", EvidenceAuthorityTier.TIER_3_EVIDENCE_BASED_GUIDELINE, "Evidence-Based Medicine", listOf("sign.ac.uk"), listOf("scottish intercollegiate")),

        // TIER 4: High-quality research repositories & major peer-reviewed journals
        EvidenceDomainProfile("PubMed", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Biomedical Research", listOf("pubmed.ncbi.nlm.nih.gov"), listOf("pubmed", "pmid")),
        EvidenceDomainProfile("PubMed Central", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Biomedical Research", listOf("pmc.ncbi.nlm.nih.gov", "ncbi.nlm.nih.gov/pmc"), listOf("pubmed central", "pmc")),
        EvidenceDomainProfile("Europe PMC", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Biomedical Research", listOf("europepmc.org"), listOf("europe pmc")),
        EvidenceDomainProfile("NEJM", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Peer-Reviewed Journal", listOf("nejm.org"), listOf("new england journal of medicine", "nejm")),
        EvidenceDomainProfile("The Lancet", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Peer-Reviewed Journal", listOf("thelancet.com"), listOf("lancet")),
        EvidenceDomainProfile("JAMA", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Peer-Reviewed Journal", listOf("jamanetwork.com"), listOf("jama")),
        EvidenceDomainProfile("BMJ", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Peer-Reviewed Journal", listOf("bmj.com"), listOf("bmj")),
        EvidenceDomainProfile("Annals of Internal Medicine", EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH, "Internal Medicine", listOf("acpjournals.org"), listOf("annals of internal medicine")),

        // TIER 5: Major medical textbooks
        EvidenceDomainProfile("Harrison's", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Internal Medicine", emptyList(), listOf("harrison")),
        EvidenceDomainProfile("Nelson", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Pediatrics", emptyList(), listOf("nelson textbook")),
        EvidenceDomainProfile("Williams Obstetrics", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Obstetrics & Gynecology", emptyList(), listOf("williams obstetrics")),
        EvidenceDomainProfile("Williams Gynecology", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Obstetrics & Gynecology", emptyList(), listOf("williams gynecology")),
        EvidenceDomainProfile("Schwartz's", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Surgery", emptyList(), listOf("schwartz")),
        EvidenceDomainProfile("Bailey & Love's", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Surgery", emptyList(), listOf("bailey & love", "bailey and love")),
        EvidenceDomainProfile("Robbins & Cotran", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Pathology", emptyList(), listOf("robbins")),
        EvidenceDomainProfile("Goodman & Gilman's", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Pharmacology", emptyList(), listOf("goodman & gilman", "goodman and gilman")),
        EvidenceDomainProfile("Sabiston", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Surgery", emptyList(), listOf("sabiston")),
        EvidenceDomainProfile("Davidson's", EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK, "Internal Medicine", emptyList(), listOf("davidson")),

        // TIER 6: Local & national guidelines (secondary adaptation only)
        EvidenceDomainProfile("Ethiopian MoH / STG", EvidenceAuthorityTier.TIER_6_LOCAL_NATIONAL, "Local Adaptation", listOf("moh.gov.et", "efda.gov.et"), listOf("ethiopian", "stg", "efda", "fmoh", "moh", "e-motive ethiopia", "proclamation"))
    )

    private val SPECIALTY_KEYWORDS: Map<String, List<String>> = mapOf(
        "Cardiology" to listOf("stemi", "nstemi", "acs", "myocardial", "coronary", "heart failure", "atrial fibrillation", "arrhythmia", "hypertension", "endocarditis", "valvular", "pericarditis", "pci", "troponin"),
        "Infectious Diseases" to listOf("tb", "tuberculosis", "hiv", "art", "sepsis", "septic shock", "malaria", "meningitis", "endocarditis", "bacteremia", "antimicrobial", "rifamp", "xpert", "afb", "sputum"),
        "Respiratory" to listOf("copd", "asthma", "pneumonia", "pulmonary embolism", "pe", "pleural", "ards", "respiratory", "bronchiectasis", "ild", "spirometry"),
        "Nephrology" to listOf("aki", "ckd", "nephrotic", "nephritic", "glomerul", "dialysis", "hyperkalemia", "hyponatremia", "proteinuria", "hematuria"),
        "Obstetrics & Gynecology" to listOf("pph", "postpartum hemorrhage", "eclampsia", "preeclampsia", "ectopic", "labor", "placenta", "obstetric", "pregnancy", "cervical", "ovarian", "gestational"),
        "Pediatrics" to listOf("pediatric", "neonate", "neonatal", "bronchiolitis", "croup", "kawasaki", "dehydration", "infant", "child", "immunization", "apgar"),
        "Surgery & Trauma" to listOf("trauma", "atls", "pneumothorax", "tamponade", "burn", "fracture", "appendicitis", "cholecystitis", "bowel obstruction", "hernia", "laparotomy"),
        "Endocrinology" to listOf("dka", "hhs", "diabetes", "thyroid", "adrenal", "pituitary", "calcium", "parathyroid", "insulin", "hba1c"),
        "Gastroenterology" to listOf("cirrhosis", "variceal", "gi bleed", "pancreatitis", "ibd", "hepatitis", "ascites", "jaundice", "ulcer", "cholangitis"),
        "Hematology" to listOf("anemia", "leukemia", "lymphoma", "bleeding", "thrombocytopenia", "sickle", "transfusion", "dic", "ttp", "dvt", "anticoagul"),
        "Oncology" to listOf("carcinoma", "cancer", "tumor", "oncology", "chemotherapy", "staging", "metasta", "myeloma")
    )

    fun extractHost(url: String): String {
        val clean = url.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return ""
        val withoutScheme = clean.substringAfter("://", clean)
        return withoutScheme.substringBefore("/").substringBefore("?").substringBefore("#").removePrefix("www.")
    }

    private val REPOSITORY_HOSTS = setOf(
        "pubmed.ncbi.nlm.nih.gov",
        "pmc.ncbi.nlm.nih.gov",
        "ncbi.nlm.nih.gov",
        "europepmc.org",
        "doi.org"
    )

    fun matchProfile(titleOrName: String, url: String = ""): EvidenceDomainProfile? {
        val host = extractHost(url)
        val isRepositoryHost = host.isNotEmpty() && REPOSITORY_HOSTS.any { repo ->
            host == repo || host.endsWith(".$repo")
        }
        val domainMatch = if (host.isNotEmpty()) {
            PROFILES.firstOrNull { profile ->
                profile.domains.any { domain -> host == domain || host.endsWith(".$domain") }
            }
        } else null

        if (domainMatch != null && !isRepositoryHost) {
            return domainMatch
        }

        val norm = titleOrName.lowercase(Locale.US)
        // Prefer exact keyword match with alphanumeric boundaries for short abbreviations
        val keywordMatch = PROFILES.firstOrNull { profile ->
            profile.keywords.any { kw ->
                if (kw.length <= 4 && kw.all { it.isLetterOrDigit() || it == '-' }) {
                    Regex("""(?<![a-z0-9])${Regex.escape(kw)}(?![a-z0-9])""").containsMatchIn(norm)
                } else {
                    norm.contains(kw)
                }
            }
        }
        return keywordMatch ?: domainMatch
    }

    fun classifyAuthorityTier(sourceName: String, url: String = ""): EvidenceAuthorityTier {
        return matchProfile(sourceName, url)?.tier ?: EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH
    }

    fun isOfficialMedicalDomain(url: String): Boolean {
        val host = extractHost(url)
        if (host.isEmpty()) return false
        return PROFILES.any { profile ->
            profile.tier != EvidenceAuthorityTier.TIER_6_LOCAL_NATIONAL &&
                profile.domains.any { domain -> host == domain || host.endsWith(".$domain") }
        } || host.endsWith(".gov") || host.endsWith(".gov.uk") || host.endsWith(".who.int")
    }

    fun classifyDocumentType(title: String, snippet: String = "", tier: EvidenceAuthorityTier): EvidenceDocumentType {
        val combined = "$title $snippet".lowercase(Locale.US)
        return when {
            tier == EvidenceAuthorityTier.TIER_6_LOCAL_NATIONAL -> EvidenceDocumentType.LOCAL_ADAPTATION
            tier == EvidenceAuthorityTier.TIER_5_MAJOR_TEXTBOOK -> EvidenceDocumentType.TEXTBOOK_REFERENCE
            "operational handbook" in combined -> EvidenceDocumentType.OPERATIONAL_HANDBOOK
            "systematic review" in combined || "meta-analysis" in combined || "cochrane" in combined ->
                EvidenceDocumentType.SYSTEMATIC_REVIEW
            "guideline" in combined || "practice bulletin" in combined || "standards of care" in combined ||
                "consensus statement" in combined -> EvidenceDocumentType.PRIMARY_GUIDELINE
            "label" in combined || "prescribing information" in combined || "safety communication" in combined ->
                EvidenceDocumentType.REGULATORY_LABEL
            "randomized" in combined || "clinical trial" in combined || "cohort" in combined ->
                EvidenceDocumentType.ORIGINAL_RESEARCH
            else -> EvidenceDocumentType.SEARCH_SNIPPET
        }
    }

    fun detectPrimarySpecialty(subjectTrack: SubjectTrack, topicOrCase: String): String {
        val lower = topicOrCase.lowercase(Locale.US)
        val bestMatch = SPECIALTY_KEYWORDS.entries
            .map { (specialty, keywords) ->
                val hits = keywords.count { kw ->
                    if (kw.length <= 3) Regex("""(?<![a-z0-9])${Regex.escape(kw)}(?![a-z0-9])""").containsMatchIn(lower)
                    else lower.contains(kw)
                }
                specialty to hits
            }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
        return bestMatch?.first ?: subjectTrack.displayName
    }

    fun selectReferencesFor(subjectTrack: SubjectTrack, topicOrCase: String): GuidelineReferenceSelection {
        val topicLower = topicOrCase.lowercase(Locale.US)
        val refs = mutableListOf<String>()

        val isTb = listOf("tb", "tuberculosis", "xpert", "afb", "sputum", "isoniazid", "rifamp", "pyrazinamide", "ethambutol").any { it in topicLower }
        val isSepsis = listOf("sepsis", "septic shock", "lactate", "urosepsis", "bacteremia").any { it in topicLower }
        val isCardio = listOf("stemi", "nstemi", "acs", "chest pain", "heart failure", "atrial fibrillation", "hypertension", "endocarditis", "pci").any { it in topicLower }
        val isResp = listOf("copd", "asthma", "pneumonia", "pulmonary embolism", "pleural", "respiratory").any { it in topicLower } ||
            Regex("""\bpe\b""").containsMatchIn(topicLower)
        val isRenal = listOf("aki", "ckd", "nephrotic", "nephritic", "glomerul", "dialysis", "hyperkalemia", "hyponatremia").any { it in topicLower }
        val isEndo = listOf("dka", "hhs", "diabetes", "thyroid", "adrenal", "pituitary", "calcium", "parathyroid").any { it in topicLower }
        val isGi = listOf("cirrhosis", "variceal", "gi bleed", "pancreatitis", "ibd", "hepatitis", "ascites", "jaundice").any { it in topicLower }
        val isHemOnc = listOf("anemia", "leukemia", "lymphoma", "bleeding", "thrombocytopenia", "sickle", "transfusion", "dic", "ttp", "cancer", "carcinoma").any { it in topicLower }
        val isTraumaSurg = listOf("trauma", "atls", "pneumothorax", "tamponade", "burn", "fracture", "appendicitis", "cholecystitis", "obstruction", "hernia").any { it in topicLower } ||
            subjectTrack == SubjectTrack.SURGERY
        val isObGyn = listOf("pph", "postpartum", "eclampsia", "preeclampsia", "ectopic", "labor", "placenta", "obstetric", "pregnancy", "cervical", "ovarian").any { it in topicLower } ||
            subjectTrack == SubjectTrack.GYNOBS
        val isPeds = listOf("pediatric", "neonate", "neonatal", "bronchiolitis", "croup", "kawasaki", "dehydration", "infant", "child").any { it in topicLower } ||
            subjectTrack == SubjectTrack.PEDIATRICS
        val isHiv = listOf("hiv", "art", "rvi", "opportunistic").any { it in topicLower }
        val isEthics = listOf("ethics", "euthanasia", "consent", "legal").any { it in topicLower }

        // Specialty-intelligent ordering: when a narrow specialty guideline is primary, place it right at the top.
        when {
            isTb -> {
                refs += "[Tier 1] WHO Consolidated Guidelines & Operational Handbook on Tuberculosis (verify latest release)"
                refs += "[Tier 2] ATS / CDC / IDSA Clinical Practice Guidelines for Tuberculosis (verify latest release)"
                refs += "[Tier 6 - Local Adaptation] National / Ethiopian TB, DR-TB & Leprosy Guidelines (for local availability & programmatic adaptation; verify latest release)"
            }
            isCardio -> {
                refs += "[Tier 2] AHA / ACC Clinical Practice Guidelines for the specific syndrome (primary interventional authority; verify latest year)"
                refs += "[Tier 2] ESC Clinical Practice Guidelines (compare international differences; verify latest year)"
                refs += "[Tier 1] WHO Package of Essential Noncommunicable Disease Interventions (PEN) / global cardiovascular guidance"
            }
            isSepsis -> {
                refs += "[Tier 2] Surviving Sepsis Campaign International Guidelines (verify latest update)"
                refs += "[Tier 1] WHO Sepsis / Integrated Management guidance & CDC Sepsis Core Elements"
            }
            isResp -> {
                refs += "[Tier 2] GOLD (COPD) / GINA (Asthma) / ATS-IDSA (Pneumonia) / ERS / ESC (PE) Guidelines (verify latest annual update)"
                refs += "[Tier 1] WHO respiratory & infection-control guidance where applicable"
            }
            isRenal -> {
                refs += "[Tier 2] KDIGO Clinical Practice Guidelines (AKI / CKD / Glomerular Diseases; verify latest year)"
                refs += "[Tier 3] NICE renal guidelines for evidence-based comparison"
            }
            isEndo -> {
                refs += "[Tier 2] ADA Standards of Care in Diabetes / Endocrine Society Clinical Practice Guidelines (verify latest year)"
            }
            isGi -> {
                refs += "[Tier 2] ACG / AGA / ESGE / AASLD / EASL Gastroenterology & Hepatology Guidelines (verify latest year)"
                if ("hepatitis" in topicLower) {
                    refs += "[Tier 1] WHO Hepatitis B & C Guidelines (verify latest release)"
                }
            }
            isHemOnc -> {
                refs += "[Tier 2] ASH (Hematology) / ASCO / ESMO (Oncology) Clinical Practice Guidelines (verify latest year)"
            }
            isTraumaSurg -> {
                refs += "[Tier 2] American College of Surgeons (ACS) / ATLS Guidelines (verify latest edition)"
                refs += "[Tier 2] WSES / SAGES / international surgical specialty guidelines (verify latest year)"
            }
            isObGyn -> {
                refs += "[Tier 2] ACOG / RCOG / FIGO Clinical Practice Guidelines (primary obstetric/gynecologic authority; verify latest year)"
                refs += "[Tier 1] WHO Maternal & Perinatal Health Guidelines (including PPH E-MOTIVE; verify latest release)"
            }
            isPeds -> {
                refs += "[Tier 2] American Academy of Pediatrics (AAP) Clinical Practice Guidelines (verify latest year)"
                refs += "[Tier 1] WHO Pocket Book of Hospital Care for Children / IMNCI"
            }
            isHiv -> {
                refs += "[Tier 1] WHO Consolidated Guidelines on HIV Prevention, Testing, Treatment & Service Delivery (verify latest release)"
                refs += "[Tier 1] NIH / HHS / CDC HIV Treatment & Opportunistic Infection Guidelines (verify latest update)"
                refs += "[Tier 6 - Local Adaptation] National / Ethiopian Consolidated HIV Guidelines (verify latest release)"
            }
            else -> {
                refs += when (subjectTrack) {
                    SubjectTrack.INTERNAL_MEDICINE -> "[Tier 1/2] WHO Global Guidance; AHA/ACC/ESC, IDSA, ATS/ERS, GOLD/GINA, KDIGO, ADA, ACG/AGA, ASH as topic-relevant (verify latest year)"
                    SubjectTrack.SURGERY -> "[Tier 2] ACS / ATLS and WSES / international surgical specialty guidelines (verify latest edition/year)"
                    SubjectTrack.PEDIATRICS -> "[Tier 2/1] AAP Clinical Practice Guidelines and WHO Hospital Care for Children (verify latest year)"
                    SubjectTrack.GYNOBS -> "[Tier 2/1] ACOG / RCOG / FIGO Guidelines and WHO Maternal & Perinatal Health (verify latest year)"
                    SubjectTrack.PSYCHIATRY -> "[Tier 2/1/3] APA, NICE, and WHO mhGAP Psychiatric Guidelines (verify latest year)"
                    SubjectTrack.ETHICS -> "[Tier 1] WHO Health Ethics & International Bioethics Standards (plus applicable national law)"
                    SubjectTrack.DERMATOLOGY -> "[Tier 2/1] AAD / international dermatology guidelines and WHO neglected tropical skin disease guidance (verify latest year)"
                    SubjectTrack.ENT -> "[Tier 2] AAO-HNS / IDSA ENT Guidelines (verify latest year)"
                    SubjectTrack.OPHTHALMOLOGY -> "[Tier 2/1] AAO Preferred Practice Patterns and WHO eye health guidelines (verify latest year)"
                    SubjectTrack.MISCELLANEOUS -> "[Tier 1/2] WHO, CDC, NIH, FDA/EMA, ACS/ATLS, AHA ACLS/PALS, USPSTF (verify latest year)"
                }
            }
        }

        // Tier 1 regulatory / public health (added if not already emphasized)
        if (refs.none { it.contains("CDC") || it.contains("FDA") || it.contains("NIH") || it.contains("EMA") }) {
            refs += "[Tier 1] CDC / NIH / FDA / EMA regulatory & public-health guidance (when safety, dosing, prophylaxis, or surveillance applies)"
        }

        // Tier 3 evidence-based guideline bodies
        refs += "[Tier 3] NICE / USPSTF / Cochrane evidence-based recommendations & systematic reviews (when relevant)"

        // Tier 4 high-quality peer-reviewed research
        refs += "[Tier 4] PubMed / PubMed Central / Europe PMC peer-reviewed systematic reviews & trials"

        // Tier 5 major medical textbooks (no fabricated editions or page numbers)
        val textbook = when (subjectTrack) {
            SubjectTrack.PEDIATRICS -> "[Tier 5] Nelson Textbook of Pediatrics (edition/page not verified unless retrieved)"
            SubjectTrack.SURGERY -> "[Tier 5] Schwartz's Principles of Surgery / Bailey & Love's Short Practice of Surgery (edition/page not verified unless retrieved)"
            SubjectTrack.GYNOBS -> "[Tier 5] Williams Obstetrics / Williams Gynecology (edition/page not verified unless retrieved)"
            else -> "[Tier 5] Harrison's Principles of Internal Medicine (edition/page not verified unless retrieved)"
        }
        refs += textbook

        // Tier 6 local & national guidelines (secondary adaptation)
        if (refs.none { it.contains("[Tier 6") }) {
            refs += "[Tier 6 - Local Adaptation] Local/National guidelines (e.g., Ethiopian STG 2021, 4th Ed. — secondary reference for local drug availability, antimicrobial resistance, or resource adaptation; verify updates)"
        }
        if (isEthics) {
            refs += "[Tier 6 - Local Legal Context] Applicable national medical ethics law/regulation (do NOT cite unverified proclamations or invented years; verify official gazette text)"
        }

        val reconciliation = buildString {
            append("International-First Guideline Reconciliation Rule: ")
            append("Prioritize current international evidence by authority AND specialty relevance: ")
            append("Tier 1 (WHO/CDC/NIH/FDA/EMA) & Tier 2 (specialty societies such as AHA/ACC/ESC, IDSA, ATS/ERS, GOLD/GINA, KDIGO, ACOG/RCOG/FIGO, AAP, ACS/ATLS, ADA, ACG/AGA, ASH/ASCO/ESMO) lead clinical answers; ")
            append("for narrow specialty interventions (e.g., ACS/PCI, nephrology dialysis, OB hemorrhage), the relevant specialty-society guideline typically takes precedence over a general public-health document. ")
            append("Follow with Tier 3 (NICE/USPSTF/Cochrane), Tier 4 (PubMed/PMC/Europe PMC peer-reviewed research), and Tier 5 (major textbooks). ")
            append("Use Tier 6 local/national guidelines (e.g., Ethiopian STG) ONLY as secondary references for local drug availability, antimicrobial resistance, resources, or healthcare infrastructure adaptation — never override stronger current international evidence silently. ")
            append("When authoritative guidelines conflict, explicitly name both sources, publication dates (or 'date unknown'), and explain the reason for divergence without inventing a merged protocol. ")
            append("Do not claim a full guideline was reviewed when only a search snippet or abstract was retrieved. Never invent editions, years, page numbers, URLs, or quotes.")
        }

        return GuidelineReferenceSelection(
            specialty = subjectTrack,
            prioritizedReferences = refs.distinct(),
            reconciliationGuidance = reconciliation
        )
    }

    /**
     * Ranks retrieved references by clinical intelligence:
     * specialty match & relevance first alongside authority tier, official domain preference,
     * accessible content depth, and recency.
     */
    fun rankRetrievedReferences(
        references: List<RetrievedEvidenceReference>,
        subjectTrack: SubjectTrack,
        topicOrCase: String
    ): List<RetrievedEvidenceReference> {
        val targetSpecialty = detectPrimarySpecialty(subjectTrack, topicOrCase)
        return references
            .map { ref ->
                val specBonus = if (ref.specialty.contains(targetSpecialty, ignoreCase = true) ||
                    targetSpecialty.contains(ref.specialty, ignoreCase = true) && ref.specialty.isNotBlank()
                ) 30 else 0
                // Specialty-society guidelines get a clinical-specificity boost on narrow specialty questions
                val specificityBoost = if (specBonus > 0 && ref.authorityTier == EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY) 25 else 0
                val tierScore = (7 - ref.authorityTier.rank) * 12
                val officialBonus = if (ref.isOfficialDomain) 15 else 0
                val docTypeBonus = when (ref.documentType) {
                    EvidenceDocumentType.PRIMARY_GUIDELINE -> 18
                    EvidenceDocumentType.OPERATIONAL_HANDBOOK -> 14
                    EvidenceDocumentType.SYSTEMATIC_REVIEW -> 12
                    EvidenceDocumentType.REGULATORY_LABEL -> 10
                    EvidenceDocumentType.ORIGINAL_RESEARCH -> 6
                    EvidenceDocumentType.TEXTBOOK_REFERENCE -> 4
                    EvidenceDocumentType.LOCAL_ADAPTATION -> -10
                    EvidenceDocumentType.SEARCH_SNIPPET -> -4
                    else -> 0
                }
                val contentBonus = when (ref.accessLevel) {
                    EvidenceAccessLevel.FULL_GUIDELINE_RETRIEVED -> 14
                    EvidenceAccessLevel.FULL_ARTICLE_RETRIEVED -> 12
                    EvidenceAccessLevel.FULL_TEXT_OPEN_ACCESS -> 10
                    EvidenceAccessLevel.LOCAL_CHUNK -> 8
                    EvidenceAccessLevel.ABSTRACT_ONLY -> 6
                    EvidenceAccessLevel.SEARCH_SNIPPET_ONLY -> 2
                    else -> 0
                }
                val authenticityBonus = when (ref.authenticityStatus) {
                    EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE -> 12
                    EvidenceAuthenticityStatus.VERIFIED_REPOSITORY_RECORD -> 6
                    EvidenceAuthenticityStatus.SECONDARY_WEBSITE -> -6
                    EvidenceAuthenticityStatus.UNVERIFIED -> -12
                    EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION -> -100
                }
                val totalScore = ref.relevanceScore + tierScore + specBonus + specificityBoost +
                    officialBonus + docTypeBonus + contentBonus + authenticityBonus
                ref.copy(relevanceScore = totalScore)
            }
            .sortedWith(
                compareByDescending<RetrievedEvidenceReference> { it.relevanceScore }
                    .thenBy { it.authorityTier.rank }
                    .thenByDescending { it.publicationYear ?: 0 }
            )
    }

    private val KNOWN_FABRICATED_PATTERNS = listOf(
        "2025 ethiopian health ethics proclamation",
        "ethiopian health ethics proclamation 2025",
        "ethiopian health ethics proclamation",
        "who global universal sepsis cure",
        "fake guideline",
        "placeholder guideline"
    )

    fun isKnownFabricatedCitation(text: String): Boolean {
        if (text.isBlank()) return false
        val norm = text.lowercase(Locale.US).replace(Regex("""\s+"""), " ")
        return KNOWN_FABRICATED_PATTERNS.any { norm.contains(it) }
    }

    fun detectFabricatedCitationsInText(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val norm = text.lowercase(Locale.US).replace(Regex("""\s+"""), " ")
        return KNOWN_FABRICATED_PATTERNS.filter { norm.contains(it) }.distinct()
    }

    fun isAuthorizedRepositoryHost(url: String): Boolean {
        val host = extractHost(url)
        return host.isNotEmpty() && REPOSITORY_HOSTS.any { repo ->
            host == repo || host.endsWith(".$repo")
        }
    }

    /**
     * Verifies source authenticity without assuming a document is official solely because its
     * title mentions WHO, CDC, AHA, ACC, or another recognized organization.
     */
    fun verifySourceAuthenticity(ref: RetrievedEvidenceReference): RetrievedEvidenceReference {
        val combinedText = "${ref.officialTitle} ${ref.issuingOrganization} ${ref.sourceUrl}"
        if (isKnownFabricatedCitation(combinedText)) {
            return ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION,
                authenticityNote = "Blocked known nonexistent/unverified citation; verify primary official source directly.",
                isOfficialDomain = false
            )
        }

        if (ref.retrievalMethod == EvidenceRetrievalMethod.LOCAL_INDEXED_LIBRARY) {
            return ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.UNVERIFIED,
                authenticityNote = "User-imported local file; confirm edition, issuing body, and currency directly."
            )
        }

        val hasRepoId = ref.doiOrPmid.contains("PMID:", ignoreCase = true) ||
            ref.doiOrPmid.contains("PMC", ignoreCase = true) ||
            ref.doiOrPmid.contains("DOI:", ignoreCase = true)
        val officialDomain = isOfficialMedicalDomain(ref.sourceUrl)
        val repoHost = isAuthorizedRepositoryHost(ref.sourceUrl)
        val titleClaimsRecognizedOrg = PROFILES.any { profile ->
            profile.tier.rank <= 3 && profile.keywords.any { kw ->
                val norm = ref.officialTitle.lowercase(Locale.US)
                if (kw.length <= 4 && kw.all { it.isLetterOrDigit() || it == '-' }) {
                    Regex("""(?<![a-z0-9])${Regex.escape(kw)}(?![a-z0-9])""").containsMatchIn(norm)
                } else {
                    norm.contains(kw)
                }
            }
        }
        val fromStructuredApi = ref.retrievalMethod == EvidenceRetrievalMethod.EUROPE_PMC_API ||
            ref.retrievalMethod == EvidenceRetrievalMethod.PUBMED_EUTILS_API

        return when {
            officialDomain -> ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE,
                authenticityNote = "Hosted on verified official organization domain (${extractHost(ref.sourceUrl)}).",
                isOfficialDomain = true
            )
            fromStructuredApi && hasRepoId && ref.authorityTier.rank <= 3 -> ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE,
                authenticityNote = "Retrieved from official biomedical index (${ref.retrievalMethod.label}, ${ref.doiOrPmid}); confirm issuing body and latest edition at official site.",
                isOfficialDomain = repoHost
            )
            fromStructuredApi && hasRepoId -> ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_REPOSITORY_RECORD,
                authenticityNote = "Indexed in ${ref.retrievalMethod.label} (${ref.doiOrPmid}); peer-reviewed repository record, not an official guideline host.",
                isOfficialDomain = false
            )
            ref.sourceUrl.isNotBlank() && !officialDomain && !repoHost && titleClaimsRecognizedOrg -> ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.UNVERIFIED,
                authenticityNote = "Title mentions an authoritative body, but URL (${extractHost(ref.sourceUrl)}) is NOT an official domain and no PMID/PMCID/DOI confirms authenticity.",
                isOfficialDomain = false
            )
            ref.sourceUrl.isNotBlank() && !officialDomain && !repoHost -> ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.SECONDARY_WEBSITE,
                authenticityNote = "Secondary website (${extractHost(ref.sourceUrl)}); confirm recommendations against primary official guideline.",
                isOfficialDomain = false
            )
            else -> ref.copy(
                authenticityStatus = EvidenceAuthenticityStatus.UNVERIFIED,
                authenticityNote = "Authenticity could not be independently established (missing official URL and repository ID).",
                isOfficialDomain = false
            )
        }
    }

    /**
     * Evaluates freshness strictly from publication/update metadata without automatically invalidating
     * older stable guidelines. Distinguishes CURRENT, RECENT_BUT_REVIEW_REQUIRED,
     * POTENTIALLY_OUTDATED, SUPERSEDED, and FRESHNESS_UNKNOWN.
     */
    fun assessFreshnessAndVersion(
        references: List<RetrievedEvidenceReference>,
        currentYear: Int = 2026
    ): List<RetrievedEvidenceReference> {
        val newestByOrg = references
            .filter { it.issuingOrganization.isNotBlank() && it.publicationYear != null }
            .groupBy { it.issuingOrganization.lowercase(Locale.US) }
            .mapValues { (_, list) -> list.maxByOrNull { it.publicationYear ?: 0 } }

        return references.map { ref ->
            val metadataYear = ExtractedDateMetadata.from(ref)
            val year = metadataYear.effectiveYear
            if (year == null) {
                ref.copy(
                    freshnessStatus = EvidenceFreshnessStatus.FRESHNESS_UNKNOWN,
                    freshnessNote = "Publication/update date not available in metadata; verify currency directly before relying."
                )
            } else {
                val newestSameOrg = ref.issuingOrganization.takeIf { it.isNotBlank() }
                    ?.let { newestByOrg[it.lowercase(Locale.US)] }
                val hasNewerSameOrg = newestSameOrg != null &&
                    newestSameOrg.officialTitle != ref.officialTitle &&
                    (newestSameOrg.publicationYear ?: 0) > year &&
                    shareTopicKeywords(ref.officialTitle, newestSameOrg.officialTitle)

                val ageYears = (currentYear - year).coerceAtLeast(0)
                when {
                    hasNewerSameOrg -> ref.copy(
                        freshnessStatus = EvidenceFreshnessStatus.SUPERSEDED,
                        supersededByTitle = newestSameOrg.officialTitle,
                        freshnessNote = "Newer ${ref.issuingOrganization} document (${newestSameOrg.publicationYear}) retrieved: \"${newestSameOrg.officialTitle}\". Verify whether this $year recommendation is superseded."
                    )
                    ageYears >= 6 &&
                        ref.documentType in setOf(
                            EvidenceDocumentType.PRIMARY_GUIDELINE,
                            EvidenceDocumentType.OPERATIONAL_HANDBOOK,
                            EvidenceDocumentType.SEARCH_SNIPPET,
                            EvidenceDocumentType.LOCAL_ADAPTATION,
                            EvidenceDocumentType.SYSTEMATIC_REVIEW
                        ) -> ref.copy(
                        freshnessStatus = EvidenceFreshnessStatus.POTENTIALLY_OUTDATED,
                        freshnessNote = "Published/updated $year ($ageYears years old). Not automatically invalid, but confirm no newer guideline update has replaced it."
                    )
                    ageYears in 3..5 -> ref.copy(
                        freshnessStatus = EvidenceFreshnessStatus.RECENT_BUT_REVIEW_REQUIRED,
                        freshnessNote = "Published/updated $year ($ageYears years old); check for interim focused updates before relying."
                    )
                    else -> ref.copy(
                        freshnessStatus = EvidenceFreshnessStatus.CURRENT,
                        freshnessNote = "Published/updated $year ($ageYears year(s) old); confirm applicability to the specific patient."
                    )
                }
            }
        }
    }

    private data class ExtractedDateMetadata(val effectiveYear: Int?) {
        companion object {
            fun from(ref: RetrievedEvidenceReference): ExtractedDateMetadata {
                // Prefer structured lastUpdatedDate / publicationDate metadata; never guess solely from vague titles unless API metadata absent
                val year = RetrievedEvidenceReference.extractYear(ref.lastUpdatedDate)
                    ?: RetrievedEvidenceReference.extractYear(ref.publicationDate)
                return ExtractedDateMetadata(year)
            }
        }
    }

    private fun shareTopicKeywords(a: String, b: String): Boolean {
        val stop = setOf("guideline", "guidelines", "clinical", "practice", "management", "update", "international", "consolidated", "statement", "consensus", "treatment", "care", "the", "and", "for", "with")
        val tokensA = Regex("[a-z]{3,}").findAll(a.lowercase(Locale.US)).map { it.value }.filter { it !in stop }.toSet()
        val tokensB = Regex("[a-z]{3,}").findAll(b.lowercase(Locale.US)).map { it.value }.filter { it !in stop }.toSet()
        return tokensA.intersect(tokensB).isNotEmpty()
    }
}
