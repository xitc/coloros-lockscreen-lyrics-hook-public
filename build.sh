#!/bin/bash
# Build LSPosed module: LRC Hook (lyricInfo injection)
set -euo pipefail

MODULE_DIR="$(cd "$(dirname "$0")" && pwd)"
TMPDIR=/tmp/lrc-hook-build
ANDROID_JAR="${ANDROID_JAR:-/tmp/android.jar}"
XPOSED_API="${XPOSED_API:-/tmp/xposed-api-stub.jar}"
R8_JAR="${R8_JAR:-/tmp/r8.jar}"
KEYSTORE="${KEYSTORE:-/tmp/debug.keystore}"
AAPT2="${AAPT2:-/tmp/build-tools/android-16/aapt2}"

die() {
    echo "error: $*" >&2
    exit 1
}

require_file() {
    local path="$1"
    local label="$2"
    [ -f "$path" ] || die "$label not found at $path"
}

require_executable() {
    local path="$1"
    local label="$2"
    [ -x "$path" ] || die "$label is not executable at $path"
}

ensure_debug_keystore() {
    if [ -f "$KEYSTORE" ]; then
        return
    fi

    echo "=== [prep] Generating debug keystore ==="
    keytool -genkeypair \
        -alias androiddebugkey \
        -dname "CN=Android Debug,O=Android,C=US" \
        -keyalg RSA \
        -keypass android \
        -keystore "$KEYSTORE" \
        -storepass android \
        -validity 10000 \
        >/dev/null 2>&1
}

require_file "$ANDROID_JAR" "ANDROID_JAR"
require_file "$XPOSED_API" "XPOSED_API"
require_file "$R8_JAR" "R8_JAR"
require_executable "$AAPT2" "AAPT2"
ensure_debug_keystore
require_file "$KEYSTORE" "KEYSTORE"

# ---- Step 1: Compile Java source ----
echo "=== [1/5] Compiling Java ==="
rm -rf "$TMPDIR"
mkdir -p "$TMPDIR/classes"

# Compile against android.jar + Xposed stub jar
JAVA_SOURCES=($(find "$MODULE_DIR"/src/com/test/lyrichook -name '*.java' | sort))
[ "${#JAVA_SOURCES[@]}" -gt 0 ] || die "No Java sources found"
javac --release 8 -cp "$ANDROID_JAR:$XPOSED_API" -d "$TMPDIR/classes" \
    "${JAVA_SOURCES[@]}"

echo "=== [2/5] Converting to DEX ==="
# Include ALL class files from our package (auto-discovers inner classes)
CLASSES=($(find "$TMPDIR/classes/com/test/lyrichook" -name '*.class'))
[ "${#CLASSES[@]}" -gt 0 ] || die "No compiled classes found"
java -cp "$R8_JAR" com.android.tools.r8.D8 \
    --lib "$ANDROID_JAR" \
    --release \
    --min-api 31 \
    --output "$TMPDIR" \
    "${CLASSES[@]}"

echo "=== [3/5] Packaging APK ==="
# Link manifest into base APK
"$AAPT2" link \
    --manifest "$MODULE_DIR/AndroidManifest.xml" \
    -I "$ANDROID_JAR" \
    -A "$MODULE_DIR/assets" \
    -o "$TMPDIR/base.apk"

# Add classes.dex
cp "$TMPDIR/base.apk" "$TMPDIR/unsigned.apk"
cd "$TMPDIR"
zip -q "$TMPDIR/unsigned.apk" classes.dex

echo "=== [4/5] Signing APK ==="
# Use apksigner from build-tools if available, else jarsigner
if command -v apksigner &>/dev/null; then
    apksigner sign --ks "$KEYSTORE" --ks-pass pass:android \
        --ks-key-alias androiddebugkey \
        --out "$MODULE_DIR/lrc-hook.apk" "$TMPDIR/unsigned.apk"
else
    # jarsigner fallback
    jarsigner -sigalg SHA1withRSA -digestalg SHA1 \
        -keystore "$KEYSTORE" -storepass android \
        "$TMPDIR/unsigned.apk" androiddebugkey
    cp "$TMPDIR/unsigned.apk" "$MODULE_DIR/lrc-hook.apk"
fi

echo "=== [5/5] Build complete ==="
ls -lh "$MODULE_DIR/lrc-hook.apk"
echo ""
echo "Install:"
echo "  adb push \"$MODULE_DIR/lrc-hook.apk\" /data/local/tmp/"
echo "  adb shell pm install -r /data/local/tmp/lrc-hook.apk"
echo ""
echo "Then open LSPosed Manager → Modules → enable LRC Hook → check logs:"
echo "  adb logcat | grep LrcHook"
