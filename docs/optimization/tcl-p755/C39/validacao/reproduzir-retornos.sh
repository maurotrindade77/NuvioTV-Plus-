#!/usr/bin/env bash
# From the repository root, with the C38 timeline archive extracted as $1.
# Uses the local Media3 AARs, Kotlin 2.3 and the Android 14 JVM classes.
set -euo pipefail
v=$(cd "$(dirname "$0")" && pwd)
timeline=$(realpath "$1")
(cd "$timeline" && sha256sum --check --quiet timeline.sha256)
p=app/src/main/java/com/nuvio/tv/ui/screens/player
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$v/Retornos.kt" "$p"/{HlsProofStart,HlsLiveOverlap,HlsSourceHandoff,HlsReverseOverlap}.kt "$work/"
# Only the clear segment identity and eligibility functions are needed from the repair controller.
{
    echo 'package com.nuvio.tv.ui.screens.player'
    echo 'import androidx.media3.common.C'
    echo 'import androidx.media3.common.util.UriUtil'
    echo 'import androidx.media3.exoplayer.hls.HlsManifest'
    sed -n '/^internal data class RepairSegment(/,/^)/p; /^internal fun HlsManifest.repairSegment(/,/^}/p' "$p/HlsSegmentRepair.kt"
    echo 'internal class LiveSourceReturn'
} > "$work/Extra.kt"
for name in lib-{common,exoplayer,exoplayer-hls,datasource,extractor}; do
    unzip -p "app/libs/$name-release.aar" classes.jar > "$work/$name.jar"
done
cd "$work"
# Avoid native SystemProperties calls during Media3 static initialization on the desktop JVM.
cat > Build.kt <<'KOTLIN'
package android.os
class Build {
    object VERSION {
        const val SDK_INT = 34
        const val RELEASE = "14"
        const val CODENAME = "REL"
    }
    companion object {
        const val MANUFACTURER = "test"
        const val MODEL = "test"
        const val DEVICE = "test"
        const val BRAND = "test"
    }
}
KOTLIN
for path in org/jetbrains/kotlin/kotlin-compiler-embeddable/2.3.0 org/jetbrains/kotlin/kotlin-stdlib/2.3.0 \
    org/jetbrains/kotlin/kotlin-script-runtime/2.3.0 org/jetbrains/kotlin/kotlin-reflect/1.6.10 \
    org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.8.0 org/jetbrains/annotations/13.0 \
    com/google/guava/guava/33.4.8-android org/robolectric/android-all/14-robolectric-10818077; do
    name=$(basename "$(dirname "$path")")
    curl -fsSL --retry 2 "https://repo.maven.apache.org/maven2/$path/$name-${path##*/}.jar" -o "$name.jar"
done
cp=$(echo *.jar | tr ' ' ':')
java -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$cp" *.kt -d out
java -cp "out:$cp" com.nuvio.tv.ui.screens.player.RetornosKt "$timeline" "$v/../investigacao/retornos.csv" >retornos.csv
cmp retornos.csv "$v/retornos.csv"
echo '128 checks passed'
