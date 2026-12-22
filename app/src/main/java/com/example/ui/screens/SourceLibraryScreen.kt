package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.SOURCE_IMAGE_NOT_SEARCHABLE_LABEL
import com.example.data.local.SOURCE_MULTIPART_RAR_MESSAGE
import com.example.data.local.SourceDocumentEntity
import com.example.data.local.SourceFileCandidate
import com.example.data.local.SourceFileType
import com.example.data.local.SourceImportProgress
import com.example.data.local.SourceImportResult
import com.example.data.local.SourceIndexRecord
import com.example.data.local.SourceIndexingJobState
import com.example.data.local.SourceIndexingStatus
import com.example.data.local.SourceIndexingStatusStore
import com.example.data.local.SourceIndexingWorkManager
import com.example.data.local.SourceLibraryRepository
import com.example.data.local.classifySourceFile
import com.example.data.local.exceedsMaxFileSize
import com.example.data.local.formatSourceSize
import com.example.data.local.isMultiPartRarFileName
import com.example.data.local.isRarFile
import com.example.data.local.needsLargeFileWarning
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SOURCE_PICKER_MIMES = arrayOf(
    "application/pdf",
    "text/plain",
    "text/markdown",
    "text/x-markdown",
    "application/json",
    "text/csv",
    "text/comma-separated-values",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/zip",
    "application/x-zip-compressed",
    "application/vnd.rar",
    "application/x-rar-compressed",
    "image/png",
    "image/jpeg",
    "application/octet-stream"
)

private enum class SourceBannerTone {
    INFO,
    WARNING,
    ERROR
}

private data class SourceBannerMessage(
    val text: String,
    val tone: SourceBannerTone
)

private data class PendingLargeSourceBatch(
    val warningFiles: List<SourceFileCandidate>,
    val remainingQueue: List<SourceFileCandidate>,
    val skippedNote: String?
)

