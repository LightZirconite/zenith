@file:OptIn(ExperimentalJsExport::class)

package zenith.web

import zenith.core.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.sin

/** The heading sensor belongs to the window. Keep its samples off the driving worker's queue. */
@JsExport
class WebCompass {
    private val mark = CarMark().apply { follow(0, false) }

    fun heading(deg: Double, now: Double) = mark.compass(deg, now.toLong())

    /** W3C device orientation (Z, X, Y), with the screen's top rotated for landscape. */
    fun absolute(alpha: Double, beta: Double, gamma: Double, screen: Double, now: Double) {
        val z = alpha * PI / 180
        val x = beta * PI / 180
        val y = gamma * PI / 180
        val a = screen * PI / 180
        val rightE = cos(z) * cos(y) - sin(z) * sin(x) * sin(y)
        val rightN = sin(z) * cos(y) + cos(z) * sin(x) * sin(y)
        val topE = rightE * sin(a) - cos(x) * sin(z) * cos(a)
        val topN = rightN * sin(a) + cos(z) * cos(x) * cos(a)
        val frontE = cos(y) * sin(z) * sin(x) + cos(z) * sin(y)
        val frontN = sin(z) * sin(y) - cos(z) * cos(y) * sin(x)
        Compass.facing(doubleArrayOf(0.0, topE, frontE, 0.0, topN, frontN, 0.0, 0.0, 0.0))
            ?.let { heading(it, now) }
    }

    fun step(now: Double) = mark.step(now.toLong())
    val degrees: Double get() = mark.beamDeg
    val opacity: Double get() = mark.beamAlpha
}

internal fun radarColor(type: RadarType): String = when (type) {
    RadarType.RED_LIGHT -> "#FF9F0A"
    RadarType.SECTION_START, RadarType.SECTION_END -> "#BF5AF2"
    RadarType.WORKZONE -> "#FFD60A"
    RadarType.MOBILE, RadarType.MOBILE_VEHICLE, RadarType.POLICE -> "#FF375F"
    else -> "#FF3B30"
}

/** DriveMap's worker side. Only screen coordinates and changes to the online lines cross the port. */
class WebMap {
    // Both sizes use the same fixes, including the last one before a window changes shape.
    private val regular = SimpleCamera()
    private val compact = SimpleCamera(small = true)
    private val mark = CarMark()
    private var last: DriveSnapshot? = null
    private var roads: RoadNetwork? = null
    private var sketch: RoadSketch? = null
    private var essentialSketch = false
    private var indexRead: RadarIndex? = null
    private var zonesRead: List<ControlZone>? = null
    private var boxes = emptyList<Pair<ControlZone, BBox>>()
    private var nearby = emptyList<Radar>()
    private var nearbyAt: Long? = null
    private var pins = emptyList<Pin>()
    private val ahead = Lines()
    private val controls = Lines()
    private val patrols = Lines()
    private var changed = true
    private var lastView: View? = null
    private var lastSmall: View? = null
    private var scratch = FloatArray(0)
    private var lastMs = 0L
    private var pace = 0.0
    private var zoom: Double? = null

    /** While MapLibre shows roads the worker can skip the local map's projection. */
    var online = false
        set(value) {
            field = value
            lastSmall = null
        }

