package zenith.core

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A road tile already read, kept on the phone beside its download and opened again in a fraction of
 * the time: the text of a tile (33 MB for Paris) takes a phone seconds, during which the alerts only
 * know the straight line ahead. Never published nor downloaded: each phone makes its own from the tile
 * it has just read, and makes it again whenever the tile, or what this version understands of it,
 * changes ([signature], [sourceBytes]).
 *
 * Whatever is not exactly the tile is refused, never guessed: coordinates finer than a micro-degree
 * are not packed ([encode] is null), a cut or damaged file is not opened ([decode] is null), and the
 * tile's text is read as before.
 */
object TilePack {
    /** The pack of the tile [fileName] (roads_97_4.json.gz → roads_97_4.pack). */
    fun fileName(tile: String): String = tile.substringBefore('.') + SUFFIX

    const val SUFFIX = ".pack"

    private const val MAGIC = 0x5A54_5031 // "ZTP1", the layout's version
    private const val MICRO = 1e6

    /** What this version understands of a tile: a kind added later makes the older packs void. */
    private val signature: Int =
        ((HazardKind.entries.size * 31 + JunctionKind.entries.size) * 31 + LimitSource.entries.size) * 31 + RoadTiles.CLASSES.size

    private const val ONEWAY = 1
    private const val TUNNEL = 2
    private const val HAZARDS = 4
    private const val PATROLS = 8
    private const val JUNCTIONS = 16
    private const val SOURCE_SHIFT = 5
    // Bits 5 and 6 hold the four limit sources. Existing packs have no drawing hints.
    private const val STRAIGHT_FOR_MAP = 1 shl 7

    /** [segments] packed; [sourceBytes]: the size of the tile's file they come from. Null when they would not come back the same. */
    fun encode(segments: List<RoadSegment>, sourceBytes: Long): ByteArray? {
        val out = Out(segments.size * 60 + 1024)
        out.int(MAGIC)
        out.int(signature)
        out.varint(sourceBytes)
        val names = LinkedHashMap<String, Int>()
        for (s in segments) s.name?.let { names.getOrPut(it) { names.size + 1 } }
        out.varint(names.size.toLong())
        for (name in names.keys) out.text(name)
        out.varint(segments.size.toLong())
        var id = 0L
        var node = 0L
        for (s in segments) {
            val roadClass = s.roadClass?.let { RoadTiles.CLASSES.indexOf(it) } ?: -1
            if (s.roadClass != null && roadClass < 0) return null
            out.signed(s.id - id)
            out.signed(s.fromNode - node)
            out.signed(s.toNode - s.fromNode)
            id = s.id
            node = s.toNode
            var flags = s.limitSource.ordinal shl SOURCE_SHIFT
            if (s.oneway) flags = flags or ONEWAY
            if (s.tunnel) flags = flags or TUNNEL
            if (s.hazards.isNotEmpty()) flags = flags or HAZARDS
            if (s.patrolSlots != 0) flags = flags or PATROLS
            if (s.junctions.isNotEmpty()) flags = flags or JUNCTIONS
            if ((s.points as? PointList)?.straightForMap == true) flags = flags or STRAIGHT_FOR_MAP
            out.varint(flags.toLong())
            out.varint((roadClass + 1).toLong())
            out.varint((s.name?.let(names::getValue) ?: 0).toLong())
            out.limit(s.maxspeedForward)
            out.limit(s.maxspeedBackward)
            out.double(s.lengthM)
            out.varint(s.points.size.toLong())
            var lat = 0L
            var lon = 0L
            for (p in s.points) {
                val y = micro(p.lat) ?: return null
                val x = micro(p.lon) ?: return null
                out.signed(y - lat)
                out.signed(x - lon)
                lat = y
                lon = x
            }
            if (s.hazards.isNotEmpty()) {
                out.varint(s.hazards.size.toLong())
                for (h in s.hazards) {
                    out.varint(h.kind.ordinal.toLong())
                    out.double(h.offsetM)
                    out.signed(h.direction.toLong())
                }
            }
            if (s.patrolSlots != 0) out.signed(s.patrolSlots.toLong())
            if (s.junctions.isNotEmpty()) {
                out.varint(s.junctions.size.toLong())
                for (j in s.junctions) out.varint((j.kind.ordinal * 2 + if (j.atEnd) 1 else 0).toLong())
            }
        }
        out.int(checksum(out.bytes, out.size))
        return out.bytes.copyOf(out.size)
    }

