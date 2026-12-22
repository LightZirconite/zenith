package zenith.app

import android.content.Context
import android.media.AudioManager
import android.util.Log
import zenith.core.DriveVolume

/**
 * Alerts must be heard: a volume set low goes up for the drive and back where it was at the end,
 * unless the driver set it meanwhile ([DriveVolume]). The media volume at the start; the alarm one
 * the first time an alert goes out by the phone's own speaker ([AlertSounds]).
 */
class DriveVolumes(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    /** Stream → its level before, and the one Zenith set; null: looked at, high enough. */
    private val raised = mutableMapOf<Int, Pair<Int, Int>?>()

    @Synchronized
    fun raise(stream: Int) {
        if (stream in raised || !UserSettings.state.value.raiseVolume) return
        raised[stream] = null
        runCatching {
            if (audio.isVolumeFixed) return
            val now = audio.getStreamVolume(stream)
            val target = DriveVolume.raiseTo(now, audio.getStreamMaxVolume(stream)) ?: return
            audio.setStreamVolume(stream, target, 0)
            raised[stream] = now to target
        }.onFailure { Log.w("Zenith", "raise volume", it) }
    }

    @Synchronized
    fun restore() {
        for ((stream, levels) in raised) {
            val (before, raisedTo) = levels ?: continue
            runCatching {
                DriveVolume.restoreTo(before, raisedTo, audio.getStreamVolume(stream))?.let { audio.setStreamVolume(stream, it, 0) }
            }.onFailure { Log.w("Zenith", "restore volume", it) }
        }
        raised.clear()
    }
}
