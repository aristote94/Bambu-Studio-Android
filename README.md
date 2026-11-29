# Bambu Studio Android

![Android CI](https://github.com/aristote94/Bambu-Studio-Android/actions/workflows/android.yml/badge.svg)

Projet expérimental indépendant visant à exécuter Bambu Studio localement sur Android ARM64, sans root, sans ordinateur distant et, à terme, sans application Linux externe. Non affilié à Bambu Lab.

> **v0.1.0 — prototype de diagnostic uniquement.** Le moteur Linux, le serveur graphique, le slicer et la communication imprimante ne sont pas encore intégrés. La compilation et les essais physiques doivent être validés.

## Objectifs

- Installation automatisée depuis une application Android.
- Exécution locale de Bambu Studio ARM64.
- Import de modèles 3D, tranchage et export des fichiers.
- Compatibilité visée avec la Bambu Lab P2S.
- Interface tactile et accélération graphique lorsque le matériel le permet.

## État initial de la recherche

Bambu Studio ARM64 a déjà démarré sous Ubuntu via Andronix. L'interface et MakerWorld ont été observés en fonctionnement. Le plug-in réseau téléchargé était x86-64 et incompatible avec le processus ARM64. Le tranchage et la communication P2S restent à valider. Ces observations concernent l'environnement externe, pas l'APK de ce dépôt.

## Architecture cible

```mermaid
flowchart TD
    A[Android - Kotlin / Compose] --> B[Gestionnaire de runtime]
    B --> C[PRoot - Ubuntu ARM64]
    C --> D[Bambu Studio ARM64]
    D --> E[X11 - Mesa / OpenGL]
    E --> F[Affichage et entrées tactiles Android]
    D --> G[Export local / réseau compatible]
    G --> H[Bambu Lab P2S]
```

PRoot fournit un environnement utilisateur Linux au-dessus du noyau Android ; il ne virtualise pas un noyau complet et ne constitue pas une frontière de sécurité. Les composants natifs Android devront être compatibles avec Bionic, tandis que les applications Ubuntu utilisent glibc.

## Version actuelle

- [x] Initialisation Gradle et Android Studio.
- [x] Interface Compose et diagnostic ABI, Android, RAM, stockage.
- [x] Inventaire de présence des fichiers PRoot et Ubuntu (sans exécution).
- [x] Workflow de compilation et lint.
- [ ] Validation de la compilation et installation sur téléphone.
- [ ] Validation du runtime Linux et des fonctionnalités du slicer.

## Installation et compilation

### APK de test

1. Ouvrir [GitHub Actions](https://github.com/aristote94/Bambu-Studio-Android/actions).
2. Sélectionner une exécution réussie du workflow Android debug APK.
3. Télécharger l'artefact `bambu-studio-android-debug`, extraire `app-debug.apk`.
4. Installer l'APK sur le téléphone (autoriser temporairement l'installation depuis la source utilisée).
5. Ouvrir l'application et relever les diagnostics.

### Compilation locale

Prérequis : JDK 17, Gradle 8.9, Android SDK 35, Build Tools 35.0.0. Le wrapper Gradle n'est pas encore fourni.

```bash
git clone https://github.com/aristote94/Bambu-Studio-Android.git
cd Bambu-Studio-Android
gradle :app:assembleDebug :app:lintDebug
```

APK : `app/build/outputs/apk/debug/app-debug.apk`. Le projet peut aussi être ouvert dans Android Studio avec une distribution Gradle compatible.

## Stack technique

| Élément | Choix actuel ou cible |
|---|---|
| Android | Kotlin 2.0.21, Compose, Material 3 |
| Build | AGP 8.7.3, Gradle 8.9, Java 17 |
| SDK | min 26, cible 35 |
| Runtime natif | NDK et PRoot ARM64 (à intégrer) |
| Distribution | Ubuntu ARM64 (version à sélectionner et figer) |
| Graphisme | X11, Mesa, rendu logiciel puis GPU |
| Slicer | Bambu Studio ARM64 |
| CI | GitHub Actions |

## Feuille de route et critères de validation

| Version | Travail prévu | Critère de passage |
|---|---|---|
| v0.1 | Diagnostic Android | Build et lint réussis ; lancement sur téléphone ARM64 |
| v0.2 | PRoot et Ubuntu | Exécuter /bin/sh, uname -m, lire /etc/os-release ; redémarrer sans réinstallation |
| v0.3 | X11 intégré | Afficher une application X11 et transmettre les entrées tactiles |
| v0.4 | Mesa / OpenGL | Identifier le renderer, mesurer stabilité et performances ; GPU si compatible |
| v0.5 | Bambu Studio | Démarrage local, ouverture de l'interface et import STL |
| v0.6 | Tranchage | Trancher un modèle de référence P2S et comparer le résultat à la version desktop |
| v0.7 | Réseau P2S | Détection ou connexion autorisée, transfert et validation contrôlée d'une impression |
| v0.8 | Ergonomie | Gestes, clavier, orientation, gestion des fichiers et reprise après interruption |
| v1.0 | Autonomie | Installation reproductible sur appareil propre, sans root ni application externe |

### Priorité immédiate : v0.2

1. Sélectionner une version PRoot et une distribution Ubuntu ARM64 maintenues ; documenter sources, licences et empreintes SHA-256.
2. Compiler ou obtenir un binaire PRoot compatible Android/Bionic et tester son exécution depuis l'APK. Examiner les restrictions d'exécution Android, ptrace et SELinux sans contourner les protections du système.
3. Concevoir un installateur rootfs dans le stockage privé : téléchargement vérifié, extraction sûre (chemins, liens symboliques, permissions), espace disque, progression, annulation et reprise.
4. Implémenter un gestionnaire de processus avec stdout/stderr, codes de sortie, délais et arrêt propre.
5. Tester les commandes Linux minimales, DNS et persistance ; conserver les journaux de diagnostic sans données sensibles.
6. Tester sur le téléphone cible et documenter les erreurs avant de passer à X11.

### Graphisme et slicer

Commencer par un serveur X11 local et un rendu logiciel Mesa. Vérifier les exigences OpenGL de la version de Bambu Studio retenue. Évaluer ensuite les solutions GPU compatibles avec le pilote et le SoC (par exemple Turnip pour certains GPU Adreno ou VirGL si adapté). Ne pas présumer que l'accélération fonctionne sur tous les appareils.

Le paquet ARM64 de Bambu Studio devra être reproductible et compatible avec le rootfs. Flatpak a des dépendances de sandbox susceptibles de ne pas fonctionner sous PRoot ; évaluer une distribution alternative ou une compilation native Linux ARM64.

### Communication imprimante

Le plug-in x86-64 ne peut pas être chargé directement dans un processus ARM64. Rechercher une version ARM64 autorisée ou une interface réseau documentée et compatible avec le firmware P2S. Prévoir un mode export local indépendant du réseau. Ne jamais désactiver les protections de l'imprimante ; ne lancer une impression qu'après validation explicite de l'utilisateur.

## Méthode de validation

Pour chaque étape, consigner version des dépendances, appareil/SoC, version Android, commandes, résultat attendu, résultat réel et journaux. Distinguer code publié, compilation réussie et test matériel réussi. Mesurer temps de démarrage, RAM, stockage, durée de tranchage et stabilité. Aucun jalon ne doit être considéré comme validé sur la seule présence de fichiers.

## Sécurité, licences et contributions

Le dépôt est public : ne jamais y publier de clés API, jetons, codes LAN, numéros de série ni journaux non anonymisés. Vérifier les téléchargements et limiter les interfaces réseau au strict nécessaire. Les licences de Bambu Studio, PRoot, Ubuntu, Mesa et des composants réseau doivent être examinées avant redistribution ; aucune licence globale du projet n'est encore arrêtée. Ne pas redistribuer de plug-in propriétaire sans autorisation.

Les choix techniques et versions futures sont provisoires et peuvent évoluer selon les résultats des tests. Les rapports de bugs peuvent être déposés dans [Issues](https://github.com/aristote94/Bambu-Studio-Android/issues).
