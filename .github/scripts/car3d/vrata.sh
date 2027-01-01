#!/bin/bash
# Auto za obavestenje o vratima (assets/doors): zatvoren i po tri slike sa otvorenim delovima, narandzaste i crvene.
# Doors.java svako stanje sastavlja od njih: levu stranu, desnu, haubu i gepek uzima posebno. v. vrata.py
cd "$(dirname "$0")" || exit 1
r() { ./cpu.sh kadrovi/w204.blend --python render.py -- wheel=pavle odraz=0 look=night lights=1 w=900 hw=.9 elev=46 ang=180 samples=48 "$@"; }
r ime=vz
for b in a r; do r ime=v${b}1 boja=$b vrata=0.1.4.5; r ime=v${b}2 boja=$b vrata=2.3; r ime=v${b}3 boja=$b vrata=0.1.2.3; done
python3 vrata.py "${1:-../../../app/src/main/assets/doors}"
