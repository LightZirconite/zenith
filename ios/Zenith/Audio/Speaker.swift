import AVFoundation
import Foundation
import Observation

/**
 * French text-to-speech. The music ducks (or pauses, setting) while it speaks ([AudioFocus]); an
 * urgent alert drops what is still queued, so the driver never hears a stale one. No French voice
 * on the phone: nothing is spoken (the beeps still sound) and the settings say so. Main thread.
 */
final class Speaker: NSObject, AVSpeechSynthesizerDelegate {
    /** No French voice on this phone (seen at the last drive): the settings say how to get one. */
    static var frenchMissing: Bool { VoiceStatus.shared.frenchMissing }

    private var synth = AVSpeechSynthesizer()
    private var voice = Speaker.frenchVoice
    /** Utterances queued or speaking → whether each one paused the music. */
    private var queued: [ObjectIdentifier: Bool] = [:]
    /** Utterances not handed to the synthesizer yet: they wait for the music to be paused. */
    private var waiting: Set<ObjectIdentifier> = []

    /** A spoken alert is queued or under way (danger beeps wait for it). */
    var speaking: Bool { !queued.isEmpty }

    /** Kept once found (listing the voices is slow); looked for again at each drive while there is none. */
    private static var frenchVoice: AVSpeechSynthesisVoice?

    /** Finds the voice in the background at launch, so "Démarrer" never waits for it. */
    static func prewarm() { look { _ in } }

    private static func look(_ found: @escaping (AVSpeechSynthesisVoice?) -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            let voice = bestFrenchVoice()
            DispatchQueue.main.async {
                frenchVoice = voice
                VoiceStatus.shared.frenchMissing = voice == nil
                found(voice)
            }
        }
    }

    override init() {
        super.init()
        prepare()
        AudioFocus.shared.speaking = { [weak self] in self?.synth.isSpeaking ?? false }
        if voice == nil { Self.look { [weak self] in self?.voice = $0 } }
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
        guard let voice else { return }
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

    /** French from France first, the best quality installed (premium, enhanced, then default). */
    static func bestFrenchVoice() -> AVSpeechSynthesisVoice? {
        let french = AVSpeechSynthesisVoice.speechVoices().filter { $0.language.hasPrefix("fr") }
        func rank(_ v: AVSpeechSynthesisVoice) -> Int {
            let quality: Int
            switch v.quality {
            case .premium: quality = 3
            case .enhanced: quality = 2
            default: quality = 1
            }
            return quality * 2 + (v.language == "fr-FR" ? 1 : 0)
        }
        return french.max { rank($0) < rank($1) } ?? AVSpeechSynthesisVoice(language: "fr-FR")
    }
}

/** Whether a French voice exists, for the settings. */
@Observable
final class VoiceStatus {
    static let shared = VoiceStatus()
    var frenchMissing = false
}
