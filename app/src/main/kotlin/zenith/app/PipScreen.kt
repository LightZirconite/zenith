package zenith.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zenith.core.Cockpit
import zenith.core.ControlZone
import zenith.core.DriveSnapshot
import zenith.core.Radar
import zenith.core.Sky
import java.io.File
import zenith.core.Moves

private val Red = Color(0xFFFF3B30)

/**
 * Picture-in-picture window shown over Waze or Maps while driving: Zenith in miniature. The map
 * fills the window; the next radar sits on top, the speed and the limit at the bottom. Everything
 * scales with the window size, light or dark with the app. Over the limit near a radar, a red frame pulses.
 * While a Spotify Canvas plays ([canvas] on), it fills the window behind the map, which stays
 * whole and turns barely see-through toward the bottom: the Canvas only colors it from behind,
 * the map always readable (wish of the author). The map always fills the window. Slow or stopped,
 * the map lets more of the Canvas through, like the drive screen ([Cockpit]); an alert gives it back.
 */
@Composable
fun PipScreen(
    s: DriveSnapshot?,
    radars: List<Radar>,
    zones: List<ControlZone> = emptyList(),
    media: MediaInfo? = null,
    canvas: Boolean = false,
    /** The setting: the music's video first, else the map ([Cockpit]). */
    canvasFirst: Boolean = true,
) {
    val alert = s?.alerts?.firstOrNull()
    val focusTo = Cockpit.music(s?.speedKmh, canvasFirst, Cockpit.alerting(s))
    val focus by animateFloatAsState(
        focusTo,
        Moves.DRIFT.spec(),
        label = "pipMusic",
    )
    val limit = s?.limitKmh
    val live by DriveState.liveSpeed.collectAsState()
    // No position now: no speed (not the last one frozen), and the pill at the top says why.
    val outage by DriveState.gpsOutage.collectAsState()
    val speed = if (outage != null) null else live ?: s?.speedKmh
    val danger = alert?.overLimit == true
    val digitsColor by animateColorAsState(speedColor(speed, limit, zen.text), tween(Moves.FADE_IN_MS), label = "pipSpeed")
    val pill by animateColorAsState(if (danger) Red else pillColor(), tween(Moves.FADE_IN_MS), label = "pipPill")

    BoxWithConstraints(Modifier.fillMaxSize().background(zen.bg)) {
        val unit = minOf(maxWidth, maxHeight).value / 100f // 1 % of the window's short side, in dp
        val halo = digitsHalo(18f)

        val video = rememberCanvas(media, canvas)
        var videoShown by remember(video) { mutableStateOf(false) }
        var videoFailed by remember(video) { mutableStateOf(false) }
        // The Canvas shows through only once its first frame is up: never onto black.
        val split = video != null && videoShown && !videoFailed
        val blend by animateFloatAsState(if (split) 1f else 0f, tween(900), label = "pipBlend")
        val melted by remember { derivedStateOf { blend > 0f } }
        video?.takeIf { !videoFailed }?.let { v ->
            PipCanvas(
                v,
                media,
                calm = alert != null,
                onShown = { videoShown = true },
                onFailed = { videoFailed = true },
                // Its top edge stays under the part of the map that never fades.
                modifier = Modifier.fillMaxSize(),
            )
        }
        DriveMap(
            s,
            radars,
            zones,
            Modifier.fillMaxSize().then(
                if (melted) Modifier.verticalFade { blendStops(MeltStops, MeltStopsSlow, focus).map { (y, a) -> y to 1f - blend * (1f - a) } } else Modifier,
            ),
            // Split: the car rides in the part of the map that stays.
            carAt = 0.5,
            compass = false,
            overlay = if (zen.dark) MapShadeDark else MapShadeLight,
        )
        Box(Modifier.fillMaxSize().background(if (zen.dark) BottomShadeDark else BottomShadeLight))
        // The weather on the map, faded out before the speed at the bottom.
        val weatherLook by SkyWatch.look.collectAsState()
        if (UserSettings.state.collectAsState().value.skyDrawn) {
            WeatherLayer(
                weatherLook,
                Sky.strength(weatherLook, alert != null, focusTo),
                speed,
                alert != null,
                Modifier.fillMaxSize().verticalFade { blendStops(MeltStops, MeltStopsSlow, focus) },
            )
        }

        // Next radar: pill at the top, red while too fast for it. No position: why, in its place.
        val next = alert?.let { Triple(it.radar, it.limitKmh, it.distanceM) }
            ?: s?.upcoming?.let { Triple(it.radar, it.limitKmh, it.distanceM) }
        // Why a sound was just heard without the voice; a radar announced speaks for itself.
        val note by DriveState.note.collectAsState()
        val noted = note.takeIf { alert == null && outage == null }
        var noteShown by remember { mutableStateOf(noted) }
        if (noted != null) noteShown = noted
        // Kept while the pill leaves, so it does not empty before it is gone.
        var nextShown by remember { mutableStateOf(next) }
        if (next != null) nextShown = next
        var outageShown by remember { mutableStateOf(GpsOutage.LOST) }
        LaunchedEffect(outage) { outage?.let { outageShown = it } }
        Appear(
            visible = outage != null,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = (unit * 5).dp),
        ) {
            Text(
                (outage ?: outageShown).label,
                color = zen.text,
                fontSize = (unit * 9).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(pillColor()).border(unit.dp / 2, pillRim(), RoundedCornerShape(50))
                    .padding(horizontal = (unit * 5).dp, vertical = (unit * 3).dp),
            )
        }
        Appear(
            visible = noted != null,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = (unit * 5).dp),
        ) {
            noteShown?.let {
                Text(
                    it.text,
                    color = if (it.warn) Color.White else zen.text,
                    fontSize = (unit * 8).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (it.warn) Red else pillColor())
                        .border(unit.dp / 2, if (it.warn) Color.Transparent else pillRim(), RoundedCornerShape(50))
                        .padding(horizontal = (unit * 5).dp, vertical = (unit * 3).dp),
                )
            }
        }
        Appear(
            visible = next != null && outage == null && noted == null,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = (unit * 5).dp),
        ) {
            nextShown?.let { (radar, radarLimit, distance) ->
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(pill)
                        .border(unit.dp / 2, if (danger) Color.Transparent else pillRim(), RoundedCornerShape(50))
                        .padding(start = (unit * 2).dp, end = (unit * 4).dp, top = (unit * 2).dp, bottom = (unit * 2).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadarBadge(radar.type, radarLimit, (unit * 14).dp)
                    Spacer(Modifier.width((unit * 3).dp))
                    Text(
                        distanceText(distance),
                        color = if (danger) Color.White else zen.text,
                        fontSize = (unit * 11).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }

        // Speed and limit, big, at the bottom.
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = (unit * 6).dp, vertical = (unit * 4).dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    speed?.toString() ?: "--",
                    color = digitsColor,
                    fontSize = (unit * 30).sp,
                    lineHeight = (unit * 30).sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = Digits,
                    style = halo,
                )
                Text("km/h", color = zen.text.copy(alpha = 0.6f), fontSize = (unit * 7).sp, style = halo)
            }
            if (limit != null) {
                Box(Modifier.padding(bottom = (unit * 3).dp)) {
                    LimitSign(limit, uncertain = s.limitSource.isGuess(), size = (unit * 26).dp, rain = rainBadge(s))
                }
            }
        }

        // Too fast near a radar: pulsing red frame around the whole window.
        if (danger) {
            val pulse = rememberInfiniteTransition(label = "pipPulse")
            val frame = pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "pipFrame")
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = frame.value }.border((unit * 2.5f).dp, Red, RoundedCornerShape((unit * 4).dp)))
        }
    }
}

