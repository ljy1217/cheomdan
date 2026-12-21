unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS; cd "$(dirname "$0")"
XCP=/usr/share/java/json-android.jar: ./kc.sh outt $(ls ../app/src/main/java/kr/cheomdan/ai/*.kt | grep -vE "MainActivity|Keep.kt|Night.kt") ../app/src/test/java/kr/cheomdan/ai/*.kt
timeout 200 java -Dstdout.encoding=UTF-8 -cp outt:/usr/share/java/json-android.jar:kotlinc/lib/kotlin-stdlib.jar kr.cheomdan.ai.CheomdanAiTest
