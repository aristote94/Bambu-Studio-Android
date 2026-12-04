#!/bin/bash
# Installe Bambu Studio ARM64 depuis Flathub (installation utilisateur, sans bubblewrap).
set -euo pipefail
APP_ID=com.bambulab.BambuStudio

# Les déclencheurs Flatpak utilisent bubblewrap, indisponible sous PRoot : on fournit un dossier vide.
mkdir -p /root/.cache/bsa-empty-triggers
export FLATPAK_TRIGGERSDIR=/root/.cache/bsa-empty-triggers

if [ "${1:-}" = --update ]; then
    flatpak --user update -y --noninteractive
    /opt/bambu-android/bambu-paths.sh
    exit 0
fi

flatpak --user remote-add --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo

# fsync désactivé : beaucoup plus rapide sur la mémoire flash, sans risque pour un cache retéléchargeable.
REPO_CONFIG=/root/.local/share/flatpak/repo/config
if [ -f "$REPO_CONFIG" ] && ! grep -q '^fsync=' "$REPO_CONFIG"; then
    sed -i '/^\[core\]/a fsync=false' "$REPO_CONFIG"
fi

echo "Téléchargement de Bambu Studio et du runtime GNOME (aarch64)…"
flatpak --user install -y --noninteractive flathub "$APP_ID"

flatpak --user info "$APP_ID" | sed -n '1,12p' || true
/opt/bambu-android/bambu-paths.sh
echo "Bambu Studio installé."
