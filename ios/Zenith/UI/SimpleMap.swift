// Port of app/src/main/kotlin/zenith/app/SimpleMap.kt and of what core/SimpleMap.kt works out for it.
import SwiftUI
import UIKit

/**
 * Zenith's own map, drawn from the road tiles of the alerts (core RoadSketch): on an iPhone to spare,
 * and over the online map while that one has nothing to show. The same marks and colours as
 * [DriveMap], without names, buildings nor gestures. Opaque, but for its fade ([melt]); draws again
 * only when something moved.
 */
struct SimpleMap: View {
    let snapshot: Snapshot?
    let radars: [RadarInfo]
    let zones: [ZoneInfo]
    let patrols: [RoadLine]
    let rules: LimitRules
    let lastKnown: GeoPoint?
    /** The arrow or the dot, the same as on the online map. */
    let mark: CarMark
    let carAt: Double
    let carX: Double
    /** Pictures a second. */
    let fps: Double
    let essential: Bool
    let melt: MapMelt?
    let onReady: () -> Void

    @State private var camera = SimpleCamera()
    @State private var sheet: RoadSheet? = nil
    @State private var told = false
    @Environment(\.scenePhase) private var phase

    /** How often to see whether the roads around must be looked up again; and by how much the car must have moved on. */
    private static let roadsEveryMs = 500
    private static let moveM = 120.0

