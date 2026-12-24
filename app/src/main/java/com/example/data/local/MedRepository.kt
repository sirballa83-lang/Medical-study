package com.example.data.local

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import com.example.data.ai.AiEvidenceProvenance
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.APP_SEARCH_GROUP_PAGE_SIZE
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AnkiDeckSourceFormat
import com.example.data.model.AppSearchGroup
import com.example.data.model.AppSearchGroupState
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.CitationWarningItem
import com.example.data.model.ConfidenceTag
import com.example.data.model.ExamTrack
import com.example.data.model.IncompleteLibraryImportCheckpoint
import com.example.data.model.LIBRARY_NOTES_NOTEBOOK_ID
import com.example.data.model.LibrarySearchResult
import com.example.data.model.MAX_LIBRARY_NOTE_CHARS
import com.example.data.model.PdfConversionQuality
import com.example.data.model.PdfImportStorageMode
import com.example.data.model.QBankSourceFilter
import com.example.data.model.QuestionBatchImportReport
import com.example.data.model.RejectedQuestionItem
import com.example.data.model.SUBJECT_OTHER_ID
import com.example.data.model.TestSessionEngine
import com.example.data.model.effectiveVerificationStatus
import com.example.srs.SrsMemoryState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "MedRepository"
private const val EXPECTED_BASE_VIGNETTE_COUNT = 1417 // 10 Step 3 + 599 ERMP 2019-2021 + 140 ERMP 2022 + 668 EMLE 2021
private const val CURRENT_QBANK_CONTENT_VERSION = 4
internal const val CURRENT_SEED_CONTENT_VERSION = 2
private const val PREFS_SYNC_META = "med_mastery_sync_meta"
const val QBANK_PAGE_SIZE = 30
const val QBANK_PREFETCH_DISTANCE = 10
private const val KEY_LAST_UID = "last_synced_uid"
private const val KEY_GUEST_EXAM_TRACK = "guest_exam_track"
private const val KEY_QBANK_CONTENT_VERSION = "qbank_content_version"
internal const val KEY_SEED_CONTENT_VERSION = "seed_content_version"
private const val GUEST_UID = "__GUEST__"
const val PHASE2_SYNC_NOTE_ID = "sync_phase2_test_log"

data class GuestDataSnapshot(
    val attempts: List<VignetteAttemptEntity>,
    val wrongAnswerLogs: List<WrongAnswerLogEntity>,
    val notesToSync: List<NotebookNoteEntity>,
    val customVignettes: List<VignetteEntity>,
    val ankiCardsToSync: List<AnkiCardEntity>,
    val tutorMessages: List<TutorMessageEntity>,
    val selectedExamTrack: ExamTrack?
)

data class ImportedKnowledgeIds(
    val noteIds: List<String>,
    val cardIds: List<String>
)

data class ImportedKnowledgeRemovalResult(
    val notesRemoved: Int,
    val cardsRemoved: Int
) {
    val totalRemoved: Int get() = notesRemoved + cardsRemoved
}

sealed interface SaveTutorCaseToQBankResult {
    data class Saved(val vignette: VignetteEntity) : SaveTutorCaseToQBankResult
    data object AlreadySaved : SaveTutorCaseToQBankResult
    data class Rejected(val reason: String) : SaveTutorCaseToQBankResult
    data class NotFound(val id: String) : SaveTutorCaseToQBankResult
}

