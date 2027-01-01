package zenith.core

/**
 * How a speed limit was obtained, from most to least trustworthy. [AREA]: no tag at all, French
 * default of the place. AREA and INFERRED may be displayed but cannot establish a radar limit.
 */
enum class LimitSource {
    EXPLICIT, IMPLICIT, INFERRED, AREA;

    val reliable: Boolean get() = this == EXPLICIT || this == IMPLICIT
}

/** Markers on the road, in tile order. A marker without [spoken] is for music only. */
enum class HazardKind(val label: String, val spoken: String?) {
    LEVEL_CROSSING("Passage à niveau", "Passage à niveau"),
    CURVE("Virage dangereux", "Virage dangereux"),
    CHILDREN("Enfants", "Attention, enfants"),
    TOLL_BOOTH("Péage", null),
}

/**
 * What a driver arriving at a junction meets there, for the driving-test practice ([PracticeWatch]),
 * from the tile's "junctions" (indices match build_roads.py). [PRIORITY_RIGHT]: roads of the same
 * importance with nothing mapped, one can come from the right; [PLAIN]: a smaller road coming onto
 * a bigger one with no sign mapped.
 */
enum class JunctionKind(val label: String) {
    STOP("Stop"),
    GIVE_WAY("Cédez le passage"),
    SIGNALS("Feux"),
    ROUNDABOUT("Rond-point"),
    PRIORITY_RIGHT("Priorité à droite"),
    PLAIN("Carrefour"),
}

/** A junction at one end of a segment: its last point for a driver travelling forward ([atEnd]), else its first for one travelling backward. */
data class RoadJunction(val kind: JunctionKind, val atEnd: Boolean) {
    fun applies(forward: Boolean): Boolean = atEnd == forward
}

/**
 * A danger on a segment, [offsetM] from its start (forward travel). [direction]: 0 both ways, 1
 * only travelling forward, 2 only backward (a sign facing one way).
 */
data class RoadHazard(val kind: HazardKind, val offsetM: Double, val direction: Int = 0) {
    fun applies(forward: Boolean): Boolean = direction == 0 || (direction == 1) == forward
}

/** A road piece between two graph nodes. Forward = from [fromNode] to [toNode]. */
data class RoadSegment(
    val id: Long,
    val fromNode: Long,
    val toNode: Long,
    val points: List<LatLon>,
    val oneway: Boolean = false,
    val maxspeedForward: Int? = null,
    val maxspeedBackward: Int? = null,
    val limitSource: LimitSource = LimitSource.EXPLICIT,
    /** OSM highway class (motorway, motorway_link, primary…), used to prefer staying on the same road. */
    val roadClass: String? = null,
    /** Road reference or name ("A 7", "Rue de la Paix"). */
    val name: String? = null,
    /** Dangers on this piece of road (level crossing, dangerous bend…), from the tile's "hazards". */
    val hazards: List<RoadHazard> = emptyList(),
    /** When the private radar cars usually drive this piece of road ([PatrolSlots]); 0: never seen there. */
    val patrolSlots: Int = 0,
    /** What a driver meets at its ends (driving-test practice), from the tile's "junctions". */
    val junctions: List<RoadJunction> = emptyList(),
    /** Under a tunnel or a gallery, where the GPS goes quiet, from the tile's "tunnels". */
    val tunnel: Boolean = false,
) {
    init {
        require(points.size >= 2) { "segment $id needs at least 2 points" }
    }

    val lengthM: Double = (points as? PointList)?.knownLengthM ?: run {
        var sum = 0.0
        for (i in 1 until points.size) sum += Geo.distanceM(points[i - 1], points[i])
        sum
    }

    /** Limit for travel in that direction; a one-way road's single limit holds whichever way it is stored. */
    fun limitKmh(forward: Boolean): Int? = when {
        oneway -> maxspeedForward ?: maxspeedBackward
        forward -> maxspeedForward
        else -> maxspeedBackward
    }
}

/** A segment travelled in a given direction, with the vehicle projected onto it. */
data class RoadCandidate(
    val segment: RoadSegment,
    val forward: Boolean,
    /** Distance from the start of travel on this segment to the projected point, meters. */
    val offsetM: Double,
    /** Distance from the fix to the projected point, meters. */
    val distanceM: Double,
    /** Travel direction at the projected point, degrees. */
    val bearingDeg: Double,
    val point: LatLon,
) {
    val entryNode: Long get() = if (forward) segment.fromNode else segment.toNode
    val exitNode: Long get() = if (forward) segment.toNode else segment.fromNode
    val remainingM: Double get() = segment.lengthM - offsetM
    val limitKmh: Int? get() = segment.limitKmh(forward)
}

class RoadNetwork(segments: Collection<RoadSegment>) {
    private val index = GridIndex<RoadSegment>()
    val segments: List<RoadSegment> = segments.toList()

