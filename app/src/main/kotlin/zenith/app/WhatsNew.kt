package zenith.app

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import zenith.core.ReleaseNotes
import java.net.HttpURLConnection
import java.net.URL

/** The "what's new" window: closed, asking GitHub, what changed since the driver's last version, or why it is not there. */
sealed interface WhatsNewState {
    data object Closed : WhatsNewState
    data object Loading : WhatsNewState

    /** [since]: the version the driver had before, when it was not the one just before this one. */
    data class Shown(val version: String, val since: String?, val sections: List<ReleaseNotes.Section>) : WhatsNewState
    data class Failed(val message: String) : WhatsNewState
}

/**
 * What changed since the version the driver had, every one skipped in between included, from the texts
 * of the GitHub releases (written by the CI from the commit titles, `scripts/release_notes.py`; read
 * as one by [ReleaseNotes]). Once after each update, on home, a window says it; the settings open it
 * again. A first install says nothing (everything is new). The text is kept, so the settings show it
 * offline; never asked during a drive.
 */
object WhatsNew {
    /** The newest releases: the versions, and the odd one of the data. Whoever skipped more sees the latest of them. */
    private const val RELEASES = "https://api.github.com/repos/LightZirconite/zenith/releases?per_page=50"
    private const val KEY_SEEN = "whats_new_seen"

    // New keys: the earlier ones kept the text of a single version.
    private const val KEY_NOTES = "whats_new_text"
    private const val KEY_NOTES_FOR = "whats_new_text_for"
    private const val KEY_NOTES_SINCE = "whats_new_text_since"

    private val _state = MutableStateFlow<WhatsNewState>(WhatsNewState.Closed)
    val state: StateFlow<WhatsNewState> = _state

    private fun prefs(context: Context) = context.getSharedPreferences("zenith", Context.MODE_PRIVATE)

    /**
     * After an update, once: opens the window with all that changed since the version seen last. Offline, it waits for the
     * next time home shows; a version without notes (a debug build, a release gone) is let go.
     */
    suspend fun afterUpdate(context: Context) {
        val prefs = prefs(context)
        val current = BuildConfig.VERSION_CODE
        val seen = prefs.getInt(KEY_SEEN, -1)
        if (seen == -1) {
            // First install: nothing to tell, everything is new.
            prefs.edit { putInt(KEY_SEEN, current) }
            return
        }
        if (seen >= current || _state.value != WhatsNewState.Closed) return
        when (val notes = notes(context)) {
            null -> Unit
            else -> {
                prefs.edit { putInt(KEY_SEEN, current) }
                if (notes.sections.isNotEmpty()) _state.value = notes
            }
        }
    }

    /** From the settings: the same again, kept or asked now. */
    suspend fun open(context: Context) {
        _state.value = WhatsNewState.Loading
        val notes = notes(context)
        if (_state.value != WhatsNewState.Loading) return
        _state.value = when {
            notes == null -> WhatsNewState.Failed("Impossible de lire les nouveautés : vérifie la connexion et réessaie.")
            notes.sections.isEmpty() -> WhatsNewState.Failed("Pas de notes pour cette version (${BuildConfig.VERSION_NAME}).")
            else -> notes
        }
    }

    fun close() {
        _state.value = WhatsNewState.Closed
    }

    /** What changed since the version seen last, kept or from GitHub (no line: nothing was written); null: not reachable now. */
    private suspend fun notes(context: Context): WhatsNewState.Shown? = withContext(Dispatchers.IO) {
        val prefs = prefs(context)
        val current = BuildConfig.VERSION_CODE
        if (prefs.getInt(KEY_NOTES_FOR, -1) == current) {
            return@withContext shown(prefs.getString(KEY_NOTES, "").orEmpty(), prefs.getInt(KEY_NOTES_SINCE, current - 1))
        }
        // Nothing skipped, or nothing known of before: this version alone.
        val since = prefs.getInt(KEY_SEEN, current).coerceIn(0, current - 1)
        val text = textSince(since.toLong(), current.toLong()) ?: return@withContext null
        prefs.edit {
            putInt(KEY_NOTES_FOR, current)
            putInt(KEY_NOTES_SINCE, since)
            putString(KEY_NOTES, text)
            // The single version of earlier builds.
            remove("whats_new_notes")
            remove("whats_new_notes_for")
        }
        shown(text, since)
    }

    private fun shown(text: String, since: Int) = WhatsNewState.Shown(
        BuildConfig.VERSION_NAME,
        // Versions are numbered 0.1.N, N the build.
        "${BuildConfig.VERSION_NAME.substringBeforeLast('.')}.$since".takeIf { since in 1 until BuildConfig.VERSION_CODE - 1 },
        ReleaseNotes.parse(text),
    )

    /** The texts of the versions after [since] and up to [upTo], as one; null: GitHub cannot be reached. Off the main thread. */
    fun textSince(since: Long, upTo: Long): String? = runCatching {
        val conn = URL(RELEASES).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            val texts = Json.parseToJsonElement(conn.inputStream.bufferedReader().use { it.readText() }).jsonArray.mapNotNull {
                val release = it.jsonObject
                val build = VERSION_TAG.matchEntire(release["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty())?.groupValues?.get(1)
                build?.let { n -> n.toLong() to release["body"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            }.toMap()
            ReleaseNotes.between(texts, since, upTo)
        } finally {
            conn.disconnect()
        }
    }.onFailure { Log.w("Zenith", "what's new", it) }.getOrNull()

    private val VERSION_TAG = Regex("""v\d+\.\d+\.(\d+)""")
}
