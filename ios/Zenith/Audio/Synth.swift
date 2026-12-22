import AVFoundation
import Foundation

/** PCM samples to a WAV in memory, played by AVAudioPlayer. */
enum Synth {
    static let rate = 44_100

    /** 16-bit mono WAV of [samples] (-1…1, clipped). */
    static func wav(_ samples: [Float], rate: Int = Synth.rate) -> Data {
        wav(samples.map { Int16(max(-1, min(1, $0)) * Float(Int16.max)) }, rate: rate, channels: 1)
    }

    /** 16-bit WAV of [samples], the [channels] in turn. */
    static func wav(_ samples: [Int16], rate: Int, channels: Int) -> Data {
        var data = Data(capacity: 44 + samples.count * 2)
        func u32(_ v: UInt32) { withUnsafeBytes(of: v.littleEndian) { data.append(contentsOf: $0) } }
        func u16(_ v: UInt16) { withUnsafeBytes(of: v.littleEndian) { data.append(contentsOf: $0) } }
        let bytes = UInt32(samples.count * 2)
        let frame = UInt32(channels * 2)
        data.append(contentsOf: Array("RIFF".utf8)); u32(36 + bytes)
        data.append(contentsOf: Array("WAVE".utf8))
        data.append(contentsOf: Array("fmt ".utf8)); u32(16); u16(1); u16(UInt16(channels)); u32(UInt32(rate)); u32(UInt32(rate) * frame)
        u16(UInt16(frame)); u16(16)
        data.append(contentsOf: Array("data".utf8)); u32(bytes)
        // iPhones are little-endian, as WAV is.
        samples.withUnsafeBytes { data.append(contentsOf: $0) }
        return data
    }

    /** A player for [samples], ready to play; nil if iOS refuses the data. */
    static func player(_ samples: [Float], rate: Int = Synth.rate) -> AVAudioPlayer? {
        player(wav: wav(samples, rate: rate))
    }

    static func player(wav: Data) -> AVAudioPlayer? {
        let p = try? AVAudioPlayer(data: wav, fileTypeHint: AVFileType.wav.rawValue)
        p?.prepareToPlay()
        if let p { AudioFocus.shared.track(p) }
        return p
    }
}
