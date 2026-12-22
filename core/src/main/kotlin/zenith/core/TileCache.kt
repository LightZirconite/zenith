package zenith.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull

/**
 * What tells one build of a road tile from another: its size and the CRC-32 of its content ([crc],
 * null when not known). Most rebuilt tiles change size, but one limit turned from 50 to 30 may not.
 */
data class TileStamp(val bytes: Long, val crc: Long?) {
    companion object {
        /** The end of a gzip file that holds its CRC (RFC 1952: CRC-32, then the length, 4 bytes each, lowest first). */
        const val TAIL_BYTES = 8

        /**
         * A tile on the phone, from its size and its last [TAIL_BYTES] bytes: nothing to compute.
         * The CRC is that of the content: the file itself also holds the time it was built, so a
         * checksum of the whole would see every tile change every week.
         */
        fun of(bytes: Long, tail: ByteArray): TileStamp {
            val crc = if (tail.size == TAIL_BYTES) (3 downTo 0).fold(0L) { sum, i -> (sum shl 8) or (tail[i].toLong() and 0xFF) } else null
            return TileStamp(bytes, crc)
        }

        /**
         * The published tiles, by file name (manifest.json of the data release): sizes in "tiles",
         * CRCs in "crc32" (absent before 12/2026). Throws on a file that is not a manifest.
         */
        fun published(manifest: String): Map<String, TileStamp> {
            val root = Json.parseToJsonElement(manifest).jsonObject
            val crcs = root["crc32"] as? JsonObject
            return root.getValue("tiles").jsonObject.mapValues { (name, size) ->
                TileStamp(size.jsonPrimitive.long, (crcs?.get(name) as? JsonPrimitive)?.longOrNull)
            }
        }
    }
}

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

    /** Without the manifest, a tile downloaded this long ago is fetched again. */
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
     * The tile on the phone ([mine], downloaded [ageMs] ago) is no longer the published one: another
     * size or another content than the manifest gives ([published], null unknown: its age then
     * decides). A CRC missing on either side says nothing.
     */
    fun outdated(mine: TileStamp, published: TileStamp?, ageMs: Long): Boolean = when {
        published == null -> ageMs > MAX_AGE_MS
        published.bytes != mine.bytes -> true
        else -> published.crc != null && mine.crc != null && published.crc != mine.crc
    }

    /** A tile is used now: true when its record must be written ([lastUsedMs] null: none yet). */
    fun touch(lastUsedMs: Long?, nowMs: Long): Boolean =
        nowMs >= CLOCK_FLOOR_MS &&
            (lastUsedMs == null || lastUsedMs !in CLOCK_FLOOR_MS..nowMs || nowMs - lastUsedMs >= TOUCH_EVERY_MS)
}
