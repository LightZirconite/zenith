import SwiftUI
import UIKit

/**
 * The one screen of Zenith (port of DriveScreen.kt). At home the logo breathes over drifting stars;
 * "Démarrer" is a flight through space: a tunnel while the GPS searches, a jump at the first good
 * position (once the roads around it have loaded), and the scene opens like a portal at the flash.
 * Then the drive: tilted map, big speed in its ring, limit sign, music and the buttons, the
 * alerts in the island grown out of the camera ([AlertIsland]), for portrait, landscape, tablets
 * and car screens. Back home, a drive that reached the map leaves its summary a moment. Opened while a drive runs (back from Waze): straight to the
 * map. A drive started from here always flies, even when its first position comes before the
 * screen sees it running (the demo's comes within milliseconds).
 */
struct DriveScreen: View {
    let onOpenSettings: () -> Void

    @State private var model = DriveModel.shared
    @State private var music = MusicCenter.shared
    @State private var settings = SettingsStore.shared
    @State private var updater = Updater.shared
    @State private var crash = CrashGuard.shared
    @Environment(\.scenePhase) private var scenePhase
    /** Light or dark, as the settings' "Apparence" decided at the app's root. */
    @Environment(\.colorScheme) private var scheme

    /** Opened while a drive was already running: no flight. */
    @State private var openedMidDrive: Bool
    /** The flight as it was wanted at Start: an iPhone that gets hot on the way does not change how the drive ends. */
    @State private var flightWanted: Bool
    /** The flags of the drive under way (or of home), as last stored; read through [flight]. */
    @State private var stored: Flight
    /** The phase the sounds last followed. */
    @State private var heardPhase: FlightPhase?
    /** The way back takes the whole screen too: the status bar comes back with home. */
    @State private var homeBound = false
    /** That way back is over. */
    @State private var cameHome = false
    /** Where the driver is, kept after the drive: the globe dives onto it, and the way back leaves from it. */
    @State private var home: GeoPoint?
    /** The scene's portal: 0 closed, 1 open. */
    @State private var portal: Double
    /** Open all the way: the stars behind it can go. */
    @State private var sceneOpen: Bool
    /**
     * The map and the music's video take the phone a moment to build: once Start's movement is over
     * ([Moves.settleMs]), then shown when the map is ready, or [mapWaitMs] later (no network).
     */
    @State private var sceneUp: Bool
    @State private var mapReady = false
    /** What the scene shows, kept once stopped: it fades away as it was, not emptied in front of the driver. */
    @State private var shown = Shown()
    /** Radars (or sections) passed: each sends a band of light down the screen. */
    @State private var passes = 0
    @State private var passFlash = false
    /** When the last radar (or section) was passed, and whether the island still says so. */
    @State private var passedAt: Date?
    @State private var passedRecent = false
    /** Night where the car is (checked every minute): the map and the Canvas dim a little. */
    @State private var night = false
    /** The summary of the drive just ended, shown at home for a moment. */
    @State private var trip: TripRecap?
    @State private var navApps: [NavApp] = []
    /**
     * Landscape: the music has a page of its own (the Canvas whole and the player), opened from the
     * cover in the dock. It closes by itself when the map is needed: an alert, the drive's end.
     */
    @State private var musicPage = false
    /** At rest: all but the speed, the limit and the island is dimmed ([RestWatch]). */
    @State private var resting = false
    @State private var rest = RestWatch()
    /** The music's video is seen playing: the screen stays lit for it. */
    @State private var videoPlays = false

    /** Dimming slowly, so that it is not noticed; back at once. */
    private static let restMs = 2_500

    /** The flight lasts at least this long, even when the position comes at once (demo, warm GPS). */
    fileprivate static let minFlightMs = 2_000
    /** The music steps aside for the flight, but not longer than this if the GPS takes its time. */
    fileprivate static let musicAwayMaxMs = 12_000
    /** A position without a trusted speed (indoors) still lands after this wait. */
    fileprivate static let weakFixWaitMs = 15_000
    /** The map is shown when it is ready, or after this (no network). */
    fileprivate static let mapWaitMs = 1_500
    /** Position locked, the roads around it still loading (slow network): the flight lands anyway after this. */
    fileprivate static let roadsWaitMs = 20_000

    init(onOpenSettings: @escaping () -> Void) {
        self.onOpenSettings = onOpenSettings
        let model = DriveModel.shared
        let flies = SettingsStore.shared.flies
        let landed = model.running && (!flies || model.snapshot?.speedKmh != nil)
        _openedMidDrive = State(initialValue: model.running)
        _flightWanted = State(initialValue: flies)
        _stored = State(initialValue: Flight(running: model.running, landed: landed, flightOver: landed))
        _portal = State(initialValue: landed ? 1 : 0)
        _sceneOpen = State(initialValue: landed)
        _sceneUp = State(initialValue: model.running)
    }

    // MARK: State of the flight

    /**
     * The flags as they stand: reset at once when the drive starts or stops (as Compose's
     * `remember(running)`), before the change is even stored.
     */
    private var flight: Flight {
        stored.running == model.running ? stored
            : stored.next(
                running: model.running,
                openedMidDrive: openedMidDrive,
                speedKnown: model.snapshot?.speedKmh != nil,
                // The animations turned off in the settings (the default): a drive lands at once, the map
                // comes with the first position, and home comes straight back at the stop.
                skipFlight: !flightWanted
            )
    }

    private func change(_ edit: (inout Flight) -> Void) {
        var f = flight
        edit(&f)
        if f != stored { stored = f }
    }

    private var hasFix: Bool { model.snapshot != nil }

    private var fixGood: Bool {
        hasFix && (model.snapshot?.speedKmh != nil || flight.weakFixWaited || model.demo)
    }

    /** The roads around the position are in (or long awaited): the map lands whole. */
    private var roadsOk: Bool { model.demo || model.data.roadsReady || flight.roadsWaited }

    private var phase: FlightPhase {
        guard model.running else { return .idle }
        return flight.landed || (fixGood && roadsOk && flight.minFlightDone) ? .arrive : .search
    }

    /** The demo has no GPS: its satellites lock by themselves during the flight. */
    private var sky: GpsInfo { model.demo ? GpsInfo(used: flight.demoLocked, visible: 9) : model.gps }

    /**
     * From "Démarrer" the map shows where the phone last was while the satellites come (a pale
     * dot), as the big map apps do; the alerts wait for the first real fix.
     */
    private var showMap: Bool { model.running && (hasFix || model.lastKnown != nil) && flight.landed && mapReady }

    private var homeView: HomeView {
        !model.running ? .idle : !flight.landed ? .flight : .drive
    }

    /**
     * Music mode: the Canvas keeps most of the screen (the setting, the default), rising a little
     * more when stopped; with the map first, it rises only when slow. An alert, a section or a road
     * hazard always brings the map back. Where the video does not play, the picture laid over the map
     * ([MusicStill]) is as on the road whatever the speed: painted again only for a track, an alert or
     * the music's page.
     */
    private var focusTarget: Double {
        guard music.media != nil else { return 0 }
        let s = model.snapshot
        let alerting = Cockpit.alerting(s)
        if Fluid.shared.level.movingVideo {
            return Cockpit.music(speedKmh: s?.speedKmh, canvasFirst: settings.canvasFirst, alerting: alerting)
        }
        return settings.canvasFirst && !alerting ? Cockpit.musicOnRoad : 0
    }

    /** What the screen at rest follows, at each snapshot. */
    private var restCue: RestCue {
        RestCue(
            driving: model.running && flight.landed,
            snapshot: model.snapshot,
            allowed: settings.restScreen && !videoPlays && !musicPage && model.gpsOutage == nil
        )
    }

    /** What lies beside the speed, a little dimmed at rest: seen, and there to be touched. */
    private var aside: Double { resting ? RestWatch.sideAlpha : 1 }

    private var shortcutsShown: Bool {
        model.running && flight.landed && !navApps.isEmpty && flight.moment.fullActions
    }

    /** The music's page gives way: no music any more, the drive off the map, or something ahead the map must show. */
    private var pageMustClose: Bool {
        music.media == nil || !(model.running && flight.landed) || Cockpit.alerting(model.snapshot)
    }

    /** Not during a drive: the update would end it. */
    private var updateVersion: String? {
        if !model.running, case .available(let version, _) = updater.state { return version }
        return nil
    }

    // MARK: Screen

    var body: some View {
        cues(driveTimers(timers(screen)))
    }

    private var screen: some View {
        GeometryReader { geo in
            let landscape = geo.size.width > geo.size.height
            let safe = geo.safeAreaInsets
            ZStack(alignment: .top) {
                GeometryReader { full in
                    layers(
                        size: full.size,
                        landscape: landscape,
                        panel: landscape ? panelRect(geo.size, safe) : CGRect(origin: .zero, size: full.size)
                    )
                }
                .ignoresSafeArea()
                if landscape {
                    landscapeLayout(size: geo.size, safe: safe)
                } else {
                    column(size: geo.size)
                    corner(safeTop: safe.top)
                    batteryCorner(height: max(safe.top, 24))
                }
                island(safeTop: safe.top, panel: landscape ? panelRect(geo.size, safe) : nil)
            }
            // The music's page lives across only: upright, the player is on the screen itself.
            .onChange(of: landscape) { _, across in
                if !across { musicPage = false }
            }
        }
        .background(Zen.background.ignoresSafeArea())
        // Seen on its way down to what it touches, and left to it.
        .background(TouchWatch {
            rest.touched()
            if resting { withAnimation(Moves.fadeIn) { resting = false } }
        })
        // The whole drive takes the whole screen: the status bar folds away from Start to home, and
        // Zenith shows the time itself at the top left ([TopStrip]), the battery at the top right.
        .immersiveBars(hidden: model.running || homeBound)
    }

    /**
     * Landscape (the phone across in a holder, a tablet, a car screen), CarPlay-like: a dock of
     * controls down the left, nearest the driver (time, apps, music, Start or Stop), this wide; the
     * scene in a panel with round corners beside it, [panelGap] from the edges.
     */
    fileprivate static let dockWidth: CGFloat = 96
    fileprivate static let panelGap: CGFloat = 8
    fileprivate static let panelRadius: CGFloat = 28
    /** Landscape: where the car sits across the map view, in the middle of its whole part. */
    fileprivate static let landCarX = 0.3
    /** The widths of [Cockpit.Scene] are those of a phone this wide; a wider screen scales them, within reason. */
    private static let sceneWidth: CGFloat = 390

    /**
     * Landscape: the scene's panel on the whole screen, right of the dock. [size] and [safe]: the safe
     * area's size and insets. Only the dock keeps out of the camera's side: the map may go under it.
     */
    private func panelRect(_ size: CGSize, _ safe: EdgeInsets) -> CGRect {
        let width = size.width + safe.leading + safe.trailing
        let height = size.height + safe.top + safe.bottom
        let x = safe.leading + Self.dockWidth
        return CGRect(x: x, y: Self.panelGap, width: width - x - Self.panelGap, height: height - 2 * Self.panelGap)
    }

    /** The island is saying something (approach, slow down, section, passed, why a sound was heard). */
    private var islandUp: Bool {
        guard model.running && flight.landed else { return false }
        let alert = model.snapshot?.alerts.first
        return Cockpit.islandMode(
            alert: alert != nil,
            overLimit: alert?.overLimit == true,
            section: model.snapshot?.section != nil,
            passedAgoMs: passedRecent ? 0 : -1,
            hazard: model.snapshot?.hazard != nil,
            ignored: model.snapshot?.ignored != nil,
            note: model.note != nil
        ) != .idle
    }

    /** The drive as it is, or as it was when it stopped ([shown]). */
    private func sceneContent(landscape: Bool) -> SceneContent {
        guard model.running else { return shown.last }
        shown.last = SceneContent(
            snapshot: model.snapshot,
            radars: model.nearbyRadars,
            zones: model.nearbyZones,
            media: music.media,
            focus: focusTarget,
            page: landscape && musicPage
        )
        return shown.last
    }

