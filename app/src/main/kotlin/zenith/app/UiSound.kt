package zenith.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import zenith.core.Loudness
import java.io.File
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.concurrent.thread

/**
 * The sounds under the finger, of the same family as the alerts (`sounds/ui`, made by
 * `scripts/sounds.py`), played by a [SoundPool]: short electric notes and air, each with a soft
 * attack, never a click. Every press also gives a light tick of the phone's touch feedback (its own
 * setting decides). On the media volume, like the flight: the system sounds' volume is silent on
 * vibrate. No audio focus, the music is never touched. Setting "Sons des boutons".
 */
object UiSound {
    enum class Kind {
        /** Any button: a short round note. */
        TAP,

        /** A switch going on (rising pair) or off (falling pair). */
        ON,
        OFF,

        /** A page or another app opening (rising air), a page closing (falling). */
        OPEN,
        CLOSE,

        /** Something done: a permission granted, a car added, the demo. Three rising notes. */
        SUCCESS,

        /** Spotify's heart: two notes rising, or falling. */
        LIKE,
        UNLIKE,

        /** Play (two notes going up) and pause (going down). */
        PLAY,
        PAUSE,

        /** A swipe on the music card armed: a tiny tick. Let go: air moving past. */
        TICK,
        SWIPE,

        /** The map comes back on the car. */
        RECENTER,

        /** Start and Stop: only the touch, the flight has its own sounds. */
        SILENT,
    }

    @Volatile
    private var pool: SoundPool? = null
    @Volatile
    private var audio: AudioManager? = null
    private val ids = AtomicIntegerArray(Kind.entries.size)

    /** Loads the sounds once per launch, off the main thread; a press before they are ready is silent. */
    fun init(context: Context) {
        if (pool != null) return
        audio = context.applicationContext.getSystemService(AudioManager::class.java)
        val sounds = runCatching {
            SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .build()
        }.getOrNull() ?: return
        pool = sounds
        val assets = context.applicationContext.assets
        thread(name = "zenith-ui-sounds", isDaemon = true) {
            for (kind in Kind.entries) {
                if (kind == Kind.SILENT) continue
                runCatching {
                    assets.openFd("ui/${kind.name.lowercase()}.wav").use { ids.set(kind.ordinal, sounds.load(it, 1)) }
                }
            }
            // Where earlier versions wrote the sounds they computed.
            runCatching { File(context.cacheDir, "ui-sounds").deleteRecursively() }
        }
    }

    /** [kind]'s sound (setting on) and the touch's tick on [view]; [long] for a long press. */
    /** Set by a tap's action that did not happen (app missing, screen refused): see [attempt]. */
    private var failed = false

    /** Called from inside a tap's action when it did not happen: that tap plays no sound. */
    fun failed() {
        failed = true
    }

    /**
     * Runs a tap's [action] and says whether it worked: its sound plays only then (the author:
     * "joués uniquement une fois que l'action a fonctionné"). Main thread.
     */
    fun attempt(action: () -> Unit): Boolean {
        failed = false
        action()
        return !failed.also { failed = false }
    }

    /** An action that did not happen: a short "no" under the finger, without a sound. */
    fun refused(view: View?) {
        if (Build.VERSION.SDK_INT >= 30) view?.let { runCatching { it.performHapticFeedback(HapticFeedbackConstants.REJECT) } }
    }

    fun play(kind: Kind, view: View? = null, long: Boolean = false) {
        view?.let { runCatching { it.performHapticFeedback(if (long) HapticFeedbackConstants.LONG_PRESS else haptic(kind)) } }
        if (!UserSettings.state.value.uiSounds) return
        // The driving-test practice cuts every sound, the buttons' too (the touch's tick stays).
        if (DriveState.running.value && DriveState.origin.value == DriveOrigin.PRACTICE) return
        val id = ids.get(kind.ordinal)
        if (id == 0) return
        // Turned down when the media volume is high (car head unit): never louder than the alerts.
        val gain = runCatching { audio?.let { Loudness.tapGain(it.getStreamVolume(AudioManager.STREAM_MUSIC), it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) } }
            .getOrNull() ?: 1f
        runCatching { pool?.play(id, gain, gain, 1, 0, 1f) }
    }

    private fun haptic(kind: Kind): Int = when (kind) {
        Kind.TICK -> HapticFeedbackConstants.CLOCK_TICK
        Kind.ON -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CONTEXT_CLICK
        Kind.OFF -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CONTEXT_CLICK
        Kind.SUCCESS, Kind.SILENT -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
        Kind.SWIPE -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CONTEXT_CLICK
        else -> HapticFeedbackConstants.CONTEXT_CLICK
    }
}
