package com.example.data.remote

import androidx.annotation.Keep
import com.example.data.local.AnkiCardEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class FirestoreUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val selectedExamTrack: String = "USMLE_STEP_3",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreAttempt(
    @DocumentId val id: String = "",
    val userId: String = "",
    val vignetteId: String = "",
    val subjectTrackId: String = "",
    val selectedOption: String = "",
    val correct: Boolean = false,
    @ServerTimestamp val attemptedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): VignetteAttemptEntity = VignetteAttemptEntity(
        vignetteId = vignetteId.ifBlank { id },
        subjectTrackId = subjectTrackId,
        selectedOption = selectedOption,
        isCorrect = correct,
        attemptedAt = attemptedAt?.toDate()?.time ?: System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class FirestoreNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val notebookId: String = "",
    val subjectTrackId: String = "",
    val title: String = "",
    val speakerFaculty: String = "",
    val examFocus: String = "",
    val primaryTopics: String = "",
    val auditFlag: String = "",
    val confidenceTag: String = "",
    val cleanedMarkdown: String = "",
    val auditCorrectionNote: String = "",
    val bookmarked: Boolean = false,
    val userIngested: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): NotebookNoteEntity = NotebookNoteEntity(
        id = id,
        notebookId = notebookId,
        subjectTrackId = subjectTrackId,
        title = title,
        speakerFaculty = speakerFaculty,
        examFocus = examFocus,
        primaryTopics = primaryTopics,
        auditFlag = auditFlag,
        confidenceTag = confidenceTag,
        cleanedMarkdown = cleanedMarkdown,
        auditCorrectionNote = auditCorrectionNote,
        isBookmarked = bookmarked,
        isUserIngested = userIngested,
        createdAt = createdAt?.toDate()?.time ?: System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class FirestoreVignette(
    @DocumentId val id: String = "",
    val userId: String = "",
    val subjectTrackId: String = "",
    val examTracksCsv: String = "",
    val confidenceTag: String = "",
    val title: String = "",
    val clinicalVignette: String = "",
    val optionA: String = "",
    val optionB: String = "",
    val optionC: String = "",
    val optionD: String = "",
    val optionE: String = "",
    val correctOption: String = "A",
    val phase1ProbeHint: String = "",
    val phase2DeductiveChain: String = "",
    val phase3DistractorAudit: String = "",
    val phase4RevisionRows: String = "",
    val ethiopianVsInternational: String = "",
    val phase5SynapseLink: String = "",
    val similarConceptFollowup: String = "",
    val aiGenerated: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): VignetteEntity = VignetteEntity(
        id = id,
        subjectTrackId = subjectTrackId,
        examTracksCsv = examTracksCsv,
        confidenceTag = confidenceTag,
        title = title,
        clinicalVignette = clinicalVignette,
        optionA = optionA,
        optionB = optionB,
        optionC = optionC,
        optionD = optionD,
        optionE = optionE,
        correctOption = correctOption,
        phase1ProbeHint = phase1ProbeHint,
        phase2DeductiveChain = phase2DeductiveChain,
        phase3DistractorAudit = phase3DistractorAudit,
        phase4RevisionRows = phase4RevisionRows,
        ethiopianVsInternational = ethiopianVsInternational,
        phase5SynapseLink = phase5SynapseLink,
        similarConceptFollowup = similarConceptFollowup,
        isAiGenerated = aiGenerated,
        createdAt = createdAt?.toDate()?.time ?: System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class FirestoreAnkiCard(
    @DocumentId val id: String = "",
    val userId: String = "",
    val track: String = "",
    val subjectTrackId: String = "",
    val front: String = "",
    val back: String = "",
    val extra: String = "",
    val confidenceTag: String = "",
    val mastered: Boolean = false,
    val aiGenerated: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toEntity(): AnkiCardEntity = AnkiCardEntity(
        id = id,
        track = track,
        subjectTrackId = subjectTrackId,
        front = front,
        back = back,
        extra = extra,
        confidenceTag = confidenceTag,
        isMastered = mastered,
        isAiGenerated = aiGenerated,
        createdAt = createdAt?.toDate()?.time ?: System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class FirestoreTutorMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val content: String = "",
    val modeLabel: String = "",
    val groundingSources: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun toEntity(): TutorMessageEntity = TutorMessageEntity(
        id = 0,
        role = role,
        content = content,
        modeLabel = modeLabel,
        groundingSources = groundingSources,
        createdAt = createdAt?.toDate()?.time ?: System.currentTimeMillis()
    )
}
