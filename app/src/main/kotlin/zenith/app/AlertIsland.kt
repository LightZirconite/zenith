package zenith.app

import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import zenith.core.ActiveAlert
import zenith.core.Cockpit
import zenith.core.DriveSnapshot
import zenith.core.HazardAhead
import zenith.core.Island
import zenith.core.SectionStatus
import zenith.core.SoundNote
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import zenith.core.Moves

private val IslandRed = Color(0xFFFF453A)
private val IslandOrange = Color(0xFFFF9F0A)
private val IslandGreen = Color(0xFF32D74B)
private val IslandBlue = Color(0xFF3D8BFF)
private val IslandYellow = Color(0xFFFFD60A)
private val IslandDim = Color(0xFFEBEBF5).copy(alpha = 0.6f)
private val IslandPale = Color(0xFFFFE1DC).copy(alpha = 0.8f)

/** The island opens first, its new words sharpen inside it just after. */
private const val ISLAND_WORDS_MS = 80

/** Across, the island from the top of the panel, level with the chips it replaces. */
private val ACROSS_TOP = 10.dp

/** What the island holds: the data is kept with it, so a shrinking island still shows its last words. */
private sealed interface IslandContent {
    data object None : IslandContent
    data class Rest(val s: DriveSnapshot?) : IslandContent
    data class Approach(val alert: ActiveAlert, val progress: Float, val detail: String?) : IslandContent
    data class SlowDown(val alert: ActiveAlert, val progress: Float, val over: String?) : IslandContent
    data class Section(val section: SectionStatus) : IslandContent
    data class Passed(val flash: Boolean) : IslandContent
    data class Hazard(val hazard: HazardAhead) : IslandContent
    data class Ignored(val text: String) : IslandContent
    data class Note(val note: SoundNote) : IslandContent
}

/** The room of the time and the battery, on both sides of the island at rest. */
private val CORNERS_ROOM = 182.dp

/** The island at rest beside the camera, as on the iPhone. */
private val REST_BESIDE = 154.dp

/** Least room on each side of the camera for the speed, or a radar's distance; under [REST_WIDE], in smaller words. */
private val REST_SIDE = 54.dp
private val REST_WIDE = 62.dp

/** Under the camera's row, the room of « Annuler » and of a note. */
private val IGNORED_ROW = 48.dp
private val NOTE_ROW = 44.dp

/** Where the island sits without a camera in the middle. */
private val PLAIN_TOP = 7.dp

/** Up to this many letters, a note fits a shorter island. */
private const val NOTE_SHORT = 26

/** « Ignorer », under the island of a radar: big enough for a thumb while driving. */
private val IGNORE_WIDTH = 136.dp
private val IGNORE_HEIGHT = 48.dp
private val IGNORE_GAP = 8.dp

/**
 * The alert island: radars, sections and passes are not cards on the drive screen any more, a black
 * island grows out of the camera's punch hole and says what matters now (the same as the
 * iPhone's, which grows out of its Dynamic Island). The rules are [Island]'s, shared with the iPhone.
 * Upright, laid over the whole screen (edge to edge). Across, laid over the scene's panel: it sits
 * over the map, beside the speed ([Cockpit.mapRoomAcross]). [passedAtMs] changes at each radar or section passed.
 * Under a radar's island, « Ignorer » ([onIgnore], with the radar's id); the island then says so for a
 * moment, with « Annuler » ([onRestore]). Upright with a camera in the middle, it stays there at rest,
 * the speed on its left, the next radar or the limit on its right, as on the iPhone: same sizes, same
 * pure black, in which the camera's hole disappears. No word ever goes under the hole.
 */
