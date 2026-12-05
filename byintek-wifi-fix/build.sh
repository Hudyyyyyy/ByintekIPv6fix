#!/usr/bin/env bash
# Builds and signs WiFiFix.apk without Gradle.
# Needs: JDK 11+, Android SDK with build-tools 30.0.3 and platforms;android-30.
# Signing: set KEYSTORE, KS_PASS, KEY_ALIAS (and optionally KEY_PASS). Never commit your keystore.
set -euo pipefail
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
BT="$SDK/build-tools/30.0.3"
AJ="$SDK/platforms/android-30/android.jar"
: "${KEYSTORE:?Set KEYSTORE to your .jks file}"
: "${KS_PASS:?Set KS_PASS}"
: "${KEY_ALIAS:?Set KEY_ALIAS}"
KEY_PASS="${KEY_PASS:-$KS_PASS}"
cd "$(dirname "$0")/app"
OUT=../build; rm -rf "$OUT"; mkdir -p "$OUT"/{res,classes,dex,gen}
"$BT/aapt2" compile --dir res -o "$OUT/res/"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" --manifest AndroidManifest.xml -R "$OUT"/res/*.flat --java "$OUT/gen" --auto-add-overlay
javac --release 8 -cp "$AJ" -d "$OUT/classes" $(find src "$OUT/gen" -name "*.java")
"$BT/d8" --min-api 26 --lib "$AJ" --output "$OUT/dex" $(find "$OUT/classes" -name "*.class")
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" --out ../WiFiFix.apk "$OUT/aligned.apk"
"$BT/apksigner" verify ../WiFiFix.apk && echo "Built ../WiFiFix.apk"
