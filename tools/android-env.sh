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
if [ -f "$KEYSTORE" ]; then
  # The real key's password is never in the repo: PITWALL_KS_PASS if set, else the macOS
  # Keychain item "matchacloud-signing". To store it there:
  #   security add-generic-password -a "$USER" -s matchacloud-signing -w
  if [ -z "${PITWALL_KS_PASS:-}" ]; then
    PITWALL_KS_PASS=$(security find-generic-password -a "$USER" -s matchacloud-signing -w 2>/dev/null || true)
  fi
  [ -n "${PITWALL_KS_PASS:-}" ] || {
    echo "Found $KEYSTORE but not its password: set PITWALL_KS_PASS or add the Keychain item matchacloud-signing." >&2
    exit 1
  }
else
  KEYSTORE=$REPO_ROOT/tiles/debug.keystore
  PITWALL_KS_PASS=android
  if [ ! -f "$KEYSTORE" ]; then
    echo "No tiles/pitwall.keystore: making a throwaway signing key in tiles/debug.keystore." >&2
    PITWALL_KS_PASS=$PITWALL_KS_PASS keytool -genkeypair -keystore "$KEYSTORE" \
      -storepass:env PITWALL_KS_PASS -keypass:env PITWALL_KS_PASS \
      -alias debug -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=Matcha Cloud debug build" >/dev/null 2>&1
  fi
  echo "Signing with the throwaway key: an app already installed with a different key must be uninstalled first." >&2
fi
# apksigner reads it from the environment (--ks-pass env:...), so it never appears in a command line
export PITWALL_KS_PASS
