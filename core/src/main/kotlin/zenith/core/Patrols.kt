package zenith.core

/**
 * When the private radar cars drive a road, as the official open data shows it (the speeds these
 * cars measured, each with its place and its time): the 3-hour blocks of the day (bits 0 to 7,
 * Paris time) and the days of the week (bits 8 to 14, Monday first) on which they were seen there
 * again and again. Nobody knows where the cars are today: their routes and hours are set by the
 * prefects and repeat, so a road they keep driving at this time of the week is where one is likely.
 */
object PatrolSlots {
    /** Every hour of every day. */
    const val ALWAYS = 0x7FFF

    /** Do the cars usually drive a road with these [slots] at that time? */
    fun hot(slots: Int, epochMs: Long): Boolean {
        if (slots == 0) return false
        val t = ParisTime.of(epochMs)
        return (slots shr (t.hour / 3)) and 1 == 1 && (slots shr (8 + t.weekday)) and 1 == 1
    }
}

/**
 * Tells when the car drives a stretch that the private radar cars keep driving at this time of
 * the week ([RoadSegment.patrolSlots]). It starts after [ENTER_M] in a row on such road and ends
 * after [LEAVE_M] off it (a junction, a roundabout, a piece of road the cars' records miss), so a
 * road merely crossed says nothing. One word per stretch, and not again before [AGAIN_MS].
 */
class PatrolWatch {
    private var inside = false
    private var runM = 0.0
    private var last: LatLon? = null
    private var saidMs: Long? = null

    /**
     * [segment]: the road the car is on when it is surely recognised, else null; [moving]: the car
     * really drives. True while on such a stretch, with the event of entering it.
     */
    fun step(nowMs: Long, position: LatLon, segment: RoadSegment?, moving: Boolean): Pair<Boolean, List<AlertEvent>> {
        if (!moving) return inside to emptyList()
        // A jump (tunnel, GPS back after a gap) is no distance driven on this road.
        val stepM = last?.let { Geo.distanceM(it, position) }?.takeIf { it <= JUMP_M } ?: 0.0
        last = position
        val hot = segment != null && PatrolSlots.hot(segment.patrolSlots, nowMs)
        val events = ArrayList<AlertEvent>(1)
        if (hot != inside) runM += stepM else runM = 0.0
        if (!inside && runM >= ENTER_M) {
            inside = true
            runM = 0.0
            val said = saidMs
            if (said == null || nowMs - said >= AGAIN_MS) {
                saidMs = nowMs
                events += AlertEvent.PatrolEntered(nowMs)
            }
        } else if (inside && runM >= LEAVE_M) {
            inside = false
            runM = 0.0
        }
        return inside to events
    }

    companion object {
        const val ENTER_M = 200.0
        const val LEAVE_M = 500.0
        /** Leaving a stretch and coming back to it (a town crossed) is not worth a second word. */
        const val AGAIN_MS = 30 * 60_000L
        private const val JUMP_M = 200.0
    }
}
