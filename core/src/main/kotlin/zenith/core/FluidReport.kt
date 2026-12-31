package zenith.core

import kotlin.math.roundToInt

/**
 * What the last drive was seen to cost the phone: the pictures that came late, the battery, the heat.
 * Kept as one text ([text], [of]), on the phone only.
 */
data class DriveFigures(
    val durationMs: Long,
    /** Pictures of the screen counted, and those that came late ([FrameWatch]). */
    val shown: Long = 0,
    val late: Long = 0,
    /** Same for the map alone; none where Zenith draws it itself. */
    val mapShown: Long = 0,
    val mapLate: Long = 0,
    /** Battery spent while not charging, in points of a hundred, and for how long. */
    val spent: Double = 0.0,
    val unpluggedMs: Long = 0,
    /** The scenery was lightened that long, by the heat or the battery saver. */
    val strainedMs: Long = 0,
) {
    fun text(): String = listOf(durationMs, shown, late, mapShown, mapLate, (spent * 100).roundToInt(), unpluggedMs, strainedMs).joinToString(";")

    companion object {
        /** Null: no drive measured yet, or not what [text] writes. */
        fun of(text: String?): DriveFigures? {
            val n = text?.split(';')?.map { it.toLongOrNull()?.takeIf { v -> v >= 0 } ?: return null } ?: return null
            if (n.size != 8) return null
            return DriveFigures(n[0], n[1], n[2], n[3], n[4], n[5] / 100.0, n[6], n[7])
        }
    }
}

/** Adds up the battery and the heat of a drive. Times on one clock that only goes forward. */
class DriveMeter(private val startMs: Long) {
    private var levelAt: Double? = null
    private var unpluggedAtMs = 0L
    private var spent = 0.0
    private var unpluggedMs = 0L
    private var strainAtMs: Long? = null
    private var strainedMs = 0L

    /** The battery's [level], 0 to 100 (null unknown), asked now and then. */
    fun battery(level: Double?, charging: Boolean, nowMs: Long) {
        val before = levelAt
        if (before != null) {
            unpluggedMs += nowMs - unpluggedAtMs
            if (level != null) spent += (before - level).coerceAtLeast(0.0)
        }
        levelAt = level.takeIf { !charging }
        unpluggedAtMs = nowMs
    }

    fun strain(strain: Strain, nowMs: Long) {
        strainAtMs?.let { strainedMs += nowMs - it }
        strainAtMs = nowMs.takeIf { strain != Strain.NONE }
    }

    /** The drive so far, with the pictures counted by the two watches (null: not watched). */
    fun figures(nowMs: Long, screen: FrameWatch?, map: FrameWatch?): DriveFigures = DriveFigures(
        durationMs = nowMs - startMs,
        shown = screen?.shown ?: 0,
        late = screen?.late ?: 0,
        mapShown = map?.shown ?: 0,
        mapLate = map?.late ?: 0,
        spent = spent,
        unpluggedMs = unpluggedMs,
        strainedMs = strainedMs + (strainAtMs?.let { nowMs - it } ?: 0),
    )
}

/** What the phone says of itself, for [FluidReport]. */
data class FluidFacts(
    val choice: Fluidity.Choice,
    /** What this device is, before anything was learned. */
    val device: Fluidity,
    /** What it is drawn at, and now, spared if it must be. */
    val base: Fluidity,
    val now: Fluidity,
    val strain: Strain,
    val memory: FluidMemory,
    /** The last road tile: how long it took to be read, and whether from its ready-to-read copy. */
    val readMs: Long?,
    val readPacked: Boolean,
    /** What Zenith takes of the phone's memory. */
    val usedMb: Int?,
    val drive: DriveFigures?,
)

/**
 * The page "Relevé de fluidité": what is drawn and why, and what the last drive cost, in plain words;
 * the same on both apps. Sent nowhere: the driver shares it if they wish to.
 */
object FluidReport {
    const val TITLE = "Relevé de fluidité"
    const val SUBTITLE = "Ce que Zenith affiche sur cet appareil, et si l'écran suit"
    const val SHARE = "Partager le relevé"
    const val FOOTER = "Mesuré sur ton téléphone pendant la dernière conduite. Rien n'est envoyé : ce relevé ne part que si tu le partages."

