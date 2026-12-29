package zenith.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StillPictureTest {
    private fun channel(argb: Int, shift: Int) = (argb shr shift) and 0xFF

    @Test
    fun `laid over the map, it gives what the video's two masks give`() {
        val h = 40
        val map = FloatArray(h) { (1 - it / 20f).coerceIn(0f, 1f) }
        val own = FloatArray(h) { ((it - 5) / 20f).coerceIn(0f, 1f) }
        val background = 0xFF102030.toInt()
        val cover = 0xFFE08040.toInt()
        val under = 0xFF55AA22.toInt()
        val out = StillPicture.paint(IntArray(2 * h) { cover }, 2, h, background, across = false, map, own, 0.8f, floatArrayOf(0.1f, 0.3f, 0.5f), 1f)
        for (y in 0 until h) {
            val v = y / (h - 1f)
            val veil = if (v < 0.5f) 0.1f + 0.2f * v * 2 else 0.3f + 0.2f * (v * 2 - 1)
            for (shift in listOf(16, 8, 0)) {
                val bg = channel(background, shift).toFloat()
                // The cover at 0.8, the veil over it, the mask on both, over the background; then the map through its own.
                val veiled = (bg + (channel(cover, shift) - bg) * 0.8f).let { it + (bg - it) * veil }
                val backdrop = bg + (veiled - bg) * own[y]
                val masked = backdrop + (channel(under, shift) - backdrop) * map[y]
                val pixel = out[y * 2]
                val a = channel(pixel, 24) / 255f
                val laid = channel(under, shift) * (1 - a) + channel(pixel, shift) * a
                assertTrue(abs(laid - masked) < 1.5f, "row $y: $laid instead of $masked")
            }
        }
    }

    @Test
    fun `across, the fade follows the width`() {
        val out = StillPicture.paint(IntArray(4 * 2) { -1 }, 4, 2, 0xFF000000.toInt(), across = true, floatArrayOf(1f, 1f, 0.5f, 0f), FloatArray(4) { 1f }, 1f, FloatArray(3), 1f)
        assertEquals(listOf(0, 0, 128, 255), out.take(4).map { channel(it, 24) })
        assertEquals(out.take(4), out.drop(4))
    }

    @Test
    fun `small, in the shape of its place`() {
        assertEquals(88 to 192, StillPicture.size(1080, 2340))
        assertEquals(192 to 96, StillPicture.size(2000, 1000))
        assertEquals(1 to 1, StillPicture.size(0, 50))
    }
}
