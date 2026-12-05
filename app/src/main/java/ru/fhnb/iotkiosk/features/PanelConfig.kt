package ru.fhnb.iotkiosk.features

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.roundToInt

internal val Context.panelPrefs: SharedPreferences get() = getSharedPreferences(
    "display",
    Context.MODE_PRIVATE
)
internal val Context.restrictedPanel: Boolean get() =
    getSharedPreferences("panel", Context.MODE_PRIVATE).getString("mode", "PANEL") in
        setOf("KIOSK", "SAFEMODE")
internal fun Context.words(ru: String, en: String): String = if (panelLanguage() == "ru") ru else en
internal fun Context.panelLanguage(): String = runCatching {
    org.json.JSONObject(
        getSharedPreferences("panel", 0).getString("config", "{}") ?: "{}"
    ).optJSONObject("theme")?.optString("locale", "ru")
        ?: "ru"
}.getOrDefault("ru")
internal fun Context.notice(ru: String, en: String) {
    if (this is ru.fhnb.iotkiosk.LauncherActivity) {
        say(words(ru, en))
    } else {
        Toast.makeText(this, words(ru, en), Toast.LENGTH_LONG).show()
    }
}
internal fun Context.dp(value: Int): Int = (resources.displayMetrics.density * value).roundToInt()
internal fun httpsAddress(value: String): Boolean = runCatching {
    val uri = Uri.parse(value)
    uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
}.getOrDefault(false)

/** Days identify the start of each interval, including those continuing past midnight. */
internal data class NightSchedule(
    val start: LocalTime,
    val end: LocalTime,
    val days: Set<DayOfWeek>
) {
    fun state(now: ZonedDateTime): Pair<Boolean, ZonedDateTime?> {
        var asleep = false
        var next: ZonedDateTime? = null
        if (start == end || days.isEmpty()) return false to null
        for (offset in -1L..8L) {
            val date = now.toLocalDate().plusDays(offset)
            if (date.dayOfWeek !in days) continue
            val from = date.atTime(start).atZone(now.zone)
            val to = (if (end < start) date.plusDays(1) else date).atTime(end).atZone(now.zone)
            if (!now.isBefore(from) && now.isBefore(to)) asleep = true
            for (boundary in listOf(from, to)) {
                if (boundary.isAfter(now) && (next == null || boundary < next)) next = boundary
            }
        }
        return asleep to next
    }

    companion object {
        fun read(prefs: SharedPreferences): NightSchedule {
            fun time(key: String, fallback: String) = runCatching {
                LocalTime.parse(prefs.getString(key, fallback))
            }.getOrElse { LocalTime.parse(fallback) }
            val mask = if (prefs.getBoolean("night", false)) prefs.getInt("days", 127) else 0
            return NightSchedule(
                time("start", "02:00"),
                time("end", "07:00"),
                DayOfWeek.values().filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()
            )
        }
    }
}
