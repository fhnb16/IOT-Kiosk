package ru.fhnb.iotkiosk

import android.media.AudioManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun PanelIcon(icon: Int, description: String? = null) {
    Icon(painterResource(icon), description, Modifier.size(24.dp))
}

@Composable
internal fun DestinationRow(icon: Int, title: String, summary: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (summary.isEmpty()) {
            null
        } else {
            ({ Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) })
        },
        leadingContent = { PanelIcon(icon) },
        trailingContent = { PanelIcon(R.drawable.ic_panel_next) },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            leadingIconColor = MaterialTheme.colorScheme.primary,
            trailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    )
}

@Composable private fun QuickTile(icon: Int, label: String, modifier: Modifier, run: () -> Unit) {
    Surface(
        onClick = run,
        modifier = modifier.heightIn(min = 80.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                painterResource(icon),
                null,
                Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable private fun DrawerLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium
    )
}

@Composable internal fun ControlDrawer(a: LauncherActivity) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(360.dp, maxWidth - 36.dp)
        val title = a.t("Управление", "Controls")
        val close = a.t("Закрыть", "Close")
        LaunchedEffect(a.drawer) { if (a.drawer) a.drawerSnap = false }
        val snap = a.drawerSnap
        AnimatedVisibility(
            a.drawer,
            enter = fadeIn(tween(160)),
            exit = if (snap) ExitTransition.None else fadeOut(tween(140))
        ) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = .46f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { a.drawer = false }
            )
        }
        AnimatedVisibility(
            a.drawer,
            Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(220)) { it },
            exit = if (snap) ExitTransition.None else slideOutHorizontally(tween(180)) { it }
        ) {
            Surface(
                Modifier.width(width).fillMaxHeight().semantics { paneTitle = title },
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    var drag by remember { mutableFloatStateOf(0f) }
                    Row(
                        Modifier.fillMaxWidth().pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { drag = 0f },
                                onDragEnd = { if (drag > 48.dp.toPx()) a.drawer = false }
                            ) { _, delta -> drag += delta }
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            title,
                            Modifier.weight(1f).padding(start = 4.dp),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        IconButton({ a.drawer = false }) {
                            PanelIcon(R.drawable.ic_panel_close, close)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DrawerLevels(a)
                        DrawerTiles(a)
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                PageReloadSwitch(a)
                            }
                        }
                        DrawerLinks(a)
                    }
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            a.gate {
                                a.settingsSection = ""
                                a.show(Page.SETTINGS)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) {
                        PanelIcon(R.drawable.ic_panel_settings)
                        Spacer(Modifier.width(8.dp))
                        Text(a.t("Настройки", "Settings"))
                    }
                }
            }
        }
    }
}

@Composable private fun DrawerLevels(a: LauncherActivity) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Preview the window backlight while dragging, store the value when released.
            SliderSetting(
                a.t("Яркость", "Brightness"),
                a.options.brightness,
                1..100,
                step = 5,
                format = { "$it %" },
                onLive = { level ->
                    a.window.attributes = a.window.attributes.apply {
                        screenBrightness = level / 100f
                    }
                }
            ) { a.applyOptions(a.options.copy(brightness = it)) }
            val max = a.audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            // Re-read each time the drawer opens: hardware keys may have changed the level.
            var volume by remember(a.drawer) {
                mutableIntStateOf(a.audio.getStreamVolume(AudioManager.STREAM_MUSIC))
            }
            if (max > 0 && !a.audio.isVolumeFixed) {
                SliderSetting(
                    a.t("Громкость", "Volume"),
                    volume,
                    0..max,
                    format = { if (it == 0) a.t("Без звука", "Muted") else "$it / $max" }
                ) {
                    runCatching {
                        a.audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0)
                        volume = it
                    }.onFailure { err -> a.say(err.javaClass.simpleName) }
                }
            }
        }
    }
}

@Composable private fun DrawerTiles(a: LauncherActivity) {
    val tiles = buildList {
        if (a.mode == "LAUNCHER" && a.page != Page.HOME) {
            add(Triple(R.drawable.ic_panel_home, a.t("Домой", "Home")) { a.show(Page.HOME) })
        }
        add(
            Triple(R.drawable.ic_panel_refresh, a.t("Обновить", "Reload")) {
                a.show(Page.WEB)
                a.requestPage()
            }
        )
        add(
            Triple(R.drawable.ic_panel_assistant, a.t("Ассистент", "Assistant")) {
                // The assistant blurs a snapshot of the screen, so the drawer leaves at once.
                a.drawerSnap = true
                a.drawer = false
                a.display.assistant(settleMs = 120)
            }
        )
        add(
            Triple(R.drawable.ic_panel_saver, a.t("Заставка", "Screensaver")) {
                a.drawer = false
                a.display.saver()
            }
        )
        add(
            Triple(R.drawable.ic_panel_moon, a.t("Погасить экран", "Screen off")) {
                a.drawer = false
                a.display.black()
            }
        )
    }
    tiles.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (icon, label, run) -> QuickTile(icon, label, Modifier.weight(1f), run) }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable private fun DrawerLinks(a: LauncherActivity) {
    DrawerLabel(a.t("Система", "System"))
    DestinationRow(R.drawable.ic_panel_apps, a.t("Приложения", "Applications"), "") {
        a.show(Page.APPS)
    }
    DestinationRow(R.drawable.ic_panel_wifi, "Wi-Fi", "") {
        a.system(Settings.ACTION_WIFI_SETTINGS)
    }
    DestinationRow(R.drawable.ic_panel_power, a.t("Питание", "Power menu"), "") {
        a.powerMenu()
    }
    if (a.options.shortcuts.isNotEmpty()) {
        DrawerLabel(a.t("Закладки", "Bookmarks"))
        a.options.shortcuts.forEach { url ->
            val host = android.net.Uri.parse(url).host.orEmpty()
            DestinationRow(
                R.drawable.ic_panel_web,
                a.options.shortcutTitles[url].orEmpty().ifBlank { host },
                if (a.options.shortcutTitles[url].isNullOrBlank()) "" else host
            ) {
                a.show(Page.WEB)
                a.browser().load(url)
            }
        }
    }
    val presets = a.presetList().keys().asSequence().sorted().toList()
    if (presets.isNotEmpty()) {
        DrawerLabel(a.t("Пресеты", "Presets"))
        presets.forEach { name ->
            DestinationRow(R.drawable.ic_panel_presets, name, "") {
                a.gate {
                    runCatching {
                        a.usePreset(name)
                        a.show(Page.WEB)
                        a.say(a.t("Пресет «$name» применён", "Preset “$name” applied"))
                    }.onFailure { a.say(it.javaClass.simpleName) }
                }
            }
        }
    }
}
