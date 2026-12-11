package com.example.data.local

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

    @Query("UPDATE notebook_notes SET cleanedMarkdown = :excerpt, userComment = :comment WHERE id = :id")
    suspend fun updateLibraryNoteContent(id: String, excerpt: String, comment: String)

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
}

@Dao
interface VignetteDao {
    @Query("SELECT * FROM vignettes ORDER BY createdAt DESC")
    fun observeAllVignettes(): Flow<List<VignetteEntity>>

    @Query("SELECT * FROM vignettes")
    suspend fun getAllOnce(): List<VignetteEntity>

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
}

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

    @Query("SELECT COUNT(*) FROM anki_cards")
    suspend fun count(): Int
}

@Dao
interface TutorMessageDao {
    @Query("SELECT * FROM tutor_messages ORDER BY id ASC")
    fun observeMessages(): Flow<List<TutorMessageEntity>>

    @Query("SELECT * FROM tutor_messages ORDER BY id ASC")
    suspend fun getAllOnce(): List<TutorMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: TutorMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(messages: List<TutorMessageEntity>)

    @Query("DELETE FROM tutor_messages")
    suspend fun clearAll()
}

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
    suspend fun insertPages(pages: List<DocumentPageEntity>)

    @Transaction
    suspend fun insertDocumentWithPages(document: DocumentEntity, pages: List<DocumentPageEntity>) {
        insertDocument(document)
        if (pages.isNotEmpty()) {
            insertPages(pages)
        }
    }

    @Query("UPDATE documents SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("UPDATE documents SET subjectTrackId = :subjectTrackId WHERE id = :id")
    suspend fun updateSubject(id: String, subjectTrackId: String)

    @Query("UPDATE documents SET lastPageRead = :page WHERE id = :id")
    suspend fun updateLastPageRead(id: String, page: Int)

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
