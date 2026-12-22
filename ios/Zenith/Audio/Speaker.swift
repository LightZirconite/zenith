import AVFoundation
import Foundation
import Observation
import ZenithCore

/**
 * French text-to-speech. The music ducks (or pauses, setting) while it speaks ([AudioFocus]); an
 * urgent alert drops what is still queued, so the driver never hears a stale one. It speaks with the
 * best French voice of the phone, or the one picked in the settings (core Voices). No French voice
 * on the phone: nothing is spoken (the beeps still sound) and the settings say so. Main thread.
 */
final class Speaker: NSObject, AVSpeechSynthesizerDelegate {
    /** No French voice on this phone (seen at the last drive): the settings say how to get one. */
    static var frenchMissing: Bool { VoiceStatus.shared.frenchMissing }

    private var synth = AVSpeechSynthesizer()
    /** The one of the drive under way: the settings speak through it. */
    static weak var drive: Speaker?
    /** Utterances queued or speaking → whether each one paused the music. */
    private var queued: [ObjectIdentifier: Bool] = [:]
    /** Utterances not handed to the synthesizer yet: they wait for the music to be paused. */
    private var waiting: Set<ObjectIdentifier> = []

    /** A spoken alert is queued or under way (danger beeps wait for it). */
    var speaking: Bool { !queued.isEmpty }

    /** The French voices, best first; kept once found (listing them is slow), looked for again at each drive while there is none. */
    private static var voices: [AVSpeechSynthesisVoice] = []

    /** The driver's choice while it is still on the phone, else the best. */
    private static var voice: AVSpeechSynthesisVoice? {
        let name = Bridge.shared.voicePick(ordered: VoiceStatus.shared.offered, chosen: SettingsStore.shared.voiceName)
        return voices.first { $0.identifier == name }
    }

    /** Finds the voices in the background at launch, so "Démarrer" never waits for them. */
    static func prewarm() {
        DispatchQueue.global(qos: .userInitiated).async {
            let found = frenchVoices()
            DispatchQueue.main.async {
                voices = found
                VoiceStatus.shared.offered = found.map(\.identifier)
                VoiceStatus.shared.frenchMissing = found.isEmpty
            }
        }
    }

    override init() {
        super.init()
        prepare()
        AudioFocus.shared.speaking = { [weak self] in self?.synth.isSpeaking ?? false }
        if Self.voices.isEmpty { Self.prewarm() }
    }

    private func prepare() {
        synth.usesApplicationAudioSession = true
        synth.delegate = self
    }

    /**
     * Speaks [text] after [delayMs] of silence (to let an alert tone finish first). [urgent] drops
     * the queue; [pauseMusic] pauses the music rather than lowering it.
     */
    func say(_ text: String, delayMs: Int = 0, urgent: Bool = false, pauseMusic: Bool = false) {
        guard let voice = Self.voice else { return }
        if urgent {
            // What still waits for the music to pause goes; didCancel releases what was queued.
            for id in waiting {
                if let paused = queued.removeValue(forKey: id) { AudioFocus.shared.release(pause: paused) }
            }
            waiting.removeAll()
            if synth.isSpeaking { synth.stopSpeaking(at: .immediate) }
        }
        let u = AVSpeechUtterance(string: text)
        u.voice = voice
        u.rate = AVSpeechUtteranceDefaultSpeechRate * 1.05
        u.volume = 1
        // Without a tone before it, a Bluetooth output needs a moment to wake up.
        let wait = delayMs == 0 && AudioFocus.shared.bluetooth ? AudioFocus.bluetoothLeadMs : delayMs
        u.preUtteranceDelay = Double(wait) / 1000
        let id = ObjectIdentifier(u)
        let asked = Date()
        queued[id] = pauseMusic
        waiting.insert(id)
        // Pausing the music would cut a sentence already under way: it starts once the music is paused.
        AudioFocus.shared.acquire(pause: pauseMusic) { [weak self] in
            guard let self, self.waiting.remove(id) != nil else { return }
            // The time spent pausing the music counts in the silence before the sentence.
            let left = Double(wait) / 1000 - Date().timeIntervalSince(asked)
            let wake = AudioFocus.shared.bluetooth ? Double(AudioFocus.bluetoothLeadMs) / 1000 : 0
            u.preUtteranceDelay = max(left, wake, 0)
            self.synth.speak(u)
        }
        // A synthesizer that never reports back (audio services restarted mid-sentence) would keep the
        // danger beeps silent and the music low for the rest of the drive: past a generous deadline
        // (the silence before it, slow speech, whatever is queued ahead) another one takes its place.
        let deadline = Double(wait) / 1000 + 8 + Double(text.count) * 0.15 + Double(queued.count) * 6
        DispatchQueue.main.asyncAfter(deadline: .now() + deadline) { [weak self] in self?.expire(u) }
    }

    /** [u] never reported back: a new synthesizer, or the next alerts would go the same way. */
    private func expire(_ u: AVSpeechUtterance) {
        guard queued[ObjectIdentifier(u)] != nil else { return }
        NSLog("Zenith voice: no answer, started again")
        synth.delegate = nil
        shutdown()
        synth = AVSpeechSynthesizer()
        prepare()
    }

    func shutdown() {
        synth.stopSpeaking(at: .immediate)
        for paused in queued.values { AudioFocus.shared.release(pause: paused) }
        queued.removeAll()
        waiting.removeAll()
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        finished(utterance)
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        finished(utterance)
    }

    private func finished(_ u: AVSpeechUtterance) {
        let run = { [weak self] in
            guard let self, let paused = self.queued.removeValue(forKey: ObjectIdentifier(u)) else { return }
            self.waiting.remove(ObjectIdentifier(u))
            AudioFocus.shared.release(pause: paused)
        }
        if Thread.isMainThread { run() } else { DispatchQueue.main.async(execute: run) }
    }

    /**
     * The French voices, best first (core Voices): the best quality installed (premium, enhanced, then
     * default), France's before the others. The robotic ones iOS keeps for screen readers (Eloquence)
     * and the joke ones only when there is nothing else.
     */
    private static func frenchVoices() -> [AVSpeechSynthesisVoice] {
        let french = AVSpeechSynthesisVoice.speechVoices().filter { $0.language.hasPrefix("fr") }
        let natural = french.filter { !$0.identifier.contains("eloquence") && !$0.voiceTraits.contains(.isNoveltyVoice) }
        let kept = natural.isEmpty ? french : natural
        let usual = AVSpeechSynthesisVoice(language: "fr-FR")
        guard !kept.isEmpty else { return usual.map { [$0] } ?? [] }
        let order = Bridge.shared.voiceOrder(
            voices: kept.map { CoreVoice(id: $0.identifier, quality: quality($0), france: $0.language == "fr-FR") },
            usual: usual?.identifier
        )
        return order.compactMap { id in kept.first { $0.identifier == id } }
    }

    private static func quality(_ voice: AVSpeechSynthesisVoice) -> Int32 {
        switch voice.quality {
        case .premium: 3
        case .enhanced: 2
        default: 1
        }
    }
}

/** The French voices of the phone, for the settings. */
@Observable
final class VoiceStatus {
    static let shared = VoiceStatus()
    /** Their identifiers, best first. */
    var offered: [String] = []
    var frenchMissing = false
}
