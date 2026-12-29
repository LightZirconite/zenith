import Foundation
import Observation
import SwiftUI
import UserNotifications
import ZenithCore

/** Where the update check stands. */
enum UpdateState: Equatable {
    case idle
    case checking
    case upToDate
    /** A newer build is on the source. */
    case available(version: String, notes: String)
    case failed(String)
}

/**
 * Updates through BariStore: the CI publishes each build on the "ios" release with a source in the
 * AltStore format (sidestore.json, a name the installed versions read: never renamed). BariStore
 * reads it when it is opened; Zenith checks it at each return to the front and every 2 minutes while
 * in front, and its "Installer" button opens Zenith's page in BariStore, which signs and installs the
 * new build. BariStore runs inside a-Shell: its links are a-Shell commands (ashell://). iOS never lets
 * an app install itself: a confirmation in BariStore stays needed. On home, a window offers it (UpdateWindow);
 * put off, it comes back sooner each time (core UpdateReminder, as on Android). Whoever never opens
 * Zenith, because it starts by itself in the car, hears of it on the road (DriveEngine) and finds a
 * notification at the arrival, posted by Zenith itself. Main thread.
 */
@Observable
final class Updater {
    static let shared = Updater()

    static let sourceURL = URL(string: "https://github.com/LightZirconite/zenith/releases/download/ios/sidestore.json")!
    /** Zenith as the source names it: once signed with an Apple ID, the installed identifier ends with its team. */
    private static let bundleID = "io.github.lightzirconite.zenith"

    /**
     * Zenith runs inside LiveContainer, not installed by iOS: its bundle lies in LiveContainer's own files.
     * Its updates come from LiveContainer's sources: BariStore would install a second Zenith beside it.
     */
    static let inLiveContainer = !Bundle.main.bundlePath.contains("/Bundle/Application/")

    private(set) var state = UpdateState.idle
    /** The window that offers the new build is due: not put off, nor handed to BariStore, a moment ago. */
    private(set) var offered = false
    /** a-Shell, where BariStore runs, did not open when asked to: the window says what to do instead. */
    private(set) var storeMissing = false
    @ObservationIgnored private var checking = false
    @ObservationIgnored private var lastCheck = Date.distantPast
    @ObservationIgnored private var latestBuild = 0
    /** The build last handed to BariStore, and when. */
    @ObservationIgnored private var handedOver: (build: Int, at: Date)?

    private let defaults = UserDefaults.standard
    /** How many times the update was put off, since which installed build; the last one: its build, and when. */
    private static let putOffsKey = "update_put_offs"
    private static let putOffsFromKey = "update_put_offs_from"
    private static let putOffBuildKey = "update_put_off_build"
    private static let putOffAtKey = "update_put_off_at"
    /** Since when a newer version has been waiting, and for which installed build. */
    private static let behindSinceKey = "update_behind_since"
    private static let behindFromKey = "update_behind_from"
    /** When the driver was last told of it on the road. */
    private static let remindedKey = "update_reminded"
    /** The notification left at the arrival. */
    static let notice = "update"

    /** The notification was touched: BariStore opens as soon as the check says what to install. */
    @ObservationIgnored private var wanted = false

    /** This build: "0.1.N". */
    let currentVersion = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
    let currentBuild = Int(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "0") ?? 0

    /** At most once a minute. */
    func checkIfDue() {
        if Date().timeIntervalSince(lastCheck) >= 60 { check(quiet: true) }
    }

    /** "Rechercher maintenant"; [quiet]: by itself, an update already found stays on screen meanwhile. */
    func check(quiet: Bool = false) {
        guard !checking else { return }
        checking = true
        lastCheck = Date()
        // Its banner and its window would blink every two minutes.
        let kept = quiet && available
        if !kept { state = .checking }
        Task {
            let found = await Self.fetch(currentBuild: currentBuild)
            await MainActor.run {
                self.checking = false
                defer { self.wanted = false }
                // Offline, the update found before stays offered.
                if kept, case .failed = found.state { return }
                if found.build > 0 { self.latestBuild = found.build }
                self.state = found.state
                if self.available { self.noteBehind() }
                self.offered = self.available && self.due
                if self.wanted && self.available { self.install() }
            }
        }
    }

