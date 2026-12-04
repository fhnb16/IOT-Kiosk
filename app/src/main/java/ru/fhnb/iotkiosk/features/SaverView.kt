package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.toArgb
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import ru.fhnb.iotkiosk.savedPanelColors

data class DisplayTile(
    val name: String,
    val value: String,
    val updatedAt: Long,
    val id: String = name,
    val measurements: Map<String, String> = emptyMap()
)

internal class PhotoSelection(private val activity: Activity) {
    private var onSelectionChanged: ((List<String>) -> Unit)? = null
    private val photos = (activity as? ComponentActivity)?.activityResultRegistry?.register(
        "panel-saver-photos",
        ActivityResultContracts.OpenMultipleDocuments()
    ) { selection ->
        if (selection.isEmpty()) return@register
        val resolver = activity.contentResolver
        val old = read(activity)
        val accepted = mutableListOf<String>()
        selection.distinct().forEach { uri ->
            if (uri.toString() !in old && old.size + accepted.size < 20) {
                val granted = runCatching {
                    resolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }.isSuccess
                if (granted) accepted += uri.toString()
            }
        }
        val merged = old + accepted
        if (accepted.isEmpty()) {
            activity.notice(
                "Провайдер не дал постоянный доступ к фото",
                "The provider did not grant persistent access"
            )
        } else if (merged == old) {
            activity.notice("Эти фото уже добавлены", "These photos are already added")
        } else {
            save(merged)
            onSelectionChanged?.invoke(merged)
            val skipped = selection.size - accepted.size
            activity.notice(
                if (skipped > 0) {
                    "Добавлено фото: ${merged.size}. Лимит — 20."
                } else {
                    "Фото добавлены: ${merged.size}"
                },
                if (skipped > 0) {
                    "Photos added: ${merged.size}. Maximum is 20."
                } else {
                    "Photos added: ${merged.size}"
                }
            )
        }
    }
    fun pick(onSelected: (List<String>) -> Unit) {
        onSelectionChanged = onSelected
        photos?.launch(arrayOf("image/*"))
    }

    fun save(selection: List<String>) {
        val old = read(activity)
        val accepted = selection.distinct().take(20)
        val edit = activity.panelPrefs.edit()
        if (accepted.isEmpty()) {
            edit.remove("photos")
        } else {
            edit.putString("photos", JSONArray(accepted).toString())
        }
        edit.apply()
        releaseObsolete(old, accepted)
    }

