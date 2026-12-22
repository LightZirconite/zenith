package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals

class SpeedRulesTest {
    @Test
    fun `fixed radar margin is 5 kmh below 100 and 5 percent above`() {
        assertEquals(85.0, SpeedRules.retainedSpeed(90.0))
        assertEquals(94.0, SpeedRules.retainedSpeed(99.0))
        assertEquals(95.0, SpeedRules.retainedSpeed(100.0))
        assertEquals(133.0, SpeedRules.retainedSpeed(140.0))
    }

    @Test
    fun `flash threshold is the first speed whose retained speed exceeds the limit`() {
        assertEquals(36, SpeedRules.flashThresholdKmh(30))
        assertEquals(56, SpeedRules.flashThresholdKmh(50))
        assertEquals(86, SpeedRules.flashThresholdKmh(80))
        assertEquals(96, SpeedRules.flashThresholdKmh(90))
        assertEquals(107, SpeedRules.flashThresholdKmh(100))
        assertEquals(117, SpeedRules.flashThresholdKmh(110))
        assertEquals(138, SpeedRules.flashThresholdKmh(130))
    }

    @Test
    fun `moving radar margin is 10 kmh below 100 and 10 percent above`() {
        assertEquals(80.0, SpeedRules.retainedSpeed(90.0, movingRadar = true))
        assertEquals(126.0, SpeedRules.retainedSpeed(140.0, movingRadar = true))
    }

    @Test
    fun `points scale`() {
        // Under 5 km/h over: the fine only, since 2024.
        assertEquals(listOf(0, 0, 0, 1, 1), listOf(0.0, 1.0, 4.0, 5.0, 19.0).map(SpeedRules::pointsLost))
        assertEquals(2, SpeedRules.pointsLost(20.0))
        assertEquals(3, SpeedRules.pointsLost(35.0))
        assertEquals(4, SpeedRules.pointsLost(49.0))
        assertEquals(6, SpeedRules.pointsLost(50.0))
    }

    @Test
    fun `rain and probationary limits`() {
        assertEquals(listOf(110, 100, 80, 80, 50), listOf(130, 110, 90, 80, 50).map(SpeedRules::rainLimit))
        assertEquals(listOf(110, 100, 80, 80, 50), listOf(130, 110, 90, 80, 50).map(SpeedRules::probationaryLimit))
        assertEquals(130, SpeedRules.effectiveLimit(130, raining = false, probationary = false))
        assertEquals(110, SpeedRules.effectiveLimit(130, raining = true, probationary = true))
        assertEquals(50, SpeedRules.effectiveLimit(50, raining = true, probationary = true))
    }

    @Test
    fun `a radar's sign follows the rain and the licence like the alerts`() {
        val fixed = Radar("a", LatLon(0.0, 0.0), RadarType.FIXED, 130)
        assertEquals(130, SpeedRules.radarLimit(fixed, raining = false, probationary = false))
        assertEquals(110, SpeedRules.radarLimit(fixed, raining = true, probationary = false))
        assertEquals(110, SpeedRules.radarLimit(fixed.copy(limitKmh = 130), raining = false, probationary = true))
        assertEquals(80, SpeedRules.radarLimit(fixed.copy(limitKmh = 90), raining = true, probationary = false))
        assertEquals(50, SpeedRules.radarLimit(fixed.copy(limitKmh = 50), raining = true, probationary = false))
        assertEquals(null, SpeedRules.radarLimit(fixed.copy(type = RadarType.RED_LIGHT, limitKmh = 50), raining = true, probationary = false))
    }
}
