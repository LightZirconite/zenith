import AVFoundation
import CoreLocation
import Foundation
import UIKit
import UserNotifications
import ZenithCore

/**
 * Runs a drive, like Android's DriveService: GPS (as fast as the receiver goes) → core
 * DrivingSession → shared state, sounds, voice, GPX, Live Activity. Keeps alerting with the screen
 * off or Waze / Maps in front (background location + audio). The pipeline runs on its own queue,
 * one fix after the other, about once a second; the big number comes from each fix on the main
 * thread at once. A failing step is skipped (the Kotlin bridge catches): a drive never stops on an
 * error. Start / stop and audio on the main thread.
 */
final class DriveEngine: NSObject, CLLocationManagerDelegate {
    static let shared = DriveEngine()

    private let model = DriveModel.shared
    private let settings = SettingsStore.shared
    private let queue = DispatchQueue(label: "zenith-drive", qos: .userInitiated)

    // Main thread.
    private(set) var running = false
    private var origin = DriveOrigin.hand
    /** The simulated drive (core DemoDrive): the hidden demo, or the practice's. */
    private var demo = false
    /** A drive on the road, not a simulated one. */
    var realDrive: Bool { running && !demo }
    /** The driving-test practice: no sound at all from Zenith, light vibrations instead (Buzzer). */
    private var practice: Bool { origin == .practice }
    private var manager: CLLocationManager?
    private var backgroundActivity: CLBackgroundActivitySession?
    private var data: DriveData?
    private var sounds: AlertSounds?
    private var weatherTask: Task<Void, Never>?
    private var liveSpeed = Bridge.shared.speedStabilizer()
    private var lastPipelineFixMs: Int64 = 0
    private var dangerBeeps = Bridge.shared.dangerBeeps()
    /** The radar the driver is too fast for, as last seen: wall time (ms), distance, speed (m/s). Nil: none. */
    private var danger: (id: String, seenMs: Int64, distanceM: Double, speedMps: Double)? {
        didSet { beat(danger != nil) }
    }
    private var dangerTimer: Timer?
    private var batteryTimer: Timer?
    private var audioReset: NSObjectProtocol?
    private var lastWeatherMs: Int64 = 0
    private var ending = false
    /** Of the drive just stopped, still to put away ([putAway]). */
    private var leftovers = false
    private var generation = 0
    /** A drive iOS had killed, started again: it keeps its origin and is no false start. */
    private var resumed = false
    /**
     * Started by the riding, which the coprocessor sometimes says on a sofa: the drive stays hidden
     * (nothing on screen, no sound, no volume raised, no notification) until the GPS proves the car
     * moves (core DriveConfirm), and ends without a trace if it never does.
     */
    private var hidden = false
    private var confirm: DriveConfirm?
    private var seenFromAfar = false
    /** When the receiver last gave a fix; nil before the first one. */
    private var lastSignal: Date?
    /** When Wi-Fi or the cell towers last gave a position: the phone is not lost, but no radar is announced on it. */
    private var lastRough: Date?
    /** When the drive began to show: a GPS that never comes is told from there (core GpsLoss.never). */
    private var shownSince = Date()
    /** The speed shown at the last fix (-1 unknown): a stopped car waits longer before "GPS perdu" (core GpsLoss). */
    private var lastSignalKmh: Int32 = -1
    /** Location turned off, or Zenith's permission taken back, during the drive. */
    private var locationOff = false
    /** When the running drive was last marked alive in UserDefaults (resumed after a kill, see start). */
    private var aliveMarkedAt = Date.distantPast
    /** A newer version waits, and this drive tells it ([remindUpdate]). */
    private var updateWaits = false
    private var appliedProfile: (Bool, Bool, Bool, Bool)?
    /** The local GPX or the next simulated fix to continue after a pause. */
    private var recording = ""
    private var demoNext = 0
    private var trip: TripStats?

    // Drive queue.
    private var session: DrivingSession?
    private var recorder: TripRecorder?
    private var parking: ParkDetector?
    private var radarData: RadarData?
    private var radarIndex: RadarIndex?
    /** The phone left the vehicle (a drive of origin .motion ends with it), core VehicleExit. */
    private var vehicleExit: VehicleExit?
    /** The roads around feed only the small window: worked out while it may show (PipController.needsRoads). */
    private var roadsWanted = true
    /** Their turn came while they were not wanted: worked out as soon as they are. */
    private var roadsLate = false
    /** Road network of the drive (the tiles around the car, or the demo's). */
    private var roadNetwork: () -> RoadNetwork? = { nil }
    /** The same, for Zenith's own map ([SimpleMap]). Never from the main thread: the drive queue may be busy. */
    var roads: RoadNetwork? { queue.sync { roadNetwork() } }
    private var queueGeneration = 0
    private var lastFixTimeMs: Int64 = 0
    private var lastFixWall: Date?
    private var lastNearbyMs: Int64 = 0
    private var coastTimer: DispatchSourceTimer?

    /** The start under way comes from a link that opens Zenith: no notification to say so. */
    private var linked = false
    /** Fixes handed to the drive queue and not yet taken up. */
    private let queuedLock = NSLock()
    private var queuedFixes = 0

    private static let weatherEvery: TimeInterval = 600
    private static let batteryEvery: TimeInterval = 60
    /** A fix older than this when it is handed over is a remembered position, not the GPS now. */
    private static let maxFixAge: TimeInterval = 10
    /** The "Zenith est en route" notification. */
    private static let startedNotice = "drive-start"
    /**
     * "Zenith s'est arrêté", put off every minute while the drive is alive: iOS shows it by itself
     * once nobody does any more (Zenith killed, crashed). A touch takes the drive up again.
     */
    static let cutNotice = "drive-cut"
    private static let cutNoticeAfter: TimeInterval = 180
    /** A drive under way, kept while it runs (Android's drive_origin): iOS may kill the app mid-drive. */
    private static let originKey = "drive_origin"
    private static let aliveKey = "drive_alive"
    /** A drive marked alive this recently, then killed, is the one picked up again. */
    private static let resumeWithin: TimeInterval = 15 * 60

    // MARK: - Start / stop

