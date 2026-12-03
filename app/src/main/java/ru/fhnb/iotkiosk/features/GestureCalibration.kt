package ru.fhnb.iotkiosk.features

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable internal fun GestureCalibration() {
    val c = LocalContext.current
    val prefs = c.panelPrefs
    var distance by remember { mutableIntStateOf(GestureZones.distance(prefs, false)) }
    var slow by remember { mutableIntStateOf(GestureZones.slowMs(prefs)) }
    var result by remember { mutableStateOf<PillGesture?>(null) }
    Text(c.words("Чувствительность", "Sensitivity"), style = MaterialTheme.typography.titleMedium)
    val lengthLabel = c.words("Длина свайпа", "Swipe distance")
    val timeLabel = c.words("Медленный свайп", "Slow swipe")
    CalibrationSlider(
        "$lengthLabel · $distance dp",
        distance,
        GestureZones.distanceRange,
        2,
        { distance = it },
        { prefs.edit().putInt(GestureZones.DISTANCE, distance).apply() }
    )
    CalibrationSlider(
        "$timeLabel · $slow " + c.words("мс", "ms"),
        slow,
        GestureZones.slowRange,
        25,
        { slow = it },
        { prefs.edit().putInt(GestureZones.SLOW, slow).apply() }
    )
    val message = when (result) {
        null -> c.words("Проведите вверх для проверки", "Swipe up to try")
        PillGesture.HOME -> c.words("Домой", "Home")
        PillGesture.RECENTS -> c.words("Недавние приложения", "Recent apps")
        PillGesture.TAP -> c.words("Касание", "Tap")
        PillGesture.NONE -> c.words("Жест не распознан", "Gesture not recognized")
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(message)
            AndroidView(factory = {
                SwipePreview(it)
            }, modifier = Modifier.fillMaxWidth().height(104.dp)) {
                it.distance = c.dp(distance)
                it.slow = slow
                it.contentDescription =
                    c.words("Тестовая зона свайпов", "Swipe test area") + " · " + message
                it.report = { gesture -> result = gesture }
            }
        }
    }
    TextButton(onClick = {
        prefs.edit().remove(GestureZones.DISTANCE).remove(GestureZones.SLOW).apply()
        distance = GestureZones.distance(prefs, false)
        slow = GestureZones.slowMs(prefs)
        result = null
    }) { Text(c.words("Сбросить чувствительность", "Reset sensitivity")) }
}

@Composable private fun CalibrationSlider(
    label: String,
    value: Int,
    range: IntRange,
    step: Int,
    change: (Int) -> Unit,
    save: () -> Unit
) {
    Text(label)
    Slider(
        value = value.toFloat(),
        onValueChange = { change(it.roundToInt()) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps =
            (range.last - range.first) / step - 1,
        onValueChangeFinished = save
    )
}

private class SwipePreview(c: Context) : FrameLayout(c) {
    var distance = c.dp(30)
    var slow = 300
    var report: (PillGesture) -> Unit = {}
    private val cue = GestureCue(c)
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var moved = false
    private var startedAt = 0L

    init {
        addView(cue, LayoutParams(c.dp(44), c.dp(44), Gravity.CENTER))
        contentDescription = c.words("Тестовая зона свайпов", "Swipe test area")
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dx = event.x - startX
        val dy = event.y - startY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startedAt = event.eventTime
                parent.requestDisallowInterceptTouchEvent(true)
                startX = event.x
                startY = event.y
                moved = false
                cue.begin(SwipeDirection.UP)
            }

            MotionEvent.ACTION_MOVE -> {
                if (abs(dx) > slop || abs(dy) > slop) moved = true
                val direction = when {
                    abs(dy) >= abs(dx) -> SwipeDirection.UP
                    dx > 0 -> SwipeDirection.RIGHT
                    else -> SwipeDirection.LEFT
                }
                cue.move(direction, swipeProgress(dx, dy, direction, distance))
            }

            MotionEvent.ACTION_UP -> {
                parent.requestDisallowInterceptTouchEvent(false)
                cue.finishGesture()
                val gesture = GestureClassifier.pill(
                    dx,
                    -dy,
                    event.eventTime - startedAt,
                    moved,
                    distance,
                    slow
                )
                if (gesture == PillGesture.TAP) performClick() else report(gesture)
            }

            MotionEvent.ACTION_CANCEL -> {
                parent.requestDisallowInterceptTouchEvent(false)
                cue.finishGesture()
            }
        }
        return true
    }
    override fun performClick(): Boolean {
        super.performClick()
        report(PillGesture.TAP)
        return true
    }
}
