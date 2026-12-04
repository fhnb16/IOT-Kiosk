package ru.fhnb.iotkiosk

import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun Choices(
    label: String,
    names: List<Pair<String, String>>,
    current: String,
    select: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Action(
            label + "  ·  " + (
                names.find {
                    it.first == current
                }?.second ?: current
                )
        ) { open = true }
        DropdownMenu(open, { open = false }) {
            names.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = {
                    open = false
                    select(value)
                })
            }
        }
    }
}

@Composable internal fun Toggle(label: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f))
        Switch(enabled, onCheckedChange = null)
    }
}

@Composable internal fun PageReloadSwitch(a: LauncherActivity) {
    Toggle(a.t("Автообновление страницы", "Auto-reload page"), a.autoReload, a::changeAutoReload)
}

private data class SettingDestination(
    val key: String,
    val title: String,
    val icon: Int,
    val summary: String
)

private data class ShortcutDraft(val url: String, val title: String, val fetchTitle: Boolean)

@Composable internal fun SettingsScreen(a: LauncherActivity) {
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
    var savingShortcuts by remember { mutableStateOf(false) }
    var shortcutMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var ua by remember(o.customUa) { mutableStateOf(o.customUa) }
    var identity by remember(o.uaMode) { mutableStateOf(o.uaMode) }
    var showAccentColorPicker by remember { mutableStateOf(false) }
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
            a.t("Яркость, расписание и пробуждение", "Brightness, schedule and wake")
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
            a.t("Тема, масштаб и язык", "Theme, size and language")
        ),
        SettingDestination(
            "kiosk",
            a.t("Режим и доступ", "Mode and access"),
            R.drawable.ic_panel_lock,
            a.t("Домашний экран и PIN", "Home screen and PIN")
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
            a.t("Управление с компьютера", "Manage from your computer")
        ),
        SettingDestination(
            "updates",
            a.t("Обновления", "Updates"),
            R.drawable.ic_panel_update,
            "IOT Kiosk · WebView"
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
                    Section(heading)
                    androidx.compose.material3.Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column {
                            items.forEach { item ->
                                DestinationRow(item.icon, item.title, item.summary) {
                                    if (item.key ==
                                        "device"
                                    ) {
                                        a.show(Page.DIAGNOSTICS)
                                    } else {
                                        a.settingsSection =
                                            item.key
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "web" -> {
                PageReloadSwitch(a)
                DestinationRow(
                    R.drawable.ic_panel_rules,
                    a.t("Стили и правила", "Styles and rules"),
                    a.t("Свой CSS и выбор элементов", "Custom CSS and element picker")
                ) { a.show(Page.RULES) }
                OutlinedTextField(
                    url,
                    { url = it },
                    label = { Text(a.t("Стартовый адрес", "Start URL")) },
                    enabled = !savingShortcuts,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    a.t(
                        "Добавьте страницу в закладки. Название загрузится при первом сохранении и его можно изменить.",
                        "Add pages to bookmarks. Titles are fetched on first save and can be edited."
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        shortcutAddress,
                        { shortcutAddress = it },
                        label = { Text(a.t("HTTPS-адрес закладки", "Bookmark HTTPS URL")) },
                        enabled = !savingShortcuts,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        enabled = !savingShortcuts && shortcuts.size < 16,
                        onClick = {
                            val address = runCatching { httpsAddress(shortcutAddress) }.getOrNull()
                            when {
                                address == null -> shortcutMessage = a.t(
                                    "Введите корректный HTTPS-адрес.",
                                    "Enter a valid HTTPS URL."
                                )

                                shortcuts.any { it.url == address } -> shortcutMessage = a.t(
                                    "Эта ссылка уже добавлена.",
                                    "This bookmark is already added."
                                )

                                else -> {
                                    shortcuts = shortcuts + ShortcutDraft(address, "", true)
                                    shortcutAddress = ""
                                    shortcutMessage = ""
                                }
                            }
                        }
                    ) { Text(a.t("Добавить", "Add")) }
                }
                shortcuts.forEachIndexed { index, shortcut ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = shortcut.title,
                                enabled = !savingShortcuts,
                                onValueChange = { title ->
                                    shortcuts = shortcuts.toMutableList().also {
                                        it[index] = shortcut.copy(
                                            title = title.take(120),
                                            fetchTitle = title.isBlank()
                                        )
                                    }
                                },
                                label = { Text(a.t("Название", "Title")) },
                                placeholder = {
                                    Text(android.net.Uri.parse(shortcut.url).host.orEmpty())
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                shortcut.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                enabled = !savingShortcuts,
                                onClick = {
                                    shortcuts = shortcuts.filterIndexed { item, _ -> item != index }
                                }
                            ) { Text(a.t("Удалить закладку", "Remove bookmark")) }
                        }
                    }
                }
                if (shortcutMessage.isNotBlank()) {
                    Text(
                        shortcutMessage,
                        color = if (savingShortcuts) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (savingShortcuts) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Button(
                    enabled = !savingShortcuts,
                    onClick = {
                        val address = runCatching { httpsAddress(url) }.getOrNull()
                        if (address == null) {
                            shortcutMessage = a.t(
                                "Стартовый адрес должен быть корректным HTTPS-адресом.",
                                "The start address must be a valid HTTPS URL."
                            )
                        } else {
                            savingShortcuts = true
                            shortcutMessage =
                                a.t("Получаем названия страниц…", "Fetching page titles…")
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
                                                draft.copy(title = title, fetchTitle = false)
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
                                val titles = resolved.filter {
                                    !it.fetchTitle && it.title.isNotBlank()
                                }.associate { it.url to it.title }
                                a.applyOptions(
                                    o.copy(
                                        url = address,
                                        shortcuts = resolved.map { it.url },
                                        shortcutTitles = titles
                                    )
                                )
                                shortcuts = resolved
                                savingShortcuts = false
                                val failed = resolved.any { it.fetchTitle }
                                shortcutMessage = if (failed) {
                                    val failureSummary = resolved.filter { it.fetchTitle }
                                        .joinToString { draft ->
                                            val host = android.net.Uri.parse(
                                                draft.url
                                            ).host.orEmpty()
                                            val reason = titleErrors[draft.url]
                                            reason?.let { "$host ($it)" } ?: host
                                        }
                                    val messageRu =
                                        "Сохранено, но названия не получены: $failureSummary. " +
                                            "Проверьте сеть или задайте их вручную."
                                    val messageEn =
                                        "Saved, but titles weren't fetched: $failureSummary. " +
                                            "Check the network or enter them manually."
                                    a.t(messageRu, messageEn)
                                } else {
                                    a.t("Адреса сохранены", "Bookmarks saved")
                                }
                            }
                        }
                    }
                ) {
                    Text(
                        if (savingShortcuts) {
                            a.t("Сохраняем…", "Saving…")
                        } else {
                            a.t("Сохранить адреса", "Save bookmarks")
                        }
                    )
                }
                Adjust(a.t("Размер текста страницы, %", "Page text size, %"), o.zoom, 50..200) {
                    a.applyOptions(o.copy(zoom = it))
                }
                Choices(
                    "User-Agent",
                    listOf(
                        "android" to "Android",
                        "desktop" to "Desktop",
                        "custom" to a.t("Свой", "Custom")
                    ),
                    identity
                ) {
                    identity = it
                    if (it != "custom") a.applyOptions(o.copy(uaMode = it))
                }
                if (identity == "custom") {
                    OutlinedTextField(ua, {
                        ua = it.take(512)
                    }, label = {
                        Text("User-Agent")
                    }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(
                        enabled = ua.isNotBlank() && ua.all {
                            it.code in 32..126
                        },
                        onClick = {
                            a.applyOptions(o.copy(uaMode = "custom", customUa = ua))
                        }
                    ) { Text(a.t("Применить User-Agent", "Apply User-Agent")) }
                }
            }

            "appearance" -> {
                Choices(
                    a.t("Тема", "Theme"),
                    listOf(
                        "dark" to a.t("Тёмная", "Dark"),
                        "light" to a.t("Светлая", "Light"),
                        "system" to a.t("Системная", "System"),
                        "amoled" to "AMOLED"
                    ),
                    o.theme
                ) { a.applyOptions(o.copy(theme = it)) }
                Choices(
                    a.t("Акцентный цвет", "Accent color"),
                    listOf(
                        "panel" to a.t("Мятный", "Mint"),
                        "system" to a.t("Системный", "System"),
                        "custom" to a.t("Свой цвет", "Custom color")
                    ),
                    o.accentMode
                ) { a.applyOptions(o.copy(accentMode = it)) }
                if (o.accentMode == "custom") {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        androidx.compose.material3.Surface(
                            Modifier.size(36.dp),
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = androidx.compose.ui.graphics.Color(
                                android.graphics.Color.parseColor(o.accentColor)
                            )
                        ) {}
                        Text(o.accentColor, Modifier.weight(1f))
                        OutlinedButton(onClick = { showAccentColorPicker = true }) {
                            Text(a.t("Выбрать цвет", "Choose color"))
                        }
                    }
                    if (showAccentColorPicker) {
                        AccentColorPickerDialog(
                            initialColor = o.accentColor,
                            translate = a::t,
                            onDismiss = { showAccentColorPicker = false },
                            onApply = { color ->
                                a.applyOptions(o.copy(accentColor = color))
                                showAccentColorPicker = false
                            }
                        )
                    }
                }
                Choices(
                    a.t("Ориентация", "Orientation"),
                    listOf(
                        "auto" to a.t("Авто", "Auto"),
                        "portrait" to a.t("Книжная", "Portrait"),
                        "landscape" to a.t("Альбомная", "Landscape")
                    ),
                    o.orientation
                ) {
                    a.applyOptions(o.copy(orientation = it))
                }
                Adjust(a.t("Масштаб интерфейса, %", "Interface scale, %"), o.scale, 80..160) {
                    a.applyOptions(o.copy(scale = it))
                }
                Choices(
                    a.t("Язык", "Language"),
                    listOf("ru" to "Русский", "en" to "English"),
                    o.locale
                ) {
                    a.applyOptions(o.copy(locale = it))
                }
            }

            "kiosk" -> {
                Choices(
                    a.t("Режим", "Mode"),
                    listOf(
                        "PANEL" to a.t("Панель", "Panel"),
                        "LAUNCHER" to a.t("Рабочий стол", "Launcher"),
                        "KIOSK" to a.t("Киоск", "Kiosk")
                    ),
                    a.mode
                ) {
                    if (it == "KIOSK") a.prompt = "enterKiosk" else a.changeMode(it)
                }
                Action(a.t("Выбрать домашнее приложение", "Choose Home app")) { a.chooseHome() }
                Action(a.t("Служба системной навигации", "System navigation service")) {
                    a.system(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                }
                Toggle(a.t("Жесты и капля", "Gestures and droplet"), o.gestures) {
                    a.applyOptions(o.copy(gestures = it))
                }
                Toggle(a.t("Полноэкранный режим", "Immersive mode"), o.immersive) {
                    a.applyOptions(o.copy(immersive = it))
                }

                Action(
                    if (a.pin.configured) {
                        a.t(
                            "Сменить PIN",
                            "Change PIN"
                        )
                    } else {
                        a.t("Создать PIN", "Set PIN")
                    }
                ) {
                    a.gate {
                        a.prompt =
                            "create"
                    }
                }

                Action(a.t("Аварийный режим", "Recovery mode")) { a.changeMode("SAFEMODE") }
            }

            "profiles" -> {
                Presets(a)
                Action(a.t("Экспорт настроек и правил", "Export settings and rules")) {
                    a.exportFile()
                }
                Action(a.t("Импорт настроек и правил", "Import settings and rules")) {
                    a.importFile()
                }
            }

            "lan" -> {
                if (a.lanInfo.isBlank()) {
                    var port by remember {
                        mutableStateOf(
                            a.prefs.getInt("lanPort", LanSession.DEFAULT_PORT).toString()
                        )
                    }
                    OutlinedTextField(
                        port,
                        { port = it.filter(Char::isDigit).take(5) },
                        label = { Text(a.t("Порт HTTP", "HTTP port")) },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        )
                    )
                    Text(
                        a.t(
                            "Сеанс на 15 минут. Если порт занят, панель выберет свободный.",
                            "15-minute session. The panel selects a free port if needed."
                        )
                    )
                    Button(enabled = !a.busy && port.toIntOrNull() in 1024..65535, onClick = {
                        a.prefs.edit().putInt("lanPort", port.toInt()).apply()
                        a.requestLan()
                    }) { Text(a.t("Открыть доступ по LAN", "Open LAN access")) }
                } else {
                    val lines = a.lanInfo.lines()
                    SelectionContainer {
                        Column {
                            Text(lines.first(), style = MaterialTheme.typography.titleMedium)
                            Text(
                                "PIN  " + lines.last(),
                                style = MaterialTheme.typography.headlineSmall
                            )
                        }
                    }
                    Action(a.t("Закрыть доступ по LAN", "Close LAN access")) { a.stopLan() }
                }
            }

            "updates" -> {
                Action(a.t("Проверить обновления", "Check for updates")) { a.checkUpdate() }
                UpdateScheduleControls()
                ru.fhnb.iotkiosk.features.WebViewUpdates(a)
                a.release?.let { update ->
                    if (update.changelog.isNotBlank()) {
                        var expanded by remember(update.code) { mutableStateOf(false) }
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(
                                if (expanded) {
                                    a.t("Скрыть изменения", "Hide release notes")
                                } else {
                                    a.t("Что нового", "Release notes") + " · " + update.name
                                }
                            )
                        }
                        if (expanded) {
                            Text(
                                update.changelog,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    Action(
                        a.t(
                            "Скачать",
                            "Download"
                        ) + " " + update.name + " · " + (update.asset.size / 1048576) + " MiB"
                    ) {
                        a.getUpdate()
                    }
                }
                if (a.verified !=
                    null
                ) {
                    Action(a.t("Установить проверенный APK", "Install verified APK")) {
                        a.installUpdate()
                    }
                }
                if (a.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (a.message.isNotBlank()) {
                    Text(
                        a.message,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            else -> a.display.SettingsContent(section)
        }
    }
}

@Composable private fun Presets(a: LauncherActivity) {
    var title by remember { mutableStateOf("") }
    var names by remember { mutableStateOf(a.presetList().keys().asSequence().sorted().toList()) }
    var selected by remember { mutableStateOf(names.firstOrNull().orEmpty()) }
    Section(a.t("Пресеты", "Presets"))
    OutlinedTextField(title, {
        title = it.take(48)
    }, singleLine = true, label = {
        Text(a.t("Имя пресета", "Preset name"))
    }, modifier = Modifier.fillMaxWidth())
    OutlinedButton(enabled = title.isNotBlank(), onClick = {
        runCatching {
            a.savePreset(title.trim())
            selected = title.trim()
            names =
                a.presetList().keys().asSequence().sorted().toList()
            title = ""
        }
            .onFailure { a.say(a.t("Сохраните до 16 пресетов", "Save up to 16 presets")) }
    }) { Text(a.t("Сохранить текущие настройки", "Save current settings")) }
    if (names.isNotEmpty()) {
        Choices(a.t("Пресет", "Preset"), names.map { it to it }, selected) { selected = it }
        Row {
            TextButton(onClick = {
                runCatching { a.usePreset(selected) }.onFailure { a.say(it.javaClass.simpleName) }
            }) { Text(a.t("Применить", "Apply")) }
            TextButton(onClick = {
                a.removePreset(selected)
                names = names - selected
                selected =
                    names.firstOrNull().orEmpty()
            }) { Text(a.t("Удалить", "Delete")) }
        }
    }
}

@Composable internal fun RulesScreen(a: LauncherActivity) {
    var draft by remember { mutableStateOf(a.dom.config.toString(2)) }
    SheetPage(a, a.t("Правила страницы", "Page rules")) {
        CustomStyles(a)
        Action(a.t("Выбрать элемент для скрытия", "Pick an element to hide")) { a.pick(false) }
        Action(a.t("Привязать данные карточек", "Bind card data")) { a.pick(true) }
        Action(a.t("Посмотреть дерево элементов", "Browse element tree")) {
            a.show(Page.WEB)
            a.command("tree")
        }
        if (a.domStats.isNotBlank()) Text(a.domStats)
        OutlinedTextField(draft, {
            draft = it
        }, label = {
            Text("JSON")
        }, modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 14)
        Action(a.t("Применить правила", "Apply rules")) {
            runCatching {
                a.dom.replace(JSONObject(draft))
                a.engine?.configureDom(a.dom.config)
                a.say("OK")
            }.onFailure { a.say(a.t("Проверьте JSON правил", "Check rule JSON")) }
        }
        Action(a.t("Отменить последнее изменение", "Undo last change")) {
            if (a.dom.undo()) {
                draft = a.dom.config.toString(2)
                a.engine?.configureDom(a.dom.config)
            }
        }
        Action(a.t("Отключить все правила", "Disable all rules")) {
            a.dom.replace(JSONObject())
            draft =
                "{}"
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
        Section(a.t("Подсветка устройства", "System backlight"))
        if (!permitted) {
            if (device.needsBrightnessPermission) {
                Text(
                    a.t(
                        "Для сохранённой яркости снова разрешите изменение системных настроек",
                        "Allow system settings changes again to restore the saved brightness"
                    )
                )
            }
            Action(
                a.t("Разрешить изменение системной яркости", "Allow system brightness changes")
            ) {
                perform { device.requestSystemBrightness() }
            }
        } else {
            Adjust(a.t("Уровень, %", "Level, %"), level, 1..100) { level = it }
            if (!device.pending) {
                Action(a.t("Проверить на 10 секунд", "Try for 10 seconds")) {
                    perform { device.previewBrightness(level) }
                }
            } else {
                Button(onClick = {
                    perform { device.confirm() }
                }) { Text(a.t("Оставить уровень", "Keep level")) }
            }
            Action(a.t("Восстановить прежнюю подсветку", "Restore previous backlight")) {
                perform { device.restoreBrightness() }
            }
        }
        AdbControls(a)
        if (device.owner) {
            Section("Device Owner")
            Action(a.t("Перезагрузить устройство", "Restart device")) { reboot = true }
        }
        var details by remember { mutableStateOf(false) }
        Action(
            if (details) {
                a.t(
                    "Скрыть диагностику",
                    "Hide diagnostics"
                )
            } else {
                a.t("Показать диагностику", "Show diagnostics")
            }
        ) {
            details = !details
            if (details) data = a.diagnostics()
        }
        if (details) SelectionContainer { Text(data) }
    }
    if (reboot) {
        AlertDialog(
            onDismissRequest = {
                reboot = false
            },
            title = { Text(a.t("Перезагрузить устройство?", "Restart device?")) },
            text = {
                Text(
                    a.t(
                        "Работа всех приложений на панели будет прервана",
                        "All apps on the panel will close"
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    reboot = false
                    perform { device.reboot() }
                }) { Text(a.t("Перезагрузить", "Restart")) }
            },
            dismissButton = {
                TextButton(onClick = { reboot = false }) { Text(a.t("Отмена", "Cancel")) }
            }
        )
    }
}

@Composable private fun AdbControls(a: LauncherActivity) {
    var confirm by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    Section("ADB")
    OutlinedButton(onClick = { confirm = true }, enabled = !a.busy) {
        Text(a.t("Перезапустить ADB", "Restart ADB"))
    }
    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(a.t("Перезапустить ADB?", "Restart ADB?")) },
            text = {
                Text(
                    a.t(
                        "Соединение с компьютером кратко прервётся. Требуется доступ root.",
                        "The computer will briefly disconnect. Root access is required."
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    a.io {
                        status =
                            a.t("Ожидание root и перезапуска…", "Waiting for root and restart…")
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
                }) { Text(a.t("Перезапустить", "Restart")) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(a.t("Отмена", "Cancel")) }
            }
        )
    }
}

@Composable internal fun PanelDialogs(a: LauncherActivity) {
    val prompt = a.prompt
    if (prompt in listOf("create", "verify")) {
        var value by remember(prompt) { mutableStateOf("") }
        var confirm by remember(prompt) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { a.cancelPrompt() },
            title = {
                Text(
                    if (prompt ==
                        "create"
                    ) {
                        a.t("Новый PIN", "New PIN")
                    } else {
                        "PIN"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PinField(value, { value = it }, "PIN · 4–12")
                    if (prompt ==
                        "create"
                    ) {
                        PinField(confirm, { confirm = it }, a.t("Повторите PIN", "Repeat PIN"))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !a.busy && value.length >= 4, onClick = {
                    a.unlock(value, confirm)
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { a.cancelPrompt() }) { Text(a.t("Отмена", "Cancel")) }
            }
        )
    } else if (prompt == "enterKiosk") {
        AlertDialog(
            onDismissRequest = {
                a.cancelPrompt()
            },
            title = {
                Text(
                    a.t(
                        "Включить киоск?",
                        "Enable kiosk?"
                    )
                )
            },
            text = {
                Text(
                    a.t(
                        "Для выхода нажмите пять раз в левом верхнем углу и введите PIN. " +
                            "Системная блокировка требует Device Owner.",
                        "To exit, tap the top-left corner five times and enter the PIN. " +
                            "System lock requires Device Owner."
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
        AlertDialog(
            onDismissRequest = {
                a.selection = null
                a.command("picker", JSONObject().put("enabled", false))
            },
            title = { Text(a.t("Элемент страницы", "Page element")) },
            text = {
                Column {
                    Text(node?.optString("selector").orEmpty().take(240))
                    Text(node?.optString("text").orEmpty().take(100))
                    Row {
                        TextButton(onClick = {
                            a.command("parent")
                        }) { Text(a.t("↑ Родитель", "↑ Parent")) }
                        TextButton(onClick = {
                            a.command("child")
                        }) { Text(a.t("↓ Потомок", "↓ Child")) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    a.confirmSelection()
                }) { Text(if (a.bindingMode) a.t("Привязать", "Bind") else a.t("Скрыть", "Hide")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    a.selection = null
                    a.command("picker", JSONObject().put("enabled", false))
                }) { Text(a.t("Отмена", "Cancel")) }
            }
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
                        Text(item.optString("tag") + "  " + item.optString("text").take(50))
                    }
                }
            }
        }, confirmButton = {
            TextButton(onClick = { a.tree = null }) { Text(a.t("Закрыть", "Close")) }
        })
    }
}

@Composable private fun PinField(value: String, change: (String) -> Unit, title: String) {
    OutlinedTextField(
        value,
        {
            if (it.length <= 12 &&
                it.all { c -> c in '0'..'9' }
            ) {
                change(it)
            }
        },
        singleLine = true,
        label = { Text(title) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
    )
}
