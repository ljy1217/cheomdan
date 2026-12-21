#!/bin/bash
# kc.sh outdir files...
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS; T="$(cd "$(dirname "$0")" && pwd)"; o=$1; shift; rm -rf $o; mkdir -p $o
JAVA_OPTS="-Xmx4g" $T/kotlinc/bin/kotlinc -nowarn -jvm-target ${JT:-17} $KX -no-stdlib -no-reflect -Xplugin=$T/kotlinc/lib/compose-compiler-plugin.jar -cp $T/kotlinc/lib/kotlin-stdlib.jar:$T/kotlinc/lib/kotlinx-coroutines-core-jvm.jar:$T/libs.jar:$XCP$T/android.jar -d $o "$@" 2>&1 | grep -v '^Picked' | cut -c1-${W:-220} | head -${N:-30}
