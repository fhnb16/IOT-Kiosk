package ru.fhnb.iotkiosk

import android.media.AudioManager
import android.provider.Settings
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.PanelControls
import ru.fhnb.iotkiosk.features.PanelSplit

private val night =
    darkColorScheme(
        primary = Color(0xff9ee4c7), onPrimary = Color(0xff123c30), background = Color(0xff161918),
        secondaryContainer = Color(0xff303733), onSecondaryContainer = Color(0xffe6ece8),
        surface = Color(
            0xff202422
        ),
        surfaceVariant = Color(
            0xff2a2e2c
        ),
        onSurface = Color(0xffedf1ee), onSurfaceVariant = Color(0xffb7bfba)
    )
private val day = lightColorScheme(
    primary = Color(0xff16664e),
    background = Color(0xffeff2ef),
    secondaryContainer = Color(0xffdce4df),
    onSecondaryContainer = Color(0xff22342b),
    surface = Color(0xfffafbf9),
    surfaceVariant = Color(0xffe3e7e4),
    onSurface = Color(0xff202722)
)

@Composable internal fun PanelTheme(theme: String, content: @Composable () -> Unit) {
    val palette = when (theme) {
        "light" -> day
        "system" -> if (isSystemInDarkTheme()) night else day
        "amoled" -> night.copy(background = Color.Black, surface = Color.Black)
        else -> night
    }
    MaterialTheme(
        colorScheme = palette,
        shapes = Shapes(
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp)
        ),
        content = content
    )
}

@Composable internal fun PanelApp(a: LauncherActivity) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * a.options.scale / 100f)
    ) {
        PanelTheme(a.options.theme) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    when (a.page) {
                        Page.WEB -> BrowserScreen(a)

                        Page.HOME -> HomeScreen(a)

                        Page.APPS -> AppLibrary(a)

                        Page.SETTINGS -> SettingsScreen(a)

                        Page.RULES -> RulesScreen(a)

                        Page.DIAGNOSTICS -> DeviceScreen(a)

                        Page.SAFE -> SheetPage(a, a.t("Аварийный режим", "Recovery mode"), false) {
                            Text(
                                a.t(
                                    "Веб-движок и жесты приостановлены.",
                                    "Web engine and gestures are paused."
                                )
                            )
                            Text(a.prefs.getString("lastCrash", "").orEmpty())
                            Action(a.t("Вернуть системные настройки", "Restore system settings")) {
                                a.gate {
                                    runCatching {
                                        a.policy.rollback()
                                        a.deviceControls.restoreBrightness()
                                    }.onSuccess {
                                        a.say("OK")
                                    }.onFailure {
                                        a.say(it.localizedMessage ?: it.javaClass.simpleName)
                                    }
                                }
                            }
                            Action(a.t("Сбросить правила страницы", "Clear page rules")) {
                                a.gate {
                                    a.dom.replace(JSONObject())
                                    a.say("OK")
                                }
                            }
                            Action(a.t("Открыть панель", "Open panel")) {
                                a.gate { a.changeMode("PANEL") }
                            }
                        }
                    }
                    if (a.drawer && a.mode != "KIOSK") Drawer(a)
                }
            }
            PanelDialogs(a)
            BackHandler {
                when {
                    a.prompt.isNotEmpty() -> a.cancelPrompt()

                    a.display.back() -> Unit

                    a.drawer -> a.drawer = false

                    a.mode == "SAFEMODE" -> Unit

                    a.mode == "KIOSK" -> if (a.engine?.back() !=
                        true
                    ) {
                        a.gate { a.changeMode("PANEL") }
                    }

                    a.page == Page.WEB && a.engine?.back() == true -> Unit

                    a.page == Page.WEB && a.mode == "LAUNCHER" -> a.show(Page.HOME)

                    a.page == Page.WEB || a.page == Page.HOME -> a.drawer = true

                    a.page in listOf(Page.RULES, Page.DIAGNOSTICS) -> a.show(Page.SETTINGS)

                    else -> a.show(if (a.mode == "LAUNCHER") Page.HOME else Page.WEB)
                }
            }
        }
    }
}

@Composable private fun BrowserScreen(a: LauncherActivity) {
    Box(Modifier.fillMaxSize()) {
        if (a.browserVisible) {
            key(a.mode, a.options.gestures, a.browserGeneration) {
                AndroidView(factory = {
                    val browser = a.browser()
                    (browser.view.parent as? ViewGroup)?.removeView(browser.view)
                    FrameLayout(it).apply {
                        addView(browser.view, FrameLayout.LayoutParams(-1, -1))
                        if (a.mode != "KIOSK" && a.options.gestures) {
                            addView(
                                PanelControls(
                                    a,
                                    { a.drawer = true },
                                    {
                                        if (!browser.back()) {
                                            a.drawer =
                                                true
                                        }
                                    },
                                    {
                                        a.show(
                                            if (a.mode ==
                                                "LAUNCHER"
                                            ) {
                                                Page.HOME
                                            } else {
                                                Page.WEB
                                            }
                                        )
                                    },
                                    { a.display.assistant() },
                                    { a.display.black() }
                                ).view
                            )
                        }
                    }
                }, modifier = Modifier.fillMaxSize())
            }
        }
        if (a.mode != "KIOSK") {
            Surface(
                onClick = {
                    a.drawer = true
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = .94f),
                tonalElevation = 4.dp
            ) {
                Text(
                    a.t("Управление", "Controls"),
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable internal fun Title(name: String) {
    Text(
        name,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-.7).sp
    )
}

@Composable internal fun Section(name: String) {
    Text(
        name,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 16.dp)
    )
}

@Composable internal fun Action(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp)
    ) {
        Box(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(label)
        }
    }
}

@Composable internal fun SheetPage(
    a: LauncherActivity,
    title: String,
    back: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (back) {
            TextButton(onClick = {
                if (a.page in
                    listOf(Page.RULES, Page.DIAGNOSTICS)
                ) {
                    a.show(Page.SETTINGS)
                } else {
                    a.show(
                        if (a.mode ==
                            "LAUNCHER"
                        ) {
                            Page.HOME
                        } else {
                            Page.WEB
                        }
                    )
                }
            }) {
                Text(a.t("‹  Назад", "‹  Back"))
            }
        }
        Title(title)
        content()
        Spacer(Modifier.height(16.dp))
    }
}

