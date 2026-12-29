package zenith.app

import android.graphics.Bitmap
import android.graphics.Canvas as BitmapCanvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import zenith.core.StillPicture
import kotlin.math.max
import kotlin.math.roundToInt

/** How the still picture melts with the map under it: one painted for each, never one per frame. */
data class StillFade(
    /** From the left, else from the top. */
    val across: Boolean,
    /** The map's opacity, and the picture's own, along the fade: stops over the whole place. */
    val map: List<Pair<Float, Float>>,
    val own: List<Pair<Float, Float>>,
    /** Of the cover over the background, under a veil of that colour (top, middle, bottom). */
    val strength: Float,
    val veil: List<Float>,
    val dim: Float = 1f,
)

/**
 * The music behind the map where its video does not play ([Fluid]): the cover, soft, laid OVER the map
 * with the map's own fade painted in it ([StillPicture]), so nothing needs a mask any more. Painted off
 * the main thread; from one to the next (a track, an alert), a soft crossfade.
 */
@Composable
fun MusicStill(art: Bitmap?, fade: StillFade, modifier: Modifier = Modifier) {
    val background = zen.bg.toArgb()
    var place by remember { mutableStateOf(IntSize.Zero) }
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    var now by remember { mutableStateOf<ImageBitmap?>(null) }
    val change = remember { Animatable(1f) }
    LaunchedEffect(art, fade, background, place) {
        if (place.width <= 0 || place.height <= 0) return@LaunchedEffect
        val next = withContext(Dispatchers.Default) { runCatching { paint(art, fade, background, place) }.getOrNull() } ?: return@LaunchedEffect
        before = now
        now = next
        change.snapTo(0f)
        change.animateTo(1f, tween(StillPicture.CHANGE_MS, easing = FastOutSlowInEasing))
        before = null
    }
    Canvas(modifier.onSizeChanged { place = it }) {
        val k = change.value
        val to = IntSize(size.width.roundToInt(), size.height.roundToInt())
        // The one that leaves stays whole for the first half: the map never flashes between the two.
        before?.let { drawImage(it, dstSize = to, alpha = (2 * (1 - k)).coerceIn(0f, 1f), filterQuality = FilterQuality.Low) }
        now?.let { drawImage(it, dstSize = to, alpha = k, filterQuality = FilterQuality.Low) }
    }
}

private fun paint(art: Bitmap?, fade: StillFade, background: Int, place: IntSize): ImageBitmap {
    val (w, h) = StillPicture.size(place.width, place.height)
    val along = if (fade.across) w else h
    fun values(stops: List<Pair<Float, Float>>) = FloatArray(along) { stops.at(it / (along - 1f)) }
    // No cover: the background alone, and the map still melts into it.
    val cover = art?.let { runCatching { soft(it, w, h) }.getOrNull() } ?: IntArray(w * h) { background }
    val pixels = StillPicture.paint(cover, w, h, background, fade.across, values(fade.map), values(fade.own), fade.strength, fade.veil.toFloatArray(), fade.dim)
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** [art] cropped to [w] by [h] and made soft: down to a handful of pixels, then up again by halves, which rounds them off. */
private fun soft(art: Bitmap, w: Int, h: Int): IntArray {
    val source = if (art.config == Bitmap.Config.HARDWARE) art.copy(Bitmap.Config.ARGB_8888, false) else art
    val scale = max(w / source.width.toFloat(), h / source.height.toFloat())
    val cropW = w / scale
    val cropH = h / scale
    val left = (source.width - cropW) / 2
    val top = (source.height - cropH) / 2
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    var from = Rect(left.roundToInt(), top.roundToInt(), (left + cropW).roundToInt(), (top + cropH).roundToInt())
    var picture = source
    for (share in SOFT_STEPS) {
        val next = Bitmap.createBitmap(max(2, (w * share).roundToInt()), max(2, (h * share).roundToInt()), Bitmap.Config.ARGB_8888)
        BitmapCanvas(next).drawBitmap(picture, from, RectF(0f, 0f, next.width.toFloat(), next.height.toFloat()), paint)
        picture = next
        from = Rect(0, 0, next.width, next.height)
    }
    return IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
}

private val SOFT_STEPS = floatArrayOf(0.5f, 0.2f, 0.08f, 0.16f, 0.32f, 0.64f, 1f)
