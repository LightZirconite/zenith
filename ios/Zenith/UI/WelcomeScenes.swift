import SwiftUI

/**
 * A little piece of Zenith at work, on glass: what the authorization of the page is for, seen rather
 * than told (port of WelcomeScenes.kt).
 */
struct WelcomeScene: View {
    enum Kind { case drive, notice, car, music }

    static let width: CGFloat = 280
    static let height: CGFloat = 150

    let kind: Kind
    let tint: Color

    @Environment(\.accessibilityReduceMotion) private var still
    /** One turn of a scene, then it starts again; both ends look the same or fade, so no jump is seen. */
    private static let turnS = 7.0
    @State private var start = Date()

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 60, paused: still)) { time in
            let turn = still ? 0.3 : (max(time.date.timeIntervalSince(start), 0) / Self.turnS).truncatingRemainder(dividingBy: 1)
            Group {
                switch kind {
                case .drive: DriveScene(t: turn)
                case .notice: NoticeScene(t: turn)
                case .car: CarScene(t: turn, tint: tint)
                case .music: MusicScene(t: turn, tint: tint)
                }
            }
            .frame(width: Self.width, height: Self.height)
        }
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .glass(RoundedRectangle(cornerRadius: 26, style: .continuous), color: Zen.group)
    }
}

private enum SceneInk {
    static let alert = Color(.sRGB, red: 1, green: 0x45 / 255, blue: 0x3A / 255, opacity: 1)
    static let road = Color(.sRGB, red: 0x0A / 255, green: 0x84 / 255, blue: 1, opacity: 1)
    static let done = Color(.sRGB, red: 0x30 / 255, green: 0xD1 / 255, blue: 0x58 / 255, opacity: 1)
    static let violet = Color(.sRGB, red: 0x5E / 255, green: 0x5C / 255, blue: 0xE6 / 255, opacity: 1)
    static let orange = Color(.sRGB, red: 1, green: 0x9F / 255, blue: 0x0A / 255, opacity: 1)
}

/** 0 to 1 between [from] and [to] of the turn, eased. */
private func ramp(_ t: Double, _ from: Double, _ to: Double) -> Double {
    let x = min(max((t - from) / (to - from), 0), 1)
    return x * x * (3 - 2 * x)
}

/** Shown from [from] to [to] of the turn, in and out softly. */
private func shown(_ t: Double, _ from: Double, _ to: Double) -> Double {
    ramp(t, from, from + 0.06) * (1 - ramp(t, to - 0.06, to))
}

/** The speed, the limit and the radar coming nearer on the road. */
private struct DriveScene: View {
    let t: Double

    private static let road: Path = {
        let w = WelcomeScene.width
        let h = WelcomeScene.height
        var path = Path()
        path.move(to: CGPoint(x: w * 0.66, y: h * 1.05))
        path.addCurve(to: CGPoint(x: w * 0.88, y: h * 0.3), control1: CGPoint(x: w * 0.7, y: h * 0.7), control2: CGPoint(x: w * 0.95, y: h * 0.62))
        path.addCurve(to: CGPoint(x: w * 0.8, y: -h * 0.05), control1: CGPoint(x: w * 0.86, y: h * 0.16), control2: CGPoint(x: w * 0.8, y: h * 0.08))
        return path
    }()

    var body: some View {
        let metres = max(400 - Int(t / 0.8 * 400) / 50 * 50, 0)
        let speed = 86 - Int(ramp(t, 0.25, 0.55) * 6)
        ZStack(alignment: .topLeading) {
            Canvas { context, _ in draw(&context) }
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 12) {
                    Text("\(speed)")
                        .font(.system(size: 50, weight: .bold).monospacedDigit())
                        .foregroundStyle(speed > 80 ? SceneInk.alert : Zen.text)
                        .frame(height: 52)
                    SceneSign(limit: 80, size: 44)
                }
                Text("km/h").font(.system(size: 13)).foregroundStyle(Zen.dim).frame(height: 15)
                HStack(spacing: 6) {
                    Image(systemName: "video").font(.system(size: 11, weight: .semibold))
                    Text(metres > 0 ? "Radar · \(metres) m" : "Radar").font(.system(size: 13, weight: .semibold).monospacedDigit())
                }
                .foregroundStyle(.white)
                .padding(.leading, 9)
                .padding(.trailing, 12)
                .padding(.vertical, 4)
                .background(SceneInk.alert.opacity(0.9), in: Capsule())
                .opacity(shown(t, 0, 0.9))
                .padding(.top, 6)
            }
            .padding(.leading, 18)
            .padding(.top, 10)
        }
    }

    private func draw(_ context: inout GraphicsContext) {
        context.stroke(Self.road, with: .color(SceneInk.road.opacity(0.22)), style: StrokeStyle(lineWidth: 13, lineCap: .round))
        context.stroke(Self.road, with: .color(SceneInk.road), style: StrokeStyle(lineWidth: 5, lineCap: .round))
        let radar = place(0.72)
        let near = t < 0.84 ? (t / 0.12).truncatingRemainder(dividingBy: 1) : 1
        dot(&context, radar, 8 * (1 + 1.2 * near), SceneInk.alert.opacity(0.5 * (1 - near)))
        dot(&context, radar, 8, .white)
        dot(&context, radar, 5.5, SceneInk.alert)
        let car = place(0.1 + 0.62 * min(t / 0.8, 1) + 0.2 * ramp(t, 0.8, 1))
        let alpha = shown(t, 0, 1)
        dot(&context, car, 8, .white.opacity(alpha))
        dot(&context, car, 5.5, SceneInk.road.opacity(alpha))
    }

    /** The point [share] of the way along the road. */
    private func place(_ share: Double) -> CGPoint {
        Self.road.trimmedPath(from: 0, to: CGFloat(min(max(share, 0.001), 1))).currentPoint ?? .zero
    }

    private func dot(_ context: inout GraphicsContext, _ at: CGPoint, _ r: Double, _ color: Color) {
        context.fill(Path(ellipseIn: CGRect(x: at.x - r, y: at.y - r, width: 2 * r, height: 2 * r)), with: .color(color))
    }
}

