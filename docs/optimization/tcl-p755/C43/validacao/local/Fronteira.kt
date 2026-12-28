package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import java.io.File

/** Replay a 5:1 regrouping with the scene near the edge. Model the
 * manual option only. This fixture does not run renderers or the UI. */
fun main(args: Array<String>) {
    val clips = (0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    println("group,offset_ms,control,first_ms,second_ms,final_ms,scene_ms,current_ms,gain_ms,remaining_ms,tail_ms")
    for (k in 50..85 step 5) for (offset in listOf(100,500,2400))
        for (control in listOf("clean","damaged_tail","damaged_head","absent","cut","expired","automatic","reload")) {
            SystemClock.time = 0
            val a = window(k-12,1)
            val src = HlsLiveOverlap().apply { observeLive(); applied(a) }
            for (i in k+2..k+6) check(src.send(1,i,clips[i]))
            val position = 16 * 3003L + offset
            val proof = checkNotNull(src.capture(a,position,true))
            if (control != "automatic") proof.reverse!!.manualStart = proof.startup
            val dst = HlsLiveOverlap().apply { observeLive(); expect(proof) }
            val targets = mutableListOf<Long?>()
            for (slide in 0..2) {
                SystemClock.time = listOf(0L,8000L,23000L)[slide]
                val b = window(k-45+5*slide,5)
                dst.applied(b)
                val start = if (slide == 0) k-10 else k+5*slide
                for (i in start..k+slide*5 step 5) {
                    if (control=="absent" && i==k+10) continue
                    val bytes = clips.subList(i,i+5).reduce(ByteArray::plus)
                    if (control=="damaged_tail" && i==k) bytes[bytes.lastIndex-10]++
                    if (control=="damaged_head" && i==k+5) bytes[8000]++
                    check(dst.send(5,i,bytes,control=="cut" && i==k))
                    if (control=="reload" && i==k) check(dst.send(5,i,bytes))
                    if (i==k-10) dst.expect(null)
                }
                val current = (35-5*slide)*3003L + SystemClock.time
                if (control=="expired" && slide==2) SystemClock.time = 60_000L
                val target = dst.replayTarget(proof,a.mediaPlaylist,position,b.mediaPlaylist,current)
                val exact = (49-5*slide)*3003L + offset
                if (slide==2 && control=="clean") {
                    check(target==minOf(exact,150150-31500L)) { "k=$k offset=$offset target=$target" }
                } else check(target==null) { "$k $offset $control $slide $target" }
                targets.add(target)
                if (slide==2) {
                    val gain = target?.minus(current)
                    val delta = target?.let { exact-it }
                    val reserve = target?.let { 150150-it }
                    println(listOf(k,offset,control,targets[0],targets[1],target,exact,current,gain,delta,reserve)
                        .joinToString(",") { it?.toString().orEmpty() })
                }
            }
        }
}
