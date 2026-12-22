import SwiftUI
import UIKit

// Port of Theme.kt: light, dark or as the phone. On iOS every color below is a dynamic one, resolved
// by the color scheme SwiftUI is drawing in: the app sets that scheme on its windows
// (Appearance.apply, no fixed style in Info.plist), and the parts that keep their own look (the flight
// through space, the alert island) force the dark one on themselves. The small window, drawn apart,
// follows the same choice (PipLook).

/** The look the driver picked in the settings; "Automatique" by default, as the phone. */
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

    /** The scheme forced on the app; none follows the phone. */
    var scheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    /** The settings' key, the same as Android's. */
    static let key = "appearance"

    /** The same choice for UIKit: unspecified follows the phone. */
    var style: UIUserInterfaceStyle {
        switch self {
        case .system: .unspecified
        case .light: .light
        case .dark: .dark
        }
    }

    /**
     * Sets [raw] on every window of the app. Not SwiftUI's preferredColorScheme: once set to dark,
     * giving it nil back does not return to the phone's setting, and "Automatique" stayed dark.
     */
    @MainActor
    static func apply(_ raw: String) {
        let style = (Appearance(rawValue: raw) ?? .system).style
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