@Composable
fun SourceLibraryScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    repositoryOverride: SourceLibraryRepository? = null,
    statusStoreOverride: SourceIndexingStatusStore? = null
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context, repositoryOverride) {
        repositoryOverride ?: SourceLibraryRepository.create(
            context = context,
            database = MedMasteryDatabase.getInstance(context)
        )
    }
    val statusStore = remember(context, statusStoreOverride) {
        statusStoreOverride ?: SourceIndexingStatusStore(context)
    }

    val sources by repository.observeSources().collectAsStateWithLifecycle(initialValue = emptyList())
    val jobStateFlow = remember(context) {
        runCatching { SourceIndexingWorkManager.observeJobState(context) }
            .getOrDefault(flowOf(SourceIndexingJobState()))
    }
    val indexingJobState by jobStateFlow.collectAsStateWithLifecycle(initialValue = SourceIndexingJobState())
    val indexRecords = remember(sources, indexingJobState.isFinished, indexingJobState.isFailed, statusStore) {
        statusStore.getAllRecords()
    }
    var freeBytes by remember(repository) { mutableLongStateOf(repository.getAvailableFreeBytes()) }
    var activeProgress by remember { mutableStateOf<SourceImportProgress?>(null) }
    var banner by remember { mutableStateOf<SourceBannerMessage?>(null) }
    var pendingWarningBatch by remember { mutableStateOf<PendingLargeSourceBatch?>(null) }
    var sourceToDelete by remember { mutableStateOf<SourceDocumentEntity?>(null) }

    val totalBytes = remember(sources) { sources.sumOf { it.sizeBytes } }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

    fun refreshFreeSpace() {
        freeBytes = repository.getAvailableFreeBytes()
    }

    fun runImportQueue(
        queue: List<SourceFileCandidate>,
        prefixNote: String? = null
    ) {
        if (queue.isEmpty()) {
            if (!prefixNote.isNullOrBlank()) {
                banner = SourceBannerMessage(prefixNote, SourceBannerTone.WARNING)
            }
            return
        }
        scope.launch {
            var importedCount = 0
            var largeImportedCount = 0
            val failures = mutableListOf<String>()
            queue.forEachIndexed { idx, candidate ->
                activeProgress = SourceImportProgress(
                    fileName = candidate.name,
                    copiedBytes = 0L,
                    totalBytes = candidate.sizeBytes,
                    fileIndex = idx + 1,
                    totalFiles = queue.size
                )
                val result = repository.importCandidate(
                    candidate = candidate,
                    fileIndex = idx + 1,
                    totalFiles = queue.size,
                    onProgress = { progress -> activeProgress = progress }
                )
                when (result) {
                    is SourceImportResult.Imported -> {
                        importedCount++
                        if (result.largeFileWarning) largeImportedCount++
                    }
                    is SourceImportResult.RefusedTooLarge -> {
                        failures.add(
                            "\"${result.name}\" (${formatSourceSize(result.sizeBytes)}) exceeds the 3 GB per-file limit."
                        )
                    }
                    is SourceImportResult.RefusedUnsupported -> {
                        failures.add(
                            if (result.isRar) {
                                "\"${result.name}\": ${result.message ?: SOURCE_MULTIPART_RAR_MESSAGE}"
                            } else {
                                result.message ?: "\"${result.name}\" is not a supported source type."
                            }
                        )
                    }
                    is SourceImportResult.InsufficientSpace -> {
                        failures.add(
                            "Not enough free space for \"${result.name}\" (needs ${formatSourceSize(result.requiredBytes)}, ${formatSourceSize(result.availableBytes)} free)."
                        )
                    }
                    is SourceImportResult.Failed -> {
                        failures.add("\"${result.name}\": ${result.reason}")
                    }
                }
            }
            activeProgress = null
            refreshFreeSpace()

            val summaryParts = mutableListOf<String>()
            if (importedCount > 0) {
                summaryParts.add(
                    "Imported $importedCount ${if (importedCount == 1) "file" else "files"}."
                )
            }
            if (largeImportedCount > 0) {
                summaryParts.add("$largeImportedCount over 1 GB.")
            }
            if (!prefixNote.isNullOrBlank()) {
                summaryParts.add(prefixNote)
            }
            if (failures.isNotEmpty()) {
                summaryParts.add(failures.joinToString(" "))
            }
            val tone = when {
                failures.isNotEmpty() && importedCount == 0 -> SourceBannerTone.ERROR
                failures.isNotEmpty() || largeImportedCount > 0 || !prefixNote.isNullOrBlank() -> SourceBannerTone.WARNING
                else -> SourceBannerTone.INFO
            }
            banner = SourceBannerMessage(summaryParts.joinToString(" "), tone)
        }
    }

    fun prepareCandidatesForImport(
        candidates: List<SourceFileCandidate>,
        extraNote: String? = null
    ) {
        val ready = mutableListOf<SourceFileCandidate>()
        val largeWarnings = mutableListOf<SourceFileCandidate>()
        val refusedNotes = mutableListOf<String>()
        if (!extraNote.isNullOrBlank()) {
            refusedNotes.add(extraNote)
        }

        val currentFree = repository.getAvailableFreeBytes()
        freeBytes = currentFree
        var plannedBytes = 0L

        for (candidate in candidates) {
            when {
                isMultiPartRarFileName(candidate.name) -> {
                    refusedNotes.add("\"${candidate.name}\": $SOURCE_MULTIPART_RAR_MESSAGE")
                }
                classifySourceFile(candidate.name, candidate.mimeType) == null -> {
                    val detail = if (isRarFile(candidate.name, candidate.mimeType)) {
                        SOURCE_MULTIPART_RAR_MESSAGE
                    } else {
                        "Unsupported type. Choose PDF, APKG, TXT, MD, JSON, CSV, DOCX, ZIP, single-part RAR, PNG, or JPG."
                    }
                    refusedNotes.add("\"${candidate.name}\": $detail")
                }
                exceedsMaxFileSize(candidate.sizeBytes) -> {
                    refusedNotes.add(
                        "\"${candidate.name}\" (${formatSourceSize(candidate.sizeBytes)}) exceeds the 3 GB per-file limit."
                    )
                }
                candidate.sizeBytes > 0L && plannedBytes + candidate.sizeBytes > currentFree -> {
                    refusedNotes.add(
                        "Not enough free space for \"${candidate.name}\" (needs ${formatSourceSize(candidate.sizeBytes)}, ${formatSourceSize((currentFree - plannedBytes).coerceAtLeast(0L))} left)."
                    )
                }
                needsLargeFileWarning(candidate.sizeBytes) -> {
                    plannedBytes += candidate.sizeBytes.coerceAtLeast(0L)
                    largeWarnings.add(candidate)
                }
                else -> {
                    plannedBytes += candidate.sizeBytes.coerceAtLeast(0L)
                    ready.add(candidate)
                }
            }
        }

        val combinedNote = refusedNotes.takeIf { it.isNotEmpty() }?.joinToString(" ")
        if (largeWarnings.isNotEmpty()) {
            pendingWarningBatch = PendingLargeSourceBatch(
                warningFiles = largeWarnings,
                remainingQueue = ready,
                skippedNote = combinedNote
            )
        } else if (ready.isNotEmpty()) {
            runImportQueue(ready, prefixNote = combinedNote)
        } else if (!combinedNote.isNullOrBlank()) {
            banner = SourceBannerMessage(combinedNote, SourceBannerTone.ERROR)
        } else {
            banner = SourceBannerMessage(
                "No supported source files were found.",
                SourceBannerTone.WARNING
            )
        }
    }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val candidate = repository.inspectDocumentUri(uri)
                if (candidate == null) {
                    banner = SourceBannerMessage(
                        "Could not read the selected file.",
                        SourceBannerTone.ERROR
                    )
                } else {
                    prepareCandidatesForImport(listOf(candidate))
                }
            }
        }
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            scope.launch {
                val scan = repository.scanFolderTree(treeUri)
                val notes = mutableListOf<String>()
                if (scan.skippedRarCount > 0) {
                    notes.add("Skipped ${scan.skippedRarCount} multi-part RAR ${if (scan.skippedRarCount == 1) "file" else "files"}. $SOURCE_MULTIPART_RAR_MESSAGE")
                }
                if (scan.skippedUnsupportedCount > 0) {
                    notes.add("Skipped ${scan.skippedUnsupportedCount} unsupported ${if (scan.skippedUnsupportedCount == 1) "file" else "files"}.")
                }
                prepareCandidatesForImport(
                    candidates = scan.supported,
                    extraNote = notes.takeIf { it.isNotEmpty() }?.joinToString(" ")
                )
            }
        }
    }

    val isImporting = activeProgress != null

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("source_library_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header with back button
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("source_library_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to library"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Source Library",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "PDF, APKG, TXT, MD, JSON, CSV, DOCX, ZIP, RAR & Images",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Storage summary card
            item(key = "storage_summary") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("source_library_storage_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Storage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Total size: ${formatSourceSize(totalBytes)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("source_library_total_size")
                                )
                            }
                            Text(
                                text = "${sources.size} ${if (sources.size == 1) "file" else "files"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Device free space: ${formatSourceSize(freeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("source_library_free_space")
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "For reference only. Files are copied to this device and never bundled into the app.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Import actions row
            item(key = "import_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { openFileLauncher.launch(SOURCE_PICKER_MIMES) },
                        enabled = !isImporting,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("source_library_import_file_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import file")
                    }
                    OutlinedButton(
                        onClick = { openFolderLauncher.launch(null) },
                        enabled = !isImporting,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("source_library_import_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import folder")
                    }
                }
            }

            // Active chunked copy progress
            activeProgress?.let { progress ->
                item(key = "progress") {
                    val label = if (progress.totalBytes > 0L) {
                        "Copying ${progress.fileIndex}/${progress.totalFiles}: \"${progress.fileName}\" (${formatSourceSize(progress.copiedBytes)} / ${formatSourceSize(progress.totalBytes)})"
                    } else {
                        "Copying ${progress.fileIndex}/${progress.totalFiles}: \"${progress.fileName}\" (${formatSourceSize(progress.copiedBytes)})"
                    }
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("source_library_progress_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (progress.totalBytes > 0L) {
                                LinearProgressIndicator(
                                    progress = {
                                        (progress.copiedBytes.toFloat() / progress.totalBytes.toFloat())
                                            .coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }

            // Status / warning / error banner
            banner?.let { status ->
                item(key = "banner") {
                    val containerColor = when (status.tone) {
                        SourceBannerTone.INFO -> MaterialTheme.colorScheme.tertiaryContainer
                        SourceBannerTone.WARNING -> MaterialTheme.colorScheme.secondaryContainer
                        SourceBannerTone.ERROR -> MaterialTheme.colorScheme.errorContainer
                    }
                    val contentColor = when (status.tone) {
                        SourceBannerTone.INFO -> MaterialTheme.colorScheme.onTertiaryContainer
                        SourceBannerTone.WARNING -> MaterialTheme.colorScheme.onSecondaryContainer
                        SourceBannerTone.ERROR -> MaterialTheme.colorScheme.onErrorContainer
                    }
                    val icon = when (status.tone) {
                        SourceBannerTone.INFO -> Icons.Default.Storage
                        SourceBannerTone.WARNING -> Icons.Default.WarningAmber
                        SourceBannerTone.ERROR -> Icons.Default.ErrorOutline
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = containerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("source_library_status_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = status.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = contentColor,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { banner = null },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss message",
                                    tint = contentColor
                                )
                            }
                        }
                    }
                }
            }

            item(key = "list_header") {
                Text(
                    text = "Imported Sources (${sources.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (sources.isEmpty()) {
                item(key = "empty") {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("source_library_empty_state")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "No source files imported yet",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Import PDF, APKG, TXT, MD, JSON, CSV, DOCX, ZIP, single-part RAR, or PNG/JPG images from your phone. Files over 1 GB show a warning; files over 3 GB are refused.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(items = sources, key = { it.id }) { doc ->
                    SourceDocumentRowCard(
                        document = doc,
                        formattedDate = dateFormatter.format(Date(doc.importedAt)),
                        indexRecord = indexRecords[doc.id],
                        onDeleteClick = { sourceToDelete = doc }
                    )
                }
            }
        }
    }

    pendingWarningBatch?.let { pending ->
        val details = pending.warningFiles.joinToString("\n") {
            "• ${it.name} (${formatSourceSize(it.sizeBytes)})"
        }
        AlertDialog(
            onDismissRequest = {
                pendingWarningBatch = null
                if (pending.remainingQueue.isNotEmpty()) {
                    runImportQueue(pending.remainingQueue, prefixNote = pending.skippedNote)
                }
            },
            title = { Text("Large file warning") },
            text = {
                Text(
                    "The following ${if (pending.warningFiles.size == 1) "file is" else "files are"} larger than 1 GB and will be copied into app storage:\n\n$details\n\nContinue importing?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingWarningBatch = null
                        runImportQueue(
                            queue = pending.remainingQueue + pending.warningFiles,
                            prefixNote = pending.skippedNote
                        )
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("source_library_large_warning_confirm")
                ) {
                    Text("Import anyway")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingWarningBatch = null
                        if (pending.remainingQueue.isNotEmpty()) {
                            runImportQueue(pending.remainingQueue, prefixNote = pending.skippedNote)
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("source_library_large_warning_cancel")
                ) {
                    Text("Skip")
                }
            },
            modifier = Modifier.testTag("source_library_large_warning_dialog")
        )
    }

    sourceToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { sourceToDelete = null },
            title = { Text("Delete source file?") },
            text = {
                Text(
                    "Remove \"${target.name}\" (${formatSourceSize(target.sizeBytes)}) from your source library? Only this copied file will be deleted. Other sources, library documents, and Anki cards stay untouched."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        sourceToDelete = null
                        scope.launch {
                            repository.deleteSource(target)
                            statusStore.removeRecord(target.id)
                            refreshFreeSpace()
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("source_library_delete_confirm")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { sourceToDelete = null },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Cancel")
                }
            },
            modifier = Modifier.testTag("source_library_delete_dialog")
        )
    }
}

@Composable
private fun SourceDocumentRowCard(
    document: SourceDocumentEntity,
    formattedDate: String,
    indexRecord: SourceIndexRecord?,
    onDeleteClick: () -> Unit
) {
    val fileType = classifySourceFile(document.name, document.mimeType)
    val icon = when (fileType) {
        SourceFileType.PDF -> Icons.Default.PictureAsPdf
        SourceFileType.APKG -> Icons.Default.Style
        SourceFileType.ZIP,
        SourceFileType.RAR -> Icons.Default.FolderZip
        SourceFileType.TXT,
        SourceFileType.MD,
        SourceFileType.JSON,
        SourceFileType.CSV,
        SourceFileType.DOCX -> Icons.Default.Description
        SourceFileType.PNG,
        SourceFileType.JPG -> Icons.Default.Image
        null -> Icons.Default.Storage
    }
    val badge = fileType?.badge ?: "FILE"
    val statusNote = when {
        fileType?.isImage == true -> {
            indexRecord?.message?.takeIf { it.isNotBlank() } ?: SOURCE_IMAGE_NOT_SEARCHABLE_LABEL
        }
        indexRecord != null && indexRecord.message.isNotBlank() -> indexRecord.message
        else -> null
    }
    val statusColor = when {
        fileType?.isImage == true -> MaterialTheme.colorScheme.secondary
        indexRecord?.status == SourceIndexingStatus.FAILED -> MaterialTheme.colorScheme.error
        indexRecord?.status == SourceIndexingStatus.NEEDS_OCR -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("source_library_item_${document.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = badge,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = document.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50.dp)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = formatSourceSize(document.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("source_library_item_size_${document.id}")
                    )
                }
                Text(
                    text = "Imported $formattedDate",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!statusNote.isNullOrBlank()) {
                    Text(
                        text = statusNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.testTag("source_library_item_status_${document.id}")
                    )
                }
            }
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("source_library_delete_${document.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete ${document.name}",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
