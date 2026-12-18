package zenith.core

/**
 * What the drive screen gives room to, from the speed: the same rules on the phone and in the small
 * window. Two ways, a setting: the Canvas first (the default, the author's choice: "c'est trop
 * stylé") or the map first. Canvas first, the music's video keeps most of the screen at any speed,
 * the map the top; stopped, it rises a little more. Map first, the Canvas rises only when slow, from
 * town speeds on the map has the screen. Either way an alert, a section or a road hazard gives the
 * map back at once.
 */
object Cockpit {
    /** Under this speed the music has the whole screen… */
    const val MUSIC_FULL_UNDER_KMH = 8

    /** …and from this one the least it gets, smoothly in between. */
    const val MUSIC_NONE_FROM_KMH = 40

    /** Canvas first: the music's share on the road, whatever the speed (map first: none). */
    const val MUSIC_ON_ROAD = 0.7f

    /** The buttons step back from this speed… */
    const val CRUISE_FROM_KMH = 30

    /** …and come back under this one (apart, so they do not flicker in town). */
    const val CRUISE_UNDER_KMH = 12

    /** The music's share of the screen by [speedKmh] alone, 0 to 1; unknown speed: as on the road. */
    fun musicBySpeed(speedKmh: Int?, canvasFirst: Boolean = true): Float {
        val floor = if (canvasFirst) MUSIC_ON_ROAD else 0f
        val v = speedKmh ?: return floor
        val k = ((MUSIC_NONE_FROM_KMH - v).toFloat() / (MUSIC_NONE_FROM_KMH - MUSIC_FULL_UNDER_KMH)).coerceIn(0f, 1f)
        return floor + (1 - floor) * k * k * (3 - 2 * k)
    }

    /** The music's share shown: by the speed and the setting; nothing during an alert. */
    fun music(speedKmh: Int?, canvasFirst: Boolean, alerting: Boolean): Float =
        if (alerting) 0f else musicBySpeed(speedKmh, canvasFirst)

    /** Something on the road ahead that the map must show: an alert, a section, a hazard. */
    fun alerting(s: DriveSnapshot?): Boolean = s != null && (s.alerts.isNotEmpty() || s.section != null || s.hazard != null)

    /** Moving on: the buttons get smaller and the shortcuts fold away; [was] the state so far. */
    fun cruising(speedKmh: Int?, was: Boolean): Boolean = when {
        speedKmh == null -> was
        speedKmh >= CRUISE_FROM_KMH -> true
        speedKmh <= CRUISE_UNDER_KMH -> false
        else -> was
    }
}
