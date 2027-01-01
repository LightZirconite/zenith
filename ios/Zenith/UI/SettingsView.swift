import CoreMotion
import SwiftUI
import ZenithCore

/** The colors of the grouped lists, iOS's own, light or dark with the app ([Zen]). */
private enum SettingsPalette {
    /** Grouped lists the iOS way: glass a little see-through, the sky of home faint behind. */
    static let group = Zen.group
    static let hairline = Zen.hairline
    static let accent = Zen.accent
    static let green = Color(.sRGB, red: 0x30 / 255, green: 0xD1 / 255, blue: 0x58 / 255, opacity: 1)
    static let dim = Zen.dim
    /** iOS's secondary label: footers, row texts and the status card. */
    static let label = Zen.secondary
}

/** The pages of the settings, as the categories of iOS's Settings app; one with a [parent] opens from it. */
private enum SettingsPage: String, CaseIterable {
    case appearance, sound, announced, limits, screen, music, car, smallWindow, application
    /** The driving-test practice, a little hidden: at the bottom of « Application ». */
    case practice
    /** What is drawn on this iPhone and what the last drive cost it. */
    case report
    /** How much is drawn. */
    case fluidity
    /** The car's own automation, step by step. */
    case carShortcut

    var title: String {
        switch self {
        case .appearance: "Apparence"
        case .sound: "Son et voix"
        case .announced: "Ce qui est annoncé"
        case .limits: "Limites de vitesse"
        case .screen: "Écran"
        case .music: "Musique"
        case .car: "En voiture"
        case .smallWindow: "Petite fenêtre"
        case .application: "Application"
        case .practice: "Entraînement au permis"
        case .report: Bridge.shared.fluidReportTitle()
        case .fluidity: Bridge.shared.fluidityTitle()
        case .carShortcut: "Démarrer avec ta voiture"
        }
    }

    /** The page it opens from (nil: the menu). */
    var parent: SettingsPage? {
        switch self {
        case .practice, .report: .application
        case .fluidity: .screen
        case .carShortcut: .car
        default: nil
        }
    }
}

/**
 * The few choices Zenith offers, the iOS Settings way (port of SettingsScreen.kt): a menu of
 * categories, each opening its own page pushed from the right (back by the button or a swipe to
 * the right, the page under the finger); on a wide screen, the menu and the page side by side.
 * Everything else is automatic. A change applies at once ([SettingsStore]).
 */
struct SettingsView: View {
    /** How far the finger holds the settings away from home, 0 to 1 ([edgeBack]). */
    @Binding var pull: CGFloat
    let onBack: () -> Void

    @State private var settings = SettingsStore.shared
    @State private var permissions = Permissions.shared
    @State private var updater = Updater.shared
    @State private var spotify = SpotifyAuth.shared
    @State private var model = DriveModel.shared
    @State private var trip: URL?
    /** Zenith's voice heard from here, outside a drive. */
    @State private var trial: AlertSounds?
    @State private var page: SettingsPage?
    /** Inside LiveContainer: the address for the car's automation is on the clipboard. */
    @State private var carLinkCopied = false
    /** The same for the open page over the one beneath. */
    @State private var pagePull: CGFloat = 0
    @AppStorage(Appearance.key) private var appearance = Appearance.system.rawValue

    init(pull: Binding<CGFloat>, onBack: @escaping () -> Void) {
        _pull = pull
        self.onBack = onBack
    }

    var body: some View {
        GeometryReader { geo in
            if geo.size.width + geo.safeAreaInsets.leading + geo.safeAreaInsets.trailing >= COLUMNS_MIN_WIDTH {
                // Wide screen: the menu and the chosen page side by side.
                columns(page ?? SettingsPage.allCases[0], low: geo.size.height < COLUMNS_LOW_HEIGHT)
                    .edgeBack(width: geo.size.width, pull: $pull, onBack: onBack)
            } else {
                stack(width: geo.size.width)
            }
        }
        // Rows coming and going (a permission granted, an account connected): the groups resize on a spring.
        .animation(Moves.glide, value: layout)
        .onAppear { trip = TripRecorder.latestTrip() }
    }

    /** The menu, and the page pushed over it. */
    private func stack(width: CGFloat) -> some View {
        ZStack {
            menu
                .edgeBack(enabled: page == nil, width: width, pull: $pull, onBack: onBack)
                .underneath(page == nil ? 0 : page?.parent == nil ? 1 - pagePull : 1, width: width)
            // The page, over the one it opened from (itself pushed back like the menu).
            ForEach(chain, id: \.self) { shown in
                let top = shown == page
                LargeTitlePage(title: shown.title, leading: { SettingsBackButton(action: closePage) }) {
                    pageBody(shown)
                }
                .edgeBack(enabled: top, width: width, pull: $pagePull, onBack: closePage)
                .underneath(top ? 0 : 1 - pagePull, width: width)
                .pageEdge()
                .offset(x: top ? width * pagePull : 0)
                .transition(.move(edge: .trailing))
                .zIndex(shown.parent == nil ? 1 : 2)
            }
        }
    }

    /** The open page and the one it opened from, deepest last. */
    private var chain: [SettingsPage] {
        guard let page else { return [] }
        return [page.parent, page].compactMap { $0 }
    }

