#!/usr/bin/env bash
# Builds dist/ChessMemes.apk with plain SDK tools (no Gradle):
#   apt-get install android-sdk-platform-23 aapt dalvik-exchange zipalign apksigner
# The platform jar is only the compile API (23); the app targets SDK 34 and runs on Android 5.0+.
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
BT=/usr/lib/android-sdk/build-tools/debian
OUT=build
rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/classes" dist

aapt package -f -M AndroidManifest.xml -S res -A assets -I "$SDK" -J "$OUT/gen" \
  -F "$OUT/unsigned.apk" --min-sdk-version 21 --target-sdk-version 34 \
  --version-code 1 --version-name 1.0

javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$SDK" \
  -d "$OUT/classes" $(find src "$OUT/gen" -name '*.java')

"$BT/dx" --dex --min-sdk-version=21 --output="$OUT/classes.dex" "$OUT/classes"
(cd "$OUT" && aapt add unsigned.apk classes.dex >/dev/null)

zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias chessmemes \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Chess Memes Debug" >/dev/null 2>&1
fi
apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias chessmemes --out dist/ChessMemes.apk "$OUT/aligned.apk"
apksigner verify --print-certs dist/ChessMemes.apk | head -1
ls -l dist/ChessMemes.apk
