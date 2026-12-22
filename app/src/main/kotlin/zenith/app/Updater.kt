package zenith.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import zenith.core.ReleaseNotes
import zenith.core.UpdateReminder
import zenith.core.UpdateStep
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateState {
    data object Idle : UpdateState

    /** Asking GitHub right now. */
    data object Checking : UpdateState
    data class Downloading(val version: String, val progress: Float) : UpdateState

    /**
     * Downloaded. The window on home offers it with its [summary] (UpdateWindow); [asked]: the driver
     * asked for it already (a button), it installs without the window.
     */
    data class Ready(
        val version: String,
        val file: File,
        val summary: String = "",
        val asked: Boolean = false,
    ) : UpdateState

    /** Put off, or refused a moment ago: a banner on home keeps offering it; [file] null: to download again. */
    data class PutOff(val version: String, val file: File?) : UpdateState
    data class Installing(val version: String) : UpdateState

    /** Android wants a tap on its own install screen; launched as soon as Zenith is in front. */
    data class NeedsConfirmation(val version: String, val intent: Intent) : UpdateState
    data class Failed(val message: String) : UpdateState

    /**
     * The phone refused the install ([playProtect]: Google Play Protect; else Samsung's Auto Blocker,
     * "Blocage automatique"): the APK is kept, a window explains how to let it through, then
     * [Updater.retry] installs it.
     */
    data class Blocked(val version: String, val file: File, val playProtect: Boolean = false) : UpdateState

    /** Checked: nothing newer than the installed [version]. */
    data class UpToDate(val version: String) : UpdateState
}

