package zenith.core

import io.github.jaredmdobson.concentus.OpusDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Android reads the bundled voice without the device's Ogg extractor or Opus codec. Only the
 * format produced by scripts/voice.py: mono, 20 ms frames, each packet shorter than 255 bytes.
 * SpeechTest decodes every file so a change of format is caught before shipping.
 */
object VoiceClip {
    const val RATE = VoiceTone.RATE
    private const val FRAME = RATE / 50

    fun decode(ogg: ByteArray): ShortArray {
        val data = ByteBuffer.wrap(ogg).order(ByteOrder.LITTLE_ENDIAN)
        val decoder = OpusDecoder(RATE, 1)
        var page = 0
        var packets = 0
        var skip = 0
        var end = 0L
        var size = 0
        var pcm = ShortArray(RATE * 2)
        while (page < ogg.size) {
            require(data.getInt(page) == 0x5367674f) // OggS
            end = data.getLong(page + 6)
            val count = data.get(page + 26).toInt() and 255
            var body = page + 27 + count
            for (i in 0 until count) {
                val length = data.get(page + 27 + i).toInt() and 255
                require(length in 1..254 && body + length <= ogg.size)
                when (packets++) {
                    0 -> {
                        require(length == 19 && ogg.decodeToString(body, body + 8) == "OpusHead")
                        require(ogg[body + 9].toInt() == 1 && data.getShort(body + 16).toInt() == 0)
                        skip = data.getShort(body + 10).toInt() and 65535
                    }
                    1 -> require(ogg.decodeToString(body, body + 8) == "OpusTags")
                    else -> {
                        if (size + FRAME > pcm.size) pcm = pcm.copyOf(pcm.size * 2)
                        check(decoder.decode(ogg, body, length, pcm, size, FRAME, false) == FRAME)
                        size += FRAME
                    }
                }
                body += length
            }
            page = body
        }
        // The last granule excludes encoder padding. The first samples are the Opus pre-skip.
        require(end > skip && end <= size)
        return pcm.copyOfRange(skip, end.toInt())
    }
}
