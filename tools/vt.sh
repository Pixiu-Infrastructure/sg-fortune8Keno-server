#!/usr/bin/env bash
# Fortune 8 Keno volume test (VT): builds the engine and runs vt.Fortune8VolumeTester
# against the production code path (start -> collect), with a seeded RNG in place of SG's.
#
#   bash tools/vt.sh --rtp 92 --picks 10 --rounds 10000000     # one job, quick check
#   bash tools/vt.sh --rounds 1000000000                       # full run: 86/89/92 x picks 2-10
#
# Options are listed in src/test/java/vt/Fortune8VolumeTester.java. Reports: target/vt/.
# Runs in Docker (maven:3.9-eclipse-temurin-21, same as local-test.sh). With Java 21 and
# Maven installed, NATIVE=1 runs it directly, which is faster on a Mac.
set -euo pipefail
cd "$(dirname "$0")/.."

COMMIT="$(git rev-parse --short HEAD)"
git diff --quiet HEAD -- src/main || COMMIT="$COMMIT-dirty"

BUILD='mvn -B -q -DskipTests test-compile dependency:build-classpath -Dmdep.outputFile=target/vt-classpath.txt'
RUN='java -Xmx2g -cp "target/test-classes:target/classes:$(cat target/vt-classpath.txt)" vt.Fortune8VolumeTester --commit "$VT_COMMIT" "$@"'

if [ -n "${NATIVE:-}" ]; then
  VT_COMMIT="$COMMIT" bash -c "$BUILD && $RUN" vt "$@"
else
  docker run --rm -v "$PWD":/app -v "$HOME/.m2":/root/.m2 -w /app -e VT_COMMIT="$COMMIT" \
    maven:3.9-eclipse-temurin-21 bash -c "$BUILD && $RUN" vt "$@"
fi
