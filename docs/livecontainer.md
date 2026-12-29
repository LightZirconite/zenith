# Zenith dans LiveContainer

[← Documentation](README.md)

[LiveContainer](https://github.com/LiveContainer/LiveContainer) fait tourner des applis sans les installer : Zenith n'y prend aucune des 3 places de ton identifiant Apple. Zenith reconnaît LiveContainer, garde tout ce qui est possible et ne te bloque pas pour le reste. Pour tout avoir, installe-le [avec BariStore](baristore.md).

Cette page s'appuie sur la documentation et le code de LiveContainer. **Tout n'a pas encore été essayé sur un iPhone** : la colonne « Sûr ? » le dit.

## Installer

1. Dans LiveContainer, ouvre **Sources** et ajoute :

   ```
   https://github.com/LightZirconite/zenith/releases/download/ios/baristore.json
   ```

2. Installe **Zenith** depuis cette source.
3. Appui long sur Zenith → **Settings** → active **Fix Local Notification**. Sans lui, Zenith ne peut souvent pas envoyer de notification.
4. Ouvre Zenith et suis l'accueil.

**Mettre à jour** : Zenith t'avertit. Touche **Ouvrir LiveContainer**, puis installe la nouvelle version depuis la source, par-dessus l'ancienne.

## Ce qui marche

| Fonction | Dans LiveContainer | Sûr ? |
|---|---|---|
| Radars, limites, voix, bips, carte | oui, avec la position exacte | attendu |
| Alertes écran éteint ou Waze devant | oui, une fois la conduite démarrée | attendu |
| Petite fenêtre par-dessus Waze | devrait marcher | à essayer |
| Spotify | devrait marcher : la connexion s'ouvre dans Zenith même | à essayer |
| Apple Music | si iOS l'accorde à LiveContainer | à essayer |
| Notifications | avec « Fix Local Notification » | à essayer |
| Boutons Waze et Maps | toujours proposés : iOS ne dit pas s'ils sont installés | attendu |

## Ce qui manque, et ce qui le remplace

| Perdu | Pourquoi | À la place |
|---|---|---|
| Activité en direct, Dynamic Island | LiveContainer ne fait pas tourner les extensions | le radar annoncé en notification, avec « Ignorer » (appui long dessus) |
| Démarrage seul quand Zenith est fermé | iOS ne rouvre que LiveContainer, pas Zenith | l'automatisation « voiture » ci-dessous ; et le démarrage automatique tant que Zenith reste ouvert en fond |
| Actions Siri et Raccourcis de Zenith | iOS ne voit que LiveContainer | le lien de démarrage |
| Mise à jour en un appui | BariStore installerait un deuxième Zenith | le bouton « Ouvrir LiveContainer » |

## Démarrer à la connexion de la voiture

Il faut l'iPhone **déverrouillé** : iOS n'ouvre pas une appli sur un écran verrouillé.

1. Dans Zenith : **Réglages › En voiture › Démarrer avec ta voiture › Copier le lien de démarrage**.
2. Dans l'app Raccourcis : **Automatisation** → **+** → **CarPlay** (ou **Bluetooth** → ta voiture) → **Est connecté**.
3. Action **Ouvrir les URL**, colle le lien, puis **Exécuter immédiatement**.

La voiture se connecte : LiveContainer s'ouvre, lance Zenith, et la conduite démarre. Elle s'arrête seule une fois garé. Si une autre appli tourne déjà dans LiveContainer, il te demande d'abord s'il peut en changer. Si tu réinstalles Zenith à neuf, copie le lien de nouveau.

## Les autorisations

iOS les donne à **LiveContainer**, pas à Zenith : elles valent pour toutes tes applis dans LiveContainer, et se changent dans Réglages iOS → **LiveContainer**.

| Autorisation | Obligatoire ? | À quoi elle sert |
|---|---|---|
| Position, avec **Position exacte** | **oui** | sans elle, ni route, ni radar. LiveContainer demande par défaut une position approximative : active « Position exacte » |
| Position « Toujours » | non | démarrer seul en roulant |
| Notifications | non | le radar annoncé par-dessus Waze, une conduite coupée par iOS |
| Mouvements et forme | non | reconnaître que tu montes en voiture |
| Apple Music, compte Spotify | non | ta musique à l'écran, si ça marche |

« Plus tard » passe une page ; tout se retrouve dans les réglages de Zenith.

## À savoir

- Les applis de LiveContainer ne sont pas isolées entre elles : une autre appli peut lire les données de Zenith, connexion Spotify comprise. N'y mets que des applis de confiance.
- Tes réglages et tes trajets ne passent pas de LiveContainer à BariStore.
