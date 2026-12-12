package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.LibrarySubjects
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.formatLibrarySourceLabel
import com.example.ui.components.EditLibraryNoteDialog
import com.example.ui.components.LibraryNoteCard
import com.example.ui.components.MakeAnkiCardFromNoteDialog

@Composable
fun LibraryNotesScreen(
    notes: List<NotebookNoteEntity>,
    documentsById: Map<String, DocumentEntity>,
    onBack: () -> Unit,
    onOpenDocumentPage: (documentId: String, page: Int) -> Unit,
    onUpdateNote: (noteId: String, excerpt: String, comment: String) -> Unit,
    onDeleteNote: (noteId: String) -> Unit,
    onCreateAnkiCard: (note: NotebookNoteEntity, docTitleSnapshot: String, front: String, back: String, track: AnkiCardTrack) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    targetNoteId: String? = null,
    onTargetNoteHandled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val libraryNotes = remember(notes) {
        notes.filter { it.sourceDocumentId.isNotBlank() }
    }
    var selectedSubjectId by remember { mutableStateOf<String?>(null) }
    var noteToEdit by remember { mutableStateOf<NotebookNoteEntity?>(null) }
    var noteForAnki by remember { mutableStateOf<NotebookNoteEntity?>(null) }

    val filteredNotes = remember(libraryNotes, selectedSubjectId) {
        val target = selectedSubjectId
        if (target == null) libraryNotes else libraryNotes.filter { it.subjectTrackId == target }
    }

    LaunchedEffect(targetNoteId, libraryNotes) {
        val targetId = targetNoteId ?: return@LaunchedEffect
        val idxInAll = libraryNotes.indexOfFirst { it.id == targetId }
        if (idxInAll >= 0) {
            if (selectedSubjectId != null && filteredNotes.none { it.id == targetId }) {
                selectedSubjectId = null
            }
            val listForScroll = if (selectedSubjectId == null) libraryNotes else filteredNotes
            val scrollIdx = listForScroll.indexOfFirst { it.id == targetId }
            if (scrollIdx >= 0) {
                listState.scrollToItem(3 + scrollIdx)
            }
            onTargetNoteHandled()
        } else if (libraryNotes.isNotEmpty()) {
            onTargetNoteHandled()
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_notes_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Library Notes (${filteredNotes.size})",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "Separate from specialty notebooks · Saved on this device only",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Notes and Anki cards created from your library files stay on this device and are never uploaded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // Subject Filter Row (All + 10 Tracks + Other)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedSubjectId == null,
                        onClick = { selectedSubjectId = null },
                        label = { Text("All (${libraryNotes.size})") },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_notes_filter_all")
                    )
                    LibrarySubjects.allOptions.forEach { option ->
                        val count = libraryNotes.count { it.subjectTrackId == option.id }
                        FilterChip(
                            selected = selectedSubjectId == option.id,
                            onClick = { selectedSubjectId = option.id },
                            label = {
                                Text(if (count > 0) "${option.label} ($count)" else option.label)
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("library_notes_filter_${option.id}")
                        )
                    }
                }
            }

            if (filteredNotes.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_notes_empty_state")
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (libraryNotes.isEmpty()) {
                                    "No library notes yet"
                                } else {
                                    "No library notes in this subject"
                                },
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Open any document in My Library, select text on a page, and choose \"Save as note\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(items = filteredNotes, key = { it.id }) { note ->
                    val canJumpToDoc = documentsById.containsKey(note.sourceDocumentId) && note.sourcePage > 0
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LibraryNoteCard(
                            note = note,
                            documentsById = documentsById,
                            onEdit = { noteToEdit = it },
                            onDelete = { onDeleteNote(it.id) },
                            onMakeAnkiCard = { noteForAnki = it },
                            onSendToAi = { target ->
                                val sourceLabel = formatLibrarySourceLabel(
                                    activeDocumentTitle = documentsById[target.sourceDocumentId]?.title,
                                    fallbackDocumentTitle = target.speakerFaculty,
                                    page = target.sourcePage
                                )
                                val bodyText = buildString {
                                    append(target.cleanedMarkdown.trim())
                                    if (target.userComment.isNotBlank()) {
                                        append("\n\nComment: ${target.userComment.trim()}")
                                    }
                                }
                                onSendToAi(
                                    SendToAiSourceRequest(
                                        contentTitle = target.title.ifBlank { "Library Note" },
                                        bodyText = bodyText,
                                        sourceLabel = sourceLabel
                                    )
                                )
                            }
                        )
                        if (canJumpToDoc) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = { onOpenDocumentPage(note.sourceDocumentId, note.sourcePage) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MenuBook,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Open p. ${note.sourcePage}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    noteToEdit?.let { target ->
        EditLibraryNoteDialog(
            note = target,
            documentsById = documentsById,
            onDismiss = { noteToEdit = null },
            onConfirmUpdate = { excerpt, comment ->
                onUpdateNote(target.id, excerpt, comment)
                noteToEdit = null
            }
        )
    }

    noteForAnki?.let { target ->
        MakeAnkiCardFromNoteDialog(
            note = target,
            documentsById = documentsById,
            onDismiss = { noteForAnki = null },
            onCreateCard = { snapshotTitle, front, back, track ->
                onCreateAnkiCard(target, snapshotTitle, front, back, track)
                noteForAnki = null
                Toast.makeText(context, "Anki card saved locally", Toast.LENGTH_SHORT).show()
            }
        )
    }
}
