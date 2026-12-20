package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.ui.util.ExternalLinkOpener
import com.example.data.local.AnkiDeckMediaStore
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

const val ANKI_CARD_DISPLAY_ERROR_MESSAGE = "This card could not be displayed"
const val ANKI_CARD_MIN_HEIGHT_DP = 28
const val ANKI_CARD_MAX_HEIGHT_DP = 320
private const val ANKI_ASSET_MATHJAX_PREFIX = "/android_asset/mathjax/"
private const val ANKI_ASSET_MATHJAX_BASE_URL = "file:///android_asset/mathjax/"

object AnkiCardHtmlBuilder {

    private val imgTagPattern = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val srcQuotedPattern = Regex(
        """(\bsrc\s*=\s*)(["'])([^"']*)\2""",
        RegexOption.IGNORE_CASE
    )
    private val srcUnquotedPattern = Regex(
        """(\bsrc\s*=\s*)([^\s"'=<>`]+)""",
        RegexOption.IGNORE_CASE
    )
    private val dangerousBlockPattern = Regex(
        "<(script|iframe|object|embed|applet)\\b[^>]*>[\\s\\S]*?</\\1\\s*>",
        RegexOption.IGNORE_CASE
    )
    private val dangerousSelfClosingPattern = Regex(
        "<(script|iframe|object|embed|applet|meta|base|link)\\b[^>]*/?>",
        RegexOption.IGNORE_CASE
    )
    private val inlineEventAttrPattern = Regex(
        """\s+on[a-z]+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""",
        RegexOption.IGNORE_CASE
    )
    private val jsSchemeAttrPattern = Regex(
        """(\b(?:href|src)\s*=\s*["']?\s*)javascript:""",
        RegexOption.IGNORE_CASE
    )
    private val markdownBoldPattern = Regex("\\*\\*(.+?)\\*\\*", RegexOption.DOT_MATCHES_ALL)
    private val blockHtmlHintPattern = Regex(
        "<(?:br|div|p|table|tr|td|th|ul|ol|li|h[1-6]|blockquote|pre|hr)\\b",
        RegexOption.IGNORE_CASE
    )
    private val tableTagTokenPattern = Regex("<(/?)table\\b[^>]*>", RegexOption.IGNORE_CASE)

    fun hasLatexDelimiters(html: String): Boolean =
        html.contains("\\(") || html.contains("\\[")

    fun rewriteImgSourcesForDeckMedia(html: String, mediaDir: File?): String {
        if (html.isEmpty() || mediaDir == null) return html
        return imgTagPattern.replace(html) { imgMatch ->
            val tag = imgMatch.value
            val quotedMatch = srcQuotedPattern.find(tag)
            if (quotedMatch != null) {
                val rawSrc = quotedMatch.groupValues[3]
                val resolved = resolveLocalImgSrcUri(rawSrc, mediaDir) ?: return@replace tag
                val prefix = quotedMatch.groupValues[1]
                return@replace tag.replaceRange(
                    quotedMatch.range,
                    "$prefix\"${escapeHtmlAttr(resolved)}\""
                )
            }
            val unquotedMatch = srcUnquotedPattern.find(tag)
            if (unquotedMatch != null) {
                val rawSrc = unquotedMatch.groupValues[2]
                val resolved = resolveLocalImgSrcUri(rawSrc, mediaDir) ?: return@replace tag
                val prefix = unquotedMatch.groupValues[1]
                return@replace tag.replaceRange(
                    unquotedMatch.range,
                    "$prefix\"${escapeHtmlAttr(resolved)}\""
                )
            }
            tag
        }
    }

    private fun resolveLocalImgSrcUri(rawSrc: String, mediaDir: File): String? {
        val trimmed = rawSrc.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.US)
        if (
            lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("//") ||
            lower.startsWith("data:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("javascript:")
        ) {
            return null
        }

        val withoutQueryOrFragment = trimmed.substringBefore('#').substringBefore('?')
        val decoded = runCatching {
            URLDecoder.decode(withoutQueryOrFragment, "UTF-8")
        }.getOrDefault(withoutQueryOrFragment)

        val localFile = AnkiDeckMediaStore.resolveSafeChildFile(mediaDir, decoded)
            ?: AnkiDeckMediaStore.resolveSafeChildFile(mediaDir, withoutQueryOrFragment)
            ?: return null

        return localFile.toURI().toASCIIString()
    }

