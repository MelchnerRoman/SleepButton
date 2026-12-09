package com.sleepbutton.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class SeasonalScheduleTest {

    private val zone = ZoneId.of("Europe/Berlin")

    @Test
    fun testWinterSolsticeSunsetIsLateAfternoon() {
        // Dec 21 - Winter solstice
        val winterDate = LocalDate.of(2026, 12, 21)
        val sunTimes = SeasonalSchedule.getSunTimes(winterDate, zone)

        // Sunset should be around 16:24 (4:24 PM late afternoon)
        assertTrue("Sunset hour should be 16 in winter", sunTimes.sunset.hour == 16)
        assertTrue("Should be classified as winter season", sunTimes.isWinterSeason)

        // 17:00 (5:00 PM) in winter is late afternoon/dark -> should be night time
        val lateAfternoon = ZonedDateTime.of(winterDate, LocalTime.of(17, 0), zone)
        assertTrue("5:00 PM in winter should be night time", SeasonalSchedule.isNightTime(lateAfternoon))

        // 12:00 (Noon) -> should not be night time
        val noon = ZonedDateTime.of(winterDate, LocalTime.of(12, 0), zone)
        assertFalse("12:00 PM should be day time", SeasonalSchedule.isNightTime(noon))

        // 08:30 AM -> after winter sunrise (~07:45 AM) -> day time
        val morning = ZonedDateTime.of(winterDate, LocalTime.of(8, 30), zone)
        assertFalse("8:30 AM should be day time", SeasonalSchedule.isNightTime(morning))

        // 06:00 AM -> before winter sunrise -> night time
        val earlyMorning = ZonedDateTime.of(winterDate, LocalTime.of(6, 0), zone)
        assertTrue("6:00 AM should be night time", SeasonalSchedule.isNightTime(earlyMorning))
    }

    @Test
    fun testSummerSolsticeSunsetIsLateEvening() {
        // June 21 - Summer solstice
        val summerDate = LocalDate.of(2026, 6, 21)
        val sunTimes = SeasonalSchedule.getSunTimes(summerDate, zone)

        // Sunset should be around 21:12 (9:12 PM)
        assertTrue("Sunset hour should be 21 in summer", sunTimes.sunset.hour == 21)
        assertFalse("Should not be classified as winter season", sunTimes.isWinterSeason)

        // 17:00 (5:00 PM) in summer is broad daylight -> not night time
        val lateAfternoon = ZonedDateTime.of(summerDate, LocalTime.of(17, 0), zone)
        assertFalse("5:00 PM in summer should be daylight", SeasonalSchedule.isNightTime(lateAfternoon))

        // 22:00 (10:00 PM) in summer -> night time
        val lateNight = ZonedDateTime.of(summerDate, LocalTime.of(22, 0), zone)
        assertTrue("10:00 PM in summer should be night time", SeasonalSchedule.isNightTime(lateNight))
    }
}
