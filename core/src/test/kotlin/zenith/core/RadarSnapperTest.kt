package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A radar whose direction is wrong or only roughly known must still hang on the road it stands on. */
class RadarSnapperTest {
    private val seeds = 1..10

    private fun road(id: Long, roadClass: String, oneway: Boolean, vararg xy: Pair<Double, Double>) =
        RoadSegment(id, id * 10, id * 10 + 1, xy.map { Sim.ll(it.first, it.second) }, oneway, 90, 90, roadClass = roadClass)

    private fun approached(network: RoadNetwork, radar: Radar, path: List<Pair<Double, Double>>, seed: Int) =
        DrivingSession.replay(Sim.drive(path, 25.0, noiseM = 4.0, seed = seed), DrivingSession(network, listOf(radar)))
            .flatMap { it.events }.filterIsInstance<AlertEvent.Approach>().map { it.radar.id }

    private fun RadarSnapper.ways(radar: Radar) = snap(radar).map { it.segment.id to it.forward }.toSet()

    // A northbound motorway; a side street leaves east 24 m from it.
    private val motorwayAndStreet = RoadNetwork(
        listOf(
            road(1, "motorway", true, 0.0 to 0.0, 0.0 to 4_000.0),
            road(2, "residential", false, 24.0 to 2_000.0, 400.0 to 2_000.0),
        ),
    )

    @Test
    fun `direction that fits no road keeps the radar on the road it stands on`() {
        val alone = RoadNetwork(listOf(road(1, "motorway", true, 0.0 to 0.0, 0.0 to 4_000.0)))
        // The camera looks south, at the faces of the northbound drivers: OSM gives 180.
        val radar = Radar("facing", Sim.ll(3.0, 2_000.0), RadarType.FIXED, 90, directionDeg = 180.0)
        assertEquals(setOf(1L to true), RadarSnapper(alone).ways(radar))
        for (seed in seeds) {
            assertEquals(listOf("facing"), approached(alone, radar, listOf(0.0 to 0.0, 0.0 to 3_000.0), seed), "seed $seed")
        }
    }

    @Test
    fun `direction across the motorway no longer sends the radar to the side street`() {
        // Measured on the official records (A 7, Marseille): direction 88 on a motorway running north.
        val radar = Radar("a7", Sim.ll(5.0, 2_000.0), RadarType.FIXED, 90, directionDeg = 88.0)
        assertEquals(setOf(1L to true, 2L to true), RadarSnapper(motorwayAndStreet).ways(radar))
        for (seed in seeds) {
            assertEquals(listOf("a7"), approached(motorwayAndStreet, radar, listOf(0.0 to 0.0, 0.0 to 3_000.0), seed), "seed $seed")
        }
    }

    @Test
    fun `radar on the side street, pointing along it, stays off the motorway`() {
        val radar = Radar("street", Sim.ll(60.0, 2_003.0), RadarType.FIXED, 90, directionDeg = 90.0)
        assertEquals(setOf(2L to true), RadarSnapper(motorwayAndStreet).ways(radar))
        for (seed in seeds) {
            assertTrue(approached(motorwayAndStreet, radar, listOf(0.0 to 0.0, 0.0 to 3_000.0), seed).isEmpty(), "seed $seed")
        }
    }

    @Test
    fun `smaller road across the direction is not added`() {
        // A primary road going east, the radar 20 m from it and pointing along it; an alley runs
        // north right under the radar.
        val network = RoadNetwork(
            listOf(
                road(1, "primary", false, -500.0 to 0.0, 500.0 to 0.0),
                road(2, "service", false, 0.0 to 20.0, 0.0 to 400.0),
            ),
        )
        val radar = Radar("primary", Sim.ll(2.0, 22.0), RadarType.FIXED, 90, directionDeg = 90.0)
        assertEquals(setOf(1L to true), RadarSnapper(network).ways(radar))
    }