    /**
     * Segments by node, as two arrays sorted by node (a hash map of lists took about 130 bytes a
     * node: tens of megabytes for a city): [nodeKeys] the node of each end, [nodeSegs] its segment,
     * in the order the segments were given.
     */
    private val nodeKeys: LongArray
    private val nodeSegs: IntArray

    init {
        for (s in this.segments) index.insert(BBox.of(s.points), s)
        val n = this.segments.size * 2
        val keys = LongArray(n)
        for ((k, s) in this.segments.withIndex()) {
            keys[2 * k] = s.fromNode
            keys[2 * k + 1] = s.toNode
        }
        val order = IntArray(n) { it }
        sortStable(order, keys)
        nodeKeys = LongArray(n) { keys[order[it]] }
        nodeSegs = IntArray(n) { order[it] / 2 }
    }

    /** Segments touching [node]. */
    fun segmentsAt(node: Long): List<RoadSegment> {
        var lo = 0
        var hi = nodeKeys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (nodeKeys[mid] < node) lo = mid + 1 else hi = mid
        }
        if (lo == nodeKeys.size || nodeKeys[lo] != node) return emptyList()
        val out = ArrayList<RoadSegment>(4)
        var i = lo
        while (i < nodeKeys.size && nodeKeys[i] == node) out += segments[nodeSegs[i++]]
        return out
    }

    /** Directed segments leaving [node] that may legally be driven. */
    fun departuresFrom(node: Long): List<Pair<RoadSegment, Boolean>> = segmentsAt(node).mapNotNull { s ->
        when {
            s.fromNode == node -> s to true
            s.toNode == node && !s.oneway -> s to false
            else -> null
        }
    }

    /** Every segment that may pass within [radiusM] of [p], and some a little further. */
    fun around(p: LatLon, radiusM: Double, accept: ((RoadSegment) -> Boolean)? = null): Collection<RoadSegment> =
        index.query(BBox.around(p, radiusM), accept)

    /**
     * The roads within about [radiusM] of [p] that the radar cars keep driving at [epochMs]
     * ([PatrolSlots]), for the map: the driver sees such a stretch before entering it.
     */
    fun patrolled(p: LatLon, radiusM: Double, epochMs: Long): List<RoadSegment> =
        index.query(BBox.around(p, radiusM)).filter { PatrolSlots.hot(it.patrolSlots, epochMs) }.distinctBy { it.id }

    /** Every drivable direction of every segment within [radiusM] of [p]. */
    fun candidates(p: LatLon, radiusM: Double): List<RoadCandidate> {
        val frame = LocalFrame(p)
        val out = mutableListOf<RoadCandidate>()
        for (s in index.query(BBox.around(p, radiusM))) {
            val proj = s.project(frame) ?: continue
            if (proj.distance > radiusM) continue
            out += RoadCandidate(s, true, proj.offset, proj.distance, proj.bearing, proj.point)
            if (!s.oneway) {
                out += RoadCandidate(s, false, s.lengthM - proj.offset, proj.distance, Geo.normalizeDeg(proj.bearing + 180), proj.point)
            }
        }
        return out
    }
}

/** The location along the segment, the lateral error, the road heading and the projected point. */
internal class RoadProjection(val offset: Double, val distance: Double, val bearing: Double, val point: LatLon)

/** Closest point to the frame origin, shared by live fixes and point hazards in a tile. */
internal fun RoadSegment.project(frame: LocalFrame): RoadProjection? {
    var best: RoadProjection? = null
    var along = 0.0
    var a = frame.toXY(points.first())
    for (i in 1 until points.size) {
        val b = frame.toXY(points[i])
        val ab = b - a
        val len2 = ab.dot(ab)
        if (len2 > 0) {
            val len = kotlin.math.sqrt(len2)
            val t = (-a.dot(ab) / len2).coerceIn(0.0, 1.0)
            val q = a + ab * t
            val d = q.length()
            if (best == null || d < best.distance) {
                best = RoadProjection(along + t * len, d, ab.headingDeg(), frame.toLatLon(q))
            }
            along += len
        }
        a = b
    }
    // Planar lengths differ slightly from haversine lengths; rescale offsets to the latter.
    return best?.let { RoadProjection(it.offset * lengthM / along, it.distance, it.bearing, it.point) }
}

/** Sorts the positions [order] by [keys], equal keys kept in their order (merge sort, no boxing). */
private fun sortStable(order: IntArray, keys: LongArray) {
    var src = order
    var dst = IntArray(order.size)
    var width = 1
    while (width < order.size) {
        var lo = 0
        while (lo < order.size) {
            val mid = minOf(lo + width, order.size)
            val hi = minOf(lo + 2 * width, order.size)
            var a = lo
            var b = mid
            var k = lo
            while (a < mid && b < hi) dst[k++] = if (keys[src[b]] < keys[src[a]]) src[b++] else src[a++]
            while (a < mid) dst[k++] = src[a++]
            while (b < hi) dst[k++] = src[b++]
            lo = hi
        }
        val t = src
        src = dst
        dst = t
        width *= 2
    }
    if (src !== order) src.copyInto(order)
}
