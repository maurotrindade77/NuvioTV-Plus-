#!/usr/bin/env bash
# Run at the repo root, after reproduzir.sh. Rebuild only the test wrapper.
set -euo pipefail
work=$(cd "$1" && pwd)
testcp=$(cat "$work/testcp")
kc=""
for name in kotlin-compiler-embeddable-2.3.0 kotlin-stdlib-2.3.0 kotlin-script-runtime-2.3.0 kotlin-reflect-1.6.10 kotlin-daemon-embeddable-2.3.0 kotlinx-coroutines-core-jvm-1.8.0 annotations-13.0; do
 jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1" -name "$name.jar" -print -quit)
 test -f "$jar"
 kc="${kc:+$kc:}$jar"
done
echo 'versao,metodo,efeito' >"$work/delegacao.csv"
for rev in 2679b00fe 3ab9ca9c5; do
  root="$work/wrapper-$rev"
  mkdir -p "$root"
  file="$root/Probe.kt"
  cat >"$file" <<'KT'
package com.nuvio.tv.ui.screens.player
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import java.lang.reflect.Proxy
private class Proof { var testingPartition=true; var onMatch:(()->Unit)?=null }
KT
  git show "$rev:scripts/c17/c27-start-study.py" | sed -n '/^private fun c27Control/,/^}$/p' | sed 's/HlsLiveOverlap.Proof?/Proof?/' >>"$file"
  cat >>"$file" <<'KT'
fun main(args:Array<String>) {
    val delegate=Proxy.newProxyInstance(LoadControl::class.java.classLoader, arrayOf(LoadControl::class.java)) { _,method,_ ->
        when(method.name) {
            "getBackBufferDurationUs" -> 1500000L
            "retainBackBufferFromKeyframe" -> true
            "onPrepared", "onStopped", "onReleased" -> null
            else -> error(method.name)
        }
    } as LoadControl
    val probe=c27Control(delegate,Proof())
    val id=PlayerId.UNSET
    fun test(name:String,call:()->Unit) {
        val result=try { call(); "ok" } catch(t:IllegalStateException) { t.message.orEmpty() }
        println("${args[0]},$name,$result")
        if(args[0]=="3ab9ca9c5") check(result=="ok")
        else check(result.contains("not implemented"))
    }
    test("getBackBufferDurationUs"){ check(probe.getBackBufferDurationUs(id)==1500000L) }
    test("retainBackBufferFromKeyframe"){ check(probe.retainBackBufferFromKeyframe(id)) }
    test("onPrepared"){ probe.onPrepared(id) }
    test("onStopped"){ probe.onStopped(id) }
    test("onReleased"){ probe.onReleased(id) }
}
KT
  java -Xmx1100m -cp "$kc" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
     -cp "$testcp" -jvm-target 17 -d "$root/classes" "$file"
  java -cp "$root/classes:$testcp" com.nuvio.tv.ui.screens.player.ProbeKt "$rev" >>"$work/delegacao.csv"
done
