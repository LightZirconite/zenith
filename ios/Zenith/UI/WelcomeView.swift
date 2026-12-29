import CoreMotion
import SwiftUI

/** The pages of the welcome, in the order they come. Between the two ends, one authorization each. */
private enum WelcomePage: Int, CaseIterable, Comparable {
    case hello, container, location, notifications, motion, appleMusic, ready

    static func < (a: WelcomePage, b: WelcomePage) -> Bool { a.rawValue < b.rawValue }

    var symbol: String {
        switch self {
        case .hello, .ready: "checkmark"
        case .container: "shippingbox.fill"
        case .location: "location.fill"
        case .notifications: "bell.fill"
        case .motion: "car.fill"
        case .appleMusic: "music.note"
        }
    }

    /** What it shows of Zenith at work; the first and last pages have a big disc alone. */
    var scene: WelcomeScene.Kind? {
        switch self {
        case .hello, .container, .ready: nil
        case .location: .drive
        case .notifications: .notice
        case .motion: .car
        case .appleMusic: .music
        }
    }

    var tint: Color {
        switch self {
        case .hello, .notifications: WelcomeInk.color(0xFF453A)
        case .container: WelcomeInk.color(0x5E5CE6)
        case .location: WelcomeInk.color(0x0A84FF)
        case .motion: WelcomeInk.color(0x30B0C7)
        case .appleMusic: WelcomeInk.color(0xFF375F)
        case .ready: WelcomeInk.green
        }
    }
}

private enum WelcomeInk {
    static let green = color(0x30D158)

    static func color(_ rgb: UInt32) -> Color {
        Color(.sRGB, red: Double(rgb >> 16 & 255) / 255, green: Double(rgb >> 8 & 255) / 255, blue: Double(rgb & 255) / 255, opacity: 1)
    }
}

/** What a page says and does. */
private struct WelcomeStep {
    let title: String
    let text: String
    /** What to touch on the screen iOS opens next. */
    let hint: String
    let granted: Bool
    /** Advised, not required: "Plus tard" goes on without it. */
    var optional = false
    var action = "Continuer"
}

/**
 * The welcome: it presents Zenith while it asks. One authorization a page, each with a little scene of
 * what it opens ([WelcomeScene]) and its reason in plain words before iOS's own window, a big "Continuer" that asks it, and the next page by itself once it is granted (port of Welcome.kt).
 * All are required but Apple Music, advised; those granted already are never shown. Inside
 * LiveContainer, a page first says what is lost there, and the exact position alone is required. [returning]:
 * something was taken back, its page alone comes, outside a drive.
 */
