package zenith.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import zenith.core.AlertTone
import zenith.core.DangerBeeps
import zenith.core.Loudness
import zenith.core.SmartSound
import zenith.core.SoundOutput
import zenith.core.SoundRouter
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/**
 * Everything the driver hears of an alert: the sound, then Zenith's recorded voice, played as one,
 * so they always come out of the same place and never drift apart. Where ([SoundRouter]: the car or
 * the phone's own speaker), how loud ([SmartSound]) and the silence that wakes Bluetooth up are
 * decided for each one. [ducker] lowers or pauses the music meanwhile. Alerts are played one after
 * the other; an urgent one cuts the voice and drops what waits, so nothing stale is heard. Any thread.
 */
class AlertSounds(private val context: Context, private val ducker: AudioDucker, private val volumes: DriveVolumes? = null) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val router = SoundRouter()

    /** A head unit is the car: nothing to choose. */
    private val headUnit = HeadUnit.isHeadUnit(context)
    private val player: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            r.run()
        }, "zenith-sound")
    }
    private val reader: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "zenith-voice") }
    private val tones = lazy { AlertTone.entries.associateWith { SoundFiles.tone(context, it) } }

    /** Alerts asked and not over; numbered, those before [cutBefore] are dropped. */
    private val waiting = AtomicInteger()
    private val numbers = AtomicInteger()
    private val beeping = AtomicBoolean()
    private val beepGeneration = AtomicInteger()

    @Volatile
    private var cutBefore = 0

    @Volatile
    private var closed = false

    /** When Zenith's last sound ended on Bluetooth: the link is still awake for a moment. */
    @Volatile
    private var bluetoothUntilMs = Long.MIN_VALUE / 2

    /** An alert waits or sounds: the danger beeps let it speak. */
    val speaking: Boolean get() = waiting.get() > 0

    init {
        // Read aside, so "Démarrer" does not wait; an alert already due reads them at once.
        runCatching { reader.execute { runCatching { tones.value } } }
    }

    /** Where a sound goes out: [device] forces it, null follows the phone. */
    private class Way(val output: SoundOutput, val device: AudioDeviceInfo?, val bluetooth: Boolean, val leadMs: Int, val streamDb: Double)

    /**
     * [tone] then [text] (each may be missing). [urgent]: said now, the voice under way is cut. The
     * voice setting is applied here: without it only the sound is heard.
     */
    fun play(tone: AlertTone?, text: String?, urgent: Boolean = false) {
        val settings = UserSettings.state.value
        val said = text?.takeIf { settings.voice }
        if (closed || (tone == null && said == null)) return
        val way = way()
        val number = numbers.incrementAndGet()
        if (urgent) cutBefore = number
        val pause = settings.pauseMusic
        waiting.incrementAndGet()
        ducker.acquire(pause)
        val done = {
            ducker.release(pause)
            waiting.decrementAndGet()
            Unit
        }
        runCatching {
            // Read while the tone sounds: the alert never waits for it.
            val voice = said?.let { t -> reader.submit(Callable { if (!closed && number >= cutBefore) SoundFiles.voice(context, t) else null }) }
            player.execute {
                try {
                    val db = speed()
                    if (!closed && number >= cutBefore) {
                        sound(way, tone, SmartSound.gain(SmartSound.beepDb(db, way.streamDb)), voice, SmartSound.gain(SmartSound.voiceDb(db, way.streamDb))) {
                            number < cutBefore || closed
                        }
                    }
                } catch (e: Exception) {
                    Log.w("Zenith", "alert sound", e)
                } finally {
                    done()
                }
            }
        }.onFailure { done() }
    }

    /** One danger beep; the music stays down until the next. */
    fun beep(beep: DangerBeeps.Beep) {
        val generation = beepGeneration.get()
        // Still sounding: dropped rather than piled up.
        if (closed || speaking || !beeping.compareAndSet(false, true)) return
        val way = way()
        ducker.duckFor(beep.tone.lengthMs + way.leadMs.toLong(), holdMs = DangerBeeps.MAX_INTERVAL_MS + 1_000, pause = UserSettings.state.value.pauseMusic)
        runCatching {
            player.execute {
                runCatching {
                    val gain = DangerBeeps.gain(speed(), way.streamDb, beep.softDb)
                    sound(way, beep.tone, gain, null, 0f) { closed || speaking || generation != beepGeneration.get() }
                }.onFailure { Log.w("Zenith", "beep", it) }
                beeping.set(false)
            }
        }.onFailure { beeping.set(false) }
    }

    /** The driver ignored a radar: the alert under way and those waiting stop now. */
    fun hush() {
        stopBeep()
        cutBefore = numbers.get() + 1
    }

    fun stopBeep() {
        if (beeping.get()) beepGeneration.incrementAndGet()
    }

    fun shutdown() {
        closed = true
        player.shutdown()
        reader.shutdownNow()
    }

    private fun speed(): Int? = DriveState.liveSpeed.value ?: DriveState.snapshot.value?.speedKmh

    /** Decided before the music is asked to go down: afterwards nobody could tell whether it played. */
    @Synchronized
    private fun way(): Way {
        val bluetooth = ducker.bluetoothMedia()
        val playing = if (ducker.holding) null else runCatching { audio.isMusicActive }.getOrDefault(false)
        val name = if (headUnit) null else bluetooth?.productName?.toString()
        var output = router.pick(SystemClock.elapsedRealtime(), UserSettings.state.value.soundChoice, name, playing)
        val speaker = if (output == SoundOutput.PHONE) speaker() else null
        if (speaker != null) volumes?.raise(AudioManager.STREAM_ALARM)
        // A phone without a speaker, or whose alarms are silenced on purpose: the car, then.
        if (output == SoundOutput.PHONE && (speaker == null || audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0)) output = SoundOutput.CAR
        val onPhone = output == SoundOutput.PHONE
        val onBluetooth = !onPhone && ducker.bluetooth()
        return Way(
            output,
            device = if (onPhone) speaker else bluetooth,
            bluetooth = onBluetooth,
            leadMs = if (onBluetooth) SmartSound.leadMs(SystemClock.elapsedRealtime() - bluetoothUntilMs, playing != false) else 0,
            streamDb = streamDb(if (onPhone) AudioManager.STREAM_ALARM else AudioManager.STREAM_MUSIC),
        )
    }

    private fun speaker(): AudioDeviceInfo? = runCatching {
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    }.getOrNull()

    private fun streamDb(stream: Int): Double {
        val most = audio.getStreamMaxVolume(stream)
        return if (audio.isVolumeFixed || most <= 0) 0.0 else Loudness.streamDb(audio.getStreamVolume(stream).toDouble() / most)
    }

    /**
     * Writes the silence, the tone and the voice bit by bit into one track, until [cut]. The voice
     * comes in as soon as it has been read, from the tone's last ring on. Player thread.
     */
    private fun sound(way: Way, tone: AlertTone?, toneGain: Float, voice: Future<ShortArray?>?, voiceGain: Float, cut: () -> Boolean) {
        val ring = tone?.let { tones.value.getValue(it) }
        val track = track(way)
        try {
            val lead = way.leadMs * SoundFiles.RATE / 1000
            val toneEnd = lead + (ring?.size ?: 0) / 2
            val voiceFrom = lead + (tone?.voiceAfterMs ?: 0) * SoundFiles.RATE / 1000
            val giveUp = SystemClock.elapsedRealtime() + way.leadMs + (tone?.voiceAfterMs ?: 0) + VOICE_WAIT_MS
            var speech: ShortArray? = null
            var speechAt = -1
            var pending = voice
            var at = 0
            val bit = ShortArray(BIT * 2)
            track.play()
            while (true) {
                if (cut()) {
                    track.setVolume(0f)
                    track.pause()
                    track.flush()
                    return
                }
                if (pending != null && at >= voiceFrom && (pending.isDone || SystemClock.elapsedRealtime() > giveUp)) {
                    speech = if (pending.isDone) runCatching { pending.get() }.getOrNull() else null
                    speechAt = at
                    pending = null
                }
                val end = max(toneEnd, if (speech != null) speechAt + speech.size else 0)
                if (pending == null && at >= end) break
                for (i in 0 until BIT) {
                    val f = at + i
                    val said = speech?.getOrNull(f - speechAt)?.let { it * voiceGain } ?: 0f
                    for (side in 0..1) {
                        val rung = ring?.getOrNull((f - lead) * 2 + side)?.takeIf { f >= lead }?.let { it * toneGain } ?: 0f
                        bit[i * 2 + side] = (rung + said).toInt().coerceIn(-32_768, 32_767).toShort()
                    }
                }
                if (track.write(bit, 0, bit.size) < 0) return
                at += BIT
            }
            // Keep the buffered tail interruptible too, even for a short danger beep.
            val left = (at - track.playbackHeadPosition) * 1000L / SoundFiles.RATE
            val until = SystemClock.elapsedRealtime() + left.coerceIn(0, TAIL_MAX_MS)
            while (!cut() && track.playbackHeadPosition < at && SystemClock.elapsedRealtime() < until) {
                Thread.sleep(10)
            }
            if (cut()) {
                track.pause()
                track.flush()
            } else track.stop()
        } finally {
            if (way.bluetooth) bluetoothUntilMs = SystemClock.elapsedRealtime()
            track.release()
        }
    }

    /**
     * On the phone's speaker, as an alarm: its volume is the only one Android keeps apart from the
     * car's while Bluetooth is linked, so Zenith knows it is heard. Elsewhere, as a navigation app.
     */
    private fun track(way: Way): AudioTrack {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SoundFiles.RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val least = AudioTrack.getMinBufferSize(SoundFiles.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val usage = if (way.output == SoundOutput.PHONE) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(least, BUFFER_MS * SoundFiles.RATE / 1000 * 4))
            .build()
            .also { t -> way.device?.let { t.preferredDevice = it } }
    }

    companion object {
        /** Frames written at a time: 20 ms, so an urgent alert cuts in at once. */
        private const val BIT = 960
        private const val BUFFER_MS = 120

        /** Still not read this long after the tone, the voice is left out. */
        private const val VOICE_WAIT_MS = 5_000
        private const val TAIL_MAX_MS = 400L

        /** The one of the drive under way: the settings speak through it, or two would talk over each other. */
        @Volatile
        var drive: AlertSounds? = null
    }
}
