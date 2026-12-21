package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.calc.AnionGapDeltaResult
import com.example.calc.Biostats2x2Result
import com.example.calc.CalculatorOutcome
import com.example.calc.ClinicalCalculators
import com.example.calc.CorrectedSodiumResult
import com.example.calc.GlucoseUnit
import com.example.calc.ParklandFormulaResult
import com.example.calc.PritchardRegimenResult
import com.example.calc.ScoredCriteriaResult
import com.example.calc.WintersFormulaResult
import com.example.data.model.LabUnitSystem
import com.example.ui.components.LabReferenceSheet
import com.example.ui.components.bringIntoViewOnFocus

private enum class ClinicalCalculatorKind(
    val id: String,
    val shortTitle: String,
    val fullTitle: String,
    val description: String
) {
    CORRECTED_NA(
        id = "corrected_na",
        shortTitle = "Corrected Na",
        fullTitle = "Corrected Sodium (Katz Formula)",
        description = "Corrects measured serum sodium for hyperglycaemia in mg/dL or mmol/L."
    ),
    ANION_GAP(
        id = "anion_gap",
        shortTitle = "Anion Gap & Delta",
        fullTitle = "Anion Gap & Delta Ratio",
        description = "Computes serum anion gap = Na - (Cl + HCO3) and delta ratio = (AG - 12) / (24 - HCO3)."
    ),
    WINTERS(
        id = "winters",
        shortTitle = "Winter's Formula",
        fullTitle = "Winter's Formula (Metabolic Acidosis)",
        description = "Estimates expected respiratory compensation: PaCO2 = 1.5 x HCO3 + 8 +/- 2 mmHg."
    ),
    WELLS_DVT(
        id = "wells_dvt",
        shortTitle = "Wells DVT",
        fullTitle = "Wells Score for DVT",
        description = "Pre-test probability scoring for deep vein thrombosis (2-tier & 3-tier)."
    ),
    CURB65(
        id = "curb65",
        shortTitle = "CURB-65",
        fullTitle = "CURB-65 Pneumonia Severity",
        description = "Community-acquired pneumonia severity and disposition stratification."
    ),
    CHA2DS2_VASC(
        id = "cha2ds2_vasc",
        shortTitle = "CHA2DS2-VASc",
        fullTitle = "CHA2DS2-VASc Stroke Risk",
        description = "Atrial fibrillation thromboembolic risk score with age-band mutual exclusivity."
    ),
    PARKLAND(
        id = "parkland",
        shortTitle = "Parkland",
        fullTitle = "Parkland Burn Resuscitation Formula",
        description = "24-hour crystalloid estimate (4 mL x kg x %TBSA), split across first 8h and next 16h."
    ),
    ALVARADO(
        id = "alvarado",
        shortTitle = "Alvarado",
        fullTitle = "Alvarado Score (MANTRELS)",
        description = "Clinical likelihood score for acute appendicitis."
    ),
    PRITCHARD(
        id = "pritchard",
        shortTitle = "Pritchard MgSO4",
        fullTitle = "Pritchard Magnesium Sulfate Regimen",
        description = "IV + IM loading and IM maintenance dosing with urine output safety check."
    ),
    BIOSTATS_2X2(
        id = "biostats_2x2",
        shortTitle = "2x2 Biostats",
        fullTitle = "2x2 Diagnostic & Therapeutic Biostatistics",
        description = "Sensitivity, Specificity, PPV, NPV, LR+, LR-, CER, EER, ARR, RRR, and NNT."
    )
}

