package zenith.app

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import zenith.core.LatLon
import zenith.core.RadarData
import zenith.core.RadarPack
import zenith.core.RoadNetwork
import zenith.core.RoadSegment
import zenith.core.RoadTiles
import zenith.core.TileCache
import zenith.core.TileStamp
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/** What the data layer has loaded, for the UI. */
data class DataStatus(
    val radarCount: Int = 0,
    /** When the CI built the radar list (the file's date if the list does not say): how old the radars are. */
    val radarsUpdatedMs: Long? = null,
    val tilesLoaded: Int = 0,
    val loading: Boolean = false,
    /** The road tiles around the car's latest position are in (or known unavailable): the take-off may land. */
    val roadsReady: Boolean = false,
    /** Radar list unavailable (no cache and no network). */
    val radarError: String? = null,
    /** Road tiles around the car unavailable; cleared once they load. */
    val tileError: String? = null,
) {
    val error: String? get() = tileError ?: radarError
}

/**
 * Offline data built weekly by the "data" workflow and published on the GitHub "data" release:
 * radars.json (whole France) and 0.5° road tiles with speed limits, downloaded around the car
 * and cached on the phone, so alerts keep working without network.
 */
class DriveData(context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "data").apply { mkdirs() }
    private val tileDir = File(dir, "tiles").apply { mkdirs() }
    private val radarFile = File(dir, "radars.json")
    /** Radars abroad (Lufop harvest outside France), fetched only once the car drives abroad. */
    private val abroadFile = File(dir, "radars_abroad.json")
    private val manifestFile = File(dir, "manifest.json")
    /** Last use of each cached tile (TileCache): the file's date says when it was downloaded. */
    private val tileUse = context.getSharedPreferences("tile_use", Context.MODE_PRIVATE)
    /** Old tiles are cleared once per drive. */
    private var tilesPurged = false
    private val tiles = ConcurrentHashMap<RoadTiles.Key, List<RoadSegment>>()
    private val pending = ConcurrentHashMap.newKeySet<RoadTiles.Key>()
    private val failedAtMs = ConcurrentHashMap<RoadTiles.Key, Long>()
    /** The tiles around the latest position asked for. */
    @Volatile
    private var lastWanted: Collection<RoadTiles.Key> = emptyList()
    /** The latest position asked for. */
    @Volatile
    private var here: LatLon? = null
    private val mutex = Mutex()
    /** One tile renewed at a time, without the tile lock while it downloads. */
    private val renewing = Mutex()
    /** The published tiles (manifest); null when it could not be read. */
    @Volatile
    private var availableTiles: Map<String, TileStamp>? = null

    @Volatile
    var network: RoadNetwork? = null
        private set

    /** Where the radars go: France's list, plus the radars abroad once the car is there. */
    @Volatile
    private var onRadars: ((RadarData) -> Unit)? = null
    @Volatile
    private var france: RadarData? = null
    @Volatile
    private var abroad: RadarData? = null
    @Volatile
    private var abroadAsked = false

    private val _status = MutableStateFlow(DataStatus())
    val status: StateFlow<DataStatus> = _status

    /**
     * Loads cached radars and zones now, and keeps them fresh for the whole drive: fetched from
     * GitHub when older than [RADARS_MAX_AGE_MS], tried again every [RETRY_MS] while that fails (a
     * drive that starts without network, in a car park or before the head unit is online, gets its
     * radars as soon as the network is there).
     */
    fun loadRadars(onLoaded: (RadarData) -> Unit) = scope.launch(Dispatchers.IO) {
        onRadars = onLoaded
        if (radarFile.exists()) publishRadars()
        while (true) {
            if (radarFile.exists() && age(radarFile) <= RADARS_MAX_AGE_MS) {
                delay(RADARS_CHECK_MS)
                continue
            }
            runCatching { download("radars.json", radarFile) { RadarPack.parseAll(it.readText()) } }
                .onSuccess { publishRadars() }
                // With a cached list the drive goes on with it: nothing to warn about.
                .onFailure { if (radarFile.exists()) Log.w("Zenith", "data radars refresh", it) else fail("radars", it) }
            delay(RETRY_MS)
        }
    }

    /**
     * Makes sure the road tiles around [p] are loaded; cheap to call on every fix. What the phone
     * already has comes first, whatever its age and the network: an outdated tile still knows the
     * road, and its fresh copy takes its place once it is there ([renew]).
     */
    fun ensureTiles(p: LatLon) {
        val wanted = RoadTiles.keysAround(p, 5_000.0)
        lastWanted = wanted
        here = p
        checkAbroad(RoadTiles.keyOf(p))
        val now = System.currentTimeMillis()
        val missing = wanted.filter { !tiles.containsKey(it) && it !in pending && now - (failedAtMs[it] ?: 0L) > RETRY_MS }
        if (missing.isEmpty()) {
            val ready = settled(wanted)
            if (_status.value.roadsReady != ready) _status.update { it.copy(roadsReady = ready) }
            return
        }
        _status.update { it.copy(roadsReady = false) }
        pending += missing
        scope.launch(Dispatchers.IO) {
            val opened = mutex.withLock {
                val opened = missing.filter(::openCached)
                val absent = missing - opened.toSet()
                _status.update { it.copy(loading = absent.isNotEmpty()) }
                if (opened.isNotEmpty()) publish()
                if (availableTiles == null) loadManifest()
                checkAbroad(RoadTiles.keyOf(p))
                var failed: String? = null
                for (key in absent) {
                    val available = availableTiles
                    val there = (available != null && key.fileName !in available) || runCatching { download(key.fileName, File(tileDir, key.fileName)) }
                        .onFailure { Log.w("Zenith", "data tile ${key.fileName}", it) }.isSuccess && openCached(key)
                    if (!there) {
                        failedAtMs[key] = System.currentTimeMillis()
                        failed = "Données tuile ${key.fileName} indisponibles"
                    } else if (!tiles.containsKey(key)) {
                        // Not published: no road of ours there (abroad, at sea).
                        tiles[key] = emptyList()
                    }
                    pending -= key
                }
                if (absent.isNotEmpty()) publish()
                // A tile that failed once and came back (network back) no longer shows an error.
                _status.update { it.copy(loading = false, tileError = failed) }
                if (!tilesPurged) {
                    tilesPurged = true
                    runCatching { purgeTiles() }.onFailure { Log.w("Zenith", "data tile purge", it) }
                }
                opened
            }
            opened.forEach { renew(it) }
        }
    }

    /** The cached copy of a tile, into memory; false when there is none, or a damaged one (gone, fetched again). Tile lock held. */
    private fun openCached(key: RoadTiles.Key): Boolean {
        val file = File(tileDir, key.fileName)
        if (!file.exists()) return false
        val segments = runCatching { read(file) }.onFailure {
            Log.w("Zenith", "data tile ${key.fileName}", it)
            file.delete()
        }.getOrNull() ?: return false
        tiles[key] = segments
        pending -= key
        touchTile(key.fileName)
        return true
    }

    private fun read(file: File): List<RoadSegment> =
        GZIPInputStream(file.inputStream()).bufferedReader().use { r -> RoadTiles.parse { r.read(it) } }

    /**
     * The tiles in memory, to the drive. Only those within [KEEP_M] stay: a whole ring of neighbours
     * around Paris took the 256 MB heap (out of memory). The margin over the 5 km wanted spares
     * reloads. Tile lock held.
     */
    private fun publish() {
        here?.let { tiles.keys.retainAll(RoadTiles.keysAround(it, KEEP_M) + lastWanted) }
        network = RoadNetwork(tiles.values.flatten().distinctBy { it.id })
        _status.update { it.copy(tilesLoaded = tiles.size, roadsReady = settled(lastWanted)) }
    }

    /**
     * A tile loaded from the phone, rebuilt since (weekly): the new one is fetched beside it, one at
     * a time and never holding the other tiles back, and takes its place if it can be read.
     */
    private suspend fun renew(key: RoadTiles.Key) = renewing.withLock {
        val file = File(tileDir, key.fileName)
        if (!outdated(file)) return@withLock
        // The manifest may be a day old itself: a tile downloaded since would look outdated at every drive.
        if (age(manifestFile) > MANIFEST_AGAIN_MS) {
            loadManifest(again = true)
            if (!outdated(file)) return@withLock
        }
        var fresh: List<RoadSegment>? = null
        runCatching { download(key.fileName, file) { tile -> read(tile).also { fresh = it } } }.onFailure { Log.w("Zenith", "data tile refresh", it) }.onSuccess {
            mutex.withLock {
                // The car may have left it behind meanwhile.
                val segments = fresh
                if (segments != null && tiles.containsKey(key)) {
                    tiles[key] = segments
                    publish()
                }
            }
        }
    }

    /** The tile on the phone is no longer the published one, or cannot be read. */
    private fun outdated(file: File): Boolean = runCatching {
        val mine = RandomAccessFile(file, "r").use { f ->
            val tail = ByteArray(TileStamp.TAIL_BYTES)
            f.seek(f.length() - tail.size)
            f.readFully(tail)
            TileStamp.of(f.length(), tail)
        }
        TileCache.outdated(mine, availableTiles?.get(file.name), age(file))
    }.getOrDefault(true)

    /** A cached tile is in use: its last use written, at most once a day. */
    private fun touchTile(name: String) {
        val now = System.currentTimeMillis()
        val last = runCatching { tileUse.getLong(name, -1L) }.getOrDefault(-1L).takeIf { it >= 0 }
        if (TileCache.touch(last, now)) tileUse.edit().putLong(name, now).apply()
    }

    /**
     * Tiles not used for 90 days leave the phone (a head unit has little storage), never one around
     * the car or in memory. Tile lock held.
     */
    private fun purgeTiles() {
        val files = tileDir.listFiles { f -> f.name.endsWith(".json.gz") } ?: return
        val record = tileUse.all.mapNotNull { (name, ms) -> (ms as? Long)?.let { name to it } }.toMap()
        val wanted = (lastWanted + tiles.keys).mapTo(HashSet()) { it.fileName }
        val plan = TileCache.plan(files.map { it.name }, record, System.currentTimeMillis(), wanted)
        plan.stale.forEach { File(tileDir, it).delete() }
        if (plan.lastUsed == record) return
        val edit = tileUse.edit().clear()
        plan.lastUsed.forEach { (name, ms) -> edit.putLong(name, ms) }
        edit.apply()
    }

    /** Each tile is loaded, or failed and waits for its retry (offline): nothing more to wait for. */
    private fun settled(keys: Collection<RoadTiles.Key>) = keys.all { (tiles.containsKey(it) || failedAtMs.containsKey(it)) && it !in pending }

    /** The published tiles; [again]: asked now, even if the copy here is of today. */
    private fun loadManifest(again: Boolean = false) {
        if (again || !manifestFile.exists() || age(manifestFile) > DAY_MS) {
            // Without it every tile is simply tried: a failing tile says so itself.
            runCatching { download("manifest.json", manifestFile, ::published) }.onFailure { Log.w("Zenith", "data manifest", it) }
        }
        runCatching { published(manifestFile) }.onSuccess { availableTiles = it }
    }

    private fun published(manifest: File): Map<String, TileStamp> = TileStamp.published(manifest.readText())

    private fun publishRadars() {
        val pack = runCatching { RadarPack.parseAll(radarFile.readText()) }.onFailure {
            fail("radars", it)
            // A damaged cached list would look fresh for up to 4 h: gone, it is fetched again at once.
            radarFile.delete()
        }.getOrNull() ?: return
        france = pack
        // How old the radars are, not when the file came: a broken data chain shows an orange dot.
        _status.update { it.copy(radarsUpdatedMs = pack.generatedMs ?: radarFile.lastModified(), radarError = null) }
        deliver()
    }

    /** France's radars, with those abroad once loaded, to the drive. */
    private fun deliver() {
        val home = france ?: return
        val away = abroad
        val pack = if (away == null) home else RadarData(home.radars + away.radars, home.zones, home.generatedMs)
        _status.update { it.copy(radarCount = pack.radars.size) }
        onRadars?.invoke(pack)
    }

    /**
     * The car outside France (its tile is not among France's road tiles, manifest read): the radars
     * abroad are fetched once per drive, refreshed after a week, the cached copy used offline.
     */
    private fun checkAbroad(here: RoadTiles.Key) {
        val available = availableTiles ?: return
        if (abroadAsked || here.fileName in available) return
        abroadAsked = true
        scope.launch(Dispatchers.IO) {
            // Tried until it is there (roaming data slow to come up after the border).
            while (true) {
                if (!abroadFile.exists() || age(abroadFile) > ABROAD_MAX_AGE_MS) {
                    runCatching { download("radars_abroad.json", abroadFile) { RadarPack.parseAll(it.readText()) } }
                        .onFailure { Log.w("Zenith", "data radars abroad", it) }
                }
                if (abroadFile.exists()) break
                delay(RETRY_MS)
            }
            abroad = runCatching { RadarPack.parseAll(abroadFile.readText()) }.onFailure { Log.w("Zenith", "data radars abroad", it) }.getOrNull()
            deliver()
        }
    }

    private fun fail(what: String, e: Throwable) {
        Log.w("Zenith", "data $what", e)
        _status.update { it.copy(radarError = "Données $what indisponibles") }
    }

    private fun age(f: File) = System.currentTimeMillis() - f.lastModified()

    /** [valid] reads the downloaded file and throws on a bad one: the cached copy is then kept. */
    private fun download(name: String, target: File, valid: (File) -> Any = {}) {
        val tmp = File(target.parentFile, target.name + ".part")
        val conn = URL("$BASE/$name").openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode} pour $name" }
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            valid(tmp)
            check(tmp.renameTo(target)) { "renommage de $name" }
        } finally {
            conn.disconnect()
            tmp.delete()
        }
    }

    private companion object {
        const val BASE = "https://github.com/LightZirconite/zenith/releases/download/data"
        const val DAY_MS = 24 * 3_600_000L
        const val RETRY_MS = 60_000L
        /** A manifest this old is read again before a whole tile is downloaded on its word. */
        const val MANIFEST_AGAIN_MS = 3_600_000L
        /** How often a fresh radars.json is looked at again during a drive. */
        const val RADARS_CHECK_MS = 10 * 60_000L
        /** Road tiles within this distance stay in memory (5 km are wanted around the car). */
        const val KEEP_M = 12_000.0
        /** radars.json is rebuilt six times a day (new official cameras, Lufop). */
        const val RADARS_MAX_AGE_MS = 4 * 3_600_000L
        /** Radars abroad grow slowly (what the quota leaves after France). */
        const val ABROAD_MAX_AGE_MS = 7 * DAY_MS
    }
}
