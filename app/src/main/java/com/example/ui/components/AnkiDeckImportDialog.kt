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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AnkiDeckImportDraft
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.SkippedMediaDetail
import com.example.data.local.formatAnkiMediaSize

@Composable
fun AnkiDeckImportOptionsDialog(
    state: AnkiDeckImportUiState.ReadyToConfigure,
    onStartImport: (skipMedia: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var skipMedia by remember(state.inspection.uri, state.skipMedia) {
        mutableStateOf(state.skipMedia)
    }
    val sizeText = state.inspection.sizeBytes?.let { formatAnkiMediaSize(it) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(id = R.string.anki_import_options_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = state.inspection.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("anki_import_options_filename")
                        )
                        if (sizeText != null) {
                            Text(
                                text = "File size: $sizeText",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("anki_import_options_filesize")
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.anki_import_skip_media_label),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(id = R.string.anki_import_skip_media_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = skipMedia,
                        onCheckedChange = { skipMedia = it },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("anki_import_skip_media_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onStartImport(skipMedia) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("anki_import_options_start")
            ) {
                Text(stringResource(id = R.string.anki_import_start_button))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("anki_import_options_cancel")
            ) {
                Text(stringResource(id = R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag("anki_import_options_dialog")
    )
}

@Composable
fun AnkiDeckImportErrorDialog(
    state: AnkiDeckImportUiState.Error,
    onDismiss: () -> Unit
) {
    val stage = state.stage
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = { Text(stringResource(id = R.string.anki_import_failed_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (stage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            text = "Stage: ${stage.stageName} (${stage.name})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("anki_import_error_stage")
                        )
                    }
                }
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val exact = state.exactError?.takeIf { it.isNotBlank() }
                if (exact != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectionContainer {
                            Text(
                                text = exact,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .testTag("anki_import_error_exact")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("anki_import_error_dismiss")
            ) {
                Text(stringResource(id = R.string.action_done))
            }
        },
        modifier = Modifier.testTag("anki_import_error_dialog")
    )
}

@Composable
fun AnkiDeckImportPreviewDialog(
    draft: AnkiDeckImportDraft,
    onSave: () -> Unit,
    onCancel: () -> Unit
) {
    val previewCards = draft.previewCards
    val deckTypeLabel = when {
        draft.hasClozeCards && draft.hasBasicCards -> "CLOZE & BASIC"
        draft.hasClozeCards -> "CLOZE"
        draft.hasBasicCards -> "BASIC"
        else -> "CARDS"
    }
    val deckSourceBadge = "${draft.sourceFormat.label} · $deckTypeLabel"

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(id = R.string.anki_import_deck_preview_title)) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .testTag("anki_deck_preview_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = draft.deckName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("anki_deck_preview_name")
                                )
                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = deckSourceBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                            .testTag("anki_deck_preview_source_badge")
                                    )
                                }
                            }
                            Text(
                                text = "${draft.totalCardCount} cards · ${draft.skippedCount} skipped",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.testTag("anki_deck_preview_counts")
                            )
                        }
                    }
                }

                if (draft.hasMediaWarning) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("anki_deck_preview_media_notice")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (draft.skippedMediaCount > 0) {
                                        Text(
                                            text = "Skipped media: ${draft.skippedMediaCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.testTag("anki_deck_preview_skipped_media_count")
                                        )
                                    }
                                    draft.mediaNotices.forEach { notice ->
                                        Text(
                                            text = notice,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "First ${previewCards.size} of ${draft.totalCardCount} cards",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                itemsIndexed(previewCards, key = { _, card -> card.id }) { index, card ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("anki_deck_preview_card_${index + 1}")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = card.track.shortBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            AnkiHtmlCardWebView(
                                html = card.front,
                                mediaDir = draft.stagedMediaDir,
                                baseFontSizeSp = 13f,
                                testTag = "anki_deck_preview_front_${index + 1}"
                            )
                            if (card.back.isNotBlank()) {
                                Text(
                                    text = "Back:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                AnkiHtmlCardWebView(
                                    html = card.back,
                                    mediaDir = draft.stagedMediaDir,
                                    baseFontSizeSp = 13f,
                                    testTag = "anki_deck_preview_back_${index + 1}"
                                )
                            }
                        }
                    }
                }

                if (draft.skippedMediaDetails.isNotEmpty()) {
                    item {
                        Text(
                            text = "Skipped media details (${draft.skippedMediaDetails.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("anki_deck_preview_skipped_media_header")
                        )
                    }
                    itemsIndexed(
                        items = draft.skippedMediaDetails,
                        key = { index, detail -> "${index}_${detail.fileName}" }
                    ) { index, detail ->
                        SkippedMediaDetailRow(
                            detail = detail,
                            testTag = "anki_deck_preview_skipped_media_item_$index"
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("anki_deck_preview_save")
            ) {
                Text(stringResource(id = R.string.anki_import_deck_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("anki_deck_preview_cancel")
            ) {
                Text(stringResource(id = R.string.action_cancel))
            }
        },
        modifier = Modifier.testTag("anki_deck_preview_dialog")
    )
}

@Composable
fun SkippedMediaDetailRow(
    detail: SkippedMediaDetail,
    testTag: String? = null
) {
    val typePrefix = if (detail.isImage) "Image" else "Media"
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = MaterialTheme.shapes.extraSmall,
        modifier = Modifier
            .fillMaxWidth()
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        Text(
            text = "$typePrefix: ${detail.fileName} (${detail.formattedSize}) — ${detail.reason}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
