package zenith.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import zenith.core.SpeedRules
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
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
import zenith.core.Geo
import zenith.core.Glide
import zenith.core.DriveSnapshot
import zenith.core.LatLon
import zenith.core.Radar
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln

/**
 * Tilted map at the top of the drive screen: arrow for the car, road ahead, nearby radars as mini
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
    /** Drawn over the map; defaults to the drive screen's long fade into black. */
    overlay: Brush = DriveFade,
) {
    val context = LocalContext.current
    val holder = remember { MapHolder() }
    val view = remember { holder.create(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle, view) {
        val map = view as? MapView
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
    LaunchedEffect(carAt) { holder.frame(carAt) }
    LaunchedEffect(snapshot) { snapshot?.let(holder::follow) }
    // Between two fixes the car moves on smoothly (Glide), at about 30 frames a second.
    LaunchedEffect(holder) {
        var lastMs = 0L
        while (true) {
            withFrameMillis { }
            val now = SystemClock.elapsedRealtime()
            if (now - lastMs >= 32) {
                lastMs = now
                holder.tick(now)
            }
        }
    }
    // The signs on the map show the driver's limit: 110 for a 130 radar in the rain, as the alerts say.
    val settings by UserSettings.state.collectAsState()
    LaunchedEffect(radars, snapshot?.alerts?.firstOrNull()?.radar?.id, settings.raining, settings.probationary) {
        holder.showRadars(radars, snapshot?.alerts?.map { it.radar.id }?.toSet().orEmpty(), settings.raining, settings.probationary)
    }
    LaunchedEffect(zones) { holder.showZones(zones) }
    val patrols by DriveState.nearbyPatrols.collectAsState()
    LaunchedEffect(patrols) { holder.showPatrols(patrols) }

    Box(modifier) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(overlay))
    }
}

/** Long, progressive fade: clear at the top, melting into the black app background below. */
private val DriveFade = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.45f),
    0.12f to Color.Transparent,
    0.42f to Color.Transparent,
    0.62f to Color.Black.copy(alpha = 0.35f),
    0.8f to Color.Black.copy(alpha = 0.75f),
    1f to Color.Black,
)

/** Owns the MapView and its style objects; every call is a no-op until the style is loaded. */
private class MapHolder {
    private var map: MapLibreMap? = null
    private var carAt = 0.45
    private var style: Style? = null
    private var pendingRadars: String? = null
    private var pendingZones: String? = null
    private var pendingPatrols: String? = null
    private var lastCamera: CameraPosition? = null
    private var zoom: Double? = null
    private var density = 1f

    /** The driver is looking around: the camera stops following until then. */
    private var freeUntilMs = 0L
    private var gesture = false
    private var last: DriveSnapshot? = null
    private val glide = Glide()
    private var zoomTarget: Double? = null
    private var speedZoomNow = 16.3
    private var bearingNow: Double? = null
    private var lastTickMs = 0L

