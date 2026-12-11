package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

const val PDF_PAGE_ERROR_MESSAGE = "This page could not be displayed"
private const val DEFAULT_PDF_PAGE_ASPECT_RATIO = 0.707f // ~A4 portrait (1 / sqrt(2))

sealed interface PdfPageRenderState {
    data object Loading : PdfPageRenderState
    data class Ready(val pageNumber: Int, val bitmap: Bitmap) : PdfPageRenderState
    data class Error(
        val pageNumber: Int,
        val message: String = PDF_PAGE_ERROR_MESSAGE
    ) : PdfPageRenderState
}

interface PdfDocumentSession : Closeable {
    val pageCount: Int
    suspend fun renderPage(pageNumber1Based: Int, targetWidthPx: Int): Bitmap
}

/**
 * Wraps Android's built-in [PdfRenderer] (API 21+) backed strictly by the app-private
 * copy in `filesDir/library/`. All native PdfRenderer operations are serialized with
 * a [Mutex] on [Dispatchers.IO].
 */
class AndroidPdfDocumentSession private constructor(
    private val fileDescriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) : PdfDocumentSession {

    override val pageCount: Int = renderer.pageCount

    private val renderMutex = Mutex()
    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isClosed: Boolean = false

    override suspend fun renderPage(pageNumber1Based: Int, targetWidthPx: Int): Bitmap =
        withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (isClosed) {
                    throw CancellationException("PDF session closed")
                }
                val pageIndex = pageNumber1Based - 1
                if (pageIndex !in 0 until pageCount) {
                    throw IllegalArgumentException("Page $pageNumber1Based out of bounds (1..$pageCount)")
                }

                val page = renderer.openPage(pageIndex)
                var bitmap: Bitmap? = null
                try {
                    val srcWidth = page.width.coerceAtLeast(1)
                    val srcHeight = page.height.coerceAtLeast(1)
                    val clampedWidth = targetWidthPx.coerceIn(320, 1600)
                    val aspectRatio = srcHeight.toFloat() / srcWidth.toFloat()
                    var outWidth = clampedWidth
                    var outHeight = (outWidth * aspectRatio).roundToInt().coerceAtLeast(1)
                    if (outHeight > MAX_RENDER_HEIGHT_PX) {
                        outHeight = MAX_RENDER_HEIGHT_PX
                        outWidth = (outHeight / aspectRatio).roundToInt().coerceAtLeast(1)
                    }

                    val created = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
                    bitmap = created
                    created.eraseColor(Color.WHITE)
                    page.render(created, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    if (isClosed) {
                        created.recycle()
                        throw CancellationException("PDF session closed during render")
                    }
                    created
                } catch (t: Throwable) {
                    bitmap?.let { if (!it.isRecycled) it.recycle() }
                    throw t
                } finally {
                    runCatching { page.close() }
                }
            }
        }

    override fun close() {
        if (isClosed) return
        isClosed = true
        if (renderMutex.tryLock()) {
            try {
                closeResourcesInternal()
            } finally {
                renderMutex.unlock()
            }
        } else {
            closeScope.launch {
                renderMutex.withLock {
                    closeResourcesInternal()
                }
            }
        }
    }

    private fun closeResourcesInternal() {
        runCatching { renderer.close() }
        runCatching { fileDescriptor.close() }
    }

    companion object {
        private const val MAX_RENDER_HEIGHT_PX = 3200

        fun openFromLibrary(context: Context, storedFileName: String): Result<PdfDocumentSession> {
            return runCatching {
                val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
                val targetFile = LibraryStorageAndExtractor.resolveStoredFile(context, storedFileName)
                val libraryCanonical = libraryDir.canonicalPath
                val targetCanonical = targetFile.canonicalPath
                val expectedPrefix = if (libraryCanonical.endsWith(File.separator)) {
                    libraryCanonical
                } else {
                    libraryCanonical + File.separator
                }
                if (!targetCanonical.startsWith(expectedPrefix)) {
                    throw SecurityException("PDF path must remain inside filesDir/library/")
                }
                if (!targetFile.exists() || !targetFile.isFile) {
                    throw IOException("Stored PDF file not found in private library")
                }

                val pfd = ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    val pdfRenderer = PdfRenderer(pfd)
                    AndroidPdfDocumentSession(pfd, pdfRenderer)
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }
            }
        }
    }
}

/**
 * Lazy viewport-backed bitmap cache for continuous vertical PDF scrolling.
 * Renders only pages on or near screen (`[firstVisible - 1 .. lastVisible + 1]`, capped at [MAX_WINDOW_PAGES])
 * and recycles bitmaps once pages scroll out of the window and leave composition.
 */
