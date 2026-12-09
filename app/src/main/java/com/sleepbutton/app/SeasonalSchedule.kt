package com.sleepbutton.app

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.cos

/**
 * Calculates seasonal sunset and sunrise times based on the current timezone and date.
 *
 * During winter (November to February in the Northern Hemisphere), sunset occurs early
 * in the late afternoon (~16:24 / 4:24 PM), and sunrise is later (~07:45 AM).
 * During summer, sunset is delayed until late evening (~21:12 / 9:12 PM).
 */
object SeasonalSchedule {

    data class SunTimes(
        val sunset: LocalTime,
        val sunrise: LocalTime,
        val isWinterSeason: Boolean
    )

    private val SOUTHERN_TIMEZONE_PREFIXES = listOf(
        "Australia/", "Pacific/Auckland", "Pacific/Chatham", "Pacific/Fiji",
        "America/Argentina", "America/Buenos_Aires", "America/Santiago",
        "America/Sao_Paulo", "America/Montevideo", "America/Asuncion",
        "Africa/Johannesburg", "Africa/Windhoek", "Africa/Maputo"
    )

    fun isSouthernHemisphere(zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
        val id = zoneId.id
        return SOUTHERN_TIMEZONE_PREFIXES.any { id.startsWith(it) }
    }

    /**
     * Calculates seasonal sunset and sunrise based on day of year and current timezone.
     * Uses solar declination approximation for mid-latitudes (typical for car navigation):
     * - Winter: sunset ~16:24 (4:24 PM late afternoon), sunrise ~07:45 AM.
     * - Equinoxes (Spring/Fall): sunset ~18:48 (6:48 PM), sunrise ~06:30 AM.
     * - Summer: sunset ~21:12 (9:12 PM), sunrise ~05:15 AM.
     */
    fun getSunTimes(date: LocalDate = LocalDate.now(), zoneId: ZoneId = ZoneId.systemDefault()): SunTimes {
        val dayOfYear = date.dayOfYear
        val isSouth = isSouthernHemisphere(zoneId)

        // Solstice is ~day 172 (June 21) in the Northern hemisphere
        val theta = 2.0 * PI * (dayOfYear - 172) / 365.25
        val factor = if (isSouth) -cos(theta) else cos(theta)

        // factor = +1.0 at summer peak (longest daylight)
        // factor = -1.0 at winter peak (shortest daylight, early afternoon darkness)
        val isWinter = factor < -0.3

        val sunsetHourFloat = 18.8 + 2.4 * factor
        val sunriseHourFloat = 6.5 - 1.25 * factor

        val sunsetHour = sunsetHourFloat.toInt().coerceIn(0, 23)
        val sunsetMinute = ((sunsetHourFloat - sunsetHour) * 60).toInt().coerceIn(0, 59)

        val sunriseHour = sunriseHourFloat.toInt().coerceIn(0, 23)
        val sunriseMinute = ((sunriseHourFloat - sunriseHour) * 60).toInt().coerceIn(0, 59)

        return SunTimes(
            sunset = LocalTime.of(sunsetHour, sunsetMinute),
            sunrise = LocalTime.of(sunriseHour, sunriseMinute),
            isWinterSeason = isWinter
        )
    }

    /**
     * Returns true if the given instant falls into the night/darkness window (from sunset until sunrise).
     */
    fun isNightTime(now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        val sunTimes = getSunTimes(now.toLocalDate(), now.zone)
        val time = now.toLocalTime()

        return if (sunTimes.sunset > sunTimes.sunrise) {
            // Standard night span: from afternoon/evening sunset past midnight until morning sunrise
            time >= sunTimes.sunset || time < sunTimes.sunrise
        } else {
            time >= sunTimes.sunset && time < sunTimes.sunrise
        }
    }

    /**
     * Returns a human-friendly description of today's schedule for display in the settings UI.
     */
    fun getScheduleDescription(now: ZonedDateTime = ZonedDateTime.now()): String {
        val sunTimes = getSunTimes(now.toLocalDate(), now.zone)
        val sunsetStr = String.format("%02d:%02d", sunTimes.sunset.hour, sunTimes.sunset.minute)
        val sunriseStr = String.format("%02d:%02d", sunTimes.sunrise.hour, sunTimes.sunrise.minute)
        val isNight = isNightTime(now)

        val seasonLabel = if (sunTimes.isWinterSeason) "Winter early dusk" else "Normal dusk"
        val statusLabel = if (isNight) "Night mode active" else "Daytime"

        return "🌅 $sunsetStr – $sunriseStr ($seasonLabel) • $statusLabel"
    }
}
