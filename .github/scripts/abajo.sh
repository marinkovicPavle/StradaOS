#!/bin/bash
# 2.50 r3: el mapa en TODOS los temas con el carro «Abajo», vista 3D, «Según tu dirección», el nombre de la calle y las
# calles que cruzan, con el mapa sin conexión (colombia.map) como en el Picanto. Temas gratis con el panel de Android Auto
# plegado y abierto, Aurora, Cobalto, Faro, Carbono, Premium Cards, Mirage Glass y Sport Cockpit (Cabina y Mapa);
# globitos apretados (cruces-demo:2) para ver que el texto va siempre dentro de su globito; 2D y «Centro» de control.
# Uso: abajo.sh API APK CARPETA
API=$1; APK=$2; OUT=$3; mkdir -p $OUT
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
adb wait-for-device
for i in $(seq 1 100); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 15
adb shell input keyevent 82 || true
if [ "$API" -ge 18 ]; then adb shell wm size 1024x600; adb shell wm density 160
else adb shell am display-size 1024x600; adb shell am display-density 160; fi
sleep 6
for t in 1 2 3; do
  if [ "$API" -ge 23 ]; then r=$(timeout 180 adb install -r -g "$APK" 2>&1 | tail -1); else r=$(timeout 180 adb install -r "$APK" 2>&1 | tail -1); fi
  echo "instalación $t: $r"; echo "$r" | grep -q Success && break
  adb kill-server; sleep 5; adb wait-for-device; sleep 20
done
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION >/dev/null 2>&1 || true
adb shell pm grant $PKG android.permission.READ_EXTERNAL_STORAGE >/dev/null 2>&1 || true
adb shell mkdir -p /sdcard/Download
t0=$(date +%s); adb push colombia.map /sdcard/Download/colombia.map | tail -1; echo "copia del mapa: $(( $(date +%s) - t0 )) s"
adb logcat -v brief '*:E' 'AndroidRuntime:I' > $OUT/logcat-raw.txt 2>&1 &
CR=$!
shot() {
  rm -f /tmp/shot.png; rm -rf /tmp/emushot; mkdir -p /tmp/emushot
  adb shell screencap -p /data/local/tmp/s.png >/dev/null 2>&1 && adb pull /data/local/tmp/s.png /tmp/shot.png >/dev/null 2>&1
  if [ ! -s /tmp/shot.png ] || [ "$(stat -c %s /tmp/shot.png)" -lt 15000 ]; then
    adb emu screenrecord screenshot /tmp/emushot >/dev/null 2>&1; sleep 2
    f=$(ls -t /tmp/emushot/*.png 2>/dev/null | head -1)
    [ -n "$f" ] && cp "$f" /tmp/shot.png
  fi
  [ -s /tmp/shot.png ] && cp /tmp/shot.png "$OUT/$1.png" && echo "captura $1"
}
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null 2>&1; sleep "${2:-5}"; }
# centro de Medellín yendo hacia el norte por una carrera (calles que cruzan a los lados), a 30 km/h
P="pos:6.2442,-75.5680,0,30"
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 25
go idioma:es 6; go unidad:kmh 4; go tema:oscuro 6
adb shell svc wifi disable >/dev/null 2>&1; adb shell svc data disable >/dev/null 2>&1
go mapa-archivo:/sdcard/Download/colombia.map 10
go mapa-3d:1 3; go rumbo:1 5; go carro:abajo 3; go calle:1 2; go cruces:1 2; go nombres-derecho:0 2
# por cada tema: el .map de verdad, luego el nombre fijo y los globitos apretados
cap() {   # cap NOMBRE
  go "$P" 5; go calle-demo:Carrera_50_Palace 3; shot "$1"
  go cruces-demo:2 4; shot "$1-apretados"; go cruces-demo:0 2; go calle-demo: 2
}
# ── temas gratis: panel de Android Auto plegado (la flechita «^») y abierto ──
for n in 1 2 3 4; do
  go "tema-gratis:$n" 8
  go pref:aa_panel_open=false 8; cap "g$n-plegado"
  go pref:aa_panel_open=true 8; cap "g$n-abierto"
done
# ── Aurora y Cobalto (también con panel), y los de pago ──
for t in aurora cobalto; do
  go "tema-premium:$t" 9; go pref:aa_panel_open=false 8; cap "$t-plegado"
  go pref:aa_panel_open=true 8; cap "$t-abierto"
done
for t in faro carbono cards mirage; do go "tema-premium:$t" 9; go inicio 3; cap "$t"; done
# ── Sport Cockpit: Cabina (círculo) y Mapa (la pestaña de la hora abajo) ──
go tema-premium:cockpit 9; go inicio 3; go cabina:0 4; cap cockpit-cabina
go cabina:1 5; cap cockpit-mapa
go cabina:0 3
# ── de control: 2D y «Centro» (no deben cambiar), y claro ──
go tema-premium: 9; go tema-gratis:1 8; go pref:aa_panel_open=false 8
go mapa-3d:0 3; cap g1-2d-abajo
go carro:centro 3; cap g1-2d-centro
go mapa-3d:1 3; cap g1-3d-centro
go carro:abajo 3; go tema:claro 7; cap g1-3d-abajo-claro
go tema:oscuro 7
go tema-premium:cockpit 9; go inicio 3; go cabina:1 5; go mapa-3d:0 3; cap cockpit-mapa-2d
go cabina:0 4; cap cockpit-cabina-2d
go mapa-3d:1 3; go tema-premium: 9
go mapa-diag 4; shot diag; adb shell input keyevent 4; sleep 2
sleep 2; kill $CR 2>/dev/null
grep -E -A30 "FATAL EXCEPTION|VM aborting|Fatal signal" $OUT/logcat-raw.txt | head -200 > $OUT/logcat.txt
adb shell run-as $PKG cat files/fallos.txt > $OUT/fallos.txt 2>/dev/null
grep -q "com.stradaos" $OUT/logcat.txt && echo "CIERRE (ver logcat.txt)" | tee $OUT/CIERRES.txt
grep "Prueba «.*» falló" $OUT/fallos.txt 2>/dev/null | tee -a $OUT/CIERRES.txt
rm -f $OUT/logcat-raw.txt
ls $OUT | wc -l
