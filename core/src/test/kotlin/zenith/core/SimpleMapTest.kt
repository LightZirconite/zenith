package zenith.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SimpleMapTest {
    private val here = LatLon(48.0, 2.0)
    private val frame = LocalFrame(here)
    private fun at(x: Double, y: Double) = frame.toLatLon(Vec2(x, y))
    private fun road(id: Long, roadClass: String, vararg points: Pair<Double, Double>) =
        RoadSegment(id, id * 2, id * 2 + 1, points.map { (x, y) -> at(x, y) }, roadClass = roadClass)

    private fun projection(headingDeg: Double, center: LatLon = here) =
        MapProjection(here, SimplePose(center, headingDeg, rangeM = 500.0), 400.0, 800.0, carX = 0.5, carY = 0.5, top = 20.0)

    @Test
    fun `the car at its place, the range at the top, whatever the heading`() {
        for (heading in listOf(0.0, 90.0, 215.0)) {
            val p = projection(heading)
            assertEquals(200.0, p.x)
            assertEquals(400.0, p.y)
            val ahead = Vec2.fromHeading(heading) * 500.0
            val top = assertNotNull(p.spot(at(ahead.x, ahead.y)))
            assertEquals(200.0, top.x, 0.5)
            assertEquals(20.0, top.y, 0.5)
            assertEquals(20.0, p.yAhead(500.0), 0.01)
            assertTrue(top.scale < 0.7, "smaller far away: ${top.scale}")
            // To the right of the car is to the right of the screen.
            val right = Vec2.fromHeading(heading + 90) * 40.0
            assertTrue(p.spot(at(right.x, right.y))!!.x > 210)
            val behind = Vec2.fromHeading(heading) * -480.0
            assertNull(p.spot(at(behind.x, behind.y)))
        }
    }

    @Test
    fun `pieces off the view are left out, those going far behind are cut`() {
        val p = projection(0.0)
        val out = FloatArray(40)
        fun piece(vararg v: Double) = p.project(FloatArray(v.size) { v[it].toFloat() }, out)
        assertEquals(0, piece(5_000.0, 0.0, 5_000.0, 100.0))
        assertEquals(0, piece(0.0, -900.0, 0.0, -600.0))
        assertEquals(4, piece(0.0, -900.0, 0.0, 100.0))
        assertTrue(out.take(4).all { it.isFinite() && abs(it) < 5_000 }, out.take(4).toString())
        assertEquals(8, piece(0.0, 0.0, 0.0, 100.0, 0.0, 100.0, 10.0, 200.0))
        assertEquals(400f, out[1], 0.01f)
        assertTrue(out[3] < 400f && out[7] < out[3])
    }

    @Test
    fun `small streets near, large roads far`() {
        val network = RoadNetwork(
            listOf(
                road(1, "residential", 0.0 to 50.0, 100.0 to 50.0),
                road(2, "residential", 1_700.0 to 0.0, 1_750.0 to 0.0),
                road(3, "primary", 1_200.0 to 0.0, 1_300.0 to 0.0),
                road(4, "motorway", 0.0 to -300.0, 500.0 to -300.0),
            ),
        )
        val sketch = RoadSketch.of(network, here)
        assertEquals(RoadSketch.MINOR_M, sketch.minorM)
        assertEquals(4, sketch.pieces(RoadWeight.MINOR).size)
        assertEquals(4, sketch.pieces(RoadWeight.MAJOR).size)
        assertEquals(4, sketch.pieces(RoadWeight.MOTORWAY).size)
        assertEquals(1_200f, sketch.pieces(RoadWeight.MAJOR)[0], 0.5f)
        assertEquals(RoadWeight.MINOR, RoadWeight.of(null))
    }

    @Test
    fun `essential keeps main roads and the street under the car without changing the network`() {
        val network = RoadNetwork(listOf(
            road(1, "residential", -600.0 to 0.0, 600.0 to 0.0),
            road(2, "residential", 380.0 to 0.0, 420.0 to 0.0),
            road(3, "tertiary", 1_500.0 to 0.0, 1_600.0 to 0.0),
            road(4, "motorway_link", 1_200.0 to 0.0, 1_300.0 to 0.0),
        ))
        val normal = RoadSketch.of(network, here)
        val light = RoadSketch.of(network, here, essential = true)
        assertEquals(RoadSketch.ESSENTIAL_MINOR_M, light.minorM)
        assertEquals(8, normal.pieces(RoadWeight.MINOR).size)
        assertEquals(4, light.pieces(RoadWeight.MINOR).size)
        for (w in listOf(RoadWeight.MAJOR, RoadWeight.MOTORWAY)) {
            assertTrue(light.pieces(w).contentEquals(normal.pieces(w)))
        }
        assertTrue(network.candidates(at(400.0, 0.0), 5.0).any { it.segment.id == 2L })
    }

    @Test
    fun `a dense city keeps the nearest streets only`() {
        val streets = (1..900L).map { i ->
            val d = i * 0.7
            road(i, "residential", d to 0.0, d + 5 to 5.0, d + 10 to 10.0, d + 15 to 15.0, d + 20 to 20.0)
        }
        val choice = RoadSketch.choose(RoadNetwork(streets), here)
        assertTrue(choice.roads.sumOf { it.points.size - 1 } <= RoadSketch.MINOR_PIECES)
        assertTrue(choice.roads.any { it.id == 1L } && choice.roads.none { it.id == 900L })
        assertTrue(choice.minorM in 300.0..600.0, "${choice.minorM}")
        val essential = RoadSketch.choose(RoadNetwork(streets), here, essential = true)
        assertTrue(essential.roads.sumOf { it.points.size - 1 } <= RoadSketch.ESSENTIAL_MINOR_PIECES)
        assertTrue(essential.roads.any { it.id == 1L } && essential.roads.none { it.id == 300L })
    }

    private fun moment(timeMs: Long, kmh: Int, heading: Double, upcomingM: Double? = null) = DriveSnapshot(
        timeMs = timeMs, position = here, speedKmh = kmh, gpsAccuracyM = 5.0, headingDeg = heading, road = null, limitKmh = null, limitSource = null,
        alerts = emptyList(), section = null,
        upcoming = upcomingM?.let { UpcomingRadar(Radar("r", here, RadarType.FIXED, 80, null), it, 80, "D 1") },
        limitAhead = null, ahead = emptyList(), events = emptyList(),
    )

    @Test
    fun `the view widens with the speed and for the next radar`() {
        assertEquals(380.0, SimpleCamera.wantedRange(moment(0, 30, 0.0), small = false))
        assertEquals(1_200.0, SimpleCamera.wantedRange(moment(0, 130, 0.0), small = false))
        assertEquals(1_000.0, SimpleCamera.wantedRange(moment(0, 50, 0.0, upcomingM = 800.0), small = false))
        assertEquals(1_700.0, SimpleCamera.wantedRange(moment(0, 50, 0.0, upcomingM = 3_900.0), small = false))
        assertEquals(1_200.0, SimpleCamera.wantedRange(moment(0, 50, 0.0, upcomingM = 3_900.0), small = true))
    }

    @Test
    fun `the camera turns the short way round, smoothly`() {
        val camera = SimpleCamera()
        assertNull(camera.at(1_000))
        camera.follow(moment(0, 50, 350.0), 1_000)
        assertEquals(350.0, camera.at(1_000)!!.headingDeg, 0.01)
        camera.follow(moment(1_000, 50, 10.0), 2_000)
        var last = 350.0
        for (t in 2_000L..12_000L step 50) {
            val h = camera.at(t)!!.headingDeg
            assertTrue(h >= 349.9 || h <= 10.1, "$h")
            last = h
        }
        assertEquals(10.0, last, 1.0)
    }
}
