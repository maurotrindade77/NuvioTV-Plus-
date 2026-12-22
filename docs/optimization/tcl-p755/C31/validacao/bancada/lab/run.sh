#!/bin/bash
set -eu
src=$(cd "$(dirname "$0")" && pwd)
classes=$(realpath "$2")
testcp=$(cat "$1")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
    jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
    test -f "$jar"
    kc="${kc:+$kc:}$jar"
done
cd "$src"
mkdir -p "$src/../out"
java -Xmx1900m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d compiled *.kt
cd "$src/../out"
java -Djavax.net.ssl.trustStore="$LAB_TEMP/trust.jks" -Djavax.net.ssl.trustStoreType=JKS -Djavax.net.ssl.trustStorePassword=changeit -Xmx1g -cp "$src/compiled:$classes:$testcp" org.junit.runner.JUnitCore com.nuvio.tv.ui.screens.player.Audit study.dev.HardwareVideoDecoderSelectorTest
