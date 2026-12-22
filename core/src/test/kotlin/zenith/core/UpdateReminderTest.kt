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
    fun `two weeks behind, it is no longer a choice`() {
        val day = 24 * 3_600_000L
        val since = 1_000 * day
        assertFalse(UpdateReminder.late(0, since))
        assertFalse(UpdateReminder.late(since, since + 14 * day - 1))
        assertTrue(UpdateReminder.late(since, since + 14 * day))
        assertTrue("2 semaines" in assertNotNull(UpdateReminder.nudge(0, late = true)))
        // Android's own screen cancelled: home is free a moment, then the window is back.
        assertEquals(10 * 60_000L, UpdateReminder.holdMs(1, late = true))
    }

    @Test
    fun `on the road it is said once a day, on each drive when late`() {
        val hour = 3_600_000L
        val last = 1_000_000 * hour
        assertTrue(UpdateReminder.reminds(late = false, lastMs = 0, nowMs = last))
        assertFalse(UpdateReminder.reminds(late = false, lastMs = last, nowMs = last + 9 * hour))
        assertTrue(UpdateReminder.reminds(late = false, lastMs = last, nowMs = last + 24 * hour))
        assertTrue(UpdateReminder.reminds(late = true, lastMs = last, nowMs = last + 9 * hour))
        // A drive the phone cut and picked up again is not a new one.
        assertFalse(UpdateReminder.reminds(late = true, lastMs = last, nowMs = last + hour / 4))
        // The clock was set back: said, not lost for good.
        assertTrue(UpdateReminder.reminds(late = false, lastMs = last, nowMs = last - hour))
    }

    @Test
    fun `it never talks over a radar, nor before the car drives`() {
        assertTrue(UpdateReminder.calm(shownMs = 30_000, speedKmh = 50, alerting = false))
        assertFalse(UpdateReminder.calm(shownMs = 30_000, speedKmh = 50, alerting = true))
        assertFalse(UpdateReminder.calm(shownMs = 5_000, speedKmh = 50, alerting = false))
        assertFalse(UpdateReminder.calm(shownMs = 30_000, speedKmh = 0, alerting = false))
        assertFalse(UpdateReminder.calm(shownMs = 30_000, speedKmh = null, alerting = false))
        // Nothing to do at the wheel.
        assertTrue(listOf(true, false).all { "l'arrivée" in UpdateReminder.spoken(it) })
    }

    @Test
    fun `the button says when the window comes back`() {
        assertTrue("4 heures" in UpdateReminder.laterLabel(0))
        assertTrue("1 heure" in UpdateReminder.laterLabel(1))
        assertEquals("Continuer sans installer", UpdateReminder.laterLabel(2))
        assertEquals("Continuer sans installer", UpdateReminder.laterLabel(7))
    }
}
