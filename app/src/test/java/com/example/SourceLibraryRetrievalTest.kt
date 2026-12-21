package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.GroundedReply
import com.example.data.local.DocumentEntity
import com.example.data.local.LibraryRetrievalTurn
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.RetrievalSourceChoice
import com.example.data.local.SourceChunkEntity
import com.example.data.local.SourceDocumentEntity
import com.example.data.local.SourceLibraryRetriever
import com.example.data.local.TutorMessageEntity
import com.example.data.local.saveLibraryRetrievalNoteToRoom
import com.example.data.local.saveTutorMessagesToRoom
import com.example.data.model.SubjectTrack
import com.example.ui.screens.groundingStatusLabel
import com.example.ui.screens.parseTutorGroundingSources
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceLibraryRetrievalTest {

    private fun createInMemoryDb(): MedMasteryDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun matching_chunk_retrieves_top_5_plus_same_source_passes_ids_and_pages_and_cites_source() = runTest {
        val db = createInMemoryDb()
        try {
            val stgDoc = SourceDocumentEntity(
                id = "src_stg_2021",
                name = "Ethiopian_STG_2021.pdf",
                mimeType = "application/pdf",
                sizeBytes = 2048L,
                storedPath = "/tmp/stg.pdf",
                importedAt = 1000L
            )
            val otherDoc = SourceDocumentEntity(
                id = "src_neuro",
                name = "Neurology_Handbook.pdf",
                mimeType = "application/pdf",
                sizeBytes = 1024L,
                storedPath = "/tmp/neuro.pdf",
                importedAt = 1000L
            )
            db.sourceDocumentDao().insert(stgDoc)
            db.sourceDocumentDao().insert(otherDoc)

            // 6 matching STEMI/aspirin chunks + 2 non-matching same-source context chunks + 2 unrelated source chunks
            val chunks = listOf(
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 40, chunkIndex = 0, text = "STEMI aspirin 300 mg chewed loading dose immediately [CHECK]."),
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 41, chunkIndex = 0, text = "STEMI antiplatelet aspirin 300 mg plus clopidogrel regimen."),
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 42, chunkIndex = 0, text = "STEMI reperfusion with aspirin and fibrinolysis window."),
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 43, chunkIndex = 0, text = "STEMI discharge maintenance aspirin 75-100 mg daily."),
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 44, chunkIndex = 0, text = "STEMI high-risk patient aspirin contraindications check."),
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 45, chunkIndex = 0, text = "STEMI secondary prevention aspirin long-term follow up."),
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 46, chunkIndex = 0, text = "Beta-blocker titration in post-MI ward recovery."),
                SourceChunkEntity(sourceId = stgDoc.id, pageNumber = 47, chunkIndex = 0, text = "ACE inhibitor initiation within 24 hours if stable."),
                SourceChunkEntity(sourceId = otherDoc.id, pageNumber = 10, chunkIndex = 0, text = "Migraine prophylaxis with propranolol or topiramate."),
                SourceChunkEntity(sourceId = otherDoc.id, pageNumber = 11, chunkIndex = 0, text = "Status epilepticus benzodiazepine first-line bolus.")
            )
            db.sourceChunkDao().insertAll(chunks)

            val retriever = SourceLibraryRetriever.fromDatabase(db)
            val retrieval = retriever.retrieveForQuestion("What is the STEMI aspirin loading dose?")

            assertTrue(retrieval.libraryHasIndexedChunks)
            assertEquals("Top FTS match list must cap at 5", 5, retrieval.topMatchCount)
            assertEquals(5, retrieval.chunks.count { it.isTopMatch })
            // Plus the remaining 3 chunks from the SAME source (pages 45, 46, 47) -> total 8 from src_stg_2021
            assertEquals(8, retrieval.chunks.size)
            assertTrue(retrieval.chunks.all { it.sourceId == stgDoc.id })
            assertFalse(
                "Unrelated source chunks must not be included",
                retrieval.chunks.any { it.sourceId == otherDoc.id }
            )

            data class ModelCall(val question: String, val chunksPrompt: String, val useWebSearch: Boolean)
            val modelCalls = mutableListOf<ModelCall>()

            val answer = retriever.answerQuestion(
                question = "What is the STEMI aspirin loading dose?",
                allowWebSearch = true
            ) { q, promptChunks, useWebSearch ->
                modelCalls.add(ModelCall(q, promptChunks, useWebSearch))
                GroundedReply(
                    text = "Give aspirin 300 mg chewed immediately [CHECK] (Ethiopian_STG_2021.pdf, p. 40).",
                    modeLabel = "Indexed Library (Gemini 4 Hydrogen)",
                    groundingSources = emptyList()
                )
            }

            assertNotNull(answer)
            answer!!
            assertEquals(1, modelCalls.size)
            assertFalse("Library must be tried first without web search", modelCalls[0].useWebSearch)
            assertTrue(modelCalls[0].chunksPrompt.contains("Chunk ID:"))
            assertTrue(modelCalls[0].chunksPrompt.contains("Page: 40"))
            assertTrue(modelCalls[0].chunksPrompt.contains("Page: 47"))
            assertFalse(modelCalls[0].chunksPrompt.contains("Neurology_Handbook.pdf"))

            assertEquals(RetrievalSourceChoice.LIBRARY_ONLY, answer.sourceChoice)
            assertTrue(answer.sourceUsedSummary.contains("Indexed Library", ignoreCase = true))
            assertTrue(answer.answerText.contains("Ethiopian_STG_2021.pdf"))
            assertTrue(answer.answerText.contains("40"))
            assertEquals(listOf("Ethiopian_STG_2021.pdf · p. 40"), answer.groundingSources)

            val parsedSources = parseTutorGroundingSources(answer.groundingSources.joinToString("\n"))
            assertEquals("Grounded: 1 source", groundingStatusLabel(parsedSources))
        } finally {
            db.close()
        }
    }

    @Test
    fun no_matching_chunk_says_not_in_library_falls_back_library_then_web_search_and_labels_grounding() = runTest {
        val db = createInMemoryDb()
        try {
            val stgDoc = SourceDocumentEntity(
                id = "src_stg_only",
                name = "Ethiopian_STG_2021.pdf",
                mimeType = "application/pdf",
                sizeBytes = 512L,
                storedPath = "/tmp/stg_only.pdf",
                importedAt = 1000L
            )
            db.sourceDocumentDao().insert(stgDoc)
            db.sourceChunkDao().insertAll(
                listOf(
                    SourceChunkEntity(
                        sourceId = stgDoc.id,
                        pageNumber = 12,
                        chunkIndex = 0,
                        text = "Community-acquired pneumonia empiric amoxicillin regimen [CHECK]."
                    )
                )
            )

            val retriever = SourceLibraryRetriever.fromDatabase(db)

            // 1) No matching chunk with web search OFF -> says "not in library" and ungrounded tutor label
            var offlineCalls = 0
            val offlineAnswer = retriever.answerQuestion(
                question = "What is the protocol for quantum zebrafish fever?",
                allowWebSearch = false
            ) { _, _, _ ->
                offlineCalls++
                GroundedReply("Should not be called", "Unused", emptyList())
            }

            assertNotNull(offlineAnswer)
            offlineAnswer!!
            assertEquals(0, offlineCalls)
            assertEquals(RetrievalSourceChoice.LIBRARY_NO_WEB_SEARCH, offlineAnswer.sourceChoice)
            assertTrue(offlineAnswer.answerText.contains("not in library", ignoreCase = true))
            assertTrue(offlineAnswer.groundingSources.isEmpty())
            assertEquals(
                "Not grounded: verify before relying.",
                groundingStatusLabel(parseTutorGroundingSources(offlineAnswer.groundingSources.joinToString("\n")))
            )

            // 2) No matching chunk with web search ON -> library first (0 hits), then web search, states which used
            val searchModesCalled = mutableListOf<Boolean>()
            val webFallbackAnswer = retriever.answerQuestion(
                question = "What is the protocol for quantum zebrafish fever?",
                allowWebSearch = true
            ) { _, chunksPrompt, useWebSearch ->
                searchModesCalled.add(useWebSearch)
                assertEquals("", chunksPrompt)
                GroundedReply(
                    text = "Not in library. Based on web guidelines, monitor vitals [CHECK].",
                    modeLabel = "Web Search Fallback (Gemini 4 Hydrogen)",
                    groundingSources = listOf(
                        "WHO Guideline 2025 — https://who.int/guideline",
                        "CDC Reference — https://cdc.gov/ref"
                    )
                )
            }

            assertNotNull(webFallbackAnswer)
            webFallbackAnswer!!
            assertEquals(listOf(true), searchModesCalled)
            assertEquals(RetrievalSourceChoice.LIBRARY_THEN_WEB_SEARCH, webFallbackAnswer.sourceChoice)
            assertTrue(webFallbackAnswer.answerText.contains("not in library", ignoreCase = true))
            assertTrue(webFallbackAnswer.sourceUsedSummary.contains("Web search", ignoreCase = true))
            assertEquals(2, webFallbackAnswer.groundingSources.size)
            assertEquals(
                "Grounded: 2 sources",
                groundingStatusLabel(parseTutorGroundingSources(webFallbackAnswer.groundingSources.joinToString("\n")))
            )

            // 3) Matching FTS keyword hit, but library chunks do not support claim -> library first, then web search
            val twoStepModes = mutableListOf<Boolean>()
            val unsupportedHitFallback = retriever.answerQuestion(
                question = "What is the pediatric IV amoxicillin dose for meningitis?",
                allowWebSearch = true
            ) { _, _, useWebSearch ->
                twoStepModes.add(useWebSearch)
                if (!useWebSearch) {
                    GroundedReply(
                        text = "Not in library. The provided chunks do not mention meningitis dosing.",
                        modeLabel = "Indexed Library (Gemini 4 Hydrogen)",
                        groundingSources = emptyList()
                    )
                } else {
                    GroundedReply(
                        text = "Not in library. Empiric neonatal meningitis therapy requires verification [CHECK].",
                        modeLabel = "Web Search Fallback (Gemini 4 Hydrogen)",
                        groundingSources = emptyList()
                    )
                }
            }

            assertNotNull(unsupportedHitFallback)
            unsupportedHitFallback!!
            assertEquals("Must attempt library (false) first, then web search (true)", listOf(false, true), twoStepModes)
            assertEquals(RetrievalSourceChoice.LIBRARY_THEN_WEB_SEARCH, unsupportedHitFallback.sourceChoice)
            assertTrue(unsupportedHitFallback.answerText.contains("not in library", ignoreCase = true))
            assertEquals(
                "Not grounded: verify before relying.",
                groundingStatusLabel(parseTutorGroundingSources(unsupportedHitFallback.groundingSources.joinToString("\n")))
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun empty_library_changes_nothing_and_leaves_existing_paths_untouched() = runTest {
        val db = createInMemoryDb()
        try {
            val retriever = SourceLibraryRetriever.fromDatabase(db)
            assertFalse(retriever.hasIndexedChunks())

            val retrieval = retriever.retrieveForQuestion("What is the STEMI aspirin dose?")
            assertFalse(retrieval.libraryHasIndexedChunks)
            assertEquals(0, retrieval.topMatchCount)
            assertTrue(retrieval.chunks.isEmpty())

            var modelCallCount = 0
            val result = retriever.answerQuestion(
                question = "What is the STEMI aspirin dose?",
                allowWebSearch = true
            ) { _, _, _ ->
                modelCallCount++
                GroundedReply("Should not run", "Unused", emptyList())
            }

            assertNull("Empty indexed library must return null so legacy flow runs unchanged", result)
            assertEquals(0, modelCallCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun existing_tutor_and_library_note_persistence_works_without_altering_source_chunks() = runTest {
        val db = createInMemoryDb()
        try {
            val doc = DocumentEntity(
                id = "doc_existing",
                title = "Ward Reference",
                originalFileName = "ward.pdf",
                storedFileName = "ward.pdf",
                mimeType = "application/pdf",
                subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
                pageCount = 10,
                characterCount = 500,
                fileSizeBytes = 1000L,
                hasExtractableText = true,
                lastPageRead = 3
            )
            db.documentDao().insertDocumentWithPages(doc, emptyList())

            saveTutorMessagesToRoom(
                db,
                listOf(
                    TutorMessageEntity(role = "user", content = "Check aspirin dose", modeLabel = "Indexed Library"),
                    TutorMessageEntity(
                        role = "model",
                        content = "Source used: Indexed Library\n\nAspirin 300 mg [CHECK] (Ethiopian_STG_2021.pdf, p. 40).",
                        modeLabel = "Source Used: Indexed Library",
                        groundingSources = "Ethiopian_STG_2021.pdf · p. 40"
                    )
                )
            )
            val savedMessages = db.tutorMessageDao().getAllOnce()
            assertEquals(2, savedMessages.size)
            assertEquals("Ethiopian_STG_2021.pdf · p. 40", savedMessages[1].groundingSources)

            val savedNote = saveLibraryRetrievalNoteToRoom(
                database = db,
                document = doc,
                turn = LibraryRetrievalTurn(
                    id = "ret_1",
                    question = "Aspirin dose?",
                    answer = "Aspirin 300 mg [CHECK] (Ethiopian_STG_2021.pdf, p. 40).",
                    modeLabel = "Source Used: Indexed Library",
                    sourceUsedSummary = "Source used: Indexed Library",
                    groundingSources = listOf("Ethiopian_STG_2021.pdf · p. 40"),
                    allowWebSearch = false
                )
            )
            assertNotNull(savedNote)
            assertEquals(1, db.notebookNoteDao().getAllOnce().size)
        } finally {
            db.close()
        }
    }
}
