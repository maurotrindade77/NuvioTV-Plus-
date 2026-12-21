#!/usr/bin/env bash
# Run from the repository with a NEW work directory and, optionally, the C25 timeline ZIP.
set -euo pipefail
base=$PWD
src=$(cd "$(dirname "$0")" && pwd)
mkdir "$1"
work=$(cd "$1" && pwd)
export C25_WORK="$work"
./gradlew --max-workers=3 -I docs/optimization/tcl-p755/C25/lab/cp.gradle -PtclUnsignedRelease=true \
  :app:testFullDebugUnitTest --tests '*C25PlaybackRepairTest' --tests '*C26ContinuityTest' \
  --tests '*LiveWindowPlaybackRecoveryTest' --tests '*PlaybackNetworkRecoveryTest' --tests '*PlaybackRedirectTest' \
  --tests '*HlsParameterSetInitTest' --tests '*C24RecoveryTest' --tests '*C22RecoveryIntentTest' \
  --tests '*PlaybackSourceRenewalControllerTest' --rerun
if [[ $# -gt 1 ]]; then
  echo "f53536d828eeb09279b9926923090fadfd83a63a9eb88112acf4b3e99f90b541  $2" | sha256sum -c -
  unzip -q "$2" -d "$work/media"
else
  bash scripts/c17/timeline.sh "$work/media" 360
fi
(cd "$work/media" && sha256sum --quiet -c timeline.sha256)
classes="$base/app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar"
testcp=$(cat "$work/testcp")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
 jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
 test -f "$jar"
 kc="${kc:+$kc:}$jar"
done
cd "$work"
java -Xmx1800m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
  -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d classes "$src/Prova.kt"
java -Xmx1800m -cp "classes:$classes:$testcp" org.junit.runner.JUnitCore com.nuvio.tv.ui.screens.player.Prova
python3 "$src/conferir.py"
cat prova.csv decodificacao.csv
