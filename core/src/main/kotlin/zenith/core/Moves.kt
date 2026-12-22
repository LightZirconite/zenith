package zenith.core

import kotlin.math.PI

/**
 * How everything moves, on Android and on iPhone: a handful of springs and one way to appear, so
 * the whole app moves with the same hand. A spring is said the way SwiftUI does ([Spring.response],
 * [Spring.damping]); Compose reads its [Spring.stiffness].
 *
 * What leaves always goes faster than what arrives, and nothing waits before moving: a screen's
 * parts only follow one another by a few hundredths of a second ([turnMs]).
 */
object Moves {
    /**
     * [response]: how long it takes to get there, in seconds. [damping]: 1 settles without passing
     * its place, less passes it a little and comes back.
     */
    class Spring(val response: Float, val damping: Float) {
        /** For a mass of 1, as Compose counts it. */
        val stiffness: Float = (2 * PI / response).let { (it * it).toFloat() }
    }

    /** Under the finger: a switch, a word that turns into another, a small button. */
    val TOUCH = Spring(0.3f, 0.86f)

    /** What changes place or size: a page, a bar, the player, the speed. Never passes its place. */
    val GLIDE = Spring(0.42f, 1f)

    /** What arrives: a card, a window, a chip, the alert island. A touch of give at the end. */
    val ARRIVE = Spring(0.46f, 0.8f)

    /** Something small to notice: a check, a heart, a new limit. */
    val POP = Spring(0.38f, 0.58f)

    /** The scenery: the map giving way to the music's video, the light. */
    val DRIFT = Spring(0.95f, 1f)

    /** [TOUCH], [GLIDE], [ARRIVE], [POP], [DRIFT], in that order (the iPhone reads them by number). */
    val ALL = listOf(TOUCH, GLIDE, ARRIVE, POP, DRIFT)

    /** Fading in, fading out. */
    const val FADE_IN_MS = 240
    const val FADE_OUT_MS = 150

    /** A thing appears from this size, and leaves toward [LEAVE_SCALE]. */
    const val APPEAR_SCALE = 0.92f
    const val LEAVE_SCALE = 0.96f

    /**
     * Words and small drawings also sharpen out of [MIST] (dp) of blur as they arrive, sharp again in
     * [MIST_MS]: while still fading in, so nothing in place is ever blurred. Never on a spring (it
     * trails for half a second), never as they leave, nor on glass, a video or a whole page.
     */
    const val MIST = 6f
    const val MIST_MS = 160

    /** Below this (dp), no blur at all: it would no longer show, yet still cost a drawing apart. */
    const val MIST_MIN = 0.4f

    /**
     * A change of screen (Start, Stop) is over by then. What takes the phone a moment to build or to
     * take down (the map, a video, the sound) waits for it: done during the movement, it would freeze it.
     */
    const val SETTLE_MS = 600L

    /** A screen's parts follow one another, this far apart... */
    private const val TURN_MS = 40

    /** ...the late ones together: the last row of a long page does not keep anyone waiting. */
    private const val TURNS = 7

    /** When the part number [index] of a screen starts to appear. */
    fun turnMs(index: Int): Int = index.coerceIn(0, TURNS) * TURN_MS
}
