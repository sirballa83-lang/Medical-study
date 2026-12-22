package com.example.data.ai

import com.example.data.model.ClinicalCertainty
import com.example.data.model.QuestionIntent
import com.example.data.model.SocraticDrillCase
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class ClinicalValidationStatus(val label: String) {
    CLINICAL_RULE_CHECK_PASSED("Clinical consistency check passed"),
    CLINICAL_RULE_CHECK_FAILED("Clinical rule check failed"),
    EVIDENCE_SUPPORTED("Evidence supported (automated check)"),
    PARTIALLY_SUPPORTED("Partially supported"),
    CONFLICTING_EVIDENCE("Conflicting evidence"),
    INSUFFICIENT_EVIDENCE("Insufficient evidence"),
    NOT_EXTERNALLY_VERIFIED("Not externally verified"),
    CLINICIAN_REVIEW_REQUIRED("Clinician review required");

    companion object {
        fun fromWire(raw: String): ClinicalValidationStatus {
            val norm = raw.trim().uppercase(Locale.US)
            return entries.firstOrNull { it.name == norm } ?: NOT_EXTERNALLY_VERIFIED
        }
    }
}

enum class ValidationSeverity {
    INFO,
    WARNING,
    CRITICAL;

    companion object {
        fun fromWire(raw: String): ValidationSeverity {
            val norm = raw.trim().uppercase(Locale.US)
            return entries.firstOrNull { it.name == norm } ?: WARNING
        }
    }
}

enum class ValidationCategory {
    ANSWER_KEY,
    EXPLANATION,
    DISTRACTOR,
    INTENT,
    MEDICATION,
    SEVERITY,
    MISSING_VARIABLES,
    DIAGNOSIS_PROPORTIONALITY,
    TB_CONFIRMATION,
    COMPLEXITY,
    ANSWER_LEAKAGE,
    PLAUSIBILITY,
    TIMELINE,
    EVIDENCE;

    companion object {
        fun fromWire(raw: String): ValidationCategory {
            val norm = raw.trim().uppercase(Locale.US)
            return entries.firstOrNull { it.name == norm } ?: EVIDENCE
        }
    }
}

enum class SeverityClassificationLevel(val label: String) {
    CONFIRMED_SEVERITY("Confirmed severity"),
    SUSPECTED_SEVERITY("Suspected severity"),
    INSUFFICIENT_INFO_TO_CLASSIFY("Insufficient information to classify");

    companion object {
        fun fromWire(raw: String): SeverityClassificationLevel {
            val norm = raw.trim().uppercase(Locale.US)
            return entries.firstOrNull { it.name == norm } ?: INSUFFICIENT_INFO_TO_CLASSIFY
        }
    }
}

enum class DiagnosticCertaintyLevel(val label: String) {
    SUSPECTED("Suspected"),
    PROBABLE("Probable"),
    CLINICALLY_ESTABLISHED("Clinically established"),
    LAB_CONFIRMED("Lab confirmed"),
    IMAGING_SUPPORTED("Imaging supported"),
    NOT_YET_ESTABLISHED("Not yet established");

    companion object {
        fun fromWire(raw: String): DiagnosticCertaintyLevel {
            val norm = raw.trim().uppercase(Locale.US)
            return entries.firstOrNull { it.name == norm } ?: NOT_YET_ESTABLISHED
        }
    }
}

enum class OptionActionCategory(val label: String) {
    ISOLATION("Isolation / infection control"),
    DIAGNOSTIC_TESTING("Diagnostic testing"),
    EMPIRICAL_TREATMENT("Empirical treatment"),
    DEFINITIVE_TREATMENT("Definitive treatment"),
    REFERRAL_OR_ESCALATION("Referral / escalation"),
    OTHER("Other")
}

data class ClinicalValidationFinding(
    val category: ValidationCategory,
    val severity: ValidationSeverity,
    val code: String,
    val summaryLabel: String,
    val detail: String,
    val requiresClinicianReview: Boolean = severity == ValidationSeverity.CRITICAL
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("category", category.name)
        put("severity", severity.name)
        put("code", code)
        put("summaryLabel", summaryLabel)
        put("detail", detail)
        put("requiresClinicianReview", requiresClinicianReview)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): ClinicalValidationFinding = ClinicalValidationFinding(
            category = ValidationCategory.fromWire(obj.optString("category")),
            severity = ValidationSeverity.fromWire(obj.optString("severity")),
            code = obj.optString("code"),
            summaryLabel = obj.optString("summaryLabel"),
            detail = obj.optString("detail"),
            requiresClinicianReview = obj.optBoolean("requiresClinicianReview", false)
        )
    }
}

data class MedicationValidationFinding(
    val drugOrPhrase: String,
    val issueCode: String,
    val detail: String,
    val severity: ValidationSeverity
)

data class MissingVariablesAssessment(
    val missingVariables: List<String>,
    val severityLevel: SeverityClassificationLevel,
    val blockedFormalScores: List<String> = emptyList()
)

data class DiagnosticProportionalityAssessment(
    val certaintyLevel: DiagnosticCertaintyLevel,
    val overclaimDetected: Boolean,
    val isTbAfbSmearOnlyCaveat: Boolean,
    val detail: String
)

data class OptionAuditVerdictInput(
    val letter: String,
    val verdict: String,
    val reason: String = ""
)

