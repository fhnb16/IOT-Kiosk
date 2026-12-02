package ru.fhnb.iotkiosk.features

import java.io.Reader

internal data class WeatherObservation(val temperature: Double, val condition: String? = null)

/** Reads only the server-rendered current conditions summary displayed by the weather page. */
internal object YandexPublicWeather {
    private const val LIMIT = 192_000
    private val summary = Regex(
        """<p\b[^>]{0,400}>[^<]{0,180}погода сейчас\s*:\s*([^<]{1,650})</p>""",
        RegexOption.IGNORE_CASE
    )
    private val temperature = Regex(
        """температура воздуха\s*([+\-−]?\s*\d{1,2})\s*°""",
        RegexOption.IGNORE_CASE
    )
    private val safeCondition = Regex("""[\p{L} ,\-]{2,80}""")

    fun read(reader: Reader): WeatherObservation? {
        val html = StringBuilder()
        val buffer = CharArray(8192)
        while (html.length < LIMIT) {
            val count = reader.read(buffer, 0, minOf(buffer.size, LIMIT - html.length))
            if (count < 0) break
            html.append(buffer, 0, count)
            parse(html)?.let { return it }
        }
        return null
    }

    fun parse(html: CharSequence): WeatherObservation? {
        val block = summary.find(html)?.groupValues?.get(1) ?: return null
        val text = block.replace("&nbsp;", " ").replace("&#160;", " ")
            .replace("&deg;", "°").replace("&#176;", "°")
            .replace("&minus;", "−").replace("&#8722;", "−")
            .replace('\u00a0', ' ')
        val degrees = temperature.find(text)?.groupValues?.get(1)
            ?.replace('−', '-')?.replace(" ", "")?.toIntOrNull() ?: return null
        if (degrees !in -90..65) return null
        val condition = text.substringBefore('.').trim().takeIf(safeCondition::matches)
        return WeatherObservation(degrees.toDouble(), condition)
    }
}
