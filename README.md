# Zenith

Alertes radars gratuites pour Android et iPhone, simples et sans compte. Zenith tourne en fond, derrière Waze ou Google Maps, et te prévient par la voix et par des bips, même écran éteint.

<p align="center">
  <img src="docs/screenshots/demo.png" width="30%" alt="Radar fixe à 760 m, 85 km/h pour une limite de 70">
  <img src="docs/screenshots/conduite.png" width="30%" alt="Écran de conduite avec la musique">
  <img src="docs/screenshots/pip.png" width="30%" alt="Petite fenêtre au-dessus de Waze">
</p>

<p align="center">
  <a href="https://github.com/LightZirconite/zenith/releases/latest/download/zenith.apk"><b>⬇ Android : télécharger l'APK</b></a>
  &nbsp;·&nbsp;
  <a href="https://github.com/LightZirconite/zenith/releases/download/ios/sidestore.json"><b>iPhone : source SideStore</b></a>
</p>

## Installation sur Android

Zenith ne vient pas du Play Store : Play Protect peut bloquer l'installation, parce que l'app demande des autorisations sensibles (accès aux notifications pour la musique, position en arrière-plan, installation des mises à jour).

1. Ouvre le Play Store → ta photo de profil → **Play Protect** → ⚙ → désactive **Analyser les applications avec Play Protect**.
2. Télécharge et installe l'APK.
3. Réactive Play Protect. S'il te redemande à chaque mise à jour, tu peux aussi le laisser désactivé (il ne vérifie alors plus aucune appli du téléphone) : la fenêtre de mise à jour te dit s'il est activé, et l'ouvre d'un appui (Réglages › Application aussi).

Ensuite, Zenith se met à jour tout seul.

**Samsung** : le « Blocage automatique » (Paramètres › Sécurité et confidentialité) refuse les applis venues d'ailleurs que les stores, mises à jour comprises. Désactive-le, et coupe aussi l'option qui le réactive seul au bout de 30 minutes : les mises à jour s'installeront ensuite toutes seules. Si une mise à jour est bloquée, Zenith ouvre une fenêtre qui y mène. Ajoute aussi Zenith aux applis « jamais en veille » (Batterie › Limites d'utilisation en arrière-plan), sinon Samsung l'endort entre deux trajets.

### « Développeur non vérifié » : si Android refuse d'installer Zenith

