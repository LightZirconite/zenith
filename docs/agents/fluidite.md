# Fluidité : vitesse de l'affichage et vieux appareils

Fiche pour les agents : ce qui garde l'appli fluide, et ce qu'on retire sur un appareil trop lent. Les règles valables pour toute tâche sont dans `AGENTS.md`.

Fichiers : cœur `core/Fluidity.kt` (niveaux, choix, `FrameWatch`, testés) ; Android `Fluid.kt` ; iPhone `Core/Fluid.swift` ; pont `Bridge.fluidity…` et `FluidLevel` (`Views.kt`).

## À ne pas casser

- **Les fonctions qui comptent sont les mêmes partout** : alertes, voix, sons, vitesse, limite, carte, radars, île, « Ignorer », petite fenêtre, commandes de la musique, réglages. Un niveau ne retire que du décor.
- **Un décor nouveau a sa place dans les niveaux** : ce qui floute, coule, masque ou bouge sans fin demande `Fluid.level` (Android) / `Fluid.shared.level` (iPhone). Le réglage du conducteur se lit par `flies`, `skyDrawn`, `canvasShown`, jamais directement par `flight`, `weatherFx`, `spotifyCanvas` pour dessiner.
- **Rien ne change en pleine conduite** : un appareil vu trop lent descend d'un niveau à la prochaine ouverture seulement.
- Un réglage dont l'effet est retiré le dit sous son nom (`LEFT_OUT`).

## Les trois niveaux

| | Complet (`FULL`) | Allégé (`LIGHT`) | Minimal (`MINIMAL`) |
|---|---|---|---|
| Netteté de la carte (Android) | celle de l'écran | 2 pixels par dp au plus | 1,5 pixel par dp au plus |
| Voiture sur la carte | 30 images/s | 30 | 20 |
| Bâtiments, détail au loin sur la carte | oui | non | non |
| Flous (mots qui arrivent, pochette), halo des grands chiffres | oui | non, une ombre douce derrière l'anneau | comme allégé |
| Décollage dans les étoiles | au choix | non | non |
| Vidéo ou pochette derrière la carte | oui | oui | non (la pochette reste sur la page Musique, en paysage) |
| Météo dessinée | oui | moitié moins de gouttes, 30 images/s | non (la pluie baisse toujours les limites) |
| Ciel de l'accueil, logo, anneau de « Démarrer » | animés | ciel allégé à l'accueil, immobile derrière les réglages | immobiles |

## Qui a quel niveau (« Automatique »)

- **Android** (`Fluidity.ofAndroid`) : minimal si le téléphone se dit à petite mémoire, a 3 Go ou moins, ou tourne sous Android 10 ou avant ; allégé sous Android 11 et 12, ou avec 4 Go ; complet sinon. La note de Google (`MEDIA_PERFORMANCE_CLASS`, 31 et plus) donne le niveau complet si la mémoire suit. L'autoradio Android 10 de l'auteur est donc minimal, sauf choix contraire.
- **iPhone** (`Fluidity.ofIphone`) : allégé pour l'iPhone 11, le SE 2 et les iPad à puce A12 ou A13 ; complet sinon (iOS 26 écarte déjà le reste). Minimal seulement par la mesure ou par choix.
- **Ne pas revenir à « Android avant 15 » seul** : un bon téléphone resté sous Android 13 est rapide, un téléphone à 3 Go vendu avec Android 14 est lent.
- **La mesure** (`FrameWatch`) corrige : une fenêtre de 300 images est mauvaise si plus d'un quart ont pris plus de 34 ms ; 7 fenêtres mauvaises sur 10, dans 2 ouvertures de l'appli, retirent un niveau. Android lit les temps d'image de la fenêtre (`OnFrameMetricsAvailableListener`, hors du fil principal) ; l'iPhone, le retard de l'horloge de la carte (`CADisplayLink`), donc pendant une conduite seulement.
- **Réglage « Fluidité »** (page Écran, clé `fluidity`) : Automatique, Complète, Allégée, Minimale. Le changer efface ce qui avait été mesuré. La carte prend le nouveau niveau à la conduite suivante.

## Pour tous les appareils

- **Ce qui est long attend** `Moves.SETTLE_MS` (0,6 s) après Démarrer, Arrêter ou l'ouverture des réglages : carte, Canvas, volume, musique, petite fenêtre. La scène s'ouvre quand la carte est dessinée (`onReady`, 1,5 s au plus), les étoiles restent jusque-là. À l'arrêt, elle s'efface telle qu'elle était (`heldWhile` ; `sceneContent` sur iPhone).
- **La carte ne se redessine que si quelque chose a bougé** : position, caméra et boussole ne lui sont données que différentes (`meJson` ; `Me` et `Framing` sur iPhone), et les valeurs adoucies s'arrêtent net une fois arrivées (`ease(near)`). À l'arrêt elle ne coûte rien.
- **Android, une animation ne recalcule pas l'écran** : une valeur qui bouge à chaque image se lit dans `graphicsLayer { }`, `drawBehind`, `layout` ou une lambda (`verticalFade { }`), jamais dans le corps d'un écran ; `derivedStateOf` pour un seuil.
- **Aucune boucle sans fin qu'on ne voit pas** : `pulse(on)` sur Android, `Breathing(on:)` sur iPhone. Le tunnel et la Terre n'avancent que pendant un vol, et leurs sons ne sont fabriqués que si le vol est activé.
- **60 images par seconde suffisent au ciel et à la météo**, même sur un écran à 120 (`skyFrameMs`).
- **Un masque coûte un second dessin à chaque image.** Android : `horizontalCover` (le fond par-dessus) quand il n'y a rien derrière, `scrollEdge` seulement une fois défilé. iPhone : pas de masque ni d'ombre de page entière en continu (`PortalOpening`, `pageEdge`), pas de masque de carte sans musique derrière (`MapFade`, niveau minimal).
- **Android** : `SteadyClock` fait attendre un mouvement quand le téléphone est occupé au lieu de le sauter ; `baseline-prof.txt` fait compiler le code de Zenith à l'avance.
- **Carte réduite (Android)** : `Enlarged` donne à MapLibre une densité d'écran plus basse et agrandit sa vue ; les touches suivent. Agrandir par Compose (`graphicsLayer`) décalerait les touches. Pas sur iPhone : ses vieux modèles ont déjà des écrans à 2 pixels par point.

## Non vérifié sur un téléphone

- Le gain réel sur l'autoradio Android 10 et un vieux téléphone ; la netteté de la carte réduite, la taille des icônes et la précision des gestes dessus.
- Que la mesure descende au bon moment, et jamais sur un appareil rapide (chaleur, économie d'énergie).
- Le rendu des niveaux allégé et minimal, en clair et en sombre, debout et couché, sur les deux.
