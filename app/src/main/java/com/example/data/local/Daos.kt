package com.example.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NotebookNoteDao {
    @Query("SELECT * FROM notebook_notes ORDER BY isBookmarked DESC, createdAt DESC")
    fun observeAllNotes(): Flow<List<NotebookNoteEntity>>

    @Query("SELECT * FROM notebook_notes")
    suspend fun getAllOnce(): List<NotebookNoteEntity>

    @Query("SELECT * FROM notebook_notes WHERE notebookId = :notebookId ORDER BY createdAt DESC")
    fun observeNotesByNotebook(notebookId: String): Flow<List<NotebookNoteEntity>>

    @Query("SELECT * FROM notebook_notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NotebookNoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(notes: List<NotebookNoteEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: NotebookNoteEntity)

    @Query("UPDATE notebook_notes SET isBookmarked = :bookmarked WHERE id = :id")
    suspend fun updateBookmark(id: String, bookmarked: Boolean)

    @Query("UPDATE notebook_notes SET isBookmarked = 0 WHERE sourceDocumentId = ''")
    suspend fun resetAllBookmarks()

    @Query("DELETE FROM notebook_notes WHERE isUserIngested = 1 AND sourceDocumentId = ''")
    suspend fun deleteUserIngested()

    @Query("UPDATE notebook_notes SET cleanedMarkdown = :excerpt, userComment = :comment, primaryTopics = :primaryTopics WHERE id = :id")
    suspend fun updateLibraryNoteContent(id: String, excerpt: String, comment: String, primaryTopics: String)

    @Query("UPDATE notebook_notes SET speakerFaculty = :docTitle WHERE sourceDocumentId = :documentId")
    suspend fun updateSourceTitleForDocument(documentId: String, docTitle: String)

    @Query("DELETE FROM notebook_notes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM notebook_notes WHERE sourceDocumentId = :documentId")
    suspend fun deleteBySourceDocumentId(documentId: String)

    @Query("SELECT id FROM notebook_notes WHERE SUBSTR(id, 1, 7) = 'import_'")
    suspend fun getImportedNoteIds(): List<String>

    @Query("DELETE FROM notebook_notes WHERE SUBSTR(id, 1, 7) = 'import_'")
    suspend fun deleteImportedNotes(): Int

    @Query("SELECT COUNT(*) FROM notebook_notes")
    suspend fun count(): Int

    @Query(
        """
        SELECT n.id, n.notebookId, n.subjectTrackId, n.title, n.speakerFaculty, n.cleanedMarkdown, n.auditCorrectionNote, n.userComment, n.sourceDocumentId, n.sourcePage
        FROM search_index
        INNER JOIN notebook_notes n ON n.id = search_index.itemId
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'NOTES'
          AND n.id != 'sync_phase2_test_log'
          AND n.notebookId != 'phase2_sync'
          AND (
              INSTR(LOWER(n.title), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.speakerFaculty), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.examFocus), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.primaryTopics), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.cleanedMarkdown), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.auditCorrectionNote), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.userComment), LOWER(:rawQuery)) > 0
          )
        ORDER BY n.isBookmarked DESC, n.createdAt DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun searchNotesPaginated(ftsQuery: String, rawQuery: String, limit: Int, offset: Int): List<NotebookNoteSearchRow>

    @Query(
        """
        SELECT COUNT(*)
        FROM search_index
        INNER JOIN notebook_notes n ON n.id = search_index.itemId
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'NOTES'
          AND n.id != 'sync_phase2_test_log'
          AND n.notebookId != 'phase2_sync'
          AND (
              INSTR(LOWER(n.title), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.speakerFaculty), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.examFocus), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.primaryTopics), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.cleanedMarkdown), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.auditCorrectionNote), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(n.userComment), LOWER(:rawQuery)) > 0
          )
        """
    )
    suspend fun countMatchingNotes(ftsQuery: String, rawQuery: String): Int
}

data class NotebookNoteSearchRow(
    val id: String,
    val notebookId: String,
    val subjectTrackId: String,
    val title: String,
    val speakerFaculty: String,
    val cleanedMarkdown: String,
    val auditCorrectionNote: String,
    val userComment: String,
    val sourceDocumentId: String,
    val sourcePage: Int
)

data class SubjectVignetteCount(
    val subjectTrackId: String,
    val total: Int
)

data class SourceVignetteCounts(
    val allCount: Int,
    val step3Count: Int,
    val ermp2022Count: Int,
    val ermp2021Count: Int,
    val ermp2020Count: Int,
    val ermp2019Count: Int,
    val emle2021Count: Int
)

@Dao
interface VignetteDao {
    @Query("SELECT * FROM vignettes ORDER BY createdAt DESC, id ASC")
    fun observeAllVignettes(): Flow<List<VignetteEntity>>

    @Query(
        """
        SELECT * FROM vignettes
        WHERE (:subjectId IS NULL OR subjectTrackId = :subjectId)
          AND (
              :sourceKey = 'ALL'
              OR (:sourceKey = 'STEP_3' AND INSTR(id, 'ermp_') != 1 AND INSTR(id, 'emle_2021_') != 1)
              OR (:sourceKey = 'ERMP_2022' AND INSTR(id, 'ermp_2022_') = 1)
              OR (:sourceKey = 'ERMP_2021' AND INSTR(id, 'ermp_2021_') = 1)
              OR (:sourceKey = 'ERMP_2020' AND INSTR(id, 'ermp_2020_') = 1)
              OR (:sourceKey = 'ERMP_2019' AND INSTR(id, 'ermp_2019_') = 1)
              OR (:sourceKey = 'EMLE_2021' AND INSTR(id, 'emle_2021_') = 1)
          )
          AND (
              :searchQuery = ''
              OR INSTR(LOWER(title), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(clinicalVignette), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(examTracksCsv), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(id), LOWER(:searchQuery)) > 0
          )
        ORDER BY createdAt DESC, id ASC
        """
    )
    fun pagingVignettesFiltered(
        subjectId: String?,
        sourceKey: String,
        searchQuery: String
    ): PagingSource<Int, VignetteEntity>

    @Query(
        """
        SELECT * FROM vignettes
        WHERE (:subjectId IS NULL OR subjectTrackId = :subjectId)
          AND (
              :sourceKey = 'ALL'
              OR (:sourceKey = 'STEP_3' AND INSTR(id, 'ermp_') != 1 AND INSTR(id, 'emle_2021_') != 1)
              OR (:sourceKey = 'ERMP_2022' AND INSTR(id, 'ermp_2022_') = 1)
              OR (:sourceKey = 'ERMP_2021' AND INSTR(id, 'ermp_2021_') = 1)
              OR (:sourceKey = 'ERMP_2020' AND INSTR(id, 'ermp_2020_') = 1)
              OR (:sourceKey = 'ERMP_2019' AND INSTR(id, 'ermp_2019_') = 1)
              OR (:sourceKey = 'EMLE_2021' AND INSTR(id, 'emle_2021_') = 1)
          )
          AND (
              :searchQuery = ''
              OR INSTR(LOWER(title), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(clinicalVignette), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(examTracksCsv), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(id), LOWER(:searchQuery)) > 0
          )
        ORDER BY createdAt DESC, id ASC
        """
    )
    suspend fun queryVignettesFilteredOnce(
        subjectId: String?,
        sourceKey: String,
        searchQuery: String
    ): List<VignetteEntity>

    @Query("SELECT COUNT(*) FROM vignettes")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT subjectTrackId, COUNT(*) AS total FROM vignettes GROUP BY subjectTrackId")
    fun observeSubjectCounts(): Flow<List<SubjectVignetteCount>>

    @Query(
        """
        SELECT
            COUNT(*) AS allCount,
            COALESCE(SUM(CASE WHEN INSTR(id, 'ermp_') != 1 AND INSTR(id, 'emle_2021_') != 1 THEN 1 ELSE 0 END), 0) AS step3Count,
            COALESCE(SUM(CASE WHEN INSTR(id, 'ermp_2022_') = 1 THEN 1 ELSE 0 END), 0) AS ermp2022Count,
            COALESCE(SUM(CASE WHEN INSTR(id, 'ermp_2021_') = 1 THEN 1 ELSE 0 END), 0) AS ermp2021Count,
            COALESCE(SUM(CASE WHEN INSTR(id, 'ermp_2020_') = 1 THEN 1 ELSE 0 END), 0) AS ermp2020Count,
            COALESCE(SUM(CASE WHEN INSTR(id, 'ermp_2019_') = 1 THEN 1 ELSE 0 END), 0) AS ermp2019Count,
            COALESCE(SUM(CASE WHEN INSTR(id, 'emle_2021_') = 1 THEN 1 ELSE 0 END), 0) AS emle2021Count
        FROM vignettes
        """
    )
    fun observeSourceCounts(): Flow<SourceVignetteCounts>

    @Query(
        """
        SELECT COUNT(*) FROM vignettes
        WHERE (:subjectId IS NULL OR subjectTrackId = :subjectId)
          AND (
              :sourceKey = 'ALL'
              OR (:sourceKey = 'STEP_3' AND INSTR(id, 'ermp_') != 1 AND INSTR(id, 'emle_2021_') != 1)
              OR (:sourceKey = 'ERMP_2022' AND INSTR(id, 'ermp_2022_') = 1)
              OR (:sourceKey = 'ERMP_2021' AND INSTR(id, 'ermp_2021_') = 1)
              OR (:sourceKey = 'ERMP_2020' AND INSTR(id, 'ermp_2020_') = 1)
              OR (:sourceKey = 'ERMP_2019' AND INSTR(id, 'ermp_2019_') = 1)
              OR (:sourceKey = 'EMLE_2021' AND INSTR(id, 'emle_2021_') = 1)
          )
          AND (
              :searchQuery = ''
              OR INSTR(LOWER(title), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(clinicalVignette), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(examTracksCsv), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(id), LOWER(:searchQuery)) > 0
          )
        """
    )
    fun observeFilteredCount(
        subjectId: String?,
        sourceKey: String,
        searchQuery: String
    ): Flow<Int>

    @Query(
        """
        SELECT COUNT(DISTINCT v.id) FROM vignettes v
        INNER JOIN vignette_attempts a ON a.vignetteId = v.id
        WHERE (:subjectId IS NULL OR v.subjectTrackId = :subjectId)
          AND (
              :sourceKey = 'ALL'
              OR (:sourceKey = 'STEP_3' AND INSTR(v.id, 'ermp_') != 1 AND INSTR(v.id, 'emle_2021_') != 1)
              OR (:sourceKey = 'ERMP_2022' AND INSTR(v.id, 'ermp_2022_') = 1)
              OR (:sourceKey = 'ERMP_2021' AND INSTR(v.id, 'ermp_2021_') = 1)
              OR (:sourceKey = 'ERMP_2020' AND INSTR(v.id, 'ermp_2020_') = 1)
              OR (:sourceKey = 'ERMP_2019' AND INSTR(v.id, 'ermp_2019_') = 1)
              OR (:sourceKey = 'EMLE_2021' AND INSTR(v.id, 'emle_2021_') = 1)
          )
          AND (
              :searchQuery = ''
              OR INSTR(LOWER(v.title), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(v.clinicalVignette), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(v.examTracksCsv), LOWER(:searchQuery)) > 0
              OR INSTR(LOWER(v.id), LOWER(:searchQuery)) > 0
          )
        """
    )
    fun observeFilteredAttemptedCount(
        subjectId: String?,
        sourceKey: String,
        searchQuery: String
    ): Flow<Int>

    @Query("SELECT * FROM vignettes")
    suspend fun getAllOnce(): List<VignetteEntity>

    @Query("SELECT * FROM vignettes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VignetteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(vignettes: List<VignetteEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingVignettes(vignettes: List<VignetteEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(vignette: VignetteEntity)

    @Query("DELETE FROM vignettes WHERE isAiGenerated = 1")
    suspend fun deleteAiGenerated()

    @Query("DELETE FROM vignettes WHERE isAiGenerated = 0 AND (id LIKE 'ermp_2022_%' OR id LIKE 'emle_2021_%')")
    suspend fun deleteSeededErmp2022AndEmle2021()

    @Query("SELECT COUNT(*) FROM vignettes")
    suspend fun count(): Int

    @Query(
        """
        SELECT v.id, v.subjectTrackId, v.title, v.clinicalVignette, v.optionA, v.optionB, v.optionC, v.optionD, v.optionE
        FROM search_index
        INNER JOIN vignettes v ON v.id = search_index.itemId
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'QBANK'
          AND (
              INSTR(LOWER(v.title), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.clinicalVignette), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionA), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionB), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionC), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionD), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionE), LOWER(:rawQuery)) > 0
          )
        ORDER BY v.createdAt DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun searchVignettesPaginated(ftsQuery: String, rawQuery: String, limit: Int, offset: Int): List<VignetteSearchRow>

    @Query(
        """
        SELECT COUNT(*)
        FROM search_index
        INNER JOIN vignettes v ON v.id = search_index.itemId
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'QBANK'
          AND (
              INSTR(LOWER(v.title), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.clinicalVignette), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionA), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionB), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionC), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionD), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(v.optionE), LOWER(:rawQuery)) > 0
          )
        """
    )
    suspend fun countMatchingVignettes(ftsQuery: String, rawQuery: String): Int
}

