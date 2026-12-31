package zenith.app

import android.graphics.Bitmap
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import zenith.core.CarMark
import zenith.core.ControlZone
import zenith.core.DriveSnapshot
import zenith.core.Geo
import zenith.core.LatLon
import zenith.core.MapProjection
import zenith.core.Radar
import zenith.core.RoadNetwork
import zenith.core.RoadSketch
import zenith.core.RoadWeight
import zenith.core.SimpleCamera
import zenith.core.SimplePose
import zenith.core.SpeedRules
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Zenith's own map, drawn from the road tiles of the alerts (core [RoadSketch], [MapProjection]): on
 * the slowest devices, and over the online map while that one has nothing to show. The same marks and
 * colours as [DriveMap], without names, buildings nor gestures. Opaque; draws again only when something
 * moved.
 */
@Composable
internal fun SimpleMap(
    snapshot: DriveSnapshot?,
    radars: List<Radar>,
    zones: List<ControlZone>,
    patrols: List<List<LatLon>>,
    raining: Boolean,
    learner: Boolean,
    lastKnown: LatLon?,
    /** The arrow or the dot, moved on by [DriveMap]. */
    mark: CarMark,
    small: Boolean,
    carAt: Double,
    carX: Double,
    /** Between two pictures. */
    frameMs: () -> Long,
    essential: Boolean,
    onReady: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val camera = remember(small) { SimpleCamera(small) }
    val density = LocalDensity.current.density
    val pens = remember(density) { SimplePens(density) }
    val dark = zen.dark
    val background = zen.bg.toArgb()
    var frame by remember { mutableStateOf<SimpleFrame?>(null) }
    var sketch by remember { mutableStateOf<RoadSketch?>(null) }
    LaunchedEffect(camera, snapshot) { snapshot?.let { camera.follow(it, SystemClock.elapsedRealtime()) } }
    LaunchedEffect(camera, lastKnown, snapshot == null) {
        if (snapshot == null) lastKnown?.let { camera.place(it, SystemClock.elapsedRealtime()) }
    }
    LaunchedEffect(camera) {
        everyFrame(frameMs) {
            val pose = camera.at(SystemClock.elapsedRealtime()) ?: return@everyFrame
            // The same as the last one while nothing moves: nothing is drawn again.
            frame = SimpleFrame(pose, mark.arrowAlpha.toFloat(), mark.dotAlpha.toFloat(), mark.beamAlpha.toFloat(), mark.beamDeg.toFloat())
        }
    }
    // The roads around, looked up off the main thread when the car has moved on or new tiles were read.
    val at by rememberUpdatedState(snapshot?.position ?: lastKnown)
    // A lighter sketch replaces the old one as soon as it is ready, even with the car at rest.
    LaunchedEffect(essential) {
        var read: RoadNetwork? = null
        while (true) {
            val here = at
            val roads = DriveState.roads()
            val drawn = sketch
            if (here != null && roads != null && (roads !== read || drawn == null || Geo.distanceM(drawn.origin, here) > RoadSketch.MOVE_M)) {
                withContext(Dispatchers.Default) { runCatching { RoadSketch.of(roads, here, essential) }.getOrNull() }?.let {
                    sketch = it
                    read = roads
                }
            }
            delay(ROADS_EVERY_MS)
        }
    }
    val ready by rememberUpdatedState(onReady)
    LaunchedEffect(Unit) {
        snapshotFlow { frame != null && sketch != null }.first { it }
        repeat(2) { withFrameNanos {} }
        ready()
    }
    val ahead = remember(snapshot?.ahead) { Traced.of(snapshot?.ahead?.let(::listOf).orEmpty()) }
    val zoned = remember(zones) { Traced.of(zones.map { it.points }) }
    val patrolled = remember(patrols) { Traced.of(patrols) }
    val alerting = snapshot?.alerts?.map { it.radar.id }?.toSet().orEmpty()
    // The alerting one last: drawn over the others.
    val pins = remember(radars, alerting, raining, learner) {
        radars.sortedBy { it.id in alerting }.map { Pin(it, SpeedRules.radarLimit(it, raining, learner), it.id in alerting) }
    }
    Canvas(modifier) {
        drawRect(androidx.compose.ui.graphics.Color(background))
        val now = frame ?: return@Canvas
        drawSimpleMap(now, sketch, ahead, zoned, patrolled, pins, pens, if (dark) DarkRoads else LightRoads, background, carAt, carX)
    }
}

