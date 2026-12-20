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

data class NextPlannerTask(
    val slot: WeekdaySlot,
    val isToday: Boolean,
    val subject: SubjectTrack,
    val questionsGoal: Int,
    val ankiCardsGoal: Int,
    val daysUntilExam: Long
)

data class StudyPlannerState(
    val examTarget: PlannerExamTarget = PlannerExamTarget.ERMP_2027,
    val examDateMillis: Long = defaultExamDateMillis(),
    val isExamDateSet: Boolean = false,
    val weeklySchedule: Map<Int, Map<String, SubjectDailyGoal>> = defaultWeeklySchedule(),
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 20,
    val reminderMinute: Int = 0
) {
    fun computeNextTask(
        subjectRemainingQuestions: Map<String, Int> = emptyMap(),
        subjectDueAnkiCards: Map<String, Int> = emptyMap(),
        todaySlot: WeekdaySlot = WeekdaySlot.today(),
        nowUtcTodayMillis: Long = utcTodayStartMillis()
    ): NextPlannerTask? {
        if (!isExamDateSet) return null
        val diffMillis = examDateMillis - nowUtcTodayMillis
        val daysUntilExam = java.util.concurrent.TimeUnit.MILLISECONDS.toDays(diffMillis)
        val slots = WeekdaySlot.entries
        val startIndex = slots.indexOf(todaySlot).coerceAtLeast(0)

        for (offset in slots.indices) {
            val slot = slots[(startIndex + offset) % slots.size]
            val daySchedule = weeklySchedule[slot.calendarDay].orEmpty()
            val activeSubjects = SubjectTrack.entries.mapNotNull { subject ->
                val goal = daySchedule[subject.id]
                if (goal != null && goal.enabled && (goal.questionsGoal > 0 || goal.ankiCardsGoal > 0)) {
                    subject to goal
                } else {
                    null
                }
            }
            if (activeSubjects.isNotEmpty()) {
                val chosen = if (offset == 0) {
                    activeSubjects.firstOrNull { (subject, _) ->
                        (subjectRemainingQuestions[subject.id] ?: 0) > 0 ||
                            (subjectDueAnkiCards[subject.id] ?: 0) > 0
                    } ?: activeSubjects.first()
                } else {
                    activeSubjects.first()
                }
                return NextPlannerTask(
                    slot = slot,
                    isToday = offset == 0,
                    subject = chosen.first,
                    questionsGoal = chosen.second.questionsGoal,
                    ankiCardsGoal = chosen.second.ankiCardsGoal,
                    daysUntilExam = daysUntilExam
                )
            }
        }
        return null
    }

    companion object {
        fun utcTodayStartMillis(): Long {
            val localToday = Calendar.getInstance()
            val utcToday = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                set(
                    localToday.get(Calendar.YEAR),
                    localToday.get(Calendar.MONTH),
                    localToday.get(Calendar.DAY_OF_MONTH),
                    0,
                    0,
                    0
                )
                set(Calendar.MILLISECOND, 0)
            }
            return utcToday.timeInMillis
        }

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
    REFERENCES("References"),
    QUESTION_BANKS("Question banks"),
    AI_STUDY_TOOLS("AI study tools"),
    WORKSPACE_AND_MEDIA("Workspace and media"),
    SUBSCRIPTION_TOOLS("Subscription tools"),
    COMMUNITY("Community"),
    OTHER_TOOLS("Other tools")
}

