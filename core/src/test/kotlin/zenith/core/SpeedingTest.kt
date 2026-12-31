package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** When "Limite X" is said: only when really too fast, on a sure limit, once the sign is well passed. */
class SpeedingTest {
    /** A road match every second, with the speed the driver actually sees. */
    private fun drive(
        net: RoadNetwork,
        speeds: List<Int>,
        engine: AlertEngine = AlertEngine(RadarIndex(emptyList())),
    ): List<AlertEvent> {
        var y = 0.0
        return speeds.flatMapIndexed { i, kmh ->
            val point = Sim.ll(0.0, y)
            val road = net.candidates(point, 2.0).minBy { it.distanceM }
            y += kmh / 3.6
            engine.step(KinematicState(i * 1000L, point, kmh / 3.6, 0.0), road, net, shownKmh = kmh).events
        }
    }

    private fun List<AlertEvent>.said() = filterIsInstance<AlertEvent.Overspeed>().filter { it.level == OverspeedLevel.WARN }

    @Test
    fun `a genuine return to the limit restores the original warning threshold`() {
        val speeds = List(8) { 87 } + List(11) { 80 } + listOf(86, 86)
        assertEquals(listOf(6_000L, 20_000L), drive(network(0.0 to 80), speeds).said().map { it.timeMs })
    }

    @Test
    fun `a first warning is not delayed by the extra time reserved for repeats`() {
        val net = network(0.0 to 80, 250.0 to 90)
        assertEquals(6_000L, drive(net, List(8) { 90 }).said().single().timeMs)
    }

    @Test
    fun `the next sign uses the driver profile and does not silence a radar`() {
        val net = network(0.0 to 80, 190.0 to 100)
        val engine = AlertEngine(RadarIndex(emptyList())) { if (it == 100) 90 else it }
        assertEquals(80, drive(net, List(7) { 96 }, engine).said().single().limitKmh)
        val radar = Radar("A", Sim.ll(0.0, 180.0), RadarType.FIXED, 80, directionDeg = 0.0)
        val events = drive(net, List(7) { 90 }, AlertEngine(RadarIndex(listOf(radar))))
        assertTrue(events.any { it is AlertEvent.Approach })
        assertTrue(events.any { it is AlertEvent.Brake })
    }

    @Test
    fun `small rises while still over the limit do not keep repeating the warning`() {
        val speeds = List(100) { if (it % 5 < 2) 85 else 87 } + listOf(90, 87, 90, 90)
        val warnings = drive(network(0.0 to 80), speeds).said()
        assertEquals(listOf(8_000L, 103_000L), warnings.map { it.timeMs })
    }

    @Test
    fun `a newly confirmed lower limit is not silenced by the previous warning`() {
        val warnings = drive(network(0.0 to 80, 320.0 to 50), List(25) { 90 }).said()
        assertEquals(listOf(80, 50), warnings.map { it.limitKmh })
    }

    @Test
    fun `only a reliable higher limit covering the speed can quiet an imminent repeat`() {
        // 90 m before the sign at the second fix back over the threshold.
        val speeds = List(37) { 90 } + listOf(84, 84, 90, 90)
        fun count(next: Int, source: LimitSource): Int {
            val net = network(0.0 to 80, 1087.0 to next)
            val roads = RoadNetwork(listOf(net.segments.first(), net.segments.last().copy(limitSource = source)))
            return drive(roads, speeds).said().size
        }
        assertEquals(1, count(90, LimitSource.EXPLICIT))
        assertEquals(1, count(90, LimitSource.IMPLICIT))
        assertEquals(2, count(90, LimitSource.AREA))
        assertEquals(2, count(90, LimitSource.INFERRED))
        assertEquals(2, count(85, LimitSource.EXPLICIT))
        assertEquals(2, count(70, LimitSource.EXPLICIT))
    }

