#!/bin/bash
# Arrête proprement Bambu Studio, noVNC, Openbox et Xvnc (y compris des restes d'une session précédente).
pkill -TERM -f '/app/bin/bambu-studio' 2>/dev/null
pkill -TERM -f 'websockify' 2>/dev/null
pkill -TERM -x openbox 2>/dev/null
pkill -TERM -x Xvnc 2>/dev/null
sleep 1
pkill -KILL -f '/app/bin/bambu-studio' 2>/dev/null
pkill -KILL -x Xvnc 2>/dev/null
rm -f /tmp/.X1-lock /tmp/.X11-unix/X1
exit 0
