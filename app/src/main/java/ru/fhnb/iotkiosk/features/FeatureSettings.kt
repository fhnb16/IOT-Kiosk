package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.fhnb.iotkiosk.Hint
import ru.fhnb.iotkiosk.NumberSetting
import ru.fhnb.iotkiosk.SettingsGroup
import ru.fhnb.iotkiosk.SliderSetting
import ru.fhnb.iotkiosk.StatusLine
import ru.fhnb.iotkiosk.TimeSetting
import ru.fhnb.iotkiosk.Toggle

internal class FeatureSettings(
    private val a: Activity,
    private val photoSelection: PhotoSelection,
    private val tiles: () -> List<DisplayTile>,
    private val onChange: () -> Unit
) {
    private val p = a.panelPrefs
    private fun tr(ru: String, en: String) = a.words(ru, en)

    @Composable fun Content(section: String) {
        key(section) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (section) {
                    "screen" -> Screen()
                    "saver" -> Saver()
                    "weather" -> SettingsGroup { WeatherOptions() }
                    "gestures" -> Gestures()
                    "assistant" -> SettingsGroup { Assistant() }
                }
            }
        }
    }

    @Composable private fun Flag(key: String, title: String, default: Boolean): Boolean {
        var checked by remember { mutableStateOf(p.getBoolean(key, default)) }
        Toggle(title, checked) {
            checked = it
            p.edit().putBoolean(key, it).apply()
            onChange()
        }
        return checked
    }

    /** Same surface as the settings groups, so every section reads as one system. */
    @Composable private fun Card(
        modifier: Modifier,
        content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
    ) {
        androidx.compose.material3.Surface(
            modifier,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) { Column(content = content) }
    }

    @Composable private fun OptionRow(
        title: String,
        selected: Boolean,
        enabled: Boolean = true,
        choose: () -> Unit
    ) {
        ListItem(
            headlineContent = { Text(title) },
            leadingContent = { RadioButton(selected, onClick = null, enabled = enabled) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth().selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = choose
            )
        )
    }

    @Composable private fun Field(
        label: String,
        value: String,
        onChange: (String) -> Unit,
        number: Boolean = false,
        secret: Boolean = false
    ) {
        OutlinedTextField(
            value,
            onValueChange = {
                onChange(it.take(2048))
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = {
                Text(label)
            },
            visualTransformation = if (secret) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = when {
                    secret -> KeyboardType.Password
                    number -> KeyboardType.Number
                    else -> KeyboardType.Text
                }
            )
        )
    }

    @Composable private fun Save(action: () -> Unit) =
        Button(modifier = Modifier.defaultMinSize(minHeight = 48.dp), onClick = action) {
            Text(tr("Сохранить", "Save"))
        }
    private fun saved() {
        onChange()
        a.notice("Сохранено", "Saved")
    }
    private fun invalid() = a.notice("Проверьте значения полей", "Check the values in the form")

    private fun store(change: android.content.SharedPreferences.Editor.() -> Unit) {
        p.edit().also { it.change() }.apply()
        onChange()
    }

    private fun time(key: String, default: String): LocalTime =
        runCatching { LocalTime.parse(p.getString(key, default)) }
            .getOrDefault(LocalTime.parse(default))

    /** Every control saves immediately, so leaving the screen never loses a change. */
    @Composable private fun Screen() {
        var start by remember { mutableStateOf(time("start", "02:00")) }
        var end by remember { mutableStateOf(time("end", "07:00")) }
        var days by remember { mutableIntStateOf(p.getInt("days", 127)) }
        val sensors = remember { a.getSystemService(SensorManager::class.java) }
        SettingsGroup(tr("Сон при бездействии", "Sleep when idle")) {
            SliderSetting(
                tr("Включать заставку через", "Start screensaver after"),
                p.getInt("idle", 5).coerceIn(0, 240),
                0..240,
                format = { if (it == 0) tr("никогда", "never") else tr("$it мин", "$it min") }
            ) { store { putInt("idle", it) } }
            Flag("idleBlack", tr("Чёрный экран вместо заставки", "Black screen instead"), false)
        }
        SettingsGroup(tr("Ночной режим", "Night mode")) {
            if (Flag("night", tr("Чёрный экран по расписанию", "Scheduled black screen"), false)) {
                TimeSetting(tr("Начало", "Start"), start) {
                    if (it == end) {
                        same()
                    } else {
                        start = it
                        store { putString("start", it.toString()) }
                    }
                }
                TimeSetting(tr("Конец", "End"), end) {
                    if (it == start) {
                        same()
                    } else {
                        end = it
                        store { putString("end", it.toString()) }
                    }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DayOfWeek.values().forEachIndexed { i, d ->
                        val bit = 1 shl i
                        FilterChip(
                            days and bit != 0,
                            onClick = {
                                val next = days xor bit
                                // At least one day keeps the schedule meaningful.
                                if (next != 0) {
                                    days = next
                                    store { putInt("days", next) }
                                }
                            },
                            label = {
                                Text(
                                    d.getDisplayName(
                                        TextStyle.SHORT,
                                        Locale.forLanguageTag(a.panelLanguage())
                                    )
                                )
                            }
                        )
                    }
                }
            }
            SliderSetting(
                tr("Не гаснуть после касания", "Stay awake after a touch"),
                p.getInt("wakeSeconds", 30).coerceIn(5, 600),
                5..600,
                step = 5,
                format = { tr("$it с", "$it s") }
            ) { store { putInt("wakeSeconds", it) } }
            Hint(
                tr(
                    "Сколько экран остаётся включённым, если коснуться его ночью или в чёрном режиме.",
                    "How long the screen stays on after a touch at night or in black mode."
                )
            )
        }
        SettingsGroup(tr("Пробуждение", "Wake")) {
            if (sensors?.getDefaultSensor(Sensor.TYPE_LIGHT) != null) {
                val light = Flag(
                    "lightWake",
                    tr("Разбудить при включении света", "Wake when the light turns on"),
                    false
                )
                if (light) {
                    NumberSetting(
                        tr("Порог освещённости", "Light threshold"),
                        p.getInt("lightLux", 50).coerceIn(2, 10000),
                        2..10000,
                        tr("лк", "lx")
                    ) { store { putInt("lightLux", it) } }
                }
            } else {
                StatusLine(
                    null,
                    tr(
                        "Датчика освещения нет. Для пробуждения коснитесь экрана.",
                        "No ambient light sensor. Touch the screen to wake."
                    )
                )
            }
            if (sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null) {
                Flag("proximityWake", tr("Разбудить при приближении", "Wake on proximity"), false)
            }
        }
        SettingsGroup(tr("Защита экрана", "Screen care")) {
            Flag(
                "shiftContent",
                tr(
                    "Сдвигать панель на 2 пикселя раз в минуту",
                    "Shift panel by 2 pixels each minute"
                ),
                false
            )
            Hint(
                tr(
                    "Снижает риск выгорания при постоянно открытой странице.",
                    "Reduces burn-in risk while the page stays open."
                )
            )
        }
        Brightness()
    }

    private fun same() = a.notice(
        "Начало и конец должны различаться",
        "Start and end must be different"
    )

    @Composable private fun Brightness() {
        SettingsGroup(tr("Яркость по расписанию", "Scheduled brightness")) {
            if (!Flag(
                    "brightnessPlan",
                    tr("Менять яркость по времени суток", "Change brightness by time of day"),
                    false
                )
            ) {
                return@SettingsGroup
            }
            val points = remember { BrightnessPlan.defaults }
            val times = remember {
                mutableStateListOf(
                    *points.map { (id, point) -> time(id + "At", point.time.toString()) }
                        .toTypedArray()
                )
            }
            val values = remember {
                mutableStateListOf(
                    *points.map { (id, point) ->
                        p.getInt(id + "Pct", point.percent).coerceIn(1, 100)
                    }.toTypedArray()
                )
            }
            fun persist(): Boolean {
                val config = runCatching {
                    points.indices.map { BrightnessPoint(times[it], values[it]) }
                        .also { BrightnessPlan(it) }
                }.getOrNull() ?: return false
                store {
                    config.forEachIndexed { index, point ->
                        val id = points[index].first
                        putString(
                            id + "At",
                            point.time.toString()
                        ).putInt(id + "Pct", point.percent)
                    }
                }
                return true
            }
            val titles = listOf(tr("День", "Day"), tr("Вечер", "Evening"), tr("Ночь", "Night"))
            points.indices.forEach { index ->
                Text(
                    titles[index],
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.titleSmall
                )
                TimeSetting(tr("Начинается в", "Starts at"), times[index]) {
                    val previous = times[index]
                    times[index] = it
                    if (!persist()) {
                        times[index] = previous
                        a.notice(
                            "Время периодов должно различаться",
                            "Periods need different times"
                        )
                    }
                }
                SliderSetting(
                    tr("Яркость", "Brightness"),
                    values[index],
                    1..100,
                    step = 5,
                    format = { "$it %" }
                ) {
                    values[index] = it
                    persist()
                }
            }
        }
    }

    @Composable private fun Saver() {
        var caption by remember { mutableStateOf(p.getString("caption", "").orEmpty()) }
        var interval by remember { mutableStateOf(p.getInt("slideSec", 30).toString()) }
        var sensorSeconds by remember { mutableStateOf(p.getInt("saverSensorSec", 10).toString()) }
        var photos by remember { mutableStateOf(PhotoSelection.read(a)) }
        var styleOpen by remember { mutableStateOf(false) }
        var block by remember { mutableStateOf(SaverBlock.CLOCK) }
        var previewVersion by remember { mutableIntStateOf(0) }
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(tr("Фотографии", "Photos"), style = MaterialTheme.typography.titleMedium)
                Text(
                    tr(
                        "${photos.size} из 20 · порядок показа слева направо",
                        "${photos.size} of 20 · shown from left to right"
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (photos.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        photos.forEachIndexed { index, photo ->
                            PhotoPreview(
                                activity = a,
                                uri = photo,
                                index = index,
                                count = photos.size,
                                translate = ::tr,
                                onMove = { delta ->
                                    val target = index + delta
                                    if (target in photos.indices) {
                                        val reordered = photos.toMutableList()
                                        val moved = reordered.removeAt(index)
                                        reordered.add(target, moved)
                                        photos = reordered
                                        photoSelection.save(photos)
                                        previewVersion++
                                    }
                                },
                                onRemove = {
                                    photos = photos.filterIndexed { item, _ -> item != index }
                                    photoSelection.save(photos)
                                    previewVersion++
                                }
                            )
                        }
                    }
                } else {
                    Text(
                        tr(
                            "Пока нет фото. Выберите несколько изображений, чтобы они сменялись на заставке.",
                            "No photos yet. Choose images to rotate on the screensaver."
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                OutlinedButton(
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    onClick = {
                        photoSelection.pick { selected ->
                            photos = selected
                            previewVersion++
                        }
                    }
                ) {
                    Text(
                        if (photos.isEmpty()) {
                            tr("Добавить фотографии", "Add photos")
                        } else {
                            tr("Добавить ещё", "Add more")
                        }
                    )
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    tr("Содержимое и интервалы", "Content and timing"),
                    style = MaterialTheme.typography.titleMedium
                )
                Flag("hour24", tr("24-часовые часы", "24-hour clock"), true)
                Flag(
                    "shift",
                    tr(
                        "Сдвиг текста на 2 пикселя раз в минуту",
                        "Shift text by 2 pixels each minute"
                    ),
                    true
                )
                Field(tr("Подпись", "Caption"), caption, { caption = it.take(100) })
                Field(tr("Смена фото, с · 10–3600", "Photo interval, s · 10–3600"), interval, {
                    interval = it
                }, number = true)
                Field(
                    tr("Обновление датчиков, с · 10–300", "Sensor refresh, seconds · 10–300"),
                    sensorSeconds,
                    { sensorSeconds = it },
                    number = true
                )
                Save {
                    val sec = interval.toIntOrNull()
                    val sensors = sensorSeconds.toIntOrNull()
                    if (sec == null || sec !in 10..3600 || sensors == null || sensors !in 10..300) {
                        invalid()
                    } else {
                        p.edit().putString("caption", caption).putInt("slideSec", sec)
                            .putInt("saverSensorSec", sensors).apply()
                        previewVersion++
                        saved()
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    tr("Расположение блоков", "Block layout"),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    tr(
                        "Выберите место на сетке или перетащите блок в предпросмотре.",
                        "Choose a grid position or drag the block in the preview."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SaverBlock.values().forEach { choice ->
                        FilterChip(
                            selected = choice == block,
                            onClick = {
                                block = choice
                                previewVersion++
                            },
                            label = { Text(tr(choice.labelRu, choice.labelEn)) }
                        )
                    }
                }
                key(previewVersion) {
                    AndroidView(
                        factory = {
                            SaverView(
                                a,
                                tiles,
                                {},
                                editing = true,
                                selectedBlock = block,
                                onBlockSelected = { block = it }
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(380.dp)
                    )
                }
                PositionGrid(block) { column, row ->
                    p.edit().putFloat(block.field("x"), column / 2f)
                        .putFloat(block.field("y"), row / 2f).apply()
                    previewVersion++
                }
                OutlinedButton(onClick = { styleOpen = !styleOpen }) {
                    Text(
                        if (styleOpen) {
                            tr("Скрыть оформление", "Hide style options")
                        } else {
                            tr("Оформление и видимость", "Style and visibility")
                        }
                    )
                }
                if (styleOpen) {
                    key(block, previewVersion) {
                        BlockOptions(block) { previewVersion++ }
                    }
                }
            }
        }
    }

    @Composable private fun PositionGrid(block: SaverBlock, onPosition: (Int, Int) -> Unit) {
        val column = (p.getFloat(block.field("x"), p.getFloat("saverX", 0.5f)) * 2)
            .roundToInt().coerceIn(0, 2)
        val row = (p.getFloat(block.field("y"), p.getFloat("saverY", 0.5f)) * 2)
            .roundToInt().coerceIn(0, 2)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                tr("Положение на экране", "Screen position"),
                style = MaterialTheme.typography.labelLarge
            )
            repeat(3) { y ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(3) { x ->
                        val selected = x == column && y == row
                        FilterChip(
                            selected = selected,
                            onClick = { onPosition(x, y) },
                            label = {
                                Text(listOf("↖", "↑", "↗", "←", "●", "→", "↙", "↓", "↘")[y * 3 + x])
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .semantics {
                                    contentDescription = tr(
                                        listOf(
                                            "Слева сверху", "Сверху", "Справа сверху",
                                            "Слева", "По центру", "Справа",
                                            "Слева снизу", "Снизу", "Справа снизу"
                                        )[y * 3 + x],
                                        listOf(
                                            "Top left", "Top", "Top right", "Left", "Center",
                                            "Right", "Bottom left", "Bottom", "Bottom right"
                                        )[
                                            y * 3 +
                                                x
                                        ]
                                    )
                                }
                        )
                    }
                }
            }
        }
    }

    @Composable private fun BlockOptions(block: SaverBlock, refresh: () -> Unit) {
        val style = remember { block.style(p) }
        var visible by remember { mutableStateOf(style.visible) }
        var size by remember { mutableStateOf(style.size.toString()) }
        var color by remember { mutableStateOf(style.color) }
        var opacity by remember { mutableStateOf(style.opacity.toString()) }
        var layer by remember { mutableStateOf(style.layer.toString()) }
        var showColorPicker by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Показывать блок", "Show block"), Modifier.weight(1f))
            Switch(visible, onCheckedChange = { visible = it })
        }
        Field(tr("Размер текста, sp • 12–96", "Text size, sp • 12–96"), size, {
            size = it
        }, number = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Surface(
                Modifier.size(36.dp),
                shape = androidx.compose.foundation.shape.CircleShape,
                color = runCatching {
                    androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(color))
                }.getOrDefault(MaterialTheme.colorScheme.onSurface)
            ) {}
            OutlinedButton(onClick = { showColorPicker = true }) {
                Text(tr("Цвет текста", "Text color"))
            }
        }
        Field(tr("Непрозрачность, % • 25–100", "Opacity, % • 25–100"), opacity, {
            opacity = it
        }, number = true)
        Field(tr("Слой • 0–4", "Layer • 0–4"), layer, { layer = it }, number = true)
        OutlinedButton(onClick = {
            val sp = size.toIntOrNull()
            val alpha = opacity.toIntOrNull()
            val z = layer.toIntOrNull()
            if (sp == null || sp !in 12..96 || alpha == null || alpha !in 25..100 || z == null ||
                z !in 0..4 ||
                !Regex("#[0-9a-fA-F]{6}").matches(color)
            ) {
                invalid()
            } else {
                p.edit().putInt(block.field("size"), sp).putInt(block.field("opacity"), alpha)
                    .putBoolean(block.field("visible"), visible).putInt(block.field("layer"), z)
                    .putString(block.field("color"), color).apply()
                refresh()
            }
        }) { Text(tr("Применить к блоку", "Apply to block")) }
        if (showColorPicker) {
            ru.fhnb.iotkiosk.AccentColorPickerDialog(
                initialColor = color,
                translate = ::tr,
                onDismiss = { showColorPicker = false },
                onApply = {
                    color = it
                    showColorPicker = false
                }
            )
        }
    }

    @Composable private fun WeatherOptions() {
        var source by remember { mutableStateOf(Weather.source(a)) }
        var apiKey by remember { mutableStateOf("") }
        var search by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf(Weather.place(a)) }
        var results by remember { mutableStateOf(emptyList<Place>()) }
        var busy by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf("") }
        val jobs = rememberCoroutineScope()
        for (provider in WeatherSource.values()) {
            val label = if (provider ==
                WeatherSource.NONE
            ) {
                tr("Выключена", "Off")
            } else {
                provider.title
            }
            OptionRow(label, provider == source, enabled = !busy) {
                source = provider
                apiKey = ""
                results = emptyList()
                note = ""
            }
        }
        if (source != WeatherSource.NONE) {
            if (source == WeatherSource.OPEN_WEATHER) {
                val known = Weather.hasKey(a, source)
                Field(
                    if (known) {
                        tr(
                            "Заменить сохранённый ключ",
                            "Replace stored API key"
                        )
                    } else {
                        tr("Ключ API", "API key")
                    },
                    apiKey,
                    {
                        apiKey =
                            it
                    },
                    secret = true
                )
            }
            if (source == WeatherSource.YANDEX) {
                Text(
                    tr(
                        "Яндекс получает координаты выбранного города. Ключ API не нужен.",
                        "Yandex receives the selected city's coordinates. No API key is needed."
                    )
                )
            }
            Text(
                if (source ==
                    WeatherSource.OPEN_WEATHER
                ) {
                    tr("Поиск городов через OpenWeather", "City search by OpenWeather")
                } else {
                    tr(
                        "Поиск городов через Open-Meteo и GeoNames",
                        "City search by Open-Meteo and GeoNames"
                    )
                }
            )
            Field(tr("Название города", "City name"), search, { search = it })
            OutlinedButton(enabled = !busy && search.trim().length >= 2, onClick = {
                busy = true
                jobs.launch {
                    try {
                        results = Weather.cities(a, search.trim().take(80), source, apiKey)
                        note = if (results.isEmpty()) {
                            tr(
                                "Ничего не найдено",
                                "No cities found"
                            )
                        } else {
                            ""
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        note =
                            tr(
                                "Поиск не удался. Проверьте подключение.",
                                "Search failed. Check your connection."
                            )
                    } finally {
                        busy = false
                    }
                }
            }) {
                Text(
                    if (busy) {
                        tr(
                            "Идёт поиск…",
                            "Searching…"
                        )
                    } else {
                        tr("Найти город", "Search cities")
                    }
                )
            }
            results.forEach { place ->
                TextButton(onClick = {
                    selected = place
                    results = emptyList()
                    note = ""
                }) { Text(place.name) }
            }
            if (note.isNotEmpty()) Text(note)
            selected?.let { Text(tr("Город • ", "City • ") + it.name) }
        }
        Save {
            val city = selected
            if (source != WeatherSource.NONE &&
                (
                    city == null ||
                        (
                            source == WeatherSource.OPEN_WEATHER && apiKey.isBlank() &&
                                !Weather.hasKey(a, source)
                            )
                    )
            ) {
                invalid()
            } else if (!busy) {
                val success = runCatching {
                    if (source == WeatherSource.OPEN_WEATHER) {
                        Weather.saveKey(a, source, apiKey)
                    }
                    val edit = p.edit().putString("source", source.name)
                    city?.let {
                        edit.putString(
                            "city",
                            it.name
                        ).putLong("lat", it.lat.toBits()).putLong("lon", it.lon.toBits())
                    }
                    edit.apply()
                }.isSuccess
                if (success) {
                    apiKey = ""
                    saved()
                } else {
                    a.notice("Хранилище ключей недоступно", "Android Keystore is unavailable")
                }
            }
        }
    }

    @Composable private fun Gestures() {
        var refresh by remember { mutableIntStateOf(0) }
        val settings =
            rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                refresh++
            }
        SettingsGroup(tr("Элементы управления", "Controls")) {
            Flag("pill", tr("Полоска навигации", "Navigation pill"), true)
            Flag("drop", tr("Плавающая капля", "Floating droplet"), true)
            Flag("edges", tr("Свайпы от краёв", "Edge swipes"), true)
            Hint(
                tr(
                    "Удерживайте каплю для ассистента. Дважды коснитесь полоски для чёрного экрана.",
                    "Hold the droplet for the assistant. Double-tap the pill for a black screen."
                )
            )
        }
        SettingsGroup { GestureZoneEditor() }
        SettingsGroup { GestureCalibration() }
        SettingsGroup(tr("Системная навигация", "System navigation")) {
            val connected = PanelNavigation.connected()
            StatusLine(
                connected,
                if (connected) {
                    tr("Специальные возможности подключены", "Accessibility connected")
                } else {
                    tr("Специальные возможности отключены", "Accessibility disconnected")
                }
            )
            val recovery = remember(connected, refresh) { PanelNavigation.needsRecovery(a) }
            if (recovery) {
                Hint(
                    tr(
                        "Для системных жестов включите IOT Kiosk в специальных возможностях.",
                        "For system gestures, enable IOT Kiosk in Accessibility."
                    )
                )
            }
            OutlinedButton(onClick = {
                runCatching { settings.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .onFailure {
                        a.notice("Системные настройки недоступны", "System settings unavailable")
                    }
            }) {
                Text(tr("Открыть специальные возможности", "Open Accessibility settings"))
            }
        }
        SettingsGroup(tr("Поверх других приложений", "Over other apps")) { OtherApps() }
    }

    @Composable private fun GestureZoneEditor() {
        var customBottom by remember { mutableStateOf(p.contains(GestureZones.BOTTOM)) }
        Text(tr("Зоны касания", "Touch zones"), style = MaterialTheme.typography.titleSmall)
        SliderSetting(
            tr("Ширина боковой зоны", "Side zone width"),
            GestureZones.side(p),
            GestureZones.sideRange,
            format = { "$it dp" }
        ) { store { putInt(GestureZones.SIDE, it) } }
        Toggle(
            tr("Своя высота нижней зоны", "Custom bottom zone height"),
            customBottom,
            tr(
                "Иначе 26 dp в панели и 24 dp поверх приложений",
                "Otherwise 26 dp in the panel and 24 dp over other apps"
            )
        ) {
            customBottom = it
            store {
                if (it) {
                    putInt(
                        GestureZones.BOTTOM,
                        GestureZones.bottom(p, false)
                    )
                } else {
                    remove(GestureZones.BOTTOM)
                }
            }
        }
        if (customBottom) {
            SliderSetting(
                tr("Высота нижней зоны", "Bottom zone height"),
                GestureZones.bottom(p, false),
                GestureZones.bottomRange,
                format = { "$it dp" }
            ) { store { putInt(GestureZones.BOTTOM, it) } }
        }
    }

    @Composable private fun OtherApps() {
        val status by NavigationBridge.state.collectAsState()
        var overlaysAllowed by remember { mutableStateOf(Settings.canDrawOverlays(a)) }
        val overlays =
            rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                overlaysAllowed = Settings.canDrawOverlays(a)
            }
        val manager = a.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        val message = when (status) {
            BridgeState.OFF -> tr("Shizuku отключён в IOT Kiosk", "Shizuku disabled in IOT Kiosk")

            BridgeState.MISSING -> if (manager == null) {
                tr("Менеджер Shizuku недоступен", "Shizuku manager unavailable")
            } else {
                tr("Сервер Shizuku не подключён", "Shizuku server disconnected")
            }

            BridgeState.DENIED -> tr(
                "Требуется разрешение в Shizuku",
                "Permission required in Shizuku"
            )

            BridgeState.BINDING -> tr(
                "Проверяются команды навигации",
                "Checking navigation actions"
            )

            BridgeState.READY -> tr("Shizuku подключён", "Shizuku connected")

            BridgeState.RETRYING -> tr(
                "Связь со службой потеряна. Повторяем подключение.",
                "Navigation service disconnected. Retrying."
            )

            BridgeState.STOPPED -> tr(
                "Служба не ответила. Проверьте Shizuku и повторите подключение.",
                "Navigation service unavailable. Check Shizuku and reconnect."
            )

            BridgeState.UNSUPPORTED -> tr(
                "Требуется Shizuku 13+ и поддержка команд прошивкой",
                "Requires Shizuku 13+ and firmware navigation commands"
            )
        }
        Text(
            "Shizuku",
            style = MaterialTheme.typography.titleSmall
        )
        StatusLine(
            when (status) {
                BridgeState.READY -> true
                BridgeState.OFF, BridgeState.BINDING, BridgeState.RETRYING -> null
                else -> false
            },
            message
        )
        if (manager != null) {
            OutlinedButton(onClick = {
                runCatching { a.startActivity(manager) }.onFailure {
                    a.notice("Менеджер Shizuku недоступен", "Shizuku manager unavailable")
                }
            }) { Text(tr("Открыть менеджер Shizuku", "Open Shizuku manager")) }
            if (status == BridgeState.MISSING || status == BridgeState.STOPPED) {
                Text(
                    tr(
                        "При запуске через ADB перезапустите Shizuku после перезагрузки. " +
                            "Для root режим автозапуска настраивается в менеджере Shizuku.",
                        "Restart Shizuku after each reboot when using ADB. " +
                            "Root users can configure startup in the Shizuku manager."
                    )
                )
            }
        }
        OutlinedButton(onClick = {
            NavigationBridge.enable(a)
        }) { Text(tr("Подключить Shizuku", "Connect Shizuku")) }
        if (status != BridgeState.OFF) {
            TextButton(onClick = {
                NavigationBridge.disable(a)
            }) { Text(tr("Отключить в IOT Kiosk", "Disconnect in IOT Kiosk")) }
            Text(
                tr(
                    "Разрешение можно отозвать в менеджере Shizuku",
                    "Revoke the system grant in the Shizuku manager"
                )
            )
        }
        val outside = Flag(
            "outsideEdges",
            tr("Краевые жесты поверх других приложений", "Edge gestures over other apps"),
            false
        )
        if (outside) {
            AppGestureEditor(a)
            if (!PanelNavigation.connected()) {
                Text(
                    tr(
                        "Для профилей приложений включите специальные возможности IOT Kiosk.",
                        "Enable IOT Kiosk accessibility to use app-specific gestures."
                    )
                )
            }
        }
        if (outside && !PanelNavigation.connected() && !overlaysAllowed) {
            Text(
                tr(
                    "Включите службу специальных возможностей IOT Kiosk " +
                        "или подключите Shizuku и разрешите показ поверх окон.",
                    "Enable IOT Kiosk accessibility or connect Shizuku and allow display over other apps."
                )
            )
        }
        Text(
            tr(
                "Левая зона — назад. Нижняя — домой. Медленный свайп — недавние приложения.",
                "Left edge for Back. Tap the bottom for Home or swipe up slowly for Recents."
            )
        )
        if (outside && !PanelNavigation.connected() && !overlaysAllowed) {
            OutlinedButton(onClick = {
                val request =
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + a.packageName)
                    )
                runCatching {
                    overlays.launch(request)
                }.onFailure {
                    a.notice("Системные настройки недоступны", "System settings unavailable")
                }
            }) { Text(tr("Разрешение на показ поверх окон", "Display over other apps")) }
        }
    }

    private data class ActivityChoice(
        val label: String,
        val className: String,
        val component: String
    )

    /** Exported, enabled activities of [pkg] this app may start; the launcher screen first. */
    private fun exportedActivities(pkg: String): List<ActivityChoice> = runCatching {
        val system = a.packageManager
        val launcher = system.getLaunchIntentForPackage(pkg)?.component?.className
        @Suppress("DEPRECATION")
        system.getPackageInfo(pkg, android.content.pm.PackageManager.GET_ACTIVITIES)
            .activities.orEmpty()
            .filter { it.exported && it.enabled && permitted(it.permission) }
            .distinctBy { it.name }
            .sortedWith(compareBy({ it.name != launcher }, { it.name }))
            .map { info ->
                val main = if (info.name == launcher) tr(" · главная", " · main") else ""
                ActivityChoice(
                    info.loadLabel(system).toString() + main,
                    info.name,
                    ComponentName(pkg, info.name).flattenToShortString()
                )
            }
    }.getOrDefault(emptyList())

    /** Searchable list: some apps export hundreds of activities. */
    @Composable private fun ActivityPicker(
        choices: List<ActivityChoice>,
        current: String,
        dismiss: () -> Unit,
        pick: (String) -> Unit
    ) {
        var query by remember { mutableStateOf("") }
        val shown = remember(query, choices) {
            choices.filter {
                query.isBlank() || it.label.contains(query, true) ||
                    it.className.contains(query, true)
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(tr("Активити для запуска", "Activity to start")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        query,
                        { query = it.take(80) },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(tr("Поиск", "Search")) }
                    )
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.heightIn(max = 360.dp)
                    ) {
                        items(shown.size) { index ->
                            val choice = shown[index]
                            ListItem(
                                headlineContent = { Text(choice.label) },
                                supportingContent = { Text(choice.className) },
                                leadingContent = {
                                    RadioButton(sameComponent(current, choice.component), null)
                                },
                                colors = ListItemDefaults.colors(
                                    containerColor = Color.Transparent
                                ),
                                modifier = Modifier.selectable(
                                    selected = sameComponent(current, choice.component),
                                    role = Role.RadioButton,
                                    onClick = { pick(choice.component) }
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = dismiss) { Text(tr("Закрыть", "Close")) } }
        )
    }

    private fun permitted(permission: String?) = permission == null ||
        a.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun startable(target: ComponentName): Boolean = target.packageName != a.packageName &&
        runCatching {
            val info = a.packageManager.getActivityInfo(target, 0)
            info.exported && info.enabled && permitted(info.permission)
        }.getOrDefault(false)

    private fun sameComponent(first: String, second: String) =
        ComponentName.unflattenFromString(first) == ComponentName.unflattenFromString(second)

    @Composable private fun Assistant() {
        val modes = listOf(
            "modal" to tr("Окно", "Bottom sheet"),
            "full" to tr("Полный экран", "Full screen"),
            "app" to tr("Приложение", "App")
        )
        var mode by remember { mutableStateOf(p.getString("assistMode", "modal").orEmpty()) }
        var url by remember {
            mutableStateOf(p.getString("assistUrl", "https://alice.yandex.ru/").orEmpty())
        }
        var height by remember { mutableStateOf(p.getInt("assistHeight", 55).toString()) }
        var seconds by remember { mutableStateOf(p.getInt("assistTimeout", 60).toString()) }
        var component by remember { mutableStateOf(p.getString("assistApp", "").orEmpty()) }
        var picking by remember { mutableStateOf(false) }
        for ((key, name) in modes) {
            OptionRow(name, mode == key) { mode = key }
        }
        if (mode == "app") {
            val target = ComponentName.unflattenFromString(component)
            if (component.isNotBlank()) {
                val startable = remember(component) { target?.let(::startable) ?: false }
                val label = remember(component) {
                    target?.let { assistantTargetLabel(a, it) } ?: component
                }
                StatusLine(
                    startable,
                    if (startable) {
                        label
                    } else {
                        tr(
                            "Активити не найдена или закрыта для запуска: $component",
                            "The activity is missing or cannot be started: $component"
                        )
                    }
                )
            }
            OutlinedButton(onClick = {
                picking = !picking
            }) { Text(tr("Выбрать приложение", "Choose app")) }
            if (picking) {
                val list = remember {
                    val system = a.packageManager
                    system.queryIntentActivities(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                        0
                    )
                        .filter {
                            it.activityInfo.exported &&
                                it.activityInfo.packageName != a.packageName
                        }
                        .map {
                            it.loadLabel(system).toString() to
                                ComponentName(
                                    it.activityInfo.packageName,
                                    it.activityInfo.name
                                ).flattenToString()
                        }
                        .sortedBy { it.first.lowercase() }
                }
                list.forEach { (label, launcher) ->
                    TextButton(onClick = {
                        component = launcher
                        picking = false
                    }) { Text(label) }
                }
            }
            // Apps often expose more than their launcher screen: a voice or quick-query activity
            // fits an assistant better, so every exported activity of the app is offered.
            val activities = remember(target?.packageName) {
                target?.packageName?.let { exportedActivities(it) }.orEmpty()
            }
            var choosing by remember { mutableStateOf(false) }
            val focus = androidx.compose.ui.platform.LocalFocusManager.current
            if (activities.size > 1) {
                OutlinedButton(onClick = {
                    // Typing goes to the picker's search, not to the component field behind it.
                    focus.clearFocus()
                    choosing = true
                }) {
                    Text(
                        tr(
                            "Выбрать активити · ${activities.size}",
                            "Choose activity · ${activities.size}"
                        )
                    )
                }
            }
            if (choosing) {
                ActivityPicker(activities, component, { choosing = false }) {
                    component = it
                    choosing = false
                }
            }
            Field(
                tr("Компонент: пакет/класс", "Component: package/class"),
                component,
                { component = it.trim() }
            )
            Hint(
                tr(
                    "Например com.yandex.searchapp/.AssistantActivity. Активити должна быть " +
                        "открыта для запуска другими приложениями.",
                    "For example com.yandex.searchapp/.AssistantActivity. The activity must be " +
                        "exported to other apps."
                )
            )
        } else {
            Field(tr("Адрес ассистента (HTTPS)", "Assistant address (HTTPS)"), url, { url = it })
            if (mode ==
                "modal"
            ) {
                Field(tr("Высота окна, % • 30–90", "Sheet height, % • 30–90"), height, {
                    height =
                        it
                }, number = true)
            }
            Field(
                tr(
                    "Закрыть без взаимодействия, с • 5–600",
                    "Close after inactivity, s • 5–600"
                ),
                seconds,
                {
                    seconds =
                        it
                },
                number = true
            )
        }
        Flag(
            "assistLock",
            tr("Открывать на экране блокировки", "Open on the lock screen"),
            true
        )
        Hint(
            tr(
                "Окно ассистента появится поверх блокировки, а для другого приложения панель " +
                    "сначала попросит её снять. Страница ассистента при этом доступна без " +
                    "разблокировки.",
                "The assistant sheet opens over the lock screen; for another app the panel " +
                    "asks to unlock first. The assistant page is then reachable without unlocking."
            )
        )
        Save {
            val h = height.toIntOrNull()
            val s = seconds.toIntOrNull()
            if (h == null || h !in 30..90 || s == null || s !in 5..600 ||
                (mode != "app" && !httpsAddress(url)) ||
                (
                    mode == "app" &&
                        ComponentName.unflattenFromString(component)?.let(::startable) != true
                    )
            ) {
                invalid()
            } else {
                p.edit().putString(
                    "assistMode",
                    mode
                ).putString("assistUrl", url.trim()).putString("assistApp", component)
                    .putInt("assistHeight", h).putInt("assistTimeout", s).apply()
                saved()
            }
        }
        OutlinedButton(onClick = {
            AssistantActivity.role(a)
        }) { Text(tr("Выбрать системного ассистента", "Choose default assistant")) }
    }
}
