package zenith.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch
import zenith.core.Moves

/** Light under the finger on a white (or black) prominent surface: it darkens a little ([Palette.press] on glass). */
val PressShade = Color.Black.copy(alpha = 0.1f)
val PressLight = Color.White.copy(alpha = 0.2f)

/**
 * A glass surface of [shape]: clipped, translucent fill lit from above, a rim catching the light,
 * in the colours of the appearance ([zen]); [color] replaces the fill.
 */
@Composable
fun Modifier.glass(shape: Shape, color: Color? = null): Modifier {
    val p = zen
    return clip(shape).background(color ?: p.glass).background(p.sheen).border(0.75.dp, p.rim, shape)
}

/** A band of light crossing the surface once as it appears, like glass catching the sun. After the clip. */
@Composable
fun Modifier.sheen(): Modifier {
    val pass = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pass.animateTo(1f, tween(1_100, delayMillis = 150, easing = FastOutSlowInEasing)) }
    return drawWithContent {
        drawContent()
        val k = pass.value
        if (k <= 0f || k >= 1f) return@drawWithContent
        val x = size.width * (-0.4f + 1.8f * k)
        val band = size.width * 0.3f
        drawRect(
            Brush.linearGradient(
                0f to Color.Transparent,
                0.5f to Color.White.copy(alpha = 0.2f),
                1f to Color.Transparent,
                start = Offset(x - band, 0f),
                end = Offset(x + band, size.height),
            ),
        )
    }
}

/** Arrives in its turn with the rest of its screen ([Moves.turnMs]): rises a little and fades in. */
@Composable
fun Modifier.cascade(index: Int): Modifier {
    val k = remember { Animatable(0f) }
    LaunchedEffect(Unit) { k.animateTo(1f, Moves.GLIDE.spec(Moves.turnMs(index))) }
    return graphicsLayer {
        alpha = k.value
        translationY = (1f - k.value) * 20.dp.toPx()
    }
}

/**
 * A full page the iOS way over the sky of home: a large [title] that shrinks into the bar as the
 * page scrolls, [leading] in the bar (a back button), [bottom] pinned under the scrolling [content].
 */
@Composable
fun LargeTitlePage(
    title: String,
    leading: @Composable () -> Unit = {},
    bottom: @Composable () -> Unit = {},
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val collapseAtPx = with(LocalDensity.current) { 56.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        SpaceBackdrop(Modifier.fillMaxSize())
        // Tablet or car screen: a readable column in the middle rather than rows across the whole width.
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxHeight().widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth()
                .safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            // Once the large title has gone into the bar, the back button follows it there.
            val collapsed by remember { derivedStateOf { scroll.value > collapseAtPx / 2 } }
            val text = zen.text
            Box(Modifier.fillMaxWidth().height(44.dp)) {
                androidx.compose.animation.AnimatedVisibility(
                    collapsed,
                    Modifier.align(Alignment.CenterStart),
                    enter = arriving(),
                    exit = leaving(),
                ) { leading() }
                Text(
                    title,
                    color = text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center).graphicsLayer {
                        val k = collapse(scroll)
                        alpha = k
                        translationY = (1f - k) * 10.dp.toPx()
                    },
                )
            }
            Column(
                Modifier.weight(1f).scrollEdge(scroll).verticalScroll(scroll),
            ) {
                Spacer(Modifier.height(4.dp))
                // The back button beside the large title ("‹ Réglages"), as the author asked.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.graphicsLayer {
                        val k = collapse(scroll)
                        alpha = 1f - k
                        val s = 1f - 0.12f * k
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    },
                ) {
                    leading()
                    Spacer(Modifier.width(12.dp))
                    Text(title, color = text, fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                content()
            }
            bottom()
        }
    }
}

/** The rows soften as they pass under the title, as iOS's scroll edge does; at the top, nothing to soften. */
fun Modifier.scrollEdge(scroll: ScrollState): Modifier =
    // A layer apart costs a second drawing of the page: only once there is an edge to soften.
    graphicsLayer { compositingStrategy = if (collapse(scroll) > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            val k = collapse(scroll)
            if (k > 0f) {
                drawRect(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 1f - k), 1f to Color.Black, endY = 28.dp.toPx()),
                    blendMode = BlendMode.DstIn,
                )
            }
        }

/** Widest a page or the drive screen's column grows on a tablet or a car screen. */
val PAGE_MAX_WIDTH = 640.dp

/** From this width a menu and its page stand side by side (the settings), the menu [COLUMNS_MENU_WIDTH] wide. */
val COLUMNS_MIN_WIDTH = 840.dp
val COLUMNS_MENU_WIDTH = 392.dp

