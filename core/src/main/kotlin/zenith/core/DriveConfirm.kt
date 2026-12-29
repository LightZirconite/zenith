package zenith.core

/**
 * A drive that started by itself on the phone's own word (activity recognition on Android, the
 * motion coprocessor on the iPhone) stays hidden until the GPS proves the car is moving: those
 * sometimes say "in a vehicle" on a sofa, and Zenith then opened, raised the volume and even spoke
 * at home. Hidden, it shows nothing and says nothing; confirmed, it shows as any drive; [timeoutMs]
 * without a sign of travel, it ends without a trace (a false start).
 *
 * Confirmed by [fixes] fixes in a row, each accurate to [maxAccuracyM] at least [kmh] (the Doppler
 * speed, else the distance from the previous fix), the first and the last [netM] apart: indoors the
 * receiver may give one fast fix, never a run of accurate ones that really travel.
 *
 * Crawling in a jam confirms nothing (no radar flashes there) but is a sign of travel: [travelM] in
 * [travelMs], faster than a walk, and the wait starts again, [longestMs] in all. The phone says "in a
 * vehicle" once a trip: giving up in the jam left the whole trip without alerts.
 * Times are milliseconds of one clock, whichever the caller keeps to.
 */
class DriveConfirm(
    private val startMs: Long,
    private val timeoutMs: Long = 5 * 60_000L,
    private val kmh: Double = 20.0,
    private val fixes: Int = 3,
    private val netM: Double = 40.0,
    private val maxAccuracyM: Double = 30.0,
    private val travelM: Double = 250.0,
    private val travelMs: Long = 2 * 60_000L,
    private val longestMs: Long = 30 * 60_000L,
) {
    var confirmed = false
        private set

    private var runFrom: LatLon? = null
    private var run = 0
    private var last: Pair<Long, LatLon>? = null
    /** Where and when the way being measured started, and the last time it proved a travel. */
    private var from: Pair<Long, LatLon>? = null
    private var travelledMs = startMs

    /** One fix; true when this very fix confirms the drive. [speedKmh] / [accuracyM]: null when unknown. */
    fun onFix(timeMs: Long, position: LatLon, speedKmh: Double?, accuracyM: Double?): Boolean {
        if (confirmed) return false
        val before = last
        last = timeMs to position
        val speed = speedKmh ?: before?.let { (t, p) ->
            val dt = timeMs - t
            if (dt in 1..5_000) Geo.distanceM(p, position) / dt * 3_600.0 else null
        }
        val accurate = accuracyM != null && accuracyM <= maxAccuracyM
        if (accurate) travel(timeMs, position)
        val counts = accurate && speed != null && speed >= kmh
        if (!counts) {
            run = 0
            runFrom = null
            return false
        }
        if (run == 0) runFrom = position
        run++
        if (run >= fixes && Geo.distanceM(runFrom ?: position, position) >= netM) confirmed = true
        return confirmed
    }

    /** The way done since [from]: long enough in little time, the phone travels; too slow, measured again from here. */
    private fun travel(timeMs: Long, position: LatLon) {
        val start = from
        val far = start != null && Geo.distanceM(start.second, position) >= travelM
        val late = start != null && timeMs - start.first > travelMs
        if (far && !late) travelledMs = timeMs
        if (start == null || far || late) from = timeMs to position
    }

    /** Never confirmed in time: the drive ends quietly. A clock set back counts as no time gone. */
    fun expired(nowMs: Long): Boolean = !confirmed && (nowMs - travelledMs >= timeoutMs || nowMs - startMs >= longestMs)
}
