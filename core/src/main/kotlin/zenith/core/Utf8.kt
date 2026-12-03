package zenith.core

/**
 * UTF-8 bytes to characters, block by block: a character cut by the end of a block waits for the
 * next one. For text read as it streams in (a gzip tile on iPhone), never held whole in memory.
 */
class Utf8Blocks(size: Int = 1 shl 15) {
    /** Where the next bytes go: [bytes] from [kept] on, [room] of them at most. */
    val bytes = ByteArray(size)

    /** Bytes of an unfinished character at the start of [bytes]. */
    var kept = 0
        private set

    val room: Int get() = bytes.size - kept

    /**
     * Decodes [bytes] after [added] new bytes were written from [kept] on, into [into] (as large as
     * [bytes] at least); the number of chars. The bytes of a cut character are kept for the next call.
     */
    fun decode(added: Int, into: CharArray): Int {
        val count = kept + added
        var i = 0
        var out = 0
        while (i < count) {
            val b = bytes[i].toInt() and 0xFF
            val size = when {
                b < 0x80 -> 1
                b < 0xE0 -> 2
                b < 0xF0 -> 3
                else -> 4
            }
            if (i + size > count) break
            var code = when (size) {
                1 -> b
                2 -> b and 0x1F
                3 -> b and 0x0F
                else -> b and 0x07
            }
            for (k in 1 until size) code = (code shl 6) or (bytes[i + k].toInt() and 0x3F)
            if (code >= 0x10000) {
                val c = code - 0x10000
                into[out++] = (0xD800 + (c shr 10)).toChar()
                into[out++] = (0xDC00 + (c and 0x3FF)).toChar()
            } else {
                into[out++] = code.toChar()
            }
            i += size
        }
        kept = count - i
        bytes.copyInto(bytes, 0, i, count)
        return out
    }
}
