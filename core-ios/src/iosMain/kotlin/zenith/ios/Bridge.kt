package zenith.ios

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ShortVar
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import zenith.core.AlertTone
import zenith.core.AnnouncePrefs
import zenith.core.AutoStartPause
import zenith.core.BBox
import zenith.core.Buzz
import zenith.core.BuzzPattern
import zenith.core.BuzzStrength
import zenith.core.CanvasAnswer
import zenith.core.CanvasSearch
import zenith.core.CanvasService
import zenith.core.Cockpit
import zenith.core.Compass
import zenith.core.ContainerLink
import zenith.core.DangerBeeps
import zenith.core.Daylight
import zenith.core.HazardWatch
import zenith.core.ThemeClock
import zenith.core.DemoDrive
import zenith.core.DemoScenario
import zenith.core.DriveConfirm
import zenith.core.DriveFigures
import zenith.core.DriveMeter
import zenith.core.DriveVolume
import zenith.core.DriverProfile
import zenith.core.DrivingSession
import zenith.core.FlightAudio
import zenith.core.FluidFacts
import zenith.core.FluidMemory
import zenith.core.FluidReport
import zenith.core.Fluidity
import zenith.core.FrameWatch
import zenith.core.Gauge
import zenith.core.Glide
import zenith.core.GpsFix
import zenith.core.GpsLoss
import zenith.core.GpsLossVoice
import zenith.core.Gpx
import zenith.core.HomeLayout
import zenith.core.HttpAnswer
import zenith.core.Island
import zenith.core.LatLon
import zenith.core.Loudness
import zenith.core.MapRelief
import zenith.core.MapSight
import zenith.core.Moves
import zenith.core.ParkDetector
import zenith.core.PlayerChoice
import zenith.core.PlayerSession
import zenith.core.Puck
import zenith.core.RadarData
import zenith.core.RadarIndex
import zenith.core.RadarNotice
import zenith.core.RadarPack
import zenith.core.RainDetector
import zenith.core.ReleaseNotes
import zenith.core.RideWatch
import zenith.core.RoadNetwork
import zenith.core.RoadSegment
import zenith.core.RoadSketch
import zenith.core.RoadTiles
import zenith.core.RoadWeight
import zenith.core.ScreenRest
import zenith.core.SimpleCamera
import zenith.core.Sky
import zenith.core.SkyKind
import zenith.core.SkyLook
import zenith.core.SmartSound
import zenith.core.Speech
import zenith.core.SoundNote
import zenith.core.SpeedRules
import zenith.core.SpeedStabilizer
import zenith.core.SpotifyDuck
import zenith.core.SpotifyTrack
import zenith.core.StillPicture
import zenith.core.Strain
import zenith.core.StrainWatch
import zenith.core.TileCache
import zenith.core.TilePack
import zenith.core.TripStats
import zenith.core.DrivePause
import zenith.core.UpdateReminder
import zenith.core.UpdateStep
import zenith.core.VehicleExit
import zenith.core.VoiceTone
import zenith.core.Weather
import kotlin.math.roundToInt

/**
 * Entry points for the Swift app. A Kotlin exception reaching Swift aborts the app, so every call
 * that may throw (a downloaded file, a drive step) is caught here: a drive never stops on an error,
 * as on Android. Missing numbers are -1 both ways (see Views.kt).
 */
object Bridge {
    // ---- Drive ----

    /** What the driver chose to hear (Réglages); read when a snapshot is made, set from the main thread. */
    @kotlin.concurrent.Volatile
    private var prefs = AnnouncePrefs()

    /** Radars are always announced; each of these can be turned off (see AnnouncePrefs). */
    fun setAnnounce(speeding: Boolean, passResult: Boolean, zones: Boolean, hazards: Boolean, patrols: Boolean, brake: Boolean) {
        prefs = AnnouncePrefs(speeding, passResult, zones, hazards, patrols, brake)
    }

    /** A CoreLocation fix: a negative accuracy, speed or course means unknown. */
    fun fix(timeMs: Long, lat: Double, lon: Double, accuracyM: Double, speedMps: Double, courseDeg: Double): GpsFix =
        GpsFix(timeMs, LatLon(lat, lon), accuracyM.takeIf { it >= 0 }, speedMps.takeIf { it >= 0 }, courseDeg.takeIf { it >= 0 })

    /** The same fix at another time (the demo replays its fixes on the wall clock). */
    fun retime(fix: GpsFix, timeMs: Long): GpsFix = GpsFix(timeMs, fix.position, fix.accuracyM, fix.speedMps, fix.bearingDeg)

    fun fixTimeMs(fix: GpsFix): Long = fix.timeMs

    /** A live drive on the road network the app keeps loading around the car. */
    fun liveSession(network: () -> RoadNetwork?): DrivingSession = DrivingSession(network, emptyList())

    fun process(session: DrivingSession, fix: GpsFix): CoreSnapshot? =
        runCatching { session.process(fix)?.let { CoreSnapshot.of(it, prefs) } }.getOrNull()

    /** GPS lost (tunnel): the car moves on along the road; nil when there is nothing to follow. */
    fun coast(session: DrivingSession, nowMs: Long): CoreSnapshot? =
        runCatching { session.coast(nowMs)?.let { CoreSnapshot.of(it, prefs) } }.getOrNull()

    /** « Ignorer »: nothing more of the radar [id] for this drive; the last snapshot without it, nil when it is no longer followed. */
    fun ignoreRadar(session: DrivingSession, id: String): CoreSnapshot? =
        runCatching { session.ignore(id)?.let { CoreSnapshot.of(it, prefs) } }.getOrNull()

    /** « Annuler », just after [ignoreRadar]; nil when it is no longer offered. */
    fun restoreIgnored(session: DrivingSession): CoreSnapshot? =
        runCatching { session.restoreIgnored()?.let { CoreSnapshot.of(it, prefs) } }.getOrNull()

    /**
     * [earlySpeeding]: too fast from 3 km/h over the limit, instead of from the radar's flash speed.
     * [possibleRadars]: also the places where a movable radar may stand.
     */
    fun setProfile(session: DrivingSession, probationary: Boolean, raining: Boolean, earlySpeeding: Boolean, possibleRadars: Boolean) {
        session.profile = DriverProfile(probationary, raining, earlySpeeding, possibleRadars)
    }

    // ---- Driving-test practice ----

    /** Vibrations instead of words, "too fast" from 3 km/h over (see DrivingSession.practice). */
    fun setPractice(session: DrivingSession, on: Boolean) {
        session.practice = on
    }

    private fun buzzOf(pulses: Int): Buzz = Buzz.entries.firstOrNull { it.pulses == pulses } ?: Buzz.INFO

    private fun strengthOf(strength: Int): BuzzStrength = BuzzStrength.entries.getOrElse(strength) { BuzzStrength.LIGHT }

