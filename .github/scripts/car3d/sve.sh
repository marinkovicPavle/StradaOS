#!/bin/bash
# Pravi kadrove za 3D auto u StradaOS-u (CarSpin.java): app/src/main/assets/car3d (dan) i car3d_night (upaljena svetla).
#   ./sve.sh model.glb
# Model: "Mercedes-Benz W204 2007-2014", Mercedesiarz_2025 (sketchfab.com/szymonpasterczyk), CC BY 4.0; nije u repozitorijumu.
# Treba: Blender 5 i Python sa numpy i Pillow (PY=putanja ako nije python3). Kadar 0 je auto spreda, svaki sledeci je 7,5 stepeni dalje.
# Renderuje se samo na procesoru, jedan proces: render na grafickoj je oborio Mac 28.12.2026.
set -e
cd "$(dirname "$0")"; PY=${PY:-python3}; A=../../../app/src/main/assets; mkdir -p kadrovi
UG=$($PY -c "print(','.join('%g' % (k * 7.5) for k in range(48)))")
$PY znacke.py
./cpu.sh --factory-startup --python sklopi.py -- "$1" "$PWD/kadrovi/w204.blend"
./cpu.sh kadrovi/w204.blend --python render.py -- ime=dan wheel=pavle ang=$UG w=800 samples=16
./cpu.sh kadrovi/w204.blend --python render.py -- ime=noc wheel=pavle look=night lights=1 ang=$UG w=800 samples=16
$PY pakuj.py $A/car3d $A/car3d_night
