package ru.fhnb.iotkiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
    val shortcuts = a.options.shortcuts.distinct()
    val tiles = a.dom.tiles()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(124.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HomePanel(a, now)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { a.show(Page.APPS) },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        PanelIcon(R.drawable.ic_panel_apps)
                        Spacer(Modifier.width(8.dp))
                        Text(a.t("Приложения", "Apps"), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { a.drawer = true },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        PanelIcon(R.drawable.ic_panel_controls)
                        Spacer(Modifier.width(8.dp))
                        Text(a.t("Управление", "Controls"), maxLines = 1)
                    }
                }
            }
        }
        if (tiles.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                HomeSection(a.t("Показания", "Readings"))
            }
            items(tiles) { tile ->
                val age = (now.toInstant().toEpochMilli() - tile.updatedAt).coerceAtLeast(0)
                val ageLabel = when {
                    tile.updatedAt <= 0 -> a.t("Время неизвестно", "Time unknown")
                    age >= 60_000 -> a.t("${age / 60_000} мин назад", "${age / 60_000} min ago")
                    else -> a.t("Только что", "Just now")
                }
                ReadingCard(tile.name, tile.value, ageLabel, stale = age >= 15 * 60_000) {
                    a.show(Page.WEB)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            HomeSection(a.t("Избранное", "Favorites"))
        }
        if (starred.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyHint(
                    a.t("Пока нет избранных приложений", "No favorite apps yet"),
                    a.t(
                        "Удерживайте приложение в каталоге и включите «В избранном»",
                        "Long-press an app in the catalog and turn on Favorite"
                    )
                ) { a.show(Page.APPS) }
            }
        }
        items(starred, key = { "favorite:" + it.id }) { app ->
            LauncherAppCard(a, app)
        }
        if (shortcuts.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                HomeSection(a.t("Закладки", "Bookmarks"))
            }
            items(items = shortcuts, key = { "shortcut:$it" }) { url ->
                ShortcutCard(a, url, a.options.shortcutTitles[url].orEmpty())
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
    val greeting = when (now.hour) {
        in 5..11 -> a.t("Доброе утро", "Good morning")
        in 12..17 -> a.t("Добрый день", "Good afternoon")
        in 18..22 -> a.t("Добрый вечер", "Good evening")
        else -> a.t("Доброй ночи", "Good night")
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(greeting, style = MaterialTheme.typography.titleMedium)
            Text(
                now.format(time),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            Text(
                now.format(date).replaceFirstChar { it.titlecase(locale) },
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.size(12.dp))
            Button(
                onClick = { a.show(Page.WEB) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                PanelIcon(R.drawable.ic_panel_web)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.t("Открыть веб-панель", "Open web panel"), maxLines = 1)
                    Text(
                        Uri.parse(a.options.url).host.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadingCard(
    name: String,
    value: String,
    age: String,
    stale: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                color = if (stale) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                age,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyHint(title: String, text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
        // The clock may be stale after the page was hidden while ticks were not delivered.
        now = ZonedDateTime.now()
        onDispose { context.unregisterReceiver(receiver) }
    }
    return now
}

@Composable
private fun HomeSection(title: String) {
    Text(
        title,
        Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleMedium
    )
}

@Composable
private fun ShortcutCard(a: LauncherActivity, url: String, title: String) {
    val uri = remember(url) { Uri.parse(url) }
    val host = uri.host ?: url
    Surface(
        onClick = {
            a.show(Page.WEB)
            a.browser().load(url)
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                painterResource(R.drawable.ic_panel_web),
                null,
                Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                title.ifBlank { host },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (title.isNotBlank()) {
                Text(
                    host,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
