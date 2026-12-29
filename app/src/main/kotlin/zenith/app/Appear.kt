package zenith.app

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.unveilIn
import androidx.compose.animation.veilOut
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import zenith.core.Moves

/** One of the app's springs ([Moves]) for Compose, started after [delayMs]. */
fun <T> Moves.Spring.spec(delayMs: Int = 0, threshold: T? = null): FiniteAnimationSpec<T> {
    val spring = spring(damping, stiffness, threshold)
    return if (delayMs > 0) After(delayMs, spring) else spring
}

/** How a thing arrives: it fades in as it grows into place. */
fun arriving(delayMs: Int = 0, from: Float = Moves.APPEAR_SCALE): EnterTransition =
    fadeIn(tween(Moves.FADE_IN_MS, delayMs)) + scaleIn(Moves.ARRIVE.spec(delayMs), initialScale = from)

/** How it leaves: quicker, barely smaller. */
fun leaving(to: Float = Moves.LEAVE_SCALE): ExitTransition =
    fadeOut(tween(Moves.FADE_OUT_MS)) + scaleOut(Moves.TOUCH.spec(), targetScale = to)

/** A word rolls over into the next one: the old goes up, the new comes from below. */
fun rolling(): ContentTransform = ContentTransform(
    slideInVertically(Moves.TOUCH.spec()) { it * 2 / 3 } + fadeIn(tween(Moves.FADE_IN_MS)),
    slideOutVertically(Moves.TOUCH.spec()) { -it * 2 / 3 } + fadeOut(tween(Moves.FADE_OUT_MS)),
    sizeTransform = SizeTransform(clip = false) { _, _ -> Moves.GLIDE.spec() },
)

/**
 * A page pushed over another, the iOS way: it comes in from the right, whole, its edge casting a soft
 * shadow ([pageEdge]), while the one under it slides a third to the left and darkens; [back], the
 * reverse, the page that leaves staying on top.
 */
@OptIn(ExperimentalAnimationApi::class)
private fun pushing(back: Boolean): ContentTransform = if (back) {
    ContentTransform(
        slideInHorizontally(Moves.GLIDE.spec(threshold = IntOffset.VisibilityThreshold)) { -it / 3 } + unveilIn(Moves.GLIDE.spec(), initialColor = UnderPage),
        slideOutHorizontally(Moves.GLIDE.spec(threshold = IntOffset.VisibilityThreshold)) { it },
        targetContentZIndex = -1f,
    )
} else {
    ContentTransform(
        slideInHorizontally(Moves.GLIDE.spec(threshold = IntOffset.VisibilityThreshold)) { it },
        slideOutHorizontally(Moves.GLIDE.spec(threshold = IntOffset.VisibilityThreshold)) { -it / 3 } + veilOut(Moves.GLIDE.spec(), targetColor = UnderPage),
    )
}

/**
 * Whole screens, one at a time. A deeper one ([depth]) is pushed over the one it opens from
 * ([pushing]); with a gesture phone (Android 14 and later) the back swipe holds the page under the
 * finger, and lets it come back if the driver changes their mind. Two screens of the same depth
 * give way to each other ([arriving], [leaving]). [backTo]: where the back gesture leads, null when
 * it is not for these screens; [onBack] goes there.
 */
@Composable
fun <T> PushedScreens(
    screen: T,
    depth: (T) -> Int,
    backTo: T?,
    onBack: () -> Unit,
    /** The back gesture leads somewhere, even to a null [backTo]. */
    canGoBack: Boolean = backTo != null,
    content: @Composable AnimatedVisibilityScope.(T) -> Unit,
) {
    val state = remember { SeekableTransitionState(screen) }
    val transition = rememberTransition(state, label = "screens")
    // How far the finger holds the page, null when it does not.
    var held by remember { mutableStateOf<Float?>(null) }
    val target by rememberUpdatedState(backTo)
    PredictiveBackHandler(enabled = canGoBack) { gesture ->
        try {
            gesture.collect { held = it.progress }
            held = null
            onBack()
        } catch (e: CancellationException) {
            held = null
            throw e
        }
    }
    val drag = held
    if (drag != null) {
        // The spring covers most of its way early: this share of its time keeps the page under the finger.
        @Suppress("UNCHECKED_CAST")
        LaunchedEffect(drag) { state.seekTo(drag * HELD_SHARE, target as T) }
    } else {
        LaunchedEffect(screen) {
            if (state.currentState != screen) {
                state.animateTo(screen)
            } else if (state.fraction > 0f) {
                // Let go too early: the page comes back to its place.
                animate(state.fraction, 0f, animationSpec = Moves.GLIDE.spec()) { value, _ -> launch { if (value > 0f) state.seekTo(value) } }
                state.snapTo(screen)
            }
        }
    }
    transition.AnimatedContent(
        transitionSpec = {
            val from = depth(initialState)
            val to = depth(targetState)
            if (from == to) arriving() togetherWith leaving() else pushing(back = to < from)
        },
    ) { shown ->
        Box(if (depth(shown) > 0) Modifier.pageEdge() else Modifier) { content(shown) }
    }
}

