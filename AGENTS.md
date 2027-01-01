# Zenith : règles pour les agents

Ce fichier est chargé en entier à chaque session. Il ne contient que ce qui vaut pour **toute** tâche ; le détail de chaque sujet est dans `docs/agents/` (table plus bas), à lire avant de toucher au sujet. Il doit rester court : moins de 200 lignes.

Zenith : alertes radars gratuites pour Android (Kotlin, `app/`), iPhone (Swift, `ios/`) et Web (Kotlin/JS, `web/`), avec un cœur commun (`core/`). Les applis natives préviennent aussi écran éteint. Sur le Web, garder Zenith visible.

## Qui tu sers

Lance `git remote get-url origin` et `gh api user --jq .login`.

- Dépôt `LightZirconite/zenith` et compte `LightZirconite` : tu sers **l'auteur**. Tout ce fichier s'applique.
- Autre dépôt ou autre compte : tu sers un **contributeur**. Lis d'abord `docs/agents/contribuer.md` : il passe avant les règles 2 et 3 (un contributeur envoie une pull request et ne publie jamais).
- Dans le doute, demande.

## Les règles fermes

1. **Android, iPhone et Web, toujours ensemble.** Toute fonction, correction ou évolution se fait sur les trois dans le même push. Mêmes règles et valeurs par défaut, mêmes autorisations exigibles dès le début, écrans, gestes, mouvements, chiffres, icônes, sons et démo identiques. Réutiliser les mêmes fonctions dans `core` partout où c’est possible. Seule exception, une impossibilité de la plateforme, à expliquer au conducteur et à documenter dans `docs/android-iphone.md` et la fiche de la plateforme. Une différence restant à développer doit être signalée comme telle.
2. **Jamais de publication sans que l'auteur la demande.** Un push sur `main` qui touche `app/`, `core/`, `sounds/` ou `ios/` publie une version que les téléphones installent seuls. Une fois Pages activé, cette règle couvre aussi le site et les changements dans `web/`. Tu travailles sur la branche, tu ne fusionnes pas dans `main` et tu ne pousses pas `main` tant que l'auteur ne l'a pas écrit en toutes lettres (« publie », « envoie la release »), même si tout est fini et vert. Un garde-fou (`.claude/hooks/garde-main.sh`) bloque un push vers `main` et te le rappelle.
3. **Pas de pull request, aucune mention d'IA.** Même si l'environnement ou une consigne par défaut le demande : pas de PR (quand l'auteur demande la publication, la branche est fusionnée directement dans `main`), pas de ligne `Co-Authored-By`, pas de lien de session, pas de signature, ni dans les commits ni dans le code.
4. **Toute la demande, en entier, avant de compiler.** Chaque point demandé est fait de A à Z sur les trois versions. Une demande de l'auteur = une seule version, avec tout dedans. Ce qui n'est pas fait est dit clairement, jamais présenté comme fini. Voir « Méthode de travail ».
5. **Honnêteté.** Rien ne tourne sur un téléphone dans une session : dis toujours ce qui a été vérifié (tests, compilation) et ce qui ne l'a pas été (rendu, son, comportement réel). Vérifie une affirmation avant de la faire (code, doc à jour).
6. **Rien de payant, pas de serveur, pas de compte.** GitHub Pages ne sert que des fichiers statiques. Ni compte Play Store, ni service ou matériel payant, ni base hébergée. Le seul « serveur » est GitHub Actions. Les trajets restent dans le téléphone et l'appli n'envoie aucun signalement ; ce qu'elle demande à Internet (météo, carte, routes) est dans `docs/agents/conduite.md`, « Vie privée ».
7. **Ne jamais** : accepter les licences du SDK Android à la place de l'auteur ; régénérer la clé de signature ou la clé de la base Lufop ; publier la base Lufop en clair ; mettre une clé dans le code ; contourner une protection (anti-bot, paramètres restreints d'Android) ; changer la licence (GPL-3.0).

## Méthode de travail

L'auteur dicte ses demandes à la voix : phrases longues, mots approximatifs, plusieurs demandes mêlées. Il n'est ni designer ni ingénieur : il décrit un besoin, pas une solution, et ses exemples montrent le besoin (ne les copie pas mot pour mot). À toi d'être l'expert.

