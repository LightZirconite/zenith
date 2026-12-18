package zenith.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/**
 * How the driver's position is drawn on the map, as the big map apps do: on the move, an arrow
 * pointing the way; still, or before the way is known, a dot with a soft beam towards where the
 * phone looks ([Compass]). Between [DOT_UNDER_KMH] and [ARROW_FROM_KMH] it keeps what it was: no
 * flicker at a red light.
 */
object Puck {
    enum class Look { ARROW, DOT }

    const val ARROW_FROM_KMH = 8
    const val DOT_UNDER_KMH = 4

    /** Older than this, the phone's last known position is not shown while the GPS searches. */
    const val LAST_KNOWN_MAX_AGE_MS = 24 * 3_600_000L

    fun look(speedKmh: Int?, headingKnown: Boolean, was: Look): Look = when {
        !headingKnown -> Look.DOT
        speedKmh == null -> was
        speedKmh >= ARROW_FROM_KMH -> Look.ARROW
        speedKmh < DOT_UNDER_KMH -> Look.DOT
        else -> was
    }

    /** The last position the phone knew ([ageMs] old) can stand in until the first fix. */
    fun lastKnownUsable(ageMs: Long): Boolean = ageMs in 0..LAST_KNOWN_MAX_AGE_MS
}

/**
 * Which way the phone looks, for the beam around the dot. Flat in the hand: where its top points;
 * upright in a mount: where its back points, the way a camera looks. The axis lying closer to the
 * ground wins; at the change both point the same way, so the beam never jumps.
 */
object Compass {
    /**
     * [r]: the device-to-world rotation, 3×3 row-major (Android's rotation matrix: world X east,
     * Y north, Z up; column j is device axis j). Degrees from north, or null if unreadable.
     */
    fun facing(r: DoubleArray): Double? {
        if (r.size < 9) return null
        val topEast = r[1]
        val topNorth = r[4]
        val backEast = -r[2]
        val backNorth = -r[5]
        val top = hypot(topEast, topNorth)
        val back = hypot(backEast, backNorth)
        val east = if (top >= back) topEast else backEast
        val north = if (top >= back) topNorth else backNorth
        if (hypot(east, north) < 0.1) return null
        return Geo.normalizeDeg(atan2(east, north) * 180 / PI)
    }

    /** A magnetic heading turned to true north ([declinationDeg] east positive). */
    fun trueNorth(magneticDeg: Double, declinationDeg: Double): Double = Geo.normalizeDeg(magneticDeg + declinationDeg)

    /** Eased from [from] toward [target] the short way round, [tauMs] the time constant. */
    fun ease(from: Double?, target: Double, dtMs: Long, tauMs: Double = 150.0): Double {
        if (from == null) return Geo.normalizeDeg(target)
        var d = Geo.normalizeDeg(target) - from
        if (d > 180) d -= 360
        if (d < -180) d += 360
        return Geo.normalizeDeg(from + d * (1 - exp(-dtMs.coerceAtLeast(0) / tauMs)))
    }
}
