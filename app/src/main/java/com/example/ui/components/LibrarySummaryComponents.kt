package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentSummaryEntity
import com.example.data.local.LibrarySummaryUiState
import com.example.data.model.DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC
import com.example.data.model.MAX_PAGES_PER_SUMMARY_REQUEST
import com.example.data.model.SUMMARY_PROVENANCE_NOTICE
import com.example.data.model.SummaryLength
import com.example.data.model.formatSummarySourceLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibrarySummaryFlowDialog(
    state: LibrarySummaryUiState,
    onUpdateConfig: (startPage: Int, endPage: Int, length: SummaryLength) -> Unit,
    onConfirmStart: () -> Unit,
    onContinueNext: () -> Unit,
    onDismiss: () -> Unit,
    onViewSummaries: (DocumentEntity) -> Unit
) {
    when (state) {
        is LibrarySummaryUiState.Idle -> Unit

        is LibrarySummaryUiState.Configuring -> {
            var startInput by remember(state.document.id) { mutableStateOf(state.startPage.toString()) }
            var endInput by remember(state.document.id) { mutableStateOf(state.endPage.toString()) }

            LaunchedEffect(state.startPage, state.endPage) {
                val parsedS = startInput.toIntOrNull()
                val parsedE = endInput.toIntOrNull()
                if (parsedS != null && parsedS != state.startPage) {
                    startInput = state.startPage.toString()
                }
                if (parsedE != null && parsedE != state.endPage) {
                    endInput = state.endPage.toString()
                }
            }

            val parsedStart = startInput.toIntOrNull()
            val parsedEnd = endInput.toIntOrNull()
            val rangeValid = parsedStart != null &&
                parsedEnd != null &&
                parsedStart >= 1 &&
                parsedEnd >= parsedStart &&
                parsedEnd <= state.totalDocumentPages

            val selectedPages = (state.endPage - state.startPage + 1).coerceAtLeast(1)
            val requestCount = state.chunks.size
            val quotaAvailable = state.remainingToday > 0

            AlertDialog(
                onDismissRequest = onDismiss,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Summarize Document",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${state.document.title} (${state.totalDocumentPages} ${if (state.totalDocumentPages == 1) "page" else "pages"})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )

                        // Page Range Inputs
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = startInput,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }
                                    startInput = digits
                                    val s = digits.toIntOrNull()
                                    val e = endInput.toIntOrNull() ?: state.endPage
                                    if (s != null && s in 1..state.totalDocumentPages) {
                                        onUpdateConfig(s, maxOf(s, e.coerceAtMost(state.totalDocumentPages)), state.length)
                                    }
                                },
                                label = { Text("Start page") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .bringIntoViewOnFocus()
                                    .testTag("summary_start_page_input")
                            )
                            OutlinedTextField(
                                value = endInput,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }
                                    endInput = digits
                                    val e = digits.toIntOrNull()
                                    val s = (startInput.toIntOrNull() ?: state.startPage).coerceIn(1, state.totalDocumentPages)
                                    if (e != null && e in s..state.totalDocumentPages) {
                                        onUpdateConfig(s, e, state.length)
                                    }
                                },
                                label = { Text("End page") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .bringIntoViewOnFocus()
                                    .testTag("summary_end_page_input")
                            )
                        }

                        if (!rangeValid) {
                            Text(
                                text = "Enter a valid page range between 1 and ${state.totalDocumentPages}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        // Length Selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Summary length",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SummaryLength.entries.forEach { option ->
                                    FilterChip(
                                        selected = state.length == option,
                                        onClick = {
                                            onUpdateConfig(state.startPage, state.endPage, option)
                                        },
                                        label = { Text(option.label) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("summary_length_${option.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        // Request & Daily Quota Breakdown
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Plan: $requestCount ${if (requestCount == 1) "request" else "requests"} · $selectedPages ${if (selectedPages == 1) "page" else "pages"} (max $MAX_PAGES_PER_SUMMARY_REQUEST pages/request)",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("summary_plan_breakdown")
                                )
                                if (requestCount > 1) {
                                    Text(
                                        text = state.chunks.joinToString(", ") { "pp. ${it.startPage}-${it.endPage}" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "Remaining today for this document: ${state.remainingToday} / $DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (quotaAvailable) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.testTag("summary_remaining_today_label")
                                )
                            }
                        }

                        // Explicit Gemini Confirmation Box or Daily Limit Message
                        if (!quotaAvailable) {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = "Daily limit reached ($DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC/$DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC requests used today for this document). Nothing will be sent. Try again tomorrow.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.testTag("summary_daily_limit_message")
                                    )
                                }
                            }
                        } else {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "This sends the text of pages ${state.startPage} to ${state.endPage} to Google Gemini. Your file is not uploaded. Continue?",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.testTag("summary_confirmation_prompt")
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = onConfirmStart,
                        enabled = quotaAvailable && rangeValid,
                        modifier = Modifier.testTag("summary_confirm_continue_button")
                    ) {
                        Text("Continue")
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("summary_cancel_button")
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }

        is LibrarySummaryUiState.RunningChunk -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Summarizing...") },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Sending chunk ${state.currentChunk.chunkIndex} of ${state.totalChunks} (pp. ${state.currentChunk.startPage}-${state.currentChunk.endPage}) to Gemini...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Your file is not uploaded. Remaining today before this request: ${state.remainingToday} / $DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Hide")
                    }
                }
            )
        }

        is LibrarySummaryUiState.AwaitingNextChunk -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Chunk ${state.completedChunk.chunkIndex} of ${state.totalChunks} saved") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Saved summary for pp. ${state.completedChunk.startPage}-${state.completedChunk.endPage} locally on this device.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Continue with the next chunk (pp. ${state.nextChunk.startPage}-${state.nextChunk.endPage}, ${state.nextChunk.pageCount} pages)?",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Remaining today for this document: ${state.remainingToday} / $DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.remainingToday > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = onContinueNext,
                        enabled = state.remainingToday > 0,
                        modifier = Modifier.testTag("summary_continue_next_chunk_button")
                    ) {
                        Text("Continue next chunk")
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("summary_stop_chunks_button")
                    ) {
                        Text("Stop here")
                    }
                }
            )
        }

        is LibrarySummaryUiState.Completed -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Summary ready")
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Saved ${state.savedChunksCount} ${if (state.savedChunksCount == 1) "summary" else "summaries"} locally for \"${state.document.title}\".",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = SUMMARY_PROVENANCE_NOTICE,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Remaining today for this document: ${state.remainingToday} / $DAILY_SUMMARY_REQUEST_LIMIT_PER_DOC",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val doc = state.document
                            onDismiss()
                            onViewSummaries(doc)
                        },
                        modifier = Modifier.testTag("summary_view_saved_button")
                    ) {
                        Text("View summaries")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Done")
                    }
                }
            )
        }

        is LibrarySummaryUiState.Error -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text("Summary could not finish")
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("summary_error_message")
                        )
                        if (state.savedChunksCount > 0) {
                            Text(
                                text = "${state.savedChunksCount} earlier summary ${if (state.savedChunksCount == 1) "chunk was" else "chunks were"} already saved and kept unchanged.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = onDismiss) {
                        Text("Close")
                    }
                }
            )
        }
    }
}

