package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpeedStabilizerTest {
    @Test fun roadKeepsItsOwnPaceAndRecoversIfTheReceiverClockResets() {
        assertEquals(false, SpeedStabilizer.pipelineDue(1000, 1000))
        assertEquals(false, SpeedStabilizer.pipelineDue(1899, 1000))
        assertEquals(true, SpeedStabilizer.pipelineDue(1900, 1000))
        assertEquals(true, SpeedStabilizer.pipelineDue(999, 1000))
    }

    /** A fix [t] seconds in, [northM] meters north of the start. */
    private fun fix(speedKmh: Double?, accuracy: Double = 5.0, t: Double = 0.0, northM: Double = 0.0) =
        GpsFix((t * 1000).toLong(), LatLon(45.0 + northM / 111_195.0, 5.0), accuracy, speedKmh?.let { it / 3.6 })

    /** Past the first seconds, standing still. */
    private fun settled(): SpeedStabilizer = SpeedStabilizer().also {
        it.update(fix(0.0, t = -5.0), 0.0)
        it.update(fix(0.0, t = -1.0), 0.0)
    }

    @Test
    fun `nothing is shown until the GPS is accurate`() {
        val s = SpeedStabilizer()
        assertNull(s.update(fix(6.0, accuracy = 80.0), 0.0))
        assertNull(s.update(fix(3.0, accuracy = 45.0), 0.0))
        assertEquals(0, s.update(fix(0.5), 0.0))
    }

    @Test
    fun `parked car jitter reads 0`() {
        val s = settled()
        val shown = listOf(0.0, 1.2, 3.8, 0.4, 4.6, 2.0, 1.0).mapIndexed { i, v -> s.update(fix(v, t = i.toDouble()), 0.0) }
        assertEquals(List(7) { 0 }, shown)
    }

    @Test
    fun `driving off and stopping`() {
        val s = settled()
        val shown = listOf(0.0, 8.0, 20.0, 30.0, 30.0, 10.0, 2.0, 0.0, 0.0).mapIndexed { i, v -> s.update(fix(v, t = i.toDouble()), 0.0) }
        assertEquals(listOf(0, 8, 20, 30, 30, 10, 0, 0, 0), shown)
    }

    @Test
    fun `a poor fix is smoothed`() {
        val s = settled()
        assertEquals(50, s.update(fix(50.0, t = 0.0), 0.0))
        assertEquals(62, s.update(fix(70.0, accuracy = 40.0, t = 1.0), 0.0))
    }

    @Test
    fun `falls back to the filtered speed without Doppler`() {
        val s = settled()
        assertEquals(90, s.update(fix(null), 25.0))
    }

    @Test
    fun `a phone still at the start reads 0 while the satellites settle`() {
        val s = SpeedStabilizer()
        // Doppler noise of a cold GPS, the position wandering a little: not a car.
        val noise = listOf(18.0, 12.0, 20.0, 7.0)
        val shown = noise.mapIndexed { i, v -> s.update(fix(v, accuracy = 12.0, t = i.toDouble(), northM = (i % 2) * 3.0), 0.0) }
        assertEquals(List(4) { 0 }, shown)
        // Settled: the real speed, 0.
        assertEquals(0, s.update(fix(1.0, t = 4.5), 0.0))
    }

    @Test
    fun `a car already rolling at the start is shown within two seconds`() {
        val s = SpeedStabilizer()
        // 50 km/h = 13.9 m a second, and the positions go that way.
        val shown = (0..3).map { i -> s.update(fix(50.0, t = i.toDouble(), northM = i * 13.9), 0.0) }
        assertEquals(listOf(0, 0, 50, 50), shown)
    }
}
