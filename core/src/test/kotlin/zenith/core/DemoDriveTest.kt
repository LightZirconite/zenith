package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DemoDriveTest {
    private val demo = DemoDrive.load()
    private val snaps = DrivingSession.replay(demo.fixes, DrivingSession(demo.network, demo.radars, zones = demo.zones))
    private val events = snaps.flatMap { it.events }

    @Test
    fun `the music dips at the demo booth and comes back without an extra announcement`() {
        assertTrue(snaps.any { it.lowerMusic })
        assertTrue(!snaps.first().lowerMusic && !snaps.last().lowerMusic)
        assertEquals(2, snaps.zipWithNext().count { (a, b) -> a.lowerMusic != b.lowerMusic })
        assertTrue(events.filterIsInstance<AlertEvent.Hazard>().none { it.kind == HazardKind.TOLL_BOOTH })
    }

    @Test
    fun `Ralentis is heard by default and can be muted independently of detection`() {
        val brake = events.filterIsInstance<AlertEvent.Brake>().first()
        val approach = events.filterIsInstance<AlertEvent.Approach>().first()
        val muted = AnnouncePrefs(brake = false)
        assertEquals("Ralentis, ${brake.limitKmh}", Announcer.plan(brake)?.text)
        assertEquals(null, Announcer.plan(brake, muted))
        assertEquals(Announcer.plan(approach), Announcer.plan(approach, muted))
    }

    @Test
    fun `pause keeps the next demo fix and the totals but no movement or time during the gap`() {
        val trip = TripStats()
        val a = LatLon(45.0, 5.0)
        val b = LatLon(45.002, 5.0)
        trip.add(0, a, 80, 1)
        trip.add(10_000, b, 60, 0)
        val pause = requireNotNull(TripStats.readPause(trip.pause("DEMO", "", 11)))
        assertEquals("demo", pause.origin)
        assertEquals(11_000L, demo.fixes[pause.demoNext].timeMs)
        pause.trip.add(100_000, a, 70, 0)
        pause.trip.add(120_000, LatLon(45.003, 5.0), 70, 1)
        val again = requireNotNull(TripStats.readPause(pause.trip.pause("car", "2026-12-30_10-20-00", 0)))
        val recap = requireNotNull(again.trip.summary())
        assertEquals(556.0, recap.distanceM, 2.0)
        assertEquals(30_000L, recap.durationMs)
        assertEquals(80, recap.maxKmh)
        assertEquals(2, recap.radarsPassed)
        assertEquals("2026-12-30_10-20-00", again.recording)
        assertEquals(null, TripStats.readPause(trip.pause("hand", "../other", 0)))
        assertEquals(null, TripStats.readPause("broken"))
        assertEquals(44f, Cockpit.dockTile(320f))
        assertEquals(64f, Cockpit.dockTile(600f))
    }

    @Test
    fun `pause and stop share a row in portrait and stay within the dock across`() {
        for (full in listOf(false, true)) assertEquals(80f, Cockpit.suspendWidth(landscape = true, full))
        assertEquals(44f, Cockpit.suspendWidth(landscape = false, full = false))
        val pause = Cockpit.suspendWidth(landscape = false, full = true)
        assertEquals(56f, pause)
        for (width in listOf(320f, 375f, 390f, 430f, 768f)) {
            val bar = minOf(width - 40f, 560f) - pause - 8f
            val shortcut = Cockpit.shortcutWidth(bar)
            assertTrue(shortcut in 44f..112f)
            assertTrue(bar - 2 * shortcut >= 92f)
        }
        assertEquals(44f, Cockpit.shortcutWidth(164f))
        assertEquals(97f, Cockpit.shortcutWidth(286f))
        assertEquals(112f, Cockpit.shortcutWidth(496f))
        assertEquals(72f, Cockpit.dashboardInset(780f))
        assertEquals(40f, Cockpit.dashboardInset(600f))
        assertEquals(72f, Cockpit.dashboardInset(520f) + 44f + 8f)
    }

    @Test
    fun `lasts about three minutes on the D 107`() {
        assertTrue(demo.fixes.size in 150..270, "${demo.fixes.size} s")
        val onRoad = snaps.drop(5).count { it.road?.segment?.name == "D 107" }
        assertTrue(onRoad >= (snaps.size - 5) * 0.9, "on D 107: $onRoad/${snaps.size}")
    }

    @Test
    fun `first radar is passed too fast, second one cleanly`() {
        assertTrue(events.any { it is AlertEvent.Overspeed && it.level == OverspeedLevel.WARN })
        assertEquals(listOf("demo-1", "demo-2"), events.filterIsInstance<AlertEvent.Approach>().map { it.radar.id }.take(2))
        assertTrue(events.any { it is AlertEvent.Brake && it.radar.id == "demo-1" })
        val passed = events.filterIsInstance<AlertEvent.Passed>().associate { it.radar.id to it.wouldFlash }
        assertEquals(mapOf("demo-1" to true, "demo-2" to false, "demo-3>start" to false, "demo-3" to false), passed)
        assertTrue(events.any { it is AlertEvent.LimitChanged && it.fromKmh == 70 && it.toKmh == 50 })
        assertTrue(snaps.any { it.limitAhead?.limitKmh == 50 })
    }

    @Test
    fun `one confirmation per radar including the clean one and only one at the end of the section`() {
        val confirmations = events.filter { Announcer.plan(it)?.cue == AlertTone.PASSED }
        assertEquals(listOf("demo-1", "demo-2", "end"), confirmations.map {
            when (it) {
                is AlertEvent.Passed -> it.radar.id
                is AlertEvent.SectionEnded -> "end"
                else -> error("Unexpected confirmation: $it")
            }
        })
        assertTrue(confirmations.none { Announcer.plan(it, AnnouncePrefs(passResult = false)) != null })
    }

    @Test
    fun `control itinerary and a section without start camera`() {
        val entered = events.filterIsInstance<AlertEvent.ZoneEntered>().single()
        assertEquals(1_700.0, entered.remainingM, 120.0)
        assertTrue(snaps.any { it.zone != null })
        val approaches = events.filterIsInstance<AlertEvent.Approach>().map { it.radar.id }
        assertEquals(listOf("demo-1", "demo-2", "demo-3>start", "demo-3"), approaches)
        val started = events.filterIsInstance<AlertEvent.SectionStarted>().single()
        assertEquals(800.0, started.lengthM, 1.0)
        val ended = events.filterIsInstance<AlertEvent.SectionEnded>().single()
        assertTrue(!ended.wouldFlash && ended.averageKmh in 55.0..70.0, "average ${ended.averageKmh}")
    }

    @Test
    fun `a dangerous bend is announced once, inside the itinerary, before the section`() {
        val bend = events.filterIsInstance<AlertEvent.Hazard>().single()
        assertEquals(HazardKind.CURVE, bend.kind)
        val order = events.filter { it is AlertEvent.ZoneEntered || it is AlertEvent.Hazard || it is AlertEvent.SectionStarted }.map { it::class.simpleName }
        assertEquals(listOf("ZoneEntered", "Hazard", "SectionStarted"), order)
        assertTrue(snaps.any { it.hazard?.kind == HazardKind.CURVE })
    }

    @Test
    fun `a stretch driven by the radar cars is said once, after the bend, before the section`() {
        val order = events.filter { it is AlertEvent.Hazard || it is AlertEvent.PatrolEntered || it is AlertEvent.SectionStarted }.map { it::class.simpleName }
        assertEquals(listOf("Hazard", "PatrolEntered", "SectionStarted"), order)
        val on = snaps.filter { it.patrol }
        assertTrue(on.size in 30..80, "${on.size} s on the stretch")
        // Over before the section starts: one thing at a time on the screen.
        val sectionAt = events.filterIsInstance<AlertEvent.SectionStarted>().single().timeMs
        assertTrue(on.last().timeMs < sectionAt && !snaps.first().patrol)
    }

    @Test
    fun `in practice the demo vibrates for its junctions, its radars and the speed, one at a time`() {
        val session = DrivingSession(demo.network, demo.radars, zones = demo.zones).also { it.practice = true }
        val practice = DrivingSession.replay(demo.fixes, session)
        val felt = practice.flatMap { s -> s.practice?.buzzes.orEmpty().map { s.timeMs to it } }
        assertEquals(Buzz.SPEED, felt.first().second, "too fast at the start: $felt")
        assertEquals(1, felt.count { it.second == Buzz.PRIORITY }, "$felt")
        assertTrue(felt.count { it.second == Buzz.INFO } >= 5, "junctions, bend, radars: $felt")
        assertTrue(felt.zipWithNext().all { (a, b) -> b.first - a.first >= PracticeWatch.MIN_GAP_MS }, "$felt")
        val shown = practice.mapNotNull { it.practice?.next?.label }.toSet()
        assertTrue(shown.containsAll(listOf("Carrefour", "Priorité à droite", "Rond-point", "Virage dangereux")), "$shown")
        assertTrue(practice.none { it.practice!!.noJunctions })
        // Without the practice the demo is the same as ever: nothing of it in the snapshots.
        assertTrue(snaps.all { it.practice == null })
    }

    @Test
    fun `next radar is shown on the road before its alert`() {
        assertTrue(snaps.any { it.upcoming?.radar?.id == "demo-1" && it.upcoming.roadName == "D 107" && it.alerts.isEmpty() })
    }

    @Test
    fun `the screen changes with the moment along the demo`() {
        var scene = Cockpit.Scene.STOPPED
        val seen = snaps.map { scene = Cockpit.scene(it.speedKmh, Cockpit.alerting(it), scene); scene }.toSet()
        assertTrue(Cockpit.Scene.ROAD in seen && Cockpit.Scene.ALERT in seen, "$seen")
    }
}
