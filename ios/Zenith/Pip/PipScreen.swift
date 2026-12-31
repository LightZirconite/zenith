import SwiftUI
import UIKit

/**
 * Zenith in miniature, drawn into the picture-in-picture window over Waze or Maps (PipScreen.kt).
 * The map fills the window: a vector mini-map, heading up and tilted like the drive screen's, with
 * the roads around in grey (wider for the big ones), the road ahead lit in blue, nearby radars as
 * small signs, control itineraries dashed in orange and the car's arrow lying on the road. The next
 * radar sits on top, the speed and the limit at the bottom; over the limit near a radar, a red frame
 * pulses. While a Spotify Canvas plays ([canvas]: the setting), it fills the window behind the map
 * from its first frame on, the cover's glow otherwise; the map stays whole at the top and turns
 * barely see-through toward the bottom, more when slow or stopped (Cockpit, like the drive screen);
 * an alert gives the map back and calms the Canvas. Light or dark with the app ([look]). Everything scales with the window: one unit is
 * 1 % of its shorter side. Rendered offscreen for each frame (PipController): [now] drives what
 * moves between two fixes, the smoothing lives in PipCamera.
 */
struct PipScreen: View {
    let look: PipLook
    let snapshot: Snapshot?
    let radars: [RadarInfo]
    var zones: [ZoneInfo] = []
    /** Roads the radar cars keep driving at this hour. */
    var patrols: [RoadLine] = []
    var media: MediaInfo? = nil
    var canvas: Bool = false
    /** The setting: the music's video first, else the map (Cockpit). */
    var canvasFirst: Bool = true
    /** The big number of the drive screen (live speed); nil: the snapshot's. */
    var speedKmh: Int? = nil
    /** Roads around the car, the map's background. */
    var roads: [RoadLine] = []
    /** The Canvas video's current frame (PipController); nil: the cover glows instead. */
    var canvasFrame: CGImage? = nil
    /**
     * The Canvas is laid under this picture afterwards (PipController, so it moves smoothly): no
     * ground, no video here, the map see-through as over a video.
     */
    var canvasBehind: Bool = false
    /** Time of the frame: the pulse, the car carried on between two fixes, the eased camera. */
    var now: Date = Date()
    /** The weather over the map (SkyWatch); clear when the setting is off. */
    var weather: SkyLook = .clear
    /** "GPS perdu" / "Localisation désactivée": no speed, and this in the radar's pill. */
    var outage: String? = nil
    /** Why a sound was just heard, in the radar's pill for a moment. */
    var note: SoundNote? = nil

    var body: some View {
        GeometryReader { geo in
            window(geo.size)
        }
        .background(canvasBehind ? Color.clear : look.ground)
    }

