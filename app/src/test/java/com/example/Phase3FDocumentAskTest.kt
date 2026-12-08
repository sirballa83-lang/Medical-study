package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AskQuotaStore
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentPageEntity
import com.example.data.local.LibraryAskCoordinator
import com.example.data.local.LibraryAskUiState
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.model.ASK_ANSWER_PROVENANCE_NOTICE
import com.example.data.model.ASK_STRICT_INSTRUCTION
import com.example.data.model.DAILY_ASK_REQUEST_LIMIT_PER_DOC
import com.example.data.model.MAX_ASK_CHAT_TURNS
import com.example.data.model.SubjectTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3FDocumentAskTest {

    private fun sampleDoc(
        id: String = "doc_ask_1",
        title: String = "Harrison Respiratory Medicine",
        pageCount: Int = 30,
        lastPageRead: Int = 1
    ) = DocumentEntity(
        id = id,
        title = title,
        originalFileName = "$title.pdf",
        storedFileName = "$id.pdf",
        mimeType = "application/pdf",
        subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
        pageCount = pageCount,
        characterCount = pageCount * 200,
        fileSizeBytes = 72_000L,
        hasExtractableText = true,
        importedAt = 1000L,
        lastPageRead = lastPageRead
    )

    private fun seedPages(docId: String, pageCount: Int): List<DocumentPageEntity> =
        (1..pageCount).map { pageNo ->
            DocumentPageEntity(
                documentId = docId,
                pageNumber = pageNo,
                text = "Content on page $pageNo for $docId: dexamethasone 6 mg IV [CHECK]."
            )
        }

    @Test
    fun `opening sheet typing and switching send nothing until Continue and default page range follows reader`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val askPrefs = context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
        askPrefs.edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val quotaStore = AskQuotaStore(context)
            val docUnopened = sampleDoc(id = "doc_unopened", pageCount = 12, lastPageRead = 1)
            val docOpened = sampleDoc(id = "doc_opened", pageCount = 10, lastPageRead = 7)
            val docOther = sampleDoc(id = "doc_other", pageCount = 5, lastPageRead = 1)
            db.documentDao().insertDocumentWithPages(docUnopened, seedPages(docUnopened.id, 12))
            db.documentDao().insertDocumentWithPages(docOpened, seedPages(docOpened.id, 10))
            db.documentDao().insertDocumentWithPages(docOther, seedPages(docOther.id, 5))

            data class CapturedAsk(
                val pagesText: String,
                val startPage: Int,
                val endPage: Int,
                val question: String,
                val historySize: Int,
                val instruction: String
            )

            val calls = mutableListOf<CapturedAsk>()
            val coordinator = LibraryAskCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { pagesText, start, end, question, history, instruction ->
                calls.add(CapturedAsk(pagesText, start, end, question, history.size, instruction))
                "Answer quoting [p. $start] for '$question'."
            }

            // Unopened doc from Library -> defaults to pp. 1..3
            coordinator.openSheet(docUnopened, currentPage = null, nowMillis = 1_700_000_000_000L)
            var active = coordinator.uiState.value as LibraryAskUiState.Active
            assertEquals(1, active.startPage)
            assertEquals(3, active.endPage)
            assertFalse(active.allowGeneralKnowledge)
            assertEquals(0, calls.size)

            // Opened doc from Reader at p. 9 (of 10) -> defaults to pp. 9..10 (current + next 2 clamped)
            coordinator.openSheet(docOpened, currentPage = 9, nowMillis = 1_700_000_000_000L)
            active = coordinator.uiState.value as LibraryAskUiState.Active
            assertEquals(9, active.startPage)
            assertEquals(10, active.endPage)

            // Reset to p. 4..6, type question, toggle general knowledge OFF -> still 0 Gemini calls
            coordinator.updateRange(4, 6, nowMillis = 1_700_000_000_000L)
            coordinator.updateQuestionDraft("What is the steroid dose?")
            coordinator.setAllowGeneralKnowledge(false)
            assertEquals(0, calls.size)

            // Step 1: requestOrSendQuestion opens confirmation prompt -> still 0 Gemini calls!
            coordinator.requestOrSendQuestion(nowMillis = 1_700_000_000_000L)
            active = coordinator.uiState.value as LibraryAskUiState.Active
            assertTrue(active.awaitingConfirmation)
            assertEquals(
                "This sends the text of pages 4 to 6 and your question to Google Gemini. Your file is not uploaded. Follow-up questions in this chat send the same pages again. Continue?",
                active.confirmationPromptText()
            )
            assertEquals("Confirmation must NOT trigger Gemini call yet", 0, calls.size)

            // Step 2: Tap Continue -> executes call with ONLY pages 4..6 and strict instruction
            coordinator.confirmAndSend(nowMillis = 1_700_000_000_000L)
            assertEquals(1, calls.size)
            assertEquals(4, calls[0].startPage)
            assertEquals(6, calls[0].endPage)
            assertEquals(ASK_STRICT_INSTRUCTION, calls[0].instruction)
            assertTrue(calls[0].instruction.contains("Answer only from the supplied pages"))
            assertTrue(calls[0].pagesText.contains("[Page 4]"))
            assertTrue(calls[0].pagesText.contains("[Page 6]"))
            assertFalse(calls[0].pagesText.contains("[Page 3]"))
            assertFalse(calls[0].pagesText.contains("[Page 7]"))
            assertFalse("Must never attach another document", calls[0].pagesText.contains("doc_other"))

            // Toggle general knowledge ON for follow-up -> instruction includes "From general knowledge, verify"
            coordinator.setAllowGeneralKnowledge(true)
            coordinator.updateQuestionDraft("Explain the physiology too")
            coordinator.requestOrSendQuestion(nowMillis = 1_700_000_000_000L)
            assertEquals(2, calls.size)
            assertTrue(calls[1].instruction.contains("From general knowledge, verify"))
            assertEquals(1, calls[1].historySize)
        } finally {
            askPrefs.edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `25 page range is refused with a message and never split into chunks`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val askPrefs = context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
        askPrefs.edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val quotaStore = AskQuotaStore(context)
            val doc = sampleDoc(id = "doc_25p", pageCount = 30)
            db.documentDao().insertDocumentWithPages(doc, seedPages(doc.id, 30))

            var geminiCallCount = 0
            val coordinator = LibraryAskCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _, _, _ ->
                geminiCallCount++
                "Should not run"
            }

            coordinator.openSheet(doc, currentPage = 1)
            coordinator.updateRange(1, 25)
            coordinator.updateQuestionDraft("Summarize diagnostic criteria")

            val active = coordinator.uiState.value as LibraryAskUiState.Active
            assertEquals(25, active.selectedPageCount)
            assertFalse(active.isRangeWithinLimit)
            assertNotNull(active.rangeValidationMessage)
            assertTrue(active.rangeValidationMessage!!.contains("20 pages"))

            // Neither requestOrSendQuestion nor confirmAndSend can bypass >20 page cap
            coordinator.requestOrSendQuestion()
            val afterReq = coordinator.uiState.value as LibraryAskUiState.Active
            assertFalse(afterReq.awaitingConfirmation)
            assertTrue(afterReq.errorMessage!!.contains("20 pages"))

            coordinator.confirmAndSend()
            assertEquals("25-page range must make 0 Gemini calls", 0, geminiCallCount)
        } finally {
            askPrefs.edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `21st question in a day for one document is blocked and resets next day`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val askPrefs = context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
        askPrefs.edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val doc = sampleDoc(id = "doc_daily_cap", pageCount = 5)
            db.documentDao().insertDocumentWithPages(doc, seedPages(doc.id, 5))

            val day1Millis = 1_700_000_000_000L
            val day2Millis = day1Millis + 24L * 60L * 60L * 1000L
            var totalCalls = 0

            val store1 = AskQuotaStore(context)
            val coord1 = LibraryAskCoordinator(
                repository = repo,
                quotaStore = store1,
                serviceHandlesTransientFallback = false
            ) { _, _, _, q, _, _ ->
                totalCalls++
                "Reply #$totalCalls to $q [p. 1]"
            }

            coord1.openSheet(doc, currentPage = 1, nowMillis = day1Millis)
            repeat(DAILY_ASK_REQUEST_LIMIT_PER_DOC) { idx ->
                coord1.updateQuestionDraft("Question #${idx + 1}")
                if (idx == 0) {
                    coord1.requestOrSendQuestion(nowMillis = day1Millis)
                    coord1.confirmAndSend(nowMillis = day1Millis)
                } else {
                    coord1.requestOrSendQuestion(nowMillis = day1Millis)
                }
            }
            assertEquals(20, totalCalls)
            assertEquals(0, (coord1.uiState.value as LibraryAskUiState.Active).remainingToday)

            // Re-instantiate quota store + coordinator (simulate restart): 21st question blocked with 0 calls
            val store2 = AskQuotaStore(context)
            assertEquals(0, store2.getRemainingToday(doc.id, day1Millis))

            val coord2 = LibraryAskCoordinator(
                repository = repo,
                quotaStore = store2,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _, _, _ ->
                totalCalls++
                "Blocked"
            }

            coord2.openSheet(doc, currentPage = 1, nowMillis = day1Millis)
            coord2.updateQuestionDraft("21st question?")
            coord2.requestOrSendQuestion(nowMillis = day1Millis)
            val blocked = coord2.uiState.value as LibraryAskUiState.Active
            assertTrue(blocked.errorMessage!!.contains("Daily limit", ignoreCase = true))

            coord2.confirmAndSend(nowMillis = day1Millis)
            assertEquals("21st question must make 0 Gemini calls", 20, totalCalls)

            // Day 2 resets remaining to 20
            assertEquals(DAILY_ASK_REQUEST_LIMIT_PER_DOC, store2.getRemainingToday(doc.id, day2Millis))
        } finally {
            askPrefs.edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `chat keeps last 6 turns in memory only clears on dismiss and saves answer via 3B notes path`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val askPrefs = context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
        askPrefs.edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val quotaStore = AskQuotaStore(context)
            val doc = sampleDoc(id = "doc_chat_6", title = "STG 2021 Sepsis", pageCount = 15)
            db.documentDao().insertDocumentWithPages(doc, seedPages(doc.id, 15))

            val seenHistoryCounts = mutableListOf<Int>()
            val coordinator = LibraryAskCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, s, e, q, history, _ ->
                seenHistoryCounts.add(history.size)
                "Response to $q citing [p. $s-$e]"
            }

            coordinator.openSheet(doc, currentPage = 4)
            // Send 8 questions -> history retained in memory stays capped at 6 turns
            for (i in 1..8) {
                coordinator.updateQuestionDraft("Q$i")
                if (i == 1) {
                    coordinator.requestOrSendQuestion()
                    coordinator.confirmAndSend()
                } else {
                    coordinator.requestOrSendQuestion()
                }
            }

            val active = coordinator.uiState.value as LibraryAskUiState.Active
            assertEquals(MAX_ASK_CHAT_TURNS, active.turns.size)
            assertEquals(listOf("Q3", "Q4", "Q5", "Q6", "Q7", "Q8"), active.turns.map { it.question })
            // Turn 8 saw 6 prior turns (capped from 7)
            assertEquals(6, seenHistoryCounts.last())

            // Save answer as note uses existing Phase 3B path with title, page range, and provenance label
            val targetTurn = active.turns.last()
            assertTrue(coordinator.saveTurnAsNote(targetTurn.id))

            val updatedActive = coordinator.uiState.value as LibraryAskUiState.Active
            assertTrue(updatedActive.turns.last().isSavedAsNote)

            val savedNotes = db.notebookNoteDao().getAllOnce()
            assertEquals(1, savedNotes.size)
            val savedNote = savedNotes.first()
            assertEquals(doc.id, savedNote.sourceDocumentId)
            assertEquals(4, savedNote.sourcePage)
            assertFalse(savedNote.isBookmarked)
            assertFalse(savedNote.isUserIngested)
            assertTrue(savedNote.cleanedMarkdown.contains(ASK_ANSWER_PROVENANCE_NOTICE))
            assertTrue(savedNote.cleanedMarkdown.contains("STG 2021 Sepsis, pp. 4-6"))
            assertTrue(savedNote.userComment.contains("STG 2021 Sepsis, pp. 4-6"))
            assertTrue(savedNote.userComment.contains(ASK_ANSWER_PROVENANCE_NOTICE))

            // Closing the sheet clears in-memory chat completely
            coordinator.dismiss()
            assertTrue(coordinator.uiState.value is LibraryAskUiState.Idle)
        } finally {
            askPrefs.edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun `failed ask retries at most once zero times for app check and leaves state unchanged`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val askPrefs = context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
        askPrefs.edit().clear().commit()
        try {
            val repo = MedRepository(db, context)
            val quotaStore = AskQuotaStore(context)
            val doc = sampleDoc(id = "doc_ask_err", pageCount = 8)
            db.documentDao().insertDocumentWithPages(doc, seedPages(doc.id, 8))
            val now = 1_700_000_000_000L

            // 1) No internet (UnknownHostException): max 1 retry (2 calls total), leaves turns & quota unchanged
            var netCalls = 0
            val netCoord = LibraryAskCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _, _, _ ->
                netCalls++
                throw UnknownHostException("Unable to resolve host")
            }
            netCoord.openSheet(doc, currentPage = 1, nowMillis = now)
            netCoord.updateQuestionDraft("Initial question")
            netCoord.requestOrSendQuestion(nowMillis = now)
            netCoord.confirmAndSend(nowMillis = now)

            val netState = netCoord.uiState.value as LibraryAskUiState.Active
            assertTrue(netState.errorMessage!!.contains("internet", ignoreCase = true))
            assertEquals("No internet must retry at most once", 2, netCalls)
            assertTrue(netState.turns.isEmpty())
            assertEquals("Initial question", netState.questionDraft)
            assertEquals(DAILY_ASK_REQUEST_LIMIT_PER_DOC, quotaStore.getRemainingToday(doc.id, now))

            // 2) App Check rejected (403): 0 retries (1 call), leaves everything unchanged
            var appCheckCalls = 0
            val acCoord = LibraryAskCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _, _, _ ->
                appCheckCalls++
                throw IllegalStateException("HTTP 403 PERMISSION_DENIED: App Check token rejected")
            }
            acCoord.openSheet(doc, currentPage = 2, nowMillis = now)
            acCoord.updateQuestionDraft("Second question")
            acCoord.requestOrSendQuestion(nowMillis = now)
            acCoord.confirmAndSend(nowMillis = now)

            val acState = acCoord.uiState.value as LibraryAskUiState.Active
            assertTrue(acState.errorMessage!!.contains("App Check", ignoreCase = true))
            assertEquals("App Check rejection must NOT auto-retry", 1, appCheckCalls)
            assertTrue(acState.turns.isEmpty())
            assertEquals(DAILY_ASK_REQUEST_LIMIT_PER_DOC, quotaStore.getRemainingToday(doc.id, now))

            // 3) Quota exceeded (429): max 1 retry (2 calls), leaves everything unchanged
            var quotaCalls = 0
            val qCoord = LibraryAskCoordinator(
                repository = repo,
                quotaStore = quotaStore,
                serviceHandlesTransientFallback = false
            ) { _, _, _, _, _, _ ->
                quotaCalls++
                throw IllegalStateException("HTTP 429 RESOURCE_EXHAUSTED: Quota exceeded")
            }
            qCoord.openSheet(doc, currentPage = 2, nowMillis = now)
            qCoord.updateQuestionDraft("Third question")
            qCoord.requestOrSendQuestion(nowMillis = now)
            qCoord.confirmAndSend(nowMillis = now)

            val qState = qCoord.uiState.value as LibraryAskUiState.Active
            assertTrue(qState.errorMessage!!.contains("quota", ignoreCase = true))
            assertEquals("Quota exceeded must retry at most once", 2, quotaCalls)
            assertTrue(qState.turns.isEmpty())
            assertEquals(1, db.documentDao().getAllDocumentsOnce().size)
        } finally {
            askPrefs.edit().clear().commit()
            db.close()
        }
    }
}