    @Test
    fun `direction against a nearby opposite carriageway is left to the data`() {
        // Northbound at x = 0, southbound at x = 25: a direction of 180 fits the southbound
        // carriageway, nothing here can tell it is the camera's look. The published direction is
        // checked against the official "from A to B" instead.
        val dual = RoadNetwork(
            listOf(
                road(1, "trunk", true, 0.0 to 0.0, 0.0 to 4_000.0),
                road(2, "trunk", true, 25.0 to 4_000.0, 25.0 to 0.0),
            ),
        )
        val radar = Radar("dual", Sim.ll(3.0, 2_000.0), RadarType.FIXED, 90, directionDeg = 180.0)
        assertEquals(setOf(2L to true), RadarSnapper(dual).ways(radar))
    }

    // A two-way road running north.
    private val twoWay = RoadNetwork(listOf(road(1, "primary", false, 0.0 to 0.0, 0.0 to 4_000.0)))

    @Test
    fun `official from A to B picks one way of the road`() {
        val north = Radar("north", Sim.ll(4.0, 2_000.0), RadarType.FIXED, 90, towardDeg = 35.0)
        assertTrue(north.senseKnown)
        assertEquals(setOf(1L to true), RadarSnapper(twoWay).ways(north))
        for (seed in seeds) {
            assertEquals(listOf("north"), approached(twoWay, north, listOf(0.0 to 0.0, 0.0 to 3_000.0), seed), "seed $seed northbound")
            assertTrue(approached(twoWay, north, listOf(0.0 to 4_000.0, 0.0 to 1_000.0), seed).isEmpty(), "seed $seed southbound")
        }
    }

    @Test
    fun `official from A to B across the road alerts both ways`() {
        // The road bends away from the line to the far town: no way to pick one.
        val across = Radar("across", Sim.ll(4.0, 2_000.0), RadarType.FIXED, 90, towardDeg = 85.0)
        assertEquals(setOf(1L to true, 1L to false), RadarSnapper(twoWay).ways(across))
    }

    @Test
    fun `measured direction wins over the official text`() {
        val radar = Radar("both", Sim.ll(4.0, 2_000.0), RadarType.FIXED, 90, directionDeg = 182.0, towardDeg = 10.0)
        assertEquals(setOf(1L to false), RadarSnapper(twoWay).ways(radar))
    }

    @Test
    fun `radar without any direction is not said to have a known one`() {
        val radar = Radar("none", Sim.ll(4.0, 2_000.0), RadarType.FIXED, 90)
        assertFalse(radar.senseKnown)
        assertEquals(setOf(1L to true, 1L to false), RadarSnapper(twoWay).ways(radar))
    }

    // A two-way main road running north, crossed at y = 2 000 by a two-way road as large.
    private val crossroads = RoadNetwork(
        listOf(
            road(1, "primary", false, 0.0 to 0.0, 0.0 to 4_000.0),
            road(2, "primary", false, -2_000.0 to 2_000.0, 2_000.0 to 2_000.0),
        ),
    )

    @Test
    fun `camera line alerts both ways of its road, not the road that crosses it`() {
        // OSM only says where the camera looks: north or south, the traffic's way is unknown.
        val radar = Radar("line", Sim.ll(4.0, 1_995.0), RadarType.FIXED, 90, axisDeg = 8.0)
        assertFalse(radar.senseKnown)
        assertEquals(setOf(1L to true, 1L to false), RadarSnapper(crossroads).ways(radar))
        for (seed in seeds) {
            assertEquals(listOf("line"), approached(crossroads, radar, listOf(0.0 to 0.0, 0.0 to 3_000.0), seed), "seed $seed northbound")
            assertEquals(listOf("line"), approached(crossroads, radar, listOf(0.0 to 4_000.0, 0.0 to 1_000.0), seed), "seed $seed southbound")
        }
        // Without the line, the crossing road is as close: all four ways.
        val bare = Radar("bare", Sim.ll(4.0, 1_995.0), RadarType.FIXED, 90)
        assertEquals(4, RadarSnapper(crossroads).ways(bare).size)
    }

