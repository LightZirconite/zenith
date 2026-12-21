package zenith.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PracticeTest {
    private val seeds = 1..8

    private fun road(
        id: Long, from: Long, to: Long, y0: Double, y1: Double,
        junctions: List<RoadJunction> = emptyList(), hazards: List<RoadHazard> = emptyList(), limit: Int = 50,
        x0: Double = 0.0, x1: Double = 0.0, name: String = "Rue des Lilas", roadClass: String = "residential",
    ) = RoadSegment(
        id, from, to, listOf(Sim.ll(x0, y0), Sim.ll(x1, y1)), false, limit, limit,
        roadClass = roadClass, name = name, hazards = hazards, junctions = junctions,
    )

    private fun drive(network: RoadNetwork, toY: Double, speedMps: Double, seed: Int, practice: Boolean = true): List<DriveSnapshot> {
        val session = DrivingSession(network, emptyList())
        session.practice = practice
        return DrivingSession.replay(Sim.drive(listOf(0.0 to 0.0, 0.0 to toY), speedMps, noiseM = 4.0, seed = seed), session)
    }

    private val atY = { s: DriveSnapshot -> Sim.frame.toXY(s.position).y }

    /** Each vibration with where the car was. */
    private fun List<DriveSnapshot>.buzzes(): List<Pair<Buzz, Double>> =
        flatMap { s -> s.practice?.buzzes.orEmpty().map { it to atY(s) } }

    @Test
    fun `a tile's junctions go on their segment, unknown kinds, bad ends and extra columns skipped`() {
        val tile = """{"v":1,"segments":[
            [1000,1,2,0,50,50,0,6,"Rue A",[45.0,3.0,45.001,3.0]],
            [2000,2,3,0,50,50,0,6,"Rue A",[45.001,3.0,45.002,3.0]]
        ],"junctions":[[1000,4,1],[1000,0,2,"later"],[2000,9,1],[2000,2,7],[7,1,1]]}"""
        val (a, b) = RoadTiles.parse(tile)
        assertEquals(listOf(RoadJunction(JunctionKind.PRIORITY_RIGHT, true), RoadJunction(JunctionKind.STOP, false)), a.junctions)
        assertEquals(emptyList(), b.junctions)
    }

    @Test
    fun `old tiles without junctions still read`() {
        val tile = """{"v":1,"segments":[[1000,1,2,0,50,50,0,6,"Rue A",[45.0,3.0,45.001,3.0]]],"hazards":[]}"""
        assertEquals(emptyList(), RoadTiles.parse(tile).single().junctions)
    }

    @Test
    fun `each junction ahead is felt once, a few seconds before, priority to the right twice`() {
        val network = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 600.0, junctions = listOf(RoadJunction(JunctionKind.PRIORITY_RIGHT, true))),
                road(2, 2, 3, 600.0, 1_000.0, junctions = listOf(RoadJunction(JunctionKind.STOP, true))),
                road(3, 3, 4, 1_000.0, 1_400.0),
                // The side street at the first junction.
                road(9, 2, 9, 600.0, 600.0, x1 = 200.0, name = "Rue des Roses"),
            ),
        )
        for (seed in seeds) {
            val snaps = drive(network, 1_300.0, 13.9, seed)
            val felt = snaps.buzzes()
            assertEquals(listOf(Buzz.PRIORITY, Buzz.INFO), felt.map { it.first }, "seed $seed")
            val range = PracticeWatch.rangeM(50.0)
            assertTrue(600.0 - felt[0].second in 40.0..range + 20, "seed $seed: priority at ${felt[0].second}")
            assertTrue(1_000.0 - felt[1].second in 40.0..range + 20, "seed $seed: stop at ${felt[1].second}")
            val before = snaps.first { atY(it) in 560.0..590.0 }.practice?.next
            assertNotNull(before, "seed $seed: shown before")
            assertEquals("Priorité à droite", before.label)
            assertEquals("Stop", snaps.first { atY(it) in 860.0..880.0 }.practice?.next?.label, "seed $seed: the next one once passed")
            assertNull(snaps.first { atY(it) in 700.0..720.0 }.practice?.next, "seed $seed: nothing near")
        }
    }

    @Test
    fun `a junction for drivers coming the other way, or off the practice, stays still`() {
        val network = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 600.0, junctions = listOf(RoadJunction(JunctionKind.STOP, false))),
                road(2, 2, 3, 600.0, 1_000.0, junctions = listOf(RoadJunction(JunctionKind.SIGNALS, true))),
            ),
        )
        for (seed in seeds) {
            assertEquals(listOf(Buzz.INFO), drive(network, 980.0, 13.9, seed).buzzes().map { it.first }, "seed $seed: only the lights")
            val off = drive(network, 900.0, 13.9, seed, practice = false)
            assertTrue(off.all { it.practice == null }, "seed $seed: nothing without the practice")
        }
    }

    @Test
    fun `junctions close together are felt apart, the dangers of the road too`() {
        // A junction every 40 m: at 30 km/h they come faster than vibrations can be told apart.
        val pieces = (0 until 8).map { k ->
            road(k + 1L, k + 1L, k + 2L, 300.0 + 40.0 * k, 340.0 + 40.0 * k, junctions = listOf(RoadJunction(JunctionKind.PLAIN, true)))
        }
        val network = RoadNetwork(
            listOf(road(100, 100, 1, 0.0, 300.0, hazards = listOf(RoadHazard(HazardKind.CHILDREN, 200.0)))) + pieces,
        )
        for (seed in seeds) {
            val snaps = drive(network, 620.0, 8.3, seed)
            val times = snaps.filter { it.practice?.buzzes?.isNotEmpty() == true }.map { it.timeMs }
            assertTrue(times.size >= 3, "seed $seed: ${times.size} vibrations")
            assertTrue(times.zipWithNext().all { (a, b) -> b - a >= PracticeWatch.MIN_GAP_MS }, "seed $seed: $times")
            assertEquals(Buzz.INFO, snaps.buzzes().first().first, "seed $seed: the children's sign")
        }
    }

    @Test
    fun `too fast from 3 km per hour over a sure limit, three pulses`() {
        val network = RoadNetwork(listOf(road(1, 1, 2, 0.0, 2_000.0, limit = 50)))
        for (seed in seeds) {
            val fast = drive(network, 1_500.0, 55.0 / 3.6, seed).buzzes().map { it.first }
            assertEquals(listOf(Buzz.SPEED), fast, "seed $seed: 55 in a 50")
            assertEquals(emptyList(), drive(network, 1_500.0, 51.0 / 3.6, seed).buzzes(), "seed $seed: 51 in a 50")
        }
    }

    @Test
    fun `in practice the limits are a learner's`() {
        // Code de la route R413-5: a learner keeps to 80 where the road allows 90.
        val network = RoadNetwork(listOf(road(1, 1, 2, 0.0, 3_000.0, limit = 90, roadClass = "secondary", name = "D 332")))
        for (seed in seeds) {
            val practice = drive(network, 2_500.0, 86.0 / 3.6, seed)
            assertEquals(80, practice.last().limitKmh, "seed $seed")
            assertEquals(listOf(Buzz.SPEED), practice.buzzes().map { it.first }, "seed $seed: 86 where a learner keeps to 80")
            assertEquals(90, drive(network, 2_500.0, 86.0 / 3.6, seed, practice = false).last().limitKmh, "seed $seed")
        }
    }

    @Test
    fun `nothing felt while the car stands at a junction`() {
        val network = RoadNetwork(listOf(road(1, 1, 2, 0.0, 30.0, junctions = listOf(RoadJunction(JunctionKind.STOP, true))), road(2, 2, 3, 30.0, 500.0)))
        val fixes = (0 until 60).map { t -> GpsFix(t * 1000L, Sim.ll(0.0, 5.0), accuracyM = 4.0, speedMps = 0.0, bearingDeg = 0.0) }
        val session = DrivingSession(network, emptyList()).also { it.practice = true }
        assertTrue(DrivingSession.replay(fixes, session).all { it.practice?.buzzes.isNullOrEmpty() })
    }

    @Test
    fun `roads without junctions are said to lack them, roads with some are not`() {
        val old = RoadNetwork(listOf(road(1, 1, 2, 0.0, 1_000.0)))
        assertTrue(drive(old, 300.0, 13.9, 1).last().practice!!.noJunctions, "data made before the junctions")
        val fresh = RoadNetwork(listOf(road(1, 1, 2, 0.0, 1_000.0, junctions = listOf(RoadJunction(JunctionKind.STOP, true)))))
        assertTrue(drive(fresh, 300.0, 13.9, 1).none { it.practice!!.noJunctions })
        val noRoads = DrivingSession({ null }, emptyList()).also { it.practice = true }
        val fixes = Sim.drive(listOf(0.0 to 0.0, 0.0 to 300.0), 13.9, noiseM = 4.0, seed = 1)
        assertTrue(DrivingSession.replay(fixes, noRoads).none { it.practice?.noJunctions == true }, "no roads loaded yet: nothing said")
    }

    @Test
    fun `patterns differ by their number of pulses and grow with the strength`() {
        assertContentEquals(longArrayOf(0, 55), BuzzPattern.timingsMs(Buzz.INFO, BuzzStrength.LIGHT))
        assertContentEquals(longArrayOf(0, 120, 180, 120), BuzzPattern.timingsMs(Buzz.PRIORITY, BuzzStrength.STRONG))
        assertContentEquals(intArrayOf(0, 160, 0, 160, 0, 160), BuzzPattern.amplitudes(Buzz.SPEED, BuzzStrength.MEDIUM))
        assertEquals(listOf(0L, 260L, 520L), BuzzPattern.startsMs(Buzz.SPEED, BuzzStrength.MEDIUM))
        assertEquals(listOf(0L, 650L), BuzzPattern.startsMs(Buzz.PRIORITY, BuzzStrength.LIGHT, system = true))
        assertTrue(BuzzStrength.entries.zipWithNext().all { (a, b) -> BuzzPattern.amplitude(a) < BuzzPattern.amplitude(b) && BuzzPattern.pulseMs(a) < BuzzPattern.pulseMs(b) })
    }
}
