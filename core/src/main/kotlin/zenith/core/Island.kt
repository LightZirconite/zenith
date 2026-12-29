package zenith.core

/**
 * The alert island: radars are not drawn as cards on the drive screen any more, the island grows out
 * of the camera (the Dynamic Island on iPhone, the punch hole on Android) and says what matters now.
 * Same rules on both phones; the speed ring around the digits follows [Gauge].
 */
object Island {
    /** What the island shows, most urgent first. */
    enum class State { NONE, APPROACH, SLOW_DOWN, SECTION, PASSED, HAZARD, IGNORED, NOTE }

    /** How long the small green "Radar passé" stays after a radar. */
    const val PASSED_MS = 2_500L

    /** How long « Radar ignoré » stays, with its way back (« Annuler »). */
    const val IGNORED_MS = 5_000L

    /**
     * [alert]: a radar alert on screen; [overLimit]: too fast for it; [section]: an average-speed
     * section under way; [passedAgoMs]: time since the last radar was passed, -1 if none;
     * [hazard]: a danger of the road ahead (level crossing…), after everything about radars;
     * [ignored]: the driver has just ignored a radar ([DriveSnapshot.ignored]); [note]: why a sound was
     * just heard without the voice ([SoundNote]).
     */
    fun state(
        alert: Boolean,
        overLimit: Boolean,
        section: Boolean,
        passedAgoMs: Long,
        hazard: Boolean = false,
        ignored: Boolean = false,
        note: Boolean = false,
    ): State = when {
        alert && overLimit -> State.SLOW_DOWN
        alert -> State.APPROACH
        ignored -> State.IGNORED
        note -> State.NOTE
        section -> State.SECTION
        passedAgoMs in 0 until PASSED_MS -> State.PASSED
        hazard -> State.HAZARD
        else -> State.NONE
    }

    /** What the island says once [type] is ignored: an average-speed section goes as a whole. */
    fun ignoredText(type: RadarType): String =
        if (type == RadarType.SECTION_START || type == RadarType.SECTION_END) "Tronçon ignoré" else "Radar ignoré"

    /** Progress of the approach, 0 at first sight of the radar ([startM]) to 1 on it. */
    fun progress(distanceM: Double, startM: Double): Float =
        if (startM <= 0) 0f else (1 - distanceM / startM).toFloat().coerceIn(0f, 1f)

    /** "18 km/h au-dessus" under "Ralentis"; null when not above the limit. */
    fun overText(speedKmh: Int?, limitKmh: Int?): String? {
        if (speedKmh == null || limitKmh == null || speedKmh <= limitKmh) return null
        return "${speedKmh - limitKmh} km/h au-dessus"
    }
}

/** The speed ring around the digits: it fills with the speed, a tick marks the limit. */
object Gauge {
    /** The ring's full scale: 130 km/h, or more on fast roads so the limit's tick never sits at the end. */
    fun scaleKmh(limitKmh: Int?): Float = maxOf(130f, (limitKmh ?: 0) * 1.25f)

    /** Share of the ring filled at [speedKmh], 0 to 1. */
    fun fill(speedKmh: Int?, limitKmh: Int?): Float = ((speedKmh ?: 0) / scaleKmh(limitKmh)).coerceIn(0f, 1f)

    /** Where the limit's tick sits on the ring, 0 to 1; null without a limit. */
    fun tick(limitKmh: Int?): Float? = limitKmh?.let { (it / scaleKmh(it)).coerceIn(0f, 1f) }

    /** The ring is an arc of this many degrees, open at the bottom where the limit sign sits. */
    const val SWEEP_DEG = 270f

    /** Its start, clockwise from 3 o'clock (bottom left). */
    const val START_DEG = 135f
}
