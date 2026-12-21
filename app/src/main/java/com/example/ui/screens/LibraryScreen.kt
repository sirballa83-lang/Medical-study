package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentBookmarkEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentSummaryEntity
import com.example.data.local.LibrarySummaryUiState
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.PdfPageImageStore
import com.example.data.local.PdfSplitUiState
import com.example.data.model.LibraryImportState
import com.example.data.model.LibrarySearchResult
import com.example.data.model.LibrarySubjects
import com.example.data.model.PdfConversionQuality
import com.example.data.model.PdfImportStorageMode
import com.example.data.model.PendingLargeLibraryImport
import com.example.data.model.PendingPdfImportOptions
import com.example.data.model.SUBJECT_OTHER_ID
import com.example.data.model.SummaryLength
import com.example.data.model.formatLibrarySize
import com.example.ui.components.DeleteOriginalPdfConfirmDialog
import com.example.ui.components.DocumentSummariesDialog
import com.example.ui.components.LargePdfImportConfirmDialog
import com.example.ui.components.LibrarySummaryFlowDialog
import com.example.ui.components.PdfConversionSummaryBlock
import com.example.ui.components.PdfImportOptionsDialog
import com.example.ui.components.PdfSplitDialog
import com.example.ui.components.bringIntoViewOnFocus
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SUPPORTED_DOCUMENT_PICKER_MIMES = arrayOf(
    "application/pdf",
    "text/plain",
    "text/markdown",
    "text/x-markdown",
    "application/octet-stream"
)