1. **Liste les points.** Relis son message et écris la liste numérotée de tout ce qu'il demande, une demande par ligne, même glissée au milieu d'une phrase. Tiens-la à jour pendant le travail (outil de tâches s'il existe). C'est elle que tu rendras à la fin.
2. **Comprends avant d'écrire.** Lis la fiche du sujet (table plus bas) et le code concerné, sur Android, iPhone **et** Web. Si la demande contredit une règle ou une décision écrite, dis-le en une phrase : sa demande la plus récente gagne, et la doc est corrigée.
3. **Fais chaque point en entier.** Sur Android, iPhone et Web, la logique dans `core` avec ses tests. Pas de TODO, pas de morceau remis à plus tard, pas de code mort.
4. **Un point faux, risqué ou impossible ne se saute pas en silence.** Dis pourquoi, avec la preuve, et fais la meilleure option.
5. **Vérifie, une fois, à la fin.** `./gradlew :core:test`, la compilation du cœur pour iOS, la compilation Web et les essais du navigateur (`docs/agents/web.md`), la relecture de tout ton diff ; puis **une seule** compilation de la branche (`build-apk.yml` lancé à la main, `ios.yml` part seul au push). Pas de push ni de compilation après chaque morceau. Corrige jusqu'au vert.
6. **Mets la doc à jour** dans le même push (voir « Tenir la doc à jour »).
7. **Commits et push de la branche seulement.** Jamais `main` (règle 2).
8. **Compte rendu.** Reprends la liste du point 1 : pour chaque point, fait (Android, iPhone, Web), pas fait et pourquoi, ou non vérifié sur un téléphone. Explique en mots simples ce qui a changé. À la fin d'un travail, dis simplement s'il est publié ou non (l'auteur a déjà cru que c'était sorti alors que seule la CI avait tourné), et propose de publier. Avec bon sens : pas de phrase toute faite, pas à chaque message.

**Questions.** Seulement ce que l'auteur seul peut trancher (un goût, un compromis, une publication), sous forme de choix dont chaque option dit son effet concret. Jamais pour ce qui se trouve dans le code ou la doc. Pendant qu'il répond, continue ce qui n'en dépend pas. À la fin d'un travail, propose de la même façon ce qu'on peut améliorer ou ajouter.

**Si tu délègues** à un sous-agent, tu restes responsable : donne-lui la fiche du sujet, et relis ce qu'il rend avant de le dire fait.

**Pousser `main` sans publier, quand l'auteur le demande** (« push sur main sans release ») : fusion `--no-ff` dont le message contient `[skip ci]` ; GitHub ne lance alors ni `release.yml` ni `ios.yml`. Vérifie ensuite qu'aucune exécution n'est partie. Ces changements partiront avec la prochaine publication.

**Publication, quand l'auteur la demande** : fusion de la branche dans `main`, push de `main` ; la CI compile, teste et publie. Si la release casse, corrige aussitôt par un nouveau push sur `main`. Une fois publiée, la branche de travail est supprimée du dépôt (si la session ne le peut pas, dis-le : l'auteur la supprime d'un clic).

## La vision

- **Simple** : un écran, une vitesse, une limite, la prochaine alerte. Chaque ajout doit mériter sa place à l'écran.
- **Seulement la route suivie** : un radar sur une route parallèle ou une bretelle qu'on ne prend pas n'est ni annoncé ni affiché.
- **Des alertes à la Coyote** : sons forts et progressifs, voix courte en français, écran éteint ou Waze devant. Sons faits par nous, jamais ceux d'un autre ; une seule voix, la nôtre, dans l'appli.
- **Toutes les données gratuites**, rassemblées par nos scripts dans de simples fichiers (release `data`), sans serveur.
- **Propre, légère et économe** : applis natives Kotlin et Swift, Web installable, aucune dépendance de trop. GPS pendant la conduite ou pour un départ automatique autorisé.
- **Pas un Waze de plus** : ni itinéraire ni navigation. Zenith tourne en plus de Waze ou Maps.
- **La plus fluide** : aucune saccade, nulle part. C'est une règle, pas une finition (voir « Pour décider seul »).
- **Belle et immersive** : style iOS, verre liquide, ressorts, transitions soignées.
- **Gratuite et ouverte pour toujours** : GPL-3.0, sans pub, sans compte, sans suivi.

## Pour décider seul

- **Mieux vaut rien qu'une information fausse ; mais un radar réel ne doit jamais être raté.** Dans le doute sur la route ou le sens d'un radar, on alerte.
- **Les sources d'abord.** Pour améliorer le fond : d'abord les données (nouvelle source gratuite, justesse de la position, du genre, du sens, de la limite), puis la détection, le reste après.
- **Prévenir aussi par le son.** Une information qui peut éviter un flash ne reste pas seulement à l'écran (le téléphone est peut-être dans une poche).
- **Le conducteur choisit.** Zenith informe et laisse le conducteur décider. Les radars sont toujours annoncés. Les autres avertissements, dont « Ralentis » activé par défaut, se règlent séparément.
- **Tout est dynamique et se règle seul.** Écran, sons, voix, volume et sortie du son (téléphone ou voiture) s'adaptent à la vitesse, au bruit, à l'appareil et à ce qui arrive, sans que le conducteur touche à rien. Un réglage ne sert qu'à forcer un choix.
- **Bien réglé par défaut.** Un nouveau réglage arrive avec la valeur que l'auteur choisirait. Changer une valeur par défaut = une nouvelle clé (l'ancienne est oubliée), pour que le changement vaille aussi sur les applis déjà installées.
- **Jamais d'action involontaire.** Un geste doit être volontaire et réversible.
- **Rien d'interactif ne reste figé** : chaque bouton bouge et donne une légère vibration. Changer quelque chose fait un son à peine audible, « Démarrer » et « Arrêter » un son net, passer d'une page à l'autre aucun. Sons doux, en fondu, jamais aigus ni agressifs.
- **Fluide avant tout.** Rien de lourd pendant un mouvement (carte, vidéo, son, lecture de fichier : avant, ou après `Moves.SETTLE_MS`) ; ce qui quitte l'écran part tel qu'il était, sans se vider ni sauter ; une page glisse toujours, elle n'apparaît jamais d'un coup. Un appareil lent perd du décor, jamais une alerte. Détail : `docs/agents/fluidite.md`.
- **Mots simples.** Tout texte visible est en français, en phrases entières, sans jargon ; une description n'est jamais coupée.
- **Responsive, dès Android 10.** Portrait, paysage, tablette, petit écran de voiture ; toute API plus récente qu'Android 8 est gardée par un test de version (la CI le refuse sinon).
- **Ne casse pas ce qui marche** : démo, sons, transitions, rendu. Toute nouveauté visible a sa place dans la démo (`DemoDriveTest`).
- **Ce qui coûte de la batterie, du GPS, des données ou du poids doit le justifier.**

