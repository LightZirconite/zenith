package zenith.app

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import zenith.core.Buzz
import zenith.core.BuzzStrength
import zenith.core.FluidReport
import zenith.core.Fluidity
import zenith.core.Moves
import zenith.core.SoundChoice
import zenith.core.Speech
import zenith.core.UpdateReminder

/** Grouped lists the iOS way: the system's red and green, the rest from the palette ([zen]). */
private val Destructive = Color(0xFFFF453A)
private val Green = Color(0xFF30D158)

/** The settings' pages, under the menu, in its order; a page with a [parent] opens from it, not from the menu. */
private enum class SettingsPage(val title: String, val parent: SettingsPage? = null) {
    APPEARANCE("Apparence"),
    SOUND("Son et voix"),
    ANNOUNCED("Ce qui est annoncé"),
    LIMITS("Limites de vitesse"),
    SCREEN("Écran"),
    MUSIC("Musique"),
    CAR("En voiture"),
    APP("Application"),

    /** The driving-test practice, a little hidden: at the bottom of « Application ». */
    PRACTICE("Entraînement au permis", APP),

    /** What is drawn on this device and what the last drive cost it. */
    REPORT(FluidReport.TITLE, SCREEN),
    ;

    /** How deep the page lies: 1 under the menu, 2 under another page. */
    val depth: Int get() = if (parent == null) 1 else 2
}

/**
 * The few choices Zenith offers, the way iOS Settings shows them: a menu of categories, each one
 * opening its own page of groups. Everything else is automatic.
 */
