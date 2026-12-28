#!/data/user/0/com.oc.ide/files/usr/bin/bash
# Build WallPanel Lite APK on-device (no Gradle, no external dependencies).
# Uses: OpenJDK 17 (javac/keytool), $PREFIX/bin aapt2 + d8 + apksigner, Android SDK android.jar.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

PREFIX="${PREFIX:-/data/user/0/com.oc.ide/files/usr}"
HOME_DIR="${HOME:-/data/user/0/com.oc.ide/files}"
export PATH="$PREFIX/bin:$PATH"

# --- JDK -------------------------------------------------------------------------------
JDK="${JAVA_HOME:-}"
if [ -z "$JDK" ] || [ ! -x "$JDK/bin/javac" ]; then
  for d in "$PREFIX/lib/jvm/java-17-openjdk" "$PREFIX/lib/jvm/java-21-openjdk" \
           "$HOME_DIR/lib/jvm/java-17-openjdk" "$HOME_DIR/lib/jvm/java-21-openjdk"; do
    if [ -x "$d/bin/javac" ]; then JDK="$d"; break; fi
  done
fi
[ -n "$JDK" ] || { echo "ERROR: JDK not found (javac missing)" >&2; exit 1; }
export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$PATH"

# --- Android SDK -----------------------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || [ ! -f "$SDK/platforms/android-36/android.jar" ]; then
  for d in "$PREFIX/.cache/aeronav-sdk" "$HOME_DIR/.cache/aeronav-sdk" \
           "$PREFIX/tmp/opencode/sdk" "/sdcard/Android/Sdk" "$HOME_DIR/Android/Sdk"; do
    if [ -f "$d/platforms/android-36/android.jar" ]; then SDK="$d"; break; fi
  done
fi
[ -n "$SDK" ] || { echo "ERROR: Android SDK with platforms/android-36 not found" >&2; exit 1; }
ANDROID_JAR="$SDK/platforms/android-36/android.jar"
BT="$SDK/build-tools/36.0.0"

AAPT2="$PREFIX/bin/aapt2"; [ -x "$AAPT2" ] || AAPT2="$BT/aapt2"
D8="$PREFIX/bin/d8"; [ -x "$D8" ] || D8="$BT/d8"
APKSIGNER="$PREFIX/bin/apksigner"; [ -x "$APKSIGNER" ] || APKSIGNER="$BT/apksigner"

echo ">> Toolchain: JDK=$JDK"
echo ">> SDK=$SDK"

# --- 1. Compile resources ---------------------------------------------------------------
rm -rf build
mkdir -p build/classes build/dex build/gen
echo ">> aapt2 compile"
"$AAPT2" compile --dir app/res -o build/res.zip

# --- 2. Link resources + manifest + generated R.java -----------------------------------
echo ">> aapt2 link"
"$AAPT2" link \
  -o build/base.apk \
  -I "$ANDROID_JAR" \
  --manifest app/AndroidManifest.xml \
  -R build/res.zip \
  --java build/gen \
  --min-sdk-version 23 \
  --target-sdk-version 36 \
  --version-code 13 \
  --version-name 2.2 \
  --auto-add-overlay

# --- 3. Compile Java -------------------------------------------------------------------
echo ">> javac"
find app/src -name '*.java' > build/sources.txt
echo build/gen/xyz/wallpanel/lite/R.java >> build/sources.txt
LAMBDA_STUBS="$BT/core-lambda-stubs.jar"
[ -f "$LAMBDA_STUBS" ] || LAMBDA_STUBS=""
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$ANDROID_JAR${LAMBDA_STUBS:+:$LAMBDA_STUBS}" -classpath "$ANDROID_JAR" \
  -d build/classes @build/sources.txt

# --- 4. Dex ----------------------------------------------------------------------------
echo ">> d8"
"$D8" --release --lib "$ANDROID_JAR" --min-api 23 \
  --output build/dex $(find build/classes -name '*.class')

# --- 5. Package ------------------------------------------------------------------------
echo ">> package"
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q -j "$ROOT/build/unsigned.apk" classes.dex)

# --- 6. Sign ---------------------------------------------------------------------------
# Uses a local release keystore (non-debug certificate). Override with
# WP_KEYSTORE / WP_KEYSTORE_PASS / WP_KEYSTORE_ALIAS for your own signing key.
KS="${WP_KEYSTORE:-$ROOT/release.keystore}"
KS_PASS="${WP_KEYSTORE_PASS:-wallpanel}"
KS_ALIAS="${WP_KEYSTORE_ALIAS:-wallpanel}"
if [ ! -f "$KS" ]; then
  echo ">> generating local release keystore: $KS"
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=WallPanel Lite, O=WallPanel Lite, C=IT" >/dev/null 2>&1
fi

echo ">> apksigner"
"$APKSIGNER" sign \
  --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --ks-key-alias "$KS_ALIAS" \
  --out WallPanelLite.apk build/unsigned.apk

"$APKSIGNER" verify --verbose WallPanelLite.apk | head -n 6
ls -lh WallPanelLite.apk
echo ">> Done: $ROOT/WallPanelLite.apk"
