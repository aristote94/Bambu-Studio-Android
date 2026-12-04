# Bambu Studio Android

![Android CI](https://github.com/aristote94/Bambu-Studio-Android/actions/workflows/android.yml/badge.svg)

Projet expérimental indépendant : exécuter **Bambu Studio ARM64 localement sur Android**, sans root, sans ordinateur distant et sans application externe (ni Termux, ni Andronix, ni client VNC). Non affilié à Bambu Lab.

> **v0.2.1 Startup Fix.** Cette version succède à la v0.5.2-alpha avec le `versionCode` Android 8 (contre 7), ce qui autorise la mise à jour malgré le changement de numérotation. Elle corrige le démarrage GTK/Glycin sous PRoot, isole la configuration Fontconfig et attend une fenêtre X11 visible de Bambu Studio avant d'ouvrir la visionneuse.

## Fonctionnement

```mermaid
flowchart TD
    A[App Android - Kotlin] -->|ProcessBuilder| B[PRoot Termux arm64<br/>dans l'APK]
    B --> C[Ubuntu 24.04 ARM64<br/>stockage privé]
    C --> D[Xvnc :1 + Openbox + noVNC<br/>127.0.0.1:6080]
    B --> E[Arborescence Flatpak sous PRoot<br/>runtime GNOME + Mesa llvmpipe]
    E --> F[Bambu Studio Flathub aarch64]
    F -->|X11 /tmp/.X11-unix/X1| D
    D -->|WebView noVNC| G[Écran tactile Android]
```

1. **PRoot** (build Android de Termux) est embarqué dans l'APK comme `libproot.so`. Android 10+ n'autorise `exec()` que depuis `nativeLibraryDir`, d'où ce nom.
2. **Ubuntu Base 24.04 ARM64** est téléchargé depuis `cdimage.ubuntu.com`, vérifié avec `SHA256SUMS`, puis extrait par un extracteur tar sécurisé.
3. Dans Ubuntu, apt installe **TigerVNC (Xvnc), noVNC, Openbox et Flatpak**.
4. Flatpak télécharge **Bambu Studio aarch64 depuis Flathub**, aujourd'hui la seule distribution Linux ARM64 officielle.
5. Bubblewrap requiert des fonctionnalités indisponibles sous PRoot. L'app monte les fichiers Flatpak avec PRoot : runtime GNOME sur `/usr`, application sur `/app`, pilote Mesa `GL.default` sur `/usr/lib/aarch64-linux-gnu/GL/default`. Fontconfig utilise les polices GNOME, celles d'Ubuntu et les polices utilisateur avec un cache dédié.
6. L'affichage X11 passe par Xvnc (mot de passe aléatoire à chaque session, socket Unix privé). Il est servi par noVNC sur `127.0.0.1` et affiché dans une WebView plein écran.

Aucune donnée de la session n'est publiée. Le mot de passe VNC n'apparaît jamais dans le journal.

## Installation sur le téléphone

1. Télécharger l'artefact `bambu-studio-android-0.2.1-debug` d'une exécution réussie du workflow **Android debug APK**. [GitHub Actions](https://github.com/aristote94/Bambu-Studio-Android/actions/workflows/android.yml)
2. Extraire `app-debug.apk` et l'installer (autoriser temporairement l'installation depuis cette source).
3. Ouvrir l'application, puis appuyer sur **Installer**. Restez en Wi-Fi et sur secteur : environ 1,5 Gio à télécharger, 3 à 4 Gio d'espace disque.
4. Appuyer sur **Lancer Bambu Studio**. L'affichage s'ouvre en paysage dès que la même fenêtre visible de Bambu Studio est confirmée deux fois sur X11. Le premier lancement dispose de deux minutes.
5. Refuser l'installation du « plug-in réseau » proposé par Bambu Studio : il n'existe qu'en x86-64.

**Mises à jour**. Installez l'APK directement par-dessus la v0.5.2-alpha signée avec la même clé de débogage (`app/debug.keystore`). Ubuntu, Bambu Studio, les réglages et les fichiers importés ou exportés sont conservés. Appuyez directement sur **Lancer Bambu Studio** pour utiliser les nouveaux scripts avec votre installation existante. Les versions 0.5.0 et 0.5.1 utilisaient une clé aléatoire. Exportez vos fichiers avant de les désinstaller si Android refuse la mise à jour.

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
| Bambu Studio s'arrête avant l'affichage | Consulter `[bambu]` pour le code de sortie et les messages du chargeur, de GTK ou de Glycin |
| Glycin ou Bubblewrap échoue | Utiliser **Mettre à jour Bambu Studio** pour récupérer un runtime GNOME compatible, puis relancer |
| Aucune fenêtre X11 visible après 120 s | Consulter `[bambu]` et `[x11]`. Le bouton **Afficher** permet d'inspecter le bureau si Xvnc tourne encore |
| Fontconfig ne trouve aucune police | Consulter la ligne `[bambu] Fontconfig` et vérifier la présence de `fonts-dejavu-core` dans Ubuntu |
| Application tuée en arrière-plan | Voir la section Android 12+ ci-dessus, et désactiver l'optimisation de batterie pour l'app |

Pour signaler un problème, utiliser **Copier** dans la carte Journal et coller le texte dans une [issue](https://github.com/aristote94/Bambu-Studio-Android/issues), après avoir vérifié qu'il ne contient rien de personnel.

## Compilation

Prérequis : JDK 17, Gradle 8.9, Android SDK 35, `curl` et `dpkg-deb` (pour récupérer PRoot).

```bash
git clone https://github.com/aristote94/Bambu-Studio-Android.git
cd Bambu-Studio-Android
bash scripts/fetch-proot.sh          # place PRoot dans app/src/main/jniLibs/arm64-v8a
gradle :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

L'APK se trouve dans `app/build/outputs/apk/debug/app-debug.apk`. JUnit est utilisé uniquement pour les tests. Ils couvrent l'arrêt avant affichage, les crashs, le délai, l'annulation et la confirmation de la fenêtre. La CI teste aussi Fontconfig et la sonde X11 avec `xvfb-run -a bash tests/startup.sh` (Xvfb, xauth, Openbox, x11-utils, Fontconfig et DejaVu).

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

### Glycin sous PRoot

Le runtime GNOME utilise GdkPixbuf avec Glycin pour décoder les images. Sans adaptation sous PRoot, Glycin tente de lancer un décodeur avec Bubblewrap, qui échoue à créer son environnement isolé. GTK peut alors interrompre le démarrage en chargeant ses icônes. [Configuration GdkPixbuf dans GNOME 51](https://gitlab.gnome.org/GNOME/gnome-build-meta/-/blob/gnome-51/elements/sdk/gdk-pixbuf.bst)

`GLYCIN_DISABLE_SANDBOX=i-know-the-risks` est une option Glycin amont, introduite en 2.2.alpha.7 et présente en 2.2.0. Elle s'applique au sélecteur `Auto` et exige cette valeur exacte. Les dépendances GNOME 50 et 51 incluent une version compatible. GNOME 49 utilise Glycin 2.1 et ignore la variable. Le journal indique le runtime installé et Glycin émet son propre avertissement quand il applique l'option. Si le runtime est trop ancien, utilisez **Mettre à jour Bambu Studio**. [Notes Glycin 2.2.0](https://gitlab.gnome.org/GNOME/glycin/-/blob/2.2.0/NEWS) · [Code Glycin 2.2.0](https://gitlab.gnome.org/GNOME/glycin/-/blob/2.2.0/glycin-core/src/util.rs)

L'option est définie uniquement pour Bambu Studio et ses descendants. Les décodeurs d'images s'exécutent avec les droits du processus Android de l'application et perdent la protection Bubblewrap. Une image malveillante peut donc, si elle exploite une faille dans un décodeur, accéder aux données accessibles à l'application, dont les modèles importés et les données de travail. L'isolation Android entre applications reste active. Utilisez des modèles et images de confiance et maintenez le runtime à jour.

- Ne jamais publier de clés, jetons, codes LAN, numéros de série ni journaux non anonymisés.
- Les binaires tiers (PRoot, talloc, libandroid-shmem) ne sont pas versionnés : ils sont téléchargés et vérifiés au moment du build. Voir [THIRD_PARTY.md](THIRD_PARTY.md).
- Bambu Studio (AGPL-3.0), Ubuntu et les runtimes Flatpak sont téléchargés depuis leurs sources officielles directement sur l'appareil ; l'APK ne les redistribue pas.
- Aucun plug-in propriétaire n'est redistribué.
- Aucune licence globale n'est encore choisie pour le code de ce dépôt.
