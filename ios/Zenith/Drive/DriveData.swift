import Foundation
import ZenithCore

/**
 * Offline data built by the CI and published on the GitHub "data" release, as on Android:
 * radars.json (whole France) and 0.5° road tiles with speed limits, downloaded around the car and
 * cached on the phone, so alerts keep working without network. Loading runs on its own queue; the
 * road network is read by the drive queue under a lock. The radar lists download, load and go to
 * the drive on a queue of their own, as Android does in parallel: neither ever waits for the other.
 */
final class DriveData {
    private static let base = "https://github.com/LightZirconite/zenith/releases/download/data"
    private static let day: TimeInterval = 24 * 3600
    private static let retry: TimeInterval = 60
    /** A manifest this old is read again before a whole tile is downloaded on its word. */
    private static let manifestAgain: TimeInterval = 3600
    /** Road tiles within this distance stay in memory (5 km are wanted around the car). */
    private static let keepM: Double = 12_000
    /** radars.json is rebuilt several times a day (new official cameras, Lufop). */
    private static let radarsMaxAge: TimeInterval = 4 * 3600
    /** Radars abroad grow slowly (what the Lufop quota leaves after France). */
    private static let abroadMaxAge: TimeInterval = 7 * 24 * 3600
    /** How often a fresh radars.json is looked at again during a drive. */
    private static let radarsCheck: TimeInterval = 600

    /** The tiles ahead are looked at again this often. */
    private static let aheadEvery: TimeInterval = 60

    private static let tileUseKey = "tile_use"

    private let queue = DispatchQueue(label: "zenith-data")
    /** The radar lists: downloaded, read and delivered there, never behind a road tile download. */
    private let fetch = DispatchQueue(label: "zenith-data-radars")
    /** Outdated tiles, and those ahead, fetched one at a time without holding the others back. */
    private let renewing = DispatchQueue(label: "zenith-data-renew", qos: .utility)
    private let lock = NSLock()
    /** The status, changed from both queues. */
    private let statusLock = NSLock()
    private let dir: URL
    private let tileDir: URL
    private let radarFile: URL
    /** Radars abroad (Lufop harvest outside France), fetched only once the car drives abroad. */
    private let abroadFile: URL
    private let manifestFile: URL
    private let http: URLSession

    // Data queue only.
    private var tiles: [String: [RoadSegment]] = [:]
    private var failedAt: [String: Date] = [:]
    private var lastWanted: [String] = []
    /** The latest position asked for. */
    private var here: (lat: Double, lon: Double)?
    private var availableTiles: [String: Int64?]?
    private var abroadAsked = false
    /** Old tiles are cleared once per drive. */
    private var tilesPurged = false
    /** Tiles read from their text, and the size of their file: their ready-to-read copy is to be written. */
    private var unpacked: [String: Int64] = [:]
    private var aheadAt = Date.distantPast

    // Radar queue only.
    private var onRadars: ((RadarData) -> Void)?
    private var france: RadarData?
    private var abroad: RadarData?

