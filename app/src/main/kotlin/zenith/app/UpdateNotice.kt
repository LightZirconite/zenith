package zenith.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import zenith.core.UpdateReminder

/**
 * The update told to whoever never opens Zenith, because it starts by itself in the car: the drive
 * says it aloud (DriveService), and leaves a notification at the arrival; a tap on it installs. Zenith
 * posts it itself, no server is involved. When: [UpdateReminder].
 */
object UpdateNotice {
    private const val CHANNEL_ID = "update"
    private const val NOTIFICATION_ID = 4
    private const val KEY_REMINDED = "update_reminded"

    private fun prefs(context: Context) = context.getSharedPreferences("zenith", Context.MODE_PRIVATE)

    /** A version waits, and the driver was not told a moment ago. */
    suspend fun due(context: Context): Boolean =
        Updater.waiting(context) && UpdateReminder.reminds(Updater.late(context), prefs(context).getLong(KEY_REMINDED, 0), System.currentTimeMillis())

    /** Told now. */
    fun told(context: Context) = prefs(context).edit { putLong(KEY_REMINDED, System.currentTimeMillis()) }

    /** At the arrival. */
    fun post(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Mises à jour", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 4, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(UpdateReminder.noticeTitle(Updater.late(context)))
            .setContentText(UpdateReminder.NOTICE_TEXT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    /** Zenith is open: its window takes over. */
    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
}