    /** Start of each pulse of the vibration with [pulses] pulses (ms); [system]: the iPhone's own vibration (background). */
    fun buzzStarts(pulses: Int, strength: Int, system: Boolean): List<Long> = BuzzPattern.startsMs(buzzOf(pulses), strengthOf(strength), system)

    fun buzzPulseMs(strength: Int): Long = BuzzPattern.pulseMs(strengthOf(strength))

    /** Core Haptics intensity, 0 to 1. */
    fun buzzIntensity(strength: Int): Double = BuzzPattern.intensity(strengthOf(strength))

    /** The strengths offered (Légère, Moyenne, Forte), in their order. */
    fun buzzStrengths(): List<String> = BuzzStrength.entries.map { it.label }

    /** Each vibration's name ("Deux vibrations"), by number of pulses (1, 2, 3). */
    fun buzzTitles(): List<String> = Buzz.entries.map { it.title }

    /** What each vibration means, by number of pulses (1, 2, 3). */
    fun buzzMeanings(): List<String> = Buzz.entries.map { it.meaning }

    fun setRadars(session: DrivingSession, data: RadarData) {
        runCatching {
            session.setRadars(data.radars)
            session.setZones(data.zones)
        }
    }

    fun speedStabilizer() = SpeedStabilizer()

    fun pipelineDue(timeMs: Long, lastMs: Long) = SpeedStabilizer.pipelineDue(timeMs, lastMs)

    /** Speed for the big number from one fix, before the road horizon; -1 when not shown. */
    fun liveSpeed(stabilizer: SpeedStabilizer, fix: GpsFix, filteredMps: Double): Int =
        runCatching { stabilizer.update(fix, filteredMps) }.getOrNull() ?: -1

    // ---- Data ----

    fun radarData(text: String, previous: RadarData?): RadarData? = runCatching { RadarPack.forUse(text, previous) }.getOrNull()

    /** France's radars and zones with the radars abroad (radars_abroad.json, no zones). */
    fun withAbroad(home: RadarData, abroad: RadarData): RadarData =
        home.withAbroad(abroad)

    fun radarCount(data: RadarData): Int = data.radars.size

    /** When the pipeline built this list (epoch ms); -1 when the file does not say. */
    fun radarsGeneratedMs(data: RadarData): Long = data.generatedMs ?: -1

    fun radarIndex(data: RadarData): RadarIndex = RadarIndex(data.radars)

    /** Radars within [radiusM] of the car, for the map. */
    fun nearbyRadars(index: RadarIndex, lat: Double, lon: Double, radiusM: Double, nowMs: Long): List<CoreRadar> =
        runCatching { index.currentNear(LatLon(lat, lon), radiusM, nowMs).map(CoreRadar::of) }.getOrDefault(emptyList())

    /** Control itineraries whose box meets the [marginM] box around the car, for the map. */
    fun nearbyZones(data: RadarData, lat: Double, lon: Double, marginM: Double): List<CoreZone> = runCatching {
        val around = BBox.around(LatLon(lat, lon), marginM)
        data.zones.filter { z ->
            val b = BBox.of(z.points)
            b.minLat <= around.maxLat && b.maxLat >= around.minLat && b.minLon <= around.maxLon && b.maxLon >= around.minLon
        }.map { CoreZone.of(it) }
    }.getOrDefault(emptyList())

    /** Roads within [radiusM] of the car (grid index of the network), for the small window's map. */
    fun roadsNear(network: RoadNetwork?, lat: Double, lon: Double, radiusM: Double): List<CoreRoad> = runCatching {
        network?.candidates(LatLon(lat, lon), radiusM).orEmpty().distinctBy { it.segment.id }.map { c ->
            val keep = c.distanceM <= RoadSketch.ESSENTIAL_MINOR_M || RoadWeight.of(c.segment.roadClass) != RoadWeight.MINOR
            CoreRoad(c.segment.points.flatMap { listOf(it.lat, it.lon) }, c.segment.roadClass, keep)
        }
    }.getOrDefault(emptyList())

    /** Roads around the car that the radar cars keep driving at [nowMs] (RoadNetwork.patrolled), for the maps. */
    fun patrolRoads(network: RoadNetwork?, lat: Double, lon: Double, radiusM: Double, nowMs: Long): List<CoreRoad> = runCatching {
        network?.patrolled(LatLon(lat, lon), radiusM, nowMs).orEmpty().map { s ->
            CoreRoad(s.points.flatMap { listOf(it.lat, it.lon) }, s.roadClass)
        }
    }.getOrDefault(emptyList())

    /** A cached road tile (gzip), read as it inflates; nil when missing or damaged. */
    fun tileFile(path: String): List<RoadSegment>? = runCatching {
        val source = GzipSource(path)
        try {
            RoadTiles.parse(source)
        } finally {
            source.close()
        }
    }.getOrNull()

    /** The ready-to-read copy of a tile ([TilePack]), whose own file has [sourceBytes]; nil when it is not that very tile's. */
    fun tilePacked(path: String, sourceBytes: Long): List<RoadSegment>? =
        runCatching { WholeFile.read(path)?.let { TilePack.decode(it, sourceBytes) } }.getOrNull()

    /** Writes that copy of [segments], just read from a file of [sourceBytes]; false: the tile is read as text again next time. */
    fun packTile(segments: List<RoadSegment>, path: String, sourceBytes: Long): Boolean =
        runCatching { TilePack.encode(segments, sourceBytes)?.let { WholeFile.write(path, it) } == true }.getOrDefault(false)

    /** The name of the ready-to-read copy of the tile [name]. */
    fun packName(name: String): String = TilePack.fileName(name)

    fun packSuffix(): String = TilePack.SUFFIX

    /** The gzip file [source] written plain to [target]; false when it is damaged. */
    fun unzip(source: String, target: String): Boolean = runCatching { WholeFile.unzip(source, target) }.getOrDefault(false)

    fun network(tiles: List<List<RoadSegment>>): RoadNetwork = RoadNetwork(tiles.flatten().distinctBy { it.id })

    /** Road tiles around a point: [i0, j0, i1, j1, …]. */
    fun tilesAround(lat: Double, lon: Double, marginM: Double): List<Int> =
        RoadTiles.keysAround(LatLon(lat, lon), marginM).flatMap { listOf(it.i, it.j) }

    /** Road tiles the car is heading for ([RoadTiles.keysAhead]): [i0, j0, i1, j1, …]. */
    fun tilesAhead(lat: Double, lon: Double, headingDeg: Double): List<Int> =
        RoadTiles.keysAhead(LatLon(lat, lon), headingDeg).flatMap { listOf(it.i, it.j) }

    fun tileFileName(i: Int, j: Int): String = RoadTiles.Key(i, j).fileName

    /**
     * Cached tiles to delete and the last-use record to keep (see TileCache); the record comes as
     * [recordNames] and [recordMs], one time per name. Nil on an error: nothing is deleted.
     */
    fun tileCachePlan(cached: List<String>, recordNames: List<String>, recordMs: List<Long>, nowMs: Long, wanted: List<String>): TileCache.Plan? =
        runCatching { TileCache.plan(cached, recordNames.zip(recordMs).toMap(), nowMs, wanted.toSet()) }.getOrNull()

