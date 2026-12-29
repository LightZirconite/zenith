package zenith.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MapSightTest {
    private val paris = LatLon(48.8566, 2.3522)

    // Known tile of the centre of Paris: 14/8299/5636 (openstreetmap.org), and those above it.
    private fun MapSight.paris(what: MapSight.Tile, z: Int, nowMs: Long) = tile(what, z, 8299 shr (14 - z), 5636 shr (14 - z), nowMs)

    private fun ready() = MapSight().apply {
        styleAsked(0)
        styleLoaded()
    }

    @Test
    fun `no style, no map`() {
        val sight = MapSight()
        assertFalse(sight.blind(paris, 0))
        sight.styleAsked(1_000)
        assertFalse(sight.blind(paris, 2_000))
        assertTrue(sight.blind(paris, 1_000 + MapSight.SLOW_MS))
        sight.styleLoaded()
        assertFalse(sight.blind(paris, 20_000))
        sight.styleAsked(30_000)
        sight.styleFailed()
        assertTrue(sight.blind(paris, 30_001))
    }

    @Test
    fun `a refused tile here, until it comes`() {
        val sight = ready()
        sight.paris(MapSight.Tile.ASKED, 14, 100)
        assertFalse(sight.blind(paris, 200))
        sight.paris(MapSight.Tile.FAILED, 14, 300)
        assertTrue(sight.blind(paris, 301))
        // Elsewhere: nothing is wrong.
        assertFalse(sight.blind(LatLon(48.95, 2.6), 301))
        // Asked again: still nothing to see.
        sight.paris(MapSight.Tile.ASKED, 14, 400)
        assertTrue(sight.blind(paris, 401))
        sight.paris(MapSight.Tile.SHOWN, 14, 500)
        assertFalse(sight.blind(paris, 501))
        // Kept by the phone, its renewal refused: it still shows.
        sight.paris(MapSight.Tile.FAILED, 14, 600)
        assertFalse(sight.blind(paris, 601))
    }

    @Test
    fun `a slow tile, or a wider one that is there`() {
        val sight = ready()
        sight.paris(MapSight.Tile.ASKED, 13, 100)
        assertTrue(sight.blind(paris, 100 + MapSight.SLOW_MS))
        // The wider view's tile is drawn larger in its place.
        sight.paris(MapSight.Tile.SHOWN, 12, 200)
        assertFalse(sight.blind(paris, 100 + MapSight.SLOW_MS))
        // The whole country says nothing of the roads.
        val far = ready()
        far.paris(MapSight.Tile.SHOWN, 6, 0)
        far.paris(MapSight.Tile.FAILED, 14, 0)
        assertTrue(far.blind(paris, 1))
    }
}
