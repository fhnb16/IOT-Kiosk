package ru.fhnb.iotkiosk.web

import android.app.Activity
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

class PanelBrowser(private val activity: Activity, private val onEvent: (String) -> Unit) {
    private val state: BrowserState =
        BrowserState(activity, onEvent, ::navigate, { web?.stopLoading() }) {
            sendDomCommand(JSONObject().put("type", "sampleSensors"))
        }
    val view: View get() = state.view
    val currentUrl: String? get() = state.currentUrl
    private var web: WebView? = null
    private var startedUrl: String? = null
    private var reply: JavaScriptReplyProxy? = null
    private var customCss by mutableStateOf(false)
    private var documentScript: ScriptHandler? = null
    private var bridgeRegistered = false
    private var fullscreen: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var restoreScroll: Pair<Int, Int>? = null
    private var lastFlush = -30_000L
    private var ua: String? = null
    private var zoom = 100
    private val active: Boolean get() = state.active
    private val flushCookies = object : Runnable {
        override fun run() {
            if (web == null || !active) return
            flushIfDue()
            state.handler.postDelayed(this, COOKIE_FLUSH_INTERVAL)
        }
    }
    private val script by lazy {
        activity.assets.open("kiosk-dom/dom.js").bufferedReader().use { it.readText() }
    }

    fun load(url: String) {
        if (state.released) return
        if (!state.allowed(url)) {
            state.external(url)
            return
        }
        state.requested(url)
        navigate(url)
    }

    fun reload() {
        state.currentUrl?.let(::load)
    }

    suspend fun capturePreview(): android.graphics.Bitmap? {
        val source = web ?: return null
        if (!state.canCapturePreview() || fullscreen != null ||
            source.url != state.currentUrl
        ) {
            return null
        }
        val (w, h) = previewSize(source.width, source.height) ?: return null
        val bitmap = android.graphics.Bitmap.createBitmap(
            w,
            h,
            android.graphics.Bitmap.Config.ARGB_8888
        )
        val canvas = android.graphics.Canvas(bitmap)
        canvas.scale(w.toFloat() / source.width, h.toFloat() / source.height)
        canvas.translate(-source.scrollX.toFloat(), -source.scrollY.toFloat())
        source.draw(canvas)
        return bitmap
    }

    fun back(): Boolean {
        if (fullscreen != null) {
            exitFullscreen()
            return true
        }
        val browser = web ?: return false
        if (!browser.canGoBack()) return false
        browser.goBack()
        return true
    }

    fun setAllowedOrigins(origins: Set<String>) {
        val previous = state.webViewOrigins()
        state.setAllowedOrigins(origins)
        if (previous == state.webViewOrigins()) return
        reply = null
        web?.let(::registerDom)
        if (state.currentUrl?.let(state::allowed) == false) {
            disposeWebView()
            state.error("Origin removed from allowlist", recoverable = false)
        } else {
            reload()
        }
    }

    fun configureDom(configuration: JSONObject) {
        state.configuration = JSONObject(configuration.toString())
        web?.let(::registerDocumentScript)
        sendDomCommand(state.configForPage())
    }

    fun sendDomCommand(command: JSONObject): Boolean {
        if (!state.allowed(state.currentUrl)) return false
        val channel = reply ?: return false
        return runCatching { channel.postMessage(command.toString()) }.isSuccess
    }

    fun customStylesAvailable(): Boolean = reply != null && customCss &&
        state.allowed(state.currentUrl) && !state.isLoginPage(state.currentUrl)

    fun setAppearance(userAgent: String?, textZoom: Int, pageScale: Int = 100) {
        ua = userAgent
        zoom = textZoom.coerceIn(30, 200)
        val scaleChanged = state.pageScale != pageScale.coerceIn(30, 100)
        state.pageScale = pageScale
        web?.let(::applyAppearance)
        if (scaleChanged) {
            // The document-start script carries the configuration for the next page as well.
            web?.let(::registerDocumentScript)
            sendDomCommand(state.configForPage())
        }
    }

