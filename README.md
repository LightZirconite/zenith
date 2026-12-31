# Zenith

Alertes radars gratuites pour Android et iPhone, par la voix et par des bips, même écran éteint ou derrière Waze.

## Installer

**[Ouvrir Zenith dans le navigateur](https://lightzirconite.github.io/zenith/)** · [Ajouter un raccourci sur iPhone ou Android](docs/web.md). Garde la page visible pour les alertes.

**Android** : [⬇ télécharge l'APK](https://github.com/LightZirconite/zenith/releases/latest/download/zenith.apk) et ouvre-le. Bloqué ? [Guide Android](docs/installer-android.md).

**iPhone** (iOS 26 ou plus récent), avec [BariStore](https://barismd.github.io/BariStore/) : dans l'app a-Shell, tape

```
curl -fsSL https://barismd.github.io/BariStore/install.sh | sh
baristore
```

puis ajoute cette source dans **Options › Sources** et installe Zenith :

```
https://github.com/LightZirconite/zenith/releases/download/ios/baristore.json
```

Première fois ? [Guide BariStore](docs/baristore.md). Tu utilises LiveContainer ? [Guide LiveContainer](docs/livecontainer.md).

## Ce que fait Zenith

- Ta vitesse et la limite, en grand
- Les radars de ta route seulement : fixes, feux rouges, tronçons, itinéraires de contrôle
- Une petite fenêtre par-dessus Waze ou Maps
- Ta musique à l'écran : Spotify, Apple Music, et tous les lecteurs sur Android
- Démarre seul quand tu roules, s'arrête une fois garé
- Sans pub, sans compte : tes trajets restent dans ton téléphone

## La démo en images

<p align="center">
  <img src="docs/screenshots/demo.png" width="40%" alt="Alerte de radar fixe à 590 m en mode sombre, à 88 km/h pour une limite de 70">
  <img src="docs/screenshots/conduite.png" width="40%" alt="Conduite en mode clair sur la D 107, avec une zone radar et la prochaine limitation à 50 km/h">
  <br>
  <img src="docs/screenshots/paysage.png" width="47%" alt="En paysage, vitesse moyenne de 67 km/h sur un tronçon limité à 70">
  <img src="docs/screenshots/pip.png" width="33%" alt="Petite fenêtre avec la vitesse, la limite et le radar à 150 m">
  <br>
  <em>Trajet simulé dans la version Web de Zenith.</em>
</p>

**[📖 Toute la documentation](docs/README.md)** · [Contribuer](CONTRIBUTING.md) · [Licence GPL-3.0](LICENSE)
