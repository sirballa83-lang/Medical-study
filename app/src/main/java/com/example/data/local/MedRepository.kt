package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.data.model.ExamTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray

private const val TAG = "MedRepository"
private const val EXPECTED_BASE_VIGNETTE_COUNT = 609 // 10 Step 3 + 599 ERMP
private const val PREFS_SYNC_META = "med_mastery_sync_meta"
private const val KEY_LAST_UID = "last_synced_uid"
private const val KEY_GUEST_EXAM_TRACK = "guest_exam_track"
private const val GUEST_UID = "__GUEST__"

data class GuestDataSnapshot(
    val attempts: List<VignetteAttemptEntity>,
    val notesToSync: List<NotebookNoteEntity>,
    val customVignettes: List<VignetteEntity>,
    val ankiCardsToSync: List<AnkiCardEntity>,
    val tutorMessages: List<TutorMessageEntity>,
    val selectedExamTrack: ExamTrack?
)

class MedRepository(
    private val db: MedMasteryDatabase,
    private val context: Context
) {

    val allNotes: Flow<List<NotebookNoteEntity>> = db.notebookNoteDao().observeAllNotes()
    val allVignettes: Flow<List<VignetteEntity>> = db.vignetteDao().observeAllVignettes()
    val allAttempts: Flow<List<VignetteAttemptEntity>> = db.vignetteAttemptDao().observeAllAttempts()
    val allAnkiCards: Flow<List<AnkiCardEntity>> = db.ankiCardDao().observeAllCards()
    val tutorMessages: Flow<List<TutorMessageEntity>> = db.tutorMessageDao().observeMessages()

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
        val notesToSync = db.notebookNoteDao().getAllOnce().filter { it.isBookmarked || it.isUserIngested }
        val customVignettes = db.vignetteDao().getAllOnce().filter { it.isAiGenerated }
        val ankiCardsToSync = db.ankiCardDao().getAllOnce().filter { it.isMastered || it.isAiGenerated }
        val tutorMsgs = db.tutorMessageDao().getAllOnce()
        val guestTrack = getSavedGuestExamTrackOrNull()
        GuestDataSnapshot(
            attempts = attempts,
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
        db.vignetteAttemptDao().clearAll()
        db.tutorMessageDao().clearAll()
        db.notebookNoteDao().resetAllBookmarks()
        db.notebookNoteDao().deleteUserIngested()
        db.vignetteDao().deleteAiGenerated()
        db.ankiCardDao().resetAllMastered()
        db.ankiCardDao().deleteAiGenerated()
    }

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        try {
            if (db.notebookNoteDao().count() == 0) {
                db.notebookNoteDao().insertAll(SeedNotebookData.seedNotes)
            }
            if (db.vignetteDao().count() < EXPECTED_BASE_VIGNETTE_COUNT) {
                db.vignetteDao().insertMissingVignettes(SeedVignetteAndAnkiData.seedVignettes)
                val ermpVignettes = loadErmpVignettesFromAssets()
                if (ermpVignettes.isNotEmpty()) {
                    ermpVignettes.chunked(100).forEach { batch ->
                        db.vignetteDao().insertMissingVignettes(batch)
                    }
                }
            }
            if (db.ankiCardDao().count() == 0) {
                db.ankiCardDao().insertAll(SeedVignetteAndAnkiData.seedAnkiCards)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to seed local Room database", e)
        }
    }

    suspend fun applyCloudAttempts(attempts: List<VignetteAttemptEntity>) = withContext(Dispatchers.IO) {
        try {
            if (attempts.isNotEmpty()) {
                db.vignetteAttemptDao().upsertAttempts(attempts)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud attempts to Room", e)
        }
    }

    suspend fun applyCloudNotes(notes: List<NotebookNoteEntity>) = withContext(Dispatchers.IO) {
        try {
            if (notes.isNotEmpty()) {
                db.notebookNoteDao().insertAll(notes)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud notes to Room", e)
        }
    }

    suspend fun applyCloudVignettes(vignettes: List<VignetteEntity>) = withContext(Dispatchers.IO) {
        try {
            if (vignettes.isNotEmpty()) {
                db.vignetteDao().insertAll(vignettes)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud vignettes to Room", e)
        }
    }

    suspend fun applyCloudAnkiCards(cards: List<AnkiCardEntity>) = withContext(Dispatchers.IO) {
        try {
            if (cards.isNotEmpty()) {
                db.ankiCardDao().insertAll(cards)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply cloud Anki cards to Room", e)
        }
    }

    suspend fun replaceTutorMessagesFromCloud(messages: List<TutorMessageEntity>) = withContext(Dispatchers.IO) {
        try {
            db.tutorMessageDao().clearAll()
            if (messages.isNotEmpty()) {
                db.tutorMessageDao().insertAll(messages)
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
        return try {
            val rawJson = context.assets.open("ermp_vignettes.json").bufferedReader().use { it.readText() }
            val array = JSONArray(rawJson)
            val result = ArrayList<VignetteEntity>(array.length())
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
            result
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse ermp_vignettes.json from assets", e)
            emptyList()
        }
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
            db.notebookNoteDao().insert(note)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save note", e)
        }
    }

    suspend fun saveVignette(vignette: VignetteEntity) = withContext(Dispatchers.IO) {
        try {
            db.vignetteDao().insert(vignette)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save vignette", e)
        }
    }

    suspend fun recordAttempt(
        vignetteId: String,
        subjectTrackId: String,
        selectedOption: String,
        isCorrect: Boolean
    ) = withContext(Dispatchers.IO) {
        try {
            db.vignetteAttemptDao().upsertAttempt(
                VignetteAttemptEntity(
                    vignetteId = vignetteId,
                    subjectTrackId = subjectTrackId,
                    selectedOption = selectedOption,
                    isCorrect = isCorrect
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to record vignette attempt", e)
        }
    }

    suspend fun saveAnkiCard(card: AnkiCardEntity) = withContext(Dispatchers.IO) {
        try {
            db.ankiCardDao().insert(card)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save Anki card", e)
        }
    }

    suspend fun saveAnkiCards(cards: List<AnkiCardEntity>) = withContext(Dispatchers.IO) {
        try {
            db.ankiCardDao().insertAll(cards)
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

    suspend fun deleteAnkiCard(id: String) = withContext(Dispatchers.IO) {
        try {
            db.ankiCardDao().deleteById(id)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete Anki card", e)
        }
    }

    suspend fun saveTutorMessage(message: TutorMessageEntity) = withContext(Dispatchers.IO) {
        try {
            db.tutorMessageDao().insert(message)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save tutor message", e)
        }
    }

    suspend fun clearTutorHistory() = withContext(Dispatchers.IO) {
        try {
            db.tutorMessageDao().clearAll()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear tutor history", e)
        }
    }
}
