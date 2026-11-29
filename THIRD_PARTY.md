# Composants tiers

## Intégrés à l'APK au moment du build (`scripts/fetch-proot.sh`)

| Composant | Source | Licence | Rôle |
|---|---|---|---|
| PRoot (fork Termux) | https://github.com/termux/proot, paquet `proot` du dépôt Termux | GPL-2.0 | Émulation chroot / bind en espace utilisateur |
| talloc | https://talloc.samba.org, paquet `libtalloc` Termux | LGPL-3.0 | Dépendance de PRoot |
| libandroid-shmem | https://github.com/termux/libandroid-shmem | BSD-3-Clause | Émulation SysV shm pour PRoot |

Les paquets sont téléchargés depuis `packages.termux.dev`, puis leur SHA-256 est vérifié contre l'index du dépôt. Les versions exactes sont écrites dans `assets/proot-versions.txt` et affichées dans l'écran Diagnostic. Avant toute distribution publique de l'APK, les obligations de la GPL-2.0 doivent être respectées : fournir le code source correspondant à la version exacte de PRoot ou un lien vers celui-ci.

## Téléchargés sur l'appareil par l'utilisateur (non redistribués par l'APK)

| Composant | Source | Licence |
|---|---|---|
| Ubuntu Base 24.04 ARM64 | https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ | Licences Ubuntu (majoritairement libres) |
| Paquets Ubuntu (TigerVNC, noVNC, websockify, Openbox, Flatpak…) | Archive Ubuntu | GPL-2.0, MPL-2.0, LGPL-3.0, etc. |
| Bambu Studio | Flathub, `com.bambulab.BambuStudio` | AGPL-3.0 |
| Runtime GNOME, Mesa (`org.freedesktop.Platform.GL.default`) | Flathub | Licences libres variées |
