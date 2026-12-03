package ru.fhnb.iotkiosk.features

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal enum class AppGestureMode { DEFAULT, DOUBLE_BACK, HIDDEN }

internal object AppGestures {
    const val KEY = "appGestureProfiles"
    fun read(text: String): Map<String, AppGestureMode> {
        val json = JSONObject(text)
        require(json.length() <= 128)
        return json.keys().asSequence().associateWith { pkg ->
            require(
                pkg.length in 1..255 && pkg.matches(Regex("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)*"))
            )
            AppGestureMode.valueOf(json.getString(pkg))
        }.filterValues { it != AppGestureMode.DEFAULT }
    }

    fun load(c: Context) = read(c.panelPrefs.getString(KEY, "{}") ?: "{}")
    fun save(c: Context, values: Map<String, AppGestureMode>) {
        val json = JSONObject()
        values.forEach { (pkg, mode) ->
            if (mode !=
                AppGestureMode.DEFAULT
            ) {
                json.put(pkg, mode.name)
            }
        }
        c.panelPrefs.edit().putString(KEY, json.toString()).apply()
    }
}

@Composable internal fun AppGestureEditor(c: Context) {
    var listOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    var profiles by remember { mutableStateOf(AppGestures.load(c)) }
    val title = c.words("Жесты для приложений", "Gestures by app")
    TextButton(onClick = { listOpen = true }) { Text(title) }
    if (listOpen) {
        val apps = remember(profiles) {
            val pm = c.packageManager
            val installed = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                0
            )
                .filter { it.activityInfo.exported && it.activityInfo.packageName != c.packageName }
                .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            (
                profiles.keys.associateWith {
                    it
                } + installed
                ).toList().sortedBy { it.second.lowercase() }
        }
        AlertDialog(onDismissRequest = { listOpen = false }, title = { Text(title) }, text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(apps, key = { it.first }) { app ->
                    ListItem(
                        headlineContent = { Text(app.second) },
                        supportingContent = {
                            Text(
                                modeLabel(
                                    c,
                                    profiles[app.first] ?: AppGestureMode.DEFAULT
                                )
                            )
                        },
                        modifier = Modifier.clickable {
                            selected = app
                            listOpen = false
                        }
                    )
                }
            }
        }, confirmButton = {
            TextButton(onClick = { listOpen = false }) { Text(c.words("Закрыть", "Close")) }
        })
    }
    selected?.let { app ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(app.second) }, text = {
            Column {
                AppGestureMode.entries.forEach { mode ->
                    ListItem(
                        headlineContent = { Text(modeLabel(c, mode)) },
                        leadingContent = {
                            RadioButton(
                                (profiles[app.first] ?: AppGestureMode.DEFAULT) == mode,
                                null
                            )
                        },
                        modifier = Modifier.clickable {
                            val changed = if (mode == AppGestureMode.DEFAULT) {
                                profiles - app.first
                            } else {
                                profiles + (app.first to mode)
                            }
                            if (changed.size <= 128) {
                                AppGestures.save(c, changed)
                                profiles = changed
                            } else {
                                c.notice(
                                    "Достигнут предел в 128 профилей",
                                    "128 profile limit reached"
                                )
                            }
                            selected = null
                        }
                    )
                }
            }
        }, confirmButton = {
            TextButton(onClick = { selected = null }) { Text(c.words("Отмена", "Cancel")) }
        })
    }
}

private fun modeLabel(c: Context, mode: AppGestureMode) = when (mode) {
    AppGestureMode.DEFAULT -> c.words("Обычные жесты", "Default gestures")
    AppGestureMode.DOUBLE_BACK -> c.words("Двойной свайп назад", "Swipe twice for Back")
    AppGestureMode.HIDDEN -> c.words("Скрыть зоны жестов", "Hide gesture zones")
}
