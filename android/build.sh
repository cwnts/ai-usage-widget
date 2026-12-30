#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
PLATFORM_JAR="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -n 1)/android.jar"
BUILD_TOOLS="$(ls -d "$SDK"/build-tools/* | sort -V | tail -n 1)"

AAPT2="$BUILD_TOOLS/aapt2"
D8="$BUILD_TOOLS/d8"
ZIPALIGN="$BUILD_TOOLS/zipalign"
APKSIGNER="$BUILD_TOOLS/apksigner"

BUILD="$ROOT/build"
KEYSTORE="${AI_USAGE_KEYSTORE:-$HOME/.local/share/ai-usage-bridge/aiusage.keystore}"
OUT_APK="$BUILD/ai-usage-widget.apk"

rm -rf "$BUILD"
mkdir -p "$BUILD/res_flat" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$(dirname "$KEYSTORE")"

# 1. Compile Android resources
"$AAPT2" compile --dir "$ROOT/res" -o "$BUILD/res_compiled.zip"

# 2. Link resources & generate R.java
"$AAPT2" link \
  -o "$BUILD/unsigned.apk" \
  -I "$PLATFORM_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  -R "$BUILD/res_compiled.zip" \
  --auto-add-overlay

# 3. Compile Java sources (Java 11 bytecode for d8)
mapfile -t JAVA_FILES < <(find "$BUILD/gen" "$ROOT/src" -name '*.java' | sort)
javac --release 11 -encoding UTF-8 -classpath "$PLATFORM_JAR" -d "$BUILD/classes" "${JAVA_FILES[@]}"

# 4. Translate .class -> classes.dex
mapfile -t CLASS_FILES < <(find "$BUILD/classes" -name '*.class' | sort)
"$D8" --min-api 31 --lib "$PLATFORM_JAR" --output "$BUILD/dex" "${CLASS_FILES[@]}"

# 5. Package classes.dex into APK (STORED/DEFLATED via Python zipfile for portability)
python3 - "$BUILD/unsigned.apk" "$BUILD/dex/classes.dex" <<'PY'
import sys, zipfile
apk_path, dex_path = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk_path, "a", compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write(dex_path, arcname="classes.dex")
PY

# 6. Zipalign on 4-byte boundary
"$ZIPALIGN" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

# 7. Ensure persistent signing keystore & sign APK (v2/v3 for Android 16)
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass aiusage123 \
    -keypass aiusage123 \
    -alias aiusage \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=AI Usage Widget, O=Local, C=US" >/dev/null 2>&1
fi

"$APKSIGNER" sign \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --ks "$KEYSTORE" \
  --ks-pass pass:aiusage123 \
  --key-pass pass:aiusage123 \
  --ks-key-alias aiusage \
  --out "$OUT_APK" \
  "$BUILD/aligned.apk"

"$APKSIGNER" verify --print-certs "$OUT_APK" >/dev/null
echo "Built & signed: $OUT_APK ($(du -h "$OUT_APK" | cut -f1))"
