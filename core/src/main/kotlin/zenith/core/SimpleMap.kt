package zenith.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Zenith's own map, drawn from the road tiles of the alerts: on the slowest devices ([Fluidity.simpleMap])
 * and where the online map has nothing to show ([MapSight]). The roads round the car, a view tilted
 * and turned the way it goes, no names nor buildings. Here, what does not depend on the screen: which
 * roads ([RoadSketch]), where one looks from ([SimpleCamera]) and where each point falls
 * ([MapProjection]).
 */
enum class RoadWeight {
    MINOR, MAJOR, MOTORWAY;

    companion object {
        fun of(roadClass: String?): RoadWeight = when (roadClass) {
            "motorway", "trunk", "motorway_link", "trunk_link" -> MOTORWAY
            "primary", "secondary", "tertiary", "primary_link", "secondary_link", "tertiary_link" -> MAJOR
            else -> MINOR
        }
    }
}

/**
 * The roads round [origin] as short straight pieces, in meters from it (x east, y north):
 * x0, y0, x1, y1 for each. Small streets up to [minorM], nearer in the middle of a large city so that
 * no frame has more than [MINOR_PIECES] of them to draw; larger roads up to [MAJOR_M].
 */
class RoadSketch private constructor(val origin: LatLon, val minorM: Double, private val pieces: List<FloatArray>) {
    fun pieces(weight: RoadWeight): FloatArray = pieces[weight.ordinal]

    /** Only the drawing uses the shortcut. Matching and alerts always see the original geometry. */
    class Choice(val roads: List<RoadSegment>, val minorM: Double, private val essential: Boolean) {
        fun points(road: RoadSegment): List<LatLon> = if (essential && road.straightForMap) {
            listOf(road.points.first(), road.points.last())
        } else road.points
    }

    companion object {
        const val MINOR_M = 700.0
        const val MAJOR_M = 1_800.0
        const val MINOR_PIECES = 2_500
        const val ESSENTIAL_MINOR_M = 350.0
        const val ESSENTIAL_MINOR_PIECES = 700

        /** The view moves on by less than this before the roads are looked up again. */
        const val MOVE_M = 120.0

        /** Pieces shorter than this would not show. */
        private const val SHORTEST_M = 4.0

        private val RoadSegment.straightForMap: Boolean get() = (points as? PointList)?.straightForMap == true

        fun choose(network: RoadNetwork, p: LatLon, essential: Boolean = false): Choice {
            val frame = LocalFrame(p)
            val radius = if (essential) ESSENTIAL_MINOR_M else MINOR_M
            val budget = if (essential) ESSENTIAL_MINOR_PIECES else MINOR_PIECES
            // Filter before hashing each segment with all its points, especially in the outer ring.
            val large = network.around(p, MAJOR_M) { RoadWeight.of(it.roadClass) != RoadWeight.MINOR }
            val near = network.around(p, radius) { RoadWeight.of(it.roadClass) == RoadWeight.MINOR }
            fun cost(s: RoadSegment) = if (essential && s.straightForMap) 1 else s.points.size - 1
            if (!essential && near.sumOf(::cost) <= budget) return Choice(near + large, radius, essential)
            // Grid cells can be wider than the whole Essential view. A long street may cross it
            // without any of its vertices being inside.
            val byDistance = near.mapNotNull { road ->
                val d = distance(frame, road.points)
                if (essential && d > radius) null else road to d
            }
            if (byDistance.sumOf { cost(it.first) } <= budget) return Choice(byDistance.map { it.first } + large, radius, essential)
            val kept = ArrayList<RoadSegment>()
            var left = budget
            var reach = radius
            for ((s, distance) in byDistance.sortedBy { it.second }) {
                left -= cost(s)
                if (left < 0) {
                    reach = distance
                    break
                }
                kept += s
            }
            return Choice(kept + large, reach.coerceIn(MIN_REACH_M, radius), essential)
        }

        private fun distance(frame: LocalFrame, points: List<LatLon>): Double {
            var a = frame.toXY(points.first())
            var best = a.dot(a)
            for (i in 1 until points.size) {
                val b = frame.toXY(points[i])
                val v = b - a
                val size = v.dot(v)
                if (size > 0) {
                    val q = a + v * (-a.dot(v) / size).coerceIn(0.0, 1.0)
                    best = minOf(best, q.dot(q))
                }
                a = b
            }
            return kotlin.math.sqrt(best)
        }

        fun of(network: RoadNetwork, p: LatLon, essential: Boolean = false): RoadSketch {
            val choice = choose(network, p, essential)
            val frame = LocalFrame(p)
            val byWeight = choice.roads.groupBy { RoadWeight.of(it.roadClass) }
            return RoadSketch(p, choice.minorM, RoadWeight.entries.map { w -> flat(frame, byWeight[w].orEmpty().map(choice::points)) })
        }

        /** [lines] in meters from [origin], as pieces. */
        fun pieces(origin: LatLon, lines: List<List<LatLon>>): FloatArray = flat(LocalFrame(origin), lines)

        private const val MIN_REACH_M = 200.0

        private fun flat(frame: LocalFrame, lines: List<List<LatLon>>): FloatArray {
            var out = FloatArray(1024)
            var n = 0
            for (line in lines) {
                if (line.size < 2) continue
                var from = frame.toXY(line[0])
                for (i in 1 until line.size) {
                    val to = frame.toXY(line[i])
                    if (i < line.size - 1 && (to - from).length() < SHORTEST_M) continue
                    if (n + 4 > out.size) out = out.copyOf(out.size * 2)
                    out[n++] = from.x.toFloat()
                    out[n++] = from.y.toFloat()
                    out[n++] = to.x.toFloat()
                    out[n++] = to.y.toFloat()
                    from = to
                }
            }
            return out.copyOf(n)
        }
    }
}

