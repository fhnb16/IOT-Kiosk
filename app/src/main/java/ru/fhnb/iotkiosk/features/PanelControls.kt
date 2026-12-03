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
    private val controls = FrameLayout(activity)
    private val cue = GestureCue(activity)
    private val cueSize = activity.dp(48)
    private var sideWidth = activity.dp(GestureZones.side(activity.panelPrefs))
    private val topHeight = activity.dp(16)
    private var startX = 0f
    private var startY = 0f
    private var candidate: SwipeDirection? = null
    private var intercepted = false
    private var fingers = 1
    private var edgeEnabled = true

    private val surface = object : FrameLayout(activity) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.x
                    startY = e.y
                    intercepted = false
                    fingers = 1
                    candidate = if (edgeEnabled && !onControl(e.x, e.y)) edgeAt(e.x, e.y) else null
                    candidate?.let { showCue(it, e.x, e.y) }
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    fingers = maxOf(fingers, e.pointerCount)
                    if (candidate != SwipeDirection.DOWN && !intercepted) resetCandidate()
                }

                MotionEvent.ACTION_CANCEL -> {
                    val owned = intercepted
                    resetCandidate()
                    if (owned) return true
                }
            }
            val direction = candidate ?: return super.dispatchTouchEvent(e)
            val dx = e.x - startX
            val dy = e.y - startY
            val progress = swipeProgress(dx, dy, direction, threshold)
            if (e.actionMasked == MotionEvent.ACTION_MOVE ||
                e.actionMasked == MotionEvent.ACTION_UP
            ) {
                cue.move(direction, progress)
                val along = dx * direction.dx + dy * direction.dy
                val cross = dx * direction.dy - dy * direction.dx
                if (!intercepted && (abs(cross) > slop || abs(along) > slop)) {
                    if (progress == 0f) {
                        resetCandidate()
                        return super.dispatchTouchEvent(e)
                    }
                    val original = e.action
                    e.action = MotionEvent.ACTION_CANCEL
                    try {
                        super.dispatchTouchEvent(e)
                    } finally {
                        e.action = original
                    }
                    intercepted = true
                }
            }
            val owned = intercepted
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val count = fingers
                resetCandidate()
                if (owned && progress >= 1f) {
                    when (direction) {
                        SwipeDirection.RIGHT -> onBack()

                        SwipeDirection.LEFT -> onDrawer()

                        SwipeDirection.DOWN -> global(
                            if (count > 1) {
                                AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                            } else {
                                AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                            }
                        )

                        SwipeDirection.UP -> Unit
                    }
                }
            }
            return owned || super.dispatchTouchEvent(e)
        }
    }

    /** Browser and controls share dispatch so a vertical edge scroll reaches the original target. */
    fun host(browser: View): FrameLayout {
        (browser.parent as? android.view.ViewGroup)?.removeView(browser)
        surface.addView(browser, 0, FrameLayout.LayoutParams(-1, -1))
        return surface
    }
    val view: FrameLayout get() = surface

    private fun edgeAt(x: Float, y: Float): SwipeDirection? = when {
        y < topHeight -> SwipeDirection.DOWN
        x < sideWidth -> SwipeDirection.RIGHT
        x > surface.width - sideWidth -> SwipeDirection.LEFT
        else -> null
    }
    private fun onControl(x: Float, y: Float): Boolean {
        for (index in 0 until controls.childCount) {
            val child = controls.getChildAt(index)
            if (x >= child.x && x <= child.x + child.width &&
                y >= child.y && y <= child.y + child.height
            ) {
                return true
            }
        }
        return false
    }
    private fun showCue(direction: SwipeDirection, x: Float, y: Float) {
        val offset = .72f * cueSize
        cue.x =
            (x - cueSize / 2f + direction.dx * offset).coerceIn(
                0f,
                (surface.width - cueSize).coerceAtLeast(0).toFloat()
            )
        cue.y =
            (y - cueSize / 2f + direction.dy * offset).coerceIn(
                0f,
                (surface.height - cueSize).coerceAtLeast(0).toFloat()
            )
        cue.begin(direction)
    }
    private fun resetCandidate() {
        candidate = null
        intercepted = false
        cue.finishGesture()
    }
    private val prefs = activity.panelPrefs
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private var threshold = activity.dp(GestureZones.distance(activity.panelPrefs, false))
    private var slowMs = GestureZones.slowMs(activity.panelPrefs)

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
        controls.isClickable = false
        view.addView(controls, FrameLayout.LayoutParams(-1, -1))
        view.addView(cue, FrameLayout.LayoutParams(cueSize, cueSize))
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                buildZones()
                prefs.registerOnSharedPreferenceChangeListener(preferenceChanges)
            }
            override fun onViewDetachedFromWindow(v: View) {
                prefs.unregisterOnSharedPreferenceChangeListener(preferenceChanges)
            }
        })
    }
    private val preferenceChanges = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in GestureZones.keys || key in setOf("drop", "pill", "edges", "dropSize")) {
            buildZones()
        }
    }
    private fun buildZones() {
        controls.removeAllViews()
        sideWidth = activity.dp(GestureZones.side(prefs))
        threshold = activity.dp(GestureZones.distance(prefs, false))
        slowMs = GestureZones.slowMs(prefs)
        edgeEnabled = prefs.getBoolean("edges", true)
        if (prefs.getBoolean("pill", true)) pill()
        if (prefs.getBoolean("drop", true)) droplet()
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
        var startedAt = 0L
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
                    startedAt = e.eventTime
                    moved = false
                    showCue(SwipeDirection.UP, zone.x + e.x, zone.y + e.y)
                    zone.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }

                MotionEvent.ACTION_MOVE -> if (abs(e.rawX - x) > slop || abs(e.rawY - y) > slop) {
                    moved = true
                    val dx = e.rawX - x
                    val up = y - e.rawY
                    val direction = if (abs(dx) > abs(up)) {
                        if (dx > 0) SwipeDirection.RIGHT else SwipeDirection.LEFT
                    } else {
                        SwipeDirection.UP
                    }
                    cue.move(direction, swipeProgress(dx, -up, direction, threshold))
                    zone.removeCallbacks(hold)
                }

                MotionEvent.ACTION_UP -> {
                    zone.removeCallbacks(hold)
                    cue.finishGesture()
                    if (!held) {
                        val dx = e.rawX - x
                        val dy = y - e.rawY
                        when (
                            GestureClassifier.pill(
                                dx,
                                dy,
                                e.eventTime - startedAt,
                                moved,
                                threshold,
                                slowMs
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

                MotionEvent.ACTION_CANCEL -> {
                    zone.removeCallbacks(hold)
                    cue.finishGesture()
                }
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
        controls.addView(
            zone,
            FrameLayout.LayoutParams(
                activity.dp(128),
                activity.dp(GestureZones.bottom(prefs, outside = false)),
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
                    showCue(
                        if (sideRight) SwipeDirection.LEFT else SwipeDirection.RIGHT,
                        dot.x + e.x,
                        dot.y + e.y
                    )
                    dot.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!held && (dragged || abs(dx) > slop || abs(dy) > slop)) {
                        dragged = true
                        val direction = if (abs(dx) >= abs(dy)) {
                            if (dx > 0) SwipeDirection.RIGHT else SwipeDirection.LEFT
                        } else if (dy > 0) {
                            SwipeDirection.DOWN
                        } else {
                            SwipeDirection.UP
                        }
                        cue.move(direction, swipeProgress(dx, dy, direction, threshold))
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
                    cue.finishGesture()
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
        controls.addView(dot, FrameLayout.LayoutParams(size, size))
    }
}
