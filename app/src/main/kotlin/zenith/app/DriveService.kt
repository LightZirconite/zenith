package zenith.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.media.AudioManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import zenith.core.AlertEvent
import zenith.core.AlertTone
import zenith.core.Announcer
import zenith.core.BBox
import zenith.core.ControlZone
import zenith.core.DangerBeeps
import zenith.core.DemoDrive
import zenith.core.DriveConfirm
import zenith.core.DriveSnapshot
import zenith.core.DrivingSession
import zenith.core.GpsFix
import zenith.core.Island
import zenith.core.Puck
import zenith.core.GpsLoss
import zenith.core.GpsLossVoice
import zenith.core.RoadNetwork
import zenith.core.LatLon
import zenith.core.ParkDetector
import zenith.core.RadarIndex
import zenith.core.RainDetector
import zenith.core.RideWatch
import zenith.core.SoundNote
import zenith.core.SpeedStabilizer
import zenith.core.UpdateReminder
import zenith.core.VehicleExit
import zenith.core.Weather
import zenith.core.load
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service running a drive: 1 Hz GPS → DrivingSession → shared state, sounds, voice
 * and GPX. Keeps alerting with the screen off or Waze / Maps in front. The pipeline runs on its own
 * thread, one fix after the other (the road horizon is too heavy for the UI thread), and a failing
 * step is logged and skipped: a drive never stops on an error.
 */
