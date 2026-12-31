# Fonctionnalités de Zenith

[← Documentation](README.md)

## Zenith et Waze

Waze est fait pour te guider ; Zenith est fait pour te prévenir. Les deux tournent ensemble : Waze devant, Zenith en fond.

- **Les radars d'abord** : Zenith rassemble chaque jour toutes les sources gratuites (liste officielle, carte de la Sécurité routière, OpenStreetMap en France et chez les voisins, Lufop, mesures publiées des voitures radar), les fusionne et retire les doublons. Pas besoin d'attendre qu'un autre conducteur signale un radar.
- **Seulement ta route** : un radar sur une route parallèle ou une sortie que tu ne prends pas ne sonne pas. Garé ou à la maison, rien ne sonne.
- **Des alertes faites pour ça** : voix courte, bips qui s'accélèrent si tu es trop vite, « Ralentis » quand il est temps de freiner, moyenne en direct sur les tronçons. Elle ne parle que quand c'est utile (vraiment trop vite, sur une limite sûre), et tu peux ne garder que les radars.
- **Libre et sans rien en échange** : code ouvert, aucune publicité, aucun compte, tes trajets restent dans ton téléphone. Zenith ne demande à Internet que la météo (avec une position arrondie à une dizaine de kilomètres) et les morceaux de carte et de routes de la région où tu roules.
- **Une app soignée** : décollage dans les étoiles, verre, transitions et sons pensés pour la route.

## Tout ce que fait Zenith

