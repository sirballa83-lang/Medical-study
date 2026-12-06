package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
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

    @Query("UPDATE notebook_notes SET isBookmarked = 0")
    suspend fun resetAllBookmarks()

    @Query("DELETE FROM notebook_notes WHERE isUserIngested = 1")
    suspend fun deleteUserIngested()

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

    @Query("DELETE FROM anki_cards WHERE isAiGenerated = 1")
    suspend fun deleteAiGenerated()

    @Query("UPDATE anki_cards SET isMastered = 0")
    suspend fun resetAllMastered()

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
