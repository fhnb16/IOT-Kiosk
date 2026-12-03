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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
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
                    "weather" -> WeatherOptions()
                    "gestures" -> Gestures()
                    "assistant" -> Assistant()
                }
            }
        }
    }

    @Composable private fun Flag(key: String, title: String, default: Boolean): Boolean {
        var checked by remember { mutableStateOf(p.getBoolean(key, default)) }
        ListItem(
            headlineContent = { Text(title) },
            trailingContent = { Switch(checked, onCheckedChange = null) },
            modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch) {
                checked = it
                p.edit().putBoolean(key, it).apply()
                onChange()
            }
        )
        return checked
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

    @Composable private fun Screen() {
        var idle by remember { mutableStateOf(p.getInt("idle", 5).toString()) }
        var wake by remember { mutableStateOf(p.getInt("wakeSeconds", 30).toString()) }
        var start by remember { mutableStateOf(p.getString("start", "02:00").orEmpty()) }
        var end by remember { mutableStateOf(p.getString("end", "07:00").orEmpty()) }
        var days by remember { mutableIntStateOf(p.getInt("days", 127)) }
        var lux by remember { mutableStateOf(p.getInt("lightLux", 50).toString()) }
        val sensors = remember { a.getSystemService(SensorManager::class.java) }
        Field(tr("Бездействие, мин • 0–240 (0 = выкл.)", "Idle minutes • 0–240 (0 = off)"), idle, {
            idle =
                it
        }, number = true)
        Flag("idleBlack", tr("Чёрный экран при бездействии", "Black screen when idle"), false)
        if (Flag("night", tr("Чёрный экран по расписанию", "Scheduled black screen"), false)) {
            Field(tr("Начало, ЧЧ:ММ", "Start, HH:MM"), start, { start = it })
            Field(tr("Конец, ЧЧ:ММ", "End, HH:MM"), end, { end = it })
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DayOfWeek.values().forEachIndexed { i, d ->
                    val bit = 1 shl i
                    FilterChip(
                        days and bit != 0,
                        onClick = { days = days xor bit },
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
        Field(tr("Пробуждение, с • 5–600", "Wake duration, s • 5–600"), wake, {
            wake = it
        }, number = true)
        val light = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT) != null
        if (light) {
            Flag(
                "lightWake",
                tr("Разбудить при повышении освещения", "Wake when the light rises"),
                false
            )
            Field(tr("Порог, лк • 2–10000", "Threshold, lx • 2–10000"), lux, {
                lux = it
            }, number = true)
        } else {
            Text(
                tr(
                    "Датчик освещения отсутствует. Для пробуждения коснитесь экрана.",
                    "No ambient light sensor. Touch the screen to wake."
                )
            )
        }
        if (sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null) {
            Flag("proximityWake", tr("Разбудить при приближении", "Wake on proximity"), false)
        }
        Save {
            val from = runCatching { LocalTime.parse(start) }.getOrNull()
            val to = runCatching { LocalTime.parse(end) }.getOrNull()
            val minutes = idle.toIntOrNull()
            val seconds = wake.toIntOrNull()
            val threshold = lux.toIntOrNull()
            if (from == null || to == null || from == to || minutes == null || minutes !in 0..240 ||
                seconds == null || seconds !in 5..600 || threshold == null ||
                threshold !in 2..10000
            ) {
                invalid()
            } else {
                p.edit().putString(
                    "start",
                    from.toString()
                ).putString("end", to.toString()).putInt("days", days)
                    .putInt(
                        "idle",
                        minutes
                    ).putInt("wakeSeconds", seconds).putInt("lightLux", threshold).apply()
                saved()
            }
        }
        Flag(
            "shiftContent",
            tr("Сдвиг панели на 2 пикселя раз в минуту", "Shift panel by 2 pixels each minute"),
            false
        )
        Brightness()
    }

    @Composable private fun Brightness() {
        var expanded by remember { mutableStateOf(false) }
        OutlinedButton(onClick = {
            expanded = !expanded
        }) { Text(tr("Расписание яркости", "Brightness schedule")) }
        if (!expanded) return
        Flag("brightnessPlan", tr("Яркость по времени суток", "Use scheduled brightness"), false)
        val points = remember { BrightnessPlan.defaults }
        val times = remember {
            mutableStateListOf(
                *points.map { (id, point) ->
                    p.getString(id + "At", point.time.toString()).orEmpty()
                }.toTypedArray()
            )
        }
        val values = remember {
            mutableStateListOf(
                *points.map { (id, point) ->
                    p.getInt(id + "Pct", point.percent).toString()
                }.toTypedArray()
            )
        }
        val titles = listOf(tr("День", "Day"), tr("Вечер", "Evening"), tr("Ночь", "Night"))
        points.forEachIndexed { index, _ ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Field(
                        titles[index] + " • " + tr("ЧЧ:ММ", "HH:MM"),
                        times[index],
                        { times[index] = it }
                    )
                }
                Column(Modifier.weight(1f)) {
                    Field(
                        tr("Яркость, %", "Brightness, %"),
                        values[index],
                        { values[index] = it },
                        number = true
                    )
                }
            }
        }
        OutlinedButton(onClick = {
            val config = runCatching {
                points.indices.map {
                    BrightnessPoint(LocalTime.parse(times[it]), values[it].toInt())
                }
                    .also { BrightnessPlan(it) }
            }.getOrNull()
            if (config == null) {
                invalid()
            } else {
                val changes = p.edit()
                config.forEachIndexed { index, point ->
                    val id = points[index].first
                    changes.putString(
                        id + "At",
                        point.time.toString()
                    ).putInt(id + "Pct", point.percent)
                }
                changes.apply()
                saved()
            }
        }) { Text(tr("Применить расписание", "Apply schedule")) }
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
        Flag("pill", tr("Полоска навигации", "Navigation pill"), true)
        Flag("drop", tr("Плавающая капля", "Floating droplet"), true)
        Flag("edges", tr("Свайпы от краёв", "Edge swipes"), true)
        GestureZoneEditor()
        GestureCalibration()
        Text(
            tr(
                "Удерживайте каплю для ассистента. Дважды коснитесь полоски для чёрного экрана.",
                "Hold the droplet for the assistant. Double-tap the pill for a black screen."
            )
        )
        val connected = PanelNavigation.connected()
        Text(
            if (connected) {
                tr("Специальные возможности подключены", "Accessibility connected")
            } else {
                tr("Специальные возможности отключены", "Accessibility disconnected")
            }
        )
        val recovery = remember(connected, refresh) { PanelNavigation.needsRecovery(a) }
        if (recovery) {
            Text(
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
        OtherApps()
    }

    @Composable private fun GestureZoneEditor() {
        var side by remember { mutableStateOf(GestureZones.side(p).toString()) }
        var bottom by remember {
            mutableStateOf(
                if (p.contains(
                        GestureZones.BOTTOM
                    )
                ) {
                    GestureZones.bottom(p, false).toString()
                } else {
                    ""
                }
            )
        }
        Text(tr("Зоны касания", "Touch zones"), style = MaterialTheme.typography.titleMedium)
        Field(tr("Ширина боковой зоны, 16–24 dp", "Side zone width, 16–24 dp"), side, {
            side = it
        }, true)
        Field(tr("Высота нижней зоны, 24–32 dp", "Bottom zone height, 24–32 dp"), bottom, {
            bottom =
                it
        }, true)
        Text(
            tr(
                "Пустая высота — 26 dp в панели и 24 dp поверх приложений.",
                "Leave height empty for 26 dp in the panel and 24 dp over other apps."
            )
        )
        val width = side.toIntOrNull()
        val height = bottom.toIntOrNull()
        Button(
            enabled = width != null && width in GestureZones.sideRange &&
                (bottom.isEmpty() || (height != null && height in GestureZones.bottomRange)),
            onClick = {
                if (width != null) {
                    val edit = p.edit().putInt(GestureZones.SIDE, width)
                    if (height ==
                        null
                    ) {
                        edit.remove(GestureZones.BOTTOM)
                    } else {
                        edit.putInt(GestureZones.BOTTOM, height)
                    }
                    edit.apply()
                    saved()
                }
            }
        ) { Text(tr("Применить размеры", "Apply sizes")) }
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
            style = MaterialTheme.typography.titleMedium
        )
        Text(message)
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
            if (component.isNotBlank()) Text(component)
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
                list.forEach { (label, target) ->
                    TextButton(onClick = {
                        component = target
                        picking = false
                    }) { Text(label) }
                }
            }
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
        Save {
            val h = height.toIntOrNull()
            val s = seconds.toIntOrNull()
            if (h == null || h !in 30..90 || s == null || s !in 5..600 ||
                (mode != "app" && !httpsAddress(url)) ||
                (mode == "app" && ComponentName.unflattenFromString(component) == null)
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
