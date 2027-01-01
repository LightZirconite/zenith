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
    data class Result(val ahead: HazardAhead?, val events: List<AlertEvent>, val lowerMusic: Boolean)

    private class Said(val key: String, val kind: HazardKind, val at: LatLon, val ms: Long)

    private val said = ArrayList<Said>()
    /** The hazard shown, kept until passed (it may fall out of range when the car slows down). */
    private var shownKey: String? = null
    private var musicAt: LatLon? = null
    private var lastApproachMs = 0L
    private var lastMovingMs: Long? = null

    private class Found(val key: String, val kind: HazardKind, val distanceM: Double, val at: LatLon, val onCurrentRoad: Boolean)

    /**
     * Only cameras already selected by the alert engine can speak for a crossing.
     * Its music cue is independent of whether the crossing itself is announced.
     */
    fun step(
        state: KinematicState,
        path: List<HorizonStep>,
        motion: Motion,
        alerts: List<ActiveAlert>,
        musicAllowed: Boolean,
    ): Result {
        val nowMs = state.timeMs
        val speedKmh = state.speedMps * 3.6
        said.removeAll { nowMs - it.ms > FORGET_MS }
        val found = ahead(path, rangeM(speedKmh) + KEEP_EXTRA_M)
        val events = ArrayList<AlertEvent>(1)
        var shown: Found? = found.firstOrNull { it.key == shownKey }
        if (motion == Motion.MOVING) {
            val next = found.firstOrNull { f ->
                when {
                    f.kind.spoken == null || f.distanceM > rangeM(speedKmh) || alreadySaid(f) -> false
                    f.kind == HazardKind.LEVEL_CROSSING && alerts.any {
                        it.radar.type == RadarType.LEVEL_CROSSING && Geo.distanceM(f.at, it.radar.position) <= HAZARD_RADAR_M
                    } -> {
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
        val lower = lowerMusic(state, if (musicAllowed) motion else Motion.PARKED, found, alerts)
        return Result(shown?.let { HazardAhead(it.kind, it.distanceM) }, events, lower)
    }

    /** About seven seconds before the marker. Keep it through braking, a queue at the
     * barrier and a little GPS drift beyond it. A sharp turn may only be matched as the
     * car comes to a stop: accept a nearby marker on that segment, never an upcoming turn. */
    private fun lowerMusic(state: KinematicState, motion: Motion, found: List<Found>, alerts: List<ActiveAlert>): Boolean {
        if (motion == Motion.PARKED) {
            lastMovingMs = null
            musicAt = null
            return false
        }
        val moving = motion == Motion.MOVING
        if (moving) lastMovingMs = state.timeMs
        val justStopped = musicAt == null && lastMovingMs?.let { state.timeMs - it in 0L..4_000L } == true
        if (moving || justStopped) {
            val range = (state.speedMps * 7).coerceIn(40.0, 200.0)
            val point = found.firstOrNull {
                when {
                    it.kind != HazardKind.TOLL_BOOTH && it.kind != HazardKind.LEVEL_CROSSING -> false
                    !moving -> it.onCurrentRoad && it.distanceM <= 15.0 && Geo.distanceM(state.position, it.at) <= 15.0
                    else -> it.distanceM <= range || (it.at == musicAt && it.distanceM <= 220.0)
                }
            }?.at ?: alerts.firstOrNull {
                moving && it.radar.type == RadarType.LEVEL_CROSSING && it.distanceM in 0.0..range
            }?.radar?.position
            if (point != null) {
                musicAt = point
                lastApproachMs = state.timeMs
                return true
            }
        }
        val point = musicAt ?: return false
        val elapsed = state.timeMs - lastApproachMs
        if (elapsed in 0L..60_000L &&
            (elapsed < 3_000 || (state.speedMps < 4.0 && Geo.distanceM(state.position, point) <= 35.0))
        ) return true
        musicAt = null
        return false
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
                out += Found(
                    "${step.segment.id}:${h.offsetM.toInt()}:${h.kind.ordinal}", h.kind, d,
                    pointOn(step.segment, h.offsetM), step === path.first(),
                )
            }
        }
        out.sortBy { it.distanceM }
        return out
    }

    private fun pointOn(s: RoadSegment, offsetM: Double): LatLon = Polyline(s.points).pointAt(offsetM)

    companion object {
        /** Release audio even if fixes stop and no further snapshot arrives. */
        const val MUSIC_TIMEOUT_MS = 6_000L
        private const val HAZARD_RADAR_M = 80.0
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
