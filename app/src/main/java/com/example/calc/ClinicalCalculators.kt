package com.example.calc

import java.util.Locale
import kotlin.math.abs

enum class ConfidenceTag(val badge: String) {
    HIGH("[HIGH]"),
    CHECK("[CHECK]"),
    CONTESTED("[CONTESTED]")
}

enum class GlucoseUnit(val label: String) {
    MG_DL("mg/dL"),
    MMOL_L("mmol/L")
}

sealed interface CalculatorOutcome<out T> {
    data class Success<T>(val value: T) : CalculatorOutcome<T>
    data class ValidationError(val errors: List<String>) : CalculatorOutcome<Nothing> {
        val message: String get() = errors.joinToString("\n")
    }
}

data class CriterionBreakdown(
    val label: String,
    val selected: Boolean,
    val pointsAwarded: Int,
    val weightDescription: String
)

data class OutputRow(
    val label: String,
    val value: String,
    val formula: String? = null,
    val confidenceTag: ConfidenceTag? = null,
    val note: String? = null
)

data class CorrectedSodiumResult(
    val measuredNaMeqL: Double,
    val glucoseMgDl: Double,
    val glucoseMmolL: Double,
    val correctedNaMeqL: Double,
    val formula: String,
    val notes: List<String>,
    val sourceCitation: String
)

data class AnionGapDeltaResult(
    val anionGapMeqL: Double,
    val deltaRatio: Double?,
    val anionGapInterpretation: String,
    val deltaRatioInterpretation: String,
    val formulas: List<String>,
    val notes: List<String>,
    val sourceCitation: String
)

data class WintersFormulaResult(
    val bicarbonateMeqL: Double,
    val expectedPaCo2MmHg: Double,
    val lowPaCo2MmHg: Double,
    val highPaCo2MmHg: Double,
    val formula: String,
    val interpretationGuide: List<String>,
    val sourceCitation: String
)

data class ScoredCriteriaResult(
    val calculatorName: String,
    val totalScore: Int,
    val maxScore: Int,
    val minScore: Int,
    val riskBand: String,
    val criteria: List<CriterionBreakdown>,
    val notes: List<String>,
    val sourceCitation: String
)

data class ParklandFormulaResult(
    val weightKg: Double,
    val tbsaPercent: Double,
    val total24HrMl: Double,
    val first8HrMl: Double,
    val next16HrMl: Double,
    val first8HrRateMlPerHr: Double,
    val next16HrRateMlPerHr: Double,
    val formula: String,
    val notes: List<String>,
    val sourceCitation: String
)

data class PritchardRegimenResult(
    val loadingIvText: String,
    val loadingImText: String,
    val maintenanceText: String,
    val urineOutputMlPerHr: Double,
    val hasOliguriaWarning: Boolean,
    val warningMessage: String?,
    val monitoringChecklist: List<String>,
    val sourceCitation: String
)

data class Biostats2x2Result(
    val tp: Int,
    val fp: Int,
    val fn: Int,
    val tn: Int,
    val sensitivity: Double?,
    val specificity: Double?,
    val ppv: Double?,
    val npv: Double?,
    val lrPositive: Double?,
    val lrNegative: Double?,
    val cer: Double?,
    val eer: Double?,
    val arr: Double?,
    val rrr: Double?,
    val nnt: Double?,
    val rows: List<OutputRow>,
    val notes: List<String>,
    val sourceCitation: String
)

object ClinicalCalculators {

    private const val MG_DL_PER_MMOL_L_GLUCOSE = 18.0182

