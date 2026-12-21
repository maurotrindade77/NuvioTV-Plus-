#!/usr/bin/env bash
# Run from the TV repository. Supply a NEW output directory and optionally
# the archived timeline.zip from Actions run 50673377763.
set -euo pipefail
base=$PWD
src=$(cd "$(dirname "$0")" && pwd)
data="$base/docs/optimization/tcl-p755/C25"
if [[ $# -ge 1 ]]; then mkdir "$1"; work=$(cd "$1" && pwd); else work=$(mktemp -d); fi
echo "Saída em $work"
export C25_WORK="$work"
git rev-parse HEAD
git diff --exit-code 15b5a2ed375a53c57e42431166d5c1747e0976ef -- app/src/main app/src/full app/build.gradle.kts app/libs
mkdir "$work"/{c25,dados}
cp "$data"/dados/{eventos,transicoes}.csv "$work/c25/"
cp "$data/dados/intermediaria/eventos.csv" "$work/c25/intermediaria.csv"
./gradlew --max-workers=3 -I "$data/lab/cp.gradle" -PtclUnsignedRelease=true :app:testFullDebugUnitTest \
  --tests '*C25PlaybackRepairTest' --tests '*LiveWindowPlaybackRecoveryTest' --tests '*PlaybackNetworkRecoveryTest' \
  --tests '*PlaybackRedirectTest' --tests '*HlsParameterSetInitTest' --tests '*C24RecoveryTest' \
  --tests '*C22RecoveryIntentTest' --tests '*PlaybackSourceRenewalControllerTest' --rerun
python3 - "$work" <<'PY'
import xml.etree.ElementTree as xml
from pathlib import Path
import csv,sys
items=[]
for p in sorted(Path("app/build/test-results/testFullDebugUnitTest").glob("TEST-*.xml")):
    suite=xml.parse(p).getroot()
    items.append([suite.attrib[k] for k in ['name','tests','failures','errors','skipped']])
assert len(items)==8 and all(row[2:]==['0','0','0'] for row in items)
with (Path(sys.argv[1])/'dados'/'jvm.csv').open('w') as f:
    w=csv.writer(f,lineterminator='\n')
    w.writerow(['suite','testes','falhas','erros','ignorados'])
    w.writerows(items)
PY
if [[ $# -ge 2 ]]; then
    echo "f53536d828eeb09279b9926923090fadfd83a63a9eb88112acf4b3e99f90b541  $2" | sha256sum -c -
    unzip -q "$2" -d "$work/media"
else
    bash scripts/c17/timeline.sh "$work/media" 360
fi
(cd "$work/media" && sha256sum --quiet -c timeline.sha256)
cp "$work/media/timeline.sha256" "$work/dados/"
classes="$base/app/build/intermediates/runtime_app_classes_jar/fullDebug/bundleFullDebugClassesToRuntimeJar/classes.jar"
testcp=$(cat "$work/testcp")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
 jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
 test -f "$jar"
 kc="${kc:+$kc:}$jar"
done
cd "$work"
bash "$src/som.sh"
java -Xmx1800m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d classes "$data/lab/Probe.kt" "$src"/*.kt
for app in Rotas Janela; do
 java -Xmx1500m -cp "classes:$testcp" org.junit.runner.JUnitCore "com.nuvio.tv.ui.screens.player.$app"
done
python3 "$src/cenas.py"
python3 "$src/ponte.py"
test "$(wc -l < dados/rotas.csv)" -eq 64
test "$(wc -l < dados/playlist.csv)" -eq 12