/**
 * Opacity of the map once a Canvas plays behind it: the map stays the window, whole at the top and
 * barely see-through lower down, so the Canvas only colors it from behind, never covering a road.
 */
private val MeltStops = listOf(0f to 1f, 0.35f to 0.92f, 1f to 0.68f)

/** Slow or stopped: the map still whole at the top, the Canvas clearly through it lower down. */
private val MeltStopsSlow = listOf(0f to 0.95f, 0.35f to 0.6f, 1f to 0.3f)

/** The pill of the next radar: dark or light glass, nearly opaque to be read over the map. */
@Composable
private fun pillColor(): Color = if (zen.dark) Color(0xE616161A) else Color(0xF2FFFFFF)

/** Light on a light map, the pill needs an edge. */
@Composable
private fun pillRim(): Color = if (zen.dark) Color.Transparent else zen.hairline

/** The map, calmer than on the drive screen, more so under the radar pill at the top. */
private fun mapShade(bg: Color, top: Float, middle: Float, bottom: Float) = Brush.verticalGradient(
    0f to bg.copy(alpha = top),
    0.25f to bg.copy(alpha = middle),
    1f to bg.copy(alpha = bottom),
)

private val MapShadeDark = mapShade(DarkPalette.bg, 0.55f, 0.2f, 0.25f)

/** By day the roads are pale already: hardly veiled. */
private val MapShadeLight = mapShade(LightPalette.bg, 0.3f, 0.05f, 0.1f)

/** Over the map and the Canvas alike, so both fade the same way: the speed and the limit stay readable. */
private fun bottomShade(bg: Color, middle: Float, bottom: Float) = Brush.verticalGradient(
    0.45f to bg.copy(alpha = 0f),
    0.75f to bg.copy(alpha = middle),
    1f to bg.copy(alpha = bottom),
)

private val BottomShadeDark = bottomShade(DarkPalette.bg, 0.45f, 0.88f)
private val BottomShadeLight = bottomShade(LightPalette.bg, 0.6f, 0.92f)

/** The Spotify Canvas under the lower part of the map, as dim as the map where they meet. */
@Composable
private fun PipCanvas(video: File, media: MediaInfo?, calm: Boolean, onShown: () -> Unit, onFailed: () -> Unit, modifier: Modifier) {
    var shown by remember(video) { mutableStateOf(false) }
    val opacity by animateFloatAsState(if (!shown) 0f else if (calm) 0.6f else 1f, tween(900), label = "pipCanvas")
    Box(modifier.alpha(opacity)) {
        CanvasVideo(
            video,
            playing = media?.playing == true,
            modifier = Modifier.fillMaxSize(),
            onShown = {
                shown = true
                onShown()
            },
            onFailed = {
                SpotifyCanvas.discard(video)
                onFailed()
            },
        )
        Box(Modifier.fillMaxSize().background(zen.bg.copy(alpha = 0.25f)))
    }
}
