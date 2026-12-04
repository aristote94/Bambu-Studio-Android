#!/bin/sh
# Exécuté avec les bibliothèques et les chemins du runtime GNOME.
set -eu
mkdir -p "$XDG_RUNTIME_DIR"
chmod 700 "$XDG_RUNTIME_DIR"

if command -v fc-match >/dev/null 2>&1; then
    font=$(fc-match --format '%{file}' sans-serif)
    if [ ! -r "$font" ]; then
        echo "Fontconfig : aucune police sans-serif lisible ($FONTCONFIG_FILE)" >&2
        exit 1
    fi
    printf 'Fontconfig : police sans-serif %s\n' "${font##*/}"
else
    echo "Fontconfig : fc-match absent du runtime, vérification des polices indisponible" >&2
fi

printf 'Glycin : demande de désactivation du bac à sable pour ce lancement (%s)\n' "$GLYCIN_DISABLE_SANDBOX"
if [ -x /app/bin/entrypoint ]; then
    exec /app/bin/entrypoint
fi
exec /app/bin/bambu-studio
