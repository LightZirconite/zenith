package zenith.core

import kotlin.math.roundToInt

/**
 * Speed shown to the driver. Prefers the receiver's Doppler speed (far more precise than position
 * differences) and shows it unsmoothed when the fix is accurate, so it follows the car without lag;
 * a poor fix's Doppler is smoothed lightly. Shows nothing until the GPS is accurate enough, and pins 0 at
 * standstill with hysteresis so a parked car never reads 1–6 km/h.
 *
 * The first seconds of a GPS are unsettled: a phone on the table can read 5 to 20 km/h while the
 * satellites come in. So the speed reads 0 for the first [warmupMs] of usable fixes, unless the
 * car is shown to really move: the speed agrees with how far the position went, twice in a row
 * (a car already rolling at the start is shown within about two seconds).
 */
class SpeedStabilizer(
    private val startKmh: Double = 5.0,
    private val stopKmh: Double = 2.5,
    private val maxAccuracyM: Double = 30.0,
    private val alpha: Double = 0.6,
    private val warmupMs: Long = 4_000,
) {
    private var ready = false
    private var moving = false
    private var smoothedKmh: Double? = null
    private var firstMs = 0L
    private var settled = false
    private var previous: GpsFix? = null
    private var agreed = 0

    companion object {
        /** The dial takes every fix, while the road, parking and GPX expect about one per second. */
        fun pipelineDue(timeMs: Long, lastMs: Long): Boolean = timeMs - lastMs !in 0L until 900L
    }

    /** Displayed km/h, or null while waiting for a usable GPS fix. */
    fun update(fix: GpsFix, filteredMps: Double): Int? {
        if (!fix.usable || (fix.speedMps == null && !filteredMps.isFinite())) return null
        val accurate = (fix.accuracyM ?: 0.0) <= maxAccuracyM
        if (!ready && !accurate) return null
        if (!ready) firstMs = fix.timeMs
        ready = true
        val raw = (fix.speedMps ?: filteredMps).coerceAtLeast(0.0) * 3.6
        val prev = smoothedKmh
        // Accurate Doppler is already clean and the filtered speed already smooth: shown as is, any
        // more smoothing only makes the number lag behind the car. Only a poor Doppler is smoothed.
        val smoothed = if (prev == null || accurate || fix.speedMps == null) raw else prev + alpha * (raw - prev)
        smoothedKmh = smoothed
        if (!settled) {
            agreed = if (travelled(previous, fix, raw)) agreed + 1 else 0
            previous = fix
            settled = agreed >= 2 || fix.timeMs - firstMs >= warmupMs
            if (!settled) return 0
        }
        moving = if (moving) smoothed >= stopKmh else smoothed > startKmh
        return if (moving) smoothed.roundToInt() else 0
    }

    /**
     * The speed [kmh] at [fix] agrees with the way from [before]: the position moved more than its
     * own blur, at between half and twice that speed.
     */
    private fun travelled(before: GpsFix?, fix: GpsFix, kmh: Double): Boolean {
        if (before == null || kmh <= startKmh) return false
        val dt = (fix.timeMs - before.timeMs) / 1000.0
        if (dt < 0.3 || dt > 5.0) return false
        val d = Geo.distanceM(before.position, fix.position)
        val blur = ((before.accuracyM ?: 10.0) + (fix.accuracyM ?: 10.0)) / 2
        if (d < blur) return false
        val wayKmh = d / dt * 3.6
        return wayKmh >= kmh * 0.5 && wayKmh <= kmh * 2.0
    }
}
