import CoreLocation
import Foundation
import ZenithCore

// Swift side of a drive: plain value types for SwiftUI, built from the Kotlin core's simple views
// (core-ios/src/iosMain/kotlin/zenith/ios/Views.kt). Only this file and the drive engine import
// ZenithCore: the screens never see a Kotlin type.

/** A point, degrees. */
struct GeoPoint: Equatable, Hashable {
    let lat: Double
    let lon: Double

    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }
}

/** Radar types, as the core names them. */
enum RadarKind: String {
    case fixed = "FIXED"
    case discriminant = "DISCRIMINANT"
    case redLight = "RED_LIGHT"
    case levelCrossing = "LEVEL_CROSSING"
    case sectionStart = "SECTION_START"
    case sectionEnd = "SECTION_END"
    case workzone = "WORKZONE"
    case mobile = "MOBILE"
    case mobileVehicle = "MOBILE_VEHICLE"
    case police = "POLICE"
}

/** A speed camera or control. */
struct RadarInfo: Identifiable, Equatable, Hashable {
    let id: String
    let position: GeoPoint
    let kind: RadarKind
    /** "Radar fixe", "Radar tronçon"… */
    let label: String
    let limitKmh: Int?
    /** Measured traffic heading; nil when unknown. */
    let directionDeg: Double?
    /** False: nothing says which way it measures (both ways alerted). */
    let senseKnown: Bool
    /** False: red light or level crossing (no limit, no "too fast"). */
    let measuresSpeed: Bool
    let mobile: Bool
    let reportedAt: Date?
}

/** A radar being announced. */
struct AlertInfo: Equatable {
    let radar: RadarInfo
    let distanceM: Double
    let limitKmh: Int?
    let overLimit: Bool
    /** Age of a dated mobile report. */
    let ageMs: Int64?
}

/** Closest radar on the road ahead; [roadName] nil when guessed in a straight line. */
struct UpcomingInfo: Equatable {
    let radar: RadarInfo
    let distanceM: Double
    let limitKmh: Int?
    let roadName: String?
}

/** Average-speed section under way. */
struct SectionInfo: Equatable {
    let limitKmh: Int
    let averageKmh: Double
    let remainingM: Double
    let lengthM: Double
    /** Speed to hold until the end. */
    let targetKmh: Int
    /** The average can no longer end under the limit. */
    let lost: Bool
}

/** A control itinerary; [remainingM] nil when not being driven. */
struct ZoneInfo: Identifiable, Equatable {
    let id: String
    let points: [GeoPoint]
    let lengthM: Double
    let remainingM: Double?
}

/** How a speed limit was obtained; [isGuess]: shown with a grey ring, never spoken. */
enum LimitSourceKind: String {
    case explicit = "EXPLICIT"
    case implicit = "IMPLICIT"
    case inferred = "INFERRED"
    case area = "AREA"

    var isGuess: Bool { self == .inferred || self == .area }
}

enum OverspeedLevelKind: String {
    case none = "NONE"
    case over = "OVER"
    case warn = "WARN"
}

/** Next limit change on the road ahead. */
struct LimitAheadInfo: Equatable {
    let distanceM: Double
    let limitKmh: Int
}

/** Why a sound was just heard, in a few words (core SoundNote); [warn]: too fast. */
struct SoundNote: Equatable {
    let text: String
    let warn: Bool

    init(_ n: CoreNote) {
        text = n.text
        warn = n.warn
    }
}

/** One alert event of a fix. */
struct DriveEvent: Equatable {
    enum Kind: String {
        case approach, brake, passed, sectionStarted, sectionEnded, overspeed, limitChanged, zoneEntered, zoneLeft, hazard, patrolEntered
    }

    let kind: Kind
    let timeMs: Int64
    let radar: RadarInfo?
    let distanceM: Double?
    let limitKmh: Int?
    let speedKmh: Double?
    let wouldFlash: Bool
    /** Licence points at stake when [wouldFlash]. */
    let points: Int
    let averageKmh: Double?
    let level: OverspeedLevelKind
    /** Section picked up while already inside. */
    let resumed: Bool
    let fromKmh: Int?
    let toKmh: Int?
    /** What the voice says, as the driver chose; nil for none. */
    let text: String?
    /** Sound played first, nil when nothing is heard. */
    let cue: CoreTone?
    /** Said first, dropping older announcements still queued. */
    let urgent: Bool
    /** On screen; nil when the island already says it. */
    let note: SoundNote?
}

