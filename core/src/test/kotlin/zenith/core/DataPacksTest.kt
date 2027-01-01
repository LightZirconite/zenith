package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DataPacksTest {
    private val tileText = javaClass.getResource("/demo/roads_85_19.json")!!.readText()

    @Test
    fun `a border change keeps the newer camera and the home zones and date`() {
        val camera = Radar("shared", LatLon(42.4, 3.0), RadarType.FIXED, 70)
        val updated = camera.copy(limitKmh = 80)
        val zone = ControlZone("Z", listOf(camera.position, LatLon(42.5, 3.0)))
        val home = RadarData(listOf(camera, camera.copy(id = "here")), listOf(zone), 100L)
        val away = RadarData(listOf(updated, updated.copy(id = "there")), emptyList(), 200L)
        val combined = home.withAbroad(away)
        assertEquals(3, combined.radars.size)
        assertEquals(setOf("here", "there", "shared"), combined.radars.map { it.id }.toSet())
        assertEquals(updated, combined.radars.single { it.id == "shared" })
        assertEquals(home.zones, combined.zones)
        assertEquals(home.generatedMs, combined.generatedMs)
        for (day in listOf(null, 50L, 100L)) {
            assertEquals(camera, home.withAbroad(away.copy(generatedMs = day)).radars.single { it.id == "shared" })
        }
    }

    @Test
    fun `malformed points and duplicate identifiers stay out of spatial indexes`() {
        val pack = RadarPack.parseAll(
            """{"radars":[null,{"id":"","lat":45,"lon":3,"type":"FIXED"},{"id":"empty","lat":0,"lon":0,"type":"FIXED"},
                {"id":"a","lat":"NaN","lon":3,"type":"FIXED"},{"id":"a","lat":45,"lon":181,"type":"FIXED"},
                {"id":"a","lat":45,"lon":3,"type":"SECTION_START","end":"b","dir":-90,"len":-1,"limit":500},
                {"id":"a","lat":45,"lon":4,"type":"FIXED"}],
                "zones":[{"id":"bad","pts":[45,3,46,80]},{"id":"bad","pts":[45,"NaN",46,3]},
                {"id":"point","pts":[45,3,45,3]},
                {"id":"ok","pts":[45,3,45.1,3]},{"id":"ok","pts":[45,3,45.2,3]}]}""",
        )
        val start = pack.radars.single()
        assertEquals("b", start.sectionEndId)
        assertNull(start.directionDeg)
        assertNull(start.limitKmh)
        assertNull(start.sectionLengthM)
        assertEquals("ok", pack.zones.single().id)
    }

    @Test
    fun `a damaged or older update cannot replace the last usable list`() {
        fun text(size: Int, day: Int, zones: Boolean = true): String {
            val rows = (1..size).joinToString(",") { """{"id":"r-$it","type":"FIXED","lat":45,"lon":3}""" }
            val line = if (zones) """{"id":"Z","pts":[45,3,45.1,3]}""" else ""
            return """{"generated":"2026-12-${day}T08:00:00+00:00","radars":[$rows],"zones":[$line]}"""
        }
        val cached = RadarPack.forUse(text(10, 15))
        assertFailsWith<IllegalArgumentException> { RadarPack.forUse(text(0, 16)) }
        assertFailsWith<IllegalArgumentException> { RadarPack.forUse(text(10, 14), cached) }
        assertFailsWith<IllegalArgumentException> { RadarPack.forUse(text(8, 16), cached) }
        assertFailsWith<IllegalArgumentException> { RadarPack.forUse(text(10, 16, false), cached) }
        assertEquals(9, RadarPack.forUse(text(9, 16), cached).radars.size)
    }

    @Test
    fun `parses a radar pack and skips unknown types`() {
        val json = """
            {"v":1,"generated":"2026-10-27T00:00:00+00:00","radars":[
              {"id":"fr-479","lat":42.48027,"lon":9.48094,"type":"FIXED","limit":80,"dir":171.0,"src":"gouv+osm"},
              {"id":"sec-1","lat":45.0,"lon":5.0,"type":"SECTION_START","limit":110,"dir":10.5,"len":4200,"src":"osm"},
              {"id":"x","lat":45.0,"lon":5.0,"type":"UNKNOWN"},
              {"id":"m","lat":45.1,"lon":5.1,"type":"MOBILE","limit":90,"at":1793107800,"src":"lufop"},
              {"id":"f","lat":45.2,"lon":5.2,"type":"FIXED","limit":110,"at":1793107800,"src":"lufop"}
            ]}
        """.trimIndent()
        val radars = RadarPack.parse(json)
        assertEquals(4, radars.size)
        assertEquals(Radar("fr-479", LatLon(42.48027, 9.48094), RadarType.FIXED, 80, 171.0), radars[0])
        assertEquals(4200.0, radars[1].sectionLengthM)
        assertEquals(1_793_107_800_000L, radars[2].reportedAtMs)
        assertEquals(null, radars[3].reportedAtMs) // a date on a fixed radar is not a live report
        // When the pipeline built the pack: how old the radars are, whenever the file was fetched.
        assertEquals(1_793_059_200_000L, RadarPack.parseAll(json).generatedMs)
        assertEquals(null, RadarPack.parseAll("""{"v":1,"radars":[]}""").generatedMs)
    }

    @Test
    fun `reads the three ways a pack tells which way a radar measures`() {
        val radars = RadarPack.parse(
            """
            {"v":1,"radars":[
              {"id":"sure","lat":45.0,"lon":5.0,"type":"FIXED","dir":171.0},
              {"id":"text","lat":45.0,"lon":5.0,"type":"FIXED","toward":35.0},
              {"id":"line","lat":45.0,"lon":5.0,"type":"FIXED","axis":12.5},
              {"id":"none","lat":45.0,"lon":5.0,"type":"FIXED"}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf(171.0, null, null, null), radars.map { it.directionDeg })
        assertEquals(listOf(null, 35.0, null, null), radars.map { it.towardDeg })
        assertEquals(listOf(null, null, 12.5, null), radars.map { it.axisDeg })
        // Only a line: which of its two ways is measured stays unknown.
        assertEquals(listOf(true, true, false, false), radars.map { it.senseKnown })
    }

    @Test
    fun `parses control zones, absent from older packs`() {
        val json = """
            {"v":1,"radars":[],"zones":[
              {"id":"I_01_001","kind":"ITINERARY","pts":[46.18501,5.24796,46.17739,5.25551,46.17683,5.25595]},
              {"id":"odd","pts":[46.0,5.0,46.1]},
              {"id":"short","pts":[46.0,5.0]}
            ]}
        """.trimIndent()
        val zones = RadarPack.parseAll(json).zones
        assertEquals(listOf("I_01_001"), zones.map { it.id })
        assertEquals(LatLon(46.17739, 5.25551), zones.single().points[1])
        assertEquals(1_100.0, zones.single().lengthM, 50.0)
        assertTrue(RadarPack.parseAll("""{"v":1,"radars":[]}""").zones.isEmpty())
    }

    @Test
    fun `limit source 3 is the default of the place`() {
        val tile = """{"v":1,"segments":[[1000,1,2,0,80,80,3,4,"D 1",[45.0,3.0,45.0,3.01]]]}"""
        assertEquals(LimitSource.AREA, RoadTiles.parse(tile).single().limitSource)
    }

    @Test
    fun `parses a real road tile`() {
        val segments = RoadTiles.parse(tileText)
        assertEquals(138, segments.size)
        val borgo = segments.single { it.id == 376117621000 }
        assertEquals("Route des Marines de Borgo", borgo.name)
        assertEquals(70, borgo.limitKmh(true))
        assertEquals(LimitSource.EXPLICIT, borgo.limitSource)
        assertEquals("tertiary", borgo.roadClass)
    }

    @Test
    fun `tile keys around a point`() {
        assertEquals(RoadTiles.Key(85, 19), RoadTiles.keyOf(LatLon(42.6, 9.5)))
        // 42.99 is 1.1 km from the 43.0 edge: a 3 km margin also needs the tile above.
        assertEquals(setOf(RoadTiles.Key(85, 19), RoadTiles.Key(86, 19)), RoadTiles.keysAround(LatLon(42.99, 9.7), 3_000.0))
    }

    @Test
    fun `drive on a real road reads its real limit`() {
        val network = RoadNetwork(RoadTiles.parse(tileText))
        val road = network.segments.single { it.id == 376117621000 }
        val frame = LocalFrame(road.points.first())
        val path = road.points.map { frame.toXY(it) }.map { it.x to it.y }
        val snaps = DrivingSession.replay(Sim.drive(path, 20.0, noiseM = 4.0, frame = frame), DrivingSession(network, emptyList()))
            .drop(5)
        val onRoad = snaps.count { it.road?.segment?.id == road.id && it.limitKmh == 70 }
        assertTrue(onRoad >= snaps.size * 0.9, "on road with 70: $onRoad/${snaps.size}")
    }
}
