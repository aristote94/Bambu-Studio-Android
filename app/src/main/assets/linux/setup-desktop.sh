#!/bin/bash
# Installe le bureau minimal dans Ubuntu (exécuté sous PRoot par l'application).
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

echo "Mise à jour des index apt…"
apt-get update

echo "Installation des paquets (TigerVNC, noVNC, Openbox, Flatpak)…"
apt-get install -y --no-install-recommends \
    ca-certificates \
    tigervnc-standalone-server \
    tigervnc-tools \
    novnc \
    websockify \
    openbox \
    flatpak \
    procps \
    psmisc \
    xauth \
    x11-utils \
    fonts-dejavu-core

# Openbox : fenêtres normales maximisées (Bambu Studio occupe tout l'écran virtuel).
mkdir -p /root/.config/openbox
if [ -f /etc/xdg/openbox/rc.xml ]; then
    sed 's#</applications>#  <application type="normal"><maximized>yes</maximized></application>\n</applications>#' \
        /etc/xdg/openbox/rc.xml > /root/.config/openbox/rc.xml
fi

apt-get clean

echo "Vérification…"
for bin in Xvnc vncpasswd websockify openbox flatpak; do
    command -v "$bin" >/dev/null || { echo "Manquant : $bin"; exit 1; }
done
test -f /usr/share/novnc/vnc.html || { echo "noVNC introuvable"; exit 1; }
echo "Bureau graphique installé."