    @ViewBuilder
    private func window(_ size: CGSize) -> some View {
        let unit = min(size.width, size.height) / 100
        let alert = snapshot?.alerts.first
        let danger = alert?.overLimit == true
        let speed = outage != nil ? nil : (speedKmh ?? snapshot?.speedKmh)
        let limit = snapshot?.limitKmh
        let share = Cockpit.music(speedKmh: snapshot?.speedKmh, canvasFirst: canvasFirst, alerting: Cockpit.alerting(snapshot))
        let pose = snapshot.map { PipCamera.shared.pose($0, music: share, now: now) }
        let video = canvas ? canvasFrame : nil
        let glow = canvas && video == nil && !canvasBehind ? PipGlow.image(for: media) : nil
        let melt = blendStops(Self.melt, Self.meltSlow, pose?.music ?? share)
        // The map stays whole with nothing behind it.
        let blend = video == nil && glow == nil && !canvasBehind ? 0.0 : 1.0
        ZStack {
            if !canvasBehind {
                look.ground
            }
            Group {
                if let video {
                    Image(decorative: video, scale: 1)
                        .resizable()
                        .interpolation(.medium)
                        .aspectRatio(contentMode: .fill)
                } else if let glow {
                    Image(uiImage: glow)
                        .resizable()
                        .interpolation(.high)
                        .aspectRatio(contentMode: .fill)
                }
            }
            .frame(width: size.width, height: size.height)
            .clipped()
            .opacity(alert != nil ? 0.6 : 1)
            .overlay(look.ground.opacity(canvasBehind ? 0 : blend * PipLook.veil))
            ZStack {
                look.ground
                if let snapshot, let pose {
                    PipMap(look: look, snapshot: snapshot, pose: pose, roads: roads, radars: radars, zones: zones, patrols: patrols, unit: unit)
                }
                LinearGradient(stops: look.mapShade, startPoint: .top, endPoint: .bottom)
            }
            .mask {
                LinearGradient(
                    stops: melt.map { Gradient.Stop(color: .black.opacity(1 - blend * (1 - $0.opacity)), location: $0.at) },
                    startPoint: .top,
                    endPoint: .bottom
                )
            }
            // The weather on the map, faded out before the speed at the bottom; drawn frame by frame.
            if weather.kind != .clear {
                let moving = Fluid.shared.level.movingWeather
                WeatherCanvas(
                    kind: weather.kind,
                    strength: weather.strength(alerting: alert != nil, musicFocus: pose?.music ?? share),
                    speedKmh: moving ? Double(min(max(speed ?? 0, 0), 150)) : 0,
                    time: moving ? now.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 600) : WeatherLayer.pictureAt,
                    // A few frames a second only: no falling streaks (they jumped), drops resting on the glass.
                    still: true, picture: !moving
                )
                .mask {
                    LinearGradient(stops: melt.map { Gradient.Stop(color: .black.opacity($0.opacity), location: $0.at) }, startPoint: .top, endPoint: .bottom)
                }
            }
            // Over the map and the cover alike: the speed and the limit stay readable.
            LinearGradient(stops: look.bottomShade, startPoint: .top, endPoint: .bottom)
            nextRadar(unit: unit, danger: danger)
            speedAndLimit(unit: unit, speed: speed, limit: limit)
            if danger {
                // Too fast near a radar: a red frame pulses around the whole window.
                RoundedRectangle(cornerRadius: unit * 4)
                    .strokeBorder(PipPalette.red, lineWidth: unit * 2.5)
                    .opacity(pulse)
            }
        }
        .frame(width: size.width, height: size.height)
    }

    /**
     * The radar being announced, else the next one on the road: a pill at the top, red while too fast
     * for it. No position: why, in its place; for a moment, why a sound was heard ([note]).
     */
    @ViewBuilder
    private func nextRadar(unit: CGFloat, danger: Bool) -> some View {
        let alert = snapshot?.alerts.first
        let upcoming = snapshot?.upcoming
        if let outage {
            Text(outage)
                .font(.system(size: unit * 9, weight: .bold))
                .foregroundStyle(look.text)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, unit * 5)
                .padding(.vertical, unit * 3)
                .background(Capsule().fill(look.pill).strokeBorder(look.pillRim, lineWidth: unit * 0.5))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .padding(.top, unit * 5)
        } else if let note, alert == nil {
            Text(note.text)
                .font(.system(size: unit * 8, weight: .bold))
                .foregroundStyle(note.warn ? Color.white : look.text)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, unit * 5)
                .padding(.vertical, unit * 3)
                .background(Capsule().fill(note.warn ? PipPalette.red : look.pill).strokeBorder(note.warn ? Color.clear : look.pillRim, lineWidth: unit * 0.5))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .padding(.top, unit * 5)
        } else if let radar = alert?.radar ?? upcoming?.radar, let distance = alert?.distanceM ?? upcoming?.distanceM {
            HStack(spacing: unit * 3) {
                RadarBadge(kind: radar.kind, limitKmh: alert.map { $0.limitKmh } ?? upcoming?.limitKmh, size: unit * 14)
                Text(Self.distanceText(distance))
                    .font(.system(size: unit * 11, weight: .bold))
                    .monospacedDigit()
                    .foregroundStyle(danger ? Color.white : look.text)
                    .lineLimit(1)
                    .fixedSize()
            }
            .padding(.leading, unit * 2)
            .padding(.trailing, unit * 4)
            .padding(.vertical, unit * 2)
            .background(Capsule().fill(danger ? PipPalette.red : look.pill).strokeBorder(danger ? Color.clear : look.pillRim, lineWidth: unit * 0.5))
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .padding(.top, unit * 5)
        }
    }

    /** Speed and limit, big, at the bottom. */
    private func speedAndLimit(unit: CGFloat, speed: Int?, limit: Int?) -> some View {
        VStack(spacing: 0) {
            Spacer(minLength: 0)
            HStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: -unit * 2) {
                    Text(speed.map(String.init) ?? "--")
                        .font(.system(size: unit * 30, weight: .bold))
                        .monospacedDigit()
                        .foregroundStyle(speedColor(speed, limit))
                    Text("km/h")
                        .font(.system(size: unit * 7, weight: .medium))
                        .foregroundStyle(look.text.opacity(0.6))
                }
                .shadow(color: look.halo.opacity(0.9), radius: unit * 2.5)
                Spacer(minLength: unit * 4)
                if let limit {
                    PipLimitSign(limit: limit, guess: snapshot?.limitSource?.isGuess == true, size: unit * 26)
                        .overlay(alignment: .topTrailing) {
                            if let rain = RainBadge.kind(snapshot) {
                                PrecipBadge(kind: rain, size: unit * 26 * 0.4).offset(x: unit * 26 * 0.12, y: -unit * 26 * 0.08)
                            }
                        }
                        .padding(.bottom, unit * 3)
                }
            }
            .padding(.horizontal, unit * 6)
            .padding(.vertical, unit * 4)
        }
    }

    /** The red frame's opacity, 0.35 to 1 and back every 0.9 s. */
    private var pulse: Double {
        let phase = now.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 0.9) / 0.9
        let k = phase < 0.5 ? phase * 2 : 2 - phase * 2
        return 0.35 + 0.65 * k * k * (3 - 2 * k)
    }

    /**
     * Opacity of the map once a Canvas (or the cover) is behind it: whole at the top, barely
     * see-through lower down, so it only colours the map from behind, never covering a road.
     */
    private static let melt: [FadeStop] = [(at: 0, opacity: 1), (at: 0.35, opacity: 0.92), (at: 1, opacity: 0.68)]

    /** Slow or stopped: the map still whole at the top, the Canvas clearly through it lower down. */
    private static let meltSlow: [FadeStop] = [(at: 0, opacity: 0.95), (at: 0.35, opacity: 0.6), (at: 1, opacity: 0.3)]

    /** Speed digits: plain, orange just under the limit, red above it. */
    private func speedColor(_ speed: Int?, _ limit: Int?) -> Color {
        guard let speed, let limit else { return look.text }
        if speed > limit { return PipPalette.red }
        if speed >= limit - 3 { return PipPalette.orange }
        return look.text
    }

    /** "850 m", "1,2 km". */
    private static func distanceText(_ m: Double) -> String {
        if m < 1_000 { return "\(Int((m / 10).rounded()) * 10) m" }
        return String(format: "%.1f km", m / 1_000).replacingOccurrences(of: ".", with: ",")
    }
}