/** The locked screen, and Zenith already on the way. */
private struct NoticeScene: View {
    let t: Double

    var body: some View {
        VStack(spacing: 0) {
            Text("14:32")
                .font(.system(size: 34, weight: .semibold).monospacedDigit())
                .foregroundStyle(Zen.text.opacity(0.85))
                .frame(height: 38)
            HStack(spacing: 10) {
                SceneLogo(size: 36)
                VStack(alignment: .leading, spacing: 1) {
                    Text("Zenith est en route").font(.system(size: 14, weight: .semibold)).foregroundStyle(Zen.text)
                    Text("Touche pour ouvrir la petite fenêtre").font(.system(size: 12)).foregroundStyle(Zen.secondary)
                }
                Spacer(minLength: 0)
            }
            .padding(10)
            .background(Zen.text.opacity(0.1), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
            .offset(y: -14 * (1 - ramp(t, 0, 0.08)))
            .opacity(shown(t, 0, 1))
            .padding(.horizontal, 14)
            .padding(.top, 8)
            Spacer(minLength: 0)
        }
        .padding(.top, 8)
    }
}

/** The car leaves, Zenith with it. */
private struct CarScene: View {
    let t: Double
    let tint: Color

    var body: some View {
        ZStack {
            Canvas { context, size in
                let y = size.height * 0.6
                var line = Path()
                line.move(to: CGPoint(x: 0, y: y))
                line.addLine(to: CGPoint(x: size.width, y: y))
                // Slowly away, then steadily: the dashes run under the car.
                let gone = 26 * 14 * ramp(t, 0.1, 0.95)
                context.stroke(
                    line, with: .color(Zen.text.opacity(0.3)),
                    style: StrokeStyle(lineWidth: 3, lineCap: .round, dash: [14, 12], dashPhase: CGFloat(gone))
                )
            }
            Image(systemName: "car.fill")
                .font(.system(size: 40))
                .foregroundStyle(tint)
                .offset(y: -9 + 1.2 * sin(t * 40 * Double.pi) * shown(t, 0.1, 0.95))
            VStack {
                HStack(spacing: 7) {
                    Circle().fill(SceneInk.done).frame(width: 7, height: 7)
                    Text("Zenith est en route").font(.system(size: 13, weight: .semibold)).foregroundStyle(Zen.text)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 5)
                .background(Zen.text.opacity(0.12), in: Capsule())
                .scaleEffect(0.92 + 0.08 * shown(t, 0.25, 0.95))
                .opacity(shown(t, 0.25, 0.95))
                Spacer(minLength: 0)
            }
            .padding(.top, 12)
        }
    }
}

/** The music card of the drive. */
private struct MusicScene: View {
    let t: Double
    let tint: Color

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 13) {
                RoundedRectangle(cornerRadius: 13, style: .continuous)
                    .fill(LinearGradient(colors: [SceneInk.violet, tint, SceneInk.orange], startPoint: .topLeading, endPoint: .bottomTrailing))
                    .frame(width: 54, height: 54)
                    .overlay {
                        HStack(spacing: 3.3) {
                            ForEach(0..<4, id: \.self) { i in
                                Capsule().fill(.white).frame(width: 4, height: bar(i))
                            }
                        }
                    }
                VStack(alignment: .leading, spacing: 2) {
                    Text("Ton titre en cours").font(.system(size: 16, weight: .semibold)).foregroundStyle(Zen.text)
                    Text("Ton artiste").font(.system(size: 13)).foregroundStyle(Zen.secondary)
                }
                Spacer(minLength: 0)
            }
            ZStack(alignment: .leading) {
                Capsule().fill(Zen.text.opacity(0.16))
                Capsule().fill(Zen.text.opacity(shown(t, 0, 1))).frame(width: (WelcomeScene.width - 36) * (0.2 + 0.5 * t))
            }
            .frame(height: 3)
            .padding(.top, 10)
            HStack(spacing: 116) {
                Image(systemName: "backward.fill")
                Image(systemName: "forward.fill")
            }
            .font(.system(size: 17))
            .foregroundStyle(Zen.text)
            .padding(.top, 8)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 18)
        .padding(.top, 14)
    }

    /** Whole turns of the loop: no jump when it starts again. */
    private func bar(_ i: Int) -> CGFloat {
        let turns = Double(9 + 2 * i)
        return CGFloat(24 * (0.4 + 0.3 * (1 + sin(2 * Double.pi * t * turns + Double(i)))))
    }
}

private struct SceneSign: View {
    let limit: Int
    let size: CGFloat

    var body: some View {
        ZStack {
            Circle().fill(.white)
            Circle().strokeBorder(SceneInk.alert, lineWidth: size * 0.106)
            Text("\(limit)").font(.system(size: size * 0.385, weight: .bold)).foregroundStyle(.black)
        }
        .frame(width: size, height: size)
    }
}

private struct SceneLogo: View {
    let size: CGFloat

    var body: some View {
        RoundedRectangle(cornerRadius: size * 0.25, style: .continuous)
            .fill(.black)
            .overlay { ZenithLogo().frame(width: size * 1.45, height: size * 1.45).environment(\.colorScheme, .dark) }
            .clipShape(RoundedRectangle(cornerRadius: size * 0.25, style: .continuous))
            .frame(width: size, height: size)
    }
}
