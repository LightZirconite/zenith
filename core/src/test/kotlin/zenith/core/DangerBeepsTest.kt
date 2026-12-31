package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DangerBeepsTest {
    @Test
    fun `a stronger acceleration keeps the short restart even from far away`() {
        val b = DangerBeeps()
        assertNotNull(b.next(0, 0, 550.0, 22.0, "A"))
        b.belowThreshold(500)
        assertNull(b.next(1_000, 1_000, 528.0, 24.0, "A"))
        assertNotNull(b.next(2_500, 2_500, 492.0, 24.0, "A"))
    }

    @Test
    fun `a small rebound far away waits longer than one close to the camera`() {
        val b = DangerBeeps()
        assertNotNull(b.next(0, 0, 550.0, 22.0, "A"))
        b.belowThreshold(500)
        assertNull(b.next(1_000, 1_000, 528.0, 22.0, "A"))
        assertNull(b.next(2_900, 2_900, 486.0, 22.0, "A"))
        assertNotNull(b.next(4_000, 4_000, 462.0, 22.0, "A"))
    }

    /** Beeps over [ms], asked every tick, with one fix a second from [startM] at [speedMps]. */
    private fun beeps(ms: Long, startM: Double, speedMps: Double, beeps: DangerBeeps = DangerBeeps(), t0: Long = 1_000_000L) =
        (0..ms step DangerBeeps.TICK_MS).mapNotNull { t ->
            val seen = t / 1_000 * 1_000
            beeps.next(t0 + t, t0 + seen, startM - speedMps * seen / 1000.0, speedMps, "A")?.let { t to it }
        }

    @Test
    fun `the rhythm quickens without steps as the radar comes nearer`() {
        val gaps = beeps(20_000, startM = 500.0, speedMps = 25.0).map { it.first }.zipWithNext { a, b -> b - a }
        assertTrue(gaps.zipWithNext().all { (a, b) -> b <= a }, "gaps only shrink: $gaps")
        assertEquals(DangerBeeps.MAX_INTERVAL_MS, gaps.first())
        assertEquals(400L, gaps.last())
        assertTrue(gaps.toSet().size >= 8, "$gaps")
    }

    @Test
    fun `the sound clears up as the radar comes nearer`() {
        val tones = beeps(12_000, startM = 300.0, speedMps = 25.0).map { it.second.tone }.distinct()
        assertEquals(listOf(AlertTone.DANGER_FAR, AlertTone.DANGER_NEAR, AlertTone.DANGER), tones)
    }

    @Test
    fun `a series comes in softly, and again after a silence`() {
        val b = DangerBeeps()
        assertEquals(listOf(-2.0, -1.0, 0.0, 0.0, 0.0), beeps(8_000, 200.0, 14.0, b).take(5).map { it.second.softDb + 0.0 })
        assertEquals(-2.0, beeps(1_000, 190.0, 14.0, b, t0 = 1_030_000L).first().second.softDb)
    }

    @Test
    fun `80 on a 70 triggers at once at full strength close up and stops by the crossing`() {
        assertTrue(DangerBeeps.tooFast(70, 80, false))
        assertTrue(!DangerBeeps.tooFast(70, 75, false))
        assertTrue(!DangerBeeps.tooFast(null, 80, false))
        val b = DangerBeeps()
        val first = assertNotNull(b.next(500, 0, 110.0, 80 / 3.6, "A"))
        assertEquals(AlertTone.DANGER, first.tone)
        assertEquals(1f, DangerBeeps.gain(80, 0.0, first.softDb))
        assertTrue(DangerBeeps.gain(30, 0.0, first.softDb) < 1f)
        assertNull(b.next(1_500, 500, 20.0, 80 / 3.6, "A"))
    }

    @Test
    fun `speed hovering around the threshold does not restart the beeps on every rise`() {
        val b = DangerBeeps()
        fun tick(t: Long, kmh: Int): DangerBeeps.Beep? {
            if (DangerBeeps.tooFast(70, kmh, false)) return b.next(t, t, 400.0 - t / 50.0, kmh / 3.6, "A")
            b.belowThreshold(t)
            return null
        }
        assertNotNull(tick(0, 80))
        for (t in 100L..10_400L step 100) {
            assertNull(tick(t, if (t % 1_000 < 500) 75 else 76), "unexpected restart at $t")
        }
        // A sustained excess resumes even if the driver never crossed a second, higher threshold.
        assertNull(tick(10_500, 76))
        assertNotNull(tick(12_000, 76))
    }

    @Test
    fun `only the same radar waits for a steady excess and a last reminder is still possible`() {
        val b = DangerBeeps()
        assertNotNull(b.next(0, 0, 300.0, 22.0, "A"))
        b.belowThreshold(700)
        assertNull(b.next(1_400, 1_400, 270.0, 22.0, "A"))
        assertNull(b.next(2_800, 2_800, 240.0, 22.0, "A"))
        assertNotNull(b.next(2_900, 2_800, 240.0, 22.0, "A"))
        assertNotNull(b.next(4_000, 4_000, 90.0, 22.0, "A"))
        b.belowThreshold(4_100)
        assertNotNull(b.next(4_600, 4_600, 100.0, 22.0, "B"))
        b.belowThreshold(5_000)
        assertNull(b.next(6_500, 6_500, 58.0, 22.0, "B"))
        assertNotNull(b.next(6_600, 6_500, 58.0, 22.0, "B"))
        b.belowThreshold(6_700)
        assertNull(b.next(7_200, 7_200, 45.0, 22.0, "B"))
        assertNull(b.next(8_900, 8_900, 0.0, 22.0, "B"))
    }

    @Test
    fun `a fresh excess after five seconds below the threshold is immediate`() {
        val b = DangerBeeps()
        assertNotNull(b.next(0, 0, 400.0, 22.0, "A"))
        b.belowThreshold(1_000)
        assertNotNull(b.next(6_000, 6_000, 280.0, 22.0, "A"))
    }

    @Test
    fun `no beep once the alert has not been seen for a while`() {
        val b = DangerBeeps()
        assertNotNull(b.next(10_000, 10_000, 100.0, 10.0, "A"))
        assertNull(b.next(10_000 + DangerBeeps.STALE_MS + 100, 10_000, 100.0, 10.0, "A"))
        // A clock that jumped back does not beep either.
        assertNull(b.next(5_000, 10_000, 100.0, 10.0, "A"))
    }
}
