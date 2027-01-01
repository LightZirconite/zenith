package zenith.core

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

/**
 * Night or day at a place and time, from the sun's height (simple solar position, about 0.1° off,
 * plenty for this). At night the drive screen dims a little more: darker map, quieter Canvas.
 */
object Daylight {
    /** Below this sun height the sky is dark enough (end of civil twilight). */
    const val NIGHT_SUN_DEG = -6.0

    /** How much the map and the Canvas are dimmed at night (multiplied into their opacity). */
    const val NIGHT_DIM = 0.78f

    /** Sun height above the horizon in degrees at [pos], [timeMs] (Unix epoch, UTC). */
    fun sunHeightDeg(pos: LatLon, timeMs: Long): Double {
        val d = timeMs / 86_400_000.0 + 2_440_587.5 - 2_451_545.0
        val g = rad(Geo.normalizeDeg(357.529 + 0.98560028 * d))
        val q = Geo.normalizeDeg(280.459 + 0.98564736 * d)
        val l = rad(Geo.normalizeDeg(q + 1.915 * sin(g) + 0.020 * sin(2 * g)))
        val e = rad(23.439 - 0.00000036 * d)
        val ra = deg(atan2(cos(e) * sin(l), cos(l)))
        val dec = asin(sin(e) * sin(l))
        val gmst = Geo.normalizeDeg((18.697374558 + 24.06570982441908 * d) * 15)
        val ha = rad(Geo.normalizeDeg(gmst + pos.lon - ra))
        val lat = rad(pos.lat)
        return deg(asin(sin(lat) * sin(dec) + cos(lat) * cos(dec) * cos(ha)))
    }

    fun isNight(pos: LatLon, timeMs: Long): Boolean = sunHeightDeg(pos, timeMs) < NIGHT_SUN_DEG
}

/** Automatic appearance. No location request: reuse only a recent, coarse place in memory.
 * The sun is evaluated in UTC, so a change of time zone or summer time is never applied twice.
 * With no fix, the device provides the local hour and its own daylight-saving calendar. */
class ThemeClock {
    private var place: LatLon? = null
    private var locatedMs = 0L

    fun locate(atMs: Long, lat: Double, lon: Double) {
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        place = LatLon(round(lat * 10) / 10, round(lon * 10) / 10)
        locatedMs = atMs
    }

    fun dark(nowMs: Long, localHour: Int, summer: Boolean): Boolean {
        val p = place
        // A GPS receiver can run a few seconds ahead of the phone's clock.
        if (p != null && nowMs - locatedMs in -10_000L..3_600_000L) return Daylight.isNight(p, nowMs)
        place = null
        return localHour !in (if (summer) 7 until 21 else 8 until 18)
    }
}
