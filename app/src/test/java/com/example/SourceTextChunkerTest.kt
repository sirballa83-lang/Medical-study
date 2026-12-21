package com.example

import com.example.data.local.SOURCE_CHUNK_TARGET_CHARS
import com.example.data.local.SourceTextChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceTextChunkerTest {

    @Test
    fun blankText_returnsEmptyList() {
        val result = SourceTextChunker.splitPageTextIntoChunks(
            sourceId = "src_empty",
            pageNumber = 1,
            rawText = "   \n\t  "
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun shortText_preservesSourceIdAndPageNumber() {
        val result = SourceTextChunker.splitPageTextIntoChunks(
            sourceId = "src_short",
            pageNumber = 14,
            rawText = "Metabolic acidosis with elevated anion gap requires checking lactate and ketones."
        )
        assertEquals(1, result.size)
        assertEquals("src_short", result.single().sourceId)
        assertEquals(14, result.single().pageNumber)
        assertEquals(0, result.single().chunkIndex)
        assertEquals(
            "Metabolic acidosis with elevated anion gap requires checking lactate and ketones.",
            result.single().text
        )
    }

    @Test
    fun longPageText_splitsIntoAbout1000CharChunks_andKeepsSourceIdAndPageNumber() {
        val sentence =
            "Acute decompensated heart failure requires oxygen titration, loop diuretics, and daily weight checks. "
        val pageText = sentence.repeat(30) // ~3,090 chars

        val chunks = SourceTextChunker.splitPageTextIntoChunks(
            sourceId = "src_cardio",
            pageNumber = 7,
            rawText = pageText,
            targetChars = SOURCE_CHUNK_TARGET_CHARS
        )

        assertTrue("Expected at least 3 chunks for ~3,090 chars", chunks.size >= 3)
        chunks.forEachIndexed { idx, chunk ->
            assertEquals("src_cardio", chunk.sourceId)
            assertEquals(7, chunk.pageNumber)
            assertEquals(idx, chunk.chunkIndex)
            assertTrue(
                "Chunk $idx length ${chunk.text.length} should stay near 1,000 chars",
                chunk.text.length in 100..SOURCE_CHUNK_TARGET_CHARS
            )
        }
    }

    @Test
    fun unbrokenLongToken_splitsCleanlyWithinTargetWindow() {
        val unbroken = "A".repeat(2500)
        val chunks = SourceTextChunker.splitPageTextIntoChunks(
            sourceId = "src_unbroken",
            pageNumber = 3,
            rawText = unbroken,
            targetChars = SOURCE_CHUNK_TARGET_CHARS,
            startChunkIndex = 5
        )

        assertEquals(3, chunks.size)
        assertEquals(listOf(5, 6, 7), chunks.map { it.chunkIndex })
        assertTrue(chunks.all { it.sourceId == "src_unbroken" && it.pageNumber == 3 })
        assertEquals(2500, chunks.sumOf { it.text.length })
    }
}
