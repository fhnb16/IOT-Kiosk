package ru.fhnb.iotkiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun LauncherHome(a: LauncherActivity) {
    val now = localClock(a)
    val hidden = a.hiddenApps()
    val starred = a.apps.filter { it.id in a.favorites && it.id !in hidden }
    val shortcuts = a.options.shortcuts
    val tiles = a.dom.tiles()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(124.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    a.t("Дом", "Home"),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                HomePanel(a, now)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { a.show(Page.APPS) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Text(a.t("Приложения", "Apps"))
                    }
                    OutlinedButton(
                        onClick = { a.drawer = true },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Text(a.t("Управление", "Controls"))
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            HomeSection(a.t("Избранное", "Favorites"))
        }
        if (starred.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ListItem(
                    headlineContent = {
                        Text(a.t("Пока нет избранных приложений", "No favorite apps yet"))
                    },
                    supportingContent = {
                        Text(
                            a.t(
                                "Откройте «Действия» у приложения в каталоге",
                                "Open an app’s Actions in the catalog"
                            )
                        )
                    }
                )
            }
        }
        items(starred, key = { "favorite:" + it.id }) { app ->
            LauncherAppCard(a, app)
        }
        if (shortcuts.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                HomeSection(a.t("Веб-ярлыки", "Web shortcuts"))
            }
            items(
                items = shortcuts.distinct(),
                key = { "shortcut:$it" },
                span = { GridItemSpan(maxLineSpan) }
            ) { url ->
                ShortcutRow(a, url, a.options.shortcutTitles[url].orEmpty())
            }
        }
        if (tiles.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                HomeSection(a.t("Показания с панели", "Panel readings"))
            }
            items(tiles, span = { GridItemSpan(maxLineSpan) }) { tile ->
                val age = (now.toInstant().toEpochMilli() - tile.updatedAt).coerceAtLeast(0)
                val ageLabel = if (tile.updatedAt > 0) {
                    if (age >= 60_000) {
                        a.t("${age / 60_000} мин назад", "${age / 60_000} min ago")
                    } else {
                        a.t("Меньше минуты назад", "Less than a minute ago")
                    }
                } else {
                    a.t("Время обновления неизвестно", "Update time unavailable")
                }
                ListItem(
                    headlineContent = {
                        Text(tile.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = { Text(ageLabel) },
                    trailingContent = {
                        Text(
                            tile.value,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun HomePanel(a: LauncherActivity, now: ZonedDateTime) {
    val locale = remember(a.options.locale) { Locale.forLanguageTag(a.options.locale) }
    val date = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    }
    val use24Hours = DateFormat.is24HourFormat(a)
    val time = remember(locale, use24Hours) {
        DateTimeFormatter.ofPattern(if (use24Hours) "HH:mm" else "h:mm a", locale)
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                now.format(date),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                now.format(time),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                Uri.parse(a.options.url).host.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Button(
                onClick = { a.show(Page.WEB) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(a.t("Открыть веб-панель", "Open web panel"))
            }
        }
    }
}

@Composable
private fun localClock(context: Context): ZonedDateTime {
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    DisposableEffect(context) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                now = ZonedDateTime.now()
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose { context.unregisterReceiver(receiver) }
    }
    return now
}

@Composable
private fun HomeSection(title: String) {
    Text(
        title,
        Modifier.padding(top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleMedium
    )
}

@Composable
private fun ShortcutRow(a: LauncherActivity, url: String, title: String) {
    val uri = remember(url) { Uri.parse(url) }
    val host = uri.host ?: url
    val path = uri.path.orEmpty().takeIf { it.isNotBlank() && it != "/" }
    ListItem(
        headlineContent = {
            Text(
                title.ifBlank { host },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = if (path != null || title.isNotBlank()) {
            {
                Text(
                    if (path == null) host else path,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            null
        },
        trailingContent = {
            Text(a.t("Открыть", "Open"), color = MaterialTheme.colorScheme.primary)
        },
        modifier = Modifier.clickable {
            a.show(Page.WEB)
            a.browser().load(url)
        }
    )
}