    @Test
    fun `a radar announcing the same limit takes priority over a simultaneous speed reminder`() {
        val radar = Radar("A", Sim.ll(0.0, 850.0), RadarType.FIXED, 80, directionDeg = 0.0)
        val events = drive(network(0.0 to 80), List(10) { 90 }, AlertEngine(RadarIndex(listOf(radar))))
        assertTrue(events.any { it is AlertEvent.Approach && it.limitKmh == 80 })
        assertTrue(events.said().isEmpty())
    }

    /** Straight road north: [limits] as (start y, limit), each piece 1 m apart from the next node. */
    private fun network(vararg limits: Pair<Double, Int?>, source: LimitSource = LimitSource.EXPLICIT): RoadNetwork {
        val ends = limits.map { it.first } + 20_000.0
        return RoadNetwork(limits.mapIndexed { i, (y, limit) ->
            RoadSegment(
                i + 1L, i + 1L, i + 2L, listOf(Sim.ll(0.0, y), Sim.ll(0.0, ends[i + 1])), oneway = true,
                maxspeedForward = limit, limitSource = source,
            )
        })
    }

    /** Drives north at [kmh] (a function of the distance), 1 Hz; returns the speeds a warning was said at. */
    private fun warnings(network: RoadNetwork, seconds: Int, profile: DriverProfile = DriverProfile(), kmh: (Double) -> Double): List<Pair<Double, Int>> {
        val session = DrivingSession(network, emptyList(), profile)
        var y = 0.0
        val out = mutableListOf<Pair<Double, Int>>()
        repeat(seconds) { t ->
            val v = kmh(y) / 3.6
            val snap = session.process(GpsFix(t * 1_000L, Sim.ll(0.0, y), 4.0, v, 0.0))
            snap?.events?.filterIsInstance<AlertEvent.Overspeed>()?.filter { it.level == OverspeedLevel.WARN }
                ?.forEach { out += y to it.limitKmh }
            y += v
        }
        return out
    }

    @Test
    fun `a little over the limit is not said, past the radar margin it is`() {
        val net = network(0.0 to 80)
        assertTrue(warnings(net, 40) { 84.0 }.isEmpty())
        assertEquals(80, warnings(net, 40) { 88.0 }.single().second)
    }

    @Test
    fun `early warning says it from 3 kmh over`() {
        assertEquals(1, warnings(network(0.0 to 80), 40, DriverProfile(earlySpeeding = true)) { 84.0 }.size)
    }

    @Test
    fun `a lower limit is said only once the driver had time to slow down`() {
        // 90 then 50 from 1 000 m: the car slows from 90 to 50 over the 100 m after the sign.
        val net = network(0.0 to 90, 1_000.0 to 50)
        val slowing = warnings(net, 120) { y -> if (y < 1_000) 90.0 else maxOf(50.0, 90.0 - (y - 1_000) * 0.4) }
        assertTrue(slowing.isEmpty(), "said at $slowing")
        // Still at 90 well after the sign: said.
        assertEquals(50, warnings(net, 120) { 90.0 }.single().second)
    }

    @Test
    fun `speeding up at the end of a 30 zone is not said`() {
        val net = network(0.0 to 30, 400.0 to 50)
        val out = warnings(net, 80) { y -> if (y < 395) 30.0 else 50.0 }
        assertTrue(out.isEmpty(), "said at $out")
    }

    @Test
    fun `a limit inferred from the road class is never said`() {
        assertTrue(warnings(network(0.0 to 50, source = LimitSource.INFERRED), 40) { 70.0 }.isEmpty())
    }

    @Test
    fun `no limit shown for a road far off the fix (car park, private lane)`() {
        val session = DrivingSession(network(0.0 to 50), emptyList())
        val snaps = (0 until 10).mapNotNull { t -> session.process(GpsFix(t * 1_000L, Sim.ll(40.0, t * 8.0), 4.0, 8.0, 0.0)) }
        assertTrue(snaps.all { it.limitKmh == null })
        val near = DrivingSession(network(0.0 to 50), emptyList())
        val shown = (0 until 10).mapNotNull { t -> near.process(GpsFix(t * 1_000L, Sim.ll(8.0, t * 8.0), 4.0, 8.0, 0.0)) }
        assertEquals(50, shown.last().limitKmh)
    }
}
