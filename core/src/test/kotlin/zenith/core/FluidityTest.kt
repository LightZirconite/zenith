package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FluidityTest {
    private fun android(api: Int, mb: Long, lowRam: Boolean = false, rating: Int = 0) =
        Fluidity.ofAndroid(api, mb, lowRam, rating)

    @Test
    fun `a recent phone draws everything`() {
        assertEquals(Fluidity.FULL, android(36, 11_300, rating = 35))
        assertEquals(Fluidity.FULL, android(34, 5_600))
        // Left on Android 13, but a good phone.
        assertEquals(Fluidity.FULL, android(33, 7_400))
    }

    @Test
    fun `an ageing or a modest phone is lightened`() {
        assertEquals(Fluidity.LIGHT, android(31, 5_600))
        assertEquals(Fluidity.LIGHT, android(30, 7_400))
        // Sold recently, with 4 GB.
        assertEquals(Fluidity.LIGHT, android(35, 3_700))
        // An old version, yet rated fast by Google.
        assertEquals(Fluidity.FULL, android(31, 7_400, rating = 31))
    }

    @Test
    fun `the oldest and the smallest keep the essentials`() {
        // The author's car screen: Android 10, whatever memory it claims.
        assertEquals(Fluidity.MINIMAL, android(29, 5_700))
        assertEquals(Fluidity.MINIMAL, android(26, 3_700))
        // Recent and cheap: the version alone would have missed it.
        assertEquals(Fluidity.MINIMAL, android(35, 2_800))
        assertEquals(Fluidity.MINIMAL, android(34, 5_600, lowRam = true))
    }

    @Test
    fun `memory not known does not lower anything`() {
        assertEquals(Fluidity.FULL, android(35, 0))
    }

    @Test
    fun `iPhones by their name`() {
        assertEquals(Fluidity.LIGHT, Fluidity.ofIphone("iPhone12,1"))
        assertEquals(Fluidity.LIGHT, Fluidity.ofIphone("iPhone12,8"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("iPhone13,2"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("iPhone18,1"))
        assertEquals(Fluidity.LIGHT, Fluidity.ofIphone("iPad11,6"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("iPad8,9"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone("arm64"))
        assertEquals(Fluidity.FULL, Fluidity.ofIphone(""))
    }

    @Test
    fun `the driver's choice wins, else what was learned`() {
        val auto = Fluidity.Choice.AUTO
        fun seen(level: Fluidity?) = FluidMemory(seen = level)
        assertEquals(Fluidity.LIGHT, Fluidity.of(auto, Fluidity.LIGHT, seen(null)))
        assertEquals(Fluidity.MINIMAL, Fluidity.of(auto, Fluidity.LIGHT, seen(Fluidity.MINIMAL)))
        assertEquals(Fluidity.MINIMAL, Fluidity.of(auto, Fluidity.MINIMAL, seen(Fluidity.LIGHT)))
        assertEquals(Fluidity.FULL, Fluidity.of(Fluidity.Choice.FULL, Fluidity.MINIMAL, seen(Fluidity.MINIMAL)))
        assertEquals(auto, Fluidity.Choice.of(null))
        assertEquals(auto, Fluidity.Choice.of("GONE"))
        assertEquals(Fluidity.Choice.LIGHT, Fluidity.Choice.of("LIGHT"))
        assertEquals(Fluidity.ESSENTIAL, Fluidity.MINIMAL.lighter())
        assertEquals(Fluidity.ESSENTIAL, Fluidity.ESSENTIAL.lighter())
        assertEquals(Fluidity.MINIMAL, Fluidity.ESSENTIAL.richer())
        assertEquals(Fluidity.FULL, Fluidity.FULL.richer())
    }

    @Test
    fun `essential can be selected or learned without changing stored names or the initial device level`() {
        val device = android(29, 2_800)
        val choice = Fluidity.Choice.of("ESSENTIAL")
        val level = Fluidity.of(choice, Fluidity.FULL, FluidMemory())
        assertEquals("Essentiel", choice.label)
        assertEquals(Fluidity.ESSENTIAL, level)
        assertTrue(level.simpleMap)
        assertFalse(level.movingVideo || level.movingWeather || level.flight || level.idleMoves || level.blur || level.buildings)
        assertEquals(level, level.under(Strain.HOT))
        val twice = FluidMemory().struggled(device, now).struggled(device, now + 1)
        assertEquals(level, FluidMemory.of(twice.text()).level(device))
        assertEquals(device, twice.opened(device, now + 6 * day).level(device))
        assertEquals(device, Fluidity.of(Fluidity.Choice.MINIMAL, device, twice))
    }

    @Test
    fun `a lighter map never restarts the engine or draws faster at rest`() {
        val minimal = Fluidity.MINIMAL
        assertEquals(listOf(48L, 66L, 100L), (0..2).map { minimal.mapGapMs(it, false) })
        assertEquals(listOf(66L, 66L, 100L), (0..2).map { minimal.mapGapMs(it, true) })
        assertEquals(minimal, minimal.mapLevel(1))
        assertEquals(Fluidity.ESSENTIAL, minimal.mapLevel(2))
        for (base in listOf(Fluidity.FULL, Fluidity.LIGHT, Fluidity.ESSENTIAL)) {
            assertEquals(base, base.mapLevel(2))
            assertEquals(base.mapFrameMs, base.mapGapMs(2, false))
            assertEquals(maxOf(ScreenRest.MAP_FRAME_MS, base.mapFrameMs), base.mapGapMs(2, true))
        }
    }

    @Test
    fun `only sustained delays at the current pace change the map`() {
        val r = MapRelief()
        val n = MapRelief.WINDOW
        repeat(2 * n) { assertFalse(r.frame(100.0, isMap = true)) }
        repeat(n) { assertFalse(r.frame(115.0, isMap = true)) }
        repeat(n) { assertFalse(r.frame(35.0, isMap = false)) }
        assertEquals(0, r.stage)
        repeat(n - 1) { assertFalse(r.frame(115.0, isMap = true)) }
        assertTrue(r.frame(115.0, isMap = true))
        assertEquals(1, r.stage)
        // A map interval that was slow at 48 ms is now on time. Discard old screen samples too.
        repeat(2 * n) { assertFalse(r.frame(115.0, isMap = true)) }
        repeat(2 * n - 1) { assertFalse(r.frame(45.0, isMap = false)) }
        assertTrue(r.frame(45.0, isMap = false))
        repeat(4 * n) { assertFalse(r.frame(300.0, isMap = true)) }
        assertEquals(2, r.stage)
        assertEquals(0, MapRelief().stage)
    }

    @Test
    fun `a pause or a good window breaks the streak and a quarter late is allowed`() {
        val r = MapRelief()
        repeat(5) {
            repeat(MapRelief.WINDOW) { assertFalse(r.frame(180.0, true)) }
            assertFalse(r.frame(1_501.0, true))
            repeat(MapRelief.WINDOW) { assertFalse(r.frame(35.0, false)) }
            repeat(MapRelief.WINDOW) { assertFalse(r.frame(if (it % 4 == 0) 35.0 else 34.0, false)) }
        }
        assertEquals(0, r.stage)
    }

    @Test
    fun `heat and the battery saver lighten the scenery at once, whatever the level`() {
        assertEquals(Fluidity.FULL, Fluidity.FULL.under(Strain.NONE))
        assertEquals(Fluidity.LIGHT, Fluidity.FULL.under(Strain.WARM))
        assertEquals(Fluidity.MINIMAL, Fluidity.FULL.under(Strain.SAVING))
        assertEquals(Fluidity.MINIMAL, Fluidity.LIGHT.under(Strain.HOT))
        assertEquals(Fluidity.MINIMAL, Fluidity.MINIMAL.under(Strain.WARM))
        val auto = Fluidity.Choice.AUTO
        assertTrue(auto.explained(Fluidity.LIGHT, Strain.WARM).endsWith("un affichage allégé, parce que l'appareil chauffe"))
        assertTrue(auto.explained(Fluidity.FULL).endsWith("tout est affiché"))
    }

    @Test
    fun `the heat counts at once and is over after a while`() {
        val watch = StrainWatch()
        assertEquals(Strain.NONE, watch.update(Strain.NONE, saving = false, nowMs = 1_000))
        assertEquals(Strain.HOT, watch.update(Strain.HOT, saving = false, nowMs = 2_000))
        assertFalse(watch.cooling)
        assertEquals(Strain.HOT, watch.update(Strain.NONE, saving = false, nowMs = 10_000))
        assertTrue(watch.cooling)
        // Hot again meanwhile: the calm starts again.
        assertEquals(Strain.HOT, watch.update(Strain.HOT, saving = false, nowMs = 100_000))
        assertEquals(Strain.HOT, watch.update(Strain.WARM, saving = false, nowMs = 110_000))
        assertEquals(Strain.HOT, watch.update(Strain.WARM, saving = false, nowMs = 110_000 + StrainWatch.CALM_MS - 1))
        assertEquals(Strain.WARM, watch.update(Strain.WARM, saving = false, nowMs = 110_000 + StrainWatch.CALM_MS))
        assertFalse(watch.cooling)
        // The battery saver follows the driver's finger, both ways.
        assertEquals(Strain.SAVING, watch.update(Strain.WARM, saving = true, nowMs = 400_000))
        assertEquals(Strain.WARM, watch.update(Strain.WARM, saving = false, nowMs = 400_001))
    }

    @Test
    fun `the phone's own words for its heat`() {
        assertEquals(listOf(Strain.NONE, Strain.NONE, Strain.WARM, Strain.HOT, Strain.HOT), listOf(0, 1, 2, 3, 6).map(StrainWatch::ofAndroid))
        assertEquals(listOf(Strain.NONE, Strain.NONE, Strain.HOT, Strain.HOT), listOf(0, 1, 2, 3).map(StrainWatch::ofIphone))
    }

    private val day = TileCache.DAY_MS
    private val now = TileCache.CLOCK_FLOOR_MS + 100 * day

    @Test
    fun `lowered after two bad openings, not one`() {
        val once = FluidMemory().struggled(Fluidity.FULL, now)
        assertEquals(Fluidity.FULL, once.level(Fluidity.FULL))
        // A good opening in between: forgotten.
        assertEquals(FluidMemory(), once.keptUp(Fluidity.FULL, Fluidity.FULL, now + 1))
        val twice = once.struggled(Fluidity.FULL, now + 2)
        assertEquals(Fluidity.LIGHT, twice.level(Fluidity.FULL))
        assertEquals(Fluidity.MINIMAL, twice.struggled(Fluidity.LIGHT, now + 3).struggled(Fluidity.LIGHT, now + 4).level(Fluidity.FULL))
    }

    @Test
    fun `the level above is tried again after a few days, and kept if the device follows`() {
        val low = FluidMemory(seen = Fluidity.LIGHT, sinceMs = now)
        assertEquals(low, low.opened(Fluidity.FULL, now + 4 * day))
        val trying = low.opened(Fluidity.FULL, now + 5 * day)
        assertTrue(trying.trying)
        assertEquals(Fluidity.FULL, trying.level(Fluidity.FULL))
        // Still tried at the next openings, until something is known.
        assertEquals(trying, trying.opened(Fluidity.FULL, now + 6 * day))
        assertEquals(Fluidity.FULL, trying.keptUp(Fluidity.FULL, Fluidity.FULL, now + 6 * day).level(Fluidity.FULL))
        // One struggle is enough to go back, for twice as long.
        val back = trying.struggled(Fluidity.FULL, now + 6 * day)
        assertEquals(Fluidity.LIGHT, back.level(Fluidity.FULL))
        assertFalse(back.opened(Fluidity.FULL, now + 15 * day).trying)
        assertTrue(back.opened(Fluidity.FULL, now + 16 * day).trying)
        var last = back
        repeat(6) { last = last.copy(trying = true).struggled(Fluidity.FULL, now) }
        assertEquals(FluidMemory.LAST_WAIT_DAYS, last.waitDays)
    }

    @Test
    fun `up from the lightest one step at a time`() {
        val low = FluidMemory(seen = Fluidity.MINIMAL, sinceMs = now).opened(Fluidity.FULL, now + 5 * day)
        assertEquals(Fluidity.LIGHT, low.level(Fluidity.FULL))
        val kept = low.keptUp(Fluidity.LIGHT, Fluidity.FULL, now + 5 * day)
        assertEquals(FluidMemory(seen = Fluidity.LIGHT, sinceMs = now + 5 * day), kept)
        assertEquals(Fluidity.FULL, kept.opened(Fluidity.FULL, now + 10 * day).level(Fluidity.FULL))
    }

    @Test
    fun `a wrong clock tries nothing`() {
        val low = FluidMemory(seen = Fluidity.LIGHT, sinceMs = now)
        assertEquals(low, low.opened(Fluidity.FULL, 1_000))
        // Learned while the clock said 1970: counted from the first opening with the right one.
        val lost = low.copy(sinceMs = 1_000).opened(Fluidity.FULL, now)
        assertFalse(lost.trying)
        assertEquals(now, lost.sinceMs)
    }

    @Test
    fun `what was learned is written and read back`() {
        for (m in listOf(FluidMemory(), FluidMemory(Fluidity.MINIMAL, 1, now, 20, true))) assertEquals(m, FluidMemory.of(m.text()))
        assertEquals(FluidMemory(), FluidMemory.of(null))
        assertEquals(FluidMemory(), FluidMemory.of("LIGHT"))
        assertEquals(FluidMemory(), FluidMemory.of("LIGHT;x;0;5;0"))
    }

    private fun FrameWatch.window(lateShare: Double): Boolean {
        var said = false
        for (i in 0 until FrameWatch.WINDOW) if (frame(if (i < FrameWatch.WINDOW * lateShare) 60.0 else 9.0)) said = true
        return said
    }

    @Test
    fun `a phone that keeps up is told once and left alone`() {
        val watch = FrameWatch()
        repeat(FrameWatch.GOOD_WINDOWS - 1) { assertFalse(watch.window(0.05)) }
        assertTrue(watch.window(0.05))
        assertEquals(FrameWatch.Verdict.KEEPS_UP, watch.verdict)
        // A page opening now and then, a busy moment.
        repeat(20) {
            watch.window(0.6)
            repeat(4) { watch.window(0.02) }
        }
        assertEquals(FrameWatch.Verdict.KEEPS_UP, watch.verdict)
        assertEquals((FrameWatch.GOOD_WINDOWS + 100L) * FrameWatch.WINDOW, watch.shown)
        assertTrue(watch.late in 1 until watch.shown / 4)
    }

    @Test
    fun `a phone that never keeps up is told once`() {
        val watch = FrameWatch()
        repeat(FrameWatch.BAD_WINDOWS - 1) { assertFalse(watch.window(0.5)) }
        assertTrue(watch.window(0.5))
        assertEquals(FrameWatch.Verdict.STRUGGLES, watch.verdict)
        repeat(40) { assertFalse(watch.window(0.0)) }
        assertEquals(FrameWatch.Verdict.STRUGGLES, watch.verdict)
    }

    @Test
    fun `the map is late when its next two pictures should have come`() {
        val watch = FrameWatch(FrameWatch.mapLateMs(32))
        watch.frame(75.0)
        assertEquals(0, watch.late)
        watch.frame(85.0)
        assertEquals(1, watch.late)
    }
}
