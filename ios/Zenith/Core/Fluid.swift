// Port of app/src/main/kotlin/zenith/app/Fluid.kt.
import Foundation
import Observation
import UIKit
import ZenithCore

/**
 * How much Zenith draws on this iPhone (core Fluidity): from its model, lowered one step when the
 * pictures were seen coming late in two openings of the app (core FrameWatch), or the driver's
 * choice. A level found by watching waits for the next opening: nothing changes under the driver's
 * eyes. Main thread.
 */
@Observable
final class Fluid {
    static let shared = Fluid()

    private(set) var level: FluidLevel
    @ObservationIgnored private let device: Int32
    @ObservationIgnored private let watch = Bridge.shared.frameWatch()
    @ObservationIgnored private var lastPicture: TimeInterval?

    private static let seenKey = "fluidity_seen"
    private static let strikesKey = "fluidity_strikes"

    private init() {
        let device = Bridge.shared.fluidityOf(machine: Self.machine())
        self.device = device
        level = Self.level(device)
    }

    /** The setting was changed: at once. Back to automatic, what was seen before is forgotten. */
    func chosen() {
        UserDefaults.standard.removeObject(forKey: Self.seenKey)
        UserDefaults.standard.removeObject(forKey: Self.strikesKey)
        level = Self.level(device)
    }

    private static func level(_ device: Int32) -> FluidLevel {
        let seen = (UserDefaults.standard.object(forKey: seenKey) as? NSNumber)?.int32Value ?? -1
        return Bridge.shared.fluidity(choice: Int32(SettingsStore.shared.fluidity), device: device, seen: seen)
    }

    /** "iPhone12,1". */
    private static func machine() -> String {
        var info = utsname()
        uname(&info)
        return withUnsafeBytes(of: &info.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }

    // MARK: Watching

    /** The map asked for a picture at [time], one every [period] seconds: how late it came says whether the iPhone keeps up. */
    func picture(at time: TimeInterval, period: TimeInterval) {
        defer { lastPicture = time }
        guard let lastPicture, SettingsStore.shared.fluidity == 0, level.lighter != level.number else { return }
        // The wait between two pictures asked for is not work: only what comes on top of it, plus one picture of the screen.
        let took = (time - lastPicture - period + 1.0 / 60) * 1_000
        guard Bridge.shared.frameTook(watch: watch, ms: took) else { return }
        let defaults = UserDefaults.standard
        let strikes = defaults.integer(forKey: Self.strikesKey) + 1
        if strikes >= Int(Bridge.shared.fluidityStrikes()) {
            defaults.set(Int(level.lighter), forKey: Self.seenKey)
            defaults.removeObject(forKey: Self.strikesKey)
        } else {
            defaults.set(strikes, forKey: Self.strikesKey)
        }
    }

    /** The map is gone or hidden: the next picture is not late. */
    func pause() { lastPicture = nil }
}

/** The setting, where this iPhone draws it at all ([Fluid]). */
extension SettingsStore {
    var flies: Bool { flight && Fluid.shared.level.flight }
    var skyDrawn: Bool { weatherFx && Fluid.shared.level.weather }
    var canvasShown: Bool { spotifyCanvas && Fluid.shared.level.backdrop }
}