    /**
     * The settings on a wide screen (iPad, iPhone lying down): the menu on the left with the
     * [selected] row lit, then that row's page. A plain background, bigger words, and both titles on
     * one line, which stay while the rest scrolls. [low]: a phone lying down.
     */
    private func columns(_ selected: SettingsPage, low: Bool) -> some View {
        ZStack {
            Zen.background.ignoresSafeArea()
            HStack(spacing: 0) {
                SettingsColumn(title: "Réglages", low: low, onBack: onBack) {
                    // A page opened from another lights that one.
                    menuGroups(selected: selected.parent ?? selected)
                }
                .padding(.leading, 16)
                .padding(.trailing, 8)
                .frame(width: low ? COLUMNS_MENU_LOW_WIDTH : COLUMNS_MENU_WIDTH)
                // Both pages share the place while one gives way to the other.
                ZStack {
                    SettingsColumn(title: selected.title, low: low, onBack: selected.parent.map { parent in { select(parent) } }) {
                        pageBody(selected)
                            .padding(.bottom, 24)
                    }
                    .environment(\.settingsRowText, 15)
                    .padding(.leading, low ? 12 : 24)
                    .padding(.trailing, low ? 20 : 40)
                    .transition(Moves.appear(from: 0.985))
                    .id(selected)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
    }

    private func open(_ target: SettingsPage) {
        withAnimation(Moves.glide) { page = target }
    }

    /** Beside the menu, the page changes in place. */
    private func select(_ target: SettingsPage) {
        withAnimation(Moves.fadeOut) { page = target }
    }

    /** Back to the page it opened from, or the menu (the back button has its own sound). */
    private func closePage() {
        withAnimation(Moves.glide) {
            page = page?.parent
            pagePull = 0
        }
    }

    /** The menu as a page of its own: Zenith at a glance, then the categories. */
    private var menu: some View {
        LargeTitlePage(title: "Réglages", leading: { SettingsBackButton(action: onBack) }) {
            status
            menuGroups(selected: nil)
        }
    }

    /**
     * The categories, in three groups as iOS's Settings, each saying where it stands in gray.
     * [selected]: the row whose page stands beside the menu (wide screen).
     */
    @ViewBuilder
    private func menuGroups(selected: SettingsPage?) -> some View {
        let pick: (SettingsPage) -> Void = selected == nil ? open : select
        SettingsGroup(nil) {
            MenuRow(page: .appearance, value: (Appearance(rawValue: appearance) ?? .system).label, icon: .appearance, selected: selected, open: pick)
            SettingsSeparator()
            MenuRow(page: .sound, value: settings.voice ? "Voix" : "Bips seuls", icon: .voice, selected: selected, open: pick)
            SettingsSeparator()
            MenuRow(page: .announced, value: told == 9 ? "Tout" : "Radars + \(told)", icon: .announced, selected: selected, open: pick)
            SettingsSeparator()
            MenuRow(page: .limits, value: settings.probationary ? "Jeune permis" : nil, icon: .limits, selected: selected, open: pick)
        }
        SettingsGroup(nil) {
            MenuRow(page: .screen, value: nil, icon: .screen, selected: selected, open: pick)
            SettingsSeparator()
            MenuRow(page: .music, value: musicValue, icon: .music, selected: selected, open: pick)
            SettingsSeparator()
            MenuRow(page: .car, value: settings.autoStart ? "Automatique" : "À la main", icon: .moving, selected: selected, open: pick)
            SettingsSeparator()
            MenuRow(page: .smallWindow, value: settings.autoPip ? "Automatique" : "À la main", icon: .pip, selected: selected, open: pick)
        }
        SettingsGroup(nil) {
            MenuRow(page: .application, value: applicationValue, icon: .updates, selected: selected, open: pick)
        }
        footer
    }

    @ViewBuilder
    private func pageBody(_ page: SettingsPage) -> some View {
        switch page {
        case .appearance: appearanceRows
        case .sound: alerts
        case .announced: announced
        case .limits: limits
        case .screen: display
        case .music: music
        case .car: car
        case .smallWindow: smallWindow
        case .application: application
        case .practice: practiceRows
        case .report: reportRows
        case .fluidity: fluidityRows
        case .carShortcut: carShortcut
        }
    }

    /** How many optional alerts are enabled. */
    private var told: Int {
        [
            settings.speeding, settings.brake, settings.dangerBeeps, settings.passResult, settings.zones, settings.hazards,
            settings.possibleRadars, settings.patrols, settings.sayGps,
        ].filter { $0 }.count
    }

    private var musicValue: String? {
        if spotify.connected { return "Spotify" }
        if permissions.appleMusic { return "Apple Music" }
        return nil
    }

    private var applicationValue: String? {
        switch updater.state {
        case .upToDate: return "À jour"
        case .available: return "Mise à jour"
        default: return updater.currentVersion
        }
    }

    /** Light, dark, or automatic: a list with a check on the choice, as in iOS. */
    private var appearanceRows: some View {
        SettingsGroup(
            nil,
            footer: "En mode automatique, Zenith suit le soleil pendant la conduite. Sans position récente, le thème clair va de 8 h à 18 h en hiver et de 7 h à 21 h en été. Le décollage et l’île d’alerte restent sombres."
        ) {
            ForEach(Array(Appearance.allCases.enumerated()), id: \.element) { i, choice in
                if i > 0 { SettingsSeparator() }
                HStack(spacing: 12) {
                    SettingsIconView(icon: choice == .system ? .appearance : choice == .light ? .sun : .moon)
                    RowWords(title: choice.label, text: Self.appearanceText(choice))
                    if appearance == choice.rawValue {
                        Image(systemName: "checkmark")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(SettingsPalette.accent)
                            .transition(Moves.mark)
                    }
                }
                .padding(.leading, 14)
                .padding(.trailing, 18)
                .padding(.vertical, 11)
                .frame(minHeight: 52)
                .tap(sound: .tap, lift: 1) {
                    withAnimation(Moves.glide) { appearance = choice.rawValue }
                }
                .accessibilityAddTraits(appearance == choice.rawValue ? .isSelected : [])
            }
        }
        .padding(.top, 8)
    }

    private static func appearanceText(_ choice: Appearance) -> String {
        switch choice {
        case .system: "Le thème change avec la lumière du jour."
        case .light: "Fond clair, carte claire, de jour comme de nuit"
        case .dark: "Fond noir, carte sombre, de jour comme de nuit"
        }
    }

    // MARK: - Groups

    /** Zenith at a glance: the radars in memory, how fresh, and whether this version is the latest. */
    private var status: some View {
        HStack(spacing: 14) {
            // The icon's drawing leaves a margin for the masks: drawn larger so the arc fills its place.
            ZenithLogo()
                .frame(width: 72, height: 72)
                .frame(width: 46, height: 46)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: "Zenith")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(Zen.text)
                Text(verbatim: baseText)
                    .font(.system(size: 13))
                    .foregroundStyle(SettingsPalette.label)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let pill = updatePill {
                Text(verbatim: pill.text)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(pill.color)
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Capsule().fill(pill.color.opacity(0.14)))
                    .transition(Moves.mark)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .glass(RoundedRectangle(cornerRadius: 22, style: .continuous), color: Zen.group)
        .padding(.top, 18)
        .animation(Moves.arrive, value: updatePill?.text)
    }

    /** What is said besides the radars: each can be turned off, for those who want the radars only. */
    @ViewBuilder
    private var announced: some View {
        SettingsGroup("Ta vitesse", footer: settings.earlySpeeding ? "Zenith te prévient dès 3 km/h au-dessus de la limite." :
            "Le seuil d’alerte tient compte d’une marge estimée. Il est de 56 km/h pour 50, de 96 pour 90 et de 138 pour 130.") {
            SettingsToggleRow(icon: .speeding, title: "Excès de vitesse", text: "« Limite 80 » quand tu roules trop vite", on: settings.speeding) { settings.speeding = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .announced,
                title: "Alerte « Ralentis »",
                text: "Si ta vitesse atteint le seuil d’alerte près d’un radar, Zenith peut dire « Ralentis ». Couper ce signal et sa voix ne change ni les bips ni l’annonce du radar.",
                on: settings.brake
            ) { settings.brake = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .danger,
                title: "Bips de danger",
                text: "De plus en plus rapides si tu arrives trop vite sur un radar",
                on: settings.dangerBeeps
            ) { settings.dangerBeeps = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .passResult,
                title: "Résultat au passage",
                text: "Deux notes quand tu passes le radar, « Flash probable » si tu étais trop vite et ta moyenne en fin de tronçon",
                on: settings.passResult
            ) { settings.passResult = $0 }
        }
        SettingsGroup(
            "Sur la route",
            footer: "Les radars sont toujours annoncés. Voitures radar : Zenith connaît les routes et les heures où elles ont roulé " +
                "le plus souvent (mesures de l'État), pas l'endroit où elles sont aujourd'hui."
        ) {
            SettingsToggleRow(icon: .hazards, title: "Dangers de la route", text: "Passages à niveau, virages dangereux, sorties d'école", on: settings.hazards) { settings.hazards = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .zones,
                title: "Itinéraires de contrôle",
                text: "Routes où un radar est déplacé d'une cabine à l'autre",
                on: settings.zones
            ) { settings.zones = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .possibleRadars,
                title: "Radars autonomes possibles",
                text: "Endroits où l'on en pose parfois. Désactivé : ils quittent aussi la carte",
                on: settings.possibleRadars
            ) { settings.possibleRadars = $0 }
            SettingsSeparator()
            SettingsToggleRow(icon: .patrols, title: "Voitures radar", text: "Routes où elles passent souvent à cette heure-ci", on: settings.patrols) { settings.patrols = $0 }
        }
        SettingsGroup("Signal") {
            SettingsToggleRow(icon: .gpsLost, title: "GPS perdu", text: "Prévenu quand plus aucune alerte n'est possible", on: settings.sayGps) { settings.sayGps = $0 }
        }
    }

    @ViewBuilder
    private var alerts: some View {
        SettingsGroup("Voix") {
            SettingsToggleRow(
                icon: .voice,
                title: "Annonces vocales",
                text: "La voix accompagne les bips. Même sans la voix, l’écran explique les alertes.",
                on: settings.voice
            ) { settings.voice = $0 }
            if settings.voice {
                SettingsSeparator()
                voiceRow
            }
        }
        SettingsGroup("Volume", footer: "Le son suit la voiture : plus discret en ville, plus fort quand tu roules vite.") {
            SettingsToggleRow(
                icon: .volume,
                title: "Monter le volume au départ",
                text: "À 60 % s'il est plus bas, puis remis comme avant à l'arrêt",
                on: settings.raiseVolume
            ) { settings.raiseVolume = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .pause,
                title: "Musique en pause pendant les alertes",
                text: "Elle reprend toute seule. Désactivé : elle baisse seulement",
                on: settings.pauseMusic
            ) { settings.pauseMusic = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .music,
                title: "Baisser la musique à l’approche",
                text: "Aux péages et aux passages à niveau, le volume baisse puis revient tout seul.",
                on: settings.lowerMusic
            ) {
                settings.lowerMusic = $0
                if !$0 { AudioFocus.shared.roadMusic(false) }
            }
        }
        SettingsGroup("Boutons") {
            SettingsToggleRow(icon: .uiSounds, title: "Sons des boutons", text: "Un son très léger quand tu changes quelque chose", on: settings.uiSounds) { settings.uiSounds = $0 }
        }
    }

    /** Zenith's voice, the same on every phone, to be heard outside a drive. */
    private var voiceRow: some View {
        SettingsPillRow(
            icon: SettingsIcon(symbol: "speaker.wave.2.fill", rgb: 0x5E5CE6),
            title: "La voix de Zenith",
            text: "Hugo te prévient à chaque radar",
            pill: "Écouter",
            sound: nil
        ) {
            // The one of the drive under way, or two would talk over each other.
            let sounds = AlertSounds.drive ?? trial ?? AlertSounds()
            if AlertSounds.drive == nil { trial = sounds }
            sounds.play(nil, Bridge.shared.voiceSample(), urgent: true)
        }
        .onDisappear {
            trial?.shutdown()
            trial = nil
        }
    }

    /** The driver's own limits: young driver, rain. */
    private var limits: some View {
        SettingsGroup(nil, footer: limitsFooter) {
            SettingsToggleRow(
                icon: .learner,
                title: "Jeune permis",
                text: "Tes limites : 110 sur autoroute, 100 sur voie rapide, 80 sur route",
                on: settings.probationary
            ) { settings.probationary = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .rain,
                title: "Pluie automatique",
                text: "S'il pleut, les limites baissent toutes seules (110 · 100 · 80)",
                on: settings.autoRain
            ) { settings.autoRain = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .early,
                title: "Prévenir dès 3 km/h au-dessus",
                text: "Pour une limite de 50 km/h, l’alerte commence dès 53 km/h.",
                on: settings.earlySpeeding
            ) { settings.earlySpeeding = $0 }
        }
    }

    /** What the screen draws besides the alerts: the weather, the rest, the take-off, and how much of it. */
    @ViewBuilder
    private var display: some View {
        SettingsGroup(nil) {
            SettingsToggleRow(
                icon: .weather,
                title: "Météo à l'écran",
                text: settings.weatherFx
                    ? SkyWatch.shared.status + (Fluid.shared.level.movingWeather ? "" : ". " + Bridge.shared.fluidityWeatherStill())
                    : "Pluie, neige ou brouillard sur la carte, selon le temps qu'il fait",
                on: settings.weatherFx
            ) { settings.weatherFx = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .moon,
                title: "Écran au repos",
                text: "Sur batterie, la carte s'assombrit quand aucun radar n'est proche, et se rallume avant une alerte",
                on: settings.restScreen
            ) { settings.restScreen = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .flight,
                title: "Animations de départ et d'arrivée",
                text: !Fluid.shared.level.flight ? Bridge.shared.fluidityLeftOut() : settings.flight
                    ? "Le saut dans les étoiles au départ, le retour vers l'accueil à l'arrêt"
                    : "Désactivé : la carte s'ouvre dès que le GPS te trouve",
                on: settings.flight
            ) { settings.flight = $0 }
        }
        SettingsGroup(nil, footer: Bridge.shared.fluiditySummary()) {
            MenuRow(page: .fluidity, value: Bridge.shared.fluidityChoices()[settings.fluidity], icon: .gauge, selected: nil, open: open)
        }
    }

    /** How much is drawn: automatic, or always the same (Fluid). */
    private var fluidityRows: some View {
        SettingsGroup(nil, footer: Bridge.shared.fluidityFooter()) {
            ForEach(Array(Bridge.shared.fluidityChoices().enumerated()), id: \.offset) { i, label in
                if i > 0 { SettingsSeparator(inset: SettingsEdge) }
                ChoiceRow(
                    label: label,
                    text: Bridge.shared.fluidityExplained(choice: Int32(i), now: Fluid.shared.level.number, strain: Fluid.shared.strain),
                    chosen: settings.fluidity == i,
                    sound: .tap
                ) {
                    withAnimation(Moves.glide) { settings.fluidity = i }
                }
            }
        }
    }

    /**
     * « Relevé de fluidité »: what is drawn, why, and what the last drive cost ([Fluid.report]); shared
     * only from here. Read again when the level or the last drive changes under the page.
     */
    @ViewBuilder
    private var reportRows: some View {
        let _ = (Fluid.shared.level.number, Fluid.shared.strain, model.running)
        SettingsGroup(nil, footer: Bridge.shared.fluidReportFooter()) {
            ForEach(Fluid.shared.report()) { line in
                if line.id > 0 { SettingsSeparator(inset: SettingsEdge) }
                RowWords(title: line.title, text: line.value)
                    .padding(.horizontal, SettingsEdge)
                    .padding(.vertical, 11)
                    .accessibilityElement(children: .combine)
            }
        }
        SettingsGroup(nil) {
            SettingsActionRow(label: Bridge.shared.fluidReportShare(), sound: .open) { ShareSheet.show(Fluid.shared.reportText()) }
        }
    }

    @ViewBuilder
    private var car: some View {
        SettingsGroup(
            nil,
            footer: "Tu es passager ? Touche « Arrêter » : Zenith ne se relance plus seul avant la fin du trajet. " +
                "L'arrêt automatique ne coupe jamais sur autoroute ni dans un bouchon."
        ) {
            SettingsToggleRow(icon: .autoStart, title: "Démarrage automatique", text: autoStartText, on: settings.autoStart) { on in
                settings.autoStart = on
                MotionStarter.shared.sync()
            }
            if let missing = motionMissing {
                SettingsSeparator()
                SettingsActionRow(label: missing, sound: .open, action: askMotionPermission)
            }
            SettingsSeparator()
            SettingsToggleRow(icon: .autoStop, title: "Arrêt automatique", text: "Une fois garé 10 min, ou si tu repars à pied", on: settings.autoStop) { settings.autoStop = $0 }
        }
        SettingsGroup(
            nil,
            footer: "Facultatif : Zenith démarre alors dès que CarPlay ou le Bluetooth de ta voiture se connecte, avant même de rouler."
        ) {
            MenuRow(page: .carShortcut, value: nil, icon: .shortcuts, selected: nil, open: open)
        }
    }

    /** The automation of the Shortcuts app that starts Zenith with the car, step by step: iOS tells no app that a car connects. */
    @ViewBuilder
    private var carShortcut: some View {
        let inside = LiveContainer.inside
        SettingsGroup(
            "À faire une seule fois",
            footer: "Zenith démarre ensuite à chaque fois, même si le démarrage automatique est désactivé, et s'arrête tout seul une fois garé." +
                (inside ? " Dans LiveContainer, l'iPhone doit être déverrouillé." : "")
        ) {
            let steps = [
                "Dans l'app Raccourcis, ouvre « Automatisation » et touche « + »",
                "Choisis « CarPlay », ou « Bluetooth » puis ta voiture, et « Est connecté »",
                "Choisis « Exécuter immédiatement »",
                inside ? "Ajoute l'action « Ouvrir les URL » et colle le lien de démarrage" : "Ajoute l'action de Zenith « Démarrer la conduite »",
            ]
            ForEach(Array(steps.enumerated()), id: \.offset) { i, step in
                if i > 0 { SettingsSeparator() }
                SettingsStepRow(number: i + 1, text: step)
            }
        }
        SettingsGroup(nil) {
            if inside {
                SettingsActionRow(label: carLinkCopied ? "Lien copié" : "Copier le lien de démarrage", sound: .success, inset: SettingsEdge) {
                    UIPasteboard.general.string = LiveContainer.carLink
                    carLinkCopied = true
                }
                SettingsSeparator(inset: SettingsEdge)
            }
            SettingsActionRow(label: "Ouvrir Raccourcis", sound: .open, inset: SettingsEdge) {
                if let url = URL(string: "shortcuts://") { UiSound.open(url) }
            }
        }
    }

    @ViewBuilder
    private var music: some View {
        SettingsGroup("Tes lecteurs", footer: musicFooter) {
            if !spotify.configured {
                SettingsInfoRow(icon: .spotify, title: "Compte Spotify", text: spotifyText)
            } else if spotify.connected {
                SettingsPillRow(icon: .spotify, title: "Compte Spotify", text: spotifyText, pill: "Déconnecter", sound: .close) { spotify.disconnect() }
            } else {
                SettingsPillRow(icon: .spotify, title: "Compte Spotify", text: spotifyText, pill: "Connecter") { spotify.connect() }
            }
            SettingsSeparator()
            if permissions.appleMusic {
                SettingsInfoRow(icon: .appleMusic, title: "Apple Music", text: "Titre, pochette et commandes pendant la conduite", done: true)
            } else {
                SettingsPillRow(icon: .appleMusic, title: "Apple Music", text: "Pour voir et piloter Apple Music en conduite", pill: "Autoriser") { permissions.requestAppleMusic() }
            }
        }
        SettingsGroup(
            "Pendant la conduite",
            footer: "Dès qu'un radar, un tronçon ou un danger arrive, la carte reprend tout l'écran, puis la musique revient. " +
                "Un Canvas pèse environ 3 Mo, gardés sur l'iPhone ; les titres qui n'en ont pas montrent leur pochette."
        ) {
            SettingsToggleRow(
                icon: .musicFirst,
                title: "Musique en avant",
                text: settings.canvasFirst
                    ? "La vidéo de ta musique garde le plus de place, la carte reste en haut"
                    : "Désactivé : la carte prend l'écran dès que tu roules",
                on: settings.canvasFirst
            ) { settings.canvasFirst = $0 }
            SettingsSeparator()
            SettingsToggleRow(
                icon: .canvas,
                title: "Canvas",
                text: Fluid.shared.level.movingVideo ? "La petite vidéo en boucle des titres, derrière la carte" : Bridge.shared.fluidityVideoStill(),
                on: settings.spotifyCanvas
            ) { settings.spotifyCanvas = $0 }
        }
    }

    private var smallWindow: some View {
        SettingsGroup(nil, footer: smallWindowFooter) {
            SettingsToggleRow(
                icon: .pip,
                title: "Petite fenêtre automatique",
                text: "S'ouvre quand tu passes sur Waze ou Maps pendant la conduite",
                on: settings.autoPip
            ) { settings.autoPip = $0 }
            SettingsSeparator()
            // Without the widget extension, the radar's notification stands in (RadarNotices).
            SettingsToggleRow(
                icon: .liveActivity,
                title: LiveActivityManager.installed ? "Activité en direct" : "Radar en notification",
                text: LiveActivityManager.installed
                    ? "Vitesse, limite et prochain radar sur l'écran verrouillé et la Dynamic Island"
                    : "Le radar annoncé par-dessus Waze et sur l'écran verrouillé, avec « Ignorer »",
                on: settings.liveActivity
            ) { on in
                settings.liveActivity = on
                // Changed during a drive: shown or taken away at once.
                let model = DriveModel.shared
                guard model.running && !model.practicing else { return }
                if on { LiveActivityManager.shared.start(demo: model.demo) } else { LiveActivityManager.shared.end() }
            }
        }
    }

    @ViewBuilder private var application: some View {
        SettingsGroup("Mises à jour", footer: applicationFooter) {
            SettingsPillRow(icon: .updates, title: "Zenith \(updater.currentVersion)", text: updateText, pill: "Rechercher", sound: .tap) { updater.check() }
            if updateAvailable {
                SettingsSeparator()
                SettingsActionRow(label: LiveContainer.inside ? "Ouvrir LiveContainer" : "Installer avec BariStore", sound: .open) { updater.install() }
            }
            SettingsSeparator()
            SettingsActionRow(label: "Voir les nouveautés", sound: .open) { WhatsNew.shared.open() }
            if !LiveContainer.inside {
                SettingsSeparator()
                SettingsActionRow(label: "Ajouter la source à BariStore", sound: .open) { updater.addSource() }
            }
        }
        if LiveContainer.inside {
            SettingsGroup("Ton iPhone", footer: containerFooter) {
                SettingsInfoRow(icon: .container, title: "Zenith dans LiveContainer", text: "Les alertes fonctionnent, quelques fonctions manquent")
                SettingsSeparator()
                SettingsActionRow(label: "Ce qui marche et ce qui manque", sound: .open) { UiSound.open(LiveContainer.guide) }
                SettingsSeparator()
                SettingsActionRow(label: "Tout avoir : installer avec BariStore", sound: .open) { UiSound.open(LiveContainer.nativeGuide) }
            }
        }
        SettingsGroup("Aider à corriger", footer: "Le trajet et le relevé restent sur ton iPhone tant que tu ne les envoies pas.") {
            if let trip {
                SettingsPillRow(icon: .trip, title: "Dernier trajet", text: "Si une alerte a manqué ou était fausse", pill: "Partager") { ShareSheet.show(trip) }
                SettingsSeparator()
            }
            MenuRow(page: .report, value: nil, icon: .gauge, selected: nil, open: open)
        }
        SettingsGroup(nil, footer: "Pour les leçons : la carte seule, aucun son, et le téléphone vibre dans ta poche avant chaque carrefour.") {
            MenuRow(page: .practice, value: nil, icon: .learner, selected: nil, open: open)
        }
    }

    // MARK: - Driving-test practice

    /**
     * The driving-test practice's page (Android's PracticeRows): what it does and the button to
     * start it, the strength of the vibrations with a try of each (the whole point: feel them, and
     * hear whether they can be heard), then what is silenced on the phone.
     */
    @ViewBuilder private var practiceRows: some View {
        let buzzer = Buzzer.shared
        SettingsGroup(nil, footer: practiceFooter) {
            SettingsInfoRow(
                icon: .learner,
                title: "Entraînement au permis",
                text: buzzer.available
                    ? "La carte seule, tout le son coupé, le téléphone en poche. Il vibre doucement quelques secondes avant chaque " +
                        "carrefour, stop, feu, rond-point, priorité à droite, danger ou radar."
                    : "Cet appareil ne vibre pas : seule la carte dira ce qui arrive."
            )
            SettingsSeparator()
            SettingsActionRow(label: "Commencer l'entraînement", sound: .open, action: startPractice)
            SettingsSeparator()
            SettingsActionRow(label: "Essayer sur un trajet simulé", sound: .open) {
                // A drive already runs: nothing happens, and the tap stays silent.
                if DriveEngine.shared.running { UiSound.failed() } else { DriveEngine.shared.start(origin: .practice, simulated: true) }
            }
        }
        if buzzer.available {
            // The strength and the tries play the vibration itself and no sound: a tap's sound (and
            // its haptic tick) would hide whether the vibration can be heard, which is what is checked here.
            SettingsGroup("Force des vibrations", footer: "Touche une force pour la sentir, puis essaie chaque vibration, le téléphone dans ta poche.") {
                ForEach(Array(Bridge.shared.buzzStrengths().enumerated()), id: \.offset) { i, label in
                    if i > 0 { SettingsSeparator(inset: SettingsEdge) }
                    ChoiceRow(
                        label: label,
                        text: Self.strengthTexts[min(i, Self.strengthTexts.count - 1)],
                        chosen: settings.buzzStrength == i
                    ) {
                        withAnimation(Moves.pop) { settings.buzzStrength = i }
                        buzzer.play(pulses: 1, strength: i)
                    }
                }
            }
            SettingsGroup("Essayer les vibrations", footer: lockedFooter) {
                ForEach(Array(zip(Bridge.shared.buzzTitles(), Bridge.shared.buzzMeanings()).enumerated()), id: \.offset) { i, words in
                    if i > 0 { SettingsSeparator() }
                    SettingsPillRow(
                        icon: SettingsIcon(symbol: "iphone.radiowaves.left.and.right", rgb: Self.buzzRgb[min(i, 2)]),
                        title: words.0,
                        text: words.1,
                        pill: "Essayer",
                        sound: nil
                    ) {
                        buzzer.play(pulses: i + 1, strength: settings.buzzStrength)
                    }
                }
                SettingsSeparator()
                SettingsPillRow(
                    icon: SettingsIcon(symbol: "lock.fill", rgb: 0x8E8E93),
                    title: "Écran verrouillé",
                    text: "La vibration de l'iPhone quand Zenith n'est plus devant (une seule force, plus marquée).",
                    pill: "Essayer",
                    sound: nil
                ) {
                    buzzer.play(pulses: 1, strength: settings.buzzStrength, system: true)
                }
            }
        }
        SettingsGroup("Son du téléphone", footer: "Le volume revient comme avant à l'arrêt de l'entraînement. Le réveil n'est jamais touché.") {
            SettingsInfoRow(icon: .volume, title: "Musique, vidéos et Zenith", text: "Volume à zéro pendant l'entraînement", done: true)
            SettingsSeparator()
            SettingsInfoRow(
                icon: .focus,
                title: "Appels et notifications",
                text: "iOS ne laisse pas une appli les couper : avant de partir, active le mode silencieux et « Ne pas déranger » " +
                    "dans le Centre de contrôle, sinon leurs vibrations se mélangeront à celles de Zenith."
            )
        }
    }

    /** Under each strength: how it is felt. */
    private static let strengthTexts = [
        "À peine sentie, presque sans bruit",
        "Bien sentie dans une poche de pantalon",
        "Pour une poche épaisse ou un manteau, un peu audible",
    ]

    /** Each vibration's colour, as on the practice's screen: blue information, orange priority, red too fast. */
    private static let buzzRgb: [UInt32] = [0x0A84FF, 0xFF9F0A, 0xFF453A]

    private var practiceFooter: String {
        "Fait pour les leçons et la conduite accompagnée. Zenith ne dit jamais qui a la priorité : il prévient seulement " +
            "de ce qui arrive, à toi de regarder. Vitesse : les limites d'un élève conducteur (110 sur autoroute, 100 sur voie " +
            "rapide, 80 sur route), et trois vibrations dès 3 km/h de trop.\n\n" +
            "Le trajet simulé rejoue en moins de quatre minutes une route de démo, avec ses vibrations, sans toucher au son du téléphone."
    }

    private var lockedFooter: String {
        "Laisse Zenith ouvert en poche : son écran s'éteint tout seul contre toi et la force choisie s'applique. Écran " +
            "verrouillé avec le bouton, iOS ne laisse vibrer qu'avec sa propre vibration, plus marquée. Si rien ne vibre en " +
            "mode silencieux : Réglages de l'iPhone, Sons et vibrations, Vibrations, « Toujours »."
    }

    /**
     * Starts the practice (RootView then shows its screen). A drive already running ends first: the
     * practice starts a moment later, once its volume is put back.
     */
    private func startPractice() {
        let engine = DriveEngine.shared
        if engine.running {
            engine.stop(stillRiding: true)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { engine.start(origin: .practice) }
            return
        }
        engine.start(origin: .practice)
        // No position allowed: nothing started, and the tap stays silent.
        if !engine.running { UiSound.failed() }
    }

    private var footer: some View {
        Text(verbatim: "Zenith \(updater.currentVersion)\nCartes © OpenFreeMap © OpenMapTiles © OpenStreetMap\n" +
            "Radars et voitures radar · data.gouv.fr (Licence Ouverte), OpenStreetMap (ODbL), Lufop, Bruxelles Mobilité (CC0)\n" +
            "Routes · SNCF Réseau (ODbL), ministère de l’Intérieur, DSR (Licence ouverte 2.0)\n" +
            "Radars de Catalogne · Generalitat de Catalunya. Departament d’Interior i Seguretat Pública. Servei Català de Trànsit\n" +
            "Astuce : appui long sur le logo de l'accueil pour un trajet de démo.")
            .font(.system(size: 12))
            .lineSpacing(2)
            .foregroundStyle(SettingsPalette.dim)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 18)
            .padding(.top, 18)
            .padding(.bottom, 12)
    }

    // MARK: - Footers: what the rows no longer say

    private var limitsFooter: String {
        "Pour la pluie, Zenith demande la météo pendant le trajet (Open-Meteo, gratuit) en n'envoyant qu'une position " +
            "approximative, à 10 km près."
    }

    private var musicFooter: String {
        var parts: [String] = []
        if !spotify.configured {
            parts.append("L'identifiant de l'appli Spotify manque dans cette version : la connexion n'est pas possible.")
        } else if spotify.connected && spotify.premium == false {
            parts.append("Compte gratuit : Spotify réserve les commandes (pause, suivant) à Premium.")
        } else if !spotify.connected {
            parts.append("Spotify : titre, pochette et Canvas pendant la conduite ; les commandes (pause, suivant) " +
                "seulement avec Premium. Spotify n'accepte que 5 comptes, ajoutés par l'auteur.")
        }
        if LiveContainer.inside {
            parts.append("Dans LiveContainer, Spotify et Apple Music ne sont pas garantis : essaie, et installe Zenith avec BariStore si rien ne s'affiche.")
        }
        return parts.joined(separator: "\n\n")
    }

    private var smallWindowFooter: String {
        var parts = ["Petite fenêtre automatique désactivée : elle ne s'ouvre qu'avec les boutons Waze ou Maps de l'écran " +
            "de conduite. Un pincement la redimensionne."]
        if !LiveActivityManager.installed {
            parts.append("Radar en notification : elle remplace l'activité en direct (écran verrouillé, Dynamic Island), qui demande Zenith " +
                "installé par BariStore avec ses extensions." +
                (LiveContainer.inside ? " Rien ne s'affiche ? Dans LiveContainer, appui long sur Zenith → Settings → « Fix Local Notification »." : ""))
        }
        return parts.joined(separator: "\n\n")
    }

    private var applicationFooter: String {
        var parts = ["Zenith cherche une nouvelle version à chaque ouverture, puis toutes les 2 minutes ; " +
            (LiveContainer.inside ? "tu l'installes depuis les sources de LiveContainer." : "BariStore l'installe.")]
        if case .available(_, let notes) = updater.state {
            let what = Bridge.shared.updateSummary(text: notes)
            if !what.isEmpty { parts.append(what) }
        }
        parts.append(Bridge.shared.updateExplained())
        return parts.joined(separator: "\n\n")
    }

    private var containerFooter: String {
        "Il manque ici : l'activité en direct et la Dynamic Island, les actions Siri et Raccourcis, et le démarrage quand Zenith est fermé. " +
            "Tes réglages et ta connexion Spotify ne passent pas d'une installation à l'autre."
    }

    // MARK: - What the rows say

    /** What can make rows come or go: the groups animate their size when it changes. */
    private var layout: [Bool] {
        [
            settings.autoStart, settings.voice, permissions.location == .always, permissions.motion,
            spotify.connected, permissions.appleMusic, updateAvailable, trip != nil,
        ]
    }

    private var motionAvailable: Bool { CMMotionActivityManager.isActivityAvailable() }

    /** The permission the automatic start still lacks, as the words of its row; nil when nothing is missing. */
    private var motionMissing: String? {
        guard settings.autoStart else { return nil }
        if permissions.location != .always { return "Autoriser la position « Toujours »" }
        if motionAvailable && !permissions.motion { return "Autoriser « Mouvements et forme »" }
        return nil
    }

    private var autoStartText: String {
        if !settings.autoStart { return "Désactivé : Zenith ne se lance que si tu touches « Démarrer », ou avec ta voiture" }
        if LiveContainer.inside { return "Zenith se lance seul dès que tu roules, s'il reste ouvert en arrière-plan" }
        return "Zenith se lance seul dès que tu roules, même fermé, presque sans batterie"
    }

    private func askMotionPermission() {
        if permissions.location == .always {
            permissions.requestMotion()
        } else if permissions.location == .whenInUse {
            // "Toujours" was offered during the welcome: iOS asks only once, its settings page does the rest.
            permissions.openSettings()
        } else {
            permissions.requestLocation()
        }
    }

    private var spotifyText: String {
        if !spotify.configured { return "Identifiant absent de cette version" }
        if spotify.connected { return "Connecté : \(spotify.userName ?? "ton compte")" }
        return "Pour voir et piloter ta musique Spotify en conduite"
    }

    private var updateAvailable: Bool {
        if case .available = updater.state { return true }
        return false
    }

    private var updateText: String {
        let current = updater.currentVersion
        switch updater.state {
        case .idle: return "Version \(current)"
        case .checking: return "Recherche d'une nouvelle version…"
        case .upToDate: return "À jour : version \(current)"
        case .available(let version, _): return "Version \(version) disponible"
        case .failed(let message): return message
        }
    }

    /** "9 318 radars · base du 2 novembre, 15:35". */
    private var baseText: String {
        let data = model.data
        guard data.radarCount > 0 else { return "Radars chargés au démarrage" }
        let radars = "\(DriveScreen.Words.thousands(data.radarCount)) radars"
        guard let updated = data.radarsUpdated else { return radars }
        return "\(radars) · base du \(Self.baseDate.string(from: updated))"
    }

    private static let baseDate: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "fr_FR")
        f.dateFormat = "d MMMM, HH:mm"
        return f
    }()

