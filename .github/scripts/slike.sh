#!/bin/bash
# slike.sh IZLAZ teme|podesavanja: slike ekrana za pregled, podešeno kao W204 jedinica
OUT=$1/$2; mkdir -p $OUT; R=$OUT/rezime.txt; : > $R; P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main
say() { echo "$*" | tee -a $R; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
shot() { adb exec-out screencap -p > $OUT/$1.png; }
tap() { adb shell uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1; local b=$(adb shell cat /data/local/tmp/u.xml | tr '>' '\n' | grep -m1 "text=\"$1" | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/'); [ -z "$b" ] && { say "  (nema: $1)"; return 1; }; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 2; }
nadji() { for i in 1 2 3 4 5 6 7 8 9 10; do adb shell uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/u.xml | grep -q "text=\"$1" && return 0; adb shell input swipe 750 400 750 230 500; sleep 1; done; say "  (nema ni posle skrolovanja: $1)"; return 1; }
# Ulica kralja Milana, oko 50 km/h (27 čvorova)
vozi() { while :; do for k in $(seq 0 65) $(seq 65 -1 0); do adb emu geo fix $(python3 -c "print(20.4622+$k*0.0000575, 44.8112-$k*0.000123)") 100 8 27 >/dev/null 2>&1; sleep 0.9; done; done; }
adb shell settings put system time_12_24 24; adb shell service call alarm 3 s16 Europe/Belgrade >/dev/null; adb shell svc power stayon true
adb install -r -g proba.apk 2>&1 | tail -1 | tee -a $R; for a in wwc2 zlink aimp; do adb install -r $a.apk 2>&1 | tail -1 | tee -a $R; done
adb shell content call --uri content://com.wwc2.main.provider.logic --method set --arg cur_voltage=141 >/dev/null
adb emu geo fix 20.4622 44.8112 100 8 0 >/dev/null
go saltar 9; go idioma:sr 4
for p in home_never=true speed_unit=s:kmh maint_unit=s:km car3d=true wwc2_volt=true dock_3=s:fn:dark dark_seen=true; do go "pref:$p" 2; done
adb shell cmd notification allow_listener $P/com.stradaos.launcher.MediaListener
adb shell am force-stop $P; adb shell am start -n com.aimp.player/lazni.L\\\$Plejer >/dev/null; sleep 4; adb shell am start -n $M >/dev/null; sleep 10
case $2 in
teme)
vozi & V=$!
sleep 25; go inicio 6; shot klasicna
for t in arco aurora cobalto; do go tema-premium:$t 14; shot $t; done
go tema-premium: 6; kill $V
;;
podesavanja)
go inicio 5
adb shell input swipe 640 400 640 400 1200; sleep 2; shot dugme-1; tap "Promeni aplikaciju"; shot dugme-2; tap "★"; shot dugme-3; nadji "Ugasi ekran"; shot dugme-4; tap "Ugasi ekran"; sleep 3; shot dugme-5
go "pref:dark_seen=" 2; go oscuro 2; shot crn-ekran; adb shell input tap 640 200; sleep 2
go ajustes:9 4; nadji "Ugasi ekran"; adb shell input swipe 750 400 750 330 500; sleep 1; shot podesavanja-sistem
go ajustes:1 4; nadji "Trenutno očitavanje"; adb shell input swipe 750 400 750 330 500; sleep 1; shot podesavanja-vozilo
go inicio 3; go reposo 5; shot mirovanje
;;
esac
adb logcat -b crash -d | tr -d '\r' > $OUT/padovi.txt; say "padovi: $(grep -c 'FATAL EXCEPTION' $OUT/padovi.txt)"
