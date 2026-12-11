<p align="center">
  <img src="docs/icon.png" width="112" alt="Icône de l'application Github Autopilot">
</p>

<h1 align="center">Github Autopilot</h1>

<p align="center">
  <b>Publier un projet sur GitHub à partir d'un seul ZIP</b><br>
  dépôt · tous les fichiers en un seul commit · topics · release avec fichiers · fonctionne en arrière-plan · 11 langues
</p>

<p align="center">
  <a href="LICENSE"><img alt="Licence : Apache-2.0" src="https://img.shields.io/badge/License-Apache--2.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 1.0" src="https://img.shields.io/badge/Version-1.0-success"></a>
  <img alt="Se connecte uniquement à l'API GitHub" src="https://img.shields.io/badge/Internet-GitHub%20API%20only-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <b>Français</b> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Un seul ZIP en entrée : l'application Android crée le dépôt GitHub, envoie tous les fichiers,
définit les topics et publie la release avec ses fichiers. Pas de navigateur, pas de glisser-déposer,
pas de limite de 100 fichiers par envoi.

**Téléchargement :** l'APK se trouve sur la [page des releases](../../releases/latest). Nécessite Android 8.0 ou plus récent.

<p>
  <img src="docs/screenshots/fr/01-form.png" width="200" alt="Formulaire rempli à partir du ZIP">
  <img src="docs/screenshots/fr/02-running.png" width="200" alt="Progression avec temps écoulé et temps restant">
  <img src="docs/screenshots/fr/03-done.png" width="200" alt="Exécution terminée">
  <img src="docs/screenshots/fr/04-settings.png" width="200" alt="Paramètres">
</p>

## Ce que fait l'application

| Partie | Ce qui se passe |
|---|---|
| **A · Dépôt** | Crée le dépôt avec nom, description, site web, public ou privé, ainsi que les options Issues, Projects, Wiki et Discussions. |
| **B · Fichiers** | Envoie tous les fichiers du projet en un seul commit, quel que soit leur nombre. |
| **C · Topics** | Définit les topics du dépôt. |
| **D · Release** | Crée la release avec tag, titre et description, joint les fichiers de la release et la publie. |

Chaque partie peut être désactivée. L'application sait donc aussi faire une seule étape, par exemple
une nouvelle release pour un dépôt qui existe déjà. Avec « Si le dépôt existe déjà : le mettre à
jour », une nouvelle version d'un projet devient un commit de plus et une nouvelle release.

Deux choses restent manuelles, car GitHub n'offre aucune interface pour elles : la création du jeton
d'accès (une seule fois) et l'image d'aperçu social (social preview) d'un dépôt.

## Installation

Téléchargez `Github-Autopilot-v1.0.apk` depuis la [dernière release](../../releases/latest) et
ouvrez-le sur le téléphone. Android demande une fois si le navigateur ou le gestionnaire de fichiers
a le droit d'installer des applications.

SHA-256 du certificat de signature :
`e2639f43243a5a78e650652ac6b237b507109bbb28cae1acc94f8cc37b689474`

## Premiers pas

1. **Créez un jeton** sur GitHub, l'une ou l'autre méthode convient :
   - *Jeton classique* : portée `repo`, plus `workflow` si vos projets contiennent des fichiers dans
     `.github/workflows/`.
   - *Jeton fine-grained* : « All repositories », droits de dépôt **Administration**, **Contents**
     (et, si besoin, **Workflows**) réglés sur *Read and write*.

   Le jeton appartient au compte avec lequel vous êtes connecté dans le navigateur.
2. Dans l'application : *Menu → Paramètres → Jeton GitHub*, collez-le, **Enregistrer**, puis
   **Vérifier**.
3. **Choisissez le ZIP**, ou partagez-le avec l'application depuis un gestionnaire de fichiers.
4. Vérifiez les champs que l'application a remplis à partir du ZIP et appuyez sur **Démarrer**.

Pendant l'exécution, l'application affiche la progression en pourcentage, le temps écoulé et le
temps restant estimé, dans l'application et dans une notification. Le travail continue quand une
autre application est au premier plan ou que l'écran est éteint. En cas d'échec, **Continuer**
reprend là où cela s'est arrêté ; rien de ce qui se trouve déjà sur GitHub n'est envoyé deux fois.

