import CoreLocation
import MapLibre
import SwiftUI
import UIKit

/**
 * Tilted map at the top of the drive screen (port of DriveMap.kt): arrow for the car on the move, a
 * dot with a beam towards where the phone looks when still (core Puck), road ahead,
 * nearby radars as mini limit signs and control itineraries as an orange dashed line. The camera
 * frames the next radar on the road when there is one; dragging or pinching looks around, and the
 * camera comes back on its own 5 s after the gesture ends (momentum included), or at once on a tap.
 * Vector tiles from OpenFreeMap (free, no key), credited on the home screen. Any map failure leaves
 * an empty black box. Callers draw their own shade over it (as Android's `overlay`).
 */
struct DriveMap: View {
    let snapshot: Snapshot?
    let radars: [RadarInfo]
    var zones: [ZoneInfo] = []
    /** Height fraction where the car arrow sits, from the top. */
    var carAt: Double = 0.45
    /** Where the phone last was, shown (a pale dot) until the first fix. */
    var lastKnown: GeoPoint? = nil

    var body: some View {
        // The signs on the map show the driver's limit: 110 for a 130 radar in the rain, as the alerts say.
        let settings = SettingsStore.shared
        DriveMapSurface(snapshot: snapshot, lastKnown: lastKnown, radars: radars, zones: zones, patrols: DriveModel.shared.nearbyPatrols, carAt: carAt, rules: LimitRules(raining: settings.raining, probationary: settings.probationary))
            .background(Color.black)
    }
}

/** Hosts the MapLibre view; every change goes through [DriveMapHolder], which skips what is unchanged. */
private struct DriveMapSurface: UIViewRepresentable {
    let snapshot: Snapshot?
    let lastKnown: GeoPoint?
    let radars: [RadarInfo]
    let zones: [ZoneInfo]
    let patrols: [RoadLine]
    let carAt: Double
    let rules: LimitRules

    func makeCoordinator() -> DriveMapHolder { DriveMapHolder() }

    func makeUIView(context: Context) -> UIView { context.coordinator.create() }

    func updateUIView(_ uiView: UIView, context: Context) {
        let holder = context.coordinator
        // Before following: the first camera already puts the car at its place.
        holder.frame(carAt)
        if let snapshot {
            holder.show(snapshot)
        } else if let lastKnown {
            // "Démarrer": the map opens at once where the phone last was, while the satellites come.
            holder.place(lastKnown)
        }
        holder.showRadars(radars, active: Set(snapshot?.alerts.map { $0.radar.id } ?? []), rules: rules)
        holder.showZones(zones)
        holder.showPatrols(patrols)
    }

    static func dismantleUIView(_ uiView: UIView, coordinator: DriveMapHolder) {
        coordinator.release()
    }
}

/** The map view, telling when its size changes (rotation, first layout): the camera is placed again. */
private final class DriveMapView: MLNMapView {
    var onResize: (() -> Void)?
    private var laidOut = CGSize.zero

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.size != laidOut else { return }
        laidOut = bounds.size
        onResize?()
    }
}

/** Owns the map view and its style objects; every call is a no-op for the style until it is loaded. */
private final class DriveMapHolder: NSObject, MLNMapViewDelegate, UIGestureRecognizerDelegate, CLLocationManagerDelegate {
    private static let styleURL = "https://tiles.openfreemap.org/styles/dark"
    private static let accent = mapColor(0x0A84FF)
    private static let zoneColor = mapColor(0xFF9F0A)
    private static let puck = "puck"
    private static let dot = "dot"
    private static let beam = "beam"
    /** No compass reading for this long: the beam fades away. */
    private static let beamStale: TimeInterval = 2
    private static let srcMe = "me"
    private static let srcAhead = "ahead"
    private static let srcRadars = "radars"
    private static let srcZones = "zones"
    private static let srcPatrols = "patrols"
    /** The camera comes back this long after a look around. */
    private static let lookAround: TimeInterval = 5
    /** If the end of a gesture is never reported. */
    private static let gestureMax: TimeInterval = 30
    private static let gestures: MLNCameraChangeReason = [
        .gesturePan, .gesturePinch, .gestureRotate, .gestureZoomIn, .gestureZoomOut, .gestureOneFingerZoom, .gestureTilt,
    ]

