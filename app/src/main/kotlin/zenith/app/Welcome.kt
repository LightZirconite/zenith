package zenith.app

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import zenith.core.Moves

/** The pages of the welcome, in the order they come. Between the two ends, one permission each. */
private enum class WelcomePage(val icon: ImageVector?, val tint: Color, val scene: WelcomeScene? = null) {
    HELLO(null, Color(0xFFFF453A)),
    LOCATION(Glyphs.navigate, Color(0xFF0A84FF), WelcomeScene.DRIVE),
    NOTIFICATIONS(Glyphs.bell, Color(0xFFFF453A), WelcomeScene.NOTICE),
    BATTERY(Glyphs.battery, Color(0xFF30D158), WelcomeScene.TRIP),
    INSTALLS(Glyphs.update, Color(0xFF5E5CE6), WelcomeScene.UPDATE),
    MOTION(Glyphs.car, Color(0xFF30B0C7), WelcomeScene.CAR),
    SAMSUNG(Glyphs.moon, Color(0xFF5E5CE6), WelcomeScene.TRIP),
    MUSIC(Glyphs.music, Color(0xFFFF375F), WelcomeScene.MUSIC),
    OVERLAY(Glyphs.screen, Color(0xFFFF9F0A), WelcomeScene.WINDOW),
    READY(Glyphs.check, Color(0xFF30D158)),
}

/** What a page says and does. */
private class WelcomeStep(
    val title: String,
    val text: String,
    /** What to touch on the screen Android opens next. */
    val hint: String? = null,
    val granted: Boolean = false,
    /** Advised, not required: "Plus tard" goes on without it. */
    val optional: Boolean = false,
    val action: String = "Continuer",
    /** A second way to grant it: its label and what it does. */
    val alternative: Pair<String, () -> Unit>? = null,
    val onAsk: () -> Unit = {},
)

private val Granted = Color(0xFF30D158)
private val SpotifyGreen = Color(0xFF1ED760)

/** A granted step is seen granted this long, then the next one comes by itself. */
private const val GRANTED_MS = 1_000L

/**
 * The welcome: it presents Zenith while it asks. One permission a page, each with a little scene of
 * what it opens ([WelcomeScene]) and its reason in plain words before Android's own window, a big "Continuer" that asks it, and the next page by itself once it is granted. All are
 * required (the music: the notification access or a Spotify account) but the ones said to be
 * advised; those granted already are never shown. [returning]: something was taken back or a new
 * one is needed, its page alone comes, outside a drive.
 */
