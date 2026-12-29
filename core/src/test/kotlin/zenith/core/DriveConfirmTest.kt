package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DriveConfirmTest {
    private val min = 60_000L

    /** One fix a second; returns the second the drive is confirmed at, or null. */
    private fun run(seconds: Int, c: DriveConfirm = DriveConfirm(0), at: (Int) -> Triple<Double, Double?, Double?>): Int? {
        for (t in 0 until seconds) {
            val (y, kmh, acc) = at(t)
            if (c.onFix(t * 1_000L, Sim.ll(0.0, y), kmh, acc)) return t
        }
        return null
    }

    @Test
    fun `a car that drives off is confirmed within seconds`() {
        // 54 km/h, accurate fixes: the fourth one, 45 m from the first.
        assertEquals(3, run(60) { t -> Triple(t * 15.0, 54.0, 5.0) })
        // Parked 2 minutes first, then off at 30 km/h.
        assertEquals(125, run(5 * 60) { t -> if (t < 120) Triple(0.0, 0.0, 6.0) else Triple((t - 120) * 8.3, 30.0, 6.0) })
    }

    @Test
    fun `no doppler speed comes from the distance between fixes`() {
        // The first fix has no speed to give.
        assertEquals(4, run(60) { t -> Triple(t * 15.0, null, 8.0) })
    }

    @Test
    fun `a phone indoors is never confirmed`() {
        // A sofa: the position wanders by tens of meters, poor accuracy, now and then a fast fix.
        val sofa = DriveConfirm(0)
        assertEquals(null, run(10 * 60, sofa) { t ->
            Triple(((t * 37) % 60).toDouble(), if (t % 7 == 0) 25.0 else 2.0, if (t % 3 == 0) 18.0 else 45.0)
        })
        assertFalse(sofa.confirmed)
        assertTrue(!sofa.expired(5 * min - 1) && sofa.expired(5 * min))
        // A burst of fast fixes that does not travel (a jump and back): no.
        assertEquals(null, run(60) { t -> Triple(if (t % 2 == 0) 0.0 else 30.0, 25.0, 20.0) })
        // Inaccurate fast fixes: no.
        assertEquals(null, run(60) { t -> Triple(t * 15.0, 54.0, 60.0) })
    }

    @Test
    fun `a slow start in a jam keeps waiting, a confirmed drive never expires`() {
        val jam = DriveConfirm(0)
        assertEquals(null, run(4 * 60, jam) { t -> Triple(t * 3.0, 11.0, 5.0) })
        val c = DriveConfirm(0)
        run(60, c) { t -> Triple(t * 15.0, 54.0, 5.0) }
        assertTrue(c.confirmed && !c.expired(60 * min))
    }

    @Test
    fun `a long jam keeps waiting as long as it moves, a walk does not`() {
        // 11 km/h for 12 minutes, then the road opens.
        val jam = DriveConfirm(0)
        for (t in 0 until 12 * 60) {
            assertFalse(jam.onFix(t * 1_000L, Sim.ll(0.0, t * 3.0), 11.0, 8.0))
            assertFalse(jam.expired(t * 1_000L), "gave up at $t s")
        }
        val road = (0 until 10).any { t -> jam.onFix((720 + t) * 1_000L, Sim.ll(0.0, 2_160 + t * 12.0), 43.0, 8.0) }
        assertTrue(road)
        // Then stopped for good: five minutes after the last way done.
        val stuck = DriveConfirm(0)
        for (t in 0 until 6 * 60) stuck.onFix(t * 1_000L, Sim.ll(0.0, t * 3.0), 11.0, 8.0)
        assertFalse(stuck.expired(9 * min))
        assertTrue(stuck.expired(11 * min))
        // A walk (5 km/h): five minutes, no more.
        val walk = DriveConfirm(0)
        for (t in 0 until 5 * 60) walk.onFix(t * 1_000L, Sim.ll(0.0, t * 1.4), 5.0, 8.0)
        assertTrue(walk.expired(5 * min))
        // Never fast enough: half an hour at most.
        val crawl = DriveConfirm(0)
        for (t in 0 until 30 * 60) crawl.onFix(t * 1_000L, Sim.ll(0.0, t * 3.0), 11.0, 8.0)
        assertTrue(crawl.expired(30 * min))
    }
}
