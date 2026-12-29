package zenith.ios

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import platform.posix.remove
import platform.posix.rename
import platform.zlib.gzclose
import platform.zlib.gzopen
import platform.zlib.gzread

/** Files read or written in one go, by path; nothing here throws. */
@OptIn(ExperimentalForeignApi::class)
internal object WholeFile {
    /** Null when it is missing, empty or cannot be read. */
    fun read(path: String): ByteArray? {
        val file = fopen(path, "rb") ?: return null
        try {
            if (fseek(file, 0, SEEK_END) != 0) return null
            val size = ftell(file)
            if (size !in 1..Int.MAX_VALUE.toLong() || fseek(file, 0, SEEK_SET) != 0) return null
            val bytes = ByteArray(size.toInt())
            val read = bytes.usePinned { fread(it.addressOf(0), 1.convert(), bytes.size.convert(), file) }
            return bytes.takeIf { read.toLong() == size }
        } finally {
            fclose(file)
        }
    }

    /** [bytes] at [path], which holds the whole of them or is left as it was. */
    fun write(path: String, bytes: ByteArray): Boolean {
        val aside = "$path.part"
        val file = fopen(aside, "wb") ?: return false
        val written = bytes.usePinned { fwrite(it.addressOf(0), 1.convert(), bytes.size.convert(), file) }
        val closed = fclose(file) == 0
        val done = closed && written.toLong() == bytes.size.toLong() && rename(aside, path) == 0
        if (!done) remove(aside)
        return done
    }

    /** The gzip file [from] written plain to [to]; false (nothing left there) when it is damaged or cut. */
    fun unzip(from: String, to: String): Boolean {
        val source = gzopen(from, "rb") ?: return false
        val target = fopen(to, "wb")
        if (target == null) {
            gzclose(source)
            return false
        }
        val block = ByteArray(64 * 1024)
        var whole = false
        var good = true
        block.usePinned { pinned ->
            while (good && !whole) {
                val n = gzread(source, pinned.addressOf(0), block.size.convert())
                when {
                    n < 0 -> good = false
                    n == 0 -> whole = true
                    else -> good = fwrite(pinned.addressOf(0), 1.convert(), n.convert(), target).toLong() == n.toLong()
                }
            }
        }
        // zlib says a cut file only when it is closed.
        val closed = gzclose(source) == 0
        val done = fclose(target) == 0 && good && whole && closed
        if (!done) remove(to)
        return done
    }
}
