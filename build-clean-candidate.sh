#!/usr/bin/env bash
# Standalone verification packager: no download, no release, no signing by default.
# The standard Gradle build remains preferred. This path builds this exact app's
# current simple manifest and LiteRT AAR; reject unsupported AAR metadata.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
T="${CHEOMDAN_VERIFY_TOOLCHAIN:?verified toolchain dir required}"
SDK="${ANDROID_HOME:?official Android SDK required}"
W="${CHEOMDAN_BUILD_OUTPUT:?fresh absolute output dir required}"
D="$T/jars"; A="$SDK/platforms/android-35/android.jar"; B="$SDK/build-tools/35.0.0"; SRC="$ROOT/app/src/main"
test "$W" != "/" && test ! -e "$W"; mkdir -p "$W/classes" "$W/dex"
# SDK archives verified against official repository metadata before use.
verify() { printf '%s  %s\n' "$2" "$D/$1" | sha256sum -c; }
verify annotations.jar ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478
verify coroutines.jar d1d75aa01dffbb4d1c520e67e4c4e7f5f6174718e7cb4632412503f2f0e604fa
verify kotlin-build-tools-api.jar 66917335497f9ab75a36c34b3d90bad2bc8dc256c34b2413ecd0c9467fcf597d
verify kotlin-compiler-embeddable.jar c2b25e8c1c93ec416ba4327f5e31eaec0f0c8847241b9353e294b8db9dce564f
verify kotlin-daemon-embeddable.jar 383093af5e078435b60043d19bfa83eb6191be0f4d13a28fb1c8a0f3ab24fe66
verify kotlin-reflect.jar 3277ac102ae17aad10a55abec75ff5696c8d109790396434b496e75087854203
verify kotlin-script-runtime.jar 196e8ecbf63daf477e34e67c2f871ee232ae7bf8b377432d876d1bbf9d273de3
verify kotlin-stdlib.jar ccb14ff83fabcb11458b798dbc9824748ccdffeec79c9aba789e6ed1cda86b1c
verify rhino.jar 98a06d42bdd69da15bf9c2a7812b4cfe648ca9e64fe8baaeb502a32b0ed2c8ac
verify gson.jar 2cbd119bf1961c28788310963dc80ba65f58cdeec1dd139c8bdb1240faa2c36f
verify coroutines-android.jar c2cb206d27017c7d1bf5ff179787397543d13748dbabb0d7237e1585e0b29044
printf '%s  %s\n' 341f66349ac962e0b6733b8da419b045a4834fca2f7db0bd13e049ce1cfcca72 "$T/litertlm.aar" | sha256sum -c
printf '%s  %s\n' 9a7d1e9e4c2d3ee05482b9695df5f4d8f92c22ebb74603d6be4eab0505467f1a "$T/r8.jar" | sha256sum -c
java -cp "$T/r8.jar" com.android.tools.r8.D8 --version
unzip -p "$T/litertlm.aar" classes.jar > "$W/litert.jar"
V="$(sed -n 's/^versionName=//p' "$ROOT/release.properties")"; C="$(sed -n 's/^versionCode=//p' "$ROOT/release.properties")"
test "$(sed -n 's/^applicationId=//p' "$ROOT/release.properties")" = kr.cheomdan.ai
CP="$A:$W/litert.jar:$D/kotlin-stdlib.jar:$D/coroutines.jar:$D/annotations.jar:$D/rhino.jar"
java -Xmx2g -cp "$D/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$CP" -d "$W/classes" "$SRC"/java/kr/cheomdan/ai/*.kt >"$W/compile.log" 2>&1
(cd "$W/classes"; zip -qr "$W/app.jar" .)
runtime=("$W/litert.jar" "$D/kotlin-stdlib.jar" "$D/kotlin-reflect.jar" "$D/coroutines.jar" "$D/coroutines-android.jar" "$D/gson.jar" "$D/annotations.jar" "$D/rhino.jar")
java -Xmx2g -cp "$T/r8.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$A" --output "$W/dex" "$W/app.jar" "${runtime[@]}" >"$W/d8.log" 2>&1
if grep -q "Unexpected error during rewriting of Kotlin metadata" "$W/d8.log"; then echo "Kotlin metadata rewrite failed" >&2; exit 1; fi
python - "$SRC" "$T" "$W" <<'PY'
import sys,zipfile,pathlib,xml.etree.ElementTree as ET
src,t,w=map(pathlib.Path,sys.argv[1:]); ns='http://schemas.android.com/apk/res/android'
with zipfile.ZipFile(t/'litertlm.aar') as z:
    m=ET.fromstring(z.read('AndroidManifest.xml'))
    assert set(x.tag for x in m)=={'uses-sdk','application'} and len(m.find('application'))==0 and not m.find('application').attrib
    assert int(m.find('uses-sdk').get('{'+ns+'}minSdkVersion'))<=29
    assert not any(x.startswith('res/') and not x.endswith('/') for x in z.namelist())
ET.register_namespace('android',ns)
m=ET.parse(src/'AndroidManifest.xml'); m.getroot().set('package','kr.cheomdan.ai')
m.getroot().find('application').set('{'+ns+'}extractNativeLibs','false')
m.write(w/'manifest.xml',encoding='utf-8',xml_declaration=True)
PY
"$B/aapt2" compile --dir "$SRC/res" -o "$W/res.zip"
"$B/aapt2" link -I "$A" --manifest "$W/manifest.xml" -A "$SRC/assets" --min-sdk-version 29 --target-sdk-version 35 --version-code "$C" --version-name "$V" -o "$W/base.apk" "$W/res.zip"
python - "$W" "$T" "${runtime[@]}" <<'PY'
import zipfile,pathlib,sys
w,t=map(pathlib.Path,sys.argv[1:3]); libs=list(map(pathlib.Path,sys.argv[3:]))
with zipfile.ZipFile(w/'base.apk','a') as out:
    for f in sorted((w/'dex').glob('classes*.dex')): out.write(f,f.name,compress_type=zipfile.ZIP_DEFLATED)
    resources={}
    for lib in libs:
        with zipfile.ZipFile(lib) as z:
            for n in z.namelist():
                if n.endswith('/') or n.endswith('.class') or n.startswith(('META-INF/versions/','META-INF/com.android.tools/','META-INF/proguard/')) or n=='META-INF/MANIFEST.MF' or n.endswith(('.SF','.RSA','.DSA')): continue
                data=z.read(n)
                if n.startswith('META-INF/services/') and n in resources: resources[n]=b'\n'.join(dict.fromkeys(resources[n].splitlines()+data.splitlines()))+b'\n'
                elif n not in resources: resources[n]=data
    for n,b in resources.items():
        if n not in out.namelist(): out.writestr(n,b,compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(t/'litertlm.aar') as z:
        name='jni/arm64-v8a/liblitertlm_jni.so'
        out.writestr('lib/arm64-v8a/liblitertlm_jni.so',z.read(name),compress_type=zipfile.ZIP_STORED)
        for n in ['LICENSE','THIRD_PARTY_NOTICE.txt']: out.writestr('META-INF/litertlm/'+n,z.read(n))
PY
APK="$W/cheomdan-ai-$V-unsigned.apk"
"$B/zipalign" -f -P 16 4 "$W/base.apk" "$APK"
"$B/zipalign" -c -P 16 4 "$APK"
"$B/aapt2" dump badging "$APK" >"$W/badging.log"
"$B/aapt2" dump xmltree "$APK" --file AndroidManifest.xml >"$W/manifest.log"
unzip -tq "$APK"
sha256sum "$APK" | tee "$W/sha256.log"
# Never fabricate or replace a signing identity. Signed release requires existing key.
echo "Verification only: unsigned APK is not installable."
