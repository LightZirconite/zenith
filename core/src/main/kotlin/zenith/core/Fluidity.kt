package zenith.core

/**
 * How much the app draws, for the phone it runs on: everything on a recent one, less on an older or
 * smaller one, the essentials on the oldest. The alerts, the voice, the speed, the limit, the map and
 * the controls are the same everywhere; only the scenery is lightened, and lightened rather than taken
 * away: a picture in place of the video, a still weather. Shared by Android, iPhone and the web.
 *
 * Decided by [ofAndroid] or [ofIphone] from what the device is, corrected by what it was seen to do
 * ([FluidMemory]), spared at once while it is hot or saving its battery ([Strain]), or forced by the
 * driver ([Choice]).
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
    /** The music's video plays behind the map, which melts into it; else a still picture, melted beforehand. */
    val movingVideo: Boolean,
    /** The weather falls over the map and home; else a veil and a few drops that stay put. */
    val movingWeather: Boolean,
    /** Movements that never end (the logo breathing, the ring round Start, the stars). */
    val idleMoves: Boolean,
    /** Buildings on the map. */
    val buildings: Boolean,
    /** The map is drawn by Zenith from its own roads ([MapProjection]), without MapLibre. */
    val simpleMap: Boolean,
) {
    FULL(
        mapPxPerDp = Float.MAX_VALUE, mapFrameMs = 32, skyFrameMs = 10, particles = 1f, blur = true, flight = true,
        movingVideo = true, movingWeather = true, idleMoves = true, buildings = true, simpleMap = false,
    ),
    LIGHT(
        mapPxPerDp = 2f, mapFrameMs = 32, skyFrameMs = 32, particles = 0.5f, blur = false, flight = false,
        movingVideo = true, movingWeather = true, idleMoves = true, buildings = false, simpleMap = false,
    ),
    MINIMAL(
        mapPxPerDp = 2f, mapFrameMs = 48, skyFrameMs = 32, particles = 0.5f, blur = false, flight = false,
        movingVideo = false, movingWeather = false, idleMoves = false, buildings = false, simpleMap = true,
    ),
    ESSENTIAL(
        mapPxPerDp = 2f, mapFrameMs = 100, skyFrameMs = 32, particles = 0.5f, blur = false, flight = false,
        movingVideo = false, movingWeather = false, idleMoves = false, buildings = false, simpleMap = true,
    ),
    ;

    /** A drive can lighten the simple map in place. Never switch map engines while driving. */
    fun mapLevel(stage: Int): Fluidity = if (this == MINIMAL && stage >= MapRelief.LAST) ESSENTIAL else this

    /** A small or resting map may slow down, but must never speed up a map already spared. */
    fun mapGapMs(stage: Int, calm: Boolean): Long {
        val gap = mapLevel(stage).mapFrameMs
        return if (calm || (this == MINIMAL && stage > 0)) maxOf(gap, SMALL_WINDOW_MAP_MS) else gap
    }

    /** One step lighter; the lightest stays. */
    fun lighter(): Fluidity = entries[(ordinal + 1).coerceAtMost(entries.lastIndex)]

    /** One step richer; the richest stays. */
    fun richer(): Fluidity = entries[(ordinal - 1).coerceAtLeast(0)]

    /** The scenery under [strain]: lightened now, whatever the device can do. The map does not follow: it would load again. */
    fun under(strain: Strain): Fluidity = maxOf(this, strain.atLeast)

    /** The driver's choice in the settings. [AUTO], the default, follows the device. */
    enum class Choice(val label: String, val forced: Fluidity?) {
        AUTO("Automatique", null),
        FULL("Complète", Fluidity.FULL),
        LIGHT("Allégée", Fluidity.LIGHT),
        MINIMAL("Minimale", Fluidity.MINIMAL),
        ESSENTIAL("Essentiel", Fluidity.ESSENTIAL),
        ;

        /** What it does, under its name in the settings; [now] is what is drawn at the moment, [strain] why it may be less than usual. */
        fun explained(now: Fluidity, strain: Strain = Strain.NONE): String = when (this) {
            AUTO -> "Zenith s'adapte à ton appareil. En ce moment : " + when (now) {
                Fluidity.FULL -> "tout est affiché"
                Fluidity.LIGHT -> "un affichage allégé"
                Fluidity.MINIMAL -> "une carte simple"
                Fluidity.ESSENTIAL -> "le mode Essentiel avec moins de petites rues"
            } + strain.because?.let { ", $it" }.orEmpty()
            FULL -> "Tout : la vidéo de la musique, la météo sur la carte, les flous et les animations"
            LIGHT -> "Sans les flous, les bâtiments de la carte ni le décollage dans les étoiles, avec moins de pluie et d'étoiles"
            MINIMAL -> "Une carte simple, une image à la place de la vidéo, une météo et des étoiles immobiles"
            ESSENTIAL -> "Si la carte simple saccade encore, elle affiche moins de petites rues et se limite à 10 images par seconde. La vitesse et les alertes suivent le même rythme que d'habitude."
        }

        companion object {
            const val TITLE = "Fluidité"

            /** Under the row that opens the choices. */
            const val SUMMARY = "Zenith affiche moins de décors si l’appareil peine à suivre. Les alertes restent les mêmes partout."
            const val AUTO_DETAIL = "En automatique, Zenith allège progressivement la carte simple si elle saccade, même quand l'appareil est branché. " +
                "Si l'écran peine plusieurs fois, Zenith garde un affichage plus léger à l'ouverture et réessaie quelques jours plus tard. " +
                "Les alertes, la voix, la vitesse et la limite restent les mêmes."
            const val FOOTER = "$AUTO_DETAIL Les décors s'allègent aussi en cas de chauffe ou d'économie d'énergie."

            private const val BACK = "Pour retrouver le mouvement : Écran, « Fluidité »"

            /** Under a setting whose effect the level leaves out. */
            const val LEFT_OUT = "Retiré sur cet appareil pour que Zenith reste fluide. Pour le retrouver : Écran, « Fluidité »"

            /** Under the setting of the music's video, where a still picture takes its place. */
            const val VIDEO_STILL = "Une image fixe la remplace pour que Zenith reste fluide. $BACK"

            /** Under the setting of the drawn weather, where it does not move. */
            const val WEATHER_STILL = "Dessinée sans bouger pour que Zenith reste fluide. $BACK"

            /** From its stored name; unknown or none: [AUTO]. */
            fun of(name: String?): Choice = entries.firstOrNull { it.name == name } ?: AUTO
        }
    }

    companion object {
        /** The map in the small window, over Waze or Maps: 15 pictures a second leave them the phone. */
        const val SMALL_WINDOW_MAP_MS = ScreenRest.MAP_FRAME_MS

        /** Pictures a second of the music's video in the iPhone's small window, drawn one by one by Zenith... */
        const val SMALL_WINDOW_VIDEO_FPS = 24

        /** ...and while the iPhone is hot or saves its battery. */
        const val SMALL_WINDOW_VIDEO_STRAINED_FPS = 12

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

        /** What is drawn: the driver's choice, else the device's level as corrected by what was [learned]. */
        fun of(choice: Choice, device: Fluidity, learned: FluidMemory): Fluidity = choice.forced ?: learned.level(device)
    }
}