    /** A tile is used now: true when its last use must be written ([lastUsedMs] -1: none yet). */
    fun tileTouch(lastUsedMs: Long, nowMs: Long): Boolean = TileCache.touch(lastUsedMs.takeIf { it >= 0 }, nowMs)

    /** The tile on the phone is no longer the published one (see TileCache.outdated); [published] -1 unknown. */
    fun tileOutdated(bytes: Long, published: Long, ageMs: Long): Boolean = TileCache.outdated(bytes, published.takeIf { it >= 0 }, ageMs)

    // ---- Demo ----

    fun demo(tileText: String): DemoScenario? = runCatching { DemoDrive.scenario(tileText) }.getOrNull()

    fun demoSession(s: DemoScenario): DrivingSession = DrivingSession(s.network, s.radars, zones = s.zones)

    fun demoFixes(s: DemoScenario): List<GpsFix> = s.fixes

    fun demoData(s: DemoScenario): RadarData = RadarData(s.radars, s.zones)

    fun demoNetwork(s: DemoScenario): RoadNetwork = s.network

    // ---- Parking, weather, trip ----

    fun parkDetector(startMs: Long): ParkDetector = ParkDetector(startMs)

    /** A drive started by itself, hidden until the GPS proves the car moves: see DriveConfirm. */
    fun driveConfirm(startMs: Long, seenFromAfar: Boolean): DriveConfirm =
        if (seenFromAfar) DriveConfirm(startMs, kmh = RideWatch.RIDE_KMH) else DriveConfirm(startMs)

    /** A place where iOS saw the phone, the app closed, kept as a text between two wakes. [accuracyM] / [speedKmh] -1 unknown. */
    fun ridePlace(lat: Double, lon: Double, ms: Long, accuracyM: Double, speedKmh: Double): RideWatch.Place =
        RideWatch.Place(LatLon(lat, lon), ms, accuracyM.takeIf { it >= 0 }, speedKmh.takeIf { it >= 0 })

    /** Does the phone ride at [place], seen from [before] (null: the first)? */
    fun riding(place: RideWatch.Place, before: RideWatch.Place?): Boolean = RideWatch.riding(place, before)

    /** Still around [before] until [place]: the trip before is over, whatever iOS said of it. */
    fun rideRested(before: RideWatch.Place, place: RideWatch.Place): Boolean = RideWatch.rested(before.ms, place.ms)

    /** The phone went away from [from], where a drive ended without ever driving. */
    fun rideAway(from: RideWatch.Place, place: RideWatch.Place): Boolean = RideWatch.away(from, place)

    /** True: this fix confirms the drive. [speedKmh] / [accuracyM] -1 unknown. */
    fun confirmOnFix(c: DriveConfirm, timeMs: Long, lat: Double, lon: Double, speedKmh: Double, accuracyM: Double): Boolean =
        runCatching { c.onFix(timeMs, LatLon(lat, lon), speedKmh.takeIf { it >= 0 }, accuracyM.takeIf { it >= 0 }) }.getOrDefault(false)

    /** True: never confirmed in time, the drive ends quietly. */
    fun confirmExpired(c: DriveConfirm, nowMs: Long): Boolean = c.expired(nowMs)

    /** True: the drive is over. [speedKmh] -1 unknown. */
    fun parkOnFix(p: ParkDetector, timeMs: Long, lat: Double, lon: Double, speedKmh: Int, roadClass: String?, charging: Boolean): Boolean =
        runCatching { p.onFix(timeMs, LatLon(lat, lon), speedKmh.takeIf { it >= 0 }, roadClass, charging) }.getOrDefault(false)

    fun parkOnSilence(p: ParkDetector, nowMs: Long): Boolean = runCatching { p.onSilence(nowMs) }.getOrDefault(false)

    /** The phone left the vehicle: see VehicleExit. One per drive. */
    fun vehicleExit() = VehicleExit()

    /** The exit event; true: the drive ends now. [speedKmh] -1 unknown. */
    fun vehicleLeft(v: VehicleExit, nowMs: Long, speedKmh: Int, roadClass: String?): Boolean =
        v.left(nowMs, speedKmh.takeIf { it >= 0 }, roadClass)

    /** A fix after an exit; true: the drive ends now. [speedKmh] -1 unknown. */
    fun vehicleExitOnFix(v: VehicleExit, nowMs: Long, speedKmh: Int, roadClass: String?): Boolean =
        v.onFix(nowMs, speedKmh.takeIf { it >= 0 }, roadClass)

    /**
     * No fix for [silenceMs] and no estimated position: the screen says "GPS perdu" (see GpsLoss).
     * [roughAgeMs]: age of the last position from Wi-Fi or the cell towers; -1 none.
     */
    fun gpsLost(silenceMs: Long, coasting: Boolean, lastSpeedKmh: Int, roughAgeMs: Long): Boolean =
        GpsLoss.lost(silenceMs, coasting, lastSpeedKmh.takeIf { it >= 0 }, roughAgeMs.takeIf { it >= 0 })

    /** Not one fix since the drive started: "GPS introuvable". */
    fun gpsNever(sinceStartMs: Long): Boolean = GpsLoss.never(sinceStartMs)

    /** This position comes from Wi-Fi or the cell towers: no fix for the drive (see GpsLoss.rough). */
    fun roughPosition(accuracyM: Double, speedKnown: Boolean): Boolean = GpsLoss.rough(accuracyM, speedKnown)

    private var gpsVoice = GpsLossVoice()

    /** A new drive: nothing said about the signal yet. */
    fun gpsVoiceReset() {
        gpsVoice = GpsLossVoice()
    }

    /** Asked every second: what to say about a signal that stays lost, or its return; empty for nothing (GpsLossVoice). */
    fun gpsVoice(lost: Boolean, off: Boolean, never: Boolean, nowMs: Long): String =
        runCatching { gpsVoice.step(lost, off, nowMs, never)?.text }.getOrNull() ?: ""

    /** On screen alongside [text] (what [gpsVoice] says); nil when a chip already says it. */
    fun gpsNote(text: String): CoreNote? =
        GpsLossVoice.Say.entries.firstOrNull { it.text == text }?.let(SoundNote::of)?.let(CoreNote::of)

    fun rainNote(raining: Boolean): CoreNote = CoreNote.of(SoundNote.rain(raining))

    /** Seconds a note stays. */
    fun noteS(): Double = SoundNote.SHOWN_MS / 1000.0

    fun dangerBeeps() = DangerBeeps()

    fun dangerSpeed(limit: Int, speed: Int, early: Boolean): Boolean =
        DangerBeeps.tooFast(limit.takeIf { it > 0 }, speed.takeIf { it >= 0 }, early)

