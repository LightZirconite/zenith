import Foundation
import ZenithCore

/**
 * Offline data built by the CI and published on the GitHub "data" release, as on Android:
 * radars.json (whole France) and 0.5° road tiles with speed limits, downloaded around the car and
 * cached on the phone, so alerts keep working without network. Loading runs on its own queue; the
 * road network is read by the drive queue under a lock. The radar lists download on a queue of
 * their own, as Android does in parallel: the road tiles never wait behind them.
 */
final class DriveData {
    private static let base = "https://github.com/LightZirconite/zenith/releases/download/data"
    private static let day: TimeInterval = 24 * 3600
    private static let retry: TimeInterval = 60
    /** Road tiles within this distance stay in memory (5 km are wanted around the car). */
    private static let keepM: Double = 12_000
    /** radars.json is rebuilt several times a day (new official cameras, Lufop). */
    private static let radarsMaxAge: TimeInterval = 4 * 3600
    /** Radars abroad grow slowly (what the Lufop quota leaves after France). */
    private static let abroadMaxAge: TimeInterval = 7 * 24 * 3600
    /** How often a fresh radars.json is looked at again during a drive. */
    private static let radarsCheck: TimeInterval = 600

    private let queue = DispatchQueue(label: "zenith-data")
    /** Downloads of the radar lists (no state of this class is touched there). */
    private let fetch = DispatchQueue(label: "zenith-data-radars")
    private let lock = NSLock()
    private let dir: URL
    private let tileDir: URL
    private let radarFile: URL
    /** Radars abroad (Lufop harvest outside France), fetched only once the car drives abroad. */
    private let abroadFile: URL
    private let manifestFile: URL
    private let schemaFile: URL
    private let http: URLSession

    // Data queue only.
    private var tiles: [String: [RoadSegment]] = [:]
    private var pending = Set<String>()
    private var failedAt: [String: Date] = [:]
    private var lastWanted: [String] = []
    private var availableTiles: [String: Int64?]?
    private var status = DataStatus()
    private var onRadars: ((RadarData) -> Void)?
    private var france: RadarData?
    private var abroad: RadarData?
    private var abroadAsked = false

    private var _network: RoadNetwork?
    /** Current road network around the car (any thread). */
    var network: RoadNetwork? {
        lock.lock()
        defer { lock.unlock() }
        return _network
    }

    /** Called on the main thread when the status changes. */
    var onStatus: ((DataStatus) -> Void)?

