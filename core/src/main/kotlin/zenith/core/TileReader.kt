package zenith.core

/** Characters read block by block: from a String, or from a java.io.Reader on Android (`reader::read`). */
fun interface CharSource {
    /** Fills [into] from its start; the number of chars read, -1 at the end. */
    fun read(into: CharArray): Int
}

/** A whole String as a [CharSource]. */
fun charSourceOf(text: String): CharSource {
    var at = 0
    return CharSource { into ->
        if (at >= text.length) return@CharSource -1
        val n = minOf(into.size, text.length - at)
        for (k in 0 until n) into[k] = text[at + k]
        at += n
        n
    }
}

/**
 * The points of a road segment in one flat array (lat, lon, lat, lon…). A city's tiles hold
 * millions of points: as LatLon objects they filled a 256 MB heap (Paris and its 8 neighbours:
 * 238 MB, Pixel 8 Pro out of memory), as doubles they take 16 bytes each.
 * [knownLengthM]: the length of the line when it was measured before ([TilePack]).
 */
class PointList(private val flat: DoubleArray, internal val knownLengthM: Double? = null) : AbstractList<LatLon>(), RandomAccess {
    /** Set only while loading a tile, before any road is shared. Never used for matching. */
    internal var straightForMap = false

    override val size: Int get() = flat.size / 2

    override fun get(index: Int): LatLon {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("index $index, size $size")
        return LatLon(flat[2 * index], flat[2 * index + 1])
    }
}

/**
 * Streaming reader of a road tile ({"v":1,"segments":[[id, from, to, oneway, fwd, bwd, src,
 * class, name, [lat, lon, ...]], ...]}): rows are built as they are read, with no JSON tree in
 * between (the tree of the Paris tile alone took hundreds of megabytes). Names and limits are
 * shared between the segments of a tile. After the segments, "hazards" (dangers of the road),
 * "patrols" ([segment id, slots]: when the private radar cars drive it, see [PatrolSlots]),
 * "junctions" ([segment id, kind, end]: what a driver meets at its end, see [RoadJunction]) and
 * "tunnels" (segment ids) are put on their segments. Throws [IllegalArgumentException] on malformed input.
 */
internal class TileReader(private val source: CharSource, private val classes: List<String>, private val sources: List<LimitSource>) {
    private val buf = CharArray(1 shl 16)
    private var pos = 0
    private var len = 0
    private val names = HashMap<String, String>()
    private val limits = arrayOfNulls<Int>(256)
    private var coords = DoubleArray(256)
    private val text = StringBuilder()

    /** A hazard row before it is put on its segment: [kind, segment id, lat, lon, direction]. */
    private class RawHazard(val kind: HazardKind, val segmentId: Long, val at: LatLon, val direction: Int)

    private val hazards = ArrayList<RawHazard>()
    private val patrols = HashMap<Long, Int>()
    private val junctions = HashMap<Long, MutableList<RoadJunction>>()
    private val tunnels = HashSet<Long>()

    fun read(): List<RoadSegment> {
        val out = ArrayList<RoadSegment>()
        var straight: String? = null
        expect('{')
        if (skipSpace() == '}'.code) return out.also { next() }
        while (true) {
            val key = string()
            expect(':')
            when (key) {
                "segments" -> rows(out)
                "mapStraight" -> if (skipSpace() == '"'.code) straight = string() else skipValue()
                "hazards" -> hazardRows()
                "patrols" -> patrolRows()
                "junctions" -> junctionRows()
                "tunnels" -> tunnelIds()
                else -> skipValue()
            }
            when (val c = nextNonSpace()) {
                ','.code -> continue
                '}'.code -> {
                    // A missing hint, or a skipped row, must never shift the flags to other roads.
                    straight?.takeIf { it.length == out.size && it.all { c -> c == '0' || c == '1' } }?.let { flags ->
                        for (i in flags.indices) if (flags[i] == '1') (out[i].points as PointList).straightForMap = true
                    }
                    return withHazards(withTunnels(withJunctions(withPatrols(out))))
                }
                else -> fail("',' or '}' expected, got ${c.toChar()}")
            }
        }
    }

