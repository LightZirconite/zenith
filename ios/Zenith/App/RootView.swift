import SwiftUI
import ZenithCore

/**
 * The app's screens and the way between them (MainActivity on Android): the welcome while an
 * authorization is missing (never during a drive), the drive screen, the settings pushed over it
 * like an iOS stack (home slides a third to the left and darkens; the reverse on the way back, by the
 * button or by a swipe to the right that holds the page). Each return to the app reads the authorizations again
 * and checks for an update, then every 2 minutes while Zenith stays in front.
 */
struct RootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @State private var model = DriveModel.shared
    @State private var permissions = Permissions.shared
    @State private var showSettings = false
    /** How far the finger holds the settings away from home, 0 to 1 ([edgeBack]). */
    @State private var settingsPull: CGFloat = 0
    @AppStorage("onboarded") private var onboarded = false
    /** "Pas de Spotify": the invitation is not shown again (the settings still connect). */
    @AppStorage("spotify_declined") private var spotifyDeclined = false
    @State private var spotify = SpotifyAuth.shared
    @State private var whatsNew = WhatsNew.shared
    @State private var settings = SettingsStore.shared
    @State private var autoInviteReady = false
    @State private var updater = Updater.shared
    @State private var updateReady = false
    /** When the last drive ended: its summary is read before a window covers it. */
    @State private var droveUntil = Date.distantPast

    /** After an update, once, on home: what this build brings (also from the settings, over them). */
    private var whatsNewOpen: Bool { whatsNew.state != .closed && !model.running && !showWelcome }

    /** A new version, due to be offered (Updater): on home, nothing else open. */
    private var updateWanted: Bool {
        updater.offered && onboarded && !showWelcome && !model.running && !showSettings && !whatsNewOpen
    }

    private var updateOpen: Bool { updateWanted && updateReady }

    /**
     * Once, for whoever had turned the automatic start off (SettingsStore.autoStartInvite): after the
     * update's notes, on home, nothing else open.
     */
    private var autoInviteWanted: Bool {
        settings.autoStartInvite && !settings.autoStart && onboarded && !showWelcome && !model.running && !showSettings && !whatsNewOpen
            && !updateWanted
    }

    private var autoInviteOpen: Bool { autoInviteWanted && autoInviteReady }

    /** Spotify can only be read through the driver's account on iOS: asked for once, on the home screen. */
    private var askSpotify: Bool {
        !showWelcome && !model.running && !showSettings && spotify.configured && !spotify.connected && !spotifyDeclined && !whatsNewOpen
            && !autoInviteOpen && !updateOpen
    }

    /** Seen already, it comes back only once iOS has answered every reading: some answers come late, and the page would flash by. */
    private var showWelcome: Bool { !model.running && (!onboarded || (permissions.known && !permissions.allGranted)) }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Zen.background.ignoresSafeArea()
                if let pause = model.paused {
                    let allowed = pause.origin == "demo" || permissions.locationEnough
                    DrivePauseButton(label: allowed ? "Reprendre" : "Autoriser la position", width: 200) {
                        if allowed { DriveEngine.shared.resumeDrive() } else { permissions.openSettings() }
                    }
                } else if showWelcome {
                    WelcomeView(returning: onboarded) {
                        onboarded = true
                    }
                    .transition(.asymmetric(insertion: Moves.fade(Moves.fadeIn), removal: Moves.leaving(to: 1.06)))
                    .zIndex(2)
                } else {
                    if model.practicing {
                        // The driving-test practice: its own screen, no small window.
                        PracticeScreen()
                            .transition(Moves.appear(from: 1.04))
                            .zIndex(0)
                    } else {
                        DriveScreen(onOpenSettings: { withAnimation(Moves.glide) { showSettings = true } })
                            .underneath(showSettings ? 1 - settingsPull : 0, width: geo.size.width)
                            .transition(Moves.appear(from: Moves.leaveScale))
                            .zIndex(0)
                    }
                    // The small window's layer must be on screen for iOS to open it over Waze / Maps.
                    if model.running && !model.practicing { PipAnchor().allowsHitTesting(false) }
                    if askSpotify {
                        SpotifyInvite(
                            onConnect: { spotify.connect() },
                            onDecline: { withAnimation(Moves.glide) { spotifyDeclined = true } }
                        )
                        .transition(Moves.card)
                        .zIndex(0.5)
                    }
                    if showSettings {
                        SettingsView(pull: $settingsPull, onBack: closeSettings)
                            .pageEdge()
                            .offset(x: geo.size.width * settingsPull)
                            .transition(.move(edge: .trailing))
                            .zIndex(1)
                    }
                    if whatsNewOpen {
                        WhatsNewWindow(state: whatsNew.state) { whatsNew.close() }
                        .transition(Moves.fade(Moves.fadeIn))
                        .zIndex(3)
                    }
                    if updateOpen, case .available(let version, let notes) = updater.state {
                        UpdateWindow(version: version, summary: Bridge.shared.updateSummary(text: notes), onInstall: { updater.install() }, onLater: { updater.putOff() })
                            .transition(Moves.fade(Moves.fadeIn))
                            .zIndex(3)
                    }
                    if autoInviteOpen {
                        AutoStartInviteWindow { on in
                            settings.autoStartInvite = false
                            if on {
                                settings.autoStart = true
                                MotionStarter.shared.sync()
                            }
                        }
                        .transition(Moves.fade(Moves.fadeIn))
                        .zIndex(3)
                    }
                }
            }
        }
        .animation(Moves.glide, value: showWelcome)
        .animation(Moves.glide, value: model.practicing)
        .animation(Moves.arrive, value: askSpotify)
        .animation(Moves.arrive, value: whatsNewOpen)
        .animation(Moves.arrive, value: autoInviteOpen)
        .animation(Moves.arrive, value: updateOpen)
        .task(id: updateWanted) {
            updateReady = false
            guard updateWanted else { return }
            try? await Task.sleep(nanoseconds: 900_000_000)
            // Just back from a drive: once its summary has left.
            let summaryS = model.lastTrip == nil ? 0 : Double(Cockpit.tripShownMs) / 1_000 + 1 + droveUntil.timeIntervalSinceNow
            if summaryS > 0 { try? await Task.sleep(nanoseconds: UInt64(summaryS * 1_000_000_000)) }
            guard !Task.isCancelled else { return }
            updateReady = true
        }
        .task(id: autoInviteWanted) {
            autoInviteReady = false
            guard autoInviteWanted else { return }
            try? await Task.sleep(nanoseconds: 1_600_000_000)
            guard !Task.isCancelled else { return }
            autoInviteReady = true
        }
        // A drive started meanwhile: the window goes, it does not come back after the drive.
        .onChange(of: model.running) { _, running in
            if running { whatsNew.close() } else { droveUntil = Date() }
        }
        // The practice started from the settings: they go, its screen shows.
        .onChange(of: model.practicing) { _, practicing in
            if practicing { closeSettings() }
        }
        // On home, a moment after it settles (the welcome screen or the way back): the notes of an update.
        .task(id: WhatsNewCue(home: !showWelcome && !model.running && !showSettings && onboarded, active: scenePhase == .active)) {
            guard model.paused == nil && !showWelcome && !model.running && !showSettings && onboarded && scenePhase == .active else { return }
            try? await Task.sleep(nanoseconds: 900_000_000)
            guard !Task.isCancelled else { return }
            await whatsNew.afterUpdate()
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            guard phase == .active else { return }
            // The volume a practice silenced, back if it ended away from the screen (iOS killed Zenith).
            if !model.practicing { PracticeSilence.restore() }
            permissions.refresh()
            guard model.paused == nil else { return }
            DriveEngine.shared.resumeCut()
            MotionStarter.shared.sync()
            Updater.shared.checkIfDue()
            Updater.shared.clearNotice()
            // The sky over the home screen, from where the phone last was.
            SkyWatch.shared.refreshAtHome()
        }
        .task(id: scenePhase) {
            // While in front: a new version never waits.
            while scenePhase == .active && !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 120_000_000_000)
                Updater.shared.checkIfDue()
            }
        }
    }

    private func closeSettings() {
        withAnimation(Moves.glide) {
            showSettings = false
            settingsPull = 0
        }
    }

    /** When to look for an update's notes: home shown, Zenith in front. */
    private struct WhatsNewCue: Equatable {
        let home: Bool
        let active: Bool
    }
}

