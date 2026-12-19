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

    @Test
    fun `the screen follows the moment without shaking`() {
        var scene = Cockpit.Scene.STOPPED
        val speeds = listOf(0, 5, 10, 14, 15, 50, 99, 100, 90, 85, 84, 20, 10, 6, 5, 12)
        val seen = speeds.map { scene = Cockpit.scene(it, alerting = false, was = scene); scene }
        val s = Cockpit.Scene.STOPPED
        val r = Cockpit.Scene.ROAD
        val f = Cockpit.Scene.FAST
        assertEquals(listOf(s, s, s, s, r, r, r, f, f, f, r, r, r, r, s, s), seen)
    }

    @Test
    fun `an alert takes the screen, then the road comes back by the speed`() {
        assertEquals(Cockpit.Scene.ALERT, Cockpit.scene(0, alerting = true, was = Cockpit.Scene.STOPPED))
        assertEquals(Cockpit.Scene.ALERT, Cockpit.scene(null, alerting = true, was = Cockpit.Scene.FAST))
        assertEquals(Cockpit.Scene.FAST, Cockpit.scene(120, alerting = false, was = Cockpit.Scene.ALERT))
        assertEquals(Cockpit.Scene.STOPPED, Cockpit.scene(0, alerting = false, was = Cockpit.Scene.ALERT))
        assertEquals(Cockpit.Scene.ROAD, Cockpit.scene(null, alerting = false, was = Cockpit.Scene.ALERT))
        // No speed (GPS lost): the screen stays as it was.
        assertEquals(Cockpit.Scene.FAST, Cockpit.scene(null, alerting = false, was = Cockpit.Scene.FAST))
    }

    @Test
    fun `the speed grows and the player thins as the car goes faster`() {
        val bySpeed = listOf(Cockpit.Scene.STOPPED, Cockpit.Scene.ROAD, Cockpit.Scene.FAST)
        assertEquals(bySpeed.map { it.ring }.sorted(), bySpeed.map { it.ring })
        assertEquals(listOf(Cockpit.Player.BIG, Cockpit.Player.SLIM, Cockpit.Player.MINI), bySpeed.map { it.player })
        // Fast or near a radar: nothing to touch by accident but a small Stop.
        assertEquals(listOf(true, true, false, false), Cockpit.Scene.entries.map { it.fullActions })
        assertEquals(Cockpit.Player.MINI, Cockpit.Scene.ALERT.player)
    }
}
