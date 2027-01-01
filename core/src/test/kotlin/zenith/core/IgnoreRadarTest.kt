package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** « Ignorer » under an alert: this radar goes quiet until the end of the drive, no other. */
class IgnoreRadarTest {
    private val seeds = 1..5

    private fun radar(id: String, y: Double, type: RadarType = RadarType.FIXED, lengthM: Double? = null) =
        Radar(id, Sim.ll(2.0, y), type, 80, directionDeg = 0.0, sectionLengthM = lengthM)

    private fun road(limit: Int = 80) =
        RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -500.0, 0.0 to 12_000.0, oneway = true, limit = limit, roadClass = "primary")))

    /** Drives north; [ignoring]: the radars ignored as soon as they alert. Every snapshot, those of the button included. */
    private fun drive(
        net: RoadNetwork?,
        radars: List<Radar>,
        ignoring: Set<String>,
        kmh: Double = 100.0,
        toY: Double = 4_000.0,
        fromY: Double = 0.0,
        seed: Int = 1,
    ): List<DriveSnapshot> {
        val session = DrivingSession(net, radars)
        return Sim.drive(listOf(0.0 to fromY, 0.0 to toY), kmh / 3.6, noiseM = 3.0, seed = seed).flatMap { fix ->
            val s = session.process(fix) ?: return@flatMap emptyList()
            val pressed = s.alerts.firstOrNull { it.radar.id in ignoring }?.let { assertNotNull(session.ignore(it.radar.id)) }
            listOfNotNull(s, pressed)
        }
    }

    private fun List<DriveSnapshot>.after(id: String) = dropWhile { s -> s.ignored?.id != id }

    private fun AlertEvent.radarId() = when (this) {
        is AlertEvent.Approach -> radar.id
        is AlertEvent.Brake -> radar.id
        is AlertEvent.Passed -> radar.id
        else -> null
    }

    @Test
    fun `pausing does not cancel ignore or silence the next radar`() {
        val cameras = listOf(radar("A", 600.0), radar("B", 1_800.0))
        val trip = TripStats()
        val before = DrivingSession(road(), cameras)
        before.keepIgnores(trip)
        val fixes = Sim.drive(listOf(0.0 to 0.0, 0.0 to 2_500.0), 25.0, noiseM = 2.0, seed = 1)
        fixes.take(10).forEach { before.process(it) }
        assertNotNull(before.ignore("A"))
        val pause = assertNotNull(TripStats.readPause(trip.pause("hand", "", 0)))
        val after = DrivingSession(road(), emptyList())
        after.keepIgnores(pause.trip)
        after.setRadars(cameras)
        val events = fixes.drop(10).mapNotNull { after.process(it) }.flatMap { it.events }
        assertEquals(listOf("B"), events.filterIsInstance<AlertEvent.Approach>().map { it.radar.id })
    }

    @Test
    fun `an ignored radar is neither said nor shown again, the next one is`() {
        val radars = listOf(radar("A", 1_500.0), radar("B", 3_200.0))
        for (net in listOf(road(), null)) for (seed in seeds) {
            val after = drive(net, radars, setOf("A"), seed = seed).after("A")
            assertTrue(after.isNotEmpty())
            assertTrue(after.none { s -> s.alerts.any { it.radar.id == "A" } || s.upcoming?.radar?.id == "A" }, "graine $seed")
            val said = after.flatMap { it.events }.mapNotNull { it.radarId() }
            assertEquals(listOf("B", "B", "B"), said, "graine $seed, tuiles ${net != null}") // approach, brake, passed
        }
    }

    @Test
    fun `the snapshot of the button is quiet at once, and offers the way back for a while`() {
        val after = drive(road(), listOf(radar("A", 2_500.0)), setOf("A")).after("A")
        val pressed = after.first()
        assertTrue(pressed.alerts.isEmpty() && pressed.events.isEmpty() && pressed.upcoming == null)
        val offered = after.filter { it.ignored != null }
        assertEquals(Island.IGNORED_MS / 1000.0, (offered.last().timeMs - pressed.timeMs) / 1000.0, 1.0)
        assertNull(after.last().ignored)
    }

    @Test
    fun `its copies from other sources go with it`() {
        val copies = listOf(radar("A", 1_500.0), Radar("copie", Sim.ll(-3.0, 1_590.0), RadarType.FIXED, 80))
        for (net in listOf(road(), null)) for (seed in seeds) {
            val after = drive(net, copies, setOf("A"), seed = seed).after("A")
            assertTrue(after.all { it.alerts.isEmpty() && it.upcoming == null }, "graine $seed")
            assertTrue(after.flatMap { it.events }.none { it.radarId() != null }, "graine $seed")
        }
    }

    @Test
    fun `taken back, it alerts again`() {
        val session = DrivingSession(road(), listOf(radar("A", 2_000.0)))
        var pressed = 0
        val after = Sim.drive(listOf(0.0 to 0.0, 0.0 to 2_600.0), 100 / 3.6).mapNotNull { fix ->
            val s = session.process(fix)
            if (s != null && s.alerts.isNotEmpty() && pressed == 0) {
                pressed = 1
                session.ignore("A")
            } else if (pressed == 1 && s?.ignored != null) {
                pressed = 2
                assertNull(assertNotNull(session.restoreIgnored()).ignored)
            }
            s.takeIf { pressed == 2 }
        }.drop(1)
        assertEquals("A", after.first().alerts.single().radar.id)
        assertEquals("A", after.first().upcoming?.radar?.id)
        val events = after.flatMap { it.events }
        assertTrue(events.any { it is AlertEvent.Brake } && events.any { it is AlertEvent.Passed })
        // Too late, or twice: nothing to take back.
        assertNull(session.restoreIgnored())
    }

    @Test
    fun `nothing to ignore without an alert`() {
        val session = DrivingSession(road(), listOf(radar("A", 3_900.0)))
        assertNull(session.ignore("A"))
        val s = Sim.drive(listOf(0.0 to 0.0, 0.0 to 500.0), 25.0).mapNotNull(session::process).last()
        assertTrue(s.alerts.isEmpty())
        assertNull(session.ignore("A"))
        assertNull(session.ignore("inconnu"))
    }

    @Test
    fun `an ignored section start takes the whole section with it, not the next one`() {
        val radars = listOf(
            radar("S1", 1_500.0, RadarType.SECTION_START, 3_000.0), radar("E1", 4_600.0, RadarType.SECTION_END, 3_000.0),
            radar("S2", 6_000.0, RadarType.SECTION_START, 2_000.0), radar("E2", 8_000.0, RadarType.SECTION_END, 2_000.0),
        )
        for (seed in seeds) {
            val after = drive(road(), radars, setOf("S1"), toY = 9_000.0, seed = seed).after("S1")
            val events = after.flatMap { it.events }
            assertEquals(listOf("S2", "E2"), events.filterIsInstance<AlertEvent.Approach>().map { it.radar.id }, "graine $seed")
            assertEquals("S2", events.filterIsInstance<AlertEvent.SectionStarted>().single().radar.id, "graine $seed")
            assertEquals(1, events.count { it is AlertEvent.SectionEnded }, "graine $seed")
            assertTrue(after.none { it.section != null && Sim.frame.toXY(it.position).y < 5_800 }, "graine $seed")
        }
    }

    @Test
    fun `ignoring an identified short section silences its end immediately and only that end`() {
        val start = radar("start", 1_500.0, RadarType.SECTION_START, 600.0).copy(sectionEndId = "end")
        val other = radar("other", 1_850.0, RadarType.SECTION_END)
        val end = radar("end", 2_100.0, RadarType.SECTION_END)
        val after = drive(road(), listOf(start, other, end), setOf("start")).after("start")
        assertTrue(after.isNotEmpty())
        assertTrue(after.none { s -> s.alerts.any { it.radar == end } || s.upcoming?.radar == end || s.section != null })
        assertEquals(listOf(other), after.flatMap { it.events }.filterIsInstance<AlertEvent.Approach>().map { it.radar })
    }

    @Test
    fun `ignoring a neighbouring end leaves the identified average running`() {
        val start = radar("start", 1_500.0, RadarType.SECTION_START, 2_000.0).copy(sectionEndId = "end")
        val other = radar("other", 3_250.0, RadarType.SECTION_END)
        val end = radar("end", 3_500.0, RadarType.SECTION_END)
        val after = drive(road(), listOf(start, other, end), setOf("other")).after("other")
        assertNotNull(after.first().section)
        assertEquals(1, after.flatMap { it.events }.filterIsInstance<AlertEvent.SectionEnded>().size)
    }

    @Test
    fun `an ignored start placed on the road does not come back as a section under way`() {
        for (seed in seeds) {
            val after = drive(road(), listOf(radar("E", 4_600.0, RadarType.SECTION_END, 3_000.0)), setOf("E>start"), toY = 5_500.0, seed = seed)
                .after("E>start")
            assertTrue(after.isNotEmpty())
            assertTrue(after.all { it.section == null && it.alerts.isEmpty() }, "graine $seed")
            assertTrue(after.flatMap { it.events }.none { it.radarId() != null || it is AlertEvent.SectionStarted || it is AlertEvent.SectionEnded })
        }
    }

    @Test
    fun `an ignored end silences the average too`() {
        val radars = listOf(radar("S", 1_000.0, RadarType.SECTION_START, 3_000.0), radar("E", 4_000.0, RadarType.SECTION_END, 3_000.0))
        for (seed in seeds) {
            val all = drive(road(), radars, setOf("E"), toY = 5_000.0, seed = seed)
            assertTrue(all.any { it.section != null })
            val after = all.after("E")
            assertTrue(after.isNotEmpty() && after.all { it.section == null })
            assertTrue(after.flatMap { it.events }.none { it is AlertEvent.SectionEnded || it is AlertEvent.SectionStarted || it.radarId() != null })
        }
    }

    @Test
    fun `in the demo, ignoring the first radar leaves the others`() {
        val demo = DemoDrive.load()
        val session = DrivingSession(demo.network, demo.radars, zones = demo.zones)
        val events = demo.fixes.flatMap { fix ->
            val s = session.process(fix)
            if (s?.alerts?.firstOrNull()?.radar?.id == "demo-1") session.ignore("demo-1")
            s?.events.orEmpty()
        }
        assertEquals(listOf("demo-1", "demo-2", "demo-3>start", "demo-3"), events.filterIsInstance<AlertEvent.Approach>().map { it.radar.id })
        assertFalse(events.any { it is AlertEvent.Brake && it.radar.id == "demo-1" })
        assertEquals(listOf("demo-2", "demo-3>start", "demo-3"), events.filterIsInstance<AlertEvent.Passed>().map { it.radar.id })
    }
}
