package ru.fhnb.iotkiosk.features

import android.content.SharedPreferences

internal object GestureZones {
    const val SIDE = "gestureSideDp"
    const val BOTTOM = "gestureBottomDp"
    const val DISTANCE = "gestureDistanceDp"
    const val SLOW = "gestureSlowMs"
    val keys = setOf(SIDE, BOTTOM, DISTANCE, SLOW)
    val sideRange = 16..24
    val bottomRange = 24..32
    val distanceRange = 16..64
    val slowRange = 150..650

    fun distance(prefs: SharedPreferences, outside: Boolean) =
        prefs.getInt(DISTANCE, if (outside) 24 else 30).coerceIn(distanceRange)
    fun slowMs(prefs: SharedPreferences) = prefs.getInt(SLOW, 300).coerceIn(slowRange)

    fun side(prefs: SharedPreferences) = prefs.getInt(SIDE, 16).coerceIn(sideRange)
    fun bottom(prefs: SharedPreferences, outside: Boolean) =
        prefs.getInt(BOTTOM, if (outside) 24 else 26).coerceIn(bottomRange)
}
