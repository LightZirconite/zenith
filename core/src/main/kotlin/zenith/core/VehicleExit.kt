package zenith.core

/**
 * The phone says it left the vehicle (activity recognition). A drive it started ends once the car
 * is slow: now, or at the first slow fix of the next [graceMs] (the event often comes while still
 * rolling into the driveway). Never on a motorway or a trunk road: stopped in a jam there the phone
 * reads "still", which is no exit, and the drive would end then start again as traffic moves on.
 * Times are milliseconds of one clock, whichever the caller keeps to.
 */
class VehicleExit(private val graceMs: Long = 3 * 60_000L, private val slowKmh: Int = 10) {
    private var leftAtMs: Long? = null

    /** The exit event; true when the drive ends now. Unknown speed counts as stopped. */
    fun left(nowMs: Long, speedKmh: Int?, roadClass: String?): Boolean {
        if (roadClass in ParkDetector.FAST_ROADS) return false
        if ((speedKmh ?: 0) < slowKmh) return true
        leftAtMs = nowMs
        return false
    }

    /** A fix of the drive; true when an exit received shortly before ends the drive now. */
    fun onFix(nowMs: Long, speedKmh: Int?, roadClass: String?): Boolean {
        val left = leftAtMs ?: return false
        if (nowMs - left > graceMs || nowMs < left) {
            leftAtMs = null
            return false
        }
        return (speedKmh ?: 0) < slowKmh && roadClass !in ParkDetector.FAST_ROADS
    }
}
