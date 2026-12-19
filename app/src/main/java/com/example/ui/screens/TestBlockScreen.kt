package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.OutlinedFlag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.StrikethroughS
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.example.R
import com.example.data.local.AiVerificationKeys
import com.example.data.local.VignetteEntity
import com.example.data.local.WrongAnswerLogEntity
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.BlockMode
import com.example.data.model.ErrorType
import com.example.data.model.LabUnitSystem
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.SubjectTrack
import com.example.data.model.TestBlockResults
import com.example.data.model.TestResultItem
import com.example.data.model.TestSessionEngine
import com.example.data.model.TimerOption
import com.example.ui.components.AiContentVerificationBar
import com.example.ui.components.ErrorTypeTaggerCard
import com.example.ui.components.HighlightableStemText
import com.example.ui.components.LabReferenceSheet
import com.example.ui.components.OnCourseExplanationPanel
import com.example.ui.state.VignetteUiState
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun TestModeSetupCard(
    vignettes: List<VignetteEntity>,
    initialSubject: SubjectTrack?,
    launchMessage: String?,
    onStartBlock: (
        subject: SubjectTrack?,
        source: QBankSourceFilter,
        count: Int,
        mode: BlockMode,
        timerOption: TimerOption
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var blockSubject by remember(initialSubject) { mutableStateOf(initialSubject) }
    var blockSource by remember { mutableStateOf(QBankSourceFilter.ALL) }
    var questionCount by remember { mutableIntStateOf(10) }
    var blockMode by remember { mutableStateOf(BlockMode.TEST) }
    var timerOption by remember { mutableStateOf(TimerOption.SEC_60) }

    val matchingCount = remember(vignettes, blockSubject, blockSource) {
        vignettes.count { v ->
            val subOk = blockSubject == null || v.subjectTrackId == blockSubject!!.id
            val srcOk = blockSource.matches(v.id)
            subOk && srcOk
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("test_mode_setup_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Quiz,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Test & Practice Block Setup",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "$matchingCount matching questions available · Shuffled choices",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Subject selector
            Text("Subject", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = blockSubject == null,
                    onClick = { blockSubject = null },
                    label = { Text("All") },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("setup_subject_all")
                )
                SubjectTrack.entries.forEach { subj ->
                    FilterChip(
                        selected = blockSubject == subj,
                        onClick = { blockSubject = subj },
                        label = { Text(subj.shortName) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("setup_subject_${subj.id}")
                    )
                }
            }

            // Source selector
            Text("Source", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QBankSourceFilter.entries.forEach { src ->
                    FilterChip(
                        selected = blockSource == src,
                        onClick = { blockSource = src },
                        label = { Text(src.label) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("setup_source_${src.tagKey}")
                    )
                }
            }

            // Question count & Mode
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Questions", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(10, 20, 40).forEach { count ->
                            FilterChip(
                                selected = questionCount == count,
                                onClick = { questionCount = count },
                                label = { Text("$count") },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("setup_count_$count")
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Mode", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BlockMode.entries.forEach { m ->
                            FilterChip(
                                selected = blockMode == m,
                                onClick = { blockMode = m },
                                label = { Text(m.label) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("setup_mode_${m.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // Timer selector
            Text("Timer per question", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TimerOption.entries.forEach { opt ->
                    FilterChip(
                        selected = timerOption == opt,
                        onClick = { timerOption = opt },
                        label = { Text(opt.label) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("setup_timer_${opt.secondsPerQuestion}")
                    )
                }
            }

            if (!launchMessage.isNullOrBlank()) {
                Text(
                    text = launchMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Button(
                onClick = {
                    onStartBlock(blockSubject, blockSource, questionCount, blockMode, timerOption)
                },
                enabled = matchingCount > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("start_block_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                val actualCount = minOf(questionCount, matchingCount)
                Text("Start ${blockMode.label} Block ($actualCount Q · ${timerOption.label})")
            }
        }
    }
}

@Composable
fun ActiveTestBlockView(
    blockState: ActiveTestBlockState,
    vignettesById: Map<String, VignetteEntity>,
    wrongAnswerLogs: List<WrongAnswerLogEntity>,
    verifiedKeys: Set<String>,
    onSelectOption: (VignetteEntity, String) -> Unit,
    onToggleFlag: (String) -> Unit,
    onGoToQuestion: (Int) -> Unit,
    onTickTimer: () -> Unit,
    onPersistBlockNow: () -> Unit,
    onSubmitBlock: () -> Unit,
    onPauseAndExitBlock: () -> Unit,
    onTagWrongAnswer: (vignetteId: String, errorType: String, note: String) -> Unit,
    onToggleVerified: (key: String, verified: Boolean) -> Unit,
    onNavigateSearch: () -> Unit = {},
    labUnitSystem: LabUnitSystem = LabUnitSystem.CONVENTIONAL,
    onSelectLabUnitSystem: (LabUnitSystem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showReviewSheet by remember { mutableStateOf(false) }
    var showLabSheet by remember { mutableStateOf(false) }
    var localLabUnitSystem by remember(labUnitSystem) { mutableStateOf(labUnitSystem) }
    var highlightMode by remember(blockState.id) { mutableStateOf(false) }
    var highlightsByQuestionId by remember(blockState.id) { mutableStateOf<Map<String, Set<Int>>>(emptyMap()) }
    var struckByQuestionId by remember(blockState.id) { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var hideSkippedErrorTagger by remember(blockState.currentIndex, blockState.currentQuestionId()) { mutableStateOf(false) }

    BackHandler {
        onPersistBlockNow()
        onPauseAndExitBlock()
    }

    DisposableEffect(blockState.id) {
        onDispose { onPersistBlockNow() }
    }

    // 1-second timer ticker (tracks elapsed time & countdown timeout when enabled)
    LaunchedEffect(blockState.id, blockState.isSubmitted) {
        while (!blockState.isSubmitted) {
            delay(1000L)
            onTickTimer()
        }
    }

    val currentQId = blockState.currentQuestionId()
    val currentVignette = currentQId?.let { vignettesById[it] }
    if (currentVignette == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Loading block question...", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = onPauseAndExitBlock) {
                    Text("Back to QBank")
                }
            }
        }
        return
    }

    val shuffledOptions = remember(currentVignette.id, blockState.shuffledOrders[currentVignette.id]) {
        TestSessionEngine.displayOptionsFor(currentVignette, blockState.shuffledOrders[currentVignette.id])
    }
    val selectedOriginalOpt = blockState.selectedOptions[currentVignette.id]
    val hasSelection = !selectedOriginalOpt.isNullOrBlank() && selectedOriginalOpt != TestSessionEngine.UNANSWERED_OPTION
    val initialSelectedIdx = remember(currentVignette.id, selectedOriginalOpt, shuffledOptions) {
        selectedOriginalOpt
            ?.takeIf { it.isNotBlank() && it != TestSessionEngine.UNANSWERED_OPTION }
            ?.let { sel -> shuffledOptions.indexOfFirst { it.originalLetter == sel }.takeIf { it >= 0 } }
    }
    var uiState by remember(blockState.id, blockState.currentIndex, currentVignette.id) {
        mutableStateOf(
            VignetteUiState.initialForQuestion(
                mode = blockState.mode,
                selectedOptionIndex = initialSelectedIdx,
                isSubmitted = blockState.isSubmitted
            )
        )
    }
    LaunchedEffect(initialSelectedIdx, blockState.isSubmitted) {
        uiState = when {
            blockState.isSubmitted -> {
                val base = if (initialSelectedIdx != null && uiState.selectedOptionIndex != initialSelectedIdx) {
                    uiState.copy(selectedOptionIndex = initialSelectedIdx)
                } else {
                    uiState
                }
                base.withBlockSubmitted(blockState.mode)
            }
            initialSelectedIdx != null -> {
                uiState.selectOption(initialSelectedIdx, blockState.mode, isSubmitted = false)
            }
            else -> uiState
        }
    }
    val effectiveSelectedOriginal = selectedOriginalOpt
        ?.takeIf { it.isNotBlank() && it != TestSessionEngine.UNANSWERED_OPTION }
        ?: uiState.selectedOptionIndex?.let { shuffledOptions.getOrNull(it)?.originalLetter }
    val isOptionsRevealed = uiState.optionsRevealed || hasSelection || blockState.isSubmitted
    val isOptionLocked = uiState.isOptionLocked || blockState.isSubmitted
    val isFlagged = currentVignette.id in blockState.flaggedIds
    val revealAnswerAndExplanation = uiState.showRationale || TestSessionEngine.shouldShowExplanationAndAnswer(
        mode = blockState.mode,
        isSubmitted = blockState.isSubmitted,
        hasSelectionForQuestion = hasSelection
    )
    val showProbeCard = blockState.mode != BlockMode.TEST || blockState.isSubmitted
    val existingWrongLog = remember(wrongAnswerLogs, currentVignette.id) {
        wrongAnswerLogs.firstOrNull { it.vignetteId == currentVignette.id }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 840.dp)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top HUD: Progress, Timer, Flag, Review, Submit
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${blockState.mode.label} · Q ${blockState.currentIndex + 1} / ${blockState.questionIds.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("active_block_progress")
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (blockState.isTimerEnabled()) {
                            val urgent = blockState.remainingSecondsOnCurrent <= 10
                            Surface(
                                color = if (urgent) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.testTag("active_block_timer")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Timer,
                                        contentDescription = "Remaining seconds",
                                        modifier = Modifier.size(15.dp),
                                        tint = if (urgent) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                    Text(
                                        text = "${blockState.remainingSecondsOnCurrent}s",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (urgent) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = onNavigateSearch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("test_block_top_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(id = R.string.cd_search)
                            )
                        }

                        IconButton(
                            onClick = { onToggleFlag(currentVignette.id) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("flag_question_button")
                        ) {
                            Icon(
                                imageVector = if (isFlagged) Icons.Default.Flag else Icons.Default.OutlinedFlag,
                                contentDescription = if (isFlagged) "Unmark for review" else "Mark for review",
                                tint = if (isFlagged) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        OutlinedButton(
                            onClick = { showReviewSheet = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("open_block_review_button")
                        ) {
                            Text("Review (${blockState.flaggedIds.size})")
                        }
                    }
                }

                val progress = (blockState.currentIndex + 1).toFloat() / blockState.questionIds.size.coerceAtLeast(1)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Scrollable Question Body (reset to top on Next/Prev question)
        val questionBodyScrollState = rememberScrollState()
        LaunchedEffect(blockState.currentIndex, currentVignette.id) {
            questionBodyScrollState.scrollTo(0)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(questionBodyScrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val subjectName = SubjectTrack.entries.find { it.id == currentVignette.subjectTrackId }?.displayName
                ?: currentVignette.subjectTrackId
            val sourceLabel = QBankSourceFilter.fromVignetteId(currentVignette.id).label

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = "$subjectName · $sourceLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        if (isFlagged) {
                            Text(
                                text = "FLAGGED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    val currentHighlights = highlightsByQuestionId[currentVignette.id].orEmpty()
                    val currentStruck = struckByQuestionId[currentVignette.id].orEmpty()

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SelectionContainer {
                            Text(text = currentVignette.title, style = MaterialTheme.typography.titleMedium)
                        }

                        if (currentVignette.isAiGenerated) {
                            val vKey = AiVerificationKeys.vignette(currentVignette.id)
                            AiContentVerificationBar(
                                isVerified = vKey in verifiedKeys,
                                onToggleVerified = { onToggleVerified(vKey, it) },
                                switchTestTag = "verify_block_vignette_${currentVignette.id}"
                            )
                        }

                        HighlightableStemText(
                            stem = currentVignette.clinicalVignette,
                            highlightMode = highlightMode,
                            highlightedIndices = currentHighlights,
                            onToggleHighlight = { idx ->
                                val nextSet = if (idx in currentHighlights) currentHighlights - idx else currentHighlights + idx
                                highlightsByQuestionId = highlightsByQuestionId + (currentVignette.id to nextSet)
                            },
                            clauseTagPrefix = "block_stem_clause",
                            modifier = Modifier.testTag("block_stem_text")
                        )
                    }

                    // Socratic Probe hint: visible on demand in Practice, visible before options in Probe, hidden in Test until submit
                    if (showProbeCard) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("block_probe_card")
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
                                        Text("Phase 1 · Probe", style = MaterialTheme.typography.titleSmall)
                                    }
                                    TextButton(
                                        onClick = {
                                            uiState = uiState.toggleSocraticProbe(blockState.mode, blockState.isSubmitted)
                                        },
                                        modifier = Modifier.testTag("block_probe_toggle")
                                    ) {
                                        Text(if (uiState.socraticProbeVisible) "Hide Hint" else "Show Hint")
                                    }
                                }
                                AnimatedVisibility(visible = uiState.socraticProbeVisible) {
                                    SelectionContainer {
                                        Text(
                                            text = currentVignette.phase1ProbeHint,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier
                                                .padding(top = 4.dp)
                                                .testTag("block_probe_hint_text")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Shuffled options (hidden behind Initialize Logic Matrix until tapped; locked in Practice/Probe once chosen)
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
                                        .testTag("block_init_logic_matrix")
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
                        val currentStruckForOpts = struckByQuestionId[currentVignette.id].orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            shuffledOptions.forEachIndexed { idx, opt ->
                                val isSelected = effectiveSelectedOriginal == opt.originalLetter
                                val isCorrect = currentVignette.correctOption.equals(opt.originalLetter, ignoreCase = true)
                                val isStruck = opt.originalLetter in currentStruckForOpts

                                val borderColor = when {
                                    revealAnswerAndExplanation && isCorrect -> MaterialTheme.colorScheme.tertiary
                                    revealAnswerAndExplanation && isSelected && !isCorrect -> MaterialTheme.colorScheme.error
                                    !revealAnswerAndExplanation && isSelected -> MaterialTheme.colorScheme.primary
                                    isStruck -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                }
                                val containerColor = when {
                                    revealAnswerAndExplanation && isCorrect ->
                                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                                    revealAnswerAndExplanation && isSelected && !isCorrect ->
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                                    !revealAnswerAndExplanation && isSelected ->
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    isStruck ->
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.surface
                                }

                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = containerColor,
                                    border = BorderStroke(if (isSelected || (revealAnswerAndExplanation && isCorrect)) 1.5.dp else 1.dp, borderColor),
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
                                                        // Selecting an option automatically clears its strike-through
                                                        if (isStruck) {
                                                            struckByQuestionId = struckByQuestionId + (currentVignette.id to (currentStruckForOpts - opt.originalLetter))
                                                        }
                                                        uiState = uiState.selectOption(idx, blockState.mode, blockState.isSubmitted)
                                                        onSelectOption(currentVignette, opt.originalLetter)
                                                    }
                                                }
                                                .testTag("block_option_${opt.displayLetter}")
                                                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)
                                                .alpha(if (isStruck && !isSelected) 0.5f else 1f),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = "${opt.displayLetter}.",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                textDecoration = if (isStruck && !isSelected) TextDecoration.LineThrough else TextDecoration.None
                                            )
                                            Text(
                                                text = opt.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                textDecoration = if (isStruck && !isSelected) TextDecoration.LineThrough else TextDecoration.None,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (revealAnswerAndExplanation && isCorrect) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Correct option",
                                                    tint = MaterialTheme.colorScheme.tertiary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            } else if (revealAnswerAndExplanation && isSelected && !isCorrect) {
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
                                                    val next = if (isStruck) {
                                                        currentStruckForOpts - opt.originalLetter
                                                    } else {
                                                        currentStruckForOpts + opt.originalLetter
                                                    }
                                                    struckByQuestionId = struckByQuestionId + (currentVignette.id to next)
                                                },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("block_strike_${opt.displayLetter}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.StrikethroughS,
                                                    contentDescription = stringResource(
                                                        if (isStruck) R.string.qbank_unstrike_option_cd else R.string.qbank_strike_option_cd,
                                                        opt.displayLetter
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

                    // Immediate 5-phase explanation + error-tagger in Practice/Probe modes (never Test mode before submit)
                    if (revealAnswerAndExplanation) {
                        val isWrongSelection = effectiveSelectedOriginal != null &&
                            !effectiveSelectedOriginal.equals(currentVignette.correctOption, ignoreCase = true)
                        if (isWrongSelection && !hideSkippedErrorTagger) {
                            ErrorTypeTaggerCard(
                                vignetteId = currentVignette.id,
                                existingLog = existingWrongLog,
                                onSaveTagAndNote = onTagWrongAnswer,
                                onSkip = { hideSkippedErrorTagger = true }
                            )
                        }
                        OnCourseExplanationPanel(
                            vignette = currentVignette,
                            optionCount = shuffledOptions.size,
                            modifier = Modifier.testTag("active_block_explanation")
                        )
                    }
                }
            }
        }

        // One-hand Thumb Controls Dock: Utility Strip (Labs, Highlight, Clears) + Navigation Strip
        val activeHighlights = highlightsByQuestionId[currentVignette.id].orEmpty()
        val activeStruck = struckByQuestionId[currentVignette.id].orEmpty()
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            tonalElevation = 2.dp,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = showLabSheet,
                        onClick = { showLabSheet = true },
                        leadingIcon = {
                            Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("${stringResource(R.string.qbank_labs_button)} · ${localLabUnitSystem.shortLabel}") },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("block_labs_button")
                    )
                    FilterChip(
                        selected = highlightMode,
                        onClick = { highlightMode = !highlightMode },
                        leadingIcon = {
                            Icon(Icons.Default.BorderColor, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text(stringResource(R.string.qbank_highlight_button)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("block_highlight_toggle")
                    )
                    if (activeHighlights.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                highlightsByQuestionId = highlightsByQuestionId - currentVignette.id
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("block_highlight_clear")
                        ) {
                            Text(stringResource(R.string.qbank_highlight_clear))
                        }
                    }
                    if (activeStruck.isNotEmpty() && !isOptionLocked) {
                        TextButton(
                            onClick = {
                                struckByQuestionId = struckByQuestionId - currentVignette.id
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("block_strike_clear")
                        ) {
                            Text(stringResource(R.string.qbank_strike_clear, activeStruck.size))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { onGoToQuestion(blockState.currentIndex - 1) },
                        enabled = blockState.currentIndex > 0,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("block_prev_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Prev")
                    }

                    if (blockState.currentIndex < blockState.questionIds.lastIndex) {
                        OutlinedButton(
                            onClick = { onGoToQuestion(blockState.currentIndex + 1) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("block_next_button")
                        ) {
                            Text("Next")
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Button(
                        onClick = onSubmitBlock,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("submit_block_button")
                    ) {
                        Text("Submit block")
                    }
                }
            }
        }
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

    if (showReviewSheet) {
        BlockReviewDialog(
            blockState = blockState,
            vignettesById = vignettesById,
            onJumpToQuestion = { idx ->
                showReviewSheet = false
                onGoToQuestion(idx)
            },
            onSubmitBlock = {
                showReviewSheet = false
                onSubmitBlock()
            },
            onDismiss = { showReviewSheet = false }
        )
    }
}

@Composable
private fun BlockReviewDialog(
    blockState: ActiveTestBlockState,
    vignettesById: Map<String, VignetteEntity>,
    onJumpToQuestion: (Int) -> Unit,
    onSubmitBlock: () -> Unit,
    onDismiss: () -> Unit
) {
    var flaggedOnly by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Block Review (${blockState.flaggedIds.size} flagged)") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !flaggedOnly,
                        onClick = { flaggedOnly = false },
                        label = { Text("All (${blockState.questionIds.size})") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                    FilterChip(
                        selected = flaggedOnly,
                        onClick = { flaggedOnly = true },
                        label = { Text("Flagged (${blockState.flaggedIds.size})") },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("review_flagged_only_chip")
                    )
                }
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val entries = blockState.questionIds.mapIndexed { idx, qId -> idx to qId }
                        .filter { (_, qId) -> !flaggedOnly || qId in blockState.flaggedIds }
                    if (entries.isEmpty()) {
                        item {
                            Text(
                                text = "No flagged questions in this block.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(entries, key = { it.second }) { (idx, qId) ->
                            val title = vignettesById[qId]?.title ?: qId
                            val sel = blockState.selectedOptions[qId]
                            val isFlagged = qId in blockState.flaggedIds
                            val status = when {
                                sel == TestSessionEngine.UNANSWERED_OPTION -> "Unanswered (timed out)"
                                !sel.isNullOrBlank() -> "Answered"
                                else -> "Not answered"
                            }
                            Surface(
                                onClick = { onJumpToQuestion(idx) },
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("review_item_$idx")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Q${idx + 1}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (isFlagged) {
                                        Icon(
                                            imageVector = Icons.Default.Flag,
                                            contentDescription = "Flagged",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSubmitBlock,
                modifier = Modifier.testTag("review_submit_block_button")
            ) {
                Text("Submit block")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Keep working")
            }
        }
    )
}

@Composable
fun TestResultsScreen(
    results: TestBlockResults,
    wrongAnswerLogs: List<WrongAnswerLogEntity>,
    onTagWrongAnswer: (vignetteId: String, errorType: String, note: String) -> Unit,
    onDone: () -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var reviewingItem by remember { mutableStateOf<TestResultItem?>(null) }
    val logsById = remember(wrongAnswerLogs) { wrongAnswerLogs.associateBy { it.vignetteId } }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${results.mode.label} Block Results",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = onDone,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("results_done_button")
                    ) {
                        Text("Back to QBank")
                    }
                }
            }

            // Score & Timing Metrics Card
            item {
                ElevatedCard(
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("results_summary_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = String.format(Locale.US, "%.0f%%", results.scorePercent),
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("results_score_percent")
                                )
                                Text(
                                    text = "${results.correctCount} / ${results.totalQuestions} correct",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Total time: ${formatSeconds(results.totalTimeSeconds)}",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = String.format(Locale.US, "Avg/question: %.1fs", results.averageTimeSeconds),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            ResultMetricPill("Correct", results.correctCount.toString(), MaterialTheme.colorScheme.tertiary)
                            ResultMetricPill("Wrong", results.wrongCount.toString(), MaterialTheme.colorScheme.error)
                            ResultMetricPill("Unanswered", results.unansweredCount.toString(), MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Question Breakdown (${results.items.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            items(results.items, key = { it.vignette.id }) { item ->
                val log = logsById[item.vignette.id]
                val statusLabel = when {
                    item.isUnanswered -> "Unanswered"
                    item.isCorrect -> "Correct"
                    else -> "Wrong"
                }
                val statusColor = when {
                    item.isCorrect -> MaterialTheme.colorScheme.tertiary
                    item.isUnanswered -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.error
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("result_item_${item.index}")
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
                            Text(
                                text = "Q${item.index + 1} · $statusLabel · ${item.timeSpentSeconds}s",
                                style = MaterialTheme.typography.labelLarge,
                                color = statusColor,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { onSendToAi(buildTestResultSendRequest(item, log)) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("result_send_to_ai_${item.index}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Send to AI")
                                }
                                OutlinedButton(
                                    onClick = { reviewingItem = item },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("result_review_btn_${item.index}")
                                ) {
                                    Text("Review")
                                }
                            }
                        }
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.vignette.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Your answer: ${item.selectedOriginalOption ?: "Unanswered"} · Correct answer: ${item.vignette.correctOption}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (!item.isCorrect) {
                            val tagLabel = ErrorType.fromStored(log?.errorType.orEmpty())?.tag
                            if (!tagLabel.isNullOrBlank()) {
                                val noteSuffix = log?.note?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                Text(
                                    text = "Error tag: $tagLabel$noteSuffix",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                ErrorTypeTaggerCard(
                                    vignetteId = item.vignette.id,
                                    existingLog = log,
                                    onSaveTagAndNote = onTagWrongAnswer
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    reviewingItem?.let { item ->
        val log = logsById[item.vignette.id]
        ResultExplanationDialog(
            item = item,
            existingLog = log,
            onTagWrongAnswer = onTagWrongAnswer,
            onSendToAi = { onSendToAi(buildTestResultSendRequest(item, log)) },
            onDismiss = { reviewingItem = null }
        )
    }
}

private fun buildTestResultSendRequest(
    item: TestResultItem,
    log: WrongAnswerLogEntity?
): SendToAiSourceRequest {
    val v = item.vignette
    val bodyText = buildString {
        append(v.title)
        append("\n\n")
        append(v.clinicalVignette)
        val opts = TestSessionEngine.availableOptions(v)
        if (opts.isNotEmpty()) {
            append("\n\nOptions:")
            opts.forEach { (letter, optText) ->
                append("\n$letter. $optText")
            }
        }
        append("\n\nYour answer: ${item.selectedOriginalOption ?: "Unanswered"} · Correct answer: ${v.correctOption}")
        val errTag = ErrorType.fromStored(log?.errorType.orEmpty())?.tag
        if (!errTag.isNullOrBlank()) {
            append("\nError type: $errTag")
        }
        if (!log?.note.isNullOrBlank()) {
            append("\nMy note: ${log?.note}")
        }
        append("\n\nDeductive reasoning: ${v.phase2DeductiveChain}")
        if (v.ethiopianVsInternational.isNotBlank()) {
            append("\nGuideline note: ${v.ethiopianVsInternational}")
        }
        if (v.phase5SynapseLink.isNotBlank()) {
            append("\nSynapse link: ${v.phase5SynapseLink}")
        }
    }
    return SendToAiSourceRequest(
        contentTitle = "Q${item.index + 1} · ${v.title}",
        bodyText = bodyText,
        sourceLabel = null
    )
}

@Composable
private fun ResultMetricPill(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ResultExplanationDialog(
    item: TestResultItem,
    existingLog: WrongAnswerLogEntity?,
    onTagWrongAnswer: (vignetteId: String, errorType: String, note: String) -> Unit,
    onSendToAi: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val optionsCount = TestSessionEngine.availableOptions(item.vignette).size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Q${item.index + 1} · OnCourse Review",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close review")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(item.vignette.title, style = MaterialTheme.typography.titleSmall)
                        Text(item.vignette.clinicalVignette, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Your answer: ${item.selectedOriginalOption ?: "Unanswered"} · Correct: ${item.vignette.correctOption}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (!item.isCorrect) {
                    ErrorTypeTaggerCard(
                        vignetteId = item.vignette.id,
                        existingLog = existingLog,
                        onSaveTagAndNote = onTagWrongAnswer
                    )
                }
                OnCourseExplanationPanel(
                    vignette = item.vignette,
                    optionCount = optionsCount
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onSendToAi,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("result_dialog_send_to_ai_${item.index}")
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Send to AI")
            }
        }
    )
}

internal fun formatSeconds(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}
