package zenith.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import zenith.core.SpeedRules
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import zenith.core.ControlZone
import zenith.core.Fluidity
import zenith.core.Geo
import zenith.core.Compass
import zenith.core.Glide
import zenith.core.Puck
import zenith.core.DriveSnapshot
import zenith.core.LatLon
import zenith.core.Radar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Tilted map at the top of the drive screen: arrow for the car on the move, a dot with a beam
 * towards where the phone looks when still (core [Puck]), road ahead, nearby radars as mini
 * limit signs and control itineraries as an orange dashed line. The camera frames the next radar on
 * the road when there is one; dragging or pinching looks around, and the camera comes back on its
 * own after a few seconds. Also drawn on the picture-in-picture window.
 * Vector tiles from OpenFreeMap (free, no key). Any map failure leaves an empty black box.
 */
@Composable
fun DriveMap(
    snapshot: DriveSnapshot?,
    radars: List<Radar>,
    zones: List<ControlZone> = emptyList(),
    modifier: Modifier = Modifier,
    /** Height fraction where the car arrow sits, from the top. */
    carAt: Double = 0.45,
    /** Width fraction where the car sits, from the left (the phone across: the map's visible part). */
    carX: Double = 0.5,
    /** Drawn over the map; defaults to the drive screen's long fade into the background. */
    overlay: Brush? = null,
    /** Where the phone last was, shown (a pale dot) until the first fix. */
    lastKnown: LatLon? = null,
    /** The beam of the phone's heading around the dot (not in the small window). */
    compass: Boolean = true,
    /** Its first whole picture is drawn: it can be shown without a hitch. */
    onReady: () -> Unit = {},
) {
    val context = LocalContext.current
    // Light or dark map, with the app: the style is loaded again when the appearance changes.
    val dark = zen.dark
    val bg = zen.bg
    var dot by remember { mutableStateOf(true) }
    val holder = remember { MapHolder().also { h -> h.onLook = { dot = it == Puck.Look.DOT } } }
    val ready by rememberUpdatedState(onReady)
    val view = remember { holder.create(context, dark) { ready() } }
    LaunchedEffect(dark) { holder.appearance(dark) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle, view) {
        val map = holder.view
        // Follows start/stop only: in picture-in-picture the activity is paused but still
        // visible, and a paused MapView would freeze.
        val observer = LifecycleEventObserver { _, event ->
            runCatching {
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        map?.onStart()
                        map?.onResume()
                    }
                    Lifecycle.Event.ON_STOP -> {
                        map?.onPause()
                        map?.onStop()
                    }
                    else -> Unit
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            runCatching {
                map?.onPause()
                map?.onStop()
                map?.onDestroy()
            }
            // Closed before its first frame (the drive stopped at once): not a crash.
            if (map != null) MapGuard.opened(context)
        }
    }

    // Before following: the first camera already puts the car at its place.
    LaunchedEffect(carAt, carX) { holder.frame(carAt, carX) }
    LaunchedEffect(snapshot) { snapshot?.let(holder::follow) }
    // "Démarrer": the map opens at once where the phone last was, while the satellites come.
    LaunchedEffect(lastKnown, snapshot == null) { if (snapshot == null) lastKnown?.let(holder::place) }
    // Still: the beam follows the phone, only while the dot shows on a visible screen.
    val heading = remember { PhoneHeading(context) { holder.compass(it, SystemClock.elapsedRealtime()) } }
    val beamWanted = compass && dot
    DisposableEffect(lifecycle, beamWanted) {
        val at = { snapshot?.position ?: lastKnown }
        if (beamWanted && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) heading.start(at())
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (beamWanted) heading.start(at())
                Lifecycle.Event.ON_STOP -> heading.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            heading.stop()
        }
    }
    // Between two fixes the car moves on smoothly (Glide), at about 30 frames a second (20 on an old device).
    LaunchedEffect(holder) { everyFrame({ Fluid.level.mapFrameMs }) { holder.tick(SystemClock.elapsedRealtime()) } }
    // The signs on the map show the driver's limit: 110 for a 130 radar in the rain, as the alerts
    // say; a learner's during the driving-test practice (core DrivingSession.practice).
    val settings by UserSettings.state.collectAsState()
    val running by DriveState.running.collectAsState()
    val origin by DriveState.origin.collectAsState()
    val learner = settings.probationary || (running && origin == DriveOrigin.PRACTICE)
    LaunchedEffect(radars, snapshot?.alerts?.firstOrNull()?.radar?.id, settings.raining, learner) {
        holder.showRadars(radars, snapshot?.alerts?.map { it.radar.id }?.toSet().orEmpty(), settings.raining, learner)
    }
    LaunchedEffect(zones) { holder.showZones(zones) }
    val patrols by DriveState.nearbyPatrols.collectAsState()
    // Kept while the map fades away after the drive, like the rest of it.
    LaunchedEffect(patrols, running) { if (running) holder.showPatrols(patrols) }

    Box(modifier) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(overlay ?: driveFade(bg)))
    }
}

