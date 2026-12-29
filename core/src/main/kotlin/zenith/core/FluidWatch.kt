package zenith.core

/**
 * What Zenith has learned of a device from its pictures, over the openings of the app: the level it
 * needs, lighter than its name says, and when to try the one above again (a hot day or a tired battery
 * does not lighten a phone for ever). Kept as one text ([text], [of]). A wrong clock (head unit
 * started without network) decides nothing.
 */
data class FluidMemory(
    /** The lighter level it was seen to need; null: none, its own is right. */
    val seen: Fluidity? = null,
    /** Openings of the app where it struggled, one after the other. */
    val strikes: Int = 0,
    /** When [seen] was last found right. */
    val sinceMs: Long = 0,
    /** Days before the level above is tried again: longer after each failure. */
    val waitDays: Int = FIRST_WAIT_DAYS,
    /** The level above [seen] is drawn, to see whether the device now keeps up. */
    val trying: Boolean = false,
) {
    /** What is drawn on a [device] when the driver leaves it to Zenith. */
    fun level(device: Fluidity): Fluidity {
        val needed = seen?.takeIf { it > device } ?: return device
        return if (trying) needed.richer() else needed
    }

    /** At the opening of the app: time to try the level above? */
    fun opened(device: Fluidity, nowMs: Long): FluidMemory = when {
        seen == null || seen <= device || trying || nowMs < TileCache.CLOCK_FLOOR_MS -> this
        // Learned under a wrong clock: counted from now.
        sinceMs !in TileCache.CLOCK_FLOOR_MS..nowMs -> copy(sinceMs = nowMs)
        nowMs - sinceMs >= waitDays * TileCache.DAY_MS -> copy(trying = true)
        else -> this
    }

    /** The device could not follow the level [drawn]; at most once per opening. */
    fun struggled(drawn: Fluidity, nowMs: Long): FluidMemory = when {
        trying -> copy(trying = false, strikes = 0, sinceMs = nowMs, waitDays = (waitDays * 2).coerceAtMost(LAST_WAIT_DAYS))
        strikes + 1 < STRIKES -> copy(strikes = strikes + 1)
        else -> FluidMemory(seen = drawn.lighter(), sinceMs = nowMs)
    }

    /** The device followed the level [drawn] for a good while. */
    fun keptUp(drawn: Fluidity, device: Fluidity, nowMs: Long): FluidMemory =
        if (trying) FluidMemory(seen = drawn.takeIf { it > device }, sinceMs = nowMs) else copy(strikes = 0)

    fun text(): String = listOf(seen?.name ?: "-", strikes, sinceMs, waitDays, if (trying) 1 else 0).joinToString(";")

    companion object {
        /** Seen struggling in this many openings, one step lighter: a single bad day is not enough. */
        const val STRIKES = 2
        const val FIRST_WAIT_DAYS = 5
        const val LAST_WAIT_DAYS = 40

        /** Anything else than [text] writes: nothing learned yet. */
        fun of(text: String?): FluidMemory {
            val parts = text?.split(';')?.takeIf { it.size == 5 } ?: return FluidMemory()
            return FluidMemory(
                seen = Fluidity.entries.firstOrNull { it.name == parts[0] },
                strikes = parts[1].toIntOrNull()?.coerceIn(0, STRIKES) ?: return FluidMemory(),
                sinceMs = parts[2].toLongOrNull() ?: return FluidMemory(),
                waitDays = parts[3].toIntOrNull()?.coerceIn(FIRST_WAIT_DAYS, LAST_WAIT_DAYS) ?: return FluidMemory(),
                trying = parts[4] == "1",
            )
        }
    }
}

/**
 * Watches whether the pictures really come in time, to correct what a device's name does not give
 * away (worn battery, a slow car screen). Counts them by windows of [WINDOW]; one is bad when more than
 * [BAD_SHARE] of them took longer than [lateMs]. [BAD_WINDOWS] bad ones among the last [WINDOWS]: it
 * struggles, for good. Nearly none bad over [GOOD_WINDOWS]: it keeps up. Asked only for pictures worth
 * judging: not in the small window, where the app in front may be the slow one, nor while the phone is
 * already spared ([Strain]).
 */
class FrameWatch(private val lateMs: Double = LATE_MS) {
    enum class Verdict { NONE, KEEPS_UP, STRUGGLES }

    private var inWindow = 0
    private var lateInWindow = 0
    private val recent = ArrayDeque<Boolean>()

    var verdict = Verdict.NONE
        private set

    /** Every picture counted, and those that came late. */
    var shown = 0L
        private set
    var late = 0L
        private set

    /** One picture that took [ms] to come. True when the [verdict] has just changed. */
    fun frame(ms: Double): Boolean {
        shown++
        inWindow++
        if (ms > lateMs) {
            late++
            lateInWindow++
        }
        if (inWindow < WINDOW) return false
        recent.addLast(lateInWindow > WINDOW * BAD_SHARE)
        if (recent.size > GOOD_WINDOWS) recent.removeFirst()
        inWindow = 0
        lateInWindow = 0
        val before = verdict
        when {
            before == Verdict.STRUGGLES -> Unit
            recent.takeLast(WINDOWS).count { it } >= BAD_WINDOWS -> verdict = Verdict.STRUGGLES
            recent.size == GOOD_WINDOWS && recent.count { it } <= FEW_BAD -> verdict = Verdict.KEEPS_UP
        }
        return verdict != before
    }

    companion object {
        /** Under 30 pictures a second, whatever the screen's own rate. */
        const val LATE_MS = 34.0
        const val WINDOW = 300
        private const val BAD_SHARE = 0.25
        const val WINDOWS = 10
        const val BAD_WINDOWS = 7

        /** About four minutes of a map drawn 30 times a second. */
        const val GOOD_WINDOWS = 24
        private const val FEW_BAD = 3

        /** A picture of the map asked for every [gapMs] is late once the next two should have come. */
        fun mapLateMs(gapMs: Long): Double = gapMs * 2.0 + 16

        /** Longer than this, the map was hidden or the phone asleep: not a late picture. */
        const val MAP_ASLEEP_MS = 1_500L
    }
}
