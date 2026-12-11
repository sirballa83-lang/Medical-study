package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.KnowledgeImportDraft
import com.example.data.local.ParsedKnowledgeAnkiCard
import com.example.data.local.ParsedKnowledgeNote
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SeedNotebookData

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnowledgeImportReviewDialog(
    draft: KnowledgeImportDraft,
    onUpdateNoteNotebook: (noteId: String, targetNotebookId: String) -> Unit,
    onUpdateAnkiNotebook: (cardId: String, targetNotebookId: String) -> Unit,
    onConfirmSave: () -> Unit,
    onCancel: () -> Unit
) {
    val countsPerNotebook = remember(draft.notes, draft.ankiCards) {
        draft.countsPerNotebook()
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Review Knowledge Import",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${draft.fileName} · Nothing saved until you tap Save",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("knowledge_import_close_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel import")
                        }
                    }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("knowledge_import_cancel_button")
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = onConfirmSave,
                            enabled = draft.notes.isNotEmpty() || draft.ankiCards.isNotEmpty(),
                            modifier = Modifier
                                .weight(1.6f)
                                .minimumInteractiveComponentSize()
                                .testTag("knowledge_import_save_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Save (${draft.notes.size} notes, ${draft.ankiCards.size} cards)")
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 840.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Summary + Per-notebook counts
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("knowledge_import_counts_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Count per Notebook (${draft.notes.size} notes, ${draft.ankiCards.size} Cloze cards)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                countsPerNotebook.forEach { entry ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = entry.notebookTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(50.dp)
                                        ) {
                                            Text(
                                                text = "${entry.noteCount} notes · ${entry.ankiCardCount} cards",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                if (draft.skippedMalformedAnkiRows > 0) {
                                    Text(
                                        text = "Skipped ${draft.skippedMalformedAnkiRows} TSV row(s) with fewer than 2 tab-separated fields.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Unsorted notice if any item lacked target_notebook and keyword match
                    if (draft.unsortedBlockLabels.isNotEmpty()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("knowledge_import_unsorted_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Could not sort automatically (${draft.unsortedBlockLabels.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Text(
                                            text = draft.unsortedBlockLabels.joinToString("\n") { "• $it" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Text(
                                            text = "Use the notebook dropdown on each item below to pick the target notebook before saving.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (draft.notes.isNotEmpty()) {
                        item {
                            Text(
                                text = "Parsed Notes (${draft.notes.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(draft.notes, key = { it.id }) { note ->
                            ParsedNoteReviewCard(
                                note = note,
                                onSelectNotebook = { targetId ->
                                    onUpdateNoteNotebook(note.id, targetId)
                                }
                            )
                        }
                    }

                    if (draft.ankiCards.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Style,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Parsed Cloze Anki Cards (${draft.ankiCards.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        items(draft.ankiCards, key = { it.id }) { card ->
                            ParsedAnkiReviewCard(
                                card = card,
                                onSelectNotebook = { targetId ->
                                    onUpdateAnkiNotebook(card.id, targetId)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParsedNoteReviewCard(
    note: ParsedKnowledgeNote,
    onSelectNotebook: (String) -> Unit
) {
    var expandedBody by remember(note.id) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("review_note_card_${note.id}")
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
                Text(
                    text = note.title.ifBlank { "Bullet #${note.bulletIndex}" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                SortStatusChip(wasAutoSorted = note.wasAutoSorted)
            }

            if (note.subjectRaw.isNotBlank()) {
                Text(
                    text = "Subject: ${note.subjectRaw} · ID: ${note.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            NotebookPickerDropdown(
                selectedNotebookId = note.selectedNotebookId,
                onSelectNotebook = onSelectNotebook,
                label = "Target Notebook",
                dropdownTestTag = "import_note_dropdown_${note.id}"
            )

            Text(
                text = note.cleanedMarkdown,
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (expandedBody) Int.MAX_VALUE else 5,
                overflow = TextOverflow.Ellipsis
            )

            if (note.cleanedMarkdown.length > 220 || note.cleanedMarkdown.lines().size > 5) {
                TextButton(
                    onClick = { expandedBody = !expandedBody },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(if (expandedBody) "Show less" else "Show full note")
                }
            }
        }
    }
}

@Composable
private fun ParsedAnkiReviewCard(
    card: ParsedKnowledgeAnkiCard,
    onSelectNotebook: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("review_anki_card_${card.id}")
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
                Text(
                    text = "Cloze Card #${card.cardIndex}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                SortStatusChip(wasAutoSorted = card.wasAutoSorted)
            }

            Text(
                text = card.frontText,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Extra: ${card.extraText}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (card.tags.isNotBlank()) {
                Text(
                    text = "Tags: ${card.tags}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            NotebookPickerDropdown(
                selectedNotebookId = card.selectedNotebookId,
                onSelectNotebook = onSelectNotebook,
                label = "Subject / Notebook",
                dropdownTestTag = "import_anki_dropdown_${card.id}"
            )
        }
    }
}

@Composable
private fun SortStatusChip(wasAutoSorted: Boolean) {
    val bg = if (wasAutoSorted) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val fg = if (wasAutoSorted) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(color = bg, shape = RoundedCornerShape(4.dp)) {
        Text(
            text = if (wasAutoSorted) "Auto-sorted" else "Needs sort",
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotebookPickerDropdown(
    selectedNotebookId: String,
    onSelectNotebook: (String) -> Unit,
    label: String,
    dropdownTestTag: String
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedSpec = SeedNotebookData.notebookSpecs.firstOrNull { it.id == selectedNotebookId }
        ?: SeedNotebookData.notebookSpecs.first()

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selectedSpec.title,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .testTag(dropdownTestTag)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            SeedNotebookData.notebookSpecs.forEach { spec ->
                DropdownMenuItem(
                    text = { Text(spec.title) },
                    onClick = {
                        onSelectNotebook(spec.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun MoveImportedNoteNotebookDialog(
    noteTitle: String,
    currentNotebookId: String,
    onSelectTargetNotebook: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var chosenId by remember(currentNotebookId) { mutableStateOf(currentNotebookId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to notebook") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = noteTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                HorizontalDivider()
                SeedNotebookData.notebookSpecs.forEach { spec ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { chosenId = spec.id }
                            .minimumInteractiveComponentSize()
                            .padding(vertical = 4.dp)
                            .testTag("move_target_notebook_${spec.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = chosenId == spec.id,
                            onClick = { chosenId = spec.id }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = spec.title,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelectTargetNotebook(chosenId) },
                modifier = Modifier.testTag("confirm_move_notebook_button")
            ) {
                Text("Move")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun DeleteImportedItemsDialog(
    state: RemoveImportedKnowledgeDialogState,
    liveImportedNotesCount: Int,
    liveImportedCardsCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val liveTotalCount = (liveImportedNotesCount + liveImportedCardsCount).coerceAtLeast(0)

    when (state) {
        RemoveImportedKnowledgeDialogState.Closed -> Unit
        is RemoveImportedKnowledgeDialogState.Confirm -> {
            val countText = if (liveTotalCount == 0) {
                "0 imported items"
            } else {
                val itemWord = if (liveTotalCount == 1) "item" else "items"
                "$liveTotalCount imported $itemWord ($liveImportedNotesCount notes, $liveImportedCardsCount cards)"
            }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(id = R.string.delete_imported_items_label)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(id = R.string.delete_imported_items_confirm_message),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .testTag("delete_imported_count_text")
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_imported_cancel_button")
                    ) {
                        Text(stringResource(id = R.string.action_cancel))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirm,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_imported_continue_button")
                    ) {
                        Text(stringResource(id = R.string.action_continue))
                    }
                },
                modifier = Modifier.testTag("delete_imported_items_dialog")
            )
        }
        RemoveImportedKnowledgeDialogState.Removing -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(id = R.string.delete_imported_items_label)) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Deleting imported notes and Anki cards...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                },
                confirmButton = {}
            )
        }
        is RemoveImportedKnowledgeDialogState.Result -> {
            val rec = state.record
            val rowWord = if (rec.totalRemoved == 1) "row" else "rows"
            val scopeText = when {
                !rec.cloudErrorMessage.isNullOrBlank() ->
                    "Deleted locally. Cloud sync warning: ${rec.cloudErrorMessage}"
                rec.cloudDeleted ->
                    "Deleted from this device and Firestore."
                else ->
                    "Deleted from this device."
            }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Imported items deleted") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${rec.totalRemoved} $rowWord removed (${rec.notesRemoved} notes, ${rec.cardsRemoved} Anki cards).",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.testTag("delete_imported_result_text")
                        )
                        Text(
                            text = scopeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_imported_done_button")
                    ) {
                        Text(stringResource(id = R.string.action_done))
                    }
                },
                modifier = Modifier.testTag("delete_imported_result_dialog")
            )
        }
    }
}
