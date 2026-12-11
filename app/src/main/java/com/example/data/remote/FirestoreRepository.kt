package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.local.AnkiCardEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.ExamTrack
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private val SAFE_DOC_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")

interface ImportedKnowledgeCloudCleaner {
    suspend fun deleteImportedKnowledge(
        noteIds: List<String> = emptyList(),
        cardIds: List<String> = emptyList()
    ): Result<Int>
}

class FirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : ImportedKnowledgeCloudCleaner {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
        return cleaned.ifBlank { UUID.randomUUID().toString() }
    }

    private fun validateId(id: String, label: String) {
        require(SAFE_DOC_ID_REGEX.matches(id)) {
            "$label must match ^[a-zA-Z0-9_-]{1,128}$"
        }
    }

    private fun <T> Flow<T>.wrapFirestoreFlowErrors(
        uid: String,
        operationType: OperationType,
        path: String
    ): Flow<T> = this.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw (firestoreError ?: error)
    }

    fun observeUserProfile(userId: String): Flow<FirestoreUserProfile?> {
        if (userId.isBlank()) return flowOf(null)
        val path = "users/$userId"
        return db.collection("users").document(userId)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(FirestoreUserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
            }
            .wrapFirestoreFlowErrors(userId, OperationType.GET, path)
    }

    fun observeAttempts(userId: String): Flow<List<FirestoreAttempt>> {
        if (userId.isBlank()) return flowOf(emptyList())
        val path = "users/$userId/attempts"
        return db.collection("users").document(userId).collection("attempts")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(FirestoreAttempt::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .wrapFirestoreFlowErrors(userId, OperationType.LIST, path)
    }

    fun observeNotes(userId: String): Flow<List<FirestoreNote>> {
        if (userId.isBlank()) return flowOf(emptyList())
        val path = "users/$userId/notes"
        return db.collection("users").document(userId).collection("notes")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(FirestoreNote::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .wrapFirestoreFlowErrors(userId, OperationType.LIST, path)
    }

    fun observeCustomVignettes(userId: String): Flow<List<FirestoreVignette>> {
        if (userId.isBlank()) return flowOf(emptyList())
        val path = "users/$userId/vignettes"
        return db.collection("users").document(userId).collection("vignettes")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(FirestoreVignette::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .wrapFirestoreFlowErrors(userId, OperationType.LIST, path)
    }

    fun observeAnkiCards(userId: String): Flow<List<FirestoreAnkiCard>> {
        if (userId.isBlank()) return flowOf(emptyList())
        val path = "users/$userId/anki_cards"
        return db.collection("users").document(userId).collection("anki_cards")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(FirestoreAnkiCard::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .wrapFirestoreFlowErrors(userId, OperationType.LIST, path)
    }

    fun observeTutorMessages(userId: String): Flow<List<FirestoreTutorMessage>> {
        if (userId.isBlank()) return flowOf(emptyList())
        val path = "users/$userId/tutor_messages"
        return db.collection("users").document(userId).collection("tutor_messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(FirestoreTutorMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .wrapFirestoreFlowErrors(userId, OperationType.LIST, path)
    }

    suspend fun ensureUserProfile(
        displayName: String,
        email: String,
        defaultTrack: ExamTrack
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            validateId(uid, "userId")
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val safeName = displayName.trim().ifBlank { "Med Mastery Learner" }.take(120)
            val safeEmail = email.trim().take(200)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "selectedExamTrack" to defaultTrack.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "email" to safeEmail,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateSelectedExamTrack(track: ExamTrack): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            validateId(uid, "userId")
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "selectedExamTrack" to track.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveAttempt(
        vignetteId: String,
        subjectTrackId: String,
        selectedOption: String,
        isCorrect: Boolean
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/attempts/$vignetteId"
        return try {
            val uid = requireUserId()
            val safeDocId = sanitizeDocId(vignetteId)
            validateId(safeDocId, "vignetteId")
            val docRef = db.collection("users").document(uid).collection("attempts").document(safeDocId)
            docPath = docRef.path
            val normalizedOpt = selectedOption.trim().uppercase().takeIf { it in listOf("A", "B", "C", "D", "E") }
                ?: "A"
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "vignetteId" to safeDocId,
                        "subjectTrackId" to subjectTrackId.take(64).ifBlank { "internal_medicine" },
                        "selectedOption" to normalizedOpt,
                        "correct" to isCorrect,
                        "attemptedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "selectedOption" to normalizedOpt,
                        "correct" to isCorrect,
                        "attemptedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveNote(note: NotebookNoteEntity): Result<Unit> {
        if (note.sourceDocumentId.isNotBlank()) return Result.success(Unit)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notes/${note.id}"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeDocId(note.id)
            validateId(safeId, "noteId")
            val docRef = db.collection("users").document(uid).collection("notes").document(safeId)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "notebookId" to note.notebookId.take(120).ifBlank { "01_IM_Cardio_Pulm_CritCare_Neuro" },
                        "subjectTrackId" to note.subjectTrackId.take(64).ifBlank { "internal_medicine" },
                        "title" to note.title.take(300).ifBlank { "Clinical Note" },
                        "speakerFaculty" to note.speakerFaculty.take(200),
                        "examFocus" to note.examFocus.take(200),
                        "primaryTopics" to note.primaryTopics.take(1000),
                        "auditFlag" to note.auditFlag.take(64),
                        "confidenceTag" to note.confidenceTag.take(120),
                        "cleanedMarkdown" to note.cleanedMarkdown.take(40000).ifBlank { note.title.ifBlank { "Note" } },
                        "auditCorrectionNote" to note.auditCorrectionNote.take(4000),
                        "bookmarked" to note.isBookmarked,
                        "userIngested" to note.isUserIngested,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "bookmarked" to note.isBookmarked,
                        "title" to note.title.take(300).ifBlank { "Clinical Note" },
                        "cleanedMarkdown" to note.cleanedMarkdown.take(40000).ifBlank { note.title.ifBlank { "Note" } },
                        "auditCorrectionNote" to note.auditCorrectionNote.take(4000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveCustomVignette(vignette: VignetteEntity): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/vignettes/${vignette.id}"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeDocId(vignette.id)
            validateId(safeId, "vignetteId")
            val docRef = db.collection("users").document(uid).collection("vignettes").document(safeId)
            docPath = docRef.path
            val normalizedOpt = vignette.correctOption.trim().uppercase()
                .takeIf { it in listOf("A", "B", "C", "D", "E") } ?: "A"
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "subjectTrackId" to vignette.subjectTrackId.take(64).ifBlank { "internal_medicine" },
                    "examTracksCsv" to vignette.examTracksCsv.take(200).ifBlank { "USMLE_STEP_3" },
                    "confidenceTag" to vignette.confidenceTag.take(120),
                    "title" to vignette.title.take(300).ifBlank { "Clinical Vignette" },
                    "clinicalVignette" to vignette.clinicalVignette.take(12000).ifBlank { vignette.title },
                    "optionA" to vignette.optionA.take(1000),
                    "optionB" to vignette.optionB.take(1000),
                    "optionC" to vignette.optionC.take(1000),
                    "optionD" to vignette.optionD.take(1000),
                    "optionE" to vignette.optionE.take(1000),
                    "correctOption" to normalizedOpt,
                    "phase1ProbeHint" to vignette.phase1ProbeHint.take(4000),
                    "phase2DeductiveChain" to vignette.phase2DeductiveChain.take(10000),
                    "phase3DistractorAudit" to vignette.phase3DistractorAudit.take(12000),
                    "phase4RevisionRows" to vignette.phase4RevisionRows.take(12000),
                    "ethiopianVsInternational" to vignette.ethiopianVsInternational.take(6000),
                    "phase5SynapseLink" to vignette.phase5SynapseLink.take(4000),
                    "similarConceptFollowup" to vignette.similarConceptFollowup.take(4000),
                    "aiGenerated" to vignette.isAiGenerated,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveAnkiCard(card: AnkiCardEntity): Result<Unit> {
        if (card.sourceDocumentId.isNotBlank()) return Result.success(Unit)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/anki_cards/${card.id}"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeDocId(card.id)
            validateId(safeId, "cardId")
            val docRef = db.collection("users").document(uid).collection("anki_cards").document(safeId)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "track" to card.track.take(64).ifBlank { "CLOZE_TSV" },
                        "subjectTrackId" to card.subjectTrackId.take(64).ifBlank { "internal_medicine" },
                        "front" to card.front.take(6000).ifBlank { "Clinical Pearl" },
                        "back" to card.back.take(6000),
                        "extra" to card.extra.take(6000),
                        "confidenceTag" to card.confidenceTag.take(120),
                        "mastered" to card.isMastered,
                        "aiGenerated" to card.isAiGenerated,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "mastered" to card.isMastered,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteAnkiCard(cardId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/anki_cards/$cardId"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeDocId(cardId)
            validateId(safeId, "cardId")
            val docRef = db.collection("users").document(uid).collection("anki_cards").document(safeId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveTutorMessage(message: TutorMessageEntity): Result<Unit> {
        val generatedId = "msg_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tutor_messages/$generatedId"
        return try {
            val uid = requireUserId()
            validateId(generatedId, "messageId")
            val docRef = db.collection("users").document(uid).collection("tutor_messages").document(generatedId)
            docPath = docRef.path
            val normalizedRole = if (message.role == "model") "model" else "user"
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "role" to normalizedRole,
                    "content" to message.content.take(30000).ifBlank { " " },
                    "modeLabel" to message.modeLabel.take(120),
                    "groundingSources" to message.groundingSources.take(8000),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearTutorHistory(): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tutor_messages"
        return try {
            val uid = requireUserId()
            val colRef = db.collection("users").document(uid).collection("tutor_messages")
            docPath = colRef.path
            val docs = colRef.get().await().documents
            if (docs.isNotEmpty()) {
                val batch = db.batch()
                docs.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteImportedKnowledge(
        noteIds: List<String>,
        cardIds: List<String>
    ): Result<Int> {
        val currentUid = auth.currentUser?.uid
        var docPath = "users/${currentUid ?: "unauthenticated"}/notes"
        return try {
            val uid = requireUserId()
            validateId(uid, "userId")
            val userDoc = db.collection("users").document(uid)
            val notesCol = userDoc.collection("notes")
            val cardsCol = userDoc.collection("anki_cards")

            val refsToDelete = LinkedHashMap<String, com.google.firebase.firestore.DocumentReference>()

            docPath = notesCol.path
            notesCol.get().await().documents.forEach { doc ->
                if (doc.id.startsWith("import_") && SAFE_DOC_ID_REGEX.matches(doc.id)) {
                    refsToDelete[doc.reference.path] = doc.reference
                }
            }
            noteIds.forEach { rawId ->
                if (rawId.startsWith("import_")) {
                    val safeId = sanitizeDocId(rawId)
                    if (safeId.startsWith("import_") && SAFE_DOC_ID_REGEX.matches(safeId)) {
                        val ref = notesCol.document(safeId)
                        refsToDelete.putIfAbsent(ref.path, ref)
                    }
                }
            }

            docPath = cardsCol.path
            cardsCol.get().await().documents.forEach { doc ->
                if (doc.id.startsWith("import_") && SAFE_DOC_ID_REGEX.matches(doc.id)) {
                    refsToDelete[doc.reference.path] = doc.reference
                }
            }
            cardIds.forEach { rawId ->
                if (rawId.startsWith("import_")) {
                    val safeId = sanitizeDocId(rawId)
                    if (safeId.startsWith("import_") && SAFE_DOC_ID_REGEX.matches(safeId)) {
                        val ref = cardsCol.document(safeId)
                        refsToDelete.putIfAbsent(ref.path, ref)
                    }
                }
            }

            val allRefs = refsToDelete.values.toList()
            allRefs.chunked(450).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it) }
                batch.commit().await()
            }
            Result.success(allRefs.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
