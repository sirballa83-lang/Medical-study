package com.example.calc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClinicalCalculatorsTest {

    // --- Helper ---

    private fun <T> assertSuccess(outcome: CalculatorOutcome<T>): T {
        assertTrue("Expected Success but got $outcome", outcome is CalculatorOutcome.Success<T>)
        return (outcome as CalculatorOutcome.Success<T>).value
    }

    private fun assertValidationError(outcome: CalculatorOutcome<*>): List<String> {
        assertTrue("Expected ValidationError but got $outcome", outcome is CalculatorOutcome.ValidationError)
        return (outcome as CalculatorOutcome.ValidationError).errors
    }

    // --- Parsing Tests ---

    @Test
    fun `parseRequiredDouble rejects blank non-numeric NaN and Infinity`() {
        assertValidationError(ClinicalCalculators.parseRequiredDouble("   ", "Sodium"))
        assertValidationError(ClinicalCalculators.parseRequiredDouble("abc", "Sodium"))
        assertValidationError(ClinicalCalculators.parseRequiredDouble("NaN", "Sodium"))
        assertValidationError(ClinicalCalculators.parseRequiredDouble("Infinity", "Sodium"))

        val ok = assertSuccess(ClinicalCalculators.parseRequiredDouble(" 132.5 ", "Sodium"))
        assertEquals(132.5, ok, 1e-9)
    }

    @Test
    fun `parseRequiredInt rejects blank decimals and non-numeric`() {
        assertValidationError(ClinicalCalculators.parseRequiredInt("", "Age"))
        assertValidationError(ClinicalCalculators.parseRequiredInt("12.5", "Age"))
        assertValidationError(ClinicalCalculators.parseRequiredInt("xyz", "Age"))

        val ok = assertSuccess(ClinicalCalculators.parseRequiredInt(" 65 ", "Age"))
        assertEquals(65, ok)
    }

    // --- 1. Corrected Sodium ---

    @Test
    fun `corrected sodium calculates accurately in mg per dL`() {
        // Na = 130, Glucose = 400 mg/dL -> 130 + 0.016 * (400 - 100) = 134.8
        val res = assertSuccess(
            ClinicalCalculators.calculateCorrectedSodium(
                measuredNaMeqL = 130.0,
                glucoseValue = 400.0,
                glucoseUnit = GlucoseUnit.MG_DL
            )
        )
        assertEquals(134.8, res.correctedNaMeqL, 0.001)
        assertEquals(400.0, res.glucoseMgDl, 0.001)
        assertTrue(res.sourceCitation.contains("source year not verified"))
        assertTrue(res.notes.any { it.contains("[HIGH]") })
        assertTrue(res.notes.any { it.contains("[CONTESTED]") })
    }

    @Test
    fun `corrected sodium converts mmol per L accurately`() {
        // Na = 132, Glucose = 20 mmol/L -> glucoseMgDl = 20 * 18.0182 = 360.364
        // Corrected Na = 132 + 0.016 * (360.364 - 100) = 136.165824
        val res = assertSuccess(
            ClinicalCalculators.calculateCorrectedSodium(
                measuredNaMeqL = 132.0,
                glucoseValue = 20.0,
                glucoseUnit = GlucoseUnit.MMOL_L
            )
        )
        assertEquals(360.364, res.glucoseMgDl, 0.01)
        assertEquals(136.166, res.correctedNaMeqL, 0.01)
    }

    @Test
    fun `corrected sodium rejects out of range or negative inputs`() {
        assertValidationError(ClinicalCalculators.calculateCorrectedSodium(40.0, 200.0, GlucoseUnit.MG_DL))
        assertValidationError(ClinicalCalculators.calculateCorrectedSodium(135.0, -5.0, GlucoseUnit.MG_DL))
        assertValidationError(ClinicalCalculators.calculateCorrectedSodium(135.0, 4000.0, GlucoseUnit.MG_DL))
    }

    // --- 2. Anion Gap & Delta Ratio ---

    @Test
    fun `anion gap and delta ratio calculate correctly for pure HAGMA`() {
        // Na = 140, Cl = 100, HCO3 = 14 -> AG = 26, Delta = (26 - 12) / (24 - 14) = 1.4
        val res = assertSuccess(
            ClinicalCalculators.calculateAnionGapAndDelta(
                sodiumMeqL = 140.0,
                chlorideMeqL = 100.0,
                bicarbonateMeqL = 14.0
            )
        )
        assertEquals(26.0, res.anionGapMeqL, 1e-6)
        assertNotNull(res.deltaRatio)
        assertEquals(1.4, res.deltaRatio!!, 1e-6)
        assertTrue(res.deltaRatioInterpretation.contains("[HIGH]"))
        assertTrue(res.sourceCitation.contains("source year not verified"))
    }

    @Test
    fun `delta ratio handles HCO3 equals 24 division by zero gracefully`() {
        val res = assertSuccess(
            ClinicalCalculators.calculateAnionGapAndDelta(
                sodiumMeqL = 140.0,
                chlorideMeqL = 100.0,
                bicarbonateMeqL = 24.0
            )
        )
        assertEquals(16.0, res.anionGapMeqL, 1e-6)
        assertNull(res.deltaRatio)
        assertTrue(res.deltaRatioInterpretation.contains("indeterminate", ignoreCase = true))
    }

    @Test
    fun `delta ratio handles HCO3 greater than 24 cleanly`() {
        val res = assertSuccess(
            ClinicalCalculators.calculateAnionGapAndDelta(
                sodiumMeqL = 140.0,
                chlorideMeqL = 96.0,
                bicarbonateMeqL = 30.0
            )
        )
        assertEquals(14.0, res.anionGapMeqL, 1e-6)
        assertNull(res.deltaRatio)
        assertTrue(res.deltaRatioInterpretation.contains("not applicable", ignoreCase = true))
    }

    @Test
    fun `anion gap rejects invalid electrolyte bounds`() {
        assertValidationError(ClinicalCalculators.calculateAnionGapAndDelta(30.0, 100.0, 15.0))
        assertValidationError(ClinicalCalculators.calculateAnionGapAndDelta(140.0, 250.0, 15.0))
        assertValidationError(ClinicalCalculators.calculateAnionGapAndDelta(140.0, 100.0, 0.0))
    }

    // --- 3. Winter's Formula ---

    @Test
    fun `winters formula computes expected PaCO2 and range`() {
        // HCO3 = 12 -> 1.5 * 12 + 8 = 26 +/- 2 -> 24..28
        val res = assertSuccess(ClinicalCalculators.calculateWintersFormula(12.0))
        assertEquals(26.0, res.expectedPaCo2MmHg, 1e-6)
        assertEquals(24.0, res.lowPaCo2MmHg, 1e-6)
        assertEquals(28.0, res.highPaCo2MmHg, 1e-6)
        assertTrue(res.sourceCitation.contains("source year not verified"))
    }

    @Test
    fun `winters formula rejects non-positive bicarbonate`() {
        assertValidationError(ClinicalCalculators.calculateWintersFormula(0.0))
        assertValidationError(ClinicalCalculators.calculateWintersFormula(-4.0))
    }

    // --- 4. Wells Score for DVT ---

    @Test
    fun `wells dvt score computes breakdown with alternative diagnosis deduction`() {
        // 3 positive criteria (+3) and alternative diagnosis (-2) => total 1 (Unlikely in 2-tier, Moderate in 3-tier)
        val res = assertSuccess(
            ClinicalCalculators.calculateWellsDvtScore(
                activeCancer = true,
                paralysisParesisOrImmobilization = false,
                recentlyBedriddenOrMajorSurgery = false,
                localizedDeepVeinTenderness = true,
                entireLegSwollen = false,
                calfSwellingAtLeast3Cm = true,
                pittingEdemaConfinedToSymptomaticLeg = false,
                collateralSuperficialVeins = false,
                previouslyDocumentedDvt = false,
                alternativeDiagnosisAtLeastAsLikely = true
            )
        )
        assertEquals(10, res.criteria.size)
        assertEquals(1, res.totalScore)
        assertTrue(res.riskBand.contains("DVT Unlikely"))
        assertTrue(res.riskBand.contains("Moderate probability"))
        assertEquals(-2, res.criteria.last().pointsAwarded)
        assertTrue(res.sourceCitation.contains("source year not verified"))
    }

    @Test
    fun `wells dvt score identifies likely and high probability when score is 3 or higher`() {
        val res = assertSuccess(
            ClinicalCalculators.calculateWellsDvtScore(
                activeCancer = true,
                paralysisParesisOrImmobilization = true,
                recentlyBedriddenOrMajorSurgery = false,
                localizedDeepVeinTenderness = true,
                entireLegSwollen = false,
                calfSwellingAtLeast3Cm = false,
                pittingEdemaConfinedToSymptomaticLeg = false,
                collateralSuperficialVeins = false,
                previouslyDocumentedDvt = false,
                alternativeDiagnosisAtLeastAsLikely = false
            )
        )
        assertEquals(3, res.totalScore)
        assertTrue(res.riskBand.contains("DVT Likely"))
        assertTrue(res.riskBand.contains("High probability"))
    }

    // --- 5. CURB-65 ---

    @Test
    fun `curb65 scores all 5 criteria correctly`() {
        val maxCase = assertSuccess(
            ClinicalCalculators.calculateCurb65Score(
                confusion = true,
                ureaMmolL = 8.5,
                respiratoryRatePerMin = 32,
                systolicBpMmHg = 85,
                diastolicBpMmHg = 55,
                ageYears = 70
            )
        )
        assertEquals(5, maxCase.criteria.size)
        assertEquals(5, maxCase.totalScore)
        assertTrue(maxCase.riskBand.contains("Severe pneumonia"))

        val zeroCase = assertSuccess(
            ClinicalCalculators.calculateCurb65Score(
                confusion = false,
                ureaMmolL = 5.0,
                respiratoryRatePerMin = 18,
                systolicBpMmHg = 120,
                diastolicBpMmHg = 80,
                ageYears = 45
            )
        )
        assertEquals(0, zeroCase.totalScore)
        assertTrue(zeroCase.riskBand.contains("Low severity"))
    }

    @Test
    fun `curb65 rejects diastolic above systolic BP`() {
        val errors = assertValidationError(
            ClinicalCalculators.calculateCurb65Score(
                confusion = false,
                ureaMmolL = 5.0,
                respiratoryRatePerMin = 20,
                systolicBpMmHg = 80,
                diastolicBpMmHg = 90,
                ageYears = 50
            )
        )
        assertTrue(errors.any { it.contains("Diastolic BP cannot exceed Systolic BP") })
    }

    // --- 6. CHA2DS2-VASc ---

    @Test
    fun `cha2ds2vasc does not double count age 75 plus and age 65 to 74`() {
        val age80 = assertSuccess(
            ClinicalCalculators.calculateCha2ds2VascScore(
                chfOrLvDysfunction = false,
                hypertension = false,
                ageYears = 80,
                diabetesMellitus = false,
                strokeTiaOrThromboembolism = false,
                vascularDisease = false,
                femaleSex = false
            )
        )
        assertEquals(2, age80.totalScore)
        val a2 = age80.criteria.first { it.label.startsWith("A2") }
        val a = age80.criteria.first { it.label.startsWith("A ") }
        assertEquals(2, a2.pointsAwarded)
        assertEquals(0, a.pointsAwarded)

        val age70 = assertSuccess(
            ClinicalCalculators.calculateCha2ds2VascScore(
                chfOrLvDysfunction = false,
                hypertension = false,
                ageYears = 70,
                diabetesMellitus = false,
                strokeTiaOrThromboembolism = false,
                vascularDisease = false,
                femaleSex = true
            )
        )
        // Age 65-74 (+1) + Female sex (+1) = 2
        assertEquals(2, age70.totalScore)
        assertTrue(age70.riskBand.contains("female (1 non-sex risk factor)"))
    }

    @Test
    fun `cha2ds2vasc recognizes female sex only score 1`() {
        val res = assertSuccess(
            ClinicalCalculators.calculateCha2ds2VascScore(
                chfOrLvDysfunction = false,
                hypertension = false,
                ageYears = 40,
                diabetesMellitus = false,
                strokeTiaOrThromboembolism = false,
                vascularDisease = false,
                femaleSex = true
            )
        )
        assertEquals(1, res.totalScore)
        assertTrue(res.riskBand.contains("female sex alone"))
        assertTrue(res.riskBand.contains("[CONTESTED]"))
    }

    // --- 7. Parkland Formula ---

    @Test
    fun `parkland formula calculates total and hourly fluid rates accurately`() {
        // 70 kg, 40% TBSA -> 4 * 70 * 40 = 11,200 mL
        // First 8h = 5,600 mL (700 mL/hr); Next 16h = 5,600 mL (350 mL/hr)
        val res = assertSuccess(
            ClinicalCalculators.calculateParklandFormula(
                weightKg = 70.0,
                tbsaPercent = 40.0
            )
        )
        assertEquals(11200.0, res.total24HrMl, 0.001)
        assertEquals(5600.0, res.first8HrMl, 0.001)
        assertEquals(5600.0, res.next16HrMl, 0.001)
        assertEquals(700.0, res.first8HrRateMlPerHr, 0.001)
        assertEquals(350.0, res.next16HrRateMlPerHr, 0.001)
        assertTrue(res.notes.any { it.contains("TIME OF BURN") })
        assertTrue(res.notes.any { it.contains("[CONTESTED]") })
    }

    @Test
    fun `parkland formula rejects invalid weight and TBSA`() {
        assertValidationError(ClinicalCalculators.calculateParklandFormula(0.0, 20.0))
        assertValidationError(ClinicalCalculators.calculateParklandFormula(70.0, 105.0))
        assertValidationError(ClinicalCalculators.calculateParklandFormula(70.0, 0.0))
    }

    // --- 8. Alvarado Score ---

    @Test
    fun `alvarado score assigns 2 points to RLQ tenderness and leukocytosis and 1 to others`() {
        val maxRes = assertSuccess(
            ClinicalCalculators.calculateAlvaradoScore(
                migrationToRlq = true,
                anorexia = true,
                nauseaOrVomiting = true,
                rlqTenderness = true,
                reboundPain = true,
                elevatedTemperature = true,
                leukocytosis = true,
                leftShiftNeutrophils = true
            )
        )
        assertEquals(8, maxRes.criteria.size)
        assertEquals(10, maxRes.totalScore)
        assertTrue(maxRes.riskBand.contains("Very probable acute appendicitis"))

        val tAndLOnly = assertSuccess(
            ClinicalCalculators.calculateAlvaradoScore(
                migrationToRlq = false,
                anorexia = false,
                nauseaOrVomiting = false,
                rlqTenderness = true,
                reboundPain = false,
                elevatedTemperature = false,
                leukocytosis = true,
                leftShiftNeutrophils = false
            )
        )
        assertEquals(4, tAndLOnly.totalScore)
        assertTrue(tAndLOnly.riskBand.contains("Appendicitis unlikely"))
    }

    // --- 9. Pritchard Regimen ---

    @Test
    fun `pritchard regimen triggers oliguria warning below 30 mL per hour and defaults local protocol note`() {
        val oliguric = assertSuccess(
            ClinicalCalculators.calculatePritchardRegimen(
                urineOutputMlPerHour = 20.0,
                localProtocolNote = null
            )
        )
        assertTrue(oliguric.hasOliguriaWarning)
        assertNotNull(oliguric.warningMessage)
        assertTrue(oliguric.warningMessage!!.contains("< 30 mL/hour"))
        assertTrue(oliguric.loadingIvText.contains("4 g of 20%"))
        assertTrue(oliguric.loadingIvText.contains("5 minutes"))
        assertTrue(oliguric.loadingImText.contains("10 g of 50%"))
        assertTrue(oliguric.loadingImText.contains("5 g [10 mL] into each buttock"))
        assertTrue(oliguric.maintenanceText.contains("5 g of 50% MgSO4 IM every 4 hours"))
        assertTrue(oliguric.maintenanceText.contains("continue per local protocol"))
        assertTrue(oliguric.sourceCitation.contains("source year not verified"))
    }

    @Test
    fun `pritchard regimen passes with adequate urine output and preserves custom protocol note`() {
        val adequate = assertSuccess(
            ClinicalCalculators.calculatePritchardRegimen(
                urineOutputMlPerHour = 45.0,
                localProtocolNote = "Continue for 24h after delivery or last fit"
            )
        )
        assertFalse(adequate.hasOliguriaWarning)
        assertNull(adequate.warningMessage)
        assertTrue(adequate.maintenanceText.contains("Continue for 24h after delivery or last fit"))
    }

    @Test
    fun `pritchard regimen rejects negative urine output`() {
        assertValidationError(ClinicalCalculators.calculatePritchardRegimen(-1.0, null))
    }

    // --- 10. 2x2 Biostatistics ---

    @Test
    fun `biostats 2x2 computes diagnostic and therapeutic indices accurately`() {
        // Diagnostic test example: TP=80, FP=20, FN=10, TN=90
        val diag = assertSuccess(
            ClinicalCalculators.calculateTwoByTwoBiostats(tp = 80, fp = 20, fn = 10, tn = 90)
        )
        assertEquals(80.0 / 90.0, diag.sensitivity!!, 1e-6)
        assertEquals(90.0 / 110.0, diag.specificity!!, 1e-6)
        assertEquals(0.8, diag.ppv!!, 1e-6)
        assertEquals(0.9, diag.npv!!, 1e-6)
        val expectedLrPos = (80.0 / 90.0) / (1.0 - 90.0 / 110.0)
        val expectedLrNeg = (1.0 - 80.0 / 90.0) / (90.0 / 110.0)
        assertEquals(expectedLrPos, diag.lrPositive!!, 1e-6)
        assertEquals(expectedLrNeg, diag.lrNegative!!, 1e-6)
        assertEquals(9, diag.rows.size)
        assertTrue(diag.rows.all { !it.formula.isNullOrBlank() })

        // Therapeutic RCT example: Treated (TP=10 events, FP=90 non-events -> EER=0.10)
        // Control (FN=30 events, TN=70 non-events -> CER=0.30)
        // ARR = 0.20, RRR = 0.20/0.30 = 2/3, NNT = 5.0
        val trial = assertSuccess(
            ClinicalCalculators.calculateTwoByTwoBiostats(tp = 10, fp = 90, fn = 30, tn = 70)
        )
        assertEquals(0.10, trial.eer!!, 1e-6)
        assertEquals(0.30, trial.cer!!, 1e-6)
        assertEquals(0.20, trial.arr!!, 1e-6)
        assertEquals(2.0 / 3.0, trial.rrr!!, 1e-6)
        assertEquals(5.0, trial.nnt!!, 1e-6)
    }

    @Test
    fun `biostats 2x2 handles zero denominators without NaN or Infinity`() {
        val zeroDenom = assertSuccess(
            ClinicalCalculators.calculateTwoByTwoBiostats(tp = 0, fp = 0, fn = 10, tn = 0)
        )
        assertEquals(0.0, zeroDenom.sensitivity!!, 1e-9)
        assertNull(zeroDenom.specificity) // TN + FP = 0
        assertNull(zeroDenom.ppv) // TP + FP = 0
        assertEquals(0.0, zeroDenom.npv!!, 1e-9)
        assertNull(zeroDenom.lrPositive)
        assertNull(zeroDenom.lrNegative)
        assertNull(zeroDenom.eer)
        assertEquals(1.0, zeroDenom.cer!!, 1e-9)
        assertNull(zeroDenom.arr)
        assertNull(zeroDenom.rrr)
        assertNull(zeroDenom.nnt)
        assertTrue(zeroDenom.rows.none { it.value.contains("NaN") || it.value.contains("Infinity") })
    }

    @Test
    fun `biostats 2x2 rejects negative counts or all-zero table`() {
        assertValidationError(ClinicalCalculators.calculateTwoByTwoBiostats(-1, 5, 5, 5))
        assertValidationError(ClinicalCalculators.calculateTwoByTwoBiostats(0, 0, 0, 0))
    }
}
