package ru.fhnb.iotkiosk.web

import android.app.Activity
import android.graphics.Bitmap
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.descendants
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.ScreenLength
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError

class PanelBrowser(private val activity: Activity, private val onEvent: (String) -> Unit) {
    private val state: BrowserState =
        BrowserState(activity, onEvent, ::navigate, { session?.stop() }) {
            sendDomCommand(JSONObject().put("type", "sampleSensors"))
        }
    val view: View get() = state.view
    val currentUrl: String? get() = state.currentUrl
    private var browser: GeckoView? = null
    private var session: GeckoSession? = null
    private var runtime: GeckoRuntime? = null
    private var extension: WebExtension? = null
    private var port: WebExtension.Port? = null
    private var customCss by mutableStateOf(false)
    private var canGoBack = false
    private var fullscreen = false
    private var ua: String? = null
    private var zoom = 100
    private var scroll = 0 to 0
    private var restoreScroll: Pair<Int, Int>? = null
    private var extensionReady = false
    private var awaitingStart = false
    private var pendingDomConfig = false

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

    suspend fun capturePreview(): Bitmap? {
        val source = browser ?: return null
        val url = state.currentUrl
        if (!state.canCapturePreview() || fullscreen) return null
        val (w, h) = previewSize(source.width, source.height) ?: return null
        val surface = source.descendants.filterIsInstance<SurfaceView>().firstOrNull()
        val frame = if (surface != null && surface.holder.surface.isValid) {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            suspendCancellableCoroutine { result ->
                PixelCopy.request(surface, bitmap, { status ->
                    if (result.isActive && status == PixelCopy.SUCCESS) {
                        result.resume(bitmap)
                    } else {
                        bitmap.recycle()
                        if (result.isActive) result.resume(null)
                    }
                }, state.handler)
            }
        } else {
            source.descendants.filterIsInstance<TextureView>().firstOrNull()?.getBitmap(w, h)
        }
        return if (state.canCapturePreview() && state.currentUrl == url &&
            browser === source
        ) {
            frame
        } else {
            frame?.recycle()
            null
        }
    }

    fun back(): Boolean {
        val current = session ?: return false
        if (fullscreen) {
            current.exitFullScreen()
            return true
        }
        if (!canGoBack) return false
        current.goBack()
        return true
    }

    fun setAllowedOrigins(origins: Set<String>) {
        state.setAllowedOrigins(origins)
        if (state.currentUrl?.let(state::allowed) == false) {
            closeSession()
            state.error("Origin removed from allowlist", recoverable = false)
        }
    }

    fun configureDom(configuration: JSONObject) {
        state.configuration = JSONObject(configuration.toString())
        sendDomCommand(domConfiguration())
    }

    fun sendDomCommand(command: JSONObject): Boolean {
        val channel = port ?: return false
        if (!state.allowed(channel.sender.url) ||
            state.origin(channel.sender.url) != state.origin(state.currentUrl)
        ) {
            return false
        }
        return runCatching { channel.postMessage(command) }.isSuccess
    }

    fun customStylesAvailable(): Boolean {
        val channel = port ?: return false
        return customCss && state.allowed(channel.sender.url) &&
            state.origin(channel.sender.url) == state.origin(state.currentUrl) &&
            !state.isLoginPage(state.currentUrl)
    }

    fun setAppearance(userAgent: String?, textZoom: Int, pageScale: Int = 100) {
        ua = userAgent
        zoom = textZoom.coerceIn(30, 200)
        state.pageScale = pageScale
        session?.let(::applyIdentity)
        sendDomCommand(domConfiguration())
    }

    fun engineVersion(): String = org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION
    private fun applyIdentity(current: GeckoSession) {
        current.settings.userAgentMode =
            if (ua ==
                "desktop"
            ) {
                GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            }
        current.settings.userAgentOverride = when (ua) {
            "desktop" -> null

            // Firefox on Android tablets names itself "Tablet" instead of "Mobile".
            "tablet" -> tabletAgent()

            else -> ua
        }
    }

