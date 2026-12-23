#!/bin/bash
# Android 8.1: nova verzija preko stare, sa istim i sa drugim potpisom; šta ostaje od podešavanja
OUT=$1; R=$OUT/preko.txt; : > $R; P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main; N=$P/com.stradaos.launcher.NotifArt
say() { echo "$*" | tee -a $R; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
stanje() { say "  verzija: $(adb shell dumpsys package $P | tr -d '\r' | grep -m1 versionName | xargs)"
  say "  ime vozila: $(adb shell cat /data/data/$P/shared_prefs/launcher.xml | tr -d '\r' | grep '"car_name"' | xargs)"
  say "  pristupačnost: $(adb shell settings get secure enabled_accessibility_services | tr -d '\r') · servis radi: $(adb shell dumpsys accessibility | grep -c 'label=')"
  say "  launcheri: $(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | grep / | xargs)"; }
say "stara, nasumičan potpis: $(adb install -g stara.apk 2>&1 | tail -1)"
say "prva sa stalnim potpisom preko nje: $(adb install -r prva.apk 2>&1 | tail -1)"
adb uninstall $P >/dev/null; say "posle deinstalacije: $(adb install -g prva.apk 2>&1 | tail -1)"
go saltar 9; go idioma:sr 4; go "pref:car_name=Proba W204" 2; go bez-pitanja:1 2
adb shell settings put secure enabled_accessibility_services $N; adb shell settings put secure accessibility_enabled 1; sleep 4; stanje
say "druga preko prve, bez brisanja: $(adb install -r druga.apk 2>&1 | tail -1)"; sleep 5; stanje
adb shell input keyevent 3; sleep 6; say "  taster Home otvara: $(adb shell dumpsys activity activities | tr -d '\r' | grep -m1 mResumedActivity | xargs)"
adb exec-out screencap -p > $OUT/preko.png; adb logcat -b crash -d | grep -c "FATAL EXCEPTION" | sed 's/^/padovi: /' | tee -a $R; true
