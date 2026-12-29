package zenith.core

/**
 * The second way to know the phone rides, for the automatic start with Zenith closed. The phone's own
 * word (activity recognition, the motion coprocessor) comes once at best, late or never: a phone in a
 * passenger's hand, a jam at the start. So Zenith is also told when the phone leaves the place it
 * rests at (Android: a fence around it, moved along; iPhone: the significant changes of position), and
 * two such places far apart in little time are a ride. Nearly no battery: the system watches, not Zenith.
 *
 * Fast enough to be no walk, run or bicycle; a drive started on it stays hidden until the GPS proves
 * it all the same ([DriveConfirm], at this speed too).
 */
object RideWatch {
    /** Radius of Android's fence: under 100 to 150 m, it does not hold with Wi-Fi alone. */
    const val FENCE_M = 200f

    /** What a ride is known by from afar. */
    const val RIDE_KMH = 30.0

    /** Beyond, the position jumped (another cell tower, a Wi-Fi moved house): no ride. */
    private const val JUMP_KMH = 320.0

    /** A speed given with a position this vague says nothing. */
    private const val SPEED_ACCURACY_M = 100.0

    /** Closer in time, the error of the positions weighs more than the road; further, the average says nothing. */
    private val GAP_MS = 20_000L..30 * 60_000L

    /** Still for this long around one place: the trip before is over, whatever the phone said of it. */
    private const val REST_MS = 45 * 60_000L

    /** Gone this far from where a drive never came true, the phone does travel. */
    private const val AWAY_M = 400.0

    /** A place the system gave: [accuracyM] and [speedKmh] null when unknown. */
    data class Place(val at: LatLon, val ms: Long, val accuracyM: Double? = null, val speedKmh: Double? = null)

    /** Does the phone ride at [place]? By its speed there, else by the way done since the place [before]. */
    fun riding(place: Place, before: Place?): Boolean {
        val vague = place.accuracyM ?: SPEED_ACCURACY_M
        if ((place.speedKmh ?: 0.0) >= RIDE_KMH && vague <= SPEED_ACCURACY_M) return true
        val from = before ?: return false
        val gap = place.ms - from.ms
        if (gap !in GAP_MS) return false
        return apartM(from, place) / gap * 3_600.0 in RIDE_KMH..JUMP_KMH
    }

    /** The phone rested around one place from [sinceMs] to [nowMs]: a new trip starts now. */
    fun rested(sinceMs: Long, nowMs: Long): Boolean = sinceMs > 0 && nowMs - sinceMs >= REST_MS

    /** Has the phone gone away from [from], where a drive ended without ever driving? */
    fun away(from: Place, place: Place): Boolean = apartM(from, place) >= AWAY_M

    /** The distance that is sure: what the two positions may be wrong by, taken off. */
    private fun apartM(a: Place, b: Place): Double =
        (Geo.distanceM(a.at, b.at) - (a.accuracyM ?: 0.0) - (b.accuracyM ?: 0.0)).coerceAtLeast(0.0)
}