    private var available: Bool {
        if case .available = state { return true }
        return false
    }

    /** Whether the window may offer [latestBuild] now (core UpdateStep). */
    private var due: Bool {
        if let handedOver, held(handedOver.build, since: handedOver.at, for: Bridge.shared.updateHandedOverMs()) { return false }
        guard putOffs > 0 else { return true }
        let at = Date(timeIntervalSince1970: defaults.double(forKey: Self.putOffAtKey))
        return !held(defaults.integer(forKey: Self.putOffBuildKey), since: at, for: Bridge.shared.updateHoldMs(putOffs: Int32(putOffs), late: late))
    }

    private func held(_ build: Int, since: Date, for holdMs: Int64) -> Bool {
        Bridge.shared.updateHeld(
            latest: Int64(latestBuild), installed: Int64(currentBuild), refused: Int64(build),
            agoMs: Int64(Date().timeIntervalSince(since) * 1_000), holdMs: holdMs
        )
    }

    /** Since when a newer version than this one has been known; 0: none is. */
    private var behindSinceMs: Int64 {
        defaults.integer(forKey: Self.behindFromKey) == currentBuild ? Int64(defaults.integer(forKey: Self.behindSinceKey)) : 0
    }

    private static func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1_000) }

    private func noteBehind() {
        guard behindSinceMs == 0 else { return }
        defaults.set(currentBuild, forKey: Self.behindFromKey)
        defaults.set(Int(Self.nowMs()), forKey: Self.behindSinceKey)
    }

    /** Behind for too long: at home, the update is no longer a choice (core UpdateReminder.late). */
    var late: Bool { Bridge.shared.updateLate(behindSinceMs: behindSinceMs, nowMs: Self.nowMs()) }

    /** For a drive that started by itself, Zenith never opened: is a newer version waiting? Known, or asked of the source. */
    @MainActor
    func waiting() async -> Bool {
        if behindSinceMs == 0, case .available = await Self.fetch(currentBuild: currentBuild).state { noteBehind() }
        return behindSinceMs > 0
    }

    /** The driver was not told a moment ago. */
    var reminds: Bool {
        Bridge.shared.updateReminds(late: late, lastMs: Int64(defaults.integer(forKey: Self.remindedKey)), nowMs: Self.nowMs())
    }

    /** Told now. */
    func reminded() { defaults.set(Int(Self.nowMs()), forKey: Self.remindedKey) }

    /** At the arrival; a tap on it hands the update to BariStore. */
    func postNotice() {
        let content = UNMutableNotificationContent()
        content.title = Bridge.shared.updateNoticeTitle(late: late)
        content.body = Bridge.shared.updateNoticeText()
        content.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.notice, content: content, trigger: nil))
    }

    /** Zenith is open: its window takes over. */
    func clearNotice() { UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.notice]) }

    /** The notification was touched: BariStore, once Zenith is in front (iOS opens another app only then). */
    func installFromNotice() {
        guard !DriveModel.shared.running else { return }
        guard available else {
            wanted = true
            check()
            return
        }
        offered = true
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { self.install() }
    }

    /** How many times the driver put an update off since this build was installed. */
    var putOffs: Int {
        defaults.integer(forKey: Self.putOffsFromKey) == currentBuild ? defaults.integer(forKey: Self.putOffsKey) : 0
    }

    /**
     * "Plus tard" in the window: the banner stays on home, the window comes back, sooner each time;
     * counted across restarts and versions, until an update goes in.
     */
    func putOff() {
        let count = putOffs + 1
        defaults.set(count, forKey: Self.putOffsKey)
        defaults.set(currentBuild, forKey: Self.putOffsFromKey)
        defaults.set(latestBuild, forKey: Self.putOffBuildKey)
        defaults.set(Date().timeIntervalSince1970, forKey: Self.putOffAtKey)
        offered = false
        storeMissing = false
    }

    /**
     * Opens Zenith's page in BariStore (its source added if it is not there yet), which installs the new
     * build over this one; never during a drive (it would end).
     */
    func install() {
        if Self.inLiveContainer {
            // The window says how; nothing can be opened from here.
            offered = available
            return
        }
        guard !DriveModel.shared.running, available,
              let url = Self.storeLink("sourceapp", Self.sourceURL.absoluteString, Self.bundleID) else {
            UiSound.failed()
            return
        }
        UiSound.open(url) { opened in
            self.storeMissing = !opened
            guard opened else { return }
            self.handedOver = (self.latestBuild, Date())
            self.offered = false
        }
    }

    /** Adds Zenith's source to BariStore (once, from the settings). */
    func addSource() {
        if let url = Self.storeLink("source", Self.sourceURL.absoluteString) { UiSound.open(url) }
    }

    /**
     * "ashell://baristore%20open%20<kind>%20<part>…" (BariStore, docs/how-it-works.md, "Links"): a-Shell runs
     * it as a command. ashell:// opens a-Shell or a-Shell mini, whichever is installed.
     */
    private static func storeLink(_ kind: String, _ parts: String...) -> URL? {
        let plain = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._")
        let command = (["baristore", "open", kind] + parts).joined(separator: " ")
        return command.addingPercentEncoding(withAllowedCharacters: plain).flatMap { URL(string: "ashell://" + $0) }
    }

    private struct Found {
        let state: UpdateState
        var build = 0
    }

    /** Zenith's entry in the source; nil: not reachable now. */
    static func source() async -> [String: Any]? {
        var request = URLRequest(url: sourceURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.setValue("Zenith", forHTTPHeaderField: "User-Agent")
        guard let answer = try? await URLSession.shared.data(for: request),
              (answer.1 as? HTTPURLResponse)?.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: answer.0) as? [String: Any] else { return nil }
        return (json["apps"] as? [[String: Any]])?.first
    }

    /**
     * The texts of the builds after [since] and up to [upTo], as one. The source only lists the latest
     * builds; "history", kept beside them for Zenith, holds the texts of many more.
     */
    static func notes(_ app: [String: Any], since: Int, upTo: Int) -> String {
        let listed = (app["versions"] as? [[String: Any]] ?? []).map { ($0["buildVersion"], $0["localizedDescription"]) }
        let past = (app["history"] as? [[String: Any]] ?? []).map { ($0["buildVersion"], $0["notes"]) }
        let texts = (listed + past).compactMap { build, text in (build as? String).map { ($0, text as? String ?? "") } }
        return Bridge.shared.notesBetween(builds: texts.map { $0.0 }, texts: texts.map { $0.1 }, since: Int64(since), upTo: Int64(upTo))
    }

    private static func fetch(currentBuild: Int) async -> Found {
        guard let app = await source(),
              let latest = (app["versions"] as? [[String: Any]])?.first,
              let version = latest["version"] as? String,
              let build = Int(latest["buildVersion"] as? String ?? "") else {
            return Found(state: .failed("Source des mises à jour injoignable"))
        }
        guard build > currentBuild else { return Found(state: .upToDate) }
        return Found(state: .available(version: version, notes: notes(app, since: currentBuild, upTo: build)), build: build)
    }
}

