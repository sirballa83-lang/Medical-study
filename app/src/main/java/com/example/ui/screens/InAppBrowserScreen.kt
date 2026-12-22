package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.example.R
import org.json.JSONTokener
import java.util.Locale

internal const val MAX_BROWSER_TABS = 4
internal const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

internal class BrowserTabState(
    val id: Long,
    val initialUrl: String,
    val isPopup: Boolean,
    initialLastUsedOrder: Long,
    val fallbackController: InAppBrowserFallbackController
) {
    var currentUrl by mutableStateOf(initialUrl)
    var pageTitle by mutableStateOf("")
    var progress by mutableIntStateOf(0)
    var isLoading by mutableStateOf(true)
    var showNoBrowserSignInBanner by mutableStateOf(false)
    var hasMainFrameError by mutableStateOf(false)
    var showLoadErrorBanner by mutableStateOf(false)
    var loadErrorUrl by mutableStateOf<String?>(null)
    var lastUsedOrder by mutableLongStateOf(initialLastUsedOrder)
    var webView by mutableStateOf<WebView?>(null)
    var isDestroyed by mutableStateOf(false)
    var isDesktopMode by mutableStateOf(false)
    var defaultUserAgent: String? = null
    var defaultUseWideViewPort: Boolean? = null
    var defaultLoadWithOverviewMode: Boolean? = null
    private var defaultsCaptured: Boolean = false

    fun captureWebViewDefaults(settings: WebSettings) {
        if (!defaultsCaptured) {
            defaultUserAgent = settings.userAgentString
            defaultUseWideViewPort = settings.useWideViewPort
            defaultLoadWithOverviewMode = settings.loadWithOverviewMode
            defaultsCaptured = true
        }
    }

    fun displayHost(): String =
        runCatching { Uri.parse(currentUrl).host }.getOrNull().orEmpty()

    fun displayLabel(fallbackTitle: String): String {
        if (pageTitle.isNotBlank()) return pageTitle
        val host = displayHost()
        if (host.isNotBlank()) return host
        return currentUrl.ifBlank { fallbackTitle }
    }
}

internal fun applyDesktopModeToWebView(
    tab: BrowserTabState,
    enabled: Boolean
) {
    tab.isDesktopMode = enabled
    val wv = tab.webView ?: return
    tab.captureWebViewDefaults(wv.settings)
    if (enabled) {
        wv.settings.userAgentString = DESKTOP_USER_AGENT
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
    } else {
        wv.settings.userAgentString = tab.defaultUserAgent
        wv.settings.useWideViewPort = tab.defaultUseWideViewPort ?: false
        wv.settings.loadWithOverviewMode = tab.defaultLoadWithOverviewMode ?: false
    }
    wv.reload()
}

