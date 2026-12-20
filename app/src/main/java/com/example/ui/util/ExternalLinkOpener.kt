package com.example.ui.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import java.util.Locale

object ExternalLinkOpener {

    const val EXTRA_IN_APP_BROWSER_URL = "com.example.IN_APP_BROWSER_URL"

    private var inAppNavigator: ((String) -> Unit)? = null

    fun setNavigator(navigator: ((String) -> Unit)?) {
        inAppNavigator = navigator
    }

    fun normalizeUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("mailto:", ignoreCase = true) ||
            trimmed.startsWith("tel:", ignoreCase = true)
        ) {
            trimmed
        } else if (trimmed.contains("://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun open(
        context: Context,
        rawUrl: String,
        launchCustomTab: (Context, Uri) -> Unit = ::defaultLaunchInAppBrowser,
        launchBrowserFallback: ((Context, Uri) -> Unit)? = null
    ): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            Toast.makeText(context, "Enter a valid link first.", Toast.LENGTH_SHORT).show()
            return false
        }

        val parsed = Uri.parse(trimmed)
        val scheme = parsed.scheme?.lowercase(Locale.US)
        if (scheme == "mailto") {
            return try {
                val intent = Intent(Intent.ACTION_SENDTO, parsed).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                Toast.makeText(context, "No app available to handle email.", Toast.LENGTH_SHORT).show()
                false
            }
        }
        if (scheme == "tel") {
            return try {
                val intent = Intent(Intent.ACTION_DIAL, parsed).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                Toast.makeText(context, "No app available to make phone call.", Toast.LENGTH_SHORT).show()
                false
            }
        }
        if (scheme != null && scheme != "http" && scheme != "https") {
            Toast.makeText(context, "This link type can't open in the app.", Toast.LENGTH_SHORT).show()
            return false
        }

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
            if (launchBrowserFallback != null) {
                try {
                    launchBrowserFallback(context, uri)
                    true
                } catch (_: Exception) {
                    Toast.makeText(context, "Unable to open link in app.", Toast.LENGTH_SHORT).show()
                    false
                }
            } else {
                Toast.makeText(context, "Unable to open link in app.", Toast.LENGTH_SHORT).show()
                false
            }
        }
    }

    internal fun buildCustomTabsIntent(): CustomTabsIntent {
        return CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
    }

    fun openInCustomTab(context: Context, uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "http" && scheme != "https") return false
        val customTabPackage = androidx.browser.customtabs.CustomTabsClient.getPackageName(
            context,
            listOf("com.android.chrome")
        ) ?: androidx.browser.customtabs.CustomTabsClient.getPackageName(context, null)

        if (customTabPackage == null) {
            Toast.makeText(context, "Install Chrome to sign in to this page.", Toast.LENGTH_LONG).show()
            return false
        }

        return try {
            val customTabsIntent = buildCustomTabsIntent().apply {
                intent.setPackage(customTabPackage)
                if (context !is Activity) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            customTabsIntent.launchUrl(context, uri)
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Install Chrome to sign in to this page.", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun defaultLaunchInAppBrowser(context: Context, uri: Uri) {
        val navigator = inAppNavigator
        if (navigator != null) {
            navigator(uri.toString())
        } else {
            val intent = Intent(context, com.example.MainActivity::class.java).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                putExtra(EXTRA_IN_APP_BROWSER_URL, uri.toString())
            }
            context.startActivity(intent)
        }
    }
}

