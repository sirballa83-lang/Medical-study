package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AnkiTsvExporter
import com.example.data.local.ExportedTsvFile
import com.example.data.local.SrsStateV6Entity
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.local.toSrsMemoryState
import com.example.data.model.ErrorType
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.SubjectTrack
import com.example.data.model.TestSessionEngine
import com.example.srs.CurrentReviewScheduler
import com.example.srs.ReviewGrade
import com.example.srs.ReviewScheduler
import com.example.srs.ReviewSchedulerMode
import com.example.ui.components.ErrorTypeTaggerCard
import com.example.ui.components.OnCourseExplanationPanel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val FILTER_UNTAGGED = "__UNTAGGED__"

@Composable
fun WrongAnswersScreen(
    wrongAnswerLogs: List<WrongAnswerLogEntity>,
    vignettes: List<VignetteEntity>,
    onRedoMissedBlock: (List<String>) -> Unit,
    onTagWrongAnswer: (vignetteId: String, errorType: String, note: String) -> Unit,
    onDeleteLog: (String) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    reviewScheduler: ReviewScheduler = CurrentReviewScheduler(),
    srsStatesByVignetteId: Map<String, SrsStateV6Entity> = emptyMap(),
    onReviewWrongAnswerWithScheduler: (vignetteId: String, grade: ReviewGrade) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var subjectFilter by remember { mutableStateOf<SubjectTrack?>(null) }
    var sourceFilter by remember { mutableStateOf(QBankSourceFilter.ALL) }
    var errorFilter by remember { mutableStateOf<String?>(null) } // null = All, FILTER_UNTAGGED, or ErrorType.name
    var editingTagId by remember { mutableStateOf<String?>(null) }
    var reviewingVignette by remember { mutableStateOf<VignetteEntity?>(null) }
    var exportedFile by remember { mutableStateOf<ExportedTsvFile?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }

    val vignettesById = remember(vignettes) { vignettes.associateBy { it.id } }
    val dateFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }
    val srsDueDateFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }

    val filteredLogs = remember(wrongAnswerLogs, subjectFilter, sourceFilter, errorFilter) {
        wrongAnswerLogs.filter { log ->
            val subOk = subjectFilter == null || log.subjectTrackId == subjectFilter!!.id
            val srcOk = sourceFilter == QBankSourceFilter.ALL || log.sourceTag == sourceFilter.name
            val errOk = when (errorFilter) {
                null -> true
                FILTER_UNTAGGED -> log.errorType.isBlank()
                else -> log.errorType == errorFilter
            }
            subOk && srcOk && errOk
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("wrong_answers_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Wrong-Answer Log",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "${wrongAnswerLogs.size} total logged · ${filteredLogs.size} matching filters",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Re-do missed + Export to Anki Actions
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onRedoMissedBlock(filteredLogs.map { it.vignetteId })
                                },
                                enabled = filteredLogs.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("redo_missed_button")
                            ) {
                                Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Re-do missed (${filteredLogs.size})")
                            }

                            OutlinedButton(
                                onClick = {
                                    exportError = null
                                    try {
                                        val tsv = AnkiTsvExporter.buildTsv(filteredLogs, vignettesById)
                                        exportedFile = AnkiTsvExporter.saveToDownloadsAndGetUri(
                                            context = context,
                                            tsvContent = tsv,
                                            rowCount = filteredLogs.size
                                        )
                                    } catch (e: Exception) {
                                        exportError = e.localizedMessage ?: "Failed to save .tsv export."
                                    }
                                },
                                enabled = filteredLogs.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("export_missed_anki_button")
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export missed to Anki")
                            }
                        }

                        Text(
                            text = AnkiTsvExporter.PERSONAL_USE_NOTICE,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("anki_export_personal_notice")
                        )

                        exportedFile?.let { file ->
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Saved ${file.rowCount} cards (.tsv)",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            text = file.displayLocation,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/tab-separated-values"
                                                putExtra(Intent.EXTRA_STREAM, file.shareUri)
                                                putExtra(Intent.EXTRA_SUBJECT, "Med Mastery Pro Missed Questions")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(shareIntent, "Share Anki .tsv")
                                            )
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("share_exported_tsv_button")
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Share")
                                    }
                                }
                            }
                        }

                        exportError?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Filters: Subject, Source, Error Type
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Filter by Subject", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = subjectFilter == null,
                            onClick = { subjectFilter = null },
                            label = { Text("All") },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                        SubjectTrack.entries.forEach { subj ->
                            FilterChip(
                                selected = subjectFilter == subj,
                                onClick = { subjectFilter = subj },
                                label = { Text(subj.shortName) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("wrong_filter_subject_${subj.id}")
                            )
                        }
                    }

                    Text("Filter by Source", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QBankSourceFilter.entries.forEach { src ->
                            FilterChip(
                                selected = sourceFilter == src,
                                onClick = { sourceFilter = src },
                                label = { Text(src.label) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("wrong_filter_source_${src.tagKey}")
                            )
                        }
                    }

                    Text("Filter by Error Type", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = errorFilter == null,
                            onClick = { errorFilter = null },
                            label = { Text("All") },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                        FilterChip(
                            selected = errorFilter == FILTER_UNTAGGED,
                            onClick = { errorFilter = FILTER_UNTAGGED },
                            label = { Text("Untagged") },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        )
                        ErrorType.entries.forEach { err ->
                            FilterChip(
                                selected = errorFilter == err.name,
                                onClick = { errorFilter = err.name },
                                label = { Text(err.tag) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("wrong_filter_error_${err.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            if (filteredLogs.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("No missed questions match filters", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Complete a Test or Practice block in OnCourse QBank to log and tag incorrect or timed-out questions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredLogs, key = { it.vignetteId }) { log ->
                    val vignette = vignettesById[log.vignetteId]
                    val subjectName = SubjectTrack.entries.find { it.id == log.subjectTrackId }?.shortName ?: log.subjectTrackId
                    val sourceLabel = QBankSourceFilter.fromNameOrAll(log.sourceTag).label
                    val errLabel = ErrorType.fromStored(log.errorType)?.tag ?: "Untagged"
                    val isEditing = editingTagId == log.vignetteId

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wrong_log_card_${log.vignetteId}")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Text(
                                            text = "$subjectName · $sourceLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Text(
                                            text = errLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onDeleteLog(log.vignetteId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Remove from wrong-answer log"
                                    )
                                }
                            }

                            Text(
                                text = vignette?.title ?: "Question ${log.vignetteId}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${dateFormatter.format(Date(log.loggedAt))} · Your answer: ${log.userAnswer} · Correct: ${log.correctAnswer} · ${log.timeSpentSeconds}s",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (log.note.isNotBlank()) {
                                Text(
                                    text = "Note: ${log.note}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        editingTagId = if (isEditing) null else log.vignetteId
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text(if (isEditing) "Hide Tag Editor" else "Edit Tag / Note")
                                }
                                if (vignette != null) {
                                    OutlinedButton(
                                        onClick = { reviewingVignette = vignette },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text("Review 5-Phase")
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        val title = vignette?.title ?: "Question ${log.vignetteId}"
                                        val bodyText = buildString {
                                            append(title)
                                            if (vignette != null) {
                                                append("\n\n")
                                                append(vignette.clinicalVignette)
                                                val opts = TestSessionEngine.availableOptions(vignette)
                                                if (opts.isNotEmpty()) {
                                                    append("\n\nOptions:")
                                                    opts.forEach { (letter, optText) ->
                                                        append("\n$letter. $optText")
                                                    }
                                                }
                                            }
                                            append("\n\nYour answer: ${log.userAnswer} · Correct answer: ${log.correctAnswer}")
                                            if (errLabel != "Untagged") {
                                                append("\nError type: $errLabel")
                                            }
                                            if (log.note.isNotBlank()) {
                                                append("\nMy note: ${log.note}")
                                            }
                                            if (vignette != null) {
                                                append("\n\nDeductive reasoning: ${vignette.phase2DeductiveChain}")
                                                if (vignette.ethiopianVsInternational.isNotBlank()) {
                                                    append("\nGuideline note: ${vignette.ethiopianVsInternational}")
                                                }
                                                if (vignette.phase5SynapseLink.isNotBlank()) {
                                                    append("\nSynapse link: ${vignette.phase5SynapseLink}")
                                                }
                                            }
                                        }
                                        onSendToAi(
                                            SendToAiSourceRequest(
                                                contentTitle = title,
                                                bodyText = bodyText,
                                                sourceLabel = null
                                            )
                                        )
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("wrong_log_send_to_ai_${log.vignetteId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Send to AI")
                                }
                            }

                            AnimatedVisibility(visible = isEditing) {
                                ErrorTypeTaggerCard(
                                    vignetteId = log.vignetteId,
                                    existingLog = log,
                                    onSaveTagAndNote = onTagWrongAnswer,
                                    onSkip = { editingTagId = null }
                                )
                            }

                            if (reviewScheduler.mode == ReviewSchedulerMode.FSRS_V6) {
                                val srsState = srsStatesByVignetteId[log.vignetteId]
                                val previewIntervals = remember(srsState, reviewScheduler) {
                                    reviewScheduler.previewIntervalsDays(
                                        currentState = srsState?.toSrsMemoryState(),
                                        nowMillis = System.currentTimeMillis()
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("wrong_fsrs_section_${log.vignetteId}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = if (srsState == null) {
                                                stringResource(id = R.string.srs_fsrs_v6_not_reviewed)
                                            } else {
                                                stringResource(
                                                    id = R.string.srs_fsrs_v6_next_due,
                                                    srsDueDateFormatter.format(Date(srsState.nextDueAtMillis)),
                                                    srsState.intervalDays
                                                )
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.testTag("wrong_fsrs_due_${log.vignetteId}")
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            ReviewGrade.entries.forEach { grade ->
                                                val interval = previewIntervals[grade] ?: 1
                                                OutlinedButton(
                                                    onClick = { onReviewWrongAnswerWithScheduler(log.vignetteId, grade) },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("wrong_fsrs_grade_${log.vignetteId}_${grade.name.lowercase()}")
                                                ) {
                                                    Text("${grade.label} (${interval}d)")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    reviewingVignette?.let { v ->
        val optCount = TestSessionEngine.availableOptions(v).size
        AlertDialog(
            onDismissRequest = { reviewingVignette = null },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = v.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { reviewingVignette = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Close explanation")
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(v.clinicalVignette, style = MaterialTheme.typography.bodyMedium)
                    OnCourseExplanationPanel(vignette = v, optionCount = optCount)
                }
            },
            confirmButton = {
                Button(onClick = { reviewingVignette = null }) {
                    Text("Done")
                }
            }
        )
    }
}