    fun clear() {
        save(emptyList())
    }
    private fun releaseObsolete(old: List<String>, keep: List<String>) {
        (old - keep.toSet()).forEach {
            runCatching {
                activity.contentResolver.releasePersistableUriPermission(
                    Uri.parse(it),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }
    fun release() = photos?.unregister()
    companion object {
        fun read(ctx: Context): List<String> = runCatching {
            val a = JSONArray(ctx.panelPrefs.getString("photos", "[]"))
            (0 until minOf(20, a.length())).map(a::getString)
        }.getOrDefault(emptyList())
    }
}

internal class SaverView(
    private val activity: Activity,
    private val tiles: () -> List<DisplayTile>,
    private val onTile: (DisplayTile) -> Unit,
    private val editing: Boolean = false,
    private val selectedBlock: SaverBlock? = null,
    private val onBlockSelected: (SaverBlock) -> Unit = {}
) : FrameLayout(activity) {
    private val prefs = activity.panelPrefs
    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private var photos = PhotoSelection.read(activity)
    private var photoIndex = 0
    private val photo = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val backgroundShade = View(activity).apply { setBackgroundColor(0x63000000) }

    private fun line(size: Float): TextView = TextView(activity).apply {
        textSize = size
        setTextColor(Color.WHITE)
        includeFontPadding = false
        gravity = Gravity.CENTER
    }
    private val clock = line(56f).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings =
            "tnum"
    }
    private val date = line(16f).apply { setTextColor(0xffc7cdca.toInt()) }
    private val weather = line(14f).apply {
        setTextColor(0xffc7cdca.toInt())
        fontFeatureSettings =
            "tnum"
    }
    private val caption = line(15f)
    private val samplingTime = line(12f).apply { gravity = Gravity.END }
    private val roomRows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val blocks = mapOf(
        SaverBlock.CLOCK to clock,
        SaverBlock.DATE to date,
        SaverBlock.CAPTION to caption,
        SaverBlock.WEATHER to weather,
        SaverBlock.ROOMS to roomRows
    )
    private val styles = blocks.keys.associateWith { it.style(prefs) }
    private var reading: WeatherReading? = null
    private val minute = Runnable { drawClock() }
    private val weatherTimer = Runnable { updateWeather() }
    private val slideshow = Runnable { showNextPhoto() }
    private var tileSnapshot = emptyList<DisplayTile>()

    init {
        background = ColorDrawable(0xff161a19.toInt())
        addView(photo, LayoutParams(-1, -1))
        addView(backgroundShade, LayoutParams(-1, -1))
        blocks.forEach { (block, view) ->
            val style = styles.getValue(block)
            view.alpha = style.opacity / 100f
            view.translationZ = style.layer.toFloat()
            view.setPadding(activity.dp(8), 0, activity.dp(8), 0)
            if (view is TextView) {
                view.setTextColor(Color.parseColor(style.color))
                view.textSize = style.size.toFloat()
            }
            if (editing) {
                view.background = GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setStroke(
                        activity.dp(if (block == selectedBlock) 2 else 1),
                        if (block ==
                            selectedBlock
                        ) {
                            activity.savedPanelColors().primary.toArgb()
                        } else {
                            0x80ffffff.toInt()
                        }
                    )
                    cornerRadius = activity.dp(8).toFloat()
                }
            }
            addView(view, LayoutParams(-2, -2))
            if (editing) enableDrag(block, view)
        }
        caption.text = prefs.getString("caption", "")
    }

    private fun enableDrag(block: SaverBlock, target: View) {
        var downX = 0f
        var downY = 0f
        var fromX = 0f
        var fromY = 0f
        target.setOnTouchListener { _, e ->
            val maxX = (width - target.width).coerceAtLeast(0)
            val maxY = (height - target.height).coerceAtLeast(0)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    onBlockSelected(block)
                    downX = e.rawX
                    downY = e.rawY
                    fromX = target.x
                    fromY =
                        target.y
                }

                MotionEvent.ACTION_MOVE -> {
                    target.x = (fromX + e.rawX - downX).coerceIn(0f, maxX.toFloat())
                    target.y = (fromY + e.rawY - downY).coerceIn(0f, maxY.toFloat())
                }

                MotionEvent.ACTION_UP -> {
                    val x = ((target.x / maxX.coerceAtLeast(1)) * 8).roundToInt().coerceIn(0, 8)
                    val y = ((target.y / maxY.coerceAtLeast(1)) * 8).roundToInt().coerceIn(0, 8)
                    prefs.edit().putFloat(
                        block.field("x"),
                        x / 8f
                    ).putFloat(block.field("y"), y / 8f).apply()
                    position()
                }

                MotionEvent.ACTION_CANCEL -> position()
            }
            true
        }
    }

    private fun position() {
        val shift = if (prefs.getBoolean("shift", true) && !editing) {
            when ((System.currentTimeMillis() / 60_000L % 4).toInt()) {
                0 -> 2
                2 -> -2
                else -> 0
            }
        } else {
            0
        }
        val visible = blocks.filterValues { it.visibility == VISIBLE }
        val gap = activity.dp(4)
        val total = visible.values.sumOf { it.height } + gap * (visible.size - 1).coerceAtLeast(0)
        var stackedY = (height - total).coerceAtLeast(0) * prefs.getFloat("saverY", 0.5f)
        for ((block, view) in visible) {
            val maxX = (width - view.width).coerceAtLeast(0).toFloat()
            val maxY = (height - view.height).coerceAtLeast(0).toFloat()
            val x = maxX * prefs.getFloat(block.field("x"), prefs.getFloat("saverX", 0.5f))
            val y = if (prefs.contains(block.field("y"))) {
                maxY *
                    prefs.getFloat(block.field("y"), 0.5f)
            } else {
                stackedY
            }
            view.x = (x + shift).coerceIn(0f, maxX)
            view.y = (y - shift).coerceIn(0f, maxY)
            stackedY += view.height + gap
        }
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - activity.dp(32)
        roomRows.layoutParams.width = available.coerceIn(1, activity.dp(480))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        position()
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        reading = Weather.cached(activity)
        post { if (isAttachedToWindow) drawClock() }
        if (!editing) {
            updateWeather()
            post(slideshow)
        }
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(slideshow)
        main.removeCallbacksAndMessages(null)
        scope?.cancel()
        scope = null
        photo.setImageDrawable(null)
    }
    private fun drawClock() {
        val now = Date()
        clock.text =
            DateFormat.format(if (prefs.getBoolean("hour24", true)) "HH:mm" else "h:mm a", now)
        date.text = java.text.DateFormat.getDateInstance(
            java.text.DateFormat.LONG,
            activity.resources.configuration.locales[0]
        ).format(now)
        val source = Weather.source(activity)
        val value = reading

        val age = value?.let { ((now.time - it.measured) / 60_000L).coerceAtLeast(0) }
        weather.text = if (value != null) {
            val stale = if (age != null &&
                age >= 30
            ) {
                activity.words(" · $age мин назад", " · $age min ago")
            } else {
                ""
            }
            val location = value.place.name.substringBefore(',')
            listOfNotNull("${value.celsius} °C · $location", value.condition)
                .joinToString("\n") + stale
        } else {
            activity.words("Погода пока недоступна", "Weather unavailable")
        }
        refreshReadings(now.time, true)
        blocks.forEach { (block, view) ->
            val hasContent = when (block) {
                SaverBlock.CAPTION -> caption.text.isNotBlank()
                SaverBlock.WEATHER -> source != WeatherSource.NONE
                SaverBlock.ROOMS -> tileSnapshot.isNotEmpty()
                else -> true
            }
            view.visibility = if (hasContent && styles.getValue(block).visible) VISIBLE else GONE
        }
        position()
        main.removeCallbacks(minute)
        main.postDelayed(minute, 60_000 - (now.time % 60_000))
    }
    internal fun refreshReadings(now: Long = System.currentTimeMillis(), force: Boolean = false) {
        val capacity = ((height - activity.dp(96)) / activity.dp(48)).coerceIn(1, 8)
        val latest = tiles().take(capacity)
        val redraw = force || latest.size != tileSnapshot.size || latest.indices.any { i ->
            val old = tileSnapshot[i]
            val fresh = latest[i]
            old.name != fresh.name || old.value != fresh.value || old.id != fresh.id ||
                (now - old.updatedAt) / 60_000 != (now - fresh.updatedAt) / 60_000
        }
        tileSnapshot = latest
        latest.maxOfOrNull { it.updatedAt }?.let { time ->
            val stamp = DateFormat.format("HH:mm:ss", time)
            samplingTime.text = activity.words("Последний опрос в $stamp", "Last sampled at $stamp")
        }
        if (redraw) {
            renderReadings(now)
            roomRows.visibility =
                if (latest.isNotEmpty() &&
                    styles.getValue(SaverBlock.ROOMS).visible
                ) {
                    VISIBLE
                } else {
                    GONE
                }
        }
    }

    private fun renderReadings(now: Long) {
        roomRows.removeAllViews()
        if (tileSnapshot.isEmpty()) return
        val style = styles.getValue(SaverBlock.ROOMS)
        val units = tileSnapshot.flatMap { it.measurements.keys }.distinct()
        val tabular = units.size in 1..3 && tileSnapshot.all { it.measurements.isNotEmpty() } &&
            width >= activity.dp(300)
        val ages = tileSnapshot.map { ((now - it.updatedAt) / 60_000L).coerceAtLeast(0) }
        val commonAge = ages.distinct().singleOrNull()
        fun addRow(label: String, cells: List<String>, header: Boolean, tile: DisplayTile? = null) {
            val row = LinearLayout(activity).apply {
                minimumHeight = activity.dp(if (header) 28 else 48)
                gravity = Gravity.CENTER_VERTICAL
                if (tile != null && !editing) setOnClickListener { onTile(tile) }
            }
            (listOf(label) + cells).forEachIndexed { index, value ->
                val cell = line(style.size * if (header) .78f else 1f).apply {
                    text = value
                    gravity = if (index == 0) Gravity.START else Gravity.END
                    fontFeatureSettings = "tnum"
                    setTextColor(Color.parseColor(style.color))
                    if (header) alpha = .78f
                    if (index == 0) setPadding(0, 0, activity.dp(8), 0)
                }
                val weight = if (index == 0) {
                    1.4f
                } else if (tabular) {
                    1f
                } else {
                    2.4f
                }
                row.addView(cell, LinearLayout.LayoutParams(0, -2, weight))
            }
            roomRows.addView(row)
        }
        if (tabular) addRow(activity.words("Комната", "Room"), units, true)
        tileSnapshot.forEachIndexed { index, tile ->
            val age = ages[index]
            val name = if (commonAge == null && age >= 5) {
                tile.name + activity.words("\n$age мин назад", "\n$age min ago")
            } else {
                tile.name
            }
            val cells = if (tabular) {
                units.map {
                    tile.measurements[it] ?: "—"
                }
            } else {
                listOf(tile.value)
            }
            addRow(name, cells, false, tile)
        }
        samplingTime.textSize = style.size * .78f
        samplingTime.setTextColor(Color.parseColor(style.color))
        samplingTime.alpha = .78f
        roomRows.addView(samplingTime)
    }

    private fun updateWeather() {
        if (Weather.source(activity) == WeatherSource.NONE ||
            Weather.place(activity) == null
        ) {
            return
        }
        scope?.launch {
            try {
                reading = Weather.fetch(activity)
                drawClock()
            } catch (
                e: CancellationException
            ) {
                throw e
            } catch (_: Exception) {
                reading = Weather.cached(activity)
                drawClock()
            }
            main.postDelayed(weatherTimer, Weather.INTERVAL)
        }
    }
    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        val uri = Uri.parse(photos[photoIndex % photos.size])
        photoIndex = (photoIndex + 1) % photos.size
        val maxW = width.coerceIn(240, 1280)
        val maxH = height.coerceIn(240, 1280)
        scope?.launch {
            val bitmap =
                withContext(Dispatchers.IO) { runCatching { decode(uri, maxW, maxH) }.getOrNull() }
            if (isActive && bitmap != null) photo.setImageBitmap(bitmap)
            if (photos.size >
                1
            ) {
                main.postDelayed(
                    slideshow,
                    prefs.getInt("slideSec", 30).coerceIn(10, 3600) * 1000L
                )
            }
        }
    }
    private fun decode(uri: Uri, maxW: Int, maxH: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val resolver = activity.contentResolver
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth < 1 || options.outHeight < 1) return null
        val low = activity.getSystemService(ActivityManager::class.java)?.isLowRamDevice != false
        var sample = 1
        val pixels = options.outWidth.toLong() * options.outHeight
        val cap = if (low) 700_000L else 1_500_000L
        while (pixels / sample / sample > cap ||
            (options.outWidth / sample > 2L * maxW && options.outHeight / sample > 2L * maxH)
        ) {
            sample *=
                2
        }
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        options.inPreferredConfig = if (low) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}