@Composable
fun AlertIsland(
    s: DriveSnapshot?,
    passedAtMs: Long,
    passedFlash: Boolean,
    landscape: Boolean,
    onIgnore: (String) -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
    /** The island starts or stops saying something: the status bar steps aside meanwhile. */
    onShown: (Boolean) -> Unit = {},
) {
    val alert = s?.alerts?.firstOrNull()
    var passedShown by remember { mutableStateOf(false) }
    LaunchedEffect(passedAtMs) {
        if (passedAtMs <= 0L) return@LaunchedEffect
        passedShown = true
        delay(Island.PASSED_MS)
        passedShown = false
    }
    // Distance at first sight of this radar, for the approach bar.
    var start by remember(alert?.radar?.id) { mutableFloatStateOf(alert?.distanceM?.toFloat() ?: 0f) }
    if (alert != null && alert.distanceM > start) start = alert.distanceM.toFloat()
    val note by DriveState.note.collectAsState()
    val state = Island.state(alert != null, alert?.overLimit == true, s?.section != null, if (passedShown) 0L else -1L, s?.hazard != null, s?.ignored != null, note != null)
    val progress = alert?.let { Island.progress(it.distanceM, start.toDouble()) } ?: 0f
    val up = state != Island.State.NONE
    LaunchedEffect(up) { onShown(up) }
    DisposableEffect(Unit) { onDispose { onShown(false) } }
    fun content(rest: Boolean): IslandContent = when (state) {
        Island.State.APPROACH -> IslandContent.Approach(alert!!, progress, detail(alert, s))
        Island.State.SLOW_DOWN -> IslandContent.SlowDown(alert!!, progress, Island.overText(s?.speedKmh, alert.limitKmh))
        Island.State.SECTION -> IslandContent.Section(s!!.section!!)
        Island.State.PASSED -> IslandContent.Passed(passedFlash)
        Island.State.HAZARD -> IslandContent.Hazard(s!!.hazard!!)
        Island.State.IGNORED -> IslandContent.Ignored(Island.ignoredText(s!!.ignored!!.type))
        Island.State.NOTE -> IslandContent.Note(note!!)
        Island.State.NONE -> if (rest) IslandContent.Rest(s) else IslandContent.None
    }

    val view = LocalView.current
    val density = LocalDensity.current
    // The screen's own rounded corner: the grown island keeps its corners inside it. Before
    // Android 12 the radius is unknown: a cautious one (a square screen only gets a little lower).
    val screenCorner = remember(view) {
        if (Build.VERSION.SDK_INT >= 31) {
            with(density) { (view.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0).toDp() }
        } else {
            32.dp
        }
    }
    // Read here so that new insets (a rotation) look for the camera again.
    val cutout = WindowInsets.displayCutout.getTop(density)
    BoxWithConstraints(modifier.fillMaxSize()) {
        // Across, there is no height for it above the speed: the map's side of the panel is its room.
        val room = if (landscape) Cockpit.mapRoomAcross(maxWidth.value, maxHeight.value).dp else maxWidth
        val bigWidth = minOf(room - 24.dp, if (landscape) 420.dp else 370.dp)
        // The island is born on the camera. A punch hole off to a side (or none, or before Android 9): at
        // the top in the middle, and hidden at rest.
        val screen = maxWidth
        val camera = remember(view, landscape, cutout, screen) { if (landscape) null else islandCamera(view, density, screen) }
        val clear = (camera?.width ?: 0f).dp
        val row = camera?.let { Island.restHeight(it.centerY).dp } ?: 37.dp
        // At rest, between the time and the battery, which stay beside it.
        val restWidth = minOf(screen - CORNERS_ROOM, clear + REST_BESIDE)
        val side = (restWidth - clear) / 2 - 14.dp
        val rest = camera != null && side >= REST_SIDE
        val content = content(rest)
        val noteWidth = if ((note?.text?.length ?: 0) > NOTE_SHORT) 340.dp else 270.dp
        val (w, h, r) = when (state) {
            Island.State.NONE -> if (rest) Triple(restWidth, row, row / 2) else Triple(30.dp, 30.dp, 15.dp)
            Island.State.APPROACH -> Triple(bigWidth, 88.dp, 36.dp)
            Island.State.SLOW_DOWN -> Triple(bigWidth, 136.dp, 40.dp)
            Island.State.SECTION -> Triple(bigWidth, 110.dp, 38.dp)
            // Around the camera the words need room on both sides of it.
            Island.State.PASSED -> Triple(if (camera != null) minOf(bigWidth, clear + 220.dp) else 230.dp, row, row / 2)
            Island.State.HAZARD -> if (camera != null) Triple(minOf(bigWidth, clear + 310.dp), row, row / 2) else Triple(minOf(bigWidth, 290.dp), 40.dp, 20.dp)
            // Under the camera: « Annuler » needs its whole height, a note stays in one piece.
            Island.State.IGNORED -> if (camera != null) Triple(minOf(bigWidth, 290.dp), row + IGNORED_ROW, 36.dp) else Triple(minOf(bigWidth, 290.dp), 48.dp, 24.dp)
            Island.State.NOTE -> if (camera != null) Triple(minOf(bigWidth, noteWidth), row + NOTE_ROW, 34.dp) else Triple(minOf(bigWidth, noteWidth), 48.dp, 24.dp)
        }
        val grow = Moves.ARRIVE.spec<Dp>()
        val width by animateDpAsState(w, grow, label = "islandW")
        val height by animateDpAsState(h, grow, label = "islandH")
        val radius by animateDpAsState(r, grow, label = "islandR")
        val seen = up || rest
        val shown by animateFloatAsState(if (seen) 1f else 0f, tween(if (!seen) Moves.FADE_IN_MS else Moves.FADE_OUT_MS), label = "islandAlpha")
        val top = if (landscape) ACROSS_TOP else maxOf(camera?.let { Island.top(it.centerY).dp } ?: PLAIN_TOP, cornerSafeTop(maxWidth, width, radius, screenCorner))
        val shape = RoundedCornerShape(radius)
        Box(
            Modifier
                .offset { IntOffset(((room - width) / 2).roundToPx(), top.roundToPx()) }
                .size(width, height)
                .alpha(shown)
                .background(Color.Black, shape)
                .clip(shape)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = describe(content)
                },
        ) {
            AnimatedContent(
                content,
                contentKey = { it::class },
                transitionSpec = { arriving(ISLAND_WORDS_MS) togetherWith leaving() },
                label = "islandContent",
            ) { shownContent ->
                Box(mist(ISLAND_WORDS_MS)) {
                when (shownContent) {
                    is IslandContent.Approach -> Approach(shownContent, clear)
                    is IslandContent.SlowDown -> SlowDown(shownContent, clear)
                    is IslandContent.Section -> SectionUnderWay(shownContent.section, clear)
                    is IslandContent.Passed -> Passed(shownContent.flash, clear)
                    is IslandContent.Hazard -> HazardRow(shownContent.hazard, clear)
                    is IslandContent.Ignored -> IgnoredRow(shownContent.text, onRestore)
                    is IslandContent.Note -> NoteRow(shownContent.note)
                    is IslandContent.Rest -> RestRow(shownContent.s, side)
                    IslandContent.None -> Box(Modifier.fillMaxSize())
                }
                }
            }
        }
        // Under the island, apart from it: a finger that aims at it covers neither the distance nor the limit.
        val ignorable = heldWhile(alert != null, alert?.radar?.id)
        Appear(
            alert != null,
            Modifier.offset { IntOffset(((room - IGNORE_WIDTH) / 2).roundToPx(), (top + height + IGNORE_GAP).roundToPx()) },
            delayMs = ISLAND_WORDS_MS,
        ) {
            IgnoreButton { ignorable?.let(onIgnore) }
        }
    }
}

