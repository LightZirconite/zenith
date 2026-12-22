package zenith.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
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
        val mine = TileStamp(1_000, crc = 7)
        assertTrue(TileCache.outdated(mine, published = TileStamp(1_001, crc = 8), ageMs = 0))
        assertFalse(TileCache.outdated(mine, published = mine, ageMs = 200 * day))
        // One limit changed, the size did not.
        assertTrue(TileCache.outdated(mine, published = TileStamp(1_000, crc = 8), ageMs = 0))
        // No manifest: only its age says.
        assertFalse(TileCache.outdated(mine, published = null, ageMs = 29 * day))
        assertTrue(TileCache.outdated(mine, published = null, ageMs = 31 * day))
    }

    @Test
    fun `without a CRC on one side, the size alone says`() {
        assertFalse(TileCache.outdated(TileStamp(1_000, crc = 7), published = TileStamp(1_000, crc = null), ageMs = 200 * day))
        assertFalse(TileCache.outdated(TileStamp(1_000, crc = null), published = TileStamp(1_000, crc = 7), ageMs = 200 * day))
        assertTrue(TileCache.outdated(TileStamp(1_000, crc = null), published = TileStamp(1_001, crc = 7), ageMs = 0))
    }

    private fun gzip(text: String) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    @Test
    fun `the CRC of a tile is read at the end of its file`() {
        // Enough of them for the highest bit of each byte to be met set.
        for (n in 0..40) {
            val text = "{\"v\":1,\"segments\":[$n]}"
            val file = gzip(text)
            val crc = CRC32().apply { update(text.toByteArray()) }.value
            assertEquals(TileStamp(file.size.toLong(), crc), TileStamp.of(file.size.toLong(), file.takeLast(TileStamp.TAIL_BYTES).toByteArray()))
        }
        assertEquals(TileStamp(3, null), TileStamp.of(3, ByteArray(3)))
    }

    @Test
    fun `the manifest gives each tile's size, and its CRC when it has one`() {
        val before = """{"v":1,"schema":3,"tiles":{"roads_97_4.json.gz":10064094}}"""
        assertEquals(mapOf("roads_97_4.json.gz" to TileStamp(10_064_094, null)), TileStamp.published(before))
        val now = """{"v":1,"tiles":{"a":5,"b":6},"crc32":{"a":4294967295},"counts":{"segments":3}}"""
        assertEquals(mapOf("a" to TileStamp(5, 4_294_967_295), "b" to TileStamp(6, null)), TileStamp.published(now))
        for (bad in listOf("", "<html>", "{}", """{"tiles":3}""")) assertFails { TileStamp.published(bad) }
    }
}
