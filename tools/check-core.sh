#!/usr/bin/env bash
# Reproducible host core verification. No signing key, no APK, no release.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
W="$(mktemp -d)"
trap 'rm -rf "$W"' EXIT
J="$W/jars"; mkdir -p "$J" "$W/classes"
M=https://repo.maven.apache.org/maven2
G=https://dl.google.com/dl/android/maven2
fetch() {
  local file="$1" url="$2" sum="$3"
  curl --fail --silent --show-error --location --retry 2 --connect-timeout 15 --max-time 180 "$url" -o "$J/$file"
  printf '%s  %s\n' "$sum" "$J/$file" | sha256sum --check
}
fetch annotations.jar "$M/org/jetbrains/annotations/13.0/annotations-13.0.jar" ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478
fetch coroutines.jar "$M/org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.11.0/kotlinx-coroutines-core-jvm-1.11.0.jar" d1d75aa01dffbb4d1c520e67e4c4e7f5f6174718e7cb4632412503f2f0e604fa
fetch json.jar "$M/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar" dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79
fetch kotlin-build-tools-api.jar "$M/org/jetbrains/kotlin/kotlin-build-tools-api/2.4.0/kotlin-build-tools-api-2.4.0.jar" 66917335497f9ab75a36c34b3d90bad2bc8dc256c34b2413ecd0c9467fcf597d
fetch kotlin-compiler-embeddable.jar "$M/org/jetbrains/kotlin/kotlin-compiler-embeddable/2.4.0/kotlin-compiler-embeddable-2.4.0.jar" c2b25e8c1c93ec416ba4327f5e31eaec0f0c8847241b9353e294b8db9dce564f
fetch kotlin-daemon-embeddable.jar "$M/org/jetbrains/kotlin/kotlin-daemon-embeddable/2.4.0/kotlin-daemon-embeddable-2.4.0.jar" 383093af5e078435b60043d19bfa83eb6191be0f4d13a28fb1c8a0f3ab24fe66
fetch kotlin-reflect.jar "$M/org/jetbrains/kotlin/kotlin-reflect/1.6.10/kotlin-reflect-1.6.10.jar" 3277ac102ae17aad10a55abec75ff5696c8d109790396434b496e75087854203
fetch kotlin-script-runtime.jar "$M/org/jetbrains/kotlin/kotlin-script-runtime/2.4.0/kotlin-script-runtime-2.4.0.jar" 196e8ecbf63daf477e34e67c2f871ee232ae7bf8b377432d876d1bbf9d273de3
fetch kotlin-stdlib.jar "$M/org/jetbrains/kotlin/kotlin-stdlib/2.4.0/kotlin-stdlib-2.4.0.jar" ccb14ff83fabcb11458b798dbc9824748ccdffeec79c9aba789e6ed1cda86b1c
fetch litert.aar "$G/com/google/ai/edge/litertlm/litertlm-android/0.19.1/litertlm-android-0.19.1.aar" 341f66349ac962e0b6733b8da419b045a4834fca2f7db0bd13e049ce1cfcca72
fetch rhino.jar "$M/org/mozilla/rhino/1.8.1/rhino-1.8.1.jar" 98a06d42bdd69da15bf9c2a7812b4cfe648ca9e64fe8baaeb502a32b0ed2c8ac
unzip -p "$J/litert.aar" classes.jar > "$J/litert.jar"
A="$ROOT/app/src/main/java/kr/cheomdan/ai"; T="$ROOT/app/src/test/java/kr/cheomdan/ai"
java -Xmx2g -cp "$J/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 \
  -classpath "$J/kotlin-stdlib.jar:$J/litert.jar:$J/coroutines.jar:$J/json.jar:$J/annotations.jar:$J/rhino.jar" \
  -d "$W/classes" "$A"/{BackupValidation,Brain,CheomdanAi,Dictation,Feeds,Fetch,Files,Prompt,Search,Store,ToolCommand,DocumentTools,ProgramTools,ResearchTools,DailyTools,ReminderTools,FileAnalysis,ScriptTools,AcademicSearch,CollaborationTools,VoiceDiagnostics,RoomLibrary,CombinedResearch,ScriptFile,ExportTools,JavaScriptEngine,FeatureLab}.kt "$T"/*.kt
for i in 1 2; do
  for test in CheomdanAiTest DocumentToolsTest ProgramToolsTest ResearchToolsTest DailyToolsTest ReminderToolsTest FileAnalysisTest ScriptToolsTest AcademicSearchTest CollaborationToolsTest VoiceDiagnosticsTest PracticalToolsTest ExportToolsTest JavaScriptEngineTest ProgramDraftTest FeatureLabTest; do
    java -cp "$W/classes:$J/kotlin-stdlib.jar:$J/json.jar:$J/rhino.jar" "kr.cheomdan.ai.$test"
  done
done
python3 - "$ROOT/app/src/main/assets/ui.html" "$W/ui.js" <<'PYCODE'
import re,sys,pathlib
html=pathlib.Path(sys.argv[1]).read_text()
scripts=re.findall(r'<script>(.*?)</script>',html,re.S)
assert len(scripts)==1
pathlib.Path(sys.argv[2]).write_text(scripts[0])
PYCODE
node --check "$W/ui.js"

node "$ROOT/tools/check-export-ui.cjs"