@Composable private fun HomeScreen(a: LauncherActivity) {
    SheetPage(a, a.t("Дом", "Home"), false) {
        val color = MaterialTheme.colorScheme.primary.toArgb()
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.padding(20.dp)) {
                AndroidView(
                    factory = {
                        TextClock(it).apply {
                            textSize = 16f
                            format24Hour =
                                "EEEE, d MMMM"
                            format12Hour = format24Hour
                        }
                    },
                    update = { it.setTextColor(secondary) }
                )
                AndroidView(
                    factory = {
                        TextClock(it).apply {
                            textSize = 64f
                            fontFeatureSettings = "tnum"
                            format24Hour =
                                "HH:mm"
                            format12Hour = "h:mm a"
                        }
                    },
                    update = { it.setTextColor(color) }
                )
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text(
                    android.net.Uri.parse(a.options.url).host.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        a.show(Page.WEB)
                    },
                    shape = RoundedCornerShape(
                        8.dp
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(a.t("Открыть веб-панель", "Open web panel"))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { a.show(Page.APPS) }) { Text(a.t("Приложения", "Apps")) }
            OutlinedButton(onClick = { a.drawer = true }) { Text(a.t("Управление", "Controls")) }
        }
        a.apps.filter {
            it.component.flattenToString() in a.favorites
        }.forEach { app -> Action(app.label) { a.launchApp(app) } }
        a.options.shortcuts.forEach { url ->
            Action(url) {
                a.show(Page.WEB)
                a.browser().load(url)
            }
        }
        a.dom.tiles().forEach { tile -> Text(tile.name + "   " + tile.value, maxLines = 2) }
    }
}

@Composable private fun Drawer(a: LauncherActivity) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = .52f)).clickable {
                a.drawer =
                    false
            }
        )
        Surface(
            Modifier.align(
                Alignment.CenterEnd
            ).fillMaxHeight().width(
                (maxWidth * .82f).coerceIn(minOf(245.dp, maxWidth), minOf(420.dp, maxWidth))
            ),
            shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
        ) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Title(a.t("Панель", "Panel"))
                    TextButton(onClick = { a.drawer = false }) { Text("×", fontSize = 24.sp) }
                }
                Text(
                    "${a.mode}   ·   ${BuildConfig.FLAVOR}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Adjust(a.t("Яркость", "Brightness"), a.options.brightness, 1..100) {
                    a.applyOptions(a.options.copy(brightness = it))
                }
                val max = a.audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                var volume by remember {
                    mutableIntStateOf(a.audio.getStreamVolume(AudioManager.STREAM_MUSIC))
                }
                if (!a.audio.isVolumeFixed &&
                    max > 0
                ) {
                    Adjust(a.t("Громкость", "Volume"), volume, 0..max) {
                        runCatching {
                            a.audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0)
                            volume = it
                        }.onFailure { a.say(it.javaClass.simpleName) }
                    }
                }
                Action(a.t("Обновить страницу", "Reload page")) {
                    a.show(Page.WEB)
                    a.browser().reload()
                }
                Action(a.t("Заставка", "Screensaver")) {
                    a.drawer = false
                    a.display.saver()
                }
                Action(a.t("Погасить экран", "Dim screen")) {
                    a.drawer = false
                    a.display.black()
                }
                Action(a.t("Приложения", "Applications")) { a.show(Page.APPS) }
                a.presetList().keys().asSequence().sorted().forEach { name ->
                    Action(name) {
                        a.gate {
                            runCatching {
                                a.usePreset(name)
                                a.show(Page.WEB)
                            }.onFailure { a.say(it.javaClass.simpleName) }
                        }
                    }
                }
                a.options.shortcuts.forEach { url ->
                    Action(url) {
                        a.show(Page.WEB)
                        a.browser().load(url)
                    }
                }
                Action(a.t("Ассистент", "Assistant")) {
                    a.drawer = false
                    a.display.assistant()
                }
                Action(a.t("Меню питания", "Power menu")) { a.powerMenu() }
                Action(a.t("Настройки Wi-Fi", "Wi-Fi settings")) {
                    a.system(Settings.ACTION_WIFI_SETTINGS)
                }
                Button(onClick = {
                    a.gate { a.show(Page.SETTINGS) }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(a.t("Все настройки", "All settings"))
                }
                if (a.message.isNotBlank()) {
                    Text(
                        a.message,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable internal fun Adjust(label: String, value: Int, range: IntRange, save: (Int) -> Unit) {
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label)
            Text(current.roundToInt().toString())
        }
        Slider(
            value = current,
            onValueChange = { current = it },
            valueRange =
                range.first.toFloat()..range.last.toFloat(),
            onValueChangeFinished = {
                save(current.roundToInt())
            }
        )
    }
}
