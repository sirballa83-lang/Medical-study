package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "source_document")
data class SourceDocumentEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "stored_path")
    val storedPath: String,
    @ColumnInfo(name = "imported_at")
    val importedAt: Long
)

@Dao
interface SourceDocumentDao {
    @Query("SELECT * FROM source_document ORDER BY imported_at DESC")
    fun observeAll(): Flow<List<SourceDocumentEntity>>

    @Query("SELECT * FROM source_document ORDER BY imported_at DESC")
    suspend fun getAllOnce(): List<SourceDocumentEntity>

    @Query("SELECT * FROM source_document WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SourceDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SourceDocumentEntity)

    @Query("DELETE FROM source_document WHERE id = :id")
    suspend fun deleteById(id: String)
}
