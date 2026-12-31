# Fluidité : affichage, chaleur, batterie et vieux appareils

Fiche pour les agents : ce qui garde l'appli fluide et sobre, et ce qu'on allège sur un appareil trop lent, trop chaud ou à économiser. Les règles valables pour toute tâche sont dans `AGENTS.md`.

Fichiers : cœur `Fluidity.kt` (niveaux, choix, `Strain`), `FluidWatch.kt` (mesure, mémoire), `FluidReport.kt` (relevé), `ScreenRest.kt` (écran au repos), `SimpleMap.kt` et `MapSight.kt` (carte simple), `StillPicture.kt` (image fixe), tous testés ; Android `Fluid.kt`, `SimpleMap.kt`, `MapMarks.kt`, `MusicStill.kt` ; iPhone `Core/Fluid.swift` et les mêmes noms ; pont `Bridge.fluid…`, `strain…`, `rest…`, `sight…`, `simple…`, `still…`.

## À ne pas casser

- **Les fonctions qui comptent sont les mêmes partout** : alertes, voix, sons, vitesse, limite, carte, radars, île, « Ignorer », petite fenêtre, commandes de la musique, réglages. Un niveau ne touche qu'au décor.
- **On allège, on ne retire pas** (demande de l'auteur) : une image fixe à la place de la vidéo, une météo immobile à la place d'aucune. Seuls les flous, les bâtiments et le décollage disparaissent vraiment.
- **Un décor nouveau a sa place dans les niveaux** : ce qui floute, coule, masque ou bouge sans fin demande `Fluid.level` (Android) / `Fluid.shared.level` (iPhone). `flies` et `canvasShown` mêlent le réglage du conducteur et le niveau : c'est eux qu'on lit pour dessiner.
- **`base` et `level`** : `base` est le niveau de l'appareil, `level` celui du décor à cet instant (`base` allégé par la chaleur ou l'économie d'énergie). Le moteur de carte lit `base`. Le détail de la carte simple et le décor tiennent aussi compte de `MapRelief`. Le relevé distingue le niveau de départ et celui du moment.
- **En pleine conduite, la carte ne change pas de genre** : le passage de la carte en ligne à la carte simple attend la prochaine ouverture. La carte simple peut s’alléger sur place en automatique. Le décor, lui, s'allège tout de suite si le téléphone chauffe ou économise sa batterie (décision de l'auteur), en fondu.
- Un réglage dont l'effet est retiré ou figé le dit sous son nom (`LEFT_OUT`, `VIDEO_STILL`, `WEATHER_STILL`).

## Les quatre niveaux

| | Complet (`FULL`) | Allégé (`LIGHT`) | Minimal (`MINIMAL`) | Essentiel (`ESSENTIAL`) |
|---|---|---|---|---|
| Carte | en ligne, à la netteté de l'écran | en ligne, 2 pixels par dp au plus (Android) | **carte simple**, dessinée par Zenith | même carte, moins de petites rues |
| Voiture sur la carte | 30 images/s | 30 | 20 | 10 |
| Bâtiments, détail au loin sur la carte | oui | non | sans objet | sans objet |
| Flous (mots qui arrivent, pochette), halo des grands chiffres | oui | non, une ombre douce derrière l'anneau | comme allégé | comme allégé |
| Décollage dans les étoiles | au choix | non | non | non |
| Musique derrière la carte | vidéo | vidéo | **image fixe** déjà fondue | image fixe |
| Météo dessinée | oui | moitié moins de gouttes, 30 images/s | un voile et quelques gouttes **immobiles** | comme minimal |
| Ciel de l'accueil, logo, anneau de « Démarrer » | animés | ciel allégé à l'accueil, immobile derrière les réglages | immobiles | immobiles |

## Qui a quel niveau (« Automatique »)