/** Lower than this (a phone lying down), the menu is only [COLUMNS_MENU_LOW_WIDTH] wide and the margins are thin. */
val COLUMNS_LOW_HEIGHT = 560.dp
val COLUMNS_MENU_LOW_WIDTH = 340.dp

/** Folds the status bar (time, battery) away while [hidden]; a swipe from the top shows it a moment. */
@Composable
fun ImmersiveBars(hidden: Boolean) {
    val view = LocalView.current
    DisposableEffect(hidden) {
        val bars = view.context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view) }
        if (hidden) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            bars?.show(WindowInsetsCompat.Type.statusBars())
        }
        onDispose { bars?.show(WindowInsetsCompat.Type.statusBars()) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** How far the large title has gone into the bar: 0 at the top of the page, 1 after 56 dp of scroll. */
private fun Density.collapse(scroll: ScrollState): Float =
    (scroll.value / 56.dp.toPx()).coerceIn(0f, 1f)

/**
 * Clickable the liquid-glass way, instead of the Material ripple: under the finger the surface
 * swells toward it ([lift]; below 1 it sinks, for big rows) and lights up from the touch point
 * ([glow], within [shape]); let go, it springs back with a little bounce. Each press has its
 * [sound] and a light tick of the phone's touch feedback ([UiSound]); a long press opens.
 * Put it before the surface's own clip and background so the whole surface moves.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tap(
    enabled: Boolean = true,
    shape: Shape = RectangleShape,
    sound: UiSound.Kind? = UiSound.Kind.TAP,
    lift: Float = 1.05f,
    glow: Color = zen.press,
    interaction: MutableInteractionSource? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val view = LocalView.current
    return combinedClickable(
        interactionSource = interaction,
        indication = LiquidPress(shape, lift, glow),
        enabled = enabled,
        // The sound comes once the action has worked ([UiSound.attempt]): a missing app, a screen
        // Android refused, stays silent with a short "no" under the finger.
        onLongClick = onLongClick?.let { long ->
            {
                if (UiSound.attempt(long)) UiSound.play(UiSound.Kind.OPEN, view, long = true) else UiSound.refused(view)
            }
        },
        // The long press's buzz comes from UiSound, with its sound: not twice.
        hapticFeedbackEnabled = false,
        onClick = {
            if (UiSound.attempt(onClick)) sound?.let { UiSound.play(it, view) } else UiSound.refused(view)
        },
    )
}

/**
 * Fades the content out along its height: [stops] are (height fraction, opacity), 1 whole, 0 gone.
 * A mask on its own layer, not a dark band: what lies beneath shows through, as in a crossfade.
 */
fun Modifier.verticalFade(stops: List<Pair<Float, Float>>): Modifier = verticalFade { stops }

/** The same, moving: [stops] are read while drawing, so an animation redraws the mask alone, not the screen. */
fun Modifier.verticalFade(stops: () -> List<Pair<Float, Float>>): Modifier = fadeMask { Brush.verticalGradient(*stops().shades(Color.Black)) }

/** Same as [verticalFade], across the width: [stops] are (width fraction, opacity). */
fun Modifier.horizontalFade(stops: () -> List<Pair<Float, Float>>): Modifier = fadeMask { Brush.horizontalGradient(*stops().shades(Color.Black)) }

/**
 * [horizontalFade] for what lies on a plain [background]: the background drawn over the content
 * instead of a mask. Same picture, without the layer apart that a mask needs.
 */
fun Modifier.horizontalCover(background: Color, stops: List<Pair<Float, Float>>): Modifier = drawWithCache {
    val cover = Brush.horizontalGradient(*stops.map { (x, a) -> x to 1f - a }.shades(background))
    onDrawWithContent {
        drawContent()
        drawRect(cover)
    }
}

private fun List<Pair<Float, Float>>.shades(color: Color): Array<Pair<Float, Color>> =
    Array(size) { i -> this[i].first to color.copy(alpha = this[i].second.coerceIn(0f, 1f)) }

private fun Modifier.fadeMask(mask: () -> Brush): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val brush = mask()
            onDrawWithContent {
                drawContent()
                drawRect(brush, blendMode = BlendMode.DstIn)
            }
        }

/** The same fade seen from the other side: a stop at x goes to 1 − x. */
fun List<Pair<Float, Float>>.mirrored(): List<Pair<Float, Float>> = map { (x, a) -> (1f - x) to a }.reversed()

/** The stops read at [x], straight from one to the next. */
fun List<Pair<Float, Float>>.at(x: Float): Float {
    val next = indexOfFirst { it.first >= x }
    if (next < 0) return last().second
    if (next == 0) return first().second
    val (x0, a0) = this[next - 1]
    val (x1, a1) = this[next]
    return if (x1 <= x0) a1 else a0 + (a1 - a0) * (x - x0) / (x1 - x0)
}

