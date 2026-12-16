# Shared setup for airplay/build.sh and tiles/build.sh. Source it; don't run it.
#
# Finds Java 17 and the Android SDK: an existing JAVA_HOME / ANDROID_HOME (as on CI runners)
# wins, otherwise Homebrew's openjdk@17 and android-commandlinetools.
#
# Picks the signing key. The real key is tiles/pitwall.keystore, kept out of git; installed apps
# only accept updates signed with the same key. Without it, a throwaway key is made once in
# tiles/debug.keystore, so a fresh clone still builds an installable APK.

REPO_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)

if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
  JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home
fi
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$(brew --prefix)/share/android-commandlinetools}}
BT=$SDK/build-tools/34.0.0
JAR=$SDK/platforms/android-34/android.jar
for need in "$BT/apksigner" "$JAR"; do
  [ -e "$need" ] || { echo "Missing $need. Install with: sdkmanager \"build-tools;34.0.0\" \"platforms;android-34\"" >&2; exit 1; }
done

KEYSTORE=${PITWALL_KEYSTORE:-$REPO_ROOT/tiles/pitwall.keystore}
KS_PASS=${PITWALL_KS_PASS:-pitwall}
if [ ! -f "$KEYSTORE" ]; then
  KEYSTORE=$REPO_ROOT/tiles/debug.keystore
  KS_PASS=android
  if [ ! -f "$KEYSTORE" ]; then
    echo "No tiles/pitwall.keystore: making a throwaway signing key in tiles/debug.keystore." >&2
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" \
      -alias debug -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Matcha Cloud debug build" >/dev/null 2>&1
  fi
  echo "Signing with the throwaway key: an app already installed with a different key must be uninstalled first." >&2
fi
