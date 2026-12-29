import SwiftUI

// Port of Style.kt: the liquid glass of every surface, the press under the finger, the arrivals and
// the fades shared by all the screens.

/** Translucent "glass" of the drive screen, shared by the music strip, chips, cards and buttons (light or dark, [Zen]). */
let Glass = Zen.glass
/** Light under the finger on a glass surface; the prominent button (white by night, black by day) gets its own. */
let PressLight = Zen.press
let PressShade = Zen.pressOnProminent
/** Widest a page or the drive screen's column grows on a tablet or a car screen. */
let PAGE_MAX_WIDTH: CGFloat = 640
/** From this width a menu and its page stand side by side (the settings), the menu [COLUMNS_MENU_WIDTH] wide. */
let COLUMNS_MIN_WIDTH: CGFloat = 840
let COLUMNS_MENU_WIDTH: CGFloat = 392

/** Lower than this (a phone lying down), the menu is only [COLUMNS_MENU_LOW_WIDTH] wide and the margins are thin. */
let COLUMNS_LOW_HEIGHT: CGFloat = 560
let COLUMNS_MENU_LOW_WIDTH: CGFloat = 340

/** (fraction of the height or width, opacity) stops of a fade mask. */
typealias FadeStop = (at: CGFloat, opacity: Double)

/** The same fade seen from the other side: a stop at x goes to 1 - x. */
func mirrored(_ stops: [FadeStop]) -> [FadeStop] {
    stops.map { (1 - $0.at, $0.opacity) }.reversed()
}

/** The stops read at [x], straight from one to the next. */
func fadeValue(_ stops: [FadeStop], at x: CGFloat) -> Double {
    guard let next = stops.firstIndex(where: { $0.at >= x }) else { return stops.last?.opacity ?? 0 }
    guard next > 0 else { return stops[0].opacity }
    let a = stops[next - 1], b = stops[next]
    return b.at <= a.at ? b.opacity : a.opacity + (b.opacity - a.opacity) * Double((x - a.at) / (b.at - a.at))
}

/** The same stops on a longer place: [k] times the length, after [from] of nothing new (their first value holds before, [after] beyond). */
func within(_ stops: [FadeStop], from: CGFloat, k: CGFloat, after: Double) -> [FadeStop] {
    let placed = stops.map { (at: from + $0.at * k, opacity: $0.opacity) }
    let end = from + k
    return end < 1 ? placed + [(at: end, opacity: after), (at: 1, opacity: after)] : placed
}

/** Stop by stop, [from] at 0 to [to] at 1; both lists the same length. */
func blendStops(_ from: [FadeStop], _ to: [FadeStop], _ k: Double) -> [FadeStop] {
    zip(from, to).map { a, b in (a.at + (b.at - a.at) * CGFloat(k), a.opacity + (b.opacity - a.opacity) * k) }
}

extension EnvironmentValues {
    /** Inside a [tap]: the glass beneath answers the finger itself (iOS's interactive Liquid Glass). */
    @Entry var glassTouch: Bool = false
}

extension View {
    /**
     * A surface of iOS's own Liquid Glass in [shape], as the system's bars and buttons: the backdrop
     * bends and blurs through it, its edges catch the light. [color] tints it: the drive screen's
     * light tint by default (enough for words over the map and the Canvas), a group's, or the
     * prominent button's; clear, the bare glass. Inside a [tap], the glass answers the finger (it
     * swells and lights up from the touch). Content clipped to [shape]; a [sheen] after it stays inside.
     */
    func glass<S: Shape>(_ shape: S, color: Color = Glass) -> some View {
        modifier(GlassSurface(shape: shape, tint: color))
    }

    /** A band of light crossing the surface once as it appears, like glass catching the sun. After [glass]. */
    func sheen() -> some View { modifier(SheenPass()) }

    /** Arrives in turn with the rest of its screen ([Moves.turn]): rises a little and fades in. */
    func cascade(_ index: Int) -> some View { modifier(CascadeIn(index: index)) }

