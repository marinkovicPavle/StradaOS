#!/bin/bash
# Capturas de la 2.53 (dic. 2026) a 2048x1200 en Android 14: el tema Cristal para la página (es/en/pt) y para redes (es/en),
# con una app abierta en el lugar del mapa. Medellín de ejemplo. Lo llama capturas.sh con MODO=cristal-253.
PKG=com.stradaos.launcher.debug; ACT=$PKG/com.stradaos.launcher.Main; OUT=capturas; mkdir -p $OUT
espera() { adb wait-for-device; for i in $(seq 1 100); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 3; done; sleep 12; }
shot() { adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png "$OUT/$1.png" >/dev/null; echo "captura $1"; }
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-5}"; }
espera
adb shell settings put global enable_freeform_support 1; adb shell settings put global force_resizable_activities 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb root; sleep 3; adb reboot; sleep 10; espera; adb root; sleep 4; adb wait-for-device
adb shell sysctl -w net.ipv6.conf.all.disable_ipv6=1 >/dev/null 2>&1; adb shell sysctl -w net.ipv6.conf.default.disable_ipv6=1 >/dev/null 2>&1
adb shell wm size 2048x1200; adb shell wm density 320; sleep 6
adb install -r -g prueba.apk | tail -1
adb shell input keyevent 82
( while true; do adb emu geo fix -75.5680 6.2442 1495 8 26 >/dev/null 2>&1; sleep 2; done ) & GEO=$!
adb shell pm list packages | sed 's/package://' | tr -d '\r' | sort > $OUT/apps.txt
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 20
if [ -s colombia.map ]; then adb push colombia.map /sdcard/Download/colombia.map | tail -1; go mapa-archivo:/sdcard/Download/colombia.map 8; fi
go idioma:es 8; go unidad:kmh 4; go tema:oscuro 6; go pref:hide_navbar=true 4; go pref:nav_app=internal 4; go demo-aceite 4; go demo-mant 4
go tema-premium:cristal 12
song() { go pista-demo:Night_Drive 3; }
for L in es en pt; do
  go idioma:$L 9; go cristal:music 2; go cristal:izq 3; go tema:oscuro 8; go inicio 3; song; go vel:48 3; sleep 12; shot $L-tema-cristal-oscuro
  go tema:claro 9; song; go vel:48 3; sleep 10; shot $L-tema-cristal-claro
  go tema:oscuro 8; song; go vel:48 3
  [ $L = pt ] && continue
  for p in maint wx apps; do go cristal:$p 4; go vel:48 2; shot $L-$p; done
  go cristal:music 2; go cristal:der 4; go vel:48 2; shot $L-derecha; go cristal:izq 3; go cristal:ocultar 4; shot $L-oculto; go cristal:mostrar 4
  go 'nav-ir:6.2702,-75.5660,Parque\ Explora' 25; go vel:42 3; sleep 4; shot $L-guia; go nav-salir 4
  # una app en el lugar del mapa
  n=0
  for a in com.android.deskclock com.android.calendar com.android.dialer com.android.gallery3d; do
    grep -qx $a $OUT/apps.txt || continue; n=$((n+1)); adb shell pm grant $a android.permission.READ_CALENDAR 2>/dev/null
    go ventana:app=$a 14; song; sleep 4; shot $L-ventana-$a
  done
  go ventana:elegir 4; shot $L-elegir; adb shell input keyevent 4; sleep 4
  go cristal:der+ 8; shot $L-ventana-derecha; go cristal:izq+ 6
  go ventana:app= 6
  go ajustes:7 6; shot $L-ajustes-mapa; adb shell input swipe 1400 1000 1400 300 500; sleep 2; shot $L-ajustes-mapa-2; go inicio 3
  for c in 2 3 4 5 6; do go ajustes:$c 5; shot $L-ajustes-$c; done; go inicio 4
done
kill $GEO; adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime" | tail -40 > $OUT/registro.txt; ls $OUT; exit 0
