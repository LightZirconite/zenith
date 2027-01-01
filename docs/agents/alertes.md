# Alertes : la logique du cœur

Fiche pour les agents : route suivie, radars, alertes, annonces et bancs d'essai (`core/`). Les règles valables pour toute tâche sont dans `AGENTS.md`.

Tout ce qui suit est dans `core/src/main` (Kotlin pur, compilé aussi pour iOS) : une règle changée ici change Android et iPhone ensemble. Les sens et limites fabriqués par la CI sont dans `docs/agents/donnees.md` ; ce que l'écran en fait (île, puces, carte) dans `docs/agents/interface.md` ; le son lui-même dans `docs/agents/son-musique.md`.

## À ne pas casser

- **N'annoncer que la route suivie.** Le « prochain radar » et la prochaine limite viennent du chemin probable, distance par la route. Ne jamais revenir à une recherche en ligne droite quand une route est reconnue (l'ancien cône de ±35° sur 15 km annonçait un radar à 14 km sur une autre route).
- **Un radar réel ne doit jamais être raté : dans le doute, on alerte.** Sens inconnu = les deux sens. Mieux vaut une alerte de trop qu'un radar muet, et mieux vaut rien afficher qu'une information fausse.
- **Un passage non compté vaut mieux qu'un faux « flash probable ».**
- **Une limite devinée n'est jamais dite ni prêtée à un radar** (limite déduite de la classe ou du lieu : anneau gris à l'écran, c'est tout).
- **Un même seuil pour « trop vite » partout** : « Limite X », bips de danger, lumière rouge, île « Ralentis » (`ActiveAlert.overLimit`, `warnAt`).
- **Rien à la maison ni garé** : tant que `MotionGate` n'a pas vu la voiture rouler, rien n'est annoncé ni affiché comme prochain.
- **Toute règle ici a son test**, et la géométrie se vérifie sur plusieurs graines de bruit (`MapMatcherTest`) : une seule graine cache les vrais problèmes.
- **Après tout changement de la logique d'alerte, relancer `:core:audit` et `:core:sweep`** sur les mêmes tuiles et comparer.
- **Toute nouveauté visible a sa place dans la démo** (`DemoDrive`, ordre vérifié par `DemoDriveTest`).
- **Les tuiles ne repassent jamais par un arbre JSON ni par une liste d'objets par point** (mémoire pleine autour de Paris).

## Vue d'ensemble

- `DrivingSession` est le pipeline, déterministe : un point GPS entre, un `DriveSnapshot` et des `AlertEvent` sortent. Rejouer un GPX donne exactement la conduite en direct. Écarter coordonnées invalides, mesures non finies, vitesses ou précisions négatives et points déjà traités ou en retard avant qu’ils ne modifient le trajet. Un point réel peut corriger une estimation en tunnel.
- Ordre : filtre de Kalman → `MotionGate` (roule-t-on ?) → `SpeedStabilizer` (vitesse affichée) → `MapMatcher` (route reconnue) → `RoadHorizon` (chemin probable, routes atteignables, radars accrochés) → `AlertEngine` (radars, trop vite) → `SectionTracker`, `ControlZones`, `HazardWatch`, `PatrolWatch` → `Announcer` (son et texte).
- Le moteur attend environ une seconde entre deux points : les applis ne lui en donnent qu'un toutes les 900 ms au plus (voir `docs/agents/conduite.md`).
- `DriverProfile` (jeune permis, pluie, `earlySpeeding`, `possibleRadars`) est appliqué en direct à `DrivingSession.profile`.

## Voiture qui roule vraiment (`MotionGate`)

