package ru.fhnb.iotkiosk

import android.media.AudioManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable internal fun PanelIcon(icon: Int, description: String? = null) {
    Icon(painterResource(icon), description, Modifier.size(24.dp))
}

@Composable
internal fun DestinationRow(icon: Int, title: String, summary: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (summary.isEmpty()) null else ({ Text(summary, maxLines = 2) }),
        leadingContent = { PanelIcon(icon) },
        trailingContent = { PanelIcon(R.drawable.ic_panel_next) },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            leadingIconColor = MaterialTheme.colorScheme.primary,
            trailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    )
}

@Composable private fun QuickTile(icon: Int, label: String, modifier: Modifier, run: () -> Unit) {
    Surface(
        onClick = run,
        modifier = modifier.heightIn(min = 76.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelIcon(icon)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable internal fun ControlDrawer(a: LauncherActivity) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(360.dp, maxWidth - 36.dp)
        val title = a.t("Управление", "Controls")
        val close = a.t("Закрыть", "Close")
        AnimatedVisibility(a.drawer, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = .46f)).clickable {
                    a.drawer =
                        false
                }
            )
        }
        AnimatedVisibility(
            a.drawer,
            Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(220)) {
                it
            },
            exit = slideOutHorizontally(tween(180)) { it }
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
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        IconButton({
                            a.drawer = false
                        }) { PanelIcon(R.drawable.ic_panel_close, close) }
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Adjust(
                                    a.t("Яркость, %", "Brightness, %"),
                                    a.options.brightness,
                                    1..100
                                ) {
                                    a.applyOptions(a.options.copy(brightness = it))
                                }
                                val max = a.audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                var volume by remember {
                                    mutableIntStateOf(
                                        a.audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    )
                                }
                                if (max > 0 &&
                                    !a.audio.isVolumeFixed
                                ) {
                                    Adjust(
                                        a.t("Громкость", "Volume"),
                                        volume,
                                        0..max
                                    ) {
                                        runCatching {
                                            a.audio.setStreamVolume(
                                                AudioManager.STREAM_MUSIC,
                                                it,
                                                0
                                            )
                                            volume =
                                                it
                                        }
                                            .onFailure { err -> a.say(err.javaClass.simpleName) }
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuickTile(
                                R.drawable.ic_panel_refresh,
                                a.t("Обновить", "Reload"),
                                Modifier.weight(1f)
                            ) {
                                a.show(Page.WEB)
                                a.requestPage()
                            }
                            QuickTile(
                                R.drawable.ic_panel_assistant,
                                a.t("Ассистент", "Assistant"),
                                Modifier.weight(1f)
                            ) {
                                a.drawer = false
                                a.display.assistant()
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuickTile(
                                R.drawable.ic_panel_saver,
                                a.t("Заставка", "Screensaver"),
                                Modifier.weight(1f)
                            ) {
                                a.drawer = false
                                a.display.saver()
                            }
                            QuickTile(
                                R.drawable.ic_panel_moon,
                                a.t("Погасить экран", "Dim screen"),
                                Modifier.weight(1f)
                            ) {
                                a.drawer = false
                                a.display.black()
                            }
                        }
                        PageReloadSwitch(a)
                        DestinationRow(
                            R.drawable.ic_panel_apps,
                            a.t("Приложения", "Applications"),
                            ""
                        ) {
                            a.show(Page.APPS)
                        }
                        DestinationRow(R.drawable.ic_panel_wifi, "Wi-Fi", "") {
                            a.system(Settings.ACTION_WIFI_SETTINGS)
                        }
                        DestinationRow(
                            R.drawable.ic_panel_power,
                            a.t("Питание", "Power menu"),
                            ""
                        ) {
                            a.powerMenu()
                        }
                        a.options.shortcuts.forEach { url ->
                            DestinationRow(
                                R.drawable.ic_panel_web,
                                a.options.shortcutTitles[url].orEmpty().ifBlank {
                                    android.net.Uri.parse(url).host.orEmpty()
                                },
                                ""
                            ) {
                                a.show(Page.WEB)
                                a.browser().load(url)
                            }
                        }
                        a.presetList().keys().asSequence().sorted().forEach { name ->
                            DestinationRow(R.drawable.ic_panel_presets, name, "") {
                                a.gate {
                                    runCatching {
                                        a.usePreset(name)
                                        a.show(Page.WEB)
                                    }.onFailure { a.say(it.javaClass.simpleName) }
                                }
                            }
                        }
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
