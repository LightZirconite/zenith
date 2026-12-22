package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateReminderTest {
    @Test
    fun `each time it is put off, the window comes back sooner`() {
        val holds = (1..5).map { UpdateReminder.holdMs(it) }
        assertEquals(holds.sortedDescending(), holds)
        assertEquals(4 * 3_600_000L, holds[0])
        assertEquals(3_600_000L, holds[1])
        // Never at once: closing it must leave the time to press "Démarrer".
        assertTrue(holds.last() >= 10 * 60_000L)
    }

    @Test
    fun `it insists from the third time, and says so`() {
        assertFalse(UpdateReminder.firm(0))
        assertFalse(UpdateReminder.firm(1))
        assertTrue(UpdateReminder.firm(2))
        assertNull(UpdateReminder.nudge(1))
        assertTrue("2 fois" in assertNotNull(UpdateReminder.nudge(2)))
    }

    @Test
    fun `the button says when the window comes back`() {
        assertTrue("4 heures" in UpdateReminder.laterLabel(0))
        assertTrue("1 heure" in UpdateReminder.laterLabel(1))
        assertEquals("Continuer sans installer", UpdateReminder.laterLabel(2))
        assertEquals("Continuer sans installer", UpdateReminder.laterLabel(7))
    }
}
