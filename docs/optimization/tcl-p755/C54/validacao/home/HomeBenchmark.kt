package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.util.StableList
import java.lang.management.ManagementFactory

// JVM microbenchmark. Baseline.kt extracts the C53 PlaceholderCatalog branch.
// Seven presentations: 8/32 preloaded rows, then six arrivals of four rows.
// The 20 real cards per loaded row are precomputed for both versions.
private val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
@Volatile private var blackhole: CarouselRowLookups? = null
private val source = List(32) { n ->
    HomeRow.PlaceholderCatalog("key-$n", "row-$n", "id-$n", "Fixture-$n",
        "https://example.invalid/$n", "top-$n", "destaques", "movie", "Destaques $n · Filmes")
}
private val loaded = source.mapIndexed { n, entry ->
    val items = List(20) { i ->
        val id = "loaded-$n-$i"
        val preview = HeroPreview(title = id, logo = null, description = null,
            contentTypeText = "movie", yearText = null, imdbText = null, genres = StableList(),
            poster = null, backdrop = null, imageUrl = null)
        ModernCarouselItem(id, id, null, null, preview,
            ModernPayload.Catalog(id, id, "movie", entry.addonBaseUrl, id, null, "movie"))
    }
    HeroCarouselRow(entry.stableCatalogKey, entry.displayTitle, n, StableList(items))
}

private fun batch(fast: Boolean, verify: MutableList<CarouselRowLookups>? = null) {
    var prev: CarouselRowLookups? = null
    val cache = ModernCarouselRowBuildCache()
    for (count in 8..32 step 4) {
        val waiting = if (fast) HashMap<HomeRow.PlaceholderCatalog,HeroCarouselRow>() else null
        val rows = source.mapIndexed { n, entry ->
            if (n < count) loaded[n]
            else {
                val src = entry.copy()
                if (fast) {
                    val row = placeholderPresentation(src, n, true, cache.placeholderRows)
                    waiting!![src] = row
                    row
                } else baseline(src, n, true)
            }
        }
        if (fast) cache.placeholderRows = waiting!!
        prev = buildCarouselRowLookups(rows, prev)
        verify?.add(prev)
        blackhole = prev
    }
    check(cache.placeholderRows.isEmpty())
}

fun main() {
    bean.isThreadAllocatedMemoryEnabled = true
    bean.isThreadCpuTimeEnabled = true
    val tid = Thread.currentThread().id
    val old = mutableListOf<CarouselRowLookups>()
    val new = mutableListOf<CarouselRowLookups>()
    batch(false, old)
    batch(true, new)
    check(old.size == 7 && old == new)
    val iters = 70
    fun run(fast: Boolean): Pair<Long,Long> {
        val before = bean.getThreadAllocatedBytes(tid)
        val t = bean.currentThreadCpuTime
        repeat(iters) { batch(fast) }
        val time = bean.currentThreadCpuTime - t
        val alloc = bean.getThreadAllocatedBytes(tid) - before
        return Pair(alloc/iters,time/iters)
    }
    repeat(6) { run(true); run(false) }
    println("rodada,versao,bytes_alocados_por_ciclo,cpu_ns_por_ciclo")
    repeat(11) { i ->
        val first = i%2==0
        for (fast in listOf(first,!first)) {
            val (bytes,ns) = run(fast)
            println("${i+1},${if(fast) "C54" else "C53"},$bytes,$ns")
        }
    }
}
