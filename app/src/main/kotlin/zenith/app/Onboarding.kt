package zenith.app

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import zenith.core.Moves
import zenith.core.ReleaseNotes
import zenith.core.UpdateReminder

/** What Zenith is allowed to do; re-read every time the app comes back to the front. */
data class Permissions(
    val location: Boolean,
    /**
     * The phone's own location switch: off, Zenith has the permission and still no position at all
     * ("Localisation désactivée" at Start). Part of the location step.
     */
    val locationOn: Boolean = true,
    val notifications: Boolean,
    val installs: Boolean,
    val battery: Boolean,
    /** Notification access, for the music bar (Spotify…): it, or a Spotify account, is required. */
    val media: Boolean = false,
    /** Automatic start by activity recognition: Play Services present, activity and "all the time" location. */
    val motionAvailable: Boolean = false,
    val activity: Boolean = false,
    val backgroundLocation: Boolean = false,
    /** "Display over other apps": lets an automatic start open the small window at once. */
    val overlay: Boolean = false,
    /** The device lets the user grant it (not on Android Go, nor where the screen is missing). */
    val overlayAvailable: Boolean = false,
) {
    val motion: Boolean get() = motionAvailable && activity && backgroundLocation

    /** The small window opens by itself only after an automatic start (riding, or a paired car). */
    fun overlayNeeded(motionWanted: Boolean, autoStart: Boolean = true): Boolean =
        overlayAvailable && autoStart && ((motionAvailable && motionWanted) || CarLink.supported)

    /**
     * A drive may start by itself: riding (activity and location "all the time"), or a paired car
     * connecting ([carStart]: location "all the time", or Android gives that drive no GPS).
     */
    fun autoStepShown(motionWanted: Boolean, carStart: Boolean): Boolean = (motionAvailable && motionWanted) || carStart

    /** What the automatic start needs is granted (nothing when it is not wanted). */
    fun autoStepDone(motionWanted: Boolean, carStart: Boolean): Boolean =
        (!(motionAvailable && motionWanted) || motion) && (!carStart || backgroundLocation)

    /**
     * Required permissions still missing; the automatic start counts only when wanted and possible
     * here. The music too (the author, 18/12/2026): the notification access, or a Spotify account
     * instead ([spotifyConnected]), one of the two.
     */
    fun missing(motionWanted: Boolean, autoStart: Boolean = true, carStart: Boolean = false, spotifyConnected: Boolean = false): Int =
        listOf(
            location && locationOn, notifications, installs, battery,
            media || spotifyConnected,
            autoStepDone(motionWanted, carStart),
            !overlayNeeded(motionWanted, autoStart) || overlay,
        ).count { !it }

    companion object {
        /**
         * A setting the device has no screen for (car head units, Android Go) cannot be granted:
         * it counts as done, or the welcome screen would never let the driver through.
         */
        fun read(context: Context): Permissions {
            val lowRam = runCatching { context.getSystemService(ActivityManager::class.java).isLowRamDevice }.getOrDefault(false)
            return Permissions(
                location = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED,
                locationOn = locationOn(context) || !canOpen(context, locationSettingsIntent()),
                notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
                installs = context.packageManager.canRequestPackageInstalls() || !canOpen(context, installsIntent(context)),
                battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) ||
                    !canOpen(context, batteryIntent(context)),
                media = NowPlaying.allowed(context) || lowRam || !canOpen(context, NowPlaying.accessIntent(context)),
                motionAvailable = Motion.available(context),
                activity = Motion.hasActivity(context),
                backgroundLocation = Motion.hasBackgroundLocation(context),
                overlay = canOverlay(context),
                overlayAvailable = !lowRam && canOpen(context, overlayIntent(context)),
            )
        }

        /**
         * Whether the device has the settings screen. Android 11+ hides other apps from this check
         * (package visibility) and every phone has these screens: only older systems are asked.
         */
        private fun canOpen(context: Context, intent: Intent): Boolean =
            Build.VERSION.SDK_INT >= 30 || runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(true)

        /** The phone's location switch (Android 9+), else any of its two sources enabled. */
        fun locationOn(context: Context): Boolean = runCatching {
            val manager = context.getSystemService(LocationManager::class.java)
            if (Build.VERSION.SDK_INT >= 28) {
                manager.isLocationEnabled
            } else {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        }.getOrDefault(true)

        /** The phone's location settings (its main switch). */
        fun locationSettingsIntent() = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)

        fun canOverlay(context: Context): Boolean = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

        /** Android's "display over other apps" switch (its list of apps on Android 11+). */
        fun overlayIntent(context: Context) =
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

        fun locationPermissions() = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        fun notificationPermission(): String? = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null

        /** System screen with the "allow installs from this source" switch. */
        fun installsIntent(context: Context) =
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

        /** System dialog "let Zenith run in the background without restriction". */
        fun batteryIntent(context: Context) =
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

        /** A Samsung phone: it puts little-opened apps to sleep on top of Android's own rules. */
        val samsung: Boolean get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

        /**
         * Where Samsung keeps its sleeping apps (Device care › Battery, names not documented by
         * Samsung: both known ones tried), else Zenith's own app page (Battery › Unrestricted).
         */
        fun samsungSleepIntents(context: Context): List<Intent> = listOf(
            Intent().setClassName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            Intent().setClassName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
    }
}