    /** The tile's segments, or null: not a pack of that very tile ([sourceBytes], the size of its file), of this version, or a damaged one. */
    fun decode(bytes: ByteArray, sourceBytes: Long): List<RoadSegment>? = try {
        read(bytes, sourceBytes)
    } catch (_: IndexOutOfBoundsException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun read(bytes: ByteArray, sourceBytes: Long): List<RoadSegment>? {
        if (bytes.size < 12) return null
        val input = In(bytes)
        if (input.int() != MAGIC || input.int() != signature || input.varint() != sourceBytes) return null
        val end = bytes.size - 4
        if (In(bytes, end).int() != checksum(bytes, end)) return null
        val names = Array(input.varint().toInt()) { input.text() }
        val limits = HashMap<Int, Int>()
        val count = input.varint().toInt()
        val out = ArrayList<RoadSegment>(count)
        var id = 0L
        var node = 0L
        repeat(count) {
            id += input.signed()
            val from = node + input.signed()
            val to = from + input.signed()
            node = to
            val flags = input.varint().toInt()
            val roadClass = input.varint().toInt()
            val name = input.varint().toInt()
            val forward = input.limit(limits)
            val backward = input.limit(limits)
            val lengthM = input.double()
            val points = DoubleArray(input.varint().toInt() * 2)
            var lat = 0L
            var lon = 0L
            var i = 0
            while (i < points.size) {
                lat += input.signed()
                lon += input.signed()
                points[i++] = lat / MICRO
                points[i++] = lon / MICRO
            }
            out += RoadSegment(
                id, from, to, PointList(points, lengthM).also { it.straightForMap = flags and STRAIGHT_FOR_MAP != 0 },
                oneway = flags and ONEWAY != 0,
                maxspeedForward = forward,
                maxspeedBackward = backward,
                limitSource = LimitSource.entries[(flags and STRAIGHT_FOR_MAP.inv()) shr SOURCE_SHIFT],
                roadClass = if (roadClass == 0) null else RoadTiles.CLASSES[roadClass - 1],
                name = if (name == 0) null else names[name - 1],
                hazards = if (flags and HAZARDS == 0) emptyList() else List(input.varint().toInt()) {
                    RoadHazard(HazardKind.entries[input.varint().toInt()], input.double(), input.signed().toInt())
                },
                patrolSlots = if (flags and PATROLS == 0) 0 else input.signed().toInt(),
                junctions = if (flags and JUNCTIONS == 0) emptyList() else List(input.varint().toInt()) {
                    val v = input.varint().toInt()
                    RoadJunction(JunctionKind.entries[v shr 1], v and 1 == 1)
                },
                tunnel = flags and TUNNEL != 0,
            )
        }
        return if (input.at == end) out else null
    }

    /** [deg] in whole micro-degrees; null when it is not exactly that. */
    private fun micro(deg: Double): Long? {
        if (!(abs(deg) <= 180.0)) return null
        val v = (deg * MICRO).roundToLong()
        return v.takeIf { it / MICRO == deg }
    }

    /** Adler-32: catches a file cut or damaged on the phone. */
    private fun checksum(bytes: ByteArray, size: Int): Int {
        var a = 1
        var b = 0
        var i = 0
        while (i < size) {
            // 3 800 bytes stay well within an Int before the remainder.
            val stop = minOf(i + 3_800, size)
            while (i < stop) {
                a += bytes[i++].toInt() and 0xFF
                b += a
            }
            a %= 65_521
            b %= 65_521
        }
        return (b shl 16) or a
    }

    private class Out(room: Int) {
        var bytes = ByteArray(room)
            private set
        var size = 0
            private set

        private fun byte(v: Int) {
            if (size == bytes.size) bytes = bytes.copyOf(size + size / 2 + 16)
            bytes[size++] = v.toByte()
        }

        fun int(v: Int) {
            for (shift in 24 downTo 0 step 8) byte(v ushr shift)
        }

        fun double(v: Double) {
            val bits = v.toRawBits()
            for (shift in 56 downTo 0 step 8) byte((bits ushr shift).toInt())
        }

        /** Seven bits a byte, the small numbers in one. */
        fun varint(v: Long) {
            var left = v
            while (left and 0x7FL.inv() != 0L) {
                byte((left.toInt() and 0x7F) or 0x80)
                left = left ushr 7
            }
            byte(left.toInt())
        }

        fun signed(v: Long) = varint((v shl 1) xor (v shr 63))

        /** 0: none. */
        fun limit(v: Int?) = varint(if (v == null) 0 else ((v.toLong() shl 1) xor (v.toLong() shr 63)) + 1)

        fun text(s: String) {
            val utf8 = s.encodeToByteArray()
            varint(utf8.size.toLong())
            for (b in utf8) byte(b.toInt())
        }
    }

    private class In(private val bytes: ByteArray, var at: Int = 0) {
        fun int(): Int {
            var v = 0
            repeat(4) { v = (v shl 8) or (bytes[at++].toInt() and 0xFF) }
            return v
        }

        fun double(): Double {
            var v = 0L
            repeat(8) { v = (v shl 8) or (bytes[at++].toLong() and 0xFF) }
            return Double.fromBits(v)
        }

        fun varint(): Long {
            var v = 0L
            var shift = 0
            while (true) {
                val b = bytes[at++].toInt()
                v = v or ((b and 0x7F).toLong() shl shift)
                if (b >= 0) return v
                shift += 7
                require(shift < 64) { "pack" }
            }
        }

        fun signed(): Long = varint().let { (it ushr 1) xor -(it and 1) }

        /** The same boxed Int for every segment with that limit ([shared]). */
        fun limit(shared: HashMap<Int, Int>): Int? {
            val v = varint()
            if (v == 0L) return null
            val limit = ((v - 1) ushr 1).toInt() xor -((v - 1) and 1).toInt()
            return shared.getOrPut(limit) { limit }
        }

        fun text(): String {
            val n = varint().toInt()
            require(n >= 0 && at + n <= bytes.size) { "pack" }
            return bytes.decodeToString(at, at + n).also { at += n }
        }
    }
}
