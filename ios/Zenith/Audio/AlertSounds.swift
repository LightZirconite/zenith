import AVFoundation
import Foundation
import ZenithCore

/**
 * Everything the driver hears of an alert: the sound, then Zenith's recorded voice (port of
 * AlertSounds.kt). How loud (core SmartSound) and the silence that wakes Bluetooth up are decided for
 * each one; the way out is iOS's, which lets no app choose it while Bluetooth is linked. The music
 * ducks or stops meanwhile ([AudioFocus]). Alerts are played one after the other; an urgent one cuts
 * the voice and drops what waits, so nothing stale is heard. Main thread.
 */
final class AlertSounds {
    /** The one of the drive under way: the settings speak through it, or two would talk over each other. */
    static weak var drive: AlertSounds?

    /** One alert, from the moment it is asked to its last word. */
    private final class Alert {
        let tone: CoreTone?
        let text: String?
        let pause: Bool
        let leadMs: Int
        let bluetooth: Bool
        var tonePlayer: AVAudioPlayer?
        var voice: AVAudioPlayer?
        /** The voice has been read from its files (or could not be). */
        var read = false
        /** The music is out of the way: pausing it would cut a sentence already under way. */
        var ready = false
        /** From when the voice may start; nil while another alert sounds. */
        var voiceFrom: Date?
        var saying = false
        var over = false

        init(tone: CoreTone?, text: String?, pause: Bool, leadMs: Int, bluetooth: Bool) {
            self.tone = tone
            self.text = text
            self.pause = pause
            self.leadMs = leadMs
            self.bluetooth = bluetooth
        }
    }

    /** The one sounding first, then those that wait. */
    private var alerts: [Alert] = []
    private var currentBeep: AVAudioPlayer?
    /** The alerts' players by sound and silence before it, made once. */
    private var players: [String: AVAudioPlayer] = [:]
    /** When Zenith's last sound ended on Bluetooth: the link is still awake for a moment. */
    private var bluetoothUntil = Date.distantPast

    private static let reader = DispatchQueue(label: "zenith.voice", qos: .userInitiated)
    /** The alerts as samples, read once for the app's life. */
    private static let tones: [String: SoundFiles.Pcm] = Dictionary(
        uniqueKeysWithValues: Bridge.shared.tones().compactMap { t in SoundFiles.tone(t.file).map { (t.file, $0) } }
    )
    /** The music still not out of the way this long after the tone: the voice comes in all the same. */
    private static let waitS = 5.0

    /** An alert waits or sounds: the danger beeps let it speak. */
    var speaking: Bool { !alerts.isEmpty }

    /** Reads them in the background at launch, so "Démarrer" never waits for them. */
    static func prewarm() {
        DispatchQueue.global(qos: .userInitiated).async { _ = tones }
    }

    /** Every sound ready to be heard at once; one needed before that is made on the spot. */
    func prepare() {
        for tone in Bridge.shared.tones() { _ = player(tone, leadMs: 0) }
    }

    /**
     * [tone] then [text] (each may be missing). [urgent]: said now, the voice under way is cut. The
     * voice setting is applied here: without it only the sound is heard.
     */
    func play(_ tone: CoreTone?, _ text: String?, urgent: Bool = false) {
        let settings = SettingsStore.shared
        let said = settings.voice ? text : nil
        guard tone != nil || said != nil else { return }
        stopBeep()
        let focus = AudioFocus.shared
        let bluetooth = focus.bluetooth
        let alert = Alert(tone: tone, text: said, pause: settings.pauseMusic, leadMs: leadMs(bluetooth), bluetooth: bluetooth)
        let cut = urgent ? alerts : []
        if urgent { alerts = [] }
        alerts.append(alert)
        if let said {
            // Read while the tone sounds. After a tone Bluetooth is awake, but the music's pause may have let it doze.
            let lead = tone == nil ? alert.leadMs : bluetooth ? Int(Bridge.shared.leadMs(idleMs: .max, playing: true)) : 0
            Self.reader.async { [weak self] in
                let voice = SoundFiles.voice(said).flatMap { SoundFiles.player($0, leadMs: lead) }
                DispatchQueue.main.async {
                    alert.voice = voice
                    alert.read = true
                    self?.advance(alert)
                }
            }
        }
        focus.acquire(pause: alert.pause) { [weak self] in
            alert.ready = true
            self?.advance(alert)
        }
        // After the new one took the music: it never comes up in between.
        cut.forEach(stop)
        if alerts.first === alert { start(alert) }
    }

