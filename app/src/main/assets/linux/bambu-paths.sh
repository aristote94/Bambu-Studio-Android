#!/bin/bash
# Localise l'application Flatpak, son runtime et le pilote Mesa (GL.default),
# puis écrit /root/.bambu-android/paths.env pour l'application Android.
set -euo pipefail
APP_ID=com.bambulab.BambuStudio
BASE=/root/.local/share/flatpak
ARCH=aarch64
OUT=/root/.bambu-android/paths.env
mkdir -p /root/.bambu-android

APP=""
for branch in stable beta master; do
    if [ -d "$BASE/app/$APP_ID/$ARCH/$branch/active/files" ]; then APP="$BASE/app/$APP_ID/$ARCH/$branch/active"; break; fi
done
[ -n "$APP" ] || { echo "Bambu Studio n'est pas installé"; exit 1; }

RUNTIME_REF=$(sed -n 's/^runtime=//p' "$APP/metadata" | head -n1)
RUNTIME="$BASE/runtime/$RUNTIME_REF/active"
[ -d "$RUNTIME/files" ] || { echo "Runtime introuvable : $RUNTIME_REF"; exit 1; }

# Version de l'extension GL attendue par le runtime (ex. 25.08).
GL_VERSION=$(awk -F= '
    /^\[/ { s = ($0 == "[Extension org.freedesktop.Platform.GL]") ; next }
    s && $1 == "version"  { print $2; exit }
    s && $1 == "versions" { split($2, a, ";"); print a[1]; exit }
' "$RUNTIME/metadata")

GL=""
GLBASE="$BASE/runtime/org.freedesktop.Platform.GL.default/$ARCH"
if [ -n "$GL_VERSION" ] && [ -d "$GLBASE/$GL_VERSION/active/files" ]; then
    GL="$GLBASE/$GL_VERSION/active"
else
    for d in "$GLBASE"/*/active; do
        case "$d" in *-extra/*) continue ;; esac
        [ -d "$d/files" ] && GL="$d"
    done
fi

{
    echo "BSA_APP=$APP"
    echo "BSA_RUNTIME=$RUNTIME"
    echo "BSA_GL=$GL"
} > "$OUT"

echo "Application : $APP"
echo "Runtime     : $RUNTIME_REF"
echo "Mesa (GL)   : ${GL:-introuvable}"
