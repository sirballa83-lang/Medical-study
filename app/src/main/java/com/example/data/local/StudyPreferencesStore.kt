package com.example.data.local

import android.content.Context
import com.example.data.model.AnkiDeckSourceFormat
import com.example.data.model.IncompleteLibraryImportCheckpoint
import com.example.data.model.LabUnitSystem
import com.example.data.model.PlannerExamTarget
import com.example.data.model.ResourceHubCatalog
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectDailyGoal
import com.example.data.model.SubjectTrack
import com.example.data.model.WeekdaySlot
import com.example.srs.ReviewSchedulerMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS_STUDY_FEATURES = "med_mastery_study_features"
private const val KEY_PLANNER_TARGET = "planner_exam_target"
private const val KEY_PLANNER_EXAM_DATE = "planner_exam_date_millis"
private const val KEY_PLANNER_EXAM_DATE_SET = "planner_exam_date_set"
private const val KEY_PLANNER_SCHEDULE_JSON = "planner_weekly_schedule_json"
private const val KEY_PLANNER_REMINDER_ENABLED = "planner_reminder_enabled"
private const val KEY_PLANNER_REMINDER_HOUR = "planner_reminder_hour"
private const val KEY_PLANNER_REMINDER_MINUTE = "planner_reminder_minute"
private const val KEY_READ_RESOURCE_IDS = "resource_hub_read_ids"
private const val KEY_NOTEBOOKLM_LINKS_JSON = "resource_hub_notebooklm_links_json"
private const val KEY_VERIFIED_ITEM_KEYS = "ai_verified_item_keys"
private const val KEY_LAST_IMPORT_REMOVAL_TOTAL = "last_imported_removal_total"
private const val KEY_LAST_IMPORT_REMOVAL_NOTES = "last_imported_removal_notes"
private const val KEY_LAST_IMPORT_REMOVAL_CARDS = "last_imported_removal_cards"
private const val KEY_LAST_IMPORT_REMOVAL_AT = "last_imported_removal_at"
private const val KEY_LAST_IMPORT_REMOVAL_CLOUD = "last_imported_removal_cloud"
private const val KEY_LAST_IMPORT_REMOVAL_ERROR = "last_imported_removal_error"
private const val KEY_INCOMPLETE_LIBRARY_IMPORT_JSON = "incomplete_library_import_json"
private const val KEY_INCOMPLETE_PDF_CONVERSION_JSON = "incomplete_pdf_conversion_json"
private const val KEY_INCOMPLETE_ANKI_IMPORT_JSON = "incomplete_anki_import_json"
private const val KEY_REVIEW_SCHEDULER_MODE = "review_scheduler_mode"
private const val KEY_LAB_UNIT_SYSTEM = "lab_unit_system"
private const val KEY_ANKI_IMPORTED_DECK_RECORDS_JSON = "anki_imported_deck_records_json"
private const val KEY_QBANK_MCQ_BUNDLE_VERSION = "qbank_mcq_bundle_version"
private const val KEY_QBANK_MCQ_SKIPPED_COUNT = "qbank_mcq_skipped_count"
private const val KEY_QBANK_MCQ_FILES_COUNT = "qbank_mcq_files_count"
private const val KEY_QBANK_MCQ_ADDED_COUNT = "qbank_mcq_added_count"
private const val KEY_OPEN_IN_BROWSER_ON_FAILURE = "open_in_browser_on_failure"

data class AnkiImportedDeckRecord(
    val deckSlug: String,
    val deckName: String,
    val sourceFormat: AnkiDeckSourceFormat,
    val hasClozeCards: Boolean = false,
    val hasBasicCards: Boolean = false,
    val cardCount: Int = 0,
    val importedAtMillis: Long = System.currentTimeMillis()
) {
    val noteTypeBadge: String
        get() = when {
            hasClozeCards && hasBasicCards -> "CLOZE & BASIC"
            hasClozeCards -> "CLOZE"
            hasBasicCards -> "BASIC"
            else -> "CARDS"
        }

    val fullSourceBadge: String
        get() = "${sourceFormat.label} · $noteTypeBadge"
}

data class ImportedKnowledgeRemovalRecord(
    val totalRemoved: Int,
    val notesRemoved: Int,
    val cardsRemoved: Int,
    val removedAtMillis: Long,
    val cloudDeleted: Boolean,
    val cloudErrorMessage: String? = null
)

