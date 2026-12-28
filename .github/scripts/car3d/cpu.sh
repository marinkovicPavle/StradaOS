#!/bin/bash
# Pokrece Blender bezbedno za ovaj Mac: samo procesor, 6 niti, nizak prioritet, najvise jedan proces.
# GPU (Metal) je 28.12.2026. oborio Mac, pa se ovde ne sme ukljucivati.
if pgrep -x Blender >/dev/null; then echo "Blender vec radi, ne pokrecem drugi"; exit 3; fi
cd "$(dirname "$0")" || exit 1
exec nice -n 15 /Applications/Blender.app/Contents/MacOS/Blender -b -t 6 "$@"
