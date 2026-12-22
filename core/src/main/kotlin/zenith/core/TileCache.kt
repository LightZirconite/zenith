package zenith.core

/**
 * Which cached road tiles to delete, and which to fetch again. A tile not used for [MAX_IDLE_MS]
 * goes, never one wanted now, so the cache of a head unit with little storage does not keep every
 * tile it ever drove through.
 * Each app keeps the last use of each tile in a small record of its own: the file's date says when
 * it was downloaded, and drives its refresh.
 */
object TileCache {
    const val DAY_MS = 24 * 3_600_000L
    const val MAX_IDLE_MS = 90 * DAY_MS

    /** Without the published sizes, a tile downloaded this long ago is fetched again. */
    const val MAX_AGE_MS = 30 * DAY_MS

    /** A tile's last use is written at most once a day. */
    const val TOUCH_EVERY_MS = DAY_MS

    /**
     * 2026-01-01: a clock before it is wrong (head unit started without network). Nothing is
     * deleted then, and a last use written before it is not trusted (it would look years old once
     * the clock is right, and the tiles an offline head unit lives on would go).
     */
    const val CLOCK_FLOOR_MS = 1_767_225_600_000L

    /** Tile files to delete, and the last-use record to keep (cached tiles only). */
    data class Plan(val stale: List<String>, val lastUsed: Map<String, Long>)

    /**
     * [cached]: tile files on disk; [lastUsedMs]: the record; [wanted]: tiles around the car now
     * (never deleted; their use is written as they load). A tile missing from the record (cached
     * before it existed), or whose time cannot be right, starts its count now. The record changes
     * only when a tile goes or starts its count: most drives write nothing.
     */
    fun plan(cached: Collection<String>, lastUsedMs: Map<String, Long>, nowMs: Long, wanted: Set<String>): Plan {
        if (nowMs < CLOCK_FLOOR_MS) return Plan(emptyList(), lastUsedMs.filterKeys { it in cached })
        val stale = ArrayList<String>()
        val kept = HashMap<String, Long>()
        for (name in cached.distinct()) {
            val last = lastUsedMs[name]?.takeIf { it in CLOCK_FLOOR_MS..nowMs } ?: nowMs
            if (name !in wanted && nowMs - last >= MAX_IDLE_MS) stale += name else kept[name] = last
        }
        return Plan(stale, kept)
    }

    /**
     * The tile on the phone ([bytes], downloaded [ageMs] ago) is no longer the published one: another
     * size than the manifest gives ([published], null unknown: its age then decides).
     */
    fun outdated(bytes: Long, published: Long?, ageMs: Long): Boolean =
        if (published != null) published != bytes else ageMs > MAX_AGE_MS

    /** A tile is used now: true when its record must be written ([lastUsedMs] null: none yet). */
    fun touch(lastUsedMs: Long?, nowMs: Long): Boolean =
        nowMs >= CLOCK_FLOOR_MS &&
            (lastUsedMs == null || lastUsedMs !in CLOCK_FLOOR_MS..nowMs || nowMs - lastUsedMs >= TOUCH_EVERY_MS)
}