@Composable
fun Welcome(
    permissions: Permissions,
    onLocation: () -> Unit,
    /** The phone's location settings, when its switch is off. */
    onLocationSwitch: () -> Unit = {},
    onNotifications: () -> Unit,
    onInstalls: () -> Unit,
    onBattery: () -> Unit,
    onDone: () -> Unit,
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
    spotifyConnected: Boolean = false,
    /** A Spotify client id is built in: the account can stand in for the access. */
    spotifyAvailable: Boolean = false,
    onSpotify: () -> Unit = {},
    /** Samsung: its sleeping-apps screen was opened once (Zenith cannot read the list, it trusts the driver). */
    samsungSleepDone: Boolean = false,
    onSamsungSleep: () -> Unit = {},
) {
    val showMotion = permissions.motionAvailable && motionWanted
    fun step(page: WelcomePage): WelcomeStep? = when (page) {
        WelcomePage.HELLO, WelcomePage.READY -> null
        // The permission and the phone's own location switch: either one off and there is no position.
        WelcomePage.LOCATION -> if (permissions.location && !permissions.locationOn) {
            WelcomeStep(
                "La localisation est éteinte",
                "Zenith a l'autorisation, mais la localisation du téléphone est coupée : aucune position, donc aucune alerte.",
                "Allume « Localisation », puis reviens ici",
                onAsk = onLocationSwitch,
            )
        } else {
            WelcomeStep(
                "Ta position",
                "Pour mesurer ta vitesse et trouver les radars de ta route. Tes trajets restent dans le téléphone.",
                "Choisis « Position exacte » et « Pendant l'utilisation de l'appli »",
                granted = permissions.location,
                onAsk = onLocation,
            )
        }
        WelcomePage.NOTIFICATIONS -> WelcomeStep(
            "Actif derrière Waze",
            "Une notification garde Zenith en marche écran éteint ou derrière une autre appli. Elle montre ta vitesse et le prochain radar.",
            "Touche « Autoriser »",
            granted = permissions.notifications,
            onAsk = onNotifications,
        )
        WelcomePage.BATTERY -> WelcomeStep(
            "Jamais coupé en route",
            "Sans cela, Android peut arrêter les alertes au milieu d'un long trajet. Zenith ne consomme que pendant la conduite.",
            "Touche « Autoriser »",
            granted = permissions.battery,
            onAsk = onBattery,
        )
        WelcomePage.INSTALLS -> WelcomeStep(
            "Toujours à jour",
            "Zenith se met à jour tout seul. Il ne vient pas du Play Store : Android parle d'« applications inconnues », c'est normal.",
            "Active l'interrupteur, puis reviens ici",
            granted = permissions.installs,
            onAsk = onInstalls,
        )
        WelcomePage.MOTION -> if (!permissions.autoStepShown(motionWanted, carStart)) {
            null
        } else {
            // Riding, or only a paired car: the car needs the location "all the time" alone.
            val activity = showMotion && !permissions.activity
            WelcomeStep(
                "Il démarre tout seul",
                if (showMotion) {
                    "Dès que tu roules en voiture, Zenith se lance, même fermé, presque sans batterie. Il s'arrête une fois garé."
                } else {
                    "Zenith se lance quand ta voiture se connecte, même fermé, et s'arrête avec elle."
                },
                if (activity) "Touche « Autoriser », puis choisis « Toujours autoriser »" else "Dans Position, choisis « Toujours autoriser »",
                granted = permissions.autoStepDone(motionWanted, carStart),
                onAsk = if (showMotion) onMotion else onBackgroundLocation,
            )
        }
        WelcomePage.SAMSUNG -> if (!Permissions.samsung || returning) {
            null
        } else {
            WelcomeStep(
                "Jamais en veille",
                "Samsung endort les applis peu ouvertes : alertes muettes, démarrage raté. Mets Zenith à l'abri.",
                "Batterie › Limites d'utilisation en arrière-plan › Applis jamais en veille : ajoute Zenith, puis reviens ici",
                granted = samsungSleepDone,
                optional = true,
                onAsk = onSamsungSleep,
            )
        }
        WelcomePage.MUSIC -> {
            // Android 13+ blocks this one for apps installed outside a store: it shows the unlock
            // option only after a first try, so the button walks through the three steps.
            val unlock = Build.VERSION.SDK_INT >= 33 && mediaStep == 1
            WelcomeStep(
                if (unlock) "Encore un geste" else "Ta musique",
                when {
                    unlock -> "Android bloque ce réglage pour les applis hors Play Store. Débloque-le une fois : si Zenith était déjà activé, continue simplement."
                    mediaStep == 2 -> "C'est débloqué : il reste à activer Zenith dans la liste."
                    else -> "Le titre, la vidéo et les commandes de ton lecteur pendant la conduite : Spotify, Deezer, YouTube Music… " +
                        "Android appelle cela « accès aux notifications » : Zenith n'y lit que le lecteur."
                },
                if (unlock) "Touche ⋮ en haut à droite, « Autoriser les paramètres restreints », puis reviens ici" else "Active Zenith, puis reviens ici",
                granted = permissions.media || spotifyConnected,
                action = if (unlock) "Débloquer" else "Continuer",
                // Or the Spotify account, for whoever cannot get past Android's restricted settings.
                alternative = if (spotifyAvailable) "Plutôt avec mon compte Spotify" to onSpotify else null,
                onAsk = onMedia,
            )
        }
        WelcomePage.OVERLAY -> if (!permissions.overlayNeeded(motionWanted, autoStart)) {
            null
        } else {
            WelcomeStep(
                "La petite fenêtre",
                "Quand Zenith démarre seul, elle s'ouvre par-dessus tes applis, avec ta vitesse et les radars. Android appelle cela « superposition ».",
                "Active Zenith, puis reviens ici",
                granted = permissions.overlay,
                onAsk = onOverlay,
            )
        }
    }

    // Advised pages the driver went past.
    var passed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val missing = WelcomePage.entries.filter { p -> step(p)?.let { !it.granted && !(it.optional && p.name in passed) } == true }
    // Those of this welcome: what was granted before it is never shown, what gets granted stays in the count.
    var known by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(missing) { known = (known + missing.map { it.name }).distinct() }
    val pages = WelcomePage.entries.filter { it in missing || it.name in known }
    var page by rememberSaveable { mutableStateOf(if (returning) missing.firstOrNull() ?: WelcomePage.READY else WelcomePage.HELLO) }
    val next = { page = missing.firstOrNull() ?: WelcomePage.READY }
    // Taken back meanwhile, or found missing on the last page: asked before leaving.
    LaunchedEffect(page, missing) { if (page == WelcomePage.READY && missing.isNotEmpty()) next() }
    val before = pages.lastOrNull { it < page && page != WelcomePage.READY }
    val view = LocalView.current
    val back = {
        page = before ?: page
    }
    BackHandler(enabled = before != null) {
        UiSound.play(UiSound.Kind.CLOSE, view)
        back()
    }

    val shown = step(page)
    // Granted while its page is on screen: the check pops, then the next page comes by itself.
    var asked by remember { mutableStateOf<WelcomePage?>(null) }
    LaunchedEffect(page, shown?.granted) {
        if (shown == null) return@LaunchedEffect
        if (!shown.granted) {
            asked = page
        } else if (asked == page) {
            UiSound.play(UiSound.Kind.SUCCESS, view)
            delay(GRANTED_MS)
            next()
        }
    }

    val tint by animateColorAsState(if (shown?.granted == true) Granted else page.tint, Moves.DRIFT.spec(), label = "welcomeTint")
    Box(Modifier.fillMaxSize()) {
        SpaceBackdrop(Modifier.fillMaxSize())
        val dark = zen.dark
        Box(
            Modifier.fillMaxSize().drawBehind {
                val centre = Offset(size.width / 2, size.height * 0.28f)
                val reach = size.maxDimension * 0.62f
                drawRect(Brush.radialGradient(listOf(tint.copy(alpha = if (dark) 0.3f else 0.2f), Color.Transparent), centre, reach))
            },
        )
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            // A phone lying down: the drawing beside the words.
            val low = maxHeight < COLUMNS_LOW_HEIGHT && maxWidth > maxHeight
            Column(
                Modifier.align(Alignment.Center).fillMaxHeight().widthIn(max = if (low) COLUMNS_MIN_WIDTH else WELCOME_WIDTH).fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(44.dp)) {
                    androidx.compose.animation.AnimatedVisibility(before != null, Modifier.align(Alignment.CenterStart), enter = arriving(), exit = leaving()) {
                        BackButton(back)
                    }
                    if (pages.size > 1) Trail(pages, page, tint, Modifier.align(Alignment.Center))
                }
                AnimatedContent(
                    page,
                    Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val way = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(Moves.GLIDE.spec(threshold = IntOffset.VisibilityThreshold)) { it * way } + fadeIn(tween(Moves.FADE_IN_MS)))
                            .togetherWith(slideOutHorizontally(Moves.GLIDE.spec(threshold = IntOffset.VisibilityThreshold)) { -it * way } + fadeOut(tween(Moves.FADE_IN_MS)))
                    },
                    label = "welcomePage",
                ) { p ->
                    // The page that leaves keeps what it said, its check included.
                    val s = heldWhile(p == page, step(p))
                    PageBody(p, s, low, returning, permissions.autoStepShown(motionWanted, carStart))
                }
                Buttons(
                    label = when {
                        page == WelcomePage.READY -> "C'est parti"
                        shown == null -> "Continuer"
                        shown.granted -> "Suivant"
                        else -> shown.action
                    },
                    ready = page == WelcomePage.READY,
                    second = when {
                        shown == null || shown.granted -> null
                        shown.optional -> "Plus tard"
                        else -> shown.alternative?.first
                    },
                    secondColor = if (shown?.optional == true) zen.dim else if (zen.dark) SpotifyGreen else Color(0xFF12873C),
                    low = low,
                    onSecond = {
                        if (shown?.optional == true) {
                            passed = passed + page.name
                            page = missing.firstOrNull { it > page } ?: WelcomePage.READY
                        } else {
                            shown?.alternative?.second?.invoke()
                        }
                    },
                    onClick = {
                        when {
                            page == WelcomePage.READY -> onDone()
                            shown == null || shown.granted -> next()
                            else -> shown.onAsk()
                        }
                    },
                )
            }
        }
    }
}

