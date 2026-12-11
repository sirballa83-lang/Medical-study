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
 * Maintains at most 3 rendered bitmaps in memory (`currentPage - 1`, `currentPage`, `currentPage + 1`)
 * and explicitly calls [Bitmap.recycle] on any bitmap evicted from that sliding window.
 */
class PdfPageWindowCache(
    private val session: PdfDocumentSession,
    private val totalPages: Int
) : Closeable {

    private val lock = Any()
    private val cachedBitmaps = LinkedHashMap<Int, Bitmap>()

    @Volatile
    private var activeCenterPage: Int = 1

    @Volatile
    private var activeWidthPx: Int = 0

    @Volatile
    private var disposed: Boolean = false

    fun windowPagesFor(centerPage: Int): Set<Int> {
        val safeTotal = totalPages.coerceAtLeast(1)
        val clamped = centerPage.coerceIn(1, safeTotal)
        return ((clamped - 1)..(clamped + 1))
            .filter { it in 1..safeTotal }
            .toSet()
    }

    fun cachedPageNumbers(): Set<Int> = synchronized(lock) { cachedBitmaps.keys.toSet() }

    fun cachedBitmapCount(): Int = synchronized(lock) { cachedBitmaps.size }

    fun getCachedBitmap(pageNumber: Int): Bitmap? = synchronized(lock) {
        cachedBitmaps[pageNumber]?.takeIf { !it.isRecycled }
    }

    suspend fun loadPageAndNeighbors(
        pageNumber: Int,
        targetWidthPx: Int,
        onCurrentStateChanged: (PdfPageRenderState) -> Unit
    ) {
        if (disposed) return
        val safeTotal = totalPages.coerceAtLeast(1)
        val clampedPage = pageNumber.coerceIn(1, safeTotal)
        val normalizedWidth = targetWidthPx.coerceIn(320, 1600)

        val widthChanged = synchronized(lock) {
            val changed = activeWidthPx != 0 && activeWidthPx != normalizedWidth
            activeCenterPage = clampedPage
            activeWidthPx = normalizedWidth
            changed
        }

        if (widthChanged) {
            onCurrentStateChanged(PdfPageRenderState.Loading)
            clearAndRecycleBitmaps()
        }

        val immediateHit = synchronized(lock) {
            cachedBitmaps[clampedPage]?.takeIf { !it.isRecycled }
        }

        if (immediateHit != null) {
            onCurrentStateChanged(PdfPageRenderState.Ready(clampedPage, immediateHit))
            trimToWindow(clampedPage)
        } else {
            onCurrentStateChanged(PdfPageRenderState.Loading)
            trimToWindow(clampedPage)
            coroutineContext.ensureActive()

            val renderOutcome = try {
                Result.success(session.renderPage(clampedPage, normalizedWidth))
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
                    val kept = storeIfInsideWindow(clampedPage, normalizedWidth, bitmap)
                    if (kept && activeCenterPage == clampedPage) {
                        onCurrentStateChanged(PdfPageRenderState.Ready(clampedPage, bitmap))
                    }
                },
                onFailure = {
                    if (activeCenterPage == clampedPage) {
                        onCurrentStateChanged(PdfPageRenderState.Error(clampedPage, PDF_PAGE_ERROR_MESSAGE))
                    }
                }
            )
        }

        // Pre-render one page ahead and one page behind so turns are fast while keeping <= 3 bitmaps
        val neighbors = listOf(clampedPage + 1, clampedPage - 1)
            .filter { it in 1..safeTotal }
        for (neighbor in neighbors) {
            coroutineContext.ensureActive()
            if (disposed) return
            val alreadyPresent = synchronized(lock) {
                cachedBitmaps[neighbor]?.let { !it.isRecycled } == true
            }
            if (alreadyPresent) continue

            try {
                val bitmap = session.renderPage(neighbor, normalizedWidth)
                storeIfInsideWindow(neighbor, normalizedWidth, bitmap)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Neighbor errors surface cleanly if the user navigates to that page.
            }
        }

        trimToWindow(activeCenterPage)
    }

    fun trimToWindow(centerPage: Int): List<Bitmap> {
        val keep = windowPagesFor(centerPage)
        val evicted = mutableListOf<Bitmap>()
        synchronized(lock) {
            val iterator = cachedBitmaps.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key !in keep) {
                    evicted.add(entry.value)
                    iterator.remove()
                }
            }
        }
        evicted.forEach { bmp ->
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
        return evicted
    }

    private fun storeIfInsideWindow(pageNumber: Int, widthPx: Int, bitmap: Bitmap): Boolean {
        var replaced: Bitmap? = null
        val accepted = synchronized(lock) {
            if (disposed || widthPx != activeWidthPx || pageNumber !in windowPagesFor(activeCenterPage)) {
                false
            } else {
                replaced = cachedBitmaps.put(pageNumber, bitmap)
                true
            }
        }
        if (!accepted) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return false
        }
        replaced?.let { old ->
            if (old !== bitmap && !old.isRecycled) {
                old.recycle()
            }
        }
        return true
    }

    private fun clearAndRecycleBitmaps() {
        val toRecycle = synchronized(lock) {
            val values = cachedBitmaps.values.toList()
            cachedBitmaps.clear()
            values
        }
        toRecycle.forEach { bmp ->
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    override fun close() {
        disposed = true
        clearAndRecycleBitmaps()
        runCatching { session.close() }
    }
}
