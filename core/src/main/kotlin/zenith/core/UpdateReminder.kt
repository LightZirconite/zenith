package zenith.core

/**
 * How Zenith insists on an update the driver keeps putting off, the same on Android and iPhone:
 * each "Plus tard" holds less than the one before, and from the third time the window says so and
 * comes back almost each time home shows. Never a wall: a drive (the radar alerts) can always be
 * started without the update. The count starts again once an update went in.
 */
object UpdateReminder {
    /** Android: without an answer, the window installs by itself after this long. */
    const val COUNTDOWN_S = 10

    /** Lines of the version's notes in the window: it stays short, its buttons in sight. */
    const val NOTES = 5

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS

    /** Handed over to SideStore (iPhone): the window leaves it this long before asking again. */
    const val HANDED_OVER_MS = 10 * MINUTE_MS

    /** How long the window stays away once the update has been put off [putOffs] times, this one included. */
    fun holdMs(putOffs: Int): Long = when {
        putOffs <= 1 -> 4 * HOUR_MS
        putOffs == 2 -> HOUR_MS
        else -> 10 * MINUTE_MS
    }

    /** Put off twice already: the window insists, its way out steps back. */
    fun firm(putOffs: Int): Boolean = putOffs >= 2

    /** The button that puts it off, after [putOffs] times: it says when the window comes back. */
    fun laterLabel(putOffs: Int): String = when {
        firm(putOffs) -> "Continuer sans installer"
        putOffs == 1 -> "Plus tard · rappel dans 1 heure"
        else -> "Plus tard · rappel dans 4 heures"
    }

    /** What the window adds once it insists; null before. */
    fun nudge(putOffs: Int): String? =
        if (firm(putOffs)) "Déjà repoussée $putOffs fois : tu roules avec une ancienne version de Zenith, sans ces changements." else null
}