    private fun hazardRows() {
        expect('[')
        if (skipSpace() == ']'.code) return Unit.also { next() }
        while (true) {
            expect('[')
            val kind = intOrNull()
            comma()
            val segment = long()
            comma()
            val lat = double()
            comma()
            val lon = double()
            val direction = if (skipSpace() == ','.code) { next(); intOrNull() ?: 0 } else 0
            expect(']')
            // A kind this version does not know (added later): skipped.
            kind?.let { HazardKind.entries.getOrNull(it) }?.let { hazards += RawHazard(it, segment, LatLon(lat, lon), direction) }
            when (val c = nextNonSpace()) {
                ','.code -> continue
                ']'.code -> return
                else -> fail("',' or ']' expected, got ${c.toChar()}")
            }
        }
    }

    private fun patrolRows() {
        expect('[')
        if (skipSpace() == ']'.code) return Unit.also { next() }
        while (true) {
            expect('[')
            val segment = long()
            comma()
            val slots = intOrNull() ?: 0
            // Columns a later version adds: skipped.
            while (skipSpace() == ','.code) {
                next()
                skipValue()
            }
            expect(']')
            if (slots != 0) patrols[segment] = slots
            when (val c = nextNonSpace()) {
                ','.code -> continue
                ']'.code -> return
                else -> fail("',' or ']' expected, got ${c.toChar()}")
            }
        }
    }

    /** [segment id, kind, end]: end 1 = at its last point (travelling forward), 2 = at its first (backward). */
    private fun junctionRows() {
        expect('[')
        if (skipSpace() == ']'.code) return Unit.also { next() }
        while (true) {
            expect('[')
            val segment = long()
            comma()
            val kind = intOrNull()?.let { JunctionKind.entries.getOrNull(it) }
            comma()
            val end = intOrNull()
            // Columns a later version adds: skipped.
            while (skipSpace() == ','.code) {
                next()
                skipValue()
            }
            expect(']')
            // A kind this version does not know (added later), or a bad end: skipped.
            if (kind != null && (end == 1 || end == 2)) junctions.getOrPut(segment) { ArrayList(2) } += RoadJunction(kind, end == 1)
            when (val c = nextNonSpace()) {
                ','.code -> continue
                ']'.code -> return
                else -> fail("',' or ']' expected, got ${c.toChar()}")
            }
        }
    }

    private fun tunnelIds() {
        expect('[')
        if (skipSpace() == ']'.code) return Unit.also { next() }
        while (true) {
            tunnels += long()
            when (val c = nextNonSpace()) {
                ','.code -> continue
                ']'.code -> return
                else -> fail("',' or ']' expected, got ${c.toChar()}")
            }
        }
    }

    private fun withTunnels(segments: MutableList<RoadSegment>): MutableList<RoadSegment> {
        if (tunnels.isEmpty()) return segments
        for (i in segments.indices) if (segments[i].id in tunnels) segments[i] = segments[i].copy(tunnel = true)
        return segments
    }

    private fun withJunctions(segments: MutableList<RoadSegment>): MutableList<RoadSegment> {
        if (junctions.isEmpty()) return segments
        for (i in segments.indices) junctions[segments[i].id]?.let { segments[i] = segments[i].copy(junctions = it) }
        return segments
    }

    private fun withPatrols(segments: MutableList<RoadSegment>): MutableList<RoadSegment> {
        if (patrols.isEmpty()) return segments
        for (i in segments.indices) patrols[segments[i].id]?.let { segments[i] = segments[i].copy(patrolSlots = it) }
        return segments
    }

