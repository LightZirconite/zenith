# Données : sources, pipeline, fusion, publication

Fiche pour les agents : la fabrication des données (dossier `pipeline/`, workflows `data.yml`, `radars.yml` et `wake.yml`). Les règles valables pour toute tâche sont dans `AGENTS.md`. Les formats des fichiers publiés (table de la release `data`, segment de tuile, clés `hazards` et `patrols`, zone, champs `dir` / `toward` / `axis`) sont dans `docs/agents/architecture.md` ; ce que l'app fait des données est dans `docs/agents/alertes.md`.

## À ne pas casser

- **Les sources d'abord** : quand on améliore le fond, la priorité va aux données (toute nouvelle source gratuite, justesse de la position, du genre, du sens, de la limite), puis à la détection.
- **On récupère, on n'envoie rien** : pas de signalement depuis l'app, pas de serveur, rien de payant. Les données sont de simples fichiers de la release `data`, fabriqués par GitHub Actions.
- **Un sens faux fait rater un radar.** Un sens n'est publié comme sûr (`dir`) que s'il est prouvé. Dans le doute, le radar alerte dans les deux sens.
- **Jamais de limite devinée à l'aveugle** : une route sans indication claire reste sans limite. Mieux vaut rien qu'un 80 faux dans un village.
- **La base Lufop n'est jamais publiée en clair** (dépôt public : la redistribuer pourrait faire couper la clé). Toujours passer par `pipeline/lufop_db.sh`. La clé `LUFOP_DB_KEY` n'est jamais régénérée.
- **Quota Lufop : jamais plus de 150 appels sur 24 h glissantes**, quel que soit le nombre de passages. Aucune requête Lufop depuis le téléphone (même quota de 200 par jour, clé de l'auteur).
- **Les radars officiels ne sont jamais retirés** par la fusion. La liste officielle fait foi pour la position, le type et la limite.
- **Les garde-fous de publication restent** (`check_data.py`, base Lufop à 90 %, sources officielles à 80 %). On ne les assouplit pas pour faire passer un job.
- **La release `data` reste prerelease, jamais latest** (sinon `releases/latest/download/zenith.apk` casse).
- **`data.yml` et `radars.yml` ne tournent que sur `main`** : lancés sur une branche, ils s'arrêtent à leur première étape.
- **Rien n'attend ni ne dort dans le groupe de concurrence `data-release`.**
- **Listes à garder identiques entre le pipeline et le cœur** : `CLASSES` (`build_roads.py` ↔ `core/DataPacks.kt`), genres de danger (`build_roads.py` ↔ `core/HazardKind`), créneaux des voitures radar (`build_patrols.py` ↔ `core/PatrolSlots`).
- **Pas de contournement** : ni faux User-Agent, ni résolution de défi anti-bot, ni cookie de compte. User-Agent honnête (`Zenith/0.1 (https://github.com/LightZirconite/zenith)`).

## Les sources

Chaque radar garde sa trace dans `src` (`gouv`, `sr`, `osm`, `lufop`, `sct`, `bxl`, combinées par `+`).

| Source | Ce qu'elle apporte | Lue par |
|---|---|---|
| Liste officielle data.gouv (`liste-des-radars-fixes-en-france`) | position, type, limite : fait foi | `merge` |
| Carte Sécurité routière (`radars.securite-routiere.gouv.fr/radars/all?_format=json`, mêmes ids que data.gouv) | radars plus récents, longueurs de tronçon, itinéraires de contrôle, genre réel, texte du sens | `merge` |
| OpenStreetMap France (extrait Geofabrik) | routes et limites, caméras et relations `enforcement` (sens, tronçons), villes, dangers | étape `osm`, `build_roads.py` |
| OpenStreetMap de onze pays voisins | caméras et relations `enforcement` | tâche `abroad` |
| Servei Català de Trànsit (SCT) | radars fixes de Catalogne et limites | `road_sources.py`, `merge` |
| Bruxelles Mobilité (CC0) | caméras fixes sur les voiries régionales de Bruxelles | `road_sources.py`, `merge` |
| Délégation à la sécurité routière (DSR) | panneaux d’entrée et sortie d’agglomération | `road_sources.py`, `build_roads.py` |
| SNCF Réseau | passages à niveau ouverts aux voitures | `road_sources.py`, `build_roads.py` |
| Lufop (clé de l'auteur) | ce qui manque ailleurs, confirmation, étranger | `harvest_lufop.py` |
| Mesures des voitures radar privées (data.gouv `619f8727e07d975a56664c61`, Licence Ouverte) | routes et heures où elles reviennent | `build_patrols.py` |

Citer les [sources et licences](../README.md) dans les fichiers de données et la documentation.

## La chaîne de publication

### `data.yml` (routes, OSM, fusion)

- Tâche des tuiles, groupe `data-tiles` (hors de `data-release`) : télécharge l'extrait France, filtre les routes, voies ferrées (`w/railway=rail`), caméras et relations `enforcement` (`drive.osm.pbf`), fait un second petit extrait `places.osm.pbf` (`osmium tags-filter -R … n/place=city,town,village r/admin_level=8`), lance `build_radars.py osm`, `build_patrols.py fetch`, `road_sources.py` et `build_roads.py --sources …`, contrôle le tout (`check_data.py osm` et `tiles`), puis publie `osm_radars.json`, `road_sources.json.gz`, les tuiles, `manifest.json` et `patrols.json.gz`. Les fichiers en ligne qui servent de comparaison sont lus au début, avant les deux heures de travail.
- `places.osm.pbf` est obligatoire : l'extrait des routes (`w/highway`) ne garde ni les nœuds `place` ni les communes. Sans lui, l'étape `osm` n'a lu que 69 villes et le texte officiel n'a donné un sens qu'à 2 radars. `-R` évite de tirer les contours des communes.
- Tâche `abroad`, groupe `data-abroad`, une fois par mois (fichier de 28 jours ou plus, champ `generated`) : extraits Geofabrik de Belgique, Luxembourg, Pays-Bas, Allemagne, Suisse, Autriche, Italie, Monaco, Espagne, Andorre et Portugal, filtrés un par un, fusionnés, puis la même étape `osm` → `osm_abroad.json`. Tous les pays ou rien. Contrôlé par `check_data.py osm --abroad`.
- Tâche de fusion, groupe `data-release` : `merge` puis `check_data.py radars`, publie `radars.json`, `official.json`, `radars_abroad.json` et les copies `.gz` des deux listes de radars, que les applis téléchargent.
- Dernière tâche : relance la chaîne `radars` si aucun passage ne tourne.
- Geofabrik refuse parfois la connexion quelques minutes : `curl --retry 8 --retry-delay 90 --retry-all-errors`. Il lui arrive aussi de ne plus rien envoyer sans raccrocher (trois heures perdues le 14/12/2026, jusqu'à la limite du job) : sous 100 ko/s pendant deux minutes, le téléchargement est coupé et repris (`--speed-limit`, `--speed-time`).

### `radars.yml` (récolte Lufop et fusion)

- Tâche `guard` : refuse une autre branche que `main`, hors du groupe (un lancement sur une branche y prendrait la place d'un vrai passage en attente).
- Tâche `radars`, groupe `data-release` : récolte Lufop, sauvegarde de la base, `merge`, `check_data.py radars`, publication de `radars.json`, `official.json`, `radars_abroad.json`, des copies `.gz` des deux listes, de `lufop.json.enc` et sa copie. Dernière étape, une fois tout publié : « France relue à temps ? » (voir « La récolte »).
- Tâche `next`, hors du groupe : dort 3 h à 4 h 50 (pour tenir dans les 6 h d'une tâche), puis relance `radars.yml` (`workflow_dispatch`, `chained=true` : une part aléatoire du quota, pas tout). Elle reste « en cours » pendant sa pause : c'est normal, son nom d'étape le dit.
- Lancement manuel sans `chained` : `all`, tout le quota restant d'un coup.

### Pourquoi la chaîne se relance seule

- **Les crons GitHub ne partent pas de façon fiable** (aucune exécution `schedule` pendant 27 h au 28/10/2026 ; plusieurs par jour, en retard, en décembre). On ne compte pas dessus : la chaîne est le moteur, les crons une seconde chance.
- **Les crons sont tous dans `wake.yml`**, qui ne fait que lancer `radars.yml` (six fois par jour, après une attente au hasard de 45 min au plus) et `data.yml` (le lundi). GitHub désactive les workflows programmés d'un dépôt public resté 60 jours sans activité, et un workflow désactivé ne se lance plus du tout, même par la chaîne. Ne pas remettre de `schedule` dans `radars.yml` ni `data.yml`. D'après la doc de GitHub, seul `wake.yml` s'éteindrait alors ; un clic sur « Enable workflow » (onglet Actions) ou un changement de ses crons le rallume.
- Ne pas simuler d'activité (commit vide, réactivation automatique) pour échapper à cette règle : GitHub a bloqué une action qui le faisait, et tout le projet est sur ce dépôt.
- **Prévenir l'auteur** : GitHub écrit à l'auteur quand un passage programmé échoue, pas quand le passage a été lancé par un autre workflow. Une fois par jour (cron de 13 h 36), `wake.yml` échoue donc exprès si le dernier passage de `radars.yml` ou de `data.yml` a échoué.
- `next` s'arrête s'il existe un passage plus récent : plusieurs `next` peuvent dormir en même temps, il ne reste qu'une chaîne.
- `next` lance aussi `data.yml` quand le `manifest.json` de la release a plus de 7 jours (ou manque, ou ne se relit pas) et qu'aucun `data.yml` ne tourne. La relance de la chaîne passe avant ce contrôle.
- Les deux workflows se raniment l'un l'autre. Un push de `radars.yml` sur `main` ou un lancement manuel relance la chaîne si elle casse.
- Chaque appel à GitHub est coupé à 60 s et réessayé 5 fois. Une chaîne pas relancée est une erreur visible du job.
- But de l'auteur : les radars se mettent à jour seuls, indéfiniment, sans personne derrière.

### L'envoi (`scripts/release_upload.sh`)

- GitHub refuse un fichier de temps en temps (502), après avoir déjà supprimé l'ancien. Un seul refus sur 326 tuiles arrêtait tout et laissait la release à moitié à jour : une tuile manquante, 298 qui n'allaient plus avec le manifeste.
- Après chaque tour, la release est relue : ce qui manque ou n'est pas identique (SHA-256 calculé par GitHub) est renvoyé, et rien d'autre. Six essais, par 50, puis 10, puis un par un. Le script ne réussit que quand tout est en ligne.
- Le manifeste part après les tuiles : il ne dit qu'une tuile a changé qu'une fois la nouvelle en ligne.
- Un fichier déjà identique n'est pas renvoyé.

### Pièges de la CI des données

- **Une seule exécution en attente par groupe** : GitHub annule l'ancienne. Une reconstruction des tuiles en attente derrière un passage qui dormait dans `data-release` a été annulée par le passage suivant. D'où les tuiles dans `data-tiles` et les attentes dans leurs propres tâches.
- **Passage fantôme** : un `radars` planifié est resté « queued » plus de 2 jours, sans tâche, impossible à annuler (409). Les contrôles « une exécution est-elle en cours ? » ne comptent qu'une exécution en cours, ou en attente depuis moins de 3 h.
- **Liste des fichiers d'une release** : toujours par `scripts/release_assets.sh` (réessais, pages de 100). Seule une release absente donne une liste vide ; toute autre erreur arrête le job. Une liste vide prise pour « rien encore » faisait repartir la base Lufop de zéro.
- **Overpass est trop instable pour la CI** (502/504, plus de 40 s par petite tuile, User-Agent exigé) : on lit l'extrait Geofabrik.

## Étape `osm` (`build_radars.py osm`)

- Écrit `osm_radars.json` : caméras, relations `enforcement`, tronçons, et `places` (nœuds `place=city/town/village`, plus le centre de chaque commune).
- **`direction=*` d'une caméra dit où elle regarde, pas le sens des voitures** (wiki OSM). Il est publié comme regard, jamais comme sens contrôlé.
- Une relation `enforcement` donne le sens des voitures (`sure`) et le genre (`maxspeed`, `traffic_signals`, `average_speed`…). Toutes les caméras de la relation comptent. Si plusieurs approches donnent des caps à plus de 90° l’un de l’autre, on garde les deux sens. Seule une paire de bornes sans ambiguïté définit un tronçon. La fin prend le sens du tronçon.
- Quand plusieurs appareils partagent une relation, même si l’extrait n’en contient qu’un, chacun garde sa propre limite. Sans limite individuelle, la route peut fournir la vitesse. Une valeur commune périmée avait remplacé les deux 110 de l’A27 par 130. Si le sens à l’approche d’un appareil et celui à sa sortie divergent de plus de 60°, ce groupe ne permet pas de trancher le sens.
- Identifiants stables : `osm-n<nœud>`, `sec-r<relation>`. Pas de numéros d'ordre, ils changeraient chaque semaine.
- **Tronçons** : le sens n'est pas la ligne droite entre les deux caméras (faux sur un tronçon courbe). L'étape relève le sens de la route à chaque caméra (`from_dir`, `to_dir`) : la route qui passe par le nœud, dans le sens le plus proche de la ligne droite, à 75° au plus (`ROAD_CHORD_MAX_DEG`) ; sinon la ligne droite. La clé `end` du début désigne la fin créée ou l’unique fin correspondante. La longueur est celle de la carte officielle quand elle dépasse la ligne droite, jusqu'à 1,5 fois (`SECTION_LEN_MAX_RATIO`).
- Certains tronçons (A27) ont deux caméras OSM de vitesse simple, une par borne. Une seule paire peut compléter une fin officielle sans début. Les deux limites doivent concorder avec celle du tronçon, le sens officiel avec le trajet et la distance avec la longueur officielle à 80 m près. Le début garde son identifiant et pointe sur cette fin. Sinon, le calcul du début par l’application reste inchangé.

## Inventaires complémentaires (`road_sources.py`)

- Une collecte hebdomadaire indépendante par source. Les deux fusions lisent les mêmes lignes normalisées dans `road_sources.json.gz` avec `--sources`. Aucune requête supplémentaire sur les appareils. Les [crédits et licences](../README.md) accompagnent les données, dont la date de modification SCT dans `sources.sct`.
- Chaque liste doit conserver au moins 80 % de l’effectif précédent et atteindre le minimum de 150 radars catalans, 100 caméras bruxelloises, 12 000 passages ou 90 000 panneaux. En cas d’échec, garder la copie correspondante avec sa date, avertir et continuer les autres. Sans copie, la source manque à cette construction.
- SCT publie des colonnes de largeur fixe en ETRS89 / UTM 31N. Conversion en latitude et longitude par `pyproj` dans le seul travail des tuiles. Garder les points kilométriques isolés et cohérents, jamais les plages ni un sens inventé. Après les autres sources, absorber les doublons jusqu’à 150 m, ou 250 m pour un fixe à la même limite (positions décalées). Compléter une limite absente à 80 m au plus.
- Bruxelles Mobilité fournit les positions des caméras régionales, dont des points qui contrôlent aussi les feux. Garder les points actifs, sans en déduire une limite ou un sens. Fusionner à 150 m, y compris avec un feu déjà connu dont le genre est conservé.
- `road_points.py` confronte les points aux voies OSM. En cas de routes concurrentes ou de croisement à des niveaux différents, s’abstenir. Les panneaux DSR EB10 et EB20 à 12 m au plus d’un sommet recalent uniquement une transition de zone bâtie déjà présente, si le chemin n’a pas son panneau OSM. Les points B14 seuls ne précisent pas le sens de la limite.
- Pour les passages publics SNCF (classes 10 à 21), écarter les doublons ou passages OSM à 40 m. Exiger une route à 8 m et son intersection réelle avec une voie ferrée à niveau à 15 m du point. Si la route comporte plusieurs petits segments ou franchit plusieurs voies ferrées, retenir l’intersection la plus proche du point et inscrire un seul danger, même entre deux sommets.

## Sources officielles et leur copie (`official.json`)

- `official.json` garde la dernière copie valide des deux sources officielles et le cache des détails de la carte. Si une source tombe, la fusion reprend sa copie. Des identifiants en double, une position invalide ou un itinéraire incohérent ne doivent pas remplacer la copie ni son cache de détails.
- **Réponse cassée** : une réponse (liste data.gouv, radars ou itinéraires de la carte) sous 80 % de la copie gardée (`MIN_FRESH`) compte comme une panne : la copie sert, avec un avertissement. Si une vraie baisse de plus de 20 % arrive un jour, la copie restera : à lever à la main.
- **Détails de la carte** (`radars/<id>?_format=json`) : demandés pour les tronçons, les discriminants et les radars absents de data.gouv (environ 650), 0,3 s entre deux (`SR_PAUSE_S`), gardés 30 jours. Après 5 échecs de suite, plus aucune demande pour ce passage : le cache, même périmé, sert.
- **Texte du sens** (`radardirection`, « Paris vers Lille ») : lu pour chaque radar, 300 par passage (`SR_TEXT_PER_RUN`), gardé 180 jours (`SR_TEXT_MAX_AGE_S`). La carte compte 3 206 radars : tous lus en onze passages environ.
- **Manifeste obligatoire** : avec `--france`, un `manifest.json` absent ou illisible arrête la fusion et le contrôle. La chaîne relance alors `data.yml`, qui le refait.

## Fusion (`build_radars.py merge`)

- Regroupement à 80 m (`MERGE_M`), puis `absorb_twins` : un radar OSM ou Lufop de la même famille (`FIXED` et `DISCRIMINANT` ensemble) à moins de 150 m (`TWIN_M`) d'un radar gardé, sens non opposés, est fondu dedans (sources ajoutées, limite officielle gardée).
- Un radar fixe à moins de 30 m d'une caméra de tronçon est cette caméra (`SECTION_CAMERA_M`).
- **Même appareil, autre genre** (`device_of`) : une caméra OSM ou Lufop à moins de 80 m d'un radar officiel est ce radar, même d'un autre genre s'il n'y a pas mieux. À 30 m (`SPOT_M`), deux genres sont une seule cabine. Ne pas « la garder à part entre 30 et 80 m » : essayé, cela créait des doublons.
- Limites hors de 5 à 130 ignorées partout (radars et tuiles).
- La carte Sécurité routière ajoute ses radars récents, les longueurs de tronçon (`radartronconkm`) et les itinéraires (simplifiés à 12 m, `ZONE_TOLERANCE_M`). OSM apporte le sens et les tronçons. Lufop ajoute ce qui manque et confirme.
- Les radars OSM et Lufop sont rangés dans une grille pour la recherche de voisins (1,5 s au lieu de 428 s, résultat identique à l'octet près). Ne pas revenir à une comparaison de tous contre tous.
- La date `update` d'un mobile Lufop passe dans `radars.json` (`at`, secondes epoch, heure de Paris) : sans date, un mobile vieux d'une semaine serait annoncé comme en direct.

- **Deux caméras au même endroit** (`other_camera`, `OTHER_CAMERA_DEG`) : une caméra OSM au sens sûr, à plus de 60° du sens gardé pour le radar officiel, est l'autre caméra de la route (une par chaussée) ou du carrefour : elle reste un radar à part. Fondue dans le premier, son sens était parcouru sans un mot (`fr-12553`). Pas pour une tourelle ou un urbain dans l'axe (déjà annoncés dans les deux sens), ni pour un tronçon.
- **Sens pris parmi plusieurs caméras** (`camera_rank`) : une relation d'abord, qui ne contredit pas le texte officiel de préférence, puis la plus proche.

### Genres

- **« Radar Urbain » officiel** : il contrôle la vitesse ou le franchissement. Identifiant en chiffres → « Vitesse VL 50 » ; identifiant `FE…` → « Franchissement de feux » seul. Le détail de la carte (`rulesmesured`, `sr_detail` → `kind`) donne le genre ; un fixe `fr-FE…` sans limite est un feu rouge (`merge_official`). data.gouv range les deux en radar fixe.
- **Radars discriminants** : data.gouv leur donne la limite des poids lourds. Elle est retirée. La limite vient du détail de la carte (« Vitesse VL »), sinon de la caméra OSM, jamais d'un radar que Lufop nomme discriminant (Lufop ne dit pas voitures ou camions). À défaut, aucune limite : l'app prend celle de la route.
- **« Chantier » de Lufop** = `WORKZONE`, annoncé par l'app comme « Radar autonome possible » : 81 % sont à moins de 50 m d'un itinéraire de contrôle officiel, ce sont des emplacements où un radar autonome est posé de temps en temps.
- **Caméras de tronçon venues de Lufop seule** (73, presque toutes en Belgique, sans limite ni sens) : annoncées comme caméras, elles ne chronomètrent rien. Les apparier début + fin a été écarté (un seul tronçon, sans sens : faux tronçon dans l'autre sens).

### Sens d'un radar (`directions()`)

Un seul des trois champs par radar :

- **`dir`** (sûr) : relation ou tronçon OSM ; ou regard de la caméra confirmé par le texte officiel à 60° près (`SAME_WAY_DEG`), ou retourné s'il s'en écarte de plus de 120° (`OTHER_WAY_DEG`).
- **`toward`** : seul le texte officiel parle, ou caméra et texte sont en travers.
- **`axis`** : seule la caméra OSM parle (la ligne le long de laquelle elle regarde).
- Rien : l'app alerte dans les deux sens de toutes les routes où il est posé.

Règles :

- **Texte « A vers B »** (`text_heading`) : A et B sont cherchés dans `places` (le plus proche du radar parmi les homonymes ; accents, « ST » / « SAINT », articles), et le cap va de A vers B vu du radar. Pas de cap si une ville manque, est à moins de 2 km (`PLACE_MIN_M`), ou si le radar n'est pas entre les deux. Restent sans cap : noms de rues, « Porte de X », « PERIPHERIQUE INTERIEUR », « A10 vers A6 ».
- **Radars tourelles (`ETT`) et urbains (`ETU`)** (`BOTH_WAYS_CODES`) : ils peuvent mesurer les deux sens alors que le texte n'en nomme qu'un. `official()` et la carte pour le genre `urbain` les marquent `both` ; ils n'ont ni `dir` ni `toward`, seulement `axis` quand une caméra OSM donne sa ligne. Les `fr-FE…` ne sont pas concernés.
- Sans `places`, le regard seul reste un axe. Aucune direction de circulation ne se déduit de ce seul renseignement.
- **`azimut` et `flash` de Lufop ne sont pas utilisés** : non documentés, et aucune valeur n'atteint 95 % de justesse (voir « Derniers relevés »). À relire seulement si la base grossit.

### France et étranger

- `merge … --france manifest.json --abroad radars_abroad.json` : un radar dans une tuile de routes françaises ou une voisine reste dans `radars.json` ; les autres vont dans `radars_abroad.json` (même format, sans `zones`).
- `--osm-abroad osm_abroad.json` ajoute les caméras des pays voisins : presque tout va dans `radars_abroad.json`, les bords de la France dans `radars.json`. Une caméra frontalière présente dans les deux fichiers OSM n'est gardée qu'une fois (même nœud).

## Contrôle avant publication (`check_data.py`)

Un refus arrête le job et laisse les fichiers précédents en ligne. Le journal regroupe les motifs de refus.

- **Cohérence des fichiers**. Les identifiants sont uniques entre fichiers, les genres reconnus par les applications, les positions valides et les itinéraires ont au moins deux points distincts. Vérifier chaque fin de tronçon référencée sur les deux fichiers réunis, même quand les bornes se trouvent de part et d’autre de la frontière.
- **Contre la version en ligne**, radar par radar : pertes en tout (10 %), par genre (20 %, 40 % pour un petit genre), par zone de 1° (35 % : une région perdue ne pèse que 5 % du total), radars retournés ou limites changées (5 %), sens perdus (20 %) ; pour les tuiles, leur nombre, ce qu'elles contiennent (`counts`) et la limite moyenne (3 km/h d'écart).
- **Contre des planchers** (`FLOORS`, environ les trois quarts de ce qui était en ligne le 22/12/2026) : une comparaison seule ne voit ni un fichier d'avant qui manque, ni de petites pertes qui s'ajoutent semaine après semaine.
- Trois modes : `radars` (France, et l'étranger avec `--abroad`), `osm` (`--abroad` pour les voisins), `tiles`. Une vraie baisse au-delà d'un seuil se règle en changeant le seuil, avec sa raison dans le commit.
- Le résumé du job donne les comptes par source, par type, les noms Lufop et la ligne « radar tourelle ou urbain : les deux sens ».

## Lufop

### L'API (format relevé dans le client libre `somansch/lufop_radar`)

- `GET https://api.lufop.net/api?key=K&format=json&pays=FR&nbr=200&q=LAT,LON&m=M`, où `m` = rayon en km × 10.
- Offre gratuite : 200 requêtes par jour, 200 résultats par appel, 10 requêtes par minute, FR/BE/CH, pas de `since=`.
- Réponse : liste d'objets (`name`, `lat`, `lng`, `vitesse`, `azimut`, `flash`, `update` « AAAA-MM-JJ hh:mm:ss », `voie`, `commune`) ; `null` quand la zone est vide ; un objet `{message}` en cas d'erreur. Pas de champ `id` en pratique : un radar est identifié par `lat,lng` à 5 décimales.
- `pays=FR` renvoie aussi les radars étrangers proches (« Radar Fixe ES 120 »…). Ils sont gardés, et on demande toujours `pays=FR`.
- Le type se déduit du `name`, le plus précis d'abord : « Feu Rouge », « Passage Niveau » (sans limite), « Chantier », « Mobile », « Troncon Debut » / « Troncon Fin », « Discriminant », sinon fixe. « Covoiturage » sans vitesse : ignoré.
- **Aucun radar « Mobile »** dans la base : l'offre gratuite ne les donne pas. Ne pas construire de lecture en direct depuis le téléphone sans preuve du contraire (une clé par conducteur, ou la clé de l'auteur dans un APK public : écartés).
- La doc Lufop (api.lufop.net) est derrière une vérification anti-bot Cloudflare : ne pas la contourner.

### La récolte (`harvest_lufop.py`)

- La base garde l'heure de chaque appel des dernières 24 h (`calls`) : jamais plus de 150 sur 24 h glissantes. Un appel compte dès qu'il part.
- Chaque passage enchaîné prend une part aléatoire (30 à 60 appels, `RUN_SHARE`), avec des pauses aléatoires de 6,5 à 15 s.
- **Lent n'est pas refusé** (`slow`) : une réponse trop lente, coupée ou en erreur 5xx laisse la zone pour le lendemain et passe à la suivante après 45 s de plus ; trois d'affilée (`MAX_SLOW`) arrêtent le passage. Un refus (403, quota, message d'erreur) l'arrête aussitôt. Dans tous les cas, l'appel compte dans la part et dans le quota. Ne pas revenir à l'arrêt à la première erreur : du 27 au 29/12/2026, une réponse lente sur quinze a suffi à faire tomber la récolte à 85 appels par jour, sans rien signaler.
- **France relue à temps** (`harvest_lufop.py check`) : une zone française est due chaque semaine ; dès qu'une seule dépasse 10 jours (`FRANCE_LATE_S`), le passage devient rouge, après avoir tout publié. Il faut environ 70 appels par jour pour tenir la semaine.
- La grille couvre l'Europe de l'Ouest (35,9–55,1° N, 9,6° O–19° E ; `GRID_VERSION` 2), pas de 60 km, cercles de 45 km, découpés quand une zone est saturée (200 résultats), jusqu'à 2 km.
- **La France d'abord** (`--france manifest.json` : une zone est française si elle atteint une tuile de routes françaises). Ordre des appels : françaises jamais lues, françaises lues il y a plus d'une semaine, étrangères jamais lues, étrangères lues il y a plus d'un mois (six mois pour une zone vide : la mer). Le reste du quota relit la France (plus d'un jour), puis l'étranger (plus d'une semaine).
- **Réponse vide suspecte** : une zone où la base connaît au moins 10 radars (`DROP_MIN_COUNT`) et qui en rend moins de la moitié compte comme un appel raté (rien n'est marqué disparu, le passage s'arrête). La baisse est acceptée si elle se confirme 3 jours plus tard (`CONFIRM_S`).
- Une zone dont l'appel échoue attend 24 h (`failed`, `RETRY_S`) : une erreur ne bloque pas les passages suivants sur la même zone.
- Chaque radar garde `first`, `seen`, `missing`.

### La base chiffrée (`lufop_db.sh`)

- AES-256 (`openssl`, PBKDF2), secret `LUFOP_DB_KEY`. Fichiers `lufop.json.enc` et `lufop.json.enc.bak` sur la release `data`.
- **Sauvegardée juste après la récolte, avant la fusion** : le quota du jour est dépensé, rien ne doit le faire perdre. Elle est écrite sur le disque avant chaque appel (heure de l'appel comprise) et envoyée même si la récolte échoue ou est annulée.
- **Deux copies** : `.bak` d'abord, puis la principale (`--clobber` supprime avant d'envoyer : un envoi raté laisse toujours une copie au moins aussi récente). La copie de secours est reprise si la principale manque ou ne se relit pas.
- **Une base présente sur la release doit se relire**, sinon le job échoue : jamais de redémarrage silencieux à zéro.
- Une base qui garderait moins de 90 % des radars publiés n'est pas publiée : les radars publiés restent, avec le nouveau journal d'appels, et la fusion continue avec eux.
- Base publiée illisible au moment de publier : la copie lue au début du job (`.fetched`, jamais envoyée) sert de comparaison, le journal d'appels du passage n'est pas perdu.

## Routes et limites (`build_roads.py`)

- Lit l'extrait France et écrit les tuiles de 0,5° avec la limite de chaque segment et sa provenance (`src` 0 à 3, voir `architecture.md`).
- **Tags lus sans `maxspeed`** : `maxspeed:type`, `source:maxspeed`, `zone:maxspeed`, `zone:traffic` (`FR:urban`, `FR:rural`, `FR:zone30`, `FR:zone20`, `FR:living_street`…). `parse_speed` ignore la casse et lit `FR:motorroad` = 110, `FR:zone50`, `FR:30` comme limites implicites.
- **Limite par défaut du lieu** (`Place`, `src` 3), seulement là où elle est claire :
  - zones bâties = `landuse` (`residential`, `retail`, `commercial`) + blocs de rues résidentielles (3 × 3 cellules dont 4 ont une rue) ;
  - 50 seulement si la cellule de la route et les 8 autour sont bâties (`URBAN_RING`), sur une route principale à communale (`AREA_CLASSES`) ;
  - jamais de 80 deviné, jamais de 50 deviné sur une voie rapide (`trunk`) ; sinon aucune limite.
- Mesuré sur toute la France (13/11/2026, 251 944 km de routes à double sens à limite connue) : l'ancienne règle « 50 en zone `landuse`, 80 ailleurs » n'était juste qu'à 60,5 % ; le 50 actuel est juste (≤ 50) à 96 %, l'écart restant étant surtout des zones 30. Un 80 deviné, même limité aux routes communales loin de tout bâti, est faux 4 fois sur 10.
- **Panneaux d'agglomération** (`snap_to_signs`) : sur une route sans limite étiquetée, un changement bâti / non bâti à moins de 200 m (`SIGN_SNAP_M`) d'un panneau posé sur un de ses nœuds (`traffic_sign=city_limit`, `FR:EB10`, `FR:EB20`) est déplacé sur le panneau.
- À chaque passage, la règle du lieu est contrôlée contre les routes à limite connue, par classe de route : résumé dans le journal de `data.yml` (`--check` pour le faire sans écrire les tuiles). **À relire avant de toucher à la règle.**

## Tunnels (`build_roads.py`)

- `straight_for_map` calcule dans `data.yml` la clé facultative `mapStraight` de chaque tuile. Un tracé à plus de deux points peut se réduire à un trait en mode Essentiel si les points progressent sans retour en arrière à 1,5 m au plus de ce trait. Les boucles et les virages restent entiers. Conserver tous les points des segments pour les alertes.
- Clé `"tunnels"` : les segments où le ciel est caché sur toute la longueur (`is_tunnel` : `tunnel=*` sauf passage sous un immeuble et buse, `covered=yes`). L'appli y suit la route sans GPS jusqu'à la sortie (`alertes.md`).

## Dangers de la route (`build_roads.py`)

- Genres : passages à niveau (`railway=level_crossing`), virages dangereux (panneaux `FR:A1a` à `A1d`, `hazard=curve`…), enfants (`FR:A13a/b`, `hazard=children`, `school_zone`).
- Les cabines de péage (`barrier=toll_booth`) prennent l’indice 3 après les dangers existants. Elles ne servent qu’à la musique. Ne pas utiliser `toll=yes` qui décrit un axe payant entier, ni les portiques en flux libre. Les anciens lecteurs de tuiles ignorent cet indice inconnu.
- **Seulement sur les nœuds de la route elle-même** : un panneau à côté ne dit ni sa route ni son sens.
- **Écrits une fois** (`hazard_rows`) : un nœud partagé par deux chemins ne donne qu'une ligne ; même danger à moins de 30 m le long du chemin (`HAZARD_MERGE_M`, deux voies d'un passage à niveau) : un seul ; à un carrefour (3 branches ou plus), une ligne par route d'arrivée.
- Ne pas déduire des virages de la géométrie : sur une route de montagne, une annonce par virage.
- Couverture OSM inconnue : le journal de `data.yml` donne les nombres.

## Carrefours de l'entraînement au permis (`build_roads.py`)

- Clé `"junctions"` : pour chaque route qui arrive à un carrefour, ce que le conducteur y rencontre (stop, cédez le passage, feux, entrée de rond-point, priorité à droite, carrefour sans panneau connu). Lus sur les nœuds de la route elle-même (stop et cédez à moins de 40 m, tournés vers lui), comme les dangers. La règle complète, son ordre et les nombres de Crépy-en-Valois : `entrainement.md`.
- Ne jamais en déduire « tu es prioritaire » : un panneau manquant dans OSM rendrait la priorité fausse. Le journal de `data.yml` donne le nombre de chaque genre.

## Voitures radar privées (`build_patrols.py`)

- **Ce que c'est** : chaque vitesse relevée par les voitures radar à conduite externalisée, avec l'endroit et l'heure, un fichier par année (plusieurs centaines de Mo). Leur position en direct n'est publiée nulle part : on connaît les routes et les heures où elles ont roulé le plus souvent, pas où elles sont.
- Bibliothèque standard seule ; lit les fichiers des deux dernières années en flux. Les colonnes sont reconnues par leur contenu (date et heure ISO ou françaises, en une ou deux colonnes, avec ou sans fuseau ; position « lat lon », WKT ou deux nombres ; séparateur et en-tête trouvés seuls). Le journal dit ce qui a été reconnu ; un fichier dont plus de 10 % des lignes ne se lisent pas est refusé.
- Colonnes réelles (premier passage) : `date`, `position` (« lat lon »), `mesure`, `limite`, heure de Paris.
- **La règle** (`RULES`, version 2) : ce qui compte est la fréquence, pas l'habitude. Sur les 365 derniers jours des données (`WINDOW`), une cellule d'environ 1 km est « fréquente » à une tranche de 3 heures si une voiture y est passée au moins une fois sur dix (`chance`), les jours retenus. Un jour de la semaine est retenu à partir de 0,8 fois sa part normale (`day_share`), après ajout de 30 jours répartis également (`even_days` : quelques passages ne font pas une habitude).
- **Géométrie** : les cellules d'environ 15 m où une mesure a eu lieu dans au moins deux mois différents (`point_months`). Vu un seul mois, un point n'est jamais revu l'année suivante dans 32 % des cas ; vu deux mois, 6 %.
- **Ne pas revenir à la version 1** (24 jours en deux ans, tranche à 10 % des jours de la cellule) : elle disait quand les voitures passent, pas si elles passent souvent ; presque toute route principale était annoncée toute la journée. Régler `chance` avec le tableau des « Derniers relevés », pas au jugé.
- **Sur les tuiles** (`build_roads.py --patrols`) : un segment est marqué quand 60 % de ses points (`COVER`, un tous les 20 m, `SAMPLE_M`) tombent sur une cellule de mesure ou une voisine, dans une cellule fréquente ; il porte les créneaux de ses cellules. La route parallèle à 60 m, celle qui croise et la bretelle qui s'écarte ne sont pas marquées.
- `patrols.json.gz` sert aussi de cache : relu seulement si le jeu de données ou une règle change. L'app ne le lit pas.
- **Jamais au prix des tuiles** : fichiers officiels injoignables, illisibles ou plus de 60 min de calcul → le résultat précédent sert ; sans résultat précédent, tuiles écrites sans la clé `patrols`, avec un avertissement.
- **Régions sans mesures** : l'État n'en publie presque aucune en Île-de-France, Auvergne-Rhône-Alpes, Provence-Alpes-Côte d'Azur, Occitanie et Corse (2023 et 2024 : zéro autour de Paris, Lyon, Marseille, Nice). L'app n'y annonce donc presque jamais de voiture radar ; aucun réglage n'y change rien.
- Idées pas faites : distinguer les deux sens, peser par les excès relevés.
- Limites : c'est une probabilité tirée du passé, pas une détection, et elle vieillit. Règle apprise sur 2023 : 12,7 % de passages réels dans les trois mois suivants, 6,1 % au bout d'un an. Les dernières mesures publiées sont de décembre 2024.

## Sources écartées

- **Overpass** : trop instable (voir « Pièges de la CI »).
- **Waze live-map** (`/live-map/api/georss`) : 403 sans navigateur.
- **Listes payantes ou fermées** (dont SCDB) et reprises sans apport de la liste officielle française.
- **Radars mobiles en direct** : aucune source gratuite (Lufop gratuit n'en donne pas).
- **Base hébergée** (Supabase, Firebase, Cloudflare D1, VPS) : écartée, tout est fichier de release.

## Derniers relevés

- **Publication du 18/12/2026** (`data.yml` 50344174126) : 9 429 radars en France, 26 246 à l'étranger ; 1 938 au sens sûr (relation ou tronçon OSM) ; 1 406 tourelles ou urbains dans les deux sens ; 18 807 caméras OSM des pays voisins. Ce passage n'avait lu que 69 villes (avant `places.osm.pbf`) : aucun regard de caméra confirmé ni retourné.
- **Texte officiel contre regard des caméras** (18/12/2026, mesure locale sans Lufop, 1 289 radars lus) : 643 confirmés, 249 à l'envers, 63 en travers, 157 textes sans cap ; 113 `FE…` reclassés en feux rouges.
- **Discriminants** (03/12/2026) : 230 à 110, 113 à 130, 161 à 90, 30 à 70, 17 à 80, 1 à 50, 2 sans limite. La caméra OSM égale la limite VL 431 fois sur 450.
- **Radars sans limite** (03/12/2026) : 411 fixes, 35 débuts et 30 fins de tronçon.
- **Base Lufop** (01/12/2026) : 38 886 radars, France entièrement lue, étranger aux deux tiers ; 1 185 « Chantier » dont 955 à moins de 50 m d'un itinéraire officiel ; aucun « Mobile » ; environ 1 605 « fixes » absents de la liste officielle (frontière, autonomes, leurres : à typer en lisant l'histogramme des noms du résumé du job).
- **Azimut Lufop** (01/12/2026, 2 915 radars comparés) : 63 % même sens, 32 % opposé ; par `flash` : `F` 87 % même sens, `B` 81 %, `D` 64 % opposé.
- **Doublons** (28/10/2026) : 253 fondus, paires à limites contradictoires 63 → 2.
- **Voitures radar** (22/12/2026, mesure locale sur toutes les tuiles) : 2023 (12,8 millions de mesures) et 2024 (9,6 millions), rien de 2025 publié. Version 1 : 43 638 cellules, 49 307 km marqués, dont 47 488 annoncés un mardi à 10 h. Version 2 : 6 864 cellules, 7 397 km, dont 5 594 un mardi à 10 h. `build_patrols.py` lit les deux années en 90 s environ, avec 1,9 Go de mémoire.
- **Choix du seuil des voitures radar** (appris de juillet 2023 à juin 2024, vérifié sur les six mois suivants) : part des créneaux annoncés où une voiture est vraiment passée, et part des passages couverts. Version 1 : 3,1 % et 78 %. `chance` à 5 % : 5,6 % et 45 % ; à 8 % : 7,4 % et 29 % ; à 10 % (retenu) : 8,5 % et 21 % ; à 12 % : 9,8 % et 15 %.

## Tester en local

- Commandes dans `AGENTS.md` et `architecture.md`. Installer `pipeline/requirements.txt` avec pip pour les tests. La fusion quotidienne lit les données normalisées sans dépendre de `pyproj` ni de `osmium`.
- Petit extrait : `https://download.geofabrik.de/europe/france/corse-latest.osm.pbf` (35 Mo, environ 20 s). Sans accès à Geofabrik, un petit fichier `.osm` XML écrit à la main se lit pareil (ids triés : nœuds, puis chemins par id croissant).
- `build_patrols.py local out/patrols.json.gz mesures.csv` lit des fichiers locaux (`fetch` = depuis data.gouv, en CI).
- Depuis le conteneur cloud, data.gouv.fr et Geofabrik sont injoignables ; la carte Sécurité routière et les releases GitHub répondent. Pour tester la reprise sur copie, remplacer `official()` par une fonction qui lève : `official.json` prend le relais.
- Tests : `python -m unittest discover -b -s pipeline/tests` (fusion, tuiles, contrôle, envoi avec un faux `gh`), lancés aussi par `pipeline.yml` à chaque push qui touche le pipeline.
- Toute nouvelle règle de fusion ou de sens se mesure avant et après sur les mêmes entrées (comptes par type, `check_data.py`), et les bancs du cœur sont relancés (`:core:sweep`, `:core:audit`, voir `alertes.md`).
