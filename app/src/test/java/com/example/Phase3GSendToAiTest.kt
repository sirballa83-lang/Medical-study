package com.example

import android.content.Intent
import com.example.data.local.SendToAiCoordinator
import com.example.data.local.SendToAiDispatchResult
import com.example.data.local.SendToAiUiState
import com.example.data.model.SEND_TO_AI_CLOSING_INSTRUCTION
import com.example.data.model.SEND_TO_AI_MAX_CHARS
import com.example.data.model.SEND_TO_AI_PRIVACY_WARNING
import com.example.data.model.SendToAiPayloadBuilder
import com.example.data.model.SendToAiPendingAction
import com.example.data.model.SendToAiSourceRequest
import com.example.data.model.SendToAiTemplate
import com.example.data.model.formatLibrarySourceLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3GSendToAiTest {

    @Test
    fun `templates include source label when present closing instruction and allow free question`() {
        val coordinator = SendToAiCoordinator()
        val source = formatLibrarySourceLabel(
            activeDocumentTitle = "Harrison Nephrology",
            fallbackDocumentTitle = "Harrison Nephrology",
            page = 14
        )
        coordinator.openSheet(
            SendToAiSourceRequest(
                contentTitle = "Harrison Nephrology (p. 14)",
                bodyText = "Hyperkalemia with peaked T waves requires IV calcium gluconate.",
                sourceLabel = source
            )
        )

        var active = coordinator.uiState.value as SendToAiUiState.Active
        assertEquals(SendToAiTemplate.EXPLAIN_THIS, active.selectedTemplate)
        assertTrue(active.previewText.contains(SendToAiTemplate.EXPLAIN_THIS.promptText))
        assertTrue(active.previewText.contains("Hyperkalemia with peaked T waves requires IV calcium gluconate."))
        assertTrue(active.previewText.contains("From: Harrison Nephrology, p. 14"))
        assertTrue(active.previewText.endsWith(SEND_TO_AI_CLOSING_INSTRUCTION))
        assertEquals("Mark every drug dose and cutoff as [CHECK]. If you are not sure, say so.", SEND_TO_AI_CLOSING_INSTRUCTION)

        listOf(
            SendToAiTemplate.QUIZ_ME,
            SendToAiTemplate.CHECK_GUIDELINES,
            SendToAiTemplate.MAKE_ANKI_CARDS
        ).forEach { tpl ->
            coordinator.selectTemplate(tpl)
            active = coordinator.uiState.value as SendToAiUiState.Active
            assertTrue(active.previewText.contains(tpl.promptText))
            assertTrue(active.previewText.contains("From: Harrison Nephrology, p. 14"))
            assertTrue(active.previewText.contains(SEND_TO_AI_CLOSING_INSTRUCTION))
        }

        coordinator.selectTemplate(SendToAiTemplate.FREE_QUESTION)
        coordinator.updateCustomQuestion("What is the calcium gluconate onset of action?")
        active = coordinator.uiState.value as SendToAiUiState.Active
        assertTrue(active.previewText.startsWith("What is the calcium gluconate onset of action?"))
        assertTrue(active.previewText.contains("From: Harrison Nephrology, p. 14"))
        assertTrue(active.previewText.contains(SEND_TO_AI_CLOSING_INSTRUCTION))

        // Without source label (e.g., QBank wrong-answer log)
        coordinator.openSheet(
            SendToAiSourceRequest(
                contentTitle = "QBank Item",
                bodyText = "Chest pain radiating to back",
                sourceLabel = null
            )
        )
        active = coordinator.uiState.value as SendToAiUiState.Active
        assertFalse(active.previewText.contains("From:"))
        assertTrue(active.previewText.contains(SEND_TO_AI_CLOSING_INSTRUCTION))
    }

    @Test
    fun `text over 8000 characters shows over limit and blocks Copy and Share until shortened`() {
        val coordinator = SendToAiCoordinator()
        val oversizedBody = "A".repeat(8_200)
        coordinator.openSheet(
            SendToAiSourceRequest(
                contentTitle = "Long Excerpt",
                bodyText = oversizedBody,
                sourceLabel = "From: Long PDF, p. 3"
            )
        )

        val overState = coordinator.uiState.value as SendToAiUiState.Active
        assertTrue(overState.characterCount > SEND_TO_AI_MAX_CHARS)
        assertTrue(overState.isOverLimit)
        assertFalse(overState.canExecuteAction)

        val copyBlocked = coordinator.requestCopy()
        val shareBlocked = coordinator.requestShare()
        assertTrue(copyBlocked is SendToAiDispatchResult.BlockedOverLimit)
        assertTrue(shareBlocked is SendToAiDispatchResult.BlockedOverLimit)
        assertFalse("Privacy prompt must not trigger when blocked", coordinator.hasConfirmedPrivacyThisSession.value)

        // Shorten preview back below 8,000 characters (exact 8,000 limit is allowed)
        val shortened = "Short clinical summary\n\n$SEND_TO_AI_CLOSING_INSTRUCTION"
        coordinator.updatePreviewText(shortened)
        val okState = coordinator.uiState.value as SendToAiUiState.Active
        assertFalse(okState.isOverLimit)
        assertTrue(okState.canExecuteAction)

        assertEquals(SendToAiDispatchResult.NeedsPrivacyConfirmation, coordinator.requestShare())
        val confirmed = coordinator.confirmPrivacyAndContinue()
        assertEquals(SendToAiDispatchResult.ReadyToShare(shortened), confirmed)
    }

    @Test
    fun `privacy warning triggers once per session for first Copy or Share and resets on new session`() {
        assertEquals(
            "This sends text from your files to the app you choose. Only share material you are allowed to share.",
            SEND_TO_AI_PRIVACY_WARNING
        )

        val session1 = SendToAiCoordinator()
        session1.openSheet(
            SendToAiSourceRequest(
                contentTitle = "Session 1 Note",
                bodyText = "Note body text"
            )
        )

        // First Copy in session prompts privacy notice
        assertEquals(SendToAiDispatchResult.NeedsPrivacyConfirmation, session1.requestCopy())
        var active = session1.uiState.value as SendToAiUiState.Active
        assertEquals(SendToAiPendingAction.COPY, active.pendingPrivacyAction)

        // Cancel leaves session unconfirmed
        session1.cancelPrivacyConfirmation()
        assertFalse(session1.hasConfirmedPrivacyThisSession.value)

        // First Share in session prompts privacy notice, Continue completes Share and confirms session
        assertEquals(SendToAiDispatchResult.NeedsPrivacyConfirmation, session1.requestShare())
        active = session1.uiState.value as SendToAiUiState.Active
        val result = session1.confirmPrivacyAndContinue()
        assertEquals(SendToAiDispatchResult.ReadyToShare(active.previewText), result)
        assertTrue(session1.hasConfirmedPrivacyThisSession.value)

        // Subsequent Copy and Share in the same session do not prompt again
        val secondCopy = session1.requestCopy()
        assertTrue(secondCopy is SendToAiDispatchResult.ReadyToCopy)
        val secondShare = session1.requestShare()
        assertTrue(secondShare is SendToAiDispatchResult.ReadyToShare)

        // New app session prompts again before first Copy/Share
        val session2 = SendToAiCoordinator()
        session2.openSheet(
            SendToAiSourceRequest(
                contentTitle = "Session 2 Note",
                bodyText = "New session body"
            )
        )
        assertFalse(session2.hasConfirmedPrivacyThisSession.value)
        assertEquals(SendToAiDispatchResult.NeedsPrivacyConfirmation, session2.requestCopy())
    }

    @Test
    fun `share intent contains only preview text with no attached files or hardcoded app package`() {
        val coordinator = SendToAiCoordinator()
        coordinator.openSheet(
            SendToAiSourceRequest(
                contentTitle = "Reader Excerpt",
                bodyText = "Initial dose furosemide 40 mg IV",
                sourceLabel = "From: Cardiology Pocket Guide, p. 11"
            )
        )
        val editedText = "Edited question: Why give IV furosemide first?\n\nInitial dose furosemide 40 mg IV\n\nFrom: Cardiology Pocket Guide, p. 11\n\n$SEND_TO_AI_CLOSING_INSTRUCTION"
        coordinator.updatePreviewText(editedText)

        assertEquals(SendToAiDispatchResult.NeedsPrivacyConfirmation, coordinator.requestShare())
        val ready = coordinator.confirmPrivacyAndContinue() as SendToAiDispatchResult.ReadyToShare
        assertEquals(editedText, ready.plainText)

        val shareIntent = SendToAiPayloadBuilder.buildPlainTextShareIntent(ready.plainText)
        assertEquals(Intent.ACTION_SEND, shareIntent.action)
        assertEquals("text/plain", shareIntent.type)
        assertEquals(editedText, shareIntent.getStringExtra(Intent.EXTRA_TEXT))
        assertNull("Never hardcode any AI app package", shareIntent.`package`)
        assertNull("Never attach a component", shareIntent.component)
        assertNull("Never attach stream data or URI", shareIntent.data)
        assertNull("Never attach ClipData file URIs", shareIntent.clipData)
        assertFalse("Must never attach Intent.EXTRA_STREAM", shareIntent.hasExtra(Intent.EXTRA_STREAM))
    }
}
