package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import org.json.JSONTokener
import java.util.Locale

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

    var currentUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val popupWebViews = remember(initialUrl) { mutableStateListOf<WebView>() }
    var showNoBrowserSignInBanner by remember(initialUrl) { mutableStateOf(false) }
    var hasMainFrameError by remember(initialUrl) { mutableStateOf(false) }
    var showLoadErrorBanner by remember(initialUrl) { mutableStateOf(false) }
    var loadErrorUrl by remember(initialUrl) { mutableStateOf<String?>(null) }

    val fallbackController = remember(initialUrl) {
        InAppBrowserFallbackController(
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
                loadErrorUrl = targetUrl
                showLoadErrorBanner = targetUrl != null
            },
            onShowSignInOpenedToast = {
                Toast.makeText(
                    context,
                    "Opened sign-in in your browser.",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onShowNoBrowserSignInBanner = { show ->
                showNoBrowserSignInBanner = show
            }
        )
    }

    val isHttp = remember(currentUrl) {
        currentUrl.startsWith("http://", ignoreCase = true)
    }

    val displayHost = remember(currentUrl) {
        runCatching { Uri.parse(currentUrl).host }.getOrNull().orEmpty()
    }

    val closePopup: (WebView) -> Unit = { target ->
        if (popupWebViews.remove(target)) {
            (target.parent as? ViewGroup)?.removeView(target)
            target.stopLoading()
            target.destroy()
            if (popupWebViews.isEmpty()) {
                val mainUrl = webViewRef?.url
                if (!mainUrl.isNullOrBlank()) {
                    currentUrl = mainUrl
                }
                val mainTitle = webViewRef?.title
                pageTitle = if (!mainTitle.isNullOrBlank() && mainTitle != currentUrl) {
                    mainTitle
                } else {
                    ""
                }
                isLoading = false
            }
        }
    }

    val handleBack: () -> Unit = {
        val activePopup = popupWebViews.lastOrNull()
        if (activePopup != null) {
            if (activePopup.canGoBack()) {
                activePopup.goBack()
            } else {
                closePopup(activePopup)
            }
        } else if (webViewRef?.canGoBack() == true) {
            hasMainFrameError = false
            showNoBrowserSignInBanner = false
            fallbackController.resetForNewNavigation()
            webViewRef?.goBack()
        } else {
            onClose()
        }
    }

    fun configureWebView(target: WebView, ctx: Context, isPopup: Boolean) {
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

            // Allow popup windows to open in an in-app child WebView layer
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true

            // Route downloads to DownloadManager
            setDownloadListener { url, _, contentDisposition, mimetype, _ ->
                if (!isPopup) {
                    fallbackController.markDownloadUrl(url)
                }
                enqueueDownload(ctx, url, contentDisposition, mimetype)
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (!isPopup || view == popupWebViews.lastOrNull()) {
                        progress = newProgress
                        isLoading = newProgress < 100
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank() && (!isPopup || view == popupWebViews.lastOrNull())) {
                        pageTitle = title
                    }
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val popupWebView = WebView(ctx)
                    configureWebView(popupWebView, ctx, isPopup = true)
                    popupWebViews.add(popupWebView)
                    transport.webView = popupWebView
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onCloseWindow(window: WebView?) {
                    if (window != null) {
                        closePopup(window)
                    }
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (isPopup) {
                        if (!url.isNullOrBlank() && !isAllowedPopupUrl(url)) {
                            view?.stopLoading()
                            Toast.makeText(ctx, "This link type can't open in the app.", Toast.LENGTH_SHORT).show()
                            if (view != null) {
                                closePopup(view)
                            }
                            return
                        }
                        if (!url.isNullOrBlank() && view == popupWebViews.lastOrNull()) {
                            currentUrl = url
                            isLoading = true
                        }
                        return
                    }
                    if (!url.isNullOrBlank()) {
                        currentUrl = url
                    }
                    showNoBrowserSignInBanner = false
                    isLoading = true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (isPopup) {
                        if (view == popupWebViews.lastOrNull()) {
                            if (!url.isNullOrBlank()) {
                                currentUrl = url
                            }
                            isLoading = false
                            val t = view?.title
                            if (!t.isNullOrBlank() && t != currentUrl) {
                                pageTitle = t
                            }
                        }
                        // Popups never trigger the default browser sign-in fallback.
                        return
                    }
                    val resolvedUrl = if (!url.isNullOrBlank()) {
                        currentUrl = url
                        url
                    } else {
                        currentUrl
                    }
                    isLoading = false
                    val t = view?.title
                    if (!t.isNullOrBlank() && t != resolvedUrl) {
                        pageTitle = t
                    }
                    if (!hasMainFrameError) {
                        fallbackController.onPageFinishedCheckGoogleSignInBlock(
                            url = resolvedUrl,
                            pageText = pageTitle,
                            isErrorPage = hasMainFrameError
                        )
                        view?.evaluateJavascript(
                            "(function() { return document.body ? document.body.innerText : ''; })()"
                        ) { res ->
                            if (!hasMainFrameError && currentUrl == resolvedUrl) {
                                val bodyText = decodeJsStringResult(res)
                                val combinedText = if (pageTitle.isNotBlank()) {
                                    "$pageTitle\n$bodyText"
                                } else {
                                    bodyText
                                }
                                fallbackController.onPageFinishedCheckGoogleSignInBlock(
                                    url = resolvedUrl,
                                    pageText = combinedText,
                                    isErrorPage = hasMainFrameError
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
                    val failingUrl = request?.url?.toString() ?: view?.url ?: currentUrl
                    val code = error?.errorCode ?: WebViewClient.ERROR_UNKNOWN
                    if (isMain && !isCancelledLoadError(code, error?.description)) {
                        hasMainFrameError = true
                        showNoBrowserSignInBanner = false
                    }
                    fallbackController.onReceivedError(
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
                        hasMainFrameError = true
                        showNoBrowserSignInBanner = false
                    }
                    fallbackController.onReceivedError(
                        isForMainFrame = true,
                        errorCode = errorCode,
                        description = description,
                        failingUrl = failingUrl ?: currentUrl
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
                    val failingUrl = request?.url?.toString() ?: view?.url ?: currentUrl
                    if (isMain && statusCode >= 400) {
                        hasMainFrameError = true
                        showNoBrowserSignInBanner = false
                    }
                    fallbackController.onReceivedHttpError(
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
                        fallbackController.markDownloadUrl(urlStr)
                        enqueueDownload(ctx, urlStr)
                        return true
                    }
                    val handled = handleInAppBrowserUri(ctx, reqUri)
                    if (!handled && request?.isRedirect == false) {
                        hasMainFrameError = false
                        showNoBrowserSignInBanner = false
                        fallbackController.resetForNewNavigation()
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
                        fallbackController.markDownloadUrl(urlString)
                        enqueueDownload(ctx, urlString)
                        return true
                    }
                    val handled = handleInAppBrowserUri(ctx, reqUri)
                    if (!handled) {
                        hasMainFrameError = false
                        showNoBrowserSignInBanner = false
                        fallbackController.resetForNewNavigation()
                    }
                    return handled
                }
            }
        }
    }

    // Back goes through popup/WebView history before closing
    BackHandler(enabled = true, onBack = handleBack)

    DisposableEffect(Unit) {
        onDispose {
            popupWebViews.toList().forEach { popup ->
                (popup.parent as? ViewGroup)?.removeView(popup)
                popup.stopLoading()
                popup.destroy()
            }
            popupWebViews.clear()
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .testTag("in_app_browser_screen")
    ) {
        // Top bar (back, page title, close)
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
                        text = if (pageTitle.isNotBlank()) pageTitle else (displayHost.ifBlank { currentUrl }),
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

                IconButton(
                    onClick = onClose,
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
        if (!hasMainFrameError && !showLoadErrorBanner && showNoBrowserSignInBanner) {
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
                            val uri = Uri.parse(currentUrl)
                            if (latestLaunchBrowserFallback(context, uri)) {
                                Toast.makeText(
                                    context,
                                    "Opened sign-in in your browser.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                showNoBrowserSignInBanner = false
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
        if (showLoadErrorBanner) {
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
                                val target = loadErrorUrl?.takeIf { it.isNotBlank() } ?: currentUrl
                                hasMainFrameError = false
                                showNoBrowserSignInBanner = false
                                fallbackController.resetForNewNavigation()
                                isLoading = true
                                if (webViewRef?.url == target) {
                                    webViewRef?.reload()
                                } else {
                                    webViewRef?.loadUrl(target)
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
                                val target = loadErrorUrl?.takeIf { it.isNotBlank() } ?: currentUrl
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

        // Full-screen WebView with optional full-screen popup child layer(s)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        configureWebView(this, ctx, isPopup = false)
                        loadUrl(initialUrl)
                        webViewRef = this
                    }
                },
                update = { wv ->
                    webViewRef = wv
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("in_app_browser_webview")
            )

            popupWebViews.forEach { popup ->
                key(popup) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .testTag("in_app_browser_popup_layer")
                    ) {
                        AndroidView(
                            factory = { popup },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("in_app_browser_popup_webview")
                        )
                    }
                }
            }
        }
    }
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
