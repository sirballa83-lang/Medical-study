package com.example.library

import kotlin.math.roundToLong

const val MAX_PDF_SPLIT_PAGES = 300

sealed interface PdfPageRangeResult {
    data class Valid(
        val pages: List<Int>
    ) : PdfPageRangeResult {
        val pageCount: Int get() = pages.size
    }

    data class Invalid(
        val message: String
    ) : PdfPageRangeResult
}

object PdfPageRangeParser {

    fun parse(
        input: String,
        totalPages: Int,
        maxPages: Int = MAX_PDF_SPLIT_PAGES
    ): PdfPageRangeResult {
        if (totalPages <= 0) {
            return PdfPageRangeResult.Invalid("This document has no pages to split.")
        }
        val trimmedInput = input.trim()
        if (trimmedInput.isEmpty()) {
            return PdfPageRangeResult.Invalid("Enter a page range, e.g. 12-28, 45, 60-72.")
        }

        val rawSegments = trimmedInput.split(',')
        val selected = LinkedHashSet<Int>()

        for (rawSegment in rawSegments) {
            val token = rawSegment.trim()
            if (token.isEmpty()) {
                return PdfPageRangeResult.Invalid("Invalid page range: empty item between commas.")
            }

            if (token.contains('-')) {
                val bounds = token.split('-')
                if (bounds.size != 2) {
                    return PdfPageRangeResult.Invalid(
                        "Invalid range \"$token\". Use start-end, e.g. 12-28."
                    )
                }
                val startRaw = bounds[0].trim()
                val endRaw = bounds[1].trim()
                if (startRaw.isEmpty() || endRaw.isEmpty()) {
                    return PdfPageRangeResult.Invalid(
                        "Invalid range \"$token\". Use start-end, e.g. 12-28."
                    )
                }
                val start = startRaw.toIntOrNull()
                    ?: return PdfPageRangeResult.Invalid("Invalid page number \"$startRaw\" in \"$token\".")
                val end = endRaw.toIntOrNull()
                    ?: return PdfPageRangeResult.Invalid("Invalid page number \"$endRaw\" in \"$token\".")

                if (start == 0 || end == 0) {
                    return PdfPageRangeResult.Invalid("Page 0 is not valid. Page numbers start at 1.")
                }
                if (start < 0 || end < 0) {
                    return PdfPageRangeResult.Invalid("Negative page numbers are not valid.")
                }
                if (start > end) {
                    return PdfPageRangeResult.Invalid(
                        "Reversed range \"$start-$end\": start page must be less than or equal to end page."
                    )
                }
                if (end > totalPages) {
                    return PdfPageRangeResult.Invalid(
                        "Page $end exceeds document length ($totalPages ${if (totalPages == 1) "page" else "pages"})."
                    )
                }

                val rangeCount = end.toLong() - start.toLong() + 1L
                if (rangeCount > maxPages.toLong()) {
                    return PdfPageRangeResult.Invalid(
                        "Range $start-$end selects $rangeCount pages, which exceeds the $maxPages-page limit."
                    )
                }

                for (page in start..end) {
                    selected.add(page)
                    if (selected.size > maxPages) {
                        return PdfPageRangeResult.Invalid(
                            "Selection exceeds the $maxPages-page limit (maximum $maxPages pages per split)."
                        )
                    }
                }
            } else {
                val page = token.toIntOrNull()
                    ?: return PdfPageRangeResult.Invalid("Invalid page number \"$token\".")
                if (page == 0) {
                    return PdfPageRangeResult.Invalid("Page 0 is not valid. Page numbers start at 1.")
                }
                if (page < 0) {
                    return PdfPageRangeResult.Invalid("Negative page numbers are not valid.")
                }
                if (page > totalPages) {
                    return PdfPageRangeResult.Invalid(
                        "Page $page exceeds document length ($totalPages ${if (totalPages == 1) "page" else "pages"})."
                    )
                }
                selected.add(page)
                if (selected.size > maxPages) {
                    return PdfPageRangeResult.Invalid(
                        "Selection exceeds the $maxPages-page limit (maximum $maxPages pages per split)."
                    )
                }
            }
        }

        return PdfPageRangeResult.Valid(selected.toList())
    }

    fun estimateOutputSizeBytes(
        sourceFileSizeBytes: Long,
        totalPages: Int,
        selectedPageCount: Int
    ): Long {
        if (sourceFileSizeBytes <= 0L || totalPages <= 0 || selectedPageCount <= 0) return 0L
        val ratio = selectedPageCount.toDouble() / totalPages.toDouble()
        return (sourceFileSizeBytes.toDouble() * ratio).roundToLong().coerceAtLeast(1024L)
    }
}
