# Interface : tout ce qui se voit

Fiche pour les agents : style, écran de conduite, carte, décollage, réglages, thème, météo, petite fenêtre. Les règles valables pour toute tâche sont dans `AGENTS.md`.

Fichiers : Android `app/src/main/kotlin/zenith/app/` ; iPhone `ios/Zenith/UI/` (mêmes noms en `.swift`), `ios/Zenith/Pip/`, `ios/Zenith/Audio/`. Règles d'écran dans le cœur : `core/Cockpit.kt`, `Island.kt`, `Gauge`, `Glide.kt`, `Puck`, `Compass`, `Daylight`, `Weather.kt` (`Sky`), `TripStats`.

## À ne pas casser

- **Android et iPhone identiques** : mêmes noms, mêmes durées, mêmes couleurs, mêmes sons, mêmes textes. Toute retouche d'écran se fait des deux côtés dans le même travail.
- **Rien d'interactif n'est figé** : chaque bouton passe par `tap` (pression liquide, vibration légère).
- **Les règles d'écran vont dans `core`** (`Cockpit`, `Island`, `Sky`…) avec des tests, et valent pareil sur l'écran de conduite et dans la petite fenêtre. Ne pas les réécrire en Compose ni en Swift.
- **Couleurs par le thème** : tout écran passe par `zen` (Android) / `Zen` (iPhone), jamais un blanc ou un noir écrit en dur, sauf ce qui reste sombre exprès (voir « Thème »).
- **Paysage = dock à gauche et scène dans un panneau** (façon CarPlay). Ne pas revenir à une colonne ou un rail de boutons, ni à des boutons au milieu, ni à un lecteur posé sur la scène ou tiré du dock (« dégueulasse ») : la musique a sa page.
- **Tout l'écran suit le moment** (`Cockpit.Scene`) : ne pas figer la taille de la vitesse, du lecteur ou des boutons.
- **Aucune carte de radar dans l'écran de conduite** : c'est l'île d'alerte qui parle. **Aucun cadre le long des bords de l'écran** (les coins changent d'un téléphone à l'autre).
- **Retour dans les étoiles** : ni cercle qui se referme, ni grand trait qui rétrécit, ni éclair.
- **Animations de départ et d'arrivée désactivées par défaut** (clé `flight_fx`). Un changement de valeur par défaut passe par une nouvelle clé, pour valoir aussi sur les applis déjà installées.
- **Une description de réglage n'est jamais coupée** et s'écrit en mots simples, dans une phrase entière.
- **La carte ne fait jamais planter l'appli** : la carte simple de Zenith la remplace (`fluidite.md`).
- **Crédits « © OpenStreetMap · OpenMapTiles · OpenFreeMap » sur l'accueil** (licences), pas sur la carte.
- **Un geste est volontaire et réversible** ; rien ne bouge sous le doigt. **Toute nouveauté visible a sa place dans la démo**, sans casser les sons ni les transitions existants.

## Les goûts de l'auteur

Ce qu'il veut :

