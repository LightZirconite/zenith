# iPhone : ce qui est propre à iOS

Fiche pour les agents : l'appli iPhone (`ios/`, `core-ios/`), ce qu'iOS interdit ou fait autrement, et les pièges déjà rencontrés. Les règles valables pour toute tâche sont dans `AGENTS.md`.

La règle commune d'une fonction (alertes, musique, écran…) est dans la fiche de son sujet ; ici, seulement la façon dont l'iPhone la réalise.

## À ne pas casser

- Le son du décollage et du retour vient de `core/FlightAudio` via `Bridge.flightAudio`, comme sur Android et le Web. Swift commande les pistes et leur synchronisation.

- **Même appli, autres moyens.** Chaque fichier Swift dit en tête de quel fichier Android il est le portage : mêmes noms, minutages, couleurs, sons et textes. Une modification se fait sur les deux applis dans le même push.
- **Aucune règle réécrite en Swift.** Règles d'écran (`Cockpit`), moteur d'alertes, textes dits, démo, météo, GPX, choix du lecteur et Canvas viennent du cœur Kotlin par `Bridge`.
- **Aucune exception Kotlin ne remonte dans Swift** : elle tue l'appli. Tout appel qui peut lever passe par `Bridge`, qui l'attrape.
- **Pas de Mac, pas de compte Apple payant.** Le runner macOS de la CI est la seule compilation Swift ; l'IPA n'est pas signée, BariStore la signe sur le téléphone. Ni App Store, ni TestFlight, ni push Apple.
- **Jamais de `.xcodeproj` ni d'`Info.plist` dans git** : XcodeGen les fabrique sur le runner depuis `ios/project.yml`.
- **Jamais de `UIUserInterfaceStyle` fixe dans `project.yml`** : il fige toute l'appli en sombre et casse le thème « Automatique ».
- **Jamais une tuile de routes lue entière en mémoire** : toujours en flux (`GzipSource`). Sinon iOS tue l'appli derrière Waze.
- **Une seule session audio** (`AudioFocus`), jamais rendue tant qu'un son de Zenith joue. Pas d'option `.interruptSpokenAudioAndMixWithOthers`.
- **Toutes les autorisations sont obligatoires, sauf Apple Music (« conseillé »).** La position « Lorsque l'app est active » n'est pas acceptée.
- **Le verre est celui d'iOS** (`glassEffect`), les interrupteurs sont ceux d'iOS (`Toggle`). Ne pas remettre de couche presque opaque ni de `GlassSwitch`.
- **Pas d'avertissement « attends avant de mettre à jour »** : une mise à jour ne prend pas d'App ID, ce serait faux.
- **Une clé non documentée n'est posée que si l'objet y répond** (`controlsStyle`) : une clé inconnue ferait planter.

## Ce qu'iOS interdit ou fait autrement

À tenir identique au tableau de `docs/android-iphone.md` : toute nouvelle différence y entre dans le même push.

| Sujet | Android | iPhone |
|---|---|---|
| Petite fenêtre au-dessus de Waze | fenêtre libre, carte complète | image dans l'image vidéo, carte des routes proches dessinée par Zenith |
| Écran verrouillé | notification (vitesse, « Arrêter », « Ignorer » pendant une alerte) | Activité en direct et Dynamic Island, avec les mêmes boutons |
| « Ignorer » dans la petite fenêtre | dans son menu (un appui dessus) | impossible : iOS n'y met aucun bouton à nous ; c'est l'Activité en direct qui le porte |
| Musique lue | tous les lecteurs (accès aux notifications), sinon compte Spotify | Spotify (compte connecté) et Apple Music seulement |
| Commandes de Spotify | toujours avec l'accès aux notifications | seulement avec Spotify Premium |
| Démarrage à la voiture | Bluetooth, par l'écran compagnon d'Android ; s'arrête à la déconnexion | automatisation de l'app Raccourcis, qui démarre sauf pendant une pause ; s'arrête seule une fois garé |
| « Seulement avec ma voiture » | oui | sans objet : iOS ne dit pas quelle voiture |
| Démarrage à l'allumage (autoradio) | oui | sans objet : iOS ne lance aucune appli au démarrage |
| Mises à jour | la fenêtre installe seule au bout de 10 s ; sans confirmation dès Android 12 | la même fenêtre, sans compte à rebours (BariStore est une autre appli : elle ne s'ouvre que d'un appui), puis une confirmation dans BariStore ; la notification à l'arrivée ouvre BariStore |
| Play Protect | la fenêtre dit s'il est activé et l'ouvre d'un appui | sans objet |
| Samsung (blocage, veille) | fenêtre et réglage | sans objet |
| Téléphone gardé éveillé (`WAKE_LOCK`) | oui | sans objet : la position en arrière-plan garde l'appli en marche |
| Position du réseau quand le GPS se tait | écoutée à part | iOS mêle Wi-Fi et antennes à ses positions : Zenith les écarte (`GpsLoss.rough`) |
| Conduite coupée par le système | le service est relancé seul, sinon une notification le dit | une notification le dit au bout de 3 min ; reprise toute seule au prochain mouvement (500 m) |
| Sauvegarde | aucune, ni nuage ni nouveau téléphone | trajets et données hors d'iCloud ; les réglages n'en sont pas exclus |
| Nombre de satellites | donné par Android | absent : compté par paliers de précision |
| Sortie des alertes en Bluetooth | `SoundRouter` : la voiture ou le haut-parleur, réglage pour forcer | celle d'iOS, sans réglage : une appli qui ne fait que jouer du son ne peut pas choisir le haut-parleur |
| Volume monté en conduite | API du volume | glissière d'un `MPVolumeView` hors écran |
| Batterie à l'écran | pourcentage et pile | pile seule |
| Vieil appareil (`Fluid`) | niveau d'après la version, la mémoire et la note de Google ; allégée, carte dessinée avec moins de pixels | niveau d'après le modèle ; la carte garde sa netteté |
| GPS, écran éteint | une position par seconde | réglé par iOS |
| Petite fenêtre, pour laisser le téléphone à Waze | carte à 15 images/s | Canvas à 24 images/s, 12 quand l'iPhone chauffe ou économise sa batterie |
| Fluidité mesurée (`FrameWatch`) | images de l'écran et de la carte | retard de l'horloge de la carte |
| Verre liquide | imité | celui d'iOS, interrupteurs d'iOS 27 |
| Nouveautés après mise à jour | texte de la release GitHub | champ `history` de `baristore.json` |
| Autorisation musique | obligatoire (accès ou compte Spotify) | Apple Music conseillé, aucun compte Spotify exigé |
| Icônes de Waze et de Google Maps | données par le téléphone | demandées une fois à l'App Store, gardées 30 jours |
| Entraînement au permis : appels et notifications | « Ne pas déranger » (alarmes seulement) si l'accès est donné, sinon vibreur | aucune appli ne peut toucher la sonnerie ni un Focus : la page demande de les activer à la main |
| Entraînement au permis : vibrations en poche | écran éteint comme d'habitude, force choisie | Zenith gardé devant, écran éteint par le capteur de proximité (force choisie) ; écran verrouillé, vibration système seule |

