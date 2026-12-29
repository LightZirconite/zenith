package zenith.core

import kotlin.math.roundToInt

/**
 * The music behind the map where its video does not play ([Fluidity.movingVideo]): the cover, soft and
 * dim, painted once, small, with its own fade, then laid whole over the map. The eye sees what the
 * video's masks give; the phone draws one picture, instead of the map and the video each on a
 * layer of its own at every frame.
 */
object StillPicture {
    /** Its longer side, in pixels: nothing in it is sharper than this, once enlarged. */
    const val LONG_SIDE = 192

    /** From one picture to the next (another track, an alert), in milliseconds. */
    const val CHANGE_MS = 900

    /**
     * [cover]: a soft copy of it, [w] by [h] opaque ARGB pixels. Along the fade (down, or [across] from
     * the left; as many values as pixels that way), [map]: the opacity the map keeps there, and [own]:
     * the picture's. [strength] of the cover over the [background], under a veil of that colour, at
     * the top, in the middle and at the bottom ([veil]); [dim] at night. Returns ARGB pixels, not premultiplied.
     */
    fun paint(
        cover: IntArray, w: Int, h: Int, background: Int, across: Boolean,
        map: FloatArray, own: FloatArray, strength: Float, veil: FloatArray, dim: Float,
    ): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val v = if (h > 1) y / (h - 1f) else 0f
            val shade = if (v < 0.5f) mix(veil[0], veil[1], v * 2) else mix(veil[1], veil[2], v * 2 - 1)
            for (x in 0 until w) {
                val along = if (across) x else y
                val alpha = (255 * (1 - map[along])).roundToInt().coerceIn(0, 255)
                if (alpha == 0) continue
                val share = (strength * (1 - shade) * own[along] * dim).coerceIn(0f, 1f)
                val c = cover[y * w + x]
                var pixel = alpha shl 24
                for (shift in CHANNELS) {
                    val from = (background shr shift) and 0xFF
                    pixel = pixel or (mix(from.toFloat(), ((c shr shift) and 0xFF).toFloat(), share).roundToInt() shl shift)
                }
                out[y * w + x] = pixel
            }
        }
        return out
    }

    /** Its size for a place [width] by [height], the longer side [LONG_SIDE]. */
    fun size(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        return if (width >= height) LONG_SIDE to (LONG_SIDE * height / width).coerceAtLeast(2) else (LONG_SIDE * width / height).coerceAtLeast(2) to LONG_SIDE
    }

    private fun mix(from: Float, to: Float, k: Float) = from + (to - from) * k

    private val CHANNELS = intArrayOf(16, 8, 0)
}
