package zenith.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GpsLossTest {
    @Test
    fun `a short gap between two fixes is not a loss`() {
        assertFalse(GpsLoss.lost(1_200, coasting = false))
        assertFalse(GpsLoss.lost(GpsLoss.AFTER_MS - 1, coasting = false))
    }

    @Test
    fun `no fix for five seconds is a loss, unless the position is estimated`() {
        assertTrue(GpsLoss.lost(GpsLoss.AFTER_MS, coasting = false))
        assertFalse(GpsLoss.lost(40_000, coasting = true))
        // The tunnel estimate ran out (60 s): from then on the signal is lost.
        assertTrue(GpsLoss.lost(61_000, coasting = false))
    }
}