/** On a phone lying down, the side kept for the drawing. */
private val LOW_SIDE = 250.dp

/** Widest a page of the welcome grows: words in the middle, never long lines. */
private val WELCOME_WIDTH = 520.dp

/** Where the driver stands: a dash of light per page, the current one longer. */
@Composable
private fun Trail(pages: List<WelcomePage>, page: WelcomePage, tint: Color, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        pages.forEach { p ->
            val width by animateFloatAsState(if (p == page) 26f else 7f, Moves.GLIDE.spec(), label = "trail")
            val color by animateColorAsState(
                if (p == page) tint else if (p < page) zen.text.copy(alpha = 0.55f) else zen.text.copy(alpha = 0.18f),
                tween(Moves.FADE_IN_MS),
                label = "trailColor",
            )
            Box(Modifier.width(width.dp).height(7.dp).clip(CircleShape).background(color))
        }
    }
}

@Composable
private fun PageBody(page: WelcomePage, step: WelcomeStep?, low: Boolean, returning: Boolean, startsAlone: Boolean) {
    val words: @Composable (Boolean) -> Unit = { centred ->
        val align = if (centred) TextAlign.Center else TextAlign.Start
        Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
            if (returning && step != null) {
                Text("Il manque une autorisation", color = zen.dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = align)
                Spacer(Modifier.height(6.dp))
            }
            Text(
                when (page) {
                    WelcomePage.HELLO -> "Bienvenue"
                    WelcomePage.READY -> "Tout est prêt"
                    else -> step?.title.orEmpty()
                },
                color = zen.text,
                fontSize = if (low) 28.sp else 32.sp,
                lineHeight = if (low) 34.sp else 38.sp,
                fontWeight = FontWeight.Bold,
                textAlign = align,
            )
            Spacer(Modifier.height(if (low) 8.dp else 12.dp))
            when (page) {
                WelcomePage.HELLO -> Promises(low)
                else -> Text(
                    if (page == WelcomePage.READY) {
                        if (startsAlone) {
                            "Prends la route : Zenith démarre seul dès que tu roules. Ou touche Démarrer avant de partir."
                        } else {
                            "Touche Démarrer avant de partir, puis ouvre Waze ou Maps : Zenith reste là."
                        }
                    } else {
                        step?.text.orEmpty()
                    },
                    color = zen.secondary,
                    fontSize = 17.sp,
                    lineHeight = 24.sp,
                    textAlign = align,
                )
            }
            step?.hint?.let { hint ->
                Spacer(Modifier.height(if (low) 14.dp else 20.dp))
                Hint(hint, done = step.granted, tint = page.tint)
            }
        }
    }
    val scroll = rememberScrollState()
    if (low) {
        Row(Modifier.fillMaxSize().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Emblem(page, step?.granted == true, 0.82f, Modifier.width(LOW_SIDE))
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 8.dp)) { words(false) }
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tight = maxHeight < 540.dp
            val room = maxHeight
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).heightIn(min = room).padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Emblem(page, step?.granted == true, if (tight) 0.8f else 1.1f, Modifier.fillMaxWidth())
                Spacer(Modifier.height(if (tight) 8.dp else 28.dp))
                words(true)
                // The eye rests a little above the middle.
                Spacer(Modifier.height(if (tight) 0.dp else 24.dp))
            }
        }
    }
}

