package ru.fhnb.iotkiosk.features

import kotlin.math.abs

internal enum class PillGesture { HOME, RECENTS, TAP, NONE }

/** Thresholds are pixels in the caller's density, elapsed time is from MotionEvent. */
internal object GestureClassifier {
    fun edge(primary: Float, cross: Float, direction: Int, threshold: Int): Boolean =
        primary * direction > threshold && abs(primary) > 1.5f * abs(cross)

    fun pill(
        dx: Float,
        up: Float,
        durationMs: Long,
        moved: Boolean,
        threshold: Int,
        slowMs: Int = 300
    ): PillGesture = when {
        up > threshold && up > 1.5f * abs(dx) -> if (durationMs >=
            slowMs
        ) {
            PillGesture.RECENTS
        } else {
            PillGesture.HOME
        }

        abs(dx) > threshold && abs(dx) > 1.5f * abs(up) -> PillGesture.RECENTS

        !moved && abs(dx) < threshold && abs(up) < threshold -> PillGesture.TAP

        else -> PillGesture.NONE
    }
}