private data class PendingTabRequest(
    val url: String,
    val isPopup: Boolean,
    val lruTabId: Long,
    val lruTabLabel: String,
    val popupTransport: WebView.WebViewTransport? = null,
    val popupResultMsg: Message? = null
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppBrowserScreen(
    initialUrl: String,
    onClose: () -> Unit,
    openInBrowserOnFailure: Boolean = true,
    onLaunchBrowserFallback: (Context, Uri) -> Boolean = ::launchDefaultBrowserFallback,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latestOpenInBrowserOnFailure by rememberUpdatedState(openInBrowserOnFailure)
    val latestLaunchBrowserFallback by rememberUpdatedState(onLaunchBrowserFallback)
    val latestOnClose by rememberUpdatedState(onClose)
    val fallbackTabTitle = stringResource(id = R.string.in_app_browser_new_tab_fallback_title)

    var nextTabId by remember { mutableLongStateOf(1L) }
    var nextUsageOrder by remember { mutableLongStateOf(1L) }
    var pendingTabRequest by remember { mutableStateOf<PendingTabRequest?>(null) }
    var showNewTabDialog by remember { mutableStateOf(false) }
    var newTabUrlInput by remember { mutableStateOf("") }
    var newTabUrlError by remember { mutableStateOf<String?>(null) }
    var isMinimized by remember { mutableStateOf(false) }

    val tabs = remember { mutableStateListOf<BrowserTabState>() }
    var activeTabId by remember { mutableLongStateOf(-1L) }
    var pendingFilePathCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingFileChooserTabId by remember { mutableStateOf<Long?>(null) }

    fun clearPendingFileChooser() {
        pendingFilePathCallback = null
        pendingFileChooserTabId = null
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val callback = pendingFilePathCallback
        clearPendingFileChooser()
        if (callback != null) {
            if (uris.isEmpty()) {
                callback.onReceiveValue(null)
            } else {
                callback.onReceiveValue(uris.toTypedArray())
            }
        }
    }

    fun destroyTabWebView(tab: BrowserTabState) {
        if (tab.isDestroyed) return
        tab.isDestroyed = true
        val wv = tab.webView
        tab.webView = null
        if (wv != null) {
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
    }

    fun selectTab(tab: BrowserTabState) {
        activeTabId = tab.id
        tab.lastUsedOrder = nextUsageOrder++
    }

    fun createTabState(url: String, isPopup: Boolean): BrowserTabState {
        lateinit var tab: BrowserTabState
        val controller = InAppBrowserFallbackController(
            openInBrowserOnFailureProvider = { latestOpenInBrowserOnFailure },
            launchBrowser = { uri -> latestLaunchBrowserFallback(context, uri) },
            onShowOpenedToast = {
                Toast.makeText(
                    context,
                    context.getString(R.string.in_app_browser_opened_in_browser_toast),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onShowInAppError = { targetUrl ->
                tab.loadErrorUrl = targetUrl
                tab.showLoadErrorBanner = targetUrl != null
            },
            onShowSignInOpenedToast = {
                Toast.makeText(
                    context,
                    "Opened sign-in in your browser.",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onShowNoBrowserSignInBanner = { show ->
                tab.showNoBrowserSignInBanner = show
            }
        )
        tab = BrowserTabState(
            id = nextTabId++,
            initialUrl = url,
            isPopup = isPopup,
            initialLastUsedOrder = nextUsageOrder++,
            fallbackController = controller
        )
        return tab
    }

    val closeTab: (Long) -> Unit = { tabId ->
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            val removed = tabs.removeAt(idx)
            if (pendingFileChooserTabId == tabId) {
                clearPendingFileChooser()
            }
            destroyTabWebView(removed)
            if (tabs.isEmpty()) {
                clearPendingFileChooser()
                activeTabId = -1L
                latestOnClose()
            } else if (activeTabId == tabId) {
                val nextActive = tabs.maxByOrNull { it.lastUsedOrder } ?: tabs.last()
                selectTab(nextActive)
            }
        }
    }

    val closeAllAndExit: () -> Unit = {
        pendingTabRequest?.popupResultMsg?.let { msg ->
            pendingTabRequest?.popupTransport?.webView = null
            runCatching { msg.sendToTarget() }
        }
        pendingTabRequest = null
        clearPendingFileChooser()
        tabs.toList().forEach { tab ->
            destroyTabWebView(tab)
        }
        tabs.clear()
        activeTabId = -1L
        latestOnClose()
    }

    lateinit var configureWebView: (WebView, Context, BrowserTabState) -> Unit

    fun openTabImmediately(
        url: String,
        isPopup: Boolean,
        ctx: Context = context,
        popupTransport: WebView.WebViewTransport? = null,
        popupResultMsg: Message? = null
    ): BrowserTabState {
        val newTab = createTabState(url = url, isPopup = isPopup)
        if (isPopup && popupTransport != null && popupResultMsg != null) {
            val popupWebView = WebView(ctx)
            configureWebView(popupWebView, ctx, newTab)
            newTab.webView = popupWebView
            tabs.add(newTab)
            selectTab(newTab)
            popupTransport.webView = popupWebView
            popupResultMsg.sendToTarget()
        } else {
            tabs.add(newTab)
            selectTab(newTab)
        }
        return newTab
    }

    fun requestOpenTab(
        url: String,
        isPopup: Boolean,
        ctx: Context = context,
        popupTransport: WebView.WebViewTransport? = null,
        popupResultMsg: Message? = null
    ) {
        if (tabs.size >= MAX_BROWSER_TABS) {
            val lruTab = selectLeastRecentlyUsedTab(tabs)
            if (lruTab != null) {
                // Cancel any previous pending popup transport cleanly before replacing it.
                pendingTabRequest?.popupResultMsg?.let { oldMsg ->
                    pendingTabRequest?.popupTransport?.webView = null
                    runCatching { oldMsg.sendToTarget() }
                }
                pendingTabRequest = PendingTabRequest(
                    url = url,
                    isPopup = isPopup,
                    lruTabId = lruTab.id,
                    lruTabLabel = lruTab.displayLabel(fallbackTabTitle),
                    popupTransport = popupTransport,
                    popupResultMsg = popupResultMsg
                )
                return
            }
        }
        openTabImmediately(
            url = url,
            isPopup = isPopup,
            ctx = ctx,
            popupTransport = popupTransport,
            popupResultMsg = popupResultMsg
        )
    }

    fun openLongPressedHref(ctx: Context, rawHref: String): Boolean {
        val normalized = rawHref.trim()
        if (normalized.isEmpty()) return false
        val uri = runCatching { Uri.parse(normalized) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        return if (scheme == "http" || scheme == "https") {
            requestOpenTab(url = normalized, isPopup = false, ctx = ctx)
            true
        } else {
            Toast.makeText(
                ctx,
                ctx.getString(R.string.in_app_browser_unsupported_scheme),
                Toast.LENGTH_SHORT
            ).show()
            true
        }
    }

    configureWebView = { target, ctx, tab ->
        val isPopup = tab.isPopup
        target.apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            // Enable JavaScript, DOM storage
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true

            // Enable cookies, including third-party cookies
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            // Turn off file, content and file-URL access
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false

            // Allow popup windows to open in a new in-app browser tab
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true

            // Record initial appearance settings so desktop layout can restore them
            tab.captureWebViewDefaults(settings)

            // Long-press a link to open it in a new tab
            setOnLongClickListener { view ->
                val wv = view as? WebView ?: return@setOnLongClickListener false
                val hit = wv.hitTestResult
                when (hit.type) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                        val href = hit.extra.orEmpty()
                        openLongPressedHref(ctx, href)
                    }
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        val href = hit.extra.orEmpty()
                        if (href.startsWith("http://", ignoreCase = true) ||
                            href.startsWith("https://", ignoreCase = true)
                        ) {
                            openLongPressedHref(ctx, href)
                        } else {
                            val message = Message.obtain(
                                Handler(Looper.getMainLooper()) { msg ->
                                    val anchorUrl = msg.data?.getString("url").orEmpty()
                                    if (anchorUrl.isNotBlank()) {
                                        openLongPressedHref(ctx, anchorUrl)
                                    }
                                    true
                                }
                            )
                            wv.requestFocusNodeHref(message)
                            true
                        }
                    }
                    else -> false
                }
            }

            // Route downloads to DownloadManager
            setDownloadListener { url, _, contentDisposition, mimetype, _ ->
                if (!isPopup) {
                    tab.fallbackController.markDownloadUrl(url)
                }
                enqueueDownload(ctx, url, contentDisposition, mimetype)
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    tab.progress = newProgress
                    tab.isLoading = newProgress < 100
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) {
                        tab.pageTitle = title
                    }
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    requestOpenTab(
                        url = "",
                        isPopup = true,
                        ctx = ctx,
                        popupTransport = transport,
                        popupResultMsg = resultMsg
                    )
                    return true
                }

                override fun onCloseWindow(window: WebView?) {
                    if (window != null) {
                        val matchingTab = tabs.firstOrNull { it.webView === window } ?: tab
                        closeTab(matchingTab.id)
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    if (filePathCallback == null) return false
                    if (tab.isDestroyed) {
                        filePathCallback.onReceiveValue(null)
                        return true
                    }
                    pendingFilePathCallback?.onReceiveValue(null)
                    pendingFilePathCallback = filePathCallback
                    pendingFileChooserTabId = tab.id
                    val acceptedMimeTypes = resolveAcceptedMimeTypes(fileChooserParams?.acceptTypes)
                    return try {
                        filePickerLauncher.launch(acceptedMimeTypes)
                        true
                    } catch (_: Exception) {
                        clearPendingFileChooser()
                        filePathCallback.onReceiveValue(null)
                        true
                    }
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (isPopup) {
                        if (!url.isNullOrBlank() && !isAllowedPopupUrl(url)) {
                            view?.stopLoading()
                            Toast.makeText(
                                ctx,
                                ctx.getString(R.string.in_app_browser_unsupported_scheme),
                                Toast.LENGTH_SHORT
                            ).show()
                            closeTab(tab.id)
                            return
                        }
                        if (!url.isNullOrBlank()) {
                            tab.currentUrl = url
                            tab.isLoading = true
                        }
                        return
                    }
                    if (!url.isNullOrBlank()) {
                        tab.currentUrl = url
                    }
                    tab.showNoBrowserSignInBanner = false
                    tab.isLoading = true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (isPopup) {
                        if (!url.isNullOrBlank()) {
                            tab.currentUrl = url
                        }
                        tab.isLoading = false
                        val t = view?.title
                        if (!t.isNullOrBlank() && t != tab.currentUrl) {
                            tab.pageTitle = t
                        }
                        // Popups never trigger the default browser sign-in fallback.
                        return
                    }
                    val resolvedUrl = if (!url.isNullOrBlank()) {
                        tab.currentUrl = url
                        url
                    } else {
                        tab.currentUrl
                    }
                    tab.isLoading = false
                    val t = view?.title
                    if (!t.isNullOrBlank() && t != resolvedUrl) {
                        tab.pageTitle = t
                    }
                    if (!tab.hasMainFrameError) {
                        tab.fallbackController.onPageFinishedCheckGoogleSignInBlock(
                            url = resolvedUrl,
                            pageText = tab.pageTitle,
                            isErrorPage = tab.hasMainFrameError
                        )
                        view?.evaluateJavascript(
                            "(function() { return document.body ? document.body.innerText : ''; })()"
                        ) { res ->
                            if (!tab.isDestroyed && !tab.hasMainFrameError && tab.currentUrl == resolvedUrl) {
                                val bodyText = decodeJsStringResult(res)
                                val combinedText = if (tab.pageTitle.isNotBlank()) {
                                    "${tab.pageTitle}\n$bodyText"
                                } else {
                                    bodyText
                                }
                                tab.fallbackController.onPageFinishedCheckGoogleSignInBlock(
                                    url = resolvedUrl,
                                    pageText = combinedText,
                                    isErrorPage = tab.hasMainFrameError
                                )
                            }
                        }
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (isPopup) return
                    val isMain = request?.isForMainFrame == true
                    val failingUrl = request?.url?.toString() ?: view?.url ?: tab.currentUrl
                    val code = error?.errorCode ?: WebViewClient.ERROR_UNKNOWN
                    if (isMain && !isCancelledLoadError(code, error?.description)) {
                        tab.hasMainFrameError = true
                        tab.showNoBrowserSignInBanner = false
                    }
                    tab.fallbackController.onReceivedError(
                        isForMainFrame = isMain,
                        errorCode = code,
                        description = error?.description,
                        failingUrl = failingUrl
                    )
                }

                @Deprecated("Deprecated in Java")
                override fun onReceivedError(
                    view: WebView?,
                    errorCode: Int,
                    description: String?,
                    failingUrl: String?
                ) {
                    if (isPopup) return
                    if (!isCancelledLoadError(errorCode, description)) {
                        tab.hasMainFrameError = true
                        tab.showNoBrowserSignInBanner = false
                    }
                    tab.fallbackController.onReceivedError(
                        isForMainFrame = true,
                        errorCode = errorCode,
                        description = description,
                        failingUrl = failingUrl ?: tab.currentUrl
                    )
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    if (isPopup) return
                    val isMain = request?.isForMainFrame == true
                    val statusCode = errorResponse?.statusCode ?: return
                    val failingUrl = request?.url?.toString() ?: view?.url ?: tab.currentUrl
                    if (isMain && statusCode >= 400) {
                        tab.hasMainFrameError = true
                        tab.showNoBrowserSignInBanner = false
                    }
                    tab.fallbackController.onReceivedHttpError(
                        isForMainFrame = isMain,
                        statusCode = statusCode,
                        failingUrl = failingUrl
                    )
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val reqUri = request?.url ?: return false
                    val urlStr = reqUri.toString()
                    if (isPopup) {
                        return handlePopupUri(ctx, reqUri)
                    }
                    if (isDownloadableUrl(urlStr)) {
                        tab.fallbackController.markDownloadUrl(urlStr)
                        enqueueDownload(ctx, urlStr)
                        return true
                    }
                    val handled = handleInAppBrowserUri(ctx, reqUri)
                    if (!handled && request?.isRedirect == false) {
                        tab.hasMainFrameError = false
                        tab.showNoBrowserSignInBanner = false
                        tab.fallbackController.resetForNewNavigation()
                    }
                    return handled
                }

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView?, urlString: String?): Boolean {
                    if (urlString.isNullOrBlank()) return false
                    val reqUri = Uri.parse(urlString)
                    if (isPopup) {
                        return handlePopupUri(ctx, reqUri)
                    }
                    if (isDownloadableUrl(urlString)) {
                        tab.fallbackController.markDownloadUrl(urlString)
                        enqueueDownload(ctx, urlString)
                        return true
                    }
                    val handled = handleInAppBrowserUri(ctx, reqUri)
                    if (!handled) {
                        tab.hasMainFrameError = false
                        tab.showNoBrowserSignInBanner = false
                        tab.fallbackController.resetForNewNavigation()
                    }
                    return handled
                }
            }
        }
    }

    // Create the first tab synchronously on initial composition so there is no empty frame.
    var lastHandledInitialUrl by remember { mutableStateOf<String?>(null) }
    if (tabs.isEmpty() && lastHandledInitialUrl == null && initialUrl.isNotBlank()) {
        val trimmed = initialUrl.trim()
        lastHandledInitialUrl = trimmed
        openTabImmediately(url = trimmed, isPopup = false)
    }

    // Any subsequent link passed in via initialUrl opens in a new tab.
    LaunchedEffect(initialUrl) {
        val trimmed = initialUrl.trim()
        if (trimmed.isNotEmpty() && trimmed != lastHandledInitialUrl) {
            lastHandledInitialUrl = trimmed
            isMinimized = false
            requestOpenTab(url = trimmed, isPopup = false)
        }
    }

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.lastOrNull()

    val handleBack: () -> Unit = {
        val tab = activeTab
        if (tab == null) {
            clearPendingFileChooser()
            latestOnClose()
        } else if (tab.webView?.canGoBack() == true) {
            tab.hasMainFrameError = false
            tab.showNoBrowserSignInBanner = false
            tab.fallbackController.resetForNewNavigation()
            tab.webView?.goBack()
        } else {
            closeTab(tab.id)
        }
    }

    // Back goes through active tab history before closing the tab/browser
    BackHandler(enabled = !isMinimized, onBack = handleBack)

    DisposableEffect(Unit) {
        onDispose {
            pendingTabRequest?.popupResultMsg?.let { msg ->
                pendingTabRequest?.popupTransport?.webView = null
                runCatching { msg.sendToTarget() }
            }
            pendingTabRequest = null
            clearPendingFileChooser()
            tabs.toList().forEach { tab ->
                destroyTabWebView(tab)
            }
            tabs.clear()
        }
    }

    val currentUrl = activeTab?.currentUrl.orEmpty()
    val pageTitle = activeTab?.pageTitle.orEmpty()
    val progress = activeTab?.progress ?: 0
    val isLoading = activeTab?.isLoading == true
    val isHttp = currentUrl.startsWith("http://", ignoreCase = true)
    val displayHost = activeTab?.displayHost().orEmpty()

    val isDesktopMode = activeTab?.isDesktopMode == true

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .then(
                    if (isMinimized) {
                        Modifier.layout { _, _ -> layout(0, 0) {} }
                    } else {
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                    }
                )
                .testTag("in_app_browser_screen")
        ) {
            // Top bar (back, page title, desktop layout toggle, minimise, close)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = handleBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(id = R.string.in_app_browser_back_cd)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (pageTitle.isNotBlank()) pageTitle else displayHost.ifBlank { currentUrl },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("in_app_browser_title")
                    )
                    if (isHttp) {
                        Text(
                            text = stringResource(id = R.string.in_app_browser_not_secure),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.testTag("in_app_browser_security_indicator")
                        )
                    } else if (displayHost.isNotBlank()) {
                        Text(
                            text = displayHost,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconToggleButton(
                    checked = isDesktopMode,
                    onCheckedChange = { enabled ->
                        activeTab?.let { applyDesktopModeToWebView(it, enabled) }
                    },
                    enabled = activeTab != null,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_desktop_toggle")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDesktopMode) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DesktopWindows,
                            contentDescription = stringResource(
                                id = if (isDesktopMode) {
                                    R.string.in_app_browser_desktop_mode_on_cd
                                } else {
                                    R.string.in_app_browser_desktop_mode_off_cd
                                }
                            ),
                            tint = if (isDesktopMode) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { isMinimized = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_minimize")
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = stringResource(id = R.string.in_app_browser_minimize_cd)
                    )
                }

                IconButton(
                    onClick = closeAllAndExit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(id = R.string.in_app_browser_close_cd)
                    )
                }
            }
        }

        // Tab bar (open tabs with title & close button, plus "+" button to open a typed URL)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("in_app_browser_tab_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { index, tab ->
                        key(tab.id) {
                            val isSelected = tab.id == activeTab?.id
                            val tabLabel = tab.displayLabel(fallbackTabTitle)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                tonalElevation = if (isSelected) 2.dp else 0.dp,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectTab(tab) }
                                    .testTag("in_app_browser_tab_${index + 1}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 10.dp)
                                ) {
                                    Text(
                                        text = tabLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(min = 48.dp, max = 140.dp)
                                    )
                                    IconButton(
                                        onClick = { closeTab(tab.id) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("in_app_browser_tab_close_${index + 1}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(
                                                id = R.string.in_app_browser_close_tab_cd,
                                                tabLabel
                                            ),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                IconButton(
                    onClick = {
                        newTabUrlInput = ""
                        newTabUrlError = null
                        showNewTabDialog = true
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_new_tab")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(id = R.string.in_app_browser_new_tab_cd)
                    )
                }
            }
        }

        // Progress bar
        AnimatedVisibility(
            visible = isLoading && progress in 1..99,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .testTag("in_app_browser_progress")
            )
        }

        // Sign-in block banner (shown ONLY when a Google sign-in block is detected and no browser can handle the intent)
        if (activeTab != null &&
            !activeTab.hasMainFrameError &&
            !activeTab.showLoadErrorBanner &&
            activeTab.showNoBrowserSignInBanner
        ) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("in_app_browser_signin_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.in_app_browser_no_browser_found),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Button(
                        onClick = {
                            val uri = Uri.parse(activeTab.currentUrl)
                            if (latestLaunchBrowserFallback(context, uri)) {
                                Toast.makeText(
                                    context,
                                    "Opened sign-in in your browser.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                activeTab.showNoBrowserSignInBanner = false
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("in_app_browser_signin_open_in_browser_button")
                    ) {
                        Text(stringResource(id = R.string.in_app_browser_open_in_browser))
                    }
                }
            }
        }

        // Load failure banner when automatic browser fallback preference is OFF
        if (activeTab != null && activeTab.showLoadErrorBanner) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("in_app_browser_load_error_banner")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.in_app_browser_page_load_error_message),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val target = activeTab.loadErrorUrl?.takeIf { it.isNotBlank() } ?: activeTab.currentUrl
                                activeTab.hasMainFrameError = false
                                activeTab.showNoBrowserSignInBanner = false
                                activeTab.fallbackController.resetForNewNavigation()
                                activeTab.isLoading = true
                                if (activeTab.webView?.url == target) {
                                    activeTab.webView?.reload()
                                } else {
                                    activeTab.webView?.loadUrl(target)
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("in_app_browser_retry_button")
                        ) {
                            Text("Retry")
                        }
                        Button(
                            onClick = {
                                val target = activeTab.loadErrorUrl?.takeIf { it.isNotBlank() } ?: activeTab.currentUrl
                                val uri = Uri.parse(target)
                                if (latestLaunchBrowserFallback(context, uri)) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.in_app_browser_opened_in_browser_toast),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("in_app_browser_open_in_browser_button")
                        ) {
                            Text(stringResource(id = R.string.in_app_browser_open_in_browser))
                        }
                    }
                }
            }
        }

        // Kept-alive per-tab WebViews; switching tabs toggles visibility to preserve scroll and history
        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) {
            tabs.forEach { tab ->
                key(tab.id) {
                    val isActive = tab.id == activeTab?.id
                    val containerModifier = Modifier
                        .fillMaxSize()
                        .zIndex(if (isActive) 1f else 0f)
                        .let { base ->
                            if (tab.isPopup) {
                                base
                                    .background(MaterialTheme.colorScheme.background)
                                    .testTag("in_app_browser_popup_layer")
                            } else {
                                base
                            }
                        }
                    Box(modifier = containerModifier) {
                        AndroidView(
                            factory = { ctx ->
                                tab.webView ?: WebView(ctx).apply {
                                    configureWebView(this, ctx, tab)
                                    if (tab.initialUrl.isNotBlank()) {
                                        loadUrl(tab.initialUrl)
                                    }
                                    tab.webView = this
                                }
                            },
                            update = { wv ->
                                wv.visibility = if (!isMinimized && isActive) View.VISIBLE else View.GONE
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag(
                                    if (tab.isPopup) {
                                        "in_app_browser_popup_webview"
                                    } else {
                                        "in_app_browser_webview"
                                    }
                                )
                        )
                    }
                }
            }
        }
        }

        if (isMinimized) {
            val minimizedTitle = activeTab?.displayLabel(fallbackTabTitle) ?: fallbackTabTitle
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { isMinimized = false }
                    .testTag("in_app_browser_minimized_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = minimizedTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("in_app_browser_minimized_title")
                    )
                    IconButton(
                        onClick = { isMinimized = false },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("in_app_browser_restore")
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = stringResource(id = R.string.in_app_browser_restore_cd),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = closeAllAndExit,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("in_app_browser_minimized_close")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(id = R.string.in_app_browser_close_cd),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showNewTabDialog) {
        val unsupportedMsg = stringResource(id = R.string.in_app_browser_unsupported_scheme)
        AlertDialog(
            onDismissRequest = { showNewTabDialog = false },
            title = { Text(stringResource(id = R.string.in_app_browser_new_tab_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTabUrlInput,
                        onValueChange = {
                            newTabUrlInput = it
                            newTabUrlError = null
                        },
                        label = { Text(stringResource(id = R.string.in_app_browser_new_tab_url_label)) },
                        placeholder = { Text(stringResource(id = R.string.in_app_browser_new_tab_url_placeholder)) },
                        singleLine = true,
                        isError = newTabUrlError != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("in_app_browser_new_tab_url_input")
                    )
                    val err = newTabUrlError
                    if (err != null) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val normalized = normalizeTypedBrowserUrl(newTabUrlInput)
                        if (normalized == null) {
                            newTabUrlError = unsupportedMsg
                        } else {
                            showNewTabDialog = false
                            newTabUrlError = null
                            requestOpenTab(url = normalized, isPopup = false)
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_new_tab_open_button")
                ) {
                    Text(stringResource(id = R.string.in_app_browser_new_tab_open))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showNewTabDialog = false },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_new_tab_cancel_button")
                ) {
                    Text(stringResource(id = R.string.action_cancel))
                }
            },
            modifier = Modifier.testTag("in_app_browser_new_tab_dialog")
        )
    }

    val pending = pendingTabRequest
    if (pending != null) {
        AlertDialog(
            onDismissRequest = {
                pending.popupResultMsg?.let { msg ->
                    pending.popupTransport?.webView = null
                    runCatching { msg.sendToTarget() }
                }
                pendingTabRequest = null
            },
            title = { Text(stringResource(id = R.string.in_app_browser_tab_limit_title)) },
            text = {
                Text(
                    stringResource(
                        id = R.string.in_app_browser_tab_limit_message,
                        pending.lruTabLabel
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingTabRequest = null
                        closeTab(pending.lruTabId)
                        openTabImmediately(
                            url = pending.url,
                            isPopup = pending.isPopup,
                            ctx = context,
                            popupTransport = pending.popupTransport,
                            popupResultMsg = pending.popupResultMsg
                        )
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_max_tabs_confirm")
                ) {
                    Text(stringResource(id = R.string.in_app_browser_tab_limit_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pending.popupResultMsg?.let { msg ->
                            pending.popupTransport?.webView = null
                            runCatching { msg.sendToTarget() }
                        }
                        pendingTabRequest = null
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_browser_max_tabs_cancel")
                ) {
                    Text(stringResource(id = R.string.action_cancel))
                }
            },
            modifier = Modifier.testTag("in_app_browser_max_tabs_dialog")
        )
    }
}

internal fun selectLeastRecentlyUsedTab(tabs: List<BrowserTabState>): BrowserTabState? =
    tabs.minByOrNull { it.lastUsedOrder }

internal fun normalizeTypedBrowserUrl(rawInput: String): String? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null
    val candidate = if (trimmed.contains("://")) {
        trimmed
    } else if (trimmed.contains(':')) {
        trimmed
    } else {
        "https://$trimmed"
    }
    val uri = runCatching { Uri.parse(candidate) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
    if (scheme != "http" && scheme != "https") return null
    if (uri.host.isNullOrBlank()) return null
    return candidate
}

internal class InAppBrowserFallbackController(
    private val openInBrowserOnFailureProvider: () -> Boolean,
    private val launchBrowser: (Uri) -> Boolean,
    private val onShowOpenedToast: () -> Unit,
    private val onShowInAppError: (String?) -> Unit,
    private val onShowSignInOpenedToast: () -> Unit = {},
    private val onShowNoBrowserSignInBanner: (Boolean) -> Unit = {}
) {
    private var fallbackHandledForNavigation = false
    private var googleSignInHandledForNavigation = false
    private val downloadUrls = mutableSetOf<String>()

    fun resetForNewNavigation() {
        fallbackHandledForNavigation = false
        googleSignInHandledForNavigation = false
        onShowInAppError(null)
        onShowNoBrowserSignInBanner(false)
    }

    fun markDownloadUrl(url: String?) {
        val clean = url?.trim().orEmpty()
        if (clean.isNotEmpty()) {
            downloadUrls.add(clean)
        }
    }

    fun onPageFinishedCheckGoogleSignInBlock(
        url: String,
        pageText: String,
        isErrorPage: Boolean
    ): Boolean {
        if (googleSignInHandledForNavigation) return false
        if (!shouldShowGoogleSignInBanner(url = url, pageText = pageText, isErrorPage = isErrorPage)) {
            return false
        }
        val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "http" && scheme != "https") return false

        googleSignInHandledForNavigation = true
        val launched = launchBrowser(uri)
        if (launched) {
            onShowNoBrowserSignInBanner(false)
            onShowSignInOpenedToast()
        } else {
            onShowNoBrowserSignInBanner(true)
        }
        return launched
    }

    fun onReceivedError(
        isForMainFrame: Boolean,
        errorCode: Int,
        description: CharSequence?,
        failingUrl: String?
    ): Boolean {
        if (!isForMainFrame) return false
        if (isCancelledLoadError(errorCode, description)) return false
        val targetUrl = failingUrl?.trim().orEmpty()
        if (targetUrl.isNotEmpty() && (targetUrl in downloadUrls || isDownloadableUrl(targetUrl))) {
            return false
        }
        return triggerFallback(targetUrl)
    }

    fun onReceivedHttpError(
        isForMainFrame: Boolean,
        statusCode: Int,
        failingUrl: String?
    ): Boolean {
        if (!isForMainFrame) return false
        if (statusCode != 401 && statusCode != 403) return false
        val targetUrl = failingUrl?.trim().orEmpty()
        if (targetUrl.isNotEmpty() && (targetUrl in downloadUrls || isDownloadableUrl(targetUrl))) {
            return false
        }
        return triggerFallback(targetUrl)
    }

    private fun triggerFallback(targetUrl: String): Boolean {
        if (fallbackHandledForNavigation) return false
        val trimmed = targetUrl.trim()
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "http" && scheme != "https") return false

        fallbackHandledForNavigation = true
        return if (openInBrowserOnFailureProvider()) {
            val launched = launchBrowser(uri)
            if (launched) {
                onShowOpenedToast()
            }
            true
        } else {
            onShowInAppError(trimmed)
            false
        }
    }
}

internal fun isCancelledLoadError(errorCode: Int, description: CharSequence?): Boolean {
    val desc = description?.toString()?.lowercase(Locale.US).orEmpty()
    return desc.contains("err_aborted") ||
        desc.contains("abort") ||
        desc.contains("cancel")
}

internal fun shouldShowGoogleSignInBanner(
    url: String,
    pageText: String,
    isErrorPage: Boolean = false
): Boolean {
    if (isErrorPage) return false
    val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase(Locale.US).orEmpty()
    if (host != "accounts.google.com") return false
    val normalized = pageText
        .replace('\u2019', '\'')
        .lowercase(Locale.US)
    return normalized.contains("couldn't sign you in") ||
        normalized.contains("disallowed")
}

internal fun decodeJsStringResult(rawResult: String?): String {
    if (rawResult.isNullOrBlank() || rawResult == "null") return ""
    return try {
        (JSONTokener(rawResult).nextValue() as? String).orEmpty()
    } catch (_: Exception) {
        rawResult.removeSurrounding("\"")
    }
}

internal fun launchDefaultBrowserFallback(context: Context, uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
    if (scheme != "http" && scheme != "https") return false
    return try {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.in_app_browser_no_browser_found),
            Toast.LENGTH_SHORT
        ).show()
        false
    }
}

