package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.VignetteLeafEntity
import com.example.data.model.BATCH_DEFAULT_COUNT
import com.example.data.model.BATCH_GENERATION_DAILY_LIMIT
import com.example.data.model.BATCH_MAX_COUNT
import com.example.data.model.BATCH_MIN_COUNT
import com.example.data.model.BatchGenerationState
import com.example.data.model.BatchRunSummary
import com.example.data.model.SubjectTrack
import com.example.data.model.TopicLeaf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchGeneratorCard(
    topicLeaves: List<TopicLeaf>,
    vignetteLeaves: List<VignetteLeafEntity>,
    batchState: BatchGenerationState,
    remainingToday: Int,
    onStartBatch: (specialtyTrackId: String, count: Int) -> Unit,
    onCancelBatch: () -> Unit,
    onDismissSummary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val specialtyOptions = remember(topicLeaves) {
        topicLeaves.map { it.specialtyTrack }.distinct().sorted()
    }
    var selectedSpecialty by remember(specialtyOptions) {
        mutableStateOf(specialtyOptions.firstOrNull().orEmpty())
    }
    var specialtyMenuExpanded by remember { mutableStateOf(false) }
    var batchCount by remember { mutableIntStateOf(BATCH_DEFAULT_COUNT) }

    val coveredLeafIds = remember(vignetteLeaves) {
        vignetteLeaves.map { it.leafId }.toSet()
    }
    val totalLeaves = topicLeaves.size
    val coveredLeavesCount = remember(topicLeaves, coveredLeafIds) {
        topicLeaves.count { it.leafId in coveredLeafIds }
    }
    val isRunning = batchState is BatchGenerationState.Running

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("batch_generator_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.batch_gen_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.batch_gen_ai_notice),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (batchState is BatchGenerationState.Done || batchState is BatchGenerationState.Error) {
                    IconButton(
                        onClick = onDismissSummary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("batch_summary_dismiss")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.batch_gen_cd_dismiss)
                        )
                    }
                }
            }

            if (totalLeaves > 0) {
                Text(
                    text = stringResource(R.string.batch_gen_coverage, coveredLeavesCount, totalLeaves),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("batch_coverage_label")
                )
            }

            Text(
                text = if (remainingToday > 0) {
                    stringResource(R.string.batch_gen_remaining_today, remainingToday, BATCH_GENERATION_DAILY_LIMIT)
                } else {
                    stringResource(R.string.batch_gen_limit_reached, BATCH_GENERATION_DAILY_LIMIT)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (remainingToday > 0) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.testTag("batch_quota_label")
            )

            if (specialtyOptions.isNotEmpty()) {
                val displaySpecialty = formatSpecialtyLabel(selectedSpecialty)
                ExposedDropdownMenuBox(
                    expanded = specialtyMenuExpanded,
                    onExpandedChange = { if (!isRunning) specialtyMenuExpanded = it }
                ) {
                    OutlinedTextField(
                        value = displaySpecialty,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isRunning,
                        label = { Text(stringResource(R.string.batch_gen_specialty_label)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = specialtyMenuExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                            .testTag("batch_specialty_selector")
                    )
                    ExposedDropdownMenu(
                        expanded = specialtyMenuExpanded,
                        onDismissRequest = { specialtyMenuExpanded = false }
                    ) {
                        specialtyOptions.forEach { trackId ->
                            DropdownMenuItem(
                                text = { Text(formatSpecialtyLabel(trackId)) },
                                onClick = {
                                    selectedSpecialty = trackId
                                    specialtyMenuExpanded = false
                                }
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
                Text(
                    text = stringResource(R.string.batch_gen_count_label, batchCount),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("batch_count_label")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { if (batchCount > BATCH_MIN_COUNT) batchCount-- },
                        enabled = !isRunning && batchCount > BATCH_MIN_COUNT,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("batch_count_decrease")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription = stringResource(R.string.batch_gen_cd_decrease_count)
                        )
                    }
                    IconButton(
                        onClick = { if (batchCount < BATCH_MAX_COUNT) batchCount++ },
                        enabled = !isRunning && batchCount < BATCH_MAX_COUNT,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("batch_count_increase")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.batch_gen_cd_increase_count)
                        )
                    }
                }
            }

            if (isRunning) {
                val running = batchState as BatchGenerationState.Running
                val progress = if (running.total > 0) {
                    running.current.toFloat() / running.total.toFloat()
                } else {
                    0f
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.batch_gen_progress, running.current, running.total) +
                            " · ${running.currentLeafName}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("batch_progress_label")
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = onCancelBatch,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("batch_cancel_button")
                    ) {
                        Text(stringResource(R.string.batch_gen_cancel))
                    }
                }
            } else {
                Button(
                    onClick = {
                        if (selectedSpecialty.isNotEmpty()) {
                            onStartBatch(selectedSpecialty, batchCount)
                        }
                    },
                    enabled = selectedSpecialty.isNotEmpty() && remainingToday > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("batch_generate_button")
                ) {
                    Text(stringResource(R.string.batch_gen_button))
                }
            }

            when (batchState) {
                is BatchGenerationState.Done -> BatchSummaryBlock(summary = batchState.summary)
                is BatchGenerationState.Error -> {
                    Text(
                        text = batchState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("batch_error_message")
                    )
                    batchState.summary?.let { BatchSummaryBlock(summary = it) }
                }
                is BatchGenerationState.Running -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = stringResource(R.string.batch_gen_ai_notice),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                BatchGenerationState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun BatchSummaryBlock(summary: BatchRunSummary) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("batch_summary_block")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.batch_gen_summary_line,
                    summary.savedCount,
                    summary.rejectedCount,
                    summary.leavesCovered
                ),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            if (summary.savedCount > 0 || summary.provenanceSummary.isNotEmpty() || summary.fallbackCount > 0) {
                val breakdownText = if (summary.provenanceSummary.isNotEmpty()) {
                    "Provenance: ${summary.provenanceSummary.joinToString(" · ")}"
                } else {
                    "Provenance: ${summary.groundedItemCount} Google Search grounded · ${summary.fallbackCount} fallback"
                }
                Text(
                    text = breakdownText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (summary.fallbackCount > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.testTag("batch_provenance_summary")
                )
            }
            if (!summary.stoppedReason.isNullOrBlank()) {
                Text(
                    text = summary.stoppedReason,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (summary.rejectedItems.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.batch_gen_rejected_header, summary.rejectedItems.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
                summary.rejectedItems.forEach { item ->
                    Text(
                        text = "• ${item.leafId} (#${item.itemIndex}): ${item.reason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

private fun formatSpecialtyLabel(trackId: String): String {
    val display = SubjectTrack.entries.firstOrNull { it.id == trackId }?.displayName
    return if (display != null) "$display ($trackId)" else trackId
}
