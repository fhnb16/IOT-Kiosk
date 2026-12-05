package ru.fhnb.iotkiosk.web

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextClock
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import java.util.Locale
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.dp
import ru.fhnb.iotkiosk.features.words
import ru.fhnb.iotkiosk.savedPanelColors

internal class BrowserState(
    private val activity: Activity,
    private val onEvent: (String) -> Unit,
    private val retry: (String) -> Unit,
    private val stop: () -> Unit,
    private val sampleSensors: () -> Unit
) {
    val view = FrameLayout(activity).apply { keepScreenOn = true }
    private val palette = activity.savedPanelColors()

    /** Thin top bar: the page keeps its space while the user sees that it is loading. */
    private val progress = ProgressBar(
        ContextThemeWrapper(activity, android.R.style.Theme_Material),
        null,
        0,
        android.R.style.Widget_Material_ProgressBar_Horizontal
    ).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(palette.primary.toArgb())
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val handler = Handler(Looper.getMainLooper())

    init {
        view.addView(progress, FrameLayout.LayoutParams(-1, activity.dp(4), Gravity.TOP))
    }
    private val origins = OriginPolicy()
    private val delays = longArrayOf(1_000, 2_000, 5_000, 15_000, 60_000)
    private var retryIndex = 0
    private var pendingWork: Runnable? = null
    private var failed = false
    private var loading = false
    private var painted = false
    private var overlay: View? = null
    private val lastDomEvent = mutableMapOf<String, Long>()
    private var lastLoginOrigin: String? = null
    var configuration = JSONObject()

    /** Page layout scale, percent; the page script rewrites the viewport to apply it. */
    var pageScale = 100
        set(value) {
            field = value.coerceIn(30, 100)
        }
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
        painted = false
        retryOnNetwork = false
        show()
        schedule(30_000) {
            // Single-page apps such as Yandex Home keep fetching after the first paint, so the
            // finish event may never arrive. A page the user can already see is not an error.
            if (loading && painted) {
                loading = false
                retryIndex = 0
                show()
            } else if (loading) {
                error("Load timed out")
            }
        }
    }

    /** The engine has drawn the document's first content. */
    fun painted() {
        if (!released && loading && !failed) painted = true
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
        val retrying = recoverable && pageRetry && (retryIndex < delays.size || retryOnNetwork)
        show(reason, retrying && currentUrl != null)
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

    private var keepFrame = false

    /**
     * [keepFrame] pauses the page but leaves its last frame on screen: a translucent window such
     * as the assistant sheet covers it, and hiding the view showed an empty background behind it.
     */
    fun setVisibility(
        active: Boolean,
        saverIntervalSec: Int? = null,
        keepFrame: Boolean = false
    ): Boolean {
        val interval = if (active) saverIntervalSec?.coerceIn(10, 300) else null
        val frame = !active && keepFrame
        if (this.active == active && this.saverIntervalSec == interval) {
            if (!active && this.keepFrame != frame) {
                this.keepFrame = frame
                view.visibility = if (frame) View.VISIBLE else View.INVISIBLE
            }
            return false
        }
        this.active = active
        this.saverIntervalSec = interval
        this.keepFrame = frame
        val shown = (active && interval == null) || frame
        view.visibility = if (shown) View.VISIBLE else View.INVISIBLE
        handler.removeCallbacks(sample)
        if (interval != null) handler.postDelayed(sample, interval * 1000L)
        return true
    }

    fun visibilityForPage(): JSONObject = withVisibility(JSONObject().put("type", "visibility"))

    private fun withVisibility(data: JSONObject): JSONObject = data.put("visible", active)
        .put("saverIntervalSec", saverIntervalSec ?: JSONObject.NULL)

    fun configForPage(includeCustomStyles: Boolean = true): JSONObject {
        val config = JSONObject(configuration.toString()).put("type", "config")
            .put("pageScale", pageScale)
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

    private fun show(reason: String? = null, retrying: Boolean = false) {
        progress.visibility = if (loading && reason == null) View.VISIBLE else View.GONE
        progress.bringToFront()
        overlay?.let(view::removeView)
        overlay = null
        if (reason == null) return
        val (title, explanation) = describe(reason)
        val panel = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background.toArgb())
            val pad = activity.dp(32)
            setPadding(pad, pad, pad, pad)
            // The page below must not receive taps through the error screen.
            isClickable = true
            addView(
                TextClock(activity).apply {
                    gravity = Gravity.CENTER
                    textSize = 56f
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    setTextColor(palette.onSurface.toArgb())
                }
            )
            addView(text(title, 20f, palette.onSurface.toArgb(), top = 24, bold = true))
            addView(text(explanation, 15f, palette.onSurfaceVariant.toArgb(), top = 8))
            if (retrying) {
                addView(
                    text(
                        activity.words(
                            "Панель повторит попытку автоматически",
                            "The panel will retry automatically"
                        ),
                        13f,
                        palette.primary.toArgb(),
                        top = 12
                    )
                )
            }
            addView(
                Button(activity).apply {
                    text = activity.words("Обновить", "Reload")
                    isAllCaps = false
                    textSize = 16f
                    setTextColor(palette.onPrimary.toArgb())
                    background = GradientDrawable().apply {
                        setColor(palette.primary.toArgb())
                        cornerRadius = activity.dp(24).toFloat()
                    }
                    stateListAnimator = null
                    minHeight = activity.dp(48)
                    minimumHeight = activity.dp(48)
                    val horizontal = activity.dp(28)
                    setPadding(horizontal, 0, horizontal, 0)
                    setOnClickListener {
                        currentUrl?.let {
                            requested(it)
                            retry(it)
                        }
                    }
                },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = activity.dp(28) }
            )
            addView(text(reason, 12f, palette.outline.toArgb(), top = 16))
        }
        view.addView(panel, FrameLayout.LayoutParams(-1, -1))
        overlay = panel
    }

    private fun text(value: String, size: Float, color: Int, top: Int, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                topMargin = activity.dp(top)
            }
        }

    /** Short, actionable wording for the owner instead of the engine's diagnostic reason. */
    private fun describe(reason: String): Pair<String, String> = when {
        !online && observingNetwork -> activity.words(
            "Нет подключения к сети",
            "No network connection"
        ) to activity.words(
            "Проверьте Wi-Fi. Страницу можно обновить, когда сеть появится.",
            "Check Wi-Fi. Reload the page once the network is back."
        )

        reason == "Load timed out" -> activity.words(
            "Страница отвечает слишком долго",
            "The page is taking too long"
        ) to activity.words(
            "Сервер или сеть работают медленно. Попробуйте обновить страницу.",
            "The server or network is slow. Try reloading the page."
        )

        reason.startsWith("HTTP ") -> activity.words(
            "Сервер временно недоступен",
            "The server is temporarily unavailable"
        ) to activity.words(
            "Сайт вернул ошибку. Обычно это проходит через несколько минут.",
            "The site returned an error. It usually clears up within minutes."
        )

        reason.startsWith("TLS") -> activity.words(
            "Небезопасное соединение",
            "Insecure connection"
        ) to activity.words(
            "Сертификат сайта отклонён. Проверьте дату и время на панели.",
            "The site certificate was rejected. Check the panel date and time."
        )

        reason == "Renderer stopped" -> activity.words(
            "Страница остановилась",
            "The page stopped"
        ) to activity.words(
            "Процесс отображения был завершён системой. Обновите страницу.",
            "The system stopped the page renderer. Reload the page."
        )

        reason == "Navigation blocked" || reason.startsWith("Origin removed") -> activity.words(
            "Адрес не разрешён",
            "Address not allowed"
        ) to activity.words(
            "Добавьте сайт в закладки или сделайте его стартовым в настройках.",
            "Add the site to bookmarks or set it as the start page in settings."
        )

        else -> activity.words(
            "Не удалось открыть страницу",
            "Couldn't open the page"
        ) to activity.words(
            "Проверьте подключение к сети и обновите страницу.",
            "Check the network connection and reload the page."
        )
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
