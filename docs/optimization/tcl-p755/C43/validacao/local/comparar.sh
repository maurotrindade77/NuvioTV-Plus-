#!/usr/bin/env bash
# Compare the two unmodified revisions, each in a fresh compiler invocation.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
repo=$(realpath "$1")
kit=$(realpath "$2")
test -f "$kit/Midia/00000.ts"
cd "$repo"
v=docs/optimization/tcl-p755/C40/validacao
previous=$(realpath docs/optimization/tcl-p755/C41/validacao/local)
test -s "$v/ensaio.csv"
p=app/src/main/java/com/nuvio/tv/ui/screens/player
core=app/src/main/java/com/nuvio/tv/core
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
(cd "$kit/Midia"; sha256sum -c --quiet "$previous/dados/timeline.sha256")
out=$(realpath "$3")
if [[ "$4" == 43 ]]; then cp "$d"/{Fronteira,Cadencia}.kt "$work/"; fi
cp "$d"/Retorno.kt "$p"/{HlsReturnPeriod,HlsProofStart,HlsLiveOverlap,HlsSourceHandoff,HlsReverseOverlap,HlsSceneAudit,TsVideoClock,HlsSceneProbe}.kt "$work/"
cp "$core/network/"{MediaHttpPermit,MediaOriginPolicy}.kt "$core/util/ThrowableUtils.kt" "$work/"
sed -n '1,/^private val mediaCooldowns/{ /^private val mediaCooldowns/!p; }; /^internal object SourceCacheRevalidation/,/^}/p' "$core/network/PlaybackRedirectPolicy.kt" > "$work/Subset.kt"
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
sed -n '/^package android.os/,/^KOTLIN$/{ /^KOTLIN$/!p; }' "$v/reproduzir.sh" > "$work/Build.kt"
echo 'object SystemClock { var time=0L; @JvmStatic fun elapsedRealtime()=time }' >> "$work/Build.kt"
cd "$work"
for path in org/jetbrains/kotlin/kotlin-compiler-embeddable/2.3.0 org/jetbrains/kotlin/kotlin-stdlib/2.3.0 \
    org/jetbrains/kotlin/kotlin-script-runtime/2.3.0 org/jetbrains/kotlin/kotlin-reflect/1.6.10 \
    org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.8.0 org/jetbrains/annotations/13.0 \
    com/google/guava/guava/33.4.8-android org/robolectric/android-all/14-robolectric-10818077 \
    com/squareup/okhttp3/okhttp-jvm/5.3.2 com/squareup/okio/okio-jvm/3.16.4; do
    name=$(basename "$(dirname "$path")")
    if [[ -n "${JARS:-}" ]]; then cp "$JARS/$name.jar" .; else
        curl -fsSL --retry 2 "https://repo.maven.apache.org/maven2/$path/$name-${path##*/}.jar" -o "$name.jar"
    fi
done
decoder=${MEDIA3_DECODER_AAR:-}
if [[ -z "$decoder" ]]; then
    decoder=media3-decoder.aar
    curl -fsSL --retry 2 https://dl.google.com/dl/android/maven2/androidx/media3/media3-decoder/1.8.0/media3-decoder-1.8.0.aar -o "$decoder"
fi
unzip -p "$decoder" classes.jar > decoder.jar
cp=$(printf '%s:' ./*.jar)
java -Xmx768m -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$cp" *.kt -d out
pkg=com.nuvio.tv.ui.screens.player
java -Xmx384m -cp "out:$cp" "$pkg.RetornoKt" "$kit" "$out/voltas$4.csv" > "$out/capturas$4.csv"
if [[ "$4" == 43 ]]; then
    java -Xmx384m -cp "out:$cp" "$pkg.FronteiraKt" "$kit" > "$out/fronteira.csv"
    java -Xmx384m -cp "out:$cp" "$pkg.CadenciaKt" "$kit" > "$out/cadencia.csv"
fi