- **Android** (`Fluidity.ofAndroid`) : minimal si le téléphone se dit à petite mémoire, a 3 Go ou moins, ou tourne sous Android 10 ou avant ; allégé sous Android 11 et 12, ou avec 4 Go ; complet sinon. La note de Google (`MEDIA_PERFORMANCE_CLASS`, 31 et plus) donne le niveau complet si la mémoire suit. L'autoradio Android 10 de l'auteur est donc minimal, sauf choix contraire.
- **iPhone** (`Fluidity.ofIphone`) : allégé pour l'iPhone 11, le SE 2 et les iPad à puce A12 ou A13 ; complet sinon (iOS 26 écarte déjà le reste). Minimal et Essentiel seulement par la mesure ou par choix.
- **Web** (`WebFluid`) démarre en Allégé si le navigateur signale au plus 2 Go de mémoire ou deux processeurs logiques, en Complet sinon. Les limitations d’accès aux capteurs de température et d’économie d’énergie restent propres au navigateur.
- **Ne pas revenir à « Android avant 15 » seul** : un bon téléphone resté sous Android 13 est rapide, un téléphone à 3 Go vendu avec Android 14 est lent.
- **La mesure** (`FrameWatch`) corrige : une fenêtre de 300 images est mauvaise si plus d'un quart sont en retard ; 7 fenêtres mauvaises sur 10 : l'appareil peine ; 3 au plus sur 24 : il suit. Android mesure deux choses, les images de l'écran (`OnFrameMetricsAvailableListener`, hors du fil principal, en retard au-delà de 34 ms) et la carte elle-même (le temps de MapLibre pour dessiner le dernier mouvement de caméra) : MapLibre dessine sur son propre fil, l'écran seul ne disait rien d'elle. iPhone mesure les intervalles entre deux images actives de la carte (`CADisplayLink` ou `TimelineView`), corrigés de la cadence demandée. Web mesure les images de l’écran et le temps de préparation et de dessin de la carte. Pendant une conduite, Zenith devant et entier : **jamais dans la petite fenêtre ni en écran partagé** (c'est l'autre appli qui rame), ni pendant que le téléphone est déjà ménagé, ni quand la carte n'a rien à dessiner.
- **En cours de conduite** (`MapRelief`) en Automatique quand `base` est Minimal, y compris sur autoradio branché. Deux séries consécutives de 60 images avec plus d’un quart de retards chacune font passer de 48 à 66 ms, puis de 66 à 100 ms avec le détail Essentiel si les retards persistent. Mesures séparées pour l’écran (plus de 34 ms) et la carte (plus de deux intervalles demandés et 16 ms). Une pause de plus de 1,5 s interrompt la série. Chaque palier redémarre la mesure. Aucun va-et-vient pendant le trajet. Le suivant repart du niveau de base. La vitesse, le GPS et les alertes restent indépendants de cette cadence.
- **La mémoire** (`FluidMemory`, une seule clé) : 2 ouvertures de suite où l'appareil peine retirent un niveau. **Le niveau du dessus est réessayé** 5 jours après, puis 10, 20 et 40 s'il échoue encore : une journée chaude ou une vieille version ne condamne pas un appareil. Une horloge fausse (autoradio sans réseau) ne décide de rien.
- **Chaleur et économie d'énergie** (`Strain`, `StrainWatch`) : tiède (Android « moderate ») → décor allégé ; très chaud (Android « severe », iPhone « serious ») ou économie d'énergie → décor minimal. Tout de suite, et le retour seulement après 2 min sans chaleur, pour que le décor n'aille pas et vienne. Les systèmes préviennent d'eux-mêmes, rien n'est demandé en boucle. Sans effet si le conducteur a choisi un niveau.
- **Réglage « Fluidité »** (page Écran, clé `fluidity`) : Automatique, Complète, Allégée, Minimale, Essentiel. Le changer efface ce qui avait été mesuré. La carte prend le nouveau niveau à la conduite suivante.

## Relevé de fluidité (`FluidReport`)

