#!/bin/bash
# Démarre l'écran virtuel :1 (Xvnc), Openbox et noVNC sur 127.0.0.1:6080.
set -u
export DISPLAY=:1
GEOMETRY="${BSA_GEOMETRY:-1600x900}"
STATE=/root/.bambu-android
PASSWORD_FILE="$STATE/vnc-password"
VNC_AUTH="$STATE/vncpasswd"

mkdir -p /tmp/.X11-unix "$STATE"
chmod 1777 /tmp/.X11-unix
rm -f /tmp/.X1-lock /tmp/.X11-unix/X1

[ -s "$PASSWORD_FILE" ] || { echo "Mot de passe VNC absent"; exit 1; }
vncpasswd -f < "$PASSWORD_FILE" > "$VNC_AUTH"
chmod 600 "$VNC_AUTH"
rm -f "$PASSWORD_FILE"

# -nolisten tcp/local : uniquement le socket Unix privé (/tmp est dans le stockage de l'app).
# MIT-SHM désactivé : les IPC System V ne sont pas disponibles sous Android.
Xvnc :1 \
    -geometry "$GEOMETRY" -depth 24 \
    -rfbport 5901 -localhost \
    -SecurityTypes VncAuth -PasswordFile "$VNC_AUTH" \
    -nolisten tcp -nolisten local \
    -extension MIT-SHM \
    -AlwaysShared &
XVNC_PID=$!

for _ in $(seq 1 60); do
    [ -S /tmp/.X11-unix/X1 ] && break
    kill -0 "$XVNC_PID" 2>/dev/null || { echo "Xvnc s'est arrêté"; exit 1; }
    sleep 0.5
done
[ -S /tmp/.X11-unix/X1 ] || { echo "Socket X11 absent"; exit 1; }
echo "Xvnc prêt ($GEOMETRY)"

openbox >/dev/null 2>&1 &

websockify --web /usr/share/novnc 127.0.0.1:6080 127.0.0.1:5901 &
WS_PID=$!
echo "noVNC sur 127.0.0.1:6080"

trap 'kill $WS_PID $XVNC_PID 2>/dev/null' TERM INT
wait "$XVNC_PID"
kill "$WS_PID" 2>/dev/null
