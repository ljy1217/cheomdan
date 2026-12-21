#!/usr/bin/env bash
# Independent, reproducible signing path using the original bundled engine.
# Required: Android SDK 35 + build-tools 35.0.0; Kotlin compiler and runtime jars;
# LiteRT-LM 0.19.1 classes.jar and R8 9.6.3. Never commit signing credentials.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${ANDROID_HOME:?Android SDK directory required}"
: "${CHEOMDAN_TOOLCHAIN:?directory containing kotlin/, litert-classes.jar and r8-9.6.3.jar required}"
: "${CHEOMDAN_AI_KEY:?private signing keystore required}"
: "${CHEOMDAN_AI_KEY_PASSWORD:?private signing password required}"
OUT="${1:?new output directory required}"
mkdir -p "$OUT"; OUT="$(cd "$OUT" && pwd)"
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
D="$CHEOMDAN_TOOLCHAIN"; SDK="$ANDROID_HOME"; B="$SDK/build-tools/35.0.0"
CP="$SDK/platforms/android-35/android.jar:$D/litert-classes.jar:$D/kotlin/kotlin-stdlib-2.4.0.jar:$D/kotlin/kotlinx-coroutines-core-jvm-1.11.0.jar:$D/kotlin/annotations-13.0.jar"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/pack/lib/arm64-v8a"
java -Xmx3g -cp "$D/kotlin/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class -Xstring-concat=inline -classpath "$CP" -d "$WORK/classes" "$ROOT"/app/src/main/java/kr/cheomdan/ai/*.kt
(cd "$WORK/classes"; zip -qr "$WORK/app.jar" .)
java -Xmx3g -cp "$D/r8-9.6.3.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$SDK/platforms/android-35/android.jar" --classpath "$D/litert-classes.jar" --classpath "$D/kotlin/kotlin-stdlib-2.4.0.jar" --output "$WORK/dex" "$WORK/app.jar"
cp "$WORK/dex/classes.dex" "$WORK/pack/classes.dex"
for n in 1 2 3; do cp "$ROOT/engine/engine$n.dex" "$WORK/pack/classes$((n+1)).dex";done
bash "$ROOT/tools/restore-engine.sh"
cp "$ROOT/engine/liblitertlm_jni.so" "$WORK/pack/lib/arm64-v8a/"
unzip -oq "$ROOT/engine/extra.zip" -d "$WORK/pack"
sed 's#<manifest #<manifest package="kr.cheomdan.ai" #; s#<application$#<application android:extractNativeLibs="false"#' "$ROOT/app/src/main/AndroidManifest.xml" > "$WORK/manifest.xml"
V="$(sed -n 's/^versionName=//p' "$ROOT/release.properties")"; C="$(sed -n 's/^versionCode=//p' "$ROOT/release.properties")"
"$B/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$WORK/res.zip"
"$B/aapt2" link -I "$SDK/platforms/android-35/android.jar" --manifest "$WORK/manifest.xml" -A "$ROOT/app/src/main/assets" --min-sdk-version 29 --target-sdk-version 35 --version-code "$C" --version-name "$V" -o "$WORK/base.apk" "$WORK/res.zip"
(cd "$WORK/pack"; zip -q -X -r "$WORK/base.apk" classes*.dex kotlin META-INF; zip -q -X -0 -r "$WORK/base.apk" lib)
"$B/zipalign" -f -P 16 4 "$WORK/base.apk" "$WORK/aligned.apk"
APK="$OUT/cheomdan-ai-$V.apk"
"$B/apksigner" sign --ks "$CHEOMDAN_AI_KEY" --ks-key-alias cheomdan-ai --ks-pass env:CHEOMDAN_AI_KEY_PASSWORD --key-pass env:CHEOMDAN_AI_KEY_PASSWORD --out "$APK" "$WORK/aligned.apk"
"$B/apksigner" verify --verbose --print-certs "$APK"
"$B/zipalign" -c -P 16 4 "$APK"
sha256sum "$APK"
