package zenith.core

/**
 * A radar attached to a directed road segment, [offsetM] meters after the start of travel on it;
 * [bearingDeg]: travel direction there.
 */
data class RadarOnRoad(
    val radar: Radar,
    val segment: RoadSegment,
    val forward: Boolean,
    val offsetM: Double,
    val bearingDeg: Double,
)

/**
 * Attaches radars to the roads they stand on. Keeps every drivable direction close to the nearest
 * one (two carriageways at similar distance both get the radar), so a wrong pick never hides an
 * alert. A radar without a measured direction on a one-way road inherits the road's direction.
 * A radar placed a little off its road (some official positions are 30 to 70 m away, on the
 * verge or a car park) goes to the single nearest road within [farDistanceM] rather than to the
 * straight-line fallback, which could announce it from a parallel road.
 *
 * A direction that fits no road where the radar stands is a wrong direction (OSM gives where the
 * camera looks as often as where the traffic goes; measured on the official records, an A7 camera
 * hung on a side street 24 m away and was never announced on the motorway): the radar then also
 * goes to the road it stands on, see [standingOn]. A real radar is never lost to a bad direction.
 * Results are cached: build one snapper per [RoadNetwork] instance.
 */
class RadarSnapper(
    val network: RoadNetwork,
    private val maxDistanceM: Double = 30.0,
    private val tieM: Double = 10.0,
    private val directionToleranceDeg: Double = 50.0,
    internal val farDistanceM: Double = 75.0,
    private val towardToleranceDeg: Double = 60.0,
) {
    private val cache = HashMap<String, Pair<Radar, List<RadarOnRoad>>>()

    fun snap(radar: Radar): List<RadarOnRoad> {
        // A new pack can move a camera or correct its direction without changing its id.
        cache[radar.id]?.let { if (it.first == radar) return it.second }
        val all = network.candidates(radar.position, farDistanceM)
        val sense = sense(radar)
        val along = if (sense == null) all else all.filter { sense.off(it) <= sense.tolerance }
        val nearest = along.minByOrNull { it.distanceM }
        val kept = when {
            nearest == null -> emptyList()
            nearest.distanceM <= maxDistanceM -> along.filter { it.distanceM <= nearest.distanceM + tieM }
            // Far from every road: only the nearest one, both its directions when it has two.
            else -> along.filter { it.segment.id == nearest.segment.id }
        }
        val section = radar.type == RadarType.SECTION_START || radar.type == RadarType.SECTION_END
        val stoodOn = if (sense == null) emptyList() else standingOn(all, nearest, sense, section)
        val result = (kept + stoodOn).map { RadarOnRoad(radar, it.segment, it.forward, it.offsetM, it.bearingDeg) }
        cache[radar.id] = radar to result
        return result
    }

    /**
     * What tells a radar's roads apart: the measured direction first; else the official "from A to
     * B", coarse, with a wider tolerance; else the line the camera looks along ([line]), which fits
     * a road in both its ways.
     */
    private class Sense(val heading: Double, val tolerance: Double, val line: Boolean) {
        /** How far a road turns from it: 0 to 180, or 0 to 90 from a line (no road is "against" a line). */
        fun off(c: RoadCandidate): Double = Geo.headingDiffDeg(c.bearingDeg, heading).let { if (line && it > 90) 180 - it else it }
    }

    private fun sense(radar: Radar): Sense? = when {
        radar.directionDeg != null -> Sense(radar.directionDeg, directionToleranceDeg, line = false)
        radar.towardDeg != null -> Sense(radar.towardDeg, towardToleranceDeg, line = false)
        radar.axisDeg != null -> Sense(radar.axisDeg, directionToleranceDeg, line = true)
        else -> null
    }

    /**
     * The road the radar stands on (within [maxDistanceM]) when its direction points elsewhere:
     * - no road around goes its way: the road right there, whichever way, plus any road close by
     *   going roughly its way (the two carriageways when the direction is across them);
     * - its direction found a road, but one at least as large runs clearly nearer, across the
     *   direction (neither along nor against it, where the direction does tell two ways apart):
     *   that one too, both its ways.
     * A section camera whose direction is known only takes the ways within a quarter turn of it,
     * the line to the other camera: a section the other way must never show.
     */
    private fun standingOn(all: List<RoadCandidate>, nearest: RoadCandidate?, sense: Sense, section: Boolean): List<RoadCandidate> {
        val close = all.filter { it.distanceM <= maxDistanceM }
        val here = close.minByOrNull { it.distanceM } ?: return emptyList()
        val oneWay = section && !sense.line
        if (nearest == null) {
            // A line has no "its way" to follow roughly: only the road right there.
            val roughly = if (sense.line) emptyList() else close.filter { sense.off(it) < 90 }
            if (!oneWay) return close.filter { it.distanceM <= here.distanceM + tieM || it in roughly }
            val first = roughly.minByOrNull { it.distanceM } ?: return emptyList()
            return roughly.filter { it.distanceM <= first.distanceM + tieM }
        }
        val across = { c: RoadCandidate -> sense.off(c) > sense.tolerance && sense.off(c) < 180 - sense.tolerance }
        return close.filter {
            across(it) && it.distanceM + tieM < nearest.distanceM && rank(it.segment) <= rank(nearest.segment) && (!oneWay || sense.off(it) < 90)
        }
    }

    /** How large a road is, motorway first; a slip road counts as the road it serves. */
    private fun rank(s: RoadSegment): Int = RANKS.indexOf(s.roadClass?.removeSuffix("_link")).let { if (it < 0) RANKS.size else it }

    private companion object {
        val RANKS = listOf("motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential")
    }
}

