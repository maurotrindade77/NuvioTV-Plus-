package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.*
import org.junit.Test

class C32OrderTest {
    private val order = listOf("A", "B", "C")
    private fun group(key: String, n: Int) = List(n) { index ->
        Stream("$key$index", null, "Audio PT-BR", "https://example.invalid/$index", null,
            null, null, null, null, "Shared", null, addonSourceKey = key, responseIndex = index)
    }

    @Test fun threeSurfacesAndReversedBatches() {
        val a = group("A", 11)
        val b = group("B", 58)
        val c = group("C", 57)
        val raw = c + b.reversed() + a.reversed()
        for (surface in SourceSurface.entries) {
            val catalog = ManualCatalog()
            val first = catalog.project(c, emptyMap(), order).nearest(null)!!
            val view = catalog.project(raw, emptyMap(), order)
            assertEquals(a + b + c, view.cards.map { it.stream })
            assertEquals(69, view.cards.indexOf(requireNotNull(view.nearest(first.id))))
            assertEquals(125, view.nearest(null)?.position)
            assertEquals(if (surface.paged) 100 else 126, view.page(surface, 100, null).size)
            view.cards.forEach { assertSame(raw[it.position], it.stream) }
            val filter = catalog.project(raw, mapOf(SourceField.ORIGIN to "B"), order)
            assertEquals(b, filter.cards.map { it.stream })
            assertEquals(126, catalog.classified)
        }
    }

    @Test fun tiesMissingSlotsAndUnavailableFirstDoNotReorderTheRest() {
        val a = group("A", 4)
        val raw = listOf(a[0].copy(url = null), a[1], a[2].copy(responseIndex = 1), a[3].copy(responseIndex = null)) +
            group("unconfigured", 1)
        val view = ManualCatalog().project(raw, emptyMap(), order)
        assertEquals(raw, view.cards.map { it.stream })
        assertSame(raw[1], view.nearest(null)?.stream)
        assertNull(ManualCatalog().project(raw.take(1), emptyMap(), order).nearest(null))
    }
}
