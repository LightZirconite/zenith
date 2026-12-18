package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import zenith.core.Puck.Look

class PuckTest {
    @Test
    fun `an arrow on the move, a dot when still, no flicker in between`() {
        assertEquals(Look.ARROW, Puck.look(50, headingKnown = true, was = Look.DOT))
        assertEquals(Look.DOT, Puck.look(0, headingKnown = true, was = Look.ARROW))
        // Between the two thresholds: what it was.
        assertEquals(Look.ARROW, Puck.look(5, headingKnown = true, was = Look.ARROW))
        assertEquals(Look.DOT, Puck.look(5, headingKnown = true, was = Look.DOT))
        assertEquals(Look.ARROW, Puck.look(Puck.ARROW_FROM_KMH, headingKnown = true, was = Look.DOT))
        assertEquals(Look.DOT, Puck.look(Puck.DOT_UNDER_KMH - 1, headingKnown = true, was = Look.ARROW))
    }

    @Test
    fun `no way known yet is a dot, an unknown speed keeps the look`() {
        assertEquals(Look.DOT, Puck.look(60, headingKnown = false, was = Look.ARROW))
        assertEquals(Look.ARROW, Puck.look(null, headingKnown = true, was = Look.ARROW))
        assertEquals(Look.DOT, Puck.look(null, headingKnown = true, was = Look.DOT))
    }

    @Test
    fun `the last known position stands in only when recent`() {
        assertTrue(Puck.lastKnownUsable(0))
        assertTrue(Puck.lastKnownUsable(3_600_000))
        assertFalse(Puck.lastKnownUsable(Puck.LAST_KNOWN_MAX_AGE_MS + 1))
        assertFalse(Puck.lastKnownUsable(-5_000))
    }

    @Test
    fun `flat in the hand the beam follows the top of the phone`() {
        assertEquals(0.0, Compass.facing(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))!!, 1e-9)
        // Top towards the east.
        assertEquals(90.0, Compass.facing(doubleArrayOf(0.0, 1.0, 0.0, -1.0, 0.0, 0.0, 0.0, 0.0, 1.0))!!, 1e-9)
    }

    @Test
    fun `upright in a mount the beam follows the back of the phone`() {
        // Top up, back towards the south.
        assertEquals(180.0, Compass.facing(doubleArrayOf(-1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0, 0.0))!!, 1e-9)
    }

    @Test
    fun `tilting the phone up never turns the beam`() {
        for (deg in 0..90 step 5) {
            val a = deg * kotlin.math.PI / 180
            val c = kotlin.math.cos(a)
            val s = kotlin.math.sin(a)
            // Top towards the north, raised by [deg]: Y = (0, c, s), Z = (0, -s, c).
            val r = doubleArrayOf(1.0, 0.0, 0.0, 0.0, c, -s, 0.0, s, c)
            assertEquals(0.0, Compass.facing(r)!!.let { if (it > 180) it - 360 else it }, 1e-6, "at $deg°")
        }
    }

    @Test
    fun `unreadable rotations give no beam`() {
        assertNull(Compass.facing(doubleArrayOf(1.0, 2.0)))
    }

    @Test
    fun `easing goes the short way round`() {
        val eased = Compass.ease(350.0, 10.0, dtMs = 150)
        assertTrue(eased > 350.0 || eased < 10.0, "$eased")
        assertEquals(10.0, Compass.ease(null, 10.0, dtMs = 16), 1e-9)
        assertEquals(12.0, Compass.trueNorth(10.0, 2.0), 1e-9)
        assertEquals(359.0, Compass.trueNorth(1.0, -2.0), 1e-9)
    }
}
