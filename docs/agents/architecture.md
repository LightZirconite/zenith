# Architecture, CI et formats des données

Fiche pour les agents : modules, workflows GitHub, fichiers publiés et leurs formats, commandes, compilation. Les règles valables pour toute tâche sont dans `AGENTS.md`.

## À ne pas casser

- **Trois versions, un seul cœur**. Android en Kotlin et Compose, iPhone en SwiftUI avec Kotlin/Native, Web installable en HTML, CSS et Kotlin/JS. Les trois compilent `core/src/main`. Voir [Web](web.md) pour le site statique, les essais et la synchronisation des données.
- **`core/src/main` est du Kotlin pur** : aucun `java.*`, `javax.*`, `String.format`, `synchronized`, `System.*`. Ce qui exige la JVM va dans `core/src/jvm`.
- **Aucun serveur.** Les données sont de simples fichiers de la release GitHub `data`, fabriqués par la CI. Supabase, Firebase, Cloudflare D1, VPS : écartés.
- **La release `data` (et la release `ios`) est prerelease et jamais latest** : sinon `releases/latest/download/zenith.apk` casse.
- **Seul `main` publie** : `release.yml`, `data.yml` et `radars.yml` lancés sur une autre branche s'arrêtent à leur première étape. Pour compiler une branche : `build-apk.yml` (lancement manuel) et `ios.yml`.
- **Publication Android seule, sans Mac**, si l’auteur préfère regrouper les changements iPhone pour plus tard. Garder les trois versions à jour dans le code. Mettre `[skip ci]` dans le corps du dernier commit envoyé sur la branche et dans le message de fusion sur `main`. Lancer manuellement `build-apk.yml` sur la branche, puis après validation et fusion, `release.yml` sur `main`. Vérifier qu’aucun `ios.yml` ne démarre. La prochaine publication iPhone reprendra les changements depuis le dernier build de sa source.
- **Formats partagés à garder identiques des deux côtés** : indices de classe de route (`CLASSES` dans `pipeline/build_roads.py` et `core/DataPacks.kt`), genres de danger (`core/HazardKind` et `build_roads.py`), créneaux des voitures radar (`core/PatrolSlots` et `build_patrols.py`).
- **Une nouvelle clé dans un fichier publié doit être ignorée par les anciennes versions de l'app** (ajout à la fin, jamais de changement de sens d'un champ existant).
- **`versionCode` = numéro d'exécution de `release.yml`** (`ZENITH_BUILD_NUMBER`). Ne jamais le coder en dur.
- **Clé de signature et clé de la base Lufop : jamais régénérées.** Une autre signature empêche les mises à jour ; sans la clé Lufop, la base accumulée est perdue.
- **Ne jamais accepter les licences du SDK Android à la place de l'auteur**, ni lui demander d'installer quoi que ce soit : la CI est la référence de compilation.
- **MapLibre : `android-sdk-opengl` seulement** (jamais `android-sdk` ni `android-sdk-vulkan`, voir `docs/agents/conduite.md`). APK `arm64-v8a` seul.
- **Rien de secret dans le dépôt** (il est public) : clés en secrets GitHub, base Lufop jamais en clair.

## Modules et dossiers

