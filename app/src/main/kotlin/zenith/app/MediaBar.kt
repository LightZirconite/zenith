package zenith.app

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zenith.core.PlaybackProgress
import kotlin.math.abs


/** How far the strip must travel for a swipe to change track (about 120 dp of finger). */
private val SWIPE_THRESHOLD = 72.dp

/** No second change within this delay: a quick double swipe skips one track, not two. */
private const val SWIPE_COOLDOWN_MS = 1_000L
private val Liked = Color(0xFF1ED760)

private enum class Glyph { PREVIOUS, PLAY, PAUSE, NEXT }

/**
 * Ambience of the drive screen while music plays: the Spotify Canvas looping when the track has one
 * ([canvas] on), else the cover blurred, rising from the bottom of the screen under the map, which
 * melts into it. Dark enough for the speed to stay readable; [calm] while an alert shows, it steps
 * back further. [focus] (music mode, 0 to 1) brings it up the screen, brighter.
 */
@Composable
fun MusicBackdrop(media: MediaInfo, canvas: Boolean, calm: Boolean, focus: Float = 0f, modifier: Modifier = Modifier, fromLeft: Boolean = false) {
    val video = rememberCanvas(media, canvas)
    var videoShown by remember(video) { mutableStateOf(false) }
    var videoFailed by remember(video) { mutableStateOf(false) }
    val videoAlpha by animateFloatAsState(if (!videoShown) 0f else if (calm) 0.45f else 1f, tween(900), label = "canvas")
    val artAlpha by animateFloatAsState(if (calm) 0.3f else 0.62f, tween(600), label = "backdrop")
    val backdrop = remember(media.art) { media.art?.let(::tiny) }
    // The top fades to transparent (a mask, not a black band): faint high up, whole where the map has gone.
    // In landscape it comes in from the left instead, under the rail and the speed, beside the map.
    val veil = zen.bg
    val mask = if (fromLeft) Modifier.horizontalFade(blendStops(LandBackdropMask, LandBackdropMaskFocus, focus).mirrored())
    else Modifier.verticalFade(blendStops(BackdropMask, BackdropMaskFocus, focus))
    Box(modifier.then(mask)) {
        // Blurred cover: a tiny copy upscaled is already soft, the blur (Android 12+) smooths it out.
        backdrop?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(24.dp).alpha((artAlpha + 0.3f * focus).coerceAtMost(1f)),
            )
        }
        if (video != null && !videoFailed) {
            CanvasVideo(
                video,
                playing = media.playing,
                modifier = Modifier.fillMaxSize().alpha((videoAlpha + 0.15f * focus).coerceAtMost(1f)),
                onShown = { videoShown = true },
                onFailed = {
                    videoFailed = true
                    SpotifyCanvas.discard(video)
                },
            )
        }
        // Darkening for the speed and the buttons to stay readable, stronger at the bottom; lighter in
        // music mode. Kept light (13/11/2026, the author: "le Canvas n'est pas assez visible").
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to veil.copy(alpha = 0.12f - 0.08f * focus),
                    0.5f to veil.copy(alpha = 0.24f - 0.12f * focus),
                    1f to veil.copy(alpha = 0.58f - 0.08f * focus),
                ),
            ),
        )
    }
}

/**
 * Opacity of the backdrop down the screen: nothing above a fifth, a faint tail, whole from the
 * middle of the screen, where the map has melted away.
 */
private val BackdropMask = listOf(0f to 0f, 0.2f to 0f, 0.3f to 0.5f, 0.42f to 1f, 1f to 1f)

/**
 * Music mode: it rises higher, whole from a third of the screen, but still through a long soft
 * fade under the map's top (a hard edge up there would spoil the crossfade).
 */
private val BackdropMaskFocus = listOf(0f to 0f, 0.05f to 0f, 0.18f to 0.5f, 0.33f to 1f, 1f to 1f)

/**
 * Landscape, across the backdrop's own width (62 % of the screen from the left, read here from its
 * inner edge, mirrored when drawn): the reverse of
 * the map's fade over the Canvas (LandMapOverCanvas, in DriveScreen), stop for stop on screen, so
 * map and Canvas always add up to a whole picture, no dark seam between them.
 */
private val LandBackdropMask = listOf(0f to 0f, 0.13f to 0.45f, 0.31f to 0.82f, 0.45f to 1f, 1f to 1f)

/** Landscape music mode (85 % of the screen): the reverse of LandMapInMusicMode the same way. */
private val LandBackdropMaskFocus = listOf(0f to 0f, 0.07f to 0f, 0.227f to 0.55f, 0.38f to 0.88f, 0.6f to 1f)

