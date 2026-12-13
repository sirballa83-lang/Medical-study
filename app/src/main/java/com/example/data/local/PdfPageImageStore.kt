package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.example.data.model.PdfConversionQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class DocumentDiskStorageStatus(
    val storedPageCount: Int,
    val storedPagesBytes: Long,
    val originalPdfBytes: Long,
    val hasOriginalPdf: Boolean
) {
    val hasStoredPages: Boolean get() = storedPageCount > 0 && storedPagesBytes > 0L
    val storedPagesLargerThanOriginal: Boolean
        get() = hasStoredPages && hasOriginalPdf && storedPagesBytes > originalPdfBytes
}

sealed interface PdfPagesConversionOutcome {
    data class Success(
        val pageCount: Int,
        val storedPagesBytes: Long,
        val originalPdfBytes: Long
    ) : PdfPagesConversionOutcome

    data class Failed(val message: String) : PdfPagesConversionOutcome
}

object PdfPageImageStore {
    const val PAGES_DIR_NAME = "pages"
    const val CONVERTING_MARKER_NAME = ".converting"
    const val CONVERSION_INCOMPLETE_MESSAGE = "Conversion did not finish. Import the file again."
    private const val WEBP_QUALITY = 80
    private const val MAX_CONVERT_WIDTH_PX = 2000
    private const val MIN_CONVERT_WIDTH_PX = 480

    fun getDocumentDir(context: Context, documentId: String): File {
        val safeId = sanitizeDocumentId(documentId)
        return File(LibraryStorageAndExtractor.getLibraryDir(context), safeId)
    }

    fun getPagesDir(context: Context, documentId: String): File {
        return File(getDocumentDir(context, documentId), PAGES_DIR_NAME)
    }

    fun getConvertingMarkerFile(context: Context, documentId: String): File {
        return File(getPagesDir(context, documentId), CONVERTING_MARKER_NAME)
    }

    fun pageFileName(pageNumber1Based: Int): String {
        val safePage = pageNumber1Based.coerceAtLeast(1)
        return String.format(Locale.US, "page_%03d.webp", safePage)
    }

    fun getPageImageFile(context: Context, documentId: String, pageNumber1Based: Int): File {
        return File(getPagesDir(context, documentId), pageFileName(pageNumber1Based))
    }

    fun hasCompletedStoredPages(context: Context, documentId: String): Boolean {
        val pagesDir = getPagesDir(context, documentId)
        if (!pagesDir.exists() || !pagesDir.isDirectory) return false
        if (File(pagesDir, CONVERTING_MARKER_NAME).exists()) return false
        val files = pagesDir.listFiles { file ->
            file.isFile && file.name.startsWith("page_") && file.name.endsWith(".webp") && file.length() > 0L
        }
        return !files.isNullOrEmpty()
    }