## Découpage du code

- `core-ios/` : les sources de `core/src/main` compilées par Kotlin/Native en `ZenithCore.xcframework`. `Bridge.kt` et `Views.kt` sont l'entrée de Swift ; `GzipSource.kt` lit les tuiles en flux (zlib).
- `ios/project.yml` : le projet (XcodeGen). `ios/Zenith/` l'appli, `ios/ZenithWidget/` l'extension `ZenithLiveActivity`, `ios/Shared/` ce qui est commun aux deux (`DriveActivity`, `DriveIntents`).
- Même découpage qu'Android : `DriveEngine` = `DriveService`, `DriveModel` = `DriveState`, `SettingsStore` = `UserSettings`, `MusicCenter` = `NowPlaying`, `AudioFocus` = `AudioDucker`, et les mêmes noms pour `AlertSounds`, `SoundFiles`, `UiSound`, `WarpSound`, `DriveData`, `Updater`, `WhatsNew`, `CrashGuard`, `MotionStarter`, `TripRecorder`, `SkyWatch`.
- Les mêmes clés de réglages qu'Android (`flight_fx`, `alerts_pause`, `say_gps`, `auto_start`, `appearance`, `auto_start_invite`…) : un changement de valeur par défaut passe par une nouvelle clé sur les deux applis.

## Pont Kotlin → Swift

