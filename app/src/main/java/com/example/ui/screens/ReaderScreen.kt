package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AndroidPdfDocumentSession
import com.example.data.local.DocumentBookmarkEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.PDF_PAGE_ERROR_MESSAGE
import com.example.data.local.PdfDocumentSession
import com.example.data.local.PdfPageRenderState
import com.example.data.local.PdfPageWindowCache
import com.example.data.model.AnkiCardTrack
import com.example.data.model.LibrarySubjects
import com.example.data.model.MAX_LIBRARY_NOTE_CHARS
import com.example.data.model.PAGE_VIEW_NOTE_HINT
import com.example.data.model.ReaderFontSize
import com.example.data.model.ReaderViewMode
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.formatLibrarySourceLabel
import com.example.ui.components.EditLibraryNoteDialog
import com.example.ui.components.LibraryNoteCard
import com.example.ui.components.MakeAnkiCardFromNoteDialog
import com.example.ui.components.SaveLibraryNoteDialog
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(
    document: DocumentEntity?,
    pages: List<DocumentPageEntity>,
    bookmarks: List<DocumentBookmarkEntity>,
    documentNotes: List<NotebookNoteEntity>,
    documentsById: Map<String, DocumentEntity>,
    initialPageOverride: Int?,
    onBack: () -> Unit,
    onUpdateLastPageRead: (documentId: String, page: Int) -> Unit,
    onToggleBookmark: (documentId: String, page: Int) -> Unit,
    onSaveNote: (document: DocumentEntity, page: Int, selectedText: String, comment: String) -> Unit,
    onUpdateNote: (noteId: String, excerpt: String, comment: String) -> Unit,
    onDeleteNote: (noteId: String) -> Unit,
    onCreateAnkiCard: (note: NotebookNoteEntity, docTitleSnapshot: String, front: String, back: String, track: AnkiCardTrack) -> Unit,
    onOpenAsk: (document: DocumentEntity, currentPage: Int) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit = {},
    modifier: Modifier = Modifier,
    pdfSessionFactory: (Context, DocumentEntity) -> Result<PdfDocumentSession> = { ctx, doc ->
        AndroidPdfDocumentSession.openFromLibrary(ctx, doc.storedFileName)
    }
) {
    if (document == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Document not found.", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onBack) { Text("Back to Library") }
            }
        }
        return
    }

    val context = LocalContext.current
    val realClipboard = LocalClipboardManager.current
    val totalPages = maxOf(document.pageCount, pages.maxOfOrNull { it.pageNumber } ?: 1, 1)
    val isPdf = remember(document.id, document.mimeType, document.storedFileName) {
        document.mimeType.equals("application/pdf", ignoreCase = true) ||
            document.storedFileName.endsWith(".pdf", ignoreCase = true)
    }

    var viewMode by remember(document.id, isPdf) {
        mutableStateOf(if (isPdf) ReaderViewMode.PAGE_VIEW else ReaderViewMode.TEXT_VIEW)
    }
    var currentPage by remember(document.id) {
        val start = initialPageOverride?.takeIf { it > 0 } ?: document.lastPageRead
        mutableIntStateOf(start.coerceIn(1, totalPages))
    }
    var pageInput by remember(document.id, currentPage) { mutableStateOf(currentPage.toString()) }
    var fontSize by remember { mutableStateOf(ReaderFontSize.MEDIUM) }
    var selectModeActive by remember { mutableStateOf(false) }

    // Custom text-selection toolbar callbacks captured from Compose SelectionContainer
    var selectionMenuVisible by remember { mutableStateOf(false) }
    var selectionCopyAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var selectionSelectAllAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var captureNextCopyForNote by remember { mutableStateOf(false) }
    var captureNextCopyForSendToAi by remember { mutableStateOf(false) }

    var pendingNoteText by remember { mutableStateOf<String?>(null) }
    var noteToEdit by remember { mutableStateOf<NotebookNoteEntity?>(null) }
    var noteForAnki by remember { mutableStateOf<NotebookNoteEntity?>(null) }

    // Persist reading position whenever currentPage is active or updated
    LaunchedEffect(document.id, currentPage) {
        if (currentPage != document.lastPageRead) {
            onUpdateLastPageRead(document.id, currentPage)
        }
    }

    val goToPage: (Int) -> Unit = { requested ->
        val clamped = requested.coerceIn(1, totalPages)
        currentPage = clamped
        pageInput = clamped.toString()
        selectionMenuVisible = false
        onUpdateLastPageRead(document.id, clamped)
    }

    val pagesByNumber = remember(pages) { pages.associateBy { it.pageNumber } }
    val currentPageText = pagesByNumber[currentPage]?.text.orEmpty()
    val bookmarkedPages = remember(bookmarks) { bookmarks.map { it.page }.toSet() }
    val isCurrentPageBookmarked = currentPage in bookmarkedPages

    // Custom ClipboardManager that intercepts Copy when the user taps "Save as note" or "Send to AI"
    val interceptingClipboard = remember(realClipboard, document.id, document.title, currentPage) {
        object : ClipboardManager {
            override fun setText(annotatedString: AnnotatedString) {
                val text = annotatedString.text
                when {
                    captureNextCopyForNote -> {
                        captureNextCopyForNote = false
                        pendingNoteText = text.take(MAX_LIBRARY_NOTE_CHARS)
                    }
                    captureNextCopyForSendToAi -> {
                        captureNextCopyForSendToAi = false
                        onSendToAi(
                            SendToAiSourceRequest(
                                contentTitle = "${document.title} (p. $currentPage)",
                                bodyText = text,
                                sourceLabel = formatLibrarySourceLabel(
                                    activeDocumentTitle = document.title,
                                    fallbackDocumentTitle = document.title,
                                    page = currentPage
                                )
                            )
                        )
                    }
                    else -> {
                        realClipboard.setText(annotatedString)
                    }
                }
            }

            override fun getText(): AnnotatedString? = realClipboard.getText()
            override fun hasText(): Boolean = realClipboard.hasText()
        }
    }

    // Custom TextToolbar adding "Save as note" directly to the text selection menu
    val customTextToolbar = remember {
        object : TextToolbar {
            override val status: TextToolbarStatus
                get() = if (selectionMenuVisible) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

            override fun showMenu(
                rect: Rect,
                onCopyRequested: (() -> Unit)?,
                onPasteRequested: (() -> Unit)?,
                onCutRequested: (() -> Unit)?,
                onSelectAllRequested: (() -> Unit)?
            ) {
                selectionCopyAction = onCopyRequested
                selectionSelectAllAction = onSelectAllRequested
                selectionMenuVisible = onCopyRequested != null || onSelectAllRequested != null
            }

            override fun hide() {
                selectionMenuVisible = false
                selectionCopyAction = null
                selectionSelectAllAction = null
            }
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("reader_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Reader Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.cd_back)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = document.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${LibrarySubjects.displayNameFor(document.subjectTrackId)} · Page $currentPage of $totalPages",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenAsk(document, currentPage) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_ask_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.QuestionAnswer,
                            contentDescription = "Ask about this document",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ask")
                    }
                    IconButton(
                        onClick = { onToggleBookmark(document.id, currentPage) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_bookmark_button")
                    ) {
                        Icon(
                            imageVector = if (isCurrentPageBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = if (isCurrentPageBookmarked) "Remove page bookmark" else "Bookmark this page",
                            tint = if (isCurrentPageBookmarked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Reader Mode Toggle (Page view / Text view) at top of PDF reader
            if (isPdf) {
                item {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reader_mode_toggle")
                    ) {
                        val modes = ReaderViewMode.entries
                        modes.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = viewMode == mode,
                                onClick = {
                                    viewMode = mode
                                    if (mode == ReaderViewMode.PAGE_VIEW) {
                                        selectModeActive = false
                                        selectionMenuVisible = false
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = modes.size
                                ),
                                icon = {
                                    SegmentedButtonDefaults.Icon(active = viewMode == mode) {
                                        Icon(
                                            imageVector = if (mode == ReaderViewMode.PAGE_VIEW) {
                                                Icons.Default.PictureAsPdf
                                            } else {
                                                Icons.Default.Article
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag(
                                        if (mode == ReaderViewMode.PAGE_VIEW) {
                                            "reader_mode_page_view"
                                        } else {
                                            "reader_mode_text_view"
                                        }
                                    )
                            ) {
                                Text(mode.label)
                            }
                        }
                    }
                }
            }

            // Font size controls + Select Mode toggle (Text view only)
            if (!isPdf || viewMode == ReaderViewMode.TEXT_VIEW) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Font:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ReaderFontSize.entries.forEach { sizeOption ->
                            FilterChip(
                                selected = fontSize == sizeOption,
                                onClick = { fontSize = sizeOption },
                                label = { Text(sizeOption.label) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_font_${sizeOption.name.lowercase()}")
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        FilterChip(
                            selected = selectModeActive,
                            onClick = { selectModeActive = !selectModeActive },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.NoteAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Select mode") },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_select_mode_button")
                        )
                    }
                }
            }

            // Page Navigation Controls: Previous, editable Page Number field, Next
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { goToPage(currentPage - 1) },
                            enabled = currentPage > 1,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_prev_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.NavigateBefore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("Previous")
                        }

                        OutlinedTextField(
                            value = pageInput,
                            onValueChange = { raw ->
                                if (raw.all { it.isDigit() } && raw.length <= 5) {
                                    pageInput = raw
                                }
                            },
                            singleLine = true,
                            label = { Text("Page / $totalPages") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = {
                                    val parsed = pageInput.toIntOrNull()
                                    if (parsed != null) goToPage(parsed) else pageInput = currentPage.toString()
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("reader_page_input")
                        )

                        TextButton(
                            onClick = {
                                val parsed = pageInput.toIntOrNull()
                                if (parsed != null) goToPage(parsed) else pageInput = currentPage.toString()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_go_button")
                        ) {
                            Text("Go")
                        }

                        OutlinedButton(
                            onClick = { goToPage(currentPage + 1) },
                            enabled = currentPage < totalPages,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_next_button")
                        ) {
                            Text("Next")
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.NavigateNext,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Saved Bookmarks on this Document (quick jump)
            if (bookmarks.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Bookmarks:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        bookmarks.forEach { bm ->
                            AssistChip(
                                onClick = { goToPage(bm.page) },
                                label = { Text("p. ${bm.page}") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Bookmark,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_bookmark_chip_${bm.page}")
                            )
                        }
                    }
                }
            }

            if (isPdf && viewMode == ReaderViewMode.PAGE_VIEW) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reader_page_view_note_hint")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = PAGE_VIEW_NOTE_HINT,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { viewMode = ReaderViewMode.TEXT_VIEW },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_switch_to_text_view_link")
                            ) {
                                Text("Text view")
                            }
                        }
                    }
                }

                item {
                    PdfPageViewerCard(
                        document = document,
                        currentPage = currentPage,
                        totalPages = totalPages,
                        hasNextPage = currentPage < totalPages,
                        onNextPage = { goToPage(currentPage + 1) },
                        onSwitchToTextView = { viewMode = ReaderViewMode.TEXT_VIEW },
                        pdfSessionFactory = pdfSessionFactory
                    )
                }
            } else {
                // Custom Text Selection Toolbar (or Select Mode action bar)
                if (selectionMenuVisible || selectModeActive) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            tonalElevation = 3.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reader_selection_toolbar")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = {
                                        val copyFn = selectionCopyAction
                                        if (copyFn != null) {
                                            captureNextCopyForNote = true
                                            copyFn.invoke()
                                            selectionMenuVisible = false
                                        } else {
                                            // Select mode fallback when no text handles are active
                                            val fallbackText = currentPageText.trim().take(MAX_LIBRARY_NOTE_CHARS)
                                            if (fallbackText.isEmpty()) {
                                                Toast.makeText(context, "No extracted text on this page.", Toast.LENGTH_SHORT).show()
                                            } else {
                                                pendingNoteText = fallbackText
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("reader_save_as_note_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.NoteAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save as note")
                                }

                                OutlinedButton(
                                    onClick = {
                                        val copyFn = selectionCopyAction
                                        if (copyFn != null) {
                                            captureNextCopyForNote = false
                                            captureNextCopyForSendToAi = true
                                            copyFn.invoke()
                                            selectionMenuVisible = false
                                        } else {
                                            val fallbackText = currentPageText.trim()
                                            if (fallbackText.isEmpty()) {
                                                Toast.makeText(context, "No extracted text on this page.", Toast.LENGTH_SHORT).show()
                                            } else {
                                                onSendToAi(
                                                    SendToAiSourceRequest(
                                                        contentTitle = "${document.title} (p. $currentPage)",
                                                        bodyText = fallbackText,
                                                        sourceLabel = formatLibrarySourceLabel(
                                                            activeDocumentTitle = document.title,
                                                            fallbackDocumentTitle = document.title,
                                                            page = currentPage
                                                        )
                                                    )
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("reader_send_to_ai_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Send to AI")
                                }

                                if (selectionCopyAction != null) {
                                    OutlinedButton(
                                        onClick = {
                                            captureNextCopyForNote = false
                                            selectionCopyAction?.invoke()
                                            Toast.makeText(context, "Copied selected text", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Copy")
                                    }
                                }

                                if (selectionSelectAllAction != null) {
                                    TextButton(
                                        onClick = { selectionSelectAllAction?.invoke() },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SelectAll,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Select all")
                                    }
                                }
                            }
                        }
                    }
                }

                // Selectable Single-Page Text Content
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Page $currentPage of $totalPages · Long-press text or use Select mode to Save as note",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (currentPageText.isBlank()) {
                                Text(
                                    text = if (!document.hasExtractableText) {
                                        "No text was extracted for page $currentPage (scanned PDF)."
                                    } else {
                                        "Page $currentPage has no text."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                CompositionLocalProvider(
                                    LocalTextToolbar provides customTextToolbar,
                                    LocalClipboardManager provides interceptingClipboard
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = currentPageText,
                                            fontSize = fontSize.sp.sp,
                                            lineHeight = (fontSize.sp * 1.48f).sp,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("reader_page_text")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Notes saved from this document
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Notes from this document (${documentNotes.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (documentNotes.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No notes saved from this document yet. Select text on any page and tap \"Save as note\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(items = documentNotes, key = { it.id }) { note ->
                    LibraryNoteCard(
                        note = note,
                        documentsById = documentsById,
                        onEdit = { noteToEdit = it },
                        onDelete = { onDeleteNote(it.id) },
                        onMakeAnkiCard = { noteForAnki = it },
                        onSendToAi = { target ->
                            val sourceLabel = formatLibrarySourceLabel(
                                activeDocumentTitle = documentsById[target.sourceDocumentId]?.title ?: document.title,
                                fallbackDocumentTitle = target.speakerFaculty,
                                page = target.sourcePage
                            )
                            val bodyText = buildString {
                                append(target.cleanedMarkdown.trim())
                                if (target.userComment.isNotBlank()) {
                                    append("\n\nComment: ${target.userComment.trim()}")
                                }
                            }
                            onSendToAi(
                                SendToAiSourceRequest(
                                    contentTitle = target.title.ifBlank { "Library Note" },
                                    bodyText = bodyText,
                                    sourceLabel = sourceLabel
                                )
                            )
                        }
                    )
                }
            }
        }
    }

    // Save Note Dialog
    pendingNoteText?.let { selected ->
        SaveLibraryNoteDialog(
            documentTitle = document.title,
            page = currentPage,
            initialSelectedText = selected,
            onDismiss = { pendingNoteText = null },
            onConfirmSave = { excerpt, comment ->
                onSaveNote(document, currentPage, excerpt, comment)
                pendingNoteText = null
                selectModeActive = false
                Toast.makeText(context, "Saved local note (p. $currentPage)", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Edit Note Dialog
    noteToEdit?.let { target ->
        EditLibraryNoteDialog(
            note = target,
            documentsById = documentsById,
            onDismiss = { noteToEdit = null },
            onConfirmUpdate = { excerpt, comment ->
                onUpdateNote(target.id, excerpt, comment)
                noteToEdit = null
            }
        )
    }

    // Make Anki Card Dialog (no AI)
    noteForAnki?.let { target ->
        MakeAnkiCardFromNoteDialog(
            note = target,
            documentsById = documentsById,
            onDismiss = { noteForAnki = null },
            onCreateCard = { snapshotTitle, front, back, track ->
                onCreateAnkiCard(target, snapshotTitle, front, back, track)
                noteForAnki = null
                Toast.makeText(context, "Anki card saved locally", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun PdfPageViewerCard(
    document: DocumentEntity,
    currentPage: Int,
    totalPages: Int,
    hasNextPage: Boolean,
    onNextPage: () -> Unit,
    onSwitchToTextView: () -> Unit,
    pdfSessionFactory: (Context, DocumentEntity) -> Result<PdfDocumentSession>
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    var sessionOpenError by remember(document.id) { mutableStateOf(false) }
    var pageCache by remember(document.id) { mutableStateOf<PdfPageWindowCache?>(null) }
    var renderState by remember(document.id) { mutableStateOf<PdfPageRenderState>(PdfPageRenderState.Loading) }

    DisposableEffect(document.id, totalPages, pdfSessionFactory) {
        val opened = pdfSessionFactory(context, document)
        val createdCache = opened.fold(
            onSuccess = { session ->
                sessionOpenError = false
                val effectiveTotal = maxOf(totalPages, session.pageCount, 1)
                PdfPageWindowCache(session = session, totalPages = effectiveTotal)
            },
            onFailure = {
                sessionOpenError = true
                null
            }
        )
        pageCache = createdCache
        onDispose {
            pageCache = null
            createdCache?.close()
        }
    }

    var scale by remember(document.id, currentPage) { mutableFloatStateOf(1f) }
    var offset by remember(document.id, currentPage) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_pdf_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Page $currentPage of $totalPages · Pinch or double-tap to zoom",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50.dp)
                    ) {
                        Text(
                            text = "${(scale * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("reader_pdf_zoom_label")
                        )
                    }
                    if (scale > 1.05f) {
                        TextButton(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_reset_zoom_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ZoomOutMap,
                                contentDescription = "Reset zoom",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reset")
                        }
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 10.dp)
            ) {
                val targetWidthPx = remember(maxWidth, density) {
                    with(density) { maxWidth.toPx().roundToInt().coerceIn(320, 1600) }
                }

                LaunchedEffect(pageCache, currentPage, targetWidthPx, sessionOpenError) {
                    if (sessionOpenError) {
                        renderState = PdfPageRenderState.Error(currentPage, PDF_PAGE_ERROR_MESSAGE)
                        return@LaunchedEffect
                    }
                    val activeCache = pageCache ?: return@LaunchedEffect
                    activeCache.loadPageAndNeighbors(
                        pageNumber = currentPage,
                        targetWidthPx = targetWidthPx,
                        onCurrentStateChanged = { nextState ->
                            renderState = nextState
                        }
                    )
                }

                val activeState = when (val state = renderState) {
                    is PdfPageRenderState.Ready -> {
                        if (state.pageNumber == currentPage && !state.bitmap.isRecycled) {
                            state
                        } else {
                            PdfPageRenderState.Loading
                        }
                    }
                    is PdfPageRenderState.Error -> {
                        if (state.pageNumber == currentPage) state else PdfPageRenderState.Loading
                    }
                    PdfPageRenderState.Loading -> PdfPageRenderState.Loading
                }

                when (activeState) {
                    PdfPageRenderState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(360.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .testTag("reader_pdf_loading"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                Text(
                                    text = "Rendering page $currentPage...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is PdfPageRenderState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reader_pdf_error_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BrokenImage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = activeState.message,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.testTag("reader_pdf_error_message")
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (hasNextPage) {
                                        Button(
                                            onClick = onNextPage,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("reader_pdf_error_next_button")
                                        ) {
                                            Text("Next page")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onSwitchToTextView,
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text("Text view")
                                    }
                                }
                            }
                        }
                    }

                    is PdfPageRenderState.Ready -> {
                        val bmp = activeState.bitmap
                        val pageAspectRatio = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                            .coerceIn(0.35f, 3.0f)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(pageAspectRatio)
                                .background(Color.White, RoundedCornerShape(8.dp))
                                .clipToBounds()
                                .onSizeChanged { containerSize = it }
                                .pointerInput(document.id, currentPage, containerSize) {
                                    detectTapGestures(
                                        onDoubleTap = { tapPosition ->
                                            if (scale > 1.05f) {
                                                scale = 1f
                                                offset = Offset.Zero
                                            } else {
                                                val targetScale = 2.5f
                                                val center = Offset(
                                                    containerSize.width / 2f,
                                                    containerSize.height / 2f
                                                )
                                                val shift = (center - tapPosition) * (targetScale - 1f)
                                                scale = targetScale
                                                offset = clampZoomOffset(shift, targetScale, containerSize)
                                            }
                                        }
                                    )
                                }
                                .pointerInput(document.id, currentPage, containerSize) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        do {
                                            val event = awaitPointerEvent()
                                            val pressedCount = event.changes.count { it.pressed }
                                            if (pressedCount >= 2) {
                                                val zoomChange = event.calculateZoom()
                                                val panChange = event.calculatePan()
                                                val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                                                val nextOffset = clampZoomOffset(
                                                    offset + panChange,
                                                    nextScale,
                                                    containerSize
                                                )
                                                scale = nextScale
                                                offset = nextOffset
                                                event.changes.forEach { change ->
                                                    if (change.positionChanged()) {
                                                        change.consume()
                                                    }
                                                }
                                            } else if (pressedCount == 1 && scale > 1.01f) {
                                                val panChange = event.calculatePan()
                                                if (panChange != Offset.Zero) {
                                                    offset = clampZoomOffset(
                                                        offset + panChange,
                                                        scale,
                                                        containerSize
                                                    )
                                                    event.changes.forEach { change ->
                                                        if (change.positionChanged()) {
                                                            change.consume()
                                                        }
                                                    }
                                                }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                }
                                .testTag("reader_pdf_zoom_container"),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "PDF page $currentPage of $totalPages",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    }
                                    .testTag("reader_pdf_page_image")
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun clampZoomOffset(candidate: Offset, scale: Float, size: IntSize): Offset {
    if (scale <= 1.01f || size.width <= 0 || size.height <= 0) return Offset.Zero
    val maxX = ((size.width * scale) - size.width) / 2f
    val maxY = ((size.height * scale) - size.height) / 2f
    return Offset(
        x = candidate.x.coerceIn(-maxX.coerceAtLeast(0f), maxX.coerceAtLeast(0f)),
        y = candidate.y.coerceIn(-maxY.coerceAtLeast(0f), maxY.coerceAtLeast(0f))
    )
}
