package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AndroidPdfDocumentSession
import com.example.data.local.DocumentBookmarkEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.HybridPdfPageSession
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.PDF_PAGE_ERROR_MESSAGE
import com.example.data.local.PdfDocumentSession
import com.example.data.local.PdfPageRenderState
import com.example.data.local.PdfScrollPageCache
import com.example.data.model.AnkiCardTrack
import com.example.data.model.ReaderFontSize
import com.example.data.model.SendToAiSourceRequest
import com.example.ui.components.EditLibraryNoteDialog
import com.example.ui.components.MakeAnkiCardFromNoteDialog
import com.example.ui.components.PdfPageSearchResultsOverlay
import com.example.ui.components.PdfPageSearchTopSection
import com.example.ui.components.PlainTextDocumentReader
import com.example.ui.components.ReaderCopyTextBottomSheet
import com.example.ui.components.ReaderNotesBottomSheet
import com.example.ui.components.SaveLibraryNoteDialog
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.components.searchStoredDocumentPages
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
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
        HybridPdfPageSession.open(ctx, doc)
    }
) {
    if (document == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Document not found.", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onBack) { Text("Back to Library") }
            }
        }
        return
    }

    val context = LocalContext.current
    val totalPages = maxOf(document.pageCount, pages.maxOfOrNull { it.pageNumber } ?: 1, 1)
    val isPdf = remember(document.id, document.mimeType, document.storedFileName) {
        document.mimeType.equals("application/pdf", ignoreCase = true) ||
            document.storedFileName.endsWith(".pdf", ignoreCase = true)
    }

    var currentPage by remember(document.id) {
        val start = initialPageOverride?.takeIf { it > 0 } ?: document.lastPageRead
        mutableIntStateOf(start.coerceIn(1, totalPages))
    }

    var pendingNoteText by remember { mutableStateOf<String?>(null) }
    var pendingNotePage by remember { mutableIntStateOf(currentPage) }
    var noteToEdit by remember { mutableStateOf<NotebookNoteEntity?>(null) }
    var noteForAnki by remember { mutableStateOf<NotebookNoteEntity?>(null) }

    LaunchedEffect(document.id, currentPage) {
        if (currentPage != document.lastPageRead) {
            onUpdateLastPageRead(document.id, currentPage)
        }
    }

    if (isPdf) {
        UnifiedPdfReaderContent(
            document = document,
            pages = pages,
            documentNotes = documentNotes,
            documentsById = documentsById,
            initialPage = currentPage,
            totalPages = totalPages,
            onBack = onBack,
            onPageChanged = { newPage ->
                if (newPage != currentPage) {
                    currentPage = newPage
                }
            },
            onOpenSaveNote = { page, selectedText ->
                pendingNotePage = page
                pendingNoteText = selectedText
            },
            onEditNote = { noteToEdit = it },
            onDeleteNote = onDeleteNote,
            onMakeAnkiCard = { noteForAnki = it },
            onSendToAi = onSendToAi,
            pdfSessionFactory = pdfSessionFactory,
            modifier = modifier
        )
    } else {
        PlainTextDocumentReader(
            document = document,
            pages = pages,
            bookmarks = bookmarks,
            documentNotes = documentNotes,
            documentsById = documentsById,
            onBack = onBack,
            onToggleBookmark = onToggleBookmark,
            onOpenSaveNote = { selectedText ->
                pendingNotePage = 1
                pendingNoteText = selectedText
            },
            onEditNote = { noteToEdit = it },
            onDeleteNote = onDeleteNote,
            onMakeAnkiCard = { noteForAnki = it },
            onOpenAsk = onOpenAsk,
            onSendToAi = onSendToAi,
            modifier = modifier
        )
    }

    // Save Note Dialog
    pendingNoteText?.let { selected ->
        val notePage = pendingNotePage.coerceIn(1, totalPages)
        SaveLibraryNoteDialog(
            documentTitle = document.title,
            page = notePage,
            initialSelectedText = selected,
            onDismiss = { pendingNoteText = null },
            onConfirmSave = { excerpt, comment ->
                onSaveNote(document, notePage, excerpt, comment)
                pendingNoteText = null
                Toast.makeText(context, "Saved local note (p. $notePage)", Toast.LENGTH_SHORT).show()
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
private fun UnifiedPdfReaderContent(
    document: DocumentEntity,
    pages: List<DocumentPageEntity>,
    documentNotes: List<NotebookNoteEntity>,
    documentsById: Map<String, DocumentEntity>,
    initialPage: Int,
    totalPages: Int,
    onBack: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onOpenSaveNote: (page: Int, selectedText: String) -> Unit,
    onEditNote: (NotebookNoteEntity) -> Unit,
    onDeleteNote: (String) -> Unit,
    onMakeAnkiCard: (NotebookNoteEntity) -> Unit,
    onSendToAi: (SendToAiSourceRequest) -> Unit,
    pdfSessionFactory: (Context, DocumentEntity) -> Result<PdfDocumentSession>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    var sessionOpenError by remember(document.id) { mutableStateOf(false) }
    var pageCache by remember(document.id) { mutableStateOf<PdfScrollPageCache?>(null) }
    var effectiveTotalPages by remember(document.id, totalPages) {
        mutableIntStateOf(totalPages.coerceAtLeast(1))
    }

    DisposableEffect(document.id, totalPages, pdfSessionFactory) {
        val opened = pdfSessionFactory(context, document)
        val createdCache = opened.fold(
            onSuccess = { session ->
                sessionOpenError = false
                val resolvedTotal = maxOf(totalPages, session.pageCount, 1)
                effectiveTotalPages = resolvedTotal
                PdfScrollPageCache(session = session, totalPages = resolvedTotal)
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

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (initialPage - 1).coerceIn(0, (effectiveTotalPages - 1).coerceAtLeast(0))
    )

    var zoomScale by remember(document.id) { mutableFloatStateOf(1f) }
    val horizontalScrollState = rememberScrollState()

    LaunchedEffect(zoomScale <= 1.01f) {
        if (zoomScale <= 1.01f && horizontalScrollState.value != 0) {
            horizontalScrollState.scrollTo(0)
        }
    }

    val visiblePageRange by remember(effectiveTotalPages) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                val fallback = (listState.firstVisibleItemIndex + 1).coerceIn(1, effectiveTotalPages)
                fallback to fallback
            } else {
                val first = (visible.first().index + 1).coerceIn(1, effectiveTotalPages)
                val last = (visible.last().index + 1).coerceIn(first, effectiveTotalPages)
                first to last
            }
        }
    }

    val activePage by remember(effectiveTotalPages) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) {
                (listState.firstVisibleItemIndex + 1).coerceIn(1, effectiveTotalPages)
            } else {
                val viewportMid = (info.viewportStartOffset + info.viewportEndOffset) / 2
                val centered = visible.minByOrNull { item ->
                    val itemMid = item.offset + item.size / 2
                    abs(itemMid - viewportMid)
                }
                ((centered?.index ?: listState.firstVisibleItemIndex) + 1).coerceIn(1, effectiveTotalPages)
            }
        }
    }

    LaunchedEffect(activePage) {
        onPageChanged(activePage)
    }

    // Show page indicator ("12 / 33") briefly (~2s) while scrolling or after page jump, then fade out
    var showScrollIndicator by remember(document.id) { mutableStateOf(false) }
    var indicatorTrigger by remember(document.id) { mutableIntStateOf(0) }
    var previousObservedPage by remember(document.id) { mutableIntStateOf(initialPage) }

    LaunchedEffect(activePage) {
        if (activePage != previousObservedPage) {
            previousObservedPage = activePage
            indicatorTrigger++
        }
    }

    LaunchedEffect(listState.isScrollInProgress, indicatorTrigger) {
        if (listState.isScrollInProgress || indicatorTrigger > 0) {
            showScrollIndicator = true
            if (!listState.isScrollInProgress) {
                delay(2000L)
                showScrollIndicator = false
            }
        }
    }

    var showGoToPageDialog by remember { mutableStateOf(false) }
    var goToPageInput by remember { mutableStateOf(activePage.toString()) }

    val pagesByNumber = remember(pages) { pages.associateBy { it.pageNumber } }
    val hasStoredText = remember(pages) { pages.any { it.text.isNotBlank() } }

    var isSearchOpen by remember(document.id) { mutableStateOf(false) }
    var searchQuery by remember(document.id) { mutableStateOf("") }
    var showSearchResults by remember(document.id) { mutableStateOf(false) }
    var currentMatchIndex by remember(document.id) { mutableIntStateOf(0) }
    val searchMatches = remember(pages, searchQuery) {
        searchStoredDocumentPages(pages = pages, query = searchQuery)
    }

    var showCopyTextSheet by remember(document.id) { mutableStateOf(false) }
    var showNotesSheet by remember(document.id) { mutableStateOf(false) }
    var fontSize by remember { mutableStateOf(ReaderFontSize.MEDIUM) }

    val jumpToSearchMatch: (Int) -> Unit = { targetIndex ->
        if (searchMatches.isNotEmpty()) {
            val wrapped = ((targetIndex % searchMatches.size) + searchMatches.size) % searchMatches.size
            currentMatchIndex = wrapped
            val targetPage = searchMatches[wrapped].pageNumber.coerceIn(1, effectiveTotalPages)
            showSearchResults = false
            onPageChanged(targetPage)
            indicatorTrigger++
            coroutineScope.launch {
                listState.scrollToItem(targetPage - 1)
            }
        }
    }

    val pageStates by (pageCache?.pageStates ?: remember { MutableStateFlow(emptyMap()) })
        .collectAsState()
    val pageAspectRatios by (pageCache?.pageAspectRatios ?: remember { MutableStateFlow(emptyMap()) })
        .collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Unified Top Bar: Back, Title, fading Page indicator, Search, Copy text, Notes, Go to page, Fit/zoom
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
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

                    Text(
                        text = document.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reader_top_bar_title")
                    )

                    AnimatedVisibility(
                        visible = showScrollIndicator,
                        enter = fadeIn(animationSpec = tween(150)),
                        exit = fadeOut(animationSpec = tween(300))
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier
                                .padding(end = 2.dp)
                                .testTag("reader_scroll_page_indicator")
                        ) {
                            Text(
                                text = "$activePage / $effectiveTotalPages",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            if (isSearchOpen) {
                                isSearchOpen = false
                                searchQuery = ""
                                showSearchResults = false
                                currentMatchIndex = 0
                            } else {
                                isSearchOpen = true
                                showSearchResults = searchQuery.trim().isNotEmpty()
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_pdf_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(id = R.string.reader_search_pdf_cd)
                        )
                    }

                    IconButton(
                        onClick = { showCopyTextSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_copy_text_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(id = R.string.reader_copy_text_cd)
                        )
                    }

                    IconButton(
                        onClick = { showNotesSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_notes_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.StickyNote2,
                            contentDescription = stringResource(id = R.string.reader_notes_cd)
                        )
                    }

                    IconButton(
                        onClick = {
                            goToPageInput = activePage.toString()
                            showGoToPageDialog = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_go_to_page_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FindInPage,
                            contentDescription = stringResource(id = R.string.reader_go_to_page)
                        )
                    }

                    val zoomLabel = if (zoomScale < 1.05f) {
                        "Fit"
                    } else {
                        "${(zoomScale * 100f).roundToInt()}%"
                    }
                    TextButton(
                        onClick = {
                            zoomScale = when {
                                zoomScale < 1.35f -> 1.5f
                                zoomScale < 1.85f -> 2.0f
                                else -> 1.0f
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_zoom_control_button")
                    ) {
                        Text(
                            text = zoomLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                if (isSearchOpen) {
                    PdfPageSearchTopSection(
                        hasStoredText = hasStoredText,
                        query = searchQuery,
                        matches = searchMatches,
                        currentMatchIndex = currentMatchIndex,
                        isResultsExpanded = showSearchResults,
                        onQueryChange = { newQuery ->
                            searchQuery = newQuery
                            currentMatchIndex = 0
                            showSearchResults = newQuery.trim().isNotEmpty()
                        },
                        onSubmitSearch = {
                            if (searchMatches.isNotEmpty()) {
                                jumpToSearchMatch(currentMatchIndex)
                            }
                        },
                        onPreviousMatch = { jumpToSearchMatch(currentMatchIndex - 1) },
                        onNextMatch = { jumpToSearchMatch(currentMatchIndex + 1) },
                        onToggleResultsExpanded = { showSearchResults = !showSearchResults },
                        onClose = {
                            isSearchOpen = false
                            searchQuery = ""
                            showSearchResults = false
                            currentMatchIndex = 0
                        }
                    )
                }
            }
        }

        HorizontalDivider()

        // Continuous vertical PDF page stream
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .pointerInput(document.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val zoomChange = event.calculateZoom()
                                if (abs(zoomChange - 1f) > 0.002f) {
                                    zoomScale = (zoomScale * zoomChange).coerceIn(1f, 2.5f)
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .testTag("reader_pdf_scroll_container")
        ) {
            val viewportWidthDp = maxWidth
            val viewportWidthPx = remember(viewportWidthDp, density) {
                with(density) { viewportWidthDp.toPx().roundToInt().coerceAtLeast(320) }
            }
            val renderTierMultiplier = if (zoomScale >= 1.35f) 1.5f else 1.0f
            val renderWidthPx = (viewportWidthPx * renderTierMultiplier).roundToInt().coerceIn(320, 1600)
            val zoomedWidthDp = viewportWidthDp * zoomScale

            LaunchedEffect(pageCache, visiblePageRange, renderWidthPx, sessionOpenError) {
                if (sessionOpenError) return@LaunchedEffect
                val activeCache = pageCache ?: return@LaunchedEffect
                activeCache.updateVisibleWindow(
                    firstVisiblePage = visiblePageRange.first,
                    lastVisiblePage = visiblePageRange.second,
                    targetWidthPx = renderWidthPx
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(horizontalScrollState, enabled = zoomScale > 1.01f)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .width(zoomedWidthDp)
                        .fillMaxHeight()
                        .testTag("reader_pdf_scroll_list"),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(count = effectiveTotalPages, key = { index -> index + 1 }) { index ->
                        val pageNumber = index + 1

                        DisposableEffect(pageCache, pageNumber) {
                            pageCache?.markPageComposed(pageNumber)
                            onDispose {
                                pageCache?.markPageDisposed(pageNumber)
                            }
                        }

                        val aspectRatio = pageAspectRatios[pageNumber] ?: 0.707f
                        val renderState = if (sessionOpenError) {
                            PdfPageRenderState.Error(pageNumber, PDF_PAGE_ERROR_MESSAGE)
                        } else {
                            pageStates[pageNumber] ?: PdfPageRenderState.Loading
                        }

                        PdfScrollPageItem(
                            pageNumber = pageNumber,
                            totalPages = effectiveTotalPages,
                            aspectRatio = aspectRatio,
                            renderState = renderState
                        )
                    }
                }
            }

            if (isSearchOpen && hasStoredText && showSearchResults && searchQuery.trim().isNotEmpty()) {
                PdfPageSearchResultsOverlay(
                    query = searchQuery,
                    matches = searchMatches,
                    selectedMatchIndex = currentMatchIndex,
                    onSelectMatch = { index, _ -> jumpToSearchMatch(index) },
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
    }

    if (showCopyTextSheet) {
        val currentPageText = pagesByNumber[activePage]?.text.orEmpty()
        ReaderCopyTextBottomSheet(
            pageNumber = activePage,
            totalPages = effectiveTotalPages,
            hasStoredText = hasStoredText,
            pageText = currentPageText,
            fontSize = fontSize,
            onSelectFontSize = { fontSize = it },
            onSaveAsNote = { excerpt ->
                showCopyTextSheet = false
                onOpenSaveNote(activePage, excerpt)
            },
            onDismiss = { showCopyTextSheet = false }
        )
    }

    if (showNotesSheet) {
        ReaderNotesBottomSheet(
            documentTitle = document.title,
            documentNotes = documentNotes,
            documentsById = documentsById,
            onEditNote = onEditNote,
            onDeleteNote = onDeleteNote,
            onMakeAnkiCard = onMakeAnkiCard,
            onSendToAi = onSendToAi,
            onDismiss = { showNotesSheet = false }
        )
    }

    if (showGoToPageDialog) {
        val confirmJump: () -> Unit = {
            val parsed = goToPageInput.toIntOrNull()
            if (parsed != null) {
                val target = parsed.coerceIn(1, effectiveTotalPages)
                showGoToPageDialog = false
                onPageChanged(target)
                indicatorTrigger++
                coroutineScope.launch {
                    listState.scrollToItem(target - 1)
                }
            } else {
                showGoToPageDialog = false
            }
        }

        AlertDialog(
            onDismissRequest = { showGoToPageDialog = false },
            title = { Text(stringResource(id = R.string.reader_go_to_page)) },
            text = {
                OutlinedTextField(
                    value = goToPageInput,
                    onValueChange = { raw ->
                        if (raw.all { it.isDigit() } && raw.length <= 5) {
                            goToPageInput = raw
                        }
                    },
                    singleLine = true,
                    label = { Text("Page (1 - $effectiveTotalPages)") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { confirmJump() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus()
                        .testTag("reader_go_to_page_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = confirmJump,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_go_to_page_confirm")
                ) {
                    Text("Go")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showGoToPageDialog = false },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_go_to_page_cancel")
                ) {
                    Text(stringResource(id = R.string.action_cancel))
                }
            },
            modifier = Modifier.testTag("reader_go_to_page_dialog")
        )
    }
}

@Composable
private fun PdfScrollPageItem(
    pageNumber: Int,
    totalPages: Int,
    aspectRatio: Float,
    renderState: PdfPageRenderState
) {
    Surface(
        color = Color.White,
        tonalElevation = 0.dp,
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .testTag("reader_pdf_page_container_$pageNumber")
    ) {
        when (renderState) {
            is PdfPageRenderState.Ready -> {
                val bmp = renderState.bitmap
                if (!bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF page $pageNumber of $totalPages",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("reader_pdf_page_image_$pageNumber")
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("reader_pdf_loading_$pageNumber"),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
            }

            is PdfPageRenderState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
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
                            text = renderState.message,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("reader_pdf_error_message_$pageNumber")
                        )
                    }
                }
            }

            PdfPageRenderState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("reader_pdf_loading_$pageNumber"),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}