/**
 * Music controls under the alerts, for any player (Spotify, YouTube, Deezer…): cover, title,
 * artist and the buttons a driver needs, on a translucent strip over [MusicBackdrop]. The heart
 * (Spotify) shows when the strip is wide enough; a thin line at the bottom follows the track. A
 * tap anywhere off the buttons opens the player, the whole strip pressing in. [compact] (the phone
 * across): lower, a smaller cover. A video
 * (YouTube) shows its thumbnail wide. Swiping the strip changes track like on a
 * phone's lock screen: to the left the next one, to the right the previous one. Never by
 * accident: only a long, clearly sideways swipe counts, a tick and a label tell when it will,
 * coming back before letting go cancels it, and a second change waits a second.
 */
@Composable
fun MediaBar(
    media: MediaInfo,
    /** Lower, a smaller cover: the phone across, the speed first. */
    compact: Boolean = false,
    /** A narrow column (the rail on the left, the phone across): the cover and title, the buttons under them (the heart only if wide enough). */
    stacked: Boolean = false,
    /** A tap off the buttons: the player itself. */
    onOpen: () -> Unit = {},
    onLike: () -> Unit = {},
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    /** A video: ten seconds back or forward instead of the previous and next ones. */
    onSeek: (Long) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    // Spotify through its Web API without Premium: no command works, so no swipe either.
    val canSwipe by rememberUpdatedState(media.canControl)
    val swipe = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { SWIPE_THRESHOLD.toPx() }
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).height(if (stacked) 112.dp else if (compact) 58.dp else 72.dp)
            // The whole strip presses in and opens the player; a swipe or a button cancels it.
            .tap(shape = RoundedCornerShape(20.dp), sound = UiSound.Kind.OPEN, lift = 0.98f, onClick = onOpen)
            .semantics { contentDescription = "Ouvrir le lecteur" }
            .glass(RoundedCornerShape(20.dp))
            .pointerInput(Unit) {
                var drift = 0f
                var armed = false
                var lastChangeMs = 0L
                fun settle() = scope.launch { swipe.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) }
                detectDragGestures(
                    onDragStart = { _ ->
                        drift = 0f
                        armed = false
                    },
                    onDragEnd = {
                        val x = swipe.value
                        // Sideways enough (a scroll or a fumble drifts up or down) and not right after a change.
                        val now = SystemClock.elapsedRealtime()
                        if (armed && drift < abs(x) / 0.6f * 0.5f && now - lastChangeMs > SWIPE_COOLDOWN_MS) {
                            lastChangeMs = now
                            // The sound once the player took the change (no player any more: silent).
                            if (UiSound.attempt { if (x < 0) next() else previous() }) UiSound.play(UiSound.Kind.SWIPE, view)
                        }
                        settle()
                    },
                    onDragCancel = { settle() },
                ) { change, drag ->
                    if (!canSwipe) return@detectDragGestures
                    change.consume()
                    drift += abs(drag.y)
                    // Resistance: the strip moves slower than the finger.
                    val x = swipe.value + drag.x * 0.6f
                    scope.launch { swipe.snapTo(x) }
                    val past = abs(x) >= threshold
                    // A tick when the swipe would now change track, and coming back cancels it.
                    if (past && !armed) UiSound.play(UiSound.Kind.TICK, view)
                    armed = past
                }
            },
    ) {
        // What letting go will do, revealed on the side the strip leaves.
        val reveal = (abs(swipe.value) / threshold).coerceIn(0f, 1f)
        if (swipe.value != 0f) {
            Text(
                if (swipe.value < 0) "Suivant ›" else "‹ Précédent",
                color = zen.text.copy(alpha = if (reveal >= 1f) 0.95f else reveal * 0.5f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(if (swipe.value < 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 18.dp),
            )
        }
        // Below that width the heart would leave the title almost no room.
        val roomForLike = maxWidth >= 340.dp

        val halo = TextStyle(shadow = Shadow(zen.halo.copy(alpha = 0.8f), blurRadius = 12f))
        val text = zen.text
        val secondary = zen.secondary
        val placeholder = if (zen.dark) Color(0xFF2C2C30) else Color(0xFFE5E5EA)
        val cover: @Composable () -> Unit = {
            val art = if (compact || stacked) 40.dp else 52.dp
            Box(
                Modifier.size(width = if (media.video) art * 1.62f else art, height = if (media.video) art * 0.92f else art)
                    .clip(RoundedCornerShape(10.dp)).background(placeholder),
            ) {
                media.art?.let {
                    Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
        val words: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                Text(
                    media.title,
                    color = text,
                    fontSize = if (compact || stacked) 15.sp else 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = halo,
                )
                media.artist?.let { Text(it, color = secondary, fontSize = if (compact || stacked) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = halo) }
            }
        }
        val controls: @Composable () -> Unit = {
            val like = media.like
            // A narrow rail keeps room for the three buttons only.
            if (like != null && (roomForLike || (stacked && maxWidth >= 200.dp))) HeartButton(like.liked, onLike)
            val control = media.canControl
            if (media.video) SeekButton("−10", "Reculer de 10 secondes") { onSeek(-10_000) } else GlyphButton(Glyph.PREVIOUS, "Précédent", control, onPrevious)
            PlayButton(media.playing, control, onPlayPause)
            if (media.video) SeekButton("+10", "Avancer de 10 secondes") { onSeek(10_000) } else GlyphButton(Glyph.NEXT, "Suivant", control, onNext)
        }
        val slide = Modifier.fillMaxSize().graphicsLayer {
            translationX = swipe.value
            alpha = 1f - (abs(swipe.value) / (threshold * 2.5f)).coerceIn(0f, 0.6f)
        }
        if (stacked) {
            Column(slide.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    cover()
                    Spacer(Modifier.width(10.dp))
                    words(Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    controls()
                }
            }
        } else {
            Row(slide.padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    cover()
                    Spacer(Modifier.width(if (compact) 10.dp else 12.dp))
                    words(Modifier.weight(1f))
                }
                controls()
            }
        }
        media.progress?.let { ProgressLine(it, media.playing, Modifier.align(Alignment.BottomStart)) }
    }
}

/**
 * In the music card's place while nothing plays (or before the player is found): says to start the
 * music, and a tap opens the music app ([NowPlaying.openMusicApp]). Same strip as [MediaBar].
 */
@Composable
fun MusicPrompt(compact: Boolean = false, stacked: Boolean = false, onOpen: () -> Unit) {
    val halo = TextStyle(shadow = Shadow(zen.halo.copy(alpha = 0.8f), blurRadius = 12f))
    val small = compact || stacked
    val art = if (stacked) 34.dp else if (compact) 40.dp else 52.dp
    val note: @Composable () -> Unit = {
        Box(Modifier.size(art).clip(RoundedCornerShape(10.dp)).background(if (zen.dark) Color(0xFF2C2C30) else Color(0xFFE5E5EA)), contentAlignment = Alignment.Center) {
            Icon(Glyphs.music, contentDescription = null, tint = zen.text.copy(alpha = 0.85f), modifier = Modifier.size(art * 0.46f))
        }
    }
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text("Lance ta musique", color = zen.text, fontSize = if (small) 15.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, style = halo)
            Text(
                "Spotify, Deezer, YouTube Music… touche pour ouvrir",
                color = zen.secondary,
                fontSize = if (small) 12.sp else 13.sp,
                // In the narrow landscape rail, on two lines under the note.
                maxLines = if (stacked) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                style = halo,
            )
        }
    }
    val strip = Modifier.fillMaxWidth().padding(bottom = 10.dp).height(if (stacked) 112.dp else if (compact) 58.dp else 72.dp)
        .tap(shape = RoundedCornerShape(20.dp), sound = UiSound.Kind.OPEN, lift = 0.98f, onClick = onOpen)
        .semantics { contentDescription = "Ouvrir l'appli de musique" }
        .glass(RoundedCornerShape(20.dp))
        .padding(horizontal = 12.dp)
    if (stacked) {
        Column(strip.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            note()
            words(Modifier.fillMaxWidth())
        }
    } else {
        Row(strip, verticalAlignment = Alignment.CenterVertically) {
            note()
            Spacer(Modifier.width(if (compact) 10.dp else 12.dp))
            words(Modifier.weight(1f))
        }
    }
}