    /**
     * [simulated]: the practice on the simulated drive (Réglages, « Essayer sur un trajet simulé »).
     * [resuming]: [asked] is the drive iOS cut a moment ago ([resumeCut]).
     * [seenFromAfar]: riding known by the way done only (core RideWatch), so asked for a car's speed.
     */
    func start(origin asked: DriveOrigin = .hand, simulated practiceDemo: Bool = false, resuming: Bool = false, seenFromAfar: Bool = false, fromPause: Bool = false) {
        let pause = model.paused
        guard (pause != nil) == fromPause else { return }
        guard !running else {
            // "Démarrer", or the car connecting, while a drive started by itself waits for the road: it shows now.
            if hidden && (asked == .hand || asked == .car) { reveal(by: asked) }
            return
        }
        // No drive without the position: it would show and say nothing. Started by itself in the
        // background, iOS cuts the GPS without "Toujours".
        let simulated = asked == .demo || practiceDemo
        guard Self.mayLocate(asked, simulated: simulated) else {
            NSLog("Zenith: no location permission, drive not started")
            return
        }
        // Started by hand (the practice too): a pause of the automatic start (stop by hand earlier) is over.
        if asked == .hand || (asked == .practice && !simulated) { settings.autoPauseSince = 0 }
        // iOS killed the app during a drive, which starts again by itself: the same drive goes on.
        let resumed = resuming || (fromPause && !simulated) ? asked : (asked == .motion || asked == .car ? Self.cutDrive : nil)
        putAway()
        running = true
        self.origin = resumed ?? asked
        self.resumed = resumed != nil
        demo = resumed == nil && simulated
        hidden = self.origin == .motion && resumed == nil
        confirm = nil
        self.seenFromAfar = seenFromAfar
        ending = false
        lastSignal = nil
        lastRough = nil
        shownSince = Date()
        lastSignalKmh = -1
        locationOff = false
        Bridge.shared.gpsVoiceReset()
        generation += 1
        let gen = generation
        lastPipelineFixMs = 0
        dangerBeeps = Bridge.shared.dangerBeeps()
        danger = nil
        appliedProfile = nil
        liveSpeed = Bridge.shared.speedStabilizer()
        trip = pause?.trip ?? Bridge.shared.tripStats()
        recording = pause?.recording ?? ""
        demoNext = Int(pause?.demoNext ?? 0)
        // The origin of the drive, the one picked up again included.
        let origin = self.origin
        if !hidden {
            Fluid.shared.driveStarted()
            model.started(origin, demo: demo)
        }
        // The phone silenced for the practice (not its simulated drive, tried at home); any other
        // drive first puts back what a practice that ended badly left silenced.
        if practice && !demo { PracticeSilence.apply() } else { PracticeSilence.restore() }
        sounds = AlertSounds()
        AlertSounds.drive = sounds
        if !hidden { UIApplication.shared.isIdleTimerDisabled = true }
        // The practice keeps Zenith in front, the only way iOS lets it vibrate softly (Buzzer): in
        // the pocket, the proximity sensor turns the screen off and its touches with it.
        UIDevice.current.isProximityMonitoringEnabled = practice
        UIDevice.current.isBatteryMonitoringEnabled = true
        if demo { startDemo(gen) } else { startLive(gen) }
        // The demo tile missing stops the drive at once: nothing more to set up.
        guard running, generation == gen else { return }
        if fromPause { model.savePause(nil) }
        if !demo && !hidden { markAlive(force: true) }
        MotionStarter.shared.sync()
        // After the session is on the drive queue: the demo too follows the settings.
        applyProfile()
        // What the drive costs, for « Relevé de fluidité ».
        tellBattery()
        let readings = Timer(timeInterval: Self.batteryEvery, repeats: true) { [weak self] _ in self?.tellBattery() }
        readings.tolerance = 5
        RunLoop.main.add(readings, forMode: .common)
        batteryTimer = readings
        // iOS restarted its audio services: every player made before is dead, the alerts would stay silent.
        audioReset = NotificationCenter.default.addObserver(forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: .main) { [weak self] _ in
            guard let self, self.running else { return }
            self.sounds?.shutdown()
            self.sounds = AlertSounds()
            self.sounds?.prepare()
            AlertSounds.drive = self.sounds
        }
        // The rest once the screen has moved: done at once, it would freeze "Démarrer"'s movement.
        guard !hidden else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.settleS) { [weak self] in
            guard let self, self.generation == gen else { return }
            self.present()
        }
        remindUpdate()
        // Started by itself (car, riding, or picked up again), Zenith in the background: a notification says so and opens it.
        if (origin == .car || origin == .motion || self.resumed) && !practice && !linked && UIApplication.shared.applicationState != .active { notifyStarted() }
    }

    /**
     * A shortcut starts the drive: the car's automation (CarPlay, Bluetooth), Siri. It was asked for,
     * so it always starts, whatever the setting of the automatic start or an "Arrêter" before; what
     * iOS then refuses is said, or the driver would believe the alerts on.
     */
    func startFromShortcut() {
        guard model.paused == nil else { return }
        settings.autoPauseSince = 0
        start(origin: .car)
        guard !running else { return }
        let content = UNMutableNotificationContent()
        content.title = "Zenith n'a pas pu démarrer"
        content.body = "Autorise la position « Toujours » : Réglages de l'iPhone, Zenith, Position."
        content.interruptionLevel = .timeSensitive
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.startedNotice, content: content, trigger: nil))
    }

    /** The same from the link LiveContainer opens, Zenith on screen. */
    func startFromCarLink() {
        linked = true
        startFromShortcut()
        linked = false
    }

    /**
     * A shortcut stops the drive: the car's automation, Siri. Often the end of the trip, so no long
     * pause as after "Arrêter" on the screen; still in the vehicle, riding on starts nothing again.
     */
    func stopFromShortcut() {
        guard running else { return }
        stop(stillRiding: true)
    }

    /** Volume, music and Live Activity of a drive that shows; none of them in the practice. */
    private func present() {
        guard !practice else { return }
        sounds?.prepare()
        VolumeRaiser.shared.raise()
        MusicCenter.shared.activate()
        if settings.liveActivity { LiveActivityManager.shared.start(demo: demo) }
    }

    /**
     * The hidden drive is confirmed: the car moves, or [by] says who else started it now ("Démarrer"
     * touched, the car's shortcut). It shows and sounds as any drive. Main thread.
     */
    private func reveal(by: DriveOrigin? = nil) {
        guard running, hidden else { return }
        hidden = false
        shownSince = Date()
        if let by { origin = by }
        if origin == .hand { settings.autoPauseSince = 0 }
        Fluid.shared.driveStarted()
        tellBattery()
        model.started(origin, demo: false)
        UIApplication.shared.isIdleTimerDisabled = true
        markAlive(force: true)
        present()
        if origin != .hand && !linked && UIApplication.shared.applicationState != .active { notifyStarted() }
        remindUpdate()
    }

    /**
     * A drive that started by itself, its driver may never open Zenith: an update that waits is said
     * once, the car well under way and no radar near, and a notification stays at the arrival. The
     * drive itself goes on whatever the version: the alerts are never held back.
     */
    private func remindUpdate() {
        guard !demo, origin == .motion || origin == .car else { return }
        let gen = generation
        Task { @MainActor in
            guard await Updater.shared.waiting(), generation == gen, running, Updater.shared.reminds else { return }
            updateWaits = true
            while true {
                try? await Task.sleep(nanoseconds: 2_000_000_000)
                guard generation == gen, running else { return }
                let s = model.snapshot
                let alerting = sounds?.speaking == true || s == nil || s?.alerts.isEmpty == false || s?.section != nil
                let shownMs = Int64(Date().timeIntervalSince(shownSince) * 1_000)
                if Bridge.shared.updateCalm(shownMs: shownMs, speedKmh: Int32(s?.speedKmh ?? -1), alerting: alerting) { break }
            }
            Updater.shared.reminded()
            if settings.voice { sounds?.play(Bridge.shared.chime(), Bridge.shared.updateSpoken(late: Updater.shared.late)) }
        }
    }

    private func notifyStarted() {
        let content = UNMutableNotificationContent()
        content.title = "Zenith est en route"
        content.body = "Les alertes radars sont actives. Touche pour ouvrir la petite fenêtre."
        content.interruptionLevel = .timeSensitive
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.startedNotice, content: content, trigger: nil))
    }

    /**
     * Does the position allow this drive? A [simulated] one needs none; a drive started by itself
     * runs in the background, where only "Toujours" keeps the GPS on; by hand (the practice too), or
     * by a shortcut with Zenith on screen (always so inside LiveContainer), "Lorsque l'app est active" is enough.
     */
    private static func mayLocate(_ origin: DriveOrigin, simulated: Bool) -> Bool {
        if simulated { return true }
        switch CLLocationManager().authorizationStatus {
        case .authorizedAlways: return true
        case .authorizedWhenInUse:
            let onScreen = LiveContainer.inside || UIApplication.shared.applicationState == .active
            return origin == .hand || origin == .practice || (origin == .car && onScreen)
        default: return false
        }
    }

    /**
     * What had started the drive iOS killed a moment ago (marked alive within [resumeWithin]); nil:
     * none, or it ended properly. A start by hand or a demo is always a new drive.
     */
    static var cutDrive: DriveOrigin? {
        let alive = UserDefaults.standard.double(forKey: aliveKey)
        guard let was = lastDrive, alive > 0, Date().timeIntervalSince1970 - alive < resumeWithin else { return nil }
        return was
    }

    /** What started the drive written down as under way, however long ago. */
    private static var lastDrive: DriveOrigin? {
        UserDefaults.standard.string(forKey: originKey).flatMap(DriveOrigin.init(rawValue:))
    }

    /**
     * The drive iOS killed goes on, whatever the setting of the automatic start: the driver believes
     * the alerts on. Asked when iOS wakes Zenith up on the road (MotionStarter) and when Zenith comes
     * back in front. Not right after a crash, which could come again at once.
     */
    @discardableResult
    func resumeCut() -> Bool {
        guard !running, model.paused == nil, let was = Self.cutDrive, !CrashGuard.shared.crashedRecently else { return false }
        start(origin: was, resuming: true)
        return running
    }

    /** "Zenith s'est arrêté" was touched: the same drive goes on, or a new one of its kind when it is long gone. */
    func resumeFromNotice() {
        guard !running, let was = Self.lastDrive else { return }
        if Self.cutDrive != nil { start(origin: was, resuming: true) } else { start(origin: was == .practice ? .practice : .hand) }
    }

    /** Main thread: the drive under way is written down, at most once a minute ([force]: now), and its end's notice put off. */
    private func markAlive(force: Bool = false) {
        let now = Date()
        guard force || now.timeIntervalSince(aliveMarkedAt) >= 60 else { return }
        aliveMarkedAt = now
        let d = UserDefaults.standard
        d.set(origin.rawValue, forKey: Self.originKey)
        d.set(now.timeIntervalSince1970, forKey: Self.aliveKey)
        let content = UNMutableNotificationContent()
        content.title = practice ? "L'entraînement s'est arrêté" : "Zenith s'est arrêté, plus d'alertes"
        content.body = practice ? "Zenith ne vibre plus. Touche pour le reprendre." : "Touche pour reprendre la conduite."
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        let later = UNTimeIntervalNotificationTrigger(timeInterval: Self.cutNoticeAfter, repeats: false)
        let notices = UNUserNotificationCenter.current()
        // A drive is on (again): what a former one left on the lock screen is no longer true.
        if force { notices.removeDeliveredNotifications(withIdentifiers: [Self.cutNotice]) }
        notices.add(UNNotificationRequest(identifier: Self.cutNotice, content: content, trigger: later))
    }

    /**
     * [stillRiding]: the phone may well still be in the moving vehicle (stopped by hand, false
     * start in a jam), so riding on must not start a new drive; any other end is the end of the trip.
     */
    func stop(stillRiding: Bool = false) {
        guard running else { return }
        running = false
        hidden = false
        confirm = nil
        generation += 1
        danger = nil
        batteryTimer?.invalidate()
        batteryTimer = nil
        Fluid.shared.driveEnded(real: !demo)
        if let audioReset { NotificationCenter.default.removeObserver(audioReset) }
        audioReset = nil
        // Nothing starts by itself until the phone has been seen out of the vehicle (MotionStarter).
        if !demo { settings.motionQuietSince = stillRiding ? Self.nowMs() : 0 }
        // Stopped, not killed: the next automatic start is a new drive.
        UserDefaults.standard.removeObject(forKey: Self.originKey)
        UserDefaults.standard.removeObject(forKey: Self.aliveKey)
        aliveMarkedAt = .distantPast
        // "Zenith est en route" would still say the alerts are on.
        let notices = UNUserNotificationCenter.current()
        notices.removeDeliveredNotifications(withIdentifiers: [Self.startedNotice, Self.cutNotice])
        notices.removePendingNotificationRequests(withIdentifiers: [Self.startedNotice, Self.cutNotice])
        // In front, its window says it.
        if updateWaits && UIApplication.shared.applicationState != .active {
            Updater.shared.reminded()
            Updater.shared.postNotice()
        }
        updateWaits = false
        MotionStarter.shared.sync()
        UIDevice.current.isBatteryMonitoringEnabled = false
        manager?.stopUpdatingLocation()
        manager?.delegate = nil
        manager = nil
        backgroundActivity?.invalidate()
        backgroundActivity = nil
        weatherTask?.cancel()
        weatherTask = nil
        let simulated = demo
        queue.async { [self] in
            queueGeneration += 1
            coastTimer?.cancel()
            coastTimer = nil
            recorder?.close()
            recorder = nil
            session = nil
            parking = nil
            vehicleExit = nil
            roadsWanted = true
            roadsLate = false
            lastShown = nil
            roadNetwork = { nil }
            radarData = nil
            radarIndex = nil
            lastFixWall = nil
        }
        data?.onStatus = nil
        data = nil
        sounds?.shutdown()
        sounds = nil
        AudioFocus.shared.roadMusic(false)
        // No AudioFocus.shutdown(): the voice gave its hold back above and the tones' timed holds end
        // by themselves, while the take-off's hum may still be fading out (no hard ending).
        if practice && !simulated { PracticeSilence.restore() }
        // The next drive starts from the weather again, not from this drive's rain.
        if !simulated { settings.raining = false }
        if simulated { SkyWatch.shared.demo(false) }
        UIApplication.shared.isIdleTimerDisabled = false
        UIDevice.current.isProximityMonitoringEnabled = false
        // The summary of the drive, read before it goes: home shows it a moment (nil when too short).
        let recap: TripRecap? = (model.paused == nil ? trip : nil).flatMap { t in
            Bridge.shared.tripHeadline(trip: t).map { TripRecap(headline: $0, details: Bridge.shared.tripDetails(trip: t) ?? "", at: Date()) }
        }
        trip = nil
        model.stopped(trip: recap)
        // The rest once home is in place, not under its movement; at once when nobody looks: iOS may
        // put Zenith to sleep as soon as the GPS stops.
        leftovers = true
        let over = generation
        if model.paused == nil && UIApplication.shared.applicationState == .active {
            DispatchQueue.main.asyncAfter(deadline: .now() + Self.settleS) { [weak self] in
                guard let self, self.generation == over else { return }
                self.putAway()
            }
        } else {
            putAway()
        }
    }

    /** The explicit pause outlives the process. Nothing wakes this drive except Resume. */
    func pauseDrive() {
        guard running, !hidden, !practice, let trip else { return }
        model.savePause(Bridge.shared.pauseDrive(trip: trip, origin: origin.rawValue, recording: recording, demoNext: Int32(demoNext)))
        PipController.shared.stop()
        UiSound.hush()
        WarpSound.shared.release()
        stop(stillRiding: true)
        AudioFocus.shared.shutdown()
        // The system can decline to dismiss the only window. Its content is already just Resume.
        if let scene = UIApplication.shared.connectedScenes.first(where: { $0.activationState == .foregroundActive }) {
            UIApplication.shared.requestSceneSessionDestruction(scene.session, options: nil, errorHandler: { _ in })
        }
    }

    func resumeDrive() {
        guard let pause = model.paused, let origin = DriveOrigin(rawValue: pause.origin) else { return }
        if Self.mayLocate(origin, simulated: origin == .demo) {
            start(origin: origin, fromPause: true)
        } else {
            Permissions.shared.openSettings()
        }
    }

    private static let settleS = Double(Moves.settleMs) / 1_000

    /** What the last drive leaves behind: the volume put back, the music no longer followed, the Live Activity gone. */
    func putAway() {
        guard leftovers else { return }
        leftovers = false
        VolumeRaiser.shared.restore()
        MusicCenter.shared.deactivate()
        LiveActivityManager.shared.end()
    }

    /**
     * "Arrêter" touched (screen, Live Activity, Siri): on a drive that started by itself, or on the
     * practice (still in the car), no automatic start again until the trip is over (a passenger, a
     * driving lesson). A simulated drive changes nothing.
     */
    func stopByHand() {
        guard running else { return }
        if !demo, Bridge.shared.autoStartPausesOnStop(startedByItself: origin == .motion || origin == .car, practice: practice) {
            settings.autoPauseSince = Self.nowMs()
        }
        stop(stillRiding: true)
    }

    /** May a drive start by itself now (no stop by hand during this trip)? */
    var autoStartAllowed: Bool { Bridge.shared.autoStartAllowed(sinceMs: settings.autoPauseSince, nowMs: Self.nowMs()) }

    /** The trip is over (out of the vehicle, car disconnected): automatic starts again. */
    func tripEnded() { settings.autoPauseSince = 0 }

    /** An automation of earlier versions says the car is gone: ends the drive only if [origin] started it. */
    func stopIfStartedBy(_ origin: DriveOrigin) {
        if running && self.origin == origin { stop() }
    }

    /**
     * The phone left the vehicle: a drive that started by itself ends once the car is slow, now or
     * within 3 min, never on a motorway (core VehicleExit, on the drive queue with the last snapshot).
     */
    func motionExit() {
        guard running, origin == .motion || origin == .car else { return }
        let gen = generation
        queue.async { [self] in
            guard let v = vehicleExit else { return }
            let s = lastShown
            guard Bridge.shared.vehicleLeft(v: v, nowMs: Self.nowMs(), speedKmh: Int32(s?.speedKmh ?? -1), roadClass: s?.roadClass) else { return }
            DispatchQueue.main.async { [weak self] in
                guard let self, self.generation == gen else { return }
                self.stop()
            }
        }
    }

    /**
     * Battery saver: a drive ends by itself once over (car parked, walking away, indoors without
     * GPS), when the setting allows. [falseStart]: a drive that started by itself and never drove
     * ends whatever the setting.
     */
    private func endByItself(falseStart: Bool = false) {
        guard running, !ending, falseStart || settings.autoStop else { return }
        ending = true
        NSLog("Zenith: drive over, stopping by itself")
        if falseStart { MotionStarter.shared.falseStart(at: manager?.location) }
        stop(stillRiding: falseStart)
    }

    // MARK: - Live drive

    private func startLive(_ gen: Int) {
        let live = DriveData()
        data = live
        live.onStatus = { [weak self] s in self?.model.setData(s) }
        let sess = Bridge.shared.liveSession { [weak live] in live?.network }
        Bridge.shared.setPractice(session: sess, on: practice)
        if let trip { Bridge.shared.keepIgnores(session: sess, trip: trip, data: nil) }
        let park = Bridge.shared.parkDetector(startMs: Self.nowMs())
        if hidden { confirm = Bridge.shared.driveConfirm(startMs: Self.nowMs(), seenFromAfar: seenFromAfar) }
        let rec = TripRecorder(resume: recording)
        recording = rec.name
        let exit = Bridge.shared.vehicleExit()
        queue.async { [self] in
            queueGeneration = gen
            session = sess
            parking = park
            vehicleExit = exit
            recorder = rec
            roadNetwork = { [weak live] in live?.network }
            lastNearbyMs = 0
        }
        live.loadRadars { [weak self] pack in
            guard let self else { return }
            self.queue.async {
                guard self.queueGeneration == gen, let session = self.session else { return }
                Bridge.shared.setRadars(session: session, data: pack)
                self.radarData = pack
                self.radarIndex = Bridge.shared.radarIndex(data: pack)
                self.lastNearbyMs = 0
            }
        }
        watchWeather()

        let m = CLLocationManager()
        m.delegate = self
        m.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        m.activityType = .automotiveNavigation
        m.distanceFilter = kCLDistanceFilterNone
        m.pausesLocationUpdatesAutomatically = false
        if m.authorizationStatus == .authorizedAlways || m.authorizationStatus == .authorizedWhenInUse {
            m.allowsBackgroundLocationUpdates = true
            m.showsBackgroundLocationIndicator = true
        }
        // Road tiles around the last known position load while the GPS gets its first fix, and the
        // map shows it at once (a pale dot), as the big map apps do; the alerts wait for a real fix.
        if let last = m.location {
            live.ensureTiles(lat: last.coordinate.latitude, lon: last.coordinate.longitude)
            let ageMs = Int64(max(0, -last.timestamp.timeIntervalSinceNow) * 1000)
            if Cockpit.lastKnownUsable(ageMs: ageMs) {
                let p = GeoPoint(lat: last.coordinate.latitude, lon: last.coordinate.longitude)
                DispatchQueue.main.async { DriveModel.shared.setLastKnown(p) }
            }
        }
        manager = m
        // Keeps the updates going in the background, even with the "while using" permission.
        backgroundActivity = CLBackgroundActivitySession()
        m.startUpdatingLocation()

        // Tunnel: no fix for 2.5 s → the car keeps moving along the road (DrivingSession.coast).
        queue.async { [self] in
            let t = DispatchSource.makeTimerSource(queue: queue)
            t.schedule(deadline: .now() + 1, repeating: 1)
            t.setEventHandler { [weak self] in self?.tick(gen) }
            coastTimer = t
            t.resume()
        }
    }

    /** Drive queue, every second. */
    private func tick(_ gen: Int) {
        guard queueGeneration == gen, let session else { return }
        var coasting = false
        if let wall = lastFixWall {
            let lost = Date().timeIntervalSince(wall)
            if lost > 2.5, let core = Bridge.shared.coast(session: session, nowMs: lastFixTimeMs + Int64(lost * 1000)) {
                coasting = true
                show(Snapshot(core), gen)
            }
        }
        DispatchQueue.main.async { [weak self] in
            guard let self, self.generation == gen else { return }
            self.watchSignal(coasting: coasting)
        }
        if let p = parking, Bridge.shared.parkOnSilence(p: p, nowMs: Self.nowMs()) {
            DispatchQueue.main.async { [weak self] in
                guard let self, self.generation == gen else { return }
                self.endByItself()
            }
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        for loc in locations { handle(loc) }
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        NSLog("Zenith location: \(error)")
        if (error as? CLError)?.code == .denied { locationGone() }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        if status == .authorizedAlways || status == .authorizedWhenInUse {
            manager.allowsBackgroundLocationUpdates = true
            manager.showsBackgroundLocationIndicator = true
        } else {
            locationGone()
        }
    }

    /** Location turned off or the permission taken back: the screen says so instead of a frozen speed. */
    private func locationGone() {
        guard running, !hidden, !demo else { return }
        locationOff = true
        setOutage(.off)
    }

    /**
     * Main thread, every second: no fix for a while and no estimated position either (tunnel) →
     * "GPS perdu" instead of the last speed as if it were live (core GpsLoss).
     */
    private func watchSignal(coasting: Bool) {
        guard running, !demo else { return }
        if hidden {
            // Started by itself and never drove: it ends without a trace (core DriveConfirm).
            if let confirm, Bridge.shared.confirmExpired(c: confirm, nowMs: Self.nowMs()) { endByItself(falseStart: true) }
            return
        }
        // Alive, even without a fix (a long tunnel).
        markAlive()
        let roughMs = lastRough.map { Int64(Date().timeIntervalSince($0) * 1000) } ?? -1
        if locationOff {
            setOutage(.off)
        } else if let last = lastSignal {
            let silenceMs = Int64(Date().timeIntervalSince(last) * 1000)
            setOutage(Bridge.shared.gpsLost(silenceMs: silenceMs, coasting: coasting, lastSpeedKmh: lastSignalKmh, roughAgeMs: roughMs) ? .lost : nil)
        } else {
            setOutage(Bridge.shared.gpsNever(sinceStartMs: Int64(Date().timeIntervalSince(shownSince) * 1000)) ? .never : nil)
        }
        // A loss that lasts is also heard: a phone in a pocket shows nothing (core GpsLossVoice).
        let say = Bridge.shared.gpsVoice(
            lost: model.gpsOutage == .lost, off: model.gpsOutage == .off, never: model.gpsOutage == .never, nowMs: Self.nowMs()
        )
        // The practice says nothing: its screen shows the loss.
        guard !say.isEmpty, settings.sayGps, !practice else { return }
        sounds?.play(Bridge.shared.chime(), say)
        explain(Bridge.shared.gpsNote(text: say).map(SoundNote.init))
    }

    private func setOutage(_ outage: GpsOutage?) {
        guard outage != model.gpsOutage else { return }
        model.setGpsOutage(outage)
        if outage != nil {
            model.setLiveSpeed(nil)
            AudioFocus.shared.roadMusic(false)
        }
        if settings.liveActivity, !practice { LiveActivityManager.shared.update(model.snapshot) }
    }

    /** Main thread, each fix. */
    private func handle(_ loc: CLLocation) {
        guard running, !demo, loc.horizontalAccuracy >= 0 else { return }
        // iOS first hands over the last position it remembers, however old: not a fix of this drive.
        guard abs(loc.timestamp.timeIntervalSinceNow) < Self.maxFixAge else { return }
        let gen = generation
        let timeMs = Int64(loc.timestamp.timeIntervalSince1970 * 1000)
        let fix = Bridge.shared.fix(
            timeMs: timeMs,
            lat: loc.coordinate.latitude,
            lon: loc.coordinate.longitude,
            accuracyM: loc.horizontalAccuracy,
            speedMps: loc.speed,
            courseDeg: loc.course
        )
        satellites(accuracy: loc.horizontalAccuracy)
        // Wi-Fi or the cell towers, not the satellites: it says where the phone is, not which road it
        // takes. Taken for a fix, a tunnel would be neither followed nor "GPS perdu" ever said.
        if Bridge.shared.roughPosition(accuracyM: loc.horizontalAccuracy, speedKnown: loc.speed >= 0 && loc.speedAccuracy >= 0) {
            lastRough = Date()
            if lastSignal == nil {
                data?.ensureTiles(lat: loc.coordinate.latitude, lon: loc.coordinate.longitude)
                model.setLastKnown(GeoPoint(lat: loc.coordinate.latitude, lon: loc.coordinate.longitude))
            }
            return
        }
        // The signal is back: no more "GPS perdu".
        lastSignal = Date()
        locationOff = false
        if hidden {
            if let confirm, Bridge.shared.confirmOnFix(
                c: confirm, timeMs: Self.nowMs(), lat: loc.coordinate.latitude, lon: loc.coordinate.longitude,
                speedKmh: loc.speed >= 0 ? loc.speed * 3.6 : -1, accuracyM: loc.horizontalAccuracy
            ) {
                reveal()
            }
        } else {
            setOutage(nil)
        }
        // The big number first, from this very fix: no wait for the road horizon on the drive queue.
        let shown = Bridge.shared.liveSpeed(stabilizer: liveSpeed, fix: fix, filteredMps: Double(model.snapshot?.speedKmh ?? 0) / 3.6)
        model.setLiveSpeed(shown >= 0 ? Int(shown) : nil)
        if let snapshot = model.snapshot { updateDanger(snapshot) }
        lastSignalKmh = shown
        // The receiver may give several fixes a second: the rest keeps its pace of about one a second.
        // A clock that jumped back restarts the pace rather than blocking it.
        guard Bridge.shared.pipelineDue(timeMs: timeMs, lastMs: lastPipelineFixMs) else { return }
        lastPipelineFixMs = timeMs
        data?.ensureTiles(lat: loc.coordinate.latitude, lon: loc.coordinate.longitude, headingDeg: loc.course >= 0 ? loc.course : nil)
        let wall = Date()
        let battery = UIDevice.current.batteryState
        let charging = battery == .charging || battery == .full
        let roads = PipController.shared.needsRoads
        queuedLock.lock()
        queuedFixes += 1
        queuedLock.unlock()
        queue.async { [self] in
            guard queueGeneration == gen else { return }
            roadsWanted = roads
            recorder?.add(fix)
            lastFixTimeMs = timeMs
            lastFixWall = wall
            queuedLock.lock()
            queuedFixes -= 1
            let latest = queuedFixes == 0
            queuedLock.unlock()
            // The drive queue fell behind: an older fix is skipped for the newest.
            if latest, let session, let core = Bridge.shared.process(session: session, fix: fix) {
                show(Snapshot(core), gen)
            }
            if let p = parking {
                let s = lastShown
                let over = Bridge.shared.parkOnFix(
                    p: p, timeMs: Int64(wall.timeIntervalSince1970 * 1000),
                    lat: loc.coordinate.latitude, lon: loc.coordinate.longitude,
                    speedKmh: Int32(s?.speedKmh ?? -1), roadClass: s?.roadClass, charging: charging
                )
                if over {
                    DispatchQueue.main.async { [weak self] in
                        guard let self, self.generation == gen else { return }
                        self.endByItself()
                    }
                }
            }
            // Out of the vehicle a moment ago, still rolling then: ends at the first slow fix.
            if let v = vehicleExit {
                let s = lastShown
                if Bridge.shared.vehicleExitOnFix(v: v, nowMs: Int64(wall.timeIntervalSince1970 * 1000), speedKmh: Int32(s?.speedKmh ?? -1), roadClass: s?.roadClass) {
                    DispatchQueue.main.async { [weak self] in
                        guard let self, self.generation == gen else { return }
                        self.stop()
                    }
                }
            }
        }
    }

    /** iOS gives no satellite count: the take-off counts one per accuracy step reached. */
    private func satellites(accuracy: Double) {
        let used: Int
        switch accuracy {
        case ...10: used = 4
        case ...25: used = 3
        case ...65: used = 2
        case ...150: used = 1
        default: used = 0
        }
        let best = max(used, model.gps.used)
        model.setSatellites(used: best, visible: max(model.gps.visible, best + 3))
    }

    /** Licence, rain and "too fast" rules, and what is announced, follow the settings during the drive. */
    private func applyProfile() {
        Bridge.shared.setAnnounce(
            speeding: settings.speeding, passResult: settings.passResult, zones: settings.zones, hazards: settings.hazards,
            patrols: settings.patrols, brake: settings.brake
        )
        let p = (settings.probationary, settings.raining, settings.earlySpeeding, settings.possibleRadars)
        if let a = appliedProfile, a == p { return }
        appliedProfile = p
        queue.async { [self] in
            if let session {
                Bridge.shared.setProfile(session: session, probationary: p.0, raining: p.1, earlySpeeding: p.2, possibleRadars: p.3)
            }
        }
    }

    /** Last snapshot shown (drive queue). */
    private var lastShown: Snapshot?

    /** Drive queue: hands a snapshot to the screens and the sounds. */
    private func show(_ s: Snapshot, _ gen: Int, next: Int? = nil) {
        lastShown = s
        var nearby: ([RadarInfo], [ZoneInfo])?
        var roads: [RoadLine]?
        var patrols: [RoadLine]?
        let due = lastNearbyMs == 0 || s.timeMs - lastNearbyMs >= 3_000
        if due {
            lastNearbyMs = s.timeMs
            let radars = radarIndex.map { Bridge.shared.nearbyRadars(index: $0, lat: s.position.lat, lon: s.position.lon, radiusM: 3_000, nowMs: s.timeMs).map(RadarInfo.init) } ?? []
            let zones = radarData.map { Bridge.shared.nearbyZones(data: $0, lat: s.position.lat, lon: s.position.lon, marginM: 4_000).map(ZoneInfo.init) } ?? []
            nearby = (radars, zones)
            patrols = Bridge.shared.patrolRoads(network: roadNetwork(), lat: s.position.lat, lon: s.position.lon, radiusM: 3_000, nowMs: Self.nowMs()).map(RoadLine.init)
        }
        // The roads only feed the small window: not worked out while it cannot show (screen off,
        // window closed), at once when it may again.
        if roadsWanted && (due || roadsLate) {
            roadsLate = false
            roads = Bridge.shared.roadsNear(network: roadNetwork(), lat: s.position.lat, lon: s.position.lon, radiusM: 600).map(RoadLine.init)
        } else if due {
            roadsLate = true
        }
        DispatchQueue.main.async { [weak self] in
            // Hidden (started by itself, not driving yet): nothing shown, nothing said.
            guard let self, self.generation == gen, self.running, !self.hidden else { return }
            if let next { self.demoNext = next }
            let firstFix = self.model.snapshot == nil
            self.model.update(s)
            AudioFocus.shared.roadMusic(s.lowerMusic && self.settings.lowerMusic && !self.practice)
            if firstFix && !self.model.demo {
                Appearance.apply(UserDefaults.standard.string(forKey: Appearance.key) ?? Appearance.system.rawValue)
            }
            self.applyProfile()
            if let trip = self.trip {
                let passed = s.events.filter { $0.kind == .passed }.count
                Bridge.shared.tripAdd(
                    trip: trip, timeMs: s.timeMs, lat: s.position.lat, lon: s.position.lon,
                    speedKmh: Int32(s.speedKmh ?? -1), radarsPassed: Int32(passed)
                )
            }
            if let n = nearby { self.model.setNearby(radars: n.0, zones: n.1) }
            if let roads { self.model.setRoads(roads) }
            if let patrols { self.model.setPatrols(patrols) }
            s.events.forEach(self.announce)
            s.practice?.buzzes.forEach { Buzzer.shared.play(pulses: $0, strength: self.settings.buzzStrength) }
            self.updateDanger(s)
            if self.settings.liveActivity && !self.practice { LiveActivityManager.shared.update(s) }
        }
    }

    /** « Ignorer » (screen, Live Activity): this radar's voice, beeps and island stop at once, for this drive. Main thread. */
    func ignore(_ id: String) {
        change { session in Bridge.shared.ignoreRadar(session: session, id: id) } then: { [weak self] in self?.sounds?.hush() }
    }

    /** « Annuler », just after [ignore]. Main thread. */
    func restoreIgnored() {
        change { session in Bridge.shared.restoreIgnored(session: session) } then: {}
    }

    /** [ask] of the session on the drive queue, then, if it did something, [then] and the new snapshot on the main thread. */
    private func change(_ ask: @escaping (DrivingSession) -> CoreSnapshot?, then: @escaping () -> Void) {
        guard running else { return }
        let gen = generation
        queue.async { [self] in
            guard queueGeneration == gen, let session, let core = ask(session) else { return }
            DispatchQueue.main.async { [weak self] in
                guard let self, self.generation == gen else { return }
                then()
            }
            show(Snapshot(core), gen)
        }
    }

    // MARK: - Sounds

    /**
     * Tone first, then the spoken text right after it. What is heard is the driver's choice, decided
     * by the core (Announcer.plan, through Bridge.setAnnounce). Main thread.
     */
    private func announce(_ e: DriveEvent) {
        // The practice: never a sound, its vibrations come from the snapshot.
        guard !practice, let cue = e.cue else { return }
        // What changes the driver's speed now goes first, dropping older announcements still queued.
        sounds?.play(cue, e.text, urgent: e.urgent)
        explain(e.note)
    }

    /** Briefly explain a cue even when the voice is on (core SoundNote). Main thread. */
    private func explain(_ note: SoundNote?) {
        guard let note else { return }
        model.setNote(note)
    }

    private func updateDanger(_ s: Snapshot) {
        guard !hidden, !practice else { return }
        let speed = model.liveSpeed ?? s.speedKmh
        let radar = s.alerts.first {
            Bridge.shared.dangerSpeed(limit: Int32($0.limitKmh ?? -1), speed: Int32(speed ?? -1), early: settings.earlySpeeding)
        }
        danger = radar.map { (id: $0.radar.id, seenMs: min(Self.nowMs(), s.timeMs), distanceM: $0.distanceM, speedMps: Double(speed ?? 0) / 3.6) }
        if radar == nil { sounds?.stopBeep() }
    }

    /**
     * The beeps' clock, ten times a second while too fast near a radar, so the rhythm does not hang on
     * the GPS rate; the rest of the time, nothing wakes the iPhone for it. In the common mode: it goes
     * on while the driver scrolls a list.
     */
    private func beat(_ on: Bool) {
        guard on != (dangerTimer != nil) else { return }
        dangerTimer?.invalidate()
        dangerTimer = nil
        guard on else {
            dangerBeeps.belowThreshold(nowMs: Self.nowMs())
            return
        }
        let beeps = Timer(timeInterval: Bridge.shared.dangerTickS(), repeats: true) { [weak self] _ in self?.dangerBeep() }
        RunLoop.main.add(beeps, forMode: .common)
        dangerTimer = beeps
        dangerBeep()
    }

    /** The battery, for the drive's figures ([Fluid]). */
    private func tellBattery() {
        let device = UIDevice.current
        Fluid.shared.battery(level: device.batteryLevel, charging: device.batteryState == .charging || device.batteryState == .full)
    }

    /** Like Coyote: while over the limit near a radar, beeps get faster and clearer as it gets closer (core DangerBeeps). */
    private func dangerBeep() {
        guard running, !practice, settings.dangerBeeps, let danger, let sounds else { return }
        if sounds.speaking { return } // never over the voice
        if let beep = Bridge.shared.dangerNext(beeps: dangerBeeps, nowMs: Self.nowMs(), seenMs: danger.seenMs, distanceM: danger.distanceM, speedMps: danger.speedMps, radarId: danger.id) {
            sounds.beep(beep)
        }
    }

    // MARK: - Weather

    /** Rain mode from the weather: checked every 10 minutes at the car's position (rounded to ~10 km), spoken when it changes. */
    private func watchWeather() {
        lastWeatherMs = Self.nowMs()
        weatherTask = Task { [weak self] in
            var rain = Bridge.shared.rainDetector()
            while !Task.isCancelled {
                guard let self else { return }
                let (autoRain, raining, position) = await MainActor.run { (self.settings.autoRain, self.settings.raining, self.model.snapshot?.position) }
                // Setting turned off while it rained: the limits come back at once.
                if !autoRain && raining { await MainActor.run { self.settings.raining = false } }
                // Turned on again later: the rain is judged afresh, not from reports of long ago.
                if !autoRain { rain = Bridge.shared.rainDetector() }
                // The same report draws the sky on screen (SkyWatch), even with the rain limits off.
                let weatherFx = await MainActor.run { self.settings.weatherFx }
                guard autoRain || weatherFx, let position else {
                    try? await Task.sleep(nanoseconds: 20_000_000_000)
                    continue
                }
                var read = false
                // 15 s at most: a weak network must not hold the next report back for a minute.
                if let url = URL(string: Bridge.shared.weatherUrl(lat: position.lat, lon: position.lon)),
                   let answer = try? await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 15)),
                   (answer.1 as? HTTPURLResponse)?.statusCode == 200,
                   let text = String(data: answer.0, encoding: .utf8) {
                    if let sky = Bridge.shared.weatherSky(text: text) {
                        read = true
                        await MainActor.run { SkyWatch.shared.report(sky) }
                    }
                    let r = autoRain ? Bridge.shared.weatherReport(rain: rain, text: text) : -1
                    if r >= 0 {
                        read = true
                        let now = r == 1
                        if now != raining { await MainActor.run { self.rainChanged(now) } }
                    }
                }
                // No network for long: the rain limits go back to normal, quietly (the sky is unknown).
                let didRead = read
                let detector = rain
                await MainActor.run {
                    guard self.running else { return }
                    if didRead {
                        self.lastWeatherMs = Self.nowMs()
                    } else if Bridge.shared.rainForget(rain: detector, lastReportMs: self.lastWeatherMs, nowMs: Self.nowMs()), self.settings.raining {
                        self.settings.raining = false
                    }
                }
                try? await Task.sleep(nanoseconds: UInt64((read ? Self.weatherEvery : 120) * 1_000_000_000))
            }
        }
    }

    private func rainChanged(_ raining: Bool) {
        guard running, !hidden else { return }
        settings.raining = raining
        // The practice says nothing: the lower limits are enough.
        guard !practice else { return }
        sounds?.play(Bridge.shared.chime(), Bridge.shared.rainSpoken(raining: raining))
        explain(SoundNote(Bridge.shared.rainNote(raining: raining)))
    }

    // MARK: - Demo

    /** Hidden demo: replays the core's DemoDrive in real time through the same pipeline, then stops. */
    private func startDemo(_ gen: Int) {
        SkyWatch.shared.demo(true)
        guard let url = Bundle.main.url(forResource: "roads_85_19", withExtension: "json"),
              let text = try? String(contentsOf: url, encoding: .utf8),
              let scenario = Bridge.shared.demo(tileText: text) else {
            NSLog("Zenith: demo tile missing")
            stop()
            return
        }
        let sess = Bridge.shared.demoSession(s: scenario)
        Bridge.shared.setPractice(session: sess, on: practice)
        let pack = Bridge.shared.demoData(s: scenario)
        let fixes = Bridge.shared.demoFixes(s: scenario)
        if let trip { Bridge.shared.keepIgnores(session: sess, trip: trip, data: pack) }
        let next = demoNext
        let elapsed = Int64(next) * 1_000
        let t0 = Self.nowMs()
        queue.async { [self] in
            queueGeneration = gen
            session = sess
            for fix in fixes.prefix(next) {
                let at = Bridge.shared.retime(fix: fix, timeMs: t0 - elapsed + Bridge.shared.fixTimeMs(fix: fix))
                _ = Bridge.shared.process(session: sess, fix: at)
            }
            radarData = pack
            radarIndex = Bridge.shared.radarIndex(data: pack)
            let network = Bridge.shared.demoNetwork(s: scenario)
            roadNetwork = { network }
            lastNearbyMs = 0
        }
        var lastAt: Int64 = 0
        for (index, fix) in fixes.enumerated().dropFirst(next) {
            let offset = Bridge.shared.fixTimeMs(fix: fix) - elapsed
            lastAt = max(lastAt, offset)
            queue.asyncAfter(deadline: .now() + Double(offset) / 1000) { [weak self] in
                guard let self, self.queueGeneration == gen, let session = self.session else { return }
                let at = Bridge.shared.retime(fix: fix, timeMs: t0 + offset)
                if let core = Bridge.shared.process(session: session, fix: at) { self.show(Snapshot(core), gen, next: index + 1) }
            }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + Double(lastAt) / 1000 + 3) { [weak self] in
            guard let self, self.generation == gen else { return }
            self.stop()
        }
    }

    private static func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
}
