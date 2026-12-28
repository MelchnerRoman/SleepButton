package com.sleepbutton.app

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * Calculates real sunrise and sunset times for a position on Earth.
 *
 * The position is either supplied by the caller (the device's saved location) or derived from
 * the timezone: its principal city from the tz database, or failing that a mid-latitude guess
 * on the timezone's central meridian.
 */
object SeasonalSchedule {

    data class Position(val latitude: Double, val longitude: Double)

    /**
     * [dayLengthMin] is 0 during polar night and 1440 during midnight sun; [sunrise] and
     * [sunset] are meaningless in those two cases.
     */
    data class SunTimes(val sunset: LocalTime, val sunrise: LocalTime, val dayLengthMin: Int)

    /** Manual calibration limit, e.g. to dim a little before sunset or allow for hills and buildings. */
    const val MAX_OFFSET_MIN = 120

    private const val MINUTES_PER_DAY = 24 * 60

    /** Known coordinates for the timezone, or null if it is not in the tz database table. */
    fun knownPositionForZone(zoneId: ZoneId): Position? = ZONE_COORDINATES[zoneId.id]

    fun positionForZone(zoneId: ZoneId, date: LocalDate = LocalDate.now()): Position =
        knownPositionForZone(zoneId) ?: run {
            // ponytail: unknown zone (e.g. "GMT+02:00") -> 45°N on the zone's central meridian;
            // hemisphere and latitude are guesses, "Use my location" gives the real answer.
            val standardOffset = zoneId.rules.getStandardOffset(date.atStartOfDay(zoneId).toInstant())
            Position(45.0, standardOffset.totalSeconds / 3600.0 * 15.0)
        }

    /**
     * Sunrise and sunset in local wall-clock time, from the NOAA general solar position
     * equations (accurate to about a minute at car-relevant latitudes).
     */
    fun getSunTimes(
        date: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        position: Position? = null,
        sunsetOffsetMin: Int = 0,
        sunriseOffsetMin: Int = 0
    ): SunTimes {
        val pos = position ?: positionForZone(zoneId, date)
        val lat = Math.toRadians(pos.latitude.coerceIn(-89.0, 89.0))

        // Fractional year in radians, evaluated at local noon
        val g = 2.0 * PI / 365.0 * (date.dayOfYear - 1)
        val equationOfTimeMin = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) -
                0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val declination = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) -
                0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
                0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)

        // Hour angle of the sun at the horizon (90.833° zenith = refraction + solar disc radius).
        // Clamping gives 0° for polar night and 180° for midnight sun.
        val cosHourAngle = cos(Math.toRadians(90.833)) / (cos(lat) * cos(declination)) -
                tan(lat) * tan(declination)
        val hourAngleDeg = Math.toDegrees(acos(cosHourAngle.coerceIn(-1.0, 1.0)))

        val utcOffsetMin = zoneId.rules.getOffset(date.atTime(12, 0).atZone(zoneId).toInstant())
            .totalSeconds / 60.0
        val solarNoonMin = 720.0 - 4.0 * pos.longitude - equationOfTimeMin + utcOffsetMin

        fun toLocalTime(minutes: Double, offsetMin: Int): LocalTime {
            val shifted = minutes.roundToInt() + offsetMin.coerceIn(-MAX_OFFSET_MIN, MAX_OFFSET_MIN)
            return LocalTime.ofSecondOfDay(Math.floorMod(shifted, MINUTES_PER_DAY) * 60L)
        }

        return SunTimes(
            sunset = toLocalTime(solarNoonMin + 4.0 * hourAngleDeg, sunsetOffsetMin),
            sunrise = toLocalTime(solarNoonMin - 4.0 * hourAngleDeg, sunriseOffsetMin),
            dayLengthMin = (8.0 * hourAngleDeg).roundToInt()
        )
    }

    /**
     * Returns true if the given instant falls into the night/darkness window (from sunset until sunrise).
     */
    fun isNightTime(
        now: ZonedDateTime = ZonedDateTime.now(),
        position: Position? = null,
        sunsetOffsetMin: Int = 0,
        sunriseOffsetMin: Int = 0
    ): Boolean {
        val sunTimes = getSunTimes(now.toLocalDate(), now.zone, position, sunsetOffsetMin, sunriseOffsetMin)
        if (sunTimes.dayLengthMin <= 0) return true
        if (sunTimes.dayLengthMin >= MINUTES_PER_DAY) return false

        // Measured from sunrise so it also works when sunset falls after midnight on the clock
        val sunrise = sunTimes.sunrise.toSecondOfDay()
        val daylight = Math.floorMod(sunTimes.sunset.toSecondOfDay() - sunrise, 86_400)
        val sinceSunrise = Math.floorMod(now.toLocalTime().toSecondOfDay() - sunrise, 86_400)
        return sinceSunrise >= daylight
    }

    /**
     * Returns a human-friendly description of today's schedule for display in the settings UI.
     */
    fun getScheduleDescription(
        now: ZonedDateTime = ZonedDateTime.now(),
        position: Position? = null,
        sunsetOffsetMin: Int = 0,
        sunriseOffsetMin: Int = 0
    ): String {
        val sunTimes = getSunTimes(now.toLocalDate(), now.zone, position, sunsetOffsetMin, sunriseOffsetMin)
        val isNight = isNightTime(now, position, sunsetOffsetMin, sunriseOffsetMin)

        val times = when {
            sunTimes.dayLengthMin <= 0 -> "Polar night"
            sunTimes.dayLengthMin >= MINUTES_PER_DAY -> "Midnight sun"
            else -> "${sunTimes.sunset} – ${sunTimes.sunrise}"
        }
        val statusLabel = if (isNight) "Night mode active" else "Daytime"

        val pos = position ?: positionForZone(now.zone, now.toLocalDate())
        val source = when {
            position != null -> "your location"
            knownPositionForZone(now.zone) != null -> "from timezone ${now.zone.id}"
            else -> "rough timezone estimate"
        }

        return "🌅 $times • $statusLabel\n📍 %.1f°, %.1f° ($source)".format(pos.latitude, pos.longitude)
    }
}
