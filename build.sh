#!/usr/bin/env bash
# Builds a signed release APK with the plain Android SDK tools (no Gradle needed).
set -euo pipefail
APP="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/sdk}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
JDK="${JAVA_HOME:-$HOME/jdk17}"
KOTLINC="${KOTLINC:-$HOME/kotlinc/bin/kotlinc}"
STDLIB="${KOTLIN_STDLIB:-$HOME/kotlinc/lib/kotlin-stdlib.jar}"
MAIN="$APP/app/src/main"
OUT="$APP/build"
VERSION_CODE="${VERSION_CODE:-11}"
VERSION_NAME="${VERSION_NAME:-1.1.0}"
KEYSTORE="${KEYSTORE:-$APP/keystore/qwenchat-release.jks}"
KEYSTORE_PASS_FILE="${KEYSTORE_PASS_FILE:-$APP/keystore/password.txt}"
export PATH="$JDK/bin:$PATH"

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "[1/7] resources"
"$BT/aapt2" compile --dir "$MAIN/res" -o "$OUT/res/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLATFORM" \
  --manifest "$MAIN/AndroidManifest.xml" --java "$OUT/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --auto-add-overlay "$OUT/res/res.zip"

echo "[2/7] R.java"
javac --release 8 -classpath "$PLATFORM" -d "$OUT/classes" $(find "$OUT/gen" -name '*.java')

echo "[3/7] kotlin"
"$KOTLINC" -classpath "$PLATFORM:$OUT/classes" -jvm-target 1.8 -nowarn \
  -d "$OUT/classes" "$MAIN"/java/com/tefaalexandria/qwenchat/*.kt

echo "[4/7] dex"
"$BT/d8" --lib "$PLATFORM" --min-api 24 --release --output "$OUT/dex" \
  "$STDLIB" $(find "$OUT/classes" -name '*.class')

echo "[5/7] package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
( cd "$OUT/dex" && zip -q -X "$OUT/unsigned.apk" classes.dex )
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "[6/7] sign"
PASS="$(cat "$KEYSTORE_PASS_FILE")"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias qwenchat \
  --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out "$OUT/qwenchat-$VERSION_NAME.apk" "$OUT/aligned.apk"

echo "[7/7] verify"
"$BT/apksigner" verify --print-certs "$OUT/qwenchat-$VERSION_NAME.apk" | head -5
ls -la "$OUT/qwenchat-$VERSION_NAME.apk"
