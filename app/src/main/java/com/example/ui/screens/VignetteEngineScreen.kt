package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RuleFolder
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StrikethroughS
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.example.R
import com.example.data.local.AiVerificationKeys
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCitationAuditEntity
import com.example.data.local.VignetteEntity
import com.example.data.local.VignetteLeafEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BatchGenerationState
import com.example.data.model.BlockMode
import com.example.data.model.ExamTrack
import com.example.data.model.LabUnitSystem
import com.example.data.model.QBANK_PROGRESS_TARGET
import com.example.data.model.QBankSourceFilter
import com.example.data.model.QuestionBatchImportReport
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.StudyMode
import com.example.data.model.SubjectTrack
import com.example.data.model.TestBlockResults
import com.example.data.model.TestBlockTimerState
import com.example.data.model.TimerOption
import com.example.data.model.TopicLeaf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.text.NumberFormat
import java.util.Locale
import com.example.ui.AiTaskState
import com.example.ui.components.AiContentVerificationBar
import com.example.ui.components.BatchGeneratorCard
import com.example.ui.components.ErrorTypeTaggerCard
import com.example.ui.components.LabReferenceSheet
import com.example.ui.components.MarkVignetteVerifiedDialog
import com.example.ui.components.OnCourseExplanationPanel
import com.example.ui.components.QuestionBatchImportReportDialog
import com.example.ui.components.VignetteGovernanceBanner
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.state.QBankSummaryStats
import com.example.ui.state.VignetteUiState

