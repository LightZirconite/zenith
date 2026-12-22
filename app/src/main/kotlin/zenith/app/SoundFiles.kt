package zenith.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import zenith.core.AlertTone
import zenith.core.Speech

/**
 * Zenith's own sounds, shipped in the app (`sounds/` at the root of the repository, the same files on
 * iPhone), as 16-bit samples at [RATE]: the alerts in stereo, the voice on one channel.
 */
object SoundFiles {
    const val RATE = 48_000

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
            runCatching { decode(context, "voice/$clip.ogg") }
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
        return out
    }

    /** An Opus recording to samples on one channel, at 48 kHz as Opus always is. */
    private fun decode(context: Context, asset: String): ShortArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            context.assets.openFd(asset).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            val format = extractor.getTrackFormat(0)
            extractor.selectTrack(0)
            codec = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
            codec.configure(format, null, null, 0)
            codec.start()
            var out = ShortArray(RATE * 3)
            var size = 0
            var channels = 1
            var fed = false
            val info = MediaCodec.BufferInfo()
            val deadline = System.nanoTime() + DECODE_MAX_NS
            while (true) {
                check(System.nanoTime() < deadline) { "decoder stuck" }
                if (!fed) {
                    val i = codec.dequeueInputBuffer(WAIT_US)
                    if (i >= 0) {
                        val n = extractor.readSampleData(checkNotNull(codec.getInputBuffer(i)), 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, WAIT_US)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                } else if (o >= 0) {
                    val pcm = checkNotNull(codec.getOutputBuffer(o)).apply {
                        position(info.offset)
                        limit(info.offset + info.size)
                    }.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val frames = pcm.remaining() / channels
                    if (size + frames > out.size) out = out.copyOf(maxOf(out.size * 2, size + frames))
                    for (f in 0 until frames) out[size++] = pcm.get(f * channels)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return out.copyOf(size)
                }
            }
        } finally {
            codec?.let { runCatching { it.release() } }
            extractor.release()
        }
    }

    private const val WAV_HEADER = 44
    private const val WAIT_US = 5_000L
    private const val DECODE_MAX_NS = 2_000_000_000L
}
