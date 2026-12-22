package zenith.ios

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.SEEK_END
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.zlib.gzclose
import platform.zlib.gzopen
import platform.zlib.gzread
import zenith.core.CharSource
import zenith.core.TileStamp
import zenith.core.Utf8Blocks

/**
 * A gzip file of UTF-8 text read block by block (zlib), like Android's GZIPInputStream reader: a
 * road tile never sits whole in memory (Paris is 40 MB of text). Throws when the file cannot be
 * opened or is damaged; [close] it when done.
 */
@OptIn(ExperimentalForeignApi::class)
internal class GzipSource(path: String) : CharSource {
    private val file = gzopen(path, "rb") ?: throw IllegalArgumentException("cannot open $path")
    private val text = Utf8Blocks()
    private var ended = false

    override fun read(into: CharArray): Int {
        require(into.size >= text.bytes.size)
        while (!ended) {
            val n = text.bytes.usePinned { gzread(file, it.addressOf(text.kept), text.room.toUInt()) }
            if (n < 0) throw IllegalArgumentException("damaged gzip")
            if (n == 0) ended = true
            val chars = text.decode(n, into)
            if (chars > 0) return chars
        }
        if (text.kept > 0) throw IllegalArgumentException("cut UTF-8")
        return -1
    }

    fun close() {
        gzclose(file)
    }
}

/** Size and content CRC of a gzip file; null when it cannot be read. */
@OptIn(ExperimentalForeignApi::class)
internal fun gzipStamp(path: String): TileStamp? {
    val file = fopen(path, "rb") ?: return null
    try {
        val tail = ByteArray(TileStamp.TAIL_BYTES)
        if (fseek(file, -tail.size.convert<Long>(), SEEK_END) != 0) return null
        if (tail.usePinned { fread(it.addressOf(0), 1u, tail.size.convert(), file) } != tail.size.convert<ULong>()) return null
        return TileStamp.of(ftell(file).convert(), tail)
    } finally {
        fclose(file)
    }
}
