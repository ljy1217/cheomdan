#!/usr/bin/env bash
# Private verification build using only freshly compiled app source and upstream dependencies.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"; T="${CHEOMDAN_VERIFY_TOOLCHAIN:?official toolchain dir required}"; W="$ROOT/build-check"; D="$T/jars"; SDK="$T/sdk"; A="$SDK/platforms/android-35/android.jar"; B="$SDK/build-tools/35.0.0"; SRC="$ROOT/app/src/main"
mkdir -p "$W/classes" "$W/tests" "$W/dex"
CP="$A:$D/litert-classes.jar:$D/kotlin-stdlib-2.4.0.jar:$D/kotlinx-coroutines-core-jvm-1.11.0.jar:$D/annotations-13.0.jar"
java -Xmx3g -cp "$D/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class -Xstring-concat=inline -classpath "$CP" -d "$W/classes" "$SRC"/java/kr/cheomdan/ai/*.kt >"$W/compile.log" 2>&1
java -Xmx3g -cp "$D/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 -classpath "$CP:$W/classes" -Xfriend-paths="$W/classes" -d "$W/tests" "$ROOT/app/src/test/java/kr/cheomdan/ai/CheomdanAiTest.kt" >"$W/testcompile.log" 2>&1
for i in 1 2; do java -cp "$W/classes:$W/tests:$D/kotlin-stdlib-2.4.0.jar:$D/android-json-0.0.20131108.vaadin1.jar" kr.cheomdan.ai.CheomdanAiTest | tee "$W/test-$i.log"; done
rm -f "$W/app.jar" "$W/dex/"*.dex; (cd "$W/classes"; zip -qr "$W/app.jar" .)
java -Xmx4g -cp "$T/r8.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$A" --output "$W/dex" "$W/app.jar" "$D/litert-classes.jar" "$D/kotlin-stdlib-2.4.0.jar" "$D/kotlin-reflect-2.4.0.jar" "$D/kotlinx-coroutines-core-jvm-1.11.0.jar" "$D/kotlinx-coroutines-android-1.11.0.jar" "$D/gson-2.14.0.jar" "$D/annotations-13.0.jar" >"$W/d8.log" 2>&1
sed 's#<manifest #<manifest package="kr.cheomdan.ai" #; s#<application$#<application android:extractNativeLibs="false"#' "$SRC/AndroidManifest.xml" > "$W/manifest.xml"
"$B/aapt2" compile --dir "$SRC/res" -o "$W/res.zip"
V="$(sed -n 's/^versionName=//p' "$ROOT/release.properties")"; C="$(sed -n 's/^versionCode=//p' "$ROOT/release.properties")"
"$B/aapt2" link -I "$A" --manifest "$W/manifest.xml" -A "$SRC/assets" --min-sdk-version 29 --target-sdk-version 35 --version-code "$C" --version-name "$V" -o "$W/base.apk" "$W/res.zip"
python - "$W" "$T" <<'PY'
import zipfile, pathlib, sys
w,t=map(pathlib.Path,sys.argv[1:]); libs=['litert-classes.jar','kotlin-stdlib-2.4.0.jar','kotlin-reflect-2.4.0.jar','kotlinx-coroutines-core-jvm-1.11.0.jar','kotlinx-coroutines-android-1.11.0.jar','gson-2.14.0.jar','annotations-13.0.jar']
with zipfile.ZipFile(w/'base.apk','a') as out:
 for f in sorted((w/'dex').glob('classes*.dex')): out.write(f,f.name,compress_type=zipfile.ZIP_DEFLATED)
 resources={}
 for lib in libs:
  with zipfile.ZipFile(t/'jars'/lib) as z:
   for n in z.namelist():
    if n.endswith('/') or n.endswith('.class') or n.startswith(('META-INF/versions/','META-INF/com.android.tools/','META-INF/proguard/')) or n=='META-INF/MANIFEST.MF' or n.endswith(('.SF','.RSA','.DSA')): continue
    b=z.read(n)
    if n.startswith('META-INF/services/') and n in resources: resources[n]=b'\n'.join(dict.fromkeys(resources[n].splitlines()+b.splitlines()))+b'\n'
    elif n not in resources: resources[n]=b
 for n,b in resources.items():
  if n not in out.namelist(): out.writestr(n,b,compress_type=zipfile.ZIP_DEFLATED)
 with zipfile.ZipFile(t/'litertlm.aar') as a:
  out.writestr('lib/arm64-v8a/liblitertlm_jni.so',a.read('jni/arm64-v8a/liblitertlm_jni.so'),compress_type=zipfile.ZIP_STORED)
  for n in ['LICENSE','THIRD_PARTY_NOTICE.txt']: out.writestr('META-INF/litertlm/'+n,a.read(n),compress_type=zipfile.ZIP_DEFLATED)
PY
"$B/zipalign" -f -P 16 4 "$W/base.apk" "$W/unsigned.apk"
"$B/apksigner" sign --ks "$CHEOMDAN_AI_KEY" --ks-key-alias cheomdan-ai --ks-pass env:CHEOMDAN_AI_KEY_PASSWORD --key-pass env:CHEOMDAN_AI_KEY_PASSWORD --out "$W/cheomdan-ai-$V-private-test.apk" "$W/unsigned.apk"
"$B/apksigner" verify --verbose --print-certs "$W/cheomdan-ai-$V-private-test.apk" >"$W/signature.log"
"$B/zipalign" -c -P 16 4 "$W/cheomdan-ai-$V-private-test.apk"
"$B/aapt2" dump badging "$W/cheomdan-ai-$V-private-test.apk" >"$W/badging.log"
unzip -tq "$W/cheomdan-ai-$V-private-test.apk"
sha256sum "$W/cheomdan-ai-$V-private-test.apk" | tee "$W/sha256.log"