    /**
     * Tappable the liquid-glass way, instead of a plain highlight: under the finger the surface
     * swells ([lift]; below 1 it sinks, for big cards) and lights up from the touch within [shape]
     * ([glow]); let go, it springs back with a little bounce, even after a very brief tap. Each
     * press has its [sound] and a light haptic ([UiSound]); a long press opens (its own sound and
     * a heavier haptic, then [onLongPress]). Put it after the surface's own [glass] so the whole
     * surface moves. Text inside without a color of its own takes the text color ([Zen.text]).
     */
    func tap<S: Shape>(
        enabled: Bool = true,
        shape: S = Rectangle(),
        sound: UiSound.Kind? = .tap,
        lift: CGFloat = 1.05,
        glow: Color = PressLight,
        onLongPress: (() -> Void)? = nil,
        action: @escaping () -> Void
    ) -> some View {
        modifier(LiquidTap(enabled: enabled, shape: shape, sound: sound, lift: lift, glow: glow, onLongPress: onLongPress, action: action))
    }

    /**
     * Fades the content out along its height: stops are (height fraction, opacity), 1 whole, 0 gone.
     * A real mask, not a dark band: what lies beneath shows through, as in a crossfade.
     */
    func verticalFade(_ stops: [FadeStop]) -> some View {
        mask { LinearGradient(stops: gradientStops(stops), startPoint: .top, endPoint: .bottom) }
    }

    /** Same as [verticalFade], across the width: stops are (width fraction, opacity). */
    func horizontalFade(_ stops: [FadeStop]) -> some View {
        mask { LinearGradient(stops: gradientStops(stops), startPoint: .leading, endPoint: .trailing) }
    }

    /** Folds the status bar (time, battery) away while [hidden]; the safe area keeps its room, nothing jumps. */
    func immersiveBars(hidden: Bool) -> some View { statusBarHidden(hidden) }
}

/** A fade's stops as a mask's: opacity is all that counts. */
private func gradientStops(_ stops: [FadeStop]) -> [Gradient.Stop] {
    stops.map { Gradient.Stop(color: .black.opacity(min(max($0.opacity, 0), 1)), location: $0.at) }
}

/** The Liquid Glass of [glass]: tinted, interactive inside a [tap]. */
private struct GlassSurface<S: Shape>: ViewModifier {
    let shape: S
    let tint: Color
    @Environment(\.glassTouch) private var touch

    func body(content: Content) -> some View {
        let tinted: SwiftUI.Glass = tint == .clear ? .regular : .regular.tint(tint)
        content
            .clipShape(shape)
            .glassEffect(touch ? tinted.interactive() : tinted, in: shape)
            .preference(key: GlassShapeKey.self, value: AnyShape(shape))
            .preference(key: GlassBeneathKey.self, value: true)
    }
}

/** A [glass] lies beneath: its own touch light takes the place of the [tap]'s. */
private struct GlassBeneathKey: PreferenceKey {
    static let defaultValue = false

    static func reduce(value: inout Bool, nextValue: () -> Bool) {
        value = value || nextValue()
    }
}

/** The shape of the glass beneath, so the light crossing it ([sheen]) stays inside. */
private struct GlassShapeKey: PreferenceKey {
    static let defaultValue: AnyShape? = nil

    static func reduce(value: inout AnyShape?, nextValue: () -> AnyShape?) {
        value = value ?? nextValue()
    }
}

/** The band of light of [sheen]: from left of the surface to past its right edge, once. */
private struct SheenPass: ViewModifier {
    @State private var pass: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .overlayPreferenceValue(GlassShapeKey.self) { shape in
                GeometryReader { geo in
                    let width = geo.size.width
                    let band = width * 0.3
                    LinearGradient(
                        stops: [
                            .init(color: .clear, location: 0),
                            .init(color: .white.opacity(0.2), location: 0.5),
                            .init(color: .clear, location: 1),
                        ],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                    .frame(width: band * 2, height: geo.size.height)
                    .offset(x: width * (-0.4 + 1.8 * pass) - band)
                }
                .clipShape(shape ?? AnyShape(Rectangle()))
                .allowsHitTesting(false)
            }
            .onAppear {
                guard pass == 0 else { return }
                withAnimation(.timingCurve(0.4, 0, 0.2, 1, duration: 1.1).delay(0.15)) { pass = 1 }
            }
    }
}

