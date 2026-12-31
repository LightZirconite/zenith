package zenith.core

import kotlin.math.max

/**
 * The danger beeps, while too fast near a radar: the nearer it is, the closer together and the
 * clearer they are. The first ones come in softly ([Beep.softDb]) then rise, so the beep warns
 * without making one jump. Asked many times a second ([next]), so the rhythm does not hang on the
 * GPS rate; between two fixes the radar comes nearer at the car's speed. Times are milliseconds of
 * one same clock.
 */
class DangerBeeps {
    /** A beep to play now, [softDb] (0 or less) under its full strength. */
    data class Beep(val tone: AlertTone, val softDb: Double)

    private var lastBeepMs = Long.MIN_VALUE / 2
    private var count = 0

    /**
     * The beep due now, if any: the radar was [distanceM] away at [seenMs], the car at [speedMps].
     * None once what was seen is older than [STALE_MS] (no fix: the alert may be over).
     */
    fun next(nowMs: Long, seenMs: Long, distanceM: Double, speedMps: Double): Beep? {
        val age = nowMs - seenMs
        if (age < 0 || age > STALE_MS) return null
        val d = distanceM - speedMps.coerceAtLeast(0.0) * age / 1000.0
        // The next road match may still be in flight when the car has already crossed the camera.
        if (d <= 0) return null
        val since = nowMs - lastBeepMs
        if (since in 0 until intervalMs(d)) return null
        if (since !in 0..SERIES_MS) count = 0
        val soft = if (d <= 100) 0.0 else -max(0.0, FIRST_SOFT_DB - STEP_DB * count)
        count++
        lastBeepMs = nowMs
        val tone = when {
            d > 190 -> AlertTone.DANGER_FAR
            d > 100 -> AlertTone.DANGER_NEAR
            else -> AlertTone.DANGER
        }
        return Beep(tone, soft)
    }

    companion object {
        private val settings = AlertSettings()

        /** Follow the displayed speed immediately, even between two road matches. */
        fun tooFast(limitKmh: Int?, speedKmh: Int?, early: Boolean): Boolean =
            limitKmh != null && speedKmh != null && speedKmh >= settings.warnAt(limitKmh, early)

        /** Full strength on the open road. Keep the softer start in town and never clip. */
        fun gain(speedKmh: Int?, streamDb: Double, softDb: Double): Float {
            val city = ((70 - (speedKmh ?: 70)) / 40.0).coerceIn(0.0, 1.0)
            return SmartSound.gain(SmartSound.beepDb(speedKmh, streamDb) * city + softDb)
        }

        const val STALE_MS = 3_000L

        /** How often to ask [next]. */
        const val TICK_MS = 100L

        /** Silent for longer, the next beep starts a new series, softly again. */
        private const val SERIES_MS = 5_000L

        /** The first beep of a series this much under full strength, each next one [STEP_DB] higher. */
        private const val FIRST_SOFT_DB = 2.0
        private const val STEP_DB = 1.0

        /** Longest wait between two beeps: the music stays down in between. */
        const val MAX_INTERVAL_MS = 1_200L

        fun intervalMs(distanceM: Double): Long = (200 + distanceM * 3).toLong().coerceIn(380L, MAX_INTERVAL_MS)
    }
}
