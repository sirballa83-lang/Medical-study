package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(
    tableName = "source_chunk",
    foreignKeys = [
        ForeignKey(
            entity = SourceDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["source_id"], name = "index_source_chunk_source_id")
    ]
)
data class SourceChunkEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "source_id")
    val sourceId: String,
    @ColumnInfo(name = "page_number")
    val pageNumber: Int,
    @ColumnInfo(name = "chunk_index")
    val chunkIndex: Int,
    @ColumnInfo(name = "text")
    val text: String
)

@Fts4(
    contentEntity = SourceChunkEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    notIndexed = ["source_id"]
)
@Entity(tableName = "source_chunk_fts")
data class SourceChunkFtsEntity(
    @ColumnInfo(name = "source_id")
    val sourceId: String,
    @ColumnInfo(name = "text")
    val text: String
)

data class SourceChunkSearchHit(
    val chunkId: Long,
    val sourceId: String,
    val sourceName: String,
    val pageNumber: Int,
    val chunkIndex: Int,
    val text: String
)

@Dao
interface SourceChunkDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chunks: List<SourceChunkEntity>)

    @Query("SELECT * FROM source_chunk WHERE source_id = :sourceId ORDER BY page_number ASC, chunk_index ASC")
    suspend fun getBySourceId(sourceId: String): List<SourceChunkEntity>

    @Query("SELECT COUNT(*) FROM source_chunk WHERE source_id = :sourceId")
    suspend fun countBySourceId(sourceId: String): Int

    @Query("SELECT COUNT(*) FROM source_chunk")
    suspend fun countAll(): Int

    @Query("DELETE FROM source_chunk WHERE source_id = :sourceId")
    suspend fun deleteBySourceId(sourceId: String)

    @Query(
        """
        SELECT sc.id AS chunkId,
               sc.source_id AS sourceId,
               sd.name AS sourceName,
               sc.page_number AS pageNumber,
               sc.chunk_index AS chunkIndex,
               sc.text AS text
        FROM source_chunk_fts
        INNER JOIN source_chunk AS sc ON sc.rowid = source_chunk_fts.docid
        INNER JOIN source_document AS sd ON sd.id = sc.source_id
        WHERE source_chunk_fts MATCH :matchQuery
        ORDER BY sc.source_id ASC, sc.page_number ASC, sc.chunk_index ASC
        LIMIT :limit
        """
    )
    suspend fun search(matchQuery: String, limit: Int = 50): List<SourceChunkSearchHit>

    @Query(
        """
        SELECT sc.id AS chunkId,
               sc.source_id AS sourceId,
               sd.name AS sourceName,
               sc.page_number AS pageNumber,
               sc.chunk_index AS chunkIndex,
               sc.text AS text
        FROM source_chunk_fts
        INNER JOIN source_chunk AS sc ON sc.rowid = source_chunk_fts.docid
        INNER JOIN source_document AS sd ON sd.id = sc.source_id
        WHERE source_chunk_fts MATCH :matchQuery
          AND sc.source_id = :sourceId
        ORDER BY sc.page_number ASC, sc.chunk_index ASC
        LIMIT :limit
        """
    )
    suspend fun searchInSource(
        sourceId: String,
        matchQuery: String,
        limit: Int = 50
    ): List<SourceChunkSearchHit>
}
