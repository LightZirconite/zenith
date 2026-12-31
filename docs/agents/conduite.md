# Conduite : service, démarrage, données, autorisations, mises à jour

Fiche pour les agents : la vie d'une conduite et de l'appli hors écran, surtout sur Android (service, démarrage et arrêt automatiques, données sur le téléphone, autorisations, mises à jour, plantages, autoradio Android 10). Les règles valables pour toute tâche sont dans `AGENTS.md`.

Les règles de décision sont dans `core/` et valent pour Android et iOS ; ce qui est propre à l'iPhone (réveils d'iOS, Raccourcis, BariStore) est dans `docs/agents/ios.md`.

## À ne pas casser

- **Une appli qui plante au démarrage ne peut plus se mettre à jour.** Rien de ce qui tourne à l'ouverture ou à « Démarrer » ne doit pouvoir planter : carte, service, lecture d'un cache. Toute étape du fil de conduite qui lève une exception est journalisée et sautée.
- **Jamais de service de premier plan lancé sans la position.** L'autorisation retirée, le service n'est pas lancé du tout (le démarrer puis l'arrêter sans notification fait planter l'appli).
- **Un démarrage en roulant reste caché tant que le GPS n'a pas prouvé que la voiture roule** (`core/DriveConfirm`). Rien à l'écran, aucun son, ni volume, ni musique, ni petite fenêtre avant la confirmation. Ne jamais revenir à un démarrage qui se montre tout de suite : Zenith s'ouvrait seul sur un canapé et des conducteurs ont coupé le démarrage automatique.
- **Une conduite ne s'arrête jamais en silence** : si Zenith est coupé en route et ne peut pas reprendre, une notification le dit (« Zenith s'est arrêté, plus d'alertes »). Le conducteur croirait sinon les alertes actives.
- **« Arrêter » vaut pour tout le trajet** : une conduite démarrée seule puis arrêtée à la main ne redémarre pas avant la fin du trajet (`core/AutoStartPause`).
- **Android : une conduite lancée par la voiture ne s'arrête qu'à sa déconnexion**, jamais par `ParkDetector` (sinon pas de redémarrage en restant connecté).
- **Toutes les autorisations sont obligatoires sur Android, la musique comprise** (accès aux notifications **ou** compte Spotify). Toute nouvelle autorisation va dans l'écran de bienvenue, pas seulement dans les réglages.
- **Ne jamais contourner une protection du système** : paramètres restreints d'Android 13+, Blocage automatique de Samsung. On explique au conducteur quoi toucher, c'est tout.
- **Android 10 doit marcher** (autoradio de l'auteur) : chaque API plus récente est derrière un test de version (la CI refuse sinon, lint `NewApi`) ; `LocationListener` garde ses trois méthodes vides ; MapLibre reste `android-sdk-opengl`.
- **Jamais de mise à jour installée pendant une conduite** : l'installation relance Zenith et couperait les alertes.
- **Un fichier téléchargé illisible ne remplace jamais le cache** : il est lu avant d'être mis en place, par renommage.
- **Pas d'écran Android Auto** sans nouvelle demande de l'auteur (voir la fin de cette fiche).

## Le service de conduite (`DriveService`)

- Service de premier plan (type `location`). Il traite chaque point sur son propre fil (`zenith-drive`, un point après l'autre) : l'horizon routier et l'écriture du GPX n'encombrent pas l'interface.
- **GPS aussi vite que le récepteur le permet, écran allumé** (`minTime` 0 : 1 Hz sur la plupart des téléphones, plus sur certains) ; écran éteint, une position par seconde (`SCREEN_OFF_EVERY_MS`), le rythme des alertes. GPS absent de l'appareil : repli sur le réseau, sans planter.
- **Vitesse réactive** : le grand chiffre (écran et petite fenêtre) vient de `DriveState.liveSpeed`, calculé sur le fil principal dès le point reçu, sans attendre l'horizon routier. Un Doppler précis est affiché tel quel (`core/SpeedStabilizer`, voir `docs/agents/alertes.md`).
- **Le moteur ne reçoit qu'un point toutes les 900 ms au plus** (`PIPELINE_EVERY_MS`) : `MotionGate`, `ParkDetector`, le GPX et les alertes supposent environ une seconde entre deux points. Si le fil de conduite prend du retard, un point plus ancien est sauté pour le plus récent (`queuedFixes`).
- **Téléphone gardé éveillé** : `PARTIAL_WAKE_LOCK` (`zenith:drive`, permission `WAKE_LOCK`) pris au départ d'une vraie conduite, rendu à l'arrêt, 12 h au plus si le service est tué sans prévenir. Certains téléphones (Samsung, Xiaomi) laissent un service de premier plan s'assoupir entre deux positions, écran éteint. Aucune preuve mesurée que ça manquait.
- **Durées sur l'horloge depuis le démarrage** (`elapsedRealtime`) : un autoradio sans pile d'horloge avance de plusieurs heures quand le réseau arrive, en pleine conduite (arrêt automatique, bips, pluie seraient faussés).
- **Date d'un point** : un module GPS qui donne une date fausse (compteur de semaines GPS : des années d'écart) est daté par l'horloge du système s'il s'en écarte de plus d'une heure (`Location.fixTimeMs`).
- **Position du réseau en secours** (`listenRough`) : dès 4 s de silence du GPS (`ROUGH_AFTER_MS`), Zenith écoute aussi la position du réseau (Wi-Fi, antennes) toutes les 3 s (`ROUGH_EVERY_MS`), coupée dès que le GPS revient. Elle ne sert qu'à dire « pas perdu » à l'arrêt ; elle n'est **jamais** donnée au moteur d'alertes (à 100 m près, aucun radar ne peut être annoncé). Les délais et la voix « GPS perdu » sont dans `docs/agents/alertes.md` (`core/GpsLoss`).
- **Tuiles autour de la dernière position connue** chargées dès le démarrage du service.
- **Origine de la conduite gardée** (clé `drive_origin`, `DriveOrigin` : à la main, démo, en roulant, voiture, entraînement au permis ; un trajet simulé n'est pas gardé) : relancé par Android après avoir été tué, le service reprend la même origine. Une conduite ainsi reprise se montre tout de suite si elle avait déjà roulé (elle est peut-être dans un bouchon) ; encore cachée quand elle a été tuée (clé `drive_origin_hidden`), elle le reste.
- **Conduite coupée sans reprise possible** (plantage de moins de 2 min, position retirée, service refusé par Android depuis l'arrière-plan) : `sayStopped` pose la notification « Zenith s'est arrêté, plus d'alertes · Touche pour reprendre la conduite » (`CarLink.notifyStopped`, 1 h au plus). Rien pour une conduite encore cachée. Entraînement : la notification ouvre seulement Zenith.
- **GPS jamais trouvé** : « GPS introuvable » à l'écran, au décollage et par la voix après une minute sans aucun point depuis le départ (`GpsOutage.NEVER`, `core/GpsLoss.never`).
- **Fin de conduite propre** : une étape encore en cours sur le fil de conduite n'affiche ni ne dit plus rien après l'arrêt (pas de notification fantôme, pas d'état remis) ; la météo en cours de lecture n'écrit plus « pluie » après l'arrêt ; `UserSettings.update` est verrouillé (météo et réglages s'écrasaient) ; `NowPlaying` ne garde pas l'activité.
- Le profil du conducteur (réglages) est appliqué en direct à `DrivingSession.profile`.
- **Volume monté en conduite** (`core/DriveVolume`, clé `raise_volume`) : voir `docs/agents/son-musique.md`.
- **Démo** (`DriveService.startDemo`, appui long sur le logo) : mêmes sons, voix, carte, notification et petite fenêtre qu'une vraie conduite ; ni GPS, ni GPX, ni téléchargement. Contenu dans `docs/agents/alertes.md`.

## Notification de conduite

- Vitesse et limite en titre, prochain radar en texte ; « GPS perdu » ou « Localisation désactivée » en titre quand c'est le cas ; une ligne pour l'itinéraire de contrôle et pour « Voiture radar possible ».
- **Solide tant que « Arrêter » n'est pas touché** : balayée (permis depuis Android 14), elle revient aussitôt (`setDeleteIntent` → `ACTION_RESHOW`) et elle est reposée toutes les 30 s.
- Pendant une alerte radar, bouton « Ignorer » (puis « Annuler ») : il vient, part et change de radar tout de suite, sans attendre les 2 s entre deux mises à jour. Le menu de la petite fenêtre a le même (`RemoteAction`).
- Android 16 : puce de vitesse dans la barre d'état (`setRequestPromotedOngoing`, `POST_PROMOTED_NOTIFICATIONS`). Ne pas la coloriser, sinon Android refuse la promotion.
- Pendant l'attente d'un démarrage caché : seulement la notification obligatoire, silencieuse, « Zenith attend que la voiture roule ».

## Démarrage automatique

### Un seul réglage

- « Démarrage automatique » (En voiture, clé `auto_start`, activé par défaut) couvre tout : en roulant, à la connexion de la voiture, à l'allumage de l'autoradio. Désactivé : seulement « Démarrer » (et, sur iPhone, un raccourci), et ni l'activité physique ni la superposition ne sont demandées. L'arrêt automatique reste. Ne pas revenir à trois interrupteurs (en roulant, en voiture, à l'allumage) : l'auteur ne voyait pas la différence. L'ancien `motion_start` coupé est repris une fois : sans voiture, tout est coupé ; avec une voiture, « Seulement avec ma voiture ».
- **« Seulement avec ma voiture »** (clé `car_only`, montré dès qu'une voiture est enregistrée, coupé par défaut) : aucun autre véhicule ne démarre Zenith (bus, train, voiture d'un autre). Plus de voiture enregistrée : il se coupe.
- Une autorisation qui manque a sa ligne juste sous l'interrupteur : activité physique, puis position « Toujours », et la superposition (sans elle, Zenith démarre mais ne se montre pas).

### En roulant (`Motion.kt`)

- Il faut les services Google Play (`play-services-location`, facultatif), « Activité physique » et la position « Toujours » : un service de premier plan lancé depuis l'arrière-plan n'a pas le GPS sans elle.
- **Deux signaux**, presque sans batterie, appli fermée : l'un seul en rate.
  - **« En voiture »** (transition `IN_VEHICLE`). Il ne vient **qu'une fois par trajet**, parfois tard, ou jamais (téléphone dans la main d'un passager). Reçu avec 20 min de retard, il compte encore ; ne pas revenir à 3 min, le trajet entier restait sans alerte.
  - **La barrière** (`FenceReceiver`, un cercle de 200 m autour de l'endroit où le téléphone repose) : quitté, le cercle suit le téléphone, et deux lieux éloignés en peu de temps sont un trajet (`core/RideWatch`, testé : 30 km/h au moins). La conduite est alors marquée « vue de loin » (`EXTRA_AFAR`) et n'est confirmée qu'à 30 km/h, pour ne pas s'ouvrir à vélo. Reposée à la fin de chaque conduite, à l'ouverture, au démarrage du téléphone et à la sortie d'un véhicule (`Motion.rest`) ; Android l'oublie quand la localisation est coupée.
- Si Android refuse le démarrage : notification « En voiture ? · touche pour démarrer ».
- Inscriptions refaites à chaque lancement, au démarrage du téléphone et après une mise à jour (`MotionBootReceiver`).

### Caché jusqu'à la route (`core/DriveConfirm`, testé)

- La reconnaissance d'activité dit parfois « en voiture » sans voiture. Une conduite démarrée en roulant reste donc **cachée** jusqu'à la preuve par le GPS : 3 points de suite précis à 30 m, à 20 km/h au moins (Doppler, sinon la distance entre deux points), le premier et le dernier à 40 m l'un de l'autre.
- Confirmée : elle se montre comme n'importe quelle conduite (petite fenêtre, volume, musique).
- 5 min sans avancer : elle s'arrête sans trace, quel que soit le réglage « Arrêt automatique ». Un bouchon ne la confirme pas mais la fait patienter : 250 m en 2 min (plus qu'un piéton) relancent les 5 min, 30 min au plus.
- Localisation du téléphone coupée : la notification d'attente dit de l'activer.
- Sortie du véhicule pendant l'attente : arrêt. « Démarrer » touché pendant l'attente : la conduite se montre, comme lancée à la main. Voiture connectée pendant l'attente : elle se montre, comme lancée par la voiture.
- `DriveState.running` ne passe à vrai qu'à la confirmation ; `DriveState.waiting` vaut vrai pendant l'attente (la mise à jour de l'appli et la sortie du véhicule en tiennent compte).
- La voiture (Bluetooth) et l'allumage de l'autoradio ne sont pas concernés : ce sont de vrais signaux.
- `ParkDetector` n'a plus de faux départ (`falseStart`, `driveKmh` retirés) : c'est `DriveConfirm` qui décide.

### À la connexion de la voiture (`CarLink.kt`, Android 13+)

- **Plusieurs voitures** possibles, chacune choisie par l'écran compagnon d'Android (`CompanionDeviceManager`, sans autorisation Bluetooth), listées dans les réglages (« Ajouter une voiture », « Retirer » par voiture). `SettingsState.cars`, JSON dans la clé `cars` ; l'ancienne voiture unique (`car_id`, `car_name`) est reprise une fois.
- `CarPresenceService` reçoit connexion et déconnexion de chacune. Passer par `CompanionDeviceManager` est obligatoire : Android 12+ interdit de lancer un service de premier plan `location` depuis l'arrière-plan sur un simple événement Bluetooth.
- **Android 11+** : sans la position « Toujours », Android ne donne aucun GPS à un service lancé en fond (conduite muette). D'où l'étape « Démarrage avec la voiture » à l'accueil dès qu'une voiture est enregistrée ; sans l'autorisation, ou si Android refuse le service, notification « Voiture connectée · touche pour démarrer ».
- La connexion est un nouveau trajet : elle lève la pause laissée par « Arrêter ». À la déconnexion, seule une conduite démarrée par la voiture s'arrête.

### À l'allumage de l'autoradio (`HeadUnit`)

- Un appareil sans téléphonie (`FEATURE_TELEPHONY` absent) démarre la conduite à `BOOT_COMPLETED` (`MotionBootReceiver`), comme une voiture connectée (origine voiture : jamais arrêtée par `ParkDetector`, petite fenêtre ouverte), si le démarrage automatique est activé. Un téléphone ne démarre jamais au boot.
- Refusé par Android : notification « Contact mis · touche pour démarrer ».
- **L'allumage est un nouveau trajet** (`HeadUnit.booted`) : il lève la pause laissée par un « Arrêter » de la veille (aucune fin de trajet n'arrive sur un autoradio).
- Limite : un autoradio qui se met en veille au lieu de s'éteindre n'envoie pas de `BOOT_COMPLETED`.

### « Arrêter » vaut pour tout le trajet (`core/AutoStartPause`, testé)

- « Arrêter » touché (écran, notification) sur une conduite **démarrée seule** (en roulant ou par la voiture) coupe tout démarrage automatique jusqu'à la fin du trajet : sortie du véhicule (`IN_VEHICLE` sortie, même apprise tard : `endedBy`), 45 min au même endroit (`RideWatch.rested`), déconnexion ou nouvelle connexion de la voiture ; 12 h au plus si aucune fin n'arrive ; un « Démarrer » à la main lève la pause. Heure gardée dans la clé `auto_pause_since`.
- Un arrêt à la main d'une conduite lancée à la main ne pause rien (aucune fin de trajet ne viendrait lever la pause).
- L'entraînement au permis, lui, pause : on est encore en voiture, une conduite sonore ne doit pas repartir seule (pas son trajet simulé). Voir `entrainement.md`.
- Pas de relance automatique d'une conduite dans les 2 min qui suivent un plantage Java (`CrashGuard`).

### Invitation unique à réactiver

- Ceux qui avaient coupé le démarrage automatique quand la version « caché jusqu'à la route » est arrivée voient une fois, à l'accueil, après les Nouveautés, la fenêtre « Démarrage automatique · Zenith ne s'ouvre plus tout seul à la maison… Le réactiver ? » (« Réactiver » / « Laisser désactivé »).
- Clé `auto_start_invite`, posée au premier lancement de cette version à « réglage coupé » : qui le coupe plus tard n'est jamais relancé. `AutoStartInviteWindow`, `UserSettings.autoStartInvitePending`. Réactivé, l'écran d'autorisations revient si « Activité physique » ou la superposition manquent.

### Petite fenêtre ouverte seule

- Une conduite lancée en roulant (une fois confirmée), par la voiture ou par l'allumage ouvre Zenith directement en petite fenêtre (`MainActivity.openSmallWindow` → `onResume` → `enterPictureInPictureMode`), si aucune activité de Zenith n'est déjà visible.
- Android n'autorise une appli en arrière-plan à ouvrir une activité qu'avec « superposition » (`SYSTEM_ALERT_WINDOW`, exemption documentée depuis Android 10). Étape « Petite fenêtre automatique » de l'accueil, demandée seulement si un démarrage auto est possible (`Permissions.overlayNeeded`). **Rien n'est dessiné par-dessus les autres applis** : pas de bulle, la permission sert seulement à ouvrir la petite fenêtre. Sans elle, la conduite démarre en fond.

## Suspendre et reprendre

En portrait comme en paysage, « Suspendre » ferme la conduite à l’écran, coupe GPS, alertes et démarrages automatiques jusqu’à « Reprendre ». `drive_pause` garde les totaux, le GPX à poursuivre, l’origine, les radars ignorés et le point de démo, sans position.

## Arrêt automatique

- **`core/ParkDetector`** (réglage « Arrêt automatique », clé `auto_stop`, activé par défaut) : une conduite lancée à la main (ou en roulant, une fois confirmée) s'arrête seule quand la voiture reste dans 300 m pendant 10 min, quand on ne dépasse plus 8 km/h pendant 15 min sans charger le téléphone (à pied), ou sans aucun point GPS pendant 10 min (30 min si le dernier point était rapide : tunnel). Jamais sur autoroute ou voie rapide (bouchon).
- **`core/VehicleExit`** (Android et iOS) : une conduite démarrée en roulant s'arrête à la sortie du véhicule si la voiture roule à moins de 10 km/h, sinon au premier point lent des 3 min suivantes (la sortie arrive souvent en entrant dans l'allée) ; jamais sur autoroute ou voie rapide.
- **Voiture** : arrêt à sa déconnexion seulement.
- À l'arrêt : le mode pluie revient au sec, le volume revient où il était, la petite fenêtre se ferme.

## Petite fenêtre : ouverture et fermeture

La mise en page est dans `docs/agents/interface.md`.

- Pendant une conduite, quitter Zenith (pour Waze, Maps…) l'ouvre en petite fenêtre : automatique sur Android 12+, par `onUserLeaveHint` avant. Raccourcis « Waze » et « Maps » pendant la conduite (`<queries>` dans le manifeste).
- Conduite finie pendant la petite fenêtre (garé, voiture partie, démo terminée) : la fenêtre se ferme (`finishAndRemoveTask`) au lieu de rester figée sur la dernière vitesse.
- **Un rectangle large, 16:9**, sans réglage de forme : Android en déduit la taille, et un double appui l'agrandit (geste d'Android). Ne pas revenir au carré (refusé : « devenu nul »), ni forcer une taille de départ : l'auteur veut la fenêtre telle quelle.
- Certains autoradios n'ont pas le picture-in-picture : tous les appels sont protégés, l'ouverture automatique repasse en plein écran.

## Données sur le téléphone (`DriveData`)

- **`radars.json`** : demandé compressé (`radars.json.gz`, quatre fois plus petit), sinon en clair si la release n'a pas la copie ; gardé en clair sur le téléphone. Rafraîchi s'il a plus de 4 h. Pendant une conduite, réessayé chaque minute tant qu'il manque ou qu'il a plus de 4 h, regardé toutes les 10 min ensuite (sans réseau au départ : parking souterrain, autoradio qui démarre avant le partage de connexion).
- **`radars_abroad.json`** : téléchargé seulement si la voiture roule dans une tuile absente du manifeste (hors de France), une fois par conduite, rafraîchi après 7 jours, mêmes reprises que `radars.json` après la frontière ; ses radars s'ajoutent à ceux de France.
- **Âge affiché à l'accueil** : la date de fabrication du fichier (`generated`, `Gpx.epochMs`), pas celle du téléchargement : une chaîne de données en panne donne le point orange.
- Un fichier téléchargé illisible ne remplace pas le cache ; une liste en cache illisible est supprimée et redemandée.
- **Tuiles de routes : ce que le téléphone a déjà sert d'abord**, quel que soit son âge et sans attendre le réseau (`openCached`, puis `publish`). Ensuite seulement : le manifeste, les tuiles absentes, puis le renouvellement une par une des tuiles reconstruites (`renew` : taille différente du manifeste, ou plus de 30 jours sans lui, `core/TileCache.outdated`), à côté et sans retenir les autres ; la nouvelle prend la place de l'ancienne en pleine conduite. Ne pas revenir au téléchargement d'abord : sur un réseau faible, la route attendait des minutes alors qu'elle était dans le téléphone. Avant de renouveler, un manifeste de plus d'une heure est relu. Une tuile illisible est supprimée pour être reprise.
- **Copie prête à lire** (`core/TilePack`, `roads_<i>_<j>.pack` à côté de la tuile) : fabriquée par le téléphone juste après la première lecture, rouverte bien plus vite que le texte (mesuré sur un ordinateur pour Paris : 0,05 à 0,13 s contre 0,65 s). Refusée dès que quelque chose diffère (taille de la tuile, version de ce que le code comprend, fichier abîmé) : la tuile est alors relue. Jamais publiée ni téléchargée.
- **Routes en avance** (`RoadTiles.keysAhead`) : les tuiles dans le sens de la marche, jusqu'à 40 km, sont téléchargées d'avance (pas chargées en mémoire), pour qu'une zone sans réseau les trouve déjà là. Pas de limite au Wi-Fi (décision de l'auteur).
- `DataStatus.roadsReady` : chaque tuile autour de la position est chargée, ou en échec en attendant sa reprise (le décollage l'attend, voir `docs/agents/interface.md`).
- **Mémoire** : seules les tuiles à moins de 12 km restent chargées (`KEEP_M`) ; lecture en flux depuis le gzip. Détail et interdits dans `docs/agents/alertes.md` (ne jamais revenir à une tuile lue en entier ni à un arbre JSON).
- **Tuiles gardées 90 jours** (`core/TileCache`, `MAX_IDLE_MS`) : celles qui n'ont plus servi quittent le téléphone, jamais celles autour de la voiture.
- Les formats des fichiers sont dans `docs/agents/architecture.md`.

## Vie privée et sauvegarde

- **Ce qu'on a le droit de dire** : les trajets restent dans le téléphone, rien n'est envoyé sur le conducteur. Ne pas écrire « ta position ne quitte jamais le téléphone » : la météo part avec une position arrondie à 0,1° (environ 10 km, Open-Meteo), la carte demande à OpenFreeMap la zone affichée, les routes viennent de GitHub par carrés de 0,5°.
- **Rien dans les sauvegardes** : `android:allowBackup="false"` coupe celle de Google ; `data_extraction_rules.xml` exclut tout, parce que certains fabricants copient quand même l'appli vers un nouveau téléphone (Android 12+). Sinon les trajets, les routes parcourues et le compte Spotify partiraient. Sur un nouveau téléphone, les réglages sont à refaire. iPhone : `docs/agents/ios.md`.

## Trajets GPX (`TripRecorder`)

- Les 10 derniers trajets sont gardés, les plus vieux supprimés. Partage du dernier trajet depuis les réglages (FileProvider) : c'est ce que l'auteur envoie pour rejouer un problème (`:core:replay`).
- Écrits par ajouts toutes les 30 s (nouveaux points écrits à la place de la fin du fichier, fin réécrite après) : toujours un GPX complet, jamais réécrit en entier.

## Autorisations et premier lancement (`Welcome.kt`, `Permissions`)

- **Une page par autorisation** (demande de l'auteur) : Bienvenue, puis position, notifications, batterie, installations, démarrage seul, Samsung, musique, petite fenêtre, et « Tout est prêt ». Chaque page dit pourquoi, puis quoi toucher dans la fenêtre d'Android. « Continuer » l'ouvre ; accordée, la coche apparaît et la page suivante arrive seule (1 s, ou « Suivant »). Ce qui est déjà accordé n'est jamais montré. Ne pas revenir à la liste de toutes les autorisations sur une page.
- Il revient dès qu'une autorisation manque (nouvelle fonction ou autorisation retirée), directement à sa page, jamais pendant une conduite ; « C'est parti » n'arrive qu'une fois tout accordé (`Permissions.missing`).
- **Jamais aperçu avant l'accueil** : déjà passé une fois, il ne revient qu'après une seconde lecture des autorisations, 0,5 s après l'ouverture (`sure` dans `MainActivity`).
- « Activité physique » accordée enchaîne seule sur la position « Toujours ». Après deux refus, Android n'affiche plus sa fenêtre : le bouton ouvre alors les réglages.
- **Ce qui compte** (`Permissions.missing(motionWanted, autoStart, carStart, spotifyConnected)`) :
  - position précise **et** interrupteur « Localisation » de l'appareil allumé ;
  - notifications ;
  - installation d'applications inconnues (mises à jour) ;
  - batterie sans restriction ;
  - musique : l'accès aux notifications (tous les lecteurs) **ou** le compte Spotify, l'un des deux suffit (« Plutôt avec mon compte Spotify » sous le bouton) ;
  - démarrage automatique, seulement s'il est voulu et possible : activité physique et position « Toujours » pour démarrer en roulant (services Google présents, réglage actif), position « Toujours » dès qu'une voiture est enregistrée ;
  - superposition, seulement si un démarrage automatique est possible (`overlayNeeded`).
- **Localisation de l'appareil coupée** : l'étape « Position précise » ne compte comme faite qu'avec l'autorisation et l'interrupteur (`Permissions.locationOn` : `isLocationEnabled` dès Android 9, sinon GPS ou réseau). Relu aussi quand on le bascule depuis les réglages rapides (`MODE_CHANGED_ACTION`) ; « Continuer » ouvre les réglages de localisation. Coupé, l'écran d'autorisations revient et explique quoi faire.
- **Écran de réglages absent de l'appareil** (autoradio, Android Go : batterie, installations, accès aux notifications, superposition, localisation) : l'autorisation est impossible, elle compte comme accordée (`Permissions.canOpen`, vérifié seulement avant Android 11 : la visibilité des paquets fausserait la réponse après).
- **Accès aux notifications sur Android 13+** (appli installée hors store, « paramètres restreints ») : le bouton suit trois étapes (clé `media_step`) : « Continuer » (Android bloque, mais c'est ce qui fait apparaître le déblocage), « Débloquer » (infos de l'appli → ⋮ → « Autoriser les paramètres restreints », code), puis « Continuer ». Ne pas tenter de contourner cette protection (par exemple en déclarant une autre source d'installation).
- La fenêtre d'invitation `MusicInvite` (clé `music_invite_version`) est retirée : la musique étant obligatoire, elle ne pouvait plus s'afficher.
- iPhone : seule exception, Apple Music « conseillé » et aucun compte Spotify exigé (voir `docs/agents/ios.md`).

### Samsung

- **Blocage automatique** : il refuse les applis venues d'ailleurs que les stores, mises à jour comprises. Depuis One UI 8.5, il se réactive seul 30 min après avoir été coupé, sauf si on coupe aussi cette option sur son écran (relevé dans le code de One UI 8.5 par Android Authority). Un refus de l'installateur (`STATUS_FAILURE_BLOCKED`, et sur Samsung aussi échec ou annulation) garde l'APK (`UpdateState.Blocked`) et ouvre une fenêtre de verre à l'accueil (`UpdateBlockedWindow`) : le chemin, l'option à couper en gras, « Réessayer » (`Updater.retry`), « Plus tard » (l'APK et la bannière de l'accueil restent ; la fenêtre revient après 12 h).
- « Ouvrir le Blocage automatique » (`MainActivity.openAutoBlocker`, `<queries>`) essaie l'écran de `com.samsung.android.rampart` (son entrée, sinon une de ses activités exportées dont le nom ressemble à l'écran principal : Samsung n'en documente aucune), sinon les réglages de sécurité. Aucune appli ne peut couper ce blocage elle-même.
- **Jamais en veille** : Samsung endort les applis peu ouvertes (alertes muettes, démarrage auto raté). Page « Jamais en veille » au premier lancement (Samsung seulement, conseillée, « Plus tard » possible : Zenith ne peut pas lire la liste ; faite une fois l'écran ouvert, clé `samsung_sleep`) et ligne « Ouvrir la batterie de Samsung » dans les réglages : `com.samsung.android.lool` (deux noms d'écran connus essayés), sinon la page de l'appli.

## Mises à jour (`Updater.kt`)

- L'auteur et les conducteurs installent l'APK de la release `latest`, puis l'appli se met à jour seule. Chaque APK garde la même signature (voir `docs/agents/architecture.md`).
- **Vérification** à chaque retour au premier plan puis toutes les 2 min tant que l'appli est devant (`repeatOnLifecycle(RESUMED)`, 1 min minimum entre deux). Ne pas rallonger ces délais : une release sortie juste après une vérification n'était vue que des dizaines de minutes plus tard et l'auteur devait forcer l'arrêt.
- **États** (`UpdateState`) : `Idle`, `Checking`, `Downloading`, `Ready` (`asked` : demandée par un bouton), `PutOff`, `Installing`, `NeedsConfirmation`, `Failed`, `Blocked`, `UpToDate`. Une vérification automatique ne touche pas à une version repoussée déjà affichée (`compareAndSet`) : sa bannière clignoterait toutes les 2 min. Carte « Mises à jour » dans les réglages (section Application) : état et bouton « Rechercher maintenant », qui force la vérification quel que soit l'état (sauf téléchargement ou installation en cours). Une release encore sans APK revient à `Idle`. Une installation sans réponse depuis 2 min ne bloque plus les vérifications.
- **Fenêtre « Mise à jour prête »** (`UpdateWindow`, règles dans `core/UpdateReminder`, testé) : au milieu de l'accueil, 0,9 s après, une fois le résumé du trajet parti, jamais pendant une conduite ni par-dessus une autre fenêtre. Très simple : les secondes en grand dans un anneau qui se vide, la version, **une phrase de résumé** (`ReleaseNotes.summary` : « 4 nouveautés, 2 corrections et 1 amélioration. », versions sautées comprises). Le détail n'est montré qu'après, par « Nouveautés » : ne pas remettre la liste avant (l'auteur la trouvait trop chargée). Elle **s'installe seule au bout de 10 s sans réponse** ; le compte repart de zéro à chaque retour devant, rien ne s'installe si Zenith n'est pas devant. Demandée par un bouton (« Rechercher maintenant », la bannière, « Réessayer », la notification), la version s'installe sans la fenêtre.
- **Elle insiste** : « Plus tard » la fait revenir après 4 h, puis 1 h, puis 10 min ; à partir de la troisième fois elle dit combien de fois elle a été repoussée et la sortie devient une simple ligne « Continuer sans installer ». Compte gardé entre deux ouvertures et d'une version à l'autre (`update_put_offs`), remis à zéro quand une mise à jour passe. Entre-temps, la bannière « Mise à jour … · toucher pour installer » reste sur l'accueil.
- **Plus de 2 semaines de retard** (`UpdateReminder.late` : 14 jours depuis la première fois qu'une version plus récente que celle installée a été vue, `update_behind_since`) : « Mise à jour obligatoire », sans « Plus tard ». Jamais une impasse : installation refusée, annulée sur l'écran d'Android ou sans réseau, l'accueil est rendu (la fenêtre revient après 10 min).
- **La route n'est jamais bloquée**, quel que soit le retard : pas de « Zenith bloqué » en roulant. Couper les alertes ferait rater un radar et pousserait à prendre le téléphone au volant.
- **Rappel sur la route** (`DriveService.remindUpdate`) : pour qui n'ouvre jamais Zenith, une conduite partie seule (en roulant, ou par la voiture) cherche si une version attend (quelques Ko, aucun APK téléchargé en route). Elle le dit une fois à la voix, après 20 s de conduite, à plus de 20 km/h et sans alerte ni tronçon en cours : au plus une fois par jour, à chaque conduite en cas de retard (`UpdateReminder.reminds`, `calm`, `spoken`). La phrase demande toujours de le faire à l'arrivée.
- **Notification à l'arrivée** (`UpdateNotice`, locale, sans serveur ni service) : à la fin de cette conduite, « Mise à jour de Zenith à faire » ; un appui ouvre Zenith et installe (`Updater.installWaiting`). Elle part dès que Zenith est ouvert.
- **Installation** : à l'arrêt ; jamais pendant une conduite ni pendant l'attente d'un démarrage caché (l'APK attend). La copie de l'APK se fait hors du fil de l'écran (`Updater.install` : gel visible sur un stockage lent). L'APK est supprimé après l'installation.
- **Installation ratée ou annulée** (`core/UpdateStep`, testé) : l'APK, complet, reste sur le téléphone, jamais retéléchargé en boucle ; « Rechercher maintenant » ou la bannière l'installe aussitôt. Ratée : pas reproposée seule avant 12 h. Annulée sur l'écran d'Android, ou laissée sans réponse 2 min : comptée comme un « Plus tard ». Un APK que le système dit abîmé est supprimé et repris.
- **Confirmation d'Android** : elle passe par l'état `NeedsConfirmation` et n'est ouverte que quand l'activité est au premier plan. Lancée depuis le `BroadcastReceiver` en arrière-plan, Android la bloquait et la mise à jour restait figée.
- **Play Protect** peut redemander à chaque version. Aucune appli ne peut le couper ; Zenith sait seulement s'il est activé (`PlayProtect`, l'API officielle `isVerifyAppsEnabled` de `play-services-safetynet`, relue à chaque retour devant). **Activé** : la fenêtre le dit avant, avec « Ouvrir Play Protect », et rien ne part sans un appui. **Coupé, ou inconnu** : compte à rebours, installation seule. Coupé après un refus : l'installation reprend d'elle-même. Réglages › Application dit son état et l'ouvre aussi (`MainActivity.openPlayProtect` : `VerifyAppsSettingsActivity` des services Google, non documentée, sinon le Play Store et le chemin écrit), rien sans Play Store. Toujours dire l'effet : plus aucune appli du téléphone n'est vérifiée.
- **Refus de Play Protect** : Android répond « annulé » (`STATUS_FAILURE_ABORTED`) comme pour un appui sur Annuler ; seul le message `INSTALL_FAILED_VERIFICATION_…` les distingue. Il ne compte pas comme un « Plus tard » : `Blocked(playProtect = true)` ouvre `UpdateBlockedWindow` avec le chemin et « Réessayer ».
- **Sans confirmation dès Android 12** : une appli peut se mettre à jour elle-même si elle demande `USER_ACTION_NOT_REQUIRED` **et déclare `UPDATE_PACKAGES_WITHOUT_USER_ACTION`** (doc de `PackageInstaller.SessionParams`). Ne pas retirer cette ligne du manifeste : sans elle, Android redemande à chaque version. Avant Android 12 (l'autoradio de l'auteur), la confirmation d'Android reste obligatoire.
- **Zenith se rouvre seul après** (`Updater.replaced`, reçu par `MotionBootReceiver`) s'il était devant au moment de l'installation et si la superposition est accordée (exigée dès Android 10) ; pas si le conducteur est passé ailleurs entre-temps (`Updater.leftFront`). Sinon la fenêtre dit de le rouvrir.
- `versionCode` = numéro d'exécution de `release.yml`.

### Nouveautés après une mise à jour (`WhatsNew.kt`, `core/ReleaseNotes`)

- Une fois après chaque mise à jour, sur l'accueil (0,9 s après, jamais pendant une conduite, ni par-dessus une autre fenêtre), une fenêtre de verre « Nouveautés » liste **tout ce qui a changé depuis la version que le conducteur avait**, pas seulement la dernière (sinon une grosse refonte suivie d'une petite correction passerait inaperçue) : « Version 0.1.80, tout depuis ta version 0.1.72 », par sections (Nouveautés, Corrections, Améliorations), sans doublon. Réglages › Application › « Nouveautés de la version … » la rouvre.
- Première installation : rien (clé `whats_new_seen`). Texte gardé (`whats_new_text`, `whats_new_text_for`, `whats_new_text_since`) : les réglages la montrent hors ligne.
- Source sur Android : les textes des releases GitHub `v0.1.*` (les 50 dernières, une seule demande), réunis par `ReleaseNotes.between` ; chacun est écrit par la CI (`scripts/release_notes.py`) avec les titres des commits depuis le tag `v0.1.*` précédent : seulement `feat:` (Nouveautés), `fix:` (Corrections), `perf:` (Améliorations), et seulement ceux qui touchent `app/`, `ios/`, `core/`, `core-ios/`. Lu par `core/ReleaseNotes` (testé, 40 lignes au plus).
- **Donc un titre de commit `feat:`, `fix:` ou `perf:` est lu tel quel par les conducteurs.**

