package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import com.example.data.ai.AiEvidenceProvenance
import com.example.data.ai.EvidenceAccessLevel
import com.example.data.ai.EvidenceAuthenticityStatus
import com.example.data.ai.RetrievedEvidenceReference
import com.example.ui.util.ExternalLinkOpener

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpandableEvidenceDetailsCard(
    provenance: AiEvidenceProvenance,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by remember(provenance) { mutableStateOf(false) }

    val validationReport = provenance.clinicalValidationReport
    val summaryChipLabel = remember(provenance) {
        buildString {
            val parts = buildList {
                validationReport?.summaryChips?.take(2)?.forEach { add(it) }
                if (provenance.usedFallbackModel) add("Fallback model")
                if (provenance.externalRetrievalUnavailable) add("External unavailable")
                if (provenance.fullTextRetrievedCount > 0) add("${provenance.fullTextRetrievedCount} full text")
                if (provenance.abstractOnlyCount > 0) add("${provenance.abstractOnlyCount} abstract only")
                if (provenance.snippetOnlyWarning && provenance.fullTextRetrievedCount == 0 && provenance.abstractOnlyCount == 0) {
                    add("Snippet/metadata only")
                }
                if (provenance.verifiedOfficialCount > 0) add("${provenance.verifiedOfficialCount} official")
                if (provenance.librarySupported) add("Local library")
                if (provenance.guidelineConflicts.isNotEmpty()) add("${provenance.guidelineConflicts.size} conflict(s)")
                if (provenance.rejectedUnverifiedCount > 0) add("${provenance.rejectedUnverifiedCount} rejected")
                if (provenance.retrievalFromCache) add("Cached")
            }.distinct()
            append(
                if (parts.isEmpty()) "Evidence details · Review required"
                else parts.joinToString(" · ")
            )
        }
    }

    val hasWarning = provenance.usedFallbackModel ||
        provenance.externalRetrievalUnavailable ||
        provenance.guidelineConflicts.isNotEmpty() ||
        provenance.rejectedUnverifiedCount > 0 ||
        validationReport?.hasCriticalFindings == true ||
        validationReport?.answerKeyMismatchDetected == true

    Surface(
        color = if (hasWarning) {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        },
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_evidence_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("${testTagPrefix}_evidence_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = summaryChipLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Hide evidence details" else "Show evidence details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = validationReport?.disclaimerNote
                            ?: "Clinical review required: automated retrieval and matching do not guarantee clinical accuracy.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (validationReport != null) {
                        Surface(
                            color = if (validationReport.hasCriticalFindings || validationReport.answerKeyMismatchDetected) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("${testTagPrefix}_validation_summary")
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Validation: ${validationReport.status.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (validationReport.hasCriticalFindings) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                if (validationReport.summaryChips.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        validationReport.summaryChips.forEach { chip ->
                                            MiniEvidenceChip(
                                                label = chip,
                                                isError = chip.contains("mismatch", ignoreCase = true) ||
                                                    chip.contains("Conflicting", ignoreCase = true) ||
                                                    chip.contains("certainty", ignoreCase = true)
                                            )
                                        }
                                    }
                                }
                                validationReport.findings.take(6).forEach { finding ->
                                    Text(
                                        text = "• ${finding.summaryLabel}: ${finding.detail}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (finding.severity == com.example.data.ai.ValidationSeverity.CRITICAL) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (provenance.externalRetrievalUnavailable) {
                        Text(
                            text = "External medical databases could not be reached. Verify against current official guidelines.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    provenance.claimVerificationSummary?.takeIf { it.summaryNote.isNotBlank() }?.let { claimSummary ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = claimSummary.summaryNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }

                    if (provenance.guidelineConflicts.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("${testTagPrefix}_evidence_conflicts")
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WarningAmber,
                                        contentDescription = "Guideline conflict warning",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Conflicting guidelines identified",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                provenance.guidelineConflicts.forEach { conflict ->
                                    Text(
                                        text = conflict.toDisplayText(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    provenance.externalReferences.forEachIndexed { idx, ref ->
                        EvidenceReferenceRow(
                            ref = ref,
                            onOpenUrl = { url -> ExternalLinkOpener.open(context, url) },
                            modifier = Modifier.testTag("${testTagPrefix}_evidence_ref_$idx")
                        )
                    }

                    if (provenance.externalReferences.isEmpty() && provenance.librarySources.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Local library sources",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            provenance.librarySources.forEach { src ->
                                Text(
                                    text = "• $src",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvidenceReferenceRow(
    ref: RetrievedEvidenceReference,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeHttpUrl = ref.sourceUrl.trim().takeIf {
        it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraSmall,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SelectionContainer {
                Text(
                    text = ref.officialTitle.ifBlank { "Untitled source" },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            val metaLine = buildList {
                if (ref.issuingOrganization.isNotBlank()) add(ref.issuingOrganization)
                if (ref.publicationDate.isNotBlank()) add("Pub: ${ref.publicationDate}")
                if (ref.lastUpdatedDate.isNotBlank() && ref.lastUpdatedDate != ref.publicationDate) {
                    add("Updated: ${ref.lastUpdatedDate}")
                }
                if (ref.publicationDate.isBlank() && ref.lastUpdatedDate.isBlank()) add("Date unknown")
                if (ref.doiOrPmid.isNotBlank()) add(ref.doiOrPmid)
            }.joinToString(" · ")
            Text(
                text = metaLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MiniEvidenceChip(ref.authorityTier.shortLabel)
                MiniEvidenceChip(ref.accessLevel.label, emphasize = ref.accessLevel.isFullText)
                MiniEvidenceChip(
                    ref.authenticityStatus.label,
                    isError = ref.authenticityStatus == EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION
                )
                MiniEvidenceChip(
                    ref.freshnessStatus.label,
                    isError = ref.freshnessStatus.isSupersededLike || ref.freshnessStatus.isOutdatedLike
                )
            }

            if (ref.pageOrSectionNumber.isNotBlank()) {
                Text(
                    text = "Section: ${ref.pageOrSectionNumber}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (ref.retrievedPassage.isNotBlank() &&
                ref.accessLevel != EvidenceAccessLevel.METADATA_ONLY &&
                !ref.accessLevel.isInaccessible
            ) {
                SelectionContainer {
                    Text(
                        text = ref.retrievedPassage.take(360),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (ref.freshnessNote.isNotBlank() && (ref.freshnessStatus.needsCurrencyWarning || ref.freshnessStatus.isUnknown)) {
                Text(
                    text = ref.freshnessNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (safeHttpUrl != null) {
                TextButton(
                    onClick = { onOpenUrl(safeHttpUrl) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open original source",
                        modifier = Modifier
                            .size(16.dp)
                            .padding(end = 2.dp)
                    )
                    Text(
                        text = "Open source",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniEvidenceChip(
    label: String,
    emphasize: Boolean = false,
    isError: Boolean = false
) {
    Surface(
        color = when {
            isError -> MaterialTheme.colorScheme.errorContainer
            emphasize -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = when {
                isError -> MaterialTheme.colorScheme.onErrorContainer
                emphasize -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
