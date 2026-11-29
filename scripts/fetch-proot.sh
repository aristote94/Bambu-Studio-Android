#!/usr/bin/env bash
# Récupère PRoot (build Android/Bionic de Termux) pour arm64 et le place dans jniLibs.
#
#   libproot.so          <- bin/proot
#   libproot-loader.so   <- libexec/proot/loader
#   libtalloc.so         <- lib/libtalloc.so.2  (lien libtalloc.so.2 recréé à l'exécution)
#   libandroid-shmem.so  <- lib/libandroid-shmem.so
#
# Les empreintes SHA-256 proviennent de l'index signé du dépôt Termux (téléchargé en HTTPS).
# Licences : PRoot GPL-2.0, talloc LGPL-3.0, libandroid-shmem BSD-3 (voir THIRD_PARTY.md).
set -euo pipefail

REPO="${TERMUX_REPO:-https://packages.termux.dev/apt/termux-main}"
ARCH=aarch64
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"
ASSETS="$ROOT/app/src/main/assets"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

echo "Index : $REPO/dists/stable/main/binary-$ARCH/Packages"
curl -fsSL --retry 3 "$REPO/dists/stable/main/binary-$ARCH/Packages" -o "$WORK/Packages"

# Affiche "Filename SHA256 Version" pour un paquet.
lookup() {
    awk -v pkg="$1" '
        BEGIN { RS = ""; FS = "\n" }
        {
            name = ""; file = ""; sha = ""; ver = ""
            for (i = 1; i <= NF; i++) {
                if ($i ~ /^Package: /)  name = substr($i, 10)
                if ($i ~ /^Filename: /) file = substr($i, 11)
                if ($i ~ /^SHA256: /)   sha  = substr($i, 9)
                if ($i ~ /^Version: /)  ver  = substr($i, 10)
            }
            if (name == pkg) { print file, sha, ver; exit }
        }' "$WORK/Packages"
}

: > "$WORK/versions.txt"
for pkg in proot libtalloc libandroid-shmem; do
    read -r file sha ver < <(lookup "$pkg") || { echo "Paquet introuvable : $pkg"; exit 1; }
    [ -n "${file:-}" ] && [ -n "${sha:-}" ] || { echo "Entrée incomplète pour $pkg"; exit 1; }
    echo "→ $pkg $ver"
    curl -fsSL --retry 3 "$REPO/$file" -o "$WORK/$pkg.deb"
    echo "$sha  $WORK/$pkg.deb" | sha256sum -c -
    mkdir -p "$WORK/x"
    dpkg-deb -x "$WORK/$pkg.deb" "$WORK/x"
    echo "$pkg $ver" >> "$WORK/versions.txt"
done

PREFIX="$WORK/x/data/data/com.termux/files/usr"
mkdir -p "$OUT" "$ASSETS"
install -m 755 "$PREFIX/bin/proot" "$OUT/libproot.so"
install -m 755 "$PREFIX/libexec/proot/loader" "$OUT/libproot-loader.so"
install -m 755 "$(readlink -f "$PREFIX/lib/libtalloc.so.2")" "$OUT/libtalloc.so"
install -m 755 "$(readlink -f "$PREFIX/lib/libandroid-shmem.so")" "$OUT/libandroid-shmem.so"

echo "Dépendances dynamiques de proot :"
readelf -d "$OUT/libproot.so" | grep NEEDED || true
for need in $(readelf -d "$OUT/libproot.so" | sed -n 's/.*Shared library: \[\(.*\)\]/\1/p'); do
    case "$need" in
        libc.so|libdl.so|libm.so|liblog.so|libtalloc.so.2|libandroid-shmem.so) ;;
        *) echo "Dépendance inattendue : $need"; exit 1 ;;
    esac
done

{
    tr '\n' ' ' < "$WORK/versions.txt"
    echo "(Termux, $(date -u +%Y-%m-%d))"
} > "$ASSETS/proot-versions.txt"
cat "$ASSETS/proot-versions.txt"
ls -l "$OUT"
