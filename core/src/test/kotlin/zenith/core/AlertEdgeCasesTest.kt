package zenith.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** False or missed alerts found by an adversarial review, each reproduced over several noise seeds. */
class AlertEdgeCasesTest {
    private val seeds = 1..8

    private fun replay(network: RoadNetwork?, radars: List<Radar>, fixes: List<GpsFix>, zones: List<ControlZone> = emptyList()) =
        DrivingSession.replay(fixes, DrivingSession(network, radars, zones = zones))

    private fun List<DriveSnapshot>.events() = flatMap { it.events }

    @Test
    fun `radar behind the car is not announced through the roundabout ahead`() {
        // Street north, a small one-way loop at y = 300, the street goes on north.
        val network = RoadNetwork(
            listOf(
                Sim.seg(1, 1, 3, 0.0 to -1_500.0, 0.0 to 300.0, limit = 50),
                Sim.seg(2, 3, 4, 0.0 to 300.0, 30.0 to 330.0, oneway = true, limit = 50),
                Sim.seg(3, 4, 5, 30.0 to 330.0, 0.0 to 360.0, -30.0 to 330.0, oneway = true, limit = 50),
                Sim.seg(4, 5, 3, -30.0 to 330.0, 0.0 to 300.0, oneway = true, limit = 50),
                Sim.seg(5, 3, 6, 0.0 to 300.0, 0.0 to 2_000.0, limit = 50),
            ),
        )
        // Measures southbound traffic only.
        val south = Radar("south", Sim.ll(0.0, 100.0), RadarType.FIXED, 50, directionDeg = 180.0)
        for (seed in seeds) {
            val events = replay(network, listOf(south), Sim.drive(listOf(0.0 to -1_000.0, 0.0 to 1_500.0), 14.0, noiseM = 4.0, seed = seed)).events()
            assertTrue(events.none { it is AlertEvent.Approach || it is AlertEvent.Passed }, "seed $seed: $events")
        }
    }

    @Test
    fun `turning off just before a radar is not a flash`() {
        // Junction at y = 0: the street goes on north to the radar 80 m further, the car turns east.
        val network = RoadNetwork(
            listOf(
                Sim.seg(1, 1, 2, 0.0 to -1_500.0, 0.0 to 0.0, limit = 50),
                Sim.seg(2, 2, 3, 0.0 to 0.0, 0.0 to 1_000.0, limit = 50),
                Sim.seg(3, 2, 4, 0.0 to 0.0, 1_000.0 to 0.0, limit = 50),
            ),
        )
        val radar = Radar("R", Sim.ll(0.0, 80.0), RadarType.FIXED, 50)
        for (seed in seeds) {
            val fixes = Sim.drive(listOf(0.0 to -1_000.0, 0.0 to 0.0, 600.0 to 0.0), 70 / 3.6, noiseM = 4.0, seed = seed)
            val events = replay(network, listOf(radar), fixes).events()
            assertTrue(events.none { it is AlertEvent.Passed }, "seed $seed: ${events.filterIsInstance<AlertEvent.Passed>()}")
        }
    }

