package zenith.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Where the driver wants the alerts; [AUTO]: Zenith decides, alert by alert ([SoundRouter]). */
enum class SoundChoice(val label: String) { AUTO("Automatique"), CAR("Voiture"), PHONE("Téléphone") }

/** Where an alert goes out: [SYSTEM] follows the device, the two others are forced. */
enum class SoundOutput { SYSTEM, CAR, PHONE }

/**
 * Which way out for each alert when the phone is linked to the car by Bluetooth. The car only plays
 * the phone when it is set on it: listening to the radio, it stays deaf to an alert sent there, and
 * nobody knows a radar was announced. So the alert follows the music: the phone plays some, it goes
 * to the car with it; the phone plays nothing, its own speaker says it. One way out at a time, voice
 * and beep on the same one: on both, one lags behind the other.
 *
 * Headphones and a helmet's intercom are Bluetooth too, but they are on the driver's ears: always
 * there ([worn]). Android only: an iPhone does not let an app choose while Bluetooth is linked.
 */
class SoundRouter {
    private var lastPlayingMs: Long? = null
    private var last: SoundOutput? = null

    /**
     * [bluetooth]: name of the Bluetooth sound output linked now, null without one. [playing]: the
     * phone plays music; null when nobody can tell because Zenith holds it paused or sounds itself:
     * the alert under way then keeps its way out.
     */
    fun pick(nowMs: Long, choice: SoundChoice, bluetooth: String?, playing: Boolean?): SoundOutput {
        if (bluetooth == null) {
            last = null
            return SoundOutput.SYSTEM
        }
        if (playing == true) lastPlayingMs = nowMs
        val auto = when {
            worn(bluetooth) -> SoundOutput.CAR
            playing == null && last != null -> last!!
            lastPlayingMs?.let { nowMs - it in 0..KEPT_MS } == true -> SoundOutput.CAR
            else -> SoundOutput.PHONE
        }
        last = auto
        return when (choice) {
            SoundChoice.AUTO -> auto
            SoundChoice.CAR -> SoundOutput.CAR
            SoundChoice.PHONE -> SoundOutput.PHONE
        }
    }

    companion object {
        /** Music gone quiet for less than this is only between two songs. */
        private const val KEPT_MS = 5_000L

        private val WORN = listOf(
            "buds", "airpods", "headphone", "headset", "earphone", "earpods", "casque", "écouteur", "ecouteur", "helmet", "intercom",
            "sena", "cardo", "packtalk", "freecom", "interphone", "wh-1000", "wf-1000", "wh-ch", "wf-c", "quietcomfort", "momentum",
            "tour one", "tune 5", "tune 6", "tune 7", "live 6", "elite 8", "freebuds", "liberty", "soundcore", "beats", "shokz", "openrun",
        )

        /** Worn on the ears, by its name: the only thing Android tells without another permission. */
        fun worn(name: String): Boolean = name.lowercase().let { n -> WORN.any(n::contains) }
    }
}

/**
 * How loud an alert sounds for the moment. A car is quiet in town and roars on the motorway: the
 * same beep, right at 110 km/h, startles at 30. Zenith turns its alerts down when the car is slow,
 * never up past what was recorded; the voice half as much, words must be understood. A phone set
 * low is not turned down any more: what is heard stays heard. No microphone: the speed says it all.
 */
object SmartSound {
    /** Never under this output level, in dB of the volume curve ([Loudness.streamDb]). */
    private const val FLOOR_DB = -16.0
    private const val QUIETEST_DB = -9.0
    private const val FULL_KMH = 110

    /** Silence before a sound on Bluetooth, which swallows the first samples: more for a link asleep. */
    private const val LEAD_MS = 300
    private const val ASLEEP_LEAD_MS = 700

    /** Bluetooth stays awake this long after a sound. */
    private const val AWAKE_MS = 1_500L

    /** Decibels for a beep at [speedKmh] (null unknown: full strength), the volume at [streamDb]. */
    fun beepDb(speedKmh: Int?, streamDb: Double): Double {
        if (speedKmh == null) return 0.0
        val wanted = ((speedKmh - FULL_KMH) * 9.0 / 80).coerceIn(QUIETEST_DB, 0.0)
        return max(wanted, min(0.0, FLOOR_DB - streamDb))
    }

    fun voiceDb(speedKmh: Int?, streamDb: Double): Double = beepDb(speedKmh, streamDb) / 2

    /** Gain from 0 to 1. */
    fun gain(db: Double): Float = 10.0.pow(min(db, 0.0) / 20).toFloat()

    /** Silence to play before a sound going out by Bluetooth; [idleMs] since Zenith's last sound there, [playing]: music keeps it awake. */
    fun leadMs(idleMs: Long, playing: Boolean): Int = when {
        idleMs in 0..AWAKE_MS -> 0
        playing -> LEAD_MS
        else -> ASLEEP_LEAD_MS
    }
}