    /** The pill of the status card: up to date, or an update waiting. */
    private var updatePill: (text: String, color: Color)? {
        switch updater.state {
        case .upToDate: return ("À jour", SettingsPalette.green)
        case .available: return ("Mise à jour", SettingsPalette.accent)
        default: return nil
        }
    }
}

// MARK: - Rows

extension EnvironmentValues {
    /** The size of the words under a row's name and under a group: bigger in the columns of a wide screen, read from further. */
    @Entry fileprivate var settingsRowText: CGFloat = 14
}

/** What a row says: its name, then whole sentences on as many lines as they need, never cut. */
private struct RowWords: View {
    let title: String
    let text: String
    @Environment(\.settingsRowText) private var rowText

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.system(size: 17))
                .foregroundStyle(Zen.text)
            Text(text)
                .font(.system(size: rowText))
                .foregroundStyle(SettingsPalette.label)
        }
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/** One column of the wide settings: its title and its way back ([onBack]) stay, the rest scrolls under them. */
private struct SettingsColumn<Rows: View>: View {
    let title: String
    let low: Bool
    let onBack: (() -> Void)?
    @ViewBuilder let rows: () -> Rows

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) { rows() }
                .frame(maxWidth: PAGE_MAX_WIDTH, alignment: .leading)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .scrollIndicators(.hidden)
        .scrollEdgeEffectStyle(.soft, for: .top)
        .safeAreaBar(edge: .top) {
            HStack(spacing: 12) {
                if let onBack { SettingsBackButton(action: onBack) }
                Text(title)
                    .font(.system(size: 28, weight: .bold))
                    .foregroundStyle(Zen.text)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .padding(.leading, 4)
                Spacer(minLength: 0)
            }
            .frame(height: 48)
            .padding(.top, low ? 8 : 20)
        }
    }
}

