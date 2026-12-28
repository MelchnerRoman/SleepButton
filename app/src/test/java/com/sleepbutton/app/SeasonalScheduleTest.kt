package com.sleepbutton.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

class SeasonalScheduleTest {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val winter = LocalDate.of(2026, 12, 21)
    private val summer = LocalDate.of(2026, 6, 21)

    /** Asserts [actual] is within [toleranceMin] minutes of the almanac value "HH:mm". */
    private fun assertNear(expected: String, actual: LocalTime, toleranceMin: Int = 6) {
        val diff = abs(actual.toSecondOfDay() - LocalTime.parse(expected).toSecondOfDay()) / 60
        assertTrue("expected ~$expected but was $actual", diff <= toleranceMin)
    }

    private fun at(date: LocalDate, hour: Int, minute: Int, zone: ZoneId = berlin) =
        ZonedDateTime.of(date, LocalTime.of(hour, minute), zone)

    @Test
    fun berlinFromTimezoneMatchesAlmanac() {
        // Published values for Berlin: 21 Dec 08:15 / 15:54, 21 Jun 04:43 / 21:33 (CEST)
        val w = SeasonalSchedule.getSunTimes(winter, berlin)
        assertNear("08:15", w.sunrise)
        assertNear("15:54", w.sunset)

        val s = SeasonalSchedule.getSunTimes(summer, berlin)
        assertNear("04:43", s.sunrise)
        assertNear("21:33", s.sunset)
    }

    @Test
    fun southernHemisphereSeasonsAreReversed() {
        // Published values for Sydney: 21 Dec 05:41 / 20:05 (AEDT), 21 Jun 07:00 / 16:54 (AEST)
        val sydney = ZoneId.of("Australia/Sydney")
        val dec = SeasonalSchedule.getSunTimes(winter, sydney)
        assertNear("05:41", dec.sunrise)
        assertNear("20:05", dec.sunset)

        val jun = SeasonalSchedule.getSunTimes(summer, sydney)
        assertNear("07:00", jun.sunrise)
        assertNear("16:54", jun.sunset)
    }

    @Test
    fun nightWindowFollowsSunTimes() {
        assertTrue("17:00 in winter is dark", SeasonalSchedule.isNightTime(at(winter, 17, 0)))
        assertFalse("noon is daytime", SeasonalSchedule.isNightTime(at(winter, 12, 0)))
        assertFalse("08:30 is after winter sunrise", SeasonalSchedule.isNightTime(at(winter, 8, 30)))
        assertTrue("06:00 is before winter sunrise", SeasonalSchedule.isNightTime(at(winter, 6, 0)))

        assertFalse("17:00 in summer is daylight", SeasonalSchedule.isNightTime(at(summer, 17, 0)))
        assertTrue("22:00 in summer is dark", SeasonalSchedule.isNightTime(at(summer, 22, 0)))
    }

    @Test
    fun explicitPositionOverridesTimezone() {
        // Vigo, Spain shares Berlin's timezone but sits far south-west: 21 Dec 09:01 / 18:02
        val vigo = SeasonalSchedule.Position(42.2, -8.7)
        val times = SeasonalSchedule.getSunTimes(winter, berlin, vigo)
        assertNear("09:01", times.sunrise)
        assertNear("18:02", times.sunset)

        // 17:00 is already dark in Berlin but still daylight in Vigo
        assertTrue(SeasonalSchedule.isNightTime(at(winter, 17, 0)))
        assertFalse(SeasonalSchedule.isNightTime(at(winter, 17, 0), vigo))
    }

    @Test
    fun polarDayAndNight() {
        val tromso = SeasonalSchedule.Position(69.7, 19.0)
        val oslo = ZoneId.of("Europe/Oslo")
        for (hour in listOf(0, 6, 12, 18)) {
            assertTrue("polar night at $hour:00", SeasonalSchedule.isNightTime(at(winter, hour, 0, oslo), tromso))
            assertFalse("midnight sun at $hour:00", SeasonalSchedule.isNightTime(at(summer, hour, 0, oslo), tromso))
        }
    }

    @Test
    fun sunsetAfterMidnightOnTheClock() {
        // Far west of its timezone just below the polar circle: the sun sets after 00:00
        val position = SeasonalSchedule.Position(65.0, -8.0)
        val times = SeasonalSchedule.getSunTimes(summer, berlin, position)
        assertTrue("sunset ${times.sunset} should be after midnight", times.sunset < times.sunrise)

        assertFalse("23:30 is still daylight", SeasonalSchedule.isNightTime(at(summer, 23, 30), position))
        assertTrue("just after sunset is night",
            SeasonalSchedule.isNightTime(ZonedDateTime.of(summer, times.sunset.plusMinutes(5), berlin), position))
        assertFalse("midday is daylight", SeasonalSchedule.isNightTime(at(summer, 12, 0), position))
    }

    @Test
    fun unknownZoneFallsBackToCentralMeridian() {
        val position = SeasonalSchedule.positionForZone(ZoneId.of("GMT+02:00"), winter)
        assertEquals(45.0, position.latitude, 0.0)
        assertEquals(30.0, position.longitude, 0.0)
    }

    @Test
    fun manualOffsetsShiftSunsetAndSunrise() {
        val base = SeasonalSchedule.getSunTimes(winter, berlin)
        val shifted = SeasonalSchedule.getSunTimes(winter, berlin, sunsetOffsetMin = -60, sunriseOffsetMin = 45)
        assertEquals(base.sunset.minusMinutes(60), shifted.sunset)
        assertEquals(base.sunrise.plusMinutes(45), shifted.sunrise)

        // 15:30 is still daylight by default, but night once sunset is pulled an hour earlier
        assertFalse(SeasonalSchedule.isNightTime(at(winter, 15, 30)))
        assertTrue(SeasonalSchedule.isNightTime(at(winter, 15, 30), sunsetOffsetMin = -60))

        // 08:30 is daytime by default, but still night once sunrise is pushed 45 min later
        assertFalse(SeasonalSchedule.isNightTime(at(winter, 8, 30)))
        assertTrue(SeasonalSchedule.isNightTime(at(winter, 8, 30), sunriseOffsetMin = 45))

        // Out-of-range offsets are clamped
        val clamped = SeasonalSchedule.getSunTimes(winter, berlin, sunsetOffsetMin = 9999)
        assertEquals(base.sunset.plusMinutes(120), clamped.sunset)
    }
}
