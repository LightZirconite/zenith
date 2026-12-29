import ActivityKit
import Foundation
import SwiftUI
import UIKit

/**
 * The drive on the lock screen, in the Dynamic Island and on CarPlay (ActivityKit), like Android's
 * drive notification: speed and limit, the next radar, the section, the control itinerary, the
 * road, and an "Arrêter" button. Updated by the app itself (no push: it runs in the background for
 * the whole drive) when a shown value changes, at most once a second, and every 30 s anyway so it
 * never looks stale while it is not. Like the Android notification, it comes back: swiped away, or
 * ended by iOS after hours, a new one is asked; iOS refuses to start one from the background (drive
 * started by the car or by riding), so it comes once Zenith is in front again. Main thread.
 */
final class LiveActivityManager {
    static let shared = LiveActivityManager()

    private typealias State = DriveActivityAttributes.ContentState

    private var activity: Activity<DriveActivityAttributes>?
    /** A drive wants one: start(demo:) was called and end() not yet. */
    private var wanted = false
    /** The last end() under way, for the app's termination to wait on. */
    private var endTask: Task<Void, Never>?
    private var demo = false
    private var lastAsk = Date.distantPast
    private var sent: State?
    private var sentAt = Date.distantPast
    private var pending: DispatchWorkItem?
    /** Updates go out one after the other, never an older one over a newer. */
    private var sending: Task<Void, Never>?

    private static let minGap: TimeInterval = 1
    private static let refreshEvery: TimeInterval = 30
    private static let staleAfter: TimeInterval = 120
    /** Between two requests while iOS refuses one (Zenith in the background). */
    private static let askEvery: TimeInterval = 5

    /**
     * The widget extension is in the app, and iOS knows it (never inside LiveContainer): BariStore can
     * leave the extensions out at the install. Without it, [RadarNotices] stands in.
     */
    static let installed: Bool = {
        guard !LiveContainer.inside, let plugins = Bundle.main.builtInPlugInsURL,
              let names = try? FileManager.default.contentsOfDirectory(atPath: plugins.path) else { return false }
        return names.contains("ZenithLiveActivity.appex")
    }()

    func start(demo: Bool) {
        guard Self.installed else { return RadarNotices.shared.start() }
        end()
        wanted = true
        self.demo = demo
        request(Self.state(nil))
    }

    /** [s] nil: the GPS still searching, or not found. */
    func update(_ s: Snapshot?) {
        guard Self.installed else { return RadarNotices.shared.update(s) }
        let state = Self.state(s)
        guard let activity else {
            if wanted, Date().timeIntervalSince(lastAsk) >= Self.askEvery { request(state) }
            return
        }
        guard activity.activityState != .dismissed && activity.activityState != .ended else {
            // Swiped away, or ended by iOS after hours: a new one as soon as iOS allows it.
            self.activity = nil
            sent = nil
            request(state)
            return
        }
        let now = Date()
        if state == sent && now.timeIntervalSince(sentAt) < Self.refreshEvery { return }
        // « Ignorer » and « Annuler » come, go and change radar at once.
        let pressed = state.radarId != sent?.radarId || state.ignored != sent?.ignored
        let wait = pressed ? 0 : Self.minGap - now.timeIntervalSince(sentAt)
        pending?.cancel()
        pending = nil
        if wait > 0 {
            let work = DispatchWorkItem { [weak self] in self?.send(state) }
            pending = work
            DispatchQueue.main.asyncAfter(deadline: .now() + wait, execute: work)
        } else {
            send(state)
        }
    }

    func end() {
        RadarNotices.shared.end()
        wanted = false
        pending?.cancel()
        pending = nil
        // Also any left by an earlier run that did not end its drive (app killed).
        var ending = Activity<DriveActivityAttributes>.activities
        if let activity, !ending.contains(where: { $0.id == activity.id }) { ending.append(activity) }
        let last = sent
        activity = nil
        sent = nil
        let previous = sending
        sending = nil
        guard !ending.isEmpty else { return }
        endTask = Task {
            await previous?.value
            for a in ending {
                await a.end(last.map { ActivityContent(state: $0, staleDate: nil) }, dismissalPolicy: .immediate)
            }
        }
    }

