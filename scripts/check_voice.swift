// Opens every recording of Zenith's voice exactly as the app does (SoundFiles.swift) and fails if one
// is unreadable, silent or cut. Run by ios.yml on the macOS runner: swift scripts/check_voice.swift ios/voice
import AVFoundation

let folder = URL(fileURLWithPath: CommandLine.arguments[1])
let clips = try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).filter { $0.pathExtension == "caf" }
var bad = 0
for clip in clips {
    do {
        let file = try AVAudioFile(forReading: clip, commonFormat: .pcmFormatInt16, interleaved: true)
        guard let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        try file.read(into: buffer)
        let samples = UnsafeBufferPointer(start: buffer.int16ChannelData![0], count: Int(buffer.frameLength))
        let loudest = samples.map { abs(Int($0)) }.max() ?? 0
        let whole = file.length > 9_600 && Int64(buffer.frameLength) == file.length
        if !whole || loudest < 4_000 || file.processingFormat.sampleRate != 48_000 || file.processingFormat.channelCount != 1 {
            print("\(clip.lastPathComponent): \(buffer.frameLength)/\(file.length) samples, loudest \(loudest), \(file.processingFormat)")
            bad += 1
        }
    } catch {
        print("\(clip.lastPathComponent): \(error)")
        bad += 1
    }
}
print("\(clips.count) clips, \(bad) bad")
exit(clips.isEmpty || bad > 0 ? 1 : 0)