    fun create(context: Context): View = runCatching {
        density = context.resources.displayMetrics.density
        // Twice dead while opening (native crash, GPU driver): no map on this device.
        if (!MapGuard.tryOpen(context)) return View(context)
        MapLibre.getInstance(context)
        // TextureView: blends with the Compose fade drawn on top of it.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply {
            onCreate(null)
            // Drawn once: this device's GPU gets along with the map.
            var drawn = false
            addOnDidFinishRenderingFrameListener(
                MapView.OnDidFinishRenderingFrameListener { _, _, _ ->
                    if (!drawn) MapGuard.opened(context)
                    drawn = true
                },
            )
            getMapAsync { m ->
                map = m
                m.uiSettings.setCompassEnabled(false)
                m.uiSettings.setLogoEnabled(false)
                m.uiSettings.setAttributionEnabled(false)
                m.uiSettings.setRotateGesturesEnabled(false)
                m.uiSettings.setTiltGesturesEnabled(false)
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
                m.setStyle(Style.Builder().fromUri(STYLE)) { s ->
                    runCatching { setUp(s) }.onFailure { Log.w("Zenith", "map style", it) }
                }
            }
        }
    }.getOrElse {
        Log.w("Zenith", "map", it)
        View(context)
    }

    /** Moves the car to another place in the view (the picture-in-picture making room for the Canvas). */
    fun frame(at: Double) {
        if (at == carAt) return
        carAt = at
        tick(SystemClock.elapsedRealtime(), force = true)
    }

    /**
     * Camera behind the car, seen fairly high from above so the road far ahead shows. Zooms out
     * with speed, and further when needed to frame the next radar on the road (up to 4 km).
     */
    fun follow(s: DriveSnapshot) {
        last = s
        glide.fix(s, SystemClock.elapsedRealtime())
        runCatching { style?.getSourceAs<GeoJsonSource>(SRC_AHEAD)?.setGeoJson(line(s.ahead)) }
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

    /**
     * One frame: the arrow and the camera where the car is now ([Glide]: carried on at its speed
     * between two fixes, the gap to the next fix melting away), zoom and heading eased.
     */
    fun tick(nowMs: Long, force: Boolean = false) {
        val pose = glide.at(nowMs) ?: return
        val dtMs = if (lastTickMs == 0L) 16L else (nowMs - lastTickMs).coerceIn(1L, 200L)
        lastTickMs = nowMs
        val heading = pose.headingDeg ?: bearingNow
        // Heading eased (about 0.25 s): corners of the road ahead turn the view, never snap it.
        bearingNow = when {
            bearingNow == null || heading == null -> heading
            else -> {
                var d = heading - bearingNow!!
                if (d > 180) d -= 360
                if (d < -180) d += 360
                Geo.normalizeDeg(bearingNow!! + d * (1 - exp(-dtMs / 250.0)))
            }
        }
        runCatching {
            style?.getSourceAs<GeoJsonSource>(SRC_ME)?.setGeoJson(point(pose.position, """{"h":${bearingNow ?: 0.0}}"""))
        }
        val m = map ?: return
        if (SystemClock.elapsedRealtime() < freeUntilMs) return
        val target = zoomTarget ?: return
        // Zoom eased over about a second, as the old per-fix ease did.
        val z = zoom?.let { it + (target - it) * (1 - exp(-dtMs / 900.0)) } ?: target
        zoom = z
        val heightPx = m.height.toDouble().takeIf { it > 0 } ?: (300.0 * density)
        // Zoomed out for a far radar: look more from above.
        val tilt = 42.0 - ((speedZoomNow - z).coerceIn(0.0, 2.0) / 2.0) * 12.0
        val camera = CameraPosition.Builder()
            .target(LatLng(pose.position.lat, pose.position.lon))
            .bearing(bearingNow ?: lastCamera?.bearing ?: 0.0)
            .tilt(tilt)
            .zoom(z)
            // Padding at the bottom lifts the car above the middle, at the top lowers it below.
            .padding(0.0, heightPx * (2 * carAt - 1).coerceAtLeast(0.0), 0.0, heightPx * (1 - 2 * carAt).coerceAtLeast(0.0))
            .build()
        if (!force && lastCamera == camera) return
        lastCamera = camera
        runCatching { m.moveCamera(CameraUpdateFactory.newCameraPosition(camera)) }
    }

    fun showRadars(radars: List<Radar>, active: Set<String>, raining: Boolean, probationary: Boolean) {
        val json = collection(
            radars.map { r ->
                val limit = SpeedRules.radarLimit(r, raining, probationary)
                val props = """{"c":"${radarColorHex(r.type)}","l":"${limit ?: ""}","r":${if (r.id in active) 12 else 9}}"""
                point(r.position, props)
            },
        )
        val source = style?.getSourceAs<GeoJsonSource>(SRC_RADARS)
        if (source == null) pendingRadars = json else runCatching { source.setGeoJson(json) }
    }

    fun showZones(zones: List<ControlZone>) {
        val json = collection(zones.map { line(it.points) })
        val source = style?.getSourceAs<GeoJsonSource>(SRC_ZONES)
        if (source == null) pendingZones = json else runCatching { source.setGeoJson(json) }
    }

    /** Roads the radar cars keep driving at this hour: a soft solid orange under the route. */
    fun showPatrols(roads: List<List<LatLon>>) {
        val json = collection(roads.map(::line))
        val source = style?.getSourceAs<GeoJsonSource>(SRC_PATROLS)
        if (source == null) pendingPatrols = json else runCatching { source.setGeoJson(json) }
    }

    private fun setUp(s: Style) {
        restyle(s)
        s.addImage(PUCK, puck(density))
        s.addSource(GeoJsonSource(SRC_PATROLS, pendingPatrols ?: collection(emptyList())))
        s.addLayer(
            LineLayer("patrols", SRC_PATROLS).withProperties(
                PropertyFactory.lineColor(ZONE_COLOR), PropertyFactory.lineWidth(7f), PropertyFactory.lineOpacity(0.38f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        s.addSource(GeoJsonSource(SRC_ZONES, pendingZones ?: collection(emptyList())))
        s.addSource(GeoJsonSource(SRC_AHEAD, line(emptyList())))
        s.addLayer(
            LineLayer("zones", SRC_ZONES).withProperties(
                PropertyFactory.lineColor(ZONE_COLOR), PropertyFactory.lineWidth(4f), PropertyFactory.lineOpacity(0.55f),
                PropertyFactory.lineDasharray(arrayOf(2f, 1.5f)), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        s.addSource(GeoJsonSource(SRC_RADARS, pendingRadars ?: collection(emptyList())))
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
        s.addLayer(
            CircleLayer("radar-halo", SRC_RADARS).withProperties(
                PropertyFactory.circleColor(radarColor), PropertyFactory.circleOpacity(0.25f),
                PropertyFactory.circleRadius(Expression.sum(Expression.get("r"), Expression.literal(6))), PropertyFactory.circleBlur(0.6f),
            ),
        )
        s.addLayer(
            CircleLayer("radar", SRC_RADARS).withProperties(
                PropertyFactory.circleColor("#FFFFFF"), PropertyFactory.circleRadius(Expression.get("r")),
                PropertyFactory.circleStrokeColor(radarColor), PropertyFactory.circleStrokeWidth(3f),
            ),
        )
        s.addLayer(
            SymbolLayer("radar-limit", SRC_RADARS).withProperties(
                PropertyFactory.textField(Expression.get("l")), PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                PropertyFactory.textSize(10f), PropertyFactory.textColor("#000000"),
                PropertyFactory.textAllowOverlap(true), PropertyFactory.textIgnorePlacement(true),
            ),
        )
        s.addLayer(
            CircleLayer("me-glow", SRC_ME).withProperties(
                PropertyFactory.circleColor(ACCENT), PropertyFactory.circleRadius(22f), PropertyFactory.circleOpacity(0.22f),
                PropertyFactory.circleBlur(1f), PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
            ),
        )
        // Navigation arrow lying flat on the road, pointing the travel direction.
        s.addLayer(
            SymbolLayer("me", SRC_ME).withProperties(
                PropertyFactory.iconImage(PUCK), PropertyFactory.iconRotate(Expression.get("h")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        style = s
        pendingRadars = null
        pendingZones = null
        pendingPatrols = null
    }

    /** Darker, calmer roads and black background, so the map melts into the app. */
    private fun restyle(s: Style) {
        val colors = mapOf(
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
            if (layer.id.startsWith("boundary") || layer.id.startsWith("place_country") || layer.id.startsWith("place_state")) {
                runCatching { layer.setProperties(PropertyFactory.visibility(Property.NONE)) }
            }
        }
    }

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

    private fun point(p: LatLon, props: String) =
        """{"type":"Feature","properties":$props,"geometry":{"type":"Point","coordinates":[${p.lon},${p.lat}]}}"""

    private fun collection(features: List<String>) = """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""

    private fun line(points: List<LatLon>): String =
        if (points.size < 2) collection(emptyList())
        else """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[${points.joinToString(",") { "[${it.lon},${it.lat}]" }}]}}"""

    private fun log2(x: Double) = ln(x) / ln(2.0)

    private companion object {
        const val STYLE = "https://tiles.openfreemap.org/styles/dark"
        const val ACCENT = "#0A84FF"
        const val ZONE_COLOR = "#FF9F0A"
        const val PUCK = "puck"
        const val SRC_ME = "me"
        const val SRC_AHEAD = "ahead"
        const val SRC_RADARS = "radars"
        const val SRC_ZONES = "zones"
        const val SRC_PATROLS = "patrols"
        const val LOOK_AROUND_MS = 5_000L
        const val GESTURE_MAX_MS = 30_000L
    }
}
