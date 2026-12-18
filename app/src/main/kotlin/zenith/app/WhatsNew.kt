package zenith.app

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import zenith.core.ReleaseNotes
import java.net.HttpURLConnection
import java.net.URL

/** The "what's new" window: closed, asking GitHub, the notes of a version, or why they are not there. */
sealed interface WhatsNewState {
    data object Closed : WhatsNewState
    data object Loading : WhatsNewState
    data class Shown(val version: String, val sections: List<ReleaseNotes.Section>) : WhatsNewState
    data class Failed(val message: String) : WhatsNewState
}

/**
 * What the installed version brings, from the text of its GitHub release (written by the CI from
 * the commit titles, `scripts/release_notes.py`; read by [ReleaseNotes]). Once after each update,
 * on home, a window says it; the settings open it again. A first install says nothing (everything
 * is new). The text is kept, so the settings show it offline; never asked during a drive.
 */
object WhatsNew {
    private const val RELEASES = "https://api.github.com/repos/LightZirconite/zenith/releases/tags/v"
    private const val KEY_SEEN = "whats_new_seen"
    private const val KEY_NOTES = "whats_new_notes"
    private const val KEY_NOTES_FOR = "whats_new_notes_for"

    private val _state = MutableStateFlow<WhatsNewState>(WhatsNewState.Closed)
    val state: StateFlow<WhatsNewState> = _state

    private fun prefs(context: Context) = context.getSharedPreferences("zenith", Context.MODE_PRIVATE)

    /**
     * After an update, once: opens the window with this version's notes. Offline, it waits for the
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
                if (notes.isNotEmpty()) _state.value = WhatsNewState.Shown(BuildConfig.VERSION_NAME, notes)
            }
        }
    }

    /** From the settings: this version's notes, kept or asked now. */
    suspend fun open(context: Context) {
        _state.value = WhatsNewState.Loading
        val notes = notes(context)
        if (_state.value != WhatsNewState.Loading) return
        _state.value = when {
            notes == null -> WhatsNewState.Failed("Impossible de lire les nouveautés : vérifie la connexion et réessaie.")
            notes.isEmpty() -> WhatsNewState.Failed("Pas de notes pour cette version (${BuildConfig.VERSION_NAME}).")
            else -> WhatsNewState.Shown(BuildConfig.VERSION_NAME, notes)
        }
    }

    fun close() {
        _state.value = WhatsNewState.Closed
    }

    /** This version's sections, kept or from GitHub; empty: it has none; null: not reachable now. */
    private suspend fun notes(context: Context): List<ReleaseNotes.Section>? = withContext(Dispatchers.IO) {
        val prefs = prefs(context)
        val current = BuildConfig.VERSION_CODE
        if (prefs.getInt(KEY_NOTES_FOR, -1) == current) {
            return@withContext ReleaseNotes.parse(prefs.getString(KEY_NOTES, "").orEmpty())
        }
        runCatching {
            val conn = URL(RELEASES + BuildConfig.VERSION_NAME).openConnection() as HttpURLConnection
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            try {
                when (conn.responseCode) {
                    200 -> {
                        val release = Json.parseToJsonElement(conn.inputStream.bufferedReader().use { it.readText() }).jsonObject
                        release["body"]?.jsonPrimitive?.content.orEmpty()
                    }
                    // No release for this version (a debug build): nothing to show, ever.
                    404 -> ""
                    else -> error("HTTP ${conn.responseCode}")
                }
            } finally {
                conn.disconnect()
            }
        }.onFailure { Log.w("Zenith", "what's new", it) }.getOrNull()?.let { body ->
            prefs.edit {
                putInt(KEY_NOTES_FOR, current)
                putString(KEY_NOTES, body)
            }
            ReleaseNotes.parse(body)
        }
    }
}
