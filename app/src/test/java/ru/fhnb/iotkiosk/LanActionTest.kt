package ru.fhnb.iotkiosk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LanActionTest {
    @Test
    fun volumeAcceptsIntegerDeviceStepsIncludingMute() {
        for (level in listOf(0, 7, 15)) {
            val body = JSONObject("""{"action":"volume","level":$level}""")
            assertEquals(LanAction.Volume(level), LanAction.parse(body))
        }
    }

    @Test
    fun invalidVolumeCannotFallBackToMute() {
        for (input in listOf("-1", "3.5", "\"7\"", "null", "true", "2147483648")) {
            val body = JSONObject("""{"action":"volume","level":$input}""")
            assertEquals(
                "invalid_level",
                assertThrows(LanError::class.java) {
                    LanAction.parse(body)
                }.code
            )
        }
        val missing = JSONObject("""{"action":"volume"}""")
        assertThrows(LanError::class.java) { LanAction.parse(missing) }
    }
}
