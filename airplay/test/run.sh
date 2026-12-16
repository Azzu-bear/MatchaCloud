#!/usr/bin/env bash
# Checks the ALAC decoder against Apple's own encoder (macOS afconvert). Prints PASS or FAIL.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
  JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home
fi
export PATH="$JAVA_HOME/bin:$PATH"
OUT=../out-test
rm -rf "$OUT" && mkdir -p "$OUT/classes"
javac -encoding UTF-8 -d "$OUT/classes" src/tv/pitwall/player/Alac.java test/AlacTest.java
java -cp "$OUT/classes" AlacTest "$OUT/work"
