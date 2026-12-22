package zenith.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.offset
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.LocalTime
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zenith.core.AlertEvent
import zenith.core.Cockpit
import zenith.core.Daylight
import zenith.core.Sky
import zenith.core.SkyKind
import zenith.core.ControlZone
import zenith.core.DriveSnapshot
import zenith.core.LatLon
import zenith.core.LimitSource
import zenith.core.Radar
import zenith.core.TripStats
import zenith.core.TripSummary
import kotlin.math.roundToInt

private val Red = Color(0xFFFF3B30)
private val Orange = Color(0xFFFF9F0A)
private val Green = Color(0xFF30D158)
/** The gray ring of a limit only inferred. */
private val SignGray = Color(0xFF8E8E93)

/**
 * Shows the content through a circle around the tunnel's heart ([HEART_Y] down the screen), with a
 * soft rim: 0 nothing, 1 everything, no mask at all.
 */
private fun Modifier.portalReveal(progress: Float): Modifier {
    if (progress >= 1f) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val reach = kotlin.math.hypot(size.width, size.height)
        val r = (progress * 1.15f).coerceIn(0.001f, 1.15f)
        drawRect(
            Brush.radialGradient(
                0f to Color.Black,
                (r * 0.82f) to Color.Black,
                r to Color.Transparent,
                center = Offset(size.width / 2, size.height * HEART_Y),
                radius = reach,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

/** What the middle of the drive screen shows: home, the flight while the GPS searches, the speed. */
private enum class HomeView { IDLE, FLIGHT, DRIVE }

/** The flight lasts at least this long, even when the position comes at once (demo, warm GPS). */
private const val MIN_FLIGHT_MS = 2_000L

/** The music steps aside for the flight, but not longer than this if the GPS takes its time. */
private const val MUSIC_AWAY_MAX_MS = 12_000L

/** A position without a trusted speed (indoors) still lands after this wait. */
private const val WEAK_FIX_WAIT_MS = 15_000L

/** Position locked, the roads around it still loading (slow network): the flight lands anyway after this. */
private const val ROADS_WAIT_MS = 20_000L

/** Home's buttons rise back into place after a flight cut short, and sink away at Start. */
private val BottomIn = fadeIn(tween(500, delayMillis = 400)) +
    slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)) { it }

/** After a drive, as the Earth dwindles into the stars. */
private val BottomInLate = fadeIn(tween(400, delayMillis = 650)) +
    slideInVertically(tween(600, delayMillis = 550, easing = EaseOutBack)) { it }
private val BottomOut = fadeOut(tween(200)) + slideOutVertically(tween(300)) { it / 2 }

/** The drive's cards step back and fade with the scene. */
private val DriveOut = fadeOut(tween(220)) + scaleOut(tween(320), targetScale = 0.9f)

/** Chips pop in with a spring and shrink away. */
private val ChipIn = fadeIn(tween(300)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), initialScale = 0.7f)
private val ChipOut = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.85f)

/** The map's height, as a share of the screen: lower than where it visibly ends, for its faint tail. */
private const val MAP_HEIGHT = 0.8f

/** Alone, the map fades into the background ([bg]) where it always did (62 % of the screen), plain below. */
private fun mapAlone(bg: Color) = Brush.verticalGradient(
    0f to bg.copy(alpha = 0.45f),
    0.093f to Color.Transparent,
    0.326f to Color.Transparent,
    0.48f to bg.copy(alpha = 0.35f),
    0.62f to bg.copy(alpha = 0.75f),
    0.775f to bg,
    1f to bg,
)

/** With music: a veil only under the time and chips at the top, a light one for the speed; the mask does the rest. */
private fun mapOverMusic(bg: Color) = Brush.verticalGradient(
    0f to bg.copy(alpha = 0.45f),
    0.093f to Color.Transparent,
    0.35f to bg.copy(alpha = 0.1f),
    1f to bg.copy(alpha = 0.3f),
)

/** No mask: the map whole (no music). Same number of stops as the others, to blend between them. */
private val MapWhole = listOf(0f to 1f, 0.35f to 1f, 0.45f to 1f, 0.575f to 1f, 0.7f to 1f, 0.8f to 1f, 0.925f to 1f, 1f to 1f)

/**
 * With music, the map's opacity along its height: the crossfade with the Canvas sits where the old
 * fade was (half and half near the middle of the screen), then a long faint tail lower down.
 */
private val MapOverCanvas = listOf(0f to 1f, 0.35f to 1f, 0.45f to 0.85f, 0.575f to 0.55f, 0.7f to 0.3f, 0.8f to 0.15f, 0.925f to 0.05f, 1f to 0f)

/** Music mode: the map keeps only the top of the screen, the Canvas takes the rest. */
private val MapInMusicMode = listOf(0f to 1f, 0.15f to 1f, 0.25f to 0.6f, 0.33f to 0.35f, 0.42f to 0.18f, 0.52f to 0.08f, 0.65f to 0.02f, 1f to 0f)

/**
 * Landscape (the phone across in a holder, a tablet, a car screen), CarPlay-like: a dock of
 * controls down the left, nearest the driver (time, apps, music, Start or Stop), this wide; the
 * scene in a panel with round corners beside it, [PANEL_GAP] from the edges.
 */
private val DOCK_WIDTH = 96.dp
private val PANEL_GAP = 8.dp
private val PANEL_RADIUS = 28.dp

/** Landscape: the map's width from the panel's left edge, by the dock; it melts away under the speed. */
private const val LAND_MAP_WIDTH = 0.66f

/** Landscape: the Canvas's width from the panel's right edge, under the speed; wider in music mode. */
private const val LAND_CANVAS_WIDTH = 0.62f
private const val LAND_CANVAS_WIDE = 0.85f

/** Landscape: where the car sits across the map view, in the middle of its whole part. */
private const val LAND_CAR_X = 0.3

/** Landscape: the speed's room, from the panel's right edge (its centre at 68 % of the panel). */
private const val LAND_SPEED_ROOM = 0.64f

/** The widths of [Cockpit.Scene] are those of a phone this wide; a wider screen scales them, within reason. */
private const val SCENE_WIDTH_DP = 390f

/** "Arrêter", in a red soft enough to sit quietly on glass. */
private val StopRed = Color(0xFFFF6961)

/** The bottom bar is never wider than this (a tablet upright). */
private val ACTION_BAR_MAX = 560.dp

/**
 * Landscape, the map's opacity across its width from its inner edge (the right one, drawn mirrored):
 * alone, it fades into the background under the speed.
 */
private val LandMapAlone = listOf(0f to 0f, 0.1f to 0.25f, 0.22f to 0.65f, 0.38f to 1f, 1f to 1f)

/** Landscape with music: the crossfade with the Canvas ends a little later. */
private val LandMapOverCanvas = listOf(0f to 0f, 0.14f to 0.18f, 0.3f to 0.55f, 0.48f to 1f, 1f to 1f)

/** Landscape music mode: the map keeps the right, the Canvas comes in from the left. */
private val LandMapInMusicMode = listOf(0f to 0f, 0.28f to 0.12f, 0.48f to 0.45f, 0.68f to 1f, 1f to 1f)

/** At home the weather fades out before the Start button and the credits. */
private val HomeWeather = listOf(0f to 1f, 0.5f to 0.85f, 0.75f to 0.35f, 0.9f to 0f, 1f to 0f)

