# Zenith sur iPhone avec BariStore

[← Documentation](README.md)

[BariStore](https://barismd.github.io/BariStore/) est un magasin d'applis gratuit qui tourne sur l'iPhone et installe Zenith avec ton identifiant Apple. C'est l'installation conseillée : toutes les fonctions de Zenith y sont. Il faut iOS 26 ou plus récent.

## Installer

1. Installe **a-Shell** et **Clash Mi** depuis l'App Store. BariStore tourne dans le premier ; le second fournit le VPN local dont il a besoin.
2. Dans a-Shell, tape :

   ```
   curl -fsSL https://barismd.github.io/BariStore/install.sh | sh
   baristore
   ```

3. Suis [son guide](https://barismd.github.io/BariStore/#install) jusqu'à la connexion de ton identifiant Apple. Avec iOS 27, aucun ordinateur ; avec iOS 26, il en faut un une seule fois, pour [le fichier d'appairage](https://barismd.github.io/BariStore/#pairing-file).
4. Dans **Options › Sources**, ajoute :

   ```
   https://github.com/LightZirconite/zenith/releases/download/ios/baristore.json
   ```

5. Ouvre **Zenith** et installe-le. **Garde ses extensions** : elles donnent l'activité en direct (écran verrouillé et Dynamic Island).
6. Au premier lancement, accepte [les autorisations](autorisations.md#iphone-avec-baristore) une par une.

## Mises à jour

Zenith cherche seul les nouvelles versions et ouvre une fenêtre « Mise à jour prête ». Touche **Installer maintenant** : BariStore s'ouvre sur Zenith, et tu confirmes. Clash Mi doit être connecté. « Plus tard » fait revenir la fenêtre après 4 heures, puis 1 heure, puis 10 minutes.

Tu peux aussi ouvrir BariStore toi-même : la mise à jour y est proposée.

## Tous les 7 jours : renouveler la signature

Avec un identifiant Apple gratuit, une appli s'arrête au bout de 7 jours si elle n'est pas renouvelée. **Refresh all**, dans BariStore, la renouvelle sans rien effacer. Pour ne plus y penser, fais-le faire chaque jour par [une automatisation Raccourcis](https://github.com/barismd/BariStore/blob/main/docs/shortcut.md#refresh-by-itself).

Apple limite aussi un identifiant gratuit à 3 applis à la fois (BariStore ne compte pas) et 10 App ID par 7 jours. Zenith prend une place et, avec les réglages de base de BariStore, un seul App ID ; une mise à jour n'en prend pas de nouveau.

## Démarrer à la connexion de la voiture

Zenith démarre déjà seul quand tu roules. Pour qu'il parte dès que la voiture se connecte, avant même de rouler, à faire une fois par voiture (la marche à suivre est aussi dans Zenith : Réglages › En voiture › Démarrer avec ta voiture) :

1. Raccourcis → **Automatisation** → **+** → **CarPlay** (ou **Bluetooth** → ta voiture) → **Est connecté** → **Exécuter immédiatement**.
2. Action Zenith **Démarrer la conduite**.

Elle démarre à chaque fois, même si le démarrage automatique est désactivé. Rien à faire pour l'arrêt : garé, Zenith s'arrête tout seul (si tu veux qu'il s'arrête dès que tu coupes le contact, fais la même chose avec **Est déconnecté** → **Arrêter la conduite**). Une ancienne automatisation « Voiture connectée » marche toujours.

Siri comprend aussi « Démarre Zenith » et « Arrête Zenith ».

## Spotify et Apple Music

- **Spotify** : iOS ne laisse pas Zenith voir ce qu'il joue. Touche **Se connecter à Spotify** (Réglages › Musique). Les commandes demandent Premium. Spotify limite Zenith à 5 comptes, que l'auteur ajoute à la main.
- **Apple Music** : accepte « Médias et Apple Music », sans compte à connecter.

## Quelque chose manque ?

- **Pas d'activité en direct** : les extensions ont été retirées à l'installation. Réinstalle Zenith par-dessus en les gardant. En attendant, le radar annoncé s'affiche en notification.
- **« Installer maintenant » n'ouvre rien** : ouvre a-Shell et tape `baristore`, la mise à jour t'y attend.
