package zenith.app

import android.Manifest
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.util.Rational
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import zenith.core.FluidReport
import java.io.File

class MainActivity : ComponentActivity() {
    /** Bumped on every onResume: permissions and updates are re-checked when the user comes back. */
    private val resumes = MutableStateFlow(0)

    /** "Car connected · tap to start" notification was tapped. */
    private val startRequested = MutableStateFlow(false)

    /** The notification that asks for the update was touched ([UpdateNotice]). */
    private val updateRequested = MutableStateFlow(false)
    private val inPip = MutableStateFlow(false)

    /** Driving: leaving Zenith (for Waze, Maps…) shrinks it into a picture-in-picture window. */
    private var pipWanted = false
    /** The radar now alerting, for the small window's « Ignorer ». */
    private var pipRadar: String? = null

    /**
     * Opened by [openSmallWindow]: the activity goes into its small window once resumed, showing
     * the small window's content meanwhile (no take-off flight, no music paused for it).
     */
    private val openingSmall = MutableStateFlow(false)

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        val prefs = getSharedPreferences("zenith", MODE_PRIVATE)
        UserSettings.init(this)
        // Not an opening when Android only makes the screen again (the phone turned dark or light).
        Fluid.init(this, opening = savedInstanceState == null)
        // A practice that ended badly (crash, phone restarted) left the phone silenced: put back now.
        if (!DriveState.running.value && !DriveState.waiting.value) PracticeSilence.restore(this)
        UiSound.init(this)
        SpotifyAuth.init(this)
        inPip.value = isInPictureInPictureMode
        handleIntent(intent)
        // Every movement of the app follows the steady clock ([SteadyClock]).
        val frames = AndroidUiDispatcher.CurrentThread
        val recomposer = window.decorView.createLifecycleAwareWindowRecomposer(frames + SteadyClock(frames[MonotonicFrameClock]!!), lifecycle)
        setContent(recomposer) {
            val context = LocalContext.current
            val running by DriveState.running.collectAsStateWithLifecycle()
            val pause by UserSettings.paused.collectAsStateWithLifecycle()
            if (pause != null) {
                val count by resumes.collectAsStateWithLifecycle()
                val location = remember(count) { Permissions.read(context).location }
                ZenithTheme(UserSettings.state.value.appearance) {
                    ResumeDrive(location) {
                        if (location) DriveService.resume(context)
                        else openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    }
                }
                return@setContent
            }
            val snapshot by DriveState.snapshot.collectAsStateWithLifecycle()
            val gps by DriveState.gps.collectAsStateWithLifecycle()
            val data by DriveState.data.collectAsStateWithLifecycle()
            val radars by DriveState.nearbyRadars.collectAsStateWithLifecycle()
            val zones by DriveState.nearbyZones.collectAsStateWithLifecycle()
            val update by Updater.state.collectAsStateWithLifecycle()
            val resumeCount by resumes.collectAsStateWithLifecycle()
            val pip by inPip.collectAsStateWithLifecycle()
            val smallSoon by openingSmall.collectAsStateWithLifecycle()
            val demo by DriveState.demo.collectAsStateWithLifecycle()
            val origin by DriveState.origin.collectAsStateWithLifecycle()
            // The driving-test practice: its own screen, no music, no small window, the screen may sleep.
            val practicing = running && origin == DriveOrigin.PRACTICE
            val settings by UserSettings.state.collectAsStateWithLifecycle()
            val media by NowPlaying.state.collectAsStateWithLifecycle()
            val startNow by startRequested.collectAsStateWithLifecycle()
            val spotify by SpotifyAuth.state.collectAsStateWithLifecycle()
            var showSettings by remember { mutableStateOf(false) }
            var crashReport by remember { mutableStateOf(CrashGuard.report(context)) }
            val scope = rememberCoroutineScope()
            val pairLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }
            val view = LocalView.current
            val navApps = remember(resumeCount) { NavApp.installed(context) }
            var permissionResults by remember { mutableIntStateOf(0) }
            val permissions = remember(resumeCount, permissionResults) { Permissions.read(context) }
            // The phone's location switch flipped from the quick settings, Zenith still in front: read again.
            DisposableEffect(Unit) {
                val receiver = object : android.content.BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) {
                        permissionResults++
                    }
                }
                val filter = android.content.IntentFilter(android.location.LocationManager.MODE_CHANGED_ACTION)
                runCatching { ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
                onDispose { runCatching { context.unregisterReceiver(receiver) } }
            }
            var onboarded by remember { mutableStateOf(prefs.getBoolean(KEY_ONBOARDED, false)) }
            var samsungSleepDone by remember { mutableStateOf(prefs.getBoolean(KEY_SAMSUNG_SLEEP, false)) }
            // A paired car may start a drive by itself: like the motion start, it needs the location "all the time".
            val carStart = settings.autoStart && CarLink.supported && settings.cars.isNotEmpty()
            // Every permission is required (the music's notification access aside): the welcome screen
            // comes back whenever one is missing, a new one or one taken back (never during a drive).
            // Seen already, it comes back only once a second reading, a moment after the app opens, still
            // finds one missing: a phone just waking up may answer wrongly, and the page would flash by.
            var sure by remember { mutableStateOf(!onboarded) }
            LaunchedEffect(Unit) {
                if (sure) return@LaunchedEffect
                delay(500)
                permissionResults++
                sure = true
            }
            val showWelcome = !running && sure && (!onboarded || permissions.missing(settings.motionWanted, settings.autoStart, carStart, spotify.connected) > 0)
            // "Car connected · tap to start" notification.
            LaunchedEffect(startNow, permissions.location) {
                if (startNow && permissions.location) {
                    startRequested.value = false
                    DriveService.start(context)
                }
            }

            // Activity granted: the location "all the time" is asked right after, without another tap.
            var chainBackground by remember { mutableStateOf(false) }
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
                permissionResults++
                if (!showWelcome && result[Manifest.permission.ACCESS_FINE_LOCATION] == true) DriveService.start(context)
                if (result[Manifest.permission.ACTIVITY_RECOGNITION] == true) chainBackground = true
            }
            // "Démarrage automatique": activity recognition first, then the location "all the time".
            val onMotion = {
                val details = { Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")) }
                val activity = Motion.activityPermission()
                when {
                    !permissions.activity && activity != null -> requestOrSettings(arrayOf(activity), { launcher.launch(it) }, details)
                    // Android 11+ answers this one with its own settings page ("Toujours autoriser").
                    !permissions.backgroundLocation && Build.VERSION.SDK_INT >= 29 ->
                        requestOrSettings(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), { launcher.launch(it) }, details)
                    else -> Unit
                }
            }
            // The car start: the location "all the time" alone (Android 11+ answers with its settings page).
            val onBackgroundLocation = {
                if (Build.VERSION.SDK_INT >= 29) {
                    requestOrSettings(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), { launcher.launch(it) }) {
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    }
                }
            }
            LaunchedEffect(chainBackground, permissions) {
                if (chainBackground) {
                    chainBackground = false
                    if (permissions.activity && !permissions.backgroundLocation) onMotion()
                }
            }
            val onLocation = {
                requestOrSettings(Permissions.locationPermissions(), { launcher.launch(it) }) {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                }
            }
            val onNotifications = {
                val permission = Permissions.notificationPermission()
                val screen = { Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName) }
                if (permission == null) openSettings(screen()) else requestOrSettings(arrayOf(permission), { launcher.launch(it) }, screen)
            }
            // Notification access, Android 13+ for an app installed outside a store: the first try is
            // blocked, then the app info screen offers the unlock, then the switch works.
            var mediaStep by remember { mutableIntStateOf(prefs.getInt(KEY_MEDIA_STEP, 0)) }
            val onMedia = {
                if (Build.VERSION.SDK_INT >= 33 && mediaStep == 1) {
                    openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    mediaStep = 2
                } else {
                    openSettings(NowPlaying.accessIntent(context))
                    if (Build.VERSION.SDK_INT >= 33) mediaStep = 1
                }
                prefs.edit { putInt(KEY_MEDIA_STEP, mediaStep) }
            }
            // While driving: screen stays on, and leaving the app opens the picture-in-picture window.
            // Not in practice: the phone is in a pocket, its screen goes off as usual (the
            // vibrations go on) and nothing opens over another app.
            LaunchedEffect(running, practicing) {
                pipWanted = running && !practicing
                updatePip()
                if (running && !practicing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                // The drive ended in the small window (parked, car gone, demo over): it closes
                // instead of staying frozen on the last speed over Waze.
                if (!running && inPip.value) finishAndRemoveTask()
            }
            val alerting = snapshot?.alerts?.firstOrNull()?.radar?.id.takeIf { running && !practicing }
            // The pictures are counted while the drive has the whole screen ([Fluid.watch]).
            val place = LocalConfiguration.current
            DisposableEffect(running, pip, smallSoon, place) {
                val stop = if (running && !pip && !smallSoon && !isInMultiWindowMode) Fluid.watch(window) else null
                onDispose { stop?.invoke() }
            }
            LaunchedEffect(alerting) {
                if (alerting == pipRadar) return@LaunchedEffect
                pipRadar = alerting
                updatePip()
            }
            // Each return to the app, then every 2 minutes while it stays in front: a new version never waits.
            LaunchedEffect(Unit) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        Updater.checkIfDue(context)
                        delay(2 * 60_000L)
                    }
                }
            }
            // Activity recognition follows the setting and the permissions (renewed at each start too).
            LaunchedEffect(permissions.motion, settings.motionWanted) { Motion.sync(context) }
            // Music bar: picks up a notification access granted during the drive.
            LaunchedEffect(resumeCount, running, practicing) { if (running && !practicing) NowPlaying.start(context) }
            // Asked for by the driver: installed as soon as it is downloaded; otherwise its window on
            // home offers it first (below). Driving: it waits for the stop (installing restarts
            // Zenith, the drive would end).
            val offer = update as? UpdateState.Ready
            val waiting by DriveState.waiting.collectAsStateWithLifecycle()
            LaunchedEffect(offer, running, waiting, permissions.installs) {
                if (offer?.asked == true && !running && !waiting && permissions.installs) Updater.install(context)
            }
            // Asked for by the notification left at the arrival; on the road again, at the next stop.
            val updateNow by updateRequested.collectAsStateWithLifecycle()
            LaunchedEffect(updateNow, running, waiting) {
                if (!updateNow || running || waiting) return@LaunchedEffect
                updateRequested.value = false
                scope.launch { Updater.installWaiting(context) }
            }
            // Android's own "update?" screen, opened only while Zenith is in front (it would be
            // blocked otherwise), and never over a drive.
            LaunchedEffect(update, resumeCount, running) {
                val pending = update as? UpdateState.NeedsConfirmation ?: return@LaunchedEffect
                if (running) return@LaunchedEffect
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
                runCatching { startActivity(pending.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                Updater.confirmationShown()
            }

            // After an update, once, on home: what this version brings (also from the settings).
            val whatsNew by WhatsNew.state.collectAsStateWithLifecycle()
            // A drive started meanwhile: the window goes, it does not come back after the drive.
            LaunchedEffect(running) { if (running) WhatsNew.close() }
            val whatsNewWanted = onboarded && !showWelcome && !showSettings && !running
            // A new version is downloaded: its window, on home, nothing else open, once the last
            // trip's summary has left.
            val lastTrip by DriveState.lastTrip.collectAsStateWithLifecycle()
            var offerReady by remember { mutableStateOf(false) }
            val offerWanted = offer != null && !offer.asked && whatsNewWanted && !waiting && lastTrip == null && whatsNew == WhatsNewState.Closed
            LaunchedEffect(offerWanted) {
                offerReady = false
                if (!offerWanted) return@LaunchedEffect
                delay(900)
                offerReady = true
            }
            // Once, for whoever had turned the automatic start off ([UserSettings.autoStartInvitePending]):
            // after the "what's new" window, on home, nothing else open.
            var autoInvite by remember { mutableStateOf(UserSettings.autoStartInvitePending(context)) }
            var autoInviteReady by remember { mutableStateOf(false) }
            val autoInviteWanted = autoInvite && !settings.autoStart && whatsNewWanted && whatsNew == WhatsNewState.Closed &&
                update !is UpdateState.Blocked && offer == null
            LaunchedEffect(autoInviteWanted) {
                autoInviteReady = false
                if (!autoInviteWanted) return@LaunchedEffect
                delay(1_600)
                autoInviteReady = true
            }
            LaunchedEffect(whatsNewWanted, resumeCount) {
                if (!whatsNewWanted) return@LaunchedEffect
                // A moment on home first: the welcome screen or the flight back are still settling.
                delay(900)
                WhatsNew.afterUpdate(context)
            }

            val screen = when {
                showWelcome -> Screen.WELCOME
                practicing -> Screen.PRACTICE
                showSettings -> Screen.SETTINGS
                else -> Screen.DRIVE
            }
            // No Play Store (some head units): no Play Protect either.
            val playStore = remember(resumeCount) { runCatching { packageManager.getPackageInfo(PLAY_STORE, 0) }.isSuccess }
            // Asked again at each return: the driver may just have turned it off.
            val protects by PlayProtect.on.collectAsStateWithLifecycle()
            val refusal = update as? UpdateState.Blocked
            LaunchedEffect(playStore, resumeCount, offer != null, refusal != null, showSettings) {
                if (playStore && (offer != null || refusal != null || showSettings)) PlayProtect.refresh(context)
            }
            // It had refused the update and has just been turned off: the update goes in by itself.
            var refusedWhileOn by remember { mutableStateOf(false) }
            LaunchedEffect(refusal, protects) {
                if (refusal?.playProtect != true || protects == true) {
                    refusedWhileOn = refusal?.playProtect == true
                } else if (protects == false && refusedWhileOn) {
                    refusedWhileOn = false
                    Updater.retry()
                }
            }
            val silenceAccess = remember(resumeCount) { PracticeSilence.policyAccess(context) }
            if (pip || smallSoon) {
                ZenithTheme(settings.appearance) {
                    PipScreen(snapshot, radars, zones, media = media, canvas = settings.canvasShown, canvasFirst = settings.canvasFirst)
                }
            } else ZenithTheme(settings.appearance) { Box(Modifier.fillMaxSize()) {
                PushedScreens(
                    screen,
                    depth = { it.depth },
                    backTo = Screen.DRIVE.takeIf { screen == Screen.SETTINGS },
                    onBack = {
                        UiSound.play(UiSound.Kind.CLOSE, view)
                        showSettings = false
                    },
                ) { shown ->
                when (shown) {
                Screen.SETTINGS -> SettingsScreen(
                    settings = settings,
                    version = remember { runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty() },
                    onChange = { change -> UserSettings.update(context, change) },
                    onPairCar = {
                        if (CarLink.supported) {
                            CarLink.pair(
                                context,
                                launch = { sender -> pairLauncher.launch(IntentSenderRequest.Builder(sender).build()) },
                                onPaired = { info ->
                                    UserSettings.update(context) { s ->
                                        val car = Car(info.id, info.displayName?.toString() ?: "Voiture ${s.cars.size + 1}")
                                        s.copy(cars = s.cars.filter { it.associationId != car.associationId } + car)
                                    }
                                },
                                onError = { Log.w("Zenith", "car pairing: $it") },
                            )
                        }
                    },
                    onUnpairCar = { car ->
                        if (CarLink.supported) CarLink.unpair(context, car.associationId)
                        UserSettings.update(context) { s -> s.copy(cars = s.cars.filter { it.associationId != car.associationId }) }
                    },
                    onBack = { showSettings = false },
                    onShareTrip = remember(resumeCount) { latestTrip(context) }?.let { trip -> { shareTrip(trip) } },
                    mediaAllowed = permissions.media,
                    onAllowMedia = onMedia,
                    mediaStep = mediaStep,
                    spotify = spotify,
                    onSpotifyConnect = { SpotifyAuth.connect(context) },
                    onSpotifyDisconnect = SpotifyAuth::disconnect,
                    permissions = permissions,
                    onMotionPermission = onMotion,
                    onOverlay = { openSettings(Permissions.overlayIntent(context)) },
                    update = update,
                    onCheckUpdate = { scope.launch { Updater.checkAndDownload(context, force = true) } },
                    onWhatsNew = { scope.launch { WhatsNew.open(context) } },
                    onSamsungSleep = if (Permissions.samsung) ::openSamsungSleep else null,
                    playProtect = protects,
                    onPlayProtect = if (playStore) ::openPlayProtect else null,
                    onStartPractice = {
                        scope.launch {
                            // A drive under way (or waiting for the road) ends first: the practice is a drive of its own.
                            if (DriveState.running.value || DriveState.waiting.value) {
                                DriveService.stop(context)
                                repeat(40) { if (DriveState.running.value || DriveState.waiting.value) delay(50) }
                            }
                            DriveService.startPractice(context)
                            showSettings = false
                        }
                    },
                    onPracticeDemo = {
                        if (!DriveState.running.value && !DriveState.waiting.value) {
                            DriveService.startPracticeDemo(context)
                            showSettings = false
                        } else {
                            UiSound.failed()
                        }
                    },
                    onTestBuzz = { buzz, strength -> Buzzer.play(context, buzz, strength) },
                    silenceAccess = silenceAccess,
                    onSilenceAccess = { openSettings(PracticeSilence.accessIntent()) },
                    canVibrate = remember { Buzzer.available(context) },
                    onShareReport = ::shareReport,
                )
                Screen.PRACTICE -> PracticeScreen(
                    snapshot = snapshot,
                    radars = radars,
                    zones = zones,
                    data = data,
                    demo = demo,
                    silenceAccess = silenceAccess,
                    onStop = {
                        // The simulated drive is no trip: the automatic start is not paused for it.
                        if (DriveState.running.value && !DriveState.demo.value) UserSettings.stoppedByHand(context, DriveState.origin.value)
                        DriveService.stop(context)
                    },
                )
                Screen.WELCOME -> Welcome(
                    permissions = permissions,
                    returning = onboarded,
                    motionWanted = settings.motionWanted,
                    autoStart = settings.autoStart,
                    carStart = carStart,
                    onBackgroundLocation = onBackgroundLocation,
                    onLocation = onLocation,
                    onLocationSwitch = { openSettings(Permissions.locationSettingsIntent()) },
                    onNotifications = onNotifications,
                    onInstalls = { openSettings(Permissions.installsIntent(context)) },
                    onBattery = { openSettings(Permissions.batteryIntent(context)) },
                    onMotion = onMotion,
                    onMedia = onMedia,
                    onOverlay = { openSettings(Permissions.overlayIntent(context)) },
                    mediaStep = mediaStep,
                    spotifyConnected = spotify.connected,
                    spotifyAvailable = spotify.configured,
                    onSpotify = { SpotifyAuth.connect(context) },
                    samsungSleepDone = samsungSleepDone,
                    onSamsungSleep = {
                        openSamsungSleep()
                        prefs.edit { putBoolean(KEY_SAMSUNG_SLEEP, true) }
                        samsungSleepDone = true
                    },
                    onDone = {
                        prefs.edit { putBoolean(KEY_ONBOARDED, true) }
                        onboarded = true
                    },
                )
                Screen.DRIVE -> DriveScreen(
                    running = running,
                    snapshot = snapshot,
                    radars = radars,
                    zones = zones,
                    gps = gps,
                    data = data,
                    update = update,
                    canInstall = permissions.installs,
                    onStart = {
                        if (permissions.location) DriveService.start(context) else launcher.launch(Permissions.locationPermissions())
                    },
                    onPauseDrive = {
                        if (DriveService.pause()) {
                            pipWanted = false
                            openingSmall.value = false
                            pipRadar = null
                            updatePip()
                            finishAndRemoveTask()
                        }
                    },
                    onStop = {
                        if (DriveState.running.value) UserSettings.stoppedByHand(context, DriveState.origin.value)
                        DriveService.stop(context)
                    },
                    onInstallUpdate = {
                        // Driving: never now (Zenith restarts with the update, the alerts would stop);
                        // it is offered again at the stop.
                        if (!permissions.installs) openSettings(Permissions.installsIntent(context))
                        else if (!DriveState.running.value) scope.launch { Updater.installNow(context) }
                    },
                    navApps = navApps,
                    onOpenNavApp = { it.launch(context) },
                    demo = demo,
                    onIgnore = { DriveService.ignore(context, it) },
                    onRestoreIgnored = { DriveService.restoreIgnored(context) },
                    onDemo = { if (permissions.location) DriveService.startDemo(context) },
                    onOpenSettings = { showSettings = true },
                    media = media,
                    mediaCanvas = settings.canvasShown,
                    onMediaOpen = { NowPlaying.open(context) },
                    musicPrompt = permissions.media || spotify.connected,
                    onMusicLaunch = { NowPlaying.openMusicApp(context) },
                    onMediaLike = NowPlaying::toggleLike,
                    onMediaPrevious = NowPlaying::previous,
                    onMediaPlayPause = NowPlaying::playPause,
                    onMediaNext = NowPlaying::next,
                    onMediaSeek = NowPlaying::seekBy,
                    canvasFirst = settings.canvasFirst,
                    crashReport = crashReport,
                    onShareCrash = {
                        crashReport?.let(::shareCrash)
                        CrashGuard.clearReport(context)
                        crashReport = null
                    },
                )
                }
                }
                UpdateWindow(
                    visible = offerWanted && offerReady,
                    offer = offer,
                    installed = BuildConfig.VERSION_NAME,
                    putOffs = remember(offer) { Updater.putOffs(context) },
                    late = remember(offer, resumeCount) { Updater.late(context) },
                    reopens = remember(resumeCount) { Updater.reopens(context) },
                    playProtect = playStore && protects == true,
                    onPlayProtect = ::openPlayProtect,
                    onInstall = { Updater.install(context) },
                    onLater = { Updater.putOff(context) },
                )
                // The phone refused the update (Play Protect, or Samsung's Auto Blocker): how to let it through, then again.
                val blocked = update as? UpdateState.Blocked
                UpdateBlockedWindow(
                    visible = blocked != null && screen == Screen.DRIVE && !running,
                    version = blocked?.version.orEmpty(),
                    playProtect = blocked?.playProtect == true,
                    onSettings = { if (blocked?.playProtect == true) openPlayProtect() else openAutoBlocker() },
                    onRetry = Updater::retry,
                    onLater = Updater::dismissBlocked,
                )
                // Opened from the settings: over them; after an update: on home only, nothing else open.
                val whatsNewOpen = whatsNew != WhatsNewState.Closed && !running && !showWelcome
                WhatsNewWindow(
                    state = whatsNew,
                    visible = whatsNewOpen && blocked == null,
                    onClose = WhatsNew::close,
                )
                AutoStartInviteWindow(
                    visible = autoInviteWanted && autoInviteReady,
                    onAnswer = { on ->
                        UserSettings.answerAutoStartInvite(context, on)
                        autoInvite = false
                    },
                )
            } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // Back from Spotify's sign-in page in the browser.
        intent?.data?.takeIf(SpotifyAuth::isCallback)?.let { SpotifyAuth.finish(this, it) }
        if (intent?.action == ACTION_START_DRIVE) startRequested.value = true
        if (intent?.action == ACTION_OPEN_SMALL_WINDOW) openingSmall.value = true
        if (intent?.action == ACTION_UPDATE) updateRequested.value = true
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        super.onStop()
        visible = false
        Updater.leftFront(this)
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        resumes.value++
        UpdateNotice.cancel(this)
        // The sky over the home screen, from where the phone last was.
        if (UserSettings.paused.value == null) SkyWatch.refreshAtHome(this)
        // Opened by an automatic start: straight into the small window, over what was in front.
        if (openingSmall.value) {
            if (!DriveState.running.value || isInPictureInPictureMode) {
                openingSmall.value = false
            } else {
                window.decorView.post {
                    // A screen without picture-in-picture (some head units): the full screen instead.
                    val entered = runCatching { enterPictureInPictureMode(pipParams()) }.getOrDefault(false)
                    if (!entered) openingSmall.value = false
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        inFront = false
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Before Android 12 there is no auto-enter: do it by hand when the user leaves.
        if (pipWanted && Build.VERSION.SDK_INT < 31) runCatching { enterPictureInPictureMode(pipParams()) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        openingSmall.value = false
    }

    private fun updatePip() {
        runCatching { setPictureInPictureParams(pipParams()) }
    }

    /**
     * Android sizes the window from its shape alone: a wide strip stays low over Waze. A double tap
     * on the window toggles Android's own bigger size.
     */
    private fun pipParams(): PictureInPictureParams = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
        .apply {
            if (Build.VERSION.SDK_INT >= 31) {
                setAutoEnterEnabled(pipWanted)
                setSeamlessResizeEnabled(false)
            }
            // The window's own menu (one tap on it) holds « Ignorer » while a radar alerts.
            setActions(
                listOfNotNull(
                    pipRadar?.let {
                        RemoteAction(Icon.createWithResource(this@MainActivity, R.drawable.ic_ignore), "Ignorer", "Ignorer ce radar", DriveService.ignoreIntent(this@MainActivity, it))
                    },
                ),
            )
        }
        .build()

    /**
     * Shows Android's prompt, or its settings screen once the prompt is blocked: after two
     * refusals Android silently ignores requests, so the button would otherwise do nothing.
     */
    private fun requestOrSettings(permissions: Array<String>, request: (Array<String>) -> Unit, settings: () -> Intent) {
        val prefs = getSharedPreferences("zenith", MODE_PRIVATE)
        val key = "asked_${permissions.first()}"
        val blocked = prefs.getBoolean(key, false) && !shouldShowRequestPermissionRationale(permissions.first())
        if (blocked) {
            openSettings(settings())
        } else {
            prefs.edit { putBoolean(key, true) }
            request(permissions)
        }
    }

    private fun shareCrash(report: String) {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Rapport de plantage Zenith").putExtra(Intent.EXTRA_TEXT, report)
            startActivity(Intent.createChooser(send, "Envoyer le rapport"))
        }.onFailure {
            Log.w("Zenith", "share crash", it)
            UiSound.failed()
        }
    }

    /** « Relevé de fluidité », as a few lines of text. */
    private fun shareReport(lines: List<FluidReport.Line>) {
        runCatching {
            val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()
            val text = FluidReport.text("Zenith $version", "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}", lines)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, FluidReport.TITLE).putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, FluidReport.SHARE))
        }.onFailure {
            Log.w("Zenith", "share report", it)
            UiSound.failed()
        }
    }

    private fun shareTrip(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val send = Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "Partager le trajet"))
        }.onFailure {
            Log.w("Zenith", "share trip", it)
            UiSound.failed()
        }
    }

    /** Samsung puts its Auto Blocker under the security settings; elsewhere the same page is close. */
    private fun openSamsungSleep() {
        for (intent in Permissions.samsungSleepIntents(this)) {
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
        UiSound.failed()
    }

    /**
     * Play Protect's own screen, where the driver turns the scan off (no app can do it for them).
     * Google documents no way to it: its screen in the Play services is tried, else the Play Store
     * opens and the way is told.
     */
    private fun openPlayProtect() {
        val screen = Intent().setClassName("com.google.android.gms", "com.google.android.gms.security.settings.VerifyAppsSettingsActivity")
        if (runCatching { startActivity(screen) }.isSuccess) return
        val store = packageManager.getLaunchIntentForPackage(PLAY_STORE)
        if (store == null || runCatching { startActivity(store) }.isFailure) {
            UiSound.failed()
            return
        }
        Toast.makeText(this, "Ta photo de profil › Play Protect › roue dentée", Toast.LENGTH_LONG).show()
    }

    private fun securitySettings(): Intent = Intent(Settings.ACTION_SECURITY_SETTINGS)

    /**
     * Samsung's Auto Blocker screen, straight away when its app lets us: its launch entry, else
     * one of its exported screens that looks like the main one (Samsung documents none, the names
     * are tried), else the security settings that hold it.
     */
    private fun openAutoBlocker() {
        val pm = packageManager
        val candidates = buildList {
            pm.getLaunchIntentForPackage(AUTO_BLOCKER)?.let(::add)
            val activities = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(AUTO_BLOCKER, PackageManager.GET_ACTIVITIES).activities
            }.getOrNull().orEmpty()
            val hints = listOf("Main", "Setting", "Rampart", "AutoBlocker")
            activities.filter { it.exported && it.permission == null }
                .map { a -> a to hints.indexOfFirst { a.name.contains(it, ignoreCase = true) } }
                .filter { it.second >= 0 }
                .sortedBy { it.second }
                .forEach { (a, _) -> add(Intent().setClassName(AUTO_BLOCKER, a.name)) }
            add(securitySettings())
        }
        for (intent in candidates) {
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
        openSettings(Intent(Settings.ACTION_SETTINGS))
    }

    private fun openSettings(intent: Intent) {
        runCatching { startActivity(intent) }
            .onFailure {
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
                    .onFailure { UiSound.failed() }
            }
    }

    companion object {
        const val ACTION_START_DRIVE = "zenith.app.START_DRIVE"
        const val ACTION_UPDATE = "zenith.app.UPDATE"
        private const val ACTION_OPEN_SMALL_WINDOW = "zenith.app.OPEN_SMALL_WINDOW"

        /** An activity of Zenith is on screen (full or in its small window). */
        @Volatile
        private var visible = false

        /** Zenith is in front, full screen (resumed): the Spotify account's player is read more often. */
        @Volatile
        var inFront = false
            private set

        /**
         * A drive started by itself (riding, car connected): Zenith opens straight into its small
         * window over what is in front. Android lets an app open a window from the background only
         * with "display over other apps" ([Permissions.overlay]); without it, the drive runs as before.
         */
        fun openSmallWindow(context: Context) {
            if (visible || !Permissions.canOverlay(context)) return
            runCatching {
                context.startActivity(
                    Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_SMALL_WINDOW)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { Log.w("Zenith", "small window", it) }
        }
        private const val KEY_ONBOARDED = "onboarded"
        private const val KEY_MEDIA_STEP = "media_step"
        /** Version code the music invitation was last shown for. */
        /** The Samsung sleeping-apps screen was opened from the welcome page. */
        private const val KEY_SAMSUNG_SLEEP = "samsung_sleep"
        private const val PLAY_STORE = "com.android.vending"
        /** Samsung's Auto Blocker ("Blocage automatique"). */
        private const val AUTO_BLOCKER = "com.samsung.android.rampart"
    }
}

/** The full screens, by [depth]: the settings are pushed over home, the others take each other's place. */
private enum class Screen(val depth: Int) { DRIVE(0), SETTINGS(1), WELCOME(0), PRACTICE(0) }
