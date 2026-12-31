package zenith.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/** The same flight samples on all three platforms. The UI owns playback and synchronisation. */
object FlightAudio {
    const val HOLD_MS = 250
    const val DIVE_MS = 950
    const val LANDING = 0.66f
    const val JUMP_IMPACT_MS = HOLD_MS + (DIVE_MS * LANDING).toInt()
    const val ENGAGE_MS = 1_500
    const val RECEDE_MS = 800
    const val HOMECOMING_MS = 1_300

    private fun smooth(x: Float): Float {
        val k = x.coerceIn(0f, 1f)
        return k * k * (3 - 2 * k)
    }

    /** Engines, loop, arrival, return, then the four satellite locks. */
    fun samples(index: Int): ShortArray = when (index) {
        0 -> engageWave()
        1 -> humWave()
        2 -> arriveWave()
        3 -> homecomingWave()
        else -> lockWave(LOCK_NOTES[index - 4], index == 7)
    }

    const val RATE = 44_100
    private const val TWO_PI = 2 * PI.toFloat()

    /** Two seconds: every partial of the hum fits a whole number of cycles, so the loop is seamless. */
    const val HUM_SAMPLES = 2 * RATE

    /** E major, rising: E4, G#4, B4, then E5 with its chord. */
    private val LOCK_NOTES = floatArrayOf(329.63f, 415.3f, 493.88f, 659.25f)

    private fun pcm(seconds: Float, sample: (t: Float, noise: Float) -> Float): ShortArray {
        val random = Random(7)
        var low = 0f
        return ShortArray((seconds * RATE).toInt()) { i ->
            // Brown-ish noise: white noise through a one-pole low-pass, the "air" of a rush.
            low += (random.nextFloat() * 2 - 1 - low) * 0.08f
            val v = sample(i.toFloat() / RATE, low * 3f)
            (tanh(v) * 0.9f * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** Engines spooling up: a sweep from deep to mid, air rushing in, rising then letting go. */
    private fun engageWave(): ShortArray {
        val length = ENGAGE_MS / 1_000f
        var phase = 0f
        return pcm(length) { t, noise ->
            val k = t / length
            phase += TWO_PI * (55f + 300f * k * k) / RATE
            val env = smooth(k / 0.75f) * (1f - smooth((k - 0.75f) / 0.25f))
            env * (0.55f * sin(phase) + 0.2f * sin(phase * 2.01f) + noise * (0.15f + 0.6f * k))
        }
    }

    /** The hum of the tunnel: deep partials breathing slowly, a faint shimmer on top. */
    private fun humWave(): ShortArray = pcm(HUM_SAMPLES.toFloat() / RATE) { t, _ ->
        val breath = 1f + 0.3f * sin(TWO_PI * 0.5f * t)
        val w = TWO_PI * t
        0.32f * breath * (sin(w * 55f) + 0.5f * sin(w * 110f) + 0.25f * sin(w * 165f)) + 0.03f * breath * sin(w * 880f)
    }

    /**
     * The arrival, timed on the pictures: at the lock-on a deep tone swells, rising; the rush of
     * the jump rises fast out of it; at the flash a round deep boom, the
     * air settling and a warm chord swelling under it, the whole dying away slowly: an arrival,
     * not a cut.
     */
    private fun arriveWave(): ShortArray {
        val hold = HOLD_MS / 1_000f
        val impact = JUMP_IMPACT_MS / 1_000f
        val length = impact + 3.6f
        var charge = 0f
        var rush = 0f
        var boom = 0f
        return pcm(length) { t, noise ->
            var v = 0f
            if (t < impact + 0.05f) {
                // The lock-on: from the hum's 55 Hz up an octave, swelling at once, then handing over to the rush.
                charge += TWO_PI * (55f + 55f * smooth(t / impact)) / RATE
                val swell = smooth(t / 0.06f) * (0.32f + 0.2f * smooth(t / hold)) * (1f - smooth((t - hold) / (impact - hold)))
                v += swell * (sin(charge) + 0.4f * sin(charge * 2f)) + noise * 0.2f * smooth(t / hold) * (1f - smooth((t - hold) / 0.4f))
                // The rush, starting under the lock-on, gone 50 ms after the flash.
                val k = ((t - hold + 0.15f) / (impact - hold + 0.15f)).coerceIn(0f, 1f)
                if (k > 0f) {
                    rush += TWO_PI * (120f + 900f * k * k * k) / RATE
                    val out = if (t <= impact) 1f else 1f - (t - impact) / 0.05f
                    v += out * k.pow(1.5f) * (0.35f * sin(rush) + noise * 0.9f)
                }
            }
            if (t >= impact) {
                val d = t - impact
                // Pitch dropping from 70 to 35 Hz as it decays: the body of the boom.
                boom += TWO_PI * (35f + 35f * exp(-d / 0.25f)) / RATE
                // A round, deep landing (soft attack), no bell: the air settles, a warm chord carries on.
                v += 1.0f * smooth(d / 0.03f) * exp(-d / 0.9f) * sin(boom)
                v += noise * 0.9f * smooth(d / 0.03f) * exp(-d / 0.35f)
                val w = TWO_PI * d
                val pad = 0.14f * smooth(d / 0.5f) * exp(-d / 1.8f)
                v += pad * (sin(w * 110f) + sin(w * 138.6f) + sin(w * 164.8f) + 0.5f * sin(w * 220f))
            }
            // Last half second: down to silence, never a click.
            v * (1f - smooth((t - (length - 0.5f)) / 0.5f))
        }
    }

    /**
     * The way back: a soft breath of air drifting down with the Earth and the warm chord of
     * home settling in; no impact.
     */
    private fun homecomingWave(): ShortArray {
        val recede = RECEDE_MS / 1_000f
        val length = HOMECOMING_MS / 1_000f + 0.8f
        var sweep = 0f
        return pcm(length) { t, noise ->
            val u = (t / recede).coerceIn(0f, 1f)
            sweep += TWO_PI * (440f - 330f * smooth(u)) / RATE
            val air = smooth(t / 0.12f) * (1f - smooth(u))
            var v = air * (0.18f * sin(sweep) + 0.45f * noise)
            val c = t - 0.35f
            if (c > 0f) {
                val w = TWO_PI * c
                val pad = 0.11f * smooth(c / 0.4f) * exp(-c / 1.2f)
                v += pad * (sin(w * 164.81f) + sin(w * 207.65f) + sin(w * 246.94f) + 0.5f * sin(w * 329.63f))
            }
            v * (1f - smooth((t - (length - 0.6f)) / 0.6f))
        }
    }

    /**
     * A lock: a soft "tac", a short rounded triangle tone falling from the octave onto [hz] in
     * 50 ms, quick attack, gone in about 140 ms, its edge filtered off; no bell, no click. The
     * last one ([chord]) rings a little longer.
     */
    private fun lockWave(hz: Float, chord: Boolean): ShortArray {
        var phase = 0f
        var low = 0f
        val smoothing = 1f - exp(-TWO_PI * 2_400f / RATE)
        val decay = if (chord) 0.07f else 0.045f
        return pcm(if (chord) 0.5f else 0.3f) { t, _ ->
            phase += TWO_PI * hz * (1f + exp(-t / 0.018f)) / RATE
            val turn = (phase / TWO_PI) % 1f
            val triangle = 4f * kotlin.math.abs(turn - 0.5f) - 1f
            low += smoothing * (triangle - low)
            val env = smooth(t / 0.006f) * exp(-t / decay)
            0.5f * env * low
        }
    }
}
