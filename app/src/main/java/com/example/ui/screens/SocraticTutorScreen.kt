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
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AiVerificationKeys
import com.example.data.local.TutorCaseEntity
import com.example.data.local.TutorMessageEntity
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

    val listState = rememberLazyListState()
    val context = LocalContext.current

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

    LaunchedEffect(messages.size, tutorState, targetMessageId) {
        if (targetMessageId == null && messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val starterPrompts = remember {
        listOf(
            "Quiz me on ATLS 11th trauma — ask me the next best step first",
            "Audit 2025 Ethiopian passive euthanasia 3-professional rule",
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
            // Controls Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "OnCourse Socratic Mentor",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Exam: ${selectedExamTrack.label} · Probes Next Best Step",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.TravelExplore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text("Search Grounding", style = MaterialTheme.typography.labelLarge)
                            Switch(
                                checked = useSearchGrounding,
                                onCheckedChange = {
                                    useSearchGrounding = it
                                    if (it) useHighThinking = false
                                },
                                modifier = Modifier.testTag("tutor_search_grounding_switch")
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Psychology,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text("High Thinking", style = MaterialTheme.typography.labelLarge)
                            Switch(
                                checked = useHighThinking,
                                onCheckedChange = {
                                    useHighThinking = it
                                    if (it) useSearchGrounding = false
                                },
                                modifier = Modifier.testTag("tutor_high_thinking_switch")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SubjectTrack.entries.forEach { subj ->
                            FilterChip(
                                selected = activeSubject == subj,
                                onClick = { activeSubject = subj },
                                label = { Text(subj.shortName) },
                                modifier = Modifier.minimumInteractiveComponentSize()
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
                                text = { Text(mode.label) },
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
                        modifier = Modifier.weight(1f)
                    )
                }

                TutorPanelMode.CASE_ANALYSIS -> {
                    CaseAnalysisPanel(
                        analysisState = caseAnalysisState,
                        remainingToday = caseRemainingToday,
                        activeSubject = activeSubject,
                        isTestBlockActive = isTestBlockActive,
                        onAnalyzeCase = { caseText -> onAnalyzeCase(caseText, activeSubject) },
                        modifier = Modifier.weight(1f)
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
                        modifier = Modifier.weight(1f)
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
                                Text(
                                    text = "Ask a clinical question or launch a Socratic drill. Search Grounding uses Gemini 4 Hydrogen with live Google Search; High Thinking uses Gemini 4 Carbon (ThinkingLevel.HIGH) for deep differential chains.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                starterPrompts.forEach { suggestion ->
                                    AssistChip(
                                        onClick = {
                                            if (!isTestBlockActive) {
                                                onSendPrompt(suggestion, activeSubject, useSearchGrounding, useHighThinking)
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
                                            text = msg.content,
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
                                }
                                if (!isUser && msg.groundingSources.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = MaterialTheme.shapes.extraSmall,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Search Grounding Sources:",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            msg.groundingSources.split("\n").filter { it.isNotBlank() }.forEach { src ->
                                                val urlPart = src.substringAfter("— ", src).trim()
                                                SelectionContainer {
                                                    Text(
                                                        text = "• $src",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.padding(vertical = 2.dp)
                                                    )
                                                }
                                                if (urlPart.startsWith("http")) {
                                                    AssistChip(
                                                        onClick = { ExternalLinkOpener.open(context, urlPart) },
                                                        label = { Text("Open Source") }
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

                // Streaming or Loading / Error status
                when (tutorState) {
                    is AiTaskState.Loading -> {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "${tutorState.label} thinking...",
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
                                        text = "${tutorState.label} · streaming",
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
                                            text = tutorState.partialText,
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
                                    text = tutorState.message,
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
                            onSendPrompt(msg, activeSubject, useSearchGrounding, useHighThinking)
                        },
                        enabled = !isTestBlockActive && inputText.isNotBlank() && tutorState !is AiTaskState.Loading && tutorState !is AiTaskState.Streaming,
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
}
