#!/bin/bash
# ¿Titila el mapa de Cristal? Pantalla del tamaño de un S23 Ultra (2316x1080), recién instalado y con el carro andando y girando:
# video + cuántas teselas se repiten (salieron de la memoria estando a la vista). $1 = API, $2 = carpeta de salida
API=$1; OUT=$2; mkdir -p "$OUT"
P=com.stradaos.launcher.debug; A=$P/com.stradaos.launcher.Main
go() { adb shell am start -n $A --es prueba "$1" >/dev/null; sleep "${2:-4}"; }
adb wait-for-device; for i in $(seq 1 100); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done; sleep 12
adb root; sleep 4; adb wait-for-device
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell wm size 2316x1080; adb shell wm density 420; sleep 6
adb shell getprop dalvik.vm.heapgrowthlimit
# recorrido: calle 63 al oriente y luego al norte, girando
( i=0; while true; do
    python3 - $i <<'PY' > /tmp/fix
import sys,math
i=int(sys.argv[1]); t=i*0.06
print("%.6f %.6f"%(-74.0836+0.004*math.sin(t), 4.6533+0.004*(1-math.cos(t))))
PY
    adb emu geo fix $(cat /tmp/fix) 2600 8 14 >/dev/null 2>&1; i=$((i+1)); sleep 1; done ) &
GEO=$!
video() { adb shell screenrecord --size 1158x540 --bit-rate 6000000 --time-limit $2 /data/local/tmp/v.mp4; adb pull /data/local/tmp/v.mp4 "$OUT/$1.mp4" >/dev/null 2>&1; }
info() { adb logcat -c; go cristal:info 2; adb logcat -d -s StradaCristal:I | tr -d '\r' | grep -E "vidrio|Memoria|Vista|Proveedor|Teselas" | sed "s/^/$1 | /" | tee -a "$OUT/resumen.txt"; }
adb install -r -g app-prueba.apk | tail -1
adb logcat -c
adb shell am start -n $A --es prueba saltar >/dev/null; sleep 10
go idioma:es 3; go tema:oscuro 3; go pref:hide_navbar=true 2
go tema-premium:cristal 1; go inicio 1; video 1-recien-instalado 45
adb logcat -d -s StradaCristal:I | grep -c armar | sed 's/^/veces que se armó la pantalla al empezar: /' | tee -a "$OUT/resumen.txt"
info "1 recién instalado"
# 16 dic. (S23 Ultra): con un archivo .map elegido que no abre, el mapa se apagaba y volvía cada 10 s
rep() { adb logcat -c; go cristal:info 2; adb logcat -d -s StradaCristal:I | tr -d '\r' | grep -oE "repetidas: [0-9]+" | tail -1 | grep -oE "[0-9]+"; }
go mapa-archivo:/sdcard/no-existe.map 6; R0=$(rep); video 1b-archivo-que-no-abre 45; R1=$(rep)
echo "archivo que no abre | teselas repetidas en 45 s: antes $R0, después $R1 $([ "${R1:-1}" = "${R0:-0}" ] && echo BIEN || echo FALLA)" | tee -a "$OUT/resumen.txt"
info "1b archivo que no abre"
go mapa-archivo: 5
[ "$SOLO" = archivo ] && { kill $GEO; exit 0; }
go rumbo:1 5; go mapa-mem:32 2; info "2a memoria de 32 MB (antes)"; video 2-memoria-32 45; info "2b memoria de 32 MB (antes)"
go mapa-3d:1 4; video 3-memoria-32-3d 30; info "3 32 MB, 3D"
go mapa-3d:0 3; go mapa-mem:96 2; info "4a memoria de 96 MB"; video 4-memoria-96 45; info "4b memoria de 96 MB"
adb logcat -d | grep -E "AndroidRuntime" | head -20 > "$OUT/cierres.txt"
kill $GEO; exit 0
