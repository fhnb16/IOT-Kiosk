package ru.fhnb.iotkiosk

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.PanelControls
import ru.fhnb.iotkiosk.features.panelPrefs

internal val night =
    darkColorScheme(
        primary = Color(0xff9ee4c7), onPrimary = Color(0xff123c30), background = Color(0xff161918),
        secondaryContainer = Color(0xff303733), onSecondaryContainer = Color(0xffe6ece8),
        surface = Color(0xff202422),
        surfaceVariant = Color(0xff2a2e2c),
        surfaceContainerLowest = Color(0xff111412),
        surfaceContainerLow = Color(0xff1d2420),
        surfaceContainer = Color(0xff232c26),
        surfaceContainerHigh = Color(0xff2b352d),
        surfaceContainerHighest = Color(0xff354038),
        primaryContainer = Color(0xff284f3d),
        onPrimaryContainer = Color(0xffc7edd6),
        outline = Color(0xff7d8a81),
        outlineVariant = Color(0xff424e45),
        onSurface = Color(0xffedf1ee), onSurfaceVariant = Color(0xffb7bfba)
    )
internal val day = lightColorScheme(
    primary = Color(0xff16664e),
    onPrimary = Color.White,
    background = Color(0xffeff2ef),
    secondaryContainer = Color(0xffdce4df),
    onSecondaryContainer = Color(0xff22342b),
    surface = Color(0xfffafbf9),
    surfaceVariant = Color(0xffe3e7e4),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xfff1f5f0),
    surfaceContainer = Color(0xffe8eee8),
    surfaceContainerHigh = Color(0xffe0e8e1),
    surfaceContainerHighest = Color(0xffd8e1da),
    primaryContainer = Color(0xffbfebd2),
    onPrimaryContainer = Color(0xff143c2e),
    outline = Color(0xff6f7a72),
    outlineVariant = Color(0xffc3cdc5),
    onSurface = Color(0xff202722),
    onSurfaceVariant = Color(0xff4a554e)
)

/**
 * [paintWindow] fills the window with the theme background. Translucent windows such as the
 * assistant sheet pass false: the fill hid the app underneath and looked like the whole panel.
 */
