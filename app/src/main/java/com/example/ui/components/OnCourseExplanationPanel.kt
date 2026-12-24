package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.ErrorType

@Composable
fun OnCourseExplanationPanel(
    vignette: VignetteEntity,
    optionCount: Int,
    modifier: Modifier = Modifier
) {
    var showSimilarFollowup by remember(vignette.id) { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HorizontalDivider()

        // PHASE 2: SOLVE (Deductive Reasoning Chain)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Phase 2 · Solve (Deductive Reasoning Chain — Correct: ${vignette.correctOption})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = vignette.phase2DeductiveChain,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        // PHASE 3: AUDIT (Distractor Analysis for EVERY option)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Phase 3 · Audit (Confusion Clarification — All $optionCount Options)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                vignette.phase3DistractorAudit.split(";;").filter { it.contains("||") }.forEach { row ->
                    val parts = row.split("||", limit = 2)
                    val optLetter = parts[0].trim()
                    val explanation = parts.getOrElse(1) { "" }
                    val isRight = optLetter == vignette.correctOption
                    Surface(
                        color = if (isRight) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        },
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "$optLetter: $explanation",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        }

        // PHASE 4: REVISION TABLE & ETHIOPIAN STG VS INTERNATIONAL
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Phase 4 · Revision Matrix & Protocol Audit",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                vignette.phase4RevisionRows.split(";;").filter { it.contains("||") }.forEach { row ->
                    val cols = row.split("||")
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = cols.getOrElse(0) { "" },
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = "Intl: ${cols.getOrElse(1) { "" }}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Local/Pearl: ${cols.getOrElse(2) { "" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Ethiopian STG / Ethiopian legal reference (verify current law) vs International: ${vignette.ethiopianVsInternational}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // PHASE 5: SYNAPSES & SIMILAR CONCEPT
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Hub,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "Phase 5 · Synapses & Transfer",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                SelectionContainer {
                    Text(
                        text = vignette.phase5SynapseLink,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(
                    onClick = { showSimilarFollowup = !showSimilarFollowup },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(if (showSimilarFollowup) "Hide Similar Concept" else "Test Similar Concept Follow-up")
                }
                if (showSimilarFollowup) {
                    SelectionContainer {
                        Text(
                            text = vignette.similarConceptFollowup,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ErrorTypeTaggerCard(
    vignetteId: String,
    existingLog: WrongAnswerLogEntity?,
    onSaveTagAndNote: (vignetteId: String, errorType: String, note: String) -> Unit,
    onSkip: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedType by remember(vignetteId, existingLog?.errorType) {
        mutableStateOf(existingLog?.errorType.orEmpty())
    }
    var noteText by remember(vignetteId, existingLog?.note) {
        mutableStateOf(existingLog?.note.orEmpty())
    }
    var savedFeedback by remember(vignetteId) { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .testTag("error_tagger_$vignetteId")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.EditNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tag Why You Missed This",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "One-tap error classification helps build your weak-spot breakdown.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        onSaveTagAndNote(vignetteId, "", noteText)
                        selectedType = ""
                        savedFeedback = true
                        onSkip()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("error_tag_skip_$vignetteId")
                ) {
                    Text("Skip")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ErrorType.entries.forEach { err ->
                    val isSelected = selectedType == err.name
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedType = err.name
                            onSaveTagAndNote(vignetteId, err.name, noteText)
                            savedFeedback = true
                        },
                        label = { Text(err.tag, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("error_chip_${err.name.lowercase()}_$vignetteId")
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewOnFocus(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = {
                        noteText = it
                        savedFeedback = false
                    },
                    label = { Text("Optional one-line takeaway note") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("error_note_input_$vignetteId")
                )
                OutlinedButton(
                    onClick = {
                        onSaveTagAndNote(vignetteId, selectedType, noteText)
                        savedFeedback = true
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("error_note_save_$vignetteId")
                ) {
                    Text("Save")
                }
            }

            if (savedFeedback) {
                val activeLabel = ErrorType.fromStored(selectedType)?.tag ?: "Skipped tag"
                Text(
                    text = "Saved to Wrong-Answer Log ($activeLabel).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
