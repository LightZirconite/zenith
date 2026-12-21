package zenith.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import zenith.core.DriveVolume

/**
 * The phone silenced for the driving-test practice ("ça coupe tout"): the media volume to zero
 * (music, videos, Zenith's own sounds), then the ringer and the notifications: with the "Ne pas
 * déranger" access, Do Not Disturb letting only the alarms through (the practice's vibrations are
 * given as an alarm's, [Buzzer]); without it, the ringer on vibrate (Android refuses silent to an
 * app without that access). The alarm clock's own volume is never touched: a morning alarm must
 * never be lost to a practice left on.
 *
 * What was there before is written down first and put back at the stop; after a crash or a
 * restart, at the next opening of Zenith or the next drive ([restore]). A volume or a ringer the
 * driver changed meanwhile is theirs and stays ([DriveVolume.restoreTo]).
 */
object PracticeSilence {
    private const val PREFS = "zenith_practice"
    private const val ON = "silenced"
    private const val MEDIA = "media_before"
    private const val RINGER = "ringer_before"
    private const val FILTER = "filter_before"
    private const val NONE = Int.MIN_VALUE

    /** Whether Zenith may turn "Ne pas déranger" on and off (Android's notification policy access). */
    fun policyAccess(context: Context): Boolean =
        runCatching { context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted }.getOrDefault(false)

    /** Android's list of the apps allowed to change "Ne pas déranger". */
    fun accessIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    /** Silences the phone. Called again for the same practice (picked up by Android), it keeps what was there before. */
    @Synchronized
    fun apply(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(ON, false)) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val notifications = context.getSystemService(NotificationManager::class.java)
        val access = policyAccess(context)
        val media = runCatching {
            audio.getStreamVolume(AudioManager.STREAM_MUSIC).takeIf { !audio.isVolumeFixed && it > 0 }
        }.getOrNull()
        val filter = if (access) {
            runCatching { notifications.currentInterruptionFilter.takeIf { it != NotificationManager.INTERRUPTION_FILTER_ALARMS } }.getOrNull()
        } else {
            null
        }
        val ringer = if (!access) {
            runCatching { audio.ringerMode.takeIf { it == AudioManager.RINGER_MODE_NORMAL } }.getOrNull()
        } else {
            null
        }
        // Written down before anything changes: a crash in between still finds what to put back.
        prefs.edit(commit = true) {
            putBoolean(ON, true)
            putInt(MEDIA, media ?: NONE)
            putInt(FILTER, filter ?: NONE)
            putInt(RINGER, ringer ?: NONE)
        }
        if (media != null) {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }.onFailure { Log.w("Zenith", "practice media", it) }
        }
        if (filter != null) {
            runCatching { notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS) }
                .onFailure { Log.w("Zenith", "practice do not disturb", it) }
        }
        if (ringer != null) {
            runCatching { audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE }.onFailure { Log.w("Zenith", "practice ringer", it) }
        }
    }

    /** Puts back what [apply] changed, if anything is left to put back. */
    @Synchronized
    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(ON, false)) return
        val audio = context.getSystemService(AudioManager::class.java)
        val notifications = context.getSystemService(NotificationManager::class.java)
        prefs.getInt(MEDIA, NONE).takeIf { it != NONE }?.let { before ->
            runCatching {
                DriveVolume.restoreTo(before, 0, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
                    ?.let { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
            }.onFailure { Log.w("Zenith", "practice media back", it) }
        }
        prefs.getInt(RINGER, NONE).takeIf { it != NONE }?.let { before ->
            runCatching { DriveVolume.restoreTo(before, AudioManager.RINGER_MODE_VIBRATE, audio.ringerMode)?.let { audio.ringerMode = it } }
                .onFailure { Log.w("Zenith", "practice ringer back", it) }
        }
        // Always put back: on Android 15 and later this only ends Zenith's own "Ne pas déranger",
        // never one the driver turned on meanwhile.
        prefs.getInt(FILTER, NONE).takeIf { it in VALID_FILTERS }?.let { before ->
            runCatching { if (notifications.currentInterruptionFilter != before) notifications.setInterruptionFilter(before) }
                .onFailure { Log.w("Zenith", "practice do not disturb back", it) }
        }
        prefs.edit(commit = true) { clear() }
    }

    private val VALID_FILTERS = NotificationManager.INTERRUPTION_FILTER_ALL..NotificationManager.INTERRUPTION_FILTER_ALARMS
}
