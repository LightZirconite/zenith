package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartSoundTest {
    private val car = "Peugeot 208"

    private fun SoundRouter.auto(nowMs: Long, bluetooth: String?, playing: Boolean?) = pick(nowMs, SoundChoice.AUTO, bluetooth, playing)

    @Test
    fun `without Bluetooth the device decides, whatever the choice`() {
        for (c in SoundChoice.entries) assertEquals(SoundOutput.SYSTEM, SoundRouter().pick(0, c, null, true))
    }

    @Test
    fun `the alert follows the music, else the phone says it`() {
        val r = SoundRouter()
        assertEquals(SoundOutput.PHONE, r.auto(0, car, playing = false))
        assertEquals(SoundOutput.CAR, r.auto(1_000, car, playing = true))
        // Between two songs.
        assertEquals(SoundOutput.CAR, r.auto(4_000, car, playing = false))
        assertEquals(SoundOutput.PHONE, r.auto(30_000, car, playing = false))
    }

    @Test
    fun `an alert under way keeps its way out`() {
        val r = SoundRouter()
        assertEquals(SoundOutput.CAR, r.auto(0, car, playing = true))
        // The music held paused for a long series of beeps.
        for (t in 1_000L..60_000L step 1_000L) assertEquals(SoundOutput.CAR, r.auto(t, car, playing = null))
        val quiet = SoundRouter()
        assertEquals(SoundOutput.PHONE, quiet.auto(0, car, playing = false))
        assertEquals(SoundOutput.PHONE, quiet.auto(500, car, playing = null))
    }

    @Test
    fun `the car gone and back starts over`() {
        val r = SoundRouter()
        r.auto(0, car, playing = true)
        assertEquals(SoundOutput.SYSTEM, r.auto(1_000, null, playing = null))
        assertEquals(SoundOutput.PHONE, r.auto(60_000, car, playing = null))
    }

    @Test
    fun `the driver's choice wins`() {
        assertEquals(SoundOutput.CAR, SoundRouter().pick(0, SoundChoice.CAR, car, playing = false))
        assertEquals(SoundOutput.PHONE, SoundRouter().pick(0, SoundChoice.PHONE, car, playing = true))
    }

    @Test
    fun `headphones and helmets are on the ears`() {
        for (n in listOf("Galaxy Buds2 Pro", "AirPods de Léa", "Cardo PACKTALK", "SENA 50S", "WH-1000XM5")) {
            assertTrue(SoundRouter.worn(n), n)
            assertEquals(SoundOutput.CAR, SoundRouter().auto(0, n, playing = false))
        }
        for (n in listOf(car, "MY RENAULT", "VW BT 1234", "Audi MMI", "TOYOTA Touch", "CAR MULTIMEDIA", "Tesla Model 3")) assertFalse(SoundRouter.worn(n), n)
    }

    @Test
    fun `quieter in town, full on the motorway`() {
        val loud = 0.0
        assertEquals(0.0, SmartSound.beepDb(130, loud))
        assertEquals(0.0, SmartSound.beepDb(110, loud))
        assertEquals(-6.75, SmartSound.beepDb(50, loud), 1e-9)
        assertEquals(-9.0, SmartSound.beepDb(10, loud))
        assertEquals(0.0, SmartSound.beepDb(null, loud))
        assertEquals(-3.375, SmartSound.voiceDb(50, loud), 1e-9)
    }

    @Test
    fun `a phone set low is not turned down any more`() {
        // 60 %, the least at the start of a drive: 5 dB of room.
        assertEquals(-5.0, SmartSound.beepDb(30, Loudness.streamDb(0.6)), 1e-9)
        assertEquals(0.0, SmartSound.beepDb(30, Loudness.streamDb(0.3)))
    }

    @Test
    fun `gain never above 1`() {
        assertEquals(1f, SmartSound.gain(0.0))
        assertEquals(1f, SmartSound.gain(4.0))
        assertEquals(0.5f, SmartSound.gain(-6.0), 0.002f)
    }

    @Test
    fun `Bluetooth is woken before a sound, not between two`() {
        assertEquals(700, SmartSound.leadMs(60_000, playing = false))
        assertEquals(300, SmartSound.leadMs(60_000, playing = true))
        assertEquals(0, SmartSound.leadMs(400, playing = false))
    }
}
