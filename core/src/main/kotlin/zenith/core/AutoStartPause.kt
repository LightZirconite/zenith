package zenith.core

/**
 * "Arrêter" touched on a drive that started by itself (a passenger, a driving lesson in someone
 * else's car), or on the driving-test practice (still in the car, a loud drive must not start in
 * its place): no automatic start again until the trip is over. The apps keep when it was
 * touched ([sinceMs], 0 for none); the end of the trip (out of the vehicle, car disconnected) or a
 * start by hand clears it, and it lapses by itself after [MAX_MS] in case no end ever comes.
 */
object AutoStartPause {
    const val MAX_MS = 12 * 3_600_000L

    /** A stop by hand pauses the automatic start when the drive started by itself, or was the [practice]. */
    fun pausesOnStop(startedByItself: Boolean, practice: Boolean = false): Boolean = startedByItself || practice

    /** The phone left the vehicle at [leftMs], heard of late perhaps: does it end the trip of this pause? */
    fun endedBy(sinceMs: Long, leftMs: Long): Boolean = leftMs >= sinceMs

    /** May a drive start by itself now? A clock set back counts as no pause. */
    fun allows(sinceMs: Long, nowMs: Long): Boolean = sinceMs <= 0 || nowMs < sinceMs || nowMs - sinceMs >= MAX_MS
}
