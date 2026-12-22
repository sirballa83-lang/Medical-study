package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.local.TutorCaseCodec
import com.example.data.local.TutorCaseEntity
import com.example.data.local.TutorCaseMode
import com.example.data.model.AI_GENERATED_NOTICE
import com.example.data.model.AmbiguityStatus
import com.example.data.model.QuestionIntent
import com.example.data.model.sanitizeUpToDateReferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TutorCasesPanel(
    cases: List<TutorCaseEntity>,
    searchQuery: String,
    saveErrorsById: Map<String, String>,
    savingCaseIds: Set<String>,
    isTestBlockActive: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSaveToQBank: (String) -> Unit,
    onDeleteCase: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("tutor_cases_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isTestBlockActive) {
            item(key = "anti_spoiler_banner", contentType = "banner") {
                TestBlockAntiSpoilerBanner()
            }
        }

        item(key = "tutor_cases_header", contentType = "header") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutor_cases_header_card")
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
                            text = stringResource(id = R.string.tutor_cases_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = "${cases.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .testTag("tutor_cases_count_badge")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = {
                            Text(stringResource(id = R.string.tutor_cases_search_placeholder))
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("tutor_cases_search_clear")
                                ) {
                                    Icon(
                                        Icons.Default.Clear,
                                        contentDescription = stringResource(id = R.string.reader_search_close_cd)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus()
                            .testTag("tutor_cases_search_input")
                    )
                }
            }
        }

        if (cases.isEmpty()) {
            item(key = "tutor_cases_empty", contentType = "empty") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutor_cases_empty_state")
                ) {
                    Text(
                        text = if (searchQuery.isNotBlank()) {
                            stringResource(id = R.string.tutor_cases_no_matches)
                        } else {
                            stringResource(id = R.string.tutor_cases_empty)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(
                items = cases,
                key = { it.id },
                contentType = { it.mode }
            ) { item ->
                TutorCaseCard(
                    item = item,
                    saveError = saveErrorsById[item.id],
                    isSaving = item.id in savingCaseIds,
                    isTestBlockActive = isTestBlockActive,
                    onSaveToQBank = { onSaveToQBank(item.id) },
                    onDelete = { onDeleteCase(item.id) }
                )
            }
        }
    }
}

