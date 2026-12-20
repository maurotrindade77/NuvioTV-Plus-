#!/usr/bin/env bash
# Abrir no checkout da C23 ou da C24 com JDK 17 e os pré-requisitos normais de FullDebug.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export C24_WORK="$tmp"
cat > "$tmp/cp.gradle" <<'GRADLE'
allprojects {
    tasks.withType(Test).configureEach {
        if (name == 'testFullDebugUnitTest') {
            doFirst {
                new File(System.getenv('C24_WORK'), 'testcp').text = classpath.asPath
            }
        }
    }
}
GRADLE
./gradlew -I "$tmp/cp.gradle" -PtclUnsignedRelease=true :app:testFullDebugUnitTest --tests '*PlaybackNetworkRecoveryTest' --rerun
testcp=$(cat "$tmp/testcp")
classes=$PWD/app/build/tmp/kotlin-classes/fullDebug
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
    jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
    test -f "$jar"
    kc="${kc:+$kc:}$jar"
done
for rev in checkout 7f7af4cce 77cc0bb5f e52632387; do
    dst="$tmp/$rev"
    mkdir -p "$dst"
    echo "revision=$rev"
    sources=("$here/C23ParityTest.kt" "$here/C23WindowTest.kt")
    tests=(C23ParityTest C23WindowTest)
    if [[ $rev != checkout ]]; then
        git show "$rev:app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerPlaybackNetworking.kt" > "$dst/PlayerPlaybackNetworking.kt"
        ua=428
        if [[ "$rev" == e52632387 ]]; then ua=200; fi
        sed "s/@ORIGIN@//;s/@STATUS@/200/;s/@UASTATUS@/$ua/" "$here/C23ParityTest.kt.in" > "$dst/C23ParityTest.kt"
        sources=("$dst/C23ParityTest.kt" "$dst/PlayerPlaybackNetworking.kt")
        tests=(C23ParityTest)
    fi
    java -Xmx1500m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d "$dst" "${sources[@]}"
    java -Xmx1100m -cp "$dst:$testcp" org.junit.runner.JUnitCore "${tests[@]/#/com.nuvio.tv.ui.screens.player.}"
done

if [[ -f app/src/main/java/com/nuvio/tv/ui/screens/player/VodReadProgress.kt ]]; then
    dst="$tmp/cpu"
    mkdir -p "$dst"
    java -Xmx1200m -XX:ActiveProcessorCount=2 -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
        -cp "$classes:$testcp" -Xfriend-paths="$classes" -jvm-target 17 -d "$dst" "$here/CustoLeitura.kt"
    java -Xmx1100m -XX:ActiveProcessorCount=2 -cp "$dst:$testcp" org.junit.runner.JUnitCore com.nuvio.tv.ui.screens.player.CustoLeitura
fi
