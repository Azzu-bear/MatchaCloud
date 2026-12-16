#!/usr/bin/env bash
# Checks the ALAC decoder against a file Apple's own encoder (macOS afconvert) made. Prints PASS or FAIL.
# Runs anywhere with Java 17. On a Mac, ./test/run.sh --regen re-encodes the committed reference first.
set -euo pipefail
cd "$(dirname "$0")/.."
if { [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; } && command -v brew >/dev/null; then
  JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home
fi
export PATH="$JAVA_HOME/bin:$PATH"
OUT=../out-test
rm -rf "$OUT" && mkdir -p "$OUT/classes"
javac -encoding UTF-8 -d "$OUT/classes" src/tv/pitwall/player/Alac.java test/AlacTest.java
java -cp "$OUT/classes" AlacTest "$OUT/work" test/fixtures/alac-reference.caf "$@"