/** The way back the iOS way: a round glass button with a chevron. */
struct SettingsBackButton: View {
    let action: () -> Void

    var body: some View {
        Chevron(color: Zen.text)
            .frame(width: 10, height: 17)
            .padding(.trailing, 2)
            .frame(width: 44, height: 44)
            .glass(Circle())
            .tap(shape: Circle(), sound: .close, lift: 1.12, action: action)
            .accessibilityLabel("Retour")
    }
}

/** The coloured square of a row, the iOS way: a white glyph on the setting's colour. */
private struct SettingsIcon {
    let symbol: String
    let rgb: UInt32

    var color: Color {
        Color(.sRGB, red: Double((rgb >> 16) & 0xFF) / 255, green: Double((rgb >> 8) & 0xFF) / 255, blue: Double(rgb & 0xFF) / 255, opacity: 1)
    }

    static let voice = SettingsIcon(symbol: "mic.fill", rgb: 0x5E5CE6)
    static let volume = SettingsIcon(symbol: "speaker.wave.2.fill", rgb: 0xFF9F0A)
    static let pause = SettingsIcon(symbol: "pause.fill", rgb: 0xFF375F)
    static let learner = SettingsIcon(symbol: "graduationcap.fill", rgb: 0x30B0C7)
    static let rain = SettingsIcon(symbol: "cloud.rain.fill", rgb: 0x0A84FF)
    static let speeding = SettingsIcon(symbol: "gauge.with.dots.needle.67percent", rgb: 0xFF453A)
    static let early = SettingsIcon(symbol: "bell.fill", rgb: 0xFF9F0A)
    static let danger = SettingsIcon(symbol: "waveform", rgb: 0xFF375F)
    static let passResult = SettingsIcon(symbol: "checkmark", rgb: 0x30D158)
    static let zones = SettingsIcon(symbol: "road.lanes", rgb: 0xFF9F0A)
    static let hazards = SettingsIcon(symbol: "exclamationmark.triangle.fill", rgb: 0xFFD60A)
    static let possibleRadars = SettingsIcon(symbol: "camera.fill", rgb: 0xFF9F0A)
    static let patrols = SettingsIcon(symbol: "car.side.fill", rgb: 0x64D2FF)
    static let gpsLost = SettingsIcon(symbol: "location.slash.fill", rgb: 0x8E8E93)
    static let musicFirst = SettingsIcon(symbol: "play.rectangle.fill", rgb: 0xFF2D55)
    static let autoStart = SettingsIcon(symbol: "power", rgb: 0x32D74B)
    static let moving = SettingsIcon(symbol: "car.fill", rgb: 0x34C759)
    static let autoStop = SettingsIcon(symbol: "parkingsign", rgb: 0x8E8E93)
    static let shortcuts = SettingsIcon(symbol: "link", rgb: 0x64D2FF)
    static let spotify = SettingsIcon(symbol: "music.note", rgb: 0x30D158)
    static let appleMusic = SettingsIcon(symbol: "music.note.list", rgb: 0xFF375F)
    static let canvas = SettingsIcon(symbol: "play.rectangle.fill", rgb: 0xBF5AF2)
    static let pip = SettingsIcon(symbol: "pip.fill", rgb: 0xFF9F0A)
    static let liveActivity = SettingsIcon(symbol: "lock.fill", rgb: 0x64D2FF)
    static let flight = SettingsIcon(symbol: "globe.europe.africa.fill", rgb: 0x5856D6)
    static let weather = SettingsIcon(symbol: "cloud.snow.fill", rgb: 0x5AC8FA)
    static let uiSounds = SettingsIcon(symbol: "hand.tap.fill", rgb: 0x30B0C7)
    static let updates = SettingsIcon(symbol: "arrow.triangle.2.circlepath", rgb: 0x0A84FF)
    static let container = SettingsIcon(symbol: "shippingbox.fill", rgb: 0x5E5CE6)
    static let trip = SettingsIcon(symbol: "point.topleft.down.curvedto.point.bottomright.up", rgb: 0x8E8E93)
    // The menu's categories.
    static let appearance = SettingsIcon(symbol: "circle.lefthalf.filled", rgb: 0x636366)
    static let sun = SettingsIcon(symbol: "sun.max.fill", rgb: 0xFF9F0A)
    static let moon = SettingsIcon(symbol: "moon.fill", rgb: 0x5E5CE6)
    static let announced = SettingsIcon(symbol: "bell.fill", rgb: 0xFF3B30)
    static let limits = SettingsIcon(symbol: "gauge.with.dots.needle.67percent", rgb: 0xFF9F0A)
    static let screen = SettingsIcon(symbol: "iphone", rgb: 0x0A84FF)
    static let gauge = SettingsIcon(symbol: "gauge.with.dots.needle.67percent", rgb: 0x30B0C7)
    static let music = SettingsIcon(symbol: "music.note", rgb: 0xFF2D55)
    static let focus = SettingsIcon(symbol: "moon.fill", rgb: 0x5E5CE6)
}

