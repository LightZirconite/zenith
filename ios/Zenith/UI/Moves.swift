import SwiftUI
import ZenithCore

/**
 * How everything moves (port of Appear.kt): the springs, the fades and the one way to appear are the
 * core's (core/Moves.kt), the same on Android. A thing arrives by fading in as it grows into place,
 * words and drawings also sharpening out of a light mist; it leaves the same way, quicker. With
 * « Réduire les animations » on, it only fades.
 */
@MainActor
enum Moves {
    /** Under the finger: a switch, a word that turns into another, a small button. */
    static let touch = spring(0)
    /** What changes place or size: a page, a bar, the player, the speed. Never passes its place. */
    static let glide = spring(1)
    /** What arrives: a card, a window, a chip, the alert island. */
    static let arrive = spring(2)
    /** Something small to notice: a check, a heart, a new limit. */
    static let pop = spring(3)
    /** The scenery: the map giving way to the music's video, the light. */
    static let drift = spring(4)

    /** Fading in, fading out. */
    static let fadeIn = tween(fadeInMs)
    static let fadeOut = tween(Int(Bridge.shared.moveFadeOutMs()))

    private static let fadeInMs = Int(Bridge.shared.moveFadeInMs())
    static let appearScale = CGFloat(Bridge.shared.moveAppearScale())
    static let leaveScale = CGFloat(Bridge.shared.moveLeaveScale())
    private static let mistRadius = CGFloat(Bridge.shared.moveMist())
    fileprivate static let mistMin = CGFloat(Bridge.shared.moveMistMin())
    private static let mistMs = Int(Bridge.shared.moveMistMs())

    private static func spring(_ number: Int32) -> Animation {
        .spring(response: Double(Bridge.shared.moveResponse(spring: number)), dampingFraction: Double(Bridge.shared.moveDamping(spring: number)))
    }

    /** When the part number [index] of a screen starts to appear, in seconds. */
    static func turn(_ index: Int) -> Double {
        Double(Bridge.shared.moveTurnMs(index: Int32(index))) / 1_000
    }

    /**
     * A change of screen (Start, Stop) is over by then, in milliseconds. What takes the phone a moment
     * to build or to put away waits for it: done during the movement, it would freeze it.
     */
    nonisolated static let settleMs = Int(Bridge.shared.moveSettleMs())

    // MARK: Transitions

    /** Arrives [delay] seconds later, from [from] of its size; leaves at once, quicker. */
    static func appear(delay: Double = 0, from: CGFloat = appearScale) -> AnyTransition {
        .asymmetric(insertion: arriving(delay: delay, from: from), removal: leaving())
    }

    /**
     * [appear], out of the mist: words and drawings laid straight on the screen. Sharp before they are
     * whole, never blurred again as they leave; never for glass, a video or a page, which a blur dulls
     * and slows down.
     */
    static func mist(delay: Double = 0, from: CGFloat = appearScale) -> AnyTransition {
        .asymmetric(insertion: arriving(delay: delay, from: from).combined(with: clearing(delay: delay)), removal: leaving())
    }

    static func arriving(delay: Double = 0, from: CGFloat = appearScale) -> AnyTransition {
        fade(fadeIn.delay(delay)).combined(with: sized(from, arrive.delay(delay)))
    }

    static func leaving(to: CGFloat = leaveScale) -> AnyTransition {
        fade(fadeOut).combined(with: sized(to, touch))
    }

    /** A word rolls over into the next one: the old goes up, the new comes from below. */
    static let roll = AnyTransition.asymmetric(
        insertion: rise(0.66, touch).combined(with: fade(fadeIn)),
        removal: rise(-0.66, touch).combined(with: fade(fadeOut))
    )

    /** A small mark to notice: a check, a pill. */
    static let mark = AnyTransition.asymmetric(insertion: zoom(0.4, pop).combined(with: fade(fadeIn)), removal: leaving(to: 0.8))

    /** Home's buttons rise back into place; [late]: after the way back, once the Earth has drifted away. */
    static func bottom(late: Bool) -> AnyTransition {
        let wait = late ? 0.55 : turn(2)
        return .asymmetric(
            insertion: arriving(delay: wait).combined(with: rise(0.33, arrive.delay(wait))),
            removal: leaving()
        )
    }

    /** A card over the screen, as wide and as high as it: it rises into place, and sinks back as it fades. */
    static let card = AnyTransition.asymmetric(
        insertion: fade(fadeIn).combined(with: rise(0.1, arrive)),
        removal: fade(fadeOut).combined(with: rise(0.06, glide))
    )

