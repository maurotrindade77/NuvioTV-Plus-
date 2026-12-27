#!/usr/bin/env bash
# From the repository root, with the C40 kit extracted as $1.
# Uses the local Media3 AARs, Kotlin 2.3 and the Android 14 JVM classes.
set -euo pipefail
v=$(cd "$(dirname "$0")" && pwd)
timeline=$(realpath "$1")
test -d "$timeline/Midia" && test -s "$timeline/Laboratorio/dados/ensaio.csv"
p=app/src/main/java/com/nuvio/tv/ui/screens/player
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$v/C40.kt" "$p"/{HlsProofStart,HlsLiveOverlap,HlsSourceHandoff,HlsReverseOverlap,HlsSceneAudit,TsVideoClock}.kt "$work/"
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
if [[ "${2:-}" == --tls ]]; then
    core=app/src/main/java/com/nuvio/tv/core
    cp "$v/Tls.kt" "$p/HlsSceneProbe.kt" "$core/network/"{MediaHttpPermit,MediaOriginPolicy}.kt "$core/util/ThrowableUtils.kt" "$work/"
    sed -n '1,/^private val mediaCooldowns/{ /^private val mediaCooldowns/!p; }; /^internal object SourceCacheRevalidation/,/^}/p' "$core/network/PlaybackRedirectPolicy.kt" > "$work/Subset.kt"
    for path in com/squareup/okhttp3/okhttp-jvm/5.3.2 com/squareup/okio/okio-jvm/3.16.4; do
        name=$(basename "$(dirname "$path")")
        curl -fsSL --retry 2 "https://repo.maven.apache.org/maven2/$path/$name-${path##*/}.jar" -o "$work/$name.jar"
    done
fi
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
java -Xmx384m -cp "out:$cp" com.nuvio.tv.ui.screens.player.C40Kt "$timeline" >ensaio.csv
cmp ensaio.csv "$v/ensaio.csv"
echo '120 timestamps and 260 checks passed'
if [[ "${2:-}" == --tls ]]; then
    keytool -genkeypair -keystore localhost.p12 -storetype PKCS12 -storepass localhost -alias fixture -keyalg RSA -validity 1 -dname "CN=localhost" -ext SAN=IP:127.0.0.1
    java -Xmx384m -cp "out:$cp" com.nuvio.tv.ui.screens.player.TlsKt "$timeline" localhost.p12
fi