/**
 * A category of the menu: its tile, its name, where it stands in gray, a chevron; opens its page.
 * [selected] (its page stands beside the menu): lit in the accent colour, its words in white, no chevron.
 */
private struct MenuRow: View {
    let page: SettingsPage
    let value: String?
    let icon: SettingsIcon
    let selected: SettingsPage?
    let open: (SettingsPage) -> Void

    var body: some View {
        let lit = page == selected
        HStack(spacing: 12) {
            SettingsIconView(icon: icon)
            Text(page.title)
                .font(.system(size: 17))
                .foregroundStyle(lit ? Color.white : Zen.text)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let value {
                Text(value)
                    .font(.system(size: 17))
                    .foregroundStyle(lit ? Color.white : SettingsPalette.dim)
                    .lineLimit(1)
                    .fixedSize()
            }
            // Beside its page, the lit row says enough.
            if selected == nil {
                Image(systemName: "chevron.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(SettingsPalette.dim.opacity(0.7))
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, 16)
        .padding(.vertical, 11)
        .frame(minHeight: 52)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(SettingsPalette.accent.opacity(lit ? 0.9 : 0))
                .padding(.horizontal, 6)
                .padding(.vertical, 3)
        )
        .tap(sound: .open, lift: 1) { open(page) }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(lit ? [.isButton, .isSelected] : .isButton)
    }
}

/** The 30 pt rounded square of a row. */
private struct SettingsIconView: View {
    let icon: SettingsIcon