struct WelcomeView: View {
    let returning: Bool
    let onDone: () -> Void

    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.colorScheme) private var scheme
    @State private var permissions = Permissions.shared
    @State private var settings = SettingsStore.shared
    /** iOS showed a prompt since the last request (the app stopped being active). */
    @State private var promptSeen = false
    @State private var page: WelcomePage
    /** Which way the pages slide. */
    @State private var forward = true
    /** Pages of this welcome: what was granted before it is never shown, what gets granted stays in the count. */
    @State private var known: Set<WelcomePage> = []
    /** Advised pages the driver went past. */
    @State private var passed: Set<WelcomePage> = []
    /** The page seen not granted: granted then, it goes on by itself. */
    @State private var asked: WelcomePage?

    init(returning: Bool, onDone: @escaping () -> Void) {
        self.returning = returning
        self.onDone = onDone
        let first = WelcomePage.allCases.first { Self.wanted($0) && !Self.granted($0) && Self.required($0) }
        _page = State(initialValue: returning ? first ?? .ready : .hello)
    }

    var body: some View {
        let missing = self.missing
        let pages = WelcomePage.allCases.filter { missing.contains($0) || known.contains($0) }
        let shown = step(page)
        let before = page == .ready ? nil : pages.last { $0 < page }
        let tint = shown?.granted == true ? WelcomeInk.green : page.tint
        GeometryReader { geo in
            // A phone lying down: the drawing beside the words.
            let low = geo.size.height < COLUMNS_LOW_HEIGHT && geo.size.width > geo.size.height
            ZStack {
                VStack(spacing: 0) {
                    ZStack {
                        HStack {
                            if before != nil { SettingsBackButton { go(to: before) }.transition(Moves.appear()) }
                            Spacer(minLength: 0)
                        }
                        if pages.count > 1 { WelcomeTrail(pages: pages, page: page, tint: tint) }
                    }
                    .frame(height: 44)
                    .padding(.horizontal, 20)
                    ZStack {
                        WelcomeBody(page: page, step: shown, low: low, returning: returning, startsAlone: Self.wanted(.motion) && !LiveContainer.inside)
                            .id(page)
                            .transition(slide)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipped()
                    WelcomeButtons(
                        label: page == .ready ? "C'est parti" : shown.map { $0.granted ? "Suivant" : $0.action } ?? "Continuer",
                        ready: page == .ready,
                        second: shown.flatMap { $0.optional && !$0.granted ? "Plus tard" : nil },
                        low: low,
                        onSecond: {
                            passed.insert(page)
                            go(to: self.missing.first { $0 > page } ?? .ready)
                        },
                        onTap: {
                            if page == .ready {
                                onDone()
                            } else if let shown, !shown.granted {
                                ask(page)
                            } else {
                                next()
                            }
                        }
                    )
                }
                .padding(.vertical, 12)
                .frame(maxWidth: low ? COLUMNS_MIN_WIDTH : 520, maxHeight: .infinity)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .background {
            GeometryReader { geo in
                ZStack {
                    SpaceBackdrop()
                    RadialGradient(
                        colors: [tint.opacity(scheme == .dark ? 0.3 : 0.2), tint.opacity(0)],
                        center: UnitPoint(x: 0.5, y: 0.28),
                        startRadius: 0,
                        endRadius: max(geo.size.width, geo.size.height) * 0.62
                    )
                    .animation(Moves.drift, value: tint)
                }
            }
            .ignoresSafeArea()
        }
        .onChange(of: missing, initial: true) { _, now in
            known.formUnion(now)
            // Taken back meanwhile, or found missing on the last page: asked before leaving.
            if page == .ready && !now.isEmpty { next() }
        }
        .task(id: WelcomeMoment(page: page, granted: shown?.granted)) {
            guard let shown else { return }
            if !shown.granted {
                asked = page
            } else if asked == page {
                // Granted while its page is on screen: the check pops, then the next page comes by itself.
                UiSound.play(.success)
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                if !Task.isCancelled { next() }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { permissions.refresh() } else { promptSeen = true }
        }
    }

    private var slide: AnyTransition {
        .asymmetric(
            insertion: .move(edge: forward ? .trailing : .leading).combined(with: .opacity),
            removal: .move(edge: forward ? .leading : .trailing).combined(with: .opacity)
        )
    }

    // MARK: - The way

    private var missing: [WelcomePage] {
        WelcomePage.allCases.filter { p in
            guard let s = step(p) else { return false }
            return !s.granted && !(s.optional && passed.contains(p))
        }
    }

    private func next() { go(to: missing.first ?? .ready) }

    private func go(to target: WelcomePage?) {
        guard let target, target != page else { return }
        forward = target > page
        // Once the page on screen knows which way it leaves.
        DispatchQueue.main.async { withAnimation(Moves.glide) { page = target } }
    }

    /** Does this page exist here? The motion start counts only when wanted, and possible on this device. */
    private static func wanted(_ page: WelcomePage) -> Bool {
        switch page {
        case .hello, .ready: false
        case .container: LiveContainer.inside
        case .motion: SettingsStore.shared.motionWanted && CMMotionActivityManager.isActivityAvailable()
        default: true
        }
    }

    /** Zenith does not go on without it; missing alone, anything else never brings the welcome back. */
    private static func required(_ page: WelcomePage) -> Bool {
        switch page {
        case .hello, .container, .appleMusic, .ready: false
        case .location: true
        case .notifications, .motion: !LiveContainer.inside
        }
    }

    private static func granted(_ page: WelcomePage) -> Bool {
        let p = Permissions.shared
        switch page {
        case .hello, .ready: return true
        case .container: return SettingsStore.shared.containerTold
        case .location: return p.location == .always && p.servicesOn && p.precise
        case .notifications: return p.notifications
        case .motion: return p.motion
        case .appleMusic: return p.appleMusic
        }
    }

    private func ask(_ page: WelcomePage) {
        promptSeen = false
        switch page {
        case .hello, .ready:
            break
        case .container:
            settings.containerTold = true
        case .location:
            // Location Services off, or an approximate position: only the iOS settings can change them.
            if !permissions.servicesOn || !permissions.precise { return permissions.openSettings() }
            let upgrading = permissions.location == .whenInUse
            permissions.requestLocation()
            guard upgrading else { return }
            // iOS offers "Toujours" only once: when no prompt came, its settings page instead.
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) {
                if !promptSeen && permissions.location == .whenInUse { permissions.openSettings() }
            }
        case .notifications:
            permissions.requestNotifications()
        case .motion:
            permissions.requestMotion()
        case .appleMusic:
            permissions.requestAppleMusic()
        }
    }

    // MARK: - The words

    private func step(_ page: WelcomePage) -> WelcomeStep? {
        guard Self.wanted(page), !returning || Self.required(page) else { return nil }
        let inside = LiveContainer.inside
        let granted = Self.granted(page) || (returning && page == .location && permissions.locationEnough)
        switch page {
        case .hello, .ready:
            return nil
        case .container:
            return WelcomeStep(
                title: "Tu es dans LiveContainer",
                text: "Radars, voix, limites et carte fonctionnent. Il manque l'activité en direct, Siri et le démarrage quand Zenith est " +
                    "fermé ; ta musique et la petite fenêtre ne sont pas garanties. Pour tout avoir, installe Zenith avec BariStore.",
                hint: "Dans LiveContainer : appui long sur Zenith › Settings › active « Fix Local Notification »",
                granted: granted, action: "J'ai compris"
            )
        case .location:
            // iOS calls the app refused when the whole Location Services switch is off.
            if !permissions.servicesOn {
                return WelcomeStep(
                    title: "La localisation est éteinte",
                    text: "Le service de localisation de l'iPhone est coupé : aucune position, donc aucune alerte.",
                    hint: "Réglages › Confidentialité et sécurité › Service de localisation : allume-le, puis reviens ici",
                    granted: granted, action: "Ouvrir les réglages"
                )
            }
            if !permissions.precise {
                return WelcomeStep(
                    title: "Position exacte",
                    text: "iOS ne donne qu'une position approximative, à plusieurs kilomètres près : impossible de reconnaître ta route et ses radars.",
                    hint: "Position › active « Position exacte », puis reviens ici",
                    granted: granted, action: "Ouvrir les réglages"
                )
            }
            switch permissions.location {
            case .denied:
                return WelcomeStep(
                    title: "Ta position",
                    text: "Elle est refusée pour l'instant : sans elle, aucune vitesse et aucune alerte.",
                    hint: "Position : choisis « Toujours » et garde « Position exacte », puis reviens ici",
                    granted: granted, action: "Ouvrir les réglages"
                )
            case .whenInUse:
                return WelcomeStep(
                    title: "Encore « Toujours »",
                    text: inside
                        ? "Zenith peut alors démarrer seul quand tu roules, tant qu'il reste ouvert en arrière-plan. Le choix vaut pour toutes les applis de LiveContainer."
                        : "Zenith peut alors démarrer seul quand tu roules, même fermé, et garder ses alertes écran éteint.",
                    hint: "Choisis « Toujours ». Si les réglages s'ouvrent : Position › Toujours, puis reviens ici",
                    granted: granted, optional: inside
                )
            case .notAsked, .always:
                return WelcomeStep(
                    title: "Ta position",
                    text: "Pour mesurer ta vitesse et trouver les radars de ta route. Tes trajets restent dans l'iPhone.",
                    hint: "Garde « Exacte : oui » et touche « Autoriser lorsque l'app est active »",
                    granted: granted
                )
            }
        case .notifications:
            let refused = permissions.notificationsAsked && !granted
            return WelcomeStep(
                title: inside ? "Les radars en notification" : "Prévenu quand il démarre",
                text: inside
                    ? "Le radar annoncé s'affiche par-dessus Waze et sur l'écran verrouillé, à la place de l'activité en direct."
                    : "Quand Zenith démarre seul en voiture, une notification te le dit : une touche ouvre la petite fenêtre.",
                hint: refused ? "Notifications › Autoriser les notifications, puis reviens ici"
                    : inside ? "Rien ne s'affiche ? Active « Fix Local Notification » dans LiveContainer, puis rouvre Zenith"
                    : "Touche « Autoriser »",
                granted: granted, optional: inside, action: refused ? "Ouvrir les réglages" : "Continuer"
            )
        case .motion:
            let refused = permissions.motionAsked && !granted
            return WelcomeStep(
                title: "Il démarre tout seul",
                text: inside
                    ? "Dès que tu roules en voiture, Zenith se lance, tant qu'il reste ouvert en arrière-plan. iOS appelle cela « Mouvements et forme »."
                    : "Dès que tu roules en voiture, Zenith se lance, même fermé, presque sans batterie. iOS appelle cela « Mouvements et forme ».",
                hint: refused ? "Active « Mouvements et forme », puis reviens ici" : "Touche « Autoriser »",
                granted: granted, optional: inside, action: refused ? "Ouvrir les réglages" : "Continuer"
            )
        case .appleMusic:
            let refused = permissions.appleMusicAsked && !granted
            return WelcomeStep(
                title: "Ta musique",
                text: "Le titre d'Apple Music, sa pochette et ses commandes pendant la conduite, sans compte. \(inside ? "Pas garanti dans LiveContainer, ça vaut l'essai" : "Conseillé"). Spotify se connecte juste après, sur l'accueil.",
                hint: refused ? "Active « Médias et Apple Music », puis reviens ici" : "Touche « Autoriser »",
                granted: granted, optional: true, action: refused ? "Ouvrir les réglages" : "Continuer"
            )
        }
    }
}

private struct WelcomeMoment: Equatable {
    let page: WelcomePage
    let granted: Bool?
}

/** Where the driver stands: a dash of light per page, the current one longer. */
private struct WelcomeTrail: View {
    let pages: [WelcomePage]
    let page: WelcomePage
    let tint: Color

    var body: some View {
        HStack(spacing: 6) {
            ForEach(pages, id: \.self) { p in
                Capsule()
                    .fill(p == page ? tint : Zen.text.opacity(p < page ? 0.55 : 0.18))
                    .frame(width: p == page ? 26 : 7, height: 7)
            }
        }
        .animation(Moves.glide, value: page)
        .accessibilityHidden(true)
    }
}

private struct WelcomeBody: View {
    let page: WelcomePage
    let step: WelcomeStep?
    let low: Bool
    let returning: Bool
    let startsAlone: Bool

    var body: some View {
        GeometryReader { geo in
            if low {
                HStack(spacing: 0) {
                    WelcomeEmblem(page: page, granted: step?.granted == true, scale: 0.82).frame(width: WELCOME_LOW_SIDE)
                    ScrollView {
                        words(.leading).frame(maxWidth: .infinity, minHeight: geo.size.height, alignment: .leading)
                    }
                    .scrollIndicators(.hidden)
                    .scrollBounceBehavior(.basedOnSize)
                }
                .padding(.horizontal, 28)
            } else {
                let tight = geo.size.height < 540
                ScrollView {
                    VStack(spacing: 0) {
                        WelcomeEmblem(page: page, granted: step?.granted == true, scale: tight ? 0.8 : 1.1)
                            .padding(.bottom, tight ? 8 : 28)
                        words(.center)
                    }
                    // The eye rests a little above the middle.
                    .padding(.bottom, tight ? 0 : 24)
                    .frame(maxWidth: .infinity, minHeight: geo.size.height)
                    .padding(.horizontal, 28)
                }
                .scrollIndicators(.hidden)
                .scrollBounceBehavior(.basedOnSize)
            }
        }
    }

    private func words(_ side: HorizontalAlignment) -> some View {
        let align: TextAlignment = side == .center ? .center : .leading
        return VStack(alignment: side, spacing: 0) {
            if returning && step != nil {
                Text("Il manque une autorisation")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(Zen.dim)
                    .padding(.bottom, 6)
            }
            Text(page == .hello ? "Bienvenue" : page == .ready ? "Tout est prêt" : step?.title ?? "")
                .font(.system(size: low ? 28 : 32, weight: .bold))
                .foregroundStyle(Zen.text)
                .multilineTextAlignment(align)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.bottom, low ? 8 : 12)
            if page == .hello {
                VStack(alignment: .leading, spacing: low ? 8 : 16) {
                    WelcomePromise(symbol: "waveform", tint: WelcomeInk.color(0xFF453A), text: "Prévenu à temps, même écran éteint ou derrière Waze")
                    WelcomePromise(symbol: "location.fill", tint: WelcomeInk.color(0x0A84FF), text: "Seulement les radars de la route que tu suis")
                    WelcomePromise(symbol: "checkmark", tint: WelcomeInk.green, text: "Gratuit, sans pub, sans compte : tes trajets restent ici")
                }
                .padding(.top, low ? 0 : 10)
            } else {
                Text(page == .ready ? farewell : step?.text ?? "")
                    .font(.system(size: 17))
                    .lineSpacing(3)
                    .foregroundStyle(Zen.secondary)
                    .multilineTextAlignment(align)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let step {
                WelcomeHint(text: step.hint, done: step.granted, tint: page.tint).padding(.top, low ? 14 : 20)
            }
        }
    }

    private var farewell: String {
        startsAlone
            ? "Prends la route : Zenith démarre seul dès que tu roules. Ou touche Démarrer avant de partir."
            : "Touche Démarrer avant de partir, puis ouvre Waze ou Plans : Zenith reste là."
    }
}

private struct WelcomePromise: View {
    let symbol: String
    let tint: Color
    let text: String

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: symbol)
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(tint)
                .frame(width: 38, height: 38)
                .background(tint.opacity(0.18), in: Circle())
            Text(text)
                .font(.system(size: 16))
                .foregroundStyle(Zen.text)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/** What to touch on iOS's own window, said just before it opens; done, it fades back. */
private struct WelcomeHint: View {
    let text: String
    let done: Bool
    let tint: Color

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "hand.tap").font(.system(size: 17, weight: .medium)).foregroundStyle(tint)
            Text(text)
                .font(.system(size: 15))
                .foregroundStyle(Zen.text.opacity(0.9))
                .fixedSize(horizontal: false, vertical: true)
        }
        .opacity(done ? 0.4 : 1)
        .animation(Moves.fadeIn, value: done)
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .glass(RoundedRectangle(cornerRadius: 18, style: .continuous), color: Zen.group)
    }
}

