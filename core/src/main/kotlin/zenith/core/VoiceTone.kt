package zenith.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Claire's voice only, after joining the recordings and before applying the driving volume. */
object VoiceTone {
    const val RATE = 48_000

    fun shape(samples: ShortArray) {
        shape(samples.size, { samples[it] }, { i, value -> samples[i] = value })
    }

    /** Also works directly on the iPhone's mono Int16 buffer, without a Swift call per sample. */
    internal inline fun shape(size: Int, read: (Int) -> Short, write: (Int, Short) -> Unit) {
        val bass = Shelf(380, 3.0, high = false)
        val treble = Shelf(3200, -1.0, high = true)
        val softer = Shelf(3000, -4.0, high = true)
        val deEsser = DeEsser()
        val filtered = FloatArray(size)
        var before = 0.0
        var after = 0.0
        var peak = 0.0
        for (i in filtered.indices) {
            val x = read(i).toDouble()
            val warm = treble.step(bass.step(x))
            val y = warm + deEsser.amount(x) * (softer.step(warm) - warm)
            filtered[i] = y.toFloat()
            before += x * x
            after += y * y
            peak = maxOf(peak, abs(y))
        }
        if (after == 0.0) return
        // One gain for the whole sentence: preserve its RMS unless a peak would clip.
        val gain = minOf(sqrt(before / after), 32766.0 / peak)
        for (i in filtered.indices) write(i, (filtered[i] * gain).roundToInt().toShort())
    }

    /** Rapid sample changes dominate on "s" and "ch". Ease off on vowels and quiet breaths. */
    internal class DeEsser {
        private var previous = 0.0
        private var power = 0.0
        private var brightness = 0.0
        private var mix = 0.0

        fun amount(x: Double): Double {
            val delta = x - previous
            previous = x
            // 3 ms mean squares. Start near 2.2 kHz, fully active around 4.7 kHz.
            power += (x * x - power) / 144
            brightness += (delta * delta - brightness) / 144
            val target = ((brightness - 0.08 * power) / (0.28 * power + 870.0 * 870.0)).coerceIn(0.0, 1.0)
            // 2 ms attack, 15 ms release, no lookahead or delay.
            mix += (target - mix) / if (target > mix) 96 else 720
            return mix
        }
    }

    /** Unit-slope biquad shelf. Filter state is local to one sentence. */
    internal class Shelf(hz: Int, db: Double, high: Boolean) {
        private val a = 10.0.pow(db / 40.0)
        private val w = 2 * PI * hz / RATE
        private val sign = if (high) -1 else 1
        private val k = sign * cos(w)
        private val v = sqrt(2 * a) * sin(w)
        private val p = a + 1
        private val m = a - 1
        private val a0 = p + m * k + v
        private val b0 = a * (p - m * k + v) / a0
        private val b1 = 2 * sign * a * (m - p * k) / a0
        private val b2 = a * (p - m * k - v) / a0
        private val a1 = -2 * sign * (m + p * k) / a0
        private val a2 = (p + m * k - v) / a0
        private var s = 0.0
        private var t = 0.0

        fun step(x: Double): Double {
            val y = b0 * x + s
            s = b1 * x - a1 * y + t
            t = b2 * x - a2 * y
            return y
        }
    }
}
