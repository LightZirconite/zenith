package zenith.core

/** The next danger on the road the driver follows, [distanceM] by the road. */
data class HazardAhead(val kind: HazardKind, val distanceM: Double)

/**
 * Dangers of the road (level crossing, dangerous bend, children), announced like Coyote's: only on
 * the road the driver most likely follows ([RoadHorizon.mostProbablePath]), once each, a few
 * seconds ahead. A level crossing that already has its radar is left to the radar's alert. A bend
 * is only worth a word above [CURVE_MIN_KMH]. The same kind of danger again within [SAME_M] of one
 * just announced is that danger (the two tracks of a level crossing, a sign on each side of a
 * junction): one word, not two in a row.
 */
class HazardWatch {
    private class Said(val key: String, val kind: HazardKind, val at: LatLon, val ms: Long)

    private val said = ArrayList<Said>()
    /** The hazard shown, kept until passed (it may fall out of range when the car slows down). */
    private var shownKey: String? = null

    private class Found(val key: String, val kind: HazardKind, val distanceM: Double, val at: LatLon)

    /**
     * [path]: the road ahead; [moving]: the car really drives (no word at home or at a light);
     * [hasRadarNear]: a radar of the same place, which speaks for it.
     */
    fun step(
        nowMs: Long,
        path: List<HorizonStep>,
        moving: Boolean,
        speedKmh: Double,
        hasRadarNear: (LatLon) -> Boolean,
    ): Pair<HazardAhead?, List<AlertEvent>> {
        said.removeAll { nowMs - it.ms > FORGET_MS }
        val found = ahead(path, rangeM(speedKmh) + KEEP_EXTRA_M)
        val events = ArrayList<AlertEvent>(1)
        var shown: Found? = found.firstOrNull { it.key == shownKey }
        if (moving) {
            val next = found.firstOrNull { f ->
                when {
                    f.distanceM > rangeM(speedKmh) || alreadySaid(f) -> false
                    f.kind == HazardKind.LEVEL_CROSSING && hasRadarNear(f.at) -> {
                        // The radar may be passed a few metres before the rails.
                        said += Said(f.key, f.kind, f.at, nowMs)
                        false
                    }
                    else -> f.kind != HazardKind.CURVE || speedKmh >= CURVE_MIN_KMH
                }
            }
            if (next != null) {
                said += Said(next.key, next.kind, next.at, nowMs)
                events += AlertEvent.Hazard(nowMs, next.kind, next.distanceM)
                if (shown == null || next.distanceM < shown.distanceM) shown = next
            }
        }
        shownKey = shown?.key
        return shown?.let { HazardAhead(it.kind, it.distanceM) } to events
    }

    private fun alreadySaid(f: Found): Boolean =
        said.any { it.key == f.key || (it.kind == f.kind && Geo.distanceM(it.at, f.at) <= SAME_M) }

    /** Every hazard of the path in the travel direction, from the car up to [maxM], nearest first. */
    private fun ahead(path: List<HorizonStep>, maxM: Double): List<Found> {
        val out = ArrayList<Found>()
        for (step in path) {
            if (step.startM > maxM) break
            for (h in step.segment.hazards) {
                if (!h.applies(step.forward)) continue
                val along = if (step.forward) h.offsetM else step.segment.lengthM - h.offsetM
                val d = step.startM + along
                if (d < 0 || d > maxM) continue
                out += Found("${step.segment.id}:${h.offsetM.toInt()}:${h.kind.ordinal}", h.kind, d, pointOn(step.segment, h.offsetM))
            }
        }
        out.sortBy { it.distanceM }
        return out
    }

    private fun pointOn(s: RoadSegment, offsetM: Double): LatLon = Polyline(s.points).pointAt(offsetM)

    companion object {
        /** About 12 s ahead, 200 m at least (a village), 450 m at most. */
        fun rangeM(speedKmh: Double): Double = (speedKmh / 3.6 * 12).coerceIn(200.0, 450.0)

        const val CURVE_MIN_KMH = 50.0
        /** A hazard announced is not announced again before this (a loop, a round trip). */
        const val FORGET_MS = 10 * 60_000L
        /** Two hazards of one kind this close are one danger. */
        const val SAME_M = 50.0
        /** Shown a little beyond the announce range, so a car slowing down keeps seeing it. */
        private const val KEEP_EXTRA_M = 150.0
    }
}
