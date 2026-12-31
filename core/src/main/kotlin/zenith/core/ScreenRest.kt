package zenith.core

/**
 * The drive screen at rest: on battery, with nothing to watch for, everything but the speed and the
 * limit is dimmed, so that a phone left on the dashboard lasts longer and dazzles less at night. It is
 * lit again well before an alert, and at the first touch. The alerts, the voice and the speed do not
 * know about it.
 *
 * Asked at each new snapshot ([update]); [touched] by the driver's finger.
 */
class ScreenRest {
    private var awakeUntilMs: Long? = null

    /** True: dimmed. */
    var resting = false
        private set

    /**
     * The moment at [nowMs], on a clock that only goes forward: rests [QUIET_MS] after the last thing
     * [worthWatching]. [allowed]: the setting is on, the phone is not charging, no video plays, the
     * GPS is there. [demo]: the quiet moments of the demo are short, and so is the wait.
     */
    fun update(watch: Boolean, allowed: Boolean, nowMs: Long, demo: Boolean = false): Boolean {
        val quiet = if (demo) DEMO_QUIET_MS else QUIET_MS
        if (watch || !allowed) awakeUntilMs = nowMs + quiet
        val until = awakeUntilMs ?: (nowMs + quiet).also { awakeUntilMs = it }
        resting = nowMs >= until
        return resting
    }

    /** The driver touched the screen: lit at once, for a while. */
    fun touched(nowMs: Long) {
        awakeUntilMs = maxOf(awakeUntilMs ?: 0L, nowMs + QUIET_MS)
        resting = false
    }

    companion object {
        /** Nothing to watch for this long. */
        const val QUIET_MS = 30_000L
        const val DEMO_QUIET_MS = 5_000L

        /** Black laid over the map and the scenery, by night... */
        const val VEIL_DARK = 0.55f

        /** ...and by day, where the digits are black: lighter, to stay easy to read. */
        const val VEIL_LIGHT = 0.35f

        /** What lies beside the speed (the player, the buttons) keeps this much of itself: seen, and there to be touched. */
        const val SIDE_ALPHA = 0.55f

        /** The dimmed map draws at most about 15 pictures per second. */
        const val MAP_FRAME_MS = 66L

        /** Lit again this long before a radar, always earlier than its alert... */
        private const val NEAR_S = 45

        /** ...and never closer than this. */
        private const val NEAR_M = 1_000.0
        private const val DEMO_NEAR_M = 450.0

        /** Something on the road, or in the driving, asks for the eyes. */
        fun worthWatching(s: DriveSnapshot?, demo: Boolean = false): Boolean = s == null || worthWatching(
            Cockpit.alerting(s) || s.practice != null || s.ignored != null || s.estimated, s.speedKmh, s.limitKmh, s.upcoming?.distanceM, demo,
        )

        /** Same from its parts. [busy]: an alert, a section, a danger, the driving-test practice, a radar just ignored, a tunnel. */
        fun worthWatching(busy: Boolean, speedKmh: Int?, limitKmh: Int?, upcomingM: Double?, demo: Boolean): Boolean {
            if (busy || speedKmh == null || (limitKmh != null && speedKmh > limitKmh)) return true
            val near = if (demo) DEMO_NEAR_M else maxOf(NEAR_M, speedKmh / 3.6 * NEAR_S)
            return upcomingM != null && upcomingM <= near
        }
    }
}
