package com.example.data.model

import java.util.Calendar

enum class PlannerExamTarget(val label: String) {
    ERMP_2027("ERMP 2027"),
    USMLE_STEP_2_CK("USMLE Step 2 CK"),
    STEP_3("Step 3"),
    NEET_PG("NEET-PG")
}

enum class WeekdaySlot(val calendarDay: Int, val shortLabel: String, val fullLabel: String) {
    MON(Calendar.MONDAY, "Mon", "Monday"),
    TUE(Calendar.TUESDAY, "Tue", "Tuesday"),
    WED(Calendar.WEDNESDAY, "Wed", "Wednesday"),
    THU(Calendar.THURSDAY, "Thu", "Thursday"),
    FRI(Calendar.FRIDAY, "Fri", "Friday"),
    SAT(Calendar.SATURDAY, "Sat", "Saturday"),
    SUN(Calendar.SUNDAY, "Sun", "Sunday");

    companion object {
        fun today(): WeekdaySlot {
            val day = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
            return entries.firstOrNull { it.calendarDay == day } ?: MON
        }
    }
}

data class SubjectDailyGoal(
    val enabled: Boolean = true,
    val questionsGoal: Int = 10,
    val ankiCardsGoal: Int = 15
)

data class StudyPlannerState(
    val examTarget: PlannerExamTarget = PlannerExamTarget.ERMP_2027,
    val examDateMillis: Long = defaultExamDateMillis(),
    val weeklySchedule: Map<Int, Map<String, SubjectDailyGoal>> = defaultWeeklySchedule(),
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 20,
    val reminderMinute: Int = 0
) {
    companion object {
        fun defaultExamDateMillis(): Long {
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 90)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }

        fun defaultWeeklySchedule(): Map<Int, Map<String, SubjectDailyGoal>> {
            val rotation = mapOf(
                Calendar.MONDAY to setOf(SubjectTrack.INTERNAL_MEDICINE.id, SubjectTrack.SURGERY.id),
                Calendar.TUESDAY to setOf(SubjectTrack.GYNOBS.id, SubjectTrack.PEDIATRICS.id),
                Calendar.WEDNESDAY to setOf(SubjectTrack.INTERNAL_MEDICINE.id, SubjectTrack.ETHICS.id, SubjectTrack.PSYCHIATRY.id),
                Calendar.THURSDAY to setOf(SubjectTrack.SURGERY.id, SubjectTrack.DERMATOLOGY.id, SubjectTrack.ENT.id),
                Calendar.FRIDAY to setOf(SubjectTrack.OPHTHALMOLOGY.id, SubjectTrack.PEDIATRICS.id, SubjectTrack.MISCELLANEOUS.id),
                Calendar.SATURDAY to setOf(SubjectTrack.INTERNAL_MEDICINE.id, SubjectTrack.GYNOBS.id, SubjectTrack.MISCELLANEOUS.id),
                Calendar.SUNDAY to SubjectTrack.entries.map { it.id }.toSet()
            )
            return WeekdaySlot.entries.associate { slot ->
                val activeIds = rotation[slot.calendarDay].orEmpty()
                slot.calendarDay to SubjectTrack.entries.associate { subject ->
                    val isEnabled = subject.id in activeIds
                    val defaultQ = if (slot == WeekdaySlot.SUN) 5 else 15
                    val defaultAnki = if (slot == WeekdaySlot.SUN) 10 else 20
                    subject.id to SubjectDailyGoal(
                        enabled = isEnabled,
                        questionsGoal = defaultQ,
                        ankiCardsGoal = defaultAnki
                    )
                }
            }
        }
    }
}

enum class ResourceCategory(val label: String) {
    GUIDELINES("Guidelines"),
    REFERENCE("Reference"),
    SUBSCRIPTION_TOOLS("Subscription Tools"),
    COMMUNITY("Community")
}

data class HubResourceItem(
    val id: String,
    val title: String,
    val category: ResourceCategory,
    val subtitle: String,
    val url: String,
    val requiresLogin: Boolean = false
)

object ResourceHubCatalog {
    val notebookLmIds: List<String> = listOf(
        "01_IM_Cardio_Pulm_CritCare_Neuro",
        "02_IM_Infectious_Diseases",
        "03_IM_Nephro_Endo_Rheum",
        "04_IM_GI_Heme_Onc",
        "05_Surgery",
        "06_Pediatrics",
        "07_Obstetrics_and_Gynecology",
        "08_Pharmacology",
        "09_Pathology_and_Microbiology",
        "10_Radiology_and_Anesthesia",
        "11_Ortho_ENT_Ophthalmology",
        "12_Dermatology_and_Psychiatry",
        "13_PSM_Forensic_and_Basic_Sciences"
    )