/**
 * The invitation to connect Spotify, rising over the home screen until connected or declined: iOS
 * lets Zenith see the music only through the driver's own account (not required: some have none).
 */
private struct SpotifyInvite: View {
    let onConnect: () -> Void
    let onDecline: () -> Void

    var body: some View {
        VStack {
            Spacer()
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 10) {
                    Image(systemName: "music.note")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(Color(.sRGB, red: 0x1E / 255, green: 0xD7 / 255, blue: 0x60 / 255, opacity: 1))
                    Text("Ta musique sur l'écran de conduite")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Zen.text)
                }
                Text("Connecte Spotify une fois : titre, pochette, Canvas et commandes pendant la conduite. Apple Music marche déjà sans compte.")
                    .font(.system(size: 14))
                    .foregroundStyle(Zen.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 10) {
                    Text("Pas de Spotify")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(Zen.text.opacity(0.8))
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .glass(Capsule())
                        .tap(shape: Capsule(), sound: .close, action: onDecline)
                    Text("Se connecter")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(.black)
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .glass(Capsule(), color: Color(.sRGB, red: 0x1E / 255, green: 0xD7 / 255, blue: 0x60 / 255, opacity: 1))
                        .tap(shape: Capsule(), sound: .open, glow: PressShade, action: onConnect)
                }
            }
            .padding(18)
            .glass(RoundedRectangle(cornerRadius: 26, style: .continuous))
            .frame(maxWidth: PAGE_MAX_WIDTH)
            .padding(.horizontal, 16)
            .padding(.bottom, 12)
        }
    }
}

