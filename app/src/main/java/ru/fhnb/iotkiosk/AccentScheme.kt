package ru.fhnb.iotkiosk

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

@Composable internal fun accentScheme(base: ColorScheme, options: Options): ColorScheme {
    if (options.accentMode == "panel") return base
    val context = LocalContext.current
    val dark = base.surface.luminance() < .5f
    val seed = if (options.accentMode == "custom") {
        Color(android.graphics.Color.parseColor(options.accentColor))
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) {
            dynamicDarkColorScheme(
                context
            ).primary
        } else {
            dynamicLightColorScheme(context).primary
        }
    } else {
        val attributes = context.obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent))
        try {
            Color(attributes.getColor(0, android.graphics.Color.rgb(49, 148, 119)))
        } finally {
            attributes.recycle()
        }
    }
    return remember(base, seed) {
        val ink = if (dark) Color.White else Color.Black
        val primary = (0..10).asSequence().map { lerp(seed, ink, it / 10f) }
            .first { contrast(it, base.surface) >= 4.5f }
        val container = lerp(base.surface, seed, if (dark) .32f else .20f)
        val onPrimary = if (contrast(Color.Black, primary) >= 4.5f) Color.Black else Color.White
        val onContainer = if (contrast(Color.Black, container) >= 4.5f) Color.Black else Color.White
        base.copy(
            primary = primary, onPrimary = onPrimary, primaryContainer = container,
            onPrimaryContainer = onContainer, secondary = primary, onSecondary = onPrimary,
            secondaryContainer = container, onSecondaryContainer = onContainer,
            surfaceTint = primary, inversePrimary = seed
        )
    }
}

private fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + .05f
    val y = b.luminance() + .05f
    return maxOf(x, y) / minOf(x, y)
}
