package ru.fhnb.iotkiosk

import android.Manifest
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import ru.fhnb.iotkiosk.features.words

@Composable
internal fun UpdateScheduleControls() {
    val context = LocalContext.current
    val settings = remember(context) { UpdateSchedule.preferences(context) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(settings) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        settings.registerOnSharedPreferenceChangeListener(listener)
        onDispose { settings.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val enabled = remember(revision) { settings.getBoolean("enabled", false) }
    val hours = remember(revision) { settings.getInt("hours", 6) }
    val mode = remember(revision) { UpdateSchedule.mode(context) }
    val start = remember(revision) { settings.getInt("start", 120) }
    val end = remember(revision) { settings.getInt("end", 300) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Toggle(context.words("Фоновая проверка", "Background checks"), enabled) { selected ->
            UpdateSchedule.configure(context, selected, hours)
            if (selected && Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (enabled) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }) {
                    Text(context.words("Интервал · $hours ч", "Interval · $hours h"))
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    UpdateSchedule.intervals.forEach { choice ->
                        DropdownMenuItem(text = {
                            Text(context.words("$choice ч", "$choice h"))
                        }, onClick = {
                            UpdateSchedule.configure(context, true, choice)
                            expanded = false
                        })
                    }
                }
            }
            DeliveryControls(mode, start, end) { selected, from, until ->
                UpdateSchedule.policy(context, selected, from, until)
            }
        }
        val last = settings.getLong("last", 0)
        if (last > 0) {
            val status = when (settings.getString("result", "")) {
                "current" -> context.words("Актуальная версия", "Up to date")

                "available" -> context.words("Доступно", "Available") + " " +
                    settings.getString("version", "")

                else -> context.words("Ошибка проверки", "Check failed") + " · " +
                    settings.getString("error", "")
            }
            Text(
                DateFormat.getDateTimeInstance(
                    DateFormat.SHORT,
                    DateFormat.SHORT
                ).format(Date(last)) +
                    " · " +
                    status
            )
        } else if (enabled) {
            Text(context.words("Ожидает первой проверки", "Waiting for first check"))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeliveryControls(
    mode: DeliveryMode,
    start: Int,
    end: Int,
    save: (DeliveryMode, Int, Int) -> Unit
) {
    val context = LocalContext.current
    Choices(
        context.words("Установка", "Installation"),
        listOf(
            DeliveryMode.MANUAL.name to context.words("Вручную", "Manual"),
            DeliveryMode.NIGHT.name to context.words("Ночью", "At night"),
            DeliveryMode.IMMEDIATE.name to context.words("Сразу", "Immediately")
        ),
        mode.name
    ) { save(DeliveryMode.valueOf(it), start, end) }
    if (mode == DeliveryMode.MANUAL) return
    if (mode == DeliveryMode.NIGHT) {
        var editingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
        fun clock(minutes: Int) =
            String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editingStart = true }) {
                Text(context.words("С", "From") + " " + clock(start))
            }
            OutlinedButton(onClick = { editingStart = false }) {
                Text(context.words("До", "Until") + " " + clock(end))
            }
        }
        editingStart?.let { first ->
            val initial = if (first) start else end
            val picker = rememberTimePickerState(initial / 60, initial % 60, is24Hour = true)
            val minutes = picker.hour * 60 + picker.minute
            val valid = minutes != (if (first) end else start)
            AlertDialog(
                onDismissRequest = { editingStart = null },
                title = {
                    Text(
                        if (first) {
                            context.words(
                                "Начало окна",
                                "Start time"
                            )
                        } else {
                            context.words("Конец окна", "End time")
                        }
                    )
                },
                text = {
                    Column {
                        TimeInput(picker)
                        if (!valid) {
                            Text(
                                context.words(
                                    "Начало и конец должны различаться",
                                    "Choose different start and end times"
                                )
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = valid, onClick = {
                        save(mode, if (first) minutes else start, if (first) end else minutes)
                        editingStart = null
                    }) { Text(context.words("Сохранить", "Save")) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        editingStart = null
                    }) { Text(context.words("Отмена", "Cancel")) }
                }
            )
        }
    }
    Text(
        context.words(
            "Без прав владельца устройства панель предложит подтвердить установку.",
            "Without device owner access, the panel will prompt you to confirm installation."
        ),
        style = MaterialTheme.typography.bodySmall
    )
}