/** The arrival of [cascade]: up 20 pt, from transparent. */
private struct CascadeIn: ViewModifier {
    let index: Int
    @State private var k: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .opacity(Double(k))
            .offset(y: UIAccessibility.isReduceMotionEnabled ? 0 : (1 - k) * 20)
            .onAppear {
                guard k == 0 else { return }
                withAnimation(Moves.glide.delay(Moves.turn(index))) { k = 1 }
            }
    }
}

/**
 * What a [tap] remembers between renders without redrawing: its size, a long press already
 * handled, a press seen going down (else the tap was too quick to show one).
 */
private final class PressMemo {
    var size = CGSize.zero
    var longFired = false
    var pressSeen = false
}

/**
 * The [tap] itself: a real button (scrolling cancels it, VoiceOver knows it), drawn by
 * [LiquidPressStyle]. Where the finger lifted comes from a tap watched alongside; a long press
 * swallows the tap that ends it.
 */
private struct LiquidTap<S: Shape>: ViewModifier {
    let enabled: Bool
    let shape: S
    let sound: UiSound.Kind?
    let lift: CGFloat
    let glow: Color
    let onLongPress: (() -> Void)?
    let action: () -> Void

    @State private var point = UnitPoint.center
    @State private var taps = 0
    @State private var memo = PressMemo()

    func body(content: Content) -> some View {
        Button {
            // The end of a slide over the page, not a touch.
            if PageSlide.quiet { return }
            taps += 1
            if memo.longFired {
                memo.longFired = false
                return
            }
            // The sound comes once the action has worked (UiSound.attempt): an app that is not
            // there, a screen iOS refused, stays silent with a short "no".
            if UiSound.attempt(action) {
                if let sound { UiSound.play(sound) }
            } else {
                UiSound.refused()
            }
        } label: {
            content
        }
        .buttonStyle(LiquidPressStyle(shape: shape, lift: lift, glow: glow, point: point, taps: taps, memo: memo))
        .onGeometryChange(for: CGSize.self) { proxy in
            proxy.size
        } action: { size in
            memo.size = size
        }
        .simultaneousGesture(
            SpatialTapGesture().onEnded { value in
                let size = memo.size
                guard size.width > 0, size.height > 0 else { return }
                point = UnitPoint(
                    x: min(max(value.location.x / size.width, 0), 1),
                    y: min(max(value.location.y / size.height, 0), 1)
                )
            }
        )
        .simultaneousGesture(
            LongPressGesture(minimumDuration: 0.5).onEnded { _ in
                guard let onLongPress else { return }
                memo.longFired = true
                if UiSound.attempt(onLongPress) { UiSound.play(.open, long: true) } else { UiSound.refused() }
            },
            including: onLongPress == nil ? .subviews : .all
        )
        .disabled(!enabled)
    }
}

/** The look of a [tap] for its button: see [LiquidPressSurface]. */
private struct LiquidPressStyle<S: Shape>: ButtonStyle {
    let shape: S
    let lift: CGFloat
    let glow: Color
    let point: UnitPoint
    let taps: Int
    let memo: PressMemo

    func makeBody(configuration: Configuration) -> some View {
        LiquidPressSurface(
            label: configuration.label,
            pressed: configuration.isPressed,
            shape: shape,
            lift: lift,
            glow: glow,
            point: point,
            taps: taps,
            memo: memo
        )
    }
}

/**
 * The liquid press: the surface swells toward the finger on a spring and a light rises inside its
 * shape; let go, it springs back past its size and settles. A press too brief to be seen carries
 * on toward the swell first, then bounces back, so every tap shows.
 */
private struct LiquidPressSurface<S: Shape>: View {
    let label: ButtonStyleConfiguration.Label
    let pressed: Bool
    let shape: S
    let lift: CGFloat
    let glow: Color
    let point: UnitPoint
    let taps: Int
    let memo: PressMemo

    @State private var swell: CGFloat = 1
    @State private var light: Double = 0
    @State private var onGlass = false
    @State private var downAt = Date.distantPast
    @Environment(\.pageHeld) private var pageHeld