/** A directed segment of the road ahead; travel on it starts [startM] meters from the car (negative for the current one). */
data class HorizonStep(val segment: RoadSegment, val forward: Boolean, val startM: Double) {
    val endM: Double get() = startM + segment.lengthM
    val limitKmh: Int? get() = segment.limitKmh(forward)
}

/** Next speed limit change on the road ahead. */
data class LimitAhead(val distanceM: Double, val limitKmh: Int, val reliable: Boolean)

/**
 * Electronic horizon: the road the driver will most likely follow, and every road reachable within
 * a short distance. Lets alerts follow the road instead of the straight line, so a radar on a
 * parallel or crossing road is never announced as "next".
 */
object RoadHorizon {

    /**
     * Follows the obvious continuation from [from] (same road name, then same class, then a clearly
     * straightest option) up to [maxM]. Stops at the first fork without a clear continuation.
     */
    fun mostProbablePath(network: RoadNetwork, from: RoadCandidate, maxM: Double): List<HorizonStep> {
        val steps = mutableListOf(HorizonStep(from.segment, from.forward, -from.offsetM))
        val visited = hashSetOf(from.segment.id)
        while (steps.last().endM < maxM) {
            val last = steps.last()
            val (segment, forward) = continuation(network, last) ?: break
            if (!visited.add(segment.id)) break
            steps += HorizonStep(segment, forward, last.endM)
        }
        return steps
    }

    /**
     * Shortest driving distance from the car to the start of every directed segment reachable within
     * [maxM], all branches included. Key: segment id and direction.
     */
    fun reachable(network: RoadNetwork, from: RoadCandidate, maxM: Double): Map<Pair<Long, Boolean>, HorizonStep> =
        Search(network, from, maxM).through(maxM)

    /** One Dijkstra search per fix. Stop at the requested range and resume for a farther camera. */
    internal class Search(private val network: RoadNetwork, from: RoadCandidate, private val maxM: Double) {
        private val best = HashMap<Pair<Long, Boolean>, HorizonStep>()
        private val queue = MinHeap<HorizonStep>(compareBy { it.startM })

        init {
            queue += HorizonStep(from.segment, from.forward, -from.offsetM)
        }

        /** The returned map grows with the search. Steps already reached never change. */
        fun through(distanceM: Double): Map<Pair<Long, Boolean>, HorizonStep> {
            while (queue.isNotEmpty() && queue.peek().startM <= distanceM) {
                val step = queue.poll()
                val key = step.segment.id to step.forward
                if (key in best) continue
                best[key] = step
                if (step.endM > maxM) continue
                for ((segment, forward) in network.departuresFrom(exitNode(step))) {
                    if (segment.id == step.segment.id) continue
                    if ((segment.id to forward) !in best) queue += HorizonStep(segment, forward, step.endM)
                }
            }
            return best
        }
    }

    /** Distance along [steps] to [snap], or null when the radar is not on them or already behind. */
    fun distanceTo(steps: Iterable<HorizonStep>, snap: RadarOnRoad): Double? = steps
        .firstOrNull { it.segment.id == snap.segment.id && it.forward == snap.forward }
        ?.let { it.startM + snap.offsetM }
        ?.takeIf { it >= 0 }