/** What Zenith is, in three lines. */
@Composable
private fun Promises(low: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(if (low) 8.dp else 16.dp), modifier = Modifier.padding(top = if (low) 0.dp else 10.dp)) {
        Promise(Glyphs.sound, Color(0xFFFF453A), "Prévenu à temps, même écran éteint ou derrière Waze")
        Promise(Glyphs.navigate, Color(0xFF0A84FF), "Seulement les radars de la route que tu suis")
        Promise(Glyphs.check, Color(0xFF30D158), "Gratuit, sans pub, sans compte : tes trajets restent ici")
    }
}

@Composable
private fun Promise(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).background(tint.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
            Image(icon, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
        }
        Spacer(Modifier.width(14.dp))
        Text(text, color = zen.text, fontSize = 16.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f, fill = false))
    }
}

/** What to touch on Android's own screen, said just before it opens; done, it fades back. */
@Composable
private fun Hint(text: String, done: Boolean, tint: Color) {
    val alpha by animateFloatAsState(if (done) 0.4f else 1f, tween(Moves.FADE_IN_MS), label = "hint")
    Row(
        Modifier.glass(RoundedCornerShape(18.dp), zen.group).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(Glyphs.touch, null, Modifier.size(20.dp), alpha = alpha, colorFilter = ColorFilter.tint(tint))
        Spacer(Modifier.width(12.dp))
        Text(text, color = zen.text.copy(alpha = 0.9f * alpha), fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f, fill = false))
    }
}

