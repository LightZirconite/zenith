package zenith.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import zenith.core.RideWatch.Place

class RideWatchTest {
    private val min = 60_000L

    private fun at(y: Double, ms: Long, accuracy: Double? = 30.0, kmh: Double? = null) = Place(Sim.ll(0.0, y), ms, accuracy, kmh)

    @Test
    fun `a car is known by its speed or by the way done`() {
        assertTrue(RideWatch.riding(at(0.0, 0, kmh = 50.0), null))
        // Two places 1.5 km and 2 min apart, no speed given.
        assertTrue(RideWatch.riding(at(1_500.0, 2 * min), at(0.0, 0)))
        // The first place alone, without a speed: not known yet.
        assertFalse(RideWatch.riding(at(1_500.0, 2 * min), null))
    }

    @Test
    fun `a walk, a run and a bicycle are no ride`() {
        assertFalse(RideWatch.riding(at(250.0, 3 * min, kmh = 5.0), at(0.0, 0)))
        assertFalse(RideWatch.riding(at(600.0, 3 * min, kmh = 12.0), at(0.0, 0)))
        assertFalse(RideWatch.riding(at(1_100.0, 3 * min, kmh = 24.0), at(0.0, 0)))
    }

    @Test
    fun `a position that jumps is no ride`() {
        // Another cell tower: 1.2 km in a minute, to 800 m.
        assertFalse(RideWatch.riding(at(1_200.0, min, accuracy = 800.0), at(0.0, 0)))
        // 40 km in a minute.
        assertFalse(RideWatch.riding(at(40_000.0, min), at(0.0, 0)))
        // Too close in time for the positions' own error, or too far for an average.
        assertFalse(RideWatch.riding(at(300.0, 5_000), at(0.0, 0)))
        assertFalse(RideWatch.riding(at(60_000.0, 60 * min), at(0.0, 0)))
        // A speed given with a vague position.
        assertFalse(RideWatch.riding(at(0.0, 0, accuracy = 1_500.0, kmh = 60.0), null))
    }

    @Test
    fun `a long rest ends the trip before, and leaving a false start allows another`() {
        assertFalse(RideWatch.rested(0, 100 * min))
        assertFalse(RideWatch.rested(min, 40 * min))
        assertTrue(RideWatch.rested(min, 50 * min))
        assertFalse(RideWatch.away(at(0.0, 0), at(420.0, 5 * min)))
        assertTrue(RideWatch.away(at(0.0, 0), at(500.0, 5 * min)))
        assertFalse(RideWatch.away(at(0.0, 0), at(1_000.0, 5 * min, accuracy = 900.0)))
    }
}
