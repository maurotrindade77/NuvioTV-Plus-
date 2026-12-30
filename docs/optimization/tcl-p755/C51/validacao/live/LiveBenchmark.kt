package com.nuvio.tv.ui.screens.livetv

import com.nuvio.tv.data.local.LiveChannel
import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory

private val meter = ManagementFactory.getThreadMXBean() as ThreadMXBean
private val tid = Thread.currentThread().id
private val words = listOf("São", "TV", "ÁGÊ", "FOX", "GE TV", "GE", "ESPN", "GETV", "2", "+", "HD", "4K")
private val stations = List(2_000) { i ->
    LiveChannel("a", "tv", i.toString(), words[i % words.size] + " / " + words[(i / words.size) % words.size], "Fixture")
}
private val queries = listOf("ge tv", "tv ge", "4k", "tv", "espn 2", "ge tv hd", "ge 2", "fox", "sao", "ge tv +", "hd tv", "a", "ge", "+", "tv hd")
@Volatile private var result: Any? = null
private fun measure(version: String, round: Int, op: String, action: () -> Unit) {
    val bytes = meter.getThreadAllocatedBytes(tid)
    val ns = meter.currentThreadCpuTime
    action()
    val delta = meter.currentThreadCpuTime - ns
    val used = meter.getThreadAllocatedBytes(tid) - bytes
    if (round > 0) println("$round,$version,$op,$delta,$used")
}

fun main() {
    val a = stations.map { OldHit(it) }
    val b = stations.map { ChannelHit(it) }
    for (q in queries) check(a.matchOld(q).map { it.channel.id } == b.matchingChannels(q).map { it.channel.id })
    println("round,version,operation,cpu_ns,allocated_bytes")
    for (r in -14..15) {
        for (v in if (r % 2 == 0) listOf("C50", "C51") else listOf("C51", "C50")) {
            if (v == "C50") {
                measure(v,r,"build") { result = stations.map { OldHit(it) } }
                measure(v,r,"buildAndFirstQuery") { result = stations.map { OldHit(it) }.matchOld("espn 2") }
                measure(v,r,"search15") { for (q in queries) result = a.matchOld(q) }
            } else {
                measure(v,r,"build") { result = stations.map { ChannelHit(it) } }
                measure(v,r,"buildAndFirstQuery") { result = stations.map { ChannelHit(it) }.matchingChannels("espn 2") }
                measure(v,r,"search15") { for (q in queries) result = b.matchingChannels(q) }
            }
        }
    }
}
