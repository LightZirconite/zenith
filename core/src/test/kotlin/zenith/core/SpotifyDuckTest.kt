package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpotifyDuckTest {
    private fun duck(
        type: String? = "Automobile",
        volume: Boolean = true,
        playing: Boolean = true,
        premium: Boolean? = true,
    ) = SpotifyDuck.shouldDuck(type, volume, playing, premium)

    @Test
    fun `music on the car or a speaker is lowered`() {
        assertTrue(duck())
        assertTrue(duck(type = "Speaker"))
        assertTrue(duck(type = null))
    }

    @Test
    fun `a phone is left to the system's own ducking, whatever its name`() {
        assertFalse(duck(type = "Smartphone"))
        assertFalse(duck(type = "smartphone"))
    }

    @Test
    fun `nothing to lower without volume, music or Premium`() {
        assertFalse(duck(volume = false))
        assertFalse(duck(playing = false))
        assertFalse(duck(premium = false))
        // Unknown yet: tried, Spotify's answer tells.
        assertTrue(duck(premium = null))
    }

    @Test
    fun `music elsewhere is paused, volume commands or not, a phone only when asked`() {
        assertTrue(SpotifyDuck.shouldPause("Automobile", playing = true, premium = null))
        assertFalse(SpotifyDuck.shouldPause("Automobile", playing = false, premium = true))
        assertFalse(SpotifyDuck.shouldPause("Automobile", playing = true, premium = false))
        assertFalse(SpotifyDuck.shouldPause("Smartphone", playing = true, premium = true))
        assertTrue(SpotifyDuck.shouldPause("Smartphone", playing = true, premium = true, phoneToo = true))
    }

    @Test
    fun `paused music plays again unless it moved elsewhere`() {
        assertTrue(SpotifyDuck.shouldResume("car", activeOn = "car"))
        // No answer from Spotify: tried, silence would last.
        assertTrue(SpotifyDuck.shouldResume("car", activeOn = null))
        assertFalse(SpotifyDuck.shouldResume("car", activeOn = "kitchen"))
    }

    @Test
    fun `ducked to a quarter, never below the floor nor above the volume`() {
        assertEquals(20, SpotifyDuck.duckedVolume(80))
        assertEquals(25, SpotifyDuck.duckedVolume(100))
        assertEquals(10, SpotifyDuck.duckedVolume(30))
        assertEquals(6, SpotifyDuck.duckedVolume(6))
        assertEquals(0, SpotifyDuck.duckedVolume(0))
        assertEquals(25, SpotifyDuck.duckedVolume(140))
    }

    @Test
    fun `the volume goes back unless the driver changed it`() {
        assertEquals(80, SpotifyDuck.restoreVolume(before = 80, duckedTo = 20, now = 20))
        assertEquals(80, SpotifyDuck.restoreVolume(before = 80, duckedTo = 20, now = null))
        assertNull(SpotifyDuck.restoreVolume(before = 80, duckedTo = 20, now = 45))
        assertNull(SpotifyDuck.restoreVolume(before = 6, duckedTo = 6, now = 6))
    }

    @Test
    fun `the way back up is a short fade ending on the volume`() {
        assertEquals(listOf(33, 44, 51, 54), SpotifyDuck.rampUp(15, 54))
        assertEquals(listOf(11), SpotifyDuck.rampUp(10, 11))
        assertEquals(emptyList(), SpotifyDuck.rampUp(40, 40))
        assertEquals(emptyList(), SpotifyDuck.rampUp(40, 20))
        for (from in 0..100) for (to in from..100) {
            val ramp = SpotifyDuck.rampUp(from, to)
            if (to > from) assertEquals(to, ramp.last())
            assertEquals(ramp.sorted().distinct(), ramp)
            assertTrue(ramp.size <= 4)
        }
    }
}
