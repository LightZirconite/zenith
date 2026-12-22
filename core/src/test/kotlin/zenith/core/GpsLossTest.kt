package zenith.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GpsLossTest {
    @Test
    fun `a few seconds without a fix say nothing`() {
        assertFalse(GpsLoss.lost(1_200, coasting = false, lastSpeedKmh = 80))
        assertFalse(GpsLoss.lost(8_000, coasting = false, lastSpeedKmh = 80))
        assertFalse(GpsLoss.lost(GpsLoss.MOVING_AFTER_MS - 1, coasting = false, lastSpeedKmh = 80))
    }

    @Test
    fun `a silence that lasts while moving is a loss, unless the position is estimated`() {
        assertTrue(GpsLoss.lost(GpsLoss.MOVING_AFTER_MS, coasting = false, lastSpeedKmh = 80))
        assertTrue(GpsLoss.lost(GpsLoss.MOVING_AFTER_MS, coasting = false, lastSpeedKmh = null))
        assertFalse(GpsLoss.lost(40_000, coasting = true, lastSpeedKmh = 80))
        // The tunnel estimate ran out: from then on the signal is lost.
        assertTrue(GpsLoss.lost(61_000, coasting = false, lastSpeedKmh = 80))
    }

    @Test
    fun `stopped indoors the fixes thin out without any loss for a minute`() {
        assertFalse(GpsLoss.lost(20_000, coasting = false, lastSpeedKmh = 0))
        assertFalse(GpsLoss.lost(GpsLoss.STILL_AFTER_MS - 1, coasting = false, lastSpeedKmh = 3))
        assertTrue(GpsLoss.lost(GpsLoss.STILL_AFTER_MS, coasting = false, lastSpeedKmh = 0))
    }

    @Test
    fun `stopped with a rough network position nothing is lost, moving it does not count`() {
        assertFalse(GpsLoss.lost(10 * 60_000L, coasting = false, lastSpeedKmh = 0, roughAgeMs = 4_000))
        assertTrue(GpsLoss.lost(10 * 60_000L, coasting = false, lastSpeedKmh = 0, roughAgeMs = GpsLoss.ROUGH_FRESH_MS))
        assertTrue(GpsLoss.lost(GpsLoss.MOVING_AFTER_MS, coasting = false, lastSpeedKmh = 70, roughAgeMs = 1_000))
    }

    @Test
    fun `a drive that never gets a fix says so after a minute`() {
        assertFalse(GpsLoss.never(GpsLoss.NEVER_AFTER_MS - 1))
        assertTrue(GpsLoss.never(GpsLoss.NEVER_AFTER_MS))
    }

    @Test
    fun `a position from Wi-Fi is no fix, a weak one from the satellites is`() {
        // CoreLocation's usual Wi-Fi and cell answers: no speed.
        assertTrue(GpsLoss.rough(65.0, speedKnown = false))
        assertTrue(GpsLoss.rough(35.0, speedKnown = false))
        assertTrue(GpsLoss.rough(1_414.0, speedKnown = true))
        // Stopped under open sky (the course is unknown, the speed is 0), a street between tall buildings.
        assertFalse(GpsLoss.rough(5.0, speedKnown = true))
        assertFalse(GpsLoss.rough(12.0, speedKnown = false))
        assertFalse(GpsLoss.rough(65.0, speedKnown = true))
    }
}
