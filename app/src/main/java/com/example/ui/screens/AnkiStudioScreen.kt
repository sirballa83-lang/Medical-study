package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AiVerificationKeys
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.model.AnkiCardTrack
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.SubjectTrack
import com.example.data.model.formatLibrarySourceLabel
import com.example.ui.AiTaskState
import com.example.ui.components.AiContentVerificationBar
import com.example.ui.components.DeleteImportedItemsDialog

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
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var topicInput by remember { mutableStateOf("") }
    var selectedSubject by remember { mutableStateOf(SubjectTrack.INTERNAL_MEDICINE) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val activeTrack = if (selectedTab == 0) AnkiCardTrack.CLOZE_TSV else AnkiCardTrack.VIGNETTE_BASIC_HTML
    val trackCards = remember(cards, activeTrack) {
        cards.filter { it.track == activeTrack.name }
    }

    val exportPayload = remember(trackCards, activeTrack, documentsById) {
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

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("anki_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
            }

            // Track Tabs
            item {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Cloze TSV (${cards.count { it.track == AnkiCardTrack.CLOZE_TSV.name }})") },
                        modifier = Modifier.testTag("anki_tab_cloze")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Vignette HTML (${cards.count { it.track == AnkiCardTrack.VIGNETTE_BASIC_HTML.name }})") },
                        modifier = Modifier.testTag("anki_tab_vignette")
                    )
                }
            }

            // Fast Low-Latency Generator (Gemini 3.1 Flash-Lite)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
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
            item {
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

            items(trackCards, key = { it.id }) { card ->
                val verifyKey = AiVerificationKeys.ankiCard(card.id)
                AnkiStudyCardItem(
                    card = card,
                    documentsById = documentsById,
                    isCloze = selectedTab == 0,
                    isVerified = verifyKey in verifiedKeys,
                    onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
                    onToggleMastered = { onToggleMastered(card) },
                    onDelete = { onDeleteCard(card.id) },
                    onSendToAi = {
                        val cleanFront = cleanAnkiHtml(card.front)
                        val cleanBack = cleanAnkiHtml(card.back)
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
                                append(cleanAnkiHtml(card.extra))
                            }
                        }
                        onSendToAi(
                            SendToAiSourceRequest(
                                contentTitle = "Anki Card",
                                bodyText = bodyText,
                                sourceLabel = sourceLabel
                            )
                        )
                    }
                )
            }

            item {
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
                    Text(stringResource(id = R.string.delete_imported_items_label))
                }
            }
        }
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

private fun cleanAnkiHtml(raw: String): String =
    raw.replace("<br>", "\n")
        .replace("<br/>", "\n")
        .replace("<br />", "\n")
        .replace("<b>", "")
        .replace("</b>", "")
        .replace("<i>", "")
        .replace("</i>", "")
        .trim()

@Composable
private fun AnkiStudyCardItem(
    card: AnkiCardEntity,
    documentsById: Map<String, DocumentEntity>,
    isCloze: Boolean,
    isVerified: Boolean,
    onToggleVerified: (Boolean) -> Unit,
    onToggleMastered: () -> Unit,
    onDelete: () -> Unit,
    onSendToAi: () -> Unit
) {
    var revealed by remember(card.id) { mutableStateOf(false) }
    val subjectLabel = SubjectTrack.entries.find { it.id == card.subjectTrackId }?.shortName ?: card.subjectTrackId

    Card(
        onClick = { revealed = !revealed },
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
                            text = "$subjectLabel · ${if (isCloze) "CLOZE TSV" else "BASIC HTML"}",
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

            Text(
                text = card.front.replace("<br>", "\n").replace("<b>", "").replace("</b>", "").replace("<i>", "").replace("</i>", ""),
                style = MaterialTheme.typography.bodyLarge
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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = card.back.replace("<br>", "\n").replace("<b>", "").replace("</b>", "").replace("<i>", "").replace("</i>", ""),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (card.sourceDocumentId.isBlank() && card.extra.isNotBlank()) {
                            Text(
                                text = "Pearl: ${card.extra}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { revealed = !revealed },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(if (revealed) "Hide Answer" else "Tap Card to Reveal Answer")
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
        }
    }
}
