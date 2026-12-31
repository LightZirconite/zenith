import Foundation
import Observation
import ZenithCore

/** What started the running drive. */
enum DriveOrigin: String {
    /** The Start button. */
    case hand
    /** The hidden simulated drive. */
    case demo
    /** The phone started riding in a vehicle (motion + significant location changes). */
    case motion
    /** A shortcut asked for it (the car's automation, Siri). */
    case car
    /**
     * The driving-test practice (Réglages > Application > Entraînement au permis): the map alone,
     * every sound cut, the media volume at zero (PracticeSilence), light vibrations instead (Buzzer).
     */
    case practice
}

/** Why a running drive has no position now (core GpsLoss): the screens say it instead of a frozen speed. */
enum GpsOutage {
    /** No fix for a while, and no tunnel estimate either. */
    case lost
    /** Location turned off on the iPhone, or Zenith's permission taken back. */
    case off
    /** Not one fix since the drive started. */
    case never

    var label: String {
        switch self {
        case .lost: return "GPS perdu"
        case .off: return "Localisation désactivée"
        case .never: return "GPS introuvable"
        }
    }
}

/** A road around the car, for the small window's map. */
struct RoadLine: Equatable {
    let points: [GeoPoint]
    /** OSM class: motorway, trunk, primary… */
    let roadClass: String?
    /** Precomputed for the small window so a change of detail needs no new GPS fix. */
    let keepInEssential: Bool
}

/**
 * Satellites for the take-off. iOS gives no satellite count: it is read from the accuracy as the
 * fix tightens (one "satellite" per step), so the flight still locks on one by one.
 */
struct GpsInfo: Equatable {
    var used = 0
    var visible = 0
    var accuracyM: Double?
    var lastFix: Date?
}

/** What the data layer has loaded. */
struct DataStatus: Equatable {
    var radarCount = 0
    var radarsUpdated: Date?
    var tilesLoaded = 0
    var loading = false
    /** The road tiles around the car are in (or known unavailable): the take-off may land. */
    var roadsReady = false
    var radarError: String?
    var tileError: String?
    /** How long the last road tile took to be read on the phone; [readPacked]: from its ready-to-read copy. */
    var readMs: Int?
    var readPacked = false

    var error: String? { tileError ?? radarError }
}

/** A finished drive in two lines, shown for a moment back home ("23 km · 32 min"). */
struct TripRecap: Equatable {
    let headline: String
    /** "4 radars passés · 92 km/h au plus". */
    let details: String
    let at: Date
}

/** A radar announced and its distance when first seen: the countdown of the island and the Live Activity. */
struct FirstSight: Equatable {
    let id: String
    var distanceM: Double
}

/**
 * Live state of the drive, shared by the engine and every screen (drive screen, small window,
 * Live Activity). Main thread only: the engine hands its results over with DispatchQueue.main.
 */
@Observable
final class DriveModel {
    static let shared = DriveModel()

    private static let pauseKey = "drive_pause"
    private(set) var paused = Bridge.shared.readPause(value: UserDefaults.standard.string(forKey: DriveModel.pauseKey) ?? "")

    func savePause(_ value: String?) {
        UserDefaults.standard.set(value, forKey: Self.pauseKey)
        paused = Bridge.shared.readPause(value: value ?? "")
    }

    private(set) var running = false
    private(set) var snapshot: Snapshot?
    private(set) var gps = GpsInfo()
    private(set) var data = DataStatus()
    /** Radars around the car, for the map. */
    private(set) var nearbyRadars: [RadarInfo] = []
    /** Control itineraries around the car, for the map. */
    private(set) var nearbyZones: [ZoneInfo] = []
    /** Roads within about 600 m of the car, for the small window's own map. */
    private(set) var nearbyRoads: [RoadLine] = []
    /** Roads around the car that the radar cars keep driving at this hour: drawn orange on the maps. */
    private(set) var nearbyPatrols: [RoadLine] = []
    /**
     * Where the phone last was, shown on the map from "Démarrer" while the GPS searches (never given
     * to the alerts); nil once the first fix has come.
     */
    private(set) var lastKnown: GeoPoint?
    /** Speed straight from each fix, before the road horizon: the big number. Nil in the demo. */
    private(set) var liveSpeed: Int?
    /** The position is missing during the drive (nil while fixes come): no speed is shown then. */
    private(set) var gpsOutage: GpsOutage?
    /** Why a sound was just heard; nil again a few seconds later. */
    private(set) var note: SoundNote?
    @ObservationIgnored private var noteEnd: DispatchWorkItem?
    /** The running drive is a simulated one (the hidden demo, or the practice's). */
    private(set) var demo = false
    private(set) var origin: DriveOrigin = .hand

