package zenith.core

import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeechTest {
    private val recorded = File("../sounds/voice").list().orEmpty().map { it.removeSuffix(".ogg") }.toSet()

    /** Whatever [text] says, it is said whole: its parts put back together are the text. */
    private fun whole(text: String) {
        assertEquals(text.replace(" : ", ", "), Speech.parts(text).joinToString(", ").replace(" : ", ", "), text)
    }

    @Test
    fun `every part has its recording, and no recording is left over`() {
        val wanted = Speech.phrases.map(Speech::clip)
        assertEquals(wanted.size, wanted.toSet().size, "two parts share a name")
        assertEquals(emptySet(), wanted.toSet() - recorded, "missing: scripts/voice.py")
        assertEquals(emptySet(), recorded - wanted.toSet(), "left over")
    }

    @Test
    fun `every recording decodes to audible samples without the device codec`() {
        for (clip in recorded) {
            val pcm = VoiceClip.decode(File("../sounds/voice/$clip.ogg").readBytes())
            assertTrue(pcm.size > VoiceClip.RATE / 10 && pcm.any { it > 1000 || it < -1000 }, clip)
            val level = rms(pcm)
            VoiceTone.shape(pcm)
            assertTrue(pcm.all { abs(it.toInt()) <= 32766 }, clip)
            assertTrue(rms(pcm) / level in 0.95..1.001, clip)
        }
    }

    private fun rms(pcm: ShortArray, from: Int = 0, to: Int = pcm.size): Double {
        var sum = 0.0
        for (i in from until to) sum += pcm[i].toDouble() * pcm[i]
        return sqrt(sum / (to - from))
    }

    @Test
    fun `the s in soixante and ch in chaque soften while vowels stay clear`() {
        fun checkWord(clip: String, consonantMs: Int, vowelMs: Int) {
            val original = VoiceClip.decode(File("../sounds/voice/$clip.ogg").readBytes())
            val voice = original.copyOf()
            VoiceTone.shape(voice)
            fun changeDb(ms: Int): Double {
                val from = ms * VoiceClip.RATE / 1000
                val to = from + VoiceClip.RATE / 25
                return 20 * log10(rms(voice, from, to) / rms(original, from, to))
            }
            assertTrue(changeDb(consonantMs) in -9.0..-3.0, clip)
            assertTrue(abs(changeDb(vowelMs)) < 1.5, clip)
        }
        // The middle of Hugo's second "s" in "soixante" and the "ch" in "chaque".
        checkWord("limite-a-60", 760, 200)
        checkWord(Speech.clip(Speech.SAMPLE), 2780, 2600)
    }

    @Test
    fun `names of recordings`() {
        assertEquals(listOf("radar-fixe-dans-1-5-kilometre", "limite-a-80"), Speech.clips("Radar fixe dans 1,5 kilomètre, limité à 80"))
    }

    @Test
    fun `every alert is said whole`() {
        val limits = 5..130 step 5
        for (type in RadarType.entries) {
            for (m in 10..3_200 step 10) whole(Announcer.text(AlertEvent.Approach(0, radar(type), m.toDouble(), null))!!)
            for (l in limits) {
                whole(Announcer.text(AlertEvent.Approach(0, radar(type), 300.0, l))!!)
                whole(Announcer.text(AlertEvent.Brake(0, radar(type), 300.0, l))!!)
            }
        }
        for (kind in HazardKind.entries) for (m in 10..1_000 step 10) {
            val text = Announcer.text(AlertEvent.Hazard(0, kind, m.toDouble()))
            if (kind == HazardKind.TOLL_BOOTH) assertEquals(null, text) else whole(text!!)
        }
        for (v in 20..180) for (points in listOf(0, 1, 2, 3, 4, 6)) {
            whole(Announcer.text(AlertEvent.Passed(0, radar(RadarType.FIXED), v.toDouble(), 50, wouldFlash = true, points = points))!!)
        }
        for (v in 20..150) for (flash in listOf(true, false)) whole(Announcer.text(AlertEvent.SectionEnded(0, v.toDouble(), 90, flash))!!)
        for (l in limits) whole(Announcer.text(AlertEvent.Overspeed(0, OverspeedLevel.WARN, l + 9, l))!!)
        whole(Announcer.PATROL)
        for (e in GpsLossVoice.Say.entries) whole(e.text)
        for (b in listOf(true, false)) {
            whole(RainDetector.spoken(b))
            whole(UpdateReminder.spoken(b))
        }
        whole(Speech.SAMPLE)
    }

    @Test
    fun `sections and itineraries of the real data are said whole`() {
        val line = ControlZone("Z", listOf(LatLon(45.0, 5.0), LatLon(45.1, 5.0)))
        for (m in 300..120_000 step 70) {
            whole(Announcer.text(AlertEvent.ZoneEntered(0, line, m.toDouble()))!!)
            if (m > 40_000) continue
            whole(Announcer.text(AlertEvent.SectionStarted(0, radar(RadarType.SECTION_START), m.toDouble(), 90, resumed = false))!!)
        }
        whole(Announcer.text(AlertEvent.SectionStarted(0, radar(RadarType.SECTION_START), 900.0, 90, resumed = true))!!)
    }

    @Test
    fun `what was never recorded is left out, the rest is said`() {
        assertEquals(listOf("Radar fixe dans 300 mètres"), Speech.parts("Radar fixe dans 300 mètres, limité à 37"))
        assertEquals(listOf("Fin du tronçon", "c'est bon"), Speech.parts("Fin du tronçon, ta moyenne : 12, c'est bon"))
        assertTrue(Speech.parts("Bonjour").isEmpty())
    }

    private fun radar(type: RadarType) = Radar("R", LatLon(45.0, 5.0), type, 90)
}