    /** One line of the page. */
    data class Line(val title: String, val value: String)

    fun lines(f: FluidFacts): List<Line> = buildList {
        add(Line("Affichage", "${name(f.base)}, ${why(f)}"))
        if (f.now != f.base) {
            val reason = if (f.now == Fluidity.ESSENTIAL) "parce que l'écran ne suivait pas" else f.strain.because
            add(Line("En ce moment", listOfNotNull(name(f.now), reason).joinToString(", ")))
        }
        add(Line("Carte", when {
            f.now == Fluidity.ESSENTIAL -> "Simple, avec moins de petites rues et jusqu'à 10 images par seconde"
            f.base.simpleMap -> "Simple, dessinée par Zenith"
            else -> "Complète"
        }))
        f.readMs?.let {
            add(Line("Ouverture des routes", duration(it) + if (f.readPacked) ", copie prête à lire" else ", première lecture"))
        }
        f.usedMb?.let { add(Line("Mémoire utilisée", "$it Mo")) }
        val d = f.drive
        if (d == null) {
            add(Line("Dernière conduite", "Pas encore mesurée"))
            return@buildList
        }
        add(Line("Dernière conduite", minutes(d.durationMs)))
        add(Line("Images en retard", share(d.shown, d.late) ?: "Pas mesuré : l'écran est resté éteint ou dans la petite fenêtre"))
        share(d.mapShown, d.mapLate)?.let { add(Line("Images de la carte en retard", it)) }
        if (f.choice.forced == null) add(Line("Décors allégés", if (d.strainedMs < MINUTE_MS / 2) "Jamais : ni chaleur ni économie d'énergie" else "Pendant ${minutes(d.strainedMs)}, par la chaleur ou l'économie d'énergie"))
        add(Line("Batterie", battery(d)))
    }

    /** To be shared: [app] "Zenith 1.2.3", [device] "Pixel 8, Android 16". */
    fun text(app: String, device: String, lines: List<Line>): String =
        (listOf("$TITLE, $app", device) + lines.map { "${it.title} : ${it.value}" }).joinToString("\n")

    private fun name(level: Fluidity): String = when (level) {
        Fluidity.FULL -> "Complet"
        Fluidity.LIGHT -> "Allégé"
        Fluidity.MINIMAL -> "Minimal"
        Fluidity.ESSENTIAL -> "Essentiel"
    }

    private fun why(f: FluidFacts): String = when {
        f.choice.forced != null -> "choisi dans les réglages"
        f.memory.trying && f.base < (f.memory.seen ?: f.base) -> "à l'essai : Zenith regarde si l'écran suit de nouveau"
        f.base > f.device -> "parce que l'écran ne suivait pas"
        f.memory.strikes > 0 -> "d'après l'appareil ; l'écran a traîné une fois"
        else -> "d'après l'appareil"
    }

    private fun share(shown: Long, late: Long): String? {
        if (shown < ENOUGH) return null
        val permille = late * 1000 / shown
        return when {
            permille == 0L -> "Presque aucune"
            permille < 10 -> "Moins de 1 %"
            else -> "${(permille / 10.0).roundToInt()} %"
        }
    }

    private fun battery(d: DriveFigures): String {
        if (d.unpluggedMs < ENOUGH_BATTERY_MS) return "Pas mesurée : téléphone branché ou conduite trop courte"
        val perHour = (d.spent * 60 * MINUTE_MS / d.unpluggedMs).roundToInt()
        return if (perHour == 0) "Moins de 1 % par heure" else "Environ $perHour % par heure"
    }

    private fun minutes(ms: Long): String {
        val min = (ms / MINUTE_MS.toDouble()).roundToInt()
        return when {
            min < 1 -> "moins d'une minute"
            min < 60 -> "$min min"
            else -> "${min / 60} h ${(min % 60).toString().padStart(2, '0')}"
        }
    }

    private fun duration(ms: Long): String = if (ms < 1_000) "$ms ms" else Weather.oneDecimal(ms / 1000.0).replace('.', ',') + " s"

    private const val MINUTE_MS = 60_000L

    /** Fewer pictures than this say nothing. */
    private const val ENOUGH = 300L

    /** The battery is told by whole points, or by five: a shorter time would say anything. */
    private const val ENOUGH_BATTERY_MS = 15 * MINUTE_MS
}
