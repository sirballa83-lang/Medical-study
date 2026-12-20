package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.util.ExternalLinkOpener
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.SrsStateV6Entity
import com.example.data.local.toSrsMemoryState
import com.example.data.model.formatLibrarySourceLabel
import com.example.srs.ReviewGrade
import com.example.srs.ReviewScheduler
import com.example.srs.ReviewSchedulerMode
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnkiFullScreenCardDialog(
    card: AnkiCardEntity,
    trackBadgeText: String,
    documentsById: Map<String, DocumentEntity>,
    mediaDir: File?,
    isVerified: Boolean,
    reviewScheduler: ReviewScheduler,
    srsState: SrsStateV6Entity?,
    onToggleVerified: (Boolean) -> Unit,
    onToggleMastered: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onSendToAi: () -> Unit,
    onRateWithScheduler: (ReviewGrade) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var revealed by remember(card.id) { mutableStateOf(false) }
    val frontFontSizeSp = MaterialTheme.typography.bodyLarge.fontSize.let {
        if (it.isSp) it.value else 16f
    }
    val backFontSizeSp = MaterialTheme.typography.bodyMedium.fontSize.let {
        if (it.isSp) it.value else 14f
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler(onBack = onDismiss)
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("anki_fullscreen_card_dialog"),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = trackBadgeText,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("anki_fullscreen_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close card"
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onToggleMastered,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Mark mastered",
                                tint = if (card.isMastered) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        IconButton(
                            onClick = {
                                onDelete()
                                onDismiss()
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete card",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Front",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AnkiHtmlCardWebView(
                            html = card.front,
                            mediaDir = mediaDir,
                            baseFontSizeSp = frontFontSizeSp,
                            onCardTap = { revealed = !revealed },
                            onOpenUrl = { url ->
                                ExternalLinkOpener.open(context, url)
                            },
                            testTag = "anki_card_front_webview_${card.id}"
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
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (card.isAiGenerated) {
                    AiContentVerificationBar(
                        isVerified = isVerified,
                        onToggleVerified = onToggleVerified,
                        switchTestTag = "verify_anki_fullscreen_${card.id}"
                    )
                }

                Button(
                    onClick = { revealed = !revealed },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("anki_fullscreen_reveal_button")
                ) {
                    Text(if (revealed) "Hide Answer" else "Reveal Answer")
                }

                if (revealed) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("anki_card_revealed_${card.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Back",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (card.back.isNotBlank()) {
                                AnkiHtmlCardWebView(
                                    html = card.back,
                                    mediaDir = mediaDir,
                                    baseFontSizeSp = backFontSizeSp,
                                    onOpenUrl = { url ->
                                        ExternalLinkOpener.open(context, url)
                                    },
                                    testTag = "anki_card_back_webview_${card.id}"
                                )
                            }
                            if (card.sourceDocumentId.isBlank() && card.extra.isNotBlank()) {
                                val extraPrefix = if (card.id.startsWith("import_deck_")) "Tags" else "Pearl"
                                SelectionContainer {
                                    Text(
                                        text = "$extraPrefix: ${card.extra}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCopy,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("anki_fullscreen_copy_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.action_copy))
                    }
                    OutlinedButton(
                        onClick = onSendToAi,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("anki_fullscreen_send_to_ai_button")
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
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
                        modifier = Modifier.fillMaxWidth()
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
                                color = MaterialTheme.colorScheme.primary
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
                                        modifier = Modifier.minimumInteractiveComponentSize()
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
}
