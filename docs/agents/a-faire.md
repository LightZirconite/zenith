# À faire, à vérifier, à décider

Fiche pour les agents : ce qui reste ouvert. Les règles valables pour toute tâche sont dans `AGENTS.md`. Un point fait ou tranché est retiré d'ici (et sa règle écrite dans la fiche du sujet) ; cette liste ne garde pas ce qui est fini.

## À décider par l'auteur (demander avant de faire)

- **Clips musicaux sur YouTube.** Piste simple : reconnaître un clip (« Artiste - Titre », chaîne VEVO / Topic / Officiel) et lui chercher le Canvas du titre, comme pour Deezer. Piste écartée : jouer le clip lui-même en fond (contraire aux conditions de YouTube, fragile, double les données).
- **Idées d'immersion** : autres adaptations de l'écran à la situation (lieu, heure).
- **Profil moto.**
- **Vérification des développeurs Android** (developer.android.com/developer-verification) : Google l'étend en 2027 à toutes les applis installées sur un Android certifié, hors Play Store compris. Sans rien faire, une installation demandera au conducteur un « parcours avancé » une fois. Choix : compte gratuit « distribution limitée » (50 appareils au plus, sans pièce d'identité), compte complet (25 $ une fois et une pièce d'identité, contraire à « rien de payant »), ou laisser les conducteurs passer par le parcours avancé. À revoir quand Google donne la date pour la France.
- **Recours auprès de Google contre l'avertissement de Play Protect** (formulaire gratuit, developers.google.com/android/play-protect/warning-dev-guidance) : seul l'auteur peut l'envoyer ; accepté, l'avertissement disparaîtrait pour tout le monde.
- **Boîtier ESP32** : dans ce dépôt, sur une branche `esp32` que l'auteur créera (voir `contribuer.md`).

## Données, à reprendre quand la base grossit

- **Azimut et `flash` de Lufop** : aucune valeur ne donne le sens à 95 % (relevé du 01/12/2026, dans `donnees.md`). Pas utilisé : un sens faux ferait rater un radar.
- **Typage Lufop** : environ 1 600 radars « fixes » de Lufop absents de la liste officielle (frontière, autonomes, leurres ?). Lire l'histogramme des noms dans le résumé du job `radars` et comparer avec les itinéraires de contrôle avant de typer plus finement.
- **Sens officiel** : restent les textes en noms de rues ou de portes, le périphérique (intérieur / extérieur), le radar qui n'est pas entre ses deux villes.
- **Zones bâties** : les panneaux d'agglomération posés à côté de la route (ceux posés sur la route sont lus).
- **Radars mobiles** : l'offre gratuite de Lufop n'en donne aucun. Rien à construire sans preuve du contraire.

## À vérifier sur le téléphone de l'auteur

Rien ne tourne sur un téléphone dans une session : chaque fiche finit par sa liste « Non vérifié sur un téléphone ». Les points les plus anciens, jamais confirmés :

- Décollage : saut au verrouillage, boum calé sur l'éclair (haut-parleur et Bluetooth), Terre calée sur la position sans tour en trop, fluidité du globe, retour dans les étoiles.
- Fluidité de Démarrer, d'Arrêter et de l'ouverture des réglages (Android, autoradio, iPhone) ; chiffres et logos de Waze et Maps d'Android à côté de l'iPhone.
- Mise à jour : fenêtre au milieu et ses secondes, détection de Play Protect (activé, puis coupé : l'installation part-elle seule ?), rappel à la voix sur une conduite partie seule, notification à l'arrivée (Android ; iPhone : ouvre-t-elle SideStore ?), fenêtre obligatoire après 2 semaines.
- Voix sur Android : laquelle des voix françaises est la plus agréable (« Choisir la voix »), et si le passage d'une voix à l'autre s'entend bien.
- Sons sur tous les boutons et leur niveau au volume des médias ; pression liquide ; interrupteur ; transitions de pile.
- Musique seulement baissée pendant le vol, pause pendant les alertes et reprise, Canvas selon la vitesse, Canvas sur Deezer / YouTube Music / Apple Music, glissement et boutons ±10 s.
- Petite fenêtre carrée avec la carte entière et le Canvas en fond ; sur iPhone, sans allure de lecteur vidéo.
- Paysage façon CarPlay, thème clair, réglages en menu, heure et batterie.
- Démarrage en roulant caché jusqu'à la route ; plusieurs voitures ; mises à jour sans forcer l'arrêt.
- Tout ce qui touche un Samsung (Blocage automatique, mise en veille) : aucun Samsung essayé.
- Point bleu et faisceau de la boussole (sens du faisceau, téléphone debout sur un support).
- Entraînement au permis : force et bruit des vibrations en poche (Android et iPhone), son du téléphone coupé puis remis, iPhone gardé devant écran éteint par le capteur de proximité (liste complète dans `entrainement.md`).

Quand l'auteur confirme un point, retire-le d'ici et de la fiche.