private val Green = Color(0xFF30D158)
private val Accent = Color(0xFF0A84FF)

/**
 * Every permission Zenith needs, each with the reason in plain words, so none of Android's prompts
 * comes as a surprise. All are required (the music: the notification access or a Spotify account):
 * the screen comes back whenever one is missing (outside a drive), and lets the driver through only
 * once they are granted. A bar
 * fills as they come, each granted step lights up with a check and a ring of light.
 */
@Composable
fun Onboarding(
    permissions: Permissions,
    onLocation: () -> Unit,
    /** The phone's location settings, when its switch is off. */
    onLocationSwitch: () -> Unit = {},
    onNotifications: () -> Unit,
    onInstalls: () -> Unit,
    onBattery: () -> Unit,
    onDone: () -> Unit,
    /** Shown again because something is missing: not the first launch. */
    returning: Boolean = false,
    motionWanted: Boolean = true,
    /** Automatic start switched on: the small-window permission only serves it. */
    autoStart: Boolean = true,
    /** A paired car may start a drive by itself: the location "all the time" is needed. */
    carStart: Boolean = false,
    onMotion: () -> Unit = {},
    /** Asks the location "all the time" alone (the car start needs no activity recognition). */
    onBackgroundLocation: () -> Unit = {},
    onMedia: () -> Unit = {},
    onOverlay: () -> Unit = {},
    /** Where the notification access stands on Android 13+: 0 activate, 1 unlock (blocked), 2 activate again. */
    mediaStep: Int = 0,
    /** A Spotify account already shows the music: the access only adds the other players. */
    spotifyConnected: Boolean = false,
    /** A Spotify client id is built in: the account can stand in for the access. */
    spotifyAvailable: Boolean = false,
    onSpotify: () -> Unit = {},
    /** The big button: the next missing permission, one after the other. */
    onNext: () -> Unit = {},
    /** Samsung: its sleeping-apps screen was opened once (Zenith cannot read the list, it trusts the driver). */
    samsungSleepDone: Boolean = false,
    onSamsungSleep: () -> Unit = {},
) {
    val missing = permissions.missing(motionWanted, autoStart, carStart, spotifyConnected)
    val showMotion = permissions.motionAvailable && motionWanted
    val showAuto = permissions.autoStepShown(motionWanted, carStart)
    val showOverlay = permissions.overlayNeeded(motionWanted, autoStart)
    val total = 5 + (if (showAuto) 1 else 0) + (if (showOverlay) 1 else 0)
    LargeTitlePage(
        title = if (returning) "Autorisations" else "Bienvenue",
        bottom = { GoButton(missing, onClick = if (missing == 0) onDone else onNext) },
    ) {
        var order = 0
        Spacer(Modifier.height(8.dp))
        Text(
            if (returning) {
                "Il en manque pour que Zenith marche à fond : nouvelles fonctions, ou une autorisation retirée. Voici pourquoi chacune est là."
            } else {
                "Zenith a besoin de quelques autorisations pour t'alerter, même écran éteint ou derrière Waze. " +
                    "Android va afficher ses propres fenêtres : voici pourquoi chacune est là. Certaines sont peut-être déjà " +
                    "cochées : ton appareil les donne d'office (ou n'a pas l'écran pour les régler)."
            },
            color = zen.dim,
            fontSize = 16.sp,
            modifier = Modifier.cascade(order++),
        )
        Spacer(Modifier.height(18.dp))
        Progress((total - missing).coerceAtLeast(0), total, Modifier.cascade(order++))
        Spacer(Modifier.height(18.dp))
        // The permission and the phone's own location switch: either one off and there is no position.
        val switchOff = permissions.location && !permissions.locationOn
        Step(
            title = "Position précise",
            text = if (switchOff) {
                "Zenith a l'autorisation, mais la localisation du téléphone est coupée : touche Activer, allume « Localisation », " +
                    "puis reviens. Sans elle, aucune position, donc aucune alerte."
            } else {
                "Pour mesurer ta vitesse et savoir quels radars sont sur ta route. Tes trajets restent dans le téléphone. " +
                    "Choisis « Pendant l'utilisation de l'appli »."
            },
            granted = permissions.location && permissions.locationOn,
            onClick = if (switchOff) onLocationSwitch else onLocation,
            action = if (switchOff) "Activer" else "Autoriser",
            modifier = Modifier.cascade(order++),
        )
        Step(
            title = "Notifications",
            text = "Android exige une notification visible pour que Zenith reste actif en arrière-plan. Elle affiche ta vitesse et le prochain radar.",
            granted = permissions.notifications,
            onClick = onNotifications,
            modifier = Modifier.cascade(order++),
        )
        Step(
            title = "Mises à jour automatiques",
            text = "Zenith se met à jour tout seul depuis GitHub. Comme l'app ne vient pas du Play Store, Android parle " +
                "d'« applications inconnues » : c'est normal. Active simplement l'interrupteur puis reviens.",
            granted = permissions.installs,
            onClick = onInstalls,
            modifier = Modifier.cascade(order++),
        )
        Step(
            title = "Batterie sans restriction",
            text = "Pour qu'Android ne coupe pas les alertes au milieu d'un long trajet. Zenith ne consomme que pendant la conduite.",
            granted = permissions.battery,
            onClick = onBattery,
            modifier = Modifier.cascade(order++),
        )
        if (Permissions.samsung) {
            Step(
                title = "Samsung · jamais en veille",
                text = "Samsung endort les applis peu ouvertes : alertes muettes, démarrage automatique raté. Dans Batterie › " +
                    "Limites d'utilisation en arrière-plan, ajoute Zenith aux « Applis jamais en veille » (ou mets sa batterie " +
                    "« Sans restriction »), puis reviens.",
                granted = samsungSleepDone,
                onClick = onSamsungSleep,
                action = "Ouvrir",
                modifier = Modifier.cascade(order++),
            )
        }
        if (showAuto) {
            // Riding, or only a paired car: the car needs the location "all the time" alone.
            Step(
                title = if (showMotion) "Démarrage en roulant" else "Démarrage avec la voiture",
                text = when {
                    showMotion && !permissions.activity ->
                        "Zenith démarre seul dès que le téléphone sent que tu roules en voiture, même fermé, presque sans batterie. " +
                            "D'abord « Activité physique », puis la position « Toujours autoriser »."
                    !permissions.backgroundLocation && showMotion ->
                        "Encore la position « Toujours autoriser » : sans elle, Android coupe le GPS d'une conduite démarrée seule."
                    !permissions.backgroundLocation ->
                        "La position « Toujours autoriser » : sans elle, Android coupe le GPS d'une conduite démarrée seule."
                    showMotion -> "Zenith démarre seul quand tu roules en voiture et s'arrête une fois garé."
                    else -> "Zenith démarre seul quand ta voiture se connecte et s'arrête avec elle."
                },
                granted = permissions.autoStepDone(motionWanted, carStart),
                onClick = if (showMotion) onMotion else onBackgroundLocation,
                modifier = Modifier.cascade(order++),
            )
        }
        // Android 13+ blocks this one for apps installed outside a store: it shows the unlock
        // option only after a first try, so the button walks through the three steps.
        val unlock = Build.VERSION.SDK_INT >= 33 && mediaStep == 1
        Step(
            title = "Musique",
            text = when {
                permissions.media -> "Titre, Canvas et commandes de ton lecteur pendant la conduite."
                spotifyConnected -> "Spotify est connecté. L'accès aux notifications ajouterait les autres lecteurs (Deezer, YouTube Music…)."
                unlock -> "Android l'a bloqué ? Touche Débloquer : ⋮ en haut à droite → « Autoriser les paramètres restreints », " +
                    "valide avec ton code, puis reviens ici."
                mediaStep == 2 -> "Débloqué : touche Activer, puis active Zenith."
                spotifyAvailable -> "Titre, Canvas et commandes de ton lecteur pendant la conduite. Au choix : l'accès aux notifications " +
                    "(tous les lecteurs : Spotify, Deezer, YouTube Music… ; Zenith n'y lit que le lecteur), ou ton compte Spotify."
                else -> "Titre, Canvas et commandes de ton lecteur (Spotify, Deezer, YouTube Music…) pendant la conduite. " +
                    "Android appelle cela « accès aux notifications » : Zenith n'y lit que le lecteur."
            },
            granted = permissions.media || spotifyConnected,
            onClick = onMedia,
            action = if (unlock) "Débloquer" else "Activer",
            // Or the Spotify account, for whoever cannot get past Android's restricted settings.
            alternative = if (spotifyAvailable && !spotifyConnected && !permissions.media) "Ou se connecter à Spotify" to onSpotify else null,
            modifier = Modifier.cascade(order++),
        )
        if (showOverlay) {
            Step(
                title = "Petite fenêtre automatique",
                text = "Quand Zenith démarre seul en voiture, sa petite fenêtre s'ouvre aussitôt par-dessus tes applis. " +
                    "Android appelle cela « superposition » : active Zenith puis reviens.",
                granted = permissions.overlay,
                onClick = onOverlay,
                action = "Activer",
                modifier = Modifier.cascade(order++),
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** How many of the permissions are granted: a bar of light filling with a spring, green when full. */
@Composable
private fun Progress(done: Int, total: Int, modifier: Modifier = Modifier) {
    val k by animateFloatAsState(done / total.toFloat(), Moves.GLIDE.spec(), label = "progress")
    val color by animateColorAsState(if (done == total) Green else Accent, tween(Moves.FADE_IN_MS), label = "progressColor")
    Column(modifier) {
        Text("$done sur $total", color = zen.text.copy(alpha = 0.6f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(zen.text.copy(alpha = 0.1f))) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(k.coerceIn(0f, 1f)).clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.6f), color))),
            )
        }
    }
}