    /** First limit along [path] that differs from the current one, within [maxM]. */
    fun nextLimit(path: List<HorizonStep>, maxM: Double, effective: (Int) -> Int = { it }): LimitAhead? {
        val current = path.firstOrNull()?.limitKmh?.let(effective)
        var reliable = true
        for (i in 1 until path.size) {
            val step = path[i]
            if (step.startM > maxM) return null
            if (step.limitKmh == null || !step.segment.limitSource.reliable) reliable = false
            val limit = step.limitKmh?.let(effective) ?: continue
            if (limit != current) return LimitAhead(step.startM, limit, reliable)
        }
        return null
    }

    /** Geometry of [path] from the car onwards, [maxM] meters long at most, in travel order. */
    fun polyline(path: List<HorizonStep>, maxM: Double): List<LatLon> {
        val out = mutableListOf<LatLon>()
        for (step in path) {
            if (step.startM > maxM) break
            val pts = if (step.forward) step.segment.points else step.segment.points.reversed()
            var along = step.startM
            for ((a, b) in pts.zipWithNext()) {
                val len = Geo.distanceM(a, b)
                val end = along + len
                if (end > 0 && along < maxM) {
                    if (out.isEmpty()) out += lerp(a, b, ((0 - along) / len).coerceIn(0.0, 1.0))
                    out += lerp(a, b, ((maxM - along) / len).coerceIn(0.0, 1.0))
                }
                along = end
            }
        }
        return out
    }

    /** Point [d] meters ahead along [path] and the travel bearing there; null off the path or behind the car. */
    fun pointAt(path: List<HorizonStep>, d: Double): Pair<LatLon, Double>? {
        if (d < 0) return null
        val step = path.firstOrNull { d >= it.startM && d <= it.endM } ?: return null
        val pts = if (step.forward) step.segment.points else step.segment.points.reversed()
        var along = step.startM
        for ((a, b) in pts.zipWithNext()) {
            val len = Geo.distanceM(a, b)
            if (along + len >= d) return lerp(a, b, if (len > 0) (d - along) / len else 0.0) to Geo.bearingDeg(a, b)
            along += len
        }
        return pts.last() to Geo.bearingDeg(pts[pts.size - 2], pts.last())
    }

    private fun lerp(a: LatLon, b: LatLon, t: Double) = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)

    private fun exitNode(s: HorizonStep) = if (s.forward) s.segment.toNode else s.segment.fromNode

    /** Obvious way on after [last], or null at a fork without one (also used by [FieldAudit] to drive like people do). */
    internal fun continuation(network: RoadNetwork, last: HorizonStep): Pair<RoadSegment, Boolean>? {
        val options = network.departuresFrom(exitNode(last)).filter { it.first.id != last.segment.id }
        if (options.size <= 1) return options.firstOrNull()
        val current = last.segment
        val turn = { o: Pair<RoadSegment, Boolean> -> Geo.headingDiffDeg(exitBearing(last), entryBearing(o)) }
        val named = options.filter { current.name != null && it.first.name == current.name }
        if (named.size == 1) return named.single()
        val pool = named.ifEmpty { options.filter { it.first.roadClass == current.roadClass } }
        if (pool.size == 1) return pool.single().takeIf { turn(it) <= MAX_SINGLE_TURN_DEG }
        val ranked = pool.ifEmpty { options }.sortedBy(turn)
        val first = turn(ranked[0])
        return ranked[0].takeIf { first <= MAX_STRAIGHT_DEG && turn(ranked[1]) - first >= MIN_TURN_GAP_DEG }
    }

    private fun exitBearing(s: HorizonStep): Double {
        val p = s.segment.points
        return if (s.forward) Geo.bearingDeg(p[p.size - 2], p.last()) else Geo.bearingDeg(p[1], p[0])
    }

    private fun entryBearing(o: Pair<RoadSegment, Boolean>): Double {
        val p = o.first.points
        return if (o.second) Geo.bearingDeg(p[0], p[1]) else Geo.bearingDeg(p.last(), p[p.size - 2])
    }

    /** Turn accepted when only one option keeps the road class. */
    private const val MAX_SINGLE_TURN_DEG = 60.0

    /** Straightest option must be this straight and lead the next one by this much. */
    private const val MAX_STRAIGHT_DEG = 45.0
    private const val MIN_TURN_GAP_DEG = 30.0
}