- Immersion totale : transitions partout, fondus, ressorts, « satisfaisant à utiliser ». De l'imagination sur toute l'appli, pas seulement là où il demande.
- L'allure d'iOS 27 : verre liquide, boutons qui gonflent sous le doigt, listes groupées, interrupteur et pile d'écrans d'iOS.
- Simple : un écran, une vitesse, une limite, la prochaine alerte. Chaque ajout mérite sa place.
- Le Canvas de la musique très en avant (« trop stylé », prioritaire sur la carte : « tu n'as pas besoin de voir la carte en permanence »), sauf dès qu'il y a un danger ; le fondu entre la carte et le Canvas, aussi en paysage.
- Tout dynamique : selon la vitesse et ce qui arrive, chaque chose prend la place qu'elle mérite à ce moment-là.
- Les vrais logos de Waze et de Google Maps sur leurs boutons.
- Calme pendant la recherche du GPS, puis tout va vite dès que la position est là ; l'image calée sur le son.
- Beau partout : portrait, paysage, tablette, petit écran de voiture.
- Bien réglé par défaut : un nouveau réglage arrive avec la valeur qu'il choisirait.

Ce qu'il a refusé (ne pas y revenir) :

- Une ligne ou un cadre rouge autour du téléphone ; des cartes de radar dans l'écran de conduite.
- Clochettes aiguës, clics, impacts agressifs, fins de son nettes ; un son en changeant de page.
- En paysage : boutons au milieu de l'écran, boutons larges, bloc centré qui flotte.
- Flèche à côté du texte des boutons Waze / Arrêter / Maps (« moche ») et tuiles dessinées par nous à la place des vrais logos ; icônes à côté des textes et grosses cases de chiffres sur l'accueil.
- Accueil avec un cadran « Prêt à rouler » ou une carte des radars autour (« éclaté ») ; logo à aiguille ; logo « Z ».
- Lecteur trop gros à l'arrêt (« un poil trop gros » à 164 de haut : il fait 148).
- Au décollage : cadran à graduations, satellites en rectangles, orbites dessinées, contour autour de la Terre, points verts et traits ; un sas d'une seconde puis une plongée lente (« lents, un peu cons »).
- Au retour : portail, liseré, éclair, Terre en plein écran, Terre très centrée (« bizarre »).
- Liseré et ombre de couleur autour de l'île sur Android.
- Pluie faite de traînées presque invisibles (« il faut de vraies gouttes »).
- Le geste « toucher la pochette pour inverser carte et Canvas » ; un bord net entre la carte et le Canvas.
- Petite fenêtre carrée, ou un réglage pour sa forme : elle est large (16:9), un double appui l'agrandit.
- Réglages en jargon, descriptions coupées, tout sur une seule longue page (« le bordel »).

## Style (`Style.kt` / `Style.swift`)

- **Verre** : toutes les surfaces (puces, cartes, boutons, carte Musique, dock, fenêtres, blocs des réglages) sont en verre. Android l'imite (aucune API pour flouter ce qui est derrière une vue) : `Modifier.glass`, remplissage translucide éclairé par le haut (`GlassSheen`), liseré `GlassRim` (brillant en haut à gauche, presque éteint au milieu, reflet en bas à droite). Les boutons pleins ont le même reflet par `Modifier.glass(shape, couleur)`. iPhone : le vrai verre d'iOS, voir `docs/agents/ios.md`.
- **Boutons principaux en verre teinté** : Démarrer, « C'est parti », « Réactiver », « Se connecter », « Activer », lecture / pause.
- **Pression liquide** : `Modifier.tap` (indication `LiquidPress`, pas l'onde Material), à poser **avant** `glass` pour que toute la surface bouge. Sous le doigt la surface gonfle (`lift` : 1,05 par défaut, 1,12 à 1,15 pour les petits boutons ronds, 1 pour une ligne de liste, moins de 1 pour une grande carte) et s'éclaire depuis le point touché, dans sa forme (`shape`, `PressLight` ; `PressShade` sur un bouton blanc). Relâchée, elle revient avec un rebond. Un appui long ouvre (son et vibration longue).
- **Interrupteur** : `GlassSwitch` sur Android, 64 × 28 dp, pastille 37 × 24 qui, tenue, gonfle en lentille de verre au-delà de la piste, file avec un ressort ; la piste vire au vert. iPhone : l'interrupteur d'iOS.
- **Un seul langage de mouvement** (`core/Moves`, lu par `Appear.kt` et `Moves.swift`) : cinq ressorts, et rien d'autre. `TOUCH` sous le doigt, `GLIDE` pour ce qui change de place ou de taille (jamais de rebond), `ARRIVE` pour ce qui arrive, `POP` pour un petit détail (coche, cœur, limite), `DRIFT` pour le décor. Une chose arrive toujours de la même façon : en fondu, en grandissant de 92 % à sa taille ; elle part plus vite. **Le flou d'arrivée** (`mist`) est court (`MIST_MS`, fini avant le fondu), sans ressort, jamais au départ, et réservé aux mots posés à même l'écran (heure, batterie, ligne des radars, île d'alerte) : sur un ressort, sur du verre, le lecteur ou une page, l'auteur le trouvait « buggé » et trop long. Les parties d'un écran se suivent à 40 ms (`turnMs`), jamais plus. Pas de durée ni de ressort écrits à la main dans un écran ; seules exceptions : le vol, la météo, la carte, les boucles (halo, onde).
- Le mot « Démarrer » / « Arrêter » roule ; un texte qui part garde ses derniers mots jusqu'au bout (bandeaux, puces, petite fenêtre). iPhone : « Réduire les animations » ne garde que les fondus.
- **Fluidité** : ce qui attend la fin d'un mouvement, ce qui est allégé (`Fluid.level`), la carte simple et l'**écran au repos** sont dans `docs/agents/fluidite.md`.
- **Chiffres** (vitesse, limite, distance, heure) : ronds et à chasse fixe sur les deux ; police d'iOS sur iPhone, Inter sur Android (`Digits` : seuls les chiffres sont dans l'appli, licence dans `docs/licences/`). La vitesse roule en 250 ms.
- **Pages** (réglages) : `LargeTitlePage`, grand titre façon iOS qui se range dans la barre en défilant, flèche retour sur la même ligne que le titre (« ‹ Réglages ») qui le suit dans la barre ; fond `SpaceBackdrop` (le ciel de l'accueil) ; 640 dp de large au plus, centrées (`PAGE_MAX_WIDTH`). Sous la barre, les lignes s'estompent sur 28 dp une fois la page défilée.
- **Listes groupées** : `Section` (titre gris en capitales, un seul bloc de verre), lignes `ToggleRow`, `InfoRow`, `ActionRow` (bleu), `MenuRow`, filet fin entre deux lignes, « Retirer » en rouge.
- **Entre les écrans** (`PushedScreens` ; `edgeBack` et `underneath` sur iPhone) : la pile d'iOS, aussi pour les pages des réglages. L'écran poussé arrive de la droite ; celui d'en dessous glisse d'un tiers à gauche et s'assombrit, sous une ombre fine au bord de la page ; l'inverse au retour, sans rebond. **Le geste retour tient la page sous le doigt** et la laisse revenir si on change d'avis (Android 14 et plus, quand le système envoie le geste ; iPhone : glissement vers la droite depuis n'importe où sur la page). Un glissement commencé ne touche plus aucun bouton de la page. L'écran d'autorisations laisse sa place à l'accueil en fondu.

## Sous le doigt (`UiSound`)

