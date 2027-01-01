package zenith.core

/**
 * What Zenith's voice can say. The sentences are recorded once and shipped in both apps
 * (`sounds/voice`, made by `scripts/voice.py`): the same voice on every phone, at once and without
 * Internet, and no speech app that may be missing or die during a drive.
 *
 * A sentence is cut where a person breathes ("Radar fixe dans 300 mètres" + "limité à 80"): the
 * joins do not sound like joins, and a thousand recordings are enough for all of them. [phrases] is
 * every recorded part; SpeechTest checks that all the texts of the app are made of them and that
 * each one has its file.
 */
object Speech {
    /** Silence between two parts, the length of a spoken comma. */
    const val GAP_MS = 90

    /** What the voice says of itself in the settings. */
    const val SAMPLE = "Je suis Hugo, la voix de Zenith. Je te préviens à chaque radar."

    /** Speeds a radar may have measured, and averages over a section. */
    private val PASSED = 20..180
    private val AVERAGES = 20..150

    /** Speed limits, every 5 km/h. */
    private val LIMITS = 5..130 step 5

    /** Farthest a danger of the road is said, and longest section and control itinerary said, in metres. */
    private const val HAZARD_M = 1_000
    private const val SECTION_M = 60_000
    private const val ZONE_M = 150_000

    val phrases: Set<String> by lazy {
        buildSet {
            val ahead = distances(3_000)
            RadarType.entries.forEach { type -> ahead.forEach { add("${type.label} dans $it") } }
            HazardKind.entries.mapNotNull { it.spoken }.forEach { phrase -> distances(HAZARD_M).forEach { add("$phrase dans $it") } }
            distances(SECTION_M, fromM = 300).forEach { add("Radar tronçon sur $it") }
            distances(ZONE_M, fromM = 300).forEach { add("Itinéraire de contrôle sur $it") }
            LIMITS.forEach {
                add("limité à $it")
                add("limite $it en moyenne")
                add("Limite $it")
                add("Ralentis, $it")
            }
            PASSED.forEach { add("Radar passé à $it") }
            AVERAGES.forEach { add("ta moyenne : $it") }
            listOf(1, 2, 3, 4, 6).forEach { add("$it point" + if (it > 1) "s" else "") }
            addAll(listOf("flash probable", "Radar tronçon en cours", "Fin du tronçon", "trop rapide", "c'est bon", "radar possible"))
            add(Announcer.PATROL)
            GpsLossVoice.Say.entries.forEach { add(it.text) }
            listOf(true, false).forEach {
                add(UpdateReminder.spoken(late = it))
                add(RainDetector.spoken(raining = it))
            }
            add(SAMPLE)
        }
    }

    /** The distances said from [fromM] to [maxM], as [Announcer.spokenDistance] rounds them. */
    private fun distances(maxM: Int, fromM: Int = 50): List<String> = (fromM..maxM step 50).map { Announcer.spokenDistance(it.toDouble()) }.distinct()

    /**
     * The recorded parts of [text] in order, each as long as can be. A part never recorded (a limit of
     * 37) is left out: the rest is still true and still said.
     */
    fun parts(text: String): List<String> {
        val bits = text.split(", ")
        val out = mutableListOf<String>()
        var from = 0
        while (from < bits.size) {
            val to = (bits.size downTo from + 1).firstOrNull { bits.subList(from, it).joinToString(", ") in phrases }
            if (to != null) out += bits.subList(from, to).joinToString(", ")
            from = to ?: (from + 1)
        }
        return out
    }

    /** Names of the recordings of [text], in order, without their extension. */
    fun clips(text: String): List<String> = parts(text).map(::clip)

    /** File name of a part: "limité à 80" → "limite-a-80". */
    fun clip(phrase: String): String {
        val plain = phrase.lowercase().map { c -> ACCENTS[c] ?: c }.joinToString("")
        return plain.map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").replace(DASHES, "-").trim('-')
    }

    private val DASHES = Regex("-+")
    private val ACCENTS = buildMap {
        "àâä".forEach { put(it, 'a') }
        "éèêë".forEach { put(it, 'e') }
        "îï".forEach { put(it, 'i') }
        "ôö".forEach { put(it, 'o') }
        "ùûü".forEach { put(it, 'u') }
        put('ç', 'c')
    }
}