    private static func sized(_ scale: CGFloat, _ animation: Animation) -> AnyTransition {
        UIAccessibility.isReduceMotionEnabled ? .identity : zoom(scale, animation)
    }

    /** The mist lifting: on a short curve of its own, since a spring trails and swings past sharp. */
    private static func clearing(delay: Double) -> AnyTransition {
        guard !UIAccessibility.isReduceMotionEnabled else { return .identity }
        return AnyTransition.modifier(active: Mist(radius: mistRadius), identity: Mist(radius: 0)).animation(tween(mistMs).delay(delay))
    }

    // MARK: The flight and what it needs

    /** FastOutSlowIn, Compose's default tween. */
    nonisolated static func tween(_ ms: Int, delay: Int = 0) -> Animation {
        .timingCurve(0.4, 0, 0.2, 1, duration: Double(ms) / 1_000).delay(Double(delay) / 1_000)
    }

    nonisolated static func linearOutSlowIn(_ ms: Int) -> Animation {
        .timingCurve(0, 0, 0.2, 1, duration: Double(ms) / 1_000)
    }

    nonisolated private static func easeOutBack(_ ms: Int, delay: Int) -> Animation {
        .timingCurve(0.34, 1.56, 0.64, 1, duration: Double(ms) / 1_000).delay(Double(delay) / 1_000)
    }

    nonisolated static let fastOutSlowInCurve = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0.4, y: 0), endControlPoint: UnitPoint(x: 0.2, y: 1))
    nonisolated static let linearOutSlowInCurve = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0, y: 0), endControlPoint: UnitPoint(x: 0.2, y: 1))

    static func fade(_ animation: Animation) -> AnyTransition { AnyTransition.opacity.animation(animation) }

    static func zoom(_ from: CGFloat, _ animation: Animation) -> AnyTransition {
        AnyTransition.scale(scale: from).animation(animation)
    }

    /** Slides in from (out to) [share] of its own height below. */
    static func rise(_ share: CGFloat, _ animation: Animation) -> AnyTransition {
        guard !UIAccessibility.isReduceMotionEnabled else { return .identity }
        return AnyTransition.modifier(active: Rise(share: share), identity: Rise(share: 0)).animation(animation)
    }

    /** Start: home rushes past the viewer as the tunnel forms. */
    static let rushPast = fade(tween(450)).combined(with: zoom(2.4, tween(600)))
    /** The arrival of the flight: the speed lands from the viewer's side. */
    static let landing = fade(fadeIn).combined(with: zoom(1.4, arrive))
    /** The take-off backwards: home comes back from the viewer's side, the way it left, and lands with a little give. */
    static let homecomingIn = fade(tween(300, delay: 450)).combined(with: zoom(2.4, easeOutBack(750, delay: 400)))
    /** A flight cut short: home comes out of the distance as the stars slow down. */
    static let cutShortIn = fade(tween(500, delay: 200)).combined(with: zoom(0.6, drift.delay(0.2)))
}

/** The blur of something arriving; none at all once it no longer shows, or it would still be drawn apart. */
private struct Mist: ViewModifier, Animatable {
    var radius: CGFloat
    var animatableData: CGFloat {
        get { radius }
        set { radius = newValue }
    }

    func body(content: Content) -> some View {
        content.blur(radius: radius > Moves.mistMin ? radius : 0)
    }
}

/** Offsets the content by a share of its own height. */
private struct Rise: ViewModifier, Animatable {
    var share: CGFloat
    var animatableData: CGFloat {
        get { share }
        set { share = newValue }
    }

    func body(content: Content) -> some View {
        let share = self.share
        return content.visualEffect { effect, proxy in
            effect.offset(y: proxy.size.height * share)
        }
    }
}

// MARK: - Pages

/**
 * A finger that slides over a page is no longer pressing what lies under it: from the first points of
 * a slide until just after the finger lifts, no button of the page answers ([tap]). Without it, the
 * row under a swipe back took the lifted finger for a touch and flipped its switch. Main thread.
 */
@MainActor
enum PageSlide {
    private static var sliding = false
    private static var endedAt = Date.distantPast

    /** The buttons stay quiet. */
    static var quiet: Bool { sliding || Date().timeIntervalSince(endedAt) < 0.1 }

    fileprivate static func began() { sliding = true }

    fileprivate static func ended() {
        guard sliding else { return }
        sliding = false
        endedAt = Date()
    }
}

extension EnvironmentValues {
    /** The page is held by a swipe back: what was pressed under the finger lets go. */
    @Entry var pageHeld: Bool = false
}