    fun sanitizeRenderHtml(rawHtml: String): String {
        val normalized = rawHtml
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        val withoutDangerousBlocks = dangerousBlockPattern.replace(normalized, "")
        val withoutDangerousTags = dangerousSelfClosingPattern.replace(withoutDangerousBlocks, "")
        val withoutInlineEvents = inlineEventAttrPattern.replace(withoutDangerousTags, "")
        val withoutJsLinks = jsSchemeAttrPattern.replace(withoutInlineEvents, "$1blocked:")
        val withLegacyBold = convertLegacyMarkdownBoldOutsideTagsAndMath(withoutJsLinks)
        return if (!blockHtmlHintPattern.containsMatchIn(withLegacyBold) && '\n' in withLegacyBold) {
            withLegacyBold.replace("\n", "<br>")
        } else {
            withLegacyBold
        }
    }

    private fun convertLegacyMarkdownBoldOutsideTagsAndMath(input: String): String {
        if (!input.contains("**")) return input
        val out = StringBuilder(input.length)
        var i = 0
        var inTag = false
        var inInlineMath = false
        var inDisplayMath = false
        while (i < input.length) {
            if (!inTag && !inInlineMath && !inDisplayMath && input.startsWith("\\(", i)) {
                inInlineMath = true
                out.append("\\(")
                i += 2
                continue
            }
            if (inInlineMath && input.startsWith("\\)", i)) {
                inInlineMath = false
                out.append("\\)")
                i += 2
                continue
            }
            if (!inTag && !inInlineMath && !inDisplayMath && input.startsWith("\\[", i)) {
                inDisplayMath = true
                out.append("\\[")
                i += 2
                continue
            }
            if (inDisplayMath && input.startsWith("\\]", i)) {
                inDisplayMath = false
                out.append("\\]")
                i += 2
                continue
            }
            val ch = input[i]
            if (!inInlineMath && !inDisplayMath) {
                if (ch == '<') {
                    inTag = true
                    out.append(ch)
                    i++
                    continue
                }
                if (ch == '>' && inTag) {
                    inTag = false
                    out.append(ch)
                    i++
                    continue
                }
                if (!inTag && input.startsWith("**", i)) {
                    val end = input.indexOf("**", startIndex = i + 2)
                    if (end > i + 2) {
                        val inner = input.substring(i + 2, end)
                        if ('\n' !in inner && !inner.contains("<")) {
                            out.append("<b>").append(inner).append("</b>")
                            i = end + 2
                            continue
                        }
                    }
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }

    fun wrapTablesForHorizontalScroll(html: String): String {
        if (!html.contains("<table", ignoreCase = true)) return html
        val out = StringBuilder(html.length + 64)
        var cursor = 0
        var depth = 0
        for (match in tableTagTokenPattern.findAll(html)) {
            val isClosing = match.groupValues[1] == "/"
            if (!isClosing) {
                if (depth == 0) {
                    out.append(html, cursor, match.range.first)
                    out.append("<div class=\"table-scroll\">")
                    cursor = match.range.first
                }
                depth++
            } else if (depth > 0) {
                depth--
                if (depth == 0) {
                    out.append(html, cursor, match.range.last + 1)
                    out.append("</div>")
                    cursor = match.range.last + 1
                }
            }
        }
        if (cursor < html.length) {
            out.append(html, cursor, html.length)
        }
        if (depth > 0) {
            out.append("</div>")
        }
        return out.toString()
    }

    fun buildFullHtmlDocument(
        rawCardHtml: String,
        mediaDir: File?,
        textColorArgb: Int,
        borderColorArgb: Int,
        headerBgArgb: Int,
        fontSizePx: Float
    ): String {
        val rewritten = rewriteImgSourcesForDeckMedia(rawCardHtml, mediaDir)
        val sanitized = sanitizeRenderHtml(rewritten)
        val wrapped = wrapTablesForHorizontalScroll(sanitized)
        val includeMathJax = hasLatexDelimiters(wrapped)

        val textColorCss = toCssRgba(textColorArgb)
        val borderColorCss = toCssRgba(borderColorArgb)
        val headerBgCss = toCssRgba(headerBgArgb)
        val safeFontPx = fontSizePx.coerceIn(10f, 44f)

        val mathJaxHead = if (includeMathJax) {
            """
            <script>
              window.MathJax = {
                loader: { load: [] },
                tex: {
                  inlineMath: [['\\(', '\\)']],
                  displayMath: [['\\[', '\\]']],
                  processEscapes: true,
                  formatError: function(jax, err) {
                    return jax.parseOptions.nodeFactory.create(
                      'node',
                      'merror',
                      [jax.parseOptions.nodeFactory.create('text', jax.latex)],
                      {'data-mjx-raw': jax.latex}
                    );
                  }
                },
                svg: {
                  fontCache: 'none'
                },
                startup: {
                  ready: function() {
                    try {
                      MathJax.startup.defaultReady();
                      MathJax.startup.promise.then(function() {
                        document.querySelectorAll('mjx-container').forEach(function(el) {
                          var errEl = el.querySelector('[data-mjx-raw], [data-mjx-error], merror');
                          var hasSvg = el.querySelector('svg');
                          if (errEl) {
                            var raw = errEl.getAttribute('data-mjx-raw') || errEl.textContent || '';
                            var span = document.createElement('span');
                            span.className = 'latex-fallback';
                            span.textContent = raw;
                            el.replaceWith(span);
                          } else if (!hasSvg && el.textContent.trim() === '') {
                            el.remove();
                          }
                        });
                        if (window.__medMasteryNotifyHeight) {
                          window.__medMasteryNotifyHeight();
                        }
                      });
                    } catch (e) {
                      if (window.__medMasteryNotifyHeight) {
                        window.__medMasteryNotifyHeight();
                      }
                    }
                  }
                }
              };
            </script>
            <script src="${ANKI_ASSET_MATHJAX_BASE_URL}tex-svg-full.js"></script>
            """.trimIndent()
        } else {
            ""
        }

        val heightReporterScript = """
            <script>
              (function() {
                var lastSent = -1;
                function measureHeight() {
                  var root = document.getElementById('card-root');
                  if (!root) {
                    return Math.ceil(document.body ? document.body.scrollHeight : 0);
                  }
                  var rect = root.getBoundingClientRect();
                  var h = Math.max(rect ? rect.height : 0, root.scrollHeight || 0);
                  return Math.ceil(h);
                }
                function notifyHeight() {
                  var h = measureHeight();
                  if (h > 0 && h !== lastSent && window.AndroidCardBridge && window.AndroidCardBridge.onContentHeight) {
                    lastSent = h;
                    window.AndroidCardBridge.onContentHeight(h);
                  }
                }
                window.__medMasteryNotifyHeight = notifyHeight;
                window.addEventListener('DOMContentLoaded', notifyHeight);
                window.addEventListener('load', notifyHeight);
                var rootEl = document.getElementById('card-root');
                if (rootEl && typeof ResizeObserver !== 'undefined') {
                  try {
                    var ro = new ResizeObserver(function() { notifyHeight(); });
                    ro.observe(rootEl);
                  } catch (e) {}
                }
                document.querySelectorAll('img').forEach(function(img) {
                  if (!img.complete) {
                    img.addEventListener('load', notifyHeight);
                    img.addEventListener('error', notifyHeight);
                  }
                });
                if (window.requestAnimationFrame) {
                  window.requestAnimationFrame(notifyHeight);
                }
                setTimeout(notifyHeight, 40);
                setTimeout(notifyHeight, 160);
              })();
            </script>
        """.trimIndent()

        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
              <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline' file:///android_asset/mathjax/; style-src 'unsafe-inline'; img-src file: data:; font-src 'none'; connect-src 'none'; frame-src 'none'; object-src 'none'; media-src 'none';">
              <style>
                html, body {
                  margin: 0;
                  padding: 0;
                  height: auto !important;
                  min-height: 0 !important;
                  background: transparent !important;
                  color: $textColorCss;
                  font-family: -apple-system, Roboto, sans-serif;
                  font-size: ${safeFontPx}px;
                  line-height: 1.45;
                  word-wrap: break-word;
                  overflow-wrap: anywhere;
                }
                #card-root {
                  display: flow-root;
                  width: 100%;
                  margin: 0;
                  padding: 0;
                }
                #card-root > :first-child {
                  margin-top: 0;
                }
                #card-root > :last-child {
                  margin-bottom: 0;
                }
                img {
                  max-width: 100%;
                  height: auto;
                  border-radius: 6px;
                  margin: 4px 0;
                  display: block;
                }
                .table-scroll {
                  width: 100%;
                  overflow-x: auto;
                  -webkit-overflow-scrolling: touch;
                  margin: 6px 0;
                }
                table {
                  border-collapse: collapse;
                  width: max-content;
                  min-width: 100%;
                  font-size: 0.94em;
                }
                th, td {
                  border: 1px solid $borderColorCss;
                  padding: 6px 8px;
                  text-align: left;
                  vertical-align: top;
                }
                th {
                  background-color: $headerBgCss;
                  font-weight: 600;
                }
                b, strong {
                  font-weight: 700;
                }
                .latex-fallback {
                  font-family: monospace;
                }
                mjx-container {
                  max-width: 100%;
                  overflow-x: auto;
                  overflow-y: hidden;
                  vertical-align: middle;
                }
                mjx-container[display="true"] {
                  display: block;
                  margin: 6px 0;
                }
              </style>
              $mathJaxHead
            </head>
            <body>
              <div id="card-root">$wrapped</div>
              $heightReporterScript
            </body>
            </html>
        """.trimIndent()
    }

    fun isAllowedWebViewRequest(url: Uri?, mediaDir: File?): Boolean {
        if (url == null) return false
        val scheme = url.scheme?.lowercase(Locale.US) ?: return false
        if (scheme == "data") return true
        if (scheme != "file") return false

        val path = url.path ?: return false
        if (path.startsWith(ANKI_ASSET_MATHJAX_PREFIX)) {
            return !path.contains("..")
        }

        if (mediaDir == null || !mediaDir.exists()) return false
        return try {
            val mediaCanonical = mediaDir.canonicalFile
            val requestedCanonical = File(path).canonicalFile
            requestedCanonical.path.startsWith(mediaCanonical.path + File.separator)
        } catch (_: Exception) {
            false
        }
    }

    private fun toCssRgba(argb: Int): String {
        val a = ((argb ushr 24) and 0xFF) / 255.0
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return String.format(Locale.US, "rgba(%d, %d, %d, %.3f)", r, g, b, a)
    }

    private fun escapeHtmlAttr(value: String): String =
        value.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}

private class CardHeightBridge(
    private val onHeightChanged: (Int) -> Unit
) {
    @JavascriptInterface
    fun onContentHeight(heightCssPx: Int) {
        if (heightCssPx > 0) {
            onHeightChanged(heightCssPx)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun AnkiHtmlCardWebView(
    html: String,
    mediaDir: File?,
    baseFontSizeSp: Float = 15f,
    minHeightDp: Int = ANKI_CARD_MIN_HEIGHT_DP,
    maxHeightDp: Int = ANKI_CARD_MAX_HEIGHT_DP,
    onCardTap: (() -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    testTag: String? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val fontSizePx = baseFontSizeSp * density.fontScale
    val textColorArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val borderColorArgb = MaterialTheme.colorScheme.outlineVariant.toArgb()
    val headerBgArgb = MaterialTheme.colorScheme.surfaceVariant.toArgb()
    val latestOnCardTap by rememberUpdatedState(onCardTap)
    val latestOnOpenUrl by rememberUpdatedState(onOpenUrl)
    val latestMediaDir by rememberUpdatedState(mediaDir)
    val safeMinHeightDp = minHeightDp.coerceAtLeast(16)
    val safeMaxHeightDp = maxHeightDp.coerceAtLeast(safeMinHeightDp)

    val builtDocResult = remember(html, mediaDir?.absolutePath, textColorArgb, borderColorArgb, headerBgArgb, fontSizePx) {
        runCatching {
            AnkiCardHtmlBuilder.buildFullHtmlDocument(
                rawCardHtml = html,
                mediaDir = mediaDir,
                textColorArgb = textColorArgb,
                borderColorArgb = borderColorArgb,
                headerBgArgb = headerBgArgb,
                fontSizePx = fontSizePx
            )
        }
    }

    var hasRenderError by remember(html, mediaDir?.absolutePath) { mutableStateOf(builtDocResult.isFailure) }
    var measuredHeightDp by remember(html, mediaDir?.absolutePath, fontSizePx) { mutableStateOf<Int?>(null) }
    var lastLoadedDocument by remember { mutableStateOf<String?>(null) }

    if (hasRenderError || builtDocResult.isFailure) {
        Text(
            text = stringResource(id = R.string.anki_card_display_error),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = modifier
                .padding(vertical = 4.dp)
                .let { if (testTag != null) it.testTag("${testTag}_error") else it }
        )
        return
    }

    val fullDocument = builtDocResult.getOrThrow()
    val clampedHeightDp = measuredHeightDp?.coerceIn(safeMinHeightDp, safeMaxHeightDp)
    val contentExceedsMax = (measuredHeightDp ?: 0) > safeMaxHeightDp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (clampedHeightDp != null) {
                    Modifier.height(clampedHeightDp.dp)
                } else {
                    Modifier.heightIn(min = safeMinHeightDp.dp, max = safeMaxHeightDp.dp)
                }
            )
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { context ->
                val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
                var downX = 0f
                var downY = 0f
                var moved = false

                runCatching {
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = true
                        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS

                        settings.apply {
                            javaScriptEnabled = true
                            blockNetworkLoads = true
                            blockNetworkImage = false
                            loadsImagesAutomatically = true
                            allowFileAccess = true
                            allowFileAccessFromFileURLs = false
                            allowUniversalAccessFromFileURLs = false
                            allowContentAccess = false
                            domStorageEnabled = false
                            databaseEnabled = false
                            textZoom = 100
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            setSupportZoom(false)
                            builtInZoomControls = false
                            displayZoomControls = false
                        }

                        addJavascriptInterface(
                            CardHeightBridge { heightCssPx ->
                                post {
                                    val safeHeight = heightCssPx.coerceIn(1, 10000)
                                    if (measuredHeightDp != safeHeight) {
                                        measuredHeightDp = safeHeight
                                    }
                                }
                            },
                            "AndroidCardBridge"
                        )

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return true
                                val scheme = uri.scheme?.lowercase(Locale.US)
                                if (scheme == "http" || scheme == "https") {
                                    val urlString = uri.toString()
                                    val customOpener = latestOnOpenUrl
                                    if (customOpener != null) {
                                        customOpener(urlString)
                                    } else {
                                        ExternalLinkOpener.open(context, urlString)
                                    }
                                    return true
                                }
                                return true
                            }

                            @Deprecated("Deprecated in Java")
                            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                if (url.isNullOrBlank()) return true
                                val uri = Uri.parse(url)
                                val scheme = uri.scheme?.lowercase(Locale.US)
                                if (scheme == "http" || scheme == "https") {
                                    val customOpener = latestOnOpenUrl
                                    if (customOpener != null) {
                                        customOpener(url)
                                    } else {
                                        ExternalLinkOpener.open(context, url)
                                    }
                                    return true
                                }
                                return true
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val uri = request?.url
                                return if (AnkiCardHtmlBuilder.isAllowedWebViewRequest(uri, latestMediaDir)) {
                                    null
                                } else {
                                    WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        403,
                                        "Blocked",
                                        emptyMap(),
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    hasRenderError = true
                                }
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    hasRenderError = true
                                }
                                return true
                            }
                        }

                        setOnTouchListener { v, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    downX = event.x
                                    downY = event.y
                                    moved = false
                                    if (v.canScrollHorizontally(-1) || v.canScrollHorizontally(1) ||
                                        v.canScrollVertically(-1) || v.canScrollVertically(1)
                                    ) {
                                        v.parent?.requestDisallowInterceptTouchEvent(true)
                                    }
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    val dx = abs(event.x - downX)
                                    val dySigned = event.y - downY
                                    val dy = abs(dySigned)
                                    if (dx > touchSlop || dy > touchSlop) {
                                        moved = true
                                    }
                                    val canScrollH = v.canScrollHorizontally(-1) || v.canScrollHorizontally(1)
                                    val canScrollVInDir = (dySigned < 0f && v.canScrollVertically(1)) ||
                                        (dySigned > 0f && v.canScrollVertically(-1))
                                    if ((dx > dy && canScrollH) || (dy >= dx && canScrollVInDir)) {
                                        v.parent?.requestDisallowInterceptTouchEvent(true)
                                    } else if (dy > touchSlop && !canScrollVInDir) {
                                        v.parent?.requestDisallowInterceptTouchEvent(false)
                                    }
                                }
                                MotionEvent.ACTION_UP -> {
                                    v.parent?.requestDisallowInterceptTouchEvent(false)
                                    val hr = (v as? WebView)?.hitTestResult
                                    val isAnchor = hr != null && (
                                        hr.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                                        hr.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                                    )
                                    if (!moved && !isAnchor) {
                                        latestOnCardTap?.invoke()
                                    }
                                }
                                MotionEvent.ACTION_CANCEL -> {
                                    v.parent?.requestDisallowInterceptTouchEvent(false)
                                }
                            }
                            false
                        }
                    }
                }.getOrElse {
                    hasRenderError = true
                    View(context)
                }
            },
            update = { view ->
                val webView = view as? WebView ?: return@AndroidView
                val targetHeightPx = clampedHeightDp?.let { (it * density.density).roundToInt().coerceAtLeast(1) }
                val desiredHeight = targetHeightPx ?: ViewGroup.LayoutParams.WRAP_CONTENT
                if (webView.layoutParams?.height != desiredHeight) {
                    webView.layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        desiredHeight
                    )
                }
                webView.isVerticalScrollBarEnabled = contentExceedsMax
                if (lastLoadedDocument != fullDocument) {
                    lastLoadedDocument = fullDocument
                    webView.scrollTo(0, 0)
                    runCatching {
                        webView.loadDataWithBaseURL(
                            ANKI_ASSET_MATHJAX_BASE_URL,
                            fullDocument,
                            "text/html",
                            "utf-8",
                            null
                        )
                    }.onFailure {
                        hasRenderError = true
                    }
                }
            }
        )
    }
}