@Composable
fun LibraryScreen(
    documents: List<DocumentEntity>,
    notes: List<NotebookNoteEntity>,
    ankiCards: List<AnkiCardEntity>,
    bookmarks: List<DocumentBookmarkEntity>,
    summaries: List<DocumentSummaryEntity>,
    summaryUiState: LibrarySummaryUiState,
    importState: LibraryImportState,
    searchQuery: String,
    searchResults: List<LibrarySearchResult>,
    onImportUri: (android.net.Uri, String) -> Unit,
    onOpenDocument: (documentId: String, page: Int?) -> Unit,
    onOpenLibraryNotes: () -> Unit,
    onRenameDocument: (documentId: String, newTitle: String) -> Unit,
    onChangeSubject: (documentId: String, subjectTrackId: String) -> Unit,
    onDeleteDocument: (DocumentEntity, Boolean) -> Unit,
    onOpenSummarize: (DocumentEntity) -> Unit,
    onOpenAsk: (DocumentEntity) -> Unit,
    onUpdateSummarizeConfig: (startPage: Int, endPage: Int, length: SummaryLength) -> Unit,
    onConfirmStartSummary: () -> Unit,
    onContinueNextSummaryChunk: () -> Unit,
    onDismissSummaryFlow: () -> Unit,
    onDeleteSummary: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onDismissImportStatus: () -> Unit,
    onNavigateSearch: () -> Unit = {},
    pendingLargeImport: PendingLargeLibraryImport? = null,
    onConfirmLargeImport: () -> Unit = {},
    onCancelLargeImport: () -> Unit = {},
    onResumeIncompleteImport: () -> Unit = {},
    onDiscardIncompleteImport: () -> Unit = {},
    pendingPdfImport: PendingPdfImportOptions? = null,
    onSelectPdfStorageMode: (PdfImportStorageMode) -> Unit = {},
    onSelectPdfQuality: (PdfConversionQuality) -> Unit = {},
    onConfirmPdfImport: () -> Unit = {},
    onCancelPdfImport: () -> Unit = {},
    onSelectLargeImportStorageMode: (PdfImportStorageMode) -> Unit = {},
    onSelectLargeImportQuality: (PdfConversionQuality) -> Unit = {},
    libraryDiskRevision: Int = 0,
    onDeleteOriginalPdf: (DocumentEntity) -> Unit = {},
    pdfSplitState: PdfSplitUiState = PdfSplitUiState.Idle,
    onSplitPdf: (sourceDocument: DocumentEntity, rangeInput: String, outputTitle: String) -> Unit = { _, _, _ -> },
    onDismissPdfSplit: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportUri(uri, SUBJECT_OTHER_ID)
        }
    }

    val libraryNoteCount = remember(notes) { notes.count { it.sourceDocumentId.isNotBlank() } }
    val bookmarksByDoc = remember(bookmarks) { bookmarks.groupBy { it.documentId } }
    val summariesByDoc = remember(summaries) { summaries.groupBy { it.documentId } }

    var docToRename by remember { mutableStateOf<DocumentEntity?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var docToChangeSubject by remember { mutableStateOf<DocumentEntity?>(null) }
    var docToDelete by remember { mutableStateOf<DocumentEntity?>(null) }
    var docToDeleteOriginalPdf by remember { mutableStateOf<DocumentEntity?>(null) }
    var docForSummaries by remember { mutableStateOf<DocumentEntity?>(null) }
    var showSplitPdfDialog by remember { mutableStateOf(false) }
    var showSourceLibrary by remember { mutableStateOf(false) }

    if (showSourceLibrary) {
        SourceLibraryScreen(
            onBack = { showSourceLibrary = false },
            modifier = modifier
        )
        return
    }

    val totalLibraryBytes = remember(documents, libraryDiskRevision) { documents.sumOf { it.fileSizeBytes } }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    val numberFormatter = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }

    val isBusy = importState is LibraryImportState.Copying ||
        importState is LibraryImportState.Extracting ||
        importState is LibraryImportState.Converting

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Import button + Total Library Size
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "My Library",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "${documents.size} ${if (documents.size == 1) "file" else "files"} · Total size: ${formatLibrarySize(totalLibraryBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("library_total_size_label")
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = onNavigateSearch,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_top_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search"
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Button(
                        onClick = { openDocumentLauncher.launch(SUPPORTED_DOCUMENT_PICKER_MIMES) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_import_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import")
                    }
                }
            }

            // All Library Notes & Source Library entry cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Card(
                        onClick = onOpenLibraryNotes,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("library_open_all_notes_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.NoteAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "All Library Notes ($libraryNoteCount)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "On-device notes & Anki",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "On-device only",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Card(
                        onClick = { showSourceLibrary = true },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("library_open_source_library_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Source Library",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "PDF, APKG, ZIP",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Extraction / Import Progress or Status Banner
            if (importState !is LibraryImportState.Idle) {
                item {
                    LibraryImportBanner(
                        state = importState,
                        onDismiss = onDismissImportStatus,
                        onResumeIncomplete = onResumeIncompleteImport,
                        onDiscardIncomplete = onDiscardIncompleteImport,
                        onRequestDeleteOriginalPdfById = { docId ->
                            docToDeleteOriginalPdf = documents.firstOrNull { it.id == docId }
                        }
                    )
                }
            }

            // Debounced Search Box
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear library search"
                                )
                            }
                        }
                    },
                    placeholder = { Text("Search across all extracted library pages...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("library_search_input")
                )
            }

            // Search Results Section (when query is non-blank)
            if (searchQuery.trim().isNotEmpty()) {
                item {
                    Text(
                        text = "Search Results (${searchResults.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (searchResults.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No matching text found for \"${searchQuery.trim()}\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(
                        items = searchResults,
                        key = { "${it.documentId}_p${it.pageNumber}" }
                    ) { hit ->
                        SearchHitCard(
                            hit = hit,
                            onClick = { onOpenDocument(hit.documentId, hit.pageNumber) }
                        )
                    }
                }
            }

            // Documents List Header
            item {
                Text(
                    text = "Imported Documents (${documents.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (documents.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_empty_state")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Your on-device library is empty",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Tap Import to add your own PDF, TXT, or MD study notes for fast offline page search.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(items = documents, key = { it.id }) { doc ->
                    val docSummaries = summariesByDoc[doc.id].orEmpty()
                    LibraryDocumentCard(
                        document = doc,
                        bookmarks = bookmarksByDoc[doc.id].orEmpty(),
                        summaryCount = docSummaries.size,
                        libraryDiskRevision = libraryDiskRevision,
                        formattedDate = dateFormatter.format(Date(doc.importedAt)),
                        formattedChars = numberFormatter.format(doc.characterCount),
                        onOpen = { onOpenDocument(doc.id, null) },
                        onOpenBookmarkPage = { page -> onOpenDocument(doc.id, page) },
                        onSummarize = { onOpenSummarize(doc) },
                        onAsk = { onOpenAsk(doc) },
                        onViewSummaries = { docForSummaries = doc },
                        onRename = {
                            docToRename = doc
                            renameDraft = doc.title
                        },
                        onChangeSubject = { docToChangeSubject = doc },
                        onRequestDeleteOriginalPdf = { docToDeleteOriginalPdf = doc },
                        onDelete = { docToDelete = doc }
                    )
                }
            }
        }

        if (!isBusy && pdfSplitState !is PdfSplitUiState.Splitting) {
            ExtendedFloatingActionButton(
                onClick = { showSplitPdfDialog = true },
                icon = {
                    Icon(
                        imageVector = Icons.Default.ContentCut,
                        contentDescription = null
                    )
                },
                text = {
                    Text(stringResource(id = R.string.library_split_pdf_button))
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("library_split_pdf_button")
            )
        }
    }

    // Rename Dialog
    docToRename?.let { target ->
        AlertDialog(
            onDismissRequest = { docToRename = null },
            title = { Text("Rename document") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    label = { Text("Title") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("library_rename_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameDocument(target.id, renameDraft)
                        docToRename = null
                    },
                    enabled = renameDraft.trim().isNotEmpty()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { docToRename = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Change Subject Dialog
    docToChangeSubject?.let { target ->
        AlertDialog(
            onDismissRequest = { docToChangeSubject = null },
            title = { Text("Change subject") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    LibrarySubjects.allOptions.forEach { option ->
                        val selected = option.id == target.subjectTrackId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    onChangeSubject(target.id, option.id)
                                    docToChangeSubject = null
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onChangeSubject(target.id, option.id)
                                    docToChangeSubject = null
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { docToChangeSubject = null }) {
                    Text("Close")
                }
            }
        )
    }

    // Delete Confirmation Dialog (asks about N notes and M cards, kept by default; explicitly notes summaries cascade-delete)
    docToDelete?.let { target ->
        val noteCount = remember(notes, target.id) { notes.count { it.sourceDocumentId == target.id } }
        val cardCount = remember(ankiCards, target.id) { ankiCards.count { it.sourceDocumentId == target.id } }
        val summaryCount = remember(summaries, target.id) { summaries.count { it.documentId == target.id } }
        var alsoDeleteNotesAndCards by remember(target.id) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { docToDelete = null },
            title = { Text("Delete document?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "\"${target.title}\", its extracted pages, bookmarks, and ${if (summaryCount > 0) "$summaryCount saved AI ${if (summaryCount == 1) "summary" else "summaries"}" else "any AI summaries"} will be deleted from this device."
                    )
                    if (noteCount > 0 || cardCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable { alsoDeleteNotesAndCards = !alsoDeleteNotesAndCards },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = alsoDeleteNotesAndCards,
                                onCheckedChange = { alsoDeleteNotesAndCards = it },
                                modifier = Modifier.testTag("delete_doc_also_notes_cards_checkbox")
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Also delete $noteCount ${if (noteCount == 1) "note" else "notes"} and $cardCount ${if (cardCount == 1) "card" else "cards"} made from this document?",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteDocument(target, alsoDeleteNotesAndCards)
                        if (docForSummaries?.id == target.id) {
                            docForSummaries = null
                        }
                        docToDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_document_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { docToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Phase 3C: Summarize Setup, Confirmation, Chunk Prompt, and Status Dialog
    if (summaryUiState !is LibrarySummaryUiState.Idle) {
        LibrarySummaryFlowDialog(
            state = summaryUiState,
            onUpdateConfig = onUpdateSummarizeConfig,
            onConfirmStart = onConfirmStartSummary,
            onContinueNext = onContinueNextSummaryChunk,
            onDismiss = onDismissSummaryFlow,
            onViewSummaries = { doc -> docForSummaries = doc }
        )
    }

    // Phase 3C: Per-Document Summaries Viewer & Delete Dialog
    docForSummaries?.let { target ->
        val docSummaries = summariesByDoc[target.id].orEmpty()
        DocumentSummariesDialog(
            document = target,
            summaries = docSummaries,
            onDeleteSummary = onDeleteSummary,
            onSummarizeMore = { onOpenSummarize(target) },
            onDismiss = { docForSummaries = null }
        )
    }

    // PDF Import Storage Options Dialog (<= 50 MB PDFs)
    pendingPdfImport?.let { pending ->
        PdfImportOptionsDialog(
            pending = pending,
            onSelectStorageMode = onSelectPdfStorageMode,
            onSelectQuality = onSelectPdfQuality,
            onConfirm = onConfirmPdfImport,
            onDismiss = onCancelPdfImport
        )
    }

    // Large File (> 50 MB) Confirmation Dialog (with PDF storage options for PDFs)
    pendingLargeImport?.let { pending ->
        LargePdfImportConfirmDialog(
            pending = pending,
            onSelectStorageMode = onSelectLargeImportStorageMode,
            onSelectQuality = onSelectLargeImportQuality,
            onConfirm = onConfirmLargeImport,
            onDismiss = onCancelLargeImport
        )
    }

    // Delete Original PDF Confirmation Dialog
    docToDeleteOriginalPdf?.let { target ->
        DeleteOriginalPdfConfirmDialog(
            document = target,
            onConfirmDeleteOriginal = {
                onDeleteOriginalPdf(target)
                docToDeleteOriginalPdf = null
            },
            onDismiss = { docToDeleteOriginalPdf = null }
        )
    }

    // PDF Page-Range Splitter Dialog
    if (showSplitPdfDialog || pdfSplitState !is PdfSplitUiState.Idle) {
        val pdfDocuments = remember(documents) {
            documents.filter { it.mimeType == "application/pdf" }
        }
        PdfSplitDialog(
            pdfDocuments = pdfDocuments,
            splitState = pdfSplitState,
            libraryDiskRevision = libraryDiskRevision,
            onConfirmSplit = onSplitPdf,
            onDismiss = {
                showSplitPdfDialog = false
                onDismissPdfSplit()
            }
        )
    }
}

@Composable
private fun LibraryImportBanner(
    state: LibraryImportState,
    onDismiss: () -> Unit,
    onResumeIncomplete: () -> Unit = {},
    onDiscardIncomplete: () -> Unit = {},
    onRequestDeleteOriginalPdfById: (String) -> Unit = {}
) {
    when (state) {
        is LibraryImportState.Idle -> Unit
        is LibraryImportState.Copying -> {
            val copyLabel = if (state.totalBytes > 0L) {
                "Copying \"${state.fileName}\" (${formatLibrarySize(state.copiedBytes)} / ${formatLibrarySize(state.totalBytes)})..."
            } else if (state.copiedBytes > 0L) {
                "Copying \"${state.fileName}\" (${formatLibrarySize(state.copiedBytes)})..."
            } else {
                "Copying \"${state.fileName}\" to private storage..."
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_copying_banner")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = copyLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (state.totalBytes > 0L) {
                        val copyFraction = (state.copiedBytes.toFloat() / state.totalBytes.toFloat())
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { copyFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        is LibraryImportState.Extracting -> {
            val fraction = if (state.totalPages > 0) {
                (state.currentPage.toFloat() / state.totalPages.toFloat()).coerceIn(0f, 1f)
            } else 0f
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_extracting_banner")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Indexing page ${state.currentPage} of ${state.totalPages} — ${state.fileName}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "You can keep using the app while indexing finishes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        is LibraryImportState.Converting -> {
            val fraction = if (state.totalPages > 0) {
                (state.currentPage.toFloat() / state.totalPages.toFloat()).coerceIn(0f, 1f)
            } else 0f
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_converting_banner")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Converting page ${state.currentPage} of ${state.totalPages} — ${state.fileName}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Compressing pages to WebP images on this device...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        is LibraryImportState.Incomplete -> {
            val checkpoint = state.checkpoint
            val fraction = if (checkpoint.totalPages > 0) {
                (checkpoint.lastSavedPage.toFloat() / checkpoint.totalPages.toFloat()).coerceIn(0f, 1f)
            } else 0f
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_incomplete_import_banner")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Import incomplete. Resume?",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "${checkpoint.title} · Saved page ${checkpoint.lastSavedPage} of ${checkpoint.totalPages}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        OutlinedButton(
                            onClick = onDiscardIncomplete,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("library_discard_import_button")
                        ) {
                            Text("Discard")
                        }
                        Button(
                            onClick = onResumeIncomplete,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("library_resume_import_button")
                        ) {
                            Text("Resume")
                        }
                    }
                }
            }
        }
        is LibraryImportState.Success -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_success_banner")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss message"
                            )
                        }
                    }
                    state.conversionSummary?.let { summary ->
                        PdfConversionSummaryBlock(
                            summary = summary,
                            onRequestDeleteOriginalPdf = onRequestDeleteOriginalPdfById
                        )
                    }
                }
            }
        }
        is LibraryImportState.Warning -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_warning_banner")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss warning"
                            )
                        }
                    }
                    state.conversionSummary?.let { summary ->
                        PdfConversionSummaryBlock(
                            summary = summary,
                            onRequestDeleteOriginalPdf = onRequestDeleteOriginalPdfById
                        )
                    }
                }
            }
        }
        is LibraryImportState.Error -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_error_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss error"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHitCard(
    hit: LibrarySearchResult,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_search_hit_${hit.documentId}_${hit.pageNumber}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = hit.documentTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(50.dp)
                ) {
                    Text(
                        text = "Page ${hit.pageNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = hit.snippet,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LibraryDocumentCard(
    document: DocumentEntity,
    bookmarks: List<DocumentBookmarkEntity>,
    summaryCount: Int,
    libraryDiskRevision: Int,
    formattedDate: String,
    formattedChars: String,
    onOpen: () -> Unit,
    onOpenBookmarkPage: (Int) -> Unit,
    onSummarize: () -> Unit,
    onAsk: () -> Unit,
    onViewSummaries: () -> Unit,
    onRename: () -> Unit,
    onChangeSubject: () -> Unit,
    onRequestDeleteOriginalPdf: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    val isPdf = document.mimeType == "application/pdf"
    val formatBadge = when {
        isPdf -> "PDF"
        document.originalFileName.lowercase().endsWith(".md") -> "MD"
        else -> "TXT"
    }
    val diskStatus = remember(document.id, document.storedFileName, document.fileSizeBytes, libraryDiskRevision) {
        if (isPdf) PdfPageImageStore.getDocumentDiskStatus(context, document) else null
    }

    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_doc_${document.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPdf) Icons.Default.PictureAsPdf else Icons.Default.Description,
                            contentDescription = formatBadge,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = document.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = LibrarySubjects.displayNameFor(document.subjectTrackId),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = formatBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (diskStatus?.hasStoredPages == true) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(50.dp)
                            ) {
                                Text(
                                    text = if (diskStatus.hasOriginalPdf) "Images + PDF" else "Images only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "${document.pageCount} ${if (document.pageCount == 1) "page" else "pages"} · Resume p. ${document.lastPageRead} · $formattedChars chars · ${formatLibrarySize(document.fileSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (diskStatus?.hasStoredPages == true) {
                        Text(
                            text = if (diskStatus.hasOriginalPdf) {
                                "Stored pages: ${formatLibrarySize(diskStatus.storedPagesBytes)} · Original PDF: ${formatLibrarySize(diskStatus.originalPdfBytes)}"
                            } else {
                                "Stored pages: ${formatLibrarySize(diskStatus.storedPagesBytes)} · Original PDF removed"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (diskStatus.storedPagesLargerThanOriginal) {
                            Text(
                                text = stringResource(id = R.string.library_pdf_converted_larger_warning),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Text(
                        text = if (document.hasExtractableText) {
                            "Imported $formattedDate · Tap to read"
                        } else {
                            "Imported $formattedDate · Scanned (no text extracted)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_doc_menu_${document.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Document actions for ${document.title}"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Open reader") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.MenuBook, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onOpen()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Edit, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Change subject") },
                            leadingIcon = {
                                Icon(imageVector = Icons.AutoMirrored.Filled.Label, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onChangeSubject()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            if (bookmarks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Bookmarks:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    bookmarks.forEach { bm ->
                        AssistChip(
                            onClick = { onOpenBookmarkPage(bm.page) },
                            label = { Text("p. ${bm.page}") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Bookmark,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("library_doc_bookmark_${document.id}_${bm.page}")
                        )
                    }
                }
            }

            // Phase 3C & 3F: Ask, Summarize & Summaries Actions on each document
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 10.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onAsk,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_ask_${document.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.QuestionAnswer,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ask")
                }
                OutlinedButton(
                    onClick = onSummarize,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_summarize_${document.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Summarize")
                }
                TextButton(
                    onClick = onViewSummaries,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_view_summaries_${document.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Summarize,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Summaries ($summaryCount)")
                }
                if (diskStatus?.hasStoredPages == true && diskStatus.hasOriginalPdf) {
                    OutlinedButton(
                        onClick = onRequestDeleteOriginalPdf,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_doc_delete_original_pdf_${document.id}")
                    ) {
                        Text(stringResource(id = R.string.library_pdf_delete_original_button))
                    }
                }
            }
        }
    }
}
