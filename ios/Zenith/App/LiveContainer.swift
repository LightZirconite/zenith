import Foundation
import ZenithCore

/**
 * Zenith run by LiveContainer (an app that opens other apps without installing them) instead of
 * being installed by BariStore. iOS then sees LiveContainer alone: its authorizations are the ones
 * asked for, no extension runs (no Live Activity), Shortcuts does not know Zenith, and nothing opens
 * Zenith again once closed. Zenith never refuses to run there: what is unsure is no longer required,
 * and what is lost has a stand-in when iOS allows one (docs/livecontainer.md). Main thread.
 */
enum LiveContainer {
    /** LiveContainer leaves its own home in the environment; failing that, iOS installs apps nowhere else than there. */
    static let inside = getenv("LC_HOME_PATH") != nil || !Bundle.main.bundlePath.contains("/Bundle/Application/")

    static let guide = URL(string: "https://github.com/LightZirconite/zenith/blob/main/docs/livecontainer.md")!
    static let nativeGuide = URL(string: "https://github.com/LightZirconite/zenith/blob/main/docs/baristore.md")!

    /** What a Shortcuts automation opens when the car connects: LiveContainer, Zenith in it, the drive started. */
    static var carLink: String {
        Bridge.shared.containerCarLink(
            scheme: scheme,
            bundle: (Bundle.main.bundlePath as NSString).lastPathComponent,
            container: (NSHomeDirectory() as NSString).lastPathComponent
        )
    }

    /** LiveContainer's own screen (it asks first), to install an update from its sources. */
    static var launcher: URL? { URL(string: Bridge.shared.containerLauncher(scheme: scheme)) }

    /** A link LiveContainer handed over: the car connected. Nothing from outside starts a drive in an installed Zenith. */
    static func open(_ url: URL) {
        guard inside, Bridge.shared.isCarLink(url: url.absoluteString) else { return }
        DriveEngine.shared.startFromCarLink()
    }

    /** "livecontainer", or the one of a second LiveContainer, which it tells its apps. */
    private static let scheme: String = {
        let defaults = UserDefaults.self as AnyObject
        let ask = NSSelectorFromString("lcAppUrlScheme")
        guard defaults.responds(to: ask), let told = defaults.perform(ask)?.takeUnretainedValue() as? String, !told.isEmpty else {
            return "livecontainer"
        }
        return told
    }()
}
