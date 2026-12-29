package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FluidityTest {
    private fun android(api: Int, mb: Long, lowRam: Boolean = false, rating: Int = 0) =
        Fluidity.ofAndroid(api, mb, lowRam, rating)

    @Test
    fun `a recent phone draws everything`() {
        assertEquals(Fluidity.FULL, android(36, 11_300, rating = 35))
        assertEquals(Fluidity.FULL, android(34, 5_600))
        // Left on Android 13, but a good phone.
        assertEquals(Fluidity.FULL, android(33, 7_400))
    }

    @Test
    fun `an ageing or a modest phone is lightened`() {
        assertEquals(Fluidity.LIGHT, android(31, 5_600))
        assertEquals(Fluidity.LIGHT, android(30, 7_400))
        // Sold recently, with 4 GB.
        assertEquals(Fluidity.LIGHT, android(35, 3_700))
        // An old version, yet rated fast by Google.
        assertEquals(Fluidity.FULL, android(31, 7_400, rating = 31))
    }

    @Test
    fun `the oldest and the smallest keep the essentials`() {
        // The author's car screen: Android 10, whatever memory it claims.
        assertEquals(Fluidity.MINIMAL, android(29, 5_700))
        assertEquals(Fluidity.MINIMAL, android(26, 3_700))
        // Recent and cheap: the version alone would have missed it.
        assertEquals(Fluidity.MINIMAL, android(35, 2_800))
        assertEquals(Fluidity.MINIMAL, android(34, 5_600, lowRam = true))
    }

    @Test
    fun `memory not known does not lower anything`() {
        assertEquals(Fluidity.FULL, android(35, 0))
    }

    @Test
    fun `iPhones by their name`() {
        assertEquals(Fluidity.LIGHT, Fluidity.ofIphone("iPhone12,1"))
        assertEquals(Fluidity.LIGHT, Fluidity.ofIphone("iPhone12,8"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("iPhone13,2"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("iPhone18,1"))
        assertEquals(Fluidity.LIGHT, Fluidity.ofIphone("iPad11,6"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("iPad8,9"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("arm64"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone(""))
    }

    @Test
    fun `the driver's choice wins, else the lighter of the two`() {
        val auto = Fluidity.Choice.AUTO
        assertEquals(Fluidity.LIGHT, Fluidity.of(auto, Fluidity.LIGHT, seen = null))
        assertEquals(Fluidity.MINIMAL, Fluidity.of(auto, Fluidity.LIGHT, seen = Fluidity.MINIMAL))
        assertEquals(Fluidity.MINIMAL, Fluidity.of(auto, Fluidity.MINIMAL, seen = Fluidity.LIGHT))
        assertEquals(Fluidity.FULL, Fluidity.of(Fluidity.Choice.FULL, Fluidity.MINIMAL, seen = Fluidity.MINIMAL))
        assertEquals(auto, Fluidity.Choice.of(null))
        assertEquals(auto, Fluidity.Choice.of("GONE"))
        assertEquals(Fluidity.Choice.LIGHT, Fluidity.Choice.of("LIGHT"))
        assertEquals(Fluidity.MINIMAL, Fluidity.MINIMAL.lighter())
    }

    private fun FrameWatch.window(lateShare: Double): Boolean {
        var said = false
        for (i in 0 until FrameWatch.WINDOW) if (frame(if (i < FrameWatch.WINDOW * lateShare) 60.0 else 9.0)) said = true
        return said
    }

    @Test
    fun `a phone that keeps up is left alone`() {
        val watch = FrameWatch()
        repeat(200) { assertFalse(watch.window(0.05)) }
        // A page opening now and then, a busy moment.
        repeat(20) {
            watch.window(0.6)
            repeat(4) { watch.window(0.02) }
        }
        assertFalse(watch.struggling)
    }

    @Test
    fun `a phone that never keeps up is told once`() {
        val watch = FrameWatch()
        repeat(FrameWatch.BAD_WINDOWS - 1) { assertFalse(watch.window(0.5)) }
        assertTrue(watch.window(0.5))
        assertTrue(watch.struggling)
        assertFalse(watch.window(0.5))
    }
}
