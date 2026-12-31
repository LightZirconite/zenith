package zenith.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import zenith.core.ControlZone
import zenith.core.DriveSnapshot
import zenith.core.LatLon
import zenith.core.LimitSource
import zenith.core.Radar
import kotlin.math.cos
import kotlin.math.sin
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zenith.core.AlertEvent
import zenith.core.Cockpit
import zenith.core.Daylight
import zenith.core.ScreenRest
import zenith.core.Sky
import zenith.core.SkyKind
import zenith.core.TripStats
import zenith.core.TripSummary
import kotlin.math.roundToInt
import zenith.core.HomeLayout
import zenith.core.Moves

private val Red = Color(0xFFFF3B30)
private val Orange = Color(0xFFFF9F0A)
private val Green = Color(0xFF30D158)
/** The gray ring of a limit only inferred. */
private val SignGray = Color(0xFF8E8E93)

/**
 * Shows the content through a circle around the tunnel's heart ([HEART_Y] down the screen), with a
 * soft rim: 0 nothing, 1 everything, no mask at all.
 */
private fun Modifier.portalReveal(at: () -> Float): Modifier {
    return graphicsLayer { compositingStrategy = if (at() < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
        drawContent()
        val progress = at()
        if (progress >= 1f) return@drawWithContent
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

/** The map is shown when it has drawn itself, or after this (no network, or a map this phone cannot draw). */
private const val MAP_WAIT_MS = 1_500L

/** The scene while the map loads under it: nothing to see, yet drawn. */
private const val LOADING_ALPHA = 0.01f

/** Home's buttons rise back into place, and leave at Start. */
private val BottomIn = arriving(Moves.turnMs(2)) + slideInVertically(Moves.ARRIVE.spec(Moves.turnMs(2))) { it / 3 }

/** After a drive, as the Earth dwindles into the stars. */
private val BottomInLate = fadeIn(tween(400, delayMillis = 650)) +
    slideInVertically(tween(600, delayMillis = 550, easing = EaseOutBack)) { it }
private val BottomOut = leaving()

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

/** The widths of [Cockpit.Scene] are those of a phone this wide; a wider screen scales them, within reason. */
private const val SCENE_WIDTH_DP = 390f

/** "Arrêter", in a red soft enough to sit quietly on glass. */
private val StopRed = Color(0xFFFF6961)

/** The bottom bar is never wider than this (a tablet upright). */
private val ACTION_BAR_MAX = 560.dp

/** The dock's tiles pop in from a little smaller than the rest. */
private const val DOCK_FROM = 0.75f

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
    onPauseDrive: () -> Unit,
    onInstallUpdate: () -> Unit,
    navApps: List<NavApp> = emptyList(),
    onOpenNavApp: (NavApp) -> Unit = {},
    demo: Boolean = false,
    onDemo: () -> Unit = {},
    /** « Ignorer » under an alert, with the radar's id, and « Annuler » just after. */
    onIgnore: (String) -> Unit = {},
    onRestoreIgnored: () -> Unit = {},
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
    // The way back takes the whole screen too: the status bar comes back with home.
    var homeBound by remember { mutableStateOf(false) }
    // The start is a flight through space: stars at home, a tunnel while the GPS searches, a jump at
    // the first good position, and the map comes in at the flash. Opened mid-drive: straight to the map.
    // Opened while a drive was already running (back from Waze, the small window): no flight. A
    // drive started from this screen always flies, even when its first position comes before the
    // screen sees it running (the demo's comes within milliseconds).
    var openedMidDrive by remember { mutableStateOf(running) }
    LaunchedEffect(running) { if (!running) openedMidDrive = false }
    // Home wakes up again after each drive.
    LaunchedEffect(running) { if (running) homeAwake = false }
    // The animations turned off in the settings (the default): a drive lands at once, the map comes
    // with the first position, and home comes straight back at the stop.
    // As it was at Start: a phone that gets hot on the way does not change how the drive ends.
    val flies = UserSettings.state.collectAsState().value.flies
    var flightWanted by remember { mutableStateOf(flies) }
    // What the scene shows: the drive as it is, then, once stopped, as it was while it fades away. Its
    // music, its speed and its radars must not empty in front of the driver.
    val shown = heldWhile(running, snapshot)
    val shownMedia = heldWhile(running, media)
    val shownRadars = heldWhile(running, radars)
    val shownZones = heldWhile(running, zones)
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
    val sound = rememberWarpSound(flightWanted)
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
    LaunchedEffect(comingHome) {
        if (!comingHome) return@LaunchedEffect
        homeBound = true
        delay(HOMECOMING_MS.toLong())
        homeBound = false
    }
    LaunchedEffect(running, homeBound, flies) { if (!running && !homeBound) flightWanted = flies }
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
    // The map and the music's video take the phone a moment to build: once Start's movement is over
    // ([Moves.SETTLE_MS]), then shown when the map has drawn itself, or [MAP_WAIT_MS] later (no network).
    var sceneUp by remember { mutableStateOf(running) }
    var mapReady by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        if (!openedMidDrive) delay(Moves.SETTLE_MS)
        sceneUp = true
    }
    LaunchedEffect(sceneUp) {
        mapReady = false
        if (!sceneUp) return@LaunchedEffect
        delay(MAP_WAIT_MS)
        mapReady = true
    }
    val showMap = running && (hasFix || lastKnown != null) && landed && mapReady
    // Music mode: the Canvas keeps most of the screen (the setting, the default), rising a little more
    // when stopped; with the map first, it rises only when slow. An alert, a section or a road
    // hazard always brings the map back.
    val alerting = Cockpit.alerting(shown)
    // These follow the scene picture by picture: read while drawing or placing, never here, or the
    // whole screen would be computed again at each one.
    val musicBehind = shownMedia != null && Fluid.level.movingVideo
    // Where the video does not play, the cover, melted beforehand and laid over the map ([MusicStill]):
    // as on the road whatever the speed, painted again only for a track, an alert or the music's page.
    val musicStill = shownMedia != null && !Fluid.level.movingVideo
    val focusTo = when {
        musicBehind -> Cockpit.music(shown?.speedKmh, canvasFirst, alerting)
        musicStill && canvasFirst && !alerting -> Cockpit.MUSIC_ON_ROAD
        else -> 0f
    }
    val focus by animateFloatAsState(
        focusTo,
        Moves.DRIFT.spec(),
        label = "musicMode",
    )
    // The whole screen follows the moment ([Cockpit.Scene]). Upright: stopped, a small speed and a
    // big player; on the road, the speed grows and the player thins; fast or near a radar, the
    // speed, one line of music and a small Stop. Across: the speed grows and comes toward the
    // middle, then the dock keeps only the music and a small Stop.
    var scene by remember(running) { mutableStateOf(Cockpit.Scene.STOPPED) }
    LaunchedEffect(snapshot?.speedKmh, alerting) { scene = Cockpit.scene(snapshot?.speedKmh, running && alerting, scene) }
    val shownScene = heldWhile(running, scene)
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
    val page by animateFloatAsState(if (heldWhile(running, musicPage)) 1f else 0f, Moves.GLIDE.spec(), label = "musicPage")
    // The whole drive takes the whole screen: the phone's status bar folds away, Zenith shows the
    // time itself in its place at the top left ([TopStrip]), the battery at the top right ([BatteryCorner]).
    var islandUp by remember { mutableStateOf(false) }
    ImmersiveBars(hidden = running || homeBound)
    val palette = zen
    val withMusic by animateFloatAsState(if (musicBehind) 1f else 0f, Moves.DRIFT.spec(), label = "withMusic")
    val melted by remember { derivedStateOf { withMusic > 0f } }
    // The arrival: the whole scene (map and Canvas, loaded during the flight) opens like a portal
    // from the heart of the tunnel at the flash, rushing in from a zoom, with a shock ring. At the
    // stop it simply steps back and fades into the stars. Without the flight there is no tunnel to
    // open from: the scene settles into place over the stars, which leave once it covers them.
    val portal = remember { Animatable(if (landed) 1f else 0f) }
    var sceneOpen by remember(running) { mutableStateOf(running && portal.value == 1f) }
    LaunchedEffect(running, showMap) {
        when {
            showMap -> {
                portal.animateTo(1f, if (flightWanted) tween(PORTAL_MS, easing = FastOutSlowInEasing) else Moves.DRIFT.spec())
                sceneOpen = true
            }
            running -> if (!sceneOpen) portal.snapTo(0f)
            else -> {
                if (portal.value > 0f) portal.animateTo(0f, if (flightWanted) tween(CLOSE_MS, easing = FastOutSlowInEasing) else Moves.GLIDE.spec())
                // Taken down once home is in place, not under its movement.
                delay(Moves.SETTLE_MS)
                sceneUp = false
            }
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
    val driver by UserSettings.state.collectAsState()
    val weatherFx = driver.weatherFx
    // At rest: on battery with nothing to watch, all but the speed, the limit and the island is dimmed
    // ([ScreenRest]); lit again before an alert, or at the first touch, which still does what it does.
    val rest = remember { ScreenRest() }
    var resting by remember { mutableStateOf(false) }
    var videoPlays by remember { mutableStateOf(false) }
    val lost by DriveState.gpsOutage.collectAsState()
    if (running && landed) {
        RestWatch(rest, snapshot, demo, allowed = driver.restScreen && !videoPlays && !musicPage && lost == null) { resting = it }
    }
    val dimmed by animateFloatAsState(if (resting) 1f else 0f, if (resting) tween(REST_MS) else tween(Moves.FADE_IN_MS), label = "rest")
    val aside = Modifier.graphicsLayer { alpha = 1f - (1f - ScreenRest.SIDE_ALPHA) * dimmed }
    Box(
        Modifier.fillMaxSize().background(palette.bg).pointerInput(rest) {
            awaitPointerEventScope {
                while (true) {
                    // Seen on its way down to what it touches, and left to it.
                    if (awaitPointerEvent(PointerEventPass.Initial).type != PointerEventType.Press) continue
                    rest.touched(SystemClock.elapsedRealtime())
                    resting = false
                }
            }
        },
    ) {
        AnimatedVisibility(
            // Without the flight, home's sky stays until the scene has opened over it.
            visible = !flightOver || !flightWanted && !sceneOpen,
            // Back from a drive it is there at once, under the fading scene.
            enter = EnterTransition.None,
            exit = fadeOut(tween(Moves.FADE_IN_MS)),
        ) {
            Starfield(
                if (flightWanted) phase else FlightPhase.IDLE,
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
        if (sceneUp) {
            Box(
                Modifier.fillMaxSize().portalReveal { if (running && flightWanted) portal.value else 1f }.graphicsLayer {
                    val k = portal.value
                    // Opening: a portal from the heart. Leaving: the whole scene steps back and fades.
                    // Never quite 0 while it loads: Android draws nothing of a layer at 0, not even the map's first picture.
                    alpha = if (running && flightWanted) (if (k <= 0f) LOADING_ALPHA else 1f) else k.coerceAtLeast(LOADING_ALPHA)
                    val scale = when {
                        !running -> 0.94f + 0.06f * k
                        flightWanted -> 1.35f - 0.35f * k
                        else -> 1.05f - 0.05f * k
                    }
                    scaleX = scale
                    scaleY = scale
                },
            ) {
              // Landscape: the scene is a panel right of the dock, its corners round, as on a car's screen.
              Box(
                if (landscape) {
                    Modifier.landPanel().clip(RoundedCornerShape(PANEL_RADIUS))
                } else {
                    Modifier.fillMaxSize()
                },
              ) {
                // Music ambience from the bottom: the Spotify Canvas (else the cover, blurred), under
                // the map, which melts into it. Built at Start like the map: the Canvas downloads
                // during the flight and is there at the arrival.
                shownMedia?.takeIf { musicBehind || melted }?.let {
                    MusicBackdrop(
                        it,
                        canvas = mediaCanvas,
                        // An alert on screen: the music steps back.
                        calm = shown?.alerts?.isNotEmpty() == true,
                        focus = { maxOf(focus, page) },
                        // Landscape: the panel's right part only (the 9:16 video less cropped), under
                        // the speed, a little wider in music mode; its fade is the map's in reverse,
                        // so the two always add up. On the music's page it takes the whole panel.
                        modifier = if (landscape) {
                            Modifier.align(Alignment.CenterEnd).fillMaxHeight().widthShare {
                                val width = LAND_CANVAS_WIDTH + (LAND_CANVAS_WIDE - LAND_CANVAS_WIDTH) * focus
                                width + (1f - width) * page
                            }.graphicsLayer { alpha = nightDim }
                        } else {
                            Modifier.fillMaxSize().graphicsLayer { alpha = nightDim }
                        },
                        fromRight = landscape,
                        whole = { page },
                        onVideo = { videoPlays = it },
                    )
                }
                // Tilted map over the top of the screen. It reaches low: alone, it fades into the black
                // at the same place as ever; with music, it melts into the Canvas, a few of its lines
                // still faint over it lower down.
                DriveMap(
                    shown,
                    shownRadars,
                    shownZones,
                    Modifier.graphicsLayer { alpha = nightDim * (1f - page) }.then(when {
                        // Landscape: the whole height by the dock, melting away under the speed.
                        landscape && melted -> Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(LAND_MAP_WIDTH)
                            .horizontalFade { blendStops(LandMapAlone, blendStops(LandMapOverCanvas, LandMapInMusicMode, focus), withMusic).mirrored() }
                        // Alone over the plain background: no mask to pay for.
                        landscape -> Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(LAND_MAP_WIDTH)
                            .horizontalCover(palette.bg, LandMapAlone.mirrored())
                        melted -> Modifier.fillMaxWidth().fillMaxHeight(MAP_HEIGHT)
                            .verticalFade { blendStops(MapWhole, blendStops(MapOverCanvas, MapInMusicMode, focus), withMusic) }
                        else -> Modifier.fillMaxWidth().fillMaxHeight(MAP_HEIGHT)
                    }),
                    // The car where it always was on screen, the map now taller; in landscape a
                    // little low, to see far ahead in the short height.
                    carAt = if (landscape) 0.62 else 0.28 / MAP_HEIGHT,
                    carX = if (landscape) LAND_CAR_X else 0.5,
                    lastKnown = lastKnown,
                    overlay = when {
                        landscape -> landMapShade(palette.bg)
                        musicBehind || musicStill -> mapOverMusic(palette.bg)
                        else -> mapAlone(palette.bg)
                    },
                    resting = resting,
                    onReady = { mapReady = true },
                )
                // The weather falls on the map only, masked like it: never over the Canvas, the
                // speed or the buttons; an alert or music mode pushes it back ([Sky.strength]).
                if (weatherFx) {
                    WeatherLayer(
                        weatherLook,
                        Sky.strength(weatherLook, alerting, focusTo),
                        shown?.speedKmh,
                        alerting,
                        if (landscape) {
                            Modifier.graphicsLayer { alpha = 1f - page }.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(LAND_MAP_WIDTH)
                                .horizontalFade { blendStops(LandMapOverCanvas, LandMapInMusicMode, focus).mirrored() }
                        } else {
                            Modifier.fillMaxWidth().fillMaxHeight(MAP_HEIGHT)
                                .verticalFade { blendStops(MapOverCanvas, MapInMusicMode, focus) }
                        },
                    )
                }
                // The last cover kept, so it leaves whole when the music stops.
                var stillArt by remember { mutableStateOf<Bitmap?>(null) }
                if (musicStill) stillArt = shownMedia.art
                androidx.compose.animation.AnimatedVisibility(musicStill, enter = EnterTransition.None, exit = fadeOut(tween(Moves.FADE_IN_MS))) {
                    val wide = landscape && heldWhile(running, musicPage)
                    val map = if (landscape) {
                        blendStops(LandMapOverCanvas, LandMapInMusicMode, focusTo).mirrored().within(0f, LAND_MAP_WIDTH, after = 0f)
                    } else {
                        blendStops(MapOverCanvas, MapInMusicMode, focusTo).within(0f, MAP_HEIGHT, after = 0f)
                    }
                    MusicStill(
                        stillArt,
                        backdropStill(
                            map,
                            calm = shown?.alerts?.isNotEmpty() == true,
                            focus = if (wide) 1f else focusTo,
                            dim = if (night) Daylight.NIGHT_DIM else 1f,
                            fromRight = landscape,
                            width = LAND_CANVAS_WIDTH + (LAND_CANVAS_WIDE - LAND_CANVAS_WIDTH) * focusTo,
                            whole = wide,
                        ),
                        Modifier.fillMaxSize(),
                    )
                }
                if (landscape) Box(Modifier.matchParentSize().border(0.75.dp, palette.rim, RoundedCornerShape(PANEL_RADIUS)))
              }
            }
            if (running && flightWanted) ShockRing({ portal.value }, modifier = Modifier.fillMaxSize())
        }
        // At home the weather falls over the stars, fading out before the buttons; not in the tunnel.
        AnimatedVisibility(
            visible = weatherFx && !running && !comingHome,
            enter = fadeIn(tween(Moves.FADE_IN_MS)),
            exit = fadeOut(tween(Moves.FADE_OUT_MS)),
        ) {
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
        val danger = landed && snapshot?.alerts?.firstOrNull()?.overLimit == true
        if (landscape) {
            BoxWithConstraints(Modifier.landPanel().clip(RoundedCornerShape(PANEL_RADIUS))) {
                DangerGlow(danger, Modifier.fillMaxSize(), from = (Cockpit.mapRoomAcross(maxWidth.value, maxHeight.value) / 2).dp)
            }
        } else {
            DangerGlow(danger, Modifier.fillMaxSize())
        }
        RadarPassWave({ pass.value }, passFlash, Modifier.fillMaxSize())
        // At rest, over the map and the scenery; the speed, its limit and the island are drawn above it.
        val veil = if (palette.dark) ScreenRest.VEIL_DARK else ScreenRest.VEIL_LIGHT
        Box(Modifier.fillMaxSize().drawBehind { if (dimmed > 0f) drawRect(Color.Black, alpha = veil * dimmed) })
        // Home, flight and speed swap with a zoom: the flight's caption rushes past the viewer as the
        // speed arrives. A little lower than the middle while driving, so the car arrow on the map stays clear.
        val view = when {
            !running -> HomeView.IDLE
            !landed -> HomeView.FLIGHT
            else -> HomeView.DRIVE
        }
        // Home's sizes, from the room inside the safe area.
        val window = LocalWindowInfo.current.containerSize
        val edges = WindowInsets.safeDrawing.union(WindowInsets.statusBarsIgnoringVisibility).asPaddingValues()
        val (roomW, roomH) = with(LocalDensity.current) {
            val sides = edges.calculateLeftPadding(LayoutDirection.Ltr) + edges.calculateRightPadding(LayoutDirection.Ltr)
            (window.width.toDp() - sides).value to (window.height.toDp() - edges.calculateTopPadding() - edges.calculateBottomPadding()).value
        }
        val across = HomeLayout.across(roomW, roomH)
        val upright = HomeLayout.upright(roomW, roomH)
        val startDemo = {
            UiSound.play(UiSound.Kind.SUCCESS, hostView, long = true)
            onDemo()
        }
        val homeView: @Composable (Modifier) -> Unit = { frame ->
            AnimatedContent(
                view,
                frame,
                transitionSpec = {
                    when {
                        // Start: home rushes past the viewer as the tunnel forms.
                        initialState == HomeView.IDLE && targetState == HomeView.FLIGHT ->
                            EnterTransition.None
                                .togetherWith(fadeOut(tween(450)) + scaleOut(tween(600, easing = FastOutSlowInEasing), targetScale = 2.4f))
                        initialState == HomeView.FLIGHT && targetState == HomeView.DRIVE ->
                            (fadeIn(tween(Moves.FADE_IN_MS)) + scaleIn(Moves.ARRIVE.spec(), initialScale = 1.4f))
                                .togetherWith(fadeOut(tween(300)) + scaleOut(tween(350), targetScale = 2.6f))
                        // Back from a drive: the speed steps back with the scene.
                        // The take-off backwards: home comes back from the viewer's side, the way it
                        // left, and lands with a little give.
                        initialState == HomeView.DRIVE && targetState == HomeView.IDLE && comingHome ->
                            (fadeIn(tween(300, delayMillis = 450)) + scaleIn(tween(750, delayMillis = 400, easing = EaseOutBack), initialScale = 2.4f))
                                .togetherWith(fadeOut(tween(250)) + scaleOut(tween(400), targetScale = 0.85f))
                        // A flight cut short: home comes out of the distance as the stars slow down.
                        initialState == HomeView.FLIGHT && targetState == HomeView.IDLE && flightWanted ->
                            (fadeIn(tween(500, delayMillis = 200)) + scaleIn(Moves.DRIFT.spec(200), initialScale = 0.6f))
                                .togetherWith(fadeOut(tween(300)) + scaleOut(tween(500), targetScale = 0.7f))
                        // Without the flight: one gives way to the other.
                        else -> arriving(Moves.turnMs(1)) togetherWith leaving()
                    }.using(SizeTransform(clip = false))
                },
                contentAlignment = Alignment.Center,
                label = "home",
            ) { place ->
                if (landscape && place == HomeView.IDLE) {
                    AcrossHome(across, data, lastTrip.takeIf { !running }, comingHome, startDemo) {
                        UpdateBanner(update, canInstall, running, onInstallUpdate)
                        CrashBanner(visible = !running && crashReport != null, onShareCrash)
                    }
                    return@AnimatedContent
                }
                // As big as the room: while it fades in, what goes past its edges is cut (the logo's red
                // glow showed as a square).
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    when (place) {
                        HomeView.IDLE -> {
                            HomeLogo(upright.logo.dp, startDemo)
                            HomeName(upright.title)
                            Spacer(Modifier.height(10.dp))
                            RadarsLine(data)
                        }
                        // The flight's words sit under the globe, drawn over the whole screen.
                        HomeView.FLIGHT -> Spacer(Modifier.height(1.dp))
                        // In landscape the speed has its own column, beside the map.
                        HomeView.DRIVE -> if (landscape) {
                            Spacer(Modifier.height(1.dp))
                        } else {
                            // As big as the moment asks: small when stopped, the whole width's worth on a fast road.
                            val ring by animateDpAsState(
                                (shownScene.ring * (screen.screenWidthDp / SCENE_WIDTH_DP).coerceIn(0.85f, 1.35f)).dp,
                                Moves.GLIDE.spec(),
                                label = "sceneRing",
                            )
                            Dashboard(shown, Modifier.padding(top = Cockpit.dashboardInset(roomH).dp), ring = ring, shade = shownScene == Cockpit.Scene.ALERT)
                        }
                    }
                }
            }
        }
        val musicCard: @Composable ColumnScope.() -> Unit = {
            // After the arrival, the rest settles in one after the other, from the speed down to the music.
            AnimatedVisibility(
                visible = running && landed && (media != null || musicPrompt),
                modifier = aside,
                enter = arriving(Moves.turnMs(3)) + slideInVertically(Moves.ARRIVE.spec(Moves.turnMs(3))) { it / 3 },
                exit = leaving(),
            ) {
                // Nothing plays yet: the same strip says to start the music, then gives way to the player.
                Crossfade(shownMedia == null, animationSpec = tween(Moves.FADE_IN_MS), label = "musicPrompt") { none ->
                    val playing = shownMedia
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
        val credits: @Composable () -> Unit = {
            AnimatedVisibility(visible = !running, enter = if (comingHome) BottomInLate else BottomIn, exit = BottomOut) {
                Text(
                    "© OpenStreetMap · OpenMapTiles · OpenFreeMap",
                    color = zen.dim.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
        // The phone's status bar is folded away while driving: its own room, kept, holds Zenith's
        // time and battery at the top left.
        val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding().coerceAtLeast(24.dp)
        val drivingUi = running && landed
        val suspendDrive: () -> Unit = {
            sound.release()
            onPauseDrive()
        }
        val suspendWidth = Cockpit.suspendWidth(landscape, scene.fullActions).dp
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
                ) { homeView(Modifier.fillMaxSize()) }
                Spacer(Modifier.height(12.dp))
                TripCard(lastTrip.takeIf { !running }, comingHome)
                musicCard()
                Row(
                    aside.widthIn(max = ACTION_BAR_MAX).fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f, fill = false)) {
                        ActionBar(
                            running = running,
                            driving = drivingUi,
                            full = scene.fullActions,
                            navApps = navApps,
                            onOpenNavApp = onOpenNavApp,
                            onStart = onStart,
                            onStop = onStop,
                            onOpenSettings = onOpenSettings,
                            comingHome = comingHome,
                            shortcutWidth = Cockpit.shortcutWidth(minOf(roomW - 40f, ACTION_BAR_MAX.value) - 64f).dp,
                        )
                    }
                    AnimatedVisibility(
                        visible = drivingUi,
                        enter = fadeIn(tween(Moves.FADE_IN_MS, Moves.turnMs(1))) + expandHorizontally(Moves.GLIDE.spec()),
                        exit = fadeOut(tween(Moves.FADE_OUT_MS)) + shrinkHorizontally(Moves.GLIDE.spec()),
                    ) {
                        val diameter by animateDpAsState(suspendWidth, Moves.GLIDE.spec(), label = "pause")
                        Row(
                            Modifier.padding(start = 8.dp).size(diameter)
                                .tap(shape = CircleShape, sound = UiSound.Kind.SILENT, onClick = suspendDrive)
                                .glass(CircleShape).semantics { contentDescription = "Suspendre" },
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(2) { Box(Modifier.size(5.dp, 18.dp).background(zen.text, RoundedCornerShape(2.dp))) }
                        }
                    }
                }
                credits()
            }
            // The top left corner: the time and the battery in the status bar's room, the chips under
            // them, flush with the edge. They step aside while the alert island is out over them.
            val cornerAlpha by animateFloatAsState(if (islandUp) 0f else 1f, tween(Moves.FADE_IN_MS), label = "corner")
            Column(
                Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp)
                    .graphicsLayer { alpha = cornerAlpha }
                    .then(aside),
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
                    .graphicsLayer { alpha = cornerAlpha }
                    .then(aside),
            )
        } else {
            // Landscape (phone in a holder across, tablet, car screen), CarPlay-like: the dock of
            // controls on the left, nearest the driver, one under the other: the time and battery,
            // the apps, the music (its cover, and "next" under it), and Start or Stop at the bottom;
            // no player on the scene: the cover opens the music's own page. The scene in a panel beside it,
            // the map by the dock melting into the music's video under the speed, as upright the
            // map melts into it under the speed. Fast or near a radar, the apps fold away
            // and Stop shrinks, as upright.
            val tile = Cockpit.dockTile(screen.screenHeightDp.toFloat()).dp
            val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
            // Home has the whole screen: no dock, its words and its buttons at the bottom left.
            homeView(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.statusBarsIgnoringVisibility)),
            )
            // The speed over the music's side of the panel, as big as the moment asks.
            BoxWithConstraints(Modifier.landPanel()) {
                val ring by animateDpAsState(shownScene.ringAcross(maxWidth.value, maxHeight.value).dp, Moves.GLIDE.spec(), label = "ringAcross")
                val room by animateFloatAsState(shownScene.roomAcross, Moves.GLIDE.spec(), label = "roomAcross")
                Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(room), contentAlignment = Alignment.Center) {
                    // The plain one: inside the box, the column's own version is not in scope.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = view == HomeView.DRIVE && !musicPage,
                        enter = arriving(Moves.turnMs(1), from = if (flightWanted) 1.4f else Moves.APPEAR_SCALE),
                        exit = leaving(),
                    ) {
                        Dashboard(shown, ring = ring, shade = shownScene == Cockpit.Scene.ALERT)
                    }
                }
                // The music's page: the Canvas whole behind, the player, the speed kept in a corner.
                androidx.compose.animation.AnimatedVisibility(
                    visible = musicPage && media != null,
                    modifier = Modifier.clip(RoundedCornerShape(PANEL_RADIUS)),
                    enter = arriving(Moves.turnMs(2), from = Moves.LEAVE_SCALE),
                    exit = leaving(),
                ) {
                    shownMedia?.let {
                        MusicPage(
                            it,
                            shown,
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
                    .graphicsLayer { alpha = if (islandUp) 0f else 1f - page }
                    .then(aside),
            )
            // The dock.
            Column(
                Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                    .width(DOCK_WIDTH).fillMaxHeight()
                    .padding(bottom = PANEL_GAP + 116.dp)
                    .verticalScroll(rememberScrollState(), enabled = drivingUi)
                    .then(aside),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // In the status bar's room, folded away while driving: the time, the battery under it.
                Box(Modifier.height(statusTop + 4.dp), contentAlignment = Alignment.BottomCenter) {
                    Appear(drivingUi, misty = true) { Clock() }
                }
                Appear(drivingUi, delayMs = Moves.turnMs(1), misty = true) {
                    BatteryLevel(Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(14.dp))
                // Driving: the apps, then the music, popping in one after the other after the arrival; the
                // apps fold away fast or near a radar, the music moves up.
                navApps.take(2).forEachIndexed { i, app ->
                    Appear(drivingUi && scene.fullActions, delayMs = Moves.turnMs(2 + i), from = DOCK_FROM, room = true) {
                        AppTile(app, tile, onOpenNavApp)
                    }
                }
                Appear(drivingUi && (media != null || musicPrompt), delayMs = Moves.turnMs(4), from = DOCK_FROM) {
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
            }
            Box(
                Modifier.align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                    .padding(start = 8.dp, bottom = PANEL_GAP + 64.dp).then(aside),
            ) {
                Appear(drivingUi, delayMs = Moves.turnMs(1), from = DOCK_FROM) {
                    DrivePauseButton("Suspendre", suspendWidth, suspendDrive)
                }
            }
            // Start and the settings at home, wide, at the bottom of its column; driving, the same bar
            // draws in to the foot of the dock and holds Stop.
            val barStart by animateDpAsState(if (running) 8.dp else across.margin.dp, Moves.GLIDE.spec(), label = "barStart")
            val barWidth by animateDpAsState(if (running) DOCK_WIDTH - 16.dp else across.column.dp, Moves.GLIDE.spec(), label = "barReach")
            val barFoot by animateDpAsState(if (running) PANEL_GAP + 4.dp else homeFoot(across), Moves.GLIDE.spec(), label = "barFoot")
            Box(
                Modifier.align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
                    .padding(start = barStart, bottom = barFoot).width(barWidth)
                    .then(aside),
            ) {
                ActionBar(
                    running = running,
                    driving = drivingUi,
                    full = scene.fullActions,
                    navApps = emptyList(),
                    onOpenNavApp = onOpenNavApp,
                    onStart = onStart,
                    onStop = onStop,
                    onOpenSettings = onOpenSettings,
                    comingHome = comingHome,
                    homeHeight = across.bar.dp,
                    docked = true,
                )
            }
            Box(
                Modifier.align(Alignment.BottomEnd).windowInsetsPadding(sides).padding(end = across.margin.dp, bottom = homeFoot(across)),
            ) { credits() }
        }
        // Radars, sections and passes: the island out of the camera, over everything; across, in the
        // panel, over the map.
        AnimatedVisibility(visible = running && landed, enter = EnterTransition.None, exit = fadeOut(tween(Moves.FADE_OUT_MS))) {
            AlertIsland(
                shown,
                passedAtMs,
                passFlash,
                landscape,
                onIgnore,
                onRestoreIgnored,
                if (landscape) Modifier.landPanel() else Modifier.fillMaxSize(),
                onShown = { islandUp = it },
            )
        }
    }
}

/** Dimming slowly, so that it is not noticed; back at once. */
private const val REST_MS = 2_500

/** Follows the drive and says when the screen may rest ([ScreenRest]); a car's own screen has no battery, and never does. */
@Composable
private fun RestWatch(rest: ScreenRest, snapshot: DriveSnapshot?, demo: Boolean, allowed: Boolean, onRest: (Boolean) -> Unit) {
    val battery = rememberBattery()
    // The demo shows it on the charger too.
    val unplugged = battery != null && (demo || !battery.charging)
    LaunchedEffect(snapshot, allowed, unplugged) {
        onRest(rest.update(ScreenRest.worthWatching(snapshot, demo), allowed && unplugged, SystemClock.elapsedRealtime(), demo))
    }
    DisposableEffect(Unit) { onDispose { onRest(false) } }
}

/** As wide as [share] of its place, read while placing: an animation moves it without computing the screen again. */
private fun Modifier.widthShare(share: () -> Float): Modifier = layout { content, room ->
    val width = (room.maxWidth * share()).roundToInt()
    val placed = content.measure(room.copy(minWidth = width, maxWidth = width))
    layout(width, placed.height) { placed.place(0, 0) }
}

/** Goes from [from] to [to] and back for ever while [on]; else still, at [from], and the phone rests. */
@Composable
private fun pulse(on: Boolean, from: Float, to: Float, spec: InfiniteRepeatableSpec<Float>): State<Float> =
    if (on) rememberInfiniteTransition(label = "pulse").animateFloat(from, to, spec, label = "pulse") else remember(from) { mutableFloatStateOf(from) }

/**
 * A halo of the background's colour round the big digits, to be read over the map. Drawn again by the
 * processor at each new number: a device to spare has a soft shade behind them instead ([Dashboard]).
 */
@Composable
internal fun digitsHalo(blur: Float): TextStyle =
    if (Fluid.level.blur) TextStyle(shadow = Shadow(zen.halo, blurRadius = blur)) else TextStyle.Default

/** Landscape: the scene's panel, right of the dock. */
@Composable
private fun Modifier.landPanel(): Modifier = fillMaxSize()
    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
    .padding(start = DOCK_WIDTH, top = PANEL_GAP, end = PANEL_GAP, bottom = PANEL_GAP)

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
    Column(modifier, horizontalAlignment = Alignment.Start) {
        Appear(running && demo, room = true) {
            Chip("Démo · trajet simulé", Color(0xFF0A84FF))
        }
        Appear(running && !demo && estimated, room = true) {
            Chip("Tunnel · position estimée", Orange)
        }
        Appear(lost, room = true) {
            Chip((outage ?: outageShown).label, Orange)
        }
        // A road the private radar cars keep driving at this time of the week: one chip at a time,
        // the itinerary's comes back after it.
        val patrol = snapshot?.patrol == true && !estimated && !lost
        Appear(running && patrol, room = true) {
            Chip("Voiture radar possible", Orange)
        }
        // Control itinerary: a movable radar may be anywhere along it.
        val zone = snapshot?.zone
        // The last distance kept, so the chip leaves with its own words.
        val distance = heldWhile(zone != null, zone?.let { Cockpit.zoneDistance(it.remainingM) })
        Appear(running && zone != null && !patrol && !estimated && !lost, room = true) {
            Row(
                Modifier.padding(bottom = 6.dp).glass(CircleShape).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Canvas(Modifier.size(14.dp)) {
                    for (x in listOf(4f, 10f)) {
                        val foot = if (x < 7f) 1.5f else 12.5f
                        drawLine(Orange, Offset(x.dp.toPx(), 2.dp.toPx()), Offset(foot.dp.toPx(), 12.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                    }
                    for (y in listOf(3, 9)) drawLine(Orange, Offset(7.dp.toPx(), y.dp.toPx()), Offset(7.dp.toPx(), (y + 2).dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
                }
                Text("Zone radar", color = zen.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Box(Modifier.size(1.dp, 12.dp).background(zen.text.copy(alpha = 0.22f)))
                Text(distance.orEmpty(), color = zen.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Appear(running && !demo && !estimated && !lost && zone == null && !patrol && showGps, room = true) {
            val text = when {
                gps.accuracyM == null -> "Satellites ${gps.used}/${gps.visible} · recherche"
                gpsGood -> "GPS ±${gps.accuracyM.roundToInt()} m · ${gps.used} sat."
                else -> "GPS faible ±${gps.accuracyM.roundToInt()} m · ${gps.used}/${gps.visible}"
            }
            Chip(text, if (gpsGood) Green else Orange)
        }
        Appear(data.loading || data.error != null, room = true) {
            Chip(data.error ?: "Chargement des routes…", if (data.error != null) Orange else SignGray)
        }
    }
}

@Composable
private fun Chip(text: String, dot: Color) {
    Row(
        // The gap to the next one goes away with it.
        Modifier.padding(bottom = 6.dp).glass(RoundedCornerShape(50))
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
    Appear(visible, room = true) {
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
    // The last words kept, so the banner does not empty before it is gone.
    var shown by remember { mutableStateOf("") }
    if (text != null) shown = text
    Appear(text != null, room = true) {
        Text(
            shown,
            color = zen.text,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                .tap(enabled = waits && !(driving && canInstall), shape = RoundedCornerShape(12.dp), lift = 1.03f, onClick = onInstall)
                .glass(RoundedCornerShape(12.dp)).padding(12.dp),
        )
    }
}

/** From the bottom of the screen to home's buttons when lying down. */
private fun homeFoot(home: HomeLayout): Dp = if (home.low) 18.dp else 36.dp

/**
 * Home on a screen lying down (phone across, tablet, car screen), like a poster: the name, the
 * radars and the last trip at the bottom left over the Start bar (drawn by the screen, it becomes
 * the dock's Stop), the logo as large as the rest allows on the right. [banners] at the top left.
 */
@Composable
private fun AcrossHome(
    home: HomeLayout,
    data: DataStatus,
    trip: TripSummary?,
    comingHome: Boolean,
    onDemo: () -> Unit,
    banners: @Composable ColumnScope.() -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.padding(start = home.margin.dp, bottom = homeFoot(home) + home.bar.dp + 14.dp).width(home.column.dp).fillMaxHeight(),
        ) {
            Column(content = banners)
            Spacer(Modifier.weight(1f))
            HomeName(home.title)
            Appear(trip == null || !home.low, room = true, misty = true) { RadarsLine(data, Modifier.padding(top = 4.dp, bottom = 6.dp)) }
            TripCard(trip, comingHome)
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { HomeLogo(home.logo.dp, onDemo) }
    }
}

/** The logo's red glow at its brightest: breathing in as home wakes up. */
private const val GLOW_MAX = 0.63f

/** Home has already woken up (its glow bloomed, its radars counted) since the app opened or the last drive. */
private var homeAwake = false

@Composable
private fun HomeLogo(logo: Dp, onDemo: () -> Unit) {
    // The logo, big, breathing softly, with a red glow behind it.
    val breath by pulse(Fluid.level.idleMoves, if (Fluid.level.idleMoves) 0f else 0.5f, 1f, infiniteRepeatable(tween(2_200), RepeatMode.Reverse))
    val scale = { 0.96f + 0.08f * breath }
    // Home wakes up (the app opens, a drive ends): the red glow blooms wide and settles. Not when
    // only the settings close.
    val bloom = remember { Animatable(if (homeAwake) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (homeAwake) return@LaunchedEffect
        delay(600)
        bloom.animateTo(0f, tween(1_600, easing = FastOutSlowInEasing))
        homeAwake = true
    }
    // The drawing leaves a margin for launcher masks: the box is lower than the picture, which
    // spills over it evenly, so the name sits close under the arc.
    Box(Modifier.height(logo * 0.72f), contentAlignment = Alignment.Center) {
        Box(
            Modifier.requiredSize(logo * 0.8f).graphicsLayer {
                val k = scale() * (1f + 0.7f * bloom.value)
                scaleX = k
                scaleY = k
                // The light is drawn once at its strongest; its strength is the layer's.
                alpha = (0.10f + 0.18f * breath + 0.35f * bloom.value) / GLOW_MAX
            }.background(Brush.radialGradient(listOf(Red.copy(alpha = GLOW_MAX), Color.Transparent)), CircleShape),
        )
        Image(
            painterResource(if (zen.dark) R.drawable.ic_logo_foreground else R.drawable.ic_logo_ink),
            contentDescription = null,
            modifier = Modifier.requiredSize(logo).graphicsLayer {
                scaleX = scale()
                scaleY = scale()
            },
        )
        // Hidden: a long press on the logo (the arc alone, not the empty square round it) starts the simulated drive.
        Box(Modifier.requiredSize(logo * 0.6f).pointerInput(Unit) { detectTapGestures(onLongPress = { onDemo() }) })
    }
}

@Composable
private fun HomeName(size: Float) {
    Text("Zenith", color = zen.text, fontSize = size.sp, lineHeight = (size * 1.15f).sp, fontWeight = FontWeight.Bold, letterSpacing = (-size / 44).sp)
}

@Composable
private fun RadarsLine(data: DataStatus, modifier: Modifier = Modifier) {
    // One quiet line: how many radars, and how fresh the base is (the dot says it at a glance).
    // The radars in memory count up as the screen opens, like a dashboard waking up.
    val counted = remember { Animatable(if (homeAwake) data.radarCount.toFloat() else 0f) }
    LaunchedEffect(data.radarCount) { counted.animateTo(data.radarCount.toFloat(), tween(1_400, easing = FastOutSlowInEasing)) }
    val radars = counted.value.roundToInt()
    val updated = data.radarsUpdatedMs
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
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
        enter = arriving(if (comingHome) 800 else Moves.turnMs(3)) + expandVertically(Moves.GLIDE.spec(), clip = false),
        exit = leaving() + shrinkVertically(Moves.GLIDE.spec(), clip = false),
    ) {
        val trip = shown ?: return@AnimatedVisibility
        Column(
            Modifier.widthIn(max = ACTION_BAR_MAX).fillMaxWidth().padding(bottom = 12.dp)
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
    homeHeight: Dp = 68.dp,
    shortcutWidth: Dp = 112.dp,
    /** At the foot of the landscape dock while driving: its width is the dock's. */
    docked: Boolean = false,
) {
    val home = !running
    val small = driving && !full
    val settle = Moves.GLIDE.spec<Dp>()
    val width by animateFloatAsState(if (small && !docked) 0.42f else 1f, Moves.GLIDE.spec(), label = "barWidth")
    val height by animateDpAsState(
        when {
            home -> homeHeight
            docked -> if (small) 42.dp else 52.dp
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
                enter = fadeIn(tween(Moves.FADE_IN_MS, Moves.turnMs(3))) + expandHorizontally(Moves.GLIDE.spec()),
                exit = fadeOut(tween(Moves.FADE_OUT_MS)) + shrinkHorizontally(Moves.GLIDE.spec()),
            ) {
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    NavAppButton(app, onOpenNavApp, shortcutWidth)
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
            fontSize = if (small || docked && running) 15.sp else 18.sp,
        )
        navApps.getOrNull(1)?.let { app ->
            AnimatedVisibility(
                visible = shortcuts,
                enter = fadeIn(tween(Moves.FADE_IN_MS, Moves.turnMs(3))) + expandHorizontally(Moves.GLIDE.spec(), expandFrom = Alignment.Start),
                exit = fadeOut(tween(Moves.FADE_OUT_MS)) + shrinkHorizontally(Moves.GLIDE.spec(), shrinkTowards = Alignment.Start),
            ) {
                Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    BarHairline()
                    NavAppButton(app, onOpenNavApp, shortcutWidth)
                }
            }
        }
        // Home: the settings, round, at the end of the bar.
        AnimatedVisibility(
            visible = home,
            enter = fadeIn(tween(Moves.FADE_IN_MS, if (comingHome) 650 else Moves.turnMs(3))) +
                expandHorizontally(Moves.GLIDE.spec(), expandFrom = Alignment.Start),
            exit = fadeOut(tween(Moves.FADE_OUT_MS)) + shrinkHorizontally(Moves.GLIDE.spec(), shrinkTowards = Alignment.Start),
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
 * The app's own icon, shown at [size]: asked from the phone each time (nothing of theirs
 * is kept in Zenith). Null when the phone will not give it: the name alone, or our own tile.
 */
@Composable
private fun rememberAppIcon(app: NavApp, size: Dp): ImageBitmap? {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    return remember(app.packageName, px) { app.icon(context, px)?.asImageBitmap() }
}

/** The icon of an app beside its name in the bottom bar. */
private val NAV_ICON = 26.dp

/** One navigation app in the bottom bar: its icon and its name. */
@Composable
private fun NavAppButton(app: NavApp, onOpen: (NavApp) -> Unit, width: Dp) {
    val icon = rememberAppIcon(app, NAV_ICON)
    Row(
        Modifier.width(width).fillMaxHeight().tap(shape = RoundedCornerShape(50), sound = UiSound.Kind.OPEN) { onOpen(app) }
            .semantics { contentDescription = "Ouvrir ${app.label}" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(NAV_ICON).clip(RoundedCornerShape(7.dp)))
            if (width >= 92.dp) Spacer(Modifier.width(8.dp))
        }
        if (icon == null || width >= 92.dp) {
            Text(app.label, color = zen.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

/** No map, alert or music while waiting for the driver's explicit return. */
@Composable
fun ResumeDrive(location: Boolean, resume: () -> Unit) {
    Box(Modifier.fillMaxSize().background(zen.bg), contentAlignment = Alignment.Center) {
        DrivePauseButton(if (location) "Reprendre" else "Autoriser la position", 200.dp, resume)
    }
}

@Composable
private fun DrivePauseButton(label: String, width: Dp, action: () -> Unit) {
    Box(
        Modifier.size(width, 44.dp).tap(shape = CircleShape, sound = UiSound.Kind.SILENT, onClick = action).glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 5.dp),
            color = zen.text,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
        )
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
    val icon = rememberAppIcon(app, size)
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
    val ring by animateFloatAsState(if (open) 1f else 0f, tween(Moves.FADE_IN_MS), label = "musicTileRing")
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
            val art = remember(media?.art) { media?.art?.asImageBitmap() }
            if (art != null) {
                Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
    val color by animateColorAsState(speedColor(speed, limit, zen.text), tween(Moves.FADE_IN_MS), label = "speedColor")
    // Waiting for the GPS: the dashes breathe instead of sitting still.
    val searchAlpha by pulse(speed == null, if (speed == null) 0.35f else 1f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse))
    val halo = digitsHalo(28f)
    val dim = zen.dim
    // The ring: 260 upright; across, as big as the middle column allows.
    val compact = ring < 220.dp
    val shadeAlpha by animateFloatAsState(if (shade) 0.5f else if (Fluid.level.blur) 0f else 0.35f, Moves.DRIFT.spec(), label = "ringShade")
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
                    fontFamily = Digits,
                    style = halo,
                    modifier = Modifier.graphicsLayer { alpha = searchAlpha },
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
        pop.animateTo(1f, Moves.POP.spec())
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
            fontFamily = Digits,
            fontWeight = FontWeight.Bold,
        )
        // Lowered by the rain rule: a drop (a flake in snow) on the sign's shoulder says why.
        Appear(
            visible = rain != null,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = size * 0.12f, y = -size * 0.08f),
            from = 0.4f,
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

/** In the bottom bar: Start, a white pill, then Stop, the bar's own glass; [compact] on the road: quieter, still there. */
@Composable
private fun StartStop(
    running: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    compact: Boolean,
    modifier: Modifier,
    fontSize: TextUnit,
) {
    val shape = RoundedCornerShape(50)
    val bg by animateColorAsState(if (running) zen.prominent.copy(alpha = 0f) else zen.prominent, tween(Moves.FADE_IN_MS), label = "buttonBg")
    val ringColor = zen.prominent
    val quiet by animateFloatAsState(if (compact) 0.7f else 1f, tween(Moves.FADE_IN_MS), label = "buttonQuiet")
    // At home, the Start button sends out a soft ring of light now and then: the one thing to touch.
    val pinging = !running && Fluid.level.idleMoves
    val wave by pulse(pinging, 0f, 1f, infiniteRepeatable(tween(2_600, easing = FastOutSlowInEasing)))
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .drawBehind {
                if (!pinging || wave > 0.7f) return@drawBehind
                val k = wave / 0.7f
                val grow = 10.dp.toPx() * k
                drawRoundRect(
                    ringColor.copy(alpha = 0.35f * (1f - k)),
                    topLeft = Offset(-grow, -grow),
                    size = Size(size.width + grow * 2, size.height + grow * 2),
                    cornerRadius = CornerRadius(size.height / 2 + grow),
                    style = Stroke(1.5.dp.toPx()),
                )
            }
            // Only the touch: the flight and the way back are the sound. Without them, Start and Stop have their own.
            .tap(
                shape = shape,
                sound = when {
                    UserSettings.state.collectAsState().value.flies -> UiSound.Kind.SILENT
                    running -> UiSound.Kind.STOP
                    else -> UiSound.Kind.START
                },
                lift = 1.04f,
                glow = if (running) zen.press else if (zen.dark) PressShade else PressLight,
                onClick = if (running) onStop else onStart,
            )
            .clip(shape).background(bg)
            .alpha(quiet),
    ) {
        // The word rolls over, like a switch flipping.
        AnimatedContent(
            running,
            transitionSpec = { rolling() },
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
        Appear(visible, misty = true) {
            Clock()
        }
    }
}

/** The top right corner, as on the phone's own bar: the battery, level with the time on the left. */
@Composable
private fun BatteryCorner(visible: Boolean, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier.height(height), contentAlignment = Alignment.CenterEnd) {
        Appear(visible, misty = true) {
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
        fontFamily = Digits,
        style = TextStyle(shadow = Shadow(zen.halo.copy(alpha = 0.7f), blurRadius = 10f)),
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
    val b = rememberBattery() ?: return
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
            fontFamily = Digits,
            style = TextStyle(shadow = Shadow(zen.halo.copy(alpha = 0.7f), blurRadius = 10f)),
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

/** The phone's battery as it changes; null on a car head unit. */
@Composable
private fun rememberBattery(): Battery? {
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
    return battery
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