/** Thin line along the bottom edge; redrawn four times a second while playing, never recomposed. */
@Composable
private fun ProgressLine(progress: PlaybackProgress, playing: Boolean, modifier: Modifier) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(progress, playing) {
        now = SystemClock.elapsedRealtime()
        while (playing) {
            delay(250)
            now = SystemClock.elapsedRealtime()
        }
    }
    val line = zen.text
    Box(
        modifier.fillMaxWidth().height(3.dp).drawBehind {
            drawRect(line.copy(alpha = 0.16f))
            drawRect(line.copy(alpha = 0.85f), size = Size(size.width * progress.fractionAt(now, playing), size.height))
        },
    )
}

/** Big touch target, small drawn glyph: no icon library needed. Dimmed when the player takes no command. */
@Composable
private fun GlyphButton(glyph: Glyph, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).tap(enabled = enabled, shape = CircleShape, lift = 1.15f, onClick = onClick).clip(CircleShape)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val color = zen.text
        Canvas(Modifier.size(15.dp)) { drawGlyph(glyph, color) }
    }
}

/** Ten seconds back or forward in a video: the number in a thin ring. */
@Composable
private fun SeekButton(text: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).tap(shape = CircleShape, lift = 1.15f, onClick = onClick).clip(CircleShape).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(32.dp).border(1.5.dp, zen.text.copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) {
            Text(text, color = zen.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Play / pause, the main button: a white disc; the glyph turns into the other with a little spin.
 * Dimmed when the player takes no command.
 */
@Composable
private fun PlayButton(playing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp)
            .tap(
                enabled = enabled,
                shape = CircleShape,
                sound = if (playing) UiSound.Kind.PAUSE else UiSound.Kind.PLAY,
                lift = 1.12f,
                glow = if (zen.dark) PressShade else PressLight,
                onClick = onClick,
            )
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f }
            .clip(CircleShape).padding(3.dp).background(zen.prominent, CircleShape)
            .semantics { contentDescription = if (playing) "Pause" else "Lecture" },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            playing,
            transitionSpec = {
                (scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), initialScale = 0.4f) + fadeIn(tween(120)))
                    .togetherWith(scaleOut(tween(120), targetScale = 0.4f) + fadeOut(tween(100)))
            },
            contentAlignment = Alignment.Center,
            label = "playGlyph",
        ) { on ->
            val glyph = zen.onProminent
            Canvas(Modifier.size(16.dp)) { drawGlyph(if (on) Glyph.PAUSE else Glyph.PLAY, glyph) }
        }
    }
}