- Ta vitesse et la limitation de la route, en grand
- Radars fixes, feux rouges, tronçons et itinéraires de contrôle, uniquement sur ta route
- « Ignorer » pendant une alerte : tu es sûr de toi, ce radar se tait aussitôt et jusqu'à la fin du trajet ; les autres continuent de t'avertir
- Radars autonomes possibles : les endroits où il en est parfois posé un, annoncés comme possibles
- Voitures radar privées : personne ne sait où elles roulent aujourd'hui, mais Zenith te prévient sur les routes et aux heures où elles ont vraiment roulé souvent (mesures publiées par l'État ; il n'en publie presque aucune en Île-de-France, Auvergne-Rhône-Alpes, Provence-Alpes-Côte d'Azur, Occitanie et Corse)
- Alertes vocales en français avec la voix d’Hugo, la même sur tous les téléphones et sans Internet, et bips qui se rapprochent en douceur si tu roules trop vite ; la musique ou la vidéo baisse, se met en pause le temps de l'alerte, puis remonte en douceur (ou baisse seulement, au choix)
- Même avec la voix, un texte explique chaque bip pendant 4 secondes si l’écran ne dit pas déjà pourquoi. Sur un itinéraire de contrôle, « Zone radar » indique la distance restante.
- En portrait, touche le bouton rond de pause à droite de la barre du bas. En paysage, touche « Suspendre » au-dessus d’« Arrêter ». La pause coupe les alertes, le GPS et les démarrages automatiques. Rouvre Zenith et touche « Reprendre » pour continuer le trajet. Le temps et la distance de la pause ne comptent pas.
- Un son qui se règle seul : plus doux en ville, plus fort sur autoroute ; en Bluetooth, l'alerte sort de la voiture si ton téléphone y joue la musique, sinon du haut-parleur du téléphone (Android), pour ne jamais être perdue quand tu écoutes la radio
- Si ta vitesse oscille autour du seuil d’alerte, Zenith évite de répéter « Limite 80 ». Il tient compte de la prochaine limitation quand elle est connue sur ta route. La limite affichée reste celle qui s’applique maintenant.
- Les bips de danger s’arrêtent dès que tu repasses sous le seuil d’alerte. Si ta vitesse remonte juste après, Zenith attend de 1,5 à 3 secondes avant de les relancer selon ton accélération et le temps qui te sépare du radar. Un radar tout proche garde la priorité.
- Deux notes descendantes indiquent que tu as dépassé le point annoncé, même à la bonne vitesse. Zenith garde une marge de 20 à 40 m selon la précision du GPS. Tu peux les couper dans « Résultat au passage ».
- Moyenne en direct sur les radars tronçons
- Dangers de la route sur ta route : passages à niveau, virages dangereux et enfants signalés dans OpenStreetMap
- Tu choisis ce qui est annoncé : les radars toujours, le reste à la carte (excès de vitesse, bips de danger, résultat au passage, itinéraires de contrôle, dangers de la route, radars autonomes possibles, voitures radar) ; « trop vite » à partir de la vitesse où un radar flashe, marge déduite (ou dès 3 km/h si tu préfères)
- Petite carte pour te situer ; si tu l'actives, un décollage dans les étoiles vers la Terre le temps de trouver le GPS
- Ta vitesse toujours affichée autour de la caméra, avec le prochain radar ou la limite : dans Zenith et, sur iPhone, dans la Dynamic Island quand tu passes sur une autre appli
- Petite fenêtre large par-dessus Waze ou Maps, claire ou sombre comme l'appli ; sur iPhone aussi l'Activité en direct (écran verrouillé, Dynamic Island), ou le radar en notification là où elle n'existe pas ([LiveContainer](livecontainer.md))
- Musique à l'écran (Android : Spotify, YouTube, Deezer… ; iPhone : Spotify et Apple Music), avec le Canvas Spotify en grand derrière la carte (« Musique en avant » : la carte reprend tout dès qu'un radar arrive) ; glisse pour changer de titre, touche pour ouvrir le lecteur, « Lance ta musique » quand rien ne joue
- Démarre seul quand tu roules, même en passager ou dans un bouchon (et dès que ta voiture se connecte : directement sur Android, par Raccourcis sur iPhone ; ou dès que l'autoradio s'allume), s'arrête seul une fois garé
- Mode pluie automatique, et la météo à l'écran (pluie, neige, orage, brouillard) dès l'ouverture, avec une goutte sur le panneau quand la pluie baisse la limite
- Thème clair ou sombre, ou automatique comme le téléphone ; à l'écran en toute taille (téléphone debout ou couché, tablette, autoradio), en paysage façon CarPlay : un dock à gauche (heure, Waze, Maps, musique, Suspendre, Arrêter), la vitesse qui grandit avec l'allure comme en portrait, la carte fondue dans la musique à côté, et une page Musique qui s'ouvre depuis la pochette
- Un écran qui suit le moment : à l'arrêt la musique a la place, sur la route la vitesse grandit, près d'un radar la carte et l'alerte prennent tout
- Sur un vieil appareil, Zenith peut simplifier la carte, figer la météo et remplacer la vidéo par une image. Il allège aussi les décors si le téléphone chauffe ou économise sa batterie. Tu peux partager le relevé de fluidité en cas de saccades.
- Dans **Réglages → Écran → Fluidité**, laisse **Automatique** ou choisis **Essentiel**. Si la carte simple saccade, le mode automatique ralentit son dessin par étapes, même sur autoradio branché. Essentiel limite la carte à 10 images par seconde et affiche moins de petites rues. La vitesse, la limite, le GPS et les alertes gardent leur rythme.
- Sans réseau, la carte continue : Zenith dessine lui-même les routes autour de toi à partir de celles gardées dans le téléphone
- L'écran se repose : sur batterie, quand aucun radar n'est proche, la carte s'assombrit et la vitesse et la limite restent bien visibles ; tout se rallume avant une alerte, ou quand tu touches l'écran (réglage « Écran au repos »)
- Réglages rangés comme ceux de l'iPhone : un menu, une page courte par sujet (côte à côte sur tablette ou téléphone couché)
- Entraînement au permis (Réglages, Application) : pour les leçons de conduite, la carte seule, tout le son coupé, et le téléphone vibre doucement dans ta poche avant chaque carrefour, stop, feu, rond-point, danger ou radar (deux vibrations pour une priorité à droite, trois si tu roules trop vite, aux limites d'un élève conducteur) ; Zenith ne dit jamais qui a la priorité. Un bouton fait essayer chaque vibration et sa force
- Mises à jour automatiques ; si Zenith démarre toujours seul, il te rappelle à la voix qu'une mise à jour attend, puis par une notification à l'arrivée. Après 2 semaines de retard elle devient obligatoire à l'ouverture, sans jamais couper les alertes sur la route. Et la liste de tout ce qui a changé depuis la version que tu avais
