package zenith.core

/**
 * Writes GPS traces as GPX 1.1 track points (speed and course optional). Reading and writing to a
 * java.io stream are JVM extensions (GpxJvm.kt): iOS only writes, through these strings.
 */
object Gpx {

    /** Start of a file; points then [FOOTER] follow. Lets a recorder append instead of rewriting. */
    fun header(name: String = "Zenith"): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"Zenith\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n" +
            "<trk><name>${escape(name)}</name><trkseg>\n"

    fun point(f: GpsFix): String = buildString {
        append("<trkpt lat=\"${f.position.lat}\" lon=\"${f.position.lon}\">")
        append("<time>${isoInstant(f.timeMs)}</time>")
        f.accuracyM?.let { append("<hdop>${it / 5.0}</hdop>") }
        f.speedMps?.let { append("<speed>$it</speed>") }
        f.bearingDeg?.let { append("<course>$it</course>") }
        append("</trkpt>\n")
    }

    /** A pause leaves a gap, never a straight line between the two positions. */
    const val SEGMENT = "</trkseg>\n<trkseg>\n"

    const val FOOTER = "</trkseg></trk>\n</gpx>\n"

    /**
     * UTC time as java.time.Instant.toString writes it ("2026-10-31T08:05:09Z", milliseconds only
     * when not zero): the same text on the JVM and on iOS.
     */
    fun isoInstant(epochMs: Long): String {
        val days = floorDiv(epochMs, 86_400_000L)
        val msOfDay = epochMs - days * 86_400_000L
        // Civil date from days since 1970-01-01 (H. Hinnant's algorithm).
        val z = days + 719_468
        val era = floorDiv(z, 146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = doy - (153 * mp + 2) / 5 + 1
        val month = if (mp < 10) mp + 3 else mp - 9
        val year = yoe + era * 400 + if (month <= 2) 1 else 0
        val s = msOfDay / 1000
        val ms = msOfDay % 1000
        return buildString {
            append(year.toString().padStart(4, '0')).append('-').append(two(month)).append('-').append(two(day))
            append('T').append(two(s / 3600)).append(':').append(two(s / 60 % 60)).append(':').append(two(s % 60))
            if (ms != 0L) append('.').append(ms.toString().padStart(3, '0'))
            append('Z')
        }
    }

    /**
     * Epoch milliseconds of an ISO-8601 instant: what [isoInstant] writes, or with a UTC offset as
     * the data pipeline dates its files ("2026-12-18T07:00:37+00:00"). No offset reads as UTC.
     * Null when the text is not such an instant.
     */
    fun epochMs(iso: String): Long? {
        val m = INSTANT.matchEntire(iso.trim()) ?: return null
        val (year, month, day, hour, minute) = m.groupValues.subList(1, 6).map { it.toLong() }
        val second = m.groupValues[6].toLong()
        if (month !in 1..12 || day !in 1..31 || hour > 23 || minute > 59 || second > 60) return null
        // Days since 1970-01-01 from a civil date (H. Hinnant's algorithm, the reverse of isoInstant).
        val y = if (month <= 2) year - 1 else year
        val era = floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
        val days = era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
        val ms = m.groupValues[7].padEnd(3, '0').take(3).toLong()
        val zone = m.groupValues[8]
        val offsetMin = if (zone.isEmpty() || zone.equals("Z", ignoreCase = true)) 0L else {
            val digits = zone.drop(1).replace(":", "")
            (digits.take(2).toLong() * 60 + digits.drop(2).toLong()) * if (zone[0] == '-') -1 else 1
        }
        return days * 86_400_000L + ((hour * 60 + minute - offsetMin) * 60 + second) * 1000 + ms
    }

    private val INSTANT = Regex("""(\d{4})-(\d{2})-(\d{2})[Tt ](\d{2}):(\d{2}):(\d{2})(?:[.,](\d{1,9}))?(Z|z|[+-]\d{2}:?\d{2})?""")

    private fun two(v: Long) = v.toString().padStart(2, '0')

    private fun floorDiv(a: Long, b: Long): Long {
        val q = a / b
        return if ((a % b != 0L) && ((a < 0) != (b < 0))) q - 1 else q
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
