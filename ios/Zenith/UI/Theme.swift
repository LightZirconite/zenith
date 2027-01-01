import SwiftUI
import UIKit
import ZenithCore

// Port of Theme.kt: light, dark or automatic. On iOS every color below is a dynamic one, resolved
// by the color scheme SwiftUI is drawing in: the app sets that scheme on its windows
// (Appearance.apply, no fixed style in Info.plist), and the parts that keep their own look (the flight
// through space, the alert island) force the dark one on themselves. The small window, drawn apart,
// follows the same choice (PipLook).

/** The look the driver picked in the settings; "Automatique" by default. The stored key remains 'system'. */
enum Appearance: String, CaseIterable, Identifiable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var label: String {
        switch self {
        case .system: "Automatique"
        case .light: "Clair"
        case .dark: "Sombre"
        }
    }

    static let key = "appearance"

    /** PiP and UIKit use the same resolved choice, even during the app switcher's snapshots. */
    @MainActor private(set) static var current: UIUserInterfaceStyle = .dark

    @MainActor
    static func apply(_ raw: String) {
        let style: UIUserInterfaceStyle
        switch Appearance(rawValue: raw) ?? .system {
        case .light: style = .light
        case .dark: style = .dark
        case .system:
            let now = Date()
            let model = DriveModel.shared
            let fix = model.demo || model.snapshot?.estimated == true ? nil : model.snapshot
            let dark = Bridge.shared.automaticDark(
                timeMs: Int64(now.timeIntervalSince1970 * 1000), hour: Int32(Calendar.current.component(.hour, from: now)),
                summer: TimeZone.current.isDaylightSavingTime(for: now), locatedMs: fix?.timeMs ?? 0,
                lat: fix?.position.lat ?? 0, lon: fix?.position.lon ?? 0
            )
            style = dark ? .dark : .light
        }
        current = style
        for scene in UIApplication.shared.connectedScenes {
            guard let windows = (scene as? UIWindowScene)?.windows else { continue }
            for window in windows where window.overrideUserInterfaceStyle != style {
                window.overrideUserInterfaceStyle = style
            }
        }
    }
}

/** The palette of Zenith, iOS's own grays: each one a dark and a light value. */
enum Zen {
    /** Main text and glyphs. */
    static let text = dynamic(dark: .white, light: .black)
    /** A line under a title. */
    static let secondary = dynamic(dark: rgb(0xAEAEB2), light: rgb(0x3C3C43, 0.6))
    /** Gray captions, chevrons, credits. */
    static let dim = dynamic(dark: rgb(0x8E8E93), light: rgb(0x8A8A8E))
    /** The page behind everything. */
    static let background = dynamic(dark: .black, light: rgb(0xF2F2F7))
    /** The tint of the Liquid Glass of the drive screen (chips, cards, buttons): light, words stay readable over the map. */
    static let glass = dynamic(dark: rgb(0x000000, 0.3), light: rgb(0xFFFFFF, 0.35))
    /** The tint of a grouped list's block of glass, as in iOS Settings. */
    static let group = dynamic(dark: rgb(0x1C1C1F, 0.5), light: rgb(0xFFFFFF, 0.7))
    /** The hairline between two rows of a group. */
    static let hairline = dynamic(dark: UIColor.white.withAlphaComponent(0.1), light: rgb(0x3C3C43, 0.29))
    /** The soft shadow that keeps a word readable over the map. */
    static let halo = dynamic(dark: .black, light: .white)
    /** Links and actions. */
    static let accent = dynamic(dark: rgb(0x0A84FF), light: rgb(0x007AFF))
    /** The one big button (Start, "C'est parti"): white by night, black by day, and its word. */
    static let prominent = dynamic(dark: .white, light: .black)
    static let onProminent = dynamic(dark: .black, light: .white)
    /** Light rising under the finger on a glass surface. */
    static let press = dynamic(dark: UIColor.white.withAlphaComponent(0.2), light: UIColor.black.withAlphaComponent(0.08))
    /** The glow under the finger on the prominent button. */
    static let pressOnProminent = dynamic(dark: UIColor.black.withAlphaComponent(0.1), light: UIColor.white.withAlphaComponent(0.2))
}

private func rgb(_ hex: UInt32, _ alpha: CGFloat = 1) -> UIColor {
    UIColor(
        red: CGFloat((hex >> 16) & 0xFF) / 255,
        green: CGFloat((hex >> 8) & 0xFF) / 255,
        blue: CGFloat(hex & 0xFF) / 255,
        alpha: alpha
    )
}

private func dynamic(dark: UIColor, light: UIColor) -> Color {
    Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? dark : light })
}
