package com.example.ui.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent

object ExternalLinkOpener {
    fun normalizeUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun open(
        context: Context,
        rawUrl: String,
        launchCustomTab: (Context, Uri) -> Unit = ::defaultLaunchCustomTab,
        launchBrowserFallback: (Context, Uri) -> Unit = ::defaultLaunchBrowserFallback
    ): Boolean {
        val normalized = normalizeUrl(rawUrl)
        if (normalized == null) {
            Toast.makeText(context, "Enter a valid link first.", Toast.LENGTH_SHORT).show()
            return false
        }
        val uri = Uri.parse(normalized)
        return try {
            launchCustomTab(context, uri)
            true
        } catch (_: Exception) {
            try {
                launchBrowserFallback(context, uri)
                true
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "Unable to open link in browser.", Toast.LENGTH_SHORT).show()
                false
            } catch (_: Exception) {
                Toast.makeText(context, "Unable to open link in browser.", Toast.LENGTH_SHORT).show()
                false
            }
        }
    }

    internal fun buildCustomTabsIntent(): CustomTabsIntent {
        return CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
    }

    private fun defaultLaunchCustomTab(context: Context, uri: Uri) {
        val customTabsIntent = buildCustomTabsIntent()
        if (context !is Activity) {
            customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        customTabsIntent.launchUrl(context, uri)
    }

    private fun defaultLaunchBrowserFallback(context: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
    }
}