- Swift ne voit que des classes simples (`CoreSnapshot`, `CoreRadar`, `CoreEvent`…), converties en types Swift dans `ios/Zenith/Core/CoreTypes.swift`. Les écrans lisent ces types ; n'importent `ZenithCore` que les fichiers qui appellent `Bridge`.
- Entraînement au permis : `Bridge.setPractice`, `buzzStarts` / `buzzPulseMs` / `buzzIntensity` (motif d'une vibration), `buzzStrengths` / `buzzTitles` / `buzzMeanings` (textes de la page) ; `CoreSnapshot.practice*` (voir `entrainement.md`).
- Un nombre absent vaut `-1`.
- Les annonces arrivent déjà décidées : `Bridge.setAnnounce` reçoit les réglages, `CoreEvent.cue` / `text` / `urgent` disent le son, la phrase et l'urgence. La démo suit aussi les réglages d'annonces et le profil.
- Fluidité et économie : `Bridge.fluid…`, `strain…`, `rest…` (écran au repos), `sight…` et `simple…` (carte simple), `still…` (image fixe), `meter…` ; règles dans `fluidite.md`.
- Autres entrées utiles : `Bridge.roadsNear` (routes à 600 m pour la petite fenêtre), `Bridge.gpsVoice` (« GPS perdu » dit), `Bridge.autoStartAllowed` (pause du démarrage automatique après « Arrêter »).
- Non fait : attraper dans le rapport de plantage une exception Kotlin non prévue (tous les appels qui peuvent lever passent déjà par `Bridge`).

## Projet Xcode et CI (`ios.yml`)

- Swift 5 (`SWIFT_VERSION` 5.0, concurrence `minimal`), iOS 26 minimum (verre liquide natif), iPhone et iPad. L'appli se lie à `libz` et `libc++` (`OTHER_LDFLAGS`). Modes de fond : `location` et `audio` seulement (`fetch` retiré, inutilisé).
- Runner `xcode-27` (Xcode 27, SDK d'iOS 27) : les commandes d'iOS prennent l'aspect d'iOS 27, le minimum reste iOS 26. Avec Xcode 26, elles gardaient l'aspect d'iOS 26.
- Étapes : tests du cœur, framework Kotlin/Native, XcodeGen, compilation sans signature (`CODE_SIGNING_ALLOWED=NO`), IPA. Les erreurs de compilation sont regroupées dans l'étape « Build errors ».
- Déclenché par un push ou une pull request qui touche `ios/`, `core/src/main`, `core-ios/`, Gradle ou `scripts/baristore_source.py`, ou à la main. Sur une branche ou une PR : l'IPA est un artefact (`zenith-ipa`). Sur `main` : release `ios` (prerelease, jamais latest) avec `zenith-N.ipa` et `baristore.json`.
- La source précédente doit se relire avant d'être réécrite, sinon le job échoue (une source illisible faisait supprimer les anciennes IPA).
- L'identifiant Spotify vient de la variable de dépôt `SPOTIFY_CLIENT_ID`, mise dans `Info.plist` (`SpotifyClientID`) par la CI. Une PR venue d'un fork ne l'a pas : c'est normal.
- **Vérifier sans Mac** : le cœur se compile pour iOS depuis Linux (`./gradlew -Pzenith.ios=true :core-ios:compileKotlinIosArm64 --no-configuration-cache`). Le Swift ne se compile que sur le runner : pousser la branche, lire « Build errors ».

## BariStore, quotas et mises à jour

- Installation par [BariStore](https://github.com/barismd/BariStore) (il tourne dans a-Shell, sans ordinateur dès iOS 27) avec un identifiant Apple gratuit, source `https://github.com/LightZirconite/zenith/releases/download/ios/baristore.json` (format AltStore). Version `0.1.N` comparée par BariStore, `buildVersion` = N comparé par l'appli.
- **L'adresse de la source est dans chaque version installée** : renommer `baristore.json` les couperait des mises à jour. Les boutons de l'appli n'ouvrent que BariStore.
- **Quota du compte gratuit** : 10 App ID par 7 jours, 3 applis à la fois (BariStore ne compte pas). Par défaut (« Use main profile »), Zenith et son extension prennent un seul App ID, réutilisé à chaque mise à jour (doc de BariStore, `docs/how-it-works.md`).
- **Garder l'extension** : sans elle, pas d'Activité en direct, tout le reste marche. `LiveActivityManager.installed` (présence de `ZenithLiveActivity.appex` dans l'appli, hors LiveContainer) le détecte : rien n'est alors demandé à iOS, et `RadarNotices` prend le relais (le radar annoncé en notification silencieuse avec « Ignorer », une fois par radar, Zenith en fond ; règle dans `core/RadarNotice`, même interrupteur `live_activity`).
- **Mises à jour** (`Updater.swift`) : la source est vérifiée à chaque retour devant puis toutes les 2 min ; « Installer » ouvre `ashell://baristore%20open%20sourceapp%20<source>%20<identifiant>` (doc de BariStore, « Links ») : la page de Zenith dans BariStore, source ajoutée au besoin. Pas le lien `ipa`, qui passe à côté de la source. `ashell://` ouvre a-Shell ou a-Shell mini. iOS interdit l'installation silencieuse : il reste une confirmation dans BariStore. La fenêtre « Mise à jour prête » (`UpdateWindow`) suit les mêmes règles que sur Android (`core/UpdateReminder`, voir `docs/agents/conduite.md`) ; envoyée à BariStore, elle ne revient pas avant 10 min ; si a-Shell ne s'ouvre pas, elle le dit (a-Shell présent sans BariStore : iOS dit « ouvert », l'appli ne peut pas le savoir). Ni bannière ni installation pendant une conduite. Une vérification automatique garde la version déjà trouvée (`check(quiet:)`), sinon fenêtre et bannière clignoteraient toutes les 2 min. Rappel sur la route (`DriveEngine.remindUpdate`), notification à l'arrivée (`Updater.postNotice`) et retard de 2 semaines : comme sur Android ; en retard, « Plus tard » ne revient que si a-Shell ne s'ouvre pas.
- **SideStore et AltStore** : ni aide ni doc (décision de l'auteur : une seule communauté, autour de BariStore).
- **Signature** : 7 jours avec un identifiant gratuit. « Refresh all » de BariStore la renouvelle, chaque jour tout seul avec une automatisation Raccourcis (`docs/baristore.md`).
- **Nouveautés** (`WhatsNew.swift`) : les textes viennent de `history` dans `baristore.json` (100 builds au plus, ajouté par `scripts/baristore_source.py` ; BariStore l'ignore et ne liste que 5 versions), écrits par la CI (`scripts/release_notes.py`) à partir des titres de commits depuis le champ `commit` du premier build de la source. `Updater.notes` réunit ceux d'après le build qu'on avait. Même fenêtre et mêmes clés que sur Android.

## Dans LiveContainer

Décision de l'auteur : Zenith y marche le plus possible, ne bloque jamais, dit ce qui est perdu et que BariStore donne tout. Guide des conducteurs : `docs/livecontainer.md`. Ce qui suit vient du code et des tickets de LiveContainer, rien n'a été essayé sur un téléphone.

- **Reconnu** par `LiveContainer.inside` (variable `LC_HOME_PATH`, sinon appli hors du dossier des applis d'iOS). C'est le seul test : ne pas en ajouter d'autre.
- **Autorisations** : celles de LiveContainer, communes à toutes ses applis. Seule la position exacte est exigée (`Permissions.locationEnough` ; LiveContainer a `NSLocationDefaultAccuracyReduced`, donc approximative par défaut). « Toujours », notifications, mouvements et musique ont « Plus tard » et ne font jamais revenir l'accueil. Une page de l'accueil dit une fois ce qui manque (clé `container_told`).
- **Démarrage à la voiture** : ni actions Raccourcis ni réveil par iOS. Zenith fabrique le lien `livecontainer://livecontainer-launch?bundle-name=…&container-folder-name=…&open-url=<base64>` (`core/ContainerLink`), copié dans Réglages › En voiture › Démarrer avec ta voiture et ouvert par une automatisation ; LiveContainer rend alors `zenith://voiture` à Zenith (`onOpenURL`, `DriveEngine.startFromCarLink`). Ce lien est ignoré hors de LiveContainer : rien d'extérieur ne démarre une conduite dans un Zenith installé. Cette conduite s'arrête seule une fois garé (personne ne dit que la voiture s'est déconnectée).
- **Schéma** : `lcAppUrlScheme`, que LiveContainer ajoute à `UserDefaults` (un deuxième LiveContainer a le sien), sinon `livecontainer`.
- **Mises à jour** : le bouton ouvre l'écran de LiveContainer (`bundle-name=ui`). Aucun lien ne peut y ajouter une source ni installer depuis une appli ouverte.
- **Waze et Maps** : `canOpenURL` répond toujours non ; les deux sont proposés, celui qui refuse de s'ouvrir disparaît jusqu'au prochain lancement (`NavAppsGone`).
- **Spotify** : `ASWebAuthenticationSession`, la voie conseillée par LiveContainer. Si le trousseau refuse, les jetons vont dans un fichier de Zenith (`TokenVault`), que les autres applis de LiveContainer peuvent lire : le guide le dit.
- **Notifications** : elles demandent le réglage « Fix Local Notification » de LiveContainer. Zenith fermé, en toucher une ouvre LiveContainer.

## Autorisations et premier lancement

- Obligatoires (hors LiveContainer, voir plus haut) : position exacte puis « Toujours », notifications, mouvements et forme. Apple Music est « conseillé » : sa page a « Plus tard » et, seule à manquer, ne fait jamais revenir l'écran (`WelcomeView`, `Permissions.missing`).
- La position « Lorsque l'app est active » ne suffit pas, même démarrage automatique coupé (refus de l'auteur).
- **Localisation du téléphone coupée** : l'étape « Position » ne compte comme faite qu'avec l'autorisation **et** le service de localisation allumé (`CLLocationManager.locationServicesEnabled`, lu hors du fil principal ; iOS dit l'appli « refusée » quand le service est coupé). Coupé, l'écran d'autorisations revient et explique quoi faire.
- **Jamais aperçu avant l'accueil** : iOS donne les notifications et le service de localisation un peu après l'ouverture ; tant qu'il n'a pas répondu (`Permissions.known`), rien n'est dit manquant à qui a déjà passé l'écran. C'était la cause de l'éclair de la page d'autorisations.
- Démarrage automatique désactivé : l'autorisation de mouvements n'est plus demandée (`SettingsStore.motionWanted`).
- **Invitation Spotify** : à l'accueil, une carte de verre propose « Se connecter » / « Pas de Spotify » tant que le compte n'est pas connecté et que l'invitation n'a pas été refusée (clé `spotify_declined`). Jamais obligatoire.
- **Invitation unique « Démarrage automatique »** : `AutoStartInviteWindow` dans `RootView`, `SettingsStore.autoStartInvite` (clé `auto_start_invite`), mêmes règles qu'Android (voir `docs/agents/conduite.md`).

## Conduite

- En portrait comme en paysage, « Suspendre » retire aussitôt la petite fenêtre, les notifications, l’Activité en direct et le son. Zenith demande à iOS de fermer la fenêtre (`requestSceneSessionDestruction`). Si le système la garde, seul « Reprendre » reste visible. Aucun raccourci ni mouvement ne relance la conduite pendant la pause.

- **Position** : `kCLLocationAccuracyBestForNavigation`, en arrière-plan avec « Toujours ». Une position mémorisée par iOS de plus de 10 s n'est pas un point de la conduite (sinon « Position verrouillée » trop tôt).
- **Satellites** : iOS ne donne pas leur nombre ; le décollage en compte un par palier de précision atteint (150, 65, 25, 10 m) (`DriveEngine.satellites`).
- **GPS perdu** : mêmes délais que le cœur. Une position venue du Wi-Fi ou des antennes (`Bridge.roughPosition`) n'est jamais donnée au moteur ni prise pour un signal : elle charge les routes au départ et dit « pas perdu » à l'arrêt, rien d'autre. La voix passe par `DriveEngine.watchSignal` et `Bridge.gpsVoice`.
- **Boussole du point bleu** : `startUpdatingHeading`, `trueHeading`, seulement pendant que le point est affiché sur un écran visible, jamais dans la petite fenêtre.
- **Carte fluide** : redessinée par un `CADisplayLink` (glissement entre deux points, règles dans `core/Glide`) ; la carte simple par une `TimelineView`, sur un `Canvas` SwiftUI. Seules les images consécutives avec déplacement comptent pour `MapRelief`. En Essentiel, rafraîchir la sélection même à l’arrêt et filtrer aussi les rues lointaines dans la petite fenêtre.
- **Toucher qui rallume l'écran au repos** (`TouchWatch`) : un geste posé sur la fenêtre, qui voit chaque doigt et ne prend rien aux boutons.
- **Pluie** : 15 s au plus par relevé météo.
- **GPX** : le fichier est créé au premier point (jamais de trajet vide).
- **Conduite reprise quand iOS tue l'appli en route** : clés `drive_origin` et `drive_alive` ; reprise dans les 15 min avec la même origine, jamais traitée comme une conduite à confirmer (`DriveEngine.resumeCut`), même « Démarrage automatique » coupé. Elle a lieu au réveil par un changement de position (`MotionStarter` les suit pendant toute vraie conduite, avec « Toujours »), au retour dans Zenith, ou en touchant la notification. Pas dans les 2 min qui suivent un plantage.
- **« Zenith s'est arrêté, plus d'alertes »** : notification programmée 3 min plus loin et repoussée chaque minute tant que la conduite vit ; iOS l'affiche donc seul quand plus personne ne la repousse. Retirée par « Arrêter ».
- **Appli balayée pendant une conduite** : la conduite se termine proprement, l'Activité en direct quitte l'écran verrouillé.

### Démarrage automatique (`MotionStarter`)

- Position « Toujours » + changements significatifs de position (iOS réveille Zenith tous les 500 m environ, 5 min au plus tôt, appli fermée) + coprocesseur de mouvement (`CMMotionActivityManager`) : voiture → conduite ; marche, course ou vélo sûrs → fin de trajet.
- **Deux lieux éloignés en peu de temps suffisent aussi** (`core/RideWatch`, comme la barrière d'Android) : le coprocesseur ne dit rien d'utile d'un téléphone dans la main d'un passager. Le dernier lieu est gardé d'un réveil à l'autre (`ride_seen`). « Mouvements et forme » refusé, ce signal reste seul.
- La conduite ainsi démarrée reste **cachée** jusqu'à la confirmation par le GPS (`core/DriveConfirm`, voir `docs/agents/conduite.md`) : ni notification, ni son, ni Activité en direct. Confirmée, la notification « Zenith est en route » le dit. Jamais confirmée : elle s'arrête sans trace.
- **Seulement à la montée en voiture** (clé `motion_quiet_since`) : iOS redit « en voiture » à chaque changement. Après « Arrêter » ou une conduite jamais confirmée, rien ne redémarre tant que le téléphone n'a pas été vu hors du véhicule (arrêté ou à pied), 12 h au plus ; 45 min au même endroit lèvent aussi l'attente, et, après une conduite jamais confirmée, s'éloigner de 400 m (`ride_false_start` : il roulait vraiment). Toute autre fin (garé, à pied, raccourci) est une fin de trajet : le prochain départ n'attend rien.
- **Fin de trajet lue au réveil** : appli endormie, iOS ne donne aucune activité. Chaque réveil (changement de position) relit l'historique du coprocesseur depuis la pause : marche, course ou vélo sûrs = trajet fini, la pause se lève.
- La pause après « Arrêter » d'une conduite démarrée seule suit `core/AutoStartPause` par `Bridge.autoStartAllowed`. La sortie du véhicule suit `core/VehicleExit`.

### Démarrer avec la voiture (Raccourcis)

- iOS ne donne aux applis ni la connexion Bluetooth ni CarPlay : une automatisation de l'app Raccourcis lance une action de Zenith (`ios/Shared/DriveIntents.swift`, App Intents).
- **Une seule action pour démarrer, une pour arrêter**, les mêmes pour la voiture et pour Siri. `StartDriveIntent` « Démarrer la conduite » démarre **toujours** (`startFromShortcut`) : ni le réglage « Démarrage automatique », ni une pause, ni la vitesse ne la retiennent, un raccourci est un ordre. Si iOS refuse, une notification dit pourquoi. `StopDriveIntent` « Arrêter la conduite » finit le trajet sans pause de 12 h. Ne pas revenir à « Voiture connectée » à côté de « Démarrer » : l'auteur ne savait pas laquelle choisir.
- `CarConnectedIntent` et `CarDisconnectedIntent` restent, cachées et dépréciées (`DeprecatedAppIntent`), pour les automatisations déjà faites.
- La conduite (origine `.car`) s'arrête seule une fois garé, contrairement à Android : l'action à la déconnexion est facultative, iOS ne dirait rien.
- Ce sont des `LiveActivityIntent` : iOS les exécute dans l'appli et elles peuvent lancer l'Activité en direct même en fond. Le bouton « Arrêter » de l'Activité en direct a la sienne, cachée (`EndDriveIntent`) : elle vaut « Arrêter » à l'écran, avec sa pause.
- La marche à suivre est une page des réglages (En voiture › Démarrer avec ta voiture), en quatre étapes numérotées ; dans LiveContainer, elle donne le lien à copier.

## Données sur l'iPhone (`DriveData.swift`)

- **Tuiles lues en flux** : `core-ios/GzipSource` (zlib) alimente la même lecture qu'Android (`core/Utf8Blocks`, testé). Avant, la tuile était gonflée entière puis copiée en texte Swift puis Kotlin : environ 150 Mo pour Paris.
- Seules les tuiles à moins de 12 km restent chargées (`keepM`), comme sur Android.
- Mêmes règles qu'Android pour les tuiles : la copie du téléphone d'abord, le renouvellement ensuite, sur sa propre file (`renewing`) pour ne retenir ni les tuiles ni les radars.
- Dossiers `data` et trajets hors de la sauvegarde iCloud (`URL.leaveOutOfBackup`) ; les jetons Spotify sont dans le trousseau, sur ce téléphone seulement.
- **Téléchargements** : les listes de radars ont leur propre file (les tuiles n'attendent pas derrière `radars.json`). Pas de limite courte pour un téléchargement entier : 15 s sans un octet, 15 min en tout (la tuile de Paris, 9,5 Mo, recommençait sans fin sur un réseau faible avec 120 s).
- Copie prête à lire des tuiles (`TilePack`), routes en avance, liste des radars compressée : comme sur Android (`conduite.md`) ; `core-ios/WholeFile.kt` lit et écrit la copie sans passer par Swift.
- Les routes proches pour la petite fenêtre (`DriveModel.nearbyRoads`) ne sont calculées que quand elle peut s'afficher.

## Son (`AudioFocus`)

- **Une seule session audio par appli.** Baisse : `.playback` + `.duckOthers`. Pause : session non mixable (Spotify et Musique s'interrompent). Retour : désactivation avec `.notifyOthersOnDeactivation` (ils reprennent). Mode `.default`, pas `.voicePrompt` : les boutons de volume marchent pendant une alerte.
- **Pas de `.interruptSpokenAudioAndMixWithOthers`** : cette option mettait en pause podcasts et vidéos, qui ne repartaient pas quand la session ne pouvait pas être rendue (vidéo Canvas ou petite fenêtre en marche).
- Sons de boutons, vidéo Canvas, petite fenêtre, décollage : session mixable (`ensureActive`), la musique n'est jamais touchée. Elle n'est redemandée à iOS que si elle a été perdue (`mixable`), et ces sons partent d'une file à part : la demande bloquait l'écran.
- Fin de conduite : volume, musique et activité en direct sont rangés après le mouvement (`DriveEngine.putAway`), tout de suite si Zenith n'est pas devant ou s'il est fermé.
- La session n'est jamais rendue tant qu'un son de Zenith joue (`track` sur chaque lecteur).
- **Pause réelle pendant les alertes** (réglage `alerts_pause`) : iOS n'interrompt une autre appli que quand une session non mixable *devient active* ; pendant une conduite, celle de Zenith l'est presque toujours déjà, et changer seulement sa catégorie laissait la musique jouer, baissée. `AudioFocus.pauseNow` rend la session inactive un instant puis la réactive non mixable, dans un blanc entre deux sons de Zenith (sinon ils seraient coupés ; 4 s au plus, puis la musique reste baissée). Une phrase qui met la musique en pause attend ce moment (`acquire(pause:whenReady:)`) ; le temps passé compte dans son silence d'avant. Bips de danger : `AlertSounds.beep`.
- **Refus d'iOS** : en fond (Waze devant), iOS peut refuser d'interrompre une autre appli. Zenith met alors en pause lui-même ce qu'il peut commander, et le relance après : Spotify par le compte connecté (`SpotifyRemoteDuck.pause(phoneToo: true)`), Apple Music par le lecteur du système. Les autres (YouTube, Deezer) restent baissés : iOS ne laisse pas les commander.
- **Retour progressif** : session rendue (les lecteurs repartent), reprise aussitôt en baisse, puis relâchée 0,7 s plus tard (`riseMs`).
- **Services audio relancés par iOS** (`mediaServicesWereReset`) : les lecteurs de sons sont refaits. Après un appel, la session est reprise.
- **Sons et voix** (`AlertSounds`, `SoundFiles`) : les mêmes fichiers qu'Android, embarqués en dossiers `tones`, `ui` et `voice` (`project.yml`). iOS ne lit pas l'Ogg : l'étape « Voice » d'`ios.yml` remet la voix en CAF. Tout est décrit dans `son-musique.md`.
- **Sortie du son** : iOS ne laisse pas une appli qui ne fait que jouer du son (`.playback`) choisir le haut-parleur pendant qu'une voiture est en Bluetooth ; l'alerte sort toujours là où iOS joue le son. `overrideOutputAudioPort(.speaker)` n'existe que pour `.playAndRecord` : écarté, il faut le micro, son point orange, et la musique risque de changer de sortie. Le reste de `SmartSound` (force selon la vitesse, réveil du Bluetooth) est commun.
- **Musique pendant le décollage** : baissée, jamais mise en pause (un lecteur en pause ne reprend qu'en rendant la session, ce qui couperait les sons de l'appli) ; la baisse se lève 0,8 s après le boum. Volume, musique et Activité en direct sont lancés 0,35 s après l'appui sur « Démarrer ».
- **Volume monté en conduite** (`VolumeRaiser`) : iOS n'a pas d'API ; la glissière d'un `MPVolumeView` hors écran le fait, Zenith devant. Elle est retirée de la fenêtre après usage.
- **Spotify sur un autre appareil** (`SpotifyRemoteDuck`, règles dans `core/SpotifyDuck`) : branché sur `AudioFocus`, baisse au premier son, pause une fois bas (réglage `alerts_pause`), retour dès que la baisse s'arrête (sans attendre que la session soit rendue), même si un appel a pris la session. iOS 16+ ne donne aux applis que « iPhone » comme nom d'appareil alors que Spotify dit « iPhone de … » : un téléphone n'est donc jamais baissé à distance (voir `docs/agents/son-musique.md`).
- **Ouvrir une autre appli** : `UiSound.open(url)` ; iOS répond plus tard, appli absente = petite vibration « non ».

## Musique

- iOS ne laisse lire le lecteur d'aucune autre appli. Deux sources seulement (`MusicCenter`) :
  - **Spotify** par la Web API avec le compte du conducteur (`SpotifyAuth`, PKCE, retour `zenith://spotify-callback`, `SpotifyPlayer`). Précédent / pause / suivant seulement en Premium.
  - **Apple Music** par `MPMusicPlayerController.systemMusicPlayer` (`AppleMusicPlayer`, sans compte).
- **Une seule app Spotify, celle de l'auteur** : personne d'autre n'a d'app à créer. Limites de Spotify en mode développement : 5 comptes, ajoutés par l'auteur dans User Management ; depuis février 2026 il exige un compte Premium ; l'ouverture à tous (« Extended Quota ») est réservée aux entreprises.
- Canvas : même cœur et mêmes services qu'Android (`CanvasStore`, `CanvasVideo`).
- **Carte Musique** (`MediaBar.swift`) : toute la carte s'enfonce sous le doigt et ouvre le lecteur. `MediaSwipe` ignore un appui moins de 0,35 s après un glissement (sinon le cœur ou un bouton se déclenchait, la bande suivant le doigt).
- **« Lance ta musique »** : affiché si le compte Spotify est connecté ou Apple Music autorisé, et que rien ne joue ; ouvre Spotify si le compte est connecté, sinon Musique.

## Petite fenêtre (`ios/Zenith/Pip/`)

- iOS n'a aucune fenêtre flottante libre : c'est l'image dans l'image vidéo (`AVPictureInPictureController` sur un `AVSampleBufferDisplayLayer` nourri d'images de `PipScreen`). Elle s'ouvre seule en quittant Zenith pendant une conduite (réglage « Petite fenêtre automatique »), toujours large (640 × 360, 16:9) comme sur Android ; iOS choisit seul la taille affichée, qui s'agrandit en écartant deux doigts. Le calque doit être à l'écran (`PipAnchor` dans `RootView`).
- **La carte y est dessinée par Zenith** : MapLibre ne dessine ni hors écran ni en fond (pas de GPU pour une appli en fond). `PipMap` trace les routes déjà chargées autour de la voiture, la route suivie en surbrillance, les radars, les itinéraires et les routes des voitures radar (`PipMap.drawPatrols`).
- **Fluide avec le Canvas** (`PipController.renderLayered`) : la vidéo est posée à 24 images/s (12 quand l'iPhone est ménagé) par Core Graphics ; le reste (carte, vitesse, puces) est dessiné par SwiftUI à part, sur une image transparente refaite 4 fois par seconde (10 quand le cadre rouge pulse, 8 quand il neige). Ne pas revenir à toute la fenêtre redessinée à chaque image.
- **Météo** : la pluie qui tombe sautait à ce rythme ; elle n'y est que des gouttes posées sur la vitre, sans glisser (`WeatherCanvas.still`). La neige garde 8 images/s.
- **Pas d'allure de lecteur vidéo** : la clé non documentée `controlsStyle` = 1 d'AVKit retire lecture / pause, barre de progression et sauts ; restent la croix et le retour à Zenith. La valeur 2 les retirerait aussi : on ne pourrait plus fermer. Posée seulement si le contrôleur répond à `setControlsStyle:`.
- Revenir dans Zenith par son icône ferme la petite fenêtre (`didBecomeActive` → `stopPictureInPicture`).
- La petite fenêtre (`PipController.followLook`) suit `Appearance.current`, y compris quand iOS photographie les deux thèmes en quittant l’appli.
- L'auteur veut la garder (« mieux que rien ») : ne pas la retirer.

## Activité en direct et Dynamic Island

- Extension `ZenithLiveActivity` (`ios/ZenithWidget/`), mise à jour locale par l'appli. Jamais de push : impossible avec un identifiant Apple gratuit.
- Une seule Activité : vitesse, limite, radar et barre, « Arrêter la conduite », « Ignorer » pendant une alerte puis « Radar ignoré · Annuler » (`IgnoreRadarIntent`, `RestoreRadarIntent` ; aussi dans la Dynamic Island dépliée) ; elle montre aussi « GPS perdu » et « Voiture radar possible ».
- Elle ne peut démarrer qu'avec Zenith devant, ou depuis une `LiveActivityIntent` (Raccourcis, Siri). Une conduite démarrée seule en roulant n'en a pas tant que Zenith n'est pas ouvert.
- iOS n'affiche pas l'Activité en direct d'une appli au premier plan : dans Zenith, l'île d'alerte est dessinée par l'appli (`AlertIsland.swift`) et naît sur la Dynamic Island, du même noir ; au repos elle montre la vitesse et la limite (ou le prochain radar), comme la vraie. Par-dessus Waze, c'est la vraie Dynamic Island.
- La barre d'état se range pendant la conduite et tant que l'île parle (`immersiveBars`).

## Interface propre à iOS

- **Verre** (`Style.swift`, `glass`) : chaque surface (puces, cartes, boutons, carte Musique, dock, fenêtres, blocs des réglages, accueil) est le Liquid Glass d'iOS (`glassEffect`), teinté juste assez pour lire sur la carte et le Canvas (`Zen.glass` : noir 30 % la nuit, blanc 35 % le jour ; `Zen.group` pour les réglages).
- Dans un `tap`, le verre réagit au doigt comme celui d'iOS (`.interactive()`) ; la lumière dessinée par Zenith s'efface alors (`GlassBeneathKey`), le gonflement à ressort et le son restent.
- Boutons principaux en verre teinté (comme `glassProminent`) : Démarrer, « C'est parti », « Super », « Réactiver », « Se connecter », « Activer », lecture / pause.
- Un seul verre par groupe (`GlassEffectContainer`) : la rangée Waze · Arrêter · Maps et le dock du paysage.
- **Interrupteurs** : le `Toggle` d'iOS, montré sans être touché (toute la ligne le bascule).
- **Pages de réglages** (`SettingsPage`, `MenuRow`) : `safeAreaBar` + `scrollEdgeEffectStyle(.soft)` (les lignes passent sous la barre et s'estompent) ; retour par le bouton rond ou un glissement vers la droite, depuis n'importe où (`EdgeBack`). Les premiers points du geste décident, une fois : défilement ou retour. Dès qu'un doigt glisse, `PageSlide` fait taire les boutons de la page (`LiquidTap`) : sans lui, la ligne sous le doigt prenait le relâchement pour un appui et basculait son interrupteur. Une description n'est jamais coupée : ni `lineLimit(1)` ni texte rétréci.
- **Thème** (`Theme.swift`, couleurs dynamiques `Zen`). `Appearance.apply` applique le choix à chaque fenêtre via `overrideUserInterfaceStyle`. La valeur enregistrée `system` désigne le calcul de `ThemeClock`. Actualisation à la première position réelle, au premier plan et chaque minute pendant l’utilisation. Le calendrier et le fuseau locaux donnent l’heure d’été. L’écran de lancement reste sombre.
- **Batterie** : `UIDevice.batteryLevel` n'est donné qu'à 5 % près (aucune API publique plus fine) ; seule la petite pile est affichée, sans chiffre, relue toutes les 15 s.
- **Paysage** : le panneau de la scène va jusqu'au bord droit (8 pt), sous l'encoche s'il le faut.
- **Animations coupées** (`flight_fx`) : le résumé du trajet s'affiche quand même (`reachedMap`).
- **Routes des voitures radar** : `DriveModel.nearbyPatrols`, calque `patrols` de `DriveMap.swift`.
- **Icônes de Waze et de Google Maps** (`NavApps.swift`, `NavAppIcons`) : iOS ne donne pas l'icône d'une autre appli, et leurs logos ne sont pas dans le dépôt (GPL). Chaque icône est demandée à la recherche publique de l'App Store (`https://itunes.apple.com/lookup?id=<numéro>&country=fr`, champ `artworkUrl512`, sinon `artworkUrl100` ; Waze `323229106`, Google Maps `585027354`), seulement si l'appli est installée, puis gardée 30 jours dans `Caches/navicons`. Seul le numéro public de l'appli part : rien sur le conducteur ni sur le trajet. En cas d'échec, rien n'est dit : le nom seul dans la barre du bas, notre tuile de couleur à flèche dans le dock, et la demande est refaite au prochain retour dans Zenith. Plans (Apple) n'a pas d'icône : son nom seul.

## Rapport de plantage (`CrashGuard.swift`)

- Exception Objective-C ou signal fatal (piège Swift, abandon Kotlin/Native) → `crash.txt`, proposé à l'accueil comme sur Android.
- Le rapport garde l'exception d'origine (elle n'est plus remplacée par « Signal 6 »), la mémoire (`phys_footprint`) et les tuiles chargées, remises dans l'en-tête à chaque chargement de tuiles (`CrashGuard.note`).
- Un manque de mémoire tue l'appli sans signal : pas de rapport dans ce cas.

## Non vérifié sur un téléphone

Rien ne tourne dans le conteneur, et le Swift n'est compilé que par `ios.yml`. En particulier, jamais vérifié sur l'iPhone :

- la petite fenêtre sans commandes de lecteur (`controlsStyle`) et sa fluidité avec le Canvas ;
- la vraie pause de la musique pendant les alertes (`pauseNow`), son retour en douceur, et la pause par Spotify ou Apple Music quand iOS refuse ;
- le volume monté par `MPVolumeView` ;
- le sens du faisceau de la boussole, téléphone debout sur un support ;
- le verre liquide, les interrupteurs et l'aspect iOS 27 des commandes ;
- la baisse de musique aux cabines de péage et passages à niveau, y compris si une voix interrompt une baisse (`AudioFocus.roadMusic` et `SpotifyRemoteDuck`),
- le thème automatique pendant un trajet au crépuscule et la bascule horaire sans GPS, même si le téléphone garde son thème,
- Spotify baissé puis mis en pause sur un autoradio ou une enceinte (jamais essayé en voiture) ;
- le démarrage en roulant (passager compris) caché jusqu'à la confirmation, le raccourci « Démarrer la conduite » écran verrouillé, les anciennes automatisations « Voiture connectée », la reprise d'une conduite après que iOS a tué l'appli et sa notification ;
- tout ce qui touche LiveContainer (reconnaissance, lien de la voiture, notifications, Spotify, Apple Music, petite fenêtre) et le radar en notification avec son bouton « Ignorer » ;
- le tri des positions Wi-Fi (seuils de 30 et 100 m) dans un tunnel, un parking, en ville.
