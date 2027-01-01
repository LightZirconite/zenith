package zenith.core

/** A scripted drive: real road network, made-up radars and zones, and the GPS fixes of the drive. */
data class DemoScenario(
    val network: RoadNetwork,
    val radars: List<Radar>,
    val fixes: List<GpsFix>,
    val zones: List<ControlZone> = emptyList(),
)

/**
 * Hidden demo: about three and a half minutes on the real D 107 (Corsica, OSM tile bundled in
 * core). The driver first speeds past a radar (warning, brake, danger beeps, "too fast"), passes a
 * second one at the limit, enters a control itinerary, hears of a dangerous bend, then of a stretch
 * the private radar cars keep driving, slows for the 50 village shown ahead, then drives a section
 * whose start camera is unknown (placed on the road from the end and its length).
 * Made-up junctions on the way are felt in the driving-test practice's demo ([PracticeWatch]).
 * Fixes go through the normal [DrivingSession].
 */
object DemoDrive {
    const val TILE = "/demo/roads_85_19.json"
    private const val ROAD = "D 107"
    private const val LENGTH_M = 4_150.0
    private const val FIRST_RADAR_M = 900.0
    private const val SECOND_AFTER_M = 900.0
    private const val ZONE_FROM_M = 1_900.0
    private const val ZONE_TO_M = 3_600.0
    private const val SECTION_END_M = 3_950.0
    private const val SECTION_LENGTH_M = 800.0
    /** A dangerous bend in the control itinerary, before the village (announced above 50 km/h). */
    private const val BEND_M = 2_250.0
    /** A simulated toll booth between the bend and the village, for the music dip only. */
    private const val BOOTH_M = 2_580.0
    /** The pieces of road that start in here are driven by the private radar cars, at any time. */
    private const val PATROL_FROM_M = 2_100.0
    private const val PATROL_TO_M = 2_500.0
    /**
     * For the practice's demo, on three real junctions of the D 107 (their kinds made up, as the
     * radars): before the bend, then a priority to the right and a roundabout in the village.
     */
    private val JUNCTIONS = listOf(2_100.0 to JunctionKind.PLAIN, 3_000.0 to JunctionKind.PRIORITY_RIGHT, 3_350.0 to JunctionKind.ROUNDABOUT)
    private const val OVER_KMH = 18
    private const val ACCEL_MPS2 = 1.5
    private const val BRAKE_MPS2 = 2.0
    private const val DEFAULT_KMH = 70

    fun scenario(tileText: String): DemoScenario {
        val raw = RoadNetwork(RoadTiles.parse(tileText))
        val road = raw.segments.filter { it.name == ROAD }
        val start = road.firstOrNull { s -> raw.segmentsAt(s.fromNode).none { it.id != s.id && it.name == ROAD } }
            ?: error("no end of $ROAD in the demo tile")
        val from = raw.candidates(start.points.first(), 5.0).firstOrNull { it.segment.id == start.id && it.forward }
            ?: error("no start candidate on $ROAD")
        val path = RoadHorizon.mostProbablePath(raw, from, LENGTH_M).takeWhile { it.segment.name == ROAD }
        val line = Polyline(RoadHorizon.polyline(path, LENGTH_M))

        // Parts of the D 107 have no limit tag: the demo gives them the last known one, so the sign shows.
        var last: Int? = null
        val limits = path.associate { step -> step.segment.id to (step.limitKmh ?: last ?: DEFAULT_KMH).also { last = it } }
        val markers = listOf(BEND_M to HazardKind.CURVE, BOOTH_M to HazardKind.TOLL_BOOTH).map { (at, kind) ->
            val step = path.last { it.startM <= at }
            val offset = at - step.startM
            step.segment.id to RoadHazard(kind, if (step.forward) offset else step.segment.lengthM - offset,
                direction = if (step.forward) 1 else 2)
        }.groupBy({ it.first }, { it.second })
        val patrolled = path.filter { it.startM >= PATROL_FROM_M && it.startM < PATROL_TO_M }.map { it.segment.id }.toSet()
        // Each at the end of the piece of road ending nearest its distance, for the drive's direction.
        val junctions = JUNCTIONS.mapNotNull { (atM, kind) ->
            path.filter { it.endM < LENGTH_M - 100 }.minByOrNull { kotlin.math.abs(it.endM - atM) }
                ?.let { it.segment.id to RoadJunction(kind, atEnd = it.forward) }
        }.groupBy({ it.first }, { it.second })
        val network = RoadNetwork(
            raw.segments.map { seg ->
                val fill = limits[seg.id]?.takeIf { seg.maxspeedForward == null && seg.maxspeedBackward == null }
                var out = if (fill == null) seg else seg.copy(maxspeedForward = fill, maxspeedBackward = fill, limitSource = LimitSource.EXPLICIT)
                markers[seg.id]?.let { out = out.copy(hazards = it.sortedBy { h -> h.offsetM }) }
                if (seg.id in patrolled) out = out.copy(patrolSlots = PatrolSlots.ALWAYS)
                junctions[seg.id]?.let { out = out.copy(junctions = it) }
                out
            },
        )
        fun limitAt(d: Double): Int = limits[path.lastOrNull { it.startM <= d }?.segment?.id] ?: DEFAULT_KMH

        val secondM = (FIRST_RADAR_M + SECOND_AFTER_M).coerceAtMost(line.lengthM - 150)
        val endM = SECTION_END_M.coerceAtMost(line.lengthM - 100)
        val radars = listOf(
            Radar("demo-1", line.pointAt(FIRST_RADAR_M), RadarType.FIXED, limitAt(FIRST_RADAR_M), line.bearingAt(FIRST_RADAR_M)),
            Radar("demo-2", line.pointAt(secondM), RadarType.FIXED, limitAt(secondM), line.bearingAt(secondM)),
            // Section end only, with its length: the app places the start on the road.
            Radar("demo-3", line.pointAt(endM), RadarType.SECTION_END, limitAt(endM), line.bearingAt(endM), sectionLengthM = SECTION_LENGTH_M),
        )
        val zoneTo = ZONE_TO_M.coerceAtMost(line.lengthM)
        val zone = ControlZone("demo-zone", generateSequence(ZONE_FROM_M) { it + 25.0 }.takeWhile { it <= zoneTo }.map(line::pointAt).toList())

        val fixes = mutableListOf<GpsFix>()
        var s = 0.0
        var v = 40 / 3.6
        var t = 0L
        while (s < line.lengthM - 50) {
            // Too fast until just past the first radar, then a careful driver anticipating 300 m ahead.
            val targetKmh = if (s < FIRST_RADAR_M + 150) limitAt(s) + OVER_KMH else minOf(limitAt(s), limitAt(s + 300)) - 2
            v += (targetKmh / 3.6 - v).coerceIn(-BRAKE_MPS2, ACCEL_MPS2)
            fixes += GpsFix(t * 1_000, line.pointAt(s), accuracyM = 4.0, speedMps = v, bearingDeg = line.bearingAt(s))
            s += v
            t++
        }
        return DemoScenario(network, radars, fixes, listOf(zone))
    }
}