    private fun tabletAgent(): String {
        val major = org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION.substringBefore('.')
        val release = android.os.Build.VERSION.RELEASE
        return "Mozilla/5.0 (Android $release; Tablet; rv:$major.0) Gecko/$major.0 Firefox/$major.0"
    }

    fun resume(saverIntervalSec: Int? = null) {
        if (!state.setVisibility(true, saverIntervalSec)) return
        session?.setActive(true)
        sendDomCommand(state.visibilityForPage())
    }

    fun pause(keepFrame: Boolean = false) {
        if (!state.setVisibility(false, keepFrame = keepFrame)) {
            if (!keepFrame) session?.setActive(false)
            return
        }
        sendDomCommand(state.visibilityForPage())
        // An inactive session stops compositing, so keep it while its frame stays visible.
        if (!keepFrame) session?.setActive(false)
    }

    fun release() {
        if (state.released) return
        closeSession()
        state.release()
    }

    private fun navigate(url: String) {
        if (state.released || !state.allowed(url)) return
        awaitingStart = true
        state.started(url)
        if (session?.isOpen == true) {
            if (extensionReady) session?.loadUri(url)
        } else {
            openSession()
        }
    }

    private fun openSession() {
        val engine =
            runtime ?: GeckoRuntime.getDefault(activity.applicationContext).also { runtime = it }
        val current = GeckoSession()
        applyIdentity(current)
        current.settings.suspendMediaWhenInactive = true
        current.contentDelegate = content
        current.progressDelegate = progress
        current.navigationDelegate = navigation
        current.permissionDelegate = permissions
        current.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                if (session === current) scroll = scrollX to scrollY
            }
        }
        session = current
        val display = GeckoView(activity)
        browser = display
        state.view.addView(display, 0, FrameLayout.LayoutParams(-1, -1))
        current.open(engine)
        display.setSession(current)
        current.setActive(state.active)
        engine.webExtensionController.ensureBuiltIn(
            EXTENSION_URL,
            EXTENSION_ID
        ).accept({ installed ->
            if (session === current && !state.released) {
                extensionReady = true
                if (installed != null) {
                    extension = installed
                    current.webExtensionController.setMessageDelegate(
                        installed,
                        messages,
                        NATIVE_APP
                    )
                }
                state.currentUrl?.takeIf(state::allowed)?.let(current::loadUri)
            }
        }, {
            if (session === current && !state.released) {
                extensionReady = true
                onEvent("Gecko DOM tools unavailable")
                state.currentUrl?.takeIf(state::allowed)?.let(current::loadUri)
            }
        })
    }

    private val messages = object : WebExtension.MessageDelegate {
        override fun onConnect(newPort: WebExtension.Port) {
            val sender = newPort.sender
            if (sender.session !== session || !sender.isTopLevel ||
                sender.environmentType != WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT ||
                !state.allowed(sender.url)
            ) {
                newPort.disconnect()
                return
            }
            val previous = port
            port = newPort
            customCss = false
            previous?.disconnect()
            newPort.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, source: WebExtension.Port) {
                    if (source !== port || sender.session !== session ||
                        !state.allowed(sender.url)
                    ) {
                        return
                    }
                    val json = message as? JSONObject ?: return
                    if (json.optString("type") == "ready") {
                        customCss = json.optBoolean("customCss")
                        pendingDomConfig = !sendDomCommand(domConfiguration())
                    } else if (state.origin(sender.url) == state.origin(state.currentUrl)) {
                        if (json.optString("type") == "styleCapability") {
                            customCss = json.optBoolean("customCss")
                        } else {
                            state.domEvent(json)
                        }
                    }
                }

                override fun onDisconnect(source: WebExtension.Port) {
                    if (port === source) port = null
                }
            })
        }
    }

    private val navigation = object : GeckoSession.NavigationDelegate {
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            if (session !== this@PanelBrowser.session) return GeckoResult.deny()
            if (!state.allowed(request.uri)) {
                state.external(request.uri)
                return GeckoResult.deny()
            }
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                if (request.hasUserGesture) state.handler.post { load(request.uri) }
                return GeckoResult.deny()
            }
            return null
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            if (session === this@PanelBrowser.session) this@PanelBrowser.canGoBack = canGoBack
        }

        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean
        ) {
            if (session === this@PanelBrowser.session && url != null) {
                state.committed(url)
                if (port?.sender?.url == url && pendingDomConfig) {
                    pendingDomConfig = !sendDomCommand(domConfiguration())
                }
            }
        }

        override fun onLoadError(
            session: GeckoSession,
            uri: String?,
            error: WebRequestError
        ): GeckoResult<String>? {
            if (session === this@PanelBrowser.session) {
                state.error(
                    "Page unavailable (${error.code})",
                    error.category != WebRequestError.ERROR_CATEGORY_SECURITY
                )
            }
            return null
        }
    }

    private val progress = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            if (session !== this@PanelBrowser.session) return
            awaitingStart = false
            state.started(url)
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            if (session !== this@PanelBrowser.session || awaitingStart) return
            if (!success) {
                state.error("Page unavailable")
                return
            }
            state.finished()
            restoreScroll?.let { (x, y) ->
                session.panZoomController.scrollTo(
                    ScreenLength.fromPixels(x.toDouble()),
                    ScreenLength.fromPixels(y.toDouble())
                )
            }
            restoreScroll = null
        }
    }

    private val permissions = object : PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            permission: PermissionDelegate.ContentPermission
        ): GeckoResult<Int>? {
            if (permission.permission != PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE &&
                permission.permission != PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE
            ) {
                return super.onContentPermissionRequest(session, permission)
            }
            val allowed = session === this@PanelBrowser.session && state.allowed(permission.uri) &&
                state.origin(permission.uri) == state.origin(state.currentUrl) &&
                permission.thirdPartyOrigin.isNullOrEmpty()
            val decision =
                if (allowed) {
                    PermissionDelegate.ContentPermission.VALUE_ALLOW
                } else {
                    PermissionDelegate.ContentPermission.VALUE_DENY
                }
            return GeckoResult.fromValue(decision)
        }
    }

    private val content = object : GeckoSession.ContentDelegate {
        override fun onCrash(session: GeckoSession) = recover(session)
        override fun onKill(session: GeckoSession) = recover(session)
        override fun onFirstContentfulPaint(session: GeckoSession) {
            if (session === this@PanelBrowser.session) state.painted()
        }
        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            if (session === this@PanelBrowser.session) fullscreen = fullScreen
        }
    }

    private fun recover(current: GeckoSession) {
        if (current !== session) return
        restoreScroll = scroll
        closeSession()
        state.rendererGone()
    }

    private fun closeSession() {
        val current = session ?: return
        session = null
        extensionReady = false
        awaitingStart = false
        pendingDomConfig = false
        scroll = 0 to 0
        canGoBack = false
        fullscreen = false
        val channel = port
        port = null
        channel?.disconnect()
        extension?.let { current.webExtensionController.setMessageDelegate(it, null, NATIVE_APP) }
        extension = null
        current.contentDelegate = null
        current.progressDelegate = null
        current.navigationDelegate = null
        current.permissionDelegate = null
        current.scrollDelegate = null
        browser?.let {
            it.releaseSession()
            state.view.removeView(it)
        }
        browser = null
        if (current.isOpen) current.close()
    }

    private fun domConfiguration(): JSONObject = state.configForPage().put("zoom", zoom)

    private companion object {
        const val EXTENSION_URL = "resource://android/assets/kiosk-dom/"
        const val EXTENSION_ID = "kiosk-dom@iotkiosk.fhnb.ru"
        const val NATIVE_APP = "iotKioskDom"
    }
}
