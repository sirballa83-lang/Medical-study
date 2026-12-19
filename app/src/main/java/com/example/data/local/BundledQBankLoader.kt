package com.example.data.local

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.example.data.model.AppSearchGroup
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

const val QBANK_MCQ_ASSET_DIR = "qbank_mcq"
const val CURRENT_QBANK_MCQ_BUNDLE_VERSION = 2

data class BundledQBankItemValidationResult(
    val vignette: VignetteEntity?,
    val skipReason: String?
)

data class BundledQBankLoadReport(
    val bundleVersion: Int,
    val ranLoad: Boolean,
    val filesScanned: Int,
    val acceptedCount: Int,
    val insertedCount: Int,
    val skippedCount: Int,
    val skippedReasons: List<String> = emptyList(),
    val duplicateIds: List<String> = emptyList()
)

data class BundledQBankParseResult(
    val filesScanned: Int,
    val accepted: List<VignetteEntity>,
    val skippedCount: Int,
    val skippedReasons: List<String>,
    val duplicateIds: List<String>
)

/**
 * Loads bundled MCQ banks from `app/src/main/assets/qbank_mcq/`.
 * - Parses every `.json` file as a JSON array using the flat [VignetteEntity] schema.
 * - Validates option counts (4..5 non-empty), `correctOption`, and non-empty phase fields.
 * - Never overwrites existing Room rows (`insertMissingVignettes` uses `OnConflictStrategy.IGNORE`).
 * - Tracks the completed bundle version via [StudyPreferencesStore] so each version runs once.
 */
object BundledQBankLoader {
    private const val TAG = "BundledQBankLoader"
    private const val INSERT_BATCH_SIZE = 100
    private val OPTION_LETTERS = listOf("A", "B", "C", "D", "E")