    /** One danger beep; the music stays down until the next. */
    func beep(_ beep: CoreBeep) {
        guard !speaking else { return }
        let focus = AudioFocus.shared
        let bluetooth = focus.bluetooth
        let lead = leadMs(bluetooth)
        let lengthMs = Int(beep.tone.lengthMs) + lead
        focus.duckFor(durationMs: lengthMs, holdMs: Int(Bridge.shared.dangerMaxMs()) + 1_000, pause: SettingsStore.shared.pauseMusic)
        currentBeep = player(beep.tone, leadMs: lead)
        sound(currentBeep, gain: Bridge.shared.dangerGain(speed: speed, volume: volume, softDb: beep.softDb))
        if bluetooth { bluetoothUntil = Date().addingTimeInterval(Double(lengthMs) / 1000) }
    }

    /** The driver ignored a radar: the alert under way and those waiting stop now. */
    func hush() {
        stopBeep()
        let all = alerts
        alerts = []
        all.forEach(stop)
    }

    func stopBeep() {
        currentBeep?.stop()
        currentBeep = nil
    }

    func shutdown() {
        let all = alerts
        alerts = []
        all.forEach(stop)
        players.values.forEach { $0.stop() }
    }

    // MARK: - One alert

    private func start(_ alert: Alert) {
        let now = Date()
        var voiceMs = 0
        if let tone = alert.tone {
            alert.tonePlayer = player(tone, leadMs: alert.leadMs)
            sound(alert.tonePlayer, gain: beepGain(softDb: 0))
            voiceMs = alert.leadMs + Int(tone.voiceAfterMs)
        }
        let from = now.addingTimeInterval(Double(voiceMs) / 1000)
        alert.voiceFrom = from
        guard alert.text != nil else {
            return after(Double(alert.leadMs + Int(alert.tone?.lengthMs ?? 0)) / 1000) { [weak self] in self?.finish(alert) }
        }
        after(from.timeIntervalSince(now)) { [weak self] in self?.advance(alert) }
        after(from.timeIntervalSince(now) + Self.waitS) { [weak self] in
            alert.ready = true
            // Never read at all: the next alerts must not wait for it.
            if !alert.read { self?.finish(alert) } else { self?.advance(alert) }
        }
    }

    /** The voice, once its turn has come, its files are read and the music is out of the way. */
    private func advance(_ alert: Alert) {
        guard alert === alerts.first, !alert.saying, alert.text != nil, alert.read, alert.ready,
              let from = alert.voiceFrom, Date() >= from.addingTimeInterval(-0.005) else { return }
        guard let voice = alert.voice else { return finish(alert) }
        alert.saying = true
        sound(voice, gain: Bridge.shared.voiceGain(speedKmh: speed, volume: volume))
        after(voice.duration + 0.05) { [weak self] in self?.finish(alert) }
    }

    /** [alert] is over: the music's turn, or the next alert's. */
    private func finish(_ alert: Alert) {
        guard !alert.over, alert === alerts.first else { return }
        alerts.removeFirst()
        // The next one took the music when it was asked: it stays down.
        release(alert)
        if let next = alerts.first { start(next) }
    }

    private func stop(_ alert: Alert) {
        guard !alert.over else { return }
        alert.tonePlayer?.stop()
        alert.voice?.stop()
        release(alert)
    }

    private func release(_ alert: Alert) {
        alert.over = true
        if alert.bluetooth { bluetoothUntil = Date() }
        AudioFocus.shared.release(pause: alert.pause)
    }

    // MARK: - Sounds

    private func player(_ tone: CoreTone, leadMs: Int) -> AVAudioPlayer? {
        let key = "\(tone.file) \(leadMs)"
        if players[key] == nil, let pcm = Self.tones[tone.file] { players[key] = SoundFiles.player(pcm, leadMs: leadMs) }
        return players[key]
    }

    private func sound(_ player: AVAudioPlayer?, gain: Float) {
        player?.stop()
        player?.currentTime = 0
        player?.volume = gain
        player?.play()
    }

    private var speed: Int32 { Int32(DriveModel.shared.shownSpeed ?? -1) }

    private var volume: Double { Double(AVAudioSession.sharedInstance().outputVolume) }

    private func beepGain(softDb: Double) -> Float { Bridge.shared.beepGain(speedKmh: speed, volume: volume, softDb: softDb) }

    private func leadMs(_ bluetooth: Bool) -> Int {
        guard bluetooth else { return 0 }
        let idle = Int64(min(max(-bluetoothUntil.timeIntervalSinceNow, 0), 86_400) * 1000)
        return Int(Bridge.shared.leadMs(idleMs: idle, playing: AudioFocus.shared.musicAwake))
    }

    private func after(_ seconds: Double, _ block: @escaping () -> Void) {
        DispatchQueue.main.asyncAfter(deadline: .now() + max(seconds, 0), execute: block)
    }
}