/**
 * The small window by night or by day, the drive screen's own colours. Given to PipScreen rather than
 * read from the environment: PipController also paints the ground under the video with it.
 */
enum PipLook {
    case dark, light

    /** The page behind everything. */
    var groundColor: CGColor {
        self == .dark ? CGColor(srgbRed: 0, green: 0, blue: 0, alpha: 1) : CGColor(srgbRed: 0xF2 / 255, green: 0xF2 / 255, blue: 0xF7 / 255, alpha: 1)
    }

    var ground: Color { Color(cgColor: groundColor) }

    /** How much of the ground lies over the Canvas. */
    static let veil = 0.25

    var text: Color { self == .dark ? .white : .black }

    /** The soft shadow that keeps the speed readable. */
    var halo: Color { self == .dark ? .black : .white }

    /** The pill of the next radar, nearly opaque to be read over the map; light on a light map, it needs an edge. */
    var pill: Color {
        self == .dark
            ? Color(.sRGB, red: 0x16 / 255, green: 0x16 / 255, blue: 0x1A / 255, opacity: 0xE6 / 255)
            : Color(.sRGB, white: 1, opacity: 0.95)
    }

    var pillRim: Color { self == .dark ? .clear : Color(.sRGB, red: 0x3C / 255, green: 0x3C / 255, blue: 0x43 / 255, opacity: 0.29) }

    /** The map, calmer than on the drive screen, more so under the radar pill; by day the roads are pale already: hardly veiled. */
    var mapShade: [Gradient.Stop] {
        let veils: (Double, Double, Double) = self == .dark ? (0.55, 0.2, 0.25) : (0.3, 0.05, 0.1)
        return [
            .init(color: ground.opacity(veils.0), location: 0),
            .init(color: ground.opacity(veils.1), location: 0.25),
            .init(color: ground.opacity(veils.2), location: 1),
        ]
    }

    /** Under the speed and the limit. */
    var bottomShade: [Gradient.Stop] {
        [
            .init(color: ground.opacity(0), location: 0.45),
            .init(color: ground.opacity(self == .dark ? 0.45 : 0.6), location: 0.75),
            .init(color: ground.opacity(self == .dark ? 0.88 : 0.92), location: 1),
        ]
    }
}

