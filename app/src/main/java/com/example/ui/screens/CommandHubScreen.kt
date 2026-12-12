package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RuleFolder
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.local.AnkiCardEntity
import com.example.data.local.ImportedKnowledgeRemovalRecord
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SeedNotebookData
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.ExamTrack
import com.example.data.model.ResourceHubCatalog
import com.example.data.model.SearchIndexRebuildState
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectTrack
import com.example.data.model.formatLibrarySize
import com.example.ui.CloudSyncState
import com.example.ui.theme.SlateNavy
import com.google.firebase.FirebaseApp
import java.util.UUID

@Composable
fun CommandHubScreen(
    selectedExamTrack: ExamTrack,
    plannerState: StudyPlannerState,
    readResourceCount: Int,
    notes: List<NotebookNoteEntity>,
    vignettes: List<VignetteEntity>,
    attempts: List<VignetteAttemptEntity>,
    wrongAnswerCount: Int,
    ankiCards: List<AnkiCardEntity>,
    userDisplayName: String,
    userEmail: String,
    cloudSyncState: CloudSyncState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onSelectExamTrack: (ExamTrack) -> Unit,
    onOpenSubjectQBank: (SubjectTrack) -> Unit,
    onNavigateNotebooks: () -> Unit,
    onNavigateTutor: () -> Unit,
    onNavigateAnki: () -> Unit,
    onNavigatePlanner: () -> Unit,
    onNavigateResources: () -> Unit,
    onNavigateWrongAnswers: () -> Unit,
    onNavigateProgress: () -> Unit,
    libraryDocumentCount: Int,
    libraryTotalBytes: Long,
    onNavigateLibrary: () -> Unit,
    onNavigateSearch: () -> Unit = {},
    removeImportedKnowledgeState: RemoveImportedKnowledgeDialogState = RemoveImportedKnowledgeDialogState.Closed,
    lastImportedRemoval: ImportedKnowledgeRemovalRecord? = null,
    onOpenRemoveImportedKnowledge: () -> Unit = {},
    onConfirmRemoveImportedKnowledge: () -> Unit = {},
    onDismissRemoveImportedKnowledge: () -> Unit = {},
    searchIndexRebuildState: SearchIndexRebuildState = SearchIndexRebuildState.Idle,
    onRebuildSearchIndex: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    var expandedDocId by remember { mutableStateOf<String?>(SeedNotebookData.internalGuidelines.firstOrNull()?.id) }

    val attemptsById = remember(attempts) { attempts.associateBy { it.vignetteId } }
    val correctCount = remember(attempts) { attempts.count { it.isCorrect } }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("command_hub_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Command Banner
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = SlateNavy),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.fillMaxWidth().height(190.dp)) {
                        Image(
                            painter = painterResource(id = R.drawable.img_clinical_hero_1796428108157),
                            contentDescription = stringResource(id = R.string.cd_hero_banner),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            SlateNavy.copy(alpha = 0.25f),
                                            SlateNavy.copy(alpha = 0.92f)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                                shape = RoundedCornerShape(50.dp)
                            ) {
                                Text(
                                    text = "ONCOURSE MASTER MERGE · V1",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Med Mastery Pro",
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White
                            )
                            Text(
                                text = "13 Notebooks · 10 Equal-Depth Tracks · ATLS 11th / Harrison's 21st / Ethiopian STG",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCBD5E1)
                            )
                        }
                    }
                }
            }

            // Exam Track Calibration Bar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Exam Calibration Track",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExamTrack.entries.forEach { track ->
                            val selected = track == selectedExamTrack
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectExamTrack(track) },
                                label = { Text(track.label) },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("exam_chip_${track.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // App-Wide Search Shortcut
            item {
                Card(
                    onClick = onNavigateSearch,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("dash_search_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(id = R.string.cd_search),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(id = R.string.search_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Search QBank, notes, library pages, Anki cards & Tutor",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // Quick Stats Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatQuickCard(
                        title = "Notebooks",
                        value = "${SeedNotebookData.notebookSpecs.size}",
                        subtitle = "${notes.size} audited notes",
                        icon = Icons.Default.LibraryBooks,
                        onClick = onNavigateNotebooks,
                        testTag = "dash_notebooks_card",
                        modifier = Modifier.weight(1f)
                    )
                    StatQuickCard(
                        title = "OnCourse QBank",
                        value = "${vignettes.size}",
                        subtitle = "$correctCount/${attempts.size} solved",
                        icon = Icons.Default.Quiz,
                        onClick = { onOpenSubjectQBank(SubjectTrack.INTERNAL_MEDICINE) },
                        testTag = "dash_qbank_card",
                        modifier = Modifier.weight(1f)
                    )
                    StatQuickCard(
                        title = "Anki Two-Track",
                        value = "${ankiCards.size}",
                        subtitle = "${ankiCards.count { it.isMastered }} mastered",
                        icon = Icons.Default.Style,
                        onClick = onNavigateAnki,
                        testTag = "dash_anki_card",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Planner & Resource Hub Quick Access Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatQuickCard(
                        title = "Study Planner",
                        value = plannerState.examTarget.label,
                        subtitle = if (plannerState.reminderEnabled) "Reminder active" else "Weekly goals & dates",
                        icon = Icons.Default.CalendarMonth,
                        onClick = onNavigatePlanner,
                        testTag = "dash_planner_card",
                        modifier = Modifier.weight(1f)
                    )
                    StatQuickCard(
                        title = "Resource Hub",
                        value = "$readResourceCount/${ResourceHubCatalog.items.size}",
                        subtitle = "Guidelines, links & NotebookLM",
                        icon = Icons.Default.BookmarkAdded,
                        onClick = onNavigateResources,
                        testTag = "dash_resources_card",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Wrong Answers & Progress Analytics Row
            item {
                val accPct = if (attempts.isNotEmpty()) (correctCount * 100) / attempts.size else 0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatQuickCard(
                        title = "Wrong answers",
                        value = "$wrongAnswerCount",
                        subtitle = "Error tags, re-do & Anki TSV",
                        icon = Icons.Default.RuleFolder,
                        onClick = onNavigateWrongAnswers,
                        testTag = "dash_wrong_answers_card",
                        modifier = Modifier.weight(1f)
                    )
                    StatQuickCard(
                        title = "Progress",
                        value = if (attempts.isNotEmpty()) "$accPct%" else "—",
                        subtitle = "10-subject accuracy & charts",
                        icon = Icons.Default.BarChart,
                        onClick = onNavigateProgress,
                        testTag = "dash_progress_card",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Phase 3A: My Library Entry Card (On-device PDF / TXT / MD)
            item {
                StatQuickCard(
                    title = "Library",
                    value = "$libraryDocumentCount ${if (libraryDocumentCount == 1) "file" else "files"}",
                    subtitle = "On-device PDF/TXT/MD · ${formatLibrarySize(libraryTotalBytes)}",
                    icon = Icons.Default.FolderOpen,
                    onClick = onNavigateLibrary,
                    testTag = "dash_library_card",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Socratic AI Mentor Shortcut
            item {
                ElevatedCard(
                    onClick = onNavigateTutor,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dash_socratic_tutor_card")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Psychology,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OnCourse Socratic AI Tutor",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Asks \"What is the next best step?\" · Search Grounding + High-Thinking mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Account & Firestore Cloud Sync Status (or Guest Mode banner)
            item {
                AccountCloudSyncCard(
                    userDisplayName = userDisplayName,
                    userEmail = userEmail,
                    cloudSyncState = cloudSyncState,
                    onSignIn = onSignIn,
                    onSignOut = onSignOut
                )
            }

            if (BuildConfig.DEBUG) {
                item {
                    AppCheckDebugTokenCard()
                }
            }

            // 10 Subject Mastery Tracks (Equal Depth Audit)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "10 Subject Mastery Sequence",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Equal Depth",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    SubjectTrack.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { subject ->
                                val subjectVignettes = vignettes.filter { it.subjectTrackId == subject.id }
                                val solved = subjectVignettes.count { attemptsById[it.id]?.isCorrect == true }
                                val progress = if (subjectVignettes.isEmpty()) 0f else solved.toFloat() / subjectVignettes.size
                                SubjectMasteryTile(
                                    subject = subject,
                                    vignetteCount = subjectVignettes.size,
                                    solvedCount = solved,
                                    progress = progress,
                                    onClick = { onOpenSubjectQBank(subject) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Resource Linkage Audit: Internal Guidelines & ERMP Papers
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Internal Guidelines & ERMP Archive",
                        style = MaterialTheme.typography.titleLarge
                    )
                    SeedNotebookData.internalGuidelines.forEach { doc ->
                        val isExpanded = expandedDocId == doc.id
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedDocId = if (isExpanded) null else doc.id }
                                .testTag("internal_doc_${doc.id}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MenuBook,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = doc.category.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Text(
                                            text = doc.title,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null
                                    )
                                }
                                AnimatedVisibility(visible = isExpanded) {
                                    Column(
                                        modifier = Modifier.padding(top = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = doc.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        doc.keyHighlights.forEach { bullet ->
                                            Text(
                                                text = "• $bullet",
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // External Research Tools (Perplexity, Medscape, WHO, EFDA, ACC, FACS)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "External Research & Guideline Portals",
                        style = MaterialTheme.typography.titleLarge
                    )
                    SeedNotebookData.externalResources.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { link ->
                                Card(
                                    onClick = {
                                        try {
                                            uriHandler.openUri(link.url)
                                        } catch (_: Exception) {
                                        }
                                    },
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("external_link_${link.id}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = link.category,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = "Open ${link.title}",
                                                modifier = Modifier.size(15.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = link.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = link.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Subtle utility link at bottom of Command Hub
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    val isRebuildingIndex = searchIndexRebuildState is SearchIndexRebuildState.Rebuilding
                    TextButton(
                        onClick = onRebuildSearchIndex,
                        enabled = !isRebuildingIndex,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rebuild_search_index_button")
                    ) {
                        if (isRebuildingIndex) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isRebuildingIndex) {
                                stringResource(id = R.string.rebuild_search_index_in_progress)
                            } else {
                                stringResource(id = R.string.rebuild_search_index_label)
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    when (searchIndexRebuildState) {
                        is SearchIndexRebuildState.Completed -> {
                            Text(
                                text = stringResource(
                                    id = R.string.rebuild_search_index_done,
                                    searchIndexRebuildState.indexedCount
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("rebuild_search_index_status")
                            )
                        }
                        is SearchIndexRebuildState.Error -> {
                            Text(
                                text = searchIndexRebuildState.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("rebuild_search_index_status")
                            )
                        }
                        else -> Unit
                    }
                    TextButton(
                        onClick = onOpenRemoveImportedKnowledge,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("remove_imported_knowledge_link")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(id = R.string.remove_imported_knowledge_label),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    lastImportedRemoval?.let { last ->
                        val rowWord = if (last.totalRemoved == 1) "row" else "rows"
                        Text(
                            text = "Last removal: ${last.totalRemoved} $rowWord removed (${last.notesRemoved} notes, ${last.cardsRemoved} cards)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("last_imported_removal_caption")
                        )
                    }
                }
            }
        }

        if (removeImportedKnowledgeState !is RemoveImportedKnowledgeDialogState.Closed) {
            RemoveImportedKnowledgeDialog(
                state = removeImportedKnowledgeState,
                onConfirm = onConfirmRemoveImportedKnowledge,
                onDismiss = onDismissRemoveImportedKnowledge
            )
        }
    }
}

@Composable
private fun RemoveImportedKnowledgeDialog(
    state: RemoveImportedKnowledgeDialogState,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        RemoveImportedKnowledgeDialogState.Closed -> Unit
        is RemoveImportedKnowledgeDialogState.Confirm -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(id = R.string.remove_imported_knowledge_label)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(id = R.string.remove_imported_knowledge_confirm_message),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        state.previousRemoval?.let { prev ->
                            val rowWord = if (prev.totalRemoved == 1) "row" else "rows"
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Last removal: ${prev.totalRemoved} $rowWord removed (${prev.notesRemoved} notes, ${prev.cardsRemoved} Anki cards).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .testTag("remove_imported_previous_count")
                                )
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("remove_imported_cancel_button")
                    ) {
                        Text(stringResource(id = R.string.action_cancel))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onConfirm,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("remove_imported_continue_button")
                    ) {
                        Text(stringResource(id = R.string.action_continue))
                    }
                }
            )
        }
        RemoveImportedKnowledgeDialogState.Removing -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Removing imported knowledge") },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Removing imported JSON notes and Anki cards...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                },
                confirmButton = {}
            )
        }
        is RemoveImportedKnowledgeDialogState.Result -> {
            val rec = state.record
            val rowWord = if (rec.totalRemoved == 1) "row" else "rows"
            val scopeText = when {
                !rec.cloudErrorMessage.isNullOrBlank() ->
                    "Removed locally. Cloud sync warning: ${rec.cloudErrorMessage}"
                rec.cloudDeleted ->
                    "Removed from this device and Firestore cloud sync."
                else ->
                    "Removed from this device."
            }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Imported knowledge removed") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${rec.totalRemoved} $rowWord removed (${rec.notesRemoved} notes, ${rec.cardsRemoved} Anki cards).",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.testTag("remove_imported_result_text")
                        )
                        Text(
                            text = scopeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("remove_imported_done_button")
                    ) {
                        Text(stringResource(id = R.string.action_done))
                    }
                }
            )
        }
    }
}

@Composable
private fun StatQuickCard(
    title: String,
    value: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SubjectMasteryTile(
    subject: SubjectTrack,
    vignetteCount: Int,
    solvedCount: Int,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("subject_tile_${subject.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = subject.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Default.School,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = subject.primaryGuideline,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Text(
                text = "$solvedCount/$vignetteCount mastered",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AccountCloudSyncCard(
    userDisplayName: String,
    userEmail: String,
    cloudSyncState: CloudSyncState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    if (cloudSyncState is CloudSyncState.Guest) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("guest_mode_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Guest mode. Sign in to sync across devices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onSignIn,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("guest_sign_in_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Login,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sign in")
                }
            }
        }
        return
    }

    val statusText = when (cloudSyncState) {
        is CloudSyncState.Syncing -> "Syncing Firestore records..."
        is CloudSyncState.Synced -> "Firestore cloud sync active"
        is CloudSyncState.Error -> cloudSyncState.message
        is CloudSyncState.Guest -> ""
    }
    val statusIcon = when (cloudSyncState) {
        is CloudSyncState.Syncing -> Icons.Default.CloudSync
        is CloudSyncState.Synced -> Icons.Default.CloudDone
        is CloudSyncState.Error -> Icons.Default.ErrorOutline
        is CloudSyncState.Guest -> Icons.Default.CloudOff
    }
    val cardColors = if (cloudSyncState is CloudSyncState.Error) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    }

    Card(
        colors = cardColors,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("account_cloud_sync_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = userDisplayName.ifBlank { "Google Account" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (userEmail.isNotBlank()) {
                    Text(
                        text = userEmail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = if (cloudSyncState is CloudSyncState.Error) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cloudSyncState is CloudSyncState.Error) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("sign_out_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = "Sign out",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Sign out")
            }
        }
    }
}

private const val APP_CHECK_DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val APP_CHECK_DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

@Composable
private fun AppCheckDebugTokenCard() {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var debugToken by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_check_debug_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "App Check debug token",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "DEBUG BUILD ONLY · Reads or generates this app's App Check debug secret",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                    )
                }
            }

            SelectionContainer {
                OutlinedTextField(
                    value = debugToken,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = false,
                    maxLines = 3,
                    label = { Text("Debug secret") },
                    placeholder = { Text("Tap \"Get debug token\" to load or generate") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("debug_token_output")
                )
            }

            Text(
                text = "Register this token in Firebase App Check → Apps → Manage debug tokens, then fully close and reopen the app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        try {
                            if (FirebaseApp.getApps(context).isEmpty()) {
                                FirebaseApp.initializeApp(context)
                            }
                            val prefsName = APP_CHECK_DEBUG_STORE_PREFIX + FirebaseApp.getInstance().persistenceKey
                            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                            val existing = prefs.getString(APP_CHECK_DEBUG_SECRET_KEY, null)
                            val token = if (!existing.isNullOrBlank()) {
                                existing
                            } else {
                                UUID.randomUUID().toString().also { generated ->
                                    prefs.edit()
                                        .putString(APP_CHECK_DEBUG_SECRET_KEY, generated)
                                        .commit()
                                }
                            }
                            debugToken = token
                            statusMessage = null
                        } catch (e: Exception) {
                            statusMessage = "Unable to access debug token: ${e.message ?: "unknown error"}"
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("get_debug_token_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Get debug token")
                }

                OutlinedButton(
                    onClick = {
                        if (debugToken.isNotBlank()) {
                            clipboardManager.setText(AnnotatedString(debugToken))
                            statusMessage = "Debug token copied to clipboard."
                        }
                    },
                    enabled = debugToken.isNotBlank(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copy_debug_token_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy")
                }
            }
        }
    }
}
