#!/bin/bash
# build.sh wwc2|zlink SALIDA.apk
set -e
D=$(cd "$(dirname "$0")" && pwd); SDK=${ANDROID_HOME:-$ANDROID_SDK_ROOT}; BT=$(ls -d $SDK/build-tools/* | sort -V | tail -1)
JAR=$(ls -d $SDK/platforms/android-3[0-5] | sort -V | tail -1)/android.jar; W=$(mktemp -d); mkdir -p $W/c $W/dex
javac -source 8 -target 8 -nowarn -bootclasspath $JAR -d $W/c $D/L.java
$BT/d8 --min-api 26 --lib $JAR --output $W/dex $(find $W/c -name '*.class')
$BT/aapt2 link -o $W/a.apk -I $JAR --manifest $D/$1.xml
(cd $W/dex && zip -q $W/a.apk classes.dex)
keytool -genkeypair -keystore $W/k.jks -storepass lazniapk -keypass lazniapk -alias a -keyalg RSA -keysize 2048 -validity 3650 -dname CN=lazni 2>/dev/null
$BT/zipalign -f 4 $W/a.apk $W/b.apk
$BT/apksigner sign --ks $W/k.jks --ks-pass pass:lazniapk --out "$2" $W/b.apk
