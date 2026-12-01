package ru.fhnb.iotkiosk.features

import android.content.SharedPreferences
import java.time.LocalTime
import java.time.ZonedDateTime

internal data class BrightnessPoint(val time: LocalTime, val percent: Int)
internal class BrightnessPlan(points: List<BrightnessPoint>) {
    private val points = points.sortedBy { it.time }
    init {
        require(points.isNotEmpty() && points.map { it.time }.distinct().size == points.size)
        require(points.all { it.percent in 1..100 })
    }

    /** Active point and next change on the device's civil clock, including DST. */
    fun state(now: ZonedDateTime): Pair<Int, ZonedDateTime> {
        val today = now.toLocalDate()
        val transitions = (-1L..1L).flatMap { offset ->
            points.map { today.plusDays(offset).atTime(it.time).atZone(now.zone) to it.percent }
        }.sortedBy { it.first }
        return transitions.last { !it.first.isAfter(now) }.second to
            transitions.first { it.first.isAfter(now) }.first
    }

    companion object {
        val defaults = listOf(
            "day" to BrightnessPoint(LocalTime.of(7, 0), 75),
            "evening" to BrightnessPoint(LocalTime.of(18, 0), 45),
            "nightLight" to BrightnessPoint(LocalTime.of(22, 0), 15)
        )
        fun read(p: SharedPreferences): BrightnessPlan? {
            if (!p.getBoolean("brightnessPlan", false)) return null
            return runCatching {
                BrightnessPlan(
                    defaults.map { (id, point) ->
                        BrightnessPoint(
                            LocalTime.parse(p.getString(id + "At", point.time.toString())),
                            p.getInt(id + "Pct", point.percent)
                        )
                    }
                )
            }.getOrNull()
        }
    }
}
