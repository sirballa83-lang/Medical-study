package com.example.data.model

enum class LabUnitSystem(val label: String, val shortLabel: String) {
    CONVENTIONAL("Conventional", "Conv"),
    SI("SI", "SI");

    fun toggled(): LabUnitSystem = if (this == CONVENTIONAL) SI else CONVENTIONAL

    companion object {
        fun fromStored(raw: String?): LabUnitSystem =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CONVENTIONAL
    }
}

enum class LabPanelCategory(val label: String) {
    ALL("All"),
    SERUM_CHEM("BMP / Chem"),
    LIVER("Hepatic"),
    CBC("CBC"),
    ABG("ABG"),
    CARDIAC("Cardiac"),
    COAG("Coag"),
    ENDOCRINE("Endocrine"),
    LIPIDS("Lipids"),
    IRON("Iron"),
    CSF("CSF")
}

data class LabReferenceEntry(
    val id: String,
    val category: LabPanelCategory,
    val name: String,
    val conventionalRange: String,
    val siRange: String,
    val tag: String = "HIGH",
    val note: String = ""
) {
    fun rangeFor(unitSystem: LabUnitSystem): String =
        if (unitSystem == LabUnitSystem.CONVENTIONAL) conventionalRange else siRange
}

/**
 * Offline board-exam reference values supporting Conventional <-> SI switching.
 * Ranges are standard textbook teaching references; lab-specific cutoffs are marked [CHECK].
 */
object LabReferenceCatalog {

    const val DISCLAIMER_TEXT =
        "Reference ranges vary by laboratory assay. Verify critical cutoffs against your local lab sheet."