Page des réglages (Application › Relevé de fluidité) : le niveau et sa raison, la carte, le temps de lecture des routes, la mémoire, et la dernière vraie conduite d'au moins 2 min (images en retard, décors allégés, batterie). « Partager le relevé » ouvre le partage du téléphone. **Rien ne part jamais seul** (`AGENTS.md`, règle 6). C'est lui qu'il faut demander à un conducteur qui dit « ça rame » : aucune mesure ne peut être faite dans une session.

## Carte simple (`SimpleMap`)

- La carte de Zenith, dessinée avec les tuiles de routes des alertes : routes en perspective autour de la voiture, mêmes épingles, flèche, lignes et couleurs que la carte en ligne (`MapMarks`, `CarMark`, partagés). Ni noms, ni bâtiments, ni gestes.
- **Deux usages** (décision de l'auteur) : aux niveaux Minimal et Essentiel à la place de la carte en ligne, et partout **en secours** quand celle-ci n'a rien à montrer. Android : aussi quand MapLibre a fait planter l'appli deux fois (`MapGuard`).
- `MapSight` décide du secours : style refusé ou sans réponse depuis 8 s, ou aucune tuile de routes à l'endroit de la voiture. La carte en ligne continue dessous et reprend sa place dès qu'elle a de quoi.
- `RoadSketch` choisit les routes : grandes jusqu'à 1 800 m, petites rues jusqu'à 700 m, moins au cœur d'une grande ville (2 500 morceaux au plus par image). En Essentiel, les petites rues passent à 350 m et 700 morceaux au plus. Les portions presque droites signalées par `mapStraight` sont tracées d’un trait. Le réseau complet sert toujours au suivi et aux alertes. Recalcul hors du fil principal après 120 m ou au passage en Essentiel, même à l’arrêt.
- La carte dessinée de la petite fenêtre de l'iPhone utilise la même perspective (`SimpleProjection`).

## Image fixe et météo immobile

- **Image fixe** (`StillPicture`, `MusicStill`) : la pochette, douce et sombre, peinte une fois en 192 pixels de long avec son propre fondu, puis posée **sur** la carte. Une vidéo sous la carte coûte deux masques à chaque image ; là, un seul dessin. Un titre ou une alerte change l'image en 0,9 s. Elle sert aussi quand la chaleur arrête la vidéo.
- **Météo immobile** : un voile de la couleur du temps et quelques gouttes, dessinés une fois.
- **Petite fenêtre** : Android, 15 images/s pour la carte au lieu de 30 (`SMALL_WINDOW_MAP_MS`) : Waze ou Maps gardent le téléphone. iPhone avec Canvas : 24 images/s, 12 quand il chauffe ou économise sa batterie.

## Écran au repos (`ScreenRest`)

- Sur batterie (donc jamais sur un autoradio) et sans vidéo de musique, après 30 s sans rien à surveiller, un voile noir (55 % la nuit, 35 % le jour) couvre la carte et le décor, et le lecteur et les boutons pâlissent à 55 %. **La vitesse et la limite gardent toute leur lumière** : c'est la condition de l'auteur. La carte se limite à 15 images/s, ou reste à 10 en Essentiel.
- Rallumé bien avant une alerte (45 s de route, jamais moins de 1 000 m), dès qu'on dépasse la limite, dans un tunnel, et au premier appui n'importe où, qui fait aussi ce qu'il devait faire.
- Réglage « Écran au repos » (page Écran, clé `rest_screen`, activé). Le gain de batterie est réel surtout sur un écran OLED ; sur un écran LCD, il reste le confort la nuit et la carte moins dessinée.
- La démo le montre (attente de 5 s, dans ses moments calmes).

## Batterie et réveils

- **Les bips de danger n'ont d'horloge (10 fois par seconde) que pendant qu'on roule trop vite près d'un radar.** Le reste du temps, rien ne réveille le téléphone pour eux.
- **GPS, écran éteint** (Android) : une position par seconde, le rythme des alertes. Écran allumé : aussi vite que la puce sait faire, pour le grand chiffre. iPhone : c'est iOS qui donne le rythme.
- **Routes** : une copie prête à lire de chaque tuile (`TilePack`, voir `alertes.md`) évite de relire le texte à chaque conduite.

## Pour tous les appareils

- **Ce qui est long attend** `Moves.SETTLE_MS` (0,6 s) après Démarrer, Arrêter ou l'ouverture des réglages : carte, Canvas, volume, musique, petite fenêtre. La scène s'ouvre quand la carte est dessinée (`onReady`, 1,5 s au plus), les étoiles restent jusque-là. À l'arrêt, elle s'efface telle qu'elle était (`heldWhile` ; `sceneContent` sur iPhone).
- **La carte ne se redessine que si quelque chose a bougé** : position, caméra et boussole ne lui sont données que différentes (`meJson` ; `Me` et `Framing` sur iPhone), et les valeurs adoucies s'arrêtent net une fois arrivées (`ease(near)`). À l'arrêt elle ne coûte rien. La carte simple aussi (image comparée à la précédente).
- **Android, une animation ne recalcule pas l'écran** : une valeur qui bouge à chaque image se lit dans `graphicsLayer { }`, `drawBehind`, `layout` ou une lambda (`verticalFade { }`), jamais dans le corps d'un écran ; `derivedStateOf` pour un seuil.
- **Aucune boucle sans fin qu'on ne voit pas** : `pulse(on)` sur Android, `Breathing(on:)` sur iPhone. Le tunnel et la Terre n'avancent que pendant un vol, et leurs sons ne sont fabriqués que si le vol est activé.
- **60 images par seconde suffisent au ciel et à la météo**, même sur un écran à 120 (`skyFrameMs`).
- **Un masque coûte un second dessin à chaque image.** Android : `horizontalCover` (le fond par-dessus) quand il n'y a rien derrière, `scrollEdge` seulement une fois défilé. iPhone : pas de masque ni d'ombre de page entière en continu (`PortalOpening`, `pageEdge`) ; le fond de la carte est peint par-dessus elle (`MapShade`), et son masque (`DriveMapView.melt`) n'existe que quand une vidéo joue dessous.
- **iPhone, ne jamais poser ou retirer un modificateur SwiftUI autour de la carte selon une condition** : SwiftUI la prendrait pour une autre vue et rebâtirait MapLibre. Son fondu est donc un calque dans la vue elle-même.
- **Android** : `SteadyClock` fait attendre un mouvement quand le téléphone est occupé au lieu de le sauter ; `baseline-prof.txt` fait compiler le code de Zenith à l'avance.
- **Carte réduite (Android)** : `Enlarged` donne à MapLibre une densité d'écran plus basse et agrandit sa vue ; les touches suivent. Agrandir par Compose (`graphicsLayer`) décalerait les touches. Pas sur iPhone : ses vieux modèles ont déjà des écrans à 2 pixels par point.

## Non vérifié sur un téléphone

- Le gain réel sur l'autoradio Android 10 et un vieux téléphone ; la netteté de la carte réduite, la taille des icônes et la précision des gestes dessus.
- Que la mesure descende au bon moment, jamais sur un appareil rapide, et remonte.
- La chaleur et l'économie d'énergie : décor allégé en fondu, sans à-coup, puis rétabli.
- La carte simple sur autoradio branché et sur téléphone, y compris les deux paliers en automatique et le mode Essentiel forcé. Vérifier la lisibilité, la fluidité en ville dense, le passage en secours (mode avion) et le retour de la carte en ligne.
- L'image fixe et la météo immobile, en clair et en sombre, debout et couché ; l'écran au repos (assez sombre, chiffres bien lisibles, retour avant une alerte) ; ce que gagne la batterie.