class PdfScrollPageCache(
    private val session: PdfDocumentSession,
    val totalPages: Int
) : Closeable {

    private val lock = Any()
    private val cachedBitmaps = LinkedHashMap<Int, Bitmap>()
    private val composedPages = mutableSetOf<Int>()
    private val pendingRecycleByPage = mutableMapOf<Int, MutableList<Bitmap>>()
    private val failedPages = mutableSetOf<Int>()

    private val _pageStates = MutableStateFlow<Map<Int, PdfPageRenderState>>(emptyMap())
    val pageStates: StateFlow<Map<Int, PdfPageRenderState>> = _pageStates.asStateFlow()

    private val _pageAspectRatios = MutableStateFlow<Map<Int, Float>>(emptyMap())
    val pageAspectRatios: StateFlow<Map<Int, Float>> = _pageAspectRatios.asStateFlow()

    @Volatile
    private var activeWindow: Set<Int> = emptySet()

    @Volatile
    private var activeWidthPx: Int = 0

    @Volatile
    private var disposed: Boolean = false

    fun computeWindow(firstVisiblePage: Int, lastVisiblePage: Int): Set<Int> {
        val safeTotal = totalPages.coerceAtLeast(1)
        val safeFirst = firstVisiblePage.coerceIn(1, safeTotal)
        val safeLast = lastVisiblePage.coerceIn(safeFirst, safeTotal)
        val rawRange = ((safeFirst - 1).coerceAtLeast(1)..(safeLast + 1).coerceAtMost(safeTotal)).toList()
        if (rawRange.size <= MAX_WINDOW_PAGES) {
            return rawRange.toSet()
        }
        val center = (safeFirst + safeLast) / 2
        return rawRange
            .sortedBy { kotlin.math.abs(it - center) }
            .take(MAX_WINDOW_PAGES)
            .toSet()
    }

    fun cachedPageNumbers(): Set<Int> = synchronized(lock) { cachedBitmaps.keys.toSet() }

    fun cachedBitmapCount(): Int = synchronized(lock) { cachedBitmaps.size }

    fun getCachedBitmap(pageNumber: Int): Bitmap? = synchronized(lock) {
        cachedBitmaps[pageNumber]?.takeIf { !it.isRecycled }
    }

    fun aspectRatioFor(pageNumber: Int): Float =
        _pageAspectRatios.value[pageNumber] ?: DEFAULT_PDF_PAGE_ASPECT_RATIO

    fun markPageComposed(pageNumber: Int) {
        synchronized(lock) {
            composedPages.add(pageNumber)
        }
    }

    fun markPageDisposed(pageNumber: Int) {
        val toRecycle: List<Bitmap>
        synchronized(lock) {
            composedPages.remove(pageNumber)
            toRecycle = pendingRecycleByPage.remove(pageNumber).orEmpty()
        }
        toRecycle.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    suspend fun updateVisibleWindow(
        firstVisiblePage: Int,
        lastVisiblePage: Int,
        targetWidthPx: Int
    ) {
        if (disposed) return
        val safeTotal = totalPages.coerceAtLeast(1)
        val safeFirst = firstVisiblePage.coerceIn(1, safeTotal)
        val safeLast = lastVisiblePage.coerceIn(safeFirst, safeTotal)
        val normalizedWidth = targetWidthPx.coerceIn(320, 1600)
        val targetWindow = computeWindow(safeFirst, safeLast)

        val widthChanged = synchronized(lock) {
            val changed = activeWidthPx != 0 && activeWidthPx != normalizedWidth
            activeWindow = targetWindow
            activeWidthPx = normalizedWidth
            changed
        }

        if (widthChanged) {
            clearAndDeferOrRecycleAll()
        } else {
            trimOutsideWindow(targetWindow)
        }

        // Prioritize visible pages first, then 1 page ahead, then 1 page behind
        val visibleList = (safeFirst..safeLast).toList()
        val bufferList = listOf(safeLast + 1, safeFirst - 1)
            .filter { it in targetWindow && it !in visibleList }
        val orderedPages = visibleList + bufferList

        for (pageNumber in orderedPages) {
            coroutineContext.ensureActive()
            if (disposed) return

            val currentCached = synchronized(lock) {
                cachedBitmaps[pageNumber]?.takeIf { !it.isRecycled }
            }
            if (currentCached != null) {
                publishState(pageNumber, PdfPageRenderState.Ready(pageNumber, currentCached))
                continue
            }
            val alreadyFailed = synchronized(lock) { pageNumber in failedPages }
            if (alreadyFailed) {
                publishState(pageNumber, PdfPageRenderState.Error(pageNumber, PDF_PAGE_ERROR_MESSAGE))
                continue
            }

            publishState(pageNumber, PdfPageRenderState.Loading)

            val renderOutcome = try {
                Result.success(session.renderPage(pageNumber, normalizedWidth))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }

            if (disposed) {
                renderOutcome.getOrNull()?.let { if (!it.isRecycled) it.recycle() }
                return
            }

            renderOutcome.fold(
                onSuccess = { bitmap ->
                    val ratio = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat())
                        .coerceIn(0.35f, 3.0f)
                    updateAspectRatio(pageNumber, ratio)
                    val stored = storeIfInsideWindow(pageNumber, normalizedWidth, bitmap)
                    if (stored) {
                        publishState(pageNumber, PdfPageRenderState.Ready(pageNumber, bitmap))
                    }
                },
                onFailure = {
                    val inWindow = synchronized(lock) {
                        val ok = !disposed && pageNumber in activeWindow
                        if (ok) failedPages.add(pageNumber)
                        ok
                    }
                    if (inWindow) {
                        publishState(pageNumber, PdfPageRenderState.Error(pageNumber, PDF_PAGE_ERROR_MESSAGE))
                    }
                }
            )
        }

        trimOutsideWindow(activeWindow)
    }

    private fun publishState(pageNumber: Int, state: PdfPageRenderState) {
        val current = _pageStates.value.toMutableMap()
        if (pageNumber in activeWindow) {
            current[pageNumber] = state
            _pageStates.value = current
        }
    }

    private fun updateAspectRatio(pageNumber: Int, ratio: Float) {
        val current = _pageAspectRatios.value.toMutableMap()
        current[pageNumber] = ratio
        _pageAspectRatios.value = current
    }

    private fun storeIfInsideWindow(pageNumber: Int, widthPx: Int, bitmap: Bitmap): Boolean {
        var replaced: Bitmap? = null
        var isReplacedComposed = false
        val accepted = synchronized(lock) {
            if (disposed || widthPx != activeWidthPx || pageNumber !in activeWindow) {
                false
            } else {
                replaced = cachedBitmaps.put(pageNumber, bitmap)
                isReplacedComposed = pageNumber in composedPages
                true
            }
        }
        if (!accepted) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return false
        }
        replaced?.let { old ->
            if (old !== bitmap && !old.isRecycled) {
                if (isReplacedComposed) {
                    synchronized(lock) {
                        pendingRecycleByPage.getOrPut(pageNumber) { mutableListOf() }.add(old)
                    }
                } else {
                    old.recycle()
                }
            }
        }
        return true
    }

    private fun trimOutsideWindow(keep: Set<Int>) {
        // First drop evicted entries from published Compose state so UI stops referencing them
        val currentStates = _pageStates.value
        if (currentStates.keys.any { it !in keep }) {
            _pageStates.value = currentStates.filterKeys { it in keep }
        }

        val immediateRecycle = mutableListOf<Bitmap>()
        synchronized(lock) {
            failedPages.retainAll(keep)
            val iterator = cachedBitmaps.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val page = entry.key
                if (page !in keep) {
                    val bmp = entry.value
                    iterator.remove()
                    if (page in composedPages) {
                        pendingRecycleByPage.getOrPut(page) { mutableListOf() }.add(bmp)
                    } else {
                        immediateRecycle.add(bmp)
                    }
                }
            }
        }
        immediateRecycle.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    private fun clearAndDeferOrRecycleAll() {
        _pageStates.value = emptyMap()
        val immediateRecycle = mutableListOf<Bitmap>()
        synchronized(lock) {
            failedPages.clear()
            val iterator = cachedBitmaps.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val page = entry.key
                val bmp = entry.value
                iterator.remove()
                if (page in composedPages) {
                    pendingRecycleByPage.getOrPut(page) { mutableListOf() }.add(bmp)
                } else {
                    immediateRecycle.add(bmp)
                }
            }
        }
        immediateRecycle.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    override fun close() {
        disposed = true
        _pageStates.value = emptyMap()
        val toRecycle = mutableListOf<Bitmap>()
        synchronized(lock) {
            composedPages.clear()
            failedPages.clear()
            toRecycle.addAll(cachedBitmaps.values)
            cachedBitmaps.clear()
            pendingRecycleByPage.values.forEach { toRecycle.addAll(it) }
            pendingRecycleByPage.clear()
        }
        toRecycle.forEach { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        runCatching { session.close() }
    }

    companion object {
        const val MAX_WINDOW_PAGES = 5
    }
}