    fun dangerGain(speed: Int, volume: Double, softDb: Double): Float =
        DangerBeeps.gain(speed.takeIf { it >= 0 }, Loudness.streamDb(volume), softDb)

    /** Seconds between two asks of [dangerNext]. */
    fun dangerTickS(): Double = DangerBeeps.TICK_MS / 1000.0

    /** The danger beep due now, if any: the radar was [distanceM] away at [seenMs], the car at [speedMps]. */
    fun dangerNext(beeps: DangerBeeps, nowMs: Long, seenMs: Long, distanceM: Double, speedMps: Double, radarId: String): CoreBeep? =
        beeps.next(nowMs, seenMs, distanceM, speedMps, radarId)?.let { CoreBeep(CoreTone.of(it.tone), it.softDb) }

    /** Longest wait between two danger beeps, in milliseconds: the music stays down in between. */
    fun dangerMaxMs(): Int = DangerBeeps.MAX_INTERVAL_MS.toInt()

    /** The weather unread since [lastReportMs]: true when the rain mode has just been forgotten. */
    fun rainForget(rain: RainDetector, lastReportMs: Long, nowMs: Long): Boolean = rain.forget(lastReportMs, nowMs)

    fun rainDetector() = RainDetector()

    fun weatherUrl(lat: Double, lon: Double): String = Weather.url(LatLon(lat, lon))

    /** Rain mode after this Open-Meteo answer: 1 raining, 0 dry, -1 unreadable (unchanged). */
    fun weatherReport(rain: RainDetector, text: String): Int {
        val now = Weather.parse(text) ?: return -1
        return if (rain.report(now)) 1 else 0
    }

    /** The sky on screen after this Open-Meteo answer; null when unreadable (unchanged). */
    fun weatherSky(text: String): CoreSky? = runCatching {
        Weather.parse(text)?.let { CoreSky.of(Sky.of(it)) }
    }.getOrNull()

    /** [kind] a SkyKind name (CLEAR, RAIN, SNOW, STORM, FOG); [musicFocus] 0..1. */
    fun skyStrength(kind: String, intensity: Float, alerting: Boolean, musicFocus: Float): Float = runCatching {
        Sky.strength(SkyLook(SkyKind.valueOf(kind), intensity), alerting, musicFocus)
    }.getOrDefault(0f)

    val skyFlashMinMs: Long get() = Sky.FLASH_MIN_MS
    val skyFlashMaxMs: Long get() = Sky.FLASH_MAX_MS

    fun gpxHeader(name: String): String = Gpx.header(name)

    fun gpxPoint(fix: GpsFix): String = Gpx.point(fix)

    fun gpxFooter(): String = Gpx.FOOTER

    // ---- Screen rules (Cockpit), volume, loudness ----

    /** The music's share of the screen (Cockpit): [canvasFirst] the setting. */
    fun music(speedKmh: Int, canvasFirst: Boolean, alerting: Boolean): Float =
        Cockpit.music(speedKmh.takeIf { it >= 0 }, canvasFirst, alerting)

    /** The moment the drive screen is laid out for (Cockpit.Scene, by its ordinal); [was] the one so far. */
    fun scene(speedKmh: Int, alerting: Boolean, was: Int): Int =
        Cockpit.scene(speedKmh.takeIf { it >= 0 }, alerting, Cockpit.Scene.entries[was]).ordinal

    /** The speed ring's width in that moment, on a phone 390 wide. */
    fun sceneRing(scene: Int): Int = Cockpit.Scene.entries[scene].ring

    /** Lying down: the ring's width in a panel [width] by [height], and its room as a share of the panel. */
    fun sceneRingAcross(scene: Int, width: Float, height: Float): Float = Cockpit.Scene.entries[scene].ringAcross(width, height)

    fun sceneRoomAcross(scene: Int): Float = Cockpit.Scene.entries[scene].roomAcross

    fun suspendWidth(landscape: Boolean, full: Boolean): Float = Cockpit.suspendWidth(landscape, full)

    fun shortcutWidth(bar: Float): Float = Cockpit.shortcutWidth(bar)

    fun dashboardInset(height: Float): Float = Cockpit.dashboardInset(height)

    fun zoneDistance(metres: Double): String = Cockpit.zoneDistance(metres)

    fun dockTile(height: Float): Float = Cockpit.dockTile(height)

    /** Lying down: the width free for the alert island, on the left of the panel. */
    fun mapRoomAcross(width: Float, height: Float): Float = Cockpit.mapRoomAcross(width, height)

    /** How much of the music player shows in that moment (Cockpit.Player, by its ordinal). */
    fun scenePlayer(scene: Int): Int = Cockpit.Scene.entries[scene].player.ordinal

    /** The whole bar of actions in that moment, else a small Stop alone. */
    fun sceneFullActions(scene: Int): Boolean = Cockpit.Scene.entries[scene].fullActions

    /** The position on the map is an arrow (true) or a dot with the phone's beam (Puck). */
    fun puckArrow(speedKmh: Int, headingKnown: Boolean, wasArrow: Boolean): Boolean =
        Puck.look(speedKmh.takeIf { it >= 0 }, headingKnown, if (wasArrow) Puck.Look.ARROW else Puck.Look.DOT) == Puck.Look.ARROW

    /** The phone's last known position, [ageMs] old, stands in until the first fix. */
    fun lastKnownUsable(ageMs: Long): Boolean = Puck.lastKnownUsable(ageMs)

    /** The beam's heading eased toward [target] (Compass.ease); [from] -1 when none yet. */
    fun compassEase(from: Double, target: Double, dtMs: Long): Double =
        Compass.ease(from.takeIf { it >= 0 }, target, dtMs)

    /** Volume level to set for a drive (0 to [max] steps), -1 when already high enough. */
    fun raiseVolumeTo(current: Int, max: Int): Int = DriveVolume.raiseTo(current, max) ?: -1

    /** Volume level to restore at the end, -1 when the driver changed it meanwhile. */
    fun restoreVolumeTo(before: Int, raisedTo: Int, now: Int): Int = DriveVolume.restoreTo(before, raisedTo, now) ?: -1

    fun uiGain(volume: Int, max: Int): Float = Loudness.uiGain(volume, max)

    /** May a drive start by itself, [sinceMs] after a stop by hand (0: none)? */
    // ---- Movements (Moves) and home's sizes (HomeLayout) ----

    /** A spring of the app by its number in [Moves.ALL]: how long it takes, in seconds, and its give. */
    fun moveResponse(spring: Int): Float = Moves.ALL[spring].response

    fun moveDamping(spring: Int): Float = Moves.ALL[spring].damping

    fun moveFadeInMs(): Int = Moves.FADE_IN_MS

    fun moveFadeOutMs(): Int = Moves.FADE_OUT_MS

    fun moveAppearScale(): Float = Moves.APPEAR_SCALE

    fun moveLeaveScale(): Float = Moves.LEAVE_SCALE