/** Why the phone is to be spared at the moment, from the lightest reason to the strongest. */
enum class Strain(
    /** The scenery is at least this light. */
    val atLeast: Fluidity,
    /** After "en ce moment : …", in the settings. */
    val because: String?,
) {
    NONE(Fluidity.FULL, null),

    /** Android's "moderate": the phone has begun to slow itself down. */
    WARM(Fluidity.LIGHT, "parce que l'appareil chauffe"),

    /** The driver turned the battery saver on. */
    SAVING(Fluidity.MINIMAL, "parce que l'économie d'énergie est activée"),

    /** Android's "severe", the iPhone's "serious", and above. */
    HOT(Fluidity.MINIMAL, "parce que l'appareil est très chaud"),
}

/**
 * Turns what the phone says of its heat and its battery saver into a [Strain]. The heat counts at
 * once, and is over only after [CALM_MS] without it, so that the scenery does not come and go.
 */
class StrainWatch {
    private var heat = Strain.NONE
    private var coolSinceMs: Long? = null

    /** [heatNow]: [Strain.NONE], [Strain.WARM] or [Strain.HOT]; [nowMs] on a clock that only goes forward. */
    fun update(heatNow: Strain, saving: Boolean, nowMs: Long): Strain {
        if (heatNow >= heat) {
            heat = heatNow
            coolSinceMs = null
        } else {
            val since = coolSinceMs ?: nowMs.also { coolSinceMs = it }
            if (nowMs - since >= CALM_MS) {
                heat = heatNow
                coolSinceMs = null
            }
        }
        return if (saving) maxOf(heat, Strain.SAVING) else heat
    }

    /** The heat has gone down but still counts: to be asked again without waiting for news of it. */
    val cooling: Boolean get() = coolSinceMs != null

    companion object {
        const val CALM_MS = 120_000L

        /** From Android's thermal status (0 none, 1 light, 2 moderate, 3 severe… 6). */
        fun ofAndroid(status: Int): Strain = when {
            status >= 3 -> Strain.HOT
            status == 2 -> Strain.WARM
            else -> Strain.NONE
        }

        /** From the iPhone's thermal state (0 nominal, 1 fair, 2 serious, 3 critical): "fair" is an ordinary drive in summer. */
        fun ofIphone(state: Int): Strain = if (state >= 2) Strain.HOT else Strain.NONE
    }
}