/** On a phone lying down, the side kept for the drawing. */
private let WELCOME_LOW_SIDE: CGFloat = 250

/**
 * The drawing of a page, [scale] times its size: what the authorization opens ([WelcomeScene]) and, at
 * its foot, the step's icon on a disc of light with rings going out of it. Granted, the disc turns
 * green, the check pops and one brighter ring runs out. The first and last pages: a big disc alone.
 */
private struct WelcomeEmblem: View {
    let page: WelcomePage
    let granted: Bool
    let scale: CGFloat

    private static let disc: CGFloat = 52

    var body: some View {
        ZStack {
            if let scene = page.scene {
                ZStack(alignment: .bottom) {
                    WelcomeScene(kind: scene, tint: page.tint).padding(.bottom, Self.disc / 2)
                    WelcomeDisc(page: page, granted: granted, size: Self.disc).frame(width: Self.disc, height: Self.disc)
                }
            } else {
                WelcomeDisc(page: page, granted: granted, size: 118)
            }
        }
        .frame(width: WelcomeScene.width, height: 192)
        .scaleEffect(scale)
        .frame(width: WelcomeScene.width * scale, height: 192 * scale)
        .accessibilityHidden(true)
    }
}

private struct WelcomeDisc: View {
    let page: WelcomePage
    let granted: Bool
    let size: CGFloat

