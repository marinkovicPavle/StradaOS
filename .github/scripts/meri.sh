#!/bin/bash
# Merenje na Androidu 8.1, 1280x480, 1 GB. $1 = deo (start, mapa, arco), $2 = apk, $3 = oznaka, $4 = izlaz
DEO=$1; APK=$2; T=$3; OUT=$4; mkdir -p $OUT; R=$OUT/$DEO-$T.txt; : > $R
P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main; N=$P/com.stradaos.launcher.NotifArt
say() { echo "$*" | tee -a $R; }
adb() { timeout 200 "$(which adb)" "$@"; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
pid() { adb shell pidof $P | tr -d '\r'; }
shot() { adb exec-out screencap -p > $OUT/$DEO-$T-$1.png; }
cpu() { local p=$(pid) n=$1; adb shell dumpsys gfxinfo $P reset >/dev/null
  adb shell "cat /proc/$p/task/*/stat" | tr -d '\r' > a.txt; sleep $n; adb shell "cat /proc/$p/task/*/stat" | tr -d '\r' > b.txt
  local k=$(adb shell dumpsys gfxinfo $P | tr -d '\r' | awk '/Total frames rendered/{f=$NF}/Janky frames/{j=$3" "$4}/90th percentile/{p=$NF}END{print f" kadrova, sporih "j", 90% ispod "p}')
  python3 -I - "$2" $n "$k" <<'P' | tee -a $R
import re,sys
def rd(f):
    d={}
    for l in open(f):
        m=re.match(r'(\d+) \((.*)\) (.*)',l)
        if m:
            r=m.group(3).split(); d[m.group(1)]=(m.group(2),int(r[11])+int(r[12]))
    return d
a,b=rd('a.txt'),rd('b.txt'); n=float(sys.argv[2]); t={}
for k,(nm,v) in b.items():
    dv=v-a.get(k,(nm,0))[1]
    if dv>0: t[re.sub(r'\d+$','#',nm)]=t.get(re.sub(r'\d+$','#',nm),0)+dv
s=sum(t.values()); print('  CPU %-30s %5.1f%%  %s za %d s  (%s)'%(sys.argv[1],s*1.0/n,sys.argv[3],n,', '.join('%s %.1f'%(k,v/n) for k,v in sorted(t.items(),key=lambda x:-x[1])[:5])))
P
}
mem() { say "  PSS $1: $(adb shell dumpsys meminfo $P | tr -d '\r' | awk '/Java Heap:/{j=$3}/Native Heap:/{n=$3}/Code:/{c=$2}/Graphics:/{g=$2}/Private Other:/{o=$3}/TOTAL:/{t=$2}END{printf "ukupno %d MB (java %d, native %d, kod %d, grafika %d, ostalo %d)",t/1024,j/1024,n/1024,c/1024,g/1024,o/1024}')"; }
# GPS svake sekunde: vožnja, ili stajanje sa šumom od oko metra, kao pravi prijemnik
fix() { adb emu geo fix $1 $2 90 8 $3 >/dev/null 2>&1; }
voznja() { ( for i in $(seq 1 $1); do fix $(python3 -c "print(20.4573+$i*0.00016, 44.8125+$i*0.00006)") 27; sleep 1; done ) & }
stoji() { ( for i in $(seq 1 $1); do fix $(python3 -c "import random as r;print(${2:-20.4573}+r.uniform(-1,1)*1.2e-5, ${3:-44.8125}+r.uniform(-1,1)*0.9e-5)") 0; sleep 1; done ) & }
hladno() { local i; for i in 1 2 3 4 5 6; do adb shell input keyevent 3; sleep 1; adb shell am force-stop $P; sleep 4; adb logcat -c; adb logcat -b events -c
    say "  $1: $(adb shell am start -W -n $M | tr -d '\r' | grep TotalTime)"; sleep 6
    [ $i = 3 ] && { adb logcat -b events -v monotonic -d | tr -d '\r' | grep -E "am_proc_start|am_proc_bound|am_create_activity|am_restart_activity|am_on_resume|am_activity_launch_time|am_pause|am_on_paused" | cut -c1-140 | sed 's/^/      /' | head -14 | tee -a $R; }; done; }
prevod() { adb shell dumpsys package dexopt | tr -d '\r' | grep -A6 "\[$P\]" | head -7 | sed 's/^/    /' | tee -a $R; }

adb uninstall $P >/dev/null 2>&1; adb install -r -g $APK 2>&1 | tail -1
adb shell settings put system screen_off_timeout 2147483647
fix 20.4573 44.8125 0
go saltar 9; go idioma:sr 4; adb shell input keyevent 3; sleep 2
say "== $DEO / $T"

if [ $DEO = start ]; then
  prevod; hladno "hladan start"
  adb logcat -c; adb shell am start -n $M >/dev/null; sleep 150
  say "  posle 2,5 min na ekranu: $(adb logcat -d | tr -d '\r' | grep -m1 'prevod u mašinski kod' | sed 's/.*StradaOS: //')"; prevod
  hladno "hladan start posle toga"
  adb shell cmd package compile -m speed -f $P | tee -a $R; prevod; hladno "sa ručnim -m speed"
fi
if [ $DEO = mapa ]; then
  adb shell am force-stop $P; adb shell am start -n $M >/dev/null; stoji 125; sleep 55; shot 1-stoji; mem "početni ekran, stoji"; cpu 60 "stoji"; wait
  voznja 75; sleep 10; cpu 60 "vožnja"; shot 2-voznja; wait; sleep 3; shot 3-kraj-voznje; mem "posle vožnje"
  stoji 50 20.4693 44.817; sleep 5; cpu 40 "stoji posle vožnje"; wait; shot 4-stoji
  adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 12; mem "u pozadini 12 s"; sleep 25; mem "u pozadini 37 s"; cpu 40 "u pozadini"
  adb shell settings put secure enabled_accessibility_services $N; adb shell settings put secure accessibility_enabled 1; sleep 4
  adb shell am send-trim-memory $P RUNNING_CRITICAL; sleep 5; mem "posle trim"
  adb shell am start -n $M >/dev/null; sleep 1; shot 5-povratak-1s; sleep 4; shot 6-povratak-5s; mem "opet na ekranu"
  adb shell input tap 1247 25; sleep 3; shot 7-podesavanja; adb shell input keyevent 4
fi
if [ $DEO = arco ]; then
  go tema-premium:arco 6; go "pref:car3d=true" 1; adb shell am force-stop $P; adb shell am start -n $M >/dev/null; stoji 85; sleep 35; shot 1; mem "Arco + 3D auto"; cpu 45 "Arco, stoji"; wait
  voznja 60; sleep 10; cpu 45 "Arco, vožnja"; shot 2-voznja; wait; mem "Arco posle vožnje"
  go tema-premium:cristal 8; adb shell am force-stop $P; adb shell am start -n $M >/dev/null; stoji 65; sleep 25; shot 3-cristal; cpu 35 "Cristal, stoji"; wait
  voznja 45; sleep 8; cpu 35 "Cristal, vožnja"; shot 4-cristal-voznja; wait; mem "Cristal posle vožnje"
fi
adb logcat -b events -d | tr -d '\r' | grep -E "am_anr|am_crash" | tail -5 | tee -a $R
adb logcat -b crash -d | tr -d '\r' > c.txt; say "  padovi: $(grep -c 'FATAL EXCEPTION' c.txt)"; [ -s c.txt ] && head -60 c.txt > $OUT/$DEO-$T-pad.txt; true