    var body: some View {
        Image(systemName: icon.symbol)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(Color.white)
            .frame(width: 30, height: 30)
            .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(icon.color))
            .accessibilityHidden(true)
    }
}

/** Where a row's words start, after its icon: actions and hairlines line up with the titles. */
private let SettingsTextInset: CGFloat = 14 + 30 + 12

/** Where they start in a group without icons. */
private let SettingsEdge: CGFloat = 18

/** A gray heading in capitals over its group, then the group in one block of glass. */
private struct SettingsGroup<Rows: View>: View {
    /** Nil inside a page: the page's title already says it. */
    let title: String?
    /** The longer explanations, in grey under the group. */
    let footer: String
    let rows: Rows
    @Environment(\.settingsRowText) private var rowText

    init(_ title: String?, footer: String = "", @ViewBuilder rows: () -> Rows) {
        self.title = title
        self.footer = footer
        self.rows = rows()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let title {
                Text(title.uppercased())
                    .font(.system(size: 13, weight: .semibold))
                    .tracking(0.5)
                    .foregroundStyle(SettingsPalette.dim)
                    .padding(.leading, 18)
                    .padding(.top, 22)
                    .padding(.bottom, 7)
            } else {
                Color.clear.frame(height: 18)
            }
            VStack(alignment: .leading, spacing: 0) { rows }
                .frame(maxWidth: .infinity, alignment: .leading)
                .glass(RoundedRectangle(cornerRadius: 24, style: .continuous), color: SettingsPalette.group)
            if !footer.isEmpty {
                Text(verbatim: footer)
                    .font(.system(size: rowText))
                    .lineSpacing(2)
                    .foregroundStyle(SettingsPalette.label)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, 18)
                    .padding(.top, 10)
            }
        }
    }
}

