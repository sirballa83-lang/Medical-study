package com.example.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.DocumentBookmarkEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.model.LibrarySubjects
import com.example.data.model.MAX_LIBRARY_NOTE_CHARS
import com.example.data.model.ReaderFontSize
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.formatLibrarySourceLabel

@Composable
fun PlainTextDocumentReader(
    document: DocumentEntity,
    pages: List<DocumentPageEntity>,
    bookmarks: List<DocumentBookmarkEntity>,
    documentNotes: List<NotebookNoteEntity>,
    documentsById: Map<String, DocumentEntity>,
    onBack: () -> Unit,
    onToggleBookmark: (documentId: String, page: Int) -> Unit,
    onOpenSaveNote: (excerpt: String) -> Unit,
    onEditNote: (NotebookNoteEntity) -> Unit,
    onDeleteNote: (String) -> Unit,
    onMakeAnkiCard: (NotebookNoteEntity) -> Unit,
    onOpenAsk: (document: DocumentEntity, currentPage: Int) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var fontSize by remember { mutableStateOf(ReaderFontSize.MEDIUM) }
    var selectModeActive by remember { mutableStateOf(false) }

    val pageNumber = 1
    val bodyText = remember(pages) {
        pages.sortedBy { it.pageNumber }.joinToString("\n\n") { it.text }.trim()
    }
    val isBookmarked = bookmarks.any { it.page == pageNumber }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("reader_list"),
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
                            .testTag("reader_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = document.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = LibrarySubjects.displayNameFor(document.subjectTrackId),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenAsk(document, pageNumber) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_ask_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.QuestionAnswer,
                            contentDescription = "Ask about this document",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ask")
                    }
                    IconButton(
                        onClick = { onToggleBookmark(document.id, pageNumber) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_bookmark_button")
                    ) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark document",
                            tint = if (isBookmarked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReaderFontSize.entries.forEach { sizeOption ->
                        FilterChip(
                            selected = fontSize == sizeOption,
                            onClick = { fontSize = sizeOption },
                            label = { Text(sizeOption.label) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_font_${sizeOption.name.lowercase()}")
                        )
                    }
                    FilterChip(
                        selected = selectModeActive,
                        onClick = { selectModeActive = !selectModeActive },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Select mode") },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_select_mode_button")
                    )
                }
            }

            if (selectModeActive) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val excerpt = bodyText.take(MAX_LIBRARY_NOTE_CHARS)
                                if (excerpt.isNotEmpty()) {
                                    onOpenSaveNote(excerpt)
                                }
                            },
                            enabled = bodyText.isNotEmpty(),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_save_as_note_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.reader_save_as_note))
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(bodyText))
                                Toast.makeText(context, "Copied text", Toast.LENGTH_SHORT).show()
                            },
                            enabled = bodyText.isNotEmpty(),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(id = R.string.action_copy))
                        }
                        OutlinedButton(
                            onClick = {
                                onSendToAi(
                                    SendToAiSourceRequest(
                                        contentTitle = document.title,
                                        bodyText = bodyText,
                                        sourceLabel = formatLibrarySourceLabel(
                                            activeDocumentTitle = document.title,
                                            fallbackDocumentTitle = document.title,
                                            page = pageNumber
                                        )
                                    )
                                )
                            },
                            enabled = bodyText.isNotEmpty(),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Send to AI")
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.padding(16.dp)) {
                        SelectionContainer {
                            Text(
                                text = bodyText.ifBlank { "No text stored for this document." },
                                fontSize = fontSize.sp.sp,
                                lineHeight = (fontSize.sp * 1.48f).sp,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("reader_page_text")
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Notes (${documentNotes.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            items(items = documentNotes, key = { it.id }) { note ->
                LibraryNoteCard(
                    note = note,
                    documentsById = documentsById,
                    onEdit = onEditNote,
                    onDelete = { onDeleteNote(it.id) },
                    onMakeAnkiCard = onMakeAnkiCard,
                    onSendToAi = { target ->
                        onSendToAi(
                            SendToAiSourceRequest(
                                contentTitle = target.title.ifBlank { "Library Note" },
                                bodyText = target.cleanedMarkdown,
                                sourceLabel = formatLibrarySourceLabel(
                                    activeDocumentTitle = document.title,
                                    fallbackDocumentTitle = target.speakerFaculty,
                                    page = target.sourcePage
                                )
                            )
                        )
                    }
                )
            }
        }
    }
}
