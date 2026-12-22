package zenith.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MovesTest {
    /** Where a spring started at 0 toward 1 is after [t] seconds. */
    private fun at(s: Moves.Spring, t: Double): Double {
        val w = 2 * PI / s.response
        val z = s.damping.toDouble()
        if (z >= 1.0) return 1 - exp(-w * t) * (1 + w * t)
        val wd = w * sqrt(1 - z * z)
        return 1 - exp(-z * w * t) * (cos(wd * t) + z * w / wd * sin(wd * t))
    }

    private fun peak(s: Moves.Spring) = (0..3_000).maxOf { at(s, it / 1_000.0) }

    private fun settledMs(s: Moves.Spring) = (0..3_000).last { abs(1 - at(s, it / 1_000.0)) > 0.02 }

    @Test
    fun `the stiffness is the response seen by Compose`() {
        // Critically damped, response 0.45 s: SwiftUI's push, Compose's stiffness 195.
        assertEquals(194.96f, Moves.Spring(0.45f, 1f).stiffness, 0.1f)
        assertEquals(5, Moves.ALL.size)
    }

    @Test
    fun `what glides never passes its place, what arrives barely does`() {
        assertTrue(peak(Moves.GLIDE) <= 1.0)
        assertTrue(peak(Moves.DRIFT) <= 1.0)
        assertTrue(peak(Moves.TOUCH) < 1.01)
        assertTrue(peak(Moves.ARRIVE) in 1.005..1.03)
        assertTrue(peak(Moves.POP) in 1.05..1.15)
    }

    @Test
    fun `everything under the finger is in place within half a second`() {
        assertTrue(settledMs(Moves.TOUCH) < 300)
        assertTrue(settledMs(Moves.GLIDE) < 450)
        assertTrue(settledMs(Moves.ARRIVE) < 500)
        assertTrue(settledMs(Moves.POP) < 500)
    }

    @Test
    fun `a thing is sharp before it is whole`() {
        assertTrue(Moves.MIST_MS < Moves.FADE_IN_MS)
        assertTrue(Moves.MIST_MIN < Moves.MIST / 10)
    }

    @Test
    fun `a screen's parts follow one another, the late ones together`() {
        assertEquals(0, Moves.turnMs(0))
        assertEquals(40, Moves.turnMs(1))
        assertEquals(Moves.turnMs(7), Moves.turnMs(30))
        assertTrue(Moves.turnMs(30) <= 300)
        assertTrue(Moves.FADE_OUT_MS < Moves.FADE_IN_MS)
    }

    @Test
    fun `what is heavy waits for the end of a change of screen`() {
        for (s in listOf(Moves.GLIDE, Moves.ARRIVE)) assertTrue(settledMs(s) < Moves.SETTLE_MS)
        assertTrue(Moves.FADE_OUT_MS < Moves.SETTLE_MS)
    }
}
