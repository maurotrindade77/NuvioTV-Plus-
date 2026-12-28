package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import java.io.File

// The scene starts the RIGHT block. The first publication ends one part
// too soon. Use only normal loads, then advance through three publications.
fun main(args: Array<String>) {
    val clips = (0..119).map { File(args[0], "Midia/" + it.toString().padStart(5, '0') + ".ts").readBytes() }
    val candidate = checkNotNull(System.getenv("C44_EXPECT")).toBooleanStrict()
    println("group,offset_ms,control,scene_ms,current_ms,target_ms,gain_ms,tail_ms")
    for (k in 50..85 step 5) for (offset in listOf(100, 500, 2400)) {
        for (mode in listOf("clean", "previous", "scene", "next", "absent", "cut", "expired", "automatic", "reload")) {
            SystemClock.time = 0
            val a = window(k - 12, 1)
            val src = HlsLiveOverlap().apply { observeLive(); applied(a) }
            for (i in k + 2..k + 6) check(src.send(1, i, clips[i]))
            val position = 17 * 3003L + offset
            val proof = checkNotNull(src.capture(a, position, true))
            if (mode != "automatic") proof.reverse!!.manualStart = proof.startup
            val dst = HlsLiveOverlap().apply { observeLive(); expect(proof) }
            for (slide in 0..3) {
                SystemClock.time = listOf(0L, 8000L, 23000L, 32000L)[slide]
                val b = window(k - 45 + 5 * slide, 5)
                dst.applied(b)
                val start = if (slide == 0) k - 10 else k + 5 * slide
                for (i in start..k + slide * 5 step 5) {
                    if (mode == "absent" && i == k + 10) continue
                    val bytes = clips.subList(i, i + 5).reduce(ByteArray::plus)
                    if (mode == "previous" && i == k) bytes[bytes.lastIndex - 10]++
                    if (mode == "scene" && i == k + 5) bytes[8000]++
                    if (mode == "next" && i == k + 5) bytes[clips[i].size + 8000]++
                    check(dst.send(5, i, bytes, mode == "cut" && i == k))
                    if (mode == "reload" && i == k) check(dst.send(5, i, bytes))
                    if (i == k - 10) dst.expect(null)
                }
                val current = (35 - 5 * slide) * 3003L + SystemClock.time
                if (mode == "expired" && slide == 3) SystemClock.time = 60_000L
                val target = dst.replayTarget(proof, a.mediaPlaylist, position, b.mediaPlaylist, current)
                val exact = (50 - 5 * slide) * 3003L + offset
                val expected = if (candidate && slide == 3 && mode == "clean") exact else null
                check(target == expected) { "k=$k offset=$offset mode=$mode slide=$slide target=$target" }
                if (slide == 3) {
                    println(listOf(k, offset, mode, exact, current, target, target?.minus(current),
                        target?.let { 150150 - it }).joinToString(",") { it?.toString().orEmpty() })
                }
            }
        }
    }
}
