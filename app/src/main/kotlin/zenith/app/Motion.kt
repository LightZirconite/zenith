package zenith.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import zenith.core.LatLon
import zenith.core.RideWatch

/**
 * Automatic start without the car's Bluetooth: Google Play Services tell, at almost no battery
 * cost, when the phone starts or stops riding in a vehicle, even with Zenith closed. Android lets
 * a foreground service start on such an event, but its GPS then needs the location "all the
 * time". Registrations do not survive a reboot or an app update: [MotionBootReceiver] renews them.
 *
 * That word comes once a trip, late or never on some phones. So a fence is also kept around the
 * place where the phone rests: leaving it, the fence moves along, and two places far apart in little
 * time are a ride ([RideWatch]). Android allows a start on a fence's event too.
 */
object Motion {
    fun available(context: Context): Boolean = runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }.getOrDefault(false)

    /** Runtime permission for activity recognition (install-time before Android 10). */
    fun activityPermission(): String? = if (Build.VERSION.SDK_INT >= 29) Manifest.permission.ACTIVITY_RECOGNITION else null

    fun hasActivity(context: Context) = activityPermission()?.let { granted(context, it) } ?: true

    /** Location "all the time" (no separate permission before Android 10). */
    fun hasBackgroundLocation(context: Context) =
        granted(context, if (Build.VERSION.SDK_INT >= 29) Manifest.permission.ACCESS_BACKGROUND_LOCATION else Manifest.permission.ACCESS_FINE_LOCATION)

    fun ready(context: Context) = available(context) && hasActivity(context) && hasBackgroundLocation(context)

    /** Registers for vehicle enter / exit and the fence when the setting is on and everything is allowed, else unregisters. */
    @SuppressLint("MissingPermission")
    fun sync(context: Context) {
        UserSettings.init(context)
        if (!available(context)) return
        val client = ActivityRecognition.getClient(context)
        val events = pendingIntent(context)
        runCatching {
            if (wanted(context)) {
                val transitions = listOf(ActivityTransition.ACTIVITY_TRANSITION_ENTER, ActivityTransition.ACTIVITY_TRANSITION_EXIT).map {
                    ActivityTransition.Builder().setActivityType(DetectedActivity.IN_VEHICLE).setActivityTransition(it).build()
                }
                client.requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), events)
                    .addOnFailureListener { Log.w("Zenith", "activity transitions", it) }
            } else {
                client.removeActivityTransitionUpdates(events)
            }
        }.onFailure { Log.w("Zenith", "activity transitions", it) }
        rest(context)
    }

    private fun wanted(context: Context) = UserSettings.paused.value == null && UserSettings.state.value.motionWanted && hasActivity(context) && hasBackgroundLocation(context)

    /** The phone rests here until told otherwise: the fence goes around its last known place (a drive just over, Zenith opened, the phone switched on). */
    @SuppressLint("MissingPermission")
    fun rest(context: Context) {
        if (!available(context)) return
        if (!wanted(context)) {
            runCatching { LocationServices.getGeofencingClient(context).removeGeofences(fenceIntent(context)) }
            prefs(context).edit { remove(PLACE_KEY) }
            return
        }
        // A drive under way knows where it is: the fence comes back at its end.
        if (DriveState.running.value || DriveState.waiting.value) return
        val manager = context.getSystemService(LocationManager::class.java) ?: return
        runCatching {
            manager.allProviders.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.elapsedRealtimeNanos }
        }.getOrNull()?.let { fence(context, it) }
    }

    @SuppressLint("MissingPermission")
    private fun fence(context: Context, at: Location) {
        val request = GeofencingRequest.Builder()
            // Already outside (an old last known place): told at once, the fence comes to the phone.
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_EXIT)
            .addGeofence(
                Geofence.Builder()
                    .setRequestId(FENCE_ID)
                    .setCircularRegion(at.latitude, at.longitude, RideWatch.FENCE_M)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_EXIT)
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setNotificationResponsiveness(FENCE_EVERY_MS)
                    .build(),
            )
            .build()
        runCatching {
            LocationServices.getGeofencingClient(context).addGeofences(request, fenceIntent(context))
                .addOnFailureListener { Log.w("Zenith", "fence", it) }
        }.onFailure { Log.w("Zenith", "fence", it) }
        prefs(context).edit { putString(PLACE_KEY, "${at.latitude},${at.longitude},${timeOf(at)},${if (at.hasAccuracy()) at.accuracy else 0f}") }
    }

    /** When the phone was there, on the wall clock; the location's own time may come from the satellites. */
    private fun timeOf(at: Location): Long {
        val ago = if (at.elapsedRealtimeNanos > 0) (SystemClock.elapsedRealtimeNanos() - at.elapsedRealtimeNanos) / 1_000_000 else 0
        return System.currentTimeMillis() - ago.coerceAtLeast(0)
    }

    /** The phone left the place it rested at, now at [at]: it rides, or the fence follows it. */
    fun fenceLeft(context: Context, at: Location) {
        UserSettings.init(context)
        // Asked again meanwhile, or a drive under way: nothing to follow.
        if (!wanted(context) || DriveState.running.value || DriveState.waiting.value) return
        val before = prefs(context).getString(PLACE_KEY, null)?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 4 }
            ?.let { (lat, lon, ms, accuracy) -> RideWatch.Place(LatLon(lat, lon), ms.toLong(), accuracy) }
        val place = RideWatch.Place(
            LatLon(at.latitude, at.longitude),
            timeOf(at),
            if (at.hasAccuracy()) at.accuracy.toDouble() else null,
            if (at.hasSpeed()) at.speed * 3.6 else null,
        )
        // The end of the trip before was never told: a pause it left ("Arrêter") is over all the same.
        if (before != null && RideWatch.rested(before.ms, place.ms)) UserSettings.resumeAutoStart(context)
        fence(context, at)
        if (RideWatch.riding(place, before)) vehicleEntered(context, seenFromAfar = true)
    }

    /**
     * The phone started riding in a vehicle: start the drive, or ask for a tap if Android refuses.
     * [seenFromAfar]: known by the way done only ([RideWatch]).
     */
    fun vehicleEntered(context: Context, seenFromAfar: Boolean = false) {
        UserSettings.init(context)
        if (!UserSettings.state.value.motionWanted || DriveState.running.value || DriveState.waiting.value || !UserSettings.autoStartAllowed(context)) return
        val started = runCatching { DriveService.startMotion(context, seenFromAfar) }.isSuccess
        if (!started) CarLink.notifyTapToStart(context, "En voiture ?")
    }

    private fun prefs(context: Context) = context.getSharedPreferences("zenith_motion", Context.MODE_PRIVATE)

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Mutable: Play Services add the transition events to it. */
    private fun pendingIntent(context: Context): PendingIntent = mutable(context, 4, MotionReceiver::class.java)

    private fun fenceIntent(context: Context): PendingIntent = mutable(context, 5, FenceReceiver::class.java)

    private fun mutable(context: Context, code: Int, receiver: Class<out BroadcastReceiver>): PendingIntent = PendingIntent.getBroadcast(
        context,
        code,
        Intent(context, receiver),
        PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
    )

    private const val FENCE_ID = "rest"

    /** The fence is looked at no more often than this: a car is known a little later, the battery is spared. */
    private const val FENCE_EVERY_MS = 30_000

    /** Where the fence is and since when: latitude, longitude, time (ms), accuracy (m). */
    private const val PLACE_KEY = "fence_place"
}

