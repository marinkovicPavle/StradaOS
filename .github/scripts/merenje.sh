#!/bin/bash
# Merenje na Androidu 8.1, 1280x480, 1 GB: paljenje, memorija, procesor i iscrtavanje. $1 = apk, $2 = oznaka, $3 = izlaz
APK=$1; T=$2; OUT=$3; mkdir -p $OUT; R=$OUT/merenje-$T.txt; : > $R
P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main; N=$P/com.stradaos.launcher.NotifArt
say() { echo "$*" | tee -a $R; }
adb() { timeout 120 "$(which adb)" "$@"; }
cekaj() { adb wait-for-device; for i in $(seq 1 120); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
pid() { adb shell pidof $P | tr -d '\r'; }
# vreme procesora po nitima za N sekundi (1 tik = 10 ms), broj iscrtanih kadrova
cpu() { local p=$(pid) n=$1; adb shell dumpsys gfxinfo $P reset >/dev/null
  adb shell "cat /proc/$p/task/*/stat" | tr -d '\r' > a.txt; sleep $n; adb shell "cat /proc/$p/task/*/stat" | tr -d '\r' > b.txt
  python3 -I - "$2" $n <<'P' | tee -a $R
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
s=sum(t.values()); print('  CPU %-34s %5.1f%%  (%s)'%(sys.argv[1],s*1.0/n,', '.join('%s %.1f'%(k,v/n) for k,v in sorted(t.items(),key=lambda x:-x[1])[:7])))
P
  say "     kadrova: $(adb shell dumpsys gfxinfo $P | tr -d '\r' | grep -m1 'Total frames rendered' | sed 's/.*: //') za $n s"; }
mem() { say "  PSS $1: $(adb shell dumpsys meminfo $P | tr -d '\r' | awk '/Java Heap:/{j=$3}/Native Heap:/{n=$3}/Code:/{c=$2}/Graphics:/{g=$2}/Private Other:/{o=$3}/TOTAL:/{t=$2}END{printf "ukupno %d MB (java %d, native %d, kod %d, grafika %d, ostalo %d)",t/1024,j/1024,n/1024,c/1024,g/1024,o/1024}')"; }
voznja() { ( for i in $(seq 1 $1); do adb emu geo fix $(python3 -c "print(20.4573+$i*0.00016, 44.8125+$i*0.00006)") 90 8 27 >/dev/null 2>&1; sleep 1; done ) & }
adb uninstall $P >/dev/null 2>&1; adb install -r -g $APK 2>&1 | tail -1
adb shell settings put system screen_off_timeout 2147483647
adb emu geo fix 20.4573 44.8125 90 8 0 >/dev/null
go saltar 9; go idioma:sr 4; adb shell input keyevent 3; sleep 2
say "== $T"
for i in 1 2 3 4 5; do adb shell am force-stop $P; sleep 3; say "  hladan start: $(adb shell am start -W -n $M | tr -d '\r' | grep TotalTime)"; sleep 7; done
# gde ide vreme pri paljenju
adb shell am force-stop $P; sleep 2; adb shell rm -f /data/local/tmp/s.trace; adb shell am start -n $M --start-profiler /data/local/tmp/s.trace --sampling 1000 >/dev/null; sleep 12; adb shell am profile stop $P; sleep 3; adb pull /data/local/tmp/s.trace s-$T.trace >/dev/null 2>&1
adb shell am force-stop $P; adb shell am start -n $M >/dev/null; sleep 60
mem "početni ekran, stoji"; cpu 60 "početni ekran, stoji"
voznja 75; sleep 10; cpu 60 "vožnja sa mapom"; wait; mem "posle vožnje"
adb shell dumpsys meminfo $P | tr -d '\r' > $OUT/meminfo-$T.txt
adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 15; mem "u pozadini 15 s"; cpu 60 "u pozadini"; 
voznja 45; cpu 40 "u pozadini, vožnja"; wait
adb shell settings put secure enabled_accessibility_services $N; adb shell settings put secure accessibility_enabled 1; sleep 5; mem "u pozadini + pristupačnost"; say "  oom_score_adj uz pristupačnost: $(adb shell cat /proc/$(pid)/oom_score_adj | tr -d '\r')"; cpu 40 "u pozadini + pristupačnost"
adb shell am send-trim-memory $P RUNNING_CRITICAL; sleep 5; mem "posle trim"
adb shell settings put secure enabled_accessibility_services '""'; adb shell settings put secure accessibility_enabled 0; sleep 2; say "  oom_score_adj bez pristupačnosti: $(adb shell cat /proc/$(pid)/oom_score_adj | tr -d '\r')"
adb shell am start -n $M >/dev/null; sleep 5
for tema in arco; do go tema-premium:$tema 6; go "pref:car3d=true" 1; adb shell am force-stop $P; adb shell am start -n $M >/dev/null; sleep 30; mem "tema $tema + 3D auto"; cpu 40 "tema $tema + 3D auto"; done
adb logcat -b events -d | tr -d '\r' | grep -E "am_anr|am_low_memory|am_crash" | tail -5 | tee -a $R
D=$(find $ANDROID_HOME -name dmtracedump | head -1); say "dmtracedump: $D"
[ -n "$D" ] && [ -s s-$T.trace ] && $D -t 0 s-$T.trace 2>/dev/null | head -400 > $OUT/start-$T.txt
cp s-$T.trace $OUT/ 2>/dev/null; gzip -f $OUT/s-$T.trace 2>/dev/null; true
