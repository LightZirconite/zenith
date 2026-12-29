# Zenith

Alertes radars gratuites pour Android et iPhone, par la voix et par des bips, même écran éteint ou derrière Waze.

## Installer

**Android** : [⬇ télécharge l'APK](https://github.com/LightZirconite/zenith/releases/latest/download/zenith.apk) et ouvre-le. Bloqué ? [Guide Android](docs/installer-android.md).

**iPhone** (iOS 26 ou plus récent), avec [BariStore](https://barismd.github.io/BariStore/) : dans l'app a-Shell, tape

```
curl -fsSL https://barismd.github.io/BariStore/install.sh | sh
baristore
```

puis ajoute cette source dans **Options › Sources** et installe Zenith :

```
https://github.com/LightZirconite/zenith/releases/download/ios/sidestore.json
```

Première fois ? [Guide BariStore](docs/baristore.md). Tu utilises LiveContainer ? [Guide LiveContainer](docs/livecontainer.md).

## Ce que fait Zenith

- Ta vitesse et la limite, en grand
- Les radars de ta route seulement : fixes, feux rouges, tronçons, itinéraires de contrôle
- Une petite fenêtre par-dessus Waze ou Maps
- Ta musique à l'écran : Spotify, Apple Music, et tous les lecteurs sur Android
- Démarre seul quand tu roules, s'arrête une fois garé
- Sans pub, sans compte : tes trajets restent dans ton téléphone

<p align="center">
  <img src="docs/screenshots/demo.png" width="30%" alt="Radar fixe à 760 m, 85 km/h pour une limite de 70">
  <img src="docs/screenshots/conduite.png" width="30%" alt="Écran de conduite avec la musique">
  <img src="docs/screenshots/pip.png" width="30%" alt="Petite fenêtre au-dessus de Waze">
</p>

**[📖 Toute la documentation](docs/README.md)** · [Contribuer](CONTRIBUTING.md) · [Licence GPL-3.0](LICENSE)