    fun validateAndParseItem(
        obj: JSONObject,
        sourceFile: String,
        index: Int
    ): BundledQBankItemValidationResult {
        val id = obj.optString("id", "").trim()
        if (id.isEmpty()) {
            return invalid(sourceFile, index, "<missing-id>", "missing id")
        }
        val subjectTrackId = obj.optString("subjectTrackId", "").trim()
        if (subjectTrackId.isEmpty()) {
            return invalid(sourceFile, index, id, "missing subjectTrackId")
        }
        val title = obj.optString("title", "").trim()
        if (title.isEmpty()) {
            return invalid(sourceFile, index, id, "missing title")
        }
        val clinicalVignette = obj.optString("clinicalVignette", "").trim()
        if (clinicalVignette.isEmpty()) {
            return invalid(sourceFile, index, id, "missing clinicalVignette")
        }

        val optionValues = mapOf(
            "A" to obj.optString("optionA", "").trim(),
            "B" to obj.optString("optionB", "").trim(),
            "C" to obj.optString("optionC", "").trim(),
            "D" to obj.optString("optionD", "").trim(),
            "E" to obj.optString("optionE", "").trim()
        )
        val nonEmptyOptionLetters = OPTION_LETTERS.filter { optionValues[it].orEmpty().isNotEmpty() }
        if (nonEmptyOptionLetters.size !in 4..5) {
            return invalid(
                sourceFile,
                index,
                id,
                "expected 4 or 5 non-empty options, found ${nonEmptyOptionLetters.size}"
            )
        }

        // Reject extra non-empty option keys beyond A-E if present in malformed JSON.
        val extraOptionKeys = obj.keys().asSequence()
            .filter { key ->
                key.startsWith("option") &&
                    key.length == 7 &&
                    key[6] in 'F'..'Z' &&
                    obj.optString(key, "").trim().isNotEmpty()
            }
            .toList()
        if (extraOptionKeys.isNotEmpty()) {
            return invalid(
                sourceFile,
                index,
                id,
                "more than 5 options provided (${extraOptionKeys.joinToString(",")})"
            )
        }

        val correctOption = obj.optString("correctOption", "").trim().uppercase()
        if (correctOption !in nonEmptyOptionLetters) {
            return invalid(
                sourceFile,
                index,
                id,
                "correctOption '$correctOption' is not one of non-empty options $nonEmptyOptionLetters"
            )
        }

        val phase1 = obj.optString("phase1ProbeHint", "").trim()
        val phase2 = obj.optString("phase2DeductiveChain", "").trim()
        val phase3 = obj.optString("phase3DistractorAudit", "").trim()
        val phase4 = obj.optString("phase4RevisionRows", "").trim()
        val phase5 = obj.optString("phase5SynapseLink", "").trim()

        val emptyPhases = buildList {
            if (phase1.isEmpty()) add("phase1ProbeHint")
            if (phase2.isEmpty()) add("phase2DeductiveChain")
            if (phase3.isEmpty()) add("phase3DistractorAudit")
            if (phase4.isEmpty()) add("phase4RevisionRows")
            if (phase5.isEmpty()) add("phase5SynapseLink")
        }
        if (emptyPhases.isNotEmpty()) {
            return invalid(
                sourceFile,
                index,
                id,
                "empty phase field(s): ${emptyPhases.joinToString(", ")}"
            )
        }

        val createdAt = obj.optLong("createdAt", System.currentTimeMillis())
        return BundledQBankItemValidationResult(
            vignette = VignetteEntity(
                id = id,
                subjectTrackId = subjectTrackId,
                examTracksCsv = obj.optString("examTracksCsv", "").trim(),
                confidenceTag = obj.optString("confidenceTag", "").trim(),
                title = title,
                clinicalVignette = clinicalVignette,
                optionA = optionValues["A"].orEmpty(),
                optionB = optionValues["B"].orEmpty(),
                optionC = optionValues["C"].orEmpty(),
                optionD = optionValues["D"].orEmpty(),
                optionE = optionValues["E"].orEmpty(),
                correctOption = correctOption,
                phase1ProbeHint = phase1,
                phase2DeductiveChain = phase2,
                phase3DistractorAudit = phase3,
                phase4RevisionRows = phase4,
                ethiopianVsInternational = obj.optString("ethiopianVsInternational", "").trim(),
                phase5SynapseLink = phase5,
                similarConceptFollowup = obj.optString("similarConceptFollowup", "").trim(),
                isAiGenerated = false,
                createdAt = createdAt
            ),
            skipReason = null
        )
    }

    fun parseJsonFiles(
        files: List<Pair<String, String>>,
        logWarning: (String) -> Unit = { Log.w(TAG, it) }
    ): BundledQBankParseResult {
        val accepted = mutableListOf<VignetteEntity>()
        val skippedReasons = mutableListOf<String>()
        val duplicateIds = mutableListOf<String>()
        val seenIds = mutableSetOf<String>()

        for ((fileName, rawJson) in files.sortedBy { it.first }) {
            val array = try {
                JSONArray(rawJson)
            } catch (e: Exception) {
                val reason = "$fileName: invalid JSON array (${e.message ?: e::class.java.simpleName})"
                skippedReasons.add(reason)
                logWarning("Skipping bundled file: $reason")
                continue
            }
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                if (obj == null) {
                    val reason = "$fileName[$i]: entry is not a JSON object"
                    skippedReasons.add(reason)
                    logWarning("Skipping bundled item: $reason")
                    continue
                }
                val parsed = validateAndParseItem(obj, fileName, i)
                val entity = parsed.vignette
                if (entity == null) {
                    val reason = parsed.skipReason ?: "$fileName[$i]: validation failed"
                    skippedReasons.add(reason)
                    logWarning("Skipping bundled item: $reason")
                    continue
                }
                if (!seenIds.add(entity.id)) {
                    val reason = "$fileName[$i] (${entity.id}): duplicate id across bundled qbank_mcq files"
                    duplicateIds.add(entity.id)
                    skippedReasons.add(reason)
                    logWarning("Skipping duplicate bundled item: $reason")
                    continue
                }
                accepted.add(entity)
            }
        }

