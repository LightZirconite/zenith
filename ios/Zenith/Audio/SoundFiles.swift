import AVFoundation
import Foundation
import ZenithCore

/**
 * Zenith's own sounds, shipped in the app (`sounds/` at the root of the repository, the same files as
 * on Android), as 16-bit samples: the alerts in stereo, the voice on one channel (port of SoundFiles.kt).
 */
enum SoundFiles {
    /** Samples ready to become a player: [channels] in turn, at [rate]. */
    struct Pcm {
        let samples: [Int16]
        let rate: Int
        let channels: Int
    }

    static func data(_ folder: String, _ name: String) -> Data? {
        Bundle.main.url(forResource: name, withExtension: "wav", subdirectory: folder).flatMap { try? Data(contentsOf: $0) }
    }

    /** The samples of the alert [file]. Written by scripts/sounds.py: a plain 44-byte header, 24 kHz, stereo, 16 bits. */
    static func tone(_ file: String) -> Pcm? {
        guard let wav = data("tones", file), wav.count > 44 else { return nil }
        let samples = [UInt8](wav.dropFirst(44)).withUnsafeBytes { raw in
            (0..<raw.count / 2).map { Int16(littleEndian: raw.loadUnaligned(fromByteOffset: $0 * 2, as: Int16.self)) }
        }
        return Pcm(samples: samples, rate: 24_000, channels: 2)
    }

    /** [text] as the voice says it, its recorded parts put together (core Speech); nil when nothing of it can be. */
    static func voice(_ text: String) -> Pcm? {
        let parts = Bridge.shared.voiceClips(text: text).compactMap(clip)
        guard !parts.isEmpty else { return nil }
        let gap = [Int16](repeating: 0, count: Int(Bridge.shared.voiceGapMs()) * voiceRate / 1000)
        var samples = Array(parts.joined(separator: gap))
        let shaped = samples.withUnsafeMutableBytes { bytes in
            Bridge.shared.shapeVoice(buffer: bytes.baseAddress, byteCount: Int32(bytes.count))
        }
        if !shaped { NSLog("Zenith voice: playing the original recording") }
        return Pcm(samples: samples, rate: voiceRate, channels: 1)
    }

    /** Opus is always 48 kHz. */
    private static let voiceRate = 48_000

    /** A recording: Opus in CAF, made by scripts/voice_caf.py from the files Android ships. */
    private static func clip(_ name: String) -> [Int16]? {
        guard let url = Bundle.main.url(forResource: name, withExtension: "caf", subdirectory: "voice") else { return nil }
        do {
            let file = try AVAudioFile(forReading: url, commonFormat: .pcmFormatInt16, interleaved: true)
            guard let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)) else { return nil }
            try file.read(into: buffer)
            guard let samples = buffer.int16ChannelData?[0], buffer.frameLength > 0 else { return nil }
            return Array(UnsafeBufferPointer(start: samples, count: Int(buffer.frameLength)))
        } catch {
            NSLog("Zenith voice \(name): \(error)")
            return nil
        }
    }

    /** A player for [pcm] after [leadMs] of silence, ready to play; nil if iOS refuses it. */
    static func player(_ pcm: Pcm, leadMs: Int = 0) -> AVAudioPlayer? {
        let lead = [Int16](repeating: 0, count: leadMs * pcm.rate / 1000 * pcm.channels)
        return Synth.player(wav: Synth.wav(lead + pcm.samples, rate: pcm.rate, channels: pcm.channels))
    }
}