- **Trois règles** (goût de l'auteur) : **passer d'une page à l'autre est muet** (`OPEN`, `CLOSE` : réglages, retour, fenêtre, autre appli) ; **changer quelque chose fait un son à peine audible** (`TAP`, `ON` / `OFF`, `SUCCESS`, `LIKE` / `UNLIKE`, `PLAY` / `PAUSE`, `RECENTER`) ; **« Démarrer » et « Arrêter », les grosses actions, s'entendent** (`START` / `STOP`, les notes de l'interrupteur, 10 dB plus fort). Animations de vol activées : le vol est leur son (`SILENT`).
- Ne pas revenir au souffle des pages : « une espèce de page qui se tourne, dégueulasse ». Ni aux petits sons au niveau de « Démarrer » : « beaucoup trop forts ».
- Famille « Cabine » (`sounds/ui/`), `SoundPool` sur Android. Volume des médias (`USAGE_GAME`), jamais le volume système (muet en mode vibreur), sans focus audio. Niveau : `Loudness.buttonGain`, voir `docs/agents/son-musique.md`. Réglage « Sons des boutons » (clé `ui_sounds`, activé) ; les alertes n'en dépendent pas.
- Chaque appui donne une vibration légère du retour tactile du téléphone, son ou pas. Rien ne vibre sans un geste ou une action réussie.
- **La réponse vient une fois l'action faite** : `tap` lance d'abord l'action (`UiSound.attempt`). Une action qui échoue (appli absente, écran refusé, pas de lecteur) appelle `UiSound.failed()` : petite vibration « non » (`UiSound.refused`), sans son. Toute nouvelle action qui peut échouer l'appelle aussi. Ouvrir une autre appli sur iPhone : `UiSound.open(url)`.

## Thème (`Theme.kt` / `Theme.swift`)

- Réglage « Apparence » (clé `appearance`) : **Automatique** par défaut (suit le téléphone, en direct), Clair, Sombre. Android : `Palette`, `zen`, `ZenithTheme`, icônes de la barre suivies. iPhone : couleurs dynamiques `Zen` (mécanisme dans `docs/agents/ios.md`).
- Clair : fond gris clair iOS (#F2F2F7), verre blanc, textes noirs, ciel de l'accueil pâle (`drawSky(day)` / `drawDaySky`), carte claire (style OpenFreeMap `positron` retouché), logo encre (`ic_logo_ink`), « Démarrer » noir.
- **Restent sombres** : le décollage, le tunnel et la Terre (`WithPalette(DarkPalette)` / `.environment(\.colorScheme, .dark)`), l'île d'alerte (noire comme la Dynamic Island), l'écran de lancement. Les panneaux de limite restent blancs.
- **Nuit** (`core/Daylight`, soleil sous −6°, vérifié chaque minute) : carte et Canvas assombris (× 0,78).

## Écran de conduite, portrait (`DriveScreen`)

- De haut en bas : la carte (80 % de la hauteur, `MAP_HEIGHT`), l'anneau de vitesse avec le panneau de limite, la carte Musique, puis la barre du bas.
- **Tout suit le moment** (`Cockpit.Scene`, dans `core`, testé) :

  | Moment | Quand | Anneau (téléphone de 390) | Lecteur | Barre du bas |
  |---|---|---|---|---|
  | `STOPPED` | 5 km/h et moins, jusqu'à 15 | 118 | grand (`BIG`) | Waze · Arrêter · Maps |
  | `ROAD` | entre les deux | 164 | bandeau (`SLIM`) | Waze · Arrêter · Maps |
  | `FAST` | dès 100 km/h, jusqu'à 85 | 236 | une ligne (`MINI`) | « Arrêter » seul, petit |
  | `ALERT` | radar, tronçon ou danger (`Cockpit.alerting`) | 208, ombre douce derrière | une ligne | « Arrêter » seul, petit |

  Les écarts (5/15, 100/85) évitent que l'écran bouge dans un bouchon. Vitesse inconnue : rien ne bouge. L'anneau suit la largeur de l'écran (× largeur / 390, entre 0,85 et 1,35) et change de taille en ressort.
- **Barre du bas** (`ActionBar`) : une seule capsule de verre, 560 de large au plus. Accueil : 68 de haut, « Démarrer » en pastille blanche et le bouton Réglages rond au bout. Conduite : 56 de haut, l'appli de gauche, un filet, « Arrêter », un filet, l'appli de droite (icône de l'appli et son nom). Vite ou en alerte : elle se resserre à 42 % de la largeur et 42 de haut, « Arrêter » seul. « Arrêter » est écrit en rouge doux (#FF6961), partout.
- **Icônes de Waze et de Maps** : les vraies. Android demande l'icône de l'appli installée au téléphone et en dessine les deux couches plein cadre, à la taille exacte (`NavApp.icon`) : le masque rond du lanceur la rendait petite et crénelée. Rien n'est copié dans Zenith ; iPhone : voir `docs/agents/ios.md`. Icône introuvable : le nom seul (barre) ou une tuile de couleur à flèche (dock).
- **Barre d'état cachée pendant toute la conduite** (`ImmersiveBars` / `immersiveBars`, de « Démarrer » au retour à l'accueil), sa place gardée : rien ne saute. À l'accueil, la barre du téléphone reste.
- **Heure** en haut à gauche (`Clock` / `ClockLabel`, 16 pt demi-gras, chasse fixe, à la minute). **Batterie** en haut à droite, à la hauteur de l'heure, à droite de la caméra (`BatteryCorner` / `batteryCorner`) : pourcentage et petite pile, verte en charge, rouge à 20 % et moins ; cachée sur un autoradio. iPhone : la pile sans le chiffre (voir `docs/agents/ios.md`).
- **Puces** (GPS faible, tunnel, itinéraire de contrôle, démo…) empilées sous l'heure, collées au coin haut gauche. « Voiture radar possible » remplace la puce de l'itinéraire et celle du GPS tant qu'elle est là. Heure, batterie et puces s'effacent quand l'île sort.
- Sur tablette, la colonne fait 640 dp au plus, centrée.

## Écran de conduite, paysage (téléphone couché, tablette, écran de voiture)

Le portrait couché, sur le modèle de CarPlay. Constantes dans `DriveScreen.kt`, mêmes valeurs en Swift.

- **Dock à gauche**, 96 dp/pt (`DOCK_WIDTH` / `dockWidth`). En conduite, de haut en bas : l'heure, la batterie dessous, des **tuiles** carrées (Waze et Maps : leur vraie icône, leur nom dessous ; musique : la pochette, et dessous une petite capsule « titre suivant », `DockNext`), et **Arrêter en bas** : c'est la barre de l'accueil (`ActionBar`, `docked`), qui se resserre jusqu'au pied du dock. À l'accueil, pas de dock. Tuiles de 44 à 64 selon la hauteur ; elles arrivent une à une après l'atterrissage. Vite ou en alerte, Waze et Maps se replient, la pochette remonte et « Arrêter » se resserre (42 de haut).
- **Pas de lecteur sur la scène : la musique a sa page** (`MusicPage`). Un appui sur la pochette du dock l'ouvre (anneau blanc autour de la tuile) : le Canvas prend tout le panneau (`whole`), la carte, la météo, l'anneau et les puces s'effacent ; par-dessus, « ‹ Carte » en haut à gauche, la vitesse et le panneau de limite en petit en haut à droite, et en bas le titre (28), l'artiste, le cœur, la barre de lecture et précédent / lecture (64) / suivant. « ‹ Carte » ou un second appui sur la pochette revient à la carte. Elle se ferme seule dès qu'une alerte arrive, sans musique, à l'arrêt de la conduite ou si l'écran passe en portrait. Pendant une alerte la pochette ne l'ouvre pas (bouton muet, petite vibration « non »). Rien ne joue : tuile « Musique » à note, qui ouvre l'appli de musique.
- **La scène dans un panneau** aux coins arrondis (rayon 28, à 8 des bords, liseré fin ; `PANEL_RADIUS`, `PANEL_GAP`). Dedans : **la carte près du dock** (66 % du panneau, `LAND_MAP_WIDTH` ; voiture à 30 % de la largeur, `LAND_CAR_X`), fondue dans **le Canvas à droite** (62 % du panneau, 85 % en mode musique : `LAND_CANVAS_WIDTH`, `LAND_CANVAS_WIDE`), et **la vitesse par-dessus le Canvas** (voir ci-dessous). Puces en haut à gauche du panneau.
- **Le paysage suit le moment comme le portrait** (mêmes seuils, `Cockpit.Scene.ringAcross` et `roomAcross`) : l'anneau fait 55 % de la plus grande taille possible à l'arrêt, 76 % sur la route, 90 % en alerte (avec l'ombre douce), 100 % vite (400 au plus), et glisse du bord droit vers le milieu en grandissant. À l'arrêt, la carte et le Canvas ont donc la place.
- Les fondus sont ceux du portrait, retournés : le masque de la carte (`LandMapAlone`, `LandMapOverCanvas`, `LandMapInMusicMode`) et celui du Canvas (`LandBackdropMask`, `LandBackdropMaskFocus`) sont l'inverse l'un de l'autre, point pour point à l'écran, pour qu'ils s'additionnent sans bande sombre.
- iPhone : le panneau va jusqu'au bord droit (8 pt), sous l'encoche s'il le faut. Android respecte la barre de navigation.

## Vitesse et limite

- **Anneau de vitesse** (`SpeedRing`, `core/Gauge`) : arc de 270° ouvert en bas, rempli à la couleur de la vitesse, repère de la limite qui se recale avec un ressort, panneau de limite dans l'ouverture.
- Le grand chiffre vient de `DriveState.liveSpeed` (voir `docs/agents/conduite.md`). Sans position (« GPS perdu »), la vitesse disparaît au lieu de rester figée.
- **Limite devinée** (`LimitSource.AREA`, ou déduite de la classe) : anneau gris autour du panneau.
- **Goutte sur le panneau** : quand la règle de pluie a baissé la limite (`DriveSnapshot.rainLowered`), une goutte bleue (flocon s'il neige) se pose sur l'épaule du panneau ; seulement là où la pluie baisse la limite (130, 110, 90).

## Île d'alerte (`AlertIsland`, règles dans `core/Island.kt`)

- **Voix coupée** : l'île dit 4 s pourquoi un son vient de sonner (`NOTE`, une cloche et une phrase courte), voir `alertes.md`, « Un son sans la voix ».
- Une île noire sort de la caméra et dit ce qui compte : approche (genre, distance, barre orange, petit panneau ; « sens non vérifié » s'il n'est pas connu), « Ralentis » (grand, rouge, « 18 km/h au-dessus »), tronçon (moyenne, reste), « Radar passé » 2,5 s (vert, rouge si flash probable), danger de la route (`HAZARD`, jaune, compacte, après les radars).
- **« Ignorer »** : pastille noire de 136 × 48 juste sous l'île d'un radar, sur la carte. Touchée, l'île devient « Radar ignoré » avec « Annuler » 5 s (`IGNORED`). Règles : `alertes.md`, « Ignorer un radar ».
- **Au repos, toujours là** (portrait) : vitesse à gauche de la caméra ; à droite le prochain radar, sinon la limite. Comme la Dynamic Island devant Waze ; heure et batterie restent à côté. Seulement autour d'une caméra au milieu.
- iPhone : elle naît sur la Dynamic Island, même noir (`ios.md`). Android : elle naît du vrai trou de la caméra (`islandCamera` : contour exact dès Android 12, sinon les bornes du système, qui partent du bord), aux tailles de l'iPhone (37 de haut au repos, `Island.restHeight`), aucun mot sous le trou ; sans trou centré, en haut au milieu. **En paysage**, elle se pose en haut du panneau, sur la carte, à gauche de la vitesse (`Cockpit.mapRoomAcross`) : au milieu, elle couvrait le compteur.
- Finition Android : noir pur, sans trait, reflet ni lumière dessous (ils trahissaient le trou de la caméra). Grandie, ses coins restent dans ceux de l'écran (`cornerSafeTop` ; rayon supposé de 32 dp avant Android 12).
- **Trop vite près d'un radar** : en plus de « Ralentis », une lumière rouge douce respire depuis l'île (`DangerGlow`, dégradé radial, 0,9 s par battement), sans trait.
- **Radar passé** (`RadarPassWave`) : une bande de lumière balaie l'écran de haut en bas, comme sous un portique, verte (rouge si le radar aurait flashé) ; pareil en fin de tronçon.
- Le prochain radar reste visible sur la carte (épingle). Les itinéraires de contrôle n'ont pas d'île : puce « Itinéraire de contrôle · 12 km ».

## Carte (`DriveMap`)

- MapLibre, tuiles vectorielles OpenFreeMap (gratuites, sans clé) : style `dark` retouché (fond noir pour le fondu) ou `positron` retouché en clair ; rechargé quand l'apparence change. Bibliothèque et garde-fous de plantage : `docs/agents/conduite.md`.
- **Caméra** : voiture à 45 % de la hauteur de la carte (`carAt`), plus bas de 5 % au plus à grande vitesse. Inclinaison de 38° en ville à 48° sur autoroute, moins quand la vue dézoome pour un radar lointain. Zoom entre 12,5 et 17 : il dézoome avec la vitesse et, au besoin, pour cadrer le prochain radar de la route (jusqu'à 4 km). Zoom lissé (0,9 s), cap lissé (0,7 s au pas, 0,25 s dès 50 km/h : le cap GPS tremble à basse vitesse), changements de pose en fondu sur 2 s.
- **Regarder ailleurs** : on peut glisser et pincer ; la carte se recadre seule 5 s après la fin du geste (`LOOK_AROUND_MS`, élan compris), ou tout de suite d'un appui. Le retour est un vol de 0,9 s, pas un saut.
- **Position fluide** (`core/Glide.kt`) : entre deux points GPS, la flèche et la caméra avancent à la vitesse de la voiture **sur** la route suivie (hors route, à plus de 30 m du tracé, tout droit selon le cap), 1,8 s au plus. Au point suivant, l'écart fond à la moitié de la vitesse de la voiture au plus : le point ralentit au lieu de reculer ; au-delà de 60 m, saut direct. Sous 5 km/h il ne bouge pas, sauf si le GPS le met à plus de 8 m. Ne pas repartir de la position brute du GPS sur une route : le point partait sur le côté à chaque réception. Même calcul dans la petite fenêtre de l'iPhone et la carte simple. Carte redessinée environ 30 fois par seconde.
- **Flèche ou point** (`core/Puck.look`, `core/Compass.facing`) : en roulant, une flèche posée à plat sur la route (dès 8 km/h). À l'arrêt ou tant que le sens de la marche n'est pas connu (sous 4 km/h ; entre les deux, rien ne change) : un point bleu cerclé de blanc avec un faisceau de 60° vers où regarde le téléphone (à plat : son haut ; debout sur un support : son dos). Passage en fondu de 0,25 s. La boussole (`PhoneHeading.kt`, capteur de rotation, nord vrai ; iPhone : `trueHeading`) ne tourne que quand le point est affiché sur un écran visible, jamais dans la petite fenêtre ; sans boussole (autoradio), le point seul.
- **Dernière position** : à « Démarrer », la carte s'ouvre à la dernière position connue du téléphone (moins de 24 h, `Puck.lastKnownUsable`), en point pâle, effacé au premier vrai point (`DriveState.lastKnown` / `DriveModel.lastKnown`). Pour l'image seulement, jamais pour les alertes.
- **Radars** : des épingles debout sur la route (`radarPin`) : panneau de limite blanc cerclé de la couleur du radar, chiffre noir, ou petite caméra sans limite ; pointe jusqu'à la route, ombre douce, lueur couchée dessous. Celui de l'alerte est un tiers plus grand et devant. Images dessinées une fois par couleur, limite et état. La limite montrée est celle du conducteur (`SpeedRules.radarLimit` : 110 pour un radar à 130 sous la pluie ou en jeune permis), aussi en petite fenêtre.
- **Lignes** : route suivie en surbrillance bleue (le chemin probable) ; itinéraire de contrôle en orange pointillé ; routes des voitures radar à cette heure, à moins de 3 km, en orange plein, large et translucide (7 px, opacité 0,38), sous la route suivie (calque `patrols`, `DriveState.nearbyPatrols`, recalculé toutes les 3 s). Ce n'est pas du trafic.
- En petite fenêtre l'activité est en pause mais visible : la carte ne suit que start / stop du cycle de vie, une `MapView` en pause se figerait.

## Carte et Canvas

- Le fond musical (`MusicBackdrop` dans `MediaBar.kt`) est à l'échelle de l'écran : le Canvas Spotify, sinon la pochette floutée (copie de 24 px agrandie, plus un flou). Il couvre tout l'écran mais son masque (`BackdropMask`) ne le montre qu'à partir de 20 % de la hauteur. Au niveau minimal : une image fixe **sur** la carte (`MusicStill`, `fluidite.md`).
- **Sans musique**, la carte se fond dans le fond à 62 % de l'écran (`mapAlone`). **Avec musique**, le Canvas est **sous** la carte, qui s'efface par un masque d'opacité (`verticalFade`, `MapOverCanvas` : moitié-moitié vers le milieu de l'écran, puis une longue traîne pâle où l'on devine encore des routes).
- Luminosité : Canvas à pleine opacité (0,45 pendant une alerte), pochette à 0,62, voile noir 0,12 → 0,24 → 0,58 du haut vers le bas. Pendant une alerte, la carte et la vitesse restent les héros.
- **Mode musique selon la vitesse** (`Cockpit`) : lent ou arrêté, le Canvas monte et la carte ne garde que le haut (`MapInMusicMode`, haut du Canvas en long fondu : `BackdropMaskFocus`). Entier sous 8 km/h (`MUSIC_FULL_UNDER_KMH`), plus rien dès 40 km/h (`MUSIC_NONE_FROM_KMH`), en courbe douce entre les deux, animé lentement.
- **« Musique en avant »** (page Musique, clé `canvas_first`, **activé par défaut**) : le Canvas garde au moins 70 % de son mode musique même à pleine vitesse (`Cockpit.MUSIC_ON_ROAD`). Désactivé : plus rien dès 40 km/h.
- Dans tous les cas, un radar, un tronçon ou un danger rendent toute la carte (`Cockpit.alerting`), puis la musique revient. Même règle dans la petite fenêtre (`MeltStopsSlow`).
- Toucher la carte Musique hors de ses boutons ouvre le lecteur (détail des gestes : `docs/agents/son-musique.md`).

## Décollage et retour (`Warp`, `Globe`, `WarpSound`)

Réglage « Animations de départ et d'arrivée » (section Écran, clé `flight_fx`, **désactivé par défaut** ; l'ancienne clé `flight` est oubliée).

- **Désactivé** : ni tunnel, ni Terre, ni sons du vol, la musique n'est pas touchée. La conduite est « atterrie » d'emblée (`landed`), la carte s'ouvre sur les étoiles dès la première position. À l'arrêt, pas de retour dans les étoiles (`comingHome` faux) : la scène s'efface et l'accueil revient tout de suite, avec le résumé du trajet (iOS : `reachedMap`).
- **Activé, le départ** : à l'accueil un ciel d'étoiles dérive derrière le logo. « Démarrer » : le logo file vers le spectateur, un tube d'étoiles se forme (1,2 s, `TUNNEL_MS`) et accélère sur 5 s, plus vite à chaque satellite. Au cœur du tunnel (`HEART_Y`, 42 % de la hauteur), **la Terre** : continents en points lumineux (masque terre / mer de 2,5° embarqué en texte), océan sombre avec le reflet du soleil, halo d'atmosphère large et doux sans trait au bord, ombre douce côté nuit, lumières des villes. Les satellites sont de petits satellites (corps, panneaux bleus) ; à chacun, un lien bleu courbe se trace vers une balise sur la position du conducteur (la France tant qu'elle n'est pas connue, `Globe.aimAt`), avec un « tac » doux.
- **Légende** sous le globe (à 0,55 s), en texte seul qui roule : « Contact des satellites… » → « Triangulation · 2 sur 4 » → « Position verrouillée » ; quatre voyants ; sans aucun point après une minute, « GPS introuvable » (ou « Localisation désactivée ») et « Pas d'alerte tant que la position manque » ; une note douce par satellite (mi, sol#, si, puis accord de mi).
- **Fin de la recherche** : au premier point avec vitesse fiable, ou 15 s après un point sans vitesse (`WEAK_FIX_WAIT_MS`) ; vol d'au moins 2 s (`MIN_FLIGHT_MS`). **Le vol attend les routes** : le tunnel continue tant que les tuiles autour de la position ne sont pas chargées (`DataStatus.roadsReady`), avec « Chargement des routes… », 20 s au plus (`ROADS_WAIT_MS`). La démo n'attend pas ; ses satellites sont simulés (un toutes les 0,65 s).
- **Le saut** : 250 ms (`HOLD_MS`) où « Position verrouillée » s'affiche et un anneau part de la balise, puis 0,95 s (`DIVE_MS`) : la légende file vers le spectateur (`onDive`), la Terre fonce sur la position jusqu'à remplir l'écran, éclair à 66 % du saut (`JUMP_IMPACT_MS`), boum (`onLanded`). La scène, construite pendant le vol, s'ouvre en **portail** circulaire depuis le cœur en 0,5 s (`PORTAL_MS`), en dézoomant (1,35 → 1) avec une onde de choc ; la vitesse arrive en zoom à ressort, la musique et les raccourcis à 0,2 et 0,35 s.
- **La Terre vise par le plus court chemin** (`Globe.wrap`, ressort qui garde sa vitesse, `Globe.step(aim, firm)`) : sinon une position à l'est de la cible lui fait faire un tour complet avant le zoom.
- **Sons** (synthétisés) : moteurs 1,5 s (`ENGAGE_MS`), bourdonnement en boucle éteint en fondu au verrouillage, puis un seul son pour verrouillage, saut et boum (note grave qui monte d'une octave, ruée, boum rond, accord chaud qui s'éteint lentement).
- **L'image suit le son** : chaque son du saut et du retour est une piste neuve ; son horodatage (`AudioTimestamp`, `WarpSound.heardAt`) dit quand le premier échantillon sort vraiment, Bluetooth compris (350 ms au plus). L'horloge de l'image part de là et ne recule jamais ; le retard est absorbé par le temps du verrouillage.
- **Ouvert en pleine conduite** : directement la carte. Seul un écran ouvert pendant une conduite déjà en cours saute le vol (`openedMidDrive`) : la démo, dont le premier point arrive en quelques millisecondes, ne doit pas le sauter.
- **Le retour** (à l'arrêt d'une conduite arrivée sur la carte), 1,3 s (`HOMECOMING_MS`), le décollage à l'envers : la scène recule et s'efface en 0,4 s (`CLOSE_MS`) ; les étoiles refluent vers le cœur, de plus en plus lentement ; la Terre, toujours en rotation, part en courbe vers le haut à droite, rapetisse en 0,8 s (`RECEDE_MS`) et devient un point de lumière qui s'éteint. L'accueil revient du côté du spectateur (zoom 2,4 → 1, léger rebond) **pendant** que la Terre s'éteint (dès 0,4 s), ses boutons à 0,55–0,65 s, le résumé à 0,8 s. Son : souffle doux qui descend et accord chaud (`homecomingWave`). Vol coupé avant la carte : seul le tunnel ralentit.
- La musique pendant le vol : `docs/agents/son-musique.md`.

## Accueil, résumé, fenêtres

- **Accueil** : le logo en grand, qui respire (tailles : `core/HomeLayout` ; halo rouge qui s'épanouit à l'ouverture et après une conduite, pas en revenant des réglages), « Zenith », une seule ligne « 9 318 radars · à jour à 15:35 » (point vert sous 24 h, orange au-delà ; le nombre défile en comptant à l'ouverture), et en bas la barre de verre : « Démarrer » en pastille blanche, qui émet de temps en temps une onde lumineuse, et le bouton Réglages rond à côté ; dessous, les crédits (complets dans les réglages). Pas d'icône à côté des textes. **Couché ou sur tablette couchée** (`AcrossHome` / `home(landscape:)`) : tout l'écran sert, sans dock. À gauche, en bas, « Zenith » en très grand, la ligne des radars, puis la même barre Démarrer + Réglages (280 à 440 de large) ; à droite, l'arc du logo en très grand ; les crédits en bas à droite. Après une conduite, le résumé du trajet se place au-dessus de la barre (téléphone couché : à la place de la ligne des radars). Ne pas revenir au dock ni au bloc centré.
- **Résumé du trajet** (`core/TripStats`) : à l'arrêt, une carte « Trajet terminé · 23 km · 32 min · 4 radars passés · 92 km/h au plus », 9 s ou jusqu'à un appui.
- **Fenêtres de verre sur l'accueil** (`GlassWindow`, la même pour toutes ; toujours au milieu, presque opaque pour couvrir le logo), jamais pendant une conduite ni l'une sur l'autre : Nouveautés, `UpdateWindow`, `UpdateBlockedWindow`, `AutoStartInviteWindow`. Leur logique : `docs/agents/conduite.md`.
- **Premier lancement** (`Welcome` / `WelcomeView`) : une page par autorisation, qui glisse et **présente l'appli** (demande de l'auteur) : une petite scène animée de ce qu'elle débloque (`WelcomeScene`), à la couleur de l'étape comme le ciel ; accordée, le disque passe au vert. Un seul gros bouton en bas. Couché : dessin à gauche, mots à droite.
- **Démo cachée** : appui long sur le logo de l'accueil ; puce « Démo » à l'écran. Contenu du trajet : `docs/agents/alertes.md`.

## Réglages (`SettingsScreen` / `SettingsView`)

- **Comme l'app Réglages d'iOS** : un menu (carte d'état en tête : radars, date de la base, « À jour » ; puis trois groupes : Apparence, Son et voix, Ce qui est annoncé, Limites de vitesse · Écran, Musique, En voiture · Application ; « Petite fenêtre » en plus sur iPhone, pour son ouverture automatique et l'Activité en direct). Chaque ligne a sa tuile de couleur, sa valeur en gris (« Automatique », « Radars + 5 »…) et un chevron.
- Une **sous-page** par catégorie (`SettingsPage`, `MenuRow`), poussée depuis la droite ; retour par le bouton rond en verre à chevron, le geste retour d'Android ou un glissement vers la droite sur iPhone. Une page peut en ouvrir une autre (`parent`), dont le retour revient à elle : « Son et voix » ouvre « Sortie du son » (Android), « Écran » ouvre « Fluidité », « En voiture » ouvre « Démarrer avec ta voiture » (iPhone), « Application » ouvre « Relevé de fluidité » et « Entraînement au permis ».
- **Deux colonnes dès 840 dp/pt de large** (tablette, téléphone couché ; `COLUMNS_MIN_WIDTH`) : le menu à gauche sur 392, ou 340 sur un écran bas (`COLUMNS_LOW_HEIGHT`), la page choisie à droite, 640 au plus. **Lisible de loin** : fond uni, les deux titres (28) sur la même ligne et toujours visibles, descriptions plus grandes (15 au lieu de 14) en gris clair, menu sans carte d'état ni chevrons, ligne choisie en bleu d'accent. Une page ouverte depuis une autre a son bouton retour vers elle ; le retour quitte les réglages. En repassant en étroit, la catégorie choisie reste ouverte.
- **Pages courtes et triées** (demande de l'auteur) : de petits groupes titrés (Voix, Volume, Boutons…), une description d'une ligne ou deux, un bouton en pastille à droite (`PillRow`) plutôt qu'une ligne d'explication et une ligne d'action. **Un choix entre plusieurs options a sa propre page**, sa valeur en gris sur la ligne qui l'ouvre : jamais de gros bloc de choix au bas d'une page.
- **Mots simples**, sans jargon (pas de « marge déduite », « Open-Meteo »). Le reste va en pied de groupe, court. Une description n'est jamais coupée ni rétrécie. Mêmes textes sur Android et iOS.
- La ligne « Météo à l'écran » dit le dernier relevé (« Pluie · relevé à 18:42 ») ou pourquoi il n'y en a pas.
- Ne pas nommer l'objet des réglages `Settings` sur Android (conflit avec `android.provider.Settings`) : `UserSettings`.

## Météo à l'écran (`WeatherLayer`, `SkyWatch`, règles `Sky` dans `core/Weather.kt`)

- Pluie, neige, orage (pluie forte et éclairs lointains doux, jamais pendant une alerte), brouillard (bancs pâles qui glissent). Image seule, aucun son. Réglage « Météo à l'écran » (clé `weather_fx`, activé).
- Règles dans le cœur : `Sky.of` (genre par code WMO, force par code et eau mesurée) ; `Sky.strength` (une alerte ou un tronçon la repousse à 35 %, le mode musique à 40 %). Densité et lumière suivent la **racine** de la force : une pluie légère se voit d'un coup d'œil.
- Relevée dès l'ouverture à la dernière position connue (`SkyWatch`, au plus toutes les 10 min), puis à chaque relevé de la conduite (la requête de la pluie automatique, faite aussi si celle-ci est coupée).
- Dessinée **sur la carte seulement**, avec le masque de la carte au-dessus du Canvas : jamais sur le Canvas, la vitesse ni les boutons. À l'accueil : sur les étoiles, fondue avant « Démarrer », pas dans le tunnel. En petite fenêtre aussi, avec moins de particules (`areaShare`). Au niveau minimal : un voile et quelques gouttes immobiles.
- **Pluie** : traînées fines en profondeur (lointaines courtes et pâles, proches longues et claires) qui penchent et accélèrent avec la vitesse ; sur la vitre, une buée de gouttelettes et de vraies gouttes (`drops`), lues comme des lentilles d'eau, dont certaines glissent en laissant une traînée de perles, puis sèchent.
- **Neige** en profondeur : flocons lointains nets, moyens avec halo, quelques-uns très proches, gros et flous ; certains à six branches qui tournent.
- La démo passe par chaque temps (45 s chacun, `SkyWatch.demo`), à l'écran seulement : ses limites et ses annonces restent celles d'une route sèche.
- Méthode : régler le rendu sur un aperçu en JS (Playwright) avant de le porter.

## Petite fenêtre, Android (`PipScreen`)

- Zenith en miniature : la carte remplit toute la fenêtre, voiture au milieu (voilée, plus vers le bas), pastille du prochain radar en haut, grosse vitesse et panneau de limite en bas, cadre rouge qui pulse si trop vite près d'un radar (la fenêtre a des coins connus : c'est le seul endroit où un cadre reste). Tailles proportionnelles à la fenêtre (unité = 1 % du petit côté). Claire ou sombre comme l'appli (`ZenithTheme`), sur les deux téléphones ; en clair, la pastille a un liseré.
- **Taille** : large (16:9), agrandie par un double appui, voir `docs/agents/conduite.md`.
- **Canvas** : il remplit la fenêtre **derrière** la carte, qui reste entière en haut et devient à peine transparente vers le bas (`MeltStops` ; plus à basse vitesse, `MeltStopsSlow`). Il n'apparaît qu'à sa première image, plus discret pendant une alerte, sans jamais couvrir une route.
- **Un seul lecteur vidéo à la fois** : passer en petite fenêtre retire l'écran de conduite (lecteur libéré) avant de créer celui de la fenêtre.
- Itinéraires de contrôle et routes des voitures radar y sont dessinés comme sur la carte.
- Ouverture, fermeture en fin de conduite, superposition : `docs/agents/conduite.md`. Petite fenêtre de l'iPhone : `docs/agents/ios.md`.

## Écran de lancement et logo

- Thème `Theme.Zenith` noir, logo sur fond sombre (Android 12+).
- **Logo « Arc »** : un seul trait épais, l'arc d'un cadran ouvert en bas (270°), blanc (encre en clair) sur les deux premiers tiers, un vide, puis la zone rouge (#FF3B30) ; ni aiguille ni moyeu. Sur une case de 100 : centre 50,50, rayon 30, trait 10, bouts ronds, angle = 135° + 270° × t, encre de t = 0 à 0,66, rouge de 0,82 à 1. Android : `ic_logo_foreground`, `ic_logo_ink` (clair), `ic_logo_monochrome` et `ic_notification` (une couleur : le vide seul marque la zone). iPhone : `ZenithLogo`, le widget, `icon-1024.png` et `LaunchLogo`.
- Icône adaptative : rayon 22, trait 7,5, centre 54,54, le même que le cercle du lanceur. Ne pas le redescendre (57) : l'auteur le voyait mal placé dans le cercle. Vérifier tout changement par un rendu (Playwright) dans un masque rond et un carré arrondi.

## Pièges

- **Compose, ligne titre + étiquette** : dans une `Row`, un long titre prend toute la largeur et l'étiquette se replie lettre par lettre. Titre en `weight(1f, fill = false)`, étiquette `maxLines = 1, softWrap = false`.
- **`AndroidView` n'appelle sa fabrique qu'une fois** : `CanvasVideo` est sous `key(file)`, sinon l'ancienne `TextureView` reste branchée sur un lecteur libéré.
- **Android 10** (autoradio de l'auteur) : toute API plus récente passe par un test de version (`RoundedCorner` et flou Android 12+, retours tactiles Android 14+) ; la CI le refuse sinon.

## Non vérifié sur un téléphone

Rien ne tourne dans le conteneur ; le Swift n'est compilé que par `ios.yml`. À faire confirmer par l'auteur :

- Vu sur images seulement : accueil (debout, couché, tablette) et barre du bas qui glisse vers le dock, page tenue sous le doigt au retour, logo Arc, écran qui suit le moment (tailles, passages, bouchons), lecteur en trois formes, page Musique et « suivant » du dock en paysage, vraies icônes de Waze et de Maps, réglages en deux colonnes.
- Thème clair et automatique, réglages en menu, heure et batterie, verre et interrupteur sur Android.
- Départ et arrivée raccourcis, boum calé sur l'éclair (haut-parleur et Bluetooth), fluidité du globe.
- Position fluide entre deux points : le point reste sur la route, sans partir sur le côté ni reculer (batterie aussi), caméra selon la vitesse, épingles des radars.
- Point bleu et faisceau : son sens, téléphone debout sur un support, surtout sur iPhone.
- Météo à l'écran et goutte sur le panneau ; île sur Android (coins, trou de caméra selon le modèle), lumière rouge ; icône dans le tiroir.
- « Musique en avant », aussi en petite fenêtre ; petite fenêtre large avec le Canvas en fond, et en thème clair ; flou d'arrivée raccourci ; Démarrer, Arrêter et réglages sans saccade ; chiffres et icônes d'Android ; geste retour sur iPhone qui ne bascule plus un réglage.