    fun moveMist(): Float = Moves.MIST

    fun moveMistMs(): Int = Moves.MIST_MS

    fun moveMistMin(): Float = Moves.MIST_MIN

    fun moveTurnMs(index: Int): Int = Moves.turnMs(index)

    fun moveSettleMs(): Int = Moves.SETTLE_MS.toInt()

    fun homeUpright(width: Float, height: Float): HomeLayout = HomeLayout.upright(width, height)

    fun homeAcross(width: Float, height: Float): HomeLayout = HomeLayout.across(width, height)

    // ---- Alert island, speed ring, night, trip summary ----

    /** [passedAgoMs]: -1 when no radar was passed. 0 none, 1 approach, 2 slow down, 3 section, 4 passed, 5 hazard, 6 ignored, 7 note. */
    fun islandState(alert: Boolean, overLimit: Boolean, section: Boolean, passedAgoMs: Long, hazard: Boolean, ignored: Boolean, note: Boolean): Int =
        Island.state(alert, overLimit, section, passedAgoMs, hazard, ignored, note).ordinal

    fun islandPassedMs(): Long = Island.PASSED_MS

    fun islandProgress(distanceM: Double, startM: Double): Float = Island.progress(distanceM, startM)

    /** -1 for an unknown speed or limit. */
    fun islandOverText(speedKmh: Int, limitKmh: Int): String? =
        Island.overText(speedKmh.takeIf { it >= 0 }, limitKmh.takeIf { it >= 0 })

    fun gaugeFill(speedKmh: Int, limitKmh: Int): Float = Gauge.fill(speedKmh.takeIf { it >= 0 }, limitKmh.takeIf { it >= 0 })

    /** -1 without a limit. */
    // ---- Smooth car arrow between two fixes (Glide) ----

    fun glide(): Glide = Glide()

    /** [ahead] flat [lat, lon, …]; [speedKmh] -1 unknown; [headingDeg] -1 unknown. */
    fun glideFix(g: Glide, lat: Double, lon: Double, speedKmh: Int, headingDeg: Double, ahead: List<Double>, nowMs: Long) {
        runCatching {
            val path = ArrayList<LatLon>(ahead.size / 2)
            var i = 0
            while (i + 1 < ahead.size) {
                path.add(LatLon(ahead[i], ahead[i + 1]))
                i += 2
            }
            g.fix(LatLon(lat, lon), speedKmh.takeIf { it >= 0 }, headingDeg.takeIf { it >= 0 }, path, nowMs)
        }
    }

    /** The arrow now; null before the first fix. Heading -1 unknown. */
    fun glideAt(g: Glide, nowMs: Long): CoreGlide? = runCatching {
        g.at(nowMs)?.let { CoreGlide(it.position.lat, it.position.lon, it.headingDeg ?: -1.0) }
    }.getOrNull()

    /** Limit after rain and licence rules. */
    fun effectiveLimit(limitKmh: Int, raining: Boolean, probationary: Boolean): Int =
        SpeedRules.effectiveLimit(limitKmh, raining, probationary)

    fun gaugeTick(limitKmh: Int): Float = Gauge.tick(limitKmh.takeIf { it >= 0 }) ?: -1f

    fun gaugeSweepDeg(): Float = Gauge.SWEEP_DEG

    fun gaugeStartDeg(): Float = Gauge.START_DEG

    fun isNight(lat: Double, lon: Double, timeMs: Long): Boolean =
        runCatching { Daylight.isNight(LatLon(lat, lon), timeMs) }.getOrDefault(false)

    fun nightDim(): Float = Daylight.NIGHT_DIM

    fun musicTimeoutMs(): Int = HazardWatch.MUSIC_TIMEOUT_MS.toInt()

    private val themeClock = ThemeClock()

    fun automaticDark(timeMs: Long, hour: Int, summer: Boolean, locatedMs: Long, lat: Double, lon: Double): Boolean {
        if (locatedMs > 0) themeClock.locate(locatedMs, lat, lon)
        return themeClock.dark(timeMs, hour, summer)
    }

    fun keepIgnores(session: DrivingSession, trip: TripStats, data: RadarData?) {
        session.keepIgnores(trip, data?.radars.orEmpty())
    }

    fun tripStats(): TripStats = TripStats()

    fun pauseDrive(trip: TripStats, origin: String, recording: String, demoNext: Int): String =
        trip.pause(origin, recording, demoNext)

    fun readPause(value: String): DrivePause? = TripStats.readPause(value)

    fun gpxSegment(): String = Gpx.SEGMENT

    /** [speedKmh] -1 when unknown; [lat] / [lon] NaN when no position. */
    fun tripAdd(trip: TripStats, timeMs: Long, lat: Double, lon: Double, speedKmh: Int, radarsPassed: Int) {
        runCatching {
            val pos = if (lat.isNaN() || lon.isNaN()) null else LatLon(lat, lon)
            trip.add(timeMs, pos, speedKmh.takeIf { it >= 0 }, radarsPassed)
        }
    }

    /** "23 km · 32 min"; null for a drive too short. */
    fun tripHeadline(trip: TripStats): String? = runCatching { trip.summary()?.headline() }.getOrNull()

    /** "4 radars passés · 92 km/h au plus"; null for a drive too short. */
    fun tripDetails(trip: TripStats): String? = runCatching { trip.summary()?.details() }.getOrNull()

    fun tripShownMs(): Long = TripStats.SHOWN_MS

    // ---- Alert sounds (AlertTone, SmartSound, Speech) ----

    /** Every alert sound, to read their files ahead. */
    fun tones(): List<CoreTone> = AlertTone.entries.map(CoreTone::of)

    /** The calm chord before what Zenith says on its own: the rain, the lost signal, an update. */
    fun chime(): CoreTone = CoreTone.of(AlertTone.CHIME)

    /** Gain of a beep at [speedKmh] (-1 unknown), the volume at [volume] of its range; [softDb]: the beep's own. */
    fun beepGain(speedKmh: Int, volume: Double, softDb: Double): Float =
        SmartSound.gain(SmartSound.beepDb(speedKmh.takeIf { it >= 0 }, Loudness.streamDb(volume)) + softDb)

    fun voiceGain(speedKmh: Int, volume: Double): Float =
        SmartSound.gain(SmartSound.voiceDb(speedKmh.takeIf { it >= 0 }, Loudness.streamDb(volume)))

    /** Silence before a sound on Bluetooth, in milliseconds ([SmartSound.leadMs]). */
    fun leadMs(idleMs: Long, playing: Boolean): Int = SmartSound.leadMs(idleMs, playing)

    /** The recordings that make [text], in order, and the silence between two of them. */
    fun voiceClips(text: String): List<String> = Speech.clips(text)

    fun voiceGapMs(): Int = Speech.GAP_MS

