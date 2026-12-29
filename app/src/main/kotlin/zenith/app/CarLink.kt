package zenith.app

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat

/**
 * Automatic start in the car: the car's Bluetooth is paired with Zenith through Android's
 * companion device screen (no Bluetooth permission needed), then Android tells Zenith when the
 * car connects or disconnects. Android 13+.
 */
object CarLink {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 33

    /** Shows Android's device picker through [launch]; [onPaired] gets the chosen car. */
    @RequiresApi(33)
    fun pair(context: Context, launch: (IntentSender) -> Unit, onPaired: (AssociationInfo) -> Unit, onError: (String) -> Unit) {
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().build())
            .setSingleDevice(false)
            .build()
        val cdm = context.getSystemService(CompanionDeviceManager::class.java)
        cdm.associate(request, context.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = launch(intentSender)

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                observe(context, associationInfo)
                onPaired(associationInfo)
            }

            override fun onFailure(error: CharSequence?) = onError(error?.toString() ?: "association refusée")
        })
    }

    /** Asks Android to report the car's connections to [CarPresenceService]. */
    @RequiresApi(33)
    @SuppressLint("MissingPermission")
    fun observe(context: Context, info: AssociationInfo) {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= 36) {
                cdm.startObservingDevicePresence(ObservingDevicePresenceRequest.Builder().setAssociationId(info.id).build())
            } else {
                @Suppress("DEPRECATION")
                info.deviceMacAddress?.toString()?.let(cdm::startObservingDevicePresence)
            }
        }.onFailure { Log.w("Zenith", "car presence", it) }
    }

    @RequiresApi(33)
    fun unpair(context: Context, associationId: Int) {
        runCatching { context.getSystemService(CompanionDeviceManager::class.java).disassociate(associationId) }
            .onFailure { Log.w("Zenith", "car unpair", it) }
    }

    /**
     * The car connected: start the drive, or ask for a tap when Android forbids a background start
     * or would give it no GPS (location "all the time" missing, [DriveService.locatesInBackground]).
     * The car itself says a new trip starts: what "Arrêter" had paused is over.
     */
    fun carConnected(context: Context) {
        UserSettings.init(context)
        if (!UserSettings.state.value.autoStart) return
        UserSettings.resumeAutoStart(context)
        val started = runCatching { DriveService.startAuto(context) }.isSuccess
        if (!started) notifyTapToStart(context)
    }

    fun carDisconnected(context: Context) {
        UserSettings.resumeAutoStart(context)
        DriveService.stopIfStartedBy(context, DriveOrigin.CAR)
    }

    /** Fallback notification: one tap starts the drive. */
    fun notifyTapToStart(context: Context, title: String = "Voiture connectée") =
        notify(context, title, "Touche pour démarrer Zenith", start = true)

    /**
     * The drive under way ended without the driver (crash, killed by Android and not allowed back):
     * one tap takes it up again. The practice is only opened: its start is in the settings.
     */
    fun notifyStopped(context: Context, practice: Boolean) = if (practice) {
        notify(context, "L'entraînement s'est arrêté", "Zenith ne vibre plus. Touche pour l'ouvrir", start = false, STOPPED_FOR_MS)
    } else {
        notify(context, "Zenith s'est arrêté, plus d'alertes", "Touche pour reprendre la conduite", start = true, STOPPED_FOR_MS)
    }

    /** [start]: the tap starts a drive; [forMs]: the notification goes by itself after that. */
    private fun notify(context: Context, title: String, text: String, start: Boolean, forMs: Long = 0) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Voiture", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(
            context, 2, Intent(context, MainActivity::class.java).apply { if (start) action = MainActivity.ACTION_START_DRIVE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .apply { if (forMs > 0) setTimeoutAfter(forMs) }
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun cancelTapToStart(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)

    private const val CHANNEL_ID = "car"
    private const val NOTIFICATION_ID = 2

    /** A drive that stopped is worth taking up again during its trip, not the next day. */
    private const val STOPPED_FOR_MS = 60 * 60_000L
}

/** Woken by Android when the paired car connects or disconnects. */
@RequiresApi(33)
class CarPresenceService : CompanionDeviceService() {
    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED, DevicePresenceEvent.EVENT_BLE_APPEARED -> CarLink.carConnected(this)
            DevicePresenceEvent.EVENT_BT_DISCONNECTED, DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> CarLink.carDisconnected(this)
        }
    }

    @Deprecated("Replaced by onDevicePresenceEvent on Android 16")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < 36) CarLink.carConnected(this)
    }

    @Deprecated("Replaced by onDevicePresenceEvent on Android 16")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < 36) CarLink.carDisconnected(this)
    }
}
