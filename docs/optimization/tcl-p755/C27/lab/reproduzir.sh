#!/usr/bin/env bash
# Run from the repository with a NEW work directory (Gradle flags after the path).
set -euo pipefail
base=$PWD
src=$(cd "$(dirname "$0")" && pwd)
mkdir "$1"
work=$(cd "$1" && pwd)
export C25_WORK="$work"
./gradlew --max-workers=3 "${@:2}" -I docs/optimization/tcl-p755/C25/lab/cp.gradle -PtclUnsignedRelease=true \
  :app:testFullDebugUnitTest --tests '*C25PlaybackRepairTest' --tests '*C26ContinuityTest' \
  --tests '*LiveWindowPlaybackRecoveryTest' --tests '*PlaybackNetworkRecoveryTest' --tests '*PlaybackRedirectTest' \
  --tests '*HlsParameterSetInitTest' --tests '*C24RecoveryTest' --tests '*C22RecoveryIntentTest' \
  --tests '*PlaybackSourceRenewalControllerTest' --rerun
classes="$base/app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar"
testcp=$(cat "$work/testcp")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
 jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
 test -f "$jar"
 kc="${kc:+$kc:}$jar"
done
mkdir "$work/orig" "$work/exp"
cp "$base"/app/src/main/java/com/nuvio/tv/ui/screens/player/HlsRepairDataSource.kt "$work/exp/"
(cd "$work/exp" && patch -p0 --fuzz=0 < "$src/contraprova.diff")
for mode in orig exp; do
  cd "$work/$mode"
  extra=()
  if [[ "$mode" == exp ]]; then extra+=(HlsRepairDataSource.kt); fi
  java -Xmx1400m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
    -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d classes \
    "$src/Resposta.kt" "$src/Prazo.kt" "${extra[@]}"
  java -Xmx1200m -cp "classes:$classes:$testcp" org.junit.runner.JUnitCore \
    com.nuvio.tv.ui.screens.player.Resposta com.nuvio.tv.ui.screens.player.Prazo
  cp respostas.csv "$work/$mode.csv"
done
cmp "$work/orig/prazos.csv" "$work/exp/prazos.csv"
cp "$work/orig/prazos.csv" "$work"
python3 "$src/validar.py" "$work"
