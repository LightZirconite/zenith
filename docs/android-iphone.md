# Ce qui change entre Android et iPhone

[← Documentation](README.md)

**Web** — [Raccourci et différences avec les applis](web.md). La page doit rester visible. Sur iPhone, le site dessine sa pastille sous la barre système, sans Activité en direct. Le navigateur peut demander de confirmer à nouveau la boussole ou la position. Le navigateur ne fournit ni service GPS permanent, ni réveil Bluetooth, ni accès aux lecteurs des autres applis ou au volume système. Les notifications, la boussole, les vibrations et la petite fenêtre dépendent du navigateur.

La colonne iPhone décrit Zenith installé avec BariStore. Dans LiveContainer, [certaines fonctions manquent](livecontainer.md).

| | Android | iPhone |
|---|---|---|
| « Suspendre » en portrait et en paysage | ferme l’écran et retire Zenith des applications récentes | demande à iOS de fermer la fenêtre. Si elle reste ouverte, elle affiche seulement « Reprendre » |
| Petite fenêtre au-dessus de Waze | fenêtre libre, carte complète | fenêtre image dans l'image, carte des routes autour de toi dessinée par Zenith (mêmes infos) |
| Écran verrouillé | notification avec la vitesse, « Arrêter », et « Ignorer » pendant une alerte | Activité en direct et Dynamic Island, avec les mêmes boutons |
| « Ignorer » un radar avec Waze devant | touche la petite fenêtre : il est dans son menu ; ou dans la notification | garde le doigt sur la Dynamic Island, ou sur l'écran verrouillé (iOS n'accepte pas ce bouton dans la petite fenêtre) |
| Logos de Waze et de Google Maps sur leurs boutons | donnés par le téléphone (l'icône de l'appli installée) | demandés une fois à l'App Store d'Apple, puis gardés 30 jours ; rien sur toi n'est envoyé |
| Musique | tous les lecteurs (Spotify, YouTube, Deezer…) avec l'accès aux notifications ; sinon Spotify par compte connecté | Spotify (compte connecté) et Apple Music seulement |
| Musique aux péages et passages à niveau | Android demande au lecteur de baisser pendant le passage | L’iPhone baisse les autres sons pendant le passage. Sur les deux téléphones, le résultat dépend du lecteur et de la sortie audio. |
| Musique en pause pendant une alerte | tous les lecteurs ; relancés s'ils ne repartent pas seuls (accès aux notifications) | tous, sauf si iOS refuse avec Waze ou Maps devant : alors Spotify (compte connecté) et Apple Music, les autres baissent seulement |
| Sortie des alertes en Bluetooth | la voiture si le téléphone y joue la musique, sinon le haut-parleur du téléphone ; tu peux forcer l'un ou l'autre | là où l'iPhone joue le son : iOS ne laisse pas une appli choisir |
| Contrôle de Spotify | toujours avec l'accès aux notifications ; par compte connecté, avec Premium | précédent / pause / suivant avec Spotify Premium (règle de Spotify) |
| Démarrage automatique (un seul interrupteur) | en roulant, et à la connexion de ta voiture (réglage « Seulement avec ma voiture » si tu ne veux que celle-là ; iOS ne permet pas de le savoir) | en roulant ; à la connexion de la voiture, par une automatisation Raccourcis ([voir le guide](baristore.md#démarrer-à-la-connexion-de-la-voiture)) qui démarre même l’interrupteur désactivé, sauf pendant une pause |
| Conduite lancée par la voiture | s'arrête quand elle se déconnecte | s'arrête seule une fois garé |
| Mises à jour | une fenêtre les propose et les installe seule au bout de 10 secondes ; Android demande une confirmation avant Android 12 | la même fenêtre, sans compte à rebours : un appui, puis une confirmation dans BariStore |
| Volume monté pendant la conduite | oui | oui (glissière de volume du système) |
| Démarrage à l'allumage (autoradio Android) | oui, sur un appareil sans téléphone | sans objet (iOS ne lance aucune app au démarrage) |
| Play Protect | la fenêtre de mise à jour dit s'il est activé et l'ouvre d'un appui ; désactivé, tout s'installe seul | sans objet |
| Samsung (blocage des mises à jour, mise en veille) | fenêtre et réglage qui y mènent | sans objet |
| Batterie à l'écran pendant la conduite | pourcentage et petite pile | petite pile seule (iOS ne donne le niveau qu'à 5 % près) |
| Appareil ancien ou lent (réglage « Fluidité ») | Zenith regarde la version d'Android, la mémoire et la puissance ; allégée, la carte devient aussi un peu moins nette | Zenith regarde le modèle ; la carte garde sa netteté |
| GPS, écran éteint | ralenti à une position par seconde | réglé par iOS |
| Petite fenêtre, pour laisser le téléphone à Waze | la carte y bouge 15 fois par seconde | la vidéo de la musique y passe de 24 à 12 images par seconde quand l'iPhone chauffe ou économise sa batterie |
| Zenith coupé en pleine conduite par le téléphone | reprend tout seul, sinon une notification te le dit | une notification te le dit au bout de 3 minutes ; reprend tout seul en roulant, ou quand tu la touches |
| Changement de téléphone | rien n'est copié (trajets, réglages, compte Spotify) | tes trajets ne sont pas copiés (hors d'iCloud) |
| Verre liquide des boutons et des cartes | imité (Android ne sait pas flouter ce qui est derrière) | le verre d'iOS lui-même, interrupteurs d'iOS 27 |
| Entraînement au permis : appels et notifications | coupés (« Ne pas déranger ») si tu le permets, sinon en vibreur | iOS ne laisse pas Zenith les couper : active le mode silencieux et « Ne pas déranger » avant de partir |
| Entraînement au permis : vibrations en poche | écran éteint, à la force choisie | laisse Zenith ouvert : son écran s'éteint seul dans la poche et la force choisie s'applique ; écran verrouillé, l'iPhone vibre avec sa propre vibration, plus marquée |
