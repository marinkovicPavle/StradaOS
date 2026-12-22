#!/bin/bash
# Capturas del tema «Cristal» (2.53). Uso: cristal.sh API APK CARPETA
API=$1; APK=$2; OUT=$3; mkdir -p $OUT
PKG=com.stradaos.launcher.debug
ACT=$PKG/com.stradaos.launcher.Main
adb wait-for-device
for i in $(seq 1 100); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 15
adb shell input keyevent 82 || true
size() {  # tamaño de la pantalla, densidad 160
  if [ "$API" -ge 18 ]; then adb shell wm size $1; adb shell wm density 160
  else adb shell am display-size $1; adb shell am display-density 160; fi
  sleep 8
}
size 1024x600
if [ "$API" -ge 21 ]; then
  adb root >/dev/null 2>&1; sleep 4; adb wait-for-device
  adb shell sysctl -w net.ipv6.conf.all.disable_ipv6=1 >/dev/null 2>&1
  adb shell sysctl -w net.ipv6.conf.default.disable_ipv6=1 >/dev/null 2>&1
  sleep 3
fi
for t in 1 2 3; do
  if [ "$API" -ge 23 ]; then r=$(timeout 180 adb install -r -g "$APK" 2>&1 | tail -1); else r=$(timeout 180 adb install -r "$APK" 2>&1 | tail -1); fi
  echo "instalación $t: $r"; echo "$r" | grep -q Success && break
  adb kill-server; sleep 5; adb wait-for-device; sleep 20
done
adb logcat -v time 'StradaCristal:I' 'StradaOS:W' 'AndroidRuntime:E' '*:S' > $OUT/registro.txt 2>&1 &
LC=$!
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
go() { adb shell am start -n $ACT --es prueba "$1" >/dev/null; sleep "${2:-5}"; }
back() { adb shell input keyevent 4; sleep 2; }
( while true; do adb emu geo fix -74.0836 4.6533 2600 8 10 >/dev/null 2>&1; sleep 2; done ) &
GEO=$!
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 25
go idioma:es 6; go tema:oscuro 6
go pref:hide_navbar=true 5
go pref:speed_unit=kmh 3; go pref:oil_on=true 3; go inicio 2
go tema-premium:cristal 12; go inicio 14
go pista-demo:Noches_de_carretera 4; go vel:62 4
shot 01-oscuro
for p in maint wx apps car; do go cristal:$p 3; shot 02-$p; done
go cristal:music 2
go cristal:der 4; shot 03-derecha
go cristal:ocultar 4; shot 04-oculto-der
go cristal:izq 3; go cristal:ocultar 4; shot 05-oculto-izq
go cristal:mostrar 3
if [ "$API" -ge 21 ]; then
  adb shell screenrecord --time-limit 14 /data/local/tmp/v.mp4 & sleep 1
  go cristal:der+ 2; go cristal:wx+ 2; go cristal:ocultar+ 2; go cristal:mostrar+ 2; go cristal:izq+ 2; wait $!
  adb pull /data/local/tmp/v.mp4 $OUT/movimiento.mp4 >/dev/null 2>&1
fi
go cristal:izq 2; go cristal:music 2; go cristal:info 2
go nav-ir:4.6700,-74.0600,Chapinero 16; shot 06-guia
go nav-salir 4
go tema:claro 8; go inicio 6; go vel:62 4; shot 07-claro
for p in maint wx apps car; do go cristal:$p 3; shot 08-claro-$p; done
go cristal:music 2
go pref:map_theme=dark 7; shot 09-claro-mapa-oscuro
go pref:map_theme= 6; go tema:oscuro 7
go pref:map_theme=light 7; go vel:62 3; shot 10-oscuro-mapa-claro
go pref:map_theme= 6
go obd-demo 20; go pref:obd_panel_auto=false 4; go obd-barra:1 6; go inicio 5; shot 11-obd-barra; go cristal:car 4; shot 12-obd-casillas
go obd-barra:0 5; go obd-off 5; go cristal:music 2
go pref:accent=-13665034 5; go inicio 6; go vel:62 3; shot 13-azul
for sz in 1280x720 1280x800 1920x720 800x480 600x1024; do
  size $sz; go inicio 10; go vel:62 4; shot 14-$sz
done
for p in maint wx apps car; do go cristal:$p 3; shot 15-vertical-$p; done
go cristal:music 2; go cristal:ocultar 4; shot 16-vertical-oculto; go cristal:mostrar 4
go tema:claro 8; go vel:62 4; shot 17-vertical-claro
go tema:oscuro 6; size 1024x600; go inicio 6
go ajustes:11 6; shot 18-galeria; for i in 1 2 3; do adb shell input swipe 600 520 600 120 400; sleep 1; done; shot 19-galeria-abajo
go cristal:info 2
kill $GEO $LC
adb logcat -d -v brief | grep -iE "FATAL|AndroidRuntime" | head -60 > $OUT/cierres.txt
adb shell run-as $PKG cat files/crash.txt 2>/dev/null | tail -60 >> $OUT/cierres.txt
exit 0
