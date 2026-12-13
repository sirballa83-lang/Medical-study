package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.model.PdfConversionQuality
import com.example.data.model.PdfConversionResultSummary
import com.example.data.model.PdfImportStorageMode
import com.example.data.model.PendingLargeLibraryImport
import com.example.data.model.PendingPdfImportOptions
import com.example.data.model.estimateConvertedPagesSizeText
import com.example.data.model.formatLibrarySize

@Composable
fun PdfImportStorageChoiceSection(
    fileSizeBytes: Long?,
    storageMode: PdfImportStorageMode,
    quality: PdfConversionQuality,
    onSelectStorageMode: (PdfImportStorageMode) -> Unit,
    onSelectQuality: (PdfConversionQuality) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = if (fileSizeBytes != null && fileSizeBytes > 0L) {
                "Original file size: ${formatLibrarySize(fileSizeBytes)}"
            } else {
                "Original file size: Unknown"
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag("library_pdf_original_size")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { onSelectStorageMode(PdfImportStorageMode.KEEP_ORIGINAL) }
                .testTag("library_pdf_mode_keep_original"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = storageMode == PdfImportStorageMode.KEEP_ORIGINAL,
                onClick = { onSelectStorageMode(PdfImportStorageMode.KEEP_ORIGINAL) }
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(id = R.string.library_pdf_import_keep_original),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { onSelectStorageMode(PdfImportStorageMode.STORE_COMPRESSED_PAGES) }
                .testTag("library_pdf_mode_store_compressed"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = storageMode == PdfImportStorageMode.STORE_COMPRESSED_PAGES,
                onClick = { onSelectStorageMode(PdfImportStorageMode.STORE_COMPRESSED_PAGES) }
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(id = R.string.library_pdf_import_store_compressed),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }

        if (storageMode == PdfImportStorageMode.STORE_COMPRESSED_PAGES) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Quality",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { onSelectQuality(PdfConversionQuality.STANDARD) }
                            .testTag("library_pdf_quality_standard"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = quality == PdfConversionQuality.STANDARD,
                            onClick = { onSelectQuality(PdfConversionQuality.STANDARD) }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(id = R.string.library_pdf_quality_standard),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { onSelectQuality(PdfConversionQuality.HIGH) }
                            .testTag("library_pdf_quality_high"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = quality == PdfConversionQuality.HIGH,
                            onClick = { onSelectQuality(PdfConversionQuality.HIGH) }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(id = R.string.library_pdf_quality_high),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        text = "Estimated size after conversion: ${estimateConvertedPagesSizeText(fileSizeBytes, quality)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .testTag("library_pdf_estimated_converted_size")
                    )
                }
            }
        }
    }
}

@Composable
fun PdfImportOptionsDialog(
    pending: PendingPdfImportOptions,
    onSelectStorageMode: (PdfImportStorageMode) -> Unit,
    onSelectQuality: (PdfConversionQuality) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import PDF") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = pending.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                PdfImportStorageChoiceSection(
                    fileSizeBytes = pending.fileSizeBytes,
                    storageMode = pending.storageMode,
                    quality = pending.quality,
                    onSelectStorageMode = onSelectStorageMode,
                    onSelectQuality = onSelectQuality
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_pdf_import_confirm")
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_pdf_import_cancel")
            ) {
                Text(stringResource(id = R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag("library_pdf_import_options_dialog")
    )
}

@Composable
fun LargePdfImportConfirmDialog(
    pending: PendingLargeLibraryImport,
    onSelectStorageMode: (PdfImportStorageMode) -> Unit,
    onSelectQuality: (PdfConversionQuality) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val isPdf = pending.fileName.lowercase().endsWith(".pdf")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import large PDF?") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = pending.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Size: ${formatLibrarySize(pending.fileSizeBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("library_large_import_size")
                )
                Text(
                    text = "Estimated import time: ${pending.estimatedImportTime}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("library_large_import_eta")
                )
                Text(
                    text = "The file will be copied and indexed in the background so you can keep using the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isPdf) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    PdfImportStorageChoiceSection(
                        fileSizeBytes = pending.fileSizeBytes,
                        storageMode = pending.storageMode,
                        quality = pending.quality,
                        onSelectStorageMode = onSelectStorageMode,
                        onSelectQuality = onSelectQuality
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_large_import_confirm")
            ) {
                Text("Continue")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_large_import_cancel")
            ) {
                Text(stringResource(id = R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag("library_large_import_dialog")
    )
}

@Composable
fun PdfConversionSummaryBlock(
    summary: PdfConversionResultSummary,
    onRequestDeleteOriginalPdf: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = if (summary.originalPdfExists) {
                "Stored pages: ${formatLibrarySize(summary.storedPagesBytes)} · Original PDF: ${formatLibrarySize(summary.originalPdfBytes)}"
            } else {
                "Stored pages: ${formatLibrarySize(summary.storedPagesBytes)} · Original PDF removed"
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag("library_conversion_sizes_label")
        )

        if (summary.storedPagesLargerThanOriginal) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_conversion_larger_warning")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(id = R.string.library_pdf_converted_larger_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        if (summary.originalPdfExists) {
            OutlinedButton(
                onClick = { onRequestDeleteOriginalPdf(summary.documentId) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_banner_delete_original_pdf_button")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(id = R.string.library_pdf_delete_original_button))
            }
        }
    }
}

@Composable
fun DeleteOriginalPdfConfirmDialog(
    document: DocumentEntity,
    onConfirmDeleteOriginal: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete original PDF?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(id = R.string.library_pdf_delete_original_confirm_message),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDeleteOriginal,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_confirm_delete_original_pdf_button")
            ) {
                Text("Delete original PDF")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("library_cancel_delete_original_pdf_button")
            ) {
                Text(stringResource(id = R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag("library_delete_original_pdf_dialog")
    )
}
