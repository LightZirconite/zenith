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
 * `scripts/sounds.py`), played by a [SoundPool]: short electric notes, each with a soft
 * attack, never a click. Changing something is heard, barely; moving between pages is silent (the
 * air it used to make sounded like a page being turned). Every press also gives a light tick of the phone's touch feedback (its own
 * setting decides). On the media volume, like the flight: the system sounds' volume is silent on
 * vibrate. No audio focus, the music is never touched. Setting "Sons des boutons".
 */
object UiSound {
    /** [file]: its sound in `sounds/ui`; null, only the touch. */
    enum class Kind(val file: String?) {
        /** Any button: a short round note. */
        TAP("tap"),

        /** A switch going on (rising pair) or off (falling pair). */
        ON("on"),
        OFF("off"),

        /** A page or another app opening, a page closing. */
        OPEN(null),
        CLOSE(null),

        /** Something done: a permission granted, a car added, the demo. Three rising notes. */
        SUCCESS("success"),

        /** Spotify's heart: two notes rising, or falling. */
        LIKE("like"),
        UNLIKE("unlike"),

        /** Play (two notes going up) and pause (going down). */
        PLAY("play"),
        PAUSE("pause"),

        /** A swipe on the music card: armed, then let go. */
        TICK(null),
        SWIPE(null),

        /** The map comes back on the car. */
        RECENTER("recenter"),

        /** Start and Stop, the big actions: the notes of a switch, clearly heard. */
        START("on"),
        STOP("off"),

        /** Start and Stop when the flight has its own sounds. */
        SILENT(null),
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
                val file = kind.file ?: continue
                runCatching {
                    assets.openFd("ui/$file.wav").use { ids.set(kind.ordinal, sounds.load(it, 1)) }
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

    fun hush() {
        runCatching { pool?.autoPause() }
    }

    fun play(kind: Kind, view: View? = null, long: Boolean = false) {
        view?.let { runCatching { it.performHapticFeedback(if (long) HapticFeedbackConstants.LONG_PRESS else haptic(kind)) } }
        if (!UserSettings.state.value.uiSounds || UserSettings.paused.value != null) return
        // The driving-test practice cuts every sound, the buttons' too (the touch's tick stays).
        if (DriveState.running.value && DriveState.origin.value == DriveOrigin.PRACTICE) return
        val id = ids.get(kind.ordinal)
        if (id == 0) return
        // Turned down when the media volume is high (car head unit): never louder than the alerts.
        val big = kind == Kind.START || kind == Kind.STOP
        val gain = runCatching { audio?.let { Loudness.buttonGain(it.getStreamVolume(AudioManager.STREAM_MUSIC), it.getStreamMaxVolume(AudioManager.STREAM_MUSIC), big) } }
            .getOrNull() ?: 1f
        runCatching { pool?.play(id, gain, gain, 1, 0, 1f) }
    }

    private fun haptic(kind: Kind): Int = when (kind) {
        Kind.TICK -> HapticFeedbackConstants.CLOCK_TICK
        Kind.ON, Kind.START -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.CONTEXT_CLICK
        Kind.OFF, Kind.STOP -> if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CONTEXT_CLICK
        Kind.SUCCESS, Kind.SILENT -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
        Kind.SWIPE -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CONTEXT_CLICK
        else -> HapticFeedbackConstants.CONTEXT_CLICK
    }
}
