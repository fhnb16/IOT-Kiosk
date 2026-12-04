package ru.fhnb.iotkiosk

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal fun Context.savedPanelColors() =
    panelColorScheme(this, Options.read(getSharedPreferences("panel", Context.MODE_PRIVATE)))

internal fun panelColorScheme(context: Context, options: Options): ColorScheme {
    val dark = when (options.theme) {
        "light" -> false

        "system" ->
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES

        else -> true
    }
    val base = if (dark) night else day
    val scheme = if (options.accentMode == "system" &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        val seed = when (options.accentMode) {
            "custom" -> Color(android.graphics.Color.parseColor(options.accentColor))

            "system" -> {
                val attrs = context.applicationContext.obtainStyledAttributes(
                    intArrayOf(android.R.attr.colorAccent)
                )
                try {
                    Color(attrs.getColor(0, android.graphics.Color.rgb(49, 148, 119)))
                } finally {
                    attrs.recycle()
                }
            }

            else -> base.primary
        }
        seededPanelScheme(base, seed, dark)
    }
    return if (options.theme ==
        "amoled"
    ) {
        scheme.copy(background = Color.Black, surface = Color.Black)
    } else {
        scheme
    }
}

internal fun seededPanelScheme(base: ColorScheme, seed: Color, dark: Boolean): ColorScheme {
    // Keep the elevation levels of the panel while removing the previous accent's hue.
    fun tone(color: Color, tint: Float): Color {
        val gray = color.red * .2126f + color.green * .7152f + color.blue * .0722f
        return lerp(Color(gray, gray, gray), seed, tint)
    }
    val surface = tone(base.surface, .045f)
    val primary = readableAccent(seed, surface)
    val container = lerp(surface, primary, if (dark) .32f else .20f)
    val secondaryContainer = lerp(surface, primary, if (dark) .22f else .13f)
    val lightAccent = readableAccent(seed, Color.White)
    val fixed = lerp(Color.White, lightAccent, .17f)
    val fixedDim = lerp(Color.White, lightAccent, .30f)
    return base.copy(
        primary = primary, onPrimary = foreground(primary),
        secondary = primary, onSecondary = foreground(primary),
        tertiary = primary, onTertiary = foreground(primary),
        primaryContainer = container, onPrimaryContainer = foreground(container),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = foreground(
            secondaryContainer
        ),
        tertiaryContainer = container, onTertiaryContainer = foreground(container),
        background = tone(base.background, .025f), onBackground = tone(base.onSurface, .015f),
        surface = surface, onSurface = tone(base.onSurface, .015f),
        surfaceVariant = tone(
            base.surfaceVariant,
            .07f
        ),
        onSurfaceVariant = tone(base.onSurfaceVariant, .04f),
        surfaceDim = tone(base.surfaceDim, .035f), surfaceBright = tone(base.surfaceBright, .05f),
        surfaceContainerLowest = tone(base.surfaceContainerLowest, .025f),
        surfaceContainerLow = tone(base.surfaceContainerLow, .05f),
        surfaceContainer = tone(base.surfaceContainer, .07f),
        surfaceContainerHigh = tone(base.surfaceContainerHigh, .085f),
        surfaceContainerHighest = tone(base.surfaceContainerHighest, .10f),
        outline = tone(base.outline, .12f), outlineVariant = tone(base.outlineVariant, .10f),
        inverseSurface = tone(
            base.inverseSurface,
            .045f
        ),
        inverseOnSurface = tone(base.inverseOnSurface, .015f),
        inversePrimary = readableAccent(
            seed,
            tone(base.inverseSurface, .045f)
        ),
        surfaceTint = primary,
        primaryFixed = fixed, primaryFixedDim = fixedDim,
        onPrimaryFixed = foreground(
            fixedDim
        ),
        onPrimaryFixedVariant = foreground(fixedDim),
        secondaryFixed = fixed, secondaryFixedDim = fixedDim,
        onSecondaryFixed = foreground(
            fixedDim
        ),
        onSecondaryFixedVariant = foreground(fixedDim),
        tertiaryFixed = fixed, tertiaryFixedDim = fixedDim,
        onTertiaryFixed = foreground(
            fixedDim
        ),
        onTertiaryFixedVariant = foreground(fixedDim)
    )
}

private fun foreground(background: Color) = if (contrast(Color.Black, background) >
    contrast(Color.White, background)
) {
    Color.Black
} else {
    Color.White
}

private fun readableAccent(seed: Color, surface: Color): Color {
    val end = foreground(surface)
    return (0..20).asSequence().map { lerp(seed, end, it / 20f) }.first {
        contrast(it, surface) >=
            4.5f
    }
}

private fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + .05f
    val y = b.luminance() + .05f
    return maxOf(x, y) / minOf(x, y)
}
