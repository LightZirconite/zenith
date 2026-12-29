# Zenith

Alertes radars gratuites pour Android et iPhone, simples et sans compte. Zenith tourne en fond, derrière Waze ou Google Maps, et te prévient par la voix et par des bips, même écran éteint.

<p align="center">
  <img src="docs/screenshots/demo.png" width="30%" alt="Radar fixe à 760 m, 85 km/h pour une limite de 70">
  <img src="docs/screenshots/conduite.png" width="30%" alt="Écran de conduite avec la musique">
  <img src="docs/screenshots/pip.png" width="30%" alt="Petite fenêtre au-dessus de Waze">
</p>

<p align="center">
  <a href="https://github.com/LightZirconite/zenith/releases/latest/download/zenith.apk"><b>⬇ Android : télécharger l'APK</b></a>
  &nbsp;·&nbsp;
  <a href="docs/installer-iphone.md"><b>iPhone : installer avec BariStore</b></a>
</p>

## Installer

**Android** : télécharge [l'APK](https://github.com/LightZirconite/zenith/releases/latest/download/zenith.apk) et ouvre-le. Si le téléphone le bloque, suis [le guide Android](docs/installer-android.md).

**iPhone** (iOS 26 ou plus récent) : installe [BariStore](https://barismd.github.io/BariStore/#install), puis ajoute cette source dans **Options › Sources** et installe Zenith. Le détail est dans [le guide iPhone](docs/installer-iphone.md).

```
https://github.com/LightZirconite/zenith/releases/download/ios/sidestore.json
```

Avec **LiveContainer**, c'est pareil : ajoute l'adresse dans **Sources**, puis installe Zenith ([ce qui change](docs/installer-iphone.md#avec-livecontainer)).

Ensuite, Zenith te prévient lui-même de chaque mise à jour.

## Ce que fait Zenith

- **Ta vitesse et la limite** de la route, en grand.
- **Les radars de ta route seulement** : fixes, feux rouges, tronçons (avec ta moyenne en direct) et itinéraires de contrôle.
- **Une voix et des bips** qui s'accélèrent si tu vas trop vite ; la musique baisse le temps de l'alerte.
- **Une petite fenêtre** par-dessus Waze ou Maps.
- **Un démarrage automatique** quand tu roules, et un arrêt une fois garé.
- **Gratuit, sans pub ni compte** : tes trajets restent dans ton téléphone.

## En savoir plus

- [Toutes les fonctionnalités](docs/fonctionnalites.md), et pourquoi Zenith en plus de Waze
- [Les autorisations](docs/autorisations.md) : à quoi sert chacune
- [Ce qui change entre Android et iPhone](docs/android-iphone.md)
- [Contribuer](CONTRIBUTING.md) : toute amélioration est bienvenue, ici plutôt que dans une copie

## Licence

Zenith est sous licence [GPL-3.0](LICENSE) : libre et gratuit pour toujours. Tout le monde peut lire, modifier et partager le code, et contribuer. En échange, toute version modifiée qui est distribuée doit rester sous GPL-3.0, avec son code source ouvert : personne ne peut en tirer une application fermée.

Les données gardent leur propre licence : cartes et routes © OpenStreetMap (ODbL), tuiles OpenFreeMap, radars et mesures des voitures radar data.gouv.fr (Licence Ouverte, ministère de l'Intérieur), Lufop (base non redistribuée, chiffrée). Les chiffres d'Android viennent de la police [Inter](https://rsms.me/inter/) (SIL Open Font License, texte dans `docs/licences/inter-OFL.txt`). La voix a été enregistrée avec [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) (licence OpenRAIL-M).
