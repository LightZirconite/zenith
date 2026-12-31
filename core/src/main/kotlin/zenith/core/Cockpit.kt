package zenith.core

/**
 * What the drive screen gives room to, from the speed: the same rules on the phone and in the small
 * window. Two ways, a setting: the Canvas first (the default, the author's choice: "c'est trop
 * stylé") or the map first. Canvas first, the music's video keeps most of the screen at any speed,
 * the map the top; stopped, it rises a little more. Map first, the Canvas rises only when slow, from
 * town speeds on the map has the screen. Either way an alert, a section or a road hazard gives the
 * map back at once.
 *
 * The rest of the screen follows the moment too ([Scene]): stopped, the speed is small and the
 * player big; on the road the speed grows and the player thins; fast or near a radar, only the speed
 * and the alert count, the player is one line and the shortcuts fold into a small Stop. Lying down
 * it is the same story: the ring grows and comes toward the middle ([ringAcross]), the shortcuts of
 * the dock fold away.
 */
object Cockpit {
    /** The moment the drive screen is laid out for. */
    enum class Scene(
        /** The speed ring's width, on a phone 390 wide. */
        val ring: Int,
        val player: Player,
        /** The whole bar (the apps round Stop), else a small Stop alone. */
        val fullActions: Boolean,
        /** Lying down: the ring's width, as a share of the largest one the panel can hold. */
        private val across: Float,
        /** Lying down: the speed's room, as a share of the panel from its right edge; the ring sits in its middle. */
        val roomAcross: Float,
    ) {
        STOPPED(118, Player.BIG, true, across = 0.55f, roomAcross = 0.46f),
        ROAD(164, Player.SLIM, true, across = 0.76f, roomAcross = 0.56f),
        FAST(236, Player.MINI, false, across = 1f, roomAcross = 0.68f),
        ALERT(208, Player.MINI, false, across = 0.9f, roomAcross = 0.64f),
        ;

        /**
         * Lying down: the speed ring's width in a panel this wide and this high. The road's name and
         * the next limit keep their lines above and under it; on a very small screen it stays readable.
         */
        fun ringAcross(width: Float, height: Float): Float {
            val largest = minOf(height - 70, width * FAST.roomAcross * 0.92f, 400f).coerceAtLeast(140f)
            return (largest * across).coerceAtLeast(110f)
        }
    }

    /**
     * Lying down: what the speed leaves free on the left of the panel during an alert, at its widest.
     * The alert island sits in the middle of it, over the map: there is no height for it above the speed.
     */
    fun mapRoomAcross(width: Float, height: Float): Float =
        width * (1 - Scene.ALERT.roomAcross / 2) - Scene.ALERT.ringAcross(width, height) / 2

    /** In portrait, Pause sits beside the bar. Keep a full touch target even when Stop folds in. */
    fun suspendWidth(landscape: Boolean, full: Boolean): Float =
        if (landscape) 80f else if (full) 56f else 44f

    /** Leave room for Stop and its two hairlines even with both shortcuts on a narrow phone. */
    fun shortcutWidth(bar: Float): Float = ((bar - 92f) / 2f).coerceIn(44f, 112f)

    /** Leave more room for the speed on short portrait screens. */
    fun dashboardInset(height: Float): Float = (height - 560f).coerceIn(20f, 72f)

    /** Keep Suspend and Stop fixed and reachable. Short docks scroll only the shortcuts. */
    fun dockTile(height: Float): Float = ((height - 252) / 3.6f).coerceIn(44f, 64f)

    /** Compact distance in a control zone. Avoid showing a whole kilometre at its very end. */
    fun zoneDistance(metres: Double): String {
        val m = metres.coerceAtLeast(0.0)
        return when {
            m < 50 -> "< 50 m"
            m < 975 -> "${((m + 25) / 50).toInt() * 50} m"
            m < 9_950 -> Weather.oneDecimal(m / 1_000).replace('.', ',').removeSuffix(",0") + " km"
            else -> "${((m + 500) / 1_000).toInt()} km"
        }
    }

    /** How much of the music player shows. */
    enum class Player {
        /** Title, artist, heart, progress and big buttons: there is time to touch it. */
        BIG,

        /** One low strip: title, artist, the three buttons. */
        SLIM,

        /** One line: the title, pause, next. */
        MINI,
    }

    /** Stopped at this speed and under… */
    const val STOPPED_UNDER_KMH = 5

    /** …until this one (apart, so a traffic jam does not shake the screen). */
    const val STOPPED_UNTIL_KMH = 15

    /** Fast from this speed… */
    const val FAST_FROM_KMH = 100

    /** …and until back under this one. */
    const val FAST_UNDER_KMH = 85

    /** The moment by the speed and what is ahead; [was] the one so far. Unknown speed: nothing moves. */
    fun scene(speedKmh: Int?, alerting: Boolean, was: Scene): Scene {
        if (alerting) return Scene.ALERT
        val before = if (was == Scene.ALERT) Scene.ROAD else was
        val v = speedKmh ?: return before
        return when {
            v <= STOPPED_UNDER_KMH -> Scene.STOPPED
            v >= FAST_FROM_KMH -> Scene.FAST
            before == Scene.STOPPED && v < STOPPED_UNTIL_KMH -> Scene.STOPPED
            before == Scene.FAST && v >= FAST_UNDER_KMH -> Scene.FAST
            else -> Scene.ROAD
        }
    }

    /** Under this speed the music has the whole screen… */
    const val MUSIC_FULL_UNDER_KMH = 8

    /** …and from this one the least it gets, smoothly in between. */
    const val MUSIC_NONE_FROM_KMH = 40

    /** Canvas first: the music's share on the road, whatever the speed (map first: none). */
    const val MUSIC_ON_ROAD = 0.7f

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
}
