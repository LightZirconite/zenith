package zenith.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import zenith.core.Cockpit
import zenith.core.ControlZone
import zenith.core.LatLon
import zenith.core.DriveSnapshot
import zenith.core.AlertEvent
import zenith.core.Radar
import zenith.core.TripStats
import zenith.core.TripSummary

/** What started the running drive; a drive started by the car ends with the car. */
enum class DriveOrigin {
    /** The Start button, or the "tap to start" notification. */
    HAND,

    /** The hidden simulated drive. */
    DEMO,

    /** The paired car's Bluetooth connected. */
    CAR,

    /** The phone started riding in a vehicle (activity recognition). */
    MOTION,
}

/** Why a running drive has no position now ([zenith.core.GpsLoss]); the screen says it instead of a frozen speed. */
enum class GpsOutage(val label: String) {
    /** No fix for a while, and no tunnel estimate either. */
    LOST("GPS perdu"),

    /** The location was turned off on the phone. */
    OFF("Localisation désactivée"),
}

/** Live state shared between [DriveService] and the UI. */
object DriveState {
    private val _running = MutableStateFlow(false)
    private val _snapshot = MutableStateFlow<DriveSnapshot?>(null)
    private val _gps = MutableStateFlow(GpsInfo())
    private val _data = MutableStateFlow(DataStatus())
    private val _nearbyRadars = MutableStateFlow<List<Radar>>(emptyList())
    private val _nearbyZones = MutableStateFlow<List<ControlZone>>(emptyList())
    private val _nearbyPatrols = MutableStateFlow<List<List<LatLon>>>(emptyList())
    private val _demo = MutableStateFlow(false)
    private val _origin = MutableStateFlow(DriveOrigin.HAND)
    private val _musicChoice = MutableStateFlow<Boolean?>(null)
    private val _liveSpeed = MutableStateFlow<Int?>(null)
    private val _gpsOutage = MutableStateFlow<GpsOutage?>(null)
    private val _lastTrip = MutableStateFlow<TripSummary?>(null)
    @Volatile
    private var musicChoiceAtMs = 0L
    @Volatile
    private var trip = TripStats()

    val running: StateFlow<Boolean> = _running
    val snapshot: StateFlow<DriveSnapshot?> = _snapshot
    val gps: StateFlow<GpsInfo> = _gps
    val data: StateFlow<DataStatus> = _data

    /** Radars around the car, for the map. */
    val nearbyRadars: StateFlow<List<Radar>> = _nearbyRadars

    /** Control itineraries around the car, for the map. */
    val nearbyZones: StateFlow<List<ControlZone>> = _nearbyZones

    /** Roads around the car that the radar cars keep driving at this hour: drawn orange on the map. */
    val nearbyPatrols: StateFlow<List<List<LatLon>>> = _nearbyPatrols

    /**
     * Speed straight from each GPS fix, as soon as it arrives (before the road horizon runs): what
     * the big number shows. Null before the first usable fix, or in the demo (its snapshot has it).
     */
    val liveSpeed: StateFlow<Int?> = _liveSpeed

    /** The position is missing during the drive (null while fixes come): no speed is shown then. */
    val gpsOutage: StateFlow<GpsOutage?> = _gpsOutage

    /** The running drive is the hidden simulated one. */
    val demo: StateFlow<Boolean> = _demo

    /** What started the running drive. */
    val origin: StateFlow<DriveOrigin> = _origin

    /**
     * The music's room on screen chosen by a tap (true: the Canvas up the screen), until the speed
     * agrees with it or for [Cockpit.CHOICE_MS] at most ([Cockpit.keepChoice]); null: the speed decides. Shared by the drive screen
     * and the small window.
     */
    val musicChoice: StateFlow<Boolean?> = _musicChoice

    /** The drive that just ended, in a few numbers, for the home screen; null once seen or too short. */
    val lastTrip: StateFlow<TripSummary?> = _lastTrip

    fun clearLastTrip() {
        _lastTrip.value = null
    }

    fun chooseMusic(big: Boolean) {
        musicChoiceAtMs = System.currentTimeMillis()
        _musicChoice.value = big
    }

    internal fun started(origin: DriveOrigin) {
        _snapshot.value = null
        _gps.value = GpsInfo()
        _demo.value = origin == DriveOrigin.DEMO
        _origin.value = origin
        _musicChoice.value = null
        _liveSpeed.value = null
        _gpsOutage.value = null
        trip = TripStats()
        _lastTrip.value = null
        _running.value = true
    }

    /** Ignored once the drive is over: a step still finishing on the drive thread must not bring it back. */
    internal fun update(snapshot: DriveSnapshot) {
        if (!_running.value) return
        _snapshot.value = snapshot
        trip.add(snapshot.timeMs, snapshot.position, snapshot.speedKmh, snapshot.events.count { it is AlertEvent.Passed })
        _musicChoice.update { Cockpit.keepChoice(it, snapshot.speedKmh, System.currentTimeMillis() - musicChoiceAtMs) }
        _gps.update { it.copy(accuracyM = snapshot.gpsAccuracyM) }
    }

    internal fun liveSpeed(kmh: Int?) {
        _liveSpeed.value = kmh
    }

    internal fun gpsOutage(outage: GpsOutage?) {
        _gpsOutage.value = outage
    }

    internal fun satellites(used: Int, visible: Int) = _gps.update { it.copy(used = used, visible = visible) }

    internal fun nearby(radars: List<Radar>, zones: List<ControlZone>, patrols: List<List<LatLon>>) {
        if (!_running.value) return
        _nearbyRadars.value = radars
        _nearbyZones.value = zones
        if (_nearbyPatrols.value != patrols) _nearbyPatrols.value = patrols
    }

    internal fun data(status: DataStatus) {
        _data.value = status
    }

    internal fun stopped() {
        if (_running.value) _lastTrip.value = trip.summary()
        _running.value = false
        _snapshot.value = null
        _liveSpeed.value = null
        _gpsOutage.value = null
        _demo.value = false
        _origin.value = DriveOrigin.HAND
        _nearbyRadars.value = emptyList()
        _nearbyZones.value = emptyList()
        _nearbyPatrols.value = emptyList()
    }
}