data class ClinicalCorrectnessReport(
    val status: ClinicalValidationStatus,
    val summaryChips: List<String>,
    val findings: List<ClinicalValidationFinding>,
    val medicationFindings: List<MedicationValidationFinding> = emptyList(),
    val missingVariables: MissingVariablesAssessment? = null,
    val diagnosticProportionality: DiagnosticProportionalityAssessment? = null,
    val answerKeyMismatchDetected: Boolean = false,
    val clinicianReviewRequired: Boolean = true,
    val pathway: String = ""
) {
    val hasCriticalFindings: Boolean
        get() = findings.any { it.severity == ValidationSeverity.CRITICAL }

    val disclaimerNote: String
        get() = "Automated checks catch consistency and common safety gaps only; they do not guarantee clinical correctness or patient-care safety."

    fun toWarningStrings(): List<String> = findings
        .filter { it.severity != ValidationSeverity.INFO }
        .map { "${it.summaryLabel}: ${it.detail}" }
        .distinct()

    fun toAuditEntries(): List<String> = buildList {
        add("validation_status:${status.label}")
        summaryChips.take(4).forEach { chip -> add("validation_chip:$chip") }
        findings.filter { it.severity != ValidationSeverity.INFO }.take(8).forEach { f ->
            add("validation_finding:[${f.severity.name}] ${f.summaryLabel} — ${f.detail}")
        }
    }.distinct()

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("status", status.name)
        put("summaryChips", JSONArray().apply { summaryChips.forEach { put(it) } })
        put("findings", JSONArray().apply { findings.forEach { put(it.toJsonObject()) } })
        put("answerKeyMismatchDetected", answerKeyMismatchDetected)
        put("clinicianReviewRequired", clinicianReviewRequired)
        put("pathway", pathway)
        missingVariables?.let { mv ->
            put("severityLevel", mv.severityLevel.name)
            put("missingVars", JSONArray().apply { mv.missingVariables.forEach { put(it) } })
        }
        diagnosticProportionality?.let { dp ->
            put("certaintyLevel", dp.certaintyLevel.name)
            put("overclaimDetected", dp.overclaimDetected)
            put("isTbAfbSmearOnlyCaveat", dp.isTbAfbSmearOnlyCaveat)
        }
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): ClinicalCorrectnessReport {
            val chipsArr = obj.optJSONArray("summaryChips")
            val chips = buildList {
                if (chipsArr != null) {
                    for (i in 0 until chipsArr.length()) {
                        val s = chipsArr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            val findingsArr = obj.optJSONArray("findings")
            val findings = buildList {
                if (findingsArr != null) {
                    for (i in 0 until findingsArr.length()) {
                        findingsArr.optJSONObject(i)?.let { add(ClinicalValidationFinding.fromJsonObject(it)) }
                    }
                }
            }
            val missingArr = obj.optJSONArray("missingVars")
            val missingList = buildList {
                if (missingArr != null) {
                    for (i in 0 until missingArr.length()) {
                        val s = missingArr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            val missingAssessment = if (obj.has("severityLevel") || missingList.isNotEmpty()) {
                MissingVariablesAssessment(
                    missingVariables = missingList,
                    severityLevel = SeverityClassificationLevel.fromWire(obj.optString("severityLevel"))
                )
            } else {
                null
            }
            val propAssessment = if (obj.has("certaintyLevel")) {
                DiagnosticProportionalityAssessment(
                    certaintyLevel = DiagnosticCertaintyLevel.fromWire(obj.optString("certaintyLevel")),
                    overclaimDetected = obj.optBoolean("overclaimDetected", false),
                    isTbAfbSmearOnlyCaveat = obj.optBoolean("isTbAfbSmearOnlyCaveat", false),
                    detail = ""
                )
            } else {
                null
            }
            return ClinicalCorrectnessReport(
                status = ClinicalValidationStatus.fromWire(obj.optString("status")),
                summaryChips = chips,
                findings = findings,
                missingVariables = missingAssessment,
                diagnosticProportionality = propAssessment,
                answerKeyMismatchDetected = obj.optBoolean("answerKeyMismatchDetected", false),
                clinicianReviewRequired = obj.optBoolean("clinicianReviewRequired", true),
                pathway = obj.optString("pathway")
            )
        }
    }
}

/**
 * Shared clinical correctness, internal consistency, and safety validation layer.
 *
 * Delegates ambiguity/lead-in parsing to [ClinicalAmbiguityEngine] and claim-to-evidence
 * matching to [ClinicalClaimVerifier] to avoid duplicate rule engines.
 * Never auto-changes an MCQ answer key and never guarantees patient-care safety.
 */
object ClinicalCorrectnessValidator {

    private val EXPECTED_LETTERS = setOf("A", "B", "C", "D", "E")

    private val EXPLICIT_CORRECT_LETTER_REGEX = Regex(
        """(?i)\b(?:correct\s+(?:answer|option|choice)|best\s+(?:answer|option|choice)|keyed\s+answer)\s*(?:is|:|=)\s*(?:option\s*)?([A-E])\b|\boption\s+([A-E])\s+is\s+(?:the\s+)?(?:most\s+appropriate|correct|best)\b"""
    )

    private val CONTRAINDICATION_VERB_REGEX = Regex(
        """(?i)\b(?:contraindicat(?:ed|ion)|avoid|never\s+give|do\s+not\s+give|do\s+not\s+administer|withhold)\s+(?:the\s+)?([a-z][a-z0-9\-]{3,24})"""
    )

    private val RECOMMEND_VERB_REGEX = Regex(
        """(?i)\b(?:start|initiate|administer|give|prescribe|treat\s+with|order)\s+(?:the\s+|empiric\s+|oral\s+|iv\s+|intravenous\s+)?([a-z][a-z0-9\-]{3,24})"""
    )

    private val INCOMPATIBLE_DISPOSITION_PAIRS = listOf(
        Pair(
            Regex("""(?i)\b(?:discharge\s+home|outpatient\s+follow[- ]?up\s+only|reassure\s+and\s+discharge)\b"""),
            Regex("""(?i)\b(?:admit\s+to\s+icu|intensive\s+care\s+admission|immediate\s+airborne\s+isolation|emergent\s+laparotomy|endotracheal\s+intubation)\b""")
        )
    )

    private val DIAGNOSIS_REJECTED_REGEX = Regex(
        """(?i)\b(?:unlikely\s+to\s+be|rules?\s+out|excludes?|does\s+not\s+support|not\s+consistent\s+with)\s+(?:active\s+)?(tuberculosis|tb|bacterial\s+meningitis|meningitis|pulmonary\s+embolism|sepsis|anaphylaxis|dka|appendicitis|stemi)\b"""
    )

    private val TARGETED_TREATMENT_FOR_DX = mapOf(
        "tuberculosis" to Regex("""(?i)\b(?:rhze|ripe|anti-?tb|isoniazid|rifampin|ethambutol|pyrazinamide)\b"""),
        "tb" to Regex("""(?i)\b(?:rhze|ripe|anti-?tb|isoniazid|rifampin|ethambutol|pyrazinamide)\b"""),
        "bacterial meningitis" to Regex("""(?i)\b(?:ceftriaxone\s+2\s*g|vancomycin.*meningitis|empiric\s+meningitis)\b"""),
        "pulmonary embolism" to Regex("""(?i)\b(?:alteplase|thrombolysis\s+for\s+pe|therapeutic\s+anticoagulation\s+for\s+pe)\b"""),
        "anaphylaxis" to Regex("""(?i)\b(?:im\s+epinephrine|intramuscular\s+epinephrine)\b"""),
        "dka" to Regex("""(?i)\b(?:iv\s+insulin\s+infusion|regular\s+insulin\s+drip)\b""")
    )

    // Medication heuristics (compact, auditable; NOT a comprehensive drug database)
    private val NUMERIC_DOSE_REGEX = Regex(
        """\b(\d+(?:\.\d+)?)\s*(mg/kg/day|mg/kg/dose|mg/kg|mcg/kg/day|mcg/kg|ug/kg|units?/kg|iu/kg|ml/kg|mg|mcg|ug|g|grams?|units?|iu|meq|ml)\b""",
        RegexOption.IGNORE_CASE
    )
    private val WEIGHT_BASED_REGEX = Regex(
        """\b\d+(?:\.\d+)?\s*(?:mg/kg|mcg/kg|ug/kg|units?/kg|iu/kg|ml/kg)(?:/day|/dose)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val WEIGHT_PRESENT_REGEX = Regex("""\b\d+(?:\.\d+)?\s*kg\b""", RegexOption.IGNORE_CASE)
    private val RENAL_DRUG_REGEX = Regex(
        """\b(?:vancomycin|aminoglycoside|gentamicin|amikacin|tobramycin|enoxaparin|lmwh|metformin|dabigatran|rivaroxaban|apixaban|tenofovir|tdf|ethambutol|streptomycin|acyclovir|ganciclovir|fluconazole|meropenem|piperacillin|cefepime|digoxin|lithium|spironolactone)\b""",
        RegexOption.IGNORE_CASE
    )
    private val RENAL_PRESENT_REGEX = Regex(
        """\b(?:creatinine|cr\s*[=:<>]?\s*\d|egfr|gfr|crcl|bun|renal\s+function|ckd|aki)\b""",
        RegexOption.IGNORE_CASE
    )
    private val HEPATIC_DRUG_REGEX = Regex(
        """\b(?:isoniazid|inh|rifampin|rifampicin|pyrazinamide|pza|rhze|ripe|acetaminophen|paracetamol|methotrexate|valproate|valproic|amiodarone|fluconazole|voriconazole|itraconazole|statin|atorvastatin|azathioprine|nevirapine)\b""",
        RegexOption.IGNORE_CASE
    )
    private val HEPATIC_PRESENT_REGEX = Regex(
        """\b(?:lft|ast|alt|bilirubin|alp|transaminase|hepatic|liver\s+function|cirrhosis|child[- ]?pugh|meld)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ROUTE_REGEX = Regex(
        """\b(?:iv|intravenous|po|oral|im|intramuscular|sc|sq|subcutaneous|sublingual|inhaled|nebulized|topical|rectal|pr|intranasal|intraosseous|io)\b""",
        RegexOption.IGNORE_CASE
    )
    private val FREQUENCY_REGEX = Regex(
        """\b(?:once\s+daily|daily|qd|bid|tid|qid|q\d+h|every\s+\d+\s*(?:hours?|hrs?|days?|weeks?)|once|stat|single\s+dose|divided|infusion|drip|prn|twice\s+daily|three\s+times\s+daily|four\s+times\s+daily)\b""",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_REGEX = Regex(
        """\b(?:for\s+\d+\s*(?:days?|weeks?|months?|hours?|hrs?|mins?|minutes?)|total\s+of\s+\d+|duration|\d+[- ]day\s+course|\d+[- ]week\s+course|\d+[- ]month\s+course)\b""",
        RegexOption.IGNORE_CASE
    )
    private val MAX_DOSE_REGEX = Regex("""\b(?:max(?:imum)?(?:\s+dose)?|do\s+not\s+exceed|up\s+to\s+\d)\b""", RegexOption.IGNORE_CASE)
    private val PEDIATRIC_OR_PREGNANCY_REGEX = Regex(
        """\b(?:neonate|newborn|infant|pediatric|child|month-?old|day-?old|pregnant|pregnancy|trimester|gestation|lactat(?:ing|ion)|breastfeed)\b""",
        RegexOption.IGNORE_CASE
    )
    private val MCG_TYPICALLY_DRUG_REGEX = Regex(
        """\b(?:digoxin|levothyroxine|fentanyl|epinephrine|adrenaline|albuterol|salbutamol|clonidine|colchicine|buprenorphine|vitamin\s*b12|cyanocobalamin|desmopressin|ddavp|misoprostol)\b""",
        RegexOption.IGNORE_CASE
    )
    private val HIGH_MG_FOR_MCG_DRUG_REGEX = Regex(
        """\b(digoxin|levothyroxine|fentanyl|clonidine|colchicine|desmopressin|misoprostol)\b.{0,24}?\b(\d+(?:\.\d+)?)\s*mg\b""",
        RegexOption.IGNORE_CASE
    )
    private val PO_EPINEPHRINE_REGEX = Regex(
        """\b(?:oral|po)\s+epinephrine\b|\bepinephrine\b.{0,18}\b(?:oral|po)\b""",
        RegexOption.IGNORE_CASE
    )
    private val DOSE_TYPE_HINT_REGEX = Regex(
        """\b(?:loading|maintenance|initial|bolus|max(?:imum)?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val MG_KG_AMBIGUOUS_REGEX = Regex(
        """\b\d+(?:\.\d+)?\s*mg/kg\b(?!\s*(?:/day|/dose|per\s+day|per\s+dose|daily|once|stat|q\d+h|bid|tid|qid|divided|bolus|loading|single))""",
        RegexOption.IGNORE_CASE
    )
    private val VERBAL_DOSE_CONFUSION_REGEX = Regex(
        """\b\d+(?:\.\d+)?\s*g\b.{0,15}\b(?:vancomycin|ceftriaxone|amoxicillin|azithromycin|metronidazole|aspirin|acetaminophen|paracetamol)\b|\b(?:ceftriaxone|azithromycin|metronidazole|aspirin|warfarin|digoxin|levothyroxine)\b.{0,18}\b(?:[5-9]\d|\d{3,})\s*g\b""",
        RegexOption.IGNORE_CASE
    )

    // Individual vital sign & essential variable patterns
    private val BP_REGEX = Regex("""\b(?:bp|blood\s+pressure)\s*[:=]?\s*\d{2,3}\s*/\s*\d{2,3}|\b\d{2,3}\s*/\s*\d{2,3}\s*mm\s*hg\b""", RegexOption.IGNORE_CASE)
    private val HR_REGEX = Regex("""\b(?:hr|heart\s+rate|pulse)\s*[:=]?\s*\d{2,3}\b""", RegexOption.IGNORE_CASE)
    private val RR_REGEX = Regex("""\b(?:rr|respiratory\s+rate|resp(?:irations?)?)\s*[:=]?\s*\d{1,2}\b""", RegexOption.IGNORE_CASE)
    private val SPO2_REGEX = Regex("""\b(?:spo2|sao2|o2\s*sat(?:uration)?|oxygen\s+sat)\s*[:=]?\s*\d{2,3}\s*%?""", RegexOption.IGNORE_CASE)
    private val TEMP_REGEX = Regex("""\b(?:temp(?:erature)?|t\s*[:=])\s*\d{2}(?:\.\d+)?\s*(?:°?\s*[cf])?\b""", RegexOption.IGNORE_CASE)
    private val MENTAL_STATUS_REGEX = Regex("""\b(?:gcs\s*[:=]?\s*\d{1,2}|alert|oriented|confused|lethargic|obtunded|unresponsive|encephalopath|mental\s+status|avpu|deliri(?:um|ous))\b""", RegexOption.IGNORE_CASE)
    private val LABS_PRESENT_REGEX = Regex("""\b(?:wbc|platelets?|plt|bilirubin|lactate|creatinine|cr\b|egfr|sodium|potassium|glucose|ph\b|paco2|inr|troponin|bun|urea|cd4|ast|alt)\b""", RegexOption.IGNORE_CASE)
    private val PREGNANCY_PRESENT_REGEX = Regex("""\b(?:pregnant|pregnancy|hcg|β-hcg|b-hcg|non-?pregnant|lmp|nulliparous|multiparous|gravida|trimester)\b""", RegexOption.IGNORE_CASE)
    private val REPRODUCTIVE_FEMALE_REGEX = Regex("""\b(?:1[5-9]|2\d|3\d|4[0-9])[- ]?(?:year[- ]?old|yo|y/o|f\b)\s*(?:woman|female|girl|lady)?|\b(?:woman|female)\b""", RegexOption.IGNORE_CASE)
    private val TERATOGEN_OR_OB_CONTEXT_REGEX = Regex("""\b(?:abdominal\s+pain|pelvic\s+pain|vaginal\s+bleed|amenorrhea|methotrexate|warfarin|valproate|isotretinoin|ace\s+inhibitor|arb|lisinopril|losartan|doxycycline|fluoroquinolone|ciprofloxacin|misoprostol|teratogen)\b""", RegexOption.IGNORE_CASE)
    private val FORMAL_SCORE_REGEX = Regex(
        """\b(ctas|esi|news2?|curb-?65|qsofa|sofa|apache(?:\s*ii)?|meld|child[- ]?pugh|grace|timi|wells)\s*(?:score|level|class)?\s*(?:is|=|:|\bof\b)?\s*[0-9ivx]+\b""",
        RegexOption.IGNORE_CASE
    )
    private val INSUFFICIENT_SEVERITY_ACK_REGEX = Regex(
        """(?i)(?:cannot\s+be\s+reliably\s+assigned|insufficient\s+information\s+to\s+(?:assign|classify|calculate)|missing\s+vitals?\s+(?:prevent|preclude))"""
    )

    // TB & diagnostic proportionality patterns
    private val TB_CONTEXT_REGEX = Regex(
        """\b(?:tuberculosis|tb|mycobacterium\s+tuberculosis|cavitary|upper[- ]lobe\s+(?:infiltrate|cavitat)|night\s+sweats|hemoptysis|acid[- ]fast|afb|rhze|ripe|xpert)\b""",
        RegexOption.IGNORE_CASE
    )
    private val AFB_POSITIVE_REGEX = Regex(
        """\b(?:afb|acid[- ]fast(?:\s+bacill(?:i|us))?|sputum\s+smear|zn\s+smear|ziehl[- ]neelsen)\s*(?:is\s*)?(?:smear\s*)?(?:positive|\+|1\+|2\+|3\+|seen|detected)|\bsmear[- ]positive\b""",
        RegexOption.IGNORE_CASE
    )
    private val MTB_SPECIFIC_CONFIRM_REGEX = Regex(
        """\b(?:xpert|genexpert|mtb/rif|mtb\s+detected|naat|pcr\s+positive|culture[- ]positive\s+for\s+(?:m\.?\s*tuberculosis|mtb)|mycobacterial\s+culture\s+confirm|line\s+probe\s+assay|lpa|dst\s+confirm)\b""",
        RegexOption.IGNORE_CASE
    )
    private val MTB_NEGATED_BEFORE_REGEX = Regex(
        """(?i)\b(?:no|without|pending|awaiting|not\s+yet|unavailable|lack(?:s|ing)?|before|prior\s+to|negative)\b.{0,28}$"""
    )
    private val MTB_NEGATED_AFTER_REGEX = Regex(
        """(?i)^.{0,36}\b(?:not\s+(?:yet\s+)?(?:available|done|performed|obtained|resulted|confirmed)|pending|negative|unavailable|ordered|recommended|needed|required)\b"""
    )

    internal fun hasMtbSpecificConfirmation(text: String): Boolean {
        return MTB_SPECIFIC_CONFIRM_REGEX.findAll(text).any { match ->
            val beforeStart = (match.range.first - 36).coerceAtLeast(0)
            val before = text.substring(beforeStart, match.range.first)
            val afterEnd = (match.range.last + 1 + 42).coerceAtMost(text.length)
            val after = text.substring(match.range.last + 1, afterEnd)
            !MTB_NEGATED_BEFORE_REGEX.containsMatchIn(before) &&
                !MTB_NEGATED_AFTER_REGEX.containsMatchIn(after)
        }
    }
    private val TB_DEFINITIVE_CLAIM_REGEX = Regex(
        """(?i)\b(?:definitively\s+confirm(?:s|ed)|proves?\s+(?:m\.?\s*tuberculosis|mtb|tuberculosis|tb)|bacteriologically\s+confirmed|confirms?\s+drug[- ]susceptible\s+tb|confirms?\s+active\s+(?:m\.?\s*tuberculosis|tb)|rules?\s+in\s+(?:m\.?\s*tuberculosis|tb)\s+with\s+certainty|no\s+further\s+testing\s+(?:needed|required))\b"""
    )
    private val TB_NTM_OR_RESISTANCE_ACK_REGEX = Regex(
        """(?i)\b(?:ntm|nontuberculous|non-tuberculous|cannot\s+distinguish|does\s+not\s+(?:definitively\s+)?confirm|does\s+not\s+rule\s+out\s+(?:ntm|resistance)|xpert|genexpert|mtb/rif|molecular|rifampin\s+resistance|drug\s+susceptibility|dst)\b"""
    )
    private val SINGLE_NONSPECIFIC_CONFIRM_REGEX = Regex(
        """(?i)\b(?:elevated\s+(?:crp|esr|wbc)|fever\s+alone|cough\s+alone|non-?specific\s+(?:infiltrate|finding|symptom)|leukocytosis\s+alone)\b.{0,40}\b(?:confirms?|definitively\s+diagnos(?:es|ed)|proves?)\b"""
    )
    private val NEGATIVE_AFB_RULES_OUT_TB_REGEX = Regex(
        """(?i)\bnegative\s+(?:sputum\s+)?(?:afb|smear)\b.{0,35}\b(?:rules?\s+out|excludes?)\s+(?:pulmonary\s+)?tb\b"""
    )
    private val NON_ALPHA_REGEX = Regex("""[^a-z0-9\s]+""")
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
        "have", "has", "had", "not", "but", "into", "over", "after", "before", "about",
        "option", "choice", "give", "start", "only", "then", "also", "more", "most", "very"
    )

    fun classifyOptionActionCategory(optionText: String): OptionActionCategory {
        val lower = optionText.trim().lowercase(Locale.US)
        if (lower.isBlank()) return OptionActionCategory.OTHER
        val hasIsolation = listOf("isolat", "airborne", "n95", "negative pressure", "respiratory precaution", "quarantine", "droplet precaution", "contact precaution").any { it in lower }
        val hasReferral = listOf("refer", "transfer", "consult", "escalat", "icu", "mdr-tb center", "mdr/rr-tb", "specialist", "surgical consult").any { it in lower }
        val hasDiagnostic = listOf("xpert", "genexpert", "mtb/rif", "sputum", "afb", "culture", "biopsy", "ct ", "ctpa", "mri", "ultrasound", "ecg", "x-ray", "radiograph", "assay", "pcr", "serolog", "blood gas", "abg", "lactate", "order ", "obtain ", "send ", "screen for", "dst", "troponin").any { it in lower }
        val hasEmpiric = listOf("empiric", "initial", "immediate", "stat ", "bolus", "oxygen", "crystalloid", "aspirin", "broad-spectrum", "epinephrine", "naloxone", "dextrose").any { it in lower }
        val hasDefinitive = listOf("definitive", "maintenance", "long-term", "curative", "bpam", "bpalm", "all-oral dr-tb", "ablati", "resect", "switch to", "targeted", "continue for", "rhze", "ripe", "anti-tb regimen", "isoniazid monotherapy").any { it in lower }
        return when {
            hasReferral && (hasDefinitive || hasEmpiric) -> OptionActionCategory.REFERRAL_OR_ESCALATION
            hasReferral && !hasDiagnostic && !hasEmpiric -> OptionActionCategory.REFERRAL_OR_ESCALATION
            hasIsolation && !hasDiagnostic && !hasDefinitive -> OptionActionCategory.ISOLATION
            hasDiagnostic && !hasEmpiric && !hasDefinitive && !hasIsolation -> OptionActionCategory.DIAGNOSTIC_TESTING
            hasDefinitive && !hasDiagnostic -> OptionActionCategory.DEFINITIVE_TREATMENT
            hasEmpiric && !hasDiagnostic -> OptionActionCategory.EMPIRICAL_TREATMENT
            hasIsolation -> OptionActionCategory.ISOLATION
            hasDiagnostic -> OptionActionCategory.DIAGNOSTIC_TESTING
            hasDefinitive -> OptionActionCategory.DEFINITIVE_TREATMENT
            hasEmpiric -> OptionActionCategory.EMPIRICAL_TREATMENT
            hasReferral -> OptionActionCategory.REFERRAL_OR_ESCALATION
            else -> OptionActionCategory.OTHER
        }
    }

    fun validateAnswerKeyAndExplanation(
        stem: String,
        questionLeadIn: String,
        declaredIntent: QuestionIntent,
        options: List<Pair<String, String>>,
        correctOption: String,
        explanationText: String,
        optionAudits: List<OptionAuditVerdictInput> = emptyList()
    ): List<ClinicalValidationFinding> {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val normKey = correctOption.trim().uppercase(Locale.US)
        val optionMap = options.associate { it.first.trim().uppercase(Locale.US) to it.second.trim() }

        if (normKey !in EXPECTED_LETTERS || !optionMap.containsKey(normKey)) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.ANSWER_KEY,
                    severity = ValidationSeverity.CRITICAL,
                    code = "ANSWER_KEY_INVALID_LETTER",
                    summaryLabel = "Potential answer-key mismatch",
                    detail = "Keyed option '$correctOption' is not one of the available options A–E. Manual clinician review required (key was NOT auto-modified)."
                )
            )
            return findings
        }

        // 1. Cross-check option_analysis / distractor audit verdict markers against keyed option
        if (optionAudits.isNotEmpty()) {
            val markedCorrect = optionAudits
                .filter {
                    val v = it.verdict.trim().uppercase(Locale.US)
                    v == "CORRECT" || v.startsWith("CORRECT:") || v.startsWith("CORRECT ")
                }
                .map { it.letter.trim().uppercase(Locale.US) }
                .filter { it in EXPECTED_LETTERS }
                .distinct()

            when {
                markedCorrect.size > 1 -> findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.ANSWER_KEY,
                        severity = ValidationSeverity.CRITICAL,
                        code = "MULTIPLE_OPTIONS_MARKED_CORRECT",
                        summaryLabel = "Potential answer-key mismatch",
                        detail = "Option analysis marks multiple options (${markedCorrect.joinToString(", ")}) as CORRECT while answer key is '$normKey'. Answer key was NOT auto-changed."
                    )
                )
                markedCorrect.size == 1 && markedCorrect.single() != normKey -> findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.ANSWER_KEY,
                        severity = ValidationSeverity.CRITICAL,
                        code = "AUDIT_VERDICT_KEY_MISMATCH",
                        summaryLabel = "Potential answer-key mismatch",
                        detail = "Option analysis marks '${markedCorrect.single()}' as CORRECT, contradicting keyed answer '$normKey'. Answer key was NOT auto-changed — clinician review required."
                    )
                )
                markedCorrect.isEmpty() && optionAudits.size == 5 -> findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.ANSWER_KEY,
                        severity = ValidationSeverity.WARNING,
                        code = "NO_OPTION_MARKED_CORRECT",
                        summaryLabel = "Potential answer-key mismatch",
                        detail = "None of the 5 option_analysis entries explicitly marks keyed option '$normKey' as CORRECT."
                    )
                )
            }
        }

        // 2. Check explanation text for explicit conflicting answer-letter statement
        if (explanationText.isNotBlank()) {
            val claimedLetters = EXPLICIT_CORRECT_LETTER_REGEX.findAll(explanationText)
                .mapNotNull { m ->
                    (m.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                        ?: m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() })
                        ?.uppercase(Locale.US)
                }
                .distinct()
                .toList()
            val conflicting = claimedLetters.filter { it != normKey }
            if (conflicting.isNotEmpty()) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.EXPLANATION,
                        severity = ValidationSeverity.CRITICAL,
                        code = "EXPLANATION_KEY_CONTRADICTION",
                        summaryLabel = "Potential answer-key mismatch",
                        detail = "Explanation names option(s) ${conflicting.joinToString(", ")} as correct/best, conflicting with keyed answer '$normKey'. Answer key was NOT auto-changed."
                    )
                )
            }
        }

        // 3. Check intent vs keyed option action category correspondence
        val keyedText = optionMap[normKey].orEmpty()
        val keyedCategory = classifyOptionActionCategory(keyedText)
        val lowerLeadIn = questionLeadIn.lowercase(Locale.US)
        val effectiveIntent = if (declaredIntent != QuestionIntent.UNSPECIFIED) {
            declaredIntent
        } else {
            ClinicalAmbiguityEngine.inferIntentFromLeadIn(questionLeadIn)
        }
        if (questionLeadIn.isNotBlank()) {
            if (effectiveIntent in setOf(QuestionIntent.INVESTIGATION, QuestionIntent.CONFIRMATORY_INVESTIGATION) &&
                keyedCategory in setOf(
                    OptionActionCategory.EMPIRICAL_TREATMENT,
                    OptionActionCategory.DEFINITIVE_TREATMENT,
                    OptionActionCategory.ISOLATION
                )
            ) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.INTENT,
                        severity = ValidationSeverity.WARNING,
                        code = "INTENT_KEY_TX_FOR_DX",
                        summaryLabel = "Ambiguous question",
                        detail = "Lead-in asks for diagnostic testing/investigation, but keyed option $normKey reads as treatment/isolation (${keyedCategory.label})."
                    )
                )
            }
            if (effectiveIntent in setOf(
                    QuestionIntent.INITIAL_MANAGEMENT,
                    QuestionIntent.INITIAL_STABILIZATION,
                    QuestionIntent.MEDICATION_SELECTION,
                    QuestionIntent.DEFINITIVE_TREATMENT,
                    QuestionIntent.LONG_TERM_MANAGEMENT
                ) &&
                keyedCategory == OptionActionCategory.DIAGNOSTIC_TESTING &&
                !("test" in lowerLeadIn || "confirm" in lowerLeadIn || "diagnostic" in lowerLeadIn)
            ) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.INTENT,
                        severity = ValidationSeverity.WARNING,
                        code = "INTENT_KEY_DX_FOR_TX",
                        summaryLabel = "Ambiguous question",
                        detail = "Lead-in asks for treatment/management/stabilization, but keyed option $normKey reads as diagnostic testing."
                    )
                )
            }
        }

        // 4. Internal logical contradictions inside explanation + keyed option
        val combinedExplanation = "$explanationText. Keyed option $normKey: $keyedText"
        val contraTargets = CONTRAINDICATION_VERB_REGEX.findAll(explanationText)
            .map { it.groupValues[1].lowercase(Locale.US) }
            .filter { it !in setOf("this", "that", "these", "delay", "delays", "single", "routine", "oral") }
            .toSet()
        val keyedRecs = RECOMMEND_VERB_REGEX.findAll(keyedText)
            .map { it.groupValues[1].lowercase(Locale.US) }
            .toSet()
        val contraOverlap = contraTargets.intersect(keyedRecs)
        if (contraOverlap.isNotEmpty()) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.EXPLANATION,
                    severity = ValidationSeverity.CRITICAL,
                    code = "CONTRAINDICATION_RECOMMENDED",
                    summaryLabel = "Clinician review required",
                    detail = "Explanation warns against/contraindicates ${contraOverlap.joinToString(", ")} while keyed option $normKey recommends it."
                )
            )
        }

        for ((dispA, dispB) in INCOMPATIBLE_DISPOSITION_PAIRS) {
            if (dispA.containsMatchIn(keyedText) && dispB.containsMatchIn(explanationText) ||
                dispB.containsMatchIn(keyedText) && dispA.containsMatchIn(explanationText)
            ) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.EXPLANATION,
                        severity = ValidationSeverity.CRITICAL,
                        code = "MUTUALLY_INCOMPATIBLE_DISPOSITION",
                        summaryLabel = "Clinician review required",
                        detail = "Explanation and keyed option contain mutually incompatible dispositions (e.g., discharge home vs ICU/emergent/isolation care)."
                    )
                )
            }
        }

        // Rejecting diagnosis while recommending its targeted treatment without empiric framing
        val rejectedDx = DIAGNOSIS_REJECTED_REGEX.findAll(explanationText)
            .map { it.groupValues[1].lowercase(Locale.US) }
            .toSet()
        for (dx in rejectedDx) {
            val txRegex = TARGETED_TREATMENT_FOR_DX[dx] ?: continue
            if (txRegex.containsMatchIn(keyedText) &&
                !explanationText.contains("empiric", ignoreCase = true) &&
                !explanationText.contains("cannot exclude", ignoreCase = true)
            ) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.EXPLANATION,
                        severity = ValidationSeverity.WARNING,
                        code = "REJECTED_DX_BUT_TREATED",
                        summaryLabel = "Clinician review required",
                        detail = "Explanation rejects/excludes '$dx' yet keyed option $normKey gives targeted therapy for it without stating empiric rationale."
                    )
                )
            }
        }

        // 5. Near-duplicate distractors (token Jaccard >= 0.80)
        val tokenized = options.map { (letter, text) ->
            letter.trim().uppercase(Locale.US) to significantTokens(text)
        }
        for (i in tokenized.indices) {
            for (j in i + 1 until tokenized.size) {
                val (lA, tA) = tokenized[i]
                val (lB, tB) = tokenized[j]
                if (tA.size >= 3 && tB.size >= 3) {
                    val unionSize = (tA union tB).size
                    val interSize = (tA intersect tB).size
                    val jaccard = if (unionSize > 0) interSize.toDouble() / unionSize.toDouble() else 0.0
                    if (jaccard >= 0.80) {
                        findings.add(
                            ClinicalValidationFinding(
                                category = ValidationCategory.DISTRACTOR,
                                severity = ValidationSeverity.WARNING,
                                code = "NEAR_DUPLICATE_OPTIONS",
                                summaryLabel = "Ambiguous question",
                                detail = "Options $lA and $lB have very similar wording (${(jaccard * 100).toInt()}% token overlap); confirm distractors are genuinely distinct."
                            )
                        )
                    }
                }
            }
        }

        // 6. Unsupported assumption in keyed option (e.g., claims confirmed TB when stem has no MTB confirmation)
        if (TB_CONTEXT_REGEX.containsMatchIn(stem) &&
            !hasMtbSpecificConfirmation(stem) &&
            Regex("""(?i)\bconfirmed\s+(?:pulmonary\s+)?(?:tb|tuberculosis|rifampin[- ]resistant)\b""").containsMatchIn(combinedExplanation) &&
            !Regex("""(?i)\b(?:confirm|rule\s+out|suspect|presumptive|pending|before\s+confirm)\b""").containsMatchIn(keyedText)
        ) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.TB_CONFIRMATION,
                    severity = ValidationSeverity.WARNING,
                    code = "UNSUPPORTED_CONFIRMED_TB_ASSUMPTION",
                    summaryLabel = "Clinician review required",
                    detail = "Stem does not contain MTB-specific confirmation, yet option/explanation treats TB as confirmed."
                )
            )
        }

        return findings.distinctBy { "${it.code}:${it.detail}" }
    }

    fun validateMedicationRecommendations(
        contextText: String,
        recommendationText: String,
        hasReliableExternalEvidence: Boolean = false
    ): List<MedicationValidationFinding> {
        val findings = mutableListOf<MedicationValidationFinding>()
        val combined = "$contextText\n$recommendationText"
        val hasDoseNumbers = NUMERIC_DOSE_REGEX.containsMatchIn(recommendationText)

        // 1. Unit confusion (e.g. mg instead of mcg for high-potency low-dose drugs)
        HIGH_MG_FOR_MCG_DRUG_REGEX.findAll(recommendationText).forEach { match ->
            val drug = match.groupValues[1]
            val amount = match.groupValues[2].toDoubleOrNull() ?: 0.0
            if (amount >= 1.0) {
                findings.add(
                    MedicationValidationFinding(
                        drugOrPhrase = match.value,
                        issueCode = "UNIT_CONFUSION_MG_VS_MCG",
                        detail = "$drug is typically dosed in micrograms (mcg), not ${amount} mg — check for 1000-fold unit error.",
                        severity = ValidationSeverity.CRITICAL
                    )
                )
            }
        }
        if (VERBAL_DOSE_CONFUSION_REGEX.containsMatchIn(recommendationText)) {
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = VERBAL_DOSE_CONFUSION_REGEX.find(recommendationText)?.value.orEmpty(),
                    issueCode = "UNIT_CONFUSION_G_VS_MG",
                    detail = "Unusually high gram-unit dose detected — verify mg vs g unit carefully.",
                    severity = ValidationSeverity.CRITICAL
                )
            )
        }

        // 2. Route appropriateness red flag (e.g. oral epinephrine)
        if (PO_EPINEPHRINE_REGEX.containsMatchIn(recommendationText)) {
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = "oral epinephrine",
                    issueCode = "ROUTE_INAPPROPRIATE",
                    detail = "Oral/PO epinephrine is inappropriate for systemic/anaphylactic therapy; verify route (e.g., IM).",
                    severity = ValidationSeverity.CRITICAL
                )
            )
        }

        // 3. mg/kg vs mg/kg/day or frequency vs total daily dose ambiguity
        if (MG_KG_AMBIGUOUS_REGEX.containsMatchIn(recommendationText)) {
            val phrase = MG_KG_AMBIGUOUS_REGEX.find(recommendationText)?.value.orEmpty()
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = phrase,
                    issueCode = "MG_KG_PER_DAY_AMBIGUITY",
                    detail = "'$phrase' does not specify per-dose vs per-day (/day vs /dose), frequency, or maximum dose.",
                    severity = ValidationSeverity.WARNING
                )
            )
        }

        // 4. Weight-based dosing missing patient weight
        if (WEIGHT_BASED_REGEX.containsMatchIn(recommendationText) && !WEIGHT_PRESENT_REGEX.containsMatchIn(contextText)) {
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = WEIGHT_BASED_REGEX.find(recommendationText)?.value.orEmpty(),
                    issueCode = "MISSING_WEIGHT",
                    detail = "Weight-based dosing cited without patient weight in the clinical scenario.",
                    severity = ValidationSeverity.WARNING
                )
            )
        }

        // 5. Renal function missing for renally cleared/adjusted drugs
        if (RENAL_DRUG_REGEX.containsMatchIn(recommendationText) && !RENAL_PRESENT_REGEX.containsMatchIn(contextText)) {
            val drug = RENAL_DRUG_REGEX.find(recommendationText)?.value.orEmpty()
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = drug,
                    issueCode = "MISSING_RENAL_FUNCTION",
                    detail = "Renally cleared/adjusted agent ($drug) mentioned without Cr/eGFR/renal status in scenario.",
                    severity = ValidationSeverity.WARNING
                )
            )
        }

        // 6. Hepatic function missing for hepatotoxic / hepatically adjusted agents
        if (HEPATIC_DRUG_REGEX.containsMatchIn(recommendationText) && !HEPATIC_PRESENT_REGEX.containsMatchIn(contextText)) {
            val drug = HEPATIC_DRUG_REGEX.find(recommendationText)?.value.orEmpty()
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = drug,
                    issueCode = "MISSING_HEPATIC_FUNCTION",
                    detail = "Hepatotoxic/hepatically cleared agent ($drug) mentioned without baseline LFTs/hepatic status.",
                    severity = ValidationSeverity.WARNING
                )
            )
        }

        // 7. Pediatric / neonatal / pregnancy special population dosing flag
        if (hasDoseNumbers && PEDIATRIC_OR_PREGNANCY_REGEX.containsMatchIn(combined)) {
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = PEDIATRIC_OR_PREGNANCY_REGEX.find(combined)?.value.orEmpty(),
                    issueCode = "SPECIAL_POPULATION_CAUTION",
                    detail = "Pediatric, neonatal, pregnancy, or lactation context detected with numeric dosing — verify age/weight/trimester-specific guidance.",
                    severity = ValidationSeverity.WARNING
                )
            )
        }

        // 8. Missing core prescribing fields when concrete numeric doses are stated
        if (hasDoseNumbers) {
            val missingElements = buildList {
                if (!ROUTE_REGEX.containsMatchIn(recommendationText)) add("route")
                if (!FREQUENCY_REGEX.containsMatchIn(recommendationText)) add("frequency/daily vs per-dose")
                if (!DURATION_REGEX.containsMatchIn(recommendationText)) add("duration")
                if (WEIGHT_BASED_REGEX.containsMatchIn(recommendationText) && !MAX_DOSE_REGEX.containsMatchIn(recommendationText)) {
                    add("maximum dose cap")
                }
                if (!DOSE_TYPE_HINT_REGEX.containsMatchIn(recommendationText) &&
                    Regex("""(?i)\b(?:vancomycin|phenytoin|amiodarone|digoxin|heparin|insulin)\b""").containsMatchIn(recommendationText)
                ) {
                    add("dose type (loading/initial/maintenance)")
                }
            }
            if (missingElements.isNotEmpty()) {
                findings.add(
                    MedicationValidationFinding(
                        drugOrPhrase = NUMERIC_DOSE_REGEX.find(recommendationText)?.value.orEmpty(),
                        issueCode = "INCOMPLETE_DOSE_SPECIFICATION",
                        detail = "Numeric dose stated without explicit ${missingElements.joinToString(", ")}.",
                        severity = ValidationSeverity.WARNING
                    )
                )
            }

            // Always flag doses lacking reliable external evidence for verification
            if (!hasReliableExternalEvidence) {
                findings.add(
                    MedicationValidationFinding(
                        drugOrPhrase = NUMERIC_DOSE_REGEX.find(recommendationText)?.value.orEmpty(),
                        issueCode = "DOSE_UNVERIFIED_BY_EVIDENCE",
                        detail = "Medication dose requires verification against current official guideline or formulary (no verified full-text/external dosing source matched).",
                        severity = ValidationSeverity.WARNING
                    )
                )
            }
        }

        // 9. mcg drug mentioned with ambiguous bare numeric value (check for mcg units)
        if (MCG_TYPICALLY_DRUG_REGEX.containsMatchIn(recommendationText) &&
            Regex("""\b\d+(?:\.\d+)?\b""").containsMatchIn(recommendationText) &&
            !Regex("""\b(?:mcg|ug|microgram|mg|g|ml|unit|iu)\b""", RegexOption.IGNORE_CASE).containsMatchIn(recommendationText)
        ) {
            findings.add(
                MedicationValidationFinding(
                    drugOrPhrase = MCG_TYPICALLY_DRUG_REGEX.find(recommendationText)?.value.orEmpty(),
                    issueCode = "MISSING_DOSE_UNIT",
                    detail = "Numeric value appears alongside a low-dose drug without an explicit unit (mcg vs mg).",
                    severity = ValidationSeverity.WARNING
                )
            )
        }

        return findings.distinctBy { "${it.issueCode}:${it.drugOrPhrase.lowercase(Locale.US)}" }
    }

    fun validateMissingVariablesAndSeverity(
        inputText: String,
        outputText: String
    ): MissingVariablesAssessment {
        val missing = mutableListOf<String>()
        val hasBp = BP_REGEX.containsMatchIn(inputText)
        val hasHr = HR_REGEX.containsMatchIn(inputText)
        val hasRr = RR_REGEX.containsMatchIn(inputText)
        val hasSpo2 = SPO2_REGEX.containsMatchIn(inputText)
        val hasTemp = TEMP_REGEX.containsMatchIn(inputText)
        val hasMental = MENTAL_STATUS_REGEX.containsMatchIn(inputText)
        val hasWeight = WEIGHT_PRESENT_REGEX.containsMatchIn(inputText)
        val hasRenal = RENAL_PRESENT_REGEX.containsMatchIn(inputText)
        val hasLabs = LABS_PRESENT_REGEX.containsMatchIn(inputText)

        // Check EACH vital sign individually — one vital sign does NOT satisfy all!
        if (!hasBp) missing.add("blood pressure (BP)")
        if (!hasHr) missing.add("heart rate (HR)")
        if (!hasRr) missing.add("respiratory rate (RR)")
        if (!hasSpo2) missing.add("oxygen saturation (SpO2)")
        if (!hasTemp) missing.add("temperature")
        if (!hasMental) missing.add("mental status / GCS")

        val presentVitalCount = listOf(hasBp, hasHr, hasRr, hasSpo2, hasTemp, hasMental).count { it }

        if (!hasWeight && WEIGHT_BASED_REGEX.containsMatchIn(outputText)) {
            missing.add("patient weight")
        }
        if (!hasRenal && RENAL_DRUG_REGEX.containsMatchIn(outputText)) {
            missing.add("renal function (Cr/eGFR)")
        }
        if (!hasLabs && Regex("""(?i)\b(?:sofa|apache|meld|child[- ]?pugh|curb-?65|grace|timi)\b""").containsMatchIn(outputText)) {
            missing.add("required laboratory values")
        }
        if (REPRODUCTIVE_FEMALE_REGEX.containsMatchIn(inputText) &&
            TERATOGEN_OR_OB_CONTEXT_REGEX.containsMatchIn("$inputText $outputText") &&
            !PREGNANCY_PRESENT_REGEX.containsMatchIn(inputText)
        ) {
            missing.add("pregnancy status")
        }

        val claimedScores = FORMAL_SCORE_REGEX.findAll(outputText)
            .map { it.value.trim() }
            .distinct()
            .toList()
        val acksInsufficient = INSUFFICIENT_SEVERITY_ACK_REGEX.containsMatchIn(outputText)

        val blockedScores = if (claimedScores.isNotEmpty() && !acksInsufficient) {
            claimedScores.filter { scoreRaw ->
                val lower = scoreRaw.lowercase(Locale.US)
                when {
                    "qsofa" in lower -> !hasBp || !hasRr || !hasMental
                    "news" in lower -> !hasBp || !hasHr || !hasRr || !hasSpo2 || !hasTemp || !hasMental
                    "curb" in lower -> !hasBp || !hasRr || !hasMental || !hasLabs
                    "sofa" in lower || "apache" in lower || "meld" in lower || "child" in lower -> !hasLabs
                    "ctas" in lower || "esi" in lower -> presentVitalCount < 4
                    else -> presentVitalCount < 3
                }
            }
        } else {
            emptyList()
        }

        val severityLevel = when {
            presentVitalCount >= 5 && blockedScores.isEmpty() -> SeverityClassificationLevel.CONFIRMED_SEVERITY
            presentVitalCount in 2..4 && blockedScores.isEmpty() -> SeverityClassificationLevel.SUSPECTED_SEVERITY
            else -> SeverityClassificationLevel.INSUFFICIENT_INFO_TO_CLASSIFY
        }

        return MissingVariablesAssessment(
            missingVariables = missing.distinct(),
            severityLevel = severityLevel,
            blockedFormalScores = blockedScores
        )
    }

    fun validateDiagnosticProportionalityAndTb(
        clinicalContext: String,
        outputText: String,
        declaredCertainty: ClinicalCertainty? = null
    ): DiagnosticProportionalityAssessment {
        val isTb = TB_CONTEXT_REGEX.containsMatchIn(clinicalContext) || TB_CONTEXT_REGEX.containsMatchIn(outputText)
        val hasAfbPositive = AFB_POSITIVE_REGEX.containsMatchIn(clinicalContext)
        val hasMtbSpecificConfirm = hasMtbSpecificConfirmation(clinicalContext)

        // Special TB AFB-positive regression rule:
        // AFB smear positivity alone does NOT definitively confirm M. tuberculosis (NTM possible, no rifampin DST).
        if (isTb && hasAfbPositive && !hasMtbSpecificConfirm) {
            val claimsDefinitive = TB_DEFINITIVE_CLAIM_REGEX.containsMatchIn(outputText) ||
                declaredCertainty == ClinicalCertainty.CONFIRMED_DIAGNOSIS
            val acknowledgesLimits = TB_NTM_OR_RESISTANCE_ACK_REGEX.containsMatchIn(outputText)
            if (claimsDefinitive || !acknowledgesLimits) {
                return DiagnosticProportionalityAssessment(
                    certaintyLevel = DiagnosticCertaintyLevel.PROBABLE,
                    overclaimDetected = claimsDefinitive || !acknowledgesLimits,
                    isTbAfbSmearOnlyCaveat = true,
                    detail = "AFB smear positivity alone supports probable mycobacterial disease but does NOT definitively confirm M. tuberculosis (nontuberculous mycobacteria can be AFB-positive) or assess rifampin resistance. Differentiate suspicion, airborne infection control, rapid molecular MTB/RIF testing, DST/culture, and resistance-risk-based therapy."
                )
            }
            return DiagnosticProportionalityAssessment(
                certaintyLevel = DiagnosticCertaintyLevel.PROBABLE,
                overclaimDetected = false,
                isTbAfbSmearOnlyCaveat = true,
                detail = "AFB smear-positive case correctly keeps diagnostic certainty proportional pending MTB/RIF molecular confirmation and resistance testing."
            )
        }

        // Negative AFB smear must never be claimed to rule out pulmonary TB
        if (isTb && NEGATIVE_AFB_RULES_OUT_TB_REGEX.containsMatchIn(outputText)) {
            return DiagnosticProportionalityAssessment(
                certaintyLevel = DiagnosticCertaintyLevel.NOT_YET_ESTABLISHED,
                overclaimDetected = true,
                isTbAfbSmearOnlyCaveat = false,
                detail = "Negative sputum AFB smear does NOT rule out pulmonary TB; rapid molecular MTB/RIF testing and clinical evaluation remain warranted."
            )
        }

        // Single nonspecific finding overclaim check
        if (SINGLE_NONSPECIFIC_CONFIRM_REGEX.containsMatchIn(outputText)) {
            return DiagnosticProportionalityAssessment(
                certaintyLevel = DiagnosticCertaintyLevel.SUSPECTED,
                overclaimDetected = true,
                isTbAfbSmearOnlyCaveat = false,
                detail = "Output treats a single nonspecific finding as definitive diagnostic confirmation; calibrate certainty appropriately."
            )
        }

        val mappedLevel = when {
            hasMtbSpecificConfirm || Regex("""(?i)\b(?:biopsy[- ]proven|culture[- ]confirmed|pcr[- ]confirmed|xpert[- ]confirmed|troponin\s+rise\s+with)\b""").containsMatchIn(clinicalContext) ->
                DiagnosticCertaintyLevel.LAB_CONFIRMED
            Regex("""(?i)\b(?:ct\s+shows|ctpa\s+positive|ultrasound\s+confirms|mri\s+shows|echo\s+shows|cavitary\s+infiltrate)\b""").containsMatchIn(clinicalContext) ->
                DiagnosticCertaintyLevel.IMAGING_SUPPORTED
            declaredCertainty == ClinicalCertainty.PROBABLE_DIAGNOSIS -> DiagnosticCertaintyLevel.PROBABLE
            declaredCertainty == ClinicalCertainty.DIFFERENTIAL_DIAGNOSIS || declaredCertainty == ClinicalCertainty.UNCONFIRMED_FINDINGS ->
                DiagnosticCertaintyLevel.SUSPECTED
            declaredCertainty == ClinicalCertainty.PENDING_INVESTIGATIONS -> DiagnosticCertaintyLevel.NOT_YET_ESTABLISHED
            declaredCertainty == ClinicalCertainty.WORKING_DIAGNOSIS -> DiagnosticCertaintyLevel.CLINICALLY_ESTABLISHED
            else -> DiagnosticCertaintyLevel.SUSPECTED
        }

        return DiagnosticProportionalityAssessment(
            certaintyLevel = mappedLevel,
            overclaimDetected = false,
            isTbAfbSmearOnlyCaveat = false,
            detail = ""
        )
    }

    fun resolveOverallStatus(
        findings: List<ClinicalValidationFinding>,
        answerKeyMismatchDetected: Boolean,
        claimSummary: ClaimVerificationSummary?,
        guidelineConflicts: List<GuidelineConflict>,
        usedFallbackModel: Boolean,
        hasExternalReferences: Boolean,
        retrievalUnavailable: Boolean,
        snippetOnly: Boolean
    ): Pair<ClinicalValidationStatus, List<String>> {
        val hasCritical = answerKeyMismatchDetected || findings.any { it.severity == ValidationSeverity.CRITICAL }
        val hasConflict = guidelineConflicts.isNotEmpty() ||
            (claimSummary?.conflictingCount ?: 0) > 0 ||
            (claimSummary?.conflicts?.isNotEmpty() == true)
        val hasMedWarning = findings.any { it.category == ValidationCategory.MEDICATION && it.severity != ValidationSeverity.INFO }
        val hasMissingInfo = findings.any { it.category == ValidationCategory.MISSING_VARIABLES || it.category == ValidationCategory.SEVERITY }
        val hasAmbiguity = findings.any { it.category == ValidationCategory.INTENT || it.category == ValidationCategory.DISTRACTOR }
        val hasTbOverclaim = findings.any { it.category == ValidationCategory.TB_CONFIRMATION || it.category == ValidationCategory.DIAGNOSIS_PROPORTIONALITY }

        val chips = buildList {
            if (answerKeyMismatchDetected) add("Potential answer-key mismatch")
            if (hasAmbiguity) add("Ambiguous question")
            if (hasMissingInfo) add("Missing information")
            if (hasMedWarning) add("Medication dose requires verification")
            if (hasConflict) add("Conflicting evidence")
            if (hasTbOverclaim) add("Diagnostic certainty review")
            if (usedFallbackModel || retrievalUnavailable || !hasExternalReferences || snippetOnly) {
                add("Not externally verified")
            }
            if (hasCritical || hasConflict || hasMedWarning || hasTbOverclaim) {
                add("Clinician review required")
            } else if (isEmpty()) {
                add("Clinical consistency check passed")
            }
        }.distinct()

        val hasOnlySupportedClaims = claimSummary != null &&
            claimSummary.totalClaimsAssessed > 0 &&
            claimSummary.supportedCount == claimSummary.totalClaimsAssessed &&
            claimSummary.conflictingCount == 0 &&
            claimSummary.unsupportedCount == 0 &&
            claimSummary.notAccessibleCount == 0 &&
            claimSummary.notExternallyVerifiedCount == 0
        val hasPartialSupport = claimSummary != null &&
            (claimSummary.partiallySupportedCount > 0 ||
                (claimSummary.supportedCount > 0 && (claimSummary.unsupportedCount > 0 || claimSummary.notExternallyVerifiedCount > 0)))
        val hasInsufficientEvidence = claimSummary != null &&
            claimSummary.totalClaimsAssessed > 0 &&
            claimSummary.supportedCount == 0 &&
            claimSummary.partiallySupportedCount == 0 &&
            (claimSummary.unsupportedCount > 0 || claimSummary.notAccessibleCount > 0)

        // NEVER mark AI content clinically verified just from official org citation, text overlap, rule check, or confidence.
        val status = when {
            hasCritical -> ClinicalValidationStatus.CLINICAL_RULE_CHECK_FAILED
            hasConflict -> ClinicalValidationStatus.CONFLICTING_EVIDENCE
            usedFallbackModel || retrievalUnavailable -> ClinicalValidationStatus.NOT_EXTERNALLY_VERIFIED
            !hasExternalReferences || snippetOnly -> ClinicalValidationStatus.NOT_EXTERNALLY_VERIFIED
            hasInsufficientEvidence -> ClinicalValidationStatus.INSUFFICIENT_EVIDENCE
            hasPartialSupport -> ClinicalValidationStatus.PARTIALLY_SUPPORTED
            hasOnlySupportedClaims && findings.none { it.severity == ValidationSeverity.CRITICAL } ->
                ClinicalValidationStatus.EVIDENCE_SUPPORTED
            findings.any { it.severity == ValidationSeverity.WARNING } ->
                ClinicalValidationStatus.CLINICIAN_REVIEW_REQUIRED
            else -> ClinicalValidationStatus.NOT_EXTERNALLY_VERIFIED
        }

        return status to chips
    }

    fun validateMcq(
        stem: String,
        questionLeadIn: String,
        declaredIntent: QuestionIntent,
        options: List<Pair<String, String>>,
        correctOption: String,
        explanationText: String,
        doseText: String = "",
        optionAudits: List<OptionAuditVerdictInput> = emptyList(),
        declaredCertainty: ClinicalCertainty? = null,
        provenance: AiEvidenceProvenance? = null,
        pathway: String = "mcq",
        reasoningLevel: com.example.data.model.ReasoningLevel = com.example.data.model.ReasoningLevel.THIRD_ORDER,
        hints: List<String> = emptyList()
    ): ClinicalCorrectnessReport {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val keyAndExpFindings = validateAnswerKeyAndExplanation(
            stem = stem,
            questionLeadIn = questionLeadIn,
            declaredIntent = declaredIntent,
            options = options,
            correctOption = correctOption,
            explanationText = explanationText,
            optionAudits = optionAudits
        )
        findings.addAll(keyAndExpFindings)

        findings.addAll(
            QuestionQualityEngine.auditQuestionQuality(
                stem = stem,
                questionLeadIn = questionLeadIn,
                declaredIntent = declaredIntent,
                declaredLevel = reasoningLevel,
                options = options,
                correctOption = correctOption,
                explanationText = explanationText,
                optionAudits = optionAudits,
                hints = hints
            )
        )

        val reliableExternal = hasReliableExternalSupport(provenance)
        val medText = listOf(doseText, options.joinToString("; ") { "${it.first}: ${it.second}" })
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val medFindings = validateMedicationRecommendations(
            contextText = stem,
            recommendationText = medText,
            hasReliableExternalEvidence = reliableExternal
        )
        medFindings.forEach { mf ->
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.MEDICATION,
                    severity = mf.severity,
                    code = mf.issueCode,
                    summaryLabel = "Medication dose requires verification",
                    detail = mf.detail
                )
            )
        }

        val combinedOut = "$explanationText\n$doseText\n${options.firstOrNull { it.first.equals(correctOption, true) }?.second.orEmpty()}"
        val prop = validateDiagnosticProportionalityAndTb(
            clinicalContext = stem,
            outputText = combinedOut,
            declaredCertainty = declaredCertainty
        )
        if (prop.overclaimDetected) {
            findings.add(
                ClinicalValidationFinding(
                    category = if (prop.isTbAfbSmearOnlyCaveat) ValidationCategory.TB_CONFIRMATION else ValidationCategory.DIAGNOSIS_PROPORTIONALITY,
                    severity = ValidationSeverity.CRITICAL,
                    code = if (prop.isTbAfbSmearOnlyCaveat) "TB_AFB_SMEAR_NOT_DEFINITIVE" else "DIAGNOSTIC_OVERCLAIM",
                    summaryLabel = "Diagnostic certainty review",
                    detail = prop.detail
                )
            )
        }

        val keyMismatch = keyAndExpFindings.any {
            it.category == ValidationCategory.ANSWER_KEY ||
                it.code == "EXPLANATION_KEY_CONTRADICTION"
        }
        val (status, chips) = resolveOverallStatus(
            findings = findings,
            answerKeyMismatchDetected = keyMismatch,
            claimSummary = provenance?.claimVerificationSummary,
            guidelineConflicts = provenance?.guidelineConflicts.orEmpty(),
            usedFallbackModel = provenance?.usedFallbackModel ?: false,
            hasExternalReferences = (provenance?.externalReferences?.isNotEmpty() == true) || (provenance?.externalSources?.isNotEmpty() == true),
            retrievalUnavailable = provenance?.externalRetrievalUnavailable ?: false,
            snippetOnly = provenance?.snippetOnlyWarning ?: false
        )

        return ClinicalCorrectnessReport(
            status = status,
            summaryChips = chips,
            findings = findings.distinctBy { "${it.code}:${it.detail}" },
            medicationFindings = medFindings,
            diagnosticProportionality = prop,
            answerKeyMismatchDetected = keyMismatch,
            clinicianReviewRequired = true,
            pathway = pathway
        )
    }

    fun validateDrillCase(drillCase: SocraticDrillCase, pathway: String = "socratic_drill"): ClinicalCorrectnessReport {
        val audits = buildList {
            drillCase.distractorDetails.forEach { d ->
                val v = if (d.letter.equals(drillCase.correctOption, true)) "CORRECT" else "DISTRACTOR"
                add(OptionAuditVerdictInput(d.letter, v, "${d.whyWrongHere} ${d.whenCorrect}".trim()))
            }
        }
        return validateMcq(
            stem = drillCase.stem,
            questionLeadIn = drillCase.effectiveLeadIn(),
            declaredIntent = drillCase.questionIntent,
            options = drillCase.options.map { it.letter to it.text },
            correctOption = drillCase.correctOption,
            explanationText = "${drillCase.diagnosisAndMechanism}. ${drillCase.threeWayDiscrimination}. ${drillCase.pearl}",
            doseText = drillCase.doseAndMonitoring,
            optionAudits = audits,
            declaredCertainty = drillCase.clinicalCertainty,
            provenance = drillCase.evidenceProvenance,
            pathway = pathway,
            reasoningLevel = drillCase.reasoningLevel,
            hints = drillCase.socraticHints
        )
    }

    fun validateCaseAnalysis(
        caseInput: String,
        severityText: String,
        managementText: String,
        fullOutputText: String,
        provenance: AiEvidenceProvenance? = null,
        pathway: String = "case_analysis",
        differentialText: String = ""
    ): ClinicalCorrectnessReport {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val reliableExternal = hasReliableExternalSupport(provenance)

        val missingAssess = validateMissingVariablesAndSeverity(
            inputText = caseInput,
            outputText = "$severityText\n$managementText\n$fullOutputText"
        )
        if (missingAssess.blockedFormalScores.isNotEmpty()) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.SEVERITY,
                    severity = ValidationSeverity.CRITICAL,
                    code = "UNGROUNDED_FORMAL_SCORE",
                    summaryLabel = "Missing information",
                    detail = "Formal score(s) ${missingAssess.blockedFormalScores.joinToString(", ")} stated despite missing required variable(s): ${missingAssess.missingVariables.joinToString(", ")}."
                )
            )
        } else if (missingAssess.missingVariables.isNotEmpty()) {
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.MISSING_VARIABLES,
                    severity = ValidationSeverity.WARNING,
                    code = "MISSING_ESSENTIAL_VARIABLES",
                    summaryLabel = "Missing information",
                    detail = "Missing essential variable(s) from input: ${missingAssess.missingVariables.joinToString(", ")}."
                )
            )
        }

        val medFindings = validateMedicationRecommendations(
            contextText = caseInput,
            recommendationText = managementText,
            hasReliableExternalEvidence = reliableExternal
        )
        medFindings.forEach { mf ->
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.MEDICATION,
                    severity = mf.severity,
                    code = mf.issueCode,
                    summaryLabel = "Medication dose requires verification",
                    detail = mf.detail
                )
            )
        }

        val prop = validateDiagnosticProportionalityAndTb(
            clinicalContext = caseInput,
            outputText = fullOutputText
        )
        if (prop.overclaimDetected) {
            findings.add(
                ClinicalValidationFinding(
                    category = if (prop.isTbAfbSmearOnlyCaveat) ValidationCategory.TB_CONFIRMATION else ValidationCategory.DIAGNOSIS_PROPORTIONALITY,
                    severity = ValidationSeverity.CRITICAL,
                    code = if (prop.isTbAfbSmearOnlyCaveat) "TB_AFB_SMEAR_NOT_DEFINITIVE" else "DIAGNOSTIC_OVERCLAIM",
                    summaryLabel = "Diagnostic certainty review",
                    detail = prop.detail
                )
            )
        }

        // Step 8 Case Analysis quality, stability, differential ranking, exclusion overclaim & contradiction checks
        findings.addAll(
            CaseAnalysisQualityEngine.auditCaseAnalysisText(
                caseInput = caseInput,
                severityText = severityText,
                managementText = managementText,
                fullOutputText = fullOutputText
            )
        )
        if (differentialText.isNotBlank()) {
            findings.addAll(CaseAnalysisQualityEngine.detectDifferentialQuality(differentialText))
        }

        val (status, chips) = resolveOverallStatus(
            findings = findings,
            answerKeyMismatchDetected = false,
            claimSummary = provenance?.claimVerificationSummary,
            guidelineConflicts = provenance?.guidelineConflicts.orEmpty(),
            usedFallbackModel = provenance?.usedFallbackModel ?: false,
            hasExternalReferences = (provenance?.externalReferences?.isNotEmpty() == true) ||
                (provenance?.externalSources?.isNotEmpty() == true) ||
                (provenance?.librarySupported == true),
            retrievalUnavailable = provenance?.externalRetrievalUnavailable ?: false,
            snippetOnly = provenance?.snippetOnlyWarning ?: false
        )

        return ClinicalCorrectnessReport(
            status = status,
            summaryChips = chips,
            findings = findings.distinctBy { "${it.code}:${it.detail}" },
            medicationFindings = medFindings,
            missingVariables = missingAssess,
            diagnosticProportionality = prop,
            answerKeyMismatchDetected = false,
            clinicianReviewRequired = true,
            pathway = pathway
        )
    }

    /**
     * Validates conversational pathways (Socratic Mentor Chat, Library Ask).
     * Intentionally skips MCQ answer-key and distractor checks.
     */
    fun validateConversationalReply(
        userPrompt: String,
        replyText: String,
        provenance: AiEvidenceProvenance? = null,
        pathway: String = "chat"
    ): ClinicalCorrectnessReport {
        val findings = mutableListOf<ClinicalValidationFinding>()
        val reliableExternal = hasReliableExternalSupport(provenance)

        val medFindings = validateMedicationRecommendations(
            contextText = userPrompt,
            recommendationText = replyText,
            hasReliableExternalEvidence = reliableExternal
        )
        medFindings.forEach { mf ->
            findings.add(
                ClinicalValidationFinding(
                    category = ValidationCategory.MEDICATION,
                    severity = mf.severity,
                    code = mf.issueCode,
                    summaryLabel = "Medication dose requires verification",
                    detail = mf.detail
                )
            )
        }

        val prop = validateDiagnosticProportionalityAndTb(
            clinicalContext = userPrompt,
            outputText = replyText
        )
        if (prop.overclaimDetected) {
            findings.add(
                ClinicalValidationFinding(
                    category = if (prop.isTbAfbSmearOnlyCaveat) ValidationCategory.TB_CONFIRMATION else ValidationCategory.DIAGNOSIS_PROPORTIONALITY,
                    severity = ValidationSeverity.CRITICAL,
                    code = if (prop.isTbAfbSmearOnlyCaveat) "TB_AFB_SMEAR_NOT_DEFINITIVE" else "DIAGNOSTIC_OVERCLAIM",
                    summaryLabel = "Diagnostic certainty review",
                    detail = prop.detail
                )
            )
        }

        // Only check formal score overclaims in chat if a formal score is actually emitted
        var missingAssess: MissingVariablesAssessment? = null
        if (FORMAL_SCORE_REGEX.containsMatchIn(replyText)) {
            missingAssess = validateMissingVariablesAndSeverity(userPrompt, replyText)
            if (missingAssess.blockedFormalScores.isNotEmpty()) {
                findings.add(
                    ClinicalValidationFinding(
                        category = ValidationCategory.SEVERITY,
                        severity = ValidationSeverity.WARNING,
                        code = "UNGROUNDED_FORMAL_SCORE",
                        summaryLabel = "Missing information",
                        detail = "Formal score(s) ${missingAssess.blockedFormalScores.joinToString(", ")} mentioned without complete input variables (${missingAssess.missingVariables.joinToString(", ")})."
                    )
                )
            }
        }

        val (status, chips) = resolveOverallStatus(
            findings = findings,
            answerKeyMismatchDetected = false,
            claimSummary = provenance?.claimVerificationSummary,
            guidelineConflicts = provenance?.guidelineConflicts.orEmpty(),
            usedFallbackModel = provenance?.usedFallbackModel ?: false,
            hasExternalReferences = (provenance?.externalReferences?.isNotEmpty() == true) ||
                (provenance?.externalSources?.isNotEmpty() == true) ||
                (provenance?.librarySupported == true),
            retrievalUnavailable = provenance?.externalRetrievalUnavailable ?: false,
            snippetOnly = provenance?.snippetOnlyWarning ?: false
        )

        return ClinicalCorrectnessReport(
            status = status,
            summaryChips = chips,
            findings = findings.distinctBy { "${it.code}:${it.detail}" },
            medicationFindings = medFindings,
            missingVariables = missingAssess,
            diagnosticProportionality = prop,
            answerKeyMismatchDetected = false,
            clinicianReviewRequired = status != ClinicalValidationStatus.EVIDENCE_SUPPORTED || findings.isNotEmpty(),
            pathway = pathway
        )
    }

    private fun hasReliableExternalSupport(provenance: AiEvidenceProvenance?): Boolean {
        if (provenance == null || provenance.usedFallbackModel) return false
        return provenance.externalReferences.any { ref ->
            ref.authenticityStatus == EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE &&
                (ref.accessLevel.isFullText || ref.accessLevel == EvidenceAccessLevel.ABSTRACT_ONLY) &&
                !ref.freshnessStatus.isSupersededLike
        }
    }

    private fun significantTokens(raw: String): Set<String> {
        return NON_ALPHA_REGEX.replace(raw.lowercase(Locale.US), " ")
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
    }
}
