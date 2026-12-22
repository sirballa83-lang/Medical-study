package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.util.ExternalLinkOpener
import com.example.data.local.VignetteCaseDetailEntity
import com.example.data.local.VignetteCaseDetailStatus
import com.example.data.local.VignetteCitationAuditEntity
import com.example.data.local.VignetteCitationAuditStatus
import com.example.data.model.CaseDetailJsonCodec
import com.example.data.model.QuestionBatchImportReport
import com.example.data.model.effectiveVerificationStatus

@Composable
fun QuestionBatchImportReportDialog(
    report: QuestionBatchImportReport,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("question_import_report_dialog"),
        title = {
            Text(
                text = stringResource(R.string.qbank_import_report_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.qbank_import_report_file, report.fileName),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                if (!report.fatalError.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Import error",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = report.fatalError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(
                                R.string.qbank_import_report_summary,
                                report.totalItemsInFile,
                                report.importedCount,
                                report.replacedCount,
                                report.skippedCount,
                                report.rejected.size
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (report.rejected.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.qbank_import_report_rejected_header, report.rejected.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    report.rejected.forEach { item ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val label = buildString {
                                    append("Item #${item.itemIndex + 1}")
                                    if (item.questionId.isNotBlank()) append(" (${item.questionId})")
                                    if (item.title.isNotBlank()) append(": ${item.title}")
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                item.reasons.forEach { reason ->
                                    Text(
                                        text = "• $reason",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                if (report.citationWarnings.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.qbank_import_report_citations_header, report.citationWarnings.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        text = stringResource(R.string.qbank_import_report_citations_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    report.citationWarnings.forEach { warning ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val label = buildString {
                                    append(warning.questionId)
                                    if (warning.title.isNotBlank()) append(" · ${warning.title}")
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = warning.summary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("question_import_report_close_button")
            ) {
                Text(stringResource(R.string.action_done))
            }
        }
    )
}

@Composable
fun VignetteGovernanceBanner(
    vignetteId: String,
    detail: VignetteCaseDetailEntity?,
    citationAudit: VignetteCitationAuditEntity?,
    onMarkVerifiedClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = effectiveVerificationStatus(detail)
    val isVerified = status == VignetteCaseDetailStatus.CLINICIAN_VERIFIED
    val isRetired = status == VignetteCaseDetailStatus.RETIRED
    val hasUnverifiedCitation =
        citationAudit?.citationStatus == VignetteCitationAuditStatus.UNVERIFIED_CITATION

    val statusContainerColor = when (status) {
        VignetteCaseDetailStatus.CLINICIAN_VERIFIED -> MaterialTheme.colorScheme.tertiaryContainer
        VignetteCaseDetailStatus.RETIRED -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val statusContentColor = when (status) {
        VignetteCaseDetailStatus.CLINICIAN_VERIFIED -> MaterialTheme.colorScheme.onTertiaryContainer
        VignetteCaseDetailStatus.RETIRED -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusLabel = when (status) {
        VignetteCaseDetailStatus.CLINICIAN_VERIFIED -> stringResource(R.string.qbank_status_clinician_verified)
        VignetteCaseDetailStatus.RETIRED -> stringResource(R.string.qbank_status_retired)
        else -> stringResource(R.string.qbank_status_draft)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .fillMaxWidth()
            .testTag("vignette_governance_banner_$vignetteId")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        color = statusContainerColor,
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.testTag("vignette_status_badge_$vignetteId")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isVerified) Icons.Default.Verified else Icons.Default.EditNote,
                                contentDescription = statusLabel,
                                tint = statusContentColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = statusContentColor
                            )
                        }
                    }

                    if (hasUnverifiedCitation) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.testTag("vignette_citation_audit_badge_$vignetteId")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = stringResource(R.string.qbank_citation_unverified),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(R.string.qbank_citation_unverified),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }

                if (!isVerified && !isRetired) {
                    OutlinedButton(
                        onClick = onMarkVerifiedClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vignette_mark_verified_button_$vignetteId")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(R.string.qbank_mark_verified_button),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (isVerified && detail != null && detail.verifiedBy.isNotBlank()) {
                val formattedDate = CaseDetailJsonCodec.formatVerifiedDate(detail.verifiedOn)
                val metaText = if (formattedDate.isNotBlank()) {
                    stringResource(R.string.qbank_verified_meta, detail.verifiedBy, formattedDate)
                } else {
                    stringResource(R.string.qbank_verified_meta_nodate, detail.verifiedBy)
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            val flaggedList = remember(citationAudit?.flaggedCitationsJson) {
                CaseDetailJsonCodec.parseStringList(citationAudit?.flaggedCitationsJson.orEmpty())
            }
            val provenanceLabel = remember(detail?.sourceFile, flaggedList) {
                flaggedList.firstOrNull { it.startsWith("provenance:") }
                    ?.removePrefix("provenance:")
                    ?.trim()
                    ?: detail?.sourceFile
                        ?.split("|")
                        ?.map { it.trim() }
                        ?.firstOrNull { part ->
                            part.contains("Google Search", ignoreCase = true) ||
                                part.contains("Library", ignoreCase = true) ||
                                part.contains("Model Only", ignoreCase = true) ||
                                part.contains("Fallback Model", ignoreCase = true) ||
                                part.contains("Evidence Retrieval", ignoreCase = true)
                        }
            }
            val retrievedSources = remember(flaggedList) {
                flaggedList.filter { it.startsWith("source:") }
                    .map { it.removePrefix("source:").trim() }
                    .filter { it.isNotEmpty() }
            }

            if (!provenanceLabel.isNullOrBlank()) {
                Surface(
                    color = if (provenanceLabel.contains("Fallback", ignoreCase = true)) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = MaterialTheme.shapes.extraSmall,
                    modifier = Modifier.testTag("vignette_provenance_badge_$vignetteId")
                ) {
                    Text(
                        text = provenanceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (provenanceLabel.contains("Fallback", ignoreCase = true)) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            if (hasUnverifiedCitation && !citationAudit?.summary.isNullOrBlank()) {
                Text(
                    text = citationAudit!!.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val extendedEvidenceItems = remember(flaggedList) {
                flaggedList.filter {
                    it.startsWith("ref:") ||
                        it.startsWith("conflict:") ||
                        it.startsWith("claim_check:") ||
                        it.startsWith("access_warning:") ||
                        it.startsWith("validation_status:") ||
                        it.startsWith("validation_chip:") ||
                        it.startsWith("validation_finding:")
                }
            }
            var showAuditEvidence by remember(vignetteId) { mutableStateOf(false) }
            val context = LocalContext.current

            if (retrievedSources.isNotEmpty() || extendedEvidenceItems.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.testTag("vignette_provenance_sources_$vignetteId")
                ) {
                    retrievedSources.take(4).forEach { src ->
                        Text(
                            text = "• Source: $src",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (extendedEvidenceItems.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable { showAuditEvidence = !showAuditEvidence }
                                .testTag("vignette_evidence_toggle_$vignetteId")
                        ) {
                            Text(
                                text = if (showAuditEvidence) {
                                    "Hide saved evidence details (${extendedEvidenceItems.size})"
                                } else {
                                    "Show saved evidence details (${extendedEvidenceItems.size})"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        AnimatedVisibility(visible = showAuditEvidence) {
                            Column(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                extendedEvidenceItems.forEach { entry ->
                                    val cleanEntry = entry
                                        .removePrefix("ref:")
                                        .removePrefix("conflict:")
                                        .removePrefix("claim_check:")
                                        .removePrefix("access_warning:")
                                        .removePrefix("validation_status:")
                                        .removePrefix("validation_chip:")
                                        .removePrefix("validation_finding:")
                                        .trim()
                                    val urlMatch = Regex("""https?://\S+""").find(cleanEntry)?.value
                                        ?.trimEnd('.', ',', ';', ')')
                                    Text(
                                        text = "• $cleanEntry",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.startsWith("conflict:") ||
                                            entry.startsWith("access_warning:") ||
                                            entry.contains("[CRITICAL]")
                                        ) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    if (urlMatch != null) {
                                        TextButton(
                                            onClick = { ExternalLinkOpener.open(context, urlMatch) },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("Open source", style = MaterialTheme.typography.labelSmall)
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

@Composable
fun MarkVignetteVerifiedDialog(
    vignetteTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var verifiedByName by remember { mutableStateOf("") }
    val trimmed = verifiedByName.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mark_verified_dialog"),
        title = {
            Text(
                text = stringResource(R.string.qbank_mark_verified_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (vignetteTitle.isNotBlank()) {
                    Text(
                        text = vignetteTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = stringResource(R.string.qbank_mark_verified_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = verifiedByName,
                    onValueChange = { verifiedByName = it },
                    label = { Text(stringResource(R.string.qbank_verified_by_label)) },
                    placeholder = { Text(stringResource(R.string.qbank_verified_by_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("mark_verified_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("mark_verified_confirm_button")
            ) {
                Text(stringResource(R.string.qbank_mark_verified_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("mark_verified_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