/** How often to see whether the roads around must be looked up again. */
private const val ROADS_EVERY_MS = 500L

/** All that moves on the map; equal to the one before, nothing is drawn. */
private data class SimpleFrame(val pose: SimplePose, val arrow: Float, val dot: Float, val beam: Float, val beamDeg: Float)

/** Lines in meters from their own first point. */
private class Traced(val origin: LatLon, val pieces: FloatArray) {
    companion object {
        fun of(lines: List<List<LatLon>>): Traced? {
            val origin = lines.firstNotNullOfOrNull { it.firstOrNull() } ?: return null
            return Traced(origin, RoadSketch.pieces(origin, lines))
        }
    }
}

private class Pin(val radar: Radar, val limit: Int?, val on: Boolean)

/** The online map's colours ([DriveMap]): a road and its edge, by weight. */
private class RoadColors(val fill: IntArray, val edge: IntArray?)

private val DarkRoads = RoadColors(intArrayOf(0xFF24242A.toInt(), 0xFF34343C.toInt(), 0xFF45454F.toInt()), null)
private val LightRoads = RoadColors(intArrayOf(0xFFD7D7DE.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()), intArrayOf(0, 0xFFCDCDD5.toInt(), 0xFFC2C2CC.toInt()))

/** Widths, in hundredths of the shorter side. */
private val ROAD_WIDTHS = floatArrayOf(0.8f, 1.3f, 1.9f)
private const val EDGE_WIDTH = 0.8f
private const val MAX_UNIT_DP = 4.2f

/** The range at which the widths are as given: seen from higher, the roads are thinner. */
private const val WIDTHS_AT_M = 400f

/** Where a kind of road starts to melt away, against how far it reaches. */
private const val MELT_FROM = 0.63

private const val ACCENT = 0xFF0A84FF.toInt()
private const val ZONE = 0xFFFF9F0A.toInt()

/** What draws, kept from one picture to the next: nothing is made while driving but the melting shades. */
private class SimplePens(private val density: Float) {
    // Square ends: they fill the bends between two pieces, and each piece stays a plain rectangle for the GPU.
    val road = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.SQUARE }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    val shade = Paint()
    val path = Path()
    val zoneDash = DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
    var points = FloatArray(4096)
        private set

    fun room(size: Int): FloatArray {
        if (points.size < size) points = FloatArray(size * 2)
        return points
    }

    val puck: Bitmap by lazy { MapMarks.puck(density) }
    val dot: Bitmap by lazy { MapMarks.dot(density) }
    val beam: Bitmap by lazy { MapMarks.beam(density) }
    val glow: Bitmap by lazy { MapMarks.glow(0x660A84FF, 22f, density) }
    private val pins = HashMap<String, Bitmap>()
    private val halos = HashMap<Int, Bitmap>()

    fun pin(p: Pin): Bitmap {
        val color = radarColorArgb(p.radar.type).toInt()
        return pins.getOrPut("$color-${p.limit}-${p.on}") { MapMarks.radarPin(color, p.limit, p.on, density) }
    }

    fun halo(p: Pin): Bitmap {
        val color = radarColorArgb(p.radar.type).toInt()
        return halos.getOrPut(color) { MapMarks.glow((color and 0xFFFFFF) or 0x80000000.toInt(), 14f, density) }
    }
}

