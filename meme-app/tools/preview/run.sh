#!/usr/bin/env bash
# Renders frames of every scene on the desktop JVM (no emulator): the real scene code is
# compiled against a tiny Java2D stand-in for android.graphics. Output: build/preview/*.png
# Needs: ./build.sh run once (for build/gen/R.java) and org.json (downloaded here).
set -euo pipefail
cd "$(dirname "$0")/../.."
P=build/preview; mkdir -p $P/cls
[ -f $P/json.jar ] || curl -sSf -o $P/json.jar https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
javac -nowarn -encoding UTF-8 -cp $P/json.jar -d $P/cls $(find tools/preview/fake-android -name '*.java') build/gen/R.java \
  $(ls src/com/trick/chessmemes/*.java | grep -v -E 'Activity|StageView') tools/preview/RenderTest.java tools/preview/EndTest.java tools/preview/PlayTest.java
for main in RenderTest EndTest PlayTest; do
  java -Djava.awt.headless=true -Dout.dir=$P/shots -Dapp.dir=. -Dfiles.dir=$P/files -cp $P/cls:$P/json.jar $main
done
ls $P/shots
