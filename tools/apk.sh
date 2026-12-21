set -e; cd "$(dirname "$0")"; unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS; A=../app/src/main; V=$1; C=$2
JT=1.8 KX="-Xlambdas=class -Xsam-conversions=class -Xstring-concat=inline" ./kc.sh outa $A/java/kr/cheomdan/ai/*.kt
rm -rf pk; mkdir -p pk/lib/arm64-v8a; dalvik-exchange --dex --min-sdk-version=26 --output=pk/classes3.dex outa
E=../engine; bash restore-engine.sh; mv pk/classes3.dex pk/classes.dex; n=2; for f in $E/engine*.dex; do cp $f pk/classes$n.dex; n=$((n+1)); done
cp $E/liblitertlm_jni.so pk/lib/arm64-v8a/; (cd pk; unzip -q $E/extra.zip)
sed 's#<manifest #<manifest package="kr.cheomdan.ai" #; s#<application$#<application android:extractNativeLibs="false"#' $A/AndroidManifest.xml > m.xml
a2/aapt2 compile --dir $A/res -o res.zip
a2/aapt2 link -I android.jar --manifest m.xml -A $A/assets --min-sdk-version 29 --target-sdk-version 35 --version-code $C --version-name $V -o base.apk res.zip
(cd pk; zip -q -X -r ../base.apk classes*.dex kotlin META-INF; zip -q -X -0 -r ../base.apk lib)
zipalign -f -p 4 base.apk al.apk
apksigner sign --ks "${CHEOMDAN_AI_KEY:?독립 서명키 경로 필요}" --ks-key-alias cheomdan-ai --ks-pass env:CHEOMDAN_AI_KEY_PASSWORD --key-pass env:CHEOMDAN_AI_KEY_PASSWORD --out "../cheomdan-ai-$V.apk" al.apk
apksigner verify --verbose ../cheomdan-ai-$V.apk | grep -E 'Verifies|v2|v3 '; zipalign -c -p 4 ../cheomdan-ai-$V.apk && echo aligned; ls -l ../cheomdan-ai-$V.apk
