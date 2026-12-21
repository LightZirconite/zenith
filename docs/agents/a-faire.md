# À faire, à vérifier, à décider

Fiche pour les agents : ce qui reste ouvert. Les règles valables pour toute tâche sont dans `AGENTS.md`. Un point fait ou tranché est retiré d'ici (et sa règle écrite dans la fiche du sujet) ; cette liste ne garde pas ce qui est fini.

## À décider par l'auteur (demander avant de faire)

- **Seuils des voitures radar trop larges.** Au premier vrai passage, 43 638 cellules sur 87 773 sont « régulières » et 49 147 km de routes sont marqués : presque toute route principale est « chaude » toute la journée en semaine, l'annonce perd son sens. Resserrer `RULES` dans `build_patrols.py` (voir `donnees.md`). Idées pas faites : distinguer les deux sens, peser par les excès relevés.
- **Musique qui ne repart pas après une alerte.** Certains lecteurs (YouTube surtout) ne reprennent pas seuls après une pause. Piste pas faite : relancer nous-mêmes le lecteur par sa session média quand il ne repart pas. En attendant, le réglage « Musique en pause pendant les alertes » désactivé ne fait que baisser.
- **Clips musicaux sur YouTube.** Piste simple : reconnaître un clip (« Artiste - Titre », chaîne VEVO / Topic / Officiel) et lui chercher le Canvas du titre, comme pour Deezer. Piste écartée : jouer le clip lui-même en fond (contraire aux conditions de YouTube, fragile, double les données).
- **Idées d'immersion** : autres adaptations de l'écran à la situation (lieu, heure).
- **Profil moto.**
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
- Sons sur tous les boutons et leur niveau au volume des médias ; pression liquide ; interrupteur ; transitions de pile.
- Musique seulement baissée pendant le vol, pause pendant les alertes et reprise, Canvas selon la vitesse, Canvas sur Deezer / YouTube Music / Apple Music, glissement et boutons ±10 s.
- Petite fenêtre 16:9 avec la carte entière et le Canvas en fond ; sur iPhone, sans allure de lecteur vidéo.
- Paysage façon CarPlay, thème clair, réglages en menu, heure et batterie.
- Démarrage en roulant caché jusqu'à la route ; plusieurs voitures ; mises à jour sans forcer l'arrêt.
- Tout ce qui touche un Samsung (Blocage automatique, mise en veille) : aucun Samsung essayé.
- Point bleu et faisceau de la boussole (sens du faisceau, téléphone debout sur un support).
- Entraînement au permis : force et bruit des vibrations en poche (Android et iPhone), son du téléphone coupé puis remis, iPhone gardé devant écran éteint par le capteur de proximité (liste complète dans `entrainement.md`).

Quand l'auteur confirme un point, retire-le d'ici et de la fiche.
