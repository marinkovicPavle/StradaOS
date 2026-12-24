#!/bin/bash
# Mapa: oštrina, praćenje kola, rad bez interneta i potrošnja. $1 = pre|posle, $2 = izlaz
T=$1; OUT=$2; mkdir -p $OUT; R=$OUT/rezime-karta-$T.txt; : > $R
P=com.stradaos.launcher.debug; M=$P/com.stradaos.launcher.Main
say() { echo "$*" | tee -a $R; }
adb() { timeout 120 "$(which adb)" "$@"; }
shot() { adb exec-out screencap -p > $OUT/karta-$T-$1.png; }
go() { adb shell am start -n $M --es prueba "$1" >/dev/null 2>&1; sleep "${2:-3}"; }
pid() { adb shell pidof $P | tr -d '\r'; }
source <(sed -n '/^cpu() /,/^}/p' .github/scripts/meri.sh)
# položaj: širina dužina čvorovi smer (NMEA, jer „geo fix" nema smer)
gps() { local s=$(python3 - $1 $2 $3 $4 <<'P'
import sys
la,lo,v,b=map(float,sys.argv[1:])
f=lambda x,w:"%0*d%07.4f"%(w,int(x),(x-int(x))*60)
s="GPRMC,120000,A,%s,N,%s,E,%05.1f,%05.1f,241226,,,A"%(f(la,2),f(lo,3),v,b%360)
c=0
for ch in s: c^=ord(ch)
print("$%s*%02X"%(s,c))
P
); adb emu geo nmea "$s" 2>&1 | grep -v OK; }
drzi() { local i; for i in $(seq 1 $1); do gps $2 $3 $4 $5; sleep 1; done; }
dugme() { adb shell uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/u.xml | tr '>' '\n' | grep -m1 'content-desc="Map points"' | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/'; }
pref() { adb shell cat /data/data/$P/shared_prefs/launcher.xml | tr -d '\r' | grep -E '"(map_heading|map_car_pos|map_tilt|last_br|last_lat|last_lon)"' | sed 's/^/    /' | tee -a $R; }
[ $T = pre ] && curl -sL -o posle.apk https://github.com/marinkovicPavle/StradaOS/releases/download/w204-najnovija/StradaOS-W204.apk
adb install -r -g posle.apk 2>&1 | tail -1 | tee -a $R
adb shell settings put system screen_off_timeout 2147483647
LA=45.2551; LO=19.8335
gps $LA $LO 0 0; go saltar 9; go "pref:accent=-14783001" 2; adb shell am force-stop $P; adb shell am start -n $M >/dev/null; sleep 8
say "== prvo pokretanje"; pref
drzi 12 $LA $LO 12 25; shot 1-voznja-podrazumevano
if [ $T = posle ]; then
  b=$(dugme); say "dugme: $b"; set -- $b
  for n in 2-dodir 3-dodir 4-dodir; do adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 1; shot $n-poruka; drzi 6 $LA $LO 12 25; shot $n; pref; done
fi
go rumbo:0 4; drzi 10 $LA $LO 12 25; shot 5-sever; drzi 8 45.2530 19.8400 30 90; shot 6-sever-55
go estilo-mapa:1,1 5; drzi 6 $LA $LO 12 25; shot 7-cist; go estilo-mapa:0,0 5
say "== bez interneta"
drzi 14 45.2480 19.8300 50 90; shot 8-nivo16-sa-netom
adb shell svc wifi disable; adb shell svc data disable; sleep 3
drzi 6 45.2465 19.8318 0 0; shot 9-bez-neta-6s; drzi 20 45.2465 19.8318 0 0; shot 9-bez-neta-26s
adb shell svc wifi enable; adb shell svc data enable; drzi 40 45.2465 19.8318 0 0; shot 9-net-se-vratio-40s
if [ $T = posle ]; then
  say "== parkiran, pa ponovo upaljen"; go rumbo:1 5; drzi 8 45.2520 19.8450 25 135; drzi 4 45.2519 19.8452 0 0; pref
  adb shell am force-stop $P; sleep 2; adb shell am start -n $M >/dev/null; sleep 9; shot 10-posle-paljenja
fi
say "== potrošnja u vožnji"
voz() { ( for i in $(seq 1 $1); do gps $(python3 -c "import math;i=$i;print(44.8125+i*0.00006, 20.4573+i*0.00016, 28, 62+25*math.sin(i/3))"); sleep 1; done ) & }
for m in sever smer 3d; do
  [ $m = sever ] && go rumbo:0 4; [ $m = smer ] && go rumbo:1 4; [ $m = 3d ] && go mapa-3d:1 3
  voz 62; sleep 14; cpu 40 "vožnja, $m"; shot 11-voznja-$m; wait
done
go mapa-3d:0 2
adb logcat -b crash -d | tr -d '\r' > c.txt; say "padovi: $(grep -c 'FATAL EXCEPTION' c.txt)"; [ -s c.txt ] && head -60 c.txt > $OUT/karta-$T-pad.txt; true
