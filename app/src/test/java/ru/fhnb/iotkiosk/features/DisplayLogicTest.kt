package ru.fhnb.iotkiosk.features

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayLogicTest {
    private val fridayNight =
        NightSchedule(LocalTime.of(23, 0), LocalTime.of(7, 0), setOf(DayOfWeek.FRIDAY))

    @Test fun overnightBelongsToStartDayAndWakesAtExclusiveEnd() {
        val friday = ZonedDateTime.parse("2026-12-04T23:00:00+05:00")
        assertFalse(fridayNight.state(friday.minusNanos(1)).first)
        assertEquals(true to friday.plusHours(8), fridayNight.state(friday))
        assertEquals(true to friday.plusHours(8), fridayNight.state(friday.plusHours(5)))
        assertEquals(false to friday.plusDays(7), fridayNight.state(friday.plusHours(8)))
    }

    @Test fun daylightSavingUsesLocalBoundaries() {
        val schedule =
            NightSchedule(LocalTime.of(22, 0), LocalTime.of(7, 0), setOf(DayOfWeek.SATURDAY))
        val beforeClocksChange = ZonedDateTime.parse("2026-10-24T23:30:00+02:00[Europe/Berlin]")
        assertEquals(
            true to ZonedDateTime.parse("2026-10-25T07:00:00+01:00[Europe/Berlin]"),
            schedule.state(beforeClocksChange)
        )
    }

    @Test fun emptySchedulesDoNotScheduleWakeups() {
        val now = ZonedDateTime.parse("2026-12-05T05:30:00+05:00")
        assertEquals(false to null, fridayNight.copy(days = emptySet()).state(now))
        assertEquals(false to null, fridayNight.copy(end = fridayNight.start).state(now))
    }

    @Test fun adjacentEnabledDaysDoNotSwallowDaytimeWindow() {
        val schedule = fridayNight.copy(days = DayOfWeek.values().toSet())
        val sat = ZonedDateTime.parse("2026-12-05T11:00:00+05:00")
        assertEquals(false to sat.withHour(23), schedule.state(sat))
    }

    @Test fun edgeRequiresCorrectDirectionAndRejectsDiagonalMoves() {
        assertTrue(GestureClassifier.edge(-42f, 5f, -1, 30))
        assertFalse(GestureClassifier.edge(-42f, 5f, 1, 30))
        assertFalse(GestureClassifier.edge(40f, 32f, 1, 30))
        assertFalse(GestureClassifier.edge(30f, 0f, 1, 30))
    }

    @Test fun pillClassifiesSlowAndFastUpwardSwipe() {
        assertEquals(PillGesture.HOME, GestureClassifier.pill(3f, 94f, 299, true, 30))
        assertEquals(PillGesture.RECENTS, GestureClassifier.pill(-6f, 88f, 300, true, 30))
        assertEquals(PillGesture.RECENTS, GestureClassifier.pill(65f, 3f, 200, true, 30))
    }

    @Test fun customSwipeThresholdsApplyAtRelease() {
        assertEquals(PillGesture.NONE, GestureClassifier.pill(0f, 35f, 480, true, 44, 500))
        assertEquals(PillGesture.HOME, GestureClassifier.pill(0f, 55f, 499, true, 44, 500))
        assertEquals(PillGesture.RECENTS, GestureClassifier.pill(0f, 55f, 500, true, 44, 500))
    }

    @Test fun gestureProfilesValidatePackageAndModeBeforeImport() {
        val data = org.json.JSONObject().put(
            "com.example.reader",
            "HIDDEN"
        ).put("com.example.notes", "DOUBLE_BACK")
        val parsed = AppGestures.read(data.toString())
        assertEquals(AppGestureMode.HIDDEN, parsed["com.example.reader"])
        assertEquals(AppGestureMode.DOUBLE_BACK, parsed["com.example.notes"])
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            AppGestures.read(data.put("com.example.reader", "UNKNOWN").toString())
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            AppGestures.read(org.json.JSONObject().put("bad/package", "HIDDEN").toString())
        }
    }

    @Test fun diagonalsAndAbortedSwipesAreNotTaps() {
        assertEquals(PillGesture.NONE, GestureClassifier.pill(44f, 50f, 500, true, 30))
        assertEquals(PillGesture.NONE, GestureClassifier.pill(1f, 2f, 500, true, 30))
        assertEquals(PillGesture.TAP, GestureClassifier.pill(1f, 2f, 100, false, 30))
        assertEquals(PillGesture.NONE, GestureClassifier.pill(2f, -90f, 500, false, 30))
    }

    @Test fun brightnessCarriesTheLastPointAcrossMidnight() {
        val plan =
            BrightnessPlan(
                listOf(
                    BrightnessPoint(LocalTime.of(7, 0), 75),
                    BrightnessPoint(LocalTime.of(22, 0), 15)
                )
            )
        val midnight = ZonedDateTime.parse("2026-12-05T00:00:00+05:00")
        assertEquals(15 to midnight.plusHours(7), plan.state(midnight))
        assertEquals(75 to midnight.plusHours(22), plan.state(midnight.plusHours(7)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateBrightnessTransitionsAreRejected() {
        BrightnessPlan(
            listOf(BrightnessPoint(LocalTime.NOON, 40), BrightnessPoint(LocalTime.NOON, 80))
        )
    }
}