        return BundledQBankParseResult(
            filesScanned = files.size,
            accepted = accepted,
            skippedCount = skippedReasons.size,
            skippedReasons = skippedReasons,
            duplicateIds = duplicateIds
        )
    }

    fun readAssetJsonFiles(
        context: Context,
        assetDir: String = QBANK_MCQ_ASSET_DIR
    ): List<Pair<String, String>> {
        val names = try {
            context.assets.list(assetDir)
                ?.filter { it.endsWith(".json", ignoreCase = true) }
                ?.sorted()
                .orEmpty()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to list assets/$assetDir", e)
            emptyList()
        }
        return names.mapNotNull { fileName ->
            try {
                val text = context.assets.open("$assetDir/$fileName")
                    .bufferedReader()
                    .use { it.readText() }
                fileName to text
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read assets/$assetDir/$fileName", e)
                null
            }
        }
    }

    fun readDirectoryJsonFiles(dir: File): List<Pair<String, String>> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.endsWith(".json", ignoreCase = true) }
            .sortedBy { it.name }
            .map { file -> file.name to file.readText() }
    }

    suspend fun loadBundledQBankIfNeeded(
        context: Context,
        db: MedMasteryDatabase,
        prefsStore: StudyPreferencesStore,
        bundleVersion: Int = CURRENT_QBANK_MCQ_BUNDLE_VERSION,
        assetDir: String = QBANK_MCQ_ASSET_DIR,
        jsonFilesOverride: List<Pair<String, String>>? = null
    ): BundledQBankLoadReport {
        val alreadyLoadedVersion = prefsStore.getQBankMcqBundleVersion()
        if (alreadyLoadedVersion >= bundleVersion) {
            return BundledQBankLoadReport(
                bundleVersion = alreadyLoadedVersion,
                ranLoad = false,
                filesScanned = prefsStore.getQBankMcqFilesCount(),
                acceptedCount = 0,
                insertedCount = 0,
                skippedCount = prefsStore.qbankMcqSkippedCount.value
            )
        }

        val files = jsonFilesOverride ?: readAssetJsonFiles(context, assetDir)
        val parseResult = parseJsonFiles(files)

        val insertedCount = if (parseResult.accepted.isNotEmpty()) {
            val countBefore = db.vignetteDao().count()
            db.withTransaction {
                parseResult.accepted.chunked(INSERT_BATCH_SIZE).forEach { batch ->
                    db.vignetteDao().insertMissingVignettes(batch)
                }
                val countAfter = db.vignetteDao().count()
                if (countAfter > countBefore) {
                    db.searchIndexDao().deleteByGroup(AppSearchGroup.QBANK.name)
                    db.searchIndexDao().rebuildQBankFromExisting()
                }
            }
            (db.vignetteDao().count() - countBefore).coerceAtLeast(0)
        } else {
            0
        }

        prefsStore.setQBankMcqLoadMeta(
            bundleVersion = bundleVersion,
            filesScanned = parseResult.filesScanned,
            addedCount = insertedCount,
            skippedCount = parseResult.skippedCount
        )

        return BundledQBankLoadReport(
            bundleVersion = bundleVersion,
            ranLoad = true,
            filesScanned = parseResult.filesScanned,
            acceptedCount = parseResult.accepted.size,
            insertedCount = insertedCount,
            skippedCount = parseResult.skippedCount,
            skippedReasons = parseResult.skippedReasons,
            duplicateIds = parseResult.duplicateIds
        )
    }

    private fun invalid(
        sourceFile: String,
        index: Int,
        id: String,
        reason: String
    ): BundledQBankItemValidationResult {
        return BundledQBankItemValidationResult(
            vignette = null,
            skipReason = "$sourceFile[$index] ($id): $reason"
        )
    }
}
