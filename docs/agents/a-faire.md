# À faire, à vérifier, à décider

Fiche pour les agents : ce qui reste ouvert. Les règles valables pour toute tâche sont dans `AGENTS.md`. Un point fait ou tranché est retiré d'ici (et sa règle écrite dans la fiche du sujet) ; cette liste ne garde pas ce qui est fini.

## À décider par l'auteur (demander avant de faire)

- **Clips musicaux sur YouTube.** Piste simple : reconnaître un clip (« Artiste - Titre », chaîne VEVO / Topic / Officiel) et lui chercher le Canvas du titre, comme pour Deezer. Piste écartée : jouer le clip lui-même en fond (contraire aux conditions de YouTube, fragile, double les données).
- **Idées d'immersion** : autres adaptations de l'écran à la situation (lieu, heure).
- **Profil moto.**
- **Android : Zenith plus vif juste après une mise à jour.** Un fichier de code préparé (`.dm`) joint à l'installation éviterait les premières minutes plus lentes, mais il touche au chemin des mises à jour : à essayer seulement si l'auteur accepte ce risque.
- **Vérification des développeurs Android** (developer.android.com/developer-verification/guides/faq) : en 2027, partout, une appli d'un développeur non enregistré ne s'installe **ni ne se met à jour** sur un Android certifié (dès Android 8, par les services Google, même sur un téléphone jamais mis à jour) que si le conducteur a fait une fois le « parcours avancé » : mode développeur, redémarrage, 24 h d'attente, confirmation, puis « pour toujours ». Piste de l'auteur : ce parcours, pas de compte Google (ni 25 $ et pièce d'identité, ni compte gratuit limité à 50 appareils). Expliqué dans `docs/installer-android.md` (« Développeur non vérifié ») : qui n'a pas encore Zenith ne peut le lire que là. Rien dans l'appli (décision de l'auteur : ni avertissement ni mise à jour pour ça). Reste à relever le nom français exact du réglage sur un téléphone, et à vérifier si une mise à jour passe encore sans question (une source dit qu'Android affiche « Installer quand même » aussi aux mises à jour). Pas de recours auprès de Google pour Play Protect (l'auteur n'en veut pas).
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
- Fluidité de Démarrer, d'Arrêter et de l'ouverture des réglages, niveaux Allégé, Minimal et Essentiel (autoradio, vieux téléphones), carte simple, écran au repos, décor allégé par la chaleur (liste dans `fluidite.md` ; demander un « Relevé de fluidité » partagé depuis les réglages) ; chiffres et logos de Waze et Maps d'Android à côté de l'iPhone.
- Mise à jour : fenêtre au milieu et ses secondes, détection de Play Protect (activé, puis coupé : l'installation part-elle seule ?), rappel à la voix sur une conduite partie seule, notification à l'arrivée (Android ; iPhone : ouvre-t-elle BariStore ?), le lien `ashell://` du bouton « Installer », Zenith dans LiveContainer (alertes écran éteint, notification du radar et « Ignorer », lien de la voiture, Spotify, Apple Music, petite fenêtre ; puis corriger la colonne « Sûr ? » de `docs/livecontainer.md`), fenêtre obligatoire après 2 semaines.
- Son en vrai : la voix d’Hugo et les sons « Cabine » en roulant (clarté, force à 30 et à 130 km/h), l'alerte qui part du téléphone quand la voiture joue la radio puis de la voiture quand le téléphone joue la musique, le début jamais avalé par le Bluetooth, le volume des alarmes remis après la conduite ; iPhone : voix lue, musique en pause puis reprise.
- Page d'autorisations : chaque page et son passage à la suivante sur un vrai téléphone, le déblocage de la musique sur Android 13+, et plus aucun éclair de cette page à l'ouverture (sur Android la cause n'a pas été trouvée dans le code : une seconde lecture l'évite).
- « Ignorer » : facile à toucher en roulant, son coupé net, place sous l'île (petit écran, paysage), « Annuler » ; dans la notification et le menu de la petite fenêtre (Android), dans l'Activité en direct et la Dynamic Island dépliée (iPhone, hauteur limitée à 160 pt).
- Île (au repos et pendant une alerte) : centrée sur la caméra, aucun mot dessous, entre l'heure et la batterie, sur plusieurs tailles d'iPhone et d'Android ; texte de 4 s avec et sans voix, distance de la zone radar, « Suspendre » et « Reprendre » en portrait et en paysage. Sur l’autoradio Android 10, écouter Claire et vérifier les bips à 80 devant un radar à 70.
- Sons sur tous les boutons et leur niveau au volume des médias ; pression liquide ; interrupteur ; transitions de pile.
- Musique seulement baissée pendant le vol, pause pendant les alertes et reprise, Canvas selon la vitesse, Canvas sur Deezer / YouTube Music / Apple Music, glissement et boutons ±10 s.
- Petite fenêtre large (16:9) avec la carte entière et le Canvas en fond ; sur iPhone, sans allure de lecteur vidéo.
- Paysage façon CarPlay, thème clair, réglages en menu, heure et batterie.
- Démarrage automatique : s'ouvre-t-il vraiment seul pour un passager, dans un bouchon, plusieurs fois par jour ? Caché jusqu'à la route ; raccourci de l'iPhone ; plusieurs voitures ; mises à jour sans forcer l'arrêt.
- Tout ce qui touche un Samsung (Blocage automatique, mise en veille) : aucun Samsung essayé.
- Point bleu et faisceau de la boussole (sens du faisceau, téléphone debout sur un support).
- Entraînement au permis : force et bruit des vibrations en poche (Android et iPhone), son du téléphone coupé puis remis, iPhone gardé devant écran éteint par le capteur de proximité (liste complète dans `entrainement.md`).

Quand l'auteur confirme un point, retire-le d'ici et de la fiche.
