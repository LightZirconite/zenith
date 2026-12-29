package zenith.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.floor

/**
 * Everything radars.json holds. [generatedMs]: when the pipeline built it (null in a pack without a
 * readable date): how old the radars really are, whenever the file was downloaded.
 */
data class RadarData(val radars: List<Radar>, val zones: List<ControlZone>, val generatedMs: Long? = null)

/** radars.json built by pipeline/build_radars.py. */
object RadarPack {
    fun parse(text: String): List<Radar> = parseAll(text).radars

    /** Radars and control zones ("zones": flat [lat, lon, ...] polylines; absent from older packs). */
    fun parseAll(text: String): RadarData {
        val root = Json.parseToJsonElement(text).jsonObject
        val zones = (root["zones"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val flat = (o["pts"] as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null }
            if (flat == null || flat.size < 4 || flat.size % 2 != 0) return@mapNotNull null
            ControlZone(o.str("id") ?: return@mapNotNull null, flat.chunked(2) { LatLon(it[0], it[1]) })
        }
        return RadarData(radars(root), zones, root.str("generated")?.let(Gpx::epochMs))
    }

    private fun radars(root: JsonObject): List<Radar> =
        root.getValue("radars").jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            val type = runCatching { RadarType.valueOf(o.str("type") ?: "") }.getOrNull() ?: return@mapNotNull null
            Radar(
                id = o.str("id") ?: return@mapNotNull null,
                position = LatLon(o.num("lat") ?: return@mapNotNull null, o.num("lon") ?: return@mapNotNull null),
                type = type,
                limitKmh = o.num("limit")?.toInt(),
                directionDeg = o.num("dir"),
                sectionLengthM = o.num("len"),
                // Report time (epoch seconds), only meaningful for mobile radars.
                reportedAtMs = o.num("at")?.takeIf { type.mobile }?.let { (it * 1000).toLong() },
                towardDeg = o.num("toward"),
                axisDeg = o.num("axis"),
            )
        }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
}

/** 0.5° road tiles built by pipeline/build_roads.py: roads_<i>_<j>.json.gz, i = floor(lat * 2). */
object RoadTiles {
    const val PER_DEG = 2
    internal val CLASSES = listOf(
        "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
        "living_street", "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link",
    )
    private val SOURCES = listOf(LimitSource.EXPLICIT, LimitSource.IMPLICIT, LimitSource.INFERRED, LimitSource.AREA)

    data class Key(val i: Int, val j: Int) {
        val fileName: String get() = "roads_${i}_$j.json.gz"
    }

    fun keyOf(p: LatLon) = Key(floor(p.lat * PER_DEG).toInt(), floor(p.lon * PER_DEG).toInt())

    /** Tiles covering a [marginM] box around [p], so the next tile is ready before the edge. */
    fun keysAround(p: LatLon, marginM: Double): Set<Key> {
        val box = BBox.around(p, marginM)
        return buildSet {
            for (i in floor(box.minLat * PER_DEG).toInt()..floor(box.maxLat * PER_DEG).toInt()) {
                for (j in floor(box.minLon * PER_DEG).toInt()..floor(box.maxLon * PER_DEG).toInt()) add(Key(i, j))
            }
        }
    }

    /**
     * Tiles the car is heading for, beyond those around it ([keysAround]): up to [AHEAD_M] away, within
     * [AHEAD_SPREAD_DEG] of its heading. Put on the phone in advance, so that an area without network
     * further on finds its roads there already.
     */
    fun keysAhead(p: LatLon, headingDeg: Double): Set<Key> {
        val frame = LocalFrame(p)
        return buildSet {
            for (turn in listOf(0.0, -AHEAD_SPREAD_DEG, AHEAD_SPREAD_DEG)) {
                val way = Vec2.fromHeading(headingDeg + turn)
                var d = AHEAD_STEP_M
                while (d <= AHEAD_M) {
                    add(keyOf(frame.toLatLon(way * d)))
                    d += AHEAD_STEP_M
                }
            }
        }
    }

    private const val AHEAD_M = 40_000.0
    private const val AHEAD_STEP_M = 5_000.0
    private const val AHEAD_SPREAD_DEG = 25.0

    /** Segment rows: [id, from, to, oneway, fwd, bwd, src, class, name, [lat, lon, ...]]. */
    fun parse(text: String): List<RoadSegment> = parse(charSourceOf(text))

    /** The same, read as it streams in (a gzip reader on Android): the tile is never held whole as text. */
    fun parse(source: CharSource): List<RoadSegment> = TileReader(source, CLASSES, SOURCES).read()
}