## Le ZIP

```
My-App-autopilot.zip
├── autopilot.json        textes et réglages
├── RELEASE_NOTES.md      description de la release
├── repo/                 devient le contenu du dépôt
└── release/              fichiers joints à la release
```

La description complète du format se trouve dans
[`app/src/main/assets/universal-prompt.md`](app/src/main/assets/universal-prompt.md) (en anglais ;
[version allemande](docs/universal-prompt-de.md)). Elle est rédigée sous forme de prompt :
donnez-la à n'importe quel assistant IA avec votre projet, et il répond avec un ZIP exactement dans
ce format. L'application contient le même texte sous *Menu → Format ZIP et aide*, prêt à copier.

Un ZIP simple sans ces dossiers fonctionne aussi : tous ses fichiers vont dans le dépôt et vous
remplissez les champs à la main.

## Fonctionnement

- Les fichiers sont écrits via l'interface de base de données Git de GitHub. Les fichiers texte
  voyagent dans la requête qui décrit l'arborescence, tous les autres comme blobs individuels. Le
  nombre de requêtes reste ainsi faible.
- Avant la création du commit, l'application relit l'arborescence terminée et compare chaque fichier
  à la somme de contrôle calculée sur le téléphone. Un fichier différent est renvoyé.
- Un nouveau dépôt reçoit exactement un commit. Un dépôt existant reçoit un commit supplémentaire ;
  les fichiers absents du ZIP sont supprimés.
- La release est d'abord créée comme brouillon, puis les fichiers sont joints, puis elle est publiée.
  Une release à moitié terminée n'est jamais visible.
- Entre deux requêtes d'écriture, l'application attend une seconde, comme le recommande GitHub, et
  elle attend la fin des limites de débit au lieu d'échouer.
- Avant la première écriture, elle vérifie tout ce qui peut l'être : le jeton, le nom, l'existence
  préalable du dépôt ou du tag, les tailles et les règles de nommage.

## Autres fonctions

- 11 langues : anglais, allemand, chinois mandarin, hindi, espagnol, français, arabe, bengali,
  portugais, russe et ourdou. Au premier démarrage, l'application demande la langue.
- Journal de débogage sous forme de fichier texte (*Menu → Journal de débogage* : afficher,
  partager, enregistrer, supprimer). Actif pendant 24 heures après la première installation, ensuite
  pendant une minute après chaque démarrage. La durée se règle en minutes ; la journalisation peut
  être activée en permanence ou immédiatement. Le jeton n'est jamais écrit dans le journal.
- **Réinitialiser** efface le ZIP choisi et tous les champs ; **Quitter** annule une tâche en cours
  et ferme l'application.

## Confidentialité

L'application communique avec `api.github.com` et `uploads.github.com`, et avec rien d'autre. Pas de
pistage, pas de publicité. Le jeton est chiffré avec une clé de l'Android Keystore. La sauvegarde et
le transfert vers un autre appareil sont désactivés : le jeton et le journal restent sur le
téléphone.

## Compilation

Ouvrez le dossier dans Android Studio ou utilisez le wrapper Gradle :

```
./gradlew assembleGithubRelease        (Windows : gradlew.bat assembleGithubRelease)
./gradlew testGithubDebugUnitTest
```

Sans fichiers de signature, on obtient un APK de release non signé. Pour le signer, créez
`signing/signing.properties` à côté de `app/` :

```
github.storeFile=<fichier keystore dans signing/>
github.storePassword=<mot de passe>
github.keyAlias=<alias>
github.keyPassword=<mot de passe>
```

Les tests unitaires exécutent la tâche complète contre un serveur GitHub simulé : plus de
150 fichiers de toutes les sortes délicates, limites de débit, réponses perdues, annulation et
reprise. `ReadmeScreenshotTest` génère les images de ce README dans
`app/build/outputs/readme-screens`.

## Licence

Apache License 2.0, voir [LICENSE](LICENSE).

L'application utilise AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines et OkHttp, tous sous
Apache License 2.0.
