package com.example.data.local

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.model.ErrorType
import com.example.data.model.TestSessionEngine
import java.io.File

data class ExportedTsvFile(
    val fileName: String,
    val shareUri: Uri,
    val displayLocation: String,
    val rowCount: Int
)

object AnkiTsvExporter {
    const val PERSONAL_USE_NOTICE =
        "For personal study use. Do not publish exported decks that contain licensed question text."

    fun escapeHtmlAndFlatten(raw: String): String {
        val escaped = buildString(raw.length + 16) {
            raw.forEach { ch ->
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    '|' -> append("&#124;")
                    '\t' -> append("    ")
                    '\r' -> Unit
                    '\n' -> append("<br>")
                    else -> append(ch)
                }
            }
        }
        return escaped.trim()
    }

    fun buildTsv(
        logs: List<WrongAnswerLogEntity>,
        vignettesById: Map<String, VignetteEntity>
    ): String {
        val rows = logs.mapNotNull { log ->
            val v = vignettesById[log.vignetteId]
            val stemText = if (v != null) {
                buildString {
                    append(v.title)
                    append("\n\n")
                    append(v.clinicalVignette)
                }
            } else {
                "Question ${log.vignetteId}"
            }

            val optionsLines = if (v != null) {
                TestSessionEngine.availableOptions(v).joinToString("\n") { (letter, optText) ->
                    "$letter) $optText"
                }
            } else {
                ""
            }

            val frontHtml = buildString {
                append(escapeHtmlAndFlatten(stemText))
                if (optionsLines.isNotBlank()) {
                    append("<br><br>")
                    append(escapeHtmlAndFlatten(optionsLines))
                }
            }

            val correctText = if (v != null) {
                val matchingOpt = TestSessionEngine.availableOptions(v)
                    .firstOrNull { it.first.equals(log.correctAnswer, ignoreCase = true) }
                    ?.second
                if (!matchingOpt.isNullOrBlank()) {
                    "${log.correctAnswer}) $matchingOpt"
                } else {
                    log.correctAnswer
                }
            } else {
                log.correctAnswer
            }

            val errorLabel = ErrorType.fromStored(log.errorType)?.tag
                ?: if (log.errorType.isBlank()) "Untagged" else log.errorType
            val userNote = log.note.trim()

            val backParts = buildList {
                add("<b>Correct:</b> ${escapeHtmlAndFlatten(correctText)}")
                add("<b>Error type:</b> ${escapeHtmlAndFlatten(errorLabel)}")
                if (userNote.isNotBlank()) {
                    add("<b>Note:</b> ${escapeHtmlAndFlatten(userNote)}")
                }
            }
            val backHtml = backParts.joinToString("<br>")

            // Strictly 2 columns separated by a single tab, with no raw newlines inside fields
            "$frontHtml\t$backHtml"
        }
        return rows.joinToString("\n")
    }

    fun saveToDownloadsAndGetUri(
        context: Context,
        tsvContent: String,
        rowCount: Int,
        timestampMillis: Long = System.currentTimeMillis()
    ): ExportedTsvFile {
        val fileName = "med_mastery_missed_anki_$timestampMillis.tsv"
        val bytes = tsvContent.toByteArray(Charsets.UTF_8)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/tab-separated-values")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return ExportedTsvFile(
                    fileName = fileName,
                    shareUri = uri,
                    displayLocation = "Downloads/$fileName",
                    rowCount = rowCount
                )
            }
        }

        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val outFile = File(dir, fileName)
        outFile.writeBytes(bytes)
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )
        return ExportedTsvFile(
            fileName = fileName,
            shareUri = shareUri,
            displayLocation = outFile.absolutePath,
            rowCount = rowCount
        )
    }
}