/** Long, progressive fade: clear at the top, melting into the app background ([bg]) below. */
private fun driveFade(bg: Color) = Brush.verticalGradient(
    0f to bg.copy(alpha = 0.45f),
    0.12f to Color.Transparent,
    0.42f to Color.Transparent,
    0.62f to bg.copy(alpha = 0.35f),
    0.8f to bg.copy(alpha = 0.75f),
    1f to bg,
)

/**
 * Holds the map [k] times smaller than its place and enlarges it to fill it: on an old device, half the
 * pixels to paint for a map that hardly looks softer. Android turns the touches to the map's own size.
 */
private class Enlarged(context: Context, private val map: View, private val k: Float) : FrameLayout(context) {
    init {
        addView(map)
        map.pivotX = 0f
        map.pivotY = 0f
        map.scaleX = 1 / k
        map.scaleY = 1 / k
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        map.measure(small(w), small(h))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) =
        map.layout(0, 0, map.measuredWidth, map.measuredHeight)

    private fun small(px: Int) = MeasureSpec.makeMeasureSpec(ceil(px * k).toInt(), MeasureSpec.EXACTLY)
}

/** [from] moved by [k] of the way to [to]; there once [near], so that what is still stops being redrawn. */
private fun ease(from: Double, to: Double, k: Double, near: Double): Double =
    if (abs(to - from) < near) to else from + (to - from) * k

/** Owns the MapView and its style objects; every call is a no-op until the style is loaded. */
private class MapHolder {
    /** The map itself, null when this device cannot draw one. */
    var view: MapView? = null
        private set
    private var map: MapLibreMap? = null
    private var carAt = 0.45
    private var carX = 0.5
    private var dark = true

    /** The last data shown, kept to show again on a new style (the appearance changed). */
    private var zonesJson: String? = null
    private var patrolsJson: String? = null
    private var aheadJson: String? = null

    /** Radar pins already drawn into the style, by name. */
    private val pins = HashSet<String>()

    /** Coming back on the car after a look around: the camera flies there, ticks wait until then. */
    private var flyingUntilMs = 0L
    private var wasFree = false

    /** Eased with speed: the car lower and the view higher on the open road, to see further ahead. */
    private var paceNow = 0.0
    private var style: Style? = null
    private var lastCamera: CameraPosition? = null
    private var zoom: Double? = null
    /** Pixels of the map per dp: the screen's, fewer on a device to spare ([Fluidity.mapPxPerDp]). */
    private var density = 1f

    /** The car as last given to the map: given again only when it changes. */
    private var meJson: String? = null

    /** The driver is looking around: the camera stops following until then. */
    private var freeUntilMs = 0L
    private var gesture = false
    private var last: DriveSnapshot? = null
    private val glide = Glide()
    private var zoomTarget: Double? = null
    private var speedZoomNow = 16.3
    private var bearingNow: Double? = null
    private var lastTickMs = 0L

    /** Arrow on the move, dot when still (core [Puck]); told to the screen, which runs the compass. */
    var onLook: ((Puck.Look) -> Unit)? = null
    private var look = Puck.Look.DOT

    /** Only the phone's last known position so far: the dot is pale. */
    private var provisional = false

    /** 1 = the dot, 0 = the arrow, eased between the two. */
    private var dotness = 1.0
    private var beamTarget: Double? = null
    private var beamAtMs = 0L
    private var beamNow: Double? = null
    private var beamShown = 0.0

