package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.local.AiVerificationKeys
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImportStage
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.AnkiDeckImporter
import com.example.data.local.AnkiDeckMediaStore
import com.example.data.local.AnkiImportedDeckRecord
import com.example.data.local.AppSearchEngine
import com.example.data.local.DocumentEntity
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SrsStateV6Entity
import com.example.data.local.toSrsMemoryState
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AnkiDeckSourceFormat
import com.example.data.model.AppSearchTarget
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.SubjectTrack
import com.example.data.model.formatLibrarySourceLabel
import com.example.srs.CurrentReviewScheduler
import com.example.srs.ReviewGrade
import com.example.srs.ReviewScheduler
import com.example.srs.ReviewSchedulerMode
import com.example.ui.AiTaskState
import com.example.ui.components.AiContentVerificationBar
import com.example.ui.components.AnkiDeckImportErrorDialog
import com.example.ui.components.AnkiDeckImportOptionsDialog
import com.example.ui.components.AnkiDeckImportPreviewDialog
import com.example.ui.components.AnkiFullScreenCardDialog
import com.example.ui.components.AnkiPlainTextFormatter
import com.example.ui.components.DeleteImportedItemsDialog
import com.example.ui.components.SkippedMediaDetailRow
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.state.AnkiStudioUiData
import com.example.ui.state.buildAnkiStudioUiData
import kotlinx.coroutines.yield
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PendingAnkiDeckDelete(
    val deckSlug: String,
    val deckName: String,
    val cardCount: Int
)

