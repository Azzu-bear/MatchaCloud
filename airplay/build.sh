#!/usr/bin/env bash
# Builds Matcha Cloud (the AirPlay speaker app) without Gradle: javac -> d8 -> aapt2 -> sign.
set -euo pipefail
cd "$(dirname "$0")"
source ../tools/android-env.sh
OUT=build
rm -rf $OUT && mkdir -p $OUT/classes $OUT/dex

[ -f res/drawable-nodpi/banner.png ] || java -Djava.awt.headless=true tools/Art.java res/drawable-nodpi ../tiles/icons

javac --release 8 -encoding UTF-8 -classpath "$JAR" -d $OUT/classes $(find src -name '*.java')
"$BT/d8" --min-api 22 --lib "$JAR" --output $OUT/dex $(find $OUT/classes -name '*.class')
"$BT/aapt2" compile --dir res -o $OUT/res.zip
"$BT/aapt2" link -o $OUT/unsigned.apk -I "$JAR" --manifest AndroidManifest.xml $OUT/res.zip
(cd $OUT/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:PITWALL_KS_PASS --out MatchaCloud.apk $OUT/aligned.apk
"$BT/apksigner" verify MatchaCloud.apk
ls -la MatchaCloud.apk
