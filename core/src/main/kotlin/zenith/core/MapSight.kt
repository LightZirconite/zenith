package zenith.core

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

/**
 * Says when the online map has nothing to show where the car is (no network and never seen here, a
 * server down): Zenith then draws its own roads over it ([RoadSketch]) until it comes back. What the
 * phone kept of the map counts as much as what has just come. Main thread.
 */
class MapSight {
    enum class Tile { ASKED, SHOWN, FAILED }

    private var styleAskedMs: Long? = null
    private var styleFailed = false
    private var styleLoaded = false

    /** Tiles asked of the network and not there yet, with when; [Long.MIN_VALUE] once refused. */
    private val waiting = LinkedHashMap<Long, Long>()
    private val shown = LinkedHashSet<Long>()

    /** The map's style, asked for at [nowMs]. */
    fun styleAsked(nowMs: Long) {
        styleAskedMs = nowMs
        styleFailed = false
        styleLoaded = false
    }

    fun styleLoaded() {
        styleLoaded = true
        styleFailed = false
    }

    fun styleFailed() {
        if (!styleLoaded) styleFailed = true
    }

    /** What became of the tile [x], [y] of zoom [z]. */
    fun tile(what: Tile, z: Int, x: Int, y: Int, nowMs: Long) {
        // The far view of the whole country, under the roads: says nothing of them.
        if (z < ROADS_FROM_Z) return
        val key = key(z, x, y)
        when (what) {
            Tile.ASKED -> if (key !in shown && waiting[key] != REFUSED) waiting.kept(key, nowMs)
            Tile.FAILED -> if (key !in shown) waiting.kept(key, REFUSED)
            Tile.SHOWN -> {
                waiting.remove(key)
                shown.remove(key)
                shown.add(key)
                if (shown.size > KEPT) shown.remove(shown.first())
            }
        }
    }

    private fun LinkedHashMap<Long, Long>.kept(key: Long, value: Long) {
        remove(key)
        put(key, value)
        if (size > KEPT) remove(keys.first())
    }

    /** No road of the online map can be seen at [p]. */
    fun blind(p: LatLon, nowMs: Long): Boolean {
        if (!styleLoaded) {
            val asked = styleAskedMs ?: return false
            return styleFailed || nowMs - asked >= SLOW_MS
        }
        var missing = false
        for (z in ROADS_FROM_Z..LAST_Z) {
            val key = keyAt(p, z)
            if (key in shown) return false
            val since = waiting[key] ?: continue
            if (since == REFUSED || nowMs - since >= SLOW_MS) missing = true
        }
        return missing
    }

    companion object {
        /** Longer than this without an answer: the driver is not left looking at nothing. */
        const val SLOW_MS = 8_000L

        /** How often to ask [blind]. */
        const val EVERY_MS = 500L

        /** The style's tiles with roads one can follow, down to the finest it has. */
        private const val ROADS_FROM_Z = 10
        private const val LAST_Z = 14
        private const val KEPT = 400
        private const val REFUSED = Long.MIN_VALUE

        private fun key(z: Int, x: Int, y: Int): Long = (z.toLong() shl 40) or (x.toLong() shl 20) or y.toLong()

        private fun keyAt(p: LatLon, z: Int): Long {
            val n = 1 shl z
            val x = floor((p.lon + 180) / 360 * n).toInt().coerceIn(0, n - 1)
            val y = floor((1 - asinh(tan(rad(p.lat))) / PI) / 2 * n).toInt().coerceIn(0, n - 1)
            return key(z, x, y)
        }
    }
}
