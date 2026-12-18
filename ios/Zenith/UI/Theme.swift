import SwiftUI
import UIKit

// Port of Theme.kt: light, dark or as the phone. On iOS every color below is a dynamic one, resolved
// by the color scheme SwiftUI is drawing in: the app sets that scheme once at its root
// (preferredColorScheme), and the parts that keep their own look (the flight through space, the
// small window, the alert island) force the dark one on themselves.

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
    /** Translucent glass of the drive screen: chips, cards, buttons. */
    static let glass = dynamic(dark: rgb(0x1F1F24, 0xA6 / 255), light: rgb(0xFFFFFF, 0xC7 / 255))
    /** A grouped list's block, as in iOS Settings. */
    static let group = dynamic(dark: rgb(0x1C1C1F, 0.8), light: .white)
    /** The hairline between two rows of a group. */
    static let hairline = dynamic(dark: UIColor.white.withAlphaComponent(0.1), light: rgb(0x3C3C43, 0.29))
    /** The soft shadow that keeps a word readable over the map. */
    static let halo = dynamic(dark: .black, light: .white)
    /** A switch turned off. */
    static let switchOff = dynamic(dark: rgb(0x39393D), light: rgb(0xE9E9EA))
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
