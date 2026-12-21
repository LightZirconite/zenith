# Entraînement au permis

Mode caché pour les leçons de conduite : la carte seule, aucun son, et le téléphone, en poche, vibre doucement avant ce qui arrive (carrefour, stop, feu, rond-point, priorité à droite, danger, radar) et quand on roule trop vite. Toute la logique est dans le cœur (`Practice.kt`, testée) ; Android et iPhone ne font que jouer les vibrations et couper le son.

## À ne pas casser

- **Zenith ne dit jamais qui a la priorité** (« tu es prioritaire ») : il prévient seulement de ce qui arrive. Un panneau absent des données ferait croire à une priorité fausse.
- **Présenté pour les leçons et la conduite accompagnée**, jamais comme une aide pendant l'examen.
- **Aucun son** dans ce mode : ni bip, ni voix, ni « GPS perdu », ni pluie, ni bouton (le tic du toucher reste). Pas de musique, de Canvas, de petite fenêtre, d'activité en direct.
- **Tout ce qui est coupé revient** : à l'arrêt, sinon à la prochaine ouverture de Zenith ou au prochain départ (un arrêt raté, un plantage). Le réveil n'est jamais touché.
- Une vibration à la fois, jamais deux à moins de 2,5 s : elles se confondraient.

## Où

- **Réglages > Application > Entraînement au permis** : une page sous « Application » (`SettingsPage.PRACTICE` / `.practice`, son `parent`), le retour revient à « Application ». Sur grand écran, le menu allume « Application ».
- « Commencer l'entraînement » : une conduite en cours s'arrête d'abord ; l'écran d'entraînement remplace l'écran de conduite (`PracticeScreen`).
- « Essayer sur un trajet simulé » : la démo (`DemoDrive`) en mode entraînement, pour sentir les vibrations à la maison. Le son du téléphone n'est pas touché, le démarrage automatique n'est pas mis en pause, rien n'est gardé pour une reprise.
- **Force des vibrations** : Légère (défaut), Moyenne, Forte ; clé `practice_buzz` (nom de `BuzzStrength`). Toucher une force la choisit et la joue.
- **Essayer les vibrations** : une ligne par vibration. Ces lignes et les forces n'ont **ni son ni tic de bouton** : ils cacheraient si la vibration s'entend, ce que l'auteur veut juger.
- L'écran d'entraînement : la carte (voiture à 62 % de la hauteur), l'étiquette « Entraînement au permis · son coupé » (« · trajet simulé » dans la démo), GPS perdu, chargement des routes, puis **la prochaine chose** (« Priorité à droite · 80 m ») avec un point par impulsion de sa vibration, la légende et « Arrêter l'entraînement ». Pas de vitesse affichée.

## Les vibrations (`Buzz`, `BuzzPattern`)