/** Spotify's Liked Songs: outlined heart, green and filled once liked, popping as it changes. */
@Composable
private fun HeartButton(liked: Boolean, onClick: () -> Unit) {
    val pop = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(liked) }
    LaunchedEffect(liked) {
        if (liked == seen) return@LaunchedEffect
        seen = liked
        pop.snapTo(if (liked) 1.45f else 0.7f)
        pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMediumLow))
    }
    Box(
        Modifier.size(44.dp)
            .tap(shape = CircleShape, sound = if (liked) UiSound.Kind.UNLIKE else UiSound.Kind.LIKE, lift = 1.15f, onClick = onClick)
            .clip(CircleShape)
            .semantics { contentDescription = if (liked) "Retirer des titres likés" else "Ajouter aux titres likés" },
        contentAlignment = Alignment.Center,
    ) {
        val outline = zen.text
        Canvas(Modifier.size(19.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
            val heart = heart(size.width, size.height)
            if (liked) drawPath(heart, Liked) else drawPath(heart, outline, style = Stroke(width = 1.8.dp.toPx()))
        }
    }
}

private fun heart(w: Float, h: Float) = Path().apply {
    moveTo(w / 2, h * 0.93f)
    cubicTo(w * 0.28f, h * 0.76f, 0f, h * 0.56f, 0f, h * 0.32f)
    cubicTo(0f, h * 0.14f, w * 0.13f, h * 0.04f, w * 0.28f, h * 0.04f)
    cubicTo(w * 0.38f, h * 0.04f, w * 0.46f, h * 0.1f, w / 2, h * 0.19f)
    cubicTo(w * 0.54f, h * 0.1f, w * 0.62f, h * 0.04f, w * 0.72f, h * 0.04f)
    cubicTo(w * 0.87f, h * 0.04f, w, h * 0.14f, w, h * 0.32f)
    cubicTo(w, h * 0.56f, w * 0.72f, h * 0.76f, w / 2, h * 0.93f)
    close()
}

private fun DrawScope.drawGlyph(glyph: Glyph, color: Color) {
    val w = size.width
    val h = size.height
    fun triangle(fromX: Float, toX: Float) = Path().apply {
        moveTo(fromX, 0f)
        lineTo(toX, h / 2)
        lineTo(fromX, h)
        close()
    }
    when (glyph) {
        Glyph.PLAY -> drawPath(triangle(w * 0.12f, w), color)
        Glyph.PAUSE -> {
            drawRect(color, topLeft = Offset(w * 0.12f, 0f), size = Size(w * 0.28f, h))
            drawRect(color, topLeft = Offset(w * 0.6f, 0f), size = Size(w * 0.28f, h))
        }
        Glyph.NEXT -> {
            drawPath(triangle(0f, w * 0.78f), color)
            drawRect(color, topLeft = Offset(w * 0.8f, 0f), size = Size(w * 0.2f, h))
        }
        Glyph.PREVIOUS -> {
            drawPath(triangle(w, w * 0.22f), color)
            drawRect(color, topLeft = Offset(0f, 0f), size = Size(w * 0.2f, h))
        }
    }
}

/** A 24-pixel-wide copy of the cover: upscaled, it is a soft wash of its colors. */
private fun tiny(art: Bitmap): Bitmap? {
    if (art.width <= 0 || art.height <= 0) return null
    return runCatching { Bitmap.createScaledBitmap(art, 24, (24 * art.height / art.width).coerceIn(1, 48), true) }.getOrNull()
}