/**
 * The drawing of a page, [scale] times its size: what the permission opens ([WelcomeScene]) and, at
 * its foot, the step's icon on a disc of light with rings going out of it. Granted, the disc turns
 * green, the check pops and one brighter ring runs out. The first and last pages: a big disc alone.
 */
@Composable
private fun Emblem(page: WelcomePage, granted: Boolean, scale: Float, modifier: Modifier) {
    val density = LocalDensity.current
    Box(modifier.height(EMBLEM_HEIGHT * scale), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            val scene = page.scene
            if (scene == null) {
                Disc(page, granted, 118.dp)
            } else {
                Box(Modifier.requiredSize(SCENE_WIDTH, SCENE_HEIGHT + DISC / 2), contentAlignment = Alignment.TopCenter) {
                    WelcomeScene(scene, page.tint)
                    Box(Modifier.align(Alignment.BottomCenter)) { Disc(page, granted, DISC) }
                }
            }
        }
    }
}

private val EMBLEM_HEIGHT = 192.dp
private val DISC = 52.dp

@Composable
private fun Disc(page: WelcomePage, granted: Boolean, size: Dp) {
    val done = granted || page == WelcomePage.READY
    val color by animateColorAsState(if (done) Granted else page.tint, tween(Moves.FADE_IN_MS), label = "emblem")
    val rings = rememberInfiniteTransition(label = "rings")
    val turn by rings.animateFloat(0f, 1f, infiniteRepeatable(tween(3_600, easing = LinearEasing)), label = "ring")
    val burst = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(granted) }
    LaunchedEffect(granted) {
        if (granted && !seen) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(800, easing = LinearOutSlowInEasing))
        }
        seen = granted
    }
    Box(contentAlignment = Alignment.Center) {
        Box(
            Modifier.requiredSize(size).drawBehind {
                val r = this.size.minDimension / 2
                for (i in 0 until RINGS) {
                    val k = (turn + i / RINGS.toFloat()) % 1f
                    // In and out softly: a ring is never seen starting or stopping.
                    val light = 0.42f * (k / 0.15f).coerceAtMost(1f) * (1f - k) * (1f - k)
                    drawCircle(color.copy(alpha = light), r * (1f + 0.75f * k), style = Stroke(1.5.dp.toPx()))
                }
                val b = burst.value
                if (b < 1f) drawCircle(color.copy(alpha = 0.7f * (1f - b)), r * (1f + 0.9f * b), style = Stroke(3.dp.toPx() * (1f - b) + 0.5f))
            },
            contentAlignment = Alignment.Center,
        ) {
            if (page == WelcomePage.HELLO) {
                Image(painterResource(if (zen.dark) R.drawable.ic_logo_foreground else R.drawable.ic_logo_ink), null, Modifier.requiredSize(size * 1.5f))
            } else {
                Box(
                    Modifier.fillMaxSize().clip(CircleShape).drawBehind {
                        drawRect(Brush.verticalGradient(listOf(color.lighter(), color)))
                        // Light catching the top of the disc.
                        drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.28f), 0.5f to Color.Transparent))
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        done,
                        transitionSpec = { (scaleIn(Moves.POP.spec(), initialScale = 0.4f) + fadeIn(tween(Moves.FADE_IN_MS))).togetherWith(leaving(to = 0.8f)) },
                        contentAlignment = Alignment.Center,
                        label = "emblemIcon",
                    ) { ok ->
                        Image((if (ok) Glyphs.check else page.icon) ?: Glyphs.check, null, Modifier.size(size * 0.46f), colorFilter = ColorFilter.tint(Color.White))
                    }
                }
            }
        }
    }
}