    var body: some View {
        label
            .foregroundStyle(Zen.text)
            .environment(\.glassTouch, true)
            .contentShape(shape)
            .overlay {
                GeometryReader { geo in
                    let radius = max(geo.size.width, geo.size.height) * 0.85
                    RadialGradient(colors: [glow, glow.opacity(0.35), .clear], center: .center, startRadius: 0, endRadius: radius)
                        .frame(width: radius * 2, height: radius * 2)
                        .position(x: point.x * geo.size.width, y: point.y * geo.size.height)
                        .animation(.easeOut(duration: 0.18), value: point)
                }
                .clipShape(shape)
                // On Liquid Glass, iOS lights the glass from the touch itself.
                .opacity(onGlass ? 0 : light)
                .allowsHitTesting(false)
            }
            .onPreferenceChange(GlassBeneathKey.self) { beneath in onGlass = beneath }
            .scaleEffect(swell)
            .onChange(of: pressed && !pageHeld) { _, down in
                if down { pressDown() } else { letGo() }
            }
            .onChange(of: taps) { _, _ in
                // The button fired without the press being seen (a flick in a scroll view): still a bounce.
                if memo.pressSeen { memo.pressSeen = false } else { bounce() }
            }
    }

    private func pressDown() {
        downAt = Date()
        memo.pressSeen = true
        memo.longFired = false
        withAnimation(Moves.touch) { swell = lift }
        withAnimation(.easeOut(duration: 0.12)) { light = 1 }
    }

    private func letGo() {
        if Date().timeIntervalSince(downAt) < 0.06 { bounce() } else { relax() }
    }

    /** A quick tap: toward the swell and the light, then back with the bounce. */
    private func bounce() {
        withAnimation(.easeOut(duration: 0.07)) {
            swell = lift
            light = 0.8
        } completion: {
            relax()
        }
    }

    private func relax() {
        withAnimation(Moves.pop) { swell = 1 }
        withAnimation(.easeOut(duration: 0.48)) { light = 0 }
    }
}

/**
 * A full page the iOS way over the sky of home: large title that shrinks into the bar.
 */
struct LargeTitlePage<Leading: View, Bottom: View, Content: View>: View {
    let title: String
    @ViewBuilder let leading: () -> Leading
    @ViewBuilder let bottom: () -> Bottom
    @ViewBuilder let content: () -> Content

    /** How far the large title has gone into the bar: 0 at the top of the page, 1 after 56 pt of scroll. */
    @State private var collapse: CGFloat = 0

    init(
        title: String,
        @ViewBuilder leading: @escaping () -> Leading,
        @ViewBuilder bottom: @escaping () -> Bottom,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.title = title
        self.leading = leading
        self.bottom = bottom
        self.content = content
    }

    var body: some View {
        ZStack(alignment: .top) {
            SpaceBackdrop()
                .ignoresSafeArea()
            // Tablet or car screen: a readable column in the middle rather than rows across the whole width.
            VStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        // The back button beside the large title ("‹ Réglages"), as the author asked.
                        HStack(spacing: 12) {
                            leading()
                            Text(title)
                                .font(.system(size: 34, weight: .bold))
                                .foregroundStyle(Zen.text)
                                .lineLimit(1)
                                .minimumScaleFactor(0.7)
                        }
                        .opacity(Double(1 - collapse))
                        .scaleEffect(1 - 0.12 * collapse, anchor: .leading)
                        .padding(.top, 4)
                        content()
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 20)
                }
                .scrollIndicators(.hidden)
                .onScrollGeometryChange(for: CGFloat.self) { geometry in
                    min(max((geometry.contentOffset.y + geometry.contentInsets.top) / 56, 0), 1)
                } action: { _, k in
                    collapse = k
                }
                // The bar over the page, iOS's way: the rows scroll under it and soften at its edge.
                .scrollEdgeEffectStyle(.soft, for: .top)
                .safeAreaBar(edge: .top) {
                    ZStack {
                        Text(title)
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(Zen.text)
                            .lineLimit(1)
                            .opacity(Double(collapse))
                            .offset(y: (1 - collapse) * 10)
                        // Once the large title has gone into the bar, the back button follows it there.
                        HStack(spacing: 0) {
                            if collapse > 0.5 { leading().transition(.opacity) }
                            Spacer(minLength: 0)
                        }
                        .animation(Moves.fadeIn, value: collapse > 0.5)
                    }
                    .frame(height: 44)
                    .padding(.horizontal, 20)
                }

