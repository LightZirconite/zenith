package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoundNoteTest {
    @Test
    fun `too fast away from a radar says so`() {
        val plan = assertNotNull(Announcer.plan(AlertEvent.Overspeed(0, OverspeedLevel.WARN, 95, 80)))
        assertNotNull(plan.text)
        assertEquals(4_000L, SoundNote.SHOWN_MS)
        val note = assertNotNull(plan.note)
        assertEquals("Trop vite : limite 80", note.text)
        assertTrue(note.warn)
    }

    @Test
    fun `the position back and the rain`() {
        assertEquals("GPS retrouvé", SoundNote.of(GpsLossVoice.Say.BACK)?.text)
        // Its chip stays on screen for as long as it lasts.
        assertNull(SoundNote.of(GpsLossVoice.Say.LOST))
        assertEquals("Il pleut, les limites sont abaissées", SoundNote.rain(true).text)
    }

    /** Every sound of the demo is explained on screen at once: by a note, or by the island. */
    @Test
    fun `no sound of the demo is left unexplained`() {
        val demo = DemoDrive.load()
        val snaps = DrivingSession.replay(demo.fixes, DrivingSession(demo.network, demo.radars, zones = demo.zones))
        val notes = mutableListOf<String>()
        for (s in snaps) for (e in s.events) {
            val plan = Announcer.plan(e, inSection = s.section != null) ?: continue
            val passed = e is AlertEvent.Passed || e is AlertEvent.SectionEnded
            val state = Island.state(s.alerts.isNotEmpty(), false, s.section != null, if (passed) 0 else -1, s.hazard != null)
            assertTrue(plan.note != null || state != Island.State.NONE, "$e")
            plan.note?.let { notes += it.text }
        }
        assertTrue(notes.any { it.startsWith("Itinéraire de contrôle sur ") && it.endsWith(" km") }, "$notes")
        assertTrue(notes.any { it.startsWith("Fin du tronçon : ") }, "$notes")
    }
}
