package ru.fhnb.iotkiosk

import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.PanelSplit

private const val APP_PREFS = "apps"

internal val AppLink.id: String get() = component.flattenToString()

internal fun LauncherActivity.hiddenApps(): Set<String> =
    getSharedPreferences(APP_PREFS, 0).getStringSet("hidden", emptySet()).orEmpty().toSet()

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun AppLibrary(a: LauncherActivity) {
    val preferences = remember(a) { a.getSharedPreferences(APP_PREFS, 0) }
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("") }
    var folders by remember(preferences) {
        mutableStateOf(preferences.getString("folders", "{}").orEmpty().appFolders())
    }
    var hidden by remember(a) { mutableStateOf(a.hiddenApps()) }
    var frequent by remember(preferences) {
        mutableStateOf(preferences.getBoolean("frequent", false))
    }
    var asList by remember(preferences) { mutableStateOf(preferences.getBoolean("list", false)) }
    var favoriteOnly by rememberSaveable { mutableStateOf(false) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AppLink?>(null) }
    var filterMenu by remember { mutableStateOf(false) }
    var ratio by remember { mutableIntStateOf(a.prefs.getInt("splitRatio", 40)) }
    val supportsSplit = remember(a) { PanelSplit.available(a) }
    val folderNames = remember(folders) { folders.values.distinct().sorted() }
    val search = query.trim()
    val visible = a.apps.filter { app ->
        (showHidden || app.id !in hidden) &&
            (!favoriteOnly || app.id in a.favorites) &&
            (folder.isBlank() || folders[app.id] == folder) &&
            (
                app.label.contains(search, ignoreCase = true) ||
                    app.component.packageName.contains(search, ignoreCase = true)
                )
    }
    val sorted = if (frequent) {
        visible.sortedByDescending { preferences.getInt("use." + it.id, 0) }
    } else {
        visible
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(124.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        a.show(if (a.mode == "LAUNCHER") Page.HOME else Page.WEB)
                    }) { PanelIcon(R.drawable.ic_panel_back, a.t("Назад", "Back")) }
                    Text(
                        a.t("Приложения", "Apps"),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        sorted.size.toString(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                CatalogSearch(a, query) { query = it }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = favoriteOnly,
                        onClick = { favoriteOnly = !favoriteOnly },
                        label = { Text(a.t("Избранное", "Favorites")) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    Box {
                        FilterChip(
                            selected = folder.isNotEmpty() || showHidden || frequent,
                            onClick = { filterMenu = true },
                            label = {
                                Text(
                                    folder.ifEmpty { a.t("Фильтры", "Filters") },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        DropdownMenu(
                            expanded = filterMenu,
                            onDismissRequest = { filterMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(a.t("Все папки", "All folders"))
                                },
                                onClick = {
                                    folder = ""
                                    filterMenu = false
                                }
                            )
                            folderNames.forEach { name ->
                                DropdownMenuItem(text = { Text(name) }, onClick = {
                                    folder = name
                                    filterMenu = false
                                })
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (showHidden) {
                                            a.t("Не показывать скрытые", "Exclude hidden apps")
                                        } else {
                                            a.t("Показать скрытые", "Include hidden apps")
                                        }
                                    )
                                },
                                onClick = {
                                    showHidden = !showHidden
                                    filterMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (frequent) {
                                            a.t("По названию", "Sort by name")
                                        } else {
                                            a.t("Часто используемые", "Sort by use")
                                        }
                                    )
                                },
                                onClick = {
                                    frequent = !frequent
                                    preferences.edit().putBoolean("frequent", frequent).apply()
                                    filterMenu = false
                                }
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            asList = !asList
                            preferences.edit().putBoolean("list", asList).apply()
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(if (asList) a.t("Сетка", "Grid") else a.t("Список", "List"))
                    }
                }
            }
        }
        if (sorted.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ListItem(
                    headlineContent = {
                        Text(
                            if (a.apps.isEmpty()) {
                                a.t("Приложения пока недоступны", "No apps available yet")
                            } else {
                                a.t("Ничего не найдено", "No matching apps")
                            }
                        )
                    },
                    supportingContent = if (a.apps.isNotEmpty()) {
                        { Text(a.t("Измените запрос или фильтры", "Change the query or filters")) }
                    } else {
                        null
                    }
                )
            }
        }
        items(
            items = sorted,
            key = { it.id },
            span = { GridItemSpan(if (asList) maxLineSpan else 1) }
        ) { app ->
            val favorite = app.id in a.favorites
            val isHidden = app.id in hidden
            val label = when {
                isHidden -> a.t("Скрыто", "Hidden")
                favorite -> a.t("В избранном", "Favorite")
                else -> folders[app.id]
            }
            if (asList) {
                ListItem(
                    headlineContent = {
                        Text(app.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clip(MaterialTheme.shapes.medium).combinedClickable(
                        onLongClick = { editing = app },
                        onClick = { a.launchApp(app) }
                    ),
                    leadingContent = { InstalledAppIcon(a, app, 48.dp) },
                    supportingContent = if (label != null) {
                        { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    } else {
                        null
                    },
                    trailingContent = { AppActions(a, app) { editing = app } }
                )
            } else {
                LauncherAppCard(
                    a,
                    app,
                    label,
                    onLongClick = { editing = app },
                    actions = { AppActions(a, app) { editing = app } }
                )
            }
        }
    }

    editing?.let { app ->
        AppOptions(
            a = a,
            app = app,
            folderName = folders[app.id].orEmpty(),
            hidden = app.id in hidden,
            splitRatio = if (supportsSplit) ratio else null,
            onClose = { editing = null },
            onHidden = { value ->
                hidden = if (value) hidden + app.id else hidden - app.id
                preferences.edit().putStringSet("hidden", hidden).apply()
            },
            onFolder = { value ->
                folders = if (value.isBlank()) folders - app.id else folders + (app.id to value)
                preferences.edit().putString("folders", JSONObject(folders).toString()).apply()
                if (folder !in folders.values) folder = ""
            },
            onRatio = {
                ratio = (it / 5) * 5
                a.prefs.edit().putInt("splitRatio", ratio).apply()
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
private fun CatalogSearch(a: LauncherActivity, query: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    DockedSearchBar(
        modifier = Modifier.fillMaxWidth(),
        expanded = false,
        onExpandedChange = {},
        inputField = {
            SearchBarDefaults.InputField(
                query = query,
                onQueryChange = { onChange(it.take(160)) },
                onSearch = { focus.clearFocus() },
                expanded = false,
                onExpandedChange = {},
                placeholder = { Text(a.t("Поиск приложений", "Search apps")) },
                leadingIcon = {
                    val color = MaterialTheme.colorScheme.onSurfaceVariant
                    Canvas(Modifier.size(24.dp)) {
                        val pen = 2.dp.toPx()
                        val lens = Offset(size.width * .42f, size.height * .42f)
                        drawCircle(color, size.width * .23f, lens, style = Stroke(pen))
                        drawLine(
                            color,
                            Offset(size.width * .6f, size.height * .6f),
                            Offset(size.width * .80f, size.height * .80f),
                            pen,
                            StrokeCap.Round
                        )
                    }
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        val description = a.t("Очистить поиск", "Clear search")
                        IconButton(
                            onClick = { onChange("") },
                            modifier = Modifier.semantics { contentDescription = description }
                        ) {
                            val color = MaterialTheme.colorScheme.onSurfaceVariant
                            Canvas(Modifier.size(20.dp)) {
                                val inset = size.width * .25f
                                val end = size.width - inset
                                val pen = 2.dp.toPx()
                                drawLine(
                                    color,
                                    Offset(inset, inset),
                                    Offset(end, end),
                                    pen,
                                    StrokeCap.Round
                                )
                                drawLine(
                                    color,
                                    Offset(end, inset),
                                    Offset(inset, end),
                                    pen,
                                    StrokeCap.Round
                                )
                            }
                        }
                    }
                } else {
                    null
                }
            )
        },
        content = {}
    )
}

@Composable
internal fun InstalledAppIcon(a: LauncherActivity, app: AppLink, size: Dp) {
    val icon by produceState<Drawable?>(null, app.component) {
        value = withContext(Dispatchers.IO) {
            runCatching { a.packageManager.getActivityIcon(app.component) }
                .getOrElse { a.packageManager.defaultActivityIcon }
        }
    }
    val modifier = Modifier.size(size)
    if (icon == null) {
        Box(modifier)
    } else {
        AndroidView(
            factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
            modifier = modifier,
            update = { it.setImageDrawable(icon) }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LauncherAppCard(
    a: LauncherActivity,
    app: AppLink,
    detail: String? = null,
    onLongClick: (() -> Unit)? = null,
    actions: (@Composable () -> Unit)? = null
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Box {
            Column(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onLongClick = onLongClick) { a.launchApp(app) }
                    .padding(start = 8.dp, top = 16.dp, end = 8.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                InstalledAppIcon(a, app, 56.dp)
                Text(
                    app.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall
                )
                detail?.let {
                    Text(
                        it,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            if (actions != null) {
                Box(Modifier.align(Alignment.TopEnd)) { actions() }
            }
        }
    }
}

@Composable
private fun AppActions(a: LauncherActivity, app: AppLink, open: () -> Unit) {
    IconButton(onClick = open) {
        Icon(
            painterResource(R.drawable.ic_panel_more),
            a.t("Действия для ${app.label}", "Actions for ${app.label}"),
            Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AppOptions(
    a: LauncherActivity,
    app: AppLink,
    folderName: String,
    hidden: Boolean,
    splitRatio: Int?,
    onClose: () -> Unit,
    onHidden: (Boolean) -> Unit,
    onFolder: (String) -> Unit,
    onRatio: (Int) -> Unit
) {
    var newFolder by remember(app.id) { mutableStateOf(folderName) }
    // Closing by tapping outside keeps the typed folder, as the Done button does.
    val finish = {
        if (newFolder.trim() != folderName) onFolder(newFolder.trim())
        onClose()
    }
    AlertDialog(
        onDismissRequest = finish,
        title = { Text(app.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Toggle(a.t("В избранном", "Favorite"), app.id in a.favorites) { a.star(app) }
                Toggle(a.t("Скрыть из каталога", "Hide from catalog"), hidden, onChange = onHidden)
                OutlinedTextField(
                    value = newFolder,
                    onValueChange = { newFolder = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(a.t("Папка", "Folder")) },
                    singleLine = true
                )
                TextButton(onClick = {
                    runCatching {
                        a.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", app.component.packageName, null)
                            )
                        )
                    }.onFailure { a.say(it.javaClass.simpleName) }
                }) { Text(a.t("О приложении", "App info")) }
                splitRatio?.let {
                    Adjust(a.t("Доля окна, %", "Window share, %"), it, 20..80, onRatio)
                    TextButton(onClick = {
                        onClose()
                        if (!PanelSplit.launch(a, app.component.packageName, it)) {
                            a.say(a.t("Окно недоступно", "Window unavailable"))
                        }
                    }) { Text(a.t("Открыть в отдельном окне", "Open in separate window")) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = finish) { Text(a.t("Готово", "Done")) }
        },
        dismissButton = {
            TextButton(onClick = {
                finish()
                a.launchApp(app)
            }) { Text(a.t("Открыть", "Open")) }
        }
    )
}

private fun String.appFolders(): Map<String, String> {
    val objectValue = runCatching { JSONObject(this) }.getOrNull() ?: return emptyMap()
    return objectValue.keys().asSequence().mapNotNull { key ->
        objectValue.optString(key).takeIf(String::isNotBlank)?.let { key to it }
    }.toMap()
}