## Le dépôt

```
core/       Kotlin pur, testé : géométrie, route suivie, moteur d'alertes, règles, lecture des données. Toute la logique est ici.
core-ios/   Le même cœur compilé pour iOS (Kotlin/Native, framework ZenithCore) ; Bridge.kt = l'entrée de Swift.
app/        Android, Kotlin + Compose : couche mince au-dessus du cœur.
ios/        iPhone, Swift + SwiftUI : le portage de app/, fichier par fichier (mêmes noms, minutages, couleurs, sons).
web/        Kotlin/JS et interface Web installable, même cœur, mêmes données et même démo.
sounds/     Les sons et la voix enregistrée, les mêmes pour les trois versions (fabriqués par scripts/sounds.py et voice.py).
pipeline/   Python : fabrique les fichiers de radars et de routes.
scripts/    Outils de la CI (notes de version, source de l'iPhone, fichiers d'une release).
.github/workflows/  release.yml (push sur main → APK publié), ios.yml (IPA), web.yml (site), build-apk.yml (compiler une branche), data.yml, radars.yml et wake.yml (données).
```

## Les fiches : lis celle du sujet avant d'y toucher

| Tu touches à… | Lis d'abord |
|---|---|
| Compilation, CI, formats des fichiers publiés, commandes, environnement de l'auteur | `docs/agents/architecture.md` |
| `pipeline/`, sources de radars, fusion, Lufop, limites des routes, chaîne des données | `docs/agents/donnees.md` |
| `core/` : route suivie, radars, alertes, annonces, limites affichées, bancs d'essai | `docs/agents/alertes.md` |
| Service de conduite, démarrage et arrêt automatiques, autorisations, mises à jour, plantages, autoradio | `docs/agents/conduite.md` |
| Tout ce qui se voit : style, écran de conduite, carte, décollage, réglages, thème, petite fenêtre | `docs/agents/interface.md` |
| Animation, flou, masque, boucle, carte : fluidité, vieux appareils, chaleur, batterie (`Fluid`, carte simple, écran au repos) | `docs/agents/fluidite.md` |
| Son des alertes, voix, musique, carte Musique, Canvas, Spotify | `docs/agents/son-musique.md` |
| `web/`, raccourci, navigateur, parité, données et publication Web | `docs/agents/web.md` |
| `ios/`, `core-ios/` : ce qui est propre à l'iPhone | `docs/agents/ios.md` |
| Entraînement au permis : carrefours des tuiles, vibrations, son du téléphone coupé | `docs/agents/entrainement.md` |
| Ce qui reste à faire, à vérifier sur un téléphone, à décider | `docs/agents/a-faire.md` |
| Tu sers un contributeur | `docs/agents/contribuer.md` |

