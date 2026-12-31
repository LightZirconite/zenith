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
import androidx.compose.runtime.mutableIntStateOf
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
import zenith.core.MapRelief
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

    /** Only the pace and detail of the simple map may change during a drive, never the map engine. */
    var mapStage by mutableIntStateOf(0)
        private set

    /** The scenery, now. */
    val level: Fluidity get() = base.mapLevel(mapStage).under(strain)

    /** What this device is, before anything was learned. */
    private var device = Fluidity.FULL
    private var loaded = false
    private var choicePending = false
    private val strains = StrainWatch()
    private val main = Handler(Looper.getMainLooper())

    /** What the drive under way costs (its battery, its heat, its pictures), for the settings' page; null: no drive. */
    private var meter: DriveMeter? = null
    // The frame listener runs on its own thread, replaced whenever the window changes.
    private val screenLock = Any()
    private var screenWatch: FrameWatch? = null
    private var relief: MapRelief? = null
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
        if (loaded && (!opening || meter != null)) return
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

    /** A drive may have started while settings were open: keep its map until it ends. */
    fun chosen(context: Context) {
        prefs(context).edit { remove(LEARNED) }
        if (!loaded) return
        saidStruggles = false
        saidKeepsUp = false
        choicePending = meter != null
        if (choicePending) {
            synchronized(screenLock) { relief = null }
            return
        }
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
    private val judging: Boolean get() = inFront && MainActivity.inFront && strain == Strain.NONE

    private val canLighten: Boolean
        get() = !choicePending && base == Fluidity.MINIMAL && UserSettings.state.value.fluidity == Fluidity.Choice.AUTO

    /**
     * Counts the pictures of [window] until the function returned is called: during a drive, the app in
     * front and whole.
     */
    fun watch(window: Window): () -> Unit {
        val app = window.context.applicationContext
        val watch = screenWatch ?: return {}
        // Off the main thread: measuring must not cost what it measures.
        val thread = HandlerThread("zenith-frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            // The very first picture of a window is always long.
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L || !judging) return@OnFrameMetricsAvailableListener
            // The simple map is part of the window. Measure actual rendering, never the deliberate
            // wait between two map pictures. Charging (including a head unit) makes no difference.
            val ms = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6
            if (ms <= 0) return@OnFrameMetricsAvailableListener
            synchronized(screenLock) {
                if (screenWatch !== watch) return@OnFrameMetricsAvailableListener
                if (watch.frame(ms)) {
                    val verdict = watch.verdict
                    main.post { if (screenWatch === watch) judged(app, verdict, map = false) }
                }
                val current = relief ?: return@OnFrameMetricsAvailableListener
                if (canLighten && current.frame(ms, isMap = false)) {
                    val stage = current.stage
                    main.post {
                        // The drive may have ended while this change was waiting on the main thread.
                        if (relief === current && canLighten) mapStage = stage
                    }
                }
            }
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
        if (watch.frame(ms.toDouble())) judged(context.applicationContext, watch.verdict, map = true)
    }

    private fun judged(app: Context, verdict: FrameWatch.Verdict, map: Boolean) {
        // The driver has just chosen a level: it is not ours to change any more.
        if (choicePending || UserSettings.state.value.fluidity != Fluidity.Choice.AUTO) return
        val now = System.currentTimeMillis()
        when (verdict) {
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
        synchronized(screenLock) {
            screenWatch = FrameWatch()
            relief = if (canLighten) MapRelief() else null
        }
        mapWatch = FrameWatch(FrameWatch.mapLateMs(base.mapFrameMs))
    }

    /** The battery, now and then. */
    fun battery(percent: Int?, charging: Boolean) {
        meter?.battery(percent?.toDouble(), charging, SystemClock.elapsedRealtime())
    }

    /** Kept for the page; [real]: not a simulated drive, which says nothing of a real one. */
    fun driveEnded(context: Context, real: Boolean) {
        val screen = synchronized(screenLock) {
            relief = null
            screenWatch.also { screenWatch = null }
        }
        val figures = meter?.figures(SystemClock.elapsedRealtime(), screen, mapWatch?.takeIf { it.shown > 0 })
        meter = null
        mapWatch = null
        mapStage = 0
        if (choicePending) {
            choicePending = false
            apply(context)
            spare(context.applicationContext)
        }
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
    var lastMs = 0L
    while (true) {
        val gap = gapMs()
        val drawn = withFrameNanos { now ->
            // SteadyClock caps a step at 50 ms for animations. Count the full wait for a slower
            // map (up to 100 ms), but keep giving animations their steady time.
            val realMs = (now + SteadyClock.behindNs) / 1_000_000L
            if (realMs - lastMs < gap) return@withFrameNanos false
            lastMs = realMs
            onFrame(now)
            true
        }
        // Wakes a little before the picture it wants. If early, try again on the next display tick.
        if (drawn && gap > REST_FROM_MS) delay(gap - WAKE_EARLY_MS)
    }
}

private const val REST_FROM_MS = 20L
private const val WAKE_EARLY_MS = 14L
