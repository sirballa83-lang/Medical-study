package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.local.ImportedKnowledgeRemovalRecord
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.SeedNotebookData
import com.example.data.model.SearchIndexRebuildState
import com.example.srs.ReviewSchedulerMode
import com.example.ui.CloudSyncState
import com.example.ui.components.DeleteImportedItemsDialog
import com.google.firebase.FirebaseApp
import java.util.UUID

private const val APP_CHECK_DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val APP_CHECK_DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

@Composable
fun SettingsScreen(
    userDisplayName: String,
    userEmail: String,
    cloudSyncState: CloudSyncState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    vignetteCount: Int,
    notebookNoteCount: Int,
    ankiCardCount: Int,
    libraryDocumentCount: Int,
    importedNotesCount: Int,
    importedCardsCount: Int,
    deleteImportedState: RemoveImportedKnowledgeDialogState,
    lastImportedRemoval: ImportedKnowledgeRemovalRecord?,
    onOpenDeleteImportedItems: () -> Unit,
    onConfirmDeleteImportedItems: () -> Unit,
    onDismissDeleteImportedItems: () -> Unit,
    searchIndexRebuildState: SearchIndexRebuildState,
    onRebuildSearchIndex: () -> Unit,
    reviewSchedulerMode: ReviewSchedulerMode = ReviewSchedulerMode.CURRENT,
    onSelectReviewSchedulerMode: (ReviewSchedulerMode) -> Unit = {},
    qbankMcqSkippedCount: Int = 0,
    openInBrowserOnFailure: Boolean = true,
    onToggleOpenInBrowserOnFailure: (Boolean) -> Unit = {},
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("settings_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(id = R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Account, content overview, and local maintenance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Account
            item {
                Column(
                    modifier = Modifier.testTag("settings_section_account"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_account_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    AccountCloudSyncCard(
                        userDisplayName = userDisplayName,
                        userEmail = userEmail,
                        cloudSyncState = cloudSyncState,
                        onSignIn = onSignIn,
                        onSignOut = onSignOut
                    )
                }
            }

            // 2. About my content (plain text)
            item {
                Column(
                    modifier = Modifier.testTag("settings_section_about_content"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_about_content_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Database totals: $vignetteCount QBank cases · $notebookNoteCount notebook notes · $ankiCardCount Anki cards · $libraryDocumentCount library files",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("settings_about_db_counts")
                            )
                            HorizontalDivider()
                            SeedNotebookData.internalGuidelines.forEachIndexed { index, doc ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "${doc.category} — ${doc.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = doc.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    doc.keyHighlights.forEach { bullet ->
                                        Text(
                                            text = "• $bullet",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Maintenance
            item {
                Column(
                    modifier = Modifier.testTag("settings_section_maintenance"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_maintenance_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val isRebuildingIndex = searchIndexRebuildState is SearchIndexRebuildState.Rebuilding
                            OutlinedButton(
                                onClick = onRebuildSearchIndex,
                                enabled = !isRebuildingIndex,
                                modifier = Modifier
                                    .fillMaxWidth()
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
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isRebuildingIndex) {
                                        stringResource(id = R.string.rebuild_search_index_in_progress)
                                    } else {
                                        stringResource(id = R.string.rebuild_search_index_label)
                                    }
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

                            OutlinedButton(
                                onClick = onOpenDeleteImportedItems,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_delete_imported_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(id = R.string.delete_imported_items_label))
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

                            HorizontalDivider()

                            Text(
                                text = stringResource(
                                    id = R.string.settings_qbank_mcq_skipped_label,
                                    qbankMcqSkippedCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("settings_qbank_mcq_skipped_count")
                            )
                        }
                    }
                }
            }

            // 3b. Review scheduler
            item {
                Column(
                    modifier = Modifier.testTag("settings_section_review_scheduler"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_review_scheduler_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReviewSchedulerMode.entries.forEach { option ->
                                val selected = option == reviewSchedulerMode
                                val optionTag = if (option == ReviewSchedulerMode.CURRENT) {
                                    "scheduler_option_current"
                                } else {
                                    "scheduler_option_fsrs_v6"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clickable { onSelectReviewSchedulerMode(option) }
                                        .testTag(optionTag),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { onSelectReviewSchedulerMode(option) }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (option == ReviewSchedulerMode.CURRENT) {
                                            stringResource(id = R.string.settings_scheduler_current)
                                        } else {
                                            stringResource(id = R.string.settings_scheduler_fsrs_v6)
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                            Text(
                                text = stringResource(id = R.string.settings_scheduler_switch_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("scheduler_mode_notice")
                            )
                        }
                    }
                }
            }

            // 3c. Links
            item {
                Column(
                    modifier = Modifier.testTag("settings_section_links"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_links_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable { onToggleOpenInBrowserOnFailure(!openInBrowserOnFailure) }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(id = R.string.settings_open_in_browser_on_failure_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(id = R.string.settings_open_in_browser_on_failure_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = openInBrowserOnFailure,
                                onCheckedChange = onToggleOpenInBrowserOnFailure,
                                modifier = Modifier.testTag("settings_open_in_browser_on_failure_switch")
                            )
                        }
                    }
                }
            }

            // 4. Developer (debug builds only)
            if (isDebugBuild) {
                item {
                    Column(
                        modifier = Modifier.testTag("settings_section_developer"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.settings_developer_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        AppCheckDebugTokenCard()
                    }
                }
            }
        }
    }

    if (deleteImportedState !is RemoveImportedKnowledgeDialogState.Closed) {
        DeleteImportedItemsDialog(
            state = deleteImportedState,
            liveImportedNotesCount = importedNotesCount,
            liveImportedCardsCount = importedCardsCount,
            onConfirm = onConfirmDeleteImportedItems,
            onDismiss = onDismissDeleteImportedItems
        )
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
