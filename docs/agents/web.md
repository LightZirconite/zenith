# Web installable

Le Web accompagne chaque évolution d’Android et de l’iPhone dans le même travail. Une fonctionnalité présente sur un seul écran doit aussi être vérifiée dans la démo et, si elle existe, la petite fenêtre. Lire aussi les fiches du sujet. Comparer les trois versions en portrait, en paysage, petit écran et tablette, clair et sombre.

## Règles partagées

- Les trois plateformes compilent `core/src/main`. Ne pas recopier une règle dans le JavaScript. Les adaptations Kotlin/JS sont dans `web/src/jsMain/kotlin`. Toute nouvelle règle commune a un test dans `core`.
- `Drive.kt` appelle `DrivingSession`, `Announcer`, `Speech`, `Cockpit`, `Gauge`, `Island`, `TripStats`, `DemoDrive` et les mêmes règles GPS, météo et entraînement. `Map.kt` partage le calcul de la carte locale. Le navigateur travaille dans `worker.js`. Les échanges utilisent des objets simples et des millisecondes converties entre Long et Number.
- `home.js` et `drive.js` rendent les vues avec leurs feuilles de style. Comparer chaque libellé et valeur par défaut aux vues natives. Les secrets ne vont jamais dans le site. Les permissions exigibles sont demandées au début sans bouton pour les ignorer. Seul le raccourci reste facultatif.
- À l’étape « Ta position », un accord explicite suffit même si le premier point GPS tarde. Sur iPhone, le navigateur peut encore indiquer `prompt` après avoir fourni une position. Cette position valide l’accès pour la page en cours. Au rechargement après l’accueil initial, vérifier les droits ambigus par une lecture courte, sans conserver de coordonnées. Pour la boussole, seul un accord du navigateur suffit. Si un geste est exigé, garder l’étape. Un refus ou un retrait le bloque à nouveau. Vérifier les deux ordres d’arrivée dans `web/test/browser.mjs`.
- Sur iPhone, le ciel de l’accueil est noir la nuit. En portrait garder les espaces de la colonne native et la place de la barre système. La pastille est dessinée par Zenith. Seul le fond noir peut rejoindre la caméra, le texte et les cibles restent sous la zone réservée.
- Le site reprend les chiffres Inter, l’icône, les WAV, la voix et la route de démonstration du dépôt. Les mêmes enregistrements Opus sont aussi remballés en CAF pour Safari. Le son du vol est produit sur les trois plateformes par `FlightAudio`.
- MapLibre GL JS sert la carte OpenFreeMap comme sur les téléphones. L’archive officielle est figée et contrôlée par empreinte. En cas d’indisponibilité ou aux niveaux Minimal et Essentiel, garder la carte locale. `WebFluid` partage les seuils et paliers de `MapRelief`. Le navigateur ne mesure que lorsque Zenith est visible, au premier plan et hors petite fenêtre. Dessiner la boussole et les épingles sans redessiner les rues. Playwright Core ne sert qu’aux essais.
- Comme sur iPhone, demander les icônes des raccourcis à Apple et les garder 30 jours. Le navigateur ne sait pas si Waze et Maps sont installés. Proposer leurs liens universels. Ne jamais intégrer les logos au dépôt. Dans la petite fenêtre, charger styles et polices depuis la page principale pour qu’ils soient disponibles hors ligne.
- Le stockage de la page peut être effacé par le navigateur. Une page masquée ne reçoit plus de positions. Retirer le suivi, arrêter le son et prévenir quand la page est masquée. Le départ automatique est actif par défaut sur les trois plateformes. Expliquer dès la demande de localisation comment le couper. Sur le Web, observer seulement depuis l’accueil visible et autorisé, hors réglages et suspension. Utiliser `DriveConfirm` et `AutoStartPause` du cœur. Le Web ne sait pas écouter la connexion de la voiture pendant que Zenith est fermé. Autres limites dans [le guide](../web.md).
- Ne jamais faire passer un écart de code pour une interdiction du navigateur. Les interfaces natives et Web ont des moteurs de rendu différents. Les tests ne prouvent pas à eux seuls une identité visuelle ou sonore.

- La vitesse utilise `SpeedStabilizer` à chaque point utilisable. La cadence des autres traitements, GPX compris, vient de `pipelineDue`. Le moteur émet les états et les échéances de la pastille. La petite fenêtre suit le même trajet et utilise sa propre projection locale, y compris si la carte principale est en ligne.
- Une page visible sans le focus peut afficher une notification silencieuse avec `RadarNotice`. À la disparition de l’alerte, la retirer. Vérifier le trajet et le radar avant de traiter une action. Les seuls diagnostics partageables sont des champs connus, sans trace, adresse, message d’erreur brut ou position. Conserver le relevé de fluidité du dernier trajet de la version.
- Respecter les délais de `conduite.md` pour les listes de radars et le manifeste. Valider les listes avec `RadarPack.forUse` avant remplacement, conserver le cache en cas de panne. Ouvrir les tuiles locales avant le réseau. `TileCache` décide du renouvellement et du ménage. Les nouveautés reprennent les titres destinés aux conducteurs sur les 50 dernières révisions de la branche, regroupés par `ReleaseNotes`.