## Plantages (`CrashGuard`, `MapGuard`)

- Après un plantage Java (ou une carte coupée par `MapGuard`), l'accueil propose « Zenith s'est fermé la dernière fois · toucher pour envoyer le rapport » (`CrashGuard.report`, `filesDir/crash.txt`), partagé seulement si le conducteur le touche.
- Le rapport contient : appareil, version, trace, GPU, mémoire (utilisée / maximum), tuiles et radars chargés, état de la conduite (`CrashGuard.state`). La ligne de la trace d'un `OutOfMemoryError` n'est que la victime, pas la cause.
- `CrashGuard` : pas de relance automatique d'une conduite dans les 2 min qui suivent un plantage (sinon le service relancé par Android rouvre droit sur ce qui a planté).
- `MapGuard` : une carte morte deux fois à l'ouverture est remplacée par la carte simple de Zenith (`fluidite.md`) jusqu'à la version suivante. Aucune erreur de carte ne fait planter l'appli.

## Autoradio et Android 10

L'auteur teste sur un autoradio Android 10 (minSdk 26). Pièges déjà rencontrés, à ne pas rouvrir :

- **MapLibre : `org.maplibre.gl:android-sdk-opengl`** (OpenGL ES 3). `android-sdk` 13.8.0 est compilé pour Vulkan seul, sans repli : sur un GPU sans Vulkan correct (autoradios « tablettes chinoises »), plantage natif sans message dès que la carte se crée, puis à chaque ouverture. Ne jamais revenir à `android-sdk` ni passer à `android-sdk-vulkan`.
- **Vulkan sur les téléphones qui le peuvent : étudié et écarté** (question de l'auteur, MapLibre 13.8.0). Un plantage natif arrête toute l'appli, donc les alertes, en pleine conduite ; des téléphones récents plantent ou affichent mal avec (Oppo Android 12, bêta d'Android 16, puces PowerVR et Mali-G72 : tickets 4464, 4274, 4506 de MapLibre), sans moyen sûr de les reconnaître d'avance ; la version à deux moteurs est dite expérimentale et pèse environ 10 Mo de plus. Le gain n'irait qu'à des téléphones déjà fluides. À revoir si MapLibre abandonne OpenGL.
- **`LocationListener`** : avant Android 11, `onStatusChanged`, `onProviderEnabled` et `onProviderDisabled` n'ont pas de corps par défaut ; une classe qui ne les écrit pas plante (`AbstractMethodError`) au premier changement d'état du GPS, juste après « Démarrer ». `DriveService` les écrit vides : ne pas les retirer.
- **Lint `NewApi` en erreur** sur `app` et `core` dans `build-apk.yml` et `release.yml` : tout appel à une API plus récente doit être sous un test de version.
- **Pas de picture-in-picture**, **écrans de réglages absents**, **horloge sans pile**, **date GPS fausse**, **GPS absent**, **stockage lent** : traités plus haut dans cette fiche.
- **Batterie à l'écran** cachée sur un autoradio (voir `docs/agents/interface.md`).
- APK `arm64-v8a` seulement (`abiFilters`) : MapLibre embarque du code natif.

## Android Auto : pas d'écran (décision de l'auteur)

- Une appli Car App Library (type `template`) n'apparaît dans Android Auto que si elle vient d'une source de confiance (Play Store, partage ou test interne, tous liés au compte développeur payant). « Sources inconnues » des paramètres développeur ne couvre que les applis média, messagerie et « parked » (doc Google `training/cars/testing`). Le code (écran complet, alertes par-dessus Waze) a été retiré pour alléger l'appli.
- Dans la voiture, Zenith passe par le son (Bluetooth ou Android Auto) : bips et voix sur les haut-parleurs, Waze ou Maps à l'écran. Sur le téléphone, par-dessus Waze ou Maps : la petite fenêtre.
- Voies gratuites étudiées et écartées : KingInstaller (installation enregistrée au nom du Play Store, fiable jusqu'à Android 13, souvent bloquée dès 15, plus de mise à jour automatique), applis « parked » (seulement voiture garée), root ou boîtier AAWireless en mode développeur.
- Ne pas reconstruire d'écran Android Auto sans nouvelle demande de l'auteur. Si un jour : seule la catégorie navigation donne une surface, rendue par une `Presentation` sur un écran virtuel privé avec `ViewTreeLifecycleOwner` et `ViewTreeSavedStateRegistryOwner` (voir l'historique git, commit `50e541b`).

## Non vérifié sur un téléphone

Rien ne tourne dans le conteneur. En particulier, jamais essayé sur un appareil :

- le démarrage caché jusqu'à la route (`DriveConfirm`) et l'invitation unique ;
- le téléphone gardé éveillé (effet réel sur les alertes en retard, coût en batterie) ;
- la position du réseau en secours du GPS ;
- sur un Samsung : la fenêtre de mise à jour bloquée, l'ouverture du Blocage automatique (nom exact de l'écran selon la version de One UI), l'option des 30 min, l'écran « jamais en veille » ;
- le démarrage en roulant d'un passager (barrière de 200 m, signal en retard, bouchon) et ce qu'il coûte en batterie ; le démarrage à l'allumage sur l'autoradio ;
- la notification « Zenith s'est arrêté », le remplacement d'une tuile en pleine conduite, la fenêtre « Mise à jour prête » (compte à rebours, rappels), l'installation sans confirmation dès Android 12, Zenith qui se rouvre après, l'ouverture directe de Play Protect et la fenêtre de son refus, une mise à jour refusée puis reprise, l'absence de copie vers un nouveau téléphone ;
- l'étape « Localisation coupée » et son retour par les réglages rapides ;
- les mises à jour sans forcer l'arrêt.