    /** Puts each hazard on its segment, at the vertex it is (an OSM node of the road); 30 m off: dropped. */
    private fun withHazards(segments: MutableList<RoadSegment>): List<RoadSegment> {
        if (hazards.isEmpty()) return segments
        val byId = HashMap<Long, Int>(segments.size * 2)
        segments.forEachIndexed { i, s -> byId[s.id] = i }
        val found = HashMap<Int, MutableList<RoadHazard>>()
        for (h in hazards) {
            val i = byId[h.segmentId] ?: continue
            val s = segments[i]
            var along = 0.0
            var best = Double.MAX_VALUE
            var bestAlong = 0.0
            for (k in s.points.indices) {
                if (k > 0) along += Geo.distanceM(s.points[k - 1], s.points[k])
                val d = Geo.distanceM(s.points[k], h.at)
                if (d < best) {
                    best = d
                    bestAlong = along
                }
            }
            if (best > 30.0) continue
            found.getOrPut(i) { ArrayList() } += RoadHazard(h.kind, bestAlong * s.lengthM / along.coerceAtLeast(1e-9), h.direction)
        }
        for ((i, list) in found) segments[i] = segments[i].copy(hazards = list.sortedBy { it.offsetM })
        return segments
    }

    private fun rows(out: MutableList<RoadSegment>) {
        expect('[')
        if (skipSpace() == ']'.code) return Unit.also { next() }
        while (true) {
            row()?.let(out::add)
            when (val c = nextNonSpace()) {
                ','.code -> continue
                ']'.code -> return
                else -> fail("',' or ']' expected, got ${c.toChar()}")
            }
        }
    }

    /** One row; null when its points are not all numbers or fewer than two (skipped, as before). */
    private fun row(): RoadSegment? {
        expect('[')
        val id = long()
        comma()
        val from = long()
        comma()
        val to = long()
        comma()
        val oneway = intOrNull() == 1
        comma()
        val fwd = limit(intOrNull())
        comma()
        val bwd = limit(intOrNull())
        comma()
        val src = intOrNull()?.let { sources.getOrNull(it) } ?: LimitSource.INFERRED
        comma()
        val cls = intOrNull()?.let { classes.getOrNull(it) }
        comma()
        val name = if (skipSpace() == '"'.code) string().let { names.getOrPut(it) { it } } else null.also { skipValue() }
        comma()
        val n = points()
        expect(']')
        if (n < 4 || n % 2 != 0) return null
        return RoadSegment(id, from, to, PointList(coords.copyOf(n)), oneway, fwd, bwd, src, cls, name)
    }

    /** Reads the [lat, lon, ...] array into [coords]; its length, or -1 when a value is not a number. */
    private fun points(): Int {
        expect('[')
        var n = 0
        var bad = false
        if (skipSpace() == ']'.code) return 0.also { next() }
        while (true) {
            val c = skipSpace()
            if (c == '-'.code || c in '0'.code..'9'.code) {
                if (n == coords.size) coords = coords.copyOf(n * 2)
                coords[n++] = double()
            } else {
                bad = true
                skipValue()
            }
            when (val d = nextNonSpace()) {
                ','.code -> continue
                ']'.code -> return if (bad) -1 else n
                else -> fail("',' or ']' expected, got ${d.toChar()}")
            }
        }
    }

    /** The same boxed Int for every segment with that limit. */
    private fun limit(v: Int?): Int? {
        if (v == null || v < 0 || v >= limits.size) return v
        val shared: Int? = limits[v]
        if (shared != null) return shared
        limits[v] = v
        return limits[v]
    }

    private fun comma() = expect(',')

    // --- Lexing ---

    private fun peek(): Int {
        if (pos < len) return buf[pos].code
        len = source.read(buf)
        pos = 0
        return if (len <= 0) { len = 0; -1 } else buf[0].code
    }

    private fun next(): Int = peek().also { if (it >= 0) pos++ }