@Composable
fun AnkiStudioScreen(
    cards: List<AnkiCardEntity>,
    documentsById: Map<String, DocumentEntity> = emptyMap(),
    verifiedKeys: Set<String>,
    ankiGenState: AiTaskState,
    onToggleMastered: (AnkiCardEntity) -> Unit,
    onToggleVerified: (key: String, verified: Boolean) -> Unit,
    onDeleteCard: (String) -> Unit,
    onGenerateFastAnkiPair: (topic: String, subject: SubjectTrack) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    importedNotesCount: Int = 0,
    importedCardsCount: Int = cards.count { it.id.startsWith("import_") },
    deleteImportedState: RemoveImportedKnowledgeDialogState = RemoveImportedKnowledgeDialogState.Closed,
    onOpenDeleteImportedItems: () -> Unit = {},
    onConfirmDeleteImportedItems: () -> Unit = {},
    onDismissDeleteImportedItems: () -> Unit = {},
    deckImportState: AnkiDeckImportUiState = AnkiDeckImportUiState.Idle,
    importedDeckRecords: Map<String, AnkiImportedDeckRecord> = emptyMap(),
    onImportDeckUri: (Uri) -> Unit = {},
    onConfirmDeckImportOptions: (skipMedia: Boolean) -> Unit = {},
    onReportDeckImportError: (stage: AnkiDeckImportStage, exactError: String) -> Unit = { _, _ -> },
    onConfirmSaveDeckImport: () -> Unit = {},
    onCancelDeckImport: () -> Unit = {},
    onDismissDeckImport: () -> Unit = {},
    onDeleteDeck: (deckSlug: String) -> Unit = {},
    onNavigateSearch: () -> Unit = {},
    targetCard: AppSearchTarget.AnkiCard? = null,
    onTargetCardHandled: () -> Unit = {},
    reviewScheduler: ReviewScheduler = CurrentReviewScheduler(),
    srsStatesByCardId: Map<String, SrsStateV6Entity> = emptyMap(),
    onReviewCardWithScheduler: (cardId: String, grade: ReviewGrade) -> Unit = { _, _ -> },
    uiData: AnkiStudioUiData? = null,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var topicInput by remember { mutableStateOf("") }
    var selectedSubject by remember { mutableStateOf(SubjectTrack.INTERNAL_MEDICINE) }
    var collapsedDeckSlugs by remember { mutableStateOf(setOf<String>()) }
    var pendingDeckDelete by remember { mutableStateOf<PendingAnkiDeckDelete?>(null) }
    var fullScreenCard by remember { mutableStateOf<AnkiCardEntity?>(null) }
    var fullScreenCardBadge by remember { mutableStateOf("") }
    var fullScreenCardSourceLabel by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val deckPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportDeckUri(uri)
        }
    }

    // Use ViewModel-computed StateFlow when supplied; fallback only for standalone Compose tests.
    val resolvedUiData = uiData ?: remember(cards, importedDeckRecords) {
        buildAnkiStudioUiData(cards, importedDeckRecords)
    }
    val importedDeckGroups = resolvedUiData.importedDeckGroups
    val activeTrack = if (selectedTab == 0) AnkiCardTrack.CLOZE_TSV else AnkiCardTrack.VIGNETTE_BASIC_HTML
    val trackCards = if (selectedTab == 0) resolvedUiData.clozeTrackCards else resolvedUiData.vignetteTrackCards
    val clozeTabCount = resolvedUiData.clozeTrackCards.size
    val vignetteTabCount = resolvedUiData.vignetteTrackCards.size

    val exportPayload by remember(trackCards, activeTrack, documentsById) {
        derivedStateOf {
            if (activeTrack == AnkiCardTrack.CLOZE_TSV) {
                trackCards.joinToString("\n") { card ->
                    val cleanFront = card.front.replace("\t", " ").replace("\n", " ")
                    val resolvedExtra = if (card.sourceDocumentId.isNotBlank()) {
                        formatLibrarySourceLabel(
                            activeDocumentTitle = documentsById[card.sourceDocumentId]?.title,
                            fallbackDocumentTitle = card.extra,
                            page = card.sourcePage
                        )
                    } else card.extra
                    val cleanExtra = "${card.back} | $resolvedExtra".replace("\t", " ").replace("\n", " ")
                    "$cleanFront\t$cleanExtra"
                }
            } else {
                trackCards.joinToString("\n") { card ->
                    val cleanFront = card.front.replace("|", "/").replace("\n", "<br>")
                    val resolvedExtra = if (card.sourceDocumentId.isNotBlank()) {
                        formatLibrarySourceLabel(
                            activeDocumentTitle = documentsById[card.sourceDocumentId]?.title,
                            fallbackDocumentTitle = card.extra,
                            page = card.sourcePage
                        )
                    } else card.extra
                    val cleanBack = "${card.back}<br><br><i>$resolvedExtra</i>".replace("|", "/").replace("\n", "<br>")
                    "$cleanFront | $cleanBack"
                }
            }
        }
    }

    val savedSkippedMediaCount = if (deckImportState is AnkiDeckImportUiState.Saved) {
        deckImportState.summary.skippedMediaDetails.size
    } else {
        0
    }

    LaunchedEffect(targetCard, resolvedUiData, savedSkippedMediaCount) {
        val target = targetCard ?: return@LaunchedEffect
        if (target.isImportedDeck) {
            if (target.deckSlug in collapsedDeckSlugs) {
                collapsedDeckSlugs = collapsedDeckSlugs - target.deckSlug
                yield()
            }
            var offset = 1 + savedSkippedMediaCount // top header + flattened skipped media items
            if (importedDeckGroups.isNotEmpty()) {
                offset += 1 // "Imported Decks" header
                var foundIdx = -1
                for (group in importedDeckGroups) {
                    offset += 1 // deck header
                    val idxInDeck = group.cards.indexOfFirst { it.id == target.cardId }
                    if (idxInDeck >= 0) {
                        foundIdx = offset + idxInDeck
                        break
                    }
                    if (group.deckSlug !in collapsedDeckSlugs) {
                        offset += group.cards.size
                    }
                }
                if (foundIdx >= 0) {
                    listState.scrollToItem(foundIdx)
                }
            }
            onTargetCardHandled()
        } else {
            val targetTab = if (target.trackName == AnkiCardTrack.VIGNETTE_BASIC_HTML.name) 1 else 0
            if (selectedTab != targetTab) {
                selectedTab = targetTab
                yield()
            }
            val targetTrackCards = if (targetTab == 0) {
                resolvedUiData.clozeTrackCards
            } else {
                resolvedUiData.vignetteTrackCards
            }
            val idxInTrack = targetTrackCards.indexOfFirst { it.id == target.cardId }
            if (idxInTrack >= 0) {
                var offset = 1 + savedSkippedMediaCount // top header + flattened skipped media items
                if (importedDeckGroups.isNotEmpty()) {
                    offset += 1 // "Imported Decks" header
                    importedDeckGroups.forEach { group ->
                        offset += 1 // deck header
                        if (group.deckSlug !in collapsedDeckSlugs) {
                            offset += group.cards.size
                        }
                    }
                }
                offset += 3 // TabRow + Generator card + Export row
                listState.scrollToItem(offset + idxInTrack)
                onTargetCardHandled()
            } else if (cards.isNotEmpty() || uiData != null) {
                onTargetCardHandled()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("anki_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "anki_header", contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Two-Track Anki Studio",
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(
                                text = "Cloze TSV ({{c1::...}}) separated from HTML Basic Vignettes (single | delimiter).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = onNavigateSearch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("anki_top_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(id = R.string.cd_search)
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                try {
                                    deckPickerLauncher.launch(arrayOf("*/*"))
                                } catch (e: ActivityNotFoundException) {
                                    onReportDeckImportError(
                                        AnkiDeckImportStage.PICKING_FILE,
                                        "ActivityNotFoundException: ${e.message ?: "No file picker app available"}"
                                    )
                                } catch (e: SecurityException) {
                                    onReportDeckImportError(
                                        AnkiDeckImportStage.PICKING_FILE,
                                        "SecurityException: ${e.message ?: "Permission denied opening file picker"}"
                                    )
                                }
                            },
                            enabled = deckImportState !is AnkiDeckImportUiState.Loading,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("anki_import_deck_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.anki_import_deck_label))
                        }
                    }

                    when (deckImportState) {
                        is AnkiDeckImportUiState.Loading -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("anki_deck_import_loading")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = deckImportState.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("anki_deck_import_loading_label")
                                        )
                                        if (deckImportState.progressPercent != null) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "${deckImportState.progressPercent}%",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.testTag("anki_deck_import_percent")
                                            )
                                        }
                                        Spacer(Modifier.width(4.dp))
                                        TextButton(
                                            onClick = onCancelDeckImport,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("anki_deck_import_cancel")
                                        ) {
                                            Text(stringResource(id = R.string.action_cancel))
                                        }
                                    }
                                    if (deckImportState.progressPercent != null) {
                                        LinearProgressIndicator(
                                            progress = { deckImportState.progressPercent.coerceIn(0, 100) / 100f },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("anki_deck_import_progress")
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("anki_deck_import_progress")
                                        )
                                    }
                                }
                            }
                        }

                        is AnkiDeckImportUiState.Saved -> {
                            val summary = deckImportState.summary
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("anki_deck_import_saved")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            val skippedSuffix = if (summary.skippedCount > 0) {
                                                " (${summary.skippedCount} skipped)"
                                            } else {
                                                ""
                                            }
                                            Text(
                                                text = "Saved ${summary.totalSaved} cards to ${summary.deckName} (${summary.sourceFormat.label})$skippedSuffix",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                            if (summary.skippedMediaCount > 0) {
                                                Text(
                                                    text = "Skipped media: ${summary.skippedMediaCount}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.testTag("anki_deck_saved_skipped_media_count")
                                                )
                                            }
                                            if (summary.hasMediaWarning) {
                                                summary.mediaNotices.forEach { notice ->
                                                    Text(
                                                        text = notice,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = onDismissDeckImport,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("anki_deck_import_dismiss")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Dismiss",
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                    }
                                    // Skipped media rows are flattened directly into the parent LazyColumn below.
                                }
                            }
                        }

                        is AnkiDeckImportUiState.Cancelled -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("anki_deck_import_cancelled")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = deckImportState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = onDismissDeckImport,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("anki_deck_import_dismiss")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Dismiss",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        is AnkiDeckImportUiState.Error -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("anki_deck_import_error")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        deckImportState.stage?.let { errStage ->
                                            Text(
                                                text = "Stage: ${errStage.stageName} (${errStage.name})",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.testTag("anki_deck_import_error_stage")
                                            )
                                        }
                                        Text(
                                            text = deckImportState.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        val exact = deckImportState.exactError
                                        if (!exact.isNullOrBlank() && exact != deckImportState.message) {
                                            Text(
                                                text = exact,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = onDismissDeckImport,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("anki_deck_import_dismiss")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Dismiss",
                                            tint = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }

                        else -> Unit
                    }
                }
            }

            if (deckImportState is AnkiDeckImportUiState.Saved && deckImportState.summary.skippedMediaDetails.isNotEmpty()) {
                itemsIndexed(
                    items = deckImportState.summary.skippedMediaDetails,
                    key = { index, detail -> "saved_${index}_${detail.fileName}" },
                    contentType = { _, _ -> "skipped_media" }
                ) { index, detail ->
                    SkippedMediaDetailRow(
                        detail = detail,
                        testTag = "anki_deck_saved_skipped_media_item_$index"
                    )
                }
            }

            if (importedDeckGroups.isNotEmpty()) {
                item(key = "anki_imported_decks_header", contentType = "section_header") {
                    Text(
                        text = "Imported Decks",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag("anki_imported_decks_header")
                    )
                }

                importedDeckGroups.forEach { group ->
                    val deckName = group.deckName
                    val deckCards = group.cards
                    val deckSlug = group.deckSlug
                    val isCollapsed = deckSlug in collapsedDeckSlugs
                    val masteredCount = group.masteredCount
                    val resolvedSourceFormat = group.sourceFormat
                    val deckSourceBadge = group.sourceBadge

                    item(key = "deck_header_$deckSlug", contentType = "deck_header") {
                        Card(
                            onClick = {
                                collapsedDeckSlugs = if (isCollapsed) {
                                    collapsedDeckSlugs - deckSlug
                                } else {
                                    collapsedDeckSlugs + deckSlug
                                }
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("anki_deck_group_$deckSlug")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = deckName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                shape = MaterialTheme.shapes.extraSmall
                                            ) {
                                                Text(
                                                    text = deckSourceBadge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier
                                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                                        .testTag("anki_deck_source_badge_$deckSlug")
                                                )
                                            }
                                            Text(
                                                text = "${deckCards.size} cards · $masteredCount mastered",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            pendingDeckDelete = PendingAnkiDeckDelete(
                                                deckSlug = deckSlug,
                                                deckName = deckName,
                                                cardCount = deckCards.size
                                            )
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("anki_deck_delete_button_$deckSlug")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(id = R.string.anki_delete_deck_cd, deckName),
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                        contentDescription = if (isCollapsed) "Expand deck" else "Collapse deck",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    if (!isCollapsed) {
                        items(
                            items = deckCards,
                            key = { it.id },
                            contentType = { "anki_card" }
                        ) { card ->
                            val verifyKey = AiVerificationKeys.ankiCard(card.id)
                            val parsedTrack = AnkiCardTrack.fromName(card.track)
                            val isCloze = AnkiCardTrack.isClozeTrack(card.track)
                            val badge = if (parsedTrack != null && parsedTrack.isDeckImportTrack) {
                                parsedTrack.shortBadge
                            } else {
                                AnkiCardTrack.forDeckImport(source = resolvedSourceFormat, isCloze = isCloze).shortBadge
                            }
                            AnkiStudyCardItem(
                                card = card,
                                documentsById = documentsById,
                                isCloze = isCloze,
                                deckSourceFormat = resolvedSourceFormat,
                                isVerified = verifyKey in verifiedKeys,
                                onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
                                onToggleMastered = { onToggleMastered(card) },
                                onDelete = { onDeleteCard(card.id) },
                                onOpenFullScreen = {
                                    fullScreenCard = card
                                    fullScreenCardBadge = badge
                                    fullScreenCardSourceLabel = deckName
                                },
                                onSendToAi = {
                                    val cleanFront = AppSearchEngine.cleanAnkiMarkup(card.front, preserveNewlines = true)
                                    val cleanBack = AppSearchEngine.cleanAnkiMarkup(card.back, preserveNewlines = true)
                                    val bodyText = buildString {
                                        append("Front: ")
                                        append(cleanFront)
                                        if (cleanBack.isNotBlank()) {
                                            append("\n\nBack: ")
                                            append(cleanBack)
                                        }
                                        if (card.extra.isNotBlank()) {
                                            append("\n\nTags: ")
                                            append(AppSearchEngine.cleanAnkiMarkup(card.extra, preserveNewlines = true))
                                        }
                                    }
                                    onSendToAi(
                                        SendToAiSourceRequest(
                                            contentTitle = "Anki Card",
                                            bodyText = bodyText,
                                            sourceLabel = deckName
                                        )
                                    )
                                },
                                reviewScheduler = reviewScheduler,
                                srsState = srsStatesByCardId[card.id],
                                onRateWithScheduler = { grade -> onReviewCardWithScheduler(card.id, grade) }
                            )
                        }
                    }
                }
            }

            // Track Tabs
            item(key = "anki_track_tabs", contentType = "tabs") {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Cloze TSV ($clozeTabCount)") },
                        modifier = Modifier.testTag("anki_tab_cloze")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Vignette HTML ($vignetteTabCount)") },
                        modifier = Modifier.testTag("anki_tab_vignette")
                    )
                }
            }

            // Fast Low-Latency Generator (Gemini 3.1 Flash-Lite)
            item(key = "anki_generator_card", contentType = "generator") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(
                                text = "Instant Two-Track Card Generator (Gemini 3.1 Flash-Lite)",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SubjectTrack.entries.forEach { subj ->
                                FilterChip(
                                    selected = selectedSubject == subj,
                                    onClick = { selectedSubject = subj },
                                    label = { Text(subj.shortName) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }
                        OutlinedTextField(
                            value = topicInput,
                            onValueChange = { topicInput = it },
                            label = { Text("Topic or clinical pearl") },
                            placeholder = { Text("e.g., Suzetrigine NaV1.8, Alport basket-weave EM, Fomepizole") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("anki_topic_input")
                        )
                        Button(
                            onClick = {
                                onGenerateFastAnkiPair(topicInput, selectedSubject)
                                topicInput = ""
                            },
                            enabled = ankiGenState !is AiTaskState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("generate_anki_button")
                        ) {
                            if (ankiGenState is AiTaskState.Loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(ankiGenState.label)
                            } else {
                                Text("Generate Cloze + HTML Vignette Pair")
                            }
                        }
                        when (ankiGenState) {
                            is AiTaskState.Success -> Text(
                                text = ankiGenState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            is AiTaskState.Error -> Text(
                                text = ankiGenState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            else -> Unit
                        }
                    }
                }
            }

            // Export Controls
            item(key = "anki_export_controls", contentType = "export") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(exportPayload))
                            Toast.makeText(
                                context,
                                "Copied ${trackCards.size} ${if (selectedTab == 0) "TSV Cloze" else "Pipe HTML"} cards",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("anki_copy_export_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = stringResource(id = R.string.cd_copy), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedTab == 0) "Copy TSV" else "Copy Pipe HTML")
                    }
                    OutlinedButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                putExtra(Intent.EXTRA_TEXT, exportPayload)
                                putExtra(Intent.EXTRA_SUBJECT, "MedMasteryPro_${activeTrack.name}.txt")
                                type = "text/plain"
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Export Anki Deck"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("anki_share_export_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(id = R.string.cd_share), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share to Anki")
                    }
                }
            }

            items(
                items = trackCards,
                key = { it.id },
                contentType = { "anki_card" }
            ) { card ->
                val verifyKey = AiVerificationKeys.ankiCard(card.id)
                val subjectLabel = SubjectTrack.entries.find { it.id == card.subjectTrackId }?.shortName ?: card.subjectTrackId
                val badge = "$subjectLabel · ${if (selectedTab == 0) "CLOZE TSV" else "BASIC HTML"}"
                AnkiStudyCardItem(
                    card = card,
                    documentsById = documentsById,
                    isCloze = selectedTab == 0,
                    isVerified = verifyKey in verifiedKeys,
                    onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
                    onToggleMastered = { onToggleMastered(card) },
                    onDelete = { onDeleteCard(card.id) },
                    onOpenFullScreen = {
                        fullScreenCard = card
                        fullScreenCardBadge = badge
                        fullScreenCardSourceLabel = null
                    },
                    onSendToAi = {
                        val cleanFront = AppSearchEngine.cleanAnkiMarkup(card.front, preserveNewlines = true)
                        val cleanBack = AppSearchEngine.cleanAnkiMarkup(card.back, preserveNewlines = true)
                        val sourceLabel = if (card.sourceDocumentId.isNotBlank()) {
                            formatLibrarySourceLabel(
                                activeDocumentTitle = documentsById[card.sourceDocumentId]?.title,
                                fallbackDocumentTitle = card.extra,
                                page = card.sourcePage
                            )
                        } else {
                            null
                        }
                        val bodyText = buildString {
                            append("Front: ")
                            append(cleanFront)
                            append("\n\nBack: ")
                            append(cleanBack)
                            if (card.sourceDocumentId.isBlank() && card.extra.isNotBlank()) {
                                append("\n\nPearl: ")
                                append(AppSearchEngine.cleanAnkiMarkup(card.extra, preserveNewlines = true))
                            }
                        }
                        onSendToAi(
                            SendToAiSourceRequest(
                                contentTitle = "Anki Card",
                                bodyText = bodyText,
                                sourceLabel = sourceLabel
                            )
                        )
                    },
                    reviewScheduler = reviewScheduler,
                    srsState = srsStatesByCardId[card.id],
                    onRateWithScheduler = { grade -> onReviewCardWithScheduler(card.id, grade) }
                )
            }

            item(key = "anki_delete_imported_footer", contentType = "footer") {
                OutlinedButton(
                    onClick = onOpenDeleteImportedItems,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("anki_delete_imported_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(id = R.string.anki_delete_all_imported_decks_label))
                }
            }
        }
    }

    if (deckImportState is AnkiDeckImportUiState.ReadyToConfigure) {
        AnkiDeckImportOptionsDialog(
            state = deckImportState,
            onStartImport = onConfirmDeckImportOptions,
            onCancel = onDismissDeckImport
        )
    }

    if (deckImportState is AnkiDeckImportUiState.Preview) {
        AnkiDeckImportPreviewDialog(
            draft = deckImportState.draft,
            onSave = onConfirmSaveDeckImport,
            onCancel = onDismissDeckImport
        )
    }

    if (deckImportState is AnkiDeckImportUiState.Error && deckImportState.stage != null) {
        AnkiDeckImportErrorDialog(
            state = deckImportState,
            onDismiss = onDismissDeckImport
        )
    }

    pendingDeckDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingDeckDelete = null },
            title = { Text(stringResource(id = R.string.anki_delete_deck_dialog_title)) },
            text = {
                Text(
                    stringResource(
                        id = R.string.anki_delete_deck_confirm_message,
                        pending.deckName,
                        pending.cardCount
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteDeck(pending.deckSlug)
                        pendingDeckDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("anki_delete_deck_confirm_button")
                ) {
                    Text(stringResource(id = R.string.anki_delete_deck_confirm_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeckDelete = null },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("anki_delete_deck_cancel_button")
                ) {
                    Text(stringResource(id = R.string.action_cancel))
                }
            },
            modifier = Modifier.testTag("anki_delete_deck_dialog")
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
    val openedCard = fullScreenCard?.let { selected ->
        cards.firstOrNull { it.id == selected.id } ?: selected
    }
    if (openedCard != null) {
        val verifyKey = AiVerificationKeys.ankiCard(openedCard.id)
        val deckMediaDir = remember(openedCard.id, openedCard.subjectTrackId) {
            if (openedCard.id.startsWith("import_deck_")) {
                AnkiDeckMediaStore.getDeckMediaDir(context, AnkiDeckImporter.toDeckSlug(openedCard.subjectTrackId))
            } else {
                null
            }
        }
        AnkiFullScreenCardDialog(
            card = openedCard,
            trackBadgeText = fullScreenCardBadge,
            documentsById = documentsById,
            mediaDir = deckMediaDir,
            isVerified = verifyKey in verifiedKeys,
            reviewScheduler = reviewScheduler,
            srsState = srsStatesByCardId[openedCard.id],
            onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
            onToggleMastered = { onToggleMastered(openedCard) },
            onDelete = { onDeleteCard(openedCard.id) },
            onCopy = {
                val payload = AppSearchEngine.buildWholeAnkiCardCopyText(openedCard, documentsById)
                clipboard.setText(AnnotatedString(payload))
                Toast.makeText(context, "Copied card", Toast.LENGTH_SHORT).show()
            },
            onSendToAi = {
                val cleanFront = AppSearchEngine.cleanAnkiMarkup(openedCard.front, preserveNewlines = true)
                val cleanBack = AppSearchEngine.cleanAnkiMarkup(openedCard.back, preserveNewlines = true)
                val sourceLabel = fullScreenCardSourceLabel ?: if (openedCard.sourceDocumentId.isNotBlank()) {
                    formatLibrarySourceLabel(
                        activeDocumentTitle = documentsById[openedCard.sourceDocumentId]?.title,
                        fallbackDocumentTitle = openedCard.extra,
                        page = openedCard.sourcePage
                    )
                } else {
                    null
                }
                val bodyText = buildString {
                    append("Front: ")
                    append(cleanFront)
                    if (cleanBack.isNotBlank()) {
                        append("\n\nBack: ")
                        append(cleanBack)
                    }
                    if (openedCard.extra.isNotBlank() && (openedCard.id.startsWith("import_deck_") || openedCard.sourceDocumentId.isBlank())) {
                        append(if (openedCard.id.startsWith("import_deck_")) "\n\nTags: " else "\n\nPearl: ")
                        append(AppSearchEngine.cleanAnkiMarkup(openedCard.extra, preserveNewlines = true))
                    }
                }
                onSendToAi(
                    SendToAiSourceRequest(
                        contentTitle = "Anki Card",
                        bodyText = bodyText,
                        sourceLabel = sourceLabel
                    )
                )
            },
            onRateWithScheduler = { grade -> onReviewCardWithScheduler(openedCard.id, grade) },
            onDismiss = { fullScreenCard = null }
        )
    }
}

@Composable
private fun AnkiStudyCardItem(
    card: AnkiCardEntity,
    documentsById: Map<String, DocumentEntity>,
    isCloze: Boolean,
    deckSourceFormat: AnkiDeckSourceFormat? = null,
    isVerified: Boolean,
    onToggleVerified: (Boolean) -> Unit,
    onToggleMastered: () -> Unit,
    onDelete: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onSendToAi: () -> Unit,
    reviewScheduler: ReviewScheduler = CurrentReviewScheduler(),
    srsState: SrsStateV6Entity? = null,
    onRateWithScheduler: (ReviewGrade) -> Unit = {}
) {
    var revealed by remember(card.id) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val subjectLabel = SubjectTrack.entries.find { it.id == card.subjectTrackId }?.shortName ?: card.subjectTrackId
    val parsedTrack = AnkiCardTrack.fromName(card.track)
    val trackBadgeText = when {
        parsedTrack != null && parsedTrack.isDeckImportTrack -> parsedTrack.shortBadge
        card.id.startsWith("import_deck_") -> {
            val resolvedSource = deckSourceFormat ?: AnkiDeckSourceFormat.APKG
            AnkiCardTrack.forDeckImport(source = resolvedSource, isCloze = isCloze).shortBadge
        }
        else -> "$subjectLabel · ${if (isCloze) "CLOZE TSV" else "BASIC HTML"}"
    }
    val plainFrontText = remember(card.front, isCloze) {
        val shouldMaskCloze = isCloze || AnkiPlainTextFormatter.containsCloze(card.front)
        AnkiPlainTextFormatter.formatFrontPlainText(card.front, maskCloze = shouldMaskCloze)
    }
    val plainBackText = remember(card.back) {
        AnkiPlainTextFormatter.formatBackPlainText(card.back)
    }

    Card(
        onClick = onOpenFullScreen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("anki_card_${card.id}")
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            text = trackBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    ConfidenceBadge(tag = card.confidenceTag)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleMastered, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Mark mastered",
                            tint = if (card.isMastered) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete card",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = plainFrontText.ifBlank { "(Empty card)" },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("anki_card_front_text_${card.id}")
                )

                if (card.sourceDocumentId.isNotBlank()) {
                    val sourceLabel = formatLibrarySourceLabel(
                        activeDocumentTitle = documentsById[card.sourceDocumentId]?.title,
                        fallbackDocumentTitle = card.extra,
                        page = card.sourcePage
                    )
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("anki_source_${card.id}")
                    )
                }
            }

            if (card.isAiGenerated) {
                AiContentVerificationBar(
                    isVerified = isVerified,
                    onToggleVerified = onToggleVerified,
                    switchTestTag = "verify_anki_${card.id}"
                )
            }

            AnimatedVisibility(visible = revealed) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("anki_card_revealed_${card.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (plainBackText.isNotBlank()) {
                            SelectionContainer {
                                Text(
                                    text = plainBackText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.testTag("anki_card_back_text_${card.id}")
                                )
                            }
                        }
                        if (card.sourceDocumentId.isBlank() && card.extra.isNotBlank()) {
                            val extraPrefix = if (card.id.startsWith("import_deck_")) "Tags" else "Pearl"
                            SelectionContainer {
                                Text(
                                    text = "$extraPrefix: ${AnkiPlainTextFormatter.formatBackPlainText(card.extra)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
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
                TextButton(
                    onClick = { revealed = !revealed },
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text(if (revealed) "Hide Answer" else "Reveal Answer")
                }

                Spacer(Modifier.weight(1f))

                OutlinedButton(
                    onClick = {
                        val payload = AppSearchEngine.buildWholeAnkiCardCopyText(card, documentsById)
                        clipboard.setText(AnnotatedString(payload))
                        Toast.makeText(context, "Copied card", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copy_anki_${card.id}")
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
                    onClick = onSendToAi,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("anki_send_to_ai_${card.id}")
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

            if (reviewScheduler.mode == ReviewSchedulerMode.FSRS_V6) {
                val previewIntervals = remember(srsState, reviewScheduler) {
                    reviewScheduler.previewIntervalsDays(
                        currentState = srsState?.toSrsMemoryState(),
                        nowMillis = System.currentTimeMillis()
                    )
                }
                val dueFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("anki_fsrs_section_${card.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (srsState == null) {
                                stringResource(id = R.string.srs_fsrs_v6_not_reviewed)
                            } else {
                                stringResource(
                                    id = R.string.srs_fsrs_v6_next_due,
                                    dueFormatter.format(Date(srsState.nextDueAtMillis)),
                                    srsState.intervalDays
                                )
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("anki_fsrs_due_${card.id}")
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ReviewGrade.entries.forEach { grade ->
                                val interval = previewIntervals[grade] ?: 1
                                OutlinedButton(
                                    onClick = { onRateWithScheduler(grade) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("anki_fsrs_grade_${card.id}_${grade.name.lowercase()}")
                                ) {
                                    Text("${grade.label} (${interval}d)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
