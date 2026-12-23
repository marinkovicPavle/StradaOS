#!/bin/bash
# Android 8.1, 1280x480: crn ekran na dugme, kontakt i napon sa lažnim wwc2 provajderom
# crn.sh IZLAZ DEO: delovi (crn, napon, kontakt, carplay, proces) ne zavise jedan od drugog i idu uporedo, svaki na svom emulatoru
OUT=$1/$2; mkdir -p $OUT; R=$OUT/rezime.txt; : > $R; P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main; N=$P/com.stradaos.launcher.NotifArt
say() { echo "$*" | tee -a $R; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
top() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 mResumedActivity | sed 's/.*u0 //; s/ t[0-9]*}.*//'; }
shot() { adb exec-out screencap -p > $OUT/$1.png; }
svetlo() { adb exec-out screencap > /tmp/s.raw; python3 -c "
d=open('/tmp/s.raw','rb').read()[12:]; n=len(d)//4; r=d[0::4]; g=d[1::4]
print('CRN' if sum(r)+sum(g)<2*n else 'vidi se', round((sum(r)+sum(g))/(2*n),1))"; }
tap() { adb shell uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1; local b=$(adb shell cat /data/local/tmp/u.xml | tr '>' '\n' | grep -m1 "text=\"$1" | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/'); [ -z "$b" ] && { say "  (nema: $1)"; return 1; }; set -- $b; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 2; }
nadji() { for i in 1 2 3 4 5 6 7 8 9 10; do tap "$1" >/dev/null && { say "  dodir: $1"; return 0; }; adb shell input swipe 750 400 750 230 500; sleep 1; done; say "  (nema ni posle skrolovanja: $1)"; return 1; }
prov() { adb shell content call --uri content://com.wwc2.main.provider.logic --method $1 --arg "$2" >/dev/null; }
sig() { adb shell am broadcast -a com.android.wwc2.$1 >/dev/null; }
pref() { adb shell cat /data/data/$P/shared_prefs/launcher.xml | tr -d '\r' | grep "\"$1\"" | xargs; }
kadrovi() { adb shell dumpsys gfxinfo $P reset >/dev/null; for i in 1 2 3 4 5 6 7 8 9 10; do adb emu geo fix $(python3 -c "print(20.46+$K*0.0003)") 44.81 >/dev/null; K=$((K+1)); sleep 1; done; adb shell dumpsys gfxinfo $P | tr -d '\r' | grep "Total frames" | xargs; }
adb shell svc power stayon true; adb install -r -g proba.apk 2>&1 | tail -1 | tee -a $R
adb shell cmd notification allow_listener $P/com.stradaos.launcher.MediaListener
go saltar 9; go idioma:sr 4; go "pref:home_never=true" 3

lazni() { adb install -r $1.apk 2>&1 | tail -1 | tee -a $R; }
ponovo() { adb shell am force-stop $P; adb shell am start -n $M >/dev/null; sleep 9; }
pristup() { adb shell settings put secure enabled_accessibility_services $N; adb shell settings put secure accessibility_enabled 1; sleep 4; }
paljenje() { go "pref:boot_open=true" 2; go "pref:boot_music=true" 2; go "pref:music_app=s:com.wwc2.main/.X" 2; }
drugo() { adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 3; }
tasteri() { adb logcat -d -s LAZNI:I | grep -c "ACTION_DOWN"; }

case $2 in
crn)
go "pref:dock_2=s:fn:dark" 4; say "  $(pref dock_2)"; ponovo; shot 01-dugme; say "  pre: $(svetlo)"
K=0; say "  kadrova za 10 s, upaljen: $(kadrovi)"
tap "Ugasi ekran"; sleep 1; shot 02-crn-poruka; sleep 5; shot 03-crn; say "  posle dugmeta: $(svetlo)"
say "  kadrova za 10 s, crn: $(kadrovi)"
for k in 24 87 85; do adb shell input keyevent $k; done; sleep 4; say "  jačina, sledeća, pauza: $(svetlo)"
# dugme u traci je na istom mestu: dodir sme samo da upali ekran
adb shell input tap 440 440; sleep 3; say "  dodir: $(svetlo) · na ekranu: $(top)"; shot 04-posle-dodira
crn() { go oscuro 4; say "  crn: $(svetlo)"; }
crn; adb shell input keyevent 20; sleep 2; say "  strelica (točkić): $(svetlo)"
crn; adb shell input keyevent 4; sleep 2; say "  Nazad: $(svetlo)"
adb shell cmd package set-home-activity $P/com.stradaos.launcher.Home >/dev/null; crn; adb shell input keyevent 3; sleep 3; say "  Početak: $(svetlo)"
crn; adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 4; say "  druga aplikacija preko: $(svetlo)"; adb shell input keyevent 3; sleep 4; say "  povratak: $(svetlo)"
go ajustes:9 4; nadji "Ekran u mirovanju"; shot 05-podesavanja; nadji "Ugasi ekran"; sleep 5; say "  iz Podešavanja: $(svetlo)"; adb shell input tap 640 240; sleep 2; shot 06-posle-podesavanja
for t in arco cristal; do go tema-premium:$t 6; crn; adb shell input tap 640 240; sleep 3; say "  $t posle dodira: $(svetlo)"; shot 07-$t; done
go tema-premium: 5

;;
napon)
go ajustes:1 4; nadji "Proizvođač jedinice"; shot 00-jedinica-bez-wwc2
lazni wwc2; ponovo
go ajustes:1 4; nadji "Proizvođač jedinice"; adb shell input swipe 750 400 750 250 500; sleep 1; shot 10-oprema-wwc2; nadji "Napon akumulatora"; sleep 1; shot 11-napon-ukljucen
go inicio 3; shot 12-napon; prov set cur_voltage=141; sleep 2; shot 13-napon-141
prov tiho cur_voltage=119; sleep 12; shot 14-napon-119; prov set cur_voltage=0; sleep 2; shot 15-napon-neispravan; prov set cur_voltage=125; sleep 1

;;
kontakt)
lazni wwc2; ponovo; paljenje; pristup
adb logcat -c; drugo; prov set acc_status=false; sleep 5; prov set acc_status=true; sig wakeup; sleep 8
say "  verglanje (5 s bez kontakta): $(top) · ▶ poslato: $(tasteri)"
prov set acc_status=false; sig sleep; sleep 70; sig wakeup; sleep 1; prov set acc_status=true; sleep 9
say "  posle 70 s, signal pa acc: $(top) · ▶ poslato: $(tasteri) · $(pref boot_last_action)"; shot 20-paljenje
adb logcat -c; drugo; prov set acc_status=false; sleep 70; prov set acc_status=true; sleep 10
say "  posle 70 s, samo acc: $(top) · ▶ poslato: $(tasteri) · $(pref boot_last_action)"
go oscuro 4; say "  crn: $(svetlo)"; prov set acc_status=false; sleep 65; say "  ugašen kontakt: $(svetlo)"; prov set acc_status=true; sleep 6; say "  crn pa paljenje: $(svetlo)"
;;
carplay)
lazni wwc2; lazni zlink; ponovo; paljenje; pristup
ugasi_upali() { adb logcat -c; prov set acc_status=false; sleep 65; prov set acc_status=true; sleep 12; }
adb shell cmd notification disallow_listener $P/com.stradaos.launcher.MediaListener; sleep 2
go inicio 3; shot 30-pocetni; tap CarPlay; sleep 3; say "  otvoren iz StradaOS-a, bez pristupa obaveštenjima: $(top) · $(pref proj_open)"
ugasi_upali; say "  posle paljenja: $(top) · ▶ poslato: $(tasteri)"
prov set acc_status=false; sleep 4; adb shell "kill -9 \$(pidof $P)"; adb logcat -c; sleep 62; prov set acc_status=true; sleep 12; say "  posle paljenja, proces ugašen: $(top) · ▶ poslato: $(tasteri)"
adb shell am force-stop com.zjinnova.zlink; adb shell am start -n $M >/dev/null; sleep 5; say "  nazad u StradaOS: $(top) · proj_open: $(pref proj_open)"
drugo; ugasi_upali; say "  bez CarPlay-a posle toga: $(top) · ▶ poslato: $(tasteri)"
adb shell cmd notification allow_listener $P/com.stradaos.launcher.MediaListener; sleep 5
adb shell dumpsys notification | tr -d '\r' | grep -A3 "Live notification listeners" | xargs | tee -a $R
adb shell am start -n com.zjinnova.zlink/lazni.L\\\$CarPlay >/dev/null; sleep 5; say "  otvorio se sam, sa pristupom: $(top) · proj_open: $(pref proj_open)"
ugasi_upali; say "  posle paljenja: $(top) · ▶ poslato: $(tasteri)"
;;
proces)
lazni wwc2; ponovo; paljenje; pristup
say "── proces ugašen dok jedinica spava (sa pristupačnošću)"
drugo; prov set acc_status=false; sleep 5; adb shell "kill -9 \$(pidof $P)"; sleep 62; prov set acc_status=true; sig wakeup; sleep 9
say "  na ekranu: $(top) · $(pref boot_last_action)"
say "── isto bez pristupačnosti"
adb shell settings put secure accessibility_enabled 0; adb shell settings put secure enabled_accessibility_services '""'; adb shell cmd notification disallow_listener $P/com.stradaos.launcher.MediaListener; sleep 2
drugo; prov set acc_status=false; sig sleep; sleep 5; adb shell "kill -9 \$(pidof $P)"; sleep 62; prov set acc_status=true; sig wakeup; sleep 9
say "  na ekranu: $(top)"; adb logcat -d | grep -i "Background execution not allowed.*wwc2" | tail -2 | cut -c1-200 | tee -a $R
;;
esac
adb logcat -b crash -d | tr -d '\r' > $OUT/padovi.txt; say "padovi: $(grep -c 'FATAL EXCEPTION' $OUT/padovi.txt)"