/** Landscape: a veil only at the very top, where the island comes out. */
private fun landMapShade(bg: Color) = Brush.verticalGradient(
    0f to bg.copy(alpha = 0.45f),
    0.14f to Color.Transparent,
    1f to bg.copy(alpha = 0.2f),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DriveScreen(
    running: Boolean,
    snapshot: DriveSnapshot?,
    radars: List<Radar>,
    zones: List<ControlZone> = emptyList(),
    gps: GpsInfo,
    data: DataStatus,
    update: UpdateState,
    canInstall: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onInstallUpdate: () -> Unit,
    navApps: List<NavApp> = emptyList(),
    onOpenNavApp: (NavApp) -> Unit = {},
    demo: Boolean = false,
    onDemo: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** Track playing in Spotify or another player (notification access granted). */
    media: MediaInfo? = null,
    /** Zenith can see the players (access or Spotify account): with nothing playing, "Lance ta musique". */
    musicPrompt: Boolean = false,
    onMusicLaunch: () -> Unit = {},
    /** Spotify Canvas behind the music card (setting). */
    mediaCanvas: Boolean = true,
    onMediaOpen: () -> Unit = {},
    onMediaLike: () -> Unit = {},
    onMediaPrevious: () -> Unit = {},
    onMediaPlayPause: () -> Unit = {},
    onMediaNext: () -> Unit = {},
    onMediaSeek: (Long) -> Unit = {},
    /** The setting: the music's video keeps most of the screen, else the map ([Cockpit]). */
    canvasFirst: Boolean = true,
    /** The last crash's report, kept until shared or put away. */
    crashReport: String? = null,
    onShareCrash: () -> Unit = {},
) {
    // The start is a flight through space: stars at home, a tunnel while the GPS searches, a jump at
    // the first good position, and the map comes in at the flash. Opened mid-drive: straight to the map.
    // Opened while a drive was already running (back from Waze, the small window): no flight. A
    // drive started from this screen always flies, even when its first position comes before the
    // screen sees it running (the demo's comes within milliseconds).
    var openedMidDrive by remember { mutableStateOf(running) }
    LaunchedEffect(running) { if (!running) openedMidDrive = false }
    // The animations turned off in the settings (the default): a drive lands at once, the map comes
    // with the first position, and home comes straight back at the stop.
    val flightWanted = UserSettings.state.collectAsState().value.flight
    var landed by remember(running) { mutableStateOf(running && (!flightWanted || openedMidDrive && snapshot?.speedKmh != null)) }
    var flightOver by remember(running) { mutableStateOf(landed) }
    // The jump itself has begun: the flight's words rush past.
    var diving by remember(running) { mutableStateOf(false) }
    var minFlightDone by remember(running) { mutableStateOf(false) }
    var weakFixWaited by remember(running) { mutableStateOf(false) }
    val hasFix = snapshot != null
    LaunchedEffect(running) {
        if (running) {
            delay(MIN_FLIGHT_MS)
            minFlightDone = true
        }
    }
    // Indoors or in a deep street the speed may stay unknown: the map comes anyway after a while.
    LaunchedEffect(running, hasFix) {
        if (running && hasFix) {
            delay(WEAK_FIX_WAIT_MS)
            weakFixWaited = true
        }
    }
    val fixGood = hasFix && (snapshot?.speedKmh != null || weakFixWaited || demo)
    // Locked on: the flight stays in the tunnel while the roads around load, so the map lands
    // whole (speed limits and radars on the road); offline, it does not wait forever.
    var roadsWaited by remember(running) { mutableStateOf(false) }
    LaunchedEffect(running, fixGood) {
        if (running && fixGood) {
            delay(ROADS_WAIT_MS)
            roadsWaited = true
        }
    }
    val roadsOk = demo || data.roadsReady || roadsWaited
    val phase = when {
        !running -> FlightPhase.IDLE
        landed || (fixGood && roadsOk && minFlightDone) -> FlightPhase.ARRIVE
        else -> FlightPhase.SEARCH
    }
    // The demo has no GPS: its satellites lock by themselves during the flight.
    var demoLocked by remember(running) { mutableIntStateOf(0) }
    LaunchedEffect(running, demo) {
        while (running && demo && demoLocked < 4) {
            delay(650)
            demoLocked++
        }
    }
    val sky = if (demo) GpsInfo(used = demoLocked, visible = 9) else gps
    // A drive that had reached the map just ended (seen at the change itself): the way back, the
    // arrival backwards. A flight cut short only lets the tunnel slow down.
    val wasLanded = remember { booleanArrayOf(false) }
    val comingHome = remember(running) { !running && wasLanded[0] && flightWanted }
    wasLanded[0] = running && landed
    // Where the driver is, kept after the drive: the globe dives onto it, and the way back leaves from it.
    var home by remember { mutableStateOf<LatLon?>(null) }
    LaunchedEffect(snapshot?.position) { snapshot?.position?.let { home = it } }
    val sound = rememberWarpSound()
    val soundScope = rememberCoroutineScope()
    val hostView = LocalView.current
    var heardPhase by remember { mutableStateOf<FlightPhase?>(null) }
    LaunchedEffect(phase, flightOver) {
        val before = heardPhase
        heardPhase = phase
        when {
            phase == FlightPhase.SEARCH && !flightOver -> {
                if (before == FlightPhase.IDLE) {
                    sound.musicAway()
                    sound.engage()
                    delay(ENGAGE_MS - 600L)
                }
                sound.startHum()
            }
            phase == FlightPhase.ARRIVE && before == FlightPhase.SEARCH -> {
                // The lock-on, the jump and the boom are one sound, the pictures follow it; the
                // hum dies away under it.
                sound.arrive()
                sound.fadeHum(400)
            }
            else -> {
                if (phase == FlightPhase.IDLE) {
                    sound.musicNow()
                    if (comingHome) sound.homecoming()
                }
                sound.fadeHum()
            }
        }
    }
    // The way back takes the whole screen too: the status bar comes back with home.
    var homeBound by remember { mutableStateOf(false) }
    LaunchedEffect(comingHome) {
        if (!comingHome) return@LaunchedEffect
        homeBound = true
        delay(HOMECOMING_MS.toLong())
        homeBound = false
    }
    // A long search (indoors, cold GPS): the music does not wait for the jump.
    LaunchedEffect(phase) {
        if (phase != FlightPhase.SEARCH) return@LaunchedEffect
        delay(MUSIC_AWAY_MAX_MS)
        soundScope.launch { sound.musicBack() }
    }
    // Each satellite locked during the search: a soft note, higher each time.
    var heardLocks by remember(running) { mutableIntStateOf(0) }
    LaunchedEffect(sky.used, phase) {
        val n = sky.used.coerceAtMost(4)
        if (phase == FlightPhase.SEARCH && n > heardLocks) {
            heardLocks = n
            sound.lock(n)
        }
    }

    // From "Démarrer" the map shows where the phone last was while the satellites come (a pale dot),
    // as the big map apps do; the alerts wait for the first real fix.
    val lastKnown by DriveState.lastKnown.collectAsState()
    val showMap = running && (hasFix || lastKnown != null) && landed
    // Music mode: the Canvas keeps most of the screen (the setting, the default), rising a little more
    // when stopped; with the map first, it rises only when slow. An alert, a section or a road
    // hazard always brings the map back.
    val alerting = Cockpit.alerting(snapshot)
    val focus by animateFloatAsState(
        if (media == null) 0f else Cockpit.music(snapshot?.speedKmh, canvasFirst, alerting),
        spring(dampingRatio = 1f, stiffness = Spring.StiffnessVeryLow),
        label = "musicMode",
    )
    // On the road the buttons step back (smaller, the shortcuts folded away): nothing to touch by
    // accident, more room for the road; slow or stopped, they come back.
    var cruising by remember(running) { mutableStateOf(false) }
    LaunchedEffect(snapshot?.speedKmh) { cruising = Cockpit.cruising(snapshot?.speedKmh, cruising) }
    // Upright, the whole screen follows the moment ([Cockpit.Scene]): stopped, a small speed and a
    // big player; on the road, the speed grows and the player thins; fast or near a radar, the
    // speed, one line of music and a small Stop.
    var scene by remember(running) { mutableStateOf(Cockpit.Scene.STOPPED) }
    LaunchedEffect(snapshot?.speedKmh, alerting) { scene = Cockpit.scene(snapshot?.speedKmh, alerting, scene) }
    // Landscape (phone in a holder across, tablet, car screen): CarPlay-like, the dock on the left,
    // the scene in a panel beside it.
    val screen = LocalConfiguration.current
    val landscape = screen.screenWidthDp > screen.screenHeightDp
    // Landscape: the music has a page of its own (the Canvas whole and the player), opened from the
    // cover in the dock. It closes by itself when the map is needed: an alert, the drive's end.
    var musicPage by remember(running) { mutableStateOf(false) }
    LaunchedEffect(media == null, running && landed, alerting, landscape) {
        if (media == null || !(running && landed) || alerting || !landscape) musicPage = false
    }
    val page by animateFloatAsState(if (musicPage) 1f else 0f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow), label = "musicPage")
    // The whole drive takes the whole screen: the phone's status bar folds away, Zenith shows the
    // time itself in its place at the top left ([TopStrip]), the battery at the top right ([BatteryCorner]).
    var islandUp by remember { mutableStateOf(false) }
    ImmersiveBars(hidden = running || homeBound)
    val palette = zen
    val withMusic by animateFloatAsState(if (media != null) 1f else 0f, tween(900), label = "withMusic")
    // The arrival: the whole scene (map and Canvas, loaded during the flight) opens like a portal
    // from the heart of the tunnel at the flash, rushing in from a zoom, with a shock ring. At the
    // stop it simply steps back and fades into the stars.
    val portal = remember { Animatable(if (landed) 1f else 0f) }
    var sceneUp by remember { mutableStateOf(running) }
    LaunchedEffect(running, showMap) {
        when {
            showMap -> {
                sceneUp = true
                portal.animateTo(1f, tween(PORTAL_MS, easing = FastOutSlowInEasing))
            }
            running -> {
                sceneUp = true
                portal.snapTo(0f)
            }
            portal.value > 0f -> {
                portal.animateTo(0f, tween(CLOSE_MS, easing = FastOutSlowInEasing))
                sceneUp = false
            }
            else -> sceneUp = false
        }
    }
    // Each radar (or section) passed: a band of light sweeps down the screen, as under a gantry.
    var passes by remember { mutableIntStateOf(0) }
    var passFlash by remember { mutableStateOf(false) }
    var passedAtMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(snapshot) {
        val flash = snapshot?.events?.firstNotNullOfOrNull { event ->
            when (event) {
                is AlertEvent.Passed -> event.wouldFlash
                is AlertEvent.SectionEnded -> event.wouldFlash
                else -> null
            }
        } ?: return@LaunchedEffect
        passFlash = flash
        passedAtMs = System.currentTimeMillis()
        passes++
    }
    val pass = remember { Animatable(1f) }
    LaunchedEffect(passes) {
        if (passes > 0) {
            pass.snapTo(0f)
            pass.animateTo(1f, tween(1_200, easing = LinearOutSlowInEasing))
        }
    }
    // At night the map and the Canvas dim a little more ([Daylight]), checked every minute.
    var night by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        while (running) {
            DriveState.snapshot.value?.position?.let { night = Daylight.isNight(it, System.currentTimeMillis()) }
            delay(60_000)
        }
    }
    val nightDim by animateFloatAsState(if (night) Daylight.NIGHT_DIM else 1f, tween(2_000), label = "night")
    val lastTrip by DriveState.lastTrip.collectAsState()
    val weatherLook by SkyWatch.look.collectAsState()
    val weatherFx = UserSettings.state.collectAsState().value.weatherFx
    Box(Modifier.fillMaxSize().background(palette.bg)) {
        AnimatedVisibility(
            visible = !flightOver,
            // The way back starts under the fading scene at once; without the animations, home's sky simply fades in.
            enter = if (comingHome) EnterTransition.None else fadeIn(tween(if (flightWanted) 600 else 400)),
            exit = fadeOut(tween(200)),
        ) {
            Starfield(
                phase,
                sky,
                onDive = { diving = true },
                onLanded = {
                    landed = true
                    // At the boom: the music comes back, low under the chord, then rises.
                    soundScope.launch { sound.musicBack() }
                },
                onGone = { flightOver = true },
                modifier = Modifier.fillMaxSize(),
                comingHome = comingHome,
                home = home,
                heardAt = sound::heardAt,
                light = !palette.dark,
            )
        }
        if (running || sceneUp) {
            Box(
                Modifier.fillMaxSize().portalReveal(if (running) portal.value else 1f).graphicsLayer {
                    val k = portal.value
                    // Opening: a portal from the heart. Leaving: the whole scene steps back and fades.
                    alpha = if (running) (if (k <= 0f) 0f else 1f) else k
                    val scale = if (running) 1.35f - 0.35f * k else 0.88f + 0.12f * k
                    scaleX = scale
                    scaleY = scale
                },
            ) {
              // Landscape: the scene is a panel right of the dock, its corners round, as on a car's screen.
              Box(
                if (landscape) {
                    Modifier.fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .padding(start = DOCK_WIDTH, top = PANEL_GAP, end = PANEL_GAP, bottom = PANEL_GAP)
                        .clip(RoundedCornerShape(PANEL_RADIUS))
                } else {
                    Modifier.fillMaxSize()
                },
              ) {
                // Music ambience from the bottom: the Spotify Canvas (else the cover, blurred), under
                // the map, which melts into it. Built at Start like the map: the Canvas downloads
                // during the flight and is there at the arrival.
                media?.let {
                    MusicBackdrop(
                        it,
                        canvas = mediaCanvas,
                        // An alert on screen: the music steps back.
                        calm = snapshot?.alerts?.isNotEmpty() == true,
                        focus = maxOf(focus, page),
                        // Landscape: the panel's right part only (the 9:16 video less cropped), under
                        // the speed, a little wider in music mode; its fade is the map's in reverse,
                        // so the two always add up. On the music's page it takes the whole panel.
                        modifier = if (landscape) {
                            val width = LAND_CANVAS_WIDTH + (LAND_CANVAS_WIDE - LAND_CANVAS_WIDTH) * focus
                            Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(width + (1f - width) * page).alpha(nightDim)
                        } else {
                            Modifier.fillMaxSize().alpha(nightDim)
                        },
                        fromRight = landscape,
                        whole = page,
                    )
                }
                // Tilted map over the top of the screen. It reaches low: alone, it fades into the black
                // at the same place as ever; with music, it melts into the Canvas, a few of its lines
                // still faint over it lower down.
                DriveMap(
                    snapshot,
                    radars,
                    zones,
                    Modifier.alpha(nightDim * (1f - page)).then(when {
                        // Landscape: the whole height by the dock, melting away under the speed.
                        landscape -> Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(LAND_MAP_WIDTH)
                            .horizontalFade(blendStops(LandMapAlone, blendStops(LandMapOverCanvas, LandMapInMusicMode, focus), withMusic).mirrored())
                        withMusic > 0f -> Modifier.fillMaxWidth().fillMaxHeight(MAP_HEIGHT)
                            .verticalFade(blendStops(MapWhole, blendStops(MapOverCanvas, MapInMusicMode, focus), withMusic))
                        else -> Modifier.fillMaxWidth().fillMaxHeight(MAP_HEIGHT)
                    }),
                    // The car where it always was on screen, the map now taller; in landscape a
                    // little low, to see far ahead in the short height.
                    carAt = if (landscape) 0.62 else 0.28 / MAP_HEIGHT,
                    carX = if (landscape) LAND_CAR_X else 0.5,
                    lastKnown = lastKnown,
                    overlay = when {
                        landscape -> landMapShade(palette.bg)
                        media != null -> mapOverMusic(palette.bg)
                        else -> mapAlone(palette.bg)
                    },
                )
                // The weather falls on the map only, masked like it: never over the Canvas, the
                // speed or the buttons; an alert or music mode pushes it back ([Sky.strength]).
                if (weatherFx) {
                    WeatherLayer(
                        weatherLook,
                        Sky.strength(weatherLook, alerting, focus),
                        snapshot?.speedKmh,
                        alerting,
                        if (landscape) {
                            Modifier.alpha(1f - page).align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(LAND_MAP_WIDTH)
                                .horizontalFade(blendStops(LandMapOverCanvas, LandMapInMusicMode, focus).mirrored())
                        } else {
                            Modifier.fillMaxWidth().fillMaxHeight(MAP_HEIGHT)
                                .verticalFade(blendStops(MapOverCanvas, MapInMusicMode, focus))
                        },
                    )
                }
                if (landscape) Box(Modifier.matchParentSize().border(0.75.dp, palette.rim, RoundedCornerShape(PANEL_RADIUS)))
              }
            }
            if (running) ShockRing(portal.value, modifier = Modifier.fillMaxSize())
        }
        // At home the weather falls over the stars, fading out before the buttons; not in the tunnel.
        if (weatherFx && !running && !comingHome) {
            WeatherLayer(
                weatherLook,
                Sky.strength(weatherLook, alerting = false, musicFocus = 0f),
                null,
                alerting = false,
                Modifier.fillMaxSize().verticalFade(HomeWeather),
            )
        }
        // The flight's words, under the globe at the tunnel's heart; "Position verrouillée" a beat,
        // then they rush past the viewer as the jump begins.
        AnimatedVisibility(
            visible = phase == FlightPhase.SEARCH || (phase == FlightPhase.ARRIVE && !diving && !landed),
            enter = fadeIn(tween(600, delayMillis = 550)) +
                slideInVertically(tween(800, delayMillis = 550, easing = FastOutSlowInEasing)) { it / 4 },
            exit = fadeOut(tween(300)) + scaleOut(tween(400), targetScale = 1.8f),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val globe = minOf(maxWidth, maxHeight) * GLOBE_SHARE
                val outage by DriveState.gpsOutage.collectAsState()
                FlightCaption(
                    sky,
                    demo,
                    Modifier.align(Alignment.TopCenter).padding(top = maxHeight * HEART_Y + globe * 1.75f + 16.dp),
                    locked = phase == FlightPhase.ARRIVE,
                    roadsLoading = fixGood && !roadsOk,
                    outage = outage,
                )
            }
        }
        // Too fast near a radar: a soft red light breathes out of the alert island.
        DangerGlow(on = landed && snapshot?.alerts?.firstOrNull()?.overLimit == true, modifier = Modifier.fillMaxSize())
        RadarPassWave(pass.value, passFlash, Modifier.fillMaxSize())
        // Home, flight and speed swap with a zoom: the flight's caption rushes past the viewer as the
        // speed arrives. A little lower than the middle while driving, so the car arrow on the map stays clear.
        val view = when {
            !running -> HomeView.IDLE
            !landed -> HomeView.FLIGHT
            else -> HomeView.DRIVE
        }
        val homeView: @Composable () -> Unit = {
            AnimatedContent(
                view,
                transitionSpec = {
                    when {
                        // Start: home rushes past the viewer as the tunnel forms.
                        initialState == HomeView.IDLE && targetState == HomeView.FLIGHT ->
                            EnterTransition.None
                                .togetherWith(fadeOut(tween(450)) + scaleOut(tween(600, easing = FastOutSlowInEasing), targetScale = 2.4f))
                        initialState == HomeView.FLIGHT && targetState == HomeView.DRIVE ->
                            (fadeIn(tween(250, delayMillis = 50)) + scaleIn(spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow), initialScale = 1.5f))
                                .togetherWith(fadeOut(tween(300)) + scaleOut(tween(350), targetScale = 2.6f))
                        // Back from a drive: the speed steps back with the scene; home comes out of
                        // the distance as the Earth drifts away.
                        // The take-off backwards: home comes back from the viewer's side, the way it
                        // left, and lands with a little give.
                        initialState == HomeView.DRIVE && targetState == HomeView.IDLE && comingHome ->
                            (fadeIn(tween(300, delayMillis = 450)) + scaleIn(tween(750, delayMillis = 400, easing = EaseOutBack), initialScale = 2.4f))
                                .togetherWith(fadeOut(tween(250)) + scaleOut(tween(400), targetScale = 0.85f))
                        // Without the animations: home is simply back, at once.
                        targetState == HomeView.IDLE && !flightWanted ->
                            (fadeIn(tween(300, delayMillis = 100)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.92f))
                                .togetherWith(fadeOut(tween(200)) + scaleOut(tween(250), targetScale = 0.95f))
                        // A flight cut short: home comes out of the distance as the stars slow down.
                        targetState == HomeView.IDLE ->
                            (fadeIn(tween(700, delayMillis = 350)) + scaleIn(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessVeryLow), initialScale = 0.55f))
                                .togetherWith(fadeOut(tween(300)) + scaleOut(tween(500), targetScale = 0.7f))
                        else ->
                            (fadeIn(tween(500, delayMillis = 150)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow), initialScale = 0.9f))
                                .togetherWith(fadeOut(tween(250)) + scaleOut(tween(250), targetScale = 1.05f))
                    }.using(SizeTransform(clip = false))
                },
                contentAlignment = Alignment.Center,
                label = "home",
            ) { shown ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when (shown) {
                        HomeView.IDLE -> Idle(data, logo = minOf(232f, screen.screenWidthDp * 0.6f, screen.screenHeightDp * 0.42f).dp) {
                            UiSound.play(UiSound.Kind.SUCCESS, hostView, long = true)
                            onDemo()
                        }
                        // The flight's words sit under the globe, drawn over the whole screen.
                        HomeView.FLIGHT -> Spacer(Modifier.height(1.dp))
                        // In landscape the speed has its own column, beside the map.
                        HomeView.DRIVE -> if (landscape) {
                            Spacer(Modifier.height(1.dp))
                        } else {
                            // As big as the moment asks: small when stopped, the whole width's worth on a fast road.
                            val ring by animateDpAsState(
                                (scene.ring * (screen.screenWidthDp / SCENE_WIDTH_DP).coerceIn(0.85f, 1.35f)).dp,
                                spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow),
                                label = "sceneRing",
                            )
                            Dashboard(snapshot, Modifier.padding(top = if (showMap) 72.dp else 0.dp), ring = ring, shade = scene == Cockpit.Scene.ALERT)
                        }
                    }
                }
            }
        }
        val musicCard: @Composable ColumnScope.() -> Unit = {
            // After the arrival, the rest settles in one after the other, from the speed down to the music.
            AnimatedVisibility(
                visible = running && landed && (media != null || musicPrompt),
                enter = fadeIn(tween(400, delayMillis = 200)) + slideInVertically(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) { it / 2 },
                exit = DriveOut,
            ) {
                // Nothing plays yet: the same strip says to start the music, then gives way to the player.
                Crossfade(media == null, animationSpec = tween(350), label = "musicPrompt") { none ->
                    val playing = media
                    if (none || playing == null) {
                        MusicPrompt(compact = scene.player != Cockpit.Player.BIG, onOpen = onMusicLaunch)
                    } else {
                        MediaBar(
                            playing,
                            form = scene.player,
                            onOpen = onMediaOpen,
                            onLike = onMediaLike,
                            onPrevious = onMediaPrevious,
                            onPlayPause = onMediaPlayPause,
                            onNext = onMediaNext,
                            onSeek = onMediaSeek,
                        )
                    }
                }
            }
        }
        // The map's credits, required, in one short line (the full ones are in the settings).
        val credits: @Composable ColumnScope.() -> Unit = {
            AnimatedVisibility(visible = !running, enter = if (comingHome) BottomInLate else BottomIn, exit = BottomOut) {
                Text(
                    "© OpenStreetMap · OpenFreeMap",
                    color = zen.dim.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                )
            }
        }
        // The phone's status bar is folded away while driving: its own room, kept, holds Zenith's
        // time and battery at the top left.
        val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding().coerceAtLeast(24.dp)
        if (!landscape) {
            Column(
                // Upright on a tablet: one column in the middle, not buttons stretched across the screen.
                modifier = Modifier.align(Alignment.TopCenter).fillMaxHeight().widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.statusBarsIgnoringVisibility))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The chips' room, kept: they sit in the top left corner, over the map.
                Spacer(Modifier.height(32.dp))
                UpdateBanner(update, canInstall, running, onInstallUpdate)
                CrashBanner(visible = !running && crashReport != null, onShareCrash)
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { homeView() }
                Spacer(Modifier.height(12.dp))
                TripCard(lastTrip.takeIf { !running }, comingHome)
                musicCard()
                ActionBar(
                    running = running,
                    driving = running && landed,
                    full = scene.fullActions,
                    navApps = navApps,
                    onOpenNavApp = onOpenNavApp,
                    onStart = onStart,
                    onStop = onStop,
                    onOpenSettings = onOpenSettings,
                    comingHome = comingHome,
                )
                credits()
            }
            // The top left corner: the time and the battery in the status bar's room, the chips under
            // them, flush with the edge. They step aside while the alert island is out over them.
            val cornerAlpha by animateFloatAsState(if (islandUp) 0f else 1f, tween(250), label = "corner")
            Column(
                Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp)
                    .alpha(cornerAlpha),
            ) {
                TopStrip(visible = running && landed, height = statusTop)
                StatusChips(running && landed, gps, data, demo, snapshot, Modifier.padding(top = 10.dp))
            }
            BatteryCorner(
                visible = running && landed,
                height = statusTop,
                modifier = Modifier.align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(end = 20.dp)
                    .alpha(cornerAlpha),
            )
        } else {
            // Landscape (phone in a holder across, tablet, car screen), CarPlay-like: the dock of
            // controls on the left, nearest the driver, one under the other: the time and battery,
            // the apps, the music (its cover, and "next" under it), and Start or Stop at the bottom;
            // no player on the scene: the cover opens the music's own page. The scene in a panel beside it,
            // the map by the dock melting into the music's video under the speed, as upright the
            // map melts into it under the speed. Nothing in the dock moves when the car speeds up:
            // Stop only steps back.
            val tile = ((screen.screenHeightDp - 200) / 3.6f).coerceIn(44f, 64f).dp
            val drivingUi = running && landed
            val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
            // Home's part, right of the dock: the banners, home, the last trip and the credits.
            Column(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.statusBarsIgnoringVisibility))
                    .padding(start = DOCK_WIDTH, end = 16.dp, top = 12.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 520.dp)) {
                    UpdateBanner(update, canInstall, running, onInstallUpdate)
                    CrashBanner(visible = !running && crashReport != null, onShareCrash)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { homeView() }
                Column(Modifier.widthIn(max = 460.dp)) {
                    TripCard(lastTrip.takeIf { !running }, comingHome)
                    credits()
                }
            }
            // The speed over the music's side of the panel, as big as the room allows.
            BoxWithConstraints(
                Modifier.fillMaxSize().windowInsetsPadding(sides)
                    .padding(start = DOCK_WIDTH, top = PANEL_GAP, end = PANEL_GAP, bottom = PANEL_GAP),
            ) {
                val ring = minOf(maxHeight - 70.dp, maxWidth * LAND_SPEED_ROOM * 0.92f).coerceIn(140.dp, 330.dp)
                Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(LAND_SPEED_ROOM), contentAlignment = Alignment.Center) {
                    // The plain one: inside the box, the column's own version is not in scope.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = view == HomeView.DRIVE && !musicPage,
                        enter = fadeIn(tween(250, delayMillis = 50)) + scaleIn(spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow), initialScale = 1.5f),
                        exit = fadeOut(tween(250)) + scaleOut(tween(400), targetScale = 0.85f),
                    ) {
                        Dashboard(snapshot, ring = ring)
                    }
                }
                // The music's page: the Canvas whole behind, the player, the speed kept in a corner.
                androidx.compose.animation.AnimatedVisibility(
                    visible = musicPage && media != null,
                    modifier = Modifier.clip(RoundedCornerShape(PANEL_RADIUS)),
                    enter = fadeIn(tween(350, delayMillis = 120)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.96f),
                    exit = fadeOut(tween(200)),
                ) {
                    media?.let {
                        MusicPage(
                            it,
                            snapshot,
                            onBack = { musicPage = false },
                            onOpen = onMediaOpen,
                            onLike = onMediaLike,
                            onPrevious = onMediaPrevious,
                            onPlayPause = onMediaPlayPause,
                            onNext = onMediaNext,
                            onSeek = onMediaSeek,
                        )
                    }
                }
            }
            // The chips at the top left of the panel, over the map; aside while the island is out.
            StatusChips(
                drivingUi,
                gps,
                data,
                demo,
                snapshot,
                Modifier.align(Alignment.TopStart).windowInsetsPadding(sides)
                    .padding(start = DOCK_WIDTH + 14.dp, top = PANEL_GAP + 12.dp)
                    .alpha(if (islandUp) 0f else 1f - page),
            )
            // The dock.
            Column(
                Modifier.align(Alignment.TopStart).width(DOCK_WIDTH).fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                    .padding(bottom = PANEL_GAP + 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // In the status bar's room, folded away while driving: the time, the battery under it.
                Box(Modifier.height(statusTop + 4.dp), contentAlignment = Alignment.BottomCenter) {
                    androidx.compose.animation.AnimatedVisibility(visible = drivingUi, enter = fadeIn(tween(500, delayMillis = 300)), exit = fadeOut(tween(200))) {
                        Clock()
                    }
                }
                AnimatedVisibility(visible = drivingUi, enter = fadeIn(tween(500, delayMillis = 400)), exit = fadeOut(tween(200))) {
                    BatteryLevel(Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(14.dp))
                // Home: the settings.
                AnimatedVisibility(
                    visible = !running,
                    enter = if (comingHome) BottomInLate else fadeIn(tween(400, delayMillis = 300)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.7f),
                    exit = fadeOut(tween(200)) + scaleOut(tween(250), targetScale = 0.8f),
                ) {
                    DockTile("Réglages", tile, sound = UiSound.Kind.OPEN, onClick = onOpenSettings) {
                        Icon(Glyphs.gear, contentDescription = null, tint = zen.text, modifier = Modifier.size(tile * 0.42f))
                    }
                }
                // Driving: the apps, then the music, popping in one after the other after the arrival.
                navApps.take(2).forEachIndexed { i, app ->
                    AnimatedVisibility(
                        visible = drivingUi,
                        enter = fadeIn(tween(400, delayMillis = 300 + 100 * i)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.6f),
                        exit = fadeOut(tween(200)) + scaleOut(tween(250), targetScale = 0.8f),
                    ) {
                        AppTile(app, tile, onOpenNavApp)
                    }
                }
                AnimatedVisibility(
                    visible = drivingUi && (media != null || musicPrompt),
                    enter = fadeIn(tween(400, delayMillis = 500)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.6f),
                    exit = fadeOut(tween(200)) + scaleOut(tween(250), targetScale = 0.8f),
                ) {
                    MusicTile(
                        media,
                        tile,
                        open = musicPage,
                        // Not while the map is needed: the cover says no (silent, a short buzz).
                        onToggle = { if (alerting && !musicPage) UiSound.failed() else musicPage = !musicPage },
                        onLaunch = onMusicLaunch,
                        onNext = onMediaNext,
                    )
                }
                Spacer(Modifier.weight(1f))
                StartStop(
                    running,
                    onStart,
                    onStop,
                    compact = running && cruising,
                    modifier = Modifier.width(DOCK_WIDTH - 16.dp).height(if (running) 52.dp else 58.dp),
                    fixedHeight = true,
                    fontSize = 15.sp,
                )
            }
        }
        // Radars, sections and passes: the island out of the camera, over everything.
        if (running && landed) AlertIsland(snapshot, passedAtMs, passFlash, landscape, Modifier.fillMaxSize(), onShown = { islandUp = it })
    }
}