    fun parseRequiredDouble(raw: String, fieldName: String): CalculatorOutcome<Double> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return CalculatorOutcome.ValidationError(listOf("$fieldName is required."))
        }
        val parsed = trimmed.toDoubleOrNull()
            ?: return CalculatorOutcome.ValidationError(listOf("$fieldName must be a valid number."))
        if (!parsed.isFinite()) {
            return CalculatorOutcome.ValidationError(listOf("$fieldName must be a finite number."))
        }
        return CalculatorOutcome.Success(parsed)
    }

    fun parseRequiredInt(raw: String, fieldName: String): CalculatorOutcome<Int> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return CalculatorOutcome.ValidationError(listOf("$fieldName is required."))
        }
        val parsed = trimmed.toIntOrNull()
            ?: return CalculatorOutcome.ValidationError(listOf("$fieldName must be a whole number."))
        return CalculatorOutcome.Success(parsed)
    }

    /**
     * 1. Corrected Sodium (Katz formula)
     * Corrected Na = Measured Na + 0.016 * (Glucose[mg/dL] - 100)
     */
    fun calculateCorrectedSodium(
        measuredNaMeqL: Double,
        glucoseValue: Double,
        glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL
    ): CalculatorOutcome<CorrectedSodiumResult> {
        val errors = mutableListOf<String>()
        if (!measuredNaMeqL.isFinite() || measuredNaMeqL <= 0.0) {
            errors += "Measured sodium must be a positive finite number."
        } else if (measuredNaMeqL < 50.0 || measuredNaMeqL > 250.0) {
            errors += "Measured sodium must be between 50 and 250 mEq/L."
        }

        if (!glucoseValue.isFinite() || glucoseValue < 0.0) {
            errors += "Glucose must be a non-negative finite number."
        }

        if (errors.isNotEmpty()) {
            return CalculatorOutcome.ValidationError(errors)
        }

        val glucoseMgDl = when (glucoseUnit) {
            GlucoseUnit.MG_DL -> glucoseValue
            GlucoseUnit.MMOL_L -> glucoseValue * MG_DL_PER_MMOL_L_GLUCOSE
        }
        val glucoseMmolL = when (glucoseUnit) {
            GlucoseUnit.MG_DL -> glucoseValue / MG_DL_PER_MMOL_L_GLUCOSE
            GlucoseUnit.MMOL_L -> glucoseValue
        }

        if (glucoseMgDl > 3000.0) {
            return CalculatorOutcome.ValidationError(
                listOf("Glucose exceeds physiological maximum (3000 mg/dL / 166.5 mmol/L).")
            )
        }

        val correctedNa = measuredNaMeqL + 0.016 * (glucoseMgDl - 100.0)
        val notes = mutableListOf(
            "Katz correction factor: +1.6 mEq/L Na per 100 mg/dL glucose above 100 mg/dL ${ConfidenceTag.HIGH.badge}.",
            "Unit conversion used: 1 mmol/L glucose = 18.0182 mg/dL ${ConfidenceTag.HIGH.badge}.",
            "Alternative Hillier factor (+2.4 mEq/L per 100 mg/dL, especially > 400 mg/dL) is sometimes cited ${ConfidenceTag.CONTESTED.badge}."
        )
        if (glucoseMgDl <= 100.0) {
            notes += "Glucose is <= 100 mg/dL ${ConfidenceTag.CHECK.badge}; clinical hyperglycaemic dilution correction is normally applied only when glucose > 100 mg/dL."
        }

        return CalculatorOutcome.Success(
            CorrectedSodiumResult(
                measuredNaMeqL = measuredNaMeqL,
                glucoseMgDl = glucoseMgDl,
                glucoseMmolL = glucoseMmolL,
                correctedNaMeqL = correctedNa,
                formula = "Corrected Na = Na + 0.016 x (Glucose [mg/dL] - 100)",
                notes = notes,
                sourceCitation = "Katz hyperglycaemic hyponatraemia correction formula (and Hillier comparison note); source year not verified"
            )
        )
    }

    /**
     * 2. Anion Gap & Delta Ratio
     * AG = Na - (Cl + HCO3)
     * Delta ratio = (AG - 12) / (24 - HCO3)
     */
    fun calculateAnionGapAndDelta(
        sodiumMeqL: Double,
        chlorideMeqL: Double,
        bicarbonateMeqL: Double
    ): CalculatorOutcome<AnionGapDeltaResult> {
        val errors = mutableListOf<String>()
        if (!sodiumMeqL.isFinite() || sodiumMeqL !in 50.0..250.0) {
            errors += "Sodium (Na) must be between 50 and 250 mEq/L."
        }
        if (!chlorideMeqL.isFinite() || chlorideMeqL !in 30.0..200.0) {
            errors += "Chloride (Cl) must be between 30 and 200 mEq/L."
        }
        if (!bicarbonateMeqL.isFinite() || bicarbonateMeqL <= 0.0 || bicarbonateMeqL > 80.0) {
            errors += "Bicarbonate (HCO3) must be greater than 0 and at most 80 mEq/L."
        }
        if (errors.isNotEmpty()) {
            return CalculatorOutcome.ValidationError(errors)
        }

        val anionGap = sodiumMeqL - (chlorideMeqL + bicarbonateMeqL)
        val agInterpretation = when {
            anionGap > 12.0 ->
                "Elevated anion gap (> 12 mEq/L ${ConfidenceTag.CHECK.badge}): consistent with high anion gap metabolic acidosis (HAGMA) if acidaemic."
            anionGap in 8.0..12.0 ->
                "Normal anion gap (8-12 mEq/L ${ConfidenceTag.CHECK.badge}; note upper lab limit 12-16 mEq/L ${ConfidenceTag.CONTESTED.badge})."
            else ->
                "Low anion gap (< 8 mEq/L ${ConfidenceTag.CHECK.badge}): consider hypoalbuminaemia, paraproteinaemia, or lab/halide interference."
        }

        val denominator = 24.0 - bicarbonateMeqL
        val deltaRatio: Double? = if (abs(denominator) < 1e-9 || bicarbonateMeqL >= 24.0) {
            null
        } else {
            (anionGap - 12.0) / denominator
        }

        val deltaInterpretation = when {
            abs(denominator) < 1e-9 ->
                "Delta ratio indeterminate: denominator (24 - HCO3) is 0 when HCO3 = 24 mEq/L ${ConfidenceTag.CHECK.badge}."
            bicarbonateMeqL > 24.0 ->
                "Delta ratio not applicable: HCO3 > 24 mEq/L ${ConfidenceTag.CHECK.badge} (no net HCO3 deficit from 24 mEq/L; evaluate for metabolic alkalosis or chronic respiratory acidosis)."
            anionGap <= 12.0 ->
                "Delta ratio (${formatDecimal(deltaRatio!!, 2)}) not elevated because AG <= 12 mEq/L ${ConfidenceTag.CHECK.badge}; evaluate for normal anion gap (hyperchloraemic) acidosis if HCO3 is low."
            deltaRatio!! < 0.4 ->
                "Delta ratio < 0.4 ${ConfidenceTag.CHECK.badge}: hyperchloraemic normal anion gap metabolic acidosis (NAGMA) predominates or coexists with mild HAGMA."
            deltaRatio < 0.8 ->
                "Delta ratio 0.4-0.8 ${ConfidenceTag.CHECK.badge}: mixed HAGMA + NAGMA (or uraemic acidosis component)."
            deltaRatio <= 2.0 ->
                "Delta ratio 0.8-2.0 (classic pure HAGMA band 1.0-2.0 ${ConfidenceTag.HIGH.badge}; 0.8-1.0 ${ConfidenceTag.CHECK.badge}): consistent with uncomplicated HAGMA (note lactic acidosis often ~1.6 ${ConfidenceTag.CONTESTED.badge})."
            else ->
                "Delta ratio > 2.0 ${ConfidenceTag.HIGH.badge}: suggests concurrent metabolic alkalosis or pre-existing elevated HCO3 (e.g., chronic respiratory acidosis)."
        }

        return CalculatorOutcome.Success(
            AnionGapDeltaResult(
                anionGapMeqL = anionGap,
                deltaRatio = deltaRatio,
                anionGapInterpretation = agInterpretation,
                deltaRatioInterpretation = deltaInterpretation,
                formulas = listOf(
                    "Anion Gap = Na - (Cl + HCO3)",
                    "Delta Ratio = (AG - 12) / (24 - HCO3)"
                ),
                notes = listOf(
                    "Reference normal AG baseline 12 mEq/L (range 8-12 mEq/L) ${ConfidenceTag.CHECK.badge}; ion-selective electrode analyzers vary (up to 16 mEq/L) ${ConfidenceTag.CONTESTED.badge}.",
                    "Hypoalbuminaemia lowers measured AG (~2.5 mEq/L per 1 g/dL albumin drop below 4.0 g/dL) ${ConfidenceTag.HIGH.badge}."
                ),
                sourceCitation = "Standard serum anion gap and delta-delta ratio acid-base principles; source year not verified"
            )
        )
    }

    /**
     * 3. Winter's Formula
     * Expected PaCO2 = 1.5 * HCO3 + 8 +/- 2 mmHg
     */
    fun calculateWintersFormula(
        bicarbonateMeqL: Double
    ): CalculatorOutcome<WintersFormulaResult> {
        if (!bicarbonateMeqL.isFinite() || bicarbonateMeqL <= 0.0 || bicarbonateMeqL > 80.0) {
            return CalculatorOutcome.ValidationError(
                listOf("Bicarbonate (HCO3) must be greater than 0 and at most 80 mEq/L.")
            )
        }

        val expected = 1.5 * bicarbonateMeqL + 8.0
        val low = expected - 2.0
        val high = expected + 2.0

        val guide = mutableListOf(
            "Expected compensated PaCO2 range: ${formatDecimal(low, 1)} to ${formatDecimal(high, 1)} mmHg (+/- 2 mmHg tolerance ${ConfidenceTag.HIGH.badge}).",
            "Measured PaCO2 > ${formatDecimal(high, 1)} mmHg: inadequate respiratory compensation / concurrent primary respiratory acidosis ${ConfidenceTag.HIGH.badge}.",
            "Measured PaCO2 < ${formatDecimal(low, 1)} mmHg: excessive hyperventilation / concurrent primary respiratory alkalosis ${ConfidenceTag.HIGH.badge}."
        )
        if (bicarbonateMeqL < 5.0) {
            guide += "HCO3 < 5 mEq/L ${ConfidenceTag.CHECK.badge}: physiological hyperventilation rarely lowers PaCO2 below ~10-12 mmHg."
        }
        if (bicarbonateMeqL > 24.0) {
            guide += "Note: Winter's formula applies to metabolic acidosis (HCO3 < 22-24 mEq/L) ${ConfidenceTag.HIGH.badge}."
        }

        return CalculatorOutcome.Success(
            WintersFormulaResult(
                bicarbonateMeqL = bicarbonateMeqL,
                expectedPaCo2MmHg = expected,
                lowPaCo2MmHg = low,
                highPaCo2MmHg = high,
                formula = "Expected PaCO2 = (1.5 x HCO3) + 8 +/- 2 mmHg",
                interpretationGuide = guide,
                sourceCitation = "Winter's formula for respiratory compensation in metabolic acidosis; source year not verified"
            )
        )
    }

    /**
     * 4. Wells Score for DVT
     */
    fun calculateWellsDvtScore(
        activeCancer: Boolean,
        paralysisParesisOrImmobilization: Boolean,
        recentlyBedriddenOrMajorSurgery: Boolean,
        localizedDeepVeinTenderness: Boolean,
        entireLegSwollen: Boolean,
        calfSwellingAtLeast3Cm: Boolean,
        pittingEdemaConfinedToSymptomaticLeg: Boolean,
        collateralSuperficialVeins: Boolean,
        previouslyDocumentedDvt: Boolean,
        alternativeDiagnosisAtLeastAsLikely: Boolean
    ): CalculatorOutcome<ScoredCriteriaResult> {
        val criteria = listOf(
            CriterionBreakdown("Active cancer (treatment within 6 months or palliative)", activeCancer, if (activeCancer) 1 else 0, "+1"),
            CriterionBreakdown("Paralysis, paresis, or recent plaster immobilization of lower extremity", paralysisParesisOrImmobilization, if (paralysisParesisOrImmobilization) 1 else 0, "+1"),
            CriterionBreakdown("Recently bedridden > 3 days or major surgery within 12 weeks", recentlyBedriddenOrMajorSurgery, if (recentlyBedriddenOrMajorSurgery) 1 else 0, "+1"),
            CriterionBreakdown("Localized tenderness along deep venous system", localizedDeepVeinTenderness, if (localizedDeepVeinTenderness) 1 else 0, "+1"),
            CriterionBreakdown("Entire leg swollen", entireLegSwollen, if (entireLegSwollen) 1 else 0, "+1"),
            CriterionBreakdown("Calf swelling >= 3 cm compared with asymptomatic leg (10 cm below tibial tuberosity)", calfSwellingAtLeast3Cm, if (calfSwellingAtLeast3Cm) 1 else 0, "+1"),
            CriterionBreakdown("Pitting oedema confined to symptomatic leg", pittingEdemaConfinedToSymptomaticLeg, if (pittingEdemaConfinedToSymptomaticLeg) 1 else 0, "+1"),
            CriterionBreakdown("Collateral superficial veins (non-varicose)", collateralSuperficialVeins, if (collateralSuperficialVeins) 1 else 0, "+1"),
            CriterionBreakdown("Previously documented DVT", previouslyDocumentedDvt, if (previouslyDocumentedDvt) 1 else 0, "+1"),
            CriterionBreakdown("Alternative diagnosis at least as likely as DVT", alternativeDiagnosisAtLeastAsLikely, if (alternativeDiagnosisAtLeastAsLikely) -2 else 0, "-2")
        )
        val total = criteria.sumOf { it.pointsAwarded }

        val twoTier = if (total >= 2) {
            "2-tier: DVT Likely (score >= 2 ${ConfidenceTag.HIGH.badge})"
        } else {
            "2-tier: DVT Unlikely (score <= 1 ${ConfidenceTag.HIGH.badge})"
        }
        val threeTier = when {
            total <= 0 -> "3-tier: Low probability (score <= 0 ${ConfidenceTag.CHECK.badge})"
            total in 1..2 -> "3-tier: Moderate probability (score 1-2 ${ConfidenceTag.CHECK.badge})"
            else -> "3-tier: High probability (score >= 3 ${ConfidenceTag.HIGH.badge})"
        }

        return CalculatorOutcome.Success(
            ScoredCriteriaResult(
                calculatorName = "Wells Score for DVT",
                totalScore = total,
                maxScore = 9,
                minScore = -2,
                riskBand = "$twoTier | $threeTier",
                criteria = criteria,
                notes = listOf(
                    "DVT Unlikely (<= 1 ${ConfidenceTag.HIGH.badge}): D-dimer negative generally excludes DVT; if D-dimer positive, proceed to compression ultrasound.",
                    "DVT Likely (>= 2 ${ConfidenceTag.HIGH.badge}): compression venous ultrasound indicated directly.",
                    "Includes 'Previously documented DVT (+1)' from the modified Wells DVT rule ${ConfidenceTag.CHECK.badge}."
                ),
                sourceCitation = "Wells clinical prediction rule for deep vein thrombosis (modified 2-tier / 3-tier); source year not verified"
            )
        )
    }

    /**
     * 5. CURB-65 Pneumonia Severity Score
     */
    fun calculateCurb65Score(
        confusion: Boolean,
        ureaMmolL: Double,
        respiratoryRatePerMin: Int,
        systolicBpMmHg: Int,
        diastolicBpMmHg: Int,
        ageYears: Int
    ): CalculatorOutcome<ScoredCriteriaResult> {
        val errors = mutableListOf<String>()
        if (!ureaMmolL.isFinite() || ureaMmolL < 0.0 || ureaMmolL > 150.0) {
            errors += "Urea must be between 0 and 150 mmol/L."
        }
        if (respiratoryRatePerMin <= 0 || respiratoryRatePerMin > 120) {
            errors += "Respiratory rate must be between 1 and 120 breaths/min."
        }
        if (systolicBpMmHg !in 20..350) {
            errors += "Systolic BP must be between 20 and 350 mmHg."
        }
        if (diastolicBpMmHg !in 10..250) {
            errors += "Diastolic BP must be between 10 and 250 mmHg."
        }
        if (systolicBpMmHg in 20..350 && diastolicBpMmHg in 10..250 && diastolicBpMmHg > systolicBpMmHg) {
            errors += "Diastolic BP cannot exceed Systolic BP."
        }
        if (ageYears !in 0..130) {
            errors += "Age must be between 0 and 130 years."
        }
        if (errors.isNotEmpty()) {
            return CalculatorOutcome.ValidationError(errors)
        }

        val uremiaMet = ureaMmolL > 7.0
        val rrMet = respiratoryRatePerMin >= 30
        val bpMet = systolicBpMmHg < 90 || diastolicBpMmHg <= 60
        val ageMet = ageYears >= 65

        val criteria = listOf(
            CriterionBreakdown("C - Confusion (new onset / AMT <= 8 ${ConfidenceTag.CHECK.badge})", confusion, if (confusion) 1 else 0, "+1"),
            CriterionBreakdown("U - Urea > 7 mmol/L ${ConfidenceTag.HIGH.badge} (entered: ${formatDecimal(ureaMmolL, 1)} mmol/L)", uremiaMet, if (uremiaMet) 1 else 0, "+1"),
            CriterionBreakdown("R - Respiratory rate >= 30/min ${ConfidenceTag.HIGH.badge} (entered: $respiratoryRatePerMin/min)", rrMet, if (rrMet) 1 else 0, "+1"),
            CriterionBreakdown("B - BP: SBP < 90 or DBP <= 60 mmHg ${ConfidenceTag.HIGH.badge} (entered: $systolicBpMmHg/$diastolicBpMmHg)", bpMet, if (bpMet) 1 else 0, "+1"),
            CriterionBreakdown("65 - Age >= 65 years ${ConfidenceTag.HIGH.badge} (entered: $ageYears yrs)", ageMet, if (ageMet) 1 else 0, "+1")
        )
        val total = criteria.sumOf { it.pointsAwarded }

        val band = when (total) {
            0, 1 -> "Score 0-1 (${ConfidenceTag.HIGH.badge}): Low severity - consider home/outpatient management if clinically appropriate."
            2 -> "Score 2 (${ConfidenceTag.HIGH.badge}): Moderate severity - consider short inpatient admission or hospital-supervised outpatient care ${ConfidenceTag.CHECK.badge}."
            else -> "Score 3-5 (${ConfidenceTag.HIGH.badge}): Severe pneumonia - hospitalize promptly and assess for ICU/HDU admission (especially scores 4-5 ${ConfidenceTag.CHECK.badge})."
        }

        return CalculatorOutcome.Success(
            ScoredCriteriaResult(
                calculatorName = "CURB-65 Score",
                totalScore = total,
                maxScore = 5,
                minScore = 0,
                riskBand = band,
                criteria = criteria,
                notes = listOf(
                    "Do not rely on CURB-65 alone; factor in hypoxaemia, multilobar infiltrates, comorbidities, and ability to take oral therapy ${ConfidenceTag.CHECK.badge}.",
                    "Equivalent BUN cutoff often cited as > 19-20 mg/dL ${ConfidenceTag.CHECK.badge}."
                ),
                sourceCitation = "British Thoracic Society (BTS) CURB-65 community-acquired pneumonia severity score; source year not verified"
            )
        )
    }

    /**
     * 6. CHA2DS2-VASc Score
     */
    fun calculateCha2ds2VascScore(
        chfOrLvDysfunction: Boolean,
        hypertension: Boolean,
        ageYears: Int,
        diabetesMellitus: Boolean,
        strokeTiaOrThromboembolism: Boolean,
        vascularDisease: Boolean,
        femaleSex: Boolean
    ): CalculatorOutcome<ScoredCriteriaResult> {
        if (ageYears !in 0..130) {
            return CalculatorOutcome.ValidationError(listOf("Age must be between 0 and 130 years."))
        }

        val age75Plus = ageYears >= 75
        val age65To74 = ageYears in 65..74

        val criteria = listOf(
            CriterionBreakdown("C - Congestive heart failure / LV dysfunction", chfOrLvDysfunction, if (chfOrLvDysfunction) 1 else 0, "+1"),
            CriterionBreakdown("H - Hypertension", hypertension, if (hypertension) 1 else 0, "+1"),
            CriterionBreakdown("A2 - Age >= 75 years ${ConfidenceTag.HIGH.badge} (entered: $ageYears yrs)", age75Plus, if (age75Plus) 2 else 0, "+2"),
            CriterionBreakdown("D - Diabetes mellitus", diabetesMellitus, if (diabetesMellitus) 1 else 0, "+1"),
            CriterionBreakdown("S2 - Stroke, TIA, or thromboembolism history", strokeTiaOrThromboembolism, if (strokeTiaOrThromboembolism) 2 else 0, "+2"),
            CriterionBreakdown("V - Vascular disease (prior MI, PAD, or aortic plaque)", vascularDisease, if (vascularDisease) 1 else 0, "+1"),
            CriterionBreakdown("A - Age 65-74 years ${ConfidenceTag.HIGH.badge} (entered: $ageYears yrs)", age65To74, if (age65To74) 1 else 0, "+1"),
            CriterionBreakdown("Sc - Sex category (female)", femaleSex, if (femaleSex) 1 else 0, "+1")
        )
        val total = criteria.sumOf { it.pointsAwarded }

        val band = when {
            total == 0 ->
                "Score 0 (${ConfidenceTag.HIGH.badge}): Low stroke risk (~0%-0.2%/yr ${ConfidenceTag.CHECK.badge}); oral anticoagulation generally not recommended."
            total == 1 && femaleSex && !chfOrLvDysfunction && !hypertension && !age75Plus && !age65To74 && !diabetesMellitus && !strokeTiaOrThromboembolism && !vascularDisease ->
                "Score 1 from female sex alone (${ConfidenceTag.HIGH.badge}): Low baseline risk; anticoagulation generally not recommended (${ConfidenceTag.CONTESTED.badge} sex modifier)."
            total == 1 ->
                "Score 1 in male (${ConfidenceTag.CHECK.badge}): Low-to-moderate risk (~1.3%/yr ${ConfidenceTag.CHECK.badge}); oral anticoagulation should be considered."
            total == 2 && femaleSex ->
                "Score 2 in female (1 non-sex risk factor) (${ConfidenceTag.CHECK.badge}): Moderate risk; oral anticoagulation should be considered."
            else ->
                "Score >= 2 in male or >= 3 in female (${ConfidenceTag.HIGH.badge}): Elevated stroke risk (~2.2% at score 2 rising to >12%/yr at score 9 ${ConfidenceTag.CHECK.badge}); oral anticoagulation recommended unless contraindicated."
        }

        return CalculatorOutcome.Success(
            ScoredCriteriaResult(
                calculatorName = "CHA2DS2-VASc Score",
                totalScore = total,
                maxScore = 9,
                minScore = 0,
                riskBand = band,
                criteria = criteria,
                notes = listOf(
                    "Age >= 75 (+2) and Age 65-74 (+1) are mutually exclusive ${ConfidenceTag.HIGH.badge}.",
                    "Role of female sex (+1) as an independent point vs risk modifier varies in newer atrial fibrillation guidelines (CHA2DS2-VA) ${ConfidenceTag.CONTESTED.badge}."
                ),
                sourceCitation = "Lip et al. / ESC CHA2DS2-VASc atrial fibrillation stroke risk score; source year not verified"
            )
        )
    }

    /**
     * 7. Parkland Formula
     * Total 24h = 4 mL * weight (kg) * %TBSA
     * First 8 hours (from time of burn) = 50%; Next 16 hours = 50%
     */
    fun calculateParklandFormula(
        weightKg: Double,
        tbsaPercent: Double
    ): CalculatorOutcome<ParklandFormulaResult> {
        val errors = mutableListOf<String>()
        if (!weightKg.isFinite() || weightKg <= 0.0 || weightKg > 500.0) {
            errors += "Weight must be greater than 0 and at most 500 kg."
        }
        if (!tbsaPercent.isFinite() || tbsaPercent <= 0.0 || tbsaPercent > 100.0) {
            errors += "%TBSA must be greater than 0 and at most 100%."
        }
        if (errors.isNotEmpty()) {
            return CalculatorOutcome.ValidationError(errors)
        }

        val total24h = 4.0 * weightKg * tbsaPercent
        val first8h = total24h / 2.0
        val next16h = total24h / 2.0

        return CalculatorOutcome.Success(
            ParklandFormulaResult(
                weightKg = weightKg,
                tbsaPercent = tbsaPercent,
                total24HrMl = total24h,
                first8HrMl = first8h,
                next16HrMl = next16h,
                first8HrRateMlPerHr = first8h / 8.0,
                next16HrRateMlPerHr = next16h / 16.0,
                formula = "Total 24h Crystalloid = 4 mL x Weight (kg) x %TBSA (half in first 8h from burn time, half in next 16h)",
                notes = listOf(
                    "Measure the first 8-hour window from the TIME OF BURN, not time of arrival ${ConfidenceTag.HIGH.badge}.",
                    "Standard Parkland uses 4 mL/kg/%TBSA ${ConfidenceTag.HIGH.badge}; some updated trauma/ATLS protocols initiate adult thermal burn resuscitation at 2 mL/kg/%TBSA to avoid fluid creep ${ConfidenceTag.CONTESTED.badge}.",
                    "Titrate Lactated Ringer's to target urine output (~0.5 mL/kg/hr in adults ${ConfidenceTag.HIGH.badge}; ~1.0 mL/kg/hr in children < 30 kg ${ConfidenceTag.CHECK.badge})."
                ),
                sourceCitation = "Baxter / Parkland burn fluid resuscitation formula (with ATLS resuscitation context); source year not verified"
            )
        )
    }

    /**
     * 8. Alvarado Score (MANTRELS)
     */
    fun calculateAlvaradoScore(
        migrationToRlq: Boolean,
        anorexia: Boolean,
        nauseaOrVomiting: Boolean,
        rlqTenderness: Boolean,
        reboundPain: Boolean,
        elevatedTemperature: Boolean,
        leukocytosis: Boolean,
        leftShiftNeutrophils: Boolean
    ): CalculatorOutcome<ScoredCriteriaResult> {
        val criteria = listOf(
            CriterionBreakdown("M - Migration of pain to RLQ", migrationToRlq, if (migrationToRlq) 1 else 0, "+1"),
            CriterionBreakdown("A - Anorexia", anorexia, if (anorexia) 1 else 0, "+1"),
            CriterionBreakdown("N - Nausea / vomiting", nauseaOrVomiting, if (nauseaOrVomiting) 1 else 0, "+1"),
            CriterionBreakdown("T - Tenderness in right lower quadrant (RLQ)", rlqTenderness, if (rlqTenderness) 2 else 0, "+2"),
            CriterionBreakdown("R - Rebound tenderness", reboundPain, if (reboundPain) 1 else 0, "+1"),
            CriterionBreakdown("E - Elevated temperature (>= 37.3 C ${ConfidenceTag.CHECK.badge})", elevatedTemperature, if (elevatedTemperature) 1 else 0, "+1"),
            CriterionBreakdown("L - Leukocytosis (WBC > 10,000/mm3 ${ConfidenceTag.HIGH.badge})", leukocytosis, if (leukocytosis) 2 else 0, "+2"),
            CriterionBreakdown("S - Shift of WBC to left (neutrophils > 75% ${ConfidenceTag.CHECK.badge})", leftShiftNeutrophils, if (leftShiftNeutrophils) 1 else 0, "+1")
        )
        val total = criteria.sumOf { it.pointsAwarded }

        val band = when {
            total <= 4 -> "Score 0-4 (${ConfidenceTag.HIGH.badge}): Appendicitis unlikely - consider alternative diagnosis or safe discharge/reassessment ${ConfidenceTag.CHECK.badge}."
            total in 5..6 -> "Score 5-6 (${ConfidenceTag.HIGH.badge}): Equivocal / compatible with appendicitis - serial observation and/or imaging (ultrasound or CT) advised ${ConfidenceTag.CHECK.badge}."
            total in 7..8 -> "Score 7-8 (${ConfidenceTag.HIGH.badge}): Probable acute appendicitis - prompt surgical evaluation."
            else -> "Score 9-10 (${ConfidenceTag.HIGH.badge}): Very probable acute appendicitis - urgent surgical management indicated ${ConfidenceTag.CHECK.badge}."
        }

        return CalculatorOutcome.Success(
            ScoredCriteriaResult(
                calculatorName = "Alvarado Score (MANTRELS)",
                totalScore = total,
                maxScore = 10,
                minScore = 0,
                riskBand = band,
                criteria = criteria,
                notes = listOf(
                    "Temperature cut-off (>= 37.3 C vs > 37.5 C) varies slightly across clinical implementations ${ConfidenceTag.CONTESTED.badge}.",
                    "Performance may be lower in women of reproductive age, elderly, or pregnant patients; supplement with imaging when equivocal ${ConfidenceTag.CHECK.badge}."
                ),
                sourceCitation = "Alvarado (MANTRELS) clinical scoring system for acute appendicitis; source year not verified"
            )
        )
    }

    /**
     * 9. Pritchard Magnesium Sulfate Regimen
     * Loading: 4 g of 20% IV over 5 minutes, then 10 g IM (5 g per buttock) of 50%.
     * Maintenance: 5 g IM every 4 hours.
     */
    fun calculatePritchardRegimen(
        urineOutputMlPerHour: Double,
        localProtocolNote: String? = null
    ): CalculatorOutcome<PritchardRegimenResult> {
        if (!urineOutputMlPerHour.isFinite() || urineOutputMlPerHour < 0.0 || urineOutputMlPerHour > 2000.0) {
            return CalculatorOutcome.ValidationError(
                listOf("Urine output must be between 0 and 2000 mL/hour.")
            )
        }

        val protocolTrimmed = localProtocolNote?.trim().orEmpty()
        val maintenanceSuffix = if (protocolTrimmed.isEmpty()) {
            "continue per local protocol"
        } else {
            protocolTrimmed
        }

        val oliguria = urineOutputMlPerHour < 30.0
        val warning = if (oliguria) {
            "WARNING: Urine output (${formatDecimal(urineOutputMlPerHour, 1)} mL/hour) is < 30 mL/hour ${ConfidenceTag.HIGH.badge}. " +
                "Withhold/delay maintenance MgSO4 and assess for magnesium toxicity (patellar reflexes, respiratory rate >= 16/min ${ConfidenceTag.CHECK.badge}, and serum Mg if available)."
        } else {
            null
        }

        return CalculatorOutcome.Success(
            PritchardRegimenResult(
                loadingIvText = "4 g of 20% MgSO4 IV slowly over 5 minutes (20 mL of 20% solution) ${ConfidenceTag.HIGH.badge}",
                loadingImText = "10 g of 50% MgSO4 deep IM (5 g [10 mL] into each buttock, with 1 mL of 2% lignocaine if protocol permits) ${ConfidenceTag.HIGH.badge}",
                maintenanceText = "5 g of 50% MgSO4 IM every 4 hours (alternating buttocks) - $maintenanceSuffix ${ConfidenceTag.HIGH.badge}",
                urineOutputMlPerHr = urineOutputMlPerHour,
                hasOliguriaWarning = oliguria,
                warningMessage = warning,
                monitoringChecklist = listOf(
                    "Urine output >= 30 mL/hour before each maintenance dose ${ConfidenceTag.HIGH.badge} (some protocols cite > 25-30 mL/hour or >= 100 mL over 4 hours ${ConfidenceTag.CHECK.badge}).",
                    "Patellar (deep tendon) reflexes must be present before each maintenance dose ${ConfidenceTag.HIGH.badge}.",
                    "Respiratory rate >= 16 breaths/min before each maintenance dose ${ConfidenceTag.CHECK.badge}.",
                    "Keep 10% calcium gluconate (1 g / 10 mL IV over 10 min ${ConfidenceTag.CHECK.badge}) available as antidote for magnesium toxicity."
                ),
                sourceCitation = "Pritchard magnesium sulfate regimen for eclampsia/severe pre-eclampsia; source year not verified"
            )
        )
    }

    /**
     * 10. 2x2 Biostatistics
     * Table layout:
     *   Row 1 (Test+ / Experimental): TP (a), FP (b)
     *   Row 2 (Test- / Control):      FN (c), TN (d)
     */
    fun calculateTwoByTwoBiostats(
        tp: Int,
        fp: Int,
        fn: Int,
        tn: Int
    ): CalculatorOutcome<Biostats2x2Result> {
        val errors = mutableListOf<String>()
        if (tp < 0) errors += "TP must be >= 0."
        if (fp < 0) errors += "FP must be >= 0."
        if (fn < 0) errors += "FN must be >= 0."
        if (tn < 0) errors += "TN must be >= 0."
        if (errors.isEmpty() && (tp + fp + fn + tn) <= 0) {
            errors += "At least one cell count (TP, FP, FN, TN) must be greater than 0."
        }
        if (errors.isNotEmpty()) {
            return CalculatorOutcome.ValidationError(errors)
        }

        val sens: Double? = if (tp + fn > 0) tp.toDouble() / (tp + fn) else null
        val spec: Double? = if (tn + fp > 0) tn.toDouble() / (tn + fp) else null
        val ppv: Double? = if (tp + fp > 0) tp.toDouble() / (tp + fp) else null
        val npv: Double? = if (tn + fn > 0) tn.toDouble() / (tn + fn) else null
        val lrPos: Double? = if (sens != null && spec != null && (1.0 - spec) > 1e-12) {
            sens / (1.0 - spec)
        } else null
        val lrNeg: Double? = if (sens != null && spec != null && spec > 1e-12) {
            (1.0 - sens) / spec
        } else null

        // Treatment/Cohort interpretation:
        // Row 1 = Exposed/Experimental (events = TP, non-events = FP)
        // Row 2 = Unexposed/Control (events = FN, non-events = TN)
        val eer: Double? = if (tp + fp > 0) tp.toDouble() / (tp + fp) else null
        val cer: Double? = if (fn + tn > 0) fn.toDouble() / (fn + tn) else null
        val arr: Double? = if (cer != null && eer != null) cer - eer else null
        val rrr: Double? = if (arr != null && cer != null && abs(cer) > 1e-12) arr / cer else null
        val nnt: Double? = if (arr != null && abs(arr) > 1e-12) 1.0 / arr else null

        val rows = listOf(
            OutputRow(
                label = "Sensitivity",
                value = sens?.let { "${formatDecimal(it * 100.0, 2)}% (${formatDecimal(it, 4)})" }
                    ?: "Undefined (TP + FN = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "Sensitivity = TP / (TP + FN)",
                confidenceTag = ConfidenceTag.HIGH
            ),
            OutputRow(
                label = "Specificity",
                value = spec?.let { "${formatDecimal(it * 100.0, 2)}% (${formatDecimal(it, 4)})" }
                    ?: "Undefined (TN + FP = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "Specificity = TN / (TN + FP)",
                confidenceTag = ConfidenceTag.HIGH
            ),
            OutputRow(
                label = "Positive Predictive Value (PPV)",
                value = ppv?.let { "${formatDecimal(it * 100.0, 2)}% (${formatDecimal(it, 4)})" }
                    ?: "Undefined (TP + FP = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "PPV = TP / (TP + FP)",
                confidenceTag = ConfidenceTag.HIGH
            ),
            OutputRow(
                label = "Negative Predictive Value (NPV)",
                value = npv?.let { "${formatDecimal(it * 100.0, 2)}% (${formatDecimal(it, 4)})" }
                    ?: "Undefined (TN + FN = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "NPV = TN / (TN + FN)",
                confidenceTag = ConfidenceTag.HIGH
            ),
            OutputRow(
                label = "Positive Likelihood Ratio (LR+)",
                value = lrPos?.let { formatDecimal(it, 2) }
                    ?: "Undefined (1 - Specificity = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "LR+ = Sensitivity / (1 - Specificity)",
                confidenceTag = ConfidenceTag.HIGH,
                note = "LR+ > 10 strongly rules in disease ${ConfidenceTag.HIGH.badge}."
            ),
            OutputRow(
                label = "Negative Likelihood Ratio (LR-)",
                value = lrNeg?.let { formatDecimal(it, 3) }
                    ?: "Undefined (Specificity = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "LR- = (1 - Sensitivity) / Specificity",
                confidenceTag = ConfidenceTag.HIGH,
                note = "LR- < 0.1 strongly rules out disease ${ConfidenceTag.HIGH.badge}."
            ),
            OutputRow(
                label = "Absolute Risk Reduction (ARR)",
                value = arr?.let {
                    val signNote = if (it < 0) " (Absolute Risk Increase)" else ""
                    "${formatDecimal(it * 100.0, 2)}% (${formatDecimal(it, 4)})$signNote"
                } ?: "Undefined (row total = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "ARR = CER - EER = [FN / (FN + TN)] - [TP / (TP + FP)]",
                confidenceTag = ConfidenceTag.HIGH
            ),
            OutputRow(
                label = "Relative Risk Reduction (RRR)",
                value = rrr?.let { "${formatDecimal(it * 100.0, 2)}% (${formatDecimal(it, 4)})" }
                    ?: "Undefined (CER = 0) ${ConfidenceTag.CHECK.badge}",
                formula = "RRR = (CER - EER) / CER",
                confidenceTag = ConfidenceTag.HIGH
            ),
            OutputRow(
                label = "Number Needed to Treat (NNT)",
                value = when {
                    nnt == null -> "Undefined (ARR = 0) ${ConfidenceTag.CHECK.badge}"
                    nnt > 0 -> "${formatDecimal(nnt, 2)} (NNT)"
                    else -> "${formatDecimal(abs(nnt), 2)} (NNH; ARR < 0)"
                },
                formula = "NNT = 1 / ARR",
                confidenceTag = ConfidenceTag.HIGH,
                note = "Rounding NNT up to the next whole patient is common in clinical reporting ${ConfidenceTag.CHECK.badge}."
            )
        )

        return CalculatorOutcome.Success(
            Biostats2x2Result(
                tp = tp,
                fp = fp,
                fn = fn,
                tn = tn,
                sensitivity = sens,
                specificity = spec,
                ppv = ppv,
                npv = npv,
                lrPositive = lrPos,
                lrNegative = lrNeg,
                cer = cer,
                eer = eer,
                arr = arr,
                rrr = rrr,
                nnt = nnt,
                rows = rows,
                notes = listOf(
                    "Diagnostic 2x2: Row 1 = Test+ (TP, FP), Row 2 = Test- (FN, TN) ${ConfidenceTag.HIGH.badge}.",
                    "Therapeutic 2x2: Row 1 = Intervention/Exposed (TP events, FP non-events; EER = TP/(TP+FP)), Row 2 = Control/Unexposed (FN events, TN non-events; CER = FN/(FN+TN)) ${ConfidenceTag.HIGH.badge}."
                ),
                sourceCitation = "Standard clinical epidemiology and diagnostic/therapeutic 2x2 biostatistics definitions; source year not verified"
            )
        )
    }

    fun formatDecimal(value: Double, decimals: Int): String {
        return String.format(Locale.US, "%.${decimals}f", value)
    }
}