/**
 * Once, for whoever had turned the automatic start off: it no longer opens at home, turn it back
 * on? The same glass window as the update's notes (Android's AutoStartInviteWindow).
 */
private struct AutoStartInviteWindow: View {
    let onAnswer: (Bool) -> Void

    var body: some View {
        GlassWindow {
            HStack(spacing: 12) {
                Image(systemName: "car.fill")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 34, height: 34)
                    .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(Color(.sRGB, red: 0x34 / 255, green: 0xC7 / 255, blue: 0x59 / 255, opacity: 1)))
                Text("Démarrage automatique")
                    .font(.system(size: 20, weight: .bold))
                    .foregroundStyle(Zen.text)
            }
            Text("Zenith ne s'ouvre plus tout seul à la maison : quand le téléphone croit être en voiture, il attend maintenant que la voiture roule vraiment avant de se montrer.")
                .font(.system(size: 15))
                .foregroundStyle(Zen.text.opacity(0.8))
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 12)
            Text("Tu l'avais désactivé. Le réactiver ? Zenith se lancera seul dès que tu roules, sans que tu aies à y penser.")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Zen.text)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 10)
            Text("Réactiver")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(.black)
                .frame(maxWidth: .infinity, minHeight: 50)
                .glass(RoundedRectangle(cornerRadius: 18, style: .continuous), color: Color(.sRGB, red: 0x30 / 255, green: 0xD1 / 255, blue: 0x58 / 255, opacity: 1))
                .tap(shape: RoundedRectangle(cornerRadius: 18, style: .continuous), sound: .success, glow: PressShade) { onAnswer(true) }
                .padding(.top, 18)
            Text("Laisser désactivé")
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(Zen.text.opacity(0.85))
                .frame(maxWidth: .infinity, minHeight: 50)
                .glass(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .tap(shape: RoundedRectangle(cornerRadius: 18, style: .continuous), sound: .close) { onAnswer(false) }
                .padding(.top, 10)
        }
    }
}
