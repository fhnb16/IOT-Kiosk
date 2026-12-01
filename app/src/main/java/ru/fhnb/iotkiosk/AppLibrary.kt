package ru.fhnb.iotkiosk

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.PanelSplit

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppLibrary(a: LauncherActivity) {
    val p = remember { a.getSharedPreferences("apps", 0) }
    var query by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf(JSONObject(p.getString("folders", "{}")!!)) }
    var hidden by remember {
        mutableStateOf(p.getStringSet("hidden", emptySet()).orEmpty().toSet())
    }
    var frequent by remember { mutableStateOf(p.getBoolean("frequent", false)) }
    var showHidden by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AppLink?>(null) }
    var ratio by remember { mutableIntStateOf(a.prefs.getInt("splitRatio", 40)) }
    val split = remember { PanelSplit.available(a) }
    val all = a.t("Все приложения", "All apps")
    val entries = folders.keys().asSequence().map {
        folders.optString(it)
    }.filter(String::isNotEmpty).distinct().sorted().toList()
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(onClick = {
            a.show(
                if (a.mode ==
                    "LAUNCHER"
                ) {
                    Page.HOME
                } else {
                    Page.WEB
                }
            )
        }) { Text(a.t("Назад", "Back")) }
        Title(a.t("Приложения", "Applications"))
        OutlinedTextField(query, {
            query = it
        }, singleLine = true, label = {
            Text(a.t("Поиск", "Search"))
        }, modifier = Modifier.fillMaxWidth())
        var filters by remember { mutableStateOf(false) }
        TextButton(onClick = {
            filters = !filters
        }) { Text(a.t("Папки и сортировка", "Folders and sorting")) }
        if (filters) {
            Choices(
                a.t("Папка", "Folder"),
                listOf("" to all) + entries.map {
                    it to it
                },
                folder
            ) { folder = it }
            Toggle(a.t("Часто используемые в начале", "Frequently used first"), frequent) {
                frequent = it
                p.edit().putBoolean("frequent", it).apply()
            }
            Toggle(a.t("Показать скрытые", "Show hidden"), showHidden) { showHidden = it }
        }
        val visible = a.apps.filter {
            val id = it.component.flattenToString()
            (showHidden || id !in hidden) && (
                folder.isBlank() || folders.optString(
                    id
                ) == folder
                ) &&
                (it.label.contains(query, true) || it.component.packageName.contains(query, true))
        }
        val sorted = if (frequent) {
            visible.sortedByDescending { p.getInt("use." + it.component.flattenToString(), 0) }
        } else {
            visible
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(sorted, key = { it.component.flattenToString() }) { app ->
                val icon =
                    remember(app.component) {
                        runCatching { a.packageManager.getActivityIcon(app.component) }.getOrNull()
                    }
                Column(
                    Modifier.fillMaxWidth().combinedClickable(onClick = {
                        a.launchApp(app)
                    }, onLongClick = {
                        editing =
                            app
                    }).padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AndroidView(factory = {
                        ImageView(it)
                    }, update = { it.setImageDrawable(icon) }, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        app.label,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
    editing?.let { app ->
        val id = app.component.flattenToString()
        var newFolder by remember(id) { mutableStateOf(folders.optString(id)) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(app.label) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(newFolder, {
                    newFolder = it.take(40)
                }, singleLine = true, label = { Text(a.t("Папка", "Folder")) })
                Toggle(a.t("В избранном", "Favorite"), id in a.favorites) { a.star(app) }
                Toggle(a.t("Скрыто", "Hidden"), id in hidden) {
                    hidden = if (it) hidden + id else hidden - id
                    p.edit().putStringSet("hidden", hidden).apply()
                }
                TextButton(onClick = {
                    runCatching {
                        a.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + app.component.packageName)
                            )
                        )
                    }
                        .onFailure { a.say(it.javaClass.simpleName) }
                }) { Text(a.t("О приложении", "App info")) }
                if (split) {
                    Adjust(a.t("Доля окна, %", "Window share, %"), ratio, 20..80) {
                        ratio = (it / 5) * 5
                        a.prefs.edit().putInt("splitRatio", ratio).apply()
                    }
                    TextButton(onClick = {
                        editing = null
                        if (!PanelSplit.launch(
                                a,
                                app.component.packageName,
                                ratio
                            )
                        ) {
                            a.say(a.t("Окно недоступно", "Window unavailable"))
                        }
                    }) { Text(a.t("Открыть в отдельном окне", "Open in separate window")) }
                }
            }
        }, confirmButton = {
            TextButton(onClick = {
                val updated = JSONObject(folders.toString())
                if (newFolder.isBlank()) updated.remove(id) else updated.put(id, newFolder.trim())
                folders = updated
                p.edit().putString("folders", updated.toString()).apply()
                if (folder !in entries) folder = ""
                editing = null
            }) { Text(a.t("Готово", "Done")) }
        })
    }
}