/** Everything the screens need after one fix. */
struct Snapshot: Equatable {
    let timeMs: Int64
    let position: GeoPoint
    /** Speed to display; nil until the GPS is accurate enough. */
    let speedKmh: Int?
    let accuracyM: Double?
    let headingDeg: Double?
    let roadName: String?
    let roadClass: String?
    /** Limit after rain and licence rules. */
    let limitKmh: Int?
    let limitSource: LimitSourceKind?
    let alerts: [AlertInfo]
    let section: SectionInfo?
    let upcoming: UpcomingInfo?
    let limitAhead: LimitAheadInfo?
    /** Road the driver most likely follows, from the car onwards. */
    let ahead: [GeoPoint]
    let events: [DriveEvent]
    /** No GPS (tunnel): position estimated along the road. */
    let estimated: Bool
    /** Control itinerary being driven. */
    let zone: ZoneInfo?
    /** The rain rule lowered limitKmh (130 → 110…): the sign shows a raindrop. */
    var rainLowered = false
    /** Next danger of the road ahead once announced (core HazardAhead): "Passage à niveau"… */
    var hazard: HazardInfo? = nil
    /** On a stretch the private radar cars keep driving at this time of the week (core PatrolWatch). */
    var patrol = false
    var lowerMusic = false
    /** Driving-test practice (core PracticeWatch); nil out of it. */
    var practice: PracticeInfo? = nil
    /** « Radar ignoré », while the driver can still take it back; nil otherwise. */
    var ignored: String? = nil
}

/** Driving-test practice: the next thing ahead, the vibrations to play now. */
struct PracticeInfo: Equatable {
    /** "Priorité à droite", "Stop"…; nil when nothing is near. */
    let label: String?
    let distanceM: Double
    /** The vibration it gave, as its number of pulses (its dots on screen). */
    let pulses: Int
    /** Vibrations to play now, as their number of pulses: 1 (information), 2 (priority to the right), 3 (too fast). */
    let buzzes: [Int]
    /** The roads loaded have no junctions yet: only dangers, radars and speed vibrate. */
    let noJunctions: Bool
}

/** A danger of the road ahead: what it is ([label]) and how far by the road. */
struct HazardInfo: Equatable {
    let label: String
    let distanceM: Double
}

/** What the sky looks like on screen (the core's SkyKind). */
enum SkyKind: String {
    case clear = "CLEAR", rain = "RAIN", snow = "SNOW", storm = "STORM", fog = "FOG"
}

/** The weather drawn over the screen: intensity from 0 (none) to 1 (downpour, thick fog). */
struct SkyLook: Equatable {
    var kind: SkyKind
    var intensity: Double
    static let clear = SkyLook(kind: .clear, intensity: 0)

    init(kind: SkyKind, intensity: Double) {
        self.kind = kind
        self.intensity = intensity
    }

    init(_ s: CoreSky) {
        self.init(kind: SkyKind(rawValue: s.kind) ?? .clear, intensity: Double(s.intensity))
    }

    /** How strongly the effect shows (the core's Sky.strength): an alert and music mode push it back. */
    func strength(alerting: Bool, musicFocus: Double) -> Double {
        Double(Bridge.shared.skyStrength(kind: kind.rawValue, intensity: Float(intensity), alerting: alerting, musicFocus: Float(musicFocus)))
    }

    static var flashMinMs: Int64 { Bridge.shared.skyFlashMinMs }
    static var flashMaxMs: Int64 { Bridge.shared.skyFlashMaxMs }
}

// MARK: - From the Kotlin views

private func optInt(_ v: Int32) -> Int? { v >= 0 ? Int(v) : nil }
private func optDouble(_ v: Double) -> Double? { v >= 0 ? v : nil }

private func geoPoints(_ flat: [KotlinDouble]) -> [GeoPoint] {
    var out: [GeoPoint] = []
    out.reserveCapacity(flat.count / 2)
    var i = 0
    while i + 1 < flat.count {
        out.append(GeoPoint(lat: flat[i].doubleValue, lon: flat[i + 1].doubleValue))
        i += 2
    }
    return out
}

extension RadarInfo {
    init(_ r: CoreRadar) {
        self.init(
            id: r.radarId,
            position: GeoPoint(lat: r.lat, lon: r.lon),
            kind: RadarKind(rawValue: r.kind) ?? .fixed,
            label: r.label,
            limitKmh: optInt(r.limitKmh),
            directionDeg: optDouble(r.directionDeg),
            senseKnown: r.senseKnown,
            measuresSpeed: r.measuresSpeed,
            mobile: r.mobile,
            reportedAt: r.reportedAtMs >= 0 ? Date(timeIntervalSince1970: Double(r.reportedAtMs) / 1000) : nil
        )
    }
}

extension RoadLine {
    init(_ r: CoreRoad) {
        self.init(points: geoPoints(r.points), roadClass: r.roadClass, keepInEssential: r.keepInEssential)
    }
}

extension ZoneInfo {
    init(_ z: CoreZone) {
        self.init(id: z.zoneId, points: geoPoints(z.points), lengthM: z.lengthM, remainingM: optDouble(z.remainingM))
    }
}

extension DriveEvent {
    init(_ e: CoreEvent) {
        self.init(
            kind: Kind(rawValue: e.kind) ?? .limitChanged,
            timeMs: e.timeMs,
            radar: e.radar.map(RadarInfo.init),
            distanceM: optDouble(e.distanceM),
            limitKmh: optInt(e.limitKmh),
            speedKmh: optDouble(e.speedKmh),
            wouldFlash: e.wouldFlash,
            points: Int(e.points),
            averageKmh: optDouble(e.averageKmh),
            level: OverspeedLevelKind(rawValue: e.level) ?? .none,
            resumed: e.resumed,
            fromKmh: optInt(e.fromKmh),
            toKmh: optInt(e.toKmh),
            text: e.text,
            cue: e.cue,
            urgent: e.urgent,
            note: e.note.map(SoundNote.init)
        )
    }
}

