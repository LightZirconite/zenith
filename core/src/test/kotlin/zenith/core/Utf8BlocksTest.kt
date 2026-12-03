package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals

class Utf8BlocksTest {
    /** Decodes [bytes] handed over in pieces of [step] bytes. */
    private fun decode(bytes: ByteArray, step: Int): String {
        val blocks = Utf8Blocks(size = 8)
        val into = CharArray(8)
        val out = StringBuilder()
        var at = 0
        while (at < bytes.size) {
            val n = minOf(step, blocks.room, bytes.size - at)
            bytes.copyInto(blocks.bytes, blocks.kept, at, at + n)
            at += n
            out.append(into, 0, blocks.decode(n, into))
        }
        assertEquals(0, blocks.kept)
        return out.toString()
    }

    @Test
    fun `characters cut by a block end are read whole, whatever the block size`() {
        // One, two, three and four bytes a character (road names: accents, œ, €; an emoji as a surrogate pair).
        val text = "Rue de l'Église, Bœuf-sur-Yères 12 € → 😀 fin"
        val bytes = text.encodeToByteArray()
        for (step in 1..8) assertEquals(text, decode(bytes, step), "step $step")
    }
}
