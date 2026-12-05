package ru.fhnb.iotkiosk.features

import android.content.Context
import java.time.LocalTime
import org.json.JSONObject

/** Transferable settings. Provider credentials and SAF grants are device-local. */
object DisplayProfile {
    private val flags =
        setOf(
            "night", "idleBlack", "lightWake", "proximityWake", "shift", "hour24",
            "pill", "drop", "edges", "dropRight", "shiftContent", "brightnessPlan", "assistLock"
        ) +
            SaverBlock.values().map { it.field("visible") }
    private val ranges =
        mapOf(
            "idle" to 0..240,
            "wakeSeconds" to 5..600,
            "days" to 0..127,
            "lightLux" to 2..10000,
            "slideSec" to 10..3600,
            "saverSensorSec" to 10..300,
            "gestureSideDp" to 16..24,
            "gestureBottomDp" to 24..32,
            GestureZones.DISTANCE to GestureZones.distanceRange,
            GestureZones.SLOW to GestureZones.slowRange,
            "assistTimeout" to 5..600,
            "assistHeight" to 30..90,
            "dropSize" to 24..56
        ) +
            BrightnessPlan.defaults.associate { it.first + "Pct" to 1..100 } +
            SaverBlock.values().flatMap {
                listOf(
                    it.field("size") to 12..96,
                    it.field("opacity") to 25..100,
                    it.field("layer") to 0..4
                )
            }.toMap()
    private val fractions =
        setOf("saverX", "saverY", "dropY") +
            SaverBlock.values().flatMap { listOf(it.field("x"), it.field("y")) }
    private val strings = mapOf(
        AppGestures.KEY to 40000,
        "caption" to 100,
        "assistUrl" to 2048,
        "assistApp" to 400,
        "assistMode" to 8,
        "start" to 5,
        "end" to 5,
        "source" to 32,
        "city" to 160
    ) +
        BrightnessPlan.defaults.associate { it.first + "At" to 5 } +
        SaverBlock.values().associate { it.field("color") to 7 }

    fun export(context: Context): JSONObject {
        val fields = context.panelPrefs.all
        val safe = flags + ranges.keys + fractions + strings.keys
        return JSONObject().apply {
            for ((key, value) in fields) if (key in safe) put(key, value)
            Weather.place(context)?.let {
                put("latitude", it.lat)
                put("longitude", it.lon)
            }
        }
    }

    /** Validate before the caller commits all sections. */
    fun validate(data: JSONObject): Map<String, Any> {
        val config = mutableMapOf<String, Any>()
        for (key in data.keys()) {
            val value = data.get(key)
            when {
                key in flags -> config[key] = value as? Boolean ?: error(key)

                key in ranges -> {
                    val number = (value as? Number)?.toDouble() ?: error(key)
                    val integer = number.toInt()
                    require(integer.toDouble() == number && integer in ranges.getValue(key)) { key }
                    config[key] = integer
                }

                key in fractions -> {
                    val number = (value as? Number)?.toDouble() ?: error(key)
                    require(number in 0.0..1.0) { key }
                    config[key] = number.toFloat()
                }

                key in strings -> {
                    val text = value as? String ?: error(key)
                    require(text.length <= strings.getValue(key)) { key }
                    if (key.endsWith("_color")) require(Regex("#[0-9a-fA-F]{6}").matches(text))
                    when (key) {
                        AppGestures.KEY -> AppGestures.read(text)

                        "assistUrl" -> require(httpsAddress(text))

                        "assistMode" -> require(text in setOf("full", "app", "modal"))

                        "source" -> WeatherSource.valueOf(text)

                        "start", "end", "dayAt", "eveningAt", "nightLightAt" -> LocalTime.parse(
                            text
                        )
                    }
                    config[key] = text
                }

                key == "latitude" || key == "longitude" -> {
                    val coordinate = (value as? Number)?.toDouble() ?: error(key)
                    val bound = if (key == "latitude") 90.0 else 180.0
                    require(coordinate in -bound..bound)
                    config[if (key == "latitude") "lat" else "lon"] = coordinate.toBits()
                }
            }
        }
        require(
            config.keys.containsAll(listOf("lat", "lon", "city")) ||
                listOf("lat", "lon", "city").none { it in config }
        )
        return config
    }

    fun apply(context: Context, data: JSONObject) {
        val prefs = context.panelPrefs
        val values = validate(data)
        val edit = prefs.edit()
        for ((key, value) in values) {
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is String -> edit.putString(key, value)
            }
        }
        edit.apply()
    }
}