    @Environment(\.accessibilityReduceMotion) private var still
    @State private var burst: CGFloat = 1

    var body: some View {
        let done = granted || page == .ready
        let color = done ? WelcomeInk.green : page.tint
        ZStack {
            TimelineView(.animation(paused: still)) { time in
                let turn = still ? 0.4 : time.date.timeIntervalSinceReferenceDate / 3.6
                Canvas { context, area in
                    let centre = CGPoint(x: area.width / 2, y: area.height / 2)
                    for i in 0..<3 {
                        let k = (turn + Double(i) / 3).truncatingRemainder(dividingBy: 1)
                        // In and out softly: a ring is never seen starting or stopping.
                        let light = 0.42 * min(k / 0.15, 1) * (1 - k) * (1 - k)
                        let r = size / 2 * (1 + 0.75 * k)
                        let ring = Path(ellipseIn: CGRect(x: centre.x - r, y: centre.y - r, width: 2 * r, height: 2 * r))
                        context.stroke(ring, with: .color(color.opacity(light)), lineWidth: 1.5)
                    }
                }
            }
            .frame(width: size * 1.8, height: size * 1.8)
            Circle()
                .stroke(color.opacity(0.7 * (1 - burst)), lineWidth: 3)
                .frame(width: size, height: size)
                .scaleEffect(1 + 0.9 * burst)
            if page == .hello {
                ZenithLogo().frame(width: size * 1.5, height: size * 1.5)
            } else {
                ZStack {
                    Circle().fill(color)
                    // Light catching the top of the disc.
                    Circle().fill(LinearGradient(colors: [.white.opacity(0.42), .clear], startPoint: .top, endPoint: .center))
                    Image(systemName: done ? "checkmark" : page.symbol)
                        .font(.system(size: size * 0.36, weight: .semibold))
                        .foregroundStyle(.white)
                        .id(done)
                        .transition(Moves.mark)
                }
                .frame(width: size, height: size)
                .animation(Moves.pop, value: done)
            }
        }
        .onChange(of: granted) { _, now in
            guard now else { return }
            burst = 0
            DispatchQueue.main.async { withAnimation(Moves.linearOutSlowIn(800)) { burst = 1 } }
        }
    }
}