/** Colours of the small window that stay by night and by day, the drive screen's. */
private enum PipPalette {
    static let red = Color(red: 1, green: 0x3B / 255, blue: 0x30 / 255)
    static let orange = Color(red: 1, green: 0x9F / 255, blue: 0x0A / 255)
    static let dim = Color(red: 0x8E / 255, green: 0x8E / 255, blue: 0x93 / 255)
    static let accent = Color(red: 0x0A / 255, green: 0x84 / 255, blue: 1)
    static let zone = Color(red: 1, green: 0x9F / 255, blue: 0x0A / 255)
}

/** Round limit sign: white disc, red ring (grey when the limit is only inferred). */
private struct PipLimitSign: View {
    let limit: Int
    let guess: Bool
    let size: CGFloat

    var body: some View {
        ZStack {
            Circle().fill(Color.white)
            Circle().strokeBorder(guess ? PipPalette.dim : PipPalette.red, lineWidth: size * 0.106)
            Text("\(limit)")
                .font(.system(size: size * (limit >= 100 ? 0.327 : 0.385), weight: .bold))
                .foregroundStyle(Color.black)
        }
        .frame(width: size, height: size)
    }
}

// MARK: - Camera

/** Where the window looks from for one frame. */
private struct PipPose {
    /** The car, at its place on screen. */
    let center: GeoPoint
    /** Up on screen, degrees clockwise from north. */
    let headingDeg: Double
    /** Ground seen ahead of the car, up to the top of the window. */
    let rangeM: Double
    /** The music's share (Cockpit), eased. */
    let music: Double
}

/**
 * The window's camera between two fixes. PipScreen is rebuilt for every frame, so what eases lives
 * here: the car carried on along the road ahead at its speed (fixes come once a second, frames
 * faster), the heading turning smoothly, the view widening with the speed and to frame the next
 * radar, the music's share. Main thread.
 */
private final class PipCamera {
    static let shared = PipCamera()

    private var fixTimeMs: Int64?
    private var glide = CarGlide()
    private var heading: Double?
    private var range: Double?
    private var music: Double?
    private var last = Date.distantPast

    func pose(_ s: Snapshot, music target: Double, now: Date) -> PipPose {
        let dt = now.timeIntervalSince(last)
        // First frame, or frames resumed after a pause: no easing from an old view.
        let snap = dt < 0 || dt > 3
        last = now
        if snap {
            glide = CarGlide()
            fixTimeMs = nil
        }
        let clock = Int64(now.timeIntervalSinceReferenceDate * 1000)
        if s.timeMs != fixTimeMs {
            fixTimeMs = s.timeMs
            glide.fix(s, nowMs: clock)
        }
        // The same car as on the main map: on its road, never beside it (core Glide).
        let car = glide.at(nowMs: clock)
        let center = car?.position ?? s.position
        let wantedHeading = car?.headingDeg ?? s.headingDeg ?? heading ?? 0
        let h = (snap ? nil : heading).map { Self.ease(angle: $0, to: wantedHeading, dt: dt, tau: 0.35) } ?? wantedHeading
        heading = h

        // Zoomed out to frame the radar being announced, or the next one on the road (up to 1.2 km:
        // the roads around only reach about 600 m, the road ahead and the radar go further).
        let framed = s.alerts.first?.distanceM ?? (s.upcoming?.roadName != nil ? s.upcoming?.distanceM : nil)
        let wantedRange = Cockpit.simpleRange(speedKmh: s.speedKmh, framedM: framed, small: true)
        let r = (snap ? nil : range).map { Self.ease($0, to: wantedRange, dt: dt, tau: 1) } ?? wantedRange
        range = r

        let m = (snap ? nil : music).map { Self.ease($0, to: target, dt: dt, tau: 0.4) } ?? target
        music = m

        return PipPose(center: center, headingDeg: h, rangeM: r, music: m)
    }

    /** Exponential easing over [dt] seconds, time constant [tau]. */
    private static func ease(_ value: Double, to target: Double, dt: Double, tau: Double) -> Double {
        value + (target - value) * (1 - exp(-dt / tau))
    }

    /** Same for an angle, by the shorter way round. */
    private static func ease(angle: Double, to target: Double, dt: Double, tau: Double) -> Double {
        let diff = (target - angle + 540).truncatingRemainder(dividingBy: 360) - 180
        let out = (angle + diff * (1 - exp(-dt / tau))).truncatingRemainder(dividingBy: 360)
        return out < 0 ? out + 360 : out
    }
}