/**
 * GPS and data chips, one under the other, flush left; they appear while something is pending and
 * fade once all is fine.
 */
@Composable
private fun StatusChips(
    running: Boolean,
    gps: GpsInfo,
    data: DataStatus,
    demo: Boolean,
    snapshot: DriveSnapshot?,
    modifier: Modifier = Modifier,
) {
    // No position at all (GPS lost, location off): said in place of the tunnel's estimate.
    val outage by DriveState.gpsOutage.collectAsState()
    // The last one kept, so the chip fades out with its own words.
    var outageShown by remember { mutableStateOf(GpsOutage.LOST) }
    LaunchedEffect(outage) { outage?.let { outageShown = it } }
    val lost = running && !demo && outage != null
    val estimated = snapshot?.estimated == true && !lost
    val gpsGood = (gps.accuracyM ?: 99.0) <= 15
    var showGps by remember { mutableStateOf(true) }
    LaunchedEffect(gpsGood, running) {
        if (gpsGood) {
            delay(3_000)
            showGps = false
        } else {
            showGps = true
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.Start) {
        AnimatedVisibility(visible = running && demo, enter = ChipIn, exit = ChipOut) {
            Chip("Démo · trajet simulé", Color(0xFF0A84FF))
        }
        AnimatedVisibility(visible = running && !demo && estimated, enter = ChipIn, exit = ChipOut) {
            Chip("Tunnel · position estimée", Orange)
        }
        AnimatedVisibility(visible = lost, enter = ChipIn, exit = ChipOut) {
            Chip((outage ?: outageShown).label, Orange)
        }
        // A road the private radar cars keep driving at this time of the week: one chip at a time,
        // the itinerary's comes back after it.
        val patrol = snapshot?.patrol == true && !estimated && !lost
        AnimatedVisibility(visible = running && patrol, enter = ChipIn, exit = ChipOut) {
            Chip("Voiture radar possible", Orange)
        }
        // Control itinerary: a movable radar may be anywhere along it.
        val zone = snapshot?.zone
        AnimatedVisibility(visible = running && zone != null && !patrol && !estimated && !lost, enter = ChipIn, exit = ChipOut) {
            Chip("Itinéraire de contrôle · ${((zone?.remainingM ?: 0.0) / 1_000).roundToInt().coerceAtLeast(1)} km", Orange)
        }
        AnimatedVisibility(visible = running && !demo && !estimated && !lost && zone == null && !patrol && showGps, enter = ChipIn, exit = ChipOut) {
            val text = when {
                gps.accuracyM == null -> "Satellites ${gps.used}/${gps.visible} · recherche"
                gpsGood -> "GPS ±${gps.accuracyM.roundToInt()} m · ${gps.used} sat."
                else -> "GPS faible ±${gps.accuracyM.roundToInt()} m · ${gps.used}/${gps.visible}"
            }
            Chip(text, if (gpsGood) Green else Orange)
        }
        AnimatedVisibility(visible = data.loading || data.error != null, enter = ChipIn, exit = ChipOut) {
            Chip(data.error ?: "Chargement des routes…", if (data.error != null) Orange else SignGray)
        }
    }
}

@Composable
private fun Chip(text: String, dot: Color, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.then(if (onClick != null) Modifier.tap(shape = RoundedCornerShape(50), onClick = onClick) else Modifier).glass(RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, color = zen.text, fontSize = 13.sp, maxLines = 1, softWrap = false)
    }
}