    val entries: List<LabReferenceEntry> = listOf(
        // BMP / Serum Chemistry
        LabReferenceEntry("na", LabPanelCategory.SERUM_CHEM, "Sodium (Na⁺)", "136–145 mEq/L", "136–145 mmol/L"),
        LabReferenceEntry("k", LabPanelCategory.SERUM_CHEM, "Potassium (K⁺)", "3.5–5.0 mEq/L", "3.5–5.0 mmol/L"),
        LabReferenceEntry("cl", LabPanelCategory.SERUM_CHEM, "Chloride (Cl⁻)", "95–105 mEq/L", "95–105 mmol/L"),
        LabReferenceEntry("hco3", LabPanelCategory.SERUM_CHEM, "Bicarbonate (HCO₃⁻)", "22–28 mEq/L", "22–28 mmol/L"),
        LabReferenceEntry("bun", LabPanelCategory.SERUM_CHEM, "BUN (Urea nitrogen)", "7–20 mg/dL", "2.5–7.1 mmol/L", tag = "CHECK"),
        LabReferenceEntry("cr", LabPanelCategory.SERUM_CHEM, "Creatinine (adult)", "0.6–1.2 mg/dL", "53–106 µmol/L", tag = "CHECK", note = "Sex/muscle-mass dependent"),
        LabReferenceEntry("glu", LabPanelCategory.SERUM_CHEM, "Glucose (fasting)", "70–99 mg/dL", "3.9–5.5 mmol/L", note = "DM fasting ≥126 mg/dL (≥7.0 mmol/L)"),
        LabReferenceEntry("ca", LabPanelCategory.SERUM_CHEM, "Calcium (total)", "8.4–10.2 mg/dL", "2.1–2.55 mmol/L", tag = "CHECK", note = "Correct for albumin"),
        LabReferenceEntry("mg", LabPanelCategory.SERUM_CHEM, "Magnesium (Mg²⁺)", "1.5–2.0 mEq/L", "0.75–1.0 mmol/L", tag = "CHECK"),
        LabReferenceEntry("phos", LabPanelCategory.SERUM_CHEM, "Phosphate (PO₄³⁻)", "3.0–4.5 mg/dL", "0.97–1.45 mmol/L", tag = "CHECK"),
        LabReferenceEntry("osm", LabPanelCategory.SERUM_CHEM, "Serum osmolality", "275–295 mOsm/kg", "275–295 mmol/kg"),
        LabReferenceEntry("uric", LabPanelCategory.SERUM_CHEM, "Uric acid", "3.0–8.2 mg/dL", "178–488 µmol/L", tag = "CHECK"),
        LabReferenceEntry("lactate", LabPanelCategory.SERUM_CHEM, "Lactate (venous)", "0.5–2.2 mEq/L", "0.5–2.2 mmol/L", tag = "CHECK"),

        // Hepatic Panel
        LabReferenceEntry("ast", LabPanelCategory.LIVER, "AST", "12–38 U/L", "0.20–0.65 µkat/L", tag = "CHECK"),
        LabReferenceEntry("alt", LabPanelCategory.LIVER, "ALT", "10–40 U/L", "0.17–0.68 µkat/L", tag = "CHECK"),
        LabReferenceEntry("alp", LabPanelCategory.LIVER, "Alkaline phosphatase", "25–100 U/L", "0.43–1.70 µkat/L", tag = "CHECK"),
        LabReferenceEntry("tbil", LabPanelCategory.LIVER, "Bilirubin (total)", "0.1–1.0 mg/dL", "2–17 µmol/L", tag = "CHECK"),
        LabReferenceEntry("dbil", LabPanelCategory.LIVER, "Bilirubin (direct)", "0.0–0.3 mg/dL", "0–5 µmol/L", tag = "CHECK"),
        LabReferenceEntry("alb", LabPanelCategory.LIVER, "Albumin", "3.5–5.5 g/dL", "35–55 g/L"),
        LabReferenceEntry("tprot", LabPanelCategory.LIVER, "Total protein", "6.0–7.8 g/dL", "60–78 g/L"),

        // CBC
        LabReferenceEntry("wbc", LabPanelCategory.CBC, "WBC", "4,500–11,000 /mm³", "4.5–11.0 ×10⁹/L"),
        LabReferenceEntry("hgb_m", LabPanelCategory.CBC, "Hemoglobin (M / F)", "13.5–17.5 / 12.0–16.0 g/dL", "135–175 / 120–160 g/L"),
        LabReferenceEntry("hct_m", LabPanelCategory.CBC, "Hematocrit (M / F)", "41–53% / 36–46%", "0.41–0.53 / 0.36–0.46"),
        LabReferenceEntry("mcv", LabPanelCategory.CBC, "MCV", "80–100 fL", "80–100 fL"),
        LabReferenceEntry("plt", LabPanelCategory.CBC, "Platelets", "150,000–400,000 /mm³", "150–400 ×10⁹/L"),

        // ABG
        LabReferenceEntry("ph", LabPanelCategory.ABG, "Arterial pH", "7.35–7.45", "7.35–7.45"),
        LabReferenceEntry("paco2", LabPanelCategory.ABG, "PaCO₂", "33–45 mmHg", "4.4–6.0 kPa"),
        LabReferenceEntry("pao2", LabPanelCategory.ABG, "PaO₂ (room air)", "75–105 mmHg", "10.0–14.0 kPa", tag = "CHECK"),

        // Cardiac & Coagulation
        LabReferenceEntry("trop", LabPanelCategory.CARDIAC, "Troponin I / T", "Assay-specific", "Assay-specific", tag = "CHECK", note = "Compare to 99th percentile URL"),
        LabReferenceEntry("inr", LabPanelCategory.COAG, "PT / INR", "11–15 s / 0.8–1.2", "11–15 s / 0.8–1.2", tag = "CHECK"),
        LabReferenceEntry("aptt", LabPanelCategory.COAG, "aPTT", "25–40 s", "25–40 s", tag = "CHECK"),
        LabReferenceEntry("ddimer", LabPanelCategory.COAG, "D-dimer", "<500 ng/mL FEU", "<0.50 mg/L FEU", tag = "CHECK", note = "Age-adjust if >50 yrs"),

        // Endocrine / Lipids / Iron
        LabReferenceEntry("tsh", LabPanelCategory.ENDOCRINE, "TSH", "0.5–5.0 µU/mL", "0.5–5.0 mIU/L", tag = "CHECK"),
        LabReferenceEntry("hba1c", LabPanelCategory.ENDOCRINE, "HbA1c", "<5.7% normal; ≥6.5% DM", "<39 mmol/mol; ≥48 mmol/mol"),
        LabReferenceEntry("chol", LabPanelCategory.LIPIDS, "Total cholesterol", "<200 mg/dL desirable", "<5.2 mmol/L desirable", tag = "CHECK"),
        LabReferenceEntry("ldl", LabPanelCategory.LIPIDS, "LDL-C", "<100 mg/dL optimal", "<2.6 mmol/L optimal", tag = "CHECK"),
        LabReferenceEntry("tg", LabPanelCategory.LIPIDS, "Triglycerides", "<150 mg/dL", "<1.7 mmol/L", tag = "CHECK"),
        LabReferenceEntry("ferritin", LabPanelCategory.IRON, "Ferritin", "15–200 ng/mL", "15–200 µg/L", tag = "CHECK", note = "Acute-phase reactant"),

        // CSF
        LabReferenceEntry("csf_wbc", LabPanelCategory.CSF, "CSF WBC", "0–5 cells/mm³", "0–5 ×10⁶/L"),
        LabReferenceEntry("csf_prot", LabPanelCategory.CSF, "CSF protein", "15–45 mg/dL", "0.15–0.45 g/L", tag = "CHECK"),
        LabReferenceEntry("csf_glu", LabPanelCategory.CSF, "CSF glucose", "40–70 mg/dL", "2.2–3.9 mmol/L", tag = "CHECK", note = "~2/3 serum glucose")
    )

    fun filter(
        category: LabPanelCategory,
        query: String
    ): List<LabReferenceEntry> {
        val trimmed = query.trim().lowercase()
        return entries.filter { entry ->
            val catOk = category == LabPanelCategory.ALL || entry.category == category
            val qOk = trimmed.isEmpty() ||
                entry.name.lowercase().contains(trimmed) ||
                entry.category.label.lowercase().contains(trimmed) ||
                entry.note.lowercase().contains(trimmed)
            catOk && qOk
        }
    }
}

/**
 * Splits a clinical vignette stem into readable clauses/sentences so the resident can tap
 * any phrase in Highlight mode to mark clues one-handed without altering underlying text.
 */
object StemClauseSplitter {
    private val CLAUSE_BOUNDARY = Regex("(?<=[.!?;\\n])\\s+")

    fun splitIntoSegments(stem: String): List<String> {
        if (stem.isBlank()) return emptyList()
        val raw = stem.split(CLAUSE_BOUNDARY)
        return raw.map { it.trimEnd() }.filter { it.isNotEmpty() }.ifEmpty { listOf(stem) }
    }
}