    /** The driving-test practice runs: its own screen, no sound. */
    var practicing: Bool { running && origin == .practice }
    /** The radar being announced, as first seen. */
    private(set) var firstSight: FirstSight?
    /** The last drive, kept after it stopped (nil when too short to tell). */
    private(set) var lastTrip: TripRecap?

    /** Speed shown in big: the live one, else the snapshot's (demo, tunnel); none while the position is missing. */
    var shownSpeed: Int? { gpsOutage != nil ? nil : (liveSpeed ?? snapshot?.speedKmh) }

    /** Countdown of [alert], 0 at first sight to 1 on the radar. */
    func progress(_ alert: AlertInfo) -> Double {
        let start = firstSight?.id == alert.radar.id ? max(firstSight?.distanceM ?? 0, alert.distanceM) : alert.distanceM
        return Cockpit.islandProgress(distanceM: alert.distanceM, startM: start)
    }

    // MARK: Engine side

    /** [demo]: the simulated drive, the hidden demo or the practice's. */
    func started(_ origin: DriveOrigin, demo: Bool) {
        snapshot = nil
        gps = GpsInfo()
        self.demo = demo
        self.origin = origin
        liveSpeed = nil
        gpsOutage = nil
        setNote(nil)
        lastKnown = nil
        firstSight = nil
        lastTrip = nil
        running = true
    }

    func update(_ s: Snapshot) {
        snapshot = s
        if lastKnown != nil { lastKnown = nil }
        if let alert = s.alerts.first {
            if var seen = firstSight, seen.id == alert.radar.id {
                if alert.distanceM > seen.distanceM {
                    seen.distanceM = alert.distanceM
                    firstSight = seen
                }
            } else {
                firstSight = FirstSight(id: alert.radar.id, distanceM: alert.distanceM)
            }
        }
        gps.accuracyM = s.accuracyM
        gps.lastFix = Date()
    }

    /** Only before the first fix of the drive. */
    func setLastKnown(_ p: GeoPoint) {
        if running && snapshot == nil { lastKnown = p }
    }

    func setLiveSpeed(_ kmh: Int?) {
        if liveSpeed != kmh { liveSpeed = kmh }
    }

    func setGpsOutage(_ outage: GpsOutage?) {
        if gpsOutage != outage { gpsOutage = outage }
    }

    /** [note] on screen for a moment, or nothing any more. */
    func setNote(_ note: SoundNote?) {
        noteEnd?.cancel()
        noteEnd = nil
        if self.note != note { self.note = note }
        guard note != nil else { return }
        let end = DispatchWorkItem { [weak self] in self?.note = nil }
        noteEnd = end
        DispatchQueue.main.asyncAfter(deadline: .now() + Bridge.shared.noteS(), execute: end)
    }

    func setSatellites(used: Int, visible: Int) {
        if gps.used != used || gps.visible != visible {
            gps.used = used
            gps.visible = visible
        }
    }

    func setNearby(radars: [RadarInfo], zones: [ZoneInfo]) {
        if radars != nearbyRadars { nearbyRadars = radars }
        if zones != nearbyZones { nearbyZones = zones }
    }

    func setPatrols(_ roads: [RoadLine]) {
        if roads != nearbyPatrols { nearbyPatrols = roads }
    }

    func setRoads(_ roads: [RoadLine]) {
        if roads != nearbyRoads { nearbyRoads = roads }
    }

    func setData(_ status: DataStatus) {
        if status != data { data = status }
    }

    func stopped(trip: TripRecap?) {
        lastTrip = trip
        firstSight = nil
        running = false
        snapshot = nil
        lastKnown = nil
        liveSpeed = nil
        gpsOutage = nil
        setNote(nil)
        demo = false
        origin = .hand
        nearbyRadars = []
        nearbyZones = []
        nearbyRoads = []
        nearbyPatrols = []
    }
}