    @Test
    fun `driving past the radar still reports it passed`() {
        val network = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -1_500.0, 0.0 to 1_500.0, limit = 50)))
        val radar = Radar("R", Sim.ll(0.0, 80.0), RadarType.FIXED, 50)
        for (seed in seeds) {
            val fixes = Sim.drive(listOf(0.0 to -1_000.0, 0.0 to 600.0), 70 / 3.6, noiseM = 4.0, seed = seed)
            val passed = replay(network, listOf(radar), fixes).events().filterIsInstance<AlertEvent.Passed>()
            assertEquals(1, passed.size, "seed $seed")
            assertTrue(passed.single().wouldFlash)
        }
    }

    @Test
    fun `a road match seven metres early cannot confirm a camera or change the speed at the crossing`() {
        val net = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -500.0, 0.0 to 500.0, oneway = true, limit = 70)))
        val radar = Radar("A", Sim.ll(0.0, 0.0), RadarType.FIXED, 70, 0.0)
        for ((accuracy, expected) in listOf(4.0 to 26, 30.0 to 34, 60.0 to 45)) {
            val engine = AlertEngine(RadarIndex(listOf(radar)))
            val passes = mutableListOf<Int>()
            for ((tick, y) in listOf(-60, -25, -7, 7, 26, 34, 45, 70).withIndex()) {
                val road = net.candidates(Sim.ll(0.0, if (y == -7) 3.0 else y.toDouble()), 5.0).single()
                val state = KinematicState(tick * 1_000L, Sim.ll(0.0, y.toDouble()), 20.0, 0.0)
                val step = engine.step(state, road, net, shownKmh = if (y < 10) 80 else 60, accuracyM = accuracy)
                if (y < expected) assertEquals("A", step.active.single().radar.id)
                if (y == -7) assertEquals(7.0, step.active.single().distanceM, 0.1)
                if (y in 1 until expected) assertEquals(0.0, step.active.single().distanceM)
                for (pass in step.events.filterIsInstance<AlertEvent.Passed>()) {
                    assertEquals(80.0, pass.speedKmh, 0.1)
                    assertTrue(pass.wouldFlash)
                    passes += y
                }
            }
            assertEquals(listOf(expected), passes)
        }
    }

    @Test
    fun `a jam inside a section does not end it early`() {
        val network = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -500.0, 0.0 to 6_000.0, oneway = true, limit = 90)))
        val start = Radar("S", Sim.ll(0.0, 500.0), RadarType.SECTION_START, 90, 0.0, sectionLengthM = 3_000.0)
        val end = Radar("E", Sim.ll(0.0, 3_500.0), RadarType.SECTION_END, 90, 0.0)
        for (seed in seeds) {
            val rnd = Random(seed)
            val before = Sim.drive(listOf(0.0 to 0.0, 0.0 to 1_500.0), 25.0, noiseM = 4.0, seed = seed)
            val t0 = before.last().timeMs
            // Five minutes stopped, 6 m of noise, no speed.
            val jam = (1..300).map { s ->
                GpsFix(t0 + s * 1_000L, Sim.ll(rnd.nextDouble(-6.0, 6.0), 1_500.0 + rnd.nextDouble(-6.0, 6.0)), 6.0, 0.0, null)
            }
            val after = Sim.drive(listOf(0.0 to 1_500.0, 0.0 to 4_000.0), 25.0, noiseM = 4.0, seed = seed)
                .map { it.copy(timeMs = t0 + 301_000 + it.timeMs) }
            val snaps = replay(network, listOf(start, end), before + jam + after)
            val ended = snaps.first { s -> s.events.any { it is AlertEvent.SectionEnded } }
            assertTrue(Sim.frame.toXY(ended.position).y > 3_350, "seed $seed: ended at ${Sim.frame.toXY(ended.position).y}")
        }
    }

    @Test
    fun `control itinerary is not entered by a phone at home`() {
        val zone = ControlZone("Z", (0..80).map { Sim.ll(0.0, it * 50.0) })
        for (seed in seeds) for (noise in listOf(15.0, 30.0)) {
            val rnd = Random(seed)
            val fixes = (0 until 900).map { t ->
                GpsFix(t * 1_000L, Sim.ll(12 + rnd.nextDouble(-noise, noise), 2_000.0 + rnd.nextDouble(-noise, noise)), noise + 5)
            }
            val events = replay(null, emptyList(), fixes, listOf(zone)).events()
            assertTrue(events.none { it is AlertEvent.ZoneEntered }, "seed $seed noise $noise")
        }
    }

    @Test
    fun `poor announced accuracy still lets a real drive alert`() {
        val radar = Radar("R", Sim.ll(0.0, 1_500.0), RadarType.FIXED, 90, directionDeg = 0.0)
        for (seed in seeds) for (accuracy in listOf(35.0, 60.0)) {
            val fixes = Sim.drive(listOf(0.0 to 0.0, 0.0 to 2_000.0), 70 / 3.6, noiseM = 8.0, seed = seed).map { it.copy(accuracyM = accuracy) }
            val approached = replay(null, listOf(radar), fixes).events().filterIsInstance<AlertEvent.Approach>()
            assertEquals(listOf("R"), approached.map { it.radar.id }, "seed $seed accuracy $accuracy")
        }
    }

    @Test
    fun `two cameras of a level crossing, close but measuring different directions, are both announced`() {
        // Seen in the real data (fr-FE391503 / fr-FE391504, 75 m apart): the second one went silent as a "twin".
        val network = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -1_500.0, 0.0 to 2_500.0, limit = 50)))
        val other = Radar("other", Sim.ll(15.0, 960.0), RadarType.LEVEL_CROSSING, directionDeg = 38.0)
        val mine = Radar("mine", Sim.ll(0.0, 1_030.0), RadarType.LEVEL_CROSSING, directionDeg = 0.0)
        for (seed in seeds) {
            val fixes = Sim.drive(listOf(0.0 to 0.0, 0.0 to 1_500.0), 50 / 3.6, noiseM = 4.0, seed = seed)
            val ids = replay(network, listOf(other, mine), fixes).events().filterIsInstance<AlertEvent.Approach>().map { it.radar.id }
            assertTrue("mine" in ids, "seed $seed: $ids")
        }
    }

    @Test
    fun `camera of the other direction at a level crossing is never announced nor followed after it`() {
        // Seen by the author: past the first camera, "radar à 350 m" for the one measuring the other
        // way, then its distance grew up to 1 km: it stayed reachable by turning round at a loop ahead.
        val network = RoadNetwork(listOf(
            Sim.seg(1, 1, 2, 0.0 to -1_500.0, 0.0 to 1_000.0, limit = 50),
            Sim.seg(2, 2, 3, 0.0 to 1_000.0, 0.0 to 1_080.0, limit = 50),
            // Roundabout just after the crossing, where a car can turn round.
            Sim.seg(3, 3, 5, 0.0 to 1_080.0, 30.0 to 1_110.0, 0.0 to 1_140.0, oneway = true, limit = 50),
            Sim.seg(4, 5, 3, 0.0 to 1_140.0, -30.0 to 1_110.0, 0.0 to 1_080.0, oneway = true, limit = 50),
            Sim.seg(6, 5, 6, 0.0 to 1_140.0, 0.0 to 1_800.0, limit = 50),
            // And a loop further on: the other camera stays reachable, further and further by road.
            Sim.seg(7, 6, 7, 0.0 to 1_800.0, 40.0 to 1_860.0, 0.0 to 1_920.0, limit = 50),
            Sim.seg(8, 7, 6, 0.0 to 1_920.0, -40.0 to 1_860.0, 0.0 to 1_800.0, limit = 50),
        ))
        val mine = Radar("mine", Sim.ll(3.0, 990.0), RadarType.LEVEL_CROSSING, directionDeg = 0.0)
        val other = Radar("other", Sim.ll(-3.0, 1_030.0), RadarType.LEVEL_CROSSING, directionDeg = 180.0)
        for (seed in seeds) {
            val path = listOf(0.0 to 0.0, 0.0 to 1_080.0, 30.0 to 1_110.0, 0.0 to 1_140.0, 0.0 to 1_700.0)
            val fixes = Sim.drive(path, 50 / 3.6, noiseM = 4.0, seed = seed)
            val snaps = replay(network, listOf(mine, other), fixes)
            val ids = snaps.events().filterIsInstance<AlertEvent.Approach>().map { it.radar.id }
            assertEquals(listOf("mine"), ids, "seed $seed")
            val after = snaps.filter { Sim.frame.toXY(it.position).y > 1_060 }
            assertTrue(after.all { it.alerts.isEmpty() }, "seed $seed: ${after.flatMap { it.alerts }.map { it.radar.id to it.distanceM.toInt() }.take(5)}")
            assertTrue(after.none { it.upcoming?.radar?.id == "other" }, "seed $seed")
        }
    }

    @Test
    fun `radar first announced from a side road is announced again when the car really comes to it`() {
        // Found by the radar sweep, and seen by the author: shown on the screen, never spoken.
        // Announced from the cross road, the car turned before the junction, came back on the main
        // road a minute later: the radar came back silently, as if the road match had hesitated.
        val network = RoadNetwork(listOf(
            Sim.seg(1, 1, 2, 0.0 to 0.0, 0.0 to 900.0, limit = 50),
            Sim.seg(2, 2, 3, 0.0 to 900.0, 0.0 to 1_300.0, limit = 50),
            Sim.seg(3, 3, 4, 0.0 to 1_300.0, 0.0 to 2_000.0, limit = 50),
            Sim.seg(4, 5, 6, -800.0 to 1_300.0, -50.0 to 1_300.0, limit = 50),
            Sim.seg(5, 6, 3, -50.0 to 1_300.0, 0.0 to 1_300.0, limit = 50),
            Sim.seg(6, 6, 7, -50.0 to 1_300.0, -50.0 to 900.0, limit = 50),
            Sim.seg(7, 7, 2, -50.0 to 900.0, 0.0 to 900.0, limit = 50),
        ))
        val radar = Radar("R", Sim.ll(0.0, 1_500.0), RadarType.FIXED, 50)
        val path = listOf(-800.0 to 1_300.0, -50.0 to 1_300.0, -50.0 to 900.0, 0.0 to 900.0, 0.0 to 1_700.0)
        for (seed in seeds) {
            val snaps = replay(network, listOf(radar), Sim.drive(path, 50 / 3.6, noiseM = 3.0, seed = seed))
            val onMainRoad = snaps.filter { val p = Sim.frame.toXY(it.position); p.x > -20 && p.y in 950.0..1_480.0 }
            assertTrue(onMainRoad.any { s -> s.events.any { it is AlertEvent.Approach && it.radar.id == "R" } }, "seed $seed")
        }
    }

    @Test
    fun `a late fix during a section is ignored instead of failing`() {
        val tracker = SectionTracker(1_000.0, 90, 0)
        tracker.advance(100.0, 4_000)
        tracker.advance(30.0, 3_800)
        assertEquals(900.0, tracker.remainingM, 0.1)
    }

    @Test
    fun `radar just before a junction is passed, even when a block leads back to it`() {
        // Radar 10 m before a junction; 100 m further a block (three right turns) leads back to
        // its road: by road it is "ahead" again as soon as the car is past the junction.
        val network = RoadNetwork(
            listOf(
                Sim.seg(1, 1, 2, 0.0 to -1_500.0, 0.0 to 900.0, limit = 50),
                Sim.seg(2, 2, 3, 0.0 to 900.0, 0.0 to 1_000.0, limit = 50),
                Sim.seg(3, 3, 4, 0.0 to 1_000.0, 0.0 to 1_100.0, limit = 50),
                Sim.seg(4, 4, 5, 0.0 to 1_100.0, 0.0 to 2_500.0, limit = 50),
                Sim.seg(5, 4, 6, 0.0 to 1_100.0, 100.0 to 1_100.0, limit = 50),
                Sim.seg(6, 6, 7, 100.0 to 1_100.0, 100.0 to 900.0, limit = 50),
                Sim.seg(7, 7, 2, 100.0 to 900.0, 0.0 to 900.0, limit = 50),
            ),
        )
        val radar = Radar("R", Sim.ll(0.0, 990.0), RadarType.FIXED, 50, directionDeg = 0.0)
        for (seed in seeds) {
            val fixes = Sim.drive(listOf(0.0 to -500.0, 0.0 to 2_000.0), 70 / 3.6, noiseM = 4.0, seed = seed)
            val snaps = replay(network, listOf(radar), fixes)
            val events = snaps.events()
            assertEquals(1, events.count { it is AlertEvent.Approach }, "seed $seed")
            val passed = events.filterIsInstance<AlertEvent.Passed>()
            assertEquals(1, passed.size, "seed $seed")
            assertTrue(passed.single().wouldFlash, "seed $seed")
            // Gone from the screen right after it, not shown "ahead" through the block.
            val at = snaps.indexOfFirst { s -> s.events.any { it is AlertEvent.Passed } }
            assertTrue(Sim.frame.toXY(snaps[at].position).y < 1_080, "seed $seed: passed at ${Sim.frame.toXY(snaps[at].position).y}")
            assertTrue(snaps.drop(at).all { it.alerts.isEmpty() && it.upcoming == null }, "seed $seed")
        }
    }

    @Test
    fun `radar said from a side road is said again, with the true distance, when the car goes the long way`() {
        // A side street cuts the corner to the radar's road (544 m); the car stays on the main
        // road round the corner (720 m): still within the alert distance, so the radar stays
        // followed, but what was said (the short way) no longer holds.
        val network = RoadNetwork(
            listOf(
                Sim.seg(1, 1, 2, 0.0 to -1_500.0, 0.0 to 0.0, limit = 80, roadClass = "primary"),
                Sim.seg(2, 2, 3, 0.0 to 0.0, 0.0 to 300.0, 300.0 to 300.0, limit = 80, roadClass = "primary"),
                Sim.seg(3, 2, 3, 0.0 to 0.0, 300.0 to 300.0, limit = 80, roadClass = "residential"),
                Sim.seg(4, 3, 4, 300.0 to 300.0, 2_000.0 to 300.0, limit = 80, roadClass = "primary"),
            ),
        )
        val radar = Radar("R", Sim.ll(420.0, 300.0), RadarType.FIXED, 80, directionDeg = 90.0)
        for (seed in seeds) {
            val fixes = Sim.drive(listOf(0.0 to -1_000.0, 0.0 to 300.0, 1_000.0 to 300.0), 80 / 3.6, noiseM = 4.0, seed = seed)
            val snaps = replay(network, listOf(radar), fixes)
            val said = snaps.flatMap { s -> s.events.filterIsInstance<AlertEvent.Approach>().map { s to it } }
            assertEquals(2, said.size, "seed $seed: ${said.map { it.second.distanceM }}")
            // First by the side street, well short of the road really driven...
            val (first, early) = said[0]
            assertTrue(early.distanceM < 720 - Sim.frame.toXY(first.position).y - 100, "seed $seed: ${early.distanceM}")
            // ...then by the main road, once the side street is behind.
            val (at, again) = said[1]
            assertEquals(720 - Sim.frame.toXY(at.position).y, again.distanceM, 40.0, "seed $seed")
            assertEquals(1, snaps.events().count { it is AlertEvent.Passed }, "seed $seed")
        }
    }

    @Test
    fun `radar passed close by on a street that then joins its road is still ahead`() {
        // The street runs 30 m behind the camera (over its road, no junction), then goes round
        // and becomes that road, 200 m before the camera: 550 m by road when it is 30 m away.
        val network = RoadNetwork(
            listOf(
                Sim.seg(1, 1, 2, 2_500.0 to 530.0, -60.0 to 530.0, limit = 80),
                Sim.seg(2, 2, 3, -60.0 to 530.0, -60.0 to 300.0, limit = 80),
                Sim.seg(3, 3, 4, -60.0 to 300.0, 0.0 to 300.0, limit = 80),
                Sim.seg(4, 4, 5, 0.0 to 300.0, 0.0 to 2_000.0, limit = 80),
            ),
        )
        val radar = Radar("R", Sim.ll(0.0, 500.0), RadarType.FIXED, 80, directionDeg = 0.0)
        for (seed in seeds) {
            val fixes = Sim.drive(
                listOf(1_500.0 to 530.0, -60.0 to 530.0, -60.0 to 300.0, 0.0 to 300.0, 0.0 to 1_200.0), 80 / 3.6, noiseM = 4.0, seed = seed,
            )
            val snaps = replay(network, listOf(radar), fixes)
            val said = snaps.events().filterIsInstance<AlertEvent.Approach>()
            assertEquals(1, said.size, "seed $seed: ${said.map { it.distanceM }}")
            assertTrue(said.single().distanceM > 450, "seed $seed: said at ${said.single().distanceM}")
            // Followed all the way, and passed where it stands.
            val passedAt = snaps.single { s -> s.events.any { it is AlertEvent.Passed } }
            assertTrue(Sim.frame.toXY(passedAt.position).y > 500, "seed $seed")
            val heard = snaps.indexOfFirst { s -> s.events.any { it is AlertEvent.Approach } }
            assertTrue(snaps.subList(heard, snaps.indexOf(passedAt)).all { it.alerts.isNotEmpty() }, "seed $seed")
        }
    }
}
