package ru.fhnb.iotkiosk

import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class NightWindowTest {
    private fun delay(at: String, start: Int, end: Int) =
        nightDelay(ZonedDateTime.parse(at), start, end)

    @Test
    fun midnightWindowIncludesItsStartAndExcludesItsEnd() {
        assertEquals(0L, delay("2026-12-04T22:00Z", 1320, 120))
        assertEquals(0L, delay("2026-12-05T01:59:59Z", 1320, 120))
        assertEquals(20 * 3_600_000L, delay("2026-12-05T02:00Z", 1320, 120))
    }

    @Test
    fun daylightSavingGapCanSkipPartOrAllOfTheWindow() {
        val now = "2026-03-29T01:59+01:00[Europe/Berlin]"
        assertEquals(60_000L, delay(now, 150, 210))
        assertEquals((23 * 60 + 31) * 60_000L, delay(now, 150, 160))
    }

    @Test
    fun repeatedHourProvidesAnotherInstallationWindow() {
        val now = "2026-10-25T02:50+02:00[Europe/Berlin]"
        assertEquals(40 * 60_000L, delay(now, 150, 160))
    }
}
