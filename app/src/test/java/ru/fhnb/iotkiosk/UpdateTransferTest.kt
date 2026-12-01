package ru.fhnb.iotkiosk

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UpdateTransferTest {
    @Test
    fun backgroundErrorCooldownDoublesUpToOneDay() {
        val expected = listOf(1L, 2L, 4L, 8L, 16L, 24L, 24L)
        assertEquals(expected, (1..7).map { UpdateSchedule.failureDelayMillis(it) / 3_600_000L })
    }

    @Test
    fun serverIgnoringRangeReplacesPartialFile() {
        assertEquals(0L, transferOffset(200, 595L, 800L, null, 800L))
    }

    @Test
    fun exactPartialResponseCanBeAppended() {
        assertEquals(595L, transferOffset(206, 595L, 800L, "bytes 595-799/800", -1L))
    }

    @Test
    fun mismatchedRangeOrTotalCannotBeAppended() {
        for (invalid in listOf(
            null,
            "bytes 100-799/800",
            "bytes 595-799/900",
            "bytes 595-700/800"
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                transferOffset(206, 595L, 800L, invalid, -1L)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            transferOffset(206, 595L, 800L, "bytes 595-799/800", 900L)
        }
        assertThrows(IOException::class.java) { transferOffset(429, 0, 800, null, -1) }
    }
}