/** Vehicle enter / exit events from Play Services. */
class MotionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val now = SystemClock.elapsedRealtimeNanos()
        val events = ActivityTransitionResult.extractResult(intent)?.transitionEvents.orEmpty()
            .filter { it.activityType == DetectedActivity.IN_VEHICLE }.sortedBy { it.elapsedRealTimeNanos }
        // The trip is over, even told late: a stop by hand during it no longer holds the automatic start.
        events.lastOrNull { it.transitionType == ActivityTransition.ACTIVITY_TRANSITION_EXIT }
            ?.let { UserSettings.tripEnded(context, System.currentTimeMillis() - (now - it.elapsedRealTimeNanos) / 1_000_000) }
        val last = events.lastOrNull() ?: return
        val age = now - last.elapsedRealTimeNanos
        when (last.transitionType) {
            // Late too (the phone asleep, a registration just made): the phone still rides, and the
            // drive stays hidden until the GPS proves it.
            ActivityTransition.ACTIVITY_TRANSITION_ENTER -> if (age < ENTER_MAX_AGE_NS) Motion.vehicleEntered(context)
            ActivityTransition.ACTIVITY_TRANSITION_EXIT -> {
                if (age < EXIT_MAX_AGE_NS) DriveService.motionExit(context)
                // A fence lost meanwhile (location turned off, phone just switched on) is put back.
                Motion.rest(context)
            }
        }
    }

    private companion object {
        const val ENTER_MAX_AGE_NS = 20 * 60 * 1_000_000_000L
        const val EXIT_MAX_AGE_NS = 3 * 60 * 1_000_000_000L
    }
}

/** The phone left the fence around the place it rested at ([Motion.fenceLeft]). */
class FenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        // The location was turned off: Play Services dropped the fence, put back at the next opening or drive.
        if (event.hasError()) {
            Log.w("Zenith", "fence: ${event.errorCode}")
            return
        }
        if (event.geofenceTransition == Geofence.GEOFENCE_TRANSITION_EXIT) event.triggeringLocation?.let { Motion.fenceLeft(context, it) }
    }
}

/** Renews the activity recognition registration after a reboot or an update of Zenith; opens Zenith again after an update. */
class MotionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Motion.sync(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) HeadUnit.booted(context)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updater.replaced(context)
    }
}

/**
 * A car head unit (Android with no telephony, the author's Android 10 radio) starts with the
 * ignition: its boot is the car starting, so the drive starts with it (setting "Démarrage
 * automatique"). Treated as a car start: it ends when the unit goes off, never by the parking
 * detector. A phone never starts a drive at boot.
 */
object HeadUnit {
    fun isHeadUnit(context: Context): Boolean = !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    fun booted(context: Context) {
        if (!isHeadUnit(context)) return
        UserSettings.init(context)
        if (!UserSettings.state.value.autoStart) return
        // The ignition is a new trip: an "Arrêter" of the trip before no longer holds the start.
        UserSettings.resumeAutoStart(context)
        val started = runCatching { DriveService.startAuto(context) }.isSuccess
        if (!started) CarLink.notifyTapToStart(context, "Contact mis")
    }
}
