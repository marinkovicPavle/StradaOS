#!/bin/bash
# 2.52: datos del motor en la barra de arriba (#105) en todos los temas y tamaños, unidades imperiales (#115) y
# escáneres Wi-Fi que se conectan y se desconectan sin parar (#137, con el ELM327 simulado).
# Uso: bloque52.sh API APK CARPETA [PARTE: barra | wifi | all]
API=$1; APK=$2; OUT=$3; PART=${4:-all}; mkdir -p $OUT
part() { [ "$PART" = all ] || [ "$PART" = "$1" ]; }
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
adb logcat -v time 'StradaOBD:I' '*:S' > $OUT/logcat-obd.txt 2>&1 &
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
FALLAS=0
falla() { echo "FALLA · $1" | tee -a $OUT/RESULTADO.txt; FALLAS=$((FALLAS + 1)); }
okk() { echo "OK    · $1" | tee -a $OUT/RESULTADO.txt; }
vivo() { adb shell ps | grep -q "$PKG" || adb shell ps -A | grep -q "$PKG" || falla "la app no está corriendo ($1)"; }
prefsxml() {
  local x
  x=$(adb shell run-as $PKG cat shared_prefs/launcher.xml 2>/dev/null | tr -d '\r')
  echo "$x" | grep -q "<map" || x=$(adb shell cat /data/data/$PKG/shared_prefs/launcher.xml 2>/dev/null | tr -d '\r')
  echo "$x"
}
pref() { prefsxml | grep "name=\"$1\"" | sed -E 's/.*value="([^"]*)".*/\1/; s/.*>([^<]*)<\/string>.*/\1/' | head -1; }
( while true; do adb emu geo fix -74.0836 4.6533 2600 8 10 >/dev/null 2>&1; sleep 2; done ) &
GEO=$!

adb shell am start -n $ACT --es prueba saltar >/dev/null; sleep 25
go idioma:es 6; go tema:oscuro 6; go inicio 4

THEMES="tema-gratis:1 tema-premium:aurora tema-premium:cobalto tema-premium:faro tema-premium:carbono tema-premium:cards tema-premium:cockpit tema-premium:mirage"
nombre() { echo "$1" | sed 's/tema-gratis:1/clasico/; s/tema-premium://'; }
todos() {  # captura todos los temas con el sufijo $1
  for t in $THEMES; do go "$t" 9; go inicio 5; shot "$1-$(nombre $t)"; vivo "$1 $t"; done
  go tema-gratis:1 7
}

if part barra; then
  go obd-demo 25
  go pref:obd_panel_auto=false 4   # que una alerta grave del auto simulado no abra el panel encima de las capturas
  # 1. sin los datos: el botón atenuado al lado del Wi-Fi y la barra igual que siempre
  go inicio 4; shot a00-clasico-boton-apagado
  # 2. con los 4 de fábrica (#105): batería, refrigerante, consumo instantáneo y promedio
  go obd-barra:1 4
  todos a01
  [ "$(pref obd_bar)" = "true" ] && okk "obd_bar encendido" || falla "obd_bar=$(pref obd_bar)"
  go tema:claro 6
  for t in tema-gratis:1 tema-premium:faro tema-premium:cards tema-premium:mirage; do go "$t" 9; go inicio 5; shot "a02-claro-$(nombre $t)"; done
  go tema-gratis:1 7; go tema:oscuro 6
  # 3. unidades de EE. UU. (#115): °F, mph, mpg; y Reino Unido
  go pref:obd_units=us 6; go inicio 4; shot a03-clasico-us
  go tema-premium:cockpit 9; go inicio 4; shot a03-cockpit-us
  go obd-panel 4; shot a03-panel-us; back
  go obd-ajustes:obd_alerts 5; shot a03-alertas-us
  go obd-ajustes:obd_live 5; shot a03-datos-us
  go tema-gratis:1 7
  go pref:obd_units=uk 6; go inicio 4; shot a03-clasico-uk
  go pref:obd_units=metric 5
  # 4. otros datos (RPM y velocidad) y uno solo
  go pref:obd_bar_items=rpm,speed,fuel,load 5; go inicio 4; shot a04-clasico-otros
  go tema-premium:mirage 9; go inicio 4; shot a04-mirage-otros
  go pref:obd_bar_items=coolant 5; go inicio 4; shot a04-mirage-uno
  go tema-gratis:1 7; go pref:obd_bar_items= 5
  # 5. Ajustes de la barra
  go obd-ajustes:obd 5; adb shell input swipe 600 520 600 160 400; sleep 2; shot a05-ajustes-escaner
  go obd-ajustes:obd_bar 6; shot a05-ajustes-barra; adb shell input swipe 600 520 600 120 400; sleep 2; shot a05-ajustes-barra-b
  adb shell input swipe 600 520 600 120 400; sleep 2; shot a05-ajustes-barra-c
  go inicio 3
  # 6. el botón de la barra apaga y enciende los datos
  go obd-barra-boton 3; shot a06-boton-apaga
  [ "$(pref obd_bar)" = "false" ] && okk "el botón apaga los datos" || falla "botón: obd_bar=$(pref obd_bar)"
  go obd-barra-boton 3; shot a06-boton-enciende
  # 7. otros tamaños de pantalla: 1280x720, 1920x720 (ancha), 800x480 y vertical 600x1024
  for sz in 1280x720 1920x720 800x480 600x1024; do
    size $sz; go inicio 8
    for t in tema-gratis:1 tema-premium:faro tema-premium:cards tema-premium:carbono tema-premium:mirage; do go "$t" 9; go inicio 5; shot "a07-$sz-$(nombre $t)"; done
    go tema-gratis:1 7
  done
  size 600x1024; go tema-premium:mirage 9; go inicio 5; sleep 5; shot a08-vertical-mirage-turno; go tema-gratis:1 7
  size 1024x600; go inicio 6
  # 8. con el monitor apagado no hay botón ni datos
  go obd-off 6; go inicio 4; shot a09-monitor-apagado
