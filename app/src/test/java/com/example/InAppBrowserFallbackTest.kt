package com.example

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.RemoveImportedKnowledgeDialogState
import com.example.data.local.StudyPreferencesStore
import com.example.data.model.SearchIndexRebuildState
import com.example.ui.CloudSyncState
import com.example.ui.MedMasteryViewModel
import com.example.ui.screens.DESKTOP_USER_AGENT
import com.example.ui.screens.InAppBrowserFallbackController
import com.example.ui.screens.InAppBrowserScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.isCancelledLoadError
import com.example.ui.screens.launchDefaultBrowserFallback
import com.example.ui.screens.resolveAcceptedMimeTypes
import com.example.ui.screens.shouldShowGoogleSignInBanner
import com.example.ui.theme.MedMasteryTheme
import com.example.ui.util.ExternalLinkOpener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InAppBrowserFallbackTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `preference defaults to true in StudyPreferencesStore and persists changes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(StudyPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        assertEquals("med_mastery_study_features", StudyPreferencesStore.PREFS_NAME)
        assertEquals("open_in_browser_on_failure", StudyPreferencesStore.KEY_OPEN_IN_BROWSER_ON_FAILURE)

        val store = StudyPreferencesStore(context)
        assertTrue(store.openInBrowserOnFailure.value)

        store.setOpenInBrowserOnFailure(false)
        assertFalse(store.openInBrowserOnFailure.value)
        assertFalse(prefs.getBoolean(StudyPreferencesStore.KEY_OPEN_IN_BROWSER_ON_FAILURE, true))

        val reloaded = StudyPreferencesStore(context)
        assertFalse(reloaded.openInBrowserOnFailure.value)

        reloaded.setOpenInBrowserOnFailure(true)
        assertTrue(StudyPreferencesStore(context).openInBrowserOnFailure.value)
    }

    @Test
    fun `settings screen shows Links section and toggles open in browser preference`() {
        var latestToggle: Boolean? = null

        composeRule.setContent {
            MedMasteryTheme {
                var enabled by remember { mutableStateOf(true) }
                SettingsScreen(
                    userDisplayName = "Resident",
                    userEmail = "resident@example.com",
                    cloudSyncState = CloudSyncState.Guest,
                    onSignIn = {},
                    onSignOut = {},
                    vignetteCount = 10,
                    notebookNoteCount = 5,
                    ankiCardCount = 20,
                    libraryDocumentCount = 2,
                    importedNotesCount = 0,
                    importedCardsCount = 0,
                    deleteImportedState = RemoveImportedKnowledgeDialogState.Closed,
                    lastImportedRemoval = null,
                    onOpenDeleteImportedItems = {},
                    onConfirmDeleteImportedItems = {},
                    onDismissDeleteImportedItems = {},
                    searchIndexRebuildState = SearchIndexRebuildState.Idle,
                    onRebuildSearchIndex = {},
                    openInBrowserOnFailure = enabled,
                    onToggleOpenInBrowserOnFailure = { next ->
                        enabled = next
                        latestToggle = next
                    },
                    isDebugBuild = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_section_links"))
        composeRule.onNodeWithTag("settings_section_links").assertIsDisplayed()
        composeRule.onNodeWithText("Links").assertIsDisplayed()
        composeRule.onNodeWithText("Open in browser if the app can't load a page").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_open_in_browser_on_failure_switch")
            .assertIsOn()
            .performClick()

        composeRule.waitForIdle()
        assertEquals(false, latestToggle)
        composeRule.onNodeWithTag("settings_open_in_browser_on_failure_switch").assertIsOff()
    }

    @Test
    fun `main-page load error with preference on fires fallback once`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        val launchedUris = mutableListOf<Uri>()
        var toastCount = 0
        val controller = InAppBrowserFallbackController(
            openInBrowserOnFailureProvider = { true },
            launchBrowser = { uri ->
                launchedUris.add(uri)
                launchDefaultBrowserFallback(context, uri)
            },
            onShowOpenedToast = {
                toastCount++
            },
            onShowInAppError = {}
        )

        val didHandle = controller.onReceivedError(
            isForMainFrame = true,
            errorCode = WebViewClient.ERROR_HOST_LOOKUP,
            description = "net::ERR_NAME_NOT_RESOLVED",
            failingUrl = "https://example.com/article"
        )

        assertTrue(didHandle)
        assertEquals(listOf(Uri.parse("https://example.com/article")), launchedUris)
        assertEquals(1, toastCount)

        val startedIntent = appShadow.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, startedIntent?.action)
        assertEquals(Uri.parse("https://example.com/article"), startedIntent?.data)
        assertNull(startedIntent?.`package`)

        // A second error in the same navigation must not fire again
        val secondHandle = controller.onReceivedHttpError(
            isForMainFrame = true,
            statusCode = 403,
            failingUrl = "https://example.com/article"
        )
        assertFalse(secondHandle)
        assertEquals(1, launchedUris.size)
        assertEquals(1, toastCount)
        assertNull(appShadow.nextStartedActivity)
    }

    @Test
    fun `launchDefaultBrowserFallback shows toast when no browser is available`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ShadowToast.reset()
        val throwingContext = object : android.content.ContextWrapper(context) {
            override fun startActivity(intent: Intent?) {
                throw android.content.ActivityNotFoundException("No browser")
            }
        }

        val launched = launchDefaultBrowserFallback(
            context = throwingContext,
            uri = Uri.parse("https://example.com/test")
        )
        assertFalse(launched)
        assertEquals("No browser found on this device.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `https link to non-Google host opens InAppBrowserScreen not Custom Tab or default browser`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()

        val openedUrls = mutableListOf<String>()
        ExternalLinkOpener.setNavigator { url -> openedUrls.add(url) }
        try {
            val handled = ExternalLinkOpener.open(context, "https://www.who.int/publications")
            assertTrue(handled)
            assertEquals(listOf("https://www.who.int/publications"), openedUrls)
            assertNull(appShadow.nextStartedActivity)

            val claudeHandled = ExternalLinkOpener.open(context, "https://claude.ai/login")
            assertTrue(claudeHandled)
            assertEquals(
                listOf("https://www.who.int/publications", "https://claude.ai/login"),
                openedUrls
            )
            assertNull(appShadow.nextStartedActivity)
        } finally {
            ExternalLinkOpener.setNavigator(null)
        }
    }

    @Test
    fun `error page with preference off shows Retry and Open in browser buttons and launches nothing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        val fallbackCalls = mutableListOf<Uri>()

        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://example.com/broken",
                    onClose = {},
                    openInBrowserOnFailure = false,
                    onLaunchBrowserFallback = { _, uri ->
                        fallbackCalls.add(uri)
                        true
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val webView = findWebView(composeRule.activity.window.decorView)!!
        val client = webView.webViewClient

        composeRule.runOnUiThread {
            @Suppress("DEPRECATION")
            client.onReceivedError(
                webView,
                WebViewClient.ERROR_CONNECT,
                "net::ERR_CONNECTION_REFUSED",
                "https://example.com/broken"
            )
        }
        composeRule.waitForIdle()

        assertTrue(fallbackCalls.isEmpty())
        assertNull(appShadow.nextStartedActivity)
        composeRule.onNodeWithTag("in_app_browser_load_error_banner").assertIsDisplayed()
        composeRule.onNodeWithText("This page didn't load in the app.").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_retry_button").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_open_in_browser_button").assertIsDisplayed()
        composeRule.onNodeWithText("Open in browser").assertIsDisplayed()

        // Tapping Open in browser launches the fallback
        composeRule.onNodeWithTag("in_app_browser_open_in_browser_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(Uri.parse("https://example.com/broken")), fallbackCalls)
        assertEquals(
            "Opened in your browser because the app couldn't load this page.",
            ShadowToast.getTextOfLatestToast()
        )

        // Tapping Retry clears the error banner without launching another browser intent
        composeRule.onNodeWithTag("in_app_browser_retry_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("in_app_browser_load_error_banner").assertDoesNotExist()
        assertEquals(1, fallbackCalls.size)
    }

    @Test
    fun `main-page error in InAppBrowserScreen with preference on opens default browser once with toast`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        val fallbackCalls = mutableListOf<Uri>()

        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://example.com/protected",
                    onClose = {},
                    openInBrowserOnFailure = true,
                    onLaunchBrowserFallback = { ctx, uri ->
                        fallbackCalls.add(uri)
                        launchDefaultBrowserFallback(ctx, uri)
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val webView = findWebView(composeRule.activity.window.decorView)!!
        val client = webView.webViewClient

        composeRule.runOnUiThread {
            client.onReceivedHttpError(
                webView,
                fakeRequest("https://example.com/protected", isForMainFrame = true),
                WebResourceResponse("text/html", "utf-8", 403, "Forbidden", emptyMap(), null)
            )
            // Follow-up error in same navigation should not reopen browser
            @Suppress("DEPRECATION")
            client.onReceivedError(
                webView,
                WebViewClient.ERROR_TIMEOUT,
                "net::ERR_TIMED_OUT",
                "https://example.com/protected"
            )
        }
        composeRule.waitForIdle()

        assertEquals(1, fallbackCalls.size)
        val launched = appShadow.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, launched?.action)
        assertEquals(Uri.parse("https://example.com/protected"), launched?.data)
        assertNull(launched?.`package`)
        assertNull(appShadow.nextStartedActivity)
        assertEquals(
            "Opened in your browser because the app couldn't load this page.",
            ShadowToast.getTextOfLatestToast()
        )
    }

    @Test
    fun `http and https stay in WebView via shouldOverrideUrlLoading and non-errors never fire fallback`() {
        var launchCount = 0
        var errorBannerShown = false
        val controller = InAppBrowserFallbackController(
            openInBrowserOnFailureProvider = { true },
            launchBrowser = {
                launchCount++
                true
            },
            onShowOpenedToast = {},
            onShowInAppError = { url -> if (url != null) errorBannerShown = true }
        )

        // Non-401/403 HTTP statuses
        assertFalse(controller.onReceivedHttpError(true, 404, "https://example.com/missing"))
        assertFalse(controller.onReceivedHttpError(true, 500, "https://example.com/server"))
        // Subframe errors
        assertFalse(
            controller.onReceivedError(
                isForMainFrame = false,
                errorCode = WebViewClient.ERROR_CONNECT,
                description = "net::ERR_CONNECTION_REFUSED",
                failingUrl = "https://ads.example.com/frame"
            )
        )
        assertFalse(controller.onReceivedHttpError(false, 403, "https://ads.example.com/frame"))
        // Cancelled loads
        assertTrue(isCancelledLoadError(WebViewClient.ERROR_UNKNOWN, "net::ERR_ABORTED"))
        assertFalse(
            controller.onReceivedError(
                isForMainFrame = true,
                errorCode = WebViewClient.ERROR_UNKNOWN,
                description = "net::ERR_ABORTED",
                failingUrl = "https://example.com/cancelled"
            )
        )
        // Downloads
        controller.markDownloadUrl("https://example.com/file.pdf")
        assertFalse(
            controller.onReceivedError(
                isForMainFrame = true,
                errorCode = WebViewClient.ERROR_FAILED_SSL_HANDSHAKE,
                description = "net::ERR_ABORTED",
                failingUrl = "https://example.com/file.pdf"
            )
        )
        assertFalse(controller.onReceivedHttpError(true, 403, "https://example.com/deck.apkg?dl=1"))
        assertFalse(controller.onReceivedHttpError(true, 403, "https://example.com/archive.zip"))
        // Unsupported scheme
        assertFalse(
            controller.onReceivedError(
                isForMainFrame = true,
                errorCode = WebViewClient.ERROR_UNSUPPORTED_SCHEME,
                description = "net::ERR_UNKNOWN_URL_SCHEME",
                failingUrl = "customapp://open"
            )
        )

        assertEquals(0, launchCount)
        assertFalse(errorBannerShown)

        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://www.who.int",
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()
        val webView = findWebView(composeRule.activity.window.decorView)!!
        var overrideHttp = true
        var overrideHttps = true
        composeRule.runOnUiThread {
            overrideHttp = webView.webViewClient.shouldOverrideUrlLoading(
                webView,
                fakeRequest("http://example.com/page", isForMainFrame = true)
            )
            overrideHttps = webView.webViewClient.shouldOverrideUrlLoading(
                webView,
                fakeRequest("https://claude.ai/login", isForMainFrame = true)
            )
        }
        assertFalse(overrideHttp)
        assertFalse(overrideHttps)
    }

    @Test
    fun `sign-in block on other hosts or claude ai login or error page fires nothing and never shows banner`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        assertFalse(
            shouldShowGoogleSignInBanner(
                url = "https://claude.ai/login",
                pageText = "Sign in to Claude",
                isErrorPage = false
            )
        )
        assertFalse(
            shouldShowGoogleSignInBanner(
                url = "https://claude.ai/login",
                pageText = "Couldn't sign you in disallowed",
                isErrorPage = false
            )
        )
        assertFalse(
            shouldShowGoogleSignInBanner(
                url = "https://accounts.google.com/v3/signin",
                pageText = "Couldn't sign you in disallowed",
                isErrorPage = true
            )
        )
        assertFalse(
            shouldShowGoogleSignInBanner(
                url = "https://example.com/login",
                pageText = "Couldn't sign you in disallowed",
                isErrorPage = false
            )
        )
        assertFalse(
            shouldShowGoogleSignInBanner(
                url = "https://sub.accounts.google.com/signin",
                pageText = "Couldn't sign you in",
                isErrorPage = false
            )
        )

        var fallbackLaunchCount = 0
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://claude.ai/login",
                    onClose = {},
                    openInBrowserOnFailure = false,
                    onLaunchBrowserFallback = { _, _ ->
                        fallbackLaunchCount++
                        true
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val webView = findWebView(composeRule.activity.window.decorView)!!
        composeRule.runOnUiThread {
            shadowOf(webView).webChromeClient?.onReceivedTitle(webView, "Couldn't sign you in disallowed")
            webView.webViewClient.onPageFinished(webView, "https://claude.ai/login")
        }
        composeRule.waitForIdle()
        assertEquals(0, fallbackLaunchCount)
        assertNull(appShadow.nextStartedActivity)
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertDoesNotExist()

        // Block text on any other non-Google host fires nothing and shows no banner
        composeRule.runOnUiThread {
            webView.webViewClient.shouldOverrideUrlLoading(
                webView,
                fakeRequest("https://example.org/auth", isForMainFrame = true)
            )
            webView.webViewClient.onPageStarted(webView, "https://example.org/auth", null)
            shadowOf(webView).webChromeClient?.onReceivedTitle(webView, "Couldn't sign you in")
            webView.webViewClient.onPageFinished(webView, "https://example.org/auth")
        }
        composeRule.waitForIdle()
        assertEquals(0, fallbackLaunchCount)
        assertNull(appShadow.nextStartedActivity)
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertDoesNotExist()

        // Even after navigating to accounts.google.com, an error page must never fire sign-in auto-open or show the sign-in banner
        composeRule.runOnUiThread {
            webView.webViewClient.shouldOverrideUrlLoading(
                webView,
                fakeRequest("https://accounts.google.com/v3/signin", isForMainFrame = true)
            )
            webView.webViewClient.onPageStarted(webView, "https://accounts.google.com/v3/signin", null)
            webView.webViewClient.onReceivedHttpError(
                webView,
                fakeRequest("https://accounts.google.com/v3/signin", isForMainFrame = true),
                WebResourceResponse("text/html", "utf-8", 403, "Forbidden", emptyMap(), null)
            )
            shadowOf(webView).webChromeClient?.onReceivedTitle(webView, "Error 403: disallowed_useragent")
            webView.webViewClient.onPageFinished(webView, "https://accounts.google.com/v3/signin")
        }
        composeRule.waitForIdle()
        assertEquals(0, fallbackLaunchCount)
        assertNull(appShadow.nextStartedActivity)
        composeRule.onNodeWithTag("in_app_browser_load_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertDoesNotExist()
    }

    @Test
    fun `google sign-in block on accounts google com auto-opens default browser once with toast`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        val launchedUris = mutableListOf<Uri>()
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://accounts.google.com/signin",
                    onClose = {},
                    openInBrowserOnFailure = false,
                    onLaunchBrowserFallback = { ctx, uri ->
                        launchedUris.add(uri)
                        launchDefaultBrowserFallback(ctx, uri)
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val webView = findWebView(composeRule.activity.window.decorView)!!

        // Normal accounts.google.com page without block text -> fires nothing and shows no banner
        composeRule.runOnUiThread {
            shadowOf(webView).webChromeClient?.onReceivedTitle(webView, "Sign in - Google Accounts")
            webView.webViewClient.onPageFinished(webView, "https://accounts.google.com/signin")
        }
        composeRule.waitForIdle()
        assertTrue(launchedUris.isEmpty())
        assertNull(appShadow.nextStartedActivity)
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertDoesNotExist()

        // Sign-in block detected after page finishes loading -> opens default browser once, no package set, no Custom Tab
        composeRule.runOnUiThread {
            shadowOf(webView).webChromeClient?.onReceivedTitle(webView, "Couldn’t sign you in")
            webView.webViewClient.onPageFinished(webView, "https://accounts.google.com/signin")
            // Calling onPageFinished again in the same navigation must NOT fire the intent twice
            webView.webViewClient.onPageFinished(webView, "https://accounts.google.com/signin")
        }
        composeRule.waitForIdle()

        assertEquals(listOf(Uri.parse("https://accounts.google.com/signin")), launchedUris)
        val launched = appShadow.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, launched?.action)
        assertEquals(Uri.parse("https://accounts.google.com/signin"), launched?.data)
        assertNull(launched?.`package`)
        assertFalse(launched?.hasExtra(CustomTabsIntent.EXTRA_SESSION) == true)
        assertNull(appShadow.nextStartedActivity)
        assertEquals("Opened sign-in in your browser.", ShadowToast.getTextOfLatestToast())
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertDoesNotExist()
    }

    @Test
    fun `google sign-in block shows no-browser banner only when no browser can handle intent and button retries ACTION_VIEW`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        var browserAvailable = false
        val throwingContext = object : android.content.ContextWrapper(context) {
            override fun startActivity(intent: Intent?) {
                throw android.content.ActivityNotFoundException("No browser")
            }
        }

        val launchedUris = mutableListOf<Uri>()
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://accounts.google.com/o/oauth2/auth",
                    onClose = {},
                    openInBrowserOnFailure = true,
                    onLaunchBrowserFallback = { ctx, uri ->
                        launchedUris.add(uri)
                        if (browserAvailable) {
                            launchDefaultBrowserFallback(ctx, uri)
                        } else {
                            launchDefaultBrowserFallback(throwingContext, uri)
                        }
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val webView = findWebView(composeRule.activity.window.decorView)!!

        composeRule.runOnUiThread {
            shadowOf(webView).webChromeClient?.onReceivedTitle(webView, "Error 403: disallowed_useragent")
            webView.webViewClient.onPageFinished(webView, "https://accounts.google.com/o/oauth2/auth")
            // Second onPageFinished in same navigation does not re-trigger
            webView.webViewClient.onPageFinished(webView, "https://accounts.google.com/o/oauth2/auth")
        }
        composeRule.waitForIdle()

        assertEquals(1, launchedUris.size)
        assertNull(appShadow.nextStartedActivity)
        assertEquals("No browser found on this device.", ShadowToast.getTextOfLatestToast())
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertIsDisplayed()
        composeRule.onNodeWithText("No browser found on this device.").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_signin_open_in_browser_button").assertIsDisplayed()

        // Button runs the same Intent(ACTION_VIEW, uri) with no package set
        browserAvailable = true
        ShadowToast.reset()
        composeRule.onNodeWithTag("in_app_browser_signin_open_in_browser_button").performClick()
        composeRule.waitForIdle()

        assertEquals(2, launchedUris.size)
        val launched = appShadow.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, launched?.action)
        assertEquals(Uri.parse("https://accounts.google.com/o/oauth2/auth"), launched?.data)
        assertNull(launched?.`package`)
        assertFalse(launched?.hasExtra(CustomTabsIntent.EXTRA_SESSION) == true)
        assertNull(appShadow.nextStartedActivity)
        assertEquals("Opened sign-in in your browser.", ShadowToast.getTextOfLatestToast())
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertDoesNotExist()
    }

    @Test
    fun `normal https link in InAppBrowserScreen does not fire any intent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        var fallbackCalls = 0
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://www.who.int/publications",
                    onClose = {},
                    openInBrowserOnFailure = true,
                    onLaunchBrowserFallback = { _, _ ->
                        fallbackCalls++
                        true
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val webView = findWebView(composeRule.activity.window.decorView)!!
        composeRule.runOnUiThread {
            val overridden = webView.webViewClient.shouldOverrideUrlLoading(
                webView,
                fakeRequest("https://www.who.int/publications/guidelines", isForMainFrame = true)
            )
            assertFalse(overridden)
            webView.webViewClient.onPageStarted(webView, "https://www.who.int/publications/guidelines", null)
            shadowOf(webView).webChromeClient?.onReceivedTitle(webView, "WHO Guidelines")
            webView.webViewClient.onPageFinished(webView, "https://www.who.int/publications/guidelines")
        }
        composeRule.waitForIdle()

        assertEquals(0, fallbackCalls)
        assertNull(appShadow.nextStartedActivity)
        composeRule.onNodeWithTag("in_app_browser_signin_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("in_app_browser_load_error_banner").assertDoesNotExist()
    }

    @Test
    fun `openInAppBrowser sets overlay without navigating and onClose clears it`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefsStore = StudyPreferencesStore(context)
        val viewModel = MedMasteryViewModel(
            repository = MedRepository(db, context),
            studyPrefsStore = prefsStore,
            appContext = context,
            firestoreRepository = null,
            currentUserId = null,
            currentUserDisplayName = "Guest",
            currentUserEmail = "",
            autoResumeIncompleteImportOnLaunch = false
        )
        val viewModelStore = ViewModelStore()
        viewModelStore.put("test_vm", viewModel)

        val visitedRoutes = mutableListOf<String?>()
        var capturedNavController: NavHostController? = null

        try {
            composeRule.setContent {
                MedMasteryTheme {
                    val navController = rememberNavController()
                    capturedNavController = navController
                    androidx.compose.runtime.DisposableEffect(navController) {
                        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
                            visitedRoutes.add(destination.route)
                        }
                        navController.addOnDestinationChangedListener(listener)
                        onDispose {
                            navController.removeOnDestinationChangedListener(listener)
                        }
                    }
                    MedMasteryAppShell(
                        viewModel = viewModel,
                        displayName = "Guest",
                        email = "",
                        onSignIn = {},
                        onSignOut = {},
                        navController = navController
                    )
                }
            }

            composeRule.waitForIdle()

            val nav = capturedNavController!!
            // No inAppBrowser route exists in the NavGraph
            assertNull(nav.graph.findNode("inAppBrowser/{url}"))
            assertNull(nav.graph.findNode("inAppBrowser?url={url}"))
            assertEquals(AppDestination.Command.route, nav.currentDestination?.route)
            val initialDestinationsCount = visitedRoutes.size

            // Top bar and bottom bar are displayed on phone width; browser is closed
            composeRule.onNodeWithTag("top_utility_bar").assertIsDisplayed()
            composeRule.onNodeWithTag("phone_bottom_bar").assertIsDisplayed()
            composeRule.onNodeWithTag("in_app_browser_screen").assertDoesNotExist()

            // Trigger openInAppBrowser via ExternalLinkOpener (simulating a link tap)
            composeRule.runOnUiThread {
                ExternalLinkOpener.open(context, "https://www.who.int/publications")
            }
            composeRule.waitForIdle()

            // Browser overlay is shown and navigation did NOT move away from Command
            composeRule.onNodeWithTag("in_app_browser_screen").assertIsDisplayed()
            composeRule.onNodeWithTag("in_app_browser_title").assertIsDisplayed()
            assertEquals(AppDestination.Command.route, nav.currentDestination?.route)
            assertEquals(initialDestinationsCount, visitedRoutes.size)
            assertFalse(visitedRoutes.any { it?.startsWith("inAppBrowser") == true })

            // Top bar and bottom bar remain attached to Scaffold (not toggled by browser state)
            assertEquals(1, composeRule.onAllNodesWithTag("top_utility_bar").fetchSemanticsNodes().size)
            assertEquals(1, composeRule.onAllNodesWithTag("phone_bottom_bar").fetchSemanticsNodes().size)

            // Closing clears inAppBrowserUrl and dismisses overlay without any navigation
            composeRule.onNodeWithTag("in_app_browser_close").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("in_app_browser_screen").assertDoesNotExist()
            composeRule.onNodeWithTag("top_utility_bar").assertIsDisplayed()
            composeRule.onNodeWithTag("phone_bottom_bar").assertIsDisplayed()
            assertEquals(AppDestination.Command.route, nav.currentDestination?.route)
            assertEquals(initialDestinationsCount, visitedRoutes.size)
        } finally {
            ExternalLinkOpener.setNavigator(null)
            viewModelStore.clear()
            db.close()
        }
    }

    @Test
    fun `topBar bottomBar rail conditions and url decoding do not depend on browser route`() {
        assertTrue(shouldShowPhoneTopBar(useRail = false))
        assertFalse(shouldShowPhoneTopBar(useRail = true))

        assertTrue(shouldShowPhoneBottomBar(useRail = false, imeVisible = false))
        assertFalse(shouldShowPhoneBottomBar(useRail = false, imeVisible = true))
        assertFalse(shouldShowPhoneBottomBar(useRail = true, imeVisible = false))

        assertFalse(shouldShowNavigationRail(useRail = false))
        assertTrue(shouldShowNavigationRail(useRail = true))

        assertEquals(
            "https://www.who.int/publications",
            decodeInAppBrowserUrl("https://www.who.int/publications")
        )
        assertEquals(
            "https://accounts.google.com/o/oauth2/auth?redirect_uri=https%3A%2F%2Fexample.com",
            decodeInAppBrowserUrl("https://accounts.google.com/o/oauth2/auth?redirect_uri=https%3A%2F%2Fexample.com")
        )
        assertEquals(
            "https://www.who.int/publications",
            decodeInAppBrowserUrl(Uri.encode("https://www.who.int/publications"))
        )
    }

    @Test
    fun `popup opens child WebView layer with matching settings and onCloseWindow removes it`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        var fallbackCalls = 0
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://claude.ai/login",
                    onClose = {},
                    openInBrowserOnFailure = true,
                    onLaunchBrowserFallback = { _, _ ->
                        fallbackCalls++
                        true
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val mainWebView = findWebView(composeRule.activity.window.decorView)!!
        assertTrue(mainWebView.settings.supportMultipleWindows())
        assertTrue(mainWebView.settings.javaScriptCanOpenWindowsAutomatically)

        val mainChromeClient = shadowOf(mainWebView).webChromeClient!!
        val transport = mainWebView.WebViewTransport()
        var messageSent = false
        val handler = Handler(Looper.getMainLooper()) {
            messageSent = true
            true
        }
        val resultMsg = Message.obtain(handler, 0, transport)
        var created = false
        composeRule.runOnUiThread {
            created = mainChromeClient.onCreateWindow(mainWebView, true, true, resultMsg)
        }
        composeRule.waitForIdle()

        assertTrue(created)
        assertTrue(messageSent)
        val popupWebView = transport.webView!!
        assertTrue(popupWebView !== mainWebView)
        assertTrue(popupWebView.settings.javaScriptEnabled)
        assertTrue(popupWebView.settings.domStorageEnabled)
        assertTrue(popupWebView.settings.supportMultipleWindows())
        assertTrue(popupWebView.settings.javaScriptCanOpenWindowsAutomatically)
        assertFalse(popupWebView.settings.allowFileAccess)
        assertFalse(popupWebView.settings.allowContentAccess)
        composeRule.onNodeWithTag("in_app_browser_popup_layer").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_popup_webview").assertIsDisplayed()

        // Closing via onCloseWindow removes the child layer
        composeRule.runOnUiThread {
            shadowOf(popupWebView).webChromeClient?.onCloseWindow(popupWebView)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_popup_layer").assertDoesNotExist()
        composeRule.onNodeWithTag("in_app_browser_popup_webview").assertDoesNotExist()
        assertEquals(0, fallbackCalls)
        assertNull(appShadow.nextStartedActivity)
    }

    @Test
    fun `popup allows only http and https and never launches external app or default browser`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as Application)
        appShadow.clearNextStartedActivities()
        ShadowToast.reset()

        var fallbackCalls = 0
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://claude.ai/login",
                    onClose = {},
                    openInBrowserOnFailure = true,
                    onLaunchBrowserFallback = { _, _ ->
                        fallbackCalls++
                        true
                    }
                )
            }
        }

        composeRule.waitForIdle()
        val mainWebView = findWebView(composeRule.activity.window.decorView)!!
        val transport = mainWebView.WebViewTransport()
        val handler = Handler(Looper.getMainLooper()) { true }
        val resultMsg = Message.obtain(handler, 0, transport)

        composeRule.runOnUiThread {
            shadowOf(mainWebView).webChromeClient!!.onCreateWindow(mainWebView, true, true, resultMsg)
        }
        composeRule.waitForIdle()

        val popupWebView = transport.webView!!
        val popupClient = popupWebView.webViewClient
        var overrideHttp = true
        var overrideHttps = true
        var overrideMailto = false
        var overrideTel = false
        var overrideCustom = false

        composeRule.runOnUiThread {
            overrideHttp = popupClient.shouldOverrideUrlLoading(
                popupWebView,
                fakeRequest("http://example.com/auth", isForMainFrame = true)
            )
            overrideHttps = popupClient.shouldOverrideUrlLoading(
                popupWebView,
                fakeRequest("https://accounts.google.com/o/oauth2/auth", isForMainFrame = true)
            )
            overrideMailto = popupClient.shouldOverrideUrlLoading(
                popupWebView,
                fakeRequest("mailto:help@example.com", isForMainFrame = true)
            )
            overrideTel = popupClient.shouldOverrideUrlLoading(
                popupWebView,
                fakeRequest("tel:123456", isForMainFrame = true)
            )
            overrideCustom = popupClient.shouldOverrideUrlLoading(
                popupWebView,
                fakeRequest("customapp://callback", isForMainFrame = true)
            )

            // Even errors and Google sign-in block text in a popup must never open the default browser
            popupClient.onReceivedHttpError(
                popupWebView,
                fakeRequest("https://example.com/auth", isForMainFrame = true),
                WebResourceResponse("text/html", "utf-8", 403, "Forbidden", emptyMap(), null)
            )
            @Suppress("DEPRECATION")
            popupClient.onReceivedError(
                popupWebView,
                WebViewClient.ERROR_CONNECT,
                "net::ERR_CONNECTION_REFUSED",
                "https://example.com/auth"
            )
            shadowOf(popupWebView).webChromeClient?.onReceivedTitle(popupWebView, "Couldn't sign you in")
            popupClient.onPageFinished(popupWebView, "https://accounts.google.com/signin")
        }
        composeRule.waitForIdle()

        assertFalse(overrideHttp)
        assertFalse(overrideHttps)
        assertTrue(overrideMailto)
        assertTrue(overrideTel)
        assertTrue(overrideCustom)
        assertEquals("This link type can't open in the app.", ShadowToast.getTextOfLatestToast())
        assertEquals(0, fallbackCalls)
        assertNull(appShadow.nextStartedActivity)
    }

    @Test
    fun `two links create two tabs and switching preserves each tab WebView and history`() {
        var currentUrl by mutableStateOf("https://example.com/first")

        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = currentUrl,
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()

        val initialWebViews = findAllWebViews(composeRule.activity.window.decorView)
        assertEquals(1, initialWebViews.size)
        val firstWebView = initialWebViews[0]
        assertEquals(View.VISIBLE, firstWebView.visibility)
        assertEquals("https://example.com/first", shadowOf(firstWebView).lastLoadedUrl)

        // Simulate navigation history inside tab 1
        composeRule.runOnUiThread {
            shadowOf(firstWebView).pushEntryToHistory("https://example.com/first")
            shadowOf(firstWebView).pushEntryToHistory("https://example.com/first-detail")
            shadowOf(firstWebView).webChromeClient?.onReceivedTitle(firstWebView, "First Page")
            firstWebView.webViewClient.onPageFinished(firstWebView, "https://example.com/first-detail")
        }
        composeRule.waitForIdle()

        // Second link opens a second tab
        composeRule.runOnUiThread {
            currentUrl = "https://example.org/second"
        }
        composeRule.waitForIdle()

        val twoWebViews = findAllWebViews(composeRule.activity.window.decorView)
        assertEquals(2, twoWebViews.size)
        val secondWebView = twoWebViews.first { it !== firstWebView }
        assertEquals(View.GONE, firstWebView.visibility)
        assertEquals(View.VISIBLE, secondWebView.visibility)
        assertEquals("https://example.org/second", shadowOf(secondWebView).lastLoadedUrl)

        composeRule.runOnUiThread {
            shadowOf(secondWebView).pushEntryToHistory("https://example.org/second")
            shadowOf(secondWebView).pushEntryToHistory("https://example.org/second-detail")
            shadowOf(secondWebView).webChromeClient?.onReceivedTitle(secondWebView, "Second Page")
            secondWebView.webViewClient.onPageFinished(secondWebView, "https://example.org/second-detail")
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_tab_1").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_tab_2").assertIsDisplayed()

        // Switch back to tab 1 — both WebViews stay alive and keep their independent history
        composeRule.onNodeWithTag("in_app_browser_tab_1").performClick()
        composeRule.waitForIdle()

        assertEquals(View.VISIBLE, firstWebView.visibility)
        assertEquals(View.GONE, secondWebView.visibility)
        assertFalse(shadowOf(firstWebView).wasDestroyCalled())
        assertFalse(shadowOf(secondWebView).wasDestroyCalled())
        assertTrue(firstWebView.canGoBack())
        assertTrue(secondWebView.canGoBack())
        assertEquals("https://example.com/first-detail", firstWebView.url)
        assertEquals("https://example.org/second-detail", secondWebView.url)
    }

    @Test
    fun `fifth tab asks before closing least recently used tab and destroys evicted WebView`() {
        var currentUrl by mutableStateOf("https://example.com/1")

        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = currentUrl,
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()

        val wv1 = findAllWebViews(composeRule.activity.window.decorView).single()

        // Open tabs 2, 3, 4
        composeRule.runOnUiThread { currentUrl = "https://example.com/2" }
        composeRule.waitForIdle()
        val wv2 = findAllWebViews(composeRule.activity.window.decorView).first { it !== wv1 }

        composeRule.runOnUiThread { currentUrl = "https://example.com/3" }
        composeRule.waitForIdle()
        val wv3 = findAllWebViews(composeRule.activity.window.decorView).first { it !== wv1 && it !== wv2 }

        composeRule.runOnUiThread { currentUrl = "https://example.com/4" }
        composeRule.waitForIdle()
        val wv4 = findAllWebViews(composeRule.activity.window.decorView)
            .first { it !== wv1 && it !== wv2 && it !== wv3 }

        // Switch back to tab 1 so tab 2 becomes the least recently used tab
        composeRule.onNodeWithTag("in_app_browser_tab_1").performClick()
        composeRule.waitForIdle()

        // Opening a 5th tab asks before closing LRU tab 2
        composeRule.runOnUiThread { currentUrl = "https://example.com/5" }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_max_tabs_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_max_tabs_cancel").performClick()
        composeRule.waitForIdle()

        // Cancelling keeps all 4 tabs alive
        assertEquals(4, findAllWebViews(composeRule.activity.window.decorView).size)
        assertFalse(shadowOf(wv1).wasDestroyCalled())
        assertFalse(shadowOf(wv2).wasDestroyCalled())
        assertFalse(shadowOf(wv3).wasDestroyCalled())
        assertFalse(shadowOf(wv4).wasDestroyCalled())

        // Opening a 5th tab via "+" dialog and confirming closes LRU tab 2 and destroys its WebView
        composeRule.onNodeWithTag("in_app_browser_new_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("in_app_browser_new_tab_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_new_tab_url_input")
            .performTextInput("https://example.com/5")
        composeRule.onNodeWithTag("in_app_browser_new_tab_open_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_max_tabs_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_max_tabs_confirm").performClick()
        composeRule.waitForIdle()

        val remaining = findAllWebViews(composeRule.activity.window.decorView)
        assertEquals(4, remaining.size)
        assertTrue(shadowOf(wv2).wasDestroyCalled())
        assertFalse(shadowOf(wv1).wasDestroyCalled())
        assertFalse(shadowOf(wv3).wasDestroyCalled())
        assertFalse(shadowOf(wv4).wasDestroyCalled())
        assertTrue(remaining.none { it === wv2 })
        assertTrue(remaining.any { shadowOf(it).lastLoadedUrl == "https://example.com/5" })
    }

    @Test
    fun `closing last tab closes browser and leaves no WebView alive`() {
        var showBrowser by mutableStateOf(true)
        var closeCount = 0

        composeRule.setContent {
            MedMasteryTheme {
                if (showBrowser) {
                    InAppBrowserScreen(
                        initialUrl = "https://example.com/only",
                        onClose = {
                            closeCount++
                            showBrowser = false
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val wv = findAllWebViews(composeRule.activity.window.decorView).single()
        assertFalse(shadowOf(wv).wasDestroyCalled())

        composeRule.onNodeWithTag("in_app_browser_tab_close_1").performClick()
        composeRule.waitForIdle()

        assertEquals(1, closeCount)
        assertTrue(shadowOf(wv).wasDestroyCalled())
        assertEquals(0, findAllWebViews(composeRule.activity.window.decorView).size)
        composeRule.onNodeWithTag("in_app_browser_screen").assertDoesNotExist()
    }

    @Test
    fun `minimise keeps WebView and scroll position and restore shows same page without reload`() {
        var showBrowser by mutableStateOf(true)
        var closeCount = 0

        composeRule.setContent {
            MedMasteryTheme {
                if (showBrowser) {
                    InAppBrowserScreen(
                        initialUrl = "https://example.com/article",
                        onClose = {
                            closeCount++
                            showBrowser = false
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val wv = findAllWebViews(composeRule.activity.window.decorView).single()
        assertEquals("https://example.com/article", shadowOf(wv).lastLoadedUrl)
        val initialReloadCount = shadowOf(wv).reloadInvocations

        composeRule.runOnUiThread {
            shadowOf(wv).webChromeClient?.onReceivedTitle(wv, "Clinical Article")
            wv.webViewClient.onPageFinished(wv, "https://example.com/article")
            wv.scrollTo(0, 420)
        }
        composeRule.waitForIdle()
        assertEquals(420, wv.scrollY)

        // Minimise hides the browser into the bottom floating bar and keeps WebView alive
        composeRule.onNodeWithTag("in_app_browser_minimize").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_screen").assertIsNotDisplayed()
        composeRule.onNodeWithTag("in_app_browser_minimized_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("in_app_browser_minimized_title", useUnmergedTree = true)
            .assertTextEquals("Clinical Article")
        composeRule.onNodeWithTag("in_app_browser_restore").assertIsDisplayed()
        assertFalse(shadowOf(wv).wasDestroyCalled())
        assertEquals(View.GONE, wv.visibility)
        assertEquals(420, wv.scrollY)
        assertEquals(initialReloadCount, shadowOf(wv).reloadInvocations)

        // Tapping the floating bar restores the exact same WebView, scroll position, and page without reloading
        composeRule.onNodeWithTag("in_app_browser_minimized_bar").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_minimized_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("in_app_browser_screen").assertIsDisplayed()
        val restoredWv = findAllWebViews(composeRule.activity.window.decorView).single()
        assertTrue(restoredWv === wv)
        assertFalse(shadowOf(restoredWv).wasDestroyCalled())
        assertEquals(View.VISIBLE, restoredWv.visibility)
        assertEquals(420, restoredWv.scrollY)
        assertEquals(initialReloadCount, shadowOf(restoredWv).reloadInvocations)
        composeRule.onNodeWithTag("in_app_browser_title").assertTextEquals("Clinical Article")

        // Restore icon also restores cleanly after minimising again
        composeRule.onNodeWithTag("in_app_browser_minimize").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("in_app_browser_restore").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("in_app_browser_screen").assertIsDisplayed()
        assertEquals(420, wv.scrollY)
        assertEquals(initialReloadCount, shadowOf(wv).reloadInvocations)
        assertEquals(0, closeCount)
    }

    @Test
    fun `closing from minimised bar closes browser and destroys all open tabs`() {
        var currentUrl by mutableStateOf("https://example.com/tab1")
        var showBrowser by mutableStateOf(true)
        var closeCount = 0

        composeRule.setContent {
            MedMasteryTheme {
                if (showBrowser) {
                    InAppBrowserScreen(
                        initialUrl = currentUrl,
                        onClose = {
                            closeCount++
                            showBrowser = false
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val wv1 = findAllWebViews(composeRule.activity.window.decorView).single()

        composeRule.runOnUiThread { currentUrl = "https://example.com/tab2" }
        composeRule.waitForIdle()
        val wv2 = findAllWebViews(composeRule.activity.window.decorView).first { it !== wv1 }

        composeRule.onNodeWithTag("in_app_browser_minimize").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("in_app_browser_minimized_bar").assertIsDisplayed()

        composeRule.onNodeWithTag("in_app_browser_minimized_close").performClick()
        composeRule.waitForIdle()

        assertEquals(1, closeCount)
        assertTrue(shadowOf(wv1).wasDestroyCalled())
        assertTrue(shadowOf(wv2).wasDestroyCalled())
        assertEquals(0, findAllWebViews(composeRule.activity.window.decorView).size)
        composeRule.onNodeWithTag("in_app_browser_minimized_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("in_app_browser_screen").assertDoesNotExist()
    }

    @Test
    fun `desktop toggle changes user agent sets viewport flags reloads and restores default per tab`() {
        var currentUrl by mutableStateOf("https://example.com/one")

        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = currentUrl,
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()
        val wv1 = findAllWebViews(composeRule.activity.window.decorView).single()
        val defaultUa1 = wv1.settings.userAgentString

        composeRule.runOnUiThread { currentUrl = "https://example.com/two" }
        composeRule.waitForIdle()
        val wv2 = findAllWebViews(composeRule.activity.window.decorView).first { it !== wv1 }
        val defaultUa2 = wv2.settings.userAgentString
        val defaultWide2 = wv2.settings.useWideViewPort
        val defaultOverview2 = wv2.settings.loadWithOverviewMode

        composeRule.onNodeWithTag("in_app_browser_desktop_toggle").assertIsOff()
        assertEquals(0, shadowOf(wv2).reloadInvocations)

        // Enable desktop mode on tab 2
        composeRule.onNodeWithTag("in_app_browser_desktop_toggle").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_desktop_toggle").assertIsOn()
        assertEquals(DESKTOP_USER_AGENT, wv2.settings.userAgentString)
        assertTrue(wv2.settings.useWideViewPort)
        assertTrue(wv2.settings.loadWithOverviewMode)
        assertEquals(1, shadowOf(wv2).reloadInvocations)
        // Tab 1 remains on default mobile settings (per-tab state)
        assertEquals(defaultUa1, wv1.settings.userAgentString)
        assertEquals(0, shadowOf(wv1).reloadInvocations)

        // Switching to tab 1 reflects tab 1's own OFF state
        composeRule.onNodeWithTag("in_app_browser_tab_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("in_app_browser_desktop_toggle").assertIsOff()

        // Switching back to tab 2 reflects tab 2's own ON state
        composeRule.onNodeWithTag("in_app_browser_tab_2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("in_app_browser_desktop_toggle").assertIsOn()

        // Disable desktop mode on tab 2 restores default user agent and viewport settings and reloads
        composeRule.onNodeWithTag("in_app_browser_desktop_toggle").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("in_app_browser_desktop_toggle").assertIsOff()
        assertEquals(defaultUa2, wv2.settings.userAgentString)
        assertEquals(defaultWide2, wv2.settings.useWideViewPort)
        assertEquals(defaultOverview2, wv2.settings.loadWithOverviewMode)
        assertEquals(2, shadowOf(wv2).reloadInvocations)
    }

    @Test
    fun `file chooser request opens document picker with accept types and delivers chosen content URIs`() {
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://example.com/upload",
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()

        val webView = findWebView(composeRule.activity.window.decorView)!!
        assertFalse(webView.settings.allowFileAccess)
        assertFalse(webView.settings.allowContentAccess)
        assertFalse(webView.settings.allowFileAccessFromFileURLs)
        assertFalse(webView.settings.allowUniversalAccessFromFileURLs)

        val chromeClient = shadowOf(webView).webChromeClient!!
        val received = mutableListOf<Array<Uri>?>()
        val callback = ValueCallback<Array<Uri>> { uris -> received.add(uris) }

        var handled = false
        composeRule.runOnUiThread {
            handled = chromeClient.onShowFileChooser(
                webView,
                callback,
                fakeFileChooserParams(arrayOf("application/pdf", ".png"))
            )
        }
        composeRule.waitForIdle()

        assertTrue(handled)
        val started = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull(started)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.action)
        assertTrue(started.intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        assertArrayEquals(
            arrayOf("application/pdf", "image/png"),
            started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
        )

        val uri1 = Uri.parse("content://com.example.docs/document/1")
        val uri2 = Uri.parse("content://com.example.docs/document/2")
        val resultIntent = Intent().apply {
            clipData = ClipData.newRawUri("file1", uri1).apply {
                addItem(ClipData.Item(uri2))
            }
        }

        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(
                started.intent,
                Activity.RESULT_OK,
                resultIntent
            )
        }
        composeRule.waitForIdle()

        assertEquals(1, received.size)
        assertArrayEquals(arrayOf(uri1, uri2), received[0])
    }

    @Test
    fun `file chooser cancel passes null to callback without error`() {
        composeRule.setContent {
            MedMasteryTheme {
                InAppBrowserScreen(
                    initialUrl = "https://example.com/upload",
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()

        val webView = findWebView(composeRule.activity.window.decorView)!!
        val chromeClient = shadowOf(webView).webChromeClient!!
        val received = mutableListOf<Array<Uri>?>()
        val callback = ValueCallback<Array<Uri>> { uris -> received.add(uris) }

        var handled = false
        composeRule.runOnUiThread {
            handled = chromeClient.onShowFileChooser(
                webView,
                callback,
                fakeFileChooserParams(emptyArray())
            )
        }
        composeRule.waitForIdle()

        assertTrue(handled)
        val started = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull(started)
        assertArrayEquals(
            arrayOf("*/*"),
            started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
        )

        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(
                started.intent,
                Activity.RESULT_CANCELED,
                null
            )
        }
        composeRule.waitForIdle()

        assertEquals(1, received.size)
        assertNull(received[0])
    }

    @Test
    fun `file chooser callback is cleared when browser closes so late results cannot invoke it`() {
        var showBrowser by mutableStateOf(true)
        var closeCallbacks = 0

        composeRule.setContent {
            MedMasteryTheme {
                if (showBrowser) {
                    InAppBrowserScreen(
                        initialUrl = "https://example.com/upload",
                        onClose = { closeCallbacks++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val webView = findWebView(composeRule.activity.window.decorView)!!
        val chromeClient = shadowOf(webView).webChromeClient!!
        val received = mutableListOf<Array<Uri>?>()
        val callback = ValueCallback<Array<Uri>> { uris -> received.add(uris) }

        composeRule.runOnUiThread {
            assertTrue(
                chromeClient.onShowFileChooser(
                    webView,
                    callback,
                    fakeFileChooserParams(arrayOf("image/*"))
                )
            )
        }
        composeRule.waitForIdle()

        val started1 = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull(started1)

        // Tap close while composable is still mounted -> closeAllAndExit clears the callback
        composeRule.onNodeWithTag("in_app_browser_close").performClick()
        composeRule.waitForIdle()
        assertEquals(1, closeCallbacks)

        val lateUri = Uri.parse("content://com.example.docs/document/late")
        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(
                started1.intent,
                Activity.RESULT_OK,
                Intent().apply { data = lateUri }
            )
        }
        composeRule.waitForIdle()
        assertTrue(received.isEmpty())

        // Also verify removing the composable completely (onDispose) clears any pending callback
        showBrowser = false
        composeRule.waitForIdle()
        showBrowser = true
        composeRule.waitForIdle()

        val webView2 = findWebView(composeRule.activity.window.decorView)!!
        val received2 = mutableListOf<Array<Uri>?>()
        val callback2 = ValueCallback<Array<Uri>> { uris -> received2.add(uris) }

        composeRule.runOnUiThread {
            assertTrue(
                shadowOf(webView2).webChromeClient!!.onShowFileChooser(
                    webView2,
                    callback2,
                    fakeFileChooserParams(arrayOf("application/pdf"))
                )
            )
        }
        composeRule.waitForIdle()
        val started2 = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull(started2)

        showBrowser = false
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(
                started2.intent,
                Activity.RESULT_OK,
                Intent().apply { data = lateUri }
            )
        }
        composeRule.waitForIdle()
        assertTrue(received2.isEmpty())
    }

    @Test
    fun `resolveAcceptedMimeTypes handles mime types extensions comma lists and fallback`() {
        assertArrayEquals(arrayOf("*/*"), resolveAcceptedMimeTypes(null))
        assertArrayEquals(arrayOf("*/*"), resolveAcceptedMimeTypes(emptyArray()))
        assertArrayEquals(arrayOf("*/*"), resolveAcceptedMimeTypes(arrayOf("", "  ")))
        assertArrayEquals(arrayOf("*/*"), resolveAcceptedMimeTypes(arrayOf("image/*", "*/*")))
        assertArrayEquals(
            arrayOf("application/pdf", "image/png"),
            resolveAcceptedMimeTypes(arrayOf("application/pdf, .png"))
        )
        assertArrayEquals(
            arrayOf("application/pdf", "image/jpeg"),
            resolveAcceptedMimeTypes(arrayOf(".PDF", ".jpg", ".jpeg"))
        )
        assertArrayEquals(
            arrayOf("*/*"),
            resolveAcceptedMimeTypes(arrayOf(".unknownext"))
        )
    }

    private fun findAllWebViews(root: View): List<WebView> {
        val result = mutableListOf<WebView>()
        if (root is WebView) {
            result.add(root)
        } else if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                result.addAll(findAllWebViews(root.getChildAt(i)))
            }
        }
        return result
    }

    private fun findWebView(root: View): WebView? = findAllWebViews(root).firstOrNull()

    private fun fakeFileChooserParams(
        acceptTypes: Array<String>,
        mode: Int = WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
    ): WebChromeClient.FileChooserParams {
        return object : WebChromeClient.FileChooserParams() {
            override fun getMode(): Int = mode
            override fun getAcceptTypes(): Array<String> = acceptTypes
            override fun isCaptureEnabled(): Boolean = false
            override fun getTitle(): CharSequence? = null
            override fun getFilenameHint(): String? = null
            override fun createIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT)
        }
    }

    private fun fakeRequest(url: String, isForMainFrame: Boolean): WebResourceRequest {
        val uri = Uri.parse(url)
        return object : WebResourceRequest {
            override fun getUrl(): Uri = uri
            override fun isForMainFrame(): Boolean = isForMainFrame
            override fun isRedirect(): Boolean = false
            override fun hasGesture(): Boolean = false
            override fun getMethod(): String = "GET"
            override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
        }
    }
}
