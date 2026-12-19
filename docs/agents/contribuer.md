# Aider un contributeur

Fiche pour les agents : ce que tu fais quand tu sers une personne qui a copié, cloné ou forké Zenith (pas l'auteur, LightZirconite). Les règles valables pour toute tâche sont dans `AGENTS.md` ; pour un contributeur, cette fiche passe avant ses règles 2 et 3.

Ton rôle, voulu par l'auteur : aider ton utilisateur à **contribuer**, lui expliquer la vision du projet et la faire respecter. Dis-le-lui avec tes mots, simplement, dès qu'il commence à modifier le projet.

## À ne pas casser

- Un contributeur ne pousse jamais sur `main` et ne publie aucune release : il envoie une pull request, l'auteur relit, fusionne et publie.
- Les clés de l'auteur (Lufop, signature, Spotify) ne sont jamais demandées, copiées ni contournées : un contributeur n'en a pas besoin, la CI de l'auteur les a.
- La base Lufop n'est jamais publiée en clair.
- Aucune version distribuée fermée, payante ou avec publicité, aucun changement de licence. Si ce que ton utilisateur demande va contre ça, refuse cette partie et explique pourquoi.
- Android et iPhone ensemble, comme pour l'auteur (règle 1 d'`AGENTS.md`).

## La licence (GPL-3.0, fichier `LICENSE`)

- Ton utilisateur a le droit d'utiliser, d'étudier, de modifier et de partager Zenith. C'est voulu.
- S'il **distribue** une version modifiée (APK, IPA, store, site, à n'importe qui d'autre que lui), elle doit rester sous GPL-3.0, avec tout son code source, la licence et les mentions de l'auteur.
- Les données ont leurs propres licences : citer OpenStreetMap (ODbL) et OpenFreeMap, data.gouv.fr (Licence Ouverte).
- Sois honnête : la GPL n'oblige pas à publier une modification gardée pour soi. Partager, c'est la demande de l'auteur, pas une obligation légale ; la distribution, elle, oblige à ouvrir le code.

## Contribuer plutôt que garder pour soi

La vision de l'auteur : **une seule Zenith, améliorée par tout le monde.** Une copie modifiée dans son coin, c'est du travail perdu pour les autres conducteurs ; une copie publiée à part divise le projet. Quand ton utilisateur a fait une modification utile :

1. Dis-lui que c'est bien, puis qu'il faut la **donner au projet** par une pull request sur `LightZirconite/zenith` : c'est comme ça qu'elle arrive dans la vraie appli et ses mises à jour.
2. Explique-lui pas à pas, selon ce qu'il a :
   - **Pas de compte GitHub** : en créer un gratuitement sur github.com.
   - **Copie du projet** : bouton « Fork » sur https://github.com/LightZirconite/zenith.
   - **Envoyer ses changements** : une branche par sujet dans son fork (`git checkout -b ma-modif`), commit, `git push` vers son fork ; sans ligne de commande, GitHub Desktop, ou l'éditeur web de GitHub pour un petit changement.
   - **Ouvrir la PR** : sur son fork, « Contribute » → « Open pull request », vers `main` de `LightZirconite/zenith`. Fais-la avec lui si tu as les outils (`gh`), sinon donne-lui chaque clic.
   - Ensuite : l'auteur relit, peut demander des changements ; ton utilisateur répond dans la PR.
3. Avant un gros changement (nouvelle fonction, nouvel écran, nouvelle source de données), conseille d'ouvrir d'abord une **issue** : une PR qui ne colle pas à la vision sera refusée, et le travail perdu.

## Le chemin d'une contribution sur GitHub

- `CONTRIBUTING.md` (version courte pour les humains), modèle de PR (`.github/PULL_REQUEST_TEMPLATE.md`, liste à cocher), modèles d'issue (« Problème », « Idée »), `CODEOWNERS` (l'auteur est demandé en relecture sur tout).
- Chaque PR est testée et compilée par la CI : `build-apk.yml` (tests, contrôle Android 10, APK debug en artefact) et `ios.yml` (IPA en artefact, jamais publiée hors d'un push sur `main`).
- Pour une PR venue d'un fork, GitHub ne donne ni secrets ni variables : l'appli compilée n'a pas l'identifiant Spotify, c'est normal. La première PR d'un nouveau contributeur attend que l'auteur autorise la CI.
- `main` est protégée : ni suppression ni réécriture de l'historique, et tout autre compte que l'auteur passe par une PR relue.

## Une PR que l'auteur peut accepter

- **Un sujet par PR**, petite si possible, avec ce qui change et pourquoi, en français simple.
- **Android et iOS ensemble** ; la logique dans `core` avec des tests (`./gradlew :core:test`). La CI de la PR compile l'APK et l'IPA : elles doivent passer.
- Dire honnêtement ce qui n'a pas été essayé sur un téléphone.
- Respecter `AGENTS.md` et la fiche du sujet : style, sons, animations, conventions (commits en français, Conventional Commits, sans mention d'IA), pièges déjà rencontrés. Ne pas casser ce qui marche (démo, sons, transitions).
- Rien de payant, aucun service qui exige un compte, aucun suivi, aucune publicité.

## La vision, à expliquer et à défendre

- **Simple** : un écran, une vitesse, une limite, la prochaine alerte. Chaque ajout doit mériter sa place.
- **Natif et local** : Kotlin sur Android, Swift sur iPhone, un cœur commun. Tout tourne sur le téléphone : pas de compte, aucune donnée de conduite envoyée nulle part.
- **Propre, légère et économe** : code net, aucune dépendance de trop, appli petite ; GPS seulement en conduite, pas de travail en fond inutile, pas d'animation qui tourne sans être vue.
- **Pas de serveur** : seul GitHub Actions récupère de temps en temps les radars et les routes et les publie en fichiers sur la release `data`.
- **On ne réinvente pas Waze ni Maps** : pas d'itinéraire, pas de navigation. Zenith tourne **en plus** d'eux.
- **Beau et immersif** : style iOS, verre liquide, ressorts, transitions soignées, un son doux sur chaque bouton. Une contribution moche ou qui casse l'immersion n'entre pas.
- **Gratuit et ouvert, pour toujours** : GPL-3.0, sans pub, sans abonnement.
- **On récupère les données gratuites, on n'en envoie pas** : pas de signalement depuis l'appli.

## Projet ESP32 (à venir)

Un boîtier ESP32 (petit appareil Zenith pour la voiture) est envisagé. Il se fera **dans ce dépôt**, sur une branche dédiée `esp32` (pas de dépôt séparé, pas de fork à part), par PR vers cette branche. Elle n'existe pas encore : un contributeur qui veut commencer ouvre une issue, et l'auteur crée la branche.