internal fun isDownloadableUrl(url: String): Boolean {
    val cleanUrl = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    return cleanUrl.endsWith(".pdf") || cleanUrl.endsWith(".zip") || cleanUrl.endsWith(".apkg")
}

internal fun enqueueDownload(
    context: Context,
    url: String,
    contentDisposition: String? = null,
    mimeType: String? = null
) {
    try {
        val uri = Uri.parse(url)
        val request = DownloadManager.Request(uri).apply {
            val guessedFileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            setTitle(guessedFileName)
            setDescription("Downloading file…")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            runCatching {
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, guessedFileName)
            }
        }
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        dm?.enqueue(request)
        Toast.makeText(context, "Download started.", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        Toast.makeText(context, "Download started.", Toast.LENGTH_SHORT).show()
    }
}

internal fun handleInAppBrowserUri(context: Context, uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
    return when (scheme) {
        "http", "https" -> {
            // Load in the WebView
            false
        }
        "mailto" -> {
            try {
                val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(context, "No email app found.", Toast.LENGTH_SHORT).show()
            }
            true
        }
        "tel" -> {
            try {
                val intent = Intent(Intent.ACTION_DIAL, uri).apply {
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(context, "No phone app found.", Toast.LENGTH_SHORT).show()
            }
            true
        }
        else -> {
            Toast.makeText(context, "This link type can't open in the app.", Toast.LENGTH_SHORT).show()
            true
        }
    }
}

internal fun isAllowedPopupUrl(url: String): Boolean {
    if (url.equals("about:blank", ignoreCase = true)) return true
    val scheme = runCatching { Uri.parse(url).scheme }.getOrNull()?.lowercase(Locale.US).orEmpty()
    return scheme == "http" || scheme == "https"
}

internal fun handlePopupUri(context: Context, uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
    return if (scheme == "http" || scheme == "https") {
        // Load inside the popup WebView
        false
    } else {
        Toast.makeText(context, "This link type can't open in the app.", Toast.LENGTH_SHORT).show()
        true
    }
}

private val EXTENSION_MIME_FALLBACK = mapOf(
    "pdf" to "application/pdf",
    "png" to "image/png",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "gif" to "image/gif",
    "webp" to "image/webp",
    "svg" to "image/svg+xml",
    "txt" to "text/plain",
    "csv" to "text/csv",
    "json" to "application/json",
    "xml" to "application/xml",
    "html" to "text/html",
    "zip" to "application/zip",
    "doc" to "application/msword",
    "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "xls" to "application/vnd.ms-excel",
    "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "ppt" to "application/vnd.ms-powerpoint",
    "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "mp3" to "audio/mpeg",
    "wav" to "audio/wav",
    "mp4" to "video/mp4"
)

internal fun resolveAcceptedMimeTypes(acceptTypes: Array<String>?): Array<String> {
    if (acceptTypes.isNullOrEmpty()) return arrayOf("*/*")
    val resolved = linkedSetOf<String>()
    val mimeTypeMap = MimeTypeMap.getSingleton()
    for (rawEntry in acceptTypes) {
        for (rawToken in rawEntry.split(',')) {
            val token = rawToken.trim().lowercase(Locale.US)
            if (token.isEmpty()) continue
            if (token == "*/*") return arrayOf("*/*")
            if (token.startsWith('.')) {
                val ext = token.removePrefix(".")
                if (ext.isNotEmpty()) {
                    val mime = mimeTypeMap.getMimeTypeFromExtension(ext)
                        ?.lowercase(Locale.US)
                        ?: EXTENSION_MIME_FALLBACK[ext]
                    if (!mime.isNullOrBlank()) {
                        resolved.add(mime)
                    }
                }
            } else if (token.contains('/')) {
                val slashIdx = token.indexOf('/')
                val type = token.substring(0, slashIdx).trim()
                val subtype = token.substring(slashIdx + 1).trim()
                if (type.isNotEmpty() && subtype.isNotEmpty()) {
                    resolved.add("$type/$subtype")
                }
            }
        }
    }
    return if (resolved.isEmpty()) arrayOf("*/*") else resolved.toTypedArray()
}
