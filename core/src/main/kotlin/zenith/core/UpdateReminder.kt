package zenith.core

/**
 * How Zenith insists on an update the driver keeps putting off, the same on Android and iPhone:
 * each "Plus tard" holds less than the one before, and from the third time the window says so and
 * comes back almost each time home shows. The count starts again once an update went in.
 *
 * Whoever never opens Zenith (it starts by itself in the car) is told by voice once the drive is under
 * way, then by a notification at the arrival. Behind for [LATE_MS], the window at home has no "Plus
 * tard" any more. The road is never blocked: the drives and their alerts go on whatever the version,
 * and at home an update that cannot go in (refused by the phone, no network) lets Zenith through.
 */
object UpdateReminder {
    /** Android: without an answer, the window installs by itself after this long. */
    const val COUNTDOWN_S = 10

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS

    /** Handed over to SideStore (iPhone): the window leaves it this long before asking again. */
    const val HANDED_OVER_MS = 10 * MINUTE_MS

    /** Behind for this long, the update is no longer a choice at home. */
    private const val LATE_MS = 14 * 24 * HOUR_MS

    /** Said again on the next day's first drive; late, on each drive (not on one picked up again). */
    private const val SAID_FOR_MS = 20 * HOUR_MS
    private const val SAID_LATE_FOR_MS = HOUR_MS

    /** The drive is under way: its start has settled, the car moves. */
    private const val CALM_AFTER_MS = 20_000L
    private const val CALM_KMH = 20

    /** A newer version has been waiting since [behindSinceMs] (0: none is). */
    fun late(behindSinceMs: Long, nowMs: Long): Boolean = behindSinceMs > 0 && nowMs - behindSinceMs >= LATE_MS

    /** Does a drive that starts by itself remind the driver, last reminded at [lastMs] (0: never)? */
    fun reminds(late: Boolean, lastMs: Long, nowMs: Long): Boolean =
        nowMs - lastMs !in 0 until if (late) SAID_LATE_FOR_MS else SAID_FOR_MS

    /** The moment to say it: driving for [shownMs], and nothing about a radar to be heard ([alerting]). */
    fun calm(shownMs: Long, speedKmh: Int?, alerting: Boolean): Boolean =
        shownMs >= CALM_AFTER_MS && (speedKmh ?: 0) >= CALM_KMH && !alerting

    /** Said on the road: it asks nothing before the arrival, a phone is not touched at the wheel. */
    fun spoken(late: Boolean): String =
        if (late) "Ta version de Zenith a plus de deux semaines de retard. À l'arrivée, ouvre Zenith pour la mettre à jour."
        else "Une mise à jour de Zenith est disponible. Pense à la faire à l'arrivée."

    /** The settings' words about it. */
    const val EXPLAINED = "Quand Zenith démarre tout seul et qu'une mise à jour attend, il te le dit une fois à la voix en roulant, puis " +
        "laisse une notification à l'arrivée. Après 2 semaines, la mise à jour devient obligatoire à l'ouverture ; sur la route, les " +
        "alertes ne sont jamais coupées."

    /** The notification left at the arrival. */
    fun noticeTitle(late: Boolean): String = if (late) "Mise à jour de Zenith obligatoire" else "Mise à jour de Zenith à faire"

    const val NOTICE_TEXT = "Touche pour l'installer, avant ton prochain trajet."

    /** The window's title. */
    fun title(late: Boolean): String = if (late) "Mise à jour obligatoire" else "Mise à jour prête"

    /** How long the window stays away once the update has been put off [putOffs] times, this one included. */
    fun holdMs(putOffs: Int, late: Boolean = false): Long = when {
        late -> 10 * MINUTE_MS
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
    fun nudge(putOffs: Int, late: Boolean = false): String? = when {
        late -> "Ta version de Zenith a plus de 2 semaines de retard."
        firm(putOffs) -> "Déjà repoussée $putOffs fois : tu roules avec une ancienne version de Zenith, sans ces changements."
        else -> null
    }
}