/** What darkens the page under a pushed one. */
private val UnderPage = Color.Black.copy(alpha = 0.35f)

/** The shadow a pushed page casts on the one under it, left of its edge: out of the screen once in place. */
private fun Modifier.pageEdge(): Modifier = drawBehind {
    val reach = 18.dp.toPx()
    drawRect(
        Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.28f), startX = -reach, endX = 0f),
        topLeft = Offset(-reach, 0f),
        size = Size(reach, size.height),
    )
}

/** [value] while [live], then the last one it had: what leaves the screen leaves as it was. */
@Composable
fun <T> heldWhile(live: Boolean, value: T): T {
    val last = remember { object { var value = value } }
    if (live) last.value = value
    return if (live) value else last.value
}

/**
 * The clock of the app's movements. When the phone is busy for a moment (a page drawn for the first
 * time), a movement waits instead of jumping to where it should have been: a page always slides in,
 * it never appears at once. A slow screen (20 images a second) keeps its true speed.
 */
class SteadyClock(private val frames: MonotonicFrameClock) : MonotonicFrameClock {
    private var seen = 0L
    private var now = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R = frames.withFrameNanos { t ->
        now = if (seen == 0L) t else now + (t - seen).coerceIn(0L, LONGEST_FRAME_NS)
        seen = t
        behindNs = t - now
        onFrame(now)
    }

    companion object {
        private const val LONGEST_FRAME_NS = 50_000_000L

        /**
         * How far this clock is behind the phone's (System.nanoTime), at the frame being drawn: what
         * follows a sound adds it back. Main thread.
         */
        var behindNs = 0L
            private set
    }
}

private const val HELD_SHARE = 0.4f

/**
 * Shows and hides its content the one way the app does it: it fades in and grows into place, and
 * leaves the same way, quicker. [room]: what is around makes way for it first (a banner in a column)
 * instead of jumping. [delayMs]: its turn on its screen ([Moves.turnMs]). [misty]: it also sharpens
 * out of a light [mist], for words and drawings laid straight on the screen.
 */
@Composable
fun Appear(
    visible: Boolean,
    modifier: Modifier = Modifier,
    delayMs: Int = 0,
    from: Float = Moves.APPEAR_SCALE,
    room: Boolean = false,
    misty: Boolean = false,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val enter = arriving(delayMs, from)
    val exit = leaving()
    AnimatedVisibility(
        visible,
        modifier,
        enter = if (room) enter + expandVertically(Moves.GLIDE.spec(delayMs), Alignment.Top, clip = false) else enter,
        exit = if (room) exit + shrinkVertically(Moves.GLIDE.spec(), Alignment.Top, clip = false) else exit,
    ) {
        Box(if (misty) mist(delayMs) else Modifier) { content() }
    }
}

/**
 * The mist words and small drawings sharpen out of as they arrive (Android 12 and later; before, or on
 * a device to spare ([Fluid]), the fade alone): sharp before they are whole, and never blurred again as they leave.
 */
@Composable
fun AnimatedVisibilityScope.mist(delayMs: Int = 0): Modifier {
    if (!Fluid.level.blur) return Modifier
    val blur by transition.animateFloat(
        { if (targetState == EnterExitState.Visible) tween(Moves.MIST_MS, delayMs) else snap() },
        label = "mist",
    ) { if (it == EnterExitState.PreEnter) Moves.MIST else 0f }
    return Modifier.graphicsLayer {
        renderEffect = if (blur > Moves.MIST_MIN) blur.dp.toPx().let { BlurEffect(it, it, TileMode.Decal) } else null
    }
}

/** [spec], begun [delayMs] later: Compose's springs know no delay. */
private class After<T>(private val delayMs: Int, private val spec: FiniteAnimationSpec<T>) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> =
        VectorizedAfter(delayMs * 1_000_000L, spec.vectorize(converter))

    // Compared at each recomposition: the same movement must not start over.
    override fun equals(other: Any?) = other is After<*> && other.delayMs == delayMs && other.spec == spec
    override fun hashCode() = 31 * delayMs + spec.hashCode()
}

private class VectorizedAfter<V : AnimationVector>(
    private val delayNanos: Long,
    private val spec: VectorizedFiniteAnimationSpec<V>,
) : VectorizedFiniteAnimationSpec<V> {
    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
        delayNanos + spec.getDurationNanos(initialValue, targetValue, initialVelocity)

    override fun getValueFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        if (playTimeNanos <= delayNanos) initialValue
        else spec.getValueFromNanos(playTimeNanos - delayNanos, initialValue, targetValue, initialVelocity)

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        spec.getVelocityFromNanos((playTimeNanos - delayNanos).coerceAtLeast(0), initialValue, targetValue, initialVelocity)
}
