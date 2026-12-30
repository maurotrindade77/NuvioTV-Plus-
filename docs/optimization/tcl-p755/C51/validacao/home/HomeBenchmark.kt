package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.util.StableList
import java.lang.management.ManagementFactory

// JVM-only benchmark. Extract C50's original buildCarouselRowLookups from
// ModernHomePresentation.kt and rename it to c50Lookups in the same package.
private val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
@Volatile private var blackhole: CarouselRowLookups? = null

private fun row(n: Int, count: Int, page: Int): HeroCarouselRow {
    val items = List(count) { i ->
        val id = "c-$n-$i-$page"
        val preview = HeroPreview(title = id, logo = null, description = null,
            contentTypeText = "movie", yearText = null, imdbText = null, genres = StableList(),
            poster = null, backdrop = null, imageUrl = null)
        ModernCarouselItem(id, id, null, null, preview,
            ModernPayload.Catalog(id, id, "movie", "https://example.invalid", id, null, "movie"))
    }
    return HeroCarouselRow("row-$n", "$n", n, StableList(items))
}

fun main() {
    bean.isThreadAllocatedMemoryEnabled = true
    bean.isThreadCpuTimeEnabled = true
    val tid = Thread.currentThread().id
    val matrix = List(40) { row(it,50,0) }
    val updated = matrix.toMutableList().apply { this[20] = row(20,50,1) }
    val sources = listOf(matrix, updated)
    var prev = buildCarouselRowLookups(matrix)
    repeat(50) {
        val rows = sources[it%2]
        prev = buildCarouselRowLookups(rows, prev)
        check(prev == c50Lookups(rows))
    }
    val iters = 100
    fun run(fast: Boolean): Pair<Long,Long> {
        var last = prev
        val before = bean.getThreadAllocatedBytes(tid)
        val t = bean.currentThreadCpuTime
        repeat(iters) {
            val rows = sources[it%2]
            last = if (fast) buildCarouselRowLookups(rows, last) else c50Lookups(rows)
            blackhole = last
        }
        val time = bean.currentThreadCpuTime - t
        val alloc = bean.getThreadAllocatedBytes(tid) - before
        return Pair(alloc/iters,time/iters)
    }
    repeat(4) { run(true); run(false) }
    println("rodada,versao,bytes_alocados_por_atualizacao,cpu_ns_por_atualizacao")
    repeat(11) { i ->
        val first = i%2==0
        for (fast in listOf(first,!first)) {
            val (bytes,ns) = run(fast)
            println("${i+1},${if(fast) "C51" else "C50"},$bytes,$ns")
        }
    }
}