@Composable
fun SettingsScreen(
    settings: SettingsState,
    version: String,
    onChange: ((SettingsState) -> SettingsState) -> Unit,
    onPairCar: () -> Unit,
    onUnpairCar: (Car) -> Unit,
    onBack: () -> Unit,
    onShareTrip: (() -> Unit)? = null,
    mediaAllowed: Boolean = false,
    onAllowMedia: () -> Unit = {},
    /** Where the notification access stands on Android 13+: 0 activate, 1 unlock (blocked), 2 activate again. */
    mediaStep: Int = 0,
    spotify: SpotifyAccount = SpotifyAccount(configured = false),
    onSpotifyConnect: () -> Unit = {},
    onSpotifyDisconnect: () -> Unit = {},
    permissions: Permissions? = null,
    onMotionPermission: () -> Unit = {},
    update: UpdateState = UpdateState.Idle,
    onCheckUpdate: () -> Unit = {},
    /** Opens the "what's new" window of this version. */
    onWhatsNew: () -> Unit = {},
    /** Samsung only: opens its sleeping-apps screen. */
    onSamsungSleep: (() -> Unit)? = null,
    /** Google Play Protect is on ([PlayProtect]); null: not known. */
    playProtect: Boolean? = null,
    /** Opens Play Protect's screen; null without the Play Store. */
    onPlayProtect: (() -> Unit)? = null,
    /** Starts the driving-test practice (and leaves the settings). */
    onStartPractice: () -> Unit = {},
    /** The practice on the simulated drive, to feel its vibrations at home. */
    onPracticeDemo: () -> Unit = {},
    /** Plays one of the practice's vibrations, to feel it (and hear whether it can be heard). */
    onTestBuzz: (Buzz, BuzzStrength) -> Unit = { _, _ -> },
    /** Zenith may turn "Ne pas déranger" on for the practice. */
    silenceAccess: Boolean = false,
    onSilenceAccess: () -> Unit = {},
    /** The device has a vibration motor (a head unit has none). */
    canVibrate: Boolean = true,
    /** Sends « Relevé de fluidité » where the driver wants. */
    onShareReport: (List<FluidReport.Line>) -> Unit = {},
) {
    val context = LocalContext.current
    val view = LocalView.current
    val headUnit = remember { HeadUnit.isHeadUnit(context) }
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    // The menu keeps its place when a page is left.
    val menuScroll = rememberScrollState()
    // [selected]: the row lit in the menu when its page stands beside it, none when pages are pushed.
    val menu: @Composable (SettingsPage?, Boolean) -> Unit = { selected, low ->
        SettingsMenu(settings, version, update, mediaAllowed, spotify, menuScroll, selected, low, onBack) { page = it }
    }
    // A page's groups, the same pushed over the menu or beside it.
    val rows: @Composable (SettingsPage) -> Unit = { shown ->
        when (shown) {
            SettingsPage.APPEARANCE -> AppearanceRows(settings.appearance) { a -> onChange { it.copy(appearance = a) } }
            SettingsPage.SOUND -> {
                Section(
                    null,
                    footer = "Le son suit la voiture : plus discret en ville, plus fort quand tu roules vite. Musique en pause désactivée : " +
                        "pendant une annonce, elle baisse seulement, puis remonte toute seule.",
                ) {
                    ToggleRow(
                        "Annonces vocales",
                        "Une voix dit les alertes. Désactivé : seulement des bips, et l'écran dit en quelques mots pourquoi",
                        settings.voice,
                        icon = Glyphs.voice,
                        tint = Color(0xFF5E5CE6),
                    ) { on -> onChange { it.copy(voice = on) } }
                    if (settings.voice) {
                        Divider()
                        VoiceRow()
                    }
                    Divider()
                    ToggleRow(
                        "Monter le volume au départ",
                        "À 60 % s'il est plus bas, pour bien entendre. Remis comme avant à l'arrêt",
                        settings.raiseVolume,
                        icon = Glyphs.volume,
                        tint = Color(0xFFFF9F0A),
                    ) { on -> onChange { it.copy(raiseVolume = on) } }
                    Divider()
                    ToggleRow(
                        "Musique en pause pendant les alertes",
                        "La musique et les vidéos baissent, s'arrêtent le temps du bip et de la voix, puis reprennent en remontant doucement. Désactivé : elles baissent seulement",
                        settings.pauseMusic,
                        icon = Glyphs.pause,
                        tint = Color(0xFFFF375F),
                    ) { on -> onChange { it.copy(pauseMusic = on) } }
                }
                if (!headUnit) SoundOutputRows(settings.soundChoice) { choice -> onChange { it.copy(soundChoice = choice) } }
            }
            SettingsPage.ANNOUNCED -> {
                Section(
                    null,
                    footer = "Les radars sont toujours annoncés. Pour n'entendre qu'eux, désactive tout ce qui est ici. " +
                        "« Trop vite » veut dire : à la vitesse où un radar flasherait (56 dans un 50, 96 dans un 90, 138 dans un 130).\n\n" +
                        "Voitures radar : personne ne sait où elles roulent aujourd'hui. Zenith connaît les routes et les heures où " +
                        "elles ont roulé le plus souvent (mesures publiées par l'État) et te prévient quand tu y es.",
                ) {
                    ToggleRow("Excès de vitesse", "La voix dit « Limite 80 » quand tu roules trop vite", settings.speeding, icon = Glyphs.gauge, tint = Color(0xFFFF453A)) { on ->
                        onChange { it.copy(speeding = on) }
                    }
                    Divider()
                    ToggleRow("Bips de danger", "Des bips de plus en plus rapides si tu arrives trop vite sur un radar", settings.dangerBeeps, icon = Glyphs.sound, tint = Color(0xFFFF375F)) { on ->
                        onChange { it.copy(dangerBeeps = on) }
                    }
                    Divider()
                    ToggleRow("Résultat au passage", "Après un radar : « flash probable » si tu étais trop vite. Fin de tronçon : ta moyenne", settings.passResult, icon = Glyphs.check, tint = Color(0xFF30D158)) { on ->
                        onChange { it.copy(passResult = on) }
                    }
                    Divider()
                    ToggleRow("Itinéraires de contrôle", "Routes où un radar est déplacé d'une cabine à l'autre : prévenu en y entrant", settings.zones, icon = Glyphs.trip, tint = Color(0xFFFF9F0A)) { on ->
                        onChange { it.copy(zones = on) }
                    }
                    Divider()
                    ToggleRow("Dangers de la route", "Passages à niveau, virages dangereux, sorties d'école : prévenu avant", settings.hazards, icon = Glyphs.warning, tint = Color(0xFFFFD60A)) { on ->
                        onChange { it.copy(hazards = on) }
                    }
                    Divider()
                    ToggleRow("Radars autonomes possibles", "Endroits où un radar autonome est parfois posé : annoncés comme possibles. Désactivé : ni annoncés ni affichés", settings.possibleRadars, icon = Glyphs.camera, tint = Color(0xFFFF9F0A)) { on ->
                        onChange { it.copy(possibleRadars = on) }
                    }
                    Divider()
                    ToggleRow("Voitures radar", "Prévenu en arrivant sur une route où les voitures radar privées roulent souvent à cette heure-ci", settings.patrols, icon = Glyphs.car, tint = Color(0xFF64D2FF)) { on ->
                        onChange { it.copy(patrols = on) }
                    }
                    Divider()
                    ToggleRow("GPS perdu", "Prévenu quand le GPS ne répond plus depuis un moment : plus aucune alerte tant qu'il n'est pas revenu", settings.sayGps, icon = Glyphs.auto, tint = Color(0xFF8E8E93)) { on ->
                        onChange { it.copy(sayGps = on) }
                    }
                }
            }
            SettingsPage.LIMITS -> {
                Section(
                    null,
                    footer = "Pour la pluie, Zenith demande la météo pendant le trajet (Open-Meteo, gratuit) en n'envoyant qu'une " +
                        "position approximative, à 10 km près.",
                ) {
                    ToggleRow("Jeune permis", "Tes limites : 110 sur autoroute, 100 sur voie rapide, 80 sur route", settings.probationary, icon = Glyphs.learner, tint = Color(0xFF30B0C7)) { on ->
                        onChange { it.copy(probationary = on) }
                    }
                    Divider()
                    ToggleRow("Pluie automatique", "S'il pleut, les limites baissent toutes seules (110 · 100 · 80)", settings.autoRain, icon = Glyphs.rain, tint = Color(0xFF0A84FF)) { on ->
                        onChange { it.copy(autoRain = on) }
                    }
                    Divider()
                    ToggleRow("Prévenir dès 3 km/h au-dessus", "Alerte dès 53 dans un 50, sans attendre la vitesse où un radar flashe", settings.earlySpeeding, icon = Glyphs.bell, tint = Color(0xFFFF9F0A)) { on ->
                        onChange { it.copy(earlySpeeding = on) }
                    }
                }
            }
            SettingsPage.SCREEN -> {
                Section(
                    null,
                    footer = "Musique en avant : dès qu'un radar, un tronçon ou un danger arrive, la carte reprend tout l'écran, puis la musique " +
                        "revient. La vitesse reste toujours à sa place.\n\n" +
                        "Canvas : environ 3 Mo par titre, gardés sur le téléphone ; tous les titres n'en ont pas, sinon la pochette floutée. " +
                        "Les alertes de conduite sonnent toujours, même sans les sons des boutons.",
                ) {
                    ToggleRow(
                        "Musique en avant",
                        if (settings.canvasFirst) {
                            "La vidéo de ta musique garde la plus grande partie de l'écran, la carte reste en haut"
                        } else {
                            "Désactivé : la carte prend l'écran dès que tu roules, la vidéo de ta musique ne monte qu'à l'arrêt"
                        },
                        settings.canvasFirst,
                        icon = Glyphs.canvas,
                        tint = Color(0xFFFF2D55),
                    ) { on -> onChange { it.copy(canvasFirst = on) } }
                    Divider()
                    ToggleRow("Canvas", if (Fluid.level.movingVideo) "La petite vidéo en boucle des titres, derrière la carte" else VIDEO_STILL, settings.spotifyCanvas, icon = Glyphs.canvas, tint = Color(0xFFBF5AF2)) { on ->
                        onChange { it.copy(spotifyCanvas = on) }
                    }
                    Divider()
                    ToggleRow(
                        "Animations de départ et d'arrivée",
                        if (!Fluid.level.flight) {
                            LEFT_OUT
                        } else if (settings.flight) {
                            "Le saut dans les étoiles quand tu touches « Démarrer », et le retour vers l'accueil quand tu t'arrêtes"
                        } else {
                            "Désactivé : la carte s'ouvre dès que le GPS te trouve, et l'accueil revient tout de suite à l'arrêt"
                        },
                        settings.flight,
                        icon = Glyphs.globe,
                        tint = Color(0xFF5856D6),
                    ) { on -> onChange { it.copy(flight = on) } }
                    Divider()
                    val skyStatus by SkyWatch.status.collectAsState()
                    ToggleRow(
                        "Météo à l'écran",
                        if (settings.weatherFx) skyStatus + (if (Fluid.level.movingWeather) "" else ". $WEATHER_STILL") else "Pluie, neige ou brouillard dessinés sur la carte, selon le temps qu'il fait",
                        settings.weatherFx,
                        icon = Glyphs.rain,
                        tint = Color(0xFF5AC8FA),
                    ) { on -> onChange { it.copy(weatherFx = on) } }
                    Divider()
                    ToggleRow(
                        "Écran au repos",
                        "Sur batterie, quand aucun radar n'est proche, la carte s'assombrit ; la vitesse et la limite restent bien visibles. " +
                            "Tout se rallume avant une alerte, ou quand tu touches l'écran",
                        settings.restScreen,
                        icon = Glyphs.moon,
                        tint = Color(0xFF5E5CE6),
                    ) { on -> onChange { it.copy(restScreen = on) } }
                    Divider()
                    ToggleRow("Sons des boutons", "Un son très léger quand tu changes quelque chose, jamais quand tu passes d'une page à l'autre", settings.uiSounds, icon = Glyphs.sound, tint = Color(0xFFAF52DE)) { on ->
                        onChange { it.copy(uiSounds = on) }
                    }
                }
                FluidityRows(settings.fluidity) { choice -> onChange { it.copy(fluidity = choice) } }
                Section(null, footer = FluidReport.SUBTITLE) {
                    MenuRow(SettingsPage.REPORT, null, Glyphs.gauge, Color(0xFF30B0C7), null) { page = it }
                }
            }
            SettingsPage.MUSIC -> {
                Section(
                    null,
                    footer = "Musique : Android appelle cela « accès aux notifications » ; Zenith n'y lit que la musique en cours. " +
                        "Option grisée : Infos de l'appli Zenith → ⋮ → « Autoriser les paramètres restreints ».\n\n" +
                        "Il faut l'un des deux : cet accès (tous les lecteurs) ou ton compte Spotify. Spotify n'accepte que 5 comptes, " +
                        "ajoutés par l'auteur.",
                ) {
                    InfoRow(
                        "Musique",
                        when {
                            mediaAllowed -> "Titre, pochette et commandes de ton lecteur pendant la conduite"
                            spotify.connected -> "Spotify connecté. Cet accès ajouterait les autres lecteurs (Deezer, YouTube Music…)"
                            else -> "Obligatoire, ou bien ton compte Spotify : pour voir et piloter ta musique"
                        },
                        done = mediaAllowed,
                        icon = Glyphs.music,
                        tint = Color(0xFFFF2D55),
                    )
                    if (!mediaAllowed) {
                        Divider()
                        ActionRow(
                            if (Build.VERSION.SDK_INT >= 33 && mediaStep == 1) "Débloquer (paramètres restreints)" else "Autoriser l'accès",
                            sound = UiSound.Kind.OPEN,
                            onClick = onAllowMedia,
                        )
                    }
                    Divider()
                    SpotifyRows(spotify, mediaAllowed, onSpotifyConnect, onSpotifyDisconnect)
                }
            }
            SettingsPage.CAR -> {
                Section(
                    null,
                    footer = "Tu n'es pas au volant ? Touche « Arrêter » : Zenith ne se relance plus seul avant la fin du trajet. " +
                        "Mieux vaut laisser le démarrage automatique activé.\n\n" +
                        "Démarrage en roulant : Android demande « Activité physique », puis la position « Toujours autoriser » ; " +
                        "sans elle, le GPS est coupé quand Zenith démarre seul.\n\n" +
                        "L'arrêt automatique ne coupe jamais sur autoroute ni dans un bouchon. Une conduite lancée par ta voiture " +
                        "s'arrête quand elle se déconnecte.",
                ) {
                    ToggleRow(
                        "Démarrage automatique",
                        if (settings.autoStart) "Zenith se lance seul quand tu roules ou quand ta voiture se connecte" else "Zenith ne se lance que si tu touches « Démarrer »",
                        settings.autoStart,
                        icon = Glyphs.auto,
                        tint = Color(0xFF32D74B),
                    ) { on -> onChange { it.copy(autoStart = on) } }
                    if (settings.autoStart) {
                        if (headUnit) {
                            Divider()
                            ToggleRow("Démarrage à l'allumage", "Zenith se lance dès que l'autoradio s'allume avec le contact", settings.bootStart, icon = Glyphs.car, tint = Color(0xFF34C759)) { on ->
                                onChange { it.copy(bootStart = on) }
                            }
                        }
                        Divider()
                        MotionRows(settings, permissions, onChange, onMotionPermission)
                        Divider()
                        CarRows(settings.cars, onPairCar, onUnpairCar)
                    }
                    Divider()
                    ToggleRow("Arrêt automatique", "Zenith s'arrête seul une fois garé 10 min, si tu repars à pied ou sans GPS", settings.autoStop, icon = Glyphs.park, tint = Color(0xFF8E8E93)) { on ->
                        onChange { it.copy(autoStop = on) }
                    }
                }
            }
            SettingsPage.APP -> {
                Section(null, footer = UpdateReminder.EXPLAINED) {
                    InfoRow(
                        "Mises à jour",
                        when (update) {
                            is UpdateState.UpToDate -> "À jour : version ${update.version}"
                            UpdateState.Checking -> "Recherche d'une nouvelle version…"
                            is UpdateState.Downloading -> "Téléchargement de la version ${update.version}… ${(update.progress * 100).roundToInt()} %"
                            is UpdateState.Ready ->
                                if (update.asked) "Version ${update.version} téléchargée, elle s'installe" else "Version ${update.version} prête à installer"
                            is UpdateState.PutOff -> "Version ${update.version} pas encore installée : touche « Rechercher maintenant »"
                            is UpdateState.Installing, is UpdateState.NeedsConfirmation -> "Installation en cours…"
                            is UpdateState.Failed -> update.message
                            is UpdateState.Blocked -> "Version ${update.version} bloquée par " + if (update.playProtect) "Play Protect" else "le téléphone (Blocage automatique)"
                            UpdateState.Idle -> "Version $version. Zenith cherche une nouvelle version à chaque ouverture"
                        },
                        done = update is UpdateState.UpToDate,
                        icon = Glyphs.update,
                        tint = Color(0xFF0A84FF),
                    )
                    Divider()
                    ActionRow("Rechercher maintenant", onClick = onCheckUpdate)
                    Divider()
                    ActionRow("Nouveautés de la version $version", sound = UiSound.Kind.OPEN, onClick = onWhatsNew)
                    if (onPlayProtect != null) {
                        Divider()
                        InfoRow(
                            "Play Protect",
                            if (playProtect == false) {
                                "Désactivé : les mises à jour de Zenith s'installent sans sa question. Il ne vérifie plus aucune appli du téléphone"
                            } else {
                                (if (playProtect == true) "Activé : il peut te demander ton accord à chaque mise à jour. " else "") +
                                    "Pour ne plus voir sa question, désactive « Analyser les applications avec Play Protect » " +
                                    "(Play Store, ta photo de profil, Play Protect, roue dentée). Il ne vérifiera alors plus aucune appli du téléphone"
                            },
                            icon = Glyphs.warning,
                            tint = Color(0xFF34C759),
                        )
                        Divider()
                        ActionRow("Ouvrir Play Protect", sound = UiSound.Kind.OPEN, onClick = onPlayProtect)
                    }
                    if (onSamsungSleep != null) {
                        Divider()
                        InfoRow("Samsung : jamais en veille", "Sinon Samsung endort Zenith et les alertes peuvent rester muettes", icon = Glyphs.park, tint = Color(0xFF8E8E93))
                        Divider()
                        ActionRow("Ouvrir la batterie de Samsung", sound = UiSound.Kind.OPEN, onClick = onSamsungSleep)
                    }
                    if (onShareTrip != null) {
                        Divider()
                        InfoRow("Dernier trajet", "Envoie-le si une alerte a manqué ou était fausse", icon = Glyphs.trip, tint = Color(0xFF8E8E93))
                        Divider()
                        ActionRow("Partager le trajet", sound = UiSound.Kind.OPEN, onClick = onShareTrip)
                    }
                }
                Section(null, footer = "Pour les leçons de conduite : la carte seule, aucun son, et le téléphone vibre doucement dans ta poche avant chaque carrefour.") {
                    MenuRow(SettingsPage.PRACTICE, null, Glyphs.learner, Color(0xFF30B0C7), null) { page = it }
                }
            }
            SettingsPage.PRACTICE -> PracticeRows(settings, canVibrate, silenceAccess, onStartPractice, onPracticeDemo, onSilenceAccess, onTestBuzz) { strength ->
                onChange { it.copy(buzzStrength = strength) }
            }
            SettingsPage.REPORT -> ReportRows(onShareReport)
        }
        Spacer(Modifier.height(24.dp))
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= COLUMNS_MIN_WIDTH) {
            // Wide screen: the menu and the chosen page side by side; the back gesture leaves the
            // settings, from a page opened by another it goes back to that one first.
            BackHandler(enabled = page?.parent != null) {
                UiSound.play(UiSound.Kind.CLOSE, view)
                page = page?.parent
            }
            SettingsColumns(page ?: SettingsPage.entries.first(), low = maxHeight < COLUMNS_LOW_HEIGHT, menu, rows) { page = it }
            return@BoxWithConstraints
        }
        PushedScreens(
            page,
            depth = { it?.depth ?: 0 },
            backTo = page?.parent,
            canGoBack = page != null,
            onBack = {
                UiSound.play(UiSound.Kind.CLOSE, view)
                page = page?.parent
            },
        ) { shown ->
            if (shown == null) {
                menu(null, false)
            } else {
                LargeTitlePage(title = shown.title, leading = { BackButton { page = shown.parent } }) { rows(shown) }
            }
        }
    }
}