/** Where the simple map is seen from, for one frame. */
data class SimplePose(
    /** The car, at its place on the screen. */
    val center: LatLon,
    /** Up on the screen, degrees clockwise from north. */
    val headingDeg: Double,
    /** Ground seen ahead of the car, up to the top of the map. */
    val rangeM: Double,
)

/**
 * The simple map's camera: the car carried on along its road between two fixes ([Glide]), the heading
 * and the view eased as on the full map (the view widens with the speed, and to frame the next radar).
 * [small]: the small window's view, closer. Times on one clock that only goes forward.
 */
class SimpleCamera(private val small: Boolean = false) {
    private val glide = Glide()
    private var last: DriveSnapshot? = null
    private var heading: Double? = null
    private var range: Double? = null
    private var lastMs = 0L

    fun follow(s: DriveSnapshot, nowMs: Long) {
        // The same fix again (an alert ignored): the car has moved on since.
        if (s.timeMs != last?.timeMs) glide.fix(s, nowMs)
        last = s
    }

    /** No fix yet: the phone's last known position. */
    fun place(p: LatLon, nowMs: Long) {
        if (last == null) glide.fix(p, null, null, emptyList(), nowMs)
    }

    /** Null before any position. */
    fun at(nowMs: Long): SimplePose? {
        val car = glide.at(nowMs) ?: return null
        val dtMs = if (lastMs == 0L) 0L else (nowMs - lastMs).coerceIn(0L, 200L)
        val fresh = lastMs == 0L || nowMs - lastMs > ASLEEP_MS
        lastMs = nowMs
        val kmh = (last?.speedKmh ?: 0).toDouble()
        val wanted = car.headingDeg ?: heading ?: 0.0
        val before = heading
        // Slower in town, where the GPS heading wanders at low speed.
        val turnMs = 250.0 + 450.0 * (1 - ((kmh - 15) / 35).coerceIn(0.0, 1.0))
        val turned = if (fresh || before == null) wanted else {
            var d = wanted - before
            if (d > 180) d -= 360
            if (d < -180) d += 360
            if (abs(d) < 0.05) Geo.normalizeDeg(wanted) else Geo.normalizeDeg(before + d * (1 - exp(-dtMs / turnMs)))
        }
        heading = turned
        val target = wantedRange(last, small)
        val seen = range
        val r = if (fresh || seen == null || abs(target - seen) < 0.5) target else seen + (target - seen) * (1 - exp(-dtMs / 900.0))
        range = r
        return SimplePose(car.position, turned, r)
    }