    /** Everything drawn across the whole screen, behind and over the column. */
    @ViewBuilder
    private func layers(size: CGSize, landscape: Bool, panel: CGRect) -> some View {
        let f = flight
        let phase = self.phase
        let snapshot = model.snapshot
        ZStack(alignment: .topLeading) {
            // Without the flight, home's sky stays until the scene has opened over it.
            if !f.flightOver || (!flightWanted && !sceneOpen) {
                Starfield(
                    phase: flightWanted ? phase : .idle,
                    gps: sky,
                    onDive: { DispatchQueue.main.async { change { $0.diving = true } } },
                    onLanded: {
                        DispatchQueue.main.async {
                            change { $0.landed = true }
                            // At the boom: the music comes back, low under the chord, then rises.
                            WarpSound.shared.musicBack()
                        }
                    },
                    onGone: { DispatchQueue.main.async { change { $0.flightOver = true } } },
                    comingHome: f.comingHome,
                    home: home,
                    heardAt: { WarpSound.shared.heardAt($0) },
                    light: scheme == .light
                )
                .frame(width: size.width, height: size.height)
                // Back from a drive it is there at once, under the fading scene.
                .transition(.asymmetric(insertion: .identity, removal: Moves.fade(Moves.fadeIn)))
            }
            // The scene (Canvas and map) is built just after Start: the map and the Canvas load during the
            // flight and are there at the arrival, when it opens like a portal from the tunnel's heart.
            if sceneUp {
                let live = sceneContent(landscape: landscape)
                let moving = Fluid.shared.level.movingVideo
                let behind = live.media != nil && moving
                let still = live.media != nil && !moving
                SceneLayer(
                    focus: live.focus,
                    withMusic: behind ? 1 : 0,
                    page: live.page ? 1 : 0,
                    landscape: landscape,
                    size: size,
                    panel: panel,
                    snapshot: live.snapshot,
                    radars: live.radars,
                    zones: live.zones,
                    media: live.media,
                    canvas: settings.canvasShown,
                    dim: night ? Cockpit.nightDim : 1,
                    weather: settings.weatherFx ? SkyWatch.shared.look : .clear,
                    behind: behind,
                    still: still ? stillFade(live, landscape: landscape) : nil,
                    resting: resting,
                    onVideo: { videoPlays = $0 },
                    onReady: { mapReady = true }
                )
                .animation(Moves.drift, value: live.focus)
                .animation(Moves.drift, value: behind)
                .animation(Moves.drift, value: still)
                .animation(Moves.glide, value: live.page)
                .modifier(PortalOpening(portal: portal, running: model.running, flight: flightWanted, size: size))
                if model.running && flightWanted {
                    PortalRing(progress: portal)
                        .frame(width: size.width, height: size.height)
                        .allowsHitTesting(false)
                }
            }
            // At home the weather falls over the stars, fading out before the buttons; not in the tunnel.
            if settings.weatherFx && !model.running && !f.comingHome {
                let look = SkyWatch.shared.look
                WeatherLayer(look: look, strength: look.strength(alerting: false, musicFocus: 0), speedKmh: nil, alerting: false)
                    .frame(width: size.width, height: size.height)
                    .mask { LinearGradient(stops: Fades.mask(Fades.homeWeather), startPoint: .top, endPoint: .bottom) }
                    .transition(.asymmetric(insertion: Moves.fade(Moves.fadeIn), removal: Moves.fade(Moves.fadeOut)))
            }
            // The flight's words, under the globe at the tunnel's heart; "Position verrouillée" a
            // beat, then they rush past the viewer as the jump begins.
            if phase == .search || (phase == .arrive && !f.diving && !f.landed) {
                FlightCaption(gps: sky, demo: model.demo, locked: phase == .arrive, roadsLoading: fixGood && !roadsOk, outage: model.gpsOutage)
                    .padding(.top, size.height * HEART_Y + min(size.width, size.height) * GLOBE_SHARE * 1.75 + 16)
                    .frame(width: size.width, height: size.height, alignment: .top)
                    .allowsHitTesting(false)
                    .transition(.asymmetric(
                        insertion: Moves.fade(Moves.tween(600, delay: 550))
                            .combined(with: AnyTransition.offset(y: size.height / 4).animation(Moves.tween(800, delay: 550))),
                        removal: Moves.fade(Moves.tween(300)).combined(with: Moves.zoom(1.8, Moves.tween(400)))
                    ))
            }
            // Too fast near a radar: a soft red light breathes out of the Dynamic Island.
            DangerGlow(
                on: f.landed && snapshot?.alerts.first?.overLimit == true,
                from: landscape ? Cockpit.mapRoomAcross(panel.size) / 2 : nil
            )
                .frame(width: panel.width, height: panel.height)
                .clipShape(RoundedRectangle(cornerRadius: landscape ? Self.panelRadius : 0, style: .continuous))
                .offset(x: panel.minX, y: panel.minY)
                .frame(width: size.width, height: size.height, alignment: .topLeading)
                .allowsHitTesting(false)
            // Each radar (or section) passed: a band of light sweeps down the screen, as under a gantry.
            KeyframeAnimator(initialValue: 1.0, trigger: passes) { progress in
                RadarPassWave(progress: progress, flash: passFlash)
            } keyframes: { _ in
                KeyframeTrack(\.self) {
                    MoveKeyframe(0.0)
                    LinearKeyframe(1.0, duration: 1.2, timingCurve: Moves.linearOutSlowInCurve)
                }
            }
            .frame(width: size.width, height: size.height)
            .allowsHitTesting(false)
            // At rest, over the map and the scenery; the speed, its limit and the island are drawn above it.
            Color.black
                .opacity(resting ? RestWatch.veil(dark: scheme == .dark) : 0)
                .frame(width: size.width, height: size.height)
                .allowsHitTesting(false)
        }
        .frame(width: size.width, height: size.height)
    }

    /** The music where its video does not play, as the masks would show it ([MusicStill]). */
    private func stillFade(_ live: SceneContent, landscape: Bool) -> StillFade {
        let focus = live.focus
        let map = landscape
            ? within(blendStops(Fades.landMapOverCanvas, Fades.landMapInMusicMode, focus), from: 0, k: Fades.landMapWidth, after: 0)
            : within(blendStops(Fades.mapOverCanvas, Fades.mapInMusicMode, focus), from: 0, k: Fades.mapHeight, after: 0)
        return backdropStill(
            map: map,
            calm: !(live.snapshot?.alerts.isEmpty ?? true),
            focus: live.page ? 1 : focus,
            dim: night ? Cockpit.nightDim : 1,
            fromRight: landscape,
            width: CGFloat(Fades.landCanvasWidth + (Fades.landCanvasWide - Fades.landCanvasWidth) * focus),
            whole: live.page
        )
    }

    /** Upright: banners, home or the speed, music and the bottom bar, within the safe area. [size]: the safe area's. */
    @ViewBuilder
    private func column(size: CGSize) -> some View {
        let f = flight
        let running = model.running
        VStack(spacing: 0) {
            // The chips' room, kept: they sit in the top left corner ([corner]).
            Color.clear.frame(height: 32)
            UpdateBanner(version: updateVersion)
            CrashBanner(report: running ? nil : crash.report)
            homeArea(landscape: false, screen: size)
            Color.clear.frame(height: 12)
            musicCard.opacity(aside)
            tripCard
            let driving = running && f.landed
            let pause = Cockpit.suspendWidth(landscape: false, full: f.moment.fullActions)
            let room = min(min(size.width, PAGE_MAX_WIDTH) - 40, 560)
            HStack(spacing: 8) {
                ActionBar(
                    running: running,
                    driving: driving,
                    full: f.moment.fullActions,
                    navApps: navApps,
                    room: max(0, room - (driving ? pause + 8 : 0)),
                    comingHome: f.comingHome,
                    onOpenSettings: onOpenSettings
                )
                if driving {
                    Image(systemName: "pause.fill")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(Zen.text)
                        .frame(width: pause, height: pause)
                        .glass(Circle())
                        .tap(shape: Circle(), sound: .silent) { DriveEngine.shared.pauseDrive() }
                        .accessibilityLabel("Suspendre")
                        .transition(Moves.appear(delay: Moves.turn(1)))
                }
            }
            .opacity(aside)
            credits
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 12)
        // Upright on a tablet: one column in the middle, not buttons stretched across the screen.
        .frame(maxWidth: PAGE_MAX_WIDTH)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        // The moment changes (stopped, on the road, fast, an alert): everything settles together, softly.
        .animation(Moves.glide, value: f.moment)
        .animation(Moves.glide, value: layoutCue)
    }

    /**
     * Upright, the top right corner, as on the phone's own bar: the battery, in the status bar's room
     * while driving, right of the camera (across, it is in the dock). It steps aside while the alert
     * island is out.
     */
    private func batteryCorner(height: CGFloat) -> some View {
        HStack(spacing: 0) {
            Spacer(minLength: 0)
            if model.running && flight.landed {
                BatteryLabel().transition(Moves.mist())
            }
        }
        .frame(height: height)
        .padding(.trailing, 22)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .ignoresSafeArea(edges: .top)
        .opacity(islandUp ? 0 : 1)
        .animation(Moves.fadeIn, value: islandUp)
        .animation(Moves.fadeIn, value: model.running && flight.landed)
        .opacity(aside)
        .allowsHitTesting(false)
    }

