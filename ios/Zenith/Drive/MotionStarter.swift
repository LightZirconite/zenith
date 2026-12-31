import CoreLocation
import CoreMotion
import ZenithCore

/**
 * "Démarrage automatique" on iOS: with the position "Toujours", significant location changes wake
 * Zenith in the background (about every 500 m, nearly no battery, app closed); the motion
 * coprocessor then says whether the phone rides in a vehicle, and the drive starts by itself (a
 * notification says so: the small window opens once Zenith is opened). Walking, running or cycling
 * for sure ends a drive it started, once slow ([DriveEngine.motionExit]). The coprocessor sometimes
 * says "in a vehicle" on a sofa: such a drive stays hidden until the GPS proves the car moves, and
 * ends without a trace if it never does (core DriveConfirm).
 *
 * The coprocessor may also say nothing useful (a phone in a passenger's hand): two places far apart
 * in little time are a ride too (core RideWatch), and prove it at a car's speed.
 *
 * A drive starts when the phone gets into a vehicle, not each time iOS says it is in one (Android
 * only hears of the entry): after "Arrêter" or a false start, nothing starts until the phone has
 * been seen out of the vehicle (settings.motionQuietSince), or a stop while still driving would
 * start again at once. After a false start, going 400 m away is enough: it did ride. iOS hands no
 * activity to a suspended app, so each wake reads what happened meanwhile from the coprocessor's
 * history: that is also where the end of a trip is seen (walking), which lifts the pause left by "Arrêter".
 *
 * The significant changes are also watched during any real drive, whatever the setting: if iOS kills
 * Zenith then, the next one (about 500 m further, a few minutes at most) opens it again in the
 * background, and the drive goes on ([DriveEngine.resumeCut]). Main thread.
 */
final class MotionStarter: NSObject, CLLocationManagerDelegate {
    static let shared = MotionStarter()

    private let manager = CLLocationManager()
    private let activity = CMMotionActivityManager()
    private var watching = false
    /** The significant changes are on, for the automatic start or for the drive under way. */
    private var following = false

    /** A place iOS gave, kept from one wake to the next: the app may be closed between them. */
    private struct Seen: Codable {
        let lat: Double
        let lon: Double
        let ms: Int64
        let accuracyM: Double
        let speedKmh: Double

        init(_ loc: CLLocation) {
            lat = loc.coordinate.latitude
            lon = loc.coordinate.longitude
            ms = Int64(loc.timestamp.timeIntervalSince1970 * 1000)
            accuracyM = loc.horizontalAccuracy
            speedKmh = loc.speed >= 0 ? loc.speed * 3.6 : -1
        }
    }

    /** Where iOS last woke Zenith up. */
    private static let seenKey = "ride_seen"
    /** Where a drive started by itself ended without ever driving. */
    private static let falseStartKey = "ride_false_start"

