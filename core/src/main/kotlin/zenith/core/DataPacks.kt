package zenith.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.math.floor

/**
 * Everything radars.json holds. [generatedMs]: when the pipeline built it (null in a pack without a
 * readable date): how old the radars really are, whenever the file was downloaded.
 */
data class RadarData(val radars: List<Radar>, val zones: List<ControlZone>, val generatedMs: Long? = null) {
    /** A change of border tiles can put the same camera in two lists downloaded on different days. */
    fun withAbroad(abroad: RadarData): RadarData {
        val awayFirst = (abroad.generatedMs ?: 0L) > (generatedMs ?: 0L)
        val all = if (awayFirst) abroad.radars + radars else radars + abroad.radars
        return copy(radars = all.distinctBy { it.id })
    }
}

/** radars.json built by pipeline/build_radars.py. */
object RadarPack {
    fun parse(text: String): List<Radar> = parseAll(text).radars

    /** Validate before replacing a usable local copy. Same loss budgets as the publication checks. */
    fun forUse(text: String, previous: RadarData? = null): RadarData {
        val pack = parseAll(text)
        require(pack.radars.isNotEmpty()) { "Empty radar pack" }
        if (previous != null) {
            val date = previous.generatedMs
            require(date == null || (pack.generatedMs != null && pack.generatedMs >= date)) { "Older radar pack" }
            require(pack.radars.count { !it.type.mobile } * 10 >= previous.radars.count { !it.type.mobile } * 9) { "Incomplete radar pack" }
            require(pack.zones.size * 5 >= previous.zones.size * 4) { "Incomplete control zones" }
        }
        return pack
    }

    /** Radars and control zones ("zones": flat [lat, lon, ...] polylines; absent from older packs). */
    fun parseAll(text: String): RadarData {
        val root = Json.parseToJsonElement(text).jsonObject
        val ids = HashSet<String>()
        val zones = (root["zones"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.id() ?: return@mapNotNull null
            val flat = (o["pts"] as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null }
            if (flat == null || flat.size < 4 || flat.size % 2 != 0) return@mapNotNull null
            // Each edge is indexed by its bounding box. A misplaced decimal must not fill a whole continent.
            for (i in flat.indices step 2) {
                if (!valid(flat[i], flat[i + 1])) return@mapNotNull null
                if (i > 0 && (abs(flat[i] - flat[i - 2]) > 1 || abs(flat[i + 1] - flat[i - 1]) > 1)) return@mapNotNull null
            }
            if ((2 until flat.size step 2).all { flat[it] == flat[0] && flat[it + 1] == flat[1] }) return@mapNotNull null
            if (!ids.add(id)) return@mapNotNull null
            ControlZone(id, flat.chunked(2) { LatLon(it[0], it[1]) })
        }
        return RadarData(radars(root), zones, root.str("generated")?.let(Gpx::epochMs))
    }

    private fun radars(root: JsonObject): List<Radar> {
        val ids = HashSet<String>()
        return root.getValue("radars").jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val type = runCatching { RadarType.valueOf(o.str("type") ?: "") }.getOrNull() ?: return@mapNotNull null
            val id = o.id() ?: return@mapNotNull null
            val lat = o.num("lat") ?: return@mapNotNull null
            val lon = o.num("lon") ?: return@mapNotNull null
            if (!valid(lat, lon) || !ids.add(id)) return@mapNotNull null
            Radar(
                id = id,
                position = LatLon(lat, lon),
                type = type,
                limitKmh = o.num("limit")?.takeIf { it in 5.0..130.0 && it == floor(it) }?.toInt(),
                directionDeg = o.num("dir")?.takeIf { it in 0.0..360.0 },
                sectionLengthM = o.num("len")?.takeIf { it > 0 && it.isFinite() },
                sectionEndId = o.str("end")?.takeIf { type == RadarType.SECTION_START && it.isNotBlank() && it != id },
                // Report time (epoch seconds), only meaningful for mobile radars.
                reportedAtMs = o.num("at")?.takeIf { type.mobile && it.isFinite() && it > 0 }?.let { (it * 1000).toLong() },
                towardDeg = o.num("toward")?.takeIf { it in 0.0..360.0 },
                axisDeg = o.num("axis")?.takeIf { it in 0.0..180.0 },
            )
        }
    }

    // A missing fix encoded as (0, 0) is in the Gulf of Guinea, far from the road network.
    private fun valid(lat: Double, lon: Double) =
        lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)
    private fun JsonObject.id() = str("id")?.takeIf { it.isNotBlank() }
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
