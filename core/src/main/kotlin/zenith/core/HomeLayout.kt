package zenith.core

/**
 * The sizes of home, the same on Android and iPhone, from the room the screen leaves (dp or points,
 * inside its safe area).
 *
 * Upright: the logo, the name and the radars in the middle, the buttons at the bottom. Lying down
 * (a phone across, a tablet, a car screen): the words and the buttons in a [column] at the bottom
 * left, under the driver's hand, and the logo as large as the rest of the screen allows.
 */
class HomeLayout private constructor(
    /** The logo's square; the arc fills [ARC] of it, the rest is empty (room for the icon's masks, and the glow). */
    val logo: Float,
    /** Size of the name's letters. */
    val title: Float,
    /** Width of the words and buttons when lying down, 0 upright. */
    val column: Float,
    /** From the screen's edges to the column when lying down. */
    val margin: Float,
    /** Height of the Start bar. */
    val bar: Float,
    /** Too low for everything at once: after a drive, the trip takes the place of the radars line. */
    val low: Boolean,
) {
    companion object {
        /** The arc's share of the logo's square. */
        const val ARC = 0.5f

        private const val LOGO_UPRIGHT = 232f
        private const val TITLE_UPRIGHT = 44f

        /** From this height a screen lying down is a tablet's. */
        private const val TALL = 560f

        fun upright(width: Float, height: Float): HomeLayout {
            val logo = minOf(width * 0.6f, height * 0.34f, 340f)
            return HomeLayout(
                logo = logo,
                title = TITLE_UPRIGHT * (logo / LOGO_UPRIGHT).coerceIn(1f, 1.36f),
                column = 0f,
                margin = 0f,
                bar = 68f,
                low = false,
            )
        }

        fun across(width: Float, height: Float): HomeLayout {
            val tall = height >= TALL
            val margin = if (tall) 44f else 24f
            val column = (width * 0.42f).coerceIn(280f, 440f)
            return HomeLayout(
                logo = minOf(height * 1.35f, (width - margin - column) * 1.3f, 900f).coerceAtLeast(160f),
                title = (height * 0.155f).coerceIn(44f, 88f),
                column = column,
                margin = margin,
                bar = if (tall) 68f else 60f,
                low = !tall,
            )
        }
    }
}
