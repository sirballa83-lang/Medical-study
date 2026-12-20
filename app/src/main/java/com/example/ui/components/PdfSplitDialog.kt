package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.local.PdfPageSplitter
import com.example.data.local.PdfSplitStage
import com.example.data.local.PdfSplitUiState
import com.example.data.model.formatLibrarySize
import com.example.library.MAX_PDF_SPLIT_PAGES
import com.example.library.PdfPageRangeParser
import com.example.library.PdfPageRangeResult

@Composable
fun PdfSplitDialog(
    pdfDocuments: List<DocumentEntity>,
    splitState: PdfSplitUiState,
    libraryDiskRevision: Int = 0,
    onConfirmSplit: (sourceDocument: DocumentEntity, rangeInput: String, outputTitle: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val availableBytesByDocId = remember(pdfDocuments, libraryDiskRevision) {
        pdfDocuments.associate { doc ->
            doc.id to PdfPageSplitter.resolveSourcePdfBytes(context, doc)
        }
    }

    val defaultDoc = remember(pdfDocuments, availableBytesByDocId) {
        pdfDocuments.firstOrNull { availableBytesByDocId[it.id] != null } ?: pdfDocuments.firstOrNull()
    }

    var selectedDocId by remember(pdfDocuments) { mutableStateOf(defaultDoc?.id) }
    val selectedDoc = pdfDocuments.firstOrNull { it.id == selectedDocId } ?: defaultDoc

    var rangeInput by remember { mutableStateOf("") }
    var titleDraft by remember(selectedDoc?.id) {
        mutableStateOf(
            if (selectedDoc != null) "${selectedDoc.title} (Split)" else ""
        )
    }
    var attemptedEmptySubmit by remember { mutableStateOf(false) }
    var docPickerExpanded by remember { mutableStateOf(false) }

    val isSplitting = splitState is PdfSplitUiState.Splitting

    val parseResult: PdfPageRangeResult? = remember(rangeInput, selectedDoc?.id, selectedDoc?.pageCount, attemptedEmptySubmit) {
        val doc = selectedDoc ?: return@remember null
        if (rangeInput.isBlank() && !attemptedEmptySubmit) {
            null
        } else {
            PdfPageRangeParser.parse(
                input = rangeInput,
                totalPages = doc.pageCount,
                maxPages = MAX_PDF_SPLIT_PAGES
            )
        }
    }

    val selectedPdfBytes = selectedDoc?.let { availableBytesByDocId[it.id] }

    AlertDialog(
        onDismissRequest = {
            if (!isSplitting) onDismiss()
        },
        title = {
            Text(text = stringResource(id = R.string.library_split_pdf_dialog_title))
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (selectedDoc == null) {
                    Text(
                        text = stringResource(id = R.string.library_split_pdf_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (splitState is PdfSplitUiState.Success) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pdf_split_success_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = splitState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = stringResource(id = R.string.library_split_pdf_original_unchanged),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                } else {
                    if (pdfDocuments.size > 1) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { if (!isSplitting) docPickerExpanded = true },
                                enabled = !isSplitting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("pdf_split_doc_selector")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${selectedDoc.title} (${selectedDoc.pageCount} pp.)",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Choose PDF document"
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = docPickerExpanded,
                                onDismissRequest = { docPickerExpanded = false }
                            ) {
                                pdfDocuments.forEach { doc ->
                                    val bytes = availableBytesByDocId[doc.id]
                                    val sizeNote = if (bytes != null) {
                                        "${doc.pageCount} pp. · ${formatLibrarySize(bytes)}"
                                    } else {
                                        "${doc.pageCount} pp. · PDF removed"
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = doc.title,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = sizeNote,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            docPickerExpanded = false
                                            selectedDocId = doc.id
                                            titleDraft = "${doc.title} (Split)"
                                            attemptedEmptySubmit = false
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "${selectedDoc.title} · ${selectedDoc.pageCount} ${if (selectedDoc.pageCount == 1) "page" else "pages"}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (selectedPdfBytes == null) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pdf_split_missing_file_warning")
                        ) {
                            Text(
                                text = stringResource(id = R.string.library_split_pdf_missing_file),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it },
                        enabled = !isSplitting && selectedPdfBytes != null,
                        singleLine = true,
                        label = { Text(stringResource(id = R.string.library_split_pdf_title_label)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus()
                            .testTag("pdf_split_title_input")
                    )

                    OutlinedTextField(
                        value = rangeInput,
                        onValueChange = {
                            rangeInput = it
                            if (attemptedEmptySubmit && it.isNotBlank()) {
                                attemptedEmptySubmit = false
                            }
                        },
                        enabled = !isSplitting && selectedPdfBytes != null,
                        singleLine = true,
                        isError = parseResult is PdfPageRangeResult.Invalid,
                        label = { Text(stringResource(id = R.string.library_split_pdf_range_label)) },
                        placeholder = { Text(stringResource(id = R.string.library_split_pdf_range_placeholder)) },
                        supportingText = {
                            Text("Up to $MAX_PDF_SPLIT_PAGES pages · Example: 12-28, 45, 60-72")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus()
                            .testTag("pdf_split_range_input")
                    )

                    when (parseResult) {
                        is PdfPageRangeResult.Valid -> {
                            val estimatedBytes = PdfPageRangeParser.estimateOutputSizeBytes(
                                sourceFileSizeBytes = selectedPdfBytes ?: 0L,
                                totalPages = selectedDoc.pageCount,
                                selectedPageCount = parseResult.pageCount
                            )
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pdf_split_preview_summary")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${parseResult.pageCount} ${if (parseResult.pageCount == 1) "page" else "pages"} selected · Est. size: ${formatLibrarySize(estimatedBytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = stringResource(id = R.string.library_split_pdf_preserves_vectors),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                        is PdfPageRangeResult.Invalid -> {
                            Text(
                                text = parseResult.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("pdf_split_error_text")
                            )
                        }
                        null -> Unit
                    }

                    if (splitState is PdfSplitUiState.Error) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pdf_split_runtime_error")
                        ) {
                            Text(
                                text = splitState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (splitState is PdfSplitUiState.Splitting) {
                        val safeTotal = splitState.totalPages.coerceAtLeast(1)
                        val progress = (splitState.currentPage.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
                        val stageLabel = when (splitState.stage) {
                            PdfSplitStage.COPYING_PAGES ->
                                "Copying page ${splitState.currentPage} of $safeTotal…"
                            PdfSplitStage.INDEXING_PAGES ->
                                "Indexing text page ${splitState.currentPage} of $safeTotal…"
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pdf_split_progress"),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stageLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                selectedDoc == null -> {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(stringResource(id = R.string.action_done))
                    }
                }
                splitState is PdfSplitUiState.Success -> {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("pdf_split_done_button")
                    ) {
                        Text(stringResource(id = R.string.action_done))
                    }
                }
                else -> {
                    val canTriggerConfirm = !isSplitting &&
                        selectedPdfBytes != null &&
                        (parseResult == null || parseResult is PdfPageRangeResult.Valid)
                    Button(
                        onClick = {
                            if (rangeInput.isBlank()) {
                                attemptedEmptySubmit = true
                            } else if (parseResult is PdfPageRangeResult.Valid) {
                                onConfirmSplit(selectedDoc, rangeInput, titleDraft)
                            }
                        },
                        enabled = canTriggerConfirm,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("pdf_split_confirm_button")
                    ) {
                        Text(stringResource(id = R.string.library_split_pdf_confirm))
                    }
                }
            }
        },
        dismissButton = {
            if (selectedDoc != null && splitState !is PdfSplitUiState.Success) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !isSplitting,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pdf_split_cancel_button")
                ) {
                    Text(stringResource(id = R.string.action_cancel))
                }
            }
        }
    )
}
