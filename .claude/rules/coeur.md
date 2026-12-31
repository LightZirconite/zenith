---
paths:
  - "core/**"
---

Tu touches au cœur commun. Avant de modifier :

- Lis `docs/agents/alertes.md`.
- `core/src/main` est du Kotlin pur, compilé aussi pour iOS et le Web : aucun `java.*`, `javax.*`, `String.format`, `synchronized`, `System.*`.
- Chaque règle a ses tests ; lance `./gradlew :core:test` puis les compilations iOS et Web du cœur (commandes dans `AGENTS.md`).
- Après un changement de la logique d'alerte, relance les bancs `:core:audit` et `:core:sweep` (usage dans la fiche).
- Ce que Swift doit voir passe par `core-ios/` (`Bridge.kt`).
- Entraînement au permis (`Practice.kt`, carrefours des tuiles) : lis aussi `docs/agents/entrainement.md`.
