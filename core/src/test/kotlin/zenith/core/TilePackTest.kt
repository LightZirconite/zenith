package zenith.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class TilePackTest {
    private val corsica = RoadTiles.parse(javaClass.getResource("/demo/roads_85_19.json")!!.readText())

    private fun roundTrip(segments: List<RoadSegment>) = TilePack.decode(TilePack.encode(segments, 77L)!!, 77L)!!

    @Test
    fun `a real tile comes back the same to the last bit`() {
        val back = roundTrip(corsica)
        assertEquals(corsica, back)
        assertEquals(corsica.map { it.lengthM.toRawBits() }, back.map { it.lengthM.toRawBits() })
        assertEquals(corsica.flatMap { s -> s.points.map { it.lat.toRawBits() to it.lon.toRawBits() } }, back.flatMap { s -> s.points.map { it.lat.toRawBits() to it.lon.toRawBits() } })
    }

    @Test
    fun `the optional map shortcut survives packing and never changes the road or its hazards`() {
        val row = "[1,2,3,0,50,50,3,6,null,[48,2,48.0005,2.00001,48.001,2]]"
        fun tile(hint: String) = RoadTiles.parse("""{"segments":[$row], "hazards":[[0,1,48.0005,2.00001,0]]$hint}""")
        val original = tile("")
        val prepared = tile(""", "mapStraight":"1"""")
        for (roads in listOf(prepared, roundTrip(prepared))) {
            assertEquals(original, roads)
            val s = roads.single()
            val network = RoadNetwork(roads)
            val here = s.points[1]
            assertEquals(3, RoadSketch.choose(network, here).points(s).size)
            assertEquals(listOf(s.points.first(), s.points.last()), RoadSketch.choose(network, here, true).points(s))
            assertEquals(4, RoadSketch.of(network, here, true).pieces(RoadWeight.MINOR).size)
            assertEquals(0.0, network.candidates(here, 1.0).first().distanceM, 1e-6)
            assertEquals(1, s.hazards.size)
        }
        for (hint in listOf("", "01", "x", "0")) {
            val roads = tile(""", "mapStraight":"$hint"""")
            assertEquals(8, RoadSketch.of(RoadNetwork(roads), roads.single().points.first(), true).pieces(RoadWeight.MINOR).size)
        }
    }

    @Test
    fun `every field, null or not, negative or not`() {
        val points = listOf(LatLon(48.084251, -1.500015), LatLon(48.0, -0.25), LatLon(-12.7, 179.999999))
        val segments = listOf(
            RoadSegment(
                -5, 9_000_000_001, 3, points, true, 130, null, LimitSource.AREA, "motorway", "Rue de l'Été « A 7 » 🚗",
                listOf(RoadHazard(HazardKind.CHILDREN, 12.345678901, 2), RoadHazard(HazardKind.LEVEL_CROSSING, 0.1)),
                0x7FFF, listOf(RoadJunction(JunctionKind.PLAIN, true), RoadJunction(JunctionKind.STOP, false)), true,
            ),
            RoadSegment(8, 3, 3, points.reversed(), limitSource = LimitSource.INFERRED, maxspeedBackward = 300),
        )
        assertEquals(segments, roundTrip(segments))
        assertEquals(emptyList(), roundTrip(emptyList()))
    }

    @Test
    fun `names and limits are shared, as when the tile is read`() {
        val back = roundTrip(corsica)
        val named = back.filter { it.name != null }.groupBy { it.name }.values.first { it.size > 1 }
        assertSame(named[0].name, named[1].name)
    }

    @Test
    fun `another tile, or a finer one, is not taken`() {
        val pack = TilePack.encode(corsica, 77L)!!
        assertNull(TilePack.decode(pack, 78L))
        // Seven decimals: it would come back a hair away.
        assertNull(TilePack.encode(listOf(RoadSegment(1, 1, 2, listOf(LatLon(45.1234567, 1.0), LatLon(45.2, 1.0)))), 1L))
        assertNull(TilePack.encode(listOf(RoadSegment(1, 1, 2, listOf(LatLon(45.1, 1.0), LatLon(45.2, 1.0)), roadClass = "raceway")), 1L))
    }

    @Test
    fun `a cut or damaged pack is refused, never half read`() {
        val pack = assertNotNull(TilePack.encode(corsica, 77L))
        assertNull(TilePack.decode(ByteArray(0), 77L))
        for (size in listOf(3, 15, 40, pack.size / 2, pack.size - 1)) assertNull(TilePack.decode(pack.copyOf(size), 77L))
        val random = Random(5)
        repeat(60) {
            val at = random.nextInt(pack.size)
            val bad = pack.copyOf()
            bad[at] = (bad[at] + 1 + random.nextInt(254)).toByte()
            assertNull(TilePack.decode(bad, 77L), "octet $at")
        }
    }

    @Test
    fun `its name beside the tile's`() = assertEquals("roads_97_-4.pack", TilePack.fileName("roads_97_-4.json.gz"))

    @Test
    fun `the tiles ahead follow the heading`() {
        // Near the top of its tile (48.0 to 48.5), going north: the next one up, not the one below.
        val p = LatLon(48.35, 2.25)
        val north = RoadTiles.keysAhead(p, 0.0)
        assertEquals(true, RoadTiles.Key(97, 4) in north)
        assertEquals(false, RoadTiles.Key(95, 4) in north)
        val west = RoadTiles.keysAhead(p, 270.0)
        assertEquals(true, RoadTiles.Key(96, 3) in west)
        assertEquals(false, RoadTiles.Key(96, 5) in west)
        assertEquals(true, north.size <= 6 && west.size <= 6)
    }
}