    val items: List<HubResourceItem> = listOf(
        // Guidelines
        HubResourceItem("g_who", "WHO", ResourceCategory.GUIDELINES, "WHO consolidated clinical guidelines & EML", "https://www.who.int/publications/guidelines"),
        HubResourceItem("g_acc_aha", "ACC/AHA", ResourceCategory.GUIDELINES, "ACC/AHA cardiovascular & stroke guidelines", "https://www.acc.org/guidelines"),
        HubResourceItem("g_idsa", "IDSA", ResourceCategory.GUIDELINES, "Infectious Diseases Society of America guidelines", "https://www.idsociety.org/practice-guideline/practice-guidelines/"),
        HubResourceItem("g_kdigo", "KDIGO", ResourceCategory.GUIDELINES, "Kidney Disease Improving Global Outcomes", "https://kdigo.org/guidelines/"),
        HubResourceItem("g_ada", "ADA", ResourceCategory.GUIDELINES, "American Diabetes Association Standards of Care", "https://diabetesjournals.org/care"),
        HubResourceItem("g_gold", "GOLD", ResourceCategory.GUIDELINES, "Global Initiative for Chronic Obstructive Lung Disease", "https://goldcopd.org/"),
        HubResourceItem("g_gina", "GINA", ResourceCategory.GUIDELINES, "Global Initiative for Asthma strategy & pocket guide", "https://ginasthma.org/"),
        HubResourceItem("g_acog", "ACOG", ResourceCategory.GUIDELINES, "ACOG OB/GYN clinical practice guidance", "https://www.acog.org/clinical"),
        HubResourceItem("g_atls", "ATLS", ResourceCategory.GUIDELINES, "ACS Advanced Trauma Life Support resources", "https://www.facs.org/quality-programs/trauma/education/advanced-trauma-life-support/"),
        HubResourceItem("g_ethiopian_stg", "Ethiopian STG (EFDA/IPHCE)", ResourceCategory.GUIDELINES, "Ethiopian Standard Treatment Guidelines portal", "https://www.efda.gov.et/"),

        // Reference
        HubResourceItem("r_statpearls", "StatPearls (NCBI Bookshelf)", ResourceCategory.REFERENCE, "Peer-reviewed open-access clinical monographs", "https://www.ncbi.nlm.nih.gov/books/NBK430685/"),
        HubResourceItem("r_pubmed", "PubMed", ResourceCategory.REFERENCE, "Biomedical literature & clinical trials index", "https://pubmed.ncbi.nlm.nih.gov/"),
        HubResourceItem("r_mdcalc", "MDCalc", ResourceCategory.REFERENCE, "Clinical risk scores, equations & calculators", "https://www.mdcalc.com/"),
        HubResourceItem("r_medscape", "Medscape", ResourceCategory.REFERENCE, "Drug monographs, dosing & disease summaries", "https://reference.medscape.com/"),
        HubResourceItem("r_geeky_medics", "Geeky Medics", ResourceCategory.REFERENCE, "OSCE guides, clinical skills & stations", "https://geekymedics.com/"),
        HubResourceItem("r_teachmemedicine", "TeachMeMedicine", ResourceCategory.REFERENCE, "Structured internal medicine learning portal", "https://teachmemedicine.org/"),
        HubResourceItem("r_wikem", "WikEM", ResourceCategory.REFERENCE, "Open-access emergency medicine reference", "https://www.wikem.org/"),
        HubResourceItem("r_perplexity", "Perplexity", ResourceCategory.REFERENCE, "AI-assisted citation search & rapid lookup", "https://www.perplexity.ai/"),

        // Subscription tools ("Requires your login")
        HubResourceItem("s_uptodate", "UpToDate", ResourceCategory.SUBSCRIPTION_TOOLS, "Evidence-based point-of-care clinical resource", "https://www.uptodate.com/", requiresLogin = true),
        HubResourceItem("s_amboss", "AMBOSS", ResourceCategory.SUBSCRIPTION_TOOLS, "Medical knowledge library & QBank portal", "https://www.amboss.com/", requiresLogin = true),
        HubResourceItem("s_openevidence", "OpenEvidence", ResourceCategory.SUBSCRIPTION_TOOLS, "Medical literature synthesis for clinicians", "https://www.openevidence.com/", requiresLogin = true),
        HubResourceItem("s_notebooklm", "NotebookLM", ResourceCategory.SUBSCRIPTION_TOOLS, "Your grounded personal study notebooks", "https://notebooklm.google.com/", requiresLogin = true),

        // Community
        HubResourceItem("c_step2", "r/Step2", ResourceCategory.COMMUNITY, "USMLE Step 2 CK exam discussions & experiences", "https://www.reddit.com/r/Step2/"),
        HubResourceItem("c_step3", "r/Step3", ResourceCategory.COMMUNITY, "USMLE Step 3 & CCS case discussions", "https://www.reddit.com/r/Step3/"),
        HubResourceItem("c_indianmedschool", "r/indianmedschool", ResourceCategory.COMMUNITY, "NEET-PG, INI-CET & residency preparation forum", "https://www.reddit.com/r/indianmedschool/")
    )
}