/** After a crash, at home: one tap shares what happened (the driver decides where it goes). */
@Composable
private fun CrashBanner(visible: Boolean, onShare: () -> Unit) {
    AnimatedVisibility(visible = visible) {
        Text(
            "Zenith s'est fermé la dernière fois · toucher pour envoyer le rapport",
            color = zen.text,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                .tap(shape = RoundedCornerShape(12.dp), sound = UiSound.Kind.OPEN, lift = 1.03f, onClick = onShare)
                .glass(RoundedCornerShape(12.dp)).padding(12.dp),
        )
    }
}

/** [driving]: an update is never installed during a drive (Zenith restarts with it), it waits for the stop. */
@Composable
private fun UpdateBanner(update: UpdateState, canInstall: Boolean, driving: Boolean, onInstall: () -> Unit) {
    val text = when (update) {
        is UpdateState.Downloading -> "Téléchargement de la version ${update.version}… ${(update.progress * 100).roundToInt()} %"
        is UpdateState.Ready -> when {
            !canInstall -> "Version ${update.version} prête · toucher pour autoriser les mises à jour"
            driving -> "Version ${update.version} prête · installée à l'arrêt"
            else -> "Version ${update.version} prête · toucher pour installer"
        }
        is UpdateState.Installing -> "Installation de la version ${update.version}…"
        is UpdateState.NeedsConfirmation -> "Version ${update.version} · confirme l'installation"
        // Put off: it keeps saying so on home, not during a drive.
        is UpdateState.PutOff -> if (driving) null else "Mise à jour ${update.version} · toucher pour installer"
        else -> null
    }
    val waits = update is UpdateState.Ready || update is UpdateState.PutOff
    AnimatedVisibility(visible = text != null) {
        Text(
            text.orEmpty(),
            color = zen.text,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                .tap(enabled = waits && !(driving && canInstall), shape = RoundedCornerShape(12.dp), lift = 1.03f, onClick = onInstall)
                .glass(RoundedCornerShape(12.dp)).padding(12.dp),
        )
    }
}