    fun getStoredPagesTotalBytes(context: Context, documentId: String): Long {
        val pagesDir = getPagesDir(context, documentId)
        if (!pagesDir.exists() || !pagesDir.isDirectory) return 0L
        if (File(pagesDir, CONVERTING_MARKER_NAME).exists()) return 0L
        return pagesDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("page_") && it.name.endsWith(".webp") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    fun getDocumentDiskStatus(context: Context, document: DocumentEntity): DocumentDiskStorageStatus {
        val pagesDir = getPagesDir(context, document.id)
        val markerExists = File(pagesDir, CONVERTING_MARKER_NAME).exists()
        val pageFiles = if (pagesDir.exists() && pagesDir.isDirectory && !markerExists) {
            pagesDir.listFiles { file ->
                file.isFile && file.name.startsWith("page_") && file.name.endsWith(".webp") && file.length() > 0L
            }.orEmpty()
        } else {
            emptyArray()
        }
        val storedBytes = pageFiles.sumOf { it.length() }
        val originalFile = LibraryStorageAndExtractor.resolveStoredFile(context, document.storedFileName)
        val hasOriginal = originalFile.exists() && originalFile.isFile
        val originalBytes = if (hasOriginal) originalFile.length() else 0L
        return DocumentDiskStorageStatus(
            storedPageCount = pageFiles.size,
            storedPagesBytes = storedBytes,
            originalPdfBytes = originalBytes,
            hasOriginalPdf = hasOriginal
        )
    }

    fun findHighestStoredPageNumber(context: Context, documentId: String): Int {
        val pagesDir = getPagesDir(context, documentId)
        if (!pagesDir.exists() || !pagesDir.isDirectory) return 0
        if (File(pagesDir, CONVERTING_MARKER_NAME).exists()) return 0
        return pagesDir.listFiles()
            ?.mapNotNull { file ->
                if (!file.isFile || !file.name.startsWith("page_") || !file.name.endsWith(".webp")) {
                    null
                } else {
                    file.name.removePrefix("page_").removeSuffix(".webp").toIntOrNull()
                }
            }
            ?.maxOrNull() ?: 0
    }

    fun findInterruptedConversionDocumentIds(context: Context): List<String> {
        val libraryDir = LibraryStorageAndExtractor.getLibraryDir(context)
        val children = libraryDir.listFiles() ?: return emptyList()
        return children.mapNotNull { dir ->
            if (!dir.isDirectory) return@mapNotNull null
            val marker = File(File(dir, PAGES_DIR_NAME), CONVERTING_MARKER_NAME)
            if (marker.exists()) dir.name else null
        }
    }

    fun deletePagesFolder(context: Context, documentId: String): Boolean {
        val docDir = getDocumentDir(context, documentId)
        val pagesDir = File(docDir, PAGES_DIR_NAME)
        val deletedPages = if (pagesDir.exists()) pagesDir.deleteRecursively() else true
        if (docDir.exists() && docDir.isDirectory && docDir.listFiles().isNullOrEmpty()) {
            docDir.delete()
        }
        return deletedPages
    }

    fun deleteDocumentFolder(context: Context, documentId: String): Boolean {
        val docDir = getDocumentDir(context, documentId)
        return if (docDir.exists()) docDir.deleteRecursively() else true
    }

    fun computeTargetWidthPx(context: Context, quality: PdfConversionQuality): Int {
        val screenWidthPx = context.resources.displayMetrics.widthPixels.coerceIn(720, 1440)
        return (screenWidthPx * (quality.dpi / 130f)).roundToInt()
            .coerceIn(MIN_CONVERT_WIDTH_PX, MAX_CONVERT_WIDTH_PX)
    }

    @Suppress("DEPRECATION")
    fun webpCompressFormat(): Bitmap.CompressFormat {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
    }

    suspend fun convertPdfToWebpPages(
        context: Context,
        documentId: String,
        storedFileName: String,
        expectedPageCount: Int,
        quality: PdfConversionQuality,
        onConvertingProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        sessionFactory: (Context, String) -> Result<PdfDocumentSession> = AndroidPdfDocumentSession::openFromLibrary
    ): PdfPagesConversionOutcome = withContext(Dispatchers.IO) {
        val pagesDir = getPagesDir(context, documentId)
        val markerFile = File(pagesDir, CONVERTING_MARKER_NAME)
        var session: PdfDocumentSession? = null

        try {
            if (pagesDir.exists()) {
                pagesDir.deleteRecursively()
            }
            if (!pagesDir.mkdirs()) {
                throw IOException("Could not create private pages directory.")
            }
            markerFile.writeText("converting", Charsets.UTF_8)

            val opened = sessionFactory(context, storedFileName)
            session = opened.getOrElse { throw it }

            val totalPages = if (session.pageCount > 0) {
                session.pageCount
            } else {
                expectedPageCount.coerceAtLeast(1)
            }
            if (totalPages <= 0) {
                throw IllegalStateException("PDF has no pages to convert.")
            }

            val targetWidthPx = computeTargetWidthPx(context, quality)
            val compressFormat = webpCompressFormat()

            for (pageNum in 1..totalPages) {
                coroutineContext.ensureActive()
                onConvertingProgress(pageNum, totalPages)

                val outFile = File(pagesDir, pageFileName(pageNum))
                val bitmap = session.renderPage(pageNum, targetWidthPx)
                try {
                    BufferedOutputStream(FileOutputStream(outFile)).use { out ->
                        val ok = bitmap.compress(compressFormat, WEBP_QUALITY, out)
                        if (!ok) {
                            throw IOException("Failed to compress page $pageNum as WebP.")
                        }
                        out.flush()
                    }
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }

            if (markerFile.exists()) {
                markerFile.delete()
            }

            val storedPagesBytes = getStoredPagesTotalBytes(context, documentId)
            val originalPdfFile = LibraryStorageAndExtractor.resolveStoredFile(context, storedFileName)
            val originalPdfBytes = if (originalPdfFile.exists()) originalPdfFile.length() else 0L

            PdfPagesConversionOutcome.Success(
                pageCount = totalPages,
                storedPagesBytes = storedPagesBytes,
                originalPdfBytes = originalPdfBytes
            )
        } catch (ce: CancellationException) {
            deletePagesFolder(context, documentId)
            throw ce
        } catch (_: Throwable) {
            deletePagesFolder(context, documentId)
            PdfPagesConversionOutcome.Failed(CONVERSION_INCOMPLETE_MESSAGE)
        } finally {
            runCatching { session?.close() }
        }
    }

    private fun sanitizeDocumentId(documentId: String): String {
        val base = File(documentId).name.trim()
        require(base.isNotEmpty() && base != "." && base != "..") {
            "Invalid document ID for private library storage"
        }
        return base
    }
}

/**
 * Serves stored WebP pages from `filesDir/library/<documentId>/pages/` when present,
 * falling back per-page to the original PDF's [PdfDocumentSession] when a WebP file is absent.
 */
class HybridPdfPageSession private constructor(
    private val context: Context,
    private val document: DocumentEntity,
    private val fallbackSession: PdfDocumentSession?
) : PdfDocumentSession {

    override val pageCount: Int = maxOf(
        document.pageCount,
        PdfPageImageStore.findHighestStoredPageNumber(context, document.id),
        fallbackSession?.pageCount ?: 0,
        1
    )

    override suspend fun renderPage(pageNumber1Based: Int, targetWidthPx: Int): Bitmap =
        withContext(Dispatchers.IO) {
            val webpFile = PdfPageImageStore.getPageImageFile(context, document.id, pageNumber1Based)
            if (webpFile.exists() && webpFile.isFile && webpFile.length() > 0L) {
                val decoded = decodeSampledWebp(webpFile, targetWidthPx)
                if (decoded != null) {
                    return@withContext decoded
                }
            }
            val fallback = fallbackSession
                ?: throw IOException("Neither stored page image nor original PDF exists for page $pageNumber1Based")
            fallback.renderPage(pageNumber1Based, targetWidthPx)
        }

    private fun decodeSampledWebp(file: File, targetWidthPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val srcWidth = bounds.outWidth
        val safeTarget = targetWidthPx.coerceIn(320, 2000)
        var sampleSize = 1
        if (srcWidth > safeTarget * 2) {
            while ((srcWidth / (sampleSize * 2)) >= safeTarget) {
                sampleSize *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }

    override fun close() {
        runCatching { fallbackSession?.close() }
    }

    companion object {
        fun open(
            context: Context,
            document: DocumentEntity,
            pdfSessionFactory: (Context, String) -> Result<PdfDocumentSession> =
                AndroidPdfDocumentSession::openFromLibrary
        ): Result<PdfDocumentSession> {
            val hasStoredPages = PdfPageImageStore.hasCompletedStoredPages(context, document.id)
            val originalPdfResult = pdfSessionFactory(context, document.storedFileName)
            val fallbackSession = originalPdfResult.getOrNull()
            if (!hasStoredPages && fallbackSession == null) {
                return Result.failure(
                    originalPdfResult.exceptionOrNull()
                        ?: IOException("Stored PDF and converted pages not found")
                )
            }
            return Result.success(
                HybridPdfPageSession(
                    context = context.applicationContext,
                    document = document,
                    fallbackSession = fallbackSession
                )
            )
        }
    }
}
