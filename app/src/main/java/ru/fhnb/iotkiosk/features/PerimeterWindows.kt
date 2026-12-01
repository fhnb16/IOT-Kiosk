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
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.math.abs

/** Optional edge windows for user-triggered navigation outside IOT Kiosk. */
internal object PerimeterWindows : Application.ActivityLifecycleCallbacks {
    private var context: Context? = null
    private val foreground = Collections.newSetFromMap(IdentityHashMap<Activity, Boolean>())
    private val windows = mutableListOf<View>()
    private val options = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "mode" || key == "outsideEdges" || key == "useShizuku") {
            if (key == "mode") NavigationBridge.refresh()
            refresh()
        }
    }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val overlayPermission = AppOpsManager.OnOpChangedListener { _, _ ->
        main.post { refresh() }
    }
    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) remove() else refresh()
        }
    }
    fun install(activity: Activity) {
        if (context != null) return
        val app = activity.application
        context = app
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
        !c.restrictedPanel && foreground.isEmpty() && Settings.canDrawOverlays(c) &&
        c.getSystemService(PowerManager::class.java)?.isInteractive == true &&
        c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false &&
        (PanelNavigation.connected() || NavigationBridge.available())

    fun refresh() {
        val c = context ?: return
        if (!allowed(c)) {
            remove()
            return
        }
        if (windows.isNotEmpty()) return
        runCatching {
            val visual = if (Build.VERSION.SDK_INT >= 30) {
                val display = c.getSystemService(DisplayManager::class.java)
                    ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
                c.createDisplayContext(display).createWindowContext(
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null
                )
            } else {
                c
            }
            add(visual, Gravity.LEFT or Gravity.CENTER_VERTICAL, 16, 96, true)
            add(visual, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 112, 24, false)
        }.onFailure { remove() }
    }

    private fun add(c: Context, gravity: Int, width: Int, height: Int, back: Boolean) {
        val target = View(c)
        target.contentDescription = if (back) c.words("Назад", "Back") else c.words("Домой", "Home")
        target.background = GradientDrawable().apply {
            setColor(0x60818883)
            cornerRadius = c.dp(8).toFloat()
        }
        val wm = c.getSystemService(WindowManager::class.java)
        val params = WindowManager.LayoutParams(
            c.dp(width),
            c.dp(height),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            alpha = .40f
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
        val threshold = c.dp(24)
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = event.rawX
                    y = event.rawY
                    moved = false
                }

                MotionEvent.ACTION_MOVE -> if (abs(event.rawX - x) > threshold / 2 ||
                    abs(event.rawY - y) > threshold / 2
                ) {
                    moved = true
                }

                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - x
                    val up = y - event.rawY
                    if (back) {
                        if (GestureClassifier.edge(dx, up, 1, threshold) ||
                            !moved
                        ) {
                            target.performClick()
                        }
                    } else {
                        when (
                            GestureClassifier.pill(
                                dx,
                                up,
                                event.eventTime - event.downTime,
                                moved,
                                threshold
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