@Composable
private fun Idle(data: DataStatus, logo: Dp, onDemo: () -> Unit) {
    // The logo, big, breathing softly, with a red glow behind it.
    val breath = rememberInfiniteTransition(label = "logo")
    val scale by breath.animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(2_200), RepeatMode.Reverse), label = "scale")
    val glow by breath.animateFloat(0.10f, 0.28f, infiniteRepeatable(tween(2_200), RepeatMode.Reverse), label = "glow")
    // Each time home appears (opening, back from a drive), the red glow blooms wide and settles.
    val bloom = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        delay(900)
        bloom.animateTo(0f, tween(1_600, easing = FastOutSlowInEasing))
    }
    // The drawing leaves a margin for launcher masks: the box is lower than the picture, which
    // spills over it evenly, so the name sits close under the arc.
    Box(Modifier.height(logo * 0.72f), contentAlignment = Alignment.Center) {
        Box(
            Modifier.requiredSize(logo * 0.8f).scale(scale * (1f + 0.7f * bloom.value))
                .background(Brush.radialGradient(listOf(Red.copy(alpha = glow + 0.35f * bloom.value), Color.Transparent)), CircleShape),
        )
        // Hidden: a long press on the logo starts the simulated drive.
        Image(
            painterResource(if (zen.dark) R.drawable.ic_logo_foreground else R.drawable.ic_logo_ink),
            contentDescription = null,
            modifier = Modifier.requiredSize(logo).scale(scale).pointerInput(Unit) { detectTapGestures(onLongPress = { onDemo() }) },
        )
    }
    Text("Zenith", color = zen.text, fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
    Spacer(Modifier.height(10.dp))
    // One quiet line: how many radars, and how fresh the base is (the dot says it at a glance).
    // The radars in memory count up as the screen opens, like a dashboard waking up.
    val counted = remember { Animatable(0f) }
    LaunchedEffect(data.radarCount) { counted.animateTo(data.radarCount.toFloat(), tween(1_400, easing = FastOutSlowInEasing)) }
    val radars = counted.value.roundToInt()
    val updated = data.radarsUpdatedMs
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (data.radarCount > 0 && updated != null) {
            val fresh = System.currentTimeMillis() - updated < 24 * 3_600_000L
            Box(Modifier.size(7.dp).background(if (fresh) Green else Orange, CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            when {
                data.radarCount == 0 -> "Radars et limitations chargés au démarrage"
                updated == null -> "${thousands(radars)} radars"
                else -> "${thousands(radars)} radars · à jour ${freshness(updated)}"
            },
            color = zen.dim,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** "à 15:35" today, "hier à 15:35", else "le 31/10". */
private fun freshness(ms: Long): String {
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val now = java.util.Calendar.getInstance()
    val days = (now.get(java.util.Calendar.YEAR) - then.get(java.util.Calendar.YEAR)) * 366 +
        now.get(java.util.Calendar.DAY_OF_YEAR) - then.get(java.util.Calendar.DAY_OF_YEAR)
    val time = "%02d:%02d".format(then.get(java.util.Calendar.HOUR_OF_DAY), then.get(java.util.Calendar.MINUTE))
    return when (days) {
        0 -> "à $time"
        1 -> "hier à $time"
        else -> "le %02d/%02d".format(then.get(java.util.Calendar.DAY_OF_MONTH), then.get(java.util.Calendar.MONTH) + 1)
    }
}

/** Back home after a drive: what it was, in a few numbers; fades by itself or at a touch. */
@Composable
private fun TripCard(summary: TripSummary?, comingHome: Boolean) {
    // Kept while it leaves, so it does not empty before fading.
    var shown by remember { mutableStateOf<TripSummary?>(null) }
    if (summary != null) shown = summary
    LaunchedEffect(summary) {
        if (summary == null) return@LaunchedEffect
        delay(TripStats.SHOWN_MS + if (comingHome) HOMECOMING_MS.toLong() else 0L)
        DriveState.clearLastTrip()
    }
    AnimatedVisibility(
        visible = summary != null,
        enter = fadeIn(tween(500, delayMillis = if (comingHome) 800 else 300)) +
            scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow), initialScale = 0.9f),
        exit = fadeOut(tween(300)) + scaleOut(tween(300), targetScale = 0.95f),
    ) {
        val trip = shown ?: return@AnimatedVisibility
        Column(
            Modifier.fillMaxWidth().padding(bottom = 12.dp)
                .tap(shape = RoundedCornerShape(20.dp), lift = 0.98f) { DriveState.clearLastTrip() }
                .glass(RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Text("Trajet terminé", color = zen.dim, fontSize = 13.sp)
            Spacer(Modifier.height(2.dp))
            Text(trip.headline(), color = zen.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(trip.details(), color = zen.secondary, fontSize = 14.sp)
        }
    }
}

/**
 * The bottom of the upright screen, one bar of glass that follows the moment. At home: Start, wide
 * and white, and the settings, round, beside it. Driving: the two navigation apps round Stop,
 * hairlines between them. Fast or near a radar: it shrinks to a small Stop alone, nothing to touch
 * by accident.
 */
@Composable
private fun ActionBar(
    running: Boolean,
    /** The drive has reached the map (not the flight). */
    driving: Boolean,
    /** The apps round Stop ([Cockpit.Scene.fullActions]). */
    full: Boolean,
    navApps: List<NavApp>,
    onOpenNavApp: (NavApp) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
    comingHome: Boolean,
) {
    val home = !running
    val small = driving && !full
    val settle = spring<Dp>(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow)
    val width by animateFloatAsState(if (small) 0.42f else 1f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow), label = "barWidth")
    val height by animateDpAsState(
        when {
            home -> 68.dp
            small -> 42.dp
            else -> 56.dp
        },
        settle,
        label = "barHeight",
    )
    val inset by animateDpAsState(if (home) 6.dp else 0.dp, settle, label = "barInset")
    val shortcuts = driving && full && navApps.isNotEmpty()
    val bar = RoundedCornerShape(50)
    Row(
        Modifier.widthIn(max = ACTION_BAR_MAX).fillMaxWidth(width).height(height).glass(bar).padding(inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        navApps.getOrNull(0)?.let { app ->
            AnimatedVisibility(
                visible = shortcuts,
                enter = fadeIn(tween(400, delayMillis = 350)) + expandHorizontally(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(200)) + shrinkHorizontally(tween(350)),
            ) {
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    NavAppButton(app, onOpenNavApp, Modifier.width(112.dp).fillMaxHeight())
                    BarHairline()
                }
            }
        }
        StartStop(
            running,
            onStart,
            onStop,
            compact = small,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            fixedHeight = true,
            fontSize = if (small) 15.sp else 18.sp,
            inBar = true,
        )
        navApps.getOrNull(1)?.let { app ->
            AnimatedVisibility(
                visible = shortcuts,
                enter = fadeIn(tween(400, delayMillis = 450)) + expandHorizontally(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Start),
                exit = fadeOut(tween(200)) + shrinkHorizontally(tween(350), shrinkTowards = Alignment.Start),
            ) {
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    BarHairline()
                    NavAppButton(app, onOpenNavApp, Modifier.width(112.dp).fillMaxHeight())
                }
            }
        }
        // Home: the settings, round, at the end of the bar.
        AnimatedVisibility(
            visible = home,
            enter = (if (comingHome) fadeIn(tween(400, delayMillis = 650)) else fadeIn(tween(400, delayMillis = 300))) +
                expandHorizontally(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Start),
            exit = fadeOut(tween(150)) + shrinkHorizontally(tween(300), shrinkTowards = Alignment.Start),
        ) {
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true)
                        .tap(shape = CircleShape, sound = UiSound.Kind.OPEN, lift = 1.1f, onClick = onOpenSettings).glass(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Glyphs.gear, contentDescription = "Réglages", tint = zen.text, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

/** Between two parts of the bottom bar. */
@Composable
private fun BarHairline() {
    Box(Modifier.width(0.75.dp).fillMaxHeight(0.46f).background(zen.text.copy(alpha = 0.16f)))
}

/**
 * The app's own icon, as its launcher shows it: asked from the phone each time (nothing of theirs
 * is kept in Zenith). Null when the phone will not give it: the name alone, or our own tile.
 */
@Composable
private fun rememberAppIcon(app: NavApp): ImageBitmap? {
    val context = LocalContext.current
    return remember(app.packageName) { app.icon(context)?.asImageBitmap() }
}

/** One navigation app in the bottom bar: its icon and its name. */
@Composable
private fun NavAppButton(app: NavApp, onOpen: (NavApp) -> Unit, modifier: Modifier) {
    val icon = rememberAppIcon(app)
    Row(
        modifier.tap(shape = RoundedCornerShape(50), sound = UiSound.Kind.OPEN) { onOpen(app) }.semantics { contentDescription = "Ouvrir ${app.label}" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)))
            Spacer(Modifier.width(8.dp))
        }
        Text(app.label, color = zen.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Under a tile of the landscape dock: its name in small, as under an app on CarPlay. */
@Composable
private fun TileLabel(text: String) {
    Text(
        text,
        color = zen.text.copy(alpha = 0.88f),
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        style = TextStyle(shadow = Shadow(zen.halo.copy(alpha = 0.7f), blurRadius = 8f)),
        modifier = Modifier.width(DOCK_WIDTH - 12.dp).padding(top = 4.dp, bottom = 8.dp),
    )
}

/** A square glass tile of the landscape dock, its name under it. */
@Composable
private fun DockTile(label: String, size: Dp, sound: UiSound.Kind, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(size * 0.27f)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).tap(shape = shape, sound = sound, lift = 1.1f, onClick = onClick).glass(shape)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { content() }
        TileLabel(label)
    }
}

/** The two colours of a navigation app's tile, top to bottom, when the phone does not give the app's icon. */
private fun appColors(label: String): Pair<Color, Color> = when (label) {
    "Waze" -> Color(0xFF4FD8FF) to Color(0xFF0B9BD8)
    "Maps" -> Color(0xFF5BE27A) to Color(0xFF1E9E48)
    else -> Color(0xFF64B5FF) to Color(0xFF0A6CE0)
}

/** A navigation app in the landscape dock: its own icon (else a coloured tile with an arrow), its name under it. */
@Composable
private fun AppTile(app: NavApp, size: Dp, onOpen: (NavApp) -> Unit) {
    val shape = RoundedCornerShape(size * 0.27f)
    val (top, bottom) = appColors(app.label)
    val icon = rememberAppIcon(app)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).tap(shape = shape, sound = UiSound.Kind.OPEN, lift = 1.1f) { onOpen(app) }
                .clip(shape).background(Brush.verticalGradient(listOf(top, bottom))).background(zen.sheen).border(0.75.dp, zen.rim, shape)
                .semantics { contentDescription = "Ouvrir ${app.label}" },
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(icon, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Glyphs.navigate, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.48f))
            }
        }
        TileLabel(app.label)
    }
}