    fun follow(
        snapshot: DriveSnapshot, network: RoadNetwork?, index: RadarIndex?, zones: List<ControlZone>,
        profile: DriverProfile, now: Long,
    ) {
        regular.follow(snapshot, now)
        compact.follow(snapshot, now)
        mark.follow(snapshot.speedKmh, snapshot.headingDeg != null)
        last = snapshot
        val here = snapshot.position
        val moved = sketch?.let { Geo.distanceM(it.origin, here) > RoadSketch.MOVE_M } ?: false
        val refresh = network !== roads || index !== indexRead || zones !== zonesRead ||
            (nearbyAt?.let { now - it >= 3_000L } ?: true)
        if (network !== roads || moved) {
            roads = network
            sketch = null
            changed = true
        }
        if (refresh) {
            nearbyAt = now
            indexRead = index
            nearby = index?.currentNear(here, 3_000.0, snapshot.timeMs).orEmpty().filter { profile.possibleRadars || !it.type.possible }
            if (zones !== zonesRead) {
                zonesRead = zones
                boxes = zones.map { it to BBox.of(it.points) }
            }
            val around = BBox.around(here, 4_000.0)
            controls.update(boxes.filter { (_, b) ->
                b.minLat <= around.maxLat && b.maxLat >= around.minLat &&
                    b.minLon <= around.maxLon && b.maxLon >= around.minLon
            }.map { it.first.points })
            patrols.update(network?.patrolled(here, 3_000.0, snapshot.timeMs)?.map { it.points }.orEmpty())
        }
        ahead.update(if (snapshot.ahead.size < 2) emptyList() else listOf(snapshot.ahead))

        // An alert (or an ignore) takes effect immediately, even between two nearby searches.
        val active = snapshot.alerts.map { it.radar.id }.toSet()
        val learner = profile.probationary || snapshot.practice != null
        val next = (nearby + snapshot.alerts.map { it.radar } + listOfNotNull(snapshot.upcoming?.radar))
            .distinctBy { it.id }.sortedBy { it.id in active }.map {
                Pin(it, SpeedRules.radarLimit(it, profile.raining, learner), it.id in active)
            }
        if (pins != next) {
            pins = next
            changed = true
        }
    }

    private data class Pin(val radar: Radar, val limit: Int?, val active: Boolean)

    /** Keep the local strokes and the geographic lines together. Send the latter once per change. */
    private inner class Lines {
        var points = emptyList<List<LatLon>>()
        var pieces = FloatArray(0)
        var dirty = true

        fun update(next: List<List<LatLon>>) {
            if (points == next) return
            points = next
            pieces = if (next.isEmpty()) FloatArray(0) else RoadSketch.pieces(next.first().first(), next)
            dirty = true
            changed = true
        }

        fun send(target: dynamic, name: String) {
            if (!dirty) return
            target[name] = points.map { line -> line.map { arrayOf(it.lon, it.lat) }.toTypedArray() }.toTypedArray()
            dirty = false
        }
    }

    private data class View(
        val pose: SimplePose, val width: Double, val height: Double, val x: Double, val y: Double,
        val zoom: Double, val tilt: Double, val at: Double, val dot: Double, val online: Boolean,
        val compass: Boolean,
    )

