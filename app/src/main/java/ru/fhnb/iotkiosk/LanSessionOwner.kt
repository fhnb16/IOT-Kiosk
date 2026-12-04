package ru.fhnb.iotkiosk

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import java.lang.ref.WeakReference
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Process-owned listener. Its controller resolves the current UI only when a request runs. */
internal object LanSessionOwner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private val expiry = Runnable { stop() }
    private var foreground: WeakReference<LauncherActivity>? = null
    private var session: LanSession? = null
    private var endpoint = ""
    private var deadline = 0L
    val running: Boolean get() = session != null

    fun attach(activity: LauncherActivity) {
        foreground = WeakReference(activity)
        if (deadline != 0L && SystemClock.elapsedRealtime() >= deadline) stop()
        activity.lanInfo = endpoint
    }

    fun detach(activity: LauncherActivity) {
        if (foreground?.get() === activity) foreground = null
        activity.lanInfo = ""
    }

    @Suppress("TooGenericExceptionCaught")
    fun start(context: Context, port: Int) {
        if (running) return
        val controller = LanController(
            read = { current().profile() },
            write = { current().applyLanProfile(it) },
            command = { current().runLanAction(it) },
            volume = { current().lanVolume() },
            colors = { palette(current()) },
            capture = { current().captureLanPreview() },
            available = { foreground?.get()?.lanAvailable() == true }
        )
        val server = LanSession(context.applicationContext, controller)
        session = server
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { server.open(port) }
                if (session === server) {
                    endpoint = info
                    deadline = SystemClock.elapsedRealtime() + SESSION_DURATION_MS
                    foreground?.get()?.lanInfo = info
                    main.postDelayed(expiry, SESSION_DURATION_MS)
                }
            } catch (error: CancellationException) {
                if (session === server) stop()
                throw error
            } catch (error: Exception) {
                if (session === server) {
                    stop()
                    foreground?.get()?.say(error.localizedMessage ?: error.javaClass.simpleName)
                }
            } finally {
                if (session !== server) server.close()
            }
        }
    }

    private fun palette(activity: LauncherActivity): JSONObject {
        val colors = panelColorScheme(activity, activity.options)
        fun css(color: Color) = String.format(Locale.ROOT, "#%06x", color.toArgb() and 0xffffff)
        return JSONObject().apply {
            put("mode", if (colors.background.luminance() < .5f) "dark" else "light")
            put("base", css(colors.background))
            put("surface", css(colors.surfaceContainerLow))
            put("raised", css(colors.surfaceContainerHigh))
            put("line", css(colors.outlineVariant))
            put("text", css(colors.onSurface))
            put("secondary", css(colors.onSurfaceVariant))
            put("muted", css(colors.onSurfaceVariant))
            put("accent", css(colors.primary))
            put("ink", css(colors.onPrimary))
            put("error", css(colors.error))
        }
    }

    fun stop() {
        val server = session ?: return
        session = null
        endpoint = ""
        deadline = 0L
        main.removeCallbacks(expiry)
        server.close()
        foreground?.get()?.onLanEnded()
    }

    private fun current(): LauncherActivity = foreground?.get()?.takeIf {
        it.lanAvailable()
    } ?: throw LanError("503 Service Unavailable", "panel_unavailable")

    private const val SESSION_DURATION_MS = 15 * 60_000L
}