data class VignetteSearchRow(
    val id: String,
    val subjectTrackId: String,
    val title: String,
    val clinicalVignette: String,
    val optionA: String,
    val optionB: String,
    val optionC: String,
    val optionD: String,
    val optionE: String
)

@Dao
interface VignetteAttemptDao {
    @Query("SELECT * FROM vignette_attempts")
    fun observeAllAttempts(): Flow<List<VignetteAttemptEntity>>

    @Query("SELECT * FROM vignette_attempts")
    suspend fun getAllOnce(): List<VignetteAttemptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempt(attempt: VignetteAttemptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempts(attempts: List<VignetteAttemptEntity>)

    @Query("DELETE FROM vignette_attempts")
    suspend fun clearAll()
}

@Dao
interface AnkiCardDao {
    @Query("SELECT * FROM anki_cards ORDER BY isMastered ASC, createdAt DESC")
    fun observeAllCards(): Flow<List<AnkiCardEntity>>

    @Query("SELECT * FROM anki_cards")
    suspend fun getAllOnce(): List<AnkiCardEntity>

    @Query("SELECT * FROM anki_cards WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AnkiCardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(cards: List<AnkiCardEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(card: AnkiCardEntity)

    @Query("UPDATE anki_cards SET isMastered = :mastered WHERE id = :id")
    suspend fun updateMastered(id: String, mastered: Boolean)

    @Query("DELETE FROM anki_cards WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM anki_cards WHERE isAiGenerated = 1 AND sourceDocumentId = ''")
    suspend fun deleteAiGenerated()

    @Query("DELETE FROM anki_cards WHERE sourceDocumentId = :documentId")
    suspend fun deleteBySourceDocumentId(documentId: String)

    @Query("UPDATE anki_cards SET extra = :docTitle WHERE sourceDocumentId = :documentId")
    suspend fun updateSourceTitleForDocument(documentId: String, docTitle: String)

    @Query("UPDATE anki_cards SET isMastered = 0 WHERE sourceDocumentId = ''")
    suspend fun resetAllMastered()

    @Query("SELECT id FROM anki_cards WHERE SUBSTR(id, 1, 7) = 'import_'")
    suspend fun getImportedCardIds(): List<String>

    @Query("DELETE FROM anki_cards WHERE SUBSTR(id, 1, 7) = 'import_'")
    suspend fun deleteImportedCards(): Int

    @Query("DELETE FROM anki_cards WHERE SUBSTR(id, 1, LENGTH(:prefix)) = :prefix")
    suspend fun deleteByIdPrefix(prefix: String): Int

    @Query("SELECT COUNT(*) FROM anki_cards")
    suspend fun count(): Int

    @Query(
        """
        SELECT c.id, c.track, c.subjectTrackId, c.front, c.back, c.extra, c.sourceDocumentId, c.sourcePage
        FROM search_index
        INNER JOIN anki_cards c ON c.id = search_index.itemId
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'ANKI'
          AND (
              INSTR(LOWER(c.front), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(c.back), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(c.extra), LOWER(:rawQuery)) > 0
          )
        ORDER BY c.isMastered ASC, c.createdAt DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun searchCardsPaginated(ftsQuery: String, rawQuery: String, limit: Int, offset: Int): List<AnkiSearchRow>

    @Query(
        """
        SELECT COUNT(*)
        FROM search_index
        INNER JOIN anki_cards c ON c.id = search_index.itemId
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'ANKI'
          AND (
              INSTR(LOWER(c.front), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(c.back), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(c.extra), LOWER(:rawQuery)) > 0
          )
        """
    )
    suspend fun countMatchingCards(ftsQuery: String, rawQuery: String): Int
}

data class AnkiSearchRow(
    val id: String,
    val track: String,
    val subjectTrackId: String,
    val front: String,
    val back: String,
    val extra: String,
    val sourceDocumentId: String,
    val sourcePage: Int
)

@Dao
interface TutorMessageDao {
    @Query("SELECT * FROM tutor_messages ORDER BY id ASC")
    fun observeMessages(): Flow<List<TutorMessageEntity>>

    @Query("SELECT * FROM tutor_messages ORDER BY id ASC")
    suspend fun getAllOnce(): List<TutorMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: TutorMessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(messages: List<TutorMessageEntity>): List<Long>

    @Query("DELETE FROM tutor_messages")
    suspend fun clearAll()

    @Query(
        """
        SELECT t.id, t.role, t.modeLabel, t.content, t.groundingSources, t.createdAt
        FROM search_index
        INNER JOIN tutor_messages t ON t.id = CAST(search_index.itemId AS INTEGER)
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'TUTOR'
          AND (
              INSTR(LOWER(t.content), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(t.modeLabel), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(t.groundingSources), LOWER(:rawQuery)) > 0
          )
        ORDER BY t.id DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun searchMessagesPaginated(ftsQuery: String, rawQuery: String, limit: Int, offset: Int): List<TutorSearchRow>

    @Query(
        """
        SELECT COUNT(*)
        FROM search_index
        INNER JOIN tutor_messages t ON t.id = CAST(search_index.itemId AS INTEGER)
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'TUTOR'
          AND (
              INSTR(LOWER(t.content), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(t.modeLabel), LOWER(:rawQuery)) > 0
              OR INSTR(LOWER(t.groundingSources), LOWER(:rawQuery)) > 0
          )
        """
    )
    suspend fun countMatchingMessages(ftsQuery: String, rawQuery: String): Int
}

data class TutorSearchRow(
    val id: Long,
    val role: String,
    val modeLabel: String,
    val content: String,
    val groundingSources: String,
    val createdAt: Long
)

@Dao
interface TestBlockDao {
    @Query("SELECT * FROM test_blocks WHERE isSubmitted = 0 ORDER BY updatedAt DESC LIMIT 1")
    fun observeUnfinishedBlock(): Flow<TestBlockEntity?>

    @Query("SELECT * FROM test_blocks WHERE isSubmitted = 0 ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getUnfinishedBlockOnce(): TestBlockEntity?

    @Query("SELECT * FROM test_blocks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TestBlockEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(block: TestBlockEntity)

    @Query("DELETE FROM test_blocks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM test_blocks")
    suspend fun clearAll()
}

@Dao
interface WrongAnswerLogDao {
    @Query("SELECT * FROM wrong_answer_logs ORDER BY loggedAt DESC")
    fun observeAllLogs(): Flow<List<WrongAnswerLogEntity>>

    @Query("SELECT * FROM wrong_answer_logs ORDER BY loggedAt DESC")
    suspend fun getAllOnce(): List<WrongAnswerLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: WrongAnswerLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logs: List<WrongAnswerLogEntity>)

    @Query("UPDATE wrong_answer_logs SET errorType = :errorType, note = :note WHERE vignetteId = :vignetteId")
    suspend fun updateTagAndNote(vignetteId: String, errorType: String, note: String)

    @Query("DELETE FROM wrong_answer_logs WHERE vignetteId = :vignetteId")
    suspend fun deleteById(vignetteId: String)

    @Query("DELETE FROM wrong_answer_logs")
    suspend fun clearAll()
}

data class DocumentSearchRow(
    val documentId: String,
    val documentTitle: String,
    val subjectTrackId: String,
    val pageNumber: Int,
    val pageText: String
)

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY importedAt DESC")
    fun observeAllDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY importedAt DESC")
    suspend fun getAllDocumentsOnce(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getDocumentById(id: String): DocumentEntity?

    @Query("SELECT * FROM document_pages WHERE documentId = :documentId ORDER BY pageNumber ASC")
    suspend fun getPagesForDocument(documentId: String): List<DocumentPageEntity>

    @Query("SELECT * FROM document_pages WHERE documentId = :documentId ORDER BY pageNumber ASC")
    fun observePagesForDocument(documentId: String): Flow<List<DocumentPageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<DocumentPageEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSinglePage(page: DocumentPageEntity): Long

    @Insert
    suspend fun insertPageSearchIndexEntries(entries: List<SearchIndexEntity>)

    @Insert
    suspend fun insertSinglePageSearchIndexEntry(entry: SearchIndexEntity)

    @Query(
        """
        DELETE FROM search_index
        WHERE sourceGroup = 'LIBRARY_PAGES'
          AND CAST(itemId AS INTEGER) IN (SELECT id FROM document_pages WHERE documentId = :documentId)
        """
    )
    suspend fun deletePageSearchIndexEntriesForDocument(documentId: String)

    @Query(
        """
        DELETE FROM search_index
        WHERE sourceGroup = 'LIBRARY_PAGES'
          AND CAST(itemId AS INTEGER) IN (
              SELECT id FROM document_pages WHERE documentId = :documentId AND pageNumber = :pageNumber
          )
        """
    )
    suspend fun deletePageSearchIndexEntriesForPage(documentId: String, pageNumber: Int)

    @Query("DELETE FROM document_pages WHERE documentId = :documentId AND pageNumber = :pageNumber")
    suspend fun deletePageForDocument(documentId: String, pageNumber: Int)

    @Query("SELECT COALESCE(MAX(pageNumber), 0) FROM document_pages WHERE documentId = :documentId")
    suspend fun getMaxPageNumberForDocument(documentId: String): Int

    @Query("SELECT COALESCE(SUM(LENGTH(text)), 0) FROM document_pages WHERE documentId = :documentId")
    suspend fun getTotalCharacterCountForDocument(documentId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM document_pages WHERE documentId = :documentId AND TRIM(text) != '')")
    suspend fun hasExtractableTextForDocument(documentId: String): Boolean

    @Query("UPDATE documents SET pageCount = :pageCount, characterCount = :characterCount, hasExtractableText = :hasExtractableText WHERE id = :id")
    suspend fun updateDocumentExtractionStats(
        id: String,
        pageCount: Int,
        characterCount: Int,
        hasExtractableText: Boolean
    )

    @Transaction
    suspend fun saveExtractedPageIncremental(page: DocumentPageEntity) {
        deletePageSearchIndexEntriesForPage(page.documentId, page.pageNumber)
        deletePageForDocument(page.documentId, page.pageNumber)
        val insertedId = insertSinglePage(page)
        if (page.text.isNotBlank()) {
            insertSinglePageSearchIndexEntry(AppSearchEngine.toSearchIndexEntity(page, insertedId))
        }
    }

    @Transaction
    suspend fun insertDocumentWithPages(document: DocumentEntity, pages: List<DocumentPageEntity>) {
        deletePageSearchIndexEntriesForDocument(document.id)
        insertDocument(document)
        if (pages.isNotEmpty()) {
            val insertedIds = insertPages(pages)
            val ftsEntries = pages.mapIndexed { idx, page ->
                val resolvedId = insertedIds.getOrElse(idx) { page.id }
                AppSearchEngine.toSearchIndexEntity(page, resolvedId)
            }
            ftsEntries.chunked(400).forEach { batch ->
                insertPageSearchIndexEntries(batch)
            }
        }
    }

    @Query("UPDATE documents SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("UPDATE documents SET subjectTrackId = :subjectTrackId WHERE id = :id")
    suspend fun updateSubject(id: String, subjectTrackId: String)

    @Query("UPDATE documents SET lastPageRead = :page WHERE id = :id")
    suspend fun updateLastPageRead(id: String, page: Int)

    @Query("UPDATE documents SET fileSizeBytes = :fileSizeBytes WHERE id = :id")
    suspend fun updateFileSizeBytes(id: String, fileSizeBytes: Long)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocumentById(id: String)

    @Query("DELETE FROM document_pages WHERE documentId = :documentId")
    suspend fun deletePagesForDocument(documentId: String)

    @Query(
        """
        SELECT d.id AS documentId,
               d.title AS documentTitle,
               d.subjectTrackId AS subjectTrackId,
               p.pageNumber AS pageNumber,
               p.text AS pageText
        FROM document_pages p
        INNER JOIN documents d ON p.documentId = d.id
        WHERE INSTR(LOWER(p.text), LOWER(:query)) > 0
        ORDER BY d.importedAt DESC, p.pageNumber ASC
        LIMIT 100
        """
    )
    suspend fun searchPages(query: String): List<DocumentSearchRow>

    @Query(
        """
        SELECT d.id AS documentId,
               d.title AS documentTitle,
               d.subjectTrackId AS subjectTrackId,
               p.pageNumber AS pageNumber,
               p.text AS pageText
        FROM search_index
        INNER JOIN document_pages p ON p.id = CAST(search_index.itemId AS INTEGER)
        INNER JOIN documents d ON p.documentId = d.id
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'LIBRARY_PAGES'
          AND INSTR(LOWER(p.text), LOWER(:rawQuery)) > 0
        ORDER BY d.importedAt DESC, p.pageNumber ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun searchPagesPaginated(ftsQuery: String, rawQuery: String, limit: Int, offset: Int): List<DocumentSearchRow>

    @Query(
        """
        SELECT COUNT(*)
        FROM search_index
        INNER JOIN document_pages p ON p.id = CAST(search_index.itemId AS INTEGER)
        INNER JOIN documents d ON p.documentId = d.id
        WHERE search_index MATCH :ftsQuery
          AND search_index.sourceGroup = 'LIBRARY_PAGES'
          AND INSTR(LOWER(p.text), LOWER(:rawQuery)) > 0
        """
    )
    suspend fun countMatchingPages(ftsQuery: String, rawQuery: String): Int
}

@Dao
interface DocumentBookmarkDao {
    @Query("SELECT * FROM document_bookmarks ORDER BY documentId ASC, page ASC")
    fun observeAllBookmarks(): Flow<List<DocumentBookmarkEntity>>

    @Query("SELECT * FROM document_bookmarks WHERE documentId = :documentId ORDER BY page ASC")
    fun observeBookmarksForDocument(documentId: String): Flow<List<DocumentBookmarkEntity>>

    @Query("SELECT * FROM document_bookmarks WHERE documentId = :documentId ORDER BY page ASC")
    suspend fun getBookmarksForDocumentOnce(documentId: String): List<DocumentBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: DocumentBookmarkEntity)

    @Query("DELETE FROM document_bookmarks WHERE documentId = :documentId AND page = :page")
    suspend fun delete(documentId: String, page: Int)
}

@Dao
interface DocumentSummaryDao {
    @Query("SELECT * FROM document_summaries ORDER BY createdAt DESC, startPage ASC")
    fun observeAllSummaries(): Flow<List<DocumentSummaryEntity>>

    @Query("SELECT * FROM document_summaries WHERE documentId = :documentId ORDER BY createdAt DESC, startPage ASC")
    fun observeSummariesForDocument(documentId: String): Flow<List<DocumentSummaryEntity>>

    @Query("SELECT * FROM document_summaries WHERE documentId = :documentId ORDER BY createdAt DESC, startPage ASC")
    suspend fun getSummariesForDocumentOnce(documentId: String): List<DocumentSummaryEntity>

    @Query("SELECT * FROM document_summaries ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<DocumentSummaryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(summary: DocumentSummaryEntity)

    @Query("DELETE FROM document_summaries WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SearchIndexDao {
    @Insert
    suspend fun insert(entry: SearchIndexEntity)

    @Insert
    suspend fun insertAll(entries: List<SearchIndexEntity>)

    @Query("DELETE FROM search_index WHERE sourceGroup = :sourceGroup AND itemId = :itemId")
    suspend fun deleteByGroupAndItemId(sourceGroup: String, itemId: String)

    @Query("DELETE FROM search_index WHERE sourceGroup = :sourceGroup AND itemId IN (:itemIds)")
    suspend fun deleteByGroupAndItemIds(sourceGroup: String, itemIds: List<String>)

    @Query("DELETE FROM search_index WHERE sourceGroup = :sourceGroup")
    suspend fun deleteByGroup(sourceGroup: String)

    @Query("DELETE FROM search_index WHERE sourceGroup = :sourceGroup AND SUBSTR(itemId, 1, 7) = 'import_'")
    suspend fun deleteImportedByGroup(sourceGroup: String)

    @Query("DELETE FROM search_index WHERE sourceGroup = :sourceGroup AND SUBSTR(itemId, 1, LENGTH(:prefix)) = :prefix")
    suspend fun deleteByGroupAndItemIdPrefix(sourceGroup: String, prefix: String)

    @Query("DELETE FROM search_index WHERE sourceGroup = 'QBANK' AND itemId IN (SELECT id FROM vignettes WHERE isAiGenerated = 1)")
    suspend fun deleteAiGeneratedVignettes()

    @Query("DELETE FROM search_index WHERE sourceGroup = 'NOTES' AND itemId IN (SELECT id FROM notebook_notes WHERE isUserIngested = 1 AND sourceDocumentId = '')")
    suspend fun deleteUserIngestedNotes()

    @Query("DELETE FROM search_index WHERE sourceGroup = 'ANKI' AND itemId IN (SELECT id FROM anki_cards WHERE isAiGenerated = 1 AND sourceDocumentId = '')")
    suspend fun deleteAiGeneratedAnkiCards()

    @Query("DELETE FROM search_index WHERE sourceGroup = 'NOTES' AND itemId IN (SELECT id FROM notebook_notes WHERE sourceDocumentId = :documentId)")
    suspend fun deleteNotesForDocument(documentId: String)

    @Query("DELETE FROM search_index WHERE sourceGroup = 'ANKI' AND itemId IN (SELECT id FROM anki_cards WHERE sourceDocumentId = :documentId)")
    suspend fun deleteAnkiCardsForDocument(documentId: String)

    @Query("DELETE FROM search_index WHERE sourceGroup = 'LIBRARY_PAGES' AND CAST(itemId AS INTEGER) IN (SELECT id FROM document_pages WHERE documentId = :documentId)")
    suspend fun deleteLibraryPagesForDocument(documentId: String)

    @Query("SELECT * FROM notebook_notes WHERE sourceDocumentId = :documentId")
    suspend fun getNotesForDocument(documentId: String): List<NotebookNoteEntity>

    @Query("SELECT * FROM anki_cards WHERE sourceDocumentId = :documentId")
    suspend fun getAnkiCardsForDocument(documentId: String): List<AnkiCardEntity>

    @Query("DELETE FROM search_index")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM search_index")
    suspend fun count(): Int

    @Query(
        """
        INSERT INTO search_index (sourceGroup, itemId, titleText, bodyText)
        SELECT 'QBANK',
               id,
               title,
               clinicalVignette || ' ' || optionA || ' ' || optionB || ' ' || optionC || ' ' || optionD || ' ' || optionE
        FROM vignettes
        """
    )
    suspend fun rebuildQBankFromExisting()

    @Query(
        """
        INSERT INTO search_index (sourceGroup, itemId, titleText, bodyText)
        SELECT 'NOTES',
               id,
               title,
               speakerFaculty || ' ' || examFocus || ' ' || primaryTopics || ' ' || cleanedMarkdown || ' ' || auditCorrectionNote || ' ' || userComment
        FROM notebook_notes
        WHERE id != 'sync_phase2_test_log' AND notebookId != 'phase2_sync'
        """
    )
    suspend fun rebuildNotesFromExisting()

    @Query(
        """
        INSERT INTO search_index (sourceGroup, itemId, titleText, bodyText)
        SELECT 'LIBRARY_PAGES',
               CAST(id AS TEXT),
               '',
               text
        FROM document_pages
        """
    )
    suspend fun rebuildLibraryPagesFromExisting()

    @Query(
        """
        INSERT INTO search_index (sourceGroup, itemId, titleText, bodyText)
        SELECT 'ANKI',
               id,
               '',
               front || ' ' || back || ' ' || extra
        FROM anki_cards
        """
    )
    suspend fun rebuildAnkiFromExisting()

    @Query(
        """
        INSERT INTO search_index (sourceGroup, itemId, titleText, bodyText)
        SELECT 'TUTOR',
               CAST(id AS TEXT),
               modeLabel,
               content || ' ' || groundingSources
        FROM tutor_messages
        """
    )
    suspend fun rebuildTutorFromExisting()
}

@Dao
interface VignetteCaseDetailDao {
    @Query("SELECT * FROM vignette_case_detail")
    fun observeAll(): Flow<List<VignetteCaseDetailEntity>>

    @Query("SELECT * FROM vignette_case_detail")
    suspend fun getAllOnce(): List<VignetteCaseDetailEntity>

    @Query("SELECT * FROM vignette_case_detail WHERE vignette_id = :vignetteId LIMIT 1")
    suspend fun getById(vignetteId: String): VignetteCaseDetailEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(detail: VignetteCaseDetailEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(details: List<VignetteCaseDetailEntity>)
}

@Dao
interface VignetteCitationAuditDao {
    @Query("SELECT * FROM vignette_citation_audit")
    fun observeAll(): Flow<List<VignetteCitationAuditEntity>>

    @Query("SELECT * FROM vignette_citation_audit")
    suspend fun getAllOnce(): List<VignetteCitationAuditEntity>

    @Query("SELECT * FROM vignette_citation_audit WHERE vignette_id = :vignetteId LIMIT 1")
    suspend fun getById(vignetteId: String): VignetteCitationAuditEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(audit: VignetteCitationAuditEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(audits: List<VignetteCitationAuditEntity>)
}

@Dao
interface SrsStateV6Dao {
    @Query("SELECT * FROM srs_state_v6")
    fun observeAll(): Flow<List<SrsStateV6Entity>>

    @Query("SELECT * FROM srs_state_v6 WHERE item_type = :itemType")
    fun observeByType(itemType: String): Flow<List<SrsStateV6Entity>>

    @Query("SELECT * FROM srs_state_v6")
    suspend fun getAllOnce(): List<SrsStateV6Entity>

    @Query("SELECT * FROM srs_state_v6 WHERE item_type = :itemType AND item_id = :itemId LIMIT 1")
    suspend fun getByKey(itemType: String, itemId: String): SrsStateV6Entity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SrsStateV6Entity)

    @Query("DELETE FROM srs_state_v6 WHERE item_type = :itemType AND item_id = :itemId")
    suspend fun deleteByKey(itemType: String, itemId: String)
}

@Dao
interface VignetteLeafDao {
    @Query("SELECT * FROM vignette_leaf")
    fun observeAll(): Flow<List<VignetteLeafEntity>>

    @Query("SELECT * FROM vignette_leaf")
    suspend fun getAllOnce(): List<VignetteLeafEntity>

    @Query("SELECT * FROM vignette_leaf WHERE leaf_id = :leafId")
    suspend fun getByLeafId(leafId: String): List<VignetteLeafEntity>

    @Query("SELECT vignette_id FROM vignette_leaf WHERE leaf_id = :leafId")
    suspend fun getVignetteIdsForLeaf(leafId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: VignetteLeafEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entities: List<VignetteLeafEntity>)

    @Query(
        """
        SELECT v.id AS vignetteId, v.title AS title, v.clinicalVignette AS clinicalVignette
        FROM vignettes v
        INNER JOIN vignette_leaf vl ON vl.vignette_id = v.id
        WHERE vl.leaf_id = :leafId
        """
    )
    suspend fun getVignetteSummariesForLeaf(leafId: String): List<LeafVignetteSummary>
}

data class LeafVignetteSummary(
    val vignetteId: String,
    val title: String,
    val clinicalVignette: String
)

@Dao
interface TutorCaseDao {
    @Query("SELECT * FROM tutor_case ORDER BY created_at DESC")
    fun observeAll(): Flow<List<TutorCaseEntity>>

    @Query("SELECT * FROM tutor_case ORDER BY created_at DESC")
    suspend fun getAllOnce(): List<TutorCaseEntity>

    @Query("SELECT * FROM tutor_case WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TutorCaseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tutorCase: TutorCaseEntity)

    @Query("UPDATE tutor_case SET saved_to_qbank = 1 WHERE id = :id")
    suspend fun markSavedToQbank(id: String)

    @Query("DELETE FROM tutor_case WHERE id = :id")
    suspend fun deleteById(id: String)
}
