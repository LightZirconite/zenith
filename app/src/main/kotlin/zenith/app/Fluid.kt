package zenith.app

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.core.content.edit
import kotlinx.coroutines.delay
import zenith.core.Fluidity
import zenith.core.FrameWatch

/**
 * How much Zenith draws on this device (core [Fluidity]): from its version, its memory and Google's
 * rating, lowered one step when the pictures were seen coming late in two openings of the app
 * ([FrameWatch]), or the driver's choice. A level found by watching waits for the next opening:
 * nothing changes under the driver's eyes. Main thread, but for the frame listener.
 */
object Fluid {
    var level by mutableStateOf(Fluidity.FULL)
        private set

    /** What this device is, before anything was seen. */
    var device = Fluidity.FULL
        private set

    private var loaded = false

    /** At the opening of the screen, and of a drive started without it. */
    fun init(context: Context) {
        UserSettings.init(context)
        if (!loaded) {
            device = runCatching { read(context) }.getOrDefault(Fluidity.FULL)
            loaded = true
        }
        apply(context)
        Log.i("Zenith", "fluidity: device $device, drawn $level")
    }

    /** The setting was changed: at once. Back to automatic, what was seen before is forgotten. */
    fun chosen(context: Context) {
        prefs(context).edit {
            remove(SEEN)
            remove(STRIKES)
        }
        if (loaded) apply(context)
    }

    private fun apply(context: Context) {
        val seen = prefs(context).getString(SEEN, null)?.let { name -> Fluidity.entries.firstOrNull { it.name == name } }
        level = Fluidity.of(UserSettings.state.value.fluidity, device, seen)
    }

    private fun read(context: Context): Fluidity {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return Fluidity.ofAndroid(
            api = Build.VERSION.SDK_INT,
            memoryMb = memory.totalMem / (1024 * 1024),
            lowRam = manager.isLowRamDevice,
            performanceClass = if (Build.VERSION.SDK_INT >= 31) Build.VERSION.MEDIA_PERFORMANCE_CLASS else 0,
        )
    }

    /** Watches the pictures of [window] while the level is automatic and can still go down. */
    fun watch(window: Window) {
        if (UserSettings.state.value.fluidity != Fluidity.Choice.AUTO || level == Fluidity.entries.last()) return
        val app = window.context.applicationContext
        val watch = FrameWatch()
        val drawn = level
        // Off the main thread: measuring must not cost what it measures.
        val thread = HandlerThread("zenith-frames").apply { start() }
        val listener = object : Window.OnFrameMetricsAvailableListener {
            override fun onFrameMetricsAvailable(w: Window, metrics: FrameMetrics, dropped: Int) {
                // The very first picture of a window is always long.
                if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
                if (!watch.frame(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6)) return
                struggled(app, drawn)
                w.decorView.post { runCatching { w.removeOnFrameMetricsAvailableListener(this) } }
                thread.quitSafely()
            }
        }
        runCatching { window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }.onFailure { thread.quitSafely() }
    }

    private fun struggled(context: Context, drawn: Fluidity) {
        // The driver has just chosen a level: it is not ours to change any more.
        if (UserSettings.state.value.fluidity != Fluidity.Choice.AUTO) return
        val p = prefs(context)
        val strikes = p.getInt(STRIKES, 0) + 1
        p.edit {
            if (strikes >= FrameWatch.STRIKES) {
                putString(SEEN, drawn.lighter().name)
                remove(STRIKES)
            } else {
                putInt(STRIKES, strikes)
            }
        }
        Log.i("Zenith", "fluidity: $drawn is too much for this device ($strikes)")
    }

    private fun prefs(context: Context) = context.getSharedPreferences("zenith_fluidity", Context.MODE_PRIVATE)

    private const val SEEN = "seen"
    private const val STRIKES = "strikes"
}

/** The setting, where this device draws it at all ([Fluid]). */
val SettingsState.flies: Boolean get() = flight && Fluid.level.flight
val SettingsState.skyDrawn: Boolean get() = weatherFx && Fluid.level.weather
val SettingsState.canvasShown: Boolean get() = spotifyCanvas && Fluid.level.backdrop

/**
 * Calls [onFrame] with the frame's time, at least [gapMs] apart, for ever: a slow scene does not
 * need the 120 pictures a second of the screen, and between two of them the phone rests.
 */
suspend fun everyFrame(gapMs: () -> Long, onFrame: (nanos: Long) -> Unit) {
    var last = 0L
    while (true) {
        val gap = gapMs()
        withFrameNanos { now ->
            if (now - last >= gap * 1_000_000L) {
                last = now
                onFrame(now)
            }
        }
        // Wakes a little before the picture it wants.
        if (gap > REST_FROM_MS) delay(gap - WAKE_EARLY_MS)
    }
}

private const val REST_FROM_MS = 20L
private const val WAKE_EARLY_MS = 14L
