package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.SubjectTrack
import com.example.data.model.TestSessionEngine
import java.util.Locale

@Composable
fun ProgressScreen(
    vignettes: List<VignetteEntity>,
    attempts: List<VignetteAttemptEntity>,
    wrongAnswerLogs: List<WrongAnswerLogEntity>,
    onDrillSubject: (SubjectTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    val subjectStats = remember(vignettes, attempts, wrongAnswerLogs) {
        TestSessionEngine.computeSubjectProgress(vignettes, attempts, wrongAnswerLogs)
    }
    val weakSubjectsSorted = remember(subjectStats) {
        TestSessionEngine.computeWeakSubjectsSorted(subjectStats)
    }
    val errorBreakdown = remember(wrongAnswerLogs) {
        TestSessionEngine.computeErrorTypeBreakdown(wrongAnswerLogs)
    }

    val totalDone = attempts.size
    val totalCorrect = attempts.count { it.isCorrect }
    val overallAcc = if (totalDone > 0) (totalCorrect * 100f) / totalDone else 0f
    val timedAttempts = attempts.filter { it.timeSpentSeconds > 0 }
    val overallAvgSec = if (timedAttempts.isNotEmpty()) {
        timedAttempts.sumOf { it.timeSpentSeconds }.toFloat() / timedAttempts.size
    } else {
        0f
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val trackBgColor = MaterialTheme.colorScheme.surfaceVariant

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Subject Progress & Error Analytics",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Per-track accuracy, pacing, error patterns, and weakest areas",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Overall Snapshot
            item {
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Questions Done", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = "$totalDone / ${vignettes.size}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Accuracy", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = String.format(Locale.US, "%.0f%%", overallAcc),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = primaryColor
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Avg Time / Wrong Log", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = String.format(Locale.US, "%.1fs · %d missed", overallAvgSec, wrongAnswerLogs.size),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Compose Bar Graph: Accuracy Across All 10 Subjects
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("progress_subject_chart_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Accuracy by Subject (%)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        subjectStats.forEach { stat ->
                            val fraction = (stat.accuracyPercent / 100f).coerceIn(0f, 1f)
                            val barColor = when {
                                stat.attemptedCount == 0 -> trackBgColor
                                stat.accuracyPercent < 55f -> errorColor
                                stat.accuracyPercent >= 75f -> tertiaryColor
                                else -> primaryColor
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stat.subject.shortName,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(64.dp)
                                )
                                Canvas(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(14.dp)
                                ) {
                                    val radius = CornerRadius(6f, 6f)
                                    drawRoundRect(
                                        color = trackBgColor,
                                        topLeft = Offset.Zero,
                                        size = size,
                                        cornerRadius = radius
                                    )
                                    if (stat.attemptedCount > 0) {
                                        val fillWidth = (size.width * fraction).coerceAtLeast(8f)
                                        drawRoundRect(
                                            color = barColor,
                                            topLeft = Offset.Zero,
                                            size = Size(fillWidth, size.height),
                                            cornerRadius = radius
                                        )
                                    }
                                }
                                Text(
                                    text = if (stat.attemptedCount > 0) {
                                        String.format(Locale.US, "%.0f%%", stat.accuracyPercent)
                                    } else {
                                        "—"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(40.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Compose Bar Graph: Error Type Breakdown
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("progress_error_breakdown_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Error Pattern Breakdown (All Subjects)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        val maxCount = (errorBreakdown.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)
                        errorBreakdown.forEach { errStat ->
                            val fraction = errStat.count.toFloat() / maxCount
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = errStat.errorType.tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(128.dp)
                                )
                                Canvas(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(12.dp)
                                ) {
                                    val radius = CornerRadius(6f, 6f)
                                    drawRoundRect(
                                        color = trackBgColor,
                                        topLeft = Offset.Zero,
                                        size = size,
                                        cornerRadius = radius
                                    )
                                    if (errStat.count > 0) {
                                        drawRoundRect(
                                            color = errorColor.copy(alpha = 0.85f),
                                            topLeft = Offset.Zero,
                                            size = Size((size.width * fraction).coerceAtLeast(8f), size.height),
                                            cornerRadius = radius
                                        )
                                    }
                                }
                                Text(
                                    text = "${errStat.count} (${String.format(Locale.US, "%.0f%%", errStat.sharePercent)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.width(64.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Weak-Subject Priority List (sorted lowest accuracy first)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Weakest Subjects First (All 10 Tracks)",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Sorted by lowest accuracy first · Includes questions done, avg time, and wrong-log count",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(weakSubjectsSorted, key = { it.subject.id }) { stat ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("progress_subject_row_${stat.subject.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stat.subject.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Done: ${stat.attemptedCount}/${stat.totalBankCount} · Accuracy: " +
                                    (if (stat.attemptedCount > 0) String.format(Locale.US, "%.0f%%", stat.accuracyPercent) else "—") +
                                    " · Avg: ${String.format(Locale.US, "%.1fs", stat.averageTimeSeconds)} · Wrong log: ${stat.wrongLogCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { onDrillSubject(stat.subject) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("drill_subject_${stat.subject.id}")
                        ) {
                            Text("Drill")
                        }
                    }
                }
            }
        }
    }
}