/** The one button: the next permission, the count rolling down, then a glowing "C'est parti". */
@Composable
private fun GoButton(missing: Int, onClick: () -> Unit) {
    val ready = missing == 0
    val glow = rememberInfiniteTransition(label = "go")
    val pulse by glow.animateFloat(0f, 1f, infiniteRepeatable(tween(1_400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "goPulse")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            .drawBehind {
                if (!ready) return@drawBehind
                val grow = 8.dp.toPx() * pulse
                drawRoundRect(
                    Green.copy(alpha = 0.35f * (1f - pulse)),
                    topLeft = Offset(-grow, -grow),
                    size = Size(size.width + 2 * grow, size.height + 2 * grow),
                    cornerRadius = CornerRadius(18.dp.toPx() + grow),
                    style = Stroke(2.dp.toPx()),
                )
            }
            .tap(
                shape = RoundedCornerShape(18.dp),
                sound = if (ready) UiSound.Kind.SUCCESS else UiSound.Kind.OPEN,
                lift = 1.04f,
                glow = if (zen.dark) PressShade else PressLight,
                onClick = onClick,
            )
            .glass(RoundedCornerShape(18.dp), zen.prominent).padding(vertical = 18.dp),
    ) {
        AnimatedContent(
            missing,
            transitionSpec = { rolling() },
            label = "goText",
        ) { left ->
            Text(
                when (left) {
                    0 -> "C'est parti"
                    1 -> "Continuer · dernière autorisation"
                    else -> "Continuer · encore $left"
                },
                color = zen.onProminent,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Step(
    title: String,
    text: String,
    granted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    action: String = "Autoriser",
    /** A second way to grant it, as a link under the text: its label and what it does. */
    alternative: Pair<String, () -> Unit>? = null,
) {
    // Granted while the screen is open: a ring of light runs out from the check, a warm little chord.
    val view = LocalView.current
    var seen by remember { mutableStateOf(granted) }
    val burst = remember { Animatable(1f) }
    LaunchedEffect(granted) {
        if (granted && !seen) {
            UiSound.play(UiSound.Kind.SUCCESS, view)
            burst.snapTo(0f)
            burst.animateTo(1f, tween(800, easing = LinearOutSlowInEasing))
        }
        seen = granted
    }
    val edge by animateColorAsState(if (granted) Green.copy(alpha = 0.35f) else Color.Transparent, tween(Moves.FADE_IN_MS), label = "stepEdge")
    Row(
        modifier.fillMaxWidth().padding(bottom = 12.dp)
            .tap(enabled = !granted, shape = RoundedCornerShape(22.dp), sound = UiSound.Kind.OPEN, lift = 0.98f, onClick = onClick)
            .glass(RoundedCornerShape(22.dp), zen.group)
            .drawBehind { drawRect(Brush.horizontalGradient(listOf(Color.Transparent, edge), startX = size.width * 0.5f)) }
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = zen.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(text, color = zen.text.copy(alpha = 0.75f), fontSize = 14.sp)
            alternative?.let { (label, act) ->
                Text(
                    label,
                    color = SpotifyGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp)
                        .tap(shape = RoundedCornerShape(10.dp), sound = UiSound.Kind.OPEN, lift = 1.04f, onClick = act)
                        .padding(vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        AnimatedContent(
            granted,
            transitionSpec = {
                (scaleIn(Moves.POP.spec(), initialScale = 0.4f) + fadeIn(tween(Moves.FADE_IN_MS)))
                    .togetherWith(leaving(to = 0.8f))
            },
            contentAlignment = Alignment.Center,
            label = "stepState",
        ) { done ->
            if (done) {
                Box(
                    Modifier.size(30.dp).drawBehind {
                        val k = burst.value
                        if (k < 1f) {
                            drawCircle(Green.copy(alpha = 0.6f * (1f - k)), radius = size.minDimension / 2 * (1f + 1.4f * k), style = Stroke(2.dp.toPx() * (1f - k) + 0.5f))
                        }
                    }.background(Green, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✓", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    action,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Accent).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

private val SpotifyGreen = Color(0xFF1ED760)

/** What a version brings: its sections, as short lists. */
@Composable
private fun NoteSections(sections: List<ReleaseNotes.Section>) {
    sections.forEach { section ->
        Spacer(Modifier.height(14.dp))
        Text(section.title.uppercase(), color = zen.dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
        section.items.forEach { item ->
            Row(Modifier.padding(top = 7.dp)) {
                Text("•", color = Color(0xFF0A84FF), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(9.dp))
                Text(item, color = zen.text.copy(alpha = 0.88f), fontSize = 15.sp, lineHeight = 20.sp)
            }
        }
    }
}

/** A full-width button of a window: filled with [fill], or glass when null. */
@Composable
private fun InviteButton(label: String, fill: Color?, textColor: Color, sound: UiSound.Kind, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.fillMaxWidth().padding(top = 10.dp)
            .tap(shape = shape, sound = sound, lift = 1.04f, glow = if (fill == null) zen.press else if (fill == zen.prominent && !zen.dark) PressLight else PressShade, onClick = onClick)
            .glass(shape, fill)
            .padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = textColor, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** How far below its place a window starts. */
private val WINDOW_RISE = 24.dp

/**
 * A glass window in the middle of home: the screen behind dims, the window grows as it rises a
 * little into place, nearly opaque (it covers the logo), with the band of light of [sheen]; it leaves the same way, quicker. The
 * phone's back gesture is [onBack] (null: it leaves Zenith). Not [scroll]: the content scrolls by itself (its buttons stay in sight).
 */
@Composable
private fun GlassWindow(visible: Boolean, onBack: (() -> Unit)?, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val view = LocalView.current
    LaunchedEffect(visible) { if (visible) UiSound.play(UiSound.Kind.OPEN, view) }
    BackHandler(enabled = visible && onBack != null) {
        UiSound.play(UiSound.Kind.CLOSE, view)
        onBack?.invoke()
    }
    AnimatedVisibility(visible, enter = fadeIn(tween(Moves.FADE_IN_MS)), exit = fadeOut(tween(Moves.FADE_IN_MS))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { } })
    }
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        val rise = with(LocalDensity.current) { WINDOW_RISE.roundToPx() }
        AnimatedVisibility(
            visible,
            Modifier.align(Alignment.Center),
            enter = arriving() + slideInVertically(Moves.ARRIVE.spec()) { rise },
            exit = leaving(),
        ) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().glass(RoundedCornerShape(28.dp), zen.group.copy(alpha = 0.97f)).sheen()
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(20.dp),
                content = content,
            )
        }
    }
}

/**
 * A new version is on the phone: a popup in the middle of home, that sums it up in a sentence (the
 * detail comes once it is in, [WhatsNewWindow]). Without an answer it installs by itself after
 * [UpdateReminder.COUNTDOWN_S], counted down in large (only while Zenith is in front). [playProtect]
 * on, Google may ask its own question on the way: said first, with the way to turn it off, and
 * nothing starts without a tap; turned off, the countdown starts. "Plus tard" says when the window
 * comes back, steps back to a plain line of text once the update has been put off twice
 * ([UpdateReminder.firm]), and is gone when [late]. Never a dead end: an update that cannot go in
 * (refused by the phone, cancelled on Android's screen) gives home back.
 */
@Composable
fun UpdateWindow(
    visible: Boolean,
    offer: UpdateState.Ready?,
    installed: String,
    putOffs: Int,
    /** Behind for two weeks ([UpdateReminder.late]): no "Plus tard" any more. */
    late: Boolean,
    /** Android lets Zenith open again by itself afterwards. */
    reopens: Boolean,
    playProtect: Boolean,
    onPlayProtect: () -> Unit,
    onInstall: () -> Unit,
    onLater: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val install by rememberUpdatedState(onInstall)
    var left by remember { mutableIntStateOf(UpdateReminder.COUNTDOWN_S) }
    LaunchedEffect(visible, playProtect) {
        if (!visible || playProtect) return@LaunchedEffect
        // From the start again at each return to Zenith: nothing installs while the driver is elsewhere.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            left = UpdateReminder.COUNTDOWN_S
            while (left > 0) {
                delay(1_000)
                left--
            }
            install()
        }
    }
    // Kept while the window leaves, so it does not empty before it is gone.
    var shown by remember { mutableStateOf(offer) }
    var asked by remember { mutableIntStateOf(putOffs) }
    var must by remember { mutableStateOf(late) }
    if (visible && offer != null) {
        shown = offer
        asked = putOffs
        must = late
    }
    val ring by animateFloatAsState(
        if (visible || left < UpdateReminder.COUNTDOWN_S) (left - 1) / UpdateReminder.COUNTDOWN_S.toFloat() else 1f,
        tween(1_000, easing = LinearEasing),
        label = "updateCountdown",
    )
    // A phone lying down: smaller at the top, the buttons side by side.
    val low = LocalConfiguration.current.screenHeightDp.dp < COLUMNS_LOW_HEIGHT
    GlassWindow(visible, onBack = onLater.takeIf { !must }, scroll = false) {
        val update = shown ?: return@GlassWindow
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(playProtect, transitionSpec = { arriving() togetherWith leaving() }, contentAlignment = Alignment.Center, label = "updateTop") { guarded ->
                val size = if (low) 60.dp else 104.dp
                Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                    if (guarded) GlyphTile(Glyphs.update, Color(0xFF30D158), size * 0.75f) else Countdown(left, { ring }, size)
                }
            }
            Spacer(Modifier.height(if (low) 8.dp else 14.dp))
            Text(UpdateReminder.title(must), color = zen.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Version ${update.version} · tu as la $installed", color = zen.dim, fontSize = 13.sp)
            if (update.summary.isNotEmpty()) {
                Spacer(Modifier.height(if (low) 8.dp else 14.dp))
                Text(update.summary, color = zen.text, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (!low || !playProtect) Text("Le détail s'affichera une fois la mise à jour faite.", color = zen.dim, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
            }
            UpdateReminder.nudge(asked, must)?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Color(0xFFFF9F0A), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(if (low) 8.dp else 14.dp))
            AnimatedContent(playProtect, transitionSpec = { arriving() togetherWith leaving() }, contentAlignment = Alignment.TopCenter, label = "updateHow") { guarded ->
                Text(
                    if (guarded) {
                        "Play Protect, de Google, est activé : il peut bloquer l'installation. Coupé (roue dentée), Zenith se met à " +
                            "jour tout seul, mais Google ne vérifie plus tes autres applis."
                    } else {
                        "Sans réponse, elle s'installe toute seule. " +
                            (if (Build.VERSION.SDK_INT < 31) "Android te demandera de confirmer. " else "") +
                            (if (reopens) "Zenith se rouvre ensuite." else "Rouvre ensuite Zenith.")
                    },
                    color = zen.dim,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val now: @Composable (Modifier) -> Unit = {
            InviteButton("Installer maintenant", Color(0xFF30D158), Color.Black, UiSound.Kind.SUCCESS, it, onClick = onInstall)
        }
        val protect: @Composable (Modifier) -> Unit = {
            InviteButton("Ouvrir Play Protect", null, zen.text, UiSound.Kind.OPEN, it, onClick = onPlayProtect)
        }
        if (low && playProtect) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                now(Modifier.weight(1f))
                protect(Modifier.weight(1f))
            }
        } else {
            now(Modifier)
            Appear(playProtect, room = true) { protect(Modifier) }
        }
        if (must) return@GlassWindow
        if (low || UpdateReminder.firm(asked)) {
            Text(
                UpdateReminder.laterLabel(asked),
                color = zen.dim,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = if (low) 2.dp else 8.dp)
                    .tap(shape = RoundedCornerShape(12.dp), sound = UiSound.Kind.CLOSE, lift = 1.03f, onClick = onLater)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
        } else {
            InviteButton(UpdateReminder.laterLabel(asked), null, zen.text.copy(alpha = 0.85f), UiSound.Kind.CLOSE, onClick = onLater)
        }
    }
}

/** The [seconds] left, in large, in a ring that empties ([left]: 1 full, 0 empty). */
@Composable
private fun Countdown(seconds: Int, left: () -> Float, size: Dp) {
    val track = zen.text.copy(alpha = 0.12f)
    Box(
        Modifier.size(size).drawBehind {
            val stroke = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
            val corner = Offset(stroke.width / 2, stroke.width / 2)
            val round = Size(this.size.width - stroke.width, this.size.height - stroke.width)
            drawArc(track, 0f, 360f, false, corner, round, style = stroke)
            val share = left().coerceIn(0f, 1f)
            if (share > 0f) drawArc(Color(0xFF30D158), -90f, 360f * share, false, corner, round, style = stroke)
        },
        contentAlignment = Alignment.Center,
    ) {
        Text("$seconds", color = zen.text, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold, fontFamily = Digits)
    }
}

/**
 * The phone refused the update ([playProtect]: Google Play Protect; else Samsung's Auto Blocker,
 * "Blocage automatique", which blocks apps from outside the stores): how to let it through, then try again.
 */
@Composable
fun UpdateBlockedWindow(visible: Boolean, version: String, playProtect: Boolean, onSettings: () -> Unit, onRetry: () -> Unit, onLater: () -> Unit) {
    GlassWindow(visible, onBack = onLater) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(Color(0xFFFF9F0A), CircleShape), contentAlignment = Alignment.Center) {
                Text("!", color = Color.Black, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Text("Mise à jour bloquée", color = zen.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (playProtect) {
                "La version $version est prête, mais Play Protect, la protection de Google, ne l'a pas laissée " +
                    "s'installer : Zenith ne vient pas du Play Store."
            } else {
                "La version $version est prête, mais le téléphone a refusé de l'installer. Sur Samsung, c'est le " +
                    "« Blocage automatique » : il bloque les applis venues d'ailleurs que les stores."
            },
            color = zen.text.copy(alpha = 0.8f),
            fontSize = 15.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (playProtect) {
                "Touche « Ouvrir Play Protect » (sinon : Play Store › ta photo de profil › Play Protect › roue dentée), " +
                    "désactive « Analyser les applications avec Play Protect », reviens ici et touche Réessayer."
            } else {
                "Touche « Ouvrir le Blocage automatique » (sinon : Paramètres › Sécurité et confidentialité › " +
                    "Blocage automatique), désactive-le avec ton code, reviens ici et touche Réessayer."
            },
            color = zen.text.copy(alpha = 0.8f),
            fontSize = 15.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (playProtect) {
                "Désactivé, il ne vérifie plus aucune appli du téléphone. Laisse-le ainsi pour ne plus être dérangé, " +
                    "ou réactive-le après chaque mise à jour."
            } else {
                "Pour ne plus jamais avoir à le refaire : sur le même écran, coupe aussi l'option qui le réactive " +
                    "tout seul au bout de 30 minutes. Les mises à jour de Zenith s'installeront ensuite toutes seules."
            },
            color = zen.text,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        InviteButton(if (playProtect) "Ouvrir Play Protect" else "Ouvrir le Blocage automatique", zen.prominent, zen.onProminent, UiSound.Kind.OPEN, onClick = onSettings)
        InviteButton("Réessayer", Color(0xFF30D158), Color.Black, UiSound.Kind.SUCCESS, onClick = onRetry)
        InviteButton("Plus tard", null, zen.text.copy(alpha = 0.85f), UiSound.Kind.CLOSE, onClick = onLater)
    }
}

/**
 * Once, for whoever had turned the automatic start off ([UserSettings.autoStartInvitePending]):
 * it no longer opens at home, turn it back on? The same glass window as the others.
 */
@Composable
fun AutoStartInviteWindow(visible: Boolean, onAnswer: (Boolean) -> Unit) {
    GlassWindow(visible, onBack = { onAnswer(false) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphTile(Glyphs.car, Color(0xFF34C759), size = 34.dp)
            Spacer(Modifier.width(12.dp))
            Text("Démarrage automatique", color = zen.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Zenith ne s'ouvre plus tout seul à la maison : quand le téléphone croit être en voiture, il attend " +
                "maintenant que la voiture roule vraiment avant de se montrer.",
            color = zen.text.copy(alpha = 0.8f),
            fontSize = 15.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Tu l'avais désactivé. Le réactiver ? Zenith se lancera seul dès que tu roules, sans que tu aies à y penser.",
            color = zen.text,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        InviteButton("Réactiver", Color(0xFF30D158), Color.Black, UiSound.Kind.SUCCESS) { onAnswer(true) }
        InviteButton("Laisser désactivé", null, zen.text.copy(alpha = 0.85f), UiSound.Kind.CLOSE) { onAnswer(false) }
    }
}

/**
 * What this version brings ([WhatsNew]): once after an update, on home, and again from the
 * settings. The same glass window as the others, its sections as short lists; a loading or
 * offline line when the notes are not there yet.
 */
@Composable
fun WhatsNewWindow(state: WhatsNewState, visible: Boolean, onClose: () -> Unit) {
    // Kept while the window leaves, so it does not empty before it is gone.
    var shown by remember { mutableStateOf<WhatsNewState>(WhatsNewState.Loading) }
    if (state != WhatsNewState.Closed) shown = state
    GlassWindow(visible, onBack = onClose, scroll = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(Color(0xFF0A84FF), CircleShape), contentAlignment = Alignment.Center) {
                Text("✦", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Nouveautés", color = zen.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                (shown as? WhatsNewState.Shown)?.let {
                    val since = it.since?.let { old -> ", tout depuis ta version $old" }.orEmpty()
                    Text("Version ${it.version}$since", color = zen.dim, fontSize = 13.sp)
                }
            }
        }
        // Many versions skipped make a long list: it scrolls, the button stays in sight.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            when (val s = shown) {
                is WhatsNewState.Shown -> NoteSections(s.sections)
                is WhatsNewState.Failed -> {
                    Spacer(Modifier.height(12.dp))
                    Text(s.message, color = zen.text.copy(alpha = 0.8f), fontSize = 15.sp, lineHeight = 20.sp)
                }
                else -> {
                    Spacer(Modifier.height(12.dp))
                    Text("Lecture des nouveautés…", color = zen.dim, fontSize = 15.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        InviteButton("Super", zen.prominent, zen.onProminent, UiSound.Kind.CLOSE, onClick = onClose)
    }
}