/**
 * The way back from a pushed page by a swipe to the right, from anywhere on the page as iOS does since
 * version 26: the page stays under the finger ([pull], 0 in place to 1 gone) and comes back if it lets
 * go too early. The first points of the slide decide, once: a scroll stays a scroll, a swipe back
 * neither scrolls nor touches a button ([PageSlide]).
 */
private struct EdgeBack: ViewModifier {
    let enabled: Bool
    let width: CGFloat
    @Binding var pull: CGFloat
    let onBack: () -> Void
    @GestureState private var held = false
    /** What this slide is, once decided: a swipe back, or something else. */
    @State private var back: Bool?

    func body(content: Content) -> some View {
        content
            .scrollDisabled(back == true)
            .environment(\.pageHeld, back == true)
            .simultaneousGesture(
                // Measured on the screen: the page itself moves.
                DragGesture(minimumDistance: 10, coordinateSpace: .global)
                    .updating($held) { _, held, _ in held = true }
                    .onChanged { drag in
                        guard enabled else { return }
                        PageSlide.began()
                        let going = back ?? (drag.translation.width > abs(drag.translation.height) * 1.2)
                        if back == nil { back = going }
                        if going { pull = min(max(drag.translation.width / max(width, 1), 0), 1) }
                    }
                    .onEnded { drag in
                        let going = back == true
                        over()
                        guard enabled && going else { return }
                        if drag.predictedEndTranslation.width > width / 2 {
                            UiSound.play(.close)
                            onBack()
                        } else {
                            letGo()
                        }
                    }
            )
            .onChange(of: held) { _, now in
                // A swipe cut short by the system.
                guard !now, back != nil else { return }
                let going = back == true
                over()
                if going { letGo() }
            }
            .onDisappear { over() }
    }

    private func over() {
        back = nil
        PageSlide.ended()
    }

    private func letGo() {
        withAnimation(Moves.glide) { pull = 0 }
    }
}

/** Under a pushed page: a third to the left and dimmed; [cover] 0 (nothing over it) to 1 (covered). */
private struct Underneath: ViewModifier {
    let cover: CGFloat
    let width: CGFloat

    func body(content: Content) -> some View {
        content
            .offset(x: -width / 3 * cover)
            .overlay(Color.black.opacity(0.35 * Double(cover)).allowsHitTesting(false).ignoresSafeArea())
            .allowsHitTesting(cover == 0)
    }
}

extension View {
    func edgeBack(enabled: Bool = true, width: CGFloat, pull: Binding<CGFloat>, onBack: @escaping () -> Void) -> some View {
        modifier(EdgeBack(enabled: enabled, width: width, pull: pull, onBack: onBack))
    }

    func underneath(_ cover: CGFloat, width: CGFloat) -> some View { modifier(Underneath(cover: cover, width: width)) }

    /**
     * The shadow a pushed page casts on the one under it, left of its edge: out of the screen once in
     * place. A plain gradient: a real shadow of a whole page is drawn again at every image of its move.
     */
    func pageEdge() -> some View {
        overlay {
            GeometryReader { geo in
                LinearGradient(colors: [.clear, .black.opacity(0.28)], startPoint: .leading, endPoint: .trailing)
                    .frame(width: 18, height: geo.size.height)
                    .offset(x: -18)
            }
            .ignoresSafeArea()
            .allowsHitTesting(false)
        }
    }
}

// MARK: - Windows

/**
 * A window over the dimmed home: at the bottom of a phone, in the middle of a tablet. It rises into
 * place by itself; whoever shows it fades the whole away ([Moves.fadeIn]).
 */
struct GlassWindow<Content: View>: View {
    @ViewBuilder let content: () -> Content
    @State private var shown = false

    var body: some View {
        GeometryReader { geo in
            let tablet = min(geo.size.width, geo.size.height) >= TABLET_MIN
            ZStack(alignment: tablet ? .center : .bottom) {
                Color.black.opacity(0.55).ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture {}
                VStack(alignment: .leading, spacing: 0) { content() }
                    .padding(20)
                    .glass(RoundedRectangle(cornerRadius: 28, style: .continuous))
                    .frame(maxWidth: 520)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 12)
                    .scaleEffect(shown || UIAccessibility.isReduceMotionEnabled ? 1 : Moves.appearScale)
                    .offset(y: shown || UIAccessibility.isReduceMotionEnabled ? 0 : 60)
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .onAppear {
            UiSound.play(.open)
            withAnimation(Moves.arrive) { shown = true }
        }
    }
}
