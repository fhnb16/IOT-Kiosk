package ru.fhnb.iotkiosk.features

import android.content.SharedPreferences

internal object GestureZones {
    const val SIDE = "gestureSideDp"
    const val BOTTOM = "gestureBottomDp"
    val sideRange = 16..24
    val bottomRange = 24..32

    fun side(prefs: SharedPreferences) = prefs.getInt(SIDE, 16).coerceIn(sideRange)
    fun bottom(prefs: SharedPreferences, outside: Boolean) =
        prefs.getInt(BOTTOM, if (outside) 24 else 26).coerceIn(bottomRange)
}
