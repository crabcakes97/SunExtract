#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${sdk:?Set ANDROID_SDK_ROOT or ANDROID_HOME}"
: "${KOTLINC_HOME:?Set KOTLINC_HOME to the Kotlin compiler folder}"
platform="$sdk/platforms/android-34/android.jar"
bt="$sdk/build-tools/34.0.0"
app=SunExtract
out="$PWD/build"
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$out" "$tmp/classes" "$tmp/dex"
mapfile -d '' sources < <(find src -type f -name '*.kt' -print0 | sort -z)
"$KOTLINC_HOME/bin/kotlinc" -jvm-target 17 -classpath "$platform" -d "$tmp/classes" "${sources[@]}"
python3 test/make_test_images.py
mkdir -p "$tmp/tests"
cp_tests="$tmp/classes:$KOTLINC_HOME/lib/kotlin-stdlib.jar"
"$KOTLINC_HOME/bin/kotlinc" -jvm-target 17 -classpath "$tmp/classes:$platform" -d "$tmp/tests" test/*.kt
java -classpath "$tmp/tests:$cp_tests" com.cronch.sunextract.TestMainKt test/testdata
"$bt/aapt2" compile --dir res -o "$tmp/resources.zip"
"$bt/aapt2" link --auto-add-overlay -o "$tmp/base.apk" -I "$platform" --manifest AndroidManifest.xml -A assets -R "$tmp/resources.zip"
jar --create --file "$tmp/classes.jar" -C "$tmp/classes" .
"$bt/d8" --release --min-api 28 --lib "$platform" --output "$tmp/dex" "$tmp/classes.jar" "$KOTLINC_HOME/lib/kotlin-stdlib.jar"
python3 - "$tmp" <<'PYZIP'
from pathlib import Path
from zipfile import ZipFile
import sys, shutil
temp = Path(sys.argv[1])
shutil.copyfile(temp / "base.apk", temp / "unsigned.apk")
dex = sorted((temp / "dex").glob("classes*.dex"))
assert dex, "compiler produced no DEX"
with ZipFile(temp / "unsigned.apk", "a") as apk:
    for p in dex:
        apk.write(p, p.name)
PYZIP
"$bt/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
keytool -genkeypair -noprompt -keystore "$tmp/test.jks" -storepass android -keypass android \
  -alias androiddebugkey -dname 'CN=Local Test Only' -keyalg RSA -keysize 2048 -validity 365 >/dev/null 2>&1
"$bt/apksigner" sign --ks "$tmp/test.jks" --ks-pass pass:android --key-pass pass:android \
  --out "$out/$app-test.apk" "$tmp/aligned.apk"
"$bt/apksigner" verify --verbose "$out/$app-test.apk"
"$bt/aapt2" dump badging "$out/$app-test.apk" >"$out/apk-info.txt"
head -4 "$out/apk-info.txt"
(cd "$out"; sha256sum "$app-test.apk" >SHA256SUMS)
