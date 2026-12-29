package zenith.core

/**
 * How much the app draws, for the phone it runs on: everything on a recent one, less on an older or
 * smaller one, the essentials on the oldest. The alerts, the voice, the speed, the limit, the map and
 * the controls are the same everywhere; only the scenery goes. The same three on Android and iPhone.
 *
 * Decided by [ofAndroid] or [ofIphone] from what the device is, lowered by [FrameWatch] when it is
 * seen struggling, or forced by the driver ([Choice]).
 */
enum class Fluidity(
    /** The map is drawn at this many pixels per dp at most, then enlarged (Android). */
    val mapPxPerDp: Float,
    /** Time between two positions of the car on the map. */
    val mapFrameMs: Long,
    /** Time between two pictures of the sky and of the weather: 60 a second on a 120 Hz screen, which does not show. */
    val skyFrameMs: Long,
    /** Share of the stars, the rain and the snow drawn. */
    val particles: Float,
    /** Blurs: words sharpening as they arrive, the cover behind the music, the halo of the big digits. */
    val blur: Boolean,
    /** The take-off and the way back, when the driver turned them on. */
    val flight: Boolean,
    /** The music's video, or its cover, behind the map. */
    val backdrop: Boolean,
    /** The weather falling over the map and home. The rain still lowers the limits. */
    val weather: Boolean,
    /** Movements that never end (the logo breathing, the ring round Start, the stars). */
    val idleMoves: Boolean,
    /** Buildings on the map. */
    val buildings: Boolean,
) {
    FULL(
        mapPxPerDp = Float.MAX_VALUE, mapFrameMs = 32, skyFrameMs = 10, particles = 1f,
        blur = true, flight = true, backdrop = true, weather = true, idleMoves = true, buildings = true,
    ),
    LIGHT(
        mapPxPerDp = 2f, mapFrameMs = 32, skyFrameMs = 32, particles = 0.5f,
        blur = false, flight = false, backdrop = true, weather = true, idleMoves = true, buildings = false,
    ),
    MINIMAL(
        mapPxPerDp = 1.5f, mapFrameMs = 48, skyFrameMs = 32, particles = 0.5f,
        blur = false, flight = false, backdrop = false, weather = false, idleMoves = false, buildings = false,
    ),
    ;

    /** One step lighter; the lightest stays. */
    fun lighter(): Fluidity = entries[(ordinal + 1).coerceAtMost(entries.lastIndex)]

    /** The driver's choice in the settings. [AUTO], the default, follows the device. */
    enum class Choice(val label: String, val forced: Fluidity?) {
        AUTO("Automatique", null),
        FULL("Complète", Fluidity.FULL),
        LIGHT("Allégée", Fluidity.LIGHT),
        MINIMAL("Minimale", Fluidity.MINIMAL),
        ;

        /** What it does, under its name in the settings; [now] is what is drawn at the moment. */
        fun explained(now: Fluidity): String = when (this) {
            AUTO -> when (now) {
                Fluidity.FULL -> "Zenith s'adapte à ton appareil. En ce moment : tout est affiché"
                Fluidity.LIGHT -> "Zenith s'adapte à ton appareil. En ce moment : un affichage allégé"
                Fluidity.MINIMAL -> "Zenith s'adapte à ton appareil. En ce moment : l'essentiel seulement"
            }
            FULL -> "Tout : la vidéo de la musique, la météo sur la carte, les flous et les animations"
            LIGHT -> "Sans les flous, les bâtiments de la carte ni le décollage dans les étoiles, avec moins de pluie et d'étoiles"
            MINIMAL -> "Pour les appareils les plus lents : plus de vidéo derrière la carte, ni de météo dessinée, ni d'étoiles qui bougent"
        }

        companion object {
            const val TITLE = "Fluidité"
            const val FOOTER = "Automatique : Zenith regarde quel appareil tu as, puis si l'écran suit vraiment. S'il traîne, " +
                "il affiche moins de décors à la prochaine ouverture. Les alertes, la voix, la vitesse, la limite et la carte restent les mêmes partout."

            /** Under a setting whose effect the level leaves out. */
            const val LEFT_OUT = "Retiré sur cet appareil pour que Zenith reste fluide. Pour le retrouver : « Fluidité », plus bas"

            /** From its stored name; unknown or none: [AUTO]. */
            fun of(name: String?): Choice = entries.firstOrNull { it.name == name } ?: AUTO
        }
    }

    companion object {
        /** Android 10 and older: phones from before 2020 and most car screens. */
        private const val OLD_ANDROID = 29

        /** Android 12 and older: a phone that no longer gets new versions. */
        private const val AGEING_ANDROID = 32

        /** The memory Android counts leaves out what the system keeps: a 3 GB phone says 2.7 to 2.9... */
        private const val SMALL_MB = 3_300L

        /** ...and a 4 GB one 3.6 to 3.8. */
        private const val MODEST_MB = 4_500L

        /** Google's own rating of a fast phone (media performance class): 31, 33, 34…; 0 when unrated. */
        private const val FAST_CLASS = 31

        /**
         * The version alone would be wrong both ways: a good phone left on Android 13 is fast, a cheap
         * one sold with Android 14 and 3 GB is slow. So: the version, the memory, and Google's rating.
         */
        fun ofAndroid(api: Int, memoryMb: Long, lowRam: Boolean, performanceClass: Int): Fluidity = when {
            lowRam || memoryMb in 1 until SMALL_MB -> MINIMAL
            performanceClass >= FAST_CLASS -> FULL
            api <= OLD_ANDROID -> MINIMAL
            api <= AGEING_ANDROID || memoryMb in 1 until MODEST_MB -> LIGHT
            else -> FULL
        }

        /**
         * [machine] as iOS names it ("iPhone12,1"). iOS 26 already leaves out all but the last seven
         * years: only the oldest it runs on (iPhone 11 and SE 2; iPads with an A12 or A13) are lightened.
         */
        fun ofIphone(machine: String): Fluidity {
            val family = machine.takeWhile { it.isLetter() }
            val generation = machine.drop(family.length).substringBefore(',').toIntOrNull() ?: return FULL
            return when (family) {
                "iPhone" -> if (generation <= 12) LIGHT else FULL
                // iPad8 is the iPad Pro of 2018 to 2020, faster than those after it.
                "iPad" -> if (generation == 11 || generation == 12) LIGHT else FULL
                else -> FULL
            }
        }

        /** What is drawn: the driver's choice, else the device's level, or the lighter one it was [seen] to need. */
        fun of(choice: Choice, device: Fluidity, seen: Fluidity?): Fluidity =
            choice.forced ?: if (seen != null && seen > device) seen else device
    }
}

