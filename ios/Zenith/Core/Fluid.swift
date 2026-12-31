// Port of app/src/main/kotlin/zenith/app/Fluid.kt.
import Foundation
import Observation
import UIKit
import ZenithCore

/**
 * How much Zenith draws on this iPhone (core Fluidity): from its model, corrected by what its pictures
 * showed over the openings of the app (core FluidMemory), or the driver's choice. That one, [base],
 * waits for the next opening: the map does not change under the driver's eyes. While the iPhone is hot
 * or saves its battery, the scenery is lightened at once ([level]). Main thread.
 */
@Observable
final class Fluid {
    static let shared = Fluid()

    /** What this iPhone is drawn at: the map, the take-off. */
    private(set) var base: FluidLevel
    /** Why the iPhone is to be spared at the moment (core Strain's number); 0 where the driver has chosen the level. */
    private(set) var strain: Int32 = 0
    /** The scenery, now. */
    private(set) var level: FluidLevel

    /** What this iPhone is, before anything was learned. */
    @ObservationIgnored private let device: Int32
    @ObservationIgnored private let strains = Bridge.shared.strainWatch()
    @ObservationIgnored private var again: DispatchWorkItem?

    /** What the drive under way costs (its battery, its heat, its pictures), for the settings' page; nil: no drive. */
    @ObservationIgnored private var meter: DriveMeter?
    @ObservationIgnored private var mapWatch: FrameWatch?
    @ObservationIgnored private var lastPicture: TimeInterval?
    /** The simple map can slow down during a drive without changing the map engine or the learned level. */
    @ObservationIgnored private var relief: MapRelief?
    private var mapStage: Int32 = 0
    @ObservationIgnored private var choicePending = false

    /** Said once per opening of the app, each. */
    @ObservationIgnored private var saidStruggles = false
    @ObservationIgnored private var saidKeepsUp = false

    private static let learnedKey = "fluidity_learned"
    private static let lastDriveKey = "fluidity_last_drive"
    /** A drive shorter than this says nothing: the one before is kept. */
    private static let worthKeepingS: TimeInterval = 2 * 60
    @ObservationIgnored private var startedAt: TimeInterval = 0