/** The hairline between two rows of a group, inset like iOS: from the words ([SettingsEdge] in a group without icons). */
private struct SettingsSeparator: View {
    var inset = SettingsTextInset

    var body: some View {
        Rectangle()
            .fill(SettingsPalette.hairline)
            .frame(height: 0.5)
            .padding(.leading, inset)
    }
}

/** One step of a guide: its number in a tile, then what to do. */
private struct SettingsStepRow: View {
    let number: Int
    let text: String

    var body: some View {
        HStack(spacing: 12) {
            Text(verbatim: "\(number)")
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(SettingsPalette.accent)
                .frame(width: 30, height: 30)
                .background(Circle().fill(SettingsPalette.accent.opacity(0.14)))
            Text(text)
                .font(.system(size: 16))
                .foregroundStyle(Zen.text)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, 14)
        .padding(.trailing, 16)
        .padding(.vertical, 10)
        .frame(minHeight: 52)
        .accessibilityElement(children: .combine)
    }
}

/** A setting: its icon, its name, what it does in a line, and the switch; the whole row toggles it. */
private struct SettingsToggleRow: View {
    let icon: SettingsIcon
    let title: String
    let text: String
    let on: Bool
    let onToggle: (Bool) -> Void

    var body: some View {
        HStack(spacing: 12) {
            SettingsIconView(icon: icon)
            RowWords(title: title, text: text)
            PressedSwitch(on: on)
        }
        .padding(.leading, 14)
        .padding(.trailing, 16)
        .padding(.vertical, 10)
        .frame(minHeight: 56)
        .tap(sound: on ? .off : .on, lift: 1) {
            withAnimation(Moves.touch) { onToggle(!on) }
        }
        .accessibilityValue(on ? "Activé" : "Désactivé")
    }
}

