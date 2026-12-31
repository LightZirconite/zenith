package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DangerBeepsTest {
    /** Beeps over [ms], asked every tick, with one fix a second from [startM] at [speedMps]. */
    private fun beeps(ms: Long, startM: Double, speedMps: Double, beeps: DangerBeeps = DangerBeeps(), t0: Long = 1_000_000L) =
        (0..ms step DangerBeeps.TICK_MS).mapNotNull { t ->
            val seen = t / 1_000 * 1_000
            beeps.next(t0 + t, t0 + seen, startM - speedMps * seen / 1000.0, speedMps)?.let { t to it }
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
        val first = assertNotNull(b.next(500, 0, 110.0, 80 / 3.6))
        assertEquals(AlertTone.DANGER, first.tone)
        assertEquals(1f, DangerBeeps.gain(80, 0.0, first.softDb))
        assertTrue(DangerBeeps.gain(30, 0.0, first.softDb) < 1f)
        assertNull(b.next(1_500, 500, 20.0, 80 / 3.6))
    }

    @Test
    fun `no beep once the alert has not been seen for a while`() {
        val b = DangerBeeps()
        assertNotNull(b.next(10_000, 10_000, 100.0, 10.0))
        assertNull(b.next(10_000 + DangerBeeps.STALE_MS + 100, 10_000, 100.0, 10.0))
        // A clock that jumped back does not beep either.
        assertNull(b.next(5_000, 10_000, 100.0, 10.0))
    }
}
