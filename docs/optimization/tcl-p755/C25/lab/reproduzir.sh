#!/usr/bin/env bash
# Executar a partir da raiz da árvore TV. Uso: bash /caminho/reproduzir.sh [destino_novo]
set -euo pipefail
base=$PWD
here=$(cd "$(dirname "$0")" && pwd)
src="$here"
if [[ $# == 0 ]];then work=$(mktemp -d);else mkdir "$1";work=$(cd "$1" && pwd);fi
echo "Resultados em $work"
export C25_WORK="$work"

git rev-parse HEAD
./gradlew --max-workers=3 -I "$src/cp.gradle" -PtclUnsignedRelease=true :app:testFullDebugUnitTest \
 --tests '*C25PlaybackRepairTest' --rerun
classes="$base/app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar"
testcp=$(cat "$work/testcp")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0;do
 jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
 test -f "$jar"
 kc="${kc:+$kc:}$jar"
done
cd "$work"
mkdir results
bash "$base/scripts/c17/timeline.sh" "$work/media" 135
for n in 23 39;do
  ffmpeg -nostdin -v error -y -copyts -i "media/$(printf '%05d.ts' "$((n+1))")" -c copy -output_ts_offset -3.003 -mpegts_copyts 1 "media/novo-$(printf '%05d.ts' "$n")"
done
java -Xmx1800m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d classes "$src"/*.kt
java -Xmx1500m -cp "classes:$testcp" org.junit.runner.JUnitCore com.nuvio.tv.ui.screens.player.C25Test | tee results/test.txt
python3 "$src/decodificar.py" results
test "$(wc -l < results/http.csv)" -eq 98