    /** Borrow the joined Int16 samples only for the duration of this call. */
    @OptIn(ExperimentalForeignApi::class)
    fun shapeVoice(buffer: COpaquePointer?, byteCount: Int): Boolean {
        if (buffer == null || byteCount <= 0 || byteCount % 2 != 0) return false
        val pcm = buffer.reinterpret<ShortVar>()
        return runCatching {
            VoiceTone.shape(byteCount / 2, { pcm[it] }, { i, value -> pcm[i] = value })
        }.isSuccess
    }

    fun flightAudio(index: Int) = FlightSamples(FlightAudio.samples(index))

    fun voiceSample(): String = Speech.SAMPLE

    fun rainSpoken(raining: Boolean): String = RainDetector.spoken(raining)

    // ---- Inside LiveContainer, or without the Live Activity (ContainerLink, RadarNotice) ----

    fun containerCarLink(scheme: String, bundle: String, container: String): String = ContainerLink.car(scheme, bundle, container)

    fun containerLauncher(scheme: String): String = ContainerLink.launcher(scheme)

    fun isCarLink(url: String): Boolean = ContainerLink.isCar(url)

    fun radarNotice(): RadarNotice = RadarNotice()

    /** 1: post the notification of [radar] (empty: none announced); -1: take it away; 0: nothing to do. */
    fun radarNoticeStep(notice: RadarNotice, radar: String, inFront: Boolean): Int =
        when (notice.update(radar.ifEmpty { null }, inFront)) {
            RadarNotice.Step.POST -> 1
            RadarNotice.Step.REMOVE -> -1
            RadarNotice.Step.NONE -> 0
        }

    /** [limitKmh] -1 when unknown. */
    fun radarNoticeText(limitKmh: Int, road: String): String = RadarNotice.text(limitKmh.takeIf { it >= 0 }, road)

    // ---- Updates ----

    /** The one text of every build after [since] and up to [upTo]; [builds] and [texts] go together. */
    fun notesBetween(builds: List<String>, texts: List<String>, since: Long, upTo: Long): String = runCatching {
        ReleaseNotes.between(builds.zip(texts).mapNotNull { (b, t) -> b.toLongOrNull()?.let { it to t } }.toMap(), since, upTo)
    }.getOrDefault("")

    /** What a version brings, from its release text ("what's new" window); empty if it says nothing. */
    fun releaseNotes(text: String): List<CoreNoteSection> = runCatching {
        ReleaseNotes.parse(text).map { CoreNoteSection(it.title, it.items) }
    }.getOrDefault(emptyList())

    /** The same in one short sentence, for the window that offers the update; empty if it says nothing. */
    fun updateSummary(text: String): String = runCatching { ReleaseNotes.summary(text) }.getOrDefault("")

    /** The [latest] build is not to be offered now: put off or handed to BariStore [agoMs] ago, for [holdMs]. */
    fun updateHeld(latest: Long, installed: Long, refused: Long, agoMs: Long, holdMs: Long): Boolean =
        UpdateStep.of(latest, installed, refused, agoMs, kept = false, forced = false, holdMs = holdMs) == UpdateStep.REFUSED

    fun updateHoldMs(putOffs: Int, late: Boolean): Long = UpdateReminder.holdMs(putOffs, late)

    fun updateHandedOverMs(): Long = UpdateReminder.HANDED_OVER_MS

    fun updateFirm(putOffs: Int): Boolean = UpdateReminder.firm(putOffs)

    fun updateLaterLabel(putOffs: Int): String = UpdateReminder.laterLabel(putOffs)

    fun updateNudge(putOffs: Int, late: Boolean): String? = UpdateReminder.nudge(putOffs, late)

    fun updateTitle(late: Boolean): String = UpdateReminder.title(late)

    fun updateLate(behindSinceMs: Long, nowMs: Long): Boolean = UpdateReminder.late(behindSinceMs, nowMs)

    fun updateReminds(late: Boolean, lastMs: Long, nowMs: Long): Boolean = UpdateReminder.reminds(late, lastMs, nowMs)

    /** [speedKmh]: -1 when unknown. */
    fun updateCalm(shownMs: Long, speedKmh: Int, alerting: Boolean): Boolean =
        UpdateReminder.calm(shownMs, speedKmh.takeIf { it >= 0 }, alerting)

    fun updateSpoken(late: Boolean): String = UpdateReminder.spoken(late)

    fun updateExplained(): String = UpdateReminder.EXPLAINED

    fun updateNoticeTitle(late: Boolean): String = UpdateReminder.noticeTitle(late)

    fun updateNoticeText(): String = UpdateReminder.NOTICE_TEXT

    fun autoStartAllowed(sinceMs: Long, nowMs: Long): Boolean = AutoStartPause.allows(sinceMs, nowMs)

    fun autoStartPausesOnStop(startedByItself: Boolean, practice: Boolean): Boolean = AutoStartPause.pausesOnStop(startedByItself, practice)

    fun buttonGain(volume: Int, max: Int, big: Boolean): Float = Loudness.buttonGain(volume, max, big)

    // ---- Music ----

    /** The Spotify track id in a "spotify:track:…" URI or open.spotify.com link, else nil. */
    fun spotifyTrackId(value: String?): String? = SpotifyTrack.idOf(value)

    /**
     * The player the music card follows ([PlayerChoice]); parallel lists, [packages] use Android
     * package names for the platforms ("com.spotify.music", "com.apple.android.music"). Returns its id.
     */
    fun pickPlayer(ids: List<String>, packages: List<String>, playing: List<Boolean>, hasTitle: List<Boolean>, current: String?): String? =
        runCatching {
            PlayerChoice.pick(ids.indices.map { PlayerSession(ids[it], packages[it], playing[it], hasTitle[it]) }, current)?.id
        }.getOrNull()

    /** Spotify playing on another device (car, speaker) to lower while Zenith speaks; [premium] -1 unknown. */
    fun spotifyShouldDuck(deviceType: String?, supportsVolume: Boolean, playing: Boolean, premium: Int): Boolean =
        SpotifyDuck.shouldDuck(deviceType, supportsVolume, playing, premium.toChoice())

    /** Same, to pause it once lowered; [phoneToo]: iOS refused to stop the phone's own music. */
    fun spotifyShouldPause(deviceType: String?, playing: Boolean, premium: Int, phoneToo: Boolean): Boolean =
        SpotifyDuck.shouldPause(deviceType, playing, premium.toChoice(), phoneToo)

    /** Whether to play again on the device Zenith paused. */
    fun spotifyShouldResume(pausedOn: String, activeOn: String?): Boolean = SpotifyDuck.shouldResume(pausedOn, activeOn)

    fun spotifyDuckedVolume(current: Int): Int = SpotifyDuck.duckedVolume(current)

    /** Volume to put back, -1 for none; [now] -1 unknown. */
    fun spotifyRestoreVolume(before: Int, duckedTo: Int, now: Int): Int =
        SpotifyDuck.restoreVolume(before, duckedTo, now.takeIf { it >= 0 }) ?: -1

