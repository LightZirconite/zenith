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

/**
 * When the loss is also said aloud: with the phone in a pocket nobody reads "GPS perdu", and the
 * driver must know that no radar is announced any more. Only for a loss that lasts ([AFTER_MS]
 * more: a street between tall buildings stays silent), once per loss, and not again for
 * [AGAIN_MS]; the return of the signal is said only when its loss was.
 */
class GpsLossVoice {
    enum class Say(val text: String) {
        LOST("GPS perdu, plus d'alertes"),
        OFF("Localisation désactivée, plus d'alertes"),
        BACK("GPS retrouvé"),
    }

    private var since = -1L
    private var said = false
    private var lastSaidMs = -1L

    /** Asked every second or so: [lost] no fix and no estimate, [off] location turned off; what to say now, if anything. */
    fun step(lost: Boolean, off: Boolean, nowMs: Long): Say? {
        if (!lost && !off) {
            since = -1L
            if (!said) return null
            said = false
            return Say.BACK
        }
        if (since < 0) since = nowMs
        if (said || nowMs - since < AFTER_MS) return null
        if (lastSaidMs >= 0 && nowMs - lastSaidMs < AGAIN_MS) return null
        said = true
        lastSaidMs = nowMs
        return if (off) Say.OFF else Say.LOST
    }

    companion object {
        const val AFTER_MS = 10_000L
        const val AGAIN_MS = 5 * 60_000L
    }
}
