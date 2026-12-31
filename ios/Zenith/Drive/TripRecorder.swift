import Foundation
import ZenithCore

/**
 * Records the drive as a GPX file, like on Android: points are appended every 30 s (written over
 * the closing tags, which follow again), so the file is always a whole GPX and never rewritten.
 * The file is made with the first points: a drive without a fix leaves no empty trip. The 10
 * latest trips are kept. Drive queue only.
 */
final class TripRecorder {
    private static let keep = 10
    let name: String
    private var segment: Bool
    private let file: URL
    private var handle: FileHandle?
    private var pending = ""
    private var lastFlush = Date()
    private let footer = Data(Bridge.shared.gpxFooter().utf8)

    init(resume: String = "") {
        let dir = Self.directory
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        // The trips stay in the phone: not even in the iCloud backup.
        dir.leaveOutOfBackup()
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd_HH-mm-ss"
        let stem = !resume.isEmpty ? resume : "trajet_\(f.string(from: Date()))"
        name = stem
        segment = !resume.isEmpty
        file = dir.appendingPathComponent("\(stem).gpx")
    }

    func add(_ fix: GpsFix) {
        if segment {
            if FileManager.default.fileExists(atPath: file.path) { pending += Bridge.shared.gpxSegment() }
            segment = false
        }
        pending += Bridge.shared.gpxPoint(fix: fix)
        if Date().timeIntervalSince(lastFlush) >= 30 { flush() }
    }

    func close() {
        flush()
        try? handle?.close()
        handle = nil
    }

    private func flush() {
        lastFlush = Date()
        guard !pending.isEmpty else { return }
        do {
            let handle = try opened()
            let end = try handle.seekToEnd()
            guard end >= UInt64(footer.count) else { return }
            try handle.seek(toOffset: end - UInt64(footer.count))
            try handle.write(contentsOf: Data(pending.utf8) + footer)
            pending = ""
        } catch {
            NSLog("Zenith trip: \(error)")
        }
    }

    /** The trip's file, made at the first points (header and closing tags), the oldest trips then dropped. */
    private func opened() throws -> FileHandle {
        if let handle { return handle }
        if !FileManager.default.fileExists(atPath: file.path) {
            FileManager.default.createFile(atPath: file.path, contents: Data(Bridge.shared.gpxHeader(name: name).utf8) + footer)
        }
        let made = try FileHandle(forUpdating: file)
        handle = made
        Self.prune()
        return made
    }

    static var directory: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("trips", isDirectory: true)
    }

    /** The latest recorded trip, to share from the settings. */
    static func latestTrip() -> URL? {
        trips().first { ((try? $0.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0) > 0 }
    }

    private static func trips() -> [URL] {
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.fileSizeKey])) ?? []
        return files.filter { $0.pathExtension == "gpx" }.sorted { $0.lastPathComponent > $1.lastPathComponent }
    }

    private static func prune() {
        for old in trips().dropFirst(keep) { try? FileManager.default.removeItem(at: old) }
    }
}