/**
 * The music in the landscape dock, like one more app: the cover, and a small "next" under it. A
 * touch on the cover opens the music's page ([open]: a ring round the tile), another comes back to
 * the map. Nothing plays yet: a note, "Musique", and a touch opens the music app.
 */
@Composable
private fun MusicTile(
    media: MediaInfo?,
    size: Dp,
    open: Boolean,
    onToggle: () -> Unit,
    onLaunch: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(size * 0.27f)
    val ring by animateFloatAsState(if (open) 1f else 0f, tween(250), label = "musicTileRing")
    val ringColor = zen.text
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size)
                .tap(
                    shape = shape,
                    sound = if (media == null || !open) UiSound.Kind.OPEN else UiSound.Kind.CLOSE,
                    lift = 1.1f,
                    onClick = if (media == null) onLaunch else onToggle,
                )
                .drawWithContent {
                    drawContent()
                    if (ring > 0f) {
                        drawRoundRect(
                            ringColor.copy(alpha = 0.85f * ring),
                            cornerRadius = CornerRadius(this.size.minDimension * 0.27f),
                            style = Stroke(2.dp.toPx()),
                        )
                    }
                }
                .glass(shape)
                .semantics { contentDescription = if (media == null) "Ouvrir l'appli de musique" else "Musique : ${media.title}" },
            contentAlignment = Alignment.Center,
        ) {
            val art = media?.art
            if (art != null) {
                Image(art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Glyphs.music, contentDescription = null, tint = zen.text.copy(alpha = 0.85f), modifier = Modifier.size(size * 0.42f))
            }
        }
        if (media == null) {
            TileLabel("Musique")
        } else {
            Spacer(Modifier.height(6.dp))
            DockNext(size, media.canControl, onNext)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Dashboard(
    s: DriveSnapshot?,
    modifier: Modifier = Modifier,
    ring: Dp = 260.dp,
    /** A soft shadow behind the ring: near a radar the map is whole and bright under the speed. */
    shade: Boolean = false,
) {
    val limit = s?.limitKmh
    // Straight from each GPS fix, ahead of the rest of the drive (the demo has only its snapshot).
    val live by DriveState.liveSpeed.collectAsState()
    // No position now (GPS lost, location off): no speed, as before the first fix, not the last one frozen.
    val outage by DriveState.gpsOutage.collectAsState()
    val speed = if (outage != null) null else live ?: s?.speedKmh
    // Short roll between two fixes: the number glides but keeps up with the car.
    val animatedSpeed by animateIntAsState(speed ?: 0, tween(250, easing = LinearOutSlowInEasing), label = "speed")
    val color by animateColorAsState(speedColor(speed, limit, zen.text), label = "speedColor")
    // Waiting for the GPS: the dashes breathe instead of sitting still.
    val searching = rememberInfiniteTransition(label = "searching")
    val searchAlpha by searching.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "searchAlpha")
    // A halo of the background's colour so the digits stay readable over the map.
    val halo = TextStyle(shadow = Shadow(zen.halo, blurRadius = 28f))
    val dim = zen.dim
    // The ring: 260 upright; across, as big as the middle column allows.
    val compact = ring < 220.dp
    val shadeAlpha by animateFloatAsState(if (shade) 0.5f else 0f, tween(500), label = "ringShade")
    val shadeColor = zen.bg
    Column(
        modifier.drawBehind {
            if (shadeAlpha > 0f) {
                drawCircle(
                    Brush.radialGradient(0f to shadeColor.copy(alpha = shadeAlpha), 0.6f to shadeColor.copy(alpha = shadeAlpha * 0.7f), 1f to Color.Transparent, radius = size.minDimension * 0.72f),
                    radius = size.minDimension * 0.72f,
                )
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(s?.road?.segment?.name ?: " ", color = dim, fontSize = if (compact) 14.sp else 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = halo)
        Spacer(Modifier.height(4.dp))
        SpeedRing(
            speed,
            limit,
            color,
            ring,
            sign = { LimitSign(limit ?: 0, uncertain = s?.limitSource.isGuess(), size = ring * (60f / 260f), rain = rainBadge(s)) },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (speed == null) "--" else animatedSpeed.toString(),
                    color = color,
                    fontSize = (ring.value * 108f / 260f).sp,
                    fontWeight = FontWeight.Bold,
                    // Fixed-width digits, set tight: the number does not jump as it changes.
                    letterSpacing = (-4).sp,
                    style = halo.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.alpha(if (speed == null) searchAlpha else 1f),
                )
                Text("km/h", color = dim, fontSize = if (compact) 13.sp else 15.sp)
            }
        }
        val ahead = s?.limitAhead
        Text(
            ahead?.let { "${it.limitKmh} dans ${distanceText(it.distanceM)}" } ?: " ",
            color = dim,
            fontSize = 15.sp,
            style = halo,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Round limit sign; gray ring when the limit is only inferred (road type, built-up area or not). */
@Composable
internal fun LimitSign(limitKmh: Int, uncertain: Boolean, size: Dp = 104.dp, rain: SkyKind? = null) {
    // A new limit pops in and sends out a ring, so the eye catches the change.
    val pop = remember { Animatable(1f) }
    val ring = remember { Animatable(1f) }
    LaunchedEffect(limitKmh) {
        launch {
            ring.snapTo(0f)
            ring.animateTo(1f, tween(900, easing = LinearOutSlowInEasing))
        }
        pop.snapTo(1.15f)
        pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow))
    }
    val edge = if (uncertain) SignGray else Red
    Box(
        modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }.size(size)
            .drawBehind {
                val k = ring.value
                if (k < 1f) {
                    drawCircle(edge.copy(alpha = 0.6f * (1f - k)), radius = this.size.minDimension / 2 * (1f + 0.7f * k), style = Stroke(3.dp.toPx() * (1f - k) + 0.5f))
                }
            }
            .background(Color.White, CircleShape)
            .border(size * 0.106f, edge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            limitKmh.toString(),
            color = Color.Black,
            fontSize = (size.value * if (limitKmh >= 100) 0.327f else 0.385f).sp,
            fontWeight = FontWeight.Bold,
        )
        // Lowered by the rain rule: a drop (a flake in snow) on the sign's shoulder says why.
        AnimatedVisibility(
            visible = rain != null,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = size * 0.12f, y = -size * 0.08f),
            enter = fadeIn() + scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow), initialScale = 0.3f),
            exit = fadeOut() + scaleOut(targetScale = 0.3f),
        ) {
            var last by remember { mutableStateOf(rain ?: SkyKind.RAIN) }
            LaunchedEffect(rain) { rain?.let { last = it } }
            PrecipBadge(last, size * 0.4f)
        }
    }
}

