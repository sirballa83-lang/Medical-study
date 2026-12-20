package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "notebook_notes")
data class NotebookNoteEntity(
    @PrimaryKey val id: String,
    val notebookId: String,
    val subjectTrackId: String,
    val title: String,
    val speakerFaculty: String,
    val examFocus: String,
    val primaryTopics: String,
    val auditFlag: String,
    val confidenceTag: String,
    val cleanedMarkdown: String,
    val auditCorrectionNote: String,
    val isBookmarked: Boolean = false,
    val isUserIngested: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val sourceDocumentId: String = "",
    val sourcePage: Int = 0,
    val userComment: String = ""
)

@Immutable
@Entity(tableName = "vignettes")
data class VignetteEntity(
    @PrimaryKey val id: String,
    val subjectTrackId: String,
    val examTracksCsv: String,
    val confidenceTag: String,
    val title: String,
    val clinicalVignette: String,
    val optionA: String,
    val optionB: String,
    val optionC: String,
    val optionD: String,
    val optionE: String,
    val correctOption: String, // "A".."E"
    // Phase 1: Probe
    val phase1ProbeHint: String,
    // Phase 2: Solve
    val phase2DeductiveChain: String,
    // Phase 3: Audit (serialized "A||explanation;;B||explanation...")
    val phase3DistractorAudit: String,
    // Phase 4: Revision (serialized "param||intl||local;;...")
    val phase4RevisionRows: String,
    val ethiopianVsInternational: String,
    // Phase 5: Synapses
    val phase5SynapseLink: String,
    val similarConceptFollowup: String,
    val isAiGenerated: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "vignette_attempts")
data class VignetteAttemptEntity(
    @PrimaryKey val vignetteId: String,
    val subjectTrackId: String,
    val selectedOption: String,
    val isCorrect: Boolean,
    val timeSpentSeconds: Int = 0,
    val isUnanswered: Boolean = false,
    val attemptedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "test_blocks")
data class TestBlockEntity(
    @PrimaryKey val id: String,
    val subjectFilterId: String,
    val sourceFilterKey: String,
    val mode: String, // "PRACTICE" or "TEST"
    val timerSecondsPerQuestion: Int, // 45, 60, 90, or 0 (Off)
    val questionIdsJson: String,
    val shuffledOrdersJson: String,
    val selectedOptionsJson: String,
    val timeSpentJson: String,
    val flaggedIdsJson: String,
    val currentIndex: Int = 0,
    val remainingSecondsOnCurrent: Int = 60,
    val isSubmitted: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val submittedAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "wrong_answer_logs")
data class WrongAnswerLogEntity(
    @PrimaryKey val vignetteId: String,
    val loggedAt: Long,
    val subjectTrackId: String,
    val sourceTag: String,
    val userAnswer: String, // "A".."E" or "UNANSWERED"
    val correctAnswer: String,
    val errorType: String, // ErrorType.name or "" (skipped)
    val note: String = "",
    val timeSpentSeconds: Int = 0
)

@Entity(tableName = "anki_cards")
data class AnkiCardEntity(
    @PrimaryKey val id: String,
    val track: String, // CLOZE_TSV or VIGNETTE_BASIC_HTML
    val subjectTrackId: String,
    val front: String,
    val back: String,
    val extra: String,
    val confidenceTag: String,
    val isMastered: Boolean = false,
    val isAiGenerated: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val sourceDocumentId: String = "",
    val sourcePage: Int = 0
)

@Entity(tableName = "tutor_messages")
data class TutorMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "user" or "model"
    val content: String,
    val modeLabel: String, // e.g., "Socratic Grounded", "High Thinking", "Fast Recall"
    val groundingSources: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val originalFileName: String,
    val storedFileName: String,
    val mimeType: String,
    val subjectTrackId: String, // SubjectTrack.id or "other"
    val pageCount: Int,
    val characterCount: Int,
    val fileSizeBytes: Long,
    val hasExtractableText: Boolean,
    val importedAt: Long = System.currentTimeMillis(),
    val lastPageRead: Int = 1
)

@Entity(
    tableName = "document_pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId"])]
)
data class DocumentPageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: String,
    val pageNumber: Int,
    val text: String
)

@Entity(
    tableName = "document_bookmarks",
    primaryKeys = ["documentId", "page"],
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class DocumentBookmarkEntity(
    val documentId: String,
    val page: Int,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "document_summaries",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId"])]
)
data class DocumentSummaryEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val startPage: Int,
    val endPage: Int,
    val createdAt: Long = System.currentTimeMillis(),
    val text: String
)

@Fts4(
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    notIndexed = ["sourceGroup", "itemId"]
)
@Entity(tableName = "search_index")
data class SearchIndexEntity(
    val sourceGroup: String,
    val itemId: String,
    val titleText: String,
    val bodyText: String
)

