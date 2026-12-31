package zenith.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import zenith.core.ControlZone
import zenith.core.LatLon
import zenith.core.DriveSnapshot
import zenith.core.AlertEvent
import zenith.core.Radar
import zenith.core.RoadNetwork
import zenith.core.SoundNote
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

    /**
     * The driving-test practice (Réglages > Entraînement au permis): the map alone, every sound
     * cut, the phone silenced ([PracticeSilence]), light vibrations instead ([Buzzer]).
     */
    PRACTICE,
}

/** Why a running drive has no position now ([zenith.core.GpsLoss]); the screen says it instead of a frozen speed. */
enum class GpsOutage(val label: String) {
    /** No fix for a while, and no tunnel estimate either. */
    LOST("GPS perdu"),

    /** Not one fix since the drive started. */
    NEVER("GPS introuvable"),

    /** The location was turned off on the phone. */
    OFF("Localisation désactivée"),
}

/** Live state shared between [DriveService] and the UI. */
object DriveState {
    private val _running = MutableStateFlow(false)
    private val _waiting = MutableStateFlow(false)
    private val _snapshot = MutableStateFlow<DriveSnapshot?>(null)
    private val _gps = MutableStateFlow(GpsInfo())
    private val _data = MutableStateFlow(DataStatus())
    private val _nearbyRadars = MutableStateFlow<List<Radar>>(emptyList())
    private val _nearbyZones = MutableStateFlow<List<ControlZone>>(emptyList())
    private val _nearbyPatrols = MutableStateFlow<List<List<LatLon>>>(emptyList())
    private val _demo = MutableStateFlow(false)
    private val _origin = MutableStateFlow(DriveOrigin.HAND)
    private val _liveSpeed = MutableStateFlow<Int?>(null)
    private val _gpsOutage = MutableStateFlow<GpsOutage?>(null)
    private val _note = MutableStateFlow<SoundNote?>(null)
    private val _lastTrip = MutableStateFlow<TripSummary?>(null)
    private val _lastKnown = MutableStateFlow<LatLon?>(null)
    @Volatile
    private var trip = TripStats()

    val running: StateFlow<Boolean> = _running

    /**
     * A drive started by itself, hidden until the GPS proves the car moves ([DriveConfirm]): the
     * service runs but nothing shows; [running] turns true once it is confirmed.
     */
    val waiting: StateFlow<Boolean> = _waiting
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

    /** Why a sound was just heard; null again after [SoundNote.SHOWN_MS]. */
    val note: StateFlow<SoundNote?> = _note

    /**
     * Where the phone last was, shown on the map from "Démarrer" while the GPS searches (never
     * given to the alerts); null once the first fix has come.
     */
    val lastKnown: StateFlow<LatLon?> = _lastKnown

    /** The running drive is a simulated one (the hidden demo, or the practice's). */
    val demo: StateFlow<Boolean> = _demo

    /** What started the running drive. */
    val origin: StateFlow<DriveOrigin> = _origin

    /** The drive that just ended, in a few numbers, for the home screen; null once seen or too short. */
    val lastTrip: StateFlow<TripSummary?> = _lastTrip

    /** The roads of the running drive, for the map drawn from them ([SimpleMap]); none read yet, or no drive: null. */
    @Volatile
    var roads: () -> RoadNetwork? = { null }
        internal set

    fun clearLastTrip() {
        _lastTrip.value = null
    }

    /** [demo]: the simulated drive, the hidden demo or the practice's. */
    internal fun started(origin: DriveOrigin, demo: Boolean, stats: TripStats) {
        _snapshot.value = null
        _gps.value = GpsInfo()
        _demo.value = demo
        _origin.value = origin
        _liveSpeed.value = null
        _gpsOutage.value = null
        _note.value = null
        _lastKnown.value = null
        trip = stats
        _lastTrip.value = null
        _waiting.value = false
        _running.value = true
    }

    internal fun waiting(on: Boolean) {
        _waiting.value = on
    }

    /** Ignored once the drive is over: a step still finishing on the drive thread must not bring it back. */
    @Synchronized
    internal fun update(snapshot: DriveSnapshot) {
        if (!_running.value) return
        _snapshot.value = snapshot
        _lastKnown.value = null
        trip.add(snapshot.timeMs, snapshot.position, snapshot.speedKmh, snapshot.events.count { it is AlertEvent.Passed })
        _gps.update { it.copy(accuracyM = snapshot.gpsAccuracyM) }
    }

    /** Only before the first fix of the drive. */
    internal fun lastKnown(position: LatLon) {
        if (_running.value && _snapshot.value == null) _lastKnown.value = position
    }

    internal fun liveSpeed(kmh: Int?) {
        _liveSpeed.value = kmh
    }

    internal fun gpsOutage(outage: GpsOutage?) {
        _gpsOutage.value = outage
    }

    internal fun note(note: SoundNote?) {
        _note.value = note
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

    @Synchronized
    internal fun pause(recording: String, demoNext: Int): String =
        trip.pause(_origin.value.name, recording, demoNext)

    internal fun stopped() {
        if (_running.value && UserSettings.paused.value == null) _lastTrip.value = trip.summary()
        roads = { null }
        _running.value = false
        _waiting.value = false
        _snapshot.value = null
        _lastKnown.value = null
        _liveSpeed.value = null
        _gpsOutage.value = null
        _note.value = null
        _demo.value = false
        _origin.value = DriveOrigin.HAND
        _nearbyRadars.value = emptyList()
        _nearbyZones.value = emptyList()
        _nearbyPatrols.value = emptyList()
    }
}