    private init() {
        let device = Bridge.shared.fluidityOf(machine: Self.machine())
        self.device = device
        // What the version before kept, and this one does not read.
        UserDefaults.standard.removeObject(forKey: "fluidity_seen")
        UserDefaults.standard.removeObject(forKey: "fluidity_strikes")
        Self.remember(Bridge.shared.fluidOpened(memory: Self.memory(), device: device, nowMs: Self.wallMs()))
        let base = Self.wanted(device)
        self.base = base
        level = base
        // iOS tells of both by itself: nothing is asked in a loop. It tells of the heat only to who has read it once.
        _ = ProcessInfo.processInfo.thermalState
        let center = NotificationCenter.default
        for name in [ProcessInfo.thermalStateDidChangeNotification, Notification.Name.NSProcessInfoPowerStateDidChange] {
            center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in self?.spare() }
        }
        // Not from here: it reads the settings, which may be waiting for this very object.
        DispatchQueue.main.async { [weak self] in self?.spare() }
    }

    /** A drive can start by itself with settings still open. Keep its map engine until it ends. */
    func chosen() {
        UserDefaults.standard.removeObject(forKey: Self.learnedKey)
        saidStruggles = false
        saidKeepsUp = false
        if meter != nil {
            choicePending = true
            relief = nil
            return
        }
        base = Self.wanted(device)
        spare()
    }

    private static func wanted(_ device: Int32) -> FluidLevel {
        Bridge.shared.fluidity(choice: Int32(SettingsStore.shared.fluidity), device: device, memory: memory())
    }

    private var automatic: Bool { SettingsStore.shared.fluidity == 0 }

    /** "iPhone12,1". */
    private static func machine() -> String {
        var info = utsname()
        uname(&info)
        return withUnsafeBytes(of: &info.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }

    // MARK: Heat and low power mode

    private func spare() {
        let process = ProcessInfo.processInfo
        let now = Self.clockMs()
        let read = Bridge.shared.strain(watch: strains, heat: Int32(process.thermalState.rawValue), saving: process.isLowPowerModeEnabled, nowMs: now)
        let next = automatic ? read : 0
        if next != strain { strain = next }
        updateLevel()
        if let meter { Bridge.shared.meterStrain(meter: meter, strain: next, nowMs: now) }
        // Cooler, but the scenery waits to be sure: asked again then, even without news.
        again?.cancel()
        again = nil
        let wait = Bridge.shared.strainAgainS(watch: strains)
        guard wait > 0 else { return }
        let work = DispatchWorkItem { [weak self] in self?.spare() }
        again = work
        DispatchQueue.main.asyncAfter(deadline: .now() + wait, execute: work)
    }

    // MARK: The pictures

    private func updateLevel() {
        let drawn = Bridge.shared.fluidityUnder(level: base.number, strain: strain, stage: mapStage)
        if drawn.number != level.number { level = drawn }
    }

    func mapFps(resting: Bool) -> Double {
        Bridge.shared.mapFps(level: base.number, stage: mapStage, calm: resting)
    }

    /**
     * The map asked for a picture at [time], one every [period] seconds: how late it came says whether
     * the iPhone keeps up. Only what says something of this iPhone at its level is judged: not while it
     * is spared, nor when the map has nothing to draw ([empty]).
     */
    func picture(at time: TimeInterval, period: TimeInterval, empty: Bool) {
        defer { lastPicture = time }
        guard let lastPicture, !empty, let mapWatch, strain == 0 else { return }
        let elapsed = (time - lastPicture) * 1_000
        // The live watch follows the current stage, the longer-term watch the base level.
        // Neither counts a deliberately slower pace (such as the screen at rest) as a delay.
        let requested = period * 1_000
        if let relief, automatic, Bridge.shared.mapDrawn(relief: relief, elapsedMs: elapsed, requestedMs: requested) {
            mapStage = relief.stage
            updateLevel()
        }
        guard elapsed > 0, elapsed <= Bridge.shared.mapAsleepMs() else { return }
        learn(Bridge.shared.frameTook(watch: mapWatch, ms: elapsed - requested + base.mapFrameMs))
    }

    /** Only consecutive requests with a moving camera count. After a still picture, start a new pair. */
    @MainActor
    func simplePicture(at time: TimeInterval, after previous: TimeInterval, period: TimeInterval) {
        guard base.simpleMap else { return } // The online map has its own clock even when ours covers it.
        guard UIApplication.shared.applicationState == .active, !PipController.shared.isActive else {
            pause()
            return
        }
        picture(at: time, period: period, empty: lastPicture != previous)
    }

    private func learn(_ verdict: Int32) {
        guard verdict != 0, automatic, !choicePending else { return }
        if verdict == 2 {
            guard !saidStruggles else { return }
            saidStruggles = true
            Self.remember(Bridge.shared.fluidStruggled(memory: Self.memory(), drawn: base.number, nowMs: Self.wallMs()))
        } else {
            guard !saidKeepsUp, !saidStruggles else { return }
            saidKeepsUp = true
            Self.remember(Bridge.shared.fluidKeptUp(memory: Self.memory(), drawn: base.number, device: device, nowMs: Self.wallMs()))
        }
    }

    /** The map is gone or hidden: the next picture is not late. */
    func pause() { lastPicture = nil }

    // MARK: The drive's figures

    func driveStarted() {
        let now = Self.clockMs()
        startedAt = ProcessInfo.processInfo.systemUptime
        let meter = Bridge.shared.driveMeter(nowMs: now)
        Bridge.shared.meterStrain(meter: meter, strain: strain, nowMs: now)
        self.meter = meter
        mapWatch = Bridge.shared.mapWatch(gapMs: base.mapFrameMs)
        relief = automatic ? Bridge.shared.mapRelief(level: base.number) : nil
        lastPicture = nil
    }

    /** The battery, now and then: 0 to 1, negative when iOS does not say. */
    func battery(level: Float, charging: Bool) {
        guard let meter else { return }
        Bridge.shared.meterBattery(meter: meter, level: level >= 0 ? Double(level) * 100 : -1, charging: charging, nowMs: Self.clockMs())
    }

    /** Kept for the page; [real]: not a simulated drive, which says nothing of a real one. */
    func driveEnded(real: Bool) {
        if real, let meter, ProcessInfo.processInfo.systemUptime - startedAt >= Self.worthKeepingS {
            let map = mapWatch.flatMap { $0.shown > 0 ? $0 : nil }
            UserDefaults.standard.set(Bridge.shared.meterText(meter: meter, nowMs: Self.clockMs(), map: map), forKey: Self.lastDriveKey)
        }
        meter = nil
        mapWatch = nil
        relief = nil
        if choicePending {
            choicePending = false
            mapStage = 0
            base = Self.wanted(device)
            spare()
        } else if mapStage != 0 {
            mapStage = 0
            updateLevel()
        }
        lastPicture = nil
    }

    /** The page « Relevé de fluidité » (core FluidReport). */
    func report() -> [ReportLine] {
        coreReport().enumerated().map { ReportLine(id: $0.offset, title: $0.element.title, value: $0.element.value) }
    }

    /** The same as a few lines of text, to share. */
    func reportText() -> String {
        let version = Updater.shared.currentVersion
        return Bridge.shared.fluidReportText(app: "Zenith \(version)", device: "\(Self.machine()), iOS \(UIDevice.current.systemVersion)", lines: coreReport())
    }

    private func coreReport() -> [CoreLine] {
        let data = DriveModel.shared.data
        return Bridge.shared.fluidReport(
            choice: Int32(SettingsStore.shared.fluidity),
            device: device,
            base: base.number,
            now: level.number,
            strain: strain,
            memory: Self.memory(),
            readMs: Int64(data.readMs ?? -1),
            readPacked: data.readPacked,
            usedMb: Self.usedMb(),
            drive: UserDefaults.standard.string(forKey: Self.lastDriveKey)
        )
    }

    /** The memory iOS counts Zenith for (what it closes apps over); -1 unknown. */
    private static func usedMb() -> Int32 {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
        let read = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count) }
        }
        return read == KERN_SUCCESS ? Int32(info.phys_footprint / (1024 * 1024)) : -1
    }

    // MARK: What is kept

    private static func memory() -> String { UserDefaults.standard.string(forKey: learnedKey) ?? "" }

    private static func remember(_ text: String) { UserDefaults.standard.set(text, forKey: learnedKey) }

    /** For what lasts from one opening to the next. */
    private static func wallMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1_000) }

    /** For what lasts a drive: only goes forward. */
    private static func clockMs() -> Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1_000) }
}

/** A line of the page « Relevé de fluidité ». */
struct ReportLine: Identifiable, Equatable {
    let id: Int
    let title: String
    let value: String
}

/** The setting, where this iPhone draws it at all ([Fluid]). */
extension SettingsStore {
    var flies: Bool { flight && Fluid.shared.level.flight }
    /** The Canvas plays on the drive screen; else, where the setting is on, a still picture has its place ([MusicStill]). */
    var canvasShown: Bool { spotifyCanvas && Fluid.shared.level.movingVideo }
    /** The Canvas is looked for: a hot iPhone still plays it in the small window, slower ([PipController]). */
    var canvasWanted: Bool { spotifyCanvas && Fluid.shared.base.movingVideo }
}
