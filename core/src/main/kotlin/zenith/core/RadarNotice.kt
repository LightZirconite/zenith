package zenith.core

/**
 * The radar being announced, as a notification: what stands in for the Live Activity on an iPhone
 * that has none (LiveContainer, or the extension left out at the install), behind Waze or on the
 * lock screen. Once per radar and per drive, silent (the voice speaks), gone once the radar is
 * passed, ignored, or Zenith is in front.
 */
class RadarNotice {
    enum class Step { NONE, POST, REMOVE }

    private val told = mutableSetOf<String>()
    private var shown: String? = null

    /** [radar]: the one announced now; [inFront]: Zenith is on screen and shows it itself. */
    fun update(radar: String?, inFront: Boolean): Step {
        if (radar != null && radar == shown && !inFront) return Step.NONE
        if (radar != null && !inFront && told.add(radar)) {
            shown = radar
            return Step.POST
        }
        val was = shown
        shown = null
        return if (was == null) Step.NONE else Step.REMOVE
    }

    companion object {
        /** Under the radar's name; it stays a while on screen, so no distance. */
        fun text(limitKmh: Int?, road: String?): String {
            val where = if (road.isNullOrBlank()) "Devant toi" else "Devant toi, $road"
            return if (limitKmh == null) "$where." else "$where. Limite $limitKmh."
        }
    }
}
