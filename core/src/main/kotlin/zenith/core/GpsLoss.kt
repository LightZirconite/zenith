package zenith.core

/**
 * When the screen must stop showing the last speed as if it were live: no fix for [AFTER_MS] and
 * no estimated position either (a tunnel is coasted along the road for a while, see
 * DrivingSession.coast). The driver then reads "GPS perdu" instead of a frozen number, and knows
 * no radar can be announced until the signal is back.
 */
object GpsLoss {
    const val AFTER_MS = 5_000L

    /** [silenceMs] since the last fix; [coasting]: the position is still being estimated. */
    fun lost(silenceMs: Long, coasting: Boolean): Boolean = silenceMs >= AFTER_MS && !coasting
}
