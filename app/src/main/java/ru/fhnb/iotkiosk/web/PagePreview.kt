package ru.fhnb.iotkiosk.web

import kotlin.math.roundToInt

internal const val PREVIEW_LIMIT = 720

internal fun previewSize(width: Int, height: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val scale = minOf(1.0, PREVIEW_LIMIT.toDouble() / maxOf(width, height))
    return (width * scale).roundToInt().coerceAtLeast(1) to
        (height * scale).roundToInt().coerceAtLeast(1)
}
