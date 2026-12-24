package com.example.data.model

enum class ExamTrack(val label: String, val badge: String) {
    USMLE_STEP_3("USMLE Step 3", "Step 3"),
    ERMP_2027("ERMP 2027", "ERMP"),
    NEET_PG("NEET-PG", "NEET-PG"),
    INI_CET("INI-CET", "INI-CET"),
    FMGE("FMGE", "FMGE")
}

enum class SubjectTrack(
    val id: String,
    val displayName: String,
    val shortName: String,
    val primaryGuideline: String
) {
    SURGERY("surgery", "Surgery", "Surgery", "ATLS 11th Ed. / WSES / Ethiopian STG"),
    GYNOBS("gynobs", "Gynobs (OB/GYN)", "Gynobs", "ACOG / WHO 2025 PPH / Ethiopian STG"),
    PEDIATRICS("pediatrics", "Pediatrics", "Peds", "AAP NRP / WHO Pocket Book / IMNCI"),
    ETHICS("ethics", "Ethics (Localized)", "Ethics", "Ethiopian legal reference (verify current law) / AMA"),
    PSYCHIATRY("psychiatry", "Psychiatry", "Psych", "DSM-5-TR / APA / WHO mhGAP"),
    DERMATOLOGY("dermatology", "Dermatology", "Derm", "AAD / WHO Leprosy MDT / NACO 2024"),
    ENT("ent", "ENT", "ENT", "AAO-HNS / Dhingra / Airway Protocol"),
    OPHTHALMOLOGY("ophthalmology", "Ophthalmology", "Ophtho", "AAO PPP / WHO SAFE Trachoma"),
    INTERNAL_MEDICINE("internal_medicine", "Internal Medicine", "Med", "Harrison's 21st / ACC-AHA / IDSA / STG"),
    MISCELLANEOUS("miscellaneous", "Misc (FMT/Radio/Biostats)", "Misc", "ACR / USPSTF / Toxicology / Biostats")
}

enum class ConfidenceTag(val label: String, val description: String) {
    HIGH("HIGH", "Concordant across international & local guidelines"),
    CHECK("CHECK", "Single-source or transcript pearl — verify cutoffs"),
    CONTESTED("CONTESTED", "Guidelines differ by region or recent update")
}

enum class AnkiDeckSourceFormat(val label: String) {
    APKG("APKG"),
    TSV("TSV"),
    CSV("CSV")
}

enum class AnkiCardTrack(
    val label: String,
    val shortBadge: String,
    val isClozeType: Boolean,
    val isDeckImportTrack: Boolean = false
) {
    CLOZE_TSV(
        label = "Cloze TSV ({{c1::...}})",
        shortBadge = "CLOZE TSV",
        isClozeType = true,
        isDeckImportTrack = false
    ),
    VIGNETTE_BASIC_HTML(
        label = "Vignette Basic HTML (|)",
        shortBadge = "BASIC HTML",
        isClozeType = false,
        isDeckImportTrack = false
    ),
    APKG_CLOZE(
        label = "APKG Cloze",
        shortBadge = "APKG · CLOZE",
        isClozeType = true,
        isDeckImportTrack = true
    ),
    APKG_BASIC(
        label = "APKG Basic",
        shortBadge = "APKG · BASIC",
        isClozeType = false,
        isDeckImportTrack = true
    ),
    TSV_CLOZE(
        label = "TSV Cloze",
        shortBadge = "TSV · CLOZE",
        isClozeType = true,
        isDeckImportTrack = true
    ),
    TSV_BASIC(
        label = "TSV Basic",
        shortBadge = "TSV · BASIC",
        isClozeType = false,
        isDeckImportTrack = true
    ),
    CSV_CLOZE(
        label = "CSV Cloze",
        shortBadge = "CSV · CLOZE",
        isClozeType = true,
        isDeckImportTrack = true
    ),
    CSV_BASIC(
        label = "CSV Basic",
        shortBadge = "CSV · BASIC",
        isClozeType = false,
        isDeckImportTrack = true
    );

    companion object {
        fun fromName(name: String): AnkiCardTrack? =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

        fun forDeckImport(source: AnkiDeckSourceFormat, isCloze: Boolean): AnkiCardTrack = when (source) {
            AnkiDeckSourceFormat.APKG -> if (isCloze) APKG_CLOZE else APKG_BASIC
            AnkiDeckSourceFormat.TSV -> if (isCloze) TSV_CLOZE else TSV_BASIC
            AnkiDeckSourceFormat.CSV -> if (isCloze) CSV_CLOZE else CSV_BASIC
        }

        fun isClozeTrack(trackName: String): Boolean =
            fromName(trackName)?.isClozeType ?: trackName.contains("CLOZE", ignoreCase = true)
    }
}

data class NotebookSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val subjectTrack: SubjectTrack,
    val coreBooks: List<String>,
    val guidelines: List<String>,
    val openAccessUrls: List<String>,
    val batch1Count: Int,
    val batch2Count: Int,
    val systemPrompt: String
)

data class RevisionRow(
    val parameter: String,
    val internationalStandard: String,
    val ethiopianOrExamPearl: String
)

data class ExternalResourceLink(
    val id: String,
    val title: String,
    val category: String,
    val description: String,
    val url: String
)

data class InternalGuidelineDoc(
    val id: String,
    val title: String,
    val category: String,
    val summary: String,
    val keyHighlights: List<String>
)
