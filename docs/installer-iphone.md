# Installer Zenith sur iPhone

[← Retour au README](../README.md)

Zenith s'installe avec [BariStore](https://barismd.github.io/BariStore/), un magasin d'applis gratuit qui utilise ton identifiant Apple. Il faut iOS 26 ou plus récent.

## Installation

1. Installe BariStore en suivant [son guide](https://barismd.github.io/BariStore/#install), sur l'iPhone. Avec iOS 27, aucun ordinateur ; avec iOS 26, il en faut un une seule fois, pour [le fichier d'appairage](https://barismd.github.io/BariStore/#pairing-file).
2. Dans BariStore, va dans **Options › Sources** et ajoute cette adresse :

   ```
   https://github.com/LightZirconite/zenith/releases/download/ios/sidestore.json
   ```

3. Ouvre **Zenith** et installe-le. Garde ses extensions : elles donnent l'Activité en direct (écran verrouillé et Dynamic Island).
4. Au premier lancement, accepte [les autorisations](autorisations.md#iphone) une par une.

Le fichier s'appelle `sidestore.json` pour que les versions déjà installées continuent de trouver leurs mises à jour. BariStore le lit très bien.

## Avec LiveContainer

[LiveContainer](https://github.com/LiveContainer/LiveContainer) fait tourner des applis sans les installer : Zenith n'y prend aucune des 3 places de ton identifiant Apple.

1. Dans LiveContainer, ouvre **Sources** et ajoute la même adresse que plus haut.
2. Ouvre la source et installe **Zenith**.
3. Dans les réglages de Zenith propres à LiveContainer (appui long sur l'appli), active **Fix Local Notifications**.
4. Dans Réglages iOS → **Confidentialité et sécurité** → **Service de localisation** → **LiveContainer**, choisis **Toujours** et active **Position exacte**. Sans elle, Zenith ne peut ni suivre ta route ni placer les radars.

Pour mettre à jour, ferme Zenith et installe la nouvelle version depuis la même source.

Installé directement, Zenith marche mieux. Dans LiveContainer, il n'y a ni Activité en direct, ni automatisation Raccourcis, et il ne faut pas compter sur le démarrage seul : ouvre Zenith avant de partir.

## Mises à jour

Zenith cherche seul les nouvelles versions et ouvre une fenêtre « Mise à jour prête ». Touche **Installer maintenant** : BariStore s'ouvre sur Zenith, et tu confirmes. Le VPN local de BariStore (Clash Mi) doit être connecté. « Plus tard » fait revenir la fenêtre après 4 heures, puis 1 heure, puis 10 minutes.

Tu peux aussi ouvrir BariStore toi-même : la mise à jour y est proposée.

## Tous les 7 jours : renouveler la signature

Avec un identifiant Apple gratuit, une appli s'arrête au bout de 7 jours si elle n'est pas renouvelée. **Refresh all**, dans BariStore, la renouvelle en quelques secondes, sans rien effacer. Pour ne plus y penser, fais-le faire chaque jour par [une automatisation Raccourcis](https://github.com/barismd/BariStore/blob/main/docs/shortcut.md#refresh-by-itself).

Apple limite aussi un identifiant gratuit à 3 applis à la fois (BariStore ne compte pas) et 10 App ID par 7 jours. Zenith prend une place et, avec les réglages de base de BariStore, un seul App ID ; une mise à jour n'en prend pas de nouveau.

## Tu avais Zenith avec SideStore

Installe BariStore, ajoute la source, puis installe Zenith avec **le même identifiant Apple**, sans supprimer l'ancien. S'il y a ensuite deux Zenith, supprime l'ancien (ses réglages et ses trajets partent avec lui).

À partir de la version qui passe à BariStore, le bouton « Installer maintenant » de Zenith n'ouvre plus SideStore.

## Spotify

iOS ne laisse pas Zenith voir ce que joue Spotify. Il faut connecter ton compte dans les réglages de Zenith (**Se connecter à Spotify**). Une seule app Spotify sert à tout le monde, celle de l'auteur, dont l'identifiant est mis par la CI dans chaque version : personne d'autre n'a rien à créer. Mais Spotify limite une app en mode développement à 5 comptes, que l'auteur ajoute à la main (l'ouverture à tous est réservée aux entreprises). Pour l'auteur du dépôt : crée une app sur [developer.spotify.com](https://developer.spotify.com/dashboard) (coche « Web API », adresse de retour `zenith://spotify-callback`, puis Settings → User Management : ton nom et ton e-mail Spotify, 5 comptes au plus ; Spotify exige que le propriétaire de l'app ait Premium), puis mets son *Client ID* dans la variable `SPOTIFY_CLIENT_ID` du dépôt (Settings → Secrets and variables → Actions → Variables). La version suivante le contient.

## Démarrer à la connexion de la voiture

iOS ne prévient pas les apps quand la voiture se connecte, mais l'app Raccourcis le fait. Une fois par voiture : Raccourcis → **Automatisation** → **+** → **CarPlay** (ou **Bluetooth** → ta voiture) → **Est connecté** → action Zenith **Voiture connectée** → **Exécuter immédiatement**. Puis la même chose avec **Est déconnecté** → **Voiture déconnectée** (la conduite s'arrête si c'est la voiture qui l'a démarrée). Siri comprend aussi « Démarre Zenith » et « Arrête Zenith ».
