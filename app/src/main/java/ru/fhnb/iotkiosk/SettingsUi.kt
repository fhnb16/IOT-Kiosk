package ru.fhnb.iotkiosk

import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.PanelNavigation

@Composable internal fun Choices(
    label: String,
    names: List<Pair<String, String>>,
    current: String,
    select: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        SettingRow(
            label,
            names.find { it.first == current }?.second ?: current,
            trailing = R.drawable.ic_panel_expand
        ) { open = true }
        DropdownMenu(open, { open = false }) {
            names.forEach { (value, title) ->
                DropdownMenuItem(
                    text = { Text(title) },
                    trailingIcon = if (value == current) {
                        { PanelIcon(R.drawable.ic_panel_check) }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        select(value)
                    }
                )
            }
        }
    }
}

@Composable internal fun Toggle(
    label: String,
    enabled: Boolean,
    summary: String? = null,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (!summary.isNullOrBlank()) Hint(summary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(enabled, onCheckedChange = null)
    }
}

@Composable internal fun PageReloadSwitch(a: LauncherActivity) {
    Toggle(
        a.t("Автообновление страницы", "Auto-reload page"),
        a.autoReload,
        a.t(
            "Повторять загрузку при ошибке и после восстановления сети",
            "Retry after errors and when the network returns"
        ),
        a::changeAutoReload
    )
}

private data class SettingDestination(
    val key: String,
    val title: String,
    val icon: Int,
    val summary: String
)

private data class ShortcutDraft(val url: String, val title: String, val fetchTitle: Boolean)

internal fun LauncherActivity.modeName(mode: String) = when (mode) {
    "LAUNCHER" -> t("Рабочий стол", "Launcher")
    "KIOSK" -> t("Киоск", "Kiosk")
    "SAFEMODE" -> t("Аварийный", "Recovery")
    else -> t("Панель", "Panel")
}

internal fun engineName() = if (BuildConfig.FLAVOR == "gecko") "GeckoView" else "WebView"

@Composable internal fun SettingsScreen(a: LauncherActivity) {
    val o = a.options
    val themeName = when (o.theme) {
        "light" -> a.t("Светлая", "Light")
        "system" -> a.t("Системная", "System")
        "amoled" -> "AMOLED"
        else -> a.t("Тёмная", "Dark")
    }
    val destinations = listOf(
        SettingDestination(
            "web",
            a.t("Страница", "Web panel"),
            R.drawable.ic_panel_web,
            android.net.Uri.parse(o.url).host.orEmpty()
        ),
        SettingDestination(
            "screen",
            a.t("Экран", "Display"),
            R.drawable.ic_panel_display,
            a.t("Сон, ночной режим, яркость и пробуждение", "Sleep, night mode, brightness, wake")
        ),
        SettingDestination(
            "gestures",
            a.t("Навигация", "Navigation"),
            R.drawable.ic_panel_touch,
            a.t("Краевые жесты, капля и полоска", "Edge gestures, droplet and handle")
        ),
        SettingDestination(
            "assistant",
            a.t("Ассистент", "Assistant"),
            R.drawable.ic_panel_assistant,
            a.t("Страница и высота окна", "Page and sheet height")
        ),
        SettingDestination(
            "saver",
            a.t("Заставка", "Screensaver"),
            R.drawable.ic_panel_saver,
            a.t("Часы, данные и фотографии", "Clock, readings and photos")
        ),
        SettingDestination(
            "weather",
            a.t("Погода", "Weather"),
            R.drawable.ic_panel_weather,
            a.t("Город и источник прогноза", "City and provider")
        ),
        SettingDestination(
            "appearance",
            a.t("Оформление", "Appearance"),
            R.drawable.ic_panel_theme,
            themeName + " · " + if (o.locale == "ru") "Русский" else "English"
        ),
        SettingDestination(
            "kiosk",
            a.t("Режим и доступ", "Mode and access"),
            R.drawable.ic_panel_lock,
            a.modeName(a.mode) + " · " + if (remember(a.prompt) { a.pin.configured }) {
                a.t("PIN задан", "PIN set")
            } else {
                a.t("без PIN", "no PIN")
            }
        ),
        SettingDestination(
            "profiles",
            a.t("Профили", "Profiles"),
            R.drawable.ic_panel_presets,
            a.t("Пресеты, импорт и экспорт", "Presets, import and export")
        ),
        SettingDestination(
            "lan",
            a.t("Локальная сеть", "Local network"),
            R.drawable.ic_panel_lan,
            if (a.lanInfo.isBlank()) {
                a.t("Управление с компьютера", "Manage from your computer")
            } else {
                a.t("Доступ открыт", "Access is open")
            }
        ),
        SettingDestination(
            "updates",
            a.t("Обновления", "Updates"),
            R.drawable.ic_panel_update,
            a.release?.let { a.t("Доступна версия ", "Version available · ") + it.name }
                ?: (a.t("Версия ", "Version ") + BuildConfig.VERSION_NAME)
        ),
        SettingDestination(
            "device",
            a.t("Устройство", "Device"),
            R.drawable.ic_panel_device,
            android.os.Build.MODEL
        )
    )
    val section = a.settingsSection
    val current = destinations.find { it.key == section }
    SheetPage(a, current?.title ?: a.t("Настройки", "Settings")) {
        when (section) {
            "" -> {
                listOf(
                    a.t("Панель", "Panel") to destinations.take(4),
                    a.t("Персонализация", "Personalization") to destinations.subList(4, 7),
                    a.t("Система", "System") to destinations.drop(7)
                ).forEach { (heading, items) ->
                    SettingsGroup(
                        heading,
                        padding = androidx.compose.foundation.layout.PaddingValues(4.dp)
                    ) {
                        items.forEach { item ->
                            DestinationRow(item.icon, item.title, item.summary) {
                                if (item.key == "device") {
                                    a.show(Page.DIAGNOSTICS)
                                } else {
                                    a.settingsSection = item.key
                                }
                            }
                        }
                    }
                }
                Hint(
                    "IOT Kiosk ${BuildConfig.VERSION_NAME} · ${engineName()} · " +
                        "Android ${android.os.Build.VERSION.RELEASE}",
                    Modifier.fillMaxWidth().padding(top = 16.dp)
                )
            }

            "web" -> WebSettings(a)

            "appearance" -> AppearanceSettings(a)

            "kiosk" -> KioskSettings(a)

            "profiles" -> {
                Presets(a)
                SettingsGroup(a.t("Файл настроек", "Settings file")) {
                    Hint(
                        a.t(
                            "Файл содержит настройки, правила страницы и параметры экрана. " +
                                "PIN, пароли и cookie в него не попадают.",
                            "The file contains settings, page rules and display options. " +
                                "PIN, passwords and cookies are not included."
                        )
                    )
                    Action(
                        a.t("Экспортировать в файл", "Export to file"),
                        R.drawable.ic_panel_storage
                    ) { a.exportFile() }
                    Action(
                        a.t("Импортировать из файла", "Import from file"),
                        R.drawable.ic_panel_storage
                    ) { a.importFile() }
                }
            }

            "lan" -> LanSettings(a)

            "updates" -> UpdateSettings(a)

            else -> a.display.SettingsContent(section)
        }
    }
}