extension Snapshot {
    init(_ s: CoreSnapshot) {
        self.init(
            timeMs: s.timeMs,
            position: GeoPoint(lat: s.lat, lon: s.lon),
            speedKmh: optInt(s.speedKmh),
            accuracyM: optDouble(s.accuracyM),
            headingDeg: optDouble(s.headingDeg),
            roadName: s.roadName,
            roadClass: s.roadClass,
            limitKmh: optInt(s.limitKmh),
            limitSource: s.limitSource.flatMap(LimitSourceKind.init(rawValue:)),
            alerts: s.alerts.map {
                AlertInfo(radar: RadarInfo($0.radar), distanceM: $0.distanceM, limitKmh: optInt($0.limitKmh), overLimit: $0.overLimit, ageMs: $0.ageMs >= 0 ? $0.ageMs : nil)
            },
            section: s.section.map {
                SectionInfo(limitKmh: Int($0.limitKmh), averageKmh: $0.averageKmh, remainingM: $0.remainingM, lengthM: $0.lengthM, targetKmh: Int($0.targetKmh), lost: $0.lost)
            },
            upcoming: s.upcoming.map {
                UpcomingInfo(radar: RadarInfo($0.radar), distanceM: $0.distanceM, limitKmh: optInt($0.limitKmh), roadName: $0.roadName)
            },
            limitAhead: s.limitAheadKmh >= 0 ? LimitAheadInfo(distanceM: s.limitAheadM, limitKmh: Int(s.limitAheadKmh)) : nil,
            ahead: geoPoints(s.ahead),
            events: s.events.map(DriveEvent.init),
            estimated: s.estimated,
            zone: s.drivenZone.map(ZoneInfo.init),
            rainLowered: s.rainLowered,
            hazard: s.hazardLabel.map { HazardInfo(label: $0, distanceM: s.hazardM) },
            patrol: s.patrol,
            lowerMusic: s.lowerMusic,
            practice: s.practice
                ? PracticeInfo(label: s.practiceLabel, distanceM: s.practiceM, pulses: Int(s.practicePulses), buzzes: s.practiceBuzzes.map { $0.intValue }, noJunctions: s.practiceNoJunctions)
                : nil,
            ignored: s.ignored
        )
    }
}

/** The driver's limit rules (rain, licence), for the radar signs drawn on the maps. */
struct LimitRules: Equatable {
    let raining: Bool
    let probationary: Bool

    /** A radar's limit for this driver (the core's SpeedRules.radarLimit); nil without one. */
    func limit(_ r: RadarInfo) -> Int? {
        guard r.measuresSpeed, let l = r.limitKmh else { return nil }
        return Int(Bridge.shared.effectiveLimit(limitKmh: Int32(l), raining: raining, probationary: probationary))
    }
}

/** Smooth car arrow between two GPS fixes (the core's Glide). Main thread. */
final class CarGlide {
    private let core = Bridge.shared.glide()

    func fix(_ s: Snapshot, nowMs: Int64) {
        var flat: [KotlinDouble] = []
        flat.reserveCapacity(s.ahead.count * 2)
        for p in s.ahead {
            flat.append(KotlinDouble(value: p.lat))
            flat.append(KotlinDouble(value: p.lon))
        }
        Bridge.shared.glideFix(g: core, lat: s.position.lat, lon: s.position.lon, speedKmh: Int32(s.speedKmh ?? -1),
                               headingDeg: s.headingDeg ?? -1, ahead: flat, nowMs: nowMs)
    }

    /** No fix yet: the phone's last known position, standing still. */
    func place(_ p: GeoPoint, nowMs: Int64) {
        Bridge.shared.glideFix(g: core, lat: p.lat, lon: p.lon, speedKmh: -1, headingDeg: -1, ahead: [], nowMs: nowMs)
    }

    /** The arrow now: position and heading (nil unknown); nil before the first fix. */
    func at(nowMs: Int64) -> (position: GeoPoint, headingDeg: Double?)? {
        guard let g = Bridge.shared.glideAt(g: core, nowMs: nowMs) else { return nil }
        return (GeoPoint(lat: g.lat, lon: g.lon), g.headingDeg >= 0 ? g.headingDeg : nil)
    }
}

/** One part of a version's notes ("Nouveautés", "Corrections"…), read by the core (ReleaseNotes). */
struct NoteSection: Equatable, Identifiable {
    let title: String
    let items: [String]

    var id: String { title }

    /** A release text, as the core reads it: headings, lines, marks taken off; empty if it says nothing. */
    static func parse(_ text: String) -> [NoteSection] {
        Bridge.shared.releaseNotes(text: text).map { NoteSection(title: $0.title, items: $0.items) }
    }
}
