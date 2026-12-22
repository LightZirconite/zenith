import CoreLocation
import CoreMotion

/**
 * "Démarrage en roulant" on iOS: with the position "Toujours", significant location changes wake
 * Zenith in the background (about every 500 m, nearly no battery, app closed); the motion
 * coprocessor then says whether the phone rides in a vehicle, and the drive starts by itself (a
 * notification says so: the small window opens once Zenith is opened). Walking, running or cycling
 * for sure ends a drive it started, once slow ([DriveEngine.motionExit]). The coprocessor sometimes
 * says "in a vehicle" on a sofa: such a drive stays hidden until the GPS proves the car moves, and
 * ends without a trace after 5 min if it never does (core DriveConfirm).
 *
 * A drive starts when the phone gets into a vehicle, not each time iOS says it is in one (Android
 * only hears of the entry): after "Arrêter" or a false start, nothing starts until the phone has
 * been seen out of the vehicle (settings.motionQuietSince), or a stop while still driving would
 * start again at once. iOS hands no activity to a suspended app, so each wake reads what happened meanwhile from
 * the coprocessor's history: that is also where the end of a trip is seen (walking), which lifts
 * the pause left by "Arrêter".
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

    override init() {
        super.init()
        manager.delegate = self
    }

    /** Follows the setting and the permissions; called at launch, on a background wake and when they change. */
    func sync() {
        let always = manager.authorizationStatus == .authorizedAlways
        let want = SettingsStore.shared.motionWanted && always
            && CMMotionActivityManager.isActivityAvailable()
            && CMMotionActivityManager.authorizationStatus() != .denied
            && CMMotionActivityManager.authorizationStatus() != .restricted
        // A drive under way, or one iOS cut and that this very launch may take up again.
        let follow = want || (always && (DriveEngine.shared.realDrive || DriveEngine.cutDrive != nil))
        if follow != following {
            following = follow
            if follow { manager.startMonitoringSignificantLocationChanges() } else { manager.stopMonitoringSignificantLocationChanges() }
        }
        if want && !watching {
            watching = true
            activity.startActivityUpdates(to: .main) { [weak self] a in
                if let a { self?.onActivity(a) }
            }
        } else if !want && watching {
            watching = false
            activity.stopActivityUpdates()
        }
    }

    private func onActivity(_ a: CMMotionActivity) {
        guard SettingsStore.shared.motionWanted else { return }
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
        if DriveEngine.shared.running || DriveEngine.shared.resumeCut() { return }
        let settings = SettingsStore.shared
        guard settings.motionWanted else {
            // Nothing left to pick up: no need of the changes any more.
            sync()
            return
        }
        let now = Date()
        // Back to the last "Arrêter" or false start (the coprocessor keeps a week), the last 3 minutes at least.
        let marks = [settings.motionQuietSince, settings.autoPauseSince].filter { $0 > 0 }.map { Date(timeIntervalSince1970: Double($0) / 1000) }
        let from = max(min(marks.min() ?? now, now.addingTimeInterval(-180)), now.addingTimeInterval(-Self.historyS))
        activity.queryActivityStarting(from: from, to: now, to: .main) { [weak self] list, _ in
            guard let self, let list else { return }
            list.forEach(self.note)
            guard let last = list.last, last.automotive, last.confidence != .low else { return }
            self.startIfIdle()
        }
    }

    /** Activity history read on a wake, and how long a stopped drive holds the next start at most. */
    private static let historyS: TimeInterval = 12 * 3600

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        sync()
    }

    private func startIfIdle() {
        let settings = SettingsStore.shared
        let quiet = settings.motionQuietSince
        // Still in the vehicle of the drive that was stopped (12 h at most, like the pause after "Arrêter").
        if quiet > 0 && Date().timeIntervalSince1970 * 1000 - Double(quiet) < Self.historyS * 1000 { return }
        guard !DriveEngine.shared.running, DriveEngine.shared.autoStartAllowed else { return }
        DriveEngine.shared.start(origin: .motion)
    }
}
