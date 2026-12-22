package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AI_GENERATED_NOTICE
import com.example.data.model.AmbiguityStatus
import com.example.data.model.CASE_ANALYSIS_PRIVACY_WARNING
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.DAILY_CASE_ANALYSIS_LIMIT
import com.example.data.model.DAILY_SOCRATIC_DRILL_LIMIT
import com.example.data.model.DrillVerdictStatus
import com.example.data.model.QuestionIntent
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.data.model.TEST_BLOCK_SPOILER_BLOCK_MESSAGE
import com.example.data.model.formatTutorSourceLabel
import com.example.data.model.sanitizeUpToDateReferences
import com.example.ui.util.ExternalLinkOpener
import java.util.Locale

@Composable
fun SocraticDrillPanel(
    drillState: SocraticDrillUiState,
    remainingToday: Int,
    activeSubject: SubjectTrack,
    isTestBlockActive: Boolean,
    onStartOrNext: (topic: String) -> Unit,
    onSelectOption: (letter: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var topicInput by remember { mutableStateOf("") }
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("tutor_drill_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isTestBlockActive) {
            item {
                TestBlockAntiSpoilerBanner()
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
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
                        Text(
                            text = stringResource(id = R.string.tutor_drill_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            color = if (remainingToday > 0) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = "$remainingToday/$DAILY_SOCRATIC_DRILL_LIMIT left today",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (remainingToday > 0) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .testTag("tutor_drill_quota_badge")
                            )
                        }
                    }

                    Text(
                        text = "Subject: ${activeSubject.displayName}. One Gemini call per case; stem and options A–E appear with optional progressive hints before you choose.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = topicInput,
                        onValueChange = { topicInput = it },
                        label = { Text(stringResource(id = R.string.tutor_drill_topic_label)) },
                        placeholder = { Text(stringResource(id = R.string.tutor_drill_topic_placeholder)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus()
                            .testTag("tutor_drill_topic_input")
                    )

                    Button(
                        onClick = { onStartOrNext(topicInput) },
                        enabled = drillState !is SocraticDrillUiState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("tutor_drill_start_button")
                    ) {
                        Text(stringResource(id = R.string.tutor_drill_start_button))
                    }
                }
            }
        }

        when (drillState) {
            is SocraticDrillUiState.Idle -> Unit

            is SocraticDrillUiState.Loading -> {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Generating 3rd/4th-order clinical case for \"${drillState.topic}\"...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            is SocraticDrillUiState.Error -> {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tutor_drill_error_card")
                    ) {
                        Text(
                            text = drillState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            is SocraticDrillUiState.Presenting -> {
                val c = drillState.drillCase
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tutor_drill_case_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = AI_GENERATED_NOTICE,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${c.subjectTrack.shortName} · ${c.topic}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.testTag("tutor_drill_metadata_row")
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = c.reasoningLevel.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (c.questionIntent != QuestionIntent.UNSPECIFIED) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Text(
                                            text = c.questionIntent.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                .testTag("tutor_drill_intent_badge")
                                        )
                                    }
                                }
                            }
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = sanitizeUpToDateReferences(c.stem),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.testTag("tutor_drill_stem")
                                    )
                                    val leadIn = c.questionLeadIn.trim()
                                    if (leadIn.isNotBlank() && !c.stem.contains(leadIn, ignoreCase = true)) {
                                        Text(
                                            text = sanitizeUpToDateReferences(leadIn),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.testTag("tutor_drill_lead_in")
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(2.dp))

                            val defensibleSet = remember(c.defensibleOptions) {
                                c.defensibleOptions.map { it.trim().uppercase(Locale.US) }.toSet()
                            }

                            c.options.forEach { option ->
                                val optUpper = option.letter.trim().uppercase(Locale.US)
                                val isSelected = drillState.selectedOption.equals(option.letter, ignoreCase = true)
                                val isCorrectOpt = option.letter.equals(c.correctOption, ignoreCase = true)
                                val showOutcome = drillState.hasAnswered && !isTestBlockActive
                                val isDefensibleOpt = showOutcome &&
                                    c.ambiguityStatus != AmbiguityStatus.VALID_SINGLE_BEST_ANSWER &&
                                    optUpper in defensibleSet

                                val containerColor = when {
                                    showOutcome && isCorrectOpt -> MaterialTheme.colorScheme.primaryContainer
                                    showOutcome && isDefensibleOpt -> MaterialTheme.colorScheme.tertiaryContainer
                                    showOutcome && isSelected && !isCorrectOpt -> MaterialTheme.colorScheme.errorContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                }
                                val contentColor = when {
                                    showOutcome && isCorrectOpt -> MaterialTheme.colorScheme.onPrimaryContainer
                                    showOutcome && isDefensibleOpt -> MaterialTheme.colorScheme.onTertiaryContainer
                                    showOutcome && isSelected && !isCorrectOpt -> MaterialTheme.colorScheme.onErrorContainer
                                    else -> MaterialTheme.colorScheme.onSurface
                                }

                                OutlinedButton(
                                    onClick = { onSelectOption(option.letter) },
                                    enabled = !drillState.hasAnswered && !isTestBlockActive,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = containerColor,
                                        contentColor = contentColor,
                                        disabledContainerColor = containerColor,
                                        disabledContentColor = contentColor
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("tutor_drill_option_${option.letter}")
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "${option.letter}.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = sanitizeUpToDateReferences(option.text),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!drillState.hasAnswered && !isTestBlockActive) {
                    item {
                        val progressiveHints = remember(c.id, c.socraticHints) {
                            c.resolvedProgressiveHints()
                        }
                        var revealedHintCount by remember(c.id) { mutableStateOf(0) }
                        if (progressiveHints.isNotEmpty()) {
                            val totalHints = progressiveHints.size
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("tutor_drill_hint_section")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (revealedHintCount > 0) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("tutor_drill_hint_card")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = "Progressive Socratic Hints ($revealedHintCount/$totalHints)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                                progressiveHints.take(revealedHintCount).forEachIndexed { idx, hintText ->
                                                    Text(
                                                        text = "Hint ${idx + 1}: ${sanitizeUpToDateReferences(hintText)}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        modifier = Modifier.testTag("tutor_drill_hint_text_$idx")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (revealedHintCount < totalHints) {
                                        OutlinedButton(
                                            onClick = { revealedHintCount += 1 },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("tutor_drill_hint_button")
                                        ) {
                                            Text(
                                                text = if (revealedHintCount == 0) {
                                                    "Show Hint 1 of $totalHints (no spoiler)"
                                                } else {
                                                    "Show Next Hint (${revealedHintCount + 1}/$totalHints)"
                                                },
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (drillState.hasAnswered && !isTestBlockActive) {
                    val chosen = drillState.selectedOption.orEmpty()
                    val evaluation = drillState.evaluation ?: c.evaluateChoice(chosen)
                    val distractors = c.distractorEliminations
                        .filterNot { it.letter.equals(c.correctOption, ignoreCase = true) }

                    item {
                        val detailsByLetter = remember(c.distractorDetails) {
                            c.distractorDetails.associateBy { it.letter.trim().uppercase(Locale.US) }
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tutor_drill_explanation_card")
                        ) {
                            SelectionContainer {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = evaluation.verdictHeader,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = when (evaluation.verdictStatus) {
                                            DrillVerdictStatus.CORRECT -> MaterialTheme.colorScheme.primary
                                            DrillVerdictStatus.DEFENSIBLE_REASONING -> MaterialTheme.colorScheme.tertiary
                                            DrillVerdictStatus.AMBIGUOUS_REVIEW -> MaterialTheme.colorScheme.secondary
                                            DrillVerdictStatus.INCORRECT -> MaterialTheme.colorScheme.error
                                        },
                                        modifier = Modifier.testTag("tutor_drill_verdict")
                                    )

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = MaterialTheme.shapes.extraSmall
                                        ) {
                                            Text(
                                                text = formatTutorSourceLabel(
                                                    librarySourceCount = c.librarySourceCount,
                                                    groundingSourceCount = c.groundingSources.size,
                                                    isGroundingFallback = c.isGroundingFallback
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                                    .testTag("tutor_drill_source_label")
                                            )
                                        }
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = MaterialTheme.shapes.extraSmall
                                        ) {
                                            Text(
                                                text = c.clinicalCertainty.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                                    .testTag("tutor_drill_certainty_label")
                                            )
                                        }
                                    }

                                    val drillProvenance = remember(c) { c.resolvedProvenance() }
                                    Surface(
                                        color = if (drillProvenance.usedFallbackModel) {
                                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        shape = MaterialTheme.shapes.extraSmall,
                                        modifier = Modifier.testTag("tutor_drill_provenance_badge")
                                    ) {
                                        Text(
                                            text = drillProvenance.provenanceLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (drillProvenance.usedFallbackModel) {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    ExpandableEvidenceDetailsCard(
                                        provenance = drillProvenance,
                                        testTagPrefix = "tutor_drill"
                                    )

                                    val noticeLines = remember(c, evaluation) {
                                        buildList {
                                            if (evaluation.explanationBanner.isNotBlank()) {
                                                add(sanitizeUpToDateReferences(evaluation.explanationBanner))
                                            }
                                            if (c.isGroundingFallback && !evaluation.explanationBanner.contains("search grounding", ignoreCase = true)) {
                                                add("Live search grounding was unavailable; verify recent guideline updates and drug doses before relying [CHECK].")
                                            }
                                            c.clinicalValidationWarnings.forEach { warn ->
                                                val cleanWarn = sanitizeUpToDateReferences(warn)
                                                if (cleanWarn.isNotBlank() && none { it.equals(cleanWarn, ignoreCase = true) }) {
                                                    add(cleanWarn)
                                                }
                                            }
                                        }
                                    }

                                    if (noticeLines.isNotEmpty() || !c.isClinicallyVerified) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("tutor_drill_ambiguity_banner")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = stringResource(id = R.string.tutor_drill_ambiguity_title),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                                noticeLines.forEach { line ->
                                                    Text(
                                                        text = "• $line",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                }
                                                if (!c.isClinicallyVerified && noticeLines.isEmpty()) {
                                                    Text(
                                                        text = "• Verify clinical wording, dose cut-offs, and guideline alignment before relying.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    StructuredSectionBlock(
                                        title = "DIAGNOSIS AND MECHANISM:",
                                        body = sanitizeUpToDateReferences(c.diagnosisAndMechanism),
                                        tag = "tutor_drill_section_diagnosis"
                                    )

                                    StructuredSectionBlock(
                                        title = "DISTRACTOR ELIMINATION:",
                                        body = distractors.joinToString("\n") { note ->
                                            val detail = detailsByLetter[note.letter.trim().uppercase(Locale.US)]
                                            if (detail != null && (detail.whyWrongHere.isNotBlank() || detail.whyTempting.isNotBlank())) {
                                                buildString {
                                                    append("• ${note.letter}: ")
                                                    if (detail.whyWrongHere.isNotBlank()) {
                                                        append(sanitizeUpToDateReferences(detail.whyWrongHere)).append(" ")
                                                    }
                                                    if (detail.whyTempting.isNotBlank()) {
                                                        append("Why tempting: ").append(sanitizeUpToDateReferences(detail.whyTempting)).append(" ")
                                                    }
                                                    append("Correct if: ").append(sanitizeUpToDateReferences(note.whenCorrect))
                                                }
                                            } else {
                                                "• ${note.letter}: ${sanitizeUpToDateReferences(note.whenCorrect)}"
                                            }
                                        },
                                        tag = "tutor_drill_section_distractors"
                                    )

                                    StructuredSectionBlock(
                                        title = "THREE-WAY DISCRIMINATION:",
                                        body = sanitizeUpToDateReferences(c.threeWayDiscrimination),
                                        tag = "tutor_drill_section_three_way"
                                    )

                                    StructuredSectionBlock(
                                        title = "DOSE AND MONITORING:",
                                        body = sanitizeUpToDateReferences(c.doseAndMonitoring),
                                        tag = "tutor_drill_section_dose"
                                    )

                                    StructuredSectionBlock(
                                        title = "PEARL:",
                                        body = sanitizeUpToDateReferences(c.pearl),
                                        tag = "tutor_drill_section_pearl"
                                    )

                                    if (!isTestBlockActive && c.guidelineSource.isNotBlank()) {
                                        Text(
                                            text = "Source: ${sanitizeUpToDateReferences(c.guidelineSource)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.testTag("tutor_drill_guideline_notes")
                                        )
                                    }

                                    if (!isTestBlockActive && c.libraryContextBlock.isNotBlank()) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("tutor_drill_library_block")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = "LIBRARY CONTEXT",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = c.libraryContextBlock,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    if (!isTestBlockActive && !c.isGroundingFallback && c.groundingSources.isNotEmpty()) {
                                        GroundingSourcesBlock(
                                            sources = c.groundingSources,
                                            tag = "tutor_drill_grounding_sources",
                                            onOpenUrl = { url -> ExternalLinkOpener.open(context, url) }
                                        )
                                    }

                                    if (drillState.wrongAnswerLogged) {
                                        Text(
                                            text = "Logged your choice ($chosen vs ${c.correctOption}) to Wrong answers.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Button(
                                        onClick = { onStartOrNext(topicInput.ifBlank { c.topic }) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("tutor_drill_next_button")
                                    ) {
                                        Text(stringResource(id = R.string.tutor_drill_next_button))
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

@Composable
fun CaseAnalysisPanel(
    analysisState: CaseAnalysisUiState,
    remainingToday: Int,
    activeSubject: SubjectTrack,
    isTestBlockActive: Boolean,
    onAnalyzeCase: (caseText: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var caseInput by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("tutor_case_analysis_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isTestBlockActive) {
            item {
                TestBlockAntiSpoilerBanner()
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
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
                        Text(
                            text = stringResource(id = R.string.tutor_case_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            color = if (remainingToday > 0) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = "$remainingToday/$DAILY_CASE_ANALYSIS_LIMIT left today",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (remainingToday > 0) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .testTag("tutor_case_quota_badge")
                            )
                        }
                    }

                    // Mandatory privacy warning directly above the input field
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tutor_case_privacy_warning")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = CASE_ANALYSIS_PRIVACY_WARNING,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }

                    OutlinedTextField(
                        value = caseInput,
                        onValueChange = { caseInput = it },
                        label = { Text("De-identified clinical case (${activeSubject.shortName})") },
                        placeholder = { Text("Age/sex, chief complaint, vitals, key exam & labs...") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus()
                            .testTag("tutor_case_input")
                    )

                    Button(
                        onClick = { onAnalyzeCase(caseInput) },
                        enabled = analysisState !is CaseAnalysisUiState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("tutor_case_analyze_button")
                    ) {
                        Text(stringResource(id = R.string.tutor_case_analyze_button))
                    }
                }
            }
        }

        when (analysisState) {
            is CaseAnalysisUiState.Idle -> Unit

            is CaseAnalysisUiState.Loading -> {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Analyzing case structure & thresholds...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            is CaseAnalysisUiState.Error -> {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tutor_case_error_card")
                    ) {
                        Text(
                            text = analysisState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            is CaseAnalysisUiState.Result -> {
                val r = analysisState.report
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tutor_case_result_card")
                    ) {
                        SelectionContainer {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = AI_GENERATED_NOTICE,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val caseProvenance = remember(r) { r.resolvedProvenance() }
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = formatTutorSourceLabel(
                                            librarySourceCount = r.librarySourceCount,
                                            groundingSourceCount = r.groundingSources.size,
                                            isGroundingFallback = r.isGroundingFallback
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                            .testTag("tutor_case_source_label")
                                    )
                                }
                                Surface(
                                    color = if (caseProvenance.usedFallbackModel) {
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    shape = MaterialTheme.shapes.extraSmall,
                                    modifier = Modifier.testTag("tutor_case_provenance_badge")
                                ) {
                                    Text(
                                        text = caseProvenance.provenanceLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (caseProvenance.usedFallbackModel) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                ExpandableEvidenceDetailsCard(
                                    provenance = caseProvenance,
                                    testTagPrefix = "tutor_case"
                                )
                                if (r.clinicalCertaintySummary.isNotBlank() ||
                                    r.missingVariablesNote.isNotBlank() ||
                                    r.isGroundingFallback ||
                                    r.validationWarnings.isNotEmpty()
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("tutor_case_clinical_status_banner")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = stringResource(id = R.string.tutor_case_clinical_status_title),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                            if (r.clinicalCertaintySummary.isNotBlank()) {
                                                Text(
                                                    text = "• Certainty: ${sanitizeUpToDateReferences(r.clinicalCertaintySummary)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            }
                                            if (r.missingVariablesNote.isNotBlank()) {
                                                Text(
                                                    text = "• ${sanitizeUpToDateReferences(r.missingVariablesNote)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            }
                                            if (r.isGroundingFallback) {
                                                Text(
                                                    text = "• Live search grounding was unavailable; verify recent guideline thresholds and dosing [CHECK].",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            }
                                            r.validationWarnings.forEach { warn ->
                                                val cleanWarn = sanitizeUpToDateReferences(warn)
                                                if (cleanWarn.isNotBlank()) {
                                                    Text(
                                                        text = "• $cleanWarn",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                if (r.problemRepresentation.isNotBlank()) {
                                    StructuredSectionBlock("CASE SUMMARY & PROBLEM REPRESENTATION", r.problemRepresentation, "case_sec_problem_rep")
                                }
                                StructuredSectionBlock("TRIAGE AND RED FLAGS", r.triageAndRedFlags, "case_sec_triage")
                                if (r.dominantSyndrome.isNotBlank()) {
                                    StructuredSectionBlock("DOMINANT CLINICAL SYNDROME", r.dominantSyndrome, "case_sec_syndrome")
                                }
                                if (r.mostLikelyDiagnosisAndCertainty.isNotBlank()) {
                                    StructuredSectionBlock("MOST LIKELY DIAGNOSIS & CERTAINTY", r.mostLikelyDiagnosisAndCertainty, "case_sec_likely_dx")
                                }
                                StructuredSectionBlock("HISTORY", r.history, "case_sec_history")
                                StructuredSectionBlock("EXAMINATION WITH VITAL SIGNS", r.examinationWithVitals, "case_sec_exam")
                                StructuredSectionBlock("DIFFERENTIAL", r.differential, "case_sec_diff")
                                if (r.findingsInterpretation.isNotBlank()) {
                                    StructuredSectionBlock("INTERPRETATION OF KEY FINDINGS", r.findingsInterpretation, "case_sec_interp")
                                }
                                StructuredSectionBlock("INVESTIGATIONS IN TIERS", r.investigationsInTiers, "case_sec_inv")
                                StructuredSectionBlock("SEVERITY CLASSIFICATION", r.severityClassification, "case_sec_severity")
                                StructuredSectionBlock("MANAGEMENT PHASES WITH TIME TARGETS", r.managementPhasesWithTimeTargets, "case_sec_mgmt")
                                if (r.decisionPoints.isNotBlank()) {
                                    StructuredSectionBlock("CLINICAL DECISION POINTS & ALTERNATIVES", r.decisionPoints, "case_sec_decisions")
                                }
                                if (r.monitoringAndEscalation.isNotBlank()) {
                                    StructuredSectionBlock("MONITORING, ESCALATION & DISPOSITION", r.monitoringAndEscalation, "case_sec_monitoring")
                                }
                                if (r.followUpAndPrevention.isNotBlank()) {
                                    StructuredSectionBlock("FOLLOW-UP & PREVENTION", r.followUpAndPrevention, "case_sec_followup")
                                }
                                StructuredSectionBlock("DOCUMENTATION SUMMARY", r.documentationSummary, "case_sec_doc")
                                if (r.learningPoints.isNotBlank()) {
                                    StructuredSectionBlock("LEARNING POINTS & PITFALLS", r.learningPoints, "case_sec_learning")
                                }

                                if (!isTestBlockActive && r.guidelineNotes.isNotBlank()) {
                                    Text(
                                        text = "Guidelines: ${r.guidelineNotes}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("tutor_case_guideline_notes")
                                    )
                                }

                                if (!isTestBlockActive && r.libraryContextBlock.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("tutor_case_library_block")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "LIBRARY CONTEXT",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = r.libraryContextBlock,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (!isTestBlockActive && !r.isGroundingFallback && r.groundingSources.isNotEmpty()) {
                                    GroundingSourcesBlock(
                                        sources = r.groundingSources,
                                        tag = "tutor_case_grounding_sources",
                                        onOpenUrl = { url -> ExternalLinkOpener.open(context, url) }
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(r.documentationSummary))
                                        Toast.makeText(context, "Documentation summary copied.", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("tutor_case_copy_doc_button")
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(id = R.string.tutor_case_copy_doc))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TestBlockAntiSpoilerBanner(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .fillMaxWidth()
            .testTag("tutor_test_block_anti_spoiler_banner")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = TEST_BLOCK_SPOILER_BLOCK_MESSAGE,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun StructuredSectionBlock(
    title: String,
    body: String,
    tag: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun GroundingSourcesBlock(
    sources: List<String>,
    tag: String,
    onOpenUrl: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "SEARCH SOURCES",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            sources.forEach { raw ->
                val (label, url) = parseGroundingSourceEntry(raw)
                Text(
                    text = "• $label",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                if (url != null) {
                    AssistChip(
                        onClick = { onOpenUrl(url) },
                        label = { Text("Open source") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    )
                }
            }
        }
    }
}

private fun parseGroundingSourceEntry(raw: String): Pair<String, String?> {
    val trimmed = raw.trim()
    val sep = trimmed.indexOf(" — ")
    return if (sep >= 0) {
        val title = trimmed.substring(0, sep).trim().ifEmpty { trimmed }
        val candidateUrl = trimmed.substring(sep + 3).trim()
        val url = candidateUrl.takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        }
        title to url
    } else if (
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed to trimmed
    } else {
        trimmed to null
    }
}
