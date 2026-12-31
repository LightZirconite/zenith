---
paths:
  - "app/**"
---

Tu touches à l'appli Android. Avant de modifier :

- Lis la fiche du sujet : `docs/agents/interface.md` (ce qui se voit), `docs/agents/conduite.md` (service, démarrage, autorisations, mises à jour) ou `docs/agents/son-musique.md` (son, musique).
- Animation, flou, masque, boucle ou carte : lis aussi `docs/agents/fluidite.md`.
- La même modification doit exister sur iPhone et le Web dans le même push (`ios/`, voir `docs/agents/ios.md`).
- La logique testable va dans `core/`, pas ici.
- Toute API plus récente qu'Android 8 est gardée par un test de version : l'auteur teste sur un autoradio Android 10.
- Entraînement au permis (`Practice*`, `Buzzer`) : lis `docs/agents/entrainement.md`.
