package zenith.core

import kotlin.math.floor

/** French speed enforcement rules (Code de la route). Speeds in km/h. */
object SpeedRules {

    /**
     * Speed retained after the technical margin: 5 km/h below 100, 5 % from 100 up
     * for fixed radars; 10 km/h / 10 % for radars operating from a moving vehicle.
     */
    fun retainedSpeed(measuredKmh: Double, movingRadar: Boolean = false): Double {
        val (absolute, ratio) = if (movingRadar) 10.0 to 0.10 else 5.0 to 0.05
        val retained = if (measuredKmh < 100) measuredKmh - absolute else measuredKmh * (1 - ratio)
        return floor(retained.coerceAtLeast(0.0))
    }

    /**
     * Lowest whole measured speed a fixed radar flashes at for [limitKmh], once its margin is taken
     * off: 56 for 50, 96 for 90, 138 for 130. Under it, a radar retains the limit or less.
     */
    fun flashThresholdKmh(limitKmh: Int): Int {
        var v = limitKmh
        while (retainedSpeed(v.toDouble()) <= limitKmh) v++
        return v
    }

    /**
     * Points lost for an excess of [excessKmh] over the limit (retained speed). None under 5 km/h
     * over since 1 January 2024 (Code de la route, R413-14): only the fine is left.
     */
    fun pointsLost(excessKmh: Double): Int = when {
        excessKmh < 5 -> 0
        excessKmh < 20 -> 1
        excessKmh < 30 -> 2
        excessKmh < 40 -> 3
        excessKmh < 50 -> 4
        else -> 6
    }

    /** Limit lowered by rain: 130 → 110, 110 → 100, 90 and 80 → 80. */
    fun rainLimit(limitKmh: Int): Int = when {
        limitKmh >= 130 -> 110
        limitKmh >= 110 -> 100
        limitKmh >= 80 -> 80
        else -> limitKmh
    }

    /** Limit for a probationary licence: 130 → 110, 110 → 100, 90 → 80. */
    fun probationaryLimit(limitKmh: Int): Int = when {
        limitKmh >= 130 -> 110
        limitKmh >= 110 -> 100
        limitKmh >= 90 -> 80
        else -> limitKmh
    }

    /** Limit shown on a radar's sign for this driver: its own limit after rain and licence rules; null without one. */
    fun radarLimit(radar: Radar, raining: Boolean, probationary: Boolean): Int? =
        radar.limitKmh?.takeIf { radar.type.measuresSpeed }?.let { effectiveLimit(it, raining, probationary) }

    /** Effective limit for a driver, applying the strictest of rain and probationary rules. */
    fun effectiveLimit(limitKmh: Int, raining: Boolean, probationary: Boolean): Int {
        var limit = limitKmh
        if (raining) limit = minOf(limit, rainLimit(limitKmh))
        if (probationary) limit = minOf(limit, probationaryLimit(limitKmh))
        return limit
    }
}
