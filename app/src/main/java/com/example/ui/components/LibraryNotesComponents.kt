package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AppSearchEngine
import com.example.data.local.DocumentEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.LibrarySubjects
import com.example.data.model.MAX_LIBRARY_NOTE_CHARS
import com.example.data.model.formatLibrarySourceLabel

@Composable
fun LibraryNoteCard(
    note: NotebookNoteEntity,
    documentsById: Map<String, DocumentEntity>,
    onEdit: (NotebookNoteEntity) -> Unit,
    onDelete: (NotebookNoteEntity) -> Unit,
    onMakeAnkiCard: (NotebookNoteEntity) -> Unit,
    onSendToAi: (NotebookNoteEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val activeTitle = documentsById[note.sourceDocumentId]?.title
    val sourceLabel = formatLibrarySourceLabel(
        activeDocumentTitle = activeTitle,
        fallbackDocumentTitle = note.speakerFaculty,
        page = note.sourcePage
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("library_note_card_${note.id}")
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
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(50.dp)
                    ) {
                        Text(
                            text = LibrarySubjects.displayNameFor(note.subjectTrackId),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(11.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Local",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onEdit(note) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_library_note_${note.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit note"
                        )
                    }
                    IconButton(
                        onClick = { onDelete(note) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_library_note_${note.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete note",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("library_note_source_${note.id}")
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = note.cleanedMarkdown,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    if (note.userComment.isNotBlank()) {
                        Text(
                            text = "Comment: ${note.userComment}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        val payload = AppSearchEngine.buildWholeNoteCopyText(
                            note = note,
                            activeDocumentTitle = activeTitle
                        )
                        clipboard.setText(AnnotatedString(payload))
                        Toast.makeText(context, "Copied note", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copy_library_note_${note.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.action_copy))
                }

                OutlinedButton(
                    onClick = { onMakeAnkiCard(note) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("make_anki_from_note_${note.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Style,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Make Anki card")
                }

                OutlinedButton(
                    onClick = { onSendToAi(note) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("note_send_to_ai_${note.id}")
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
        }
    }
}

@Composable
fun SaveLibraryNoteDialog(
    documentTitle: String,
    page: Int,
    initialSelectedText: String,
    onDismiss: () -> Unit,
    onConfirmSave: (excerpt: String, comment: String) -> Unit
) {
    var excerptDraft by remember(initialSelectedText) {
        mutableStateOf(initialSelectedText.take(MAX_LIBRARY_NOTE_CHARS))
    }
    var commentDraft by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save as note") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "From: $documentTitle, p. $page",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = excerptDraft,
                    onValueChange = { excerptDraft = it.take(MAX_LIBRARY_NOTE_CHARS) },
                    label = { Text("Selected text (up to $MAX_LIBRARY_NOTE_CHARS chars)") },
                    supportingText = { Text("${excerptDraft.length}/$MAX_LIBRARY_NOTE_CHARS") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("save_note_excerpt_input")
                )
                OutlinedTextField(
                    value = commentDraft,
                    onValueChange = { commentDraft = it.take(1000) },
                    label = { Text("Optional comment") },
                    placeholder = { Text("Add study pearl or clinical takeaway...") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("save_note_comment_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmSave(excerptDraft, commentDraft) },
                enabled = excerptDraft.trim().isNotEmpty(),
                modifier = Modifier.testTag("confirm_save_library_note")
            ) {
                Text("Save note")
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
fun EditLibraryNoteDialog(
    note: NotebookNoteEntity,
    documentsById: Map<String, DocumentEntity>,
    onDismiss: () -> Unit,
    onConfirmUpdate: (excerpt: String, comment: String) -> Unit
) {
    var excerptDraft by remember(note.id) { mutableStateOf(note.cleanedMarkdown.take(MAX_LIBRARY_NOTE_CHARS)) }
    var commentDraft by remember(note.id) { mutableStateOf(note.userComment) }
    val sourceLabel = formatLibrarySourceLabel(
        activeDocumentTitle = documentsById[note.sourceDocumentId]?.title,
        fallbackDocumentTitle = note.speakerFaculty,
        page = note.sourcePage
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit note") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(
                    value = excerptDraft,
                    onValueChange = { excerptDraft = it.take(MAX_LIBRARY_NOTE_CHARS) },
                    label = { Text("Excerpt (${excerptDraft.length}/$MAX_LIBRARY_NOTE_CHARS)") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("edit_note_excerpt_input")
                )
                OutlinedTextField(
                    value = commentDraft,
                    onValueChange = { commentDraft = it.take(1000) },
                    label = { Text("Comment") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("edit_note_comment_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmUpdate(excerptDraft, commentDraft) },
                enabled = excerptDraft.trim().isNotEmpty(),
                modifier = Modifier.testTag("confirm_edit_library_note")
            ) {
                Text("Save")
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
fun MakeAnkiCardFromNoteDialog(
    note: NotebookNoteEntity,
    documentsById: Map<String, DocumentEntity>,
    onDismiss: () -> Unit,
    onCreateCard: (docTitleSnapshot: String, front: String, back: String, track: AnkiCardTrack) -> Unit
) {
    val activeTitle = documentsById[note.sourceDocumentId]?.title
    val snapshotTitle = activeTitle?.takeIf { it.isNotBlank() }
        ?: note.speakerFaculty.ifBlank { "Document" }
    val sourceLabel = formatLibrarySourceLabel(
        activeDocumentTitle = activeTitle,
        fallbackDocumentTitle = note.speakerFaculty,
        page = note.sourcePage
    )

    var frontDraft by remember(note.id) { mutableStateOf("") }
    var backDraft by remember(note.id) { mutableStateOf("") }
    var selectedTrack by remember { mutableStateOf(AnkiCardTrack.VIGNETTE_BASIC_HTML) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Make Anki card") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = note.cleanedMarkdown.take(180),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTrack == AnkiCardTrack.VIGNETTE_BASIC_HTML,
                        onClick = { selectedTrack = AnkiCardTrack.VIGNETTE_BASIC_HTML },
                        label = { Text("Basic HTML") }
                    )
                    FilterChip(
                        selected = selectedTrack == AnkiCardTrack.CLOZE_TSV,
                        onClick = { selectedTrack = AnkiCardTrack.CLOZE_TSV },
                        label = { Text("Cloze TSV") }
                    )
                }
                OutlinedTextField(
                    value = frontDraft,
                    onValueChange = { frontDraft = it },
                    label = { Text("Front") },
                    placeholder = { Text("Question or {{c1::cloze}} prompt") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("make_anki_front_input")
                )
                OutlinedTextField(
                    value = backDraft,
                    onValueChange = { backDraft = it },
                    label = { Text("Back") },
                    placeholder = { Text("Answer / explanation") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("make_anki_back_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreateCard(snapshotTitle, frontDraft, backDraft, selectedTrack)
                },
                enabled = frontDraft.trim().isNotEmpty() && backDraft.trim().isNotEmpty(),
                modifier = Modifier.testTag("confirm_make_anki_card")
            ) {
                Text("Save card")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