    /** The volumes to send one after the other to bring a lowered device back up ([SpotifyDuck.rampUp]). */
    fun spotifyRampUp(from: Int, to: Int): List<Int> = SpotifyDuck.rampUp(from, to)

    /** Pause between two steps of that way back up (ms). */
    fun spotifyRampStepMs(): Long = SpotifyDuck.RAMP_STEP_MS

    /** Canvas services to ask in order for a Spotify track. */
    fun canvasUrls(trackId: String): List<String> = CanvasService.entries.map { it.url(trackId) }

    /** Answer of the [index]th service: kind 0 failed (ask the next), 1 no canvas, 2 video at url. */
    fun canvasAnswer(index: Int, trackId: String, status: Int, body: String): CanvasResult =
        result(runCatching { CanvasService.entries[index].parse(HttpAnswer(status, body), trackId) }.getOrNull())

    fun canvasSearchUrl(title: String, artist: String?, album: String?, durationMs: Long): String =
        CanvasSearch.url(title, artist, album, durationMs.takeIf { it > 0 })

    /** Search answer: kind 0 failed, 1 none, 3 found (trackId and url). */
    fun canvasSearchAnswer(status: Int, body: String): CanvasResult =
        result(runCatching { CanvasSearch.parse(HttpAnswer(status, body)) }.getOrNull())

    fun isCanvasVideoUrl(url: String): Boolean = CanvasService.isVideoUrl(url)

    private fun result(a: CanvasAnswer?): CanvasResult = when (a) {
        null -> CanvasResult(0, null, null)
        is CanvasAnswer.None -> CanvasResult(1, null, null)
        is CanvasAnswer.Video -> CanvasResult(2, a.url, null)
        is CanvasAnswer.Found -> CanvasResult(3, a.match.url, a.match.trackId)
    }

    private fun Int.toChoice(): Boolean? = when (this) {
        1 -> true
        0 -> false
        else -> null
    }

    // ---- Fluidity ----

    /** What this device ([machine], "iPhone12,1") draws, as a level's number. */
    fun fluidityOf(machine: String): Int = Fluidity.ofIphone(machine).ordinal

    /** What this iPhone is drawn at: the driver's [choice] (its place in [fluidityChoices]), else the [device]'s level corrected by what was learned ([memory], the text kept). */
    fun fluidity(choice: Int, device: Int, memory: String): FluidLevel =
        FluidLevel(Fluidity.of(choiceOf(choice), Fluidity.entries[device], FluidMemory.of(memory)))

    /** The map's current [stage], then the scenery spared for a [strain]. */
    fun fluidityUnder(level: Int, strain: Int, stage: Int): FluidLevel =
        FluidLevel(Fluidity.entries[level].mapLevel(stage).under(Strain.entries[strain]))

    /** Only the simple map can be lightened in place, for this drive alone. */
    fun mapRelief(level: Int): MapRelief? = if (level == Fluidity.MINIMAL.ordinal) MapRelief() else null

    /** Judge the delay at the current stage's normal pace, even when the screen rests. */
    fun mapDrawn(relief: MapRelief, elapsedMs: Double, requestedMs: Double): Boolean {
        val usual = Fluidity.MINIMAL.mapGapMs(relief.stage, calm = false)
        val ms = if (elapsedMs > FrameWatch.MAP_ASLEEP_MS) elapsedMs else elapsedMs - requestedMs + usual
        return relief.frame(ms, isMap = true)
    }

    fun mapFps(level: Int, stage: Int, calm: Boolean): Double = 1_000.0 / Fluidity.entries[level].mapGapMs(stage, calm)

    private fun choiceOf(choice: Int): Fluidity.Choice = Fluidity.Choice.entries.getOrElse(choice) { Fluidity.Choice.AUTO }

    /** The choices of the setting « Fluidité », in their order. */
    fun fluidityChoices(): List<String> = Fluidity.Choice.entries.map { it.label }

    /** The name [choice] is kept under, the same as on Android. */
    fun fluidityKey(choice: Int): String = choiceOf(choice).name

    fun fluidityChoice(key: String?): Int = Fluidity.Choice.of(key).ordinal

    /** What each choice does; [now]: the number of the level drawn, [strain] why it may be less than usual. */
    fun fluidityExplained(choice: Int, now: Int, strain: Int): String = choiceOf(choice).explained(Fluidity.entries[now], Strain.entries[strain])

    fun fluidityTitle(): String = Fluidity.Choice.TITLE

    fun fluidityFooter(): String = Fluidity.Choice.FOOTER

    fun fluiditySummary(): String = Fluidity.Choice.SUMMARY

    /** Under a setting whose effect the level leaves out... */
    fun fluidityLeftOut(): String = Fluidity.Choice.LEFT_OUT

    /** ...or draws without moving. */
    fun fluidityVideoStill(): String = Fluidity.Choice.VIDEO_STILL

    fun fluidityWeatherStill(): String = Fluidity.Choice.WEATHER_STILL

    /** What was learned of the device ([FluidMemory], kept as a text) once the app opens: time to try the level above? */
    fun fluidOpened(memory: String, device: Int, nowMs: Long): String =
        FluidMemory.of(memory).opened(Fluidity.entries[device], nowMs).text()

    /** The same once the device could not follow the level [drawn]. */
    fun fluidStruggled(memory: String, drawn: Int, nowMs: Long): String =
        FluidMemory.of(memory).struggled(Fluidity.entries[drawn], nowMs).text()

    /** The same once it followed it for a good while. */
    fun fluidKeptUp(memory: String, drawn: Int, device: Int, nowMs: Long): String =
        FluidMemory.of(memory).keptUp(Fluidity.entries[drawn], Fluidity.entries[device], nowMs).text()

    fun strainWatch() = StrainWatch()

    /** Why the phone is to be spared now, as a number (0: it is not). [heat]: ProcessInfo.ThermalState's own. */
    fun strain(watch: StrainWatch, heat: Int, saving: Boolean, nowMs: Long): Int =
        watch.update(StrainWatch.ofIphone(heat), saving, nowMs).ordinal

    /** The heat went down but still counts: to be asked again in this many seconds; 0: no need. */
    fun strainAgainS(watch: StrainWatch): Double = if (watch.cooling) StrainWatch.CALM_MS / 1000.0 else 0.0

    /** Watches the pictures of the map, one asked for every [gapMs]. */
    fun mapWatch(gapMs: Double): FrameWatch = FrameWatch(FrameWatch.mapLateMs(gapMs.toLong()))

    /** One picture that took [ms]: 1 the device has just proved to keep up, 2 not to, 0 nothing new. */
    fun frameTook(watch: FrameWatch, ms: Double): Int = if (watch.frame(ms)) watch.verdict.ordinal else 0

    /** A longer wait than this many milliseconds between two pictures is not a late one. */
    fun mapAsleepMs(): Double = FrameWatch.MAP_ASLEEP_MS.toDouble()

