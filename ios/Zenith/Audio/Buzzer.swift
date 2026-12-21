import AudioToolbox
import CoreHaptics
import UIKit
import ZenithCore

/**
 * The driving-test practice's vibrations (Android's Buzzer): one, two or three pulses (core Buzz),
 * light by default so they are felt in a pocket and not heard. Zenith in front: Core Haptics, at
 * the chosen strength, soft (low sharpness). In the background, iOS lets an app vibrate only with
 * its own system vibration, of one length and strength: then each pulse is that one, further
 * apart (core BuzzPattern.SYSTEM_GAP_MS). That is why the practice keeps Zenith in front, its
 * screen turned off by the proximity sensor in the pocket (DriveEngine). Main thread.
 */
final class Buzzer {
    static let shared = Buzzer()

    private var engine: CHHapticEngine?

    /** The iPhone has a vibration motor Core Haptics can drive (an iPad has none). */
    var available: Bool { CHHapticEngine.capabilitiesForHardware().supportsHaptics }

    /**
     * Plays the vibration of [pulses] pulses (1, 2 or 3) at [strength] (core BuzzStrength ordinal).
     * [system]: the iPhone's own vibration whatever the state, to feel what a locked screen gives.
     */
    func play(pulses: Int, strength: Int, system: Bool = false) {
        let fallback = system || UIApplication.shared.applicationState != .active || !available
        if !fallback, haptic(pulses: pulses, strength: strength) { return }
        let starts = Bridge.shared.buzzStarts(pulses: Int32(pulses), strength: Int32(strength), system: true)
        for start in starts {
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(start.int64Value) / 1000) {
                AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
            }
        }
    }

    /** Core Haptics, Zenith in front: false when it cannot play (the system vibration then does). */
    private func haptic(pulses: Int, strength: Int) -> Bool {
        guard let engine = ready() else { return false }
        let pulse = Double(Bridge.shared.buzzPulseMs(strength: Int32(strength))) / 1000
        let intensity = Float(Bridge.shared.buzzIntensity(strength: Int32(strength)))
        let events = Bridge.shared.buzzStarts(pulses: Int32(pulses), strength: Int32(strength), system: false).map { start in
            CHHapticEvent(
                eventType: .hapticContinuous,
                parameters: [
                    CHHapticEventParameter(parameterID: .hapticIntensity, value: intensity),
                    // Dull rather than sharp: a soft thud is felt through cloth and barely heard.
                    CHHapticEventParameter(parameterID: .hapticSharpness, value: 0.15),
                ],
                relativeTime: Double(start.int64Value) / 1000,
                duration: pulse
            )
        }
        do {
            // Started again each time: iOS stops it when idle, in the background or on a call.
            try engine.start()
            let player = try engine.makePlayer(with: CHHapticPattern(events: events, parameters: []))
            try player.start(atTime: CHHapticTimeImmediate)
            return true
        } catch {
            NSLog("Zenith buzz: \(error)")
            self.engine = nil
            return false
        }
    }

    private func ready() -> CHHapticEngine? {
        if let engine { return engine }
        guard available, let made = try? CHHapticEngine() else { return nil }
        // Vibrations only: no audio session of its own, the music and the alerts are not touched.
        made.playsHapticsOnly = true
        made.isAutoShutdownEnabled = true
        made.resetHandler = { [weak self] in
            DispatchQueue.main.async { self?.engine = nil }
        }
        engine = made
        return made
    }
}
