package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.ai.MedAiService
import com.example.data.local.LibraryAskUiState
import com.example.data.local.LibraryRetrievalTurn
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.answerQuestionWithIndexedLibrary
import com.example.data.local.classifySummaryError
import com.example.data.local.saveLibraryRetrievalNoteToRoom
import com.example.data.model.ASK_ANSWER_PROVENANCE_NOTICE
import com.example.data.model.DAILY_ASK_REQUEST_LIMIT_PER_DOC
import com.example.data.model.DocumentAskTurn
import com.example.data.model.MAX_ASK_CHAT_TURNS
import com.example.data.model.MAX_PAGES_PER_ASK_REQUEST
import com.example.ui.util.ExternalLinkOpener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryAskBottomSheet(
    state: LibraryAskUiState,
    onUpdateRange: (startPage: Int, endPage: Int) -> Unit,
    onUpdateQuestion: (String) -> Unit,
    onToggleAllowGeneralKnowledge: (Boolean) -> Unit,
    onRequestOrSend: () -> Unit,
    onConfirmAndSend: () -> Unit,
    onCancelConfirmation: () -> Unit,
    onSaveAnswerAsNote: (turnId: String) -> Unit,
    onDismiss: () -> Unit
) {
    if (state !is LibraryAskUiState.Active) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val database = remember(context) { MedMasteryDatabase.getInstance(context) }
    val aiService = remember { MedAiService() }

    var startInput by remember(state.document.id) { mutableStateOf(state.startPage.toString()) }
    var endInput by remember(state.document.id) { mutableStateOf(state.endPage.toString()) }
    var hasIndexedSources by remember(state.document.id) { mutableStateOf(false) }
    var retrievalTurns by remember(state.document.id) { mutableStateOf<List<LibraryRetrievalTurn>>(emptyList()) }
    var isRetrievalSending by remember(state.document.id) { mutableStateOf(false) }
    var retrievalError by remember(state.document.id) { mutableStateOf<String?>(null) }
    var retrievalConfirmed by remember(state.document.id) { mutableStateOf(false) }

    LaunchedEffect(state.document.id) {
        hasIndexedSources = try {
            withContext(Dispatchers.IO) { database.sourceChunkDao().countAll() > 0 }
        } catch (_: Exception) {
            false
        }
    }

    LaunchedEffect(state.startPage, state.endPage) {
        val parsedS = startInput.toIntOrNull()
        val parsedE = endInput.toIntOrNull()
        if (parsedS != null && parsedS != state.startPage) {
            startInput = state.startPage.toString()
        }
        if (parsedE != null && parsedE != state.endPage) {
            endInput = state.endPage.toString()
        }
    }

    val parsedStart = startInput.toIntOrNull()
    val parsedEnd = endInput.toIntOrNull()
    val numericRangeValid = parsedStart != null &&
        parsedEnd != null &&
        parsedStart >= 1 &&
        parsedEnd >= parsedStart &&
        parsedEnd <= state.totalDocumentPages

    val effectiveIsSending = state.isSending || isRetrievalSending
    val effectiveErrorMessage = retrievalError ?: state.errorMessage
    val quotaAvailable = state.remainingToday > 0
    val canSendOrConfirm = !effectiveIsSending &&
        numericRangeValid &&
        state.isRangeWithinLimit &&
        quotaAvailable &&
        state.questionDraft.trim().isNotEmpty()

    fun launchRetrievalAsk(fromConfirmation: Boolean) {
        val cleanQuestion = state.questionDraft.trim()
        if (cleanQuestion.isEmpty() || effectiveIsSending) return
        if (fromConfirmation) {
            onCancelConfirmation()
            retrievalConfirmed = true
        }
        isRetrievalSending = true
        retrievalError = null
        scope.launch {
            try {
                val answer = answerQuestionWithIndexedLibrary(
                    database = database,
                    aiService = aiService,
                    question = cleanQuestion,
                    allowWebSearch = state.allowGeneralKnowledge
                )
                if (answer == null) {
                    isRetrievalSending = false
                    if (fromConfirmation) onConfirmAndSend() else onRequestOrSend()
                    return@launch
                }
                val newTurn = LibraryRetrievalTurn(
                    id = "ret_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                    question = cleanQuestion,
                    answer = answer.answerText,
                    modeLabel = answer.modeLabel,
                    sourceUsedSummary = answer.sourceUsedSummary,
                    groundingSources = answer.groundingSources,
                    allowWebSearch = state.allowGeneralKnowledge,
                    usedFallbackModel = answer.usedFallbackModel,
                    provenance = answer.provenance
                )
                retrievalTurns = (retrievalTurns + newTurn).takeLast(MAX_ASK_CHAT_TURNS)
                retrievalConfirmed = true
                onUpdateQuestion("")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                retrievalError = classifySummaryError(e).userMessage
            } finally {
                isRetrievalSending = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("ask_document_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.QuestionAnswer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Ask about this document",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${state.document.title} (${state.totalDocumentPages} ${if (state.totalDocumentPages == 1) "page" else "pages"})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ask_sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close ask sheet"
                    )
                }
            }

            // Page Range Row + Limit Enforcement (max 20 pages, no auto-chunking)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = startInput,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }
                        startInput = digits
                        val s = digits.toIntOrNull()
                        val e = endInput.toIntOrNull() ?: state.endPage
                        if (s != null && s in 1..state.totalDocumentPages) {
                            onUpdateRange(s, maxOf(s, e.coerceAtMost(state.totalDocumentPages)))
                        }
                    },
                    label = { Text("Start p.") },
                    singleLine = true,
                    enabled = !state.isSending,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .bringIntoViewOnFocus()
                        .testTag("ask_start_page_input")
                )
                OutlinedTextField(
                    value = endInput,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }
                        endInput = digits
                        val e = digits.toIntOrNull()
                        val s = (startInput.toIntOrNull() ?: state.startPage).coerceIn(1, state.totalDocumentPages)
                        if (e != null && e in s..state.totalDocumentPages) {
                            onUpdateRange(s, e)
                        }
                    },
                    label = { Text("End p.") },
                    singleLine = true,
                    enabled = !state.isSending,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .bringIntoViewOnFocus()
                        .testTag("ask_end_page_input")
                )
                Surface(
                    color = if (state.isRangeWithinLimit) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "${state.selectedPageCount} / $MAX_PAGES_PER_ASK_REQUEST pp.",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.isRangeWithinLimit) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                    )
                }
            }

            if (!numericRangeValid) {
                Text(
                    text = "Enter a valid page range between 1 and ${state.totalDocumentPages}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else if (state.rangeValidationMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ask_range_limit_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.rangeValidationMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // Switch: Allow general knowledge (off by default)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow general knowledge",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (hasIndexedSources) {
                                if (state.allowGeneralKnowledge) {
                                    "Library first: searches indexed sources first, then web search if not in library."
                                } else {
                                    "Strict library mode: answers from indexed sources with source & page citations, or says \"not in library\"."
                                }
                            } else if (state.allowGeneralKnowledge) {
                                "Includes general medical facts labeled \"From general knowledge, verify\"."
                            } else {
                                "Strict mode: answers only from pages ${state.startPage}-${state.endPage} with [p. X] citations."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = state.allowGeneralKnowledge,
                        onCheckedChange = onToggleAllowGeneralKnowledge,
                        enabled = !effectiveIsSending,
                        modifier = Modifier.testTag("ask_allow_general_knowledge_switch")
                    )
                }
            }

            // Daily Limit Banner / Remaining Counter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Remaining today for this document: ${state.remainingToday} / $DAILY_ASK_REQUEST_LIMIT_PER_DOC",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (quotaAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("ask_remaining_today_label")
                )
                Text(
                    text = "Chat memory: ${state.turns.size}/$MAX_ASK_CHAT_TURNS turns",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!quotaAvailable) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ask_daily_limit_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Daily limit reached ($DAILY_ASK_REQUEST_LIMIT_PER_DOC/$DAILY_ASK_REQUEST_LIMIT_PER_DOC questions used today for this document). Nothing will be sent. Try again tomorrow.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // Error Banner (from failed request or validation)
            effectiveErrorMessage?.let { errMsg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ask_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // In-memory Chat History (last 6 turns only, never saved to Room)
            if (state.turns.isNotEmpty() || retrievalTurns.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = state.turns, key = { it.id }) { turn ->
                        DocumentAskTurnCard(
                            turn = turn,
                            onSaveAsNote = { onSaveAnswerAsNote(turn.id) }
                        )
                    }
                    items(items = retrievalTurns, key = { it.id }) { turn ->
                        LibraryRetrievalTurnCard(
                            turn = turn,
                            onOpenUrl = { url -> ExternalLinkOpener.open(context, url) },
                            onSaveAsNote = {
                                scope.launch {
                                    val saved = saveLibraryRetrievalNoteToRoom(
                                        database = database,
                                        document = state.document,
                                        turn = turn
                                    )
                                    if (saved != null) {
                                        retrievalTurns = retrievalTurns.map { item ->
                                            if (item.id == turn.id) item.copy(isSavedAsNote = true) else item
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // Confirmation Prompt before sending unconfirmed page range
            if (state.awaitingConfirmation) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ask_confirmation_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (hasIndexedSources) {
                                    "This searches your indexed source library first, then sends matching chunks (or web search if enabled) with your question to Google Gemini. Your files are not uploaded. Continue?"
                                } else {
                                    state.confirmationPromptText()
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.testTag("ask_confirmation_prompt")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onCancelConfirmation,
                                enabled = !effectiveIsSending,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ask_cancel_confirm_button")
                            ) {
                                Text("Edit")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    if (hasIndexedSources) {
                                        launchRetrievalAsk(fromConfirmation = true)
                                    } else {
                                        onConfirmAndSend()
                                    }
                                },
                                enabled = canSendOrConfirm,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("ask_confirm_continue_button")
                            ) {
                                Text("Continue")
                            }
                        }
                    }
                }
            }

            // Question Input & Send Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewOnFocus(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.questionDraft,
                    onValueChange = {
                        retrievalError = null
                        onUpdateQuestion(it)
                    },
                    label = { Text("Ask a question about pp. ${state.startPage}-${state.endPage}") },
                    placeholder = { Text("e.g., What is the first-line dose and threshold?") },
                    maxLines = 3,
                    enabled = !effectiveIsSending,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ask_question_input")
                )
                Button(
                    onClick = {
                        if (hasIndexedSources && (retrievalConfirmed || !state.needsRangeConfirmation)) {
                            launchRetrievalAsk(fromConfirmation = false)
                        } else {
                            onRequestOrSend()
                        }
                    },
                    enabled = canSendOrConfirm && !state.awaitingConfirmation,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ask_send_button")
                ) {
                    if (effectiveIsSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Ask Gemini",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentAskTurnCard(
    turn: DocumentAskTurn,
    onSaveAsNote: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ask_turn_${turn.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "You (pp. ${turn.startPage}-${turn.endPage})",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (turn.allowGeneralKnowledge) "Pages + general knowledge" else "Pages only",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = turn.question,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )

            HorizontalDivider()

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = ASK_ANSWER_PROVENANCE_NOTICE,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            SelectionContainer {
                Text(
                    text = turn.answer,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onSaveAsNote,
                    enabled = !turn.isSavedAsNote,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ask_save_note_${turn.id}")
                ) {
                    Icon(
                        imageVector = if (turn.isSavedAsNote) Icons.Default.BookmarkAdded else Icons.Default.NoteAdd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (turn.isSavedAsNote) "Saved as note" else "Save answer as note")
                }
            }
        }
    }
}