    /**
     * The app is being terminated: the last end() is given [seconds] at most to reach iOS, the main
     * run loop turning meanwhile (what it needs may run there), so nothing stays frozen on the lock screen.
     */
    func waitForEnd(seconds: TimeInterval) {
        guard let task = endTask else { return }
        let done = DispatchSemaphore(value: 0)
        Task.detached {
            await task.value
            done.signal()
        }
        let limit = Date().addingTimeInterval(seconds)
        while done.wait(timeout: .now()) == .timedOut && Date() < limit {
            RunLoop.main.run(until: Date().addingTimeInterval(0.05))
        }
    }

    // MARK: -

    private func request(_ state: State) {
        lastAsk = Date()
        guard ActivityAuthorizationInfo().areActivitiesEnabled, Self.inFront() else { return }
        do {
            activity = try Activity.request(
                attributes: DriveActivityAttributes(demo: demo),
                content: ActivityContent(state: state, staleDate: Date().addingTimeInterval(Self.staleAfter)),
                pushType: nil
            )
            sent = state
            sentAt = Date()
        } catch {
            NSLog("Zenith live activity: \(error)")
        }
    }

    private func send(_ state: State) {
        pending = nil
        guard let activity else { return }
        sent = state
        sentAt = Date()
        let content = ActivityContent(state: state, staleDate: Date().addingTimeInterval(Self.staleAfter))
        let previous = sending
        sending = Task {
            await previous?.value
            await activity.update(content)
        }
    }

    /** iOS starts a Live Activity only for an app in front. */
    private static func inFront() -> Bool {
        MainActor.assumeIsolated { UIApplication.shared.applicationState == .active }
    }

    /** What the Live Activity shows for this snapshot (nil: the GPS still searching). */
    private static func state(_ s: Snapshot?) -> State {
        let alert = s?.alerts.first
        let upcoming = s?.upcoming
        let radar = alert?.radar ?? upcoming?.radar
        let distance = alert?.distanceM ?? upcoming?.distanceM
        // The countdown in steps of 5 %: the bar moves, the updates stay few; 0 before the announcement.
        var progress: Double?
        if radar != nil {
            progress = 0
            if let alert { progress = (DriveModel.shared.progress(alert) * 20).rounded() / 20 }
        }
        // No position now: no speed, and why in the road's place (where the tunnel is said).
        let outage = DriveModel.shared.gpsOutage
        return State(
            speedKmh: outage != nil ? nil : (DriveModel.shared.shownSpeed ?? s?.speedKmh),
            limitKmh: s?.limitKmh,
            limitGuess: s?.limitSource?.isGuess == true,
            danger: alert?.overLimit == true,
            radar: radar?.label,
            radarColor: radar.map { rgb(radarColor($0.kind)) },
            radarDistance: distance.map(short),
            radarProgress: progress,
            section: s?.section.map { "Tronçon : moyenne \(Int($0.averageKmh)), limite \($0.limitKmh) · encore \(km($0.remainingM)) km" },
            // One line for "a radar may be around": the radar cars' road first, as on the drive screen.
            zone: s?.patrol == true ? "Voiture radar possible"
                : s?.zone.map { "Itinéraire de contrôle · \(max(1, Int(($0.remainingM ?? $0.lengthM) / 1_000))) km" },
            road: outage?.label ?? s?.roadName,
            tunnel: outage == nil && s?.estimated == true,
            radarId: alert?.radar.id,
            ignored: alert == nil ? s?.ignored : nil
        )
    }

    /** "350 m" (to 50 m) under a kilometre, "1,2 km" beyond: changes rarely, so few updates. */
    private static func short(_ m: Double) -> String {
        if m < 1_000 { return "\(Int((m / 50).rounded()) * 50) m" }
        return "\(km(m)) km"
    }

    /** Tenths of a kilometre, French decimal comma. */
    private static func km(_ m: Double) -> String {
        String(format: "%.1f", m / 1_000).replacingOccurrences(of: ".", with: ",")
    }

    /** 0xRRGGBB of a colour, for the widget, which has no radar kinds of its own. */
    private static func rgb(_ color: Color) -> UInt32 {
        var r: CGFloat = 0
        var g: CGFloat = 0
        var b: CGFloat = 0
        var a: CGFloat = 0
        UIColor(color).getRed(&r, green: &g, blue: &b, alpha: &a)
        func byte(_ v: CGFloat) -> UInt32 { UInt32((min(max(v, 0), 1) * 255).rounded()) }
        return byte(r) << 16 | byte(g) << 8 | byte(b)
    }
}
