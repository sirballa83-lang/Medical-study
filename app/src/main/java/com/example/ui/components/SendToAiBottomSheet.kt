package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SendToAiDispatchResult
import com.example.data.local.SendToAiUiState
import com.example.data.model.SEND_TO_AI_CLOSING_INSTRUCTION
import com.example.data.model.SEND_TO_AI_MAX_CHARS
import com.example.data.model.SEND_TO_AI_PRIVACY_WARNING
import com.example.data.model.SendToAiPayloadBuilder
import com.example.data.model.SendToAiTemplate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendToAiBottomSheet(
    state: SendToAiUiState,
    onSelectTemplate: (SendToAiTemplate) -> Unit,
    onUpdateCustomQuestion: (String) -> Unit,
    onUpdatePreviewText: (String) -> Unit,
    onRequestCopy: () -> SendToAiDispatchResult,
    onRequestShare: () -> SendToAiDispatchResult,
    onConfirmPrivacyAndContinue: () -> SendToAiDispatchResult?,
    onCancelPrivacyConfirmation: () -> Unit,
    onDismiss: () -> Unit
) {
    if (state !is SendToAiUiState.Active) return

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun handleDispatchResult(result: SendToAiDispatchResult?) {
        when (result) {
            is SendToAiDispatchResult.ReadyToCopy -> {
                clipboard.setText(AnnotatedString(result.plainText))
                Toast.makeText(context, "Copied text to clipboard", Toast.LENGTH_SHORT).show()
            }
            is SendToAiDispatchResult.ReadyToShare -> {
                val shareIntent = SendToAiPayloadBuilder.buildPlainTextShareIntent(result.plainText)
                val chooser = Intent.createChooser(shareIntent, "Send to AI")
                try {
                    context.startActivity(chooser)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "No app available to handle plain text sharing", Toast.LENGTH_SHORT).show()
                }
            }
            is SendToAiDispatchResult.BlockedOverLimit,
            SendToAiDispatchResult.NeedsPrivacyConfirmation,
            null -> Unit
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("send_to_ai_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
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
                        imageVector = Icons.Default.Send,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Send to AI",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = state.sourceRequest.contentTitle,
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
                        .testTag("send_to_ai_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Send to AI"
                    )
                }
            }

            // Template chooser
            Text(
                text = "Prompt template",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SendToAiTemplate.entries.forEach { template ->
                    FilterChip(
                        selected = state.selectedTemplate == template,
                        onClick = { onSelectTemplate(template) },
                        label = { Text(template.label) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("send_to_ai_template_${template.name.lowercase()}")
                    )
                }
            }

            // Question box
            OutlinedTextField(
                value = state.customQuestion,
                onValueChange = onUpdateCustomQuestion,
                label = {
                    Text(
                        if (state.selectedTemplate == SendToAiTemplate.FREE_QUESTION) {
                            "Your question"
                        } else {
                            "Optional question or focus"
                        }
                    )
                },
                placeholder = {
                    Text(
                        if (state.selectedTemplate == SendToAiTemplate.FREE_QUESTION) {
                            "Type the question you want to ask your AI app..."
                        } else {
                            "Add extra context or leave blank to use template..."
                        }
                    )
                },
                minLines = 1,
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewOnFocus()
                    .testTag("send_to_ai_question_input")
            )

            // Editable full preview + character counter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Editable full text preview",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${state.characterCount} / $SEND_TO_AI_MAX_CHARS characters",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.isOverLimit) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.testTag("send_to_ai_char_counter")
                )
            }

            OutlinedTextField(
                value = state.previewText,
                onValueChange = onUpdatePreviewText,
                isError = state.isOverLimit,
                minLines = 6,
                maxLines = 11,
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewOnFocus()
                    .testTag("send_to_ai_preview_input")
            )

            // Fixed closing instruction note
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Closing instruction: $SEND_TO_AI_CLOSING_INSTRUCTION",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("send_to_ai_closing_instruction")
                )
            }

            // Over-limit warning banner
            if (state.isOverLimit) {
                val excess = state.characterCount - SEND_TO_AI_MAX_CHARS
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("send_to_ai_over_limit_warning")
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
                            text = "Text is $excess characters over the $SEND_TO_AI_MAX_CHARS-character limit. Shorten the preview above before copying or sharing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // First Copy/Share in session privacy confirmation card
            if (state.pendingPrivacyAction != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("send_to_ai_privacy_card")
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
                                imageVector = Icons.Default.PrivacyTip,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = SEND_TO_AI_PRIVACY_WARNING,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.testTag("send_to_ai_privacy_warning_text")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onCancelPrivacyConfirmation,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Cancel")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    handleDispatchResult(onConfirmPrivacyAndContinue())
                                },
                                enabled = state.canExecuteAction,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("send_to_ai_privacy_continue_button")
                            ) {
                                Text("Continue")
                            }
                        }
                    }
                }
            }

            // Copy & Share... action buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { handleDispatchResult(onRequestCopy()) },
                    enabled = state.canExecuteAction,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("send_to_ai_copy_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy")
                }

                Button(
                    onClick = { handleDispatchResult(onRequestShare()) },
                    enabled = state.canExecuteAction,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("send_to_ai_share_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share...")
                }
            }
        }
    }
}
