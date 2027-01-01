package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetectionReliabilityTest {
    private val north = listOf(0.0 to 0.0, 0.0 to 3_000.0)
    private val road = Sim.seg(1, 1, 2, 0.0 to -100.0, 0.0 to 3_500.0, limit = 80).copy(name = "D 1")
    private val radar = Radar("A", Sim.ll(0.0, 1_000.0), RadarType.FIXED)
    private val zone = ControlZone("Z", listOf(Sim.ll(0.0, 0.0), Sim.ll(0.0, 3_500.0)))

    private fun drive(segments: List<RoadSegment>, radars: List<Radar>, raining: Boolean = false) =
        DrivingSession.replay(Sim.drive(north, 25.0), DrivingSession(RoadNetwork(segments), radars, DriverProfile(raining = raining)))

    @Test
    fun `early threshold includes the third kilometre per hour`() {
        val settings = AlertSettings()
        assertEquals(53, settings.warnAt(50, true))
        assertFalse(DangerBeeps.tooFast(50, 52, true))
        assertTrue(DangerBeeps.tooFast(50, 53, true))
        assertEquals(56, settings.warnAt(50, false))
    }

    @Test
    fun `an identified section keeps its own end even inside the usual margin`() {
        val start = radar.copy(type = RadarType.SECTION_START, sectionLengthM = 1_500.0, limitKmh = 80, sectionEndId = "e")
        val unrelated = radar.copy(id = "x", position = Sim.ll(0.0, 2_250.0), type = RadarType.SECTION_END)
        val end = unrelated.copy(id = "e", position = Sim.ll(0.0, 2_500.0))
        val snaps = drive(listOf(road), listOf(start, unrelated, end))
        assertNotNull(snaps.first { it.timeMs == 94_000L }.section)
        assertEquals(100_000.0, snaps.flatMap { it.events }.filterIsInstance<AlertEvent.SectionEnded>().single().timeMs.toDouble(), 2_000.0)
    }

    @Test
    fun `expiry during an approach removes mobile alerts from the map and from the drive`() {
        val mobile = radar.copy(type = RadarType.MOBILE, reportedAtMs = 0)
        val index = RadarIndex(listOf(mobile, mobile.copy(id = "no date", reportedAtMs = null),
            mobile.copy(id = "future", reportedAtMs = Radar.MOBILE_MAX_AGE_MS * 2)))
        val engine = AlertEngine(index)
        val now = Radar.MOBILE_MAX_AGE_MS
        val here = Sim.ll(0.0, 600.0)
        assertEquals(listOf(mobile), index.currentNear(here, 500.0, now))
        assertEquals(mobile, engine.step(KinematicState(now, here, 25.0, 0.0)).active.single().radar)
        assertTrue(index.currentNear(here, 500.0, now + 1).isEmpty())
        val after = engine.step(KinematicState(now + 1, here, 0.0, null), motion = Motion.STANDING)
        assertTrue(after.active.isEmpty())
        assertNull(after.upcoming)
    }

    @Test
    fun `two successive official red lights less than 150 metres apart keep separate alerts`() {
        val first = radar.copy(id = "fr-FE1", type = RadarType.RED_LIGHT)
        val next = first.copy(id = "fr-FE2", position = Sim.ll(0.0, 1_100.0))
        val events = drive(listOf(road), listOf(first, next)).flatMap { it.events }
        assertEquals(listOf(first, next), events.filterIsInstance<AlertEvent.Approach>().map { it.radar })
    }

    @Test
    fun `two close lights with one camera across the road do not sound twice at one junction`() {
        val first = radar.copy(id = "fr-FE1", type = RadarType.RED_LIGHT)
        val other = first.copy(id = "fr-FE2", position = Sim.ll(0.0, 1_090.0), directionDeg = 90.0)
        val events = drive(listOf(road), listOf(first, other)).flatMap { it.events }
        assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(1, events.filterIsInstance<AlertEvent.Passed>().size)
    }

    @Test
    fun `a heading reversal inside the same junction is not a second approach`() {
        fun approaches(farthest: Int): Int {
            val engine = AlertEngine(RadarIndex(listOf(radar)))
            val path = (-400..farthest step 10).map { it to 0.0 } +
                (farthest - 10 downTo -100 step 10).map { it to 180.0 }
            return path.flatMapIndexed { i, (d, heading) ->
                engine.step(KinematicState(i * 1_000L, Sim.ll(0.0, 1_000.0 + d), 10.0, heading)).events
            }.filterIsInstance<AlertEvent.Approach>().size
        }
        assertEquals(1, approaches(30))
        assertEquals(2, approaches(150))
    }

    @Test
    fun `rejoining before an unconfirmed passage resumes tracking without a second voice`() {
        val parallel = Sim.seg(2, 3, 4, 25.0 to 0.0, 25.0 to 1_500.0, limit = 50)
        val network = RoadNetwork(listOf(road, parallel))
        val engine = AlertEngine(RadarIndex(listOf(radar)))
        // After a gap, three fixes match the wrong street and the heading briefly reverses.
        val events = (-40..8).filterNot { it in -5..-4 }.flatMap { i ->
            val here = Sim.ll(0.0, 995.0 + 10 * i)
            val matched = if (i in -3..-1) parallel else road
            val forward = i !in -2..-1
            val candidate = network.candidates(here, 35.0).single { it.segment == matched && it.forward == forward }
            engine.step(KinematicState((40 + i) * 1_000L, here, 10.0, candidate.bearingDeg), candidate, network).events
        }
        assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(1, events.filterIsInstance<AlertEvent.Passed>().size)
    }

    @Test
    fun `paired official speed cameras without a measured heading do not repeat the announcement`() {
        val first = radar.copy(id = "fr-1", type = RadarType.DISCRIMINANT, limitKmh = 70)
        for (gap in listOf(6.0, 103.0)) {
            val other = first.copy(id = "fr-2", position = Sim.ll(0.0, 1_000.0 + gap))
            val events = drive(listOf(road), listOf(first, other)).flatMap { it.events }
            assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
            assertEquals(1, events.filterIsInstance<AlertEvent.Passed>().size)
        }
    }

    @Test
    fun `lateral GPS noise and a short road mismatch cannot repeat the same approach`() {
        val parallel = Sim.seg(2, 3, 4, 25.0 to 0.0, 25.0 to 1_500.0, limit = 50)
        val network = RoadNetwork(listOf(road, parallel))
        val engine = AlertEngine(RadarIndex(listOf(radar)))
        val events = (0..80).flatMap { i ->
            val here = Sim.ll(if (i % 2 == 0) 5.0 else -5.0, 700.0 + 5.0 * i)
            // The car drives 5 m each second. Summing the zigzag gives over 11 m instead.
            val matched = if (i in 49..51) parallel else road
            val candidate = network.candidates(here, 35.0).single { it.segment == matched && it.forward }
            engine.step(KinematicState(i * 1_000L, here, 5.0, 0.0), candidate, network, accuracyM = 12.0).events
        }
        assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(1, events.filterIsInstance<AlertEvent.Passed>().size)
    }

    @Test
    fun `a speed estimated from the road class cannot cause a radar verdict`() {
        val snaps = drive(listOf(road.copy(limitSource = LimitSource.INFERRED)), listOf(radar))
        assertTrue(snaps.any { it.limitKmh == 80 })
        val events = snaps.flatMap { it.events }
        assertNull(events.filterIsInstance<AlertEvent.Approach>().single().limitKmh)
        assertFalse(events.any { it is AlertEvent.Brake })
        assertFalse(events.filterIsInstance<AlertEvent.Passed>().single().wouldFlash)
    }

    @Test
    fun `turning immediately after the light still counts the approach on its road`() {
        val incoming = Sim.seg(1, 1, 2, 0.0 to 0.0, 0.0 to 1_000.0, limit = 50).copy(name = "A")
        val outgoing = Sim.seg(2, 2, 3, 0.0 to 1_000.0, 900.0 to 1_400.0, limit = 50).copy(name = "B")
        val network = RoadNetwork(listOf(incoming, outgoing))
        val light = radar.copy(position = Sim.ll(0.0, 998.0), type = RadarType.RED_LIGHT, directionDeg = 0.0)
        val engine = AlertEngine(RadarIndex(listOf(light)))
        val events = (-25..8).flatMap { i ->
            val segment = if (i < 0) incoming else outgoing
            val here = if (i < 0) Sim.ll(0.0, 1_002.0 + 10 * i) else Sim.ll(2.0 + 9 * i, 1_001.0 + 4 * i)
            val road = network.candidates(here, 20.0).single { it.segment == segment && it.forward }
            engine.step(KinematicState((i + 25) * 1_000L, here, 10.0, road.bearingDeg), road, network).events
        }
        assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(light, events.filterIsInstance<AlertEvent.Passed>().single().radar)
    }

    @Test
    fun `crossing the monitored road near a junction is not driving past the camera`() {
        val roads = RoadNetwork(listOf(
            Sim.seg(1, 1, 2, 0.0 to -1_000.0, 0.0 to 0.0, limit = 90).copy(name = "D 62"),
            Sim.seg(2, 2, 3, 0.0 to 0.0, 0.0 to 1_000.0, limit = 90).copy(name = "D 62"),
            Sim.seg(3, 2, 4, 0.0 to 0.0, 1_000.0 to 0.0, limit = 70).copy(name = "D 606"),
            Sim.seg(4, 5, 2, -1_000.0 to 0.0, 0.0 to 0.0, limit = 70).copy(name = "D 606"),
        ))
        val camera = radar.copy(position = Sim.ll(35.0, 0.0), directionDeg = 90.0, limitKmh = 70)
        fun along(x: Double, y: Double, target: Radar = camera): List<DriveSnapshot> {
            val fixes = Sim.drive(listOf(-900 * x to -900 * y, 600 * x to 600 * y), 25.0)
            return DrivingSession.replay(fixes, DrivingSession(roads, listOf(target)))
        }
        for (dy in listOf(1.0, -1.0)) {
            val snaps = along(0.0, dy)
            val across = snaps.flatMap { it.events }
            assertTrue(across.any { it is AlertEvent.Approach })
            assertFalse(snaps.flatMap { it.alerts }.any { it.overLimit })
            assertFalse(across.any { it is AlertEvent.Brake })
            assertFalse(across.any { it is AlertEvent.Passed })
        }
        val atJunction = along(0.0, 1.0, camera.copy(position = Sim.ll(12.0, 0.0))).flatMap { it.events }
        assertFalse(atJunction.filterIsInstance<AlertEvent.Passed>().single().wouldFlash)
        assertFalse(atJunction.any { it is AlertEvent.Brake })
        val towards = along(1.0, 0.0).flatMap { it.events }
        assertEquals(1, towards.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(1, towards.filterIsInstance<AlertEvent.Brake>().size)
        assertTrue(towards.filterIsInstance<AlertEvent.Passed>().single().wouldFlash)
    }

    @Test
    fun `the camera borrows the limit of the direction reached even when the reverse speed differs`() {
        val approach = Sim.seg(1, 1, 2, 0.0 to -100.0, 0.0 to 800.0, limit = 90)
        val next = Sim.seg(2, 2, 3, 0.0 to 800.0, 0.0 to 3_500.0, limit = 50).copy(maxspeedBackward = 70)
        val snaps = drive(listOf(approach, next), listOf(radar))
        assertEquals(50, snaps.first { it.upcoming != null }.upcoming?.limitKmh)
        assertEquals(50, snaps.flatMap { it.events }.filterIsInstance<AlertEvent.Approach>().single().limitKmh)
        val unknown = drive(listOf(approach, next.copy(maxspeedForward = null)), listOf(radar))
        assertNull(unknown.first { it.upcoming != null }.upcoming?.limitKmh)
    }

    @Test
    fun `same effective speed in rain does not hide the next real limit change`() {
        val roads = listOf(
            Sim.seg(1, 1, 2, 0.0 to -100.0, 0.0 to 500.0, limit = 90),
            Sim.seg(2, 2, 3, 0.0 to 500.0, 0.0 to 900.0, limit = 80),
            Sim.seg(3, 3, 4, 0.0 to 900.0, 0.0 to 3_500.0, limit = 50),
        )
        val car = drive(roads, emptyList(), raining = true).first { it.road?.segment?.id == 1L }
        assertEquals(80, car.limitKmh)
        assertEquals(50, car.limitAhead?.limitKmh)
        assertEquals(900.0, assertNotNull(car.limitAhead).distanceM, 60.0)
    }

    @Test
    fun `a crossing camera monitoring oncoming traffic does not silence the crossing`() {
        val rail = road.copy(hazards = listOf(RoadHazard(HazardKind.LEVEL_CROSSING, 1_100.0)))
        val camera = radar.copy(type = RadarType.LEVEL_CROSSING, directionDeg = 180.0)
        val events = drive(listOf(rail), listOf(camera)).flatMap { it.events }
        assertEquals(HazardKind.LEVEL_CROSSING, events.filterIsInstance<AlertEvent.Hazard>().single().kind)
        assertFalse(events.any { it is AlertEvent.Approach })
        val before = camera.copy(position = Sim.ll(0.0, 950.0), directionDeg = 0.0)
        val covered = drive(listOf(rail), listOf(before)).flatMap { it.events }
        assertTrue(covered.any { it is AlertEvent.Approach })
        assertFalse(covered.any { it is AlertEvent.Hazard })
    }

    @Test
    fun `a public crossing between two distant vertices keeps its true position`() {
        val tile = """{"v":1,"segments":[[1,1,2,0,90,90,0,2,"D 1",[45.0,3.0,45.01,3.0]]],
            "hazards":[[0,1,45.003,3.0,0],[0,1,45.006,3.001,0]]}"""
        val segment = RoadTiles.parse(tile).single()
        assertEquals(segment.lengthM * 0.3, segment.hazards.single().offsetM, 0.5)
    }

    @Test
    fun `a pack change keeps the current zone and the active radar without speaking twice`() {
        val session = DrivingSession(RoadNetwork(listOf(road)), listOf(radar), zones = listOf(zone))
        val snaps = Sim.drive(north, 25.0).mapIndexedNotNull { i, fix ->
            if (i == 20) {
                session.setRadars(listOf(radar.copy(limitKmh = 70)))
                session.setZones(listOf(zone.copy(), zone.copy(id = "other", points = listOf(Sim.ll(1_000.0, 0.0), Sim.ll(1_000.0, 4_000.0)))))
            }
            session.process(fix)
        }
        val events = snaps.flatMap { it.events }
        assertEquals(1, events.filterIsInstance<AlertEvent.ZoneEntered>().size)
        assertNotNull(snaps.first { it.timeMs == 20_000L }.zone)
        assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(70, snaps.first { it.timeMs == 20_000L }.alerts.single().limitKmh)
    }

    @Test
    fun `a small position correction or removal of one source does not restart the alert`() {
        val first = radar.copy(limitKmh = 70)
        val copy = first.copy(id = "B", position = Sim.ll(0.0, 1_040.0))
        val session = DrivingSession(RoadNetwork(listOf(road)), listOf(first, copy))
        val snaps = Sim.drive(north, 25.0).mapIndexedNotNull { i, fix ->
            if (i == 20) session.setRadars(listOf(first.copy(position = Sim.ll(0.0, 1_005.0)), copy))
            if (i == 30) session.setRadars(listOf(copy))
            session.process(fix)
        }
        val events = snaps.flatMap { it.events }
        assertEquals(1, events.filterIsInstance<AlertEvent.Approach>().size)
        assertEquals(1, events.filterIsInstance<AlertEvent.Brake>().size)
        assertEquals(copy, events.filterIsInstance<AlertEvent.Passed>().single().radar)
    }

    @Test
    fun `a road 30 metres beside a control zone is distinguished by its own name`() {
        val parallel = Sim.seg(2, 3, 4, 30.0 to -100.0, 30.0 to 3_500.0, limit = 50)
        val fixes = Sim.drive(listOf(30.0 to 0.0, 30.0 to 3_000.0), 20.0)
        fun on(name: String): List<DriveSnapshot> {
            val network = RoadNetwork(listOf(road, parallel.copy(name = name)))
            return DrivingSession.replay(fixes, DrivingSession(network, emptyList(), zones = listOf(zone)))
        }
        assertFalse(on("Rue du Port").any { it.zone != null })
        assertTrue(on("D 1").any { it.zone != null })
    }

    @Test
    fun `a refreshed camera cannot keep its old direction or remain after removal`() {
        val snapper = RadarSnapper(RoadNetwork(listOf(road)))
        assertTrue(snapper.snap(radar.copy(directionDeg = 0.0)).single().forward)
        assertFalse(snapper.snap(radar.copy(directionDeg = 180.0)).single().forward)
        val session = DrivingSession(RoadNetwork(listOf(road)), listOf(radar))
        val fixes = Sim.drive(north, 25.0)
        val before = fixes.take(20).mapNotNull(session::process)
        assertEquals(1, before.last().alerts.size)
        session.setRadars(emptyList())
        val after = fixes.drop(20).mapNotNull(session::process)
        assertFalse(after.any { it.alerts.isNotEmpty() || it.events.any { e -> e is AlertEvent.Passed } })
    }

    @Test
    fun `an estimated tunnel speed never gives a probable flash`() {
        val engine = AlertEngine(RadarIndex(listOf(radar.copy(limitKmh = 50))))
        val events = (0..60).flatMap { i ->
            engine.step(KinematicState(i * 1_000L, Sim.ll(0.0, 25.0 * i), 25.0, 0.0), estimated = i >= 20).events
        }
        assertTrue(events.any { it is AlertEvent.Approach })
        val pass = events.filterIsInstance<AlertEvent.Passed>().single()
        assertFalse(pass.wouldFlash)
        assertEquals(0, pass.points)
    }

    @Test
    fun `an unrelated end cannot finish a long section after a few metres`() {
        val start = radar.copy(type = RadarType.SECTION_START, sectionLengthM = 1_500.0, limitKmh = 80)
        val unrelated = radar.copy(id = "x", position = Sim.ll(0.0, 1_200.0), type = RadarType.SECTION_END)
        val end = unrelated.copy(id = "e", position = Sim.ll(0.0, 2_500.0))
        val snaps = drive(listOf(road), listOf(start, unrelated, end))
        assertNotNull(snaps.first { it.timeMs == 70_000L }.section)
        val result = snaps.flatMap { it.events }.filterIsInstance<AlertEvent.SectionEnded>().single()
        assertEquals(100_000.0, result.timeMs.toDouble(), 2_000.0)
    }

    @Test
    fun `bad and delayed GPS samples cannot rewind or poison a drive`() {
        val session = DrivingSession(null, listOf(radar))
        val fixes = Sim.drive(north, 25.0)
        fixes.take(12).forEach { assertNotNull(session.process(it)) }
        assertNull(session.process(fixes[11]))
        assertNull(session.process(fixes[0]))
        assertNull(session.process(fixes[12].copy(position = LatLon(Double.NaN, 5.0))))
        assertNull(session.process(fixes[12].copy(bearingDeg = Double.POSITIVE_INFINITY)))
        assertNull(session.process(fixes[12].copy(speedMps = Double.NaN)))
        assertNull(session.process(fixes[12].copy(accuracyM = -1.0)))
        val back = assertNotNull(session.process(fixes[12]))
        assertTrue(Geo.distanceM(fixes[12].position, back.position) < 1)
        assertEquals(90, back.speedKmh)
    }
}