    init() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        dir = support.appendingPathComponent("data", isDirectory: true)
        tileDir = dir.appendingPathComponent("tiles", isDirectory: true)
        radarFile = dir.appendingPathComponent("radars.json")
        abroadFile = dir.appendingPathComponent("radars_abroad.json")
        manifestFile = dir.appendingPathComponent("manifest.json")
        schemaFile = tileDir.appendingPathComponent("schema")
        try? FileManager.default.createDirectory(at: tileDir, withIntermediateDirectories: true)
        let config = URLSessionConfiguration.default
        // 15 s without a byte ends a download; the whole of it may take long on a weak link (Paris's
        // tile is 9.5 MB): a short limit there made it start over for ever.
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 900
        config.waitsForConnectivity = false
        http = URLSession(configuration: config)
    }

    /**
     * Loads cached radars and zones now, and keeps them fresh for the whole drive: fetched from
     * GitHub when older than 4 h, tried again every minute while that fails (a drive that starts
     * without network gets its radars as soon as the network is there).
     */
    func loadRadars(_ onLoaded: @escaping (RadarData) -> Void) {
        queue.async { [self] in
            onRadars = onLoaded
            if FileManager.default.fileExists(atPath: radarFile.path) { publishRadars() }
        }
        refreshRadars()
    }

    /** Ends with this object (the drive): each round holds it weakly. */
    private func refreshRadars() {
        fetch.async { [weak self] in
            guard let self else { return }
            var wait = Self.radarsCheck
            let exists = FileManager.default.fileExists(atPath: radarFile.path)
            if !exists || age(radarFile) > Self.radarsMaxAge {
                let ok = download("radars.json", to: radarFile, valid: Self.isRadarList)
                queue.async {
                    if ok {
                        self.publishRadars()
                    } else if !exists {
                        // With a cached list the drive goes on with it: nothing to warn about.
                        self.change { $0.radarError = "Données radars indisponibles" }
                    }
                }
                wait = Self.retry
            }
            fetch.asyncAfter(deadline: .now() + wait) { [weak self] in self?.refreshRadars() }
        }
    }

    /** A downloaded radar list the core can read: a bad one never replaces the cached copy. */
    private static func isRadarList(_ file: URL) -> Bool {
        guard let text = try? String(contentsOf: file, encoding: .utf8) else { return false }
        return Bridge.shared.radarData(text: text) != nil
    }

    /** Makes sure the road tiles around the point are loaded; cheap to call on every fix. */
    func ensureTiles(lat: Double, lon: Double) {
        queue.async { [self] in
            let flat = Bridge.shared.tilesAround(lat: lat, lon: lon, marginM: 5_000).map { Int32($0.intValue) }
            var wanted: [(Int32, Int32)] = []
            var i = 0
            while i + 1 < flat.count {
                wanted.append((flat[i], flat[i + 1]))
                i += 2
            }
            let names = wanted.map { Bridge.shared.tileFileName(i: $0.0, j: $0.1) }
            lastWanted = names
            let here = Bridge.shared.tileFileName(i: Int32((lat * 2).rounded(.down)), j: Int32((lon * 2).rounded(.down)))
            checkAbroad(here)
            let now = Date()
            let missing = zip(names, wanted).filter { name, _ in
                tiles[name] == nil && !pending.contains(name) && now.timeIntervalSince(failedAt[name] ?? .distantPast) > Self.retry
            }
            if missing.isEmpty {
                let ready = settled(names)
                if status.roadsReady != ready { change { $0.roadsReady = ready } }
                return
            }
            change { $0.roadsReady = false; $0.loading = true }
            let available = availableTiles ?? loadManifest()
            checkAbroad(here)
            var failed: String?
            for (name, _) in missing {
                pending.insert(name)
                let file = tileDir.appendingPathComponent(name)
                if let segments = loadTile(name, file: file, available: available) {
                    tiles[name] = segments
                    failedAt[name] = nil
                } else {
                    failedAt[name] = Date()
                    failed = "Données tuile \(name) indisponibles"
                }
                pending.remove(name)
            }
            // Only the tiles within keepM stay in memory: a whole ring of neighbours around Paris filled
            // Android's heap (out of memory). The margin over the 5 km wanted spares reloads.
            let near = Bridge.shared.tilesAround(lat: lat, lon: lon, marginM: Self.keepM).map { Int32($0.intValue) }
            var keep = Set(lastWanted)
            var k = 0
            while k + 1 < near.count {
                keep.insert(Bridge.shared.tileFileName(i: near[k], j: near[k + 1]))
                k += 2
            }
            tiles = tiles.filter { keep.contains($0.key) }
            let net = Bridge.shared.network(tiles: Array(tiles.values))
            lock.lock()
            _network = net
            lock.unlock()
            let ready = settled(lastWanted)
            let count = tiles.count
            // A tile that failed once and came back (network back) no longer shows an error.
            change { $0.tilesLoaded = count; $0.loading = false; $0.tileError = failed; $0.roadsReady = ready }
            CrashGuard.shared.note(tiles: count)
        }
    }

    /** One tile: cached, refreshed when the manifest gives another size, parsed; nil on failure. */
    private func loadTile(_ name: String, file: URL, available: [String: Int64?]?) -> [RoadSegment]? {
        if let available, available[name] == nil { return [] }
        let exists = FileManager.default.fileExists(atPath: file.path)
        if !exists {
            guard download(name, to: file) else { return nil }
        } else {
            // A size different from the manifest's: the tile was rebuilt (weekly), fetch the new one.
            let size = (try? FileManager.default.attributesOfItem(atPath: file.path)[.size] as? Int64) ?? -1
            let outdated: Bool
            if let known = available?[name], let expected = known { outdated = expected != size } else { outdated = age(file) > 30 * Self.day }
            // Offline: the cached tile still does.
            if outdated { _ = download(name, to: file) }
        }
        // Read as it inflates, never whole in memory (as on Android).
        guard let segments = Bridge.shared.tileFile(path: file.path) else {
            // A damaged cached tile would fail forever: fetched again on the next try.
            try? FileManager.default.removeItem(at: file)
            return nil
        }
        return segments
    }

    /** Each tile is loaded, or failed and waits for its retry (offline): nothing more to wait for. */
    private func settled(_ names: [String]) -> Bool {
        names.allSatisfy { (tiles[$0] != nil || failedAt[$0] != nil) && !pending.contains($0) }
    }

    private func loadManifest() -> [String: Int64?]? {
        if !FileManager.default.fileExists(atPath: manifestFile.path) || age(manifestFile) > Self.day {
            // Without it every tile is simply tried: a failing tile says so itself.
            _ = download("manifest.json", to: manifestFile)
        }
        guard let data = try? Data(contentsOf: manifestFile),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let list = json["tiles"] as? [String: Any] else { return nil }
        dropOutdatedTiles(schema: (json["schema"] as? Int) ?? 1)
        var out: [String: Int64?] = [:]
        for (name, size) in list { out[name] = (size as? NSNumber)?.int64Value }
        availableTiles = out
        return out
    }

    /** Tiles of an older content version are deleted once, so they come back new. */
    private func dropOutdatedTiles(schema: Int) {
        let cached = (try? String(contentsOf: schemaFile, encoding: .utf8)).flatMap { Int($0.trimmingCharacters(in: .whitespacesAndNewlines)) } ?? 1
        guard schema > cached else { return }
        let files = (try? FileManager.default.contentsOfDirectory(at: tileDir, includingPropertiesForKeys: nil)) ?? []
        for f in files where f.lastPathComponent.hasSuffix(".json.gz") { try? FileManager.default.removeItem(at: f) }
        try? String(schema).write(to: schemaFile, atomically: true, encoding: .utf8)
    }

    private func publishRadars() {
        guard let text = try? String(contentsOf: radarFile, encoding: .utf8), let pack = Bridge.shared.radarData(text: text) else {
            change { $0.radarError = "Données radars indisponibles" }
            return
        }
        let modified = (try? FileManager.default.attributesOfItem(atPath: radarFile.path)[.modificationDate] as? Date) ?? nil
        france = pack
        change {
            $0.radarsUpdated = modified
            $0.radarError = nil
        }
        deliver()
    }

    /** France's radars, with those abroad once loaded, to the drive (data queue). */
    private func deliver() {
        guard let home = france else { return }
        let pack = abroad.map { Bridge.shared.withAbroad(home: home, abroad: $0) } ?? home
        let radars = Int(Bridge.shared.radarCount(data: pack))
        change { $0.radarCount = radars }
        onRadars?(pack)
    }

    /**
     * The car outside France (its tile is not among France's road tiles, manifest read): the radars
     * abroad are fetched once per drive, refreshed after a week, the cached copy used offline.
     */
    private func checkAbroad(_ here: String) {
        guard let available = availableTiles, !abroadAsked, available[here] == nil else { return }
        abroadAsked = true
        fetchAbroad()
    }

    /** Tried until the file is there (roaming data slow to come up after the border). */
    private func fetchAbroad() {
        fetch.async { [weak self] in
            guard let self else { return }
            if !FileManager.default.fileExists(atPath: abroadFile.path) || age(abroadFile) > Self.abroadMaxAge {
                _ = download("radars_abroad.json", to: abroadFile, valid: Self.isRadarList)
            }
            guard let text = try? String(contentsOf: abroadFile, encoding: .utf8), let pack = Bridge.shared.radarData(text: text) else {
                fetch.asyncAfter(deadline: .now() + Self.retry) { [weak self] in self?.fetchAbroad() }
                return
            }
            queue.async {
                self.abroad = pack
                self.deliver()
            }
        }
    }

    private func change(_ edit: (inout DataStatus) -> Void) {
        edit(&status)
        let s = status
        DispatchQueue.main.async { [weak self] in self?.onStatus?(s) }
    }

    private func age(_ url: URL) -> TimeInterval {
        let modified = (try? FileManager.default.attributesOfItem(atPath: url.path)[.modificationDate] as? Date) ?? .distantPast
        return Date().timeIntervalSince(modified)
    }

    /**
     * Blocking download (data or radar queue); true when [target] was replaced. A file [valid]
     * refuses is dropped; the new file takes the place of the old one in one step (rename), so a
     * reader never finds the place empty.
     */
    private func download(_ name: String, to target: URL, valid: ((URL) -> Bool)? = nil) -> Bool {
        guard let url = URL(string: "\(Self.base)/\(name)") else { return false }
        let done = DispatchSemaphore(value: 0)
        var ok = false
        let task = http.downloadTask(with: url) { tmp, response, error in
            defer { done.signal() }
            guard error == nil, let tmp, (response as? HTTPURLResponse)?.statusCode == 200 else {
                NSLog("Zenith data \(name): \(error?.localizedDescription ?? "HTTP \((response as? HTTPURLResponse)?.statusCode ?? 0)")")
                return
            }
            if let valid, !valid(tmp) {
                NSLog("Zenith data \(name): unreadable file dropped")
                return
            }
            // Same volume first (rename needs it), then over the old file.
            let staged = target.appendingPathExtension("part")
            let fm = FileManager.default
            try? fm.removeItem(at: staged)
            guard (try? fm.moveItem(at: tmp, to: staged)) != nil else { return }
            ok = rename(staged.path, target.path) == 0
            if !ok { try? fm.removeItem(at: staged) }
        }
        task.resume()
        done.wait()
        return ok
    }
}
