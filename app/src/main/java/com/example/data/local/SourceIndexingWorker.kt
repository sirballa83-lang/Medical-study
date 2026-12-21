package com.example.data.local

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class SourceIndexingJobState(
    val isRunning: Boolean = false,
    val isFinished: Boolean = false,
    val isCancelled: Boolean = false,
    val isFailed: Boolean = false,
    val sourceId: String = "",
    val sourceName: String = "",
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val sourceIndex: Int = 0,
    val totalSources: Int = 0,
    val indexedCount: Int = 0,
    val needsOcrCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val statusMessage: String = ""
)

class SourceIndexingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = MedMasteryDatabase.getInstance(applicationContext)
        val indexer = SourceIndexer.create(applicationContext, db)
        val singleSourceId = inputData.getString(KEY_SOURCE_ID).orEmpty()
        val onlyPending = inputData.getBoolean(KEY_ONLY_PENDING, true)

        return try {
            val outcomes = if (singleSourceId.isNotBlank()) {
                listOf(
                    indexer.indexSourceById(
                        sourceId = singleSourceId,
                        isCancelled = { isStopped },
                        onProgress = { progress ->
                            setProgressAsync(buildProgressData(progress))
                        }
                    )
                )
            } else {
                indexer.indexAllSources(
                    onlyPending = onlyPending,
                    isCancelled = { isStopped },
                    onProgress = { progress ->
                        setProgressAsync(buildProgressData(progress))
                    }
                )
            }

            val indexed = outcomes.count { it is SourceIndexOutcome.Indexed }
            val needsOcr = outcomes.count { it is SourceIndexOutcome.NeedsOcr }
            val skipped = outcomes.count { it is SourceIndexOutcome.Skipped }
            val failed = outcomes.count { it is SourceIndexOutcome.Failed }

            Result.success(
                Data.Builder()
                    .putInt(KEY_INDEXED_COUNT, indexed)
                    .putInt(KEY_NEEDS_OCR_COUNT, needsOcr)
                    .putInt(KEY_SKIPPED_COUNT, skipped)
                    .putInt(KEY_FAILED_COUNT, failed)
                    .build()
            )
        } catch (_: CancellationException) {
            Result.failure(
                Data.Builder()
                    .putString(KEY_ERROR_MESSAGE, "Indexing cancelled.")
                    .build()
            )
        } catch (e: Exception) {
            Result.failure(
                Data.Builder()
                    .putString(KEY_ERROR_MESSAGE, e.message ?: "Indexing failed.")
                    .build()
            )
        }
    }

    private fun buildProgressData(progress: SourceIndexingProgress): Data {
        return Data.Builder()
            .putString(KEY_PROGRESS_SOURCE_ID, progress.sourceId)
            .putString(KEY_PROGRESS_SOURCE_NAME, progress.sourceName)
            .putInt(KEY_PROGRESS_PAGE, progress.currentPage)
            .putInt(KEY_PROGRESS_TOTAL_PAGES, progress.totalPages)
            .putInt(KEY_PROGRESS_SOURCE_INDEX, progress.sourceIndex)
            .putInt(KEY_PROGRESS_TOTAL_SOURCES, progress.totalSources)
            .build()
    }

    companion object {
        const val KEY_SOURCE_ID = "source_id"
        const val KEY_ONLY_PENDING = "only_pending"

        const val KEY_PROGRESS_SOURCE_ID = "progress_source_id"
        const val KEY_PROGRESS_SOURCE_NAME = "progress_source_name"
        const val KEY_PROGRESS_PAGE = "progress_page"
        const val KEY_PROGRESS_TOTAL_PAGES = "progress_total_pages"
        const val KEY_PROGRESS_SOURCE_INDEX = "progress_source_index"
        const val KEY_PROGRESS_TOTAL_SOURCES = "progress_total_sources"

        const val KEY_INDEXED_COUNT = "indexed_count"
        const val KEY_NEEDS_OCR_COUNT = "needs_ocr_count"
        const val KEY_SKIPPED_COUNT = "skipped_count"
        const val KEY_FAILED_COUNT = "failed_count"
        const val KEY_ERROR_MESSAGE = "error_message"
    }
}

object SourceIndexingWorkManager {
    const val UNIQUE_WORK_NAME = "med_mastery_source_indexing"
    const val WORK_TAG = "source_indexing_job"

