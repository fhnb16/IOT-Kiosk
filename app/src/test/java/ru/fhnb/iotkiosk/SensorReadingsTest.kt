package ru.fhnb.iotkiosk

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorReadingsTest {
    @Test
    fun splitsAdjacentReadingsIncludingCachedRows() {
        assertEquals(
            "−12,3 °C  ·  61 %  ·  750 мм рт. ст.",
            sensorReadings("−12,3°С61%750мм рт. ст.").text
        )
        assertEquals("19 °C", sensorReadings("19 ℃").text)
    }

    @Test
    fun preservesTextAndUnknownUnits() {
        assertEquals("Датчик 2 отключён", sensorReadings("Датчик 2 отключён").text)
        assertEquals("19 °C / 2 имп.", sensorReadings("19 °C / 2 имп.").text)
    }
}