    private static func kept(_ key: String) -> Seen? {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(Seen.self, from: $0) }
    }

    private static func keep(_ place: Seen?, _ key: String) {
        if let data = place.flatMap({ try? JSONEncoder().encode($0) }) {
            UserDefaults.standard.set(data, forKey: key)
        } else {
            UserDefaults.standard.removeObject(forKey: key)
        }
    }

    override init() {
        super.init()
        manager.delegate = self
    }

    /** Follows the setting and the permissions; called at launch, on a background wake and when they change. */
    func sync() {
        let always = DriveModel.shared.paused == nil && manager.authorizationStatus == .authorizedAlways
        let want = SettingsStore.shared.autoStart && always
        // A drive under way, or one iOS cut and that this very launch may take up again.
        let follow = want || (always && (DriveEngine.shared.realDrive || DriveEngine.cutDrive != nil))
        if follow != following {
            following = follow
            if follow { manager.startMonitoringSignificantLocationChanges() } else { manager.stopMonitoringSignificantLocationChanges() }
        }
        let listen = want && Self.coprocessor
        if listen && !watching {
            watching = true
            activity.startActivityUpdates(to: .main) { [weak self] a in
                if let a { self?.onActivity(a) }
            }
        } else if !listen && watching {
            watching = false
            activity.stopActivityUpdates()
        }
    }

    /** The coprocessor may be asked. Refused, the places alone tell a ride. */
    private static var coprocessor: Bool {
        CMMotionActivityManager.isActivityAvailable()
            && CMMotionActivityManager.authorizationStatus() != .denied
            && CMMotionActivityManager.authorizationStatus() != .restricted
    }

    private func onActivity(_ a: CMMotionActivity) {
        guard SettingsStore.shared.autoStart else { return }
        note(a)
        if a.automotive && a.confidence != .low {
            startIfIdle()
        } else if (a.walking || a.running || a.cycling) && a.confidence == .high {
            // Out of the vehicle: a drive the riding started ends, and the next ride is a new one.
            DriveEngine.shared.motionExit()
            SettingsStore.shared.motionQuietSince = 0
        }
    }

    /** What one activity says of the trip: out of the vehicle, a new drive may start; walking for sure, the trip is over. */
    private func note(_ a: CMMotionActivity) {
        let settings = SettingsStore.shared
        let at = Int64(a.startDate.timeIntervalSince1970 * 1000)
        let onFoot = a.walking || a.running || a.cycling
        if !a.automotive && a.confidence != .low && (onFoot || a.stationary) && at >= settings.motionQuietSince {
            settings.motionQuietSince = 0
        }
        if onFoot && a.confidence == .high && at >= settings.autoPauseSince { DriveEngine.shared.tripEnded() }
    }

    /** Woken by a significant change: what happened since the last drive, and is the phone riding now? */
    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard DriveModel.shared.paused == nil else { return }
        guard let here = locations.last.map(Seen.init) else { return }
        // Kept during a drive too, or its end would look like a long rest at its start.
        let before = Self.kept(Self.seenKey)
        Self.keep(here, Self.seenKey)
        if DriveEngine.shared.running || DriveEngine.shared.resumeCut() { return }
        let settings = SettingsStore.shared
        guard settings.autoStart else {
            // Nothing left to pick up: no need of the changes any more.
            sync()
            return
        }
        let place = Self.place(here)
        // Still for long around one place: the trip before is over, whatever iOS said of it.
        if let before, Bridge.shared.rideRested(before: Self.place(before), place: place) {
            settings.motionQuietSince = 0
            DriveEngine.shared.tripEnded()
        }
        // Gone from where a drive ended without ever driving (a jam, no GPS): the phone does ride.
        if let start = Self.kept(Self.falseStartKey), Bridge.shared.rideAway(from: Self.place(start), place: place) {
            Self.keep(nil, Self.falseStartKey)
            settings.motionQuietSince = 0
        }
        let riding = Bridge.shared.riding(place: place, before: before.map(Self.place))
        guard Self.coprocessor else {
            if riding { startIfIdle(seenFromAfar: true) }
            return
        }
        let now = Date()
        // Back to the last "Arrêter" or false start (the coprocessor keeps a week), the last 3 minutes at least.
        let marks = [settings.motionQuietSince, settings.autoPauseSince].filter { $0 > 0 }.map { Date(timeIntervalSince1970: Double($0) / 1000) }
        let from = max(min(marks.min() ?? now, now.addingTimeInterval(-180)), now.addingTimeInterval(-Self.historyS))
        activity.queryActivityStarting(from: from, to: now, to: .main) { [weak self] list, _ in
            guard let self else { return }
            let list = list ?? []
            list.forEach(self.note)
            // The last thing it was sure of: a phone in the hand often says nothing for a while.
            let said = list.last { $0.confidence != .low && ($0.automotive || $0.stationary || $0.walking || $0.running || $0.cycling) }
            if said?.automotive == true {
                self.startIfIdle()
            } else if riding && said?.cycling != true && said?.running != true {
                self.startIfIdle(seenFromAfar: true)
            }
        }
    }

    private static func place(_ s: Seen) -> RideWatch.Place {
        Bridge.shared.ridePlace(lat: s.lat, lon: s.lon, ms: s.ms, accuracyM: s.accuracyM, speedKmh: s.speedKmh)
    }

    /** A drive started by itself ended without ever driving, the phone at [loc] (nil: no GPS, so where iOS last saw it). */
    func falseStart(at loc: CLLocation?) {
        Self.keep(loc.map(Seen.init) ?? Self.kept(Self.seenKey), Self.falseStartKey)
    }

    /** Activity history read on a wake, and how long a stopped drive holds the next start at most. */
    private static let historyS: TimeInterval = 12 * 3600

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        sync()
    }

    /** [seenFromAfar]: known by the way done only, no word of a vehicle from the coprocessor. */
    private func startIfIdle(seenFromAfar: Bool = false) {
        let settings = SettingsStore.shared
        let quiet = settings.motionQuietSince
        // Still in the vehicle of the drive that was stopped (12 h at most, like the pause after "Arrêter").
        if quiet > 0 && Date().timeIntervalSince1970 * 1000 - Double(quiet) < Self.historyS * 1000 { return }
        guard !DriveEngine.shared.running, DriveEngine.shared.autoStartAllowed else { return }
        DriveEngine.shared.start(origin: .motion, seenFromAfar: seenFromAfar)
    }
}