- **Une** : carrefour, stop, cédez le passage, feu, rond-point, danger de la route, radar. **Deux** : priorité à droite (le piège de l'examen). **Trois** : trop vite. Différentes par le nombre, seule chose qu'un iPhone en poche peut varier.
- Impulsions de 55 / 80 / 120 ms selon la force, 180 ms entre elles ; amplitude Android 90 / 160 / 255 ; intensité Core Haptics = amplitude / 255, netteté 0,15 (sourde, moins audible).
- **Android** (`Buzzer.kt`) : forme d'onde avec amplitudes si le téléphone sait les doser, usage « alarme » (`USAGE_ALARM`, `VibrationAttributes` dès Android 13) pour passer le mode silencieux, « Ne pas déranger » réglé sur les alarmes et l'économie d'énergie.
- **iPhone** (`Buzzer.swift`) : Core Haptics quand Zenith est devant ; sinon la vibration système (`kSystemSoundID_Vibrate`, une seule force, environ 400 ms), impulsions espacées de 650 ms (`SYSTEM_GAP_MS`). Une ligne d'essai de plus : « Écran verrouillé ».

## Ce qui fait vibrer (`PracticeWatch`, `Practice.kt`)

- **Seulement la route suivie** (`HorizonStep` du chemin probable), dans le sens de la voiture, **une fois** par endroit (même genre à moins de 20 m = le même endroit ; oublié après 10 min).
- **Quand** : environ 7 s avant (`AHEAD_S`), entre 35 et 160 m (`rangeM`), plus près que les radars car les carrefours d'une ville se suivent tous les 50 à 100 m. Vu à moins de 12 m (départ sur un carrefour) : pas de vibration.
- **Trop vite** : l'avertissement « trop vite » du moteur (`Overspeed` WARN), avec « trop vite dès 3 km/h » forcé en entraînement ; il passe avant les autres en attente.
- **Radars** : chaque annonce (`Approach`) donne une vibration.
- **File** : 2,5 s au moins entre deux (`MIN_GAP_MS`) ; une vibration qui attend plus de 6 s est oubliée (`STALE_MS`). Rien de nouveau à l'arrêt.
- **Limites d'élève** : en entraînement, `DrivingSession.rules` force les limites du jeune permis (110 / 100 / 80), sur l'écran, pour « trop vite » et sur les panneaux de la carte. Code de la route, art. R413-5 : elles valent pour « tout élève conducteur ».
- **Tuiles sans carrefours** (faites avant eux) : `noJunctions`, l'écran le dit ; seuls dangers, radars et vitesse vibrent.

## Les carrefours dans les données (`build_roads.py`)

- Clé `"junctions"` des tuiles : `[id du segment, genre, bout]`. Genre 0 stop, 1 cédez le passage, 2 feux, 3 entrée de rond-point, 4 priorité à droite, 5 carrefour sans panneau connu (`JunctionKind`, même ordre). Bout 1 : dernier point du segment (on y arrive en roulant dans son sens), 2 : premier point. Une colonne de plus serait ignorée, un genre inconnu aussi ; une ancienne appli ignore la clé.
- **Une ligne par route d'arrivée** (« branche ») : ce que rencontre un conducteur qui arrive par elle (`junction_kind`), dans cet ordre :
  - mini-giratoire, feux (sur le nœud ou sur la branche, pas ceux d'un passage piéton ni les clignotants), entrée de rond-point (pas pour qui est déjà dedans), stop ou cédez sur la branche (nœud à moins de 40 m, `CONTROL_M`, tourné vers lui) ;
  - un stop ou un cédez sur le nœud du carrefour vaut pour les petites routes (pour toutes, si toutes se valent : carrefour simple) ;
  - une autre branche a un stop ou un cédez : rien, celle-ci a la priorité ;
  - route marquée prioritaire, ou secondaire et plus grande : rien (les panneaux de ses routes de côté manquent juste) ;
  - petite route qui arrive sur une plus grande sans rien : carrefour simple (un panneau manque peut-être) ;
  - entre routes de même importance sans rien : la règle française, priorité à droite, dite seulement si une route de cette importance peut arriver par la droite (20° à 160°).
- `data.yml` écrit `schema: 3` dans le manifeste : les tuiles se retéléchargent une fois après le passage de `data.yml` sur `main`. Avant, l'entraînement marche sans carrefours.

## Le son du téléphone

- **Android** (`PracticeSilence.kt`) : volume média à 0 ; avec l'accès « Ne pas déranger » (réglage d'Android ouvert depuis la page), filtre « alarmes seulement » ; sans lui, sonnerie en vibreur. L'état d'avant est noté (préférences `zenith_practice`) avant tout changement, remis seulement si l'utilisateur n'y a pas touché (`DriveVolume.restoreTo`).
- **iPhone** (`PracticeSilence.swift`) : volume média à 0 par le curseur système (Zenith devant), remis de même ; iOS ne laisse **aucune** appli toucher à la sonnerie, au mode silencieux ni à un Focus : la page et l'écran demandent de les activer à la main. Arrêté en arrière-plan : remis à la prochaine ouverture.
- **iPhone, Zenith gardé devant** : en entraînement l'écran ne se verrouille pas seul et le capteur de proximité éteint l'écran et ses touches en poche (`isProximityMonitoringEnabled`) ; c'est la seule façon d'avoir la force choisie, iOS n'autorisant en arrière-plan que sa vibration système. Android laisse l'écran s'éteindre comme d'habitude.

## Démarrage, arrêt, démo

- Origine `PRACTICE` / `.practice`. « Arrêter » met en pause le démarrage automatique jusqu'à la fin du trajet (`AutoStartPause.pausesOnStop(practice = true)`) : on est encore en voiture. Pas pour le trajet simulé.
- Arrêt automatique (garé, réglage « Arrêt automatique ») comme une conduite lancée à la main.
- Tué en route : Android relance l'entraînement (origine gardée) ; l'iPhone le reprend si un démarrage automatique relance Zenith dans les 15 min. Le son reste coupé, l'état d'avant reste noté.
- **Démo** (`DemoDriveTest`) : trois carrefours posés sur la route de démo (carrefour simple vers 2,1 km, priorité à droite vers 3 km, rond-point vers 3,35 km) ; en entraînement elle donne d'abord trois vibrations (trop vite), une priorité à droite, au moins cinq simples, toujours espacées.

## Derniers relevés

- Crépy-en-Valois (centre d'examen de l'auteur), extrait OSM de décembre 2026 : 197 stops, 39 cédez le passage, 25 feux, 1 mini-giratoire, 27 giratoires, aucune route marquée prioritaire. Après `build_roads.py`, par route d'arrivée : 157 stops, 26 cédez, 27 feux, 60 entrées de giratoire, 664 priorités à droite, 131 carrefours simples.
- Mémoire et taille des tuiles pour toute la France avec carrefours : non mesurées (estimé à quelques pour cent de plus).

## Non vérifié sur un téléphone

- Force ressentie et bruit des vibrations en poche (le bouton d'essai est là pour ça), Android 10 à 15.
- Android : vibration écran éteint et en « Ne pas déranger » avec `USAGE_ALARM` ; accès « Ne pas déranger » sur les versions récentes.
- iPhone : Core Haptics avec l'écran éteint par le capteur de proximité (Zenith reste-t-il actif ?), vibration système en arrière-plan, volume remis à l'arrêt.