    private var map: DriveMapView?
    private var style: MLNStyle?
    private var carAt = 0.45
    private var zoom: Double?
    private var bearing: Double?
    private var placed = false
    private let glide = CarGlide()
    private var zoomTarget: Double?
    private var speedZoomNow = 16.3
    private var lastTick: TimeInterval = 0
    private var link: CADisplayLink?
    private var last: Snapshot?
    private var radars: [RadarInfo] = []
    private var active: Set<String> = []
    private var rules = LimitRules(raining: false, probationary: false)
    private var zones: [ZoneInfo] = []
    private var patrols: [RoadLine] = []

    /** Arrow on the move, dot when still (core Puck). */
    private var arrow = false
    /** Only the phone's last known position so far: the dot is pale. */
    private var provisional = false
    private var placedAt: GeoPoint?
    /** 1 = the dot, 0 = the arrow, eased between the two. */
    private var dotness = 1.0
    /** Which way the phone looks (true north), only while the dot shows on a visible screen. */
    private var compass: CLLocationManager?
    private var beamTarget: Double?
    private var beamAt: TimeInterval = 0
    private var beamNow: Double?
    private var beamShown = 0.0
    private var inBackground = false

    /** The driver is looking around: the camera stops following until then. */
    private var freeUntil: TimeInterval = 0
    private var gesture = false

    private var now: TimeInterval { ProcessInfo.processInfo.systemUptime }

