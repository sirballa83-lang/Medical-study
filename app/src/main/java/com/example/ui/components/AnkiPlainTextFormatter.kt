package com.example.ui.components

import com.example.data.local.AppSearchEngine
import java.net.URLDecoder

/**
 * Pure Kotlin/Compose-friendly text formatter for Anki list rows so no WebView is created in lists.
 * - Replaces <img> tags with an image placeholder showing the file name.
 * - On the front, renders cloze deletions ({{c1::answer}} or {{c1::answer::hint}}) as "[...]".
 * - On the back, unwraps cloze deletions to reveal the plain answer text.
 * - Strips remaining HTML markup and decodes common HTML entities via [AppSearchEngine.cleanAnkiMarkup].
 */
object AnkiPlainTextFormatter {

    private val imgTagPattern = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val imgSrcQuotedPattern = Regex("""\bsrc\s*=\s*(["'])([^"']*)\1""", RegexOption.IGNORE_CASE)
    private val imgSrcUnquotedPattern = Regex("""\bsrc\s*=\s*([^\s"'=<>`]+)""", RegexOption.IGNORE_CASE)
    private val clozePattern = Regex("""\{\{c\d+::([\s\S]*?)(?:::([\s\S]*?))?\}\}""", RegexOption.IGNORE_CASE)
    private val soundTagPattern = Regex("""\[sound:([^\]]+)\]""", RegexOption.IGNORE_CASE)

    fun formatFrontPlainText(rawHtml: String, maskCloze: Boolean): String {
        if (rawHtml.isBlank()) return ""
        val withImagePlaceholders = replaceImagesWithPlaceholders(rawHtml)
        val withSoundPlaceholders = soundTagPattern.replace(withImagePlaceholders) { match ->
            val fileName = extractFileName(match.groupValues[1])
            if (fileName.isNotBlank()) "[Audio: $fileName]" else "[Audio]"
        }
        val withClozeHandled = if (maskCloze) {
            clozePattern.replace(withSoundPlaceholders, "[...]")
        } else {
            unwrapClozeText(withSoundPlaceholders)
        }
        return AppSearchEngine.cleanAnkiMarkup(withClozeHandled, preserveNewlines = true)
    }

    fun formatBackPlainText(rawHtml: String): String {
        if (rawHtml.isBlank()) return ""
        val withImagePlaceholders = replaceImagesWithPlaceholders(rawHtml)
        val withSoundPlaceholders = soundTagPattern.replace(withImagePlaceholders) { match ->
            val fileName = extractFileName(match.groupValues[1])
            if (fileName.isNotBlank()) "[Audio: $fileName]" else "[Audio]"
        }
        val unwrapped = unwrapClozeText(withSoundPlaceholders)
        return AppSearchEngine.cleanAnkiMarkup(unwrapped, preserveNewlines = true)
    }

    fun extractImageFileNames(rawHtml: String): List<String> {
        if (!rawHtml.contains("<img", ignoreCase = true)) return emptyList()
        return imgTagPattern.findAll(rawHtml).mapNotNull { match ->
            val rawSrc = extractImgSrc(match.value)
            extractFileName(rawSrc).takeIf { it.isNotBlank() }
        }.toList()
    }

    fun containsCloze(rawHtml: String): Boolean = clozePattern.containsMatchIn(rawHtml)

    private fun replaceImagesWithPlaceholders(html: String): String {
        if (!html.contains("<img", ignoreCase = true)) return html
        return imgTagPattern.replace(html) { match ->
            val fileName = extractFileName(extractImgSrc(match.value))
            if (fileName.isNotBlank()) {
                "\n[Image: $fileName]\n"
            } else {
                "\n[Image]\n"
            }
        }
    }

    private fun unwrapClozeText(text: String): String {
        return clozePattern.replace(text) { match ->
            match.groupValues[1]
        }
    }

    private fun extractImgSrc(imgTag: String): String {
        imgSrcQuotedPattern.find(imgTag)?.let { return it.groupValues[2].trim() }
        imgSrcUnquotedPattern.find(imgTag)?.let { return it.groupValues[1].trim() }
        return ""
    }

    private fun extractFileName(rawSrc: String): String {
        val trimmed = rawSrc.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("data:", ignoreCase = true)) return "embedded image"
        val withoutQuery = trimmed.substringBefore('#').substringBefore('?')
        val decoded = runCatching {
            URLDecoder.decode(withoutQuery, "UTF-8")
        }.getOrDefault(withoutQuery)
        val normalized = decoded.replace('\\', '/')
        return normalized.substringAfterLast('/').trim()
    }
}
