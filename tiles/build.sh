#!/usr/bin/env bash
# Draws the Glass tiles and packs them into the "Pit Wall Tiles" icon pack (tv.pitwall.tiles).
# Needs openjdk@17 and android-commandlinetools (build-tools 34.0.0, platform 34) from Homebrew,
# and pitwall.keystore next to this script (not in git).
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home
SDK=$(brew --prefix)/share/android-commandlinetools
BT=$SDK/build-tools/34.0.0
"$JAVA_HOME/bin/java" -Djava.awt.headless=true Glass.java icons glass
cp glass/*.png pack/res/drawable-nodpi/
rm -rf build && mkdir -p build
"$BT/aapt2" compile --dir pack/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$SDK/platforms/android-34/android.jar" --manifest pack/AndroidManifest.xml build/res.zip
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks pitwall.keystore --ks-pass pass:pitwall --out PitWallTiles.apk build/aligned.apk
ls -la PitWallTiles.apk