    func create() -> UIView {
        guard let url = URL(string: Self.styleURL) else { return Self.blackBox() }
        let map = DriveMapView(frame: .zero, styleURL: url)
        map.backgroundColor = .black
        map.automaticallyAdjustsContentInset = false
        map.contentInset = .zero
        // Credited on the home screen ("Cartes © OpenFreeMap © OpenStreetMap").
        map.logoView.isHidden = true
        map.attributionButton.isHidden = true
        map.compassView.compassVisibility = .hidden
        map.isRotateEnabled = false
        map.isPitchEnabled = false
        map.delegate = self
        // A tap brings the camera back at once (a double tap still zooms).
        let tap = UITapGestureRecognizer(target: self, action: #selector(tapped))
        tap.delegate = self
        for other in map.gestureRecognizers ?? [] {
            if let double = other as? UITapGestureRecognizer, double.numberOfTapsRequired > 1 {
                tap.require(toFail: double)
            }
        }
        map.addGestureRecognizer(tap)
        map.onResize = { [weak self] in self?.resized() }
        self.map = map
        let center = NotificationCenter.default
        center.addObserver(self, selector: #selector(wentAway), name: UIApplication.didEnterBackgroundNotification, object: nil)
        center.addObserver(self, selector: #selector(cameBack), name: UIApplication.willEnterForegroundNotification, object: nil)
        updateCompass()
        return map
    }

    func release() {
        NotificationCenter.default.removeObserver(self)
        stopCompass()
        link?.invalidate()
        link = nil
        map?.delegate = nil
        map?.onResize = nil
        map = nil
        style = nil
    }

    /** Moves the car to another place in the view. */
    func frame(_ at: Double) {
        guard at != carAt else { return }
        carAt = at
        tick(force: true)
    }

    /** A new fix. */
    func show(_ s: Snapshot) {
        guard s != last else { return }
        follow(s)
    }

    /** No fix yet: the phone's last known position, until the first fix moves the dot. */
    func place(_ p: GeoPoint) {
        guard last == nil, p != placedAt else { return }
        placedAt = p
        provisional = true
        glide.place(p, nowMs: Int64(now * 1000))
        if zoomTarget == nil { zoomTarget = speedZoomNow }
        startTicking()
        tick(force: true)
    }

    // MARK: Compass

    /** The beam's compass runs only while the dot shows, the map is on screen and the app in front. */
    private func updateCompass() {
        let wanted = !arrow && map != nil && !inBackground && CLLocationManager.headingAvailable()
        if wanted && compass == nil {
            let m = CLLocationManager()
            m.delegate = self
            m.headingFilter = 2
            m.headingOrientation = headingOrientation()
            m.startUpdatingHeading()
            compass = m
        } else if !wanted {
            stopCompass()
        }
    }

    private func stopCompass() {
        compass?.stopUpdatingHeading()
        compass?.delegate = nil
        compass = nil
    }

    /** iOS turns the heading to the screen's way (landscape): the top of the picture. */
    private func headingOrientation() -> CLDeviceOrientation {
        switch map?.window?.windowScene?.effectiveGeometry.interfaceOrientation {
        case .landscapeLeft: return .landscapeRight
        case .landscapeRight: return .landscapeLeft
        case .portraitUpsideDown: return .portraitUpsideDown
        default: return .portrait
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateHeading newHeading: CLHeading) {
        guard newHeading.headingAccuracy >= 0 else { return }
        beamTarget = newHeading.trueHeading >= 0 ? newHeading.trueHeading : newHeading.magneticHeading
        beamAt = now
    }

    func locationManagerShouldDisplayHeadingCalibration(_ manager: CLLocationManager) -> Bool { false }

    @objc private func wentAway() {
        inBackground = true
        updateCompass()
    }

    @objc private func cameBack() {
        inBackground = false
        updateCompass()
    }

    func showRadars(_ list: [RadarInfo], active ids: Set<String>, rules: LimitRules) {
        guard list != radars || ids != active || rules != self.rules else { return }
        radars = list
        active = ids
        self.rules = rules
        (style?.source(withIdentifier: Self.srcRadars) as? MLNShapeSource)?.shape = radarShape()
    }

    /** Roads the radar cars keep driving at this hour: a soft solid orange under the route. */
    func showPatrols(_ list: [RoadLine]) {
        guard list != patrols else { return }
        patrols = list
        (style?.source(withIdentifier: Self.srcPatrols) as? MLNShapeSource)?.shape = patrolShape()
    }

    func showZones(_ list: [ZoneInfo]) {
        guard list != zones else { return }
        zones = list
        (style?.source(withIdentifier: Self.srcZones) as? MLNShapeSource)?.shape = zoneShape()
    }

    /**
     * Camera behind the car, seen fairly high from above so the road far ahead shows. Zooms out
     * with speed, and further when needed to frame the next radar on the road (up to 4 km).
     */
    private func follow(_ s: Snapshot) {
        last = s
        provisional = false
        let was = arrow
        arrow = Cockpit.puckArrow(speedKmh: s.speedKmh, headingKnown: s.headingDeg != nil, wasArrow: arrow)
        if arrow != was { updateCompass() }
        glide.fix(s, nowMs: Int64(now * 1000))
        (style?.source(withIdentifier: Self.srcAhead) as? MLNShapeSource)?.shape = (Self.line(s.ahead) as MLNShape?) ?? Self.empty()
        if let map, map.bounds.height > 0 {
            let kmh = Double(s.speedKmh ?? 0)
            let speedZoom = 16.3 - (min(max(kmh - 30, 0), 100) / 100) * 2.3
            // Car at [carAt] of the map height: the speed counter covers the faded part below.
            let aheadPts = Double(map.bounds.height) * carAt
            let framed = s.alerts.first?.distanceM ?? (s.upcoming?.roadName != nil ? s.upcoming?.distanceM : nil)
            var fitZoom: Double?
            if let d = framed, d >= 50, d <= 4_000 {
                // Ground metres per point at zoom z: 40075016.686 cos(lat) / (512 · 2^z); the tilt
                // stretches the far half of the view, roughly ×1.7 at 40°.
                fitZoom = log2(40_075_016.686 * cos(s.position.lat * .pi / 180) * aheadPts * 1.7 / (512 * d * 1.25))
            }
            zoomTarget = min(max(min(speedZoom, fitZoom ?? speedZoom), 12.5), 17)
            speedZoomNow = speedZoom
        }
        startTicking()
        tick(force: true)
    }

    /** About 30 frames a second while the map is shown: the car moves on between two fixes. */
    private func startTicking() {
        guard link == nil else { return }
        let link = CADisplayLink(target: self, selector: #selector(frameTick))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 20, maximum: 30, preferred: 30)
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    @objc private func frameTick() { tick(force: false) }

    /**
     * One frame: the arrow and the camera where the car is now (core Glide: carried on at its speed
     * between two fixes, the gap to the next fix melting away), zoom and heading eased.
     */
    private func tick(force: Bool) {
        let t = now
        guard let pose = glide.at(nowMs: Int64(t * 1000)) else { return }
        let dt = lastTick == 0 ? 0.016 : min(max(t - lastTick, 0.001), 0.2)
        lastTick = t
        // Heading eased (about 0.25 s): corners of the road ahead turn the view, never snap it.
        if let h = pose.headingDeg {
            if let b = bearing {
                var d = h - b
                if d > 180 { d -= 360 }
                if d < -180 { d += 360 }
                bearing = (b + d * (1 - exp(-dt / 0.25))).truncatingRemainder(dividingBy: 360)
                if bearing! < 0 { bearing! += 360 }
            } else {
                bearing = h
            }
        }
        let heading = bearing ?? 0
        // Arrow and dot melt into each other (a quarter of a second); the beam shows only with a
        // fresh compass reading.
        let ease = 1 - exp(-dt / 0.25)
        dotness += ((arrow ? 0 : 1) - dotness) * ease
        if let target = beamTarget { beamNow = Cockpit.compassEase(from: beamNow, target: target, dtMs: Int64(dt * 1000)) }
        let fresh = beamTarget != nil && t - beamAt < Self.beamStale
        beamShown += ((fresh ? dotness : 0) - beamShown) * ease
        if let compass, map?.window != nil {
            let o = headingOrientation()
            if compass.headingOrientation != o { compass.headingOrientation = o }
        }
        (style?.source(withIdentifier: Self.srcMe) as? MLNShapeSource)?.shape = Self.point(pose.position, [
            "h": heading,
            "a": 1 - dotness,
            "d": dotness * (provisional ? 0.55 : 1),
            "b": beamNow ?? 0,
            "bo": beamShown * (provisional ? 0.6 : 1),
        ])
        guard let map, map.bounds.width > 0, map.bounds.height > 0, now >= freeUntil, let target = zoomTarget else { return }
        // Zoom eased over about a second, as the old per-fix animation did.
        let z = zoom.map { $0 + (target - $0) * (1 - exp(-dt / 0.9)) } ?? target
        zoom = z
        // Zoomed out for a far radar: look more from above.
        let tilt = 42 - (min(max(speedZoomNow - z, 0), 2) / 2) * 12
        let height = Double(map.bounds.height)
        // Padding at the bottom lifts the car above the middle, at the top lowers it below.
        let padding = UIEdgeInsets(
            top: CGFloat(height * max(0, 2 * carAt - 1)),
            left: 0,
            bottom: CGFloat(height * max(0, 1 - 2 * carAt)),
            right: 0
        )
        // The same size MapLibre converts the altitude back with.
        let altitude = MLNAltitudeForZoomLevel(z, CGFloat(tilt), pose.position.lat, map.frame.size)
        let camera = MLNMapCamera(lookingAtCenter: pose.position.coordinate, altitude: altitude, pitch: CGFloat(tilt), heading: heading)
        placed = true
        map.setCamera(camera, withDuration: 0, animationTimingFunction: nil, edgePadding: padding, completionHandler: nil)
    }

    private func resized() {
        tick(force: true)
    }

    // MARK: Looking around

    @objc private func tapped() {
        // Looking around: the tap brings the camera back on the car, with its sound.
        if gesture || now < freeUntil { UiSound.play(.recenter) }
        gesture = false
        freeUntil = 0
        tick(force: true)
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
    }

    /** A drag or a pinch frees the camera; it comes back on its own after the gesture, never in the middle of it. */
    func mapView(_ mapView: MLNMapView, regionWillChangeWith reason: MLNCameraChangeReason, animated: Bool) {
        guard !reason.isDisjoint(with: Self.gestures) else { return }
        gesture = true
        freeUntil = now + Self.gestureMax
    }

    /** Called once the gesture and its momentum are over. */
    func mapView(_ mapView: MLNMapView, regionDidChangeWith reason: MLNCameraChangeReason, animated: Bool) {
        guard gesture else { return }
        let touching = mapView.gestureRecognizers?.contains { $0.state == .began || $0.state == .changed } ?? false
        guard !touching else { return }
        gesture = false
        freeUntil = now + Self.lookAround
    }

    // MARK: Style

    func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
        guard style.source(withIdentifier: Self.srcMe) == nil else { return }
        setUp(style)
        self.style = style
        if let last { follow(last) }
    }

    /** No style, no tiles: the black box stays. */
    func mapViewDidFailLoadingMap(_ mapView: MLNMapView, withError error: Error) {
        mapView.isHidden = true
    }

    private func setUp(_ s: MLNStyle) {
        restyle(s)
        s.setImage(Self.puckImage(), forName: Self.puck)
        s.setImage(Self.dotImage(), forName: Self.dot)
        s.setImage(Self.beamImage(), forName: Self.beam)

        let patrolsSource = MLNShapeSource(identifier: Self.srcPatrols, shape: patrolShape(), options: nil)
        s.addSource(patrolsSource)
        let patrolLine = MLNLineStyleLayer(identifier: "patrols", source: patrolsSource)
        patrolLine.lineColor = NSExpression(forConstantValue: Self.zoneColor)
        patrolLine.lineWidth = NSExpression(forConstantValue: 7)
        patrolLine.lineOpacity = NSExpression(forConstantValue: 0.38)
        patrolLine.lineCap = NSExpression(forConstantValue: "round")
        patrolLine.lineJoin = NSExpression(forConstantValue: "round")
        s.addLayer(patrolLine)

        let zonesSource = MLNShapeSource(identifier: Self.srcZones, shape: zoneShape(), options: nil)
        let aheadSource = MLNShapeSource(identifier: Self.srcAhead, shape: Self.empty(), options: nil)
        s.addSource(zonesSource)
        s.addSource(aheadSource)
        let zoneLine = MLNLineStyleLayer(identifier: "zones", source: zonesSource)
        zoneLine.lineColor = NSExpression(forConstantValue: Self.zoneColor)
        zoneLine.lineWidth = NSExpression(forConstantValue: 4)
        zoneLine.lineOpacity = NSExpression(forConstantValue: 0.55)
        zoneLine.lineDashPattern = NSExpression(forConstantValue: [2, 1.5])
        zoneLine.lineJoin = NSExpression(forConstantValue: "round")
        s.addLayer(zoneLine)

        let radarsSource = MLNShapeSource(identifier: Self.srcRadars, shape: radarShape(), options: nil)
        let meSource = MLNShapeSource(identifier: Self.srcMe, shape: Self.empty(), options: nil)
        s.addSource(radarsSource)
        s.addSource(meSource)

        let glow = MLNLineStyleLayer(identifier: "ahead-glow", source: aheadSource)
        glow.lineColor = NSExpression(forConstantValue: Self.accent)
        glow.lineWidth = NSExpression(forConstantValue: 16)
        glow.lineOpacity = NSExpression(forConstantValue: 0.16)
        glow.lineBlur = NSExpression(forConstantValue: 8)
        glow.lineCap = NSExpression(forConstantValue: "round")
        glow.lineJoin = NSExpression(forConstantValue: "round")
        s.addLayer(glow)

        let ahead = MLNLineStyleLayer(identifier: "ahead", source: aheadSource)
        ahead.lineColor = NSExpression(forConstantValue: Self.accent)
        ahead.lineWidth = NSExpression(forConstantValue: 5)
        ahead.lineOpacity = NSExpression(forConstantValue: 0.85)
        ahead.lineCap = NSExpression(forConstantValue: "round")
        ahead.lineJoin = NSExpression(forConstantValue: "round")
        s.addLayer(ahead)

        let radarColor = NSExpression(mglJSONObject: ["to-color", ["get", "c"]] as [Any])
        let halo = MLNCircleStyleLayer(identifier: "radar-halo", source: radarsSource)
        halo.circleColor = radarColor
        halo.circleOpacity = NSExpression(forConstantValue: 0.25)
        halo.circleRadius = NSExpression(mglJSONObject: ["+", ["get", "r"], 6] as [Any])
        halo.circleBlur = NSExpression(forConstantValue: 0.6)
        s.addLayer(halo)

        let disc = MLNCircleStyleLayer(identifier: "radar", source: radarsSource)
        disc.circleColor = NSExpression(forConstantValue: UIColor.white)
        disc.circleRadius = NSExpression(mglJSONObject: ["get", "r"] as [Any])
        disc.circleStrokeColor = radarColor
        disc.circleStrokeWidth = NSExpression(forConstantValue: 3)
        s.addLayer(disc)

        let limit = MLNSymbolStyleLayer(identifier: "radar-limit", source: radarsSource)
        limit.text = NSExpression(mglJSONObject: ["get", "l"] as [Any])
        limit.textFontNames = NSExpression(forConstantValue: ["Noto Sans Bold"])
        limit.textFontSize = NSExpression(forConstantValue: 10)
        limit.textColor = NSExpression(forConstantValue: UIColor.black)
        limit.textAllowsOverlap = NSExpression(forConstantValue: true)
        limit.textIgnoresPlacement = NSExpression(forConstantValue: true)
        s.addLayer(limit)

        // The beam: where the phone looks, a soft cone lying on the map under the dot.
        let beam = MLNSymbolStyleLayer(identifier: "me-beam", source: meSource)
        beam.iconImageName = NSExpression(forConstantValue: Self.beam)
        beam.iconRotation = NSExpression(mglJSONObject: ["get", "b"] as [Any])
        beam.iconOpacity = NSExpression(mglJSONObject: ["get", "bo"] as [Any])
        beam.iconRotationAlignment = NSExpression(forConstantValue: "map")
        beam.iconPitchAlignment = NSExpression(forConstantValue: "map")
        beam.iconAllowsOverlap = NSExpression(forConstantValue: true)
        beam.iconIgnoresPlacement = NSExpression(forConstantValue: true)
        s.addLayer(beam)

        let meGlow = MLNCircleStyleLayer(identifier: "me-glow", source: meSource)
        meGlow.circleColor = NSExpression(forConstantValue: Self.accent)
        meGlow.circleRadius = NSExpression(forConstantValue: 22)
        meGlow.circleOpacity = NSExpression(forConstantValue: 0.22)
        meGlow.circleBlur = NSExpression(forConstantValue: 1)
        meGlow.circlePitchAlignment = NSExpression(forConstantValue: "map")
        s.addLayer(meGlow)

        let dot = MLNSymbolStyleLayer(identifier: "me-dot", source: meSource)
        dot.iconImageName = NSExpression(forConstantValue: Self.dot)
        dot.iconOpacity = NSExpression(mglJSONObject: ["get", "d"] as [Any])
        dot.iconPitchAlignment = NSExpression(forConstantValue: "map")
        dot.iconAllowsOverlap = NSExpression(forConstantValue: true)
        dot.iconIgnoresPlacement = NSExpression(forConstantValue: true)
        s.addLayer(dot)

        // Navigation arrow lying flat on the road, pointing the travel direction.
        let me = MLNSymbolStyleLayer(identifier: "me", source: meSource)
        me.iconImageName = NSExpression(forConstantValue: Self.puck)
        me.iconOpacity = NSExpression(mglJSONObject: ["get", "a"] as [Any])
        me.iconRotation = NSExpression(mglJSONObject: ["get", "h"] as [Any])
        me.iconRotationAlignment = NSExpression(forConstantValue: "map")
        me.iconPitchAlignment = NSExpression(forConstantValue: "map")
        me.iconAllowsOverlap = NSExpression(forConstantValue: true)
        me.iconIgnoresPlacement = NSExpression(forConstantValue: true)
        s.addLayer(me)
    }

    /** Darker, calmer roads and a black background, so the map melts into the app. */
    private func restyle(_ s: MLNStyle) {
        let colors: [(String, UInt32)] = [
            ("background", 0x000000),
            ("water", 0x0B1220),
            ("building", 0x0E0E11),
            ("highway_minor", 0x24242A),
            ("highway_major_casing", 0x1A1A1F),
            ("highway_major_inner", 0x34343C),
            ("highway_major_subtle", 0x34343C),
            ("highway_motorway_casing", 0x1E1E24),
            ("highway_motorway_inner", 0x45454F),
            ("highway_motorway_subtle", 0x45454F),
        ]
        for (id, rgb) in colors {
            guard let found = s.layer(withIdentifier: id) else { continue }
            let color = NSExpression(forConstantValue: mapColor(rgb))
            switch found {
            case let layer as MLNBackgroundStyleLayer: layer.backgroundColor = color
            case let layer as MLNFillStyleLayer: layer.fillColor = color
            case let layer as MLNLineStyleLayer: layer.lineColor = color
            default: break
            }
        }
        for layer in s.layers {
            let id = layer.identifier
            if id.hasPrefix("boundary") || id.hasPrefix("place_country") || id.hasPrefix("place_state") {
                layer.isVisible = false
            }
        }
    }

    // MARK: Shapes

    private func radarShape() -> MLNShape {
        let features: [MLNShape & MLNFeature] = radars.map { r in
            Self.point(r.position, [
                "c": radarColorHex(r.kind),
                "l": rules.limit(r).map(String.init) ?? "",
                "r": active.contains(r.id) ? 12 : 9,
            ])
        }
        return MLNShapeCollectionFeature(shapes: features)
    }

    private func patrolShape() -> MLNShape {
        let lines: [MLNShape & MLNFeature] = patrols.compactMap { Self.line($0.points) }
        return MLNShapeCollectionFeature(shapes: lines)
    }

    private func zoneShape() -> MLNShape {
        let lines: [MLNShape & MLNFeature] = zones.compactMap { Self.line($0.points) }
        return MLNShapeCollectionFeature(shapes: lines)
    }

    private static func point(_ p: GeoPoint, _ attributes: [String: Any]) -> MLNPointFeature {
        let feature = MLNPointFeature()
        feature.coordinate = p.coordinate
        feature.attributes = attributes
        return feature
    }

    private static func line(_ points: [GeoPoint]) -> MLNPolylineFeature? {
        guard points.count >= 2 else { return nil }
        let coordinates = points.map(\.coordinate)
        return MLNPolylineFeature(coordinates: coordinates, count: UInt(coordinates.count))
    }

    private static func empty() -> MLNShape {
        MLNShapeCollectionFeature(shapes: [] as [MLNShape & MLNFeature])
    }

    private static func blackBox() -> UIView {
        let view = UIView()
        view.backgroundColor = .black
        return view
    }

    /** Arrow pointing up: blue body, white outline, soft blue glow. */
    private static func puckImage() -> UIImage {
        let side: CGFloat = 40
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { context in
            let path = UIBezierPath()
            path.move(to: CGPoint(x: side * 0.5, y: side * 0.12))
            path.addLine(to: CGPoint(x: side * 0.82, y: side * 0.86))
            path.addLine(to: CGPoint(x: side * 0.5, y: side * 0.68))
            path.addLine(to: CGPoint(x: side * 0.18, y: side * 0.86))
            path.close()
            let cg = context.cgContext
            cg.saveGState()
            cg.setShadow(offset: .zero, blur: side * 0.08, color: accent.withAlphaComponent(CGFloat(0xAA) / 255).cgColor)
            accent.setFill()
            path.fill()
            cg.restoreGState()
            path.lineJoinStyle = .round
            path.lineWidth = side * 0.07
            UIColor.white.setStroke()
            path.stroke()
        }
    }
}

extension DriveMapHolder {
    /** The still position: a blue dot in a white ring, softly shadowed. */
    fileprivate static func dotImage() -> UIImage {
        let side: CGFloat = 26
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { context in
            let cg = context.cgContext
            let c = side / 2
            cg.saveGState()
            cg.setShadow(offset: .zero, blur: side * 0.12, color: UIColor.black.withAlphaComponent(0.53).cgColor)
            UIColor.white.setFill()
            cg.fillEllipse(in: CGRect(x: c - side * 0.36, y: c - side * 0.36, width: side * 0.72, height: side * 0.72))
            cg.restoreGState()
            mapColor(0x0A84FF).setFill()
            cg.fillEllipse(in: CGRect(x: c - side * 0.27, y: c - side * 0.27, width: side * 0.54, height: side * 0.54))
        }
    }

    /** The beam pointing up from the middle: a 60° cone of blue light fading outwards. */
    fileprivate static func beamImage() -> UIImage {
        let side: CGFloat = 120
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { context in
            let cg = context.cgContext
            let c = CGPoint(x: side / 2, y: side / 2)
            let cone = UIBezierPath()
            cone.move(to: c)
            // Up is -90°: the cone from -120° to -60°.
            cone.addArc(withCenter: c, radius: side / 2, startAngle: -.pi * 2 / 3, endAngle: -.pi / 3, clockwise: true)
            cone.close()
            cg.addPath(cone.cgPath)
            cg.clip()
            let blue = mapColor(0x0A84FF)
            let colors = [blue.withAlphaComponent(0.6).cgColor, blue.withAlphaComponent(0.33).cgColor, blue.withAlphaComponent(0).cgColor] as CFArray
            if let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 0.45, 1]) {
                cg.drawRadialGradient(gradient, startCenter: c, startRadius: 0, endCenter: c, endRadius: side / 2, options: [])
            }
        }
    }
}

/** 0xRRGGBB as an opaque colour, for the style. */
private func mapColor(_ rgb: UInt32) -> UIColor {
    UIColor(
        red: CGFloat((rgb >> 16) & 0xFF) / 255,
        green: CGFloat((rgb >> 8) & 0xFF) / 255,
        blue: CGFloat(rgb & 0xFF) / 255,
        alpha: 1
    )
}
