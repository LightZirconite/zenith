package zenith.core

/**
 * When the screen must stop showing the last speed as if it were live. A few seconds without a fix
 * are normal (a bridge, tall buildings, a phone indoors while parked: iOS and Android then send
 * fewer fixes) and say nothing: the arrow keeps gliding, a tunnel is coasted along the road
 * (DrivingSession.coast), the last speed stays. Only a silence that lasts is a loss: [MOVING_AFTER_MS]
 * when the car was moving, [STILL_AFTER_MS] when it was stopped (nothing to miss at a standstill).
 * The driver then reads "GPS perdu" instead of a frozen number, and knows no radar can be announced.
 * Indoors the satellite chip often goes quiet while the phone still knows where it is (Wi-Fi, cell
 * towers): stopped, such a rough position ([ROUGH_FRESH_MS]) means nothing is lost. Moving, it does
 * not count: a position to 100 m announces no radar.
 */
object GpsLoss {
    /** Moving at the last fix: lost after this long without a fix nor an estimate… */
    const val MOVING_AFTER_MS = 15_000L

    /** …stopped or slow at the last fix: after this long. */
    const val STILL_AFTER_MS = 60_000L

    /** Under this speed at the last fix the car counts as stopped. */
    const val STILL_UNDER_KMH = 10

    /** A rough (network) position this recent keeps a stopped car from "GPS perdu". */
    const val ROUGH_FRESH_MS = 20_000L

    /**
     * [silenceMs] since the last fix; [coasting]: the position is still being estimated;
     * [lastSpeedKmh] the speed of the last fix (unknown: moving, the safe side); [roughAgeMs] since
     * the last rough position from the network (none: null).
     */
    fun lost(silenceMs: Long, coasting: Boolean, lastSpeedKmh: Int? = null, roughAgeMs: Long? = null): Boolean {
        if (coasting) return false
        val still = lastSpeedKmh != null && lastSpeedKmh < STILL_UNDER_KMH
        if (still && roughAgeMs != null && roughAgeMs < ROUGH_FRESH_MS) return false
        return silenceMs >= if (still) STILL_AFTER_MS else MOVING_AFTER_MS
    }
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
