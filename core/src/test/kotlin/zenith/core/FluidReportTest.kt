package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FluidReportTest {
    private val facts = FluidFacts(
        choice = Fluidity.Choice.AUTO, device = Fluidity.FULL, base = Fluidity.FULL, now = Fluidity.FULL, strain = Strain.NONE,
        memory = FluidMemory(), readMs = 45, readPacked = true, usedMb = 142, drive = null,
    )

    private fun FluidFacts.line(title: String) = FluidReport.lines(this).firstOrNull { it.title == title }?.value

    @Test
    fun `says what is drawn and why`() {
        assertEquals("Complet, d'après l'appareil", facts.line("Affichage"))
        assertNull(facts.line("En ce moment"))
        assertEquals("45 ms, copie prête à lire", facts.line("Ouverture des routes"))
        assertEquals("1,3 s, première lecture", facts.copy(readMs = 1_310, readPacked = false).line("Ouverture des routes"))
        val hot = facts.copy(now = Fluidity.MINIMAL, strain = Strain.HOT)
        assertEquals("Minimal, parce que l'appareil est très chaud", hot.line("En ce moment"))
        val seen = FluidMemory(seen = Fluidity.LIGHT, sinceMs = 1)
        assertEquals("Allégé, parce que l'écran ne suivait pas", facts.copy(base = Fluidity.LIGHT, now = Fluidity.LIGHT, memory = seen).line("Affichage"))
        assertTrue(facts.copy(memory = seen.copy(trying = true)).line("Affichage")!!.startsWith("Complet, à l'essai"))
        assertEquals("Minimal, choisi dans les réglages", facts.copy(choice = Fluidity.Choice.MINIMAL, base = Fluidity.MINIMAL, now = Fluidity.MINIMAL).line("Affichage"))
        assertEquals("Simple, dessinée par Zenith", facts.copy(base = Fluidity.MINIMAL, now = Fluidity.MINIMAL).line("Carte"))
        val relieved = facts.copy(base = Fluidity.MINIMAL, now = Fluidity.ESSENTIAL)
        assertEquals("Essentiel, parce que l'écran ne suivait pas", relieved.line("En ce moment"))
        assertTrue(relieved.line("Carte")!!.contains("10 images"))
        val chosen = relieved.copy(base = Fluidity.ESSENTIAL, choice = Fluidity.Choice.ESSENTIAL)
        assertEquals("Essentiel, choisi dans les réglages", chosen.line("Affichage"))
        assertNull(chosen.line("En ce moment"))
        assertEquals("Pas encore mesurée", facts.line("Dernière conduite"))
    }

    @Test
    fun `the last drive in plain words`() {
        val drive = DriveFigures(durationMs = 72 * 60_000L, shown = 20_000, late = 900, mapShown = 9_000, mapLate = 20, spent = 9.0, unpluggedMs = 45 * 60_000L, strainedMs = 0)
        val f = facts.copy(drive = drive)
        assertEquals("1 h 12", f.line("Dernière conduite"))
        assertEquals("5 %", f.line("Images en retard"))
        assertEquals("Moins de 1 %", f.line("Images de la carte en retard"))
        assertEquals("Environ 12 % par heure", f.line("Batterie"))
        assertTrue(f.line("Décors allégés")!!.startsWith("Jamais"))
        val short = facts.copy(drive = drive.copy(shown = 10, late = 9, mapShown = 0, mapLate = 0, unpluggedMs = 60_000, strainedMs = 5 * 60_000L))
        assertTrue(short.line("Images en retard")!!.startsWith("Pas mesuré"))
        assertNull(short.line("Images de la carte en retard"))
        assertTrue(short.line("Batterie")!!.startsWith("Pas mesurée"))
        assertTrue(short.line("Décors allégés")!!.startsWith("Pendant 5 min"))
        val text = FluidReport.text("Zenith 1.0", "Pixel 8, Android 16", FluidReport.lines(f))
        assertTrue(text.startsWith("Relevé de fluidité, Zenith 1.0\nPixel 8, Android 16\nAffichage : Complet"), text)
        assertFalse(text.contains("null"))
    }

    @Test
    fun `battery and heat added up over a drive`() {
        val meter = DriveMeter(startMs = 1_000)
        meter.battery(80.0, charging = false, nowMs = 1_000)
        meter.battery(78.0, charging = false, nowMs = 601_000)
        // Plugged in for a while: not counted.
        meter.battery(78.0, charging = true, nowMs = 901_000)
        meter.battery(90.0, charging = false, nowMs = 1_501_000)
        meter.battery(89.0, charging = false, nowMs = 1_801_000)
        meter.strain(Strain.NONE, 1_000)
        meter.strain(Strain.HOT, 100_000)
        meter.strain(Strain.WARM, 160_000)
        meter.strain(Strain.NONE, 220_000)
        val watch = FrameWatch().apply { frame(10.0); frame(50.0) }
        val f = meter.figures(1_801_000, screen = watch, map = null)
        assertEquals(DriveFigures(1_800_000, 2, 1, 0, 0, spent = 3.0, unpluggedMs = 1_200_000, strainedMs = 120_000), f)
        assertEquals(f, DriveFigures.of(f.text()))
        assertNull(DriveFigures.of(null))
        assertNull(DriveFigures.of("1;2;3"))
        assertNull(DriveFigures.of("1;2;3;4;5;6;7;x"))
    }
}
