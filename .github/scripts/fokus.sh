#!/bin/bash
# Izgled selekcije: točkić (F1 napred, F2 nazad, F3 pritisak) kroz ekrane, slika posle svakog koraka
DEO=$1; OUT=$2; mkdir -p $OUT; R=$OUT/rezime-$DEO.txt; : > $R
P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main
say() { echo "$*" | tee -a $R; }
adb() { timeout 120 "$(which adb)" "$@"; }
shot() { adb exec-out screencap -p > x.png; convert x.png -quality 88 $OUT/$DEO-$1.jpg; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
k() { adb shell input keyevent "$@"; }
krug() { local n=$1 i; for i in $(seq 1 $2); do k 131; sleep 0.5; shot "$n-$(printf %02d $i)"; done; }
prefs() { adb shell am force-stop $P; sleep 1; adb shell cat /data/data/$P/shared_prefs/launcher.xml | tr -d '\r' > p.xml
  sed -i -E '/name="(rot_next|rot_prev|rot_ok|user_name|car_name|car_tag|accent|lang)"/d; s#</map>#<int name="rot_next" value="131" /><int name="rot_prev" value="132" /><int name="rot_ok" value="133" /><string name="user_name">Pavle</string><string name="car_name">W204</string><string name="car_tag">NS000AA</string><int name="accent" value="'$1'" /><string name="lang">en</string></map>#' p.xml
  adb push p.xml /data/local/tmp/p.xml >/dev/null; adb shell "cat /data/local/tmp/p.xml > /data/data/$P/shared_prefs/launcher.xml"; adb shell am start -n $M >/dev/null; sleep 8; }
adb install -r -g posle.apk 2>&1 | tail -1 | tee -a $R
adb emu geo fix 19.8335 45.2551 90 8 0; adb shell settings put system screen_off_timeout 2147483647
go saltar 9; prefs -14783001; go demo-aceite 3; go pista-demo 3; go "pref:car3d=true" 4
if [ $DEO = pocetni ]; then
  shot 0-bez; krug korak 26
  adb shell input tap 640 200; sleep 1; shot dodir-gasi
  k 131; sleep 0.05; k 131; sleep 0.05; k 131; k 131; sleep 1; shot brzo
  adb shell dumpsys gfxinfo $P reset >/dev/null; for i in $(seq 1 20); do k 131; done; sleep 1; adb shell dumpsys gfxinfo $P | tr -d '\r' | grep -E "Total frames|Janky|90th|95th" | tee -a $R
  shot posle-20
  go diseno:plegar 3; krug sklopljeno 16
fi
if [ $DEO = podesavanja ]; then
  go ajustes:5 3; shot izgled-0; krug izgled 24
  k 133; sleep 1.5; shot izgled-pritisak; k 131; sleep 0.6; shot izgled-posle-pritiska
  go ajustes:8 3; krug muzika 18; go ajustes:3 3; krug pocetni 18
fi
if [ $DEO = prozori ]; then
  go apps 3; k 131; go cajon 3; shot fioka-0; krug fioka 12; k 4; sleep 1
  go cajon-tamano 3; k 20; sleep 0.6; shot velicina-dole; krug velicina 6; k 4; sleep 1; k 4; sleep 1
  go menu-aceite 3; shot ulje-0; krug ulje 7; k 4; sleep 1
  go diag-reproductor 3; shot dijag-0; krug dijag 4; k 4; sleep 1
  go exportar-bt 3; shot izvoz-0; krug izvoz 5; k 4; sleep 1
  go nav-buscar 3; shot nav-0; krug nav 8; k 4; sleep 1; go clima 3; krug vreme 3; k 4
fi
case $DEO in tema-*)
  t=${DEO#tema-}
  if [ $t = svetla ]; then go tema:claro 5; else go tema-premium:$t 6; fi
  shot 0; krug korak 22;; esac
adb logcat -b crash -d | tr -d '\r' > $OUT/padovi-$DEO.txt; say "padovi: $(grep -c 'FATAL EXCEPTION' $OUT/padovi-$DEO.txt)"