private const val RINGS = 3

private fun Color.lighter(): Color = Color(red + (1 - red) * 0.25f, green + (1 - green) * 0.25f, blue + (1 - blue) * 0.25f, alpha)

/** The big button and, under it (beside it on a phone lying down), a quieter one; its place is kept so nothing moves. */
@Composable
private fun Buttons(label: String, ready: Boolean, second: String?, secondColor: Color, low: Boolean, onSecond: () -> Unit, onClick: () -> Unit) {
    val quiet: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.height(48.dp), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedVisibility(second != null, enter = fadeIn(tween(Moves.FADE_IN_MS)), exit = fadeOut(tween(Moves.FADE_OUT_MS))) {
                Text(
                    heldWhile(second != null, second.orEmpty()),
                    color = heldWhile(second != null, secondColor),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.tap(shape = RoundedCornerShape(14.dp), sound = UiSound.Kind.TAP, lift = 1.04f, onClick = onSecond)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
    if (low) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(LOW_SIDE))
            GoButton(label, ready, Modifier.weight(1f), onClick)
            if (second != null) quiet(Modifier.padding(start = 12.dp))
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            GoButton(label, ready, Modifier.fillMaxWidth(), onClick)
            quiet(Modifier.fillMaxWidth())
        }
    }
}

/** The one button; on the last page a ring of light breathes out of it. */
@Composable
private fun GoButton(label: String, ready: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val glow = rememberInfiniteTransition(label = "go")
    val pulse by glow.animateFloat(0f, 1f, infiniteRepeatable(tween(1_400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "goPulse")
    val shape = RoundedCornerShape(20.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .drawBehind {
                if (!ready) return@drawBehind
                val grow = 8.dp.toPx() * pulse
                drawRoundRect(
                    Granted.copy(alpha = 0.35f * (1f - pulse)),
                    topLeft = Offset(-grow, -grow),
                    size = Size(size.width + 2 * grow, size.height + 2 * grow),
                    cornerRadius = CornerRadius(20.dp.toPx() + grow),
                    style = Stroke(2.dp.toPx()),
                )
            }
            .tap(
                shape = shape,
                sound = if (ready) UiSound.Kind.SUCCESS else UiSound.Kind.TAP,
                lift = 1.04f,
                glow = if (zen.dark) PressShade else PressLight,
                onClick = onClick,
            )
            .glass(shape, zen.prominent).padding(vertical = 18.dp),
    ) {
        AnimatedContent(label, transitionSpec = { rolling() }, contentAlignment = Alignment.Center, label = "goText") { text ->
            Text(text, color = zen.onProminent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}