private fun DrawScope.drawSimpleMap(
    frame: SimpleFrame, sketch: RoadSketch?, ahead: Traced?, zones: Traced?, patrols: Traced?, pins: List<Pin>,
    pens: SimplePens, colors: RoadColors, background: Int, carAt: Double, carX: Double,
) = drawIntoCanvas { canvas ->
    val out = canvas.nativeCanvas
    val w = size.width.toDouble()
    val h = size.height.toDouble()
    if (w < 1 || h < 1) return@drawIntoCanvas
    fun seenFrom(origin: LatLon) = MapProjection(origin, frame.pose, w, h, carX, carAt, h * 0.06)
    val unit = min(min(w, h).toFloat() / 100f, MAX_UNIT_DP * density)
    val zoom = sqrt(WIDTHS_AT_M / frame.pose.rangeM.toFloat()).coerceIn(0.6f, 1.15f)

    // The roads: the small ones first, melting away where they stop, then the larger ones over them.
    if (sketch != null) {
        val from = seenFrom(sketch.origin)
        fun roads(weight: RoadWeight, edge: Boolean) {
            val pieces = sketch.pieces(weight)
            if (pieces.isEmpty()) return
            val points = pens.room(pieces.size)
            val n = from.project(pieces, points)
            if (n == 0) return
            pens.road.color = if (edge) colors.edge!![weight.ordinal] else colors.fill[weight.ordinal]
            pens.road.strokeWidth = (ROAD_WIDTHS[weight.ordinal] + (if (edge) EDGE_WIDTH else 0f)) * unit * zoom
            out.drawLines(points, 0, n, pens.road)
        }
        // [reach] meters ahead, nothing of what was drawn is left.
        fun melt(reach: Double) {
            val gone = from.yAhead(reach).toFloat()
            val whole = from.yAhead(reach * MELT_FROM).toFloat()
            if (whole <= 0f) return
            pens.shade.shader = LinearGradient(0f, gone, 0f, whole, background, background and 0xFFFFFF, Shader.TileMode.CLAMP)
            out.drawRect(0f, 0f, size.width, whole, pens.shade)
        }
        roads(RoadWeight.MINOR, edge = false)
        melt(sketch.minorM)
        for (edge in listOf(true, false)) {
            if (edge && colors.edge == null) continue
            roads(RoadWeight.MAJOR, edge)
            roads(RoadWeight.MOTORWAY, edge)
        }
        melt(RoadSketch.MAJOR_M)
    }

    // One path for a line: see-through, it never doubles up where two pieces meet.
    fun trace(traced: Traced?): Boolean {
        pens.path.rewind()
        val pieces = traced?.pieces ?: return false
        val points = pens.room(pieces.size)
        val n = seenFrom(traced.origin).project(pieces, points)
        var i = 0
        while (i < n) {
            if (i == 0 || points[i] != points[i - 2] || points[i + 1] != points[i - 1]) pens.path.moveTo(points[i], points[i + 1])
            pens.path.lineTo(points[i + 2], points[i + 3])
            i += 4
        }
        return n > 0
    }
    fun stroke(color: Int, alpha: Float, widthDp: Float) {
        pens.line.color = color
        pens.line.alpha = (255 * alpha).toInt()
        pens.line.strokeWidth = widthDp * density
        out.drawPath(pens.path, pens.line)
    }
    if (trace(patrols)) stroke(ZONE, 0.38f, 7f)
    if (trace(zones)) {
        pens.line.pathEffect = pens.zoneDash
        stroke(ZONE, 0.55f, 4f)
        pens.line.pathEffect = null
    }
    if (trace(ahead)) {
        stroke(ACCENT, 0.09f, 18f)
        stroke(ACCENT, 0.1f, 11f)
        stroke(ACCENT, 0.85f, 5f)
    }

    // The radars, standing on the road they watch.
    for (p in pins) {
        val spot = seenFrom(p.radar.position).spot(p.radar.position) ?: continue
        val pin = pens.pin(p)
        val x = spot.x.toFloat()
        val y = spot.y.toFloat()
        if (x < -pin.width || x > size.width + pin.width || y < 0f || y > size.height + pin.height) continue
        val halo = pens.halo(p)
        pens.picture.alpha = 255
        out.save()
        out.translate(x, y)
        out.scale(1f, MapProjection.SQUASH.toFloat())
        out.drawBitmap(halo, -halo.width / 2f, -halo.height / 2f, pens.picture)
        out.restore()
        out.drawBitmap(pin, x - pin.width / 2f, y - pin.height, pens.picture)
    }

    // The car, lying on the road: the arrow up, the way it goes; the beam where the phone looks.
    val here = seenFrom(frame.pose.center)
    fun lying(picture: Bitmap, alpha: Float, turnDeg: Float = 0f) {
        if (alpha <= 0f) return
        pens.picture.alpha = (255 * alpha).toInt()
        out.save()
        out.translate(here.x.toFloat(), here.y.toFloat())
        out.scale(1f, MapProjection.SQUASH.toFloat())
        out.rotate(turnDeg)
        out.drawBitmap(picture, -picture.width / 2f, -picture.height / 2f, pens.picture)
        out.restore()
    }
    lying(pens.beam, frame.beam, (frame.beamDeg - frame.pose.headingDeg).toFloat())
    lying(pens.glow, 1f)
    lying(pens.dot, frame.dot)
    lying(pens.puck, frame.arrow)
}
