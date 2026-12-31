import Foundation
import ZenithCore

/**
 * What the drive screen gives room to, from the speed: the core's rules (core/Cockpit.kt), the same
 * on Android and iOS, on the drive screen and in the small window.
 */
enum Cockpit {
    /** The music's share shown, 0 to 1: by the speed and the setting ([canvasFirst]); nothing during an alert. */
    static func music(speedKmh: Int?, canvasFirst: Bool, alerting: Bool) -> Double {
        Double(Bridge.shared.music(speedKmh: Int32(speedKmh ?? -1), canvasFirst: canvasFirst, alerting: alerting))
    }

    /** The music's share behind the map where nothing of it moves (core Cockpit.MUSIC_ON_ROAD). */
    static let musicOnRoad = Double(Bridge.shared.musicOnRoad())

    /** Something on the road ahead that the map must show: an alert, a section, a hazard (core Cockpit.alerting). */
    static func alerting(_ s: Snapshot?) -> Bool {
        guard let s else { return false }
        return !s.alerts.isEmpty || s.section != nil || s.hazard != nil
    }

    /** The moment the drive screen is laid out for (core Cockpit.Scene, same order). */
    enum Scene: Int {
        case stopped = 0
        case road = 1
        case fast = 2
        case alert = 3

        /** The speed ring's width in that moment, on a phone 390 wide. */
        var ring: CGFloat { CGFloat(Bridge.shared.sceneRing(scene: Int32(rawValue))) }

        /** Lying down: the ring's width in a panel of this [size]. */
        func ringAcross(_ size: CGSize) -> CGFloat {
            CGFloat(Bridge.shared.sceneRingAcross(scene: Int32(rawValue), width: Float(size.width), height: Float(size.height)))
        }

        /** Lying down: the speed's room, as a share of the panel from its right edge; the ring sits in its middle. */
        var roomAcross: CGFloat { CGFloat(Bridge.shared.sceneRoomAcross(scene: Int32(rawValue))) }

        /** How much of the music player shows in that moment. */
        var player: Player { Player(rawValue: Int(Bridge.shared.scenePlayer(scene: Int32(rawValue)))) ?? .slim }

        /** The whole bar of actions (the apps round Stop), else a small Stop alone. */
        var fullActions: Bool { Bridge.shared.sceneFullActions(scene: Int32(rawValue)) }
    }

    static func zoneDistance(_ metres: Double) -> String { Bridge.shared.zoneDistance(metres: metres) }

    static func suspendWidth(landscape: Bool, full: Bool) -> CGFloat {
        CGFloat(Bridge.shared.suspendWidth(landscape: landscape, full: full))
    }

    static func shortcutWidth(_ bar: CGFloat) -> CGFloat {
        CGFloat(Bridge.shared.shortcutWidth(bar: Float(bar)))
    }

    static func dashboardInset(_ height: CGFloat) -> CGFloat {
        CGFloat(Bridge.shared.dashboardInset(height: Float(height)))
    }

    static func dockTile(_ height: CGFloat) -> CGFloat { CGFloat(Bridge.shared.dockTile(height: Float(height))) }

    /** Lying down: the width free for the alert island, on the left of a panel of this [size]. */
    static func mapRoomAcross(_ size: CGSize) -> CGFloat {
        CGFloat(Bridge.shared.mapRoomAcross(width: Float(size.width), height: Float(size.height)))
    }

    /** How much of the music player shows (core Cockpit.Player, same order). */
    enum Player: Int {
        /** Title, artist, heart, progress and big buttons: there is time to touch it. */
        case big = 0
        /** One low strip: title, artist, the three buttons. */
        case slim = 1
        /** One line: the title, pause, next. */
        case mini = 2
    }

    /** The moment by the speed and what is ahead; [was] the one so far. Unknown speed: nothing moves. */
    static func scene(speedKmh: Int?, alerting: Bool, was: Scene) -> Scene {
        Scene(rawValue: Int(Bridge.shared.scene(speedKmh: Int32(speedKmh ?? -1), alerting: alerting, was: Int32(was.rawValue)))) ?? was
    }

    /** The position on the map: an arrow on the move, a dot with the phone's beam when still (core Puck). */
    static func puckArrow(speedKmh: Int?, headingKnown: Bool, wasArrow: Bool) -> Bool {
        Bridge.shared.puckArrow(speedKmh: Int32(speedKmh ?? -1), headingKnown: headingKnown, wasArrow: wasArrow)
    }

    /** The phone's last known position, [ageMs] old, can stand in until the first fix (core Puck). */
    static func lastKnownUsable(ageMs: Int64) -> Bool {
        Bridge.shared.lastKnownUsable(ageMs: ageMs)
    }

    /** The beam's heading eased toward [target] the short way round (core Compass.ease). */
    static func compassEase(from: Double?, target: Double, dtMs: Int64) -> Double {
        Bridge.shared.compassEase(from: from ?? -1, target: target, dtMs: dtMs)
    }

    /** Gain from 0 to 1 for an interface sound at this output volume (0 to 1): loud volumes turn it down (core/Loudness.kt). */
    static func uiGain(volume: Float) -> Float {
        Bridge.shared.uiGain(volume: Int32((volume * 16).rounded()), max: 16)
    }

    /** Gain for a button sound, barely heard; [big]: Start or Stop, clearly (core Loudness.buttonGain). */
    static func buttonGain(volume: Float, big: Bool) -> Float {
        Bridge.shared.buttonGain(volume: Int32((volume * 16).rounded()), max: 16, big: big)
    }

    // MARK: The map drawn by Zenith (core/SimpleMap.kt)

