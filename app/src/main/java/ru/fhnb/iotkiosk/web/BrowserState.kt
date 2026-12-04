package ru.fhnb.iotkiosk.web

import android.app.Activity
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import java.util.Locale
import org.json.JSONObject

internal class BrowserState(
    private val activity: Activity,
    private val onEvent: (String) -> Unit,
    private val retry: (String) -> Unit,
    private val stop: () -> Unit,
    private val sampleSensors: () -> Unit
) {
    val view = FrameLayout(activity).apply { keepScreenOn = true }
    val handler = Handler(Looper.getMainLooper())
    private val origins = OriginPolicy()
    private val delays = longArrayOf(1_000, 2_000, 5_000, 15_000, 60_000)
    private var retryIndex = 0
    private var pendingWork: Runnable? = null
    private var failed = false
    private var loading = false
    private var overlay: View? = null
    private val lastDomEvent = mutableMapOf<String, Long>()
    private var lastLoginOrigin: String? = null
    var configuration = JSONObject()
    var currentUrl: String? = null
        private set
    var released = false
        private set

    private var online = false
    private var retryOnNetwork = false
    private val pageRetry get() = activity.getSharedPreferences(
        "panel",
        0
    ).getBoolean("pageRetry", false)
    private val connectivity = activity.getSystemService(ConnectivityManager::class.java)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            handler.post {
                if (released) return@post
                val restored = !online && validated
                online = validated
                if (restored && failed && retryOnNetwork && pageRetry) {
                    retryOnNetwork = false
                    currentUrl?.let {
                        requested(it)
                        retry(it)
                    }
                }
            }
        }

        override fun onLost(network: Network) {
            handler.post { online = false }
        }
    }
    private val observingNetwork = runCatching {
        connectivity.registerDefaultNetworkCallback(networkCallback)
    }.isSuccess

    fun origin(url: String?): String? = origins.origin(url)
    fun allowed(url: String?): Boolean = origins.allowed(url)
    fun setAllowedOrigins(origins: Set<String>) = this.origins.setAllowedOrigins(origins)
    fun webViewOrigins(): Set<String> = origins.webViewOrigins()

    fun external(url: String) {
        if (activity is ru.fhnb.iotkiosk.features.AssistantActivity) {
            onEvent("External address outside assistant session")
            return
        }
        if (activity.getSharedPreferences("panel", 0).getString("mode", "PANEL") == "KIOSK") {
            onEvent("External navigation blocked in kiosk mode")
            return
        }
        if (!origins.externalAllowed(url)) {
            onEvent("Blocked navigation")
            return
        }
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(url)
        ).addCategory(Intent.CATEGORY_BROWSABLE)
        runCatching { activity.startActivity(intent) }
            .onFailure { onEvent("External browser unavailable") }
    }

    fun requested(url: String) {
        retryIndex = 0
        started(url)
    }

    fun started(url: String) {
        if (released || !allowed(url)) return
        currentUrl = url
        failed = false
        loading = true
        retryOnNetwork = false
        show()
        schedule(30_000) {
            if (loading) error("Load timed out")
        }
    }

    fun committed(url: String) {
        if (!allowed(url)) return
        currentUrl = url
        val canonical = origin(url)
        val login = isLoginPage(url)
        if (login && lastLoginOrigin != canonical) onEvent("Login required")
        lastLoginOrigin = if (login) canonical else null
    }

    fun finished() {
        if (failed || released) return
        loading = false
        cancelWork()
        retryIndex = 0
        show()
    }

    fun error(reason: String, recoverable: Boolean = true, crashed: Boolean = false) {
        if (released || failed) return
        failed = true
        loading = false
        retryOnNetwork = recoverable && !online
        cancelWork()
        stop()
        onEvent(reason)
        show(reason)
        val url = currentUrl ?: return
        if (recoverable && pageRetry && retryIndex < delays.size) {
            val delay = if (crashed && retryIndex == 0) 0 else delays[retryIndex]
            retryIndex++
            schedule(delay) { if (pageRetry) retry(url) }
        }
    }

    fun rendererGone() {
        failed = false
        error("Renderer stopped", crashed = true)
    }

    var active = true
        private set
    private var saverIntervalSec: Int? = null
    private val sample = object : Runnable {
        override fun run() {
            val seconds = saverIntervalSec ?: return
            if (released) return
            sampleSensors()
            handler.postDelayed(this, seconds * 1000L)
        }
    }

    fun setVisibility(active: Boolean, saverIntervalSec: Int? = null): Boolean {
        val interval = if (active) saverIntervalSec?.coerceIn(10, 300) else null
        if (this.active == active && this.saverIntervalSec == interval) return false
        this.active = active
        this.saverIntervalSec = interval
        view.visibility = if (active && interval == null) View.VISIBLE else View.INVISIBLE
        handler.removeCallbacks(sample)
        if (interval != null) handler.postDelayed(sample, interval * 1000L)
        return true
    }

    fun visibilityForPage(): JSONObject = withVisibility(JSONObject().put("type", "visibility"))

    private fun withVisibility(data: JSONObject): JSONObject = data.put("visible", active)
        .put("saverIntervalSec", saverIntervalSec ?: JSONObject.NULL)

    fun configForPage(includeCustomStyles: Boolean = true): JSONObject {
        val config = JSONObject(configuration.toString()).put("type", "config")
        val styles = config.remove("customStyles") as? JSONObject
        val exact = origin(currentUrl)
        if (includeCustomStyles && exact != null && !isLoginPage(currentUrl)) {
            styles?.optJSONObject(exact)?.let {
                config.put("customStyles", JSONObject().put(exact, it))
            }
        }
        return withVisibility(config)
    }

    fun domEvent(data: JSONObject) {
        if (isLoginPage(currentUrl)) return
        val type = data.optString("type")
        if (type !in setOf("selection", "rules", "bindings", "tree", "rollback", "styleRejected")) {
            return
        }
        val payload = data.toString()
        val now = SystemClock.elapsedRealtime()
        if (payload.length <= 24_576 && now - (lastDomEvent[type] ?: -80) >= 80) {
            lastDomEvent[type] = now
            onEvent(payload)
        }
    }

    fun isLoginPage(url: String?): Boolean {
        if (url == null) return false
        val parsed = Uri.parse(url)
        val host = parsed.host.orEmpty().lowercase(Locale.ROOT)
        return host.substringBefore('.') in loginHosts ||
            parsed.pathSegments.any { it.lowercase(Locale.ROOT) in loginPaths }
    }

    fun canCapturePreview() = active && !released && !loading && !failed &&
        allowed(currentUrl) && !isLoginPage(currentUrl) && view.isShown && view.isAttachedToWindow

    fun release() {
        released = true
        handler.removeCallbacks(sample)
        cancelWork()
        if (observingNetwork) {
            runCatching {
                connectivity.unregisterNetworkCallback(networkCallback)
            }
        }
        view.removeAllViews()
    }

    private fun schedule(delay: Long, work: () -> Unit) {
        cancelWork()
        pendingWork = Runnable {
            pendingWork = null
            if (!released) work()
        }.also { handler.postDelayed(it, delay) }
    }

    private fun cancelWork() {
        pendingWork?.let(handler::removeCallbacks)
        pendingWork = null
    }

    private fun show(reason: String? = null) {
        overlay?.let(view::removeView)
        overlay = null
        if (reason == null) return
        val panel = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xff17191e.toInt())
            addView(
                TextClock(activity).apply {
                    textSize = 32f
                    setTextColor(-1)
                }
            )
            addView(
                TextView(activity).apply {
                    text = reason
                    setTextColor(-1)
                }
            )
            addView(
                Button(activity).apply {
                    text = if (Locale.getDefault().language == "ru") "Обновить" else "Reload"
                    setOnClickListener {
                        currentUrl?.let {
                            requested(it)
                            retry(it)
                        }
                    }
                }
            )
        }
        view.addView(panel, FrameLayout.LayoutParams(-1, -1))
        overlay = panel
    }

    private companion object {
        val loginHosts = setOf("auth", "accounts", "login", "passport", "sso")
        val loginPaths =
            loginHosts +
                setOf(
                    "oauth",
                    "oauth2",
                    "signin",
                    "sign-in",
                    "otp",
                    "mfa",
                    "password",
                    "authorize",
                    "challenge"
                )
    }
}