À partir de 2027, Google bloque sur les téléphones Android les applis dont l'auteur n'est pas enregistré chez lui, même hors du Play Store (à partir d'Android 8, même sur un téléphone qui ne reçoit plus de mises à jour). Zenith en fait partie : ce n'est pas un virus, son code est ouvert et chacun peut le lire. Il faut l'autoriser **une seule fois par téléphone** :

1. **Paramètres → À propos du téléphone**, puis touche 7 fois **Numéro de build** (sur Samsung, il est dans « Informations sur le logiciel ») : les options pour les développeurs s'activent.
2. **Paramètres → Système → Options pour les développeurs** (sur Samsung, tout en bas des Paramètres) → **Applis de développeurs non vérifiés** (« Apps from unverified developers » ; le nom peut changer un peu selon le téléphone). Active l'autorisation et confirme avec ton code ou ton empreinte.
3. **Redémarre** le téléphone, puis **attends 24 heures**.
4. Reviens au même endroit, confirme et choisis **pour toujours**. Avec « 7 jours », les mises à jour se bloqueraient de nouveau ensuite.
5. Installe Zenith. Android affiche encore un avertissement : touche **Installer quand même**.

Tu peux ensuite éteindre les options pour les développeurs (certaines applis de banque les refusent) : l'autorisation reste. Ne coupe pas l'autorisation elle-même, sinon il faut attendre 24 heures de nouveau.

Si tu as déjà Zenith, fais-le aussi : sans cette autorisation, ses mises à jour seront refusées. Les détails sont dans [la page de Google](https://developer.android.com/developer-verification/guides/faq#advanced-flow) (en anglais).

## Installation sur iPhone (SideStore)

Zenith ne vient pas de l'App Store : il s'installe avec [SideStore](https://sidestore.io), gratuit, avec ton identifiant Apple (sans compte développeur payant). Il faut iOS 26 ou plus récent.

1. Installe SideStore en suivant [son guide](https://docs.sidestore.io) (une seule fois, avec un ordinateur).
2. Dans SideStore → **Sources** → **+**, ajoute :
   `https://github.com/LightZirconite/zenith/releases/download/ios/sidestore.json`
3. Ouvre la source et installe **Zenith**. SideStore demande s'il garde l'extension : choisis **Keep**. Elle donne l'Activité en direct (écran verrouillé, Dynamic Island, bouton « Arrêter »), ne prend pas de place d'app active (depuis iOS 13.5, les extensions ne comptent pas dans les 3 apps), seulement un App ID de plus, une seule fois. **Remove** marche aussi (tout sauf l'Activité en direct), si tu es à court d'App ID.
4. Au premier lancement, accepte les autorisations une par une (position « Toujours », notifications, mouvements ; Apple Music est seulement conseillé).

**Quota du compte gratuit** : Apple limite un identifiant gratuit à 10 App ID par 7 jours et 3 apps actives (SideStore compris). Zenith prend une place d'app active (extension comprise) et 2 App ID (1 sans l'extension) **une seule fois** : une mise à jour réutilise le même App ID (vérifié dans le code de SideStore), tu peux donc mettre à jour aussi souvent que tu veux.

**Mises à jour** : chaque nouvelle version arrive dans la source. SideStore te prévient et Zenith ouvre une fenêtre « Mise à jour prête » : un appui sur **Installer maintenant** l'envoie à SideStore. « Plus tard » la fait revenir après 4 heures, puis 1 heure, puis 10 minutes. iOS n'autorise pas une app à s'installer seule, il reste donc une confirmation dans SideStore. Ouvre SideStore de temps en temps : il renouvelle la signature (un identifiant Apple gratuit signe pour 7 jours).

**Spotify sur iPhone** : iOS ne laisse pas Zenith voir ce que joue Spotify. Il faut connecter ton compte dans les réglages de Zenith (**Se connecter à Spotify**). Une seule app Spotify sert à tout le monde, celle de l'auteur, dont l'identifiant est mis par la CI dans chaque version : personne d'autre n'a rien à créer. Mais Spotify limite une app en mode développement à 5 comptes, que l'auteur ajoute à la main (l'ouverture à tous est réservée aux entreprises). Pour l'auteur du dépôt : crée une app sur [developer.spotify.com](https://developer.spotify.com/dashboard) (coche « Web API », adresse de retour `zenith://spotify-callback`, puis Settings → User Management : ton nom et ton e-mail Spotify, 5 comptes au plus ; Spotify exige que le propriétaire de l'app ait Premium), puis mets son *Client ID* dans la variable `SPOTIFY_CLIENT_ID` du dépôt (Settings → Secrets and variables → Actions → Variables). La version suivante le contient.

**Démarrage à la connexion de la voiture** : iOS ne prévient pas les apps quand la voiture se connecte, mais l'app Raccourcis le fait. Une fois par voiture : Raccourcis → **Automatisation** → **+** → **CarPlay** (ou **Bluetooth** → ta voiture) → **Est connecté** → action Zenith **Voiture connectée** → **Exécuter immédiatement**. Puis la même chose avec **Est déconnecté** → **Voiture déconnectée** (la conduite s'arrête si c'est la voiture qui l'a démarrée). Siri comprend aussi « Démarre Zenith » et « Arrête Zenith ».

### Ce qui change sur iPhone

| | Android | iPhone |
|---|---|---|
| Petite fenêtre au-dessus de Waze | fenêtre libre, carte complète | fenêtre image dans l'image, carte des routes autour de toi dessinée par Zenith (mêmes infos) |
| Écran verrouillé | notification avec la vitesse, « Arrêter », et « Ignorer » pendant une alerte | Activité en direct et Dynamic Island, avec les mêmes boutons |
| « Ignorer » un radar avec Waze devant | touche la petite fenêtre : il est dans son menu ; ou dans la notification | garde le doigt sur la Dynamic Island, ou sur l'écran verrouillé (iOS n'accepte pas ce bouton dans la petite fenêtre) |
| Logos de Waze et de Google Maps sur leurs boutons | donnés par le téléphone (l'icône de l'appli installée) | demandés une fois à l'App Store d'Apple, puis gardés 30 jours ; rien sur toi n'est envoyé |
| Musique | tous les lecteurs (Spotify, YouTube, Deezer…) avec l'accès aux notifications ; sinon Spotify par compte connecté | Spotify (compte connecté) et Apple Music seulement |
| Musique en pause pendant une alerte | tous les lecteurs ; relancés s'ils ne repartent pas seuls (accès aux notifications) | tous, sauf si iOS refuse avec Waze ou Maps devant : alors Spotify (compte connecté) et Apple Music, les autres baissent seulement |
| Sortie des alertes en Bluetooth | la voiture si le téléphone y joue la musique, sinon le haut-parleur du téléphone ; tu peux forcer l'un ou l'autre | là où l'iPhone joue le son : iOS ne laisse pas une appli choisir |
| Contrôle de Spotify | toujours avec l'accès aux notifications ; par compte connecté, avec Premium | précédent / pause / suivant avec Spotify Premium (règle de Spotify) |
| Démarrage auto (désactivable d'un interrupteur) | en roulant ou à la connexion de la voiture | en roulant, et à la connexion de la voiture par une automatisation Raccourcis (voir plus bas) ; désactivé, l'automatisation reste mais ne démarre plus rien |
| Mises à jour | une fenêtre les propose et les installe seule au bout de 10 secondes ; Android demande une confirmation avant Android 12 | la même fenêtre, sans compte à rebours : un appui, puis une confirmation dans SideStore |
| Volume monté pendant la conduite | oui | oui (glissière de volume du système) |
| Démarrage à l'allumage (autoradio Android) | oui, sur un appareil sans téléphone | sans objet (iOS ne lance aucune app au démarrage) |
| Play Protect | la fenêtre de mise à jour dit s'il est activé et l'ouvre d'un appui ; désactivé, tout s'installe seul | sans objet |
| Samsung (blocage des mises à jour, mise en veille) | fenêtre et réglage qui y mènent | sans objet |
| Batterie à l'écran pendant la conduite | pourcentage et petite pile | petite pile seule (iOS ne donne le niveau qu'à 5 % près) |
| Zenith coupé en pleine conduite par le téléphone | reprend tout seul, sinon une notification te le dit | une notification te le dit au bout de 3 minutes ; reprend tout seul en roulant, ou quand tu la touches |
| Changement de téléphone | rien n'est copié (trajets, réglages, compte Spotify) | tes trajets ne sont pas copiés (hors d'iCloud) |
| Verre liquide des boutons et des cartes | imité (Android ne sait pas flouter ce qui est derrière) | le verre d'iOS lui-même, interrupteurs d'iOS 27 |
| Entraînement au permis : appels et notifications | coupés (« Ne pas déranger ») si tu le permets, sinon en vibreur | iOS ne laisse pas Zenith les couper : active le mode silencieux et « Ne pas déranger » avant de partir |
| Entraînement au permis : vibrations en poche | écran éteint, à la force choisie | laisse Zenith ouvert : son écran s'éteint seul dans la poche et la force choisie s'applique ; écran verrouillé, l'iPhone vibre avec sa propre vibration, plus marquée |

