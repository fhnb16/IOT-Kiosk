package ru.fhnb.iotkiosk.features

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.View
import kotlin.math.abs

internal enum class SwipeDirection(val dx: Int, val dy: Int) {
    RIGHT(1, 0),
    LEFT(-1, 0),
    DOWN(0, 1),
    UP(0, -1)
}

/** Progress in the intended direction only; off-axis swipes stay with the scrolling child. */
internal fun swipeProgress(dx: Float, dy: Float, direction: SwipeDirection, distance: Int): Float {
    val along = dx * direction.dx + dy * direction.dy
    val cross = dx * direction.dy - dy * direction.dx
    if (along <= 0f || along < 1.5f * abs(cross)) return 0f
    return (along / distance.coerceAtLeast(1)).coerceIn(0f, 1f)
}

internal class GestureCue(context: Context, private val compact: Boolean = false) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var direction = SwipeDirection.UP
    private var progress = 0f
    private var crossed = false
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
    }

    fun begin(value: SwipeDirection) {
        animate().cancel()
        direction = value
        progress = 0f
        crossed = false
        alpha = 1f
        invalidate()
    }
    fun move(value: SwipeDirection, fraction: Float) {
        direction = value
        progress = fraction.coerceIn(0f, 1f)
        if (!crossed && progress >= 1f) {
            crossed = true
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        invalidate()
    }
    fun finishGesture() {
        animate().alpha(0f).setDuration(120).start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = minOf(width, height) * if (compact) .43f else .46f
        val cx = width / 2f
        val cy = height / 2f
        paint.style = Paint.Style.FILL
        paint.color = if (progress >= 1) 0xff9ee4c7.toInt() else 0xed263a31.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (r * .10f).coerceAtLeast(1f)
        paint.color = if (progress >= 1) 0xff153629.toInt() else 0xffb3eed3.toInt()
        if (!compact && progress > 0) {
            val inset = r * .79f
            canvas.drawArc(
                cx - inset,
                cy - inset,
                cx + inset,
                cy + inset,
                -90f,
                360f * progress,
                false,
                paint
            )
        }
        val step = .32f * r
        val x = cx + direction.dx * step * .50f
        val y = cy + direction.dy * step * .50f
        canvas.drawLine(
            x,
            y,
            x - step * (direction.dx + direction.dy),
            y - step * (direction.dy - direction.dx),
            paint
        )
        canvas.drawLine(
            x,
            y,
            x - step * (direction.dx - direction.dy),
            y - step * (direction.dy + direction.dx),
            paint
        )
    }
}
