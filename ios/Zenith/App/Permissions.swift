import CoreLocation
import CoreMotion
import MediaPlayer
import Observation
import UIKit
import UserNotifications

/**
 * The authorizations Zenith asks for, as on Android (explained before iOS's own prompt): position
 * (then "Toujours"), notifications, motion (start while riding), all required; Apple Music only
 * recommended, like Android's music access. Inside LiveContainer, whose authorizations they are and
 * which may not pass them on, only the exact position is required: the rest works if it works.
 * [refresh] reads them again (at launch and each return to the app). Main thread.
 */
@Observable
final class Permissions: NSObject, CLLocationManagerDelegate {
    static let shared = Permissions()

    enum Location { case notAsked, denied, whenInUse, always }

    private(set) var location = Location.notAsked
    /**
     * The iPhone's own Location Services switch: off, iOS reports Zenith as refused though its own
     * setting is fine; the welcome then says to turn the switch on (part of the location step).
     */
    private(set) var servicesOn = true
    /** « Position exacte »: without it iOS gives a place to a few kilometres, and no radar can be told. */
    private(set) var precise = true
    private(set) var notifications = false
    private(set) var notificationsAsked = false
    private(set) var motion = false
    private(set) var motionAsked = false
    private(set) var appleMusic = false
    private(set) var appleMusicAsked = false

    /** The two readings iOS answers later have come once: before that, nobody knows what is missing. */
    var known: Bool { servicesRead && notificationsRead }
    private var servicesRead = false
    private var notificationsRead = false

    @ObservationIgnored private let manager = CLLocationManager()
    @ObservationIgnored private let activity = CMMotionActivityManager()

    override init() {
        super.init()
        manager.delegate = self
        refresh()
    }

    /** The position allows a drive; « Toujours » is required too, except inside LiveContainer. */
    var locationEnough: Bool {
        servicesOn && precise && (location == .always || (LiveContainer.inside && location == .whenInUse))
    }

    /** Everything granted (the drive screen opens); the motion start counts only when wanted. */
    var allGranted: Bool { missing == 0 }

    /** How many required authorizations are still missing; Apple Music is recommended, it never counts. */
    var missing: Int {
        var n = 0
        if !locationEnough { n += 1 }
        if LiveContainer.inside { return n }
        if !notifications { n += 1 }
        // A device without motion coprocessor (some iPads) cannot give it: never blocks the welcome.
        if SettingsStore.shared.motionWanted && CMMotionActivityManager.isActivityAvailable() && !motion { n += 1 }
        return n
    }

    func refresh() {
        switch manager.authorizationStatus {
        case .authorizedAlways: location = .always
        case .authorizedWhenInUse: location = .whenInUse
        case .denied, .restricted: location = .denied
        default: location = .notAsked
        }
        // Unknown before iOS was asked.
        let exact = location == .notAsked || location == .denied || manager.accuracyAuthorization == .fullAccuracy
        if precise != exact { precise = exact }
        // Apple: not on the main thread (it may wait on the location daemon).
        DispatchQueue.global(qos: .userInitiated).async {
            let on = CLLocationManager.locationServicesEnabled()
            DispatchQueue.main.async {
                if self.servicesOn != on { self.servicesOn = on }
                if !self.servicesRead { self.servicesRead = true }
            }
        }
        let m = CMMotionActivityManager.authorizationStatus()
        motion = m == .authorized
        motionAsked = m != .notDetermined
        let music = MPMediaLibrary.authorizationStatus()
        appleMusic = music == .authorized
        appleMusicAsked = music != .notDetermined
        UNUserNotificationCenter.current().getNotificationSettings { s in
            DispatchQueue.main.async {
                self.notifications = s.authorizationStatus == .authorized || s.authorizationStatus == .provisional
                self.notificationsAsked = s.authorizationStatus != .notDetermined
                if !self.notificationsRead { self.notificationsRead = true }
            }
        }
    }

    /** First "while using", then "always" (iOS asks the second step itself). Asked twice: the settings. */
    func requestLocation() {
        switch location {
        case .notAsked: manager.requestWhenInUseAuthorization()
        case .whenInUse: manager.requestAlwaysAuthorization()
        case .denied: openSettings()
        case .always: break
        }
    }

    func requestNotifications() {
        if notificationsAsked && !notifications { return openSettings() }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in
            DispatchQueue.main.async { self.refresh() }
        }
    }

    /** iOS asks for motion on the first activity query. */
    func requestMotion() {
        if motionAsked && !motion { return openSettings() }
        let now = Date()
        activity.queryActivityStarting(from: now.addingTimeInterval(-60), to: now, to: .main) { _, _ in
            self.refresh()
            MotionStarter.shared.sync()
        }
    }

    func requestAppleMusic() {
        if appleMusicAsked && !appleMusic { return openSettings() }
        MPMediaLibrary.requestAuthorization { _ in
            DispatchQueue.main.async { self.refresh() }
        }
    }

    /** Zenith's page in the iOS settings. */
    func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UiSound.open(url) }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        refresh()
        MotionStarter.shared.sync()
    }
}