    private fun skipSpace(): Int {
        while (true) {
            val c = peek()
            if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) pos++ else return c
        }
    }

    private fun nextNonSpace(): Int = skipSpace().also { if (it >= 0) pos++ }

    private fun expect(ch: Char) {
        val c = nextNonSpace()
        if (c != ch.code) fail("'$ch' expected, got ${if (c < 0) "end" else c.toChar().toString()}")
    }

    private fun fail(message: String): Nothing = throw IllegalArgumentException("tile: $message")

    /** The raw text of a number, or of a literal (null, true, false). */
    private fun token(): String {
        text.setLength(0)
        skipSpace()
        while (true) {
            val c = peek()
            if (c < 0 || c == ','.code || c == ']'.code || c == '}'.code || c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) break
            text.append(c.toChar())
            pos++
        }
        if (text.isEmpty()) fail("value expected")
        return text.toString()
    }

    private fun long(): Long {
        skipSpace()
        var neg = false
        if (peek() == '-'.code) { neg = true; pos++ }
        var v = 0L
        var digits = 0
        while (true) {
            val c = peek()
            if (c !in '0'.code..'9'.code) break
            v = v * 10 + (c - '0'.code)
            digits++
            pos++
        }
        val c = peek()
        if (digits == 0 || digits > 18 || c == '.'.code || c == 'e'.code || c == 'E'.code) fail("integer expected")
        return if (neg) -v else v
    }

    /** An integer, or null for null (or any non-integer value, as the old reader did). */
    private fun intOrNull(): Int? {
        val c = skipSpace()
        if (c == '-'.code || c in '0'.code..'9'.code) {
            val t = token()
            return t.toIntOrNull()
        }
        skipValue()
        return null
    }

    /**
     * A number. Plain decimals ("48.084251", the tiles' coordinates) without a String: the digits
     * as one exact integer divided by an exact power of ten, which IEEE rounds the same as
     * toDouble. Anything else (exponent, many digits) through toDouble.
     */
    private fun double(): Double {
        skipSpace()
        text.setLength(0)
        var mantissa = 0L
        var digits = 0
        var decimals = 0
        var dot = false
        var simple = true
        while (true) {
            val c = peek()
            when {
                c in '0'.code..'9'.code -> {
                    mantissa = mantissa * 10 + (c - '0'.code)
                    if (mantissa != 0L) digits++
                    if (dot) decimals++
                    if (digits > 15) simple = false
                }
                c == '.'.code -> if (dot) simple = false else dot = true
                c == '-'.code -> if (text.isNotEmpty()) simple = false
                c == 'e'.code || c == 'E'.code || c == '+'.code -> simple = false
                else -> break
            }
            text.append(c.toChar())
            pos++
        }
        if (simple && text.isNotEmpty() && text.last() != '.' && decimals < POW10.size) {
            val v = mantissa.toDouble() / POW10[decimals]
            return if (text[0] == '-') -v else v
        }
        return text.toString().toDoubleOrNull() ?: fail("number expected")
    }

    private fun string(): String {
        expect('"')
        text.setLength(0)
        while (true) {
            val c = next()
            when {
                c < 0 -> fail("unterminated string")
                c == '"'.code -> return text.toString()
                c == '\\'.code -> when (val e = next()) {
                    '"'.code, '\\'.code, '/'.code -> text.append(e.toChar())
                    'b'.code -> text.append('\b')
                    'f'.code -> text.append('\u000C')
                    'n'.code -> text.append('\n')
                    'r'.code -> text.append('\r')
                    't'.code -> text.append('\t')
                    'u'.code -> {
                        var u = 0
                        repeat(4) {
                            val h = next()
                            val d = when (h) {
                                in '0'.code..'9'.code -> h - '0'.code
                                in 'a'.code..'f'.code -> h - 'a'.code + 10
                                in 'A'.code..'F'.code -> h - 'A'.code + 10
                                else -> fail("bad \\u escape")
                            }
                            u = u * 16 + d
                        }
                        text.append(u.toChar())
                    }
                    else -> fail("bad escape")
                }
                else -> text.append(c.toChar())
            }
        }
    }

    /** Skips any JSON value. */
    private fun skipValue() {
        when (skipSpace()) {
            '"'.code -> string()
            '['.code, '{'.code -> {
                var depth = 0
                while (true) {
                    when (val c = peek()) {
                        -1 -> fail("unterminated value")
                        '"'.code -> { string(); continue }
                        '['.code, '{'.code -> depth++
                        ']'.code, '}'.code -> depth--
                        else -> Unit
                    }
                    pos++
                    if (depth == 0) return
                }
            }
            else -> token()
        }
    }

    private companion object {
        val POW10 = DoubleArray(23).also { p -> var v = 1.0; for (i in p.indices) { p[i] = v; v *= 10 } }
    }
}
