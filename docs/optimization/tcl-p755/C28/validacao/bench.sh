#!/bin/bash
set -eu
src=$(cd "$(dirname "$0")" && pwd)
classes="$PWD/app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar"
testcp=$(cat "$1")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
    jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
    test -f "$jar"
    kc="${kc:+$kc:}$jar"
done
out=$(mktemp -d)
trap 'rm -r -- "$out"' EXIT
java -Xmx1200m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d "$out" "$src/LogBench.kt"
java -Xmx768m -cp "$out:$classes:$testcp" com.nuvio.tv.data.local.LogBenchKt
