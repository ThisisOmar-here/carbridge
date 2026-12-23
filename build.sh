#!/usr/bin/env bash
# Builds CarBridge.apk and CarBridgeClient.apk on Linux or macOS, without Gradle.
# Needs a JDK 17 or newer, and the Android SDK with platform 35 and build tools 35.0.0.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
TOOLS="${BUILD_TOOLS:-$SDK/build-tools/35.0.0}"
PLATFORM="${ANDROID_JAR:-$SDK/platforms/android-35/android.jar}"
STORE="${KEYSTORE:-$HOME/.android/debug.keystore}"
export KEY_PASS="${KEY_PASS:-android}"   # Android's standard debug password
ALIAS="${KEY_ALIAS:-androiddebugkey}"
[ -f "$PLATFORM" ] || { echo "Android platform 35 not found at $PLATFORM. Set ANDROID_HOME." >&2; exit 1; }
if [ ! -f "$STORE" ]; then
  mkdir -p "$(dirname "$STORE")"
  keytool -genkeypair -keystore "$STORE" -alias "$ALIAS" -storepass "$KEY_PASS" -keypass "$KEY_PASS" \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi
out=build/apk; rm -rf "$out"; mkdir -p "$out"
"$TOOLS/aapt2" compile --dir res -o "$out/resources.zip"
for app in CarBridge CarBridgeClient; do
  root=.; [ "$app" = CarBridgeClient ] && root=client
  dir="$out/$app"; mkdir -p "$dir/java" "$dir/classes" "$dir/dex"
  "$TOOLS/aapt2" link -o "$dir/base.apk" -I "$PLATFORM" --manifest "$root/AndroidManifest.xml" --java "$dir/java" "$out/resources.zip"
  javac -encoding UTF-8 -Xlint:-options -source 8 -target 8 -bootclasspath "$PLATFORM:$TOOLS/core-lambda-stubs.jar" \
    -d "$dir/classes" $(find "$root/src" "$dir/java" -name '*.java')
  jar cf "$dir/classes.jar" -C "$dir/classes" .
  "$TOOLS/d8" --min-api 26 --lib "$PLATFORM" --output "$dir/dex" "$dir/classes.jar"
  jar uf "$dir/base.apk" -C "$dir/dex" classes.dex
  "$TOOLS/zipalign" -f 4 "$dir/base.apk" "$dir/aligned.apk"
  "$TOOLS/apksigner" sign --ks "$STORE" --ks-key-alias "$ALIAS" --ks-pass env:KEY_PASS --key-pass env:KEY_PASS \
    --v4-signing-enabled false --out "build/$app.apk" "$dir/aligned.apk"
  "$TOOLS/apksigner" verify "build/$app.apk"
  echo "Built build/$app.apk"
done