object VignetteCaseDetailStatus {
    const val DRAFT = "DRAFT"
    const val CLINICIAN_VERIFIED = "CLINICIAN_VERIFIED"
    const val RETIRED = "RETIRED"
}

@Entity(tableName = "vignette_case_detail")
data class VignetteCaseDetailEntity(
    @PrimaryKey
    @ColumnInfo(name = "vignette_id")
    val vignetteId: String,
    @ColumnInfo(name = "status")
    val status: String = VignetteCaseDetailStatus.DRAFT,
    @ColumnInfo(name = "source_file")
    val sourceFile: String = "",
    @ColumnInfo(name = "source_item_no")
    val sourceItemNo: Int = 0,
    @ColumnInfo(name = "probe")
    val probe: String = "",
    @ColumnInfo(name = "deductive_chain")
    val deductiveChainJson: String = "[]",
    @ColumnInfo(name = "option_analysis")
    val optionAnalysisJson: String = "[]",
    @ColumnInfo(name = "three_way")
    val threeWayJson: String = "{}",
    @ColumnInfo(name = "guideline_matrix")
    val guidelineMatrixJson: String = "[]",
    @ColumnInfo(name = "dose_monitoring")
    val doseMonitoringJson: String = "{}",
    @ColumnInfo(name = "transfer_question")
    val transferQuestion: String = "",
    @ColumnInfo(name = "pearl")
    val pearl: String = "",
    @ColumnInfo(name = "verified_by")
    val verifiedBy: String = "",
    @ColumnInfo(name = "verified_on")
    val verifiedOn: Long = 0L
)

object VignetteCitationAuditStatus {
    const val UNVERIFIED_CITATION = "UNVERIFIED_CITATION"
    const val VERIFIED = "VERIFIED"
}

@Entity(tableName = "vignette_citation_audit")
data class VignetteCitationAuditEntity(
    @PrimaryKey
    @ColumnInfo(name = "vignette_id")
    val vignetteId: String,
    @ColumnInfo(name = "citation_status")
    val citationStatus: String = VignetteCitationAuditStatus.VERIFIED,
    @ColumnInfo(name = "flagged_citations")
    val flaggedCitationsJson: String = "[]",
    @ColumnInfo(name = "summary")
    val summary: String = "",
    @ColumnInfo(name = "audited_at")
    val auditedAt: Long = 0L
)

object SrsItemType {
    const val ANKI_CARD = "ANKI_CARD"
    const val WRONG_ANSWER = "WRONG_ANSWER"
}

@Entity(
    tableName = "srs_state_v6",
    primaryKeys = ["item_type", "item_id"]
)
data class SrsStateV6Entity(
    @ColumnInfo(name = "item_type")
    val itemType: String,
    @ColumnInfo(name = "item_id")
    val itemId: String,
    @ColumnInfo(name = "stability")
    val stability: Double,
    @ColumnInfo(name = "difficulty")
    val difficulty: Double,
    @ColumnInfo(name = "retrievability")
    val retrievability: Double,
    @ColumnInfo(name = "last_review_at")
    val lastReviewAtMillis: Long,
    @ColumnInfo(name = "next_due_at")
    val nextDueAtMillis: Long,
    @ColumnInfo(name = "interval_days")
    val intervalDays: Int,
    @ColumnInfo(name = "reps")
    val reps: Int = 0,
    @ColumnInfo(name = "lapses")
    val lapses: Int = 0,
    @ColumnInfo(name = "last_grade")
    val lastGrade: Int = 3
)

object VignetteLeafSource {
    const val BATCH = "batch"
    const val BUNDLED = "bundled"
}

@Entity(tableName = "vignette_leaf")
data class VignetteLeafEntity(
    @PrimaryKey
    @ColumnInfo(name = "vignette_id")
    val vignetteId: String,
    @ColumnInfo(name = "leaf_id")
    val leafId: String,
    @ColumnInfo(name = "difficulty_tier")
    val difficultyTier: String,
    @ColumnInfo(name = "trap_class")
    val trapClass: String,
    @ColumnInfo(name = "acuity")
    val acuity: String,
    @ColumnInfo(name = "exam_families")
    val examFamilies: String,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long
)

object TutorCaseMode {
    const val DRILL = "DRILL"
    const val CASE = "CASE"
}

@Immutable
@Entity(tableName = "tutor_case")
data class TutorCaseEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "mode")
    val mode: String,
    @ColumnInfo(name = "topic")
    val topic: String,
    @ColumnInfo(name = "stem_or_case")
    val stemOrCase: String,
    @ColumnInfo(name = "options_json")
    val optionsJson: String,
    @ColumnInfo(name = "answer_letter")
    val answerLetter: String,
    @ColumnInfo(name = "full_response_json")
    val fullResponseJson: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "saved_to_qbank")
    val savedToQbank: Boolean = false
)
