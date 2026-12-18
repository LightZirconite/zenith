package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CockpitTest {
    @Test
    fun `map first, music grows when slow and the map takes over from town speeds`() {
        assertEquals(1f, Cockpit.musicBySpeed(0, canvasFirst = false))
        assertEquals(1f, Cockpit.musicBySpeed(8, canvasFirst = false))
        assertEquals(0f, Cockpit.musicBySpeed(40, canvasFirst = false))
        assertEquals(0f, Cockpit.musicBySpeed(130, canvasFirst = false))
        assertEquals(0f, Cockpit.musicBySpeed(null, canvasFirst = false))
        // Smooth and always shrinking in between.
        var last = 1f
        for (v in 8..40) {
            val k = Cockpit.musicBySpeed(v, canvasFirst = false)
            assertTrue(k <= last, "at $v km/h")
            last = k
        }
        assertEquals(0.5f, Cockpit.musicBySpeed(24, canvasFirst = false), 0.01f)
    }

    @Test
    fun `canvas first, the music keeps most of the screen at any speed`() {
        assertEquals(1f, Cockpit.musicBySpeed(0))
        assertEquals(Cockpit.MUSIC_ON_ROAD, Cockpit.musicBySpeed(40))
        assertEquals(Cockpit.MUSIC_ON_ROAD, Cockpit.musicBySpeed(130))
        assertEquals(Cockpit.MUSIC_ON_ROAD, Cockpit.musicBySpeed(null))
        assertTrue(Cockpit.musicBySpeed(130) > 0.5f)
        var last = 1f
        for (v in 8..40) {
            val k = Cockpit.musicBySpeed(v)
            assertTrue(k <= last, "at $v km/h")
            last = k
        }
    }

    @Test
    fun `an alert, a section or a hazard gives the map back`() {
        assertEquals(0f, Cockpit.music(0, canvasFirst = true, alerting = true))
        assertEquals(0f, Cockpit.music(110, canvasFirst = false, alerting = true))
        assertEquals(Cockpit.MUSIC_ON_ROAD, Cockpit.music(110, canvasFirst = true, alerting = false))
        assertFalse(Cockpit.alerting(null))
    }

    @Test
    fun `buttons step back on the road without flickering in town`() {
        var cruising = false
        val speeds = listOf(0, 10, 20, 29, 31, 25, 15, 13, 12, 20, 29, 30)
        val seen = speeds.map { cruising = Cockpit.cruising(it, cruising); cruising }
        assertEquals(listOf(false, false, false, false, true, true, true, true, false, false, false, true), seen)
        assertTrue(Cockpit.cruising(null, true))
    }
}
