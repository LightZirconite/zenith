import UIKit
import ZenithCore

/**
 * The phone silenced for the driving-test practice (Android's PracticeSilence): the media volume at
 * zero (music, videos, Zenith), put back at the end unless the driver changed it meanwhile (core
 * DriveVolume). iOS lets no app touch the ringer, the silent mode or a Focus: the practice's page
 * asks the driver to turn them on before leaving. The level from before is kept in UserDefaults, so
 * a practice that ended badly (iOS killed Zenith) gives it back at the next opening. Main thread;
 * Zenith in front, as the volume slider needs it: otherwise the restore waits until it is.
 */
enum PracticeSilence {
    /** The media volume before the practice (iOS's 16 steps); absent: nothing silenced. */
    private static let beforeKey = "practice_media_before"

    static func apply() {
        let d = UserDefaults.standard
        // Already silenced (a practice picked up again after iOS killed Zenith): the level from before stays.
        guard d.object(forKey: beforeKey) == nil else { return }
        AudioFocus.shared.ensureActive()
        let now = VolumeRaiser.shared.currentStep()
        d.set(Int(now), forKey: beforeKey)
        if now > 0 { VolumeRaiser.shared.set(step: 0) }
    }

    /** Puts the volume back; a no-op when nothing was silenced or Zenith is not in front (tried again later). */
    static func restore() {
        let d = UserDefaults.standard
        guard let before = d.object(forKey: beforeKey) as? Int, UIApplication.shared.applicationState == .active else { return }
        d.removeObject(forKey: beforeKey)
        AudioFocus.shared.ensureActive()
        let back = Bridge.shared.restoreVolumeTo(before: Int32(before), raisedTo: 0, now: VolumeRaiser.shared.currentStep())
        if back > 0 { VolumeRaiser.shared.set(step: back) }
    }
}
