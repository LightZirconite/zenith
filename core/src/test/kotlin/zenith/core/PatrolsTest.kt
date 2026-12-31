package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PatrolsTest {
    private val seeds = 1..8

    /** Tuesday 15 December 2026, 16:30 in Paris. */
    private val tuesdayAfternoon = Gpx.epochMs("2026-12-15T16:30:00+01:00")!!

    /** Tuesdays, 15 h to 18 h. */
    private val slots = (1 shl 5) or (1 shl (8 + 1))

    private fun road(id: Long, from: Long, to: Long, y0: Double, y1: Double, patrol: Int = 0) =
        RoadSegment(id, from, to, listOf(Sim.ll(0.0, y0), Sim.ll(0.0, y1)), false, 90, 90, roadClass = "primary", name = "D 1", patrolSlots = patrol)

    private fun drive(network: RoadNetwork, path: List<Pair<Double, Double>>, atMs: Long, seed: Int, radars: List<Radar> = emptyList()) =
        DrivingSession.replay(
            Sim.drive(path, 25.0, noiseM = 4.0, seed = seed).map { it.copy(timeMs = it.timeMs + atMs) },
            DrivingSession(network, radars),
        )

    private fun List<DriveSnapshot>.entered() = flatMap { it.events }.filterIsInstance<AlertEvent.PatrolEntered>()

    @Test
    fun `slots tell the hours and the days, in Paris time`() {
        assertTrue(PatrolSlots.hot(slots, tuesdayAfternoon))
        assertTrue(!PatrolSlots.hot(slots, tuesdayAfternoon + 2 * 3_600_000L), "18:30")
        assertTrue(!PatrolSlots.hot(slots, tuesdayAfternoon + 24 * 3_600_000L), "Wednesday")
        // Summer time: 16:30 in Paris is 14:30 UTC.
        assertTrue(PatrolSlots.hot(slots, Gpx.epochMs("2026-07-14T14:30:00Z")!!))
        assertTrue(!PatrolSlots.hot(0, tuesdayAfternoon))
        assertTrue(PatrolSlots.hot(PatrolSlots.ALWAYS, tuesdayAfternoon + 5 * 24 * 3_600_000L + 11 * 3_600_000L))
    }

    @Test
    fun `a tile's patrols go on their segments, unknown ids and later columns skipped`() {
        val tile = """{"v":1,"segments":[
            [1000,1,2,0,90,90,0,2,"D 1",[45.0,3.0,45.001,3.0]],
            [2000,2,3,0,90,90,0,2,"D 1",[45.001,3.0,45.002,3.0]],
            [3000,3,4,0,90,90,0,2,"D 1",[45.002,3.0,45.003,3.0]]
        ],"patrols":[[1000,$slots],[7,1],[3000,32767,"later",[1,2]]],"hazards":[[0,1000,45.001,3.0]]}"""
        val (a, b, c) = RoadTiles.parse(tile)
        assertEquals(listOf(slots, 0, PatrolSlots.ALWAYS), listOf(a.patrolSlots, b.patrolSlots, c.patrolSlots))
        assertEquals(1, a.hazards.size)
    }

    @Test
    fun `said once after 200 m on the stretch, shown until 500 m past its end`() {
        val network = RoadNetwork(listOf(road(1, 1, 2, 0.0, 1_000.0), road(2, 2, 3, 1_000.0, 2_500.0, slots), road(3, 3, 4, 2_500.0, 4_000.0)))
        for (seed in seeds) {
            val snaps = drive(network, listOf(0.0 to 0.0, 0.0 to 3_900.0), tuesdayAfternoon, seed)
            assertEquals(1, snaps.entered().size, "seed $seed")
            val first = Sim.frame.toXY(snaps.first { it.patrol }.position).y
            val last = Sim.frame.toXY(snaps.last { it.patrol }.position).y
            assertEquals(1_200.0, first, 90.0, "seed $seed")
            assertEquals(3_000.0, last, 90.0, "seed $seed")
            assertEquals("Voiture radar possible sur cette route", Announcer.plan(snaps.entered().single())?.text)
        }
    }

    @Test
    fun `nothing outside the hours the cars drive there, nor on a road merely crossed`() {
        val network = RoadNetwork(listOf(road(1, 1, 2, 0.0, 1_000.0), road(2, 2, 3, 1_000.0, 2_500.0, slots), road(3, 3, 4, 2_500.0, 4_000.0)))
        val crossed = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 1_000.0), road(3, 2, 4, 1_000.0, 2_000.0),
                RoadSegment(2, 5, 2, listOf(Sim.ll(-800.0, 1_000.0), Sim.ll(0.0, 1_000.0)), false, 90, 90, roadClass = "primary", name = "D 2", patrolSlots = slots),
                RoadSegment(4, 2, 6, listOf(Sim.ll(0.0, 1_000.0), Sim.ll(800.0, 1_000.0)), false, 90, 90, roadClass = "primary", name = "D 2", patrolSlots = slots),
            ),
        )
        for (seed in seeds) {
            val night = drive(network, listOf(0.0 to 0.0, 0.0 to 3_900.0), tuesdayAfternoon + 6 * 3_600_000L, seed)
            assertTrue(night.entered().isEmpty() && night.none { it.patrol }, "seed $seed")
            val across = drive(crossed, listOf(0.0 to 0.0, 0.0 to 1_900.0), tuesdayAfternoon, seed)
            assertTrue(across.entered().isEmpty() && across.none { it.patrol }, "seed $seed")
        }
    }

    @Test
    fun `a gap in the cars' records keeps the stretch, a town crossed is not said twice`() {
        val network = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 600.0), road(2, 2, 3, 600.0, 1_600.0, slots), road(3, 3, 4, 1_600.0, 1_900.0),
                road(4, 4, 5, 1_900.0, 2_900.0, slots), road(5, 5, 6, 2_900.0, 4_200.0), road(6, 6, 7, 4_200.0, 5_400.0, slots),
            ),
        )
        for (seed in seeds) {
            val snaps = drive(network, listOf(0.0 to 0.0, 0.0 to 5_300.0), tuesdayAfternoon, seed)
            assertEquals(1, snaps.entered().size, "seed $seed")
            // Still on it over the 300 m gap, off it in the long one, on it again after.
            assertTrue(snaps.filter { Sim.frame.toXY(it.position).y in 900.0..2_800.0 }.all { it.patrol }, "seed $seed")
            assertTrue(snaps.any { Sim.frame.toXY(it.position).y in 3_600.0..4_200.0 && !it.patrol }, "seed $seed")
            assertTrue(snaps.last().patrol, "seed $seed")
        }
    }

    @Test
    fun `the driver's choice silences it`() {
        val e = AlertEvent.PatrolEntered(0)
        assertEquals(AlertTone.CHIME, Announcer.plan(e)?.cue)
        assertEquals(false, Announcer.plan(e)?.urgent)
        assertNull(Announcer.plan(e, AnnouncePrefs(patrols = false)))
    }

    // --- Places where a movable radar may stand ---

    private val spot = Radar("W1", Sim.ll(0.0, 1_500.0), RadarType.WORKZONE, limitKmh = 90, directionDeg = 0.0)

    private fun run(speedMps: Double, profile: DriverProfile = DriverProfile()) =
        DrivingSession.replay(Sim.drive(listOf(0.0 to 0.0, 0.0 to 2_500.0), speedMps), DrivingSession(null as RoadNetwork?, listOf(spot), profile))

    @Test
    fun `a possible radar is announced as possible and never judged afterwards`() {
        val snaps = run(30.0) // 108 km/h in a 90
        val events = snaps.flatMap { it.events }
        val approach = events.filterIsInstance<AlertEvent.Approach>().single()
        assertTrue(Announcer.text(approach)!!.startsWith("Radar autonome possible dans "), Announcer.text(approach))
        assertEquals(1, events.count { it is AlertEvent.Brake })
        val passed = events.filterIsInstance<AlertEvent.Passed>().single()
        assertEquals(false, passed.wouldFlash)
        assertEquals(0, passed.points)
        val result = requireNotNull(Announcer.plan(passed))
        assertEquals(AlertTone.PASSED, result.cue)
        assertNull(result.text)
        assertEquals(false, result.urgent)
    }

    @Test
    fun `possible radars turned off are neither announced nor shown`() {
        val snaps = run(30.0, DriverProfile(possibleRadars = false))
        assertTrue(snaps.all { it.upcoming == null && it.alerts.isEmpty() })
        assertTrue(snaps.flatMap { it.events }.none { it is AlertEvent.Approach || it is AlertEvent.Brake || it is AlertEvent.Passed })
    }

    @Test
    fun `the map gets the roads the cars drive now, around the car only`() {
        val network = RoadNetwork(
            listOf(
                road(1, 1, 2, 0.0, 1_000.0, patrol = slots),
                road(2, 2, 3, 1_000.0, 2_000.0),
                road(3, 3, 4, 9_000.0, 10_000.0, patrol = slots),
            ),
        )
        assertEquals(listOf(1L), network.patrolled(Sim.ll(0.0, 500.0), 3_000.0, tuesdayAfternoon).map { it.id })
        // Wednesday, same hour: the cars are not usually there.
        assertEquals(emptyList(), network.patrolled(Sim.ll(0.0, 500.0), 3_000.0, tuesdayAfternoon + 24 * 3_600_000L))
    }
}