```
core/      Kotlin pur, testé : géo, Kalman, map-matching, horizon routier,
           moteur d'alertes, règles FR, lecture des packs et des tuiles, GPX, DrivingSession
           (pipeline déterministe : replay = direct), règles d'écran (Cockpit, Island), démo.
  src/main   compilé pour Android, iOS et Web.
  src/jvm    ce qui exige la JVM : Replay, FieldAudit, LimitAudit, RadarSweep, GpxJvm (relecture GPX),
             Phrases (`./gradlew -q :core:phrases` : tout ce que la voix peut dire), CanvasFinder (cache Canvas), DemoDriveJvm (ressource de la démo).
  src/main/resources/demo/roads_85_19.json   tuile de Corse de la démo, embarquée.
core-ios/  Kotlin/Native : les sources de core/src/main compilées en ZenithCore.xcframework (statique,
           iosArm64). src/iosMain : Bridge.kt et Views.kt (l'entrée de Swift), GzipSource.kt (tuiles en flux),
           WholeFile.kt (copies prêtes à lire).
app/       Android, Compose (app/src/main/kotlin/zenith/app) : couche mince. DriveService, DriveData,
           DriveScreen, DriveMap (MapLibre), Welcome, AlertSounds, TripRecorder, Updater…
ios/       iPhone, SwiftUI : project.yml (XcodeGen), Zenith/ (App, Audio, Core, Drive, Music, Pip, UI),
           ZenithWidget/ (Activité en direct), Shared/ (commun à l'app et au widget).
web/       Interface Web et adaptateur Kotlin/JS. Assemblage du site statique par package.py.
sounds/    Les sons des trois versions : tones/ (alertes), ui/ (boutons), voice/ (la voix, un fichier par morceau de phrase).
pipeline/  Python : build_roads.py, build_radars.py (osm | merge), check_data.py (dernier contrôle avant
           publication), build_patrols.py, harvest_lufop.py, lufop_db.sh ; tests/ (unittest).
scripts/   release_assets.sh (liste des fichiers d'une release), release_upload.sh (envoi vérifié),
           sounds.py et voice.py (fabriquent sounds/, à la main), voice_caf.py et check_voice.swift (la voix pour iOS),
           release_notes.py (texte « Nouveautés »), baristore_source.py (source de l'iPhone),
           setup-signing.sh (clé de signature, une seule fois).
.github/workflows/   release, build-apk, ios, web, data, radars, wake, pipeline.
```

- `ios/` suit le découpage de `app/` : `DriveEngine` = `DriveService`, `DriveModel` = `DriveState`, etc. Chaque fichier Swift dit en tête de quel fichier Android il est le portage.
- `:core-ios` n'est inclus dans Gradle que sur macOS ou avec `-Pzenith.ios=true` (`settings.gradle.kts`).
- Toute logique testable va dans `core` avec des tests ; `app` et `ios` restent des couches minces.
- Android : `namespace` et `applicationId` `zenith.app`, `minSdk` 26, `targetSdk` 36, `compileSdk` 37. iOS : identifiant `io.github.lightzirconite.zenith` (extension `.LiveActivity`), iOS 26 minimum, Swift 5.
- Google Play Services seulement pour la détection de conduite (`play-services-location`) et pour savoir si Play Protect est activé (`play-services-safetynet`, mêmes bibliothèques de base), facultatif.

## Les workflows

| Workflow | Se lance | Fait | Publie |
|---|---|---|---|
| `release.yml` | push sur `main` touchant `app/**`, `core/**`, `sounds/**`, `gradle/**`, `*.gradle.kts`, `gradle.properties` ou lui-même ; lancement manuel (refusé hors de `main`) | `:core:test`, lint Android 10, APK signé | release `v0.1.N` marquée latest, avec `zenith.apk` et le texte des nouveautés |
| `build-apk.yml` | chaque pull request ; lancement manuel sur n'importe quelle branche | `:core:test`, lint Android 10, APK debug | rien : l'APK est un artefact (`zenith-debug-apk`) |
| `ios.yml` | push (toute branche) ou pull request touchant `ios/**`, `core/src/main/**`, `core-ios/**`, `sounds/**`, `gradle/**`, `*.gradle.kts`, `gradle.properties`, `scripts/baristore_source.py`, les scripts de la voix ou lui-même ; lancement manuel | `:core:test`, framework Kotlin/Native, XcodeGen, IPA non signée | sur un push sur `main` seulement : release `ios` (`zenith-N.ipa`, `zenith.ipa`, `baristore.json`) ; ailleurs un artefact (`zenith-ipa`) |
| `web.yml` | push sur une des trois versions ou lancement manuel. Après les mises à jour des données si le site est activé | cœur, compilation Kotlin/JS, parité, démo et navigateur | GitHub Pages depuis `main` uniquement après activation explicite. Voir [Web](web.md). |
| `data.yml` | lancé par la chaîne `radars` quand le manifeste a plus de 7 jours, et le lundi par `wake.yml` ; lancement manuel (refusé hors de `main`) | extrait OSM France → tuiles, `osm_radars.json`, routes des voitures radar, puis fusion des radars ; une fois par mois, caméras OSM des pays voisins | fichiers de la release `data` |
| `radars.yml` | chaîne qui se relance seule toutes les 3 à 5 h ; `wake.yml` ; push de ce fichier sur `main` ; lancement manuel (refusé hors de `main`) | récolte Lufop (150 requêtes au plus sur 24 h glissantes) puis fusion | `radars.json`, `radars_abroad.json`, `official.json`, `lufop.json.enc` (+ `.bak`) |
| `wake.yml` | 6 crons par jour et un le lundi ; lancement manuel (sans effet hors de `main`) | lance `radars.yml` ou `data.yml` ; une fois par jour, échoue si leur dernier passage a échoué, pour que GitHub prévienne l'auteur | rien |
| `pipeline.yml` | push (toute branche) ou pull request touchant `pipeline/**`, `scripts/release_*.sh` ou lui-même ; lancement manuel | tests Python du pipeline et de l'envoi | rien |

