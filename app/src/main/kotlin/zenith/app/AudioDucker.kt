package zenith.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import zenith.core.HazardWatch

/**
 * Makes room for Zenith's sounds, like a navigation app. The music ducks under the beeps and the
 * voice: Android slides it down and back up smoothly, a little after the last sound so close alerts
 * do not make it pump. An alert, beep or voice, pauses it instead (setting, on by default: ducked
 * music is not heard anyway): it slides down first, then stops, plays again still low, and slides
 * back up. A player that does not stop or come back by itself is told to ([NowPlaying]).
 * One focus owner for the tones and the voice, so one never releases the other's. Spotify playing
 * on another device (car, speaker), out of the focus's reach, is lowered, paused and put back at the
 * same moments through the driver's account ([SpotifyPlayer.duckRemote]).
 */
class AudioDucker(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val duckFocus = focus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
    private val pauseFocus = focus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    private val abandon = Runnable { releaseNow() }
    private val toPause = Runnable { pauseNow() }
    private val toDuck = Runnable { duckNow() }
    private val roadTimeout = Runnable { roadMusic(false) }
    private var roadHeld = false
    private var holders = 0
    private var pausers = 0
    private var held: AudioFocusRequest? = null
    private var duckedAtMs = 0L
    /** Spotify on another device was asked to go down: it comes back with the focus. */
    private var remoteDucked = false
    /** The players were asked to stop: checked once the music is given back. */
    private var musicStopped = false

    /** One non-pausing hold, renewed by real fixes. It never writes the phone's media volume. */
    @Synchronized
    fun roadMusic(on: Boolean) {
        if (!on && !roadHeld) return
        handler.removeCallbacks(roadTimeout)
        if (!on || audio.mode != AudioManager.MODE_NORMAL) {
            if (roadHeld) {
                roadHeld = false
                release(holdMs = 0)
            }
            return
        }
        if (!roadHeld) {
            if (holders == 0 && !musicStopped && !audio.isMusicActive && NowPlaying.state.value?.playing != true) return
            roadHeld = true
            acquire()
            // The marker can arrive during an alert's delayed hand-over.
            if (holders == 1 && musicStopped) duckNow()
        }
        handler.postDelayed(roadTimeout, HazardWatch.MUSIC_TIMEOUT_MS)
    }

    /** [pause]: the music must stop rather than duck (alerts, unless the driver turned it off). */
    @Synchronized
    fun acquire(pause: Boolean = false) {
        holders++
        handler.removeCallbacks(abandon)
        if (held == null) request(duckFocus)
        if (!remoteDucked) {
            remoteDucked = true
            SpotifyPlayer.duckRemote()
        }
        if (!pause) return
        pausers++
        handler.removeCallbacks(toDuck)
        if (held !== pauseFocus) {
            // Ducked first: the music is already low when it stops, never a hard cut.
            handler.removeCallbacks(toPause)
            handler.postDelayed(toPause, (duckedAtMs + FADE_MS - SystemClock.uptimeMillis()).coerceAtLeast(0))
        }
    }

    /**
     * The music comes back [holdMs] after the last holder is done, unless another sound starts. The
     * last pausing holder gone while others remain, it plays on ducked after the same wait.
     */
    @Synchronized
    fun release(pause: Boolean = false, holdMs: Long = HOLD_MS) {
        holders = (holders - 1).coerceAtLeast(0)
        if (pause) pausers = (pausers - 1).coerceAtLeast(0)
        if (pausers == 0) handler.removeCallbacks(toPause)
        when {
            holders == 0 -> {
                handler.removeCallbacks(toDuck)
                handler.postDelayed(abandon, holdMs)
            }
            pause && pausers == 0 -> handler.postDelayed(toDuck, holdMs)
        }
    }

    /**
     * Ducks for a sound of [durationMs] starting now, the music back [holdMs] after it. [pause]: the
     * music stops, and stays stopped until [holdMs] after the last of these sounds (danger beeps).
     */
    fun duckFor(durationMs: Long, holdMs: Long = HOLD_MS, pause: Boolean = false) {
        acquire(pause)
        if (pause) handler.postDelayed({ release(pause = true, holdMs = 0) }, durationMs + holdMs)
        else handler.postDelayed({ release(holdMs = holdMs) }, durationMs)
    }

    /**
     * A Bluetooth output wakes up on the first samples and swallows them: sounds then start after a
     * short silence ([zenith.core.SmartSound.leadMs]). Checked at each sound, the car can connect during the drive.
     */
    fun bluetooth(): Boolean = runCatching {
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in BLUETOOTH }
    }.getOrDefault(false)

    /**
     * The Bluetooth media output (car, headphones) when one is connected, null otherwise. A sound
     * meant for it is pinned to it ([AlertSounds]), so it never plays on the phone's speaker too.
     */
    fun bluetoothMedia(): AudioDeviceInfo? = runCatching {
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in BLUETOOTH_MEDIA }
    }.getOrNull()

    /** The music is held down or paused for a sound of Zenith: what the phone plays cannot be told now. */
    val holding: Boolean @Synchronized get() = held != null || holders > 0

    @Synchronized
    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        roadHeld = false
        holders = 0
        pausers = 0
        releaseNow(atOnce = true)
    }

    /** The music back: paused, it first plays again ducked, then slides up ([RISE_MS]; [atOnce]: end of the drive). */
    @Synchronized
    private fun releaseNow(atOnce: Boolean = false) {
        if (holders > 0) return
        if (remoteDucked) {
            remoteDucked = false
            SpotifyPlayer.restoreRemote()
        }
        if (held === pauseFocus && !atOnce) {
            playDucked()
            handler.postDelayed(abandon, RISE_MS)
            return
        }
        held?.let(audio::abandonAudioFocusRequest)
        held = null
        resumePlayer()
    }

    private fun resumePlayer() {
        if (!musicStopped) return
        musicStopped = false
        NowPlaying.resumeAfterAlert { audio.mode != AudioManager.MODE_NORMAL }
    }

    @Synchronized
    private fun pauseNow() {
        if (pausers == 0 || held === pauseFocus) return
        musicStopped = true
        // Before the request: it notes what plays.
        NowPlaying.pauseForAlert()
        request(pauseFocus)
        SpotifyPlayer.pauseRemote()
    }

    /**
     * Back from pause to duck. A paused player only plays again when it gets the focus back: give
     * it back, then duck at once; Android ducks a player that starts while another app ducks.
     */
    @Synchronized
    private fun duckNow() {
        if (pausers > 0 || holders == 0) return
        if (held === pauseFocus) playDucked()
        if (roadHeld) {
            SpotifyPlayer.restoreRemote(keepLow = true)
            resumePlayer()
        }
    }

    private fun playDucked() {
        audio.abandonAudioFocusRequest(pauseFocus)
        held = null
        request(duckFocus)
    }

    private fun request(wanted: AudioFocusRequest) {
        if (audio.requestAudioFocus(wanted) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        if (wanted === duckFocus) duckedAtMs = SystemClock.uptimeMillis()
        held = wanted
    }

    private fun focus(gain: Int) = AudioFocusRequest.Builder(gain).setAudioAttributes(attributes).build()

    companion object {
        const val HOLD_MS = 900L

        /** Android's own duck ramp takes about half a second: the pause waits for the bottom of it. */
        private const val FADE_MS = 650L

        /** Time for a paused player to start again, ducked, before the volume slides back up. */
        private const val RISE_MS = 700L

        private val BLUETOOTH_MEDIA = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )

        private val BLUETOOTH = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )
    }
}