/**
 * A new version is on the source: a popup in the middle of home that sums it up in a sentence (the
 * detail comes once it is in, WhatsNewWindow), and one tap to hand it to BariStore (port of
 * UpdateWindow in Onboarding.kt, without its countdown: BariStore is another app, it only opens
 * from a tap). "Plus tard" says when the window comes back, steps back to a plain line of text once
 * the update has been put off twice, and is gone when more than two weeks late. Never a dead end:
 * BariStore not opening, or no network, gives home back.
 */
struct UpdateWindow: View {
    let version: String
    /** What it brings, in a sentence; empty: nothing known. */
    let summary: String
    let onInstall: () -> Void
    let onLater: () -> Void

    @State private var updater = Updater.shared
    /** As they were when the window opened: its words do not change while it leaves. */
    @State private var putOffs = Int32(Updater.shared.putOffs)
    @State private var late = Updater.shared.late
    /** A phone lying down: smaller at the top. */
    @Environment(\.verticalSizeClass) private var height

    private static let green = Color(.sRGB, red: 0x30 / 255, green: 0xD1 / 255, blue: 0x58 / 255, opacity: 1)
    private static let orange = Color(.sRGB, red: 0xFF / 255, green: 0x9F / 255, blue: 0x0A / 255, opacity: 1)

