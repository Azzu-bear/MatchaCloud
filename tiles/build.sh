#!/usr/bin/env bash
# Draws the Glass tiles and packs them into the "Pit Wall Tiles" icon pack (tv.pitwall.tiles).
# Put each app's icon in icons/ first (other apps' icons are not in git); apps without one
# get a tile with no picture.
set -euo pipefail
cd "$(dirname "$0")"
source ../tools/android-env.sh
java -Djava.awt.headless=true Glass.java icons glass
cp glass/*.png pack/res/drawable-nodpi/
rm -rf build && mkdir -p build
"$BT/aapt2" compile --dir pack/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$JAR" --manifest pack/AndroidManifest.xml build/res.zip
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:PITWALL_KS_PASS --out PitWallTiles.apk build/aligned.apk
ls -la PitWallTiles.apk