    companion object {
        private const val ASLEEP_MS = 3_000L

        /** Ground to show ahead for this speed, further to frame the radar announced or the next one on the road, [framedM] away. */
        fun wantedRange(speedKmh: Int?, framedM: Double?, small: Boolean): Double {
            val k = (((speedKmh ?: 0) - 30) / 100.0).coerceIn(0.0, 1.0)
            val bySpeed = if (small) 260 + 440 * k else 380 + 820 * k
            if (framedM == null || framedM !in 50.0..4_000.0) return bySpeed
            return max(bySpeed, minOf(framedM * 1.25, if (small) 1_200.0 else 1_700.0))
        }

        fun wantedRange(s: DriveSnapshot?, small: Boolean): Double =
            wantedRange(s?.speedKmh, s?.alerts?.firstOrNull()?.distanceM ?: s?.upcoming?.takeIf { it.roadName != null }?.distanceM, small)
    }
}

/**
 * Ground seen from behind and above the car, on a view [width] by [height]: a perspective that keeps
 * straight lines straight. The car at [carX], [carY] of the view, the end of [SimplePose.rangeM] at
 * [top] from its upper edge. [origin]: the point the pieces are measured from.
 */
class MapProjection(
    origin: LatLon,
    pose: SimplePose,
    private val width: Double,
    private val height: Double,
    carX: Double,
    carY: Double,
    top: Double,
) {
    private val frame = LocalFrame(origin)
    private val car = frame.toXY(pose.center)
    private val sinH = sin(rad(pose.headingDeg))
    private val cosH = cos(rad(pose.headingDeg))

    /** Depth of the perspective, meters. */
    private val depth = pose.rangeM * 1.4

    /** Nothing further behind than this is drawn (it would blow up), meters. */
    private val near = -0.6 * depth
    val x = width * carX
    val y = height * carY

    /** Pixels per meter at the car. */
    private val k = max(y - top, 1.0) * (1 + pose.rangeM / depth) / (pose.rangeM * SQUASH)

    /** Where the ground [aheadM] ahead of the car falls, from the top of the view. */
    fun yAhead(aheadM: Double): Double = y - aheadM * k * SQUASH / (1 + aheadM / depth)

    /** Size of things at a point against those at the car: smaller ahead, larger behind. */
    class Spot(val x: Double, val y: Double, val scale: Double)

    /** Where [p] falls; null too far behind. */
    fun spot(p: LatLon): Spot? {
        val m = frame.toXY(p)
        val e = m.x - car.x
        val n = m.y - car.y
        val ahead = e * sinH + n * cosH
        if (ahead <= near * 0.8) return null
        val s = 1 / (1 + ahead / depth)
        return Spot(x + (e * cosH - n * sinH) * k * s, y - ahead * k * SQUASH * s, s)
    }

    /**
     * [pieces] ([RoadSketch]) in pixels of the view into [out], at least as long: those off the view are
     * left out, those going too far behind are cut. Returns how many numbers were written.
     */
    fun project(pieces: FloatArray, out: FloatArray): Int {
        var n = 0
        var i = 0
        while (i + 3 < pieces.size) {
            val e0 = pieces[i] - car.x
            val n0 = pieces[i + 1] - car.y
            val e1 = pieces[i + 2] - car.x
            val n1 = pieces[i + 3] - car.y
            i += 4
            var ax = e0 * cosH - n0 * sinH
            var ay = e0 * sinH + n0 * cosH
            var bx = e1 * cosH - n1 * sinH
            var by = e1 * sinH + n1 * cosH
            if (ay < near && by < near) continue
            if (ay < near) {
                ax += (bx - ax) * (near - ay) / (by - ay)
                ay = near
            } else if (by < near) {
                bx += (ax - bx) * (near - by) / (ay - by)
                by = near
            }
            val sa = k / (1 + ay / depth)
            val sb = k / (1 + by / depth)
            val x0 = x + ax * sa
            val x1 = x + bx * sb
            if ((x0 < -MARGIN && x1 < -MARGIN) || (x0 > width + MARGIN && x1 > width + MARGIN)) continue
            val y0 = y - ay * SQUASH * sa
            val y1 = y - by * SQUASH * sb
            if ((y0 < -MARGIN && y1 < -MARGIN) || (y0 > height + MARGIN && y1 > height + MARGIN)) continue
            out[n++] = x0.toFloat()
            out[n++] = y0.toFloat()
            out[n++] = x1.toFloat()
            out[n++] = y1.toFloat()
        }
        return n
    }

    companion object {
        /** Vertical squash of the ground, as seen from about 40°. */
        const val SQUASH = 0.78
        private const val MARGIN = 40.0
    }
}