fi

if part wifi; then
  export ELM_MODE=/tmp/elm-mode ELM_SPEED=/tmp/elm-speed ELM_LOG=$OUT/elm-log.jsonl
  echo multi > $ELM_MODE; echo 40 > $ELM_SPEED
  python3 .github/scripts/elm327sim.py > $OUT/elm-sim.txt 2>&1 &
  SIM=$!
  sleep 2
  fase() { echo "{\"t\": 0, \"c\": \"#FASE $1\", \"m\": \"$1\"}" >> $ELM_LOG; echo "── fase $1"; }
  ADDR=tcp:10.0.2.2:35000
  conecta() {  # cuántas conexiones hubo desde la última marca de fase
    python3 - "$ELM_LOG" "$1" <<'PY'
import json, sys
rows = [json.loads(l) for l in open(sys.argv[1]) if l.strip()]
start = max([i for i, r in enumerate(rows) if r["c"] == "#FASE " + sys.argv[2]] or [0])
after = rows[start:]
n = sum(1 for r in after if r["c"].startswith("CONECTA"))
cortes = sum(1 for r in after if r["c"] == "CORTA")
# las últimas 40 consultas: ¿de a un PID?
q = [r["c"] for r in after if r["c"].startswith("01")][-40:]
multi = sum(1 for c in q if len(c) > 5)
print(n, cortes, len(q), multi)
PY
  }
  # 1. escáner que se corta con la consulta de varios datos: debe quedar de a uno y no volver a cortarse
  go pref:obd_multi_bad= 2; go pref:obd_noreset= 2
  fase dropmulti; echo dropmulti > $ELM_MODE
  go obd-addr:$ADDR 70
  vivo dropmulti
  read N C Q M <<< "$(conecta dropmulti)"; echo "dropmulti: conexiones=$N cortes=$C consultas=$Q agrupadas=$M"
  [ "$(pref obd_multi_bad)" = "$ADDR" ] && okk "#137: recordó que este escáner se corta con varios datos" || falla "#137: obd_multi_bad=$(pref obd_multi_bad)"
  [ "$N" -le 3 ] && [ "$Q" -gt 10 ] && [ "$M" -eq 0 ] && okk "#137: lectura estable de a un dato ($N conexiones, $Q consultas)" \
    || falla "#137 dropmulti: conexiones=$N cortes=$C consultas=$Q agrupadas=$M"
  go obd-barra:1 3; go inicio 4; shot w01-dropmulti-barra
  go obd-off 5
  # 2. escáner que se corta con ATZ: debe conectarse sin reiniciarlo
  go pref:obd_multi_bad= 2
  fase dropz; echo dropz > $ELM_MODE
  go obd-addr:$ADDR 80
  vivo dropz
  read N C Q M <<< "$(conecta dropz)"; echo "dropz: conexiones=$N cortes=$C consultas=$Q agrupadas=$M"
  [ "$(pref obd_noreset)" = "$ADDR" ] && okk "#137: recordó no reiniciar este escáner (ATZ)" || falla "#137: obd_noreset=$(pref obd_noreset)"
  [ "$Q" -gt 10 ] && okk "#137: conectado sin ATZ ($N conexiones, $Q consultas)" || falla "#137 dropz: conexiones=$N consultas=$Q"
  go obd-ajustes:obd_adv 5; shot w02-avanzado-sin-reinicio; go inicio 3
  go obd-ajustes:obd_conn 5; shot w03-conexion; go inicio 3
  go obd-off 5
  # 3. el escáner normal sigue igual (lectura agrupada, sin cortes)
  go pref:obd_noreset= 2; go pref:obd_multi_bad= 2
  fase multi; echo multi > $ELM_MODE
  go obd-addr:$ADDR 45
  read N C Q M <<< "$(conecta multi)"; echo "multi: conexiones=$N cortes=$C consultas=$Q agrupadas=$M"
  [ "$N" -le 1 ] && [ "$M" -gt 0 ] && okk "escáner normal: una conexión y lectura agrupada" || falla "escáner normal: conexiones=$N agrupadas=$M"
  # 4. consumo promedio del viaje: con 40 km/h y el MAF simulado debe aparecer
  go obd-barra:1 3; go inicio 4; sleep 30; shot w04-promedio
  go obd-ajustes:obd_bar 5; adb shell input swipe 600 520 600 120 400; sleep 2; adb shell input swipe 600 520 600 120 400; sleep 2; shot w05-promedio-ajustes
  go inicio 3
  go obd-off 4
  kill $SIM 2>/dev/null
fi

kill $GEO 2>/dev/null; kill $LC 2>/dev/null
adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: (java|Caused|\tat com.stradaos)" | tail -60 > $OUT/logcat.txt
if grep -q "com.stradaos" $OUT/logcat.txt; then echo "CIERRE" > $OUT/CIERRES.txt; falla "la app se cerró (logcat.txt)"; fi
ls $OUT | head -200
echo "fallas: $FALLAS"
exit $FALLAS