- Départ : vitesse filtrée et Doppler à 9 km/h au moins (2,5 m/s), position déplacée d'au moins 20 m et d'au moins 2 fois la précision annoncée (plafonnée à 40 m) en 2 à 10 s, vitesse moyenne sur ce déplacement à 9 km/h au moins, sur 3 points de suite. Le bruit GPS tourne autour d'un point, il ne voyage pas.
- Arrêté (feu, bouchon, sous 5,4 km/h) : rien de nouveau, les radars suivis restent figés (le cap et la route sont du bruit à l'arrêt). Une vitesse mesurée de 0 à 0,5 m/s indique un arrêt même sans cap. Le filtre évite ainsi de confondre la dérive du GPS avec un virage vers une autre rue. Une vitesse absente reste inconnue.
- Immobile 60 s dans 20 m : garé (`Motion.PARKED`), plus rien d'affiché jusqu'au départ ; ensuite les radars déjà annoncés reviennent sans nouvelle annonce.
- Origine : un « radar passage à niveau » annoncé à la maison, téléphone posé près d'une route.

## Vitesse affichée (`SpeedStabilizer`)

- 0 sous 5 km/h (sortie sous 2,5) : le GPS donne 1 à 6 km/h de bruit à l'arrêt. Rien d'affiché tant que la précision dépasse 30 m.
- Un Doppler précis est affiché tel quel ; seul un point imprécis est lissé.
- Démarrage du GPS : 0 pendant les 4 premières secondes de positions utilisables (un GPS qui s'allume donne un Doppler faux, jusqu'à 20 km/h), sauf si la vitesse colle deux fois de suite avec le chemin parcouru (déplacement plus grand que le flou des deux positions, entre la moitié et le double de la vitesse) : une voiture déjà lancée est montrée en 2 s environ. Vaut aussi pour la vitesse des alertes.

## Route reconnue et limite affichée (`MapMatcher`, `DrivingSession`)

- Map-matching HMM avec hystérésis : sans elle, la limite clignote (130 → 70) à chaque sortie d'autoroute. L'hystérésis suit aussi la continuation du segment courant, avec une pénalité de changement de classe ; elle est désactivée pendant les 5 premiers points.
- Arrivée au bout d'un segment, la voiture passe tout de suite sur celui qui le prolonge (sinon l'ancienne limite restait 20 à 40 m après le panneau).
- Une route reconnue à plus de 30 m, ou de la précision du GPS + 10 m (parking, voie privée absente des tuiles), ne donne aucune limite affichée ; elle reste la route des radars.
- Une limite étiquetée pour un seul sens d'une route à double sens ne vaut pas pour l'autre (`RoadSegment.limitKmh`).
- Source de la limite (`LimitSource`) : explicite ou implicite OSM = sûre ; déduite de la classe ou du lieu (`AREA`) = anneau gris, jamais dite, jamais prêtée à un radar.
- Prochaine limite : premier changement le long du chemin probable, jusqu'à 2 km (`limitAheadM`).
- Limite du conducteur (`SpeedRules.effectiveLimit`) : pluie 130 → 110, 110 → 100, 90 → 80 ; jeune permis pareil. `DriveSnapshot.rainLowered` dit quand la pluie l'a baissée.

## Horizon routier (`RoadHorizon.kt`)

### Radars accrochés aux routes (`RadarSnapper`)

- Chaque radar est rattaché aux chaussées à moins de 30 m. Toutes celles à moins de 10 m de la plus proche sont gardées (radar entre deux chaussées : alerte des deux côtés).
- Sens, un seul des trois champs par radar : `dir` (sûr) à 50° près ; `toward` (texte officiel) à 60° ; `axis` = les deux sens des routes le long de cette ligne, pas les routes en travers ; aucun = les deux sens de toutes les routes où il est posé. `Radar.senseKnown` faux : l'île dit « sens non vérifié ».
- Sans sens mesuré, une route à sens unique donne le sens.
- Un sens qui ne colle à aucune route sur place est un sens faux : le radar va aussi sur la route où il est posé (`standingOn`). Sinon un radar d'autoroute accroché à une rue à 24 m n'était jamais annoncé sur l'autoroute.
- Une caméra de tronçon ne prend que les sens à un quart de tour du sien.
- Sans route à 30 m : la seule route la plus proche jusqu'à 75 m (positions officielles sur le bas-côté), plutôt que le cône.
- Repli sûr : radar à plus de 30 m de toute route (et rien à 75 m), ou pas de tuile chargée → logique du cône devant la voiture (±35°), qui lit les mêmes champs de sens ; le « prochain » est alors limité à 3 km (`fallbackUpcomingM`).

### Chemin probable et routes atteignables

- `mostProbablePath` suit la route (même nom ou `ref`, puis même classe, puis virage nettement le plus droit) et **s'arrête au premier embranchement ambigu**. C'est la ligne bleue de la carte : l'auteur la trouve juste et veut que les alertes s'y fient le plus possible.
- `RoadHorizon.Search` parcourt les branches par distance croissante (Dijkstra). Une seule recherche par position, prolongée à la demande jusqu’à 3,2 km. Ne pas réduire la portée maximale pour les radars déjà suivis quand la voiture ralentit.
- Un radar hors du chemin probable n'alerte qu'à 500 m (`branchAlertM`) : la bretelle n'alerte pas toute l'autoroute, mais prévient avant la sortie. Une branche derrière la voiture n'est jamais annoncée (demi-tour par un rond-point).
- « Prochain radar » : cherché jusqu'à 15 km le long de la route (`upcomingRangeM`).

## Moteur d'alertes (`AlertEngine`)

### Quand un radar est annoncé

- Distance d'annonce : 20 s de route plus le freinage confortable (1,5 m/s²), entre 300 m et 3 km (`AlertSettings`).
- Texte : « Radar fixe dans 400 mètres, limité à 80 ». Un radar qui ne mesure pas la vitesse (feu rouge, passage à niveau) : carillon, sans limite.
- Pour un mobile, la date `at` doit avoir entre zéro et trois heures (`Radar.currentAt`). Revérifier la date à chaque point, sur la carte et pendant une alerte en cours.
- Les caméras de tronçon ne donnent jamais « flash probable » : seule la moyenne compte.

### Trop vite, « Limite X », « Ralentis »

