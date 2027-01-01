package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IslandTest {
    @Test
    fun `the most urgent thing wins`() {
        assertEquals(Island.State.SLOW_DOWN, Island.state(alert = true, overLimit = true, section = true, passedAgoMs = 100))
        assertEquals(Island.State.APPROACH, Island.state(alert = true, overLimit = false, section = true, passedAgoMs = 100))
        assertEquals(Island.State.SECTION, Island.state(alert = false, overLimit = false, section = true, passedAgoMs = 100))
        assertEquals(Island.State.PASSED, Island.state(alert = false, overLimit = false, section = false, passedAgoMs = 100))
        assertEquals(Island.State.APPROACH, Island.state(alert = true, overLimit = false, section = true, passedAgoMs = 100, ignored = true))
        assertEquals(Island.State.IGNORED, Island.state(alert = false, overLimit = false, section = true, passedAgoMs = 100, hazard = true, ignored = true))
        assertEquals(Island.State.NONE, Island.state(alert = false, overLimit = false, section = false, passedAgoMs = Island.PASSED_MS))
        assertEquals(Island.State.NONE, Island.state(alert = false, overLimit = false, section = false, passedAgoMs = -1))
    }

    @Test
    fun `a sound is explained, after the radars`() {
        assertEquals(Island.State.NOTE, Island.state(alert = false, overLimit = false, section = true, passedAgoMs = 100, hazard = true, note = true))
        assertEquals(Island.State.APPROACH, Island.state(alert = true, overLimit = false, section = false, passedAgoMs = -1, note = true))
        assertEquals(Island.State.IGNORED, Island.state(alert = false, overLimit = false, section = false, passedAgoMs = -1, ignored = true, note = true))
    }

    @Test
    fun `approach progress and the words under Ralentis`() {
        assertEquals(0f, Island.progress(500.0, 500.0))
        assertEquals(0.5f, Island.progress(250.0, 500.0))
        assertEquals(1f, Island.progress(0.0, 500.0))
        assertEquals(0f, Island.progress(600.0, 500.0))
        assertEquals("18 km/h au-dessus", Island.overText(88, 70))
        assertNull(Island.overText(70, 70))
        assertNull(Island.overText(null, 70))
    }

    @Test
    fun `the island sits on the real hole of the camera`() {
        // A hole 28 wide in the middle of a 412 screen, its middle 26 down: known exactly, or from the edge.
        val drawn = Island.camera(192f, 12f, 220f, 40f, 412f)!!
        assertEquals(26f, drawn.centerY)
        assertEquals(36f, drawn.width)
        assertEquals(drawn, Island.camera(192f, 0f, 220f, 40f, 412f))
        // A drop as wide as it is high, from the edge: its own middle.
        assertEquals(15f, Island.camera(191f, 0f, 221f, 30f, 412f)!!.centerY)
        // A little off the middle: as much more room on both sides. In a corner, or a wide notch: none.
        assertEquals(56f, Island.camera(202f, 12f, 230f, 40f, 412f)!!.width)
        assertNull(Island.camera(20f, 12f, 48f, 40f, 412f))
        assertNull(Island.camera(106f, 0f, 306f, 30f, 412f))
    }

    @Test
    fun `the island at rest keeps the hole in its middle`() {
        assertEquals(37f, Island.restHeight(26f))
        assertEquals(7.5f, Island.top(26f))
        // Near the edge: lower, so still centred on the hole.
        assertEquals(32f, Island.restHeight(20f))
        assertEquals(4f, Island.top(20f))
        // Very near: never thinner than its words.
        assertEquals(30f, Island.restHeight(15f))
        assertEquals(4f, Island.top(15f))
    }

    @Test
    fun `the limit tick never sits at the end of the ring`() {
        for (limit in listOf(20, 30, 50, 70, 80, 90, 110, 130)) {
            val tick = Gauge.tick(limit)!!
            assertTrue(tick in 0.1f..0.81f, "limit $limit: $tick")
        }
        assertNull(Gauge.tick(null))
        assertEquals(0f, Gauge.fill(null, 70))
        assertEquals(1f, Gauge.fill(250, 130))
        assertEquals(0.5f, Gauge.fill(65, 50), 0.001f)
    }
}

class DaylightTest {
    private val paris = LatLon(48.857, 2.352)