    fun enqueueIndexAll(
        context: Context,
        onlyPending: Boolean = true
    ): UUID {
        val request = OneTimeWorkRequestBuilder<SourceIndexingWorker>()
            .addTag(WORK_TAG)
            .setInputData(
                Data.Builder()
                    .putBoolean(SourceIndexingWorker.KEY_ONLY_PENDING, onlyPending)
                    .build()
            )
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        return request.id
    }

    fun enqueueIndexSource(
        context: Context,
        sourceId: String
    ): UUID {
        val request = OneTimeWorkRequestBuilder<SourceIndexingWorker>()
            .addTag(WORK_TAG)
            .setInputData(
                Data.Builder()
                    .putString(SourceIndexingWorker.KEY_SOURCE_ID, sourceId)
                    .build()
            )
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        return request.id
    }

    fun cancelIndexing(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    fun observeJobState(context: Context): Flow<SourceIndexingJobState> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
            .map { infos -> mapWorkInfosToState(infos) }
    }

    fun mapWorkInfosToState(infos: List<WorkInfo>): SourceIndexingJobState {
        val info = infos.firstOrNull() ?: return SourceIndexingJobState()
        val progress = info.progress
        val output = info.outputData
        val indexed = output.getInt(SourceIndexingWorker.KEY_INDEXED_COUNT, 0)
        val needsOcr = output.getInt(SourceIndexingWorker.KEY_NEEDS_OCR_COUNT, 0)
        val skipped = output.getInt(SourceIndexingWorker.KEY_SKIPPED_COUNT, 0)
        val failed = output.getInt(SourceIndexingWorker.KEY_FAILED_COUNT, 0)
        val err = output.getString(SourceIndexingWorker.KEY_ERROR_MESSAGE).orEmpty()

        val statusMessage = when (info.state) {
            WorkInfo.State.ENQUEUED,
            WorkInfo.State.BLOCKED -> "Preparing source indexing..."
            WorkInfo.State.RUNNING -> {
                val name = progress.getString(SourceIndexingWorker.KEY_PROGRESS_SOURCE_NAME).orEmpty()
                val page = progress.getInt(SourceIndexingWorker.KEY_PROGRESS_PAGE, 0)
                val totalPages = progress.getInt(SourceIndexingWorker.KEY_PROGRESS_TOTAL_PAGES, 0)
                if (name.isNotBlank() && totalPages > 0) {
                    "Indexing \"$name\" ($page/$totalPages)..."
                } else {
                    "Indexing sources..."
                }
            }
            WorkInfo.State.SUCCEEDED -> buildString {
                append("Indexed $indexed")
                if (needsOcr > 0) append(" · $needsOcr needs OCR")
                if (skipped > 0) append(" · $skipped skipped")
                if (failed > 0) append(" · $failed failed")
            }
            WorkInfo.State.CANCELLED -> "Indexing cancelled."
            WorkInfo.State.FAILED -> err.ifBlank { "Indexing failed." }
        }

        return SourceIndexingJobState(
            isRunning = info.state == WorkInfo.State.ENQUEUED ||
                info.state == WorkInfo.State.RUNNING ||
                info.state == WorkInfo.State.BLOCKED,
            isFinished = info.state == WorkInfo.State.SUCCEEDED,
            isCancelled = info.state == WorkInfo.State.CANCELLED,
            isFailed = info.state == WorkInfo.State.FAILED,
            sourceId = progress.getString(SourceIndexingWorker.KEY_PROGRESS_SOURCE_ID).orEmpty(),
            sourceName = progress.getString(SourceIndexingWorker.KEY_PROGRESS_SOURCE_NAME).orEmpty(),
            currentPage = progress.getInt(SourceIndexingWorker.KEY_PROGRESS_PAGE, 0),
            totalPages = progress.getInt(SourceIndexingWorker.KEY_PROGRESS_TOTAL_PAGES, 0),
            sourceIndex = progress.getInt(SourceIndexingWorker.KEY_PROGRESS_SOURCE_INDEX, 0),
            totalSources = progress.getInt(SourceIndexingWorker.KEY_PROGRESS_TOTAL_SOURCES, 0),
            indexedCount = indexed,
            needsOcrCount = needsOcr,
            skippedCount = skipped,
            failedCount = failed,
            statusMessage = statusMessage
        )
    }
}