## Essais

Depuis la racine, avec le JDK du projet, Python 3, Node 24, Chromium et le module de test Playwright Core accessible à Node.

```bash
./gradlew -Pzenith.web=true :core:test :web:compileProductionExecutableKotlinJs --no-configuration-cache
python3 web/package.py --prepare sample
python3 web/package.py
node web/test/drive.mjs
node web/test/sound.mjs
node web/test/cockpit.mjs
node web/test/browser.mjs
```

Le premier test compare les réglages Android et les valeurs booléennes communes d’iOS aux contrôles et valeurs par défaut du Web, puis rejoue la démo avec le moteur compilé. Pour un réglage nouveau, vérifier son effet réel et les écrans sur les trois plateformes. Les exclusions spécifiques au système sont explicites dans le test. Le deuxième teste le son et les commandes de musique avec un lecteur simulé. Le troisième vérifie les commandes et formats de l’écran de conduite dans Chromium. Le dernier sert localement le résultat sous `/zenith/` le temps du test. Il couvre les autorisations, les réglages, la rotation, l’arrêt, la suspension, le GPS simulé, la lecture d’une vraie tuile, le lancement de la voix, le retour au premier plan, une mise à jour à l’arrêt, le redémarrage et la conduite sans réseau et l’export GPX, le départ automatique, sa suspension après un arrêt volontaire, le rapport de plantage et la petite fenêtre quand le navigateur la propose. Vérifier séparément Safari sur iPhone, le son avec la musique, l’éviction du cache, le GPS en véhicule et les permissions après mise à jour.

Pour contrôler localement la version entière, utiliser `python3 web/package.py --prepare all` puis `python3 web/package.py --complete` avant les deux tests. Le site obtenu dans `web/build/site/` doit être servi depuis un contexte sécurisé (HTTPS ou boucle locale). Le navigateur ne reçoit que les tuiles utiles au trajet.

## Mise en ligne et fraîcheur

- `web.yml` vérifie le site après une modification d’une des trois versions. Un échantillon ne doit jamais être publié. `--prepare all` et `--complete` n’acceptent que le manifeste, les deux listes fusionnées et les routes de la release publique `data`. Les URL de téléchargement de la release ne permettent pas une lecture directe par le navigateur depuis Pages.
- L’activation de la publication est réservée à l’auteur sur demande explicite. Configurer GitHub Pages avec GitHub Actions et activer la variable de dépôt `ZENITH_WEB_PAGES=true`. Le site entier est alors déployé depuis `main`. Les mises à jour de données reprennent la révision déjà en ligne. Ne jamais activer Pages ni cette variable pour un test.
- `WebTheme` réutilise la position de conduite et `ThemeClock`. Sans position, comparer le décalage horaire actuel aux décalages de janvier et juillet. Actualiser chaque minute visible et au retour au premier plan. Respecter les variantes manuelles.
- `roadMusic` dans le moteur Web renouvelle la baisse aux péages et passages à niveau. Seul Spotify Connect sur appareil distant compatible est accessible. `music.js` distingue le passage, les alertes et le décollage pour rendre la musique au bon moment, même si le GPS ou la page s’arrête.
- Spotify reste facultatif. Comme sur iPhone, proposer « Se connecter » ou « Pas de Spotify » à l’accueil après les autorisations et les fenêtres prioritaires. Mémoriser le refus dans ce navigateur, garder le même accès dans Musique et attendre la fin du retour de Spotify avant toute invitation. Pour l’activer, le client public du projet doit accepter l’URL de retour HTTPS exacte du site, avec la barre finale. L’identifiant public `SPOTIFY_CLIENT_ID` vient des variables du dépôt. Ne jamais placer un secret Spotify dans les fichiers statiques.
- Le service worker vérifie une version complète du site avant de remplacer la précédente. La mise à jour s’applique automatiquement sur l’accueil libre, après le retour de Spotify et le résumé. Attendre pendant une conduite, une pause ou dans les réglages. Si un autre onglet est ouvert, conserver le choix manuel. Les fichiers de données ont un cache distinct. Un téléchargement raté ne remplace jamais la dernière copie lisible. Contrôler la taille et la bande passante de Pages avant diffusion à grande échelle.