- Trop vite = à partir de la vitesse où un radar fixe flashe, marge déduite (`SpeedRules.flashThresholdKmh` : 36 pour 30, 56 pour 50, 86 pour 80, 96 pour 90, 117 pour 110, 138 pour 130), jugé sur la vitesse affichée (`shownKmh`), pas sur la vitesse filtrée. Avec le réglage « Prévenir dès 3 km/h au-dessus » (`earlySpeeding`) : limite + 3.
- « Limite X » demande une limite sûre, une route reconnue à 25 m au plus (`spokenMatchM`), 6 s depuis le changement de limite (`overspeedGraceMs`) et deux points de suite en excès. Quand une approche radar ou « Ralentis » annonce déjà cette limite au même instant, elle a priorité. Le bip et la voix suivent la même décision.
- Pour la même limite, une petite variation autour du seuil ne relance rien, même après 30 s. Après être repassé sous le seuil d’alerte, un rappel demande 30 s depuis la dernière annonce et deux points à au moins 3 km/h au-dessus de ce seuil. Après 10 s à la limite ou en dessous sur une route sûre, ou pour une nouvelle limitation confirmée, le premier seuil s’applique de nouveau.
- Une hausse sur le chemin probable évite une annonce dans les 60 m ou les 2 dernières secondes avant le changement, étendues à 6 s pour un rappel. Il faut une limite explicite ou implicite, sans trou ni estimation entre les deux, qui couvre la vitesse actuelle après application du profil. La recherche saute les changements qui donnent la même vitesse après correction pluie ou jeune permis. La limite affichée ne change pas avant le panneau. Cette anticipation ne coupe jamais les alertes radar.
- « Ralentis, 80 » près d'un radar : seulement à partir de `warnAt` (même seuil que l'île), quand le freinage nécessaire dépasse le confortable, calculé 1,5 s plus tôt (`reactionS` : le temps d'entendre et de freiner). Le réglage Alerte « Ralentis » (`say_brake`) coupe le signal et sa voix ensemble, sans effet sur la détection, l’île, la limite ni les bips progressifs.
- « Résultat au passage » : deux notes descendantes (`PASSED`) confirment que le point annoncé est derrière la voiture, même à la bonne vitesse, sans phrase supplémentaire. Ce son ne confirme ni la présence de la cabine ni un flash. Les bornes de tronçon ont leurs propres annonces, un seul son accompagne la moyenne.
- Au passage : vitesse retenue (`SpeedRules.retainedSpeed` : 5 km/h sous 100, 5 % au-dessus), « Radar passé à 92, flash probable, 1 point » avec les points en jeu (`pointsLost` : aucun sous 5 km/h de dépassement retenu, seule l'amende reste depuis le 1er janvier 2024, article R413-14 du Code de la route).

### Limite d'un radar

- La sienne si la source en donne une, corrigée pour le conducteur (`SpeedRules.radarLimit` : 110 pour un radar à 130 sous la pluie ou en jeune permis).
- Pour un radar sans limite, utiliser celle de son segment dans le sens rejoint, explicite ou implicite. Si le segment n’a aucune limite fiable, ne rien annoncer. En l’absence de segment pour le radar, la route suivie peut dépanner si elle est sûre à 25 m au plus.

### Doublons et copies

- Un radar du même type à moins de 150 m (`twinM`) d'un radar déjà annoncé est la même caméra vue par une autre source : suivi en silence. Sauf si leurs sens mesurés diffèrent de plus de 25° (`TWIN_DIRECTION_DEG` : deux caméras d'un passage à niveau ou d'un carrefour, les deux sont annoncées). Fixe et discriminant comptent comme la même famille. Deux feux officiels successifs séparés de plus de 80 m restent distincts, sauf si l’un des sens mesurés est transversal à la ligne entre eux (deux branches du même carrefour). Deux fins de tronçon officielles différentes ou deux limites connues différentes restent séparées. Deux cabines de vitesse d’une même route ont souvent chacune leur numéro pour un sens, sans indication duquel. Dans ce cas, une annonce couvre les deux.
- Une copie d'un radar passé depuis moins de 90 s (`justPassed`, `sameCamera`, `JUST_PASSED_MS`) est ignorée : sinon « radar dans 300 m » juste après le radar.
- Une mise à jour des radars conserve l’approche en cours, actualise la limite et recalcule les rattachements modifiés. Une correction de position de 20 m au plus ne répète pas la voix. Au-delà, ou quand le radar disparaît, le suivi s’arrête. Si l’autre copie de la même cabine subsiste, elle prend le relais. Conserver aussi l’itinéraire de contrôle en cours sans répéter son entrée. Si un même identifiant arrive par les fichiers France et étranger décalés dans le temps, garder la version la plus récente, celle de France à date égale. La date de référence et les itinéraires restent ceux du fichier France.

### Demi-tour (`turnedRound`)

- Un radar dont la route va contre le cap de la voiture (plus de 120°, `AGAINST_DEG`) et qu'on n'atteint que par un détour (plus de 2,5 fois la ligne droite et plus de 150 m de plus), ou qui est derrière après avoir été frôlé à 40 m (`drivenBy`, `DRIVEN_BY_M`), n'est ni annoncé, ni affiché comme prochain, ni suivi. Un radar suivi qui le devient est passé ou quitté normalement.
- Frôler un radar à moins de 40 m ne le range « derrière » que si la voiture longeait sa route (à 45° près, `alongside`, `Track.alongAtMin`) : depuis une rue qui croise, il peut être encore devant.
- Un radar annoncé qui se rapproche comme prévu (`onCourse`) n'est jamais pris pour un demi-tour, même si la route tourne le dos à sa caméra avant de la rejoindre (route en U).
- Compromis connu : sur un lacet serré, un radar de la branche d'après peut être annoncé un peu plus tard (au virage).

### Second passage dans l'autre sens (`Gone`, `comesBack`)

- Un radar passé reste muet 5 min, sauf si la voiture s’éloigne de plus de 40 m, fait demi-tour et y revient. Elle roule à plus de 120° de son cap au passage pendant 2 points de suite (`RETURN_FIXES`, un bout de rond-point n'est pas un retour), et la route du radar est prise à contresens de la première fois. Un radar qui mesure les deux sens est alors annoncé comme un nouveau.
- Au retour, aucun doute n'est gardé : seulement sur le chemin probable, jamais par une route de côté. Essayé sans cette règle : au rond-point, chaque sortie ramène un instant vers le radar, et il était annoncé deux fois.

### Passé, tourné avant, relâché

- « Passé » (flash probable, vague, compte du résumé) seulement si la distance par la route était presque nulle quand elle a disparu (30 m, `REACHED_M`, ou deux points) ; sinon la voiture a tourné avant : sortie silencieuse.
- Une distance presque nulle qui bondit de plus de 100 m (`JUMP_M`) peut indiquer le détour par le pâté de maisons après le radar. Garder la distance précédente en attendant la confirmation.
- Pour un radar ponctuel, confirmer quand le point est derrière la voiture dans le sens de marche, ou quand elle s’en éloigne après un virage. Marge de 20 à 40 m selon la précision GPS. Garder la vitesse au plus près. Si une copie de la même caméra est encore suivie plus loin, attendre avant de confirmer une seule fois. Croiser la route contrôlée à l’écart de la cabine ne donne aucun résultat. Au carrefour, à moins de 20 m de la cabine ou de sa projection sur la route à moins de 40 m du point réel, le cap peut déjà changer. Confirmer le passage du point, jamais un flash sans alignement ou preuve du chemin suivi. Si la voiture a atteint les 20 derniers mètres sur le segment du radar, un virage juste après le feu ne doit pas annuler le passage. Garder l’annonce d’approche pour un virage possible, mais suspendre l’alerte de vitesse propre au radar si la voiture suit clairement une autre route transversale. La vitesse estimée en tunnel ne produit aucun « flash probable » au passage d’une cabine. La mesure d’un tronçon conserve ses bornes.
- Frôler un radar à moins de 40 m dans son axe sans autre confirmation (`PASSED_NEAR_M`) évite de le réannoncer après le carrefour. Si le GPS retrouve la bonne rue avant la sortie des 40 m, reprendre le suivi en silence pour pouvoir confirmer le passage.
- Relâché : un radar suivi dont la distance par la route remonte de plus de 200 m au-dessus de son minimum (`GROWING_M`), et au-delà de la distance d'alerte. Cas type : annoncé par une route de côté plus courte, la voiture prend le long chemin.
- Relâché puis repris dans les 2 min (`Dropped`, `DROPPED_MS`) : muet seulement si sa distance colle avec ce qui a été roulé depuis (attendue = minimum − roulé, à 150 m près ; sans route, moins de 150 m roulés) ; sinon il est annoncé de nouveau.
- Rappel avec la vraie distance : un radar annoncé dont la distance dépasse de 150 m (`STALE_M`) ce que le trajet depuis l'annonce laisse attendre est redit, sur 2 points de suite, à 120 m au moins (`REMIND_MIN_M`), seulement sur le chemin probable ou à moins de 500 m.
- Ne pas refaire : compter « passé » un radar dont la distance n'était pas presque nulle en ajoutant ce qui a été roulé depuis (points perdus). Essayé : un virage 80 m avant le radar donnait un faux « flash probable » sur certaines graines.

### Ignorer un radar (`AlertEngine.ignore`, `DrivingSession.ignore`)

- Bouton « Ignorer » dès qu'un radar est annoncé, pour quand le conducteur est sûr de lui. Tout s'arrête aussitôt pour **ce** radar : voix en cours, bips, « Ralentis », lumière rouge, île, « prochain radar », résultat au passage. Ses copies d'autres sources (`sameCamera`) se taisent avec lui ; tous les autres radars continuent. Il reste dessiné sur la carte.
- **Jusqu'à la fin de la conduite**, même au retour devant lui ; à la conduite suivante il alerte de nouveau. Rien n'est enregistré : un appui par erreur ne doit pas cacher un vrai radar pour toujours.
- **« Annuler »** pendant 5 s (`Island.IGNORED_MS`, `DriveSnapshot.ignored`) : l'alerte revient au point GPS suivant.
- Le radar ignoré reste suivi en silence : c'est ainsi qu'on sait quand il est passé.
- **Tronçon**. Ignorer le début ignore aussi la fin associée par identifiant ou, à défaut, par longueur (`SkippedSection`). Ignorer la fin de ce tronçon masque la moyenne en cours. Les tronçons voisins restent actifs.
- « Limite X » n'est pas touchée : elle parle de la route, pas du radar.
- Aussi hors de l'écran de conduite : notification et menu de la petite fenêtre (Android), Activité en direct (iPhone).
- La demande passe par le fil de conduite et rend le dernier instantané sans ce radar : l'écran et le son n'attendent pas le point GPS suivant. Tests : `IgnoreRadarTest`.

### Radars autonomes possibles (`RadarType.WORKZONE`, `RadarType.possible`)

- Ce sont les « Chantier » de Lufop : des emplacements où un radar autonome est parfois posé, personne ne sait s'il y est aujourd'hui.
- Annoncé à l'approche (« Radar autonome possible dans 400 mètres »), « Ralentis » gardé si on arrive trop vite, jamais de « flash probable » ni de verdict au passage.
- Réglage « Radars autonomes possibles » (`say_possible`, activé) : désactivé, ils ne sont ni annoncés ni affichés (`DriverProfile.possibleRadars`).

## Tronçons (`SectionTracker`)

- Début et fin connus : moyenne en direct entre les deux caméras, « Fin du tronçon » avec la moyenne.
- Tronçon sans début : une fin (`SECTION_END`) qui porte `len` crée un début virtuel (`<id>>start`, `VIRTUAL_START`, type `SECTION_START`) placé sur le chemin probable `len` mètres avant la fin. Il est annoncé, affiché comme prochain, et son passage démarre la moyenne. Seulement si le sens est connu (sens mesuré ou chaussée à sens unique), sinon un tronçon s'afficherait dans l'autre sens.
- Voiture déjà dans le tronçon (démarrage, tuile chargée tard) : « Tronçon en cours » avec ce qui reste, s'il reste au moins 300 m (`minResumeM`).
- Recaler la distance restante sur la caméra de fin associée (`sectionEndId`, aussi pour les débuts virtuels et les reprises). Sans identifiant, utiliser la marge de 400 m ou 20 % de la longueur (`SECTION_END_SLACK_M`, `SECTION_END_SLACK`). Une autre caméra ne doit ni recaler ni arrêter le calcul. La moyenne s’arrête à l’instant du passage, interpolé entre deux points.
- Le calcul des distances pour les rappels et les tronçons utilise la moyenne des vitesses filtrées de deux positions successives. Après une coupure de plus de 2,5 s, le déplacement réel limite aussi la distance cumulée. À l’arrêt, le bruit GPS ne fait pas avancer le trajet. Un point en retard est ignoré.

## Itinéraires de contrôle (`ControlZones.kt`)

- Zones `ITINERARY` de `radars.json` : un radar autonome tourne entre plusieurs cabines le long de la ligne.
- Entrée : rouler à moins de 40 m de la ligne et dans son axe (±35°, les deux sens) pendant 3 points, avec au moins 300 m de zone devant. Sortie : hors de la ligne pendant 5 points en roulant (un arrêt ne compte pas). Pas d'entrée sans rouler (plus de 3 m/s). Dès 20 m de décalage, écarter une rue parallèle si les deux routes sont précisément reconnues dans le même sens avec des noms distincts. En cas de doute, garder l’alerte.
- À l'entrée : carillon + « Itinéraire de contrôle sur X kilomètres, radar possible ». Rien à la sortie. Pas de seconde annonce dans les 3 min (rond-point hors de la ligne).

## Dangers de la route (`Hazards.kt`, `HazardWatch`)

- Genres (`HazardKind`, mêmes indices que `build_roads.py`) : 0 passage à niveau, 1 virage dangereux, 2 enfants, 3 cabine de péage silencieuse. `TileReader` les pose sur leur segment, avec leur sens.
- La baisse de musique concerne les indices 0 et 3 sur la route suivie, ou un radar actif de passage à niveau. En mouvement, environ 7 s avant le point (40 à 200 m). Après un virage, si la voie n’est reconnue qu’au moment de l’arrêt, accepter la barrière sur le segment actuel à 15 m au plus pendant les 4 s qui suivent le roulage. Une branche encore à venir ne suffit pas. Maintien en freinant, puis 3 s pour le franchissement, jusqu’à une minute dans une file à moins de 35 m. Aucune baisse en entraînement, en stationnement ou sur une position estimée ou trop imprécise. La cabine ne produit ni alerte, ni île, ni vibration.
- Les trois dangers sont annoncés seulement sur le chemin probable, dans leur sens, une fois (pas avant 10 min, `FORGET_MS`), environ 12 s avant (`rangeM` : 200 à 450 m) : carillon + « Passage à niveau dans 300 mètres », « Virage dangereux… » (seulement au-dessus de 50 km/h), « Attention, enfants… ».
- Regrouper les dangers identiques à moins de 50 m (`SAME_M`). Un passage à niveau est couvert par son radar à 80 m au plus seulement si ce radar est actif dans le sens suivi. Ne pas le répéter après la cabine.
- État `HAZARD` de l'île jusqu'au passage ; réglage « Dangers de la route » (`say_hazards`, activé).
- Ne pas refaire : déduire les virages de la géométrie (sur une route de montagne, une annonce par virage).

## Voitures radar (`Patrols.kt`, `ParisTime`)

- C'est une probabilité tirée de mesures passées, pas une détection : les routes et les heures où les voitures radar privées ont roulé le plus souvent.
- `PatrolSlots` (identique à `build_patrols.py`) : bits 0 à 7 = tranches de 3 heures, bits 8 à 14 = jours (lundi d'abord), heure de Paris. Une route est « chaude » quand le bit de la tranche et celui du jour sont mis. `PortableTest` compare `ParisTime` à l'heure de Java.
- `PatrolWatch` : après 200 m de suite sur une route chaude (`ENTER_M`), carillon et « Voiture radar possible sur cette route » (`AlertEvent.PatrolEntered`) ; la puce reste jusqu'à 500 m après la fin (`LEAVE_M` : un carrefour ou un trou dans les données ne coupe pas) ; pas redit avant 30 min (`AGAIN_MS`). Rien à l'arrêt ni sur une route seulement croisée.
- Réglage « Voitures radar » (`say_patrols`, activé) : désactivé, la puce reste, sans le son.
- `RoadNetwork.patrolled` donne à la carte les routes chaudes à moins de 3 km (testé).

## GPS perdu et tunnels

- Tunnel : sans point depuis 2,5 s, `DrivingSession.coast` avance la voiture le long de la route suivie à sa dernière vitesse, puce « Tunnel · position estimée » : 60 s au plus (`MAX_COAST_MS`) ; dans un tunnel que les tuiles connaissent (clé `tunnels`, `RoadSegment.tunnel`), ces 60 s ne partent qu'à sa sortie, 15 min en tout (`MAX_TUNNEL_MS`, le Mont-Blanc fait 11,6 km). Avant, plus aucun radar après une minute de tunnel.
- Retour du GPS loin de l'estimation (60 m de plus que le possible, `BACK_M`) ou plus de 5 s après sa fin (`BACK_MS`) : le point reçu a raison (`KalmanFilter.restart`), et les radars « passés » sur la seule estimation peuvent être annoncés de nouveau (`AlertEngine.signalBack`) : dans un bouchon, la voiture est encore derrière eux.
- `GpsLoss` : « GPS perdu » (ou « Localisation désactivée ») après 15 s sans position en roulant, 60 s à l'arrêt (moins de 10 km/h au dernier point), hors estimation de tunnel. La vitesse disparaît au lieu de rester figée. À l'arrêt, une position réseau de moins de 20 s veut dire « pas perdu » (`ROUGH_FRESH_MS`, Android, voir `docs/agents/conduite.md`) ; en roulant elle ne compte pas. Elle n'est jamais donnée au moteur d'alertes.
- iPhone : iOS mêle satellites, Wi-Fi et antennes. `GpsLoss.rough` écarte ce qui n'est pas du GPS : plus de 30 m de précision sans vitesse mesurée, plus de 100 m dans tous les cas. Pris pour un point, il empêchait le suivi en tunnel et « GPS perdu ».
- Aucun point depuis le départ : « GPS introuvable » après 60 s (`GpsLoss.never`, `NEVER_AFTER_MS`), au décollage aussi (légende).
- Ne pas revenir à 5 s : dans une maison, la puce GPS perd les satellites par moments, « GPS perdu » s'affichait tout le temps.
- `GpsLossVoice` : carillon et « GPS perdu, plus d'alertes » (ou « Localisation désactivée, plus d'alertes », « GPS introuvable, pas encore d'alertes ») 10 s après la puce, une fois par perte, pas redit avant 5 min ; « GPS retrouvé » (« GPS trouvé » pour le premier) seulement si la perte avait été dite. Rien pendant un démarrage encore caché ni à l'entraînement. Réglage « GPS perdu » (`say_gps`, activé).

## Pluie (`Weather.kt`, `RainDetector`)

- Réglage « Pluie automatique », activé. Pendant la conduite, Open-Meteo (gratuit, sans clé, `models=meteofrance_seamless`) toutes les 10 min à la position arrondie à 0,1°.
- Pluie au premier relevé humide : précipitations ≥ 0,1 mm, ou code WMO de pluie, neige, averse, orage. Une bruine faible (code 51) sans eau mesurée ne compte pas : le modèle la donne souvent sur route sèche.
- Fin après deux relevés secs de suite. 40 min sans relevé lisible : la pluie est oubliée sans rien dire (`RainDetector.forget`). Réglage coupé puis remis : détecteur neuf. À l'arrêt, retour au sec.
- Carillon + voix au changement. Aucune puce ni commande manuelle : c'est automatique.
- La météo dessinée à l'écran (`Sky`) est dans `docs/agents/interface.md`.

## Ce qui est annoncé (`Announcer`)

- La règle (son, texte, urgence) est `Announcer.plan(event, AnnouncePrefs)`. iOS la reçoit déjà appliquée (`CoreEvent.cue/text/urgent`, `Bridge.setAnnounce`) : ne pas la réécrire en Swift.
- L’approche d’un radar et le début du tronçon restent annoncés.
- À la carte, section de réglages « Ce qui est annoncé » :

| Réglage | Clé | Défaut |
|---|---|---|
| Excès de vitesse (« Limite X ») | `say_speeding` | activé |
| Prévenir dès 3 km/h au-dessus | `early_speeding` | désactivé |
| Alerte « Ralentis » | `say_brake` | activé |
| Bips de danger | `danger_beeps` | activé |
| Résultat au passage (deux notes, flash probable, moyenne) | `say_pass` | activé |
| Itinéraires de contrôle | `say_zones` | activé |
| Dangers de la route | `say_hazards` | activé |
| Radars autonomes possibles | `say_possible` | activé |
| Voitures radar | `say_patrols` | activé |
| GPS perdu | `say_gps` | activé |

- Toute phrase dite est faite d'enregistrements : en ajouter une demande de l'enregistrer (`docs/agents/son-musique.md`, « La voix de Zenith »).
- « Annonces vocales » coupé : les mêmes sons, sans la voix.
- Urgent (`Announcement.urgent` : ralentis, limite, flash) : passe devant, les annonces plus vieilles en attente sautent.
- Parler seulement quand c'est vraiment utile : des conducteurs se sont plaints que « ça parle alors qu'on est à peine au-dessus ».

## Explication des bips (`SoundNote`)

- Avec ou sans la voix, un son dont rien à l'écran ne dit la raison s'explique 4 s (`SHOWN_MS`) dans l'île d'alerte et la petite fenêtre : « Trop vite : limite 80 », « Itinéraire de contrôle sur 12 km », « Voiture radar possible ici », « Fin du tronçon : 87 de moyenne », pluie, GPS retrouvé ; pendant un tronçon, aussi un danger de la route ou un radar passé (l'île montre alors la moyenne). Rouge quand c'est la vitesse.
- Pas de texte de plus pour un radar, « Ralentis », un début de tronçon ou le GPS perdu : l'île ou une puce le disent déjà. Un radar annoncé passe toujours devant.
- Un nouveau son a sa phrase dans `SoundNote`, 35 lettres au plus (`SoundNoteTest` rejoue la démo : aucun son sans explication).

## Bips de danger (`DangerBeeps`)

- À chaque vitesse affichée, même entre deux calculs de route, vérifier le seuil du radar déjà annoncé. Le rythme suit la distance depuis **l’heure du point GPS**, en déduisant la route parcourue pendant le calcul. Pas de nouveau bip si la distance estimée tombe à zéro, si le point a plus de 3 s ou si la vitesse est repassée sous le seuil.
- Pas de bip au retour sous le seuil. Pour le même radar, après moins de 5 s sous le seuil, attendre 1,5 s de dépassement continu avant de relancer la série. Pour une petite remontée loin du radar, cette attente augmente progressivement entre 12 et 18 s de distance, jusqu’à 3 s. Dès 3 km/h de plus qu’au dernier bip, conserver 1,5 s. Exception dans les 3 dernières secondes avant le point si aucun bip depuis 2 s. La première alerte et un autre radar gardent le rythme normal. La confirmation de passage dépend uniquement de la position.
- De 1,2 à 0,38 s entre les bips, horloge de 100 ms. Trois timbres, plus nets sous 190 puis 100 m. Plein niveau dès 70 km/h, les deux premiers à −2 puis −1 dB sauf à 100 m ou moins. Ne pas revenir au départ à −6 dB ajouté à la baisse selon la vitesse, trop discret à 80 devant un radar à 70. Préférer une fausse alerte à un radar manqué.

## Démo (`DemoDrive.kt`)

- Environ 3 min 45 sur la vraie D 107, tuile de Corse embarquée (`core/src/main/resources/demo/roads_85_19.json`).
- Dans l'ordre : radar 1 passé trop vite, radar 2 à la limite, itinéraire de contrôle, virage dangereux, route de voitures radar (400 m après le virage, finie avant le tronçon), village à 50, tronçon de 800 m dont seule la fin est connue.
- Mêmes sons, voix, carte, notification et petite fenêtre qu'une vraie conduite ; ni GPS, ni GPX, ni téléchargement. Les limites absentes de la D 107 sont complétées pour la démo seulement.
- La démo suit les réglages d'annonces et le profil. Sa météo à l'écran ne change ni ses limites ni ses annonces.
- Elle porte trois carrefours pour l'entraînement au permis (`PracticeWatch`, limites d'élève forcées par `DrivingSession.practice`) : voir `entrainement.md`.

## Tuiles en mémoire (`TileReader`, `RoadTiles`, `RoadNetwork`)

- Lecture en flux (`RoadTiles.parse(CharSource)`), points dans un seul tableau (`PointList`), noms et limites partagés, index par nœud en deux tableaux triés (`RoadNetwork.segmentsAt`).
- Seules les tuiles à moins de 12 km restent chargées (`KEEP_M` sur Android, `keepM` sur iOS).
- Rouvertes depuis une copie prête à lire faite par le téléphone (`TilePack`, règles dans `conduite.md`) : mêmes segments, comparés par les tests.
- Mesuré le 01/12/2026 sur Paris et ses 8 voisines : 310 → 129 Mo, lecture identique à l'ancienne (486 000 segments comparés). Avant, deux plantages `OutOfMemoryError` sur un tas de 256 Mo.

## Bancs d'essai (`core/src/jvm`)

Tuiles utiles : Paris `97_4`, Lyon `91_9`, Marseille `86_10`, Lille `101_6`, Bordeaux `89_-2`, Toulouse `87_2`, A6 `95_7`, campagne `90_5` + `95_0`. Pour comparer deux moteurs, garder la même liste de radars, les mêmes tuiles et la même graine. Les fichiers de la distribution incluent des radars possibles. Un essai avec les seules sources ouvertes n’a pas les sites Lufop. Vérifier également `PatrolsTest` et `DemoDriveTest`.

- **Rejouer un trajet** : `./gradlew :core:replay --args="trajet.gpx radars.json tuiles/"`. Liste les annonces d'un GPX partagé depuis l'appli (Réglages › Dernier trajet › Partager). C'est la réponse à tout cas rapporté par l'auteur qu'on ne reproduit pas : demander le GPX.
- **Limites** (`LimitAudit`) : `./gradlew :core:limits --args="tuiles/ [trajets] [graine]"`. Trajets à la limite sur les vraies tuiles, bruit de 4 m, décalage latéral de ±5 m : limite affichée fausse, « Limite X » dit à tort. Sur 9 zones, 2 700 trajets et 606 855 mesures, 289 limites fausses hors des 40 m après un changement, 1 508 dans ces 40 m et 16 avertissements injustifiés.
- **Trajets simulés** (`FieldAudit`) : `./gradlew :core:audit --args="radars.json tuiles/ [trajets] [graine]"`. Trajets de 6 km qui suivent la route comme un conducteur (au hasard aux vrais embranchements), bruit GPS, comparés au trajet réel : radars ratés (dont « au retour » : second passage dans l'autre sens), annonces hors route, « prochain » faux, faux flash, annoncé deux fois. Sur 9 zones (graines 1 et 17), 7 200 trajets et 541 passages devant un radar, aucun radar raté, aucun radar hors trajet annoncé à plus de 500 m, aucun faux flash hors trajet. Il reste 191 alertes vers une bifurcation proche et 65 « prochain » erronés sur 56 535 mesures.
- **Radar par radar** (`RadarSweep`) : `./gradlew :core:sweep --args="radars.json tuiles/ [variantes] [graine] [id]"`. Chaque radar, par chaque sens qu'il mesure, par une route tirée au hasard en remontant les vrais embranchements, avec des variantes (vitesse de 55 à 100 % de la limite et parfois au-dessus, bruit de 2 à 12 m, sans Doppler, arrêt en chemin, points perdus, départ de Zenith juste avant le radar). Classement : ok, jamais annoncé, suivi sans annonce, annoncé tard (moins de 6 s), distance dite plus grande que la vraie, en double, après le radar, passé sans le dire, alerte de route de côté (doute gardé exprès). Un identifiant en dernier argument trace chaque seconde (`nom#id` de la route). Comparable d'un passage à l'autre (un dé par arrivée) ; liste les radars non testés. Sur 9 zones (5 variantes, graines 1 et 17), 632 radars testables, 40 sans trajet, 8 978 arrivées dont 7 943 sans anomalie. Les catégories se recoupent, avec notamment 948 alertes de côté, 110 doublons, 45 annonces tardives et 120 passages sans confirmation.

- Pour vérifier les traversées de carrefour près d’un radar, rejouer la D 62 à côté de la D 606 (`fr-51439`, tuile 95_7, trajet 107, graine 1) et le test de croisement dans `DetectionReliabilityTest`.

## Limites connues

- Bretelles parallèles : la voiture reconnue sur la bretelle d'à côté, le passage n'est pas compté (`fr-51544`). C'est l'essentiel des « passé sans le dire » restants, avec des feux rouges de Lille et des départs de Zenith juste avant le radar.
- Un radar posé sur un boulevard et son tunnel, annoncé une fois puis muet au second passage dans le même sens (`fr-143`, trajet simulé).
- En tunnel, la voiture est supposée garder sa vitesse d'entrée : dans un bouchon, un radar est annoncé trop tôt, puis de nouveau au retour du GPS.
- Simulation seulement : un radar dans un tunnel sous une route de surface du même sens (tunnel de la Joliette) n'est pas vu si le bruit place la voiture sur la route du dessus. En vrai, le GPS se coupe et la voiture continue sur la route reconnue à l'entrée.
- « Suivi sans annonce » : radars annoncés tôt par une route de côté (distance dite plus courte) puis suivis ; l'île les montre.
- Sens inconnu = alerte dans les deux sens : plus d'alertes de « route de côté ». C'est le prix du doute, voulu.
- Cas de l'auteur non reproduit (16/11/2026) : un radar passé sans rien dire, une distance qui monte de 1 à 1,6 km puis disparaît. Il faut le GPX du trajet.

## Non vérifié sur un téléphone

- Rien de cette fiche n'a tourné sur un téléphone : tout vient des tests, des bancs et de la démo.
- En particulier : un long tunnel, un demi-tour devant un radar, « GPS introuvable » au départ, vitesse à 0 pendant les premières secondes du GPS, délais de « GPS perdu » dans une maison et en ville, annonce des voitures radar avec les vraies tuiles, rappel d'un radar avec la vraie distance.
