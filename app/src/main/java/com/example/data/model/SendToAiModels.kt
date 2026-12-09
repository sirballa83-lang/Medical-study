package com.example.data.model

import android.content.Intent

const val SEND_TO_AI_MAX_CHARS = 8_000
const val SEND_TO_AI_CLOSING_INSTRUCTION =
    "Mark every drug dose and cutoff as [CHECK]. If you are not sure, say so."
const val SEND_TO_AI_PRIVACY_WARNING =
    "This sends text from your files to the app you choose. Only share material you are allowed to share."

enum class SendToAiTemplate(
    val label: String,
    val promptText: String
) {
    EXPLAIN_THIS(
        label = "Explain this",
        promptText = "Explain this clinical concept clearly, including mechanism, diagnostic approach, and board-exam pearls:"
    ),
    QUIZ_ME(
        label = "Quiz me on this",
        promptText = "Quiz me on this with 2-3 high-yield board-style questions (put answers and brief rationales below a divider):"
    ),
    CHECK_GUIDELINES(
        label = "Check this against guidelines",
        promptText = "Check this against current clinical guidelines (AHA/ACC, IDSA, KDIGO, GOLD, WHO/Ethiopian STG where relevant) and flag any updates or discrepancies:"
    ),
    MAKE_ANKI_CARDS(
        label = "Make Anki cards",
        promptText = "Create 2 high-yield Anki cards (one Cloze {{c1::...}} card and one Q&A card) from this material:"
    ),
    FREE_QUESTION(
        label = "Free question",
        promptText = ""
    )
}

enum class SendToAiPendingAction {
    COPY,
    SHARE
}

data class SendToAiSourceRequest(
    val contentTitle: String,
    val bodyText: String,
    val sourceLabel: String? = null
)

object SendToAiPayloadBuilder {
    fun buildPreviewText(
        template: SendToAiTemplate,
        customQuestion: String,
        bodyText: String,
        sourceLabel: String?
    ): String {
        val questionBlock = when (template) {
            SendToAiTemplate.FREE_QUESTION -> customQuestion.trim()
            else -> {
                val extra = customQuestion.trim()
                if (extra.isEmpty()) template.promptText else "${template.promptText}\n$extra"
            }
        }
        val cleanBody = bodyText.trim()
        val cleanSource = sourceLabel?.trim().orEmpty()

        return buildString {
            if (questionBlock.isNotEmpty()) {
                append(questionBlock)
                append("\n\n")
            }
            if (cleanBody.isNotEmpty()) {
                append(cleanBody)
                append("\n\n")
            }
            if (cleanSource.isNotEmpty()) {
                append(cleanSource)
                append("\n\n")
            }
            append(SEND_TO_AI_CLOSING_INSTRUCTION)
        }.trim()
    }

    fun buildPlainTextShareIntent(previewText: String): Intent {
        // Plain text only — strictly never attach a file, PDF, or file URI, and never hardcode any target package
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, previewText)
        }
    }
}