/**
 * Watches whether the pictures really come in time, to lighten a device its name did not give away
 * (worn battery, heat, a slow car screen). Counts pictures by windows of [WINDOW]; one is bad when
 * more than [BAD_SHARE] of them took longer than [LATE_MS]. After [BAD_WINDOWS] bad ones among the
 * last [WINDOWS], [struggling] holds for good: the caller notes it, once per opening of the app.
 */
class FrameWatch {
    private var shown = 0
    private var late = 0
    private val recent = ArrayDeque<Boolean>()

    var struggling = false
        private set

    /** One picture that took [ms] to be made. True once, when the device has just proved too slow. */
    fun frame(ms: Double): Boolean {
        if (struggling) return false
        shown++
        if (ms > LATE_MS) late++
        if (shown < WINDOW) return false
        recent.addLast(late > WINDOW * BAD_SHARE)
        if (recent.size > WINDOWS) recent.removeFirst()
        shown = 0
        late = 0
        struggling = recent.count { it } >= BAD_WINDOWS
        return struggling
    }

    companion object {
        /** Under 30 pictures a second, whatever the screen's own rate. */
        const val LATE_MS = 34.0
        const val WINDOW = 300
        private const val BAD_SHARE = 0.25
        const val WINDOWS = 10
        const val BAD_WINDOWS = 7

        /** Seen struggling in this many openings of the app, one step lighter: a single bad day is not enough. */
        const val STRIKES = 2
    }
}
