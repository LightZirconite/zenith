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
    private var lastRadarId: String? = null
    private var lastSpeedMps = 0.0
    private var belowSinceMs: Long? = null
    private var backSinceMs: Long? = null

    /** Called when the speed falls below the warning threshold and the timer stops. */
    fun belowThreshold(nowMs: Long) {
        belowSinceMs = nowMs
        backSinceMs = null
    }

    /**
     * The beep due now, if any: the radar was [distanceM] away at [seenMs], the car at [speedMps].
     * None once what was seen is older than [STALE_MS] (no fix: the alert may be over).
     */
    fun next(nowMs: Long, seenMs: Long, distanceM: Double, speedMps: Double, radarId: String): Beep? {
        val age = nowMs - seenMs
        if (age < 0 || age > STALE_MS) return null
        val d = distanceM - speedMps.coerceAtLeast(0.0) * age / 1000.0
        // The next road match may still be in flight when the car has already crossed the camera.
        if (d <= 0) return null
        val since = nowMs - lastBeepMs
        val below = belowSinceMs
        if (radarId == lastRadarId && below != null) {
            // A brief rise after slowing down should not restart the whole series. Allow a
            // reminder close to the camera if no beep has sounded in the last two seconds.
            val back = backSinceMs ?: nowMs.also { backSinceMs = it }
            val imminent = d <= speedMps * FINAL_SECONDS && since >= FINAL_GAP_MS
            // Far away, give a brief rebound more time to settle. Return to the usual
            // response by twelve seconds out, regardless of the road's next limit.
            val secondsAway = d / speedMps.coerceAtLeast(1.0)
            val faster = (speedMps - lastSpeedMps) * 3.6 >= settings.overspeedRepeatStepKmh
            val extraMs = if (faster) 0L else ((secondsAway - 12) * 250).toLong().coerceIn(0, RESTART_MS)
            val waitMs = RESTART_MS + extraMs
            if (back - below in 0 until SERIES_MS && !imminent && nowMs - back < waitMs) return null
        }
        if (since in 0 until intervalMs(d)) return null
        if (radarId != lastRadarId || since !in 0..SERIES_MS) count = 0
        belowSinceMs = null
        backSinceMs = null
        lastRadarId = radarId
        lastSpeedMps = speedMps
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
        private const val RESTART_MS = 1_500L
        private const val FINAL_SECONDS = 3.0
        private const val FINAL_GAP_MS = 2_000L

        /** The first beep of a series this much under full strength, each next one [STEP_DB] higher. */
        private const val FIRST_SOFT_DB = 2.0
        private const val STEP_DB = 1.0

        /** Longest wait between two beeps: the music stays down in between. */
        const val MAX_INTERVAL_MS = 1_200L

        fun intervalMs(distanceM: Double): Long = (200 + distanceM * 3).toLong().coerceIn(380L, MAX_INTERVAL_MS)
    }
}