data class HubResourceItem(
    val id: String,
    val title: String,
    val category: ResourceCategory,
    val subtitle: String,
    val url: String,
    val requiresLogin: Boolean = false,
    val usesGoogleSignIn: Boolean = false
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

    val homeCategories: List<ResourceCategory> = listOf(
        ResourceCategory.GUIDELINES,
        ResourceCategory.REFERENCES,
        ResourceCategory.QUESTION_BANKS,
        ResourceCategory.AI_STUDY_TOOLS,
        ResourceCategory.WORKSPACE_AND_MEDIA,
        ResourceCategory.SUBSCRIPTION_TOOLS
    )

    private val rawItems: List<HubResourceItem> = listOf(
        // Resource Hub guidelines (10) + Guidelines additions (3)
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
        HubResourceItem("g_esc", "ESC Guidelines", ResourceCategory.GUIDELINES, "European Society of Cardiology clinical guidelines", "https://www.escardio.org/Guidelines"),
        HubResourceItem("g_cdc", "CDC", ResourceCategory.GUIDELINES, "CDC clinical guidance & public health references", "https://www.cdc.gov"),
        HubResourceItem("g_fmhaca", "FMHACA / EFDA", ResourceCategory.GUIDELINES, "Ethiopian regulatory & treatment guideline archive", "https://www.fmhaca.gov.et"),

        // Resource Hub references (8) + References addition (1)
        HubResourceItem("r_statpearls", "StatPearls (NCBI Bookshelf)", ResourceCategory.REFERENCES, "Peer-reviewed open-access clinical monographs", "https://www.ncbi.nlm.nih.gov/books/NBK430685/"),
        HubResourceItem("r_pubmed", "PubMed", ResourceCategory.REFERENCES, "Biomedical literature & clinical trials index", "https://pubmed.ncbi.nlm.nih.gov/"),
        HubResourceItem("r_mdcalc", "MDCalc", ResourceCategory.REFERENCES, "Clinical risk scores, equations & calculators", "https://www.mdcalc.com/"),
        HubResourceItem("r_medscape", "Medscape", ResourceCategory.REFERENCES, "Drug monographs, dosing & disease summaries", "https://reference.medscape.com/"),
        HubResourceItem("r_geeky_medics", "Geeky Medics", ResourceCategory.REFERENCES, "OSCE guides, clinical skills & stations", "https://geekymedics.com/"),
        HubResourceItem("r_teachmemedicine", "TeachMeMedicine", ResourceCategory.REFERENCES, "Structured internal medicine learning portal", "https://teachmemedicine.org/"),
        HubResourceItem("r_wikem", "WikEM", ResourceCategory.REFERENCES, "Open-access emergency medicine reference", "https://www.wikem.org/"),
        HubResourceItem("r_perplexity", "Perplexity", ResourceCategory.REFERENCES, "AI-assisted citation search & rapid lookup", "https://www.perplexity.ai/"),
        HubResourceItem("r_ncbi_books", "NCBI Bookshelf", ResourceCategory.REFERENCES, "Free online medical textbooks & reference manuals", "https://www.ncbi.nlm.nih.gov/books/"),

        // Subscription tools (3 — OpenEvidence excluded)
        HubResourceItem("s_uptodate", "UpToDate", ResourceCategory.SUBSCRIPTION_TOOLS, "Evidence-based point-of-care clinical resource", "https://www.uptodate.com/", requiresLogin = true),
        HubResourceItem("s_amboss", "AMBOSS", ResourceCategory.SUBSCRIPTION_TOOLS, "Medical knowledge library & QBank portal", "https://www.amboss.com/", requiresLogin = true),
        HubResourceItem("s_notebooklm", "NotebookLM", ResourceCategory.SUBSCRIPTION_TOOLS, "Your grounded personal study notebooks", "https://notebooklm.google.com/", requiresLogin = true, usesGoogleSignIn = true),
        HubResourceItem("s_neus_medical", "Neus Medical", ResourceCategory.SUBSCRIPTION_TOOLS, "Subscription medical learning portal", "https://www.neusmedical.com", requiresLogin = true),

        // Community (3)
        HubResourceItem("c_step2", "r/Step2", ResourceCategory.COMMUNITY, "USMLE Step 2 CK exam discussions & experiences", "https://www.reddit.com/r/Step2/"),
        HubResourceItem("c_step3", "r/Step3", ResourceCategory.COMMUNITY, "USMLE Step 3 & CCS case discussions", "https://www.reddit.com/r/Step3/"),
        HubResourceItem("c_indianmedschool", "r/indianmedschool", ResourceCategory.COMMUNITY, "NEET-PG, INI-CET & residency preparation forum", "https://www.reddit.com/r/indianmedschool/"),

        // Question banks and practice (4)
        HubResourceItem("q_usmle", "USMLE", ResourceCategory.QUESTION_BANKS, "Official USMLE exam bulletin & practice materials", "https://www.usmle.org"),
        HubResourceItem("q_medbullets", "Medbullets Step 2", ResourceCategory.QUESTION_BANKS, "Step 2 CK question bank & high-yield topics", "https://step2.medbullets.com"),
        HubResourceItem("q_natboard", "NBEMS (NEET-PG)", ResourceCategory.QUESTION_BANKS, "National Board of Examinations medical portal", "https://natboard.edu.in"),
        HubResourceItem("q_ankiweb", "AnkiWeb", ResourceCategory.QUESTION_BANKS, "Spaced repetition deck sync & web flashcards", "https://ankiweb.net"),

        // AI study tools (5)
        HubResourceItem("a_ai_studio", "Google AI Studio", ResourceCategory.AI_STUDY_TOOLS, "Prompting & study workflow workspace", "https://aistudio.google.com", usesGoogleSignIn = true),
        HubResourceItem("a_claude", "Claude", ResourceCategory.AI_STUDY_TOOLS, "Long-context reasoning & study assistant", "https://claude.ai"),
        HubResourceItem("a_gemini", "Gemini", ResourceCategory.AI_STUDY_TOOLS, "Conversational AI research & study companion", "https://gemini.google.com", usesGoogleSignIn = true),
        HubResourceItem("a_chatgpt", "ChatGPT", ResourceCategory.AI_STUDY_TOOLS, "Interactive study explanations & case review", "https://chatgpt.com"),
        HubResourceItem("a_huggingchat", "HuggingChat", ResourceCategory.AI_STUDY_TOOLS, "Open-model conversational chat workspace", "https://huggingface.co/chat"),

        // Workspace and media (7)
        HubResourceItem("w_drive", "Google Drive", ResourceCategory.WORKSPACE_AND_MEDIA, "Cloud folders for personal study notes & files", "https://drive.google.com", usesGoogleSignIn = true),
        HubResourceItem("w_docs", "Google Docs", ResourceCategory.WORKSPACE_AND_MEDIA, "Collaborative clinical notes & study summaries", "https://docs.google.com", usesGoogleSignIn = true),
        HubResourceItem("w_sheets", "Google Sheets", ResourceCategory.WORKSPACE_AND_MEDIA, "Study trackers, score logs & schedules", "https://sheets.google.com", usesGoogleSignIn = true),
        HubResourceItem("w_telegram", "Telegram Web", ResourceCategory.WORKSPACE_AND_MEDIA, "Resident study groups & peer channels", "https://web.telegram.org/k/"),
        HubResourceItem("w_youtube", "YouTube", ResourceCategory.WORKSPACE_AND_MEDIA, "Medical lecture playlists & procedural videos", "https://www.youtube.com", usesGoogleSignIn = true),
        HubResourceItem("w_pdf24", "PDF24 Tools", ResourceCategory.WORKSPACE_AND_MEDIA, "Browser-based PDF split, merge & compress tools", "https://tools.pdf24.org"),
        HubResourceItem("w_chrome_store", "Chrome Web Store", ResourceCategory.WORKSPACE_AND_MEDIA, "Study & PDF productivity browser extensions", "https://chromewebstore.google.com"),

        // Other tools (4)
        HubResourceItem("o_transcriptflow", "TranscriptFlow", ResourceCategory.OTHER_TOOLS, "Video & lecture transcript extraction helper", "https://transcriptflow.io/"),
        HubResourceItem("o_nbme_stpf3", "NBME Step 3 Orientation", ResourceCategory.OTHER_TOOLS, "Official USMLE Step 3 sample exam interface", "https://orientation.nbme.org/Launch/USMLE/STPF3"),
        HubResourceItem("o_medchat", "MedChat AI", ResourceCategory.OTHER_TOOLS, "Clinical question & study chat portal", "https://medchat.ai/"),
        HubResourceItem("o_cognicards", "CogniCards", ResourceCategory.OTHER_TOOLS, "Web-based medical flashcard study workspace", "https://app.cogni.cards/#/")
    )

    val items: List<HubResourceItem> = run {
        val seenUrls = HashSet<String>()
        rawItems.filter { item ->
            seenUrls.add(item.url.trim().lowercase())
        }
    }
}
