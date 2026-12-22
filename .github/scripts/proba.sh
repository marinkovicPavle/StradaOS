#!/bin/bash
# Android 8.1, 1280x480: da li pitanje „koji launcher" nestaje i da li se StradaOS sam otvara
DEO=$1; OUT=$2; mkdir -p $OUT; R=$OUT/rezime-$DEO.txt; : > $R
P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main; A=$P/com.stradaos.launcher.Home; N=$P/com.stradaos.launcher.NotifArt
say() { echo "$*" | tee -a $R; }
adb() { timeout 120 "$(which adb)" "$@"; }
cekaj() { adb wait-for-device; for i in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done; }
top() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 mResumedActivity | sed 's/.*u0 //; s/ t[0-9]*}.*//'; }
shot() { adb exec-out screencap -p > $OUT/$1.png; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
home() { adb shell input keyevent 3; sleep "${1:-3}"; }
tap() { adb shell uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1; local b=$(adb shell cat /data/local/tmp/u.xml | tr '>' '\n' | grep -m1 "text=\"$1\"" | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/'); [ -z "$b" ] && { say "  (nema: $1)"; return 1; }; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 2; }
pristup() { adb shell settings put secure enabled_accessibility_services $N; adb shell settings put secure accessibility_enabled 1; sleep 3; }
restart() {
  say "── restart: $1"; adb reboot; sleep 5; cekaj; sleep ${2:-20}; adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
  adb logcat -b all -v monotonic -d 2>/dev/null | tr -d '\r' | grep -E 'am_resume_activity|Displayed ' | cut -c1-150 | head -12 | tee -a $R
  say "  na ekranu: $(top)"
}
cekaj; sleep 5; adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell input keyevent 82
adb shell wm size 1280x480; adb shell wm density 160; adb shell svc power stayon true
adb install -r -g proba.apk 2>&1 | tail -1 | tee -a $R
go saltar 9; go idioma:sr 4

if [ $DEO = 1 ]; then
  go bez-pitanja:1 2; pristup; adb shell am start -n $M >/dev/null; sleep 3
  for t in "sa početnog" "iz Podešavanja Androida" "iz Podešavanja StradaOS-a" "dvaput zaredom"; do
    case "$t" in iz*Androida) adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 4;; iz*StradaOS-a) go ajustes:9 3;; esac
    adb logcat -b events -c; [ "$t" = "dvaput zaredom" ] && { adb shell input keyevent 3; sleep 2; }
    adb shell input keyevent 3; sleep 7
    say "  Početak $t:"; adb logcat -b events -v monotonic -d | tr -d '\r' | grep -E 'am_resume_activity|am_focused_stack' | cut -c1-130 | tee -a $R; say "     na ekranu: $(top)"
    shot "1-pocetak-$(echo $t | tr -d ' ')"
  done
  # fabrički launcher otvoren namerno iz StradaOS-a mora da ostane
  restart "opcija + pristupačnost" 25; shot 1-paljenje
  adb logcat -b events -c; home 6; adb logcat -b events -v monotonic -d | tr -d '\r' | grep am_resume_activity | cut -c1-130 | tee -a $R; say "  Početak posle restarta: $(top)"
fi
if [ $DEO = 2 ]; then
  go "pref:home_never=" 1; adb shell cmd package set-home-activity $A >/dev/null; home 9
  adb shell pm enable $P/com.stradaos.launcher.FakeHome >/dev/null; adb shell pm disable $P/com.stradaos.launcher.FakeHome >/dev/null
  restart "ekran zaboravio Uvek" 12; shot 2-a-pitanje
  adb shell am start -n $M >/dev/null; sleep 9; shot 2-b-ponuda
  tap "Vidi kako"; shot 2-c-objasnjenje; tap "Uključi"; shot 2-d-pristupacnost; say "  posle uključivanja, launcheri:"
  adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | grep / | tee -a $R
  tap "Otvori Pristupačnost"; say "  $(top)"; shot 2-e-android-pristupacnost
  go ajustes:9 3; adb shell input swipe 800 420 800 200 300; sleep 1; shot 2-f-podesavanja
  say "── uz original"; go bez-pitanja:0 2; adb install -r -g original.apk 2>&1 | tail -1 | tee -a $R
  go ajustes:9 3; tap "Bez pitanja koji launcher"; tap "Uključi"; shot 2-g-druga-verzija
  home; say "  Početak dok je i original tu: $(top)"
  adb uninstall com.stradaos.launcher | tee -a $R; home; say "  Početak bez originala: $(top)"
fi
if [ $DEO = 3 ]; then
  shot 3-pocetni; go tema-premium:arco 5; go "pref:car3d=true" 1; adb shell am force-stop $P; adb shell am start -n $M >/dev/null; sleep 8; shot 3-arco
  for c in 1 3 4 5 6 7 8 9 11; do go ajustes:$c 3; shot 3-podesavanja-$c; [ $c = 7 ] && for k in 1 2 3 4; do adb shell input swipe 800 420 800 100 300; sleep 1; shot 3-mapa-$k; done; done
  go idioma:sr-Cyrl 4; for c in 5 9 11; do go ajustes:$c 3; shot 3-cirilica-$c; done; go inicio 2; shot 3-cirilica
fi
if [ $DEO = 4 ]; then
  O=com.stradaos.launcher; OM=$O/com.stradaos.launcher.Main
  tapc() { adb shell uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1; local b=$(adb shell cat /data/local/tmp/u.xml | tr '>' '\n' | grep -m1 "text=\"$1" | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/'); [ -z "$b" ] && { say "  (nema: $1)"; return 1; }; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 3; }
  nadji() { for i in 1 2 3 4 5 6 7 8; do tapc "$1" >/dev/null && { say "  dodir: $1"; return 0; }; adb shell input swipe 750 400 750 200 600; sleep 1; done; say "  (nema ni posle skrolovanja: $1)"; return 1; }
  pref() { adb shell cat /data/data/$1/shared_prefs/launcher.xml | tr -d '\r' | grep "\"$2\"" | sed 's/^ *//'; }
  say "── original: podešavanja i rezervna kopija"
  adb install -r -g original.apk 2>&1 | tail -1 | tee -a $R
  adb shell am start -n $OM >/dev/null; sleep 10; adb shell am force-stop $O; sleep 1
  adb shell cat /data/data/$O/shared_prefs/launcher.xml > orig.xml
  sed -i -E '/name="(setup_done|home_never|lang|car_name)"/d; s#</map>#<boolean name="setup_done" value="true" /><boolean name="home_never" value="true" /><string name="lang">sr</string><string name="car_name">Proba W204</string></map>#' orig.xml
  adb push orig.xml /data/local/tmp/orig.xml >/dev/null; adb shell "cat /data/local/tmp/orig.xml > /data/data/$O/shared_prefs/launcher.xml"
  adb shell am start -n $OM >/dev/null; sleep 9; shot 4-0-original; nadji "Podešavanja"; nadji "Sistem\""; nadji "Sačuvaj rezervnu kopiju"; shot 4-a-kopija; nadji "Memorija ekrana"; shot 4-b-sacuvano
  say "  original: $(pref $O car_name)"; adb shell ls -l /sdcard/StradaOS | tee -a $R
  say "── Prueba: vraćanje kopije"
  say "  pre: $(pref $P car_name)"; go copia-restaurar 6; shot 4-c-izbor; tapc "[^\"]*StradaOS 2\."; shot 4-d-potvrda; tapc "Vrati\""; sleep 4; shot 4-e-vraceno
  say "  posle: $(pref $P car_name)"
  say "── opcija dok je i original tu"
  go ajustes:9 4; nadji "Bez pitanja koji launcher"; shot 4-f-podesavanja; tapc "Uključi"; shot 4-g-druga-verzija; tapc "Razumem"; shot 4-h-posle
  pristup; home 6; say "  Početak dok je i original tu: $(top)"; shot 4-i-pocetak-oba
  say "── original deinstaliran"; adb uninstall $O | tee -a $R; adb shell ls /sdcard/StradaOS | tee -a $R
  adb shell am start -n $M >/dev/null; sleep 5; home 6; say "  Početak: $(top)"
  restart "samo Prueba, opcija + pristupačnost" 25; shot 4-j-paljenje; home 6; say "  Početak posle restarta: $(top)"
fi
adb logcat -b crash -d | tr -d '\r' > $OUT/padovi-$DEO.txt; say "padovi: $(grep -c 'FATAL EXCEPTION' $OUT/padovi-$DEO.txt)"
