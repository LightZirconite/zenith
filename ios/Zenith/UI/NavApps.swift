import SwiftUI
import UIKit

/** A navigation app Zenith runs behind (port of NavApps.kt): Waze, Google Maps, else Apple's Plans. */
struct NavApp: Identifiable, Equatable {
    let label: String
    let url: URL
    /** Its number on the App Store, where its icon is asked ([NavAppIcons]); nil: no icon, its name alone. */
    let storeId: String?
    var id: String { label }

    /**
     * Waze and Google Maps when installed, Apple Plans otherwise. Inside LiveContainer iOS never says
     * which are: both are offered, until one refuses to open ([NavAppsGone]).
     */
    @MainActor
    static func installed() -> [NavApp] {
        var apps: [NavApp] = []
        if let waze = URL(string: "waze://"), there(waze, "Waze") {
            apps.append(NavApp(label: "Waze", url: waze, storeId: "323229106"))
        }
        if let google = URL(string: "comgooglemaps://"), there(google, "Maps") {
            apps.append(NavApp(label: "Maps", url: google, storeId: "585027354"))
        } else if let plans = URL(string: "maps://") {
            apps.append(NavApp(label: "Plans", url: plans, storeId: nil))
        }
        return apps
    }

    @MainActor
    private static func there(_ url: URL, _ label: String) -> Bool {
        LiveContainer.inside ? !NavAppsGone.shared.labels.contains(label) : UIApplication.shared.canOpenURL(url)
    }

    /** Opens it, Zenith's small window over it whatever the setting. Main thread. */
    func open() {
        PipController.shared.start()
        UiSound.open(url) { opened in
            guard !opened else { return }
            PipController.shared.stop()
            if LiveContainer.inside { NavAppsGone.shared.labels.insert(label) }
        }
    }
}

/** Inside LiveContainer, the navigation apps that did not open: not installed, no longer offered until Zenith restarts. */
@Observable
final class NavAppsGone {
    static let shared = NavAppsGone()

    var labels: Set<String> = []
}

/**
 * The navigation apps' own icons. Android asks the phone for an installed app's icon; iOS gives no
 * such thing, and their logos are not ours to ship. So each icon is asked once from Apple's public
 * App Store lookup, only for an app that is installed, and kept in Caches/navicons for 30 days.
 * Nothing about the driver or the drive is sent: the app's public number alone. Any failure stays
 * silent: the name alone shows in the bar, our own coloured tile in the dock. Main thread.
 */
@Observable
final class NavAppIcons {
    static let shared = NavAppIcons()

    /** The icons in memory, by App Store number. */
    private(set) var images: [String: UIImage] = [:]
    /** Asked already since the app opened (found or being fetched): never twice at once. */
    @ObservationIgnored private var asked: Set<String> = []

    /** An icon is asked again after this long, the old one kept meanwhile. */
    private static let freshFor: TimeInterval = 30 * 24 * 3_600
    private static let maxBytes = 2 * 1024 * 1024
    private static let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("navicons", isDirectory: true)

    /** The icon of [app], once it is there. */
    func image(for app: NavApp) -> UIImage? {
        app.storeId.flatMap { images[$0] }
    }

    /** Brings the icons of [apps] (the installed ones): from the phone when kept, else from the App Store. */
    func load(_ apps: [NavApp]) {
        for id in apps.compactMap(\.storeId) where !asked.contains(id) {
            asked.insert(id)
            Task { @MainActor in
                let file = Self.dir.appendingPathComponent("\(id).img")
                let kept = await Self.kept(file)
                if let kept {
                    self.images[id] = kept.image
                    if kept.fresh { return }
                }
                if let image = await Self.fetch(id, to: file) {
                    self.images[id] = image
                } else if kept == nil {
                    // No network, perhaps: asked again the next time Zenith comes to the front.
                    self.asked.remove(id)
                }
            }
        }
    }

    /** The icon kept on the phone, and whether it is recent enough. */
    private static func kept(_ file: URL) async -> (image: UIImage, fresh: Bool)? {
        guard let data = try? Data(contentsOf: file), let image = UIImage(data: data) else { return nil }
        let written = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
        return (image, written.map { Date().timeIntervalSince($0) < freshFor } ?? false)
    }

    /** Apple's lookup of the app, then its artwork, written to [file]; nil on any failure. */
    private static func fetch(_ storeId: String, to file: URL) async -> UIImage? {
        guard let lookup = URL(string: "https://itunes.apple.com/lookup?id=\(storeId)&country=fr") else { return nil }
        var request = URLRequest(url: lookup, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue("Zenith", forHTTPHeaderField: "User-Agent")
        guard let answer = try? await URLSession.shared.data(for: request),
              (answer.1 as? HTTPURLResponse)?.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: answer.0) as? [String: Any],
              let app = (json["results"] as? [[String: Any]])?.first,
              let address = (app["artworkUrl512"] as? String) ?? (app["artworkUrl100"] as? String),
              let url = URL(string: address), url.scheme == "https" else { return nil }
        guard let picture = try? await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 20)),
              (picture.1 as? HTTPURLResponse)?.statusCode == 200,
              picture.0.count <= maxBytes,
              let image = UIImage(data: picture.0) else { return nil }
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        try? picture.0.write(to: file, options: .atomic)
        return image
    }
}