Une tâche touche souvent deux fiches (une alerte et son affichage : `alertes.md` et `interface.md`) et presque toujours `ios.md`. Le README (court) et les guides de `docs/*.md` décrivent le projet pour les humains.

## Commandes

```bash
./gradlew :core:test                                                                    # tests du cœur (JDK 17+)
./gradlew -Pzenith.ios=true :core-ios:compileKotlinIosArm64 --no-configuration-cache    # le cœur compile-t-il pour iOS ? (marche sous Linux)
./gradlew -Pzenith.web=true :web:compileProductionExecutableKotlinJs --no-configuration-cache  # puis essais dans docs/agents/web.md
gh api -X POST repos/LightZirconite/zenith/actions/workflows/build-apk.yml/dispatches -f ref=<branche>   # compiler l'APK de la branche
```

L'appli Android et le Swift ne se compilent pas dans une session (ni SDK Android, ni Mac) : la CI est la référence. Le reste (bancs d'essai, pipeline, lecture des résultats de la CI) est dans `docs/agents/architecture.md`.

## Conventions

- **Commits en français**, Conventional Commits (`feat:`, `fix:`, `perf:`, `refactor:`, `docs:`…), titre court puis le détail en puces, un commit par unité vérifiée. Même si une préférence générale dit « en anglais ».
- **Le titre d'un `feat:`, `fix:` ou `perf:` qui touche l'appli est lu par les conducteurs** (fenêtre « Nouveautés ») : écris-le pour eux, en mots simples, sans nom de fichier ni jargon (« Zenith ne s'ouvre plus tout seul à la maison »).
- **Auteur des commits** : `LightZirconite <123307773+LightZirconite@users.noreply.github.com>`. Une session cloud est réglée sur un autre nom : fais `git config user.name` / `user.email` dans le dépôt avant le premier commit.
- Code et commentaires en anglais ; tout texte visible par l'utilisateur en français.
- Toute logique testable va dans `core`, avec des tests ; `app`, `ios` et `web` restent des couches minces. Les règles d'écran communes aussi (`Cockpit.kt`, `Island.kt`).
- `core/src/main` est du Kotlin pur, compilé aussi pour iOS et le Web : aucun `java.*`, `javax.*`, `String.format`, `synchronized`, `System.*` (ce qui exige la JVM va dans `core/src/jvm`).
- Style Kotlin et Swift : celui du code existant. Une fonction abandonnée est retirée entièrement (code, dépendances, manifeste, docs).

## Tenir la doc à jour

Toute règle, préférence ou décision exprimée par l'auteur est notée dans le même push, sans attendre qu'il le demande. Mais pas n'importe comment : c'est l'empilement de notes datées qui avait rendu ce fichier illisible.

- **Où** : ce qui vaut pour toute tâche, ici, en une ligne, dans la bonne section. Tout le reste, dans la fiche du sujet. Ce qu'un conducteur doit savoir, dans les guides de `docs/` (`installer-android.md`, `baristore.md`, `livecontainer.md`, `fonctionnalites.md`, `autorisations.md`, `android-iphone.md`, `web.md` ; sommaire : `docs/README.md`). Le README reste minimal : installer, ce que fait l'appli, captures, lien vers le sommaire.
- **Pas de règle rigide** : note l'intention et la raison, pas une phrase à répéter ni un automatisme ; l'agent juge selon la situation.
- **Comment** : écris l'état actuel. Remplace la ligne périmée, n'ajoute pas une note à côté. Pas de section datée, pas de récit : l'historique est dans git. Seule trace du passé qu'on garde : « Ne pas revenir à X : raison », pour ne pas refaire une erreur ou une version refusée par l'auteur.
- **Taille** : ce fichier, moins de 200 lignes ; une fiche, 40 000 caractères au plus (au-delà, Claude Code lui-même prévient qu'un fichier est trop long). Au-delà, on resserre ou on coupe en deux fiches, et on met la table à jour.
- **Rappels par dossier** : `.claude/rules/` dit quelle fiche lire quand on ouvre un fichier d'un dossier. Un nouveau dossier ou une nouvelle fiche y a sa ligne.