@Composable
fun ClinicalCalculatorsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    labUnitSystem: LabUnitSystem = LabUnitSystem.CONVENTIONAL,
    onSelectLabUnitSystem: (LabUnitSystem) -> Unit = {}
) {
    var selectedKind by rememberSaveable { mutableStateOf(ClinicalCalculatorKind.CORRECTED_NA) }
    var showLabSheet by remember { mutableStateOf(false) }
    var localLabUnitSystem by remember(labUnitSystem) { mutableStateOf(labUnitSystem) }

    // 1. Corrected Na inputs
    var naInput by rememberSaveable { mutableStateOf("") }
    var glucoseInput by rememberSaveable { mutableStateOf("") }
    var glucoseUnit by rememberSaveable { mutableStateOf(GlucoseUnit.MG_DL) }

    // 2. Anion Gap & Delta inputs
    var agNaInput by rememberSaveable { mutableStateOf("") }
    var agClInput by rememberSaveable { mutableStateOf("") }
    var agHco3Input by rememberSaveable { mutableStateOf("") }

    // 3. Winter's Formula input
    var wintersHco3Input by rememberSaveable { mutableStateOf("") }

    // 4. Wells DVT inputs
    var wellsActiveCancer by rememberSaveable { mutableStateOf(false) }
    var wellsParalysis by rememberSaveable { mutableStateOf(false) }
    var wellsBedridden by rememberSaveable { mutableStateOf(false) }
    var wellsLocalizedTenderness by rememberSaveable { mutableStateOf(false) }
    var wellsEntireLegSwollen by rememberSaveable { mutableStateOf(false) }
    var wellsCalfSwelling by rememberSaveable { mutableStateOf(false) }
    var wellsPittingEdema by rememberSaveable { mutableStateOf(false) }
    var wellsCollateralVeins by rememberSaveable { mutableStateOf(false) }
    var wellsPriorDvt by rememberSaveable { mutableStateOf(false) }
    var wellsAltDiagnosis by rememberSaveable { mutableStateOf(false) }

    // 5. CURB-65 inputs
    var curbConfusion by rememberSaveable { mutableStateOf(false) }
    var curbUreaInput by rememberSaveable { mutableStateOf("") }
    var curbRrInput by rememberSaveable { mutableStateOf("") }
    var curbSbpInput by rememberSaveable { mutableStateOf("") }
    var curbDbpInput by rememberSaveable { mutableStateOf("") }
    var curbAgeInput by rememberSaveable { mutableStateOf("") }

    // 6. CHA2DS2-VASc inputs
    var chadsChf by rememberSaveable { mutableStateOf(false) }
    var chadsHtn by rememberSaveable { mutableStateOf(false) }
    var chadsAgeInput by rememberSaveable { mutableStateOf("") }
    var chadsDm by rememberSaveable { mutableStateOf(false) }
    var chadsStroke by rememberSaveable { mutableStateOf(false) }
    var chadsVascular by rememberSaveable { mutableStateOf(false) }
    var chadsFemale by rememberSaveable { mutableStateOf(false) }

    // 7. Parkland inputs
    var parklandWeightInput by rememberSaveable { mutableStateOf("") }
    var parklandTbsaInput by rememberSaveable { mutableStateOf("") }

    // 8. Alvarado inputs
    var alvMigration by rememberSaveable { mutableStateOf(false) }
    var alvAnorexia by rememberSaveable { mutableStateOf(false) }
    var alvNausea by rememberSaveable { mutableStateOf(false) }
    var alvRlqTenderness by rememberSaveable { mutableStateOf(false) }
    var alvRebound by rememberSaveable { mutableStateOf(false) }
    var alvTemp by rememberSaveable { mutableStateOf(false) }
    var alvLeukocytosis by rememberSaveable { mutableStateOf(false) }
    var alvLeftShift by rememberSaveable { mutableStateOf(false) }

    // 9. Pritchard inputs
    var pritchardUrineInput by rememberSaveable { mutableStateOf("") }
    var pritchardProtocolNote by rememberSaveable { mutableStateOf("") }

    // 10. 2x2 Biostats inputs
    var tpInput by rememberSaveable { mutableStateOf("") }
    var fpInput by rememberSaveable { mutableStateOf("") }
    var fnInput by rememberSaveable { mutableStateOf("") }
    var tnInput by rememberSaveable { mutableStateOf("") }

    var validationErrors by remember { mutableStateOf<List<String>>(emptyList()) }
    var activeResult by remember { mutableStateOf<Any?>(null) }

    fun resetCurrentCalculator() {
        validationErrors = emptyList()
        activeResult = null
        when (selectedKind) {
            ClinicalCalculatorKind.CORRECTED_NA -> {
                naInput = ""
                glucoseInput = ""
                glucoseUnit = GlucoseUnit.MG_DL
            }
            ClinicalCalculatorKind.ANION_GAP -> {
                agNaInput = ""
                agClInput = ""
                agHco3Input = ""
            }
            ClinicalCalculatorKind.WINTERS -> {
                wintersHco3Input = ""
            }
            ClinicalCalculatorKind.WELLS_DVT -> {
                wellsActiveCancer = false
                wellsParalysis = false
                wellsBedridden = false
                wellsLocalizedTenderness = false
                wellsEntireLegSwollen = false
                wellsCalfSwelling = false
                wellsPittingEdema = false
                wellsCollateralVeins = false
                wellsPriorDvt = false
                wellsAltDiagnosis = false
            }
            ClinicalCalculatorKind.CURB65 -> {
                curbConfusion = false
                curbUreaInput = ""
                curbRrInput = ""
                curbSbpInput = ""
                curbDbpInput = ""
                curbAgeInput = ""
            }
            ClinicalCalculatorKind.CHA2DS2_VASC -> {
                chadsChf = false
                chadsHtn = false
                chadsAgeInput = ""
                chadsDm = false
                chadsStroke = false
                chadsVascular = false
                chadsFemale = false
            }
            ClinicalCalculatorKind.PARKLAND -> {
                parklandWeightInput = ""
                parklandTbsaInput = ""
            }
            ClinicalCalculatorKind.ALVARADO -> {
                alvMigration = false
                alvAnorexia = false
                alvNausea = false
                alvRlqTenderness = false
                alvRebound = false
                alvTemp = false
                alvLeukocytosis = false
                alvLeftShift = false
            }
            ClinicalCalculatorKind.PRITCHARD -> {
                pritchardUrineInput = ""
                pritchardProtocolNote = ""
            }
            ClinicalCalculatorKind.BIOSTATS_2X2 -> {
                tpInput = ""
                fpInput = ""
                fnInput = ""
                tnInput = ""
            }
        }
    }

    fun computeCurrentCalculator() {
        validationErrors = emptyList()
        activeResult = null

        fun <T> applyOutcome(outcome: CalculatorOutcome<T>) {
            when (outcome) {
                is CalculatorOutcome.Success -> activeResult = outcome.value as Any
                is CalculatorOutcome.ValidationError -> validationErrors = outcome.errors
            }
        }

        when (selectedKind) {
            ClinicalCalculatorKind.CORRECTED_NA -> {
                val errs = mutableListOf<String>()
                val na = ClinicalCalculators.parseRequiredDouble(naInput, "Measured sodium")
                val glu = ClinicalCalculators.parseRequiredDouble(glucoseInput, "Glucose")
                if (na is CalculatorOutcome.ValidationError) errs += na.errors
                if (glu is CalculatorOutcome.ValidationError) errs += glu.errors
                if (errs.isNotEmpty()) {
                    validationErrors = errs
                } else {
                    applyOutcome(
                        ClinicalCalculators.calculateCorrectedSodium(
                            measuredNaMeqL = (na as CalculatorOutcome.Success).value,
                            glucoseValue = (glu as CalculatorOutcome.Success).value,
                            glucoseUnit = glucoseUnit
                        )
                    )
                }
            }
            ClinicalCalculatorKind.ANION_GAP -> {
                val errs = mutableListOf<String>()
                val na = ClinicalCalculators.parseRequiredDouble(agNaInput, "Sodium (Na)")
                val cl = ClinicalCalculators.parseRequiredDouble(agClInput, "Chloride (Cl)")
                val hco3 = ClinicalCalculators.parseRequiredDouble(agHco3Input, "Bicarbonate (HCO3)")
                if (na is CalculatorOutcome.ValidationError) errs += na.errors
                if (cl is CalculatorOutcome.ValidationError) errs += cl.errors
                if (hco3 is CalculatorOutcome.ValidationError) errs += hco3.errors
                if (errs.isNotEmpty()) {
                    validationErrors = errs
                } else {
                    applyOutcome(
                        ClinicalCalculators.calculateAnionGapAndDelta(
                            sodiumMeqL = (na as CalculatorOutcome.Success).value,
                            chlorideMeqL = (cl as CalculatorOutcome.Success).value,
                            bicarbonateMeqL = (hco3 as CalculatorOutcome.Success).value
                        )
                    )
                }
            }
            ClinicalCalculatorKind.WINTERS -> {
                when (val hco3 = ClinicalCalculators.parseRequiredDouble(wintersHco3Input, "Bicarbonate (HCO3)")) {
                    is CalculatorOutcome.ValidationError -> validationErrors = hco3.errors
                    is CalculatorOutcome.Success -> applyOutcome(
                        ClinicalCalculators.calculateWintersFormula(hco3.value)
                    )
                }
            }
            ClinicalCalculatorKind.WELLS_DVT -> {
                applyOutcome(
                    ClinicalCalculators.calculateWellsDvtScore(
                        activeCancer = wellsActiveCancer,
                        paralysisParesisOrImmobilization = wellsParalysis,
                        recentlyBedriddenOrMajorSurgery = wellsBedridden,
                        localizedDeepVeinTenderness = wellsLocalizedTenderness,
                        entireLegSwollen = wellsEntireLegSwollen,
                        calfSwellingAtLeast3Cm = wellsCalfSwelling,
                        pittingEdemaConfinedToSymptomaticLeg = wellsPittingEdema,
                        collateralSuperficialVeins = wellsCollateralVeins,
                        previouslyDocumentedDvt = wellsPriorDvt,
                        alternativeDiagnosisAtLeastAsLikely = wellsAltDiagnosis
                    )
                )
            }
            ClinicalCalculatorKind.CURB65 -> {
                val errs = mutableListOf<String>()
                val urea = ClinicalCalculators.parseRequiredDouble(curbUreaInput, "Urea (mmol/L)")
                val rr = ClinicalCalculators.parseRequiredInt(curbRrInput, "Respiratory rate")
                val sbp = ClinicalCalculators.parseRequiredInt(curbSbpInput, "Systolic BP")
                val dbp = ClinicalCalculators.parseRequiredInt(curbDbpInput, "Diastolic BP")
                val age = ClinicalCalculators.parseRequiredInt(curbAgeInput, "Age (years)")
                if (urea is CalculatorOutcome.ValidationError) errs += urea.errors
                if (rr is CalculatorOutcome.ValidationError) errs += rr.errors
                if (sbp is CalculatorOutcome.ValidationError) errs += sbp.errors
                if (dbp is CalculatorOutcome.ValidationError) errs += dbp.errors
                if (age is CalculatorOutcome.ValidationError) errs += age.errors
                if (errs.isNotEmpty()) {
                    validationErrors = errs
                } else {
                    applyOutcome(
                        ClinicalCalculators.calculateCurb65Score(
                            confusion = curbConfusion,
                            ureaMmolL = (urea as CalculatorOutcome.Success).value,
                            respiratoryRatePerMin = (rr as CalculatorOutcome.Success).value,
                            systolicBpMmHg = (sbp as CalculatorOutcome.Success).value,
                            diastolicBpMmHg = (dbp as CalculatorOutcome.Success).value,
                            ageYears = (age as CalculatorOutcome.Success).value
                        )
                    )
                }
            }
            ClinicalCalculatorKind.CHA2DS2_VASC -> {
                when (val age = ClinicalCalculators.parseRequiredInt(chadsAgeInput, "Age (years)")) {
                    is CalculatorOutcome.ValidationError -> validationErrors = age.errors
                    is CalculatorOutcome.Success -> applyOutcome(
                        ClinicalCalculators.calculateCha2ds2VascScore(
                            chfOrLvDysfunction = chadsChf,
                            hypertension = chadsHtn,
                            ageYears = age.value,
                            diabetesMellitus = chadsDm,
                            strokeTiaOrThromboembolism = chadsStroke,
                            vascularDisease = chadsVascular,
                            femaleSex = chadsFemale
                        )
                    )
                }
            }
            ClinicalCalculatorKind.PARKLAND -> {
                val errs = mutableListOf<String>()
                val weight = ClinicalCalculators.parseRequiredDouble(parklandWeightInput, "Weight (kg)")
                val tbsa = ClinicalCalculators.parseRequiredDouble(parklandTbsaInput, "%TBSA")
                if (weight is CalculatorOutcome.ValidationError) errs += weight.errors
                if (tbsa is CalculatorOutcome.ValidationError) errs += tbsa.errors
                if (errs.isNotEmpty()) {
                    validationErrors = errs
                } else {
                    applyOutcome(
                        ClinicalCalculators.calculateParklandFormula(
                            weightKg = (weight as CalculatorOutcome.Success).value,
                            tbsaPercent = (tbsa as CalculatorOutcome.Success).value
                        )
                    )
                }
            }
            ClinicalCalculatorKind.ALVARADO -> {
                applyOutcome(
                    ClinicalCalculators.calculateAlvaradoScore(
                        migrationToRlq = alvMigration,
                        anorexia = alvAnorexia,
                        nauseaOrVomiting = alvNausea,
                        rlqTenderness = alvRlqTenderness,
                        reboundPain = alvRebound,
                        elevatedTemperature = alvTemp,
                        leukocytosis = alvLeukocytosis,
                        leftShiftNeutrophils = alvLeftShift
                    )
                )
            }
            ClinicalCalculatorKind.PRITCHARD -> {
                when (val urine = ClinicalCalculators.parseRequiredDouble(pritchardUrineInput, "Urine output (mL/hour)")) {
                    is CalculatorOutcome.ValidationError -> validationErrors = urine.errors
                    is CalculatorOutcome.Success -> applyOutcome(
                        ClinicalCalculators.calculatePritchardRegimen(
                            urineOutputMlPerHour = urine.value,
                            localProtocolNote = pritchardProtocolNote
                        )
                    )
                }
            }
            ClinicalCalculatorKind.BIOSTATS_2X2 -> {
                val errs = mutableListOf<String>()
                val tp = ClinicalCalculators.parseRequiredInt(tpInput, "TP (a)")
                val fp = ClinicalCalculators.parseRequiredInt(fpInput, "FP (b)")
                val fn = ClinicalCalculators.parseRequiredInt(fnInput, "FN (c)")
                val tn = ClinicalCalculators.parseRequiredInt(tnInput, "TN (d)")
                if (tp is CalculatorOutcome.ValidationError) errs += tp.errors
                if (fp is CalculatorOutcome.ValidationError) errs += fp.errors
                if (fn is CalculatorOutcome.ValidationError) errs += fn.errors
                if (tn is CalculatorOutcome.ValidationError) errs += tn.errors
                if (errs.isNotEmpty()) {
                    validationErrors = errs
                } else {
                    applyOutcome(
                        ClinicalCalculators.calculateTwoByTwoBiostats(
                            tp = (tp as CalculatorOutcome.Success).value,
                            fp = (fp as CalculatorOutcome.Success).value,
                            fn = (fn as CalculatorOutcome.Success).value,
                            tn = (tn as CalculatorOutcome.Success).value
                        )
                    )
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
        ) {
            // Top bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("calc_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(id = R.string.cd_back)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.Calculate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(id = R.string.calculators_title),
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(id = R.string.calculators_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { showLabSheet = true },
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("calc_lab_reference_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Science,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Lab reference",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Horizontal selector for all 10 calculators
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("calc_selector_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClinicalCalculatorKind.entries.forEach { kind ->
                    FilterChip(
                        selected = selectedKind == kind,
                        onClick = {
                            if (selectedKind != kind) {
                                selectedKind = kind
                                validationErrors = emptyList()
                                activeResult = null
                            }
                        },
                        label = {
                            Text(
                                text = kind.shortTitle,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("calc_chip_${kind.id}")
                    )
                }
            }

            HorizontalDivider()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Input form card
                ElevatedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calc_input_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = selectedKind.fullTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = selectedKind.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        when (selectedKind) {
                            ClinicalCalculatorKind.CORRECTED_NA -> {
                                CalcNumberField(
                                    value = naInput,
                                    onValueChange = { naInput = it },
                                    label = "Measured Sodium (mEq/L)",
                                    placeholder = "e.g., 130",
                                    isDecimal = true,
                                    testTag = "calc_input_na"
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Glucose unit:",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    GlucoseUnit.entries.forEach { unit ->
                                        FilterChip(
                                            selected = glucoseUnit == unit,
                                            onClick = { glucoseUnit = unit },
                                            label = { Text(unit.label) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("calc_glucose_unit_${unit.name.lowercase()}")
                                        )
                                    }
                                }
                                CalcNumberField(
                                    value = glucoseInput,
                                    onValueChange = { glucoseInput = it },
                                    label = "Serum Glucose (${glucoseUnit.label})",
                                    placeholder = if (glucoseUnit == GlucoseUnit.MG_DL) "e.g., 400" else "e.g., 22.2",
                                    isDecimal = true,
                                    testTag = "calc_input_glucose"
                                )
                            }

                            ClinicalCalculatorKind.ANION_GAP -> {
                                CalcNumberField(
                                    value = agNaInput,
                                    onValueChange = { agNaInput = it },
                                    label = "Sodium Na (mEq/L)",
                                    placeholder = "e.g., 140",
                                    isDecimal = true,
                                    testTag = "calc_input_ag_na"
                                )
                                CalcNumberField(
                                    value = agClInput,
                                    onValueChange = { agClInput = it },
                                    label = "Chloride Cl (mEq/L)",
                                    placeholder = "e.g., 100",
                                    isDecimal = true,
                                    testTag = "calc_input_ag_cl"
                                )
                                CalcNumberField(
                                    value = agHco3Input,
                                    onValueChange = { agHco3Input = it },
                                    label = "Bicarbonate HCO3 (mEq/L)",
                                    placeholder = "e.g., 14",
                                    isDecimal = true,
                                    testTag = "calc_input_ag_hco3"
                                )
                            }

                            ClinicalCalculatorKind.WINTERS -> {
                                CalcNumberField(
                                    value = wintersHco3Input,
                                    onValueChange = { wintersHco3Input = it },
                                    label = "Serum Bicarbonate HCO3 (mEq/L)",
                                    placeholder = "e.g., 12",
                                    isDecimal = true,
                                    testTag = "calc_input_winters_hco3"
                                )
                            }

                            ClinicalCalculatorKind.WELLS_DVT -> {
                                CalcCheckboxRow("Active cancer (treatment within 6 months or palliative)", "+1", wellsActiveCancer) { wellsActiveCancer = it }
                                CalcCheckboxRow("Paralysis, paresis, or recent lower-limb immobilization", "+1", wellsParalysis) { wellsParalysis = it }
                                CalcCheckboxRow("Recently bedridden > 3 days or major surgery within 12 weeks", "+1", wellsBedridden) { wellsBedridden = it }
                                CalcCheckboxRow("Localized tenderness along deep venous system", "+1", wellsLocalizedTenderness) { wellsLocalizedTenderness = it }
                                CalcCheckboxRow("Entire leg swollen", "+1", wellsEntireLegSwollen) { wellsEntireLegSwollen = it }
                                CalcCheckboxRow("Calf swelling >= 3 cm vs asymptomatic leg (10 cm below tibial tuberosity)", "+1", wellsCalfSwelling) { wellsCalfSwelling = it }
                                CalcCheckboxRow("Pitting oedema confined to symptomatic leg", "+1", wellsPittingEdema) { wellsPittingEdema = it }
                                CalcCheckboxRow("Collateral superficial veins (non-varicose)", "+1", wellsCollateralVeins) { wellsCollateralVeins = it }
                                CalcCheckboxRow("Previously documented DVT", "+1", wellsPriorDvt) { wellsPriorDvt = it }
                                CalcCheckboxRow("Alternative diagnosis at least as likely as DVT", "-2", wellsAltDiagnosis) { wellsAltDiagnosis = it }
                            }

                            ClinicalCalculatorKind.CURB65 -> {
                                CalcCheckboxRow("C - Confusion (new onset / AMT <= 8)", "+1", curbConfusion) { curbConfusion = it }
                                CalcNumberField(
                                    value = curbUreaInput,
                                    onValueChange = { curbUreaInput = it },
                                    label = "U - Serum Urea (mmol/L) [cutoff > 7]",
                                    placeholder = "e.g., 8.5",
                                    isDecimal = true,
                                    testTag = "calc_input_curb_urea"
                                )
                                CalcNumberField(
                                    value = curbRrInput,
                                    onValueChange = { curbRrInput = it },
                                    label = "R - Respiratory Rate (breaths/min) [cutoff >= 30]",
                                    placeholder = "e.g., 32",
                                    isDecimal = false,
                                    testTag = "calc_input_curb_rr"
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CalcNumberField(
                                        value = curbSbpInput,
                                        onValueChange = { curbSbpInput = it },
                                        label = "SBP (mmHg)",
                                        placeholder = "e.g., 88",
                                        isDecimal = false,
                                        testTag = "calc_input_curb_sbp",
                                        modifier = Modifier.weight(1f)
                                    )
                                    CalcNumberField(
                                        value = curbDbpInput,
                                        onValueChange = { curbDbpInput = it },
                                        label = "DBP (mmHg)",
                                        placeholder = "e.g., 58",
                                        isDecimal = false,
                                        testTag = "calc_input_curb_dbp",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                CalcNumberField(
                                    value = curbAgeInput,
                                    onValueChange = { curbAgeInput = it },
                                    label = "65 - Age (years) [cutoff >= 65]",
                                    placeholder = "e.g., 72",
                                    isDecimal = false,
                                    testTag = "calc_input_curb_age"
                                )
                            }

                            ClinicalCalculatorKind.CHA2DS2_VASC -> {
                                CalcNumberField(
                                    value = chadsAgeInput,
                                    onValueChange = { chadsAgeInput = it },
                                    label = "Age (years) [>=75: +2, 65-74: +1]",
                                    placeholder = "e.g., 76",
                                    isDecimal = false,
                                    testTag = "calc_input_chads_age"
                                )
                                CalcCheckboxRow("C - Congestive heart failure / LV dysfunction", "+1", chadsChf) { chadsChf = it }
                                CalcCheckboxRow("H - Hypertension", "+1", chadsHtn) { chadsHtn = it }
                                CalcCheckboxRow("D - Diabetes mellitus", "+1", chadsDm) { chadsDm = it }
                                CalcCheckboxRow("S2 - Prior stroke, TIA, or thromboembolism", "+2", chadsStroke) { chadsStroke = it }
                                CalcCheckboxRow("V - Vascular disease (MI, PAD, or aortic plaque)", "+1", chadsVascular) { chadsVascular = it }
                                CalcCheckboxRow("Sc - Sex category: Female", "+1", chadsFemale) { chadsFemale = it }
                            }

                            ClinicalCalculatorKind.PARKLAND -> {
                                CalcNumberField(
                                    value = parklandWeightInput,
                                    onValueChange = { parklandWeightInput = it },
                                    label = "Body Weight (kg)",
                                    placeholder = "e.g., 70",
                                    isDecimal = true,
                                    testTag = "calc_input_parkland_weight"
                                )
                                CalcNumberField(
                                    value = parklandTbsaInput,
                                    onValueChange = { parklandTbsaInput = it },
                                    label = "%TBSA Burned (1 - 100)",
                                    placeholder = "e.g., 40",
                                    isDecimal = true,
                                    testTag = "calc_input_parkland_tbsa"
                                )
                            }

                            ClinicalCalculatorKind.ALVARADO -> {
                                CalcCheckboxRow("M - Migration of pain to RLQ", "+1", alvMigration) { alvMigration = it }
                                CalcCheckboxRow("A - Anorexia", "+1", alvAnorexia) { alvAnorexia = it }
                                CalcCheckboxRow("N - Nausea / vomiting", "+1", alvNausea) { alvNausea = it }
                                CalcCheckboxRow("T - Tenderness in right lower quadrant (RLQ)", "+2", alvRlqTenderness) { alvRlqTenderness = it }
                                CalcCheckboxRow("R - Rebound tenderness", "+1", alvRebound) { alvRebound = it }
                                CalcCheckboxRow("E - Elevated temperature (>= 37.3 C)", "+1", alvTemp) { alvTemp = it }
                                CalcCheckboxRow("L - Leukocytosis (WBC > 10,000/mm3)", "+2", alvLeukocytosis) { alvLeukocytosis = it }
                                CalcCheckboxRow("S - Left shift (neutrophils > 75%)", "+1", alvLeftShift) { alvLeftShift = it }
                            }

                            ClinicalCalculatorKind.PRITCHARD -> {
                                CalcNumberField(
                                    value = pritchardUrineInput,
                                    onValueChange = { pritchardUrineInput = it },
                                    label = "Current Urine Output (mL/hour)",
                                    placeholder = "e.g., 45 (warning triggered if < 30)",
                                    isDecimal = true,
                                    testTag = "calc_input_pritchard_urine"
                                )
                                OutlinedTextField(
                                    value = pritchardProtocolNote,
                                    onValueChange = { pritchardProtocolNote = it },
                                    label = { Text("Local Protocol Duration Note (optional)") },
                                    placeholder = { Text("Leave blank for \"continue per local protocol\"") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .bringIntoViewOnFocus()
                                        .testTag("calc_input_pritchard_protocol")
                                )
                            }

                            ClinicalCalculatorKind.BIOSTATS_2X2 -> {
                                Text(
                                    text = "Diagnostic: Row 1 = Test+ (TP, FP), Row 2 = Test- (FN, TN)\n" +
                                        "Therapeutic: Row 1 = Intervention/Exposed (TP events, FP non-events), Row 2 = Control (FN events, TN non-events)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CalcNumberField(
                                        value = tpInput,
                                        onValueChange = { tpInput = it },
                                        label = "TP (a)",
                                        placeholder = "e.g., 80",
                                        isDecimal = false,
                                        testTag = "calc_input_tp",
                                        modifier = Modifier.weight(1f)
                                    )
                                    CalcNumberField(
                                        value = fpInput,
                                        onValueChange = { fpInput = it },
                                        label = "FP (b)",
                                        placeholder = "e.g., 20",
                                        isDecimal = false,
                                        testTag = "calc_input_fp",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CalcNumberField(
                                        value = fnInput,
                                        onValueChange = { fnInput = it },
                                        label = "FN (c)",
                                        placeholder = "e.g., 10",
                                        isDecimal = false,
                                        testTag = "calc_input_fn",
                                        modifier = Modifier.weight(1f)
                                    )
                                    CalcNumberField(
                                        value = tnInput,
                                        onValueChange = { tnInput = it },
                                        label = "TN (d)",
                                        placeholder = "e.g., 90",
                                        isDecimal = false,
                                        testTag = "calc_input_tn",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = { computeCurrentCalculator() },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("calc_compute_button")
                            ) {
                                Text(stringResource(id = R.string.calculators_compute))
                            }
                            OutlinedButton(
                                onClick = { resetCurrentCalculator() },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("calc_reset_button")
                            ) {
                                Text(stringResource(id = R.string.calculators_reset))
                            }
                        }
                    }
                }

                // Validation error banner
                if (validationErrors.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calc_error_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = "Check inputs",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            validationErrors.forEach { err ->
                                Text(
                                    text = "• $err",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                // Result card
                activeResult?.let { result ->
                    CalculatorResultCard(
                        result = result,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calc_result_card")
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showLabSheet) {
        LabReferenceSheet(
            unitSystem = localLabUnitSystem,
            onSelectUnitSystem = { next ->
                localLabUnitSystem = next
                onSelectLabUnitSystem(next)
            },
            onDismiss = { showLabSheet = false }
        )
    }
}

@Composable
private fun CalcNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    isDecimal: Boolean,
    testTag: String,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isDecimal) KeyboardType.Decimal else KeyboardType.Number
        ),
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewOnFocus()
            .testTag(testTag)
    )
}

@Composable
private fun CalcCheckboxRow(
    label: String,
    pointsLabel: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (checked) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            )
            .minimumInteractiveComponentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Text(
                    text = pointsLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun CalculatorResultCard(
    result: Any,
    modifier: Modifier = Modifier
) {
    OutlinedCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (result) {
                is CorrectedSodiumResult -> {
                    ResultHighlightBox(
                        headline = "Corrected Na: ${ClinicalCalculators.formatDecimal(result.correctedNaMeqL, 1)} mEq/L",
                        subline = "Measured Na ${ClinicalCalculators.formatDecimal(result.measuredNaMeqL, 1)} mEq/L · " +
                            "Glucose ${ClinicalCalculators.formatDecimal(result.glucoseMgDl, 1)} mg/dL " +
                            "(${ClinicalCalculators.formatDecimal(result.glucoseMmolL, 2)} mmol/L)"
                    )
                    FormulaBlock(listOf(result.formula))
                    NotesBlock(result.notes)
                    SourceCitationFooter(result.sourceCitation)
                }

                is AnionGapDeltaResult -> {
                    val deltaText = result.deltaRatio?.let { ClinicalCalculators.formatDecimal(it, 2) } ?: "N/A"
                    ResultHighlightBox(
                        headline = "Anion Gap: ${ClinicalCalculators.formatDecimal(result.anionGapMeqL, 1)} mEq/L · Delta Ratio: $deltaText",
                        subline = result.anionGapInterpretation
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = result.deltaRatioInterpretation,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    FormulaBlock(result.formulas)
                    NotesBlock(result.notes)
                    SourceCitationFooter(result.sourceCitation)
                }

                is WintersFormulaResult -> {
                    ResultHighlightBox(
                        headline = "Expected PaCO2: ${ClinicalCalculators.formatDecimal(result.expectedPaCo2MmHg, 1)} mmHg",
                        subline = "Compensation window: ${ClinicalCalculators.formatDecimal(result.lowPaCo2MmHg, 1)} – " +
                            "${ClinicalCalculators.formatDecimal(result.highPaCo2MmHg, 1)} mmHg " +
                            "(HCO3 = ${ClinicalCalculators.formatDecimal(result.bicarbonateMeqL, 1)} mEq/L)"
                    )
                    FormulaBlock(listOf(result.formula))
                    NotesBlock(result.interpretationGuide)
                    SourceCitationFooter(result.sourceCitation)
                }

                is ScoredCriteriaResult -> {
                    ResultHighlightBox(
                        headline = "${result.calculatorName}: ${result.totalScore} / ${result.maxScore}",
                        subline = result.riskBand
                    )
                    Text(
                        text = "Criteria Breakdown",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        result.criteria.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(
                                    alpha = if (item.selected) 0.65f else 0.25f
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (item.selected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (item.pointsAwarded > 0) "+${item.pointsAwarded}" else "${item.pointsAwarded}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (item.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    NotesBlock(result.notes)
                    SourceCitationFooter(result.sourceCitation)
                }

                is ParklandFormulaResult -> {
                    ResultHighlightBox(
                        headline = "Total 24h Fluid: ${ClinicalCalculators.formatDecimal(result.total24HrMl, 0)} mL",
                        subline = "Weight ${ClinicalCalculators.formatDecimal(result.weightKg, 1)} kg · %TBSA ${ClinicalCalculators.formatDecimal(result.tbsaPercent, 1)}%"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("First 8 hours (from burn)", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${ClinicalCalculators.formatDecimal(result.first8HrMl, 0)} mL",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "${ClinicalCalculators.formatDecimal(result.first8HrRateMlPerHr, 1)} mL/hr",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Next 16 hours", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${ClinicalCalculators.formatDecimal(result.next16HrMl, 0)} mL",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "${ClinicalCalculators.formatDecimal(result.next16HrRateMlPerHr, 1)} mL/hr",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                    FormulaBlock(listOf(result.formula))
                    NotesBlock(result.notes)
                    SourceCitationFooter(result.sourceCitation)
                }

                is PritchardRegimenResult -> {
                    if (result.hasOliguriaWarning && result.warningMessage != null) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("calc_pritchard_oliguria_warning")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = result.warningMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                    ResultHighlightBox(
                        headline = "Pritchard Magnesium Sulfate Regimen",
                        subline = "Urine output entered: ${ClinicalCalculators.formatDecimal(result.urineOutputMlPerHr, 1)} mL/hour"
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("IV Loading: ${result.loadingIvText}", style = MaterialTheme.typography.bodyMedium)
                            Text("IM Loading: ${result.loadingImText}", style = MaterialTheme.typography.bodyMedium)
                            Text("Maintenance: ${result.maintenanceText}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    NotesBlock(result.monitoringChecklist)
                    SourceCitationFooter(result.sourceCitation)
                }

                is Biostats2x2Result -> {
                    val eerDisplay = result.eer?.let { "${ClinicalCalculators.formatDecimal(it * 100.0, 2)}%" } ?: "Undefined"
                    val cerDisplay = result.cer?.let { "${ClinicalCalculators.formatDecimal(it * 100.0, 2)}%" } ?: "Undefined"
                    ResultHighlightBox(
                        headline = "2x2 Table: TP=${result.tp}, FP=${result.fp}, FN=${result.fn}, TN=${result.tn}",
                        subline = "EER = $eerDisplay · CER = $cerDisplay"
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        result.rows.forEach { row ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = row.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        row.confidenceTag?.let { tag ->
                                            Text(
                                                text = tag.badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Text(
                                        text = row.value,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    row.formula?.let { f ->
                                        Text(
                                            text = "Formula: $f",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    row.note?.let { n ->
                                        Text(
                                            text = n,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    NotesBlock(result.notes)
                    SourceCitationFooter(result.sourceCitation)
                }
            }
        }
    }
}

@Composable
private fun ResultHighlightBox(
    headline: String,
    subline: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                text = subline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
            )
        }
    }
}

@Composable
private fun FormulaBlock(formulas: List<String>) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Formula",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            formulas.forEach { formula ->
                Text(
                    text = formula,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun NotesBlock(notes: List<String>) {
    if (notes.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Clinical Notes & Confidence Tags",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        notes.forEach { note ->
            Text(
                text = "• $note",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SourceCitationFooter(sourceCitation: String) {
    HorizontalDivider()
    Text(
        text = "Source: $sourceCitation",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
