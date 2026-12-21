#!/usr/bin/env bash
# Run from the project root after preparing the JVM classpath. Pass its output directory and a timeline directory.
set -euo pipefail
base=$PWD
src=$(cd "$(dirname "$0")" && pwd)
work=$(cd "$1" && pwd)
MEDIA=$(cd "$2" && pwd)
export MEDIA
classes="$base/app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar"
testcp=$(cat "$work/testcp")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
 jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
 test -f "$jar"
 kc="${kc:+$kc:}$jar"
done
for mode in ${MODES:-c27 espera restrita}; do
    mkdir -p "$work/$mode"
    cd "$work/$mode"
    extra=()
    if [[ "$mode" != c27 ]]; then
        cp "$base/app/src/main/java/com/nuvio/tv/ui/screens/player/HlsSegmentRepair.kt" .
        patch -p0 --fuzz=0 < "$src/$mode.diff"
        extra=(HlsSegmentRepair.kt)
    fi
    java -Xmx1400m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
        -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d compiled "$src/Publicacao.kt" "${extra[@]}"
    java -Xmx1200m -cp "compiled:$classes:$testcp" org.junit.runner.JUnitCore com.nuvio.tv.ui.screens.player.Publicacao > test.log 2>&1 &
    jobs+=("$!")
done
for task in "${jobs[@]}"; do wait "$task"; done
