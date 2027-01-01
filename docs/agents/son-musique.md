# Son des alertes et musique

Fiche pour les agents : le son des alertes (focus audio, voix, bips, sortie du son, niveaux) et la musique (carte Musique, lecteurs, Canvas, compte Spotify). Les règles valables pour toute tâche sont dans `AGENTS.md`.

Voisins : la mise en page du Canvas et de la carte, le mode musique selon la vitesse et les sons de boutons (`UiSound`) sont dans `docs/agents/interface.md` ; ce qui est annoncé et le rythme des bips (`Announcer`, `DangerBeeps`) dans `docs/agents/alertes.md` ; la session audio d'iOS, la musique sur iPhone et sa petite fenêtre dans `docs/agents/ios.md`.

## À ne pas casser

- **Baisser la musique à l’approche** (`lower_music_stops`, activé par défaut). Le péage et le passage à niveau demandent une baisse temporaire, indépendamment de la voix, des bips et de la pause des alertes. Pas de nouveau son. Un seul maintien audio par passage, renouvelé par les positions. Une annonce peut interrompre la musique, puis elle reprend encore basse jusqu’à la sortie. Restituer en cas de perte du GPS, d’arrêt, de désactivation ou après 6 s sans renouvellement (`HazardWatch.MUSIC_TIMEOUT_MS`). Respecter un volume changé à la main. Utiliser les mécanismes de baisse existants du téléphone et de Spotify Connect. Sur le Web, seul un lecteur distant compatible relié à Spotify peut être commandé.
- **Musique en pause pendant les alertes**, activé par défaut (clé `alerts_pause`) : toute alerte, bip ou voix, met la musique ou la vidéo en pause (« autant la mettre en pause, baissée on ne l'entend pas ») ; désactivé, elle baisse seulement. Les anciennes clés `voice_pause` et `pause_music` sont supprimées au chargement : ne pas les relire.
- **Jamais de coupure nette** : la musique est baissée d'abord, mise en pause 0,65 s plus tard, relancée encore basse, puis remontée en fondu.
- **Au décollage, la musique est seulement baissée, jamais en pause.** Ne pas revenir à la pause : un lecteur mis en pause ne repart que s'il le veut bien (YouTube surtout ne repartait pas).
- **Un seul propriétaire du focus audio** pour les bips et la voix (`AudioDucker` sur Android, `AudioFocus` sur iPhone) : deux propriétaires se rendent le focus l'un à l'autre.
- **Sons originaux, fabriqués par nous** (`scripts/sounds.py`), jamais ceux de Coyote ni de Tesla (protégés). Doux : fondus d'entrée et de sortie, pas de fin nette, pas de clochette aiguë ni d'impact agressif, jamais saturés.
- **Les alertes et la voix ne sont jamais baissées par `Loudness`** : seuls les sons de boutons et du décollage le sont. Les alertes suivent la vitesse (`SmartSound`).
- **Un geste sur la carte Musique est toujours volontaire et réversible** (voir « Gestes »).
- **La carte Musique ne montre un lecteur qu'après qu'une musique a joué pendant ce trajet** (`MusicGate`) : pas de titre fantôme resté en pause depuis la veille.
- **Canvas** : seul un MP4 HTTPS de `*.scdn.co` est accepté, téléchargé une fois puis joué en local, muet ; toute erreur est silencieuse (la pochette reste). Aucun cookie `sp_dc` ni compte dans les services Canvas.
- **Ne pas contourner les paramètres restreints d'Android** pour l'accès aux notifications (par exemple en déclarant une autre source d'installation).
- **Un téléphone n'est jamais baissé à distance par l'API Spotify** : le système le baisse déjà (`SpotifyDuck`).
- **L'entraînement au permis ne fait aucun son** (ni alerte, ni voix, ni bouton, ni décollage), ne monte pas le volume, n'ouvre pas la musique, et met le volume des médias à zéro le temps de l'entraînement : voir `entrainement.md`.

## Focus audio : baisse et pause

Android : `AudioDucker.kt`. iPhone : `AudioFocus` (détail dans `docs/agents/ios.md`).

- Baisse : `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` (Android descend la musique à environ 20 % et la remonte, en fondu). Pause : `AUDIOFOCUS_GAIN_TRANSIENT`, prise 0,65 s après la baisse (`FADE_MS`).
- `AudioDucker.acquire(pause)`, `release(pause, holdMs)`, `duckFor(durationMs, holdMs, pause)`. La musique est rendue 0,9 s après le dernier son (`HOLD_MS` = 900 ; 1,5 s était jugé trop long : « il a fini de parler et ça ne remonte pas »).
- Bips de danger (`AlertSounds.beep`) : entre deux bips (jusqu’à 1,2 s d’écart) la musique reste baissée ou en pause au lieu de pomper ; elle reprend 2,2 s après le dernier bip.
- **Un bip seul met aussi en pause** (voix coupée) : ne pas revenir à la baisse seule, l'auteur trouvait que le réglage « ne marchait pas ».
- **Retour progressif** : le focus de pause est rendu et repris aussitôt en baisse, le lecteur repart à 20 %, puis Android le remonte 0,7 s plus tard (`RISE_MS`, `riseMs` sur iPhone). Fin de conduite : rendu d'un coup.
- **Lecteur qui n'obéit pas** (`NowPlaying.pauseForAlert` / `resumeAfterAlert`, règles dans `core/AlertPause`, accès aux notifications nécessaire) : ce qui jouait est noté avant la pause ; encore en lecture 0,6 s après, il est mis en pause par sa session ; encore en pause 0,8 s après le retour, il est relancé. Jamais relancé : ce qui ne jouait pas avant, si autre chose joue, pendant un appel, ou si le conducteur a touché lecture / pause sur la carte. Une vidéo envoyée sur une télé (lecture à distance hors Spotify) n'est pas touchée.
- La voix finie, si des bips continuent avec le réglage désactivé, la musique rejoue baissée : il faut rendre le focus puis le reprendre en baisse (un lecteur en pause ne reprend qu'au retour du focus).
- Bips de danger muets pendant que la voix parle.

## La voix de Zenith (`core/Speech`, `sounds/voice/`)

- **Timbre d’Hugo** choisi à l’écoute, sans modifier la hauteur de la voix masculine. Sur les deux téléphones, `VoiceTone` traite la phrase assemblée à 48 kHz en arrière-plan, y compris l’extrait des réglages. Graves à +3 dB (380 Hz), aigus à −1 dB (3 200 Hz). Quand un « s » ou un « ch » siffle, les aigus sont adoucis jusqu’à 4 dB de plus, puis reviennent progressivement. Le niveau moyen est conservé dans la limite des crêtes. Aucun changement de hauteur, de débit ni des bips. Garder les fichiers d’origine pour éviter une seconde compression.
- **La même pour tout le monde, dans l'appli** (décision de l'auteur) : « Hugo », la voix masculine `M4` de Supertonic 3, enregistrée d'avance. Ni synthèse du téléphone, ni Internet, ni moteur à installer. Ne pas revenir à la voix du téléphone : elle changeait d'un appareil à l'autre, manquait sur les autoradios et tombait en panne en route.
- **Phrases en morceaux** : `Speech.clips(texte)` découpe une annonce en enregistrements (« Radar fixe dans 300 mètres, » puis « limité à 80 »), séparés de `Speech.GAP_MS`. Les nombres dits sont arrondis pour tenir dans la liste (`spokenDistance`, dans `Announcer`). `SpeechTest` refuse une phrase possible sans enregistrement, et un enregistrement qui ne sert plus.
- **Ajouter ou changer une phrase** : modifier `Announcer` et `Phrases.kt`, `./gradlew -q :core:phrases > phrases.tsv`, puis `python3 scripts/voice.py phrases.tsv` (ne fait que ce qui manque ; une vingtaine par minute à trois processus, 4 Go de mémoire). Chaque enregistrement est réécouté par une reconnaissance vocale et redit jusqu'à être compris ; ce qui ne l'est jamais est affiché : à écouter. La voix lit le x de « dix », « six », « soixante » (« cent diks ») : `X` dans `voice.py` les écrit comme ils se disent.
- Format : Ogg Opus mono, 16 kbit/s (environ 4 Mo en tout), décodé au moment de parler. Android : `VoiceClip` (Concentus, dans le cœur JVM) lit directement les fichiers embarqués sans dépendre des codecs de l’autoradio. `SpeechTest` les décode tous. Délai de lecture de 5 s au plus. iPhone : le même son, remis dans un fichier CAF par `scripts/voice_caf.py` pendant la compilation (`ios/voice/`, jamais dans git), vérifié par `scripts/check_voice.swift`.
- Licence : OpenRAIL-M, dont l'auteur ne réclame aucun droit sur ce que la voix dit. Le modèle n'est pas dans l'appli, seulement les enregistrements.
- Alerte urgente (ralentis, limite, flash) : elle coupe la phrase en cours et fait sauter celles qui attendent. Réglage « Annonces vocales » désactivé : les mêmes sons, sans la voix.

## Sons des alertes (`core/AlertTone`, `sounds/tones/`)

- **Famille « Cabine »**, choisie par l'auteur à l'écoute : sons ronds et feutrés, proches de ceux d'une voiture électrique. Tous (alertes, bips, boutons) sont fabriqués par `scripts/sounds.py` et embarqués en WAV stéréo 24 kHz, les mêmes sur les deux applis. Hauteur choisie par l'auteur à l'écoute : un ton sous la première version, trop claire ; pas plus bas, un petit haut-parleur de téléphone rend mal les graves. Pour les changer : le script, puis faire écouter à l'auteur avant. Ne pas revenir aux sons calculés dans le téléphone.
- Le son et la voix d'une alerte sont **un seul flux** (`AlertSounds`, les deux applis) : la voix entre pendant que la fin du son résonne (`AlertTone.voiceAfterMs`) et sort toujours au même endroit.
- **Bips de danger** en trois couleurs selon la distance (`DANGER_FAR`, `DANGER_NEAR`, `DANGER`), les premiers plus doux ; rythme dans `docs/agents/alertes.md` (`DangerBeeps`).

## Son intelligent (`core/SmartSound.kt`, testé)

- **Où sort une alerte, en Bluetooth** (`SoundRouter`, Android) : une voiture ne joue le téléphone que si elle est réglée dessus ; qui écoute la radio n'entendrait pas une alerte envoyée là. L'alerte suit donc la musique : le téléphone en joue (ou vient d'en jouer, 5 s), elle part dans la voiture ; il n'en joue pas, elle sort de son haut-parleur. Une seule sortie à la fois, voix comprise. Casque, écouteurs, intercom de casque moto (reconnus à leur nom) : toujours dans les oreilles. Autoradio et prise jack : rien à choisir.
- Réglage « Sortie du son » (page de Son et voix, clé `sound_choice`) : **Automatique** par défaut, Voiture ou Téléphone pour forcer. Android seulement, voir `docs/agents/ios.md`.
- Haut-parleur : joué comme une alarme (`USAGE_ALARM`), le seul volume qu'Android garde à part de celui de la voiture ; monté à 60 % pour la conduite comme celui des médias (`DriveVolumes`). Volume des alarmes à zéro, ou pas de haut-parleur : la voiture.
- **Force selon la vitesse** (`SmartSound.beepDb`) : pleine à partir de 110 km/h (70 pour les bips de danger), jusqu'à 9 dB plus douce en ville, la voix baissée de moitié moins ; jamais plus douce si le volume est déjà bas. Pas de micro.
- **Réveil du Bluetooth** (`leadMs`) : 300 ms de silence avant un son, 700 ms si rien ne jouait, rien si Zenith vient de parler ; sinon la voiture avale le début.
- Sons du décollage épinglés sur la sortie Bluetooth média (`AudioDucker.bluetoothMedia`). Ceux des boutons (`SoundPool`) ne peuvent pas l'être.
- Le volume des sons système (`USAGE_ASSISTANCE_SONIFICATION`) est muet en mode vibreur sur beaucoup de téléphones : un son qu'on doit entendre passe par le volume des médias ou des alarmes.

## Niveaux : `Loudness` et volume monté

- **Volume monté en conduite** (`core/DriveVolume`, `DriveVolumes` sur Android, réglage « Volume monté en conduite », clé `raise_volume`, activé) : au départ d'une conduite, le volume des médias monte à 60 % (`FLOOR`) s'il est plus bas ; à l'arrêt il revient où il était, sauf si le conducteur l'a changé entre-temps (`restoreTo`). Une conduite démarrée en roulant et encore cachée ne touche pas au volume (voir `docs/agents/conduite.md`).
- **Sons de boutons et du décollage au même niveau partout** (`core/Loudness.kt`) : ils suivent le volume des médias, que le conducteur monte pour les alertes. `Loudness` modélise la sortie par la courbe média par défaut d'Android (1 % −56 dB, 20 % −34, 60 % −11, 100 % 0) et plafonne ces sons à −17 dB (`CAP_DB`), leur niveau vers 50 % de volume : au-dessus ils baissent d'autant (80 % : −11,5 dB ; maximum : −17 dB), en dessous ils sont inchangés. Impossible de jouer plus fort que le volume réglé.
- Boutons, sous le décollage (`Loudness.buttonGain`) : « Démarrer » et « Arrêter » 6 dB plus bas (`START_DB`), tous les autres 16 dB (`TAP_DB`), deux fois moins forts à l'oreille. Entre eux, aucun ne ressort (`BUTTONS` de `scripts/sounds.py`).
- Ne pas revenir à un plafond de −10 dB sur une courbe en carré : il ne baissait que de 6 dB à 80 %, trop peu.

## Musique pendant le décollage et le retour

- À « Démarrer », `WarpSound.musicAway()` prend le focus en baisse (environ 0,5 s) : la musique reste basse pendant tout le vol. Au boum de l'arrivée elle reste baissée sous l'accord, puis `musicBack()` la remonte 0,8 s plus tard (`MUSIC_RISE_MS`). Même chose sur iPhone.
- Elle revient aussitôt si le vol est interrompu (« Arrêter »), si l'écran s'éteint ou si l'app est quittée pendant le vol ; et sans attendre le saut si la recherche GPS dépasse 12 s (`MUSIC_AWAY_MAX_MS`).
- Musique déjà en pause avant « Démarrer » : elle reste en pause (un lecteur qu'on démarre prend lui-même le focus, Android ne permet pas de le faire monter en fondu).
- Retour dans les étoiles : la musique baisse un instant sous le son (`homecoming`, `duckFor` avec 0,5 s de maintien).
- `WarpSound` a son propre `AudioDucker` (contexte de l'activité, donc client de focus distinct de celui du service).
- Animations de départ et d'arrivée désactivées (clé `flight_fx`, le défaut) : la musique n'est pas touchée.

## Carte Musique (`MediaBar.kt`, `NowPlaying.kt`, `core/Music.kt`)

- Pour **tout lecteur** qui publie une session média (Spotify, YouTube, YouTube Music, Deezer…) : pochette, titre, artiste (ou chaîne), précédent / lecture-pause (disque blanc) / suivant, progression.
- Progression : `PlaybackState.position` + `lastPositionUpdateTime` + `playbackSpeed`, durée `METADATA_KEY_DURATION`, redessinée 4 fois par seconde sans recomposition ; pas de ligne sans durée.
- La carte est en verre, comme les puces et les boutons, et **prend trois formes selon le moment** (`Cockpit.Player`, voir `docs/agents/interface.md`) : `BIG` à l'arrêt (148 de haut : titre, artiste, cœur, barre de lecture, précédent / lecture de 56 / suivant), `SLIM` sur la route (58 : titre, artiste, les trois boutons, la fine ligne en bas ; pas de pochette, le Canvas est l'image), `MINI` vite ou en alerte (44 : « titre · artiste » sur une ligne, lecture-pause, suivant). La hauteur change en ressort, le contenu en fondu. « Lance ta musique » garde sa bande (72, 58 hors arrêt).
- **Toucher la carte hors de ses boutons ouvre le lecteur**, et toute la carte s'enfonce sous le doigt ; appui long : pareil. Ouverture par `sessionActivity`, sinon le lanceur de l'appli. Android 14+ : le `PendingIntent` de la session est créé par le lecteur en arrière-plan, il faut `setPendingIntentBackgroundActivityStartMode` pour qu'il démarre avec le droit de Zenith ; le repli `getLaunchIntentForPackage` exige les `<queries>` du manifeste.
- Ne pas revenir au geste « toucher la pochette pour inverser carte et Canvas » ni aux sons `MUSIC_UP` / `MUSIC_DOWN` : retirés à la demande de l'auteur.
- **`MusicGate`** (dans `core/Music.kt`, testé) : remis à zéro à chaque conduite (`reset`) ; `shows(playing)` ne devient vrai qu'une fois une musique entendue, puis le reste (une musique mise en pause ensuite reste affichée). Utilisé par `NowPlaying` et `MusicCenter` (iOS).
- **« Lance ta musique »** : pendant une conduite, si Zenith peut voir les lecteurs (Android : accès aux notifications ou compte Spotify ; iPhone : compte Spotify ou Apple Music autorisé) et que rien ne joue, une bande de même taille le dit. La toucher ouvre la dernière appli de musique écoutée (clé `last_player`), sinon la première installée de `PlayerChoice.TO_OPEN` (`PlayerChoice.toOpen`, testé). Elle laisse la place au lecteur en fondu dès qu'un titre arrive. Sans accès aux lecteurs : rien (Zenith ne peut pas savoir si la musique joue).
- En paysage, pas de lecteur sur la scène : la pochette et « titre suivant » dans le dock, et la page Musique (`MusicPage`, voir `docs/agents/interface.md`).

### Gestes

- Glisser vers la gauche = titre suivant, vers la droite = précédent.
- Jamais par accident : glissement long (`SWIPE_THRESHOLD` 72 dp de bande, environ 120 dp de doigt, avec résistance), nettement horizontal (dérive verticale inférieure à la moitié du trajet) ; une vibration et « Suivant › / ‹ Précédent » signalent le seuil ; revenir avant de lâcher annule ; un second changement attend 1 s (`SWIPE_COOLDOWN_MS`).
- Vibrations du glissement : `TICK` et `SWIPE` (`UiSound`).
- Spotify par compte connecté sans Premium : aucune commande ne marche, donc boutons grisés et glissement coupé.

### Vidéos YouTube (`VideoTitle`)

- Pour une vidéo classique regardée sur YouTube (`com.google.android.youtube` ; YouTube Music est déjà propre) : « Artiste - Titre (Clip officiel) » par « ArtisteVEVO » s'affiche « Titre » par « Artiste » (balises entre parenthèses retirées, suffixes VEVO / Topic / Officiel des chaînes).
- Miniature en 16:9 ; boutons « −10 » / « +10 » secondes à la place de précédent / suivant (`NowPlaying.seekBy`) ; le glissement change toujours de vidéo.
- Pas de Canvas pour une vidéo YouTube (idée en attente : `docs/agents/a-faire.md`).

## Quel lecteur suit la carte (`PlayerChoice`)

- Toutes les sessions sont suivies, pas seulement celle affichée.
- Ce qui joue gagne, une plateforme de musique d'abord (`PlayerChoice.MUSIC` : Spotify, Deezer, YouTube Music, Apple Music, Amazon, Tidal, SoundCloud, Qobuz…).
- Rien ne joue : la dernière plateforme de musique plutôt qu'une vidéo en pause.
- À rang égal, la carte garde celle affichée (pas de clignotement).
- Une vidéo YouTube qui joue pendant que Spotify est en pause prend la carte ; Spotify revient quand elle s'arrête.

## Pourquoi l'accès aux notifications (Android)

- `MediaSessionManager.getActiveSessions` exige `MEDIA_CONTENT_CONTROL` (réservé au système) ou un `NotificationListenerService` activé. `MediaListener` est ce service, vide : il ne lit aucune notification.
- Écartés : le `MediaBrowserService` des lecteurs (Spotify, YouTube Music et d'autres n'acceptent que des applis sur liste blanche) ; le SDK App Remote de Spotify (identifiant client, empreinte de l'APK, autorisation, AAR hors Maven, pour Spotify seul).
- Android 13+, appli installée hors store : l'accès est un « paramètre restreint » ; le parcours en trois étapes (`media_step`) et la place de la musique dans les autorisations sont dans `docs/agents/conduite.md`.
- L'accès n'est plus la seule voie : le compte Spotify le remplace (voir plus bas).

## Spotify : identifiant du titre et cœur

- L'appli Spotify met `spotify:track:<id>` dans `METADATA_KEY_MEDIA_ID` (parfois `METADATA_KEY_MEDIA_URI`). Seule la session de `com.spotify.music` donne un id (`SpotifyTrack.idFromSession`).
- Les diffusions `com.spotify.music.metadatachanged` donnent aussi l'id, mais seulement si l'utilisateur active « Device Broadcast Status » : inutile.
- **Cœur** (titres likés) : actions personnalisées de la session Spotify, `ADD_TO_COLLECTION` tant que le titre n'est pas liké, `REMOVE_FROM_COLLECTION` ensuite (Spotify propose l'inverse de l'état), envoyées par `sendCustomAction` : ni API Web ni compte. Affiché seulement si la carte fait au moins 340 dp de large. Sons `LIKE` / `UNLIKE`.

## Canvas (`SpotifyCanvas.kt`, `CanvasVideo.kt`, `core/Canvas.kt`, `core/src/jvm/CanvasFinder.kt`)

Réglage « Canvas Spotify », clé `spotify_canvas`, activé par défaut. Le Canvas tourne en boucle libre : pas de synchro avec la lecture (décision de l'auteur, impossible d'être exactement calé).

- **Pas d'API officielle.** L'adresse de la vidéo est demandée à deux services gratuits et non officiels, sans compte ni clé, tenus par d'autres projets :
  1. le magasin de Canvas de Spicy Lyrics : `regional.canvasstore.slnode.spicylyrics.org/provider/canvaslist/<id>` ;
  2. seulement s'il échoue, le serveur d'AuraMusic : `canvas.auramusic.site/api/canvas?trackId=<id>` (plus lent, parfois 15 s sans réponse).
- « Pas de Canvas » (environ un titre sur deux) est une vraie réponse, gardée un jour (`NONE_TTL_MS`) ; une vidéo trois jours (`VIDEO_TTL_MS`) ; si tout échoue, pause de 1 min qui double jusqu'à 30 min (`FIRST_PAUSE_MS`, `MAX_PAUSE_MS`).
- User-Agent honnête (`Zenith (+https://github.com/LightZirconite/zenith)`).
- **Pour tous les lecteurs** : hors Spotify et hors vidéo YouTube, `NowPlaying` remplit `canvasQuery` (titre, artiste, album, durée) et `CanvasFinder.search` demande à AuraMusic (`/api/canvas?song=&title=&artist=&album=&durationMs=`) le titre Spotify correspondant et son Canvas. La réponse est gardée sous la clé de recherche (casse et accents ignorés) et sous l'id Spotify. Couverture partielle (28/10/2026 : « Djadja » trouvé, « Jefe » et « Blinding Lights » non) : sans Canvas, la pochette floutée reste.
- **Vidéo** : MP4 H.264 1080×1920 de 3 à 8 s, sans son, environ 3,6 Mo (16 Mo au plus acceptés). Téléchargée une fois dans `cache/canvas/<id>.mp4` (60 Mo en tout, les plus anciennes partent), puis jouée en local : une lecture en boucle depuis le réseau pourrait la retélécharger à chaque tour.
- **Lecture** : `MediaPlayer` + `TextureView` (aucune dépendance), muet, en boucle, recadré au centre par matrice. Il ne joue que si la musique joue et que l'activité est démarrée (écran allumé, devant ou en petite fenêtre) ; il est libéré avec le composable. Toute erreur (lecteur, fichier, réseau) est silencieuse : la vidéo est oubliée et la pochette reste.
- `AndroidView` n'appelle sa fabrique qu'une fois : `CanvasVideo` est sous `key(file)`, sinon l'ancienne `TextureView` resterait branchée sur un lecteur libéré.
- Un seul lecteur vidéo à la fois : passer en petite fenêtre retire l'écran de conduite (lecteur libéré) avant de créer celui de la fenêtre.
- Sans Canvas : la pochette floutée (copie de 24 px agrandie, plus `Modifier.blur` sur Android 12+). En Minimal, en Essentiel ou sur un appareil très chaud, une image fixe de la pochette à la place des deux (`MusicStill`, voir `docs/agents/fluidite.md`). L'ambiance à l'écran (`MusicBackdrop`, masques, opacités, mode musique) est dans `docs/agents/interface.md`.
- **Services morts ou payants** (testés le 28/10/2026), à ne pas rebrancher : Paxsenix demande une clé (401 `key_required`) ; plusieurs déploiements Vercel de `spotify-canvas-api` ont disparu (`DEPLOYMENT_NOT_FOUND`) ou répondent 500 ; l'API publique d'Odesli (song.link) répond 401 `PUBLIC_API_ACCESS_DEPRECATED` ; les autres projets exigent un cookie `sp_dc` d'un compte connecté : jamais dans Zenith.

## Compte Spotify sur Android (`SpotifyAuth.kt`, `SpotifyPlayer.kt`)

Portage de l'iPhone, pour ceux qui n'arrivent pas à débloquer l'accès aux notifications.

- Une seule app Spotify, celle de l'auteur : `SPOTIFY_CLIENT_ID` (variable du dépôt) → `BuildConfig`. Vide (compilation d'un fork) : « Identifiant Spotify absent de cette version ». Limite de Spotify en mode développement : 5 comptes ajoutés par l'auteur, Premium exigé du propriétaire.
- PKCE dans le navigateur, retour `zenith://spotify-callback` sur `MainActivity` (singleTask), état vérifié, jetons dans les préférences privées (`spotify`), rafraîchis une minute avant expiration.
- Lu seulement pendant une conduite (`NowPlaying.start/stop`) : toutes les 3 s en lecture avec Zenith devant, 5 s derrière Waze, 10 s sans lecture ; 429 → `Retry-After`.
- Il entre dans `NowPlaying` comme une session de plus de `com.spotify.music` (`PlayerChoice`, Canvas par id, cœur par `/v1/me/library`). Si la vraie session de Spotify existe (accès donné), elle gagne et l'API n'est pas lue : pas de double carte.
- Sans Premium (403 `PREMIUM_REQUIRED`) : précédent / pause / suivant grisés, glissement coupé. Appris à la première commande, réappris à chaque conduite.
- Réglages : ligne « Compte Spotify », « Se connecter à Spotify » / « Se déconnecter ». Le compte compte comme l'étape « Musique » des autorisations (voir `docs/agents/conduite.md`).

## Spotify baissé et mis en pause sur un autre appareil (`core/SpotifyDuck.kt`, testé)

Quand Spotify joue en Connect (autoradio, enceinte), la baisse du téléphone ne l'atteint pas. Avec le compte connecté, Zenith baisse cet appareil, le met en pause et le relance par la Web API aux mêmes moments que la musique du téléphone.

- `GET /v1/me/player` puis `PUT /v1/me/player/volume?volume_percent=&device_id=`.
- Seulement si l'appareil actif n'est pas un téléphone (type autre que `Smartphone`), accepte le volume, joue, et si le compte n'est pas connu comme non Premium. Un téléphone n'est jamais baissé à distance : iOS 16+ ne donne aux apps que « iPhone » comme nom, Spotify dit « iPhone de … », l'iPhone était pris pour un autre appareil et baissé deux fois.
- Volume baissé au quart (`SHARE` 0,25), 10 % au moins (`FLOOR`) ; remis seulement s'il est encore à la valeur baissée (le conducteur ne l'a pas changé).
- **Remontée en fondu** : paliers à 45 %, 75 %, 92 %, 100 % de l'écart (`SpotifyDuck.rampUp`), 120 ms entre deux requêtes (`RAMP_STEP_MS`). Si Zenith reparle pendant la remontée, elle s'arrête et l'appareil redescend au même niveau (le volume d'origine est gardé).
- **Pause** (réglage `alerts_pause`) : `PUT /v1/me/player/pause?device_id=` une fois le volume bas (`pauseRemote`), même si l'appareil n'accepte pas le volume ; oubliée si l'alerte finit avant que le réseau réponde. Au retour, `PUT /v1/me/player/play` encore bas (4 essais, 1 s d'écart), puis la remontée ; pas si la musique est passée sur un autre appareil (`SpotifyDuck.shouldResume`). Ne pas se fier à « ça joue déjà » : juste après la pause, Spotify peut encore le répondre et la musique resterait coupée.
- Sans compte connecté mais avec l'accès aux notifications (Android), la session de Spotify le met quand même en pause, sans la baisse avant.
- Jamais bloquant : le son part tout de suite, les requêtes suivent en fond.
- Android : branché sur `AudioDucker` (à la prise du focus, rendu 0,9 s après le dernier son). iPhone : mêmes règles par `Bridge`, `SpotifyRemoteDuck` branché sur `AudioFocus` (voir `docs/agents/ios.md`).

## Non vérifié sur un téléphone

- Pause de la musique et des vidéos à chaque alerte, reprise en douceur, relance d'un lecteur qui ne repart pas (YouTube surtout).
- Sons épinglés sur le Bluetooth : le double son (téléphone puis Bluetooth) a-t-il disparu ?
- Spotify baissé puis mis en pause sur l'autoradio ou une enceinte, sa reprise et sa remontée en fondu (non vérifié en voiture).
- Musique baissée pendant le décollage puis remontée au boum.
- Niveau des sons de boutons et du décollage par rapport aux alertes, selon le volume.
- Canvas sur Deezer, YouTube Music et Apple Music ; glissement et boutons ±10 s sur une vidéo YouTube.
- Bande « Lance ta musique » et ouverture du bon lecteur.