object AiVerificationKeys {
    fun vignette(vignetteId: String): String = "vig_$vignetteId"
    fun ankiCard(cardId: String): String = "anki_$cardId"
    fun note(noteId: String): String = "note_$noteId"
    fun tutorReply(modeLabel: String, content: String): String =
        "tutor_${modeLabel.hashCode()}_${content.hashCode()}"
}

class StudyPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_STUDY_FEATURES,
        Context.MODE_PRIVATE
    )

    private val _plannerState = MutableStateFlow(loadPlannerState())
    val plannerState: StateFlow<StudyPlannerState> = _plannerState.asStateFlow()

    private val _readResourceIds = MutableStateFlow(loadReadResourceIds())
    val readResourceIds: StateFlow<Set<String>> = _readResourceIds.asStateFlow()

    private val _notebookLmLinks = MutableStateFlow(loadNotebookLmLinks())
    val notebookLmLinks: StateFlow<Map<String, String>> = _notebookLmLinks.asStateFlow()

    private val _verifiedItemKeys = MutableStateFlow(loadVerifiedItemKeys())
    val verifiedItemKeys: StateFlow<Set<String>> = _verifiedItemKeys.asStateFlow()

    private val _lastImportedRemoval = MutableStateFlow(loadLastImportedRemoval())
    val lastImportedRemoval: StateFlow<ImportedKnowledgeRemovalRecord?> = _lastImportedRemoval.asStateFlow()

    private val _reviewSchedulerMode = MutableStateFlow(loadReviewSchedulerMode())
    val reviewSchedulerMode: StateFlow<ReviewSchedulerMode> = _reviewSchedulerMode.asStateFlow()

    private val _labUnitSystem = MutableStateFlow(loadLabUnitSystem())
    val labUnitSystem: StateFlow<LabUnitSystem> = _labUnitSystem.asStateFlow()

    private val _importedDeckRecords = MutableStateFlow(AnkiImportedDeckRecordPrefs.load(prefs))
    val importedDeckRecords: StateFlow<Map<String, AnkiImportedDeckRecord>> = _importedDeckRecords.asStateFlow()

    private val _qbankMcqSkippedCount = MutableStateFlow(loadQBankMcqSkippedCount())
    val qbankMcqSkippedCount: StateFlow<Int> = _qbankMcqSkippedCount.asStateFlow()

    private val _openInBrowserOnFailure = MutableStateFlow(loadOpenInBrowserOnFailure())
    val openInBrowserOnFailure: StateFlow<Boolean> = _openInBrowserOnFailure.asStateFlow()

    fun setExamTarget(target: PlannerExamTarget) {
        prefs.edit().putString(KEY_PLANNER_TARGET, target.name).apply()
        _plannerState.value = _plannerState.value.copy(examTarget = target)
    }

    fun setExamDateMillis(millis: Long) {
        prefs.edit()
            .putLong(KEY_PLANNER_EXAM_DATE, millis)
            .putBoolean(KEY_PLANNER_EXAM_DATE_SET, true)
            .apply()
        _plannerState.value = _plannerState.value.copy(
            examDateMillis = millis,
            isExamDateSet = true
        )
    }

    fun updateSubjectDailyGoal(
        calendarDay: Int,
        subjectTrackId: String,
        goal: SubjectDailyGoal
    ) {
        val sanitized = goal.copy(
            questionsGoal = goal.questionsGoal.coerceIn(0, 300),
            ankiCardsGoal = goal.ankiCardsGoal.coerceIn(0, 500)
        )
        val currentSchedule = _plannerState.value.weeklySchedule.toMutableMap()
        val dayMap = (currentSchedule[calendarDay] ?: emptyMap()).toMutableMap()
        dayMap[subjectTrackId] = sanitized
        currentSchedule[calendarDay] = dayMap
        saveScheduleJson(currentSchedule)
        _plannerState.value = _plannerState.value.copy(weeklySchedule = currentSchedule)
    }

    fun setReminderSettings(enabled: Boolean, hour: Int, minute: Int) {
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMinute = minute.coerceIn(0, 59)
        prefs.edit()
            .putBoolean(KEY_PLANNER_REMINDER_ENABLED, enabled)
            .putInt(KEY_PLANNER_REMINDER_HOUR, clampedHour)
            .putInt(KEY_PLANNER_REMINDER_MINUTE, clampedMinute)
            .apply()
        _plannerState.value = _plannerState.value.copy(
            reminderEnabled = enabled,
            reminderHour = clampedHour,
            reminderMinute = clampedMinute
        )
    }

    fun setResourceRead(resourceId: String, isRead: Boolean) {
        val next = _readResourceIds.value.toMutableSet()
        if (isRead) next.add(resourceId) else next.remove(resourceId)
        val immutable = next.toSet()
        prefs.edit().putStringSet(KEY_READ_RESOURCE_IDS, immutable).apply()
        _readResourceIds.value = immutable
    }

    fun setNotebookLmLink(notebookId: String, url: String) {
        val next = _notebookLmLinks.value.toMutableMap()
        next[notebookId] = url
        val json = JSONObject()
        ResourceHubCatalog.notebookLmIds.forEach { id ->
            json.put(id, next[id].orEmpty())
        }
        prefs.edit().putString(KEY_NOTEBOOKLM_LINKS_JSON, json.toString()).apply()
        _notebookLmLinks.value = next.toMap()
    }

    fun setAiItemVerified(itemKey: String, verified: Boolean) {
        val next = _verifiedItemKeys.value.toMutableSet()
        if (verified) next.add(itemKey) else next.remove(itemKey)
        val immutable = next.toSet()
        prefs.edit().putStringSet(KEY_VERIFIED_ITEM_KEYS, immutable).apply()
        _verifiedItemKeys.value = immutable
    }

    fun setLastImportedRemoval(record: ImportedKnowledgeRemovalRecord) {
        prefs.edit()
            .putInt(KEY_LAST_IMPORT_REMOVAL_TOTAL, record.totalRemoved)
            .putInt(KEY_LAST_IMPORT_REMOVAL_NOTES, record.notesRemoved)
            .putInt(KEY_LAST_IMPORT_REMOVAL_CARDS, record.cardsRemoved)
            .putLong(KEY_LAST_IMPORT_REMOVAL_AT, record.removedAtMillis)
            .putBoolean(KEY_LAST_IMPORT_REMOVAL_CLOUD, record.cloudDeleted)
            .putString(KEY_LAST_IMPORT_REMOVAL_ERROR, record.cloudErrorMessage)
            .apply()
        _lastImportedRemoval.value = record
    }

    fun setReviewSchedulerMode(mode: ReviewSchedulerMode) {
        prefs.edit().putString(KEY_REVIEW_SCHEDULER_MODE, mode.name).apply()
        _reviewSchedulerMode.value = mode
    }

    fun setLabUnitSystem(unitSystem: LabUnitSystem) {
        prefs.edit().putString(KEY_LAB_UNIT_SYSTEM, unitSystem.name).apply()
        _labUnitSystem.value = unitSystem
    }

    fun getQBankMcqBundleVersion(): Int =
        prefs.getInt(KEY_QBANK_MCQ_BUNDLE_VERSION, 0)

    fun getQBankMcqFilesCount(): Int =
        prefs.getInt(KEY_QBANK_MCQ_FILES_COUNT, 0)

    fun getQBankMcqAddedCount(): Int =
        prefs.getInt(KEY_QBANK_MCQ_ADDED_COUNT, 0)

    fun setQBankMcqLoadMeta(
        bundleVersion: Int,
        filesScanned: Int,
        addedCount: Int,
        skippedCount: Int
    ) {
        val safeSkipped = skippedCount.coerceAtLeast(0)
        prefs.edit()
            .putInt(KEY_QBANK_MCQ_BUNDLE_VERSION, bundleVersion)
            .putInt(KEY_QBANK_MCQ_FILES_COUNT, filesScanned.coerceAtLeast(0))
            .putInt(KEY_QBANK_MCQ_ADDED_COUNT, addedCount.coerceAtLeast(0))
            .putInt(KEY_QBANK_MCQ_SKIPPED_COUNT, safeSkipped)
            .apply()
        _qbankMcqSkippedCount.value = safeSkipped
    }

    fun reloadQBankMcqLoadMeta() {
        _qbankMcqSkippedCount.value = loadQBankMcqSkippedCount()
    }

    fun getIncompleteLibraryImport(): IncompleteLibraryImportCheckpoint? =
        LibraryImportCheckpointPrefs.load(prefs)

    fun saveIncompleteLibraryImport(checkpoint: IncompleteLibraryImportCheckpoint) {
        LibraryImportCheckpointPrefs.save(prefs, checkpoint)
    }

    fun clearIncompleteLibraryImport() {
        LibraryImportCheckpointPrefs.clear(prefs)
    }

    fun getIncompletePdfConversion(): IncompletePdfConversionMarker? =
        IncompletePdfConversionPrefs.load(prefs)

    fun clearIncompletePdfConversion() {
        IncompletePdfConversionPrefs.clear(prefs)
    }

    fun getIncompleteAnkiImport(): IncompleteAnkiImportCheckpoint? =
        IncompleteAnkiImportPrefs.load(prefs)

    fun saveIncompleteAnkiImport(
        checkpoint: IncompleteAnkiImportCheckpoint,
        synchronous: Boolean = true
    ) {
        IncompleteAnkiImportPrefs.save(prefs, checkpoint, synchronous)
    }

    fun clearIncompleteAnkiImport(synchronous: Boolean = true) {
        IncompleteAnkiImportPrefs.clear(prefs, synchronous)
    }

    fun upsertImportedDeckRecord(record: AnkiImportedDeckRecord) {
        AnkiImportedDeckRecordPrefs.upsert(prefs, record)
        _importedDeckRecords.value = AnkiImportedDeckRecordPrefs.load(prefs)
    }

    fun removeImportedDeckRecord(deckSlug: String) {
        AnkiImportedDeckRecordPrefs.remove(prefs, deckSlug)
        _importedDeckRecords.value = AnkiImportedDeckRecordPrefs.load(prefs)
    }

    fun reloadImportedDeckRecords() {
        _importedDeckRecords.value = AnkiImportedDeckRecordPrefs.load(prefs)
    }

    private fun loadPlannerState(): StudyPlannerState {
        val targetName = prefs.getString(KEY_PLANNER_TARGET, null)
        val target = PlannerExamTarget.entries.firstOrNull { it.name == targetName }
            ?: PlannerExamTarget.ERMP_2027
        val isExamDateSet = prefs.getBoolean(KEY_PLANNER_EXAM_DATE_SET, false)
        val examDate = if (prefs.contains(KEY_PLANNER_EXAM_DATE)) {
            prefs.getLong(KEY_PLANNER_EXAM_DATE, StudyPlannerState.defaultExamDateMillis())
        } else {
            StudyPlannerState.defaultExamDateMillis()
        }
        val schedule = loadScheduleJson() ?: StudyPlannerState.defaultWeeklySchedule()
        val reminderEnabled = prefs.getBoolean(KEY_PLANNER_REMINDER_ENABLED, false)
        val reminderHour = prefs.getInt(KEY_PLANNER_REMINDER_HOUR, 20).coerceIn(0, 23)
        val reminderMinute = prefs.getInt(KEY_PLANNER_REMINDER_MINUTE, 0).coerceIn(0, 59)
        return StudyPlannerState(
            examTarget = target,
            examDateMillis = examDate,
            isExamDateSet = isExamDateSet,
            weeklySchedule = schedule,
            reminderEnabled = reminderEnabled,
            reminderHour = reminderHour,
            reminderMinute = reminderMinute
        )
    }

    private fun loadScheduleJson(): Map<Int, Map<String, SubjectDailyGoal>>? {
        val raw = prefs.getString(KEY_PLANNER_SCHEDULE_JSON, null) ?: return null
        return try {
            val root = JSONObject(raw)
            val defaults = StudyPlannerState.defaultWeeklySchedule()
            WeekdaySlot.entries.associate { slot ->
                val dayObj = root.optJSONObject(slot.calendarDay.toString())
                val defaultDay = defaults[slot.calendarDay].orEmpty()
                slot.calendarDay to SubjectTrack.entries.associate { subject ->
                    val subObj = dayObj?.optJSONObject(subject.id)
                    val fallback = defaultDay[subject.id] ?: SubjectDailyGoal()
                    val goal = if (subObj != null) {
                        SubjectDailyGoal(
                            enabled = subObj.optBoolean("enabled", fallback.enabled),
                            questionsGoal = subObj.optInt("q", fallback.questionsGoal).coerceIn(0, 300),
                            ankiCardsGoal = subObj.optInt("a", fallback.ankiCardsGoal).coerceIn(0, 500)
                        )
                    } else fallback
                    subject.id to goal
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveScheduleJson(schedule: Map<Int, Map<String, SubjectDailyGoal>>) {
        val root = JSONObject()
        schedule.forEach { (day, subjects) ->
            val dayObj = JSONObject()
            subjects.forEach { (subjectId, goal) ->
                val subObj = JSONObject()
                    .put("enabled", goal.enabled)
                    .put("q", goal.questionsGoal)
                    .put("a", goal.ankiCardsGoal)
                dayObj.put(subjectId, subObj)
            }
            root.put(day.toString(), dayObj)
        }
        prefs.edit().putString(KEY_PLANNER_SCHEDULE_JSON, root.toString()).apply()
    }

    private fun loadReadResourceIds(): Set<String> {
        return prefs.getStringSet(KEY_READ_RESOURCE_IDS, emptySet())?.toSet() ?: emptySet()
    }

    private fun loadNotebookLmLinks(): Map<String, String> {
        val raw = prefs.getString(KEY_NOTEBOOKLM_LINKS_JSON, null)
        val parsed = try {
            if (raw.isNullOrBlank()) null else JSONObject(raw)
        } catch (_: Exception) {
            null
        }
        return ResourceHubCatalog.notebookLmIds.associateWith { id ->
            parsed?.optString(id, "").orEmpty()
        }
    }

    private fun loadVerifiedItemKeys(): Set<String> {
        return prefs.getStringSet(KEY_VERIFIED_ITEM_KEYS, emptySet())?.toSet() ?: emptySet()
    }

    private fun loadLastImportedRemoval(): ImportedKnowledgeRemovalRecord? {
        if (!prefs.contains(KEY_LAST_IMPORT_REMOVAL_TOTAL)) return null
        val total = prefs.getInt(KEY_LAST_IMPORT_REMOVAL_TOTAL, -1)
        if (total < 0) return null
        return ImportedKnowledgeRemovalRecord(
            totalRemoved = total,
            notesRemoved = prefs.getInt(KEY_LAST_IMPORT_REMOVAL_NOTES, 0),
            cardsRemoved = prefs.getInt(KEY_LAST_IMPORT_REMOVAL_CARDS, 0),
            removedAtMillis = prefs.getLong(KEY_LAST_IMPORT_REMOVAL_AT, 0L),
            cloudDeleted = prefs.getBoolean(KEY_LAST_IMPORT_REMOVAL_CLOUD, false),
            cloudErrorMessage = prefs.getString(KEY_LAST_IMPORT_REMOVAL_ERROR, null)
        )
    }

    private fun loadReviewSchedulerMode(): ReviewSchedulerMode {
        return ReviewSchedulerMode.fromStored(prefs.getString(KEY_REVIEW_SCHEDULER_MODE, null))
    }

    private fun loadLabUnitSystem(): LabUnitSystem {
        return LabUnitSystem.fromStored(prefs.getString(KEY_LAB_UNIT_SYSTEM, null))
    }

    fun setOpenInBrowserOnFailure(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OPEN_IN_BROWSER_ON_FAILURE, enabled).apply()
        _openInBrowserOnFailure.value = enabled
    }

    private fun loadOpenInBrowserOnFailure(): Boolean {
        return prefs.getBoolean(KEY_OPEN_IN_BROWSER_ON_FAILURE, true)
    }

    private fun loadQBankMcqSkippedCount(): Int {
        return prefs.getInt(KEY_QBANK_MCQ_SKIPPED_COUNT, 0).coerceAtLeast(0)
    }

    companion object {
        const val PREFS_NAME = PREFS_STUDY_FEATURES
        const val KEY_OPEN_IN_BROWSER_ON_FAILURE = "open_in_browser_on_failure"
    }
}

object LibraryImportCheckpointPrefs {
    fun load(context: Context): IncompleteLibraryImportCheckpoint? {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        return load(prefs)
    }

    fun save(context: Context, checkpoint: IncompleteLibraryImportCheckpoint, synchronous: Boolean = false) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        save(prefs, checkpoint, synchronous)
    }

    fun clear(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        clear(prefs)
    }

    internal fun load(prefs: android.content.SharedPreferences): IncompleteLibraryImportCheckpoint? {
        val raw = prefs.getString(KEY_INCOMPLETE_LIBRARY_IMPORT_JSON, null) ?: return null
        if (raw.isBlank()) return null
        return try {
            val json = JSONObject(raw)
            val documentId = json.optString("documentId", "").trim()
            val storedFileName = json.optString("storedFileName", "").trim()
            if (documentId.isEmpty() || storedFileName.isEmpty()) return null
            IncompleteLibraryImportCheckpoint(
                documentId = documentId,
                title = json.optString("title", "Untitled Document"),
                originalFileName = json.optString("originalFileName", storedFileName),
                storedFileName = storedFileName,
                mimeType = json.optString("mimeType", "application/pdf"),
                subjectTrackId = json.optString("subjectTrackId", "other"),
                fileSizeBytes = json.optLong("fileSizeBytes", 0L).coerceAtLeast(0L),
                totalPages = json.optInt("totalPages", 0).coerceAtLeast(0),
                lastSavedPage = json.optInt("lastSavedPage", 0).coerceAtLeast(0),
                startedAtMillis = json.optLong("startedAtMillis", System.currentTimeMillis())
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun save(
        prefs: android.content.SharedPreferences,
        checkpoint: IncompleteLibraryImportCheckpoint,
        synchronous: Boolean = false
    ) {
        val json = JSONObject()
            .put("documentId", checkpoint.documentId)
            .put("title", checkpoint.title)
            .put("originalFileName", checkpoint.originalFileName)
            .put("storedFileName", checkpoint.storedFileName)
            .put("mimeType", checkpoint.mimeType)
            .put("subjectTrackId", checkpoint.subjectTrackId)
            .put("fileSizeBytes", checkpoint.fileSizeBytes)
            .put("totalPages", checkpoint.totalPages)
            .put("lastSavedPage", checkpoint.lastSavedPage)
            .put("startedAtMillis", checkpoint.startedAtMillis)
        val editor = prefs.edit().putString(KEY_INCOMPLETE_LIBRARY_IMPORT_JSON, json.toString())
        if (synchronous) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    internal fun clear(prefs: android.content.SharedPreferences) {
        prefs.edit().remove(KEY_INCOMPLETE_LIBRARY_IMPORT_JSON).apply()
    }
}

data class IncompletePdfConversionMarker(
    val documentId: String,
    val storedFileName: String
)

object IncompletePdfConversionPrefs {
    fun load(context: Context): IncompletePdfConversionMarker? {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        return load(prefs)
    }

    fun save(
        context: Context,
        documentId: String,
        storedFileName: String,
        synchronous: Boolean = true
    ) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        val json = JSONObject()
            .put("documentId", documentId)
            .put("storedFileName", storedFileName)
        val editor = prefs.edit().putString(KEY_INCOMPLETE_PDF_CONVERSION_JSON, json.toString())
        if (synchronous) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    fun clear(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        clear(prefs)
    }

    internal fun load(prefs: android.content.SharedPreferences): IncompletePdfConversionMarker? {
        val raw = prefs.getString(KEY_INCOMPLETE_PDF_CONVERSION_JSON, null) ?: return null
        if (raw.isBlank()) return null
        return try {
            val json = JSONObject(raw)
            val documentId = json.optString("documentId", "").trim()
            val storedFileName = json.optString("storedFileName", "").trim()
            if (documentId.isEmpty()) null else IncompletePdfConversionMarker(documentId, storedFileName)
        } catch (_: Exception) {
            null
        }
    }

    internal fun clear(prefs: android.content.SharedPreferences) {
        prefs.edit().remove(KEY_INCOMPLETE_PDF_CONVERSION_JSON).commit()
    }
}

data class IncompleteAnkiImportCheckpoint(
    val fileName: String,
    val deckSlug: String? = null,
    val savingStarted: Boolean = false,
    val startedAtMillis: Long = System.currentTimeMillis()
)

object IncompleteAnkiImportPrefs {
    fun load(context: Context): IncompleteAnkiImportCheckpoint? {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        return load(prefs)
    }

    fun save(
        context: Context,
        checkpoint: IncompleteAnkiImportCheckpoint,
        synchronous: Boolean = true
    ) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        save(prefs, checkpoint, synchronous)
    }

    fun clear(context: Context, synchronous: Boolean = true) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        clear(prefs, synchronous)
    }

    internal fun load(prefs: android.content.SharedPreferences): IncompleteAnkiImportCheckpoint? {
        val raw = prefs.getString(KEY_INCOMPLETE_ANKI_IMPORT_JSON, null) ?: return null
        if (raw.isBlank()) return null
        return try {
            val json = JSONObject(raw)
            val fileName = json.optString("fileName", "").trim()
            if (fileName.isEmpty()) return null
            val slug = json.optString("deckSlug", "").trim().takeIf { it.isNotEmpty() }
            IncompleteAnkiImportCheckpoint(
                fileName = fileName,
                deckSlug = slug,
                savingStarted = json.optBoolean("savingStarted", false),
                startedAtMillis = json.optLong("startedAtMillis", System.currentTimeMillis())
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun save(
        prefs: android.content.SharedPreferences,
        checkpoint: IncompleteAnkiImportCheckpoint,
        synchronous: Boolean = true
    ) {
        val json = JSONObject()
            .put("fileName", checkpoint.fileName)
            .put("deckSlug", checkpoint.deckSlug.orEmpty())
            .put("savingStarted", checkpoint.savingStarted)
            .put("startedAtMillis", checkpoint.startedAtMillis)
        val editor = prefs.edit().putString(KEY_INCOMPLETE_ANKI_IMPORT_JSON, json.toString())
        if (synchronous) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    internal fun clear(prefs: android.content.SharedPreferences, synchronous: Boolean = true) {
        val editor = prefs.edit().remove(KEY_INCOMPLETE_ANKI_IMPORT_JSON)
        if (synchronous) {
            editor.commit()
        } else {
            editor.apply()
        }
    }
}

object AnkiImportedDeckRecordPrefs {
    fun load(context: Context): Map<String, AnkiImportedDeckRecord> {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        return load(prefs)
    }

    fun upsert(context: Context, record: AnkiImportedDeckRecord) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        upsert(prefs, record)
    }

    fun remove(context: Context, deckSlug: String) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        remove(prefs, deckSlug)
    }

    fun clearAll(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_STUDY_FEATURES,
            Context.MODE_PRIVATE
        )
        prefs.edit().remove(KEY_ANKI_IMPORTED_DECK_RECORDS_JSON).apply()
    }

    internal fun load(prefs: android.content.SharedPreferences): Map<String, AnkiImportedDeckRecord> {
        val raw = prefs.getString(KEY_ANKI_IMPORTED_DECK_RECORDS_JSON, null) ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()
        return try {
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, AnkiImportedDeckRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val slug = obj.optString("deckSlug", "").trim()
                if (slug.isEmpty()) continue
                val name = obj.optString("deckName", slug).trim().ifBlank { slug }
                val sourceStr = obj.optString("sourceFormat", AnkiDeckSourceFormat.APKG.name)
                val source = AnkiDeckSourceFormat.entries.firstOrNull {
                    it.name.equals(sourceStr, ignoreCase = true)
                } ?: AnkiDeckSourceFormat.APKG
                map[slug] = AnkiImportedDeckRecord(
                    deckSlug = slug,
                    deckName = name,
                    sourceFormat = source,
                    hasClozeCards = obj.optBoolean("hasClozeCards", false),
                    hasBasicCards = obj.optBoolean("hasBasicCards", false),
                    cardCount = obj.optInt("cardCount", 0).coerceAtLeast(0),
                    importedAtMillis = obj.optLong("importedAtMillis", 0L)
                )
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    internal fun upsert(prefs: android.content.SharedPreferences, record: AnkiImportedDeckRecord) {
        val map = load(prefs).toMutableMap()
        map[record.deckSlug] = record
        saveMap(prefs, map)
    }

    internal fun remove(prefs: android.content.SharedPreferences, deckSlug: String) {
        val map = load(prefs).toMutableMap()
        if (map.remove(deckSlug) != null) {
            saveMap(prefs, map)
        }
    }

    private fun saveMap(
        prefs: android.content.SharedPreferences,
        map: Map<String, AnkiImportedDeckRecord>
    ) {
        val arr = JSONArray()
        map.values.forEach { rec ->
            arr.put(
                JSONObject()
                    .put("deckSlug", rec.deckSlug)
                    .put("deckName", rec.deckName)
                    .put("sourceFormat", rec.sourceFormat.name)
                    .put("hasClozeCards", rec.hasClozeCards)
                    .put("hasBasicCards", rec.hasBasicCards)
                    .put("cardCount", rec.cardCount)
                    .put("importedAtMillis", rec.importedAtMillis)
            )
        }
        prefs.edit().putString(KEY_ANKI_IMPORTED_DECK_RECORDS_JSON, arr.toString()).apply()
    }
}