    @Test
    fun `camera line that fits no road keeps only the road right there`() {
        // Two roads running north, 28 m apart; the line is 60 degrees off them. A direction would
        // also take the far road's way that roughly follows it; a line has no such way.
        val pair = RoadNetwork(
            listOf(
                road(1, "primary", false, 0.0 to 0.0, 0.0 to 4_000.0),
                road(2, "primary", false, 28.0 to 0.0, 28.0 to 4_000.0),
            ),
        )
        val line = Radar("line", Sim.ll(3.0, 2_000.0), RadarType.FIXED, 90, axisDeg = 60.0)
        assertEquals(setOf(1L to true, 1L to false), RadarSnapper(pair).ways(line))
        val direction = Radar("direction", Sim.ll(3.0, 2_000.0), RadarType.FIXED, 90, directionDeg = 60.0)
        assertEquals(setOf(1L to true, 1L to false, 2L to true), RadarSnapper(pair).ways(direction))
    }

    @Test
    fun `camera line picks the carriageway beside it`() {
        // Northbound at x = 0, southbound at x = 25: the camera on the northbound shoulder.
        val dual = RoadNetwork(
            listOf(
                road(1, "trunk", true, 0.0 to 0.0, 0.0 to 4_000.0),
                road(2, "trunk", true, 25.0 to 4_000.0, 25.0 to 0.0),
            ),
        )
        val radar = Radar("shoulder", Sim.ll(-4.0, 2_000.0), RadarType.FIXED, 90, axisDeg = 178.0)
        assertEquals(setOf(1L to true), RadarSnapper(dual).ways(radar))
    }

    @Test
    fun `radar off every road with a camera line is not announced from across it`() {
        // 150 m from both roads: the straight-line fallback. Its line runs north-south.
        val far = Radar("far", Sim.ll(150.0, 2_150.0), RadarType.FIXED, 90, axisDeg = 0.0)
        for (seed in seeds) {
            assertEquals(listOf("far"), approached(crossroads, far, listOf(0.0 to 0.0, 0.0 to 3_000.0), seed), "seed $seed northbound")
            assertTrue(approached(crossroads, far, listOf(-2_000.0 to 2_000.0, 1_000.0 to 2_000.0), seed).isEmpty(), "seed $seed eastbound")
        }
    }

    @Test
    fun `section camera never takes the way against its direction`() {
        // Section cameras carry the line to the other camera: 57 degrees off the road here, past
        // the tolerance. It still tells the two carriageways apart.
        val dual = RoadNetwork(
            listOf(
                road(1, "motorway", true, 0.0 to 0.0, 0.0 to 4_000.0),
                road(2, "motorway", true, 12.0 to 4_000.0, 12.0 to 0.0),
            ),
        )
        val end = Radar("end", Sim.ll(6.0, 2_000.0), RadarType.SECTION_END, 110, directionDeg = 57.0, sectionLengthM = 1_500.0)
        assertEquals(setOf(1L to true), RadarSnapper(dual).ways(end))
    }

    @Test
    fun `radar off every road is not announced against its official direction`() {
        // 150 m from the only road: the straight-line fallback. Its text says northbound.
        val far = Radar("far", Sim.ll(150.0, 2_000.0), RadarType.FIXED, 90, towardDeg = 10.0)
        for (seed in seeds) {
            assertEquals(listOf("far"), approached(twoWay, far, listOf(0.0 to 0.0, 0.0 to 3_000.0), seed), "seed $seed northbound")
            assertTrue(approached(twoWay, far, listOf(0.0 to 4_000.0, 0.0 to 1_000.0), seed).isEmpty(), "seed $seed southbound")
        }
    }
}
