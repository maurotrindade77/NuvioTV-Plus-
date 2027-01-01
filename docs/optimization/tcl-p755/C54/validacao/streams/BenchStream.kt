package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory

private val meter = ManagementFactory.getThreadMXBean() as ThreadMXBean
@Volatile private var last: SourceView? = null

private fun measure(phase: String, block: () -> Unit) {
    repeat(12) { block() }
    val cpu = mutableListOf<Long>()
    val bytes = mutableListOf<Long>()
    val id = Thread.currentThread().id
    repeat(15) {
        val allocated = meter.getThreadAllocatedBytes(id)
        val nanos = meter.currentThreadCpuTime
        block()
        cpu += meter.currentThreadCpuTime - nanos
        bytes += meter.getThreadAllocatedBytes(id) - allocated
    }
    // Enum keys hash by identity on the JVM. Use the ordered textual representation across processes.
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(last.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    println("$phase,${cpu.sorted()[7]},${bytes.sorted()[7]},$digest")
}

fun main() {
    val rows = List(480) {
        val label = listOf("1080p WEB-DL HEVC HDR10", "4K HEVC 10bit", "720p Blu-ray", "Unknown")[it % 4]
        val text = listOf("Áudio POB / ENG | Legenda JPN", "Dual Audio ENG / JPN", "Legendado PT-BR")[it % 3]
        Stream(label, "Episódio $it", text, "https://fixture.invalid/$it", null, null, null,
            null, null, "Provider", null, addonSourceKey = "k${it % 11}", responseIndex = it / 11)
    }
    val order = (0..10).map { "k$it" }
    val catalog = ManualCatalog()
    val batches = (0..11).map { n -> rows.drop(n*17).reversed() }
    val rotated = List(12) { n -> rows.drop(n*19) + rows.take(n*19) }
    val mixed = List(12) { n -> rows.mapIndexed { i, s -> if (i%4==0) s.copy(url = s.url+"?token=$n") else s } }
    val copies = List(12) { n -> rows.map { it.copy() } }
    for ((title, sets) in listOf("late" to batches + batches.asReversed(), "reorder" to rotated,
                                  "refresh" to mixed, "equal" to copies)) {
        measure(title) { for (batch in sets) last = catalog.project(batch, emptyMap(), order) }
    }
}