/** Sizes of the words beside the menu, where the screen is read from further away. */
private class RowText(val title: TextUnit, val text: TextUnit, val line: TextUnit)

private val PageText = RowText(17.sp, 14.sp, 19.sp)
private val ColumnText = RowText(17.sp, 15.sp, 20.sp)
private val LocalRowText = staticCompositionLocalOf { PageText }

/**
 * The settings on a wide screen (tablet, phone lying down): the menu on the left with the
 * [selected] row lit, and that row's page beside it, its title level with the menu's. Plain
 * background, no stars behind the words, and larger descriptions: it is read at a glance. [low] (a
 * phone lying down): narrower menu and margins, the height goes to the settings themselves.
 */
@Composable
private fun SettingsColumns(
    selected: SettingsPage,
    low: Boolean,
    menu: @Composable (SettingsPage?, Boolean) -> Unit,
    rows: @Composable (SettingsPage) -> Unit,
    onOpen: (SettingsPage) -> Unit,
) {
    Row(Modifier.fillMaxSize().background(zen.bg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        // A page opened from another lights that one.
        Box(Modifier.width(if (low) COLUMNS_MENU_LOW_WIDTH else COLUMNS_MENU_WIDTH).fillMaxHeight()) { menu(selected.parent ?: selected, low) }
        AnimatedContent(
            selected,
            Modifier.weight(1f).fillMaxHeight(),
            transitionSpec = { arriving(from = 0.985f) togetherWith leaving(to = 1f) },
            label = "settingsColumn",
        ) { shown ->
            ColumnPage(
                shown.title,
                low,
                back = shown.parent?.let { parent -> { onOpen(parent) } },
                modifier = Modifier.padding(start = if (low) 12.dp else 24.dp, end = if (low) 20.dp else 40.dp),
            ) {
                CompositionLocalProvider(LocalRowText provides ColumnText) { rows(shown) }
            }
        }
    }
}

/** One column of the wide settings: its title and its way [back] stay, the rest scrolls under them. */
@Composable
private fun ColumnPage(
    title: String,
    low: Boolean,
    back: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))) {
        Row(Modifier.padding(top = if (low) 8.dp else 20.dp).height(COLUMNS_HEADER), verticalAlignment = Alignment.CenterVertically) {
            if (back != null) {
                BackButton(back)
                Spacer(Modifier.width(12.dp))
            }
            Text(title, color = zen.text, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
        }
        Column(Modifier.weight(1f).scrollEdge(scroll).verticalScroll(scroll).widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth(), content = content)
    }
}