    @Test
    fun `automatic appearance works without a fix across both local clock changes`() {
        val clock = ThemeClock()
        val now = 1_782_043_200_000L
        assertEquals(listOf(8, 9, 10, 11, 12, 13, 14, 15, 16, 17), (0..23).filterNot { clock.dark(now, it, false) })
        assertEquals((7..20).toList(), (0..23).filterNot { clock.dark(now, it, true) })
        assertTrue(clock.dark(now, 20, false))
        assertTrue(!clock.dark(now, 20, true))
    }

    @Test
    fun `a recent location uses the actual sun and expires without a new fix`() {
        val clock = ThemeClock()
        val midnightSun = 1_782_082_800_000L
        clock.locate(midnightSun, 69.65, 18.96)
        assertTrue(!clock.dark(midnightSun, 1, true))
        clock.locate(midnightSun + 1, Double.NaN, 0.0)
        assertTrue(!clock.dark(midnightSun + 1000, 0, false))
        assertTrue(clock.dark(midnightSun + 3_600_001, 2, true))
        val night = 1_797_811_200_000L
        clock.locate(night, paris.lat, paris.lon)
        assertTrue(clock.dark(night, 12, false)) // even when the phone is set to another time zone
        assertTrue(clock.dark(night - 2_000, 12, false))
        assertTrue(!clock.dark(night - 60_000, 12, false))
    }

    @Test
    fun `day and night in Paris`() {
        // 2026-06-21 12:00 UTC: high summer sun.
        assertTrue(Daylight.sunHeightDeg(paris, 1_782_043_200_000) > 60)
        // 2026-11-02 17:44 UTC (18:44 in Paris): dark.
        assertTrue(Daylight.isNight(paris, 1_793_641_440_000))
        // 2026-11-02 12:00 UTC: day, sun low (about 26°).
        val noon = Daylight.sunHeightDeg(paris, 1_793_620_800_000)
        assertTrue(noon in 22.0..30.0, "noon sun $noon")
        // 2026-12-21 00:00 UTC: deep night.
        assertTrue(Daylight.sunHeightDeg(paris, 1_797_811_200_000) < -50)
    }

    @Test
    fun `midnight sun and polar night`() {
        val tromso = LatLon(69.65, 18.96)
        // 2026-06-21 23:00 UTC: the sun stays up.
        assertTrue(!Daylight.isNight(tromso, 1_782_082_800_000))
        // 2026-12-21 22:00 UTC: night.
        assertTrue(Daylight.isNight(tromso, 1_797_890_400_000))
    }
}

class TripStatsTest {
    @Test
    fun `adds up a drive, leaves out jumps and standing noise`() {
        val t = TripStats()
        var p = LatLon(45.0, 5.0)
        // Standing still for a minute with GPS noise: nothing counted.
        for (i in 0 until 60) t.add(i * 1_000L, LatLon(45.0 + (i % 3) * 0.00002, 5.0), 0, 0)
        // Then 20 minutes at 72 km/h (20 m/s) going north.
        for (i in 0 until 1_200) {
            p = LatLon(p.lat + 20.0 / 111_195.0, p.lon)
            t.add(60_000L + i * 1_000L, p, if (i == 600) 92 else 72, if (i % 300 == 0) 1 else 0)
        }
        // A GPS jump of 5 km: left out.
        t.add(1_261_000, LatLon(p.lat + 0.045, p.lon), 72, 0)
        val s = t.summary()!!
        assertEquals(24_000.0, s.distanceM, 100.0)
        assertEquals(92, s.maxKmh)
        assertEquals(4, s.radarsPassed)
        assertEquals("24 km · 21 min", s.headline())
        assertEquals("4 radars passés · 92 km/h au plus", s.details())
    }

    @Test
    fun `too short a drive says nothing`() {
        val t = TripStats()
        t.add(0, LatLon(45.0, 5.0), 10, 0)
        t.add(10_000, LatLon(45.001, 5.0), 10, 0)
        assertNull(t.summary())
        assertNull(TripStats().summary())
    }

    @Test
    fun `short and long texts`() {
        assertEquals("3,4 km · 7 min", TripSummary(3_420.0, 7 * 60_000L, 50, 0).headline())
        assertEquals("aucun radar · 50 km/h au plus", TripSummary(3_420.0, 7 * 60_000L, 50, 0).details())
        assertEquals("1 radar passé · 50 km/h au plus", TripSummary(3_420.0, 7 * 60_000L, 50, 1).details())
        assertEquals("130 km · 1 h 05", TripSummary(130_000.0, 65 * 60_000L, 131, 2).headline())
    }
}