- **Un push sur `main` qui ne touche que de la documentation ne publie rien.** Un push qui touche `app/`, `core/` ou `sounds/` publie une version Android que les téléphones installent seuls ; un push qui touche `ios/`, `core/src/main` ou `sounds/` publie un build iPhone.
- **Numéros de version** : `0.1.N`, où N est le numéro d'exécution du workflow qui publie. Android (`release.yml`) et iPhone (`ios.yml`) ont donc chacun leur compteur : le même commit n'a pas le même numéro sur les deux.
- **Lint Android 10** (`:app:lintDebug`, dans `release.yml` et `build-apk.yml`) : `NewApi` en erreur sur `app` et sur `core` (`checkDependencies`, plugin `com.android.lint` sur `core`). Tout appel à une API plus récente sans test de version fait échouer la compilation. Le rapport est affiché dans le journal.
- **`ios.yml`** : runner `xcode-27` (macOS, Xcode 27, SDK d'iOS 27), aucune signature (`CODE_SIGNING_ALLOWED=NO`), projet Xcode généré par XcodeGen (jamais de `.xcodeproj` dans git). Les erreurs de compilation Swift sont regroupées dans l'étape « Build errors » ; l'étape « Core as Swift sees it » affiche ce que Swift voit du pont. Groupe `ios-<branche>` : sur une branche, un nouveau push annule la compilation en cours ; jamais sur `main`.
- **Identifiant Spotify** : variable de dépôt `SPOTIFY_CLIENT_ID`, donnée par la CI aux trois versions (`BuildConfig` sur Android, `Info.plist` sur iOS, `config.js` sur le Web). Une PR venue d'un fork ne reçoit ni secrets ni variables : l'appli compilée n'a pas l'identifiant, c'est normal.
- **Texte des nouveautés** (`scripts/release_notes.py`) : titres des commits `feat:`, `fix:`, `perf:` qui touchent `app/`, `ios/`, `core/`, `core-ios/`, depuis la version précédente (tag `v0.1.*` sur Android, champ `commit` du premier build de la source sur iPhone ; les textes passés y restent dans `history`). Le titre d'un tel commit est donc lu par les conducteurs.
- **Source de l'iPhone** (`baristore.json`, format AltStore, lue par BariStore et LiveContainer ; `scripts/baristore_source.py`) : les 5 derniers builds y sont listés ; la CI retire de la release les IPA qui n'y sont plus. La source précédente doit se relire avant de publier, sinon le job s'arrête (les anciennes IPA seraient supprimées).

### Groupes de concurrence

- `release` : une publication Android à la fois, jamais annulée.
- `data-release` : la tâche `radars` de `data.yml` (la fusion) et la tâche `radars` de `radars.yml`. Elles publient les mêmes fichiers.
- `data-tiles` : la tâche `build` de `data.yml` (tuiles et radars OSM). `data-abroad` : sa tâche `abroad`.
- **Rien d'autre n'attend ni ne dort dans `data-release`** : GitHub ne garde qu'une exécution en attente par groupe et annule l'ancienne. D'où les tuiles hors du groupe, l'attente aléatoire dans `wake.yml`, et les tâches `guard` et `next` (la pause de 3 à 5 h) de `radars.yml` hors du groupe.
- Seule exception : `release_upload.sh` attend 10 à 50 s entre deux essais quand GitHub refuse un fichier (deux minutes et demie en tout). Attendre là coûte moins qu'une publication à moitié faite.
- Le fonctionnement de la chaîne autonome (relances, crons qui ne partent pas, passage fantôme) est dans `docs/agents/donnees.md`.

### Compiler une branche depuis une session

`build-apk.yml` a bien `workflow_dispatch`. Les runners sont gratuits et illimités (dépôt public). Si `gh workflow run` est refusé (sessions cloud), passer par l'API :

```bash
# Lancer build-apk sur la branche (elle doit être poussée)
gh api -X POST repos/LightZirconite/zenith/actions/workflows/build-apk.yml/dispatches -f ref=<branche>

# Lire les dernières exécutions de la branche (build-apk et ios)
gh api "repos/LightZirconite/zenith/actions/runs?branch=<branche>&per_page=5" \
  --jq '.workflow_runs[] | "\(.id) \(.name) \(.status) \(.conclusion) \(.html_url)"'

# Étapes d'une exécution, puis journal d'une tâche
gh api repos/LightZirconite/zenith/actions/runs/<id>/jobs --jq '.jobs[] | .id, (.steps[] | "  \(.name): \(.conclusion)")'
gh api repos/LightZirconite/zenith/actions/jobs/<id de la tâche>/logs
```

- `ios.yml` part seul à chaque push de la branche qui touche ses chemins ; sinon le lancer de la même façon (`workflows/ios.yml/dispatches`).
- Ne jamais lancer `release.yml`, `data.yml` ni `radars.yml` sur une branche : ils s'arrêtent tout de suite, exprès.

## Release `data` (la « base de données »)

| Fichier | Produit par | Contenu |
|---|---|---|
| `radars.json`, `radars.json.gz` | data.yml, radars.yml | Fusion officiel (data.gouv + carte Sécurité routière) + OSM + Lufop + SCT + Bruxelles Mobilité, France et bords ; `zones` = itinéraires de contrôle. L'app lit la copie `.gz`, sinon l'autre, que les anciennes versions demandent encore |
| `radars_abroad.json`, `radars_abroad.json.gz` | data.yml, radars.yml | Radars hors de France, même format sans `zones` ; lu par l'app seulement à l'étranger |
| `official.json` | data.yml, radars.yml | Dernière copie valide des deux sources officielles et cache des détails de la carte : si une source tombe, la fusion reprend sa copie |
| `osm_radars.json` | data.yml | Caméras et relations `enforcement` OSM de France ; `places` = villes et villages `[nom, lat, lon, rang]` |
| `osm_abroad.json` | data.yml (tâche `abroad`, quand le fichier a 28 jours ou plus) | Même format pour onze pays voisins (`generated`, pas de villes) |
| `road_sources.json.gz` | data.yml | Radars fixes de Catalogne et Bruxelles, passages à niveau et panneaux d’agglomération. Chaque inventaire contient ses points, son crédit et sa date de collecte. Les fusions le lisent aussi. |
| `patrols.json.gz` | data.yml | Routes et heures des voitures radar : `cells`, `points`, `source`, `rules`. L'app ne le lit pas : il sert à écrire la clé `patrols` des tuiles, et de cache |
| `lufop.json.enc` | radars.yml | Base Lufop chiffrée (AES-256, secret `LUFOP_DB_KEY`) |
| `lufop.json.enc.bak` | radars.yml | Copie de secours, envoyée avant la principale |
| `roads_<i>_<j>.json.gz` | data.yml | Tuiles de 0,5° (`i = floor(lat*2)`, `j = floor(lon*2)`) de segments routiers avec limitation |
| `manifest.json` | data.yml | `v`, `schema`, `generated`, `tiles` (nom → taille), `sources` (crédits des inventaires routiers), `counts` et `mean_kmh` (ce que contiennent les tuiles en tout, pour `check_data.py`). L'appli compare les tailles et reprend une à une les tuiles reconstruites ; `schema` ne sert plus qu'aux anciennes versions, qui jettent leurs tuiles en cache quand il monte (2 = limites des zones bâties, 3 = carrefours de l'entraînement) |

- **Lister les fichiers d'une release** : toujours par `scripts/release_assets.sh` (réessais, pages de 100 ; `--digests` ajoute l'empreinte SHA-256 calculée par GitHub). Seule une release absente donne une liste vide ; toute autre erreur arrête le job.
- **Envoyer des fichiers sur la release `data`** : toujours par `scripts/release_upload.sh` (détail dans `docs/agents/donnees.md`), jamais par `gh release upload` seul.
- Le contenu fin de `osm_radars.json` et de la base Lufop, et les règles de fusion, sont dans `docs/agents/donnees.md`.

### Format d'un segment de tuile

`[id, from, to, oneway, fwd, bwd, src, classe, nom, [lat, lon, ...]]`

- `src` : 0 = limite explicite, 1 = implicite (`FR:urban`…), 2 = déduite de la classe, 3 = défaut du lieu (`LimitSource.AREA`).
- `classe` : indice dans `CLASSES` (`motorway`, `trunk`, `primary`, `secondary`, `tertiary`, `unclassified`, `residential`, `living_street`, puis les cinq `_link`).

### Clés ajoutées aux tuiles (ignorées par les anciennes versions de l'app)

- **`"mapStraight"`** donne un chiffre par segment dans l'ordre de la tuile. Un `1` permet au mode Essentiel de dessiner uniquement le trait entre les extrémités. L'absence de cette chaîne ou une longueur incohérente laisse la géométrie complète. Le format des segments ne change pas.
- **`"hazards"`**, après `"segments"` : lignes `[genre, id du segment, lat, lon, sens]`. Genre 0 passage à niveau, 1 virage dangereux, 2 enfants. Sens 0 les deux, 1 dans le sens du segment, 2 à contre-sens. Le point peut être entre deux sommets du segment.
- **`"patrols"`**, après `"hazards"` : lignes `[id du segment, créneaux]` (une colonne de plus un jour serait ignorée). Créneaux : bits 0 à 7 = les tranches de 3 heures de la journée (0 h, 3 h… 21 h), bits 8 à 14 = les jours de la semaine (lundi d'abord), heure de Paris. La route est « chaude » quand le bit de la tranche et celui du jour sont mis.
- **`"junctions"`**, après `"patrols"` : lignes `[id du segment, genre, bout]` pour l'entraînement au permis (détail dans `entrainement.md`). Genre 0 stop, 1 cédez le passage, 2 feux, 3 entrée de rond-point, 4 priorité à droite, 5 carrefour sans panneau connu ; bout 1 = dernier point du segment, 2 = premier.
- **`"tunnels"`**, après `"junctions"` : liste des ids des segments en tunnel, galerie ou route couverte. L'appli y continue la route sans GPS jusqu'à la sortie.

### `radars.json`

- **Zone** : `{"id": "I_01_001", "kind": "ITINERARY", "pts": [lat, lon, ...]}` (itinéraire de contrôle de la carte officielle).
- Sur un `SECTION_START`, `end` désigne la caméra de fin si elle est identifiée. Champ facultatif, les anciennes versions l’ignorent.
- **Fin de tronçon sans début** : un `SECTION_END` qui porte `len` n'a pas de début connu ; l'app le place sur la route.
- **Sens d'un radar, un seul des trois champs** : `dir` = cap des voitures contrôlées quand il est sûr ; `toward` = cap approximatif tiré du seul texte officiel « A vers B » ; `axis` (0 à 180) = la ligne le long de laquelle une caméra OSM regarde, quand rien ne dit quel sens elle contrôle. Sans aucun des trois, ou pour une version de l'app qui ne lit que `dir` : alerte dans les deux sens.
- **`src`** : trace des sources (`gouv`, `sr`, `osm`, `lufop`, `sct`, `bxl`, combinées par `+`). **`at`** : date d'un radar mobile (secondes epoch).
- **`generated`** : date de fabrication du fichier, affichée à l'accueil.

## Commandes

```bash
./gradlew :core:test                       # tests JVM (JDK 17+ suffit, pas de SDK Android)
./gradlew -Pzenith.ios=true :core-ios:compileKotlinIosArm64 --no-configuration-cache   # core compile-t-il pour iOS ? (marche sous Linux)
./gradlew :app:assembleDebug               # nécessite le SDK Android : en pratique, la CI
./gradlew :core:replay --args="trajet.gpx [radars.json] [dossier des tuiles]"   # rejoue un trajet partagé depuis l'app
./gradlew :core:limits --args="dossier_des_tuiles [trajets] [graine]"           # limite affichée fausse, « Limite X » dit à tort
./gradlew :core:sweep  --args="radars.json dossier_des_tuiles [variantes] [graine] [id]"   # chaque radar, chaque sens, des variantes
./gradlew :core:audit  --args="radars.json dossier_des_tuiles [trajets] [graine]"          # radars ratés, annonces hors route

python pipeline/road_sources.py out/road_sources.json.gz [previous/road_sources.json.gz]
python pipeline/build_roads.py extrait.osm.pbf out/tiles [--sources out/road_sources.json.gz] [--patrols out/patrols.json.gz] [--manifest out/manifest.json]   # --check : contrôle sans écrire
python pipeline/build_patrols.py local out/patrols.json.gz mesures.csv [autres.csv]         # fetch = depuis data.gouv (CI)
python pipeline/build_radars.py osm extrait.osm.pbf out/osm_radars.json [villes.osm.pbf]
python pipeline/build_radars.py merge out/osm_radars.json out/lufop.json out/radars.json out/official.json [--sources out/road_sources.json.gz]   # lufop.json peut être "-"
python pipeline/check_data.py radars ancien_radars.json out/radars.json --france out/manifest.json   # aussi : osm, tiles
python -m unittest discover -b -s pipeline/tests                                                      # tests du pipeline (pip install -r pipeline/requirements.txt)
LUFOP_API_KEY=... python pipeline/harvest_lufop.py out/lufop.json 150 [all]   # 150 sur 24 h glissantes ; all = tout le reste d'un coup
GH_REPO=LightZirconite/zenith LUFOP_DB_KEY=$(cat ~/.zenith/lufop-db.key) pipeline/lufop_db.sh fetch out/lufop.json
```

- Extrait des villes pour l'étape `osm` : `osmium tags-filter -R france.osm.pbf n/place=city,town,village r/admin_level=8 -o places.osm.pbf`.
- Tester le pipeline sur un petit extrait : `https://download.geofabrik.de/europe/france/corse-latest.osm.pbf` (35 Mo, environ 20 s). `pip install -r pipeline/requirements.txt` installe `pyproj` pour la collecte des radars catalans et `osmium` (pyosmium) qui n'est nécessaire que pour `build_roads.py` et l'étape `osm` ; `build_patrols.py` n'utilise que la bibliothèque standard.
- Sans accès à Geofabrik : un petit fichier `.osm` XML écrit à la main se lit pareil (ids triés : nœuds, puis chemins par id croissant).
- Les bancs (`sweep`, `audit`, `limits`) : usage et derniers résultats dans `docs/agents/alertes.md`.

## Environnement de l'auteur

- Ni JDK ni SDK Android sur sa machine, pas de Mac : la CI est la référence de compilation (le runner macOS pour iOS).
- Pour `:core:test` en local, un JDK portable (Temurin 21) dans un dossier temporaire suffit.
- Android : il installe depuis `https://github.com/LightZirconite/zenith/releases/latest/download/zenith.apk`, puis l'app se met à jour seule. Il teste aussi sur un autoradio Android 10.
- iPhone (iOS 27, Dynamic Island) : BariStore avec un identifiant Apple gratuit, source `https://github.com/LightZirconite/zenith/releases/download/ios/baristore.json`.
- Clé de signature : `~/.zenith/` (keystore + mot de passe), copiée dans les secrets `ZENITH_KEYSTORE_BASE64`, `ZENITH_KEYSTORE_PASSWORD`, `ZENITH_KEY_ALIAS`, `ZENITH_KEY_PASSWORD` (`scripts/setup-signing.sh`, une seule fois, refuse d'écraser une clé).
- Clé de la base Lufop : `~/.zenith/lufop-db.key`, copiée dans le secret `LUFOP_DB_KEY`. Clé de l'API Lufop : secret `LUFOP_API_KEY`.
- Remotes : `origin` = GitHub, `gitea` = miroir perso de l'auteur.
- `main` est protégée : ni suppression ni réécriture de l'historique ; tout autre compte passe par une PR relue, l'auteur (administrateur) pousse directement.

## Règles de code

- Code et commentaires en anglais ; tout texte visible par l'utilisateur en français.
- Style Kotlin : celui du code existant (data classes, `object` pour les utilitaires purs, KDoc courte au-dessus de chaque classe).
- `PortableTest` vérifie que les remplacements du Kotlin pur (angles, heure GPX, encodage d'URL, tas, `%.1f`, heure de Paris) donnent exactement les résultats de Java. Tout nouveau remplacement d'une fonction de la JVM y a son test.
- Pont Kotlin → Swift : une exception Kotlin qui remonte dans Swift tue l'app ; tout passe par `Bridge` (détail dans `docs/agents/ios.md`).
- Tests de géométrie : toujours sur plusieurs graines de bruit (voir `MapMatcherTest`) ; une seule graine cache les vrais problèmes.
- Pas de code mort : une fonction abandonnée est retirée entièrement (code, dépendances, manifeste, docs).
- Une dépendance de plus doit se justifier : l'APK et l'IPA restent petits.

## Pièges de compilation et de conteneur

- **AGP 9** : Kotlin est intégré, ne pas appliquer `org.jetbrains.kotlin.android` ; `kotlin { compilerOptions { } }` au lieu de `kotlinOptions`.
- **`compileSdk` 37** obligatoire avec les AndroidX actuels (`targetSdk` 36).
- **`x in concurrentHashMap`** appelle `containsValue` : utiliser `containsKey` (le compilateur bloque).
- **APK `arm64-v8a` seulement** (`abiFilters`) : MapLibre embarque du code natif, l'APK universel serait 3 fois plus gros.
- **Maven Central en 429** derrière certains proxys (conteneurs cloud) : un init script local `~/.gradle/init.d/mirror.gradle` qui remplace `mavenCentral()` par le miroir `https://maven-central.storage-download.googleapis.com/maven2/`. Dans `settingsEvaluated`, pour `pluginManagement` et `dependencyResolutionManagement` : `repos.removeAll { it.name == "MavenRepo" }`, puis le miroir **en premier** (`def m = repos.maven { url = ... }; repos.remove(m); repos.addFirst(m)`). L'ajouter seulement à la fin ne suffit pas : le portail des plugins redirige les artefacts Kotlin vers Maven Central et Gradle s'arrête sur le 429. Ne pas l'ajouter au dépôt.
- **Vérifier la compilation de l'app sans SDK Android** : `./gradlew -I cp.gradle :app:printCp --no-configuration-cache`, avec un init script qui écrit les fichiers de `releaseCompileClasspath` vus en `artifactType = android-classes-jar` (Gradle télécharge Compose sans SDK), plus le framework Android de Robolectric (`org.robolectric:android-all:17-robolectric-15733970`), puis `K2JVMCompiler` du cache Gradle avec `-Xplugin=` le `kotlin-compose-compiler-plugin-embeddable` de la même version que Kotlin. Seules restent les erreurs de la classe `R` (générée par le build Android). Ensuite `build-apk.yml` sur la branche pour la vraie compilation.
- **Swift** : ne se compile que sur le runner macOS (`ios.yml`). Depuis Linux, seul le cœur se vérifie (`:core-ios:compileKotlinIosArm64`).
- **Hôtes injoignables depuis le conteneur cloud** : data.gouv.fr, Geofabrik et Open-Meteo. L'API de la carte Sécurité routière et les releases GitHub répondent. Pour tester `merge` : remplacer `official()` par une fonction qui lève ; la copie `official.json` prend le relais.
- **Rien ne tourne sur un téléphone dans le conteneur** : ce qui n'a pas été vu sur un appareil se dit.
