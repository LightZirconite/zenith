import Darwin
import Foundation
import Observation
import UIKit

/**
 * After a crash, home offers "Zenith s'est fermé la dernière fois · toucher pour envoyer le
 * rapport" (as on Android): an uncaught Objective-C exception or a fatal signal (Swift trap,
 * Kotlin/Native abort, bad memory access) writes a short report (device, iOS, version, reason,
 * call stack) to Application Support/crash.txt. Shared only if the driver taps it.
 */
@Observable
final class CrashGuard {
    static let shared = CrashGuard()

    /** The last crash's report, kept until shared or put away. */
    private(set) var report: String?

    @ObservationIgnored private let file: URL
    /** Version, device, date: the report's first lines, built at launch. */
    @ObservationIgnored private var baseHeader = ""

    private init() {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        file = dir.appendingPathComponent("crash.txt")
        report = (try? String(contentsOf: file, encoding: .utf8)).flatMap { $0.isEmpty ? nil : $0 }
    }

    /** Zenith crashed in the last two minutes: a drive cut by it is not picked up again at once. */
    var crashedRecently: Bool {
        guard let written = try? FileManager.default.attributesOfItem(atPath: file.path)[.modificationDate] as? Date else { return false }
        return Date().timeIntervalSince(written) < 120
    }

    /** Installs the handlers; called once at launch. */
    func install() {
        baseHeader = """
            Zenith \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?") \
            (\(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"))
            \(Self.machine()) · iOS \(UIDevice.current.systemVersion)
            \(ISO8601DateFormatter().string(from: Date()))

            """
        CrashFile.prepare(path: file.path, header: baseHeader + "\n")
        NSSetUncaughtExceptionHandler { e in
            let text = "Exception \(e.name.rawValue): \(e.reason ?? "")\n" + e.callStackSymbols.joined(separator: "\n") + "\n"
            CrashFile.append(text)
        }
        for sig in [SIGABRT, SIGILL, SIGSEGV, SIGBUS, SIGFPE, SIGTRAP] {
            signal(sig) { s in
                CrashFile.appendSignal(s)
                signal(s, SIG_DFL)
                raise(s)
            }
        }
    }

    /**
     * What the app holds now (memory, road tiles), written into a future report's header (as on
     * Android). Called when the tiles change; any thread.
     */
    func note(tiles: Int) {
        guard !baseHeader.isEmpty else { return }
        CrashFile.prepare(path: file.path, header: baseHeader + "mémoire \(Self.footprintMB()) Mo · tuiles \(tiles)\n\n")
    }

    /** The app's memory as iOS counts it (phys_footprint), -1 if unknown. */
    private static func footprintMB() -> Int {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let result = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        return result == KERN_SUCCESS ? Int(info.phys_footprint / 1_048_576) : -1
    }

    /** Put away (shared, or dismissed). */
    func clear() {
        report = nil
        try? FileManager.default.removeItem(at: file)
    }

    private static func machine() -> String {
        var info = utsname()
        uname(&info)
        return withUnsafeBytes(of: &info.machine) { raw in
            String(decoding: raw.prefix { $0 != 0 }, as: UTF8.self)
        }
    }
}

/**
 * The crash file, written from a signal handler: only async-signal-safe calls there (open, write
 * of bytes prepared beforehand), the header and the path built at launch.
 */
private enum CrashFile {
    nonisolated(unsafe) static var path: [CChar] = []
    nonisolated(unsafe) static var header: [UInt8] = []

    static func prepare(path p: String, header h: String) {
        path = Array(p.utf8CString)
        header = Array(h.utf8)
    }

    /** The exception's own report is in the file: the abort signal that follows adds to it. */
    nonisolated(unsafe) static var written = false
    private static let signalLine: [UInt8] = Array("Signal ".utf8)

    static func append(_ text: String) {
        write(header + Array(text.utf8))
        written = true
    }

    /**
     * After an uncaught exception the runtime aborts: that signal is added below the exception and
     * its stack instead of replacing them. No allocation here (signal handler): digits on the stack.
     */
    static func appendSignal(_ s: Int32) {
        if !written { write(header) }
        var digits: (UInt8, UInt8, UInt8) = (48 + UInt8((s / 10) % 10), 48 + UInt8(s % 10), 10)
        guard !path.isEmpty else { return }
        let fd = path.withUnsafeBufferPointer { open($0.baseAddress!, O_WRONLY | O_CREAT | O_APPEND, 0o644) }
        guard fd >= 0 else { return }
        signalLine.withUnsafeBufferPointer { _ = Darwin.write(fd, $0.baseAddress, $0.count) }
        withUnsafeBytes(of: &digits) { _ = Darwin.write(fd, $0.baseAddress, 3) }
        close(fd)
    }

    private static func write(_ bytes: [UInt8]) {
        guard !path.isEmpty else { return }
        let fd = path.withUnsafeBufferPointer { open($0.baseAddress!, O_WRONLY | O_CREAT | O_TRUNC, 0o644) }
        guard fd >= 0 else { return }
        bytes.withUnsafeBufferPointer { _ = Darwin.write(fd, $0.baseAddress, $0.count) }
        close(fd)
    }
}
