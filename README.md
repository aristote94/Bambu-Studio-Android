# Bambu Studio Android

![Android CI](https://github.com/aristote94/Bambu-Studio-Android/actions/workflows/android.yml/badge.svg)

Projet expérimental indépendant : exécuter **Bambu Studio ARM64 localement sur Android**, sans root, sans ordinateur distant et sans application externe (ni Termux, ni Andronix, ni client VNC). Non affilié à Bambu Lab.

> **v0.5.0-alpha.** L'application installe toute seule Ubuntu, un bureau graphique et Bambu Studio, puis l'affiche dans l'app. Le code compile, mais **cette version n'a pas encore été testée sur un téléphone**. Les retours de test (journal de l'app) sont indispensables pour la suite.

## Fonctionnement

```mermaid
flowchart TD
    A[App Android - Kotlin] -->|ProcessBuilder| B[PRoot Termux arm64<br/>dans l'APK]
    B --> C[Ubuntu 24.04 ARM64<br/>stockage privé]
    C --> D[Xvnc :1 + Openbox + noVNC<br/>127.0.0.1:6080]
    B --> E[Bac à sable Flatpak émulé par PRoot<br/>runtime GNOME + Mesa llvmpipe]
    E --> F[Bambu Studio Flathub aarch64]
    F -->|X11 /tmp/.X11-unix/X1| D
    D -->|WebView noVNC| G[Écran tactile Android]
```

1. **PRoot** (build Android de Termux) est embarqué dans l'APK comme `libproot.so`. Android 10+ n'autorise `exec()` que depuis `nativeLibraryDir`, d'où ce nom.
2. **Ubuntu Base 24.04 ARM64** est téléchargé depuis `cdimage.ubuntu.com`, vérifié avec `SHA256SUMS`, puis extrait par un extracteur tar sécurisé.
3. Dans Ubuntu, apt installe **TigerVNC (Xvnc), noVNC, Openbox et Flatpak**.
4. Flatpak télécharge **Bambu Studio aarch64 depuis Flathub**, aujourd'hui la seule distribution Linux ARM64 officielle.
5. Flatpak ne peut pas lancer d'application sous PRoot (pas de bubblewrap). L'app reproduit donc le bac à sable avec PRoot : runtime GNOME sur `/usr`, application sur `/app`, pilote Mesa `GL.default` sur `/usr/lib/aarch64-linux-gnu/GL/default`.
6. L'affichage X11 passe par Xvnc (mot de passe aléatoire à chaque session, socket Unix privé). Il est servi par noVNC sur `127.0.0.1` et affiché dans une WebView plein écran.

Aucune donnée de la session n'est publiée. Le mot de passe VNC n'apparaît jamais dans le journal.

## Installation sur le téléphone

1. Ouvrir [GitHub Actions](https://github.com/aristote94/Bambu-Studio-Android/actions), choisir la dernière exécution réussie de **Android debug APK** et télécharger l'artefact `bambu-studio-android-debug`.
2. Extraire `app-debug.apk` et l'installer (autoriser temporairement l'installation depuis cette source).
3. Ouvrir l'application, puis appuyer sur **Installer**. Restez en Wi-Fi et sur secteur : environ 1,5 Gio à télécharger, 3 à 4 Gio d'espace disque.
4. Appuyer sur **Lancer Bambu Studio** : l'affichage s'ouvre en paysage.
5. Refuser l'installation du « plug-in réseau » proposé par Bambu Studio : il n'existe qu'en x86-64.

**Mises à jour** : depuis la v0.5.2, les APK sont signés avec une clé de débogage fixe (`app/debug.keystore`). On peut donc installer une nouvelle version par-dessus l'ancienne sans perdre Ubuntu ni Bambu Studio. Les versions 0.5.0 et 0.5.1 avaient une clé aléatoire : il faut les désinstaller une fois.

L'installation reprend où elle s'était arrêtée si elle est interrompue. Chaque étape est marquée ✅ dans l'écran **État**.

### Utilisation

- **Tactile** : un appui vaut un clic gauche, un appui long ou un appui à deux doigts un clic droit, le pincement zoome, et le glisser à deux doigts fait défiler. Le panneau latéral de noVNC (bord gauche) donne accès au clavier virtuel et aux touches spéciales.
- **Importer un modèle** : bouton *Importer*. Le fichier apparaît dans Bambu Studio sous `/root/Imports`.
- **Récupérer un résultat** : dans Bambu Studio, enregistrer le `.3mf` ou exporter le G-code dans `/root/Exports`, puis utiliser le bouton *Exporter un fichier vers le téléphone*.
- **Résolution** : réglable (par défaut 1600x900). Une résolution plus basse est plus fluide.
- **Terminal Ubuntu** : exécute une commande et affiche le résultat dans le journal (diagnostic).

### Android 12 et plus : processus tués

Android 12+ limite les processus enfants (« phantom processes ») et peut tuer Bambu Studio. Sur Android 14+, activer *Options pour les développeurs → Désactiver les restrictions des processus enfants*. Sur Android 12/12L, la commande adb suivante fait le même effet :

```bash
adb shell device_config set_sync_disabled_for_tests persistent
adb shell device_config put activity_manager max_phantom_processes 2147483647
```

## Limites connues

- **Rendu logiciel** (Mesa llvmpipe) : fonctionnel mais lent sur les vues 3D. L'accélération GPU (Turnip/VirGL) est une étape ultérieure.
- **Envoi réseau à l'imprimante** : impossible via Bambu Studio sur ARM64, faute de plug-in réseau ARM64. Il faut passer par un export du fichier (carte SD, clé USB, ordinateur). Un envoi LAN natif depuis l'app est prévu.
- **WebKit** (page d'accueil et MakerWorld dans Bambu Studio) tourne sans son bac à sable interne (`WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS=1`), car bubblewrap est indisponible sous PRoot.
- PRoot n'est pas une frontière de sécurité : il ne fait qu'émuler un système de fichiers Linux.

## Dépannage

| Symptôme | Piste |
|---|---|
| « PRoot absent de l'APK » | APK compilé sans `scripts/fetch-proot.sh` ; utiliser l'APK de GitHub Actions |
| Le test PRoot échoue | Cocher *Désactiver seccomp PRoot* dans Réglages, enregistrer, relancer |
| Échec d'apt ou de Flatpak | Vérifier la connexion, puis *Reprendre l'installation* (les étapes réussies ne sont pas refaites) |
| Écran noir dans l'affichage | Attendre (premier lancement lent), sinon *Arrêter* puis *Lancer*, et consulter le journal (`[bambu]`) |
| Application tuée en arrière-plan | Voir la section Android 12+ ci-dessus, et désactiver l'optimisation de batterie pour l'app |

Pour signaler un problème, utiliser **Copier** dans la carte Journal et coller le texte dans une [issue](https://github.com/aristote94/Bambu-Studio-Android/issues), après avoir vérifié qu'il ne contient rien de personnel.

## Compilation

Prérequis : JDK 17, Gradle 8.9, Android SDK 35, `curl` et `dpkg-deb` (pour récupérer PRoot).

```bash
git clone https://github.com/aristote94/Bambu-Studio-Android.git
cd Bambu-Studio-Android
bash scripts/fetch-proot.sh          # place PRoot dans app/src/main/jniLibs/arm64-v8a
gradle :app:assembleDebug :app:lintDebug
```

APK : `app/build/outputs/apk/debug/app-debug.apk`. L'application n'a aucune dépendance Maven en dehors du plugin Android et de Kotlin. L'interface est faite en vues Android natives.

### Organisation du code

| Fichier | Rôle |
|---|---|
| `MainActivity.kt` | Écran principal : état, actions, fichiers, terminal, réglages, diagnostic, journal |
| `ViewerActivity.kt` | WebView plein écran sur noVNC local |
| `RuntimeService.kt` | Service au premier plan (installation longue, exécution en arrière-plan) |
| `RuntimeController.kt` | Orchestration : installation, démarrage Xvnc/noVNC, lancement et arrêt de Bambu Studio |
| `Proot.kt` | Construction des commandes PRoot (Ubuntu et bac à sable Flatpak) |
| `RootfsInstaller.kt`, `Downloader.kt`, `TarGzExtractor.kt` | Téléchargement vérifié et extraction sûre du rootfs |
| `assets/linux/*.sh` | Scripts exécutés dans Ubuntu (apt, Flatpak, bureau, arrêt) |
| `scripts/fetch-proot.sh` | Intègre PRoot, talloc et libandroid-shmem depuis le dépôt Termux (empreintes vérifiées) |

## Feuille de route

| Version | Contenu | État |
|---|---|---|
| v0.1 | Diagnostic Android | ✅ |
| v0.2 | PRoot + Ubuntu (installateur vérifié, test `uname`/`os-release`) | 🧪 code prêt, test appareil requis |
| v0.3 | X11 intégré (Xvnc + noVNC dans une WebView, tactile) | 🧪 code prêt, test appareil requis |
| v0.4 | Mesa / OpenGL (llvmpipe via Flatpak GL.default) | 🧪 code prêt, test appareil requis |
| v0.5 | Bambu Studio : démarrage, import STL, export 3MF/G-code | 🧪 code prêt, test appareil requis |
| v0.6 | Tranchage d'un modèle de référence P2S, comparaison avec la version desktop | À faire |
| v0.7 | Envoi LAN natif vers la P2S (mode LAN / développeur, validation explicite avant impression) | À faire |
| v0.8 | Ergonomie : clavier physique, gestes, reprise après interruption | À faire |
| v0.9 | Accélération GPU si le SoC le permet (Turnip pour Adreno, VirGL) | À faire |
| v1.0 | Installation reproductible sur appareil propre | À faire |

Pour chaque test, consigner l'appareil et son SoC, la version d'Android, l'étape, le résultat attendu, le résultat réel, ainsi que le journal copié depuis l'app. Un jalon n'est validé qu'après un test réussi sur un vrai appareil.

## Sécurité, licences et contributions

- Ne jamais publier de clés, jetons, codes LAN, numéros de série ni journaux non anonymisés.
- Les binaires tiers (PRoot, talloc, libandroid-shmem) ne sont pas versionnés : ils sont téléchargés et vérifiés au moment du build. Voir [THIRD_PARTY.md](THIRD_PARTY.md).
- Bambu Studio (AGPL-3.0), Ubuntu et les runtimes Flatpak sont téléchargés depuis leurs sources officielles directement sur l'appareil ; l'APK ne les redistribue pas.
- Aucun plug-in propriétaire n'est redistribué.
- Aucune licence globale n'est encore choisie pour le code de ce dépôt.