    var body: some View {
        let active = Set(snapshot?.alerts.map { $0.radar.id } ?? [])
        TimelineView(.animation(minimumInterval: 1 / fps)) { _ in
            let now = ProcessInfo.processInfo.systemUptime
            let previous = camera.lastAt
            let pose = camera.pose(at: now)
            let _ = mark.step(at: now)
            SimpleMapPicture(
                pose: pose,
                car: CarLook(mark),
                sheet: sheet,
                ahead: snapshot?.ahead ?? [],
                zones: zones,
                patrols: patrols,
                radars: radars,
                active: active,
                rules: rules,
                carAt: carAt,
                carX: carX,
                melt: melt
            )
            .equatable()
            .onChange(of: pose) { _, current in
                guard current != nil, sheet != nil, phase == .active else { return }
                Fluid.shared.simplePicture(at: now, after: previous, period: 1 / fps)
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onChange(of: phase) { _, _ in if Fluid.shared.base.simpleMap { Fluid.shared.pause() } }
        .onChange(of: snapshot, initial: true) { _, s in
            if let s { camera.follow(s) } else if let lastKnown { camera.place(lastKnown) }
        }
        .onChange(of: lastKnown) { _, p in
            if snapshot == nil, let p { camera.place(p) }
        }
        // A new detail level needs fresh roads even when stopped. Keep the old sheet until the next is ready.
        .task(id: essential) {
            var previous: RoadSheet?
            while !Task.isCancelled {
                if DriveModel.shared.running, let here = camera.here,
                   let next = await RoadSheet.around(here, after: previous, moved: Self.moveM, essential: essential), !Task.isCancelled {
                    previous = next
                    sheet = next
                    if !told {
                        told = true
                        onReady()
                    }
                }
                try? await Task.sleep(for: .milliseconds(Self.roadsEveryMs))
            }
        }
    }
}

// MARK: - Where it is seen from

/** Where the map is seen from, for one picture. */
struct SimplePose: Equatable {
    /** The car, at its place on the screen. */
    let center: GeoPoint
    /** Up on the screen, degrees clockwise from north. */
    let headingDeg: Double
    /** Ground seen ahead of the car, up to the top of the map. */
    let rangeM: Double
}

/**
 * The car carried on along its road between two fixes, the heading and the view eased as on the full
 * map (core SimpleCamera). Main thread; times are the system's uptime, in seconds.
 */
private final class SimpleCamera {
    private let glide = CarGlide()
    private var last: Snapshot?
    private var heading: Double?
    private var range: Double?
    private(set) var lastAt: TimeInterval = 0
    /** The last position given to it, for the roads around. */
    private(set) var here: GeoPoint?

    /** Pictures stopped for longer (the screen off): the view is there at once, not eased from an old one. */
    private static let asleep: TimeInterval = 3

    func follow(_ s: Snapshot) {
        // The same fix again (an alert ignored): the car has moved on since.
        if s.timeMs != last?.timeMs { glide.fix(s, nowMs: Self.ms(ProcessInfo.processInfo.systemUptime)) }
        last = s
        here = s.position
    }

    /** No fix yet: the phone's last known position. */
    func place(_ p: GeoPoint) {
        guard last == nil else { return }
        glide.place(p, nowMs: Self.ms(ProcessInfo.processInfo.systemUptime))
        here = p
    }

    /** Nil before any position. */
    func pose(at t: TimeInterval) -> SimplePose? {
        guard let car = glide.at(nowMs: Self.ms(t)) else { return nil }
        let fresh = lastAt == 0 || t - lastAt > Self.asleep
        let dt = fresh ? 0 : min(max(t - lastAt, 0), 0.2)
        lastAt = t
        let kmh = Double(last?.speedKmh ?? 0)
        let wanted = car.headingDeg ?? heading ?? 0
        var turned = wanted
        if !fresh, let before = heading {
            var d = wanted - before
            if d > 180 { d -= 360 }
            if d < -180 { d += 360 }
            if abs(d) >= 0.05 {
                // Slower in town, where the GPS heading wanders at low speed.
                let turn = 0.25 + 0.45 * (1 - min(max((kmh - 15) / 35, 0), 1))
                turned = (before + d * (1 - exp(-dt / turn))).truncatingRemainder(dividingBy: 360)
                if turned < 0 { turned += 360 }
            }
        }
        heading = turned
        let framed = last?.alerts.first?.distanceM ?? (last?.upcoming?.roadName != nil ? last?.upcoming?.distanceM : nil)
        let target = Cockpit.simpleRange(speedKmh: last?.speedKmh, framedM: framed)
        var seen = target
        if !fresh, let range, abs(target - range) >= 0.5 { seen = range + (target - range) * (1 - exp(-dt / 0.9)) }
        range = seen
        return SimplePose(center: car.position, headingDeg: turned, rangeM: seen)
    }

    private static func ms(_ t: TimeInterval) -> Int64 { Int64(t * 1_000) }
}

/**
 * Ground seen from behind and above the car: a perspective that keeps straight lines straight (meters
 * ahead shrink with depth). The car at [car] in the view, the far end of the range at [top] from its
 * upper edge. Shared with the small window's map (PipScreen).
 */
struct SimpleProjection {
    /** Vertical squash of the ground, as seen from about 40°. */
    static let squash = 0.78

    let center: GeoPoint
    let car: CGPoint
    /** Nothing further behind than this is drawn (it would blow up), meters. */
    let near: Double
    private let sinH: Double
    private let cosH: Double
    private let metersPerLon: Double
    /** Points per meter at the car. */
    private let k: Double
    /** Depth of the perspective, meters. */
    private let depth: Double

    init(_ pose: SimplePose, car: CGPoint, top: Double) {
        center = pose.center
        let h = pose.headingDeg * .pi / 180
        sinH = sin(h)
        cosH = cos(h)
        metersPerLon = Self.metersPerLon(at: pose.center.lat)
        self.car = car
        let d = pose.rangeM * 1.4
        depth = d
        k = max(Double(car.y) - top, 1) * (1 + pose.rangeM / d) / (pose.rangeM * Self.squash)
        near = -0.6 * d
    }

    static let metersPerLat = 110_540.0

    static func metersPerLon(at lat: Double) -> Double { 111_320 * cos(lat * .pi / 180) }

    /** Meters in the car's frame: x to the right, y ahead. */
    func local(_ p: GeoPoint) -> SIMD2<Double> {
        local(east: (p.lon - center.lon) * metersPerLon, north: (p.lat - center.lat) * Self.metersPerLat)
    }

    private func local(east e: Double, north n: Double) -> SIMD2<Double> {
        SIMD2(e * cosH - n * sinH, e * sinH + n * cosH)
    }

    /** Size factor at this depth: 1 at the car, smaller ahead, larger behind. */
    func scale(_ q: SIMD2<Double>) -> Double { 1 / (1 + q.y / depth) }

    func screen(_ q: SIMD2<Double>) -> CGPoint {
        let s = scale(q)
        return CGPoint(x: Double(car.x) + q.x * k * s, y: Double(car.y) - q.y * k * Self.squash * s)
    }

    /** Where the ground [meters] ahead of the car falls, from the top of the view. */
    func yAhead(_ meters: Double) -> CGFloat { screen(SIMD2(0, meters)).y }

    /** A line in the car's frame, cut where it passes too far behind: the stretches left to draw. */
    func clip(_ pts: [SIMD2<Double>]) -> [[SIMD2<Double>]] {
        var runs: [[SIMD2<Double>]] = []
        var run: [SIMD2<Double>] = []
        var previous: SIMD2<Double>?
        for b in pts {
            defer { previous = b }
            guard let a = previous else {
                if b.y >= near { run.append(b) }
                continue
            }
            switch (a.y >= near, b.y >= near) {
            case (true, true):
                run.append(b)
            case (true, false):
                run.append(cut(a, b))
                runs.append(run)
                run = []
            case (false, true):
                run = [cut(a, b), b]
            case (false, false):
                break
            }
        }
        runs.append(run)
        return runs.filter { $0.count > 1 }
    }

    func path(_ runs: [[SIMD2<Double>]]) -> Path {
        var path = Path()
        for run in runs {
            guard let first = run.first else { continue }
            path.move(to: screen(first))
            for q in run.dropFirst() { path.addLine(to: screen(q)) }
        }
        return path
    }

    /** Many [lines] at once, in meters (east, north) from [origin]: what falls off a view of [size] is left out. */
    func path(_ lines: [[SIMD2<Double>]], from origin: GeoPoint, size: CGSize) -> Path {
        let east = (center.lon - origin.lon) * metersPerLon
        let north = (center.lat - origin.lat) * Self.metersPerLat
        let room = CGRect(origin: .zero, size: size).insetBy(dx: -40, dy: -40)
        return Path { path in
            for line in lines {
                var previous: SIMD2<Double>?
                // The path has come to the last point: the next piece goes on from it.
                var there = false
                for point in line {
                    let b = local(east: point.x - east, north: point.y - north)
                    defer { previous = b }
                    guard let a = previous else { continue }
                    if a.y < near && b.y < near {
                        there = false
                        continue
                    }
                    let p = screen(a.y < near ? cut(a, b) : a)
                    let q = screen(b.y < near ? cut(a, b) : b)
                    if max(p.x, q.x) < room.minX || min(p.x, q.x) > room.maxX || max(p.y, q.y) < room.minY || min(p.y, q.y) > room.maxY {
                        there = false
                        continue
                    }
                    if !there || a.y < near { path.move(to: p) }
                    path.addLine(to: q)
                    there = b.y >= near
                }
            }
        }
    }

    private func cut(_ a: SIMD2<Double>, _ b: SIMD2<Double>) -> SIMD2<Double> {
        a + (b - a) * ((near - a.y) / (b.y - a.y))
    }
}

// MARK: - The roads

/** The kinds of roads, from the smallest up: the online map's colours, widths in hundredths of the shorter side. */
enum SimpleRoad: Int, CaseIterable {
    case minor, major, motorway

    init(_ roadClass: String?) {
        switch roadClass ?? "" {
        case "motorway", "trunk", "motorway_link", "trunk_link": self = .motorway
        case "primary", "secondary", "tertiary", "primary_link", "secondary_link", "tertiary_link": self = .major
        default: self = .minor
        }
    }

    func color(dark: Bool) -> Color {
        switch self {
        case .minor: return dark ? Self.rgb(0x24, 0x24, 0x2A) : Self.rgb(0xD7, 0xD7, 0xDE)
        case .major: return dark ? Self.rgb(0x34, 0x34, 0x3C) : .white
        case .motorway: return dark ? Self.rgb(0x45, 0x45, 0x4F) : .white
        }
    }

    /** By day the big roads are white: a grey edge draws them on the pale ground. */
    func edge(dark: Bool) -> Color? {
        guard !dark else { return nil }
        switch self {
        case .minor: return nil
        case .major: return Self.rgb(0xCD, 0xCD, 0xD5)
        case .motorway: return Self.rgb(0xC2, 0xC2, 0xCC)
        }
    }

    private static func rgb(_ r: Double, _ g: Double, _ b: Double) -> Color {
        Color(red: r / 255, green: g / 255, blue: b / 255)
    }

    var width: CGFloat {
        switch self {
        case .minor: return 0.8
        case .major: return 1.3
        case .motorway: return 1.9
        }
    }

    static let edgeWidth: CGFloat = 0.8

    /** The same roads seen from higher are thinner. */
    static func zoom(_ rangeM: Double) -> CGFloat { CGFloat(min(max((400 / rangeM).squareRoot(), 0.6), 1.15)) }
}

/** The roads round a place, ready to draw: by kind, in meters from [origin]. Never changed once made. */
private struct RoadSheet: Equatable, @unchecked Sendable {
    let origin: GeoPoint
    let lines: [[[SIMD2<Double>]]]
    /** How far the small streets go, and the larger roads. */
    let minorM: Double
    let majorM: Double
    /** The tiles it was made from, and which sheet this is. */
    private let roads: AnyObject
    private let id = UUID()

    static func == (a: RoadSheet, b: RoadSheet) -> Bool { a.id == b.id }

    /** Pieces shorter than this would not show, meters. */
    private static let shortest = 4.0

    /** The sheet for [here]; nil: [before] still does, or no road was read yet. */
    static func around(_ here: GeoPoint, after before: RoadSheet?, moved: Double, essential: Bool) async -> RoadSheet? {
        await Task.detached(priority: .userInitiated) {
            guard let network = DriveEngine.shared.roads else { return nil }
            if let before, before.roads === network, before.distance(to: here) < moved { return nil }
            guard let found = Cockpit.simpleRoads(network, here, essential: essential) else { return nil }
            var lines = [[[SIMD2<Double>]]](repeating: [], count: SimpleRoad.allCases.count)
            let perLon = SimpleProjection.metersPerLon(at: here.lat)
            for road in found.roads where road.points.count > 1 {
                var line: [SIMD2<Double>] = []
                line.reserveCapacity(road.points.count)
                for (i, p) in road.points.enumerated() {
                    let q = SIMD2((p.lon - here.lon) * perLon, (p.lat - here.lat) * SimpleProjection.metersPerLat)
                    if let last = line.last, i < road.points.count - 1, hypot(q.x - last.x, q.y - last.y) < shortest { continue }
                    line.append(q)
                }
                lines[SimpleRoad(road.roadClass).rawValue].append(line)
            }
            return RoadSheet(origin: here, lines: lines, minorM: found.minorM, majorM: found.majorM, roads: network)
        }.value
    }

    private init(origin: GeoPoint, lines: [[[SIMD2<Double>]]], minorM: Double, majorM: Double, roads: AnyObject) {
        self.origin = origin
        self.lines = lines
        self.minorM = minorM
        self.majorM = majorM
        self.roads = roads
    }

    private func distance(to p: GeoPoint) -> Double {
        hypot((p.lon - origin.lon) * SimpleProjection.metersPerLon(at: origin.lat), (p.lat - origin.lat) * SimpleProjection.metersPerLat)
    }
}

// MARK: - The picture

/** The car's mark, in one picture. */
private struct CarLook: Equatable {
    let arrow: Double
    let dot: Double
    let beam: Double
    let beamDeg: Double

    init(_ mark: CarMark) {
        arrow = mark.arrowAlpha
        dot = mark.dotAlpha
        beam = mark.beamAlpha
        beamDeg = mark.beamDeg
    }
}

/** One picture of the map; the same as the one before while nothing moves: not drawn again. */
private struct SimpleMapPicture: View, Equatable {
    let pose: SimplePose?
    let car: CarLook
    let sheet: RoadSheet?
    let ahead: [GeoPoint]
    let zones: [ZoneInfo]
    let patrols: [RoadLine]
    let radars: [RadarInfo]
    let active: Set<String>
    let rules: LimitRules
    let carAt: Double
    let carX: Double
    let melt: MapMelt?
    @Environment(\.colorScheme) private var scheme

    private static let accent = Color(red: 0x0A / 255, green: 0x84 / 255, blue: 1)
    private static let zone = Color(red: 1, green: 0x9F / 255, blue: 0x0A / 255)
    /** Where a kind of road starts to melt away, against how far it reaches. */
    private static let meltFrom = 0.63
    /** The widest a hundredth of the view counts for: on a tablet the roads do not get fat. */
    private static let maxUnit: CGFloat = 4.2

    /** Not the look (light or dark): SwiftUI follows it apart. */
    nonisolated static func == (a: SimpleMapPicture, b: SimpleMapPicture) -> Bool {
        a.pose == b.pose && a.car == b.car && a.sheet == b.sheet && a.ahead == b.ahead && a.zones == b.zones && a.patrols == b.patrols
            && a.radars == b.radars && a.active == b.active && a.rules == b.rules && a.carAt == b.carAt && a.carX == b.carX && a.melt == b.melt
    }

    var body: some View {
        Canvas { ctx, size in
            guard let melt else {
                draw(&ctx, size)
                return
            }
            // Its fade is cut out of the picture itself: no mask over the screen for it.
            ctx.drawLayer { layer in
                draw(&layer, size)
                layer.blendMode = .destinationIn
                layer.fill(
                    Path(CGRect(origin: .zero, size: size)),
                    with: .linearGradient(
                        Gradient(stops: melt.stops.map { Gradient.Stop(color: .black.opacity(min(max($0.opacity, 0), 1)), location: $0.at) }),
                        startPoint: .zero,
                        endPoint: melt.across ? CGPoint(x: size.width, y: 0) : CGPoint(x: 0, y: size.height)
                    )
                )
            }
        }
    }

    private func draw(_ ctx: inout GraphicsContext, _ size: CGSize) {
        ctx.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Zen.background))
        guard let pose, size.width > 1, size.height > 1 else { return }
        let p = SimpleProjection(pose, car: CGPoint(x: size.width * CGFloat(carX), y: size.height * CGFloat(carAt)), top: Double(size.height) * 0.06)
        drawRoads(&ctx, p, size, pose.rangeM)
        drawLines(&ctx, p)
        drawRadars(&ctx, p, size)
        drawCar(&ctx, p.car, pose.headingDeg)
    }

