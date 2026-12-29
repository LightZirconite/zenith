package zenith.app

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import zenith.core.DriveFigures
import zenith.core.DriveMeter
import zenith.core.FluidFacts
import zenith.core.FluidMemory
import zenith.core.FluidReport
import zenith.core.Fluidity
import zenith.core.FrameWatch
import zenith.core.Strain
import zenith.core.StrainWatch

/**
 * How much Zenith draws on this device (core [Fluidity]): from its version, its memory and Google's
 * rating, corrected by what its pictures showed over the openings of the app ([FluidMemory]), or the
 * driver's choice. That one, [base], waits for the next opening: the map does not change under the
 * driver's eyes. While the phone is hot or saves its battery, the scenery is lightened at once
 * ([level]). Main thread, but for the frame listener.
 */
object Fluid {
    /** What this device is drawn at: the map, the take-off. */
    var base by mutableStateOf(Fluidity.FULL)
        private set

    /** Why the phone is to be spared at the moment; nothing where the driver has chosen the level. */
    var strain by mutableStateOf(Strain.NONE)
        private set

    /** The scenery, now. */
    val level: Fluidity get() = base.under(strain)

    /** What this device is, before anything was learned. */
    private var device = Fluidity.FULL
    private var loaded = false
    private val strains = StrainWatch()
    private val main = Handler(Looper.getMainLooper())

    /** What the drive under way costs (its battery, its heat, its pictures), for the settings' page; null: no drive. */
    private var meter: DriveMeter? = null
    @Volatile
    private var screenWatch: FrameWatch? = null
    private var mapWatch: FrameWatch? = null

    /** The app is in front, whole: the small window and a split screen say more of the other app than of Zenith. */
    @Volatile
    private var inFront = false

    /** Said once per opening of the app, each. */
    private var saidStruggles = false
    private var saidKeepsUp = false

    /** For the screen, or a drive started without it. [opening]: the app is opened, what was learned counts from now. */
    fun init(context: Context, opening: Boolean) {
        val app = context.applicationContext
        UserSettings.init(app)
        if (loaded && !opening) return
        if (!loaded) {
            device = runCatching { read(app) }.getOrDefault(Fluidity.FULL)
            loaded = true
            watchStrain(app)
        }
        remember(app, memory(app).opened(device, System.currentTimeMillis()))
        saidStruggles = false
        saidKeepsUp = false
        apply(app)
        Log.i("Zenith", "fluidity: device $device, drawn $base, $strain")
    }

    /** The setting was changed: at once. Back to automatic, what was learned before is forgotten. */
    fun chosen(context: Context) {
        prefs(context).edit { remove(LEARNED) }
        if (!loaded) return
        apply(context)
        spare(context.applicationContext)
    }

