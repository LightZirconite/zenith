package zenith.core

/**
 * The three vibrations of the driving-test practice, told apart by their number of pulses (the
 * only thing an iPhone in a pocket can vary: its system vibration has one length and strength).
 */
enum class Buzz(val pulses: Int, val title: String, val meaning: String) {
    /** A junction, a sign, a danger of the road or a radar ahead. */
    INFO(1, "Une vibration", "Un carrefour, un stop, un feu, un rond-point, un danger ou un radar arrive."),
    /** Priority to the right ahead: the trap of the test. */
    PRIORITY(2, "Deux vibrations", "Une priorité à droite arrive."),
    /** Over the limit (from 3 km/h over, the limit being sure). */
    SPEED(3, "Trois vibrations", "Tu roules trop vite."),
}

/** How strong the practice's vibrations are (Réglages > Entraînement au permis). */
enum class BuzzStrength(val label: String) {
    LIGHT("Légère"),
    MEDIUM("Moyenne"),
    STRONG("Forte"),
}

/**
 * The pulses of a [Buzz], shared by Android (a waveform) and the iPhone (Core Haptics while
 * Zenith is in front). A phone without amplitude control only feels the length, so both grow
 * with the strength.
 */
object BuzzPattern {
    /** Pause between two pulses: two pulses must be felt apart through a pocket. */
    const val GAP_MS = 180L
    /**
     * Pause between two pulses of the iPhone's system vibration (Zenith in the background, screen
     * locked: its only vibration), which lasts about 400 ms and cannot be shortened.
     */
    const val SYSTEM_GAP_MS = 650L

    fun pulseMs(strength: BuzzStrength): Long = when (strength) {
        BuzzStrength.LIGHT -> 55L
        BuzzStrength.MEDIUM -> 80L
        BuzzStrength.STRONG -> 120L
    }

    /** Amplitude from 1 to 255 (Android). */
    fun amplitude(strength: BuzzStrength): Int = when (strength) {
        BuzzStrength.LIGHT -> 90
        BuzzStrength.MEDIUM -> 160
        BuzzStrength.STRONG -> 255
    }

    /** Intensity from 0 to 1 (Core Haptics). */
    fun intensity(strength: BuzzStrength): Double = amplitude(strength) / 255.0

    /** Android waveform: pause, pulse, pause, pulse… (ms), starting at once. */
    fun timingsMs(buzz: Buzz, strength: BuzzStrength): LongArray {
        val out = LongArray(buzz.pulses * 2)
        for (k in 0 until buzz.pulses) {
            out[2 * k] = if (k == 0) 0L else GAP_MS
            out[2 * k + 1] = pulseMs(strength)
        }
        return out
    }

    /** Amplitudes matching [timingsMs]: silent pauses, pulses at [amplitude]. */
    fun amplitudes(buzz: Buzz, strength: BuzzStrength): IntArray =
        IntArray(buzz.pulses * 2) { if (it % 2 == 1) amplitude(strength) else 0 }

    /** Start of each pulse (ms from the first), for Core Haptics or a timer. */
    fun startsMs(buzz: Buzz, strength: BuzzStrength, system: Boolean = false): List<Long> {
        val step = if (system) SYSTEM_GAP_MS else pulseMs(strength) + GAP_MS
        return List(buzz.pulses) { it * step }
    }
}

/** Whether the road data has the practice's junctions (tiles made before them have none). */
object PracticeData {
    fun covered(network: RoadNetwork?): Boolean = network?.segments?.any { it.junctions.isNotEmpty() } == true
}

/** The next thing ahead in practice, shown on its screen: [label] in [distanceM] by the road. */
data class PracticeCue(val label: String, val distanceM: Double, val buzz: Buzz)

/**
 * What the practice adds to a snapshot: the next cue ahead, the vibrations to play now, and
 * [noJunctions] when the roads loaded have no junctions (data made before them): only the
 * dangers, the radars and the speed vibrate then, which the screen says.
 */
data class PracticeStatus(val next: PracticeCue?, val buzzes: List<Buzz>, val noJunctions: Boolean = false)

/**
 * Driving-test practice: the phone in a pocket, no sound, a light vibration a few seconds before
 * each junction (stop, give way, lights, roundabout, priority to the right, junction without a
 * sign mapped), each danger of the road, each radar, and when the car goes too fast.
 *
 * Only on the road the driver most likely follows, in its direction, once each, about [AHEAD_S]
 * ahead ([rangeM]): closer than the radars' alerts, as a town's junctions come every 50 to 100 m.
 * Never two vibrations closer than [MIN_GAP_MS] (they would be felt as one): the next waits, and
 * one that waited too long ([STALE_MS]) is dropped. Nothing new while the car stands still.
 */
class PracticeWatch {
    private class Said(val key: String, val label: String, val at: LatLon, val ms: Long)
    private class Found(val key: String, val label: String, val buzz: Buzz, val distanceM: Double, val at: LatLon)
    private class Waiting(val buzz: Buzz, val sinceMs: Long)

