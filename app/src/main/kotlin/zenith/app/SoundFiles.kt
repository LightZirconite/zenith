package zenith.app

import android.content.Context
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import zenith.core.AlertTone
import zenith.core.Speech
import zenith.core.VoiceClip
import zenith.core.VoiceTone

/**
 * Zenith's own sounds, shipped in the app (`sounds/` at the root of the repository, the same files on
 * iPhone), as 16-bit samples at [RATE]: the alerts in stereo, the voice on one channel.
 */
object SoundFiles {
    const val RATE = VoiceClip.RATE

    /** The samples of an alert, left and right in turn. */
    fun tone(context: Context, tone: AlertTone): ShortArray {
        val bytes = context.assets.open("tones/${tone.file}.wav").use { it.readBytes() }
        // Written by scripts/sounds.py: a plain 44-byte header, 24 kHz, stereo, 16 bits.
        val pcm = ByteBuffer.wrap(bytes, WAV_HEADER, bytes.size - WAV_HEADER).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val made = ShortArray(pcm.remaining()).also { pcm.get(it) }
        // Twice as many samples, each new one halfway: nothing above 6 kHz to lose.
        val out = ShortArray(made.size * 2)
        for (i in made.indices step 2) {
            for (side in 0..1) {
                val here = made[i + side]
                val next = made.getOrElse(i + 2 + side) { 0 }
                out[i * 2 + side] = here
                out[i * 2 + 2 + side] = ((here + next) / 2).toShort()
            }
        }
        return out
    }

    /** [text] as the voice says it, its recorded parts put together ([Speech]); null when nothing of it can be. */
    fun voice(context: Context, text: String): ShortArray? {
        val parts = Speech.clips(text).mapNotNull { clip ->
            runCatching { context.assets.open("voice/$clip.ogg").use { VoiceClip.decode(it.readBytes()) } }
                .onFailure { Log.w("Zenith", "voice $clip", it) }.getOrNull()?.takeIf { it.isNotEmpty() }
        }
        if (parts.isEmpty()) return null
        val gap = Speech.GAP_MS * RATE / 1000
        val out = ShortArray(parts.sumOf { it.size } + gap * (parts.size - 1))
        var at = 0
        for (p in parts) {
            p.copyInto(out, at)
            at += p.size + gap
        }
        VoiceTone.shape(out)
        return out
    }

    private const val WAV_HEADER = 44
}