/**
 * Self-update from GitHub releases: when the latest release has a higher build number than the
 * installed app, downloads zenith.apk into the cache, offers it on home (a window that installs by
 * itself after a few seconds without an answer, [UpdateReminder]), installs it through
 * PackageInstaller and deletes the file afterwards. Android 12+ lets an app update itself without a
 * confirmation when it declares UPDATE_PACKAGES_WITHOUT_USER_ACTION; older versions ask for one tap.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/LightZirconite/zenith/releases/latest"
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    /** Between two automatic checks; GitHub allows 60 an hour without a key. */
    private const val CHECK_EVERY_MS = 60_000L

    /** An install that never reported back (screen dismissed, installer killed) stops blocking checks. */
    private const val INSTALL_TIMEOUT_MS = 2 * 60_000L

    /** Past this, an update that went in no longer opens Zenith again: the driver is elsewhere. */
    private const val REOPEN_WITHIN_MS = 5 * 60_000L

    /** How many times the update was put off, since which installed build; the last one: its build, and when. */
    private const val KEY_PUT_OFFS = "update_put_offs"
    private const val KEY_PUT_OFFS_FROM = "update_put_offs_from"
    private const val KEY_PUT_OFF_BUILD = "update_put_off_build"
    private const val KEY_PUT_OFF_AT = "update_put_off_at"

    /** Since when a newer version has been waiting, and for which installed build. */
    private const val KEY_BEHIND_SINCE = "update_behind_since"
    private const val KEY_BEHIND_FROM = "update_behind_from"

    /** When an install was started with Zenith in front: the new version opens again by itself. */
    private const val KEY_REOPEN = "update_reopen"

    @Volatile
    private var lastCheckMs = 0L

    @Volatile
    private var installingSinceMs = 0L

    /** The last build the phone or the driver refused: its file stays, it is left alone for [holdMs] ([UpdateStep]). */
    private class Refusal(val build: Long, val atMs: Long, val holdMs: Long)

    @Volatile
    private var refused: Refusal? = null

    /** What the update found last brings, in a sentence, for its build: asked once, the checks come back every two minutes. */
    @Volatile
    private var found: Pair<Long, String>? = null

    /** All that changed since the [installed] build, the ones skipped included; offline meanwhile, only [latest], the last one's text. */
    private fun summary(installed: Long, build: Long, latest: String): String {
        found?.takeIf { it.first == build }?.let { return it.second }
        val whole = (if (build > installed + 1) WhatsNew.textSince(installed, build) else null)?.takeIf { it.isNotBlank() }
        return ReleaseNotes.summary(whole ?: latest).also { found = build to it }
    }

    private fun dir(context: Context) = File(context.cacheDir, "update")

    private fun prefs(context: Context) = context.getSharedPreferences("zenith", Context.MODE_PRIVATE)

    /** How many times the driver put an update off since this version was installed. */
    fun putOffs(context: Context): Int =
        prefs(context).run { if (getInt(KEY_PUT_OFFS_FROM, -1) == BuildConfig.VERSION_CODE) getInt(KEY_PUT_OFFS, 0) else 0 }

    /** Since when a newer version than this one has been known; 0: none is. */
    private fun behindSinceMs(context: Context): Long =
        prefs(context).run { if (getInt(KEY_BEHIND_FROM, -1) == BuildConfig.VERSION_CODE) getLong(KEY_BEHIND_SINCE, 0) else 0 }

    private fun noteBehind(context: Context) {
        if (behindSinceMs(context) == 0L) prefs(context).edit {
            putInt(KEY_BEHIND_FROM, BuildConfig.VERSION_CODE)
            putLong(KEY_BEHIND_SINCE, System.currentTimeMillis())
        }
    }

    /** Behind for too long: at home, the update is no longer a choice ([UpdateReminder.late]). */
    fun late(context: Context): Boolean = UpdateReminder.late(behindSinceMs(context), System.currentTimeMillis())

    /**
     * For a drive that started by itself, Zenith never opened: is a newer version waiting? Known, or
     * asked of GitHub (a few kilobytes); nothing is downloaded on the road.
     */
    suspend fun waiting(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (behindSinceMs(context) == 0L) runCatching {
            val release = Json.parseToJsonElement(get(LATEST)).jsonObject
            val build = release.getValue("tag_name").jsonPrimitive.content.substringAfterLast('.').toLongOrNull() ?: 0
            if (build > BuildConfig.VERSION_CODE) noteBehind(context)
        }.onFailure { Log.w("Zenith", "update check on the road", it) }
        behindSinceMs(context) > 0
    }

    /** The last refusal; after a restart of Zenith, the driver's last "Plus tard" (a failed install is simply tried again). */
    private fun lastRefusal(context: Context): Refusal? = refused ?: putOffs(context).takeIf { it > 0 }?.let { count ->
        prefs(context).run { Refusal(getLong(KEY_PUT_OFF_BUILD, 0), getLong(KEY_PUT_OFF_AT, 0), UpdateReminder.holdMs(count, late(context))) }
    }

    /** Checks GitHub at most once a minute: at each return to the app, and every 2 minutes while it is open. */
    suspend fun checkIfDue(context: Context) {
        if (System.currentTimeMillis() - lastCheckMs < CHECK_EVERY_MS) return
        checkAndDownload(context)
    }

    /**
     * Checks GitHub and downloads a newer APK if there is one. [force] (the driver asked for it)
     * checks whatever the state, except during a download or an install that is still under way,
     * and installs without the window.
     */
    suspend fun checkAndDownload(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        // An install screen left without an answer is a "later" too.
        if (_state.value is UpdateState.Installing && System.currentTimeMillis() - installingSinceMs > INSTALL_TIMEOUT_MS) putOff(context)
        val current = _state.value
        val free = current is UpdateState.Idle || current is UpdateState.Failed || current is UpdateState.UpToDate || current is UpdateState.PutOff
        val busy = current is UpdateState.Checking || current is UpdateState.Downloading || current is UpdateState.Installing
        if (!free && !(force && !busy)) return@withContext
        // A version put off keeps its banner while the check runs (it would blink every two minutes);
        // the driver may tap it meanwhile: each step below counts only if nothing else moved the state.
        val asking = if (current is UpdateState.PutOff && !force) current else UpdateState.Checking
        if (!_state.compareAndSet(current, asking)) return@withContext
        fun answer(next: UpdateState) = _state.compareAndSet(asking, next)
        lastCheckMs = System.currentTimeMillis()
        runCatching {
            val release = Json.parseToJsonElement(get(LATEST)).jsonObject
            val tag = release.getValue("tag_name").jsonPrimitive.content // v0.1.N
            val build = tag.substringAfterLast('.').toLongOrNull() ?: return@runCatching
            val installed = PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
            if (build > installed) noteBehind(context)
            val version = tag.removePrefix("v")
            val file = File(dir(context).apply { mkdirs() }, "zenith-$build.apk")
            // The APKs of other builds go; this one, whole, is not downloaded twice.
            cleanup(context, keep = file.takeIf { build > installed })
            val apk = release.getValue("assets").jsonArray.map { it.jsonObject }.firstOrNull { it["name"]?.jsonPrimitive?.content == "zenith.apk" }
            val kept = file.length() > 0 && file.length() == apk?.get("size")?.jsonPrimitive?.longOrNull
            val summary = if (build > installed) summary(installed, build, release["body"]?.jsonPrimitive?.contentOrNull.orEmpty()) else ""
            val ready = UpdateState.Ready(version, file, summary, asked = force)
            val last = lastRefusal(context)
            val step = UpdateStep.of(
                build, installed, last?.build, System.currentTimeMillis() - (last?.atMs ?: 0), kept, force, last?.holdMs ?: 0,
            )
            when (step) {
                UpdateStep.UP_TO_DATE ->
                    answer(UpdateState.UpToDate(context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()))
                UpdateStep.REFUSED -> answer(UpdateState.PutOff(version, file.takeIf { kept }))
                UpdateStep.INSTALL -> answer(ready)
                UpdateStep.DOWNLOAD -> {
                    val url = apk?.getValue("browser_download_url")?.jsonPrimitive?.content ?: return@runCatching
                    if (!answer(UpdateState.Downloading(version, 0f))) return@runCatching
                    download(url, file) { _state.value = UpdateState.Downloading(version, it) }
                    _state.value = ready
                }
            }
        }.onFailure {
            Log.w("Zenith", "update check", it)
            // Offline, a version put off stays offered: its APK is on the phone.
            val now = _state.value
            if (now is UpdateState.Checking || now is UpdateState.Downloading) {
                _state.compareAndSet(now, UpdateState.Failed("Mise à jour impossible : ${it.message}"))
            }
        }
        // A release without an APK yet (still being published): nothing to say, the next check sees it.
        _state.compareAndSet(UpdateState.Checking, UpdateState.Idle)
    }

    /** The notification's tap ([UpdateNotice]): installs what waits, once a check already under way is over. */
    suspend fun installWaiting(context: Context) {
        suspend fun settled() = state.first { it !is UpdateState.Checking && it !is UpdateState.Downloading }
        val now = settled()
        if (now !is UpdateState.Ready && now !is UpdateState.PutOff) {
            checkAndDownload(context, force = true)
            settled()
        }
        installNow(context)
    }

    /** The banner's tap: installs what waits on the phone at once, or looks for it again. */
    suspend fun installNow(context: Context) {
        when (val now = _state.value) {
            is UpdateState.Ready -> install(context)
            is UpdateState.PutOff ->
                if (now.file?.exists() == true) _state.compareAndSet(now, UpdateState.Ready(now.version, now.file, asked = true))
                else checkAndDownload(context, force = true)
            else -> Unit
        }
    }

    /**
     * Hands the downloaded APK to the system installer (asks for confirmation if needed). Never
     * during a drive: installing restarts Zenith, the alerts would stop for the rest of the trip;
     * the APK waits, ready, and installs at the stop.
     */
    fun install(context: Context) {
        val ready = _state.value as? UpdateState.Ready ?: return
        if (DriveState.running.value || DriveState.waiting.value) return
        installingSinceMs = System.currentTimeMillis()
        _state.value = UpdateState.Installing(ready.version)
        // Copying the APK to the installer takes seconds on slow storage (head units): off the main thread.
        thread(name = "zenith-install") { commit(context.applicationContext, ready) }
    }

    private fun commit(context: Context, ready: UpdateState.Ready) {
        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        var driving = false
        runCatching {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("zenith.apk", 0, ready.file.length()).use { out ->
                    ready.file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // A drive started while the APK was being copied: not now, at the stop.
                driving = DriveState.running.value || DriveState.waiting.value
                if (!driving) {
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    val callback = PendingIntent.getBroadcast(context, 0, Intent(context, UpdateReceiver::class.java), flags)
                    // Written at once: Android ends this process as the new version goes in.
                    if (MainActivity.inFront) prefs(context).edit(commit = true) { putLong(KEY_REOPEN, System.currentTimeMillis()) }
                    session.commit(callback.intentSender)
                }
            }
            if (driving) {
                runCatching { installer.abandonSession(sessionId) }
                _state.value = UpdateState.Ready(ready.version, ready.file)
            }
        }.onFailure {
            Log.w("Zenith", "update install", it)
            // A session left open would keep its copy of the APK until the next reboot.
            if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
            refuse(ready.version.build())
            _state.value = UpdateState.Failed("Installation impossible : ${it.message}")
        }
    }

    /** The install screen was shown (or dismissed): wait for the installer result. */
    fun confirmationShown() {
        val pending = _state.value as? UpdateState.NeedsConfirmation ?: return
        installingSinceMs = System.currentTimeMillis()
        _state.value = UpdateState.Installing(pending.version)
    }

    internal fun needsConfirmation(intent: Intent) {
        val version = (_state.value as? UpdateState.Installing)?.version ?: return
        _state.value = UpdateState.NeedsConfirmation(version, intent)
    }

    /** Refused by the phone itself: keep the APK and ask the driver to let it through. */
    internal fun blocked(context: Context, message: String, playProtect: Boolean = false) {
        val version = (_state.value as? UpdateState.Installing)?.version
        val file = dir(context).listFiles()?.filter { it.name.endsWith(".apk") }?.maxByOrNull { it.lastModified() }
        if (version == null || file == null) {
            failed(message)
            return
        }
        Log.w("Zenith", "update blocked: $message")
        _state.value = UpdateState.Blocked(version, file, playProtect)
    }

    /** After the blocker was turned off: install the kept APK again. */
    fun retry() {
        val blocked = _state.value as? UpdateState.Blocked ?: return
        _state.value = if (blocked.file.exists()) UpdateState.Ready(blocked.version, blocked.file, asked = true) else UpdateState.Idle
    }

    /**
     * "Plus tard" in the blocked window: the APK waits on the phone, the banner stays. Left alone
     * longer than after a plain "Plus tard": the phone says no, not the driver.
     */
    fun dismissBlocked() {
        val blocked = _state.value as? UpdateState.Blocked ?: return
        refuse(blocked.version.build())
        _state.value = UpdateState.PutOff(blocked.version, blocked.file.takeIf { it.exists() })
    }

    /**
     * The driver said later: in the window, or on Android's own screen (cancelled, or left without
     * an answer). The APK waits, a banner stays on home, and the window comes back, sooner each
     * time ([UpdateReminder]); counted across restarts and versions, until an update goes in.
     */
    fun putOff(context: Context) {
        val version = when (val now = _state.value) {
            is UpdateState.Ready -> now.version
            is UpdateState.Installing -> now.version
            else -> return
        }
        val build = version.build() ?: return
        val count = putOffs(context) + 1
        val now = System.currentTimeMillis()
        prefs(context).edit {
            putInt(KEY_PUT_OFFS, count)
            putInt(KEY_PUT_OFFS_FROM, BuildConfig.VERSION_CODE)
            putLong(KEY_PUT_OFF_BUILD, build)
            putLong(KEY_PUT_OFF_AT, now)
        }
        refused = Refusal(build, now, UpdateReminder.holdMs(count, late(context)))
        _state.value = UpdateState.PutOff(version, File(dir(context), "zenith-$build.apk").takeIf { it.exists() })
    }

    /** Zenith can open again by itself once updated: from Android 10, only with "display over other apps". */
    fun reopens(context: Context): Boolean = Build.VERSION.SDK_INT < 29 || Permissions.canOverlay(context)

    /** The driver left Zenith: an update that goes in now does not open it over another app. */
    fun leftFront(context: Context) {
        val prefs = prefs(context)
        if (prefs.contains(KEY_REOPEN)) prefs.edit { remove(KEY_REOPEN) }
    }

    /** This version has just replaced the one before: open again if Zenith was in front, instead of vanishing. */
    fun replaced(context: Context) {
        val prefs = prefs(context)
        val since = System.currentTimeMillis() - prefs.getLong(KEY_REOPEN, 0)
        leftFront(context)
        if (since !in 0..REOPEN_WITHIN_MS || !reopens(context)) return
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        runCatching { context.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Log.w("Zenith", "reopen", it) }
    }

    internal fun installed(context: Context) {
        cleanup(context)
        _state.value = UpdateState.Idle
    }

    /** The install did not go through. [damaged]: Android could not read the APK, it is fetched again. */
    internal fun failed(message: String, damaged: Context? = null) {
        refuse((_state.value as? UpdateState.Installing)?.version?.build())
        damaged?.let { cleanup(it) }
        _state.value = UpdateState.Failed(message)
    }

    private fun refuse(build: Long?) {
        if (build != null) refused = Refusal(build, System.currentTimeMillis(), UpdateStep.HOLD_MS)
    }

    /** "0.1.N" → N. */
    private fun String.build(): Long? = substringAfterLast('.').toLongOrNull()

    /** Deletes the downloaded APKs, but [keep]. */
    private fun cleanup(context: Context, keep: File? = null) {
        dir(context).listFiles()?.forEach { if (it != keep) it.delete() }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun download(url: String, target: File, progress: (Float) -> Unit) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        try {
            check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
            val total = conn.contentLengthLong.takeIf { it > 0 }
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total != null) progress(done.toFloat() / total)
                    }
                }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Receives the installer result. A confirmation request is handed to [MainActivity] through the
 * state: Android blocks activity starts from a receiver while the app is in the background, which
 * used to leave the update hanging with nothing on screen.
 */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                } ?: return
                Updater.needsConfirmation(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.installed(context)
            else -> {
                val message = "Installation refusée ($status) : ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}"
                // Samsung's Auto Blocker refuses apps from outside the stores and answers "blocked",
                // or simply "failed" / "aborted" after its own notice: the window explains the way out.
                val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
                when {
                    // Play Protect, Android's app verifier, answers "aborted" too: only the message tells it
                    // from a "cancel" (INSTALL_FAILED_VERIFICATION_FAILURE or _TIMEOUT).
                    "INSTALL_FAILED_VERIFICATION" in message -> Updater.blocked(context, message, playProtect = true)
                    status == PackageInstaller.STATUS_FAILURE_BLOCKED -> Updater.blocked(context, message)
                    samsung && (status == PackageInstaller.STATUS_FAILURE || status == PackageInstaller.STATUS_FAILURE_ABORTED) ->
                        Updater.blocked(context, message)
                    // Cancelled on Android's screen: a "later". One arriving late, after another offer, changes nothing.
                    status == PackageInstaller.STATUS_FAILURE_ABORTED ->
                        if (Updater.state.value is UpdateState.Installing) Updater.putOff(context)
                    else -> Updater.failed(message, damaged = context.takeIf { status == PackageInstaller.STATUS_FAILURE_INVALID })
                }
            }
        }
    }
}
