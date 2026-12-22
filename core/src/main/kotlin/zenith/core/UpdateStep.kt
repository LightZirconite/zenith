package zenith.core

/**
 * What a check for a new version leads to. An update the phone or the driver refused keeps its file
 * and is left alone for a while ([HOLD_MS] when the install failed, [UpdateReminder.holdMs] when the
 * driver put it off), unless asked for ("Rechercher maintenant"), instead of being downloaded and
 * offered again every two minutes; a newer version starts afresh.
 */
enum class UpdateStep {
    /** Nothing newer than what is installed. */
    UP_TO_DATE,

    /** Newer, but refused a moment ago: not now. */
    REFUSED,

    /** Newer, and already on the phone. */
    INSTALL,
    DOWNLOAD;

    companion object {
        const val HOLD_MS = 12 * 3_600_000L

        /**
         * Builds: the [latest] published, the [installed] one, the last one [refused] (null: none)
         * and how long ago, left alone for [holdMs]; [kept]: the whole file of the latest is here.
         */
        fun of(
            latest: Long,
            installed: Long,
            refused: Long?,
            refusedAgoMs: Long,
            kept: Boolean,
            forced: Boolean,
            holdMs: Long = HOLD_MS,
        ): UpdateStep = when {
            latest <= installed -> UP_TO_DATE
            latest == refused && !forced && refusedAgoMs in 0 until holdMs -> REFUSED
            kept -> INSTALL
            else -> DOWNLOAD
        }
    }
}