@Composable
private fun IgnoreButton(onClick: () -> Unit) {
    Row(
        Modifier.size(IGNORE_WIDTH, IGNORE_HEIGHT)
            .tap(shape = CircleShape, glow = Color.White.copy(alpha = 0.22f), onClick = onClick)
            .background(Brush.verticalGradient(listOf(Color(0xFF1C1C21), Color(0xFF0B0B0D))), CircleShape)
            .border(0.5.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .semantics { role = Role.Button },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Glyphs.bellOff, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Ignorer", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** The camera's hole in the middle of the top of the screen; its real outline from Android 12, else the area the system keeps for it. */
private fun islandCamera(view: View, density: Density, screen: Dp): Island.Camera? {
    if (Build.VERSION.SDK_INT < 28) return null
    val cutout = view.rootWindowInsets?.displayCutout ?: return null
    val area = cutout.boundingRects.filter { it.top <= 0 }.minByOrNull { abs(it.exactCenterX() - view.width / 2f) } ?: return null
    val bounds = RectF(area)
    if (Build.VERSION.SDK_INT >= 31) {
        // The outline holds the cut-outs of every side: only this one's.
        val outline = cutout.cutoutPath?.let { Path(it) }
        val here = Path().apply { addRect(RectF(area), Path.Direction.CW) }
        if (outline != null && outline.op(here, Path.Op.INTERSECT) && !outline.isEmpty) {
            @Suppress("DEPRECATION")
            outline.computeBounds(bounds, true)
        }
    }
    return with(density) { Island.camera(bounds.left.toDp().value, bounds.top.toDp().value, bounds.right.toDp().value, bounds.bottom.toDp().value, screen.value) }
}

/**
 * Lowest top for an island [w] wide with corners of radius [r] on a screen [screen] wide whose own
 * corners have radius [corner]: the island's corner arcs stay inside the screen's, 6 dp clear.
 */
private fun cornerSafeTop(screen: Dp, w: Dp, r: Dp, corner: Dp): Dp {
    val big = corner.value
    val arc = r.value
    val clear = big - arc - 6f
    val dx = big - ((screen.value - w.value) / 2 + arc)
    if (big <= 0f || dx <= 0f) return 0.dp
    if (clear <= dx) return (big - arc).coerceAtLeast(0f).dp
    return (big - arc - sqrt(clear * clear - dx * dx)).coerceAtLeast(0f).dp
}

private fun detail(a: ActiveAlert, s: DriveSnapshot?): String? = when {
    a.ageMs != null -> "signalé il y a ${(a.ageMs!! / 60_000).coerceAtLeast(1)} min"
    s?.road?.segment?.name != null -> "sur ${s.road!!.segment.name}"
    !a.radar.senseKnown -> "sens non vérifié"
    else -> null
}

private fun describe(c: IslandContent): String = when (c) {
    is IslandContent.Approach -> "${c.alert.radar.type.label} dans ${distanceText(c.alert.distanceM)}"
    is IslandContent.SlowDown -> "Ralentis, ${c.alert.radar.type.label} dans ${distanceText(c.alert.distanceM)}"
    is IslandContent.Section -> "Tronçon, moyenne ${c.section.averageKmh.roundToInt()} km/h"
    is IslandContent.Passed -> if (c.flash) "Trop vite au radar" else "Radar passé"
    is IslandContent.Hazard -> "${c.hazard.kind.label} dans ${distanceText(c.hazard.distanceM)}"
    is IslandContent.Ignored -> c.text
    is IslandContent.Note -> c.note.text
    // The big number says it already.
    is IslandContent.Rest, IslandContent.None -> ""
}

/** A radar's little camera in its colour. */
@Composable
private fun RadarTile(color: Color, size: Dp = 26.dp) {
    Box(Modifier.size(size).background(color, RoundedCornerShape(size * 0.3f)), contentAlignment = Alignment.Center) {
        Icon(Glyphs.camera, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.62f))
    }
}

@Composable
private fun Distance(m: Double, size: TextUnit = 20.sp) {
    val text = distanceText(m)
    val number = text.substringBeforeLast(' ')
    val unit = text.substringAfterLast(' ')
    Row(verticalAlignment = Alignment.Bottom) {
        Text(number, color = Color.White, fontSize = size, fontWeight = FontWeight.Bold, fontFamily = Digits, maxLines = 1, softWrap = false)
        Text(" $unit", color = IslandDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(bottom = 2.dp))
    }
}

@Composable
private fun Bar(progress: Float, color: Color, modifier: Modifier, height: Dp = 5.dp) {
    val p by animateFloatAsState(progress, Moves.GLIDE.spec(), label = "islandBar")
    Box(modifier.height(height).background(Color.White.copy(alpha = 0.14f), CircleShape)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(color, CircleShape))
    }
}

/**
 * The words on both sides of the camera, which keeps [clear] free in the middle, each at its end;
 * without a camera, the left side takes what the right one leaves.
 */
@Composable
private fun AroundCamera(clear: Dp, modifier: Modifier, left: @Composable RowScope.() -> Unit, right: @Composable RowScope.() -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, content = left)
        Spacer(Modifier.width(clear.coerceAtLeast(8.dp)))
        Row(if (clear > 0.dp) Modifier.weight(1f) else Modifier, Arrangement.End, Alignment.CenterVertically, content = right)
    }
}