    /** Pictures a second of the music's video in the small window; [strained]: the iPhone is to be spared. */
    fun smallWindowVideoFps(strained: Boolean): Int =
        if (strained) Fluidity.SMALL_WINDOW_VIDEO_STRAINED_FPS else Fluidity.SMALL_WINDOW_VIDEO_FPS

    // ---- What a drive costs, and the page that says it ----

    fun driveMeter(nowMs: Long) = DriveMeter(nowMs)

    /** [level] 0 to 100, -1 unknown. */
    fun meterBattery(meter: DriveMeter, level: Double, charging: Boolean, nowMs: Long) =
        meter.battery(level.takeIf { it >= 0 }, charging, nowMs)

    fun meterStrain(meter: DriveMeter, strain: Int, nowMs: Long) = meter.strain(Strain.entries[strain], nowMs)

    /** The drive so far, as the text to keep. iOS tells nothing of the screen's own pictures: the map's say it. */
    fun meterText(meter: DriveMeter, nowMs: Long, map: FrameWatch?): String = meter.figures(nowMs, screen = null, map = map).text()

    /** The page « Relevé de fluidité ». Levels and [strain] as numbers; [readMs] and [usedMb] -1 unknown; [drive]: the text kept. */
    fun fluidReport(
        choice: Int, device: Int, base: Int, now: Int, strain: Int, memory: String, readMs: Long, readPacked: Boolean, usedMb: Int, drive: String?,
    ): List<CoreLine> = FluidReport.lines(
        FluidFacts(
            choiceOf(choice), Fluidity.entries[device], Fluidity.entries[base], Fluidity.entries[now], Strain.entries[strain], FluidMemory.of(memory),
            readMs.takeIf { it >= 0 }, readPacked, usedMb.takeIf { it >= 0 }, DriveFigures.of(drive),
        ),
    ).map { CoreLine(it.title, it.value) }

    /** The page as a text to share. */
    fun fluidReportText(app: String, device: String, lines: List<CoreLine>): String =
        FluidReport.text(app, device, lines.map { FluidReport.Line(it.title, it.value) })

    fun fluidReportTitle(): String = FluidReport.TITLE

    fun fluidReportSubtitle(): String = FluidReport.SUBTITLE

    fun fluidReportShare(): String = FluidReport.SHARE

    fun fluidReportFooter(): String = FluidReport.FOOTER

    // ---- The screen at rest ----

    fun screenRest() = ScreenRest()

    /** Something asks for the eyes: see ScreenRest.worthWatching. [speedKmh], [limitKmh] and [upcomingM] -1 unknown. */
    fun worthWatching(busy: Boolean, speedKmh: Int, limitKmh: Int, upcomingM: Double, demo: Boolean): Boolean =
        ScreenRest.worthWatching(busy, speedKmh.takeIf { it >= 0 }, limitKmh.takeIf { it >= 0 }, upcomingM.takeIf { it >= 0 }, demo)

    /** True: dimmed. */
    fun restUpdate(rest: ScreenRest, watch: Boolean, allowed: Boolean, nowMs: Long, demo: Boolean): Boolean = rest.update(watch, allowed, nowMs, demo)

    fun restTouched(rest: ScreenRest, nowMs: Long) = rest.touched(nowMs)

    fun restVeil(dark: Boolean): Double = (if (dark) ScreenRest.VEIL_DARK else ScreenRest.VEIL_LIGHT).toDouble()

    fun restSideAlpha(): Double = ScreenRest.SIDE_ALPHA.toDouble()

    // ---- The map drawn by Zenith ----

    fun mapSight() = MapSight()

    fun sightStyleAsked(sight: MapSight, nowMs: Long) = sight.styleAsked(nowMs)

    fun sightStyleLoaded(sight: MapSight) = sight.styleLoaded()

    fun sightStyleFailed(sight: MapSight) = sight.styleFailed()

    /** What became of a tile of the online map: 0 asked of the network, 1 there, 2 refused. */
    fun sightTile(sight: MapSight, what: Int, z: Int, x: Int, y: Int, nowMs: Long) = sight.tile(MapSight.Tile.entries[what], z, x, y, nowMs)

    /** The online map has nothing to show where the car is. */
    fun sightBlind(sight: MapSight, lat: Double, lon: Double, nowMs: Long): Boolean = sight.blind(LatLon(lat, lon), nowMs)

    fun sightEveryS(): Double = MapSight.EVERY_MS / 1000.0

    /** Ground to show ahead on it, in meters; [framedM]: the radar to frame, -1 none; [small]: the small window. */
    fun simpleRange(speedKmh: Int, framedM: Double, small: Boolean): Double =
        SimpleCamera.wantedRange(speedKmh.takeIf { it >= 0 }, framedM.takeIf { it >= 0 }, small)

    /** The roads round the car for it (RoadSketch.choose), small streets first. */
    fun simpleRoads(network: RoadNetwork?, lat: Double, lon: Double, essential: Boolean): CoreSketch? = runCatching {
        network?.let { RoadSketch.choose(it, LatLon(lat, lon), essential) }?.let { c ->
            CoreSketch(c.roads.map { s -> CoreRoad(c.points(s).flatMap { listOf(it.lat, it.lon) }, s.roadClass) }, c.minorM, RoadSketch.MAJOR_M)
        }
    }.getOrNull()

    // ---- The music where its video does not play ----

    /** The painted picture's size (StillPicture), width then height, for a place [width] by [height]. */
    fun stillSize(width: Double, height: Double): List<Int> = StillPicture.size(width.roundToInt(), height.roundToInt()).toList()

    fun stillChangeS(): Double = StillPicture.CHANGE_MS / 1000.0

    /** The picture itself (StillPicture.paint), opaque ARGB in, ARGB not premultiplied out; null: nothing to draw. */
    fun stillPaint(
        cover: IntArray, w: Int, h: Int, background: Int, across: Boolean,
        map: FloatArray, own: FloatArray, strength: Float, veil: FloatArray, dim: Float,
    ): IntArray? = runCatching { StillPicture.paint(cover, w, h, background, across, map, own, strength, veil, dim) }.getOrNull()

    /** The music's share behind the map where nothing of it moves, the car driving on (Cockpit). */
    fun musicOnRoad(): Float = Cockpit.MUSIC_ON_ROAD
}

/** A canvas lookup answer (see [Bridge.canvasAnswer]). */
class CanvasResult(val kind: Int, val url: String?, val trackId: String?)

/** Copy the mono samples into Swift's WAV builder in one call. */
class FlightSamples(private val values: ShortArray) {
    val count get() = values.size
    val rate get() = FlightAudio.RATE

    @OptIn(ExperimentalForeignApi::class)
    fun write(buffer: COpaquePointer?, byteCount: Int) {
        if (buffer == null || byteCount != count * 2) return
        val out = buffer.reinterpret<ShortVar>()
        for (i in values.indices) out[i] = values[i]
    }
}
