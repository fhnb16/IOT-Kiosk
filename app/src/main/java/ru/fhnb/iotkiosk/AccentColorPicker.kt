package ru.fhnb.iotkiosk

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale

private data class AccentPreset(val color: Color, val nameRu: String, val nameEn: String)

private val accentPresets = listOf(
    AccentPreset(Color(0xff319477), "Мятный", "Mint"),
    AccentPreset(Color(0xff2878c8), "Синий", "Blue"),
    AccentPreset(Color(0xff7652a5), "Фиолетовый", "Violet"),
    AccentPreset(Color(0xffd35c5c), "Коралловый", "Coral"),
    AccentPreset(Color(0xffc08321), "Янтарный", "Amber")
)

@Composable
internal fun AccentColorPickerDialog(
    initialColor: String,
    translate: (String, String) -> String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    val initialHsv = remember(initialColor) {
        FloatArray(3).also {
            android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(initialColor), it)
        }
    }
    var hue by remember(initialColor) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(initialColor) { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember(initialColor) { mutableFloatStateOf(initialHsv[2]) }
    val selectedColor = hsvColor(hue, saturation, brightness)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(translate("Цвет акцента", "Accent color")) },
        text = {
            AccentColorPickerContent(
                hue = hue,
                saturation = saturation,
                brightness = brightness,
                translate = translate,
                onHueChanged = { hue = it },
                onSelectionChanged = { selectedSaturation, selectedBrightness ->
                    saturation = selectedSaturation
                    brightness = selectedBrightness
                },
                onPresetSelected = { values ->
                    hue = values[0]
                    saturation = values[1]
                    brightness = values[2]
                }
            )
        },
        confirmButton = {
            Button(onClick = { onApply(selectedColor.toHex()) }) {
                Text(translate("Применить", "Apply"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(translate("Отмена", "Cancel")) }
        }
    )
}

@Composable
private fun AccentColorPickerContent(
    hue: Float,
    saturation: Float,
    brightness: Float,
    translate: (String, String) -> String,
    onHueChanged: (Float) -> Unit,
    onSelectionChanged: (Float, Float) -> Unit,
    onPresetSelected: (FloatArray) -> Unit
) {
    val selectedColor = hsvColor(hue, saturation, brightness)
    Column(
        Modifier.fillMaxWidth().heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SaturationValuePicker(
            hue = hue,
            saturation = saturation,
            brightness = brightness,
            description = translate("Насыщенность и яркость", "Saturation and brightness"),
            onSelectionChanged = onSelectionChanged
        )
        Text(translate("Оттенок", "Hue"), style = MaterialTheme.typography.labelLarge)
        Slider(
            value = hue,
            onValueChange = onHueChanged,
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(
                thumbColor = selectedColor,
                activeTrackColor = selectedColor
            ),
            modifier = Modifier.semantics {
                contentDescription = translate("Оттенок цвета", "Color hue")
            }
        )
        Text(translate("Быстрые цвета", "Presets"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            accentPresets.forEach { preset ->
                val values = remember(preset) { preset.color.toHsv() }
                AccentPresetButton(
                    preset = preset,
                    selected = selectedColor.toHex() == preset.color.toHex(),
                    label = translate(preset.nameRu, preset.nameEn),
                    onClick = { onPresetSelected(values) }
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                Modifier.size(40.dp),
                shape = RoundedCornerShape(10.dp),
                color = selectedColor,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {}
            Column {
                Text(translate("Выбранный цвет", "Selected color"))
                Text(
                    selectedColor.toHex(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SaturationValuePicker(
    hue: Float,
    saturation: Float,
    brightness: Float,
    description: String,
    onSelectionChanged: (Float, Float) -> Unit
) {
    val hueColor = hsvColor(hue, 1f, 1f)
    val selectedColor = hsvColor(hue, saturation, brightness)
    Canvas(
        Modifier.fillMaxWidth()
            .height(192.dp)
            .clip(RoundedCornerShape(12.dp))
            .pointerInput(hue) {
                detectTapGestures { point ->
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val height = size.height.toFloat().coerceAtLeast(1f)
                    onSelectionChanged(
                        (point.x / width).coerceIn(0f, 1f),
                        1f - (point.y / height).coerceIn(0f, 1f)
                    )
                }
            }
            .pointerInput(hue) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val height = size.height.toFloat().coerceAtLeast(1f)
                    onSelectionChanged(
                        (change.position.x / width).coerceIn(0f, 1f),
                        1f - (change.position.y / height).coerceIn(0f, 1f)
                    )
                }
            }
            .semantics {
                contentDescription = description
            }
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val center = androidx.compose.ui.geometry.Offset(
            saturation * size.width,
            (1f - brightness) * size.height
        )
        drawCircle(
            Color.Black.copy(alpha = 0.6f),
            radius = 15.dp.toPx(),
            center = center,
            style = Stroke(width = 2.dp.toPx())
        )
        drawCircle(
            Color.White,
            radius = 12.dp.toPx(),
            center = center,
            style = Stroke(width = 2.dp.toPx())
        )
        drawCircle(selectedColor, radius = 9.dp.toPx(), center = center)
    }
}

@Composable
private fun AccentPresetButton(
    preset: AccentPreset,
    selected: Boolean,
    label: String,
    onClick: () -> Unit
) {
    val strokeWidth = if (selected) 3.dp else 1.dp
    val strokeColor =
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label }
    ) {
        Surface(
            Modifier.size(32.dp),
            shape = androidx.compose.foundation.shape.CircleShape,
            color = preset.color,
            border = BorderStroke(strokeWidth, strokeColor)
        ) {}
    }
}

private fun hsvColor(hue: Float, saturation: Float, brightness: Float): Color =
    Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness)))

private fun Color.toHsv(): FloatArray =
    FloatArray(3).also { android.graphics.Color.colorToHSV(toArgb(), it) }

private fun Color.toHex(): String = String.format(Locale.ROOT, "#%06X", toArgb() and 0x00ffffff)