/** A name in the island, on two lines or smaller rather than cut. */
@Composable
private fun IslandName(text: String, size: Int, lines: Int = 1, color: Color = Color.White) {
    Text(
        text,
        color = color,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 1.1.em,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = size.sp, stepSize = 0.5.sp),
    )
}

/** The top row of a radar: its camera and kind at the left, the distance at the right. */
@Composable
private fun RadarRow(a: ActiveAlert, clear: Dp, inset: Dp) {
    AroundCamera(
        clear,
        Modifier.fillMaxWidth().height(46.dp).padding(horizontal = inset),
        left = {
            RadarTile(Color(radarColorArgb(a.radar.type)))
            Spacer(Modifier.width(9.dp))
            IslandName(a.radar.type.label, 15, lines = 2)
        },
        right = { Distance(a.distanceM) },
    )
}

@Composable
private fun Approach(c: IslandContent.Approach, clear: Dp) {
    Column(Modifier.fillMaxSize()) {
        RadarRow(c.alert, clear, 18.dp)
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 6.dp).height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            c.detail?.let {
                Text(it, color = IslandDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(12.dp))
            }
            Bar(c.progress, IslandOrange, Modifier.weight(1f))
            c.alert.limitKmh?.let {
                Spacer(Modifier.width(12.dp))
                LimitSign(it, uncertain = false, size = 28.dp)
            }
        }
    }
}

