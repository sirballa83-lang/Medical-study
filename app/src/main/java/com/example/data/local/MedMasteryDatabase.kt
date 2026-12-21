package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        NotebookNoteEntity::class,
        VignetteEntity::class,
        VignetteAttemptEntity::class,
        TestBlockEntity::class,
        WrongAnswerLogEntity::class,
        AnkiCardEntity::class,
        TutorMessageEntity::class,
        DocumentEntity::class,
        DocumentPageEntity::class,
        DocumentBookmarkEntity::class,
        DocumentSummaryEntity::class,
        SearchIndexEntity::class,
        VignetteCaseDetailEntity::class,
        VignetteCitationAuditEntity::class,
        SrsStateV6Entity::class,
        VignetteLeafEntity::class,
        TutorCaseEntity::class,
        SourceDocumentEntity::class,
        SourceChunkEntity::class,
        SourceChunkFtsEntity::class
    ],
    version = 13,
    exportSchema = false
)
@TypeConverters(CaseDetailTypeConverters::class)
abstract class MedMasteryDatabase : RoomDatabase() {
    abstract fun notebookNoteDao(): NotebookNoteDao
    abstract fun vignetteDao(): VignetteDao
    abstract fun vignetteCaseDetailDao(): VignetteCaseDetailDao
    abstract fun vignetteCitationAuditDao(): VignetteCitationAuditDao
    abstract fun vignetteAttemptDao(): VignetteAttemptDao
    abstract fun testBlockDao(): TestBlockDao
    abstract fun wrongAnswerLogDao(): WrongAnswerLogDao
    abstract fun ankiCardDao(): AnkiCardDao
    abstract fun tutorMessageDao(): TutorMessageDao
    abstract fun documentDao(): DocumentDao
    abstract fun documentBookmarkDao(): DocumentBookmarkDao
    abstract fun documentSummaryDao(): DocumentSummaryDao
    abstract fun searchIndexDao(): SearchIndexDao
    abstract fun srsStateV6Dao(): SrsStateV6Dao
    abstract fun vignetteLeafDao(): VignetteLeafDao
    abstract fun tutorCaseDao(): TutorCaseDao
    abstract fun sourceDocumentDao(): SourceDocumentDao
    abstract fun sourceChunkDao(): SourceChunkDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE vignette_attempts ADD COLUMN timeSpentSeconds INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE vignette_attempts ADD COLUMN isUnanswered INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `test_blocks` (
                        `id` TEXT NOT NULL,
                        `subjectFilterId` TEXT NOT NULL,
                        `sourceFilterKey` TEXT NOT NULL,
                        `mode` TEXT NOT NULL,
                        `timerSecondsPerQuestion` INTEGER NOT NULL,
                        `questionIdsJson` TEXT NOT NULL,
                        `shuffledOrdersJson` TEXT NOT NULL,
                        `selectedOptionsJson` TEXT NOT NULL,
                        `timeSpentJson` TEXT NOT NULL,
                        `flaggedIdsJson` TEXT NOT NULL,
                        `currentIndex` INTEGER NOT NULL,
                        `remainingSecondsOnCurrent` INTEGER NOT NULL,
                        `isSubmitted` INTEGER NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `submittedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wrong_answer_logs` (
                        `vignetteId` TEXT NOT NULL,
                        `loggedAt` INTEGER NOT NULL,
                        `subjectTrackId` TEXT NOT NULL,
                        `sourceTag` TEXT NOT NULL,
                        `userAnswer` TEXT NOT NULL,
                        `correctAnswer` TEXT NOT NULL,
                        `errorType` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `timeSpentSeconds` INTEGER NOT NULL,
                        PRIMARY KEY(`vignetteId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `documents` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `originalFileName` TEXT NOT NULL,
                        `storedFileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `subjectTrackId` TEXT NOT NULL,
                        `pageCount` INTEGER NOT NULL,
                        `characterCount` INTEGER NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `hasExtractableText` INTEGER NOT NULL,
                        `importedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_pages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `documentId` TEXT NOT NULL,
                        `pageNumber` INTEGER NOT NULL,
                        `text` TEXT NOT NULL,
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_document_pages_documentId` ON `document_pages` (`documentId`)"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE documents ADD COLUMN lastPageRead INTEGER NOT NULL DEFAULT 1"
                )
                db.execSQL(
                    "ALTER TABLE notebook_notes ADD COLUMN sourceDocumentId TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE notebook_notes ADD COLUMN sourcePage INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE notebook_notes ADD COLUMN userComment TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE anki_cards ADD COLUMN sourceDocumentId TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE anki_cards ADD COLUMN sourcePage INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_bookmarks` (
                        `documentId` TEXT NOT NULL,
                        `page` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`documentId`, `page`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_summaries` (
                        `id` TEXT NOT NULL,
                        `documentId` TEXT NOT NULL,
                        `startPage` INTEGER NOT NULL,
                        `endPage` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `text` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_document_summaries_documentId` ON `document_summaries` (`documentId`)"
                )
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `search_index` USING FTS4(`sourceGroup` TEXT NOT NULL, `itemId` TEXT NOT NULL, `titleText` TEXT NOT NULL, `bodyText` TEXT NOT NULL, tokenize=unicode61, notindexed=`sourceGroup`, notindexed=`itemId`)"
                )
                db.execSQL(
                    """
                    INSERT INTO `search_index` (`sourceGroup`, `itemId`, `titleText`, `bodyText`)
                    SELECT 'QBANK',
                           `id`,
                           `title`,
                           `clinicalVignette` || ' ' || `optionA` || ' ' || `optionB` || ' ' || `optionC` || ' ' || `optionD` || ' ' || `optionE`
                    FROM `vignettes`
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `search_index` (`sourceGroup`, `itemId`, `titleText`, `bodyText`)
                    SELECT 'NOTES',
                           `id`,
                           `title`,
                           `speakerFaculty` || ' ' || `examFocus` || ' ' || `primaryTopics` || ' ' || `cleanedMarkdown` || ' ' || `auditCorrectionNote` || ' ' || `userComment`
                    FROM `notebook_notes`
                    WHERE `id` != 'sync_phase2_test_log' AND `notebookId` != 'phase2_sync'
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `search_index` (`sourceGroup`, `itemId`, `titleText`, `bodyText`)
                    SELECT 'LIBRARY_PAGES',
                           CAST(`id` AS TEXT),
                           '',
                           `text`
                    FROM `document_pages`
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `search_index` (`sourceGroup`, `itemId`, `titleText`, `bodyText`)
                    SELECT 'ANKI',
                           `id`,
                           '',
                           `front` || ' ' || `back` || ' ' || `extra`
                    FROM `anki_cards`
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `search_index` (`sourceGroup`, `itemId`, `titleText`, `bodyText`)
                    SELECT 'TUTOR',
                           CAST(`id` AS TEXT),
                           `modeLabel`,
                           `content` || ' ' || `groundingSources`
                    FROM `tutor_messages`
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_case_detail` (
                        `vignette_id` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `source_file` TEXT NOT NULL,
                        `source_item_no` INTEGER NOT NULL,
                        `probe` TEXT NOT NULL,
                        `deductive_chain` TEXT NOT NULL,
                        `option_analysis` TEXT NOT NULL,
                        `three_way` TEXT NOT NULL,
                        `guideline_matrix` TEXT NOT NULL,
                        `dose_monitoring` TEXT NOT NULL,
                        `transfer_question` TEXT NOT NULL,
                        `pearl` TEXT NOT NULL,
                        `verified_by` TEXT NOT NULL,
                        `verified_on` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_citation_audit` (
                        `vignette_id` TEXT NOT NULL,
                        `citation_status` TEXT NOT NULL,
                        `flagged_citations` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `audited_at` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9: Migration = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `srs_state_v6` (
                        `item_type` TEXT NOT NULL,
                        `item_id` TEXT NOT NULL,
                        `stability` REAL NOT NULL,
                        `difficulty` REAL NOT NULL,
                        `retrievability` REAL NOT NULL,
                        `last_review_at` INTEGER NOT NULL,
                        `next_due_at` INTEGER NOT NULL,
                        `interval_days` INTEGER NOT NULL,
                        `reps` INTEGER NOT NULL,
                        `lapses` INTEGER NOT NULL,
                        `last_grade` INTEGER NOT NULL,
                        PRIMARY KEY(`item_type`, `item_id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_9_10: Migration = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vignette_leaf` (
                        `vignette_id` TEXT NOT NULL,
                        `leaf_id` TEXT NOT NULL,
                        `difficulty_tier` TEXT NOT NULL,
                        `trap_class` TEXT NOT NULL,
                        `acuity` TEXT NOT NULL,
                        `exam_families` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`vignette_id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_10_11: Migration = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tutor_case` (
                        `id` TEXT NOT NULL,
                        `mode` TEXT NOT NULL,
                        `topic` TEXT NOT NULL,
                        `stem_or_case` TEXT NOT NULL,
                        `options_json` TEXT NOT NULL,
                        `answer_letter` TEXT NOT NULL,
                        `full_response_json` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `saved_to_qbank` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_11_12: Migration = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_document` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `mime_type` TEXT NOT NULL,
                        `size_bytes` INTEGER NOT NULL,
                        `stored_path` TEXT NOT NULL,
                        `imported_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_12_13: Migration = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_chunk` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `source_id` TEXT NOT NULL,
                        `page_number` INTEGER NOT NULL,
                        `chunk_index` INTEGER NOT NULL,
                        `text` TEXT NOT NULL,
                        FOREIGN KEY(`source_id`) REFERENCES `source_document`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_source_chunk_source_id` ON `source_chunk` (`source_id`)"
                )
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `source_chunk_fts` USING FTS4(`source_id` TEXT NOT NULL, `text` TEXT NOT NULL, tokenize=unicode61, notindexed=`source_id`, content=`source_chunk`)"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_source_chunk_fts_BEFORE_UPDATE BEFORE UPDATE ON `source_chunk` BEGIN DELETE FROM `source_chunk_fts` WHERE `docid`=OLD.`rowid`; END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_source_chunk_fts_BEFORE_DELETE BEFORE DELETE ON `source_chunk` BEGIN DELETE FROM `source_chunk_fts` WHERE `docid`=OLD.`rowid`; END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_source_chunk_fts_AFTER_UPDATE AFTER UPDATE ON `source_chunk` BEGIN INSERT INTO `source_chunk_fts`(`docid`, `source_id`, `text`) VALUES (NEW.`rowid`, NEW.`source_id`, NEW.`text`); END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_source_chunk_fts_AFTER_INSERT AFTER INSERT ON `source_chunk` BEGIN INSERT INTO `source_chunk_fts`(`docid`, `source_id`, `text`) VALUES (NEW.`rowid`, NEW.`source_id`, NEW.`text`); END"
                )
            }
        }

        @Volatile
        private var INSTANCE: MedMasteryDatabase? = null

        fun getInstance(context: Context): MedMasteryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MedMasteryDatabase::class.java,
                    "med_mastery_pro.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