    /** The small streets first, melting away where they stop, then the larger roads over them. */
    private func drawRoads(_ ctx: inout GraphicsContext, _ p: SimpleProjection, _ size: CGSize, _ rangeM: Double) {
        guard let sheet else { return }
        let dark = scheme == .dark
        let unit = min(min(size.width, size.height) / 100, Self.maxUnit) * SimpleRoad.zoom(rangeM)
        let paths = sheet.lines.map { p.path($0, from: sheet.origin, size: size) }
        func stroke(_ kind: SimpleRoad, _ color: Color, _ width: CGFloat) {
            ctx.stroke(paths[kind.rawValue], with: .color(color), style: StrokeStyle(lineWidth: width * unit, lineCap: .round, lineJoin: .round))
        }
        // [reach] meters ahead, nothing of what was drawn is left.
        func melt(_ reach: Double) {
            let gone = p.yAhead(reach)
            let whole = p.yAhead(reach * Self.meltFrom)
            guard whole > 0 else { return }
            ctx.fill(
                Path(CGRect(x: 0, y: 0, width: size.width, height: whole)),
                with: .linearGradient(
                    Gradient(colors: [Zen.background, Zen.background.opacity(0)]),
                    startPoint: CGPoint(x: 0, y: gone),
                    endPoint: CGPoint(x: 0, y: whole)
                )
            )
        }
        stroke(.minor, SimpleRoad.minor.color(dark: dark), SimpleRoad.minor.width)
        melt(sheet.minorM)
        for kind in [SimpleRoad.major, .motorway] {
            if let edge = kind.edge(dark: dark) { stroke(kind, edge, kind.width + SimpleRoad.edgeWidth) }
        }
        for kind in [SimpleRoad.major, .motorway] { stroke(kind, kind.color(dark: dark), kind.width) }
        melt(sheet.majorM)
    }