@Composable internal fun PanelTheme(
    options: Options,
    paintWindow: Boolean = true,
    content: @Composable () -> Unit
) {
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
        if (paintWindow) rootView.setBackgroundColor(colorScheme.background.toArgb())
    }
    MaterialTheme(
        colorScheme = colorScheme,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(28.dp)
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
                        Page.SAFE -> SafeScreen(a)
                    }
                    if (a.mode != "KIOSK") ControlDrawer(a)
                    PanelSnackbar(a, Modifier.align(Alignment.BottomCenter))
                }
            }
            PanelDialogs(a)
            BackHandler {
                when {
                    a.prompt.isNotEmpty() -> a.cancelPrompt()

                    a.display.back() -> Unit

                    a.drawer -> a.drawer = false

                    a.page == Page.SETTINGS && a.settingsSection.isNotEmpty() ->
                        a.settingsSection = ""

                    a.mode == "SAFEMODE" -> Unit

                    a.mode == "KIOSK" -> if (a.engine?.back() != true) {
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

/** In-app replacement for toasts: readable on the panel, themed and dismissible by touch. */
@Composable private fun PanelSnackbar(a: LauncherActivity, modifier: Modifier) {
    val notice = a.notice
    var text by remember { mutableStateOf("") }
    if (notice != null) text = notice.text
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            delay(if (notice.text.length > 60) 5_000 else 3_200)
            if (a.notice?.id == notice.id) a.notice = null
        }
    }
    AnimatedVisibility(
        notice != null,
        modifier.padding(start = 16.dp, end = 16.dp, bottom = 40.dp),
        enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { it / 2 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 2 }
    ) {
        Surface(
            onClick = { a.notice = null },
            modifier = Modifier.widthIn(max = 560.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 6.dp
        ) {
            Text(
                text,
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable private fun SafeScreen(a: LauncherActivity) {
    var clearRules by remember { mutableStateOf(false) }
    SheetPage(a, a.t("Аварийный режим", "Recovery mode"), false) {
        SettingsGroup {
            StatusLine(
                false,
                a.t(
                    "Веб-движок и жесты приостановлены после повторных сбоев",
                    "Web engine and gestures are paused after repeated crashes"
                )
            )
            val crash = a.prefs.getString("lastCrash", "").orEmpty()
            if (crash.isNotBlank()) Hint(a.t("Последняя ошибка · ", "Last error · ") + crash)
        }
        SettingsGroup(a.t("Восстановление", "Recovery")) {
            Action(
                a.t("Вернуть системные настройки", "Restore system settings"),
                R.drawable.ic_panel_device
            ) {
                a.gate {
                    runCatching {
                        a.policy.rollback()
                        a.deviceControls.restoreBrightness()
                    }.onSuccess {
                        a.say(a.t("Системные настройки восстановлены", "System settings restored"))
                    }.onFailure {
                        a.say(it.localizedMessage ?: it.javaClass.simpleName)
                    }
                }
            }
            Action(
                a.t("Сбросить правила страницы", "Clear page rules"),
                R.drawable.ic_panel_rules,
                destructive = true
            ) { clearRules = true }
        }
        Button(
            onClick = { a.gate { a.changeMode("PANEL") } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) { Text(a.t("Вернуться в режим панели", "Return to panel mode")) }
    }
    if (clearRules) {
        ConfirmDialog(
            a.t("Сбросить правила страницы?", "Clear page rules?"),
            a.t(
                "Скрытые элементы, привязки данных и свой CSS будут удалены.",
                "Hidden elements, data bindings and custom CSS will be removed."
            ),
            a.t("Сбросить", "Clear"),
            onDismiss = { clearRules = false }
        ) {
            a.gate {
                a.dom.replace(JSONObject())
                a.say(a.t("Правила сброшены", "Rules cleared"))
            }
        }
    }
}

@Composable private fun BrowserScreen(a: LauncherActivity) {
    Box(Modifier.fillMaxSize()) {
        if (a.browserVisible && a.needsManualLoad) {
            ManualLoad(a, Modifier.align(Alignment.Center))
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
        // The pill and the droplet already open the drawer. Without them keep a visible button,
        // so the page corner stays free whenever another path to the controls exists.
        val prefs = a.panelPrefs
        val gestureControls = a.options.gestures &&
            (prefs.getBoolean("pill", true) || prefs.getBoolean("drop", true))
        if (a.mode != "KIOSK" && a.browserVisible && !gestureControls) {
            androidx.compose.material3.FilledTonalIconButton(
                onClick = { a.drawer = true },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(48.dp)
            ) { PanelIcon(R.drawable.ic_panel_controls, a.t("Управление", "Controls")) }
        }
    }
}

@Composable private fun ManualLoad(a: LauncherActivity, modifier: Modifier) {
    Column(
        modifier.padding(24.dp).widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painterResource(R.drawable.ic_panel_web),
            null,
            Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            a.t("Страница выгружена из памяти", "The page was unloaded from memory"),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Text(
            a.t(
                "Android освободил память. Загрузите страницу снова или включите автообновление.",
                "Android reclaimed memory. Load the page again or turn on auto-reload."
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Button(onClick = a::requestPage, modifier = Modifier.heightIn(min = 48.dp)) {
            PanelIcon(R.drawable.ic_panel_refresh)
            Spacer(Modifier.width(8.dp))
            Text(a.t("Загрузить страницу", "Load page"))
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
    GroupTitle(name)
}

@Composable internal fun Action(
    label: String,
    icon: Int? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = tint,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                PanelIcon(icon)
                Spacer(Modifier.width(12.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge)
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
                                a.settingsSection = ""

                            a.page in listOf(Page.RULES, Page.DIAGNOSTICS) -> a.show(Page.SETTINGS)

                            else -> a.show(if (a.mode == "LAUNCHER") Page.HOME else Page.WEB)
                        }
                    }) { PanelIcon(R.drawable.ic_panel_back, a.t("Назад", "Back")) }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            windowInsets = WindowInsets(0, 0, 0, 0)
        )
        key(a.page, a.settingsSection) {
            // Long rows are hard to scan in landscape, so the content keeps a readable width.
            Box(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    content()
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

@Composable internal fun Adjust(label: String, value: Int, range: IntRange, save: (Int) -> Unit) {
    SliderSetting(label, value, range, save = save)
}
