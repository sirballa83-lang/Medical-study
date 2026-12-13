package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.model.MAX_LIBRARY_NOTE_CHARS
import com.example.data.model.ReaderFontSize
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.formatLibrarySourceLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderCopyTextBottomSheet(
    pageNumber: Int,
    totalPages: Int,
    hasStoredText: Boolean,
    pageText: String,
    fontSize: ReaderFontSize,
    onSelectFontSize: (ReaderFontSize) -> Unit,
    onSaveAsNote: (selectedOrPageText: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val realClipboard = LocalClipboardManager.current
    val parentTextToolbar = LocalTextToolbar.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectionCopyAction by remember(pageNumber) { mutableStateOf<(() -> Unit)?>(null) }
    var captureNextCopyForNote by remember(pageNumber) { mutableStateOf(false) }

    val interceptingClipboard = remember(realClipboard, pageNumber) {
        object : ClipboardManager {
            override fun setText(annotatedString: AnnotatedString) {
                if (captureNextCopyForNote) {
                    captureNextCopyForNote = false
                    val trimmed = annotatedString.text.trim().take(MAX_LIBRARY_NOTE_CHARS)
                    if (trimmed.isNotEmpty()) {
                        onSaveAsNote(trimmed)
                    } else {
                        Toast.makeText(context, "Selected text is empty.", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    realClipboard.setText(annotatedString)
                }
            }

            override fun getText(): AnnotatedString? = realClipboard.getText()
            override fun hasText(): Boolean = realClipboard.hasText()
        }
    }

    val trackingTextToolbar = remember(parentTextToolbar, pageNumber) {
        object : TextToolbar {
            override val status: TextToolbarStatus
                get() = parentTextToolbar.status

            override fun showMenu(
                rect: Rect,
                onCopyRequested: (() -> Unit)?,
                onPasteRequested: (() -> Unit)?,
                onCutRequested: (() -> Unit)?,
                onSelectAllRequested: (() -> Unit)?
            ) {
                selectionCopyAction = onCopyRequested
                parentTextToolbar.showMenu(
                    rect = rect,
                    onCopyRequested = onCopyRequested,
                    onPasteRequested = onPasteRequested,
                    onCutRequested = onCutRequested,
                    onSelectAllRequested = onSelectAllRequested
                )
            }

            override fun hide() {
                selectionCopyAction = null
                parentTextToolbar.hide()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("reader_copy_text_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.reader_copy_text_cd),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Page $pageNumber of $totalPages",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("reader_copy_sheet_page_label")
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_copy_sheet_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(id = R.string.action_cancel)
                    )
                }
            }

            if (!hasStoredText) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(id = R.string.reader_search_no_text_layer),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .padding(14.dp)
                            .testTag("reader_copy_no_text_layer")
                    )
                }
            } else {
                // Font-size selector inside the Copy text panel
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Font:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ReaderFontSize.entries.forEach { sizeOption ->
                        FilterChip(
                            selected = fontSize == sizeOption,
                            onClick = { onSelectFontSize(sizeOption) },
                            label = { Text(sizeOption.label) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_font_${sizeOption.name.lowercase()}")
                        )
                    }
                }

                HorizontalDivider()

                if (pageText.isBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(id = R.string.reader_no_text_this_page),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(14.dp)
                                .testTag("reader_copy_blank_page_message")
                        )
                    }
                } else {
                    Text(
                        text = "Long-press text to select a passage, or use the buttons below.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 340.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp)
                        ) {
                            CompositionLocalProvider(
                                LocalTextToolbar provides trackingTextToolbar,
                                LocalClipboardManager provides interceptingClipboard
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = pageText,
                                        fontSize = fontSize.sp.sp,
                                        lineHeight = (fontSize.sp * 1.48f).sp,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("reader_copy_page_text")
                                    )
                                }
                            }
                        }
                    }
                }

                val hasPageText = pageText.isNotBlank()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            realClipboard.setText(AnnotatedString(pageText))
                            Toast.makeText(
                                context,
                                "Copied page $pageNumber text",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        enabled = hasPageText,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("reader_copy_page_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(id = R.string.reader_copy_page))
                    }

                    Button(
                        onClick = {
                            val copyFn = selectionCopyAction
                            if (copyFn != null) {
                                captureNextCopyForNote = true
                                copyFn.invoke()
                            } else {
                                val fallback = pageText.trim().take(MAX_LIBRARY_NOTE_CHARS)
                                if (fallback.isNotEmpty()) {
                                    onSaveAsNote(fallback)
                                }
                            }
                        },
                        enabled = hasPageText,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("reader_save_as_note_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(id = R.string.reader_save_as_note))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderNotesBottomSheet(
    documentTitle: String,
    documentNotes: List<NotebookNoteEntity>,
    documentsById: Map<String, DocumentEntity>,
    onEditNote: (NotebookNoteEntity) -> Unit,
    onDeleteNote: (String) -> Unit,
    onMakeAnkiCard: (NotebookNoteEntity) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("reader_notes_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Notes (${documentNotes.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("reader_notes_sheet_title")
                    )
                    Text(
                        text = documentTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_notes_sheet_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(id = R.string.action_cancel)
                    )
                }
            }

            if (documentNotes.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reader_notes_empty")
                ) {
                    Text(
                        text = "No notes saved from this document yet. Tap Copy text on any page to save a note.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .testTag("reader_notes_list"),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = documentNotes, key = { it.id }) { note ->
                        LibraryNoteCard(
                            note = note,
                            documentsById = documentsById,
                            onEdit = onEditNote,
                            onDelete = { target -> onDeleteNote(target.id) },
                            onMakeAnkiCard = onMakeAnkiCard,
                            onSendToAi = { target ->
                                val sourceLabel = formatLibrarySourceLabel(
                                    activeDocumentTitle = documentsById[target.sourceDocumentId]?.title
                                        ?: documentTitle,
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
                    }
                }
            }
        }
    }
}
