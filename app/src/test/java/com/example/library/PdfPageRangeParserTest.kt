package com.example.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageRangeParserTest {

    @Test
    fun parse_singleRange12To28_returns17PagesInOrder() {
        val result = PdfPageRangeParser.parse("12-28", totalPages = 100)
        assertTrue(result is PdfPageRangeResult.Valid)
        val valid = result as PdfPageRangeResult.Valid
        assertEquals(17, valid.pageCount)
        assertEquals((12..28).toList(), valid.pages)
    }

    @Test
    fun parse_combinedRangesAndSinglePages_preservesOrder() {
        val result = PdfPageRangeParser.parse("12-14, 45, 60-62", totalPages = 100)
        assertTrue(result is PdfPageRangeResult.Valid)
        val valid = result as PdfPageRangeResult.Valid
        assertEquals(listOf(12, 13, 14, 45, 60, 61, 62), valid.pages)
    }

    @Test
    fun parse_duplicatePages_removesDuplicatesAndPreservesFirstOrder() {
        val result = PdfPageRangeParser.parse("45, 12-14, 13, 45, 10-12", totalPages = 100)
        assertTrue(result is PdfPageRangeResult.Valid)
        val valid = result as PdfPageRangeResult.Valid
        assertEquals(listOf(45, 12, 13, 14, 10, 11), valid.pages)
    }

    @Test
    fun parse_emptyOrBlank_rejectsWithClearMessage() {
        val empty = PdfPageRangeParser.parse("", totalPages = 50)
        assertTrue(empty is PdfPageRangeResult.Invalid)
        assertTrue((empty as PdfPageRangeResult.Invalid).message.contains("Enter a page range"))

        val blank = PdfPageRangeParser.parse("   ", totalPages = 50)
        assertTrue(blank is PdfPageRangeResult.Invalid)
    }

    @Test
    fun parse_reversedRange_rejectsWithClearMessage() {
        val result = PdfPageRangeParser.parse("28-12", totalPages = 100)
        assertTrue(result is PdfPageRangeResult.Invalid)
        val msg = (result as PdfPageRangeResult.Invalid).message
        assertTrue(msg.contains("Reversed range", ignoreCase = true))
    }

    @Test
    fun parse_pageZero_rejectsWithClearMessage() {
        val singleZero = PdfPageRangeParser.parse("0", totalPages = 100)
        assertTrue(singleZero is PdfPageRangeResult.Invalid)
        assertTrue((singleZero as PdfPageRangeResult.Invalid).message.contains("Page 0"))

        val rangeWithZero = PdfPageRangeParser.parse("0-5", totalPages = 100)
        assertTrue(rangeWithZero is PdfPageRangeResult.Invalid)
        assertTrue((rangeWithZero as PdfPageRangeResult.Invalid).message.contains("Page 0"))
    }

    @Test
    fun parse_pageExceedingTotalPages_rejectsWithClearMessage() {
        val singleOver = PdfPageRangeParser.parse("101", totalPages = 100)
        assertTrue(singleOver is PdfPageRangeResult.Invalid)
        assertTrue((singleOver as PdfPageRangeResult.Invalid).message.contains("exceeds document length"))

        val rangeOver = PdfPageRangeParser.parse("12-28, 95-105", totalPages = 100)
        assertTrue(rangeOver is PdfPageRangeResult.Invalid)
        assertTrue((rangeOver as PdfPageRangeResult.Invalid).message.contains("105"))
    }

    @Test
    fun parse_malformedSyntax_rejectsWithClearMessage() {
        val cases = listOf("abc", "1-2-3", "-5", "5-", "12,,14", "12-14,")
        cases.forEach { badInput ->
            val result = PdfPageRangeParser.parse(badInput, totalPages = 100)
            assertTrue("Expected Invalid for '$badInput'", result is PdfPageRangeResult.Invalid)
            assertTrue((result as PdfPageRangeResult.Invalid).message.isNotBlank())
        }
    }

    @Test
    fun parse_exceeding300PageLimit_rejectsWithClearMessage() {
        val overSingleRange = PdfPageRangeParser.parse("1-301", totalPages = 500)
        assertTrue(overSingleRange is PdfPageRangeResult.Invalid)
        assertTrue((overSingleRange as PdfPageRangeResult.Invalid).message.contains("300"))

        val overMultipleRanges = PdfPageRangeParser.parse("1-200, 201-301", totalPages = 500)
        assertTrue(overMultipleRanges is PdfPageRangeResult.Invalid)
        assertTrue((overMultipleRanges as PdfPageRangeResult.Invalid).message.contains("300"))

        val exactLimitWithOverlap = PdfPageRangeParser.parse("1-200, 150-300", totalPages = 500)
        assertTrue(exactLimitWithOverlap is PdfPageRangeResult.Valid)
        assertEquals(300, (exactLimitWithOverlap as PdfPageRangeResult.Valid).pageCount)
    }

    @Test
    fun estimateOutputSizeBytes_scalesProportionally() {
        val estimate = PdfPageRangeParser.estimateOutputSizeBytes(
            sourceFileSizeBytes = 10_000_000L,
            totalPages = 100,
            selectedPageCount = 17
        )
        assertEquals(1_700_000L, estimate)
    }
}