/** Blue disc with a white raindrop, or a snowflake in snow. */
@Composable
private fun PrecipBadge(kind: SkyKind, size: Dp) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = center
        drawCircle(Color(0xFF0A84FF), r)
        drawCircle(Color.White, r, style = Stroke(r * 0.12f))
        if (kind == SkyKind.SNOW) {
            val arm = r * 0.55f
            for (k in 0 until 3) {
                val a = Math.toRadians(90.0 + 60.0 * k)
                val dx = (cos(a) * arm).toFloat()
                val dy = (sin(a) * arm).toFloat()
                drawLine(Color.White, Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y + dy), strokeWidth = r * 0.16f, cap = StrokeCap.Round)
            }
        } else {
            val drop = Path().apply {
                moveTo(c.x, c.y - r * 0.58f)
                cubicTo(c.x + r * 0.18f, c.y - r * 0.25f, c.x + r * 0.42f, c.y + r * 0.02f, c.x + r * 0.42f, c.y + r * 0.2f)
                cubicTo(c.x + r * 0.42f, c.y + r * 0.45f, c.x + r * 0.22f, c.y + r * 0.6f, c.x, c.y + r * 0.6f)
                cubicTo(c.x - r * 0.22f, c.y + r * 0.6f, c.x - r * 0.42f, c.y + r * 0.45f, c.x - r * 0.42f, c.y + r * 0.2f)
                cubicTo(c.x - r * 0.42f, c.y + r * 0.02f, c.x - r * 0.18f, c.y - r * 0.25f, c.x, c.y - r * 0.58f)
                close()
            }
            drawPath(drop, Color.White)
        }
    }
}

