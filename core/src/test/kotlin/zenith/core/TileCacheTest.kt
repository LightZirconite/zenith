package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TileCacheTest {
    private val day = TileCache.DAY_MS
    private val now = TileCache.CLOCK_FLOOR_MS + 400 * day

    @Test
    fun `a tile unused for 90 days goes, a recent one stays`() {
        val plan = TileCache.plan(
            cached = listOf("roads_97_4.json.gz", "roads_91_9.json.gz"),
            lastUsedMs = mapOf("roads_97_4.json.gz" to now - 90 * day, "roads_91_9.json.gz" to now - 89 * day),
            nowMs = now,
            wanted = emptySet(),
        )
        assertEquals(listOf("roads_97_4.json.gz"), plan.stale)
        assertEquals(mapOf("roads_91_9.json.gz" to now - 89 * day), plan.lastUsed)
    }

    @Test
    fun `a tile wanted now never goes`() {
        val plan = TileCache.plan(listOf("a"), mapOf("a" to now - 300 * day), now, setOf("a"))
        assertTrue(plan.stale.isEmpty())
        // Its use is written as it loads (touch): the plan leaves the record as it is.
        assertEquals(mapOf("a" to now - 300 * day), plan.lastUsed)
    }

    @Test
    fun `an unchanged cache leaves the record as it is`() {
        val record = mapOf("a" to now - 3 * day, "b" to now - 80 * day)
        assertEquals(record, TileCache.plan(listOf("a", "b"), record, now, setOf("a")).lastUsed)
    }

    @Test
    fun `a tile cached before the record starts its count now`() {
        val plan = TileCache.plan(listOf("a"), emptyMap(), now, emptySet())
        assertTrue(plan.stale.isEmpty())
        assertEquals(mapOf("a" to now), plan.lastUsed)
    }

    @Test
    fun `the record forgets the tiles no longer on disk`() {
        val plan = TileCache.plan(listOf("a"), mapOf("a" to now - day, "gone" to now - day), now, emptySet())
        assertEquals(setOf("a"), plan.lastUsed.keys)
    }

    @Test
    fun `a wrong clock deletes nothing`() {
        // A head unit started without network, clock in 2000: nothing goes, the record is kept as it is.
        val early = 946_684_800_000L
        val plan = TileCache.plan(listOf("a", "b"), mapOf("a" to now - 200 * day), early, emptySet())
        assertTrue(plan.stale.isEmpty())
        assertEquals(mapOf("a" to now - 200 * day), plan.lastUsed)
        assertFalse(TileCache.touch(null, early))
    }

    @Test
    fun `a time written by a wrong clock is not trusted`() {
        // Written before the floor (clock in the past) or after now (clock in the future): starts now.
        val plan = TileCache.plan(listOf("a", "b"), mapOf("a" to 946_684_800_000L, "b" to now + 30 * day), now, emptySet())
        assertTrue(plan.stale.isEmpty())
        assertEquals(mapOf("a" to now, "b" to now), plan.lastUsed)
    }

    @Test
    fun `the last use is written at most once a day`() {
        assertTrue(TileCache.touch(null, now))
        assertFalse(TileCache.touch(now - day + 1, now))
        assertTrue(TileCache.touch(now - day, now))
        assertTrue(TileCache.touch(now + day, now))
        assertTrue(TileCache.touch(946_684_800_000L, now))
    }

    @Test
    fun `a tile rebuilt since is fetched again, the same one never`() {
        assertTrue(TileCache.outdated(1_000, published = 1_001, ageMs = 0))
        assertFalse(TileCache.outdated(1_000, published = 1_000, ageMs = 200 * day))
        // No manifest: only its age says.
        assertFalse(TileCache.outdated(1_000, published = null, ageMs = 29 * day))
        assertTrue(TileCache.outdated(1_000, published = null, ageMs = 31 * day))
    }
}
