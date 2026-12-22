package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoastAndRulesTest {
    private val road = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -100.0, 0.0 to 6_000.0, oneway = true, limit = 90)))

    /** Drives north at [speedMps]; no GPS between [gapFromM] and [gapToM], coasting each second there. */
    private fun driveWithGap(radars: List<Radar>, speedMps: Double, gapFromM: Double, gapToM: Double, seed: Int): List<DriveSnapshot> {
        val session = DrivingSession(road, radars)
        return Sim.drive(listOf(0.0 to 0.0, 0.0 to 5_000.0), speedMps, noiseM = 4.0, seed = seed).mapNotNull { fix ->
            val y = Sim.frame.toXY(fix.position).y
            if (y in gapFromM..gapToM) session.coast(fix.timeMs) else session.process(fix)
        }
    }

    @Test
    fun `radar in a tunnel still alerts while the GPS is lost`() {
        val radar = Radar("tunnel", Sim.ll(0.0, 2_600.0), RadarType.FIXED, 90, directionDeg = 0.0)
        for (seed in 1..10) {
            val snaps = driveWithGap(listOf(radar), 25.0, 2_000.0, 3_000.0, seed)
            val events = snaps.flatMap { it.events }
            assertEquals(listOf("tunnel"), events.filterIsInstance<AlertEvent.Approach>().map { it.radar.id }, "seed $seed")
            assertEquals(listOf("tunnel"), events.filterIsInstance<AlertEvent.Passed>().map { it.radar.id }, "seed $seed")
            val coasted = snaps.filter { it.estimated }
            assertTrue(coasted.size >= 35, "seed $seed: ${coasted.size} estimated fixes")
            // Estimated position follows the road: x stays on the axis.
            assertTrue(coasted.all { kotlin.math.abs(Sim.frame.toXY(it.position).x) < 15 }, "seed $seed")
        }
    }

    @Test
    fun `coasting stops after a minute without GPS`() {
        val session = DrivingSession(road, emptyList())
        Sim.drive(listOf(0.0 to 0.0, 0.0 to 500.0), 25.0).forEach { session.process(it) }
        val lastReal = 20_000L
        assertTrue(session.coast(lastReal + 1_000) != null)
        assertNull(session.coast(lastReal + DrivingSession.MAX_COAST_MS + 2_000))
    }

    /** 3 km of tunnel from y = 0, on a road from y = -3 km to 6 km. */
    private val tunnel = RoadNetwork(
        listOf(
            Sim.seg(1, 1, 2, 0.0 to -3_000.0, 0.0 to 0.0, oneway = true, limit = 70),
            Sim.seg(2, 2, 3, 0.0 to 0.0, 0.0 to 3_000.0, oneway = true, limit = 70).copy(tunnel = true),
            Sim.seg(3, 3, 4, 0.0 to 3_000.0, 0.0 to 12_000.0, oneway = true, limit = 70),
        ),
    )

    @Test
    fun `every radar of a long tunnel the tiles know is announced`() {
        for (at in listOf(500.0, 1_500.0, 2_000.0, 2_900.0)) for (seed in 1..5) {
            val session = DrivingSession(tunnel, listOf(Radar("t", Sim.ll(0.0, at), RadarType.FIXED, 70)))
            val events = Sim.drive(listOf(0.0 to -2_500.0, 0.0 to 5_000.0), 70 / 3.6, noiseM = 4.0, seed = seed).flatMap { fix ->
                val y = Sim.frame.toXY(fix.position).y
                (if (y in 0.0..3_000.0) session.coast(fix.timeMs) else session.process(fix))?.events.orEmpty()
            }
            assertEquals(1, events.count { it is AlertEvent.Approach }, "radar à $at m, graine $seed")
        }
    }

    @Test
    fun `after a tunnel the estimate only lasts a minute more, and never beyond its cap`() {
        val session = DrivingSession(tunnel, emptyList())
        Sim.drive(listOf(0.0 to -500.0, 0.0 to -10.0), 25.0).forEach { session.process(it) }
        var t = 19_000L
        while (session.coast(t + 1_000) != null) t += 1_000
        // 3 km at 25 m/s: out of the tunnel 120 s after the last fix, or so.
        assertEquals(120.0 + 60.0, (t - 19_000) / 1000.0, 5.0)

        val endless = RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -3_000.0, 0.0 to 60_000.0, oneway = true, limit = 90).copy(tunnel = true)))
        val long = DrivingSession(endless, emptyList())
        Sim.drive(listOf(0.0 to -500.0, 0.0 to 0.0), 25.0).forEach { long.process(it) }
        t = 20_000L
        while (long.coast(t + 1_000) != null) t += 1_000
        assertEquals(DrivingSession.MAX_TUNNEL_MS / 1000.0, (t - 20_000) / 1000.0, 2.0)
    }

    @Test
    fun `slower than the estimate, a radar after the tunnel is still announced for real`() {
        // The car slows to 30 km/h in the tunnel; the estimate goes on at 70 and "passes" the radar outside.
        val radar = Radar("sortie", Sim.ll(0.0, 3_700.0), RadarType.FIXED, 70)
        for (seed in 1..8) {
            val session = DrivingSession(tunnel, listOf(radar))
            val before = Sim.drive(listOf(0.0 to -2_500.0, 0.0 to 0.0), 70 / 3.6, noiseM = 4.0, seed = seed)
            before.forEach { session.process(it) }
            val inside = (3_000 / (30 / 3.6)).toLong()
            val start = before.last().timeMs
            for (s in 3..inside) session.coast(start + s * 1_000)
            val real = Sim.drive(listOf(0.0 to 3_000.0, 0.0 to 5_000.0), 50 / 3.6, noiseM = 4.0, seed = seed + 20)
                .mapNotNull { session.process(it.copy(timeMs = start + (inside + 1) * 1_000 + it.timeMs)) }
            // Right where the car is, from the first fix.
            assertEquals(3_000.0, Sim.frame.toXY(real.first().position).y, 40.0, "graine $seed")
            val said = real.flatMap { it.events }.filterIsInstance<AlertEvent.Approach>()
            assertEquals(listOf("sortie"), said.map { it.radar.id }, "graine $seed")
            assertTrue(said.single().distanceM > 250, "graine $seed : ${said.single().distanceM}")
        }
    }

    @Test
    fun `a radar passed for real in a short tunnel is not announced again when the GPS returns`() {
        val radar = Radar("dedans", Sim.ll(0.0, 2_950.0), RadarType.FIXED, 70)
        for (seed in 1..8) for (factor in listOf(0.97, 1.0, 1.03)) {
            val session = DrivingSession(tunnel, listOf(radar))
            var t0 = 0L
            val events = Sim.drive(listOf(0.0 to -2_500.0, 0.0 to 5_000.0), 70 * factor / 3.6, noiseM = 4.0, seed = seed).flatMap { fix ->
                val y = Sim.frame.toXY(fix.position).y
                // The last speed the phone knew is a little wrong for the drive inside.
                if (y < 0) t0 = fix.timeMs
                (if (y in 0.0..3_000.0) session.coast(t0 + ((fix.timeMs - t0) / factor).toLong()) else session.process(fix))?.events.orEmpty()
            }
            assertEquals(1, events.count { it is AlertEvent.Approach }, "graine $seed, vitesse ×$factor")
        }
    }

    @Test
    fun `red light radar has no speed limit and never flashes for speed`() {
        val red = Radar("red", Sim.ll(0.0, 1_500.0), RadarType.RED_LIGHT, 50, directionDeg = 0.0)
        val snaps = DrivingSession.replay(Sim.drive(listOf(0.0 to 0.0, 0.0 to 2_500.0), 25.0), DrivingSession(road, listOf(red)))
        val events = snaps.flatMap { it.events }
        assertNull(events.filterIsInstance<AlertEvent.Approach>().single().limitKmh)
        assertEquals(false, events.filterIsInstance<AlertEvent.Passed>().single().wouldFlash)
        assertTrue(events.none { it is AlertEvent.Brake })
    }

    @Test
    fun `rain can start during the drive`() {
        val session = DrivingSession(RoadNetwork(listOf(Sim.seg(1, 1, 2, 0.0 to -100.0, 0.0 to 6_000.0, oneway = true, limit = 130))), emptyList())
        val fixes = Sim.drive(listOf(0.0 to 0.0, 0.0 to 2_000.0), 30.0)
        val before = fixes.take(20).mapNotNull(session::process).last()
        session.profile = DriverProfile(raining = true)
        val after = fixes.drop(20).mapNotNull(session::process).last()
        assertEquals(130, before.limitKmh)
        assertEquals(110, after.limitKmh)
    }

    @Test
    fun `flash announcement tells the points at stake`() {
        val radar = Radar("R", Sim.ll(0.0, 1_500.0), RadarType.FIXED, 90, directionDeg = 0.0)
        val passed = DrivingSession.replay(Sim.drive(listOf(0.0 to 0.0, 0.0 to 2_500.0), 120 / 3.6), DrivingSession(road, listOf(radar)))
            .flatMap { it.events }.filterIsInstance<AlertEvent.Passed>().single()
        assertTrue(passed.wouldFlash)
        assertEquals(2, passed.points) // 120 measured → 114 retained, 24 over 90
    }
}