    private fun apply(context: Context) {
        base = Fluidity.of(UserSettings.state.value.fluidity, device, memory(context))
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

    // ---- Heat and battery saver ----

    /** Android tells of both by itself: nothing is asked in a loop. */
    private fun watchStrain(app: Context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = spare(app)
        }
        runCatching {
            ContextCompat.registerReceiver(app, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching { app.getSystemService(PowerManager::class.java).addThermalStatusListener(app.mainExecutor) { spare(app) } }
        }
        spare(app)
    }

    private fun spare(app: Context) {
        val power = app.getSystemService(PowerManager::class.java) ?: return
        val heat = if (Build.VERSION.SDK_INT >= 29) runCatching { StrainWatch.ofAndroid(power.currentThermalStatus) }.getOrDefault(Strain.NONE) else Strain.NONE
        val now = SystemClock.elapsedRealtime()
        val read = strains.update(heat, power.isPowerSaveMode, now)
        val before = strain
        strain = if (UserSettings.state.value.fluidity == Fluidity.Choice.AUTO) read else Strain.NONE
        meter?.strain(strain, now)
        if (strain != before) Log.i("Zenith", "fluidity: $before to $strain, drawn $level")
        // Cooler, but the scenery waits to be sure: asked again then, even without news.
        main.removeCallbacksAndMessages(this)
        if (strains.cooling) main.postAtTime({ spare(app) }, this, SystemClock.uptimeMillis() + StrainWatch.CALM_MS)
    }

    // ---- The pictures ----

    /** Only what says something of this device at its level is judged. */
    private val judging: Boolean get() = inFront && strain == Strain.NONE

    /**
     * Counts the pictures of [window] until the function returned is called: during a drive, the app in
     * front and whole.
     */
    fun watch(window: Window): () -> Unit {
        val app = window.context.applicationContext
        // Off the main thread: measuring must not cost what it measures.
        val thread = HandlerThread("zenith-frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            // The very first picture of a window is always long.
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L || !judging) return@OnFrameMetricsAvailableListener
            val watch = screenWatch ?: return@OnFrameMetricsAvailableListener
            if (watch.frame(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6)) main.post { judged(app, watch, map = false) }
        }
        inFront = true
        runCatching { window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
        return {
            inFront = false
            runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
        }
    }

    /** The map took [ms] to draw the camera's last move. */
    fun mapDrew(context: Context, ms: Long) {
        val watch = mapWatch ?: return
        if (!judging || ms > FrameWatch.MAP_ASLEEP_MS) return
        if (watch.frame(ms.toDouble())) judged(context.applicationContext, watch, map = true)
    }

    private fun judged(app: Context, watch: FrameWatch, map: Boolean) {
        // The driver has just chosen a level: it is not ours to change any more.
        if (UserSettings.state.value.fluidity != Fluidity.Choice.AUTO) return
        val now = System.currentTimeMillis()
        when (watch.verdict) {
            FrameWatch.Verdict.STRUGGLES -> if (!saidStruggles) {
                saidStruggles = true
                remember(app, memory(app).struggled(base, now))
                Log.i("Zenith", "fluidity: $base is too much for this device")
            }
            // The map is the heaviest: without it, the rest proves nothing.
            FrameWatch.Verdict.KEEPS_UP -> if (!saidKeepsUp && !saidStruggles && (map || base.simpleMap)) {
                saidKeepsUp = true
                remember(app, memory(app).keptUp(base, device, now))
            }
            FrameWatch.Verdict.NONE -> Unit
        }
    }

    // ---- The drive's figures ----

    fun driveStarted() {
        val now = SystemClock.elapsedRealtime()
        meter = DriveMeter(now).also { it.strain(strain, now) }
        screenWatch = FrameWatch()
        mapWatch = FrameWatch(FrameWatch.mapLateMs(base.mapFrameMs))
    }

    /** The battery, now and then. */
    fun battery(percent: Int?, charging: Boolean) {
        meter?.battery(percent?.toDouble(), charging, SystemClock.elapsedRealtime())
    }

    /** Kept for the page; [real]: not a simulated drive, which says nothing of a real one. */
    fun driveEnded(context: Context, real: Boolean) {
        val figures = meter?.figures(SystemClock.elapsedRealtime(), screenWatch, mapWatch?.takeIf { it.shown > 0 })
        meter = null
        screenWatch = null
        mapWatch = null
        if (real && figures != null && figures.durationMs >= WORTH_KEEPING_MS) prefs(context).edit { putString(LAST_DRIVE, figures.text()) }
    }

    /** The page « Relevé de fluidité ». */
    suspend fun report(context: Context): List<FluidReport.Line> {
        val data = DriveState.data.value
        // Adding up the app's memory takes a moment.
        val usedMb = withContext(Dispatchers.Default) { runCatching { (Debug.getPss() / 1024).toInt() }.getOrNull()?.takeIf { it > 0 } }
        return FluidReport.lines(
            FluidFacts(
                choice = UserSettings.state.value.fluidity,
                device = device,
                base = base,
                now = level,
                strain = strain,
                memory = memory(context),
                readMs = data.readMs,
                readPacked = data.readPacked,
                usedMb = usedMb,
                drive = DriveFigures.of(prefs(context).getString(LAST_DRIVE, null)),
            ),
        )
    }

    private fun memory(context: Context): FluidMemory = FluidMemory.of(prefs(context).getString(LEARNED, null))

    private fun remember(context: Context, memory: FluidMemory) = prefs(context).edit { putString(LEARNED, memory.text()) }

    private fun prefs(context: Context) = context.getSharedPreferences("zenith_fluidity", Context.MODE_PRIVATE)

    private const val LEARNED = "learned"
    private const val LAST_DRIVE = "last_drive"

    /** A drive shorter than this says nothing: the one before is kept. */
    private const val WORTH_KEEPING_MS = 2 * 60_000L
}

/** The setting, where this device draws it at all ([Fluid]). */
val SettingsState.flies: Boolean get() = flight && Fluid.level.flight

/** The Canvas plays; else, where the setting is on, a still picture has its place ([MusicBackdrop]). */
val SettingsState.canvasShown: Boolean get() = spotifyCanvas && Fluid.level.movingVideo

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