    private val said = ArrayList<Said>()
    private val waiting = ArrayList<Waiting>()
    private var lastBuzzMs: Long? = null
    private var checked: RoadNetwork? = null
    private var noJunctions = false

    /**
     * [path]: the road ahead; [moving]: the car really drives; [events]: this fix's alerts (a
     * radar announced, a spoken overspeed warning); [network]: the roads loaded (none yet: not
     * said to lack junctions).
     */
    fun step(
        nowMs: Long,
        path: List<HorizonStep>,
        moving: Boolean,
        speedKmh: Double,
        events: List<AlertEvent>,
        network: RoadNetwork? = null,
    ): PracticeStatus {
        // Looked at once per set of tiles, not at each fix.
        if (network !== checked) {
            checked = network
            noJunctions = network != null && !PracticeData.covered(network)
        }
        said.removeAll { nowMs - it.ms > FORGET_MS }
        waiting.removeAll { nowMs - it.sinceMs > STALE_MS }
        for (e in events) {
            when (e) {
                is AlertEvent.Overspeed -> if (e.level == OverspeedLevel.WARN) waiting += Waiting(Buzz.SPEED, nowMs)
                is AlertEvent.Approach -> waiting += Waiting(Buzz.INFO, nowMs)
                else -> Unit
            }
        }
        val range = rangeM(speedKmh)
        val found = ahead(path, range + SHOWN_EXTRA_M)
        if (moving) {
            for (f in found) {
                if (f.distanceM > range || alreadySaid(f)) continue
                said += Said(f.key, f.label, f.at, nowMs)
                // Too close to be of use (the drive just started at a junction): not felt late.
                if (f.distanceM >= MIN_AHEAD_M) waiting += Waiting(f.buzz, nowMs)
            }
        }
        val buzzes = ArrayList<Buzz>(1)
        val last = lastBuzzMs
        if (waiting.isNotEmpty() && (last == null || nowMs - last >= MIN_GAP_MS)) {
            // Too fast first: it is about now. Then in the order they came (nearest junction first).
            val next = waiting.firstOrNull { it.buzz == Buzz.SPEED } ?: waiting.first()
            waiting.remove(next)
            buzzes += next.buzz
            lastBuzzMs = nowMs
        }
        // The one being passed is over: the screen tells the next.
        val shown = found.firstOrNull { it.distanceM >= MIN_AHEAD_M }?.let { PracticeCue(it.label, it.distanceM, it.buzz) }
        return PracticeStatus(shown, buzzes, noJunctions)
    }

    private fun alreadySaid(f: Found): Boolean =
        said.any { it.key == f.key || (it.label == f.label && Geo.distanceM(it.at, f.at) <= SAME_M) }

    /** Every junction and danger of the path in the travel direction, from the car up to [maxM], nearest first. */
    private fun ahead(path: List<HorizonStep>, maxM: Double): List<Found> {
        val out = ArrayList<Found>()
        for (step in path) {
            if (step.startM > maxM) break
            val s = step.segment
            for (j in s.junctions) {
                if (!j.applies(step.forward)) continue
                val d = step.endM
                if (d < 0 || d > maxM) continue
                val at = if (j.atEnd) s.points.last() else s.points.first()
                val buzz = if (j.kind == JunctionKind.PRIORITY_RIGHT) Buzz.PRIORITY else Buzz.INFO
                out += Found("j:${s.id}:${j.atEnd}:${j.kind.ordinal}", j.kind.label, buzz, d, at)
            }
            for (h in s.hazards) {
                if (h.kind.spoken == null || !h.applies(step.forward)) continue
                val along = if (step.forward) h.offsetM else s.lengthM - h.offsetM
                val d = step.startM + along
                if (d < 0 || d > maxM) continue
                out += Found("h:${s.id}:${h.offsetM.toInt()}:${h.kind.ordinal}", h.kind.label, Buzz.INFO, d, Polyline(s.points).pointAt(h.offsetM))
            }
        }
        out.sortBy { it.distanceM }
        return out
    }

    companion object {
        /** Seconds of road ahead at which a junction is felt. */
        const val AHEAD_S = 7.0
        /** About [AHEAD_S] ahead: 35 m at least (slowing down for a stop), 160 m at most. */
        fun rangeM(speedKmh: Double): Double = (speedKmh / 3.6 * AHEAD_S).coerceIn(35.0, 160.0)

        /** Two vibrations closer than this are felt as one. */
        const val MIN_GAP_MS = 2_500L
        /** A vibration that could not be played within this is no longer about now: dropped. */
        const val STALE_MS = 6_000L
        /** Closer than this when first seen: too late to be of use; on screen, being passed. */
        const val MIN_AHEAD_M = 12.0
        /** The same kind again this close is the same place (the two carriageways of a road). */
        const val SAME_M = 20.0
        /** A place felt is not felt again before this (a loop, a round trip). */
        const val FORGET_MS = 10 * 60_000L
        /** Shown a little beyond the vibration range, so the screen tells what comes. */
        private const val SHOWN_EXTRA_M = 60.0
    }
}
