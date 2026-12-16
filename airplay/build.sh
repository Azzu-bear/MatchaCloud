#!/usr/bin/env bash
# Builds Matcha Cloud (the AirPlay speaker app) without Gradle: javac -> d8 -> aapt2 -> sign.
set -euo pipefail
cd "$(dirname "$0")"
JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home
export PATH=$JAVA_HOME/bin:$PATH
SDK=$(brew --prefix)/share/android-commandlinetools
BT=$SDK/build-tools/34.0.0
JAR=$SDK/platforms/android-34/android.jar
OUT=build
rm -rf $OUT && mkdir -p $OUT/classes $OUT/dex

[ -f res/drawable-nodpi/banner.png ] || java -Djava.awt.headless=true tools/Art.java res/drawable-nodpi ../tiles/icons

javac --release 8 -encoding UTF-8 -classpath "$JAR" -d $OUT/classes $(find src -name '*.java')
"$BT/d8" --min-api 22 --lib "$JAR" --output $OUT/dex $(find $OUT/classes -name '*.class')
"$BT/aapt2" compile --dir res -o $OUT/res.zip
"$BT/aapt2" link -o $OUT/unsigned.apk -I "$JAR" --manifest AndroidManifest.xml $OUT/res.zip
(cd $OUT/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk
[ -f ../tiles/pitwall.keystore ]
"$BT/apksigner" sign --ks ../tiles/pitwall.keystore --ks-pass pass:pitwall --out MatchaCloud.apk $OUT/aligned.apk
"$BT/apksigner" verify MatchaCloud.apk
ls -la MatchaCloud.apk
