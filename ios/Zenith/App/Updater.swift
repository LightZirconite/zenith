import Foundation
import Observation
import SwiftUI
import ZenithCore

/** Where the update check stands. */
enum UpdateState: Equatable {
    case idle
    case checking
    case upToDate
    /** A newer build is on the SideStore source. */
    case available(version: String, notes: String)
    case failed(String)
}

/**
 * Updates through SideStore: the CI publishes each build on the "ios" release with a SideStore
 * source (sidestore.json). SideStore itself checks the source and notifies; Zenith also checks it
 * at each return to the front and every 2 minutes while in front, and its "Installer" button hands
 * the new IPA to SideStore (sidestore://install), which signs and installs it. iOS never lets an
 * app install itself: one tap in SideStore stays needed. On home, a window offers it (UpdateWindow);
 * put off, it comes back sooner each time (core UpdateReminder, as on Android). Main thread.
 */
@Observable
final class Updater {
    static let shared = Updater()

    static let sourceURL = URL(string: "https://github.com/LightZirconite/zenith/releases/download/ios/sidestore.json")!

    private(set) var state = UpdateState.idle
    /** The window that offers the new build is due: not put off, nor handed to SideStore, a moment ago. */
    private(set) var offered = false
    /** SideStore did not open when asked to: the window says what to do instead. */
    private(set) var sideStoreMissing = false
    @ObservationIgnored private var checking = false
    @ObservationIgnored private var lastCheck = Date.distantPast
    @ObservationIgnored private var downloadURL: URL?
    @ObservationIgnored private var latestBuild = 0
    /** The build last handed to SideStore, and when. */
    @ObservationIgnored private var handedOver: (build: Int, at: Date)?

    private let defaults = UserDefaults.standard
    /** How many times the update was put off, since which installed build; the last one: its build, and when. */
    private static let putOffsKey = "update_put_offs"
    private static let putOffsFromKey = "update_put_offs_from"
    private static let putOffBuildKey = "update_put_off_build"
    private static let putOffAtKey = "update_put_off_at"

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
                // Offline, the update found before stays offered.
                if kept, case .failed = found.state { return }
                if let ipa = found.ipa {
                    self.downloadURL = ipa
                    self.latestBuild = found.build
                }
                self.state = found.state
                self.offered = self.available && self.due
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
        return !held(defaults.integer(forKey: Self.putOffBuildKey), since: at, for: Bridge.shared.updateHoldMs(putOffs: Int32(putOffs)))
    }

    private func held(_ build: Int, since: Date, for holdMs: Int64) -> Bool {
        Bridge.shared.updateHeld(
            latest: Int64(latestBuild), installed: Int64(currentBuild), refused: Int64(build),
            agoMs: Int64(Date().timeIntervalSince(since) * 1_000), holdMs: holdMs
        )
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
        sideStoreMissing = false
    }

    /** Hands the new IPA to SideStore, which installs it over this one; never during a drive (it would end). */
    func install() {
        guard !DriveModel.shared.running, let ipa = downloadURL,
              var parts = URLComponents(string: "sidestore://install") else {
            UiSound.failed()
            return
        }
        parts.queryItems = [URLQueryItem(name: "url", value: ipa.absoluteString)]
        guard let url = parts.url else { return }
        UiSound.open(url) { opened in
            self.sideStoreMissing = !opened
            guard opened else { return }
            self.handedOver = (self.latestBuild, Date())
            self.offered = false
        }
    }

    /** Adds Zenith's source to SideStore (once, from the settings). */
    func addSource() {
        guard var parts = URLComponents(string: "sidestore://source") else { return }
        parts.queryItems = [URLQueryItem(name: "url", value: Self.sourceURL.absoluteString)]
        if let url = parts.url { UiSound.open(url) }
    }

    private struct Found {
        let state: UpdateState
        var ipa: URL?
        var build = 0
    }

    /** Zenith's entry in the SideStore source; nil: not reachable now. */
    static func source() async -> [String: Any]? {
        var request = URLRequest(url: sourceURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.setValue("Zenith", forHTTPHeaderField: "User-Agent")
        guard let answer = try? await URLSession.shared.data(for: request),
              (answer.1 as? HTTPURLResponse)?.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: answer.0) as? [String: Any] else { return nil }
        return (json["apps"] as? [[String: Any]])?.first
    }

    /**
     * The texts of the builds after [since] and up to [upTo], as one. SideStore only lists the latest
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
              let build = Int(latest["buildVersion"] as? String ?? ""),
              let url = (latest["downloadURL"] as? String).flatMap(URL.init(string:)) else {
            return Found(state: .failed("Source SideStore injoignable"))
        }
        guard build > currentBuild else { return Found(state: .upToDate) }
        return Found(state: .available(version: version, notes: notes(app, since: currentBuild, upTo: build)), ipa: url, build: build)
    }
}

/**
 * A new version is on the source: what it brings, and one tap to hand it to SideStore (port of
 * UpdateWindow in Onboarding.kt, without its countdown: SideStore is another app, it only opens
 * from a tap). "Plus tard" says when the window comes back, and steps back to a plain line of text
 * once the update has been put off twice. Never a wall: the way out stays one tap away.
 */
