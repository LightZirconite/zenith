package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HazardsTest {
    private val seeds = 1..8

    private fun road(id: Long, from: Long, to: Long, y0: Double, y1: Double, hazards: List<RoadHazard> = emptyList(), x: Double = 0.0) =
        RoadSegment(id, from, to, listOf(Sim.ll(x, y0), Sim.ll(x, y1)), false, 90, 90, roadClass = "primary", name = "D 1", hazards = hazards)

    private fun drive(network: RoadNetwork, radars: List<Radar>, toY: Double, speedMps: Double, seed: Int) =
        DrivingSession.replay(Sim.drive(listOf(0.0 to 0.0, 0.0 to toY), speedMps, noiseM = 4.0, seed = seed), DrivingSession(network, radars))

    private fun List<DriveSnapshot>.hazards() = flatMap { it.events }.filterIsInstance<AlertEvent.Hazard>()

    @Test
    fun `toll booths survive the tile cache without adding a sound or practice cue`() {
        val tile = """{"v":1,"segments":[[17,1,2,0,90,90,0,2,"A 1",[45.0,3.0,45.002,3.0]]],
            "hazards":[[3,17,45.001,3.0,1]]}"""
        val roads = RoadTiles.parse(tile)
        val saved = TilePack.decode(TilePack.encode(roads, 64L)!!, 64L)!!
        val booth = saved.single().hazards.single()
        assertEquals(HazardKind.TOLL_BOOTH, booth.kind)
        assertTrue(booth.applies(true) && !booth.applies(false))
        assertNull(Announcer.plan(AlertEvent.Hazard(0, booth.kind, 100.0)))
        val network = RoadNetwork(listOf(road(1, 1, 2, 0.0, 900.0, listOf(booth.copy(offsetM = 500.0)))))
        val fixes = Sim.drive(listOf(0.0 to 0.0, 0.0 to 850.0), 15.0, noiseM = 0.0, seed = 1)
        val session = DrivingSession(network, emptyList()).apply { practice = true }
        val snaps = DrivingSession.replay(fixes, session)
        assertTrue(snaps.none { it.lowerMusic || it.practice?.buzzes?.isNotEmpty() == true || it.hazard != null })
    }

    @Test
    fun `only the booth and the crossing on our side lower music and never hide the crossing alert`() {
        val mainRoad = road(1, 1, 2, 0.0, 3_000.0, listOf(
            RoadHazard(HazardKind.TOLL_BOOTH, 400.0, 2),
            RoadHazard(HazardKind.CURVE, 800.0),
            RoadHazard(HazardKind.TOLL_BOOTH, 1_300.0, 1),
            RoadHazard(HazardKind.CHILDREN, 1_800.0),
            RoadHazard(HazardKind.LEVEL_CROSSING, 2_400.0),
        ))
        val parallel = road(2, 3, 4, 0.0, 3_000.0, listOf(RoadHazard(HazardKind.TOLL_BOOTH, 550.0)), x = 70.0)
        val network = RoadNetwork(listOf(mainRoad, parallel))
        for (seed in seeds) {
            val snaps = drive(network, emptyList(), 2_900.0, 20.0, seed)
            assertEquals(listOf(HazardKind.CURVE, HazardKind.CHILDREN, HazardKind.LEVEL_CROSSING), snaps.hazards().map { it.kind })
            val changes = snaps.zipWithNext().filter { (a, b) -> a.lowerMusic != b.lowerMusic }
            assertEquals(4, changes.size, "seed $seed")
            for ((i, at) in listOf(1_300.0, 2_400.0).withIndex()) {
                val (on, off) = changes.drop(i * 2).take(2).map { Sim.frame.toXY(it.second.position).y }
                assertTrue(at - on in 100.0..165.0, "starts at $on")
                assertTrue(off - at in 20.0..95.0, "ends at $off")
            }
        }
    }

    @Test
    fun `a turn confirmed at the barrier can still lower music but a stop on the approach cannot`() {
        val main = road(1, 1, 2, 0.0, 100.0)
        for (kind in listOf(HazardKind.TOLL_BOOTH, HazardKind.LEVEL_CROSSING)) {
            val side = road(2, 2, 3, 100.0, 300.0, listOf(RoadHazard(kind, 12.0, 1)))
            val onMain = HorizonStep(main, true, -99.0)
            val onSide = HorizonStep(side, true, -5.0)
            fun run(afterMs: Long, path: List<HorizonStep>, y: Double = 105.0, trusted: Boolean = true): Boolean {
                val watch = HazardWatch()
                val moving = KinematicState(1_000, Sim.ll(0.0, 95.0), 5.0, 0.0)
                val stopped = KinematicState(1_000 + afterMs, Sim.ll(0.0, y), 0.0, 0.0)
                assertTrue(!watch.step(moving, listOf(onMain), Motion.MOVING, emptyList(), trusted).lowerMusic)
                return watch.step(stopped, path, Motion.STANDING, emptyList(), true).lowerMusic
            }
            assertTrue(run(2_000, listOf(onSide)))
            assertTrue(!run(2_000, listOf(onMain, HorizonStep(side, true, 1.0)), 99.0))
            assertTrue(!run(2_000, listOf(onSide), 87.0))
            assertTrue(!run(2_000, listOf(onSide), trusted = false))
            assertTrue(!run(8_000, listOf(onSide)))
        }
    }

    @Test
    fun `a car waiting at the booth stays quiet but a parked phone never starts ducking`() {
        val watch = HazardWatch()
        val booth = road(1, 1, 2, 0.0, 1_000.0, listOf(RoadHazard(HazardKind.TOLL_BOOTH, 500.0)))
        fun step(t: Long, y: Double, motion: Motion, trusted: Boolean = true): Boolean = watch.step(
            KinematicState(t, Sim.ll(0.0, y), if (motion == Motion.MOVING) 10.0 else 0.0, 0.0),
            listOf(HorizonStep(booth, true, -y)), motion, emptyList(), trusted,
        ).lowerMusic
        assertTrue(!step(0, 490.0, Motion.PARKED))
        assertTrue(!step(1_000, 490.0, Motion.STANDING))
        assertTrue(!step(2_000, 470.0, Motion.MOVING, false))
        assertTrue(step(3_000, 470.0, Motion.MOVING))
        for (i in 4L..38L) assertTrue(step(i * 1000, 504.0, Motion.STANDING))
        assertTrue(!step(39_000, 504.0, Motion.PARKED))
        assertTrue(step(40_000, 480.0, Motion.MOVING))
        assertTrue(!step(41_000, 490.0, Motion.MOVING, false))
        assertTrue(!step(42_000, 490.0, Motion.STANDING))
    }

    @Test
    fun `a tile's hazards go on their segment at their node, unknown kinds and strays dropped`() {
        val tile = """{"v":1,"segments":[
            [1000,1,2,0,90,90,0,2,"D 1",[45.0,3.0,45.001,3.0,45.002,3.0]],
            [2000,2,3,0,90,90,0,2,"D 1",[45.002,3.0,45.003,3.0]]
        ],"hazards":[[0,1000,45.001,3.0],[1,2000,45.003,3.0,2],[9,1000,45.0,3.0],[0,1000,45.1,3.0],[0,7,45.0,3.0]]}"""
        val (a, b) = RoadTiles.parse(tile)
        assertEquals(1, a.hazards.size)
        assertEquals(HazardKind.LEVEL_CROSSING, a.hazards[0].kind)
        assertEquals(a.lengthM / 2, a.hazards[0].offsetM, 0.5)
        assertEquals(RoadHazard(HazardKind.CURVE, b.lengthM, 2), b.hazards.single().copy(offsetM = b.lengthM))
        assertEquals(b.lengthM, b.hazards.single().offsetM, 0.5)
    }

    @Test
    fun `announced once on the road ahead, a few seconds before, shown until passed`() {
        val network = RoadNetwork(listOf(road(1, 1, 2, 0.0, 1_500.0), road(2, 2, 3, 1_500.0, 3_000.0, listOf(RoadHazard(HazardKind.LEVEL_CROSSING, 500.0)))))
        for (seed in seeds) {
            val snaps = drive(network, emptyList(), 2_600.0, 25.0, seed)
            val said = snaps.hazards()
            assertEquals(1, said.size, "seed $seed")
            assertEquals(HazardKind.LEVEL_CROSSING, said[0].kind)
            assertTrue(said[0].distanceM in 250.0..HazardWatch.rangeM(90.0) + 15, "seed $seed: ${said[0].distanceM}")
            val atY = { s: DriveSnapshot -> Sim.frame.toXY(s.position).y }
            assertNotNull(snaps.first { atY(it) in 1_900.0..1_950.0 }.hazard, "seed $seed: shown before")
            assertNull(snaps.first { atY(it) > 2_080.0 }.hazard, "seed $seed: gone once passed")
        }
    }

    @Test
    fun `a sign for the other direction, a slow bend and a crossing with its radar stay silent`() {
        val otherWay = RoadNetwork(listOf(road(1, 1, 2, 0.0, 3_000.0, listOf(RoadHazard(HazardKind.CHILDREN, 2_000.0, direction = 2)))))
        val bend = RoadNetwork(listOf(road(1, 1, 2, 0.0, 3_000.0, listOf(RoadHazard(HazardKind.CURVE, 2_000.0)))))
        val crossing = RoadNetwork(listOf(road(1, 1, 2, 0.0, 3_000.0, listOf(RoadHazard(HazardKind.LEVEL_CROSSING, 2_000.0)))))
        val radar = Radar("pn", Sim.ll(0.0, 2_010.0), RadarType.LEVEL_CROSSING, null)
        for (seed in seeds) {
            assertEquals(emptyList(), drive(otherWay, emptyList(), 2_500.0, 25.0, seed).hazards(), "seed $seed")
            assertEquals(emptyList(), drive(bend, emptyList(), 2_500.0, 11.0, seed).hazards(), "seed $seed: bend at 40 km/h")
            assertEquals(1, drive(bend, emptyList(), 2_500.0, 22.0, seed).hazards().size, "seed $seed: bend at 80 km/h")
            val withRadar = drive(crossing, listOf(radar), 2_500.0, 25.0, seed)
            assertEquals(emptyList(), withRadar.hazards(), "seed $seed")
            assertTrue(withRadar.any { it.lowerMusic && it.alerts.any { a -> a.radar.id == radar.id } })
        }
    }

    @Test
    fun `two tracks of one level crossing are one word, two bends further apart are two`() {
        // The road is split between the two tracks: one hazard at the end of a segment, the next 20 m on.
        val tracks = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 2_000.0, listOf(RoadHazard(HazardKind.LEVEL_CROSSING, 2_000.0))),
                road(2, 2, 3, 2_000.0, 3_500.0, listOf(RoadHazard(HazardKind.LEVEL_CROSSING, 20.0))),
            ),
        )
        val bends = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 2_000.0, listOf(RoadHazard(HazardKind.CURVE, 1_500.0))),
                road(2, 2, 3, 2_000.0, 3_500.0, listOf(RoadHazard(HazardKind.CURVE, 600.0))),
            ),
        )
        for (seed in seeds) {
            assertEquals(1, drive(tracks, emptyList(), 3_000.0, 25.0, seed).hazards().size, "seed $seed: tracks")
            assertEquals(2, drive(bends, emptyList(), 3_200.0, 25.0, seed).hazards().size, "seed $seed: bends")
        }
    }

    @Test
    fun `a hazard on a parallel road is never announced`() {
        val network = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 3_000.0),
                road(2, 3, 4, 0.0, 3_000.0, listOf(RoadHazard(HazardKind.LEVEL_CROSSING, 1_500.0)), x = 150.0),
            ),
        )
        for (seed in seeds) assertEquals(emptyList(), drive(network, emptyList(), 2_500.0, 25.0, seed).hazards(), "seed $seed")
    }

    @Test
    fun `said as the driver chose`() {
        val e = AlertEvent.Hazard(0, HazardKind.LEVEL_CROSSING, 310.0)
        assertEquals("Passage à niveau dans 300 mètres", Announcer.plan(e)?.text)
        assertEquals(AlertTone.CHIME, Announcer.plan(e)?.cue)
        assertNull(Announcer.plan(e, AnnouncePrefs(hazards = false)))
    }
}