    fun engineVersion(): String =
        WebViewCompat.getCurrentWebViewPackage(activity)?.versionName ?: "unknown"

    fun resume(saverIntervalSec: Int? = null) {
        if (!state.setVisibility(true, saverIntervalSec)) return
        web?.apply {
            if (saverIntervalSec == null) onResume() else onPause()
            resumeTimers()
        }
        scheduleCookieFlush()
        web?.let(::registerDocumentScript)
        sendDomCommand(state.visibilityForPage())
    }

    fun pause(keepFrame: Boolean = false) {
        if (!state.setVisibility(false, keepFrame = keepFrame)) return
        web?.let(::registerDocumentScript)
        sendDomCommand(state.visibilityForPage())
        exitFullscreen()
        web?.apply {
            onPause()
            pauseTimers()
        }
        state.handler.removeCallbacks(flushCookies)
        CookieManager.getInstance().flush()
        lastFlush = SystemClock.elapsedRealtime()
    }

    fun release() {
        if (state.released) return
        pause()
        disposeWebView()
        state.release()
    }

    private fun navigate(url: String) {
        if (state.released || !state.allowed(url)) return
        reply = null
        startedUrl = url
        state.started(url)
        val browser = web ?: createWebView()
        browser.loadUrl(url)
    }

    private fun createWebView(): WebView {
        val browser = WebView(activity)
        web = browser
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
        }
        applyAppearance(browser)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false)
        browser.webViewClient = client
        browser.webChromeClient = chromeClient
        state.view.addView(browser, 0, FrameLayout.LayoutParams(-1, -1))
        registerDom(browser)
        if (active) {
            if (view.visibility != View.VISIBLE) browser.onPause()
            browser.resumeTimers()
            scheduleCookieFlush()
        } else {
            browser.onPause()
            browser.pauseTimers()
        }
        return browser
    }

    private fun applyAppearance(browser: WebView) {
        val desktop = ua == "desktop"
        val system = WebSettings.getDefaultUserAgent(activity)
        browser.settings.userAgentString = when (ua) {
            "desktop" ->
                system
                    .replace(Regex("\\([^)]*Android[^)]*\\)"), "(X11; Linux x86_64)")
                    .replace(" Mobile ", " ").replace("Version/4.0 ", "")

            // Chrome on Android tablets sends the same string without "Mobile".
            "tablet" -> system.replace(" Mobile ", " ").replace("Version/4.0 ", "")

            else -> ua
        }
        // WebView ignores the page viewport unless wide viewports are on; the page script
        // relies on it to lay the page out wider when the page scale is below 100 %.
        browser.settings.useWideViewPort = desktop || state.pageScale != 100
        browser.settings.loadWithOverviewMode = desktop
        browser.settings.textZoom = zoom
    }

    private fun registerDom(browser: WebView) {
        documentScript?.remove()
        documentScript = null
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            onEvent("WebView DOM tools unavailable. Try Gecko.")
            return
        }
        if (bridgeRegistered) WebViewCompat.removeWebMessageListener(browser, BRIDGE)
        WebViewCompat.addWebMessageListener(browser, BRIDGE, state.webViewOrigins()) {
                source,
                message,
                origin,
                top,
                proxy
            ->
            if (source !== web || !top ||
                !state.allowed(origin.toString())
            ) {
                return@addWebMessageListener
            }
            if (state.origin(startedUrl) !=
                state.origin(origin.toString())
            ) {
                return@addWebMessageListener
            }
            val payload = runCatching { message.data }.getOrNull() ?: return@addWebMessageListener
            if (payload.length > 24_576) return@addWebMessageListener
            val data =
                runCatching { JSONObject(payload) }.getOrNull() ?: return@addWebMessageListener
            if (data.optString("type") == "ready") {
                reply = proxy
                customCss = data.optBoolean("customCss")
                sendDomCommand(state.configForPage())
            } else if (data.optString("type") == "styleCapability") {
                customCss = data.optBoolean("customCss")
            } else {
                state.domEvent(data)
            }
        }
        bridgeRegistered = true
        registerDocumentScript(browser)
    }

    private fun registerDocumentScript(browser: WebView) {
        documentScript?.remove()
        documentScript = null
        if (!bridgeRegistered ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            return
        }
        val config = JSONObject.quote(state.configForPage(includeCustomStyles = false).toString())
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
        documentScript = WebViewCompat.addDocumentStartJavaScript(
            browser,
            "if(self===top){window.__kioskInitialConfig=JSON.parse($config);\n$script\n}",
            state.webViewOrigins()
        )
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val target = request.url.toString()
            if (state.allowed(target)) return false
            state.external(target)
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (view !== web) return
            reply = null
            if (!state.allowed(url)) {
                view.stopLoading()
                state.error("Navigation blocked")
                return
            }
            startedUrl = url
            state.started(url)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (view !== web || !state.allowed(url)) return
            state.committed(url)
            state.painted()
            if (bridgeRegistered && documentScript == null) {
                browserFallbackScript(view, url)
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (view === web && state.allowed(url)) state.committed(url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (view !== web || !state.allowed(url) || !sameDocument(startedUrl, url)) return
            state.finished()
            restoreScroll?.let { (x, y) -> view.scrollTo(x, y) }
            restoreScroll = null
            if (active) flushIfDue()
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            if (view === web && request.isForMainFrame &&
                sameDocument(startedUrl, request.url.toString())
            ) {
                state.error(
                    "Page unavailable (${error.errorCode})",
                    error.errorCode != ERROR_FAILED_SSL_HANDSHAKE
                )
            }
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            response: WebResourceResponse
        ) {
            if (view === web && request.isForMainFrame && response.statusCode >= 500 &&
                sameDocument(startedUrl, request.url.toString())
            ) {
                state.error("HTTP ${response.statusCode}")
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (view === web && sameDocument(startedUrl, error.url)) {
                state.error("TLS certificate rejected", recoverable = false)
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === web) {
                restoreScroll = view.scrollX to view.scrollY
                disposeWebView()
                state.rendererGone()
            }
            return true
        }
    }

    private fun sameDocument(expected: String?, url: String): Boolean =
        expected?.substringBefore('#') == url.substringBefore('#')

    private fun browserFallbackScript(browser: WebView, url: String) {
        val origin = JSONObject.quote(state.origin(url) ?: return)
        browser.evaluateJavascript(
            "if(self===top && location.origin===$origin && typeof IotKioskDom!=='undefined'){" +
                "\n$script\n}",
            null
        )
    }

    private val chromeClient = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            exitFullscreen()
            fullscreen = view
            fullscreenCallback = callback
            state.view.addView(view, FrameLayout.LayoutParams(-1, -1))
        }

        override fun onHideCustomView() = exitFullscreen()
    }

    private fun exitFullscreen() {
        fullscreen?.let(state.view::removeView)
        fullscreen = null
        val callback = fullscreenCallback
        fullscreenCallback = null
        callback?.onCustomViewHidden()
    }

    private fun disposeWebView() {
        exitFullscreen()
        val browser = web ?: return
        web = null
        reply = null
        state.handler.removeCallbacks(flushCookies)
        runCatching { documentScript?.remove() }
        documentScript = null
        if (bridgeRegistered) {
            runCatching {
                WebViewCompat.removeWebMessageListener(browser, BRIDGE)
            }
        }
        bridgeRegistered = false
        state.view.removeView(browser)
        browser.destroy()
    }

    private fun scheduleCookieFlush() {
        state.handler.removeCallbacks(flushCookies)
        if (web != null && active) state.handler.postDelayed(flushCookies, COOKIE_FLUSH_INTERVAL)
    }

    private fun flushIfDue() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFlush >= COOKIE_FLUSH_INTERVAL) {
            CookieManager.getInstance().flush()
            lastFlush = now
        }
    }

    private companion object {
        const val BRIDGE = "IotKioskDom"
        const val COOKIE_FLUSH_INTERVAL = 60_000L
    }
}