/** The same stops on a longer place: [k] times the length, after [from] of nothing new (their first value holds before, [after] beyond). */
fun List<Pair<Float, Float>>.within(from: Float, k: Float, after: Float): List<Pair<Float, Float>> {
    val placed = map { (x, a) -> (from + x * k) to a }
    val end = from + k
    return if (end < 1f) placed + (end to after) + (1f to after) else placed
}

/** Stop by stop, [from] at 0 to [to] at 1; both lists the same length. */
fun blendStops(from: List<Pair<Float, Float>>, to: List<Pair<Float, Float>>, k: Float): List<Pair<Float, Float>> =
    from.zip(to) { (y0, a0), (y1, a1) -> (y0 + (y1 - y0) * k) to (a0 + (a1 - a0) * k) }

private data class LiquidPress(val shape: Shape, val lift: Float, val glow: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = LiquidPressNode(interactionSource, shape, lift, glow)
}

private class LiquidPressNode(
    private val interactions: InteractionSource,
    private val shape: Shape,
    private val lift: Float,
    private val glow: Color,
) : Modifier.Node(), DrawModifierNode {
    private val swell = Animatable(1f)
    private val light = Animatable(0f)
    private var at = Offset.Unspecified

    override fun onAttach() {
        coroutineScope.launch {
            interactions.interactions.collect {
                when (it) {
                    is PressInteraction.Press -> {
                        at = it.pressPosition
                        launch { swell.animateTo(lift, Moves.TOUCH.spec()) }
                        launch { light.animateTo(1f, tween(Moves.FADE_OUT_MS)) }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        // A quick tap still shows: the release carries on toward the press, then bounces back.
                        val quick = light.value < 0.6f
                        launch {
                            swell.animateTo(1f, Moves.POP.spec(), initialVelocity = if (quick) (lift - 1f) * 16f else 0f)
                        }
                        launch {
                            if (quick) light.animateTo(0.8f, tween(70))
                            light.animateTo(0f, tween(Moves.FADE_IN_MS * 2))
                        }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val k = light.value
        scale(swell.value) {
            this@draw.drawContent()
            if (k > 0.01f) {
                val center = if (at.isSpecified) at else this.center
                drawOutline(
                    shape.createOutline(size, layoutDirection, this),
                    Brush.radialGradient(
                        listOf(glow.copy(alpha = glow.alpha * k), glow.copy(alpha = glow.alpha * k * 0.35f), Color.Transparent),
                        center = center,
                        radius = size.maxDimension * 0.85f,
                    ),
                )
            }
        }
    }
}

/** A chevron pointing back (‹), drawn: no icon library needed. */
@Composable
fun Chevron(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = 2.4.dp.toPx()
        val path = Path().apply {
            moveTo(size.width - w / 2, w / 2)
            lineTo(w / 2, size.height / 2)
            lineTo(size.width - w / 2, size.height - w / 2)
        }
        drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * The iOS switch: the knob springs across and the track turns green; held down ([interaction]
 * pressed), the knob stretches toward where it will go.
 */
@Composable
fun GlassSwitch(on: Boolean, interaction: MutableInteractionSource? = null) {
    val pressed = interaction?.collectIsPressedAsState()?.value == true
    val track by animateColorAsState(if (on) SwitchOn else zen.switchOff, tween(Moves.FADE_IN_MS), label = "track")
    // Held down, the knob swells past the track into a lens of glass; let go, it settles white again.
    val lens by animateFloatAsState(if (pressed) 1f else 0f, Moves.TOUCH.spec(), label = "lens")
    val across by animateFloatAsState(if (on) 1f else 0f, Moves.ARRIVE.spec(), label = "across")
    val knobW = 37.dp + 12.dp * lens
    val knobH = 24.dp + 10.dp * lens
    // The knob's middle: 2 dp from the start of the 64 dp track, 23 dp of travel.
    val middle = 20.5.dp + 23.dp * across
    val pill = RoundedCornerShape(50)
    Box(Modifier.size(width = 64.dp, height = 28.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.matchParentSize().clip(pill).background(track))
        Box(
            Modifier.offset(x = middle - knobW / 2).size(width = knobW, height = knobH)
                .shadow((3f * (1 - lens)).dp, pill)
                .background(Color.White.copy(alpha = 1f - 0.7f * lens), pill)
                .border(0.75.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f * lens), Color.White.copy(alpha = 0.15f * lens))), pill),
        )
    }
}

private val SwitchOn = Color(0xFF30D158)