@Composable
private fun TutorCaseCard(
    item: TutorCaseEntity,
    saveError: String?,
    isSaving: Boolean,
    isTestBlockActive: Boolean,
    onSaveToQBank: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    val dateLabel = remember(item.createdAt) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(item.createdAt))
    }
    val subjectTrack = remember(item.fullResponseJson) {
        TutorCaseCodec.parseSubjectTrack(item.fullResponseJson)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tutor_case_card_${item.id}")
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = if (item.mode == TutorCaseMode.DRILL) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            text = item.mode,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (item.mode == TutorCaseMode.DRILL) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (subjectTrack != null) {
                        Text(
                            text = subjectTrack.shortName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tutor_case_delete_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(id = R.string.tutor_cases_delete_cd),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Text(
                text = AI_GENERATED_NOTICE,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = item.topic.ifBlank { item.mode },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("tutor_case_topic_${item.id}")
            )

            SelectionContainer {
                Text(
                    text = item.stemOrCase,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("tutor_case_toggle_details_${item.id}")
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(if (expanded) "Hide details" else "Show details")
            }

            if (expanded) {
                HorizontalDivider()
                if (isTestBlockActive && item.mode == TutorCaseMode.DRILL) {
                    TestBlockAntiSpoilerBanner()
                } else if (item.mode == TutorCaseMode.DRILL) {
                    val options = remember(item.optionsJson) { TutorCaseCodec.parseOptions(item.optionsJson) }
                    val details = remember(item.fullResponseJson) { TutorCaseCodec.parseDrillDetails(item.fullResponseJson) }
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            options.forEach { opt ->
                                val isAnswer = opt.letter.equals(item.answerLetter, ignoreCase = true)
                                Text(
                                    text = "${opt.letter}. ${opt.text}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isAnswer) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isAnswer) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                            if (item.answerLetter.isNotBlank()) {
                                Text(
                                    text = "Answer: ${item.answerLetter}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (details != null) {
                                val metaParts = buildList {
                                    add(details.reasoningLevel.label)
                                    if (details.questionIntent != QuestionIntent.UNSPECIFIED) {
                                        add(details.questionIntent.label)
                                    }
                                    add(details.clinicalCertainty.label)
                                }
                                Text(
                                    text = metaParts.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                val savedProvLabel = details.evidenceProvenance?.provenanceLabel
                                    ?: if (details.isGroundingFallback) {
                                        EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED.label
                                    } else {
                                        null
                                    }
                                if (!savedProvLabel.isNullOrBlank()) {
                                    Text(
                                        text = "Evidence provenance: $savedProvLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (details.isGroundingFallback) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.testTag("tutor_case_saved_provenance_${item.id}")
                                    )
                                }
                                if (details.questionLeadIn.isNotBlank() &&
                                    !item.stemOrCase.contains(details.questionLeadIn, ignoreCase = true)
                                ) {
                                    CaseDetailRow("Question Lead-In", details.questionLeadIn)
                                }
                                if (details.ambiguityStatus != AmbiguityStatus.VALID_SINGLE_BEST_ANSWER ||
                                    details.ambiguityReason.isNotBlank() ||
                                    details.parallelInterventionsNote.isNotBlank() ||
                                    details.isGroundingFallback ||
                                    !details.isClinicallyVerified
                                ) {
                                    val statusText = buildList {
                                        add(details.ambiguityStatus.label)
                                        if (details.ambiguityReason.isNotBlank()) add(details.ambiguityReason)
                                        if (details.parallelInterventionsNote.isNotBlank()) {
                                            add("Parallel actions: ${details.parallelInterventionsNote}")
                                        }
                                        details.clinicalValidationWarnings.forEach { add(it) }
                                    }.distinct().joinToString("\n")
                                    CaseDetailRow("Clinical Reasoning & Verification", sanitizeUpToDateReferences(statusText))
                                }
                                if (details.diagnosisAndMechanism.isNotBlank()) {
                                    CaseDetailRow("Diagnosis & Mechanism", details.diagnosisAndMechanism)
                                }
                                if (details.distractorEliminations.isNotEmpty()) {
                                    val detailsMap = details.distractorDetails.associateBy { it.letter.uppercase() }
                                    val distractorText = details.distractorEliminations
                                        .filterNot { it.letter.equals(item.answerLetter, ignoreCase = true) }
                                        .joinToString("\n") { note ->
                                            val d = detailsMap[note.letter.uppercase()]
                                            if (d != null && (d.whyWrongHere.isNotBlank() || d.whyTempting.isNotBlank())) {
                                                buildString {
                                                    append("${note.letter}: ")
                                                    if (d.whyWrongHere.isNotBlank()) append(d.whyWrongHere).append(" ")
                                                    if (d.whyTempting.isNotBlank()) append("Why tempting: ${d.whyTempting} ")
                                                    append("Correct if: ${note.whenCorrect}")
                                                }
                                            } else {
                                                "${note.letter}: ${note.whenCorrect}"
                                            }
                                        }
                                    if (distractorText.isNotBlank()) {
                                        CaseDetailRow("Distractor Elimination", sanitizeUpToDateReferences(distractorText))
                                    }
                                }
                                if (details.threeWayDiscrimination.isNotBlank()) {
                                    CaseDetailRow("Three-Way Discrimination", details.threeWayDiscrimination)
                                }
                                if (details.doseAndMonitoring.isNotBlank()) {
                                    CaseDetailRow("Dose & Monitoring", details.doseAndMonitoring)
                                }
                                if (details.pearl.isNotBlank()) {
                                    CaseDetailRow("Pearl", details.pearl)
                                }
                                if (details.guidelineSource.isNotBlank()) {
                                    Text(
                                        text = "Source: ${details.guidelineSource}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val report = remember(item.fullResponseJson) {
                        TutorCaseCodec.parseCaseAnalysisReport(item.fullResponseJson)
                    }
                    if (report != null) {
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val caseProv = report.resolvedProvenance()
                                Text(
                                    text = "Evidence provenance: ${caseProv.provenanceLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (caseProv.usedFallbackModel) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.testTag("tutor_case_saved_provenance_${item.id}")
                                )
                                ExpandableEvidenceDetailsCard(
                                    provenance = caseProv,
                                    testTagPrefix = "tutor_case_saved_${item.id}"
                                )
                                if (report.problemRepresentation.isNotBlank()) {
                                    CaseDetailRow("Problem Representation", report.problemRepresentation)
                                }
                                if (report.clinicalCertaintySummary.isNotBlank()) {
                                    CaseDetailRow("Clinical Certainty", report.clinicalCertaintySummary)
                                }
                                if (report.missingVariablesNote.isNotBlank()) {
                                    CaseDetailRow("Missing Information", report.missingVariablesNote)
                                }
                                if (report.validationWarnings.isNotEmpty()) {
                                    CaseDetailRow(
                                        "Validation Warnings",
                                        report.validationWarnings.joinToString("\n") { "• $it" }
                                    )
                                }
                                CaseDetailRow("Triage & Red Flags", report.triageAndRedFlags)
                                if (report.dominantSyndrome.isNotBlank()) {
                                    CaseDetailRow("Dominant Syndrome", report.dominantSyndrome)
                                }
                                if (report.mostLikelyDiagnosisAndCertainty.isNotBlank()) {
                                    CaseDetailRow("Most Likely Diagnosis & Certainty", report.mostLikelyDiagnosisAndCertainty)
                                }
                                CaseDetailRow("History", report.history)
                                CaseDetailRow("Examination & Vitals", report.examinationWithVitals)
                                CaseDetailRow("Differential", report.differential)
                                if (report.findingsInterpretation.isNotBlank()) {
                                    CaseDetailRow("Findings Interpretation", report.findingsInterpretation)
                                }
                                CaseDetailRow("Investigations in Tiers", report.investigationsInTiers)
                                CaseDetailRow("Severity Classification", report.severityClassification)
                                CaseDetailRow("Management Phases", report.managementPhasesWithTimeTargets)
                                if (report.decisionPoints.isNotBlank()) {
                                    CaseDetailRow("Decision Points", report.decisionPoints)
                                }
                                if (report.monitoringAndEscalation.isNotBlank()) {
                                    CaseDetailRow("Monitoring & Escalation", report.monitoringAndEscalation)
                                }
                                if (report.followUpAndPrevention.isNotBlank()) {
                                    CaseDetailRow("Follow-up & Prevention", report.followUpAndPrevention)
                                }
                                CaseDetailRow("Documentation Summary", report.documentationSummary)
                                if (report.learningPoints.isNotBlank()) {
                                    CaseDetailRow("Learning Points & Pitfalls", report.learningPoints)
                                }
                                if (report.guidelineNotes.isNotBlank()) {
                                    Text(
                                        text = "Guidelines: ${report.guidelineNotes}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!saveError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutor_case_save_error_${item.id}")
                ) {
                    Text(
                        text = saveError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (item.savedToQbank) {
                OutlinedButton(
                    onClick = {},
                    enabled = false,
                    colors = ButtonDefaults.outlinedButtonColors(
                        disabledContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        disabledContentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("tutor_case_save_qbank_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.BookmarkAdded,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.tutor_cases_saved_to_qbank))
                }
            } else {
                Button(
                    onClick = onSaveToQBank,
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("tutor_case_save_qbank_${item.id}")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Default.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(stringResource(id = R.string.tutor_cases_save_to_qbank))
                }
            }
        }
    }
}

@Composable
private fun CaseDetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
