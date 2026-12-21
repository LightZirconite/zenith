---
paths:
  - "pipeline/**"
  - "scripts/**"
  - ".github/workflows/**"
---

Tu touches aux données ou à la CI. Avant de modifier :

- Lis `docs/agents/donnees.md` (sources, fusion, Lufop, chaîne des données) et `docs/agents/architecture.md` (workflows, formats publiés).
- Un push sur `main` publie : jamais sans la demande de l'auteur. `data.yml`, `radars.yml` et `release.yml` ne tournent que depuis `main`.
- La base Lufop n'est jamais publiée en clair ; le quota (150 appels sur 24 h) ne doit jamais être dépassé.
- Un format publié change : les anciennes versions de l'appli doivent continuer à lire le fichier.
- Carrefours des tuiles (clé `junctions`, entraînement au permis) : lis aussi `docs/agents/entrainement.md`.
