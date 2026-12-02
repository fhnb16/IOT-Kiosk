package ru.fhnb.iotkiosk

private val measurement = Regex(
    """([+\-−]?\d+(?:[.,]\d+)?)\s*""" +
        """(°\s*[CСF]|℃|℉|%|мм\s*рт\.?\s*ст\.?|mmHg|hPa|гПа|ppm|лк|lx|Вт|W|°)""",
    RegexOption.IGNORE_CASE
)

/** Some dashboards put adjacent numeric spans in a single DOM field without whitespace. */
internal data class SensorReadings(val text: String, val columns: Map<String, String> = emptyMap())

internal fun sensorReadings(raw: String): SensorReadings {
    val text = raw.replace('\u00a0', ' ').replace('\u202f', ' ').trim()
    val parts = measurement.findAll(text).toList()
    val remainder = measurement.replace(text, "")
    if (parts.isEmpty() || remainder.any { !it.isWhitespace() && it !in ",;/·|" }) {
        return SensorReadings(text)
    }
    val readings = parts.map { match ->
        val number = match.groupValues[1].replace('-', '−')
        val source = match.groupValues[2]
        val celsius = source.startsWith('°') && source.last().uppercaseChar() in "CС"
        val unit = when {
            source == "℃" || celsius -> "°C"
            source == "℉" -> "°F"
            source.startsWith("мм", ignoreCase = true) -> "мм\u00a0рт.\u00a0ст."
            else -> source
        }
        unit to number
    }
    val columns = readings.toMap()
    val formatted = readings.joinToString("  ·  ") { (unit, number) -> "$number\u00a0$unit" }
    return SensorReadings(formatted, if (columns.size == readings.size) columns else emptyMap())
}