@Composable
private fun SlowDown(c: IslandContent.SlowDown, clear: Dp) {
    Column(Modifier.fillMaxSize()) {
        RadarRow(c.alert, clear, 20.dp)
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ralentis", color = IslandRed, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, maxLines = 1)
                c.over?.let { Text(it, color = IslandPale, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
            }
            c.alert.limitKmh?.let {
                Box(Modifier.size(62.dp).background(IslandRed.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
                    LimitSign(it, uncertain = false, size = 52.dp)
                }
            }
        }
        Bar(c.progress, IslandRed, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp))
    }
}

@Composable
private fun SectionUnderWay(s: SectionStatus, clear: Dp) {
    val slowDown = s.lost || s.targetKmh < s.limitKmh
    Column(Modifier.fillMaxSize()) {
        AroundCamera(
            clear,
            Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 18.dp),
            left = {
                Box(Modifier.size(26.dp).background(Color(0xFFBF5AF2), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                    Icon(Glyphs.section, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(9.dp))
                IslandName("Tronçon", 15)
            },
            right = {
                Text("encore ", color = IslandDim, fontSize = 13.sp, maxLines = 1, softWrap = false)
                Distance(s.remainingM, 18.sp)
            },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(50.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        s.averageKmh.roundToInt().toString(),
                        color = if (slowDown) IslandRed else Color.White,
                        fontSize = 30.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = Digits,
                        maxLines = 1,
                    )
                    Text(" km/h", color = IslandDim, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp))
                }
                Text(
                    when {
                        s.lost -> "Moyenne trop haute : elle finira au-dessus de ${s.limitKmh}"
                        slowDown -> "Pas plus de ${s.targetKmh} jusqu'au bout"
                        else -> "Moyenne bonne : roule jusqu'à ${s.limitKmh}"
                    },
                    color = IslandDim,
                    lineHeight = 1.1.em,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 13.sp, stepSize = 0.5.sp),
                )
            }
            Spacer(Modifier.width(12.dp))
            LimitSign(s.limitKmh, uncertain = false, size = 44.dp)
        }
        Spacer(Modifier.weight(1f))
        val progress = (1 - s.remainingM / s.lengthM).toFloat().coerceIn(0f, 1f)
        Bar(progress, Color.White, Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 9.dp), height = 3.dp)
    }
}

/** The small round sign at the start of a short island. */
@Composable
private fun Badge(icon: ImageVector, color: Color, tint: Color = Color.Black, size: Dp = 22.dp) {
    Box(Modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.6f))
    }
}

