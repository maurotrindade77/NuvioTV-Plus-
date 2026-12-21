package com.nuvio.tv.data.local

import java.lang.management.ManagementFactory

// Offline JVM estimate. No Android playback, device I/O or decoder in this measurement.
private val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
private val attempt = LogAttempt(1,"MEDIA3",0,3600000,"CLOUDFLARE","CLOUDFLARE",21,null,
    "TLS 10 · HTTP 35 / 40 · B1 57 ms",570,800,0,0,listOf(200),0,0,0,0,0,0)
private fun make(id: Int, ctx: PlaybackContext, at: Long, sequence: Long) =
    PlaybackLog("test-$id","visit-$id","1.2.0-beta.4-tcl-c28","Fixture",id.toLong(),at,
        "LIVE","HLS",null,listOf(attempt),1,ctx.events(),ctx.samples(),ctx.omitted,
        0,0,0,0,"1920×1080 · 24 fps","video · audio","stereo","—",0,0,"manifest=1200",
        "CPU 100 ms",false,sequence)

private fun run(mode: String, n: Int) {
    val store = PlaybackLogHistory
    val enabled = mode != "off"
    val busy = mode == "pressure"
    var saved: String? = null
    val ring = PlaybackContext()
    if (enabled) for (index in 1..4) {
        val previous = PlaybackContext()
        if (busy) {
            repeat(96) { previous.event(LogFact(it*1000L,1,"E".repeat(160)),true) }
            repeat(128) { previous.sample(LogSample(it*1000L,1,"PLAY",it*1000L,10000,2000,4000,400000000), true) }
        }
        saved = checkNotNull(store.updated(saved,make(index,previous,3600000,1),3600001))
    }
    var last = -1L
    var count = 0L
    var bytes = 0L
    var checksum = 0L
    val cpu = bean.currentThreadCpuTime
    val allocated = bean.getThreadAllocatedBytes(Thread.currentThread().id)
    for (i in 0..3600) {
        val t = i*1000L
        checksum += t
        if (!enabled) continue
        if (busy && i%15==0) ring.event(LogFact(t,1,"BUFFER "+"X".repeat(153)),true)
        ring.sample(LogSample(t,1,"PLAY",t,10000,i*24,i*48,i*400000L,1L+i/3,false))
        if (last<0 || t-last>=30000 || (ring.until>=t && t-last>=5000) || t==3600000L) {
            saved = checkNotNull(store.updated(saved,make(5,ring,t,++count),t+5))
            bytes += saved.length // UTF-16 code units; bytes measured separately on final snapshot
            last = t
        }
    }
    val used=bean.getThreadAllocatedBytes(Thread.currentThread().id)-allocated
    val ms=(bean.currentThreadCpuTime-cpu)/1000000.0
    check(checksum == 6481800000L)
    if(enabled) check(store.read(saved,3600005).first().sequence==count)
    if(n>=0) println("$n,$mode,$count,${saved?.toByteArray()?.size?:0},$bytes,$ms,$used")
}
fun main() {
    check(bean.isThreadCpuTimeEnabled && bean.isThreadAllocatedMemoryEnabled)
    for (i in -2..5) {
        val modes=listOf("off","normal","pressure")
        for (mode in if(i%2==0) modes else modes.reversed()) run(mode,i)
    }
}