@Composable private fun WebSettings(a: LauncherActivity) {
    val o = a.options
    var url by remember(o.url) { mutableStateOf(o.url) }
    var shortcutAddress by remember { mutableStateOf("") }
    var shortcuts by remember(o.shortcuts, o.shortcutTitles) {
        mutableStateOf(
            o.shortcuts.map { address ->
                val title = o.shortcutTitles[address].orEmpty()
                ShortcutDraft(address, title, title.isBlank())
            }
        )
    }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var ua by remember(o.customUa) { mutableStateOf(o.customUa) }
    var identity by remember(o.uaMode) { mutableStateOf(o.uaMode) }
    val dirty = url.trim() != o.url ||
        shortcuts.map { it.url to it.title.trim() } !=
        o.shortcuts.map { it to o.shortcutTitles[it].orEmpty() }

    fun addBookmark() {
        val address = runCatching { httpsAddress(shortcutAddress) }.getOrNull()
        failed = true
        when {
            address == null -> message = a.t(
                "Введите корректный HTTPS-адрес.",
                "Enter a valid HTTPS URL."
            )

            shortcuts.any { it.url == address } -> message = a.t(
                "Эта ссылка уже добавлена.",
                "This bookmark is already added."
            )

            else -> {
                shortcuts = shortcuts + ShortcutDraft(address, "", true)
                shortcutAddress = ""
                message = ""
                failed = false
            }
        }
    }

    fun save() {
        val address = runCatching { httpsAddress(url) }.getOrNull()
        if (address == null) {
            failed = true
            message = a.t(
                "Стартовый адрес должен быть корректным HTTPS-адресом.",
                "The start address must be a valid HTTPS URL."
            )
            return
        }
        saving = true
        failed = false
        message = a.t("Получаем названия страниц…", "Fetching page titles…")
        scope.launch {
            val titleErrors = mutableMapOf<String, String>()
            val resolved = shortcuts.map { draft ->
                if (!draft.fetchTitle) {
                    draft
                } else {
                    try {
                        val title = fetchPageTitle(draft.url)
                        if (title.isNullOrBlank()) {
                            draft
                        } else {
                            draft.copy(
                                title = title,
                                fetchTitle = false
                            )
                        }
                    } catch (e: IOException) {
                        titleErrors[draft.url] = e.javaClass.simpleName
                        draft
                    } catch (e: IllegalArgumentException) {
                        titleErrors[draft.url] = e.javaClass.simpleName
                        draft
                    } catch (e: SecurityException) {
                        titleErrors[draft.url] = e.javaClass.simpleName
                        draft
                    }
                }
            }
            val titles = resolved.filter { !it.fetchTitle && it.title.isNotBlank() }
                .associate { it.url to it.title.trim() }
            a.applyOptions(
                a.options.copy(
                    url = address,
                    shortcuts = resolved.map { it.url },
                    shortcutTitles = titles
                )
            )
            shortcuts = resolved
            saving = false
            val missing = resolved.filter { it.fetchTitle }
            failed = missing.isNotEmpty()
            message = if (failed) {
                val summary = missing.joinToString { draft ->
                    val host = android.net.Uri.parse(draft.url).host.orEmpty()
                    titleErrors[draft.url]?.let { "$host ($it)" } ?: host
                }
                a.t(
                    "Сохранено, но названия не получены: $summary. " +
                        "Проверьте сеть или задайте их вручную.",
                    "Saved, but titles weren't fetched: $summary. " +
                        "Check the network or enter them manually."
                )
            } else {
                a.t("Изменения сохранены", "Changes saved")
            }
        }
    }

    SettingsGroup(a.t("Стартовая страница", "Start page")) {
        OutlinedTextField(
            url,
            { url = it.take(2048) },
            label = { Text(a.t("HTTPS-адрес", "HTTPS address")) },
            enabled = !saving,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        PageReloadSwitch(a)
    }
    SettingsGroup(a.t("Закладки", "Bookmarks")) {
        Hint(
            a.t(
                "Закладки видны на главном экране и в шторке. Название загрузится " +
                    "при сохранении, его можно изменить.",
                "Bookmarks appear on Home and in the drawer. Titles are fetched on save " +
                    "and can be edited."
            )
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                shortcutAddress,
                { shortcutAddress = it.take(2048) },
                label = { Text(a.t("Новая закладка", "New bookmark")) },
                placeholder = { Text("https://") },
                enabled = !saving,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { addBookmark() }),
                modifier = Modifier.weight(1f)
            )
            FilledTonalIconButton(
                enabled = !saving && shortcuts.size < 16 && shortcutAddress.isNotBlank(),
                onClick = ::addBookmark,
                modifier = Modifier.size(48.dp)
            ) { PanelIcon(R.drawable.ic_panel_add, a.t("Добавить", "Add")) }
        }
        if (shortcuts.isEmpty()) Hint(a.t("Закладок пока нет", "No bookmarks yet"))
        shortcuts.forEachIndexed { index, shortcut ->
            BookmarkEditor(
                a,
                shortcut,
                enabled = !saving,
                first = index == 0,
                last = index == shortcuts.lastIndex,
                onTitle = { title ->
                    shortcuts = shortcuts.toMutableList().also {
                        it[index] =
                            shortcut.copy(title = title.take(120), fetchTitle = title.isBlank())
                    }
                },
                onMove = { delta ->
                    shortcuts = shortcuts.toMutableList().also {
                        it.add(index + delta, it.removeAt(index))
                    }
                },
                onRemove = { shortcuts = shortcuts.filterIndexed { item, _ -> item != index } }
            )
        }
    }
    if (message.isNotBlank()) {
        Text(
            message,
            color = if (failed) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
            style = MaterialTheme.typography.bodySmall
        )
    }
    if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
    Button(
        enabled = !saving && (dirty || shortcuts.any { it.fetchTitle }),
        onClick = ::save,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) {
        Text(
            when {
                saving -> a.t("Сохраняем…", "Saving…")
                dirty -> a.t("Сохранить изменения", "Save changes")
                shortcuts.any { it.fetchTitle } -> a.t("Получить названия", "Fetch titles")
                else -> a.t("Всё сохранено", "All changes saved")
            }
        )
    }
    SettingsGroup(a.t("Отображение", "Display")) {
        SliderSetting(
            a.t("Масштаб страницы", "Page scale"),
            o.pageScale,
            Options.PAGE_SCALE,
            step = 5,
            format = { "$it %" }
        ) { a.applyOptions(a.options.copy(pageScale = it)) }
        Hint(
            a.t(
                "Меньше — на экран помещается больше: страница раскладывается шире и рисуется мельче.",
                "Lower fits more on screen: the page lays out wider and is drawn smaller."
            )
        )
        SliderSetting(
            a.t("Размер текста страницы", "Page text size"),
            o.zoom,
            Options.TEXT_ZOOM,
            step = 5,
            format = { "$it %" }
        ) { a.applyOptions(a.options.copy(zoom = it)) }
    }
    SettingsGroup(a.t("Версия сайта", "Site version")) {
        ChipChoice(
            a.t("Браузер представляется как", "The browser identifies as"),
            listOf(
                "android" to a.t("Телефон", "Phone"),
                "tablet" to a.t("Планшет", "Tablet"),
                "desktop" to a.t("Компьютер", "Desktop"),
                "custom" to a.t("Свой User-Agent", "Custom User-Agent")
            ),
            identity
        ) {
            identity = it
            if (it != "custom") a.applyOptions(a.options.copy(uaMode = it))
        }
        Hint(
            when (identity) {
                "tablet" -> a.t(
                    "Сайты получают планшетную вёрстку, если она у них есть.",
                    "Sites serve their tablet layout when they have one."
                )

                "desktop" -> a.t(
                    "Полная версия сайта, как на компьютере. Обычно требует меньшего масштаба.",
                    "The full desktop site. Usually needs a lower page scale."
                )

                "custom" -> a.t(
                    "Строка отправляется сайтам как есть.",
                    "The string is sent to sites as is."
                )

                else -> a.t(
                    "Мобильная версия, как в браузере телефона.",
                    "The mobile site, as in a phone browser."
                )
            } + " " + a.t("Страница перезагрузится.", "The page reloads.")
        )
        if (identity == "custom") {
            val valid = ua.isNotBlank() && ua.all { it.code in 32..126 }
            OutlinedTextField(
                ua,
                { ua = it.take(512) },
                label = { Text("User-Agent") },
                isError = ua.isNotEmpty() && !valid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                enabled = valid && (o.uaMode != "custom" || ua != o.customUa),
                onClick = { a.applyOptions(a.options.copy(uaMode = "custom", customUa = ua)) }
            ) { Text(a.t("Применить User-Agent", "Apply User-Agent")) }
        }
    }
    SettingsGroup(padding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
        DestinationRow(
            R.drawable.ic_panel_rules,
            a.t("Стили и правила", "Styles and rules"),
            a.t("Свой CSS, скрытие элементов и данные", "Custom CSS, hidden elements and data")
        ) { a.show(Page.RULES) }
    }
}

