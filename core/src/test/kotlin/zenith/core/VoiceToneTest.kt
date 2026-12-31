package zenith.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceToneTest {
    @Test
    fun `voiced sounds keep the selected bass and treble balance`() {
        val step = 2 * PI / VoiceTone.RATE
        val pcm = ShortArray(VoiceTone.RATE / 5) { i ->
            (8000 * sin(step * i * 160) + 8000 * sin(step * i * 1000) + 800 * sin(step * i * 6000)).roundToInt().toShort()
        }
        // Measure the last 100 ms, after the filters have settled.
        fun amplitude(hz: Int): Double {
            var x = 0.0
            var y = 0.0
            for (i in pcm.size / 2 until pcm.size) {
                x += pcm[i] * cos(step * i * hz)
                y += pcm[i] * sin(step * i * hz)
            }
            return hypot(x, y)
        }
        VoiceTone.shape(pcm)
        assertEquals(2.86, 20 * log10(amplitude(160) / amplitude(1000)), 0.05)
        assertEquals(-0.98, 20 * log10(10 * amplitude(6000) / amplitude(1000)), 0.05)
    }

    @Test
    fun `full scale peaks do not wrap and the next sentence starts silent`() {
        val pcm = ShortArray(4800) { if (it < 2400) Short.MAX_VALUE else Short.MIN_VALUE }
        VoiceTone.shape(pcm)
        assertTrue(pcm.take(2400).all { it.toInt() in 1..32766 })
        assertTrue(pcm.drop(2400).all { it.toInt() in -32766..-1 })
        val silence = ShortArray(4800)
        VoiceTone.shape(silence)
        assertContentEquals(ShortArray(4800), silence)
        VoiceTone.shape(shortArrayOf())
    }
}
