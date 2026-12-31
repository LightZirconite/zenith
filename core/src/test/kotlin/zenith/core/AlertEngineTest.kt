package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlertEngineTest {
    private val north = listOf(0.0 to 0.0, 0.0 to 2_500.0)

    private fun run(radars: List<Radar>, speedMps: Double, network: RoadNetwork? = null, profile: DriverProfile = DriverProfile()) =
        DrivingSession.replay(Sim.drive(north, speedMps), DrivingSession(network, radars, profile))

    private fun List<DriveSnapshot>.events() = flatMap { it.events }

    private val fixed90 = Radar("R1", Sim.ll(0.0, 1_500.0), RadarType.FIXED, limitKmh = 90, directionDeg = 0.0)

    @Test
    fun `radar ahead is announced once, at the speed-based distance, then passed`() {
        val events = run(listOf(fixed90), 25.0).events()
        val approach = events.filterIsInstance<AlertEvent.Approach>()
        assertEquals(1, approach.size)
        // 25 m/s: 20 s ahead + 208 m comfortable braking ≈ 708 m.
        assertEquals(708.0, approach.single().distanceM, 30.0)
        val passed = events.filterIsInstance<AlertEvent.Passed>().single()
        assertEquals("R1", passed.radar.id)
        assertEquals(false, passed.wouldFlash) // 90 measured → 85 retained
        assertTrue(events.none { it is AlertEvent.Brake })
    }

    @Test
    fun `next radar ahead is known long before its alert`() {
        val far = Radar("far", Sim.ll(0.0, 2_400.0), RadarType.FIXED, 90, directionDeg = 0.0)
        // Shown as soon as the car is known to be driving, a few seconds in.
        val snaps = run(listOf(far), 25.0)
        val first = snaps.first { it.upcoming != null }
        assertTrue(snaps.indexOf(first) <= 5, "shown at fix ${snaps.indexOf(first)}")
        assertEquals("far", first.upcoming?.radar?.id)
        assertEquals(2_400.0 - Sim.frame.toXY(first.position).y, first.upcoming!!.distanceM, 5.0)
        assertTrue(first.alerts.isEmpty())
    }

    @Test
    fun `ignores radars for the other direction or off the road axis`() {
        val other = listOf(
            Radar("south", Sim.ll(0.0, 1_200.0), RadarType.FIXED, 90, directionDeg = 180.0),
            Radar("aside", Sim.ll(600.0, 1_000.0), RadarType.FIXED, 90),
        )
        assertTrue(run(other, 25.0).events().none { it is AlertEvent.Approach || it is AlertEvent.Passed })
    }

    @Test
    fun `too fast triggers brake warning and flash prediction`() {
        val events = run(listOf(fixed90), 30.0).events() // 108 km/h
        val brake = events.filterIsInstance<AlertEvent.Brake>().single()
        assertTrue(brake.distanceM in 60.0..200.0, "brake at ${brake.distanceM}")
        assertTrue(events.filterIsInstance<AlertEvent.Passed>().single().wouldFlash)
    }

    @Test
    fun `expired mobile report is ignored, fresh one is announced`() {
        val old = Radar("old", Sim.ll(0.0, 1_000.0), RadarType.MOBILE, 90, reportedAtMs = -4 * 3_600_000L)
        val fresh = Radar("fresh", Sim.ll(0.0, 2_000.0), RadarType.MOBILE, 90, reportedAtMs = -600_000L)
        val ids = run(listOf(old, fresh), 25.0).events().filterIsInstance<AlertEvent.Approach>().map { it.radar.id }
        assertEquals(listOf("fresh"), ids)
    }

    @Test
    fun `section radar computes the average speed`() {
        val start = Radar("S", Sim.ll(0.0, 500.0), RadarType.SECTION_START, 110, 0.0, sectionLengthM = 1_000.0)
        val end = Radar("E", Sim.ll(0.0, 1_500.0), RadarType.SECTION_END, 110, 0.0)
        val snaps = run(listOf(start, end), 120 / 3.6)
        val events = snaps.events()
        assertEquals(1, events.filterIsInstance<AlertEvent.SectionStarted>().size)
        val ended = events.filterIsInstance<AlertEvent.SectionEnded>().single()
        assertEquals(120.0, ended.averageKmh, 2.0)
        assertTrue(ended.wouldFlash) // 120 → 114 retained > 110
        val mid = snaps.mapNotNull { it.section }.first { it.remainingM < 600 }
        assertTrue(mid.maxSpeedToFinishKmh!! < 110)
    }

    @Test
    fun `same camera from two sources is announced once`() {
        val twin = Radar("R1-osm", Sim.ll(3.0, 1_600.0), RadarType.FIXED, limitKmh = 90, directionDeg = 0.0)
        val snaps = run(listOf(fixed90, twin), 30.0)
        val events = snaps.events()
        val at = snaps.single { s -> s.events.any { it is AlertEvent.Passed } }
        assertTrue(Sim.frame.toXY(at.position).y >= 1_620.0)
        assertTrue(at.alerts.isEmpty())
        assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(1, events.filterIsInstance<AlertEvent.Passed>().size)
        assertEquals(1, events.filterIsInstance<AlertEvent.Brake>().size)
    }

    @Test
    fun `same camera seen again just after passing it is not announced again`() {
        // Slow: the copy 140 m further was not yet in range when the first one was announced, and
        // used to be announced right after passing it ("radar dans 150 mètres").
        val further = Radar("R1-lufop", Sim.ll(4.0, 1_640.0), RadarType.FIXED, limitKmh = 90)
        val discriminant = Radar("R1-d", Sim.ll(-3.0, 1_620.0), RadarType.DISCRIMINANT, limitKmh = 90)
        for (copy in listOf(further, discriminant)) {
            val events = run(listOf(fixed90, copy), 50 / 3.6).events()
            assertEquals(listOf("R1"), events.filterIsInstance<AlertEvent.Approach>().map { it.radar.id }, copy.id)
        }
    }

    @Test
    fun `a second camera well after the first one is still announced`() {
        val second = Radar("R2", Sim.ll(0.0, 1_900.0), RadarType.FIXED, limitKmh = 90, directionDeg = 0.0)
        val ids = run(listOf(fixed90, second), 50 / 3.6).events().filterIsInstance<AlertEvent.Approach>().map { it.radar.id }
        assertEquals(listOf("R1", "R2"), ids)
    }

    @Test
    fun `two different radars close together are both announced`() {
        val redLight = Radar("F1", Sim.ll(0.0, 1_600.0), RadarType.RED_LIGHT, directionDeg = 0.0)
        val ids = run(listOf(fixed90, redLight), 25.0).events().filterIsInstance<AlertEvent.Approach>().map { it.radar.id }
        assertEquals(setOf("R1", "F1"), ids.toSet())
    }

    @Test
    fun `section cameras never predict a flash on the spot`() {
        val start = Radar("S", Sim.ll(0.0, 500.0), RadarType.SECTION_START, 90, 0.0, sectionLengthM = 1_000.0)
        val end = Radar("E", Sim.ll(0.0, 1_500.0), RadarType.SECTION_END, 90, 0.0)
        val events = run(listOf(start, end), 40.0).events() // 144 km/h
        assertEquals(2, events.filterIsInstance<AlertEvent.Passed>().size)
        assertTrue(events.filterIsInstance<AlertEvent.Passed>().none { it.wouldFlash })
        assertTrue(events.filterIsInstance<AlertEvent.SectionEnded>().single().wouldFlash)
    }

    @Test
    fun `limit guessed from the place is shown but never spoken nor lent to a radar`() {
        val area = RoadSegment(1, 1, 2, listOf(Sim.ll(0.0, -100.0), Sim.ll(0.0, 3_000.0)), oneway = true,
            maxspeedForward = 80, limitSource = LimitSource.AREA)
        val bare = Radar("bare", Sim.ll(0.0, 1_500.0), RadarType.FIXED, directionDeg = 0.0)
        val snaps = run(listOf(bare), 100 / 3.6, RoadNetwork(listOf(area)))
        assertEquals(80, snaps.last().limitKmh)
        assertEquals(LimitSource.AREA, snaps.last().limitSource)
        val events = snaps.events()
        assertTrue(events.filterIsInstance<AlertEvent.Overspeed>().none { it.level == OverspeedLevel.WARN })
        assertEquals(null, events.filterIsInstance<AlertEvent.Approach>().single().limitKmh)
    }

    @Test
    fun `road limit follows rain rule and overspeed escalates`() {
        val network = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -100.0, 0.0 to 3_000.0, oneway = true, limit = 130)))
        val snaps = run(emptyList(), 120 / 3.6, network, DriverProfile(raining = true))
        assertEquals(110, snaps.last().limitKmh)
        val over = snaps.events().filterIsInstance<AlertEvent.Overspeed>()
        assertEquals(OverspeedLevel.WARN, over.last().level)
    }

    @Test
    fun `ralentis is only said from the speed the radar flashes at`() {
        val radar = Radar("R", Sim.ll(0.0, 1_500.0), RadarType.FIXED, limitKmh = 50, directionDeg = 0.0)
        // 53 km/h in a 50: a radar retains 48, nothing to say.
        assertTrue(run(listOf(radar), 53 / 3.6).events().none { it is AlertEvent.Brake })
        // 62 km/h: said, with the time to hear it and brake gently (more than 4 s before the radar).
        val brake = run(listOf(radar), 62 / 3.6).events().filterIsInstance<AlertEvent.Brake>().single()
        assertTrue(brake.distanceM > 4 * 62 / 3.6, "brake at ${brake.distanceM}")
    }

    @Test
    fun `radar without a limit takes the limit of its own road, not of the road driven now`() {
        val network = RoadNetwork(
            listOf(
                Sim.seg(1, 1, 2, 0.0 to -500.0, 0.0 to 1_200.0, limit = 80),
                Sim.seg(2, 2, 3, 0.0 to 1_200.0, 0.0 to 2_600.0, limit = 50),
            ),
        )
        val radar = Radar("R", Sim.ll(0.0, 1_500.0), RadarType.FIXED, directionDeg = 0.0)
        val snaps = run(listOf(radar), 22.0, network)
        assertEquals(50, snaps.events().filterIsInstance<AlertEvent.Approach>().single().limitKmh)
        assertEquals(50, snaps.first { it.upcoming != null }.upcoming!!.limitKmh)
        // 79 km/h past a radar of a 50 road.
        assertTrue(snaps.events().filterIsInstance<AlertEvent.Passed>().single().wouldFlash)
    }

    @Test
    fun `section ends at its end camera, not where a rounded length puts it`() {
        // Announced 1 km, cameras really 1 250 m apart.
        val network = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -500.0, 0.0 to 2_600.0, oneway = true, limit = 110)))
        val start = Radar("S", Sim.ll(0.0, 500.0), RadarType.SECTION_START, 110, 0.0, sectionLengthM = 1_000.0)
        val end = Radar("E", Sim.ll(0.0, 1_750.0), RadarType.SECTION_END, 110, 0.0)
        val snaps = run(listOf(start, end), 120 / 3.6, network)
        val ended = snaps.first { s -> s.events.any { it is AlertEvent.SectionEnded } }
        assertTrue(Sim.frame.toXY(ended.position).y >= 1_750, "ended at ${Sim.frame.toXY(ended.position).y}")
        assertEquals(120.0, ended.events.filterIsInstance<AlertEvent.SectionEnded>().single().averageKmh, 2.0)
        // What is left is the road to the camera.
        val mid = snaps.first { Sim.frame.toXY(it.position).y > 1_300 && it.section != null }
        assertEquals(1_750 - Sim.frame.toXY(mid.position).y, mid.section!!.remainingM, 25.0)
    }
}
