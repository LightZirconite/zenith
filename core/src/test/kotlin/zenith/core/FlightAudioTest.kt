package zenith.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlightAudioTest {
    @Test fun allPlayersGetTheSameRateTimingAndWaves() {
        val samples = (0..7).map(FlightAudio::samples)
        assertEquals(44_100, FlightAudio.RATE)
        assertEquals(FlightAudio.ENGAGE_MS * FlightAudio.RATE / 1000, samples[0].size)
        assertEquals(FlightAudio.HUM_SAMPLES, samples[1].size)
        assertEquals(877, FlightAudio.JUMP_IMPACT_MS)
        assertTrue(samples[2].size > FlightAudio.JUMP_IMPACT_MS * FlightAudio.RATE / 1000)
        assertTrue(samples[3].size > FlightAudio.HOMECOMING_MS * FlightAudio.RATE / 1000)
        assertEquals(4, samples.drop(4).map { it.contentHashCode() }.distinct().size)
        for ((i, wave) in samples.withIndex()) {
            assertTrue(wave.any { it > 0 } && wave.any { it < 0 })
            assertContentEquals(wave, FlightAudio.samples(i))
        }
    }
}