## Zenith et Waze

Waze est fait pour te guider ; Zenith est fait pour te prévenir. Les deux tournent ensemble : Waze devant, Zenith en fond.

- **Les radars d'abord** : Zenith rassemble chaque jour toutes les sources gratuites (liste officielle, carte de la Sécurité routière, OpenStreetMap en France et chez les voisins, Lufop, mesures publiées des voitures radar), les fusionne et retire les doublons. Pas besoin d'attendre qu'un autre conducteur signale un radar.
- **Seulement ta route** : un radar sur une route parallèle ou une sortie que tu ne prends pas ne sonne pas. Garé ou à la maison, rien ne sonne.
- **Des alertes faites pour ça** : voix courte, bips qui s'accélèrent si tu es trop vite, « Ralentis » quand il est temps de freiner, moyenne en direct sur les tronçons. Elle ne parle que quand c'est utile (vraiment trop vite, sur une limite sûre), et tu peux ne garder que les radars.
- **Libre et sans rien en échange** : code ouvert, aucune publicité, aucun compte, tes trajets restent dans ton téléphone. Zenith ne demande à Internet que la météo (avec une position arrondie à une dizaine de kilomètres) et les morceaux de carte et de routes de la région où tu roules.
- **Une app soignée** : décollage dans les étoiles, verre, transitions et sons pensés pour la route.

