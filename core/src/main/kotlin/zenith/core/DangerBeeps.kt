package zenith.core

/**
 * Rhythm of the danger beeps, like Coyote: while too fast near a radar, they get faster as it gets
 * closer. Asked many times a second ([due]), so the rhythm does not hang on the GPS rate (one fix
 * a second could never give two beeps a second); between two fixes the radar comes nearer at the
 * car's speed. Times are wall-clock milliseconds.
 */
class DangerBeeps {
    private var lastBeepMs = 0L

    /**
     * A beep is due now: the radar was [distanceM] away at [seenMs], the car at [speedMps]. False
     * once what was seen is older than [STALE_MS] (no fix: the alert may be over).
     */
    fun due(nowMs: Long, seenMs: Long, distanceM: Double, speedMps: Double): Boolean {
        val age = nowMs - seenMs
        if (age < 0 || age > STALE_MS) return false
        val d = distanceM - speedMps.coerceAtLeast(0.0) * age / 1000.0
        if (nowMs - lastBeepMs in 0 until intervalMs(d)) return false
        lastBeepMs = nowMs
        return true
    }

    companion object {
        const val STALE_MS = 3_000L

        /** How often to ask [due]. */
        const val TICK_MS = 100L

        fun intervalMs(distanceM: Double): Long = when {
            distanceM < 200 -> 500L
            distanceM < 500 -> 1_000L
            else -> 2_000L
        }
    }
}