    /** The patrols' roads, the control itineraries, the road ahead: as on the online map. */
    private func drawLines(_ ctx: inout GraphicsContext, _ p: SimpleProjection) {
        func round(_ width: CGFloat) -> StrokeStyle { StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round) }
        var watched = Path()
        for road in patrols { watched.addPath(p.path(p.clip(road.points.map(p.local)))) }
        ctx.stroke(watched, with: .color(Self.zone.opacity(0.38)), style: round(7))
        var controlled = Path()
        for zone in zones { controlled.addPath(p.path(p.clip(zone.points.map(p.local)))) }
        ctx.stroke(controlled, with: .color(Self.zone.opacity(0.55)), style: StrokeStyle(lineWidth: 4, lineJoin: .round, dash: [8, 6]))
        let road = p.path(p.clip(ahead.map(p.local)))
        ctx.stroke(road, with: .color(Self.accent.opacity(0.09)), style: round(18))
        ctx.stroke(road, with: .color(Self.accent.opacity(0.1)), style: round(11))
        ctx.stroke(road, with: .color(Self.accent.opacity(0.85)), style: round(5))
    }

    /** The radars, standing on the road they watch; the alerting one last, over the others. */
    private func drawRadars(_ ctx: inout GraphicsContext, _ p: SimpleProjection, _ size: CGSize) {
        for r in radars.filter({ !active.contains($0.id) }) + radars.filter({ active.contains($0.id) }) {
            let q = p.local(r.position)
            guard q.y > p.near * 0.8 else { continue }
            let at = p.screen(q)
            let on = active.contains(r.id)
            let pin = MapMarks.pin(r, limit: rules.limit(r), active: on)
            guard at.x > -pin.size.width, at.x < size.width + pin.size.width, at.y > 0, at.y < size.height + pin.size.height else { continue }
            lying(&ctx, MapMarks.halo(r.kind), at)
            ctx.draw(Image(uiImage: pin), in: CGRect(x: at.x - pin.size.width / 2, y: at.y - pin.size.height, width: pin.size.width, height: pin.size.height))
        }
    }

    /** The arrow up, the way it goes; the beam where the phone looks. */
    private func drawCar(_ ctx: inout GraphicsContext, _ at: CGPoint, _ headingDeg: Double) {
        lying(&ctx, MapMarks.beam, at, alpha: car.beam, turn: car.beamDeg - headingDeg)
        lying(&ctx, MapMarks.glow, at)
        lying(&ctx, MapMarks.dot, at, alpha: car.dot)
        lying(&ctx, MapMarks.puck, at, alpha: car.arrow)
    }

    /** A picture lying on the road at [at]. */
    private func lying(_ ctx: inout GraphicsContext, _ picture: UIImage, _ at: CGPoint, alpha: Double = 1, turn: Double = 0) {
        guard alpha > 0 else { return }
        var flat = ctx
        flat.opacity = alpha
        flat.translateBy(x: at.x, y: at.y)
        flat.scaleBy(x: 1, y: CGFloat(SimpleProjection.squash))
        flat.rotate(by: .degrees(turn))
        let size = picture.size
        flat.draw(Image(uiImage: picture), in: CGRect(x: -size.width / 2, y: -size.height / 2, width: size.width, height: size.height))
    }
}