    private var low: Bool { height == .compact }

    var body: some View {
        let button = RoundedRectangle(cornerRadius: 18, style: .continuous)
        GlassWindow {
            // Large letters on a small or lying screen: the words scroll, the buttons stay in sight.
            ViewThatFits(in: .vertical) {
                words
                ScrollView { words }
            }
            if !Updater.inLiveContainer {
                Text("Installer maintenant")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(.black)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .glass(button, color: Self.green)
                    .tap(shape: button, sound: .open, glow: PressShade, action: onInstall)
                    .padding(.top, 18)
            }
            if !late || updater.storeMissing || Updater.inLiveContainer { later(button) }
        }
    }

    @ViewBuilder
    private func later(_ button: RoundedRectangle) -> some View {
        if low || Bridge.shared.updateFirm(putOffs: putOffs) {
            Text(Bridge.shared.updateLaterLabel(putOffs: putOffs))
                .font(.system(size: 14))
                .foregroundStyle(Zen.dim)
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
                .tap(shape: button, sound: .close, lift: 1.03, action: onLater)
                .padding(.top, low ? 2 : 8)
        } else {
            Text(Bridge.shared.updateLaterLabel(putOffs: putOffs))
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(Zen.text.opacity(0.85))
                .frame(maxWidth: .infinity, minHeight: 50)
                .glass(button)
                .tap(shape: button, sound: .close, action: onLater)
                .padding(.top, 10)
        }
    }

    private var words: some View {
        VStack(spacing: 0) {
            Image(systemName: "arrow.clockwise")
                .font(.system(size: low ? 22 : 32, weight: .bold))
                .foregroundStyle(.white)
                .frame(width: low ? 45 : 66, height: low ? 45 : 66)
                .background(RoundedRectangle(cornerRadius: low ? 12 : 17, style: .continuous).fill(Self.green))
            line(Bridge.shared.updateTitle(late: late), size: 22, weight: .bold, color: Zen.text)
                .padding(.top, low ? 8 : 14)
            line("Version \(version) · tu as la \(updater.currentVersion)", size: 13, color: Zen.dim)
            if !summary.isEmpty {
                line(summary, size: 17, weight: .semibold, color: Zen.text)
                    .padding(.top, low ? 8 : 14)
                line("Le détail s'affichera une fois la mise à jour faite.", size: 14, color: Zen.dim)
            }
            if let nudge = Bridge.shared.updateNudge(putOffs: putOffs, late: late) {
                line(nudge, size: 14, weight: .semibold, color: Self.orange)
                    .padding(.top, 10)
            }
            line(
                Updater.inLiveContainer
                    ? "Ferme Zenith, ouvre LiveContainer, puis installe la nouvelle version depuis ses sources."
                    : updater.storeMissing
                    ? "BariStore ne s'est pas ouvert. Ouvre a-Shell et tape « baristore » : la mise à jour t'y attend."
                    : "BariStore s'ouvre dans a-Shell et te demande de confirmer. Zenith se ferme un instant : rouvre-le ensuite.",
                size: 14, color: updater.storeMissing ? Self.orange : Zen.dim
            )
            .padding(.top, low ? 8 : 14)
        }
        .frame(maxWidth: .infinity)
    }

    private func line(_ text: String, size: CGFloat, weight: Font.Weight = .regular, color: Color) -> some View {
        Text(text)
            .font(.system(size: size, weight: weight))
            .foregroundStyle(color)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
    }
}