class DriveService : Service(), LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val driveExecutor = Executors.newSingleThreadExecutor { Thread(it, "zenith-drive") }
    private val drive = driveExecutor.asCoroutineDispatcher()
    private lateinit var session: DrivingSession
    private lateinit var tripStats: zenith.core.TripStats
    private lateinit var ducker: AudioDucker
    private lateinit var sounds: AlertSounds

    /** Takes the last [SoundNote] off the screen. */
    @Volatile
    private var noteJob: Job? = null

    // Live drive only (the demo has no GPS, no downloads and records nothing).
    private var data: DriveData? = null

    /** The road network of this drive (the loaded tiles, or the demo's road). */
    private var roads: () -> RoadNetwork? = { null }
    private var recorder: TripRecorder? = null
    private var gpsStatus: GpsStatusWatcher? = null
    private var parking: ParkDetector? = null
    private var ending = false
    @Volatile
    private var demoNext = 0
    private var started = false
    private var origin = DriveOrigin.HAND

    /** A newer version waits, and this drive tells it ([remindUpdate]). */
    private var updateWaits = false

    /** The simulated drive ([DemoDrive]): the hidden demo, or the practice's. */
    private var demo = false

    /** The driving-test practice: no sound at all from Zenith, light vibrations instead ([Buzzer]). */
    private val practice get() = origin == DriveOrigin.PRACTICE

    /**
     * Started by the activity recognition, which sometimes says "in a vehicle" on a sofa: the drive
     * stays hidden (no window, no sound, no volume raised) until the GPS proves the car moves
     * ([DriveConfirm]), and ends without a trace if it never does.
     */
    @Volatile
    private var hidden = false
    private var confirm: DriveConfirm? = null
    /** Started on the way done only, no word of a vehicle from the phone ([RideWatch]): asked for a car's speed. */
    private var seenFromAfar = false
    // Durations use the time since boot (SystemClock.elapsedRealtime): a head unit without a clock
    // battery sets its wall clock hours forward once the network comes, mid-drive.
    /** Map the receiver's timestamps to elapsed time, even on a head unit with a wrong wall clock. */
    @Volatile
    private var fixClockOffsetMs = 0L
    private var lastFixTimeMs = 0L
    /** When the drive thread last took up a fix (time since boot); 0 before the first one. */
    private var lastFixElapsedMs = 0L
    /** When the receiver last gave any fix (time since boot, main thread); 0 before the first one. */
    @Volatile
    private var lastSignalMs = 0L
    /** The speed shown at the last fix: a stopped car waits longer before "GPS perdu" ([GpsLoss]). */
    private var lastSignalKmh: Int? = null
    /** When the drive began to show (time since boot): a GPS that never comes is told from there ([GpsLoss.never]). */
    @Volatile
    private var shownSinceMs = 0L
    private val gpsVoice = GpsLossVoice()

    /**
     * Keeps the processor awake for the whole drive, screen off: some phones (Samsung, Xiaomi) let a
     * foreground service doze between two fixes, and an alert then comes late. Released with the
     * drive; the time limit only covers a service killed without its onDestroy.
     */
    private var awake: PowerManager.WakeLock? = null
    /** The location provider in use, and whether it was turned off on the phone. */
    private var provider: String? = null

    /**
     * Indoors the satellite chip goes quiet while the phone still knows where it is: while the GPS
     * is silent, the network position is listened to, only to know the phone is not lost
     * ([GpsLoss], stopped car). Never fed to the drive (a position to 100 m announces no radar).
     */
    private val rough = RoughListener()
    @Volatile
    private var lastRoughMs = 0L
    @Volatile
    private var roughOn = false

    private inner class RoughListener : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastRoughMs = SystemClock.elapsedRealtime()
        }

        // Android 10 and older call these (no default bodies before Android 11).
        @Deprecated("Called by Android 10 and older only")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    /** The network position on while the GPS is silent, off as soon as it speaks again. */
    @Synchronized
    private fun listenRough(on: Boolean) {
        if (on == roughOn) return
        val manager = getSystemService(LocationManager::class.java) ?: return
        if (on) {
            if (provider == LocationManager.NETWORK_PROVIDER) return
            val ok = runCatching {
                if (LocationManager.NETWORK_PROVIDER !in manager.allProviders) return
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, ROUGH_EVERY_MS, 0f, rough, Looper.getMainLooper())
            }.isSuccess
            roughOn = ok
        } else {
            runCatching { manager.removeUpdates(rough) }
            roughOn = false
        }
    }
    @Volatile
    private var locationOff = false
    private var lastNotified: Triple<Int?, Int?, String?>? = null
    private var lastNotifiedAtMs = 0L
    /** The radars « Ignorer » and « Annuler » were last offered for in the notification. */
    private var lastButton: Pair<String?, String?>? = null
    private val dangerBeeps = DangerBeeps()
    /** The radar the driver is too fast for, as last seen: time since boot, distance, speed (m/s). Null: none. */
    private data class Danger(val id: String, val seenMs: Long, val distanceM: Double, val speedMps: Double)
    private val danger = MutableStateFlow<Danger?>(null)
    /** The drive is over: a step still running on the drive thread must not show or say anything. */
    @Volatile
    private var destroyed = false
    @Volatile
    private var radarIndex = RadarIndex(emptyList())
    @Volatile
    private var zoneBoxes: List<Pair<ControlZone, BBox>> = emptyList()
    private var lastNearbyMs = 0L
    private val volumes by lazy { DriveVolumes(this) }
    /** GPS fixes handed to the drive thread and not yet taken up. */
    private val queuedFixes = AtomicInteger()
    /** Speed for the big number, from each fix as it comes (main thread). */
    private val liveSpeed = SpeedStabilizer()
    private var lastPipelineFixMs = 0L
    /** The phone left the vehicle (a drive of origin MOTION ends with it); drive thread only. */
    private val vehicleExit = VehicleExit()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        UserSettings.init(this)
        val pause = UserSettings.paused.value
        if ((pause != null) != (intent?.action == ACTION_RESUME)) {
            if (!started) stopSelf()
            return if (started && !destroyed) START_STICKY else START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            // "Arrêter" in the notification.
            if (started && !demo) UserSettings.stoppedByHand(this, origin)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_MOTION_EXIT) {
            // The phone left the vehicle: a drive it started ends once the car is slow or stopped,
            // now or within a few minutes (the event often comes while still rolling into the
            // driveway), never in a jam on a motorway ([VehicleExit]).
            if (!started) {
                stopSelf()
                return START_NOT_STICKY
            }
            // Out of the vehicle before it ever drove: that was no drive.
            if (hidden) {
                stopSelf()
                return START_NOT_STICKY
            }
            if (origin == DriveOrigin.MOTION) {
                val now = SystemClock.elapsedRealtime()
                scope.launch(drive) {
                    val s = DriveState.snapshot.value
                    if (vehicleExit.left(now, s?.speedKmh, s?.road?.segment?.roadClass)) stopSelf()
                }
            }
            return START_STICKY
        }
        if (intent?.action == ACTION_RESHOW) {
            // The notification was swiped away (allowed since Android 14): the drive goes on, put it back.
            if (!started) {
                stopSelf()
                return START_NOT_STICKY
            }
            repostNotification()
            return if (demo) START_NOT_STICKY else START_STICKY
        }
        if (intent?.action == ACTION_IGNORE || intent?.action == ACTION_RESTORE) {
            // « Ignorer » and « Annuler », from the screen, the small window or the notification.
            if (!started) {
                stopSelf()
                return START_NOT_STICKY
            }
            val id = intent.getStringExtra(EXTRA_RADAR)
            scope.launch(drive) { guarded { if (id != null) ignoreRadar(id) else session.restoreIgnored()?.let(::show) } }
            return if (demo) START_NOT_STICKY else START_STICKY
        }
        if (started) {
            // "Démarrer", or the car connecting, while a drive started by itself waits for the road: it shows now.
            if (hidden && intent != null) {
                when (intent.action) {
                    null -> reveal(DriveOrigin.HAND)
                    ACTION_AUTO -> reveal(DriveOrigin.CAR)
                }
            }
            return START_STICKY
        }
        // Android restarting the drive right after a crash: declined, or the crash would loop. And it
        // requires the location permission for a "location" foreground service, demo included.
        if ((intent == null && CrashGuard.crashedRecently(this)) || !canLocate(this)) {
            if (intent == null) sayStopped()
            stopSelf()
            return START_NOT_STICKY
        }
        origin = when (intent?.action) {
            ACTION_RESUME -> DriveOrigin.valueOf(checkNotNull(pause).origin.uppercase())
            ACTION_DEMO -> DriveOrigin.DEMO
            ACTION_AUTO -> DriveOrigin.CAR
            ACTION_MOTION -> DriveOrigin.MOTION
            ACTION_PRACTICE, ACTION_PRACTICE_DEMO -> DriveOrigin.PRACTICE
            // Restarted by Android after it killed the app: the drive keeps what started it.
            null -> UserSettings.rememberedOrigin(this)?.takeIf { intent == null && it != DriveOrigin.DEMO } ?: DriveOrigin.HAND
            else -> DriveOrigin.HAND
        }
        demo = origin == DriveOrigin.DEMO || intent?.action == ACTION_PRACTICE_DEMO
        // Picked up again by Android, a drive that did drive shows at once: it may stand in a jam now.
        hidden = pause == null && origin == DriveOrigin.MOTION && (intent != null || UserSettings.rememberedHidden(this))
        seenFromAfar = intent?.getBooleanExtra(EXTRA_AFAR, false) == true
        createChannel()
        val foreground = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        }
        if (foreground.isFailure) {
            // Android refused a start from the background (car connected while the phone was idle, or
            // a drive it had killed itself).
            Log.w("Zenith", "foreground start", foreground.exceptionOrNull())
            when {
                pause != null -> Unit
                intent == null -> sayStopped()
                origin == DriveOrigin.CAR -> CarLink.notifyTapToStart(this)
                origin == DriveOrigin.MOTION -> CarLink.notifyTapToStart(this, "En voiture ?")
                else -> Unit
            }
            stopSelf()
            return START_NOT_STICKY
        }
        started = true
        tripStats = pause?.trip ?: zenith.core.TripStats()
        current = this
        CarLink.cancelTapToStart(this)
        Fluid.init(this, opening = false)
        // A simulated drive is never picked up again by Android: nothing to remember.
        UserSettings.rememberOrigin(this, origin.takeIf { !demo }, hidden)
        ducker = AudioDucker(this)
        sounds = AlertSounds(this, ducker, volumes).also { AlertSounds.drive = it }
        // The phone silenced for the practice (not its simulated drive, tried at home); any other
        // drive first puts back what a practice that ended badly (a crash) left silenced.
        if (practice && !demo) PracticeSilence.apply(this) else PracticeSilence.restore(this)
        if (hidden) {
            DriveState.waiting(true)
        } else {
            shownSinceMs = SystemClock.elapsedRealtime()
            Fluid.driveStarted()
            DriveState.started(origin, demo, tripStats)
            // The practice: no volume raised, no music bar (nor its Canvas).
            if (!practice) {
                volumes.raise(AudioManager.STREAM_MUSIC)
                NowPlaying.start(this)
            }
        }
        if (demo) startDemo(pause?.demoNext ?: 0) else startLive(pause?.recording.orEmpty())
        if (pause != null) {
            UserSettings.savePause(this, null)
            Motion.sync(this)
        }
        session.practice = practice
        // Started by the car (or a drive picked up again): the small window opens at once over
        // whatever is in front. Started by the riding: once the GPS confirms it ([reveal]).
        if (pause == null && !hidden && (origin == DriveOrigin.MOTION || origin == DriveOrigin.CAR)) MainActivity.openSmallWindow(this)
        if (!hidden) remindUpdate()
        scope.launch {
            UserSettings.state.collect {
                session.profile = it.profile
                if (!it.lowerMusic) ducker.roadMusic(false)
            }
        }
        // Too fast near a radar: asked ten times a second, so the rhythm does not hang on the GPS rate;
        // the rest of the time, nothing wakes the phone for it.
        scope.launch {
            danger.collectLatest { radar ->
                if (radar == null) dangerBeeps.belowThreshold(SystemClock.elapsedRealtime())
                while (radar != null) {
                    dangerBeep(radar)
                    delay(DangerBeeps.TICK_MS)
                }
            }
        }
        // What the drive costs, for « Relevé de fluidité ».
        scope.launch {
            while (true) {
                Fluid.battery(batteryPercent(), charging())
                delay(BATTERY_EVERY_MS)
            }
        }
        return if (demo) START_NOT_STICKY else START_STICKY
    }

    /**
     * The drive Android had killed does not go on: the driver would believe the alerts still on. Not
     * for one that was still hidden (nobody knew of it).
     */
    private fun sayStopped() {
        val was = UserSettings.rememberedOrigin(this)
        val shown = was != null && !UserSettings.rememberedHidden(this)
        UserSettings.rememberOrigin(this, null)
        if (shown) CarLink.notifyStopped(this, practice = was == DriveOrigin.PRACTICE)
    }

    /**
     * The hidden drive is confirmed: the car moves, or [by] says who else started it now ("Démarrer"
     * touched, the car connected). It shows and sounds as any drive. Main thread.
     */
    private fun reveal(by: DriveOrigin = origin) {
        if (!hidden || destroyed) return
        hidden = false
        origin = by
        UserSettings.rememberOrigin(this, origin)
        shownSinceMs = SystemClock.elapsedRealtime()
        Fluid.driveStarted()
        DriveState.started(origin, demo, tripStats)
        volumes.raise(AudioManager.STREAM_MUSIC)
        NowPlaying.start(this)
        repostNotification()
        if (origin != DriveOrigin.HAND) MainActivity.openSmallWindow(this)
        remindUpdate()
    }

    /**
     * A drive that started by itself, its driver may never open Zenith: an update that waits is said
     * once, the car well under way and no radar near, and a notification stays at the arrival. The
     * drive itself goes on whatever the version: the alerts are never held back.
     */
    private fun remindUpdate() {
        if (demo || (origin != DriveOrigin.MOTION && origin != DriveOrigin.CAR)) return
        scope.launch {
            if (!UpdateNotice.due(this@DriveService)) return@launch
            updateWaits = true
            while (true) {
                delay(2_000)
                val s = DriveState.snapshot.value
                val alerting = sounds.speaking || s == null || s.alerts.isNotEmpty() || s.section != null
                if (UpdateReminder.calm(SystemClock.elapsedRealtime() - shownSinceMs, s?.speedKmh, alerting)) break
            }
            UpdateNotice.told(this@DriveService)
            if (UserSettings.state.value.voice) sounds.play(AlertTone.CHIME, UpdateReminder.spoken(Updater.late(this@DriveService)))
        }
    }

    private fun startLive(recording: String) {
        awake = runCatching {
            getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zenith:drive").apply {
                setReferenceCounted(false)
                acquire(AWAKE_MAX_MS)
            }
        }.getOrNull()
        val live = DriveData(this, scope)
        data = live
        roads = { live.network }
        DriveState.roads = roads
        session = DrivingSession({ live.network }, emptyList())
        session.keepIgnores(tripStats)
        recorder = TripRecorder(this, resume = recording)
        parking = ParkDetector(SystemClock.elapsedRealtime())
        if (hidden) {
            val from = SystemClock.elapsedRealtime()
            confirm = if (seenFromAfar) DriveConfirm(from, kmh = RideWatch.RIDE_KMH) else DriveConfirm(from)
        }
        watchWeather()
        scope.launch { live.status.collect(DriveState::data) }
        live.loadRadars { pack ->
            radarIndex = RadarIndex(pack.radars)
            zoneBoxes = pack.zones.map { it to BBox.of(it.points) }
            scope.launch(drive) {
                lastNearbyMs = 0L
                session.setRadars(pack.radars)
                session.setZones(pack.zones)
            }
        }
        val manager = getSystemService(LocationManager::class.java)
        // Road tiles around the last known position load while the GPS gets its first fix, and the
        // map shows it at once (a dot), as the big map apps do; the alerts wait for a real fix.
        runCatching {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.elapsedRealtimeNanos }
        }.getOrNull()?.let {
            val p = LatLon(it.latitude, it.longitude)
            live.ensureTiles(p)
            val ageMs = (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000
            if (Puck.lastKnownUsable(ageMs)) DriveState.lastKnown(p)
        }
        gpsStatus = GpsStatusWatcher(manager, DriveState::satellites).also { runCatching { it.start() } }
        // A device without a GPS chip (some head units) falls back to what it has, never crashes.
        val used = runCatching {
            val all = manager.allProviders
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { it in all }
        }.getOrNull() ?: LocationManager.GPS_PROVIDER
        provider = used
        locationOff = runCatching { !manager.isProviderEnabled(used) }.getOrDefault(false)
        // Nothing can prove the car moves: the waiting notification says what to turn on.
        if (hidden && locationOff) repostNotification()
        locate(screenOn = runCatching { getSystemService(PowerManager::class.java).isInteractive }.getOrDefault(true))
        runCatching {
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        // Tunnel: no fix for 2.5 s → the car keeps moving along the road (DrivingSession.coast).
        // No fix and no estimate either: "GPS perdu" instead of a frozen speed ([GpsLoss]).
        scope.launch(drive) {
            while (true) {
                delay(1_000)
                val now = SystemClock.elapsedRealtime()
                // Started by itself and never drove: it ends without a trace ([DriveConfirm]).
                if (hidden && confirm?.expired(now) == true) endByItself(falseStart = true)
                val silence = now - lastFixElapsedMs
                var coasting = false
                if (lastFixElapsedMs > 0 && silence > 2_500) {
                    guarded {
                        session.coast(lastFixTimeMs + silence)?.let {
                            coasting = true
                            show(it)
                        }
                    }
                }
                val signal = lastSignalMs
                // GPS quiet for a few seconds: ask the network where the phone is meanwhile.
                if (signal > 0 && now - signal > ROUGH_AFTER_MS) listenRough(true)
                val roughAge = lastRoughMs.takeIf { it > 0 }?.let { now - it }
                val outage = when {
                    // Not a drive yet: nothing to say of its GPS.
                    hidden -> null
                    locationOff -> GpsOutage.OFF
                    signal == 0L -> GpsOutage.NEVER.takeIf { GpsLoss.never(now - shownSinceMs) }
                    GpsLoss.lost(now - signal, coasting, lastSignalKmh, roughAge) -> GpsOutage.LOST
                    else -> null
                }
                showOutage(outage)
                // A loss that lasts is also heard: a phone in a pocket shows nothing ([GpsLossVoice]).
                gpsVoice.step(lost = outage == GpsOutage.LOST, off = outage == GpsOutage.OFF, nowMs = now, never = outage == GpsOutage.NEVER)
                    ?.let(::sayOutage)
                if (parking?.onSilence(now) == true) endByItself()
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = locate(screenOn = intent.action == Intent.ACTION_SCREEN_ON)
    }

    /**
     * Listens to the position: with the screen on, as fast as the receiver goes (1 Hz on most phones,
     * more on some), the big number follows the car; with it off, once a second, the pace of the alerts.
     * Asked again, the new request takes the place of the one before.
     */
    private fun locate(screenOn: Boolean) {
        val used = provider ?: return
        runCatching {
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(used, if (screenOn) 0L else SCREEN_OFF_EVERY_MS, 0f, this, Looper.getMainLooper())
        }.onFailure { Log.e("Zenith", "location updates", it) }
    }

    /** "GPS perdu", "GPS introuvable" or "Localisation désactivée" on screen and in the notification, or back to normal; any thread. */
    private fun showOutage(outage: GpsOutage?) {
        if (destroyed || DriveState.gpsOutage.value == outage) return
        DriveState.gpsOutage(outage)
        // The speed shows what it shows before the first fix, not the last one frozen.
        if (outage != null) {
            DriveState.liveSpeed(null)
            if (::ducker.isInitialized) ducker.roadMusic(false)
        }
        repostNotification()
    }

    /** Chime then "GPS perdu, plus d'alertes" (or its return), if the driver wants to hear it. */
    private fun sayOutage(say: GpsLossVoice.Say) {
        if (destroyed || hidden || practice || !UserSettings.state.value.sayGps) return
        sounds.play(AlertTone.CHIME, say.text)
        explain(SoundNote.of(say))
    }

    /** Rain mode from the weather: checked every 10 minutes at the car's position (rounded to ~10 km), spoken when it changes. */
    private fun watchWeather() {
        var rain = RainDetector()
        scope.launch(Dispatchers.IO) {
            var lastReportMs = SystemClock.elapsedRealtime()
            while (true) {
                val s = UserSettings.state.value
                val p = DriveState.snapshot.value?.position
                // Setting turned off while it rained: the limits come back at once, not at the next drive.
                if (!s.autoRain && s.raining) UserSettings.update(this@DriveService) { it.copy(raining = false) }
                // Off, the detector starts over: turned back on under a dry sky, no "Pluie" from the old rain.
                if (!s.autoRain) rain = RainDetector()
                // The same report draws the sky on screen ([SkyWatch]), even with the rain limits off.
                if (p == null || (!s.autoRain && !s.weatherFx)) {
                    delay(20_000)
                    continue
                }
                val now = runCatching { Weather.parse(httpGet(Weather.url(p))) }
                    .onFailure { Log.w("Zenith", "weather", it) }.getOrNull()
                // The drive ended while the weather was being read: nothing to change any more.
                if (destroyed) return@launch
                now?.let(SkyWatch::report)
                if (now != null) lastReportMs = SystemClock.elapsedRealtime()
                // No network for long: the rain limits go back to normal, quietly (the sky is unknown).
                if (now == null && rain.forget(lastReportMs, SystemClock.elapsedRealtime()) && s.raining) {
                    UserSettings.update(this@DriveService) { it.copy(raining = false) }
                }
                if (now != null && s.autoRain) {
                    val raining = rain.report(now)
                    if (raining != s.raining) {
                        UserSettings.update(this@DriveService) { it.copy(raining = raining) }
                        // The practice says nothing: the lower limits are enough.
                        if (!practice) {
                            sounds.play(AlertTone.CHIME, RainDetector.spoken(raining))
                            explain(SoundNote.rain(raining))
                        }
                    }
                }
                delay(if (now != null) WEATHER_EVERY_MS else 2 * 60_000L)
            }
        }
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Hidden demo: replays [DemoDrive] in real time through the same pipeline, then stops. */
    private fun startDemo(next: Int) {
        val scenario = DemoDrive.load()
        SkyWatch.demo(true)
        roads = { scenario.network }
        DriveState.roads = roads
        session = DrivingSession(scenario.network, scenario.radars, zones = scenario.zones)
        session.keepIgnores(tripStats, scenario.radars)
        radarIndex = RadarIndex(scenario.radars)
        zoneBoxes = scenario.zones.map { it to BBox.of(it.points) }
        scope.launch(drive) {
            val t0 = System.currentTimeMillis() - next * 1_000L
            demoNext = next
            for ((index, fix) in scenario.fixes.withIndex()) {
                val at = t0 + fix.timeMs
                if (index < next) {
                    // Rebuild the road and active alerts off screen without replaying old sounds.
                    session.process(fix.copy(timeMs = at))
                    continue
                }
                delay((at - System.currentTimeMillis()).coerceAtLeast(0))
                process(fix.copy(timeMs = at))
                demoNext = index + 1
            }
            delay(3_000)
            stopSelf()
        }
    }

    // Android 10 and older call these, which only have default bodies since Android 11: without
    // them the first GPS status change throws AbstractMethodError and the app crashes at Start.
    @Deprecated("Called by Android 10 and older only")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    /** Back on: "GPS perdu" until the first fix, which puts everything back. */
    override fun onProviderEnabled(provider: String) {
        if (provider != this.provider) return
        locationOff = false
        if (hidden) repostNotification()
    }

    /** The location turned off on the phone: said at once, not after the silence of a lost GPS. */
    override fun onProviderDisabled(provider: String) {
        if (provider != this.provider) return
        locationOff = true
        showOutage(GpsOutage.OFF)
    }

    override fun onLocationChanged(location: Location) {
        if (destroyed) return
        val fix = location.toFix()
        fixClockOffsetMs = location.elapsedRealtimeNanos / 1_000_000L - fix.timeMs
        lastSignalMs = SystemClock.elapsedRealtime()
        locationOff = false
        if (roughOn) listenRough(false)
        if (DriveState.gpsOutage.value != null) showOutage(null)
        if (hidden) {
            val speedKmh = if (location.hasSpeed()) location.speed * 3.6 else null
            val accuracyM = if (location.hasAccuracy()) location.accuracy.toDouble() else null
            if (confirm?.onFix(SystemClock.elapsedRealtime(), fix.position, speedKmh, accuracyM) == true) reveal()
        }
        // The big number first, from this very fix: no wait for the road horizon on the drive thread.
        val shown = liveSpeed.update(fix, (DriveState.snapshot.value?.speedKmh ?: 0) / 3.6)
        lastSignalKmh = shown
        DriveState.liveSpeed(shown)
        DriveState.snapshot.value?.let(::updateDanger)
        // The receiver may give several fixes a second: the rest of the drive (map matching, alerts,
        // GPX, parking) keeps its pace of about one a second, which its rules are tuned for.
        // A clock that jumped back (receiver reset) restarts the pace rather than blocking it.
        if (!SpeedStabilizer.pipelineDue(fix.timeMs, lastPipelineFixMs)) return
        lastPipelineFixMs = fix.timeMs
        data?.ensureTiles(fix.position, fix.bearingDeg)
        val atMs = SystemClock.elapsedRealtime()
        queuedFixes.incrementAndGet()
        scope.launch(drive) {
            recorder?.add(fix)
            lastFixTimeMs = fix.timeMs
            lastFixElapsedMs = atMs
            // The drive thread fell behind (heavy road horizon): an older fix is skipped for the
            // newest, so the speed on screen never trails seconds behind the car.
            if (queuedFixes.decrementAndGet() == 0) process(fix)
            val s = DriveState.snapshot.value
            val roadClass = s?.road?.segment?.roadClass
            if (parking?.onFix(atMs, fix.position, s?.speedKmh, roadClass, charging()) == true) {
                endByItself()
            }
            if (vehicleExit.onFix(atMs, s?.speedKmh, roadClass)) stopSelf()
        }
    }

    /**
     * Battery saver: a drive started by hand ends by itself once over (car parked, walking away,
     * indoors without GPS). A drive started by the car ends when the car disconnects instead.
     * [falseStart]: a drive that started by itself and never drove ends whatever the setting.
     */
    private fun endByItself(falseStart: Boolean = false) {
        if (origin == DriveOrigin.CAR) return
        if (ending || !(falseStart || UserSettings.state.value.autoStop)) return
        ending = true
        Log.i("Zenith", "drive over: stopping by itself")
        stopSelf()
    }

    private fun batteryPercent(): Int? =
        runCatching { getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrNull()?.takeIf { it in 0..100 }

    private fun charging() = runCatching { getSystemService(BatteryManager::class.java).isCharging }.getOrDefault(false)

    /** Drive thread only. */
    private fun process(fix: GpsFix) = guarded { session.process(fix)?.let(::show) }

    /** The driver ignores this radar: its voice, its beeps and its island stop at once. Drive thread only. */
    private fun ignoreRadar(id: String) {
        val quiet = session.ignore(id) ?: return
        if (!destroyed) sounds.hush()
        show(quiet)
    }

    /** A failing step must not end the drive (nor crash the app, which could then no longer update). */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e("Zenith", "drive step", e)
        }
    }

    private fun show(snapshot: DriveSnapshot) {
        if (destroyed) return
        DriveState.update(snapshot)
        ducker.roadMusic(snapshot.lowerMusic && !hidden && !practice && UserSettings.state.value.lowerMusic)
        if (snapshot.timeMs - lastNearbyMs >= 3_000 || lastNearbyMs == 0L) {
            lastNearbyMs = snapshot.timeMs
            val around = BBox.around(snapshot.position, 4_000.0)
            val zones = zoneBoxes.filter { (_, b) ->
                b.minLat <= around.maxLat && b.maxLat >= around.minLat && b.minLon <= around.maxLon && b.maxLon >= around.minLon
            }.map { it.first }
            val patrols = roads()?.patrolled(snapshot.position, PATROLS_AROUND_M, System.currentTimeMillis())
                ?.map { it.points }.orEmpty()
            DriveState.nearby(radarIndex.currentNear(snapshot.position, 3_000.0, snapshot.timeMs), zones, patrols)
        }
        snapshot.events.forEach { announce(it, snapshot.section != null) }
        snapshot.practice?.buzzes?.forEach { Buzzer.play(this, it, UserSettings.state.value.buzzStrength) }
        updateDanger(snapshot)
        refreshNotification(snapshot)
    }

    private fun updateDanger(snapshot: DriveSnapshot) {
        if (destroyed || hidden || practice) return
        val speed = DriveState.liveSpeed.value ?: snapshot.speedKmh
        val early = UserSettings.state.value.earlySpeeding
        val radar = snapshot.alerts.firstOrNull { DangerBeeps.tooFast(it.limitKmh, speed, early) }
        danger.value = radar?.let {
            val offset = if (demo) SystemClock.elapsedRealtime() - System.currentTimeMillis() else fixClockOffsetMs
            Danger(it.radar.id, snapshot.timeMs + offset, it.distanceM, (speed ?: 0) / 3.6)
        }
        if (radar == null) sounds.stopBeep()
    }

    /** Tone first, then the spoken text right after it; what is heard is the driver's choice (core [Announcer.plan]). */
    private fun announce(event: AlertEvent, inSection: Boolean) {
        // Stopped on the main thread while this step ran: nothing more is said. Hidden: not a drive
        // yet. The practice: never a sound, its vibrations come from the snapshot.
        if (destroyed || hidden || practice) return
        val plan = Announcer.plan(event, UserSettings.state.value.announce, inSection) ?: return
        sounds.play(plan.cue, plan.text, plan.urgent)
        explain(plan.note)
    }

    /** Briefly explain a cue even when the voice is on ([SoundNote]). Any thread. */
    private fun explain(note: SoundNote?) {
        if (note == null) return
        noteJob?.cancel()
        DriveState.note(note)
        noteJob = scope.launch {
            delay(SoundNote.SHOWN_MS)
            DriveState.note(null)
        }
    }

    /** Like Coyote: while over the limit near a radar, beeps get faster and clearer as it gets closer ([DangerBeeps]). */
    private fun dangerBeep(radar: Danger) {
        if (destroyed || hidden || practice) return
        if (!UserSettings.state.value.dangerBeeps || sounds.speaking) return // never over the voice
        dangerBeeps.next(SystemClock.elapsedRealtime(), radar.seenMs, radar.distanceM, radar.speedMps, radar.id)?.let(sounds::beep)
    }

    /** Main thread. Silence even a beep already playing before the activity goes away. */
    private fun pauseDrive() {
        destroyed = true
        UiSound.hush()
        sounds.shutdown()
        ducker.shutdown()
        UserSettings.savePause(this, DriveState.pause(recorder?.name.orEmpty(), demoNext))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (current === this) current = null
        destroyed = true
        runCatching { awake?.release() }
        awake = null
        scope.cancel()
        volumes.restore()
        if (started) {
            Fluid.driveEnded(this, real = !demo)
            if (!demo) {
                runCatching { unregisterReceiver(screenReceiver) }
                runCatching { getSystemService(LocationManager::class.java).removeUpdates(this) }
            }
            listenRough(false)
            runCatching { gpsStatus?.stop() }
            val trip = recorder
            // After the pending fixes, on the drive thread that owns the recorder. A step that was
            // already past its checks may have posted the notification again: it goes with the drive.
            driveExecutor.execute {
                trip?.close()
                if (current == null) {
                    runCatching { getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
                }
            }
            AlertSounds.drive = null
            sounds.shutdown()
            ducker.shutdown()
            NowPlaying.stop()
            if (practice && !demo) PracticeSilence.restore(this)
            // In front, its window says it.
            if (updateWaits && UserSettings.paused.value == null && !MainActivity.inFront) {
                UpdateNotice.told(this)
                UpdateNotice.post(this)
            }
        }
        driveExecutor.shutdown()
        // The next drive starts from the weather again, not from this drive's rain.
        if (started && !demo) UserSettings.update(this) { it.copy(raining = false) }
        if (started) UserSettings.rememberOrigin(this, null)
        if (demo) SkyWatch.demo(false)
        DriveState.stopped()
        // The phone rests here now: the next ride is seen from this place.
        if (started) {
            if (UserSettings.paused.value != null) Motion.sync(this) else Motion.rest(this)
        }
        super.onDestroy()
    }

    /**
     * Updates the notification when speed, limit or next radar changes, at most every 2 s, and
     * re-posts it every 30 s anyway so it comes back if it was dismissed. Its « Ignorer » comes,
     * goes and changes radar at once.
     */
    private fun refreshNotification(s: DriveSnapshot) {
        val key = Triple(s.speedKmh, s.limitKmh, listOfNotNull(sectionText(s), nextRadarText(s), zoneText(s), "patrol".takeIf { s.patrol }, s.practice?.next?.label).joinToString())
        val stale = s.timeMs - lastNotifiedAtMs >= 30_000
        val button = s.alerts.firstOrNull()?.radar?.id to s.ignored?.id
        val pressed = button != lastButton
        lastButton = button
        if (!stale && !pressed && (key == lastNotified || s.timeMs - lastNotifiedAtMs < 2_000)) return
        lastNotified = key
        lastNotifiedAtMs = s.timeMs
        // The drive may have ended meanwhile: never a notification left behind, attached to nothing.
        if (destroyed) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(s))
    }

    private fun repostNotification() {
        if (destroyed) return
        lastNotified = null
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(DriveState.snapshot.value)) }
    }

    private fun notification(s: DriveSnapshot?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, DriveService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val reshow = PendingIntent.getService(
            this, 3, Intent(this, DriveService::class.java).setAction(ACTION_RESHOW), PendingIntent.FLAG_IMMUTABLE,
        )
        if (hidden) {
            // Waiting for the road: a quiet line, gone by itself if the car never moves.
            return NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (locationOff) "Active la position du téléphone" else "Zenith attend que la voiture roule")
                .setContentText(if (locationOff) "Sans elle, Zenith ne peut pas démarrer seul" else "Rien ne s'affiche tant que tu ne roules pas")
                .setContentIntent(open)
                .addAction(0, "Arrêter", stop)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .build()
        }
        if (practice) {
            // The practice: what it is and what comes next (no distance: refreshed every 2 s at most).
            val next = s?.practice?.next
            return NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (demo) "Entraînement au permis · trajet simulé" else "Entraînement au permis · son coupé")
                .setContentText(next?.let { "Ensuite : ${it.label}" } ?: "Le téléphone vibre avant chaque carrefour")
                .setContentIntent(open)
                .setDeleteIntent(reshow)
                .addAction(0, "Arrêter", stop)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .build()
        }
        val outage = DriveState.gpsOutage.value
        // No position now: no speed either, the last one would read as live.
        val speed = s?.speedKmh?.takeIf { outage == null }
        val limit = s?.limitKmh
        val next = s?.let(::nextRadarText)
        val title = when {
            outage != null -> "Zenith · ${outage.label}"
            demo && speed == null -> "Zenith · démo"
            speed == null -> "Zenith · recherche des satellites…"
            limit != null -> "$speed km/h · limite $limit"
            else -> "$speed km/h"
        }
        val zone = s?.let(::zoneText)
        val section = s?.let(::sectionText)
        val patrol = "Voiture radar possible sur cette route".takeIf { s?.patrol == true }
        val alert = s?.alerts?.firstOrNull()
        val ignored = s?.ignored?.takeIf { alert == null }?.let { Island.ignoredText(it.type) }
        val text = ignored ?: section ?: next ?: patrol ?: zone ?: s?.road?.segment?.name ?: "Aucun radar sur ta route pour l'instant"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(ignored, section, next, patrol, zone, s?.road?.segment?.name).joinToString("\n").ifEmpty { text }))
            .setContentIntent(open)
            .setDeleteIntent(reshow)
            .apply {
                if (alert != null) addAction(0, "Ignorer", ignoreIntent(this@DriveService, alert.radar.id))
                else if (ignored != null) addAction(0, "Annuler", ignoreIntent(this@DriveService, null))
            }
            .addAction(0, "Arrêter", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            // Android 16: shown as a live chip in the status bar with the current speed.
            .setRequestPromotedOngoing(true)
            .apply { speed?.let { setShortCriticalText("$it") } }
            .build()
    }

    /** "Radar fixe · 1,2 km", rounded to 100 m so the notification does not refresh every second. */
    private fun nextRadarText(s: DriveSnapshot): String? {
        val alert = s.alerts.firstOrNull()
        val next = s.upcoming
        val (label, distanceM) = when {
            alert != null -> alert.radar.type.label to alert.distanceM
            next != null -> next.radar.type.label to next.distanceM
            else -> return null
        }
        val km = "%.1f".format(distanceM / 1_000).replace('.', ',')
        return "$label · $km km"
    }

    /** "Tronçon : moyenne 67, limite 70 · encore 0,8 km", tenths of km so it changes rarely. */
    private fun sectionText(s: DriveSnapshot): String? = s.section?.let {
        "Tronçon : moyenne ${it.averageKmh.toInt()}, limite ${it.limitKmh} · encore ${"%.1f".format(it.remainingM / 1_000).replace('.', ',')} km"
    }

    /** Same compact distance as on the drive screen. */
    private fun zoneText(s: DriveSnapshot): String? =
        s.zone?.let { "Zone radar · ${zenith.core.Cockpit.zoneDistance(it.remainingM)}" }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Conduite", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        // Set and cleared on the main thread. The old recorder also checks it before removing a notice.
        @Volatile
        private var current: DriveService? = null
        private const val ACTION_RESUME = "zenith.app.RESUME"

        fun pause(): Boolean {
            val service = current?.takeIf { !it.destroyed && !it.practice && !it.hidden } ?: return false
            service.pauseDrive()
            return true
        }

        fun resume(context: Context) {
            if (UserSettings.paused.value == null || DriveState.running.value || !canLocate(context)) return
            ContextCompat.startForegroundService(context, Intent(context, DriveService::class.java).setAction(ACTION_RESUME))
        }

        private const val CHANNEL_ID = "drive"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "zenith.app.STOP"
        private const val ACTION_DEMO = "zenith.app.DEMO"
        private const val ACTION_AUTO = "zenith.app.AUTO"
        private const val ACTION_MOTION = "zenith.app.MOTION"
        private const val ACTION_PRACTICE = "zenith.app.PRACTICE"
        private const val ACTION_PRACTICE_DEMO = "zenith.app.PRACTICE_DEMO"
        /** GPS silent this long: the network position is asked for meanwhile ([listenRough]). */
        private const val ROUGH_AFTER_MS = 4_000L
        private const val ROUGH_EVERY_MS = 3_000L

        /** Between two positions with the screen off. */
        private const val SCREEN_OFF_EVERY_MS = 1_000L
        private const val BATTERY_EVERY_MS = 60_000L
        private const val ACTION_MOTION_EXIT = "zenith.app.MOTION_EXIT"
        private const val ACTION_RESHOW = "zenith.app.RESHOW"
        private const val ACTION_IGNORE = "zenith.app.IGNORE"
        private const val ACTION_RESTORE = "zenith.app.RESTORE"
        private const val EXTRA_RADAR = "radar"
        private const val EXTRA_AFAR = "afar"
        private const val WEATHER_EVERY_MS = 10 * 60_000L

        /** How far around the car the radar cars' roads are drawn on the map. */
        private const val PATROLS_AROUND_M = 3_000.0

        /** Longer than any drive: the wake lock never outlives a service killed without notice. */
        private const val AWAKE_MAX_MS = 12 * 3_600_000L

        /**
         * Without the location permission (taken back since) the service could only stop, and a
         * service asked in the foreground that stops before showing its notification crashes the
         * app: it is not started at all.
         */
        private fun canLocate(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** Started by hand: a pause of the automatic start (stop by hand earlier) is over. */
        fun start(context: Context) {
            if (!canLocate(context)) return
            UserSettings.resumeAutoStart(context)
            ContextCompat.startForegroundService(context, Intent(context, DriveService::class.java))
        }

        /**
         * A foreground service started from the background (car connected, head unit switched on)
         * gets no location on Android 11+ without the location "all the time": a drive without GPS.
         */
        fun locatesInBackground(context: Context): Boolean = Build.VERSION.SDK_INT < 30 || Motion.hasBackgroundLocation(context)

        /**
         * Car connected (paired Bluetooth): throws when Android forbids the background start, or
         * would give the drive no location; the caller then asks for a tap instead.
         */
        fun startAuto(context: Context) {
            if (UserSettings.paused.value != null) return
            if (DriveState.running.value || !canLocate(context)) return
            check(locatesInBackground(context)) { "no background location" }
            context.startForegroundService(Intent(context, DriveService::class.java).setAction(ACTION_AUTO))
        }

        /** Phone riding in a vehicle ([Motion]): throws when Android forbids the start. */
        fun startMotion(context: Context, seenFromAfar: Boolean) {
            if (UserSettings.paused.value != null) return
            if (DriveState.running.value || DriveState.waiting.value || !canLocate(context)) return
            context.startForegroundService(Intent(context, DriveService::class.java).setAction(ACTION_MOTION).putExtra(EXTRA_AFAR, seenFromAfar))
        }

        /** Phone out of the vehicle: ends a drive the activity recognition started, once slow. */
        fun motionExit(context: Context) {
            if (!DriveState.running.value && !DriveState.waiting.value) return
            runCatching { context.startService(Intent(context, DriveService::class.java).setAction(ACTION_MOTION_EXIT)) }
        }

        /** Car gone: ends the drive only if [origin] started it. */
        fun stopIfStartedBy(context: Context, origin: DriveOrigin) {
            if (DriveState.running.value && DriveState.origin.value == origin) stop(context)
        }

        /** The driving-test practice (Réglages > Entraînement au permis); no drive may run already. */
        fun startPractice(context: Context) {
            if (!canLocate(context) || DriveState.running.value || DriveState.waiting.value) return
            UserSettings.resumeAutoStart(context)
            ContextCompat.startForegroundService(context, Intent(context, DriveService::class.java).setAction(ACTION_PRACTICE))
        }

        /** The practice on the simulated drive, to feel its vibrations at home (the phone's sound untouched). */
        fun startPracticeDemo(context: Context) {
            if (!canLocate(context) || DriveState.running.value || DriveState.waiting.value) return
            ContextCompat.startForegroundService(context, Intent(context, DriveService::class.java).setAction(ACTION_PRACTICE_DEMO))
        }

        /** Hidden simulated drive, to see and hear the alerts without driving. */
        fun startDemo(context: Context) {
            if (!canLocate(context)) return
            ContextCompat.startForegroundService(context, Intent(context, DriveService::class.java).setAction(ACTION_DEMO))
        }

        /** Ignores the radar [id] for this drive ([DrivingSession.ignore]). */
        fun ignore(context: Context, id: String) = askIgnore(context, id)

        /** Takes the last [ignore] back. */
        fun restoreIgnored(context: Context) = askIgnore(context, null)

        private fun askIgnore(context: Context, id: String?) {
            if (DriveState.running.value) context.startService(ignoreAsk(context, id))
        }

        /** « Ignorer » the radar [id], null: « Annuler ». */
        private fun ignoreAsk(context: Context, id: String?) = Intent(context, DriveService::class.java)
            .setAction(if (id != null) ACTION_IGNORE else ACTION_RESTORE).putExtra(EXTRA_RADAR, id)

        /** The same, for the notification and the small window. */
        fun ignoreIntent(context: Context, id: String?): PendingIntent =
            PendingIntent.getService(context, 4, ignoreAsk(context, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun stop(context: Context) {
            context.stopService(Intent(context, DriveService::class.java))
        }
    }
}
