#!/usr/bin/env bash
# 万能 AI · 无 Gradle 打包脚本
set -e

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="$ROOT/sdk/android-14"
AJ="$ROOT/sdk/android-13/android.jar"
JH="$ROOT/jdk"
OUT="$ROOT/../万能AI_v3.0.1.apk"

rm -rf "$ROOT/build"
mkdir -p "$ROOT/build/compiled" "$ROOT/build/gen" "$ROOT/build/classes" "$ROOT/build/dex"

echo "[1/6] aapt2 compile"
"$SDK/aapt2" compile --dir "$ROOT/app/res" -o "$ROOT/build/compiled/res.zip"

echo "[2/6] aapt2 link"
"$SDK/aapt2" link \
  -o "$ROOT/build/base.apk" \
  -I "$AJ" \
  --manifest "$ROOT/app/AndroidManifest.xml" \
  -A "$ROOT/app/assets" \
  --java "$ROOT/build/gen" \
  -R "$ROOT/build/compiled/res.zip" \
  --min-sdk-version 24 --target-sdk-version 33 \
  --version-code 14 --version-name 3.0.1 \
  --auto-add-overlay

echo "[3/6] javac"
"$JH/bin/javac" -source 8 -target 8 -nowarn -bootclasspath "$AJ" \
  -d "$ROOT/build/classes" $(find "$ROOT/app/src" "$ROOT/build/gen" -name '*.java')

echo "[4/6] d8"
"$JH/bin/java" -cp "$SDK/lib/d8.jar" com.android.tools.r8.D8 \
  --min-api 24 --lib "$AJ" --output "$ROOT/build/dex" \
  $(find "$ROOT/build/classes" -name '*.class')

echo "[5/6] zip + zipalign"
cp "$ROOT/build/base.apk" "$ROOT/build/unsigned.apk"
(cd "$ROOT/build/dex" && zip -q ../unsigned.apk classes.dex)
"$SDK/zipalign" -f -p 4 "$ROOT/build/unsigned.apk" "$ROOT/build/aligned.apk"

echo "[6/6] apksigner"
"$SDK/apksigner" sign \
  --ks "$ROOT/keystore.jks" --ks-pass pass:doubao123 --key-pass pass:doubao123 \
  --out "$OUT" "$ROOT/build/aligned.apk"

"$SDK/apksigner" verify --print-certs "$OUT" | head -3
ls -lh "$OUT"