@Composable
fun DocumentSummariesDialog(
    document: DocumentEntity,
    summaries: List<DocumentSummaryEntity>,
    onDeleteSummary: (String) -> Unit,
    onSummarizeMore: () -> Unit,
    onDismiss: () -> Unit
) {
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Document Summaries",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "${document.title} (${summaries.size})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Close summaries")
                }
            }
        },
        text = {
            if (summaries.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No summaries saved for this document yet.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Tap New Summary to pick a page range (up to 20 pages per request).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = summaries, key = { it.id }) { summary ->
                        DocumentSummaryCard(
                            documentTitle = document.title,
                            summary = summary,
                            formattedDate = dateFormatter.format(Date(summary.createdAt)),
                            onDelete = { onDeleteSummary(summary.id) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onSummarizeMore()
                },
                modifier = Modifier.testTag("summaries_dialog_new_summary_button")
            ) {
                Text("New Summary")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun DocumentSummaryCard(
    documentTitle: String,
    summary: DocumentSummaryEntity,
    formattedDate: String,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("summary_card_${summary.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Mandatory verification banner
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = SUMMARY_PROVENANCE_NOTICE,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = formatSummarySourceLabel(
                            documentTitle = documentTitle,
                            startPage = summary.startPage,
                            endPage = summary.endPage
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_summary_${summary.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete summary pp. ${summary.startPage}-${summary.endPage}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            HorizontalDivider()

            SelectionContainer {
                Text(
                    text = summary.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