    /** Ground to show ahead of the car, meters; [framedM]: the radar to frame; [small]: the small window. */
    static func simpleRange(speedKmh: Int?, framedM: Double?, small: Bool = false) -> Double {
        Bridge.shared.simpleRange(speedKmh: Int32(speedKmh ?? -1), framedM: framedM ?? -1, small: small)
    }

    /** The roads round [here], and how far the small streets and the larger ones go; nil: none was read yet. Any thread. */
    static func simpleRoads(_ network: RoadNetwork, _ here: GeoPoint, essential: Bool) -> (roads: [RoadLine], minorM: Double, majorM: Double)? {
        guard let found = Bridge.shared.simpleRoads(network: network, lat: here.lat, lon: here.lon, essential: essential) else { return nil }
        return (found.roads.map(RoadLine.init), found.minorM, found.majorM)
    }

    // MARK: Alert island, speed ring, night (core/Island.kt, core/Daylight.kt)

    /** What the alert island shows; [passedAgoMs] -1 when no radar was passed. */
    static func islandMode(alert: Bool, overLimit: Bool, section: Bool, passedAgoMs: Int64, hazard: Bool, ignored: Bool, note: Bool) -> IslandMode {
        IslandMode(rawValue: Int(Bridge.shared.islandState(alert: alert, overLimit: overLimit, section: section, passedAgoMs: passedAgoMs, hazard: hazard, ignored: ignored, note: note))) ?? .idle
    }

    /** How long the small "Radar passé" stays. */
    static let islandPassedMs: Int64 = Bridge.shared.islandPassedMs()

    /** The approach's progress, 0 at first sight of the radar ([startM]) to 1 on it. */
    static func islandProgress(distanceM: Double, startM: Double) -> Double {
        Double(Bridge.shared.islandProgress(distanceM: distanceM, startM: startM))
    }

    /** "18 km/h au-dessus" under "Ralentis"; nil when not above the limit. */
    static func islandOverText(speedKmh: Int?, limitKmh: Int?) -> String? {
        Bridge.shared.islandOverText(speedKmh: Int32(speedKmh ?? -1), limitKmh: Int32(limitKmh ?? -1))
    }

    /** Share of the speed ring filled, 0 to 1. */
    static func gaugeFill(speedKmh: Int?, limitKmh: Int?) -> Double {
        Double(Bridge.shared.gaugeFill(speedKmh: Int32(speedKmh ?? -1), limitKmh: Int32(limitKmh ?? -1)))
    }

    /** Where the limit's tick sits on the ring, 0 to 1; nil without a limit. */
    static func gaugeTick(limitKmh: Int?) -> Double? {
        let tick = Bridge.shared.gaugeTick(limitKmh: Int32(limitKmh ?? -1))
        return tick < 0 ? nil : Double(tick)
    }

    /** The ring's arc in degrees, and its start clockwise from 3 o'clock (bottom left). */
    static let gaugeSweepDeg = Double(Bridge.shared.gaugeSweepDeg())
    static let gaugeStartDeg = Double(Bridge.shared.gaugeStartDeg())

    /** Night at [position] now: the map and the Canvas dim a little. */
    static func isNight(_ position: GeoPoint, at date: Date = Date()) -> Bool {
        Bridge.shared.isNight(lat: position.lat, lon: position.lon, timeMs: Int64(date.timeIntervalSince1970 * 1000))
    }

    /** Opacity of the map and the Canvas at night. */
    static let nightDim = Double(Bridge.shared.nightDim())

    /** How long the trip summary stays at home. */
    static let tripShownMs: Int64 = Bridge.shared.tripShownMs()

    /** Home's sizes in a room of this [size], inside the safe area: upright, then lying down. */
    static func homeUpright(_ size: CGSize) -> HomeSizes {
        Bridge.shared.homeUpright(width: Float(size.width), height: Float(size.height))
    }

    static func homeAcross(_ size: CGSize) -> HomeSizes {
        Bridge.shared.homeAcross(width: Float(size.width), height: Float(size.height))
    }
}

/** Home's sizes (core/HomeLayout.kt). */
typealias HomeSizes = HomeLayout

/** What the alert island shows, most urgent first (core Island.State, same order). */
enum IslandMode: Int {
    case idle = 0
    case approach = 1
    case slowDown = 2
    case section = 3
    case passed = 4
    case hazard = 5
    case ignored = 6
    case note = 7
}

/**
 * The drive screen at rest (core ScreenRest): on battery, with nothing to watch for, all but the speed,
 * the limit and the island is dimmed. Asked at each snapshot. Main thread.
 */
final class RestWatch {
    private let core = Bridge.shared.screenRest()

    private var nowMs: Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1_000) }

    /** True: dimmed. [allowed]: the setting is on, nothing charges the iPhone, no video plays, the GPS is there. */
    func update(_ s: Snapshot?, allowed: Bool, demo: Bool) -> Bool {
        let watch = s.map {
            Bridge.shared.worthWatching(
                busy: Cockpit.alerting($0) || $0.practice != nil || $0.ignored != nil || $0.estimated,
                speedKmh: Int32($0.speedKmh ?? -1),
                limitKmh: Int32($0.limitKmh ?? -1),
                upcomingM: $0.upcoming?.distanceM ?? -1,
                demo: demo
            )
        } ?? true
        return Bridge.shared.restUpdate(rest: core, watch: watch, allowed: allowed, nowMs: nowMs, demo: demo)
    }

    /** The driver touched the screen: lit for a while. */
    func touched() { Bridge.shared.restTouched(rest: core, nowMs: nowMs) }

    /** Black over the map and the scenery. */
    static func veil(dark: Bool) -> Double { Bridge.shared.restVeil(dark: dark) }

    /** What lies beside the speed keeps this much of itself. */
    static let sideAlpha = Bridge.shared.restSideAlpha()
}
