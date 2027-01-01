# Zenith dans ton navigateur

[← Documentation](README.md)

[Ouvre Zenith dans ton navigateur](https://lightzirconite.github.io/zenith/) sans installer l’APK ni signer une application iPhone. Garde la page visible pour recevoir les alertes.

## Première ouverture

1. À l’arrêt, ouvre le site dans un navigateur récent. Utilise Safari sur iPhone.
2. Autorise la position précise. Accepte les notifications et l’orientation si Zenith les demande. Si tu as refusé, ouvre les autorisations du site dans ton navigateur, puis reviens dans Zenith.
   À la réouverture, Zenith vérifie les accès que le navigateur ne confirme pas, avec une brève lecture de position si nécessaire. Si le navigateur exige un geste pour la boussole, touche **Continuer**.
3. Sur iPhone, touche **Partager**, **Sur l’écran d’accueil**, puis **Ajouter**. Si Safari le propose, garde **Ouvrir comme app web** activé. Ouvre ensuite l’icône Zenith. Sur iPhone, les notifications Web demandent cette étape. Sur Android, utilise **Installer** ou **Ajouter à l’écran d’accueil** dans le menu. Sur un écran de voiture compatible, ajoute la page aux favoris.
4. Si tu utilises Spotify, touche **Se connecter** sur l’accueil. **Pas de Spotify** masque cette proposition. Tu pourras te connecter plus tard dans **Réglages → Musique**.
5. Vérifie la date des radars et le son dans **Réglages → Son et voix → Écouter**. Un appui long sur le logo lance la démo, sans enregistrer de trajet.
6. Touche **Démarrer** avant de partir. **Garde Zenith visible et l’écran allumé.** Reviens à la page après une interruption et vérifie que le GPS a repris. N’utilise l’écran de la voiture que si le véhicule le permet.

[Guide Apple pour créer le raccourci](https://support.apple.com/fr-fr/guide/iphone/iphea86e5236/ios) · [Notifications sur iPhone](https://webkit.org/blog/13878/)

## Dans une Tesla

Le navigateur intégré peut rester ouvert pendant le trajet sur certains véhicules. [Teslawaze](https://teslawaze.eu/fr) décrit cet usage. Cela ne garantit ni le GPS ni le son de Zenith dans ta voiture. Vérifie la [connectivité disponible](https://www.tesla.com/fr_fr/support/connectivity) et essaie la démo à l’arrêt. Si le navigateur est indisponible ou que la position n’est pas accessible, privilégie l’application native sur le téléphone. N’interagis pas avec le site en roulant.

## Pendant le trajet

- Si la carte saccade, le réglage **Automatique** peut alléger la carte simple en cours de trajet. Tu peux aussi choisir **Réglages → Écran → Fluidité → Essentiel** avant de partir. La carte locale montre moins de petites rues et se limite à 10 images par seconde. Le navigateur continue de calculer la vitesse et les alertes sur ton appareil.
- Les boutons Waze et Maps ouvrent leurs liens sur ton appareil. Comme sur iPhone, Zenith demande les icônes à l’App Store avec les seuls numéros publics des deux applications et les garde pendant 30 jours. Si elles manquent, les boutons gardent leur nom.
- Si tu passes à Waze, verrouilles le téléphone ou réduis la fenêtre, [le navigateur cesse de fournir les positions à une page masquée](https://www.w3.org/TR/geolocation/). Zenith interrompt les alertes et attend une nouvelle position à ton retour. La petite fenêtre, quand elle existe, ne garantit pas le GPS en arrière-plan. Pour recevoir les alertes écran éteint, utilise l’application native.
- Le départ automatique est activé au début. Quand l’accueil est ouvert et les autorisations accordées, Zenith utilise ta position pour reconnaître un déplacement en voiture. Tu peux le couper dès la première ouverture ou dans **Réglages → En voiture**. Les réglages ouverts, un trajet suspendu ou une page masquée interrompent cette surveillance. Le Bluetooth ne réveille pas le site. Si tu arrêtes un trajet commencé automatiquement, le départ automatique est suspendu pendant 12 h au maximum. Un démarrage à la main lève cette pause.
- Si le navigateur propose **Petite fenêtre**, tu y retrouves la vitesse, la limite, la carte locale et les alertes. Tu peux ignorer un radar et annuler ce choix. Une page masquée affiche « GPS suspendu » dans la petite fenêtre.
- Si le navigateur bloque le son au lancement, touche l’écran à l’arrêt pour l’activer. Pour vérifier le GPS, Zenith utilise la précision indiquée par le navigateur. Les quatre voyants du décollage ne comptent pas les satellites.
- **Baisser la musique à l’approche** agit aux cabines de péage et aux passages à niveau avec Spotify Premium connecté à un autoradio ou une enceinte compatible Spotify Connect qui accepte le réglage du volume. Les autres lecteurs gardent leur volume. Laisse la page visible pendant la conduite.
- Le navigateur ne peut pas lire les autres applications de musique, imposer le volume du téléphone ou couper sa sonnerie. Si **Sortie du son** apparaît, tu peux choisir un haut-parleur pour la durée de la page. Sinon, le son suit les réglages de ton appareil. La commande de Spotify demande une connexion facultative et dépend des droits du lecteur. En entraînement, essaie les vibrations avant la leçon. Si le navigateur ne les gère pas, seuls les indices visuels restent disponibles.
- Le premier chargement et les mises à jour nécessitent Internet. À l’arrêt, la mise à jour s’applique automatiquement une fois revenu sur l’accueil, après le résumé. Si plusieurs onglets Zenith sont ouverts, le site propose encore le bouton de mise à jour. Zenith garde l’interface, la démo, les sons et les fichiers de routes déjà reçus si le navigateur conserve ses données. Une zone jamais chargée peut manquer hors connexion.
- Les dix derniers trajets sont conservés dans le navigateur. Tu peux partager le dernier depuis **Réglages → Application**. Effacer les données du site supprime les trajets, les réglages et les cartes en mémoire. La carte et les routes demandent la région affichée. La météo utilise une position arrondie au dixième de degré. Sur l’accueil, elle utilise uniquement une position récente déjà disponible. [GitHub Pages](https://docs.github.com/fr/pages/getting-started-with-github-pages/what-is-github-pages) enregistre les adresses IP des visiteurs.

Si une erreur survient, Zenith garde un rapport local. Il indique la version, l’écran et le type d’erreur, sans position ni adresse de page. Tu peux le partager ou le supprimer depuis l’accueil.

Vérifie les règles du pays avant utilisation. En France, [l’article R413-15 du Code de la route](https://www.legifrance.gouv.fr/codes/article_lc/LEGIARTI000025111528/2026-07-30) vise notamment les dispositifs avertissant de la localisation des contrôles. Le raccourci Web reprend les alertes précises des versions natives.
