#!/bin/bash
# 0 = fenêtre Bambu Studio visible, 1 = en attente, 2 = interrogation X11 impossible.
set -u
export DISPLAY="${DISPLAY:-:1}" LC_ALL=C

for tool in xprop xwininfo; do
    command -v "$tool" >/dev/null || { echo "Outil X11 absent : $tool" >&2; exit 2; }
done

clients=$(xprop -root _NET_CLIENT_LIST 2>&1) || { echo "$clients" >&2; exit 2; }
# Openbox publie les fenêtres clientes gérées, sans ses propres fenêtres ni le fond X11.
for id in ${clients//,/ }; do
    [[ $id =~ ^0x[[:xdigit:]]+$ && $id != 0x0 ]] || continue
    properties=$(xprop -id "$id" WM_CLASS _NET_WM_WINDOW_TYPE 2>/dev/null) || continue
    class=${properties%%$'\n'*}
    # WM_CLASS peut porter le nom de l'exécutable dans l'instance ou dans la classe.
    [[ ${class,,} =~ \"(com\.bambulab\.)?bambu[-_\ ]?studio\" ]] || continue
    [[ $properties != *"_NET_WM_WINDOW_TYPE_SPLASH"* ]] || continue
    info=$(xwininfo -id "$id" 2>/dev/null) || continue
    if [[ $info == *"Map State: IsViewable"* ]]; then
        echo "Fenêtre Bambu Studio visible ($id)"
        exit 0
    fi
done
exit 1