class MedRepository(
    private val db: MedMasteryDatabase,
    private val context: Context
) {

    val allNotes: Flow<List<NotebookNoteEntity>> = db.notebookNoteDao().observeAllNotes()
    val allVignettes: Flow<List<VignetteEntity>> = db.vignetteDao().observeAllVignettes()
    val allAttempts: Flow<List<VignetteAttemptEntity>> = db.vignetteAttemptDao().observeAllAttempts()
    val allAnkiCards: Flow<List<AnkiCardEntity>> = db.ankiCardDao().observeAllCards()
    val tutorMessages: Flow<List<TutorMessageEntity>> = db.tutorMessageDao().observeMessages()
    val unfinishedTestBlock: Flow<ActiveTestBlockState?> = db.testBlockDao().observeUnfinishedBlock()
        .map { entity -> entity?.let { ActiveTestBlockState.fromEntity(it) } }
    val wrongAnswerLogs: Flow<List<WrongAnswerLogEntity>> = db.wrongAnswerLogDao().observeAllLogs()
    val allDocuments: Flow<List<DocumentEntity>> = db.documentDao().observeAllDocuments()
    val allDocumentBookmarks: Flow<List<DocumentBookmarkEntity>> = db.documentBookmarkDao().observeAllBookmarks()
    val allDocumentSummaries: Flow<List<DocumentSummaryEntity>> = db.documentSummaryDao().observeAllSummaries()
    val allCaseDetails: Flow<List<VignetteCaseDetailEntity>> = db.vignetteCaseDetailDao().observeAll()
    val allCitationAudits: Flow<List<VignetteCitationAuditEntity>> = db.vignetteCitationAuditDao().observeAll()
    val allSrsStatesV6: Flow<List<SrsStateV6Entity>> = db.srsStateV6Dao().observeAll()
    val allVignetteLeaves: Flow<List<VignetteLeafEntity>> = db.vignetteLeafDao().observeAll()
    val allTutorCases: Flow<List<TutorCaseEntity>> = db.tutorCaseDao().observeAll()

    fun pagedVignettes(
        subjectId: String?,
        sourceFilter: QBankSourceFilter,
        searchQuery: String
    ): Flow<PagingData<VignetteEntity>> {
        val trimmedQuery = searchQuery.trim()
        return Pager(
            config = PagingConfig(
                pageSize = QBANK_PAGE_SIZE,
                initialLoadSize = QBANK_PAGE_SIZE,
                prefetchDistance = QBANK_PREFETCH_DISTANCE,
                enablePlaceholders = false
            ),
            pagingSourceFactory = {
                db.vignetteDao().pagingVignettesFiltered(
                    subjectId = subjectId,
                    sourceKey = sourceFilter.name,
                    searchQuery = trimmedQuery
                )
            }
        ).flow
    }

    suspend fun queryVignettesFilteredOnce(
        subjectId: String?,
        sourceFilter: QBankSourceFilter,
        searchQuery: String
    ): List<VignetteEntity> = withContext(Dispatchers.IO) {
        db.vignetteDao().queryVignettesFilteredOnce(
            subjectId = subjectId,
            sourceKey = sourceFilter.name,
            searchQuery = searchQuery.trim()
        )
    }

    fun observeTotalVignetteCount(): Flow<Int> = db.vignetteDao().observeTotalCount()

    fun observeSubjectVignetteCounts(): Flow<Map<String, Int>> =
        db.vignetteDao().observeSubjectCounts().map { rows ->
            rows.associate { it.subjectTrackId to it.total }
        }

    fun observeSourceVignetteCounts(): Flow<Map<QBankSourceFilter, Int>> =
        db.vignetteDao().observeSourceCounts().map { row ->
            mapOf(
                QBankSourceFilter.ALL to row.allCount,
                QBankSourceFilter.STEP_3 to row.step3Count,
                QBankSourceFilter.ERMP_2022 to row.ermp2022Count,
                QBankSourceFilter.ERMP_2021 to row.ermp2021Count,
                QBankSourceFilter.ERMP_2020 to row.ermp2020Count,
                QBankSourceFilter.ERMP_2019 to row.ermp2019Count,
                QBankSourceFilter.EMLE_2021 to row.emle2021Count
            )
        }

    fun observeFilteredVignetteCount(
        subjectId: String?,
        sourceFilter: QBankSourceFilter,
        searchQuery: String
    ): Flow<Int> = db.vignetteDao().observeFilteredCount(
        subjectId = subjectId,
        sourceKey = sourceFilter.name,
        searchQuery = searchQuery.trim()
    )

    fun observeFilteredAttemptedCount(
        subjectId: String?,
        sourceFilter: QBankSourceFilter,
        searchQuery: String
    ): Flow<Int> = db.vignetteDao().observeFilteredAttemptedCount(
        subjectId = subjectId,
        sourceKey = sourceFilter.name,
        searchQuery = searchQuery.trim()
    )

    fun observeDocumentPages(documentId: String): Flow<List<DocumentPageEntity>> =
        db.documentDao().observePagesForDocument(documentId)

    suspend fun getDocumentPagesOnce(documentId: String): List<DocumentPageEntity> =
        withContext(Dispatchers.IO) {
            try {
                db.documentDao().getPagesForDocument(documentId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load document pages", e)
                emptyList()
            }
        }

    suspend fun prepareForGuestMode() = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
            val previousUid = prefs.getString(KEY_LAST_UID, null)
            if (previousUid != null && previousUid != GUEST_UID) {
                clearUserScopedTables()
            }
            prefs.edit().putString(KEY_LAST_UID, GUEST_UID).apply()
            ensureSeeded()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to prepare Room database for guest mode", e)
        }
    }

    /**
     * Prepares Room for [uid]. Returns true when transitioning from unauthenticated/guest usage
     * so existing local guest data should be uploaded once to Firestore without wiping Room.
     */
    suspend fun prepareForAuthenticatedUser(uid: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
            val previousUid = prefs.getString(KEY_LAST_UID, null)
            val isTransitionFromGuest = previousUid == null || previousUid == GUEST_UID
            if (!isTransitionFromGuest && previousUid != uid) {
                clearUserScopedTables()
                prefs.edit().remove(KEY_GUEST_EXAM_TRACK).apply()
            }
            ensureSeeded()
            if (!isTransitionFromGuest) {
                prefs.edit().putString(KEY_LAST_UID, uid).apply()
            }
            isTransitionFromGuest
        } catch (e: Exception) {
            Log.e(TAG, "Failed to prepare Room database for user", e)
            false
        }
    }

    suspend fun loadGuestDataSnapshot(): GuestDataSnapshot = withContext(Dispatchers.IO) {
        val attempts = db.vignetteAttemptDao().getAllOnce()
        val wrongLogs = db.wrongAnswerLogDao().getAllOnce()
        val notesToSync = db.notebookNoteDao().getAllOnce()
            .filter {
                it.id != PHASE2_SYNC_NOTE_ID &&
                    it.sourceDocumentId.isBlank() &&
                    (it.isBookmarked || it.isUserIngested)
            }
        val customVignettes = db.vignetteDao().getAllOnce().filter { it.isAiGenerated }
        val ankiCardsToSync = db.ankiCardDao().getAllOnce()
            .filter { it.sourceDocumentId.isBlank() && (it.isMastered || it.isAiGenerated) }
        val tutorMsgs = db.tutorMessageDao().getAllOnce()
        val guestTrack = getSavedGuestExamTrackOrNull()
        GuestDataSnapshot(
            attempts = attempts,
            wrongAnswerLogs = wrongLogs,
            notesToSync = notesToSync,
            customVignettes = customVignettes,
            ankiCardsToSync = ankiCardsToSync,
            tutorMessages = tutorMsgs,
            selectedExamTrack = guestTrack
        )
    }

    fun markUserSynced(uid: String) {
        context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_UID, uid)
            .remove(KEY_GUEST_EXAM_TRACK)
            .apply()
    }

    fun saveGuestExamTrack(track: ExamTrack) {
        context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GUEST_EXAM_TRACK, track.name)
            .apply()
    }

    fun getSavedGuestExamTrackOrNull(): ExamTrack? {
        val raw = context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
            .getString(KEY_GUEST_EXAM_TRACK, null)
            ?: return null
        return ExamTrack.entries.firstOrNull { it.name == raw }
    }

    private suspend fun clearUserScopedTables() {
        db.withTransaction {
            db.searchIndexDao().deleteByGroup(AppSearchGroup.TUTOR.name)
            db.searchIndexDao().deleteUserIngestedNotes()
            db.searchIndexDao().deleteAiGeneratedVignettes()
            db.searchIndexDao().deleteAiGeneratedAnkiCards()
            db.vignetteAttemptDao().clearAll()
            db.testBlockDao().clearAll()
            db.wrongAnswerLogDao().clearAll()
            db.tutorMessageDao().clearAll()
            db.notebookNoteDao().resetAllBookmarks()
            db.notebookNoteDao().deleteUserIngested()
            db.vignetteDao().deleteAiGenerated()
            db.ankiCardDao().resetAllMastered()
            db.ankiCardDao().deleteAiGenerated()
        }
    }

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        try {
            if (db.notebookNoteDao().count() == 0) {
                db.withTransaction {
                    db.notebookNoteDao().insertAll(SeedNotebookData.seedNotes)
                    upsertNotesInIndex(SeedNotebookData.seedNotes)
                }
            }
            val prefs = context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
            val storedBankVersion = prefs.getInt(KEY_QBANK_CONTENT_VERSION, 1)
            val needsBankRefresh = storedBankVersion < CURRENT_QBANK_CONTENT_VERSION
            if (needsBankRefresh || db.vignetteDao().count() < EXPECTED_BASE_VIGNETTE_COUNT) {
                val ermpVignettes = loadErmpVignettesFromAssets()
                val refreshedV2Banks = ermpVignettes.filter {
                    it.id.startsWith("ermp_2022_") || it.id.startsWith("emle_2021_")
                }
                val legacyBanks = ermpVignettes.filterNot {
                    it.id.startsWith("ermp_2022_") || it.id.startsWith("emle_2021_")
                }
                db.withTransaction {
                    db.vignetteDao().insertMissingVignettes(SeedVignetteAndAnkiData.seedVignettes)
                    legacyBanks.chunked(100).forEach { batch ->
                        db.vignetteDao().insertMissingVignettes(batch)
                    }
                    if (needsBankRefresh && refreshedV2Banks.isNotEmpty()) {
                        db.vignetteDao().deleteSeededErmp2022AndEmle2021()
                        refreshedV2Banks.chunked(100).forEach { batch ->
                            db.vignetteDao().insertAll(batch)
                        }
                    } else if (refreshedV2Banks.isNotEmpty()) {
                        refreshedV2Banks.chunked(100).forEach { batch ->
                            db.vignetteDao().insertMissingVignettes(batch)
                        }
                    }
                    db.searchIndexDao().deleteByGroup(AppSearchGroup.QBANK.name)
                    db.searchIndexDao().rebuildQBankFromExisting()
                }
                if (needsBankRefresh) {
                    prefs.edit().putInt(KEY_QBANK_CONTENT_VERSION, CURRENT_QBANK_CONTENT_VERSION).apply()
                }
            }
            if (db.ankiCardDao().count() == 0) {
                db.withTransaction {
                    db.ankiCardDao().insertAll(SeedVignetteAndAnkiData.seedAnkiCards)
                    upsertAnkiCardsInIndex(SeedVignetteAndAnkiData.seedAnkiCards)
                }
            }
            BundledQBankLoader.loadBundledQBankIfNeeded(
                context = context,
                db = db,
                prefsStore = StudyPreferencesStore(context)
            )
            applySeedContentUpdatesIfNeeded()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to seed local Room database", e)
        }
    }

    /**
     * When the stored seed content version is lower than [CURRENT_SEED_CONTENT_VERSION],
     * updates only rows whose source is seed and whose ID matches a seeded item.
     * Never modifies user-created, user-ingested, imported, library, AI-generated,
     * user-commented, or clinician-verified rows, and never deletes attempts, notes, cards,
     * library items, or tutor cases.
     * Returns the number of rows updated.
     */
    internal suspend fun applySeedContentUpdatesIfNeeded(
        nowMillis: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
        val storedSeedVersion = prefs.getInt(KEY_SEED_CONTENT_VERSION, 1)
        if (storedSeedVersion >= CURRENT_SEED_CONTENT_VERSION) return@withContext 0

        var updatedRows = 0
        db.withTransaction {
            val updatedNotes = mutableListOf<NotebookNoteEntity>()
            for (seedNote in SeedNotebookData.seedNotes) {
                val existing = db.notebookNoteDao().getById(seedNote.id) ?: continue
                if (existing.isUserIngested ||
                    existing.sourceDocumentId.isNotBlank() ||
                    existing.id.startsWith("import_") ||
                    existing.userComment.isNotBlank()
                ) {
                    continue
                }
                val candidate = seedNote.copy(
                    isBookmarked = existing.isBookmarked,
                    createdAt = existing.createdAt,
                    userComment = existing.userComment
                )
                if (candidate != existing) {
                    updatedNotes.add(candidate)
                }
            }
            if (updatedNotes.isNotEmpty()) {
                db.notebookNoteDao().insertAll(updatedNotes)
                upsertNotesInIndex(updatedNotes)
                updatedRows += updatedNotes.size
            }

            val updatedVignettes = mutableListOf<VignetteEntity>()
            for (seedVignette in SeedVignetteAndAnkiData.seedVignettes) {
                val existing = db.vignetteDao().getById(seedVignette.id) ?: continue
                if (existing.isAiGenerated) continue
                val existingDetail = db.vignetteCaseDetailDao().getById(seedVignette.id)
                if (effectiveVerificationStatus(existingDetail) == VignetteCaseDetailStatus.CLINICIAN_VERIFIED) {
                    continue
                }
                val candidate = seedVignette.copy(createdAt = existing.createdAt)
                if (candidate != existing) {
                    updatedVignettes.add(candidate)
                }
            }
            if (updatedVignettes.isNotEmpty()) {
                db.vignetteDao().insertAll(updatedVignettes)
                upsertVignettesInIndex(updatedVignettes)
                updatedRows += updatedVignettes.size
            }

            val updatedCards = mutableListOf<AnkiCardEntity>()
            for (seedCard in SeedVignetteAndAnkiData.seedAnkiCards) {
                val existing = db.ankiCardDao().getById(seedCard.id) ?: continue
                if (existing.isAiGenerated ||
                    existing.sourceDocumentId.isNotBlank() ||
                    existing.id.startsWith("import_")
                ) {
                    continue
                }
                val candidate = seedCard.copy(
                    isMastered = existing.isMastered,
                    createdAt = existing.createdAt
                )
                if (candidate != existing) {
                    updatedCards.add(candidate)
                }
            }
            if (updatedCards.isNotEmpty()) {
                db.ankiCardDao().insertAll(updatedCards)
                upsertAnkiCardsInIndex(updatedCards)
                updatedRows += updatedCards.size
            }

            // Flag (do not remove) any seeded question containing the disputed proclamation claim.
            val flaggedConfidenceUpdates = mutableListOf<VignetteEntity>()
            val existingAuditsToUpsert = mutableListOf<VignetteCitationAuditEntity>()
            val allVignettesNow = db.vignetteDao().getAllOnce()
            for (vignette in allVignettesNow) {
                if (vignette.isAiGenerated) continue
                if (!TestSessionEngine.isFlaggedProclamationVignette(vignette)) continue
                val existingDetail = db.vignetteCaseDetailDao().getById(vignette.id)
                if (effectiveVerificationStatus(existingDetail) != VignetteCaseDetailStatus.CLINICIAN_VERIFIED &&
                    vignette.confidenceTag != ConfidenceTag.CHECK.name
                ) {
                    flaggedConfidenceUpdates.add(
                        vignette.copy(confidenceTag = ConfidenceTag.CHECK.name)
                    )
                }
                val existingAudit = db.vignetteCitationAuditDao().getById(vignette.id)
                val existingFlags = existingAudit?.let {
                    CaseDetailJsonCodec.parseStringList(it.flaggedCitationsJson)
                }.orEmpty()
                if (TestSessionEngine.DISPUTED_LEGAL_CLAIM_AUDIT_FLAG !in existingFlags) {
                    val mergedFlags = (existingFlags + TestSessionEngine.DISPUTED_LEGAL_CLAIM_AUDIT_FLAG).distinct()
                    val summaryNote = "Flagged [CHECK]: Ethiopian legal reference requires verification of current law and implementing directive."
                    existingAuditsToUpsert.add(
                        VignetteCitationAuditEntity(
                            vignetteId = vignette.id,
                            citationStatus = VignetteCitationAuditStatus.UNVERIFIED_CITATION,
                            flaggedCitationsJson = CaseDetailJsonCodec.encodeStringList(mergedFlags),
                            summary = existingAudit?.summary?.takeIf { it.isNotBlank() }?.let {
                                "$it | $summaryNote"
                            } ?: summaryNote,
                            auditedAt = nowMillis
                        )
                    )
                }
            }
            if (flaggedConfidenceUpdates.isNotEmpty()) {
                db.vignetteDao().insertAll(flaggedConfidenceUpdates)
                updatedRows += flaggedConfidenceUpdates.size
            }
            if (existingAuditsToUpsert.isNotEmpty()) {
                db.vignetteCitationAuditDao().upsertAll(existingAuditsToUpsert)
            }
        }
        prefs.edit().putInt(KEY_SEED_CONTENT_VERSION, CURRENT_SEED_CONTENT_VERSION).apply()
        updatedRows
    }

    suspend fun applyCloudAttempts(attempts: List<VignetteAttemptEntity>) = withContext(Dispatchers.IO) {
        try {
            if (attempts.isNotEmpty()) {
                val existingById = db.vignetteAttemptDao().getAllOnce().associateBy { it.vignetteId }
                val merged = attempts.map { remote ->
                    val local = existingById[remote.vignetteId]
                    if (local != null) {
                        remote.copy(
                            timeSpentSeconds = maxOf(remote.timeSpentSeconds, local.timeSpentSeconds),
                            isUnanswered = local.isUnanswered && remote.selectedOption == TestSessionEngine.UNANSWERED_OPTION
                        )
                    } else {
                        remote
                    }
                }
                db.vignetteAttemptDao().upsertAttempts(merged)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud attempts to Room", e)
        }
    }

    suspend fun applyCloudNotes(notes: List<NotebookNoteEntity>) = withContext(Dispatchers.IO) {
        try {
            val localLibraryNoteIds = db.notebookNoteDao().getAllOnce()
                .filter { it.sourceDocumentId.isNotBlank() }
                .map { it.id }
                .toSet()
            val regularNotes = notes.filter {
                it.id != PHASE2_SYNC_NOTE_ID &&
                    it.sourceDocumentId.isBlank() &&
                    it.id !in localLibraryNoteIds
            }
            if (regularNotes.isNotEmpty()) {
                db.withTransaction {
                    db.notebookNoteDao().insertAll(regularNotes)
                    upsertNotesInIndex(regularNotes)
                }
            }
            val phase2SyncNote = notes.firstOrNull { it.id == PHASE2_SYNC_NOTE_ID }
            if (phase2SyncNote != null) {
                applyPhase2SyncPayload(phase2SyncNote.cleanedMarkdown)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud notes to Room", e)
        }
    }

    suspend fun buildPhase2SyncNote(): NotebookNoteEntity? = withContext(Dispatchers.IO) {
        val logs = db.wrongAnswerLogDao().getAllOnce()
        val attempts = db.vignetteAttemptDao().getAllOnce()
            .filter { it.timeSpentSeconds > 0 || it.isUnanswered }
        if (logs.isEmpty() && attempts.isEmpty()) return@withContext null

        val root = JSONObject()
        val logsArr = JSONArray()
        logs.take(250).forEach { log ->
            logsArr.put(
                JSONObject().apply {
                    put("v", log.vignetteId)
                    put("t", log.loggedAt)
                    put("s", log.subjectTrackId)
                    put("src", log.sourceTag)
                    put("ua", log.userAnswer)
                    put("ca", log.correctAnswer)
                    put("et", log.errorType)
                    put("n", log.note.take(200))
                    put("sec", log.timeSpentSeconds)
                }
            )
        }
        val attemptsArr = JSONArray()
        attempts.take(400).forEach { att ->
            attemptsArr.put(
                JSONObject().apply {
                    put("v", att.vignetteId)
                    put("s", att.subjectTrackId)
                    put("o", att.selectedOption)
                    put("c", att.isCorrect)
                    put("sec", att.timeSpentSeconds)
                    put("u", att.isUnanswered)
                    put("at", att.attemptedAt)
                }
            )
        }
        root.put("wrongLogs", logsArr)
        root.put("attemptStats", attemptsArr)

        val jsonStr = root.toString().take(39000)
        NotebookNoteEntity(
            id = PHASE2_SYNC_NOTE_ID,
            notebookId = "phase2_sync",
            subjectTrackId = "internal_medicine",
            title = "Phase 2 Test & Wrong Answer Sync",
            speakerFaculty = "Med Mastery Pro",
            examFocus = "Phase 2",
            primaryTopics = "test_mode,wrong_answers",
            auditFlag = "PHASE2_SYNC",
            confidenceTag = "HIGH",
            cleanedMarkdown = jsonStr,
            auditCorrectionNote = "",
            isBookmarked = false,
            isUserIngested = false
        )
    }

    private suspend fun applyPhase2SyncPayload(rawJson: String) {
        runCatching {
            val root = JSONObject(rawJson)
            val logsArr = root.optJSONArray("wrongLogs")
            if (logsArr != null && logsArr.length() > 0) {
                val parsedLogs = ArrayList<WrongAnswerLogEntity>(logsArr.length())
                for (i in 0 until logsArr.length()) {
                    val o = logsArr.getJSONObject(i)
                    val vId = o.optString("v")
                    if (vId.isNotBlank()) {
                        parsedLogs.add(
                            WrongAnswerLogEntity(
                                vignetteId = vId,
                                loggedAt = o.optLong("t", System.currentTimeMillis()),
                                subjectTrackId = o.optString("s", "internal_medicine"),
                                sourceTag = o.optString("src", QBankSourceFilter.fromVignetteId(vId).name),
                                userAnswer = o.optString("ua", TestSessionEngine.UNANSWERED_OPTION),
                                correctAnswer = o.optString("ca", "A"),
                                errorType = o.optString("et", ""),
                                note = o.optString("n", ""),
                                timeSpentSeconds = o.optInt("sec", 0)
                            )
                        )
                    }
                }
                if (parsedLogs.isNotEmpty()) {
                    db.wrongAnswerLogDao().upsertAll(parsedLogs)
                }
            }

            val attemptsArr = root.optJSONArray("attemptStats")
            if (attemptsArr != null && attemptsArr.length() > 0) {
                val existing = db.vignetteAttemptDao().getAllOnce().associateBy { it.vignetteId }
                val merged = ArrayList<VignetteAttemptEntity>(attemptsArr.length())
                for (i in 0 until attemptsArr.length()) {
                    val o = attemptsArr.getJSONObject(i)
                    val vId = o.optString("v")
                    if (vId.isNotBlank()) {
                        val local = existing[vId]
                        val remoteTime = o.optInt("sec", 0)
                        val remoteUnanswered = o.optBoolean("u", false)
                        val remoteAt = o.optLong("at", System.currentTimeMillis())
                        if (local == null || remoteAt >= local.attemptedAt) {
                            merged.add(
                                VignetteAttemptEntity(
                                    vignetteId = vId,
                                    subjectTrackId = o.optString("s", "internal_medicine"),
                                    selectedOption = o.optString("o", TestSessionEngine.UNANSWERED_OPTION),
                                    isCorrect = o.optBoolean("c", false),
                                    timeSpentSeconds = maxOf(remoteTime, local?.timeSpentSeconds ?: 0),
                                    isUnanswered = remoteUnanswered,
                                    attemptedAt = remoteAt
                                )
                            )
                        }
                    }
                }
                if (merged.isNotEmpty()) {
                    db.vignetteAttemptDao().upsertAttempts(merged)
                }
            }
        }
    }

    suspend fun applyCloudVignettes(vignettes: List<VignetteEntity>) = withContext(Dispatchers.IO) {
        try {
            if (vignettes.isNotEmpty()) {
                db.withTransaction {
                    db.vignetteDao().insertAll(vignettes)
                    upsertVignettesInIndex(vignettes)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud vignettes to Room", e)
        }
    }

    suspend fun applyCloudAnkiCards(cards: List<AnkiCardEntity>) = withContext(Dispatchers.IO) {
        try {
            val localLibraryCardIds = db.ankiCardDao().getAllOnce()
                .filter { it.sourceDocumentId.isNotBlank() }
                .map { it.id }
                .toSet()
            val safeCards = cards.filter {
                it.sourceDocumentId.isBlank() && it.id !in localLibraryCardIds
            }
            if (safeCards.isNotEmpty()) {
                db.withTransaction {
                    db.ankiCardDao().insertAll(safeCards)
                    upsertAnkiCardsInIndex(safeCards)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud Anki cards to Room", e)
        }
    }

    suspend fun replaceTutorMessagesFromCloud(messages: List<TutorMessageEntity>) = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                db.tutorMessageDao().clearAll()
                db.searchIndexDao().deleteByGroup(AppSearchGroup.TUTOR.name)
                if (messages.isNotEmpty()) {
                    val rowIds = db.tutorMessageDao().insertAll(messages)
                    val indexEntries = messages.mapIndexed { idx, msg ->
                        val resolvedId = if (msg.id > 0L) msg.id else rowIds.getOrElse(idx) { msg.id }
                        AppSearchEngine.toSearchIndexEntity(msg, resolvedId)
                    }
                    indexEntries.chunked(400).forEach { batch ->
                        db.searchIndexDao().insertAll(batch)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud tutor messages to Room", e)
        }
    }

    suspend fun getAnkiCardById(id: String): AnkiCardEntity? = withContext(Dispatchers.IO) {
        try {
            db.ankiCardDao().getById(id)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadErmpVignettesFromAssets(): List<VignetteEntity> {
        val assetFiles = listOf(
            "ermp_vignettes.json",
            "ermp_2022_vignettes.json",
            "emle_2021_vignettes.json"
        )
        val result = ArrayList<VignetteEntity>(1450)
        for (fileName in assetFiles) {
            try {
                val rawJson = context.assets.open(fileName).bufferedReader().use { it.readText() }
                val array = JSONArray(rawJson)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    result.add(
                        VignetteEntity(
                            id = obj.getString("id"),
                            subjectTrackId = obj.getString("subjectTrackId"),
                            examTracksCsv = obj.getString("examTracksCsv"),
                            confidenceTag = obj.getString("confidenceTag"),
                            title = obj.getString("title"),
                            clinicalVignette = obj.getString("clinicalVignette"),
                            optionA = obj.optString("optionA", ""),
                            optionB = obj.optString("optionB", ""),
                            optionC = obj.optString("optionC", ""),
                            optionD = obj.optString("optionD", ""),
                            optionE = obj.optString("optionE", ""),
                            correctOption = obj.getString("correctOption"),
                            phase1ProbeHint = obj.getString("phase1ProbeHint"),
                            phase2DeductiveChain = obj.getString("phase2DeductiveChain"),
                            phase3DistractorAudit = obj.getString("phase3DistractorAudit"),
                            phase4RevisionRows = obj.getString("phase4RevisionRows"),
                            ethiopianVsInternational = obj.getString("ethiopianVsInternational"),
                            phase5SynapseLink = obj.getString("phase5SynapseLink"),
                            similarConceptFollowup = obj.getString("similarConceptFollowup"),
                            isAiGenerated = false,
                            createdAt = obj.getLong("createdAt")
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse $fileName from assets", e)
            }
        }
        return result
    }

    suspend fun toggleBookmark(noteId: String, bookmarked: Boolean) = withContext(Dispatchers.IO) {
        try {
            db.notebookNoteDao().updateBookmark(noteId, bookmarked)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to toggle bookmark", e)
        }
    }

    suspend fun saveNote(note: NotebookNoteEntity) = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                db.notebookNoteDao().insert(note)
                upsertNotesInIndex(listOf(note))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save note", e)
        }
    }

    suspend fun saveNotes(notes: List<NotebookNoteEntity>) = withContext(Dispatchers.IO) {
        try {
            if (notes.isNotEmpty()) {
                db.withTransaction {
                    db.notebookNoteDao().insertAll(notes)
                    upsertNotesInIndex(notes)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save notes batch", e)
        }
    }

    suspend fun saveVignette(vignette: VignetteEntity) = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                db.vignetteDao().insert(vignette)
                upsertVignettesInIndex(listOf(vignette))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save vignette", e)
        }
    }

    suspend fun saveVignettes(vignettes: List<VignetteEntity>) = withContext(Dispatchers.IO) {
        try {
            if (vignettes.isNotEmpty()) {
                db.withTransaction {
                    db.vignetteDao().insertAll(vignettes)
                    upsertVignettesInIndex(vignettes)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save vignettes batch", e)
        }
    }

    suspend fun getAllVignetteLeavesOnce(): List<VignetteLeafEntity> = withContext(Dispatchers.IO) {
        try {
            db.vignetteLeafDao().getAllOnce()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load vignette leaves", e)
            emptyList()
        }
    }

    suspend fun getVignetteSummariesForLeaf(leafId: String): List<LeafVignetteSummary> =
        withContext(Dispatchers.IO) {
            try {
                db.vignetteLeafDao().getVignetteSummariesForLeaf(leafId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load vignette summaries for leaf $leafId", e)
                emptyList()
            }
        }

    suspend fun saveBatchVignette(
        vignette: VignetteEntity,
        leafRow: VignetteLeafEntity
    ) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.vignetteDao().insert(vignette)
            upsertVignettesInIndex(listOf(vignette))
            db.vignetteLeafDao().insert(leafRow)
        }
    }

    suspend fun saveBatchVignetteWithMetadata(
        vignette: VignetteEntity,
        leafRow: VignetteLeafEntity,
        detail: VignetteCaseDetailEntity? = null,
        citationAudit: VignetteCitationAuditEntity? = null
    ) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.vignetteDao().insert(vignette)
            upsertVignettesInIndex(listOf(vignette))
            db.vignetteLeafDao().insert(leafRow)
            detail?.let { db.vignetteCaseDetailDao().upsert(it) }
            citationAudit?.let { db.vignetteCitationAuditDao().upsert(it) }
        }
    }

    suspend fun saveAiGeneratedVignette(
        vignette: VignetteEntity,
        provenance: AiEvidenceProvenance,
        validationWarnings: List<String> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val detail = CaseDetailJsonCodec.buildFromLegacyVignette(
            vignette = vignette,
            status = VignetteCaseDetailStatus.DRAFT
        ).copy(
            sourceFile = "ai_vignette | ${provenance.provenanceLabel} | model=${provenance.activeModelName}"
        )
        val flaggedEntries = buildList {
            add("provenance:${provenance.provenanceLabel}")
            add("model:${provenance.activeModelName}")
            addAll(validationWarnings.filter { it.isNotBlank() })
            provenance.externalSources.forEach { add("source:$it") }
            provenance.librarySources.forEach { add("library:$it") }
            provenance.externalReferences.take(5).forEach { ref ->
                add("ref:${ref.toDisplayCitation()}")
            }
            provenance.guidelineConflicts.forEach { conflict ->
                add("conflict:${conflict.topicCue} (${conflict.sourceATitle} vs ${conflict.sourceBTitle})")
            }
            provenance.claimVerificationSummary?.let { summary ->
                if (summary.summaryNote.isNotBlank()) {
                    add("claim_check:${summary.summaryNote}")
                }
            }
            if (provenance.snippetOnlyWarning) {
                add("access_warning:Snippet or metadata only — full guideline NOT reviewed")
            }
            provenance.clinicalValidationReport?.toAuditEntries()?.forEach { add(it) }
        }.distinct()
        val conflictSuffix = if (provenance.guidelineConflicts.isNotEmpty()) {
            " ${provenance.guidelineConflicts.size} guideline conflict(s) flagged."
        } else {
            ""
        }
        val auditSummary = if (provenance.usedFallbackModel) {
            "Fallback model (${provenance.activeModelName}) generated draft without external verification; guideline dates and doses require verification.$conflictSuffix"
        } else {
            "${provenance.provenanceLabel}; clinical accuracy and citations remain unverified until clinician review.$conflictSuffix"
        }
        val audit = VignetteCitationAuditEntity(
            vignetteId = vignette.id,
            citationStatus = VignetteCitationAuditStatus.UNVERIFIED_CITATION,
            flaggedCitationsJson = CaseDetailJsonCodec.encodeStringList(flaggedEntries),
            summary = auditSummary,
            auditedAt = nowMillis
        )
        db.withTransaction {
            db.vignetteDao().insert(vignette)
            upsertVignettesInIndex(listOf(vignette))
            db.vignetteCaseDetailDao().upsert(detail)
            db.vignetteCitationAuditDao().upsert(audit)
        }
    }

    suspend fun recordAttempt(
        vignetteId: String,
        subjectTrackId: String,
        selectedOption: String,
        isCorrect: Boolean,
        timeSpentSeconds: Int = 0,
        isUnanswered: Boolean = false
    ) = withContext(Dispatchers.IO) {
        try {
            db.vignetteAttemptDao().upsertAttempt(
                VignetteAttemptEntity(
                    vignetteId = vignetteId,
                    subjectTrackId = subjectTrackId,
                    selectedOption = selectedOption,
                    isCorrect = isCorrect,
                    timeSpentSeconds = timeSpentSeconds,
                    isUnanswered = isUnanswered
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to record vignette attempt", e)
        }
    }

    suspend fun recordAttemptsBatch(attempts: List<VignetteAttemptEntity>) = withContext(Dispatchers.IO) {
        try {
            if (attempts.isNotEmpty()) {
                db.vignetteAttemptDao().upsertAttempts(attempts)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to record batch attempts", e)
        }
    }

    suspend fun saveActiveTestBlock(block: ActiveTestBlockState) = withContext(Dispatchers.IO) {
        try {
            db.testBlockDao().upsert(block.toEntity())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save active test block", e)
        }
    }

    suspend fun deleteTestBlock(blockId: String) = withContext(Dispatchers.IO) {
        try {
            db.testBlockDao().deleteById(blockId)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete test block", e)
        }
    }

    suspend fun upsertWrongAnswerLog(log: WrongAnswerLogEntity) = withContext(Dispatchers.IO) {
        try {
            db.wrongAnswerLogDao().upsert(log)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to upsert wrong answer log", e)
        }
    }

    suspend fun upsertWrongAnswerLogs(logs: List<WrongAnswerLogEntity>) = withContext(Dispatchers.IO) {
        try {
            if (logs.isNotEmpty()) {
                db.wrongAnswerLogDao().upsertAll(logs)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to upsert wrong answer logs", e)
        }
    }

    suspend fun updateWrongAnswerTagAndNote(
        vignetteId: String,
        errorType: String,
        note: String
    ) = withContext(Dispatchers.IO) {
        try {
            db.wrongAnswerLogDao().updateTagAndNote(vignetteId, errorType, note)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update wrong answer tag/note", e)
        }
    }

    suspend fun deleteWrongAnswerLog(vignetteId: String) = withContext(Dispatchers.IO) {
        try {
            db.wrongAnswerLogDao().deleteById(vignetteId)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete wrong answer log", e)
        }
    }

    suspend fun saveAnkiCard(card: AnkiCardEntity) = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                db.ankiCardDao().insert(card)
                upsertAnkiCardsInIndex(listOf(card))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save Anki card", e)
        }
    }

    suspend fun saveAnkiCards(cards: List<AnkiCardEntity>) = withContext(Dispatchers.IO) {
        try {
            if (cards.isNotEmpty()) {
                db.withTransaction {
                    db.ankiCardDao().insertAll(cards)
                    upsertAnkiCardsInIndex(cards)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save Anki batch", e)
        }
    }

    suspend fun toggleAnkiMastered(id: String, mastered: Boolean) = withContext(Dispatchers.IO) {
        try {
            db.ankiCardDao().updateMastered(id, mastered)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update Anki mastered state", e)
        }
    }

    suspend fun getSrsStateV6(itemType: String, itemId: String): SrsStateV6Entity? =
        withContext(Dispatchers.IO) {
            try {
                db.srsStateV6Dao().getByKey(itemType, itemId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load SRS v6 state", e)
                null
            }
        }

    suspend fun upsertSrsStateV6(state: SrsStateV6Entity) = withContext(Dispatchers.IO) {
        try {
            db.srsStateV6Dao().upsert(state)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save SRS v6 state", e)
        }
    }

    suspend fun deleteAnkiCard(id: String) = withContext(Dispatchers.IO) {
        try {
            val existing = if (id.startsWith("import_deck_")) db.ankiCardDao().getById(id) else null
            db.withTransaction {
                db.ankiCardDao().deleteById(id)
                db.searchIndexDao().deleteByGroupAndItemId(AppSearchGroup.ANKI.name, id)
            }
            if (existing != null) {
                val deckSlug = AnkiDeckImporter.toDeckSlug(existing.subjectTrackId)
                val prefix = "import_deck_${deckSlug}_"
                if (db.ankiCardDao().getImportedCardIds().none { it.startsWith(prefix) }) {
                    AnkiDeckMediaStore.deleteDeckMediaDir(context, deckSlug)
                    AnkiImportedDeckRecordPrefs.remove(context, deckSlug)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete Anki card", e)
        }
    }

    suspend fun saveTutorMessage(message: TutorMessageEntity) = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                val insertedId = db.tutorMessageDao().insert(message)
                val resolvedId = if (message.id > 0L) message.id else insertedId
                db.searchIndexDao().deleteByGroupAndItemId(
                    AppSearchGroup.TUTOR.name,
                    resolvedId.toString()
                )
                db.searchIndexDao().insert(AppSearchEngine.toSearchIndexEntity(message, resolvedId))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save tutor message", e)
        }
    }

    suspend fun clearTutorHistory() = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                db.tutorMessageDao().clearAll()
                db.searchIndexDao().deleteByGroup(AppSearchGroup.TUTOR.name)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear tutor history", e)
        }
    }

    suspend fun saveTutorCase(tutorCase: TutorCaseEntity) = withContext(Dispatchers.IO) {
        try {
            db.tutorCaseDao().upsert(tutorCase)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save tutor case", e)
        }
    }

    suspend fun deleteTutorCase(id: String) = withContext(Dispatchers.IO) {
        try {
            db.tutorCaseDao().deleteById(id)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete tutor case", e)
        }
    }

    suspend fun saveTutorCaseToQBank(
        tutorCaseId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): SaveTutorCaseToQBankResult = withContext(Dispatchers.IO) {
        val current = db.tutorCaseDao().getById(tutorCaseId)
            ?: return@withContext SaveTutorCaseToQBankResult.NotFound(tutorCaseId)
        if (current.savedToQbank) {
            return@withContext SaveTutorCaseToQBankResult.AlreadySaved
        }

        val rawBatchJson = TutorCaseCodec.toAdapterBatchJson(current)
        val parseResult = QuestionJsonImporter.parseAndValidateBatch(
            fileName = "tutor",
            rawJson = rawBatchJson,
            nowMillis = nowMillis
        )
        if (parseResult.fatalError != null) {
            return@withContext SaveTutorCaseToQBankResult.Rejected(parseResult.fatalError)
        }
        val acceptedItem = parseResult.accepted.firstOrNull()
        if (acceptedItem == null) {
            val reasons = parseResult.rejected.firstOrNull()?.reasons
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val message = if (reasons.isNotEmpty()) {
                reasons.joinToString("\n")
            } else {
                "Could not convert this tutor case into a valid QBank vignette."
            }
            return@withContext SaveTutorCaseToQBankResult.Rejected(message)
        }

        val parsedProv = TutorCaseCodec.parseDrillDetails(current.fullResponseJson)?.evidenceProvenance
        val annotatedComparison = if (parsedProv != null &&
            !acceptedItem.vignette.ethiopianVsInternational.contains("Provenance:", ignoreCase = true)
        ) {
            listOf(
                acceptedItem.vignette.ethiopianVsInternational.trim(),
                "[Provenance: ${parsedProv.provenanceLabel}]"
            ).filter { it.isNotBlank() }.joinToString(" | ")
        } else {
            acceptedItem.vignette.ethiopianVsInternational
        }
        val finalVignette = acceptedItem.vignette.copy(
            confidenceTag = ConfidenceTag.CHECK.name,
            ethiopianVsInternational = annotatedComparison,
            isAiGenerated = true
        )
        val finalDetail = acceptedItem.detail.copy(sourceFile = "tutor")
        val finalAudit = acceptedItem.citationAudit?.let { audit ->
            if (parsedProv == null) {
                audit
            } else {
                val mergedFlags = (
                    CaseDetailJsonCodec.parseStringList(audit.flaggedCitationsJson) +
                        "provenance:${parsedProv.provenanceLabel}" +
                        "model:${parsedProv.activeModelName}" +
                        parsedProv.externalSources.map { "source:$it" } +
                        parsedProv.librarySources.map { "library:$it" }
                    ).distinct()
                audit.copy(
                    citationStatus = VignetteCitationAuditStatus.UNVERIFIED_CITATION,
                    flaggedCitationsJson = CaseDetailJsonCodec.encodeStringList(mergedFlags),
                    summary = "${parsedProv.provenanceLabel}; ${audit.summary}"
                )
            }
        }

        db.withTransaction {
            val latest = db.tutorCaseDao().getById(tutorCaseId)
                ?: return@withTransaction SaveTutorCaseToQBankResult.NotFound(tutorCaseId)
            if (latest.savedToQbank) {
                return@withTransaction SaveTutorCaseToQBankResult.AlreadySaved
            }
            if (db.vignetteDao().getById(finalVignette.id) != null) {
                db.tutorCaseDao().markSavedToQbank(tutorCaseId)
                return@withTransaction SaveTutorCaseToQBankResult.AlreadySaved
            }

            db.vignetteDao().insert(finalVignette)
            db.vignetteCaseDetailDao().upsert(finalDetail)
            finalAudit?.let { audit ->
                db.vignetteCitationAuditDao().upsert(audit)
            }
            upsertVignettesInIndex(listOf(finalVignette))
            db.tutorCaseDao().markSavedToQbank(tutorCaseId)
            SaveTutorCaseToQBankResult.Saved(finalVignette)
        }
    }

    // --- Phase 3A: My Library (strictly device-local, never uploaded to Firestore) ---

    suspend fun inspectLibraryUri(
        uri: Uri,
        subjectTrackId: String = SUBJECT_OTHER_ID
    ): LibraryUriInspection = withContext(Dispatchers.IO) {
        LibraryStorageAndExtractor.inspectUriForImport(
            context = context,
            uri = uri,
            subjectTrackId = subjectTrackId
        )
    }

    suspend fun importLibraryDocument(
        uri: Uri,
        subjectTrackId: String = SUBJECT_OTHER_ID,
        storageMode: PdfImportStorageMode = PdfImportStorageMode.KEEP_ORIGINAL,
        quality: PdfConversionQuality = PdfConversionQuality.STANDARD,
        onCopying: (String) -> Unit = {},
        onCopyProgress: (copiedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
        onExtractingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        onConvertingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        pdfSessionFactory: (Context, String) -> Result<PdfDocumentSession> = AndroidPdfDocumentSession::openFromLibrary
    ): LibraryImportOutcome = withContext(Dispatchers.IO) {
        LibraryStorageAndExtractor.importDocumentFromUri(
            context = context,
            db = db,
            uri = uri,
            subjectTrackId = subjectTrackId,
            storageMode = storageMode,
            quality = quality,
            onCopying = onCopying,
            onCopyProgress = onCopyProgress,
            onExtractingProgress = onExtractingProgress,
            onConvertingProgress = onConvertingProgress,
            pdfSessionFactory = pdfSessionFactory
        )
    }

    suspend fun resumeIncompleteLibraryImport(
        checkpoint: IncompleteLibraryImportCheckpoint,
        onExtractingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): LibraryImportOutcome = withContext(Dispatchers.IO) {
        LibraryStorageAndExtractor.resumeIncompletePdfImport(
            context = context,
            db = db,
            checkpoint = checkpoint,
            onExtractingProgress = onExtractingProgress
        )
    }

    suspend fun splitLibraryPdfDocument(
        sourceDocument: DocumentEntity,
        rangeInput: String,
        outputTitle: String,
        onProgress: (stage: PdfSplitStage, currentPage: Int, totalPages: Int) -> Unit = { _, _, _ -> }
    ): PdfSplitOutcome = withContext(Dispatchers.IO) {
        PdfPageSplitter.splitPdf(
            context = context,
            db = db,
            sourceDocument = sourceDocument,
            rangeInput = rangeInput,
            outputTitle = outputTitle,
            onProgress = onProgress
        )
    }

    suspend fun discardIncompleteLibraryImport(checkpoint: IncompleteLibraryImportCheckpoint) =
        withContext(Dispatchers.IO) {
            try {
                db.withTransaction {
                    db.searchIndexDao().deleteLibraryPagesForDocument(checkpoint.documentId)
                    db.documentDao().deletePagesForDocument(checkpoint.documentId)
                    db.documentDao().deleteDocumentById(checkpoint.documentId)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to remove incomplete library import DB rows", e)
            } finally {
                PdfPageImageStore.deleteDocumentFolder(context, checkpoint.documentId)
                LibraryStorageAndExtractor.deleteStoredFile(context, checkpoint.storedFileName)
                LibraryImportCheckpointPrefs.clear(context)
                if (IncompletePdfConversionPrefs.load(context)?.documentId == checkpoint.documentId) {
                    IncompletePdfConversionPrefs.clear(context)
                }
            }
        }

    suspend fun cleanupInterruptedPdfConversions(): Boolean = withContext(Dispatchers.IO) {
        val marker = IncompletePdfConversionPrefs.load(context)
        val diskIds = PdfPageImageStore.findInterruptedConversionDocumentIds(context)
        val targetIds = buildSet {
            if (marker != null && marker.documentId.isNotBlank()) add(marker.documentId)
            addAll(diskIds)
        }
        if (targetIds.isEmpty()) return@withContext false

        for (docId in targetIds) {
            val storedName = runCatching { db.documentDao().getDocumentById(docId)?.storedFileName }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: marker?.takeIf { it.documentId == docId }?.storedFileName?.takeIf { it.isNotBlank() }
                ?: "$docId.pdf"
            PdfPageImageStore.deleteDocumentFolder(context, docId)
            LibraryStorageAndExtractor.deleteStoredFile(context, storedName)
            runCatching {
                db.withTransaction {
                    db.searchIndexDao().deleteLibraryPagesForDocument(docId)
                    db.documentDao().deletePagesForDocument(docId)
                    db.documentDao().deleteDocumentById(docId)
                }
            }
            if (LibraryImportCheckpointPrefs.load(context)?.documentId == docId) {
                LibraryImportCheckpointPrefs.clear(context)
            }
        }
        IncompletePdfConversionPrefs.clear(context)
        true
    }

    suspend fun deleteOriginalPdfForDocument(document: DocumentEntity): DocumentDiskStorageStatus? =
        withContext(Dispatchers.IO) {
            if (!PdfPageImageStore.hasCompletedStoredPages(context, document.id)) {
                return@withContext null
            }
            val deleted = LibraryStorageAndExtractor.deleteStoredFile(context, document.storedFileName)
            if (!deleted) {
                return@withContext null
            }
            val updatedStatus = PdfPageImageStore.getDocumentDiskStatus(context, document)
            try {
                db.documentDao().updateFileSizeBytes(document.id, updatedStatus.storedPagesBytes)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update fileSizeBytes after deleting original PDF", e)
            }
            updatedStatus
        }

    suspend fun renameLibraryDocument(documentId: String, newTitle: String) = withContext(Dispatchers.IO) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return@withContext
        try {
            db.withTransaction {
                db.documentDao().updateTitle(documentId, clean)
                db.notebookNoteDao().updateSourceTitleForDocument(documentId, clean)
                db.ankiCardDao().updateSourceTitleForDocument(documentId, clean)
                upsertNotesInIndex(db.searchIndexDao().getNotesForDocument(documentId))
                upsertAnkiCardsInIndex(db.searchIndexDao().getAnkiCardsForDocument(documentId))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to rename document", e)
        }
    }

    suspend fun updateLibraryDocumentSubject(documentId: String, subjectTrackId: String) = withContext(Dispatchers.IO) {
        try {
            db.documentDao().updateSubject(documentId, subjectTrackId)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update document subject", e)
        }
    }

    suspend fun updateDocumentLastPageRead(documentId: String, page: Int) = withContext(Dispatchers.IO) {
        try {
            val safePage = page.coerceAtLeast(1)
            db.documentDao().updateLastPageRead(documentId, safePage)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update lastPageRead", e)
        }
    }

    suspend fun toggleDocumentBookmark(documentId: String, page: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            val safePage = page.coerceAtLeast(1)
            val existing = db.documentBookmarkDao().getBookmarksForDocumentOnce(documentId)
            val alreadyBookmarked = existing.any { it.page == safePage }
            if (alreadyBookmarked) {
                db.documentBookmarkDao().delete(documentId, safePage)
                false
            } else {
                db.documentBookmarkDao().insert(
                    DocumentBookmarkEntity(
                        documentId = documentId,
                        page = safePage,
                        createdAt = System.currentTimeMillis()
                    )
                )
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to toggle document bookmark", e)
            false
        }
    }

    suspend fun saveLibraryNote(
        document: DocumentEntity,
        page: Int,
        selectedText: String,
        comment: String
    ): NotebookNoteEntity? = withContext(Dispatchers.IO) {
        val excerpt = selectedText.trim().take(MAX_LIBRARY_NOTE_CHARS)
        if (excerpt.isEmpty()) return@withContext null
        val safePage = page.coerceAtLeast(1)
        val cleanComment = comment.trim().take(1000)
        val note = NotebookNoteEntity(
            id = "lib_note_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            notebookId = LIBRARY_NOTES_NOTEBOOK_ID,
            subjectTrackId = document.subjectTrackId,
            title = "${document.title} (p. $safePage)",
            speakerFaculty = document.title,
            examFocus = "Library Reader",
            primaryTopics = excerpt.lineSequence().firstOrNull()?.take(80).orEmpty(),
            auditFlag = "LOCAL_LIBRARY_NOTE",
            confidenceTag = "LOCAL",
            cleanedMarkdown = excerpt,
            auditCorrectionNote = "",
            isBookmarked = false,
            isUserIngested = false,
            createdAt = System.currentTimeMillis(),
            sourceDocumentId = document.id,
            sourcePage = safePage,
            userComment = cleanComment
        )
        return@withContext try {
            db.withTransaction {
                db.notebookNoteDao().insert(note)
                upsertNotesInIndex(listOf(note))
            }
            note
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save library note", e)
            null
        }
    }

    suspend fun updateLibraryNote(
        noteId: String,
        excerpt: String,
        comment: String
    ) = withContext(Dispatchers.IO) {
        val cleanExcerpt = excerpt.trim().take(MAX_LIBRARY_NOTE_CHARS)
        if (cleanExcerpt.isEmpty()) return@withContext
        val cleanComment = comment.trim().take(1000)
        val cleanPrimaryTopics = cleanExcerpt.lineSequence().firstOrNull()?.take(80).orEmpty()
        try {
            db.withTransaction {
                db.notebookNoteDao().updateLibraryNoteContent(noteId, cleanExcerpt, cleanComment, cleanPrimaryTopics)
                db.notebookNoteDao().getById(noteId)?.let { updated ->
                    upsertNotesInIndex(listOf(updated))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update library note", e)
        }
    }

    suspend fun deleteLibraryNote(noteId: String) = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                db.notebookNoteDao().deleteById(noteId)
                db.searchIndexDao().deleteByGroupAndItemId(AppSearchGroup.NOTES.name, noteId)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete library note", e)
        }
    }

    suspend fun createAnkiCardFromLibraryNote(
        note: NotebookNoteEntity,
        documentTitleSnapshot: String,
        front: String,
        back: String,
        track: AnkiCardTrack = AnkiCardTrack.VIGNETTE_BASIC_HTML
    ): AnkiCardEntity? = withContext(Dispatchers.IO) {
        val cleanFront = front.trim()
        val cleanBack = back.trim()
        if (cleanFront.isEmpty() || cleanBack.isEmpty()) return@withContext null
        val card = AnkiCardEntity(
            id = "lib_anki_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            track = track.name,
            subjectTrackId = note.subjectTrackId,
            front = cleanFront,
            back = cleanBack,
            extra = documentTitleSnapshot.ifBlank { note.speakerFaculty.ifBlank { "Document" } },
            confidenceTag = "LOCAL",
            isMastered = false,
            isAiGenerated = false,
            createdAt = System.currentTimeMillis(),
            sourceDocumentId = note.sourceDocumentId,
            sourcePage = note.sourcePage
        )
        return@withContext try {
            db.withTransaction {
                db.ankiCardDao().insert(card)
                upsertAnkiCardsInIndex(listOf(card))
            }
            card
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save Anki card from library note", e)
            null
        }
    }

    suspend fun deleteLibraryDocument(
        document: DocumentEntity,
        deleteNotesAndCards: Boolean = false
    ) = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                if (deleteNotesAndCards) {
                    db.searchIndexDao().deleteNotesForDocument(document.id)
                    db.searchIndexDao().deleteAnkiCardsForDocument(document.id)
                    db.notebookNoteDao().deleteBySourceDocumentId(document.id)
                    db.ankiCardDao().deleteBySourceDocumentId(document.id)
                } else {
                    // Preserve up-to-date document title snapshot on kept notes and cards
                    db.notebookNoteDao().updateSourceTitleForDocument(document.id, document.title)
                    db.ankiCardDao().updateSourceTitleForDocument(document.id, document.title)
                    upsertNotesInIndex(db.searchIndexDao().getNotesForDocument(document.id))
                    upsertAnkiCardsInIndex(db.searchIndexDao().getAnkiCardsForDocument(document.id))
                }
                db.searchIndexDao().deleteLibraryPagesForDocument(document.id)
                db.documentDao().deletePagesForDocument(document.id)
                db.documentDao().deleteDocumentById(document.id)
            }
            PdfPageImageStore.deleteDocumentFolder(context, document.id)
            LibraryStorageAndExtractor.deleteStoredFile(context, document.storedFileName)
            if (LibraryImportCheckpointPrefs.load(context)?.documentId == document.id) {
                LibraryImportCheckpointPrefs.clear(context)
            }
            if (IncompletePdfConversionPrefs.load(context)?.documentId == document.id) {
                IncompletePdfConversionPrefs.clear(context)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete library document", e)
        }
    }

    suspend fun saveDocumentSummary(
        documentId: String,
        startPage: Int,
        endPage: Int,
        summaryText: String
    ): DocumentSummaryEntity? = withContext(Dispatchers.IO) {
        val cleanText = summaryText.trim()
        if (cleanText.isEmpty()) return@withContext null
        val summary = DocumentSummaryEntity(
            id = "lib_sum_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            documentId = documentId,
            startPage = startPage.coerceAtLeast(1),
            endPage = endPage.coerceAtLeast(startPage.coerceAtLeast(1)),
            createdAt = System.currentTimeMillis(),
            text = cleanText
        )
        return@withContext try {
            db.documentSummaryDao().insert(summary)
            summary
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save local summary", e)
            null
        }
    }

    suspend fun deleteDocumentSummary(summaryId: String) = withContext(Dispatchers.IO) {
        try {
            db.documentSummaryDao().deleteById(summaryId)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete local summary", e)
        }
    }

    suspend fun searchLibraryDocuments(query: String): List<LibrarySearchResult> = withContext(Dispatchers.IO) {
        val trimmed = AppSearchEngine.normalizeQuery(query)
        val ftsQuery = AppSearchEngine.buildFtsMatchQuery(trimmed)
        if (trimmed.isEmpty() || ftsQuery.isEmpty()) return@withContext emptyList()
        try {
            val rows = db.documentDao().searchPagesPaginated(ftsQuery, trimmed, 100, 0)
            LibraryStorageAndExtractor.toSearchResults(rows, trimmed)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to search library documents", e)
            emptyList()
        }
    }

    // --- Phase 3E: Knowledge JSON Import (local-only, deterministic IDs) ---

    suspend fun saveImportedKnowledge(
        notes: List<NotebookNoteEntity>,
        ankiCards: List<AnkiCardEntity>
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                if (notes.isNotEmpty()) {
                    db.notebookNoteDao().insertAll(notes)
                    upsertNotesInIndex(notes)
                }
                if (ankiCards.isNotEmpty()) {
                    db.ankiCardDao().insertAll(ankiCards)
                    upsertAnkiCardsInIndex(ankiCards)
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save imported knowledge batch", e)
            false
        }
    }

    suspend fun saveImportedAnkiDeck(
        deckSlug: String,
        cards: List<AnkiCardEntity>,
        stagedMediaDir: File? = null,
        deckName: String? = null,
        sourceFormat: AnkiDeckSourceFormat? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val prefix = "import_deck_${deckSlug}_"
        try {
            db.withTransaction {
                db.ankiCardDao().deleteByIdPrefix(prefix)
                db.searchIndexDao().deleteByGroupAndItemIdPrefix(AppSearchGroup.ANKI.name, prefix)
            }
            if (cards.isNotEmpty()) {
                cards.chunked(ANKI_DB_BATCH_SIZE).forEach { batch ->
                    currentCoroutineContext().ensureActive()
                    db.withTransaction {
                        db.ankiCardDao().insertAll(batch)
                        db.searchIndexDao().insertAll(batch.map { AppSearchEngine.toSearchIndexEntity(it) })
                    }
                }
            }
            AnkiDeckMediaStore.promoteStagedMediaToDeck(context, stagedMediaDir, deckSlug)
            val resolvedName = deckName?.takeIf { it.isNotBlank() }
                ?: cards.firstOrNull()?.subjectTrackId?.takeIf { it.isNotBlank() }
                ?: deckSlug
            val resolvedSource = sourceFormat ?: inferDeckSourceFormat(cards)
            AnkiImportedDeckRecordPrefs.upsert(
                context,
                AnkiImportedDeckRecord(
                    deckSlug = deckSlug,
                    deckName = resolvedName,
                    sourceFormat = resolvedSource,
                    hasClozeCards = cards.any { AnkiCardTrack.isClozeTrack(it.track) },
                    hasBasicCards = cards.any { !AnkiCardTrack.isClozeTrack(it.track) },
                    cardCount = cards.size,
                    importedAtMillis = System.currentTimeMillis()
                )
            )
            true
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                cleanupInterruptedAnkiImport(deckSlug = deckSlug, deleteSavedDeckMedia = false)
                AnkiDeckMediaStore.deleteStagedDir(stagedMediaDir)
            }
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save imported Anki deck ($deckSlug)", e)
            cleanupInterruptedAnkiImport(deckSlug = deckSlug, deleteSavedDeckMedia = false)
            AnkiDeckMediaStore.deleteStagedDir(stagedMediaDir)
            false
        }
    }

    suspend fun saveImportedAnkiDeckStreamed(
        deckSlug: String,
        draft: AnkiDeckImportDraft,
        batchSize: Int = ANKI_DB_BATCH_SIZE,
        onSavingProgress: (savedCount: Int, totalCount: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        val prefix = "import_deck_${deckSlug}_"
        var savedSoFar = 0
        try {
            db.withTransaction {
                db.ankiCardDao().deleteByIdPrefix(prefix)
                db.searchIndexDao().deleteByGroupAndItemIdPrefix(AppSearchGroup.ANKI.name, prefix)
            }

            AnkiDeckImporter.streamAnkiCardBatches(
                draft = draft,
                batchSize = batchSize
            ) { batch ->
                currentCoroutineContext().ensureActive()
                if (batch.isNotEmpty()) {
                    db.withTransaction {
                        db.ankiCardDao().insertAll(batch)
                        db.searchIndexDao().insertAll(batch.map { AppSearchEngine.toSearchIndexEntity(it) })
                    }
                    savedSoFar += batch.size
                    onSavingProgress(savedSoFar, maxOf(draft.totalCardCount, savedSoFar))
                }
            }

            AnkiDeckMediaStore.promoteStagedMediaToDeck(context, draft.stagedMediaDir, deckSlug)
            AnkiImportedDeckRecordPrefs.upsert(
                context,
                AnkiImportedDeckRecord(
                    deckSlug = deckSlug,
                    deckName = draft.deckName,
                    sourceFormat = draft.sourceFormat,
                    hasClozeCards = draft.hasClozeCards,
                    hasBasicCards = draft.hasBasicCards,
                    cardCount = savedSoFar,
                    importedAtMillis = System.currentTimeMillis()
                )
            )
            savedSoFar
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
                cleanupInterruptedAnkiImport(deckSlug = deckSlug, deleteSavedDeckMedia = true)
            }
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Failed streamed Anki deck save ($deckSlug)", e)
            AnkiDeckImporter.cleanupDraftTempFiles(draft, deleteStagedMedia = true)
            cleanupInterruptedAnkiImport(deckSlug = deckSlug, deleteSavedDeckMedia = true)
            -1
        }
    }

    suspend fun deleteImportedAnkiDeck(deckSlug: String): Int = withContext(Dispatchers.IO) {
        val prefix = "import_deck_${deckSlug}_"
        try {
            val deletedCount = db.withTransaction {
                val removed = db.ankiCardDao().deleteByIdPrefix(prefix)
                db.searchIndexDao().deleteImportedByGroup(AppSearchGroup.ANKI.name)
                val remainingImported = db.ankiCardDao().getAllOnce()
                    .filter { it.id.startsWith("import_") }
                upsertAnkiCardsInIndex(remainingImported)
                removed
            }
            AnkiDeckMediaStore.deleteDeckMediaDir(context, deckSlug)
            AnkiImportedDeckRecordPrefs.remove(context, deckSlug)
            deletedCount
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete imported Anki deck ($deckSlug)", e)
            0
        }
    }

    private fun inferDeckSourceFormat(cards: List<AnkiCardEntity>): AnkiDeckSourceFormat {
        val tracks = cards.mapNotNull { AnkiCardTrack.fromName(it.track) }
        return when {
            tracks.any { it == AnkiCardTrack.APKG_CLOZE || it == AnkiCardTrack.APKG_BASIC } ->
                AnkiDeckSourceFormat.APKG
            tracks.any { it == AnkiCardTrack.TSV_CLOZE || it == AnkiCardTrack.TSV_BASIC } ->
                AnkiDeckSourceFormat.TSV
            tracks.any { it == AnkiCardTrack.CSV_CLOZE || it == AnkiCardTrack.CSV_BASIC } ->
                AnkiDeckSourceFormat.CSV
            else -> AnkiDeckSourceFormat.APKG
        }
    }

    suspend fun cleanupInterruptedAnkiImport(
        deckSlug: String?,
        deleteSavedDeckMedia: Boolean = true
    ) = withContext(Dispatchers.IO) {
        try {
            AnkiDeckImporter.cleanupLeftoverTempFiles(context.cacheDir)
            if (!deckSlug.isNullOrBlank()) {
                val prefix = "import_deck_${deckSlug}_"
                db.withTransaction {
                    db.ankiCardDao().deleteByIdPrefix(prefix)
                    db.searchIndexDao().deleteByGroupAndItemIdPrefix(AppSearchGroup.ANKI.name, prefix)
                }
                if (deleteSavedDeckMedia) {
                    AnkiDeckMediaStore.deleteDeckMediaDir(context, deckSlug)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clean up interrupted Anki import ($deckSlug)", e)
        }
    }

    suspend fun moveImportedNoteToNotebook(
        noteId: String,
        targetNotebookId: String
    ): Boolean = withContext(Dispatchers.IO) {
        val spec = SeedNotebookData.notebookSpecs.firstOrNull { it.id == targetNotebookId }
            ?: return@withContext false
        try {
            val existing = db.notebookNoteDao().getById(noteId) ?: return@withContext false
            val updated = existing.copy(
                notebookId = spec.id,
                subjectTrackId = spec.subjectTrack.id
            )
            db.withTransaction {
                db.notebookNoteDao().insert(updated)
                upsertNotesInIndex(listOf(updated))
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to move imported note $noteId to $targetNotebookId", e)
            false
        }
    }

    suspend fun getImportedKnowledgeIds(): ImportedKnowledgeIds = withContext(Dispatchers.IO) {
        try {
            ImportedKnowledgeIds(
                noteIds = db.notebookNoteDao().getImportedNoteIds(),
                cardIds = db.ankiCardDao().getImportedCardIds()
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query imported knowledge IDs", e)
            ImportedKnowledgeIds(emptyList(), emptyList())
        }
    }

    suspend fun removeImportedKnowledge(): ImportedKnowledgeRemovalResult = withContext(Dispatchers.IO) {
        try {
            val deckSlugs = db.ankiCardDao().getAllOnce()
                .filter { it.id.startsWith("import_deck_") }
                .map { AnkiDeckImporter.toDeckSlug(it.subjectTrackId) }
                .distinct()
            val result = db.withTransaction {
                val notesRemoved = db.notebookNoteDao().deleteImportedNotes()
                val cardsRemoved = db.ankiCardDao().deleteImportedCards()
                db.searchIndexDao().deleteImportedByGroup(AppSearchGroup.NOTES.name)
                db.searchIndexDao().deleteImportedByGroup(AppSearchGroup.ANKI.name)
                ImportedKnowledgeRemovalResult(
                    notesRemoved = notesRemoved,
                    cardsRemoved = cardsRemoved
                )
            }
            AnkiDeckMediaStore.deleteAllImportedDeckMedia(context, deckSlugs)
            AnkiImportedDeckRecordPrefs.clearAll(context)
            result
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove imported knowledge from Room", e)
            ImportedKnowledgeRemovalResult(notesRemoved = 0, cardsRemoved = 0)
        }
    }

    // --- Phase 3L + FTS4: App-Wide Search & Index Maintenance ---

    private suspend fun upsertVignettesInIndex(vignettes: List<VignetteEntity>) {
        if (vignettes.isEmpty()) return
        vignettes.map { it.id }.chunked(400).forEach { idBatch ->
            db.searchIndexDao().deleteByGroupAndItemIds(AppSearchGroup.QBANK.name, idBatch)
        }
        vignettes.map { AppSearchEngine.toSearchIndexEntity(it) }.chunked(400).forEach { batch ->
            db.searchIndexDao().insertAll(batch)
        }
    }

    private suspend fun upsertNotesInIndex(notes: List<NotebookNoteEntity>) {
        val indexable = notes.mapNotNull { AppSearchEngine.toSearchIndexEntity(it) }
        if (indexable.isEmpty()) return
        indexable.map { it.itemId }.chunked(400).forEach { idBatch ->
            db.searchIndexDao().deleteByGroupAndItemIds(AppSearchGroup.NOTES.name, idBatch)
        }
        indexable.chunked(400).forEach { batch ->
            db.searchIndexDao().insertAll(batch)
        }
    }

    private suspend fun upsertAnkiCardsInIndex(cards: List<AnkiCardEntity>) {
        if (cards.isEmpty()) return
        cards.map { it.id }.chunked(400).forEach { idBatch ->
            db.searchIndexDao().deleteByGroupAndItemIds(AppSearchGroup.ANKI.name, idBatch)
        }
        cards.map { AppSearchEngine.toSearchIndexEntity(it) }.chunked(400).forEach { batch ->
            db.searchIndexDao().insertAll(batch)
        }
    }

    suspend fun rebuildSearchIndex(): Int = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.searchIndexDao().clearAll()
            db.searchIndexDao().rebuildQBankFromExisting()
            db.searchIndexDao().rebuildNotesFromExisting()
            db.searchIndexDao().rebuildLibraryPagesFromExisting()
            db.searchIndexDao().rebuildAnkiFromExisting()
            db.searchIndexDao().rebuildTutorFromExisting()
            db.searchIndexDao().count()
        }
    }

    fun isTutorStorageScopedTo(expectedUserId: String?): Boolean {
        val storedUid = context.getSharedPreferences(PREFS_SYNC_META, Context.MODE_PRIVATE)
            .getString(KEY_LAST_UID, null)
        return if (expectedUserId.isNullOrBlank()) {
            storedUid == null || storedUid == GUEST_UID
        } else {
            storedUid == null || storedUid == GUEST_UID || storedUid == expectedUserId
        }
    }

    suspend fun searchAppWideAll(
        query: String,
        allowTutorSearch: Boolean = true,
        limitPerGroup: Int = APP_SEARCH_GROUP_PAGE_SIZE
    ): Map<AppSearchGroup, AppSearchGroupState> = withContext(Dispatchers.IO) {
        val cleanQuery = AppSearchEngine.normalizeQuery(query)
        val ftsQuery = AppSearchEngine.buildFtsMatchQuery(cleanQuery)
        if (cleanQuery.isEmpty() || ftsQuery.isEmpty()) return@withContext emptyMap()

        val result = linkedMapOf<AppSearchGroup, AppSearchGroupState>()
        for (group in AppSearchGroup.entries) {
            val state = searchSingleGroupInternal(
                group = group,
                ftsQuery = ftsQuery,
                cleanQuery = cleanQuery,
                limit = limitPerGroup,
                offset = 0,
                knownTotalCount = null,
                allowTutorSearch = allowTutorSearch
            )
            result[group] = state
        }
        result
    }

    suspend fun searchAppWideGroup(
        group: AppSearchGroup,
        query: String,
        limit: Int = APP_SEARCH_GROUP_PAGE_SIZE,
        offset: Int = 0,
        knownTotalCount: Int? = null,
        allowTutorSearch: Boolean = true
    ): AppSearchGroupState = withContext(Dispatchers.IO) {
        val cleanQuery = AppSearchEngine.normalizeQuery(query)
        val ftsQuery = AppSearchEngine.buildFtsMatchQuery(cleanQuery)
        if (cleanQuery.isEmpty() || ftsQuery.isEmpty()) {
            return@withContext AppSearchGroupState(group = group)
        }
        searchSingleGroupInternal(
            group = group,
            ftsQuery = ftsQuery,
            cleanQuery = cleanQuery,
            limit = limit,
            offset = offset,
            knownTotalCount = knownTotalCount,
            allowTutorSearch = allowTutorSearch
        )
    }

    private suspend fun searchSingleGroupInternal(
        group: AppSearchGroup,
        ftsQuery: String,
        cleanQuery: String,
        limit: Int,
        offset: Int,
        knownTotalCount: Int?,
        allowTutorSearch: Boolean
    ): AppSearchGroupState {
        val safeLimit = limit.coerceAtLeast(1)
        val safeOffset = offset.coerceAtLeast(0)
        val fetchLimit = safeLimit + 1

        return try {
            when (group) {
                AppSearchGroup.QBANK -> {
                    val rows = db.vignetteDao().searchVignettesPaginated(ftsQuery, cleanQuery, fetchLimit, safeOffset)
                    val hasMore = rows.size > safeLimit
                    val pageRows = if (hasMore) rows.take(safeLimit) else rows
                    val total = when {
                        !hasMore -> safeOffset + pageRows.size
                        knownTotalCount != null -> knownTotalCount
                        else -> db.vignetteDao().countMatchingVignettes(ftsQuery, cleanQuery)
                    }
                    AppSearchGroupState(
                        group = group,
                        items = pageRows.map { AppSearchEngine.fromVignetteRow(it, cleanQuery) },
                        totalCount = total,
                        hasMore = hasMore
                    )
                }

                AppSearchGroup.NOTES -> {
                    val rows = db.notebookNoteDao().searchNotesPaginated(ftsQuery, cleanQuery, fetchLimit, safeOffset)
                    val hasMore = rows.size > safeLimit
                    val pageRows = if (hasMore) rows.take(safeLimit) else rows
                    val total = when {
                        !hasMore -> safeOffset + pageRows.size
                        knownTotalCount != null -> knownTotalCount
                        else -> db.notebookNoteDao().countMatchingNotes(ftsQuery, cleanQuery)
                    }
                    AppSearchGroupState(
                        group = group,
                        items = pageRows.map { AppSearchEngine.fromNotebookNoteRow(it, cleanQuery) },
                        totalCount = total,
                        hasMore = hasMore
                    )
                }

                AppSearchGroup.LIBRARY_PAGES -> {
                    val rows = db.documentDao().searchPagesPaginated(ftsQuery, cleanQuery, fetchLimit, safeOffset)
                    val hasMore = rows.size > safeLimit
                    val pageRows = if (hasMore) rows.take(safeLimit) else rows
                    val total = when {
                        !hasMore -> safeOffset + pageRows.size
                        knownTotalCount != null -> knownTotalCount
                        else -> db.documentDao().countMatchingPages(ftsQuery, cleanQuery)
                    }
                    AppSearchGroupState(
                        group = group,
                        items = pageRows.map { AppSearchEngine.fromDocumentPageRow(it, cleanQuery) },
                        totalCount = total,
                        hasMore = hasMore
                    )
                }

                AppSearchGroup.ANKI -> {
                    val rows = db.ankiCardDao().searchCardsPaginated(ftsQuery, cleanQuery, fetchLimit, safeOffset)
                    val hasMore = rows.size > safeLimit
                    val pageRows = if (hasMore) rows.take(safeLimit) else rows
                    val total = when {
                        !hasMore -> safeOffset + pageRows.size
                        knownTotalCount != null -> knownTotalCount
                        else -> db.ankiCardDao().countMatchingCards(ftsQuery, cleanQuery)
                    }
                    AppSearchGroupState(
                        group = group,
                        items = pageRows.map { AppSearchEngine.fromAnkiRow(it, cleanQuery) },
                        totalCount = total,
                        hasMore = hasMore
                    )
                }

                AppSearchGroup.TUTOR -> {
                    if (!allowTutorSearch) {
                        return AppSearchGroupState(group = group)
                    }
                    val rows = db.tutorMessageDao().searchMessagesPaginated(ftsQuery, cleanQuery, fetchLimit, safeOffset)
                    val hasMore = rows.size > safeLimit
                    val pageRows = if (hasMore) rows.take(safeLimit) else rows
                    val total = when {
                        !hasMore -> safeOffset + pageRows.size
                        knownTotalCount != null -> knownTotalCount
                        else -> db.tutorMessageDao().countMatchingMessages(ftsQuery, cleanQuery)
                    }
                    AppSearchGroupState(
                        group = group,
                        items = pageRows.map { AppSearchEngine.fromTutorRow(it, cleanQuery) },
                        totalCount = total,
                        hasMore = hasMore
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed app-wide search for group $group", e)
            AppSearchGroupState(group = group)
        }
    }

    // --- Phase 4: Local Question Bank JSON Import & Clinician Verification ---

    suspend fun importQuestionJsonBatch(
        fileName: String,
        rawJson: String,
        nowMillis: Long = System.currentTimeMillis()
    ): QuestionBatchImportReport = withContext(Dispatchers.IO) {
        val parseResult = QuestionJsonImporter.parseAndValidateBatch(
            fileName = fileName,
            rawJson = rawJson,
            nowMillis = nowMillis
        )
        if (parseResult.fatalError != null) {
            return@withContext QuestionBatchImportReport(
                fileName = fileName,
                totalItemsInFile = parseResult.totalItemsInFile,
                importedCount = 0,
                replacedCount = 0,
                skippedCount = parseResult.rejected.size,
                rejected = parseResult.rejected,
                fatalError = parseResult.fatalError
            )
        }

        db.withTransaction {
            val toInsertVignettes = mutableListOf<VignetteEntity>()
            val toInsertDetails = mutableListOf<VignetteCaseDetailEntity>()
            val toInsertAudits = mutableListOf<VignetteCitationAuditEntity>()
            val citationWarnings = mutableListOf<CitationWarningItem>()
            val allRejected = parseResult.rejected.toMutableList()
            var importedCount = 0
            var replacedCount = 0

            for (item in parseResult.accepted) {
                val id = item.vignette.id
                val existingDetail = db.vignetteCaseDetailDao().getById(id)
                if (existingDetail != null &&
                    effectiveVerificationStatus(existingDetail) == VignetteCaseDetailStatus.CLINICIAN_VERIFIED
                ) {
                    allRejected.add(
                        RejectedQuestionItem(
                            itemIndex = item.detail.sourceItemNo,
                            questionId = id,
                            title = item.vignette.title,
                            reasons = listOf(
                                "Existing question '$id' is CLINICIAN_VERIFIED and cannot be overwritten."
                            )
                        )
                    )
                    continue
                }
                val existingVignette = db.vignetteDao().getById(id)
                if (existingVignette != null) {
                    replacedCount++
                } else {
                    importedCount++
                }
                toInsertVignettes.add(item.vignette)
                toInsertDetails.add(item.detail)
                item.citationAudit?.let { audit ->
                    toInsertAudits.add(audit)
                    if (audit.citationStatus == VignetteCitationAuditStatus.UNVERIFIED_CITATION) {
                        citationWarnings.add(
                            CitationWarningItem(
                                questionId = id,
                                title = item.vignette.title,
                                flaggedCitations = CaseDetailJsonCodec.parseStringList(audit.flaggedCitationsJson),
                                summary = audit.summary
                            )
                        )
                    }
                }
            }

            if (toInsertVignettes.isNotEmpty()) {
                db.vignetteDao().insertAll(toInsertVignettes)
                db.vignetteCaseDetailDao().upsertAll(toInsertDetails)
                if (toInsertAudits.isNotEmpty()) {
                    db.vignetteCitationAuditDao().upsertAll(toInsertAudits)
                }
                upsertVignettesInIndex(toInsertVignettes)
            }

            QuestionBatchImportReport(
                fileName = fileName,
                totalItemsInFile = parseResult.totalItemsInFile,
                importedCount = importedCount,
                replacedCount = replacedCount,
                skippedCount = allRejected.size,
                rejected = allRejected.sortedBy { it.itemIndex },
                fatalError = null,
                citationWarnings = citationWarnings
            )
        }
    }

    suspend fun markVignetteClinicianVerified(
        vignetteId: String,
        verifiedBy: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanName = verifiedBy.trim()
        if (cleanName.isEmpty()) return@withContext false

        db.withTransaction {
            val vignette = db.vignetteDao().getById(vignetteId) ?: return@withTransaction false
            val existingDetail = db.vignetteCaseDetailDao().getById(vignetteId)
            val updated = existingDetail?.copy(
                status = VignetteCaseDetailStatus.CLINICIAN_VERIFIED,
                verifiedBy = cleanName,
                verifiedOn = nowMillis
            ) ?: CaseDetailJsonCodec.buildFromLegacyVignette(
                vignette = vignette,
                status = VignetteCaseDetailStatus.CLINICIAN_VERIFIED,
                verifiedBy = cleanName,
                verifiedOn = nowMillis
            )
            db.vignetteCaseDetailDao().upsert(updated)
            true
        }
    }

    suspend fun retireVignette(
        vignetteId: String,
        updatedBy: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanBy = updatedBy.trim()
        db.withTransaction {
            val vignette = db.vignetteDao().getById(vignetteId) ?: return@withTransaction false
            val existingDetail = db.vignetteCaseDetailDao().getById(vignetteId)
            val updated = existingDetail?.copy(
                status = VignetteCaseDetailStatus.RETIRED,
                verifiedBy = cleanBy.ifBlank { existingDetail.verifiedBy },
                verifiedOn = nowMillis
            ) ?: CaseDetailJsonCodec.buildFromLegacyVignette(
                vignette = vignette,
                status = VignetteCaseDetailStatus.RETIRED,
                verifiedBy = cleanBy,
                verifiedOn = nowMillis
            )
            db.vignetteCaseDetailDao().upsert(updated)
            true
        }
    }
}

fun SrsStateV6Entity.toSrsMemoryState(): SrsMemoryState {
    return SrsMemoryState(
        stability = stability,
        difficulty = difficulty,
        retrievability = retrievability,
        lastReviewAtMillis = lastReviewAtMillis,
        nextDueAtMillis = nextDueAtMillis,
        intervalDays = intervalDays,
        reps = reps,
        lapses = lapses,
        lastGrade = lastGrade
    )
}

fun SrsMemoryState.toSrsStateV6Entity(itemType: String, itemId: String): SrsStateV6Entity {
    return SrsStateV6Entity(
        itemType = itemType,
        itemId = itemId,
        stability = stability,
        difficulty = difficulty,
        retrievability = retrievability,
        lastReviewAtMillis = lastReviewAtMillis,
        nextDueAtMillis = nextDueAtMillis,
        intervalDays = intervalDays,
        reps = reps,
        lapses = lapses,
        lastGrade = lastGrade
    )
}
