package com.example.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.ai.MedAiService
import com.example.data.local.AiVerificationKeys
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.TutorCaseEntity
import com.example.data.local.TutorMessageEntity
import com.example.data.local.answerQuestionWithIndexedLibrary
import com.example.data.local.classifySummaryError
import com.example.data.local.saveTutorMessagesToRoom
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.DAILY_CASE_ANALYSIS_LIMIT
import com.example.data.model.DAILY_SOCRATIC_DRILL_LIMIT
import com.example.data.model.ExamTrack
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.data.model.TutorPanelMode
import com.example.ui.AiTaskState
import com.example.ui.components.AiContentVerificationBar
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.components.CaseAnalysisPanel
import com.example.ui.components.SocraticDrillPanel
import com.example.ui.components.TestBlockAntiSpoilerBanner
import com.example.ui.components.TutorCasesPanel
import com.example.ui.util.ExternalLinkOpener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun SocraticTutorScreen(
    messages: List<TutorMessageEntity>,
    verifiedKeys: Set<String>,
    tutorState: AiTaskState,
    selectedExamTrack: ExamTrack,
    onSendPrompt: (prompt: String, subject: SubjectTrack, useSearchGrounding: Boolean, useHighThinking: Boolean) -> Unit,
    onToggleVerified: (key: String, verified: Boolean) -> Unit,
    onClearChat: () -> Unit,
    onNavigateSearch: () -> Unit = {},
    targetMessageId: Long? = null,
    onTargetMessageHandled: () -> Unit = {},
    drillState: SocraticDrillUiState = SocraticDrillUiState.Idle,
    caseAnalysisState: CaseAnalysisUiState = CaseAnalysisUiState.Idle,
    drillRemainingToday: Int = DAILY_SOCRATIC_DRILL_LIMIT,
    caseRemainingToday: Int = DAILY_CASE_ANALYSIS_LIMIT,
    isTestBlockActive: Boolean = false,
    onStartOrNextDrill: (topic: String, subject: SubjectTrack) -> Unit = { _, _ -> },
    onSelectDrillOption: (letter: String) -> Unit = {},
    onAnalyzeCase: (caseText: String, subject: SubjectTrack) -> Unit = { _, _ -> },
    tutorCases: List<TutorCaseEntity> = emptyList(),
    tutorCasesSearchQuery: String = "",
    tutorCaseSaveErrors: Map<String, String> = emptyMap(),
    savingTutorCaseIds: Set<String> = emptySet(),
    onTutorCasesSearchQueryChange: (String) -> Unit = {},
    onSaveTutorCaseToQBank: (String) -> Unit = {},
    onDeleteTutorCase: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var panelMode by remember { mutableStateOf(TutorPanelMode.CHAT) }
    var inputText by remember { mutableStateOf("") }
    var activeSubject by remember { mutableStateOf(SubjectTrack.INTERNAL_MEDICINE) }
    var useSearchGrounding by remember { mutableStateOf(true) }
    var useHighThinking by remember { mutableStateOf(false) }
    var subjectMenuExpanded by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var retrievalTaskState by remember { mutableStateOf<AiTaskState>(AiTaskState.Idle) }

    val listState = rememberLazyListState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val database = remember(context) { MedMasteryDatabase.getInstance(context) }
    val aiService = remember { MedAiService() }
    val effectiveTutorState = if (retrievalTaskState !is AiTaskState.Idle) {
        retrievalTaskState
    } else {
        tutorState
    }

    fun submitChatPrompt(rawPrompt: String) {
        val trimmed = rawPrompt.trim()
        if (trimmed.isEmpty() || isTestBlockActive) return
        if (effectiveTutorState is AiTaskState.Loading || effectiveTutorState is AiTaskState.Streaming) return

        coroutineScope.launch {
            val hasIndexedChunks = try {
                withContext(Dispatchers.IO) { database.sourceChunkDao().countAll() > 0 }
            } catch (_: Exception) {
                false
            }
            if (!hasIndexedChunks) {
                onSendPrompt(trimmed, activeSubject, useSearchGrounding, useHighThinking)
                return@launch
            }

            val loadingLabel = "Indexed Source Library"
            retrievalTaskState = AiTaskState.Loading(loadingLabel)
            val userMsg = TutorMessageEntity(
                role = "user",
                content = trimmed,
                modeLabel = loadingLabel
            )
            saveTutorMessagesToRoom(database, listOf(userMsg))

            try {
                val answer = answerQuestionWithIndexedLibrary(
                    database = database,
                    aiService = aiService,
                    question = trimmed,
                    allowWebSearch = useSearchGrounding,
                    subjectTrack = activeSubject,
                    examTrack = selectedExamTrack,
                    onStreamingUpdate = { partial ->
                        retrievalTaskState = AiTaskState.Streaming(partial, loadingLabel)
                    }
                )
                if (answer == null) {
                    retrievalTaskState = AiTaskState.Idle
                    onSendPrompt(trimmed, activeSubject, useSearchGrounding, useHighThinking)
                    return@launch
                }
                val modelMsg = TutorMessageEntity(
                    role = "model",
                    content = answer.answerText,
                    modeLabel = answer.modeLabel,
                    groundingSources = answer.groundingSources.joinToString("\n")
                )
                saveTutorMessagesToRoom(database, listOf(modelMsg))
                retrievalTaskState = AiTaskState.Idle
            } catch (e: TimeoutCancellationException) {
                retrievalTaskState = AiTaskState.Error("Source library lookup timed out. Check connectivity and try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val classified = classifySummaryError(e)
                retrievalTaskState = AiTaskState.Error(
                    if (classified.userMessage.isNotBlank()) classified.userMessage
                    else e.localizedMessage ?: "Failed to answer from source library."
                )
            }
        }
    }

    LaunchedEffect(targetMessageId, messages) {
        val targetId = targetMessageId ?: return@LaunchedEffect
        val idx = messages.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            listState.scrollToItem(idx)
            onTargetMessageHandled()
        } else if (messages.isNotEmpty()) {
            onTargetMessageHandled()
        }
    }

    LaunchedEffect(messages.size, effectiveTutorState, targetMessageId) {
        if (targetMessageId == null && messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val starterPrompts = remember {
        listOf(
            "Quiz me on ATLS 11th trauma — ask me the next best step first",
            "Ethiopian legal reference: verify the current law and any implementing directive before relying on this point. Do not apply a general 3-professional rule to withdrawal of care.",
            "Probe me on intubating pediatric DKA with cerebral edema",
            "Verify WHO 2025 PPH E-MOTIVE >=300 mL criteria"
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
        ) {
            // Compact Controls Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OnCourse Socratic Mentor",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Exam: ${selectedExamTrack.label} · 8-Stage Socratic Coaching",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onNavigateSearch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("tutor_top_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(id = R.string.cd_search)
                            )
                        }
                        IconButton(
                            onClick = onClearChat,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("clear_tutor_chat")
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear chat history")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = useSearchGrounding,
                                onClick = {
                                    val next = !useSearchGrounding
                                    useSearchGrounding = next
                                    if (next) useHighThinking = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.TravelExplore,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = "Search",
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("tutor_search_grounding_switch")
                            )
                            FilterChip(
                                selected = useHighThinking,
                                onClick = {
                                    val next = !useHighThinking
                                    useHighThinking = next
                                    if (next) useSearchGrounding = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Psychology,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = "High thinking",
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("tutor_high_thinking_switch")
                            )
                            Box {
                                FilterChip(
                                    selected = false,
                                    onClick = { subjectMenuExpanded = true },
                                    label = {
                                        Text(
                                            text = activeSubject.shortName,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.ArrowDropDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("tutor_subject_dropdown")
                                )
                                DropdownMenu(
                                    expanded = subjectMenuExpanded,
                                    onDismissRequest = { subjectMenuExpanded = false }
                                ) {
                                    SubjectTrack.entries.forEach { subj ->
                                        DropdownMenuItem(
                                            text = { Text(subj.shortName) },
                                            onClick = {
                                                activeSubject = subj
                                                subjectMenuExpanded = false
                                            },
                                            modifier = Modifier.testTag("tutor_subject_option_${subj.id}")
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(
                            onClick = { showInfoDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("tutor_info_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "About Socratic Mentor",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    ScrollableTabRow(
                        selectedTabIndex = TutorPanelMode.entries.indexOf(panelMode),
                        edgePadding = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tutor_mode_tabs")
                    ) {
                        TutorPanelMode.entries.forEach { mode ->
                            Tab(
                                selected = panelMode == mode,
                                onClick = { panelMode = mode },
                                text = {
                                    Text(
                                        text = mode.label,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("tutor_mode_tab_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            when (panelMode) {
                TutorPanelMode.DRILL -> {
                    SocraticDrillPanel(
                        drillState = drillState,
                        remainingToday = drillRemainingToday,
                        activeSubject = activeSubject,
                        isTestBlockActive = isTestBlockActive,
                        onStartOrNext = { topic -> onStartOrNextDrill(topic, activeSubject) },
                        onSelectOption = onSelectDrillOption,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }

                TutorPanelMode.CASE_ANALYSIS -> {
                    CaseAnalysisPanel(
                        analysisState = caseAnalysisState,
                        remainingToday = caseRemainingToday,
                        activeSubject = activeSubject,
                        isTestBlockActive = isTestBlockActive,
                        onAnalyzeCase = { caseText -> onAnalyzeCase(caseText, activeSubject) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }

                TutorPanelMode.CASES -> {
                    TutorCasesPanel(
                        cases = tutorCases,
                        searchQuery = tutorCasesSearchQuery,
                        saveErrorsById = tutorCaseSaveErrors,
                        savingCaseIds = savingTutorCaseIds,
                        isTestBlockActive = isTestBlockActive,
                        onSearchQueryChange = onTutorCasesSearchQueryChange,
                        onSaveToQBank = onSaveTutorCaseToQBank,
                        onDeleteCase = onDeleteTutorCase,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }

                TutorPanelMode.CHAT -> {
            if (isTestBlockActive) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TestBlockAntiSpoilerBanner()
                }
            }

            // Message Thread
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Ready for Socratic Case Calibration",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                starterPrompts.forEach { suggestion ->
                                    AssistChip(
                                        onClick = {
                                            if (!isTestBlockActive) {
                                                submitChatPrompt(suggestion)
                                            }
                                        },
                                        enabled = !isTestBlockActive,
                                        label = { Text(suggestion) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    val groundingSources = remember(msg.groundingSources) {
                        if (isUser) emptyList() else parseTutorGroundingSources(msg.groundingSources)
                    }
                    val hasSensitiveClaim = remember(msg.content, isUser) {
                        !isUser && containsLawDosingOrGuidelineClaim(msg.content)
                    }
                    val displayedContent = remember(msg.content, isUser) {
                        if (isUser) msg.content else limitQuotedWords(msg.content, maxWords = 15)
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isUser) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            ),
                            modifier = Modifier.widthIn(max = 640.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SelectionContainer {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (!isUser) {
                                            Text(
                                                text = msg.modeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = displayedContent,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                if (!isUser) {
                                    val verifyKey = AiVerificationKeys.tutorReply(msg.modeLabel, msg.content)
                                    AiContentVerificationBar(
                                        isVerified = verifyKey in verifiedKeys,
                                        onToggleVerified = { checked -> onToggleVerified(verifyKey, checked) },
                                        switchTestTag = "verify_tutor_${msg.id}"
                                    )

                                    val groundingDisplay = remember(msg.modeLabel, groundingSources) {
                                        resolveTutorMessageGroundingDisplay(msg.modeLabel, groundingSources)
                                    }
                                    val isGrounded = groundingDisplay.isGrounded
                                    val effectiveGroundingSources = if (isGrounded) groundingSources else emptyList()
                                    Surface(
                                        color = if (isGrounded) {
                                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                                        } else {
                                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                                        },
                                        shape = MaterialTheme.shapes.extraSmall,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("tutor_grounding_label_${msg.id}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = groundingDisplay.provenanceLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isGrounded) {
                                                    MaterialTheme.colorScheme.onTertiaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onErrorContainer
                                                },
                                                modifier = Modifier.testTag("tutor_provenance_badge_${msg.id}")
                                            )
                                            Text(
                                                text = groundingDisplay.statusLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isGrounded) {
                                                    MaterialTheme.colorScheme.onTertiaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onErrorContainer
                                                }
                                            )
                                            if (hasSensitiveClaim) {
                                                Text(
                                                    text = formatClaimSourceSummary(effectiveGroundingSources),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isGrounded) {
                                                        MaterialTheme.colorScheme.onTertiaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onErrorContainer
                                                    },
                                                    modifier = Modifier.testTag("tutor_claim_source_note_${msg.id}")
                                                )
                                            }
                                            if (isGrounded) {
                                                Column(
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                    modifier = Modifier.testTag("tutor_grounding_sources_${msg.id}")
                                                ) {
                                                    effectiveGroundingSources.forEach { src ->
                                                        val label = formatSourceDisplay(src, includeUnverifiedYear = hasSensitiveClaim)
                                                        SelectionContainer {
                                                            Text(
                                                                text = "• $label",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.padding(vertical = 2.dp)
                                                            )
                                                        }
                                                        val sourceUrl = src.url
                                                        if (sourceUrl != null) {
                                                            AssistChip(
                                                                onClick = { ExternalLinkOpener.open(context, sourceUrl) },
                                                                label = { Text("Open Source") },
                                                                modifier = Modifier.minimumInteractiveComponentSize()
                                                            )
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
                }

                // Streaming or Loading / Error status
                when (val activeTaskState = effectiveTutorState) {
                    is AiTaskState.Loading -> {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "${activeTaskState.label} thinking...",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                    is AiTaskState.Streaming -> {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "${activeTaskState.label} · streaming",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "AI-generated: verify before relying.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    SelectionContainer {
                                        Text(
                                            text = activeTaskState.partialText,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }
                    }
                    is AiTaskState.Error -> {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = activeTaskState.message,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                    else -> Unit
                }
            }

            // Bottom Input Row
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("Enter clinical reasoning or question...") },
                        maxLines = 4,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tutor_message_input")
                    )
                    FilledIconButton(
                        onClick = {
                            val msg = inputText
                            inputText = ""
                            submitChatPrompt(msg)
                        },
                        enabled = !isTestBlockActive && inputText.isNotBlank() && effectiveTutorState !is AiTaskState.Loading && effectiveTutorState !is AiTaskState.Streaming,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("tutor_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(id = R.string.cd_send_message)
                        )
                    }
                }
            }
                }
            }
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("OnCourse Socratic Mentor") },
            text = {
                Text(
                    text = "Progressive 8-stage Socratic coaching (problem representation through synthesis), 3rd/4th-order board drills, and structured case analysis. Search Grounding uses Gemini 4 Hydrogen with live Google Search; High Thinking uses Gemini 4 Carbon (ThinkingLevel.HIGH) for deep differential chains."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { showInfoDialog = false },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("OK")
                }
            }
        )
    }
}

internal data class TutorGroundingSource(
    val raw: String,
    val title: String,
    val url: String?,
    val year: String?
)

private val TUTOR_YEAR_REGEX = Regex("""\b(19|20)\d{2}\b""")
private val TUTOR_CLAIM_KEYWORD_REGEX = Regex(
    """\b(law|statute|legal|proclamation|regulation|article|euthanasia|consent|liability|rule|mg/kg|mcg/kg|g/kg|ml/kg|units/kg|dose|dosing|dosage|mg|mcg|iu|ml/hr|q\d+h|bid|tid|qid|guideline|guidelines|who|atls|stg|nice|cdc|aha|esc|acog|aap|idsa|gina|gold|e-motive|protocol|recommendation|consensus)\b""",
    RegexOption.IGNORE_CASE
)
private val TUTOR_QUOTED_PASSAGE_REGEX = Regex(""""([^"]{20,})"|“([^”]{20,})”""")
private val TUTOR_WHITESPACE_REGEX = Regex("""\s+""")

internal fun parseTutorGroundingSources(groundingSources: String): List<TutorGroundingSource> {
    if (groundingSources.isBlank()) return emptyList()
    return groundingSources.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { line ->
            val separatorIdx = line.indexOf(" — ")
            val title: String
            val url: String?
            if (separatorIdx >= 0) {
                title = line.substring(0, separatorIdx).trim().ifEmpty { line }
                val candidateUrl = line.substring(separatorIdx + 3).trim()
                url = candidateUrl.takeIf {
                    it.startsWith("http://", ignoreCase = true) ||
                        it.startsWith("https://", ignoreCase = true)
                }
            } else if (line.startsWith("http://", ignoreCase = true) ||
                line.startsWith("https://", ignoreCase = true)
            ) {
                title = line
                url = line
            } else {
                title = line
                url = null
            }
            val year = TUTOR_YEAR_REGEX.find(title)?.value
            TutorGroundingSource(
                raw = line,
                title = title,
                url = url,
                year = year
            )
        }
        .toList()
}

internal data class TutorMessageGroundingDisplay(
    val isGrounded: Boolean,
    val statusLabel: String,
    val provenanceLabel: String
)

internal fun resolveTutorMessageGroundingDisplay(
    modeLabel: String,
    sources: List<TutorGroundingSource>
): TutorMessageGroundingDisplay {
    val lower = modeLabel.lowercase(Locale.ROOT)
    val isFallback = lower.contains("fallback model") ||
        lower.contains("verification required") ||
        lower.contains("ungrounded fallback")
    val isUnavailable = lower.contains("evidence retrieval unavailable")
    val isLibraryRetrieved = lower.contains("indexed library") || lower.contains("library sources retrieved")
    val effectiveSources = if (isFallback) emptyList() else sources

    val provenanceLabel = when {
        isFallback -> EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED.label
        isUnavailable -> EvidenceProvenanceStatus.EVIDENCE_RETRIEVAL_UNAVAILABLE.label
        isLibraryRetrieved && effectiveSources.any { it.url != null } ->
            EvidenceProvenanceStatus.LIBRARY_AND_GOOGLE_SEARCH.label
        isLibraryRetrieved ->
            EvidenceProvenanceStatus.LIBRARY_SOURCES_RETRIEVED.label
        effectiveSources.isNotEmpty() ->
            EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED.label
        else ->
            EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED.label
    }
    val isGrounded = !isFallback && !isUnavailable && effectiveSources.isNotEmpty()
    val statusLabel = if (isFallback) {
        EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED.label
    } else {
        groundingStatusLabel(effectiveSources)
    }
    return TutorMessageGroundingDisplay(
        isGrounded = isGrounded,
        statusLabel = statusLabel,
        provenanceLabel = provenanceLabel
    )
}

internal fun groundingStatusLabel(sources: List<TutorGroundingSource>): String {
    return when (sources.size) {
        0 -> "Not grounded: verify before relying."
        1 -> "Grounded: 1 source"
        else -> "Grounded: ${sources.size} sources"
    }
}

internal fun containsLawDosingOrGuidelineClaim(text: String): Boolean {
    return TUTOR_CLAIM_KEYWORD_REGEX.containsMatchIn(text)
}

internal fun formatSourceDisplay(
    source: TutorGroundingSource,
    includeUnverifiedYear: Boolean
): String {
    val year = source.year
    return when {
        year != null && source.title.contains(year) -> source.title
        year != null -> "${source.title} ($year)"
        includeUnverifiedYear -> "${source.title} (year not verified)"
        else -> source.title
    }
}

internal fun formatClaimSourceSummary(sources: List<TutorGroundingSource>): String {
    if (sources.isEmpty()) return "Source: not verified"
    val formatted = sources.take(3).joinToString("; ") { src ->
        formatSourceDisplay(src, includeUnverifiedYear = true)
    }
    val extra = if (sources.size > 3) " (+${sources.size - 3} more)" else ""
    return "Law/dosing/guideline source: $formatted$extra"
}

internal fun limitQuotedWords(text: String, maxWords: Int = 15): String {
    if (text.length < 22) return text
    return TUTOR_QUOTED_PASSAGE_REGEX.replace(text) { match ->
        val openQuote = if (match.value.startsWith("“")) "“" else "\""
        val closeQuote = if (match.value.startsWith("“")) "”" else "\""
        val inner = match.groups[1]?.value ?: match.groups[2]?.value.orEmpty()
        val words = inner.trim().split(TUTOR_WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (words.size <= maxWords) {
            match.value
        } else {
            "$openQuote${words.take(maxWords).joinToString(" ")}…$closeQuote"
        }
    }
}
