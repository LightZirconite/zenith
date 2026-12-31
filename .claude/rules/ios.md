---
paths:
  - "ios/**"
  - "core-ios/**"
---

Tu touches à l'appli iPhone. Avant de modifier :

- Lis `docs/agents/ios.md`, puis la fiche du sujet (`interface.md`, `conduite.md` ou `son-musique.md`).
- Animation, flou, masque, boucle ou carte : lis aussi `docs/agents/fluidite.md`.
- Chaque fichier Swift est le portage d'un fichier Android : mêmes noms, minutages, couleurs et sons. La même modification doit exister sur Android et le Web dans le même push (`app/`).
- Les règles (alertes, écran, textes dits, démo) viennent du cœur Kotlin par `Bridge` : ne les réécris pas en Swift.
- Le Swift ne se compile que sur la CI (`ios.yml`) : dis-le dans ton compte rendu.
- Entraînement au permis (`Practice*`, `Buzzer`) : lis `docs/agents/entrainement.md`.