/** The small "Radar passé" (red "Trop vite au radar" if it would have flashed), its words around the camera. */
@Composable
private fun Passed(flash: Boolean, clear: Dp) {
    val color = if (flash) IslandRed else IslandGreen
    val around = clear > 0.dp
    AroundCamera(
        clear,
        Modifier.fillMaxSize().padding(start = if (around) 12.dp else 8.dp, end = if (around) 12.dp else 16.dp),
        left = {
            Badge(Glyphs.check, color)
            if (around) {
                Spacer(Modifier.width(8.dp))
                IslandName(if (flash) "Trop vite" else "Radar", 14, color = color)
            }
        },
        right = { IslandName(if (!around) (if (flash) "Trop vite au radar" else "Radar passé") else if (flash) "au radar" else "passé", 14, color = color) },
    )
}

/** A danger of the road ahead: a yellow warning sign, what it is, how far. */
@Composable
private fun HazardRow(h: HazardAhead, clear: Dp) {
    val around = clear > 0.dp
    AroundCamera(
        clear,
        Modifier.fillMaxSize().padding(start = if (around) 12.dp else 8.dp, end = if (around) 12.dp else 16.dp),
        left = {
            Badge(Glyphs.warning, IslandYellow)
            Spacer(Modifier.width(8.dp))
            IslandName(h.kind.label, 14)
        },
        right = { Text(distanceText(h.distanceM), color = IslandYellow, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) },
    )
}

/** Nothing to announce: the speed on the left of the camera; the next radar on the road, else the limit, on the right. */
@Composable
private fun RestRow(s: DriveSnapshot?, side: Dp) {
    val live by DriveState.liveSpeed.collectAsState()
    val outage by DriveState.gpsOutage.collectAsState()
    val speed = if (outage != null) null else live ?: s?.speedKmh
    // On a narrow screen the words get smaller, before touching the camera.
    val wide = side >= REST_WIDE
    Row(Modifier.fillMaxSize().padding(horizontal = 10.dp).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(side), verticalAlignment = Alignment.CenterVertically) {
            Text(
                speed?.toString() ?: "--",
                color = speedColor(speed, s?.limitKmh),
                fontSize = if (wide) 16.sp else 15.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = Digits,
                maxLines = 1,
                softWrap = false,
            )
            Text(" km/h", color = IslandDim, fontSize = if (wide) 10.sp else 9.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.width(side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            val next = s?.upcoming
            if (next != null) {
                RadarTile(Color(radarColorArgb(next.radar.type)), if (wide) 16.dp else 15.dp)
                Spacer(Modifier.width(4.dp))
                Text(distanceText(next.distanceM), color = Color.White, fontSize = if (wide) 13.sp else 12.sp, fontWeight = FontWeight.Bold, fontFamily = Digits, maxLines = 1, softWrap = false)
            } else {
                s?.limitKmh?.let { LimitSign(it, uncertain = s.limitSource.isGuess(), size = if (wide) 24.dp else 22.dp) }
            }
        }
    }
}

/** Why a sound was just heard, the voice being off: a bell, a few words, under the camera; on two lines rather than cut. */
@Composable
private fun NoteRow(note: SoundNote) = UnderCamera(NOTE_ROW) {
    Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(Glyphs.bell, if (note.warn) IslandRed else IslandOrange, size = 24.dp)
        Spacer(Modifier.width(9.dp))
        Text(note.text, color = Color.White, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** One row at the foot of the island, below the camera when there is one. */
@Composable
private fun UnderCamera(height: Dp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { Box(Modifier.fillMaxWidth().height(height)) { content() } }
}

/** A radar just ignored, and the way back: the whole right end of the row takes the touch. */
@Composable
private fun IgnoredRow(text: String, onRestore: () -> Unit) = UnderCamera(IGNORED_ROW) {
    Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(Glyphs.bellOff, Color.White.copy(alpha = 0.16f), tint = Color.White, size = 24.dp)
        Spacer(Modifier.width(9.dp))
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Box(
            Modifier.fillMaxHeight().tap(shape = CircleShape, glow = Color.White.copy(alpha = 0.22f), onClick = onRestore)
                .semantics { role = Role.Button }.padding(vertical = 6.dp)
                .background(Color.White.copy(alpha = 0.16f), CircleShape).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Annuler", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}