@Composable private fun BookmarkEditor(
    a: LauncherActivity,
    shortcut: ShortcutDraft,
    enabled: Boolean,
    first: Boolean,
    last: Boolean,
    onTitle: (String) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 4.dp)) {
            OutlinedTextField(
                value = shortcut.title,
                enabled = enabled,
                onValueChange = onTitle,
                label = { Text(a.t("Название", "Title")) },
                placeholder = { Text(android.net.Uri.parse(shortcut.url).host.orEmpty()) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(end = 8.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    shortcut.url,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(enabled = enabled && !first, onClick = { onMove(-1) }) {
                    PanelIcon(R.drawable.ic_panel_up, a.t("Выше", "Move up"))
                }
                IconButton(enabled = enabled && !last, onClick = { onMove(1) }) {
                    PanelIcon(R.drawable.ic_panel_down, a.t("Ниже", "Move down"))
                }
                IconButton(enabled = enabled, onClick = onRemove) {
                    Icon(
                        painterResource(R.drawable.ic_panel_delete),
                        a.t("Удалить закладку", "Remove bookmark"),
                        Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable private fun AppearanceSettings(a: LauncherActivity) {
    val o = a.options
    var showAccentColorPicker by remember { mutableStateOf(false) }
    SettingsGroup(a.t("Цвета", "Colors")) {
        ChipChoice(
            a.t("Тема", "Theme"),
            listOf(
                "dark" to a.t("Тёмная", "Dark"),
                "light" to a.t("Светлая", "Light"),
                "system" to a.t("Системная", "System"),
                "amoled" to "AMOLED"
            ),
            o.theme
        ) { a.applyOptions(a.options.copy(theme = it)) }
        ChipChoice(
            a.t("Акцентный цвет", "Accent color"),
            listOf(
                "panel" to a.t("Мятный", "Mint"),
                "system" to a.t("Системный", "System"),
                "custom" to a.t("Свой", "Custom")
            ),
            o.accentMode
        ) { a.applyOptions(a.options.copy(accentMode = it)) }
        if (o.accentMode == "custom") {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    Modifier.size(40.dp),
                    shape = CircleShape,
                    color = Color(android.graphics.Color.parseColor(o.accentColor))
                ) {}
                Text(
                    o.accentColor.uppercase(),
                    Modifier.weight(1f),
                    fontFamily = FontFamily.Monospace
                )
                OutlinedButton(onClick = { showAccentColorPicker = true }) {
                    Text(a.t("Изменить", "Change"))
                }
            }
            if (showAccentColorPicker) {
                AccentColorPickerDialog(
                    initialColor = o.accentColor,
                    translate = a::t,
                    onDismiss = { showAccentColorPicker = false },
                    onApply = { color ->
                        a.applyOptions(a.options.copy(accentColor = color))
                        showAccentColorPicker = false
                    }
                )
            }
        }
    }
    SettingsGroup(a.t("Экран и язык", "Screen and language")) {
        ChipChoice(
            a.t("Ориентация", "Orientation"),
            listOf(
                "auto" to a.t("Авто", "Auto"),
                "portrait" to a.t("Книжная", "Portrait"),
                "landscape" to a.t("Альбомная", "Landscape")
            ),
            o.orientation
        ) { a.applyOptions(a.options.copy(orientation = it)) }
        SliderSetting(
            a.t("Размер текста интерфейса", "Interface text size"),
            o.scale,
            80..160,
            step = 10,
            format = { "$it %" }
        ) { a.applyOptions(a.options.copy(scale = it)) }
        ChipChoice(
            a.t("Язык", "Language"),
            listOf("ru" to "Русский", "en" to "English"),
            o.locale
        ) { a.applyOptions(a.options.copy(locale = it)) }
    }
}

@Composable private fun KioskSettings(a: LauncherActivity) {
    val o = a.options
    val pinSet = remember(a.prompt) { a.pin.configured }
    var recovery by remember { mutableStateOf(false) }
    SettingsGroup(a.t("Режим работы", "Operating mode")) {
        ChipChoice(
            a.t("Режим", "Mode"),
            listOf("PANEL", "LAUNCHER", "KIOSK").map { it to a.modeName(it) },
            a.mode
        ) { if (it == "KIOSK") a.prompt = "enterKiosk" else a.changeMode(it) }
        Hint(
            when (a.mode) {
                "LAUNCHER" -> a.t(
                    "Домашний экран с часами, избранными приложениями и закладками.",
                    "Home screen with a clock, favorite apps and bookmarks."
                )

                "KIOSK" -> a.t(
                    "Открыта только веб-страница. Для выхода пять раз коснитесь левого верхнего угла.",
                    "Only the web page is open. Tap the top-left corner five times to exit."
                )

                else -> a.t(
                    "Веб-панель на весь экран со шторкой управления.",
                    "Full-screen web panel with a control drawer."
                )
            }
        )
        SettingRow(
            a.t("Домашнее приложение", "Home app"),
            a.t("Сделайте IOT Kiosk экраном по умолчанию", "Make IOT Kiosk the default home"),
            R.drawable.ic_panel_home
        ) { a.chooseHome() }
    }
    SettingsGroup(a.t("Управление", "Controls")) {
        Toggle(
            a.t("Жесты и капля", "Gestures and droplet"),
            o.gestures,
            a.t("Свайпы от краёв, полоска и плавающая капля", "Edge swipes, pill and droplet")
        ) { a.applyOptions(a.options.copy(gestures = it)) }
        Toggle(
            a.t("Полноэкранный режим", "Immersive mode"),
            o.immersive,
            a.t("Скрыть строку состояния и навигации", "Hide the status and navigation bars")
        ) { a.applyOptions(a.options.copy(immersive = it)) }
        SettingRow(
            a.t("Служба системной навигации", "System navigation service"),
            if (PanelNavigation.connected()) {
                a.t("Подключена", "Connected")
            } else {
                a.t(
                    "Отключена · нужна для «Назад», «Домой» и меню питания",
                    "Off · needed for Back, Home and power menu"
                )
            },
            R.drawable.ic_panel_touch
        ) { a.system(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
    }
    SettingsGroup(a.t("Защита", "Security")) {
        StatusLine(
            pinSet,
            if (pinSet) {
                a.t(
                    "PIN защищает настройки и выход из киоска",
                    "PIN protects settings and kiosk exit"
                )
            } else {
                a.t("PIN не задан · настройки открыты всем", "No PIN · settings are open to anyone")
            }
        )
        Action(
            if (pinSet) a.t("Сменить PIN", "Change PIN") else a.t("Создать PIN", "Set PIN"),
            R.drawable.ic_panel_lock
        ) { a.gate { a.prompt = "create" } }
        Action(
            a.t("Аварийный режим", "Recovery mode"),
            R.drawable.ic_panel_device,
            destructive = true
        ) { recovery = true }
    }
    if (recovery) {
        ConfirmDialog(
            a.t("Перейти в аварийный режим?", "Switch to recovery mode?"),
            a.t(
                "Веб-движок и жесты остановятся до возврата в режим панели.",
                "The web engine and gestures stop until you return to panel mode."
            ),
            a.t("Перейти", "Switch"),
            onDismiss = { recovery = false }
        ) { a.changeMode("SAFEMODE") }
    }
}

@Composable private fun LanSettings(a: LauncherActivity) {
    if (a.lanInfo.isBlank()) {
        var port by remember {
            mutableStateOf(a.prefs.getInt("lanPort", LanSession.DEFAULT_PORT).toString())
        }
        val valid = port.toIntOrNull() in 1024..65535
        SettingsGroup {
            StatusLine(null, a.t("Доступ по сети закрыт", "Network access is closed"))
            Hint(
                a.t(
                    "Откройте сеанс на 15 минут, чтобы настроить панель из браузера компьютера " +
                        "в той же сети. Если порт занят, панель выберет свободный.",
                    "Open a 15-minute session to configure the panel from a computer browser " +
                        "on the same network. The panel selects a free port if needed."
                )
            )
            OutlinedTextField(
                port,
                { port = it.filter(Char::isDigit).take(5) },
                label = { Text(a.t("Порт HTTP", "HTTP port")) },
                isError = !valid,
                supportingText = { Text("1024–65535") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = !a.busy && valid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                onClick = {
                    a.prefs.edit().putInt("lanPort", port.toInt()).apply()
                    a.requestLan()
                }
            ) { Text(a.t("Открыть доступ", "Open access")) }
        }
    } else {
        val lines = a.lanInfo.lines()
        SettingsGroup {
            StatusLine(true, a.t("Доступ открыт", "Access is open"))
            Hint(a.t("Адрес для браузера", "Address for the browser"))
            SelectionContainer {
                Text(lines.first(), style = MaterialTheme.typography.titleMedium)
            }
            Hint(a.t("PIN сеанса", "Session PIN"))
            SelectionContainer {
                Text(
                    lines.last(),
                    style = MaterialTheme.typography.displaySmall,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 4.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Hint(
                a.t(
                    "Сеанс закроется сам через 15 минут или при выходе из настроек.",
                    "The session closes after 15 minutes or when you leave settings."
                )
            )
            Action(
                a.t("Закрыть доступ", "Close access"),
                R.drawable.ic_panel_close,
                destructive = true
            ) { a.stopLan() }
        }
    }
}

@Composable private fun UpdateSettings(a: LauncherActivity) {
    SettingsGroup {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_panel_update),
                null,
                Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("IOT Kiosk", style = MaterialTheme.typography.titleMedium)
                Hint(
                    a.t("Версия ", "Version ") + BuildConfig.VERSION_NAME + " · " + engineName()
                )
            }
        }
        a.release?.let { update ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        a.t("Доступна версия ", "Version available · ") + update.name,
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (update.changelog.isNotBlank()) {
                        var expanded by remember(update.code) { mutableStateOf(false) }
                        Text(
                            update.changelog,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(
                                if (expanded) {
                                    a.t("Свернуть", "Show less")
                                } else {
                                    a.t("Все изменения", "Full release notes")
                                }
                            )
                        }
                    }
                    if (a.verified == null) {
                        Button(
                            enabled = !a.busy,
                            onClick = a::getUpdate,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text(
                                a.t("Скачать", "Download") + " · " +
                                    (update.asset.size / 1048576) + a.t(" МиБ", " MiB")
                            )
                        }
                    } else {
                        Button(
                            enabled = !a.busy,
                            onClick = a::installUpdate,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text(a.t("Установить", "Install")) }
                    }
                }
            }
        }
        if (a.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (a.message.isNotBlank()) Hint(a.message)
        FilledTonalButton(
            enabled = !a.busy,
            onClick = a::checkUpdate,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            PanelIcon(R.drawable.ic_panel_refresh)
            Spacer(Modifier.width(8.dp))
            Text(a.t("Проверить обновления", "Check for updates"))
        }
    }
    SettingsGroup(a.t("Автоматически", "Automatically")) { UpdateScheduleControls() }
    SettingsGroup { ru.fhnb.iotkiosk.features.WebViewUpdates(a) }
}

@Composable private fun Presets(a: LauncherActivity) {
    var title by remember { mutableStateOf("") }
    var names by remember { mutableStateOf(a.presetList().keys().asSequence().sorted().toList()) }
    var removing by remember { mutableStateOf<String?>(null) }
    var overwrite by remember { mutableStateOf<String?>(null) }
    fun store(name: String) {
        runCatching {
            a.savePreset(name)
            names = a.presetList().keys().asSequence().sorted().toList()
            title = ""
            a.say(a.t("Пресет «$name» сохранён", "Preset “$name” saved"))
        }.onFailure { a.say(a.t("Можно сохранить до 16 пресетов", "Save up to 16 presets")) }
    }
    SettingsGroup(a.t("Пресеты", "Presets")) {
        Hint(
            a.t(
                "Пресет запоминает текущие настройки, правила страницы, экран и громкость. " +
                    "Пресеты доступны в шторке.",
                "A preset stores current settings, page rules, display and volume. " +
                    "Presets are available in the drawer."
            )
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                title,
                { title = it.take(48) },
                singleLine = true,
                label = { Text(a.t("Имя нового пресета", "New preset name")) },
                modifier = Modifier.weight(1f)
            )
            FilledTonalIconButton(
                enabled = title.isNotBlank(),
                onClick = {
                    val name = title.trim()
                    if (name in names) overwrite = name else store(name)
                },
                modifier = Modifier.size(48.dp)
            ) { PanelIcon(R.drawable.ic_panel_add, a.t("Сохранить", "Save")) }
        }
        if (names.isEmpty()) Hint(a.t("Пресетов пока нет", "No presets yet"))
        names.forEach { name ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PanelIcon(R.drawable.ic_panel_presets)
                Spacer(Modifier.width(12.dp))
                Text(
                    name,
                    Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = {
                    runCatching { a.usePreset(name) }
                        .onSuccess {
                            a.say(a.t("Пресет «$name» применён", "Preset “$name” applied"))
                        }
                        .onFailure { a.say(it.javaClass.simpleName) }
                }) { Text(a.t("Применить", "Apply")) }
                IconButton(onClick = { removing = name }) {
                    Icon(
                        painterResource(R.drawable.ic_panel_delete),
                        a.t("Удалить", "Delete"),
                        Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
    removing?.let { name ->
        ConfirmDialog(
            a.t("Удалить пресет «$name»?", "Delete preset “$name”?"),
            a.t("Текущие настройки панели не изменятся.", "Current panel settings stay unchanged."),
            a.t("Удалить", "Delete"),
            onDismiss = { removing = null }
        ) {
            a.removePreset(name)
            names = names - name
        }
    }
    overwrite?.let { name ->
        ConfirmDialog(
            a.t("Перезаписать «$name»?", "Overwrite “$name”?"),
            a.t(
                "Пресет с таким именем заменится текущими настройками.",
                "The preset with this name will be replaced with current settings."
            ),
            a.t("Перезаписать", "Overwrite"),
            onDismiss = { overwrite = null }
        ) { store(name) }
    }
}

@Composable internal fun RulesScreen(a: LauncherActivity) {
    var draft by remember { mutableStateOf(a.dom.config.toString(2)) }
    var clearAll by remember { mutableStateOf(false) }
    var jsonError by remember { mutableStateOf(false) }
    SheetPage(a, a.t("Правила страницы", "Page rules")) {
        SettingsGroup { CustomStyles(a) }
        SettingsGroup(a.t("Элементы страницы", "Page elements")) {
            Hint(
                a.t(
                    "Коснитесь элемента на странице, затем подтвердите выбор.",
                    "Tap an element on the page, then confirm the selection."
                )
            )
            Action(a.t("Скрыть элемент", "Hide an element"), R.drawable.ic_panel_touch) {
                a.pick(false)
            }
            Action(
                a.t("Привязать данные карточек", "Bind card data"),
                R.drawable.ic_panel_display
            ) {
                a.pick(true)
            }
            Action(a.t("Дерево элементов", "Element tree"), R.drawable.ic_panel_rules) {
                a.show(Page.WEB)
                a.command("tree")
            }
            if (a.domStats.isNotBlank()) StatusLine(null, a.domStats)
        }
        SettingsGroup(a.t("JSON правил", "Rules JSON")) {
            OutlinedTextField(
                draft,
                {
                    draft = it
                    jsonError = false
                },
                label = { Text("JSON") },
                isError = jsonError,
                supportingText = if (jsonError) {
                    { Text(a.t("Проверьте JSON правил", "Check rule JSON")) }
                } else {
                    null
                },
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace
                ),
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                maxLines = 14
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    runCatching {
                        a.dom.replace(JSONObject(draft))
                        a.engine?.configureDom(a.dom.config)
                        a.say(a.t("Правила применены", "Rules applied"))
                    }.onFailure { jsonError = true }
                }) { Text(a.t("Применить", "Apply")) }
                OutlinedButton(onClick = {
                    if (a.dom.undo()) {
                        draft = a.dom.config.toString(2)
                        a.engine?.configureDom(a.dom.config)
                        jsonError = false
                    } else {
                        a.say(a.t("Нечего отменять", "Nothing to undo"))
                    }
                }) { Text(a.t("Отменить", "Undo")) }
            }
        }
        Action(
            a.t("Отключить все правила", "Disable all rules"),
            R.drawable.ic_panel_delete,
            destructive = true
        ) { clearAll = true }
    }
    if (clearAll) {
        ConfirmDialog(
            a.t("Отключить все правила?", "Disable all rules?"),
            a.t(
                "Скрытые элементы, привязки и свой CSS будут удалены. " +
                    "Последнее изменение можно отменить.",
                "Hidden elements, bindings and custom CSS will be removed. " +
                    "You can undo the last change."
            ),
            a.t("Отключить", "Disable"),
            onDismiss = { clearAll = false }
        ) {
            a.dom.replace(JSONObject())
            draft = "{}"
            a.engine?.configureDom(a.dom.config)
        }
    }
}

@Composable internal fun DeviceScreen(a: LauncherActivity) {
    var data by remember { mutableStateOf(a.diagnostics()) }
    val device = a.deviceControls
    var permitted by remember { mutableStateOf(device.hasBrightnessGrant) }
    androidx.compose.runtime.DisposableEffect(a) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                permitted = device.hasBrightnessGrant
                data = a.diagnostics()
            }
        }
        a.lifecycle.addObserver(observer)
        onDispose { a.lifecycle.removeObserver(observer) }
    }
    var level by remember { mutableIntStateOf(a.options.brightness) }
    var reboot by remember { mutableStateOf(false) }
    fun perform(work: () -> Unit) {
        runCatching(work).onFailure { a.say(it.localizedMessage ?: it.javaClass.simpleName) }
    }
    SheetPage(a, a.t("Устройство и права", "Device and permissions")) {
        SettingsGroup {
            Text(
                "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                style = MaterialTheme.typography.titleMedium
            )
            Hint(
                "Android ${android.os.Build.VERSION.RELEASE} · " +
                    "API ${android.os.Build.VERSION.SDK_INT}" +
                    " · IOT Kiosk ${BuildConfig.VERSION_NAME}"
            )
        }
        SettingsGroup(a.t("Подсветка устройства", "System backlight")) {
            if (!permitted) {
                StatusLine(
                    false,
                    a.t(
                        "Нет права менять системную яркость",
                        "No permission to change system brightness"
                    )
                )
                if (device.needsBrightnessPermission) {
                    Hint(
                        a.t(
                            "Для сохранённой яркости снова разрешите изменение системных настроек",
                            "Allow system settings changes again to restore the saved brightness"
                        )
                    )
                }
                Action(
                    a.t("Разрешить изменение яркости", "Allow brightness changes"),
                    R.drawable.ic_panel_brightness
                ) { perform { device.requestSystemBrightness() } }
            } else {
                Hint(
                    a.t(
                        "Уровень применяется на 10 секунд. Подтвердите его, иначе вернётся прежний.",
                        "The level applies for 10 seconds. Confirm it or the previous one returns."
                    )
                )
                SliderSetting(
                    a.t("Уровень", "Level"),
                    level,
                    1..100,
                    step = 5,
                    format = { "$it %" }
                ) { level = it }
                if (!device.pending) {
                    Action(
                        a.t("Проверить 10 секунд", "Try for 10 seconds"),
                        R.drawable.ic_panel_brightness
                    ) {
                        perform { device.previewBrightness(level) }
                    }
                } else {
                    Button(
                        onClick = { perform { device.confirm() } },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(a.t("Оставить этот уровень", "Keep this level")) }
                }
                Action(a.t("Восстановить прежнюю подсветку", "Restore previous backlight")) {
                    perform { device.restoreBrightness() }
                }
            }
        }
        SettingsGroup("ADB") { AdbControls(a) }
        if (device.owner) {
            SettingsGroup("Device Owner") {
                Action(
                    a.t("Перезагрузить устройство", "Restart device"),
                    R.drawable.ic_panel_power,
                    destructive = true
                ) { reboot = true }
            }
        }
        var details by remember { mutableStateOf(false) }
        SettingsGroup(a.t("Диагностика", "Diagnostics")) {
            Action(
                if (details) a.t("Скрыть", "Hide") else a.t("Показать сведения", "Show details"),
                R.drawable.ic_panel_device
            ) {
                details = !details
                if (details) data = a.diagnostics()
            }
            if (details) {
                SelectionContainer {
                    Text(
                        data,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
    if (reboot) {
        ConfirmDialog(
            a.t("Перезагрузить устройство?", "Restart device?"),
            a.t(
                "Работа всех приложений на панели будет прервана",
                "All apps on the panel will close"
            ),
            a.t("Перезагрузить", "Restart"),
            onDismiss = { reboot = false }
        ) { perform { device.reboot() } }
    }
}

@Composable private fun AdbControls(a: LauncherActivity) {
    var confirm by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    Hint(
        a.t(
            "Помогает, если компьютер перестал видеть панель по сети. Требуется root.",
            "Helps when the computer no longer sees the panel over the network. Requires root."
        )
    )
    Action(
        a.t("Перезапустить ADB", "Restart ADB"),
        R.drawable.ic_panel_refresh,
        enabled = !a.busy
    ) {
        confirm = true
    }
    if (status.isNotEmpty()) Hint(status)
    if (confirm) {
        ConfirmDialog(
            a.t("Перезапустить ADB?", "Restart ADB?"),
            a.t(
                "Соединение с компьютером кратко прервётся. Требуется доступ root.",
                "The computer will briefly disconnect. Root access is required."
            ),
            a.t("Перезапустить", "Restart"),
            destructive = false,
            onDismiss = { confirm = false }
        ) {
            a.io {
                status = a.t("Ожидание root и перезапуска…", "Waiting for root and restart…")
                status = when (restartAdb()) {
                    AdbRestart.VERIFIED -> a.t("ADB перезапущен", "ADB restarted")

                    AdbRestart.DISABLED -> a.t(
                        "Включите отладку в настройках Android",
                        "Enable debugging in Android settings"
                    )

                    AdbRestart.NO_ROOT -> a.t(
                        "Root недоступен или доступ отклонён",
                        "Root unavailable or permission denied"
                    )

                    AdbRestart.TIMEOUT -> a.t("Истекло время ожидания", "Request timed out")

                    AdbRestart.UNVERIFIED -> a.t(
                        "Не удалось подтвердить перезапуск ADB",
                        "Could not verify an ADB restart"
                    )
                }
            }
        }
    }
}

@Composable internal fun PanelDialogs(a: LauncherActivity) {
    val prompt = a.prompt
    if (prompt in listOf("create", "verify")) {
        PinDialog(a, prompt == "create")
    } else if (prompt == "enterKiosk") {
        AlertDialog(
            onDismissRequest = { a.cancelPrompt() },
            icon = { PanelIcon(R.drawable.ic_panel_lock) },
            title = { Text(a.t("Включить киоск?", "Enable kiosk?")) },
            text = {
                Text(
                    a.t(
                        "Останется только веб-страница. Для выхода пять раз коснитесь " +
                            "левого верхнего угла и введите PIN. Системная блокировка " +
                            "требует прав Device Owner.",
                        "Only the web page stays available. To exit, tap the top-left corner " +
                            "five times and enter the PIN. System lock requires Device Owner."
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    a.cancelPrompt()
                    a.changeMode("KIOSK")
                }) { Text(a.t("Включить", "Enable")) }
            },
            dismissButton = {
                TextButton(onClick = { a.cancelPrompt() }) { Text(a.t("Отмена", "Cancel")) }
            }
        )
    }
    a.selection?.let { s ->
        val node = s.optJSONObject("node")
        val cancel = {
            a.selection = null
            a.command("picker", JSONObject().put("enabled", false))
        }
        AlertDialog(
            onDismissRequest = cancel,
            title = {
                Text(
                    if (a.bindingMode) {
                        a.t("Привязать данные?", "Bind data?")
                    } else {
                        a.t("Скрыть элемент?", "Hide element?")
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val text = node?.optString("text").orEmpty().take(100)
                    if (text.isNotBlank()) {
                        Text(
                            "«$text»",
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            node?.optString("selector").orEmpty().take(240),
                            Modifier.padding(8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { a.command("parent") }) {
                            Text(a.t("↑ Родитель", "↑ Parent"))
                        }
                        OutlinedButton(onClick = { a.command("child") }) {
                            Text(a.t("↓ Потомок", "↓ Child"))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { a.confirmSelection() }) {
                    Text(if (a.bindingMode) a.t("Привязать", "Bind") else a.t("Скрыть", "Hide"))
                }
            },
            dismissButton = { TextButton(onClick = cancel) { Text(a.t("Отмена", "Cancel")) } }
        )
    }
    a.tree?.let { event ->
        val nodes = event.optJSONArray("nodes")
        AlertDialog(onDismissRequest = {
            a.tree = null
        }, title = { Text(a.t("Элементы", "Elements")) }, text = {
            LazyColumn {
                items(nodes?.length() ?: 0) { i ->
                    val item = nodes!!.getJSONObject(i)
                    TextButton(onClick = {
                        a.tree = null
                        a.bindingMode = false
                        a.command(
                            "select",
                            JSONObject().put("selector", item.optString("selector"))
                        )
                    }) {
                        Text(
                            item.optString("tag") + "  " + item.optString("text").take(50),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }, confirmButton = {
            TextButton(onClick = { a.tree = null }) { Text(a.t("Закрыть", "Close")) }
        })
    }
}

@Composable private fun PinDialog(a: LauncherActivity, create: Boolean) {
    var value by remember(create) { mutableStateOf("") }
    var confirm by remember(create) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val ready = !a.busy && value.length >= 4 && (!create || confirm.length >= 4)
    val submit: () -> Unit = { if (ready) a.unlock(value, confirm) }
    LaunchedEffect(create) {
        // The dialog window attaches after the first frame.
        delay(120)
        runCatching { focus.requestFocus() }
    }
    AlertDialog(
        onDismissRequest = { a.cancelPrompt() },
        icon = { PanelIcon(R.drawable.ic_panel_lock) },
        title = {
            Text(
                if (create) a.t("Новый PIN", "New PIN") else a.t("Введите PIN", "Enter PIN"),
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (create) {
                    Hint(
                        a.t(
                            "От 4 до 12 цифр. PIN защищает настройки и выход из киоска.",
                            "4 to 12 digits. The PIN protects settings and kiosk exit."
                        )
                    )
                }
                PinField(
                    value,
                    {
                        value = it
                        a.pinError = ""
                    },
                    "PIN",
                    Modifier.focusRequester(focus),
                    if (create) ImeAction.Next else ImeAction.Done,
                    submit
                )
                if (create) {
                    PinField(
                        confirm,
                        {
                            confirm = it
                            a.pinError = ""
                        },
                        a.t("Повторите PIN", "Repeat PIN"),
                        Modifier,
                        ImeAction.Done,
                        submit
                    )
                }
                if (a.pinError.isNotEmpty()) {
                    Text(
                        a.pinError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (a.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = submit) {
                Text(if (create) a.t("Сохранить", "Save") else a.t("Открыть", "Unlock"))
            }
        },
        dismissButton = {
            TextButton(onClick = { a.cancelPrompt() }) { Text(a.t("Отмена", "Cancel")) }
        }
    )
}

@Composable private fun PinField(
    value: String,
    change: (String) -> Unit,
    title: String,
    modifier: Modifier,
    imeAction: ImeAction,
    onDone: () -> Unit
) {
    OutlinedTextField(
        value,
        {
            if (it.length <= 12 && it.all { c -> c in '0'..'9' }) change(it)
        },
        singleLine = true,
        label = { Text(title) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.NumberPassword,
            imeAction = imeAction
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.fillMaxWidth()
    )
}