/** The titles of the two columns, on one line. */
private val COLUMNS_HEADER = 48.dp

/**
 * The menu: Zenith and its radars at the top, then the categories in three groups, each with its
 * tile, its name, a word on where it stands, and a chevron, as in iOS Settings.
 */
@Composable
private fun SettingsMenu(
    settings: SettingsState,
    version: String,
    update: UpdateState,
    mediaAllowed: Boolean,
    spotify: SpotifyAccount,
    scroll: ScrollState,
    /** The row whose page stands beside the menu (wide screen). */
    selected: SettingsPage?,
    low: Boolean,
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
) {
    val groups: @Composable ColumnScope.() -> Unit = {
        Section(null) {
            MenuRow(SettingsPage.APPEARANCE, settings.appearance.label, Glyphs.appearance, Color(0xFF636366), selected, onOpen)
            Divider()
            MenuRow(SettingsPage.SOUND, if (settings.voice) "Voix" else "Bips seuls", Glyphs.voice, Color(0xFF5E5CE6), selected, onOpen)
            Divider()
            val told = listOf(
                settings.speeding, settings.dangerBeeps, settings.passResult, settings.zones, settings.hazards,
                settings.possibleRadars, settings.patrols, settings.sayGps,
            ).count { it }
            MenuRow(SettingsPage.ANNOUNCED, if (told == 8) "Tout" else "Radars + $told", Glyphs.bell, Color(0xFFFF3B30), selected, onOpen)
            Divider()
            MenuRow(SettingsPage.LIMITS, if (settings.probationary) "Jeune permis" else null, Glyphs.gauge, Color(0xFFFF9F0A), selected, onOpen)
        }
        Section(null) {
            MenuRow(SettingsPage.SCREEN, null, Glyphs.screen, Color(0xFF0A84FF), selected, onOpen)
            Divider()
            MenuRow(
                SettingsPage.MUSIC,
                when {
                    mediaAllowed -> "Tous les lecteurs"
                    spotify.connected -> "Spotify"
                    else -> "À autoriser"
                },
                Glyphs.music,
                Color(0xFFFF2D55),
                selected,
                onOpen,
            )
            Divider()
            MenuRow(SettingsPage.CAR, if (settings.autoStart) "Automatique" else "À la main", Glyphs.car, Color(0xFF34C759), selected, onOpen)
        }
        Section(null) {
            MenuRow(
                SettingsPage.APP,
                when (update) {
                    is UpdateState.UpToDate -> "À jour"
                    is UpdateState.Downloading, is UpdateState.Ready, is UpdateState.PutOff, is UpdateState.Installing,
                    is UpdateState.NeedsConfirmation -> "Mise à jour"
                    else -> version.takeIf { it.isNotEmpty() }
                },
                Glyphs.update,
                Color(0xFF8E8E93),
                selected,
                onOpen,
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "Zenith $version\nCartes © OpenFreeMap © OpenMapTiles © OpenStreetMap\nRadars et voitures radar : data.gouv.fr (Licence Ouverte), OpenStreetMap (ODbL), Lufop\n" +
                "Astuce : appui long sur le logo de l'accueil pour un trajet de démo.",
            color = zen.dim,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        Spacer(Modifier.height(12.dp))
    }
    if (selected == null) {
        LargeTitlePage(title = "Réglages", leading = { BackButton(onBack) }, scroll = scroll) {
            val data by DriveState.data.collectAsState()
            StatusCard(data, update)
            groups()
        }
    } else {
        ColumnPage("Réglages", low, onBack, Modifier.padding(start = 16.dp, end = 8.dp), scroll, groups)
    }
}

/**
 * A category of the menu: its tile, its name, where it stands in gray, a chevron; opens its page.
 * [selected] (its page stands beside the menu): lit in the accent colour, its words in white.
 */
@Composable
private fun MenuRow(page: SettingsPage, value: String?, icon: ImageVector, tint: Color, selected: SettingsPage?, onOpen: (SettingsPage) -> Unit) {
    val lit = page == selected
    val fill by animateColorAsState(zen.accent.copy(alpha = if (lit) 0.9f else 0f), tween(Moves.FADE_OUT_MS), label = "menuRowFill")
    val text by animateColorAsState(if (lit) Color.White else zen.text, tween(Moves.FADE_OUT_MS), label = "menuRowText")
    val dim by animateColorAsState(if (lit) Color.White else zen.dim, tween(Moves.FADE_OUT_MS), label = "menuRowDim")
    Row(
        Modifier.fillMaxWidth().tap(sound = UiSound.Kind.OPEN, lift = 1f) { onOpen(page) }
            .padding(horizontal = 6.dp, vertical = 3.dp).background(fill, RoundedCornerShape(14.dp))
            .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(icon, tint)
        Text(page.title, color = text, fontSize = 17.sp, modifier = Modifier.weight(1f))
        value?.let {
            Spacer(Modifier.width(8.dp))
            Text(it, color = dim, fontSize = 17.sp, maxLines = 1, softWrap = false)
        }
        // The forward chevron: the back one turned round. Beside its page, the lit row says enough.
        if (selected == null) {
            Spacer(Modifier.width(10.dp))
            Chevron(zen.dim.copy(alpha = 0.7f), Modifier.size(width = 7.dp, height = 12.dp).scale(scaleX = -1f, scaleY = 1f))
        }
    }
}

/** Light, dark, or as the phone: a list with a check on the choice, as in iOS. */
@Composable
private fun AppearanceRows(current: Appearance, onPick: (Appearance) -> Unit) {
    Section(
        null,
        footer = "Automatique : Zenith suit le réglage clair ou sombre du téléphone, et change avec lui (le soir par exemple). " +
            "La petite fenêtre par-dessus Waze ou Maps aussi. Seul le décollage dans les étoiles reste sombre.",
    ) {
        Appearance.entries.forEachIndexed { i, appearance ->
            if (i > 0) Divider()
            Row(
                Modifier.fillMaxWidth().tap(sound = UiSound.Kind.TAP, lift = 1f) { onPick(appearance) }.padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RowIcon(
                    when (appearance) {
                        Appearance.SYSTEM -> Glyphs.appearance
                        Appearance.LIGHT -> Glyphs.sun
                        Appearance.DARK -> Glyphs.moon
                    },
                    when (appearance) {
                        Appearance.SYSTEM -> Color(0xFF636366)
                        Appearance.LIGHT -> Color(0xFFFF9F0A)
                        Appearance.DARK -> Color(0xFF5E5CE6)
                    },
                )
                Column(Modifier.weight(1f)) {
                    Text(appearance.label, color = zen.text, fontSize = 17.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        when (appearance) {
                            Appearance.SYSTEM -> "Comme le téléphone"
                            Appearance.LIGHT -> "Fond clair, carte claire, de jour comme de nuit"
                            Appearance.DARK -> "Fond noir, carte sombre, de jour comme de nuit"
                        },
                        color = zen.secondary,
                        fontSize = LocalRowText.current.text,
                        lineHeight = LocalRowText.current.line,
                    )
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = appearance == current,
                    enter = fadeIn(tween(Moves.FADE_IN_MS)) + scaleIn(Moves.POP.spec(), initialScale = 0.4f),
                    exit = leaving(),
                ) {
                    Text("✓", color = zen.accent, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

private val Months = listOf(
    "janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre",
)

/** At the top: Zenith, how many radars and from when, and whether the app is up to date. */
@Composable
private fun StatusCard(data: DataStatus, update: UpdateState) {
    val base = data.radarsUpdatedMs?.let { ms ->
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        "base du ${c.get(java.util.Calendar.DAY_OF_MONTH)} ${Months[c.get(java.util.Calendar.MONTH)]}, " +
            "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }
    val line = when {
        data.radarCount == 0 -> "Radars chargés au démarrage"
        base == null -> "${"%,d".format(data.radarCount).replace(',', ' ')} radars"
        else -> "${"%,d".format(data.radarCount).replace(',', ' ')} radars · $base"
    }
    val pill = when (update) {
        is UpdateState.UpToDate -> "À jour" to Green
        is UpdateState.Downloading, is UpdateState.Ready, is UpdateState.PutOff, is UpdateState.Installing,
        is UpdateState.NeedsConfirmation -> "Mise à jour" to zen.accent
        else -> null
    }
    Row(
        Modifier.padding(top = 18.dp).fillMaxWidth().glass(RoundedCornerShape(24.dp), zen.group).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(if (zen.dark) R.drawable.ic_logo_foreground else R.drawable.ic_logo_ink), contentDescription = null, modifier = Modifier.size(54.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("Zenith", color = zen.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(line, color = zen.secondary, fontSize = 14.sp, maxLines = 2)
        }
        pill?.let { (text, color) ->
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                color = color,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.background(color.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

/** The way back the iOS way: a round glass button with a chevron. */
@Composable
fun BackButton(onBack: () -> Unit) {
    Box(
        Modifier.size(42.dp).tap(shape = CircleShape, sound = UiSound.Kind.CLOSE, lift = 1.12f, onClick = onBack).glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Chevron(zen.text, Modifier.size(width = 10.dp, height = 17.dp).padding(end = 1.dp))
    }
}

/**
 * A gray heading over its group (none: just the gap, as on an iOS page), then the group, then its
 * [footer] in gray. The page arrives in one piece: its groups do not move on their own.
 */
@Composable
private fun Section(title: String?, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column {
        if (title != null) {
            Text(
                title.uppercase(),
                color = zen.dim,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
                modifier = Modifier.padding(start = 18.dp, top = 22.dp, bottom = 7.dp),
            )
        } else {
            Spacer(Modifier.height(18.dp))
        }
        Column(
            Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp), zen.group)
                .animateContentSize(Moves.GLIDE.spec()),
            content = content,
        )
        footer?.let {
            Text(it, color = zen.secondary, fontSize = LocalRowText.current.text, lineHeight = LocalRowText.current.line, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp))
        }
    }
}

/** The hairline between two rows of a group, inset like iOS. */
@Composable
private fun Divider() {
    Box(Modifier.padding(start = RowTextStart).fillMaxWidth().height(0.5.dp).background(zen.hairline))
}

/** Where a row's words start: after its coloured tile. Hairlines and actions line up there. */
private val RowTextStart = 60.dp

/** A row's coloured tile, or the room for one. */
@Composable
private fun RowIcon(icon: ImageVector?, tint: Color) {
    if (icon != null) GlyphTile(icon, tint) else Spacer(Modifier.size(30.dp))
    Spacer(Modifier.width(12.dp))
}

/** A setting: its tile, its name, what it does in a line, and the switch; the whole row toggles it. */
@Composable
private fun ToggleRow(
    title: String,
    text: String,
    on: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    tint: Color = zen.accent,
    onToggle: (Boolean) -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth()
            .tap(enabled = enabled, sound = if (on) UiSound.Kind.OFF else UiSound.Kind.ON, lift = 1f, interaction = press) { onToggle(!on) }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(icon, tint)
        Column(Modifier.weight(1f)) {
            Text(title, color = zen.text, fontSize = 17.sp)
            Spacer(Modifier.height(2.dp))
            Text(text, color = zen.secondary, fontSize = LocalRowText.current.text, lineHeight = LocalRowText.current.line)
        }
        Spacer(Modifier.width(14.dp))
        GlassSwitch(on && enabled, press)
    }
}

/** Something to try: its tile, its name, what it is, and what a touch does ([pill]). Without a button's sound: it plays its own. */
@Composable
private fun TryRow(title: String, text: String, pill: String, icon: ImageVector, tint: Color, onTry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tap(sound = null, lift = 1f, onClick = onTry).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(icon, tint)
        Column(Modifier.weight(1f)) {
            Text(title, color = zen.text, fontSize = 17.sp)
            Spacer(Modifier.height(2.dp))
            Text(text, color = zen.secondary, fontSize = LocalRowText.current.text, lineHeight = LocalRowText.current.line)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            pill,
            color = zen.accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.background(zen.accent.copy(alpha = 0.14f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** Zenith's voice, the same on every phone, to be heard outside a drive. */
@Composable
private fun VoiceRow() {
    val context = LocalContext.current
    // Its own while the page is open, or the one of the drive under way.
    var own by remember { mutableStateOf<AlertSounds?>(null) }
    DisposableEffect(Unit) {
        val ducker = AudioDucker(context)
        own = AlertSounds(context, ducker)
        onDispose {
            own?.shutdown()
            ducker.shutdown()
        }
    }
    TryRow("La voix de Zenith", "Claire, la même sur tous les téléphones, sans Internet", "Écouter", Glyphs.sound, Color(0xFF5E5CE6)) {
        (AlertSounds.drive ?: own)?.play(null, Speech.SAMPLE, urgent = true)
    }
}

/** Where the alerts go out while the phone is linked to the car by Bluetooth ([SoundRouter]). */
@Composable
private fun SoundOutputRows(chosen: SoundChoice, onChoose: (SoundChoice) -> Unit) {
    Section(
        "Sortie du son en Bluetooth",
        footer = "Un seul endroit à la fois, bip et voix ensemble. Un casque ou un intercom de moto est reconnu à son nom : l'alerte " +
            "va toujours dans tes oreilles. Sur le haut-parleur du téléphone, elle suit le volume des alarmes.",
    ) {
        SoundChoice.entries.forEachIndexed { i, choice ->
            if (i > 0) Divider()
            ChoiceRow(
                when (choice) {
                    SoundChoice.AUTO -> "Automatique"
                    SoundChoice.CAR -> "Voiture"
                    SoundChoice.PHONE -> "Téléphone"
                },
                when (choice) {
                    SoundChoice.AUTO -> "Dans la voiture quand le téléphone y joue de la musique, sinon sur le téléphone : l'alerte s'entend même si la voiture est sur la radio"
                    SoundChoice.CAR -> "Toujours dans la voiture"
                    SoundChoice.PHONE -> "Toujours sur le haut-parleur du téléphone"
                },
                chosen == choice,
                UiSound.Kind.TAP,
            ) { onChoose(choice) }
        }
    }
}

/** How much is drawn: automatic, or always the same ([Fluid]). */
@Composable
private fun FluidityRows(chosen: Fluidity.Choice, onChoose: (Fluidity.Choice) -> Unit) {
    Section(Fluidity.Choice.TITLE, footer = Fluidity.Choice.FOOTER) {
        Fluidity.Choice.entries.forEachIndexed { i, choice ->
            if (i > 0) Divider()
            ChoiceRow(choice.label, choice.explained(Fluid.level, Fluid.strain), chosen == choice, UiSound.Kind.TAP) { onChoose(choice) }
        }
    }
}

/** Under a setting whose effect the level of [Fluid] leaves out, or draws without moving. */
private const val LEFT_OUT = Fluidity.Choice.LEFT_OUT
private const val VIDEO_STILL = Fluidity.Choice.VIDEO_STILL
private const val WEATHER_STILL = Fluidity.Choice.WEATHER_STILL

/** « Relevé de fluidité »: what is drawn, why, and what the last drive cost ([Fluid.report]); shared only from here. */
@Composable
private fun ReportRows(onShare: (List<FluidReport.Line>) -> Unit) {
    val context = LocalContext.current
    var lines by remember { mutableStateOf<List<FluidReport.Line>>(emptyList()) }
    // Read again when the level or the last drive changes under the page.
    val running by DriveState.running.collectAsState()
    LaunchedEffect(Fluid.level, Fluid.strain, running) { lines = Fluid.report(context) }
    Section(null, footer = FluidReport.FOOTER) {
        lines.forEachIndexed { i, line ->
            if (i > 0) Divider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 11.dp)) {
                RowIcon(null, zen.accent)
                Column(Modifier.weight(1f)) {
                    Text(line.title, color = zen.text, fontSize = 17.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(line.value, color = zen.secondary, fontSize = LocalRowText.current.text, lineHeight = LocalRowText.current.line)
                }
            }
        }
    }
    if (lines.isNotEmpty()) {
        Section(null) { ActionRow(FluidReport.SHARE, sound = UiSound.Kind.OPEN) { onShare(lines) } }
    }
}

/** One of several choices, a check at the chosen one; [sound] null: the choice plays its own. */
@Composable
private fun ChoiceRow(title: String, text: String, chosen: Boolean, sound: UiSound.Kind?, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tap(sound = sound, lift = 1f, onClick = onChoose).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(null, zen.accent)
        Column(Modifier.weight(1f)) {
            Text(title, color = zen.text, fontSize = 17.sp)
            Spacer(Modifier.height(2.dp))
            Text(text, color = zen.secondary, fontSize = LocalRowText.current.text, lineHeight = LocalRowText.current.line)
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = chosen,
            enter = fadeIn(tween(Moves.FADE_IN_MS)) + scaleIn(Moves.POP.spec(), initialScale = 0.4f),
            exit = leaving(),
        ) {
            Text("✓", color = zen.accent, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

/** A row that only says something; [done] puts a green check next to its name. */
@Composable
private fun InfoRow(title: String, text: String, done: Boolean = false, icon: ImageVector? = null, tint: Color = zen.accent) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        RowIcon(icon, tint)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = zen.text, fontSize = 17.sp, modifier = Modifier.weight(1f, fill = false))
                if (done) {
                    Spacer(Modifier.width(8.dp))
                    Text("✓", color = Green, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(text, color = zen.secondary, fontSize = LocalRowText.current.text, lineHeight = LocalRowText.current.line)
        }
    }
}

/** An action, the iOS way: colored words across the row. */
@Composable
private fun ActionRow(label: String, color: Color = zen.accent, sound: UiSound.Kind = UiSound.Kind.TAP, onClick: () -> Unit) {
    Text(
        label,
        color = color,
        fontSize = 17.sp,
        modifier = Modifier.fillMaxWidth().tap(sound = sound, lift = 1f, onClick = onClick).padding(start = RowTextStart, end = 18.dp, top = 13.dp, bottom = 13.dp),
    )
}

/**
 * The cars whose Bluetooth starts Zenith: one row each, removable, and a row to add another.
 * Any of them connecting starts the drive; its disconnection ends it.
 */
@Composable
private fun CarRows(cars: List<Car>, onAdd: () -> Unit, onRemove: (Car) -> Unit) {
    InfoRow(
        "Démarrage en voiture",
        when {
            !CarLink.supported -> "Nécessite Android 13 ou plus récent"
            cars.isEmpty() -> "Zenith démarre quand le Bluetooth de ta voiture se connecte"
            cars.size == 1 -> "Démarre et s'arrête avec « ${cars[0].name} »"
            else -> "Démarre et s'arrête avec tes ${cars.size} voitures"
        },
        icon = Glyphs.link,
        tint = Color(0xFF64D2FF),
    )
    if (!CarLink.supported) return
    for (car in cars) {
        key(car.associationId) { CarRow(car, onRemove) }
    }
    Divider()
    ActionRow(if (cars.isEmpty()) "Choisir la voiture" else "Ajouter une voiture", sound = UiSound.Kind.OPEN, onClick = onAdd)
}

/** A paired car, popping in when just added. */
@Composable
private fun CarRow(car: Car, onRemove: (Car) -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = shown,
        enter = arriving() + expandVertically(Moves.GLIDE.spec()),
    ) {
        Column {
            Divider()
            Row(Modifier.fillMaxWidth().padding(start = RowTextStart, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(Green, CircleShape))
                Spacer(Modifier.width(12.dp))
                Text(car.name, color = zen.text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    "Retirer",
                    color = Destructive,
                    fontSize = 17.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.tap(shape = RoundedCornerShape(12.dp), sound = UiSound.Kind.CLOSE) { onRemove(car) }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/**
 * The Spotify account, read through its Web API: the music card for a Spotify user without the
 * notification access. Spotify's own session wins when the access is there.
 */
@Composable
private fun SpotifyRows(account: SpotifyAccount, mediaAllowed: Boolean, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    InfoRow(
        "Compte Spotify",
        when {
            !account.configured -> "Identifiant Spotify absent de cette version"
            account.connected -> "Connecté : ${account.userName ?: "ton compte"}" + when {
                account.premium == false -> " · sans Premium, commandes grisées"
                mediaAllowed -> " · l'appli Spotify passe d'abord"
                else -> ""
            }
            else -> "Pour voir ta musique Spotify sans l'accès ci-dessus"
        },
        done = account.connected,
        icon = Glyphs.music,
        tint = Color(0xFF30D158),
    )
    if (!account.configured) return
    Divider()
    if (account.connected) {
        ActionRow("Se déconnecter", color = Destructive, sound = UiSound.Kind.CLOSE, onClick = onDisconnect)
    } else {
        ActionRow("Se connecter à Spotify", sound = UiSound.Kind.OPEN, onClick = onConnect)
    }
}

/** Automatic start by activity recognition, with the permission still missing if any. */
@Composable
private fun MotionRows(
    settings: SettingsState,
    permissions: Permissions?,
    onChange: ((SettingsState) -> SettingsState) -> Unit,
    onPermission: () -> Unit,
) {
    val available = permissions?.motionAvailable == true
    val missing = when {
        !available || !settings.motionStart -> null
        permissions?.activity != true -> "Autoriser l'activité physique"
        permissions?.backgroundLocation != true -> "Autoriser la position « Toujours »"
        else -> null
    }
    ToggleRow(
        "Démarrage en roulant",
        when {
            !available -> "Nécessite les services Google Play"
            missing != null -> "Il manque une autorisation"
            settings.motionStart -> "Zenith sent que tu es en voiture, même fermé, presque sans batterie"
            else -> "Désactivé : seulement avec le Bluetooth de ta voiture"
        },
        settings.motionStart,
        enabled = available,
        icon = Glyphs.car,
        tint = Color(0xFF34C759),
    ) { on -> onChange { it.copy(motionStart = on) } }
    if (missing != null) {
        Divider()
        ActionRow(missing, sound = UiSound.Kind.OPEN, onClick = onPermission)
    }
}

/**
 * The driving-test practice's page: what it does and the button to start it, the strength of the
 * vibrations with a try of each (the whole point: feel them, and hear whether they can be heard),
 * then what is silenced on the phone.
 */
@Composable
private fun PracticeRows(
    settings: SettingsState,
    canVibrate: Boolean,
    silenceAccess: Boolean,
    onStart: () -> Unit,
    onDemo: () -> Unit,
    onSilenceAccess: () -> Unit,
    onTest: (Buzz, BuzzStrength) -> Unit,
    onStrength: (BuzzStrength) -> Unit,
) {
    Section(
        null,
        footer = "Fait pour les leçons et la conduite accompagnée. Zenith ne dit jamais qui a la priorité : il prévient seulement " +
            "de ce qui arrive, à toi de regarder. Vitesse : les limites d'un élève conducteur (110 sur autoroute, 100 sur voie " +
            "rapide, 80 sur route), et trois vibrations dès 3 km/h de trop.\n\n" +
            "Le trajet simulé rejoue en moins de quatre minutes une route de démo, avec ses vibrations, sans toucher au son du téléphone.",
    ) {
        InfoRow(
            "Entraînement au permis",
            if (canVibrate) {
                "La carte seule, tout le son coupé, le téléphone en poche. Il vibre doucement quelques secondes avant chaque " +
                    "carrefour, stop, feu, rond-point, priorité à droite, danger ou radar."
            } else {
                "Cet appareil ne vibre pas : seule la carte dira ce qui arrive."
            },
            icon = Glyphs.learner,
            tint = Color(0xFF30B0C7),
        )
        Divider()
        ActionRow("Commencer l'entraînement", sound = UiSound.Kind.OPEN, onClick = onStart)
        Divider()
        ActionRow("Essayer sur un trajet simulé", sound = UiSound.Kind.OPEN, onClick = onDemo)
    }
    if (canVibrate) {
        // The strength and the tries play the vibration itself and no sound: a tap's sound would
        // hide whether the vibration can be heard, which is what the driver checks here.
        Section("Force des vibrations", footer = "Touche une force pour la sentir, puis essaie chaque vibration, le téléphone dans ta poche.") {
            BuzzStrength.entries.forEachIndexed { i, strength ->
                if (i > 0) Divider()
                ChoiceRow(
                    strength.label,
                    when (strength) {
                        BuzzStrength.LIGHT -> "À peine sentie, presque sans bruit"
                        BuzzStrength.MEDIUM -> "Bien sentie dans une poche de pantalon"
                        BuzzStrength.STRONG -> "Pour une poche épaisse ou un manteau, un peu audible"
                    },
                    strength == settings.buzzStrength,
                    sound = null,
                ) {
                    onStrength(strength)
                    onTest(Buzz.INFO, strength)
                }
            }
        }
        Section("Essayer les vibrations") {
            Buzz.entries.forEachIndexed { i, buzz ->
                if (i > 0) Divider()
                TryRow(
                    buzz.title,
                    buzz.meaning,
                    "Essayer",
                    Glyphs.vibrate,
                    if (buzz == Buzz.SPEED) Destructive else if (buzz == Buzz.PRIORITY) Color(0xFFFF9F0A) else Color(0xFF0A84FF),
                ) { onTest(buzz, settings.buzzStrength) }
            }
        }
    }
    Section(
        "Son du téléphone",
        footer = "Tout revient comme avant à l'arrêt de l'entraînement. Le réveil n'est jamais touché.",
    ) {
        InfoRow("Musique, vidéos et Zenith", "Volume à zéro pendant l'entraînement", done = true, icon = Glyphs.volume, tint = Color(0xFFFF9F0A))
        Divider()
        InfoRow(
            "Appels et notifications",
            if (silenceAccess) {
                "« Ne pas déranger » pendant l'entraînement : plus rien ne sonne ni ne vibre, à part le réveil et Zenith"
            } else {
                "Seulement en vibreur : leurs vibrations se mélangeraient à celles de Zenith. Autorise « Ne pas déranger » pour tout couper"
            },
            done = silenceAccess,
            icon = Glyphs.moon,
            tint = Color(0xFF5E5CE6),
        )
        if (!silenceAccess) {
            Divider()
            ActionRow("Autoriser « Ne pas déranger »", sound = UiSound.Kind.OPEN, onClick = onSilenceAccess)
        }
    }
}