/** The switch of a row: iOS's own, its glass knob and all; the whole row toggles it. */
private struct PressedSwitch: View {
    let on: Bool

    var body: some View {
        Toggle("", isOn: .constant(on))
            .labelsHidden()
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/** A row that only says something; [done] puts a green check at its right. */
private struct SettingsInfoRow: View {
    let icon: SettingsIcon
    let title: String
    let text: String
    var done = false

    var body: some View {
        HStack(spacing: 12) {
            SettingsIconView(icon: icon)
            RowWords(title: title, text: text)
            if done {
                Image(systemName: "checkmark")
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(SettingsPalette.green)
                    .transition(Moves.mark)
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, 16)
        .padding(.vertical, 10)
        .frame(minHeight: 56)
        .accessibilityElement(children: .combine)
    }
}

/**
 * One of several choices: its name, what it does, a check on the chosen one; the whole row chooses it.
 * [sound] nil: the choice plays its own (a strength of the practice's vibrations, see practiceRows).
 */
private struct ChoiceRow: View {
    let label: String
    let text: String
    let chosen: Bool
    var sound: UiSound.Kind? = nil
    let action: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            RowWords(title: label, text: text)
            if chosen {
                Image(systemName: "checkmark")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(SettingsPalette.accent)
                    .transition(Moves.mark)
            }
        }
        .padding(.horizontal, SettingsEdge)
        .padding(.vertical, 10)
        .frame(minHeight: 56)
        .tap(sound: sound, lift: 1, action: action)
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }
}

/** One thing to do: its icon, its name, what it is, and what a touch does ([pill]). [sound] nil: what it opens plays its own. */
private struct SettingsPillRow: View {
    let icon: SettingsIcon
    let title: String
    let text: String
    let pill: String
    var sound: UiSound.Kind? = .open
    let action: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            SettingsIconView(icon: icon)
            RowWords(title: title, text: text)
            Text(pill)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(SettingsPalette.accent)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(Capsule().fill(SettingsPalette.accent.opacity(0.14)))
        }
        .padding(.leading, 14)
        .padding(.trailing, 16)
        .padding(.vertical, 10)
        .frame(minHeight: 56)
        .tap(sound: sound, lift: 1, action: action)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}

/** An action, the iOS way: colored words across the row, lined up with the titles above. */
private struct SettingsActionRow: View {
    let label: String
    var sound: UiSound.Kind = .tap
    var inset = SettingsTextInset
    let action: () -> Void

    var body: some View {
        Text(label)
            .font(.system(size: 17))
            .foregroundStyle(SettingsPalette.accent)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.leading, inset)
            .padding(.trailing, 16)
            .padding(.vertical, 13)
            .tap(sound: sound, lift: 1, action: action)
    }
}
