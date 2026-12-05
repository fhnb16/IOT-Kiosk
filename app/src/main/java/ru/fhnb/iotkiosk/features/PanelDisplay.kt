package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import java.time.Duration
import java.time.ZonedDateTime

class PanelDisplay(
    private val activity: Activity,
    private val onCovered: (Boolean) -> Unit = {
    }
) : SensorEventListener {
    private val host: FrameLayout get() = activity.findViewById(android.R.id.content)
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = activity.panelPrefs
    private val sensors = activity.getSystemService(SensorManager::class.java)
    private val light = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val proximity = sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private var cover: View? = null
    internal val sensorInterval: Int?
        get() = if (cover is SaverView &&
            prefs.getBoolean(SaverBlock.ROOMS.field("visible"), true)
        ) {
            prefs.getInt("saverSensorSec", 10).coerceIn(10, 300)
        } else {
            null
        }

    internal fun onReadingsChanged() {
        (cover as? SaverView)?.refreshReadings()
    }
    private var dimBeforeCover = -1f
    private var beforeSchedule: Float? = null
    private var brightnessPlan: BrightnessPlan? = null
    private var shiftContent = false
    private var shifted: View? = null
    private var unshiftedLayout: FrameLayout.LayoutParams? = null
    private var sleep = false
    private var resumed = false
    private var editing = false
    private var manualNight = false
    private var night = false
    private var until = 0L
    private var lightArmed = false
    private var proximityArmed = false
    private var lastTouch = 0L
    private var autoMinutes = 0
    private var transientSeconds = 30
    private var idleBlack = false
    private val timers = Runnable { schedule() }
    private val reload = Runnable {
        readConfig()
        schedule()
    }
    private val preferenceChanges = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in scheduleKeys && resumed && !editing) {
            handler.removeCallbacks(reload)
            handler.post(reload)
        }
    }
    private val scheduleKeys =
        setOf(
            "night", "start", "end", "days", "idle", "wakeSeconds", "idleBlack", "brightnessPlan",
            "dayAt", "dayPct", "eveningAt", "eveningPct",
            "nightLightAt", "nightLightPct", "shiftContent"
        )
    private val clockChange = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = schedule()
    }
    private val photos = PhotoSelection(activity)
    var tiles: () -> List<DisplayTile> = { emptyList() }
    var onTile: (DisplayTile) -> Unit = {}
    private val editor = FeatureSettings(
        activity,
        photos,
        { tiles() },
        onChange = {
            readConfig()
            schedule()
        }
    )

    init {
        NavigationBridge.install(activity)
    }

    fun resume() {
        if (resumed) return
        resumed = true
        NavigationBridge.refresh()
        prefs.registerOnSharedPreferenceChangeListener(preferenceChanges)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >=
            33
        ) {
            activity.registerReceiver(clockChange, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            activity.registerReceiver(clockChange, filter)
        }
        readConfig()
        lastTouch = SystemClock.uptimeMillis()
        schedule()
    }

    private fun readConfig() {
        autoMinutes = prefs.getInt("idle", 5).coerceIn(0, 240)
        transientSeconds = prefs.getInt("wakeSeconds", 30).coerceIn(5, 600)
        idleBlack = prefs.getBoolean("idleBlack", false)
        brightnessPlan = BrightnessPlan.read(prefs)
        shiftContent = prefs.getBoolean("shiftContent", false)
    }
    fun interaction() {
        if (!resumed || editing || cover != null) return
        lastTouch = SystemClock.uptimeMillis()
        if (until != 0L) until = lastTouch + transientSeconds * 1000L
        // An existing deadline rechecks the most recent interaction, including long interactions.
    }

    private fun schedule() {
        handler.removeCallbacks(timers)
        if (!resumed || editing ||
            activity.getSharedPreferences("panel", 0).getString("mode", "PANEL") == "SAFEMODE"
        ) {
            return
        }
        val wall = ZonedDateTime.now()
        val now = SystemClock.uptimeMillis()
        val (active, boundary) = NightSchedule.read(prefs).state(wall)
        if (!active && night) {
            until = 0L
            if (sleep && !manualNight) uncover()
            lastTouch = now
        }
        night = active
        var next =
            boundary?.let { now + Duration.between(wall, it).toMillis().coerceAtLeast(1) }
                ?: Long.MAX_VALUE
        if (night || manualNight) {
            if (until <= now) {
                coverScreen(true)
            } else {
                next = minOf(next, until)
            }
        } else if (autoMinutes > 0 && cover == null) {
            val idleDeadline = lastTouch + autoMinutes * 60_000L
            if (now >= idleDeadline) coverScreen(idleBlack) else next = minOf(next, idleDeadline)
        }
        if (cover == null) {
            val light = brightnessPlan?.state(wall)
            if (light == null) {
                restoreDaylight()
            } else {
                if (beforeSchedule ==
                    null
                ) {
                    beforeSchedule = activity.window.attributes.screenBrightness
                }
                setBrightness(light.first / 100f)
                next =
                    minOf(
                        next,
                        now + Duration.between(wall, light.second).toMillis().coerceAtLeast(1)
                    )
            }
            if (shiftContent) {
                val stamp = System.currentTimeMillis()
                host.getChildAt(0)?.let {
                    if (shifted !== it) {
                        clearShift()
                        val initial = it.layoutParams as FrameLayout.LayoutParams
                        unshiftedLayout = initial
                        // Keep two physical pixels of content outside each edge for the burn-in shift.
                        it.layoutParams = FrameLayout.LayoutParams(initial).apply {
                            setMargins(
                                leftMargin - 2,
                                topMargin - 2,
                                rightMargin - 2,
                                bottomMargin - 2
                            )
                        }
                        shifted = it
                    }
                    when ((stamp / 60_000L % 4).toInt()) {
                        0 -> {
                            it.translationX = 2f
                            it.translationY = 0f
                        }

                        1 -> {
                            it.translationX = 0f
                            it.translationY = 2f
                        }

                        2 -> {
                            it.translationX = -2f
                            it.translationY = 0f
                        }

                        else -> {
                            it.translationX = 0f
                            it.translationY = -2f
                        }
                    }
                }
                next = minOf(next, now + 60_000L - stamp % 60_000L)
            } else {
                clearShift()
            }
        }
        if (next != Long.MAX_VALUE) handler.postAtTime(timers, next)
    }

    private fun setBrightness(value: Float) {
        val settings = activity.window.attributes
        if (settings.screenBrightness != value) {
            settings.screenBrightness = value
            activity.window.attributes = settings
        }
    }

    private fun restoreDaylight() {
        beforeSchedule?.let(::setBrightness)
        beforeSchedule = null
    }

    private fun clearShift() {
        shifted?.let {
            it.translationX = 0f
            it.translationY = 0f
            unshiftedLayout?.let { original -> it.layoutParams = original }
        }
        shifted = null
        unshiftedLayout = null
    }

    fun pause() {
        if (!resumed) return
        resumed = false
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceChanges)
        handler.removeCallbacks(reload)
        activity.unregisterReceiver(clockChange)
        handler.removeCallbacks(timers)
        uncover()
        restoreDaylight()
        clearShift()
    }

    fun release() {
        pause()
        photos.release()
    }

    fun black() {
        if (!resumed) return
        manualNight = true
        until = 0L
        coverScreen(true)
        schedule()
    }
    fun saver() {
        if (!resumed) return
        manualNight = false
        coverScreen(false)
    }

    @Composable fun SettingsContent(section: String) {
        if (activity.restrictedPanel) return
        DisposableEffect(this) {
            editing = true
            uncover()
            manualNight = false
            clearShift()
            handler.removeCallbacks(timers)
            onDispose {
                editing = false
                lastTouch = SystemClock.uptimeMillis()
                schedule()
            }
        }
        editor.Content(section)
    }

    /** [settleMs] lets a closing overlay (the drawer) leave the screen before the snapshot. */
    fun assistant(settleMs: Long = 0) {
        if (activity.restrictedPanel) return
        if (prefs.getString("assistMode", "modal") != "modal") {
            activity.startActivity(AssistantActivity.intentFrom(activity))
            return
        }
        AssistantBackdrop.capture(activity, settleMs) {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.startActivity(AssistantActivity.intentFrom(activity))
                // The sheet animates itself; the system fade would flash the page first.
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
        }
    }

    fun back(): Boolean {
        if (cover == null) return false
        manualNight = false
        wake()
        return true
    }

    private fun wake() {
        val wasBlack = sleep
        uncover()
        val now = SystemClock.uptimeMillis()
        lastTouch = now
        if (wasBlack && (night || manualNight)) until = now + transientSeconds * 1000L
        schedule()
    }

    private fun coverScreen(black: Boolean) {
        if (cover != null && sleep == black) return
        uncover()
        clearShift()
        sleep = black
        dimBeforeCover = activity.window.attributes.screenBrightness
        val content = if (black) {
            View(activity).apply {
                setBackgroundColor(Color.BLACK)
                contentDescription =
                    activity.words("Разбудить", "Wake panel")
            }
        } else {
            SaverView(activity, tiles, { tile ->
                wake()
                onTile(tile)
            })
        }
        content.isFocusable = true
        content.setOnClickListener { wake() }
        content.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        host.addView(content, ViewGroup.LayoutParams(-1, -1))
        cover = content
        onCovered(true)
        if (black) {
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = 0f }
            lightArmed = false
            proximityArmed = false
            if (light != null && prefs.getBoolean("lightWake", false)) {
                sensors?.registerListener(this, light, SensorManager.SENSOR_DELAY_NORMAL, 500_000)
            }
            if (proximity != null && prefs.getBoolean("proximityWake", false)) {
                sensors?.registerListener(
                    this,
                    proximity,
                    SensorManager.SENSOR_DELAY_NORMAL,
                    500_000
                )
            }
        }
    }

    private fun uncover() {
        val previous = cover ?: return
        cover = null
        sensors?.unregisterListener(this)
        if (sleep) {
            activity.window.attributes =
                activity.window.attributes.apply { screenBrightness = dimBeforeCover }
        }
        (previous.parent as? ViewGroup)?.removeView(previous)
        sleep = false
        onCovered(false)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onSensorChanged(event: SensorEvent) {
        if (!sleep || cover == null) return
        val value = event.values.firstOrNull() ?: return
        when (event.sensor.type) {
            Sensor.TYPE_LIGHT -> {
                val lux = prefs.getInt("lightLux", 50).coerceAtLeast(2)
                if (value < lux * .7f) lightArmed = true
                if (value > lux && lightArmed) wake()
            }

            Sensor.TYPE_PROXIMITY -> {
                val threshold = minOf(5f, event.sensor.maximumRange)
                if (value >= threshold) {
                    proximityArmed = true
                } else if (proximityArmed) {
                    wake()
                }
            }
        }
    }
}