/** The big button and, under it (beside it on a phone lying down), a quieter one; its place is kept so nothing moves. */
private struct WelcomeButtons: View {
    let label: String
    let ready: Bool
    let second: String?
    let low: Bool
    let onSecond: () -> Void
    let onTap: () -> Void

    var body: some View {
        Group {
            if low {
                HStack(spacing: 12) {
                    Color.clear.frame(width: WELCOME_LOW_SIDE - 12, height: 1)
                    WelcomeGoButton(label: label, ready: ready, action: onTap)
                    if second != nil { quiet }
                }
                .padding(.horizontal, 28)
            } else {
                VStack(spacing: 0) {
                    WelcomeGoButton(label: label, ready: ready, action: onTap)
                    quiet.frame(height: 48)
                }
                .padding(.horizontal, 20)
            }
        }
        .animation(Moves.fadeIn, value: second)
    }

    private var quiet: some View {
        ZStack {
            if let second {
                Text(second)
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(Zen.dim)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .tap(shape: RoundedRectangle(cornerRadius: 14, style: .continuous), sound: .tap, lift: 1.04, action: onSecond)
                    .transition(.opacity)
            }
        }
    }
}

/** The one button; on the last page a ring of light breathes out of it. */
private struct WelcomeGoButton: View {
    let label: String
    let ready: Bool
    let action: () -> Void

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)
        ZStack {
            Text(label)
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(Zen.onProminent)
                .lineLimit(1)
                .id(label)
                .transition(Moves.roll)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 18)
        .glass(shape, color: Zen.prominent)
        .animation(Moves.touch, value: label)
        .background {
            if ready {
                TimelineView(.animation) { context in
                    let pulse = Self.pulse(at: context.date)
                    let grow = 8 * pulse
                    RoundedRectangle(cornerRadius: 20 + grow, style: .continuous)
                        .stroke(WelcomeInk.green.opacity(0.35 * (1 - pulse)), lineWidth: 2)
                        .padding(-grow)
                }
                .transition(.opacity)
            }
        }
        .tap(shape: shape, sound: ready ? .success : .tap, lift: 1.04, glow: PressShade, action: action)
    }

    /** 0 to 1 and back over 2.8 s, eased at both ends. */
    private static func pulse(at date: Date) -> CGFloat {
        let cycle = (date.timeIntervalSinceReferenceDate / 1.4).truncatingRemainder(dividingBy: 2)
        let x = cycle < 1 ? cycle : 2 - cycle
        return CGFloat(x * x * (3 - 2 * x))
    }
}