                bottom()
                    .padding(.horizontal, 20)
            }
            .padding(.vertical, 12)
            .frame(maxWidth: PAGE_MAX_WIDTH, maxHeight: .infinity)
        }
    }
}

extension LargeTitlePage where Leading == EmptyView, Bottom == EmptyView {
    /** A page with neither back button nor pinned bottom. */
    init(title: String, @ViewBuilder content: @escaping () -> Content) {
        self.init(title: title, leading: { EmptyView() }, bottom: { EmptyView() }, content: content)
    }
}

extension LargeTitlePage where Bottom == EmptyView {
    /** A page with a back button and nothing pinned under it. */
    init(title: String, @ViewBuilder leading: @escaping () -> Leading, @ViewBuilder content: @escaping () -> Content) {
        self.init(title: title, leading: leading, bottom: { EmptyView() }, content: content)
    }
}

extension LargeTitlePage where Leading == EmptyView {
    /** A page with something pinned at the bottom (a big button) and no back button. */
    init(title: String, @ViewBuilder bottom: @escaping () -> Bottom, @ViewBuilder content: @escaping () -> Content) {
        self.init(title: title, leading: { EmptyView() }, bottom: bottom, content: content)
    }
}

/**
 * Zenith's logo "Arc" (the app icon's drawing): one thick arc of a gauge open at the bottom, the
 * ink part (white by night, near-black by day) over its first two thirds, a gap, then the red
 * zone. Drawn on the icon's 108-unit canvas, margin included. Home and settings.
 */
struct ZenithLogo: View {
    private static let red = Color(.sRGB, red: 0xFF / 255, green: 0x3B / 255, blue: 0x30 / 255, opacity: 1)
    private static let nearBlack = Color(.sRGB, red: 0x1C / 255, green: 0x1C / 255, blue: 0x1E / 255, opacity: 1)
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let ink = scheme == .dark ? Color.white : ZenithLogo.nearBlack
        Canvas { context, size in
            // The arc's centre sits 3 under the middle: the drawing is top-heavy, so it looks centred.
            let unit = size.width / 108
            let centre = CGPoint(x: 54 * unit, y: 57 * unit)
            let line = StrokeStyle(lineWidth: 7.5 * unit, lineCap: .round)
            // 270° clockwise from the bottom left (135°): the ink to 66 %, the red zone from 82 %.
            var dial = Path()
            dial.addRelativeArc(center: centre, radius: 22 * unit, startAngle: .degrees(135), delta: .degrees(270 * 0.66))
            context.stroke(dial, with: .color(ink), style: line)
            var zone = Path()
            zone.addRelativeArc(center: centre, radius: 22 * unit, startAngle: .degrees(135 + 270 * 0.82), delta: .degrees(270 * 0.18))
            context.stroke(zone, with: .color(ZenithLogo.red), style: line)
        }
    }
}

/** A chevron pointing back (‹), drawn: no symbol font needed. Sized by its frame. */
struct Chevron: View {
    let color: Color

    var body: some View {
        ChevronPath()
            .stroke(color, style: StrokeStyle(lineWidth: 2.4, lineCap: .round, lineJoin: .round))
    }
}

/** The chevron's line, inset by half its width so the round caps stay inside. */
private struct ChevronPath: Shape {
    func path(in rect: CGRect) -> Path {
        let w: CGFloat = 2.4
        var path = Path()
        path.move(to: CGPoint(x: rect.maxX - w / 2, y: rect.minY + w / 2))
        path.addLine(to: CGPoint(x: rect.minX + w / 2, y: rect.midY))
        path.addLine(to: CGPoint(x: rect.maxX - w / 2, y: rect.maxY - w / 2))
        return path
    }
}
