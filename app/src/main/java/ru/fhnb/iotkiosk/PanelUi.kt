package ru.fhnb.iotkiosk

import android.media.AudioManager
import android.provider.Settings
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.PanelControls
import ru.fhnb.iotkiosk.features.PanelSplit

internal val night =
    darkColorScheme(
        primary = Color(0xff9ee4c7), onPrimary = Color(0xff123c30), background = Color(0xff161918),
        secondaryContainer = Color(0xff303733), onSecondaryContainer = Color(0xffe6ece8),
        surface = Color(
            0xff202422
        ),
        surfaceVariant = Color(
            0xff2a2e2c
        ),
        surfaceContainerLow = Color(0xff1d2420),
        surfaceContainer = Color(0xff232c26),
        surfaceContainerHigh = Color(0xff2b352d),
        surfaceContainerHighest = Color(0xff354038),
        primaryContainer = Color(0xff284f3d),
        onPrimaryContainer = Color(0xffc7edd6),
        outlineVariant = Color(0xff424e45),
        onSurface = Color(0xffedf1ee), onSurfaceVariant = Color(0xffb7bfba)
    )
internal val day = lightColorScheme(
    primary = Color(0xff16664e),
    background = Color(0xffeff2ef),
    secondaryContainer = Color(0xffdce4df),
    onSecondaryContainer = Color(0xff22342b),
    surface = Color(0xfffafbf9),
    surfaceVariant = Color(0xffe3e7e4),
    surfaceContainerLow = Color(0xfff1f5f0),
    surfaceContainer = Color(0xffe8eee8),
    surfaceContainerHigh = Color(0xffe0e8e1),
    primaryContainer = Color(0xffbfebd2),
    onPrimaryContainer = Color(0xff143c2e),
    onSurface = Color(0xff202722)
)

@Composable internal fun PanelTheme(options: Options, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme =
        remember(
            context,
            LocalConfiguration.current,
            options.theme,
            options.accentMode,
            options.accentColor
        ) {
            panelColorScheme(context, options)
        }
    val rootView = LocalView.current.rootView
    SideEffect {
        rootView.setBackgroundColor(colorScheme.background.toArgb())
    }
    MaterialTheme(
        colorScheme = colorScheme,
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
        PanelTheme(a.options) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    when (a.page) {
                        Page.WEB -> BrowserScreen(a)

                        Page.HOME -> LauncherHome(a)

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
                    if (a.mode != "KIOSK") ControlDrawer(a)
                }
            }
            PanelDialogs(a)
            BackHandler {
                when {
                    a.prompt.isNotEmpty() -> a.cancelPrompt()

                    a.display.back() -> Unit

                    a.drawer -> a.drawer = false

                    a.page == Page.SETTINGS && a.settingsSection.isNotEmpty() ->
                        a.settingsSection =
                            ""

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
        if (a.browserVisible && a.needsManualLoad) {
            Button(onClick = a::requestPage, modifier = Modifier.align(Alignment.Center)) {
                Text(a.t("Загрузить страницу", "Load page"))
            }
        } else if (a.browserVisible) {
            key(a.mode, a.options.gestures, a.browserGeneration) {
                AndroidView(factory = {
                    val browser = a.browser()
                    (browser.view.parent as? ViewGroup)?.removeView(browser.view)
                    if (a.mode != "KIOSK" && a.options.gestures) {
                        PanelControls(
                            a,
                            { a.drawer = true },
                            { if (!browser.back()) a.drawer = true },
                            { a.show(if (a.mode == "LAUNCHER") Page.HOME else Page.WEB) },
                            { a.display.assistant() },
                            { a.display.black() }
                        ).host(browser.view)
                    } else {
                        FrameLayout(it).apply { addView(browser.view) }
                    }
                }, modifier = Modifier.fillMaxSize())
            }
        }
        if (a.mode != "KIOSK" && a.browserVisible) {
            androidx.compose.material3.FilledTonalIconButton(
                onClick = { a.drawer = true },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(48.dp)
            ) { PanelIcon(R.drawable.ic_panel_controls, a.t("Управление", "Controls")) }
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
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 16.dp)
    )
}

@Composable internal fun Action(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.primary,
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SheetPage(
    a: LauncherActivity,
    title: String,
    back: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        androidx.compose.material3.TopAppBar(
            title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            navigationIcon = {
                if (back) {
                    androidx.compose.material3.IconButton(onClick = {
                        when {
                            a.page == Page.SETTINGS && a.settingsSection.isNotEmpty() ->
                                a.settingsSection =
                                    ""

                            a.page in listOf(Page.RULES, Page.DIAGNOSTICS) -> a.show(Page.SETTINGS)

                            else -> a.show(if (a.mode == "LAUNCHER") Page.HOME else Page.WEB)
                        }
                    }) { PanelIcon(R.drawable.ic_panel_back, a.t("Назад", "Back")) }
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0)
        )
        key(a.page, a.settingsSection) {
            Column(
                Modifier.fillMaxSize().verticalScroll(
                    rememberScrollState()
                ).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                content()
                Spacer(Modifier.height(24.dp))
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