    /** Null when stationary. Keep the last picture on the canvas, including while the GPS is quiet. */
    fun frame(now: Long, width: Double, height: Double, landscape: Boolean, small: Boolean, essential: Boolean): dynamic {
        if (width < 1 || height < 1) return null
        val s = last ?: return null
        val pose = (if (small) compact else regular).at(now) ?: return null
        if (!small) mark.step(now)
        val carX = if (landscape && !small && s.practice == null) 0.30 else 0.5
        val carY = when {
            small -> 0.5
            landscape || s.practice != null -> 0.62
            else -> 0.28 / 0.8
        }
        // The same Mercator zoom, pitch and eased padding as DriveMap on Android and iPhone.
        val dt = if (lastMs == 0L) 16L else (now - lastMs).coerceIn(1L, 200L)
        if (!small) lastMs = now
        fun ease(from: Double, to: Double, tau: Double) =
            if (abs(to - from) < 0.002) to else from + (to - from) * (1 - exp(-dt / tau))
        val speed = s.speedKmh ?: 0
        if (!small) pace = ease(pace, ((speed - 40) / 80.0).coerceIn(0.0, 1.0), 2_000.0)
        val bySpeed = 16.3 - ((speed - 30) / 100.0).coerceIn(0.0, 1.0) * 2.3
        val distance = s.alerts.firstOrNull()?.distanceM ?: s.upcoming?.takeIf { it.roadName != null }?.distanceM
        val fit = distance?.takeIf { it in 50.0..4_000.0 }?.let {
            log2(40_075_016.686 * cos(s.position.lat * PI / 180) * height * carY * 1.7 / (512 * it * 1.25))
        }
        val target = minOf(bySpeed, fit ?: bySpeed).coerceIn(12.5, 17.0)
        val z = if (small) target else ease(zoom ?: target, target, 900.0)
        if (!small) zoom = z
        val tilt = 38 + 10 * pace - (bySpeed - z).coerceIn(0.0, 2.0) * 6
        // The small window renders a local map while the main window can still use MapLibre.
        val useOnline = !small && online
        // Both views share one sketch. A level change can happen without another GPS fix.
        if (!useOnline && roads != null && (sketch == null || essentialSketch != essential)) {
            sketch = roads?.let { RoadSketch.of(it, s.position, essential) }
            essentialSketch = essential
            changed = true
        }
        val view = View(pose, width, height, carX, carY, z, tilt, carY + 0.05 * pace, mark.dotAlpha, useOnline,
            !small && mark.look == Puck.Look.DOT)
        if (changed) lastSmall = null
        if (!changed && view == (if (small) lastSmall else lastView)) return null
        if (!small && (width != lastView?.width || height != lastView?.height || (lastView?.online == true && !online))) {
            ahead.dirty = true
            controls.dirty = true
            patrols.dirty = true
        }
        val out = js("({})")
        out.width = width
        out.height = height
        out.x = carX
        out.y = carY
        out.lon = pose.center.lon
        out.lat = pose.center.lat
        out.bearing = pose.headingDeg
        out.range = pose.rangeM
        out.dot = mark.dotAlpha
        out.compass = view.compass
        out.practice = s.practice != null
        out.arrow = mark.arrowAlpha
        out.squash = MapProjection.SQUASH
        out.zoom = view.zoom
        out.pitch = view.tilt
        out.at = view.at
        if (!small) {
            ahead.send(out, "ahead")
            controls.send(out, "controls")
            patrols.send(out, "patrols")
        }
        if (!useOnline) out.local = project(view)
        val projection = if (useOnline) null else MapProjection(pose.center, pose, width, height, carX, carY, height * 0.06)
        out.pins = js("[]")
        for (pin in pins) {
            val p = pin.radar.position
            val point = projection?.spot(p)
            val info = js("({})")
            info.lon = p.lon
            info.lat = p.lat
            info.x = point?.x
            info.y = point?.y
            info.limit = pin.limit
            info.active = pin.active
            info.color = radarColor(pin.radar.type)
            out.pins.push(info)
        }
        if (small) lastSmall = view else {
            lastView = view
            changed = false
        }
        return out
    }

    private fun project(view: View): dynamic {
        // A little ground beyond each edge lets the user drag before zooming. Keep the same perspective.
        val margin = 0.25
        val size = 1 + 2 * margin
        fun from(origin: LatLon) = MapProjection(
            origin, view.pose, view.width * size, view.height * size,
            (view.x + margin) / size, (view.y + margin) / size, view.height * (0.06 + margin),
        )
        // A subarray would clone its entire backing buffer in postMessage. Copy only visible pieces.
        fun pixels(camera: MapProjection, pieces: FloatArray): FloatArray {
            if (scratch.size < pieces.size) scratch = FloatArray(pieces.size)
            return scratch.copyOf(camera.project(pieces, scratch))
        }
        fun line(lines: Lines): FloatArray? = lines.points.firstOrNull()?.let { pixels(from(it.first()), lines.pieces) }
        val local = js("({})")
        local.margin = margin
        sketch?.let { roads ->
            val camera = from(roads.origin)
            local.minor = pixels(camera, roads.pieces(RoadWeight.MINOR))
            local.major = pixels(camera, roads.pieces(RoadWeight.MAJOR))
            local.motorway = pixels(camera, roads.pieces(RoadWeight.MOTORWAY))
            local.minorEnd = camera.yAhead(roads.minorM)
            local.minorStart = camera.yAhead(roads.minorM * 0.63)
            local.majorEnd = camera.yAhead(RoadSketch.MAJOR_M)
            local.majorStart = camera.yAhead(RoadSketch.MAJOR_M * 0.63)
        }
        local.patrols = line(patrols)
        local.controls = line(controls)
        local.ahead = line(ahead)
        return local
    }
}