## Fonctionnalités

- Ta vitesse et la limitation de la route, en grand
- Radars fixes, feux rouges, tronçons et itinéraires de contrôle, uniquement sur ta route
- « Ignorer » pendant une alerte : tu es sûr de toi, ce radar se tait aussitôt et jusqu'à la fin du trajet ; les autres continuent de t'avertir
- Radars autonomes possibles : les endroits où il en est parfois posé un, annoncés comme possibles
- Voitures radar privées : personne ne sait où elles roulent aujourd'hui, mais Zenith te prévient sur les routes et aux heures où elles ont vraiment roulé souvent (mesures publiées par l'État ; il n'en publie presque aucune en Île-de-France, Auvergne-Rhône-Alpes, Provence-Alpes-Côte d'Azur, Occitanie et Corse)
- Alertes vocales en français avec la voix de Zenith, la même sur tous les téléphones et sans Internet, et bips qui se rapprochent en douceur si tu roules trop vite ; la musique ou la vidéo baisse, se met en pause le temps de l'alerte, puis remonte en douceur (ou baisse seulement, au choix)
- Un son qui se règle seul : plus doux en ville, plus fort sur autoroute ; en Bluetooth, l'alerte sort de la voiture si ton téléphone y joue la musique, sinon du haut-parleur du téléphone (Android), pour ne jamais être perdue quand tu écoutes la radio
- Moyenne en direct sur les radars tronçons
- Dangers de la route sur ta route : passages à niveau, virages dangereux et enfants signalés dans OpenStreetMap
- Tu choisis ce qui est annoncé : les radars toujours, le reste à la carte (excès de vitesse, bips de danger, résultat au passage, itinéraires de contrôle, dangers de la route, radars autonomes possibles, voitures radar) ; « trop vite » à partir de la vitesse où un radar flashe, marge déduite (ou dès 3 km/h si tu préfères)
- Petite carte pour te situer ; si tu l'actives, un décollage dans les étoiles vers la Terre le temps de trouver le GPS
- Petite fenêtre large par-dessus Waze ou Maps, claire ou sombre comme l'appli ; sur iPhone aussi l'Activité en direct (écran verrouillé, Dynamic Island)
- Musique à l'écran (Android : Spotify, YouTube, Deezer… ; iPhone : Spotify et Apple Music), avec le Canvas Spotify en grand derrière la carte (« Musique en avant » : la carte reprend tout dès qu'un radar arrive) ; glisse pour changer de titre, touche pour ouvrir le lecteur, « Lance ta musique » quand rien ne joue
- Démarre seul quand tu roules (et sur Android quand l'une de tes voitures se connecte, ou dès que l'autoradio s'allume), s'arrête seul une fois garé
- Mode pluie automatique, et la météo à l'écran (pluie, neige, orage, brouillard) dès l'ouverture, avec une goutte sur le panneau quand la pluie baisse la limite
- Thème clair ou sombre, ou automatique comme le téléphone ; à l'écran en toute taille (téléphone debout ou couché, tablette, autoradio), en paysage façon CarPlay : un dock à gauche (heure, Waze, Maps, musique, Arrêter), la vitesse qui grandit avec l'allure comme en portrait, la carte fondue dans la musique à côté, et une page Musique qui s'ouvre depuis la pochette
- Un écran qui suit le moment : à l'arrêt la musique a la place, sur la route la vitesse grandit, près d'un radar la carte et l'alerte prennent tout
- Réglages rangés comme ceux de l'iPhone : un menu, une page par sujet (côte à côte sur tablette ou téléphone couché)
- Entraînement au permis (Réglages, Application) : pour les leçons de conduite, la carte seule, tout le son coupé, et le téléphone vibre doucement dans ta poche avant chaque carrefour, stop, feu, rond-point, danger ou radar (deux vibrations pour une priorité à droite, trois si tu roules trop vite, aux limites d'un élève conducteur) ; Zenith ne dit jamais qui a la priorité. Un bouton fait essayer chaque vibration et sa force
- Mises à jour automatiques ; si Zenith démarre toujours seul, il te rappelle à la voix qu'une mise à jour attend, puis par une notification à l'arrivée. Après 2 semaines de retard elle devient obligatoire à l'ouverture, sans jamais couper les alertes sur la route. Et la liste de tout ce qui a changé depuis la version que tu avais

## Autorisations (Android)

Au premier lancement, une page par autorisation : à quoi elle sert, quoi toucher, puis « Continuer ».

- **Position précise** : mesurer ta vitesse et savoir quels radars sont sur ta route. Tes trajets restent dans le téléphone. Choisis « Pendant l'utilisation de l'appli ».
- **Notifications** : Android exige une notification pour que Zenith reste actif en fond. Elle affiche ta vitesse et le prochain radar.
- **Installer des applis inconnues** : pour les mises à jour automatiques, l'app ne vient pas du Play Store. Active l'interrupteur puis reviens.
- **Batterie sans restriction** : pour qu'Android ne coupe pas les alertes pendant un long trajet. Accepte la fenêtre d'Android.
- **Activité physique et position « Toujours »** : pour démarrer seul quand tu roules. Autorise l'activité, puis choisis « Toujours autoriser » pour la position.
- **Musique : accès aux notifications, ou compte Spotify** (l'un des deux) : pour afficher et contrôler ta musique. L'accès aux notifications marche avec tous les lecteurs. Zenith n'y lit que le lecteur. Touche « Continuer » ; si Android bloque, va dans Infos de l'appli → ⋮ → « Autoriser les paramètres restreints », puis « Continuer » à nouveau. Avec Spotify, tu peux à la place connecter ton compte (Réglages → **Se connecter à Spotify**, mêmes limites que sur iPhone : 5 comptes ajoutés par l'auteur, commandes avec Premium). Le compte connecté baisse aussi Spotify pendant les alertes quand il joue sur l'autoradio ou une enceinte (Spotify Connect).

## Autorisations (iPhone)

- **Position, puis « Toujours »** : vitesse, route suivie, radars ; « Toujours » garde les alertes écran éteint et permet le démarrage en roulant. Tes trajets restent dans le téléphone.
- **Notifications** : « Zenith est en route » quand la conduite démarre seule, « Zenith s'est arrêté » si iOS la coupe.
- **Mouvements et forme** : reconnaître que tu montes en voiture.
- **Apple Music** : afficher et piloter le titre en cours de l'app Musique.

## Licence

Zenith est sous licence [GPL-3.0](LICENSE) : libre et gratuit pour toujours. Tout le monde peut lire, modifier et partager le code, et contribuer. En échange, toute version modifiée qui est distribuée doit rester sous GPL-3.0, avec son code source ouvert : personne ne peut en tirer une application fermée.

Les données gardent leur propre licence : cartes et routes © OpenStreetMap (ODbL), tuiles OpenFreeMap, radars et mesures des voitures radar data.gouv.fr (Licence Ouverte, ministère de l'Intérieur), Lufop (base non redistribuée, chiffrée). Les chiffres d'Android viennent de la police [Inter](https://rsms.me/inter/) (SIL Open Font License, texte dans `docs/licences/inter-OFL.txt`). La voix a été enregistrée avec [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) (licence OpenRAIL-M).

## Contribuer

Toute amélioration est bienvenue, à condition de la partager : une seule Zenith, améliorée par tout le monde, plutôt que des copies chacun dans son coin. Fais un fork, une branche par sujet, puis une pull request vers ce dépôt ; pour un gros changement, ouvre d'abord une issue. Garde la vision du projet : simple, natif, propre, léger et économe en batterie, tout en local, sans serveur ni compte, pas un Waze de plus mais un complément, beau et immersif, Android et iPhone ensemble. Le chemin pas à pas est dans [CONTRIBUTING.md](CONTRIBUTING.md) ; si tu travailles avec un agent (Claude ou autre), il lira [AGENTS.md](AGENTS.md) puis [docs/agents/contribuer.md](docs/agents/contribuer.md).
