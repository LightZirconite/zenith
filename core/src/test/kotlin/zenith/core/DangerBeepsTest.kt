package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DangerBeepsTest {
    /** Beep times over [ms], asked every tick, with one fix a second from [startM] at [speedMps]. */
    private fun beeps(ms: Long, startM: Double, speedMps: Double, fixEveryMs: Long = 1_000): List<Long> {
        val b = DangerBeeps()
        val t0 = 1_000_000L
        return (0..ms step DangerBeeps.TICK_MS).filter { t ->
            val seen = t / fixEveryMs * fixEveryMs
            b.due(t0 + t, t0 + seen, startM - speedMps * seen / 1000.0, speedMps)
        }
    }

    @Test
    fun `two beeps a second under 200 m, with one fix a second`() {
        val times = beeps(4_000, startM = 150.0, speedMps = 14.0)
        assertEquals(listOf(0L, 500, 1_000, 1_500, 2_000, 2_500, 3_000, 3_500, 4_000), times)
    }

    @Test
    fun `the rhythm quickens as the radar comes nearer`() {
        // 25 m/s from 700 m: every 2 s down to 500 m, every second down to 200 m, then twice a second.
        val times = beeps(24_000, startM = 700.0, speedMps = 25.0)
        val gaps = times.zipWithNext { a, b -> b - a }
        assertEquals(gaps.sortedDescending(), gaps, "gaps only shrink: $gaps")
        assertEquals(setOf(2_000L, 1_000L, 500L), gaps.toSet())
        // Between two fixes the radar comes nearer: the fast rhythm starts when the car is at 200 m, not a fix later.
        val firstFast = times[gaps.indexOf(500L)]
        assertTrue(700.0 - 25.0 * firstFast / 1000.0 in 175.0..212.5, "fast from $firstFast ms")
    }

    @Test
    fun `no beep once the alert has not been seen for a while`() {
        val b = DangerBeeps()
        assertTrue(b.due(10_000, 10_000, 100.0, 10.0))
        assertTrue(!b.due(10_000 + DangerBeeps.STALE_MS + 100, 10_000, 100.0, 10.0))
        // A clock that jumped back does not beep either.
        assertTrue(!b.due(5_000, 10_000, 100.0, 10.0))
    }
}
