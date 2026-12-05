package ru.fhnb.iotkiosk

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import kotlin.math.roundToInt
import ru.fhnb.iotkiosk.features.words

/** Small heading above a group of related settings. */
@Composable internal fun GroupTitle(name: String, modifier: Modifier = Modifier) {
    Text(
        name,
        modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge
    )
}

/** Rounded card that keeps related settings together. */
@Composable internal fun SettingsGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) GroupTitle(title)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                Modifier.padding(padding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
    }
}

/** Secondary explanation placed under a control. */
@Composable internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** Navigable or informational row: title, current value and optional icon. */
@Composable internal fun SettingRow(
    title: String,
    summary: String? = null,
    icon: Int? = null,
    trailing: Int? = R.drawable.ic_panel_next,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    // Own layout instead of ListItem: rows line up with toggles and sliders inside a group.
    val alpha = if (enabled) 1f else .38f
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).let {
            if (onClick == null) {
                it
            } else {
                it.clip(MaterialTheme.shapes.small).clickable(enabled = enabled, onClick = onClick)
            }
        }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon),
                null,
                Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha)
            )
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null && onClick != null) {
            Spacer(Modifier.width(12.dp))
            Icon(
                painterResource(trailing),
                null,
                Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Few mutually exclusive values shown at once, so the current choice stays visible. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChipChoice(
    label: String,
    names: List<Pair<String, String>>,
    current: String,
    enabled: Boolean = true,
    select: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEach { (value, title) ->
                val selected = value == current
                FilterChip(
                    selected = selected,
                    enabled = enabled,
                    onClick = { if (!selected) select(value) },
                    label = { Text(title) },
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                painterResource(R.drawable.ic_panel_check),
                                null,
                                Modifier.size(FilterChipDefaults.IconSize)
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.heightIn(min = 40.dp)
                )
            }
        }
    }
}

/**
 * Slider with exact −/+ steps. [onLive] previews while dragging, [save] stores the final value.
 */
@Composable internal fun SliderSetting(
    label: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    enabled: Boolean = true,
    format: (Int) -> String = { it.toString() },
    onLive: ((Int) -> Unit)? = null,
    save: (Int) -> Unit
) {
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val shown = current.roundToInt()
    val minus = LocalContext.current.words("Уменьшить", "Decrease")
    val plus = LocalContext.current.words("Увеличить", "Increase")
    fun commit(next: Int) {
        val clamped = next.coerceIn(range.first, range.last)
        current = clamped.toFloat()
        onLive?.invoke(clamped)
        save(clamped)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(
                format(shown),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StepButton(R.drawable.ic_panel_minus, minus, enabled && shown > range.first) {
                commit(shown - step)
            }
            Slider(
                value = current,
                enabled = enabled,
                onValueChange = {
                    current = it
                    onLive?.invoke(it.roundToInt())
                },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                onValueChangeFinished = { save(current.roundToInt()) },
                modifier = Modifier.weight(1f)
            )
            StepButton(R.drawable.ic_panel_add, plus, enabled && shown < range.last) {
                commit(shown + step)
            }
        }
    }
}

@Composable
private fun StepButton(icon: Int, description: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        PanelIcon(icon, description)
    }
}

/** Numeric field that saves as soon as the value is valid and explains the allowed range. */
@Composable internal fun NumberSetting(
    label: String,
    value: Int,
    range: IntRange,
    unit: String = "",
    save: (Int) -> Unit
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in range
    val bounds = "${range.first}–${range.last}" + if (unit.isBlank()) "" else " $unit"
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = input.filter(Char::isDigit).take(6)
            text.toIntOrNull()?.takeIf { it in range && it != value }?.let(save)
        },
        label = { Text(label) },
        singleLine = true,
        isError = !valid,
        supportingText = { Text(bounds) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
}

/** Row that opens a time dialog instead of asking for typed HH:MM text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeSetting(
    label: String,
    value: LocalTime,
    enabled: Boolean = true,
    onChange: (LocalTime) -> Unit
) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val is24 = DateFormat.is24HourFormat(context)
    val shown = remember(value, is24) {
        java.time.format.DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a")
            .format(value)
    }
    SettingRow(
        label,
        shown,
        icon = R.drawable.ic_panel_clock,
        trailing = R.drawable.ic_panel_expand,
        enabled = enabled
    ) { open = true }
    if (open) {
        val picker = rememberTimePickerState(value.hour, value.minute, is24Hour = is24)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = { TimeInput(picker) },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    onChange(LocalTime.of(picker.hour, picker.minute))
                }) { Text(context.words("Готово", "Done")) }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) {
                    Text(context.words("Отмена", "Cancel"))
                }
            }
        )
    }
}

/** Confirmation for actions that remove data or interrupt the panel. */
@Composable internal fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    destructive: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) {
                Text(
                    confirm,
                    color = if (destructive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(context.words("Отмена", "Cancel")) }
        }
    )
}

/** Connection or permission state with a colored marker, so it reads at a glance. */
@Composable internal fun StatusLine(ok: Boolean?, text: String) {
    val color = when (ok) {
        true -> MaterialTheme.colorScheme.primary
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.outline
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
