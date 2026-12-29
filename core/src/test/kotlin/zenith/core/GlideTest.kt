package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GlideTest {
    private fun snap(lat: Double, speedKmh: Int?, heading: Double? = 0.0, ahead: List<LatLon> = emptyList()) = DriveSnapshot(
        timeMs = 0, position = LatLon(lat, 2.0), speedKmh = speedKmh, gpsAccuracyM = 5.0, headingDeg = heading, road = null,
        limitKmh = null, limitSource = null, alerts = emptyList(), section = null, upcoming = null, limitAhead = null,
        ahead = ahead, events = emptyList(),
    )

    @Test
    fun `between two fixes the arrow moves on at the car's speed`() {
        val g = Glide()
        g.fix(snap(48.0, 72), 0)
        val half = assertNotNull(g.at(500))
        // 72 km/h = 20 m/s: 10 m north after half a second.
        assertEquals(10.0, Geo.distanceM(LatLon(48.0, 2.0), half.position), 0.3)
        assertTrue(half.position.lat > 48.0)
        // Never more than 1.8 s ahead of the last fix.
        assertEquals(36.0, Geo.distanceM(LatLon(48.0, 2.0), g.at(10_000)!!.position), 0.5)
    }

    @Test
    fun `it follows the road and stays put when stopped`() {
        val east = LatLon(48.0, 2.001)
        val g = Glide()
        g.fix(snap(48.0, 36, heading = 0.0, ahead = listOf(LatLon(48.0, 2.0), east)), 0)
        val p = g.at(1_000)!!
        assertEquals(10.0, Geo.distanceM(LatLon(48.0, 2.0), p.position), 0.3)
        assertEquals(48.0, p.position.lat, 1e-9)
        assertEquals(90.0, p.headingDeg!!, 0.5)
        val stopped = Glide()
        stopped.fix(snap(48.0, 2), 0)
        assertEquals(LatLon(48.0, 2.0), stopped.at(1_000)!!.position)
    }

    @Test
    fun `a new fix never makes the arrow jump`() {
        val g = Glide()
        g.fix(snap(48.0, 72), 0)
        val before = g.at(1_000)!!.position
        // The fix lands 8 m behind the prediction: the arrow starts where it was, then catches up.
        val behind = LatLon(before.lat - 8 / 111_320.0, 2.0)
        g.fix(snap(behind.lat, 72), 1_000)
        assertEquals(0.0, Geo.distanceM(before, g.at(1_000)!!.position), 0.05)
        // At half its speed at first, then on the prediction again.
        assertTrue(Geo.distanceM(before, g.at(1_100)!!.position) in 0.9..1.3)
        assertEquals(1.8 * 20, Geo.distanceM(behind, g.at(6_000)!!.position), 0.3)
    }

    /** A straight road north; fixes every [everyMs], beside it by [aside] and along it by [along] meters off. */
    private fun drive(aside: List<Double>, along: List<Double>, everyMs: Long = 1_000): List<LatLon> {
        val g = Glide()
        val mps = 20.0
        val drawn = mutableListOf<LatLon>()
        for (i in aside.indices) {
            val lat = 48.0 + (i * everyMs / 1000.0 * mps + along[i]) / 111_320.0
            val lon = 2.0 + aside[i] / (111_320.0 * kotlin.math.cos(Math.toRadians(48.0)))
            val fix = snap(lat, 72, ahead = listOf(LatLon(lat, 2.0), LatLon(lat + 0.01, 2.0))).copy(position = LatLon(lat, lon))
            g.fix(fix, i * everyMs)
            for (t in 0 until everyMs step 33) drawn += g.at(i * everyMs + t)!!.position
        }
        return drawn
    }

    @Test
    fun `the arrow stays on the road when the GPS wanders beside it`() {
        for (every in listOf(1_000L, 2_000L)) {
            val drawn = drive(listOf(8.0, -6.0, 10.0, 9.0, -8.0, 7.0), List(6) { 0.0 }, every)
            assertTrue(drawn.all { Geo.distanceM(it, LatLon(it.lat, 2.0)) < 0.2 }, "every $every ms")
        }
    }

    @Test
    fun `a fix behind slows the arrow, never sends it back`() {
        val drawn = drive(List(6) { 0.0 }, listOf(0.0, -8.0, 3.0, -9.0, 5.0, -4.0))
        assertTrue(drawn.zipWithNext().all { (a, b) -> b.lat >= a.lat })
    }

    @Test
    fun `off the road, the car is drawn where it is`() {
        val road = listOf(LatLon(48.0, 2.001), LatLon(48.01, 2.001))
        val g = Glide()
        g.fix(snap(48.0, 36, ahead = road), 0)
        assertEquals(2.0, g.at(500)!!.position.lon, 1e-6)
    }

    @Test
    fun `it goes straight on where the road ahead is not known`() {
        val g = Glide()
        g.fix(snap(48.0, 72, ahead = listOf(LatLon(48.0, 2.0), LatLon(48.0 + 10 / 111_320.0, 2.0))), 0)
        assertEquals(20.0, Geo.distanceM(LatLon(48.0, 2.0), g.at(1_000)!!.position), 0.3)
    }

    @Test
    fun `stopped, the arrow does not slide with the GPS`() {
        val g = Glide()
        g.fix(snap(48.0, 36, ahead = listOf(LatLon(48.0, 2.0), LatLon(48.01, 2.0))), 0)
        val stop = g.at(1_000)!!.position
        g.fix(snap(stop.lat - 4 / 111_320.0, 0), 1_000)
        assertEquals(stop, g.at(3_000)!!.position)
        // Really elsewhere: it goes there.
        g.fix(snap(stop.lat - 30 / 111_320.0, 0), 4_000)
        assertEquals(30.0, Geo.distanceM(stop, g.at(30_000)!!.position), 0.3)
    }

    @Test
    fun `a whole noisy drive stays on its winding road and never goes back`() {
        val road = (0..60).map { it * 25.0 }.map { y -> 60 * kotlin.math.sin(y / 180) to y }
        val network = RoadNetwork(listOf(Sim.seg(1, 1, 2, *road.toTypedArray(), limit = 80)))
        for (seed in 1..5) {
            val session = DrivingSession(network, emptyList())
            val g = Glide()
            var before: LatLon? = null
            var beside = 0.0
            var back = 0.0
            for (fix in Sim.drive(road, 20.0, noiseM = 6.0, seed = seed)) {
                val s = session.process(fix) ?: continue
                g.fix(s, fix.timeMs)
                for (t in 0 until 1_000L step 33) {
                    val at = Sim.frame.toXY(g.at(fix.timeMs + t)!!.position)
                    val prev = before?.let(Sim.frame::toXY)
                    before = Sim.frame.toLatLon(at)
                    if (fix.timeMs < 5_000 || at.y > 1_480) continue
                    beside = maxOf(beside, kotlin.math.abs(at.x - 60 * kotlin.math.sin(at.y / 180)))
                    if (prev != null) back = maxOf(back, prev.y - at.y)
                }
            }
            assertTrue(beside < 1.5, "seed $seed: $beside m beside the road")
            assertTrue(back <= 0.01, "seed $seed: $back m back")
        }
    }
}
