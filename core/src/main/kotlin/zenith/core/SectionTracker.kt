package zenith.core

/**
 * Average-speed section ("radar tronçon"): tracks progress since the entry point and tells
 * the highest speed to hold until the exit so the average stays at or under the limit.
 */
class SectionTracker(
    val lengthM: Double,
    val limitKmh: Int,
    private val entryTimeMs: Long,
) {
    private var travelledM = 0.0
    /** Where the section ends, counted from its entry: its length, until the end camera says better ([anchor]). */
    private var endM = lengthM
    var lastTimeMs = entryTimeMs
        private set

    val remainingM: Double get() = (endM - travelledM).coerceAtLeast(0.0)

    /** The end camera is [remainingM] ahead by road: the section ends there, whatever its announced length. */
    fun anchor(remainingM: Double) {
        endM = travelledM + remainingM.coerceAtLeast(0.0)
    }

    /**
     * Records [deltaM] meters travelled along the section at [timeMs]; a late, older fix is ignored.
     * Past the end, the clock stops where the end was crossed, between the two fixes: the average
     * is the one the cameras measure, however late the passing is noticed.
     */
    fun advance(deltaM: Double, timeMs: Long) {
        if (timeMs < lastTimeMs) return
        val room = endM - travelledM
        if (deltaM > room && deltaM > 0) {
            lastTimeMs += ((timeMs - lastTimeMs) * (room / deltaM).coerceAtLeast(0.0)).toLong()
            travelledM = endM
        } else {
            travelledM += deltaM
            lastTimeMs = timeMs
        }
    }

    /** Average speed since entry, km/h. 0 before any time has elapsed. */
    fun averageKmh(): Double {
        val elapsedS = (lastTimeMs - entryTimeMs) / 1000.0
        return if (elapsedS <= 0) 0.0 else travelledM / elapsedS * 3.6
    }

    /**
     * Highest constant speed for the rest of the section that keeps the final average at the
     * limit, km/h. Null when there is no constraint left: the section is finished, or enough time
     * has already elapsed that any speed keeps the average under the limit.
     */
    fun maxSpeedToFinishKmh(): Double? {
        if (remainingM <= 0) return null
        val elapsedS = (lastTimeMs - entryTimeMs) / 1000.0
        val minTotalS = endM / (limitKmh / 3.6)
        val timeLeftS = minTotalS - elapsedS
        if (timeLeftS <= 0) return null
        return remainingM / timeLeftS * 3.6
    }
}
