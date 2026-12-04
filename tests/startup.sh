#!/bin/bash
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
assets="$root/app/src/main/assets/linux"
temp=$(mktemp -d)
pids=()
cleanup() {
    if [ "${#pids[@]}" -ne 0 ]; then kill "${pids[@]}" 2>/dev/null || true; fi
    rm -rf "$temp"
}
trap cleanup EXIT

for file in "$assets"/*.sh; do bash -n "$file"; done
sh -n "$assets/start-bambu.sh"
export XDG_CACHE_HOME="$temp/cache" XDG_DATA_HOME="$temp/data"
export FONTCONFIG_FILE="$assets/bambu-fonts.conf"
font=$(fc-match --format '%{file}' sans-serif)
test -r "$font"
test -d "$XDG_CACHE_HOME/bambu-android/fontconfig"
echo "Fontconfig : police lisible et cache dédié"

if [[ ${1:-} == --fontconfig-only ]]; then exit 0; fi

probe() { bash "$assets/bambu-window.sh"; }
wait_for() {
    local timeout=$((SECONDS + 10))
    until "$@"; do
        if (( SECONDS >= timeout )); then echo "Délai dépassé : $*" >&2; return 1; fi
        sleep 0.1
    done
}
has_client() { xprop -root _NET_CLIENT_LIST | grep -Eq '0x[1-9a-f]'; }
expect_status() {
    local actual=0 expected=$1
    shift
    "$@" || actual=$?
    [[ "$actual" == "$expected" ]] || { echo "Code attendu $expected, obtenu $actual : $*" >&2; return 1; }
}

openbox >"$temp/openbox.log" 2>&1 &
pids+=("$!")
xmessage -name unrelated BambuStudio &
pids+=("$!")
wait_for has_client
expect_status 1 probe

xmessage -name bambu-studio Test &
pids+=("$!")
wait_for probe
kill "${pids[2]}"
wait_for expect_status 1 probe
expect_status 2 env DISPLAY=invalid bash "$assets/bambu-window.sh"
echo "X11 : absence, fenêtre étrangère, apparition, fermeture et affichage indisponible vérifiés"