@Composable
fun VignetteEngineScreen(
    vignettes: List<VignetteEntity>,
    attempts: List<VignetteAttemptEntity>,
    wrongAnswerLogs: List<WrongAnswerLogEntity>,
    verifiedKeys: Set<String>,
    selectedSubject: SubjectTrack?,
    selectedExamTrack: ExamTrack,
    generatorState: AiTaskState,
    activeBlockState: ActiveTestBlockState?,
    resumableTestBlock: ActiveTestBlockState?,
    lastSubmittedResults: TestBlockResults?,
    blockLaunchMessage: String?,
    onSelectSubject: (SubjectTrack?) -> Unit,
    onSelectOption: (VignetteEntity, String) -> Unit,
    onToggleVerified: (key: String, verified: Boolean) -> Unit,
    onGenerateVignette: (topic: String, subject: SubjectTrack, useHighThinking: Boolean) -> Unit,
    onClearGeneratorBanner: () -> Unit,
    onStartTestBlock: (SubjectTrack?, QBankSourceFilter, Int, BlockMode, TimerOption) -> Unit,
    onResumeSavedBlock: (ActiveTestBlockState) -> Unit,
    onDiscardSavedBlock: (String) -> Unit,
    onSelectOptionInBlock: (VignetteEntity, String) -> Unit,
    onToggleFlagInBlock: (String) -> Unit,
    onGoToBlockQuestion: (Int) -> Unit,
    onTickBlockTimer: () -> Unit,
    onPersistBlockNow: () -> Unit,
    onPauseActiveBlock: () -> Unit,
    onSubmitActiveBlock: () -> Unit,
    onDismissBlockResults: () -> Unit,
    onTagWrongAnswer: (vignetteId: String, errorType: String, note: String) -> Unit,
    onNavigateWrongAnswers: () -> Unit,
    onNavigateProgress: () -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    onNavigateSearch: () -> Unit = {},
    targetVignetteId: String? = null,
    onTargetVignetteHandled: () -> Unit = {},
    caseDetailsById: Map<String, VignetteCaseDetailEntity> = emptyMap(),
    citationAuditsById: Map<String, VignetteCitationAuditEntity> = emptyMap(),
    questionImportBusy: Boolean = false,
    questionImportReport: QuestionBatchImportReport? = null,
    onImportQuestionJsonUri: ((Uri) -> Unit)? = null,
    onDismissQuestionImportReport: () -> Unit = {},
    onMarkVignetteClinicianVerified: ((String, String) -> Unit)? = null,
    labUnitSystem: LabUnitSystem = LabUnitSystem.CONVENTIONAL,
    onSelectLabUnitSystem: (LabUnitSystem) -> Unit = {},
    topicLeaves: List<TopicLeaf> = emptyList(),
    vignetteLeaves: List<VignetteLeafEntity> = emptyList(),
    batchGenerationState: BatchGenerationState = BatchGenerationState.Idle,
    batchRemainingToday: Int = 0,
    onStartBatchGeneration: ((String, Int) -> Unit)? = null,
    onCancelBatchGeneration: () -> Unit = {},
    onDismissBatchGenerationState: () -> Unit = {},
    activeBlockTimerState: StateFlow<TestBlockTimerState>? = null,
    pagedVignettes: Flow<PagingData<VignetteEntity>>? = null,
    qbankSummaryStats: QBankSummaryStats? = null,
    attemptsByVignetteId: Map<String, VignetteAttemptEntity>? = null,
    wrongLogsByVignetteId: Map<String, WrongAnswerLogEntity>? = null,
    qbankSearchQuery: String? = null,
    qbankSourceFilter: QBankSourceFilter? = null,
    onQBankSearchQueryChange: ((String) -> Unit)? = null,
    onQBankSourceFilterChange: ((QBankSourceFilter) -> Unit)? = null,
    onResetQBankFilters: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val vignettesById = remember(vignettes) { vignettes.associateBy { it.id } }

    if (activeBlockState != null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            ActiveTestBlockView(
                blockState = activeBlockState,
                vignettesById = vignettesById,
                wrongAnswerLogs = wrongAnswerLogs,
                verifiedKeys = verifiedKeys,
                onSelectOption = onSelectOptionInBlock,
                onToggleFlag = onToggleFlagInBlock,
                onGoToQuestion = onGoToBlockQuestion,
                onTickTimer = onTickBlockTimer,
                onPersistBlockNow = onPersistBlockNow,
                onSubmitBlock = onSubmitActiveBlock,
                onPauseAndExitBlock = onPauseActiveBlock,
                onTagWrongAnswer = onTagWrongAnswer,
                onToggleVerified = onToggleVerified,
                onNavigateSearch = onNavigateSearch,
                labUnitSystem = labUnitSystem,
                onSelectLabUnitSystem = onSelectLabUnitSystem,
                timerStateFlow = activeBlockTimerState
            )
        }
        return
    }

    if (lastSubmittedResults != null) {
        TestResultsScreen(
            results = lastSubmittedResults,
            wrongAnswerLogs = wrongAnswerLogs,
            onTagWrongAnswer = onTagWrongAnswer,
            onDone = onDismissBlockResults,
            onSendToAi = onSendToAi,
            modifier = modifier
        )
        return
    }

    var showGenerator by remember { mutableStateOf(false) }
    var showBatchGenerator by remember { mutableStateOf(false) }
    var showTestSetup by remember { mutableStateOf(true) }
    var topicInput by remember { mutableStateOf("") }
    var useHighThinking by remember { mutableStateOf(false) }
    var localSearchQuery by remember { mutableStateOf("") }
    var localSourceFilter by remember { mutableStateOf(QBankSourceFilter.ALL) }
    var visibleLimit by remember { mutableIntStateOf(30) }
    var verifyTargetVignette by remember { mutableStateOf<VignetteEntity?>(null) }
    var showLabSheet by remember { mutableStateOf(false) }
    var localLabUnitSystem by remember(labUnitSystem) { mutableStateOf(labUnitSystem) }
    val jsonPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportQuestionJsonUri?.invoke(uri)
        }
    }

    val usePaging = pagedVignettes != null
    val effectiveSearchQuery = qbankSearchQuery ?: localSearchQuery
    val effectiveSourceFilter = qbankSourceFilter ?: localSourceFilter
    val updateSearchQuery: (String) -> Unit = onQBankSearchQueryChange ?: { localSearchQuery = it }
    val updateSourceFilter: (QBankSourceFilter) -> Unit = onQBankSourceFilterChange ?: { localSourceFilter = it }
    val resetFilters: () -> Unit = onResetQBankFilters ?: {
        onSelectSubject(null)
        localSourceFilter = QBankSourceFilter.ALL
        localSearchQuery = ""
    }

    val lazyPagingItems = pagedVignettes?.collectAsLazyPagingItems()

    LaunchedEffect(selectedSubject, effectiveSearchQuery, effectiveSourceFilter) {
        visibleLimit = 30
    }

    val fallbackSubjectCounts = remember(usePaging, vignettes) {
        if (usePaging) emptyMap() else vignettes.groupingBy { it.subjectTrackId }.eachCount()
    }
    val fallbackSourceCounts = remember(usePaging, vignettes) {
        if (usePaging) {
            emptyMap()
        } else {
            QBankSourceFilter.entries.associateWith { src ->
                vignettes.count { src.matches(it.id) }
            }
        }
    }
    val totalDbCount = qbankSummaryStats?.totalCount ?: vignettes.size
    val subjectCounts = qbankSummaryStats?.subjectCounts ?: fallbackSubjectCounts
    val sourceCounts = qbankSummaryStats?.sourceCounts ?: fallbackSourceCounts

    val fallbackFilteredVignettes = remember(usePaging, vignettes, selectedSubject, effectiveSearchQuery, effectiveSourceFilter) {
        if (usePaging) {
            emptyList()
        } else {
            val query = effectiveSearchQuery.trim().lowercase()
            vignettes.filter { v ->
                val matchesSubject = selectedSubject == null || v.subjectTrackId == selectedSubject.id
                val matchesSource = effectiveSourceFilter.matches(v.id)
                val matchesQuery = query.isEmpty() ||
                    v.title.lowercase().contains(query) ||
                    v.clinicalVignette.lowercase().contains(query) ||
                    v.examTracksCsv.lowercase().contains(query) ||
                    v.id.lowercase().contains(query)
                matchesSubject && matchesSource && matchesQuery
            }
        }
    }
    val fallbackVisibleVignettes = remember(fallbackFilteredVignettes, visibleLimit) {
        fallbackFilteredVignettes.take(visibleLimit)
    }
    val listState = rememberLazyListState()
    val attemptsMap = attemptsByVignetteId ?: remember(attempts) { attempts.associateBy { it.vignetteId } }
    val wrongLogsMap = wrongLogsByVignetteId ?: remember(wrongAnswerLogs) { wrongAnswerLogs.associateBy { it.vignetteId } }
    val hasActiveFilters by remember(selectedSubject, effectiveSourceFilter, effectiveSearchQuery) {
        derivedStateOf {
            selectedSubject != null || effectiveSourceFilter != QBankSourceFilter.ALL || effectiveSearchQuery.isNotBlank()
        }
    }
    val filteredCount = qbankSummaryStats?.filteredCount ?: fallbackFilteredVignettes.size
    val solvedCount = qbankSummaryStats?.filteredAttemptedCount ?: remember(fallbackFilteredVignettes, attemptsMap) {
        fallbackFilteredVignettes.count { attemptsMap.containsKey(it.id) }
    }
    val displayedCount = lazyPagingItems?.itemCount ?: fallbackVisibleVignettes.size

    LaunchedEffect(targetVignetteId, fallbackFilteredVignettes, lazyPagingItems?.itemCount, resumableTestBlock) {
        val targetId = targetVignetteId ?: return@LaunchedEffect
        val headerCount = 7 + (if (resumableTestBlock != null) 1 else 0)
        if (usePaging && lazyPagingItems != null) {
            val loadedIdx = lazyPagingItems.itemSnapshotList.items.indexOfFirst { it.id == targetId }
            if (loadedIdx >= 0) {
                listState.scrollToItem(headerCount + loadedIdx)
                onTargetVignetteHandled()
            } else if (hasActiveFilters) {
                resetFilters()
            } else if (lazyPagingItems.loadState.refresh is LoadState.NotLoading &&
                lazyPagingItems.loadState.append.endOfPaginationReached
            ) {
                onTargetVignetteHandled()
            }
            return@LaunchedEffect
        }
        val idx = fallbackFilteredVignettes.indexOfFirst { it.id == targetId }
        if (idx < 0) {
            if (vignettes.any { it.id == targetId }) {
                resetFilters()
            } else {
                onTargetVignetteHandled()
            }
            return@LaunchedEffect
        }
        if (idx >= visibleLimit) {
            visibleLimit = idx + 10
            return@LaunchedEffect
        }
        listState.scrollToItem(headerCount + idx)
        onTargetVignetteHandled()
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
                .testTag("qbank_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "qbank_header", contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val numberFormat = remember { NumberFormat.getIntegerInstance(Locale.US) }
                            val totalFormatted = remember(totalDbCount) { numberFormat.format(totalDbCount) }
                            val targetFormatted = remember { numberFormat.format(QBANK_PROGRESS_TARGET) }
                            Text(
                                text = "OnCourse 5-Phase QBank",
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(
                                text = "Calibrated for ${selectedExamTrack.label} · 3rd-Order Clinical Reasoning",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(id = R.string.qbank_total_count_label, totalFormatted),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("qbank_db_total_label")
                                )
                                Text(
                                    text = stringResource(
                                        id = R.string.qbank_target_progress_label,
                                        totalFormatted,
                                        targetFormatted
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("qbank_target_label")
                                )
                            }
                        }
                        IconButton(
                            onClick = onNavigateSearch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("qbank_top_search_button")
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Search")
                        }
                        OutlinedButton(
                            onClick = {
                                onClearGeneratorBanner()
                                showGenerator = !showGenerator
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_vignette_generator")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("AI Case")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showTestSetup = !showTestSetup },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_test_setup_button")
                        ) {
                            Text(if (showTestSetup) "Hide Test Setup" else "Test Mode Setup")
                        }
                        if (onStartBatchGeneration != null) {
                            OutlinedButton(
                                onClick = { showBatchGenerator = !showBatchGenerator },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("toggle_batch_generator_button")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.batch_gen_button))
                            }
                        }
                        OutlinedButton(
                            onClick = { showLabSheet = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("qbank_labs_button")
                        ) {
                            Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${stringResource(R.string.qbank_labs_button)} · ${localLabUnitSystem.shortLabel}")
                        }
                        OutlinedButton(
                            onClick = onNavigateWrongAnswers,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("qbank_wrong_answers_shortcut")
                        ) {
                            Icon(Icons.Default.RuleFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Missed (${wrongAnswerLogs.size})")
                        }
                        OutlinedButton(
                            onClick = onNavigateProgress,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("qbank_progress_shortcut")
                        ) {
                            Icon(Icons.Default.BarChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Progress")
                        }
                    }

                    if (onImportQuestionJsonUri != null) {
                        OutlinedButton(
                            onClick = { jsonPickerLauncher.launch(arrayOf("application/json", "*/*")) },
                            enabled = !questionImportBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("qbank_import_json_button")
                        ) {
                            if (questionImportBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.qbank_importing_json_button))
                            } else {
                                Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.qbank_import_json_button))
                            }
                        }
                    }
                }
            }

            // Resume Unfinished Test/Practice Block Banner
            if (resumableTestBlock != null) {
                item(key = "qbank_resume_block", contentType = "banner") {
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("resume_block_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Unfinished ${resumableTestBlock.mode.label} Block",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Question ${resumableTestBlock.currentIndex + 1} of ${resumableTestBlock.questionIds.size} · " +
                                    "${resumableTestBlock.selectedOptions.size} answered · ${resumableTestBlock.sourceFilter.label}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onResumeSavedBlock(resumableTestBlock) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("resume_block_button")
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Resume block")
                                }
                                OutlinedButton(
                                    onClick = { onDiscardSavedBlock(resumableTestBlock.id) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("discard_block_button")
                                ) {
                                    Text("Discard")
                                }
                            }
                        }
                    }
                }
            }

            // Test / Practice Mode Setup Card
            item(key = "qbank_test_setup", contentType = "setup") {
                AnimatedVisibility(visible = showTestSetup) {
                    TestModeSetupCard(
                        vignettes = vignettes,
                        initialSubject = selectedSubject,
                        launchMessage = blockLaunchMessage,
                        onStartBlock = onStartTestBlock
                    )
                }
            }

            // AI 3rd-Order Vignette Generator Drawer
            item(key = "qbank_ai_generator", contentType = "generator") {
                AnimatedVisibility(visible = showGenerator) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .bringIntoViewOnFocus()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Synthesize 5-Phase OnCourse Vignette",
                                style = MaterialTheme.typography.titleMedium
                            )
                            OutlinedTextField(
                                value = topicInput,
                                onValueChange = { topicInput = it },
                                label = { Text("Clinical topic or drug/guideline focus") },
                                placeholder = { Text("e.g., Post-ROSC normothermia, Neonatal PGE1, Severe Malaria STG 2021") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_vignette_topic_input")
                            )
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
                                    Icon(Icons.Default.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column {
                                        Text("High Thinking Mode", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "Gemini 4 Carbon · ThinkingLevel.HIGH",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = useHighThinking,
                                    onCheckedChange = { useHighThinking = it },
                                    modifier = Modifier.testTag("vignette_high_thinking_switch")
                                )
                            }
                            val targetSubject = selectedSubject ?: SubjectTrack.INTERNAL_MEDICINE
                            Button(
                                onClick = {
                                    onGenerateVignette(topicInput, targetSubject, useHighThinking)
                                },
                                enabled = generatorState !is AiTaskState.Loading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("generate_vignette_submit")
                            ) {
                                if (generatorState is AiTaskState.Loading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(generatorState.label)
                                } else {
                                    Text("Generate ${targetSubject.shortName} Vignette (${selectedExamTrack.badge})")
                                }
                            }
                            when (generatorState) {
                                is AiTaskState.Success -> Text(
                                    text = generatorState.message,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                is AiTaskState.Error -> Text(
                                    text = generatorState.message,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                else -> Unit
                            }
                        }
                    }
                }
            }

            // Generate batch section (topic_tree.json + vignette_leaf)
            item(key = "qbank_batch_generator", contentType = "generator") {
                AnimatedVisibility(visible = showBatchGenerator && onStartBatchGeneration != null) {
                    BatchGeneratorCard(
                        topicLeaves = topicLeaves,
                        vignetteLeaves = vignetteLeaves,
                        batchState = batchGenerationState,
                        remainingToday = batchRemainingToday,
                        onStartBatch = { trackId, count ->
                            onStartBatchGeneration?.invoke(trackId, count)
                        },
                        onCancelBatch = onCancelBatchGeneration,
                        onDismissSummary = onDismissBatchGenerationState
                    )
                }
            }

            // Search + Exam Source Chips
            item(key = "qbank_search_sources", contentType = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = effectiveSearchQuery,
                        onValueChange = updateSearchQuery,
                        placeholder = { Text("Search topic, drug, ERMP year, or symptom...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (effectiveSearchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { updateSearchQuery("") },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus()
                            .testTag("qbank_search_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QBankSourceFilter.entries.forEach { src ->
                            val chipName = if (src == QBankSourceFilter.ALL) "All Sources" else src.label
                            val srcCount = sourceCounts[src] ?: 0
                            FilterChip(
                                selected = effectiveSourceFilter == src,
                                onClick = { updateSourceFilter(src) },
                                label = { Text("$chipName ($srcCount)") },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("qbank_source_${src.tagKey}")
                            )
                        }
                    }
                }
            }

            // 10 Subject Track Filter Chips with Counts
            item(key = "qbank_subject_chips", contentType = "filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedSubject == null,
                        onClick = { onSelectSubject(null) },
                        label = { Text("All Tracks ($totalDbCount)") },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("qbank_filter_all")
                    )
                    SubjectTrack.entries.forEach { subject ->
                        val trackTotal = subjectCounts[subject.id] ?: 0
                        FilterChip(
                            selected = selectedSubject == subject,
                            onClick = { onSelectSubject(subject) },
                            label = { Text("${subject.shortName} ($trackTotal)") },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("qbank_filter_${subject.id}")
                        )
                    }
                }
            }

            // Active filter count bar
            item(key = "qbank_filter_summary", contentType = "summary") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Showing $displayedCount of $filteredCount cases · $solvedCount attempted",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("qbank_filter_count_label")
                    )
                    if (hasActiveFilters) {
                        TextButton(
                            onClick = resetFilters,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Reset")
                        }
                    }
                }
            }

            if (usePaging && lazyPagingItems != null) {
                val refreshState = lazyPagingItems.loadState.refresh
                if (refreshState is LoadState.Loading && lazyPagingItems.itemCount == 0) {
                    item(key = "qbank_paging_refresh_loading", contentType = "paging_status") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (refreshState is LoadState.Error && lazyPagingItems.itemCount == 0) {
                    item(key = "qbank_paging_refresh_error", contentType = "paging_status") {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Could not load QBank cases", style = MaterialTheme.typography.titleSmall)
                                OutlinedButton(
                                    onClick = { lazyPagingItems.retry() },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                } else if (lazyPagingItems.itemCount == 0 && refreshState is LoadState.NotLoading) {
                    item(key = "qbank_empty_state", contentType = "empty") {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("No vignettes match current filters", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Try clearing your search or switching exam source chips.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(
                        count = lazyPagingItems.itemCount,
                        key = lazyPagingItems.itemKey { it.id },
                        contentType = lazyPagingItems.itemContentType { "vignette_card" }
                    ) { index ->
                        val vignette = lazyPagingItems[index] ?: return@items
                        val verifyKey = AiVerificationKeys.vignette(vignette.id)
                        OnCourseVignetteCard(
                            vignette = vignette,
                            attempt = attemptsMap[vignette.id],
                            wrongLog = wrongLogsMap[vignette.id],
                            detail = caseDetailsById[vignette.id],
                            citationAudit = citationAuditsById[vignette.id],
                            isVerified = verifyKey in verifiedKeys,
                            onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
                            onMarkClinicianVerifiedClick = if (onMarkVignetteClinicianVerified != null) {
                                { verifyTargetVignette = vignette }
                            } else {
                                null
                            },
                            onSelectOption = { opt -> onSelectOption(vignette, opt) },
                            onTagWrongAnswer = onTagWrongAnswer
                        )
                    }

                    when (lazyPagingItems.loadState.append) {
                        is LoadState.Loading -> {
                            item(key = "qbank_paging_append_loading", contentType = "paging_status") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                        is LoadState.Error -> {
                            item(key = "qbank_paging_append_error", contentType = "paging_status") {
                                OutlinedButton(
                                    onClick = { lazyPagingItems.retry() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Text("Failed to load more — Retry")
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            } else if (fallbackVisibleVignettes.isEmpty()) {
                item(key = "qbank_empty_state", contentType = "empty") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("No vignettes match current filters", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Try clearing your search or switching exam source chips.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = fallbackVisibleVignettes,
                    key = { it.id },
                    contentType = { "vignette_card" }
                ) { vignette ->
                    val verifyKey = AiVerificationKeys.vignette(vignette.id)
                    OnCourseVignetteCard(
                        vignette = vignette,
                        attempt = attemptsMap[vignette.id],
                        wrongLog = wrongLogsMap[vignette.id],
                        detail = caseDetailsById[vignette.id],
                        citationAudit = citationAuditsById[vignette.id],
                        isVerified = verifyKey in verifiedKeys,
                        onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
                        onMarkClinicianVerifiedClick = if (onMarkVignetteClinicianVerified != null) {
                            { verifyTargetVignette = vignette }
                        } else {
                            null
                        },
                        onSelectOption = { opt -> onSelectOption(vignette, opt) },
                        onTagWrongAnswer = onTagWrongAnswer
                    )
                }

                if (fallbackVisibleVignettes.size < fallbackFilteredVignettes.size) {
                    item(key = "qbank_load_more_footer", contentType = "paging_status") {
                        val remaining = fallbackFilteredVignettes.size - fallbackVisibleVignettes.size
                        OutlinedButton(
                            onClick = { visibleLimit += 30 },
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("qbank_load_more")
                        ) {
                            Text("Load ${minOf(30, remaining)} More ($remaining remaining)")
                        }
                    }
                }
            }
        }
    }

    if (questionImportReport != null) {
        QuestionBatchImportReportDialog(
            report = questionImportReport,
            onDismiss = onDismissQuestionImportReport
        )
    }

    val pendingVerify = verifyTargetVignette
    if (pendingVerify != null && onMarkVignetteClinicianVerified != null) {
        MarkVignetteVerifiedDialog(
            vignetteTitle = pendingVerify.title,
            onDismiss = { verifyTargetVignette = null },
            onConfirm = { verifiedBy ->
                onMarkVignetteClinicianVerified(pendingVerify.id, verifiedBy)
                verifyTargetVignette = null
            }
        )
    }

    if (showLabSheet) {
        LabReferenceSheet(
            unitSystem = localLabUnitSystem,
            onSelectUnitSystem = { next ->
                localLabUnitSystem = next
                onSelectLabUnitSystem(next)
            },
            onDismiss = { showLabSheet = false }
        )
    }
}

@Composable
private fun OnCourseVignetteCard(
    vignette: VignetteEntity,
    attempt: VignetteAttemptEntity?,
    wrongLog: WrongAnswerLogEntity?,
    detail: VignetteCaseDetailEntity?,
    citationAudit: VignetteCitationAuditEntity?,
    isVerified: Boolean,
    onToggleVerified: (Boolean) -> Unit,
    onMarkClinicianVerifiedClick: (() -> Unit)?,
    onSelectOption: (String) -> Unit,
    onTagWrongAnswer: (vignetteId: String, errorType: String, note: String) -> Unit
) {
    val options = remember(vignette) {
        listOf(
            "A" to vignette.optionA,
            "B" to vignette.optionB,
            "C" to vignette.optionC,
            "D" to vignette.optionD,
            "E" to vignette.optionE
        ).filter { it.second.isNotBlank() }
    }
    val selectedOptionIndex = remember(attempt, options) {
        attempt?.let { a -> options.indexOfFirst { it.first == a.selectedOption }.takeIf { it >= 0 } }
    }
    var uiState by remember(vignette.id) {
        mutableStateOf(
            VignetteUiState.initialForQuestion(
                mode = StudyMode.PRACTICE,
                selectedOptionIndex = selectedOptionIndex,
                isSubmitted = false
            )
        )
    }
    LaunchedEffect(selectedOptionIndex) {
        if (selectedOptionIndex != null) {
            uiState = uiState.selectOption(selectedOptionIndex, StudyMode.PRACTICE, isSubmitted = false)
        }
    }
    var hideSkippedTagger by remember(vignette.id) { mutableStateOf(false) }
    var struckLetters by remember(vignette.id) { mutableStateOf<Set<String>>(emptySet()) }
    val answered = attempt != null
    val effectiveSelectedLetter = attempt?.selectedOption
        ?: uiState.selectedOptionIndex?.let { options.getOrNull(it)?.first }
    val isOptionsRevealed = uiState.optionsRevealed || answered
    val isOptionLocked = uiState.isOptionLocked || answered
    val showRationale = uiState.showRationale || answered
    val subjectName = SubjectTrack.entries.find { it.id == vignette.subjectTrackId }?.displayName ?: vignette.subjectTrackId

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header badges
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
                            text = subjectName.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    ConfidenceBadge(tag = vignette.confidenceTag)
                }
                Text(
                    text = vignette.examTracksCsv,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (detail != null || citationAudit != null) {
                VignetteGovernanceBanner(
                    vignetteId = vignette.id,
                    detail = detail,
                    citationAudit = citationAudit,
                    onMarkVerifiedClick = { onMarkClinicianVerifiedClick?.invoke() }
                )
            }

            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = vignette.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag("vignette_title_${vignette.id}")
                    )
                    if (vignette.isAiGenerated) {
                        AiContentVerificationBar(
                            isVerified = isVerified,
                            onToggleVerified = onToggleVerified,
                            switchTestTag = "verify_vignette_${vignette.id}"
                        )
                    }
                    Text(
                        text = vignette.clinicalVignette,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag("vignette_stem_${vignette.id}")
                    )
                }
            }

            // PHASE 1: PROBE (Socratic Hint before options)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lightbulb,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Phase 1 · Probe (Socratic Cue)",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        TextButton(
                            onClick = { uiState = uiState.toggleSocraticProbe(StudyMode.PRACTICE) },
                            modifier = Modifier.testTag("probe_toggle_${vignette.id}")
                        ) {
                            Text(if (uiState.socraticProbeVisible) "Hide Hint" else "Show Hint")
                        }
                    }
                    AnimatedVisibility(visible = uiState.socraticProbeVisible) {
                        SelectionContainer {
                            Text(
                                text = vignette.phase1ProbeHint,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }

            // OPTIONS A-E (Anti-spoiler gate until "Initialize Logic Matrix" is tapped; locked once answered)
            if (!isOptionsRevealed) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.qbank_anti_spoiler_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { uiState = uiState.revealOptions() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("init_logic_matrix_${vignette.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.qbank_initialize_logic_matrix))
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEachIndexed { idx, (letter, text) ->
                        val isSelected = effectiveSelectedLetter == letter
                        val isCorrect = vignette.correctOption == letter
                        val isStruck = letter in struckLetters

                        val borderColor = when {
                            showRationale && isCorrect -> MaterialTheme.colorScheme.tertiary
                            showRationale && isSelected && !isCorrect -> MaterialTheme.colorScheme.error
                            isStruck -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        }
                        val containerColor = when {
                            showRationale && isCorrect -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                            showRationale && isSelected && !isCorrect -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            isStruck -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            else -> MaterialTheme.colorScheme.surface
                        }

                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = containerColor,
                            border = BorderStroke(if (showRationale && (isCorrect || isSelected)) 1.5.dp else 1.dp, borderColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clickable(enabled = !isOptionLocked) {
                                            if (!isOptionLocked) {
                                                if (isStruck) struckLetters = struckLetters - letter
                                                uiState = uiState.selectOption(idx, StudyMode.PRACTICE)
                                                onSelectOption(letter)
                                            }
                                        }
                                        .testTag("vignette_${vignette.id}_opt_$letter")
                                        .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)
                                        .alpha(if (isStruck && !isSelected) 0.5f else 1f),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "$letter.",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        textDecoration = if (isStruck && !isSelected) TextDecoration.LineThrough else TextDecoration.None
                                    )
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        textDecoration = if (isStruck && !isSelected) TextDecoration.LineThrough else TextDecoration.None,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (showRationale && isCorrect) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Correct option",
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else if (showRationale && isSelected && !isCorrect) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = "Incorrect selection",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (!isOptionLocked) {
                                    IconButton(
                                        onClick = {
                                            struckLetters = if (isStruck) struckLetters - letter else struckLetters + letter
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("vignette_${vignette.id}_strike_$letter")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.StrikethroughS,
                                            contentDescription = stringResource(
                                                if (isStruck) R.string.qbank_unstrike_option_cd else R.string.qbank_strike_option_cd,
                                                letter
                                            ),
                                            tint = if (isStruck) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // PHASES 2-5 (Revealed after attempting an option) + Wrong-Answer Error Tagger
            AnimatedVisibility(visible = showRationale) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (attempt != null && !attempt.isCorrect && !hideSkippedTagger) {
                        ErrorTypeTaggerCard(
                            vignetteId = vignette.id,
                            existingLog = wrongLog,
                            onSaveTagAndNote = onTagWrongAnswer,
                            onSkip = { hideSkippedTagger = true }
                        )
                    }
                    OnCourseExplanationPanel(
                        vignette = vignette,
                        optionCount = options.size
                    )
                }
            }
        }
    }
}