/** The music's cover shrunk to a few pixels: stretched over the window, a soft glow of its colours. */
private enum PipGlow {
    private static var source: UIImage?
    private static var glow: UIImage?

    static func image(for media: MediaInfo?) -> UIImage? {
        guard let art = media?.art else { return nil }
        if art === source, let glow { return glow }
        let side: CGFloat = 12
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let small = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
            art.draw(in: CGRect(x: 0, y: 0, width: side, height: side))
        }
        source = art
        glow = small
        return small
    }
}

// MARK: - Map

/**
 * The mini-map, drawn with vectors (MapLibre cannot draw offscreen or in the background), on the ground
 * and with the roads of [SimpleMap]: the car at 60 % of the height, the far end just under the top.
 */
private struct PipMap: View {
    let look: PipLook
    let snapshot: Snapshot
    let pose: PipPose
    let roads: [RoadLine]
    let radars: [RadarInfo]
    let zones: [ZoneInfo]
    let patrols: [RoadLine]
    let unit: CGFloat

    var body: some View {
        Canvas { ctx, size in
            let p = SimpleProjection(
                SimplePose(center: pose.center, headingDeg: pose.headingDeg, rangeM: pose.rangeM),
                car: CGPoint(x: size.width / 2, y: size.height * 0.6),
                top: Double(unit) * 6
            )
            drawRoads(&ctx, p, size)
            drawPatrols(&ctx, p)
            drawZones(&ctx, p)
            drawAhead(&ctx, p)
            drawRadars(&ctx, p, size)
            drawCar(&ctx, p)
        }
    }

    /**
     * The roads around, in the drive screen's map colours, wider for the big ones and thinner zoomed
     * out; they fade out before the edge of what is loaded (about 600 m).
     */
    private func drawRoads(_ ctx: inout GraphicsContext, _ p: SimpleProjection, _ size: CGSize) {
        guard !roads.isEmpty else { return }
        var paths = [Path](repeating: Path(), count: SimpleRoad.allCases.count)
        let essential = Fluid.shared.level.essential
        for road in roads where !essential || road.keepInEssential {
            let kind = SimpleRoad(road.roadClass)
            paths[kind.rawValue].addPath(p.path(p.clip(road.points.map(p.local))))
        }
        let fadeFrom = p.screen(SIMD2(0, 380)).y
        let fadeTo = p.screen(SIMD2(0, 600)).y
        let zoom = SimpleRoad.zoom(pose.rangeM)
        let dark = look == .dark
        func draw(_ kind: SimpleRoad, _ color: Color, width: CGFloat) {
            let fade = Gradient(stops: [.init(color: color.opacity(0), location: 0), .init(color: color, location: 1)])
            ctx.stroke(
                paths[kind.rawValue],
                with: .linearGradient(fade, startPoint: CGPoint(x: 0, y: fadeTo), endPoint: CGPoint(x: 0, y: max(fadeFrom, fadeTo + 1))),
                style: StrokeStyle(lineWidth: unit * width * zoom, lineCap: .round, lineJoin: .round)
            )
        }
        for kind in SimpleRoad.allCases {
            if let edge = kind.edge(dark: dark) { draw(kind, edge, width: kind.width + SimpleRoad.edgeWidth) }
        }
        for kind in SimpleRoad.allCases { draw(kind, kind.color(dark: dark), width: kind.width) }
    }

    /** Roads the radar cars keep driving at this hour: a soft solid orange. */
    private func drawPatrols(_ ctx: inout GraphicsContext, _ p: SimpleProjection) {
        let style = StrokeStyle(lineWidth: unit * 1.9, lineCap: .round, lineJoin: .round)
        for road in patrols {
            ctx.stroke(p.path(p.clip(road.points.map(p.local))), with: .color(PipPalette.zone.opacity(0.38)), style: style)
        }
    }

    /** Control itineraries: dashed orange, brighter for the one being driven. */
    private func drawZones(_ ctx: inout GraphicsContext, _ p: SimpleProjection) {
        let style = StrokeStyle(lineWidth: unit * 1.1, lineCap: .butt, lineJoin: .round, dash: [unit * 2.2, unit * 1.6])
        for zone in zones {
            let path = p.path(p.clip(zone.points.map(p.local)))
            let driven = zone.id == snapshot.zone?.id
            ctx.stroke(path, with: .color(PipPalette.zone.opacity(driven ? 0.85 : 0.55)), style: style)
        }
    }

