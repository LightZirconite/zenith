package zenith.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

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
 * The car's mark on a map from one frame to the next: the arrow and the dot melt into each other in a
 * quarter of a second, the beam turns with the phone and goes once its compass has been silent for
 * [BEAM_STALE_MS]. Times on one clock that only goes forward.
 */
class CarMark {
    var look = Puck.Look.DOT
        private set

    /** Only the phone's last known position so far: the dot is pale. */
    private var provisional = true
    private var dotness = 1.0
    private var beamTarget: Double? = null
    private var beamAtMs = 0L
    private var beamNow: Double? = null
    private var beamShown = 0.0
    private var lastMs = 0L

    /** A new fix; true when the look has just changed. */
    fun follow(speedKmh: Int?, headingKnown: Boolean): Boolean {
        provisional = false
        val was = look
        look = Puck.look(speedKmh, headingKnown, was)
        return look != was
    }

    /** Which way the phone looks, true north. */
    fun compass(deg: Double, nowMs: Long) {
        beamTarget = deg
        beamAtMs = nowMs
    }

    fun step(nowMs: Long) {
        val dtMs = if (lastMs == 0L) 16L else (nowMs - lastMs).coerceIn(1L, 200L)
        lastMs = nowMs
        val melt = 1 - exp(-dtMs / 250.0)
        dotness = ease(dotness, if (look == Puck.Look.DOT) 1.0 else 0.0, melt)
        val target = beamTarget
        if (target != null) beamNow = Compass.ease(beamNow, target, dtMs)
        beamShown = ease(beamShown, if (target != null && nowMs - beamAtMs < BEAM_STALE_MS) dotness else 0.0, melt)
    }

    /** Opacities, 0 to 1. */
    val arrowAlpha: Double get() = 1 - dotness
    val dotAlpha: Double get() = dotness * (if (provisional) 0.55 else 1.0)
    val beamAlpha: Double get() = beamShown * (if (provisional) 0.6 else 1.0)

    /** Where the beam points, true north, to half a degree: less is not seen, and would have the map drawn again. */
    val beamDeg: Double get() = ((beamNow ?: 0.0) * 2).roundToInt() / 2.0

    companion object {
        const val BEAM_STALE_MS = 2_000L

        /** There once near: what is still stops being drawn again. */
        private fun ease(from: Double, to: Double, k: Double): Double = if (abs(to - from) < 0.01) to else from + (to - from) * k
    }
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
