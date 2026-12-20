package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AiVerificationKeys
import com.example.data.local.AppSearchEngine
import com.example.data.local.KnowledgeImportUiState
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SeedNotebookData
import com.example.data.model.NotebookSpec
import com.example.data.model.SendToAiSourceRequest
import com.example.ui.AiTaskState
import com.example.ui.components.AiContentVerificationBar
import com.example.ui.components.DeleteImportedItemsDialog
import com.example.ui.components.KnowledgeImportReviewDialog
import com.example.ui.components.MoveImportedNoteNotebookDialog
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.util.ExternalLinkOpener

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnowledgeHubScreen(
    notes: List<NotebookNoteEntity>,
    verifiedKeys: Set<String>,
    transcriptState: AiTaskState,
    onToggleBookmark: (NotebookNoteEntity) -> Unit,
    onToggleVerified: (key: String, verified: Boolean) -> Unit,
    onCleanAndSaveTranscript: (raw: String, notebookId: String, examFocus: String) -> Unit,
    onClearTranscriptBanner: () -> Unit,
    onOpenLibraryNotes: () -> Unit = {},
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    knowledgeImportState: KnowledgeImportUiState = KnowledgeImportUiState.Idle,
    onImportKnowledgeJsonUri: (Uri) -> Unit = {},
    onUpdateImportedNoteNotebook: (noteId: String, targetNotebookId: String) -> Unit = { _, _ -> },
    onUpdateImportedAnkiNotebook: (cardId: String, targetNotebookId: String) -> Unit = { _, _ -> },
    onConfirmSaveKnowledgeImport: () -> Unit = {},
    onDismissKnowledgeImport: () -> Unit = {},
    onMoveNoteToNotebook: (noteId: String, targetNotebookId: String) -> Unit = { _, _ -> },
    notebookLmLinks: Map<String, String> = emptyMap(),
    onUpdateNotebookLmLink: (notebookId: String, url: String) -> Unit = { _, _ -> },
    importedNotesCount: Int = notes.count { it.id.startsWith("import_") },
    importedCardsCount: Int = 0,
    deleteImportedState: RemoveImportedKnowledgeDialogState = RemoveImportedKnowledgeDialogState.Closed,
    onOpenDeleteImportedItems: () -> Unit = {},
    onConfirmDeleteImportedItems: () -> Unit = {},
    onDismissDeleteImportedItems: () -> Unit = {},
    onNavigateSearch: () -> Unit = {},
    targetNotebookNote: Pair<String, String>? = null,
    onTargetNotebookNoteHandled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedNotebook by remember { mutableStateOf<NotebookSpec?>(null) }
    var showTranscriptStudio by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(targetNotebookNote) {
        val target = targetNotebookNote ?: return@LaunchedEffect
        val targetSpec = SeedNotebookData.notebookSpecs.find { it.id == target.first }
        if (targetSpec != null) {
            showTranscriptStudio = false
            selectedNotebook = targetSpec
        } else {
            onTargetNotebookNoteHandled()
        }
    }

    val jsonPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportKnowledgeJsonUri(uri)
        }
    }

    val libraryNoteCount = remember(notes) { notes.count { it.sourceDocumentId.isNotBlank() } }

    if (showTranscriptStudio) {
        BackHandler { showTranscriptStudio = false }
        TranscriptCleanerStudio(
            transcriptState = transcriptState,
            initialNotebookId = selectedNotebook?.id ?: SeedNotebookData.notebookSpecs.first().id,
            onBack = {
                onClearTranscriptBanner()
                showTranscriptStudio = false
            },
            onSubmit = onCleanAndSaveTranscript,
            modifier = modifier
        )
        return
    }

    selectedNotebook?.let { spec ->
        BackHandler { selectedNotebook = null }
        val detailTargetNoteId = targetNotebookNote?.takeIf { it.first == spec.id }?.second
        NotebookDetailView(
            spec = spec,
            notes = notes.filter { it.notebookId == spec.id && it.sourceDocumentId.isBlank() },
            verifiedKeys = verifiedKeys,
            onBack = { selectedNotebook = null },
            onOpenCleaner = { showTranscriptStudio = true },
            onToggleBookmark = onToggleBookmark,
            onToggleVerified = onToggleVerified,
            onSendToAi = onSendToAi,
            onMoveNoteToNotebook = onMoveNoteToNotebook,
            onNavigateSearch = onNavigateSearch,
            targetNoteId = detailTargetNoteId,
            onTargetNoteHandled = onTargetNotebookNoteHandled,
            modifier = modifier
        )
        return
    }

    val openNotebookLmBrowser: (String) -> Unit = { rawUrl ->
        ExternalLinkOpener.open(context, rawUrl)
    }

    val filteredNotebooks = remember(searchQuery) {
        if (searchQuery.isBlank()) SeedNotebookData.notebookSpecs
        else SeedNotebookData.notebookSpecs.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.subtitle.contains(searchQuery, ignoreCase = true) ||
                it.guidelines.any { g -> g.contains(searchQuery, ignoreCase = true) }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("notebooks_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Specialty Knowledge Notebooks",
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(
                                text = "Isolated per specialty so guideline details never drown in raw transcript piles.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onNavigateSearch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("notebooks_top_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(id = R.string.cd_search)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        placeholder = { Text("Search notebooks, guidelines, or drugs...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus()
                            .testTag("notebook_search_input")
                    )
                    Button(
                        onClick = { jsonPickerLauncher.launch(arrayOf("application/json")) },
                        enabled = knowledgeImportState !is KnowledgeImportUiState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("import_knowledge_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Import knowledge JSON")
                    }
                    OutlinedButton(
                        onClick = onOpenDeleteImportedItems,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("notebooks_delete_imported_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(id = R.string.delete_imported_items_label))
                    }
                }
            }

            when (knowledgeImportState) {
                is KnowledgeImportUiState.Loading -> {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(knowledgeImportState.fileName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                is KnowledgeImportUiState.Error -> {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("knowledge_import_error_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = knowledgeImportState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = onDismissKnowledgeImport) {
                                        Text("Dismiss")
                                    }
                                }
                            }
                        }
                    }
                }
                is KnowledgeImportUiState.Saved -> {
                    item {
                        val summary = knowledgeImportState.summary
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("knowledge_import_saved_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Imported ${summary.totalNotesSaved} note(s) and ${summary.totalAnkiCardsSaved} Cloze card(s) from ${summary.fileName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                summary.countsPerNotebook.forEach { count ->
                                    Text(
                                        text = "• ${count.notebookTitle}: ${count.noteCount} notes, ${count.ankiCardCount} cards",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                                if (summary.unsortedBlockLabels.isNotEmpty()) {
                                    Text(
                                        text = "Items without automatic keyword match (assigned via review): ${summary.unsortedBlockLabels.joinToString("; ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = onDismissKnowledgeImport) {
                                        Text("Dismiss")
                                    }
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }

            // Transcript Cleaner Studio Card
            item {
                Card(
                    onClick = { showTranscriptStudio = true },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_transcript_cleaner_button")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ingest & Clean Playlist Transcript",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Fix ASR medical typos, strip fillers, add 4-line audit header & extract 2 Cloze cards.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // Separate Section: My Library Notes (Device-local only)
            item {
                Card(
                    onClick = onOpenLibraryNotes,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notebooks_library_notes_section")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "My Library Notes ($libraryNoteCount · On-Device Only)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Excerpts & comments saved from imported documents — kept separate from specialty notebooks.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            items(filteredNotebooks, key = { it.id }) { spec ->
                val notebookNotes = notes.filter { it.notebookId == spec.id && it.sourceDocumentId.isBlank() }
                val noteCount = notebookNotes.size
                val bookmarkedCount = notebookNotes.count { it.isBookmarked }
                val countBadge = buildString {
                    append("$noteCount ")
                    append(if (noteCount == 1) "note" else "notes")
                    if (bookmarkedCount > 0) {
                        append(" · $bookmarkedCount saved")
                    }
                }
                val notebookLmUrl = notebookLmLinks[spec.id].orEmpty()

                Card(
                    onClick = { selectedNotebook = spec },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notebook_card_${spec.id}")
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
                                text = spec.title,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(50.dp)
                            ) {
                                Text(
                                    text = countBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("notebook_count_badge_${spec.id}")
                                )
                            }
                        }
                        Text(
                            text = spec.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Books: ${spec.coreBooks.joinToString(" · ")}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewOnFocus(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = notebookLmUrl,
                                onValueChange = { onUpdateNotebookLmLink(spec.id, it) },
                                label = { Text("NotebookLM link") },
                                placeholder = { Text("https://notebooklm.google.com/notebook/...") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("notebooklm_input_${spec.id}")
                            )
                            OutlinedButton(
                                onClick = { openNotebookLmBrowser(notebookLmUrl) },
                                enabled = notebookLmUrl.isNotBlank(),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("notebooklm_open_${spec.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = "Open ${spec.title} NotebookLM link",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Open")
                            }
                        }
                    }
                }
            }
        }
    }

    if (knowledgeImportState is KnowledgeImportUiState.Review) {
        KnowledgeImportReviewDialog(
            draft = knowledgeImportState.draft,
            onUpdateNoteNotebook = onUpdateImportedNoteNotebook,
            onUpdateAnkiNotebook = onUpdateImportedAnkiNotebook,
            onConfirmSave = onConfirmSaveKnowledgeImport,
            onCancel = onDismissKnowledgeImport
        )
    }

    if (deleteImportedState !is RemoveImportedKnowledgeDialogState.Closed) {
        DeleteImportedItemsDialog(
            state = deleteImportedState,
            liveImportedNotesCount = importedNotesCount,
            liveImportedCardsCount = importedCardsCount,
            onConfirm = onConfirmDeleteImportedItems,
            onDismiss = onDismissDeleteImportedItems
        )
    }
}

@Composable
private fun NotebookDetailView(
    spec: NotebookSpec,
    notes: List<NotebookNoteEntity>,
    verifiedKeys: Set<String>,
    onBack: () -> Unit,
    onOpenCleaner: () -> Unit,
    onToggleBookmark: (NotebookNoteEntity) -> Unit,
    onToggleVerified: (key: String, verified: Boolean) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    onMoveNoteToNotebook: (noteId: String, targetNotebookId: String) -> Unit = { _, _ -> },
    onNavigateSearch: () -> Unit = {},
    targetNoteId: String? = null,
    onTargetNoteHandled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var showPrompt by remember { mutableStateOf(false) }
    var notePendingMove by remember { mutableStateOf<NotebookNoteEntity?>(null) }

    LaunchedEffect(targetNoteId, notes) {
        val targetId = targetNoteId ?: return@LaunchedEffect
        val idx = notes.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            listState.scrollToItem(2 + idx)
            onTargetNoteHandled()
        } else if (notes.isNotEmpty()) {
            onTargetNoteHandled()
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("notebook_detail_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("notebook_detail_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = spec.title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = spec.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onNavigateSearch,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("notebook_detail_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(id = R.string.cd_search)
                        )
                    }
                    TextButton(onClick = onOpenCleaner) {
                        Text("+ Transcript")
                    }
                }
            }

            // Open-access URLs + NotebookLM System Prompt
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Source Hub & Guidelines",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Guidelines: ${spec.guidelines.joinToString(" · ")}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            spec.openAccessUrls.forEach { url ->
                                AssistChip(
                                    onClick = { ExternalLinkOpener.open(context, url) },
                                    label = { Text(url.removePrefix("https://")) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { showPrompt = !showPrompt }) {
                                Text(if (showPrompt) "Hide NotebookLM Prompt" else "View NotebookLM System Prompt")
                            }
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(spec.systemPrompt))
                                    Toast.makeText(context, "NotebookLM prompt copied", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy Prompt")
                            }
                        }
                        AnimatedVisibility(visible = showPrompt) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = spec.systemPrompt,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (notes.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No cleaned study blocks yet in this notebook. Tap '+ Transcript' to ingest one.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(notes, key = { it.id }) { note ->
                    val verifyKey = AiVerificationKeys.note(note.id)
                    NoteAuditCard(
                        note = note,
                        isVerified = verifyKey in verifiedKeys,
                        onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
                        onToggleBookmark = { onToggleBookmark(note) },
                        onMoveToNotebook = if (note.id.startsWith("import_")) {
                            { notePendingMove = note }
                        } else {
                            null
                        },
                        onSendToAi = {
                            val bodyText = buildString {
                                if (note.title.isNotBlank()) {
                                    append(note.title)
                                    append("\n\n")
                                }
                                append(note.cleanedMarkdown.trim())
                                if (note.auditCorrectionNote.isNotBlank()) {
                                    append("\n\nAudit Note: ${note.auditCorrectionNote.trim()}")
                                }
                            }
                            onSendToAi(
                                SendToAiSourceRequest(
                                    contentTitle = note.title.ifBlank { "Study Note" },
                                    bodyText = bodyText,
                                    sourceLabel = null
                                )
                            )
                        }
                    )
                }
            }
        }
    }

    notePendingMove?.let { movingNote ->
        MoveImportedNoteNotebookDialog(
            noteTitle = movingNote.title.ifBlank { movingNote.cleanedMarkdown },
            currentNotebookId = movingNote.notebookId,
            onSelectTargetNotebook = { targetId ->
                onMoveNoteToNotebook(movingNote.id, targetId)
                notePendingMove = null
            },
            onDismiss = { notePendingMove = null }
        )
    }
}

@Composable
private fun NoteAuditCard(
    note: NotebookNoteEntity,
    isVerified: Boolean,
    onToggleVerified: (Boolean) -> Unit,
    onToggleBookmark: () -> Unit,
    onMoveToNotebook: (() -> Unit)? = null,
    onSendToAi: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notebook_note_card_${note.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ConfidenceBadge(tag = note.confidenceTag)
                        if (note.isUserIngested) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "USER TRANSCRIPT",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    SelectionContainer {
                        Column {
                            if (note.title.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(text = note.title, style = MaterialTheme.typography.titleMedium)
                            }
                            val subtitleParts = listOf(note.speakerFaculty.trim(), note.examFocus.trim())
                                .filter { it.isNotEmpty() }
                            if (subtitleParts.isNotEmpty()) {
                                Text(
                                    text = subtitleParts.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = if (note.isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = stringResource(id = R.string.cd_bookmark),
                        tint = if (note.isBookmarked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val hasAuditOrTopics = note.auditFlag.isNotBlank() || note.primaryTopics.isNotBlank()
            if (hasAuditOrTopics) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        val bannerText = buildString {
                            if (note.auditFlag.isNotBlank()) {
                                append(note.auditFlag)
                            }
                            if (note.primaryTopics.isNotBlank()) {
                                if (isNotEmpty()) append("\n")
                                append("Topics: ")
                                append(note.primaryTopics)
                            }
                        }
                        SelectionContainer {
                            Text(
                                text = bannerText,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            if (note.isUserIngested) {
                AiContentVerificationBar(
                    isVerified = isVerified,
                    onToggleVerified = onToggleVerified,
                    switchTestTag = "verify_note_${note.id}"
                )
            }

            SelectionContainer {
                Text(
                    text = note.cleanedMarkdown,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            if (note.auditCorrectionNote.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = "Audit Note: ${note.auditCorrectionNote}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(AppSearchEngine.buildWholeNoteCopyText(note)))
                        Toast.makeText(context, "Copied note", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copy_note_${note.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.action_copy))
                }
                if (onMoveToNotebook != null) {
                    OutlinedButton(
                        onClick = onMoveToNotebook,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("move_note_notebook_${note.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Move to notebook")
                    }
                }
                OutlinedButton(
                    onClick = onSendToAi,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("notebook_note_send_to_ai_${note.id}")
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
fun ConfidenceBadge(tag: String) {
    val (bg, fg) = when (tag.uppercase()) {
        "HIGH" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        "CONTESTED" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(color = bg, shape = RoundedCornerShape(4.dp)) {
        Text(
            text = "[$tag]",
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranscriptCleanerStudio(
    transcriptState: AiTaskState,
    initialNotebookId: String,
    onBack: () -> Unit,
    onSubmit: (raw: String, notebookId: String, examFocus: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var rawText by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf(initialNotebookId) }
    var examFocus by remember { mutableStateOf("USMLE Step 3, ERMP 2027, NEET-PG") }
    var dropdownExpanded by remember { mutableStateOf(false) }

    val selectedSpec = SeedNotebookData.notebookSpecs.find { it.id == selectedId }
        ?: SeedNotebookData.notebookSpecs.first()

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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(id = R.string.cd_back))
                    }
                    Text(
                        text = "Playlist Transcript Cleaner",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }

            item {
                ExposedDropdownMenuBox(
                    expanded = dropdownExpanded,
                    onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedSpec.title,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Target Specialty Notebook") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        SeedNotebookData.notebookSpecs.forEach { spec ->
                            DropdownMenuItem(
                                text = { Text(spec.title) },
                                onClick = {
                                    selectedId = spec.id
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = examFocus,
                    onValueChange = { examFocus = it },
                    label = { Text("Exam Focus") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                )
            }

            item {
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Paste Auto-Generated Transcript (.srt / .md)") },
                    placeholder = { Text("Paste YouTube lecture transcript here... Gemini will fix medical typos, strip fillers, preserve every detail, prepend the 4-line audit header, and generate 2 Cloze cards.") },
                    minLines = 7,
                    maxLines = 14,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("transcript_raw_input")
                )
            }

            item {
                Button(
                    onClick = { onSubmit(rawText, selectedId, examFocus) },
                    enabled = transcriptState !is AiTaskState.Loading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("clean_transcript_submit_button")
                ) {
                    if (transcriptState is AiTaskState.Loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(transcriptState.label)
                    } else {
                        Icon(Icons.Default.CleaningServices, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Clean, Audit & Save to Notebook")
                    }
                }
            }

            item {
                when (transcriptState) {
                    is AiTaskState.Success -> {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                            Text(
                                text = transcriptState.message,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    is AiTaskState.Error -> {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Text(
                                text = transcriptState.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}