struct UpdateWindow: View {
    let version: String
    let notes: String
    let onInstall: () -> Void
    let onLater: () -> Void

    @State private var updater = Updater.shared
    /** As it was when the window opened: its words do not change while it leaves. */
    @State private var putOffs = Int32(Updater.shared.putOffs)

    private static let green = Color(.sRGB, red: 0x30 / 255, green: 0xD1 / 255, blue: 0x58 / 255, opacity: 1)
    private static let orange = Color(.sRGB, red: 0xFF / 255, green: 0x9F / 255, blue: 0x0A / 255, opacity: 1)

    var body: some View {
        let button = RoundedRectangle(cornerRadius: 18, style: .continuous)
        GlassWindow {
            HStack(spacing: 12) {
                Image(systemName: "arrow.clockwise")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 34, height: 34)
                    .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(Self.green))
                VStack(alignment: .leading, spacing: 1) {
                    Text("Mise à jour prête")
                        .font(.system(size: 20, weight: .bold))
                        .foregroundStyle(Zen.text)
                    Text("Version \(version) · tu as la \(updater.currentVersion)")
                        .font(.system(size: 13))
                        .foregroundStyle(Zen.dim)
                }
            }
            // On a small or lying screen the notes scroll, the buttons stay in sight.
            ViewThatFits(in: .vertical) {
                changes
                ScrollView { changes }
            }
            Text(updater.sideStoreMissing
                ? "SideStore ne s'est pas ouvert. Ouvre-le toi-même : la mise à jour t'y attend."
                : "SideStore s'ouvre et te demande de confirmer. Zenith se ferme un instant : rouvre-le ensuite.")
                .font(.system(size: 13))
                .foregroundStyle(updater.sideStoreMissing ? Self.orange : Zen.dim)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 14)
            Text("Installer maintenant")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(.black)
                .frame(maxWidth: .infinity, minHeight: 50)
                .glass(button, color: Self.green)
                .tap(shape: button, sound: .open, glow: PressShade, action: onInstall)
                .padding(.top, 12)
            if Bridge.shared.updateFirm(putOffs: putOffs) {
                Text(Bridge.shared.updateLaterLabel(putOffs: putOffs))
                    .font(.system(size: 14))
                    .foregroundStyle(Zen.dim)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .contentShape(Rectangle())
                    .tap(shape: button, sound: .close, lift: 1.03, action: onLater)
                    .padding(.top, 8)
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
    }

    /** What it brings, and a word more once it has been put off twice. */
    private var changes: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let nudge = Bridge.shared.updateNudge(putOffs: putOffs) {
                Text(nudge)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(Self.orange)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 12)
            }
            NoteList(sections: NoteSection.short(notes))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