    /**
     * Upright, the top left corner: the time in the status bar's room (folded away
     * while driving), the chips under them, flush with the edge. They step aside while the alert
     * island is out over them.
     */
    private func corner(safeTop: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            TopStrip(visible: model.running && flight.landed)
                .frame(height: max(safeTop, 24))
            StatusChips(running: model.running && flight.landed, gps: model.gps, data: model.data, demo: model.demo, snapshot: model.snapshot)
        }
        .padding(.leading, 18)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .ignoresSafeArea(edges: .top)
        .opacity(islandUp ? 0 : 1)
        .animation(Moves.fadeIn, value: islandUp)
        .opacity(aside)
        .allowsHitTesting(false)
    }

    /**
     * Landscape (phone in a holder across, tablet, car screen), CarPlay-like: the dock of controls
     * on the left, nearest the driver, one under the other: the time and battery, the apps, the
     * music (its cover, and "next" under it), and Start or Stop at the bottom; no player on the
     * scene: the cover opens the music's own page. The scene in a panel beside it, the map by the
     * dock melting into the music's video under the speed, as upright the map melts into it under
     * the speed. Fast or near a radar, the apps fold away and Stop shrinks, as upright. [size] and
     * [safe]: the safe area's size and insets; drawn over the whole screen.
     */
    private func landscapeLayout(size: CGSize, safe: EdgeInsets) -> some View {
        let f = flight
        let running = model.running
        let driving = running && f.landed
        let full = CGSize(width: size.width + safe.leading + safe.trailing, height: size.height + safe.top + safe.bottom)
        let panel = panelRect(size, safe)
        let tile = Cockpit.dockTile(full.height)
        let ring = f.moment.ringAcross(panel.size)
        let room = panel.width * f.moment.roomAcross
        let across = Cockpit.homeAcross(size)
        return ZStack(alignment: .topLeading) {
            // Home has the whole screen: no dock, its words and its buttons at the bottom left.
            homeArea(landscape: true, screen: size)
                .padding(EdgeInsets(top: safe.top, leading: safe.leading, bottom: safe.bottom, trailing: safe.trailing))
                .frame(width: full.width, height: full.height)
            // The speed over the music's side of the panel, as big as the moment asks.
            ZStack { landscapeSpeed(ring: ring) }
                .frame(width: room, height: panel.height)
                .offset(x: panel.maxX - room, y: panel.minY)
            // The music's page: the Canvas whole behind, the player, the speed kept in a corner.
            if musicPage, let media = music.media {
                MusicPage(media: media, snapshot: model.snapshot, speed: model.shownSpeed) { musicPage = false }
                    .frame(width: panel.width, height: panel.height)
                    .clipShape(RoundedRectangle(cornerRadius: Self.panelRadius, style: .continuous))
                    .offset(x: panel.minX, y: panel.minY)
                    .transition(Moves.appear(delay: Moves.turn(2), from: Moves.leaveScale))
            }
            // The chips at the top left of the panel, over the map; aside while the island is out
            // and on the music's page.
            StatusChips(running: driving, gps: model.gps, data: model.data, demo: model.demo, snapshot: model.snapshot)
                .offset(x: panel.minX + 14, y: panel.minY + 12)
                .opacity(islandUp || musicPage ? 0 : 1)
                .animation(Moves.fadeIn, value: islandUp)
                .animation(Moves.glide, value: musicPage)
                .opacity(aside)
                .allowsHitTesting(false)
            ScrollView(.vertical) {
                dock(tile: tile, driving: driving).frame(width: Self.dockWidth)
            }
            .scrollIndicators(.hidden)
            .scrollBounceBehavior(.basedOnSize)
            .allowsHitTesting(driving)
            .opacity(aside)
            .padding(.top, max(safe.top, 6))
            .padding(.bottom, max(safe.bottom, Self.panelGap + 4) + 112)
            .frame(width: Self.dockWidth, height: full.height)
            .offset(x: safe.leading)
            if driving {
                DrivePauseButton(label: "Suspendre", width: Cockpit.suspendWidth(landscape: true, full: f.moment.fullActions)) {
                    DriveEngine.shared.pauseDrive()
                }
                .opacity(aside)
                .padding(.leading, safe.leading + 8)
                .padding(.bottom, max(safe.bottom, Self.panelGap + 4) + 60)
                .frame(width: full.width, height: full.height, alignment: .bottomLeading)
                .transition(Moves.appear(delay: Moves.turn(1), from: Self.dockFrom))
            }
            // Start and the settings at home, wide, at the bottom of its column; driving, the same bar
            // draws in to the foot of the dock and holds Stop.
            ActionBar(
                running: running,
                driving: driving,
                full: f.moment.fullActions,
                navApps: [],
                room: running ? Self.dockWidth - 16 : CGFloat(across.column),
                comingHome: f.comingHome,
                homeHeight: CGFloat(across.bar),
                docked: true,
                onOpenSettings: onOpenSettings
            )
            .opacity(aside)
            .padding(.leading, safe.leading + (running ? 8 : CGFloat(across.margin)))
            .padding(.bottom, running ? max(safe.bottom, Self.panelGap + 4) : safe.bottom + Self.homeFoot(across))
            .frame(width: full.width, height: full.height, alignment: .bottomLeading)
            credits
                .padding(.trailing, safe.trailing + CGFloat(across.margin))
                .padding(.bottom, safe.bottom + Self.homeFoot(across))
                .frame(width: full.width, height: full.height, alignment: .bottomTrailing)
        }
        .frame(width: full.width, height: full.height, alignment: .topLeading)
        .ignoresSafeArea()
        .animation(Moves.glide, value: layoutCue)
        .animation(Moves.glide, value: running)
        .animation(Moves.glide, value: f.moment)
        .animation(Moves.arrive, value: musicPage)
    }

    /** From the bottom of the screen to home's buttons when lying down. */
    private static func homeFoot(_ home: HomeSizes) -> CGFloat { home.low ? 12 : 36 }

    /** The dock's tiles pop in from a little smaller than the rest. */
    private static let dockFrom: CGFloat = 0.75

    /** The landscape dock's tiles, from the top: what to touch, the nearest the driver's hand. */
    private func dock(tile: CGFloat, driving: Bool) -> some View {
        let alerting = Cockpit.alerting(model.snapshot)
        // One Liquid Glass for the dock, as CarPlay's: the tiles flow out of each other as they pop in.
        return GlassEffectContainer(spacing: 4) { VStack(spacing: 0) {
            // In the status bar's room, folded away while driving: the time, the battery under it.
            ZStack {
                if driving { ClockLabel().transition(Moves.mist()) }
            }
            .frame(height: 24)
            if driving {
                BatteryLabel().padding(.top, 4).transition(Moves.mist(delay: Moves.turn(1)))
            }
            Color.clear.frame(height: 14)
            // Driving: the apps, then the music, popping in after the arrival; the apps fold away fast
            // or near a radar, the music moves up.
            if driving && flight.moment.fullActions {
                ForEach(Array(navApps.prefix(2).enumerated()), id: \.element.id) { i, app in
                    AppTile(app: app, size: tile).transition(Moves.appear(delay: Moves.turn(2 + i), from: Self.dockFrom))
                }
            }
            if driving {
                if music.media != nil || music.canFollow {
                    MusicTile(media: music.media, size: tile, open: musicPage) {
                        // Not while the map is needed: the cover says no (silent, a short buzz).
                        if alerting && !musicPage { UiSound.failed() } else { musicPage.toggle() }
                    }
                    .transition(Moves.appear(delay: Moves.turn(4), from: Self.dockFrom))
                }
            }
            Spacer(minLength: 0)
        } }
    }

    /** What changes the layout: those changes glide instead of jumping. */
    private var layoutCue: LayoutCue {
        let running = model.running
        let f = flight
        return LayoutCue(
            view: homeView,
            media: running && f.landed && music.media != nil,
            shortcuts: shortcutsShown,
            update: updateVersion != nil,
            crash: !running && crash.report != nil,
            trip: !running && trip != nil
        )
    }

    /**
     * The alert island, drawn over everything from the very top of the screen: on an iPhone with a
     * Dynamic Island it rests exactly over the camera and grows out of it. Across, in the [panel],
     * over the map.
     */
    @ViewBuilder
    private func island(safeTop: CGFloat, panel: CGRect?) -> some View {
        if model.running && flight.landed {
            let snapshot = model.snapshot
            let progress = snapshot?.alerts.first.map { model.progress($0) } ?? 0
            let ago: Int64 = passedRecent ? passedAt.map { Int64(max(0, Date().timeIntervalSince($0)) * 1_000) } ?? -1 : -1
            GeometryReader { full in
                AlertIsland(
                    snapshot: snapshot,
                    speed: model.shownSpeed,
                    progress: progress,
                    passedAgoMs: ago,
                    passFlash: passFlash,
                    note: model.note,
                    screenWidth: full.size.width,
                    safeTop: safeTop,
                    panel: panel
                )
                // Black like the Dynamic Island it grows out of, by day too.
                .environment(\.colorScheme, .dark)
            }
            .ignoresSafeArea()
            .transition(Moves.fade(Moves.fadeIn))
        }
    }

    /** Home, the flight and the speed swap with a zoom; a little lower than the middle while driving. */
    @ViewBuilder
    private func homeArea(landscape: Bool, screen: CGSize) -> some View {
        let comingHome = flight.comingHome
        ZStack {
            switch homeView {
            case .idle:
                home(landscape: landscape, screen: screen)
                    .transition(.asymmetric(
                        // Back from a drive, home comes out of the distance as the Earth drifts
                        // away; after a flight cut short, as the stars slow down.
                        // Without the flight, home and the speed simply give way to each other.
                        insertion: comingHome ? Moves.homecomingIn : flightWanted ? Moves.cutShortIn : Moves.arriving(delay: Moves.turn(1)),
                        // Start: home rushes past the viewer as the tunnel forms.
                        removal: flightWanted ? Moves.rushPast : Moves.leaving()
                    ))
            case .flight:
                // The flight's words sit under the globe, drawn over the whole screen.
                Color.clear.frame(width: 1, height: 1)
            case .drive:
                if landscape {
                    // In landscape the speed has its own column, beside the map.
                    Color.clear.frame(width: 1, height: 1)
                } else {
                    // As big as the moment asks: small when stopped, the whole width's worth on a fast road.
                    let moment = flight.moment
                    let ring = moment.ring * min(max(screen.width / Self.sceneWidth, 0.85), 1.35)
                    Dashboard(snapshot: model.snapshot, speed: model.shownSpeed, ring: ring, shade: moment == .alert)
                        .animation(Moves.glide, value: ring)
                        .padding(.top, Cockpit.dashboardInset(screen.height))
                        .transition(speedMove)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    /** The speed lands out of the flight; without it, it simply takes home's place. */
    private var speedMove: AnyTransition {
        .asymmetric(insertion: flightWanted ? Moves.landing : Moves.arriving(delay: Moves.turn(1)), removal: Moves.leaving())
    }

    /** Home itself: in the middle upright; across, its words at the bottom left and the logo on the right. */
    @ViewBuilder
    private func home(landscape: Bool, screen: CGSize) -> some View {
        if landscape {
            let sizes = Cockpit.homeAcross(screen)
            HStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 0) {
                    UpdateBanner(version: updateVersion)
                    CrashBanner(report: model.running ? nil : crash.report)
                    Spacer(minLength: 0)
                    HomeName(size: CGFloat(sizes.title))
                    // Too low for both: after a drive, the trip takes the radars line's place.
                    if trip == nil || !sizes.low {
                        RadarsLine(data: model.data)
                            .padding(.top, 4)
                            .padding(.bottom, 6)
                            .transition(Moves.mist())
                    }
                    tripCard
                }
                .frame(width: CGFloat(sizes.column), alignment: .leading)
                .padding(.leading, CGFloat(sizes.margin))
                // Above the bar, drawn by the screen.
                .padding(.bottom, Self.homeFoot(sizes) + CGFloat(sizes.bar) + 14)
                // Over an empty place: its square is larger than the room, only its arc shows.
                Color.clear.overlay { HomeLogo(size: CGFloat(sizes.logo)) }
            }
        } else {
            let sizes = Cockpit.homeUpright(screen)
            VStack(spacing: 0) {
                HomeLogo(size: CGFloat(sizes.logo))
                HomeName(size: CGFloat(sizes.title))
                Color.clear.frame(height: 10)
                RadarsLine(data: model.data)
            }
        }
    }

    @ViewBuilder
    private func landscapeSpeed(ring: CGFloat) -> some View {
        if homeView == .drive && !musicPage {
            Dashboard(snapshot: model.snapshot, speed: model.shownSpeed, ring: ring, shade: flight.moment == .alert)
                .transition(speedMove)
        }
    }

    /** After the arrival, the rest settles in one after the other, from the speed down to the music. */
    @ViewBuilder
    private var musicCard: some View {
        if model.running && flight.landed, music.media != nil || music.canFollow {
            // Nothing plays yet: the same strip says to start the music, then gives way to the player.
            ZStack {
                if let media = music.media {
                    MediaBar(media: media, form: flight.moment.player).transition(Moves.appear())
                } else {
                    MusicPrompt(compact: flight.moment.player != .big).transition(Moves.appear())
                }
            }
            .animation(Moves.glide, value: music.media == nil)
            .transition(.asymmetric(
                insertion: Moves.arriving(delay: Moves.turn(3)).combined(with: Moves.rise(0.33, Moves.arrive.delay(Moves.turn(3)))),
                removal: Moves.leaving()
            ))
        }
    }

    /** Back from a drive that reached the map: its summary, just above Start, until it fades or is touched. */
    @ViewBuilder
    private var tripCard: some View {
        if !model.running, let trip {
            TripCard(trip: trip) { self.trip = nil }
                .padding(.bottom, 10)
                .transition(Moves.appear(delay: flight.comingHome ? 0.8 : Moves.turn(3)))
        }
    }

    /** The map's credits, one short line at the very bottom of home (the licence wants them there). */
    @ViewBuilder
    private var credits: some View {
        if !model.running {
            Text(verbatim: "© OpenStreetMap · OpenMapTiles · OpenFreeMap")
                .font(.system(size: 11))
                .foregroundStyle(Ink.mist.opacity(0.55))
                .lineLimit(1)
                .padding(.top, 10)
                .transition(Moves.bottom(late: flight.comingHome))
        }
    }

    // MARK: Timers and sounds

    private func timers<V: View>(_ content: V) -> some View {
        content
            // Built once Start's movement is over, taken down once home is in place.
            .task(id: model.running) {
                if model.running {
                    if !sceneUp, await Self.pause(Moves.settleMs) { sceneUp = true }
                } else if sceneUp {
                    if await Self.pause((flightWanted ? CLOSE_MS : 0) + Moves.settleMs) { sceneUp = false }
                }
            }
            .task(id: sceneUp) {
                mapReady = false
                guard sceneUp else { return }
                if await Self.pause(Self.mapWaitMs) { mapReady = true }
            }
            .task(id: model.running) {
                guard model.running else { return }
                if await Self.pause(Self.minFlightMs) { change { $0.minFlightDone = true } }
            }
            // Indoors or in a deep street the speed may stay unknown: the map comes anyway after a while.
            .task(id: [model.running, hasFix]) {
                guard model.running && hasFix else { return }
                if await Self.pause(Self.weakFixWaitMs) { change { $0.weakFixWaited = true } }
            }
            // Locked on: the flight stays in the tunnel while the roads around load, so the map
            // lands whole (limits and radars on the road); offline, it does not wait forever.
            .task(id: [model.running, fixGood]) {
                guard model.running && fixGood else { return }
                if await Self.pause(Self.roadsWaitMs) { change { $0.roadsWaited = true } }
            }
            .task(id: [model.running, model.demo]) {
                while model.running && model.demo && flight.demoLocked < 4 {
                    guard await Self.pause(650) else { return }
                    change { $0.demoLocked += 1 }
                }
            }
            .task(id: flight.comingHome) {
                guard flight.comingHome else { return }
                homeBound = true
                if await Self.pause(HOMECOMING_MS) { cameHome = true }
                homeBound = false
            }
            // A long search (indoors, cold GPS): the music does not wait for the jump.
            .task(id: phase) {
                guard phase == .search, await Self.pause(Self.musicAwayMaxMs) else { return }
                WarpSound.shared.musicBack()
            }
    }

    /** The drive's own clocks: night, the island's "Radar passé", the summary back home. */
    private func driveTimers<V: View>(_ content: V) -> some View {
        content
            // At night where the car is, the map and the Canvas dim a little (checked every minute).
            .task(id: [model.running, hasFix]) {
                guard model.running && hasFix else {
                    night = false
                    return
                }
                while model.running {
                    if let position = model.snapshot?.position {
                        let dark = Cockpit.isNight(position)
                        if dark != night { night = dark }
                    }
                    guard await Self.pause(60_000) else { return }
                }
            }
            // A radar passed: the island says so a moment, then folds back.
            .task(id: passes) {
                guard passes > 0 else { return }
                passedRecent = true
                if await Self.pause(Int(Cockpit.islandPassedMs) + 50) { passedRecent = false }
            }
            // The summary of the drive fades after a while.
            .task(id: trip) {
                guard trip != nil else { return }
                if await Self.pause(Int(Cockpit.tripShownMs)) { trip = nil }
            }
    }

    private func cues<V: View>(_ content: V) -> some View {
        let sound = SoundCue(phase: phase, flightOver: flight.flightOver)
        return content
            .onChange(of: model.running) { _, running in
                // Home wakes up again after each drive.
                if running {
                    DriveScreen.homeAwake = false
                    cameHome = false
                }
                let f = flight
                stored = f
                if !running { openedMidDrive = false }
                // A drive that reached the map: its summary at home; a flight cut short says nothing.
                trip = !running && f.reachedMap ? model.lastTrip : nil
            }
            .task(id: sound) { await playFlight(sound) }
            // Each satellite locked during the search: a soft "tac", higher each time.
            .onChange(of: LockCue(used: sky.used, phase: phase), initial: true) { _, cue in
                let n = min(cue.used, 4)
                guard cue.phase == .search, n > flight.heardLocks, !model.practicing else { return }
                change { $0.heardLocks = n }
                WarpSound.shared.lock(n)
            }
            .onChange(of: model.snapshot?.position, initial: true) { _, position in
                if let position { home = position }
            }
            // The whole screen follows the moment ([Cockpit.Scene]). Upright: stopped, a small speed
            // and a big player; on the road, the speed grows and the player thins; fast or near a
            // radar, the speed, one line of music and a small Stop. Across: the speed grows and comes
            // toward the middle, then the dock keeps only the music and a small Stop.
            .onChange(of: MomentCue(speed: model.snapshot?.speedKmh, alerting: Cockpit.alerting(model.snapshot)), initial: true) { _, cue in
                change {
                    $0.moment = Cockpit.scene(speedKmh: cue.speed, alerting: cue.alerting, was: $0.moment)
                }
            }
            .onChange(of: pageMustClose) { _, close in
                if close { musicPage = false }
            }
            .onChange(of: PortalCue(running: model.running, showMap: showMap), initial: true) { _, cue in
                movePortal(cue)
            }
            .onChange(of: model.snapshot) { _, snapshot in
                guard let event = snapshot?.events.first(where: { $0.kind == .passed || $0.kind == .sectionEnded }) else { return }
                passFlash = event.wouldFlash
                passedAt = Date()
                passes += 1
            }
            .onChange(of: scenePhase, initial: true) { _, scene in
                if scene == .active {
                    navApps = NavApp.installed()
                    NavAppIcons.shared.load(navApps)
                }
                // Zenith left during the flight: the music comes back at once.
                if scene == .background { WarpSound.shared.musicNow() }
            }
            .onChange(of: NavAppsGone.shared.labels) { navApps = NavApp.installed() }
            // Ten seconds of sound to compute: only for whoever has the flight.
            .onChange(of: flightWanted, initial: true) { _, flies in if flies { WarpSound.shared.prepare() } }
            .onChange(of: FlightCue(flies: settings.flies, free: !model.running && (!flight.comingHome || cameHome)), initial: true) { _, cue in
                if cue.free { flightWanted = cue.flies }
            }
            // At rest: on battery with nothing to watch; lit again before an alert, or at the first touch,
            // which still does what it does.
            .onChange(of: restCue, initial: true) { _, cue in follow(cue) }
            .onDisappear { WarpSound.shared.release() }
    }

    /**
     * The flight's sounds, at the same moments as on Android: the engines and the hum at Start, the
     * lock-on, jump and boom in one sound (the pictures follow it), the way back at the stop.
     */
    private func playFlight(_ cue: SoundCue) async {
        let sound = WarpSound.shared
        let before = heardPhase
        heardPhase = cue.phase
        // The driving-test practice has its own screen and no sound: this one, leaving, stays quiet.
        guard !model.practicing, model.paused == nil else { return }
        if cue.phase == .search && !cue.flightOver {
            if before == .idle {
                sound.musicAway()
                sound.engage()
                guard await Self.pause(ENGAGE_MS - 600) else { return }
            }
            sound.startHum()
        } else if cue.phase == .arrive && before == .search {
            sound.arrive()
            sound.fadeHum(ms: 400)
        } else {
            if cue.phase == .idle {
                sound.musicNow()
                if flight.comingHome { sound.homecoming() }
            }
            sound.fadeHum()
        }
    }

    /**
     * The arrival: the whole scene opens like a portal from the heart of the tunnel at the flash,
     * rushing in from a zoom, with a shock ring. At the stop it steps back and fades into the stars.
     * Without the flight there is no tunnel to open from: the scene settles into place over the stars.
     */
    private func movePortal(_ cue: PortalCue) {
        if cue.showMap {
            withAnimation(flightWanted ? Moves.tween(PORTAL_MS) : Moves.drift) {
                portal = 1
            } completion: {
                if model.running { sceneOpen = true }
            }
        } else if cue.running {
            guard !sceneOpen else { return }
            var still = Transaction()
            still.disablesAnimations = true
            withTransaction(still) { portal = 0 }
        } else {
            sceneOpen = false
            withAnimation(flightWanted ? Moves.tween(CLOSE_MS) : Moves.glide) { portal = 0 }
        }
    }

    /** The screen dims or lights up; the demo shows it on the charger too. */
    private func follow(_ cue: RestCue) {
        let free = model.demo || UIDevice.current.batteryState == .unplugged
        let next = cue.driving && rest.update(cue.snapshot, allowed: cue.allowed && free, demo: model.demo)
        guard next != resting else { return }
        withAnimation(next ? Moves.tween(Self.restMs) : Moves.fadeIn) { resting = next }
    }

    fileprivate static func pause(_ ms: Int) async -> Bool {
        do {
            try await Task.sleep(nanoseconds: UInt64(max(ms, 0)) * 1_000_000)
            return true
        } catch {
            return false
        }
    }
}

// MARK: - Flight state

extension DriveScreen {
    /** What the middle of the drive screen shows: home, the flight while the GPS searches, the speed. */
    fileprivate enum HomeView { case idle, flight, drive }

    /** The flags of one drive (or of home between two), all reset at each start and stop. */
    fileprivate struct Flight: Equatable {
        var running: Bool
        var landed = false
        var flightOver = false
        /** The jump itself has begun: the flight's words rush past. */
        var diving = false
        var minFlightDone = false
        var weakFixWaited = false
        var roadsWaited = false
        var demoLocked = 0
        var heardLocks = 0
        /** The moment the screen is laid out for. */
        var moment = Cockpit.Scene.stopped
        /** A drive that had reached the map just ended, with the animations on: the way back, the arrival backwards. */
        var comingHome = false
        /** A drive that had reached the map just ended, animations or not: its summary shows. */
        var reachedMap = false

        /**
         * The flags for a drive that just started or stopped ([now]); a flight cut short only lets the
         * tunnel slow down, and without the animations ([skipFlight]) the stop has no way back either.
         */
        func next(running now: Bool, openedMidDrive: Bool, speedKnown: Bool, skipFlight: Bool) -> Flight {
            let landed = now && (skipFlight || openedMidDrive && speedKnown)
            let reached = !now && running && self.landed
            return Flight(running: now, landed: landed, flightOver: landed, comingHome: reached && !skipFlight, reachedMap: reached)
        }
    }

    /** What the flight's sounds follow. */
    fileprivate struct SoundCue: Equatable {
        let phase: FlightPhase
        let flightOver: Bool
    }

    /** Satellites locked during the search, one "tac" each. */
    fileprivate struct LockCue: Equatable {
        let used: Int
        let phase: FlightPhase
    }

    /** The flight in the settings, taken up only while nothing of it can show. */
    fileprivate struct FlightCue: Equatable {
        let flies: Bool
        let free: Bool
    }

    /** What the screen at rest follows. */
    fileprivate struct RestCue: Equatable {
        let driving: Bool
        let snapshot: Snapshot?
        let allowed: Bool
    }

    /** What the moment of the screen follows: the speed and what is ahead. */
    fileprivate struct MomentCue: Equatable {
        let speed: Int?
        let alerting: Bool
    }

    /** What the scene is made of. */
    fileprivate struct SceneContent {
        var snapshot: Snapshot?
        var radars: [RadarInfo] = []
        var zones: [ZoneInfo] = []
        var media: MediaInfo?
        var focus = 0.0
        var page = false
    }

    /** The last [SceneContent] of the drive; a class, so keeping it redraws nothing. */
    fileprivate final class Shown {
        var last = SceneContent()
    }

    /** What opens or closes the scene's portal. */
    fileprivate struct PortalCue: Equatable {
        let running: Bool
        let showMap: Bool
    }

    /** What changes the column's layout: those changes glide instead of jumping. */
    fileprivate struct LayoutCue: Equatable {
        let view: HomeView
        let media: Bool
        let shortcuts: Bool
        let update: Bool
        let crash: Bool
        let trip: Bool
    }
}

// MARK: - Look and motion

extension DriveScreen {
    /** The drive screen's colours (iOS system colours, as on Android). */
    enum Ink {
        static let red = hex(0xFF453A)
        static let orange = hex(0xFF9F0A)
        static let green = hex(0x32D74B)
        static let blue = hex(0x3D8BFF)
        static let yellow = hex(0xFFD60A)
        /** "Arrêter", in a red soft enough to sit quietly on glass. */
        static let stopRed = hex(0xFF6961)
        static let dim = Zen.dim
        /** iOS's label grey (light or dark, [Zen]), as an opacity of it: secondary text is [label]. */
        static let mist = Zen.text
        static let label = Zen.secondary
        /** Under "Ralentis". */
        static let paleRed = hex(0xFFE1DC)

        static func hex(_ rgb: UInt32) -> Color {
            Color(
                .sRGB,
                red: Double((rgb >> 16) & 0xFF) / 255,
                green: Double((rgb >> 8) & 0xFF) / 255,
                blue: Double(rgb & 0xFF) / 255,
                opacity: 1
            )
        }

        /** Speed digits: the text color (white by night, black by day), orange just under the limit, red above it. */
        static func speed(_ speedKmh: Int?, _ limitKmh: Int?) -> Color {
            guard let speedKmh, let limitKmh else { return Zen.text }
            if speedKmh > limitKmh { return red }
            if speedKmh >= limitKmh - 3 { return orange }
            return Zen.text
        }
    }

    /** Numbers as the driver reads them. */
    enum Words {
        static func distance(_ m: Double) -> String {
            let (number, unit) = distanceParts(m)
            return "\(number) \(unit)"
        }

        /** "380" and "m", "1,2" and "km": the number big, the unit small. */
        static func distanceParts(_ m: Double) -> (String, String) {
            if m < 1_000 { return ("\(Int((m / 10).rounded()) * 10)", "m") }
            return (String(format: "%.1f", m / 1_000).replacingOccurrences(of: ".", with: ","), "km")
        }

        /** How fresh the radars are: "à jour à 15:35", "à jour hier à 15:35", "à jour le 31/10". */
        static func updated(_ date: Date) -> String {
            let calendar = Calendar.current
            if calendar.isDateInToday(date) { return "à jour à \(clock.string(from: date))" }
            if calendar.isDateInYesterday(date) { return "à jour hier à \(clock.string(from: date))" }
            return "à jour le \(dayMonth.string(from: date))"
        }

        private static let clock: DateFormatter = {
            let f = DateFormatter()
            f.locale = Locale(identifier: "fr_FR")
            f.dateFormat = "HH:mm"
            return f
        }()

        private static let dayMonth: DateFormatter = {
            let f = DateFormatter()
            f.locale = Locale(identifier: "fr_FR")
            f.dateFormat = "dd/MM"
            return f
        }()

        static func thousands(_ n: Int) -> String {
            let digits = String(n.magnitude)
            var out = ""
            for (i, c) in digits.enumerated() {
                if i > 0 && (digits.count - i) % 3 == 0 { out.append(" ") }
                out.append(c)
            }
            return n < 0 ? "-" + out : out
        }
    }

    /** The map's and the Canvas's shares of the screen, and the fades between them. */
    fileprivate enum Fades {
        /** The map's height, as a share of the screen: lower than where it visibly ends, for its faint tail. */
        static let mapHeight: CGFloat = 0.8
        /** Landscape: the map's width, as a share of the panel, from its left by the dock; it melts away under the speed. */
        static let landMapWidth: CGFloat = 0.66
        /** Landscape: the Canvas's width from the panel's right edge, under the speed; wider in music mode. */
        static let landCanvasWidth: Double = 0.62
        static let landCanvasWide: Double = 0.85

        /** No mask: the map whole (no music). Same number of stops as the others, to blend between them. */
        static let mapWhole: [FadeStop] = [(0, 1), (0.35, 1), (0.45, 1), (0.575, 1), (0.7, 1), (0.8, 1), (0.925, 1), (1, 1)]
        /**
         * With music, the map's opacity along its height: the crossfade with the Canvas sits where the
         * old fade was (half and half near the middle of the screen), then a long faint tail lower down.
         */
        static let mapOverCanvas: [FadeStop] = [(0, 1), (0.35, 1), (0.45, 0.85), (0.575, 0.55), (0.7, 0.3), (0.8, 0.15), (0.925, 0.05), (1, 0)]
        /** Music mode: the map keeps only the top of the screen, the Canvas takes the rest. */
        static let mapInMusicMode: [FadeStop] = [(0, 1), (0.15, 1), (0.25, 0.6), (0.33, 0.35), (0.42, 0.18), (0.52, 0.08), (0.65, 0.02), (1, 0)]
        /** The weather's: none across the width (portrait). */
        static let across: [FadeStop] = [(0, 1), (1, 1)]
        /** At home the weather fades out before the Start button and the credits. */
        static let homeWeather: [FadeStop] = [(0, 1), (0.5, 0.85), (0.75, 0.35), (0.9, 0), (1, 0)]
        /** Landscape, the map's opacity across its width: alone, it fades into the background under the speed (on its right). */
        static let landMapAlone: [FadeStop] = [(0, 1), (0.62, 1), (0.78, 0.65), (0.9, 0.25), (1, 0)]
        /** Landscape with music: the crossfade with the Canvas starts a little earlier. */
        static let landMapOverCanvas: [FadeStop] = [(0, 1), (0.52, 1), (0.7, 0.55), (0.86, 0.18), (1, 0)]
        /** Landscape music mode: the map keeps the left, the Canvas comes in from the right. */
        static let landMapInMusicMode: [FadeStop] = [(0, 1), (0.32, 1), (0.52, 0.45), (0.72, 0.12), (1, 0)]

        /** Alone, the map fades into the black where it always did (62 % of the screen), black below. */
        static let mapAlone: [Gradient.Stop] = [
            shade(0.45, 0), shade(0, 0.093), shade(0, 0.326), shade(0.35, 0.48), shade(0.75, 0.62), shade(1, 0.775), shade(1, 1),
        ]
        /** With music: darker only under the chips at the top, a light veil for the speed; the mask does the rest. */
        static let mapOverMusic: [Gradient.Stop] = [shade(0.45, 0), shade(0, 0.093), shade(0.1, 0.35), shade(0.3, 1)]
        /** Landscape: a darker band only under the chips at the top. */
        static let landMapShade: [Gradient.Stop] = [shade(0.45, 0), shade(0, 0.14), shade(0.2, 1)]

        static func shade(_ alpha: Double, _ at: CGFloat) -> Gradient.Stop {
            Gradient.Stop(color: Zen.background.opacity(alpha), location: at)
        }

        /** A fade's stops as a mask gradient. */
        static func mask(_ stops: [FadeStop]) -> [Gradient.Stop] {
            stops.map { Gradient.Stop(color: Color.black.opacity(min(max($0.opacity, 0), 1)), location: $0.at) }
        }
    }
}

// MARK: - Scene

extension DriveScreen {
    /**
     * The music's ambience from the bottom (the Canvas, else the blurred cover) under the tilted map,
     * which melts into it: alone, the map fades into the black where it always did; with music, a
     * few of its lines stay faint over the Canvas lower down. Animated through [focus] (music mode),
     * [withMusic] and [page] (landscape, the music's page: the Canvas takes the whole panel, the map
     * and the weather fade out). It opens and leaves as one picture ([PortalOpening]).
     */
    fileprivate struct SceneLayer: View, Animatable {
        var focus: Double
        var withMusic: Double
        var page: Double
        let landscape: Bool
        let size: CGSize
        /** Where the scene is drawn: the whole screen upright, a panel right of the dock across. */
        let panel: CGRect
        let snapshot: Snapshot?
        let radars: [RadarInfo]
        let zones: [ZoneInfo]
        let media: MediaInfo?
        let canvas: Bool
        /** 1 by day; at night the map and the Canvas dim a little (core Daylight). */
        let dim: Double
        /** The weather over the map (SkyWatch); clear when the setting is off. */
        let weather: SkyLook
        /** The music moves behind the map; without it, the map needs no fade of its own. */
        let behind: Bool
        /** The music where its video does not play, laid over the map; nil: none. */
        let still: StillFade?
        /** The screen is at rest: the map moves half as often. */
        let resting: Bool
        /** The video is seen playing, or not any more. */
        let onVideo: (Bool) -> Void
        /** The map is ready to be shown. */
        let onReady: () -> Void

        var animatableData: AnimatablePair<AnimatablePair<Double, Double>, Double> {
            get { AnimatablePair(AnimatablePair(focus, withMusic), page) }
            set {
                focus = newValue.first.first
                withMusic = newValue.first.second
                page = newValue.second
            }
        }

        var body: some View {
            // Landscape: the scene is a panel right of the dock, its corners round, as on a car's screen.
            let shape = RoundedRectangle(cornerRadius: landscape ? DriveScreen.panelRadius : 0, style: .continuous)
            ZStack(alignment: .topLeading) {
                scene(panel.size)
                    .frame(width: panel.width, height: panel.height)
                    .clipShape(shape)
                    .overlay {
                        if landscape { shape.strokeBorder(Zen.text.opacity(0.14), lineWidth: 0.75).allowsHitTesting(false) }
                    }
                    .offset(x: panel.minX, y: panel.minY)
            }
            .frame(width: size.width, height: size.height, alignment: .topLeading)
        }

        /** The Canvas, the map and the weather, in a room of [room]. */
        @ViewBuilder
        private func scene(_ room: CGSize) -> some View {
            ZStack(alignment: .topLeading) {
                if let media, behind || withMusic > 0.001 {
                    // Landscape: the panel's right part only (the 9:16 video less cropped), under the
                    // speed, a little wider in music mode; its fade is the map's in reverse, so the
                    // two always add up. On the music's page it takes the whole panel.
                    let wide = Fades.landCanvasWidth + (Fades.landCanvasWide - Fades.landCanvasWidth) * focus
                    let share = CGFloat(wide + (1 - wide) * page)
                    MusicBackdrop(
                        media: media,
                        canvas: canvas,
                        // An alert on screen: the music steps back.
                        calm: !(snapshot?.alerts.isEmpty ?? true),
                        focus: max(focus, page),
                        fromRight: landscape,
                        whole: page,
                        onVideo: onVideo
                    )
                    .frame(width: landscape ? room.width * share : room.width, height: room.height)
                    .frame(width: room.width, height: room.height, alignment: landscape ? .trailing : .center)
                    .opacity(dim)
                    .animation(Moves.tween(2_000), value: dim)
                }
                // The car where it always was on screen, the map now taller; in landscape a little
                // low, to see far ahead in the short height, in the middle of the map's whole part.
                DriveMap(
                    snapshot: snapshot,
                    radars: radars,
                    zones: zones,
                    carAt: landscape ? 0.62 : 0.28 / Double(Fades.mapHeight),
                    carX: landscape ? DriveScreen.landCarX : 0.5,
                    lastKnown: DriveModel.shared.lastKnown,
                    resting: resting,
                    melt: melt,
                    onReady: onReady
                )
                    .overlay { MapShade(shade: shade, melt: melt, edge: landscape) }
                    .frame(
                        width: landscape ? room.width * Fades.landMapWidth : room.width,
                        height: landscape ? room.height : room.height * Fades.mapHeight
                    )
                    // Landscape: by the dock, melting away under the speed.
                    .frame(width: room.width, alignment: landscape ? .leading : .center)
                    .opacity(dim * (1 - page))
                    .animation(Moves.tween(2_000), value: dim)
                // The weather falls on the map only, masked like it: never over the Canvas, the speed
                // or the buttons; an alert or music mode pushes it back (core Sky.strength).
                let alerting = !(snapshot?.alerts.isEmpty ?? true) || snapshot?.section != nil
                // In steps of 5 %: music mode animates every frame, the weather needs not follow each one.
                let strength = (weather.strength(alerting: alerting, musicFocus: focus) * 20).rounded() / 20
                WeatherLayer(look: weather, strength: strength, speedKmh: snapshot?.speedKmh, alerting: alerting)
                    .mask { weatherMask }
                    .frame(
                        width: landscape ? room.width * Fades.landMapWidth : room.width,
                        height: landscape ? room.height : room.height * Fades.mapHeight
                    )
                    .frame(width: room.width, alignment: landscape ? .leading : .center)
                    .opacity(1 - page)
                if let still {
                    MusicStill(art: media?.art, fade: still)
                        .frame(width: room.width, height: room.height)
                        .transition(.asymmetric(insertion: .identity, removal: Moves.fade(Moves.fadeIn)))
                }
            }
            .frame(width: room.width, height: room.height, alignment: .topLeading)
        }

        private var shade: [Gradient.Stop] {
            if landscape { return Fades.landMapShade }
            return behind || still != nil ? Fades.mapOverMusic : Fades.mapAlone
        }

        /** The map's own fade into the music that moves behind it: along its height upright, across its width in landscape. */
        private var melt: MapMelt? {
            guard withMusic > 0.001 else { return nil }
            return MapMelt(
                across: landscape,
                stops: landscape
                    ? blendStops(Fades.landMapAlone, blendStops(Fades.landMapOverCanvas, Fades.landMapInMusicMode, focus), withMusic)
                    : blendStops(Fades.mapWhole, blendStops(Fades.mapOverCanvas, Fades.mapInMusicMode, focus), withMusic)
            )
        }

        /** The weather's fade: the map's over the Canvas, so it is gone before the speed and the music. */
        private var weatherMask: some View {
            let down = landscape ? Fades.mapWhole : blendStops(Fades.mapOverCanvas, Fades.mapInMusicMode, focus)
            let across = landscape ? blendStops(Fades.landMapOverCanvas, Fades.landMapInMusicMode, focus) : Fades.across
            return LinearGradient(stops: Fades.mask(down), startPoint: .top, endPoint: .bottom)
                .mask {
                    LinearGradient(stops: Fades.mask(across), startPoint: .leading, endPoint: .trailing)
                }
        }
    }

    /**
     * The shade over the map, melting with it ([melt]) into the music. With no music behind it, the map
     * needs no fade: lying down ([edge]) the plain background is laid over its side instead, a mask
     * being drawn aside for every image. Drawn once, then again only as the fade moves.
     */
    fileprivate struct MapShade: View {
        let shade: [Gradient.Stop]
        let melt: MapMelt?
        let edge: Bool

        var body: some View {
            Canvas { ctx, size in
                let all = Path(CGRect(origin: .zero, size: size))
                let right = CGPoint(x: size.width, y: 0), bottom = CGPoint(x: 0, y: size.height)
                ctx.fill(all, with: .linearGradient(Gradient(stops: shade), startPoint: .zero, endPoint: bottom))
                if let melt {
                    ctx.blendMode = .destinationIn
                    ctx.fill(all, with: .linearGradient(Gradient(stops: Fades.mask(melt.stops)), startPoint: .zero, endPoint: melt.across ? right : bottom))
                } else if edge {
                    let cover = Fades.landMapAlone.map { Fades.shade(1 - $0.opacity, $0.at) }
                    ctx.fill(all, with: .linearGradient(Gradient(stops: cover), startPoint: .zero, endPoint: right))
                }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }

    /**
     * The scene opens and leaves as one picture: at the arrival like a portal from the tunnel's heart,
     * without the flight ([flight] off) settling in as it fades; at the stop it steps back and fades.
     * Apart from [SceneLayer], whose map, video and masks need not be worked out again at each image.
     */
    fileprivate struct PortalOpening: ViewModifier, Animatable {
        var portal: Double
        let running: Bool
        let flight: Bool
        let size: CGSize

        var animatableData: Double {
            get { portal }
            set { portal = newValue }
        }

        @ViewBuilder
        func body(content: Content) -> some View {
            let k = portal
            let scale = !running ? 0.94 + 0.06 * k : flight ? 1.35 - 0.35 * k : 1.05 - 0.05 * k
            // Never quite 0 while it loads: iOS draws nothing of a view at 0, not even the map's first picture.
            let alpha = running && flight ? (k <= 0 ? 0.01 : 1) : max(k, 0.01)
            let moved = content.scaleEffect(CGFloat(scale)).opacity(alpha)
            // A mask is drawn aside for every image of the drive: only with the flight, which needs it.
            if flight { moved.mask { portalMask(k) } } else { moved }
        }

        /** Shows the scene through a circle around the tunnel's heart, with a soft rim; open: no mask. */
        @ViewBuilder
        private func portalMask(_ progress: Double) -> some View {
            if running && flight && progress < 1 {
                let r = CGFloat(min(max(progress * 1.15, 0.001), 1.15))
                RadialGradient(
                    stops: [
                        Gradient.Stop(color: .black, location: 0),
                        Gradient.Stop(color: .black, location: min(r * 0.82, 1)),
                        Gradient.Stop(color: .clear, location: min(r, 1)),
                    ],
                    center: UnitPoint(x: 0.5, y: HEART_Y),
                    startRadius: 0,
                    endRadius: hypot(size.width, size.height)
                )
            } else {
                Rectangle()
            }
        }
    }

    /** The shock ring of the arrival, following the portal frame by frame. */
    fileprivate struct PortalRing: View, Animatable {
        var progress: Double
        var animatableData: Double {
            get { progress }
            set { progress = newValue }
        }

        var body: some View { ShockRing(progress: progress) }
    }
}

// MARK: - Home

extension DriveScreen {
    /** Home has already woken up (its glow bloomed, its radars counted) since the app opened or the last drive. */
    nonisolated(unsafe) private static var homeAwake = false

    /** Home's logo, big, breathing with a red glow. */
    fileprivate struct HomeLogo: View {
        let size: CGFloat
        /** Home wakes up (the app opens, a drive ends): the red glow blooms wide and settles. */
        @State private var bloom = DriveScreen.homeAwake ? 0.0 : 1.0

        /** [breath]: 0 drawn in, 1 out. */
        private func logo(_ breath: Double) -> some View {
            // The drawing leaves a margin for the icon's masks: the box is lower than the
            // picture, which spills over it evenly, so the name sits close under the arc.
            ZStack {
                Circle()
                    .fill(RadialGradient(colors: [Ink.red, Ink.red.opacity(0)], center: .center, startRadius: 0, endRadius: size * 0.4))
                    .frame(width: size * 0.8, height: size * 0.8)
                    .opacity(0.10 + 0.18 * breath + 0.35 * bloom)
                    .scaleEffect((0.96 + 0.08 * breath) * (1 + 0.7 * bloom))
                ZenithLogo()
                    .frame(width: size, height: size)
                    .scaleEffect(0.96 + 0.08 * breath)
            }
            .frame(height: size * 0.72)
        }

        var body: some View {
            Group {
                if Fluid.shared.level.idleMoves {
                    PhaseAnimator([0.0, 1.0]) { logo($0) } animation: { _ in Moves.tween(2_200) }
                } else {
                    logo(0.5)
                }
            }
            // The arc alone, not the empty square round it.
            .contentShape(Circle().inset(by: size * 0.06))
            // Hidden: a long press on the logo starts the simulated drive.
            .onLongPressGesture {
                UiSound.play(.success, long: true)
                DriveEngine.shared.start(origin: .demo)
            }
            .onAppear {
                withAnimation(Moves.tween(1_600).delay(0.6)) { bloom = 0 }
            }
        }
    }

    fileprivate struct HomeName: View {
        let size: CGFloat

        var body: some View {
            Text("Zenith")
                .font(.system(size: size, weight: .bold))
                .tracking(-size / 44)
                .foregroundStyle(Zen.text)
                .lineLimit(1)
        }
    }

    /** One quiet line on the radars in memory; they count up as home wakes, like a dashboard. */
    fileprivate struct RadarsLine: View {
        let data: DataStatus
        @State private var counted = 0.0

        var body: some View {
            RadarCount(value: counted, total: data.radarCount, updated: data.radarsUpdated)
                .onAppear {
                    if DriveScreen.homeAwake {
                        counted = Double(data.radarCount)
                    } else {
                        withAnimation(Moves.tween(1_400)) { counted = Double(data.radarCount) }
                        DriveScreen.homeAwake = true
                    }
                }
                .onChange(of: data.radarCount) { _, n in
                    withAnimation(Moves.tween(1_400)) { counted = Double(n) }
                }
        }
    }

    /**
     * "9 318 radars · à jour à 15:35", the number rolling as it counts, after a dot: green when the
     * radars are less than a day old, orange when older.
     */
    fileprivate struct RadarCount: View, Animatable {
        var value: Double
        let total: Int
        let updated: Date?
        var animatableData: Double {
            get { value }
            set { value = newValue }
        }

        var body: some View {
            if total == 0 {
                Text(verbatim: "Radars et limitations chargés au démarrage")
                    .font(.system(size: 15))
                    .foregroundStyle(Ink.mist.opacity(0.7))
                    .multilineTextAlignment(.center)
            } else {
                let radars = Words.thousands(Int(value.rounded()))
                HStack(spacing: 8) {
                    if let updated {
                        let dot = Date().timeIntervalSince(updated) < 24 * 3_600 ? Ink.green : Ink.orange
                        Circle()
                            .fill(dot)
                            .frame(width: 7, height: 7)
                            .shadow(color: dot, radius: 4)
                    }
                    Text(verbatim: updated.map { "\(radars) radars · \(Words.updated($0))" } ?? "\(radars) radars")
                        .font(.system(size: 15))
                        .foregroundStyle(Ink.mist.opacity(0.7))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
            }
        }
    }

    /** The drive just ended, in two lines; a touch puts it away. */
    fileprivate struct TripCard: View {
        let trip: TripRecap
        let onDismiss: () -> Void

        var body: some View {
            let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)
            VStack(alignment: .leading, spacing: 3) {
                Text(verbatim: "Trajet terminé")
                    .font(.system(size: 13, weight: .semibold).smallCaps())
                    .foregroundStyle(Ink.label)
                Text(verbatim: trip.headline)
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(Zen.text)
                    .lineLimit(1)
                if !trip.details.isEmpty {
                    Text(verbatim: trip.details)
                        .font(.system(size: 14))
                        .foregroundStyle(Ink.label)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 18)
            .padding(.vertical, 14)
            .glass(shape)
            .tap(shape: shape, lift: 0.98, action: onDismiss)
            .accessibilityLabel("Trajet terminé, \(trip.headline), \(trip.details)")
        }
    }

    /** GPS and data chips, one under the other, flush left; they appear while something is pending and fade once all is fine. */
    fileprivate struct StatusChips: View {
        let running: Bool
        let gps: GpsInfo
        let data: DataStatus
        let demo: Bool
        let snapshot: Snapshot?
        @State private var showGps = true

        var body: some View {
            // No position at all (GPS lost, location off): said in place of the tunnel's estimate.
            let outage = DriveModel.shared.gpsOutage
            let lostChip = running && !demo && outage != nil
            let estimated = snapshot?.estimated == true && !lostChip
            let gpsGood = (gps.accuracyM ?? 99) <= 15
            // A road the private radar cars keep driving at this time of the week: one chip at a time,
            // the itinerary's comes back after it.
            let patrolChip = running && snapshot?.patrol == true && !estimated && !lostChip
            // Control itinerary: a movable radar may be anywhere along it.
            let zone = snapshot?.zone
            let demoChip = running && demo
            let tunnelChip = running && !demo && estimated
            let zoneChip = running && zone != nil && !patrolChip && !estimated && !lostChip
            let gpsChip = running && !demo && !estimated && !lostChip && zone == nil && !patrolChip && showGps
            let dataChip = data.loading || data.error != nil
            VStack(alignment: .leading, spacing: 6) {
                if demoChip {
                    Chip(text: "Démo · trajet simulé", dot: Ink.blue).transition(Moves.appear())
                }
                if tunnelChip {
                    Chip(text: "Tunnel · position estimée", dot: Ink.orange).transition(Moves.appear())
                }
                if lostChip, let outage {
                    Chip(text: outage.label, dot: Ink.orange).transition(Moves.appear())
                }
                if patrolChip {
                    Chip(text: "Voiture radar possible", dot: Ink.orange).transition(Moves.appear())
                }
                if zoneChip, let zone {
                    HStack(spacing: 7) {
                        Canvas { ctx, _ in
                            var edges = Path()
                            edges.move(to: CGPoint(x: 4, y: 2))
                            edges.addLine(to: CGPoint(x: 1.5, y: 12))
                            edges.move(to: CGPoint(x: 10, y: 2))
                            edges.addLine(to: CGPoint(x: 12.5, y: 12))
                            ctx.stroke(edges, with: .color(Ink.orange), style: StrokeStyle(lineWidth: 2, lineCap: .round))
                            var middle = Path()
                            for y: CGFloat in [3, 9] {
                                middle.move(to: CGPoint(x: 7, y: y))
                                middle.addLine(to: CGPoint(x: 7, y: y + 2))
                            }
                            ctx.stroke(middle, with: .color(Ink.orange), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
                        }.frame(width: 14, height: 14)
                        Text("Zone radar").font(.system(size: 13, weight: .medium))
                        Rectangle().fill(Zen.text.opacity(0.22)).frame(width: 1, height: 12)
                        Text(Cockpit.zoneDistance(zone.remainingM ?? zone.lengthM)).font(.system(size: 13, weight: .semibold))
                    }
                    .foregroundStyle(Zen.text)
                    .padding(.horizontal, 10).padding(.vertical, 6)
                    .glass(Capsule())
                    .transition(Moves.appear())
                }
                if gpsChip {
                    Chip(text: gpsText(good: gpsGood), dot: gpsGood ? Ink.green : Ink.orange).transition(Moves.appear())
                }
                if dataChip {
                    Chip(text: data.error ?? "Chargement des routes…", dot: data.error != nil ? Ink.orange : Ink.dim)
                        .transition(Moves.appear())
                }
            }
            .animation(Moves.glide, value: [demoChip, tunnelChip, lostChip, patrolChip, zoneChip, gpsChip, dataChip])
            .task(id: [gpsGood, running]) {
                if gpsGood {
                    if await DriveScreen.pause(3_000) { showGps = false }
                } else {
                    showGps = true
                }
            }
        }

        private func gpsText(good: Bool) -> String {
            guard let accuracy = gps.accuracyM else { return "Satellites \(gps.used)/\(gps.visible) · recherche" }
            let metres = Int(accuracy.rounded())
            return good ? "GPS ±\(metres) m · \(gps.used) sat." : "GPS faible ±\(metres) m · \(gps.used)/\(gps.visible)"
        }
    }

    /** A glass pill with a coloured dot: one state at a glance. */
    fileprivate struct Chip: View {
        let text: String
        let dot: Color

        var body: some View {
            HStack(spacing: 8) {
                Circle().fill(dot).frame(width: 8, height: 8)
                Text(text)
                    .font(.system(size: 13))
                    .foregroundStyle(Zen.text)
                    .lineLimit(1)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .glass(Capsule())
        }
    }

    /** A new version on the source: one tap hands it to BariStore. */
    fileprivate struct UpdateBanner: View {
        let version: String?

        var body: some View {
            if let version {
                let shape = RoundedRectangle(cornerRadius: 12, style: .continuous)
                Text("Mise à jour \(version) · Installer")
                    .font(.system(size: 14))
                    .foregroundStyle(Zen.text)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .padding(12)
                    .glass(shape)
                    .tap(shape: shape, lift: 1.03) { Updater.shared.install() }
                    .padding(.top, 8)
                    .transition(Moves.appear())
            }
        }
    }

    /** After a crash, at home: one tap shares what happened (the driver decides where it goes). */
    fileprivate struct CrashBanner: View {
        let report: String?

        var body: some View {
            if let report {
                let shape = RoundedRectangle(cornerRadius: 12, style: .continuous)
                Text("Zenith s'est fermé la dernière fois · toucher pour envoyer le rapport")
                    .font(.system(size: 14))
                    .foregroundStyle(Zen.text)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .padding(12)
                    .glass(shape)
                    .tap(shape: shape, sound: .open, lift: 1.03) {
                        // Presented by the window, not by the banner, which goes away at once.
                        ShareSheet.show(report)
                        CrashGuard.shared.clear()
                    }
                    .padding(.top, 8)
                    .transition(Moves.appear())
            }
        }
    }

    /**
     * The bottom of the upright screen, one bar of glass that follows the moment. At home: Start, wide
     * and white, and the settings, round, beside it. Driving: the two navigation apps round Stop,
     * hairlines between them. Fast or near a radar: it shrinks to a small Stop alone, nothing to touch
     * by accident.
     */
    fileprivate struct ActionBar: View {
        let running: Bool
        /** The drive has reached the map (not the flight). */
        let driving: Bool
        /** The apps round Stop ([Cockpit.Scene.fullActions]). */
        let full: Bool
        let navApps: [NavApp]
        /** The width the column gives it. */
        let room: CGFloat
        let comingHome: Bool
        var homeHeight: CGFloat = 68
        /** At the foot of the landscape dock while driving: its width is the dock's. */
        var docked = false
        let onOpenSettings: () -> Void

        /** The bar is never wider than this (a tablet upright). */
        private static let maxWidth: CGFloat = 560

        var body: some View {
            let home = !running
            let small = driving && !full
            let shortcuts = driving && full && !navApps.isEmpty
            let height: CGFloat = home ? homeHeight : small ? 42 : docked ? 52 : 56
            let inset: CGFloat = home ? 6 : 0
            HStack(spacing: 0) {
                if shortcuts, let first = navApps.first {
                    HStack(spacing: 0) {
                        NavAppButton(app: first, width: Cockpit.shortcutWidth(room))
                        BarHairline()
                    }
                    .transition(Self.appFold)
                }
                StartStop(running: running, compact: small, fontSize: small || docked && running ? 15 : 18)
                if shortcuts, navApps.count > 1 {
                    HStack(spacing: 0) {
                        BarHairline()
                        NavAppButton(app: navApps[1], width: Cockpit.shortcutWidth(room))
                    }
                    .transition(Self.appFold)
                }
                // Home: the settings, round, at the end of the bar.
                if home {
                    Image(systemName: "gearshape")
                        .font(.system(size: 22, weight: .medium))
                        .foregroundStyle(Zen.text)
                        .frame(width: height - 2 * inset, height: height - 2 * inset)
                        .glass(Circle())
                        .tap(shape: Circle(), sound: .open, lift: 1.1, action: onOpenSettings)
                        .accessibilityLabel("Réglages")
                        .padding(.leading, 6)
                        .transition(Moves.appear(delay: comingHome ? 0.65 : Moves.turn(3), from: 0.75))
                }
            }
            .padding(inset)
            .frame(width: min(room, Self.maxWidth) * (small && !docked ? 0.42 : 1), height: height)
            // The bar's glass lies behind, unclipped: Start's ring of light may leave it.
            .background { Color.clear.glass(Capsule()) }
            .animation(Moves.glide, value: height)
        }

        /** The shortcuts arrive after the speed and the music, and fold away on a fast road or near a radar. */
        private static let appFold = Moves.appear(delay: Moves.turn(3))
    }

    /** Between two parts of the bottom bar (46 % of its height). */
    fileprivate struct BarHairline: View {
        var body: some View {
            Rectangle()
                .fill(Zen.text.opacity(0.16))
                .frame(width: 0.75, height: 26)
        }
    }

    /**
     * One navigation app in the bottom bar: its icon ([NavAppIcons]; none yet: its name alone) and
     * its name. Zenith keeps alerting from behind it, in the small window.
     */
    fileprivate struct NavAppButton: View {
        let app: NavApp
        let width: CGFloat

        var body: some View {
            let icon = NavAppIcons.shared.image(for: app)
            HStack(spacing: 8) {
                if let icon {
                    Image(uiImage: icon)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 26, height: 26)
                        .clipShape(RoundedRectangle(cornerRadius: 7, style: .continuous))
                }
                if icon == nil || width >= 92 {
                    Text(verbatim: app.label)
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(Zen.text)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
            }
            .frame(width: width)
            .frame(maxHeight: .infinity)
            .contentShape(Capsule())
            .tap(shape: Capsule(), sound: .open) { app.open() }
            .accessibilityLabel("Ouvrir \(app.label)")
        }
    }

    /** Start, then Stop, in soft red; [compact] on the road: quieter, still there. */
    fileprivate struct StartStop: View {
        let running: Bool
        let compact: Bool
        let fontSize: CGFloat

        var body: some View {
            ZStack {
                // The word rolls over, like a switch flipping.
                if running {
                    Text("Arrêter").foregroundStyle(Ink.stopRed).transition(Moves.roll)
                } else {
                    Text("Démarrer").foregroundStyle(Zen.onProminent).transition(Moves.roll)
                }
            }
            .font(.system(size: fontSize, weight: .semibold))
            .opacity(compact ? 0.7 : 1)
            .animation(Moves.fadeIn, value: compact)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            // The white of Start alone; clear while driving, the glass is the bar's.
            .background(Zen.prominent.opacity(running ? 0 : 1))
            .clipShape(Capsule())
            .contentShape(Capsule())
            .animation(Moves.touch, value: running)
            // Only the touch: the flight and the way back are the sound. Without them, Start and Stop have their own.
            .tap(shape: Capsule(), sound: SettingsStore.shared.flies ? .silent : running ? .stop : .start, lift: 1.04, glow: running ? PressLight : PressShade) {
                if running { DriveEngine.shared.stopByHand() } else { DriveEngine.shared.start() }
            }
            // At home, the button sends out a soft ring of light now and then: the one thing to touch.
            .background {
                if !running && Fluid.shared.level.idleMoves { StartRing() }
            }
        }
    }

    /** The ring of light leaving the Start button every 2.6 s. */
    fileprivate struct StartRing: View {
        var body: some View {
            KeyframeAnimator(initialValue: 0.0, repeating: true) { wave in
                let k = min(wave / 0.7, 1)
                let grow = CGFloat(10 * k)
                Capsule().stroke(Zen.prominent.opacity(wave > 0.7 ? 0 : 0.35 * (1 - k)), lineWidth: 1.5)
                    .padding(-grow)
            } keyframes: { _ in
                KeyframeTrack(\.self) {
                    MoveKeyframe(0.0)
                    LinearKeyframe(1.0, duration: 2.6, timingCurve: Moves.fastOutSlowInCurve)
                }
            }
            .allowsHitTesting(false)
        }
    }
}

// MARK: - Drive

/**
 * In the status bar's room, folded away while driving: the time, at the top left, iOS-like (the
 * battery is in the top right corner). Nothing at home or in flight (the phone's own bar is there, or nothing).
 */
private struct TopStrip: View {
    let visible: Bool

    var body: some View {
        HStack(spacing: 0) {
            if visible { ClockLabel().transition(Moves.mist()) }
        }
        .frame(maxHeight: .infinity, alignment: .center)
        .animation(Moves.fadeIn, value: visible)
        .allowsHitTesting(false)
    }
}

/** The time in small, like iOS's own: semibold, fixed-width digits, a soft halo over the map. */
private struct ClockLabel: View {
    var body: some View {
        TimelineView(.everyMinute) { context in
            Text(context.date, format: .dateTime.hour(.twoDigits(amPM: .omitted)).minute(.twoDigits))
                .font(.system(size: 16, weight: .semibold))
                .monospacedDigit()
                .foregroundStyle(Zen.text.opacity(0.92))
                .shadow(color: Zen.halo.opacity(0.7), radius: 5)
        }
        .accessibilityHidden(true)
    }
}

/**
 * The phone's battery: a small battery, green while charging, red at 20 % and under. No percent:
 * iOS gives apps the level in steps of 5 % only (38 % reads 40 %), the status bar's own number
 * would be contradicted. Read every 15 s while shown; nothing if iOS gives no level.
 */
private struct BatteryLabel: View {
    @State private var level: Float = -1
    @State private var charging = false

    var body: some View {
        HStack(spacing: 6) {
            if level >= 0 {
                let percent = Int((level * 100).rounded())
                BatteryGlyph(level: CGFloat(level), fill: charging ? DriveScreen.Ink.green : percent <= 20 ? DriveScreen.Ink.red : Zen.text)
                    .frame(width: 25, height: 12)
                    .shadow(color: Zen.halo.opacity(0.7), radius: 5)
            }
        }
        .task {
            UIDevice.current.isBatteryMonitoringEnabled = true
            while !Task.isCancelled {
                level = UIDevice.current.batteryLevel
                let state = UIDevice.current.batteryState
                charging = state == .charging || state == .full
                try? await Task.sleep(nanoseconds: 15_000_000_000)
            }
        }
        .accessibilityHidden(true)
    }
}

/** A small battery: its outline, the level inside, the nub on the right. */
private struct BatteryGlyph: View {
    let level: CGFloat
    let fill: Color

    var body: some View {
        Canvas { ctx, size in
            let nub: CGFloat = 2
            let body = CGRect(x: 0, y: 0, width: size.width - nub - 1, height: size.height)
            ctx.stroke(Path(roundedRect: body.insetBy(dx: 0.5, dy: 0.5), cornerRadius: 3.5), with: .color(Zen.text.opacity(0.4)), lineWidth: 1)
            let inner = body.insetBy(dx: 2, dy: 2)
            ctx.fill(Path(roundedRect: CGRect(x: inner.minX, y: inner.minY, width: inner.width * min(max(level, 0), 1), height: inner.height), cornerRadius: 2), with: .color(fill))
            ctx.fill(Path(roundedRect: CGRect(x: body.maxX + 1, y: size.height * 0.32, width: nub, height: size.height * 0.36), cornerRadius: 1), with: .color(Zen.text.opacity(0.4)))
        }
    }
}

extension DriveScreen {
    /**
     * Road name, the big speed in its ring, the limit sign in the ring's gap and the next limit on
     * the road. The ring (270°, open at the bottom) fills with the speed in its colour; a tick marks
     * the limit and glides to a new one with a little overshoot ("la limite qui se recale").
     */
    fileprivate struct Dashboard: View, Animatable {
        let snapshot: Snapshot?
        /** Straight from each GPS fix, ahead of the rest of the drive (the demo has only its snapshot). */
        let speed: Int?
        /** The ring's size: as big as the moment asks. It glides to a new one. */
        var ring: CGFloat = 260
        /** A soft shadow behind the ring: near a radar the map is whole and bright under the speed. */
        var shade = false

        var animatableData: CGFloat {
            get { ring }
            set { ring = newValue }
        }

        var body: some View {
            let limit = snapshot?.limitKmh
            let compact = ring < 220
            let k = ring / 260
            let color = Ink.speed(speed, limit)
            let over = (speed ?? 0) > (limit ?? Int.max)
            let fill = speed == nil ? 0 : Cockpit.gaugeFill(speedKmh: speed, limitKmh: limit)
            VStack(spacing: 0) {
                Text(snapshot?.roadName ?? " ")
                    .font(.system(size: compact ? 14 : 16))
                    .foregroundStyle(Ink.dim)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .modifier(DigitsHalo())
                    .padding(.bottom, 4)
                ZStack {
                    RingArc(to: 1)
                        .stroke(Zen.text.opacity(0.1), style: StrokeStyle(lineWidth: 6 * k, lineCap: .round))
                    RingArc(to: fill)
                        .stroke(color, style: StrokeStyle(lineWidth: 6 * k, lineCap: .round))
                        .animation(Moves.glide, value: fill)
                        .animation(Moves.fadeIn, value: color)
                    if let tick = Cockpit.gaugeTick(limitKmh: limit) {
                        RingTick(at: tick, reach: 11 * k)
                            .stroke(over ? Zen.text : Ink.red, style: StrokeStyle(lineWidth: 3 * k, lineCap: .round))
                            .animation(Moves.arrive, value: tick)
                            .animation(Moves.fadeIn, value: over)
                            .transition(Moves.fade(Moves.fadeIn))
                    }
                    VStack(spacing: 2 * k) {
                        // Short roll between two fixes: the number glides but keeps up with the car.
                        SpeedDigits(value: Double(speed ?? 0), known: speed != nil, size: 108 * k)
                            .animation(Moves.linearOutSlowIn(250), value: speed)
                            .foregroundStyle(color)
                            .animation(Moves.fadeIn, value: color)
                            // Waiting for the GPS: the dashes breathe instead of sitting still.
                            .modifier(Breathing(on: speed == nil))
                            // Dark halo so the digits stay readable over the map.
                            .modifier(DigitsHalo())
                        Text(verbatim: "km/h")
                            .font(.system(size: 15 * k, weight: .medium))
                            .foregroundStyle(Ink.label)
                    }
                    .frame(width: ring * 0.8)
                    .position(x: ring / 2, y: ring * 0.45)
                    if let limit {
                        LimitSign(limit: limit, uncertain: snapshot?.limitSource?.isGuess == true, size: 60 * k, rain: RainBadge.kind(snapshot))
                            .shadow(color: .black.opacity(0.5), radius: 12, y: 8)
                            .position(x: ring / 2, y: ring * 0.885)
                            .transition(Moves.appear(from: 0.6))
                    }
                }
                .frame(width: ring, height: ring)
                Text(snapshot?.limitAhead.map { "\($0.limitKmh) dans \(Words.distance($0.distanceM))" } ?? " ")
                    .font(.system(size: 15))
                    .foregroundStyle(Ink.dim)
                    .modifier(DigitsHalo())
                    .padding(.top, 8)
            }
            .background {
                GeometryReader { geo in
                    let reach = min(geo.size.width, geo.size.height) * 0.72
                    RadialGradient(
                        stops: [
                            Gradient.Stop(color: Zen.background.opacity(0.5), location: 0),
                            Gradient.Stop(color: Zen.background.opacity(0.35), location: 0.6),
                            Gradient.Stop(color: Zen.background.opacity(0), location: 1),
                        ],
                        center: .center,
                        startRadius: 0,
                        endRadius: reach
                    )
                    .frame(width: reach * 2, height: reach * 2)
                    .position(x: geo.size.width / 2, y: geo.size.height / 2)
                }
                .opacity(shade ? 1 : Fluid.shared.level.blur ? 0 : 0.7)
                .animation(Moves.drift, value: shade)
                .allowsHitTesting(false)
            }
        }
    }

    /** Fades down and up again for ever while [on], then rests whole: no picture is asked for while nothing moves. */
    fileprivate struct Breathing: ViewModifier {
        let on: Bool
        @State private var alpha = 1.0

        func body(content: Content) -> some View {
            content
                .opacity(alpha)
                .onChange(of: on, initial: true) { _, on in
                    if on {
                        withAnimation(Moves.tween(900).repeatForever(autoreverses: true)) { alpha = 0.35 }
                    } else {
                        withAnimation(Moves.fadeIn) { alpha = 1 }
                    }
                }
        }
    }

    /**
     * The background's colour round words laid over the map, worked out again at each change: an iPhone
     * to spare (Fluid) has the soft shade behind the ring instead.
     */
    fileprivate struct DigitsHalo: ViewModifier {
        func body(content: Content) -> some View {
            if Fluid.shared.level.blur { content.shadow(color: Zen.halo, radius: 10) } else { content }
        }
    }

    /** Radius of the speed ring, as a share of its box (112 in 260). */
    fileprivate static let ringRadius: CGFloat = 112.0 / 260.0

    /** The speed ring's arc from its start to [to] (0 to 1 of the sweep). */
    fileprivate struct RingArc: Shape {
        var to: Double
        var animatableData: Double {
            get { to }
            set { to = newValue }
        }

        func path(in rect: CGRect) -> Path {
            var path = Path()
            let share = min(max(to, 0), 1)
            guard share > 0.002 else { return path }
            path.addRelativeArc(
                center: CGPoint(x: rect.midX, y: rect.midY),
                radius: min(rect.width, rect.height) * DriveScreen.ringRadius,
                startAngle: .degrees(Cockpit.gaugeStartDeg),
                delta: .degrees(Cockpit.gaugeSweepDeg * share)
            )
            return path
        }
    }

    /** The limit's tick across the ring at [at] (0 to 1 of the sweep), [reach] in and out of it. */
    fileprivate struct RingTick: Shape {
        var at: Double
        let reach: CGFloat
        var animatableData: Double {
            get { at }
            set { at = newValue }
        }

        func path(in rect: CGRect) -> Path {
            let radius = min(rect.width, rect.height) * DriveScreen.ringRadius
            let angle = (Cockpit.gaugeStartDeg + Cockpit.gaugeSweepDeg * at) * .pi / 180
            let dx = CGFloat(cos(angle)), dy = CGFloat(sin(angle))
            var path = Path()
            path.move(to: CGPoint(x: rect.midX + (radius - reach) * dx, y: rect.midY + (radius - reach) * dy))
            path.addLine(to: CGPoint(x: rect.midX + (radius + reach) * dx, y: rect.midY + (radius + reach) * dy))
            return path
        }
    }

    /** The speed in big fixed-width digits, set tight: the number does not jump as it changes. */
    fileprivate struct SpeedDigits: View, Animatable {
        var value: Double
        let known: Bool
        let size: CGFloat
        var animatableData: Double {
            get { value }
            set { value = newValue }
        }

        var body: some View {
            Text(known ? String(Int(value.rounded())) : "--")
                .font(.system(size: size, weight: .bold).monospacedDigit())
                .tracking(-size * 0.035)
                .lineLimit(1)
                .minimumScaleFactor(0.5)
        }
    }

    /** Round limit sign; grey ring when the limit is only inferred (road type, built-up area or not). */
    struct LimitSign: View {
        let limit: Int
        let uncertain: Bool
        let size: CGFloat
        /** Lowered by the rain rule: a drop (a flake in snow) on the sign's shoulder says why. */
        var rain: SkyKind? = nil
        @State private var pops = 0
        @State private var lastRain: SkyKind = .rain

        var body: some View {
            let edge = uncertain ? Ink.dim : Ink.red
            // A new limit pops in and sends out a ring, so the eye catches the change.
            KeyframeAnimator(initialValue: SignMotion(), trigger: pops) { motion in
                ZStack {
                    if motion.ring < 1 {
                        let reach = size * CGFloat(1 + 0.7 * motion.ring)
                        Circle()
                            .stroke(edge.opacity(0.6 * (1 - motion.ring)), lineWidth: CGFloat(3 * (1 - motion.ring) + 0.25))
                            .frame(width: reach, height: reach)
                    }
                    Circle().fill(Color.white).frame(width: size, height: size)
                    Circle().strokeBorder(edge, lineWidth: size * 0.106).frame(width: size, height: size)
                    Text("\(limit)")
                        .font(.system(size: size * (limit >= 100 ? 0.327 : 0.385), weight: .bold))
                        .foregroundStyle(Color.black)
                        .lineLimit(1)
                        .fixedSize()
                }
                .frame(width: size, height: size)
                .scaleEffect(CGFloat(motion.pop))
            } keyframes: { _ in
                KeyframeTrack(\.pop) {
                    MoveKeyframe(1.15)
                    SpringKeyframe(1.0, spring: Spring(response: 2 * .pi / 200.0.squareRoot(), dampingRatio: 0.45))
                }
                KeyframeTrack(\.ring) {
                    MoveKeyframe(0.0)
                    LinearKeyframe(1.0, duration: 0.9, timingCurve: Moves.linearOutSlowInCurve)
                }
            }
            .overlay(alignment: .topTrailing) {
                if rain != nil {
                    PrecipBadge(kind: lastRain, size: size * 0.4)
                        .offset(x: size * 0.12, y: -size * 0.08)
                        .transition(Moves.mark)
                }
            }
            .animation(Moves.pop, value: rain != nil)
            .onAppear {
                pops += 1
                if let rain { lastRain = rain }
            }
            .onChange(of: limit) { pops += 1 }
            .onChange(of: rain) { _, r in if let r { lastRain = r } }
        }
    }

    /** The limit sign's pop and ring, from 0 (new limit) to rest. */
    struct SignMotion {
        var pop = 1.0
        var ring = 1.0
    }
}

/** The drop on the limit sign: the rain rule lowered this limit; a flake when it snows. */
enum RainBadge {
    static func kind(_ s: Snapshot?) -> SkyKind? {
        guard s?.rainLowered == true else { return nil }
        return SkyWatch.shared.look.kind == .snow ? .snow : .rain
    }
}

/** Blue disc with a white raindrop, or a snowflake in snow. */
struct PrecipBadge: View {
    let kind: SkyKind
    let size: CGFloat

    var body: some View {
        Canvas { ctx, box in
            let r = min(box.width, box.height) / 2
            let c = CGPoint(x: box.width / 2, y: box.height / 2)
            let disc = Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r))
            ctx.fill(disc, with: .color(Color(red: 0.04, green: 0.52, blue: 1)))
            ctx.stroke(disc.strokedPath(StrokeStyle(lineWidth: r * 0.12)), with: .color(.white))
            if kind == .snow {
                let arm = r * 0.55
                for k in 0..<3 {
                    let a = (90.0 + 60.0 * Double(k)) * .pi / 180
                    var line = Path()
                    line.move(to: CGPoint(x: c.x - cos(a) * arm, y: c.y - sin(a) * arm))
                    line.addLine(to: CGPoint(x: c.x + cos(a) * arm, y: c.y + sin(a) * arm))
                    ctx.stroke(line, with: .color(.white), style: StrokeStyle(lineWidth: r * 0.16, lineCap: .round))
                }
            } else {
                var drop = Path()
                drop.move(to: CGPoint(x: c.x, y: c.y - r * 0.58))
                drop.addCurve(to: CGPoint(x: c.x + r * 0.42, y: c.y + r * 0.2),
                              control1: CGPoint(x: c.x + r * 0.18, y: c.y - r * 0.25), control2: CGPoint(x: c.x + r * 0.42, y: c.y + r * 0.02))
                drop.addCurve(to: CGPoint(x: c.x, y: c.y + r * 0.6),
                              control1: CGPoint(x: c.x + r * 0.42, y: c.y + r * 0.45), control2: CGPoint(x: c.x + r * 0.22, y: c.y + r * 0.6))
                drop.addCurve(to: CGPoint(x: c.x - r * 0.42, y: c.y + r * 0.2),
                              control1: CGPoint(x: c.x - r * 0.22, y: c.y + r * 0.6), control2: CGPoint(x: c.x - r * 0.42, y: c.y + r * 0.45))
                drop.addCurve(to: CGPoint(x: c.x, y: c.y - r * 0.58),
                              control1: CGPoint(x: c.x - r * 0.42, y: c.y + r * 0.02), control2: CGPoint(x: c.x - r * 0.18, y: c.y - r * 0.25))
                drop.closeSubpath()
                ctx.fill(drop, with: .color(.white))
            }
        }
        .frame(width: size, height: size)
        .allowsHitTesting(false)
    }
}

// MARK: - Landscape dock

struct DrivePauseButton: View {
    let label: String
    let width: CGFloat
    let action: () -> Void

    var body: some View {
        Text(label)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(Zen.text)
            .lineLimit(1)
            .minimumScaleFactor(11.0 / 15)
            .padding(.horizontal, 5)
            .frame(width: width, height: 44)
            .glass(Capsule())
            .tap(shape: Capsule(), sound: .silent, action: action)
    }
}

/** Under a tile of the landscape dock: its name in small, as under an app on CarPlay. */
private struct TileLabel: View {
    let text: String

    var body: some View {
        Text(verbatim: text)
            .font(.system(size: 11, weight: .medium))
            .foregroundStyle(Zen.text.opacity(0.88))
            .lineLimit(1)
            .truncationMode(.tail)
            .shadow(color: Zen.halo.opacity(0.7), radius: 4)
            .frame(width: 84)
            .padding(.top, 4)
            .padding(.bottom, 8)
    }
}

/**
 * A navigation app in the landscape dock: its own icon ([NavAppIcons]), else a coloured tile with
 * an arrow (our own drawing); its name under it.
 */
private struct AppTile: View {
    let app: NavApp
    let size: CGFloat

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: size * 0.27, style: .continuous)
        let colors: [Color] = switch app.label {
        case "Waze": [DriveScreen.Ink.hex(0x4FD8FF), DriveScreen.Ink.hex(0x0B9BD8)]
        case "Maps": [DriveScreen.Ink.hex(0x5BE27A), DriveScreen.Ink.hex(0x1E9E48)]
        default: [DriveScreen.Ink.hex(0x64B5FF), DriveScreen.Ink.hex(0x0A6CE0)]
        }
        VStack(spacing: 0) {
            ZStack {
                if let icon = NavAppIcons.shared.image(for: app) {
                    Image(uiImage: icon).resizable().scaledToFill()
                } else {
                    LinearGradient(colors: colors, startPoint: .top, endPoint: .bottom)
                    Image(systemName: "location.north.fill")
                        .font(.system(size: size * 0.4, weight: .semibold))
                        .foregroundStyle(.white)
                }
            }
            .frame(width: size, height: size)
            .glass(shape, color: .clear)
            .tap(shape: shape, sound: .open, lift: 1.1) { app.open() }
            .accessibilityLabel("Ouvrir \(app.label)")
            TileLabel(text: app.label)
        }
    }
}

/**
 * The music in the landscape dock, like one more app: the cover, and a small "next" under it. A
 * touch on the cover opens the music's page ([open]: a ring round the tile), another comes back to
 * the map. Nothing plays yet: a note, "Musique", and a touch opens the music app.
 */
private struct MusicTile: View {
    let media: MediaInfo?
    let size: CGFloat
    let open: Bool
    let onToggle: () -> Void

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: size * 0.27, style: .continuous)
        // Nothing plays: the music app's own sound, once it opened.
        let sound: UiSound.Kind? = media == nil ? nil : (open ? .close : .open)
        VStack(spacing: 0) {
            ZStack {
                if let art = media?.art {
                    Image(uiImage: art).resizable().scaledToFill()
                } else {
                    Image(systemName: "music.note")
                        .font(.system(size: size * 0.4, weight: .semibold))
                        .foregroundStyle(Zen.text.opacity(0.85))
                }
            }
            .frame(width: size, height: size)
            .glass(shape)
            .overlay { shape.strokeBorder(Zen.text.opacity(open ? 0.85 : 0), lineWidth: 2) }
            .animation(Moves.fadeIn, value: open)
            .tap(shape: shape, sound: sound, lift: 1.1) {
                if media == nil { MusicCenter.shared.openMusicApp() } else { onToggle() }
            }
            .accessibilityLabel(media.map { "Musique : \($0.title)" } ?? "Ouvrir l'appli de musique")
            if let media {
                DockNext(width: size, enabled: media.canControl)
                    .padding(.top, 6)
                    .padding(.bottom, 8)
            } else {
                TileLabel(text: "Musique")
            }
        }
    }
}
