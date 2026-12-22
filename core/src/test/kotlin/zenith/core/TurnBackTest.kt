package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** A radar already passed, met again: only when the car really comes back to it. */
class TurnBackTest {
    /** North along a two-way road to a roundabout at 1.5 km, where the car can turn round. */
    private val network = RoadNetwork(
        listOf(
            Sim.seg(1, 1, 3, 0.0 to -3_000.0, 0.0 to 1_500.0, limit = 80),
            Sim.seg(2, 3, 4, 0.0 to 1_500.0, 30.0 to 1_530.0, oneway = true, limit = 50),
            Sim.seg(3, 4, 5, 30.0 to 1_530.0, 0.0 to 1_560.0, -30.0 to 1_530.0, oneway = true, limit = 50),
            Sim.seg(4, 5, 3, -30.0 to 1_530.0, 0.0 to 1_500.0, oneway = true, limit = 50),
        ),
    )
    private val roundabout = listOf(0.0 to 1_500.0, 30.0 to 1_530.0, 0.0 to 1_560.0, -30.0 to 1_530.0, 0.0 to 1_500.0)

    private fun heard(net: RoadNetwork?, radars: List<Radar>, path: List<Pair<Double, Double>>, seed: Int, kmh: Double = 80.0) =
        DrivingSession.replay(Sim.drive(path, kmh / 3.6, noiseM = 4.0, seed = seed), DrivingSession(net, radars))
            .flatMap { it.events }.mapNotNull {
                when (it) {
                    is AlertEvent.Approach -> "vers ${it.radar.id}"
                    is AlertEvent.Passed -> "passé ${it.radar.id}"
                    else -> null
                }
            }

    @Test
    fun `turning round and coming back past a radar that measures both ways announces it again`() {
        val both = Radar("R", Sim.ll(0.0, 0.0), RadarType.FIXED, 80)
        val path = listOf(0.0 to -2_500.0) + roundabout + (0.0 to -2_500.0)
        for (net in listOf(network, null)) for (seed in 1..8) {
            assertEquals(listOf("vers R", "passé R", "vers R", "passé R"), heard(net, listOf(both), path, seed), "tuiles ${net != null}, graine $seed")
        }
    }

    @Test
    fun `its copy from another source stays silent on the way back too`() {
        val radars = listOf(Radar("R", Sim.ll(0.0, 0.0), RadarType.FIXED, 80), Radar("copie", Sim.ll(3.0, 90.0), RadarType.FIXED, 80))
        val path = listOf(0.0 to -2_500.0) + roundabout + (0.0 to -2_500.0)
        for (seed in 1..8) {
            val said = heard(network, radars, path, seed).filter { it.startsWith("vers") }
            assertEquals(2, said.size, "graine $seed : $said")
        }
    }

    @Test
    fun `a radar for one way only is announced each time the car comes that way`() {
        val oneWay = Radar("N", Sim.ll(0.0, 0.0), RadarType.FIXED, 80, directionDeg = 0.0)
        // North past it, round, back south past it (measured the other way: silent), round again, north again.
        val south = listOf(0.0 to -1_200.0, -30.0 to -1_230.0, 0.0 to -1_260.0, 30.0 to -1_230.0, 0.0 to -1_200.0)
        val path = listOf(0.0 to -2_500.0) + roundabout + south + (0.0 to 1_400.0)
        for (seed in 1..8) {
            assertEquals(listOf("vers N", "passé N", "vers N", "passé N"), heard(null, listOf(oneWay), path, seed), "graine $seed")
        }
    }

    @Test
    fun `a hairpin after a radar does not bring it back`() {
        // The road climbs back south, 60 m beside itself: the car heads the other way, the radar is behind by road.
        val bend = listOf(0.0 to 400.0, 20.0 to 430.0, 40.0 to 430.0, 60.0 to 400.0)
        val road = RoadNetwork(listOf(Sim.seg(1, 1, 2, *(listOf(0.0 to -3_000.0) + bend + (60.0 to -2_000.0)).toTypedArray(), limit = 80)))
        val radar = Radar("R", Sim.ll(0.0, 0.0), RadarType.FIXED, 80)
        for (seed in 1..8) {
            assertEquals(listOf("vers R", "passé R"), heard(road, listOf(radar), listOf(0.0 to -2_500.0) + bend + (60.0 to -1_500.0), seed, 50.0), "graine $seed")
        }
    }
}