/** Start, then Stop; [compact] on the road: lower and quieter, still there. */
@Composable
private fun StartStop(
    running: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(),
    /** In a row of fixed height: the word centred in it, no padding of its own. */
    fixedHeight: Boolean = false,
    /** Smaller in the landscape dock. */
    fontSize: TextUnit = 18.sp,
    /** Part of the bottom bar: a pill, white at home, and no glass of its own while driving (the bar's). */
    inBar: Boolean = false,
) {
    val shape = if (inBar) RoundedCornerShape(50) else RoundedCornerShape(18.dp)
    val bg by animateColorAsState(
        when {
            !running -> zen.prominent
            inBar -> zen.prominent.copy(alpha = 0f)
            else -> zen.glass
        },
        label = "buttonBg",
    )
    val ringColor = zen.prominent
    val height by animateDpAsState(if (compact) 9.dp else 18.dp, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow), label = "buttonHeight")
    val quiet by animateFloatAsState(if (compact) 0.7f else 1f, tween(500), label = "buttonQuiet")
    // At home, the Start button sends out a soft ring of light now and then: the one thing to touch.
    val ping = rememberInfiniteTransition(label = "startPing")
    val wave by ping.animateFloat(0f, 1f, infiniteRepeatable(tween(2_600, easing = FastOutSlowInEasing)), label = "startWave")
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .drawBehind {
                if (running || wave > 0.7f) return@drawBehind
                val k = wave / 0.7f
                val grow = 10.dp.toPx() * k
                drawRoundRect(
                    ringColor.copy(alpha = 0.35f * (1f - k)),
                    topLeft = Offset(-grow, -grow),
                    size = Size(size.width + grow * 2, size.height + grow * 2),
                    cornerRadius = CornerRadius((if (inBar) size.height / 2 else 18.dp.toPx()) + grow),
                    style = Stroke(1.5.dp.toPx()),
                )
            }
            // Only the touch: the flight and the way back are the sound. Without them, Start and Stop have their own.
            .tap(
                shape = shape,
                sound = when {
                    UserSettings.state.collectAsState().value.flight -> UiSound.Kind.SILENT
                    running -> UiSound.Kind.OFF
                    else -> UiSound.Kind.ON
                },
                lift = 1.04f,
                glow = if (running) zen.press else if (zen.dark) PressShade else PressLight,
                onClick = if (running) onStop else onStart,
            )
            .then(if (inBar) Modifier.clip(shape).background(bg) else Modifier.glass(shape, bg))
            .then(if (fixedHeight) Modifier else Modifier.padding(vertical = height))
            .alpha(quiet),
    ) {
        // The word rolls over, like a switch flipping.
        AnimatedContent(
            running,
            transitionSpec = {
                (slideInVertically(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(tween(250)))
                    .togetherWith(slideOutVertically(tween(250)) { -it } + fadeOut(tween(200)))
            },
            label = "startStop",
        ) { on ->
            Text(
                if (on) "Arrêter" else "Démarrer",
                color = if (on) StopRed else zen.onProminent,
                fontSize = fontSize,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * In the status bar's room, folded away while driving: the time at the top left, iOS-like (the
 * battery is at the top right, [BatteryCorner]). Nothing at home or in flight (the phone's own bar
 * is there, or nothing).
 */
@Composable
private fun TopStrip(visible: Boolean, height: Dp) {
    Box(Modifier.height(height), contentAlignment = Alignment.CenterStart) {
        AnimatedVisibility(visible = visible, enter = fadeIn(tween(500, delayMillis = 300)), exit = fadeOut(tween(200))) {
            Clock()
        }
    }
}

/** The top right corner, as on the phone's own bar: the battery, level with the time on the left. */
@Composable
private fun BatteryCorner(visible: Boolean, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier.height(height), contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(visible = visible, enter = fadeIn(tween(500, delayMillis = 300)), exit = fadeOut(tween(200))) {
            BatteryLevel()
        }
    }
}

/** The time in small, iOS-like: semibold, fixed-width digits, a soft halo over the map; turns with the minute. */
@Composable
private fun Clock() {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(((60 - now.second) * 1_000L - now.nano / 1_000_000).coerceAtLeast(200))
        }
    }
    Text(
        "%02d:%02d".format(now.hour, now.minute),
        color = zen.text.copy(alpha = 0.92f),
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        style = TextStyle(shadow = Shadow(zen.halo.copy(alpha = 0.7f), blurRadius = 10f), fontFeatureSettings = "tnum"),
    )
}

/** What the battery says: its level in percent, and whether it is charging. */
private data class Battery(val percent: Int, val charging: Boolean)

private fun batteryOf(intent: Intent): Battery? {
    if (!intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    return Battery(
        (level * 100 / scale).coerceIn(0, 100),
        status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
    )
}

/**
 * The phone's battery, as the status bar showed it: the percent and a small battery, green while
 * charging, red at 20 % and under. Nothing on a car head unit (no battery of its own).
 */
@Composable
private fun BatteryLevel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val headUnit = remember { HeadUnit.isHeadUnit(context) }
    var battery by remember { mutableStateOf<Battery?>(null) }
    if (!headUnit) {
        DisposableEffect(Unit) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    battery = batteryOf(intent)
                }
            }
            // A sticky broadcast: the current level comes back at once.
            ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
                ?.let { battery = batteryOf(it) }
            onDispose { runCatching { context.unregisterReceiver(receiver) } }
        }
    }
    val b = battery ?: return
    val text = zen.text
    val fill = when {
        b.charging -> Green
        b.percent <= 20 -> Red
        else -> text
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${b.percent} %",
            color = text.copy(alpha = 0.92f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(shadow = Shadow(zen.halo.copy(alpha = 0.7f), blurRadius = 10f), fontFeatureSettings = "tnum"),
        )
        Canvas(Modifier.padding(start = 6.dp).size(width = 25.dp, height = 12.dp)) {
            val nub = 2.dp.toPx()
            val body = Size(size.width - nub - 1.dp.toPx(), size.height)
            val r = CornerRadius(3.5.dp.toPx())
            drawRoundRect(text.copy(alpha = 0.4f), size = body, cornerRadius = r, style = Stroke(1.dp.toPx()))
            val inset = 2.dp.toPx()
            drawRoundRect(
                fill,
                topLeft = Offset(inset, inset),
                size = Size((body.width - inset * 2) * b.percent / 100f, body.height - inset * 2),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
            drawRoundRect(
                text.copy(alpha = 0.4f),
                topLeft = Offset(body.width + 1.dp.toPx(), size.height * 0.32f),
                size = Size(nub, size.height * 0.36f),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
        }
    }
}

/** Speed digits: [plain] (white, black by day), orange just under the limit, red above it. */
internal fun speedColor(speedKmh: Int?, limitKmh: Int?, plain: Color = Color.White): Color = when {
    speedKmh == null || limitKmh == null -> plain
    speedKmh > limitKmh -> Red
    speedKmh >= limitKmh - 3 -> Orange
    else -> plain
}

/** Limit inferred rather than signposted: shown with a gray ring. */
/** The drop on the limit sign: the rain rule lowered this limit; a flake when it snows. */
@Composable
internal fun rainBadge(s: DriveSnapshot?): SkyKind? {
    if (s?.rainLowered != true) return null
    val look by SkyWatch.look.collectAsState()
    return if (look.kind == SkyKind.SNOW) SkyKind.SNOW else SkyKind.RAIN
}

fun LimitSource?.isGuess() = this == LimitSource.INFERRED || this == LimitSource.AREA

private fun thousands(n: Int) = "%,d".format(n).replace(',', ' ')

internal fun distanceText(m: Double): String =
    if (m < 1_000) "${(m / 10).roundToInt() * 10} m" else "%.1f km".format(m / 1_000).replace('.', ',')
