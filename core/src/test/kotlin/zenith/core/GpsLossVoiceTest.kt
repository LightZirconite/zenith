package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GpsLossVoiceTest {
    @Test
    fun `a short loss between buildings stays silent`() {
        val voice = GpsLossVoice()
        for (t in 0L..9_000L step 1_000L) assertNull(voice.step(lost = true, off = false, nowMs = t))
        assertNull(voice.step(lost = false, off = false, nowMs = 10_000L))
    }

    @Test
    fun `a loss that lasts is said once, then its end`() {
        val voice = GpsLossVoice()
        val heard = (0L..40_000L step 1_000L).mapNotNull { voice.step(lost = true, off = false, nowMs = it) }
        assertEquals(listOf(GpsLossVoice.Say.LOST), heard)
        assertEquals(GpsLossVoice.Say.BACK, voice.step(lost = false, off = false, nowMs = 41_000L))
        assertNull(voice.step(lost = false, off = false, nowMs = 42_000L))
    }

    @Test
    fun `a second loss soon after is not said again, nor its end`() {
        val voice = GpsLossVoice()
        (0L..20_000L step 1_000L).forEach { voice.step(lost = true, off = false, nowMs = it) }
        voice.step(lost = false, off = false, nowMs = 21_000L)
        val again = (30_000L..90_000L step 1_000L).mapNotNull { voice.step(lost = true, off = false, nowMs = it) }
        assertEquals(emptyList(), again)
        assertNull(voice.step(lost = false, off = false, nowMs = 91_000L))
        val later = (400_000L..420_000L step 1_000L).mapNotNull { voice.step(lost = true, off = false, nowMs = it) }
        assertEquals(listOf(GpsLossVoice.Say.LOST), later)
    }

    @Test
    fun `location turned off has its own words`() {
        val voice = GpsLossVoice()
        val heard = (0L..15_000L step 1_000L).mapNotNull { voice.step(lost = false, off = true, nowMs = it) }
        assertEquals(listOf(GpsLossVoice.Say.OFF), heard)
    }

    @Test
    fun `a signal never found is said, then found`() {
        val voice = GpsLossVoice()
        val heard = (0L..60_000L step 1_000L).mapNotNull { voice.step(lost = false, off = false, nowMs = it, never = true) }
        assertEquals(listOf(GpsLossVoice.Say.NEVER), heard)
        assertEquals(GpsLossVoice.Say.FOUND, voice.step(lost = false, off = false, nowMs = 61_000L))
        assertNull(voice.step(lost = false, off = false, nowMs = 62_000L))
    }
}
