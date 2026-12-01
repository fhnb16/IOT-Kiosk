package ru.fhnb.iotkiosk.features

import android.content.SharedPreferences

internal enum class SaverBlock(
    val key: String,
    val labelRu: String,
    val labelEn: String,
    val size: Int
) {
    CLOCK("clock", "Время", "Clock", 56),
    DATE("date", "Дата", "Date", 16),
    CAPTION("caption", "Подпись", "Caption", 16),
    WEATHER("weather", "Погода", "Weather", 16),
    ROOMS("rooms", "Комнаты", "Room readings", 16);

    fun field(property: String) = "block_" + key + "_" + property

    fun style(p: SharedPreferences) = BlockStyle(
        visible = p.getBoolean(field("visible"), true),
        size = p.getInt(field("size"), size),
        color =
            p.getString(field("color"), if (this == CLOCK) "#F3F5F4" else "#C7CDCA") ?: "#F3F5F4",
        opacity = p.getInt(field("opacity"), 100),
        layer = p.getInt(field("layer"), ordinal)
    )

    companion object {
        fun preset(p: SharedPreferences, kind: String) {
            val edit = p.edit()
            for (block in values()) {
                val visible = when (kind) {
                    "clock" -> block == CLOCK || block == DATE
                    "weather" -> block != ROOMS
                    else -> true
                }
                edit.putBoolean(block.field("visible"), visible)
                edit.remove(block.field("x")).remove(block.field("y"))
            }
            edit.apply()
        }
    }
}

internal data class BlockStyle(
    val visible: Boolean,
    val size: Int,
    val color: String,
    val opacity: Int,
    val layer: Int
)