    // Under statusLock.
    private var status = DataStatus()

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
        try? FileManager.default.createDirectory(at: tileDir, withIntermediateDirectories: true)
        // Downloaded again whenever needed: no place taken in the iCloud backup.
        dir.leaveOutOfBackup()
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
        fetch.async { [self] in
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
                if let pack = downloadRadars("radars.json", to: radarFile, previous: france) {
                    publishRadars(pack)
                } else if !exists {
                    // With a cached list the drive goes on with it: nothing to warn about.
                    change { $0.radarError = "Données radars indisponibles" }
                }
                wait = Self.retry
            }
            fetch.asyncAfter(deadline: .now() + wait) { [weak self] in self?.refreshRadars() }
        }
    }

    /**
     * Makes sure the road tiles around the point are loaded; cheap to call on every fix. What the
     * phone already has comes first, whatever its age and the network: an outdated tile still knows
     * the road, and its fresh copy takes its place once it is there ([renew]). Those the car is
     * heading for ([headingDeg], nil unknown) are put on the phone in advance ([fetchAhead]).
     */
    func ensureTiles(lat: Double, lon: Double, headingDeg: Double? = nil) {
        queue.async { [self] in
            let names = Self.tileNames(lat: lat, lon: lon, marginM: 5_000)
            lastWanted = names
            here = (lat, lon)
            let name = Bridge.shared.tileFileName(i: Int32((lat * 2).rounded(.down)), j: Int32((lon * 2).rounded(.down)))
            checkAbroad(name)
            let now = Date()
            let missing = names.filter { tiles[$0] == nil && now.timeIntervalSince(failedAt[$0] ?? .distantPast) > Self.retry }
            if missing.isEmpty {
                let ready = settled(names)
                if currentStatus.roadsReady != ready { change { $0.roadsReady = ready } }
                if ready, let headingDeg { fetchAhead(lat: lat, lon: lon, headingDeg: headingDeg) }
                return
            }
            let opened = missing.filter(openCached)
            let absent = missing.filter { tiles[$0] == nil }
            change { $0.roadsReady = false; $0.loading = !absent.isEmpty }
            if !opened.isEmpty { publish() }
            if availableTiles == nil { loadManifest() }
            checkAbroad(name)
            var failed: String?
            for name in absent {
                if let availableTiles, availableTiles[name] == nil {
                    // Not published: no road of ours there (abroad, at sea).
                    tiles[name] = []
                } else if !(download(name, to: tileDir.appendingPathComponent(name)) && openCached(name)) {
                    failedAt[name] = Date()
                    failed = "Données tuile \(name) indisponibles"
                }
            }
            if !absent.isEmpty { publish() }
            // A tile that failed once and came back (network back) no longer shows an error.
            change { $0.loading = false; $0.tileError = failed }
            if !tilesPurged {
                tilesPurged = true
                purgeTiles()
            }
            // Once the roads are in the drive: the next opening of these tiles takes no time.
            for name in missing {
                if let bytes = unpacked.removeValue(forKey: name) { pack(name, bytes) }
            }
            opened.forEach(renew)
        }
    }

    /**
     * The tiles ahead (core RoadTiles.keysAhead) that are published and not on the phone, downloaded
     * one at a time and left there: opened when the car comes near, with or without network by then
     * (data queue).
     */
    private func fetchAhead(lat: Double, lon: Double, headingDeg: Double) {
        guard let availableTiles, abs(Date().timeIntervalSince(aheadAt)) >= Self.aheadEvery else { return }
        aheadAt = Date()
        let names = Self.names(Bridge.shared.tilesAhead(lat: lat, lon: lon, headingDeg: headingDeg)).filter {
            availableTiles[$0] != nil && !FileManager.default.fileExists(atPath: tileDir.appendingPathComponent($0).path)
        }
        guard !names.isEmpty else { return }
        renewing.async { [weak self] in
            for name in names {
                guard let self else { return }
                let file = tileDir.appendingPathComponent(name)
                if FileManager.default.fileExists(atPath: file.path) { continue }
                // No network: the next ones would fail too.
                guard download(name, to: file, aside: "ahead") else { return }
            }
        }
    }

    /** Names of the road tiles within [marginM] of the point. */
    private static func tileNames(lat: Double, lon: Double, marginM: Double) -> [String] {
        names(Bridge.shared.tilesAround(lat: lat, lon: lon, marginM: marginM))
    }

    /** [keys]: i0, j0, i1, j1… */
    private static func names(_ keys: [KotlinInt]) -> [String] {
        let flat = keys.map { Int32($0.intValue) }
        return stride(from: 0, to: flat.count - 1, by: 2).map { Bridge.shared.tileFileName(i: flat[$0], j: flat[$0 + 1]) }
    }

    /** The cached copy of a tile, into memory; false when there is none, or a damaged one (gone, fetched again). Data queue. */
    private func openCached(_ name: String) -> Bool {
        let file = tileDir.appendingPathComponent(name)
        guard FileManager.default.fileExists(atPath: file.path) else { return false }
        let from = ProcessInfo.processInfo.systemUptime
        let bytes = Self.size(of: file)
        let packed = Bridge.shared.tilePacked(path: packOf(name).path, sourceBytes: bytes)
        // Read as it inflates, never whole in memory (as on Android).
        guard let segments = packed ?? Bridge.shared.tileFile(path: file.path) else {
            try? FileManager.default.removeItem(at: file)
            return false
        }
        let took = Int((ProcessInfo.processInfo.systemUptime - from) * 1000)
        change { $0.readMs = took; $0.readPacked = packed != nil }
        if packed == nil { unpacked[name] = bytes }
        tiles[name] = segments
        failedAt[name] = nil
        touchTile(name)
        return true
    }

    /** The tile's ready-to-read copy (core TilePack), beside it. */
    private func packOf(_ tile: String) -> URL { tileDir.appendingPathComponent(Bridge.shared.packName(name: tile)) }

    /** Writes the ready-to-read copy of a tile in memory, read from a file of [bytes] (data queue). Not worth a failure: it is read as text next time. */
    private func pack(_ name: String, _ bytes: Int64) {
        guard let segments = tiles[name], !segments.isEmpty else { return }
        _ = Bridge.shared.packTile(segments: segments, path: packOf(name).path, sourceBytes: bytes)
    }

    private static func size(of file: URL) -> Int64 {
        ((try? FileManager.default.attributesOfItem(atPath: file.path)[.size] as? NSNumber) ?? nil)?.int64Value ?? -1
    }

    /**
     * The tiles in memory, to the drive (data queue). Only those within keepM stay: a whole ring of
     * neighbours around Paris filled Android's heap (out of memory). The margin over the 5 km wanted
     * spares reloads.
     */
    private func publish() {
        if let here {
            let keep = Set(lastWanted).union(Self.tileNames(lat: here.lat, lon: here.lon, marginM: Self.keepM))
            tiles = tiles.filter { keep.contains($0.key) }
        }
        let net = Bridge.shared.network(tiles: Array(tiles.values))
        lock.lock()
        _network = net
        lock.unlock()
        let ready = settled(lastWanted)
        let count = tiles.count
        change { $0.tilesLoaded = count; $0.roadsReady = ready }
        CrashGuard.shared.note(tiles: count)
    }

    /**
     * A tile loaded from the phone, rebuilt since (weekly): the new one is fetched beside it, one at a
     * time and never holding the other tiles back, and takes its place if it can be read.
     */
    private func renew(_ name: String) {
        let file = tileDir.appendingPathComponent(name)
        guard outdated(name, file, in: availableTiles) else { return }
        renewing.async { [weak self] in
            guard let self else { return }
            // The list of sizes may be a day old itself: a tile downloaded since would look outdated at every drive.
            if age(manifestFile) > Self.manifestAgain, download("manifest.json", to: manifestFile, valid: { Self.sizes($0) != nil }) {
                let sizes = Self.sizes(manifestFile)
                queue.async { self.availableTiles = sizes ?? self.availableTiles }
                guard outdated(name, file, in: sizes) else { return }
            }
            var read: [RoadSegment]?
            guard download(name, to: file, valid: { read = Bridge.shared.tileFile(path: $0.path); return read != nil }), let fresh = read else { return }
            queue.async {
                // The car may have left it behind meanwhile.
                guard self.tiles[name] != nil else { return }
                self.tiles[name] = fresh
                self.publish()
                self.pack(name, Self.size(of: file))
            }
        }
    }

    /** The tile on the phone is no longer the published one (core TileCache.outdated). */
    private func outdated(_ name: String, _ file: URL, in sizes: [String: Int64?]?) -> Bool {
        Bridge.shared.tileOutdated(bytes: Self.size(of: file), published: (sizes?[name] ?? nil) ?? -1, ageMs: Int64(min(age(file), 1e9) * 1000))
    }

    /** A cached tile is in use: its last use written, at most once a day (data queue). */
    private func touchTile(_ name: String) {
        var use = Self.tileUse()
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        guard Bridge.shared.tileTouch(lastUsedMs: use[name] ?? -1, nowMs: now) else { return }
        use[name] = now
        UserDefaults.standard.set(use, forKey: Self.tileUseKey)
    }

    /**
     * Tiles not used for 90 days leave the phone, never one around the car or in memory (data
     * queue). Their last use is kept apart: the file's date says when it was downloaded.
     */
    private func purgeTiles() {
        let files = (try? FileManager.default.contentsOfDirectory(at: tileDir, includingPropertiesForKeys: nil)) ?? []
        let cached = files.map(\.lastPathComponent).filter { $0.hasSuffix(".json.gz") }
        let use = Self.tileUse()
        let names = Array(use.keys)
        guard let plan = Bridge.shared.tileCachePlan(
            cached: cached,
            recordNames: names,
            recordMs: names.map { KotlinLong(value: use[$0] ?? -1) },
            nowMs: Int64(Date().timeIntervalSince1970 * 1000),
            wanted: Array(Set(lastWanted).union(tiles.keys))
        ) else { return }
        for name in plan.stale { try? FileManager.default.removeItem(at: tileDir.appendingPathComponent(name)) }
        // A ready-to-read copy goes with its tile.
        let left = Set(cached).subtracting(plan.stale).map { Bridge.shared.packName(name: $0) }
        for file in files where file.lastPathComponent.hasSuffix(Bridge.shared.packSuffix()) && !left.contains(file.lastPathComponent) {
            try? FileManager.default.removeItem(at: file)
        }
        let kept = plan.lastUsed.mapValues { $0.int64Value }
        if kept != use { UserDefaults.standard.set(kept, forKey: Self.tileUseKey) }
    }

    /** Last use of each cached tile (epoch ms). */
    private static func tileUse() -> [String: Int64] {
        (UserDefaults.standard.dictionary(forKey: tileUseKey) ?? [:]).compactMapValues { ($0 as? NSNumber)?.int64Value }
    }

    /** Each tile is loaded, or failed and waits for its retry (offline): nothing more to wait for. */
    private func settled(_ names: [String]) -> Bool {
        names.allSatisfy { tiles[$0] != nil || failedAt[$0] != nil }
    }

    /** The published tiles and their sizes (data queue). */
    private func loadManifest() {
        if !FileManager.default.fileExists(atPath: manifestFile.path) || age(manifestFile) > Self.day {
            // Without it every tile is simply tried: a failing tile says so itself.
            _ = download("manifest.json", to: manifestFile) { Self.sizes($0) != nil }
        }
        availableTiles = Self.sizes(manifestFile) ?? availableTiles
    }

    private static func sizes(_ manifest: URL) -> [String: Int64?]? {
        guard let data = try? Data(contentsOf: manifest),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let list = json["tiles"] as? [String: Any] else { return nil }
        return list.mapValues { ($0 as? NSNumber)?.int64Value }
    }

    /** The cached radars.json to the drive (radar queue). */
    private func publishRadars() {
        // A file iOS does not let us read now (locked phone just after a restart) stays.
        guard let raw = try? Data(contentsOf: radarFile) else {
            change { $0.radarError = "Données radars indisponibles" }
            return
        }
        guard let text = String(data: raw, encoding: .utf8), let pack = Bridge.shared.radarData(text: text, previous: nil) else {
            // A damaged cached list would look fresh for up to 4 h: gone, it is fetched again at once.
            try? FileManager.default.removeItem(at: radarFile)
            change { $0.radarError = "Données radars indisponibles" }
            return
        }
        publishRadars(pack)
    }

    private func publishRadars(_ pack: RadarData) {
        // How old the radars are, not when the file came: a broken data chain shows an orange dot.
        let generated = Bridge.shared.radarsGeneratedMs(data: pack)
        let modified = (try? FileManager.default.attributesOfItem(atPath: radarFile.path)[.modificationDate] as? Date) ?? nil
        let updated = generated >= 0 ? Date(timeIntervalSince1970: Double(generated) / 1000) : modified
        france = pack
        change {
            $0.radarsUpdated = updated
            $0.radarError = nil
        }
        deliver()
    }

    /** France's radars, with those abroad once loaded, to the drive (radar queue). */
    private func deliver() {
        let pack: RadarData
        if let home = france {
            pack = abroad.map { Bridge.shared.withAbroad(home: home, abroad: $0) } ?? home
        } else if let away = abroad {
            pack = away
        } else { return }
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
            // Roaming can be slow. Give the drive the last valid list before asking for a new one.
            if abroad == nil, let text = try? String(contentsOf: abroadFile, encoding: .utf8),
               let cached = Bridge.shared.radarData(text: text, previous: nil) {
                abroad = cached
                deliver()
            }
            guard abroad == nil || age(abroadFile) > Self.abroadMaxAge else { return }
            guard let pack = downloadRadars("radars_abroad.json", to: abroadFile, previous: abroad) else {
                let retry = abroad == nil ? Self.retry : Self.radarsCheck
                fetch.asyncAfter(deadline: .now() + retry) { [weak self] in self?.fetchAbroad() }
                return
            }
            abroad = pack
            deliver()
        }
    }

    private var currentStatus: DataStatus {
        statusLock.lock()
        defer { statusLock.unlock() }
        return status
    }

    private func change(_ edit: (inout DataStatus) -> Void) {
        statusLock.lock()
        defer { statusLock.unlock() }
        edit(&status)
        let s = status
        // Sent under the lock: the main thread gets the changes of both queues in order.
        DispatchQueue.main.async { [weak self] in self?.onStatus?(s) }
    }

    private func age(_ url: URL) -> TimeInterval {
        let modified = (try? FileManager.default.attributesOfItem(atPath: url.path)[.modificationDate] as? Date) ?? .distantPast
        return Date().timeIntervalSince(modified)
    }

    /**
     * A radar list, from its compressed copy (four times smaller), else from the plain file, which the
     * data release always has. Kept plain on the phone.
     */
    private func downloadRadars(_ name: String, to target: URL, previous: RadarData?) -> RadarData? {
        var pack: RadarData?
        let valid: (URL) -> Bool = { file in
            guard let text = try? String(contentsOf: file, encoding: .utf8) else { return false }
            pack = Bridge.shared.radarData(text: text, previous: previous)
            return pack != nil
        }
        let answer = ask("\(name).gz", to: target, unzip: true, valid: valid)
        let replaced = answer == .absent ? download(name, to: target, valid: valid) : answer == .done
        return replaced ? pack : nil
    }

    private func download(_ name: String, to target: URL, aside: String = "part", valid: ((URL) -> Bool)? = nil) -> Bool {
        ask(name, to: target, aside: aside, valid: valid) == .done
    }

    /** [absent]: GitHub answered, without the file. */
    private enum Answer { case done, absent, failed }

    /**
     * Blocking download (data, radar or renewing queue); [done] when [target] was replaced. A file
     * [valid] refuses is dropped; the new file takes the place of the old one in one step (rename), so a
     * reader never finds the place empty. [aside]: the end of its name until then.
     */
    private func ask(_ name: String, to target: URL, unzip: Bool = false, aside: String = "part", valid: ((URL) -> Bool)? = nil) -> Answer {
        guard let url = URL(string: "\(Self.base)/\(name)") else { return .failed }
        let done = DispatchSemaphore(value: 0)
        var answer = Answer.failed
        let task = http.downloadTask(with: url) { tmp, response, error in
            defer { done.signal() }
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            guard error == nil, let tmp, status == 200 else {
                if error == nil && status == 404 { answer = .absent }
                NSLog("Zenith data \(name): \(error?.localizedDescription ?? "HTTP \(status)")")
                return
            }
            // Same volume first (rename needs it), then over the old file.
            let staged = target.appendingPathExtension(aside)
            let fm = FileManager.default
            try? fm.removeItem(at: staged)
            let moved = unzip ? Bridge.shared.unzip(source: tmp.path, target: staged.path) : (try? fm.moveItem(at: tmp, to: staged)) != nil
            guard moved else {
                NSLog("Zenith data \(name): not written")
                return
            }
            if let valid, !valid(staged) {
                NSLog("Zenith data \(name): unreadable file dropped")
            } else if rename(staged.path, target.path) == 0 {
                answer = .done
            }
            if answer != .done { try? fm.removeItem(at: staged) }
        }
        task.resume()
        done.wait()
        return answer
    }
}

extension URL {
    /** This folder (or file) stays out of the iCloud and computer backups. */
    func leaveOutOfBackup() {
        var url = self
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }
}
