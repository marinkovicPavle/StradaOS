#!/bin/bash
# Android 8.1, 1280x480: da li pitanje „koji launcher" nestaje i da li se StradaOS sam otvara
APK=$1; OUT=$2; mkdir -p $OUT; R=$OUT/rezime.txt; : > $R
P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main; A=$P/com.stradaos.launcher.Home; N=$P/com.stradaos.launcher.NotifArt
say() { echo "$*" | tee -a $R; }
adb() { timeout 120 "$(which adb)" "$@"; }
cekaj() { adb wait-for-device; for i in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done; }
top() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 mResumedActivity | sed 's/.*u0 //; s/ t[0-9]*}.*//'; }
shot() { adb exec-out screencap -p > $OUT/$1.png; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-4}"; }
home() { adb shell input keyevent 3; sleep "${1:-4}"; }
dogadjaji() { adb logcat -b events -v epoch -d 2>/dev/null | tr -d '\r' | grep -E 'am_resume_activity|boot_progress_enable_screen|am_on_resume_called|sys_boot' ; }
# posle restarta: redosled šta je bilo na ekranu, u sekundama od paljenja
restart() {
  say "── restart: $1"
  adb reboot; sleep 5; cekaj; sleep ${2:-35}
  adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
  adb logcat -b all -v monotonic -d 2>/dev/null | tr -d '\r' | grep -E 'am_resume_activity|BOOT_COMPLETED.*stradaos|ResolverActivity.*Displayed|Displayed ' | grep -vE 'FallbackHome.*Displayed' | cut -c1-170 | head -20 | tee -a $R
  say "  na ekranu: $(top)"
}
cekaj; sleep 10; adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell input keyevent 82
adb shell wm size 1280x480; adb shell wm density 160; adb shell svc power stayon true; adb shell settings put system screen_off_timeout 1800000
adb install -r -g $APK 2>&1 | tail -1 | tee -a $R
go saltar 12; go idioma:sr 6
say "── 1. posle instalacije, Početak"; home; say "  $(top)"; shot 01-posle-instalacije
say "── 2. izabrano „Uvek\" za StradaOS"; adb shell cmd package set-home-activity $A | tee -a $R; home; say "  $(top)"
adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 3; home; say "  iz Podešavanja: $(top)"; sleep 8
restart "običan Android pamti „Uvek\"?" 30; home; say "  Početak: $(top)"
say "── 3. pojavi se novi launcher (kao što radi firmver)"
adb shell pm enable $P/com.stradaos.launcher.FakeHome | tee -a $R; sleep 2; home; say "  Početak: $(top)"; shot 03-pitanje
adb shell pm disable $P/com.stradaos.launcher.FakeHome >/dev/null; sleep 2; home; say "  novi je opet ugašen, Početak: $(top)"
restart "posle toga" 20; shot 03b-paljenje-pitanje
adb shell am start -n $M >/dev/null; sleep 14; say "  ponuda: $(top)"; shot 03c-ponuda
adb shell input keyevent 4; sleep 2
say "── 4. opcija uključena"; adb logcat -c; go bez-pitanja:1 5; adb logcat -d -s StradaOS:I | tr -d '\r' | sed 's/^.*StradaOS: //' | tee -a $R
home; say "  Početak bez pristupačnosti: $(top)"; shot 04-pocetak-bez-pristupacnosti
say "── 5. pristupačnost uključena"
adb shell settings put secure enabled_accessibility_services $N; adb shell settings put secure accessibility_enabled 1; sleep 4
adb shell am start -n $M >/dev/null; sleep 4
for t in a b c d; do
  [ $t = b ] && { adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 5; }
  [ $t = c ] && go ajustes:9 4
  adb logcat -b events -c; adb shell input keyevent 3; sleep 7
  say "  $t:"; adb logcat -b events -v monotonic -d | tr -d '\r' | grep am_resume_activity | cut -c1-140 | tee -a $R; say "     na ekranu: $(top)"
done
shot 05-pocetak
restart "opcija + pristupačnost" 35; shot 06-paljenje
home 6; say "  Početak: $(top)"
adb shell settings put secure enabled_accessibility_services '""'; adb shell settings put secure accessibility_enabled 0; sleep 2
restart "opcija bez pristupačnosti (samo BootReceiver)" 45; shot 07-paljenje-bez-pristupacnosti
say "── 8. dnevnik u aplikaciji"; adb logcat -c; go bez-pitanja:1 3; adb logcat -d -s StradaOS:I | tr -d '\r' | sed 's/^.*StradaOS: //' | tee -a $R
say "── 9. opcija isključena"; adb logcat -c; go bez-pitanja:0 4; adb logcat -d -s StradaOS:I | tr -d '\r' | sed 's/^.*StradaOS: //' | head -6 | tee -a $R
home; say "  Početak: $(top)"; adb shell input keyevent 4
say "── 10. izgled"
go inicio 3; shot 10-pocetni
go ajustes:9 4; for k in 1 2 3 4 5 6; do adb shell input swipe 800 420 800 120 400; sleep 1; shot 11-sistem-$k; done
go inicio 2; go tema-premium:arco 6; shot 12-arco; adb shell am start -n $M --es prueba "pref:car3d=true" >/dev/null; sleep 4
adb shell "run-as $P sed -i 's#<map>#<map><boolean name=\"car3d\" value=\"true\" />#' /data/data/$P/shared_prefs/launcher.xml"; adb shell am force-stop $P; adb shell am start -n $M >/dev/null; sleep 10; shot 13-arco-3d
go cajon 4; shot 14-aplikacije; adb shell input keyevent 4
for c in 1 3 5 7 8; do go ajustes:$c 4; shot 15-podesavanja-$c; done
adb logcat -b crash -d | tr -d '\r' > $OUT/padovi.txt; say "padovi: $(grep -c 'FATAL EXCEPTION' $OUT/padovi.txt)"
say "── 11. „Isključi StradaOS\""; go desactivar 6; say "  $(top)"; home; say "  Početak: $(top)"
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | tee -a $R
