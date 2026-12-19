# Contribuer à Zenith

Merci de vouloir améliorer Zenith. Une règle avant tout : **une seule Zenith, améliorée par tout le monde.** Une modification gardée dans son coin ne sert à personne ; envoyée ici, elle arrive dans la vraie appli et chez tous les conducteurs.

## La vision (une PR qui s'en écarte sera refusée)

- **Simple** : un écran, une vitesse, une limite, la prochaine alerte.
- **Natif et local** : Kotlin sur Android, Swift sur iPhone, un cœur commun (`core/`). Pas de compte, aucune donnée de conduite envoyée.
- **Propre, légère et économe** : code net, pas de dépendance de trop ; elle ne vide pas la batterie et n'allume le GPS que pendant une conduite.
- **Pas de serveur** : seul GitHub Actions récupère les radars et les routes et les publie en fichiers.
- **Pas un Waze de plus** : pas d'itinéraire ni de navigation. Zenith tourne en plus de Waze ou Maps.
- **Beau et immersif** : style iOS, verre, ressorts, transitions soignées, un son doux sur chaque bouton.
- **Gratuit et ouvert pour toujours** : rien de payant, pas de pub, pas de suivi.
- **Android et iPhone ensemble** : toute modification est faite sur les deux applis.

Les règles sont dans [AGENTS.md](AGENTS.md), le détail par sujet (décisions prises, pièges) dans [docs/agents/](docs/agents/). Si tu travailles avec un agent (Claude ou autre), il les lira, en commençant par [docs/agents/contribuer.md](docs/agents/contribuer.md).

## Comment contribuer

1. **Un gros changement ?** Ouvre d'abord une issue pour en parler.
2. **Compte GitHub** : crée-en un gratuitement sur [github.com](https://github.com/signup).
3. **Fork** : bouton « Fork » en haut de [la page du dépôt](https://github.com/LightZirconite/zenith).
4. **Une branche par sujet** dans ton fork, tes commits (en français, `feat:`, `fix:`, `docs:`…), puis `git push`. Sans ligne de commande : GitHub Desktop, ou l'éditeur web de GitHub pour un petit changement.
5. **Pull request** : sur ton fork, « Contribute » → « Open pull request », vers `main`. Remplis la liste à cocher.
6. La CI teste, compile l'APK et l'IPA de ta PR. L'auteur relit, peut demander des changements, puis fusionne. C'est lui qui publie les versions.

## Licence

Zenith est sous [GPL-3.0](LICENSE). Tu peux l'utiliser, le modifier et le partager ; toute version distribuée doit rester sous GPL-3.0 avec son code source. En envoyant une PR, tu acceptes que ta contribution soit publiée sous cette licence. Les données gardent les leurs (OpenStreetMap ODbL, data.gouv.fr Licence Ouverte) ; la base Lufop et les clés de l'auteur ne sont jamais publiées.

## Projet ESP32 (à venir)

Un boîtier ESP32 pour la voiture est envisagé, dans ce dépôt, sur une branche `esp32`, avec le même système de PR. Pour commencer, ouvre une issue.