    /** [onReady]: once, on the main thread, when the first picture with its style is drawn. */
    fun create(context: Context, dark: Boolean, onReady: () -> Unit): View = runCatching {
        this.dark = dark
        val screen = context.resources.displayMetrics.density
        density = screen
        // Twice dead while opening (native crash, GPU driver): no map on this device.
        if (!MapGuard.tryOpen(context)) return View(context)
        MapLibre.getInstance(context)
        // A device to spare: the map believes the screen has fewer pixels, and is enlarged to its place.
        var own = context
        if (Fluid.level.mapPxPerDp < screen) {
            own = ContextThemeWrapper(context, 0).apply {
                applyOverrideConfiguration(Configuration().apply { densityDpi = (Fluid.level.mapPxPerDp * DPI).roundToInt() })
            }
            density = own.resources.displayMetrics.density
        }
        // TextureView: blends with the Compose fade drawn on top of it.
        val view = MapView(own, MapLibreMapOptions.createFromAttributes(own).textureMode(true)).apply {
            onCreate(null)
            // Drawn once: this device's GPU gets along with the map.
            var drawn = false
            var told = false
            addOnDidFinishRenderingFrameListener(
                MapView.OnDidFinishRenderingFrameListener { _, _, _ ->
                    if (!drawn) MapGuard.opened(context)
                    drawn = true
                    if (!told && style != null) {
                        told = true
                        post { onReady() }
                    }
                },
            )
            getMapAsync { m ->
                map = m
                m.uiSettings.setCompassEnabled(false)
                m.uiSettings.setLogoEnabled(false)
                m.uiSettings.setAttributionEnabled(false)
                m.uiSettings.setRotateGesturesEnabled(false)
                m.uiSettings.setTiltGesturesEnabled(false)
                // Far away, larger and simpler tiles: fewer of them to load and to draw.
                if (Fluid.level != Fluidity.FULL) m.setTileLodPitchThreshold(Math.toRadians(FAR_TILES_FROM_DEG))
                // A drag or a pinch frees the camera; it comes back on its own LOOK_AROUND_MS after the
                // gesture ends (fling included), never in the middle of it. A tap brings it back at once.
                m.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                        gesture = true
                        freeUntilMs = SystemClock.elapsedRealtime() + GESTURE_MAX_MS // if the idle event never comes
                    }
                }
                m.addOnCameraIdleListener {
                    if (gesture) {
                        gesture = false
                        freeUntilMs = SystemClock.elapsedRealtime() + LOOK_AROUND_MS
                    }
                }
                m.addOnMapClickListener {
                    // Looking around: the tap brings the camera back on the car, with its sound.
                    if (gesture || SystemClock.elapsedRealtime() < freeUntilMs) UiSound.play(UiSound.Kind.RECENTER, this)
                    gesture = false
                    freeUntilMs = 0L
                    tick(SystemClock.elapsedRealtime(), force = true)
                    true
                }
                lastCamera?.let(m::setCameraPosition)
                loadStyle(m)
            }
        }
        this.view = view
        if (density < screen) Enlarged(context, view, density / screen) else view
    }.getOrElse {
        Log.w("Zenith", "map", it)
        View(context)
    }

    private fun loadStyle(m: MapLibreMap) {
        style = null
        meJson = null
        pins.clear()
        m.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { s ->
            runCatching { setUp(s) }.onFailure { Log.w("Zenith", "map style", it) }
        }
    }

    /** Light or dark: the other style, with everything shown on it again. */
    fun appearance(dark: Boolean) {
        if (dark == this.dark) return
        this.dark = dark
        map?.let { m -> runCatching { loadStyle(m) } }
    }

    /** Moves the car to another place in the view (the picture-in-picture making room for the Canvas). */
    fun frame(at: Double, x: Double = carX) {
        if (at == carAt && x == carX) return
        carAt = at
        carX = x
        tick(SystemClock.elapsedRealtime(), force = true)
    }

    /**
     * Camera behind the car, seen fairly high from above so the road far ahead shows. Zooms out
     * with speed, and further when needed to frame the next radar on the road (up to 4 km).
     */
    fun follow(s: DriveSnapshot) {
        // The same fix again (an alert ignored): the car has moved on since, it does not go back there.
        if (s.timeMs != last?.timeMs) glide.fix(s, SystemClock.elapsedRealtime())
        last = s
        provisional = false
        val was = look
        look = Puck.look(s.speedKmh, s.headingDeg != null, look)
        if (look != was) onLook?.invoke(look)
        aheadJson = line(s.ahead)
        runCatching { style?.getSourceAs<GeoJsonSource>(SRC_AHEAD)?.setGeoJson(aheadJson!!) }
        val m = map ?: return
        val kmh = (s.speedKmh ?: 0).toDouble()
        val speedZoom = 16.3 - ((kmh - 30).coerceIn(0.0, 100.0) / 100.0) * 2.3
        val heightPx = m.height.toDouble().takeIf { it > 0 } ?: (300.0 * density)
        // Car at [carAt] of the map height: the speed counter covers the faded part below.
        val aheadPx = heightPx * carAt / density
        val framed = s.alerts.firstOrNull()?.distanceM ?: s.upcoming?.takeIf { it.roadName != null }?.distanceM
        val fitZoom = framed?.takeIf { it in 50.0..4_000.0 }?.let { d ->
            // Ground meters per logical pixel at zoom z: 40075016.686 cos(lat) / (512 · 2^z);
            // tilt stretches the far half of the view, roughly ×1.7 at 40°.
            log2(40_075_016.686 * cos(Math.toRadians(s.position.lat)) * aheadPx * 1.7 / (512 * d * 1.25))
        }
        zoomTarget = minOf(speedZoom, fitZoom ?: speedZoom).coerceIn(12.5, 17.0)
        speedZoomNow = speedZoom
        tick(SystemClock.elapsedRealtime(), force = true)
    }

    /** No fix yet: the phone's last known position, until the first fix moves the dot. */
    fun place(p: LatLon) {
        if (last != null) return
        provisional = true
        glide.fix(p, null, null, emptyList(), SystemClock.elapsedRealtime())
        if (zoomTarget == null) zoomTarget = speedZoomNow
        tick(SystemClock.elapsedRealtime(), force = true)
    }

    /** Which way the phone looks, true north. */
    fun compass(deg: Double, nowMs: Long) {
        beamTarget = deg
        beamAtMs = nowMs
    }

    /**
     * One frame: the arrow and the camera where the car is now ([Glide]: carried on at its speed
     * between two fixes, the gap to the next fix melting away), zoom and heading eased.
     */
    fun tick(nowMs: Long, force: Boolean = false) {
        val pose = glide.at(nowMs) ?: return
        val dtMs = if (lastTickMs == 0L) 16L else (nowMs - lastTickMs).coerceIn(1L, 200L)
        lastTickMs = nowMs
        val heading = pose.headingDeg ?: bearingNow
        val kmh = (last?.speedKmh ?: 0).toDouble()
        // Heading eased: a quarter of a second on the road, slower in town where the GPS heading
        // wanders at low speed (0.7 s at walking pace): the view turns with the road, never jitters.
        val turnMs = 250.0 + 450.0 * (1 - ((kmh - 15) / 35).coerceIn(0.0, 1.0))
        bearingNow = when {
            bearingNow == null || heading == null -> heading
            else -> {
                var d = heading - bearingNow!!
                if (d > 180) d -= 360
                if (d < -180) d += 360
                if (abs(d) < 0.05) heading else Geo.normalizeDeg(bearingNow!! + d * (1 - exp(-dtMs / turnMs)))
            }
        }
        // Pace, 0 in town to 1 on the motorway, eased over two seconds.
        paceNow = ease(paceNow, ((kmh - 40) / 80).coerceIn(0.0, 1.0), 1 - exp(-dtMs / 2_000.0), near = 0.002)
        // Arrow and dot melt into each other (a quarter of a second); the beam shows only with a
        // fresh compass reading.
        val melt = 1 - exp(-dtMs / 250.0)
        dotness = ease(dotness, if (look == Puck.Look.DOT) 1.0 else 0.0, melt, near = 0.01)
        beamTarget?.let { beamNow = Compass.ease(beamNow, it, dtMs) }
        val beamFresh = beamTarget != null && nowMs - beamAtMs < BEAM_STALE_MS
        beamShown = ease(beamShown, if (beamFresh) dotness else 0.0, melt, near = 0.01)
        val dotAlpha = dotness * (if (provisional) 0.55 else 1.0)
        // Any change makes the map draw itself whole again: nothing is given to it while nothing moves
        // (stopped at a light, parked), nor for less than the eye sees (half a degree of the compass).
        val beam = ((beamNow ?: 0.0) * 2).roundToInt() / 2.0
        val me = point(
            pose.position,
            """{"h":${bearingNow ?: 0.0},"a":${1 - dotness},"d":$dotAlpha,"b":$beam,"bo":${beamShown * (if (provisional) 0.6 else 1.0)}}""",
        )
        if (me != meJson) {
            runCatching {
                style?.getSourceAs<GeoJsonSource>(SRC_ME)?.let {
                    it.setGeoJson(me)
                    meJson = me
                }
            }
        }
        val m = map ?: return
        if (SystemClock.elapsedRealtime() < freeUntilMs) {
            wasFree = true
            return
        }
        val target = zoomTarget ?: return
        // Zoom eased over about a second, as the old per-fix ease did.
        val z = zoom?.let { ease(it, target, 1 - exp(-dtMs / 900.0), near = 0.002) } ?: target
        zoom = z
        val heightPx = m.height.toDouble().takeIf { it > 0 } ?: (300.0 * density)
        val widthPx = m.width.toDouble().takeIf { it > 0 } ?: (360.0 * density)
        // Faster, the view rises (38° in town, 48° on the motorway) and the car sits a little lower,
        // to see further down the road; zoomed out for a far radar, it looks more from above.
        val tilt = 38.0 + 10.0 * paceNow - ((speedZoomNow - z).coerceIn(0.0, 2.0) / 2.0) * 12.0
        val at = (carAt + 0.05 * paceNow).coerceAtMost(0.9)
        val camera = CameraPosition.Builder()
            .target(LatLng(pose.position.lat, pose.position.lon))
            .bearing(bearingNow ?: lastCamera?.bearing ?: 0.0)
            .tilt(tilt)
            .zoom(z)
            // Padding at the bottom lifts the car above the middle, at the top lowers it below; on the
            // left it moves the car right, on the right left.
            .padding(
                widthPx * (2 * carX - 1).coerceAtLeast(0.0),
                heightPx * (2 * at - 1).coerceAtLeast(0.0),
                widthPx * (1 - 2 * carX).coerceAtLeast(0.0),
                heightPx * (1 - 2 * at).coerceAtLeast(0.0),
            )
            .build()
        // Back from a look around: the camera flies to the car in a second instead of jumping there.
        if (wasFree) {
            wasFree = false
            lastCamera = camera
            flyingUntilMs = nowMs + RETURN_MS
            runCatching { m.animateCamera(CameraUpdateFactory.newCameraPosition(camera), RETURN_MS.toInt()) }
            return
        }
        if (nowMs < flyingUntilMs) return
        if (!force && lastCamera == camera) return
        lastCamera = camera
        runCatching { m.moveCamera(CameraUpdateFactory.newCameraPosition(camera)) }
    }

    /** The radars as pins standing on the map (the one alerting larger and in front), a glow on the ground under each. */
    fun showRadars(radars: List<Radar>, active: Set<String>, raining: Boolean, probationary: Boolean) {
        lastRadars = Triple(radars, active, raining to probationary)
        val s = style
        // The alerting one last: drawn over the others.
        val json = collection(
            radars.sortedBy { it.id in active }.map { r ->
                val limit = SpeedRules.radarLimit(r, raining, probationary)
                val on = r.id in active
                val name = "pin-${radarColorHex(r.type).drop(1)}-${limit ?: "x"}-${if (on) 1 else 0}"
                if (s != null && name !in pins) {
                    runCatching { s.addImage(name, radarPin(radarColorArgb(r.type).toInt(), limit, on, density).forMap()) }
                    pins += name
                }
                point(r.position, """{"c":"${radarColorHex(r.type)}","i":"$name","r":${if (on) 14 else 9}}""")
            },
        )
        runCatching { s?.getSourceAs<GeoJsonSource>(SRC_RADARS)?.setGeoJson(json) }
    }

    private var lastRadars: Triple<List<Radar>, Set<String>, Pair<Boolean, Boolean>>? = null

    fun showZones(zones: List<ControlZone>) {
        val json = collection(zones.map { line(it.points) })
        zonesJson = json
        runCatching { style?.getSourceAs<GeoJsonSource>(SRC_ZONES)?.setGeoJson(json) }
    }

    /** Roads the radar cars keep driving at this hour: a soft solid orange under the route. */
    fun showPatrols(roads: List<List<LatLon>>) {
        val json = collection(roads.map(::line))
        patrolsJson = json
        runCatching { style?.getSourceAs<GeoJsonSource>(SRC_PATROLS)?.setGeoJson(json) }
    }

    private fun setUp(s: Style) {
        restyle(s)
        s.addImage(PUCK, puck(density).forMap())
        s.addImage(DOT, dot(density).forMap())
        s.addImage(BEAM, beam(density).forMap())
        s.addSource(GeoJsonSource(SRC_PATROLS, patrolsJson ?: collection(emptyList())))
        s.addLayer(
            LineLayer("patrols", SRC_PATROLS).withProperties(
                PropertyFactory.lineColor(ZONE_COLOR), PropertyFactory.lineWidth(7f), PropertyFactory.lineOpacity(0.38f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        s.addSource(GeoJsonSource(SRC_ZONES, zonesJson ?: collection(emptyList())))
        s.addSource(GeoJsonSource(SRC_AHEAD, aheadJson ?: line(emptyList())))
        s.addLayer(
            LineLayer("zones", SRC_ZONES).withProperties(
                PropertyFactory.lineColor(ZONE_COLOR), PropertyFactory.lineWidth(4f), PropertyFactory.lineOpacity(0.55f),
                PropertyFactory.lineDasharray(arrayOf(2f, 1.5f)), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        s.addSource(GeoJsonSource(SRC_RADARS, collection(emptyList())))
        s.addSource(GeoJsonSource(SRC_ME, collection(emptyList())))
        s.addLayer(
            LineLayer("ahead-glow", SRC_AHEAD).withProperties(
                PropertyFactory.lineColor(ACCENT), PropertyFactory.lineWidth(16f), PropertyFactory.lineOpacity(0.16f),
                PropertyFactory.lineBlur(8f), PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        s.addLayer(
            LineLayer("ahead", SRC_AHEAD).withProperties(
                PropertyFactory.lineColor(ACCENT), PropertyFactory.lineWidth(5f), PropertyFactory.lineOpacity(0.85f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        val radarColor = Expression.toColor(Expression.get("c"))
        // Where the radar stands: a soft glow lying on the road, under its pin.
        s.addLayer(
            CircleLayer("radar-halo", SRC_RADARS).withProperties(
                PropertyFactory.circleColor(radarColor), PropertyFactory.circleOpacity(0.32f),
                PropertyFactory.circleRadius(Expression.get("r")), PropertyFactory.circleBlur(0.7f),
                PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
            ),
        )
        s.addLayer(
            SymbolLayer("radar-pin", SRC_RADARS).withProperties(
                PropertyFactory.iconImage(Expression.get("i")), PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        // The beam: where the phone looks, a soft cone lying on the map under the dot.
        s.addLayer(
            SymbolLayer("me-beam", SRC_ME).withProperties(
                PropertyFactory.iconImage(BEAM), PropertyFactory.iconRotate(Expression.get("b")),
                PropertyFactory.iconOpacity(Expression.get("bo")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        s.addLayer(
            CircleLayer("me-glow", SRC_ME).withProperties(
                PropertyFactory.circleColor(ACCENT), PropertyFactory.circleRadius(22f), PropertyFactory.circleOpacity(0.22f),
                PropertyFactory.circleBlur(1f), PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
            ),
        )
        s.addLayer(
            SymbolLayer("me-dot", SRC_ME).withProperties(
                PropertyFactory.iconImage(DOT), PropertyFactory.iconOpacity(Expression.get("d")),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        // Navigation arrow lying flat on the road, pointing the travel direction.
        s.addLayer(
            SymbolLayer("me", SRC_ME).withProperties(
                PropertyFactory.iconImage(PUCK), PropertyFactory.iconRotate(Expression.get("h")),
                PropertyFactory.iconOpacity(Expression.get("a")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        style = s
        lastRadars?.let { (radars, active, rules) -> showRadars(radars, active, rules.first, rules.second) }
    }

    /**
     * Calmer roads and the app's own background, so the map melts into it: darker on black, or a
     * soft Apple-like grey with white roads by day.
     */
    private fun restyle(s: Style) {
        val colors = if (!dark) {
            mapOf(
                "background" to PropertyFactory.backgroundColor("#F2F2F7"),
                "park" to PropertyFactory.fillColor("#E3EDE0"),
                "water" to PropertyFactory.fillColor("#BCD3EA"),
                "landuse_residential" to PropertyFactory.fillColor("#ECECF0"),
                "building" to PropertyFactory.fillColor("#E2E2E8"),
                "highway_minor" to PropertyFactory.lineColor("#D7D7DE"),
                "highway_major_casing" to PropertyFactory.lineColor("#CDCDD5"),
                "highway_major_inner" to PropertyFactory.lineColor("#FFFFFF"),
                "highway_major_subtle" to PropertyFactory.lineColor("#DADAE0"),
                "highway_motorway_casing" to PropertyFactory.lineColor("#C2C2CC"),
                "highway_motorway_inner" to PropertyFactory.lineColor("#FFFFFF"),
                "highway_motorway_subtle" to PropertyFactory.lineColor("#D2D2DA"),
            )
        } else mapOf(
            "background" to PropertyFactory.backgroundColor("#000000"),
            "water" to PropertyFactory.fillColor("#0B1220"),
            "building" to PropertyFactory.fillColor("#0E0E11"),
            "highway_minor" to PropertyFactory.lineColor("#24242A"),
            "highway_major_casing" to PropertyFactory.lineColor("#1A1A1F"),
            "highway_major_inner" to PropertyFactory.lineColor("#34343C"),
            "highway_major_subtle" to PropertyFactory.lineColor("#34343C"),
            "highway_motorway_casing" to PropertyFactory.lineColor("#1E1E24"),
            "highway_motorway_inner" to PropertyFactory.lineColor("#45454F"),
            "highway_motorway_subtle" to PropertyFactory.lineColor("#45454F"),
        )
        for ((id, value) in colors) runCatching { s.getLayer(id)?.setProperties(value) }
        for (layer in s.layers) {
            if (layer.id.startsWith("boundary") || layer.id.startsWith("place_country") || layer.id.startsWith("place_state") ||
                layer.id.startsWith("label_country") || layer.id.startsWith("label_state")
            ) {
                runCatching { layer.setProperties(PropertyFactory.visibility(Property.NONE)) }
            }
            // Thousands of little shapes in a town, hardly seen: the roads are what matters.
            if (!Fluid.level.buildings && layer.id.startsWith("building")) {
                runCatching { layer.setProperties(PropertyFactory.visibility(Property.NONE)) }
            }
        }
    }

    /** Drawn for the map's own pixels: says so, or the map would take it for one of the screen's. */
    private fun Bitmap.forMap(): Bitmap = apply { density = (this@MapHolder.density * DPI).roundToInt() }

    /** Arrow pointing up: blue body, white outline, soft blue glow. */
    private fun puck(density: Float): Bitmap {
        val size = (40 * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val f = size.toFloat()
        val path = Path().apply {
            moveTo(f * 0.5f, f * 0.12f)
            lineTo(f * 0.82f, f * 0.86f)
            lineTo(f * 0.5f, f * 0.68f)
            lineTo(f * 0.18f, f * 0.86f)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFF0A84FF.toInt()
            setShadowLayer(f * 0.08f, 0f, 0f, 0xAA0A84FF.toInt())
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeWidth = f * 0.07f
            color = 0xFFFFFFFF.toInt()
        }
        canvas.drawPath(path, fill)
        canvas.drawPath(path, stroke)
        return bitmap
    }

    /**
     * A radar's pin, standing on the map: a limit sign (white disc, ring in the radar's colour, its
     * limit inside, or a camera when it has none) on a short pointer down to the road, softly
     * shadowed; [active] (alerting) a third larger.
     */
    private fun radarPin(color: Int, limit: Int?, active: Boolean, density: Float): Bitmap {
        val k = density * (if (active) 1.3f else 1f)
        val w = 34 * k
        val h = 46 * k
        val bitmap = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = w / 2
        val r = 13 * k
        val cy = 3 * k + r
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = 0xFFFFFFFF.toInt()
            setShadowLayer(3 * k, 0f, 1.2f * k, 0x66000000)
        }
        // The pointer, from under the sign down to the road.
        val pointer = Path().apply {
            moveTo(cx - r * 0.42f, cy + r * 0.7f)
            lineTo(cx, h - 2 * k)
            lineTo(cx + r * 0.42f, cy + r * 0.7f)
            close()
        }
        canvas.drawPath(pointer, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; setShadowLayer(2 * k, 0f, 1f * k, 0x44000000) })
        canvas.drawCircle(cx, cy, r, shadow)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = r * 0.24f
            this.color = color
        }
        canvas.drawCircle(cx, cy, r - ring.strokeWidth / 2, ring)
        if (limit != null) {
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = 0xFF000000.toInt()
                textAlign = Paint.Align.CENTER
                textSize = r * (if (limit >= 100) 0.78f else 0.95f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            canvas.drawText(limit.toString(), cx, cy - (text.descent() + text.ascent()) / 2, text)
        } else {
            // No limit known (red light, level crossing…): a little camera in the radar's colour.
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            canvas.drawRoundRect(RectF(cx - r * 0.5f, cy - r * 0.3f, cx + r * 0.5f, cy + r * 0.34f), r * 0.12f, r * 0.12f, ink)
            canvas.drawRect(RectF(cx - r * 0.18f, cy - r * 0.44f, cx + r * 0.18f, cy - r * 0.28f), ink)
            canvas.drawCircle(cx, cy + r * 0.02f, r * 0.19f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() })
        }
        return bitmap
    }

    /** The still position: a blue dot in a white ring, softly shadowed. */
    private fun dot(density: Float): Bitmap {
        val size = (26 * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            setShadowLayer(size * 0.12f, 0f, 0f, 0x88000000.toInt())
        }
        canvas.drawCircle(c, c, size * 0.36f, ring)
        canvas.drawCircle(c, c, size * 0.27f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A84FF.toInt() })
        return bitmap
    }

    /** The beam pointing up from the middle: a 60° cone of blue light fading outwards. */
    private fun beam(density: Float): Bitmap {
        val size = (120 * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                c, c, c,
                intArrayOf(0x990A84FF.toInt(), 0x550A84FF, 0x000A84FF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        // Up is -90° on the canvas: the cone from -120° to -60°.
        canvas.drawArc(RectF(0f, 0f, size.toFloat(), size.toFloat()), -120f, 60f, true, paint)
        return bitmap
    }

    private fun point(p: LatLon, props: String) =
        """{"type":"Feature","properties":$props,"geometry":{"type":"Point","coordinates":[${p.lon},${p.lat}]}}"""

    private fun collection(features: List<String>) = """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""

    private fun line(points: List<LatLon>): String =
        if (points.size < 2) collection(emptyList())
        else """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[${points.joinToString(",") { "[${it.lon},${it.lat}]" }}]}}"""

    private fun log2(x: Double) = ln(x) / ln(2.0)

    private companion object {
        const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
        const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"

        /** Back from a look around: the flight to the car. */
        const val RETURN_MS = 900L
        const val DPI = 160

        /** The view tilts from 26 to 48 degrees: above this, a device to spare gets simpler tiles far away. */
        const val FAR_TILES_FROM_DEG = 25.0
        const val ACCENT = "#0A84FF"
        const val ZONE_COLOR = "#FF9F0A"
        const val PUCK = "puck"
        const val DOT = "dot"
        const val BEAM = "beam"

        /** No compass reading for this long: the beam fades away. */
        const val BEAM_STALE_MS = 2_000L
        const val SRC_ME = "me"
        const val SRC_AHEAD = "ahead"
        const val SRC_RADARS = "radars"
        const val SRC_ZONES = "zones"
        const val SRC_PATROLS = "patrols"
        const val LOOK_AROUND_MS = 5_000L
        const val GESTURE_MAX_MS = 30_000L
    }
}
