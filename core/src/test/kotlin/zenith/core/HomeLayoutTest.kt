package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeLayoutTest {
    /** Small phone, common phone, car screen, tablet, big tablet, long and thin car screen. */
    private val across = listOf(568f to 300f, 800f to 330f, 1024f to 560f, 1180f to 780f, 1366f to 980f, 1280f to 400f)

    @Test
    fun `lying down, the column and the logo fit side by side`() {
        for ((w, h) in across) {
            val home = HomeLayout.across(w, h)
            // The arc, centred in what the column leaves, breathing (4 %) included.
            val arc = home.logo * HomeLayout.ARC * 1.04f
            assertTrue(home.margin + home.column + arc * 1.2f <= w, "$w x $h")
            assertTrue(arc * 1.2f <= h, "$w x $h")
        }
    }

    @Test
    fun `lying down, the name, the last trip, a banner and the bar fit one above the other`() {
        // The trip takes the radars line's place on a low screen.
        val trip = 98f
        val banner = 56f
        for ((w, h) in across) {
            val home = HomeLayout.across(w, h)
            val radars = if (home.low) 0f else 30f
            assertTrue(home.title * 1.2f + radars + trip + 14f + home.bar + banner <= h + 24f, "$w x $h")
        }
    }

    @Test
    fun `only a tablet has the room for everything`() {
        assertTrue(HomeLayout.across(800f, 330f).low)
        assertFalse(HomeLayout.across(1180f, 780f).low)
    }

    @Test
    fun `upright, the logo grows with the screen, the phone's is unchanged`() {
        assertEquals(232f, HomeLayout.upright(411f, 860f).logo.coerceAtMost(232f))
        assertEquals(44f, HomeLayout.upright(360f, 640f).title)
        assertTrue(HomeLayout.upright(800f, 1180f).logo > 300f)
        assertTrue(HomeLayout.upright(800f, 1180f).title > 55f)
    }
}
