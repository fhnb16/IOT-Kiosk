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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.text.DateFormat
import java.util.Date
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
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Column {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                context.words("Фоновая проверка", "Background checks"),
                modifier = Modifier.weight(1f)
            )
            Switch(checked = enabled, onCheckedChange = { selected ->
                UpdateSchedule.configure(context, selected, hours)
                if (selected && Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            })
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
