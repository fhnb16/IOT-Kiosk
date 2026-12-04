package ru.fhnb.iotkiosk.features

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.AppOpsManager
import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.math.abs
import ru.fhnb.iotkiosk.savedPanelColors

/** Optional edge windows for user-triggered navigation outside IOT Kiosk. */
internal object PerimeterWindows : Application.ActivityLifecycleCallbacks {
    private var context: Context? = null
    private val foreground = Collections.newSetFromMap(IdentityHashMap<Activity, Boolean>())
    private val windows = mutableListOf<View>()
    private var shownActions = 0
    private var windowHost: PanelNavigation? = null
    private var profiles = emptyMap<String, AppGestureMode>()
    private var shownPackage: String? = null
    private var backArmedAt = -1L
    private val resize = Runnable {
        remove()
        refresh()
    }
    private val options = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == AppGestures.KEY) {
            context?.let { profiles = AppGestures.load(it) }
            remove()
            refresh()
        }
        if (key == "config" || key in GestureZones.keys) {
            main.removeCallbacks(resize)
            main.post(resize)
        }
        if (key == "mode" || key == "outsideEdges" || key == "useShizuku") {
            if (key == "mode" || key == "useShizuku") NavigationBridge.refresh()
            refresh()
        }
    }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val overlayPermission = AppOpsManager.OnOpChangedListener { _, _ ->
        main.post { refresh() }
    }
    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                remove()
            } else {
                NavigationBridge.refresh()
                refresh()
            }
        }
    }
    fun install(app: Application) {
        if (context != null) return
        context = app
        profiles = AppGestures.load(app)
        app.registerActivityLifecycleCallbacks(this)
        runCatching {
            app.getSystemService(
                AppOpsManager::class.java
            ).startWatchingMode(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                app.packageName,
                overlayPermission
            )
        }
        app.panelPrefs.registerOnSharedPreferenceChangeListener(options)
        app.getSharedPreferences("panel", 0).registerOnSharedPreferenceChangeListener(options)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >=
            33
        ) {
            app.registerReceiver(power, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            app.registerReceiver(power, filter)
        }
    }

    private fun allowed(c: Context) = c.panelPrefs.getBoolean("outsideEdges", false) &&
        !c.restrictedPanel && foreground.isEmpty() &&
        c.getSystemService(PowerManager::class.java)?.isInteractive == true &&
        c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false &&
        (
            PanelNavigation.connected() ||
                (Settings.canDrawOverlays(c) && NavigationBridge.available())
            )

    fun refresh() {
        val c = context ?: return
        val service = PanelNavigation.overlayService()
        val scoped =
            profiles.isNotEmpty() && c.panelPrefs.getBoolean("outsideEdges", false) &&
                !c.restrictedPanel
        service?.observePackages(scoped)
        val pkg = if (scoped) service?.foregroundPackage else null
        val hiddenForApp = scoped && (pkg == null || profiles[pkg] == AppGestureMode.HIDDEN)
        if (!allowed(c) || hiddenForApp) {
            remove()
            return
        }
        val back = AccessibilityService.GLOBAL_ACTION_BACK
        val home = AccessibilityService.GLOBAL_ACTION_HOME
        val accessibility = service != null
        val showBack = accessibility || NavigationBridge.supports(back)
        val showHome = accessibility || NavigationBridge.supports(home)
        val actions = (if (showBack) NavWire.bit(back) else 0) or
            (if (showHome) NavWire.bit(home) else 0)
        if (actions == shownActions && windowHost === service && shownPackage == pkg) return
        remove()
        if (actions == 0) return
        runCatching {
            val visual = service ?: if (Build.VERSION.SDK_INT >= 30) {
                val display = c.getSystemService(DisplayManager::class.java)
                    ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
                c.createDisplayContext(display).createWindowContext(
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null
                )
            } else {
                c
            }
            if (showBack) {
                add(
                    visual,
                    Gravity.LEFT or Gravity.CENTER_VERTICAL,
                    GestureZones.side(c.panelPrefs),
                    96,
                    true
                )
            }
            if (showHome) {
                add(
                    visual,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                    112,
                    GestureZones.bottom(c.panelPrefs, true),
                    false
                )
            }
            shownActions = actions
            windowHost = service
            shownPackage = pkg
        }.onFailure {
            android.util.Log.w("IOTKiosk", "Unable to attach navigation windows", it)
            remove()
        }
    }

    private fun add(c: Context, gravity: Int, width: Int, height: Int, back: Boolean) {
        val target = FrameLayout(c)
        val cue = GestureCue(c, compact = true)
        val stripe = View(c).apply {
            background = GradientDrawable().apply {
                setColor(c.savedPanelColors().primary.copy(alpha = .65f).toArgb())
                cornerRadius = c.dp(4).toFloat()
            }
        }
        target.addView(
            stripe,
            FrameLayout.LayoutParams(
                c.dp(if (back) 4 else 48),
                c.dp(if (back) 40 else 4),
                Gravity.CENTER
            )
        )
        target.addView(cue, FrameLayout.LayoutParams(-1, -1))
        target.contentDescription = if (back) c.words("Назад", "Back") else c.words("Домой", "Home")
        val wm = c.getSystemService(WindowManager::class.java)
        val params = WindowManager.LayoutParams(
            c.dp(width),
            c.dp(height),
            if (c is PanelNavigation) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            alpha = .75f
            title = if (back) "IOT Kiosk · Back" else "IOT Kiosk · Home"
        }
        fun dispatch(action: Int) {
            if (!allowed(c)) {
                remove()
                return
            }
            if (!PanelNavigation.action(
                    action
                )
            ) {
                c.notice("Нет доступной службы навигации", "No navigation service is available")
            }
        }
        target.setOnClickListener {
            dispatch(
                if (back) {
                    AccessibilityService.GLOBAL_ACTION_BACK
                } else {
                    AccessibilityService.GLOBAL_ACTION_HOME
                }
            )
        }
        var x = 0f
        var y = 0f
        var moved = false
        var startedAt = 0L
        val threshold = c.dp(GestureZones.distance(c.panelPrefs, true))
        val slowMs = GestureZones.slowMs(c.panelPrefs)
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startedAt = event.eventTime
                    x = event.rawX
                    y = event.rawY
                    moved = false
                    cue.begin(if (back) SwipeDirection.RIGHT else SwipeDirection.UP)
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - x
                    val dy = event.rawY - y
                    if (abs(dx) > threshold / 2 || abs(dy) > threshold / 2) moved = true
                    val direction = when {
                        back -> SwipeDirection.RIGHT
                        abs(dx) <= abs(dy) -> SwipeDirection.UP
                        dx > 0 -> SwipeDirection.RIGHT
                        else -> SwipeDirection.LEFT
                    }
                    cue.move(direction, swipeProgress(dx, dy, direction, threshold))
                }

                MotionEvent.ACTION_CANCEL -> cue.finishGesture()

                MotionEvent.ACTION_UP -> {
                    cue.finishGesture()
                    val dx = event.rawX - x
                    val up = y - event.rawY
                    if (back) {
                        val swipe = GestureClassifier.edge(dx, up, 1, threshold)
                        if (profiles[shownPackage] == AppGestureMode.DOUBLE_BACK) {
                            if (swipe && backArmedAt >= 0 &&
                                event.eventTime - backArmedAt <= 1200
                            ) {
                                backArmedAt = -1
                                target.performClick()
                            } else if (swipe) {
                                backArmedAt = event.eventTime
                                c.notice("Проведите ещё раз для возврата", "Swipe again to go back")
                            }
                        } else if (swipe || !moved) {
                            target.performClick()
                        }
                    } else {
                        when (
                            GestureClassifier.pill(
                                dx,
                                up,
                                event.eventTime - startedAt,
                                moved,
                                threshold,
                                slowMs
                            )
                        ) {
                            PillGesture.HOME, PillGesture.TAP -> target.performClick()

                            PillGesture.RECENTS -> dispatch(
                                AccessibilityService.GLOBAL_ACTION_RECENTS
                            )

                            PillGesture.NONE -> Unit
                        }
                    }
                }
            }
            true
        }
        wm.addView(target, params)
        windows.add(target)
    }

    private fun remove() {
        for (view in windows) {
            val manager = view.context.getSystemService(WindowManager::class.java)
            runCatching { manager?.removeViewImmediate(view) }
        }
        windows.clear()
        shownActions = 0
        windowHost = null
        shownPackage = null
        backArmedAt = -1
    }
    override fun onActivityResumed(activity: Activity) {
        foreground.add(activity)
        remove()
    }
    override fun onActivityPaused(activity: Activity) {
        foreground.remove(activity)
    }
    override fun onActivityStopped(activity: Activity) {
        foreground.remove(activity)
        refresh()
    }
    override fun onActivityDestroyed(activity: Activity) {
        foreground.remove(activity)
        refresh()
    }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
