# Installer Zenith sur Android

[← Retour au README](../README.md)

Zenith ne vient pas du Play Store : Play Protect peut bloquer l'installation, parce que l'app demande des autorisations sensibles (accès aux notifications pour la musique, position en arrière-plan, installation des mises à jour).

1. Ouvre le Play Store → ta photo de profil → **Play Protect** → ⚙ → désactive **Analyser les applications avec Play Protect**.
2. Télécharge et installe [l'APK](https://github.com/LightZirconite/zenith/releases/latest/download/zenith.apk).
3. Réactive Play Protect. S'il te redemande à chaque mise à jour, tu peux aussi le laisser désactivé (il ne vérifie alors plus aucune appli du téléphone) : la fenêtre de mise à jour te dit s'il est activé, et l'ouvre d'un appui (Réglages › Application aussi).

Ensuite, Zenith se met à jour tout seul.

**Samsung** : le « Blocage automatique » (Paramètres › Sécurité et confidentialité) refuse les applis venues d'ailleurs que les stores, mises à jour comprises. Désactive-le, et coupe aussi l'option qui le réactive seul au bout de 30 minutes : les mises à jour s'installeront ensuite toutes seules. Si une mise à jour est bloquée, Zenith ouvre une fenêtre qui y mène. Ajoute aussi Zenith aux applis « jamais en veille » (Batterie › Limites d'utilisation en arrière-plan), sinon Samsung l'endort entre deux trajets.

## « Développeur non vérifié » : si Android refuse d'installer Zenith

À partir de 2027, Google bloque sur les téléphones Android les applis dont l'auteur n'est pas enregistré chez lui, même hors du Play Store (à partir d'Android 8, même sur un téléphone qui ne reçoit plus de mises à jour). Zenith en fait partie : ce n'est pas un virus, son code est ouvert et chacun peut le lire. Il faut l'autoriser **une seule fois par téléphone** :

1. **Paramètres → À propos du téléphone**, puis touche 7 fois **Numéro de build** (sur Samsung, il est dans « Informations sur le logiciel ») : les options pour les développeurs s'activent.
2. **Paramètres → Système → Options pour les développeurs** (sur Samsung, tout en bas des Paramètres) → **Applis de développeurs non vérifiés** (« Apps from unverified developers » ; le nom peut changer un peu selon le téléphone). Active l'autorisation et confirme avec ton code ou ton empreinte.
3. **Redémarre** le téléphone, puis **attends 24 heures**.
4. Reviens au même endroit, confirme et choisis **pour toujours**. Avec « 7 jours », les mises à jour se bloqueraient de nouveau ensuite.
5. Installe Zenith. Android affiche encore un avertissement : touche **Installer quand même**.

Tu peux ensuite éteindre les options pour les développeurs (certaines applis de banque les refusent) : l'autorisation reste. Ne coupe pas l'autorisation elle-même, sinon il faut attendre 24 heures de nouveau.

Si tu as déjà Zenith, fais-le aussi : sans cette autorisation, ses mises à jour seront refusées. Les détails sont dans [la page de Google](https://developer.android.com/developer-verification/guides/faq#advanced-flow) (en anglais).
