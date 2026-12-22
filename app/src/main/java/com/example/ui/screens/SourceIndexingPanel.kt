package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.SourceChunkSearchHit
import com.example.data.local.SourceIndexer
import com.example.data.local.SourceIndexingJobState
import com.example.data.local.SourceIndexingStatus
import com.example.data.local.SourceIndexingStatusStore
import com.example.data.local.SourceIndexingWorkManager

@Composable
fun SourceIndexingPanel(
    modifier: Modifier = Modifier,
    databaseOverride: MedMasteryDatabase? = null
) {
    val context = LocalContext.current
    val database = remember(context, databaseOverride) {
        databaseOverride ?: MedMasteryDatabase.getInstance(context)
    }
    val indexer = remember(context, database) {
        SourceIndexer.create(context, database)
    }
    val statusStore = remember(context) { SourceIndexingStatusStore(context) }
    val jobState by SourceIndexingWorkManager.observeJobState(context)
        .collectAsStateWithLifecycle(initialValue = SourceIndexingJobState())

    var query by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<SourceChunkSearchHit>>(emptyList()) }
    val detailNotes = remember(jobState.isFinished, jobState.isFailed, jobState.isRunning) {
        statusStore.getAllRecords().values
            .filter {
                it.skippedEntries.isNotEmpty() ||
                    it.status == SourceIndexingStatus.NOT_SEARCHABLE ||
                    it.status == SourceIndexingStatus.FAILED
            }
            .mapNotNull { rec -> rec.message.takeIf { it.isNotBlank() } }
            .distinct()
    }

    LaunchedEffect(query, jobState.isFinished) {
        val trimmed = query.trim()
        searchHits = if (trimmed.length >= 2) {
            indexer.search(trimmed)
        } else {
            emptyList()
        }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("source_indexing_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.ManageSearch,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Page Search Index",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (jobState.isRunning) {
                    OutlinedButton(
                        onClick = { SourceIndexingWorkManager.cancelIndexing(context) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("source_indexing_cancel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cancel,
                            contentDescription = "Cancel indexing",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancel")
                    }
                } else {
                    Button(
                        onClick = { SourceIndexingWorkManager.enqueueIndexAll(context) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("source_indexing_start_button")
                    ) {
                        Text("Index sources")
                    }
                }
            }

            if (jobState.isRunning) {
                if (jobState.totalPages > 0) {
                    LinearProgressIndicator(
                        progress = {
                            (jobState.currentPage.toFloat() / jobState.totalPages.toFloat())
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("source_indexing_progress_bar")
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("source_indexing_progress_bar")
                    )
                }
            }

            if (jobState.statusMessage.isNotBlank()) {
                Text(
                    text = jobState.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("source_indexing_status_text")
                )
            }

            if (detailNotes.isNotEmpty() && !jobState.isRunning) {
                detailNotes.forEachIndexed { idx, note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("source_indexing_detail_$idx")
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search indexed source pages") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("source_indexing_search_input")
            )

            searchHits.forEach { hit ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("source_indexing_hit_${hit.chunkId}")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${hit.sourceName} · Page ${hit.pageNumber}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = hit.text,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
