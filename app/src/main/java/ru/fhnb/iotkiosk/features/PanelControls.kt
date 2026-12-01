package ru.fhnb.iotkiosk.features

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/** Attach above the browser in the same FrameLayout. Empty space does not accept events. */
class PanelControls(
    private val activity: Activity,
    private val onDrawer: () -> Unit,
    private val onBack: () -> Unit,
    private val onHome: () -> Unit,
    private val onAssistant: () -> Unit,
    private val onBlack: () -> Unit
) {
    val view = FrameLayout(activity)
    private val prefs = activity.panelPrefs
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private val threshold = activity.dp(30)

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = activity.dp(64).toFloat()
        setStroke(activity.dp(1), Color.argb(110, 30, 30, 30))
    }

    private fun global(action: Int) {
        if (!PanelNavigation.action(action)) {
            activity.notice(
                "Включите службу навигации IOT Kiosk в настройках специальных возможностей",
                "Enable IOT Kiosk navigation in Accessibility settings"
            )
        }
    }

    init {
        view.isClickable = false
        buildZones()
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                prefs.registerOnSharedPreferenceChangeListener(preferenceChanges)
            }
            override fun onViewDetachedFromWindow(v: View) {
                prefs.unregisterOnSharedPreferenceChangeListener(preferenceChanges)
            }
        })
    }
    private val preferenceChanges = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "drop" || key == "pill" || key == "edges" || key == "dropSize") buildZones()
    }
    private fun buildZones() {
        view.removeAllViews()
        if (prefs.getBoolean("edges", true)) {
            edge(Gravity.LEFT, true, 1, onBack)
            edge(Gravity.RIGHT, true, -1, onDrawer)
            edge(Gravity.TOP, false, 1) { global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
        }
        if (prefs.getBoolean("pill", true)) pill()
        if (prefs.getBoolean("drop", true)) droplet()
    }

    private fun edge(gravity: Int, horizontal: Boolean, sign: Int, action: () -> Unit) {
        // Keep corner buttons and the IME accessible.
        val zone = View(activity)
        val params = if (horizontal) {
            FrameLayout.LayoutParams(
                activity.dp(14),
                activity.dp(106),
                gravity or Gravity.CENTER_VERTICAL
            )
        } else {
            FrameLayout.LayoutParams(
                activity.dp(108),
                activity.dp(14),
                gravity or Gravity.CENTER_HORIZONTAL
            )
        }
        var x = 0f
        var y = 0f
        var fingers = 1
        zone.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = e.rawX
                    y = e.rawY
                    fingers = 1
                }

                MotionEvent.ACTION_POINTER_DOWN -> fingers = e.pointerCount

                MotionEvent.ACTION_UP -> {
                    val primary = if (horizontal) e.rawX - x else e.rawY - y
                    val side = if (horizontal) e.rawY - y else e.rawX - x
                    if (GestureClassifier.edge(primary, side, sign, threshold)) {
                        if (gravity == Gravity.TOP &&
                            fingers > 1
                        ) {
                            global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                        } else {
                            action()
                        }
                    }
                }
            }
            true
        }
        zone.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        view.addView(zone, params)
    }

    private fun pill() {
        val zone = FrameLayout(activity)
        zone.contentDescription = activity.words("Панель навигации", "Navigation bar")
        zone.setOnClickListener { onDrawer() }
        zone.setOnLongClickListener {
            onAssistant()
            true
        }
        val stripe = View(activity).apply { background = rounded(Color.argb(198, 238, 241, 245)) }
        zone.addView(
            stripe,
            FrameLayout.LayoutParams(activity.dp(104), activity.dp(4), Gravity.CENTER)
        )
        var x = 0f
        var y = 0f
        var held = false
        var moved = false
        var lastTap = 0L
        val hold = Runnable {
            held = true
            zone.performLongClick()
        }
        val single = Runnable {
            lastTap = 0
            zone.performClick()
        }
        zone.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = e.rawX
                    y = e.rawY
                    held = false
                    moved = false
                    zone.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }

                MotionEvent.ACTION_MOVE -> if (abs(e.rawX - x) > slop || abs(e.rawY - y) > slop) {
                    moved = true
                    zone.removeCallbacks(hold)
                }

                MotionEvent.ACTION_UP -> {
                    zone.removeCallbacks(hold)
                    if (!held) {
                        val dx = e.rawX - x
                        val dy = y - e.rawY
                        when (
                            GestureClassifier.pill(
                                dx,
                                dy,
                                e.eventTime - e.downTime,
                                moved,
                                threshold
                            )
                        ) {
                            PillGesture.HOME -> onHome()

                            PillGesture.RECENTS -> global(
                                AccessibilityService.GLOBAL_ACTION_RECENTS
                            )

                            PillGesture.NONE -> Unit

                            PillGesture.TAP -> {
                                if (lastTap != 0L &&
                                    e.eventTime - lastTap <= ViewConfiguration.getDoubleTapTimeout()
                                ) {
                                    zone.removeCallbacks(single)
                                    lastTap = 0
                                    onBlack()
                                } else {
                                    lastTap = e.eventTime
                                    zone.postDelayed(
                                        single,
                                        ViewConfiguration.getDoubleTapTimeout().toLong()
                                    )
                                }
                            }
                        }
                    }
                }

                MotionEvent.ACTION_CANCEL -> zone.removeCallbacks(hold)
            }
            true
        }
        zone.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.removeCallbacks(hold)
                v.removeCallbacks(single)
            }
        })
        view.addView(
            zone,
            FrameLayout.LayoutParams(
                activity.dp(128),
                activity.dp(26),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )
    }

    private fun droplet() {
        val size = activity.dp(prefs.getInt("dropSize", 40).coerceIn(24, 56))
        val dot = View(activity).apply {
            background = rounded(Color.WHITE)
            contentDescription = activity.words("Открыть шторку", "Open drawer")
            alpha = 0.30f
            setOnClickListener { onDrawer() }
            setOnLongClickListener {
                onAssistant()
                true
            }
        }
        var sideRight = prefs.getBoolean("dropRight", true)
        var fraction = prefs.getFloat("dropY", 0.62f).coerceIn(0f, 1f)
        fun snap() {
            dot.x = if (sideRight) (view.width - size).coerceAtLeast(0).toFloat() else 0f
            dot.y = (view.height - size).coerceAtLeast(0) * fraction
        }
        val fade = Runnable { dot.alpha = 0.10f }
        val reposition = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> snap() }
        var downX = 0f
        var downY = 0f
        var originX = 0f
        var originY = 0f
        var dragged = false
        var held = false
        val hold = Runnable {
            held = true
            dot.performLongClick()
        }
        dot.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dot.removeCallbacks(fade)
                    dot.alpha = 0.40f
                    downX = e.rawX
                    downY = e.rawY
                    originX = dot.x
                    originY = dot.y
                    dragged =
                        false
                    held = false
                    dot.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!held && (dragged || abs(dx) > slop || abs(dy) > slop)) {
                        dragged = true
                        dot.removeCallbacks(hold)
                        dot.x =
                            (originX + dx).coerceIn(
                                0f,
                                (view.width - size).coerceAtLeast(0).toFloat()
                            )
                        dot.y =
                            (originY + dy).coerceIn(
                                0f,
                                (view.height - size).coerceAtLeast(0).toFloat()
                            )
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dot.removeCallbacks(hold)
                    if (e.actionMasked == MotionEvent.ACTION_UP && dragged) {
                        sideRight = dot.x + size / 2 >= view.width / 2
                        fraction = dot.y / (view.height - size).coerceAtLeast(1)
                        prefs.edit().putBoolean(
                            "dropRight",
                            sideRight
                        ).putFloat("dropY", fraction).apply()
                    } else if (e.actionMasked == MotionEvent.ACTION_UP && !held) {
                        dot.performClick()
                    }
                    snap()
                    dot.postDelayed(fade, 2500)
                }
            }
            true
        }

        dot.postDelayed(fade, 2500)
        dot.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                view.addOnLayoutChangeListener(reposition)
                snap()
            }
            override fun onViewDetachedFromWindow(v: View) {
                view.removeOnLayoutChangeListener(reposition)
                v.removeCallbacks(hold)
                v.removeCallbacks(fade)
            }
        })
        view.addView(dot, FrameLayout.LayoutParams(size, size))
    }
}