@Composable
private fun LibraryRetrievalTurnCard(
    turn: LibraryRetrievalTurn,
    onOpenUrl: (String) -> Unit,
    onSaveAsNote: () -> Unit
) {
    val isFallback = turn.usedFallbackModel ||
        turn.provenance?.usedFallbackModel == true ||
        turn.modeLabel.contains("Fallback Model", ignoreCase = true)
    val effectiveSources = if (isFallback) emptyList() else turn.groundingSources
    val isGrounded = !isFallback && effectiveSources.isNotEmpty()
    val groundingLabel = when {
        isFallback -> EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED.label
        effectiveSources.isEmpty() -> "Not grounded: verify before relying."
        effectiveSources.size == 1 -> "Grounded: 1 source"
        else -> "Grounded: ${effectiveSources.size} sources"
    }
    val provenanceBadge = turn.provenance?.provenanceLabel ?: when {
        isFallback -> EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED.label
        turn.modeLabel.contains("Indexed Library", ignoreCase = true) &&
            effectiveSources.any { it.contains("http", ignoreCase = true) } ->
            EvidenceProvenanceStatus.LIBRARY_AND_GOOGLE_SEARCH.label
        turn.modeLabel.contains("Indexed Library", ignoreCase = true) ->
            EvidenceProvenanceStatus.LIBRARY_SOURCES_RETRIEVED.label
        effectiveSources.isNotEmpty() ->
            EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED.label
        else -> EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED.label
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ask_retrieval_turn_${turn.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "You (Source Library)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = turn.modeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = turn.question,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )

            HorizontalDivider()

            Surface(
                color = if (isGrounded) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                },
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ask_retrieval_grounding_${turn.id}")
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = provenanceBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isGrounded) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                        modifier = Modifier.testTag("ask_retrieval_provenance_${turn.id}")
                    )
                    Text(
                        text = groundingLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isGrounded) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                    Text(
                        text = turn.sourceUsedSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isGrounded) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                    effectiveSources.forEach { srcLine ->
                        val urlPart = srcLine.substringAfter(" — ", "")
                            .takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                        Text(
                            text = "• $srcLine",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (urlPart != null) {
                            TextButton(
                                onClick = { onOpenUrl(urlPart) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Open Source")
                            }
                        }
                    }
                }
            }

            turn.provenance?.let { prov ->
                ExpandableEvidenceDetailsCard(
                    provenance = prov,
                    testTagPrefix = "ask_retrieval_${turn.id}"
                )
            }

            SelectionContainer {
                Text(
                    text = turn.answer,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onSaveAsNote,
                    enabled = !turn.isSavedAsNote,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ask_retrieval_save_note_${turn.id}")
                ) {
                    Icon(
                        imageVector = if (turn.isSavedAsNote) Icons.Default.BookmarkAdded else Icons.Default.NoteAdd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (turn.isSavedAsNote) "Saved as note" else "Save answer as note")
                }
            }
        }
    }
}
