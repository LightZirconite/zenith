package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class TileReaderTest {
    @Test
    fun `reads every field, with escapes, negatives and exponents`() {
        val tile = """{"v":1,"segments":[
            [12,3,4,1,130,null,1,0,"Rue \"de\" lécole \\ A\/B",[48.084251,-1.5e-05,48.0,-0.25]],
            [13 , 4 , 5 , 0 , 50 , 90 , null , null , null , [ 1 , 2 , 3 , 4 ] ]
        ],"after":{"x":[1,"]"]}}"""
        val (a, b) = RoadTiles.parse(tile)
        assertEquals(12L, a.id)
        assertEquals(3L, a.fromNode)
        assertEquals(4L, a.toNode)
        assertEquals(true, a.oneway)
        assertEquals(130, a.maxspeedForward)
        assertNull(a.maxspeedBackward)
        assertEquals(LimitSource.IMPLICIT, a.limitSource)
        assertEquals("motorway", a.roadClass)
        assertEquals("Rue \"de\" lécole \\ A/B", a.name)
        assertEquals(listOf(LatLon(48.084251, -1.5e-05), LatLon(48.0, -0.25)), a.points)
        assertEquals(false, b.oneway)
        assertEquals(LimitSource.INFERRED, b.limitSource)
        assertNull(b.roadClass)
        assertNull(b.name)
        assertEquals(listOf(LatLon(1.0, 2.0), LatLon(3.0, 4.0)), b.points)
    }

    @Test
    fun `decimals read exactly as toDouble reads them`() {
        val values = listOf("48.084251", "1.854119", "-4.4869", "0.000012", "43.7", "7.2650001", "-0.5", "42", "51.08999999999999", "45")
        val tile = """{"segments":[[1,1,2,0,null,null,0,0,null,[${values.joinToString(",")}]]]}"""
        val read = RoadTiles.parse(tile).single().points.flatMap { listOf(it.lat, it.lon) }
        assertEquals(values.map { it.toDouble() }, read)
    }

    @Test
    fun `a row with bad or too few points is skipped, the tile kept`() {
        val tile = """{"segments":[[1,1,2,0,null,null,0,0,null,[45.0,3.0]],[2,1,2,0,null,null,0,0,null,[45.0,"x",45.1,3.1]],[3,1,2,0,null,null,0,0,null,[45.0,3.0,45.1,3.1]]]}"""
        assertEquals(listOf(3L), RoadTiles.parse(tile).map { it.id })
    }

    @Test
    fun `a damaged tile fails instead of loading half`() {
        assertFailsWith<IllegalArgumentException> { RoadTiles.parse("""{"segments":[[1,1,2,0,null,null,0,0,null,[45.0,3.0,45.1""") }
        assertFailsWith<IllegalArgumentException> { RoadTiles.parse("""{"segments":[["x",1,2,0,null,null,0,0,null,[45.0,3.0,45.1,3.1]]]}""") }
    }

    @Test
    fun `tunnels are put on their segments`() {
        val rows = """[1,1,2,0,50,50,0,2,"T",[45.0,5.0,45.01,5.0]],[2,2,3,0,50,50,0,2,"T",[45.01,5.0,45.02,5.0]]"""
        assertEquals(listOf(false, true), RoadTiles.parse("""{"v":1,"segments":[$rows],"tunnels":[2, 99]}""").map { it.tunnel })
        assertEquals(listOf(false, false), RoadTiles.parse("""{"v":1,"segments":[$rows],"tunnels":[]}""").map { it.tunnel })
        assertEquals(listOf(false, false), RoadTiles.parse("""{"v":1,"segments":[$rows]}""").map { it.tunnel })
    }

    @Test
    fun `names and limits are shared between segments`() {
        val tile = """{"segments":[[1,1,2,0,130,130,0,0,"A 6",[45.0,3.0,45.1,3.1]],[2,2,3,0,130,130,0,0,"A 6",[45.1,3.1,45.2,3.2]]]}"""
        val (a, b) = RoadTiles.parse(tile)
        assertSame(a.name, b.name)
        assertSame(a.maxspeedForward, b.maxspeedBackward)
    }

    @Test
    fun `a source in small blocks reads the same as the whole text`() {
        val tile = """{"v":1,"segments":[[376117621000,1,2,0,70,70,0,4,"Route des Marines de Borgo",[42.123456,9.4567891,42.1240001,9.457]]]}"""
        var at = 0
        val small = CharSource { into ->
            if (at >= tile.length) -1 else {
                into[0] = tile[at++]
                1
            }
        }
        assertEquals(RoadTiles.parse(tile), RoadTiles.parse(small))
    }

    @Test
    fun `segments at a node keep their order, a loop counted at both ends`() {
        fun seg(id: Long, from: Long, to: Long) = RoadSegment(id, from, to, listOf(LatLon(45.0, 3.0), LatLon(45.001, 3.001)))
        val network = RoadNetwork(listOf(seg(1, 10, 20), seg(2, 30, 10), seg(3, 10, 10), seg(4, 20, 30)))
        assertEquals(listOf(1L, 2L, 3L, 3L), network.segmentsAt(10).map { it.id })
        assertEquals(listOf(1L, 4L), network.segmentsAt(20).map { it.id })
        assertEquals(emptyList(), network.segmentsAt(99))
    }
}
