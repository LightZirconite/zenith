package zenith.app

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import zenith.core.VoiceSearch
import zenith.core.Voices
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * French text-to-speech. [ducker] lowers (or pauses) the music while it speaks; an urgent alert
 * drops what is still queued instead of waiting behind it, so the driver never hears a stale one.
 * The engine is another app: it may fail to start, have no French, or die during the drive (updated
 * by its store). It is then looked for again, among all those of the phone ([VoiceSearch]). It speaks
 * with the best French voice kept in the phone, or the one picked in the settings ([Voices]). Made and
 * shut down on the main thread; the alerts come from the drive thread.
 */
class Speaker(private val context: Context, private val ducker: AudioDucker) {
    /** What to say, asked at [atMs] (time since boot). */
    private class Phrase(val text: String, val delayMs: Int, val urgent: Boolean, val pauseMusic: Boolean) {
        val atMs = SystemClock.elapsedRealtime()
    }

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val main = Handler(Looper.getMainLooper())
    private val search = VoiceSearch()
    private var tts: TextToSpeech? = null

    /** Google's engine, asked before the maker's rougher one ([Voices.engine]); null: the phone's own choice is asked first. */
    private var first: String? = runCatching {
        val installed = context.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
        Voices.engine(Settings.Secure.getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH), installed.map { it.serviceInfo.packageName })
    }.getOrNull()

    /** The engine opened now and its number: the answer of an earlier one no longer counts. */
    private var engine: String? = null
    private var opened = 0
    private var ready = false
    private var closed = false

    private var french = Locale.FRANCE

    /** The engine's French voices kept in the phone, by name, best first. */
    private var voices: Map<String, Voice> = emptyMap()

    /** The voice set on the engine; null: the one it takes by itself for French. */
    private var heard: String? = null

    /** Voices that failed to say something: not taken again by this engine. */
    private val broken = mutableSetOf<String>()

    /** No usable French voice: nothing is spoken (the beeps still sound). */
    private var muted = false

    /**
     * The latest phrase asked before the engine was ready (several seconds on a head unit), said as
     * asked once it is, unless older than [PENDING_MAX_MS]: "radar dans 300 mètres" with the radar
     * already behind would be wrong. The earlier ones are stale by then.
     */
    private var pending: Phrase? = null
    private val counter = AtomicInteger(0)

    /** Utterances queued or speaking → whether each one paused the music. */
    private val queued = ConcurrentHashMap<String, Boolean>()

    /** A spoken alert is queued or under way (danger beeps wait for it). */
    val speaking: Boolean get() = queued.isNotEmpty()

    init {
        openEngine(first)
    }

    /** Opens [name] (null: the phone's own choice) in place of the engine used so far. Main thread. */
    @Synchronized
    private fun openEngine(name: String?) {
        if (closed) return
        close()
        engine = name
        val mine = ++opened
        // Posted: a failure is told at once, from inside the constructor.
        val listener = TextToSpeech.OnInitListener { status -> main.post { answered(mine, status) } }
        tts = if (name == null) TextToSpeech(context, listener) else TextToSpeech(context, listener, name)
        main.postDelayed({ answered(mine, TextToSpeech.ERROR) }, ENGINE_WAIT_MS)
    }

    /** The engine leaves; what it was saying counts as over. */
    private fun close() {
        ready = false
        tts?.let { runCatching { it.shutdown() } }
        tts = null
        queued.keys.forEach(::finished)
    }

    /** What the engine opened under this number says of itself ([ENGINE_WAIT_MS] without a word is a failure). Main thread. */
    @Synchronized
    private fun answered(number: Int, status: Int) {
        val tts = tts ?: return
        if (closed || ready || number != opened) return
        // A device without a French voice (car head units): only the beeps, never French read
        // out by a foreign voice. Said in the settings.
        val french = if (status == TextToSpeech.SUCCESS) frenchOf(tts) else null
        val local = if (french != null) localVoices(tts) else emptyMap()
        val all = runCatching { tts.engines.map { it.name }.sortedBy { it != tts.defaultEngine } }.getOrDefault(emptyList())
        if (first != null && engine == first && local.isEmpty()) {
            // Put before the phone's own choice for its voices, it has none here: the usual order, itself included.
            first = null
            Log.w("Zenith", "voice engine $engine: no French voice in the phone")
            return openEngine(null)
        }
        val answer = when {
            french != null -> VoiceSearch.Answer.FRENCH
            status == TextToSpeech.SUCCESS -> VoiceSearch.Answer.NO_FRENCH
            else -> VoiceSearch.Answer.FAILED
        }
        val others = all - (first ?: tts.defaultEngine.orEmpty())
        if (french == null) Log.w("Zenith", "voice engine ${engine ?: "default"}: $answer")
        when (val step = search.answered(answer, others)) {
            VoiceSearch.Step.Ready -> start(tts, french ?: return, local)
            is VoiceSearch.Step.Open -> openEngine(step.engine)
            is VoiceSearch.Step.Wait -> {
                close()
                main.postDelayed({ openEngine(first) }, step.ms)
            }
            VoiceSearch.Step.None -> {
                close()
                muted = true
                pending = null
                frenchMissing.value = true
            }
        }
    }

    private fun frenchOf(tts: TextToSpeech): Locale? = listOf(Locale.FRANCE, Locale.FRENCH).firstOrNull {
        runCatching { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
    }

    /** The French voices that speak without Internet, their data on the phone; empty as well when the engine does not list them. */
    private fun localVoices(tts: TextToSpeech): Map<String, Voice> = runCatching {
        tts.voices.orEmpty().filter {
            it.locale.language in FRENCH && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }.associateBy { it.name }
    }.getOrDefault(emptyMap())

    private fun start(tts: TextToSpeech, french: Locale, local: Map<String, Voice>) {
        frenchMissing.value = false
        tts.language = french
        this.french = french
        val usual = runCatching { tts.voice?.name }.getOrNull()
        voices = Voices.order(local.values.map { Voices.Voice(it.name, it.quality, it.locale.isFrance()) }, usual).associateWith(local::getValue)
        heard = null
        broken.clear()
        offered.value = voices.keys.toList()
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) = finished(utteranceId)
            override fun onStop(utteranceId: String, interrupted: Boolean) = finished(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                failed()
                finished(utteranceId)
            }
        })
        ready = true
        val late = pending
        pending = null
        if (late != null && SystemClock.elapsedRealtime() - late.atMs <= PENDING_MAX_MS) speak(late, again = true)
    }

    /**
     * Speaks [text] after [delayMs] of silence (to let an alert tone finish first). [urgent] drops
     * the queue; [pauseMusic] pauses the music rather than lowering it.
     */
    @Synchronized
    fun say(text: String, delayMs: Int = 0, urgent: Boolean = false, pauseMusic: Boolean = false) {
        if (muted || closed) return
        val phrase = Phrase(text, delayMs, urgent, pauseMusic)
        if (ready) speak(phrase) else pending = phrase
    }

    /** Before each phrase: the voice of the settings, which may have changed since the last one. */
    private fun useVoice(tts: TextToSpeech) {
        val name = Voices.pick(voices.keys.filter { it !in broken }, UserSettings.state.value.voiceName)
        if (name == heard) return
        val set = name != null && runCatching { tts.setVoice(voices[name]) == TextToSpeech.SUCCESS }.getOrDefault(false)
        if (!set) {
            name?.let(broken::add)
            tts.language = french
        }
        heard = name.takeIf { set }
    }

    /** A phrase was not said: the next one is with another voice, in the end the engine's own. */
    @Synchronized
    private fun failed() {
        heard?.let(broken::add)
    }

    /** [again]: it was already kept once for an engine to come, not twice. */
    private fun speak(p: Phrase, again: Boolean = false) {
        val tts = tts ?: return
        useVoice(tts)
        val id = "zenith-${counter.incrementAndGet()}"
        queued[id] = p.pauseMusic
        ducker.acquire(pause = p.pauseMusic)
        // Without a tone before it, a Bluetooth output needs a moment to wake up.
        val wait = if (p.delayMs == 0 && ducker.bluetooth()) AudioDucker.BLUETOOTH_LEAD_MS else p.delayMs
        var mode = if (p.urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        if (wait > 0) {
            tts.playSilentUtterance(wait.toLong(), mode, null)
            mode = TextToSpeech.QUEUE_ADD
        }
        if (tts.speak(p.text, mode, null, id) != TextToSpeech.SUCCESS) {
            finished(id)
            if (!again) pending = p
            reopen()
            return
        }
        // Generous: the silence before it, slow speech, and whatever is queued ahead of it.
        val deadline = wait + MIN_SPEECH_MS + p.text.length * MS_PER_CHAR + queued.size * QUEUED_MS
        main.postDelayed({ expire(id) }, deadline)
    }

    /** The engine that spoke is gone: opened again, or another one if it does not come back. */
    private fun reopen() {
        Log.w("Zenith", "voice engine ${engine ?: "default"} died, opened again")
        ready = false
        opened++
        search.restart()
        val name = engine
        main.post { openEngine(name) }
    }

    @Synchronized
    fun shutdown() {
        closed = true
        main.removeCallbacksAndMessages(null)
        pending = null
        tts?.stop()
        close()
    }

    private fun finished(utteranceId: String) {
        val paused = queued.remove(utteranceId) ?: return
        ducker.release(pause = paused)
    }

    /**
     * An engine that died or was updated mid-sentence never reports back: past its deadline the
     * utterance counts as over, or the danger beeps would stay silent and the music low, and the
     * engine is opened again, or the next alerts would go the same way.
     */
    @Synchronized
    private fun expire(utteranceId: String) {
        if (!queued.containsKey(utteranceId)) return
        finished(utteranceId)
        if (ready) reopen()
    }

    companion object {
        /** A phrase waiting for the engine longer than this is not said. */
        private const val PENDING_MAX_MS = 3_000L

        /** A head unit's engine takes several seconds to start; past this it never will. */
        private const val ENGINE_WAIT_MS = 20_000L
        private const val MIN_SPEECH_MS = 8_000L
        private const val MS_PER_CHAR = 150L
        private const val QUEUED_MS = 6_000L

        private val FRENCH = setOf("fr", "fra", "fre")

        /** Some engines write languages and countries on three letters. */
        private fun Locale.isFrance() = country == "FR" || country == "FRA"

        /** The voices one may choose from in the settings, best first ([Voices]); of the last engine that spoke French. */
        val offered = MutableStateFlow<List<String>>(emptyList())

        /** The one of the drive under way: the settings speak through it, or two would talk over each other. */
        @Volatile
        var drive: Speaker? = null

        /** No French voice on this device (seen at the last drive): the settings say how to get one. */
        val frenchMissing = MutableStateFlow(false)
    }
}