    /** The road the driver most likely follows: a soft glow, then the line, thinner far away. */
    private func drawAhead(_ ctx: inout GraphicsContext, _ p: SimpleProjection) {
        let runs = p.clip(snapshot.ahead.map(p.local))
        guard !runs.isEmpty else { return }
        ctx.stroke(
            p.path(runs),
            with: .color(PipPalette.accent.opacity(0.16)),
            style: StrokeStyle(lineWidth: unit * 4.5, lineCap: .round, lineJoin: .round)
        )
        var line = ctx
        line.opacity = 0.88
        // One layer: the round ends of the pieces never double up where they meet.
        line.drawLayer { layer in
            for run in runs {
                for (a, b) in zip(run, run.dropFirst()) {
                    let s = min(max(p.scale((a + b) / 2), 0.45), 1.5)
                    var piece = Path()
                    piece.move(to: p.screen(a))
                    piece.addLine(to: p.screen(b))
                    layer.stroke(piece, with: .color(PipPalette.accent), style: StrokeStyle(lineWidth: unit * 1.4 * s, lineCap: .round))
                }
            }
        }
    }

    /** Radars as small signs, far ones first; the one announced or next on the road larger. */
    private func drawRadars(_ ctx: inout GraphicsContext, _ p: SimpleProjection, _ size: CGSize) {
        let active = Set(snapshot.alerts.map(\.radar.id) + [snapshot.upcoming?.radar.id].compactMap { $0 })
        let margin = unit * 10
        let shown = radars
            .map { ($0, p.local($0.position)) }
            .filter { $0.1.y > p.near * 0.8 }
            .sorted { $0.1.y > $1.1.y }
        for (radar, q) in shown {
            let at = p.screen(q)
            guard at.x > -margin, at.x < size.width + margin, at.y > -margin, at.y < size.height + margin else { continue }
            let s = CGFloat(min(max(p.scale(q), 0.55), 1.25))
            let r = unit * (active.contains(radar.id) ? 4.6 : 3.4) * s
            let color = radarColor(radar.kind)
            let halo = r + unit * 1.6 * s
            ctx.fill(Path(ellipseIn: CGRect(x: at.x - halo, y: at.y - halo, width: halo * 2, height: halo * 2)), with: .color(color.opacity(0.25)))
            let disc = Path(ellipseIn: CGRect(x: at.x - r, y: at.y - r, width: r * 2, height: r * 2))
            ctx.fill(disc, with: .color(.white))
            let ring = r * 0.24
            ctx.stroke(
                Path(ellipseIn: CGRect(x: at.x - r + ring / 2, y: at.y - r + ring / 2, width: r * 2 - ring, height: r * 2 - ring)),
                with: .color(color),
                lineWidth: ring
            )
            if let limit = LimitRules(raining: SettingsStore.shared.raining, probationary: SettingsStore.shared.probationary).limit(radar) {
                let text = Text("\(limit)")
                    .font(.system(size: r * (limit >= 100 ? 0.78 : 0.92), weight: .bold))
                    .foregroundStyle(Color.black)
                ctx.draw(text, at: at, anchor: .center)
            }
        }
    }

    /** The car: a blue arrow lying flat on the road, pointing up; paler while estimated (tunnel). */
    private func drawCar(_ ctx: inout GraphicsContext, _ p: SimpleProjection) {
        let c = p.car
        let glow = unit * 9
        ctx.fill(
            Path(ellipseIn: CGRect(x: c.x - glow, y: c.y - glow, width: glow * 2, height: glow * 2)),
            with: .radialGradient(
                Gradient(colors: [PipPalette.accent.opacity(0.35), PipPalette.accent.opacity(0)]),
                center: c,
                startRadius: 0,
                endRadius: glow
            )
        )
        let a = unit * 10
        let squash = CGFloat(SimpleProjection.squash)
        func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: c.x + x * a, y: c.y + y * a * squash) }
        var arrow = Path()
        arrow.move(to: at(0, -0.38))
        arrow.addLine(to: at(0.32, 0.36))
        arrow.addLine(to: at(0, 0.18))
        arrow.addLine(to: at(-0.32, 0.36))
        arrow.closeSubpath()
        var car = ctx
        car.opacity = snapshot.estimated ? 0.55 : 1
        car.fill(arrow, with: .color(PipPalette.accent))
        car.stroke(arrow, with: .color(.white), style: StrokeStyle(lineWidth: unit * 0.7, lineJoin: .round))
    }
}
